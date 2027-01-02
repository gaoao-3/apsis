import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { pathToFileURL } from "node:url";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import {
  APSIS_PROMPT_CONTEXT_END,
  APSIS_PROMPT_CONTEXT_START,
  buildApsisHubContextBlock,
  buildArtifactProcessEnv,
  extractBrainArtifactsFromMessage,
  extractInlineArtifactsFromMessage,
} from "../artifacts.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type {
  AttachmentRef,
  LiveStreamState,
  PendingUiFormField,
  PendingUiFormOption,
  PendingUiRequest,
  SlashCommandDescriptor,
  ThreadMessage,
  ThreadStatus,
  ThreadSummary,
  ThinkingLevel,
  TodoItem,
} from "../types.ts";
import { HubConnectClient, HubRpcError } from "./HubConnectClient.ts";
import { HubAccountManager } from "./HubAccountManager.ts";
import { HubModelTranslator, clampHubThinkingLevel } from "./HubModelTranslator.ts";
import { HubSubagentRegistry } from "./HubSubagentRegistry.ts";
import {
  decodeWorkspaceUri,
  isEphemeralHubSyncPath,
  isEphemeralWorkflowWorktreePath,
  isHiddenHubChildConversation,
  resolveProjectMatchForHubCwd,
} from "./hubSyncFilters.ts";
import {
  HubBattleManager,
  type EndHubBattleInput,
  type HubBattleState,
  type HubBattleWorktreeDiffResult,
  type StartHubBattleInput,
} from "./HubBattleManager.ts";
import {
  buildOrchestratorSettingsState,
  loadHubOrchestratorSettings,
  parseOrchestratorRoles,
  resolveOrchestratorDispatch,
  saveHubOrchestratorSettings,
  type HubOrchestratorRoles,
  type HubOrchestratorSettingsState,
} from "./HubOrchestratorSettings.ts";
import {
  HUB_SUPPORTED_RESPONSE_LANGUAGES,
  applyControlPlaneToPlannerConfig,
  extractControlPlaneAccountInfo,
  loadHubControlPlaneSettings,
  parseFeedPost,
  parseGeneratedCommitMessage,
  saveHubControlPlaneSettings,
  type HubControlPlaneSettingsState,
  type HubFeedPost,
  type HubGeneratedCommitMessage,
} from "./HubControlPlaneSettings.ts";
import {
  buildEmptySwarmSnapshot,
  hydrateThreadSummariesWithSwarm,
  listRecentSwarms,
  listSwarmMemberConversationIds,
  readSwarmMemberTranscriptFromDisk,
  readSwarmSnapshotForConversation,
  readThreadSwarmSummary,
  resolveSwarmMember,
  type SwarmMemberTranscriptResult,
  type SwarmSnapshot,
  type SwarmSnapshotQueryOptions,
  type SwarmSummaryBrief,
} from "./HubSwarmReader.ts";
import { planRevertByMessage } from "./HubRevertPlanner.ts";
import { AgySubagentError, type AgySubagentTranscript } from "../agy/subagentTranscript.ts";
import { readLatestAgyStepTelemetry } from "../agy/telemetryReader.ts";
import {
  HubTrajectoryReducer,
  type ProjectedMessageDraft,
} from "./HubTrajectoryReducer.ts";

export const AGY_HUB_CHANNEL_ID = "agy-hub";

const STREAM_BACKOFF_MIN_MS = 1_000;
const STREAM_BACKOFF_MAX_MS = 60_000;
const STREAM_HEALTHY_RESET_MS = 30_000;
const IDLE_SUBSCRIPTION_HIBERNATE_MS = 5 * 60_000;
const SUMMARY_BACKOFF_MS = 5_000;
const STREAM_FLUSH_MS = 60;
const SHELL_SNAPSHOT_DEBOUNCE_MS = 900;
const MAX_INLINE_IMAGE_BYTES = 15 * 1024 * 1024;
const INITIAL_STEP_WINDOW = 500;

interface PendingInteractionMeta {
  readonly requestId: string;
  readonly cascadeId: string;
  readonly threadId: string;
  readonly stepIndex: number;
  readonly trajectoryId: string | null;
  readonly kind: "permission" | "askQuestion";
  /** For askQuestion: remaining questions list to present one by one. */
  readonly questions: ReadonlyArray<Record<string, unknown>>;
  /** Index of question currently shown in PendingUiRequest. */
  readonly questionIndex: number;
  /** Accumulated answers for earlier questions in multi-question prompt. */
  readonly collectedResponses: Array<Record<string, unknown>>;
  /** Options shown in current PendingUiRequest (label -> option id). */
  readonly optionIdByLabel: Readonly<Record<string, string>>;
  readonly multiSelect: boolean;
}

interface LocalQueueItem {
  readonly messageId: string;
  readonly text: string;
  readonly attachments: readonly AttachmentRef[];
}

interface SubscriptionState {
  readonly cascadeId: string;
  readonly reducer: HubTrajectoryReducer;
  readonly threadIds: Set<string>;
  abortCtrl: AbortController | null;
  lastStatusByThread: Map<string, ThreadStatus | null>;
  awaitingTurnSinceByThread: Map<string, { atMs: number; baselineTotalSteps: number }>;
  pendingLocalUserTurnByThread: Map<string, { messageId: string; baselineTotalSteps: number; atMs: number }>;
  knownMessageIdsByThread: Map<string, Set<string>>;
  persistedStepEndByThread: Map<string, Map<string, number>>;
  task: Promise<void> | null;
  disposed: boolean;
  backoffMs: number;
  lastActivityAt: number;
  wakeBackoff: (() => void) | null;
  lastStatus: ThreadStatus | null;
  lastLiveIdByThread: Map<string, string | null>;
  initializedByThread: Set<string>;
  liveStreamByThread: Map<string, LiveStreamState | null>;
  flushTimerByThread: Map<string, ReturnType<typeof setTimeout>>;
  persistedFingerprintByThread: Map<string, Map<string, string>>;
  notifiedRequestIds: Set<string>;
  subagentRegistry: HubSubagentRegistry;
  lastTodosFingerprintByThread: Map<string, string>;
  suppressSettleUntilByThread: Map<string, number>;
  lastProjectedIdsByThread: Map<string, Set<string>>;
  localTelemetryPendingByThread: Set<string>;
  lastLocalTelemetryStepByThread: Map<string, number>;
}

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.length > 0 ? v : null;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function jitteredBackoff(ms: number): number {
  const factor = 0.8 + Math.random() * 0.4;
  return Math.max(250, Math.round(ms * factor));
}

export interface AgyHubSessionManagerOptions {
  readonly config?: DaemonConfig;
  readonly client?: HubConnectClient;
  readonly hubDescriptorPath?: string;
  readonly hubAutoStart?: boolean;
  readonly agyBin?: string;
  readonly channelId?: string;
  /** Disable global summary-to-sidebar auto sync (used by focused unit tests). */
  readonly enableSummarySync?: boolean;
  /** Allow `/tmp` ephemeral workspaces during summary auto-sync (for live integration tests only). */
  readonly allowEphemeralSummarySync?: boolean;
}

export class AgyHubSessionManager {
  readonly channelId: string;

  private readonly config?: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly bus: DaemonEventBus;
  private readonly channels?: ChannelRegistry;
  private readonly client: HubConnectClient;
  private readonly accountManager: HubAccountManager | null;
  private readonly translator = new HubModelTranslator();
  private readonly battleManager: HubBattleManager;
  private readonly enableSummarySync: boolean;
  private readonly allowEphemeralSummarySync: boolean;
  private pendingSummaryVerify = new Set<string>();
  private readonly instructionsInjectedCascades = new Set<string>();

  private readonly subscriptions = new Map<string, SubscriptionState>();
  private readonly interactionMeta = new Map<string, PendingInteractionMeta>();
  /**
   * 正在向 Hub 提交或已提交等待流推进的交互请求（`requestId -> submittedAtMs`），
   * 避免自动放行在每帧状态流重复打 RPC（触发 `input not registered` / `interaction channel is full`），
   * 也避免手动审批在 RPC RTT 期间被流帧重新弹出已关闭弹窗。
   */
  private readonly inFlightInteractionIds = new Map<string, number>();
  private readonly failedAutoApproveIds = new Set<string>();
  private readonly dispatchInFlight = new Set<string>();
  private readonly localQueues = new Map<string, LocalQueueItem[]>();
  private readonly cascadeCreationPromises = new Map<string, Promise<void>>();
  private idleReaperTimer: ReturnType<typeof setInterval> | null = null;

  private summaryAbort: AbortController | null = null;
  private summarySyncStarted = false;
  private modelCatalogPromise: Promise<void> | null = null;
  private modelCatalogLoadedAt = 0;
  private modelCatalogEpoch = 0;
  private orchestratorRolesCache: { readonly roles: HubOrchestratorRoles; readonly at: number } | null = null;
  private lastUserStatusRaw: Record<string, unknown> | null = null;
  private slashCommandsPromise: Promise<readonly SlashCommandDescriptor[]> | null = null;
  private slashCommandsLoadedAt = 0;
  private slashCommandsEpoch = 0;
  private cachedSlashCommands: readonly SlashCommandDescriptor[] = [];
  private slashCommandInfoByName = new Map<string, Record<string, unknown>>();
  private defaultModelIdHint: string | null = null;
  private shellSnapshotTimer: ReturnType<typeof setTimeout> | null = null;
  private lastShellSnapshotAt = 0;
  private lastSyncedHubTitles = new Map<string, string>();
  private readonly checkedCodeActionUpgradeThreads = new Set<string>();
  private disposed = false;
  private lastStreamErrorLogAt = 0;

  constructor(
    db: KeyCodeDatabase,
    bus: DaemonEventBus,
    channels?: ChannelRegistry,
    options: AgyHubSessionManagerOptions = {},
  ) {
    this.config = options.config;
    this.db = db;
    this.bus = bus;
    this.channels = channels;
    this.channelId = options.channelId ?? AGY_HUB_CHANNEL_ID;
    this.enableSummarySync = options.enableSummarySync !== false;
    this.allowEphemeralSummarySync = options.allowEphemeralSummarySync === true;
    const spawnEnv = options.config
      ? buildArtifactProcessEnv(options.config, "", "", {})
      : undefined;
    this.client =
      options.client ??
      new HubConnectClient({
        ...(options.hubDescriptorPath
          ? { hubDescriptorPath: options.hubDescriptorPath }
          : {}),
        autoStart: options.hubAutoStart !== false,
        ...(options.agyBin ? { agyBin: options.agyBin } : {}),
        ...(spawnEnv && Object.keys(spawnEnv).length > 0 ? { spawnEnv } : {}),
        hubPort: 4400,
        startupTimeoutMs: 25_000,
      });
    this.accountManager = options.config
      ? new HubAccountManager({
          dataDir: options.config.dataDir,
          client: this.client,
          hubPort: 4400,
          onSwitched: async () => {
            await this.handleHubAccountSwitched();
          },
        })
      : null;
    this.battleManager = new HubBattleManager(this.client, this.translator);
    this.idleReaperTimer = setInterval(() => this.reapIdleSubscriptions(), 5 * 60 * 1000);
    this.idleReaperTimer.unref?.();
  }

  private capMap<K, V>(map: Map<K, V>, maxSize: number): void {
    while (map.size > maxSize) {
      const oldest = map.keys().next().value;
      if (oldest === undefined) break;
      map.delete(oldest);
    }
  }

  private capSet<T>(set: Set<T>, maxSize: number): void {
    while (set.size > maxSize) {
      const oldest = set.values().next().value;
      if (oldest === undefined) break;
      set.delete(oldest);
    }
  }

  reapIdleSubscriptions(nowMs: number = Date.now(), idleTtlMs: number = 30 * 60 * 1000): number {
    const MAX_IDLE_SUBS = 20;
    const candidates: SubscriptionState[] = [];
    for (const sub of this.subscriptions.values()) {
      if (this.isCascadeBusy(sub)) continue;
      let hasActiveWork = false;
      for (const tid of sub.threadIds) {
        const awaiting = sub.awaitingTurnSinceByThread.get(tid);
        if (
          this.dispatchInFlight.has(tid) ||
          (awaiting !== undefined && nowMs - awaiting.atMs < 20_000) ||
          (this.localQueues.get(tid)?.length ?? 0) > 0
        ) {
          hasActiveWork = true;
          break;
        }
      }
      if (hasActiveWork) continue;
      candidates.push(sub);
    }
    candidates.sort((a, b) => a.lastActivityAt - b.lastActivityAt);
    let reaped = 0;
    for (const sub of candidates) {
      const expired = nowMs - sub.lastActivityAt >= idleTtlMs;
      const overCap = this.subscriptions.size > MAX_IDLE_SUBS;
      if (!expired && !overCap) break;
      this.disposeSubscription(sub);
      this.subscriptions.delete(sub.cascadeId);
      reaped += 1;
    }
    return reaped;
  }

  getClient(): HubConnectClient {
    return this.client;
  }

  getAccountManager(): HubAccountManager | null {
    return this.accountManager;
  }

  getAvailableModelIds(): string[] {
    return this.translator
      .getEntries()
      .filter((e) => !e.modelId.toLowerCase().endsWith("-disabled"))
      .map((e) => e.modelId);
  }

  private isModelAvailableInCatalog(modelId: string | null | undefined, usable: readonly string[]): boolean {
    const trimmed = modelId?.trim() ?? "";
    if (!trimmed) return false;
    if (usable.includes(trimmed)) return true;
    const family = this.translator.familyModelId(trimmed);
    if (!family) return false;
    return usable.some((id) => this.translator.familyModelId(id) === family);
  }

  private pickFallbackModelId(usable: readonly string[]): string {
    return (
      usable.find((id) => id === "gemini-4-neon-medium") ??
      usable.find((id) => id === "gemini-helium-high") ??
      usable[0]!
    );
  }

  private async reconcileThreadModelAfterAccountChange(threadId: string): Promise<void> {
    const usable = this.getAvailableModelIds();
    if (usable.length === 0) return;
    const curThread = this.db.getThreadSummary(threadId);
    if (!curThread || !this.isModelAvailableInCatalog(curThread.modelId, usable)) {
      await this.updateModel(threadId, this.pickFallbackModelId(usable)).catch(() => undefined);
    }
  }

  private async handleHubAccountSwitched(): Promise<void> {
    this.modelCatalogLoadedAt = 0;
    this.lastUserStatusRaw = null;
    this.orchestratorRolesCache = null;
    this.invalidateSlashCommandsCache();
    await this.refreshModelCatalog(true).catch(() => undefined);
    await this.refreshSlashCommands(true).catch(() => undefined);

    const usable = this.getAvailableModelIds();
    if (usable.length > 0 && this.channels) {
      const ch = this.channels.getChannel(this.channelId);
      const currentDefault = ch?.config.defaultModelId?.trim() ?? "";
      if (!this.isModelAvailableInCatalog(currentDefault, usable)) {
        const nextDefault = this.pickFallbackModelId(usable);
        try {
          this.channels.updateChannel(this.channelId, {
            config: { ...(ch?.config ?? {}), defaultModelId: nextDefault },
          });
        } catch {
          // ignore
        }
      }
    }
    this.broadcastShellSnapshot();
  }

  isHubChannelId(channelId: string | null | undefined): boolean {
    if (!channelId) return false;
    if (channelId === this.channelId) {
      const ch = this.channels?.getChannel(channelId);
      // Built-in channel id match is trusted even if DB lookup unavailable in tests.
      return ch ? ch.config.transport === "hub" || channelId === AGY_HUB_CHANNEL_ID : true;
    }
    const ch = this.channels?.getChannel(channelId);
    return ch?.config.transport === "hub" || ch?.id === this.channelId;
  }

  start(): void {
    if (this.disposed) return;
    void this.refreshModelCatalog(false)
      .then(() => this.refreshSlashCommands(false))
      .catch(() => undefined);
    if (this.enableSummarySync) this.startSummarySyncLoop();
  }

  shutdown(): void {
    this.disposed = true;
    this.summaryAbort?.abort();
    this.summaryAbort = null;
    if (this.shellSnapshotTimer) {
      clearTimeout(this.shellSnapshotTimer);
      this.shellSnapshotTimer = null;
    }
    for (const sub of [...this.subscriptions.values()]) {
      this.disposeSubscription(sub);
    }
    this.subscriptions.clear();
    if (this.idleReaperTimer) {
      clearInterval(this.idleReaperTimer);
      this.idleReaperTimer = null;
    }
    this.interactionMeta.clear();
    this.inFlightInteractionIds.clear();
    this.failedAutoApproveIds.clear();
    this.dispatchInFlight.clear();
    this.localQueues.clear();
    this.clientAttachmentByMessageId.clear();
    this.feedPostCache.clear();
    this.lastSyncedHubTitles.clear();
    this.instructionsInjectedCascades.clear();
    this.checkedCodeActionUpgradeThreads.clear();
  }

  disposeSession(threadId: string): void {
    // Detach from any subscription that belonged to this thread only when
    // no other thread references the same cascadeId. Does not touch DB status.
    for (const sub of [...this.subscriptions.values()]) {
      if (!sub.threadIds.has(threadId)) continue;
      sub.threadIds.delete(threadId);
      sub.lastLiveIdByThread.delete(threadId);
      sub.lastStatusByThread.delete(threadId);
      sub.awaitingTurnSinceByThread.delete(threadId);
      sub.pendingLocalUserTurnByThread.delete(threadId);
      sub.knownMessageIdsByThread.delete(threadId);
      sub.persistedStepEndByThread.delete(threadId);
      sub.initializedByThread.delete(threadId);
      sub.persistedFingerprintByThread.delete(threadId);
      sub.liveStreamByThread.delete(threadId);
      sub.lastTodosFingerprintByThread.delete(threadId);
      sub.suppressSettleUntilByThread.delete(threadId);
      sub.lastProjectedIdsByThread.delete(threadId);
      sub.localTelemetryPendingByThread.delete(threadId);
      sub.lastLocalTelemetryStepByThread.delete(threadId);
      const timer = sub.flushTimerByThread.get(threadId);
      if (timer) {
        clearTimeout(timer);
        sub.flushTimerByThread.delete(threadId);
      }
      if (sub.threadIds.size === 0) {
        this.disposeSubscription(sub);
        this.subscriptions.delete(sub.cascadeId);
      }
    }
    this.localQueues.delete(threadId);
    this.dispatchInFlight.delete(threadId);
    this.lastSyncedHubTitles.delete(threadId);
    const threadReqPrefix = `hub-req-${threadId}-`;
    for (const [reqId, meta] of this.interactionMeta) {
      if (meta.threadId === threadId) this.interactionMeta.delete(reqId);
    }
    for (const reqId of [...this.inFlightInteractionIds.keys()]) {
      if (reqId.startsWith(threadReqPrefix)) this.inFlightInteractionIds.delete(reqId);
    }
    for (const reqId of [...this.failedAutoApproveIds]) {
      if (reqId.startsWith(threadReqPrefix)) this.failedAutoApproveIds.delete(reqId);
    }
  }

  private sanitizeLiveStream(
    threadId: string,
    live: LiveStreamState | null,
    knownIds?: ReadonlySet<string>,
  ): LiveStreamState | null {
    if (!live?.activeMessageId) return live;
    const persisted =
      knownIds?.has(live.activeMessageId) === true ||
      this.db.getMessageById(threadId, live.activeMessageId) !== null;
    return persisted ? null : live;
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    for (const sub of this.subscriptions.values()) {
      if (sub.threadIds.has(threadId)) {
        const knownIds = sub.knownMessageIdsByThread.get(threadId);
        const cached = sub.liveStreamByThread.get(threadId);
        if (cached !== undefined) {
          const safe = this.sanitizeLiveStream(threadId, cached, knownIds);
          if (safe !== cached) sub.liveStreamByThread.set(threadId, safe);
          return safe;
        }
        const proj = this.projectTurnsForThread(sub.reducer, threadId, sub.cascadeId, sub);
        const safe = this.sanitizeLiveStream(threadId, proj.liveStream, knownIds);
        sub.liveStreamByThread.set(threadId, safe);
        return safe;
      }
    }
    return null;
  }

  private resolveDefaultModelForChannel(channelId?: string | null): string | null {
    const ch = this.channels?.getChannel(channelId ?? this.channelId);
    const configured = ch?.config.defaultModelId?.trim();
    return configured || this.defaultModelIdHint;
  }

  /**
   * Splits a possibly-suffixed Hub modelId (e.g. legacy channel default "gemini-4-neon-medium")
   * into a clean family modelId ("gemini-4-neon") + fallback thinkingLevel ("medium").
   */
  normalizeInitialModelAndThinking(input: {
    readonly modelId?: string | null;
    readonly thinkingLevel?: ThinkingLevel | null;
    readonly channelId?: string | null;
  }): { readonly modelId: string | null; readonly thinkingLevel: ThinkingLevel } {
    const rawModel = input.modelId?.trim() || this.resolveDefaultModelForChannel(input.channelId);
    const family = rawModel ? (this.translator.familyModelId(rawModel) ?? rawModel) : null;
    const extracted = rawModel ? this.translator.extractThinkingFromModelId(rawModel) : null;
    const supported = this.translator.getAvailableThinkingLevels(family);
    const desired = input.thinkingLevel ?? extracted ?? "medium";
    const resolvedThinking =
      supported.length > 0
        ? (clampHubThinkingLevel(desired, supported) ?? desired)
        : desired;
    return {
      modelId: family,
      thinkingLevel: resolvedThinking,
    };
  }

  getAvailableThinkingLevels(threadId?: string): readonly ThinkingLevel[] {
    const summary = threadId ? this.db.getThreadSummary(threadId) : null;
    const activeModel = summary?.modelId ?? this.resolveDefaultModelForChannel(summary?.channelId);
    return this.translator.getAvailableThinkingLevels(activeModel);
  }

  listHubModels(): Array<{ modelId: string; name: string }> {
    if (this.translator.catalogSize === 0) return [];
    return this.translator.listModels().map((m) => ({ modelId: m.modelId, name: m.name }));
  }

  async getOrchestratorSettingsState(forceRefresh = false): Promise<HubOrchestratorSettingsState> {
    const settings = loadHubOrchestratorSettings(this.db);
    const healthy = await this.client.checkHealth().catch(() => false);
    if (!healthy) {
      return buildOrchestratorSettingsState({
        hubConnected: false,
        entries: this.translator.getEntries(),
        roles: this.orchestratorRolesCache?.roles ?? parseOrchestratorRoles(null, null),
        settings,
      });
    }

    await this.refreshModelCatalog(forceRefresh).catch(() => undefined);
    const now = Date.now();
    let roles = this.orchestratorRolesCache?.roles ?? null;
    if (forceRefresh || !roles || now - (this.orchestratorRolesCache?.at ?? 0) > 300_000) {
      const [usRes, mendelRes] = await Promise.all([
        this.lastUserStatusRaw && !forceRefresh
          ? Promise.resolve(this.lastUserStatusRaw)
          : this.client.getUserStatus().catch(() => null),
        this.client.getMendelFlags().catch(() => null),
      ]);
      if (usRes) this.lastUserStatusRaw = usRes;
      roles = parseOrchestratorRoles(usRes, mendelRes);
      this.orchestratorRolesCache = { roles, at: now };
    }

    return buildOrchestratorSettingsState({
      hubConnected: true,
      entries: this.translator.getEntries(),
      roles,
      settings,
    });
  }

  async updateOrchestratorSettings(patch: {
    readonly mode?: string | null;
    readonly plannerModelId?: string | null;
    readonly executorModelId?: string | null;
  }): Promise<HubOrchestratorSettingsState> {
    saveHubOrchestratorSettings(this.db, patch);
    return this.getOrchestratorSettingsState(false);
  }

