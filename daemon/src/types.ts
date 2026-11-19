export type ThreadStatus = "idle" | "running" | "waiting" | "error" | "interrupted";

/** 会话由哪套引擎驱动：pi（原引擎）或 agy（Antigravity CLI，ACP 协议）。 */
export type ThreadEngine = "pi" | "agy";

export type ThinkingLevel = "off" | "minimal" | "low" | "medium" | "high" | "xhigh" | "max";

export interface ProjectRecord {
  readonly id: string;
  readonly name: string;
  readonly rootPath: string;
  readonly defaultProvider: string | null;
  readonly defaultModelId: string | null;
  readonly createdAt: string;
  readonly updatedAt: string;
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
}

export interface TodoItem {
  readonly id: number;
  readonly subject: string;
  readonly description: string;
  readonly activeForm: string;
  readonly status: "pending" | "in_progress" | "completed";
}

export interface PendingUiRequest {
  readonly id: string;
  readonly threadId: string;
  readonly method: "select" | "confirm" | "input" | "editor";
  readonly title: string;
  readonly message: string | null;
  readonly options: readonly string[];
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
    readonly costUsd: number;
  } | null;
  readonly createdAt: string;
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
  readonly agySessionId: string | null;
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
    readonly activeSubject: string | null;
  };
  readonly contextPercent: number;
  readonly cacheHitRate: number;
  readonly pinnedAt: string | null;
  readonly archivedAt: string | null;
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
