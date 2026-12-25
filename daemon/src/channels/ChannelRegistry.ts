import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { DaemonConfig } from "../config.ts";
import type { KeyCodeDatabase } from "../db.ts";
import { isAgySandboxAvailable } from "../agy/AgySessionManager.ts";
import type { AntigravityManagedRuntimeService } from "../agy/managedRuntime.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import type {
  ChannelCapabilities,
  ChannelConfig,
  ChannelDriverId,
  ChannelProbeResult,
  ChannelRecord,
} from "../types.ts";

export function getDriverCapabilities(driver: ChannelDriverId): ChannelCapabilities {
  if (driver === "agy") {
    return {
      streaming: true,
      steering: true,
      compact: true,
      multiAccount: false,
      apiProviders: false,
      modes: true,
      permissions: true,
    };
  }
  if (driver === "claude" || driver === "codex") {
    return {
      streaming: true,
      steering: false,
      compact: false,
      multiAccount: false,
      apiProviders: false,
      modes: true,
      permissions: false,
    };
  }
  return {
    streaming: true,
    steering: true,
    compact: true,
    multiAccount: false,
    apiProviders: true,
    modes: false,
    permissions: false,
  };
}

export function buildBuiltinChannels(now = new Date().toISOString()): ChannelRecord[] {
  return [
    {
      id: "pi",
      driver: "pi",
      name: "Pi Coding Agent",
      description: "本地 RPC 引擎：完整工具链、steering、上下文压缩与自定义 API 模型",
      enabled: true,
      isDefault: true,
      isBuiltin: true,
      sortOrder: 0,
      config: {},
      capabilities: getDriverCapabilities("pi"),
      lastProbe: null,
      createdAt: now,
      updatedAt: now,
    },
    {
      id: "agy",
      driver: "agy",
      name: "Antigravity",
      description: "Antigravity ACP 引擎：单实例托管运行时，内置 Gemini / Claude / GPT-OSS",
      enabled: true,
      isDefault: false,
      isBuiltin: true,
      sortOrder: 1,
      config: {},
      capabilities: getDriverCapabilities("agy"),
      lastProbe: null,
      createdAt: now,
      updatedAt: now,
    },
    {
      id: "claude",
      driver: "claude",
      name: "Claude Code",
      description: "Anthropic 官方 CLI（stream-json 流式会话与自动断点续聊）",
      enabled: true,
      isDefault: false,
      isBuiltin: true,
      sortOrder: 2,
      config: {
        defaultMode: "acceptEdits",
        defaultPermission: "follow",
      },
      capabilities: getDriverCapabilities("claude"),
      lastProbe: null,
      createdAt: now,
      updatedAt: now,
    },
    {
      id: "codex",
      driver: "codex",
      name: "OpenAI Codex",
      description: "OpenAI 官方 Codex CLI（exec --json 流式与沙盒/推理档位控制）",
      enabled: true,
      isDefault: false,
      isBuiltin: true,
      sortOrder: 3,
      config: {
        defaultMode: "full-auto",
        defaultPermission: "follow",
      },
      capabilities: getDriverCapabilities("codex"),
      lastProbe: null,
      createdAt: now,
      updatedAt: now,
    },
    {
      id: "agy-hub",
      driver: "agy",
      name: "Antigravity Hub",
      description: "直连本地 agy --hub 常驻服务：与桌面网页双向实时共享会话、原生 Trajectory 流与交互问答",
      enabled: true,
      isDefault: false,
      isBuiltin: true,
      sortOrder: 4,
      config: {
        transport: "hub",
        defaultPermission: "follow",
        defaultMode: "accept-edits",
        defaultModelId: "gemini-4-neon-medium",
      },
      capabilities: getDriverCapabilities("agy"),
      lastProbe: null,
      createdAt: now,
      updatedAt: now,
    },
  ];
}

