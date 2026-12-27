import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { prepareCommandForSpawn } from "../platform.ts";
import type {
  VcsCreateIssueInput,
  VcsCreateIssueResult,
  VcsIssueCommentItem,
  VcsIssueDetailResult,
  VcsIssueItem,
  VcsIssueStateTarget,
  VcsPostCommentResult,
  VcsPrReviewEvent,
  VcsRepoIssuesResult,
  VcsRerunRunResult,
  VcsSubmitPrReviewResult,
  VcsUpdateIssueStateResult,
  VcsUpdatePrDraftResult,
} from "../vcs/vcsAdapterTypes.ts";

const execFileAsync = promisify(execFile);

export type ExecCommandFn = (
  file: string,
  args: readonly string[],
  options: { cwd: string; timeout?: number; maxBuffer?: number; env?: NodeJS.ProcessEnv },
) => Promise<{ stdout: string; stderr: string }>;

const defaultExec: ExecCommandFn = async (file, args, options) => {
  const prepared = prepareCommandForSpawn(file, args);
  const { stdout, stderr } = await execFileAsync(prepared.command, prepared.args, {
    cwd: options.cwd,
    timeout: options.timeout ?? 20_000,
    maxBuffer: options.maxBuffer ?? 2 * 1024 * 1024,
    encoding: "utf8",
    windowsHide: prepared.windowsHide,
    ...(options.env ? { env: options.env } : {}),
    ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
  });
  return { stdout: String(stdout ?? ""), stderr: String(stderr ?? "") };
};

export interface GitHubPrChecksSummary {
  readonly pass: number;
  readonly fail: number;
  readonly pending: number;
  readonly state: "success" | "failure" | "pending" | "none";
}

export interface GitHubPrItem {
  readonly number: number;
  readonly title: string;
  readonly state: string;
  readonly isDraft: boolean;
  readonly headRefName: string;
  readonly baseRefName: string;
  readonly headSha?: string | null;
  readonly author: string;
  readonly labels?: readonly string[];
  readonly url: string;
  readonly updatedAt: string;
  readonly additions: number;
  readonly deletions: number;
  readonly changedFiles: number;
  readonly reviewDecision: string | null;
  readonly checks: GitHubPrChecksSummary;
}

export interface GitHubPrFileItem {
  readonly path: string;
  readonly previousPath: string | null;
  readonly status: string;
  readonly additions: number;
  readonly deletions: number;
  readonly blobSha: string;
  readonly patch: string;
  readonly truncated: boolean;
}

export interface GitHubPrCommentItem {
  readonly id: string;
  readonly author: string;
  readonly body: string;
  readonly createdAt: string;
  readonly url?: string | null;
  readonly reviewState?: string | null;
}

export interface GitHubPrFilesResponse {
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  };
  readonly pr: GitHubPrItem & { readonly body: string };
  readonly headSha: string;
  readonly files: readonly GitHubPrFileItem[];
  readonly comments?: readonly GitHubPrCommentItem[];
  readonly fetchedAt: string;
}

export interface GitHubRepoPullsResult {
  readonly available: boolean;
  readonly reason: string | null;
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  } | null;
  readonly prs: readonly GitHubPrItem[];
}

export interface GitHubWorkflowRunItem {
  readonly databaseId: number;
  readonly displayTitle: string;
  readonly workflowName: string;
  readonly headBranch: string;
  readonly headSha: string;
  readonly status: string;
  readonly conclusion: string;
  readonly event: string;
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly url: string;
}

export interface GitHubOverviewResponse {
  readonly available: boolean;
  readonly reason: string | null;
  readonly repo: {
    readonly nameWithOwner: string;
    readonly defaultBranch: string;
    readonly url: string;
  } | null;
  readonly currentBranch: string | null;
  readonly currentBranchPr: GitHubPrItem | null;
  readonly prs: readonly GitHubPrItem[];
  readonly runs: readonly GitHubWorkflowRunItem[];
  readonly fetchedAt: string;
}

export interface GitHubRunJobSummary {
  readonly name: string;
  readonly status: string;
  readonly conclusion: string;
}

export interface GitHubRunFailedLogResponse {
  readonly runId: number;
  readonly displayTitle: string;
  readonly workflowName: string;
  readonly headBranch: string;
  readonly headSha: string;
  readonly conclusion: string;
  readonly url: string;
  readonly failedJobs: readonly GitHubRunJobSummary[];
  readonly logTail: string;
  readonly truncated: boolean;
}

export interface GitHubCreatePrResult {
  readonly ok: boolean;
  readonly url: string;
  readonly number: number | null;
  readonly title: string;
  readonly message: string;
}

export interface GitHubMergePrResult {
  readonly ok: boolean;
  readonly number: number;
  readonly method: "squash" | "merge" | "rebase";
  readonly message: string;
}

