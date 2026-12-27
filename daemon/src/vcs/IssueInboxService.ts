import type { KeyCodeDatabase } from "../db.ts";
import { hasProjectFavicon } from "../projects/projectFavicon.ts";
import type { ProjectRecord } from "../types.ts";
import type { VcsAdapterRouter } from "./VcsAdapterRouter.ts";
import type {
  VcsCreateIssueInput,
  VcsIssueCommentItem,
  VcsIssueItem,
  VcsIssueStateTarget,
  VcsPostCommentResult,
  VcsUpdateIssueStateResult,
} from "./vcsAdapterTypes.ts";
import type { VcsProviderId } from "./VcsProvidersService.ts";

export interface IssueInboxItem {
  readonly provider: VcsProviderId;
  readonly projectId: string;
  readonly projectName: string;
  readonly hasFavicon: boolean;
  readonly repo: string;
  readonly repoUrl: string;
  readonly number: number;
  readonly title: string;
  readonly state: string;
  readonly author: string;
  readonly labels: readonly string[];
  readonly assignees: readonly string[];
  readonly commentsCount: number;
  readonly url: string;
  readonly updatedAt: string;
  readonly createdAt: string;
  readonly bodyPreview: string;
}

export interface IssueInboxProjectStatus {
  readonly provider: VcsProviderId | null;
  readonly projectId: string;
  readonly projectName: string;
  readonly hasFavicon: boolean;
  readonly repo: string | null;
  readonly available: boolean;
  readonly reason: string | null;
  readonly issueCount: number;
}

export interface IssueInboxResponse {
  readonly state: "open" | "all";
  readonly issues: readonly IssueInboxItem[];
  readonly projects: readonly IssueInboxProjectStatus[];
  readonly totalOpen: number;
  readonly fetchedAt: string;
  readonly cached: boolean;
}

export interface IssueDetailResponse {
  readonly provider: VcsProviderId;
  readonly projectId: string;
  readonly projectName: string;
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  };
  readonly issue: VcsIssueItem & { readonly body: string };
  readonly comments: readonly VcsIssueCommentItem[];
  readonly fetchedAt: string;
}

interface IssueCacheEntry {
  readonly fetchedAtMs: number;
  readonly response: IssueInboxResponse;
}

const CACHE_TTL_MS = 60_000;
const MAX_CONCURRENCY = 3;

async function runWithConcurrency<T, R>(
  items: readonly T[],
  limit: number,
  worker: (item: T) => Promise<R>,
): Promise<R[]> {
  const results = new Array<R>(items.length);
  let nextIdx = 0;
  const runners = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (true) {
      const idx = nextIdx++;
      if (idx >= items.length) break;
      results[idx] = await worker(items[idx]!);
    }
  });
  await Promise.all(runners);
  return results;
}

/**
 * Wave P3: 跨平台 Issue 聚合与评论服务（自动通过 VcsAdapterRouter 调度 GitHub / GitLab / Forgejo）。
 */
export class IssueInboxService {
  private readonly db: KeyCodeDatabase;
  private readonly router: VcsAdapterRouter;
  private readonly cache = new Map<"open" | "all", IssueCacheEntry>();

  constructor(db: KeyCodeDatabase, router: VcsAdapterRouter) {
    this.db = db;
    this.router = router;
  }

  invalidateCache(): void {
    this.cache.clear();
  }

