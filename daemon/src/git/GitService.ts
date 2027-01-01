import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { promisify } from "node:util";
import {
  nativeGitCommitDiff,
  nativeGitCommitLog,
  nativeGitListBranches,
  nativeGitStatus,
  nativeGitWorkingTreeDiff,
} from "../native/nativeBridge.ts";
import type {
  WorktreeBranchNamingStrategy,
  WorktreeOperationMeta,
  WorktreeSubmodulePolicy,
} from "../types.ts";
import {
  loadRepoWorktreeConfig,
  normalizeSubmodulePolicy,
  runWorktreeSetupScript,
  suggestWorktreeBranchName,
} from "./worktreeExtras.ts";

const execFileAsync = promisify(execFile);

export interface GitFileChange {
  readonly path: string;
  readonly status: string;
  readonly staged: boolean;
  readonly unstaged: boolean;
  readonly insertions: number;
  readonly deletions: number;
}

export interface GitStatusReport {
  readonly isRepo: boolean;
  readonly repoRoot: string | null;
  readonly branch: string | null;
  readonly isWorktree: boolean;
  readonly ahead: number;
  readonly behind: number;
  readonly files: readonly GitFileChange[];
}

export interface GitDiffFile {
  readonly path: string;
  readonly status: "modified" | "added" | "deleted" | "renamed" | "untracked";
  readonly patch: string;
  readonly insertions: number;
  readonly deletions: number;
}

export interface GitCommitSummary {
  readonly hash: string;
  readonly shortHash: string;
  readonly subject: string;
  readonly body: string;
  readonly authorName: string;
  readonly authorEmail: string;
  readonly authoredAt: string;
  readonly refs: readonly string[];
  readonly filesChanged: number;
  readonly additions: number;
  readonly deletions: number;
}

export interface GitCommitLogResponse {
  readonly isRepo: boolean;
  readonly branch: string | null;
  readonly commits: readonly GitCommitSummary[];
}

export interface GitCommitDiffResponse {
  readonly commit: GitCommitSummary;
  readonly files: readonly GitDiffFile[];
}

const VALID_COMMIT_SHA_RE = /^[0-9a-fA-F]{4,40}$/;

function parseGitPatchSections(raw: string): GitDiffFile[] {
  const files: GitDiffFile[] = [];
  if (raw.trim().length === 0) return files;
  const sections = raw.split(/^diff --git /m).filter((s) => s.trim().length > 0);
  for (const section of sections) {
    const lines = section.split(/\r?\n/);
    const firstLine = lines[0] ?? "";
    const match = /a\/(.+?)\s+b\/(.+)$/.exec(firstLine);
    const filePath = match?.[2] ?? match?.[1] ?? firstLine;
    let fileStatus: GitDiffFile["status"] = "modified";
    if (section.includes("\nnew file mode ")) fileStatus = "added";
    else if (section.includes("\ndeleted file mode ")) fileStatus = "deleted";
    else if (section.includes("\nrename from ")) fileStatus = "renamed";

    let insertions = 0;
    let deletions = 0;
    for (const line of lines) {
      if (line.startsWith("+") && !line.startsWith("+++")) insertions += 1;
      else if (line.startsWith("-") && !line.startsWith("---")) deletions += 1;
    }

    files.push({
      path: filePath,
      status: fileStatus,
      patch: `diff --git ${section}`.slice(0, 120_000),
      insertions,
      deletions,
    });
  }
  return files;
}

function parseGitCommitRecords(raw: string): GitCommitSummary[] {
  const commits: GitCommitSummary[] = [];
  const records = raw.split("\x1e").filter((r) => r.trim().length > 0);
  for (const record of records) {
    const parts = record.split("\x1f");
    if (parts.length < 8) continue;
    const hash = (parts[0] ?? "").trim();
    if (!hash) continue;
    const shortHash = (parts[1] ?? "").trim() || hash.slice(0, 7);
    const subject = (parts[2] ?? "").trim();
    const body = (parts[3] ?? "").trim();
    const authorName = (parts[4] ?? "").trim();
    const authorEmail = (parts[5] ?? "").trim();
    const authoredAt = (parts[6] ?? "").trim();
    const rawRefs = (parts[7] ?? "").trim();
    const refs = rawRefs
      ? rawRefs
          .split(",")
          .map((r) => r.trim())
          .filter(Boolean)
      : [];
    const numstatRaw = parts.slice(8).join("\x1f");
    let filesChanged = 0;
    let additions = 0;
    let deletions = 0;
    for (const line of numstatRaw.split(/\r?\n/)) {
      const trimmed = line.trim();
      if (!trimmed) continue;
      const cols = trimmed.split("\t");
      if (cols.length < 3) continue;
      filesChanged += 1;
      const addVal = Number.parseInt(cols[0] ?? "", 10);
      const delVal = Number.parseInt(cols[1] ?? "", 10);
      if (Number.isFinite(addVal)) additions += addVal;
      if (Number.isFinite(delVal)) deletions += delVal;
    }
    commits.push({
      hash,
      shortHash,
      subject,
      body,
      authorName,
      authorEmail,
      authoredAt,
      refs,
      filesChanged,
      additions,
      deletions,
    });
  }
  return commits;
}

async function runGit(
  cwd: string,
  args: readonly string[],
  options?: {
    readonly timeoutMs?: number;
    readonly env?: NodeJS.ProcessEnv;
  },
): Promise<{ readonly ok: boolean; readonly stdout: string; readonly stderr: string }> {
  try {
    const { stdout, stderr } = await execFileAsync("git", [...args], {
      cwd,
      timeout: options?.timeoutMs,
      maxBuffer: 10 * 1024 * 1024,
      env: { ...process.env, LC_ALL: "C", GIT_TERMINAL_PROMPT: "0", ...options?.env },
    });
    return { ok: true, stdout, stderr };
  } catch (error) {
    const err = error as { stdout?: string; stderr?: string; message?: string };
    return {
      ok: false,
      stdout: err.stdout ?? "",
      stderr: err.stderr ?? err.message ?? "git command failed",
    };
  }
}

