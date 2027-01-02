export type ThreadStatus = "idle" | "running" | "waiting" | "error" | "interrupted";
export type ThreadEngine = "pi" | "agy" | "claude" | "codex";
export type ThinkingLevel = "off" | "minimal" | "low" | "medium" | "high" | "xhigh" | "max";

export interface ChannelProbeResult {
  available: boolean;
  binPath: string;
  version: string | null;
  latencyMs: number;
  checkedAt: string;
  detail: string | null;
  error: string | null;
}

export interface ChannelRecord {
  id: string;
  driver: ThreadEngine;
  name: string;
  description: string;
  enabled: boolean;
  isDefault: boolean;
  isBuiltin: boolean;
  sortOrder: number;
  config: {
    defaultProvider?: string | null;
    defaultModelId?: string | null;
    defaultThinkingLevel?: ThinkingLevel | null;
    defaultMode?: string | null;
    defaultPermission?: "follow" | "auto" | "ask" | null;
    transport?: "acp" | "hub";
  };
  capabilities: {
    streaming: boolean;
    steering: boolean;
    compact: boolean;
    multiAccount: boolean;
    apiProviders: boolean;
    modes: boolean;
    permissions: boolean;
  };
  lastProbe: ChannelProbeResult | null;
}

export interface ProjectRecord {
  id: string;
  name: string;
  rootPath: string;
  defaultProvider: string | null;
  defaultModelId: string | null;
  hasFavicon?: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface ContextStats {
  contextTokens: number;
  contextWindow: number;
  contextPercent: number;
  turnInputTokens: number;
  turnCachedTokens: number;
  turnCacheHitRate: number;
  totalInputTokens: number;
  totalCachedTokens: number;
  totalOutputTokens: number;
  cumulativeCacheHitRate: number;
  totalCostUsd: number;
  lastRequestAt?: string | null;
  cacheTtlMs?: number;
  lastTurnSpeedTps?: number | null;
  lastTurnTtftMs?: number | null;
}

export interface TodoItem {
  id: number;
  subject: string;
  description: string;
  activeForm: string;
  status: "pending" | "in_progress" | "completed" | "skipped" | "failed";
}

export interface PendingUiFormOption {
  value: string;
  label: string;
}

export interface PendingUiFormField {
  id: string;
  label: string;
  description?: string | null;
  kind: "single" | "multi" | "text" | "boolean";
  required: boolean;
  options: PendingUiFormOption[];
  allowOther?: boolean;
  defaultValue?: string | string[] | boolean | null;
}

export interface PendingUiRequest {
  id: string;
  threadId: string;
  method: "select" | "confirm" | "input" | "editor" | "form";
  title: string;
  message: string | null;
  options: string[];
  fields?: PendingUiFormField[];
  autoReview?: {
    decision: string;
    mode: string;
    trigger?: string | null;
    reason?: string | null;
  } | null;
  placeholder: string | null;
  prefill: string | null;
  createdAt: string;
}

export interface ToolCallRecord {
  toolCallId: string;
  toolName: string;
  argsSummary: string;
  argsJson: string;
  status: "running" | "completed" | "error";
  resultText: string | null;
  durationMs: number | null;
  taskKind?: "subagent" | "background" | "swarm" | null;
  taskId?: string | null;
  taskAction?: string | null;
  taskLabel?: string | null;
  subagentIds?: string[];
  bypassedSandbox?: boolean;
}

export interface SubagentSummary {
  childId: string;
  parentId: string;
  directParentId?: string;
  depth?: number;
  status: "running" | "completed" | "failed" | "killed" | "unknown";
  title: string | null;
  agentName: string | null;
  preview?: string | null;
  stepCount?: number;
  killed?: boolean;
  updatedAt?: string | null;
  hasTranscript?: boolean;
}

export interface SubagentStep {
  kind: "user" | "agent" | "thinking" | "tool";
  text: string;
  sender?: string;
  toolName?: string;
  toolArgs?: string;
  status?: "running" | "completed" | "error";
  truncated?: boolean;
}

export interface SubagentTranscript {
  childId: string;
  parentId: string;
  title?: string | null;
  agentName?: string | null;
  stepCount?: number;
  killed?: boolean;
  updatedAt?: string | null;
  status: "running" | "completed" | "failed" | "killed" | "unknown";
  telemetry?: {
    model?: string | null;
    inputTokens?: number;
    outputTokens?: number;
    cacheReadTokens?: number;
    durationMs?: number | null;
  };
  hasTruncatedSteps?: boolean;
  fullLoaded?: boolean;
  steps: SubagentStep[];
}

export interface AttachmentRef {
  id: string;
  name: string;
  mimeType: string;
  sizeBytes: number;
  path: string;
}

export interface ThreadMessage {
  id: string;
  threadId: string;
  role: "user" | "assistant" | "system";
  text: string;
  thinking: string | null;
  toolCalls: ToolCallRecord[];
  attachments: AttachmentRef[];
  usage: {
    inputTokens: number;
    cachedTokens: number;
    outputTokens: number;
    costUsd: number;
    speedTps?: number | null;
    ttftMs?: number | null;
  } | null;
  createdAt: string;
}

export interface ThreadPrBadge {
  number: number;
  state: string;
  isDraft: boolean;
  checksState: "success" | "failure" | "pending" | "none";
  url?: string | null;
}

export interface ThreadSwarmSummary {
  title: string;
  active: boolean;
  workingCount: number;
  waitingCount: number;
  errorCount: number;
  totalCount: number;
  totalWorkers?: number;
  updatedAtMs: number | null;
  coordinatorConvId?: string | null;
  stoppedCount?: number;
  stuckCount?: number;
  quotaCount?: number;
  stallAlert?: boolean;
  quotaAlert?: boolean;
  needsYou?: boolean;
  closed?: boolean;
  attentionCount?: number;
  headSeq?: number;
  activeWorkers?: string[];
  headline?: string | null;
}

export interface ThreadSummary {
  id: string;
  projectId: string | null;
  projectName: string | null;
  title: string;
  cwd: string;
  worktreePath: string | null;
  branch: string | null;
  status: ThreadStatus;
  isCompacting: boolean;
  engine: ThreadEngine;
  channelId: string | null;
  agySessionId: string | null;
  agyAccount: string | null;
  agyMode: string | null;
  agyPermission: "follow" | "auto" | "ask";
  provider: string | null;
  modelId: string | null;
  thinkingLevel: ThinkingLevel;
  lastError: string | null;
  latestAssistantPreview: string | null;
  pendingRequest: PendingUiRequest | null;
  todoSummary: {
    total: number;
    completed: number;
    skipped?: number;
    failed?: number;
    activeSubject: string | null;
  };
  contextPercent: number;
  cacheHitRate: number;
  pinnedAt: string | null;
  archivedAt: string | null;
  prBadge?: ThreadPrBadge | null;
  swarmSummary?: ThreadSwarmSummary | null;
  runningStartedAt?: string | null;
  updatedAt: string;
  createdAt: string;
}

export interface LiveStreamState {
  activeMessageId: string | null;
  text: string;
  thinking: string;
  toolCalls: ToolCallRecord[];
}

export interface ThreadDetail {
  thread: ThreadSummary;
  messages: ThreadMessage[];
  todos: TodoItem[];
  contextStats: ContextStats;
  liveStream: LiveStreamState | null;
  availableThinkingLevels: ThinkingLevel[];
  hasMoreHistory?: boolean;
  totalMessages?: number;
}

export interface ModelDescriptor {
  provider: string;
  id: string;
  name: string;
  reasoning: boolean;
  supportsImage: boolean;
  contextWindow: number;
  maxTokens: number;
}

export interface SlashCommandDescriptor {
  name: string;
  description: string;
  source: string;
}

export interface AgyAccountInfo {
  id: string;
  email: string;
  label?: string | null;
  enabled?: boolean;
  isDefault?: boolean;
  healthStatus?: string;
}

export interface BootstrapResponse {
  environmentId: string;
  hostname: string;
  homeDir: string;
  projects: ProjectRecord[];
  threads: ThreadSummary[];
  models: ModelDescriptor[];
  commands: SlashCommandDescriptor[];
  agyCommands: SlashCommandDescriptor[];
  agyAccounts: AgyAccountInfo[];
  channels: ChannelRecord[];
  harnessModels?: Record<string, ModelDescriptor[]>;
}

export interface QueuedMessageRecord {
  id: string;
  threadId: string;
  text: string;
  mode: "auto" | "steer" | "follow_up";
  attachmentIds: string[];
  position: number;
  createdAt: string;
}

export interface FileEntry {
  name: string;
  relativePath: string;
  kind: "directory" | "file";
  sizeBytes: number;
}

export interface FilePreview {
  relativePath: string;
  name: string;
  isBinary: boolean;
  truncated: boolean;
  sizeBytes: number;
  content: string | null;
  sha256?: string | null;
}

export interface CodeSearchMatch {
  relativePath: string;
  line: number;
  column: number;
  lineText: string;
  matchText: string;
}

export interface GitFileChange {
  path: string;
  status: string;
  staged: boolean;
  unstaged: boolean;
  insertions: number;
  deletions: number;
}

export interface GitStatusReport {
  isRepo: boolean;
  repoRoot: string | null;
  branch: string | null;
  isWorktree: boolean;
  ahead: number;
  behind: number;
  files: GitFileChange[];
}

export interface GitDiffFile {
  path: string;
  status: "modified" | "added" | "deleted" | "renamed" | "untracked";
  patch: string;
  insertions: number;
  deletions: number;
}

export interface GitCommitSummary {
  hash: string;
  shortHash: string;
  subject: string;
  body: string;
  authorName: string;
  authoredAt: string;
  refs: string[];
  filesChanged: number;
  additions: number;
  deletions: number;
}

export interface GitCommitDiffResponse {
  commit: GitCommitSummary;
  files: GitDiffFile[];
}

export interface GitStashEntry {
  ref: string;
  summary: string;
  relativeTime: string;
}

export interface GitWorktreeItem {
  path: string;
  head: string;
  branch: string | null;
  isMain: boolean;
  isBare: boolean;
  isDetached: boolean;
  isCurrent: boolean;
  isManaged: boolean;
  dirtyCount: number;
  locked: boolean;
  prunable: boolean;
  threadId: string | null;
  threadTitle: string | null;
  linkedThreadCount: number;
}

export interface GitWorktreesResponse {
  isRepo: boolean;
  mainRoot: string | null;
  worktrees: GitWorktreeItem[];
  branches: string[];
  hasSetupScript?: boolean;
  setupScriptPreview?: string | null;
}

export interface TerminalSnapshot {
  sessionId: string;
  threadId: string;
  cwd: string;
  running: boolean;
  exitCode: number | null;
  cols: number;
  rows: number;
  buffer: string;
  seq: number;
  startedAt: string;
}

export interface ProjectActionItem {
  id: string;
  label: string;
  command: string;
  source: string;
  description: string | null;
}

export interface ArtifactSummary {
  id: string;
  title: string;
  kind: "html" | "markdown" | "svg" | "mermaid";
  threadId: string | null;
  workspaceCwd: string | null;
  currentVersion: number;
  latestNote: string | null;
  sizeBytes: number;
  createdAt: string;
  updatedAt: string;
}

export interface ArtifactDetail extends ArtifactSummary {
  version: number;
  content: string;
  note: string | null;
  versions: Array<{
    version: number;
    note: string | null;
    sizeBytes: number;
    createdAt: string;
  }>;
}

export interface PullRequestInboxItem {
  provider: string;
  projectId: string;
  projectName: string;
  hasFavicon: boolean;
  repo: string;
  repoUrl: string;
  number: number;
  title: string;
  state: string;
  isDraft: boolean;
  headRefName: string;
  baseRefName: string;
  headSha: string | null;
  author: string;
  labels: string[];
  url: string;
  updatedAt: string;
  additions: number;
  deletions: number;
  changedFiles: number;
  viewedCount: number;
  reviewDecision: string | null;
  checks?: {
    state: string;
    total: number;
    passed: number;
    failed: number;
    pending: number;
  };
  linkedThreadId: string | null;
}

export interface PullRequestFilesDetailResponse {
  provider: string;
  projectId: string;
  projectName: string;
  repo: { nameWithOwner: string; defaultBranch: string; url: string };
  pr: PullRequestInboxItem & { body: string };
  headSha: string;
  viewedCount: number;
  linkedThreadId: string | null;
  files: Array<{
    path: string;
    status: string;
    additions: number;
    deletions: number;
    patch?: string | null;
    blobSha?: string | null;
    viewed: boolean;
    staleSinceViewed: boolean;
  }>;
  comments: Array<{
    id: string;
    author: string;
    body: string;
    createdAt: string;
    path?: string | null;
    line?: number | null;
  }>;
}

export interface IssueInboxItem {
  provider: string;
  projectId: string;
  projectName: string;
  repo: string;
  repoUrl: string;
  number: number;
  title: string;
  state: string;
  author: string;
  labels: string[];
  assignees: string[];
  commentsCount: number;
  url: string;
  updatedAt: string;
  createdAt: string;
  bodyPreview: string;
}

export interface IssueDetailResponse {
  provider: string;
  projectId: string;
  projectName: string;
  repo: { nameWithOwner: string; defaultBranch: string; url: string };
  issue: IssueInboxItem & { body: string };
  comments: Array<{
    id: string;
    author: string;
    body: string;
    createdAt: string;
  }>;
}

export interface UsageAggregationResponse {
  rangeDays: number;
  bucketUnit: "day" | "hour";
  scope: "all" | "apsis";
  totalInput: number;
  totalCached: number;
  totalCacheWrite: number;
  totalThinking: number;
  totalResponse: number;
  totalOutput: number;
  totalProcessed: number;
  totalCostUsd: number;
  apiPaidCostUsd: number;
  subscriptionCostUsd: number;
  cacheSavedUsd: number;
  overallCacheHitRate: number;
  activeDays: number;
  avgDailyTokens: number;
  logSyncing?: boolean;
  daily: Array<{
    date: string;
    input: number;
    cached: number;
    cacheWrite: number;
    output: number;
    total: number;
    cost: number;
    cacheSavedCost: number;
  }>;
  providers: Array<{
    name: string;
    totalTokens: number;
    cachedTokens: number;
    cacheHitRate: number;
    costUsd: number;
    cacheSavedUsd: number;
    isSubscription: boolean;
    percentage: number;
  }>;
  models: Array<{
    modelId: string;
    provider: string;
    totalTokens: number;
    inputTokens: number;
    cachedTokens: number;
    cacheHitRate: number;
    costUsd: number;
    cacheSavedUsd: number;
    percentage: number;
  }>;
  threads: Array<{
    id: string;
    title: string;
    modelId: string;
    totalTokens: number;
    cachedTokens: number;
    costUsd: number;
    external: boolean;
    source: string;
  }>;
}

export interface SavedSessionCreds {
  baseUrl: string;
  token: string;
  hostname?: string;
  environmentId?: string;
  deviceLabel?: string;
}

// --- Settings & Antigravity Management Types ---

export interface ThreadTitleNamingSettings {
  mode: "smart" | "model" | "manual";
  channelId?: string | null;
  provider: string | null;
  modelId: string | null;
  customPrompt: string | null;
}

export interface ThreadTitleCandidateModel {
  provider: string;
  modelId: string;
  name: string;
  source: string;
  channelId?: string | null;
  agentLabel?: string | null;
  recommended?: boolean;
}

export interface HubAccountView {
  id: string;
  email: string;
  hd: string | null;
  accountType: "gmail" | "workspace";
  label: string | null;
  addedAt: string;
  lastUsedAt: string;
  isActive: boolean;
  hasToken: boolean;
}

export interface PendingHubLoginInfo {
  active: boolean;
  authUrl: string;
  label: string | null;
  startedAt: string;
  expiresAt: string;
}

export interface HubAccountsStateResponse {
  accounts: HubAccountView[];
  activeAccount: HubAccountView | null;
  pendingLogin: PendingHubLoginInfo | null;
  availableModels: string[];
}

export interface AgyQuotaBucket {
  bucketId: string;
  displayName: string;
  window: string;
  remainingFraction: number;
  resetTime: string | null;
  description: string | null;
}

export interface AgyQuotaGroup {
  displayName: string;
  description: string | null;
  buckets: AgyQuotaBucket[];
}

export interface AgyModelQuotaItem {
  modelId: string;
  label: string;
  remainingFraction: number;
  resetTime: string | null;
  tagTitle: string | null;
}

export interface AgyBankedQuotaReset {
  resetId: string;
  displayLabel: string;
  remainingCount: number;
  claimable: boolean;
  expireTime: string | null;
  bucketIds: string[];
}

export interface AgyAccountQuota {
  accountId: string;
  planTier: string | null;
  planTierId: string | null;
  projectId: string | null;
  groups: AgyQuotaGroup[];
  checkedAt: string;
  error: string | null;
  source?: "hub" | "cli";
  latencyMs?: number | null;
  planName?: string | null;
  availablePromptCredits?: number | null;
  availableFlowCredits?: number | null;
  modelQuotas?: AgyModelQuotaItem[];
  bankedResets?: AgyBankedQuotaReset[];
}

export interface AgyQuotaResponse {
  quotas: AgyAccountQuota[];
  accounts: Array<{
    id: string;
    email?: string | null;
    label?: string | null;
    enabled?: boolean;
    isDefault?: boolean;
    quota?: AgyAccountQuota | null;
  }>;
  refreshIntervalMinutes: number;
}

export interface HubPermissionPresetOption {
  id: string;
  label: string;
  description: string;
}

export interface HubPluginPermissionGrant {
  id: string;
  pluginName: string;
  scope: string;
  description: string;
  raw?: Record<string, unknown>;
}

export interface HubPermissionGrantsConfig {
  allow: string[];
  deny: string[];
  ask: string[];
}

export interface HubPermissionsState {
  hubConnected: boolean;
  globalPreset: string | null;
  availablePresets: HubPermissionPresetOption[];
  artifactReviewMode?: string | null;
  availableArtifactReviewModes?: HubPermissionPresetOption[];
  grants?: HubPermissionGrantsConfig;
  pluginGrants: HubPluginPermissionGrant[];
}

export interface HubControlPlaneState {
  hubConnected: boolean;
  settings: {
    useAiCredits: boolean;
    responseLanguage: string;
    queuedMessageDeliveryStrategy: string;
  };
  availableCreditsCount: number;
  availablePromptCredits: number | null;
  availableFlowCredits: number | null;
  planName: string | null;
  userTierName: string | null;
  sandboxAvailable: boolean | null;
  supportedLanguages: Array<{ code: string; label: string }>;
}

export interface AgyMcpServerInfo {
  name: string;
  transport: "stdio" | "http" | "sse" | "plugin";
  commandOrUrl: string;
  args: string[];
  enabled: boolean;
  envKeys: string[];
  source: string;
  readOnly: boolean;
  runtimeStatus?: "ready" | "error" | "connecting" | "disabled" | "unknown";
  serverVersion?: string | null;
  toolsCount?: number;
  toolNames?: string[];
  toolErrors?: string[];
  hubServerName?: string | null;
  hasAuthToken?: boolean;
  canHubToggle?: boolean;
}

export interface AgyPluginInfo {
  name: string;
  enabled: boolean;
  version: string;
  source: string;
  path: string;
  skills: string[];
  rules: string[];
  mcpServers: string[];
  hooks: string[];
  displayName?: string | null;
  description?: string | null;
  isBuiltin?: boolean;
  updateAvailableVersion?: string | null;
}

export interface AgyCustomizationItem {
  kind: "rule" | "skill" | "hook" | "agent" | "command";
  name: string;
  description: string;
  scope: "workspace" | "global" | "plugin" | "builtin";
  path: string;
  sizeBytes: number;
  editable: boolean;
  hubStatus?: "enabled" | "disabled" | "error" | null;
  pluginName?: string | null;
}

export interface AgyStorageSummary {
  dataDir: string;
  totalBytes: number;
  conversationCount: number;
  subagentCount: number;
  topConversations: Array<{
    id: string;
    title: string;
    sizeBytes: number;
    updatedAt: string | null;
    isSubagent: boolean;
  }>;
}

export interface AgyCapabilitiesOverview {
  cliVersion: string | null;
  homePath: string;
  workspacePath: string | null;
  mcpServers: AgyMcpServerInfo[];
  plugins: AgyPluginInfo[];
  customizations: AgyCustomizationItem[];
  storage: AgyStorageSummary;
  hubConnected?: boolean;
  hubPermissionPreset?: string | null;
}

export interface AgyCustomizationContent {
  path: string;
  name: string;
  kind: string;
  scope: string;
  editable: boolean;
  content: string;
  sizeBytes: number;
  truncated: boolean;
}

export interface AntigravityRuntimeResponse {
  runtime: {
    installed?: boolean;
    source?: string;
    version?: string | null;
    activeVersion?: string | null;
    managedVersion?: string | null;
    latestVersion?: string | null;
    updateAvailable?: boolean;
    binaryPath?: string | null;
    executablePath?: string | null;
    signedInEmail?: string | null;
    installing?: boolean;
    installStage?: string | null;
    installProgress?: number | null;
    installError?: string | null;
    install?: {
      phase?: string | null;
      percent?: number | null;
      error?: string | null;
      message?: string | null;
    } | null;
  };
  auth?: {
    loggedIn?: boolean;
    signedIn?: boolean;
    email?: string | null;
    method?: string | null;
    authMethod?: string | null;
    phase?: string | null;
  };
}

export interface HostStatusResponse {
  environmentId: string;
  hostname: string;
  platform: string;
  release: string;
  arch: string;
  cpuCount: number;
  cpuModel: string;
  systemUptimeSeconds: number;
  daemonUptimeSeconds: number;
  loadAvg: number[];
  memory: {
    totalBytes: number;
    freeBytes: number;
    usedBytes: number;
    processRssBytes: number;
    processHeapUsedBytes: number;
  };
  nodeVersion: string;
  port: number;
  advertiseUrls: string[];
  threadsCount: number;
  projectsCount: number;
  devicesCount: number;
  modelsCount: number;
}

export interface DoctorCheckItem {
  id: string;
  category: string;
  name: string;
  status: "ok" | "warn" | "error";
  summary: string;
  detail: string | null;
  version: string | null;
  path: string | null;
  fixCommand: string | null;
}

export interface DoctorReport {
  checkedAt: string;
  overallStatus: "ok" | "warn" | "error";
  okCount: number;
  warnCount: number;
  errorCount: number;
  checks: DoctorCheckItem[];
}

export interface VcsProviderStatus {
  id: "github" | "gitlab" | "forgejo";
  name: string;
  cliName: string;
  enabled: boolean;
  installed: boolean;
  version: string | null;
  authenticated: boolean;
  account: string | null;
  statusMessage: string;
  installHint: string;
  host: string | null;
  defaultHost: string;
  supportsHost: boolean;
  hasToken: boolean;
  tokenPreview: string | null;
  authSource: "token" | "cli" | "none";
}

export interface ProcessReportResponse {
  totalActiveSessions?: number;
  totalSessions?: number;
  totalProcesses?: number;
  totalRssBytes?: number;
  idleSessions?: number;
  sessions?: Array<{
    threadId: string;
    engine?: string;
    status?: string;
    pid?: number | null;
    rssBytes?: number | null;
  }>;
}

export interface DatabaseStorageStats {
  pageCount: number;
  pageSize: number;
  freelistCount: number;
  dbLogicalBytes: number;
  messageCount: number;
  uncompressedToolCallCount: number;
  uncompressedThinkingCount: number;
  uncompressedArtifactVersionCount: number;
  artifactCount: number;
  softDeletedArtifactCount: number;
  softDeletedArtifactVersionCount: number;
  softDeletedArtifactBytes: number;
  stalePairingTokenCount: number;
  deviceCount: number;
  ftsHealthy: boolean;
  ftsVersion: string;
}

export interface DatabaseStatsResponse {
  dbFileBytes: number;
  walFileBytes: number;
  shmFileBytes: number;
  stats: DatabaseStorageStats;
}

export interface DatabaseCompactionResult {
  compressedMessages: number;
  compressedThinking: number;
  compressedArtifacts: number;
  purgedArtifacts: number;
  purgedArtifactVersions: number;
  purgedPairingTokens: number;
  purgedStaleRecords: number;
  ftsRebuilt: boolean;
  savedBytes: number;
  pageCountBefore: number;
  pageCountAfter: number;
  freelistBefore: number;
  freelistAfter: number;
  vacuumed: boolean;
}

export interface DatabaseCompactRequest {
  vacuum?: boolean;
  deletedArtifactRetentionDays?: number;
  purgePairingTokens?: boolean;
  purgeStaleRecords?: boolean;
  rebuildFts?: boolean;
}

export interface DatabaseCompactResponse {
  ok: boolean;
  result: DatabaseCompactionResult;
  dbFileBytes: number;
  walFileBytes: number;
  shmFileBytes: number;
  stats: DatabaseStorageStats;
}

// --- Scheduled Tasks & External Session Relay Import ---

export type ExternalSessionSource = "claude" | "codex" | "agy";

export interface ExternalSessionSummary {
  externalId: string;
  source: ExternalSessionSource;
  engine: ExternalSessionSource;
  title: string;
  preview: string;
  cwd: string;
  modelId: string | null;
  messageCount: number;
  updatedAt: string;
  filePath: string;
  importedThreadId: string | null;
  agyAccount?: string | null;
}

export interface ExternalSessionImportResult {
  thread: ThreadSummary;
  importedMessages: number;
  alreadyImported: boolean;
}

export interface ScheduledTaskRecord {
  id: string;
  name: string;
  projectId: string | null;
  cwd: string;
  cronExpr: string;
  actionType: "shell" | "prompt";
  payload: string;
  enabled: boolean;
  notifyMode: "always" | "on_error" | "never";
  threadId: string | null;
  lastRunAt: string | null;
  lastStatus: "idle" | "running" | "success" | "failed";
  lastSummary: string | null;
  nextRunAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface ScheduledTaskRunRecord {
  id: string;
  taskId: string;
  status: "running" | "success" | "failed";
  exitCode: number | null;
  output: string;
  startedAt: string;
  finishedAt: string | null;
  durationMs: number | null;
}

// --- Milestone 2: Linked Environments Cross-Host Handoff ---

export type HandoffWorkspaceMode = "new_worktree" | "root" | "context_only";

export interface HandoffUntrackedFile {
  path: string;
  contentBase64: string;
  mode: "100644" | "100755";
}

export interface HandoffGitPackage {
  isRepo: boolean;
  remoteOriginUrl: string | null;
  repoFingerprint: string | null;
  branch: string | null;
  headSha: string | null;
  upstreamRef: string | null;
  baseSha: string | null;
  aheadCommitsCount: number;
  dirtyFilesCount: number;
  untrackedFilesCount: number;
  bundleBase64: string | null;
  uncommittedPatch: string | null;
  untrackedFiles: HandoffUntrackedFile[];
  truncatedReasons: string[];
}

export interface HandoffMessageEntry {
  role: "user" | "assistant" | "system";
  text: string;
  thinking: string | null;
  toolCalls: ToolCallRecord[];
  createdAt: string;
}

export interface ThreadHandoffBundle {
  schemaVersion: "apsis.handoff.v1";
  exportedAt: string;
  source: {
    environmentId: string;
    hostname: string;
    threadId: string;
    projectId: string | null;
    projectName: string | null;
    cwd: string;
    branch: string | null;
    engine: ThreadEngine;
    channelId: string | null;
    provider: string | null;
    modelId: string | null;
    thinkingLevel: ThinkingLevel;
  };
  thread: {
    title: string;
    engine: ThreadEngine;
    provider: string | null;
    modelId: string | null;
    thinkingLevel: ThinkingLevel;
  };
  messages: HandoffMessageEntry[];
  todos: TodoItem[];
  contextSeed: string | null;
  git: HandoffGitPackage;
}

export interface HandoffProjectMatchCandidate {
  projectId: string;
  name: string;
  rootPath: string;
  isGitRepo: boolean;
  remoteOriginUrl: string | null;
  repoFingerprint: string | null;
  currentBranch: string | null;
  matchKind: "remote_exact" | "name_match" | "available";
  recommended: boolean;
}

export interface HandoffGitApplyReport {
  isRepo: boolean;
  baseMatched: boolean;
  commitsFetched: boolean;
  appliedHeadSha: string | null;
  patchApplied: boolean;
  patchHasRejects: boolean;
  restoredUntrackedCount: number;
  warnings: string[];
}

export interface ThreadHandoffImportResult {
  thread: ThreadSummary;
  importedMessages: number;
  importedTodos: number;
  worktreeCreated: boolean;
  gitReport: HandoffGitApplyReport;
}

// --- Milestone 3: Trusted Device Approval Join & Remote Localhost Preview ---

export interface DeviceRecord {
  id: string;
  label: string;
  createdAt: string;
  lastSeenAt: string;
}

export type DeviceJoinRequestStatus = "pending" | "approved" | "denied" | "expired";

export interface DeviceJoinRequest {
  id: string;
  deviceLabel: string;
  clientPlatform: string;
  remoteIp: string;
  verificationCode: string;
  status: DeviceJoinRequestStatus;
  createdAt: string;
  expiresAt: string;
  decidedAt: string | null;
  decidedByDeviceLabel: string | null;
}

export interface DeviceJoinCreateResponse {
  request: DeviceJoinRequest;
  pollSecret: string;
  environmentId: string;
  hostname: string;
}

export interface DeviceJoinPollResponse {
  status: DeviceJoinRequestStatus;
  expiresAt?: string;
  environmentId?: string;
  hostname?: string;
  deviceId?: string;
  label?: string;
  accessToken?: string;
}

export interface DevicesListResponse {
  currentDeviceId: string | null;
  devices: DeviceRecord[];
  pendingRequests: DeviceJoinRequest[];
}

export interface DiscoveredLocalServer {
  port: number;
  url: string;
  processName: string;
  pid: number | null;
  cwd: string | null;
  projectName: string | null;
  title: string | null;
  statusCode: number;
  contentType: string | null;
}

export interface PreviewSessionResponse {
  previewToken: string;
  expiresAt: string;
}

export interface HubVoicePreset {
  name: string;
  toneLabel: string;
  deepRgb: [number, number, number];
  coreRgb: [number, number, number];
  glintRgb: [number, number, number];
}

export interface HubVoiceHealthResponse {
  hubConnected: boolean;
  ready: boolean;
  state: string;
  voices: HubVoicePreset[];
  defaultVoice: string;
  supportedCodecs?: ("pcm" | "opus")[];
}

// --- Milestone 6: Swarm Board Types (Contract v2) ---

export type SwarmMemberStatus =
  | "working"
  | "waiting"
  | "stopped"
  | "killed"
  | "stuck"
  | "error"
  | "quota";

export interface SwarmMemberInfo {
  name: string;
  conversationId: string;
  model: string | null;
  role: string;
  status: SwarmMemberStatus;
  wakeMode: string | null;
  unreadCount: number;
  lastReadSeq: number;
  stepCount: number;
  activity: string | null;
  lastError: string | null;
  killed: boolean;
  updatedAtMs: number | null;
  task?: string | null;
  phase?: string | null;
  waitSince?: number | null;
  workspaceMode?: string | null;
  isRoleWorker?: boolean;
  activityKind?: "tool" | "thinking" | null;
  background?: boolean;
  channels?: string[];
  desiredModel?: string | null;
  workspacePath?: string | null;
  mentionsOnly?: boolean | null;
  lastPostSeq?: number | null;
  quotaWarning?: string | null;
}

export interface SwarmChannelInfo {
  name: string;
  topic: string | null;
  createdBy: string | null;
  archived: boolean;
  postCount: number;
  headSeq: number;
  subscriberCount: number;
  updatedAt: string | null;
}

export interface SwarmScreenshotItem {
  id: string;
  seq: number | null;
  agent: string;
  channel?: string | null;
  caption: string;
  time: string | null;
  fileName: string;
  mimeType?: string | null;
  assetUrl: string;
  source?: "reel" | "post" | string;
}

export interface SwarmBoardControl {
  op: "create" | "archive" | "subscribe" | "unsubscribe" | string;
  channel: string;
  topic?: string | null;
  members?: string[];
}

export interface SwarmBoardPost {
  seq: number;
  agent: string;
  text: string;
  time: string | null;
  timeMs?: number | null;
  mentions: string[];
  channelMentions?: string[];
  seqRefs?: number[];
  tags?: string[];
  kind?: string | null;
  channel?: string | null;
  control?: SwarmBoardControl | null;
  screenshots?: SwarmScreenshotItem[];
}

export interface SwarmAttentionItem {
  id: string;
  kind: "decision" | "failure" | "review" | "stuck" | "quota" | "error" | "fyi";
  severity: "high" | "med" | "low";
  title: string;
  why: string;
  targetMember: string | null;
  targetSeq: number | null;
}

export interface SwarmWorkstreamProgress {
  done: number;
  total: number;
  label?: string | null;
}

export interface SwarmWorkstreamItem {
  id: string;
  title: string;
  owners: string[];
  state: "queued" | "active" | "blocked" | "review" | "done" | "failed";
  note: string;
  progress?: SwarmWorkstreamProgress | null;
}

export interface SwarmOverviewData {
  headline: string;
  summary?: string | null;
  runningSummary?: string | null;
  source?: "view" | "plan";
  phaseLabel: string | null;
  phaseIndex: number | null;
  phaseTotal: number | null;
  asOfSeq: number;
  updatedAt: string | null;
  now?: Record<string, string>;
  attention: SwarmAttentionItem[];
  workstreams: SwarmWorkstreamItem[];
  milestones: string[];
  risks: string[];
}

export interface SwarmPlanThread {
  id: string;
  title: string;
  goal: string;
  tasks: string[];
  status?: string | null;
  summary?: string | null;
}

export interface SwarmPlanData {
  goalTitle: string | null;
  goalLine: string | null;
  tasks: Record<string, string>;
  threads: SwarmPlanThread[];
  updatedAt: string | null;
}

export interface SwarmMetaData {
  version: number | null;
  backend: string | null;
  swarmId: string | null;
  createdAt: string | null;
  title?: string | null;
}

export interface SwarmStallInfo {
  seq: number;
  agent: string;
  text: string;
  time: string | null;
}

export interface SwarmSnapshot {
  found: boolean;
  coordinatorConvId: string | null;
  title: string;
  headSeq: number;
  workingCount: number;
  waitingCount: number;
  killedCount: number;
  stoppedCount?: number;
  stuckCount?: number;
  quotaCount?: number;
  errorCount?: number;
  totalWorkers?: number;
  closed?: boolean;
  needsYou?: boolean;
  stall?: SwarmStallInfo | null;
  openBoardUri?: string | null;
  channels?: SwarmChannelInfo[];
  screenshots?: SwarmScreenshotItem[];
  hasMorePosts?: boolean;
  narratorState: "absent" | "working" | "waiting" | "killed" | "paused";
  overview: SwarmOverviewData | null;
  plan?: SwarmPlanData | null;
  swarmMeta?: SwarmMetaData | null;
  systemAttention: SwarmAttentionItem[];
  members: SwarmMemberInfo[];
  posts: SwarmBoardPost[];
  fetchedAt: string;
}

export interface SwarmMemberTranscript extends SubagentTranscript {
  member?: SwarmMemberInfo | null;
}

export interface SwarmUriResolveResult {
  found: boolean;
  action?: string | null;
  coordinatorConvId?: string | null;
  threadId?: string | null;
  tab?: string | null;
  channel?: string | null;
  seq?: number | null;
  member?: string | null;
}

export interface SwarmUpdatedWsEvent {
  threadId: string;
  coordinatorConvId?: string | null;
  headSeq?: number;
  summary?: ThreadSwarmSummary | null;
  updatedAtMs?: number | null;
}

export interface SwarmSummaryBrief {
  coordinatorConvId: string;
  title: string;
  headSeq: number;
  memberCount: number;
  workingCount: number;
  updatedAtMs: number;
}

// --- Hub Advanced Features: Side Questions, Chapters, Checkpoints & Step Revert ---

export interface HubSideQuestionMessage {
  id: string;
  role: "user" | "assistant";
  text: string;
  thinking: string | null;
  createdAt: string | null;
}

export interface HubSideQuestionItem {
  sideId: string;
  title: string;
  status: "running" | "idle" | "error";
  messageCount: number;
  lastAssistantPreview: string;
  messages: HubSideQuestionMessage[];
}

export interface HubSideQuestionsListResponse {
  hubConnected: boolean;
  items: HubSideQuestionItem[];
}

export interface HubSideQuestionDetailResponse {
  sideId: string;
  title?: string;
  status: "running" | "idle" | "error";
  messages: HubSideQuestionMessage[];
}

export interface HubChapterItem {
  index: number;
  title: string;
  startStepIndex: number;
  endStepIndex: number;
  messageId: string | null;
  preview: string;
}

export interface HubChaptersResponse {
  hubConnected: boolean;
  chapters: HubChapterItem[];
}

export type TurnCheckpointKind = "turn" | "manual" | "safety";

export interface TurnCheckpointRecord {
  id: string;
  threadId: string;
  messageId: string | null;
  seq: number;
  label: string;
  kind: TurnCheckpointKind;
  treeSha: string;
  baseHead: string | null;
  branch: string | null;
  fileCount: number;
  createdAt: string;
}

export interface CheckpointDiffSummary {
  checkpointId: string;
  treeSha: string;
  filesChanged: number;
  insertions: number;
  deletions: number;
  statText: string;
  diffPreview: string;
}

export interface ThreadRevertPreviewResponse {
  messageId: string;
  stepIndex: number;
  conversationOnly: boolean;
  messagesToRemove: number;
  targetRole: "user" | "assistant";
  targetPreview: string;
  prefillText: string | null;
  affectedFiles: Array<{
    uri: string;
    path: string;
    lastTouchedStepIndex: number | null;
    actionType?: string | null;
  }>;
}

export interface ThreadRevertResultResponse {
  ok: true;
  removedMessages: number;
  prefillText: string | null;
  conversationOnly: boolean;
  stepIndex: number;
}

// --- Hub Turn Diff, Code Action Diff & Battle Mode (Best-of-N) ---

export interface AntigravityModelInfo {
  modelId: string;
  name: string;
  contextWindow?: number;
}

export interface HubCodeActionDiffResponse {
  stepIndex: number;
  endLine: number | null;
  additions: number;
  deletions: number;
  lines: Array<{ text: string; type: "unchanged" | "insert" | "delete" }>;
}

export interface HubTurnDiffFile {
  uri: string;
  path: string;
  additions: number;
  deletions: number;
  originalContents: string | null;
  modifiedContents: string | null;
}

export interface HubTurnDiffResponse {
  stepIndex: number;
  turnEndIndexExclusive: number | null;
  totalAdditions: number;
  totalDeletions: number;
  files: HubTurnDiffFile[];
}

export type HubBattleArmStatus = "pending" | "running" | "idle" | "error" | "eliminated";

export interface HubBattleArmToolItem {
  toolName: string;
  summary: string;
  status: "running" | "done" | "error";
}

export interface HubBattleArmState {
  conversationId: string;
  index: number;
  model: string;
  modelLabel: string;
  status: HubBattleArmStatus;
  eliminated: boolean;
  armWorkspaceUri: string | null;
  assistantText: string;
  thinkingText: string | null;
  recentTools: HubBattleArmToolItem[];
  toolCount: number;
  stepCount: number;
  durationMs: number;
  filesChanged: number;
  additions: number;
  deletions: number;
  error: string | null;
}

export interface HubBattleState {
  active: boolean;
  battleId: string | null;
  sourceConversationId: string;
  parentWorkspaceUri: string;
  startStepIndex: number;
  endType: string;
  winningConversationId: string | null;
  prompt: string | null;
  arms: HubBattleArmState[];
}

export interface HubBattleDiffFile {
  uri: string;
  path: string;
  operation: string;
  additions: number;
  deletions: number;
  originalContents: string | null;
  modifiedContents: string | null;
}

export interface HubBattleWorktreeDiffResult {
  stepIndex: number;
  turnEndIndexExclusive: number | null;
  armId: string;
  armWorkspaceUri: string;
  parentWorkspaceUri: string;
  totalAdditions: number;
  totalDeletions: number;
  files: HubBattleDiffFile[];
}

export interface HubBattleEndResult {
  ok: true;
  mainConversationId: string;
  winningModel: string | null;
  winningModelLabel: string | null;
  state: HubBattleState;
}
