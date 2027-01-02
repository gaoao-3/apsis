import type {
  AgyCapabilitiesOverview,
  AgyCustomizationContent,
  AgyQuotaResponse,
  AntigravityModelInfo,
  AntigravityRuntimeResponse,
  ArtifactDetail,
  ArtifactSummary,
  AttachmentRef,
  BootstrapResponse,
  ChannelRecord,
  CheckpointDiffSummary,
  CodeSearchMatch,
  DatabaseCompactRequest,
  DatabaseCompactResponse,
  DatabaseStatsResponse,
  DeviceJoinCreateResponse,
  DeviceJoinPollResponse,
  DeviceJoinRequest,
  DeviceRecord,
  DevicesListResponse,
  DiscoveredLocalServer,
  DoctorReport,
  ExternalSessionImportResult,
  ExternalSessionSource,
  ExternalSessionSummary,
  FileEntry,
  FilePreview,
  GitCommitDiffResponse,
  GitCommitSummary,
  GitDiffFile,
  GitStashEntry,
  GitStatusReport,
  GitWorktreesResponse,
  HandoffProjectMatchCandidate,
  HandoffWorkspaceMode,
  HostStatusResponse,
  HubAccountsStateResponse,
  HubBattleEndResult,
  HubBattleState,
  HubBattleWorktreeDiffResult,
  HubChaptersResponse,
  HubCodeActionDiffResponse,
  HubControlPlaneState,
  HubPermissionsState,
  HubSideQuestionDetailResponse,
  HubSideQuestionsListResponse,
  HubTurnDiffResponse,
  HubVoiceHealthResponse,
  IssueDetailResponse,
  IssueInboxItem,
  PreviewSessionResponse,
  ProcessReportResponse,
  ProjectActionItem,
  ProjectRecord,
  PullRequestFilesDetailResponse,
  PullRequestInboxItem,
  QueuedMessageRecord,
  SavedSessionCreds,
  ScheduledTaskRecord,
  ScheduledTaskRunRecord,
  SubagentSummary,
  SubagentTranscript,
  SwarmMemberTranscript,
  SwarmSnapshot,
  SwarmSummaryBrief,
  SwarmUriResolveResult,
  TerminalSnapshot,
  ThinkingLevel,
  ThreadDetail,
  ThreadHandoffBundle,
  ThreadHandoffImportResult,
  ThreadMessage,
  ThreadRevertPreviewResponse,
  ThreadRevertResultResponse,
  ThreadSummary,
  ThreadTitleCandidateModel,
  ThreadTitleNamingSettings,
  TurnCheckpointRecord,
  UsageAggregationResponse,
  VcsProviderStatus,
} from "../types/api";

export class ApiError extends Error {
  readonly status: number;
  constructor(message: string, status: number) {
    super(message);
    this.status = status;
  }
}

export class ApsisApiClient {
  private readonly baseUrl: string;
  private readonly token: string;

  constructor(creds: Pick<SavedSessionCreds, "baseUrl" | "token">) {
    this.baseUrl = creds.baseUrl.replace(/\/+$/, "");
    this.token = creds.token;
  }

  getBaseUrl(): string {
    return this.baseUrl;
  }

  getToken(): string {
    return this.token;
  }

  urlFor(path: string, withTokenQuery = false): string {
    const normalized = path.startsWith("/") ? path : `/${path}`;
    const full = `${this.baseUrl}${normalized}`;
    if (!withTokenQuery || !this.token) return full;
    const sep = full.includes("?") ? "&" : "?";
    return `${full}${sep}token=${encodeURIComponent(this.token)}`;
  }

  private async request<T>(
    path: string,
    init: RequestInit & { timeoutMs?: number } = {},
  ): Promise<T> {
    const { timeoutMs, signal: callerSignal, ...restInit } = init;
    const headers = new Headers(restInit.headers);
    if (this.token) {
      headers.set("Authorization", `Bearer ${this.token}`);
    }
    if (restInit.body && !(restInit.body instanceof FormData) && !headers.has("Content-Type")) {
      headers.set("Content-Type", "application/json");
    }
    const effectiveTimeout =
      timeoutMs ??
      (restInit.body instanceof FormData || path.includes("/handoff/") || path.includes("/runtime/install")
        ? 120_000
        : 30_000);
    const controller = new AbortController();
    let timedOut = false;
    const onCallerAbort = () => controller.abort();
    if (callerSignal) {
      if (callerSignal.aborted) {
        controller.abort();
      } else {
        callerSignal.addEventListener("abort", onCallerAbort, { once: true });
      }
    }
    const timer =
      effectiveTimeout > 0
        ? globalThis.setTimeout(() => {
            timedOut = true;
            controller.abort();
          }, effectiveTimeout)
        : null;
    let res: Response;
    try {
      res = await fetch(this.urlFor(path), { ...restInit, headers, signal: controller.signal });
    } catch (err) {
      if (timedOut) {
        throw new ApiError("宿主机请求超时，请检查主机是否在线或休眠", 408);
      }
      throw err;
    } finally {
      if (timer !== null) globalThis.clearTimeout(timer);
      if (callerSignal) callerSignal.removeEventListener("abort", onCallerAbort);
    }
    const text = await res.text();
    let json: unknown = null;
    if (text) {
      try {
        json = JSON.parse(text);
      } catch {
        // non-json response
      }
    }
    if (!res.ok) {
      const msg =
        (json && typeof json === "object" && "error" in json && typeof (json as { error?: unknown }).error === "string"
          ? (json as { error: string }).error
          : text) || `HTTP ${res.status}`;
      throw new ApiError(msg, res.status);
    }
    return (json ?? ({} as T)) as T;
  }

  static async checkHealth(baseUrl: string, token?: string): Promise<{
    ok: boolean;
    hostname: string;
    environmentId: string;
    version: string;
  }> {
    const clean = baseUrl.replace(/\/+$/, "");
    const headers: Record<string, string> = {};
    if (token) headers.Authorization = `Bearer ${token}`;
    const controller = new AbortController();
    const timer = globalThis.setTimeout(() => controller.abort(), 8_000);
    let res: Response;
    try {
      res = await fetch(`${clean}/health`, { headers, signal: controller.signal });
    } catch {
      throw new ApiError("宿主机连接超时或不可达", 408);
    } finally {
      globalThis.clearTimeout(timer);
    }
    if (!res.ok) throw new ApiError(`宿主机不可达 (HTTP ${res.status})`, res.status);
    return (await res.json()) as { ok: boolean; hostname: string; environmentId: string; version: string };
  }