export async function getGitStatus(cwd: string): Promise<GitStatusReport> {
  if (!fs.existsSync(cwd)) {
    return {
      isRepo: false,
      repoRoot: null,
      branch: null,
      isWorktree: false,
      ahead: 0,
      behind: 0,
      files: [],
    };
  }

  const nativeReport = await nativeGitStatus(cwd);
  if (nativeReport) {
    return nativeReport;
  }

  const rootRes = await runGit(cwd, ["rev-parse", "--show-toplevel"]);
  if (!rootRes.ok) {
    return {
      isRepo: false,
      repoRoot: null,
      branch: null,
      isWorktree: false,
      ahead: 0,
      behind: 0,
      files: [],
    };
  }
  const repoRoot = rootRes.stdout.trim();
  const gitDirRes = await runGit(cwd, ["rev-parse", "--git-dir"]);
  const commonDirRes = await runGit(cwd, ["rev-parse", "--git-common-dir"]);
  const isWorktree =
    gitDirRes.ok &&
    commonDirRes.ok &&
    path.resolve(cwd, gitDirRes.stdout.trim()) !== path.resolve(cwd, commonDirRes.stdout.trim());

  const statusRes = await runGit(cwd, ["status", "--porcelain=v2", "--branch"]);
  let branch: string | null = null;
  let ahead = 0;
  let behind = 0;
  const changedPaths = new Map<string, { staged: boolean; unstaged: boolean; status: string }>();

  if (statusRes.ok) {
    for (const line of statusRes.stdout.split(/\r?\n/)) {
      if (line.startsWith("# branch.head ")) {
        const name = line.slice("# branch.head ".length).trim();
        branch = name === "(detached)" ? "HEAD (detached)" : name;
      } else if (line.startsWith("# branch.ab ")) {
        const match = /\+(\d+)\s+-(\d+)/.exec(line);
        if (match) {
          ahead = Number.parseInt(match[1] ?? "0", 10);
          behind = Number.parseInt(match[2] ?? "0", 10);
        }
      } else if (line.startsWith("1 ") || line.startsWith("2 ")) {
        const parts = line.split(" ");
        const xy = parts[1] ?? "..";
        const filePath =
          line.startsWith("2 ")
            ? (line.split("\t")[1] ?? parts[parts.length - 1] ?? "")
            : parts.slice(8).join(" ");
        if (filePath) {
          changedPaths.set(filePath, {
            staged: xy[0] !== ".",
            unstaged: xy[1] !== ".",
            status: xy,
          });
        }
      } else if (line.startsWith("? ")) {
        const filePath = line.slice(2).trim();
        if (filePath) {
          changedPaths.set(filePath, { staged: false, unstaged: true, status: "??" });
        }
      }
    }
  }

  const numstat = new Map<string, { insertions: number; deletions: number }>();
  const diffNumstat = await runGit(cwd, ["diff", "HEAD", "--numstat"]);
  if (diffNumstat.ok) {
    for (const line of diffNumstat.stdout.split(/\r?\n/)) {
      const parts = line.split("\t");
      if (parts.length >= 3) {
        const ins = Number.parseInt(parts[0] ?? "0", 10);
        const del = Number.parseInt(parts[1] ?? "0", 10);
        const p = parts.slice(2).join("\t");
        numstat.set(p, {
          insertions: Number.isFinite(ins) ? ins : 0,
          deletions: Number.isFinite(del) ? del : 0,
        });
      }
    }
  }

  const files: GitFileChange[] = [];
  for (const [filePath, info] of changedPaths) {
    const stat = numstat.get(filePath) ?? { insertions: 0, deletions: 0 };
    files.push({
      path: filePath,
      status: info.status,
      staged: info.staged,
      unstaged: info.unstaged,
      insertions: stat.insertions,
      deletions: stat.deletions,
    });
  }

  return {
    isRepo: true,
    repoRoot,
    branch,
    isWorktree,
    ahead,
    behind,
    files,
  };
}

export async function listBranches(cwd: string): Promise<string[]> {
  const nativeBranches = await nativeGitListBranches(cwd);
  if (nativeBranches) {
    return nativeBranches;
  }

  const res = await runGit(cwd, [
    "for-each-ref",
    "--format=%(refname:short)",
    "refs/heads",
    "refs/remotes/origin",
  ]);
  if (!res.ok) return [];
  return res.stdout
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0 && !line.endsWith("/HEAD"));
}

export async function getWorkingTreeDiff(cwd: string): Promise<GitDiffFile[]> {
  const nativeDiff = await nativeGitWorkingTreeDiff(cwd);
  if (nativeDiff) {
    return nativeDiff;
  }

  const status = await getGitStatus(cwd);
  if (!status.isRepo) return [];

  const diffRes = await runGit(cwd, ["diff", "HEAD", "--no-color", "--unified=3"]);
  const trackedRaw = diffRes.ok
    ? diffRes.stdout
    : (await runGit(cwd, ["diff", "--no-color", "--unified=3"])).stdout;

  const files: GitDiffFile[] = parseGitPatchSections(trackedRaw);

  for (const item of status.files) {
    if (item.status !== "??") continue;
    const abs = path.join(status.repoRoot ?? cwd, item.path);
    let patch = "(新文件)";
    let insertions = 0;
    try {
      const stat = fs.statSync(abs);
      if (stat.isFile() && stat.size <= 128_000) {
        const buf = fs.readFileSync(abs);
        if (!buf.includes(0)) {
          const textLines = buf.toString("utf8").split(/\r?\n/);
          insertions = textLines.length;
          patch = [
            `diff --git a/${item.path} b/${item.path}`,
            "new file mode 100644",
            "--- /dev/null",
            `+++ b/${item.path}`,
            `@@ -0,0 +1,${textLines.length} @@`,
            ...textLines.map((l) => `+${l}`),
          ].join("\n");
        } else {
          patch = "(二进制新文件)";
        }
      }
    } catch {
      // ignore unreadable untracked path
    }
    files.push({
      path: item.path,
      status: "untracked",
      patch,
      insertions,
      deletions: 0,
    });
  }

  return files;
}

async function resolveWorktreeBaseRef(
  repoRoot: string,
  requestedBase?: string,
  startFromOrigin?: boolean,
): Promise<{ readonly ref: string; readonly startedFromOrigin: boolean }> {
  const explicit = requestedBase?.trim();
  if (!startFromOrigin) {
    return { ref: explicit || "HEAD", startedFromOrigin: false };
  }

  let localBase = explicit && explicit !== "HEAD" ? explicit : "";
  if (!localBase) {
    const headRes = await runGit(repoRoot, ["rev-parse", "--abbrev-ref", "HEAD"]);
    const current = headRes.ok ? headRes.stdout.trim() : "";
    if (!current || current === "HEAD") {
      return { ref: "HEAD", startedFromOrigin: false };
    }
    localBase = current;
  }

  if (localBase.startsWith("origin/")) {
    const remoteBranch = localBase.slice("origin/".length);
    if (remoteBranch) {
      await runGit(
        repoRoot,
        ["fetch", "--no-tags", "--quiet", "origin", remoteBranch],
        { timeoutMs: 15_000 },
      );
    }
    const verify = await runGit(repoRoot, ["rev-parse", "--verify", "--quiet", localBase]);
    if (verify.ok) {
      return { ref: localBase, startedFromOrigin: true };
    }
    return { ref: "HEAD", startedFromOrigin: false };
  }

  const upstreamRes = await runGit(repoRoot, [
    "rev-parse",
    "--abbrev-ref",
    "--symbolic-full-name",
    `${localBase}@{u}`,
  ]);
  const upstream = upstreamRes.ok ? upstreamRes.stdout.trim() : "";
  const slashIdx = upstream.indexOf("/");
  if (upstream && slashIdx > 0) {
    const remote = upstream.slice(0, slashIdx);
    const remoteBranch = upstream.slice(slashIdx + 1);
    if (remote && remoteBranch) {
      await runGit(
        repoRoot,
        ["fetch", "--no-tags", "--quiet", remote, remoteBranch],
        { timeoutMs: 15_000 },
      );
      const verifyUpstream = await runGit(repoRoot, [
        "rev-parse",
        "--verify",
        "--quiet",
        upstream,
      ]);
      if (verifyUpstream.ok) {
        return { ref: upstream, startedFromOrigin: true };
      }
    }
  }

  const originUrl = await runGit(repoRoot, ["remote", "get-url", "origin"]);
  if (originUrl.ok) {
    await runGit(
      repoRoot,
      ["fetch", "--no-tags", "--quiet", "origin", localBase],
      { timeoutMs: 15_000 },
    );
    const originRef = `origin/${localBase}`;
    const verifyOrigin = await runGit(repoRoot, ["rev-parse", "--verify", "--quiet", originRef]);
    if (verifyOrigin.ok) {
      return { ref: originRef, startedFromOrigin: true };
    }
  }

  const verifyLocal = await runGit(repoRoot, ["rev-parse", "--verify", "--quiet", localBase]);
  return {
    ref: verifyLocal.ok ? localBase : "HEAD",
    startedFromOrigin: false,
  };
}

