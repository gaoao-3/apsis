import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import type { DaemonConfig } from "../config.ts";
import { APSIS_CLIENT_RENDER_INSTRUCTIONS, buildArtifactProcessEnv } from "../artifacts.ts";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type {
  AttachmentRef,
  ContextStats,
  LiveStreamState,
  ModelDescriptor,
  SlashCommandDescriptor,
  ThinkingLevel,
  ThreadMessage,
} from "../types.ts";
import {
  buildPiSubagentSummaries,
  buildPiSubagentTranscript,
  collectPiSubagentsFromMessages,
  extractPiSessionIdFromFile,
  upsertTrackedPiSubagent,
  type ExtractedPiSubagentEvent,
  type PiSubagentTrackedRecord,
} from "./subagentTracker.ts";
import type { AgySubagentSummary, AgySubagentTranscript } from "../agy/subagentTranscript.ts";
import { AgySubagentError } from "../agy/subagentTranscript.ts";
import { PiRpcProcess } from "./PiRpcProcess.ts";
import { inspectProcessTree } from "../processTree.ts";
import { PI_EVENT_HANDLERS } from "./handlers/index.ts";
import { clearAgentEndFallbackTimer, PI_AGENT_END_SETTLE_FALLBACK_MS } from "./handlers/agentLifecycle.ts";
import type { DaemonEventBus, PiEventRuntime } from "./runtime.ts";
import type { ManagedSession } from "./sessionState.ts";
import { flushStreamNow, scheduleStreamFlush } from "./streamFlush.ts";
import { commitActiveAssistantTurn } from "./turnCommit.ts";
import {
  ORPHAN_RUNNING_MESSAGE,
  shouldClearOrphanRunning,
  shouldReclaimStalledTurn,
  stalledTurnMessage,
} from "./turnWatchdog.ts";
import { ingestUsage } from "./usageTracker.ts";
import { resolveEffectiveContextWindow } from "../modelWindow.ts";
import {
  clampPiThinkingLevel,
  extractClearedQueueTexts,
  filterPiThinkingLevels,
  isPiCompactingPromptRejection,
  parsePiCompactCommand,
  parsePiSessionStats,
  resolveContextWindow,
  resolveModelRef,
  sanitizePiOneShotError,
  suggestModels,
  withPiBuiltinSlashCommands,
} from "./modelCatalog.ts";

const MAX_IDLE_PI_SESSIONS = (() => {
  const rawStr = (process.env.APSIS_MAX_IDLE_PI_SESSIONS ?? process.env.KEYCODE_MAX_IDLE_PI_SESSIONS)?.trim();
  if (!rawStr) return 3;
  const raw = Number(rawStr);
  return Number.isFinite(raw) && raw >= 0 ? Math.min(16, Math.floor(raw)) : 3;
})();


export class PiSessionManager {
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly bus: DaemonEventBus;
  private readonly channels?: ChannelRegistry;
  private readonly sessions = new Map<string, ManagedSession>();
  private readonly ensureInFlight = new Map<string, Promise<ManagedSession>>();
  private readonly subagentsByThread = new Map<string, Map<string, PiSubagentTrackedRecord>>();
  private readonly startingThreads = new Set<string>();
  private readonly runtime: PiEventRuntime;
  private cachedModels: ModelDescriptor[] = [];
  private cachedRawModels = new Map<string, Record<string, unknown>>();
  private cachedCommands: SlashCommandDescriptor[] = [];
  private catalogLoaded = false;
  private catalogRefreshing = false;
  private reaperTimer: ReturnType<typeof setInterval>;
  private stallTimer: ReturnType<typeof setInterval>;
  private sweepingStalls = false;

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
    this.runtime = {
      db: this.db,
      bus: this.bus,
      getCachedModels: () => this.cachedModels,
      scheduleStreamFlush: (managed) => scheduleStreamFlush(this.runtime, managed),
      flushStreamNow: (managed) => flushStreamNow(this.runtime, managed),
      commitActiveAssistantTurn: (managed, errorMessage) =>
        commitActiveAssistantTurn(this.runtime, managed, errorMessage),
      ingestUsage: (managed, usage, commitToTotals) =>
        ingestUsage(this.runtime, managed, usage, commitToTotals),
      refreshContextFromStats: (managed) => {
        void this.refreshContextFromStats(managed);
      },
      flushHeldPrompts: (managed) => {
        void this.flushHeldPrompts(managed);
      },
      schedulePendingRequestExpiry: (managed, requestId, timeoutMs) => {
        this.schedulePendingRequestExpiry(managed, requestId, timeoutMs);
      },
      clearPendingRequestTimers: (managed, requestId) => {
        this.clearPendingRequestTimers(managed, requestId);
      },
      broadcastShellSnapshot: () => this.broadcastShellSnapshot(),
      emitSnapshotAndSettled: (threadId, kind, body, meta) =>
        this.emitSnapshotAndSettled(threadId, kind, body, meta),
      recordPiSubagent: (managed, event, toolCallId) =>
        this.recordPiSubagent(managed, event, toolCallId),
    };

    // Reap idle Pi child processes after 20 minutes and enforce LRU cap to keep host memory lean.
    this.reaperTimer = setInterval(() => {
      const cutoff = Date.now() - 20 * 60_000;
      const idle: Array<{ readonly threadId: string; readonly lastActivityAt: number }> = [];
      for (const [threadId, managed] of [...this.sessions.entries()]) {
        if (this.startingThreads.has(threadId)) continue;
        const summary = this.db.getThreadSummary(threadId);
        if (!managed.activeTurn && (!summary || (summary.status !== "running" && summary.status !== "waiting"))) {
          if (managed.lastActivityAt < cutoff) {
            this.disposeSession(threadId);
          } else {
            idle.push({ threadId, lastActivityAt: managed.lastActivityAt });
          }
        }
      }
      if (idle.length > MAX_IDLE_PI_SESSIONS) {
        idle.sort((a, b) => a.lastActivityAt - b.lastActivityAt);
        const excess = idle.length - MAX_IDLE_PI_SESSIONS;
        for (const victim of idle.slice(0, excess)) {
          this.disposeSession(victim.threadId);
        }
      }
    }, 60_000);
    this.reaperTimer.unref();

