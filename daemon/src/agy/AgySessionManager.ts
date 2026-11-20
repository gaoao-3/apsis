import crypto from "node:crypto";
import fs from "node:fs";

import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type {
  AttachmentRef,
  LiveStreamState,
  ThreadMessage,
  ThinkingLevel,
  ToolCallRecord,
} from "../types.ts";
import { AgyAcpProcess } from "./AgyAcpProcess.ts";
import { AgyAccountHealthStore, isAccountDisabledError } from "./accountHealth.ts";
import {
  AgyAccountError,
  AgyAccountMetaStore,
  type AgyAccountState,
  deleteAgyAccount,
  findAgyAccount,
  isValidAgyAccountId,
  listAgyAccounts,
  listAgyAccountStates,
  setAgyAccountEnabled,
  updateAgyAccountLabel,
} from "./accounts.ts";
import { type AgyAccountQuota, type AgyRuntimeSpec, AgyQuotaService } from "./quota.ts";

const IDLE_REAP_MS = 10 * 60_000;
/** 单个工具的输出上限：保留尾部（报错通常在后面），头部明确标注被截断。 */
const TOOL_TEXT_LIMIT = 8_000;
const TOOL_ARGS_LIMIT = 2_000;
/** 单个回合的硬超时：冷构建 + 单元测试 + lint 可能跑很久，允许用环境变量放宽。 */
const PROMPT_TIMEOUT_MS =
  Number(process.env.KEYCODE_AGY_PROMPT_TIMEOUT_MS ?? "") || 60 * 60_000;
const PERMISSION_TIMEOUT_MS = 10 * 60_000;
const STREAM_FLUSH_INTERVAL_MS = 50;

export interface ManagedAgyAccount extends AgyAccountState {
  readonly isDefault: boolean;
  readonly health: ReturnType<AgyAccountHealthStore["get"]>;
  readonly quota: AgyAccountQuota | null;
}

interface AgyModel {
  readonly modelId: string;
  readonly name: string;
}

interface AcpToolCall {
  readonly toolCallId?: string;
  readonly title?: string;
  readonly name?: string;
  readonly kind?: string;
  readonly status?: string;
  readonly rawInput?: unknown;
  readonly rawOutput?: { readonly output?: string } | unknown;
  readonly content?: readonly { readonly content?: { readonly text?: string } }[];
}

interface ActiveTurn {
  readonly messageId: string;
  text: string;
  thinking: string;
  readonly toolCalls: Map<string, ToolCallRecord>;
  /** 每个工具调用的开始时刻，用于算出单个工具的真实耗时。 */
  readonly toolStartedAt: Map<string, number>;
  readonly startedAt: number;
  usage: ThreadMessage["usage"];
  contextUsed: number;
  contextWindow: number;
}

interface PendingPermission {
  readonly requestId: string;
  readonly options: readonly {
    readonly optionId: string;
    readonly name: string;
    readonly kind: string;
  }[];
  /** 原生提问（interaction_*）而不是权限批准。 */
  readonly isQuestion: boolean;
  readonly resolve: (result: unknown) => void;
  readonly timer: NodeJS.Timeout;
}

/** ACP 的 select 型配置项（agy 1.5.x 用它暴露 model / thought_level / mode）。 */
interface AcpConfigOption {
  readonly id: string;
  readonly name?: string;
  readonly category?: string;
  readonly type?: string;
  readonly currentValue?: string;
  readonly options?: readonly { readonly value: string; readonly name?: string }[];
}

interface AcpMode {
  readonly id: string;
  readonly name?: string;
  readonly description?: string;
}

/** `session/new` / `session/resume` / `session/load` 的返回结构（agy 1.5.x）。 */
interface SessionSetupResult {
  readonly sessionId?: string;
  readonly models?: {
    readonly availableModels?: readonly AgyModel[];
    readonly currentModelId?: string;
  };
  readonly modes?: { readonly currentModeId?: string; readonly availableModes?: readonly AcpMode[] };
  readonly configOptions?: readonly AcpConfigOption[];
}

/** ACP 不支持 steering，跑着时的消息先排队，当前回合完成后自动按序发出。 */
interface QueuedPrompt {
  readonly text: string;
  readonly images: readonly { type: "image"; data: string; mimeType: string }[];
}

interface ManagedAgySession {
  readonly threadId: string;
  readonly channelId: string;
  readonly proc: AgyAcpProcess;
  sessionId: string | null;
  cwd: string;
  accountId: string | null;
  modelId: string | null;
  lastActivityAt: number;
  activeTurn: ActiveTurn | null;
  models: readonly AgyModel[];
  /** agy 的 `session/new` / `resume` / `set_config_option` 返回的配置项。 */
  configOptions: readonly AcpConfigOption[];
  availableModes: readonly AcpMode[];
  currentModeId: string | null;
  /** 权限策略：follow / auto / ask。 */
  permission: "follow" | "auto" | "ask";
  /** 回合已被外部（看门狗 / 用户中断）强行收尾，后续 promise 回包不应再改状态。 */
  settledExternally: boolean;
  streamFlushTimer: NodeJS.Timeout | null;
  /** 等待当前回合结束后发出的消息队列。 */
  readonly queue: QueuedPrompt[];
  readonly pendingPermissions: Map<string, PendingPermission>;
}

/**
 * Antigravity ACP 引擎：一个会话 = 一个 `agy acp` 子进程。
 *
 * 与 pi 引擎的区别：
 * - ACP 的 `session/new` 只把 cwd 加进 workspace，真正执行命令的目录是**子进程的 cwd**，
 *   所以进程必须按会话工作目录启动。
 * - 多账号靠影子 HOME 隔离（每个账号一份 oauth token），不会互相把对方踢下线。
 */
export class AgySessionManager {
  private readonly sessions = new Map<string, ManagedAgySession>();
  private readonly ensureInFlight = new Map<string, Promise<ManagedAgySession>>();
  private readonly reaper: NodeJS.Timeout;
  private readonly health: AgyAccountHealthStore;
  private readonly meta: AgyAccountMetaStore;
  private readonly quota: AgyQuotaService;
  private modelCache: { at: number; models: readonly AgyModel[] } | null = null;
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly bus: DaemonEventBus;
  private readonly channels?: ChannelRegistry;

