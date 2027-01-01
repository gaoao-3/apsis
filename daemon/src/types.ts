export type ThreadStatus = "idle" | "running" | "waiting" | "error" | "interrupted";

/** 会话由哪套引擎驱动：pi / agy / claude（Claude Code CLI） / codex（OpenAI Codex CLI）。 */
export type ThreadEngine = "pi" | "agy" | "claude" | "codex";


/** Agent 渠道驱动类型。 */
export type ChannelDriverId = "pi" | "agy" | "claude" | "codex";

export interface ChannelConfig {
  readonly binPath?: string | null;
  readonly extraArgs?: readonly string[];
  readonly env?: Readonly<Record<string, string>>;
  readonly defaultProvider?: string | null;
  readonly defaultModelId?: string | null;
  readonly defaultThinkingLevel?: ThinkingLevel | null;
  readonly defaultMode?: string | null;
  readonly defaultPermission?: "follow" | "auto" | "ask" | null;
  readonly defaultAccountId?: string | null;
  /** agy 渠道专用传输方式：默认 "acp"（隔离 ACP 子进程），"hub" 表示直连本地 `agy --hub` 常驻服务。 */
  readonly transport?: "acp" | "hub";
}

export interface ChannelCapabilities {
  readonly streaming: boolean;
  readonly steering: boolean;
  readonly compact: boolean;
  readonly multiAccount: boolean;
  readonly apiProviders: boolean;
  readonly modes: boolean;
  readonly permissions: boolean;
}

export interface ChannelProbeResult {
  readonly available: boolean;
  readonly binPath: string;
  readonly version: string | null;
  readonly latencyMs: number;
  readonly checkedAt: string;
  readonly detail: string | null;
  readonly error: string | null;
}

export interface ChannelRecord {
  readonly id: string;
  readonly driver: ChannelDriverId;
  readonly name: string;
  readonly description: string;
  readonly enabled: boolean;
  readonly isDefault: boolean;
  readonly isBuiltin: boolean;
  readonly sortOrder: number;
  readonly config: ChannelConfig;
  readonly capabilities: ChannelCapabilities;
  readonly lastProbe: ChannelProbeResult | null;
  readonly createdAt: string;
  readonly updatedAt: string;
}

export interface PiModelEntry {
  readonly id: string;
  readonly name?: string;
  readonly reasoning?: boolean;
  readonly input?: readonly string[];
  readonly contextWindow?: number;
  readonly maxTokens?: number;
}

export interface PiModelProviderSummary {
  readonly id: string;
  readonly api: string;
  readonly baseUrl: string;
  readonly hasApiKey: boolean;
  readonly apiKeyPreview: string | null;
  readonly authHeader?: boolean;
  readonly headers?: Readonly<Record<string, string>>;
  readonly models: readonly PiModelEntry[];
  readonly authStatus: "api_key" | "oauth" | "both" | "missing";
}

export interface PiModelProviderTestResult {
  readonly ok: boolean;
  readonly statusCode: number | null;
  readonly latencyMs: number;
  readonly discoveredModels: readonly PiModelEntry[];
  readonly error: string | null;
}

export type ThinkingLevel = "off" | "minimal" | "low" | "medium" | "high" | "xhigh" | "max";

export interface ProjectRecord {
  readonly id: string;
  readonly name: string;
  readonly rootPath: string;
  readonly defaultProvider: string | null;
  readonly defaultModelId: string | null;
  /** 宿主机在项目根目录下探测到可用 Favicon / App 图标时为 true（Wave P1-B）。 */
  readonly hasFavicon?: boolean;
  readonly createdAt: string;
  readonly updatedAt: string;
}

export interface ThreadAutoResumeState {
  readonly reason: "usage_limit" | "manual";
  readonly sourceError: string;
  readonly resetAt: string | null;
  readonly resumeAt: string | null;
  readonly prompt: string;
  readonly armed: boolean;
  readonly updatedAt: string;
}

