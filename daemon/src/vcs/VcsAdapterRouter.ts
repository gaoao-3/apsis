import type {
  GitHubCreatePrResult,
  GitHubMergePrResult,
  GitHubRunFailedLogResponse,
  GitHubService,
} from "../github/GitHubService.ts";
import { ForgejoVcsAdapter } from "./ForgejoVcsAdapter.ts";
import { GitLabVcsAdapter, type VcsFetchFn } from "./GitLabVcsAdapter.ts";
import {
  parseGitRemoteUrl,
  readCurrentGitBranch,
  readOriginRemoteUrl,
  resolveVcsProviderForRemote,
  type ParsedGitRemote,
} from "./remoteUrlParser.ts";
import type {
  VcsAdapterContext,
  VcsCreatePrInput,
  VcsProviderAdapter,
  VcsRerunRunResult,
  VcsThreadOverviewResponse,
} from "./vcsAdapterTypes.ts";
import type { VcsProviderId, VcsProvidersService, VcsProvidersStoredSettings } from "./VcsProvidersService.ts";

export type ReadRemoteUrlFn = (cwd: string) => Promise<string | null>;

export interface ResolvedAdapterMatch {
  readonly ok: true;
  readonly providerId: VcsProviderId;
  readonly adapter: VcsProviderAdapter;
  readonly ctx: VcsAdapterContext;
}

export interface ResolvedAdapterMiss {
  readonly ok: false;
  readonly providerId: VcsProviderId | null;
  readonly reason: string;
}

export type ResolvedAdapterResult = ResolvedAdapterMatch | ResolvedAdapterMiss;

export function createGitHubVcsAdapter(
  github: Pick<
    GitHubService,
    | "getOverview"
    | "createPr"
    | "postPrComment"
    | "getRunFailedLog"
    | "listPullRequestsForRepo"
    | "getPullRequestFiles"
    | "mergePr"
    | "listIssuesForRepo"
    | "getIssueDetail"
    | "postIssueComment"
  > &
    Partial<Pick<GitHubService, "createIssue" | "submitPrReview" | "updateIssueState" | "setPrDraft" | "rerunRun">>,
): VcsProviderAdapter {
  return {
    providerId: "github",
    getOverview: async (ctx) => ({ ...(await github.getOverview(ctx.cwd)), provider: "github" }),
    createPr: (ctx, input) => github.createPr(ctx.cwd, input),
    postPrComment: (ctx, prNumber, body) => github.postPrComment(ctx.cwd, prNumber, body),
    submitPrReview: github.submitPrReview
      ? (ctx, prNumber, event, body) => github.submitPrReview!(ctx.cwd, prNumber, event, body)
      : undefined,
    setPrDraft: github.setPrDraft
      ? (ctx, prNumber, draft) => github.setPrDraft!(ctx.cwd, prNumber, draft)
      : undefined,
    getRunFailedLog: (ctx, runId) => github.getRunFailedLog(ctx.cwd, runId),
    rerunRun: github.rerunRun
      ? (ctx, runId) => github.rerunRun!(ctx.cwd, runId)
      : undefined,
    listPullRequestsForRepo: (ctx, state, limit) => github.listPullRequestsForRepo(ctx.cwd, state, limit),
    getPullRequestFiles: (ctx, prNumber) => github.getPullRequestFiles(ctx.cwd, prNumber),
    mergePr: (ctx, prNumber, method) => github.mergePr(ctx.cwd, prNumber, method),
    listIssuesForRepo: (ctx, state, limit) => github.listIssuesForRepo(ctx.cwd, state, limit),
    getIssueDetail: (ctx, issueNumber) => github.getIssueDetail(ctx.cwd, issueNumber),
    postIssueComment: (ctx, issueNumber, body) => github.postIssueComment(ctx.cwd, issueNumber, body),
    createIssue: github.createIssue ? (ctx, input) => github.createIssue!(ctx.cwd, input) : undefined,
    updateIssueState: github.updateIssueState
      ? (ctx, issueNumber, state) => github.updateIssueState!(ctx.cwd, issueNumber, state)
      : undefined,
  };
}

/**
 * 统一多平台 VCS 路由器：根据本地仓库 `origin` 远端与 `VcsProvidersService` 设置，
 * 自动将每个项目分发至 GitHub / GitLab / Forgejo 适配器。
 */
export class VcsAdapterRouter {
  private readonly adapters: Record<VcsProviderId, VcsProviderAdapter>;
  private readonly loadSettings: () => VcsProvidersStoredSettings;
  private readonly readRemoteUrl: ReadRemoteUrlFn;

  constructor(options: {
    readonly github: VcsProviderAdapter;
    readonly gitlab: VcsProviderAdapter;
    readonly forgejo: VcsProviderAdapter;
    readonly loadSettings: () => VcsProvidersStoredSettings;
    readonly readRemoteUrl?: ReadRemoteUrlFn;
  }) {
    this.adapters = {
      github: options.github,
      gitlab: options.gitlab,
      forgejo: options.forgejo,
    };
    this.loadSettings = options.loadSettings;
    this.readRemoteUrl = options.readRemoteUrl ?? readOriginRemoteUrl;
  }

