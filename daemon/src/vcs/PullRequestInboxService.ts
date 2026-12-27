import type { KeyCodeDatabase } from "../db.ts";
import type {
  GitHubPrChecksSummary,
  GitHubPrCommentItem,
  GitHubPrFileItem,
  GitHubPrItem,
  GitHubService,
} from "../github/GitHubService.ts";
import { hasProjectFavicon } from "../projects/projectFavicon.ts";
import type { ProjectRecord, ThreadPrBadge, ThreadSummary } from "../types.ts";
import type { VcsProviderId } from "./VcsProvidersService.ts";
import type { VcsAdapterRouter } from "./VcsAdapterRouter.ts";
import type {
  VcsPrReviewEvent,
  VcsSubmitPrReviewResult,
  VcsUpdatePrDraftResult,
} from "./vcsAdapterTypes.ts";

export interface PullRequestInboxItem {
  readonly provider: VcsProviderId;
  readonly projectId: string;
  readonly projectName: string;
  readonly hasFavicon: boolean;
  readonly repo: string;
  readonly repoUrl: string;
  readonly number: number;
  readonly title: string;
  readonly state: string;
  readonly isDraft: boolean;
  readonly headRefName: string;
  readonly baseRefName: string;
  readonly headSha: string | null;
  readonly author: string;
  readonly labels: readonly string[];
  readonly url: string;
  readonly updatedAt: string;
  readonly additions: number;
  readonly deletions: number;
  readonly changedFiles: number;
  readonly viewedCount: number;
  readonly reviewDecision: string | null;
  readonly checks: GitHubPrChecksSummary;
  readonly linkedThreadId: string | null;
}

export interface PullRequestInboxProjectStatus {
  readonly provider: VcsProviderId | null;
  readonly projectId: string;
  readonly projectName: string;
  readonly hasFavicon: boolean;
  readonly repo: string | null;
  readonly available: boolean;
  readonly reason: string | null;
  readonly prCount: number;
}

export interface PullRequestInboxResponse {
  readonly state: "open" | "all";
  readonly pulls: readonly PullRequestInboxItem[];
  readonly projects: readonly PullRequestInboxProjectStatus[];
  readonly totalOpen: number;
  readonly fetchedAt: string;
  readonly cached: boolean;
}

export interface PullRequestReviewFileItem extends GitHubPrFileItem {
  readonly viewed: boolean;
  readonly viewedHeadSha: string | null;
  readonly staleSinceViewed: boolean;
}

export interface PullRequestFilesDetailResponse {
  readonly provider: VcsProviderId;
  readonly projectId: string;
  readonly projectName: string;
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  };
  readonly pr: GitHubPrItem & { readonly body: string };
  readonly headSha: string;
  readonly viewedCount: number;
  readonly linkedThreadId: string | null;
  readonly files: readonly PullRequestReviewFileItem[];
  readonly comments: readonly GitHubPrCommentItem[];
  readonly fetchedAt: string;
}

interface InboxCacheEntry {
  readonly fetchedAtMs: number;
  readonly response: PullRequestInboxResponse;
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

function buildBranchBadgeKey(projectId: string, branch: string): string {
  return `${projectId}::${branch.trim()}`;
}

export class PullRequestInboxService {
  private readonly db: KeyCodeDatabase;
  private readonly fallbackGithub: Pick<
    GitHubService,
    "listPullRequestsForRepo" | "getPullRequestFiles" | "mergePr"
  > & Partial<Pick<GitHubService, "postPrComment" | "submitPrReview" | "setPrDraft">>;
  private readonly router: VcsAdapterRouter | null;
  private readonly cache = new Map<"open" | "all", InboxCacheEntry>();
  private readonly branchBadgeIndex = new Map<string, ThreadPrBadge>();
  private warmInFlight: Promise<void> | null = null;
  private lastWarmAttemptMs = 0;

  constructor(
    db: KeyCodeDatabase,
    github: Pick<GitHubService, "listPullRequestsForRepo" | "getPullRequestFiles" | "mergePr"> &
      Partial<Pick<GitHubService, "postPrComment" | "submitPrReview" | "setPrDraft">>,
    router?: VcsAdapterRouter,
  ) {
    this.db = db;
    this.fallbackGithub = github;
    this.router = router ?? null;
  }

