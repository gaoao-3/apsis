import type {
  GitHubCreatePrResult,
  GitHubMergePrResult,
  GitHubPrChecksSummary,
  GitHubPrCommentItem,
  GitHubPrFileItem,
  GitHubPrFilesResponse,
  GitHubPrItem,
  GitHubRepoPullsResult,
  GitHubRunFailedLogResponse,
  GitHubWorkflowRunItem,
} from "../github/GitHubService.ts";
import {
  normalizeHostBaseUrl,
  readCurrentGitBranch,
  readLatestCommitFallback,
} from "./remoteUrlParser.ts";
import type {
  VcsAdapterContext,
  VcsCreateIssueInput,
  VcsCreateIssueResult,
  VcsCreatePrInput,
  VcsIssueCommentItem,
  VcsIssueDetailResult,
  VcsIssueItem,
  VcsIssueStateTarget,
  VcsPostCommentResult,
  VcsPrReviewEvent,
  VcsProviderAdapter,
  VcsRepoIssuesResult,
  VcsRerunRunResult,
  VcsSubmitPrReviewResult,
  VcsThreadOverviewResponse,
  VcsUpdateIssueStateResult,
  VcsUpdatePrDraftResult,
} from "./vcsAdapterTypes.ts";

export type VcsFetchFn = typeof fetch;

export interface GitLabAdapterOptions {
  readonly resolveToken: () => string | null;
  readonly resolveHost: () => string | null;
  readonly fetchFn?: VcsFetchFn;
  readonly readCurrentBranch?: (cwd: string) => Promise<string | null>;
}

function mapGitLabPipelineStatus(rawStatus: unknown): GitHubPrChecksSummary {
  const s = String(rawStatus ?? "").toLowerCase();
  if (!s) return { pass: 0, fail: 0, pending: 0, state: "none" };
  if (s === "success") return { pass: 1, fail: 0, pending: 0, state: "success" };
  if (s === "failed" || s === "canceled" || s === "cancelled") {
    return { pass: 0, fail: 1, pending: 0, state: "failure" };
  }
  if (s === "running" || s === "pending" || s === "created" || s === "preparing" || s === "waiting_for_resource") {
    return { pass: 0, fail: 0, pending: 1, state: "pending" };
  }
  return { pass: 0, fail: 0, pending: 0, state: "none" };
}

function mapGitLabState(raw: unknown): string {
  const s = String(raw ?? "opened").toLowerCase();
  if (s === "opened") return "OPEN";
  if (s === "merged") return "MERGED";
  if (s === "closed") return "CLOSED";
  return s.toUpperCase();
}

function countDiffLines(diff: string): { additions: number; deletions: number } {
  let additions = 0;
  let deletions = 0;
  for (const line of diff.split(/\r?\n/)) {
    if (line.startsWith("+++") || line.startsWith("---")) continue;
    if (line.startsWith("+")) additions += 1;
    else if (line.startsWith("-")) deletions += 1;
  }
  return { additions, deletions };
}

function mapGitLabMr(raw: Record<string, unknown>): GitHubPrItem {
  const authorObj = raw.author && typeof raw.author === "object" ? (raw.author as Record<string, unknown>) : null;
  const pipelineObj =
    raw.head_pipeline && typeof raw.head_pipeline === "object"
      ? (raw.head_pipeline as Record<string, unknown>)
      : raw.pipeline && typeof raw.pipeline === "object"
        ? (raw.pipeline as Record<string, unknown>)
        : null;
  const labels = Array.isArray(raw.labels)
    ? raw.labels.map((l) => String(l ?? "").trim()).filter(Boolean)
    : [];
  const headSha = typeof raw.sha === "string" && raw.sha.trim() ? raw.sha.trim() : null;
  const changesCountNum = Number.parseInt(String(raw.changes_count ?? "0").replace(/\+$/, ""), 10);
  return {
    number: Number(raw.iid ?? raw.id ?? 0),
    title: String(raw.title ?? ""),
    state: mapGitLabState(raw.state),
    isDraft: Boolean(raw.draft ?? raw.work_in_progress),
    headRefName: String(raw.source_branch ?? ""),
    baseRefName: String(raw.target_branch ?? ""),
    ...(headSha ? { headSha } : {}),
    author: String(authorObj?.username ?? authorObj?.name ?? ""),
    ...(labels.length > 0 ? { labels } : {}),
    url: String(raw.web_url ?? ""),
    updatedAt: String(raw.updated_at ?? ""),
    additions: 0,
    deletions: 0,
    changedFiles: Number.isFinite(changesCountNum) && changesCountNum > 0 ? changesCountNum : 0,
    reviewDecision: null,
    checks: mapGitLabPipelineStatus(pipelineObj?.status),
  };
}

