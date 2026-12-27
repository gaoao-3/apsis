import type { GitHubService } from "../github/GitHubService.ts";
import { ForgejoVcsAdapter } from "./ForgejoVcsAdapter.ts";
import { GitLabVcsAdapter, type VcsFetchFn } from "./GitLabVcsAdapter.ts";
import {
  parseGitRemoteUrl,
  readOriginRemoteUrl,
  resolveVcsProviderForRemote,
  type ParsedGitRemote,
} from "./remoteUrlParser.ts";
import type { VcsAdapterContext, VcsProviderAdapter } from "./vcsAdapterTypes.ts";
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
    "listPullRequestsForRepo" | "getPullRequestFiles" | "mergePr" | "listIssuesForRepo" | "getIssueDetail" | "postIssueComment"
  >,
): VcsProviderAdapter {
  return {
    providerId: "github",
    listPullRequestsForRepo: (ctx, state, limit) => github.listPullRequestsForRepo(ctx.cwd, state, limit),
    getPullRequestFiles: (ctx, prNumber) => github.getPullRequestFiles(ctx.cwd, prNumber),
    mergePr: (ctx, prNumber, method) => github.mergePr(ctx.cwd, prNumber, method),
    listIssuesForRepo: (ctx, state, limit) => github.listIssuesForRepo(ctx.cwd, state, limit),
    getIssueDetail: (ctx, issueNumber) => github.getIssueDetail(ctx.cwd, issueNumber),
    postIssueComment: (ctx, issueNumber, body) => github.postIssueComment(ctx.cwd, issueNumber, body),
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
}
