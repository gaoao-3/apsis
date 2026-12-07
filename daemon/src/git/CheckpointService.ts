import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import type { KeyCodeDatabase } from "../db.ts";
import type {
  CheckpointDiffSummary,
  TurnCheckpointKind,
  TurnCheckpointRecord,
} from "../types.ts";

const execFileAsync = promisify(execFile);

const MAX_CHECKPOINTS_PER_THREAD = 60;
const MAX_DIFF_PREVIEW_CHARS = 40_000;
const SHA1_RE = /^[0-9a-f]{40}$/;

function sanitizeRefSegment(raw: string): string {
  return raw.replace(/[^a-zA-Z0-9._-]/g, "_").slice(0, 64) || "unknown";
}

function buildCheckpointRef(threadId: string, checkpointId: string): string {
  return `refs/apsis/checkpoints/${sanitizeRefSegment(threadId)}/${sanitizeRefSegment(checkpointId)}`;
}

async function runGit(
  cwd: string,
  args: readonly string[],
  envExtra?: Record<string, string>,
): Promise<{ stdout: string; stderr: string; ok: boolean }> {
  try {
    const { stdout, stderr } = await execFileAsync("git", [...args], {
      cwd,
      timeout: 15_000,
      maxBuffer: 8 * 1024 * 1024,
      env: envExtra ? { ...process.env, ...envExtra } : process.env,
    });
    return { stdout: stdout ?? "", stderr: stderr ?? "", ok: true };
  } catch (err) {
    const e = err as { stdout?: string; stderr?: string; message?: string };
    return {
      stdout: e.stdout ?? "",
      stderr: e.stderr ?? e.message ?? "",
      ok: false,
    };
  }
}

async function isGitRepo(cwd: string): Promise<boolean> {
  const res = await runGit(cwd, ["rev-parse", "--is-inside-work-tree"]);
  return res.ok && res.stdout.trim() === "true";
}

/**
 * 利用独立临时 GIT_INDEX_FILE 对当前工作区（所有已跟踪 + 未忽略的新建文件）拍一份
 * 零侵入的 Git Tree 快照：不改动用户的 HEAD、不污染 .git/index、不碰 git stash、
 * 且自动遵循 .gitignore（不打包 node_modules / build / .env / dist）。
 */