function mapGitLabIssue(raw: Record<string, unknown>): VcsIssueItem {
  const authorObj = raw.author && typeof raw.author === "object" ? (raw.author as Record<string, unknown>) : null;
  const labels = Array.isArray(raw.labels)
    ? raw.labels.map((l) => String(l ?? "").trim()).filter(Boolean)
    : [];
  const assignees = Array.isArray(raw.assignees)
    ? raw.assignees
        .map((a) => String((a as { username?: unknown; name?: unknown })?.username ?? (a as { name?: unknown })?.name ?? "").trim())
        .filter(Boolean)
    : [];
  const desc = String(raw.description ?? "").replace(/\s+/g, " ").trim();
  return {
    number: Number(raw.iid ?? raw.id ?? 0),
    title: String(raw.title ?? ""),
    state: mapGitLabState(raw.state),
    author: String(authorObj?.username ?? authorObj?.name ?? ""),
    labels,
    assignees,
    commentsCount: Number(raw.user_notes_count ?? 0),
    url: String(raw.web_url ?? ""),
    updatedAt: String(raw.updated_at ?? ""),
    createdAt: String(raw.created_at ?? ""),
    bodyPreview: desc.slice(0, 180),
  };
}

/**
 * Wave P3: GitLab REST API v4 适配器（零 CLI 依赖，原生支持自建 GitLab 与多级子组仓库）。
 */
export class GitLabVcsAdapter implements VcsProviderAdapter {
  readonly providerId = "gitlab" as const;
  private readonly options: GitLabAdapterOptions;
  private readonly fetchFn: VcsFetchFn;

  constructor(options: GitLabAdapterOptions) {
    this.options = options;
    this.fetchFn = options.fetchFn ?? fetch;
  }

  private resolveBaseUrl(ctx: VcsAdapterContext): string {
    const configured = this.options.resolveHost();
    if (configured && configured.trim()) {
      return normalizeHostBaseUrl(configured, ctx.remote.host);
    }
    return ctx.remote.webBaseUrl;
  }