    // 看门狗：provider 抛错时 pi 有时不会发 agent_end / agent_settled，
    // 线程就会一直卡在 running（连引擎都切不了）。这里定期确认 pi 是否真的在流式输出。
    this.stallTimer = setInterval(() => void this.reapStalledTurns(), 45_000);
    this.stallTimer.unref();
  }

  /**
   * 静默超过阈值、又没有等用户确认的回合，问一次 pi 的 `get_state`：
   * `isStreaming === false` 说明回合其实已经结束，只是结束事件丢了。
   */
  private async reapStalledTurns(): Promise<void> {
    if (this.sweepingStalls) return;
    this.sweepingStalls = true;
    try {
      const now = Date.now();
      for (const [threadId, managed] of this.sessions) {
        const summary = this.db.getThreadSummary(threadId);
        if (!summary || summary.status !== "running") continue;
        const base = {
          silenceMs: now - managed.lastActivityAt,
          stallMs: this.config.turnStallMs,
          hasPendingRequest: this.db.getLatestPendingRequest(threadId) !== null,
          status: summary.status,
        };
        // 先做零成本判断，只有真的可能卡住才去问 pi（一次 RPC 往返）。
        // 两种形态都要覆盖：回合卡在中途，以及回合结束了却没把状态改回 idle。
        // 预判时把 isStreaming 当作「未知」（null）：只有真的静默够久才去问 pi，
        // 真正是否回收由探测结果决定。
        const maybeStalled = managed.activeTurn
          ? shouldReclaimStalledTurn({ ...base, isStreaming: null })
          : shouldClearOrphanRunning({
              ...base,
              isStreaming: null,
              hasRunningToolCall: false,
            });
        if (!maybeStalled) continue;

        let streaming: boolean | null = null;
        try {
          const state = await managed.proc.call<{ isStreaming?: boolean }>(
            "get_state",
            {},
            8_000,
          );
          streaming = state?.isStreaming === true;
        } catch {
          streaming = null;
        }
        if (this.sessions.get(threadId) !== managed) continue;

        if (managed.activeTurn) {
          if (!shouldReclaimStalledTurn({ ...base, isStreaming: streaming })) {
            if (streaming === true) managed.lastActivityAt = now;
            continue;
          }
          this.forceSettleStalledTurn(managed, stalledTurnMessage(streaming !== null));
          continue;
        }

        const hasRunningToolCall = false;
        if (
          !shouldClearOrphanRunning({ ...base, isStreaming: streaming, hasRunningToolCall })
        ) {
          if (streaming === true) managed.lastActivityAt = now;
          continue;
        }
        this.clearOrphanRunning(managed, ORPHAN_RUNNING_MESSAGE);
      }
    } finally {
      this.sweepingStalls = false;
    }
  }

  /** 线程标着 running 但回合其实已经结束：直接恢复成空闲。 */
  private clearOrphanRunning(managed: ManagedSession, message: string): void {
    const threadId = managed.threadId;
    console.warn(`[PiSessionManager] 恢复僵尸状态 ${threadId}: ${message}`);
    managed.lastActivityAt = Date.now();
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, { status: "idle", isCompacting: false });
    this.emitSnapshotAndSettled(threadId, "completed", message);
  }

  /** 把卡住的回合强行收尾：提交已经产生的文本，标成 error 并发出 settled。 */
  private forceSettleStalledTurn(managed: ManagedSession, reason: string): void {
    const threadId = managed.threadId;
    const message = reason;
    console.warn(`[PiSessionManager] 收尾卡住的回合 ${threadId}: ${message}`);
    if (managed.activeTurn) {
      this.runtime.commitActiveAssistantTurn(managed, message);
    }
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, {
      status: "error",
      lastError: message,
      isCompacting: false,
    });
    this.emitSnapshotAndSettled(threadId, "failed", message);
  }

  getManagedProcesses(): Array<{
    readonly threadId: string;
    readonly engine: "pi";
    readonly pid: number;
    readonly busy: boolean;
    readonly hasSubagentActivity: boolean;
    readonly processCount: number;
    readonly descendantCount: number;
    readonly rssBytes: number;
    readonly idleMs: number;
  }> {
    const now = Date.now();
    const out = [];
    for (const [threadId, managed] of this.sessions) {
      const pid = managed.proc.pid;
      if (!pid) continue;
      const summary = this.db.getThreadSummary(threadId);
      const busy =
        managed.activeTurn !== null ||
        summary?.status === "running" ||
        summary?.status === "waiting";
      const stats = inspectProcessTree(pid);
      out.push({
        threadId,
        engine: "pi" as const,
        pid,
        busy,
        hasSubagentActivity: false,
        processCount: stats.processCount,
        descendantCount: stats.descendantPids.length,
        rssBytes: stats.totalRssBytes,
        idleMs: busy ? 0 : Math.max(0, now - managed.lastActivityAt),
      });
    }
    return out;
  }

  /** 回收当前处于空闲态的常驻 pi RPC 子进程（例如 pi CLI 升级后，让后续会话自动拉起新版二进制）。 */
  recycleIdleSessions(): number {
    let recycled = 0;
    for (const [threadId, managed] of [...this.sessions.entries()]) {
      if (this.startingThreads.has(threadId)) continue;
      const summary = this.db.getThreadSummary(threadId);
      if (managed.activeTurn || summary?.status === "running" || summary?.status === "waiting") {
        continue;
      }
      this.disposeSession(threadId);
      recycled += 1;
    }
    return recycled;
  }

  shutdown(): void {
    clearInterval(this.reaperTimer);
    clearInterval(this.stallTimer);
    for (const threadId of [...this.sessions.keys()]) {
      this.disposeSession(threadId, true);
    }
  }

  getCachedCatalog(): {
    readonly models: readonly ModelDescriptor[];
    readonly commands: readonly SlashCommandDescriptor[];
  } {
    return { models: this.cachedModels, commands: this.cachedCommands };
  }

  /**
   * 预热模型/命令目录。
   *
   * `force: true` 时忽略「已加载」短路，强制重新问一次 pi —— /api/catalog/refresh
   * 必须走这条路，否则手机端刷新永远是空转（models.json 改了也看不到）。
   * 刷新失败时保留旧缓存：宁可显示旧目录，也不要让模型选择器变成空的。
   */
  async warmCatalog(cwd: string, opts: { readonly force?: boolean } = {}): Promise<void> {
    const force = opts.force === true;
    if (!force && this.catalogLoaded && this.cachedModels.length > 0) return;
    const effectiveCwd = fs.existsSync(cwd) ? cwd : process.cwd();
    const piChannel = this.channels?.resolveChannel(null, "pi");
    const runtime =
      piChannel && this.channels
        ? this.channels.resolveRuntime(piChannel)
        : { binPath: this.config.piBin, extraArgs: [], env: {} };

    // pi 冷启动要加载全部扩展，15s 可能不够。超时后必须重试，否则模型目录
    // 会永久为空，上下文窗口只能退回 128k 兜底（表现为占用永远 100%）。
    for (let attempt = 1; attempt <= 3; attempt += 1) {
      const proc = new PiRpcProcess();
      let read = false;
      try {
        proc.start({
          piBin: runtime.binPath,
          cwd: effectiveCwd,
          ephemeral: true,
          extraArgs: runtime.extraArgs,
          env: runtime.env,
        });
        read = await this.refreshCatalogFromProc(proc, 15_000 * attempt);
      } catch (err) {
        console.warn(`[PiSessionManager] warmCatalog attempt ${attempt} failed:`, err);
      } finally {
        proc.stop();
      }
      // 只有本轮真的读到了目录才算成功；旧缓存非空不代表本次刷新成功。
      if (read) break;
      if (attempt < 3) await new Promise((resolve) => setTimeout(resolve, 1_500 * attempt));
    }

    this.catalogLoaded = this.cachedModels.length > 0;
  }

  private async refreshCatalogFromProc(proc: PiRpcProcess, timeoutMs = 15_000): Promise<boolean> {
    if (this.catalogRefreshing) return false;
    this.catalogRefreshing = true;
    try {
      return await this.readCatalog(proc, timeoutMs);
    } finally {
      this.catalogRefreshing = false;
    }
  }

  private async readCatalog(proc: PiRpcProcess, timeoutMs: number): Promise<boolean> {
    let modelsRead = false;
    try {
      const modelsRes = (await proc.call<{ models?: Array<Record<string, unknown>> }>(
        "get_available_models",
        {},
        timeoutMs,
      )) ?? {};
      if (Array.isArray(modelsRes.models)) {
        const nextRaw = new Map<string, Record<string, unknown>>();
        this.cachedModels = modelsRes.models.map((m) => {
          const provider = String(m.provider ?? "");
          const id = String(m.id ?? "");
          if (provider && id) nextRaw.set(`${provider}/${id}`, m);
          return {
            provider,
            id,
            name: String(m.name ?? m.id ?? ""),
            reasoning: Boolean(m.reasoning),
            supportsImage: Array.isArray(m.input) ? m.input.includes("image") : false,
            contextWindow: typeof m.contextWindow === "number" ? m.contextWindow : 128_000,
            maxTokens: typeof m.maxTokens === "number" ? m.maxTokens : 8192,
          };
        });
        this.cachedRawModels = nextRaw;
        modelsRead = true;
      }
    } catch {
      // ignore catalog errors
    }
    try {
      const cmdRes = (await proc.call<{ commands?: Array<Record<string, unknown>> }>(
        "get_commands",
        {},
        timeoutMs,
      )) ?? {};
      if (Array.isArray(cmdRes.commands)) {
        this.cachedCommands = withPiBuiltinSlashCommands(
          cmdRes.commands.map((c) => ({
            name: String(c.name ?? ""),
            description: String(c.description ?? ""),
            source: String(c.source ?? "extension"),
          })),
        );
      } else {
        this.cachedCommands = withPiBuiltinSlashCommands([]);
      }
    } catch {
      // ignore command discovery errors
    }

    return modelsRead;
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

  private findRawModelMeta(
    provider: string | null | undefined,
    modelId: string | null | undefined,
    fallbackModel?: Record<string, unknown>,
  ): Record<string, unknown> | undefined {
    if (fallbackModel && typeof fallbackModel === "object") {
      return fallbackModel;
    }
    if (provider && modelId) {
      const exact = this.cachedRawModels.get(`${provider}/${modelId}`);
      if (exact) return exact;
    }
    if (modelId) {
      const resolved = resolveModelRef(this.cachedModels, provider, modelId);
      if (resolved) {
        const mapped = this.cachedRawModels.get(`${resolved.provider}/${resolved.id}`);
        if (mapped) return mapped;
      }
    }
    return undefined;
  }

  private async fetchAvailableThinkingLevels(
    proc: PiRpcProcess,
    provider: string | null | undefined,
    modelId: string | null | undefined,
    fallbackModel?: Record<string, unknown>,
  ): Promise<ThinkingLevel[]> {
    const levelsRes = await proc
      .call<{ levels?: string[] }>("get_available_thinking_levels", {}, 8_000)
      .catch(() => null);
    return filterPiThinkingLevels(
      levelsRes?.levels,
      this.findRawModelMeta(provider, modelId, fallbackModel),
    );
  }

  getAvailableThinkingLevels(threadId: string): ThinkingLevel[] {
    const active = this.sessions.get(threadId);
    if (active) return active.availableThinkingLevels;
    const summary = this.db.getThreadSummary(threadId);
    return filterPiThinkingLevels(
      null,
      this.findRawModelMeta(summary?.provider, summary?.modelId),
    );
  }

  async ensureSession(threadId: string): Promise<ManagedSession> {
    const inflight = this.ensureInFlight.get(threadId);
    if (inflight) return inflight;
    const promise = this.ensureSessionInternal(threadId).finally(() => {
      if (this.ensureInFlight.get(threadId) === promise) {
        this.ensureInFlight.delete(threadId);
      }
    });
    this.ensureInFlight.set(threadId, promise);
    return promise;
  }

  private async ensureSessionInternal(threadId: string): Promise<ManagedSession> {
    const existing = this.sessions.get(threadId);
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) {
      throw new Error(`会话 ${threadId} 不存在`);
    }

    const effectiveCwd = summary.worktreePath && fs.existsSync(summary.worktreePath)
      ? summary.worktreePath
      : summary.cwd;

    const channel = this.channels?.resolveChannel(summary.channelId, "pi");
    const channelId = channel?.id ?? summary.channelId ?? "pi";

    if (
      existing &&
      existing.proc.isAlive &&
      existing.cwd === effectiveCwd &&
      existing.channelId === channelId
    ) {
      existing.lastActivityAt = Date.now();
      return existing;
    }
    if (existing) {
      this.disposeSession(threadId);
    }

    const raw = this.db.getThreadRaw(threadId);
    const proc = new PiRpcProcess();
    const managed: ManagedSession = {
      threadId,
      channelId,
      proc,
      cwd: fs.existsSync(effectiveCwd) ? effectiveCwd : process.cwd(),
      contextWindow: 0,
      activeTurn: null,
      availableThinkingLevels: ["off", "minimal", "low", "medium", "high"],
      nativeCompacting: false,
      heldPrompts: [],
      lastActivityAt: Date.now(),
      streamFlushTimer: null,
      lastStderr: null,
    };

    proc.on("stderr", (text: string) => {
      managed.lastStderr = text.slice(-800);
    });

    proc.on("event", (ev: Record<string, unknown>) => {
      this.handlePiEvent(managed, ev);
    });

    proc.on("exit", ({ code }) => {
      clearAgentEndFallbackTimer(managed);
      if (managed.streamFlushTimer) {
        clearTimeout(managed.streamFlushTimer);
        managed.streamFlushTimer = null;
      }
      if (this.sessions.get(threadId) === managed) {
        this.sessions.delete(threadId);
      }
      if (managed.activeTurn) {
        managed.activeTurn = null;
        this.bus.broadcastThread(threadId, {
          type: "stream.delta",
          payload: { threadId, liveStream: null },
        });
      }
      const cur = this.db.getThreadSummary(threadId);
      if (cur && (cur.status === "running" || cur.status === "waiting")) {
        const errText =
          code !== 0 && code !== null
            ? managed.lastStderr || `Pi 进程意外退出（退出码 ${code}）`
            : null;
        this.db.clearPendingRequestsForThread(threadId);
        this.db.updateThread(threadId, {
          status: errText ? "error" : "idle",
          lastError: errText,
          isCompacting: false,
        });
        this.emitSnapshotAndSettled(threadId, errText ? "failed" : "completed", errText);
      }
    });

    // 历史会话里可能存着剥了分组前缀的旧 id（如 magpie/claude-sonnet-4-6），
    // pi 的 --model 需要完整 id，先规范化再启动，否则进程一起来就 Model not found。
    const canonical = resolveModelRef(this.cachedModels, summary.provider, summary.modelId);
    const startProvider = canonical?.provider ?? summary.provider;
    const startModelId = canonical?.id ?? summary.modelId;
    if (canonical && (canonical.provider !== summary.provider || canonical.id !== summary.modelId)) {
      this.db.updateThread(threadId, { provider: canonical.provider, modelId: canonical.id });
    }

    // 从别的引擎切过来时，带上一段历史摘要注入系统提示，避免新引擎完全失忆；
    // 同时注入 Apsis 移动端 Mermaid/SVG 图表、页面产物与下一步建议胶囊约定。
    const contextSeed = this.db.getContextSeed(threadId);
    const piSystemPromptAppend = contextSeed?.trim()
      ? `${APSIS_CLIENT_RENDER_INSTRUCTIONS}\n\n${contextSeed.trim()}`
      : APSIS_CLIENT_RENDER_INSTRUCTIONS;

    const runtime =
      channel && this.channels
        ? this.channels.resolveRuntime(channel)
        : { binPath: this.config.piBin, extraArgs: [], env: {} };
    const procEnv = buildArtifactProcessEnv(this.config, threadId, managed.cwd, runtime.env);

    proc.start({
      piBin: runtime.binPath,
      cwd: managed.cwd,
      sessionDir: this.config.sessionsDir,
      sessionId: threadId,
      sessionFile: raw?.piSessionFile && fs.existsSync(raw.piSessionFile) ? raw.piSessionFile : null,
      provider: startProvider,
      modelId: startModelId,
      thinkingLevel: summary.thinkingLevel,
      systemPromptAppend: piSystemPromptAppend,
      extraArgs: runtime.extraArgs,
      env: procEnv,
    });
    if (contextSeed) this.db.clearContextSeed(threadId);

    this.sessions.set(threadId, managed);
    this.startingThreads.add(threadId);

    try {
      const state = (await proc.call<Record<string, unknown>>("get_state", {}, 15_000)) ?? {};
      const piSessionFile = typeof state.sessionFile === "string" ? state.sessionFile : null;
      managed.piSessionId =
        (typeof state.sessionId === "string" && state.sessionId.trim()) ||
        extractPiSessionIdFromFile(piSessionFile);
      const model = (state.model as Record<string, unknown> | undefined) ?? undefined;
      const thinkingLevel =
        typeof state.thinkingLevel === "string"
          ? (state.thinkingLevel as ThinkingLevel)
          : summary.thinkingLevel;

      this.db.updateThread(threadId, {
        piSessionFile,
        provider: typeof model?.provider === "string" ? model.provider : startProvider,
        modelId: typeof model?.id === "string" ? model.id : startModelId,
        thinkingLevel,
      });

      if (typeof model?.contextWindow === "number" && model.contextWindow > 0) {
        managed.contextWindow = model.contextWindow;
      } else {
        const resolved = resolveContextWindow(this.cachedModels, startProvider, startModelId);
        if (resolved > 0) managed.contextWindow = resolved;
      }

      const resolvedProvider = typeof model?.provider === "string" ? model.provider : startProvider;
      const resolvedModelId = typeof model?.id === "string" ? model.id : startModelId;
      managed.availableThinkingLevels = await this.fetchAvailableThinkingLevels(
        proc,
        resolvedProvider,
        resolvedModelId,
        model,
      );

      if (!this.catalogLoaded || this.cachedModels.length === 0) {
        void this.refreshCatalogFromProc(proc).then(() => {
          this.catalogLoaded = this.cachedModels.length > 0;
        });
      }
      if (piSessionFile) {
        void this.refreshContextFromStats(managed);
      }
    } catch (err) {
      console.warn(`[PiSessionManager] initial state sync warning for ${threadId}:`, err);
    } finally {
      this.startingThreads.delete(threadId);
    }

    return managed;
  }

  private async refreshContextFromStats(managed: ManagedSession): Promise<void> {
    if (!managed.proc.isAlive) return;
    const raw = await managed.proc
      .call<Record<string, unknown>>("get_session_stats", {}, 2_000)
      .catch(() => null);
    const parsed = parsePiSessionStats(raw);
    if (!parsed) return;
    if (this.sessions.get(managed.threadId) !== managed) return;

    const summary = this.db.getThreadSummary(managed.threadId);
    const prev = this.db.getContextStats(managed.threadId);
    const resolved = resolveEffectiveContextWindow({
      modelId: summary?.modelId,
      engine: "pi",
      runtimeWindow: parsed.contextWindow,
      persistedWindow: prev.contextWindow,
      usedTokens: parsed.contextTokens,
    });
    const contextWindow = resolved.contextWindow || parsed.contextWindow;
    if (contextWindow > 0 && resolved.source !== "unknown") {
      managed.contextWindow = contextWindow;
    }
    const contextPercent =
      contextWindow > 0
        ? Math.min(100, Math.round((parsed.contextTokens / contextWindow) * 1000) / 10)
        : 0;
    const nextStats: ContextStats = {
      ...prev,
      contextTokens: parsed.contextTokens,
      contextWindow,
      contextPercent,
      contextWindowSource: resolved.source,
    };
    this.db.setContextStats(managed.threadId, nextStats);
    this.bus.broadcastThread(managed.threadId, {
      type: "context.updated",
      payload: { threadId: managed.threadId, contextStats: nextStats },
    });
  }

  private async flushHeldPrompts(managed: ManagedSession): Promise<void> {
    if (managed.flushingHeldPrompts || managed.nativeCompacting || !managed.proc.isAlive) return;
    managed.flushingHeldPrompts = true;
    try {
      let runActive = managed.activeTurn !== null;
      while (!managed.nativeCompacting && managed.heldPrompts.length > 0 && managed.proc.isAlive) {
        if (this.sessions.get(managed.threadId) !== managed) {
          managed.heldPrompts.length = 0;
          break;
        }
        const next = managed.heldPrompts.shift()!;
        const rpcCommand: "prompt" | "steer" | "follow_up" = runActive
          ? next.command === "prompt"
            ? "follow_up"
            : next.command
          : "prompt";
        try {
          await managed.proc.call(rpcCommand, next.params, 20_000);
          runActive = true;
        } catch (err) {
          if (isPiCompactingPromptRejection(err)) {
            managed.heldPrompts.unshift(next);
            managed.nativeCompacting = true;
            this.db.updateThread(managed.threadId, { isCompacting: true });
            this.broadcastShellSnapshot();
            break;
          }
          const detail = err instanceof Error ? err.message : String(err);
          console.warn(`[PiSessionManager] 补发暂存 prompt 失败 ${managed.threadId}: ${detail}`);
          this.db.updateThread(managed.threadId, { status: "error", lastError: detail });
          this.broadcastShellSnapshot();
        }
      }
    } finally {
      managed.flushingHeldPrompts = false;
    }
  }

  private schedulePendingRequestExpiry(
    managed: ManagedSession,
    requestId: string,
    timeoutMs: number,
  ): void {
    this.clearPendingRequestTimers(managed, requestId);
    const timers = (managed.pendingRequestTimers ??= new Map());
    const timer = setTimeout(() => {
      timers.delete(requestId);
      const cur = this.db.getThreadSummary(managed.threadId);
      if (cur?.pendingRequest?.id !== requestId) return;
      this.db.deletePendingRequest(requestId);
      if (cur.status === "waiting") {
        this.db.updateThread(managed.threadId, { status: "running" });
      }
      this.bus.broadcastThread(managed.threadId, {
        type: "ui.request",
        payload: { threadId: managed.threadId, request: null },
      });
      this.broadcastShellSnapshot();
    }, timeoutMs);
    timer.unref?.();
    timers.set(requestId, timer);
  }

  private clearPendingRequestTimers(managed: ManagedSession, requestId?: string): void {
    const timers = managed.pendingRequestTimers;
    if (!timers) return;
    if (requestId) {
      const t = timers.get(requestId);
      if (t) {
        clearTimeout(t);
        timers.delete(requestId);
      }
      return;
    }
    for (const t of timers.values()) {
      clearTimeout(t);
    }
    timers.clear();
  }

  disposeSession(threadId: string, immediate = false): void {
    this.subagentsByThread.delete(threadId);
    const managed = this.sessions.get(threadId);
    if (!managed) return;
    managed.heldPrompts.length = 0;
    clearAgentEndFallbackTimer(managed);
    this.clearPendingRequestTimers(managed);
    if (managed.streamFlushTimer) clearTimeout(managed.streamFlushTimer);
    this.sessions.delete(threadId);
    managed.proc.stop(immediate);
  }

  async sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }> {
    const managed = await this.ensureSession(input.threadId);
    managed.lastActivityAt = Date.now();

    const attachments: AttachmentRef[] = [];
    const piImages: Array<{ type: "image"; data: string; mimeType: string }> = [];
    const extraFileNotes: string[] = [];

    for (const attId of input.attachmentIds ?? []) {
      const att = this.db.getAttachment(attId);
      if (!att || !fs.existsSync(att.path)) continue;
      attachments.push(att);
      if (att.mimeType.startsWith("image/")) {
        const data = fs.readFileSync(att.path).toString("base64");
        piImages.push({ type: "image", data, mimeType: att.mimeType });
      } else {
        extraFileNotes.push(`[用户上传文件: ${att.name} | 路径: ${att.path}]`);
      }
    }

    const combinedText = [input.text.trim(), ...extraFileNotes].filter(Boolean).join("\n\n");
    if (!combinedText && piImages.length === 0) {
      throw new Error("消息内容不能为空");
    }

    const userMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId: input.threadId,
      role: "user",
      text: input.text.trim() || (attachments.length > 0 ? "[附件]" : ""),
      thinking: null,
      toolCalls: [],
      attachments,
      usage: null,
      createdAt: new Date().toISOString(),
    };
    this.db.appendMessage(userMsg);
    this.bus.broadcastThread(input.threadId, {
      type: "message.committed",
      payload: { threadId: input.threadId, message: userMsg },
    });

    // 对齐 t3code：支持 `/compact` 及 `/compact 自定义保留说明` 直接映射到 RPC compact
    const compactCmd = attachments.length === 0 ? parsePiCompactCommand(input.text) : null;
    if (compactCmd) {
      await this.compactThread(input.threadId, compactCmd.customInstructions);
      return { disposition: "compacting", message: userMsg };
    }

    const summary = this.db.getThreadSummary(input.threadId);
    const isLive = summary?.status === "running" || summary?.status === "waiting";
    let command: "prompt" | "steer" | "follow_up" = "prompt";
    if (input.mode === "steer" && isLive) command = "steer";
    else if (input.mode === "follow_up" && isLive) command = "follow_up";
    else if (isLive && !combinedText.startsWith("/")) command = "steer";

    this.db.updateThread(input.threadId, { status: "running", lastError: null });
    this.broadcastShellSnapshot();

    const params: Record<string, unknown> = { message: combinedText || "请查看图片" };
    if (piImages.length > 0) params.images = piImages;
    // 兼容 Pi 0.73+：即使本地状态刚切回 idle 但底层仍在收尾，传 streamingBehavior 可避免报 "Specify streamingBehavior"
    if (command === "prompt") {
      params.streamingBehavior = input.mode === "follow_up" ? "followUp" : "steer";
    }

    if (managed.nativeCompacting) {
      managed.heldPrompts.push({ command, params });
      return { disposition: "queued_compacting", message: userMsg };
    }

    if (command === "prompt") {
      managed.pendingRequestStartedAt = Date.now();
    }
    try {
      const res = (await managed.proc.call<{ disposition?: string }>(command, params, 20_000)) ?? {};
      return { disposition: res.disposition ?? "started", message: userMsg };
    } catch (err) {
      if (isPiCompactingPromptRejection(err)) {
        // 竞态兜底：compaction_start 尚未到达前发出的 prompt 被 Pi 拒绝时，插回队首等待压缩结束补发
        managed.nativeCompacting = true;
        managed.heldPrompts.unshift({ command, params });
        this.db.updateThread(input.threadId, { isCompacting: true });
        this.broadcastShellSnapshot();
        return { disposition: "queued_compacting", message: userMsg };
      }
      const errMsg = err instanceof Error ? err.message : String(err);
      this.db.updateThread(input.threadId, { status: "error", lastError: errMsg });
      this.broadcastShellSnapshot();
      throw err;
    }
  }

  async abortThread(threadId: string): Promise<void> {
    const managed = this.sessions.get(threadId);
    if (!managed) {
      this.db.updateThread(threadId, { status: "interrupted", isCompacting: false });
      this.db.clearPendingRequestsForThread(threadId);
      this.broadcastShellSnapshot();
      return;
    }
    managed.lastActivityAt = Date.now();
    this.clearPendingRequestTimers(managed);
    this.db.clearPendingRequestsForThread(threadId);
    // 对齐 t3code：Pi 在 abort 后会把排队的 steer/follow_up 留给下次 prompt（0.86 前甚至会立刻开跑），
    // 因此停止前先尝试 clear_queue；Pi <0.84.4 不支持该指令时静默回退。
    const heldCleared = managed.heldPrompts
      .splice(0, managed.heldPrompts.length)
      .map((item) => (typeof item.params.message === "string" ? item.params.message : ""));
    const cleared = [...heldCleared, ...await managed.proc
      .call<Record<string, unknown>>("clear_queue", {}, 2_000)
      .then((res) => extractClearedQueueTexts(res))
      .catch(() => [] as string[])];
    if (cleared.length > 0) {
      const nonEmpty = cleared.filter((t) => t.trim().length > 0);
      const noticeText =
        nonEmpty.length > 0
          ? `已中止并清空 ${cleared.length} 条未读排队消息：\n\n${nonEmpty.join("\n\n")}`.slice(0, 2_000)
          : `已中止并清空 ${cleared.length} 条未读排队消息。`;
      const noticeMsg: ThreadMessage = {
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text: noticeText,
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(noticeMsg);
      this.bus.broadcastThread(threadId, {
        type: "message.committed",
        payload: { threadId, message: noticeMsg },
      });
    }
    await managed.proc.call("abort", {}, 10_000).catch(() => {});
  }

  async compactThread(threadId: string, customInstructions?: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();
    managed.nativeCompacting = true;
    this.db.updateThread(threadId, { isCompacting: true });
    this.broadcastShellSnapshot();
    const trimmed = customInstructions?.trim();
    const params = trimmed ? { customInstructions: trimmed } : {};
    try {
      await managed.proc.call("compact", params, 60_000);
    } catch (err) {
      managed.nativeCompacting = false;
      this.db.updateThread(threadId, { isCompacting: false });
      this.broadcastShellSnapshot();
      void this.flushHeldPrompts(managed);
      throw err;
    }
  }

  async clearThreadContext(threadId: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();
    await managed.proc.call("new_session", {}, 15_000);
    const state = (await managed.proc.call<Record<string, unknown>>("get_state", {}, 10_000)) ?? {};
    const nextPiSessionFile = typeof state.sessionFile === "string" ? state.sessionFile : null;
    managed.piSessionId =
      (typeof state.sessionId === "string" && state.sessionId.trim()) ||
      extractPiSessionIdFromFile(nextPiSessionFile);
    this.subagentsByThread.delete(threadId);
    managed.activeTurn = null;
    managed.nativeCompacting = false;
    managed.heldPrompts.length = 0;
    clearAgentEndFallbackTimer(managed);
    this.clearPendingRequestTimers(managed);
    if (managed.streamFlushTimer) {
      clearTimeout(managed.streamFlushTimer);
      managed.streamFlushTimer = null;
    }
    this.db.clearMessages(threadId);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.clearContextStats(threadId);
    const resetStats = this.db.getContextStats(threadId);
    this.db.updateThread(threadId, {
      piSessionFile: nextPiSessionFile,
      status: "idle",
      isCompacting: false,
      lastError: null,
      latestAssistantPreview: null,
    });
    this.bus.broadcastThread(threadId, {
      type: "stream.delta",
      payload: { threadId, liveStream: null },
    });
    this.bus.broadcastThread(threadId, {
      type: "ui.request",
      payload: { threadId, request: null },
    });
    this.bus.broadcastThread(threadId, {
      type: "context.updated",
      payload: { threadId, contextStats: resetStats },
    });
    this.bus.broadcastThread(threadId, {
      type: "thread.reset",
      payload: { threadId },
    });
    this.broadcastShellSnapshot();
  }

  async updateModelAndThinking(input: {
    readonly threadId: string;
    readonly provider?: string;
    readonly modelId?: string;
    readonly thinkingLevel?: ThinkingLevel;
  }): Promise<{ readonly availableThinkingLevels: ThinkingLevel[] }> {
    const managed = await this.ensureSession(input.threadId);
    managed.lastActivityAt = Date.now();

    if (input.modelId) {
      // magpie 的 id 带分组前缀（antigravity/…），客户端传剥了前缀的短 id 时在这里补回，
      // 否则 pi 会抛 Model not found: magpie/<短 id>。
      const resolvedModel = resolveModelRef(this.cachedModels, input.provider, input.modelId);
      const provider =
        resolvedModel?.provider ??
        input.provider ??
        this.db.getThreadSummary(input.threadId)?.provider;
      if (!provider) {
        throw new Error("切换 Pi 模型需要提供 provider（或先刷新模型目录）");
      }
      const modelId = resolvedModel?.id ?? input.modelId;
      try {
        await managed.proc.call("set_model", { provider, modelId });
      } catch (err) {
        const hints = suggestModels(this.cachedModels, input.provider, input.modelId);
        const base = err instanceof Error ? err.message : String(err);
        throw new Error(
          hints.length > 0
            ? `${base}。你是想找：${hints.join("、")}？`
            : `${base}（当前目录共 ${this.cachedModels.length} 个模型，可尝试刷新模型列表）`,
        );
      }
      this.db.updateThread(input.threadId, { provider, modelId });
      const resolvedWindow = resolveContextWindow(this.cachedModels, provider, modelId);
      if (resolvedWindow > 0) managed.contextWindow = resolvedWindow;
      managed.availableThinkingLevels = await this.fetchAvailableThinkingLevels(
        managed.proc,
        provider,
        modelId,
      );
      if (!input.thinkingLevel) {
        const currentLevel = this.db.getThreadSummary(input.threadId)?.thinkingLevel;
        const clampedCurrent = clampPiThinkingLevel(currentLevel, managed.availableThinkingLevels);
        if (clampedCurrent && clampedCurrent !== currentLevel) {
          await managed.proc.call("set_thinking_level", { level: clampedCurrent }).catch(() => {});
          this.db.updateThread(input.threadId, { thinkingLevel: clampedCurrent });
        }
      }
    }

    if (input.thinkingLevel) {
      const targetLevel =
        clampPiThinkingLevel(input.thinkingLevel, managed.availableThinkingLevels) ??
        input.thinkingLevel;
      await managed.proc.call("set_thinking_level", { level: targetLevel });
      const stateAfter = await managed.proc
        .call<Record<string, unknown>>("get_state", {}, 4_000)
        .catch(() => null);
      const appliedLevel =
        typeof stateAfter?.thinkingLevel === "string"
          ? (stateAfter.thinkingLevel as ThinkingLevel)
          : targetLevel;
      this.db.updateThread(input.threadId, { thinkingLevel: appliedLevel });
    }

    this.broadcastShellSnapshot();
    return { availableThinkingLevels: managed.availableThinkingLevels };
  }

  async respondUiRequest(input: {
    readonly threadId: string;
    readonly requestId: string;
    readonly value?: string;
    readonly confirmed?: boolean;
    readonly cancelled?: boolean;
  }): Promise<void> {
    const managed = this.sessions.get(input.threadId);
    const summary = this.db.getThreadSummary(input.threadId);
    const isStillPending = summary?.pendingRequest?.id === input.requestId;
    if (managed) {
      this.clearPendingRequestTimers(managed, input.requestId);
    }
    this.db.deletePendingRequest(input.requestId);
    if (managed && managed.proc.isAlive && isStillPending) {
      managed.lastActivityAt = Date.now();
      managed.proc.sendRaw({
        type: "extension_ui_response",
        id: input.requestId,
        ...(input.cancelled
          ? { cancelled: true }
          : input.confirmed !== undefined
            ? { confirmed: input.confirmed }
            : { value: input.value ?? "" }),
      });
      this.db.updateThread(input.threadId, { status: "running" });
    }
    if (isStillPending) {
      this.bus.broadcastThread(input.threadId, {
        type: "ui.request",
        payload: { threadId: input.threadId, request: null },
      });
    }
    this.broadcastShellSnapshot();
  }

  async runBashCommand(threadId: string, command: string): Promise<{ readonly output: string; readonly exitCode: number }> {
    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();
    const res = (await managed.proc.call<{ output?: string; exitCode?: number }>(
      "bash",
      { command },
      120_000,
    )) ?? {};
    return {
      output: res.output ?? "",
      exitCode: typeof res.exitCode === "number" ? res.exitCode : 0,
    };
  }

  /** 启动一次性 `--no-session` Pi RPC 进程完成标题总结，适用于 OAuth/扩展模型兜底。 */
  async runOneShotPrompt(input: {
    readonly provider: string;
    readonly modelId: string;
    readonly channelId?: string | null;
    readonly systemPrompt?: string | null;
    readonly userPrompt: string;
    readonly timeoutMs?: number;
  }): Promise<string> {
    const channel = this.channels?.resolveChannel(input.channelId ?? null, "pi");
    const runtime =
      channel && this.channels
        ? this.channels.resolveRuntime(channel)
        : { binPath: this.config.piBin, extraArgs: [] as string[], env: {} as Record<string, string> };
    const resolved = resolveModelRef(this.cachedModels, input.provider, input.modelId);
    const provider = resolved?.provider ?? input.provider;
    const modelId = resolved?.id ?? input.modelId;
    const timeoutMs = input.timeoutMs ?? 25_000;

    const proc = new PiRpcProcess();
    let collectedText = "";
    let fallbackEndText = "";
    let streamError: string | null = null;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let endFallbackTimer: ReturnType<typeof setTimeout> | null = null;
    let retrying = false;

    const clearEndFallback = () => {
      if (endFallbackTimer) {
        clearTimeout(endFallbackTimer);
        endFallbackTimer = null;
      }
    };

    const settled = new Promise<string>((resolve, reject) => {
      let done = false;
      const finishOk = () => {
        if (done) return;
        done = true;
        if (timer) clearTimeout(timer);
        clearEndFallback();
        const text = (collectedText || fallbackEndText).trim();
        if (streamError && !text) {
          reject(new Error(streamError));
        } else {
          resolve(text);
        }
      };
      const finishErr = (err: unknown) => {
        if (done) return;
        done = true;
        if (timer) clearTimeout(timer);
        clearEndFallback();
        reject(err instanceof Error ? err : new Error(String(err)));
      };

      const scheduleEndFallback = () => {
        clearEndFallback();
        endFallbackTimer = setTimeout(() => {
          endFallbackTimer = null;
          if (!retrying) finishOk();
        }, PI_AGENT_END_SETTLE_FALLBACK_MS);
        endFallbackTimer.unref?.();
      };

      timer = setTimeout(() => {
        finishErr(new Error("Pi 标题总结超时"));
      }, timeoutMs);

      proc.on("process_error", finishErr);
      proc.on("exit", () => {
        if ((collectedText || fallbackEndText).trim()) finishOk();
        else finishErr(new Error(streamError || "Pi 进程提前退出"));
      });
      proc.on("event", (ev: Record<string, unknown>) => {
        const type = typeof ev.type === "string" ? ev.type : "";
        if (type === "agent_start") {
          clearEndFallback();
          return;
        }
        if (type === "auto_retry_start") {
          retrying = true;
          clearEndFallback();
          return;
        }
        if (type === "auto_retry_end") {
          retrying = false;
          if (ev.success === false) scheduleEndFallback();
          return;
        }
        if (type === "message_update") {
          const sub = (ev.assistantMessageEvent as Record<string, unknown> | undefined) ?? {};
          if (sub.type === "text_delta" && typeof sub.delta === "string") {
            collectedText += sub.delta;
          }
          return;
        }
        if (type === "message_end") {
          const msg = (ev.message as Record<string, unknown> | undefined) ?? {};
          if (msg.role === "assistant") {
            // 对齐 t3code：错误原文可能回显凭据，只保留 HTTP 状态码；后续重试成功则清除旧错误
            if (msg.stopReason === "error") {
              streamError = sanitizePiOneShotError(msg.errorMessage);
            } else {
              streamError = null;
            }
            if (Array.isArray(msg.content)) {
              const parts: string[] = [];
              for (const part of msg.content) {
                if (typeof part === "object" && part !== null) {
                  const rec = part as Record<string, unknown>;
                  if (rec.type === "text" && typeof rec.text === "string") {
                    parts.push(rec.text);
                  }
                }
              }
              if (parts.length > 0) fallbackEndText = parts.join("");
            }
          }
          return;
        }
        if (type === "agent_end") {
          // 兼容仅发射 agent_end 不发射 agent_settled 的 Pi 0.73.x
          if (!retrying) scheduleEndFallback();
          return;
        }
        // 等到 agent_settled 而非 agent_end，避免自动重试途中提前结束
        if (type === "agent_settled") {
          finishOk();
        }
      });
    });
    settled.catch(() => {});

    try {
      // 后台起标题强制禁用工具，防止误改工作区（保留扩展以兼容 OAuth/扩展模型）
      const oneShotArgs = runtime.extraArgs.some((a) => a === "--no-tools" || a === "-nt")
        ? runtime.extraArgs
        : [...runtime.extraArgs, "--no-tools"];
      proc.start({
        piBin: runtime.binPath,
        cwd: os.tmpdir(),
        ephemeral: true,
        provider,
        modelId,
        thinkingLevel: "off",
        systemPromptAppend: input.systemPrompt ?? null,
        extraArgs: oneShotArgs,
        env: runtime.env,
      });
      await proc.call("prompt", { message: input.userPrompt }, timeoutMs);
      return await settled;
    } finally {
      if (timer) clearTimeout(timer);
      clearEndFallback();
      proc.stop(true);
    }
  }

  private recordPiSubagent(
    managed: ManagedSession,
    event: ExtractedPiSubagentEvent,
    toolCallId: string,
  ): void {
    let bucket = this.subagentsByThread.get(managed.threadId);
    if (!bucket) {
      bucket = new Map();
      this.subagentsByThread.set(managed.threadId, bucket);
    }
    upsertTrackedPiSubagent(bucket, event, toolCallId);
  }

  private resolvePiSubagentsMap(threadId: string, summaryCwd?: string): Map<string, PiSubagentTrackedRecord> {
    const raw = this.db.getThreadRaw(threadId);
    const managed = this.sessions.get(threadId);
    const cwd = managed?.cwd ?? summaryCwd;
    const piSessionId = managed?.piSessionId ?? extractPiSessionIdFromFile(raw?.piSessionFile);
    const messages = this.db.listMessages(threadId);
    const liveToolCalls = managed?.activeTurn ? [...managed.activeTurn.toolCalls.values()] : [];
    const liveTracked = this.subagentsByThread.get(threadId);
    return collectPiSubagentsFromMessages({
      messages,
      liveToolCalls,
      liveTracked,
      cwd,
      piSessionId,
    });
  }

  /** 列出 Pi 会话下全部子代理（融合实时内存态 + 历史 `Agent` / `SubagentWorkflow` 工具记录）。 */
  listSubagents(threadId: string): {
    readonly threadId: string;
    readonly parentId: string | null;
    readonly subagents: readonly AgySubagentSummary[];
  } {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new AgySubagentError("NOT_FOUND", `会话不存在: ${threadId}`);
    const records = this.resolvePiSubagentsMap(threadId, summary.cwd);
    return {
      threadId,
      parentId: threadId,
      subagents: buildPiSubagentSummaries(threadId, records),
    };
  }

  /** 读取 Pi 子代理对话（优先解析 `@tintinweb/pi-subagents` 的 `.output` JSONL，缺失时自动用工具调用记录兜底）。 */
  readSubagentTranscript(threadId: string, childId: string, full = false): AgySubagentTranscript {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new AgySubagentError("NOT_FOUND", `会话不存在: ${threadId}`);
    const records = this.resolvePiSubagentsMap(threadId, summary.cwd);
    return buildPiSubagentTranscript({ threadId, childId, records, full });
  }

  private handlePiEvent(managed: ManagedSession, ev: Record<string, unknown>): void {
    managed.lastActivityAt = Date.now();
    const type = typeof ev.type === "string" ? ev.type : "";
    const handler = PI_EVENT_HANDLERS[type];
    if (handler) handler(this.runtime, managed, ev);
  }



  private broadcastShellSnapshot(): void {
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: this.db.listThreadSummaries(false) },
    });
  }

  private emitSnapshotAndSettled(
    threadId: string,
    kind: "completed" | "failed" | "needs-input",
    body: string | null,
    meta?: { readonly requestId?: string; readonly requestMethod?: string },
  ): void {
    const summary = this.db.getThreadSummary(threadId);
    this.broadcastShellSnapshot();
    if (summary) {
      this.bus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId,
          kind,
          title: summary.title,
          body: body ?? "已完成，点击查看结果",
          ...(meta?.requestId ? { requestId: meta.requestId } : {}),
          ...(meta?.requestMethod ? { requestMethod: meta.requestMethod } : {}),
        },
      });
    }
  }
}