export interface ContextBreakdownCategory {
  readonly id: string;
  readonly label: string;
  readonly tokens: number;
}

export interface ContextStats {
  readonly contextTokens: number;
  readonly contextWindow: number;
  readonly contextPercent: number;
  readonly turnInputTokens: number;
  readonly turnCachedTokens: number;
  readonly turnCacheHitRate: number;
  readonly totalInputTokens: number;
  readonly totalCachedTokens: number;
  readonly totalOutputTokens: number;
  readonly cumulativeCacheHitRate: number;
  readonly totalCostUsd: number;
  /** 窗口容量来源：runtime=引擎实测，catalog=模型目录声明，inferred=模型族推断，unknown=未知兜底。 */
  readonly contextWindowSource?: "runtime" | "catalog" | "inferred" | "unknown";
  readonly turnCacheWriteTokens?: number;
  readonly turnThinkingTokens?: number;
  readonly turnResponseTokens?: number;
  readonly totalCacheWriteTokens?: number;
  readonly totalThinkingTokens?: number;
  /** 最近一次模型请求完成时刻（ISO-8601），用于前端计算提示词缓存保鲜倒计时。 */
  readonly lastRequestAt?: string | null;
  /** 提示词缓存有效窗口（毫秒），默认 5 分钟。 */
  readonly cacheTtlMs?: number;
  readonly lastTurnSpeedTps?: number | null;
  readonly lastTurnTtftMs?: number | null;
  readonly breakdownSource?: "measured" | "estimated" | null;
  readonly breakdown?: readonly ContextBreakdownCategory[];
}

export interface TodoItem {
  readonly id: number;
  readonly subject: string;
  readonly description: string;
  readonly activeForm: string;
  readonly status: "pending" | "in_progress" | "completed" | "skipped" | "failed";
}

export interface PendingUiFormOption {
  readonly value: string;
  readonly label: string;
}

export interface PendingUiFormField {
  readonly id: string;
  readonly label: string;
  readonly description?: string | null;
  readonly kind: "single" | "multi" | "text" | "boolean";
  readonly required: boolean;
  readonly options: readonly PendingUiFormOption[];
  readonly allowOther?: boolean;
  readonly defaultValue?: string | readonly string[] | boolean | null;
}

/** agy 1.5.25+ `session/request_permission` 附带的自动审查升级元数据。 */
export interface PendingUiAutoReview {
  readonly decision: "approved" | "escalated" | string;
  readonly mode: string;
  readonly trigger?: string | null;
  /** 服务端本地化的中文升级触发原因，方便端上审批卡片与通知直接展示。 */
  readonly reason?: string | null;
}

export interface PendingUiRequest {
  readonly id: string;
  readonly threadId: string;
  readonly method: "select" | "confirm" | "input" | "editor" | "form";
  readonly title: string;
  readonly message: string | null;
  readonly options: readonly string[];
  readonly fields?: readonly PendingUiFormField[];
  readonly autoReview?: PendingUiAutoReview | null;
  readonly placeholder: string | null;
  readonly prefill: string | null;
  readonly createdAt: string;
}

export interface ToolCallRecord {
  readonly toolCallId: string;
  readonly toolName: string;
  readonly argsSummary: string;
  readonly argsJson: string;
  readonly status: "running" | "completed" | "error";
  readonly resultText: string | null;
  readonly durationMs: number | null;
  /** agy 子代理 / 蜂群 / 后台任务的可选元数据；普通工具调用为 null。 */
  readonly taskKind?: "subagent" | "background" | "swarm" | null;
  readonly taskId?: string | null;
  readonly taskAction?: string | null;
  readonly taskLabel?: string | null;
  /** 一次 invoke_subagent 可能批量派出多个子会话，这里记录全部子会话 conversationId。 */
  readonly subagentIds?: readonly string[];
  /**
   * agy 的 `run_command` 带 `BypassSandbox: true` 时表示这条命令绕过终端沙盒、在宿主机执行。
   * 属于"沙盒被突破"的事实，界面必须标出来，不能混进普通工具调用。
   */
  readonly bypassedSandbox?: boolean;
}