  private async requestJson<T>(ctx: VcsAdapterContext, apiPath: string, init?: RequestInit): Promise<T> {
    const token = this.options.resolveToken()?.trim() || "";
    const base = this.resolveBaseUrl(ctx);
    const url = `${base}/api/v4${apiPath}`;
    const headers: Record<string, string> = {
      Accept: "application/json",
      ...(init?.body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { "PRIVATE-TOKEN": token } : {}),
    };
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 16_000);
    try {
      const res = await this.fetchFn(url, {
        ...init,
        headers: { ...headers, ...(init?.headers as Record<string, string> | undefined) },
        signal: controller.signal,
      });
      if (!res.ok) {
        const text = await res.text().catch(() => "");
        if (res.status === 401 || res.status === 403) {
          throw new Error("GitLab 认证失败，请在「设置 → 版本控制」中配置有效的 GitLab Token");
        }
        throw new Error(`GitLab API HTTP ${res.status}${text ? `: ${text.slice(0, 160)}` : ""}`);
      }
      return (await res.json()) as T;
    } finally {
      clearTimeout(timer);
    }
  }

  private buildRepoMeta(ctx: VcsAdapterContext) {
    const base = this.resolveBaseUrl(ctx);
    return {
      nameWithOwner: ctx.remote.repoPath,
      defaultBranch: "main",
      url: `${base}/${ctx.remote.repoPath}`,
    };
  }

  async listPullRequestsForRepo(
    ctx: VcsAdapterContext,
    state: "open" | "all" = "open",
    limit = 20,
  ): Promise<GitHubRepoPullsResult> {
    const repo = this.buildRepoMeta(ctx);
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const glState = state === "all" ? "all" : "opened";
    const safeLimit = Math.max(1, Math.min(40, Math.floor(limit)));
    try {
      const arr = await this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/projects/${encodedProject}/merge_requests?state=${glState}&order_by=updated_at&sort=desc&per_page=${safeLimit}`,
      );
      const prs = (Array.isArray(arr) ? arr : []).map(mapGitLabMr);
      return { available: true, reason: null, repo, prs };
    } catch (err) {
      return {
        available: false,
        reason: err instanceof Error ? err.message : "读取 GitLab Merge Requests 失败",
        repo,
        prs: [],
      };
    }
  }

  async getPullRequestFiles(ctx: VcsAdapterContext, prNumber: number): Promise<GitHubPrFilesResponse> {
    const repo = this.buildRepoMeta(ctx);
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const [raw, rawNotes] = await Promise.all([
      this.requestJson<Record<string, unknown>>(
        ctx,
        `/projects/${encodedProject}/merge_requests/${prNumber}/changes`,
      ),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/projects/${encodedProject}/merge_requests/${prNumber}/notes?per_page=50&sort=asc`,
      ).catch(() => []),
    ]);
    const comments: GitHubPrCommentItem[] = (Array.isArray(rawNotes) ? rawNotes : [])
      .filter((n) => n && n.system !== true && typeof n.body === "string" && n.body.trim().length > 0)
      .slice(-50)
      .map((n, idx) => {
        const authorObj = n.author && typeof n.author === "object" ? (n.author as Record<string, unknown>) : null;
        return {
          id: String(n.id ?? `gl-n-${idx}`),
          author: String(authorObj?.username ?? authorObj?.name ?? "member"),
          body: String(n.body ?? "").trim().slice(0, 4_000),
          createdAt: String(n.created_at ?? ""),
          url: null,
          reviewState: null,
        };
      });
    const mappedPr = mapGitLabMr(raw);
    const headSha = mappedPr.headSha ?? String(raw.sha ?? "").trim();
    const rawChanges = Array.isArray(raw.changes) ? (raw.changes as Array<Record<string, unknown>>) : [];
    const MAX_PATCH_CHARS = 60_000;
    let totalAdd = 0;
    let totalDel = 0;
    const files: GitHubPrFileItem[] = rawChanges.slice(0, 100).map((ch) => {
      const rawDiff = typeof ch.diff === "string" ? ch.diff : "";
      const truncated = rawDiff.length > MAX_PATCH_CHARS;
      const patch = truncated ? rawDiff.slice(0, MAX_PATCH_CHARS) : rawDiff;
      const { additions, deletions } = countDiffLines(rawDiff);
      totalAdd += additions;
      totalDel += deletions;
      const status = ch.new_file
        ? "added"
        : ch.deleted_file
          ? "deleted"
          : ch.renamed_file
            ? "renamed"
            : "modified";
      return {
        path: String(ch.new_path ?? ch.old_path ?? ""),
        previousPath: ch.renamed_file && ch.old_path ? String(ch.old_path) : null,
        status,
        additions,
        deletions,
        blobSha: `${headSha}:${String(ch.new_path ?? "")}`,
        patch,
        truncated,
      };
    });
    return {
      repo,
      pr: {
        ...mappedPr,
        additions: totalAdd,
        deletions: totalDel,
        changedFiles: files.length,
        body: String(raw.description ?? "").slice(0, 6_000),
      },
      headSha,
      files,
      comments,
      fetchedAt: new Date().toISOString(),
    };
  }

  async mergePr(
    ctx: VcsAdapterContext,
    prNumber: number,
    method: "squash" | "merge" | "rebase" = "squash",
  ): Promise<GitHubMergePrResult> {
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/merge_requests/${prNumber}/merge`,
      {
        method: "PUT",
        body: JSON.stringify({ squash: method === "squash" }),
      },
    );
    return {
      ok: true,
      number: prNumber,
      method,
      message: `GitLab MR !${prNumber} 已按 ${method} 合并`,
    };
  }

  async listIssuesForRepo(
    ctx: VcsAdapterContext,
    state: "open" | "all" = "open",
    limit = 25,
  ): Promise<VcsRepoIssuesResult> {
    const repo = this.buildRepoMeta(ctx);
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const glState = state === "all" ? "all" : "opened";
    const safeLimit = Math.max(1, Math.min(40, Math.floor(limit)));
    try {
      const arr = await this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/projects/${encodedProject}/issues?state=${glState}&order_by=updated_at&sort=desc&per_page=${safeLimit}`,
      );
      const issues = (Array.isArray(arr) ? arr : []).map(mapGitLabIssue);
      return { available: true, reason: null, repo, issues };
    } catch (err) {
      return {
        available: false,
        reason: err instanceof Error ? err.message : "读取 GitLab Issues 失败",
        repo,
        issues: [],
      };
    }
  }

  async getIssueDetail(ctx: VcsAdapterContext, issueNumber: number): Promise<VcsIssueDetailResult> {
    const repo = this.buildRepoMeta(ctx);
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const [rawIssue, rawNotes] = await Promise.all([
      this.requestJson<Record<string, unknown>>(ctx, `/projects/${encodedProject}/issues/${issueNumber}`),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/projects/${encodedProject}/issues/${issueNumber}/notes?sort=asc&per_page=40`,
      ).catch(() => []),
    ]);
    const mapped = mapGitLabIssue(rawIssue);
    const comments: VcsIssueCommentItem[] = (Array.isArray(rawNotes) ? rawNotes : [])
      .filter((n) => !n.system)
      .map((n, idx) => {
        const a = n.author && typeof n.author === "object" ? (n.author as Record<string, unknown>) : null;
        return {
          id: String(n.id ?? `gl-n-${idx}`),
          author: String(a?.username ?? a?.name ?? ""),
          body: String(n.body ?? "").slice(0, 6_000),
          createdAt: String(n.created_at ?? ""),
          url: null,
        };
      });
    return {
      repo,
      issue: {
        ...mapped,
        body: String(rawIssue.description ?? "").slice(0, 16_000),
      },
      comments,
      fetchedAt: new Date().toISOString(),
    };
  }

  async getOverview(ctx: VcsAdapterContext): Promise<VcsThreadOverviewResponse> {
    const fetchedAt = new Date().toISOString();
    const readBranch = this.options.readCurrentBranch ?? readCurrentGitBranch;
    const [currentBranch, pullsRes, pipelines] = await Promise.all([
      readBranch(ctx.cwd),
      this.listPullRequestsForRepo(ctx, "open", 15),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/projects/${encodeURIComponent(ctx.remote.repoPath)}/pipelines?per_page=10`,
      ).catch(() => []),
    ]);

    if (!pullsRes.available) {
      return {
        provider: "gitlab",
        available: false,
        reason: pullsRes.reason,
        repo: pullsRes.repo,
        currentBranch,
        currentBranchPr: null,
        prs: [],
        runs: [],
        fetchedAt,
      };
    }

    const runs: GitHubWorkflowRunItem[] = (Array.isArray(pipelines) ? pipelines : []).map((p) => {
      const rawStatus = String(p.status ?? "").toLowerCase();
      const conclusion =
        rawStatus === "success"
          ? "success"
          : rawStatus === "failed"
            ? "failure"
            : rawStatus === "canceled" || rawStatus === "cancelled"
              ? "cancelled"
              : "";
      const status =
        rawStatus === "running" || rawStatus === "pending" || rawStatus === "created"
          ? "in_progress"
          : "completed";
      const id = Number(p.id ?? 0);
      return {
        databaseId: id,
        displayTitle: `Pipeline #${id}`,
        workflowName: "GitLab CI",
        headBranch: String(p.ref ?? ""),
        headSha: String(p.sha ?? "").slice(0, 12),
        status,
        conclusion,
        event: String(p.source ?? "push"),
        createdAt: String(p.created_at ?? ""),
        updatedAt: String(p.updated_at ?? p.created_at ?? ""),
        url: String(p.web_url ?? ""),
      };
    });

    const currentBranchPr = currentBranch
      ? pullsRes.prs.find((p) => p.headRefName === currentBranch) ?? null
      : null;

    return {
      provider: "gitlab",
      available: true,
      reason: null,
      repo: pullsRes.repo,
      currentBranch,
      currentBranchPr,
      prs: pullsRes.prs,
      runs,
      fetchedAt,
    };
  }

  async createPr(ctx: VcsAdapterContext, input: VcsCreatePrInput): Promise<GitHubCreatePrResult> {
    const readBranch = this.options.readCurrentBranch ?? readCurrentGitBranch;
    const sourceBranch = await readBranch(ctx.cwd);
    if (!sourceBranch) {
      throw new Error("当前处于游离 HEAD，请先切换到功能分支后再创建 Merge Request");
    }
    const fallback = await readLatestCommitFallback(ctx.cwd);
    const rawTitle = (input.title ?? "").trim() || fallback.title;
    if (!rawTitle) {
      throw new Error("请填写 Merge Request 标题");
    }
    const title = input.draft && !/^draft:/i.test(rawTitle) ? `Draft: ${rawTitle}` : rawTitle;
    const description = (input.body ?? "").trim() || fallback.body;
    const targetBranch = (input.base ?? "").trim() || "main";
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/merge_requests`,
      {
        method: "POST",
        body: JSON.stringify({
          source_branch: sourceBranch,
          target_branch: targetBranch,
          title,
          description,
        }),
      },
    );
    const iid = Number(created.iid ?? 0) || null;
    const url = String(created.web_url ?? "");
    return {
      ok: true,
      url,
      number: iid,
      title: String(created.title ?? title),
      message: iid ? `GitLab MR !${iid} 已创建` : "GitLab MR 已创建",
    };
  }

  async postPrComment(ctx: VcsAdapterContext, prNumber: number, body: string): Promise<VcsPostCommentResult> {
    const cleanBody = body.trim();
    if (!cleanBody) throw new Error("评论内容不能为空");
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/merge_requests/${prNumber}/notes`,
      {
        method: "POST",
        body: JSON.stringify({ body: cleanBody }),
      },
    );
    const authorObj = created.author && typeof created.author === "object" ? (created.author as Record<string, unknown>) : null;
    return {
      ok: true,
      comment: {
        id: String(created.id ?? `gl-mr-c-${Date.now()}`),
        author: String(authorObj?.username ?? authorObj?.name ?? "me"),
        body: String(created.body ?? cleanBody),
        createdAt: String(created.created_at ?? new Date().toISOString()),
        url: null,
      },
    };
  }

  async getRunFailedLog(ctx: VcsAdapterContext, runId: number): Promise<GitHubRunFailedLogResponse> {
    if (!Number.isInteger(runId) || runId <= 0) {
      throw new Error("非法的 Pipeline ID");
    }
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const [pipeline, jobs] = await Promise.all([
      this.requestJson<Record<string, unknown>>(ctx, `/projects/${encodedProject}/pipelines/${runId}`).catch(
        () => ({} as Record<string, unknown>),
      ),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/projects/${encodedProject}/pipelines/${runId}/jobs?scope[]=failed&per_page=10`,
      ).catch(() => []),
    ]);
    const failedJobsList = Array.isArray(jobs) ? jobs : [];
    const failedJobs = failedJobsList.map((j) => ({
      name: String(j.name ?? `Job #${j.id ?? ""}`),
      status: String(j.status ?? "failed"),
      conclusion: String(j.failure_reason ?? j.status ?? "failure"),
    }));

    let logTail = "";
    const firstJobId = Number(failedJobsList[0]?.id ?? 0);
    if (firstJobId > 0) {
      const base = this.resolveBaseUrl(ctx);
      const token = this.options.resolveToken()?.trim();
      const headers: Record<string, string> = {};
      if (token) headers["PRIVATE-TOKEN"] = token;
      const fetchFn = this.options.fetchFn ?? fetch;
      try {
        const res = await fetchFn(`${base}/api/v4/projects/${encodedProject}/jobs/${firstJobId}/trace`, {
          headers,
          signal: AbortSignal.timeout(15_000),
        });
        if (res.ok) {
          const rawTrace = await res.text();
          // eslint-disable-next-line no-control-regex
          logTail = rawTrace.replace(/\x1b\[[0-9;]*[A-Za-z]/g, "").trim();
        }
      } catch {
        // fallback below
      }
    }
    const MAX_LOG = 12_000;
    let truncated = false;
    if (logTail.length > MAX_LOG) {
      logTail = logTail.slice(-MAX_LOG);
      truncated = true;
    }
    return {
      runId,
      displayTitle: `Pipeline #${runId}`,
      workflowName: "GitLab CI",
      headBranch: String(pipeline.ref ?? ""),
      headSha: String(pipeline.sha ?? "").slice(0, 12),
      conclusion: String(pipeline.status ?? "failed"),
      url: String(pipeline.web_url ?? ""),
      failedJobs,
      logTail: logTail || "暂无失败 Job 日志输出（请确认 Token 具备 read_api 权限）",
      truncated,
    };
  }

  async postIssueComment(ctx: VcsAdapterContext, issueNumber: number, body: string): Promise<VcsPostCommentResult> {
    const cleanBody = body.trim();
    if (!cleanBody) throw new Error("评论内容不能为空");
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/issues/${issueNumber}/notes`,
      {
        method: "POST",
        body: JSON.stringify({ body: cleanBody }),
      },
    );
    const authorObj = created.author && typeof created.author === "object" ? (created.author as Record<string, unknown>) : null;
    return {
      ok: true,
      comment: {
        id: String(created.id ?? `gl-c-${Date.now()}`),
        author: String(authorObj?.username ?? authorObj?.name ?? "me"),
        body: String(created.body ?? cleanBody),
        createdAt: String(created.created_at ?? new Date().toISOString()),
        url: null,
      },
    };
  }

  async createIssue(ctx: VcsAdapterContext, input: VcsCreateIssueInput): Promise<VcsCreateIssueResult> {
    const cleanTitle = input.title.trim();
    if (!cleanTitle) throw new Error("Issue 标题不能为空");
    const cleanBody = (input.body ?? "").trim();
    const cleanLabels = (input.labels ?? []).map((l) => l.trim()).filter(Boolean).slice(0, 8);
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const payload: Record<string, unknown> = { title: cleanTitle, description: cleanBody };
    if (cleanLabels.length > 0) payload.labels = cleanLabels.join(",");
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/issues`,
      {
        method: "POST",
        body: JSON.stringify(payload),
      },
    );
    const authorObj = created.author && typeof created.author === "object" ? (created.author as Record<string, unknown>) : null;
    const now = new Date().toISOString();
    return {
      ok: true,
      issue: {
        number: Number(created.iid ?? created.id ?? 0),
        title: String(created.title ?? cleanTitle),
        state: String(created.state ?? "opened").toLowerCase() === "closed" ? "CLOSED" : "OPEN",
        author: String(authorObj?.username ?? authorObj?.name ?? "me"),
        labels: Array.isArray(created.labels) ? created.labels.map((l) => String(l)) : cleanLabels,
        assignees: [],
        commentsCount: 0,
        url: String(created.web_url ?? ""),
        updatedAt: String(created.updated_at ?? created.created_at ?? now),
        createdAt: String(created.created_at ?? now),
        bodyPreview: String(created.description ?? cleanBody).slice(0, 220),
      },
    };
  }

  async submitPrReview(
    ctx: VcsAdapterContext,
    prNumber: number,
    event: VcsPrReviewEvent,
    body?: string,
  ): Promise<VcsSubmitPrReviewResult> {
    const cleanBody = (body ?? "").trim();
    if (event !== "approve" && !cleanBody) {
      throw new Error("请求修改或评论时请填写审阅意见");
    }
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    if (event === "approve") {
      await this.requestJson<Record<string, unknown>>(
        ctx,
        `/projects/${encodedProject}/merge_requests/${prNumber}/approve`,
        { method: "POST" },
      );
      if (cleanBody) {
        await this.postPrComment(ctx, prNumber, cleanBody);
      }
      return { ok: true, event, message: `MR !${prNumber} 已批准通过` };
    }
    const noteBody = event === "request_changes" ? `⚠️ **请求修改**\n\n${cleanBody}` : cleanBody;
    await this.postPrComment(ctx, prNumber, noteBody);
    return {
      ok: true,
      event,
      message: event === "request_changes" ? `MR !${prNumber} 已提交修改请求` : `MR !${prNumber} 已发表审阅评论`,
    };
  }

  async updateIssueState(
    ctx: VcsAdapterContext,
    issueNumber: number,
    state: VcsIssueStateTarget,
  ): Promise<VcsUpdateIssueStateResult> {
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const updated = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/issues/${issueNumber}`,
      {
        method: "PUT",
        body: JSON.stringify({ state_event: state === "closed" ? "close" : "reopen" }),
      },
    );
    const nextState = String(updated.state ?? (state === "closed" ? "closed" : "opened")).toLowerCase() === "closed"
      ? "CLOSED"
      : "OPEN";
    return {
      ok: true,
      state: nextState,
      message: nextState === "CLOSED" ? `Issue #${issueNumber} 已关闭` : `Issue #${issueNumber} 已重新打开`,
    };
  }

  async setPrDraft(
    ctx: VcsAdapterContext,
    prNumber: number,
    draft: boolean,
  ): Promise<VcsUpdatePrDraftResult> {
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    const current = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/merge_requests/${prNumber}`,
    );
    const rawTitle = String(current.title ?? "").trim();
    const baseTitle = rawTitle.replace(/^(?:draft|wip)\s*:\s*/i, "").trim() || rawTitle;
    const nextTitle = draft ? `Draft: ${baseTitle}` : baseTitle;
    const updated = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/merge_requests/${prNumber}`,
      {
        method: "PUT",
        body: JSON.stringify({ title: nextTitle }),
      },
    );
    const isDraft = Boolean(updated.draft ?? updated.work_in_progress ?? draft);
    return {
      ok: true,
      isDraft,
      message: isDraft ? `MR !${prNumber} 已转为草稿` : `MR !${prNumber} 已标为就绪`,
    };
  }

  async rerunRun(ctx: VcsAdapterContext, runId: number): Promise<VcsRerunRunResult> {
    if (!Number.isInteger(runId) || runId <= 0) {
      throw new Error("非法的 Pipeline ID");
    }
    const encodedProject = encodeURIComponent(ctx.remote.repoPath);
    await this.requestJson<Record<string, unknown>>(
      ctx,
      `/projects/${encodedProject}/pipelines/${runId}/retry`,
      { method: "POST" },
    );
    return {
      ok: true,
      runId,
      message: `已触发重跑 GitLab Pipeline #${runId}`,
    };
  }
}
