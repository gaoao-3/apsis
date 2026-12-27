import type {
  GitHubCreatePrResult,
  GitHubMergePrResult,
  GitHubOverviewResponse,
  GitHubPrFilesResponse,
  GitHubRepoPullsResult,
  GitHubRunFailedLogResponse,
} from "../github/GitHubService.ts";
import type { ParsedGitRemote } from "./remoteUrlParser.ts";
import type { VcsProviderId } from "./VcsProvidersService.ts";

export interface VcsIssueItem {
  readonly number: number;
  readonly title: string;
  readonly state: string; // "OPEN" | "CLOSED"
  readonly author: string;
  readonly labels: readonly string[];
  readonly assignees: readonly string[];
  readonly commentsCount: number;
  readonly url: string;
  readonly updatedAt: string;
  readonly createdAt: string;
  readonly bodyPreview: string;
}

export interface VcsIssueCommentItem {
  readonly id: string;
  readonly author: string;
  readonly body: string;
  readonly createdAt: string;
  readonly url?: string | null;
}

export interface VcsRepoIssuesResult {
  readonly available: boolean;
  readonly reason: string | null;
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  } | null;
  readonly issues: readonly VcsIssueItem[];
}

export interface VcsIssueDetailResult {
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  };
  readonly issue: VcsIssueItem & { readonly body: string };
  readonly comments: readonly VcsIssueCommentItem[];
  readonly fetchedAt: string;
}

export interface VcsPostCommentResult {
  readonly ok: boolean;
  readonly comment: VcsIssueCommentItem;
}

export interface VcsCreateIssueInput {
  readonly title: string;
  readonly body?: string;
  readonly labels?: readonly string[];
}

export interface VcsCreateIssueResult {
  readonly ok: boolean;
  readonly issue: VcsIssueItem;
}

export type VcsPrReviewEvent = "approve" | "request_changes" | "comment";

export interface VcsSubmitPrReviewResult {
  readonly ok: boolean;
  readonly event: VcsPrReviewEvent;
  readonly message: string;
}

export type VcsIssueStateTarget = "open" | "closed";

export interface VcsUpdateIssueStateResult {
  readonly ok: boolean;
  readonly state: "OPEN" | "CLOSED";
  readonly message: string;
}

/** Wave P12-1: 切换 PR / MR 的草稿（Draft）与就绪（Ready）状态结果。 */
export interface VcsUpdatePrDraftResult {
  readonly ok: boolean;
  readonly isDraft: boolean;
  readonly message: string;
}

/** Wave P12-1: 重跑失败 CI 工作流 / Pipeline 的响应结果。 */
export interface VcsRerunRunResult {
  readonly ok: boolean;
  readonly runId: number;
  readonly message: string;
}

export interface VcsCreatePrInput {
  readonly title?: string;
  readonly body?: string;
  readonly base?: string;
  readonly draft?: boolean;
}

export interface VcsThreadOverviewResponse extends GitHubOverviewResponse {
  readonly provider?: VcsProviderId;
}

export interface VcsAdapterContext {
  readonly cwd: string;
  readonly remote: ParsedGitRemote;
}

/**
 * 统一跨平台 VCS 适配器契约（Wave P3 / P4）：
 * GitHub（gh CLI / GH_TOKEN）、GitLab（REST API v4）、Forgejo/Gitea（REST API v1）
 * 共享完全一致的 PR/MR、CI 概览与 Issue 数据契约，向上屏蔽平台差异。
 */
export interface VcsProviderAdapter {
  readonly providerId: VcsProviderId;
  getOverview?(ctx: VcsAdapterContext): Promise<VcsThreadOverviewResponse>;
  createPr?(ctx: VcsAdapterContext, input: VcsCreatePrInput): Promise<GitHubCreatePrResult>;
  postPrComment?(ctx: VcsAdapterContext, prNumber: number, body: string): Promise<VcsPostCommentResult>;
  submitPrReview?(
    ctx: VcsAdapterContext,
    prNumber: number,
    event: VcsPrReviewEvent,
    body?: string,
  ): Promise<VcsSubmitPrReviewResult>;
  setPrDraft?(
    ctx: VcsAdapterContext,
    prNumber: number,
    draft: boolean,
  ): Promise<VcsUpdatePrDraftResult>;
  getRunFailedLog?(ctx: VcsAdapterContext, runId: number): Promise<GitHubRunFailedLogResponse>;
  rerunRun?(ctx: VcsAdapterContext, runId: number): Promise<VcsRerunRunResult>;
  listPullRequestsForRepo(
    ctx: VcsAdapterContext,
    state: "open" | "all",
    limit?: number,
  ): Promise<GitHubRepoPullsResult>;
  getPullRequestFiles(ctx: VcsAdapterContext, prNumber: number): Promise<GitHubPrFilesResponse>;
  mergePr(
    ctx: VcsAdapterContext,
    prNumber: number,
    method: "squash" | "merge" | "rebase",
  ): Promise<GitHubMergePrResult>;
  listIssuesForRepo(
    ctx: VcsAdapterContext,
    state: "open" | "all",
    limit?: number,
  ): Promise<VcsRepoIssuesResult>;
  getIssueDetail(ctx: VcsAdapterContext, issueNumber: number): Promise<VcsIssueDetailResult>;
  postIssueComment(ctx: VcsAdapterContext, issueNumber: number, body: string): Promise<VcsPostCommentResult>;
  createIssue?(ctx: VcsAdapterContext, input: VcsCreateIssueInput): Promise<VcsCreateIssueResult>;
  updateIssueState?(
    ctx: VcsAdapterContext,
    issueNumber: number,
    state: VcsIssueStateTarget,
  ): Promise<VcsUpdateIssueStateResult>;
}