function normalizeConfig(input?: ChannelConfig | null): ChannelConfig {
  if (!input) return {};
  const extraArgs = Array.isArray(input.extraArgs)
    ? input.extraArgs.map((s) => String(s).trim()).filter(Boolean)
    : undefined;
  const envEntries =
    input.env && typeof input.env === "object"
      ? Object.entries(input.env)
          .map(([k, v]) => [k.trim(), String(v)] as const)
          .filter(([k]) => k.length > 0)
      : [];
  const env = envEntries.length > 0 ? Object.fromEntries(envEntries) : undefined;

  return {
    ...(input.binPath?.trim() ? { binPath: input.binPath.trim() } : {}),
    ...(extraArgs && extraArgs.length > 0 ? { extraArgs } : {}),
    ...(env ? { env } : {}),
    ...(input.defaultProvider?.trim() ? { defaultProvider: input.defaultProvider.trim() } : {}),
    ...(input.defaultModelId?.trim() ? { defaultModelId: input.defaultModelId.trim() } : {}),
    ...(input.defaultThinkingLevel ? { defaultThinkingLevel: input.defaultThinkingLevel } : {}),
    ...(input.defaultMode?.trim() ? { defaultMode: input.defaultMode.trim() } : {}),
    ...(input.defaultPermission ? { defaultPermission: input.defaultPermission } : {}),
    ...(input.transport === "acp" || input.transport === "hub" ? { transport: input.transport } : {}),
    ...(input.defaultAccountId?.trim() ? { defaultAccountId: input.defaultAccountId.trim() } : {}),
  };
}

export interface ResolvedChannelRuntime {
  readonly binPath: string;
  readonly extraArgs: readonly string[];
  readonly env: Readonly<Record<string, string>>;
}

export interface CreateChannelInput {
  readonly id?: string;
  readonly driver: ChannelDriverId;
  readonly name: string;
  readonly description?: string;
  readonly enabled?: boolean;
  readonly isDefault?: boolean;
  readonly config?: ChannelConfig;
}

export interface UpdateChannelInput {
  readonly name?: string;
  readonly description?: string;
  readonly enabled?: boolean;
  readonly isDefault?: boolean;
  readonly sortOrder?: number;
  readonly config?: ChannelConfig;
}

export class ChannelRegistry {
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private agyRuntimeProvider: (() => AntigravityManagedRuntimeService) | null = null;

  constructor(config: DaemonConfig, db: KeyCodeDatabase) {
    this.config = config;
    this.db = db;
    this.db.seedBuiltinChannels(buildBuiltinChannels());
  }

  /** 绑定单实例 Antigravity 托管运行时服务，供渠道探测展示真实来源、版本与登录态。 */
  setAntigravityRuntimeProvider(provider: () => AntigravityManagedRuntimeService): void {
    this.agyRuntimeProvider = provider;
  }

  listChannels(): ChannelRecord[] {
    return this.db.listChannels();
  }

  getChannel(id: string): ChannelRecord | null {
    return this.db.getChannel(id);
  }

  getDefaultChannel(): ChannelRecord {
    return (
      this.db.getDefaultChannel() ??
      this.db.getChannel("pi") ??
      buildBuiltinChannels()[0]!
    );
  }

  resolveChannel(channelId?: string | null, fallbackDriver?: ChannelDriverId): ChannelRecord {
    if (channelId) {
      const found = this.db.getChannel(channelId);
      if (found) return found;
    }
    if (fallbackDriver) {
      const channels = this.db.listChannels();
      const exact = channels.find((c) => c.id === fallbackDriver && c.enabled);
      if (exact) return exact;
      const byDriver = channels.find((c) => c.driver === fallbackDriver && c.enabled);
      if (byDriver) return byDriver;
      const anyByDriver = channels.find((c) => c.driver === fallbackDriver);
      if (anyByDriver) return anyByDriver;
    }
    return this.getDefaultChannel();
  }

  private defaultBinFor(driver: ChannelDriverId): string {
    switch (driver) {
      case "agy":
        return this.config.agyBin;
      case "claude":
        return this.config.claudeBin || "claude";
      case "codex":
        return this.config.codexBin || "codex";
      default:
        return this.config.piBin;
    }
  }

  resolveRuntime(channel: ChannelRecord): ResolvedChannelRuntime {
    const defaultBin = this.defaultBinFor(channel.driver);
    return {
      binPath: channel.config.binPath?.trim() || defaultBin,
      extraArgs: channel.config.extraArgs ? [...channel.config.extraArgs] : [],
      env: channel.config.env ? { ...channel.config.env } : {},
    };
  }

