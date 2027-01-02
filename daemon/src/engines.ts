import crypto from "node:crypto";
import os from "node:os";
import path from "node:path";
import type { ChannelRegistry } from "./channels/ChannelRegistry.ts";
import type { DaemonConfig } from "./config.ts";
import type { KeyCodeDatabase } from "./db.ts";
import { AgyCapabilitiesService } from "./agy/AgyCapabilitiesService.ts";
import {
  cleanModelDisplayLabel,
  formatChannelEndpointLabel,
  formatEngineFallbackName,
  planHandoffNoticeUpdate,
  type HandoffNoticeSpec,
} from "./handoffNotice.ts";
import type { AgySessionManager } from "./agy/AgySessionManager.ts";
import type { AgyHubSessionManager } from "./agyHub/AgyHubSessionManager.ts";
import {
  buildEmptySwarmSnapshot,
  listRecentSwarms,
  parseSidecarSwarmUri,
  readSwarmMemberTranscriptFromDisk,
  readSwarmScreenshotAsset,
  readSwarmSnapshotForConversation,
  resolveSwarmMember,
  type ParsedSidecarSwarmUri,
  type SwarmMemberTranscriptResult,
  type SwarmScreenshotAsset,
  type SwarmSnapshot,
  type SwarmSnapshotQueryOptions,
} from "./agyHub/HubSwarmReader.ts";
import { AgySubagentError } from "./agy/subagentTranscript.ts";
import type { HubConnectClient } from "./agyHub/HubConnectClient.ts";
import type { HubAccountManager } from "./agyHub/HubAccountManager.ts";
import {
  parseHubQuotaResponse,
  type AgyAccountQuota,
  type AgyRuntimeSpec,
} from "./agy/quota.ts";
import {
  CliHarnessSessionManager,
  type CliHarnessDriver,
  type HarnessModelDescriptor,
} from "./harness/CliHarnessSessionManager.ts";
import type { DaemonEventBus } from "./pi/runtime.ts";
import { resolveCommandShell } from "./platform.ts";
import type { PiSessionManager } from "./pi/PiSessionManager.ts";
import {
  isPlaceholderThreadTitle,
  type ThreadTitleService,
} from "./titles/ThreadTitleService.ts";
import type {
  LiveStreamState,
  SlashCommandDescriptor,
  ThinkingLevel,
  ThreadEngine,
  ThreadMessage,
  ThreadSummary,
  TodoItem,
} from "./types.ts";

interface MessageInput {
  readonly threadId: string;
  readonly text: string;
  readonly mode: "auto" | "steer" | "follow_up";
  readonly attachmentIds?: readonly string[];
}

function isCliHarness(engine: ThreadEngine): engine is CliHarnessDriver {
  return engine === "claude" || engine === "codex";
}

/**
 * 按会话分派到对应引擎：`pi`、`agy`（Antigravity ACP）、`claude`（Claude Code CLI）或 `codex`（OpenAI Codex CLI）。
 * 路由层只认这一层，因此新增引擎不需要改核心 HTTP 协议。
 */
export class EngineRouter {
  private readonly db: KeyCodeDatabase;
  private readonly pi: PiSessionManager;
  private readonly agy: AgySessionManager;
  private readonly agyHub?: AgyHubSessionManager;
  private readonly harness: CliHarnessSessionManager;
  private readonly channels?: ChannelRegistry;
  private titleService?: ThreadTitleService;

  constructor(
    config: DaemonConfig,
    db: KeyCodeDatabase,
    bus: DaemonEventBus,
    pi: PiSessionManager,
    agy: AgySessionManager,
    channels?: ChannelRegistry,
    harness?: CliHarnessSessionManager,
    titleService?: ThreadTitleService,
    agyHub?: AgyHubSessionManager,
  ) {
    this.db = db;
    this.pi = pi;
    this.agy = agy;
    this.channels = channels;
    this.harness = harness ?? new CliHarnessSessionManager(config, db, bus, channels);
    this.titleService = titleService;
    this.agyHub = agyHub;
    if (this.agyHub) {
      const hubClient = this.agyHub.getClient();
      const hostHome = path.resolve(os.homedir());
      let cachedHubIdentity: { readonly email: string; readonly at: number } | null = null;
      this.agy.setHubQuotaProvider(async (account, previous) => {
        const isHostHome = path.resolve(account.homePath) === hostHome;
        const acctEmail = account.email.trim().toLowerCase();
        const now = Date.now();
        // 非宿主目录的影子账号先用 30s 缓存的 Hub 邮箱快速拦截，避免每轮 10s 刷新产生多余 RPC
        if (!isHostHome && cachedHubIdentity && now - cachedHubIdentity.at < 30_000) {
          if (cachedHubIdentity.email && acctEmail && cachedHubIdentity.email !== acctEmail) {
            return null;
          }
        }
        const alive = await hubClient.checkHealth().catch(() => false);
        if (!alive) return null;
        const t0 = Date.now();
        if (!isHostHome) {
          const userStatus = await hubClient.getUserStatus().catch(() => null);
          const usObj =
            userStatus && typeof userStatus.userStatus === "object" && userStatus.userStatus !== null
              ? (userStatus.userStatus as Record<string, unknown>)
              : null;
          const hubEmail = typeof usObj?.email === "string" ? usObj.email.trim().toLowerCase() : "";
          cachedHubIdentity = { email: hubEmail, at: Date.now() };
          if (hubEmail && acctEmail && hubEmail !== acctEmail) {
            return null;
          }
          const quotaSummary = await hubClient.retrieveUserQuotaSummary();
          const latencyMs = Math.max(1, Date.now() - t0);
          return parseHubQuotaResponse({
            accountId: account.id,
            quotaSummary,
            userStatus,
            previous,
            requestedAtMs: Date.now(),
            latencyMs,
          });
        }
        const [quotaSummary, userStatus] = await Promise.all([
          hubClient.retrieveUserQuotaSummary(),
          hubClient.getUserStatus().catch(() => null),
        ]);
        const latencyMs = Math.max(1, Date.now() - t0);
        const usObj =
          userStatus && typeof userStatus.userStatus === "object" && userStatus.userStatus !== null
            ? (userStatus.userStatus as Record<string, unknown>)
            : null;
        const hubEmail = typeof usObj?.email === "string" ? usObj.email.trim().toLowerCase() : "";
        if (hubEmail) cachedHubIdentity = { email: hubEmail, at: Date.now() };
        return parseHubQuotaResponse({
          accountId: account.id,
          quotaSummary,
          userStatus,
          previous,
          requestedAtMs: Date.now(),
          latencyMs,
        });
      });
    }
  }

  getHubClient(): HubConnectClient | null {
    return this.agyHub?.getClient() ?? null;
  }

  getHubAccountManager(): HubAccountManager | null {
    return this.agyHub?.getAccountManager() ?? null;
  }

  getHubAvailableModelIds(): string[] {
    return this.agyHub?.getAvailableModelIds() ?? [];
  }

  async queryHubDirectQuota(): Promise<AgyAccountQuota | null> {
    const hubClient = this.getHubClient();
    if (!hubClient) return null;
    const alive = await hubClient.checkHealth().catch(() => false);
    if (!alive) return null;
    const t0 = Date.now();
    try {
      const [quotaSummary, userStatus] = await Promise.all([
        hubClient.retrieveUserQuotaSummary(),
        hubClient.getUserStatus().catch(() => null),
      ]);
      const latencyMs = Math.max(1, Date.now() - t0);
      return parseHubQuotaResponse({
        accountId: "hub-default",
        quotaSummary,
        userStatus,
        requestedAtMs: Date.now(),
        latencyMs,
      });
    } catch {
      return null;
    }
  }