  static createDefault(options: {
    readonly github: GitHubService;
    readonly vcsProviders: VcsProvidersService;
    readonly fetchFn?: VcsFetchFn;
    readonly readRemoteUrl?: ReadRemoteUrlFn;
  }): VcsAdapterRouter {
    return new VcsAdapterRouter({
      github: createGitHubVcsAdapter(options.github),
      gitlab: new GitLabVcsAdapter({
        resolveToken: () => options.vcsProviders.getEffectiveToken("gitlab"),
        resolveHost: () => options.vcsProviders.getEffectiveHost("gitlab"),
        fetchFn: options.fetchFn,
      }),
      forgejo: new ForgejoVcsAdapter({
        resolveToken: () => options.vcsProviders.getEffectiveToken("forgejo"),
        resolveHost: () => options.vcsProviders.getEffectiveHost("forgejo"),
        fetchFn: options.fetchFn,
      }),
      loadSettings: () => options.vcsProviders.loadSettings(),
      readRemoteUrl: options.readRemoteUrl,
    });
  }

  async resolveForDirectory(cwd: string): Promise<ResolvedAdapterResult> {
    const rawUrl = await this.readRemoteUrl(cwd);
    if (!rawUrl) {
      return { ok: false, providerId: null, reason: "当前项目未绑定 Git 远端仓库" };
    }
    const remote: ParsedGitRemote | null = parseGitRemoteUrl(rawUrl);
    if (!remote) {
      return { ok: false, providerId: null, reason: `无法解析远端地址：${rawUrl.slice(0, 80)}` };
    }
    const settings = this.loadSettings();
    const providerId = resolveVcsProviderForRemote(remote, settings);
    if (!providerId) {
      // 检查是否是因为该提供方被用户关闭
      const allEnabled: VcsProvidersStoredSettings = {
        github: { ...settings.github, enabled: true },
        gitlab: { ...settings.gitlab, enabled: true },
        forgejo: { ...settings.forgejo, enabled: true },
      };
      const disabledCandidate = resolveVcsProviderForRemote(remote, allEnabled);
      if (disabledCandidate) {
        return {
          ok: false,
          providerId: disabledCandidate,
          reason: `已在设置中关闭 ${disabledCandidate} 提供方`,
        };
      }
      return {
        ok: false,
        providerId: null,
        reason: `远端域名 ${remote.host} 暂未匹配 GitHub / GitLab / Forgejo（可在版本控制设置中配置自建 Host）`,
      };
    }
    return {
      ok: true,
      providerId,
      adapter: this.adapters[providerId],
      ctx: { cwd, remote },
    };
  }

  async getOverviewForDirectory(cwd: string): Promise<VcsThreadOverviewResponse> {
    const resolved = await this.resolveForDirectory(cwd);
    if (!resolved.ok) {
      const currentBranch = await readCurrentGitBranch(cwd);
      return {
        ...(resolved.providerId ? { provider: resolved.providerId } : {}),
        available: false,
        reason: resolved.reason,
        repo: null,
        currentBranch,
        currentBranchPr: null,
        prs: [],
        runs: [],
        fetchedAt: new Date().toISOString(),
      };
    }
    if (!resolved.adapter.getOverview) {
      return {
        provider: resolved.providerId,
        available: false,
        reason: `${resolved.providerId} 暂不支持仓库概览`,
        repo: null,
        currentBranch: null,
        currentBranchPr: null,
        prs: [],
        runs: [],
        fetchedAt: new Date().toISOString(),
      };
    }
    return resolved.adapter.getOverview(resolved.ctx);
  }

  async createPrForDirectory(cwd: string, input: VcsCreatePrInput): Promise<GitHubCreatePrResult> {
    const resolved = await this.resolveForDirectory(cwd);
    if (!resolved.ok) {
      throw new Error(resolved.reason);
    }
    if (!resolved.adapter.createPr) {
      throw new Error(`${resolved.providerId} 暂不支持创建 PR/MR`);
    }
    return resolved.adapter.createPr(resolved.ctx, input);
  }

  async mergePrForDirectory(
    cwd: string,
    prNumber: number,
    method: "squash" | "merge" | "rebase" = "squash",
  ): Promise<GitHubMergePrResult> {
    const resolved = await this.resolveForDirectory(cwd);
    if (!resolved.ok) {
      throw new Error(resolved.reason);
    }
    return resolved.adapter.mergePr(resolved.ctx, prNumber, method);
  }

  async getRunFailedLogForDirectory(cwd: string, runId: number): Promise<GitHubRunFailedLogResponse> {
    const resolved = await this.resolveForDirectory(cwd);
    if (!resolved.ok) {
      throw new Error(resolved.reason);
    }
    if (!resolved.adapter.getRunFailedLog) {
      throw new Error(`${resolved.providerId} 暂不支持拉取 CI 失败日志`);
    }
    return resolved.adapter.getRunFailedLog(resolved.ctx, runId);
  }

  async rerunRunForDirectory(cwd: string, runId: number): Promise<VcsRerunRunResult> {
    const resolved = await this.resolveForDirectory(cwd);
    if (!resolved.ok) {
      throw new Error(resolved.reason);
    }
    if (!resolved.adapter.rerunRun) {
      throw new Error(`${resolved.providerId} 暂不支持远程重跑 CI 任务`);
    }
    return resolved.adapter.rerunRun(resolved.ctx, runId);
  }
}