export interface AttachmentRef {
  readonly id: string;
  readonly name: string;
  readonly mimeType: string;
  readonly sizeBytes: number;
  readonly path: string;
}

export interface ThreadMessage {
  readonly id: string;
  readonly threadId: string;
  readonly role: "user" | "assistant" | "system";
  readonly text: string;
  readonly thinking: string | null;
  readonly toolCalls: readonly ToolCallRecord[];
  readonly attachments: readonly AttachmentRef[];
  readonly usage: {
    readonly inputTokens: number;
    readonly cachedTokens: number;
    readonly outputTokens: number;
    readonly cacheWriteTokens?: number;
    readonly thinkingTokens?: number;
    readonly responseTokens?: number;
    readonly speedTps?: number | null;
    readonly ttftMs?: number | null;
    readonly costUsd: number;
  } | null;
  readonly createdAt: string;
  /** 可选：ACP 原生消息/步骤 ID（agy `agent_message_chunk` / `agent_thought_chunk` 的 `messageId`），供轮次级 `session/fork` 使用。 */
  readonly acpMessageId?: string | null;
}

export interface ThreadPrBadge {
  readonly number: number;
  readonly state: string;
  readonly isDraft: boolean;
  readonly checksState: "success" | "failure" | "pending" | "none";
  readonly url?: string | null;
}

export interface ThreadSwarmSummary {
  readonly title: string;
  readonly active: boolean;
  readonly workingCount: number;
  readonly waitingCount: number;
  readonly errorCount: number;
  readonly totalCount: number;
  readonly totalWorkers: number;
  readonly updatedAtMs: number | null;
  readonly coordinatorConvId?: string | null;
  readonly stoppedCount?: number;
  readonly stuckCount?: number;
  readonly quotaCount?: number;
  readonly stallAlert?: boolean;
  readonly quotaAlert?: boolean;
  readonly needsYou?: boolean;
  readonly closed?: boolean;
  readonly attentionCount?: number;
  readonly headSeq?: number;
  readonly activeWorkers?: readonly string[];
  readonly headline?: string | null;
}

export interface ThreadSummary {
  readonly id: string;
  readonly projectId: string | null;
  readonly projectName: string | null;
  readonly title: string;
  readonly cwd: string;
  readonly worktreePath: string | null;
  readonly branch: string | null;
  readonly status: ThreadStatus;
  readonly isCompacting: boolean;
  readonly engine: ThreadEngine;
  /** 关联的渠道 ID（如内置 `pi` / `agy` 或自定义渠道档案）。 */
  readonly channelId: string | null;
  readonly agySessionId: string | null;
  readonly harnessSessionId?: string | null;
  readonly agyAccount: string | null;
  /** agy 的会话模式：default / accept-edits / plan。 */
  readonly agyMode: string | null;
  /** 权限策略：follow（跟随全局）/ auto（全放行）/ ask（全部询问）。 */
  readonly agyPermission: "follow" | "auto" | "ask";
  readonly provider: string | null;
  readonly modelId: string | null;
  readonly thinkingLevel: ThinkingLevel;
  readonly lastError: string | null;
  readonly latestAssistantPreview: string | null;
  readonly pendingRequest: PendingUiRequest | null;
  readonly todoSummary: {
    readonly total: number;
    readonly completed: number;
    readonly skipped?: number;
    readonly failed?: number;
    readonly activeSubject: string | null;
  };
  readonly contextPercent: number;
  readonly cacheHitRate: number;
  readonly pinnedAt: string | null;
  readonly archivedAt: string | null;
  /** 稍后提醒截止时间戳（ISO-8601），未延后或已唤醒时为 null（Wave P1-B）。 */
  readonly snoozedUntil?: string | null;
  /** 429 / 配额限流后的到点自动续跑候选或武装状态（Wave P1-B）。 */
  readonly autoResume?: ThreadAutoResumeState | null;
  /** 与当前分支关联的 PR 轻徽标（Wave P2-B，来自内存 PR 缓存懒水合）。 */
  readonly prBadge?: ThreadPrBadge | null;
  /** 关联 Swarm 蜂群实时摘要（当 coordinator 处于 IDLE 但 worker 仍在运行中时用于保持会话活跃态）。 */
  readonly swarmSummary?: ThreadSwarmSummary | null;
  /** 最近一次进入 running 状态的时间戳（ISO-8601），非 running 时为 null。 */
  readonly runningStartedAt?: string | null;
  /** 分叉来源会话 ID（非分叉会话为 null）。 */
  readonly parentThreadId?: string | null;
  /** 分叉截断节点消息 ID（全量分叉或非分叉会话为 null）。 */
  readonly forkedFromMessageId?: string | null;
  readonly updatedAt: string;
  readonly createdAt: string;
}