  /**
   * 仅从内存缓存零阻塞为线程列表附带 `#PR` 轻徽标（不阻塞 /api/bootstrap 或 /api/threads）。
   */
  hydrateThreadSummaries(threads: readonly ThreadSummary[]): ThreadSummary[] {
    if (this.branchBadgeIndex.size === 0) return [...threads];
    return threads.map((t) => {
      if (!t.projectId || !t.branch) return t;
      const badge = this.branchBadgeIndex.get(buildBranchBadgeKey(t.projectId, t.branch));
      if (!badge) return t;
      return { ...t, prBadge: badge };
    });
  }

  /** 在后台低频预热 PR 缓存（最多每 5 分钟触发一次），用于首屏侧栏 #PR 徽标自动浮现。 */
  scheduleBackgroundWarmup(): void {
    const now = Date.now();
    if (this.warmInFlight) return;
    if (this.cache.has("open") && now - (this.cache.get("open")?.fetchedAtMs ?? 0) < CACHE_TTL_MS) return;
    if (now - this.lastWarmAttemptMs < 5 * 60_000) return;
    this.lastWarmAttemptMs = now;
    this.warmInFlight = this.listInbox({ state: "open", forceRefresh: false })
      .then(() => undefined)
      .catch(() => undefined)
      .finally(() => {
        this.warmInFlight = null;
      });
  }

  invalidateCache(): void {
    this.cache.clear();
  }

  private findLinkedThreadId(
    threads: readonly ThreadSummary[],
    projectId: string,
    headRefName: string,
  ): string | null {
    const branch = headRefName.trim();
    if (!branch) return null;
    const match = threads.find(
      (t) => !t.archivedAt && t.projectId === projectId && (t.branch ?? "").trim() === branch,
    );
    return match?.id ?? null;
  }

  private rebuildBadgeIndex(pulls: readonly PullRequestInboxItem[]): void {
    const priority = (state: string): number => {
      const s = state.toUpperCase();
      if (s === "OPEN") return 0;
      if (s === "MERGED") return 1;
      return 2;
    };
    const next = new Map<string, { prio: number; badge: ThreadPrBadge }>();
    for (const pr of pulls) {
      if (!pr.headRefName) continue;
      const key = buildBranchBadgeKey(pr.projectId, pr.headRefName);
      const prio = priority(pr.state);
      const existing = next.get(key);
      if (!existing || prio < existing.prio) {
        next.set(key, {
          prio,
          badge: {
            number: pr.number,
            state: pr.state,
            isDraft: pr.isDraft,
            checksState: pr.checks.state,
            url: pr.url,
          },
        });
      }
    }
    this.branchBadgeIndex.clear();
    for (const [k, v] of next) {
      this.branchBadgeIndex.set(k, v.badge);
    }
  }

  private async listForProject(project: ProjectRecord, state: "open" | "all") {
    if (!this.router) {
      const res = await this.fallbackGithub.listPullRequestsForRepo(project.rootPath, state, 20);
      return { provider: "github" as VcsProviderId | null, res };
    }
    const match = await this.router.resolveForDirectory(project.rootPath);
    if (!match.ok) {
      return {
        provider: match.providerId,
        res: {
          available: false,
          reason: match.reason,
          repo: null,
          prs: [] as readonly GitHubPrItem[],
        },
      };
    }
    const res = await match.adapter.listPullRequestsForRepo(match.ctx, state, 20);
    return { provider: match.providerId as VcsProviderId | null, res };
  }

  async listInbox(options?: {
    readonly state?: "open" | "all";
    readonly forceRefresh?: boolean;
  }): Promise<PullRequestInboxResponse> {
    const state: "open" | "all" = options?.state === "all" ? "all" : "open";
    const forceRefresh = options?.forceRefresh === true;
    const now = Date.now();
    const cachedEntry = this.cache.get(state);
    if (!forceRefresh && cachedEntry && now - cachedEntry.fetchedAtMs < CACHE_TTL_MS) {
      const threads = this.db.listThreadSummaries(false);
      const viewedCounts = this.db.countPrViewedFilesForRepos(cachedEntry.response.pulls.map((p) => p.repo));
      const refreshedPulls = cachedEntry.response.pulls.map((p) => ({
        ...p,
        viewedCount:
          p.changedFiles > 0
            ? Math.min(p.changedFiles, viewedCounts.get(`${p.repo.toLowerCase()}#${p.number}`) ?? 0)
            : (viewedCounts.get(`${p.repo.toLowerCase()}#${p.number}`) ?? 0),
        linkedThreadId: this.findLinkedThreadId(threads, p.projectId, p.headRefName),
      }));
      return {
        ...cachedEntry.response,
        pulls: refreshedPulls,
        cached: true,
      };
    }

    const projects = this.db.listProjects();
    const threads = this.db.listThreadSummaries(false);
    const probed = await runWithConcurrency(projects, MAX_CONCURRENCY, async (project: ProjectRecord) => {
      const { provider, res } = await this.listForProject(project, state);
      return { project, provider, res };
    });

    const seenRepos = new Set<string>();
    const pullsRaw: Omit<PullRequestInboxItem, "viewedCount">[] = [];
    const projectStatuses: PullRequestInboxProjectStatus[] = [];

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
        prCount: duplicateRepo ? 0 : res.prs.length,
      });

