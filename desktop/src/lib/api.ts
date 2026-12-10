import type {
  AttachmentRef,
  BootstrapPayload,
  CodeSearchMatch,
  DesktopBridgeHttpRequest,
  FileEntry,
  FilePreview,
  GitDiffFile,
  GitStatusReport,
  TerminalSnapshot,
  ThinkingLevel,
  ThreadDetail,
  ThreadEngine,
  ThreadMessage,
  ThreadSummary,
} from "../types";
import { normalizeBaseUrl } from "./pairing";

export class ApiError extends Error {
  readonly status: number;
  constructor(message: string, status = 0) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

async function rawRequest<T>(req: DesktopBridgeHttpRequest): Promise<T> {
  if (window.apsisDesktop) {
    const res = await window.apsisDesktop.request(req);
    if (!res.ok) {
      const errObj = res.json as { error?: string } | null;
      throw new ApiError(errObj?.error || res.error || `HTTP ${res.status}`, res.status);
    }
    return (res.json ?? {}) as T;
  }

  const headers: Record<string, string> = { ...(req.headers ?? {}) };
  let body: BodyInit | undefined;
  if (req.upload) {
    const form = new FormData();
    const binStr = atob(req.upload.base64);
    const bytes = new Uint8Array(binStr.length);
    for (let i = 0; i < binStr.length; i += 1) bytes[i] = binStr.charCodeAt(i);
    form.append(
      req.upload.fieldName || "file",
      new Blob([bytes], { type: req.upload.mimeType }),
      req.upload.filename,
    );
    body = form;
  } else if (req.body !== undefined && req.method && req.method !== "GET" && req.method !== "HEAD") {
    body = typeof req.body === "string" ? req.body : JSON.stringify(req.body);
    if (!headers["Content-Type"]) headers["Content-Type"] = "application/json";
  }

  const res = await fetch(req.url, { method: req.method ?? "GET", headers, body });
  const text = await res.text();
  let json: unknown = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  if (!res.ok) {
    const errObj = json as { error?: string } | null;
    throw new ApiError(errObj?.error || `HTTP ${res.status}`, res.status);
  }
  return (json ?? {}) as T;
}

export async function probeHostHealth(
  baseUrl: string,
  accessToken?: string,
): Promise<{ ok: boolean; hostname: string; environmentId: string; version: string; latencyMs: number }> {
  const clean = normalizeBaseUrl(baseUrl);
  const start = performance.now();
  const headers: Record<string, string> = {};
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`;
  const data = await rawRequest<{
    ok: boolean;
    hostname?: string;
    environmentId?: string;
    version?: string;
  }>({
    url: `${clean}/health`,
    method: "GET",
    headers,
    timeoutMs: 6000,
  });
  return {
    ok: Boolean(data.ok),
    hostname: data.hostname || "",
    environmentId: data.environmentId || "",
    version: data.version || "",
    latencyMs: Math.max(1, Math.round(performance.now() - start)),
  };
}

export async function exchangePairingCode(
  baseUrl: string,
  code: string,
  deviceLabel = "Windows Desktop",
): Promise<{
  environmentId: string;
  hostname: string;
  deviceId: string;
  label: string;
  accessToken: string;
}> {
  const clean = normalizeBaseUrl(baseUrl);
  return rawRequest({
    url: `${clean}/api/pair/exchange`,
    method: "POST",
    body: { code: code.trim(), deviceLabel },
    timeoutMs: 12000,
  });
}

export class DaemonApiClient {
  readonly baseUrl: string;
  readonly accessToken: string;

  constructor(baseUrl: string, accessToken: string) {
    this.baseUrl = normalizeBaseUrl(baseUrl);
    this.accessToken = accessToken.trim();
  }

  private call<T>(path: string, init: Omit<DesktopBridgeHttpRequest, "url"> = {}): Promise<T> {
    return rawRequest<T>({
      ...init,
      url: `${this.baseUrl}${path}`,
      headers: {
        Authorization: `Bearer ${this.accessToken}`,
        ...(init.headers ?? {}),
      },
    });
  }

  getBootstrap(includeArchived = false): Promise<BootstrapPayload> {
    return this.call(`/api/bootstrap${includeArchived ? "?archived=1" : ""}`);
  }

  browseFolders(dirPath?: string): Promise<{
    currentPath: string;
    parentPath: string | null;
    entries: { name: string; fullPath: string; isGitRepo: boolean }[];
  }> {
    const qs = dirPath ? `?path=${encodeURIComponent(dirPath)}` : "";
    return this.call(`/api/fs/browse${qs}`);
  }

  createProject(rootPath: string, name?: string): Promise<{ project: { id: string; name: string; rootPath: string } }> {
    return this.call("/api/projects", { method: "POST", body: { rootPath, name } });
  }

  createThread(input: {
    projectId?: string | null;
    title?: string;
    cwd?: string;
    createWorktreeBranch?: string | null;
    engine?: ThreadEngine;
    channelId?: string | null;
    agyAccount?: string | null;
    provider?: string | null;
    modelId?: string | null;
    thinkingLevel?: ThinkingLevel;
  }): Promise<{ thread: ThreadSummary }> {
    return this.call("/api/threads", { method: "POST", body: input });
  }

  getThread(threadId: string, limit = 80): Promise<ThreadDetail> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}?limit=${limit}`);
  }

  getOlderMessages(
    threadId: string,
    cursor: { before: string; beforeId: string },
    limit = 40,
  ): Promise<{ messages: ThreadMessage[]; hasMoreHistory: boolean; totalMessages: number }> {
    const qs = new URLSearchParams({
      limit: String(limit),
      before: cursor.before,
      beforeId: cursor.beforeId,
    });
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/messages?${qs.toString()}`);
  }

  patchThread(
    threadId: string,
    patch: { title?: string; pinned?: boolean; archived?: boolean },
  ): Promise<{ thread: ThreadSummary }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}`, { method: "PATCH", body: patch });
  }

  deleteThread(threadId: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}`, { method: "DELETE" });
  }

  sendMessage(
    threadId: string,
    text: string,
    options?: { mode?: "auto" | "steer" | "follow_up"; attachmentIds?: string[] },
  ): Promise<{ message?: ThreadMessage }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/messages`, {
      method: "POST",
      body: {
        text,
        mode: options?.mode ?? "auto",
        attachmentIds: options?.attachmentIds,
      },
      timeoutMs: 30000,
    });
  }

  abortThread(threadId: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/abort`, { method: "POST" });
  }

  compactThread(threadId: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/compact`, {
      method: "POST",
      timeoutMs: 60000,
    });
  }

  clearThread(threadId: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/clear`, { method: "POST" });
  }

  updateModel(
    threadId: string,
    patch: { provider?: string; modelId?: string; thinkingLevel?: ThinkingLevel },
  ): Promise<unknown> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/model`, { method: "POST", body: patch });
  }

  updateMode(threadId: string, mode: string): Promise<unknown> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/mode`, { method: "POST", body: { mode } });
  }

  updatePermission(threadId: string, policy: "follow" | "auto" | "ask"): Promise<unknown> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/permission`, {
      method: "POST",
      body: { policy },
    });
  }

  respondUiRequest(
    threadId: string,
    payload: { requestId: string; value?: string; confirmed?: boolean; cancelled?: boolean },
  ): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/ui-response`, {
      method: "POST",
      body: payload,
    });
  }

  uploadAttachment(filename: string, mimeType: string, base64: string): Promise<{ attachment: AttachmentRef }> {
    return this.call("/api/attachments", {
      method: "POST",
      upload: { fieldName: "file", filename, mimeType, base64 },
      timeoutMs: 45000,
    });
  }

  getAttachmentUrl(attachmentId: string): string {
    return `${this.baseUrl}/api/attachments/${encodeURIComponent(attachmentId)}?token=${encodeURIComponent(this.accessToken)}`;
  }

  // --- Git ---

  getGitStatus(threadId: string): Promise<{ status: GitStatusReport; branches: string[] }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/status`);
  }

  getGitDiff(threadId: string): Promise<{ files: GitDiffFile[] }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/diff`);
  }

  stageGitFile(threadId: string, path: string, unstage = false): Promise<{ ok: boolean; status: GitStatusReport }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/stage`, {
      method: "POST",
      body: { path, unstage },
    });
  }

  commitGit(threadId: string, message: string, stagedOnly = false): Promise<{ ok: boolean; hash?: string }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/commit`, {
      method: "POST",
      body: { message, stagedOnly },
    });
  }

  checkoutGitBranch(threadId: string, branch: string, create = false): Promise<{ ok: boolean; branch: string }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/checkout`, {
      method: "POST",
      body: { branch, create },
    });
  }

  pullGit(threadId: string): Promise<{ ok: boolean; output?: string }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/pull`, { method: "POST", body: { rebase: true } });
  }

  pushGit(threadId: string): Promise<{ ok: boolean; output?: string }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/push`, { method: "POST", body: {} });
  }

  discardGitFile(threadId: string, path: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/git/discard`, { method: "POST", body: { path } });
  }

  // --- Files ---

  getFileTree(threadId: string, relPath = ""): Promise<{ root: string; path: string; entries: FileEntry[] }> {
    const qs = relPath ? `?path=${encodeURIComponent(relPath)}` : "";
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/files/tree${qs}`);
  }

  getFileContent(threadId: string, relPath: string): Promise<FilePreview> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/files/content?path=${encodeURIComponent(relPath)}`);
  }

  saveFileContent(
    threadId: string,
    path: string,
    content: string,
    expectedSha256?: string | null,
  ): Promise<{ ok: boolean; sha256: string; sizeBytes: number }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/files/content`, {
      method: "PUT",
      body: { path, content, expectedSha256 },
    });
  }

  grepFiles(threadId: string, query: string): Promise<{ matches: CodeSearchMatch[]; truncated: boolean }> {
    return this.call(
      `/api/threads/${encodeURIComponent(threadId)}/files/grep?q=${encodeURIComponent(query)}&limit=60`,
    );
  }

  // --- Terminal ---

  openTerminal(threadId: string, cols = 100, rows = 28, restart = false): Promise<TerminalSnapshot> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/terminal/open`, {
      method: "POST",
      body: { cols, rows, restart },
    });
  }

  sendTerminalInput(threadId: string, data: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/terminal/input`, {
      method: "POST",
      body: { data },
    });
  }

  resizeTerminal(threadId: string, cols: number, rows: number): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/terminal/resize`, {
      method: "POST",
      body: { cols, rows },
    });
  }

  sendTerminalSignal(threadId: string, signal: "SIGINT" | "SIGTERM"): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/terminal/signal`, {
      method: "POST",
      body: { signal },
    });
  }

  clearTerminal(threadId: string): Promise<{ ok: boolean }> {
    return this.call(`/api/threads/${encodeURIComponent(threadId)}/terminal/clear`, { method: "POST" });
  }

  // --- Usage & Host ---

  getHostStatus(): Promise<Record<string, unknown>> {
    return this.call("/api/host/status");
  }

  getUsage(days = 14): Promise<Record<string, unknown>> {
    return this.call(`/api/usage?days=${days}`);
  }
}