export interface ModelDescriptor {
  readonly provider: string;
  readonly id: string;
  readonly name: string;
  readonly reasoning: boolean;
  readonly supportsImage: boolean;
  readonly contextWindow: number;
  readonly maxTokens: number;
}

export interface SlashCommandDescriptor {
  readonly name: string;
  readonly description: string;
  readonly source: string;
}

export interface LiveStreamState {
  readonly activeMessageId: string | null;
  readonly text: string;
  readonly thinking: string;
  readonly toolCalls: readonly ToolCallRecord[];
}

export interface ThreadDetail {
  readonly thread: ThreadSummary;
  readonly messages: readonly ThreadMessage[];
  readonly todos: readonly TodoItem[];
  readonly contextStats: ContextStats;
  readonly liveStream: LiveStreamState | null;
  readonly availableThinkingLevels: readonly ThinkingLevel[];
  readonly sseSeq?: number;
  /** true 表示服务端只返回了最近一页消息，还有更早的历史需要按游标翻页。 */
  readonly hasMoreHistory?: boolean;
  /** 该会话的消息总数（用于「加载更早的 N 条」文案）。 */
  readonly totalMessages?: number;
}

export type ArtifactKind = "html" | "markdown" | "svg" | "mermaid";

export interface ArtifactVersionMeta {
  readonly version: number;
  readonly note: string | null;
  readonly sizeBytes: number;
  readonly createdAt: string;
}

export interface ArtifactSummary {
  readonly id: string;
  readonly title: string;
  readonly kind: ArtifactKind;
  readonly threadId: string | null;
  readonly workspaceCwd: string | null;
  readonly currentVersion: number;
  readonly latestNote: string | null;
  readonly sizeBytes: number;
  readonly createdAt: string;
  readonly updatedAt: string;
}

export interface ArtifactDetail extends ArtifactSummary {
  readonly version: number;
  readonly content: string;
  readonly note: string | null;
  readonly versions: readonly ArtifactVersionMeta[];
}

export type TurnCheckpointKind = "turn" | "manual" | "safety";

export interface TurnCheckpointRecord {
  readonly id: string;
  readonly threadId: string;
  readonly messageId: string | null;
  readonly seq: number;
  readonly label: string;
  readonly kind: TurnCheckpointKind;
  readonly treeSha: string;
  readonly baseHead: string | null;
  readonly branch: string | null;
  readonly fileCount: number;
  readonly createdAt: string;
}

export interface CheckpointDiffSummary {
  readonly checkpointId: string;
  readonly treeSha: string;
  readonly filesChanged: number;
  readonly insertions: number;
  readonly deletions: number;
  readonly statText: string;
  readonly diffPreview: string;
}

export interface QueuedMessageRecord {
  readonly id: string;
  readonly threadId: string;
  readonly text: string;
  readonly mode: "auto" | "steer" | "follow_up";
  readonly attachmentIds: readonly string[];
  readonly position: number;
  readonly createdAt: string;
}