      if (!res.available || !res.repo || !provider || duplicateRepo) continue;
      for (const pr of res.prs) {
        pullsRaw.push({
          provider,
          projectId: project.id,
          projectName: project.name,
          hasFavicon: favicon,
          repo: res.repo.nameWithOwner,
          repoUrl: res.repo.url,
          number: pr.number,
          title: pr.title,
          state: pr.state,
          isDraft: pr.isDraft,
          headRefName: pr.headRefName,
          baseRefName: pr.baseRefName,
          headSha: pr.headSha ?? null,
          author: pr.author,
          labels: pr.labels ?? [],
          url: pr.url,
          updatedAt: pr.updatedAt,
          additions: pr.additions,
          deletions: pr.deletions,
          changedFiles: pr.changedFiles,
          reviewDecision: pr.reviewDecision,
          checks: pr.checks,
          linkedThreadId: this.findLinkedThreadId(threads, project.id, pr.headRefName),
        });
      }
    }

    const viewedCounts = this.db.countPrViewedFilesForRepos(pullsRaw.map((p) => p.repo));
    const pulls: PullRequestInboxItem[] = pullsRaw
      .map((p) => {
        const rawViewed = viewedCounts.get(`${p.repo.toLowerCase()}#${p.number}`) ?? 0;
        return {
          ...p,
          viewedCount: p.changedFiles > 0 ? Math.min(p.changedFiles, rawViewed) : rawViewed,
        };
      })
      .sort((a, b) => Date.parse(b.updatedAt || "0") - Date.parse(a.updatedAt || "0"));

    this.rebuildBadgeIndex(pulls);

    const response: PullRequestInboxResponse = {
      state,
      pulls,
      projects: projectStatuses,
      totalOpen: pulls.filter((p) => p.state.toUpperCase() === "OPEN").length,
      fetchedAt: new Date().toISOString(),
      cached: false,
    };
    this.cache.set(state, { fetchedAtMs: now, response });
    return response;
  }

  async getPullRequestFiles(projectId: string, prNumber: number): Promise<PullRequestFilesDetailResponse> {
    const project = this.db.getProject(projectId);
    if (!project) {
      throw new Error("项目不存在");
    }

    let provider: VcsProviderId = "github";
    let raw;
    if (this.router) {
      const match = await this.router.resolveForDirectory(project.rootPath);
      if (!match.ok) throw new Error(match.reason);
      provider = match.providerId;
      raw = await match.adapter.getPullRequestFiles(match.ctx, prNumber);
    } else {
      raw = await this.fallbackGithub.getPullRequestFiles(project.rootPath, prNumber);
    }

    const viewedRows = this.db.listPrViewedFiles(raw.repo.nameWithOwner, prNumber);
    const viewedByPath = new Map(viewedRows.map((v) => [v.filePath, v]));

    const files: PullRequestReviewFileItem[] = raw.files.map((file) => {
      const rec = viewedByPath.get(file.path);
      const currentSha = file.blobSha || raw.headSha;
      const stale = Boolean(rec && currentSha && rec.headSha !== currentSha);
      return {
        ...file,
        viewed: Boolean(rec),
        viewedHeadSha: rec?.headSha ?? null,
        staleSinceViewed: stale,
      };
    });

    const threads = this.db.listThreadSummaries(false);
    return {
      provider,
      projectId: project.id,
      projectName: project.name,
      repo: raw.repo,
      pr: raw.pr,
      headSha: raw.headSha,
      viewedCount: files.filter((f) => f.viewed && !f.staleSinceViewed).length,
      linkedThreadId: this.findLinkedThreadId(threads, project.id, raw.pr.headRefName),
      files,
      comments: raw.comments ?? [],
      fetchedAt: raw.fetchedAt,
    };
  }

  setPullRequestFilesViewed(
    repo: string,
    prNumber: number,
    files: ReadonlyArray<{ readonly filePath: string; readonly headSha: string }>,
    viewed: boolean,
  ): { readonly viewedCount: number; readonly viewedPaths: readonly string[] } {
    this.db.setPrFilesViewed(repo, prNumber, files, viewed);
    const remaining = this.db.listPrViewedFiles(repo, prNumber);
    return {
      viewedCount: remaining.length,
      viewedPaths: remaining.map((r) => r.filePath),
    };
  }

  async mergePullRequest(
    projectId: string,
    prNumber: number,
    method: "squash" | "merge" | "rebase" = "squash",
  ) {
    const project = this.db.getProject(projectId);
    if (!project) {
      throw new Error("项目不存在");
    }
    let result;
    if (this.router) {
      const match = await this.router.resolveForDirectory(project.rootPath);
      if (!match.ok) throw new Error(match.reason);
      result = await match.adapter.mergePr(match.ctx, prNumber, method);
    } else {
      result = await this.fallbackGithub.mergePr(project.rootPath, prNumber, method);
    }
    this.invalidateCache();
    return result;
  }

  async postPullRequestComment(projectId: string, prNumber: number, body: string) {
    const project = this.db.getProject(projectId);
    if (!project) {
      throw new Error("项目不存在");
    }
    if (this.router) {
      const match = await this.router.resolveForDirectory(project.rootPath);
      if (!match.ok) throw new Error(match.reason);
      if (!match.adapter.postPrComment) {
        throw new Error(`${match.providerId} 暂不支持发表 PR 评论`);
      }
      return match.adapter.postPrComment(match.ctx, prNumber, body);
    }
    if (!this.fallbackGithub.postPrComment) {
      throw new Error("当前模式不支持发表 PR 评论");
    }
    return this.fallbackGithub.postPrComment(project.rootPath, prNumber, body);
  }

  async submitPullRequestReview(
    projectId: string,
    prNumber: number,
    event: VcsPrReviewEvent,
    body?: string,
  ): Promise<VcsSubmitPrReviewResult> {
    const project = this.db.getProject(projectId);
    if (!project) {
      throw new Error("项目不存在");
    }
    let result: VcsSubmitPrReviewResult;
    if (this.router) {
      const match = await this.router.resolveForDirectory(project.rootPath);
      if (!match.ok) throw new Error(match.reason);
      if (!match.adapter.submitPrReview) {
        throw new Error(`${match.providerId} 暂不支持提交审阅决策`);
      }
      result = await match.adapter.submitPrReview(match.ctx, prNumber, event, body);
    } else {
      if (!this.fallbackGithub.submitPrReview) {
        throw new Error("当前模式不支持提交 PR 审阅决策");
      }
      result = await this.fallbackGithub.submitPrReview(project.rootPath, prNumber, event, body);
    }
    this.invalidateCache();
    return result;
  }

  /** Wave P12-1: 切换 PR / MR 的草稿（Draft）与就绪（Ready）状态。 */
  async setPullRequestDraft(
    projectId: string,
    prNumber: number,
    draft: boolean,
  ): Promise<VcsUpdatePrDraftResult> {
    const project = this.db.getProject(projectId);
    if (!project) {
      throw new Error("项目不存在");
    }
    let result: VcsUpdatePrDraftResult;
    if (this.router) {
      const match = await this.router.resolveForDirectory(project.rootPath);
      if (!match.ok) throw new Error(match.reason);
      if (!match.adapter.setPrDraft) {
        throw new Error(`${match.providerId} 暂不支持切换草稿状态`);
      }
      result = await match.adapter.setPrDraft(match.ctx, prNumber, draft);
    } else {
      if (!this.fallbackGithub.setPrDraft) {
        throw new Error("当前模式不支持切换 PR 草稿状态");
      }
      result = await this.fallbackGithub.setPrDraft(project.rootPath, prNumber, draft);
    }
    this.invalidateCache();
    return result;
  }
}