async function findStashRefBySha(cwd: string, sha: string): Promise<string | null> {
  if (!sha) return null;
  const listRes = await runGit(cwd, ["stash", "list", "--format=%gd\t%H"]);
  if (!listRes.ok) return null;
  for (const line of listRes.stdout.split(/\r?\n/)) {
    const [ref = "", hash = ""] = line.split("\t");
    if (hash.trim() === sha && /^stash@\{\d+\}$/.test(ref.trim())) {
      return ref.trim();
    }
  }
  return null;
}

async function transferUncommittedChangesToWorktree(
  sourceCwd: string,
  targetWorktreePath: string,
  marker: string,
): Promise<{ readonly transferred: boolean; readonly ok: boolean; readonly error?: string }> {
  const statusRes = await runGit(sourceCwd, ["status", "--porcelain=v1"]);
  if (!statusRes.ok) {
    return { transferred: false, ok: false, error: statusRes.stderr.trim() || "读取原工作区状态失败" };
  }
  if (!statusRes.stdout.trim()) {
    return { transferred: false, ok: true };
  }

  const pushRes = await runGit(sourceCwd, ["stash", "push", "--include-untracked", "-m", marker]);
  if (!pushRes.ok) {
    return {
      transferred: false,
      ok: false,
      error: pushRes.stderr.trim() || pushRes.stdout.trim() || "暂存原工作区未提交改动失败",
    };
  }

  const shaRes = await runGit(sourceCwd, ["rev-parse", "--verify", "stash@{0}"]);
  const stashSha = shaRes.ok ? shaRes.stdout.trim() : "";
  if (!stashSha) {
    return { transferred: false, ok: false, error: "无法定位临时暂存记录" };
  }

  let applied = (await runGit(targetWorktreePath, ["stash", "apply", "--index", stashSha])).ok;
  if (!applied) {
    await runGit(targetWorktreePath, ["reset", "--hard", "HEAD"]);
    await runGit(targetWorktreePath, ["clean", "-fd"]);
    applied = (await runGit(targetWorktreePath, ["stash", "apply", stashSha])).ok;
  }

  const matchedRef = await findStashRefBySha(sourceCwd, stashSha);
  if (applied) {
    if (matchedRef) {
      await runGit(sourceCwd, ["stash", "drop", matchedRef]);
    }
    return { transferred: true, ok: true };
  }

  await runGit(targetWorktreePath, ["reset", "--hard", "HEAD"]);
  await runGit(targetWorktreePath, ["clean", "-fd"]);
  if (matchedRef) {
    const popIdx = await runGit(sourceCwd, ["stash", "pop", "--index", matchedRef]);
    if (!popIdx.ok) {
      const popPlain = await runGit(sourceCwd, ["stash", "pop", matchedRef]);
      if (!popPlain.ok) {
        await runGit(sourceCwd, ["stash", "apply", matchedRef]);
      }
    }
  }
  return {
    transferred: false,
    ok: false,
    error: "转移未提交改动到新 Worktree 时发生冲突，改动已安全保留在原工作区",
  };
}

export async function createWorktree(input: {
  readonly repoCwd: string;
  readonly worktreesBaseDir: string;
  readonly threadId: string;
  readonly branchName?: string | null;
  readonly baseRef?: string;
  readonly startFromOrigin?: boolean;
  readonly submodulePolicy?: WorktreeSubmodulePolicy;
  readonly branchNamingStrategy?: WorktreeBranchNamingStrategy;
  readonly branchPrefix?: string | null;
  readonly branchHint?: string | null;
  readonly runSetupScript?: boolean;
  readonly carryUncommittedChanges?: boolean;
}): Promise<
  | {
      readonly ok: true;
      readonly worktreePath: string;
      readonly branch: string;
      readonly meta: WorktreeOperationMeta;
    }
  | { readonly ok: false; readonly error: string }
> {
  const rootRes = await runGit(input.repoCwd, ["rev-parse", "--show-toplevel"]);
  if (!rootRes.ok) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const repoRoot = rootRes.stdout.trim();
  const repoConfig = loadRepoWorktreeConfig(repoRoot);

  const requestedBranch = input.branchName?.trim() ?? "";
  let cleanBranch =
    requestedBranch ||
    suggestWorktreeBranchName({
      hint: input.branchHint,
      strategy: input.branchNamingStrategy,
      prefix: input.branchPrefix,
    });
  if (!isSafeGitRef(cleanBranch)) {
    return { ok: false, error: "分支名格式无效" };
  }

  let branchExists = (
    await runGit(repoRoot, ["show-ref", "--verify", "--", `refs/heads/${cleanBranch}`])
  ).ok;
  if (!requestedBranch && branchExists) {
    cleanBranch = `${cleanBranch}-${crypto.randomBytes(2).toString("hex")}`.slice(0, 80);
    branchExists = (
      await runGit(repoRoot, ["show-ref", "--verify", "--", `refs/heads/${cleanBranch}`])
    ).ok;
  }

  let safeFolder = `${path.basename(repoRoot)}-${input.threadId.slice(0, 8)}`;
  let dest = path.join(input.worktreesBaseDir, safeFolder);
  if (fs.existsSync(dest)) {
    safeFolder = `${safeFolder}-${crypto.randomBytes(2).toString("hex")}`;
    dest = path.join(input.worktreesBaseDir, safeFolder);
  }
  fs.mkdirSync(path.dirname(dest), { recursive: true });

  const requestedBase = input.baseRef?.trim() || repoConfig.baseRef || undefined;
  if (requestedBase && requestedBase !== "HEAD" && !isSafeGitRef(requestedBase)) {
    return { ok: false, error: "基准引用名格式无效" };
  }
  const startFromOrigin =
    input.startFromOrigin ?? repoConfig.startFromOrigin ?? false;
  const resolvedBase = branchExists
    ? { ref: cleanBranch, startedFromOrigin: false }
    : await resolveWorktreeBaseRef(repoRoot, requestedBase, startFromOrigin);
  if (resolvedBase.ref !== "HEAD" && !isSafeGitRef(resolvedBase.ref)) {
    return { ok: false, error: "基准引用名格式无效" };
  }

  const args = branchExists
    ? ["worktree", "add", "--", dest, cleanBranch]
    : ["worktree", "add", "-b", cleanBranch, "--", dest, resolvedBase.ref];

  const res = await runGit(repoRoot, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || "创建 Worktree 失败" };
  }

  let transferredChanges = false;
  if (input.carryUncommittedChanges === true) {
    const transfer = await transferUncommittedChangesToWorktree(
      input.repoCwd,
      dest,
      `apsis-handoff-${input.threadId.slice(0, 8)}`,
    );
    if (!transfer.ok) {
      await runGit(repoRoot, ["worktree", "remove", "--force", "--", dest]);
      await runGit(repoRoot, ["worktree", "prune"]);
      if (!branchExists) {
        await runGit(repoRoot, ["branch", "-D", "--", cleanBranch]);
      }
      return { ok: false, error: transfer.error ?? "转移未提交改动失败" };
    }
    transferredChanges = transfer.transferred;
  }

  let submodulesStatus: WorktreeOperationMeta["submodulesStatus"] = "not_needed";
  let submodulesWarning: string | undefined;
  const effectivePolicy =
    (input.submodulePolicy ?? "inherit") === "inherit"
      ? (repoConfig.submodules ?? "recursive")
      : (normalizeSubmodulePolicy(input.submodulePolicy) ?? "recursive");
  if (fs.existsSync(path.join(dest, ".gitmodules"))) {
    if (effectivePolicy === "skip") {
      submodulesStatus = "skipped";
    } else {
      const subArgs =
        effectivePolicy === "top-level"
          ? ["submodule", "update", "--init"]
          : ["submodule", "update", "--init", "--recursive"];
      const subRes = await runGit(dest, subArgs, { timeoutMs: 60_000 });
      if (subRes.ok) {
        submodulesStatus = "initialized";
      } else {
        submodulesStatus = "failed";
        submodulesWarning =
          subRes.stderr.trim().slice(0, 300) || "子模块初始化失败，可稍后手动执行 submodule update";
      }
    }
  }

  let setupScript: WorktreeOperationMeta["setupScript"];
  if (input.runSetupScript !== false && repoConfig.setupCommands.length > 0) {
    const wtInfo = await listWorktrees(repoRoot);
    const mainRoot = wtInfo.mainRoot ?? repoRoot;
    setupScript = await runWorktreeSetupScript({
      worktreePath: dest,
      mainRoot,
      branch: cleanBranch,
      baseRef: resolvedBase.ref,
      commands: repoConfig.setupCommands,
    });
  }

  return {
    ok: true,
    worktreePath: dest,
    branch: cleanBranch,
    meta: {
      startedFromOrigin: resolvedBase.startedFromOrigin,
      resolvedBaseRef: resolvedBase.ref,
      submodulesStatus,
      ...(submodulesWarning ? { submodulesWarning } : {}),
      ...(setupScript ? { setupScript } : {}),
      transferredChanges,
    },
  };
}