  createChannel(input: CreateChannelInput): ChannelRecord {
    const name = input.name?.trim();
    if (!name) throw new Error("渠道名称不能为空");
    const driver: ChannelDriverId =
      input.driver === "agy" || input.driver === "claude" || input.driver === "codex"
        ? input.driver
        : "pi";

    let id = input.id?.trim() || `ch_${crypto.randomUUID().slice(0, 8)}`;
    id = id.replace(/[^a-zA-Z0-9_-]/g, "-");
    if (!id || id === "pi" || id === "agy" || id === "claude" || id === "codex") {
      id = `ch_${crypto.randomUUID().slice(0, 8)}`;
    }
    if (this.db.getChannel(id)) {
      throw new Error(`渠道 ID 已存在: ${id}`);
    }

    const existing = this.db.listChannels();
    const maxSort = existing.reduce((max, c) => Math.max(max, c.sortOrder), 0);
    const now = new Date().toISOString();

    return this.db.saveChannel({
      id,
      driver,
      name,
      description: input.description?.trim() ?? "",
      enabled: input.enabled ?? true,
      isDefault: input.isDefault ?? false,
      isBuiltin: false,
      sortOrder: maxSort + 1,
      config: normalizeConfig(input.config),
      capabilities: getDriverCapabilities(driver),
      lastProbe: null,
      createdAt: now,
      updatedAt: now,
    });
  }

  updateChannel(id: string, patch: UpdateChannelInput): ChannelRecord {
    const existing = this.db.getChannel(id);
    if (!existing) throw new Error("渠道不存在");

    const all = this.db.listChannels();
    const nextEnabled = patch.enabled ?? existing.enabled;
    if (!nextEnabled) {
      const otherEnabled = all.filter((c) => c.id !== id && c.enabled);
      if (otherEnabled.length === 0) {
        throw new Error("至少需要保留一个启用的渠道");
      }
    }

    const nextName = patch.name !== undefined ? patch.name.trim() : existing.name;
    if (!nextName) throw new Error("渠道名称不能为空");

    let nextDefault = patch.isDefault ?? existing.isDefault;
    if (!nextEnabled && nextDefault) {
      nextDefault = false;
    }
    if (nextDefault && !nextEnabled) {
      throw new Error("无法将已禁用的渠道设为默认");
    }

    const updated = this.db.saveChannel({
      ...existing,
      name: nextName,
      description:
        patch.description !== undefined ? patch.description.trim() : existing.description,
      enabled: nextEnabled,
      isDefault: nextDefault,
      sortOrder: patch.sortOrder ?? existing.sortOrder,
      config: patch.config !== undefined ? normalizeConfig(patch.config) : existing.config,
    });

    if (existing.isDefault && !updated.isDefault) {
      const fallback = this.db.listChannels().find((c) => c.enabled && c.id !== id);
      if (fallback) {
        return this.db.setDefaultChannel(fallback.id) ?? updated;
      }
    }
    return updated;
  }

  setDefaultChannel(id: string): ChannelRecord {
    const updated = this.db.setDefaultChannel(id);
    if (!updated) throw new Error("渠道不存在");
    return updated;
  }

  deleteChannel(id: string): void {
    const existing = this.db.getChannel(id);
    if (!existing) throw new Error("渠道不存在");
    if (existing.isBuiltin) throw new Error("内置渠道不可删除，只能停用或修改配置");
    this.db.deleteChannel(id);
  }