  setTitleService(titleService: ThreadTitleService): void {
    this.titleService = titleService;
  }
  isHubThread(threadId: string): boolean {
    if (!this.agyHub) return false;
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || summary.engine !== "agy") return false;
    return this.isHubChannel(summary.channelId);
  }

  private isHubChannel(channelId: string | null | undefined): boolean {
    if (!this.agyHub || !channelId) return false;
    const ch = this.channels?.getChannel(channelId);
    if (ch) return ch.config.transport === "hub";
    return channelId === this.agyHub.channelId;
  }

  /**
   * 切换会话渠道 / 引擎（pi ⇄ agy 或同驱动不同渠道档案）。
   *
   * 跨引擎时两套上下文互不相通，所以切换时：
   * - 杀掉旧引擎的子进程，清掉它自己的会话句柄（pi session 文件、agy sessionId）
   * - 把最近的对话压成一段摘要写进 `context_seed`，新引擎建立会话时注入系统提示
   */
  async switchEngine(
    threadId: string,
    input: {
      readonly engine?: ThreadEngine;
      readonly channelId?: string | null;
      readonly agyAccount?: string | null;
      readonly carryHistory?: boolean;
    },
  ): Promise<ThreadSummary> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (summary.status === "running") {
      throw new Error("会话正在运行，请先中断再切换渠道");
    }

    const explicitChannel = input.channelId?.trim()
      ? this.channels?.getChannel(input.channelId.trim()) ?? null
      : null;
    if (input.channelId?.trim() && this.channels && !explicitChannel) {
      throw new Error(`渠道不存在: ${input.channelId}`);
    }
    if (explicitChannel && !explicitChannel.enabled) {
      throw new Error(`渠道已停用: ${explicitChannel.name}`);
    }

    const resolvedChannel =
      explicitChannel ??
      (input.engine ? this.channels?.resolveChannel(null, input.engine) : null) ??
      null;
    const targetEngine: ThreadEngine = resolvedChannel?.driver ?? input.engine ?? summary.engine;
    const targetChannelId = resolvedChannel?.id ?? input.channelId?.trim() ?? targetEngine;

    const targetIsHub = this.isHubChannel(targetChannelId);
    if (targetEngine === "agy" && !targetIsHub && !this.agy.isAvailable()) {
      throw new Error("宿主机没有可用的 Antigravity 运行时或账号");
    }

    const sameEngine = summary.engine === targetEngine;
    const sameChannel = (summary.channelId ?? summary.engine) === targetChannelId;
    const sourceIsHub = this.isHubThread(threadId);
    const transportChanged = sourceIsHub !== targetIsHub;
    const useManagedAgy = this.agy.managedRuntime.resolveInstallation() !== null;
    const nextAgyAccount =
      targetEngine === "agy" && !useManagedAgy
        ? (input.agyAccount?.trim() ||
          (sameEngine ? summary.agyAccount : null) ||
          resolvedChannel?.config.defaultAccountId ||
          this.agy.getDefaultAccountId() ||
          null)
        : null;
    if (targetEngine === "agy" && nextAgyAccount) {
      const enabled = this.agy.listAccounts().some((acc) => acc.id === nextAgyAccount);
      if (!enabled) {
        throw new Error(`Antigravity 账号不可用或已停用: ${nextAgyAccount}`);
      }
    }
    const sameAccount = (summary.agyAccount ?? null) === nextAgyAccount;
    if (sameEngine && sameChannel && sameAccount) return summary;

    // 旧引擎的进程必须停掉，否则两边会同时持有同一个工作目录的会话。
    this.disposeSession(threadId);

    const seed =
      input.carryHistory === false || (sameEngine && !transportChanged)
        ? null
        : buildContextSeed(this.db.listMessagesTail(threadId, 40));
    // pi 与 agy 的模型命名空间完全不同（agy 的 provider 是 "agy"），
    // 所以切换时要把 pi 的选择存起来、把目标引擎的选择恢复出来，
    // 否则 pi 会拿着 agy 的模型名启动不起来。
    const leavingPi = summary.engine === "pi" && targetEngine !== "pi";
    const enteringPi = summary.engine !== "pi" && targetEngine === "pi";
    const piSaved = this.db.getPiModelSelection(threadId);
    const channelDefaultProvider = resolvedChannel?.config.defaultProvider ?? null;
    const rawChannelDefaultModelId = resolvedChannel?.config.defaultModelId ?? null;
    const normalizedHubDefaults =
      targetIsHub && this.agyHub
        ? this.agyHub.normalizeInitialModelAndThinking({
            modelId: !sameEngine || !sameChannel ? rawChannelDefaultModelId : summary.modelId,
            thinkingLevel: !sameChannel ? (resolvedChannel?.config.defaultThinkingLevel ?? null) : summary.thinkingLevel,
            channelId: targetChannelId,
          })
        : null;
    const channelDefaultModelId = normalizedHubDefaults ? normalizedHubDefaults.modelId : rawChannelDefaultModelId;
    const targetSupportsModes = targetEngine === "agy" || isCliHarness(targetEngine);

    // 跨引擎或切 agy 账号解绑旧 Hub Cascade 时，标记旧 ID 已退役，避免 summaries 流克隆分身
    if ((!sameEngine || !sameAccount || transportChanged) && summary.agySessionId) {
      this.db.ignoreHubCascade(summary.agySessionId, "switched", threadId);
    }

    this.db.updateThread(threadId, {
      engine: targetEngine,
      channelId: targetChannelId,
      agyAccount: nextAgyAccount,
      // 跨引擎或切 agy 账号时会话句柄不可复用；同引擎同账号换渠道配置可保留会话句柄
      ...(!sameEngine || !sameAccount || transportChanged
        ? {
            agySessionId: null,
            harnessSessionId: null,
            agyMode: targetSupportsModes ? (resolvedChannel?.config.defaultMode ?? null) : null,
            piSessionFile: null,
          }
        : !sameChannel && targetSupportsModes && resolvedChannel?.config.defaultMode
          ? { agyMode: resolvedChannel.config.defaultMode }
          : {}),
      ...(targetSupportsModes && !sameChannel && resolvedChannel?.config.defaultPermission
        ? { agyPermission: resolvedChannel.config.defaultPermission }
        : {}),
      ...(normalizedHubDefaults && (!sameEngine || !sameChannel)
        ? { thinkingLevel: normalizedHubDefaults.thinkingLevel }
        : !sameChannel && resolvedChannel?.config.defaultThinkingLevel
          ? { thinkingLevel: resolvedChannel.config.defaultThinkingLevel }
          : {}),
      contextSeed: seed,
      status: "idle",
      lastError: null,
      ...(leavingPi
        ? { piProvider: summary.provider, piModelId: summary.modelId }
        : {}),
      // 回到 pi 时恢复它自己的模型；同 pi 换渠道优先保留当前模型；切到其它引擎时使用渠道默认模型
      ...(enteringPi
        ? {
            provider: piSaved.provider ?? channelDefaultProvider,
            modelId: piSaved.modelId ?? channelDefaultModelId,
          }
        : targetEngine === "pi"
          ? {
              provider: summary.provider ?? channelDefaultProvider,
              modelId: summary.modelId ?? channelDefaultModelId,
            }
          : {
              provider: isCliHarness(targetEngine) ? targetEngine : targetEngine === "agy" ? "agy" : null,
              modelId: !sameEngine || !sameChannel ? channelDefaultModelId : summary.modelId,
            }),
    });

    const updated = this.db.getThreadSummary(threadId);
    if (!updated) throw new Error("会话不存在");

    const fromChannelName =
      this.channels?.getChannel(summary.channelId ?? summary.engine)?.name ??
      formatEngineFallbackName(summary.engine);
    const toChannelName =
      resolvedChannel?.name ??
      this.channels?.getChannel(updated.channelId ?? updated.engine)?.name ??
      formatEngineFallbackName(updated.engine);
    const fromLabel = formatChannelEndpointLabel({
      channelName: fromChannelName,
      engine: summary.engine,
      modelName: this.resolveKnownModelName(summary.engine, summary.channelId, summary.provider, summary.modelId),
      modelId: summary.modelId,
      provider: summary.provider,
    });
    const toLabel = formatChannelEndpointLabel({
      channelName: toChannelName,
      engine: updated.engine,
      modelName: this.resolveKnownModelName(updated.engine, updated.channelId, updated.provider, updated.modelId),
      modelId: updated.modelId,
      provider: updated.provider,
    });
    const isContextHandoff = !sameEngine || transportChanged || !sameAccount;
    this.recordHandoffNotice(threadId, {
      kind: isContextHandoff ? "context_handoff" : "channel_switch",
      fromLabel,
      toLabel,
      carriedHistory: isContextHandoff && Boolean(seed),
      freshContext: isContextHandoff && !seed && input.carryHistory === false,
    });

    return updated;
  }

  private resolveKnownModelName(
    engine: ThreadEngine,
    channelId: string | null | undefined,
    provider: string | null | undefined,
    modelId: string | null | undefined,
  ): string | null {
    const id = modelId?.trim();
    if (!id) return null;
    if (engine === "agy") {
      if (this.isHubChannel(channelId) && this.agyHub) {
        const hit = this.agyHub.listHubModels().find((m) => m.modelId === id);
        if (hit?.name) return hit.name;
      }
      const agyHit = this.agy.getKnownModels().find((m) => m.modelId === id);
      if (agyHit?.name) return agyHit.name;
    } else if (isCliHarness(engine)) {
      const hit = this.harness.listModels(engine).find((m) => m.modelId === id);
      if (hit?.name) return hit.name;
    } else {
      const piModels = this.pi.getCachedCatalog().models;
      const hit =
        piModels.find((m) => m.id === id && (!provider || m.provider === provider)) ??
        piModels.find((m) => m.id === id);
      if (hit?.name) return hit.name;
    }
    return null;
  }

  private recordHandoffNotice(
    threadId: string,
    spec: HandoffNoticeSpec,
    nextChannelLabelWithModel?: string | null,
  ): void {
    const lastMessage = this.db.listMessagesTail(threadId, 1)[0] ?? null;
    const plan = planHandoffNoticeUpdate({
      hasConversationMessages: this.db.hasConversationMessages(threadId),
      lastMessage,
      next: spec,
      nextChannelLabelWithModel,
    });
    const nowIso = new Date().toISOString();
    if (plan.action === "append") {
      this.db.appendMessage({
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text: plan.text,
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: nowIso,
      });
    } else if (plan.action === "update") {
      this.db.updateMessageText(threadId, plan.messageId, plan.text, nowIso);
    } else if (plan.action === "delete") {
      this.db.deleteMessage(threadId, plan.messageId);
    }
  }

  normalizeInitialModelAndThinking(input: {
    readonly channelId?: string | null;
    readonly engine: ThreadEngine;
    readonly provider?: string | null;
    readonly modelId?: string | null;
    readonly thinkingLevel?: ThinkingLevel | null;
  }): {
    readonly provider: string | null;
    readonly modelId: string | null;
    readonly thinkingLevel: ThinkingLevel;
  } {
    if (input.engine === "agy" && this.isHubChannel(input.channelId) && this.agyHub) {
      const norm = this.agyHub.normalizeInitialModelAndThinking({
        modelId: input.modelId,
        thinkingLevel: input.thinkingLevel,
        channelId: input.channelId,
      });
      return {
        provider: input.provider ?? (norm.modelId ? "agy" : null),
        modelId: norm.modelId,
        thinkingLevel: norm.thinkingLevel,
      };
    }
    return {
      provider: input.provider ?? null,
      modelId: input.modelId ?? null,
      thinkingLevel: input.thinkingLevel ?? "medium",
    };
  }

  engineFor(threadId: string): ThreadEngine {
    return this.db.getThreadSummary(threadId)?.engine ?? "pi";
  }

  async listAgyModels(
    force = false,
  ): Promise<readonly { modelId: string; name: string; contextWindow?: number }[]> {
    return this.agy.listModels(force);
  }

  getKnownAgyModels(): readonly { readonly modelId: string; readonly name: string; readonly contextWindow?: number }[] {
    return this.agy.getKnownModels();
  }

  async runAgyTitlePrompt(input: {
    readonly modelId?: string | null;
    readonly channelId?: string | null;
    readonly systemPrompt?: string | null;
    readonly userPrompt: string;
  }): Promise<string> {
    return this.agy.runOneShotPrompt(input);
  }

  async runPiTitlePrompt(input: {
    readonly provider: string;
    readonly modelId: string;
    readonly channelId?: string | null;
    readonly systemPrompt?: string | null;
    readonly userPrompt: string;
  }): Promise<string> {
    return this.pi.runOneShotPrompt(input);
  }

  listHarnessModels(): Readonly<Record<CliHarnessDriver, readonly HarnessModelDescriptor[]>> {
    return {
      claude: this.harness.listModels("claude"),
      codex: this.harness.listModels("codex"),
    };
  }

  listAgyAccountInventory(): ReturnType<AgySessionManager["listAccountInventory"]> {
    return this.agy.listAccountInventory();
  }

  listAgyAccounts(): ReturnType<AgySessionManager["listAccounts"]> {
    return this.agy.listAccounts();
  }

  getDefaultAgyAccountId(): string | null {
    return this.agy.getDefaultAccountId();
  }

  setAgyAccountEnabled(id: string, enabled: boolean): ReturnType<AgySessionManager["setAccountEnabled"]> {
    return this.agy.setAccountEnabled(id, enabled);
  }

  setDefaultAgyAccount(id: string): ReturnType<AgySessionManager["setDefaultAccount"]> {
    return this.agy.setDefaultAccount(id);
  }

  updateAgyAccountLabel(id: string, label: string | null): ReturnType<AgySessionManager["updateAccountLabel"]> {
    return this.agy.updateAccountLabel(id, label);
  }

  deleteAgyAccount(id: string): ReturnType<AgySessionManager["deleteAccount"]> {
    return this.agy.deleteAccount(id);
  }

  getCachedAgyQuotas(): readonly AgyAccountQuota[] {
    return this.agy.getCachedQuotas();
  }

  async queryAgyAccountQuota(accountId: string, force = false): Promise<AgyAccountQuota | null> {
    return this.agy.queryAccountQuota(accountId, force);
  }

  async queryAllAgyQuotas(force = false): Promise<readonly AgyAccountQuota[]> {
    return this.agy.queryAllQuotas(force);
  }

  async refreshHubMatchedAgyQuotasIfStale(maxAgeMs = 10_000): Promise<readonly AgyAccountQuota[]> {
    return this.agy.refreshHubMatchedQuotasIfStale(maxAgeMs);
  }

  getAgyQuotaRefreshIntervalMinutes(): number {
    return this.agy.getQuotaRefreshIntervalMinutes();
  }

  setAgyQuotaRefreshIntervalMinutes(minutes: number): number {
    return this.agy.setQuotaRefreshIntervalMinutes(minutes);
  }

  startAgyQuotaAutoRefresh(): void {
    this.agy.startQuotaAutoRefresh();
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    const engine = this.engineFor(threadId);
    if (engine === "agy") return this.isHubThread(threadId) && this.agyHub ? this.agyHub.getLiveStream(threadId) : this.agy.getLiveStream(threadId);
    if (isCliHarness(engine)) return this.harness.getLiveStream(threadId);
    return this.pi.getLiveStream(threadId);
  }

  getAvailableThinkingLevels(threadId: string): readonly ThinkingLevel[] {
    const engine = this.engineFor(threadId);
    if (engine === "agy") return this.isHubThread(threadId) && this.agyHub ? this.agyHub.getAvailableThinkingLevels(threadId) : this.agy.getAvailableThinkingLevels(threadId);
    if (isCliHarness(engine)) return this.harness.getAvailableThinkingLevels(engine);
    return this.pi.getAvailableThinkingLevels(threadId);
  }

  getCachedCatalog(): ReturnType<PiSessionManager["getCachedCatalog"]> {
    return this.pi.getCachedCatalog();
  }

  async warmCatalog(cwd: string, opts: { readonly force?: boolean } = {}): Promise<void> {
    await this.pi.warmCatalog(cwd, opts);
  }

  disposeSession(threadId: string): void {
    const engine = this.engineFor(threadId);
    if (engine === "agy") {
      if (this.isHubThread(threadId) && this.agyHub) this.agyHub.disposeSession(threadId);
      else this.agy.disposeSession(threadId);
      return;
    }
    if (isCliHarness(engine)) {
      this.harness.disposeSession(threadId);
      return;
    }
    this.pi.disposeSession(threadId);
  }

  async sendMessage(input: MessageInput): Promise<{
    readonly disposition: string;
    readonly message: ThreadMessage;
  }> {
    const preTitle = this.db.getThreadSummary(input.threadId)?.title;
    const wasPlaceholder = isPlaceholderThreadTitle(preTitle);
    const engine = this.engineFor(input.threadId);
    const result =
      engine === "agy"
        ? this.isHubThread(input.threadId) && this.agyHub
          ? await this.agyHub.sendMessage(input)
          : await this.agy.sendMessage(input)
        : isCliHarness(engine)
          ? await this.harness.sendMessage(input)
          : await this.pi.sendMessage(input);
    this.titleService?.onFirstUserMessage({
      threadId: input.threadId,
      text: input.text,
      attachments: result.message.attachments,
      wasPlaceholder,
    });
    return result;
  }

  async abortThread(threadId: string): Promise<void> {
    const engine = this.engineFor(threadId);
    if (engine === "agy") {
      if (this.isHubThread(threadId) && this.agyHub) await this.agyHub.abortThread(threadId);
      else await this.agy.abortThread(threadId);
      return;
    }
    if (isCliHarness(engine)) {
      await this.harness.abortThread(threadId);
      return;
    }
    await this.pi.abortThread(threadId);
  }

  async compactThread(
    threadId: string,
    customInstructions?: string,
  ): Promise<{ readonly mode?: string; readonly message?: string } | void> {
    const engine = this.engineFor(threadId);
    if (engine === "agy" && this.isHubThread(threadId) && this.agyHub) {
      return this.agyHub.compactThread(threadId);
    }
    if (engine === "agy") {
      return this.agy.compactThread(threadId, {
        customInstructions,
        buildSummarySeed: (messages) => buildContextSeed(messages),
        runNativeCompact: async ({ homePath, sessionId }) => {
          const caps = new AgyCapabilitiesService({ hostHome: homePath });
          await caps.compactConversations({ homePath, sessionIds: [sessionId] });
        },
      });
    }
    if (isCliHarness(engine)) {
      throw new Error("当前引擎不支持手动压缩上下文，可用「清空上下文」重开会话");
    }
    await this.pi.compactThread(threadId, customInstructions);
  }

  async clearThreadContext(threadId: string): Promise<void> {
    const engine = this.engineFor(threadId);
    if (engine === "agy") {
      if (this.isHubThread(threadId) && this.agyHub) await this.agyHub.clearThreadContext(threadId);
      else await this.agy.clearThreadContext(threadId);
      return;
    }
    if (isCliHarness(engine)) {
      await this.harness.clearThreadContext(threadId);
      return;
    }
    await this.pi.clearThreadContext(threadId);
  }

  async updateModelAndThinking(input: {
    readonly threadId: string;
    readonly provider?: string;
    readonly modelId?: string;
    readonly thinkingLevel?: ThinkingLevel;
  }): Promise<{ readonly availableThinkingLevels: readonly ThinkingLevel[] }> {
    const before = this.db.getThreadSummary(input.threadId);
    const engine = before?.engine ?? this.engineFor(input.threadId);
    let result: { readonly availableThinkingLevels: readonly ThinkingLevel[] };
    if (isCliHarness(engine)) {
      result = await this.harness.updateModelAndThinking(input);
    } else if (engine !== "agy") {
      result = await this.pi.updateModelAndThinking(input);
    } else if (this.isHubThread(input.threadId) && this.agyHub) {
      if (input.modelId) await this.agyHub.updateModel(input.threadId, input.modelId);
      if (input.thinkingLevel) await this.agyHub.updateThinking(input.threadId, input.thinkingLevel);
      result = { availableThinkingLevels: this.agyHub.getAvailableThinkingLevels(input.threadId) };
    } else {
      if (input.modelId) {
        await this.agy.updateModel(input.threadId, input.modelId);
      }
      if (input.thinkingLevel) {
        await this.agy.updateThinking(input.threadId, input.thinkingLevel);
      }
      result = { availableThinkingLevels: this.agy.getAvailableThinkingLevels(input.threadId) };
    }

    const after = this.db.getThreadSummary(input.threadId);
    if (
      before &&
      after &&
      input.modelId &&
      (before.modelId !== after.modelId || before.provider !== after.provider)
    ) {
      const fromModel = cleanModelDisplayLabel({
        modelName: this.resolveKnownModelName(before.engine, before.channelId, before.provider, before.modelId),
        modelId: before.modelId,
        provider: before.provider,
      });
      const toModel = cleanModelDisplayLabel({
        modelName: this.resolveKnownModelName(after.engine, after.channelId, after.provider, after.modelId),
        modelId: after.modelId,
        provider: after.provider,
      });
      if (fromModel && toModel) {
        const toChannelName =
          this.channels?.getChannel(after.channelId ?? after.engine)?.name ??
          formatEngineFallbackName(after.engine);
        const channelWithModel = formatChannelEndpointLabel({
          channelName: toChannelName,
          engine: after.engine,
          modelName: toModel,
          modelId: after.modelId,
          provider: after.provider,
        });
        this.recordHandoffNotice(
          input.threadId,
          {
            kind: "model_switch",
            fromLabel: fromModel,
            toLabel: toModel,
          },
          channelWithModel,
        );
      }
    }
    return result;
  }

  async updateAgyPermission(threadId: string, permission: "follow" | "auto" | "ask"): Promise<void> {
    const engine = this.engineFor(threadId);
    if (engine === "pi") {
      throw new Error("Pi 引擎通过扩展策略控制交互确认，不支持在此切换 ask/auto 权限模式");
    }
    if (isCliHarness(engine)) {
      await this.harness.updatePermission(threadId, permission);
      return;
    }
    if (this.isHubThread(threadId) && this.agyHub) await this.agyHub.updatePermission(threadId, permission);
    else await this.agy.updatePermission(threadId, permission);
  }

  async updateAgyMode(threadId: string, modeId: string): Promise<void> {
    const engine = this.engineFor(threadId);
    if (isCliHarness(engine)) {
      await this.harness.updateMode(threadId, modeId);
      return;
    }
    if (this.isHubThread(threadId) && this.agyHub) await this.agyHub.updateMode(threadId, modeId);
    else await this.agy.updateMode(threadId, modeId);
  }

  agyModes(
    threadId?: string,
  ): readonly { readonly id: string; readonly name?: string; readonly description?: string }[] {
    if (threadId) {
      if (this.isHubThread(threadId) && this.agyHub) return this.agyHub.getModes();
      const engine = this.engineFor(threadId);
      if (isCliHarness(engine)) {
        return this.harness.getModes(engine);
      }
    }
    return this.agy.getModes(threadId);
  }

  /** 解析 agy 账号或默认账号对应的影子 HOME（供能力中心使用）。 */
  resolveAgyHomePath(accountId: string | null): string {
    return this.agy.resolveHomePathForAccount(accountId);
  }

  /** 应用内登录/登出复用的 agy 运行时（与拉会话时一致）。 */
  resolveAgyRuntime(): AgyRuntimeSpec {
    return this.agy.resolveRuntimeSpec();
  }

  /** 新建一个空的账号影子 HOME，登录成功后才会出现在账号列表。 */
  createAgyAccountHome(): { readonly id: string; readonly homePath: string } {
    return this.agy.createAccountHome();
  }

  /** 线程被删除时撤销它的 agy 工具桥 token。 */
  revokeAgyTools(threadId: string): boolean {
    return this.agy.revokeToolBridgeToken(threadId);
  }

  /** 原生会话分叉：Hub 走 `ForkConversation`，ACP 走 `session/fork`，不支持或失败返回 null 回退 contextSeed。 */
  async forkAgyNativeSession(
    sourceThreadId: string,
    targetCwd: string,
    forkAcpMessageId?: string | null,
    upToMessageId?: string | null,
    opts?: { readonly useHubNewWorktree?: boolean },
  ): Promise<string | null> {
    if (this.isHubThread(sourceThreadId)) {
      if (!this.agyHub) return null;
      return this.agyHub.forkHubSession(sourceThreadId, targetCwd, upToMessageId, opts);
    }
    if (upToMessageId && !forkAcpMessageId) return null;
    const forked = await this.agy.forkNativeSession(sourceThreadId, targetCwd, forkAcpMessageId);
    return forked?.sessionId ?? null;
  }

  async hydrateForkedHubThread(threadId: string, cascadeId: string): Promise<number> {
    if (!this.agyHub) return 0;
    return this.agyHub.hydrateForkedHubThread(threadId, cascadeId);
  }

  /** ACP `session/list`：agy 侧已存储的会话；无活动 agy 进程时返回 null。 */
  listAgyNativeSessions() {
    return this.agy.listNativeSessions();
  }

  /** 获取 agy 原生斜杠命令与 Skill 目录（合并 Hub 实时 60 条原生指令与 ACP 缓存）。 */
  getAgyCommands(): readonly SlashCommandDescriptor[] {
    const acpCmds = this.agy.getCachedCommands();
    const hubCmds = this.agyHub?.getCachedSlashCommands() ?? [];
    if (hubCmds.length === 0) return acpCmds;

    const acpByName = new Map<string, SlashCommandDescriptor>();
    for (const c of acpCmds) {
      acpByName.set(c.name.trim().replace(/^\/+/, "").toLowerCase(), c);
    }

    const merged: SlashCommandDescriptor[] = [];
    const seen = new Set<string>();
    for (const c of acpCmds) {
      const key = c.name.trim().replace(/^\/+/, "").toLowerCase();
      if (!key || seen.has(key)) continue;
      seen.add(key);
      merged.push(c);
    }
    for (const c of hubCmds) {
      const key = c.name.trim().replace(/^\/+/, "").toLowerCase();
      if (!key || seen.has(key)) continue;
      seen.add(key);
      merged.push({
        name: c.name,
        description: acpByName.get(key)?.description || c.description,
        source: c.source,
      });
    }
    return merged;
  }

  async ensureHubSlashCommandsLoaded(force = false): Promise<void> {
    if (!this.agyHub) return;
    await this.agyHub.refreshSlashCommands(force).catch(() => undefined);
  }

  invalidateHubSlashCommands(): void {
    this.agyHub?.invalidateSlashCommandsCache();
  }

  /** 导出任意会话为 Markdown：Hub 会话优先走原生 ConvertTrajectoryToMarkdown，其余引擎或离线回退 SQLite 拼装。 */
  async exportThreadMarkdown(threadId: string): Promise<{
    readonly threadId: string;
    readonly title: string;
    readonly filename: string;
    readonly source: "hub" | "local";
    readonly markdown: string;
  }> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    const safeBase =
      summary.title
        .replace(/[\\/:*?"<>|\r\n]+/g, "-")
        .replace(/\s+/g, "-")
        .replace(/-+/g, "-")
        .replace(/^-|-$/g, "")
        .slice(0, 60) || `thread-${threadId.slice(0, 8)}`;
    const filename = `${safeBase}.md`;

    if (this.isHubThread(threadId) && this.agyHub) {
      const hubRes = await this.agyHub.exportThreadMarkdown(threadId);
      if (hubRes) {
        return {
          threadId,
          title: summary.title,
          filename,
          source: "hub",
          markdown: hubRes.markdown,
        };
      }
    }

    const messages = this.db.listMessages(threadId);
    return {
      threadId,
      title: summary.title,
      filename,
      source: "local",
      markdown: formatThreadMessagesAsMarkdown(summary, messages),
    };
  }

  async importHubSession(
    cascadeId: string,
    hints?: { readonly title?: string | null; readonly workspaceName?: string | null },
  ): Promise<{
    readonly thread: ThreadSummary;
    readonly importedMessages: number;
    readonly alreadyImported: boolean;
  } | null> {
    if (!this.agyHub) return null;
    return this.agyHub.importHubSession(cascadeId, hints);
  }

  /** 列出当前会话下全部子代理的实时状态（支持 agy-hub / agy ACP / Pi `@tintinweb/pi-subagents`）。 */
  listAgySubagents(threadId: string) {
    const engine = this.engineFor(threadId);
    if (engine === "pi") return this.pi.listSubagents(threadId);
    if (this.isHubThread(threadId) && this.agyHub) return this.agyHub.listHubSubagents(threadId);
    if (this.isHubThread(threadId)) return { threadId, parentId: null, subagents: [] };
    if (engine !== "agy") return { threadId, parentId: null, subagents: [] };
    return this.agy.listSubagents(threadId);
  }

  /** 读取子代理的原生完整对话（支持 agy-hub / agy ACP / Pi；full=true 时加载完整文本）。 */
  async readAgySubagentTranscript(threadId: string, childId: string, full = false) {
    const engine = this.engineFor(threadId);
    if (engine === "pi") return this.pi.readSubagentTranscript(threadId, childId, full);
    if (this.isHubThread(threadId) && this.agyHub) {
      return this.agyHub.readHubSubagentTranscript(threadId, childId, full);
    }
    try {
      return this.agy.readSubagentTranscript(threadId, childId, full);
    } catch (err) {
      const summary = this.db.getThreadSummary(threadId);
      if (summary?.agySessionId && resolveSwarmMember(summary.agySessionId, childId)) {
        return readSwarmMemberTranscriptFromDisk(summary.agySessionId, childId, { full });
      }
      throw err;
    }
  }
  /** 直接向 Hub 子代理会话发送追问消息（对应 Web 子代理面板底部的输入框）。 */
  async sendAgySubagentMessage(threadId: string, childId: string, text: string): Promise<{ ok: true }> {
    if (this.isHubThread(threadId) && this.agyHub) {
      return this.agyHub.sendSubagentMessage(threadId, childId, text);
    }
    throw new Error("仅 Antigravity Hub 渠道会话支持直接向子代理发送消息");
  }

  /** 读取 Hub 单步代码变更的统一 diff（对应 Web 行内 `+N -M` 点击查看）。 */
  async getHubCodeActionDiff(threadId: string, stepIndex: number) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持代码变更 diff 预览");
    }
    return this.agyHub.getHubCodeActionDiff(threadId, stepIndex);
  }

  /** 读取 Hub 轮次级变更文件列表与原文/新文对比（对应 Web `changed-files-card` 与审查面板）。 */
  async getHubTurnDiff(threadId: string, stepIndex: number, statsOnly = false) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持轮次文件 diff 预览");
    }
    return this.agyHub.getHubTurnDiff(threadId, stepIndex, statsOnly);
  }

  /** 启动 Hub 原生 Battle Mode（Best of N 多模型隔离 Worktree 并行对比）。 */
  async startHubBattle(
    threadId: string,
    input: {
      readonly prompt: string;
      readonly models: readonly string[];
      readonly cloneStrategy?: "overlay" | "clone";
      readonly forkAtStepIndex?: number;
    },
  ) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }
    return this.agyHub.startHubBattle(threadId, input);
  }

  /** 读取当前会话的 Battle Mode 实时对比状态与各路模型输出。 */
  async getHubBattleState(threadId: string) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }
    return this.agyHub.getHubBattleState(threadId);
  }

  /** 读取 Battle Mode 某一路隔离 Worktree 相对主工作区的完整 Diff。 */
  async getHubBattleArmDiff(threadId: string, armId: string) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }
    return this.agyHub.getHubBattleArmDiff(threadId, armId);
  }

  /** 淘汰 Battle Mode 的某一路模型分支。 */
  async eliminateHubBattleArm(threadId: string, armId: string) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }
    return this.agyHub.eliminateHubBattleArm(threadId, armId);
  }

  /** 结束 Battle Mode（选定胜者并按 mergeStrategy 合回主工作区，或终止/跳过）。 */
  async endHubBattle(
    threadId: string,
    input: {
      readonly winnerConversationId?: string | null;
      readonly endType: "winner" | "tie" | "kill" | "skip";
      readonly mergeStrategy?: "safe_merge" | "overwrite" | "merge_with_conflicts" | "discard";
      readonly forceStopRunning?: boolean;
    },
  ) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }
    return this.agyHub.endHubBattle(threadId, input);
  }

  /** 读取 Hub Orchestrator（规划/执行双模型）角色候选与当前配置。 */
  async getHubOrchestratorSettings(forceRefresh = false) {
    if (!this.agyHub) {
      return {
        hubConnected: false,
        enabled: false,
        settings: { mode: "default" as const, plannerModelId: null, executorModelId: null },
        defaultPlannerModelId: null,
        defaultExecutorModelId: null,
        effectivePlannerModelId: null,
        effectivePlannerLabel: null,
        effectiveExecutorModelId: null,
        effectiveExecutorLabel: null,
        plannerCandidates: [],
        executorCandidates: [],
        orchestratorModels: [],
      };
    }
    return this.agyHub.getOrchestratorSettingsState(forceRefresh);
  }

  /** 更新 Hub Orchestrator（规划/执行双模型）配置。 */
  async updateHubOrchestratorSettings(patch: {
    readonly mode?: string | null;
    readonly plannerModelId?: string | null;
    readonly executorModelId?: string | null;
  }) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.updateOrchestratorSettings(patch);
  }

  /** Milestone 4: 读取/更新 Hub 控制面偏好（AI Credits / 回复语言 / 排队策略）。 */
  async getHubControlPlaneSettings() {
    if (!this.agyHub) {
      return {
        hubConnected: false,
        settings: {
          useAiCredits: false,
          responseLanguage: "",
          queuedMessageDeliveryStrategy: "queue" as const,
        },
        availableCreditsCount: 0,
        availablePromptCredits: null,
        availableFlowCredits: null,
        planName: null,
        userTierName: null,
        sandboxAvailable: null,
        supportedLanguages: [
          { code: "", label: "自动（跟随输入语言）" },
          { code: "zh-CN", label: "简体中文" },
          { code: "zh-TW", label: "繁體中文" },
          { code: "en", label: "English" },
          { code: "ja", label: "日本語" },
        ],
      };
    }
    return this.agyHub.getControlPlaneSettingsState();
  }

  async updateHubControlPlaneSettings(patch: {
    readonly useAiCredits?: boolean;
    readonly responseLanguage?: string | null;
    readonly queuedMessageDeliveryStrategy?: string | null;
  }) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.updateControlPlaneSettings(patch);
  }

  /** Milestone 4: 双向同步置顶/归档/标题到 Hub 会话注解（best-effort）。 */
  async syncHubThreadAnnotations(
    threadId: string,
    patch: {
      readonly title?: string;
      readonly pinned?: boolean;
      readonly archived?: boolean;
      readonly starred?: boolean;
      readonly tags?: readonly string[];
    },
  ): Promise<boolean> {
    if (!this.agyHub || !this.isHubThread(threadId)) return false;
    return this.agyHub.syncThreadAnnotationsToHub(threadId, patch);
  }

  /** Milestone 4: 读取单会话 AI 动态摘要与一步追问动作 (`GetFeedPost`)。 */
  async getHubFeedPost(threadId: string, force = false) {
    if (!this.agyHub || !this.isHubThread(threadId)) return null;
    return this.agyHub.getHubFeedPost(threadId, force);
  }

  async markHubFeedDone(threadId: string) {
    if (!this.agyHub || !this.isHubThread(threadId)) {
      throw new Error("仅 Antigravity Hub 会话支持标记收件箱完成");
    }
    return this.agyHub.markHubFeedDone(threadId);
  }

  async getHubFeedBatch(limit = 8) {
    if (!this.agyHub) return { hubConnected: false, posts: [] };
    return this.agyHub.getHubFeedBatch(limit);
  }

  /** Milestone 4: 调用 Hub `GenerateCommitMessage` 生成 Git 提交说明。 */
  async generateHubCommitMessage(repoRoot: string) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.generateHubCommitMessage(repoRoot);
  }

  /** Milestone 5: 为全双工语音通话准备 Hub cascade 并返回本机 Hub 地址。 */
  async ensureHubCascadeForVoice(threadId: string) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.ensureHubCascadeForVoice(threadId);
  }

  /** Milestone 6.1 / Swarm v2: 零 Sidecar 读取当前会话所属 Swarm 蜂群看板快照（兼容 Hub 与 ACP）。 */
  getHubSwarmSnapshot(threadId: string, opts: Omit<SwarmSnapshotQueryOptions, "threadId"> = {}): SwarmSnapshot {
    if (this.agyHub) {
      return this.agyHub.getHubSwarmSnapshot(threadId, opts);
    }
    const summary = this.db.getThreadSummary(threadId);
    const convId = summary?.agySessionId ?? "";
    if (!convId) return buildEmptySwarmSnapshot();
    return readSwarmSnapshotForConversation(convId, { ...opts, threadId });
  }

  listHubRecentSwarms(limit = 10) {
    if (this.agyHub) return this.agyHub.listHubRecentSwarms(limit);
    return listRecentSwarms({ limit });
  }

  /** 按 coordinator conversationId 只读直查宿主机任意历史 Swarm 快照（支持尚未入库为 Apsis 线程的 CLI Swarm）。 */
  getHubSwarmSnapshotByConvId(
    coordinatorConvId: string,
    opts: {
      readonly channel?: string | null;
      readonly since?: number | null;
      readonly before?: number | null;
      readonly limit?: number | null;
    } = {},
  ) {
    const clean = coordinatorConvId.trim();
    if (!clean) return buildEmptySwarmSnapshot();
    return readSwarmSnapshotForConversation(clean, opts);
  }

  /** 按 coordinator conversationId 只读读取宿主机历史 Swarm 成员轨迹。 */
  readSwarmMemberTranscriptByConvId(
    coordinatorConvId: string,
    memberKey: string,
    opts: { readonly full?: boolean; readonly stepLimit?: number } = {},
  ): SwarmMemberTranscriptResult {
    const clean = coordinatorConvId.trim();
    if (!clean) {
      throw new AgySubagentError("INVALID_ID", "缺少蜂群会话 ID");
    }
    return readSwarmMemberTranscriptFromDisk(clean, memberKey, opts);
  }

  /** 按 coordinator conversationId 安全读取宿主机历史 Swarm 白名单截图。 */
  readSwarmScreenshotByConvId(
    coordinatorConvId: string,
    screenshotId: string,
    fallbackPath?: string | null,
  ): SwarmScreenshotAsset {
    const clean = coordinatorConvId.trim();
    if (!clean) {
      throw new AgySubagentError("INVALID_ID", "缺少蜂群会话 ID");
    }
    return readSwarmScreenshotAsset(clean, screenshotId, { fallbackPath });
  }

  /** 安全读取当前会话 Swarm 时间轴中的允许清单截图。 */
  readSwarmScreenshot(
    threadId: string,
    screenshotId: string,
    fallbackPath?: string | null,
  ): SwarmScreenshotAsset {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId) {
      throw new AgySubagentError("NOT_FOUND", "当前会话尚未绑定 Antigravity 会话");
    }
    return readSwarmScreenshotAsset(summary.agySessionId, screenshotId, {
      threadId,
      fallbackPath,
    });
  }

  /** 读取当前会话 Swarm 成员的实时对话轨迹（Hub 实时轨迹 + 磁盘 transcript.jsonl 回退，兼容 ACP）。 */
  async readSwarmMemberTranscript(
    threadId: string,
    memberKey: string,
    opts: { readonly full?: boolean; readonly stepLimit?: number } = {},
  ): Promise<SwarmMemberTranscriptResult> {
    if (this.isHubThread(threadId) && this.agyHub) {
      return this.agyHub.readHubSwarmMemberTranscript(threadId, memberKey, opts);
    }
    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId) {
      throw new AgySubagentError("NOT_FOUND", "当前会话尚未绑定 Antigravity 会话");
    }
    return readSwarmMemberTranscriptFromDisk(summary.agySessionId, memberKey, opts);
  }

  /** 安全向 Swarm 协调者或 Hub 活跃 worker 发送消息/纠偏（绝不直接写 board.jsonl）。 */
  async sendSwarmMessage(
    threadId: string,
    input: { readonly text: string; readonly target?: string | null; readonly mode?: "auto" | "steer" | "follow_up" },
  ): Promise<{ readonly ok: true; readonly target: string; readonly disposition: string }> {
    const cleanText = input.text.trim();
    if (!cleanText) throw new AgySubagentError("INVALID_ID", "消息不能为空");
    const rawTarget = input.target?.trim() ?? "";

    if (this.isHubThread(threadId) && this.agyHub) {
      return this.agyHub.sendHubSwarmMessage(threadId, input);
    }

    if (!rawTarget || rawTarget.toLowerCase() === "coordinator") {
      const res = await this.sendMessage({
        threadId,
        text: cleanText,
        mode: input.mode ?? "auto",
      });
      return { ok: true, target: "coordinator", disposition: res.disposition };
    }

    const summary = this.db.getThreadSummary(threadId);
    const resolved = summary?.agySessionId ? resolveSwarmMember(summary.agySessionId, rawTarget) : null;
    if (!resolved) {
      throw new AgySubagentError("FORBIDDEN", `目标成员「${rawTarget}」不属于当前蜂群`);
    }
    if (resolved.member.role === "coordinator") {
      const res = await this.sendMessage({
        threadId,
        text: cleanText,
        mode: input.mode ?? "auto",
      });
      return { ok: true, target: "coordinator", disposition: res.disposition };
    }
    throw new AgySubagentError(
      "FORBIDDEN",
      "ACP 模式下仅支持向协调者发消息，如需转达成员请直接给协调者留言",
    );
  }

  /** 解析 `sidecar://swarm/...` 深链并关联到本地 Apsis 会话。 */
  resolveSidecarSwarmUri(rawUri: string): {
    readonly found: boolean;
    readonly action: string;
    readonly coordinatorConvId: string | null;
    readonly threadId: string | null;
    readonly tab: ParsedSidecarSwarmUri["tab"];
    readonly channel: string | null;
    readonly seq: number | null;
    readonly member: string | null;
  } {
    const parsed = parseSidecarSwarmUri(rawUri);
    if (!parsed.valid) {
      return {
        found: false,
        action: "open_board",
        coordinatorConvId: null,
        threadId: null,
        tab: null,
        channel: null,
        seq: null,
        member: null,
      };
    }

    let coordinatorConvId = parsed.coordinatorConvId;
    if (coordinatorConvId) {
      const snap = readSwarmSnapshotForConversation(coordinatorConvId);
      if (snap.found && snap.coordinatorConvId) {
        coordinatorConvId = snap.coordinatorConvId;
      }
    }

    let threadId: string | null = null;
    if (coordinatorConvId) {
      const normCoord = coordinatorConvId.toLowerCase();
      const threads = this.db.listThreadSummaries(true);
      const matched = threads.find((t) => t.agySessionId?.toLowerCase() === normCoord);
      if (matched) threadId = matched.id;
    }

    return {
      found: true,
      action: parsed.action,
      coordinatorConvId,
      threadId,
      tab: parsed.tab,
      channel: parsed.channel,
      seq: parsed.seq,
      member: parsed.member,
    };
  }

  /** Milestone 6.2: Side Question 侧边追问（零缓存污染旁支对话）。 */
  async listHubSideQuestions(threadId: string) {
    if (!this.agyHub) return { hubConnected: false, items: [] };
    return this.agyHub.listHubSideQuestions(threadId);
  }

  async createHubSideQuestion(threadId: string, question: string, title?: string | null) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.createHubSideQuestion(threadId, question, title);
  }

  async sendHubSideQuestionMessage(threadId: string, sideId: string, text: string) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.sendHubSideQuestionMessage(threadId, sideId, text);
  }

  async getHubSideQuestionDetail(threadId: string, sideId: string) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.getHubSideQuestionDetail(threadId, sideId);
  }

  async deleteHubSideQuestion(threadId: string, sideId: string) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.deleteHubSideQuestion(threadId, sideId);
  }

  /** Milestone 6.4: 长对话章节导航、产物快照与单文件放弃修改。 */
  async getHubChapterTitles(threadId: string) {
    if (!this.agyHub) return { hubConnected: false, chapters: [] };
    return this.agyHub.getHubChapterTitles(threadId);
  }

  async getHubArtifactSnapshots(threadId: string) {
    if (!this.agyHub) return { hubConnected: false, snapshots: [] };
    return this.agyHub.getHubArtifactSnapshots(threadId);
  }

  async discardHubFileChanges(threadId: string, filePaths: readonly string[]) {
    if (!this.agyHub) throw new Error("Antigravity Hub 驱动未启用");
    return this.agyHub.discardHubFileChanges(threadId, filePaths);
  }

  async previewThreadRevert(threadId: string, input: { messageId: string; conversationOnly: boolean }) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("当前会话不支持步骤回退（请切换到 Antigravity Hub 渠道会话）");
    }
    return this.agyHub.previewRevertToMessage(threadId, input);
  }

  async revertThreadToStep(threadId: string, input: { messageId: string; conversationOnly: boolean }) {
    if (!this.isHubThread(threadId) || !this.agyHub) {
      throw new Error("当前会话不支持步骤回退（请切换到 Antigravity Hub 渠道会话）");
    }
    return this.agyHub.revertToMessage(threadId, input);
  }

  /** 安全读取 agy 子代理在 brain 目录内生成的图片资源。 */
  readAgySubagentAsset(threadId: string, childId: string, assetPath: string) {
    return this.agy.readSubagentAsset(threadId, childId, assetPath);
  }

  async respondUiRequest(input: {
    readonly threadId: string;
    readonly requestId: string;
    readonly value?: string;
    readonly confirmed?: boolean;
    readonly cancelled?: boolean;
  }): Promise<void> {
    const engine = this.engineFor(input.threadId);
    if (engine !== "agy") {
      await this.pi.respondUiRequest(input);
      return;
    }
    if (this.isHubThread(input.threadId) && this.agyHub) {
      this.agyHub.respondUiRequest(input.threadId, input.requestId, {
        value: input.value,
        confirmed: input.confirmed,
        cancelled: input.cancelled,
      });
      return;
    }
    this.agy.respondUiRequest(input.threadId, input.requestId, {
      value: input.value,
      confirmed: input.confirmed,
      cancelled: input.cancelled,
    });
  }

  async runBashCommand(
    threadId: string,
    command: string,
  ): Promise<{ readonly output: string; readonly exitCode: number; readonly cwd?: string; readonly durationMs?: number }> {
    const started = Date.now();
    const summary = this.db.getThreadSummary(threadId);
    const cwd = summary?.worktreePath ?? summary?.cwd ?? process.cwd();
    const engine = this.engineFor(threadId);
    if (engine === "pi") {
      const res = await this.pi.runBashCommand(threadId, command);
      return { ...res, cwd, durationMs: Date.now() - started };
    }
    const { execFile } = await import("node:child_process");
    const env: NodeJS.ProcessEnv = {
      ...process.env,
      TERM: "xterm-256color",
      COLORTERM: "truecolor",
      FORCE_COLOR: "1",
      CLICOLOR_FORCE: "1",
    };
    const shell = resolveCommandShell(command, { env, posixShell: "bash" });
    return new Promise((resolve) => {
      execFile(
        shell.command,
        shell.args,
        {
          cwd,
          timeout: 120_000,
          maxBuffer: 4 * 1024 * 1024,
          env,
          windowsHide: shell.windowsHide,
          ...(shell.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
        },
        (err, stdout, stderr) => {
          const code = typeof (err as { code?: number } | null)?.code === "number" ? (err as { code: number }).code : err ? 1 : 0;
          resolve({
            output: `${stdout}${stderr}`.replace(/\s+$/, ""),
            exitCode: code,
            cwd,
            durationMs: Date.now() - started,
          });
        },
      );
    });
  }

  setTodos(threadId: string, todos: readonly TodoItem[]): void {
    this.db.setTodos(threadId, todos);
  }

  /** 统计某个 Agent 引擎当前正在运行（或等待交互）的活跃会话数。 */
  countRunningThreadsByEngine(engine: ThreadEngine): number {
    const threads = this.db.listThreadSummaries(false);
    let count = 0;
    for (const t of threads) {
      if (t.engine === engine && (t.status === "running" || t.status === "waiting")) {
        count += 1;
      }
    }
    return count;
  }

  /** Agent CLI 更新后回收该引擎的空闲常驻子进程，不影响正在运行的会话。 */
  recycleIdleSessions(engine: ThreadEngine): number {
    if (engine === "agy") return this.agy.recycleIdleSessions();
    if (engine === "pi") return this.pi.recycleIdleSessions();
    return 0;
  }

  /** 汇总当前托管的所有代理与子代理进程树（含子进程数与 RSS 内存占用）。 */
  getProcessReport(): {
    readonly sessions: ReadonlyArray<{
      readonly threadId: string;
      readonly engine: ThreadEngine;
      readonly pid: number;
      readonly busy: boolean;
      readonly hasSubagentActivity: boolean;
      readonly processCount: number;
      readonly descendantCount: number;
      readonly rssBytes: number;
      readonly idleMs: number;
    }>;
    readonly totalSessions: number;
    readonly idleSessions: number;
    readonly totalProcesses: number;
    readonly totalRssBytes: number;
    readonly autoRecycle: {
      readonly enabled: boolean;
      readonly subagentIdleReapMs: number;
      readonly normalIdleReapMs: number;
      readonly maxIdleAgySessions: number;
      readonly autoRecycledSessions: number;
      readonly autoReclaimedRssBytes: number;
      readonly lastAutoRecycledAt: string | null;
    };
  } {
    const sessions = [
      ...this.agy.getManagedProcesses(),
      ...this.pi.getManagedProcesses(),
      ...this.harness.getManagedProcesses(),
    ];
    let idleSessions = 0;
    let totalProcesses = 0;
    let totalRssBytes = 0;
    for (const s of sessions) {
      if (!s.busy) idleSessions += 1;
      totalProcesses += s.processCount;
      totalRssBytes += s.rssBytes;
    }
    return {
      sessions,
      totalSessions: sessions.length,
      idleSessions,
      totalProcesses,
      totalRssBytes,
      autoRecycle: this.agy.getAutoRecycleStats(),
    };
  }

  /** 一键回收所有引擎的空闲代理/子代理进程树，返回本次释放的会话数、进程数与 RSS 字节数。 */
  recycleAllIdleSessions(): {
    readonly recycledSessions: number;
    readonly reclaimedProcesses: number;
    readonly reclaimedRssBytes: number;
  } {
    const before = this.getProcessReport();
    let reclaimedProcesses = 0;
    let reclaimedRssBytes = 0;
    for (const s of before.sessions) {
      if (!s.busy) {
        reclaimedProcesses += s.processCount;
        reclaimedRssBytes += s.rssBytes;
      }
    }
    const recycledSessions = this.agy.recycleIdleSessions() + this.pi.recycleIdleSessions();
    return {
      recycledSessions,
      reclaimedProcesses: recycledSessions > 0 ? reclaimedProcesses : 0,
      reclaimedRssBytes: recycledSessions > 0 ? reclaimedRssBytes : 0,
    };
  }

  getAntigravityManagedRuntime() {
    return this.agy.managedRuntime;
  }

  getAntigravityManagedAuth() {
    return this.agy.managedAuth;
  }

  shutdown(): void {
    this.agy.managedAuth.cancelAuth();
    this.agy.managedRuntime.cancelInstall();
    this.harness.shutdown();
    this.agyHub?.shutdown();
    this.agy.shutdown();
    this.pi.shutdown();
  }
}