export async function commitChanges(input: {
  readonly cwd: string;
  readonly message: string;
  readonly files?: readonly string[];
  readonly stagedOnly?: boolean;
  readonly amend?: boolean;
}): Promise<{ readonly ok: true; readonly hash: string; readonly summary: string } | { readonly ok: false; readonly error: string }> {
  const status = await getGitStatus(input.cwd);
  if (!status.isRepo) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const amend = input.amend === true;
  if (amend) {
    const headCheck = await runGit(input.cwd, ["rev-parse", "--verify", "HEAD"]);
    if (!headCheck.ok) {
      return { ok: false, error: "当前分支尚无提交记录，无法使用 --amend" };
    }
  } else if (status.files.length === 0) {
    return { ok: false, error: "工作区没有可提交的改动" };
  }

  const selectedFiles = (input.files ?? []).map((f) => f.trim()).filter((f) => f.length > 0 && !f.startsWith("-"));
  if (input.stagedOnly) {
    // 仅提交暂存区已有改动（适用于逐 Hunk / 选择性暂存）；amend 模式下允许仅修改提交说明
    if (!amend) {
      const stagedDiff = await runGit(input.cwd, ["diff", "--cached", "--name-only"]);
      if (!stagedDiff.ok || !stagedDiff.stdout.trim()) {
        return { ok: false, error: "暂存区为空，请先暂存至少一个文件或代码片段" };
      }
    }
  } else if (status.files.length > 0) {
    const stageArgs =
      selectedFiles.length > 0
        ? ["add", "--", ...selectedFiles]
        : ["add", "-A"];
    const addRes = await runGit(input.cwd, stageArgs);
    if (!addRes.ok) {
      return { ok: false, error: addRes.stderr.trim() || "git add 失败" };
    }
  }

  const trimmedMsg = input.message.trim();
  const msg =
    trimmedMsg ||
    (amend
      ? ""
      : `chore: update ${selectedFiles.length > 0 ? selectedFiles.length : status.files.length} file(s)`);

  const commitArgs: string[] = ["commit"];
  if (amend) commitArgs.push("--amend");
  if (msg) {
    commitArgs.push("-m", msg);
  } else {
    commitArgs.push("--no-edit");
  }
  if (!input.stagedOnly && selectedFiles.length > 0) {
    commitArgs.push("--", ...selectedFiles);
  }
  const commitRes = await runGit(input.cwd, commitArgs);
  if (!commitRes.ok) {
    return { ok: false, error: commitRes.stderr.trim() || "git commit 失败" };
  }

  const [hashRes, subjectRes] = await Promise.all([
    runGit(input.cwd, ["rev-parse", "--short", "HEAD"]),
    runGit(input.cwd, ["log", "-1", "--pretty=%s"]),
  ]);
  return {
    ok: true,
    hash: hashRes.ok ? hashRes.stdout.trim() : "",
    summary: msg || (subjectRes.ok ? subjectRes.stdout.trim() : ""),
  };
}

// --- P2-4: Git Branch / Pull / Push / Stash / Single-File Discard ---

const STASH_REF_RE = /^stash@\{\d+\}$/;

function isSafeGitRef(raw: string): boolean {
  const s = raw.trim();
  if (!s || s.length > 128) return false;
  if (s.startsWith("-") || s.startsWith("/") || s.endsWith("/") || s.endsWith(".")) return false;
  if (s.includes("..") || s.includes("@{") || s.includes("//") || s.endsWith(".lock")) return false;
  return !/[\s~^:?*\[\\\x00-\x1f\x7f]/.test(s);
}

export async function checkoutBranch(input: {
  readonly cwd: string;
  readonly branch: string;
  readonly create?: boolean;
}): Promise<{ readonly ok: true; readonly branch: string; readonly output: string } | { readonly ok: false; readonly error: string }> {
  const clean = input.branch.trim();
  if (!isSafeGitRef(clean)) {
    return { ok: false, error: "分支名格式无效" };
  }
  const args = input.create ? ["checkout", "-b", clean] : ["checkout", clean];
  const res = await runGit(input.cwd, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "切换分支失败" };
  }
  const currentRes = await runGit(input.cwd, ["rev-parse", "--abbrev-ref", "HEAD"]);
  return {
    ok: true,
    branch: currentRes.ok ? currentRes.stdout.trim() : clean,
    output: (res.stdout || res.stderr).trim(),
  };
}

/**
 * Wave P9-2：安全删除本地分支（拒绝删除当前检出分支、远端引用或非法 ref；未合并分支需显式 force=true）。
 */
export async function deleteBranch(input: {
  readonly cwd: string;
  readonly branch: string;
  readonly force?: boolean;
}): Promise<
  | { readonly ok: true; readonly branch: string; readonly output: string }
  | { readonly ok: false; readonly error: string; readonly unmerged?: boolean }
> {
  const clean = input.branch.trim();
  if (!isSafeGitRef(clean) || clean === "HEAD" || clean.startsWith("origin/") || clean.startsWith("remotes/")) {
    return { ok: false, error: "仅支持删除有效的本地分支" };
  }
  const currentRes = await runGit(input.cwd, ["rev-parse", "--abbrev-ref", "HEAD"]);
  const current = currentRes.ok ? currentRes.stdout.trim() : "";
  if (current && current === clean) {
    return { ok: false, error: "无法删除当前正在使用的分支，请先切换分支" };
  }
  const flag = input.force ? "-D" : "-d";
  const res = await runGit(input.cwd, ["branch", flag, "--", clean]);
  if (!res.ok) {
    const msg = res.stderr.trim() || res.stdout.trim() || "删除分支失败";
    const unmerged = /not fully merged/i.test(msg);
    return {
      ok: false,
      error: unmerged ? `分支 ${clean} 仍有未合并提交，确认无误后可使用强制删除` : msg,
      unmerged,
    };
  }
  return {
    ok: true,
    branch: clean,
    output: (res.stdout || res.stderr).trim() || `已删除分支 ${clean}`,
  };
}

