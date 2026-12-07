import { execFile } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { promisify } from "node:util";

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

async function runGit(
  cwd: string,
  args: readonly string[],
): Promise<{ readonly ok: boolean; readonly stdout: string; readonly stderr: string }> {
  try {
    const { stdout, stderr } = await execFileAsync("git", [...args], {
      cwd,
      maxBuffer: 10 * 1024 * 1024,
      env: { ...process.env, LC_ALL: "C" },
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
  const status = await getGitStatus(cwd);
  if (!status.isRepo) return [];

  const diffRes = await runGit(cwd, ["diff", "HEAD", "--no-color", "--unified=3"]);
  const trackedRaw = diffRes.ok
    ? diffRes.stdout
    : (await runGit(cwd, ["diff", "--no-color", "--unified=3"])).stdout;

  const files: GitDiffFile[] = [];
  if (trackedRaw.trim().length > 0) {
    const sections = trackedRaw.split(/^diff --git /m).filter((s) => s.trim().length > 0);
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
  }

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

export async function createWorktree(input: {
  readonly repoCwd: string;
  readonly worktreesBaseDir: string;
  readonly threadId: string;
  readonly branchName: string;
  readonly baseRef?: string;
}): Promise<{ readonly ok: true; readonly worktreePath: string; readonly branch: string } | { readonly ok: false; readonly error: string }> {
  const cleanBranch = input.branchName.trim();
  if (!cleanBranch || cleanBranch.startsWith("-") || /[\s~^:?*\[\\]/.test(cleanBranch)) {
    return { ok: false, error: "分支名格式无效" };
  }
  const rootRes = await runGit(input.repoCwd, ["rev-parse", "--show-toplevel"]);
  if (!rootRes.ok) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  const repoRoot = rootRes.stdout.trim();
  const safeFolder = `${path.basename(repoRoot)}-${input.threadId.slice(0, 8)}`;
  const dest = path.join(input.worktreesBaseDir, safeFolder);
  fs.mkdirSync(path.dirname(dest), { recursive: true });

  const base = input.baseRef?.trim() || "HEAD";
  if (base.startsWith("-") || /[\s~^:?*\[\\]/.test(base)) {
    return { ok: false, error: "基准引用名格式无效" };
  }
  const branchExists = await runGit(repoRoot, ["show-ref", "--verify", "--", `refs/heads/${cleanBranch}`]);
  const args = branchExists.ok
    ? ["worktree", "add", "--", dest, cleanBranch]
    : ["worktree", "add", "-b", cleanBranch, "--", dest, base];

  const res = await runGit(repoRoot, args);
  if (!res.ok) {
    return { ok: false, error: res.stderr.trim() || "创建 Worktree 失败" };
  }
  return { ok: true, worktreePath: dest, branch: cleanBranch };
}

export async function commitChanges(input: {
  readonly cwd: string;
  readonly message: string;
  readonly files?: readonly string[];
  readonly stagedOnly?: boolean;
}): Promise<{ readonly ok: true; readonly hash: string; readonly summary: string } | { readonly ok: false; readonly error: string }> {
  const status = await getGitStatus(input.cwd);
  if (!status.isRepo) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  if (status.files.length === 0) {
    return { ok: false, error: "工作区没有可提交的改动" };
  }

  const selectedFiles = (input.files ?? []).map((f) => f.trim()).filter((f) => f.length > 0 && !f.startsWith("-"));
  if (input.stagedOnly) {
    // 仅提交暂存区已有改动（适用于逐 Hunk / 选择性暂存）
    const stagedDiff = await runGit(input.cwd, ["diff", "--cached", "--name-only"]);
    if (!stagedDiff.ok || !stagedDiff.stdout.trim()) {
      return { ok: false, error: "暂存区为空，请先暂存至少一个文件或代码片段" };
    }
  } else {
    const stageArgs =
      selectedFiles.length > 0
        ? ["add", "--", ...selectedFiles]
        : ["add", "-A"];
    const addRes = await runGit(input.cwd, stageArgs);
    if (!addRes.ok) {
      return { ok: false, error: addRes.stderr.trim() || "git add 失败" };
    }
  }

  const msg =
    input.message.trim() ||
    `chore: update ${selectedFiles.length > 0 ? selectedFiles.length : status.files.length} file(s)`;

  const commitArgs =
    !input.stagedOnly && selectedFiles.length > 0
      ? ["commit", "-m", msg, "--", ...selectedFiles]
      : ["commit", "-m", msg];
  const commitRes = await runGit(input.cwd, commitArgs);
  if (!commitRes.ok) {
    return { ok: false, error: commitRes.stderr.trim() || "git commit 失败" };
  }

  const hashRes = await runGit(input.cwd, ["rev-parse", "--short", "HEAD"]);
  return {
    ok: true,
    hash: hashRes.ok ? hashRes.stdout.trim() : "",
    summary: msg,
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
        const st = await runGit(item.worktreePath, ["status", "--porcelain=v1"]);
        if (st.ok && st.stdout.trim()) {
          dirtyCount = st.stdout.trim().split(/\r?\n/).filter(Boolean).length;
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
  const realMain = safeRealpath(mainRoot);
  const realTarget = safeRealpath(rawTarget);
  if (realTarget === realMain) {
    return { ok: false, error: "不能移除主仓库工作区" };
  }

  const realBase = safeRealpath(input.worktreesBaseDir);
  if (!realTarget.startsWith(realBase + path.sep)) {
    return { ok: false, error: "拒绝移除非托管 Worktree 目录" };
  }

  const matched = info.worktrees.find((w) => safeRealpath(w.path) === realTarget);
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