const SEED_MAX_CHARS = 6_000;
const SEED_MESSAGE_CHARS = 400;
const SEED_HEADER =
  "下面是这段会话在你接手之前的记录（来自另一个引擎）。请把它当作既有上下文，不要逐条复述；继续任务时直接接着做。";
export const FORK_SEED_HEADER =
  "以下是分叉前的会话历史（从原会话分支而来）。请把它当作既有上下文，不要逐条复述；继续任务时直接从此处展开。";

/** 把最近若干条消息压成交接摘要；超长时保留尾部（最近的更相关）。 */
export function buildContextSeed(
  messages: readonly ThreadMessage[],
  options?: { readonly header?: string },
): string | null {
  const lines: string[] = [];
  for (const message of messages) {
    if (message.role === "system") continue;
    const text = (message.text ?? "").trim();
    if (!text) continue;
    const who = message.role === "user" ? "用户" : "助手";
    const body =
      text.length > SEED_MESSAGE_CHARS ? `${text.slice(0, SEED_MESSAGE_CHARS)}…（后略）` : text;
    lines.push(`${who}：${body}`);
  }
  if (lines.length === 0) return null;

  let body = lines.join("\n\n");
  if (body.length > SEED_MAX_CHARS) {
    body = `…（更早的内容已省略）\n\n${body.slice(-SEED_MAX_CHARS)}`;
  }
  return `${options?.header ?? SEED_HEADER}\n\n${body}`;
}