export type DoctorCheckStatus = "ok" | "warn" | "error";

export type DoctorCheckCategory = "engine" | "toolchain" | "runtime" | "network";

export interface DoctorCheckItem {
  readonly id: string;
  readonly category: DoctorCheckCategory;
  readonly name: string;
  readonly status: DoctorCheckStatus;
  readonly summary: string;
  readonly detail: string | null;
  readonly version: string | null;
  readonly path: string | null;
  readonly fixCommand: string | null;
}

export interface DoctorReport {
  readonly checkedAt: string;
  readonly overallStatus: DoctorCheckStatus;
  readonly okCount: number;
  readonly warnCount: number;
  readonly errorCount: number;
  readonly checks: readonly DoctorCheckItem[];
}

export type ProjectActionSource = "custom" | "npm" | "script" | "make" | "gradle" | "toolchain";

export interface ProjectActionItem {
  readonly id: string;
  readonly label: string;
  readonly command: string;
  readonly source: ProjectActionSource;
  readonly description: string | null;
}

export interface GitStashEntry {
  readonly ref: string;
  readonly summary: string;
  readonly relativeTime: string;
}

export type WorktreeSubmodulePolicy = "inherit" | "recursive" | "top-level" | "skip";

export type WorktreeBranchNamingStrategy = "static" | "semantic" | "custom";

export interface WorktreeSetupScriptResult {
  readonly ran: boolean;
  readonly ok: boolean;
  readonly command: string;
  readonly output?: string;
  readonly error?: string;
}

export interface WorktreeOperationMeta {
  readonly startedFromOrigin: boolean;
  readonly resolvedBaseRef: string;
  readonly submodulesStatus: "not_needed" | "initialized" | "skipped" | "failed";
  readonly submodulesWarning?: string;
  readonly setupScript?: WorktreeSetupScriptResult;
  readonly transferredChanges: boolean;
  readonly transferWarning?: string;
}

export interface GitWorktreeItem {
  readonly path: string;
  readonly head: string;
  readonly branch: string | null;
  readonly isMain: boolean;
  readonly isBare: boolean;
  readonly isDetached: boolean;
  readonly isCurrent: boolean;
  readonly isManaged: boolean;
  readonly dirtyCount: number;
  readonly locked: boolean;
  readonly prunable: boolean;
  readonly threadId: string | null;
  readonly threadTitle: string | null;
  readonly linkedThreadCount: number;
}

export interface ProjectWorktreeOptionsResponse {
  readonly isRepo: boolean;
  readonly mainRoot: string | null;
  readonly currentBranch: string | null;
  readonly branches: readonly string[];
  readonly worktrees: readonly GitWorktreeItem[];
  readonly hasSetupScript: boolean;
  readonly setupScriptPreview: string | null;
  readonly repoSubmodulePolicy: WorktreeSubmodulePolicy | null;
}

export type ThreadTitleNamingMode = "smart" | "model" | "manual";

export interface ThreadTitleNamingSettings {
  readonly mode: ThreadTitleNamingMode;
  readonly channelId?: string | null;
  readonly provider: string | null;
  readonly modelId: string | null;
  readonly customPrompt: string | null;
}

export type ThreadTitleCandidateSource =
  | "pi-provider"
  | "pi-catalog"
  | "agy"
  | "claude-cli"
  | "codex-cli";

export interface ThreadTitleCandidateModel {
  readonly provider: string;
  readonly modelId: string;
  readonly name: string;
  readonly source: ThreadTitleCandidateSource;
  readonly channelId?: string | null;
  readonly agentLabel?: string | null;
  readonly recommended?: boolean;
}

export interface ThreadTitleSummarizeResult {
  readonly title: string;
  readonly source: "model" | "smart";
  readonly modelUsed: string | null;
  readonly fallbackReason?: string | null;
}