export async function pullChanges(input: {
  readonly cwd: string;
  readonly rebase?: boolean;
}): Promise<{ readonly ok: true; readonly output: string } | { readonly ok: false; readonly error: string }> {
  const args = input.rebase !== false ? ["pull", "--rebase", "--autostash"] : ["pull", "--ff-only"];
  const res = await runGit(input.cwd, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git pull 失败" };
  }
  return { ok: true, output: (res.stdout || res.stderr).trim() || "已同步最新代码" };
}

export async function pushChanges(input: {
  readonly cwd: string;
  readonly setUpstream?: boolean;
}): Promise<{ readonly ok: true; readonly output: string } | { readonly ok: false; readonly error: string }> {
  let args: string[] = ["push"];
  if (input.setUpstream) {
    const branchRes = await runGit(input.cwd, ["rev-parse", "--abbrev-ref", "HEAD"]);
    const branch = branchRes.ok ? branchRes.stdout.trim() : "";
    if (!branch || branch === "HEAD" || !isSafeGitRef(branch)) {
      return { ok: false, error: "当前处于游离 HEAD，无法自动设置上游分支" };
    }
    args = ["push", "-u", "origin", branch];
  } else {
    // 若尚未跟踪上游分支，自动带 -u origin <branch>
    const upstreamRes = await runGit(input.cwd, ["rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}"]);
    if (!upstreamRes.ok) {
      const branchRes = await runGit(input.cwd, ["rev-parse", "--abbrev-ref", "HEAD"]);
      const branch = branchRes.ok ? branchRes.stdout.trim() : "";
      if (branch && branch !== "HEAD" && isSafeGitRef(branch)) {
        args = ["push", "-u", "origin", branch];
      }
    }
  }
  const res = await runGit(input.cwd, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git push 失败" };
  }
  return { ok: true, output: (res.stderr || res.stdout).trim() || "推送成功" };
}

export async function listStashes(
  cwd: string,
): Promise<Array<{ readonly ref: string; readonly summary: string; readonly relativeTime: string }>> {
  const res = await runGit(cwd, ["stash", "list", "--format=%gd\t%cr\t%gs"]);
  if (!res.ok || !res.stdout.trim()) return [];
  const entries: Array<{ readonly ref: string; readonly summary: string; readonly relativeTime: string }> = [];
  for (const line of res.stdout.split(/\r?\n/)) {
    if (!line.trim()) continue;
    const [ref = "", relativeTime = "", ...rest] = line.split("\t");
    if (!STASH_REF_RE.test(ref)) continue;
    entries.push({
      ref,
      relativeTime: relativeTime.trim(),
      summary: rest.join("\t").trim() || ref,
    });
  }
  return entries;
}

export async function stashPush(input: {
  readonly cwd: string;
  readonly message?: string;
  readonly includeUntracked?: boolean;
}): Promise<{ readonly ok: true; readonly output: string } | { readonly ok: false; readonly error: string }> {
  const args = ["stash", "push"];
  if (input.includeUntracked !== false) args.push("-u");
  const msg = input.message?.trim();
  if (msg) {
    args.push("-m", msg.slice(0, 140));
  }
  const res = await runGit(input.cwd, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git stash push 失败" };
  }
  return { ok: true, output: (res.stdout || res.stderr).trim() || "已暂存工作区改动" };
}

export async function stashPop(input: {
  readonly cwd: string;
  readonly stashRef?: string;
}): Promise<{ readonly ok: true; readonly output: string } | { readonly ok: false; readonly error: string }> {
  const ref = input.stashRef?.trim();
  if (ref && !STASH_REF_RE.test(ref)) {
    return { ok: false, error: "Stash 引用格式无效" };
  }
  const args = ref ? ["stash", "pop", ref] : ["stash", "pop"];
  const res = await runGit(input.cwd, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git stash pop 失败" };
  }
  return { ok: true, output: (res.stdout || res.stderr).trim() || "已恢复暂存改动" };
}

/**
 * Wave P10-1：应用指定 Stash 到当前工作区但保留该暂存记录。
 */
export async function stashApply(input: {
  readonly cwd: string;
  readonly stashRef?: string;
}): Promise<{ readonly ok: true; readonly output: string } | { readonly ok: false; readonly error: string }> {
  const ref = input.stashRef?.trim();
  if (ref && !STASH_REF_RE.test(ref)) {
    return { ok: false, error: "Stash 引用格式无效" };
  }
  const args = ref ? ["stash", "apply", ref] : ["stash", "apply"];
  const res = await runGit(input.cwd, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git stash apply 失败" };
  }
  return { ok: true, output: (res.stdout || res.stderr).trim() || "已应用暂存改动（保留记录）" };
}

/**
 * Wave P10-1：删除指定 Stash 记录（要求显式传入合法 stash@{n} 引用）。
 */
export async function stashDrop(input: {
  readonly cwd: string;
  readonly stashRef: string;
}): Promise<{ readonly ok: true; readonly output: string } | { readonly ok: false; readonly error: string }> {
  const ref = input.stashRef.trim();
  if (!STASH_REF_RE.test(ref)) {
    return { ok: false, error: "Stash 引用格式无效" };
  }
  const res = await runGit(input.cwd, ["stash", "drop", ref]);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git stash drop 失败" };
  }
  return { ok: true, output: (res.stdout || res.stderr).trim() || `已删除 ${ref}` };
}

/**
 * Wave P10-1：预览指定 Stash 的逐文件 Unified Diff（兼容含未跟踪文件的 stash）。
 */
export async function getStashDiff(
  cwd: string,
  stashRef: string,
): Promise<{ readonly ref: string; readonly files: GitDiffFile[] }> {
  const ref = stashRef.trim();
  if (!STASH_REF_RE.test(ref)) {
    throw new Error("Stash 引用格式无效");
  }
  let res = await runGit(cwd, ["stash", "show", "--include-untracked", "--patch", "--no-color", "--unified=3", ref]);
  if (!res.ok) {
    res = await runGit(cwd, ["stash", "show", "--patch", "--no-color", "--unified=3", ref]);
  }
  if (!res.ok) {
    throw new Error(res.stderr.trim() || res.stdout.trim() || "读取 Stash 差异失败");
  }
  return {
    ref,
    files: parseGitPatchSections(res.stdout),
  };
}