/** 本地回退 Markdown 导出：供非 Hub 引擎或 Hub 离线时使用。 */
export function formatThreadMessagesAsMarkdown(
  summary: Pick<ThreadSummary, "title" | "cwd" | "modelId" | "engine" | "createdAt">,
  messages: readonly ThreadMessage[],
): string {
  const out: string[] = [];
  out.push(`# ${summary.title || "未命名会话"}`);
  out.push("");
  const meta: string[] = [];
  if (summary.cwd) meta.push(`- **工作区**：\`${summary.cwd}\``);
  if (summary.modelId) meta.push(`- **模型**：\`${summary.modelId}\``);
  meta.push(`- **引擎**：\`${summary.engine}\``);
  if (summary.createdAt) meta.push(`- **创建时间**：${summary.createdAt}`);
  out.push(...meta);
  out.push("");

  for (const m of messages) {
    if (m.role === "system") continue;
    out.push("---");
    out.push("");
    out.push(m.role === "user" ? "## 用户" : "## 助手");
    out.push("");
    if (m.thinking && m.thinking.trim()) {
      out.push("<details>");
      out.push("<summary>思考过程</summary>");
      out.push("");
      out.push(m.thinking.trim());
      out.push("");
      out.push("</details>");
      out.push("");
    }
    if (m.toolCalls && m.toolCalls.length > 0) {
      out.push("<details>");
      out.push(`<summary>工具调用 (${m.toolCalls.length})</summary>`);
      out.push("");
      for (const tc of m.toolCalls) {
        const label = tc.argsSummary ? `${tc.toolName} — ${tc.argsSummary}` : tc.toolName;
        out.push(`- \`${label}\` (${tc.status})`);
      }
      out.push("");
      out.push("</details>");
      out.push("");
    }
    if (m.text && m.text.trim()) {
      out.push(m.text.trim());
      out.push("");
    }
  }
  return `${out.join("\n").trimEnd()}\n`;
}