// 剥离终端 ANSI 颜色/控制转义码，保证日志可读且不污染 Agent 上下文
const ANSI_ESCAPE_RE = /\x1B(?:[@-Z\\-_]|\[[0-?]*[ -/]*[@-~])/g;
const SAFE_BRANCH_RE = /^[A-Za-z0-9._/@+-]{1,160}$/;

function stripAnsi(raw: string): string {
  return raw.replace(ANSI_ESCAPE_RE, "");
}

function summarizeChecks(rollup: unknown): GitHubPrChecksSummary {
  if (!Array.isArray(rollup) || rollup.length === 0) {
    return { pass: 0, fail: 0, pending: 0, state: "none" };
  }
  let pass = 0;
  let fail = 0;
  let pending = 0;
  for (const item of rollup) {
    if (!item || typeof item !== "object") continue;
    const rec = item as Record<string, unknown>;
    const conclusion = String(rec.conclusion ?? rec.state ?? "").toUpperCase();
    const status = String(rec.status ?? "").toUpperCase();
    if (
      conclusion === "FAILURE" ||
      conclusion === "TIMED_OUT" ||
      conclusion === "CANCELLED" ||
      conclusion === "ACTION_REQUIRED" ||
      conclusion === "ERROR"
    ) {
      fail += 1;
    } else if (
      conclusion === "SUCCESS" ||
      conclusion === "NEUTRAL" ||
      conclusion === "SKIPPED"
    ) {
      pass += 1;
    } else if (
      status === "IN_PROGRESS" ||
      status === "QUEUED" ||
      status === "PENDING" ||
      conclusion === "PENDING" ||
      conclusion === ""
    ) {
      pending += 1;
    } else {
      pass += 1;
    }
  }
  const state: GitHubPrChecksSummary["state"] =
    fail > 0 ? "failure" : pending > 0 ? "pending" : pass > 0 ? "success" : "none";
  return { pass, fail, pending, state };
}

function mapPrItem(raw: Record<string, unknown>): GitHubPrItem {
  const authorObj = raw.author && typeof raw.author === "object" ? (raw.author as Record<string, unknown>) : null;
  const labelsRaw = Array.isArray(raw.labels) ? raw.labels : [];
  const labels: string[] = [];
  for (const item of labelsRaw) {
    if (typeof item === "string" && item.trim()) {
      labels.push(item.trim());
    } else if (item && typeof item === "object" && "name" in item) {
      const name = String((item as { name?: unknown }).name ?? "").trim();
      if (name) labels.push(name);
    }
  }
  const headSha = typeof raw.headRefOid === "string" && raw.headRefOid.trim() ? raw.headRefOid.trim() : null;
  return {
    number: Number(raw.number ?? 0),
    title: String(raw.title ?? ""),
    state: String(raw.state ?? "OPEN"),
    isDraft: Boolean(raw.isDraft),
    headRefName: String(raw.headRefName ?? ""),
    baseRefName: String(raw.baseRefName ?? ""),
    ...(headSha ? { headSha } : {}),
    author: String(authorObj?.login ?? authorObj?.name ?? ""),
    ...(labels.length > 0 ? { labels } : {}),
    url: String(raw.url ?? ""),
    updatedAt: String(raw.updatedAt ?? ""),
    additions: Number(raw.additions ?? 0),
    deletions: Number(raw.deletions ?? 0),
    changedFiles: Number(raw.changedFiles ?? 0),
    reviewDecision: raw.reviewDecision ? String(raw.reviewDecision) : null,
    checks: summarizeChecks(raw.statusCheckRollup),
  };
}

function mapRunItem(raw: Record<string, unknown>): GitHubWorkflowRunItem {
  return {
    databaseId: Number(raw.databaseId ?? 0),
    displayTitle: String(raw.displayTitle ?? ""),
    workflowName: String(raw.workflowName ?? ""),
    headBranch: String(raw.headBranch ?? ""),
    headSha: String(raw.headSha ?? "").slice(0, 12),
    status: String(raw.status ?? ""),
    conclusion: String(raw.conclusion ?? ""),
    event: String(raw.event ?? ""),
    createdAt: String(raw.createdAt ?? ""),
    updatedAt: String(raw.updatedAt ?? ""),
    url: String(raw.url ?? ""),
  };
}

function friendlyGhError(err: unknown): string {
  const msg = err instanceof Error ? err.message : String(err);
  const stderr =
    err && typeof err === "object" && "stderr" in err ? String((err as { stderr?: unknown }).stderr ?? "") : "";
  const combined = `${msg}\n${stderr}`.trim();
  if (/ENOENT|not found/i.test(combined)) return "宿主机未安装 GitHub CLI (gh)";
  if (/gh auth login|not logged into|authentication/i.test(combined)) return "宿主机 gh 尚未登录，请先运行 gh auth login";
  if (/not a git repository|none of the git remotes/i.test(combined)) return "当前工作区未绑定 GitHub 远程仓库";
  return (stderr || msg).trim().slice(0, 260) || "GitHub CLI 调用失败";
}

export class GitHubService {
  private readonly exec: ExecCommandFn;

  constructor(
    exec: ExecCommandFn = defaultExec,
    options?: { readonly resolveToken?: () => string | null },
  ) {
    this.exec = (file, args, opts) => {
      if (file === "gh") {
        const token = options?.resolveToken?.()?.trim();
        if (token) {
          return exec(file, args, {
            ...opts,
            env: { ...process.env, ...(opts.env ?? {}), GH_TOKEN: token },
          });
        }
      }
      return exec(file, args, opts);
    };
  }

  async getOverview(cwd: string): Promise<GitHubOverviewResponse> {
    const fetchedAt = new Date().toISOString();
    let currentBranch: string | null = null;
    try {
      const br = await this.exec("git", ["rev-parse", "--abbrev-ref", "HEAD"], { cwd, timeout: 6_000 });
      const b = br.stdout.trim();
      if (b && b !== "HEAD") currentBranch = b;
    } catch {
      currentBranch = null;
    }

    let repo: GitHubOverviewResponse["repo"] = null;
    try {
      const repoOut = await this.exec(
        "gh",
        ["repo", "view", "--json", "nameWithOwner,defaultBranchRef,url"],
        { cwd, timeout: 15_000 },
      );
      const parsed = JSON.parse(repoOut.stdout) as {
        nameWithOwner?: string;
        defaultBranchRef?: { name?: string };
        url?: string;
      };
      if (!parsed.nameWithOwner) {
        return {
          available: false,
          reason: "无法识别当前仓库对应的 GitHub 远端",
          repo: null,
          currentBranch,
          currentBranchPr: null,
          prs: [],
          runs: [],
          fetchedAt,
        };
      }
      repo = {
        nameWithOwner: parsed.nameWithOwner,
        defaultBranch: parsed.defaultBranchRef?.name || "main",
        url: parsed.url || `https://github.com/${parsed.nameWithOwner}`,
      };
    } catch (err) {
      return {
        available: false,
        reason: friendlyGhError(err),
        repo: null,
        currentBranch,
        currentBranchPr: null,
        prs: [],
        runs: [],
        fetchedAt,
      };
    }

    const [prsRes, runsRes] = await Promise.allSettled([
      this.exec(
        "gh",
        [
          "pr",
          "list",
          "--limit",
          "15",
          "--json",
          "number,title,state,isDraft,headRefName,baseRefName,author,url,updatedAt,additions,deletions,changedFiles,reviewDecision,statusCheckRollup",
        ],
        { cwd, timeout: 18_000 },
      ),
      this.exec(
        "gh",
        [
          "run",
          "list",
          "--limit",
          "10",
          "--json",
          "databaseId,displayTitle,workflowName,headBranch,headSha,status,conclusion,event,createdAt,updatedAt,url",
        ],
        { cwd, timeout: 18_000 },
      ),
    ]);

    const prs: GitHubPrItem[] = [];
    if (prsRes.status === "fulfilled") {
      try {
        const arr = JSON.parse(prsRes.value.stdout) as Record<string, unknown>[];
        if (Array.isArray(arr)) {
          for (const raw of arr) prs.push(mapPrItem(raw));
        }
      } catch {
        // ignore parse failure
      }
    }

    const runs: GitHubWorkflowRunItem[] = [];
    if (runsRes.status === "fulfilled") {
      try {
        const arr = JSON.parse(runsRes.value.stdout) as Record<string, unknown>[];
        if (Array.isArray(arr)) {
          for (const raw of arr) runs.push(mapRunItem(raw));
        }
      } catch {
        // ignore parse failure
      }
    }

    const currentBranchPr = currentBranch
      ? prs.find((p) => p.headRefName === currentBranch) ?? null
      : null;

    return {
      available: true,
      reason: null,
      repo,
      currentBranch,
      currentBranchPr,
      prs,
      runs,
      fetchedAt,
    };
  }

  async getRunFailedLog(cwd: string, runId: number): Promise<GitHubRunFailedLogResponse> {
    if (!Number.isInteger(runId) || runId <= 0) {
      throw new Error("非法的 Workflow Run ID");
    }

    const [metaOut, logRes] = await Promise.all([
      this.exec(
        "gh",
        [
          "run",
          "view",
          String(runId),
          "--json",
          "databaseId,displayTitle,workflowName,headBranch,headSha,conclusion,url,jobs",
        ],
        { cwd, timeout: 18_000 },
      ),
      this.exec("gh", ["run", "view", String(runId), "--log-failed"], {
        cwd,
        timeout: 25_000,
        maxBuffer: 4 * 1024 * 1024,
      }).catch((err) => ({
        stdout: "",
        stderr: friendlyGhError(err),
      })),
    ]);

    const meta = JSON.parse(metaOut.stdout) as {
      displayTitle?: string;
      workflowName?: string;
      headBranch?: string;
      headSha?: string;
      conclusion?: string;
      url?: string;
      jobs?: Array<{ name?: string; status?: string; conclusion?: string }>;
    };

    const failedJobs: GitHubRunJobSummary[] = (meta.jobs ?? [])
      .filter((j) => {
        const c = String(j.conclusion ?? "").toLowerCase();
        return c === "failure" || c === "timed_out" || c === "cancelled";
      })
      .map((j) => ({
        name: String(j.name ?? "unnamed job"),
        status: String(j.status ?? ""),
        conclusion: String(j.conclusion ?? ""),
      }));

    const cleaned = stripAnsi(logRes.stdout || logRes.stderr || "").replace(/\r\n/g, "\n").trim();
    const lines = cleaned ? cleaned.split("\n") : [];
    const maxLines = 180;
    const maxChars = 14_000;
    let truncated = false;
    let tailLines = lines;
    if (tailLines.length > maxLines) {
      tailLines = tailLines.slice(-maxLines);
      truncated = true;
    }
    let logTail = tailLines.join("\n");
    if (logTail.length > maxChars) {
      logTail = logTail.slice(-maxChars);
      truncated = true;
    }

    return {
      runId,
      displayTitle: String(meta.displayTitle ?? `Run #${runId}`),
      workflowName: String(meta.workflowName ?? ""),
      headBranch: String(meta.headBranch ?? ""),
      headSha: String(meta.headSha ?? "").slice(0, 12),
      conclusion: String(meta.conclusion ?? ""),
      url: String(meta.url ?? ""),
      failedJobs,
      logTail: logTail || "暂无失败日志输出（任务可能仍在运行或无错误日志）",
      truncated,
    };
  }

  async createPr(
    cwd: string,
    input: {
      readonly title?: string;
      readonly body?: string;
      readonly base?: string;
      readonly draft?: boolean;
    },
  ): Promise<GitHubCreatePrResult> {
    let title = (input.title ?? "").trim();
    let body = (input.body ?? "").trim();
    const base = (input.base ?? "").trim();

    if (base) {
      if (base.startsWith("-") || !SAFE_BRANCH_RE.test(base)) {
        throw new Error("非法的目标分支名");
      }
    }

    if (!title) {
      try {
        const logOut = await this.exec("git", ["log", "-1", "--format=%s"], { cwd, timeout: 6_000 });
        title = logOut.stdout.trim();
      } catch {
        // fallback below
      }
    }
    if (!title) {
      throw new Error("请填写 PR 标题（或确保当前分支存在提交记录）");
    }

    if (!body) {
      try {
        const commitsOut = await this.exec("git", ["log", "--oneline", "-n", "8"], { cwd, timeout: 6_000 });
        const commits = commitsOut.stdout.trim();
        body = commits ? `## 最近提交\n\n\`\`\`\n${commits}\n\`\`\`` : "Created via Apsis Mobile";
      } catch {
        body = "Created via Apsis Mobile";
      }
    }

    const args = ["pr", "create", "--title", title, "--body", body];
    if (base) args.push("--base", base);
    if (input.draft) args.push("--draft");

    try {
      const out = await this.exec("gh", args, { cwd, timeout: 25_000 });
      const combined = `${out.stdout}\n${out.stderr}`.trim();
      const urlMatch = /https:\/\/github\.com\/[^\s]+\/pull\/(\d+)/.exec(combined);
      const url = urlMatch ? urlMatch[0] : out.stdout.trim();
      const num = urlMatch ? Number(urlMatch[1]) : null;
      return {
        ok: true,
        url,
        number: Number.isFinite(num) ? num : null,
        title,
        message: num ? `PR #${num} 已创建` : "PR 已创建",
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  async mergePr(
    cwd: string,
    prNumber: number,
    method: "squash" | "merge" | "rebase" = "squash",
  ): Promise<GitHubMergePrResult> {
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      throw new Error("非法的 PR 编号");
    }
    const flag = method === "merge" ? "--merge" : method === "rebase" ? "--rebase" : "--squash";
    try {
      const out = await this.exec("gh", ["pr", "merge", String(prNumber), flag], {
        cwd,
        timeout: 25_000,
      });
      const msg = (out.stdout || out.stderr).trim() || `PR #${prNumber} 已按 ${method} 合并`;
      return { ok: true, number: prNumber, method, message: msg };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P2-B: 拉取单个项目目录对应的 GitHub PR 列表（供跨项目 PR 聚合服务调用）。 */
  async listPullRequestsForRepo(
    cwd: string,
    state: "open" | "all" = "open",
    limit = 20,
  ): Promise<GitHubRepoPullsResult> {
    let repo: GitHubRepoPullsResult["repo"] = null;
    try {
      const repoOut = await this.exec(
        "gh",
        ["repo", "view", "--json", "nameWithOwner,defaultBranchRef,url"],
        { cwd, timeout: 12_000 },
      );
      const parsed = JSON.parse(repoOut.stdout) as {
        nameWithOwner?: string;
        defaultBranchRef?: { name?: string };
        url?: string;
      };
      if (!parsed.nameWithOwner) {
        return { available: false, reason: "未识别 GitHub 远端", repo: null, prs: [] };
      }
      repo = {
        nameWithOwner: parsed.nameWithOwner,
        defaultBranch: parsed.defaultBranchRef?.name || "main",
        url: parsed.url || `https://github.com/${parsed.nameWithOwner}`,
      };
    } catch (err) {
      return { available: false, reason: friendlyGhError(err), repo: null, prs: [] };
    }

    try {
      const safeLimit = Math.max(1, Math.min(40, Math.floor(limit)));
      const prsOut = await this.exec(
        "gh",
        [
          "pr",
          "list",
          "--state",
          state === "all" ? "all" : "open",
          "--limit",
          String(safeLimit),
          "--json",
          "number,title,state,isDraft,headRefName,baseRefName,headRefOid,author,labels,url,updatedAt,additions,deletions,changedFiles,reviewDecision,statusCheckRollup",
        ],
        { cwd, timeout: 18_000 },
      );
      const rawArr = JSON.parse(prsOut.stdout) as Record<string, unknown>[];
      const prs = Array.isArray(rawArr) ? rawArr.map(mapPrItem) : [];
      return { available: true, reason: null, repo, prs };
    } catch (err) {
      return { available: false, reason: friendlyGhError(err), repo, prs: [] };
    }
  }

  /** Wave P2-B: 拉取指定 PR 的元信息与逐文件 Diff（用于移动端审阅与文件已阅勾选）。 */
  async getPullRequestFiles(cwd: string, prNumber: number): Promise<GitHubPrFilesResponse> {
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      throw new Error("非法的 PR 编号");
    }
    const fetchedAt = new Date().toISOString();
    let repo: GitHubPrFilesResponse["repo"];
    try {
      const repoOut = await this.exec(
        "gh",
        ["repo", "view", "--json", "nameWithOwner,defaultBranchRef,url"],
        { cwd, timeout: 12_000 },
      );
      const parsed = JSON.parse(repoOut.stdout) as {
        nameWithOwner?: string;
        defaultBranchRef?: { name?: string };
        url?: string;
      };
      if (!parsed.nameWithOwner) throw new Error("未绑定 GitHub 远程仓库");
      repo = {
        nameWithOwner: parsed.nameWithOwner,
        defaultBranch: parsed.defaultBranchRef?.name || "main",
        url: parsed.url || `https://github.com/${parsed.nameWithOwner}`,
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }

    try {
      const [metaOut, filesOut] = await Promise.all([
        this.exec(
          "gh",
          [
            "pr",
            "view",
            String(prNumber),
            "--json",
            "number,title,body,state,isDraft,headRefName,baseRefName,headRefOid,author,labels,url,updatedAt,additions,deletions,changedFiles,reviewDecision,statusCheckRollup,comments,reviews",
          ],
          { cwd, timeout: 18_000 },
        ),
        this.exec(
          "gh",
          ["api", `repos/${repo.nameWithOwner}/pulls/${prNumber}/files?per_page=100`],
          { cwd, timeout: 22_000, maxBuffer: 6 * 1024 * 1024 },
        ),
      ]);
      const rawMeta = JSON.parse(metaOut.stdout) as Record<string, unknown>;
      const mappedPr = mapPrItem(rawMeta);
      const headSha = mappedPr.headSha ?? String(rawMeta.headRefOid ?? "").trim();
      const body = String(rawMeta.body ?? "").slice(0, 6_000);
      const rawFiles = JSON.parse(filesOut.stdout) as Array<Record<string, unknown>>;
      const MAX_PATCH_CHARS = 60_000;
      const files: GitHubPrFileItem[] = (Array.isArray(rawFiles) ? rawFiles : []).slice(0, 100).map((f) => {
        const rawPatch = typeof f.patch === "string" ? f.patch : "";
        const truncated = rawPatch.length > MAX_PATCH_CHARS;
        const patch = truncated ? rawPatch.slice(0, MAX_PATCH_CHARS) : rawPatch;
        return {
          path: String(f.filename ?? ""),
          previousPath: typeof f.previous_filename === "string" && f.previous_filename ? f.previous_filename : null,
          status: String(f.status ?? "modified"),
          additions: Number(f.additions ?? 0),
          deletions: Number(f.deletions ?? 0),
          blobSha: String(f.sha ?? headSha),
          patch,
          truncated,
        };
      });
      const comments: GitHubPrCommentItem[] = [];
      const rawComments = Array.isArray(rawMeta.comments) ? (rawMeta.comments as Array<Record<string, unknown>>) : [];
      for (const c of rawComments) {
        const a = c.author && typeof c.author === "object" ? (c.author as Record<string, unknown>) : null;
        const text = String(c.body ?? "").trim();
        if (!text) continue;
        comments.push({
          id: String(c.id ?? `gh-c-${comments.length}`),
          author: String(a?.login ?? a?.name ?? "member"),
          body: text.slice(0, 4_000),
          createdAt: String(c.createdAt ?? ""),
          url: typeof c.url === "string" ? c.url : null,
          reviewState: null,
        });
      }
      const rawReviews = Array.isArray(rawMeta.reviews) ? (rawMeta.reviews as Array<Record<string, unknown>>) : [];
      for (const r of rawReviews) {
        const a = r.author && typeof r.author === "object" ? (r.author as Record<string, unknown>) : null;
        const state = typeof r.state === "string" ? r.state.trim().toUpperCase() : "";
        const text = String(r.body ?? "").trim();
        if (!text && state !== "APPROVED" && state !== "CHANGES_REQUESTED") continue;
        comments.push({
          id: String(r.id ?? `gh-r-${comments.length}`),
          author: String(a?.login ?? a?.name ?? "reviewer"),
          body: text.slice(0, 4_000),
          createdAt: String(r.submittedAt ?? r.createdAt ?? ""),
          url: null,
          reviewState: state || null,
        });
      }
      comments.sort((a, b) => Date.parse(a.createdAt || "0") - Date.parse(b.createdAt || "0"));
      return {
        repo,
        pr: { ...mappedPr, body },
        headSha,
        files,
        comments: comments.slice(-60),
        fetchedAt,
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P3: 拉取单个 GitHub 仓库的 Issue 列表（供跨平台 Issue 收件箱调用）。 */
  async listIssuesForRepo(
    cwd: string,
    state: "open" | "all" = "open",
    limit = 25,
  ): Promise<VcsRepoIssuesResult> {
    let repo: VcsRepoIssuesResult["repo"] = null;
    try {
      const repoOut = await this.exec(
        "gh",
        ["repo", "view", "--json", "nameWithOwner,defaultBranchRef,url"],
        { cwd, timeout: 12_000 },
      );
      const parsed = JSON.parse(repoOut.stdout) as {
        nameWithOwner?: string;
        defaultBranchRef?: { name?: string };
        url?: string;
      };
      if (!parsed.nameWithOwner) {
        return { available: false, reason: "未识别 GitHub 远端", repo: null, issues: [] };
      }
      repo = {
        nameWithOwner: parsed.nameWithOwner,
        defaultBranch: parsed.defaultBranchRef?.name || "main",
        url: parsed.url || `https://github.com/${parsed.nameWithOwner}`,
      };
    } catch (err) {
      return { available: false, reason: friendlyGhError(err), repo: null, issues: [] };
    }

    try {
      const safeLimit = Math.max(1, Math.min(40, Math.floor(limit)));
      const out = await this.exec(
        "gh",
        [
          "issue",
          "list",
          "--state",
          state === "all" ? "all" : "open",
          "--limit",
          String(safeLimit),
          "--json",
          "number,title,state,author,labels,assignees,comments,url,updatedAt,createdAt,body",
        ],
        { cwd, timeout: 18_000 },
      );
      const rawArr = JSON.parse(out.stdout) as Array<Record<string, unknown>>;
      const issues: VcsIssueItem[] = (Array.isArray(rawArr) ? rawArr : []).map((raw) => {
        const authorObj = raw.author && typeof raw.author === "object" ? (raw.author as Record<string, unknown>) : null;
        const labels = Array.isArray(raw.labels)
          ? raw.labels
              .map((l) => (typeof l === "string" ? l : String((l as { name?: unknown })?.name ?? "")))
              .map((s) => s.trim())
              .filter(Boolean)
          : [];
        const assignees = Array.isArray(raw.assignees)
          ? raw.assignees
              .map((a) => String((a as { login?: unknown; name?: unknown })?.login ?? (a as { name?: unknown })?.name ?? "").trim())
              .filter(Boolean)
          : [];
        const commentsCount = Array.isArray(raw.comments)
          ? raw.comments.length
          : Number((raw.comments as { totalCount?: unknown } | undefined)?.totalCount ?? raw.comments ?? 0);
        const bodyRaw = String(raw.body ?? "").replace(/\s+/g, " ").trim();
        return {
          number: Number(raw.number ?? 0),
          title: String(raw.title ?? ""),
          state: String(raw.state ?? "OPEN").toUpperCase(),
          author: String(authorObj?.login ?? authorObj?.name ?? ""),
          labels,
          assignees,
          commentsCount: Number.isFinite(commentsCount) ? commentsCount : 0,
          url: String(raw.url ?? ""),
          updatedAt: String(raw.updatedAt ?? ""),
          createdAt: String(raw.createdAt ?? ""),
          bodyPreview: bodyRaw.slice(0, 180),
        };
      });
      return { available: true, reason: null, repo, issues };
    } catch (err) {
      return { available: false, reason: friendlyGhError(err), repo, issues: [] };
    }
  }

  /** Wave P3: 读取单个 GitHub Issue 全文与最近评论。 */
  async getIssueDetail(cwd: string, issueNumber: number): Promise<VcsIssueDetailResult> {
    if (!Number.isInteger(issueNumber) || issueNumber <= 0) {
      throw new Error("非法的 Issue 编号");
    }
    const fetchedAt = new Date().toISOString();
    let repo: VcsIssueDetailResult["repo"];
    try {
      const repoOut = await this.exec(
        "gh",
        ["repo", "view", "--json", "nameWithOwner,defaultBranchRef,url"],
        { cwd, timeout: 12_000 },
      );
      const parsed = JSON.parse(repoOut.stdout) as {
        nameWithOwner?: string;
        defaultBranchRef?: { name?: string };
        url?: string;
      };
      if (!parsed.nameWithOwner) throw new Error("未绑定 GitHub 远程仓库");
      repo = {
        nameWithOwner: parsed.nameWithOwner,
        defaultBranch: parsed.defaultBranchRef?.name || "main",
        url: parsed.url || `https://github.com/${parsed.nameWithOwner}`,
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }

    try {
      const out = await this.exec(
        "gh",
        [
          "issue",
          "view",
          String(issueNumber),
          "--json",
          "number,title,body,state,author,labels,assignees,comments,url,updatedAt,createdAt",
        ],
        { cwd, timeout: 18_000 },
      );
      const raw = JSON.parse(out.stdout) as Record<string, unknown>;
      const authorObj = raw.author && typeof raw.author === "object" ? (raw.author as Record<string, unknown>) : null;
      const labels = Array.isArray(raw.labels)
        ? raw.labels
            .map((l) => (typeof l === "string" ? l : String((l as { name?: unknown })?.name ?? "")))
            .map((s) => s.trim())
            .filter(Boolean)
        : [];
      const assignees = Array.isArray(raw.assignees)
        ? raw.assignees
            .map((a) => String((a as { login?: unknown; name?: unknown })?.login ?? (a as { name?: unknown })?.name ?? "").trim())
            .filter(Boolean)
        : [];
      const rawComments = Array.isArray(raw.comments) ? (raw.comments as Array<Record<string, unknown>>) : [];
      const comments: VcsIssueCommentItem[] = rawComments.slice(-40).map((c, idx) => {
        const ca = c.author && typeof c.author === "object" ? (c.author as Record<string, unknown>) : null;
        return {
          id: String(c.id ?? `gh-c-${idx}`),
          author: String(ca?.login ?? ca?.name ?? ""),
          body: String(c.body ?? "").slice(0, 6_000),
          createdAt: String(c.createdAt ?? ""),
          url: typeof c.url === "string" ? c.url : null,
        };
      });
      const fullBody = String(raw.body ?? "").slice(0, 16_000);
      return {
        repo,
        issue: {
          number: Number(raw.number ?? issueNumber),
          title: String(raw.title ?? ""),
          state: String(raw.state ?? "OPEN").toUpperCase(),
          author: String(authorObj?.login ?? authorObj?.name ?? ""),
          labels,
          assignees,
          commentsCount: rawComments.length,
          url: String(raw.url ?? ""),
          updatedAt: String(raw.updatedAt ?? ""),
          createdAt: String(raw.createdAt ?? ""),
          bodyPreview: fullBody.replace(/\s+/g, " ").trim().slice(0, 180),
          body: fullBody,
        },
        comments,
        fetchedAt,
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P3: 给指定 GitHub Issue 发表评论。 */
  async postIssueComment(cwd: string, issueNumber: number, body: string): Promise<VcsPostCommentResult> {
    if (!Number.isInteger(issueNumber) || issueNumber <= 0) {
      throw new Error("非法的 Issue 编号");
    }
    const cleanBody = body.trim();
    if (!cleanBody) throw new Error("评论内容不能为空");
    try {
      const out = await this.exec("gh", ["issue", "comment", String(issueNumber), "--body", cleanBody], {
        cwd,
        timeout: 18_000,
      });
      const urlMatch = /https:\/\/github\.com\/[^\s]+/.exec(`${out.stdout}\n${out.stderr}`);
      return {
        ok: true,
        comment: {
          id: `gh-local-${Date.now()}`,
          author: "me",
          body: cleanBody,
          createdAt: new Date().toISOString(),
          url: urlMatch?.[0] ?? null,
        },
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P5: 给指定 GitHub PR 发表审阅评论。 */
  async postPrComment(cwd: string, prNumber: number, body: string): Promise<VcsPostCommentResult> {
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      throw new Error("非法的 PR 编号");
    }
    const cleanBody = body.trim();
    if (!cleanBody) throw new Error("评论内容不能为空");
    try {
      const out = await this.exec("gh", ["pr", "comment", String(prNumber), "--body", cleanBody], {
        cwd,
        timeout: 18_000,
      });
      const urlMatch = /https:\/\/github\.com\/[^\s]+/.exec(`${out.stdout}\n${out.stderr}`);
      return {
        ok: true,
        comment: {
          id: `gh-pr-c-${Date.now()}`,
          author: "me",
          body: cleanBody,
          createdAt: new Date().toISOString(),
          url: urlMatch?.[0] ?? null,
        },
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P7-2: 在当前仓库创建 GitHub Issue。 */
  async createIssue(cwd: string, input: VcsCreateIssueInput): Promise<VcsCreateIssueResult> {
    const cleanTitle = input.title.trim();
    if (!cleanTitle) throw new Error("Issue 标题不能为空");
    const cleanBody = (input.body ?? "").trim();
    const cleanLabels = (input.labels ?? []).map((l) => l.trim()).filter(Boolean).slice(0, 8);
    const args = ["issue", "create", "--title", cleanTitle, "--body", cleanBody];
    for (const label of cleanLabels) {
      args.push("--label", label);
    }
    try {
      const out = await this.exec("gh", args, { cwd, timeout: 22_000 });
      const combined = `${out.stdout}\n${out.stderr}`;
      const urlMatch = /https:\/\/github\.com\/[^\s]+\/issues\/(\d+)/.exec(combined);
      const url = urlMatch?.[0] ?? "";
      const number = urlMatch?.[1] ? Number.parseInt(urlMatch[1], 10) : 0;
      const now = new Date().toISOString();
      return {
        ok: true,
        issue: {
          number,
          title: cleanTitle,
          state: "OPEN",
          author: "me",
          labels: cleanLabels,
          assignees: [],
          commentsCount: 0,
          url,
          updatedAt: now,
          createdAt: now,
          bodyPreview: cleanBody.slice(0, 220),
        },
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P8-1: 对 GitHub PR 提交正式审阅决策（Approve / Request Changes / Comment）。 */
  async submitPrReview(
    cwd: string,
    prNumber: number,
    event: VcsPrReviewEvent,
    body?: string,
  ): Promise<VcsSubmitPrReviewResult> {
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      throw new Error("非法的 PR 编号");
    }
    const cleanBody = (body ?? "").trim();
    if (event !== "approve" && !cleanBody) {
      throw new Error("请求修改或评论时请填写审阅意见");
    }
    const flag =
      event === "approve"
        ? "--approve"
        : event === "request_changes"
          ? "--request-changes"
          : "--comment";
    const args = ["pr", "review", String(prNumber), flag];
    if (cleanBody) {
      args.push("--body", cleanBody);
    }
    try {
      await this.exec("gh", args, { cwd, timeout: 22_000 });
      const label =
        event === "approve" ? "已批准通过" : event === "request_changes" ? "已提交修改请求" : "已发表审阅评论";
      return { ok: true, event, message: `PR #${prNumber} ${label}` };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P8-2: 关闭或重新打开 GitHub Issue。 */
  async updateIssueState(
    cwd: string,
    issueNumber: number,
    state: VcsIssueStateTarget,
  ): Promise<VcsUpdateIssueStateResult> {
    if (!Number.isInteger(issueNumber) || issueNumber <= 0) {
      throw new Error("非法的 Issue 编号");
    }
    const sub = state === "closed" ? "close" : "reopen";
    try {
      await this.exec("gh", ["issue", sub, String(issueNumber)], { cwd, timeout: 18_000 });
      return {
        ok: true,
        state: state === "closed" ? "CLOSED" : "OPEN",
        message: state === "closed" ? `Issue #${issueNumber} 已关闭` : `Issue #${issueNumber} 已重新打开`,
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P12-1: 切换 GitHub PR 草稿（Draft）与就绪（Ready for review）状态。 */
  async setPrDraft(
    cwd: string,
    prNumber: number,
    draft: boolean,
  ): Promise<VcsUpdatePrDraftResult> {
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      throw new Error("非法的 PR 编号");
    }
    const args = draft ? ["pr", "ready", "--undo", String(prNumber)] : ["pr", "ready", String(prNumber)];
    try {
      await this.exec("gh", args, { cwd, timeout: 20_000 });
      return {
        ok: true,
        isDraft: draft,
        message: draft ? `PR #${prNumber} 已转为草稿` : `PR #${prNumber} 已标为就绪`,
      };
    } catch (err) {
      throw new Error(friendlyGhError(err));
    }
  }

  /** Wave P12-1: 一键重跑失败的 GitHub Actions Workflow Run（优先仅重跑失败 Job）。 */
  async rerunRun(cwd: string, runId: number): Promise<VcsRerunRunResult> {
    if (!Number.isInteger(runId) || runId <= 0) {
      throw new Error("非法的 Workflow Run ID");
    }
    try {
      await this.exec("gh", ["run", "rerun", String(runId), "--failed"], { cwd, timeout: 22_000 });
      return { ok: true, runId, message: `已触发重跑 CI 失败任务 (#${runId})` };
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      if (/--failed|no failed|cannot be rerun/i.test(msg)) {
        try {
          await this.exec("gh", ["run", "rerun", String(runId)], { cwd, timeout: 22_000 });
          return { ok: true, runId, message: `已触发完整重跑 CI 任务 (#${runId})` };
        } catch (fallbackErr) {
          throw new Error(friendlyGhError(fallbackErr));
        }
      }
      throw new Error(friendlyGhError(err));
    }
  }
}