  private async probeHubEndpoint(): Promise<ChannelProbeResult> {
    const startedAt = Date.now();
    const checkedAt = new Date().toISOString();
    const descPath = path.join(
      os.homedir(),
      ".gemini",
      "antigravity-cli",
      "daemon",
      "hub_4400.json",
    );
    try {
      const res = await fetch("http://127.0.0.1:4400/healthz", {
        signal: AbortSignal.timeout(3000),
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const body = (await res.json()) as { status?: string };
      let version: string | null = null;
      try {
        const desc = JSON.parse(fs.readFileSync(descPath, "utf8")) as { lsVersion?: string };
        version = desc.lsVersion ?? null;
      } catch {
        // version is optional
      }
      if (body.status !== "ok") throw new Error(`hub 未就绪: ${body.status ?? "unknown"}`);
      return {
        available: true,
        binPath: "agy --hub (:4400)",
        version,
        latencyMs: Date.now() - startedAt,
        checkedAt,
        detail: `本地常驻服务已连接 · ${version ? `v${version}` : "Health OK"}`,
        error: null,
      };
    } catch (err) {
      return {
        available: false,
        binPath: "agy --hub (:4400)",
        version: null,
        latencyMs: Date.now() - startedAt,
        checkedAt,
        detail: "发送消息时会尝试自动拉起 agy --hub",
        error: err instanceof Error ? err.message : String(err),
      };
    }
  }

  async probeChannel(id: string): Promise<{
    readonly channel: ChannelRecord;
    readonly probe: ChannelProbeResult;
  }> {
    const channel = this.db.getChannel(id);
    if (!channel) throw new Error("渠道不存在");
    if (channel.config.transport === "hub") {
      const probe = await this.probeHubEndpoint();
      this.db.updateChannelProbe(id, probe);
      return { channel: this.db.getChannel(id) ?? channel, probe };
    }

    const runtime = this.resolveRuntime(channel);
    if (channel.driver === "agy" && !channel.config.binPath?.trim() && this.agyRuntimeProvider) {
      const managedStatus = this.agyRuntimeProvider().getStatus();
      if (managedStatus.installed && managedStatus.executablePath) {
        const probe = await this.probeBinary(channel.driver, managedStatus.executablePath, runtime.env);
        this.db.updateChannelProbe(id, probe);
        return {
          channel: this.db.getChannel(id) ?? channel,
          probe,
        };
      }
    }
    const probe = await this.probeBinary(channel.driver, runtime.binPath, runtime.env);
    this.db.updateChannelProbe(id, probe);
    return {
      channel: this.db.getChannel(id) ?? channel,
      probe,
    };
  }

  async probeDraft(
    driver: ChannelDriverId,
    config?: ChannelConfig | null,
  ): Promise<ChannelProbeResult> {
    const defaultBin = this.defaultBinFor(driver);
    const norm = normalizeConfig(config);
    if (norm.transport === "hub") return this.probeHubEndpoint();
    if (driver === "agy" && !norm.binPath?.trim() && this.agyRuntimeProvider) {
      const managedStatus = this.agyRuntimeProvider().getStatus();
      if (managedStatus.installed && managedStatus.executablePath) {
        return this.probeBinary(driver, managedStatus.executablePath, norm.env ?? {});
      }
    }
    return this.probeBinary(driver, norm.binPath?.trim() || defaultBin, norm.env ?? {});
  }

  async probeAll(): Promise<ChannelRecord[]> {
    const channels = this.db.listChannels();
    await Promise.all(channels.map((c) => this.probeChannel(c.id).catch(() => null)));
    return this.db.listChannels();
  }

  private async probeBinary(
    driver: ChannelDriverId,
    binPath: string,
    extraEnv: Readonly<Record<string, string>>,
  ): Promise<ChannelProbeResult> {
    const startedAt = Date.now();
    const checkedAt = new Date().toISOString();

    return new Promise<ChannelProbeResult>((resolve) => {
      const env = { ...process.env, ...extraEnv };
      const prepared = prepareCommandForSpawn(binPath, ["--version"], { env });
      execFile(
        prepared.command,
        prepared.args,
        {
          env,
          timeout: 6_000,
          maxBuffer: 256 * 1024,
          windowsHide: prepared.windowsHide,
          ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
        },
        (err, stdout, stderr) => {
          const latencyMs = Date.now() - startedAt;
          if (err) {
            const code = (err as NodeJS.ErrnoException).code;
            const errMsg =
              code === "ENOENT"
                ? `找不到可执行文件: ${binPath}`
                : stderr?.trim() || err.message || "探测失败";
            resolve({
              available: false,
              binPath,
              version: null,
              latencyMs,
              checkedAt,
              detail: null,
              error: errMsg,
            });
            return;
          }

          const rawVer = stdout.trim().split(/\r?\n/)[0]?.trim() || null;
          let detail: string | null = null;
          if (driver === "agy") {
            const sandboxOk = isAgySandboxAvailable();
            const sandboxHint = sandboxOk
              ? "沙盒就绪"
              : "沙盒不可用（auto 受限）";
            const managed = this.agyRuntimeProvider?.().getStatus() ?? null;
            if (managed) {
              const sourceText =
                managed.source === "managed"
                  ? "托管单二进制"
                  : managed.source === "path"
                    ? "宿主机 PATH agy"
                    : managed.source === "custom"
                      ? "自定义二进制"
                      : "未安装托管运行时";
              const authText = managed.signedIn
                ? managed.signedInEmail
                  ? `已登录 ${managed.signedInEmail}`
                  : "已登录"
                : "未登录";
              detail = `${sourceText} · ${authText} · ${sandboxHint}`;
            } else {
              detail = `单实例托管运行时就绪 · ${sandboxHint}`;
            }
          } else if (driver === "claude") {
            detail = "Claude Code CLI 就绪（stream-json）";
          } else if (driver === "codex") {
            detail = "OpenAI Codex CLI 就绪（exec --json）";
          } else {
            detail = "Pi RPC 驱动就绪";
          }

          resolve({
            available: true,
            binPath,
            version: rawVer,
            latencyMs,
            checkedAt,
            detail,
            error: null,
          });
        },
      );
    });
  }
}