  async getControlPlaneSettingsState(): Promise<HubControlPlaneSettingsState> {
    const settings = loadHubControlPlaneSettings(this.db);
    const alive = await this.client.checkHealth().catch(() => false);
    if (!alive) {
      return {
        hubConnected: false,
        settings,
        availableCreditsCount: 0,
        availablePromptCredits: null,
        availableFlowCredits: null,
        planName: null,
        userTierName: null,
        sandboxAvailable: null,
        supportedLanguages: HUB_SUPPORTED_RESPONSE_LANGUAGES,
      };
    }
    const [userStatus, serverCfg] = await Promise.all([
      this.client.getUserStatus().catch(() => null),
      this.client.getServerConfiguration().catch(() => null),
    ]);
    const info = extractControlPlaneAccountInfo(userStatus, serverCfg);
    return {
      hubConnected: true,
      settings,
      ...info,
      supportedLanguages: HUB_SUPPORTED_RESPONSE_LANGUAGES,
    };
  }

  async updateControlPlaneSettings(patch: {
    readonly useAiCredits?: boolean;
    readonly responseLanguage?: string | null;
    readonly queuedMessageDeliveryStrategy?: string | null;
  }): Promise<HubControlPlaneSettingsState> {
    saveHubControlPlaneSettings(this.db, patch);
    return this.getControlPlaneSettingsState();
  }

  getModes(): readonly { id: string; name?: string; description?: string }[] {
    return [
      { id: "default", name: "监督询问", description: "遇到权限请求时弹窗确认，提问交由你回答" },
      { id: "accept-edits", name: "自动接受编辑", description: "权限请求交给 Hub 默认策略处理，提问仍询问你" },
      { id: "auto", name: "全放行 (Auto)", description: "自动批准权限请求（提问仍由你回答）" },
    ];
  }

  // ---- Messaging ----