async function captureWorkspaceTree(cwd: string): Promise<{
  readonly treeSha: string;
  readonly baseHead: string | null;
  readonly branch: string | null;
  readonly fileCount: number;
} | null> {
  if (!(await isGitRepo(cwd))) return null;

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-chk-"));
  const tmpIndex = path.join(tmpDir, "index");
  const env = { GIT_INDEX_FILE: tmpIndex };
  try {
    const headRes = await runGit(cwd, ["rev-parse", "--verify", "HEAD"]);
    const baseHead = headRes.ok && SHA1_RE.test(headRes.stdout.trim()) ? headRes.stdout.trim() : null;

    const branchRes = await runGit(cwd, ["rev-parse", "--abbrev-ref", "HEAD"]);
    const branch = branchRes.ok && branchRes.stdout.trim() ? branchRes.stdout.trim() : null;

    // 把当前工作区所有已跟踪和未忽略文件写入临时 index
    const addRes = await runGit(cwd, ["add", "-A", "--", "."], env);
    if (!addRes.ok) {
      return null;
    }

    const treeRes = await runGit(cwd, ["write-tree"], env);
    const treeSha = treeRes.stdout.trim();
    if (!treeRes.ok || !SHA1_RE.test(treeSha)) {
      return null;
    }

    const lsRes = await runGit(cwd, ["ls-files", "-z"], env);
    const fileCount = lsRes.ok
      ? lsRes.stdout.split("\0").filter((entry) => entry.length > 0).length
      : 0;

    return { treeSha, baseHead, branch, fileCount };
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
}

function parseDiffShortStat(text: string): {
  filesChanged: number;
  insertions: number;
  deletions: number;
} {
  const files = /(\d+)\s+files?\s+changed/i.exec(text)?.[1];
  const ins = /(\d+)\s+insertions?\(\+\)/i.exec(text)?.[1];
  const del = /(\d+)\s+deletions?\(-\)/i.exec(text)?.[1];
  return {
    filesChanged: files ? Number(files) : 0,
    insertions: ins ? Number(ins) : 0,
    deletions: del ? Number(del) : 0,
  };
}

function removeEmptyParentDirs(filePath: string, stopRoot: string): void {
  let cur = path.dirname(filePath);
  const resolvedRoot = path.resolve(stopRoot);
  while (cur.startsWith(resolvedRoot + path.sep) && cur !== resolvedRoot) {
    try {
      const entries = fs.readdirSync(cur);
      if (entries.length > 0) break;
      fs.rmdirSync(cur);
      cur = path.dirname(cur);
    } catch {
      break;
    }
  }
}

export class CheckpointService {
  private readonly db: KeyCodeDatabase;

  constructor(db: KeyCodeDatabase) {
    this.db = db;
  }

  /**
   * 为指定会话当前工作区拍摄快照并写入内部 ref + SQLite。
   * 非 Git 目录时静默返回 null，不影响正常对话。
   */
  async capture(input: {
    readonly threadId: string;
    readonly label: string;
    readonly kind?: TurnCheckpointKind;
    readonly messageId?: string | null;
  }): Promise<TurnCheckpointRecord | null> {
    const thread = this.db.getThreadSummary(input.threadId);
    if (!thread) return null;
    const cwd = thread.worktreePath || thread.cwd;
    if (!cwd || !fs.existsSync(cwd)) return null;

    const snap = await captureWorkspaceTree(cwd);
    if (!snap) return null;

    const checkpointId = `chk_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const refName = buildCheckpointRef(input.threadId, checkpointId);
    // 用内部 ref 锚定 tree 对象，避免 git gc 回收
    await runGit(cwd, ["update-ref", refName, snap.treeSha]);

    const record = this.db.createTurnCheckpoint({
      id: checkpointId,
      threadId: input.threadId,
      messageId: input.messageId ?? null,
      label: input.label.trim() || "回合快照",
      kind: input.kind ?? "turn",
      treeSha: snap.treeSha,
      baseHead: snap.baseHead,
      branch: snap.branch,
      fileCount: snap.fileCount,
    });

    const pruned = this.db.pruneTurnCheckpoints(input.threadId, MAX_CHECKPOINTS_PER_THREAD);
    for (const stale of pruned) {
      await runGit(cwd, ["update-ref", "-d", buildCheckpointRef(input.threadId, stale.id)]);
    }

    return record;
  }

  list(threadId: string, limit = 50): TurnCheckpointRecord[] {
    return this.db.listTurnCheckpoints(threadId, limit);
  }

  linkMessage(checkpointId: string, messageId: string): void {
    this.db.linkTurnCheckpointMessage(checkpointId, messageId);
  }

  /**
   * 对比目标检查点与当前工作区的完整差异（包含新增未跟踪非忽略文件）。
   */
  async diffAgainstWorkingTree(
    threadId: string,
    checkpointId: string,
  ): Promise<CheckpointDiffSummary> {
    const thread = this.db.getThreadSummary(threadId);
    if (!thread) throw new Error("会话不存在");
    const chk = this.db.getTurnCheckpoint(checkpointId);
    if (!chk || chk.threadId !== threadId) throw new Error("检查点不存在");
    if (!SHA1_RE.test(chk.treeSha)) throw new Error("检查点 Tree SHA 非法");

    const cwd = thread.worktreePath || thread.cwd;
    const current = await captureWorkspaceTree(cwd);
    if (!current) throw new Error("当前工作区不是有效的 Git 仓库");

    if (current.treeSha === chk.treeSha) {
      return {
        checkpointId: chk.id,
        treeSha: chk.treeSha,
        filesChanged: 0,
        insertions: 0,
        deletions: 0,
        statText: "当前工作区与该检查点完全一致",
        diffPreview: "",
      };
    }

    const statRes = await runGit(cwd, ["diff", "--stat", chk.treeSha, current.treeSha]);
    const shortRes = await runGit(cwd, ["diff", "--shortstat", chk.treeSha, current.treeSha]);
    const diffRes = await runGit(cwd, ["diff", "--no-color", chk.treeSha, current.treeSha]);
    const counts = parseDiffShortStat(shortRes.stdout);

    return {
      checkpointId: chk.id,
      treeSha: chk.treeSha,
      filesChanged: counts.filesChanged,
      insertions: counts.insertions,
      deletions: counts.deletions,
      statText: statRes.stdout.trim(),
      diffPreview:
        diffRes.stdout.length > MAX_DIFF_PREVIEW_CHARS
          ? `${diffRes.stdout.slice(0, MAX_DIFF_PREVIEW_CHARS)}\n... (diff 已截断)`
          : diffRes.stdout,
    };
  }

  /**
   * 回滚工作区到目标检查点。
   * - 回滚前自动拍一个 safety 检查点，防误触可随时撤销；
   * - 使用临时 index 恢复全部文件内容，绝不破坏 .git/index、HEAD 或 .gitignore 忽略目录。
   */
  async restore(
    threadId: string,
    checkpointId: string,
  ): Promise<{
    readonly restored: TurnCheckpointRecord;
    readonly safetyCheckpoint: TurnCheckpointRecord | null;
    readonly removedFiles: number;
    readonly restoredFiles: number;
  }> {
    const thread = this.db.getThreadSummary(threadId);
    if (!thread) throw new Error("会话不存在");
    const chk = this.db.getTurnCheckpoint(checkpointId);
    if (!chk || chk.threadId !== threadId) throw new Error("检查点不存在");
    if (!SHA1_RE.test(chk.treeSha)) throw new Error("检查点 Tree SHA 非法");

    const cwd = thread.worktreePath || thread.cwd;
    if (!(await isGitRepo(cwd))) {
      throw new Error("当前工作区不是有效的 Git 仓库");
    }

    const verifyRes = await runGit(cwd, ["cat-file", "-t", chk.treeSha]);
    if (!verifyRes.ok || verifyRes.stdout.trim() !== "tree") {
      throw new Error("检查点对应的 Git 快照对象已丢失，无法恢复");
    }

    // 1. 回滚前自动打保护点，确保可一键撤销回滚
    const safetyCheckpoint = await this.capture({
      threadId,
      label: `回滚 #${chk.seq} 前自动保护`,
      kind: "safety",
    });

    // 2. 计算需要清理的非忽略新增文件（当前工作区有但目标快照中没有的文件）
    const currentFilesRes = await runGit(cwd, [
      "ls-files",
      "--cached",
      "--others",
      "--exclude-standard",
      "-z",
    ]);
    const targetFilesRes = await runGit(cwd, ["ls-tree", "-r", "--name-only", "-z", chk.treeSha]);
    const currentFiles = currentFilesRes.ok
      ? currentFilesRes.stdout.split("\0").filter((f) => f.length > 0)
      : [];
    const targetFiles = targetFilesRes.ok
      ? targetFilesRes.stdout.split("\0").filter((f) => f.length > 0)
      : [];
    const targetSet = new Set(targetFiles);

    const realRoot = fs.realpathSync(cwd);
    let removedFiles = 0;
    for (const relPath of currentFiles) {
      if (targetSet.has(relPath)) continue;
      const absPath = path.resolve(realRoot, relPath);
      if (!absPath.startsWith(realRoot + path.sep)) continue;
      try {
        const stat = fs.lstatSync(absPath);
        if (stat.isFile() || stat.isSymbolicLink()) {
          fs.unlinkSync(absPath);
          removeEmptyParentDirs(absPath, realRoot);
          removedFiles += 1;
        }
      } catch {
        // 文件可能已不存在
      }
    }

    // 3. 用临时 GIT_INDEX_FILE 恢复目标 tree 的全部文件，不动用户真实暂存区
    if (targetFiles.length > 0) {
      const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-restore-"));
      const tmpIndex = path.join(tmpDir, "index");
      const env = { GIT_INDEX_FILE: tmpIndex };
      try {
        const readRes = await runGit(cwd, ["read-tree", chk.treeSha], env);
        if (!readRes.ok) {
          throw new Error(`读取快照树失败: ${readRes.stderr.trim()}`);
        }
        const checkoutRes = await runGit(cwd, ["checkout-index", "-a", "-f"], env);
        if (!checkoutRes.ok) {
          throw new Error(`检出快照文件失败: ${checkoutRes.stderr.trim()}`);
        }
      } finally {
        fs.rmSync(tmpDir, { recursive: true, force: true });
      }
    }

    return {
      restored: chk,
      safetyCheckpoint,
      removedFiles,
      restoredFiles: targetFiles.length,
    };
  }
}
