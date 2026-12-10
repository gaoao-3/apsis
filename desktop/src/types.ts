export type ThreadStatus = "idle" | "running" | "waiting" | "error" | "interrupted";
export type ThreadEngine = "pi" | "agy" | "claude" | "codex";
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
  readonly status: "pending" | "in_progress" | "completed";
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

export interface PendingUiAutoReview {
  readonly decision: string;
  readonly mode: string;
  readonly trigger?: string | null;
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
  readonly taskKind?: "subagent" | "background" | null;
  readonly taskId?: string | null;
  readonly taskAction?: string | null;
  readonly taskLabel?: string | null;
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
    readonly speedTps?: number | null;
    readonly ttftMs?: number | null;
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
  readonly channelId: string | null;
  readonly agySessionId: string | null;
  readonly agyAccount: string | null;
  readonly agyMode: string | null;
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
  readonly hasMoreHistory?: boolean;
  readonly totalMessages?: number;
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

export interface AgyAccountSummary {
  readonly id: string;
  readonly label?: string;
  readonly email?: string | null;
  readonly plan?: string | null;
  readonly status?: string;
}

export interface ChannelRecord {
  readonly id: string;
  readonly driver: ThreadEngine;
  readonly name: string;
  readonly description: string;
  readonly enabled: boolean;
  readonly isDefault: boolean;
}

export interface BootstrapPayload {
  readonly environmentId: string;
  readonly hostname: string;
  readonly homeDir: string;
  readonly projects: readonly ProjectRecord[];
  readonly threads: readonly ThreadSummary[];
  readonly models: readonly ModelDescriptor[];
  readonly commands: readonly SlashCommandDescriptor[];
  readonly agyCommands?: readonly SlashCommandDescriptor[];
  readonly agyAccounts: readonly AgyAccountSummary[];
  readonly defaultAgyAccountId: string | null;
  readonly channels: readonly ChannelRecord[];
}

export interface GitFileChange {
  readonly path: string;
  readonly status: string;
  readonly staged: boolean;
  readonly unstaged: boolean;
  readonly insertions: number;
  readonly deletions: number;
}

export interface GitStatusReport {
  readonly isRepo: boolean;
  readonly repoRoot: string | null;
  readonly branch: string | null;
  readonly isWorktree: boolean;
  readonly ahead: number;
  readonly behind: number;
  readonly files: readonly GitFileChange[];
}

export interface GitDiffFile {
  readonly path: string;
  readonly status: "modified" | "added" | "deleted" | "renamed" | "untracked";
  readonly patch: string;
  readonly insertions: number;
  readonly deletions: number;
}

export interface FileEntry {
  readonly name: string;
  readonly relativePath: string;
  readonly kind: "directory" | "file";
  readonly sizeBytes: number;
}

export interface FilePreview {
  readonly relativePath: string;
  readonly name: string;
  readonly isBinary: boolean;
  readonly truncated: boolean;
  readonly sizeBytes: number;
  readonly content: string | null;
  readonly sha256?: string | null;
}

export interface CodeSearchMatch {
  readonly relativePath: string;
  readonly line: number;
  readonly column: number;
  readonly lineText: string;
  readonly matchText: string;
}

export interface TerminalSnapshot {
  readonly sessionId: string;
  readonly threadId: string;
  readonly cwd: string;
  readonly running: boolean;
  readonly exitCode: number | null;
  readonly cols: number;
  readonly rows: number;
  readonly buffer: string;
  readonly seq: number;
  readonly startedAt: string;
}

export interface HostProfile {
  readonly id: string;
  readonly name: string;
  readonly baseUrl: string;
  readonly accessToken: string;
  readonly hostname?: string;
  readonly environmentId?: string;
  readonly updatedAt: string;
}

export type ThemeMode = "dark" | "light" | "system";
export type ThemePaletteId = "apsis" | "washi" | "orbit";

export interface DesktopSettings {
  readonly themeMode: ThemeMode;
  readonly themePalette: ThemePaletteId;
  readonly notificationsEnabled: boolean;
  readonly sendOnEnter: boolean;
  readonly showArchivedThreads: boolean;
}

export interface DesktopBridgeHttpRequest {
  readonly url: string;
  readonly method?: string;
  readonly headers?: Record<string, string>;
  readonly body?: unknown;
  readonly timeoutMs?: number;
  readonly upload?: {
    readonly fieldName?: string;
    readonly filename: string;
    readonly mimeType: string;
    readonly base64: string;
  };
}

export interface DesktopBridgeHttpResponse {
  readonly ok: boolean;
  readonly status: number;
  readonly contentType?: string;
  readonly text?: string;
  readonly json?: unknown;
  readonly error?: string;
}

export interface ApsisDesktopBridge {
  readonly platform: string;
  request(payload: DesktopBridgeHttpRequest): Promise<DesktopBridgeHttpResponse>;
  notify(payload: { title: string; body: string; threadId?: string }): Promise<boolean>;
  setTitleBarTheme(theme: { color: string; symbolColor: string }): Promise<boolean>;
  openExternal(url: string): Promise<boolean>;
  getAppInfo(): Promise<{ version: string; platform: string; arch: string; electron: string }>;
  onDeepLink(cb: (url: string) => void): () => void;
  onOpenThread(cb: (threadId: string) => void): () => void;
}

declare global {
  interface Window {
    apsisDesktop?: ApsisDesktopBridge;
  }
}