  async sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }> {
    const { threadId } = input;
    let summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (summary.isCompacting) throw new Error("当前正在整理上下文，请稍后再发送");

    const attachments: AttachmentRef[] = [];
    for (const attId of input.attachmentIds ?? []) {
      const att = this.db.getAttachment(attId);
      if (att && fs.existsSync(att.path)) attachments.push(att);
    }
    const trimmedText = input.text.trim();
    if (!trimmedText && attachments.length === 0) throw new Error("消息内容不能为空");

    const slashKey = trimmedText.toLowerCase();
    if (attachments.length === 0 && (slashKey === "/default" || slashKey === "/accept-edits" || slashKey === "/yolo")) {
      if (slashKey === "/default") await this.updateMode(threadId, "default");
      else if (slashKey === "/accept-edits") await this.updateMode(threadId, "accept-edits");
      else await this.updateMode(threadId, "yolo");
      const msg: ThreadMessage = {
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text: `已切换权限档位为「${slashKey}」`,
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(msg);
      this.bus.broadcastThread(threadId, { type: "message.committed", payload: { threadId, message: msg } });
      return { disposition: "mode_changed", message: msg };
    }

    if (attachments.length === 0 && /^\/(acc|account|accounts)(\s|$)/i.test(trimmedText)) {
      const replyText = await this.handleAccountSlashCommand(trimmedText, threadId);
      const msg: ThreadMessage = {
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text: replyText,
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(msg);
      this.bus.broadcastThread(threadId, { type: "message.committed", payload: { threadId, message: msg } });
      return { disposition: "mode_changed", message: msg };
    }

    // Ensure cascade binding exists in DB before first message so hub summaries map back here.
    let cascadeId = summary.agySessionId;
    if (!cascadeId) {
      cascadeId = crypto.randomUUID();
      this.db.updateThread(threadId, { agySessionId: cascadeId });
    }

    const userMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId,
      role: "user",
      text: trimmedText || "[附件]",
      thinking: null,
      toolCalls: [],
      attachments,
      usage: null,
      createdAt: new Date().toISOString(),
    };

    // Attach attachments on hub UserInput if supported: pass attachments separately in `attachments` field
    // of our in-memory map so projection attaches them to the matching user step via clientMessageId.
    this.clientAttachmentByMessageId.set(userMsg.id, attachments);
    this.capMap(this.clientAttachmentByMessageId, 512);

    const sub = this.getOrCreateSubscription(cascadeId, threadId);
    sub.threadIds.add(threadId);
    sub.lastActivityAt = Date.now();

    // 并发保护：若同线程已有上一条 sendMessage 正在建流/派发中，直接按忙态入队避免双发碰撞
    const wasDispatching = this.dispatchInFlight.has(threadId);
    const isBusy = wasDispatching || this.isCascadeBusy(sub);
    if (!isBusy) {
      this.dispatchInFlight.add(threadId);
    }

    try {
      await this.ensureCascadeStarted(cascadeId, summary, trimmedText);
      this.ensureSubscribed(sub);
      await this.refreshModelCatalog(false);
      summary = this.db.getThreadSummary(threadId) ?? summary;

      const busyNow = isBusy || this.isCascadeBusy(sub);
      this.db.appendMessage(userMsg);
      if (!sub.knownMessageIdsByThread.has(threadId)) {
        sub.knownMessageIdsByThread.set(threadId, new Set(this.db.listMessages(threadId).map((m) => m.id)));
      }
      const knownIds = sub.knownMessageIdsByThread.get(threadId)!;
      knownIds.add(userMsg.id);
      // Never leave a stale/colliding liveStream behind a newly committed user message.
      const curLive = sub.liveStreamByThread.get(threadId) ?? null;
      if (curLive && (!busyNow || this.sanitizeLiveStream(threadId, curLive, knownIds) === null)) {
        sub.liveStreamByThread.set(threadId, null);
        this.flushStreamNow(sub, threadId);
      }
      this.bus.broadcastThread(threadId, {
        type: "message.committed",
        payload: { threadId, message: userMsg },
      });

      if (busyNow && input.mode === "follow_up") {
        const q = this.localQueues.get(threadId) ?? [];
        q.push({ messageId: userMsg.id, text: input.text, attachments });
        this.localQueues.set(threadId, q);
        return { disposition: "queued", message: userMsg };
      }

      if (busyNow && input.mode === "auto") {
        const cpSettings = loadHubControlPlaneSettings(this.db);
        if (cpSettings.queuedMessageDeliveryStrategy !== "steer") {
          // Queue follow-up locally so turns never collide in hub; flushed when idle.
          const q = this.localQueues.get(threadId) ?? [];
          q.push({ messageId: userMsg.id, text: input.text, attachments });
          this.localQueues.set(threadId, q);
          return { disposition: "queued", message: userMsg };
        }
        // Strategy === "steer": fall through and dispatch directly to Hub as steering turn.
      }

      // For mode === "steer" while busy (or idle "started"), dispatch directly to hub.
      await this.dispatchToHub(sub, threadId, trimmedText, attachments, userMsg.id);
      return { disposition: busyNow ? "steered" : "started", message: userMsg };
    } finally {
      if (!isBusy) {
        this.dispatchInFlight.delete(threadId);
      }
    }
  }

  private readonly clientAttachmentByMessageId = new Map<string, readonly AttachmentRef[]>();

  private async dispatchToHub(
    sub: SubscriptionState,
    threadId: string,
    text: string,
    attachments: readonly AttachmentRef[],
    clientMessageId: string,
  ): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    const cascadeId = sub.cascadeId;
    await this.ensureCascadeStarted(cascadeId, summary, text);
    await this.refreshModelCatalog(false);

    const orchSettings = loadHubOrchestratorSettings(this.db);
    const orchState = await this.getOrchestratorSettingsState(false).catch(() => null);
    const dispatch = resolveOrchestratorDispatch({
      requestedModelId: summary.modelId ?? this.resolveDefaultModelForChannel(summary.channelId),
      thinkingLevel: summary.thinkingLevel,
      translator: this.translator,
      settings: orchSettings,
      defaultPlannerModelId: orchState?.defaultPlannerModelId ?? null,
      defaultExecutorModelId: orchState?.defaultExecutorModelId ?? null,
    });
    const planModel = dispatch.planModel;

    const promptItems: Array<Record<string, unknown>> = [];
    let promptText = text || "请查看附件";
    const contextSeed = this.db.getContextSeed(threadId);
    if (contextSeed) {
      promptText = `${APSIS_PROMPT_CONTEXT_START}\n${contextSeed}\n${APSIS_PROMPT_CONTEXT_END}\n\n${promptText}`;
      this.db.clearContextSeed(threadId);
    }
    const nonImageNotes: string[] = [];
    const media: Array<Record<string, unknown>> = [];

    for (const att of attachments) {
      if (att.mimeType.startsWith("image/") && fs.existsSync(att.path)) {
        try {
          const stat = fs.statSync(att.path);
          if (stat.size <= MAX_INLINE_IMAGE_BYTES) {
            const b64 = fs.readFileSync(att.path).toString("base64");
            media.push({ mimeType: att.mimeType, inlineData: b64 });
            continue;
          }
        } catch {
          // Fall through to path reference.
        }
      }
      nonImageNotes.push(`[附件文件: ${att.name} -> ${att.path}]`);
    }
    if (nonImageNotes.length > 0) {
      promptText = `${promptText}\n\n${nonImageNotes.join("\n")}`;
    }

    // If user invoked a Hub native slash command (e.g. `/swarm ...`, `/goal ...`, `/workers-development ...`),
    // pack it as a Hub TextOrScopeItem `slashCommand` scope item matching Hub Web's native encoding.
    const leadingSlash = !contextSeed ? /^\/([a-zA-Z0-9._-]+)(?:\s+([\s\S]*))?$/.exec(promptText.trim()) : null;
    const matchedCmdName = leadingSlash?.[1]?.toLowerCase() ?? null;
    if (matchedCmdName && !this.slashCommandInfoByName.has(matchedCmdName) && this.slashCommandInfoByName.size === 0) {
      // Cold-start guard: wait briefly for Hub slash command catalog before falling back to raw text.
      await Promise.race([
        this.refreshSlashCommands(false).catch(() => undefined),
        sleep(1500),
      ]);
    }
    const matchedCmdInfo = matchedCmdName ? this.slashCommandInfoByName.get(matchedCmdName) : null;
    let injectedApsisContext = false;
    if (matchedCmdInfo) {
      promptItems.push({
        item: {
          slashCommand: {
            info: matchedCmdInfo,
            argumentValues: {},
          },
        },
      });
      const remainder = (leadingSlash?.[2] ?? "").trim();
      if (remainder) {
        promptItems.push({ text: ` ${remainder}` });
      }
    } else {
      const workspaceCwd = summary.worktreePath || summary.cwd || null;
      // Never prepend `<apsis-context>` ahead of a leading `/command` (e.g. `/swarm`), which would
      // prevent Hub/model slash-command detection when the catalog hasn't exposed the command yet.
      if (!leadingSlash && !this.instructionsInjectedCascades.has(cascadeId) && !sub.reducer.hasApsisContextInjected()) {
        promptText = `${buildApsisHubContextBlock(threadId, workspaceCwd)}\n\n${promptText}`;
        injectedApsisContext = true;
      }
      // Parse inline `[mcp-resource:<serverName>|<name>|<uri>]` tokens into native Hub
      // `TextOrScopeItem.item.mcpResource` context scope items alongside surrounding text.
      const mcpTokenRe = /\[mcp-resource:([^|\]]+)\|([^|\]]+)\|([^\]]+)\]/g;
      let cursor = 0;
      let m: RegExpExecArray | null;
      while ((m = mcpTokenRe.exec(promptText)) !== null) {
        const before = promptText.slice(cursor, m.index);
        if (before) promptItems.push({ text: before });
        promptItems.push({
          item: {
            mcpResource: {
              serverName: m[1]!.trim(),
              name: m[2]!.trim(),
              uri: m[3]!.trim(),
            },
          },
        });
        cursor = m.index + m[0].length;
      }
      const tail = promptText.slice(cursor);
      if (tail || promptItems.length === 0) {
        promptItems.push({ text: tail || promptText });
      }
    }

    sub.reducer.lastError = null;
    const nowMs = Date.now();
    const baselineTotalSteps = sub.reducer.totalSteps;
    sub.awaitingTurnSinceByThread.set(threadId, { atMs: nowMs, baselineTotalSteps });
    sub.pendingLocalUserTurnByThread.set(threadId, {
      messageId: clientMessageId,
      baselineTotalSteps,
      atMs: nowMs,
    });
    sub.lastStatusByThread.set(threadId, "running");
    this.db.updateThread(threadId, { status: "running", lastError: null });
    this.broadcastShellSnapshot();

    try {
      const cpSettings = loadHubControlPlaneSettings(this.db);
      const plannerConfig = applyControlPlaneToPlannerConfig(
        {
          planModel,
          ...(dispatch.executionModel
            ? { planExecuteConfig: { executionModel: dispatch.executionModel } }
            : {}),
        },
        cpSettings,
      );
      const res = await this.client.sendUserCascadeMessage({
        cascadeId,
        items: promptItems,
        ...(media.length > 0 ? { media } : {}),
        cascadeConfig: {
          plannerConfig,
        },
        ...(dispatch.customAgentSpec ? { customAgentSpec: dispatch.customAgentSpec } : {}),
        clientMessageId,
      });
      if (injectedApsisContext) {
        this.instructionsInjectedCascades.add(cascadeId);
        this.capSet(this.instructionsInjectedCascades, 512);
      }
      void res;
    } catch (err) {
      sub.awaitingTurnSinceByThread.delete(threadId);
      sub.pendingLocalUserTurnByThread.delete(threadId);
      const msg = err instanceof Error ? err.message : String(err);
      this.db.updateThread(threadId, { status: "error", lastError: msg });
      this.broadcastShellSnapshot();
      this.emitSettled(threadId, "failed", msg);
      throw err;
    }

    // Ensure subscription wakes/reconnects immediately after send in case it was idle, hibernated, or backing off.
    if (sub.disposed) {
      sub.disposed = false;
    }
    sub.backoffMs = STREAM_BACKOFF_MIN_MS;
    sub.lastActivityAt = Date.now();
    this.ensureSubscribed(sub);
  }

  async abortThread(threadId: string): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) return;
    this.localQueues.delete(threadId);
    for (const s of this.subscriptions.values()) {
      s.awaitingTurnSinceByThread.delete(threadId);
      s.pendingLocalUserTurnByThread.delete(threadId);
    }
    if (summary.agySessionId) {
      const sub = this.subscriptions.get(summary.agySessionId);
      let stoppedTree = false;
      try {
        // Prefer ForceStopCascadeTree so any spawned async subagents are stopped cleanly with the root.
        await this.client.forceStopCascadeTree(summary.agySessionId);
        stoppedTree = true;
      } catch {
        // Fallback to single-cascade cancel below.
      }
      if (!stoppedTree) {
        try {
          await this.client.cancelCascadeInvocation({
            cascadeId: summary.agySessionId,
            ...(sub?.reducer.trajectoryId ? { trajectoryId: sub.reducer.trajectoryId } : {}),
          });
        } catch (err) {
          // Also try cancel with just cascadeId if trajectoryId not known yet.
          if (err instanceof HubRpcError) {
            try {
              await this.client.unary("CancelCascadeSteps", { cascadeId: summary.agySessionId });
            } catch {
              // Best-effort cancel.
            }
          }
        }
      }
    }
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, { status: "interrupted", lastError: null });
    this.bus.broadcastThread(threadId, { type: "ui.request", payload: { threadId, request: null } });
    this.bus.broadcastThread(threadId, { type: "stream.delta", payload: { threadId, liveStream: null } });
    this.broadcastShellSnapshot();
  }

  async compactThread(threadId: string): Promise<{ mode: "summary"; message: string }> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (summary.status === "running") throw new Error("会话正在运行，请先中断再整理上下文");
    if (summary.isCompacting) throw new Error("正在整理上下文");

    this.db.updateThread(threadId, { isCompacting: true });
    this.broadcastShellSnapshot();

    try {
      const messages = this.db.listMessages(threadId);
      const tail = messages.slice(-16);
      const lines = tail
        .filter((m) => m.role !== "system" && m.text.trim())
        .map((m) => `${m.role === "user" ? "用户" : "助手"}: ${m.text.slice(0, 600)}`);
      const seed = lines.length > 0 ? `以下是此前对话摘要（由 Antigravity Hub 会话整理）：\n\n${lines.join("\n\n")}` : null;

      if (summary.agySessionId) {
        this.db.ignoreHubCascade(summary.agySessionId, "compacted", threadId);
        const sub = this.subscriptions.get(summary.agySessionId);
        if (sub) {
          sub.threadIds.delete(threadId);
          if (sub.threadIds.size === 0) {
            this.disposeSubscription(sub);
            this.subscriptions.delete(sub.cascadeId);
          }
        }
      }

      this.db.updateThread(threadId, {
        agySessionId: null,
        status: "idle",
        ...(seed ? { contextSeed: seed } : {}),
        lastError: null,
      });
      const sysMsg: ThreadMessage = {
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text: "已开启新的 Antigravity Hub 上下文分支，并注入最近对话摘要。原 Hub 历史会话仍保留在 Hub 中。",
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(sysMsg);
      this.clearThreadTodos(threadId);
      this.bus.broadcastThread(threadId, { type: "message.committed", payload: { threadId, message: sysMsg } });
      this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
      return { mode: "summary", message: sysMsg.text };
    } finally {
      this.db.updateThread(threadId, { isCompacting: false });
      this.broadcastShellSnapshot();
    }
  }

  async clearThreadContext(threadId: string): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) return;
    if (summary.agySessionId) {
      this.db.ignoreHubCascade(summary.agySessionId, "cleared", threadId);
      const sub = this.subscriptions.get(summary.agySessionId);
      if (sub) {
        sub.threadIds.delete(threadId);
        sub.liveStreamByThread.delete(threadId);
        if (sub.threadIds.size === 0) {
          this.disposeSubscription(sub);
          this.subscriptions.delete(sub.cascadeId);
        }
      }
    }
    this.localQueues.delete(threadId);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.clearContextSeed(threadId);
    this.db.clearContextStats(threadId);
    this.clearThreadTodos(threadId);
    this.db.updateThread(threadId, {
      agySessionId: null,
      status: "idle",
      isCompacting: false,
      lastError: null,
    });
    const emptyStats = this.db.getContextStats(threadId);
    this.bus.broadcastThread(threadId, { type: "ui.request", payload: { threadId, request: null } });
    this.bus.broadcastThread(threadId, { type: "context.updated", payload: { threadId, contextStats: emptyStats } });
    this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
    this.broadcastShellSnapshot();
  }

  // ---- Model / Mode / Permission ----

  async updateModel(threadId: string, modelId: string): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    await this.refreshModelCatalog(false).catch(() => undefined);
    const family = this.translator.familyModelId(modelId) ?? modelId.trim();
    const explicitThinking = this.translator.extractThinkingFromModelId(modelId);
    const supported = this.translator.getAvailableThinkingLevels(family);
    const nextThinking =
      explicitThinking && supported.includes(explicitThinking)
        ? explicitThinking
        : supported.length > 0
          ? (clampHubThinkingLevel(summary.thinkingLevel, supported) ?? summary.thinkingLevel)
          : summary.thinkingLevel;
    this.db.updateThread(threadId, {
      modelId: family,
      provider: "agy",
      ...(nextThinking !== summary.thinkingLevel ? { thinkingLevel: nextThinking } : {}),
    });
    this.broadcastShellSnapshot();
  }

  async updateThinking(threadId: string, level: ThinkingLevel): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    await this.refreshModelCatalog(false).catch(() => undefined);
    const currentModel = summary.modelId ?? this.resolveDefaultModelForChannel(summary.channelId);
    const family = this.translator.familyModelId(currentModel);
    const supported = this.translator.getAvailableThinkingLevels(family);
    if (supported.length === 0) {
      throw new Error("当前模型没有推理档位可选（例如 Orchestrator 编排模型）");
    }
    if (!supported.includes(level)) {
      throw new Error(`当前模型不支持「${level}」思考档位（可选：${supported.join(" / ")}）`);
    }
    const normalizedModel =
      summary.modelId && family && family !== summary.modelId ? family : undefined;
    this.db.updateThread(threadId, {
      thinkingLevel: level,
      ...(normalizedModel ? { modelId: normalizedModel } : {}),
    });
    this.broadcastShellSnapshot();
  }

  async updatePermission(threadId: string, permission: "follow" | "auto" | "ask"): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    let nextMode = summary.agyMode;
    if (permission === "auto") {
      nextMode = nextMode === "yolo" ? "yolo" : "accept-edits";
    } else if (nextMode === "yolo") {
      nextMode = permission === "ask" ? "default" : "accept-edits";
    }
    this.db.updateThread(threadId, { agyPermission: permission, agyMode: nextMode });
    this.broadcastShellSnapshot();
    if (permission === "auto") {
      void this.autoApprovePendingPermissions(threadId).catch(() => undefined);
    }
  }

  async updateMode(threadId: string, modeId: string): Promise<void> {
    const normalized = modeId.trim();
    if (normalized === "plan") throw new Error("Antigravity 已移除 plan 模式");
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (normalized === "yolo" || normalized === "auto") {
      this.db.updateThread(threadId, { agyMode: "yolo", agyPermission: "auto" });
    } else if (normalized === "default") {
      this.db.updateThread(threadId, { agyMode: "default", agyPermission: "ask" });
    } else if (normalized === "accept-edits" || normalized === "auto_edit") {
      this.db.updateThread(threadId, {
        agyMode: "accept-edits",
        agyPermission: "follow",
      });
    } else {
      throw new Error(`未知模式: ${modeId}`);
    }
    this.broadcastShellSnapshot();
    const after = this.db.getThreadSummary(threadId);
    if (after?.agyPermission === "auto") {
      await this.autoApprovePendingPermissions(threadId);
    }
  }

  // ---- Interactive user input / permissions ----

  respondUiRequest(
    threadId: string,
    requestId: string,
    input: { readonly value?: string; readonly confirmed?: boolean; readonly cancelled?: boolean },
  ): boolean {
    const summary = this.db.getThreadSummary(threadId);
    const cascadeId = summary?.agySessionId;
    if (!cascadeId) return false;

    let meta = this.interactionMeta.get(requestId);
    if (!meta || meta.threadId !== threadId) {
      meta = this.rebuildInteractionMeta(threadId, cascadeId, requestId) ?? undefined;
      if (!meta) return false;
    }

    // Handle askQuestion: supports both atomic multi-question/multi-select `form` JSON payloads
    // (`{"q0": "1", "q1": ["2", "自定义"]}`) and single-question/legacy step-by-step string replies.
    if (meta.kind === "askQuestion" && !input.cancelled) {
      const resolveQuestionResponse = (
        q: Record<string, unknown>,
        rawAnswer: unknown,
        confirmedFallback = false,
      ): Record<string, unknown> => {
        const qOptions = Array.isArray(q.options) ? (q.options as unknown[]) : [];
        const labelToId: Record<string, string> = {};
        const validIds = new Set<string>();
        for (const opt of qOptions) {
          const oo = asObj(opt);
          if (!oo) continue;
          const id = asStr(oo.id) ?? "";
          const text = asStr(oo.text) ?? id;
          if (id) {
            validIds.add(id);
            labelToId[text] = id;
          }
        }

        const selectedIds: string[] = [];
        const writeIns: string[] = [];
        const pushUniqueId = (id: string) => {
          if (!selectedIds.includes(id)) selectedIds.push(id);
        };

        const matchToken = (rawToken: string): boolean => {
          const t = rawToken.trim();
          if (!t) return false;
          if (validIds.has(t)) {
            pushUniqueId(t);
            return true;
          }
          const byLabel = labelToId[t];
          if (byLabel) {
            pushUniqueId(byLabel);
            return true;
          }
          return false;
        };

        if (Array.isArray(rawAnswer)) {
          for (const item of rawAnswer) {
            const str = typeof item === "string" ? item : String(item ?? "");
            if (!str.trim()) continue;
            if (!matchToken(str)) {
              writeIns.push(str.trim());
            }
          }
        } else if (typeof rawAnswer === "string") {
          const wanted = rawAnswer.trim();
          if (wanted) {
            if (!matchToken(wanted)) {
              // Try comma-separated labels/ids for multi-select or free-text write-in.
              const parts = wanted.split(",").map((s) => s.trim()).filter(Boolean);
              const matchedAll =
                parts.length > 1 &&
                parts.every((p) => validIds.has(p) || Boolean(labelToId[p]));
              if (matchedAll) {
                for (const p of parts) matchToken(p);
              } else {
                writeIns.push(rawAnswer);
              }
            }
          }
        } else if (confirmedFallback) {
          const firstId = Object.values(labelToId)[0];
          if (firstId) pushUniqueId(firstId);
        }

        const entry: Record<string, unknown> = {
          selectedOptionIds: selectedIds,
          skipped: selectedIds.length === 0 && writeIns.length === 0,
        };
        if (writeIns.length > 0) {
          entry.writeInResponse = writeIns.join(", ");
        }
        return entry;
      };

      // Check for atomic `method: "form"` JSON object payload containing all questions (`q0`, `q1`, ...).
      const trimmedVal = input.value?.trim() ?? "";
      let parsedFormObj: Record<string, unknown> | null = null;
      if (trimmedVal.startsWith("{") && trimmedVal.endsWith("}")) {
        try {
          const parsed = JSON.parse(trimmedVal);
          if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
            const obj = parsed as Record<string, unknown>;
            const hasQuestionKey = meta.questions.some((_, idx) => `q${idx}` in obj);
            if (hasQuestionKey) parsedFormObj = obj;
          }
        } catch {
          // Not JSON; fall back to plain string answer.
        }
      }

      if (parsedFormObj) {
        const responses = meta.questions.map((q, idx) =>
          resolveQuestionResponse(q, parsedFormObj![`q${idx}`], false),
        );
        void this.sendInteractionResponse(
          cascadeId,
          meta.trajectoryId,
          meta.stepIndex,
          { askQuestion: { responses, cancelled: false } },
          threadId,
          requestId,
        );
        return true;
      }

      // Single-question or legacy step-by-step response path.
      const currentQ = meta.questions[meta.questionIndex];
      if (!currentQ) return false;
      const responseEntry = resolveQuestionResponse(currentQ, input.value, input.confirmed === true);
      const newCollected = [...meta.collectedResponses, responseEntry];

      this.db.deletePendingRequest(requestId);
      this.interactionMeta.delete(requestId);

      if (meta.questionIndex + 1 < meta.questions.length) {
        const nextMeta: PendingInteractionMeta = {
          ...meta,
          questionIndex: meta.questionIndex + 1,
          collectedResponses: newCollected,
        };
        this.interactionMeta.set(requestId, nextMeta);
        const nextReq = this.buildPendingRequestFromMeta(nextMeta);
        this.db.savePendingRequest(nextReq);
        this.db.updateThread(threadId, { status: "waiting" });
        this.bus.broadcastThread(threadId, { type: "ui.request", payload: { threadId, request: nextReq } });
        this.broadcastShellSnapshot();
        return true;
      }

      // Last question: send full interaction to hub.
      void this.sendInteractionResponse(cascadeId, meta.trajectoryId, meta.stepIndex, {
        askQuestion: { responses: newCollected, cancelled: false },
      }, threadId, requestId);
      return true;
    }

    // Cancelled askQuestion or permission interaction.
    let interactionBody: Record<string, unknown>;
    if (meta.kind === "askQuestion") {
      interactionBody = { askQuestion: { responses: [], cancelled: true } };
    } else {
      const wanted = (input.value ?? "").trim().toLowerCase();
      const deny =
        input.cancelled ||
        input.confirmed === false ||
        wanted === "拒绝" ||
        wanted === "deny" ||
        wanted === "reject" ||
        wanted === "cancel";
      const scope =
        wanted.includes("会话") || wanted.includes("conversation")
          ? "PERMISSION_SCOPE_CONVERSATION"
          : "PERMISSION_SCOPE_ONCE";
      interactionBody = {
        permission: {
          allow: !deny,
          scope: deny ? "PERMISSION_SCOPE_ONCE" : scope,
        },
      };
    }

    void this.sendInteractionResponse(cascadeId, meta.trajectoryId, meta.stepIndex, interactionBody, threadId, requestId);
    return true;
  }

  private isInteractionInFlight(requestId: string, nowMs: number = Date.now()): boolean {
    const submittedAt = this.inFlightInteractionIds.get(requestId);
    if (submittedAt === undefined) return false;
    if (nowMs - submittedAt >= 15_000) {
      this.inFlightInteractionIds.delete(requestId);
      return false;
    }
    return true;
  }

  private async sendInteractionResponse(
    cascadeId: string,
    trajectoryId: string | null,
    stepIndex: number,
    innerInteraction: Record<string, unknown>,
    threadId: string,
    requestId: string,
    opts: { readonly isAutoApprove?: boolean } = {},
  ): Promise<void> {
    if (opts.isAutoApprove && this.isInteractionInFlight(requestId)) {
      return;
    }
    this.inFlightInteractionIds.set(requestId, Date.now());
    this.db.deletePendingRequest(requestId);
    this.interactionMeta.delete(requestId);
    const remaining = this.db.getLatestPendingRequest(threadId);
    this.bus.broadcastThread(threadId, {
      type: "ui.request",
      payload: { threadId, request: remaining ?? null },
    });
    this.db.updateThread(threadId, { status: remaining ? "waiting" : "running" });
    this.broadcastShellSnapshot();

    const trajId =
      trajectoryId ??
      this.subscriptions.get(cascadeId)?.reducer.trajectoryId ??
      null;

    try {
      await this.client.handleCascadeUserInteraction({
        cascadeId,
        interaction: {
          ...(trajId ? { trajectoryId: trajId } : {}),
          stepIndex,
          ...innerInteraction,
        },
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      const isAlreadySettled = /input not registered for step|interaction channel is full/i.test(msg);
      if (opts.isAutoApprove) {
        this.failedAutoApproveIds.add(requestId);
      }
      if (!isAlreadySettled) {
        this.inFlightInteractionIds.delete(requestId);
        console.warn(`[AgyHubSessionManager] HandleCascadeUserInteraction failed: ${msg}`);
        // Re-surface real submission errors to thread status; ignore benign race when Hub already settled the step.
        this.db.updateThread(threadId, { status: "error", lastError: msg });
        this.broadcastShellSnapshot();
      }
    }
  }

  private rebuildInteractionMeta(
    threadId: string,
    cascadeId: string,
    requestId: string,
  ): PendingInteractionMeta | null {
    const sub = this.subscriptions.get(cascadeId);
    if (!sub) return null;
    const match = /^hub-req-.+-(\d+)$/.exec(requestId);
    const stepIdx = match ? Number(match[1]) : null;
    for (const p of sub.reducer.getPendingInteractions()) {
      if (stepIdx !== null && p.index !== stepIdx) continue;
      const built = this.buildMetaForInteraction(threadId, cascadeId, p.index, sub.reducer.trajectoryId, p.interaction, requestId);
      if (built) {
        this.interactionMeta.set(requestId, built);
        return built;
      }
    }
    return null;
  }

  private buildMetaForInteraction(
    threadId: string,
    cascadeId: string,
    stepIndex: number,
    trajectoryId: string | null,
    raw: Record<string, unknown>,
    requestId: string,
  ): PendingInteractionMeta | null {
    const aq = asObj(raw.askQuestion);
    if (aq) {
      const qs = Array.isArray(aq.questions)
        ? (aq.questions as unknown[]).map((q) => asObj(q) ?? {}).filter((q) => q && asStr(q.question))
        : [];
      if (qs.length === 0) return null;
      const firstQ = qs[0]!;
      const opts = Array.isArray(firstQ.options) ? firstQ.options : [];
      const map: Record<string, string> = {};
      for (const o of opts) {
        const oo = asObj(o);
        if (!oo) continue;
        const id = asStr(oo.id) ?? "";
        const text = asStr(oo.text) ?? id;
        if (id && text) map[text] = id;
      }
      return {
        requestId,
        cascadeId,
        threadId,
        stepIndex,
        trajectoryId,
        kind: "askQuestion",
        questions: qs,
        questionIndex: 0,
        collectedResponses: [],
        optionIdByLabel: map,
        multiSelect: Boolean(firstQ.isMultiSelect),
      };
    }
    if (asObj(raw.permission)) {
      return {
        requestId,
        cascadeId,
        threadId,
        stepIndex,
        trajectoryId,
        kind: "permission",
        questions: [],
        questionIndex: 0,
        collectedResponses: [],
        optionIdByLabel: {},
        multiSelect: false,
      };
    }
    return null;
  }

  private buildPendingRequestFromMeta(meta: PendingInteractionMeta): PendingUiRequest {
    if (meta.kind === "permission") {
      // Reconstruct permission summary from subscription step if available.
      const sub = this.subscriptions.get(meta.cascadeId);
      const p = sub?.reducer.getPendingInteractions().find((x) => x.index === meta.stepIndex);
      const permObj = p ? (asObj(p.interaction.permission) ?? {}) : {};
      const cmd =
        asStr(permObj.commandLine) ??
        asStr(permObj.proposedCommandLine) ??
        asStr(permObj.absolutePathUri) ??
        asStr(permObj.description) ??
        asStr(permObj.reason) ??
        JSON.stringify(permObj).slice(0, 400);
      return {
        id: meta.requestId,
        threadId: meta.threadId,
        method: "select",
        title: "Antigravity 权限确认",
        message: cmd,
        options: ["允许一次", "允许本会话", "拒绝"],
        placeholder: null,
        prefill: null,
        createdAt: new Date().toISOString(),
      };
    }

    // Multi-question or multi-select ask_question: emit native `method: "form"` with all fields
    // so Android renders client-side step navigation ("上一题/下一题"), checkboxes, and custom "其他" write-in
    // without extra round-trips or stale requestId collisions.
    const firstQ = meta.questions[0] ?? {};
    const useFormWizard =
      meta.questionIndex === 0 &&
      (meta.questions.length > 1 || Boolean(firstQ.isMultiSelect));

    if (useFormWizard) {
      const fields: PendingUiFormField[] = meta.questions.map((rawQ, idx) => {
        const qText = asStr(rawQ.question) ?? `问题 ${idx + 1}`;
        const rawOpts = Array.isArray(rawQ.options) ? rawQ.options : [];
        const options: PendingUiFormOption[] = [];
        for (const o of rawOpts) {
          const oo = asObj(o);
          if (!oo) continue;
          const label = asStr(oo.text) ?? asStr(oo.label) ?? asStr(oo.id);
          if (!label) continue;
          const value = asStr(oo.id) ?? label;
          options.push({ value, label });
        }
        const isMulti = Boolean(rawQ.isMultiSelect);
        return {
          id: `q${idx}`,
          label: qText,
          description: asStr(rawQ.description),
          kind: options.length === 0 ? "text" : isMulti ? "multi" : "single",
          required: true,
          options,
          allowOther: true,
        };
      });
      const firstLabel = fields[0]?.label ?? "请回答";
      return {
        id: meta.requestId,
        threadId: meta.threadId,
        method: "form",
        title: "Antigravity 提问",
        message: fields.length === 1 ? firstLabel : null,
        options: [],
        fields,
        placeholder: null,
        prefill: null,
        createdAt: new Date().toISOString(),
      };
    }

    const q = meta.questions[meta.questionIndex] ?? {};
    const qText = asStr(q.question) ?? "请回答";
    const opts = Array.isArray(q.options) ? q.options : [];
    const labels = opts
      .map((o) => asStr(asObj(o)?.text))
      .filter((s): s is string => Boolean(s));
    const progressSuffix = meta.questions.length > 1 ? ` (${meta.questionIndex + 1}/${meta.questions.length})` : "";

    if (labels.length === 0) {
      return {
        id: meta.requestId,
        threadId: meta.threadId,
        method: "input",
        title: `Antigravity 提问${progressSuffix}`,
        message: qText,
        options: [],
        placeholder: "输入你的回答...",
        prefill: null,
        createdAt: new Date().toISOString(),
      };
    }

    return {
      id: meta.requestId,
      threadId: meta.threadId,
      method: "select",
      title: `Antigravity 提问${progressSuffix}`,
      message: qText,
      options: labels,
      placeholder: null,
      prefill: null,
      createdAt: new Date().toISOString(),
    };
  }

  private async autoApprovePendingPermissions(threadId: string): Promise<void> {
    const pending = this.db.listPendingRequests(threadId);
    for (const req of pending) {
      if (req.title !== "Antigravity 权限确认") continue;
      if (this.isInteractionInFlight(req.id) || this.failedAutoApproveIds.has(req.id)) continue;
      const meta = this.interactionMeta.get(req.id) ?? this.rebuildInteractionMeta(threadId, this.db.getThreadSummary(threadId)?.agySessionId ?? "", req.id);
      if (!meta) continue;
      await this.sendInteractionResponse(meta.cascadeId, meta.trajectoryId, meta.stepIndex, {
        permission: { allow: true, scope: "PERMISSION_SCOPE_ONCE" },
      }, threadId, req.id, { isAutoApprove: true });
    }
  }

  // ---- Hub slash commands, native fork, markdown export & session import ----

  getCachedSlashCommands(): readonly SlashCommandDescriptor[] {
    return this.cachedSlashCommands;
  }

  invalidateSlashCommandsCache(): void {
    this.slashCommandsLoadedAt = 0;
    this.slashCommandsEpoch += 1;
  }

  async refreshSlashCommands(force = false): Promise<readonly SlashCommandDescriptor[]> {
    if (this.slashCommandsPromise && !force) return this.slashCommandsPromise;
    if (
      !force &&
      this.cachedSlashCommands.length > 0 &&
      Date.now() - this.slashCommandsLoadedAt < 60_000
    ) {
      return this.cachedSlashCommands;
    }

    const epoch = ++this.slashCommandsEpoch;
    let promise!: Promise<readonly SlashCommandDescriptor[]>;
    promise = (async () => {
      try {
        await this.refreshModelCatalog(false).catch(() => undefined);
        const planModel = this.translator.resolvePlanModel(
          this.resolveDefaultModelForChannel(this.channelId),
          "medium",
        );
        const raw = await this.client.getSlashCommands({
          cascadeConfig: {
            plannerConfig: {
              requestedModel: { model: planModel },
            },
          },
        });
        const items = Array.isArray(raw.commands) ? raw.commands : [];
        const nextList: SlashCommandDescriptor[] = [];
        const nextInfo = new Map<string, Record<string, unknown>>();
        const seen = new Set<string>();

        for (const entry of items) {
          const obj = asObj(entry);
          if (!obj) continue;
          const info = asObj(obj.info) ?? {};
          const rawName = (asStr(info.name) ?? asStr(obj.title) ?? "").trim().replace(/^\/+/, "");
          if (!rawName) continue;
          const key = rawName.toLowerCase();
          if (seen.has(key)) continue;
          seen.add(key);

          const cmdType = asStr(info.type) ?? "";
          const pluginObj = asObj(info.plugin);
          const pluginName = asStr(pluginObj?.name) ?? asStr(pluginObj?.displayName);
          const source =
            cmdType === "SLASH_COMMAND_TYPE_SKILL"
              ? pluginName
                ? `plugin:${pluginName}`
                : "skill"
              : "agy";
          const desc = (asStr(obj.description) ?? "").trim() || "Antigravity Hub 指令";
          nextList.push({ name: rawName, description: desc, source });
          if (Object.keys(info).length > 0) {
            nextInfo.set(key, info);
          }
        }

        if (epoch !== this.slashCommandsEpoch) {
          return this.cachedSlashCommands;
        }
        if (nextList.length > 0) {
          this.cachedSlashCommands = nextList;
          this.slashCommandInfoByName = nextInfo;
          this.slashCommandsLoadedAt = Date.now();
        }
        return this.cachedSlashCommands;
      } catch {
        return this.cachedSlashCommands;
      }
    })().finally(() => {
      if (this.slashCommandsPromise === promise) this.slashCommandsPromise = null;
    });
    this.slashCommandsPromise = promise;

    return promise;
  }

  /**
   * Native Hub `ForkConversation`: preserves server-side trajectory and prompt cache
   * when forking within the same workspace. Returns null for cross-worktree forks or
   * unavailable Hub so `forkThread` falls back cleanly to cloned history + contextSeed.
   */
  async forkHubSession(
    sourceThreadId: string,
    targetCwd: string,
    upToMessageId?: string | null,
    opts?: { readonly useHubNewWorktree?: boolean },
  ): Promise<string | null> {
    const source = this.db.getThreadSummary(sourceThreadId);
    if (!source || !source.agySessionId || !this.isHubChannelId(source.channelId)) return null;

    const useHubNewWorktree = opts?.useHubNewWorktree === true;
    // Worktree forks created by Apsis change cwd; Hub ForkConversation(targetForkWorkspace=1) stays bound to source cwd.
    const sourceRoot = path.resolve(source.worktreePath || source.cwd);
    if (!useHubNewWorktree && path.resolve(targetCwd) !== sourceRoot) return null;

    const cascadeId = source.agySessionId;
    const sub = this.getOrCreateSubscription(cascadeId, sourceThreadId);
    try {
      await this.ensureHubReducerLoaded(sub, cascadeId, true);
    } catch (err) {
      if (sub.reducer.totalSteps === 0) throw err;
    }
    const sorted = sub.reducer.getSortedSteps();
    if (sorted.length === 0) return null;

    let forkAtStepIndex: number | undefined;
    if (upToMessageId?.trim()) {
      const proj = this.projectTurnsForThread(sub.reducer, sourceThreadId);
      const target = proj.settledMessages.find((d) => d.id === upToMessageId.trim());
      if (!target || target.hubStepIndex == null) return null;
      // Hub forbids forking directly at a USER_INPUT step (would carry an unanswered prompt);
      // fall back cleanly to cloned history + contextSeed for user-message truncation.
      if (target.role === "user") return null;

      // 多段 PLANNER_RESPONSE 已按段落拆分，截断时严格停在该段的 hubStepEndIndex，
      // 避免向后扫到下一条 USER_INPUT 而误吞后续步骤段。
      if (target.hubStepEndIndex != null && target.hubStepEndIndex >= target.hubStepIndex) {
        forkAtStepIndex = target.hubStepEndIndex;
      } else {
        const targetStepIndex = target.hubStepIndex;
        let endIdx = targetStepIndex;
        for (const { index, step } of sorted) {
          if (index <= targetStepIndex) continue;
          if (step.type === "CORTEX_STEP_TYPE_USER_INPUT") break;
          endIdx = index;
        }
        forkAtStepIndex = endIdx;
      }
    } else {
      // 全量分叉时若末尾恰好是未回答的 USER_INPUT，直接回落到克隆历史 + contextSeed，
      // 避免跳过末尾步导致用户最后一条提问静默丢失。
      const lastEntry = sorted[sorted.length - 1]!;
      if (lastEntry.step.type === "CORTEX_STEP_TYPE_USER_INPUT") return null;
      forkAtStepIndex = lastEntry.index;
    }
    if (forkAtStepIndex === undefined) return null;

    const res = await this.client.forkConversation({
      sourceCascadeId: cascadeId,
      forkAtStepIndex,
      targetForkWorkspace: useHubNewWorktree ? 2 : 1,
    });
    const newCascadeId = asStr(res.newCascadeId);
    return newCascadeId;
  }

  /**
   * Immediately hydrate a newly native-forked Hub thread directly from Hub trajectory
   * instead of cloning random-UUID messages (which would duplicate once Hub streams back).
   * Strips usage on historical forked messages so `usage_ledger` is never double-counted.
   */
  async hydrateForkedHubThread(threadId: string, cascadeId: string): Promise<number> {
    const sub = this.getOrCreateSubscription(cascadeId, threadId);
    sub.threadIds.add(threadId);
    await this.ensureHubReducerLoaded(sub, cascadeId);
    // If Hub forked into a new worktree (targetForkWorkspace=2), bind thread cwd/worktreePath from Hub metadata.
    // Query GetAllCascadeTrajectories first, then fall back to GetConversationMetadata which reflects fresh forks sooner.
    try {
      const extractWorkspaceFromMeta = (obj: Record<string, unknown> | null): { uri: string | null; branch: string | null } => {
        if (!obj) return { uri: null, branch: null };
        const wss = Array.isArray(obj.workspaces) ? obj.workspaces : [];
        const ws0 = wss.length > 0 ? asObj(wss[0]) : null;
        const uri =
          (ws0 ? asStr(ws0.workspaceFolderAbsoluteUri) : null) ??
          asStr(obj.workspaceFolderAbsoluteUri) ??
          asStr(obj.workspaceUri);
        const branch = ws0 ? asStr(ws0.branchName) : null;
        return { uri, branch };
      };

      const all = await this.client.getAllCascadeTrajectories().catch((): Record<string, unknown> => ({}));
      const summaries = asObj(all.trajectorySummaries);
      let wsInfo = extractWorkspaceFromMeta(summaries ? asObj(summaries[cascadeId]) : null);
      if (!wsInfo.uri) {
        const metaRes = await this.client.getConversationMetadata(cascadeId).catch((): Record<string, unknown> => ({}));
        wsInfo = extractWorkspaceFromMeta(asObj(metaRes.metadata));
      }
      if (wsInfo.uri) {
        const resolvedCwd = decodeWorkspaceUri(wsInfo.uri);
        const cur = this.db.getThreadSummary(threadId);
        if (
          cur &&
          resolvedCwd &&
          fs.existsSync(resolvedCwd) &&
          path.resolve(resolvedCwd) !== path.resolve(cur.worktreePath || cur.cwd)
        ) {
          this.db.updateThread(threadId, {
            cwd: resolvedCwd,
            worktreePath: resolvedCwd,
            branch: wsInfo.branch ?? cur.branch,
          });
        }
      }
    } catch {
      // Best-effort worktree binding; forkThread verifies whether an isolated path was actually bound.
    }
    const proj = this.projectTurnsForThread(sub.reducer, threadId);
    const knownIds = new Set<string>();
    let count = 0;
    const workspaceCwd = this.db.getThreadSummary(threadId)?.worktreePath || this.db.getThreadSummary(threadId)?.cwd || null;
    for (const draft of proj.settledMessages) {
      this.db.appendMessage(this.draftToThreadMessageWithArtifacts(threadId, draft, workspaceCwd, { stripUsage: true }));
      knownIds.add(draft.id);
      count += 1;
    }
    sub.knownMessageIdsByThread.set(threadId, knownIds);
    this.hydrateFingerprintCache(sub, threadId);
    sub.initializedByThread.add(threadId);
    sub.lastProjectedIdsByThread.set(threadId, new Set(proj.settledMessages.map((d) => d.id)));
    sub.subagentRegistry.observeRoot(sub.reducer);
    const todos = sub.reducer.extractTodos() ?? [];
    if (todos.length > 0) {
      this.db.setTodos(threadId, todos);
      sub.lastTodosFingerprintByThread.set(threadId, JSON.stringify(todos));
    }
    const stats = sub.reducer.contextStats(this.db.getContextStats(threadId));
    if (stats) this.db.setContextStats(threadId, stats);
    if (proj.latestAssistantPreview) {
      this.db.updateThread(threadId, {
        latestAssistantPreview: proj.latestAssistantPreview.slice(0, 120),
      });
    }
    this.ensureSubscribed(sub);
    return count;
  }

  private foreignMessageIdPredicate(threadId: string, reducer?: HubTrajectoryReducer): (id: string) => boolean {
    const summary = this.db.getThreadSummary(threadId);
    const isForkedThread = Boolean(summary?.parentThreadId);
    let scopedUserIdsByCmid: Map<string, string> | null = null;
    if (isForkedThread && reducer) {
      scopedUserIdsByCmid = new Map<string, string>();
      const prefix = `${threadId}:hub-u:`;
      for (const { index, step } of reducer.getSortedSteps()) {
        if (asStr(step.type) !== "CORTEX_STEP_TYPE_USER_INPUT") continue;
        const ui = asObj(step.userInput);
        const cmid = ui ? asStr(ui.clientMessageId) : null;
        if (cmid) scopedUserIdsByCmid.set(cmid, `${prefix}${index}`);
      }
    }
    return (id: string) => {
      const owner = this.db.getMessageThreadId(id);
      if (owner !== null && owner !== threadId) return true;
      // 分叉会话即使源会话日后被删/清空/压缩，只要 DB 里已存在 scoped `${threadId}:hub-u:<idx>`，
      // 就继续把该继承 clientMessageId 视作外部 ID，防止同一条用户消息重复插入。
      if (owner === null && scopedUserIdsByCmid) {
        const scopedId = scopedUserIdsByCmid.get(id);
        if (scopedId && this.db.getMessageThreadId(scopedId) === threadId) {
          return true;
        }
      }
      return false;
    };
  }

  private projectTurnsForThread(
    reducer: HubTrajectoryReducer,
    threadId: string,
    cascadeId?: string,
    sub?: SubscriptionState,
  ) {
    const resolvedCascadeId = cascadeId ?? this.db.getThreadSummary(threadId)?.agySessionId ?? undefined;
    const persistedMessageIds = sub?.knownMessageIdsByThread.get(threadId);
    const settledAssistantStepEnd = sub?.persistedStepEndByThread.get(threadId);
    const pendingUser = sub?.pendingLocalUserTurnByThread.get(threadId);
    const hasPendingLocalUserMessage = Boolean(
      pendingUser &&
        Date.now() - pendingUser.atMs < 30_000 &&
        !reducer.hasUserStepSince(pendingUser.baselineTotalSteps, pendingUser.messageId),
    );
    return reducer.projectTurns(threadId, {
      isForeignMessageId: this.foreignMessageIdPredicate(threadId, reducer),
      cascadeId: resolvedCascadeId,
      ...(persistedMessageIds ? { persistedMessageIds } : {}),
      ...(settledAssistantStepEnd ? { settledAssistantStepEnd } : {}),
      ...(hasPendingLocalUserMessage ? { hasPendingLocalUserMessage: true } : {}),
    });
  }

  async exportThreadMarkdown(threadId: string): Promise<{ markdown: string; source: "hub" } | null> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || !summary.agySessionId || !this.isHubChannelId(summary.channelId)) return null;
    try {
      const res = await this.client.convertTrajectoryToMarkdown(summary.agySessionId);
      const md = typeof res.markdown === "string" ? res.markdown.trim() : "";
      if (!md) return null;
      return { markdown: md, source: "hub" };
    } catch {
      return null;
    }
  }

  /**
   * Import any historical Hub conversation by cascadeId directly from Hub RPC,
   * hydrating full trajectory messages, todos, and live subscription.
   */
  async importHubSession(
    cascadeId: string,
    hints: { readonly title?: string | null; readonly workspaceName?: string | null } = {},
  ): Promise<{
    readonly thread: ThreadSummary;
    readonly importedMessages: number;
    readonly alreadyImported: boolean;
  }> {
    const cleanId = cascadeId.trim();
    if (!cleanId) throw new Error("无效的 Hub 会话 ID");
    this.db.unignoreHubCascade(cleanId);

    const existingId = this.findThreadIdByCascade(cleanId);
    const existing = existingId
      ? this.db.getThreadSummary(existingId)
      : this.db.findThreadByExternalSession("agy", cleanId);
    if (existing) {
      if (existing.archivedAt) {
        this.db.updateThread(existing.id, { archivedAt: null });
      }
      const refreshed = this.db.getThreadSummary(existing.id) ?? existing;
      if (this.isHubChannelId(refreshed.channelId)) {
        const sub = this.getOrCreateSubscription(cleanId, refreshed.id);
        sub.threadIds.add(refreshed.id);
        this.ensureSubscribed(sub);
      }
      return { thread: refreshed, importedMessages: 0, alreadyImported: true };
    }

    let metaTitle: string | null = null;
    let cwd = os.homedir();
    let metaAvailable = false;
    try {
      const metaRes = await this.client.getConversationMetadata(cleanId);
      metaAvailable = true;
      const meta = asObj(metaRes.metadata) ?? {};
      const annotations = asObj(meta.annotations) ?? {};
      metaTitle = asStr(annotations.title) ?? asStr(meta.title) ?? null;
      const workspaces = Array.isArray(meta.workspaces) ? meta.workspaces : [];
      const ws0 = workspaces.length > 0 ? asObj(workspaces[0]) : null;
      const folderUri =
        (ws0 ? asStr(ws0.workspaceFolderAbsoluteUri) : null) ??
        asStr(meta.workspaceFolderAbsoluteUri) ??
        asStr(meta.workspaceUri);
      if (folderUri) {
        const decoded = folderUri.startsWith("file://")
          ? decodeURIComponent(folderUri.slice(7))
          : folderUri;
        if (decoded && fs.existsSync(decoded)) cwd = decoded;
      }
    } catch {
      // Verify trajectory directly before giving up; avoid creating ghost empty threads.
      try {
        await this.client.getCascadeTrajectory(cleanId);
        metaAvailable = true;
      } catch {
        metaAvailable = false;
      }
    }
    if (!metaAvailable) {
      throw new Error("该 Hub 历史会话原始记录已不存在（可能已被清理）");
    }

    const matchedProject = resolveProjectMatchForHubCwd(this.db.listProjects(), cwd);
    const projectId =
      matchedProject.projectId ??
      this.db.upsertProject({
        name:
          (cwd !== os.homedir() ? path.basename(cwd) : null) ||
          hints.workspaceName?.trim() ||
          path.basename(cwd) ||
          "Workspace",
        rootPath: cwd,
      }).id;
    const title = (metaTitle || hints.title?.trim() || "Hub 历史会话").slice(0, 120);

    const created = this.db.createThread({
      projectId,
      title,
      cwd,
      worktreePath: matchedProject.worktreePath,
      engine: "agy",
      channelId: this.channelId,
      modelId: this.defaultModelIdHint,
      provider: this.defaultModelIdHint ? "agy" : null,
      thinkingLevel: "medium",
      agyMode: "accept-edits",
      agyPermission: "follow",
    });
    this.db.updateThread(created.id, { agySessionId: cleanId, status: "idle" });
    if (title) this.lastSyncedHubTitles.set(created.id, title);

    const sub = this.getOrCreateSubscription(cleanId, created.id);
    sub.threadIds.add(created.id);
    let importedMessages = 0;
    try {
      await this.ensureHubReducerLoaded(sub, cleanId);
      const proj = this.projectTurnsForThread(sub.reducer, created.id);
      const fpMap = new Map<string, string>();
      const knownIds = new Set<string>();
      const importCwd = created.worktreePath || created.cwd || null;
      for (const draft of proj.settledMessages) {
        const msg = this.draftToThreadMessageWithArtifacts(created.id, draft, importCwd);
        this.db.appendMessage(msg);
        knownIds.add(draft.id);
        importedMessages += 1;
      }
      sub.knownMessageIdsByThread.set(created.id, knownIds);
      sub.persistedFingerprintByThread.set(created.id, fpMap);
      this.hydrateFingerprintCache(sub, created.id);
      sub.initializedByThread.add(created.id);
      sub.subagentRegistry.observeRoot(sub.reducer);
      const todos = sub.reducer.extractTodos() ?? [];
      if (todos.length > 0) {
        this.db.setTodos(created.id, todos);
        sub.lastTodosFingerprintByThread.set(created.id, JSON.stringify(todos));
      }
      const stats = sub.reducer.contextStats(this.db.getContextStats(created.id));
      if (stats) this.db.setContextStats(created.id, stats);
      if (proj.latestAssistantPreview) {
        this.db.updateThread(created.id, {
          latestAssistantPreview: proj.latestAssistantPreview.slice(0, 120),
        });
      }
    } catch {
      // Even if immediate hydration fails, live stream subscription will backfill.
    }
    this.ensureSubscribed(sub);
    this.scheduleShellSnapshot();
    const refreshed = this.db.getThreadSummary(created.id) ?? created;
    return { thread: refreshed, importedMessages, alreadyImported: false };
  }

  // ---- Hub model catalog & summary sync ----

  private async handleAccountSlashCommand(rawText: string, threadId: string): Promise<string> {
    const mgr = this.accountManager;
    if (!mgr) return "当前环境未启用 Hub 多账号管理。";
    const parts = rawText.trim().split(/\s+/);
    const sub = (parts[1] ?? "").trim();
    const subLower = sub.toLowerCase();

    const formatList = (): string => {
      const accounts = mgr.listAccounts();
      const usable = this.getAvailableModelIds();
      const lines: string[] = ["**Antigravity Hub 账号池**"];
      if (accounts.length === 0) {
        lines.push("暂无已保存账号。");
      } else {
        accounts.forEach((acc, i) => {
          const mark = acc.isActive ? "✅" : "○";
          const kind = acc.accountType === "gmail" ? "Gmail" : "企业/域名";
          const note = acc.label ? ` · ${acc.label}` : "";
          lines.push(`${mark} \`#${i + 1}\` ${acc.email}（${kind}${note}）`);
        });
      }
      if (usable.length > 0) {
        lines.push("", `当前可用模型 (${usable.length})：\`${usable.join("`, `")}\``);
      }
      lines.push(
        "",
        "快捷命令：",
        "- `/acc <编号或备注或邮箱>`：切换账号",
        "- `/acc add [备注]`：添加新账号（获取无头登录链接）",
        "- `/acc code <授权码或回调URL>`：提交授权码完成登录",
        "- `/acc cancel`：取消添加并恢复原号",
        "- `/acc label <编号> <备注>` / `/acc rm <编号>`：改备注 / 删除",
      );
      return lines.join("\n");
    };

    try {
      if (!sub || subLower === "list" || subLower === "ls" || subLower === "help") {
        return formatList();
      }
      if (subLower === "add" || subLower === "login") {
        const label = parts.slice(2).join(" ").trim() || null;
        const pending = await mgr.startAddAccountLogin(label);
        return [
          "已启动 Hub 无头登录（5 分钟内有效），请在浏览器打开下方链接授权：",
          "",
          pending.authUrl,
          "",
          "授权完成后，直接在此发送：`/acc code <粘贴授权码或完整回调URL>`",
          "如需放弃并恢复原账号，发送：`/acc cancel`",
        ].join("\n");
      }
      if (subLower === "code" || subLower === "submit") {
        const codeInput = parts.slice(2).join(" ").trim();
        if (!codeInput) return "用法：`/acc code <授权码或完整回调URL>`";
        const acc = await mgr.submitAddAccountCode(codeInput);
        await this.reconcileThreadModelAfterAccountChange(threadId);
        const usable = this.getAvailableModelIds();
        return [
          `✅ 新账号已入池并激活：**${acc.email}**（${acc.accountType === "gmail" ? "Gmail" : "企业/域名"}${acc.label ? ` · ${acc.label}` : ""}）`,
          usable.length > 0 ? `当前可用模型 (${usable.length})：\`${usable.join("`, `")}\`` : "模型目录加载中，请稍后刷新。",
        ].join("\n");
      }
      if (subLower === "cancel") {
        const res = await mgr.cancelAddAccountLogin();
        return res.restored
          ? `已取消新增登录，已恢复原账号：**${res.restored.email}**`
          : "已取消新增登录。";
      }
      if (subLower === "label" || subLower === "rename") {
        const target = parts[2] ?? "";
        const label = parts.slice(3).join(" ").trim() || null;
        if (!target) return "用法：`/acc label <编号或邮箱> <新备注>`";
        const updated = await mgr.updateAccountLabel(target, label);
        return `已更新 **${updated.email}** 的备注为：${updated.label ?? "（空）"}`;
      }
      if (subLower === "rm" || subLower === "remove" || subLower === "del" || subLower === "delete") {
        const target = parts[2] ?? "";
        if (!target) return "用法：`/acc rm <编号或邮箱>`";
        const res = await mgr.removeAccount(target);
        return `已从 Hub 账号池移除：**${res.removed.email}**`;
      }

      // Default: treat argument as switch target
      const targetQuery = parts.slice(1).join(" ").trim();
      const switched = await mgr.switchAccount(targetQuery);
      await this.reconcileThreadModelAfterAccountChange(threadId);
      const usable = this.getAvailableModelIds();
      return [
        `✅ 已切换 Hub 账号：**${switched.email}**（${switched.accountType === "gmail" ? "Gmail" : "企业/域名"}${switched.label ? ` · ${switched.label}` : ""}）`,
        usable.length > 0 ? `当前可用模型 (${usable.length})：\`${usable.join("`, `")}\`` : "模型目录加载中，请稍后刷新。",
      ].join("\n");
    } catch (err) {
      return `❌ Hub 账号操作失败：${err instanceof Error ? err.message : String(err)}`;
    }
  }

  private async refreshModelCatalog(force: boolean): Promise<void> {
    if (this.modelCatalogPromise && !force) return this.modelCatalogPromise;
    if (!force && Date.now() - this.modelCatalogLoadedAt < 60_000 && this.translator.catalogSize > 0) return;

    const epoch = ++this.modelCatalogEpoch;
    let promise!: Promise<void>;
    promise = (async () => {
      const data = await this.client.getCascadeModelConfigData();
      if (epoch !== this.modelCatalogEpoch) return;
      this.translator.updateFromConfigData(data);
      this.modelCatalogLoadedAt = Date.now();
      // Also grab default model from appState? Hub default is M537; leave defaultPlanModel unset if catalog non-empty
      // unless explicit default is known valid (keep first catalog entry deterministic).
    })().finally(() => {
      if (this.modelCatalogPromise === promise) this.modelCatalogPromise = null;
    });
    this.modelCatalogPromise = promise;
    return promise;
  }

  private startSummarySyncLoop(): void {
    if (this.summarySyncStarted || this.disposed) return;
    this.summarySyncStarted = true;
    this.summaryAbort = new AbortController();
    const signal = this.summaryAbort.signal;
    void (async () => {
      let backoff = SUMMARY_BACKOFF_MS;
      while (!this.disposed && !signal.aborted) {
        try {
          for await (const frame of this.client.jetboxSubscribeToSummaries({}, { signal })) {
            if (this.disposed || signal.aborted) break;
            backoff = SUMMARY_BACKOFF_MS;
            this.applySummariesFrame(frame);
          }
        } catch (err) {
          if (this.disposed || signal.aborted) break;
          if (!(err instanceof Error && err.name === "AbortError")) {
            // Log at debug level to avoid noisy daemon log spam while hub offline.
          }
        }
        if (this.disposed || signal.aborted) break;
        await sleep(backoff);
        backoff = Math.min(backoff * 1.5, 20_000);
      }
    })();
  }

  /** Public helper used by tests and manual refresh. */
  applySummariesFrameForTest(frame: Record<string, unknown>): void {
    this.applySummariesFrame(frame);
  }

  private applySummariesFrame(frame: Record<string, unknown>): void {
    const updates = asObj(frame.updates);
    if (updates) {
      for (const [cascadeId, rawSummary] of Object.entries(updates)) {
        try {
          this.upsertHubConversationSummary(cascadeId, rawSummary);
        } catch (err) {
          console.warn(`[AgyHubSessionManager] sync summary ${cascadeId} failed:`, err instanceof Error ? err.message : err);
        }
      }
    }
    if (Array.isArray(frame.deletes)) {
      for (const item of frame.deletes as unknown[]) {
        const cid = typeof item === "string" ? item : asStr(asObj(item)?.cascadeId);
        if (!cid) continue;
        const tid = this.findThreadIdByCascade(cid);
        if (tid) {
          const sub = this.subscriptions.get(cid);
          if (sub) {
            this.disposeSubscription(sub);
            this.subscriptions.delete(cid);
          }
          const cur = this.db.getThreadSummary(tid);
          if (cur && !cur.archivedAt) {
            this.db.updateThread(tid, { archivedAt: new Date().toISOString(), status: "interrupted", agySessionId: cid });
          }
        }
      }
      this.scheduleShellSnapshot();
    }
  }

  private upsertHubConversationSummary(cascadeId: string, rawSummary: unknown): void {
    const sumObj = asObj(rawSummary);
    if (!sumObj) return;
    const annotations = asObj(sumObj.annotations) ?? {};
    const title = asStr(annotations.title) ?? asStr(sumObj.title) ?? null;
    const workspaces = Array.isArray(sumObj.workspaces) ? sumObj.workspaces : [];
    const ws0 = workspaces.length > 0 ? asObj(workspaces[0]) : null;
    const folderUri = ws0 ? asStr(ws0.workspaceFolderAbsoluteUri) : null;
    const rawCwd = decodeWorkspaceUri(folderUri);
    const statusStr = asStr(sumObj.status) ?? "CASCADE_RUN_STATUS_IDLE";
    const summaryPreview = asStr(sumObj.summary);

    const existingThreadId = this.findThreadIdByCascade(cascadeId);
    if (existingThreadId) {
      const thread = this.db.getThreadSummary(existingThreadId);
      if (!thread) return;
      // Never override local cwd set by Apsis user unless thread is fresh synced one.
      const lastHubTitle = this.lastSyncedHubTitles.get(thread.id);
      if (title) {
        const canSyncTitle =
          !thread.title ||
          thread.title === "新会话" ||
          (lastHubTitle !== undefined && thread.title === lastHubTitle);
        if (canSyncTitle && thread.title !== title) {
          this.db.updateThread(thread.id, { title: title.slice(0, 120) });
          this.lastSyncedHubTitles.set(thread.id, title);
        }
      }
      // Bidirectional Hub annotations sync: mirror pinned / archived states from Hub Web/CLI.
      if (typeof annotations.pinned === "boolean") {
        const isPinned = thread.pinnedAt !== null;
        if (annotations.pinned && !isPinned) {
          this.db.updateThread(thread.id, { pinnedAt: new Date().toISOString() });
        } else if (!annotations.pinned && isPinned) {
          this.db.updateThread(thread.id, { pinnedAt: null });
        }
      }
      if (typeof annotations.archived === "boolean") {
        if (annotations.archived && !thread.archivedAt) {
          this.db.updateThread(thread.id, { archivedAt: new Date().toISOString() });
        } else if (!annotations.archived && thread.archivedAt && thread.status !== "error") {
          this.db.updateThread(thread.id, { archivedAt: null });
        }
      }
      // If conversation is running on hub (e.g. user sent from PC web) and we aren't subscribed, subscribe!
      // Only check legacy `codeAction` tool upgrade once per thread per daemon lifetime instead of
      // deserializing all messages on every summary frame.
      let needsCodeActionUpgrade = false;
      if (!this.subscriptions.has(cascadeId) && !this.checkedCodeActionUpgradeThreads.has(thread.id)) {
        this.checkedCodeActionUpgradeThreads.add(thread.id);
        this.capSet(this.checkedCodeActionUpgradeThreads, 512);
        needsCodeActionUpgrade = this.db.threadHasCodeActionToolCall(thread.id);
      }
      if (
        statusStr === "CASCADE_RUN_STATUS_RUNNING" ||
        statusStr === "CASCADE_RUN_STATUS_BUSY" ||
        needsCodeActionUpgrade
      ) {
        const sub = this.getOrCreateSubscription(cascadeId, thread.id);
        sub.threadIds.add(thread.id);
        sub.lastActivityAt = Date.now();
        this.ensureSubscribed(sub);
      }
      return;
    }

    // Never re-promote cascades that were compacted, cleared, engine-switched, deleted, or already archived on Hub.
    if (this.db.isHubCascadeIgnored(cascadeId) || annotations.archived === true) {
      return;
    }

    // Cheap sync guard: hidden workflow agents (`hideFromConversationList`, `rootConversationId !== cascadeId`,
    // `sourceMetadata.tool.conversationId`) and subagents must never be promoted to sidebar threads.
    if (
      isHiddenHubChildConversation(cascadeId, sumObj) ||
      isEphemeralWorkflowWorktreePath(rawCwd)
    ) {
      return;
    }

    const summaryProjectMatch = rawCwd
      ? resolveProjectMatchForHubCwd(this.db.listProjects(), rawCwd)
      : { projectId: null, worktreePath: null };
    if (
      !this.allowEphemeralSummarySync &&
      !summaryProjectMatch.projectId &&
      isEphemeralHubSyncPath(rawCwd)
    ) {
      return;
    }

    // Verify via local metadata (<5ms) before promoting an unknown cascade to a sidebar thread:
    // Hub spawns asynchronous subagent and `run_workflow` conversations that share the summaries
    // stream; keep them hidden instead of creating standalone sidebar conversations.
    if (!this.pendingSummaryVerify.has(cascadeId)) {
      this.pendingSummaryVerify.add(cascadeId);
      void this.client.getConversationMetadata(cascadeId)
        .then((metaRes) => {
          const meta = asObj(metaRes.metadata) ?? {};
          const metaAnnotations = asObj(meta.annotations) ?? {};
          if (
            isHiddenHubChildConversation(cascadeId, meta) ||
            metaAnnotations.archived === true ||
            this.db.isHubCascadeIgnored(cascadeId)
          ) {
            return;
          }
          const metaWorkspaces = Array.isArray(meta.workspaces) ? meta.workspaces : [];
          const metaWs0 = metaWorkspaces.length > 0 ? asObj(metaWorkspaces[0]) : null;
          const metaFolderUri =
            (metaWs0 ? asStr(metaWs0.workspaceFolderAbsoluteUri) : null) ??
            asStr(meta.workspaceFolderAbsoluteUri) ??
            asStr(meta.workspaceUri);
          const effectiveRawCwd = rawCwd ?? decodeWorkspaceUri(metaFolderUri);
          if (isEphemeralWorkflowWorktreePath(effectiveRawCwd)) {
            return;
          }
          const projectMatch = effectiveRawCwd
            ? resolveProjectMatchForHubCwd(this.db.listProjects(), effectiveRawCwd)
            : { projectId: null, worktreePath: null };
          if (
            !this.allowEphemeralSummarySync &&
            !projectMatch.projectId &&
            isEphemeralHubSyncPath(effectiveRawCwd)
          ) {
            return;
          }
          const resolvedCwd =
            effectiveRawCwd && fs.existsSync(effectiveRawCwd) ? effectiveRawCwd : os.homedir();
          if (!this.findThreadIdByCascade(cascadeId)) {
            this.createSyncedThreadFromSummary(
              cascadeId,
              title ?? asStr(metaAnnotations.title) ?? asStr(meta.title),
              resolvedCwd,
              statusStr,
              summaryPreview,
              projectMatch.projectId,
              projectMatch.worktreePath,
            );
          }
        })
        .catch(() => undefined)
        .finally(() => this.pendingSummaryVerify.delete(cascadeId));
    }
  }

  private createSyncedThreadFromSummary(
    cascadeId: string,
    title: string | null,
    cwd: string,
    statusStr: string,
    summaryPreview: string | null,
    projectId: string | null = null,
    worktreePath: string | null = null,
  ): void {
    const threadId = this.db.createThread({
      projectId,
      title: (title ?? "Hub 会话").slice(0, 120),
      cwd,
      worktreePath,
      engine: "agy",
      channelId: this.channelId,
      modelId: this.defaultModelIdHint,
      provider: this.defaultModelIdHint ? "agy" : null,
      thinkingLevel: "medium",
      agyMode: "accept-edits",
      agyPermission: "follow",
    }).id;

    this.db.updateThread(threadId, {
      agySessionId: cascadeId,
      status: statusStr === "CASCADE_RUN_STATUS_RUNNING" ? "running" : "idle",
      ...(summaryPreview ? { latestAssistantPreview: summaryPreview.slice(0, 120) } : {}),
    });
    if (title) this.lastSyncedHubTitles.set(threadId, title);

    const sub = this.getOrCreateSubscription(cascadeId, threadId);
    sub.threadIds.add(threadId);
    this.ensureSubscribed(sub);
    this.scheduleShellSnapshot();
  }

  private findThreadIdByCascade(cascadeId: string): string | null {
    // Indexed O(log N) lookup by agy_session_id instead of full-table listThreadSummaries scan.
    const matches = this.db.findThreadsByAgySessionId(cascadeId);
    for (const t of matches) {
      if (this.isHubChannelId(t.channelId)) return t.id;
    }
    for (const t of matches) {
      if (t.channelId === this.channelId) return t.id;
    }
    return null;
  }

  // ---- Cascade lifecycle & subscriptions ----

  private getOrCreateSubscription(cascadeId: string, threadId: string): SubscriptionState {
    let sub = this.subscriptions.get(cascadeId);
    if (!sub) {
      sub = {
        cascadeId,
        reducer: new HubTrajectoryReducer(),
        lastStatusByThread: new Map(),
        awaitingTurnSinceByThread: new Map(),
        pendingLocalUserTurnByThread: new Map(),
        knownMessageIdsByThread: new Map(),
        persistedStepEndByThread: new Map(),
        threadIds: new Set([threadId]),
        abortCtrl: null,
        task: null,
        disposed: false,
        backoffMs: STREAM_BACKOFF_MIN_MS,
        lastActivityAt: Date.now(),
        wakeBackoff: null,
        lastStatus: null,
        lastLiveIdByThread: new Map(),
        initializedByThread: new Set(),
        liveStreamByThread: new Map(),
        flushTimerByThread: new Map(),
        persistedFingerprintByThread: new Map(),
        notifiedRequestIds: new Set(),
        subagentRegistry: new HubSubagentRegistry(cascadeId, this.client, this.translator),
        lastTodosFingerprintByThread: new Map(),
        suppressSettleUntilByThread: new Map(),
        lastProjectedIdsByThread: new Map(),
        localTelemetryPendingByThread: new Set(),
        lastLocalTelemetryStepByThread: new Map(),
      };
      this.subscriptions.set(cascadeId, sub);
    }
    if (sub.disposed) {
      sub.disposed = false;
      sub.subagentRegistry.dispose();
      sub.subagentRegistry = new HubSubagentRegistry(cascadeId, this.client, this.translator);
    }
    if (sub.threadIds.size === 0) sub.disposed = false;
    sub.threadIds.add(threadId);
    return sub;
  }

  private disposeSubscription(sub: SubscriptionState): void {
    sub.disposed = true;
    sub.wakeBackoff?.();
    sub.wakeBackoff = null;
    sub.abortCtrl?.abort();
    sub.abortCtrl = null;
    for (const timer of sub.flushTimerByThread.values()) clearTimeout(timer);
    sub.flushTimerByThread.clear();
    sub.threadIds.clear();
    sub.subagentRegistry.dispose();
    sub.suppressSettleUntilByThread.clear();
    sub.lastProjectedIdsByThread.clear();
    sub.lastTodosFingerprintByThread.clear();
    sub.localTelemetryPendingByThread.clear();
    sub.lastLocalTelemetryStepByThread.clear();
  }

  private hasPendingInteractionForCascade(cascadeId: string): boolean {
    for (const meta of this.interactionMeta.values()) {
      if (meta.cascadeId === cascadeId) return true;
    }
    return false;
  }

  private canHibernateOnDisconnect(sub: SubscriptionState): boolean {
    // Only hibernate when global summary sync is active (so PC/Web activity immediately re-subscribes),
    // initial hydration is persisted, no turn/interaction is active, and the thread has been idle long enough.
    if (!this.enableSummarySync) return false;
    if (sub.initializedByThread.size === 0) return false;
    if (this.isCascadeBusy(sub)) return false;
    if (sub.awaitingTurnSinceByThread.size > 0) return false;
    if (this.hasPendingInteractionForCascade(sub.cascadeId)) return false;
    if (readThreadSwarmSummary(sub.cascadeId)?.active) return false;
    return Date.now() - sub.lastActivityAt >= IDLE_SUBSCRIPTION_HIBERNATE_MS;
  }

  private sleepBackoff(sub: SubscriptionState, delayMs: number): Promise<void> {
    return new Promise((resolve) => {
      let settled = false;
      const done = () => {
        if (settled) return;
        settled = true;
        if (sub.wakeBackoff === wake) sub.wakeBackoff = null;
        clearTimeout(timer);
        resolve();
      };
      const wake = () => done();
      const timer = setTimeout(done, delayMs);
      sub.wakeBackoff = wake;
    });
  }

  private ensureSubscribed(sub: SubscriptionState): void {
    if (sub.disposed || this.disposed) return;
    sub.lastActivityAt = Date.now();
    sub.backoffMs = STREAM_BACKOFF_MIN_MS;
    if (sub.wakeBackoff) {
      sub.wakeBackoff();
    }
    if (sub.task) return;
    sub.task = this.runSubscriptionLoop(sub).finally(() => {
      sub.task = null;
    });
  }

  private async runSubscriptionLoop(sub: SubscriptionState): Promise<void> {
    while (!sub.disposed && !this.disposed) {
      const controller = new AbortController();
      sub.abortCtrl = controller;
      const streamOpenedAt = Date.now();
      let framesInAttempt = 0;
      try {
        const stream = this.client.streamAgentStateUpdates(
          {
            conversationId: sub.cascadeId,
            subscriberId: crypto.randomUUID(),
            initialStepsPageBounds: { startIndex: -INITIAL_STEP_WINDOW },
            trajectoryVerbosity: 2,
          },
          { signal: controller.signal },
        );

        for await (const frame of stream) {
          if (sub.disposed || controller.signal.aborted || this.disposed) break;
          framesInAttempt += 1;
          // Only reset reconnect backoff once the stream has stayed healthy and delivered live frames;
          // resetting on the first initial snapshot frame caused tight reconnect loops on idle `terminated` drops.
          if (framesInAttempt >= 2) {
            sub.lastActivityAt = Date.now();
            if (Date.now() - streamOpenedAt >= STREAM_HEALTHY_RESET_MS) {
              sub.backoffMs = STREAM_BACKOFF_MIN_MS;
            }
          }
          const update = asObj((frame as Record<string, unknown>).update);
          if (!update) continue;
          try {
            sub.reducer.applyUpdate(update);
            if (this.isCascadeBusy(sub)) {
              sub.lastActivityAt = Date.now();
            }
            this.reconcileSubscription(sub);
          } catch (frameErr) {
            console.error(
              "[AgyHubSessionManager] 处理 Hub 状态帧异常（保持订阅流不断开）:",
              frameErr instanceof Error ? frameErr.stack ?? frameErr.message : frameErr,
            );
          }
        }

        if (sub.disposed || this.disposed) break;
      } catch (err) {
        if (sub.disposed || this.disposed || controller.signal.aborted) break;
        if (err instanceof HubRpcError && err.code === "not_found") {
          // Conversation may have been deleted in hub; back off steeply before checking again.
          sub.backoffMs = Math.min(Math.max(sub.backoffMs * 2, 10_000), STREAM_BACKOFF_MAX_MS);
        }
        if (Date.now() - this.lastStreamErrorLogAt > 60_000) {
          this.lastStreamErrorLogAt = Date.now();
          console.warn(
            `[AgyHubSessionManager] Hub 状态流断开 cascade=${sub.cascadeId.slice(0, 8)}，稍后重连 (${Math.round(sub.backoffMs / 1000)}s):`,
            err instanceof Error ? err.message : err,
          );
        }
      }

      if (sub.disposed || this.disposed) break;
      if (this.canHibernateOnDisconnect(sub)) {
        // Idle cascade cleanly hibernates until user interaction or global summary sync sees RUNNING/BUSY.
        sub.abortCtrl = null;
        break;
      }
      await this.sleepBackoff(sub, jitteredBackoff(sub.backoffMs));
      sub.backoffMs = Math.min(sub.backoffMs * 2, STREAM_BACKOFF_MAX_MS);
    }
  }

  private async ensureCascadeStarted(cascadeId: string, summary: ThreadSummary, firstText: string): Promise<void> {
    const sub = this.subscriptions.get(cascadeId);
    if (sub && sub.reducer.trajectoryId) return;

    let inflight = this.cascadeCreationPromises.get(cascadeId);
    if (!inflight) {
      inflight = (async () => {
        const cwd = summary.worktreePath || summary.cwd || os.homedir();
        const uri = pathToFileURL(cwd).href;
        const title = summary.title && summary.title !== "新会话" ? summary.title : firstText.slice(0, 60);
        try {
          await this.client.startCascade({
            cascadeId,
            workspaceUris: [uri],
            source: "CORTEX_TRAJECTORY_SOURCE_CASCADE_CLIENT",
          });
        } catch (err) {
          if (err instanceof HubRpcError && /already exists/i.test(err.message)) {
            // Reuse existing conversation id.
            return;
          }
          throw err;
        }
        if (title) {
          try {
            await this.client.unary(
              "UpdateConversationAnnotations",
              { cascadeIds: [cascadeId], annotations: { title }, mergeAnnotations: true },
              { idempotent: true },
            );
          } catch {
            // Annotation title is best-effort.
          }
        }
      })().finally(() => {
        this.cascadeCreationPromises.delete(cascadeId);
      });
      this.cascadeCreationPromises.set(cascadeId, inflight);
    }
    await inflight;
  }

  private isCascadeBusy(sub: SubscriptionState): boolean {
    const r = sub.reducer;
    return (
      r.status === "CASCADE_RUN_STATUS_RUNNING" ||
      r.status === "CASCADE_RUN_STATUS_BUSY"
    );
  }

  // ---- Projection reconciliation to SQLite + SSE/WS events ----

  private reconcileSubscription(sub: SubscriptionState): void {
    sub.subagentRegistry.observeRoot(sub.reducer);
    for (const threadId of [...sub.threadIds]) {
      const summary = this.db.getThreadSummary(threadId);
      if (!summary) continue;

      if (!sub.knownMessageIdsByThread.has(threadId) || !sub.persistedFingerprintByThread.has(threadId)) {
        const existingMsgs = this.db.listMessages(threadId);
        sub.knownMessageIdsByThread.set(threadId, new Set(existingMsgs.map((m) => m.id)));
        const fpMap = new Map<string, string>();
        for (const m of existingMsgs) fpMap.set(m.id, fingerprintMessage(m));
        sub.persistedFingerprintByThread.set(threadId, fpMap);
      }
      if (!sub.persistedStepEndByThread.has(threadId)) {
        sub.persistedStepEndByThread.set(threadId, new Map());
      }

      const pendingUser = sub.pendingLocalUserTurnByThread.get(threadId);
      if (
        pendingUser &&
        (sub.reducer.hasUserStepSince(pendingUser.baselineTotalSteps, pendingUser.messageId) ||
          Date.now() - pendingUser.atMs >= 30_000)
      ) {
        sub.pendingLocalUserTurnByThread.delete(threadId);
      }

      const isInitialLoad = !sub.initializedByThread.has(threadId);
      sub.initializedByThread.add(threadId);

      const proj = this.projectTurnsForThread(sub.reducer, threadId, sub.cascadeId, sub);
      this.pruneRevertedMessages(sub, threadId, proj);

      if (!sub.knownMessageIdsByThread.has(threadId) || !sub.persistedFingerprintByThread.has(threadId)) {
        const existingMsgs = this.db.listMessages(threadId);
        sub.knownMessageIdsByThread.set(threadId, new Set(existingMsgs.map((m) => m.id)));
        const fpMapReload = new Map<string, string>();
        for (const m of existingMsgs) fpMapReload.set(m.id, fingerprintMessage(m));
        sub.persistedFingerprintByThread.set(threadId, fpMapReload);
      }
      if (!sub.persistedStepEndByThread.has(threadId)) {
        sub.persistedStepEndByThread.set(threadId, new Map());
      }
      const knownIds = sub.knownMessageIdsByThread.get(threadId)!;
      const fpMap = sub.persistedFingerprintByThread.get(threadId)!;
      const stepEndMap = sub.persistedStepEndByThread.get(threadId)!;

      const prevLiveId = sub.liveStreamByThread.get(threadId)?.activeMessageId ?? null;
      const safeLiveStream = this.sanitizeLiveStream(threadId, proj.liveStream, knownIds);
      sub.liveStreamByThread.set(threadId, safeLiveStream);
      this.syncTodosForThread(sub, threadId);
      sub.lastProjectedIdsByThread.set(threadId, new Set([
        ...proj.settledMessages.map((d) => d.id),
        ...(safeLiveStream?.activeMessageId ? [safeLiveStream.activeMessageId] : []),
      ]));

      const workspaceCwd = summary.worktreePath || summary.cwd || null;
      let latestPreview = proj.latestAssistantPreview;
      let lastSettledAssistantId: string | null = null;
      for (let i = proj.settledMessages.length - 1; i >= 0; i -= 1) {
        if (proj.settledMessages[i]!.role === "assistant") {
          lastSettledAssistantId = proj.settledMessages[i]!.id;
          break;
        }
      }
      if (isInitialLoad) {
        // 仅在加载了连续步窗口时清理窗口内已过期的旧 `:hub-a:<idx>` 投影行（避免稀疏增量补丁误删中间步），
        // 绝不误删窗口之前的历史消息或本地 system / user 消息。
        const loadedSteps = sub.reducer.getSortedSteps();
        if (loadedSteps.length > 0) {
          const minLoadedIdx = loadedSteps[0]!.index;
          const maxLoadedIdx = loadedSteps[loadedSteps.length - 1]!.index;
          const isContiguousWindow = loadedSteps.length === maxLoadedIdx - minLoadedIdx + 1;
          if (isContiguousWindow) {
            const validInitialIds = new Set<string>([
              ...proj.settledMessages.map((d) => d.id),
              ...(proj.activeAssistantId ? [proj.activeAssistantId] : []),
            ]);
            const hubAssistantPrefix = `${threadId}:hub-a:`;
            for (const existingId of [...knownIds]) {
              if (!existingId.startsWith(hubAssistantPrefix) || validInitialIds.has(existingId)) continue;
              const rawIdx = existingId.slice(hubAssistantPrefix.length);
              if (!/^\d+$/.test(rawIdx)) continue;
              const stepIdx = Number(rawIdx);
              if (stepIdx >= minLoadedIdx && stepIdx <= maxLoadedIdx) {
                this.db.sqlite.prepare("DELETE FROM messages WHERE thread_id = ? AND id = ?").run(threadId, existingId);
                knownIds.delete(existingId);
                fpMap.delete(existingId);
                stepEndMap.delete(existingId);
              }
            }
          }
        }
        for (const draft of proj.settledMessages) {
          const msg = this.draftToThreadMessageWithArtifacts(threadId, draft, workspaceCwd);
          this.db.appendMessage(msg);
          fpMap.set(draft.id, fingerprintDraft(draft));
          knownIds.add(draft.id);
          if (draft.role === "assistant" && typeof draft.hubStepEndIndex === "number") {
            stepEndMap.set(draft.id, draft.hubStepEndIndex);
          }
          if (draft.id === lastSettledAssistantId && msg.text !== draft.text) {
            const p = formatArtifactPreview(msg.text);
            if (p) latestPreview = p;
          }
        }
        const initialSafeLive = this.sanitizeLiveStream(threadId, safeLiveStream, knownIds);
        sub.liveStreamByThread.set(threadId, initialSafeLive);
        this.bus.broadcastThread(threadId, { type: "stream.delta", payload: { threadId, liveStream: initialSafeLive } });
        this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
      } else {
        let needsFullReset = false;
        let committedTailMessage: ThreadMessage | null = null;
        for (const draft of proj.settledMessages) {
          if (draft.role === "assistant" && typeof draft.hubStepEndIndex === "number") {
            stepEndMap.set(draft.id, draft.hubStepEndIndex);
          }
          const fp = fingerprintDraft(draft);
          if (fpMap.get(draft.id) === fp) continue;
          const msg = this.draftToThreadMessageWithArtifacts(threadId, draft, workspaceCwd);
          this.db.appendMessage(msg);
          fpMap.set(draft.id, fp);

          if (draft.role === "user") {
            if (!knownIds.has(draft.id)) {
              knownIds.add(draft.id);
              needsFullReset = true; // external user input from web UI -> refresh ordered list once
            }
          } else {
            knownIds.add(draft.id);
            if (draft.id === lastSettledAssistantId && msg.text !== draft.text) {
              const p = formatArtifactPreview(msg.text);
              if (p) latestPreview = p;
            }
            if (draft.id === prevLiveId && committedTailMessage === null && !needsFullReset) {
              committedTailMessage = msg;
            } else {
              needsFullReset = true;
            }
          }
        }

        const finalSafeLive = this.sanitizeLiveStream(threadId, safeLiveStream, knownIds);
        sub.liveStreamByThread.set(threadId, finalSafeLive);

        if (needsFullReset) {
          this.bus.broadcastThread(threadId, { type: "stream.delta", payload: { threadId, liveStream: finalSafeLive } });
          this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
        } else if (committedTailMessage) {
          this.bus.broadcastThread(threadId, { type: "message.committed", payload: { threadId, message: committedTailMessage } });
          this.flushStreamNow(sub, threadId);
        } else if (prevLiveId !== null && finalSafeLive === null) {
          this.flushStreamNow(sub, threadId);
        } else if (finalSafeLive !== null) {
          this.scheduleStreamFlush(sub, threadId);
        }
      }

      // Backfill family modelId + thinkingLevel on imported Hub threads once trajectory metadata reports generatorModel.
      if (!summary.modelId) {
        const genModel = sub.reducer.latestGeneratorModel();
        if (genModel) {
          const family = this.translator.familyModelId(genModel);
          const genThinking = this.translator.extractThinkingFromModelId(genModel);
          if (family) {
            this.db.updateThread(threadId, {
              provider: "agy",
              modelId: family,
              ...(genThinking ? { thinkingLevel: genThinking } : {}),
            });
            this.broadcastShellSnapshot();
          }
        }
      }

      const prevStats = this.db.getContextStats(threadId);
      const nextStats = sub.reducer.contextStats(prevStats);
      if (
        nextStats &&
        (nextStats.contextTokens !== prevStats.contextTokens ||
          nextStats.contextWindow !== prevStats.contextWindow ||
          nextStats.contextPercent !== prevStats.contextPercent ||
          nextStats.totalInputTokens !== prevStats.totalInputTokens ||
          nextStats.totalCachedTokens !== prevStats.totalCachedTokens ||
          nextStats.totalOutputTokens !== prevStats.totalOutputTokens ||
          (nextStats.totalThinkingTokens ?? 0) !== (prevStats.totalThinkingTokens ?? 0) ||
          nextStats.turnCacheHitRate !== prevStats.turnCacheHitRate ||
          (nextStats.lastRequestAt ?? null) !== (prevStats.lastRequestAt ?? null) ||
          (nextStats.lastTurnSpeedTps ?? null) !== (prevStats.lastTurnSpeedTps ?? null) ||
          (nextStats.lastTurnTtftMs ?? null) !== (prevStats.lastTurnTtftMs ?? null) ||
          JSON.stringify(nextStats.breakdown ?? []) !== JSON.stringify(prevStats.breakdown ?? []))
      ) {
        this.db.setContextStats(threadId, nextStats);
        this.bus.broadcastThread(threadId, { type: "context.updated", payload: { threadId, contextStats: nextStats } });
      }
      if (isInitialLoad && ((nextStats?.lastTurnTtftMs ?? prevStats.lastTurnTtftMs ?? null) === null)) {
        void this.enrichHubTelemetryFromLocalDb(sub, threadId, false);
      }

      this.syncPendingInteractions(sub, threadId, summary.agyPermission);
      this.syncThreadStatus(sub, threadId, summary, latestPreview, isInitialLoad);
    }
  }

  private syncPendingInteractions(sub: SubscriptionState, threadId: string, permissionPolicy: "follow" | "auto" | "ask"): void {
    const pendingInteractions = sub.reducer.getPendingInteractions();
    const activeRequestIds = new Set<string>(
      pendingInteractions.map((p) => `hub-req-${threadId}-${p.index}`),
    );
    const existingDbRequests = this.db.listPendingRequests(threadId).filter((r) => r.id.startsWith("hub-req-"));

    // Clean up resolved/cancelled interactions first (including ones answered from desktop/Web CLI),
    // so stale cards never stay stuck on mobile or block newer interactions from surfacing.
    let cleanedAny = false;
    for (const r of existingDbRequests) {
      if (!activeRequestIds.has(r.id)) {
        this.db.deletePendingRequest(r.id);
        this.interactionMeta.delete(r.id);
        sub.notifiedRequestIds.delete(r.id);
        cleanedAny = true;
      }
    }
    const threadReqPrefix = `hub-req-${threadId}-`;
    for (const [reqId, meta] of [...this.interactionMeta.entries()]) {
      if (meta.threadId === threadId && !activeRequestIds.has(reqId)) {
        this.interactionMeta.delete(reqId);
      }
    }
    for (const reqId of [...this.inFlightInteractionIds.keys()]) {
      if (reqId.startsWith(threadReqPrefix) && !activeRequestIds.has(reqId)) {
        this.inFlightInteractionIds.delete(reqId);
      }
    }
    for (const reqId of [...this.failedAutoApproveIds]) {
      if (reqId.startsWith(threadReqPrefix) && !activeRequestIds.has(reqId)) {
        this.failedAutoApproveIds.delete(reqId);
      }
    }

    const survivingById = new Map(
      this.db
        .listPendingRequests(threadId)
        .filter((r) => r.id.startsWith("hub-req-"))
        .map((r) => [r.id, r]),
    );

    let createdNewRequest = false;

    for (const p of pendingInteractions) {
      const requestId = `hub-req-${threadId}-${p.index}`;
      if (this.isInteractionInFlight(requestId)) {
        continue;
      }
      const meta =
        this.interactionMeta.get(requestId) ??
        this.buildMetaForInteraction(threadId, sub.cascadeId, p.index, sub.reducer.trajectoryId, p.interaction, requestId);

      if (!meta) continue;
      this.interactionMeta.set(requestId, meta);

      if (meta.kind === "permission" && permissionPolicy === "auto" && !this.failedAutoApproveIds.has(requestId)) {
        void this.sendInteractionResponse(
          sub.cascadeId,
          meta.trajectoryId,
          meta.stepIndex,
          { permission: { allow: true, scope: "PERMISSION_SCOPE_ONCE" } },
          threadId,
          requestId,
          { isAutoApprove: true },
        );
        continue;
      }

      if (!survivingById.has(requestId) && !this.db.getLatestPendingRequest(threadId)) {
        const req = this.buildPendingRequestFromMeta(meta);
        this.db.savePendingRequest(req);
        this.bus.broadcastThread(threadId, { type: "ui.request", payload: { threadId, request: req } });
        createdNewRequest = true;
      }
    }

    if (createdNewRequest) {
      for (const p of pendingInteractions) {
        const reqId = `hub-req-${threadId}-${p.index}`;
        if (!sub.notifiedRequestIds.has(reqId)) {
          sub.notifiedRequestIds.add(reqId);
          this.emitNeedsInput(threadId, this.db.getLatestPendingRequest(threadId));
          break;
        }
      }
      this.scheduleShellSnapshot();
    }
    if (cleanedAny && !createdNewRequest) {
      const head = this.db.getLatestPendingRequest(threadId);
      this.bus.broadcastThread(threadId, { type: "ui.request", payload: { threadId, request: head ?? null } });
      this.scheduleShellSnapshot();
    }
  }

  private syncThreadStatus(
    sub: SubscriptionState,
    threadId: string,
    summary: ThreadSummary,
    preview: string | null,
    suppressSettleNotification: boolean,
  ): void {
    const pending = this.db.getLatestPendingRequest(threadId);
    const hadAwaitingTurn = sub.awaitingTurnSinceByThread.has(threadId);
    let running = this.isCascadeBusy(sub);
    const suppressUntil = sub.suppressSettleUntilByThread.get(threadId) ?? 0;
    if (suppressUntil > Date.now() && !sub.awaitingTurnSinceByThread.has(threadId)) running = false;
    const awaiting = sub.awaitingTurnSinceByThread.get(threadId);
    if (awaiting && !pending) {
      if (running || sub.reducer.totalSteps > awaiting.baselineTotalSteps || sub.reducer.lastError) {
        sub.awaitingTurnSinceByThread.delete(threadId);
      } else if (Date.now() - awaiting.atMs < 20_000) {
        // Stale IDLE snapshot before hub consumes our message: hold running state.
        running = true;
      } else {
        sub.awaitingTurnSinceByThread.delete(threadId);
      }
    }
    let desiredStatus: ThreadStatus;
    if (pending) {
      desiredStatus = "waiting";
    } else if (running) {
      desiredStatus = "running";
    } else if (sub.reducer.lastError) {
      desiredStatus = "error";
    } else if (summary.status === "interrupted") {
      desiredStatus = "interrupted";
    } else {
      desiredStatus = "idle";
    }

    const prevStatus = sub.lastStatusByThread.get(threadId) ?? null;
    const lastError = sub.reducer.lastError ?? null;
    if (process.env.AGY_HUB_DEBUG === "1") {
      console.log(`[hub-debug] status ${threadId.slice(0, 8)} prev=${prevStatus} next=${desiredStatus} dbStatus=${summary.status} running=${running} pending=${Boolean(pending)} err=${lastError}`);
    }
    sub.lastStatusByThread.set(threadId, desiredStatus);

    const patch: { status?: ThreadStatus; lastError?: string | null; latestAssistantPreview?: string | null } = {};
    if (summary.status !== desiredStatus) patch.status = desiredStatus;
    if (desiredStatus === "error" && lastError && summary.lastError !== lastError) {
      patch.lastError = lastError;
    } else if (desiredStatus !== "error" && summary.lastError && !running && !pending) {
      patch.lastError = null;
    }
    if (preview && desiredStatus !== "running" && summary.latestAssistantPreview !== preview) {
      patch.latestAssistantPreview = preview.slice(0, 120);
    }

    if (Object.keys(patch).length > 0) {
      this.db.updateThread(threadId, patch);
      this.scheduleShellSnapshot();
    }

    if (prevStatus === "running" && desiredStatus !== "running" && desiredStatus !== "waiting") {
      this.flushStreamNow(sub, threadId);
      void this.enrichHubTelemetryFromLocalDb(sub, threadId, true);
      const swarmStillActive =
        desiredStatus === "idle" && Boolean(readThreadSwarmSummary(sub.cascadeId, { bypassCache: true })?.active);
      if ((!suppressSettleNotification || hadAwaitingTurn) && !swarmStillActive) {
        this.emitSettled(
          threadId,
          desiredStatus === "error" ? "failed" : "completed",
          desiredStatus === "error" ? (lastError ?? "执行出错") : (preview ?? "已完成，点击查看结果"),
        );
      }
      if (desiredStatus === "idle") {
        this.drainLocalQueue(sub, threadId);
      }
    } else if (prevStatus === "running" && desiredStatus === "waiting") {
      this.flushStreamNow(sub, threadId);
      void this.enrichHubTelemetryFromLocalDb(sub, threadId, true);
    }
  }

  /**
   * 异步读取本地 `~/.gemini/antigravity-cli/conversations/<cascadeId>.db` 的最新一步 `gen_metadata` 遥测：
   * 补齐协议流未直接暴露的真实首字延迟（`lastTurnTtftMs`）与流式速率（`lastTurnSpeedTps`）。
   */
  private async enrichHubTelemetryFromLocalDb(
    sub: SubscriptionState,
    threadId: string,
    retryIfMissing: boolean,
  ): Promise<void> {
    if (this.disposed || sub.disposed || !sub.cascadeId) return;
    if (sub.localTelemetryPendingByThread.has(threadId)) return;
    sub.localTelemetryPendingByThread.add(threadId);
    try {
      let telemetry = await readLatestAgyStepTelemetry(os.homedir(), sub.cascadeId);
      if (retryIfMissing && (!telemetry || telemetry.ttftMs === null) && !this.disposed && !sub.disposed) {
        await sleep(350);
        if (this.disposed || sub.disposed) return;
        telemetry = await readLatestAgyStepTelemetry(os.homedir(), sub.cascadeId);
      }
      if (!telemetry || this.disposed || sub.disposed) return;
      const ttftMs = telemetry.ttftMs !== null && telemetry.ttftMs > 0 ? telemetry.ttftMs : null;
      const speedTps = telemetry.speedTps !== null && telemetry.speedTps > 0 ? telemetry.speedTps : null;
      if (ttftMs === null && speedTps === null) return;

      const prevStats = this.db.getContextStats(threadId);
      const nextTtft = ttftMs ?? prevStats.lastTurnTtftMs ?? null;
      const nextSpeed = speedTps ?? prevStats.lastTurnSpeedTps ?? null;
      if (
        sub.lastLocalTelemetryStepByThread.get(threadId) === telemetry.stepIndex &&
        nextTtft === (prevStats.lastTurnTtftMs ?? null) &&
        nextSpeed === (prevStats.lastTurnSpeedTps ?? null)
      ) {
        return;
      }
      sub.lastLocalTelemetryStepByThread.set(threadId, telemetry.stepIndex);
      const updated = {
        ...prevStats,
        lastTurnTtftMs: nextTtft,
        lastTurnSpeedTps: nextSpeed,
      };
      this.db.setContextStats(threadId, updated);
      this.bus.broadcastThread(threadId, {
        type: "context.updated",
        payload: { threadId, contextStats: updated },
      });
    } catch {
      // 本地 SQLite 遥测为尽力补齐，不可影响主流程。
    } finally {
      sub.localTelemetryPendingByThread.delete(threadId);
    }
  }

  private drainLocalQueue(sub: SubscriptionState, threadId: string): void {
    const q = this.localQueues.get(threadId);
    if (!q || q.length === 0) return;
    const next = q.shift()!;
    if (q.length === 0) this.localQueues.delete(threadId);
    else this.localQueues.set(threadId, q);

    // Reuse the exact userMsg.id captured at enqueue time as clientMessageId so dedup never collides.
    const cmid = next.messageId || crypto.randomUUID();
    void this.dispatchToHub(sub, threadId, next.text, next.attachments, cmid).catch((err) => {
      console.warn(`[AgyHubSessionManager] queued dispatch failed:`, err instanceof Error ? err.message : err);
    });
  }

  private hydrateFingerprintCache(sub: SubscriptionState, threadId: string): void {
    const map = new Map<string, string>();
    for (const msg of this.db.listMessages(threadId)) {
      map.set(msg.id, fingerprintMessage(msg));
    }
    sub.persistedFingerprintByThread.set(threadId, map);
  }

  private pruneRevertedMessages(
    sub: SubscriptionState,
    threadId: string,
    proj: ReturnType<HubTrajectoryReducer["projectTurns"]>,
  ): void {
    if (sub.reducer.removedFromIndex === null && !sub.reducer.trajectoryChanged) return;
    const validIds = new Set<string>(proj.settledMessages.map((m) => m.id));
    if (proj.activeAssistantId) validIds.add(proj.activeAssistantId);
    const prevProjected = sub.lastProjectedIdsByThread.get(threadId) ?? new Set<string>();
    const existing = this.db.listMessages(threadId);
    let removed = 0;
    for (const m of existing) {
      const isProjected =
        prevProjected.has(m.id) || m.id.includes(":hub-u:") || m.id.includes(":hub-a:");
      if (isProjected && !validIds.has(m.id)) {
        this.db.sqlite.prepare("DELETE FROM messages WHERE thread_id = ? AND id = ?").run(threadId, m.id);
        removed++;
      }
    }
    sub.reducer.trajectoryChanged = false;
    if (removed > 0) {
      sub.persistedFingerprintByThread.delete(threadId);
      sub.knownMessageIdsByThread.delete(threadId);
      sub.persistedStepEndByThread.delete(threadId);
      this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
    }
  }

  private scheduleStreamFlush(sub: SubscriptionState, threadId: string): void {
    if (sub.flushTimerByThread.has(threadId)) return;
    const timer = setTimeout(() => {
      sub.flushTimerByThread.delete(threadId);
      this.flushStreamNow(sub, threadId);
    }, STREAM_FLUSH_MS);
    timer.unref?.();
    sub.flushTimerByThread.set(threadId, timer);
  }

  private flushStreamNow(sub: SubscriptionState, threadId: string): void {
    const timer = sub.flushTimerByThread.get(threadId);
    if (timer) {
      clearTimeout(timer);
      sub.flushTimerByThread.delete(threadId);
    }
    const live = this.sanitizeLiveStream(
      threadId,
      sub.liveStreamByThread.get(threadId) ?? null,
      sub.knownMessageIdsByThread.get(threadId),
    );
    if (live !== (sub.liveStreamByThread.get(threadId) ?? null)) {
      sub.liveStreamByThread.set(threadId, live);
    }
    this.bus.broadcastThread(threadId, { type: "stream.delta", payload: { threadId, liveStream: live } });
  }

  private getStoredMessageText(threadId: string, messageId: string): string | null {
    const row = this.db.sqlite
      .prepare("SELECT text FROM messages WHERE thread_id = ? AND id = ?")
      .get(threadId, messageId) as { text?: string } | undefined;
    return typeof row?.text === "string" ? row.text : null;
  }

  private draftToThreadMessageWithArtifacts(
    threadId: string,
    draft: ProjectedMessageDraft,
    workspaceCwd: string | null,
    opts?: { readonly stripUsage?: boolean; readonly existingText?: string | null },
  ): ThreadMessage {
    const msg = this.draftToThreadMessage(threadId, draft, opts);
    if (
      msg.role !== "assistant" ||
      (!msg.text.includes("apsis-artifact") && !msg.text.includes("/.gemini/antigravity-cli/brain/"))
    ) {
      return msg;
    }
    const existingText =
      opts?.existingText !== undefined
        ? opts.existingText
        : this.getStoredMessageText(threadId, draft.id);
    const extractedInline = extractInlineArtifactsFromMessage({
      text: msg.text,
      db: this.db,
      bus: this.bus,
      threadId,
      workspaceCwd,
      existingText,
    });
    const extractedBrain = extractBrainArtifactsFromMessage({
      text: extractedInline.text,
      db: this.db,
      bus: this.bus,
      threadId,
      workspaceCwd,
    });
    if (extractedBrain.text === msg.text) return msg;
    return { ...msg, text: extractedBrain.text };
  }

  private draftToThreadMessage(
    threadId: string,
    draft: ProjectedMessageDraft,
    opts?: { readonly stripUsage?: boolean },
  ): ThreadMessage {
    const cachedAtt = this.clientAttachmentByMessageId.get(draft.id);
    const attachments: AttachmentRef[] = cachedAtt
      ? [...cachedAtt]
      : draft.rawMedia.map((rm, i) => ({
          id: `hub-att-${i}-${encodeURIComponent(rm.name)}`,
          name: rm.name,
          mimeType: rm.mimeType,
          sizeBytes: 0,
          path: rm.uri,
        }));
    return {
      id: draft.id,
      threadId,
      role: draft.role,
      text: draft.text || (attachments.length > 0 && draft.role === "user" ? "[附件]" : ""),
      thinking: draft.thinking,
      toolCalls: draft.toolCalls,
      attachments,
      usage: opts?.stripUsage ? null : draft.usage,
      createdAt: draft.createdAt,
      acpMessageId: draft.acpMessageId,
    };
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
        body: body ?? summary.latestAssistantPreview ?? (kind === "completed" ? "已完成" : "执行失败"),
      },
    });
  }

  private emitNeedsInput(threadId: string, req: PendingUiRequest | null): void {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) return;
    this.bus.broadcastAll({
      type: "thread.settled",
      payload: {
        threadId,
        kind: "needs-input",
        title: summary.title,
        body: req?.message || "需要你的输入以继续",
        ...(req ? { requestId: req.id, requestMethod: req.method } : {}),
      },
    });
  }

  private scheduleShellSnapshot(): void {
    const now = Date.now();
    const elapsed = now - this.lastShellSnapshotAt;
    if (elapsed >= SHELL_SNAPSHOT_DEBOUNCE_MS && !this.shellSnapshotTimer) {
      this.lastShellSnapshotAt = now;
      this.bus.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: hydrateThreadSummariesWithSwarm(this.db.listThreadSummaries(false)) },
      });
      return;
    }
    if (this.shellSnapshotTimer) return;
    const delay = Math.max(50, SHELL_SNAPSHOT_DEBOUNCE_MS - elapsed);
    this.shellSnapshotTimer = setTimeout(() => {
      this.shellSnapshotTimer = null;
      this.lastShellSnapshotAt = Date.now();
      this.broadcastShellSnapshotImmediate();
    }, delay);
    this.shellSnapshotTimer.unref?.();
  }

  private broadcastShellSnapshot(): void {
    this.lastShellSnapshotAt = Date.now();
    if (this.shellSnapshotTimer) {
      clearTimeout(this.shellSnapshotTimer);
      this.shellSnapshotTimer = null;
    }
    this.broadcastShellSnapshotImmediate();
  }

  private broadcastShellSnapshotImmediate(): void {
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: hydrateThreadSummariesWithSwarm(this.db.listThreadSummaries(false)) },
    });
  }

  // ---- Subagent tree & Step revert (Phase 2) ----

  listHubSubagents(threadId: string): {
    threadId: string;
    parentId: string | null;
    subagents: ReturnType<HubSubagentRegistry["listSummaries"]>["subagents"];
  } {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || summary.engine !== "agy" || !summary.agySessionId) {
      return { threadId, parentId: null, subagents: [] };
    }
    const cascadeId = summary.agySessionId;
    let sub = this.subscriptions.get(cascadeId);
    if (!sub || sub.disposed) {
      sub = this.getOrCreateSubscription(cascadeId, threadId);
      this.ensureSubscribed(sub);
    }
    const list = sub.subagentRegistry.listSummaries(cascadeId).subagents;
    return { threadId, parentId: cascadeId, subagents: list };
  }

  async readHubSubagentTranscript(
    threadId: string,
    childId: string,
    full = false,
  ): Promise<AgySubagentTranscript> {
    if (!childId || !/^[0-9a-f-]{32,36}$/i.test(childId.trim())) {
      throw new AgySubagentError("INVALID_ID", "无效的子代理会话 ID");
    }
    const cleanChild = childId.trim();
    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId) throw new Error("当前会话尚未绑定 Hub 会话");
    const cascadeId = summary.agySessionId;
    const allowedSwarmIds = listSwarmMemberConversationIds(cascadeId);
    const isSwarmMember = allowedSwarmIds.has(cleanChild.toLowerCase());

    let sub = this.subscriptions.get(cascadeId);
    if (!sub || sub.disposed) {
      sub = this.getOrCreateSubscription(cascadeId, threadId);
      this.ensureSubscribed(sub);
      await this.ensureHubReducerLoaded(sub, cascadeId).catch(() => undefined);
    }
    sub.subagentRegistry.observeRoot(sub.reducer);
    try {
      return await sub.subagentRegistry.readTranscript(cleanChild, full, {
        allowedConversationIds: allowedSwarmIds,
      });
    } catch (err) {
      if (isSwarmMember) {
        try {
          return readSwarmMemberTranscriptFromDisk(cascadeId, cleanChild, { full });
        } catch {
          // fall through to original error
        }
      }
      const code = (err as { code?: string }).code;
      if (code === "NOT_FOUND" || code === "INVALID_ID" || code === "FORBIDDEN") throw err;
      throw new AgySubagentError("NOT_FOUND", err instanceof Error ? err.message : "读取子代理对话失败");
    }
  }
  /** Send a follow-up user message directly to a Hub subagent or verified live Swarm worker cascade. */
  async sendSubagentMessage(threadId: string, childId: string, text: string): Promise<{ ok: true }> {
    const clean = text.trim();
    if (!clean) throw new AgySubagentError("INVALID_ID", "消息不能为空");
    const cleanChild = childId.trim();
    if (!/^[0-9a-f-]{32,36}$/i.test(cleanChild)) throw new AgySubagentError("INVALID_ID", "无效的子代理会话 ID");

    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId) throw new AgySubagentError("NOT_FOUND", "当前会话尚未绑定 Hub 会话");
    const cascadeId = summary.agySessionId;
    let sub = this.subscriptions.get(cascadeId);
    if (!sub || sub.disposed) {
      sub = this.getOrCreateSubscription(cascadeId, threadId);
      this.ensureSubscribed(sub);
    }
    await this.ensureHubReducerLoaded(sub, cascadeId).catch(() => undefined);
    sub.subagentRegistry.observeRoot(sub.reducer);

    const knownSubagent = sub.subagentRegistry
      .listSummaries(cascadeId)
      .subagents.some((s) => s.childId.toLowerCase() === cleanChild.toLowerCase());
    const swarmMember = !knownSubagent ? resolveSwarmMember(cascadeId, cleanChild)?.member ?? null : null;
    if (!knownSubagent && (!swarmMember || swarmMember.killed)) {
      throw new AgySubagentError("FORBIDDEN", "目标会话不属于当前会话的子代理或活跃蜂群成员");
    }

    await sub.subagentRegistry.ensureActiveChildStream(cleanChild);
    await this.refreshModelCatalog(false).catch(() => undefined);
    const planModel =
      this.translator.resolvePlanModel(
        summary.modelId ?? this.resolveDefaultModelForChannel(summary.channelId),
        summary.thinkingLevel,
      ) ?? undefined;
    await this.client.sendUserCascadeMessage({
      cascadeId: cleanChild,
      items: [{ text: clean }],
      ...(planModel ? { cascadeConfig: { plannerConfig: { planModel } } } : {}),
      clientMessageId: crypto.randomUUID(),
    });
    return { ok: true };
  }

  /** Fetch single-step unified diff from Hub `GetCodeActionDiff` (matches Web's inline `+N -M` click). */
  async getHubCodeActionDiff(
    threadId: string,
    stepIndex: number,
  ): Promise<{
    stepIndex: number;
    endLine: number | null;
    additions: number;
    deletions: number;
    lines: Array<{ text: string; type: "unchanged" | "insert" | "delete" }>;
  }> {
    if (!Number.isInteger(stepIndex) || stepIndex < 0) {
      throw new Error("无效的步骤索引");
    }
    const summary = this.requireHubSummary(threadId);
    const raw = await this.client.unary("GetCodeActionDiff", {
      cascadeId: summary.agySessionId,
      stepIndex,
    });
    const diffObj = asObj((raw as Record<string, unknown>).diff);
    const unified = asObj(diffObj?.unifiedDiff);
    const rawLines = Array.isArray(unified?.lines) ? unified.lines : [];
    const lines: Array<{ text: string; type: "unchanged" | "insert" | "delete" }> = [];
    let additions = 0;
    let deletions = 0;
    for (const entry of rawLines) {
      const lo = asObj(entry);
      if (!lo) continue;
      const rawType = asStr(lo.type) ?? "";
      const text = typeof lo.text === "string" ? lo.text : "";
      if (rawType === "UNIFIED_DIFF_LINE_TYPE_INSERT" || lo.type === 1) {
        additions++;
        lines.push({ text, type: "insert" });
      } else if (rawType === "UNIFIED_DIFF_LINE_TYPE_DELETE" || lo.type === 2) {
        deletions++;
        lines.push({ text, type: "delete" });
      } else {
        lines.push({ text, type: "unchanged" });
      }
    }
    const endLine = typeof diffObj?.endLine === "number" ? diffObj.endLine : null;
    return { stepIndex, endLine, additions, deletions, lines };
  }

  /** Fetch turn-level changed files & diffs from Hub `GetTurnDiff` (matches Web's `changed-files-card` & Review tab). */
  async getHubTurnDiff(
    threadId: string,
    stepIndex: number,
    statsOnly = false,
  ): Promise<{
    stepIndex: number;
    turnEndIndexExclusive: number | null;
    totalAdditions: number;
    totalDeletions: number;
    files: Array<{
      uri: string;
      path: string;
      additions: number;
      deletions: number;
      originalContents: string | null;
      modifiedContents: string | null;
    }>;
  }> {
    if (!Number.isInteger(stepIndex) || stepIndex < 0) {
      throw new Error("无效的步骤索引");
    }
    const summary = this.requireHubSummary(threadId);
    const raw = await this.client.unary("GetTurnDiff", {
      conversationId: summary.agySessionId,
      stepIndex,
      statsOnly,
    });
    const rec = raw as Record<string, unknown>;
    const fileDiffsObj = asObj(rec.fileDiffs) ?? {};
    const files: Array<{
      uri: string;
      path: string;
      additions: number;
      deletions: number;
      originalContents: string | null;
      modifiedContents: string | null;
    }> = [];
    for (const [uri, val] of Object.entries(fileDiffsObj)) {
      const vo = asObj(val);
      if (!vo) continue;
      if (vo.isArtifactFile === true) continue;
      const rawPath = uri.startsWith("file://") ? uri.slice(7) : uri;
      let decoded = rawPath;
      try {
        decoded = decodeURIComponent(rawPath);
      } catch {
        decoded = rawPath;
      }
      files.push({
        uri,
        path: decoded,
        additions: typeof vo.additions === "number" ? vo.additions : 0,
        deletions: typeof vo.deletions === "number" ? vo.deletions : 0,
        originalContents: statsOnly ? null : (typeof vo.originalContents === "string" ? vo.originalContents : ""),
        modifiedContents: statsOnly ? null : (typeof vo.modifiedContents === "string" ? vo.modifiedContents : ""),
      });
    }
    return {
      stepIndex,
      turnEndIndexExclusive: typeof rec.turnEndIndexExclusive === "number" ? rec.turnEndIndexExclusive : null,
      totalAdditions: typeof rec.totalAdditions === "number" ? rec.totalAdditions : files.reduce((s, f) => s + f.additions, 0),
      totalDeletions: typeof rec.totalDeletions === "number" ? rec.totalDeletions : files.reduce((s, f) => s + f.deletions, 0),
      files,
    };
  }

  // ---- Battle Mode (Best of N multi-model isolated worktree comparison) ----

  async startHubBattle(
    threadId: string,
    input: {
      readonly prompt: string;
      readonly models: readonly string[];
      readonly cloneStrategy?: "overlay" | "clone";
      readonly forkAtStepIndex?: number;
    },
  ): Promise<HubBattleState> {
    let summary = this.db.getThreadSummary(threadId);
    if (!summary || summary.engine !== "agy") throw new Error("当前会话不是 Antigravity 会话");
    if (!this.isHubChannelId(summary.channelId)) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }

    let cascadeId = summary.agySessionId;
    if (!cascadeId) {
      cascadeId = crypto.randomUUID();
      this.db.updateThread(threadId, { agySessionId: cascadeId });
      summary = this.db.getThreadSummary(threadId) ?? summary;
    }

    const sub = this.getOrCreateSubscription(cascadeId, threadId);
    sub.threadIds.add(threadId);
    await this.ensureCascadeStarted(cascadeId, summary, input.prompt);
    this.ensureSubscribed(sub);
    await this.refreshModelCatalog(false);

    const cwd = summary.worktreePath || summary.cwd || os.homedir();
    const battleInput: StartHubBattleInput = {
      sourceConversationId: cascadeId,
      prompt: input.prompt,
      models: input.models,
      thinkingLevel: summary.thinkingLevel,
      cloneStrategy: input.cloneStrategy,
      forkAtStepIndex: input.forkAtStepIndex,
    };
    const state = await this.battleManager.startBattle(battleInput, cwd);
    this.broadcastShellSnapshot();
    return state;
  }

  async getHubBattleState(threadId: string): Promise<HubBattleState> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || summary.engine !== "agy") throw new Error("当前会话不是 Antigravity 会话");
    if (!this.isHubChannelId(summary.channelId)) {
      throw new Error("仅 Antigravity Hub 渠道会话支持双模型 Worktree 对比");
    }
    const cwd = summary.worktreePath || summary.cwd || os.homedir();
    if (!summary.agySessionId) {
      return {
        active: false,
        battleId: null,
        sourceConversationId: "",
        parentWorkspaceUri: pathToFileURL(cwd).href,
        startStepIndex: 0,
        endType: "NONE",
        winningConversationId: null,
        prompt: null,
        arms: [],
      };
    }
    await this.refreshModelCatalog(false).catch(() => undefined);
    return this.battleManager.getBattleState(summary.agySessionId, cwd);
  }

  async getHubBattleArmDiff(threadId: string, armId: string): Promise<HubBattleWorktreeDiffResult> {
    const summary = this.requireHubSummary(threadId);
    const cwd = summary.worktreePath || summary.cwd || os.homedir();
    return this.battleManager.getArmWorktreeDiff(summary.agySessionId, armId, cwd);
  }

  async eliminateHubBattleArm(threadId: string, armId: string): Promise<HubBattleState> {
    const summary = this.requireHubSummary(threadId);
    const cwd = summary.worktreePath || summary.cwd || os.homedir();
    await this.refreshModelCatalog(false).catch(() => undefined);
    return this.battleManager.eliminateArm(summary.agySessionId, armId, cwd);
  }

  async endHubBattle(
    threadId: string,
    input: Omit<EndHubBattleInput, "sourceConversationId">,
  ): Promise<{
    readonly ok: true;
    readonly mainConversationId: string;
    readonly winningModel: string | null;
    readonly winningModelLabel: string | null;
    readonly state: HubBattleState;
  }> {
    const summary = this.requireHubSummary(threadId);
    const cwd = summary.worktreePath || summary.cwd || os.homedir();
    await this.refreshModelCatalog(false).catch(() => undefined);
    const res = await this.battleManager.endBattle({
      sourceConversationId: summary.agySessionId,
      ...input,
    });

    // Re-sync parent trajectory after winner merge so winning steps appear in main chat immediately.
    try {
      const sub = this.getOrCreateSubscription(summary.agySessionId, threadId);
      sub.threadIds.add(threadId);
      const full = await this.client.getCascadeTrajectory(summary.agySessionId);
      const tr = asObj(full.trajectory) ?? full;
      sub.reducer.loadTrajectory({
        ...(tr as Record<string, unknown>),
        status: asStr((tr as Record<string, unknown>).status) ?? "CASCADE_RUN_STATUS_IDLE",
      });
      this.reconcileSubscription(sub);
      if (sub.disposed) {
        sub.disposed = false;
      }
      sub.backoffMs = STREAM_BACKOFF_MIN_MS;
      sub.lastActivityAt = Date.now();
      this.ensureSubscribed(sub);
    } catch {
      // Best-effort sync; active stream will converge.
    }

    const state = await this.battleManager.getBattleState(summary.agySessionId, cwd).catch(() => ({
      active: false,
      battleId: null,
      sourceConversationId: summary.agySessionId,
      parentWorkspaceUri: pathToFileURL(cwd).href,
      startStepIndex: 0,
      endType: input.endType.toUpperCase(),
      winningConversationId: input.winnerConversationId ?? null,
      prompt: null,
      arms: [],
    }));
    this.broadcastShellSnapshot();
    return { ...res, state };
  }

  // ---- Milestone 4: Bidirectional Annotations, AI Feed Posts (`GetFeedPost`) & AI Commit Message ----

  private readonly feedPostCache = new Map<
    string,
    { readonly stepCount: number; readonly atMs: number; readonly post: HubFeedPost | null }
  >();

  async syncThreadAnnotationsToHub(
    threadId: string,
    patch: {
      readonly title?: string;
      readonly pinned?: boolean;
      readonly archived?: boolean;
      readonly starred?: boolean;
      readonly tags?: readonly string[];
    },
  ): Promise<boolean> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || !summary.agySessionId || !this.isHubChannelId(summary.channelId)) return false;
    const annotations: Record<string, unknown> = {};
    if (patch.title !== undefined && patch.title.trim().length > 0) annotations.title = patch.title.trim();
    if (patch.pinned !== undefined) annotations.pinned = patch.pinned;
    if (patch.archived !== undefined) annotations.archived = patch.archived;
    if (patch.starred !== undefined) annotations.starred = patch.starred;
    if (patch.tags !== undefined) annotations.tags = [...patch.tags];
    if (Object.keys(annotations).length === 0) return false;
    try {
      await this.client.updateConversationAnnotations({
        cascadeId: summary.agySessionId,
        cascadeIds: [summary.agySessionId],
        annotations,
        mergeAnnotations: true,
      });
      return true;
    } catch {
      return false;
    }
  }

  async getHubFeedPost(threadId: string, force = false): Promise<HubFeedPost | null> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || !summary.agySessionId || !this.isHubChannelId(summary.channelId)) return null;
    const cascadeId = summary.agySessionId;
    const sub = this.subscriptions.get(cascadeId);
    const knownSteps = sub?.reducer.totalSteps ?? 0;
    const cached = this.feedPostCache.get(cascadeId);
    const now = Date.now();
    if (
      !force &&
      cached &&
      now - cached.atMs < 30_000 &&
      (knownSteps === 0 || cached.stepCount >= knownSteps)
    ) {
      return cached.post;
    }
    const alive = await this.client.checkHealth().catch(() => false);
    if (!alive) return cached?.post ?? null;
    try {
      const raw = await this.client.getFeedPost(cascadeId);
      const parsed = parseFeedPost(raw, threadId, cascadeId, new Date(now).toISOString());
      this.feedPostCache.set(cascadeId, {
        stepCount: parsed?.stepCount ?? knownSteps,
        atMs: now,
        post: parsed,
      });
      this.capMap(this.feedPostCache, 128);
      return parsed;
    } catch {
      return cached?.post ?? null;
    }
  }

  async markHubFeedDone(threadId: string): Promise<{ readonly ok: true }> {
    const summary = this.requireHubSummary(threadId);
    const nowSec = Math.floor(Date.now() / 1000);
    await this.client.updateConversationAnnotations({
      cascadeId: summary.agySessionId,
      cascadeIds: [summary.agySessionId],
      annotations: {
        inboxResolvedAt: { seconds: String(nowSec), nanos: 0 },
      },
      mergeAnnotations: true,
    });
    this.feedPostCache.delete(summary.agySessionId);
    return { ok: true };
  }

  async getHubFeedBatch(limit = 8): Promise<{ readonly hubConnected: boolean; readonly posts: readonly HubFeedPost[] }> {
    const alive = await this.client.checkHealth().catch(() => false);
    if (!alive) return { hubConnected: false, posts: [] };
    const safeLimit = Math.max(1, Math.min(20, Math.round(limit)));
    const hubThreads = this.db
      .listThreadSummaries(false)
      .filter((t) => this.isHubChannelId(t.channelId) && Boolean(t.agySessionId))
      .slice(0, safeLimit);
    const results = await Promise.all(
      hubThreads.map((t) => this.getHubFeedPost(t.id, false).catch(() => null)),
    );
    return {
      hubConnected: true,
      posts: results.filter((p): p is HubFeedPost => p !== null),
    };
  }

  async generateHubCommitMessage(repoRoot: string): Promise<HubGeneratedCommitMessage> {
    const cleanRoot = repoRoot.trim();
    if (!cleanRoot) throw new Error("缺少 Git 仓库目录");
    const alive = await this.client.checkHealth().catch(() => false);
    if (!alive) throw new Error("Antigravity Hub 未运行，无法生成 AI 提交说明");
    const raw = await this.client.generateCommitMessage(cleanRoot);
    const parsed = parseGeneratedCommitMessage(raw);
    if (!parsed) {
      throw new Error("当前工作区暂无可用于生成提交说明的变更");
    }
    return parsed;
  }

  async previewRevertToMessage(
    threadId: string,
    input: { messageId: string; conversationOnly: boolean },
  ): Promise<{
    messageId: string;
    stepIndex: number;
    conversationOnly: boolean;
    messagesToRemove: number;
    targetRole: "user" | "assistant";
    targetPreview: string;
    prefillText: string | null;
    affectedFiles: Array<{ uri: string; path: string; lastTouchedStepIndex: number | null; actionType?: string | null }>;
  }> {
    const summary = this.requireHubSummary(threadId);
    const cascadeId = summary.agySessionId!;
    const sub = this.getOrCreateSubscription(cascadeId, threadId);
    await this.ensureHubReducerLoaded(sub, cascadeId);
    const plan = planRevertByMessage(sub.reducer, threadId, input.messageId, {
      isForeignMessageId: this.foreignMessageIdPredicate(threadId),
    });
    const affectedFiles = await this.fetchAffectedFiles(cascadeId, plan.stepIndex, input.conversationOnly);
    return {
      messageId: input.messageId,
      stepIndex: plan.stepIndex,
      conversationOnly: input.conversationOnly,
      messagesToRemove: plan.draftsToRemove.length,
      targetRole: plan.targetRole,
      targetPreview: plan.targetPreview,
      prefillText: plan.prefillText,
      affectedFiles,
    };
  }

  async revertToMessage(
    threadId: string,
    input: { messageId: string; conversationOnly: boolean },
  ): Promise<{
    ok: true;
    removedMessages: number;
    prefillText: string | null;
    conversationOnly: boolean;
    stepIndex: number;
  }> {
    const summary = this.requireHubSummary(threadId);
    const cascadeId = summary.agySessionId!;
    let sub = this.subscriptions.get(cascadeId);
    if (!sub || sub.disposed) {
      sub = this.getOrCreateSubscription(cascadeId, threadId);
      this.ensureSubscribed(sub);
    }
    await this.ensureHubReducerLoaded(sub, cascadeId);

    const plan = planRevertByMessage(sub.reducer, threadId, input.messageId, {
      isForeignMessageId: this.foreignMessageIdPredicate(threadId),
    });
    const beforeProj = this.projectTurnsForThread(sub.reducer, threadId);
    const beforeProjectedIds = new Set<string>([
      ...beforeProj.settledMessages.map((d) => d.id),
      ...(beforeProj.activeAssistantId ? [beforeProj.activeAssistantId] : []),
    ]);

    // Stop any active invocation before rewinding trajectory.
    await this.client.cancelCascadeInvocation({ cascadeId }).catch(() => undefined);
    this.localQueues.delete(threadId);

    await this.client.revertToCascadeStep({
      cascadeId,
      stepIndex: plan.stepIndex,
      conversationOnly: input.conversationOnly,
    });

    // Fetch canonical post-revert trajectory snapshot so DB & UI converge immediately
    // without depending on stream frame ordering / transient RUNNING transitions.
    const full = await this.client.getCascadeTrajectory(cascadeId);
    const tr = asObj(full.trajectory) ?? full;

    // ---- Atomic local DB & cache reconciliation (no awaits inside) ----
    sub.reducer.loadTrajectory({ ...(tr as Record<string, unknown>), status: "CASCADE_RUN_STATUS_IDLE" });
    sub.reducer.status = "CASCADE_RUN_STATUS_IDLE";
    sub.reducer.fullyIdle = true;
    sub.reducer.lastError = null;
    sub.reducer.trajectoryChanged = false;
    sub.reducer.removedFromIndex = null;

    const proj = this.projectTurnsForThread(sub.reducer, threadId);
    const validIds = new Set<string>(proj.settledMessages.map((d) => d.id));
    if (proj.activeAssistantId) validIds.add(proj.activeAssistantId);

    const existing = this.db.listMessages(threadId);
    const deleteStmt = this.db.sqlite.prepare("DELETE FROM messages WHERE thread_id = ? AND id = ?");
    let removedCount = 0;
    for (const m of existing) {
      if (validIds.has(m.id)) continue;
      const belongsToProjection =
        beforeProjectedIds.has(m.id) ||
        m.id.includes(":hub-u:") ||
        m.id.includes(":hub-a:");
      if (belongsToProjection) {
        deleteStmt.run(threadId, m.id);
        removedCount++;
      }
    }

    const revertCwd = summary.worktreePath || summary.cwd || null;
    for (const draft of proj.settledMessages) {
      this.db.appendMessage(this.draftToThreadMessageWithArtifacts(threadId, draft, revertCwd));
    }

    const separatorMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId,
      role: "system",
      text: input.conversationOnly
        ? "已回退对话到此位置（工作区文件保持原状）"
        : "已回退对话与文件修改到此位置",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    };
    this.db.appendMessage(separatorMsg);

    // Clean pending requests & interaction metadata.
    this.db.clearPendingRequestsForThread(threadId);
    for (const reqId of [...this.interactionMeta.keys()]) {
      if (reqId.startsWith(`hub-req-${threadId}-`)) this.interactionMeta.delete(reqId);
    }

    // Rebuild caches.
    this.hydrateFingerprintCache(sub, threadId);
    const revertedKnownIds = new Set(this.db.listMessages(threadId).map((m) => m.id));
    sub.knownMessageIdsByThread.set(threadId, revertedKnownIds);
    const revertedStepEnds = new Map<string, number>();
    for (const draft of proj.settledMessages) {
      if (draft.role === "assistant" && typeof draft.hubStepEndIndex === "number") {
        revertedStepEnds.set(draft.id, draft.hubStepEndIndex);
      }
    }
    sub.persistedStepEndByThread.set(threadId, revertedStepEnds);
    sub.lastProjectedIdsByThread.set(threadId, validIds);
    const revertedTodos = sub.reducer.extractTodos() ?? [];
    this.db.setTodos(threadId, revertedTodos);
    sub.lastTodosFingerprintByThread.set(threadId, JSON.stringify(revertedTodos));
    sub.initializedByThread.add(threadId);
    const safeRevertLive = this.sanitizeLiveStream(threadId, proj.liveStream, revertedKnownIds);
    sub.liveStreamByThread.set(threadId, safeRevertLive);
    sub.lastLiveIdByThread.set(threadId, safeRevertLive?.activeMessageId ?? null);
    sub.lastStatusByThread.set(threadId, "idle");
    sub.awaitingTurnSinceByThread.delete(threadId);
    sub.pendingLocalUserTurnByThread.delete(threadId);
    sub.suppressSettleUntilByThread.set(threadId, Date.now() + 10_000);
    sub.subagentRegistry.observeRoot(sub.reducer);

    this.db.updateThread(threadId, {
      status: "idle",
      lastError: null,
      ...(proj.latestAssistantPreview ? { latestAssistantPreview: proj.latestAssistantPreview.slice(0, 120) } : {}),
    });

    const nextStats = sub.reducer.contextStats(this.db.getContextStats(threadId));
    if (nextStats) {
      this.db.setContextStats(threadId, nextStats);
      this.bus.broadcastThread(threadId, { type: "context.updated", payload: { threadId, contextStats: nextStats } });
    }

    // ---- Emit events ----
    this.bus.broadcastThread(threadId, { type: "ui.request", payload: { threadId, request: null } });
    this.bus.broadcastThread(threadId, { type: "todos.updated", payload: { threadId, todos: revertedTodos } });
    this.bus.broadcastThread(threadId, { type: "stream.delta", payload: { threadId, liveStream: safeRevertLive } });
    this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
    this.broadcastShellSnapshot();

    return {
      ok: true,
      removedMessages: removedCount,
      prefillText: plan.prefillText,
      conversationOnly: input.conversationOnly,
      stepIndex: plan.stepIndex,
    };
  }

  private requireHubSummary(threadId: string): ThreadSummary & { agySessionId: string } {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary || summary.engine !== "agy") throw new Error("当前会话不是 Antigravity 会话");
    if (!this.isHubChannelId(summary.channelId)) throw new Error("当前会话未使用 Antigravity Hub 渠道，不支持步骤回退");
    if (!summary.agySessionId) throw new Error("会话还没有 Hub 轨迹记录，暂无可回退步骤");
    return summary as ThreadSummary & { agySessionId: string };
  }

  private async ensureHubReducerLoaded(sub: SubscriptionState, cascadeId: string, forceRefresh = false): Promise<void> {
    if (!forceRefresh && sub.reducer.totalSteps > 0) return;
    const full = await this.client.getCascadeTrajectory(cascadeId);
    const tr = asObj(full.trajectory) ?? full;
    sub.reducer.loadTrajectory({ ...(tr as Record<string, unknown>), status: asStr((tr as Record<string, unknown>).status) ?? "CASCADE_RUN_STATUS_IDLE" });
  }

  private async fetchAffectedFiles(
    cascadeId: string,
    stepIndex: number,
    conversationOnly: boolean,
  ): Promise<Array<{ uri: string; path: string; lastTouchedStepIndex: number | null; actionType?: string | null }>> {
    if (conversationOnly) return [];
    try {
      const raw = await this.client.unary("GetTrajectoryFileDiffs", { conversationId: cascadeId });
      const diffs = Array.isArray((raw as Record<string, unknown>).diffs)
        ? ((raw as Record<string, unknown>).diffs as unknown[])
        : [];
      let previewActions = new Map<string, string>();
      try {
        const prev = await this.client.unary("GetRevertPreview", {
          cascadeId,
          stepIndex,
          conversationOnly: false,
        });
        const cps = Array.isArray((prev as Record<string, unknown>).codeEditPreviews)
          ? ((prev as Record<string, unknown>).codeEditPreviews as unknown[])
          : [];
        for (const cp of cps) {
          const cpo = asObj(cp);
          const uri = cpo ? asStr(cpo.fileUri) : null;
          const act = cpo ? asStr(cpo.actionType) : null;
          if (uri && act) previewActions.set(uri, act);
        }
      } catch {
        previewActions = new Map();
      }

      const out: Array<{ uri: string; path: string; lastTouchedStepIndex: number | null; actionType?: string | null }> = [];
      for (const d of diffs) {
        const dobj = asObj(d);
        if (!dobj) continue;
        const uri = asStr(dobj.uri) ?? "";
        const ts = typeof dobj.lastTouchedStepIndex === "number" ? dobj.lastTouchedStepIndex : null;
        if (ts !== null && ts <= stepIndex) continue;
        if (uri === "") continue;
        const p = uri.startsWith("file://") ? decodeURIComponent(uri.slice(7)) : uri;
        out.push({
          uri,
          path: p,
          lastTouchedStepIndex: ts,
          ...(previewActions.get(uri) ? { actionType: previewActions.get(uri) } : {}),
        });
      }
      return out;
    } catch {
      return [];
    }
  }

  private syncTodosForThread(sub: SubscriptionState, threadId: string): void {
    const extracted = sub.reducer.extractTodos();
    if (extracted === null) return;
    const fp = JSON.stringify(extracted);
    if (sub.lastTodosFingerprintByThread.get(threadId) === fp) return;
    sub.lastTodosFingerprintByThread.set(threadId, fp);
    if (JSON.stringify(this.db.getTodos(threadId)) !== fp) {
      this.db.setTodos(threadId, extracted);
    }
    this.bus.broadcastThread(threadId, { type: "todos.updated", payload: { threadId, todos: extracted } });
    this.broadcastShellSnapshot();
  }

  private clearThreadTodos(threadId: string): void {
    this.db.setTodos(threadId, []);
    for (const s of this.subscriptions.values()) s.lastTodosFingerprintByThread.set(threadId, "[]");
    this.bus.broadcastThread(threadId, { type: "todos.updated", payload: { threadId, todos: [] } });
  }

  /** Milestone 5: 确保会话已绑定并启动 Hub cascade，并挂载实时状态订阅以同步语音回合输出。 */
  async ensureHubCascadeForVoice(threadId: string): Promise<{ readonly cascadeId: string; readonly hubBaseUrl: string }> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (!this.isHubChannelId(summary.channelId)) {
      throw new Error("语音实时通话仅支持 Antigravity Hub 会话");
    }
    await this.client.ensureHubRunning();
    let cascadeId = summary.agySessionId;
    if (!cascadeId) {
      cascadeId = crypto.randomUUID();
      this.db.updateThread(threadId, { agySessionId: cascadeId });
    }
    const sub = this.getOrCreateSubscription(cascadeId, threadId);
    sub.threadIds.add(threadId);
    await this.ensureCascadeStarted(cascadeId, summary, "");
    this.ensureSubscribed(sub);
    const hubBaseUrl = await this.client.getEndpointBaseUrl();
    return { cascadeId, hubBaseUrl };
  }

  // ---- Milestone 6: Swarm Board, Side Questions, Chapters, Artifact Snapshots & Discard ----

  getHubSwarmSnapshot(threadId: string, opts: Omit<SwarmSnapshotQueryOptions, "threadId"> = {}): SwarmSnapshot {
    const summary = this.db.getThreadSummary(threadId);
    const cascadeId = summary?.agySessionId ?? "";
    if (!cascadeId) return buildEmptySwarmSnapshot();
    return readSwarmSnapshotForConversation(cascadeId, { ...opts, threadId });
  }

  listHubRecentSwarms(limit = 10): SwarmSummaryBrief[] {
    return listRecentSwarms({ limit });
  }

  async readHubSwarmMemberTranscript(
    threadId: string,
    memberKey: string,
    opts: { readonly full?: boolean; readonly stepLimit?: number } = {},
  ): Promise<SwarmMemberTranscriptResult> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId) {
      throw new AgySubagentError("NOT_FOUND", "当前会话尚未绑定 Antigravity 会话");
    }
    const cascadeId = summary.agySessionId;
    const resolved = resolveSwarmMember(cascadeId, memberKey);
    if (!resolved) {
      throw new AgySubagentError("FORBIDDEN", `目标成员「${memberKey}」不属于当前蜂群`);
    }
    const { member } = resolved;
    const full = opts.full === true;
    const defaultStepLimit = full ? 2000 : 200;
    const maxStepLimit = full ? 2000 : 800;
    const stepLimit =
      typeof opts.stepLimit === "number" && Number.isFinite(opts.stepLimit) && opts.stepLimit > 0
        ? Math.min(maxStepLimit, Math.trunc(opts.stepLimit))
        : defaultStepLimit;

    // Prefer live Hub trajectory for active Hub threads, falling back seamlessly to disk transcript.jsonl.
    if (member.conversationId && this.isHubChannelId(summary.channelId)) {
      const hubAlive = await this.client.checkHealth().catch(() => false);
      if (hubAlive) {
        try {
          let sub = this.subscriptions.get(cascadeId);
          if (!sub || sub.disposed) {
            sub = this.getOrCreateSubscription(cascadeId, threadId);
            this.ensureSubscribed(sub);
          }
          const allowedSwarmIds = listSwarmMemberConversationIds(cascadeId);
          const hubTx = await sub.subagentRegistry.readTranscript(member.conversationId, full, {
            allowedConversationIds: allowedSwarmIds,
          });
          if (hubTx.steps.length > 0) {
            const boundedSteps =
              hubTx.steps.length > stepLimit
                ? [
                    ...hubTx.steps.slice(0, 1),
                    { kind: "agent" as const, text: `（省略 ${hubTx.steps.length - 1 - Math.max(1, stepLimit - 2)} 步）` },
                    ...hubTx.steps.slice(-Math.max(1, stepLimit - 2)),
                  ]
                : hubTx.steps;
            return {
              ...hubTx,
              title: member.name,
              agentName: member.name,
              killed: member.killed,
              stepCount: Math.max(hubTx.stepCount ?? 0, member.stepCount),
              steps: boundedSteps,
              member,
            };
          }
        } catch {
          // Fall through to authoritative disk transcript.jsonl
        }
      }
    }

    return readSwarmMemberTranscriptFromDisk(cascadeId, member.name, { full, stepLimit });
  }

  async sendHubSwarmMessage(
    threadId: string,
    input: { readonly text: string; readonly target?: string | null; readonly mode?: "auto" | "steer" | "follow_up" },
  ): Promise<{ readonly ok: true; readonly target: string; readonly disposition: string }> {
    const cleanText = input.text.trim();
    if (!cleanText) throw new AgySubagentError("INVALID_ID", "消息不能为空");

    const rawTarget = input.target?.trim() ?? "";
    if (!rawTarget || rawTarget.toLowerCase() === "coordinator") {
      const res = await this.sendMessage({
        threadId,
        text: cleanText,
        mode: input.mode ?? "auto",
      });
      return { ok: true, target: "coordinator", disposition: res.disposition };
    }

    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId) {
      throw new AgySubagentError("NOT_FOUND", "当前会话尚未绑定 Hub 会话");
    }
    const resolved = resolveSwarmMember(summary.agySessionId, rawTarget);
    if (!resolved) {
      throw new AgySubagentError("FORBIDDEN", `目标成员「${rawTarget}」不属于当前蜂群`);
    }
    if (resolved.member.killed) {
      throw new AgySubagentError("FORBIDDEN", `成员「${resolved.member.name}」已终止，无法接收消息`);
    }
    if (resolved.member.role === "coordinator") {
      const res = await this.sendMessage({
        threadId,
        text: cleanText,
        mode: input.mode ?? "auto",
      });
      return { ok: true, target: "coordinator", disposition: res.disposition };
    }
    if (!resolved.member.conversationId) {
      throw new AgySubagentError("NOT_FOUND", `成员「${resolved.member.name}」尚无对话 ID`);
    }
    await this.sendSubagentMessage(threadId, resolved.member.conversationId, cleanText);
    return { ok: true, target: resolved.member.name, disposition: "sent" };
  }

  private extractSideQuestionTurns(rawTrajectory: Record<string, unknown>): {
    readonly status: "running" | "idle" | "error";
    readonly messages: ReadonlyArray<{
      readonly id: string;
      readonly role: "user" | "assistant";
      readonly text: string;
      readonly thinking: string | null;
      readonly createdAt: string | null;
    }>;
  } {
    const traj = asObj(rawTrajectory.trajectory) ?? rawTrajectory;
    const rawStatus = (asStr(rawTrajectory.status) ?? asStr(traj.status) ?? "").toUpperCase();
    let status: "running" | "idle" | "error" =
      rawStatus.includes("RUNNING") || rawStatus.includes("BUSY")
        ? "running"
        : rawStatus.includes("ERROR") || rawStatus.includes("FAIL")
          ? "error"
          : "idle";
    const steps = Array.isArray(traj.steps) ? traj.steps : [];
    const messages: Array<{
      readonly id: string;
      readonly role: "user" | "assistant";
      readonly text: string;
      readonly thinking: string | null;
      readonly createdAt: string | null;
    }> = [];

    for (let i = 0; i < steps.length; i++) {
      const st = asObj(steps[i]);
      if (!st) continue;
      const meta = asObj(st.metadata);
      const createdAt = asStr(meta?.createdAt);
      const stepStatus = (asStr(st.status) ?? "").toUpperCase();
      const userInput = asObj(st.userInput);
      if (userInput) {
        const items = Array.isArray(userInput.items) ? userInput.items : [];
        const text =
          asStr(userInput.userResponse) ??
          items
            .map((it) => asStr(asObj(it)?.text) ?? "")
            .filter(Boolean)
            .join("\n");
        if (text.trim()) {
          messages.push({ id: `sq-u-${i}`, role: "user", text: text.trim(), thinking: null, createdAt });
        }
        continue;
      }
      const errorObj = asObj(st.errorMessage) ?? asObj(st.error);
      if (errorObj || stepStatus.includes("ERROR") || stepStatus.includes("FAIL")) {
        const errText =
          asStr(errorObj?.userErrorMessage) ??
          asStr(errorObj?.shortError) ??
          asStr(errorObj?.message) ??
          asStr(st.error) ??
          "";
        if (errText.trim()) {
          messages.push({
            id: `sq-a-${i}`,
            role: "assistant",
            text: errText.trim(),
            thinking: null,
            createdAt,
          });
        }
        status = "error";
        continue;
      }
      const planner = asObj(st.plannerResponse);
      if (planner) {
        const text = (asStr(planner.modifiedResponse) ?? asStr(planner.response) ?? "").trim();
        const thinking = (asStr(planner.thinking) ?? asStr(planner.thought) ?? null);
        const stepTerminal =
          stepStatus.includes("DONE") || stepStatus.includes("COMPLETE") || stepStatus.includes("CANCEL");
        if (text || (thinking && thinking.trim()) || !stepTerminal) {
          messages.push({
            id: `sq-a-${i}`,
            role: "assistant",
            text,
            thinking: thinking && thinking.trim() ? thinking.trim() : null,
            createdAt,
          });
        }
      }
    }
    return { status, messages };
  }

  async listHubSideQuestions(threadId: string): Promise<{
    readonly hubConnected: boolean;
    readonly items: ReadonlyArray<{
      readonly sideId: string;
      readonly title: string;
      readonly status: "running" | "idle" | "error";
      readonly messageCount: number;
      readonly lastAssistantPreview: string;
      readonly messages: ReadonlyArray<{
        readonly id: string;
        readonly role: "user" | "assistant";
        readonly text: string;
        readonly thinking: string | null;
        readonly createdAt: string | null;
      }>;
    }>;
  }> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId || !this.isHubChannelId(summary.channelId)) {
      return { hubConnected: false, items: [] };
    }
    if (!(await this.client.checkHealth().catch(() => false))) {
      return { hubConnected: false, items: [] };
    }
    const localRows = this.db.listHubSideQuestions(threadId);
    const localById = new Map(localRows.map((r) => [r.sideId, r]));

    const all = await this.client.getAllCascadeTrajectories().catch((): Record<string, unknown> => ({}));
    const summariesMap = asObj(all.trajectorySummaries) ?? {};
    const parentMeta = asObj(summariesMap[summary.agySessionId]);
    const ann = asObj(parentMeta?.annotations);
    const rawIds = Array.isArray(ann?.sideQuestionCascadeIds) ? ann.sideQuestionCascadeIds : [];
    const titlesMap = asObj(ann?.sideQuestionTitles) ?? {};
    const remoteIds = rawIds.filter((x): x is string => typeof x === "string" && x.trim().length > 0);

    // Merge local SQLite records (source of truth when Hub omits custom annotations) with Hub annotations.
    const mergedIds: string[] = [];
    const seen = new Set<string>();
    for (const row of localRows) {
      if (!seen.has(row.sideId)) {
        seen.add(row.sideId);
        mergedIds.push(row.sideId);
      }
    }
    for (const remoteId of remoteIds) {
      if (!seen.has(remoteId)) {
        seen.add(remoteId);
        mergedIds.push(remoteId);
        this.db.ignoreHubCascade(remoteId, "side_question", threadId);
        this.db.upsertHubSideQuestion({
          sideId: remoteId,
          threadId,
          parentCascadeId: summary.agySessionId,
          title: asStr(titlesMap[remoteId]) ?? "侧聊",
        });
      }
    }

    const items = await Promise.all(
      mergedIds.map(async (sideId) => {
        let fetchFailed = false;
        const raw = await this.client
          .getCascadeTrajectory(sideId)
          .catch((): Record<string, unknown> => {
            fetchFailed = true;
            return {};
          });
        const parsed = this.extractSideQuestionTurns(raw);
        const title =
          asStr(titlesMap[sideId]) ??
          localById.get(sideId)?.title ??
          parsed.messages.find((m) => m.role === "user")?.text.slice(0, 48) ??
          "侧聊";
        const lastAssistant = [...parsed.messages].reverse().find((m) => m.role === "assistant");
        return {
          sideId,
          title,
          status: fetchFailed && parsed.messages.length === 0 ? ("error" as const) : parsed.status,
          messageCount: parsed.messages.length,
          lastAssistantPreview:
            lastAssistant?.text.slice(0, 140) ??
            (fetchFailed ? "无法读取该侧聊记录" : ""),
          messages: parsed.messages,
        };
      }),
    );
    return { hubConnected: true, items };
  }

  async createHubSideQuestion(
    threadId: string,
    question: string,
    customTitle?: string | null,
  ): Promise<{
    readonly sideId: string;
    readonly title: string;
    readonly status: "running" | "idle" | "error";
    readonly messages: ReadonlyArray<{
      readonly id: string;
      readonly role: "user" | "assistant";
      readonly text: string;
      readonly thinking: string | null;
      readonly createdAt: string | null;
    }>;
  }> {
    const summary = this.requireHubSummary(threadId);
    const trimmed = question.trim();
    if (!trimmed) throw new Error("请输入追问内容");
    await this.client.ensureHubRunning();

    const sideId = crypto.randomUUID();
    const title = (customTitle?.trim() || trimmed.replace(/\s+/g, " ").slice(0, 42)).trim();
    const cwd = summary.worktreePath ?? summary.cwd;
    const workspaceUri = pathToFileURL(cwd).href;

    // 先登记到忽略表与本地关联表：确保 Hub summaries 流绝不会把侧聊晋升为左侧边栏主会话，
    // 且即便 Hub 不持久化自定义 annotations，侧聊记录在重开弹窗/重启后仍可找回。
    this.db.ignoreHubCascade(sideId, "side_question", threadId);
    this.db.upsertHubSideQuestion({
      sideId,
      threadId,
      parentCascadeId: summary.agySessionId,
      title,
    });

    try {
      await this.client.startCascade({
        cascadeId: sideId,
        source: "CORTEX_TRAJECTORY_SOURCE_CASCADE_CLIENT",
        workspaceUris: [workspaceUri],
        baseTrajectoryIdentifier: { cascadeId: summary.agySessionId },
      });

      await this.client
        .updateConversationAnnotations({
          cascadeId: summary.agySessionId,
          cascadeIds: [summary.agySessionId],
          annotations: {
            addSideQuestionCascadeId: sideId,
            sideQuestionTitles: { [sideId]: title },
          },
          mergeAnnotations: true,
        })
        .catch((err) => {
          console.warn(
            `[AgyHubSessionManager] 侧聊 annotations 同步失败（已保留本地关联）side=${sideId.slice(0, 8)}:`,
            err instanceof Error ? err.message : err,
          );
        });

      await this.dispatchSideQuestionMessage(summary, sideId, trimmed);
    } catch (err) {
      this.db.deleteHubSideQuestion(threadId, sideId);
      await this.client.deleteCascadeTrajectory(sideId).catch(() => undefined);
      throw err;
    }

    return {
      sideId,
      title,
      status: "running",
      messages: [
        {
          id: "sq-u-0",
          role: "user",
          text: trimmed,
          thinking: null,
          createdAt: new Date().toISOString(),
        },
      ],
    };
  }

  private async dispatchSideQuestionMessage(
    summary: ThreadSummary,
    sideId: string,
    text: string,
  ): Promise<void> {
    await this.refreshModelCatalog(false).catch(() => undefined);
    const planModel = this.translator.resolvePlanModel(
      summary.modelId ?? this.resolveDefaultModelForChannel(summary.channelId),
      summary.thinkingLevel,
    );
    const cpSettings = loadHubControlPlaneSettings(this.db);
    const plannerConfig = applyControlPlaneToPlannerConfig(
      {
        ...(planModel ? { planModel } : {}),
        conversational: { plannerMode: "CONVERSATIONAL_PLANNER_MODE_DEFAULT", agenticMode: false },
      },
      cpSettings,
    );
    await this.client.sendUserCascadeMessage({
      cascadeId: sideId,
      items: [{ text }],
      clientMessageId: crypto.randomUUID(),
      cascadeConfig: { plannerConfig },
    });
  }

  private requireOwnedSideQuestion(threadId: string, sideId: string): string {
    const cleanSideId = sideId.trim();
    if (!cleanSideId) {
      throw new Error("侧聊会话不存在");
    }
    const owned = this.db.listHubSideQuestions(threadId).some((sq) => sq.sideId === cleanSideId);
    if (!owned) {
      throw new Error("侧聊会话不存在或不属于当前主会话");
    }
    return cleanSideId;
  }

  async sendHubSideQuestionMessage(
    threadId: string,
    sideId: string,
    text: string,
  ): Promise<{
    readonly sideId: string;
    readonly status: "running" | "idle" | "error";
    readonly messages: ReadonlyArray<{
      readonly id: string;
      readonly role: "user" | "assistant";
      readonly text: string;
      readonly thinking: string | null;
      readonly createdAt: string | null;
    }>;
  }> {
    const summary = this.requireHubSummary(threadId);
    const ownedSideId = this.requireOwnedSideQuestion(threadId, sideId);
    const trimmed = text.trim();
    if (!trimmed) throw new Error("请输入追问内容");
    await this.dispatchSideQuestionMessage(summary, ownedSideId, trimmed);
    const raw = await this.client.getCascadeTrajectory(ownedSideId).catch((): Record<string, unknown> => ({}));
    const parsed = this.extractSideQuestionTurns(raw);
    const hasRecentMatchingUser = parsed.messages
      .slice(-2)
      .some((m) => m.role === "user" && m.text === trimmed);
    // Hub 轨迹落盘可能有短暂延迟；若刚发出的追问尚未出现在返回结果中，乐观补齐避免 UI 闪消。
    const messages = hasRecentMatchingUser
      ? parsed.messages
      : [
          ...parsed.messages,
          {
            id: `sq-u-pending-${Date.now()}`,
            role: "user" as const,
            text: trimmed,
            thinking: null,
            createdAt: new Date().toISOString(),
          },
        ];
    return { sideId, status: "running", messages };
  }

  async getHubSideQuestionDetail(
    threadId: string,
    sideId: string,
  ): Promise<{
    readonly sideId: string;
    readonly status: "running" | "idle" | "error";
    readonly messages: ReadonlyArray<{
      readonly id: string;
      readonly role: "user" | "assistant";
      readonly text: string;
      readonly thinking: string | null;
      readonly createdAt: string | null;
    }>;
  }> {
    this.requireHubSummary(threadId);
    const ownedSideId = this.requireOwnedSideQuestion(threadId, sideId);
    const raw = await this.client.getCascadeTrajectory(ownedSideId);
    const parsed = this.extractSideQuestionTurns(raw);
    return { sideId: ownedSideId, status: parsed.status, messages: parsed.messages };
  }

  async deleteHubSideQuestion(threadId: string, sideId: string): Promise<{ readonly ok: true }> {
    const summary = this.requireHubSummary(threadId);
    const ownedSideId = this.requireOwnedSideQuestion(threadId, sideId);
    this.db.deleteHubSideQuestion(threadId, ownedSideId);
    this.db.ignoreHubCascade(ownedSideId, "side_question", threadId);
    await this.client
      .updateConversationAnnotations({
        cascadeId: summary.agySessionId,
        cascadeIds: [summary.agySessionId],
        annotations: { removeSideQuestionCascadeId: ownedSideId },
        mergeAnnotations: true,
      })
      .catch((err) => {
        console.warn(
          `[AgyHubSessionManager] 删除侧聊 annotation 失败 side=${ownedSideId.slice(0, 8)}:`,
          err instanceof Error ? err.message : err,
        );
      });
    await this.client.deleteCascadeTrajectory(ownedSideId).catch((err) => {
      console.warn(
        `[AgyHubSessionManager] 删除侧聊轨迹失败 side=${ownedSideId.slice(0, 8)}:`,
        err instanceof Error ? err.message : err,
      );
    });
    return { ok: true };
  }

  async getHubChapterTitles(threadId: string): Promise<{
    readonly hubConnected: boolean;
    readonly chapters: ReadonlyArray<{
      readonly index: number;
      readonly title: string;
      readonly startStepIndex: number;
      readonly endStepIndex: number;
      readonly messageId: string | null;
      readonly preview: string;
    }>;
  }> {
    const summary = this.db.getThreadSummary(threadId);
    const messages = this.db.listMessages(threadId);
    const userMsgs = messages
      .map((m, idx) => ({ m, idx }))
      .filter(({ m }) => m.role === "user" && m.text.trim().length > 0);
    if (userMsgs.length === 0) {
      return { hubConnected: Boolean(summary?.agySessionId), chapters: [] };
    }

    // Map user messages to real Hub trajectory step ranges when available (fallback to DB indices).
    let hubTitles: string[] = [];
    let hubConnected = false;
    let ranges = userMsgs.map((entry, i) => {
      const nextIdx = i + 1 < userMsgs.length ? userMsgs[i + 1]!.idx : messages.length;
      return { startStepIndex: entry.idx, endStepIndex: Math.max(entry.idx + 1, nextIdx) };
    });

    if (summary?.agySessionId && this.isHubChannelId(summary.channelId)) {
      hubConnected = await this.client.checkHealth().catch(() => false);
      if (hubConnected) {
        const sub = this.getOrCreateSubscription(summary.agySessionId, threadId);
        await this.ensureHubReducerLoaded(sub, summary.agySessionId).catch(() => undefined);
        const proj = this.projectTurnsForThread(sub.reducer, threadId, summary.agySessionId);
        const stepByMsgId = new Map<string, number>();
        for (const d of proj.settledMessages) {
          if (d.role === "user" && d.hubStepIndex !== undefined) {
            stepByMsgId.set(d.id, d.hubStepIndex);
          }
        }
        const totalHubSteps = Math.max(sub.reducer.totalSteps, 1);
        const hubStarts = userMsgs.map((entry) => {
          const fromProj = stepByMsgId.get(entry.m.id);
          if (fromProj !== undefined) return fromProj;
          const m = /:hub-u:(\d+)$/.exec(entry.m.id);
          return m ? Number(m[1]) : null;
        });
        if (hubStarts.some((s) => s !== null)) {
          ranges = hubStarts.map((start, i) => {
            const safeStart = start ?? (i > 0 ? (hubStarts[i - 1] ?? 0) + 1 : 0);
            let nextStart = totalHubSteps;
            for (let j = i + 1; j < hubStarts.length; j += 1) {
              if (hubStarts[j] !== null) {
                nextStart = hubStarts[j]!;
                break;
              }
            }
            return {
              startStepIndex: safeStart,
              endStepIndex: Math.max(safeStart + 1, nextStart),
            };
          });
        }
        const res = await this.client
          .getChapterTitles({ cascadeId: summary.agySessionId, ranges })
          .catch((): Record<string, unknown> => ({}));
        const rawTitles = Array.isArray(res.titles)
          ? res.titles
          : Array.isArray(res.chapterTitles)
            ? res.chapterTitles
            : [];
        hubTitles = rawTitles.map((t) =>
          typeof t === "string" ? t.trim() : asStr(asObj(t)?.title) ?? "",
        );
      }
    }

    const chapters = userMsgs.map((entry, i) => {
      const fallback = entry.m.text.replace(/\s+/g, " ").trim().slice(0, 46);
      return {
        index: i + 1,
        title: hubTitles[i] && hubTitles[i]!.length > 0 ? hubTitles[i]! : fallback,
        startStepIndex: ranges[i]!.startStepIndex,
        endStepIndex: ranges[i]!.endStepIndex,
        messageId: entry.m.id,
        preview: fallback,
      };
    });
    return { hubConnected, chapters };
  }

  async getHubArtifactSnapshots(threadId: string): Promise<{
    readonly hubConnected: boolean;
    readonly snapshots: ReadonlyArray<{
      readonly id: string;
      readonly uri: string;
      readonly name: string;
      readonly stepIndex: number | null;
      readonly updatedAt: string | null;
      readonly contentPreview: string | null;
    }>;
  }> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary?.agySessionId || !this.isHubChannelId(summary.channelId)) {
      return { hubConnected: false, snapshots: [] };
    }
    if (!(await this.client.checkHealth().catch(() => false))) {
      return { hubConnected: false, snapshots: [] };
    }
    const raw = await this.client
      .getArtifactSnapshots({ cascadeId: summary.agySessionId })
      .catch((): Record<string, unknown> => ({}));
    const list = Array.isArray(raw.snapshots)
      ? raw.snapshots
      : Array.isArray(raw.artifactSnapshots)
        ? raw.artifactSnapshots
        : [];
    const fallbackCached =
      list.length === 0 ? (this.subscriptions.get(summary.agySessionId)?.reducer.artifactSnapshots ?? []) : [];
    const sourceList: readonly unknown[] = list.length > 0 ? list : fallbackCached;
    const snapshots = sourceList
      .map((entry, idx) => {
        const o = asObj(entry);
        if (!o) return null;
        const uri =
          asStr(o.artifactAbsoluteUri) ??
          asStr(o.uri) ??
          asStr(o.fileUri) ??
          asStr(o.path) ??
          "";
        const name =
          asStr(o.artifactName) ??
          asStr(o.name) ??
          asStr(o.title) ??
          (uri ? uri.split("/").pop() ?? uri : `快照 #${idx + 1}`);
        const stepIdx = typeof o.stepIndex === "number" ? o.stepIndex : null;
        const content = asStr(o.content) ?? asStr(o.text);
        return {
          id: asStr(o.id) ?? `${uri || name}-${stepIdx ?? idx}`,
          uri,
          name,
          stepIndex: stepIdx,
          updatedAt: asStr(o.lastEdited) ?? asStr(o.updatedAt) ?? asStr(o.timestamp),
          contentPreview: content ? content.slice(0, 600) : null,
        };
      })
      .filter((x): x is NonNullable<typeof x> => Boolean(x));
    return { hubConnected: true, snapshots };
  }

  async discardHubFileChanges(
    threadId: string,
    filePaths: readonly string[],
  ): Promise<{ readonly ok: true; readonly discardedCount: number }> {
    const summary = this.requireHubSummary(threadId);
    const cleanPaths = filePaths.map((p) => p.trim()).filter(Boolean);
    if (cleanPaths.length === 0) throw new Error("请指定要放弃修改的文件");
    const root = summary.worktreePath ?? summary.cwd;
    const workspaceUri = pathToFileURL(root).href;
    const uris = cleanPaths.map((p) =>
      p.startsWith("file://")
        ? p
        : pathToFileURL(path.isAbsolute(p) ? p : path.resolve(root, p)).href,
    );
    await this.client.discardFileChanges({ workspaceUri, uris });
    return { ok: true, discardedCount: uris.length };
  }

  setTodos(threadId: string, todos: readonly TodoItem[]): void {
    this.db.setTodos(threadId, todos);
    this.bus.broadcastThread(threadId, { type: "todos.updated", payload: { threadId, todos } });
  }
}

function formatArtifactPreview(text: string): string | null {
  const flat = text
    .replace(/<!--apsis-artifact:\s*art_[a-zA-Z0-9_-]+\s*-->/g, " [页面产物] ")
    .replace(/```[\s\S]*?```/g, " [代码] ")
    .replace(/\s+/g, " ")
    .trim();
  if (!flat) return null;
  return flat.length > 140 ? `${flat.slice(0, 139)}…` : flat;
}

function fingerprintDraft(d: ProjectedMessageDraft): string {
  return JSON.stringify([d.text, d.thinking, d.toolCalls.length, d.toolCalls.map((t) => [t.toolCallId, t.status, t.resultText?.length ?? 0, t.argsSummary]), d.usage]);
}

function fingerprintMessage(m: ThreadMessage): string {
  return JSON.stringify([m.text, m.thinking, m.toolCalls.length, m.toolCalls.map((t) => [t.toolCallId, t.status, t.resultText?.length ?? 0, t.argsSummary]), m.usage]);
}

