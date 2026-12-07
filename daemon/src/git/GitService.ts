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
}): Promise<{ readonly ok: true; readonly hash: string; readonly summary: string } | { readonly ok: false; readonly error: string }> {
  const status = await getGitStatus(input.cwd);
  if (!status.isRepo) {
    return { ok: false, error: "当前目录不是 Git 仓库" };
  }
  if (status.files.length === 0) {
    return { ok: false, error: "工作区没有可提交的改动" };
  }

  const stageArgs =
    input.files && input.files.length > 0
      ? ["add", "--", ...input.files]
      : ["add", "-A"];
  const addRes = await runGit(input.cwd, stageArgs);
  if (!addRes.ok) {
    return { ok: false, error: addRes.stderr.trim() || "git add 失败" };
  }

  const msg =
    input.message.trim() ||
    `chore: update ${input.files?.length ? input.files.length : status.files.length} file(s)`;

  const commitRes = await runGit(input.cwd, ["commit", "-m", msg]);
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