  constructor(
    config: DaemonConfig,
    db: KeyCodeDatabase,
    bus: DaemonEventBus,
    channels?: ChannelRegistry,
  ) {
    this.config = config;
    this.db = db;
    this.bus = bus;
    this.channels = channels;
    this.health = new AgyAccountHealthStore(config.dataDir);
    this.meta = new AgyAccountMetaStore(config.dataDir);
    this.quota = new AgyQuotaService({
      dataDir: config.dataDir,
      resolveRuntime: () => this.resolveAgyRuntime(),
    });
    this.reaper = setInterval(() => this.reapIdle(), 60_000);
    this.reaper.unref();
  }

  private resolveDefaultAccountId(enabledAccounts: readonly AgyAccountState[]): string | null {
    if (enabledAccounts.length === 0) return null;
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    const explicit =
      agyChannel?.config.defaultAccountId?.trim() ||
      this.config.agyDefaultAccount?.trim() ||
      null;
    if (explicit && enabledAccounts.some((account) => account.id === explicit)) {
      return explicit;
    }
    return enabledAccounts[0]?.id ?? null;
  }

  private enrichAccount(
    account: AgyAccountState,
    defaultAccountId: string | null,
  ): ManagedAgyAccount {
    return {
      ...account,
      isDefault: account.enabled && account.id === defaultAccountId,
      health: this.health.get(account.id),
      quota: this.quota.getCached(account.id),
    };
  }

  listAccountInventory(): {
    readonly enabled: readonly ManagedAgyAccount[];
    readonly disabled: readonly ManagedAgyAccount[];
    readonly defaultAccountId: string | null;
  } {
    const states = listAgyAccountStates({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
    });
    const defaultAccountId = this.resolveDefaultAccountId(states.enabled);
    return {
      enabled: states.enabled.map((account) => this.enrichAccount(account, defaultAccountId)),
      disabled: states.disabled.map((account) => this.enrichAccount(account, null)),
      defaultAccountId,
    };
  }

  listAccounts(): readonly ManagedAgyAccount[] {
    return this.listAccountInventory().enabled;
  }

  listDisabledAccounts(): readonly ManagedAgyAccount[] {
    return this.listAccountInventory().disabled;
  }

  getDefaultAccountId(): string | null {
    return this.listAccountInventory().defaultAccountId;
  }

  private assertAccountNotBusy(accountId: string): void {
    for (const session of this.sessions.values()) {
      if (session.accountId === accountId && session.activeTurn) {
        throw new AgyAccountError("CONFLICT", "该账号有正在运行的会话，请先中断后再操作");
      }
    }
  }

  private disposeSessionsForAccount(accountId: string): void {
    for (const [threadId, session] of [...this.sessions.entries()]) {
      if (session.accountId === accountId) {
        this.disposeSession(threadId);
      }
    }
  }

  private syncDefaultAccountAfterRemoval(removedAccountId: string): void {
    if (!this.channels) return;
    const remaining = listAgyAccounts(this.config.agyAccountsDir);
    const fallbackId = remaining[0]?.id;
    for (const channel of this.channels.listChannels()) {
      if (channel.driver !== "agy") continue;
      if (channel.config.defaultAccountId !== removedAccountId) continue;
      this.channels.updateChannel(channel.id, {
        config: {
          ...channel.config,
          defaultAccountId: fallbackId,
        },
      });
    }
  }