  async listInbox(options?: {
    readonly state?: "open" | "all";
    readonly forceRefresh?: boolean;
  }): Promise<IssueInboxResponse> {
    const state: "open" | "all" = options?.state === "all" ? "all" : "open";
    const forceRefresh = options?.forceRefresh === true;
    const now = Date.now();
    const cached = this.cache.get(state);
    if (!forceRefresh && cached && now - cached.fetchedAtMs < CACHE_TTL_MS) {
      return { ...cached.response, cached: true };
    }

    const projects = this.db.listProjects();
    const probed = await runWithConcurrency(projects, MAX_CONCURRENCY, async (project: ProjectRecord) => {
      const match = await this.router.resolveForDirectory(project.rootPath);
      if (!match.ok) {
        return {
          project,
          provider: match.providerId,
          res: { available: false, reason: match.reason, repo: null, issues: [] as readonly VcsIssueItem[] },
        };
      }
      const res = await match.adapter.listIssuesForRepo(match.ctx, state, 25);
      return { project, provider: match.providerId as VcsProviderId | null, res };
    });

    const seenRepos = new Set<string>();
    const issues: IssueInboxItem[] = [];
    const projectStatuses: IssueInboxProjectStatus[] = [];

    for (const { project, provider, res } of probed) {
      const favicon = hasProjectFavicon(project.rootPath);
      const repoName = res.repo?.nameWithOwner ?? null;
      const repoKey = repoName && provider ? `${provider}::${repoName.toLowerCase()}` : null;
      const duplicateRepo = repoKey !== null && seenRepos.has(repoKey);
      if (repoKey) seenRepos.add(repoKey);

      projectStatuses.push({
        provider,
        projectId: project.id,
        projectName: project.name,
        hasFavicon: favicon,
        repo: repoName,
        available: res.available,
        reason: res.reason,
        issueCount: duplicateRepo ? 0 : res.issues.length,
      });

      if (!res.available || !res.repo || !provider || duplicateRepo) continue;
      for (const issue of res.issues) {
        issues.push({
          provider,
          projectId: project.id,
          projectName: project.name,
          hasFavicon: favicon,
          repo: res.repo.nameWithOwner,
          repoUrl: res.repo.url,
          number: issue.number,
          title: issue.title,
          state: issue.state,
          author: issue.author,
          labels: issue.labels,
          assignees: issue.assignees,
          commentsCount: issue.commentsCount,
          url: issue.url,
          updatedAt: issue.updatedAt,
          createdAt: issue.createdAt,
          bodyPreview: issue.bodyPreview,
        });
      }
    }

    issues.sort((a, b) => Date.parse(b.updatedAt || "0") - Date.parse(a.updatedAt || "0"));

    const response: IssueInboxResponse = {
      state,
      issues,
      projects: projectStatuses,
      totalOpen: issues.filter((i) => i.state.toUpperCase() === "OPEN").length,
      fetchedAt: new Date().toISOString(),
      cached: false,
    };
    this.cache.set(state, { fetchedAtMs: now, response });
    return response;
  }

  async getIssueDetail(projectId: string, issueNumber: number): Promise<IssueDetailResponse> {
    const project = this.db.getProject(projectId);
    if (!project) throw new Error("项目不存在");
    const match = await this.router.resolveForDirectory(project.rootPath);
    if (!match.ok) throw new Error(match.reason);
    const detail = await match.adapter.getIssueDetail(match.ctx, issueNumber);
    return {
      provider: match.providerId,
      projectId: project.id,
      projectName: project.name,
      repo: detail.repo,
      issue: detail.issue,
      comments: detail.comments,
      fetchedAt: detail.fetchedAt,
    };
  }

  async postIssueComment(projectId: string, issueNumber: number, body: string): Promise<VcsPostCommentResult> {
    const project = this.db.getProject(projectId);
    if (!project) throw new Error("项目不存在");
    const match = await this.router.resolveForDirectory(project.rootPath);
    if (!match.ok) throw new Error(match.reason);
    const res = await match.adapter.postIssueComment(match.ctx, issueNumber, body);
    this.invalidateCache();
    return res;
  }

  async createIssue(
    projectId: string,
    input: VcsCreateIssueInput,
  ): Promise<{
    readonly ok: boolean;
    readonly provider: VcsProviderId;
    readonly projectId: string;
    readonly repo: string;
    readonly issue: VcsIssueItem;
  }> {
    const project = this.db.getProject(projectId);
    if (!project) throw new Error("项目不存在");
    const match = await this.router.resolveForDirectory(project.rootPath);
    if (!match.ok) throw new Error(match.reason);
    if (!match.adapter.createIssue) {
      throw new Error(`${match.providerId} 暂不支持直接创建 Issue`);
    }
    const res = await match.adapter.createIssue(match.ctx, input);
    this.invalidateCache();
    return {
      ok: res.ok,
      provider: match.providerId,
      projectId: project.id,
      repo: match.ctx.remote.repoPath,
      issue: res.issue,
    };
  }

  async updateIssueState(
    projectId: string,
    issueNumber: number,
    state: VcsIssueStateTarget,
  ): Promise<VcsUpdateIssueStateResult> {
    const project = this.db.getProject(projectId);
    if (!project) throw new Error("项目不存在");
    const match = await this.router.resolveForDirectory(project.rootPath);
    if (!match.ok) throw new Error(match.reason);
    if (!match.adapter.updateIssueState) {
      throw new Error(`${match.providerId} 暂不支持切换 Issue 状态`);
    }
    const res = await match.adapter.updateIssueState(match.ctx, issueNumber, state);
    this.invalidateCache();
    return res;
  }
}