  static async exchangePairCode(
    baseUrl: string,
    code: string,
    deviceLabel = "Apsis Web",
  ): Promise<{
    environmentId: string;
    hostname: string;
    deviceId: string;
    label: string;
    accessToken: string;
  }> {
    const clean = baseUrl.replace(/\/+$/, "");
    const res = await fetch(`${clean}/api/pair/exchange`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code: code.trim(), deviceLabel }),
    });
    const data = (await res.json().catch(() => ({}))) as { error?: string };
    if (!res.ok) {
      throw new ApiError(data.error || `配对失败 (HTTP ${res.status})`, res.status);
    }
    return data as {
      environmentId: string;
      hostname: string;
      deviceId: string;
      label: string;
      accessToken: string;
    };
  }

  static async requestDeviceJoin(
    baseUrl: string,
    deviceLabel = "Apsis Web",
    clientPlatform?: string,
  ): Promise<DeviceJoinCreateResponse> {
    const clean = baseUrl.replace(/\/+$/, "");
    const res = await fetch(`${clean}/api/pair/request`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        deviceLabel: deviceLabel.trim() || "Apsis Web",
        clientPlatform: clientPlatform || "Apsis Web Browser",
      }),
    });
    const data = (await res.json().catch(() => ({}))) as { error?: string };
    if (!res.ok) {
      throw new ApiError(data.error || `发起入网审批失败 (HTTP ${res.status})`, res.status);
    }
    return data as DeviceJoinCreateResponse;
  }

  static async pollDeviceJoin(
    baseUrl: string,
    requestId: string,
    pollSecret: string,
  ): Promise<DeviceJoinPollResponse> {
    const clean = baseUrl.replace(/\/+$/, "");
    const res = await fetch(`${clean}/api/pair/request/${encodeURIComponent(requestId)}/poll`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ pollSecret }),
    });
    const data = (await res.json().catch(() => ({}))) as { error?: string };
    if (!res.ok) {
      throw new ApiError(data.error || `轮询入网审批失败 (HTTP ${res.status})`, res.status);
    }
    return data as DeviceJoinPollResponse;
  }

  bootstrap(includeArchived = false): Promise<BootstrapResponse> {
    return this.request(`/api/bootstrap${includeArchived ? "?archived=1" : ""}`);
  }

  createPairingCode(label = "Apsis Web"): Promise<{ code: string; expiresAt: string; urls: string[]; pairLink: string }> {
    return this.request("/api/pair/create", {
      method: "POST",
      body: JSON.stringify({ label }),
    });
  }

  // --- Projects ---
  browseHostFolders(targetPath = ""): Promise<{
    currentPath: string;
    parentPath: string | null;
    entries: Array<{ name: string; fullPath: string; isGitRepo: boolean }>;
  }> {
    return this.request(`/api/fs/browse?path=${encodeURIComponent(targetPath)}`);
  }

  createProject(input: { name?: string; rootPath: string }): Promise<{ project: ProjectRecord }> {
    return this.request("/api/projects", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  deleteProject(projectId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/projects/${encodeURIComponent(projectId)}`, { method: "DELETE" });
  }

  getProjectWorktreeOptions(projectId: string): Promise<{
    isRepo: boolean;
    currentBranch: string | null;
    branches: string[];
  }> {
    return this.request(`/api/projects/${encodeURIComponent(projectId)}/git/worktree-options`);
  }

  // --- Threads ---
  createThread(input: {
    projectId?: string | null;
    title?: string;
    engine?: string;
    channelId?: string | null;
    provider?: string | null;
    modelId?: string | null;
    createWorktree?: boolean;
    baseRef?: string | null;
  }): Promise<{ thread: ThreadSummary }> {
    return this.request("/api/threads", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  getThread(threadId: string, limit = 80): Promise<ThreadDetail> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}?limit=${limit}`);
  }

  getOlderMessages(
    threadId: string,
    beforeCreatedAt: string,
    beforeId: string,
    limit = 60,
  ): Promise<{ messages: ThreadMessage[]; hasMoreHistory: boolean; totalMessages: number }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/messages?before=${encodeURIComponent(beforeCreatedAt)}&beforeId=${encodeURIComponent(beforeId)}&limit=${limit}`,
    );
  }

  patchThread(
    threadId: string,
    patch: { title?: string; pinned?: boolean; archived?: boolean },
  ): Promise<{ thread: ThreadSummary }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}`, {
      method: "PATCH",
      body: JSON.stringify(patch),
    });
  }

  summarizeThreadTitle(
    threadId: string,
    input: { dryRun?: boolean; channelId?: string; provider?: string; modelId?: string; mode?: string } = {},
  ): Promise<{ title: string; fallbackReason?: string | null }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/title/summarize`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  deleteThread(threadId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}`, { method: "DELETE" });
  }

  sendMessage(
    threadId: string,
    input: { text: string; mode?: "auto" | "steer" | "follow_up"; attachmentIds?: string[] },
  ): Promise<{ disposition: string; message?: ThreadMessage }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/messages`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  abortThread(threadId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/abort`, { method: "POST" });
  }

  compactThread(threadId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/compact`, {
      method: "POST",
      body: JSON.stringify({}),
    });
  }

  switchModel(
    threadId: string,
    input: { provider?: string | null; modelId?: string | null; thinkingLevel?: ThinkingLevel },
  ): Promise<{ thread: ThreadSummary }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/model`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  switchChannel(threadId: string, channelId: string): Promise<{ thread: ThreadSummary }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/channel`, {
      method: "POST",
      body: JSON.stringify({ channelId }),
    });
  }

  respondUiRequest(
    threadId: string,
    input: { requestId: string; value?: string; confirmed?: boolean; cancelled?: boolean },
  ): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/ui-response`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  // --- Queue ---
  getQueue(threadId: string): Promise<{ items: QueuedMessageRecord[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/queue`);
  }

  addToQueue(
    threadId: string,
    input: { text: string; mode?: "auto" | "steer" | "follow_up"; attachmentIds?: string[] },
  ): Promise<{ item: QueuedMessageRecord }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/queue`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  sendQueuedNow(threadId: string, itemId: string): Promise<{ ok: boolean }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/queue/${encodeURIComponent(itemId)}/send-now`,
      { method: "POST" },
    );
  }

  removeQueued(threadId: string, itemId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/queue/${encodeURIComponent(itemId)}`, {
      method: "DELETE",
    });
  }

  // --- Attachments ---
  async uploadAttachment(file: File): Promise<AttachmentRef> {
    const base64 = await new Promise<string>((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => {
        const res = String(reader.result || "");
        const comma = res.indexOf(",");
        resolve(comma >= 0 ? res.slice(comma + 1) : res);
      };
      reader.onerror = () => reject(new Error("读取文件失败"));
      reader.readAsDataURL(file);
    });
    const out = await this.request<{ attachment: AttachmentRef }>("/api/attachments", {
      method: "POST",
      body: JSON.stringify({
        name: file.name,
        mimeType: file.type || "application/octet-stream",
        dataBase64: base64,
      }),
    });
    return out.attachment;
  }

  // --- Workspace Files ---
  getFileTree(threadId: string, relPath = ""): Promise<{ root: string; path: string; entries: FileEntry[] }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/files/tree?path=${encodeURIComponent(relPath)}`,
    );
  }

  getFileContent(threadId: string, relPath: string): Promise<FilePreview> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/files/content?path=${encodeURIComponent(relPath)}`,
    );
  }

  saveFileContent(
    threadId: string,
    input: { path: string; content: string; expectedSha256?: string | null },
  ): Promise<{ ok: boolean; sha256: string; sizeBytes: number }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/files/content`, {
      method: "PUT",
      body: JSON.stringify(input),
    });
  }

  searchFiles(threadId: string, q: string): Promise<{ files: string[] }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/files/search?q=${encodeURIComponent(q)}`,
    );
  }

  grepFiles(threadId: string, q: string): Promise<{ matches: CodeSearchMatch[]; truncated: boolean }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/files/grep?q=${encodeURIComponent(q)}`,
    );
  }

  createFileEntry(
    threadId: string,
    path: string,
    kind: "file" | "directory",
    content = "",
  ): Promise<{ ok: boolean; relativePath?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/files/entry`, {
      method: "POST",
      body: JSON.stringify({ path, kind, content }),
    });
  }

  deleteFileEntry(threadId: string, relPath: string): Promise<{ ok: boolean }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/files/entry?path=${encodeURIComponent(relPath)}`,
      { method: "DELETE" },
    );
  }

  renameFileEntry(
    threadId: string,
    fromPath: string,
    toPath: string,
  ): Promise<{ ok: boolean; relativePath?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/files/entry`, {
      method: "PATCH",
      body: JSON.stringify({ fromPath, toPath }),
    });
  }

  // --- Git ---
  getGitStatus(threadId: string): Promise<{ status: GitStatusReport; branches: string[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/status`);
  }

  getGitDiff(threadId: string): Promise<{ files: GitDiffFile[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/diff`);
  }

  getGitLog(threadId: string, limit = 25): Promise<{ isRepo: boolean; branch: string | null; commits: GitCommitSummary[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/log?limit=${limit}`);
  }

  async stageGitFiles(threadId: string, paths: string[], unstage = false): Promise<{ ok: boolean }> {
    for (const filePath of paths) {
      await this.request(`/api/threads/${encodeURIComponent(threadId)}/git/stage`, {
        method: "POST",
        body: JSON.stringify({ path: filePath, unstage }),
      });
    }
    return { ok: true };
  }

  async discardGitFiles(threadId: string, paths: string[]): Promise<{ ok: boolean }> {
    for (const filePath of paths) {
      await this.request(`/api/threads/${encodeURIComponent(threadId)}/git/discard`, {
        method: "POST",
        body: JSON.stringify({ path: filePath }),
      });
    }
    return { ok: true };
  }

  commitGit(
    threadId: string,
    message: string,
    options?: { stagedOnly?: boolean },
  ): Promise<{ ok: boolean; hash?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/commit`, {
      method: "POST",
      body: JSON.stringify({
        message,
        ...(options?.stagedOnly ? { stagedOnly: true } : {}),
      }),
    });
  }

  generateCommitMessage(threadId: string): Promise<{ message: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/generate-commit-message`, {
      method: "POST",
      body: JSON.stringify({}),
    });
  }

  gitPull(threadId: string): Promise<{ ok: boolean; output?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/pull`, { method: "POST" });
  }

  gitPush(threadId: string, setUpstream = false): Promise<{ ok: boolean; output?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/push`, {
      method: "POST",
      body: JSON.stringify({ setUpstream }),
    });
  }

  checkoutGitBranch(
    threadId: string,
    branch: string,
    create = false,
  ): Promise<{ ok: boolean; branch?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/checkout`, {
      method: "POST",
      body: JSON.stringify({ branch, create }),
    });
  }

  deleteGitBranch(
    threadId: string,
    branch: string,
    force = false,
  ): Promise<{ ok: boolean; branches?: string[]; status?: GitStatusReport }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/branches`, {
      method: "DELETE",
      body: JSON.stringify({ branch, force }),
    });
  }

  getGitCommitDiff(threadId: string, sha: string): Promise<GitCommitDiffResponse> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/git/commits/${encodeURIComponent(sha)}/diff`,
    );
  }

  revertGitCommit(threadId: string, sha: string): Promise<{ ok: boolean; output?: string }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/git/commits/${encodeURIComponent(sha)}/revert`,
      { method: "POST" },
    );
  }

  undoLastGitCommit(threadId: string): Promise<{ ok: boolean; output?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/undo-last-commit`, {
      method: "POST",
    });
  }

  listGitStashes(threadId: string): Promise<{ stashes: GitStashEntry[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/stashes`);
  }

  runGitStash(
    threadId: string,
    input: {
      action: "push" | "pop" | "apply" | "drop";
      message?: string;
      stashRef?: string;
      includeUntracked?: boolean;
    },
  ): Promise<{ ok: boolean; stashes?: GitStashEntry[]; output?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/stash`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  listGitWorktrees(threadId: string): Promise<GitWorktreesResponse> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/worktrees`);
  }

  createGitWorktree(
    threadId: string,
    input: { branchName?: string; baseRef?: string } = {},
  ): Promise<{ ok?: boolean; worktreePath?: string; branch?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/worktree`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  mergeGitWorktree(
    threadId: string,
    sourceBranch: string,
    targetBranch?: string,
  ): Promise<{ ok: boolean; output?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/worktrees/merge`, {
      method: "POST",
      body: JSON.stringify({ sourceBranch, ...(targetBranch ? { targetBranch } : {}) }),
    });
  }

  removeGitWorktree(
    threadId: string,
    input: { worktreePath: string; force?: boolean; deleteBranch?: boolean; branchName?: string | null },
  ): Promise<{ ok: boolean; removedPath?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/git/worktrees/remove`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  // --- PTY Terminal ---
  openTerminal(
    threadId: string,
    input: { cols?: number; rows?: number; restart?: boolean } = {},
  ): Promise<TerminalSnapshot> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/terminal/open`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  sendTerminalInput(threadId: string, data: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/terminal/input`, {
      method: "POST",
      body: JSON.stringify({ data }),
    });
  }

  resizeTerminal(threadId: string, cols: number, rows: number): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/terminal/resize`, {
      method: "POST",
      body: JSON.stringify({ cols, rows }),
    });
  }

  sendTerminalSignal(threadId: string, signal: "SIGINT" | "SIGTERM"): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/terminal/signal`, {
      method: "POST",
      body: JSON.stringify({ signal }),
    });
  }

  clearTerminal(threadId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/terminal/clear`, { method: "POST" });
  }

  closeTerminal(threadId: string): Promise<{ ok: boolean }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/terminal`, { method: "DELETE" });
  }

  getProjectActions(threadId: string): Promise<{ actions: ProjectActionItem[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/project-actions`);
  }

  // --- Artifacts ---
  listArtifacts(params: { threadId?: string; workspaceCwd?: string } = {}): Promise<{ artifacts: ArtifactSummary[] }> {
    const qs = new URLSearchParams();
    if (params.threadId) qs.set("threadId", params.threadId);
    if (params.workspaceCwd) qs.set("cwd", params.workspaceCwd);
    const query = qs.toString();
    return this.request(`/api/artifacts${query ? `?${query}` : ""}`);
  }

  async getArtifact(id: string, version?: number): Promise<ArtifactDetail> {
    const res = await this.request<{ artifact: ArtifactDetail }>(
      `/api/artifacts/${encodeURIComponent(id)}${version ? `?version=${version}` : ""}`,
    );
    return res.artifact;
  }

  async restoreArtifactVersion(id: string, version: number): Promise<ArtifactDetail> {
    const res = await this.request<{ artifact: ArtifactDetail }>(
      `/api/artifacts/${encodeURIComponent(id)}/versions/${Math.floor(version)}/restore`,
      { method: "POST" },
    );
    return res.artifact;
  }

  deleteArtifact(id: string): Promise<{ ok: boolean }> {
    return this.request(`/api/artifacts/${encodeURIComponent(id)}`, { method: "DELETE" });
  }

  forkThread(
    threadId: string,
    input: { upToMessageId?: string | null; title?: string | null; createWorktree?: boolean } = {},
  ): Promise<{ thread: ThreadSummary }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/fork`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  // --- VCS Pull Requests & Issues ---
  listPullRequests(state: "open" | "all" = "open", refresh = false): Promise<{
    pulls: PullRequestInboxItem[];
    totalOpen: number;
    fetchedAt: string;
  }> {
    return this.request(`/api/vcs/pulls?state=${state}${refresh ? "&refresh=1" : ""}`);
  }

  getPullRequestFiles(projectId: string, number: number): Promise<PullRequestFilesDetailResponse> {
    return this.request(`/api/vcs/pulls/${encodeURIComponent(projectId)}/${number}/files`);
  }

  setPullRequestFileViewed(
    projectId: string,
    number: number,
    input: { repo: string; viewed: boolean; files: Array<{ filePath: string; headSha?: string }> },
  ): Promise<{ ok: boolean }> {
    return this.request(`/api/vcs/pulls/${encodeURIComponent(projectId)}/${number}/files/viewed`, {
      method: "PUT",
      body: JSON.stringify(input),
    });
  }

  submitPullRequestReview(
    projectId: string,
    number: number,
    input: { event: "APPROVE" | "COMMENT" | "REQUEST_CHANGES"; body?: string },
  ): Promise<{ ok: boolean }> {
    return this.request(`/api/vcs/pulls/${encodeURIComponent(projectId)}/${number}/review`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  mergePullRequest(projectId: string, number: number, method: "merge" | "squash" | "rebase" = "squash"): Promise<{ ok: boolean }> {
    return this.request(`/api/vcs/pulls/${encodeURIComponent(projectId)}/${number}/merge`, {
      method: "POST",
      body: JSON.stringify({ method }),
    });
  }

  listIssues(state: "open" | "all" = "open", refresh = false): Promise<{
    issues: IssueInboxItem[];
    totalOpen: number;
    fetchedAt: string;
  }> {
    return this.request(`/api/vcs/issues?state=${state}${refresh ? "&refresh=1" : ""}`);
  }

  getIssueDetail(projectId: string, number: number): Promise<IssueDetailResponse> {
    return this.request(`/api/vcs/issues/${encodeURIComponent(projectId)}/${number}`);
  }

  createIssue(
    projectId: string,
    input: { title: string; body?: string },
  ): Promise<{ issue: IssueInboxItem }> {
    return this.request(`/api/vcs/issues/${encodeURIComponent(projectId)}`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  commentIssue(projectId: string, number: number, body: string): Promise<{ ok: boolean }> {
    return this.request(`/api/vcs/issues/${encodeURIComponent(projectId)}/${number}/comments`, {
      method: "POST",
      body: JSON.stringify({ body }),
    });
  }

  updateIssueState(projectId: string, number: number, state: "open" | "closed"): Promise<{ ok: boolean }> {
    return this.request(`/api/vcs/issues/${encodeURIComponent(projectId)}/${number}`, {
      method: "PATCH",
      body: JSON.stringify({ state }),
    });
  }

  // --- Usage ---
  getUsage(days = 30, scope: "all" | "apsis" = "all", sync = false): Promise<UsageAggregationResponse> {
    return this.request(`/api/usage?days=${days}&scope=${scope}${sync ? "&sync=1" : ""}`);
  }

  // --- Settings: Channels & Title Naming ---
  listChannels(): Promise<{ channels: ChannelRecord[] }> {
    return this.request("/api/channels");
  }

  probeAllChannels(): Promise<{ channels: ChannelRecord[] }> {
    return this.request("/api/channels/probe-all", { method: "POST" });
  }

  probeChannel(channelId: string): Promise<{ channel: ChannelRecord; channels: ChannelRecord[] }> {
    return this.request(`/api/channels/${encodeURIComponent(channelId)}/probe`, { method: "POST" });
  }

  createChannel(input: {
    driver: "pi" | "agy" | "claude" | "codex";
    name: string;
    description?: string;
    enabled?: boolean;
    isDefault?: boolean;
    config?: Record<string, unknown>;
  }): Promise<{ channel: ChannelRecord; channels: ChannelRecord[] }> {
    return this.request("/api/channels", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  updateChannel(
    channelId: string,
    patch: { name?: string; description?: string; enabled?: boolean; isDefault?: boolean; config?: Record<string, unknown> },
  ): Promise<{ channel: ChannelRecord; channels: ChannelRecord[] }> {
    return this.request(`/api/channels/${encodeURIComponent(channelId)}`, {
      method: "PATCH",
      body: JSON.stringify(patch),
    });
  }

  setDefaultChannel(channelId: string): Promise<{ channel: ChannelRecord; channels: ChannelRecord[] }> {
    return this.request(`/api/channels/${encodeURIComponent(channelId)}/default`, { method: "POST" });
  }

  deleteChannel(channelId: string): Promise<{ ok: boolean; channels: ChannelRecord[] }> {
    return this.request(`/api/channels/${encodeURIComponent(channelId)}`, { method: "DELETE" });
  }

  getTitleNaming(refresh = false): Promise<{
    settings: ThreadTitleNamingSettings;
    candidates: ThreadTitleCandidateModel[];
  }> {
    return this.request(`/api/settings/title-naming${refresh ? "?refresh=1" : ""}`);
  }

  updateTitleNaming(patch: Partial<ThreadTitleNamingSettings>): Promise<{
    settings: ThreadTitleNamingSettings;
    candidates: ThreadTitleCandidateModel[];
  }> {
    return this.request("/api/settings/title-naming", {
      method: "PUT",
      body: JSON.stringify(patch),
    });
  }

  // --- Settings: Hub Accounts & Quota ---
  getHubAccounts(): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts");
  }

  switchHubAccount(account: string): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts/switch", {
      method: "POST",
      body: JSON.stringify({ account }),
    });
  }

  startHubAccountLogin(label?: string): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts/login/start", {
      method: "POST",
      body: JSON.stringify({ label: label?.trim() || undefined }),
    });
  }

  submitHubAccountLoginCode(code: string): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts/login/submit", {
      method: "POST",
      body: JSON.stringify({ code }),
    });
  }

  cancelHubAccountLogin(): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts/login/cancel", { method: "POST" });
  }

  updateHubAccountLabel(account: string, label: string | null): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts/label", {
      method: "POST",
      body: JSON.stringify({ account, label }),
    });
  }

  removeHubAccount(account: string): Promise<HubAccountsStateResponse> {
    return this.request("/api/hub/accounts/remove", {
      method: "POST",
      body: JSON.stringify({ account }),
    });
  }

  getAgyQuota(force = false): Promise<AgyQuotaResponse> {
    return this.request(`/api/antigravity/quota${force ? "?force=1" : ""}`);
  }

  getLegacyAgyAccounts(): Promise<{
    accounts: Array<{
      id: string;
      email?: string | null;
      label?: string | null;
      enabled?: boolean;
      isDefault?: boolean;
      homePath?: string;
    }>;
    disabledAccounts?: Array<{
      id: string;
      email?: string | null;
      label?: string | null;
    }>;
    defaultAccountId?: string | null;
  }> {
    return this.request("/api/antigravity/accounts");
  }

  setLegacyAgyAccountDefault(accountId: string): Promise<{ ok?: boolean }> {
    return this.request(`/api/antigravity/accounts/${encodeURIComponent(accountId)}/default`, {
      method: "POST",
    });
  }

  toggleLegacyAgyAccount(accountId: string, enable: boolean): Promise<{ ok?: boolean }> {
    return this.request(
      `/api/antigravity/accounts/${encodeURIComponent(accountId)}/${enable ? "enable" : "disable"}`,
      { method: "POST" },
    );
  }

  refreshAgyQuota(accountId?: string): Promise<AgyQuotaResponse> {
    return this.request("/api/antigravity/quota/refresh", {
      method: "POST",
      body: JSON.stringify(accountId ? { accountId } : {}),
    });
  }

  updateAgyQuotaSettings(refreshIntervalMinutes: number): Promise<{ refreshIntervalMinutes: number }> {
    return this.request("/api/antigravity/quota/settings", {
      method: "PUT",
      body: JSON.stringify({ refreshIntervalMinutes }),
    });
  }

  claimAgyQuotaReset(resetId: string): Promise<{ ok: boolean; quotas: AgyQuotaResponse["quotas"] }> {
    return this.request("/api/antigravity/quota/claim-reset", {
      method: "POST",
      body: JSON.stringify({ resetId }),
    });
  }

  // --- Settings: Permissions & Hub Control Plane ---
  getAgyPermissions(): Promise<HubPermissionsState> {
    return this.request("/api/antigravity/permissions");
  }

  updateAgyPermissions(input: {
    globalPreset?: string;
    artifactReviewMode?: string | null;
    grants?: { allow?: string[]; deny?: string[]; ask?: string[] };
  }): Promise<HubPermissionsState> {
    return this.request("/api/antigravity/permissions", {
      method: "PUT",
      body: JSON.stringify(input),
    });
  }

  revokePluginGrant(payload: Record<string, unknown>): Promise<HubPermissionsState> {
    return this.request("/api/antigravity/plugins/grants", {
      method: "DELETE",
      body: JSON.stringify(payload),
    });
  }

  getHubControlPlane(): Promise<HubControlPlaneState> {
    return this.request("/api/antigravity/hub/control-plane");
  }

  updateHubControlPlane(patch: {
    useAiCredits?: boolean;
    responseLanguage?: string | null;
    queuedMessageDeliveryStrategy?: string | null;
  }): Promise<HubControlPlaneState> {
    return this.request("/api/antigravity/hub/control-plane", {
      method: "PUT",
      body: JSON.stringify(patch),
    });
  }

  // --- Settings: Antigravity Runtime, MCP, Plugins, Customizations, Reclaim ---
  getAgyRuntime(): Promise<AntigravityRuntimeResponse> {
    return this.request("/api/antigravity/runtime");
  }

  checkAgyRuntimeUpdate(): Promise<AntigravityRuntimeResponse> {
    return this.request("/api/antigravity/runtime/check-update", { method: "POST" });
  }

  installAgyRuntime(forceUpdate = false): Promise<AntigravityRuntimeResponse> {
    return this.request("/api/antigravity/runtime/install", {
      method: "POST",
      body: JSON.stringify({ forceUpdate }),
    });
  }

  getAgyCapabilities(force = false): Promise<AgyCapabilitiesOverview> {
    return this.request(`/api/antigravity/capabilities${force ? "?force=1" : ""}`);
  }

  addAgyMcpServer(input: {
    name: string;
    transport: "stdio" | "http";
    commandOrUrl: string;
    args?: string[];
  }): Promise<{ ok: boolean }> {
    return this.request("/api/antigravity/mcp", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  toggleAgyMcpServer(name: string, enabled: boolean, hubServerName?: string | null): Promise<{ ok: boolean }> {
    return this.request(`/api/antigravity/mcp/${encodeURIComponent(name)}/toggle`, {
      method: "POST",
      body: JSON.stringify({ enabled, hubServerName: hubServerName || undefined }),
    });
  }

  removeAgyMcpServer(name: string): Promise<{ ok: boolean }> {
    return this.request(`/api/antigravity/mcp/${encodeURIComponent(name)}`, { method: "DELETE" });
  }

  toggleAgyPlugin(name: string, enabled: boolean): Promise<{ ok: boolean }> {
    return this.request(`/api/antigravity/plugins/${encodeURIComponent(name)}/toggle`, {
      method: "POST",
      body: JSON.stringify({ enabled }),
    });
  }

  readAgyCustomization(filePath: string): Promise<AgyCustomizationContent> {
    return this.request(`/api/antigravity/customization?path=${encodeURIComponent(filePath)}`);
  }

  saveAgyCustomization(filePath: string, content: string): Promise<AgyCustomizationContent> {
    return this.request("/api/antigravity/customization", {
      method: "PUT",
      body: JSON.stringify({ path: filePath, content }),
    });
  }

  runAgyStorageReclaim(dryRun = true): Promise<Record<string, unknown>> {
    return this.request("/api/antigravity/storage/reclaim/run", {
      method: "POST",
      body: JSON.stringify({ dryRun }),
    });
  }

  // --- Settings: Host Status, Doctor, Processes, VCS Providers ---
  getHostStatus(): Promise<HostStatusResponse> {
    return this.request("/api/host/status");
  }

  getDoctorReport(): Promise<DoctorReport> {
    return this.request("/api/doctor");
  }

  getProcessReport(): Promise<ProcessReportResponse> {
    return this.request("/api/processes");
  }

  recycleIdleProcesses(): Promise<{ recycledSessions?: number }> {
    return this.request("/api/processes/recycle", {
      method: "POST",
      body: JSON.stringify({}),
    });
  }

  getDatabaseStats(): Promise<DatabaseStatsResponse> {
    return this.request("/api/system/database/stats");
  }

  compactDatabase(input?: DatabaseCompactRequest): Promise<DatabaseCompactResponse> {
    return this.request("/api/system/database/compact", {
      method: "POST",
      body: JSON.stringify(input ?? {}),
      timeoutMs: 60_000,
    });
  }

  getVcsProviders(): Promise<{ providers: VcsProviderStatus[]; fetchedAt: string }> {
    return this.request("/api/vcs/providers");
  }

  updateVcsProvider(
    id: "github" | "gitlab" | "forgejo",
    patch: { enabled?: boolean; host?: string | null; token?: string | null; clearToken?: boolean },
  ): Promise<{ provider: VcsProviderStatus; providers: VcsProviderStatus[] }> {
    return this.request(`/api/vcs/providers/${encodeURIComponent(id)}`, {
      method: "PUT",
      body: JSON.stringify(patch),
    });
  }

  // --- External Session Relay Import ---
  listExternalSessions(
    source: ExternalSessionSource | "all" = "all",
    limit = 40,
  ): Promise<{ sessions: ExternalSessionSummary[] }> {
    return this.request(`/api/external-sessions?source=${encodeURIComponent(source)}&limit=${limit}`);
  }

  importExternalSession(input: {
    source: ExternalSessionSource;
    externalId: string;
    preferHub?: boolean;
    title?: string | null;
    workspaceName?: string | null;
  }): Promise<ExternalSessionImportResult> {
    return this.request("/api/external-sessions/import", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  // --- Scheduled Tasks ---
  listScheduledTasks(): Promise<{ tasks: ScheduledTaskRecord[] }> {
    return this.request("/api/scheduled-tasks");
  }

  createScheduledTask(input: {
    name: string;
    projectId?: string | null;
    cwd: string;
    cronExpr: string;
    actionType: "shell" | "prompt";
    payload: string;
    enabled?: boolean;
    notifyMode?: "always" | "on_error" | "never";
  }): Promise<{ task: ScheduledTaskRecord }> {
    return this.request("/api/scheduled-tasks", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  updateScheduledTask(
    id: string,
    patch: Partial<{
      name: string;
      projectId: string | null;
      cwd: string;
      cronExpr: string;
      actionType: "shell" | "prompt";
      payload: string;
      enabled: boolean;
      notifyMode: "always" | "on_error" | "never";
    }>,
  ): Promise<{ task: ScheduledTaskRecord }> {
    return this.request(`/api/scheduled-tasks/${encodeURIComponent(id)}`, {
      method: "PATCH",
      body: JSON.stringify(patch),
    });
  }

  deleteScheduledTask(id: string): Promise<{ ok: boolean }> {
    return this.request(`/api/scheduled-tasks/${encodeURIComponent(id)}`, { method: "DELETE" });
  }

  runScheduledTaskNow(id: string): Promise<{ run: ScheduledTaskRunRecord }> {
    return this.request(`/api/scheduled-tasks/${encodeURIComponent(id)}/run`, { method: "POST" });
  }

  listScheduledTaskRuns(id: string, limit = 15): Promise<{ runs: ScheduledTaskRunRecord[] }> {
    return this.request(`/api/scheduled-tasks/${encodeURIComponent(id)}/runs?limit=${limit}`);
  }

  // --- Subagents (Agy Hub / Agy ACP / Pi) ---
  getSubagents(threadId: string): Promise<{
    threadId: string;
    parentId: string | null;
    subagents: SubagentSummary[];
  }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/subagents`);
  }

  getSubagentTranscript(
    threadId: string,
    childId: string,
    full = false,
  ): Promise<SubagentTranscript> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/subagent/${encodeURIComponent(childId)}${full ? "?full=1" : ""}`,
    );
  }

  sendSubagentMessage(threadId: string, childId: string, text: string): Promise<{ ok: boolean }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/subagent/${encodeURIComponent(childId)}/message`,
      {
        method: "POST",
        body: JSON.stringify({ text }),
      },
    );
  }

  // --- Milestone 2: Linked Environments Cross-Host Handoff ---
  exportThreadHandoff(
    threadId: string,
    opts?: { includeGit?: boolean; includeUncommitted?: boolean; maxMessages?: number },
  ): Promise<{ bundle: ThreadHandoffBundle }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/handoff/export`, {
      method: "POST",
      body: JSON.stringify(opts ?? {}),
    });
  }

  matchHandoffProjects(input: {
    remoteOriginUrl?: string | null;
    repoFingerprint?: string | null;
    projectName?: string | null;
  }): Promise<{ candidates: HandoffProjectMatchCandidate[] }> {
    return this.request("/api/handoff/match", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  importThreadHandoff(input: {
    bundle: ThreadHandoffBundle;
    targetProjectId?: string | null;
    workspaceMode?: HandoffWorkspaceMode;
    branchName?: string | null;
    channelId?: string | null;
    title?: string | null;
    applyGitChanges?: boolean;
  }): Promise<ThreadHandoffImportResult> {
    return this.request("/api/handoff/import", {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  // --- Milestone 3: Trusted Devices & Remote Localhost Preview ---
  listDevices(): Promise<DevicesListResponse> {
    return this.request("/api/devices");
  }

  revokeDevice(deviceId: string): Promise<{ ok: boolean; devices: DeviceRecord[] }> {
    return this.request(`/api/devices/${encodeURIComponent(deviceId)}`, { method: "DELETE" });
  }

  approveDeviceJoin(
    requestId: string,
    label?: string,
  ): Promise<{
    request: DeviceJoinRequest;
    devices: DeviceRecord[];
    pendingRequests: DeviceJoinRequest[];
  }> {
    return this.request(`/api/devices/join-requests/${encodeURIComponent(requestId)}/approve`, {
      method: "POST",
      body: JSON.stringify(label ? { label } : {}),
    });
  }

  denyDeviceJoin(
    requestId: string,
  ): Promise<{
    request: DeviceJoinRequest;
    pendingRequests: DeviceJoinRequest[];
  }> {
    return this.request(`/api/devices/join-requests/${encodeURIComponent(requestId)}/deny`, {
      method: "POST",
      body: JSON.stringify({}),
    });
  }

  getPreviewPorts(): Promise<{ servers: DiscoveredLocalServer[] }> {
    return this.request("/api/preview/ports");
  }

  createPreviewSession(): Promise<PreviewSessionResponse> {
    return this.request("/api/preview/session", { method: "POST" });
  }

  // --- Hub Live Full-Duplex Voice Call ---
  getHubVoiceHealth(): Promise<HubVoiceHealthResponse> {
    return this.request("/api/antigravity/hub/voice/health");
  }

  // --- Milestone 6: Native Swarm Board (Contract v2) ---
  getThreadHubSwarm(
    threadId: string,
    opts?: { channel?: string; since?: number; before?: number; limit?: number },
  ): Promise<SwarmSnapshot> {
    const qs = new URLSearchParams();
    if (opts?.channel && opts.channel !== "all") qs.set("channel", opts.channel);
    if (typeof opts?.since === "number" && Number.isFinite(opts.since)) qs.set("since", String(Math.trunc(opts.since)));
    if (typeof opts?.before === "number" && Number.isFinite(opts.before)) qs.set("before", String(Math.trunc(opts.before)));
    if (typeof opts?.limit === "number" && Number.isFinite(opts.limit)) qs.set("limit", String(Math.trunc(opts.limit)));
    const q = qs.toString();
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/swarm${q ? `?${q}` : ""}`);
  }

  async getSwarmMemberTranscript(
    threadId: string,
    memberKey: string,
    opts?: { full?: boolean; limit?: number; fallbackConversationId?: string | null },
  ): Promise<SwarmMemberTranscript> {
    const qs = new URLSearchParams();
    if (opts?.full) qs.set("full", "1");
    if (typeof opts?.limit === "number" && Number.isFinite(opts.limit)) {
      qs.set("limit", String(Math.trunc(opts.limit)));
    }
    const q = qs.toString();
    try {
      return await this.request<SwarmMemberTranscript>(
        `/api/threads/${encodeURIComponent(threadId)}/hub/swarm/members/${encodeURIComponent(memberKey)}/transcript${q ? `?${q}` : ""}`,
      );
    } catch (err) {
      if (err instanceof ApiError && err.status === 404 && opts?.fallbackConversationId) {
        return this.getSubagentTranscript(threadId, opts.fallbackConversationId, Boolean(opts.full));
      }
      throw err;
    }
  }

  sendSwarmMessage(
    threadId: string,
    input: { text: string; target?: string; mode?: "steer" | "follow_up" | "auto" },
  ): Promise<{ ok?: boolean; disposition?: string }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/swarm/message`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  resolveSwarmUri(uri: string): Promise<SwarmUriResolveResult> {
    return this.request(`/api/antigravity/hub/swarms/resolve?uri=${encodeURIComponent(uri)}`);
  }

  fetchSwarmScreenshotBlob(
    assetUrl: string,
    signal?: AbortSignal,
  ): Promise<{ blob: Blob; contentType: string }> {
    let relativePath = assetUrl.trim();
    if (/^https?:\/\//i.test(relativePath)) {
      try {
        const u = new URL(relativePath);
        relativePath = `${u.pathname}${u.search}`;
      } catch {
        // keep as-is
      }
    }
    return this.requestBlob(relativePath, signal);
  }

  listHubRecentSwarms(limit = 10): Promise<{ swarms: SwarmSummaryBrief[] }> {
    return this.request(`/api/antigravity/hub/swarms?limit=${Math.max(1, Math.min(20, Math.trunc(limit)))}`);
  }

  getHubSwarmById(
    swarmId: string,
    opts?: { channel?: string; since?: number; before?: number; limit?: number },
  ): Promise<SwarmSnapshot> {
    const qs = new URLSearchParams();
    if (opts?.channel && opts.channel !== "all") qs.set("channel", opts.channel);
    if (typeof opts?.since === "number" && Number.isFinite(opts.since)) qs.set("since", String(Math.trunc(opts.since)));
    if (typeof opts?.before === "number" && Number.isFinite(opts.before)) qs.set("before", String(Math.trunc(opts.before)));
    if (typeof opts?.limit === "number" && Number.isFinite(opts.limit)) qs.set("limit", String(Math.trunc(opts.limit)));
    const q = qs.toString();
    return this.request(`/api/antigravity/hub/swarms/${encodeURIComponent(swarmId)}${q ? `?${q}` : ""}`);
  }

  // --- Hub Side Questions (侧聊) ---
  listHubSideQuestions(threadId: string): Promise<HubSideQuestionsListResponse> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/side-questions`);
  }

  createHubSideQuestion(
    threadId: string,
    input: { question: string; title?: string },
  ): Promise<HubSideQuestionDetailResponse> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/side-questions`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  getHubSideQuestionDetail(threadId: string, sideId: string): Promise<HubSideQuestionDetailResponse> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/hub/side-questions/${encodeURIComponent(sideId)}`,
    );
  }

  sendHubSideQuestionMessage(
    threadId: string,
    sideId: string,
    text: string,
  ): Promise<HubSideQuestionDetailResponse> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/hub/side-questions/${encodeURIComponent(sideId)}/messages`,
      {
        method: "POST",
        body: JSON.stringify({ text }),
      },
    );
  }

  deleteHubSideQuestion(threadId: string, sideId: string): Promise<{ ok: boolean }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/hub/side-questions/${encodeURIComponent(sideId)}`,
      { method: "DELETE" },
    );
  }

  // --- Hub Chapters (章节目录) ---
  getHubChapters(threadId: string): Promise<HubChaptersResponse> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/chapters`);
  }

  // --- Workspace Checkpoints (代码检查点快照与回滚) ---
  listCheckpoints(threadId: string, limit = 50): Promise<{ checkpoints: TurnCheckpointRecord[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/checkpoints?limit=${limit}`);
  }

  createCheckpoint(
    threadId: string,
    label?: string,
  ): Promise<{ checkpoint: TurnCheckpointRecord; checkpoints: TurnCheckpointRecord[] }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/checkpoints`, {
      method: "POST",
      body: JSON.stringify({ label }),
    });
  }

  getCheckpointDiff(threadId: string, checkpointId: string): Promise<CheckpointDiffSummary> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/checkpoints/${encodeURIComponent(checkpointId)}/diff`,
    );
  }

  restoreCheckpoint(
    threadId: string,
    checkpointId: string,
  ): Promise<{
    ok?: boolean;
    restoredCheckpointId?: string;
    safetyCheckpointId?: string | null;
    checkpoints: TurnCheckpointRecord[];
  }> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/checkpoints/${encodeURIComponent(checkpointId)}/restore`,
      { method: "POST" },
    );
  }

  // --- Hub Native Step Revert (步级回退预览与执行) ---
  previewThreadRevert(
    threadId: string,
    input: { messageId: string; conversationOnly: boolean },
  ): Promise<ThreadRevertPreviewResponse> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/revert-preview`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  revertThreadToStep(
    threadId: string,
    input: { messageId: string; conversationOnly: boolean },
  ): Promise<ThreadRevertResultResponse> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/revert`, {
      method: "POST",
      body: JSON.stringify(input),
    });
  }

  // --- Antigravity / Hub Model Catalog ---
  listAntigravityModels(force = false): Promise<{ models: AntigravityModelInfo[] }> {
    return this.request(`/api/antigravity/models${force ? "?force=1" : ""}`);
  }

  // --- Hub Turn Diff, Code Action Diff & Discard Files ---
  getHubCodeActionDiff(threadId: string, stepIndex: number): Promise<HubCodeActionDiffResponse> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/hub/code-action-diff?stepIndex=${Math.floor(stepIndex)}`,
    );
  }

  getHubTurnDiff(threadId: string, stepIndex: number, statsOnly = false): Promise<HubTurnDiffResponse> {
    const qs = `stepIndex=${Math.floor(stepIndex)}${statsOnly ? "&statsOnly=1" : ""}`;
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/turn-diff?${qs}`);
  }

  discardHubFileChanges(threadId: string, paths: string[]): Promise<{ ok?: boolean; discarded?: number }> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/discard-files`, {
      method: "POST",
      body: JSON.stringify({ paths }),
    });
  }

  // --- Hub Battle Mode (Best-of-N Multi-Model Isolated Worktree Arena) ---
  startHubBattle(
    threadId: string,
    input: {
      prompt: string;
      models: string[];
      cloneStrategy?: "overlay" | "clone";
      forkAtStepIndex?: number;
    },
  ): Promise<HubBattleState> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/battle/start`, {
      method: "POST",
      body: JSON.stringify(input),
      timeoutMs: 60_000,
    });
  }

  getHubBattleState(threadId: string): Promise<HubBattleState> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/battle`);
  }

  getHubBattleArmDiff(threadId: string, armId: string): Promise<HubBattleWorktreeDiffResult> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/hub/battle/${encodeURIComponent(armId)}/diff`,
    );
  }

  eliminateHubBattleArm(threadId: string, armId: string): Promise<HubBattleState> {
    return this.request(
      `/api/threads/${encodeURIComponent(threadId)}/hub/battle/${encodeURIComponent(armId)}/eliminate`,
      { method: "POST" },
    );
  }

  endHubBattle(
    threadId: string,
    input: {
      winnerConversationId?: string | null;
      endType: "winner" | "tie" | "kill" | "skip";
      mergeStrategy?: "safe_merge" | "overwrite" | "merge_with_conflicts" | "discard";
      forceStopRunning?: boolean;
    },
  ): Promise<HubBattleEndResult> {
    return this.request(`/api/threads/${encodeURIComponent(threadId)}/hub/battle/end`, {
      method: "POST",
      body: JSON.stringify(input),
      timeoutMs: 60_000,
    });
  }

  // --- Authenticated Binary / Media Blob Fetch ---
  private async requestBlob(
    path: string,
    signal?: AbortSignal,
  ): Promise<{ blob: Blob; contentType: string }> {
    const headers = new Headers();
    if (this.token) {
      headers.set("Authorization", `Bearer ${this.token}`);
    }
    const res = await fetch(this.urlFor(path), { headers, signal });
    if (!res.ok) {
      const text = await res.text().catch(() => "");
      let msg = text;
      try {
        const parsed = JSON.parse(text) as { error?: unknown };
        if (typeof parsed.error === "string") msg = parsed.error;
      } catch {
        // non-json error body
      }
      throw new ApiError(msg || `HTTP ${res.status}`, res.status);
    }
    const blob = await res.blob();
    return {
      blob,
      contentType: res.headers.get("content-type") || blob.type || "application/octet-stream",
    };
  }

  fetchWorkspaceRawBlob(
    threadId: string,
    relPath: string,
    signal?: AbortSignal,
  ): Promise<{ blob: Blob; contentType: string }> {
    return this.requestBlob(
      `/api/threads/${encodeURIComponent(threadId)}/files/raw?path=${encodeURIComponent(relPath)}`,
      signal,
    );
  }

  fetchAttachmentBlob(
    attachmentId: string,
    signal?: AbortSignal,
    threadId?: string | null,
  ): Promise<{ blob: Blob; contentType: string }> {
    const query = threadId ? `?threadId=${encodeURIComponent(threadId)}` : "";
    return this.requestBlob(`/api/attachments/${encodeURIComponent(attachmentId)}${query}`, signal);
  }

  fetchProjectFaviconBlob(
    projectId: string,
    signal?: AbortSignal,
  ): Promise<{ blob: Blob; contentType: string }> {
    return this.requestBlob(`/api/projects/${encodeURIComponent(projectId)}/favicon`, signal);
  }
}