  setAccountEnabled(id: string, enabled: boolean): ManagedAgyAccount {
    const normalizedId = id.trim();
    if (!isValidAgyAccountId(normalizedId)) {
      throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${id}`);
    }
    if (!enabled) {
      this.assertAccountNotBusy(normalizedId);
      this.disposeSessionsForAccount(normalizedId);
    }
    const updated = setAgyAccountEnabled({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
      id: normalizedId,
      enabled,
    });
    if (!enabled) {
      this.syncDefaultAccountAfterRemoval(normalizedId);
    }
    this.modelCache = null;
    const defaultAccountId = this.getDefaultAccountId();
    return this.enrichAccount(updated, defaultAccountId);
  }

  setDefaultAccount(id: string): ManagedAgyAccount {
    const normalizedId = id.trim();
    if (!isValidAgyAccountId(normalizedId)) {
      throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${id}`);
    }
    const active = findAgyAccount(this.config.agyAccountsDir, normalizedId);
    if (!active) {
      const disabled = findAgyAccount(this.config.agyDisabledAccountsDir, normalizedId);
      if (disabled) {
        throw new AgyAccountError("CONFLICT", "已停用的账号无法设为默认，请先启用");
      }
      throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${normalizedId}`);
    }
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    if (agyChannel && this.channels) {
      this.channels.updateChannel(agyChannel.id, {
        config: {
          ...agyChannel.config,
          defaultAccountId: normalizedId,
        },
      });
    }
    this.modelCache = null;
    const found = this.listAccounts().find((account) => account.id === normalizedId);
    if (!found) {
      throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${normalizedId}`);
    }
    return found;
  }

  updateAccountLabel(id: string, label: string | null): ManagedAgyAccount {
    const updated = updateAgyAccountLabel({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
      id,
      label,
    });
    const defaultAccountId = this.getDefaultAccountId();
    return this.enrichAccount(updated, defaultAccountId);
  }

  deleteAccount(id: string): ManagedAgyAccount {
    const normalizedId = id.trim();
    if (!isValidAgyAccountId(normalizedId)) {
      throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${id}`);
    }
    this.assertAccountNotBusy(normalizedId);
    this.disposeSessionsForAccount(normalizedId);
    const previousHealth = this.health.get(normalizedId);
    const previousQuota = this.quota.getCached(normalizedId);
    const removed = deleteAgyAccount({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
      id: normalizedId,
    });
    this.health.delete(normalizedId);
    this.quota.deleteCached(normalizedId);
    this.syncDefaultAccountAfterRemoval(normalizedId);
    this.modelCache = null;
    return {
      ...removed,
      isDefault: false,
      health: previousHealth,
      quota: previousQuota,
    };
  }

  invalidateModelCache(): void {
    this.modelCache = null;
  }

  private resolveAgyRuntime(): AgyRuntimeSpec {
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    if (agyChannel && this.channels) {
      const runtime = this.channels.resolveRuntime(agyChannel);
      return { binPath: runtime.binPath, env: runtime.env };
    }
    return { binPath: this.config.agyBin, env: {} };
  }

  getCachedQuotas(): readonly AgyAccountQuota[] {
    const accounts = listAgyAccounts(this.config.agyAccountsDir);
    const out: AgyAccountQuota[] = [];
    for (const account of accounts) {
      const cached = this.quota.getCached(account.id);
      if (cached) out.push(cached);
    }
    return out;
  }

  async queryAccountQuota(accountId: string, force = false): Promise<AgyAccountQuota | null> {
    const account = findAgyAccount(this.config.agyAccountsDir, accountId);
    if (!account) return null;
    return this.quota.queryAccount(account, force);
  }

  async queryAllQuotas(force = false): Promise<readonly AgyAccountQuota[]> {
    const accounts = listAgyAccounts(this.config.agyAccountsDir);
    return this.quota.queryAll(accounts, force);
  }

  isAvailable(): boolean {
    return this.listAccounts().length > 0 || Boolean(this.config.agyDefaultAccount);
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    const turn = this.sessions.get(threadId)?.activeTurn;
    if (!turn) return null;
    return {
      activeMessageId: turn.messageId,
      text: turn.text,
      thinking: turn.thinking,
      toolCalls: [...turn.toolCalls.values()],
    };
  }

  /**
   * agy 1.5.x 把推理档位单独暴露成 `thought_level` 配置项（low/medium/high）；
   * 更老的版本把它编码在模型 id 后缀里，那时这里就没有档位可选。
   */
  getAvailableThinkingLevels(): readonly ThinkingLevel[] {
    for (const session of this.sessions.values()) {
      const option = session.configOptions.find((candidate) => candidate.category === "thought_level");
      const values = option?.options?.map((entry) => entry.value) ?? [];
      if (values.length > 0) {
        return values.filter((value): value is ThinkingLevel =>
          value === "off" || value === "low" || value === "medium" || value === "high",
        );
      }
    }
    return [];
  }

  getModes(): readonly AcpMode[] {
    for (const session of this.sessions.values()) {
      if (session.availableModes.length > 0) return session.availableModes;
    }
    return [];
  }

  /** 模型目录：优先用会话里 ACP 返回的，其次问一次 `agy models`（10 分钟缓存）。 */
  async listModels(force = false): Promise<readonly AgyModel[]> {
    const cached = this.modelCache;
    if (!force && cached && Date.now() - cached.at < 10 * 60_000) return cached.models;
    const live = this.getCachedModels();
    if (live.length > 0 && !force) return live;

    const inventory = this.listAccountInventory();
    const account =
      inventory.enabled.find((item) => item.id === inventory.defaultAccountId) ??
      inventory.enabled[0];
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    const runtime =
      agyChannel && this.channels
        ? this.channels.resolveRuntime(agyChannel)
        : { binPath: this.config.agyBin, extraArgs: [], env: {} };
    const { execFile } = await import("node:child_process");
    const models = await new Promise<readonly AgyModel[]>((resolve) => {
      const baseEnv = account
        ? Object.fromEntries(
            Object.entries(process.env).filter(([key]) => !key.startsWith("XDG_")),
          )
        : { ...process.env };
      execFile(
        runtime.binPath,
        ["models"],
        {
          env: { ...baseEnv, ...runtime.env, ...(account ? { HOME: account.homePath } : {}) },
          timeout: 60_000,
        },
        (err, stdout) => {
          if (err) return resolve(this.getCachedModels());
          const parsed = String(stdout)
            .split("\n")
            .map((line) => line.trim())
            .filter((line) => line.includes("\t"))
            .map((line) => {
              const parts = line.split("\t");
              const modelId = (parts[0] ?? "").trim();
              const name = (parts[1] ?? parts[0] ?? "").trim();
              return { modelId, name };
            })
            .filter((model) => model.modelId.length > 0);
          resolve(parsed);
        },
      );
    });
    this.modelCache = { at: Date.now(), models };
    return models;
  }

  getCachedModels(): readonly AgyModel[] {
    for (const session of this.sessions.values()) {
      if (session.models.length > 0) return session.models;
    }
    return [];
  }

  async ensureSession(threadId: string): Promise<ManagedAgySession> {
    const inFlight = this.ensureInFlight.get(threadId);
    if (inFlight) return inFlight;

    const promise = this.createOrReuseSession(threadId).finally(() => {
      if (this.ensureInFlight.get(threadId) === promise) {
        this.ensureInFlight.delete(threadId);
      }
    });
    this.ensureInFlight.set(threadId, promise);
    return promise;
  }

  private async createOrReuseSession(threadId: string): Promise<ManagedAgySession> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");

    const channel = this.channels?.resolveChannel(summary.channelId, "agy");
    const channelId = channel?.id ?? summary.channelId ?? "agy";

    const existing = this.sessions.get(threadId);
    if (existing && !existing.proc.isClosed && existing.channelId === channelId) {
      existing.lastActivityAt = Date.now();
      return existing;
    }
    if (existing) {
      this.disposeSession(threadId);
    }

    const accountId =
      summary.agyAccount?.trim() ||
      channel?.config.defaultAccountId?.trim() ||
      this.config.agyDefaultAccount?.trim() ||
      this.getDefaultAccountId() ||
      null;
    const account = accountId ? findAgyAccount(this.config.agyAccountsDir, accountId) : null;
    if (accountId && !account) {
      const disabled = findAgyAccount(this.config.agyDisabledAccountsDir, accountId);
      if (disabled) {
        throw new Error(`Antigravity 账号已停用: ${disabled.email}，请先在渠道设置中启用或切换账号`);
      }
      throw new Error(`Antigravity 账号不存在: ${accountId}`);
    }

    const runtime =
      channel && this.channels
        ? this.channels.resolveRuntime(channel)
        : { binPath: this.config.agyBin, extraArgs: [], env: {} };

    const cwd = summary.worktreePath ?? summary.cwd;
    // 回调只会在子进程启动之后触发，此时 managed 一定已经赋值，所以这里用声明式断言而不是强转。
    let managed!: ManagedAgySession;
    const proc = new AgyAcpProcess({
      bin: runtime.binPath,
      cwd,
      home: account?.homePath ?? null,
      extraArgs: runtime.extraArgs,
      env: runtime.env,
      onNotification: (method, params) => this.onNotification(managed, method, params),
      onRequest: (method, params) => this.onAgentRequest(managed, method, params),
      onExit: (reason) => this.onProcessExit(managed, reason),
    });
    managed = {
      threadId,
      channelId,
      proc,
      sessionId: null,
      cwd,
      accountId,
      modelId: summary.modelId,
      lastActivityAt: Date.now(),
      activeTurn: null,
      models: [],
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      permission: summary.agyPermission,
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
    };
    this.sessions.set(threadId, managed);

    try {
      await proc.request(
        "initialize",
        {
          protocolVersion: 1,
          clientCapabilities: {
            fs: { readTextFile: false, writeTextFile: false },
            terminal: false,
          },
          clientInfo: { name: "keycode", version: "0.9.16" },
        },
        60_000,
      );

      const resumeId = summary.agySessionId;
      if (resumeId) {
        // agy 1.5.x 支持 session/resume（保留配置项）；更老或对端不认时退回 session/load。
        for (const method of ["session/resume", "session/load"]) {
          try {
            const resumed = await proc.request<SessionSetupResult>(
              method,
              { sessionId: resumeId, cwd, mcpServers: [] },
              60_000,
            );
            managed.sessionId = resumed.sessionId ?? resumeId;
            this.applySessionSetup(managed, resumed);
            break;
          } catch {
            managed.sessionId = null;
          }
        }
      }

      if (!managed.sessionId) {
        // 从别的引擎切过来时，把历史摘要塞进 agy 的系统提示（agy 1.5.x 支持
        // `_meta.antigravity.systemPrompt.append`，已在 1.5.12 实测生效）。
        const contextSeed = this.db.getContextSeed(threadId);
        const created = await proc.request<SessionSetupResult>(
          "session/new",
          {
            cwd,
            mcpServers: [],
            ...(contextSeed
              ? { _meta: { antigravity: { systemPrompt: { append: contextSeed } } } }
              : {}),
          },
          120_000,
        );
        if (contextSeed) this.db.clearContextSeed(threadId);
        managed.sessionId = created.sessionId ?? null;
        this.applySessionSetup(managed, created);
        if (managed.sessionId) {
          this.db.updateThread(threadId, { agySessionId: managed.sessionId });
        }
      }

      // 恢复会话后把保存的模型/档位/模式重新应用一遍（冷恢复会回到默认值）。
      await this.applySavedSelections(managed, summary);
      return managed;
    } catch (error) {
      this.disposeSession(threadId);
      throw error;
    }
  }

  /** 把会话建立/恢复的结果写回内存状态，并落库当前模型。 */
  private applySessionSetup(managed: ManagedAgySession, result: SessionSetupResult): void {
    managed.models = result.models?.availableModels ?? managed.models;
    managed.configOptions = result.configOptions ?? managed.configOptions;
    managed.availableModes = result.modes?.availableModes ?? managed.availableModes;
    managed.currentModeId = result.modes?.currentModeId ?? managed.currentModeId;

    // configOptions 里的 model 列表是 agy 当前的权威目录（family id，如 gemini-3.8-flash），
    // 比 `agy models` 输出的带档位后缀的老 id 更贴近 1.5.x 的语义。
    const modelOption = managed.configOptions.find((option) => option.category === "model");
    if (modelOption?.options && modelOption.options.length > 0) {
      this.modelCache = {
        at: Date.now(),
        models: modelOption.options.map((entry) => ({
          modelId: entry.value,
          name: entry.name ?? entry.value,
        })),
      };
    }

    const fromConfig = modelOption?.currentValue;
    const current = fromConfig ?? result.models?.currentModelId;
    if (!managed.modelId && current) {
      managed.modelId = current;
      this.db.updateThread(managed.threadId, { modelId: current, provider: "agy" });
    }
  }

  /** 冷恢复会把 model / thought_level / mode 拨回默认值，这里按库里存的重新应用一遍。 */
  private async applySavedSelections(
    managed: ManagedAgySession,
    summary: { readonly modelId: string | null; readonly thinkingLevel: ThinkingLevel; readonly agyMode: string | null },
  ): Promise<void> {
    if (summary.modelId) {
      await this.setConfigOption(managed, "model", summary.modelId).catch(() => {});
    }
    if (summary.thinkingLevel) {
      const hasThought = managed.configOptions.some((option) => option.category === "thought_level");
      if (hasThought) {
        await this.setConfigOption(managed, "thought_level", summary.thinkingLevel).catch(() => {});
      }
    }
    const mode = summary.agyMode;
    if (mode && managed.availableModes.some((candidate) => candidate.id === mode)) {
      await this.setSessionMode(managed, mode).catch(() => {});
    }
  }

  /** 优先用 ACP 的 select 配置项，老版本退回 `session/set_model`。 */
  private async setConfigOption(managed: ManagedAgySession, configId: string, value: string): Promise<void> {
    if (!managed.sessionId) throw new Error("会话尚未建立");
    try {
      const res = await managed.proc.request<{ configOptions?: readonly AcpConfigOption[] }>(
        "session/set_config_option",
        { sessionId: managed.sessionId, configId, value },
        30_000,
      );
      if (res?.configOptions) managed.configOptions = res.configOptions;
      if (configId === "model") managed.modelId = value;
      return;
    } catch (error) {
      if (configId !== "model") throw error;
      await managed.proc.request(
        "session/set_model",
        { sessionId: managed.sessionId, modelId: value },
        30_000,
      );
      managed.modelId = value;
    }
  }

  private async setSessionMode(managed: ManagedAgySession, modeId: string): Promise<void> {
    if (!managed.sessionId) throw new Error("会话尚未建立");
    await managed.proc.request("session/set_mode", { sessionId: managed.sessionId, modeId }, 30_000);
    managed.currentModeId = modeId;
  }

  async updatePermission(threadId: string, permission: "follow" | "auto" | "ask"): Promise<void> {
    const managed = await this.ensureSession(threadId);
    managed.permission = permission;
    this.db.updateThread(threadId, { agyPermission: permission });
  }

  async updateMode(threadId: string, modeId: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    await this.setSessionMode(managed, modeId);
    this.db.updateThread(threadId, { agyMode: modeId });
  }

  async updateThinking(threadId: string, level: ThinkingLevel): Promise<void> {
    const managed = await this.ensureSession(threadId);
    const option = managed.configOptions.find((candidate) => candidate.category === "thought_level");
    if (!option) {
      throw new Error("当前模型没有推理档位可选（例如 Claude Thinking 系列）");
    }
    await this.setConfigOption(managed, "thought_level", level);
    this.db.updateThread(threadId, { thinkingLevel: level });
  }

  disposeSession(threadId: string): void {
    const managed = this.sessions.get(threadId);
    if (!managed) return;
    this.clearStreamFlushTimer(managed);
    this.clearPendingPermissions(managed);
    try {
      managed.proc.kill();
    } catch {
      /* already gone */
    }
    this.sessions.delete(threadId);
  }

  private clearPendingPermissions(managed: ManagedAgySession): void {
    for (const [, pending] of managed.pendingPermissions) {
      clearTimeout(pending.timer);
      pending.resolve({ outcome: { outcome: "cancelled" } });
    }
    managed.pendingPermissions.clear();
  }

  private clearStreamFlushTimer(managed: ManagedAgySession): void {
    if (managed.streamFlushTimer) {
      clearTimeout(managed.streamFlushTimer);
      managed.streamFlushTimer = null;
    }
  }

  async sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }> {
    const threadId = input.threadId;
    const attachments: AttachmentRef[] = [];
    const images: { type: "image"; data: string; mimeType: string }[] = [];
    const notes: string[] = [];

    for (const attId of input.attachmentIds ?? []) {
      const att = this.db.getAttachment(attId);
      if (!att || !fs.existsSync(att.path)) continue;
      attachments.push(att);
      if (att.mimeType.startsWith("image/")) {
        images.push({
          type: "image",
          data: fs.readFileSync(att.path).toString("base64"),
          mimeType: att.mimeType,
        });
      } else {
        notes.push(`[用户上传文件: ${att.name} | 路径: ${att.path}]`);
      }
    }

    const combinedText = [input.text.trim(), ...notes].filter(Boolean).join("\n\n");
    if (!combinedText && images.length === 0) throw new Error("消息内容不能为空");

    const userMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId,
      role: "user",
      text: input.text.trim() || (attachments.length > 0 ? "[附件]" : ""),
      thinking: null,
      toolCalls: [],
      attachments,
      usage: null,
      createdAt: new Date().toISOString(),
    };
    this.db.appendMessage(userMsg);
    this.bus.broadcastThread(threadId, {
      type: "message.committed",
      payload: { threadId, message: userMsg },
    });

    const summary = this.db.getThreadSummary(threadId);
    if (summary && (summary.title === "新会话" || summary.title === "未命名会话") && input.text.trim()) {
      this.db.updateThread(threadId, {
        title: input.text.trim().replace(/\s+/g, " ").slice(0, 32),
      });
    }

    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();

    if (managed.activeTurn) {
      // ACP 没有 steering：跑着的时候先排队，当前回合结束后由 drainQueue 发出。
      managed.queue.push({ text: combinedText, images });
      this.db.updateThread(threadId, { status: "running", lastError: null });
      this.broadcastShellSnapshot();
      return { disposition: "queued", message: userMsg };
    }

    this.startTurn(managed, { text: combinedText, images });
    return { disposition: "started", message: userMsg };
  }

  /** 发起一轮 ACP 回合。 */
  private startTurn(managed: ManagedAgySession, input: QueuedPrompt): void {
    const threadId = managed.threadId;
    this.db.updateThread(threadId, { status: "running", lastError: null });
    this.broadcastShellSnapshot();

    managed.settledExternally = false;
    const previousStats = this.db.getContextStats(threadId);
    const turn: ActiveTurn = {
      messageId: crypto.randomUUID(),
      text: "",
      thinking: "",
      toolCalls: new Map(),
      toolStartedAt: new Map(),
      startedAt: Date.now(),
      usage: null,
      contextUsed: previousStats.contextTokens,
      contextWindow: previousStats.contextWindow || 1_048_576,
    };
    managed.activeTurn = turn;

    const prompt: Array<Record<string, unknown>> = [];
    if (input.text) prompt.push({ type: "text", text: input.text });
    for (const image of input.images) prompt.push(image);

    void managed.proc
      .request<{ stopReason?: string; usage?: Record<string, number> }>(
        "session/prompt",
        { sessionId: managed.sessionId, prompt },
        PROMPT_TIMEOUT_MS,
      )
      .then((result) => {
        // 用 turn 引用身份判定归属：即使外部中断/收尾后立刻起了下一轮，旧回合迟到的回包也不能误伤新回合。
        if (managed.activeTurn !== turn || managed.settledExternally) return;
        this.health.mark(managed.accountId, "ok");
        this.finishTurn(managed, result?.usage ?? null, null);
        this.db.updateThread(threadId, { status: "idle", lastError: null });
        this.broadcastShellSnapshot();
        this.emitSettled(threadId, "completed", null);
        managed.lastActivityAt = Date.now();
      })
      .catch((error: unknown) => {
        if (managed.activeTurn !== turn || managed.settledExternally) return;
        const message = error instanceof Error ? error.message : String(error);
        if (isAccountDisabledError(message)) {
          this.health.mark(managed.accountId, "disabled", message);
        }
        this.finishTurn(managed, null, message);
        this.db.updateThread(threadId, { status: "error", lastError: message });
        this.broadcastShellSnapshot();
        this.emitSettled(threadId, "failed", message);
        managed.lastActivityAt = Date.now();
      })
      .finally(() => this.drainQueue(managed));
  }

  /** 当前回合结束后自动发出排队中的下一条；队列空了就停下。 */
  private drainQueue(managed: ManagedAgySession): void {
    if (managed.proc.isClosed || managed.activeTurn) return;
    const next = managed.queue.shift();
    if (next) this.startTurn(managed, next);
  }

  async abortThread(threadId: string): Promise<void> {
    const managed = this.sessions.get(threadId);
    if (!managed) {
      this.db.updateThread(threadId, { status: "interrupted" });
      this.broadcastShellSnapshot();
      return;
    }
    managed.lastActivityAt = Date.now();
    managed.settledExternally = true;
    this.clearPendingPermissions(managed);
    this.db.clearPendingRequestsForThread(threadId);
    managed.queue.length = 0;
    if (managed.sessionId) {
      managed.proc.notify("session/cancel", { sessionId: managed.sessionId });
    }
    this.finishTurn(managed, null, "已中断");
    this.db.updateThread(threadId, { status: "interrupted" });
    this.broadcastShellSnapshot();
  }

  /** ACP 没有上下文压缩；清空上下文 = 丢掉 agy 会话，下一轮重新 session/new。 */
  async clearThreadContext(threadId: string): Promise<void> {
    this.disposeSession(threadId);
    this.db.updateThread(threadId, { agySessionId: null });
    this.db.clearContextStats(threadId);
    this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
  }

  async updateModel(threadId: string, modelId: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    await this.setConfigOption(managed, "model", modelId);
    this.db.updateThread(threadId, { modelId, provider: "agy" });
    this.broadcastShellSnapshot();
  }

  respondPermission(threadId: string, requestId: string, value: string): boolean {
    const managed = this.sessions.get(threadId);
    const pending = managed?.pendingPermissions.get(requestId);
    if (!managed || !pending) return false;
    // 手机端传回来的是「选项文案」（Allow / Deny），这里再映射回 ACP 的 optionId。
    const wanted = value.trim().toLowerCase();
    const matched = pending.isQuestion
      ? (pending.options.find((option) => option.optionId.toLowerCase() === wanted) ??
        pending.options.find((option) => option.name.toLowerCase() === wanted))
      : (pending.options.find((option) => option.optionId.toLowerCase() === wanted) ??
        pending.options.find((option) => option.name.toLowerCase() === wanted) ??
        pending.options.find((option) => option.kind === "allow_once") ??
        pending.options.find((option) => option.kind === "allow_always") ??
        pending.options[0]);
    if (!matched) {
      managed.pendingPermissions.delete(requestId);
      clearTimeout(pending.timer);
      this.db.deletePendingRequest(requestId);
      pending.resolve({ outcome: { outcome: "cancelled" } });
      return false;
    }
    const optionId = matched.optionId;
    managed.pendingPermissions.delete(requestId);
    clearTimeout(pending.timer);
    this.db.deletePendingRequest(requestId);
    pending.resolve({ outcome: { outcome: "selected", optionId } });
    this.db.updateThread(threadId, { status: "running" });
    this.broadcastShellSnapshot();
    return true;
  }

  shutdown(): void {
    clearInterval(this.reaper);
    for (const threadId of [...this.sessions.keys()]) this.disposeSession(threadId);
  }

  private reapIdle(): void {
    const now = Date.now();
    const cutoff = now - IDLE_REAP_MS;
    // 无运行中工具时若静默超过 10 分钟，视为 provider/流卡死；
    // 若已有工具标着 running（如 Gradle 编译、长测试套可能长时间无中间输出），交由 PROMPT_TIMEOUT_MS 兜底，不误杀。
    const stallCutoff = now - Math.max(this.config.turnStallMs * 3, 10 * 60_000);
    for (const [threadId, managed] of this.sessions) {
      if (!managed.activeTurn) {
        if (managed.lastActivityAt < cutoff) this.disposeSession(threadId);
        continue;
      }
      if (managed.lastActivityAt >= stallCutoff) continue;
      if (managed.pendingPermissions.size > 0) continue;
      if (this.db.getLatestPendingRequest(threadId)) continue;
      const hasRunningTool = [...managed.activeTurn.toolCalls.values()].some(
        (call) => call.status === "running",
      );
      if (hasRunningTool) continue;
      this.forceSettleStalledTurn(managed);
    }
  }

  /** 卡住的回合：取消 ACP 侧请求，提交已有文本并标成 error。 */
  private forceSettleStalledTurn(managed: ManagedAgySession): void {
    const threadId = managed.threadId;
    const message = "这个回合长时间没有任何输出，已自动结束（可能是 provider 异常）";
    console.warn(`[AgySessionManager] 收尾卡住的回合 ${threadId}`);
    managed.settledExternally = true;
    this.clearPendingPermissions(managed);
    if (managed.sessionId) {
      managed.proc.notify("session/cancel", { sessionId: managed.sessionId });
    }
    this.finishTurn(managed, null, message);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, { status: "error", lastError: message });
    this.broadcastShellSnapshot();
    this.emitSettled(threadId, "failed", message);
    managed.queue.length = 0;
  }

  private onNotification(managed: ManagedAgySession, method: string, params: unknown): void {
    // 任何来自 agy 的通知都算「还活着」的证据：跑长命令时只有 tool_call_update 心跳，
    // 若按回合起点计时，reapIdle 会在 10 分钟后误杀正在跑测试的回合。
    managed.lastActivityAt = Date.now();
    if (method !== "session/update") return;
    const update = (params as { update?: Record<string, unknown> })?.update;
    if (!update) return;
    const kind = update.sessionUpdate as string | undefined;
    const turn = managed.activeTurn;

    if (kind === "agent_message_chunk") {
      const text = chunkText(update.content);
      if (turn && text) {
        turn.text += text;
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (kind === "agent_thought_chunk") {
      const text = chunkText(update.content);
      if (turn && text) {
        turn.thinking += text;
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (kind === "tool_call" || kind === "tool_call_update") {
      if (!turn) return;
      const shouldFlushImmediately = this.upsertToolCall(turn, update as AcpToolCall);
      if (shouldFlushImmediately) {
        this.flushStream(managed);
      } else {
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (kind === "config_option_update") {
      const options = (update.configOptions as readonly AcpConfigOption[] | undefined) ?? [];
      if (options.length > 0) managed.configOptions = options;
      const model = options.find((option) => option.category === "model")?.currentValue;
      if (model && model !== managed.modelId) {
        managed.modelId = model;
        this.db.updateThread(managed.threadId, { modelId: model, provider: "agy" });
        this.broadcastShellSnapshot();
      }
      const thought = options.find((option) => option.category === "thought_level")?.currentValue;
      if (thought) {
        this.db.updateThread(managed.threadId, { thinkingLevel: thought as ThinkingLevel });
      }
      return;
    }

    if (kind === "current_mode_update") {
      const modeId = update.currentModeId;
      if (typeof modeId === "string" && modeId) {
        managed.currentModeId = modeId;
        this.db.updateThread(managed.threadId, { agyMode: modeId });
      }
      return;
    }

    if (kind === "usage_update" && turn) {
      turn.contextUsed = Number(update.used ?? turn.contextUsed);
      turn.contextWindow = Number(update.size ?? turn.contextWindow);
      return;
    }

    if (kind === "plan" && turn) {
      // ACP 的 plan 条目直接映射成 Todo 卡片。
      const entries = (update.entries as readonly { content?: string; status?: string }[]) ?? [];
      if (entries.length > 0) {
        const todos = entries.map((entry, index) => ({
          id: index + 1,
          subject: entry.content ?? "",
          description: "",
          activeForm: entry.content ?? "",
          status: planStatus(entry.status),
        }));
        this.db.setTodos(managed.threadId, todos);
        this.bus.broadcastThread(managed.threadId, {
          type: "todos.updated",
          payload: { threadId: managed.threadId, todos },
        });
      }
    }
  }

  private async onAgentRequest(
    managed: ManagedAgySession,
    method: string,
    params: unknown,
  ): Promise<unknown> {
    // Agent → Client 的请求同样是活性证据（权限卡片 / 原生提问期间不该被收尾）。
    managed.lastActivityAt = Date.now();
    if (method !== "session/request_permission") return {};
    const payload = params as {
      toolCall?: AcpToolCall;
      options?: readonly { optionId?: string; name?: string; kind?: string }[];
    };
    const options = (payload.options ?? [])
      .map((option) => ({
        optionId: String(option.optionId ?? ""),
        name: String(option.name ?? option.optionId ?? ""),
        kind: String(option.kind ?? ""),
      }))
      .filter((option) => option.optionId);

    // agy 把「原生提问」也塞进 request_permission：toolCallId 以 interaction_ 开头，
    // options 是候选项而不是批准/拒绝，所以不能走自动批准策略。
    const isQuestion = (payload.toolCall?.toolCallId ?? "").startsWith("interaction_");

    const allowOption =
      options.find((option) => option.kind === "allow_once") ??
      options.find((option) => option.kind === "allow_always") ??
      options.find((option) => /allow|approve/i.test(option.name));

    // accept-edits 模式下文件编辑自动放行，命令仍然会问（与 t3code 的策略一致）。
    const modeAllowsEdits = managed.currentModeId === "accept-edits";
    const editsOnly = (payload.toolCall?.kind ?? "").toLowerCase().includes("edit");

    const autoApprove =
      managed.permission === "auto" ||
      (managed.permission !== "ask" && this.config.agyAutoApprove);
    // plan 模式下 agy 只是「规划」，但工具请求仍会走到这里：一律放行让它自由规划。
    const planMode = managed.currentModeId === "plan";
    if (!isQuestion && (autoApprove || planMode || (modeAllowsEdits && editsOnly))) {
      if (!allowOption) {
        return { outcome: { outcome: "cancelled" } };
      }
      return { outcome: { outcome: "selected", optionId: allowOption.optionId } };
    }

    // 手机端批准之前先记录下来，App 里就是一个待确认卡片。
    const requestId = crypto.randomUUID();
    this.db.savePendingRequest({
      id: requestId,
      threadId: managed.threadId,
      method: "confirm",
      title: payload.toolCall?.title ?? payload.toolCall?.name ?? "Antigravity 请求权限",
      message: typeof payload.toolCall?.rawInput === "object"
        ? JSON.stringify(payload.toolCall?.rawInput).slice(0, 400)
        : null,
      options: options.map((option) => option.name),
      placeholder: null,
      prefill: null,
      createdAt: new Date().toISOString(),
    });
    this.db.updateThread(managed.threadId, { status: "waiting" });
    this.bus.broadcastThread(managed.threadId, {
      type: "ui.request",
      payload: { threadId: managed.threadId, requestId },
    });
    this.broadcastShellSnapshot();

    return new Promise<unknown>((resolve) => {
      const timer = setTimeout(() => {
        managed.pendingPermissions.delete(requestId);
        this.db.deletePendingRequest(requestId);
        if (isQuestion || options.length === 0) {
          resolve({ outcome: { outcome: "cancelled" } });
          return;
        }
        const deny =
          options.find((option) => option.kind === "reject_once") ??
          options.find((option) => /deny|cancel|reject/i.test(option.name));
        if (!deny) {
          resolve({ outcome: { outcome: "cancelled" } });
          return;
        }
        resolve({ outcome: { outcome: "selected", optionId: deny.optionId } });
      }, PERMISSION_TIMEOUT_MS);
      managed.pendingPermissions.set(
        requestId,
        { requestId, options, isQuestion, resolve, timer },
      );
    });
  }

  private finishTurn(
    managed: ManagedAgySession,
    usage: Record<string, number> | null,
    errorMessage: string | null,
  ): void {
    this.clearStreamFlushTimer(managed);
    const turn = managed.activeTurn;
    if (!turn) return;
    (managed as { activeTurn: ActiveTurn | null }).activeTurn = null;

    const text = turn.text.trim();
    const thinking = turn.thinking.trim();
    const toolCalls = [...turn.toolCalls.values()];
    const usageRecord = usage
      ? {
          inputTokens: Number(usage.inputTokens ?? 0),
          cachedTokens: Number(usage.cachedReadTokens ?? 0),
          outputTokens: Number(usage.outputTokens ?? 0),
          costUsd: 0,
        }
      : turn.usage;

    const committed: ThreadMessage = {
      id: turn.messageId,
      threadId: managed.threadId,
      role: "assistant",
      text: text || (errorMessage ? `⚠️ ${errorMessage}` : ""),
      thinking: thinking || null,
      toolCalls,
      attachments: [],
      usage: usageRecord,
      createdAt: new Date().toISOString(),
    };

    if (committed.text || committed.thinking || committed.toolCalls.length > 0) {
      this.db.appendMessage(committed);
      if (text) this.db.updateThread(managed.threadId, { latestAssistantPreview: text.slice(0, 120) });
      this.bus.broadcastThread(managed.threadId, {
        type: "message.committed",
        payload: { threadId: managed.threadId, message: committed },
      });
    }

    if (usageRecord || turn.contextWindow > 0) {
      const inputTokens = usageRecord?.inputTokens ?? turn.contextUsed;
      const cachedTokens = usageRecord?.cachedTokens ?? 0;
      this.db.setContextStats(managed.threadId, {
        contextTokens: turn.contextUsed || inputTokens,
        contextWindow: turn.contextWindow,
        contextPercent:
          turn.contextWindow > 0
            ? Math.min(100, ((turn.contextUsed || inputTokens) / turn.contextWindow) * 100)
            : 0,
        turnInputTokens: inputTokens,
        turnCachedTokens: cachedTokens,
        turnCacheHitRate:
          inputTokens + cachedTokens > 0 ? (cachedTokens / (inputTokens + cachedTokens)) * 100 : 0,
        totalInputTokens: inputTokens,
        totalCachedTokens: cachedTokens,
        totalOutputTokens: usageRecord?.outputTokens ?? 0,
        cumulativeCacheHitRate:
          inputTokens + cachedTokens > 0 ? (cachedTokens / (inputTokens + cachedTokens)) * 100 : 0,
        totalCostUsd: 0,
      });
      this.bus.broadcastThread(managed.threadId, {
        type: "context.updated",
        payload: { threadId: managed.threadId },
      });
    }

    this.bus.broadcastThread(managed.threadId, {
      type: "stream.delta",
      payload: { threadId: managed.threadId, liveStream: null },
    });
  }

  private upsertToolCall(turn: ActiveTurn, call: AcpToolCall): boolean {
    const toolCallId = call.toolCallId ?? call.title ?? crypto.randomUUID();
    const existing = turn.toolCalls.get(toolCallId);
    const rawOutput = call.rawOutput as { output?: string } | undefined;
    const contentText = describeToolContent(call.content);
    const status = toolStatus(call.status);

    if (!turn.toolStartedAt.has(toolCallId)) {
      turn.toolStartedAt.set(toolCallId, Date.now());
    }
    const startedAt = turn.toolStartedAt.get(toolCallId) ?? Date.now();
    const argsJson = existing?.argsJson ?? JSON.stringify(call.rawInput ?? {}).slice(0, TOOL_ARGS_LIMIT);
    turn.toolCalls.set(toolCallId, {
      toolCallId,
      toolName: existing?.toolName ?? call.name ?? call.kind ?? "tool",
      argsSummary: existing?.argsSummary ?? summarizeArgs(call.rawInput),
      argsJson,
      status,
      resultText: boundToolText(rawOutput?.output ?? contentText ?? existing?.resultText ?? null),
      durationMs: existing?.durationMs ?? (status === "completed" ? Date.now() - startedAt : null),
    });
    // 新工具出现或状态终结时立刻推一帧，避免卡片出现/结束延迟；中间输出走 50ms 合并节流。
    return !existing || existing.status !== status;
  }

  private scheduleStreamFlush(managed: ManagedAgySession): void {
    if (managed.streamFlushTimer) return;
    managed.streamFlushTimer = setTimeout(() => {
      managed.streamFlushTimer = null;
      this.flushStream(managed);
    }, STREAM_FLUSH_INTERVAL_MS);
    managed.streamFlushTimer.unref();
  }

  private flushStream(managed: ManagedAgySession): void {
    this.clearStreamFlushTimer(managed);
    const turn = managed.activeTurn;
    if (!turn) return;
    this.bus.broadcastThread(managed.threadId, {
      type: "stream.delta",
      payload: {
        threadId: managed.threadId,
        liveStream: {
          activeMessageId: turn.messageId,
          text: turn.text,
          thinking: turn.thinking,
          toolCalls: [...turn.toolCalls.values()],
        },
      },
    });
  }

  private onProcessExit(managed: ManagedAgySession, reason: string): void {
    this.clearStreamFlushTimer(managed);
    this.clearPendingPermissions(managed);
    this.db.clearPendingRequestsForThread(managed.threadId);
    this.sessions.delete(managed.threadId);
    const summary = this.db.getThreadSummary(managed.threadId);
    if (!summary) return;
    if (summary.status === "running" || summary.status === "waiting") {
      this.finishTurn(managed, null, reason);
      this.db.updateThread(managed.threadId, { status: "error", lastError: reason });
      this.broadcastShellSnapshot();
    }
  }

  private emitSettled(threadId: string, kind: "completed" | "failed", body: string | null): void {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) return;
    this.bus.broadcastAll({
      type: "thread.settled",
      payload: {
        threadId,
        kind,
        title: summary.title,
        body: body ?? summary.latestAssistantPreview ?? "已完成，点击查看结果",
      },
    });
  }

  private broadcastShellSnapshot(): void {
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: this.db.listThreadSummaries(false) },
    });
  }
}

export type AcpToolContent = {
  readonly type?: string;
  readonly text?: string;
  readonly path?: string;
  readonly oldText?: string;
  readonly newText?: string;
  readonly patch?: { readonly format?: string; readonly text?: string };
  readonly content?: { readonly type?: string; readonly text?: string };
};

/** agy 的 tool content 既可能是纯文本，也可能是 diff（write_file / replace）。 */
export function describeToolContent(content: readonly AcpToolContent[] | undefined): string {
  if (!content || content.length === 0) return "";
  const parts: string[] = [];
  for (const entry of content) {
    if (!entry) continue;
    if (entry.type === "diff") {
      const path = entry.path ?? "(unknown)";
      const patchText =
        entry.patch?.format === "omitted"
          ? ""
          : (entry.patch?.text ??
            [entry.oldText ? `- ${entry.oldText}` : "", entry.newText ? `+ ${entry.newText}` : ""]
              .filter(Boolean)
              .join("\n"));
      parts.push(`编辑文件: ${path}${patchText ? `\n${patchText}` : ""}`);
      continue;
    }
    const text = entry.content?.text ?? entry.text ?? "";
    if (text) parts.push(text);
  }
  return parts.join("\n");
}

function boundToolText(text: string | null, limit = TOOL_TEXT_LIMIT): string | null {
  if (!text) return null;
  if (text.length <= limit) return text;
  return `[输出过长已截断，仅保留最后 ${limit} 字符]\n${text.slice(-limit)}`;
}

function planStatus(value: string | undefined): "pending" | "in_progress" | "completed" {
  if (value === "completed") return "completed";
  if (value === "in_progress") return "in_progress";
  return "pending";
}

function toolStatus(value: string | undefined): ToolCallRecord["status"] {
  if (value === "completed") return "completed";
  if (value === "failed") return "error";
  return "running";
}

function chunkText(content: unknown): string {
  if (typeof content === "string") return content;
  const item = content as { type?: string; text?: string } | undefined;
  return item?.text ?? "";
}

function summarizeArgs(rawInput: unknown): string {
  if (!rawInput || typeof rawInput !== "object") return "";
  const record = rawInput as Record<string, unknown>;
  const preferred =
    record.path ?? record.AbsolutePath ?? record.file_path ??
    record.CommandLine ?? record.command ?? record.toolSummary ?? record.Query;
  if (typeof preferred === "string") return preferred.slice(0, 160);
  const first = Object.values(record).find((value) => typeof value === "string");
  return typeof first === "string" ? first.slice(0, 160) : JSON.stringify(record).slice(0, 160);
}
