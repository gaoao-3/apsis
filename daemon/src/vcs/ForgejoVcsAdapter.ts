import type {
  GitHubCreatePrResult,
  GitHubMergePrResult,
  GitHubPrCommentItem,
  GitHubPrFileItem,
  GitHubPrFilesResponse,
  GitHubPrItem,
  GitHubRepoPullsResult,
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
import type { VcsFetchFn } from "./GitLabVcsAdapter.ts";

export interface ForgejoAdapterOptions {
  readonly resolveToken: () => string | null;
  readonly resolveHost: () => string | null;
  readonly fetchFn?: VcsFetchFn;
  readonly readCurrentBranch?: (cwd: string) => Promise<string | null>;
}

function mapForgejoPr(raw: Record<string, unknown>): GitHubPrItem {
  const userObj = raw.user && typeof raw.user === "object" ? (raw.user as Record<string, unknown>) : null;
  const headObj = raw.head && typeof raw.head === "object" ? (raw.head as Record<string, unknown>) : null;
  const baseObj = raw.base && typeof raw.base === "object" ? (raw.base as Record<string, unknown>) : null;
  const labels = Array.isArray(raw.labels)
    ? raw.labels
        .map((l) => (typeof l === "string" ? l : String((l as { name?: unknown })?.name ?? "")))
        .map((s) => s.trim())
        .filter(Boolean)
    : [];
  const merged = Boolean(raw.merged);
  const rawState = String(raw.state ?? "open").toLowerCase();
  const state = merged ? "MERGED" : rawState === "closed" ? "CLOSED" : "OPEN";
  const headSha = typeof headObj?.sha === "string" && headObj.sha.trim() ? headObj.sha.trim() : null;
  return {
    number: Number(raw.number ?? 0),
    title: String(raw.title ?? ""),
    state,
    isDraft: Boolean(raw.draft),
    headRefName: String(headObj?.ref ?? ""),
    baseRefName: String(baseObj?.ref ?? ""),
    ...(headSha ? { headSha } : {}),
    author: String(userObj?.login ?? userObj?.username ?? ""),
    ...(labels.length > 0 ? { labels } : {}),
    url: String(raw.html_url ?? raw.url ?? ""),
    updatedAt: String(raw.updated_at ?? ""),
    additions: Number(raw.additions ?? 0),
    deletions: Number(raw.deletions ?? 0),
    changedFiles: Number(raw.changed_files ?? 0),
    reviewDecision: null,
    checks: { pass: 0, fail: 0, pending: 0, state: "none" },
  };
}

function mapForgejoIssue(raw: Record<string, unknown>): VcsIssueItem {
  const userObj = raw.user && typeof raw.user === "object" ? (raw.user as Record<string, unknown>) : null;
  const labels = Array.isArray(raw.labels)
    ? raw.labels
        .map((l) => (typeof l === "string" ? l : String((l as { name?: unknown })?.name ?? "")))
        .map((s) => s.trim())
        .filter(Boolean)
    : [];
  const assignees = Array.isArray(raw.assignees)
    ? raw.assignees
        .map((a) => String((a as { login?: unknown; username?: unknown })?.login ?? (a as { username?: unknown })?.username ?? "").trim())
        .filter(Boolean)
    : [];
  const body = String(raw.body ?? "").replace(/\s+/g, " ").trim();
  const rawState = String(raw.state ?? "open").toLowerCase();
  return {
    number: Number(raw.number ?? 0),
    title: String(raw.title ?? ""),
    state: rawState === "closed" ? "CLOSED" : "OPEN",
    author: String(userObj?.login ?? userObj?.username ?? ""),
    labels,
    assignees,
    commentsCount: Number(raw.comments ?? 0),
    url: String(raw.html_url ?? raw.url ?? ""),
    updatedAt: String(raw.updated_at ?? ""),
    createdAt: String(raw.created_at ?? ""),
    bodyPreview: body.slice(0, 180),
  };
}

/**
 * Wave P3: Forgejo / Gitea REST API v1 适配器（原生兼容 Codeberg 与自建 Gitea / Forgejo 实例）。
 */
export class ForgejoVcsAdapter implements VcsProviderAdapter {
  readonly providerId = "forgejo" as const;
  private readonly options: ForgejoAdapterOptions;
  private readonly fetchFn: VcsFetchFn;

  constructor(options: ForgejoAdapterOptions) {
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

  private splitOwnerRepo(ctx: VcsAdapterContext): { owner: string; repo: string } {
    const parts = ctx.remote.repoPath.split("/").filter(Boolean);
    return {
      owner: encodeURIComponent(parts[0] ?? ""),
      repo: encodeURIComponent(parts.slice(1).join("/")),
    };
  }

  private async requestJson<T>(ctx: VcsAdapterContext, apiPath: string, init?: RequestInit): Promise<T> {
    const token = this.options.resolveToken()?.trim() || "";
    const base = this.resolveBaseUrl(ctx);
    const url = `${base}/api/v1${apiPath}`;
    const headers: Record<string, string> = {
      Accept: "application/json",
      ...(init?.body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: `token ${token}` } : {}),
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
          throw new Error("Forgejo / Gitea 认证失败，请在「设置 → 版本控制」中配置访问令牌");
        }
        throw new Error(`Forgejo API HTTP ${res.status}${text ? `: ${text.slice(0, 160)}` : ""}`);
      }
      if (res.status === 204) return {} as T;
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
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const safeLimit = Math.max(1, Math.min(40, Math.floor(limit)));
    try {
      const arr = await this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/repos/${owner}/${repoSlug}/pulls?state=${state}&sort=recentupdate&limit=${safeLimit}`,
      );
      const prs = (Array.isArray(arr) ? arr : []).map(mapForgejoPr);
      return { available: true, reason: null, repo, prs };
    } catch (err) {
      return {
        available: false,
        reason: err instanceof Error ? err.message : "读取 Forgejo / Gitea PR 失败",
        repo,
        prs: [],
      };
    }
  }

  async getPullRequestFiles(ctx: VcsAdapterContext, prNumber: number): Promise<GitHubPrFilesResponse> {
    const repo = this.buildRepoMeta(ctx);
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const [rawPr, rawFiles, rawComments] = await Promise.all([
      this.requestJson<Record<string, unknown>>(ctx, `/repos/${owner}/${repoSlug}/pulls/${prNumber}`),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/repos/${owner}/${repoSlug}/pulls/${prNumber}/files?limit=100`,
      ),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/repos/${owner}/${repoSlug}/issues/${prNumber}/comments?limit=50`,
      ).catch(() => []),
    ]);
    const comments: GitHubPrCommentItem[] = (Array.isArray(rawComments) ? rawComments : [])
      .filter((c) => c && typeof c.body === "string" && c.body.trim().length > 0)
      .slice(-50)
      .map((c, idx) => {
        const u = c.user && typeof c.user === "object" ? (c.user as Record<string, unknown>) : null;
        return {
          id: String(c.id ?? `fj-c-${idx}`),
          author: String(u?.login ?? u?.username ?? "member"),
          body: String(c.body ?? "").trim().slice(0, 4_000),
          createdAt: String(c.created_at ?? ""),
          url: typeof c.html_url === "string" ? c.html_url : null,
          reviewState: null,
        };
      });
    const mappedPr = mapForgejoPr(rawPr);
    const headSha = mappedPr.headSha ?? "";
    const MAX_PATCH_CHARS = 60_000;
    const files: GitHubPrFileItem[] = (Array.isArray(rawFiles) ? rawFiles : []).slice(0, 100).map((f) => {
      const rawPatch = typeof f.patch === "string" ? f.patch : "";
      const truncated = rawPatch.length > MAX_PATCH_CHARS;
      return {
        path: String(f.filename ?? ""),
        previousPath: typeof f.previous_filename === "string" && f.previous_filename ? f.previous_filename : null,
        status: String(f.status ?? "modified"),
        additions: Number(f.additions ?? 0),
        deletions: Number(f.deletions ?? 0),
        blobSha: String(f.sha ?? headSha),
        patch: truncated ? rawPatch.slice(0, MAX_PATCH_CHARS) : rawPatch,
        truncated,
      };
    });
    return {
      repo,
      pr: {
        ...mappedPr,
        body: String(rawPr.body ?? "").slice(0, 6_000),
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
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/pulls/${prNumber}/merge`,
      {
        method: "POST",
        body: JSON.stringify({ Do: method }),
      },
    );
    return {
      ok: true,
      number: prNumber,
      method,
      message: `Forgejo PR #${prNumber} 已按 ${method} 合并`,
    };
  }

  async listIssuesForRepo(
    ctx: VcsAdapterContext,
    state: "open" | "all" = "open",
    limit = 25,
  ): Promise<VcsRepoIssuesResult> {
    const repo = this.buildRepoMeta(ctx);
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const safeLimit = Math.max(1, Math.min(40, Math.floor(limit)));
    try {
      const arr = await this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/repos/${owner}/${repoSlug}/issues?type=issues&state=${state}&limit=${safeLimit}`,
      );
      const issues = (Array.isArray(arr) ? arr : [])
        .filter((item) => !item.pull_request)
        .map(mapForgejoIssue);
      return { available: true, reason: null, repo, issues };
    } catch (err) {
      return {
        available: false,
        reason: err instanceof Error ? err.message : "读取 Forgejo / Gitea Issues 失败",
        repo,
        issues: [],
      };
    }
  }

  async getIssueDetail(ctx: VcsAdapterContext, issueNumber: number): Promise<VcsIssueDetailResult> {
    const repo = this.buildRepoMeta(ctx);
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const [rawIssue, rawComments] = await Promise.all([
      this.requestJson<Record<string, unknown>>(ctx, `/repos/${owner}/${repoSlug}/issues/${issueNumber}`),
      this.requestJson<Array<Record<string, unknown>>>(
        ctx,
        `/repos/${owner}/${repoSlug}/issues/${issueNumber}/comments`,
      ).catch(() => []),
    ]);
    const mapped = mapForgejoIssue(rawIssue);
    const comments: VcsIssueCommentItem[] = (Array.isArray(rawComments) ? rawComments : [])
      .slice(-40)
      .map((c, idx) => {
        const u = c.user && typeof c.user === "object" ? (c.user as Record<string, unknown>) : null;
        return {
          id: String(c.id ?? `fj-c-${idx}`),
          author: String(u?.login ?? u?.username ?? ""),
          body: String(c.body ?? "").slice(0, 6_000),
          createdAt: String(c.created_at ?? ""),
          url: typeof c.html_url === "string" ? c.html_url : null,
        };
      });
    return {
      repo,
      issue: {
        ...mapped,
        body: String(rawIssue.body ?? "").slice(0, 16_000),
      },
      comments,
      fetchedAt: new Date().toISOString(),
    };
  }

  async getOverview(ctx: VcsAdapterContext): Promise<VcsThreadOverviewResponse> {
    const fetchedAt = new Date().toISOString();
    const readBranch = this.options.readCurrentBranch ?? readCurrentGitBranch;
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const [currentBranch, pullsRes] = await Promise.all([
      readBranch(ctx.cwd),
      this.listPullRequestsForRepo(ctx, "open", 15),
    ]);
    if (!pullsRes.available) {
      return {
        provider: "forgejo",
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

    const refForStatus = currentBranch || pullsRes.repo?.defaultBranch || "main";
    const statuses = await this.requestJson<Array<Record<string, unknown>>>(
      ctx,
      `/repos/${owner}/${repoSlug}/commits/${encodeURIComponent(refForStatus)}/statuses?limit=10`,
    ).catch(() => []);

    const runs: GitHubWorkflowRunItem[] = (Array.isArray(statuses) ? statuses : []).map((st, idx) => {
      const state = String(st.status ?? st.state ?? "").toLowerCase();
      const conclusion =
        state === "success" ? "success" : state === "failure" || state === "error" ? "failure" : "";
      return {
        databaseId: Number(st.id ?? idx + 1),
        displayTitle: String(st.description ?? st.context ?? "Status Check"),
        workflowName: String(st.context ?? "Forgejo CI"),
        headBranch: refForStatus,
        headSha: "",
        status: state === "pending" ? "in_progress" : "completed",
        conclusion,
        event: "status",
        createdAt: String(st.created_at ?? ""),
        updatedAt: String(st.updated_at ?? st.created_at ?? ""),
        url: String(st.target_url ?? ""),
      };
    });

    const currentBranchPr = currentBranch
      ? pullsRes.prs.find((p) => p.headRefName === currentBranch) ?? null
      : null;

    return {
      provider: "forgejo",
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
    const head = await readBranch(ctx.cwd);
    if (!head) {
      throw new Error("当前处于游离 HEAD，请先切换到功能分支后再创建 Pull Request");
    }
    const fallback = await readLatestCommitFallback(ctx.cwd);
    const rawTitle = (input.title ?? "").trim() || fallback.title;
    if (!rawTitle) {
      throw new Error("请填写 Pull Request 标题");
    }
    const title = input.draft && !/^wip:/i.test(rawTitle) ? `WIP: ${rawTitle}` : rawTitle;
    const body = (input.body ?? "").trim() || fallback.body;
    const base = (input.base ?? "").trim() || "main";
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/pulls`,
      {
        method: "POST",
        body: JSON.stringify({ head, base, title, body }),
      },
    );
    const num = Number(created.number ?? 0) || null;
    const url = String(created.html_url ?? created.url ?? "");
    return {
      ok: true,
      url,
      number: num,
      title: String(created.title ?? title),
      message: num ? `Forgejo PR #${num} 已创建` : "Forgejo PR 已创建",
    };
  }

  async postPrComment(ctx: VcsAdapterContext, prNumber: number, body: string): Promise<VcsPostCommentResult> {
    // Forgejo/Gitea PR comments share the issue comments endpoint
    return this.postIssueComment(ctx, prNumber, body);
  }

  async postIssueComment(ctx: VcsAdapterContext, issueNumber: number, body: string): Promise<VcsPostCommentResult> {
    const cleanBody = body.trim();
    if (!cleanBody) throw new Error("评论内容不能为空");
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/issues/${issueNumber}/comments`,
      {
        method: "POST",
        body: JSON.stringify({ body: cleanBody }),
      },
    );
    const u = created.user && typeof created.user === "object" ? (created.user as Record<string, unknown>) : null;
    return {
      ok: true,
      comment: {
        id: String(created.id ?? `fj-c-${Date.now()}`),
        author: String(u?.login ?? u?.username ?? "me"),
        body: String(created.body ?? cleanBody),
        createdAt: String(created.created_at ?? new Date().toISOString()),
        url: typeof created.html_url === "string" ? created.html_url : null,
      },
    };
  }

  async createIssue(ctx: VcsAdapterContext, input: VcsCreateIssueInput): Promise<VcsCreateIssueResult> {
    const cleanTitle = input.title.trim();
    if (!cleanTitle) throw new Error("Issue 标题不能为空");
    const cleanBody = (input.body ?? "").trim();
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const created = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/issues`,
      {
        method: "POST",
        body: JSON.stringify({ title: cleanTitle, body: cleanBody }),
      },
    );
    const u = created.user && typeof created.user === "object" ? (created.user as Record<string, unknown>) : null;
    const now = new Date().toISOString();
    return {
      ok: true,
      issue: {
        number: Number(created.number ?? 0),
        title: String(created.title ?? cleanTitle),
        state: String(created.state ?? "open").toLowerCase() === "closed" ? "CLOSED" : "OPEN",
        author: String(u?.login ?? u?.username ?? "me"),
        labels: [],
        assignees: [],
        commentsCount: 0,
        url: String(created.html_url ?? created.url ?? ""),
        updatedAt: String(created.updated_at ?? created.created_at ?? now),
        createdAt: String(created.created_at ?? now),
        bodyPreview: String(created.body ?? cleanBody).slice(0, 220),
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
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const fjEvent =
      event === "approve" ? "APPROVED" : event === "request_changes" ? "REQUEST_CHANGES" : "COMMENT";
    await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/pulls/${prNumber}/reviews`,
      {
        method: "POST",
        body: JSON.stringify({ event: fjEvent, body: cleanBody }),
      },
    );
    const label =
      event === "approve" ? "已批准通过" : event === "request_changes" ? "已提交修改请求" : "已发表审阅评论";
    return { ok: true, event, message: `PR #${prNumber} ${label}` };
  }

  async updateIssueState(
    ctx: VcsAdapterContext,
    issueNumber: number,
    state: VcsIssueStateTarget,
  ): Promise<VcsUpdateIssueStateResult> {
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const updated = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/issues/${issueNumber}`,
      {
        method: "PATCH",
        body: JSON.stringify({ state: state === "closed" ? "closed" : "open" }),
      },
    );
    const nextState = String(updated.state ?? state).toLowerCase() === "closed" ? "CLOSED" : "OPEN";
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
    const { owner, repo: repoSlug } = this.splitOwnerRepo(ctx);
    const current = await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/pulls/${prNumber}`,
    );
    const rawTitle = String(current.title ?? "").trim();
    const baseTitle = rawTitle.replace(/^(?:wip|draft)\s*:\s*/i, "").trim() || rawTitle;
    const nextTitle = draft ? `WIP: ${baseTitle}` : baseTitle;
    await this.requestJson<Record<string, unknown>>(
      ctx,
      `/repos/${owner}/${repoSlug}/pulls/${prNumber}`,
      {
        method: "PATCH",
        body: JSON.stringify({ title: nextTitle }),
      },
    );
    return {
      ok: true,
      isDraft: draft,
      message: draft ? `PR #${prNumber} 已转为草稿` : `PR #${prNumber} 已标为就绪`,
    };
  }

  async rerunRun(_ctx: VcsAdapterContext, _runId: number): Promise<VcsRerunRunResult> {
    throw new Error("Forgejo 暂不支持通过 API 远程重跑 Actions 任务，请在网页端操作");
  }
}