export async function discardFileChanges(input: {
  readonly cwd: string;
  readonly filePath: string;
}): Promise<{ readonly ok: true; readonly path: string; readonly kind: "restored" | "removed" } | { readonly ok: false; readonly error: string }> {
  const cleanRel = input.filePath.replace(/\\/g, "/").trim().replace(/^\.\//, "");
  if (!cleanRel || cleanRel.startsWith("/") || cleanRel.startsWith("-") || cleanRel.split("/").includes("..")) {
    return { ok: false, error: "文件路径无效" };
  }
  const rootRes = await runGit(input.cwd, ["rev-parse", "--show-toplevel"]);
  if (!rootRes.ok) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const repoRoot = fs.realpathSync(rootRes.stdout.trim());
  const abs = path.resolve(repoRoot, cleanRel);
  if (!abs.startsWith(repoRoot + path.sep)) {
    return { ok: false, error: "文件路径越界" };
  }

  // 检查是否已跟踪
  const trackedRes = await runGit(repoRoot, ["ls-files", "--error-unmatch", "--", cleanRel]);
  if (trackedRes.ok) {
    // 若已暂存先取消暂存，再恢复到 HEAD
    await runGit(repoRoot, ["reset", "HEAD", "--", cleanRel]);
    const coRes = await runGit(repoRoot, ["checkout", "--", cleanRel]);
    if (!coRes.ok) {
      return { ok: false, error: coRes.stderr.trim() || "撤销文件改动失败" };
    }
    return { ok: true, path: cleanRel, kind: "restored" };
  }

  // 未跟踪文件：确保真实路径未逃逸出仓库再删除
  if (!fs.existsSync(abs)) {
    return { ok: false, error: "文件不存在" };
  }
  const stat = fs.lstatSync(abs);
  if (stat.isSymbolicLink()) {
    fs.unlinkSync(abs);
    return { ok: true, path: cleanRel, kind: "removed" };
  }
  const realAbs = fs.realpathSync(abs);
  if (!realAbs.startsWith(repoRoot + path.sep)) {
    return { ok: false, error: "拒绝删除指向仓库外部的路径" };
  }
  fs.rmSync(realAbs, { recursive: false, force: true });
  return { ok: true, path: cleanRel, kind: "removed" };
}

// --- P3-4: Git Worktree Manager (list / merge / safe remove) ---

export interface GitWorktreeEntry {
  readonly path: string;
  readonly head: string;
  readonly branch: string | null;
  readonly isMain: boolean;
  readonly isBare: boolean;
  readonly isDetached: boolean;
  readonly isCurrent: boolean;
  readonly dirtyCount: number;
  readonly locked: boolean;
  readonly prunable: boolean;
}

function safeRealpath(target: string): string {
  try {
    return fs.realpathSync(target);
  } catch {
    return path.resolve(target);
  }
}

export function normalizePathForCompare(target: string): string {
  const real = safeRealpath(target);
  return process.platform === "win32" ? real.toLowerCase() : real;
}

export function sameResolvedPath(a: string, b: string): boolean {
  return normalizePathForCompare(a) === normalizePathForCompare(b);
}

export function isManagedWorktreePath(worktreePath: string, worktreesBaseDir: string): boolean {
  const normTarget = normalizePathForCompare(worktreePath);
  const normBase = normalizePathForCompare(worktreesBaseDir);
  const prefix = normBase.endsWith(path.sep) ? normBase : normBase + path.sep;
  return normTarget.startsWith(prefix);
}

export async function listWorktrees(cwd: string): Promise<{
  readonly isRepo: boolean;
  readonly mainRoot: string | null;
  readonly worktrees: readonly GitWorktreeEntry[];
}> {
  const topRes = await runGit(cwd, ["rev-parse", "--show-toplevel"]);
  if (!topRes.ok) {
    return { isRepo: false, mainRoot: null, worktrees: [] };
  }
  const currentRoot = safeRealpath(topRes.stdout.trim());
  const listRes = await runGit(cwd, ["worktree", "list", "--porcelain"]);
  if (!listRes.ok) {
    return { isRepo: true, mainRoot: currentRoot, worktrees: [] };
  }

  const rawBlocks = listRes.stdout
    .split(/\r?\n\r?\n+/)
    .map((b) => b.trim())
    .filter(Boolean);

  interface ParsedBlock {
    worktreePath: string;
    head: string;
    branch: string | null;
    isBare: boolean;
    isDetached: boolean;
    locked: boolean;
    prunable: boolean;
  }

  const parsed: ParsedBlock[] = [];
  for (const block of rawBlocks) {
    let worktreePath = "";
    let head = "";
    let branch: string | null = null;
    let isBare = false;
    let isDetached = false;
    let locked = false;
    let prunable = false;
    for (const line of block.split(/\r?\n/)) {
      if (line.startsWith("worktree ")) {
        worktreePath = line.slice("worktree ".length).trim();
      } else if (line.startsWith("HEAD ")) {
        head = line.slice("HEAD ".length).trim().slice(0, 10);
      } else if (line.startsWith("branch ")) {
        const ref = line.slice("branch ".length).trim();
        branch = ref.startsWith("refs/heads/") ? ref.slice("refs/heads/".length) : ref;
      } else if (line === "bare") {
        isBare = true;
      } else if (line === "detached") {
        isDetached = true;
      } else if (line === "locked" || line.startsWith("locked ")) {
        locked = true;
      } else if (line === "prunable" || line.startsWith("prunable ")) {
        prunable = true;
      }
    }
    if (worktreePath) {
      parsed.push({ worktreePath, head, branch, isBare, isDetached, locked, prunable });
    }
  }

  const entries: GitWorktreeEntry[] = await Promise.all(
    parsed.map(async (item, idx) => {
      let dirtyCount = 0;
      if (!item.isBare && !item.prunable && fs.existsSync(item.worktreePath)) {
        const nativeSt = await nativeGitStatus(item.worktreePath);
        if (nativeSt && nativeSt.isRepo) {
          dirtyCount = nativeSt.files.length;
        } else {
          const st = await runGit(item.worktreePath, ["status", "--porcelain=v1"]);
          if (st.ok && st.stdout.trim()) {
            dirtyCount = st.stdout.trim().split(/\r?\n/).filter(Boolean).length;
          }
        }
      }
      const realItem = safeRealpath(item.worktreePath);
      return {
        path: item.worktreePath,
        head: item.head,
        branch: item.branch,
        isMain: idx === 0,
        isBare: item.isBare,
        isDetached: item.isDetached,
        isCurrent: realItem === currentRoot,
        dirtyCount,
        locked: item.locked,
        prunable: item.prunable,
      };
    }),
  );

  const mainRoot = entries.find((e) => e.isMain)?.path ?? currentRoot;
  return { isRepo: true, mainRoot, worktrees: entries };
}

export async function mergeWorktreeBranch(input: {
  readonly repoCwd: string;
  readonly sourceBranch: string;
  readonly targetBranch?: string;
}): Promise<
  | { readonly ok: true; readonly sourceBranch: string; readonly targetBranch: string; readonly output: string }
  | { readonly ok: false; readonly error: string }
> {
  const source = input.sourceBranch.trim();
  if (!isSafeGitRef(source)) {
    return { ok: false, error: "待合并分支名无效" };
  }
  const targetReq = input.targetBranch?.trim();
  if (targetReq && !isSafeGitRef(targetReq)) {
    return { ok: false, error: "目标分支名无效" };
  }

  const info = await listWorktrees(input.repoCwd);
  if (!info.isRepo || !info.mainRoot) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const mainRoot = info.mainRoot;

  // 主工作区需保持干净后再执行合并，避免误混入未提交代码
  const mainStatus = await runGit(mainRoot, ["status", "--porcelain=v1"]);
  if (mainStatus.ok && mainStatus.stdout.trim().length > 0) {
    return { ok: false, error: "主工作区存在未提交改动，请先提交或 Stash 后再合并 Worktree" };
  }

  const curBranchRes = await runGit(mainRoot, ["rev-parse", "--abbrev-ref", "HEAD"]);
  const currentMainBranch = curBranchRes.ok ? curBranchRes.stdout.trim() : "";
  const target = targetReq || currentMainBranch;
  if (!target || target === "HEAD") {
    return { ok: false, error: "主工作区处于游离 HEAD，请指定目标分支" };
  }
  if (target === source) {
    return { ok: false, error: "源分支与目标分支相同，无需合并" };
  }

  if (target !== currentMainBranch) {
    const coRes = await runGit(mainRoot, ["checkout", target]);
    if (!coRes.ok) {
      return { ok: false, error: coRes.stderr.trim() || `切换到目标分支 ${target} 失败` };
    }
  }

  const mergeRes = await runGit(mainRoot, [
    "merge",
    "--no-ff",
    "-m",
    `merge: ${source} into ${target}`,
    source,
  ]);
  if (!mergeRes.ok) {
    // 冲突时自动回滚，防止主工作区停留在半合并状态
    await runGit(mainRoot, ["merge", "--abort"]);
    return {
      ok: false,
      error: (mergeRes.stderr || mergeRes.stdout).trim() || `合并 ${source} 到 ${target} 时发生冲突，已自动中止`,
    };
  }

  return {
    ok: true,
    sourceBranch: source,
    targetBranch: target,
    output: (mergeRes.stdout || mergeRes.stderr).trim() || `已将 ${source} 合并到 ${target}`,
  };
}

export async function removeWorktree(input: {
  readonly repoCwd: string;
  readonly worktreePath: string;
  readonly worktreesBaseDir: string;
  readonly force?: boolean;
  readonly deleteBranch?: boolean;
  readonly branchName?: string | null;
}): Promise<
  | { readonly ok: true; readonly removedPath: string; readonly mainRoot: string; readonly branchDeleted: boolean }
  | { readonly ok: false; readonly error: string }
> {
  const rawTarget = input.worktreePath.trim();
  if (!rawTarget) {
    return { ok: false, error: "缺少 Worktree 路径" };
  }

  const info = await listWorktrees(input.repoCwd);
  if (!info.isRepo || !info.mainRoot) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const mainRoot = info.mainRoot;
  if (sameResolvedPath(rawTarget, mainRoot)) {
    return { ok: false, error: "不能移除主仓库工作区" };
  }

  if (!isManagedWorktreePath(rawTarget, input.worktreesBaseDir)) {
    return { ok: false, error: "拒绝移除非托管 Worktree 目录" };
  }

  const matched = info.worktrees.find((w) => sameResolvedPath(w.path, rawTarget));
  if (!matched) {
    return { ok: false, error: "未在当前仓库找到对应的 Worktree" };
  }
  if (matched.isMain) {
    return { ok: false, error: "不能移除主仓库工作区" };
  }

  const args = input.force
    ? ["worktree", "remove", "--force", "--", matched.path]
    : ["worktree", "remove", "--", matched.path];
  const res = await runGit(mainRoot, args);
  if (!res.ok) {
    return {
      ok: false,
      error: res.stderr.trim() || "移除 Worktree 失败（若存在未提交改动可勾选强制清理）",
    };
  }
  await runGit(mainRoot, ["worktree", "prune"]);

  let branchDeleted = false;
  const branchToDelete = (input.branchName ?? matched.branch ?? "").trim();
  if (input.deleteBranch && branchToDelete && isSafeGitRef(branchToDelete)) {
    const delFlag = input.force ? "-D" : "-d";
    const brRes = await runGit(mainRoot, ["branch", delFlag, "--", branchToDelete]);
    branchDeleted = brRes.ok;
  }

  return {
    ok: true,
    removedPath: matched.path,
    mainRoot,
    branchDeleted,
  };
}

// --- P4-1: Selective File & Inline Hunk Staging / Unstaging ---

function runGitWithStdin(
  cwd: string,
  args: readonly string[],
  stdinText: string,
): Promise<{ readonly ok: boolean; readonly stdout: string; readonly stderr: string }> {
  return new Promise((resolve) => {
    const child = execFile(
      "git",
      [...args],
      {
        cwd,
        maxBuffer: 10 * 1024 * 1024,
        env: { ...process.env, LC_ALL: "C" },
      },
      (error, stdout, stderr) => {
        if (error) {
          resolve({
            ok: false,
            stdout: stdout ?? "",
            stderr: stderr || error.message || "git command failed",
          });
        } else {
          resolve({ ok: true, stdout: stdout ?? "", stderr: stderr ?? "" });
        }
      },
    );
    child.stdin?.end(stdinText, "utf8");
  });
}

export async function stageFileChanges(input: {
  readonly cwd: string;
  readonly filePath: string;
  readonly unstage?: boolean;
}): Promise<{ readonly ok: true; readonly path: string; readonly staged: boolean } | { readonly ok: false; readonly error: string }> {
  const cleanRel = input.filePath.replace(/\\/g, "/").trim().replace(/^\.\//, "");
  if (!cleanRel || cleanRel.startsWith("/") || cleanRel.startsWith("-") || cleanRel.split("/").includes("..")) {
    return { ok: false, error: "文件路径无效" };
  }
  const rootRes = await runGit(input.cwd, ["rev-parse", "--show-toplevel"]);
  if (!rootRes.ok) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const repoRoot = rootRes.stdout.trim();
  if (input.unstage) {
    const resetRes = await runGit(repoRoot, ["reset", "HEAD", "--", cleanRel]);
    if (!resetRes.ok) {
      // 兼容尚未产生首次提交（unborn HEAD）的仓库
      const rmRes = await runGit(repoRoot, ["rm", "--cached", "--", cleanRel]);
      if (!rmRes.ok) {
        return { ok: false, error: resetRes.stderr.trim() || rmRes.stderr.trim() || "取消暂存失败" };
      }
    }
    return { ok: true, path: cleanRel, staged: false };
  }

  const addRes = await runGit(repoRoot, ["add", "--", cleanRel]);
  if (!addRes.ok) {
    return { ok: false, error: addRes.stderr.trim() || "暂存文件失败" };
  }
  return { ok: true, path: cleanRel, staged: true };
}

export async function stageHunkPatch(input: {
  readonly cwd: string;
  readonly patch: string;
  readonly unstage?: boolean;
}): Promise<{ readonly ok: true; readonly staged: boolean } | { readonly ok: false; readonly error: string }> {
  const raw = input.patch;
  if (!raw || raw.length > 256 * 1024) {
    return { ok: false, error: "补丁内容为空或超过 256 KB 限制" };
  }
  if (!raw.includes("--- ") || !raw.includes("+++ ") || !raw.includes("@@ ")) {
    return { ok: false, error: "补丁缺少标准的 Unified Diff 头部或 Hunk 标记" };
  }
  const rootRes = await runGit(input.cwd, ["rev-parse", "--show-toplevel"]);
  if (!rootRes.ok) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const repoRoot = rootRes.stdout.trim();
  const normalized = raw.endsWith("\n") ? raw : `${raw}\n`;
  const args = input.unstage
    ? ["apply", "--cached", "--reverse", "--whitespace=nowarn", "-"]
    : ["apply", "--cached", "--whitespace=nowarn", "-"];
  const res = await runGitWithStdin(repoRoot, args, normalized);
  if (!res.ok) {
    return {
      ok: false,
      error: res.stderr.trim() || (input.unstage ? "取消暂存片段失败" : "暂存片段失败"),
    };
  }
  return { ok: true, staged: !input.unstage };
}

/**
 * Wave P7-1：读取当前仓库最近 N 条提交记录（含分支/标签 ref 与 numstat 增删统计）。
 */
export async function getGitCommitLog(cwd: string, limit = 30): Promise<GitCommitLogResponse> {
  const safeLimit = Math.max(1, Math.min(100, Math.floor(limit || 30)));
  const nativeLog = await nativeGitCommitLog(cwd, safeLimit);
  if (nativeLog) {
    return nativeLog;
  }

  const status = await getGitStatus(cwd);
  if (!status.isRepo) {
    return { isRepo: false, branch: null, commits: [] };
  }
  const res = await runGit(cwd, [
    "log",
    "-n",
    String(safeLimit),
    "--date=iso-strict",
    "--numstat",
    "--format=%x1e%H%x1f%h%x1f%s%x1f%b%x1f%an%x1f%ae%x1f%aI%x1f%D%x1f",
  ]);
  if (!res.ok) {
    // 兼容刚 git init 尚无任何提交的空仓库
    return { isRepo: true, branch: status.branch, commits: [] };
  }
  return {
    isRepo: true,
    branch: status.branch,
    commits: parseGitCommitRecords(res.stdout),
  };
}

/**
 * Wave P7-1：读取单次提交的完整元信息与逐文件 Unified Diff（严格校验 SHA 防参数注入）。
 */
export async function getGitCommitDiff(cwd: string, sha: string): Promise<GitCommitDiffResponse> {
  const cleanSha = sha.trim();
  if (!VALID_COMMIT_SHA_RE.test(cleanSha)) {
    throw new Error("无效的提交哈希");
  }
  const nativeDiff = await nativeGitCommitDiff(cwd, cleanSha);
  if (nativeDiff) {
    return nativeDiff;
  }
  const status = await getGitStatus(cwd);
  if (!status.isRepo) {
    throw new Error("当前目录不是 Git 仓库");
  }
  const [metaRes, patchRes] = await Promise.all([
    runGit(cwd, [
      "show",
      "--root",
      "--no-patch",
      "--date=iso-strict",
      "--numstat",
      "--format=%x1e%H%x1f%h%x1f%s%x1f%b%x1f%an%x1f%ae%x1f%aI%x1f%D%x1f",
      cleanSha,
    ]),
    runGit(cwd, [
      "show",
      "--root",
      "--format=",
      "--patch",
      "--no-color",
      "--unified=3",
      cleanSha,
    ]),
  ]);
  if (!metaRes.ok || !patchRes.ok) {
    throw new Error(metaRes.stderr.trim() || patchRes.stderr.trim() || "读取提交详情失败");
  }
  const parsed = parseGitCommitRecords(metaRes.stdout);
  const commit = parsed[0];
  if (!commit) {
    throw new Error("未找到指定提交");
  }
  return {
    commit,
    files: parseGitPatchSections(patchRes.stdout),
  };
}

/**
 * Wave P11-1：安全撤回最近一次尚未推送的本地提交（git reset --soft HEAD~1），保留全部改动在暂存区。
 */
export async function undoLastCommit(
  cwd: string,
): Promise<
  | { readonly ok: true; readonly undoneSubject: string; readonly output: string }
  | { readonly ok: false; readonly error: string; readonly pushed?: boolean }
> {
  const status = await getGitStatus(cwd);
  if (!status.isRepo) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const parentCheck = await runGit(cwd, ["rev-parse", "--verify", "HEAD~1"]);
  if (!parentCheck.ok) {
    return { ok: false, error: "当前已是初始提交，无法继续撤回" };
  }
  const upstreamCheck = await runGit(cwd, ["rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}"]);
  if (upstreamCheck.ok && upstreamCheck.stdout.trim()) {
    const aheadRes = await runGit(cwd, ["rev-list", "--count", "@{u}..HEAD"]);
    const aheadCount = Number.parseInt(aheadRes.stdout.trim(), 10);
    if (aheadRes.ok && Number.isFinite(aheadCount) && aheadCount === 0) {
      return {
        ok: false,
        pushed: true,
        error: "最近一次提交已推送至远端，为避免改写公共历史已拦截撤回（请改用 Revert）",
      };
    }
  }
  const subjectRes = await runGit(cwd, ["log", "-1", "--pretty=%s"]);
  const undoneSubject = subjectRes.ok ? subjectRes.stdout.trim() : "";
  const resetRes = await runGit(cwd, ["reset", "--soft", "HEAD~1"]);
  if (!resetRes.ok) {
    return { ok: false, error: resetRes.stderr.trim() || "撤回提交失败" };
  }
  return {
    ok: true,
    undoneSubject,
    output: undoneSubject ? `已撤回提交「${undoneSubject}」，改动已保留在暂存区` : "已撤回最近一次提交，改动保留在暂存区",
  };
}

/**
 * Wave P11-1：安全 Revert 指定提交；若遇冲突自动中止以保护工作区不陷入半合并状态。
 */
export async function revertCommit(input: {
  readonly cwd: string;
  readonly sha: string;
}): Promise<
  | { readonly ok: true; readonly hash: string; readonly summary: string }
  | { readonly ok: false; readonly error: string; readonly conflict?: boolean }
> {
  const cleanSha = input.sha.trim();
  if (!VALID_COMMIT_SHA_RE.test(cleanSha)) {
    return { ok: false, error: "无效的提交哈希" };
  }
  const status = await getGitStatus(input.cwd);
  if (!status.isRepo) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  if (status.files.length > 0) {
    return { ok: false, error: "工作区有未提交改动，请先暂存或 Stash 后再执行 Revert" };
  }
  const res = await runGit(input.cwd, ["revert", "--no-edit", cleanSha]);
  if (!res.ok) {
    const inProgress = await runGit(input.cwd, ["rev-parse", "--verify", "REVERT_HEAD"]);
    if (inProgress.ok) {
      await runGit(input.cwd, ["revert", "--abort"]);
      return {
        ok: false,
        conflict: true,
        error: "Revert 产生代码冲突，已自动中止以保护工作区；建议交给 Agent 辅助回滚",
      };
    }
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git revert 失败" };
  }
  const [hashRes, subjectRes] = await Promise.all([
    runGit(input.cwd, ["rev-parse", "--short", "HEAD"]),
    runGit(input.cwd, ["log", "-1", "--pretty=%s"]),
  ]);
  return {
    ok: true,
    hash: hashRes.ok ? hashRes.stdout.trim() : "",
    summary: subjectRes.ok ? subjectRes.stdout.trim() : `Revert ${cleanSha}`,
  };
}

/**
 * Wave P11-1：安全 Cherry-Pick 指定提交到当前分支；若遇冲突自动中止以保护工作区。
 */
export async function cherryPickCommit(input: {
  readonly cwd: string;
  readonly sha: string;
}): Promise<
  | { readonly ok: true; readonly hash: string; readonly summary: string }
  | { readonly ok: false; readonly error: string; readonly conflict?: boolean }
> {
  const cleanSha = input.sha.trim();
  if (!VALID_COMMIT_SHA_RE.test(cleanSha)) {
    return { ok: false, error: "无效的提交哈希" };
  }
  const status = await getGitStatus(input.cwd);
  if (!status.isRepo) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  if (status.files.length > 0) {
    return { ok: false, error: "工作区有未提交改动，请先暂存或 Stash 后再执行 Cherry-Pick" };
  }
  const res = await runGit(input.cwd, ["cherry-pick", cleanSha]);
  if (!res.ok) {
    const inProgress = await runGit(input.cwd, ["rev-parse", "--verify", "CHERRY_PICK_HEAD"]);
    if (inProgress.ok) {
      await runGit(input.cwd, ["cherry-pick", "--abort"]);
      return {
        ok: false,
        conflict: true,
        error: "Cherry-Pick 产生代码冲突，已自动中止以保护工作区；建议交给 Agent 辅助合并",
      };
    }
    return { ok: false, error: res.stderr.trim() || res.stdout.trim() || "git cherry-pick 失败" };
  }
  const [hashRes, subjectRes] = await Promise.all([
    runGit(input.cwd, ["rev-parse", "--short", "HEAD"]),
    runGit(input.cwd, ["log", "-1", "--pretty=%s"]),
  ]);
  return {
    ok: true,
    hash: hashRes.ok ? hashRes.stdout.trim() : "",
    summary: subjectRes.ok ? subjectRes.stdout.trim() : `Cherry-pick ${cleanSha}`,
  };
}
