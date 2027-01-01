import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import type { KeyCodeDatabase } from "../db.ts";
import { buildContextSeed } from "../engines.ts";
import { createWorktree } from "../git/GitService.ts";
import { formatHandoffNoticeText } from "../handoffNotice.ts";
import type {
  ThinkingLevel,
  ThreadEngine,
  ThreadMessage,
  ThreadSummary,
  TodoItem,
  ToolCallRecord,
} from "../types.ts";

const execFileAsync = promisify(execFile);

export const HANDOFF_SCHEMA_VERSION = "apsis.handoff.v1" as const;

const SHA1_RE = /^[0-9a-f]{40}$/i;
const MAX_MESSAGES_DEFAULT = 80;
const MAX_MESSAGES_CAP = 160;
const MAX_BUNDLE_COMMITS = 50;
const MAX_BUNDLE_BYTES = 8 * 1024 * 1024; // 8 MiB
const MAX_PATCH_BYTES = 2 * 1024 * 1024; // 2 MiB
const MAX_UNTRACKED_FILES = 60;
const MAX_UNTRACKED_FILE_BYTES = 256 * 1024; // 256 KiB per file
const MAX_UNTRACKED_TOTAL_BYTES = 2 * 1024 * 1024; // 2 MiB total

export interface HandoffUntrackedFile {
  readonly path: string;
  readonly contentBase64: string;
  readonly mode: "100644" | "100755";
}

export interface HandoffGitPackage {
  readonly isRepo: boolean;
  readonly remoteOriginUrl: string | null;
  readonly repoFingerprint: string | null;
  readonly branch: string | null;
  readonly headSha: string | null;
  readonly upstreamRef: string | null;
  readonly baseSha: string | null;
  readonly aheadCommitsCount: number;
  readonly dirtyFilesCount: number;
  readonly untrackedFilesCount: number;
  readonly bundleBase64: string | null;
  readonly uncommittedPatch: string | null;
  readonly untrackedFiles: readonly HandoffUntrackedFile[];
  readonly truncatedReasons: readonly string[];
}

export interface HandoffMessageEntry {
  readonly role: "user" | "assistant" | "system";
  readonly text: string;
  readonly thinking: string | null;
  readonly toolCalls: readonly ToolCallRecord[];
  readonly createdAt: string;
}

export interface ThreadHandoffBundle {
  readonly schemaVersion: typeof HANDOFF_SCHEMA_VERSION;
  readonly exportedAt: string;
  readonly source: {
    readonly environmentId: string;
    readonly hostname: string;
    readonly threadId: string;
    readonly projectId: string | null;
    readonly projectName: string | null;
    readonly cwd: string;
    readonly branch: string | null;
    readonly engine: ThreadEngine;
    readonly channelId: string | null;
    readonly provider: string | null;
    readonly modelId: string | null;
    readonly thinkingLevel: ThinkingLevel;
  };
  readonly thread: {
    readonly title: string;
    readonly engine: ThreadEngine;
    readonly provider: string | null;
    readonly modelId: string | null;
    readonly thinkingLevel: ThinkingLevel;
  };
  readonly messages: readonly HandoffMessageEntry[];
  readonly todos: readonly TodoItem[];
  readonly contextSeed: string | null;
  readonly git: HandoffGitPackage;
}

export interface HandoffProjectMatchCandidate {
  readonly projectId: string;
  readonly name: string;
  readonly rootPath: string;
  readonly isGitRepo: boolean;
  readonly remoteOriginUrl: string | null;
  readonly repoFingerprint: string | null;
  readonly currentBranch: string | null;
  readonly matchKind: "remote_exact" | "name_match" | "available";
  readonly recommended: boolean;
}

export interface HandoffGitApplyReport {
  readonly isRepo: boolean;
  readonly baseMatched: boolean;
  readonly commitsFetched: boolean;
  readonly appliedHeadSha: string | null;
  readonly patchApplied: boolean;
  readonly patchHasRejects: boolean;
  readonly restoredUntrackedCount: number;
  readonly warnings: readonly string[];
}

export interface ThreadHandoffImportResult {
  readonly thread: ThreadSummary;
  readonly importedMessages: number;
  readonly importedTodos: number;
  readonly worktreeCreated: boolean;
  readonly gitReport: HandoffGitApplyReport;
}

export type HandoffWorkspaceMode = "new_worktree" | "root" | "context_only";

async function runGit(
  cwd: string,
  args: readonly string[],
  timeoutMs = 20_000,
): Promise<{ readonly ok: boolean; readonly stdout: string; readonly stderr: string }> {
  try {
    const { stdout, stderr } = await execFileAsync("git", [...args], {
      cwd,
      timeout: timeoutMs,
      maxBuffer: 16 * 1024 * 1024,
      env: { ...process.env, GIT_TERMINAL_PROMPT: "0" },
    });
    return { ok: true, stdout: stdout ?? "", stderr: stderr ?? "" };
  } catch (err) {
    const e = err as { stdout?: string; stderr?: string; message?: string };
    return {
      ok: false,
      stdout: e.stdout ?? "",
      stderr: e.stderr ?? e.message ?? "",
    };
  }
}

/**
 * Strips embedded credentials from HTTP/HTTPS Git remote URLs so secrets are never exported.
 */
export function sanitizeGitRemoteUrl(raw: string | null | undefined): string | null {
  const trimmed = (raw ?? "").trim();
  if (!trimmed) return null;
  try {
    if (/^https?:\/\//i.test(trimmed)) {
      const u = new URL(trimmed);
      u.username = "";
      u.password = "";
      return u.toString().replace(/\/+$/, "");
    }
  } catch {
    // fall through for SCP-style or local paths
  }
  return trimmed.replace(/^(https?:\/\/)[^/@]+@/i, "$1").replace(/\/+$/, "");
}

/**
 * Normalizes any Git remote URL (SSH, HTTPS, SCP-style, local bare path) to a canonical
 * repo fingerprint (`host/owner/repo`) for reliable cross-host project auto-matching.
 */
export function extractRepoFingerprint(
  remoteOriginUrl: string | null | undefined,
  fallbackCwd?: string | null,
): string | null {
  const cleaned = sanitizeGitRemoteUrl(remoteOriginUrl);
  if (cleaned) {
    // SCP-style: git@github.com:owner/repo.git
    const scp = /^(?:[^@]+@)?([^:/\s]+):(.+)$/.exec(cleaned);
    if (scp && !cleaned.includes("://")) {
      const host = scp[1]!.toLowerCase();
      const repoPath = scp[2]!.replace(/^\/+/, "").replace(/\.git$/i, "").replace(/\/+$/, "").toLowerCase();
      if (host && repoPath) return `${host}/${repoPath}`;
    }
    // URL style: https://github.com/owner/repo.git or ssh://git@github.com:22/owner/repo.git
    if (cleaned.includes("://")) {
      try {
        const u = new URL(cleaned);
        if (u.protocol === "file:") {
          const p = decodeURIComponent(u.pathname).replace(/\.git$/i, "").replace(/\/+$/, "");
          const base = path.basename(p).toLowerCase();
          return base ? `local/${base}` : null;
        }
        const host = u.hostname.toLowerCase();
        const repoPath = u.pathname.replace(/^\/+/, "").replace(/\.git$/i, "").replace(/\/+$/, "").toLowerCase();
        if (host && repoPath) return `${host}/${repoPath}`;
      } catch {
        // fall through
      }
    }
    // Local filesystem remote path (e.g. /tmp/origin.git)
    const stripped = cleaned.replace(/\.git$/i, "").replace(/\/+$/, "");
    const base = path.basename(stripped).toLowerCase();
    return base ? `local/${base}` : null;
  }
  if (fallbackCwd?.trim()) {
    const base = path.basename(path.resolve(fallbackCwd.trim())).toLowerCase();
    return base ? `dir/${base}` : null;
  }
  return null;
}

export function isSafeRelativeHandoffPath(relPath: string): boolean {
  if (!relPath || relPath.includes("\0")) return false;
  if (path.isAbsolute(relPath) || relPath.startsWith("/") || relPath.startsWith("\\")) return false;
  const normalized = relPath.replace(/\\/g, "/");
  const segments = normalized.split("/");
  if (segments.some((s) => s === "" || s === "." || s === "..")) return false;
  if (segments[0] === ".git") return false;
  return true;
}

function sanitizeBranchSegment(raw: string | null | undefined): string {
  const cleaned = (raw ?? "")
    .trim()
    .replace(/^refs\/heads\//, "")
    .replace(/[^a-zA-Z0-9._-]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 36);
  return cleaned || "session";
}

function emptyGitPackage(): HandoffGitPackage {
  return {
    isRepo: false,
    remoteOriginUrl: null,
    repoFingerprint: null,
    branch: null,
    headSha: null,
    upstreamRef: null,
    baseSha: null,
    aheadCommitsCount: 0,
    dirtyFilesCount: 0,
    untrackedFilesCount: 0,
    bundleBase64: null,
    uncommittedPatch: null,
    untrackedFiles: [],
    truncatedReasons: [],
  };
}

/**
 * 100% read-only Git transfer snapshot on Source Host:
 * captures remote fingerprint, unpushed commits via `git bundle`, staged+unstaged diff,
 * and non-ignored untracked files without modifying HEAD, index, or stash.
 */
export async function exportGitTransferPackage(
  cwd: string,
  opts: { readonly includeBundle?: boolean; readonly includeUncommitted?: boolean } = {},
): Promise<HandoffGitPackage> {
  if (!cwd || !fs.existsSync(cwd)) return emptyGitPackage();

  const insideRes = await runGit(cwd, ["rev-parse", "--is-inside-work-tree"]);
  if (!insideRes.ok || insideRes.stdout.trim() !== "true") {
    return emptyGitPackage();
  }

  const truncatedReasons: string[] = [];
  const [branchRes, headRes, remoteRes] = await Promise.all([
    runGit(cwd, ["rev-parse", "--abbrev-ref", "HEAD"]),
    runGit(cwd, ["rev-parse", "--verify", "HEAD"]),
    runGit(cwd, ["remote", "get-url", "origin"]),
  ]);

  const rawBranch = branchRes.ok ? branchRes.stdout.trim() : "";
  const branch = rawBranch && rawBranch !== "HEAD" ? rawBranch : null;
  const headSha = headRes.ok && SHA1_RE.test(headRes.stdout.trim()) ? headRes.stdout.trim() : null;
  const remoteOriginUrl = remoteRes.ok ? sanitizeGitRemoteUrl(remoteRes.stdout.trim()) : null;
  const repoFingerprint = extractRepoFingerprint(remoteOriginUrl, cwd);

  // Determine upstream / base commit to minimize bundle size
  let upstreamRef: string | null = null;
  const upCandidates = ["@{u}", "origin/HEAD", "origin/main", "origin/master"];
  for (const cand of upCandidates) {
    const res = await runGit(cwd, ["rev-parse", "--abbrev-ref", "--symbolic-full-name", cand]);
    if (res.ok && res.stdout.trim()) {
      upstreamRef = res.stdout.trim();
      break;
    }
  }

  let baseSha: string | null = null;
  let aheadCommitsCount = 0;
  if (headSha && upstreamRef) {
    const mbRes = await runGit(cwd, ["merge-base", "HEAD", upstreamRef]);
    if (mbRes.ok && SHA1_RE.test(mbRes.stdout.trim())) {
      baseSha = mbRes.stdout.trim();
      if (baseSha !== headSha) {
        const cntRes = await runGit(cwd, ["rev-list", "--count", `${baseSha}..HEAD`]);
        const parsed = Number.parseInt(cntRes.stdout.trim(), 10);
        if (Number.isFinite(parsed) && parsed > 0) aheadCommitsCount = parsed;
      }
    }
  }

  // Create portable Git bundle for unpushed local commits
  let bundleBase64: string | null = null;
  if (headSha && opts.includeBundle !== false) {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-handoff-exp-"));
    const bundlePath = path.join(tmpDir, "handoff.bundle");
    try {
      let bundleArgs: string[] | null = null;
      if (baseSha && baseSha !== headSha) {
        if (aheadCommitsCount <= MAX_BUNDLE_COMMITS) {
          bundleArgs = ["bundle", "create", bundlePath, `${baseSha}..HEAD`];
        } else {
          truncatedReasons.push(`未推送提交超过 ${MAX_BUNDLE_COMMITS} 个，仅打包最近 ${MAX_BUNDLE_COMMITS} 个提交`);
          bundleArgs = ["bundle", "create", bundlePath, `HEAD~${MAX_BUNDLE_COMMITS}..HEAD`];
        }
      } else if (!baseSha) {
        // No upstream detected; create a compact self-contained bundle of HEAD (up to 20 commits)
        bundleArgs = ["bundle", "create", bundlePath, "-n", "20", "HEAD"];
      }

      if (bundleArgs) {
        const bundleRes = await runGit(cwd, bundleArgs, 25_000);
        if (bundleRes.ok && fs.existsSync(bundlePath)) {
          const buf = fs.readFileSync(bundlePath);
          if (buf.byteLength <= MAX_BUNDLE_BYTES) {
            bundleBase64 = buf.toString("base64");
          } else {
            truncatedReasons.push(
              `Git 提交包超过 ${(MAX_BUNDLE_BYTES / (1024 * 1024)).toFixed(0)}MB 上限，已跳过提交打包`,
            );
          }
        }
      }
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  }

  // Capture dirty working tree (staged + unstaged tracked edits + untracked non-ignored files)
  let dirtyFilesCount = 0;
  let untrackedFilesCount = 0;
  let uncommittedPatch: string | null = null;
  const untrackedFiles: HandoffUntrackedFile[] = [];

  if (opts.includeUncommitted !== false) {
    const statusRes = await runGit(cwd, ["status", "--porcelain=v1", "-z"]);
    if (statusRes.ok && statusRes.stdout) {
      const entries = statusRes.stdout.split("\0").filter((e) => e.length >= 3);
      for (const entry of entries) {
        if (entry.startsWith("?? ")) untrackedFilesCount += 1;
        else dirtyFilesCount += 1;
      }
    }

    if (headSha && dirtyFilesCount > 0) {
      const diffRes = await runGit(cwd, ["diff", "HEAD", "--binary"]);
      if (diffRes.ok && diffRes.stdout.length > 0) {
        const bytes = Buffer.byteLength(diffRes.stdout, "utf8");
        if (bytes <= MAX_PATCH_BYTES) {
          uncommittedPatch = diffRes.stdout;
        } else {
          truncatedReasons.push(
            `未提交改动补丁超过 ${(MAX_PATCH_BYTES / (1024 * 1024)).toFixed(0)}MB 上限，已跳过补丁打包`,
          );
        }
      }
    }

    if (untrackedFilesCount > 0) {
      const lsRes = await runGit(cwd, ["ls-files", "--others", "--exclude-standard", "-z"]);
      if (lsRes.ok && lsRes.stdout) {
        const paths = lsRes.stdout.split("\0").filter(Boolean);
        let totalBytes = 0;
        let skippedCount = 0;
        for (const relPath of paths) {
          if (untrackedFiles.length >= MAX_UNTRACKED_FILES) {
            skippedCount += 1;
            continue;
          }
          if (!isSafeRelativeHandoffPath(relPath)) {
            skippedCount += 1;
            continue;
          }
          const full = path.join(cwd, relPath);
          try {
            const st = fs.lstatSync(full);
            if (!st.isFile() || st.isSymbolicLink()) continue;
            if (st.size > MAX_UNTRACKED_FILE_BYTES || totalBytes + st.size > MAX_UNTRACKED_TOTAL_BYTES) {
              skippedCount += 1;
              continue;
            }
            const buf = fs.readFileSync(full);
            totalBytes += buf.byteLength;
            const isExec = (st.mode & 0o111) !== 0;
            untrackedFiles.push({
              path: relPath.replace(/\\/g, "/"),
              contentBase64: buf.toString("base64"),
              mode: isExec ? "100755" : "100644",
            });
          } catch {
            skippedCount += 1;
          }
        }
        if (skippedCount > 0) {
          truncatedReasons.push(`有 ${skippedCount} 个未跟踪文件因体积/数量上限未打包`);
        }
      }
    }
  }

  return {
    isRepo: true,
    remoteOriginUrl,
    repoFingerprint,
    branch,
    headSha,
    upstreamRef,
    baseSha,
    aheadCommitsCount,
    dirtyFilesCount,
    untrackedFilesCount,
    bundleBase64,
    uncommittedPatch,
    untrackedFiles,
    truncatedReasons,
  };
}

function formatCrossHostSeedHeader(input: {
  readonly sourceHostname: string;
  readonly sourceBranch: string | null;
  readonly todos: readonly TodoItem[];
  readonly gitSummaryNote?: string | null;
}): string {
  const lines: string[] = [
    `以下是从另一台宿主机「${input.sourceHostname || "原宿主机"}」移交过来的会话上下文。请直接从当前代码状态与进度接着执行，不要逐条复述历史。`,
  ];
  if (input.sourceBranch) {
    lines.push(`- 原分支：${input.sourceBranch}`);
  }
  if (input.gitSummaryNote) {
    lines.push(`- 代码同步状态：${input.gitSummaryNote}`);
  }
  const openTodos = input.todos.filter((t) => t.status === "pending" || t.status === "in_progress");
  if (openTodos.length > 0) {
    lines.push("- 未完成待办：");
    for (const todo of openTodos.slice(0, 10)) {
      const mark = todo.status === "in_progress" ? "[进行中]" : "[待办]";
      lines.push(`  ${mark} ${todo.subject}`);
    }
  }
  return lines.join("\n");
}

export async function exportThreadHandoffBundle(
  db: KeyCodeDatabase,
  input: {
    readonly threadId: string;
    readonly environmentId: string;
    readonly hostname: string;
    readonly includeGit?: boolean;
    readonly includeUncommitted?: boolean;
    readonly maxMessages?: number;
  },
): Promise<ThreadHandoffBundle> {
  const thread = db.getThreadSummary(input.threadId);
  if (!thread) {
    throw new Error("原会话不存在");
  }

  const limit = Math.max(10, Math.min(MAX_MESSAGES_CAP, input.maxMessages ?? MAX_MESSAGES_DEFAULT));
  const rawMessages = db.listMessagesTail(thread.id, limit);
  const todos = db.getTodos(thread.id);
  const cwd = thread.worktreePath || thread.cwd;

  const git =
    input.includeGit === false
      ? emptyGitPackage()
      : await exportGitTransferPackage(cwd, {
          includeBundle: true,
          includeUncommitted: input.includeUncommitted !== false,
        });

  const messages: HandoffMessageEntry[] = rawMessages.map((m) => ({
    role: m.role,
    text: m.text,
    thinking: m.thinking,
    toolCalls: m.toolCalls,
    createdAt: m.createdAt,
  }));

  const contextSeed = buildContextSeed(rawMessages.slice(-40), {
    header: formatCrossHostSeedHeader({
      sourceHostname: input.hostname,
      sourceBranch: git.branch ?? thread.branch,
      todos,
    }),
  });

  return {
    schemaVersion: HANDOFF_SCHEMA_VERSION,
    exportedAt: new Date().toISOString(),
    source: {
      environmentId: input.environmentId,
      hostname: input.hostname,
      threadId: thread.id,
      projectId: thread.projectId,
      projectName: thread.projectName,
      cwd,
      branch: git.branch ?? thread.branch,
      engine: thread.engine,
      channelId: thread.channelId,
      provider: thread.provider,
      modelId: thread.modelId,
      thinkingLevel: thread.thinkingLevel,
    },
    thread: {
      title: thread.title,
      engine: thread.engine,
      provider: thread.provider,
      modelId: thread.modelId,
      thinkingLevel: thread.thinkingLevel,
    },
    messages,
    todos,
    contextSeed,
    git,
  };
}

export async function matchHandoffProjects(
  db: KeyCodeDatabase,
  input: {
    readonly remoteOriginUrl?: string | null;
    readonly repoFingerprint?: string | null;
    readonly projectName?: string | null;
  },
): Promise<HandoffProjectMatchCandidate[]> {
  const projects = db.listProjects();
  const targetFp =
    input.repoFingerprint?.trim().toLowerCase() ||
    extractRepoFingerprint(input.remoteOriginUrl, null)?.toLowerCase() ||
    null;
  const targetName = input.projectName?.trim().toLowerCase() || null;

  const inspected = await Promise.all(
    projects.map(async (proj): Promise<{ item: HandoffProjectMatchCandidate; score: number }> => {
      let isGitRepo = false;
      let remoteOriginUrl: string | null = null;
      let repoFingerprint: string | null = null;
      let currentBranch: string | null = null;

      if (proj.rootPath && fs.existsSync(proj.rootPath)) {
        const inside = await runGit(proj.rootPath, ["rev-parse", "--is-inside-work-tree"], 6_000);
        if (inside.ok && inside.stdout.trim() === "true") {
          isGitRepo = true;
          const [remRes, brRes] = await Promise.all([
            runGit(proj.rootPath, ["remote", "get-url", "origin"], 6_000),
            runGit(proj.rootPath, ["rev-parse", "--abbrev-ref", "HEAD"], 6_000),
          ]);
          remoteOriginUrl = remRes.ok ? sanitizeGitRemoteUrl(remRes.stdout.trim()) : null;
          repoFingerprint = extractRepoFingerprint(remoteOriginUrl, proj.rootPath);
          const br = brRes.ok ? brRes.stdout.trim() : "";
          currentBranch = br && br !== "HEAD" ? br : null;
        }
      }

      const projNameLower = proj.name.trim().toLowerCase();
      const dirBaseLower = path.basename(proj.rootPath || "").toLowerCase();
      let matchKind: HandoffProjectMatchCandidate["matchKind"] = "available";
      let score = 10;

      if (targetFp && repoFingerprint && repoFingerprint.toLowerCase() === targetFp) {
        matchKind = "remote_exact";
        score = 100;
      } else if (targetName && (projNameLower === targetName || dirBaseLower === targetName)) {
        matchKind = "name_match";
        score = 60;
      }

      return {
        score,
        item: {
          projectId: proj.id,
          name: proj.name,
          rootPath: proj.rootPath,
          isGitRepo,
          remoteOriginUrl,
          repoFingerprint,
          currentBranch,
          matchKind,
          recommended: false,
        },
      };
    }),
  );

  inspected.sort((a, b) => b.score - a.score || a.item.name.localeCompare(b.item.name));
  return inspected.map((entry, idx) => ({
    ...entry.item,
    recommended: idx === 0 && entry.score >= 60,
  }));
}

async function applyGitChangesInWorkspace(
  targetCwd: string,
  gitPkg: HandoffGitPackage,
  warnings: string[],
): Promise<{
  readonly patchApplied: boolean;
  readonly patchHasRejects: boolean;
  readonly restoredUntrackedCount: number;
}> {
  let patchApplied = false;
  let patchHasRejects = false;
  let restoredUntrackedCount = 0;

  if (gitPkg.uncommittedPatch && gitPkg.uncommittedPatch.trim().length > 0) {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-handoff-patch-"));
    const patchPath = path.join(tmpDir, "uncommitted.patch");
    try {
      fs.writeFileSync(patchPath, gitPkg.uncommittedPatch, "utf8");
      const apply3 = await runGit(targetCwd, ["apply", "--3way", "--whitespace=nowarn", patchPath]);
      if (apply3.ok) {
        patchApplied = true;
      } else {
        const applyPlain = await runGit(targetCwd, ["apply", "--whitespace=nowarn", patchPath]);
        if (applyPlain.ok) {
          patchApplied = true;
        } else {
          const applyRej = await runGit(targetCwd, ["apply", "--whitespace=nowarn", "--reject", patchPath]);
          patchHasRejects = true;
          patchApplied = applyRej.ok;
          warnings.push("部分未提交改动与目标工作区存在冲突，已生成 .rej 补丁供审阅");
        }
      }
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  }

  const resolvedRoot = path.resolve(targetCwd);
  for (const uf of gitPkg.untrackedFiles) {
    if (!isSafeRelativeHandoffPath(uf.path)) {
      warnings.push(`跳过不安全路径: ${uf.path}`);
      continue;
    }
    const dest = path.resolve(resolvedRoot, uf.path);
    if (!dest.startsWith(resolvedRoot + path.sep)) {
      warnings.push(`跳过越界路径: ${uf.path}`);
      continue;
    }
    try {
      fs.mkdirSync(path.dirname(dest), { recursive: true });
      const buf = Buffer.from(uf.contentBase64, "base64");
      fs.writeFileSync(dest, buf);
      if (uf.mode === "100755") {
        fs.chmodSync(dest, 0o755);
      }
      restoredUntrackedCount += 1;
    } catch {
      warnings.push(`未能还原未跟踪文件: ${uf.path}`);
    }
  }

  return { patchApplied, patchHasRejects, restoredUntrackedCount };
}

export async function importThreadHandoffBundle(
  db: KeyCodeDatabase,
  input: {
    readonly bundle: ThreadHandoffBundle;
    readonly targetHostname: string;
    readonly defaultCwd: string;
    readonly worktreesBaseDir: string;
    readonly targetProjectId?: string | null;
    readonly workspaceMode?: HandoffWorkspaceMode;
    readonly branchName?: string | null;
    readonly channelId?: string | null;
    readonly title?: string | null;
    readonly applyGitChanges?: boolean;
  },
): Promise<ThreadHandoffImportResult> {
  const { bundle } = input;
  if (!bundle || bundle.schemaVersion !== HANDOFF_SCHEMA_VERSION) {
    throw new Error(`不支持的交接数据包版本: ${String((bundle as { schemaVersion?: unknown })?.schemaVersion ?? "unknown")}`);
  }

  const project = input.targetProjectId ? db.getProject(input.targetProjectId) : null;
  if (input.targetProjectId && !project) {
    throw new Error("目标项目工作区不存在");
  }

  const baseCwd = project?.rootPath || input.defaultCwd;
  if (!baseCwd || !fs.existsSync(baseCwd)) {
    throw new Error("目标工作目录不存在");
  }

  const newThreadId = crypto.randomUUID();
  const transferId = newThreadId.replace(/-/g, "").slice(0, 10);
  const requestedMode: HandoffWorkspaceMode = input.workspaceMode ?? "new_worktree";
  const applyGitChanges = input.applyGitChanges !== false;

  const warnings: string[] = [...(bundle.git?.truncatedReasons ?? [])];
  let targetCwd = baseCwd;
  let targetWorktreePath: string | null = null;
  let targetBranch: string | null = null;
  let worktreeCreated = false;
  let targetIsRepo = false;
  let baseMatched = false;
  let commitsFetched = false;
  let appliedHeadSha: string | null = null;
  let patchApplied = false;
  let patchHasRejects = false;
  let restoredUntrackedCount = 0;

  if (requestedMode !== "context_only") {
    const inside = await runGit(baseCwd, ["rev-parse", "--is-inside-work-tree"]);
    targetIsRepo = inside.ok && inside.stdout.trim() === "true";
  }

  if (targetIsRepo && requestedMode !== "context_only") {
    const tempRef = `refs/apsis/handoff/${transferId}`;
    let hasTempRef = false;
    let startRef: string | undefined;

    try {
      const sourceHead = bundle.git?.headSha && SHA1_RE.test(bundle.git.headSha) ? bundle.git.headSha : null;
      const sourceBase = bundle.git?.baseSha && SHA1_RE.test(bundle.git.baseSha) ? bundle.git.baseSha : null;

      if (sourceHead) {
        const hasLocal = await runGit(baseCwd, ["cat-file", "-e", `${sourceHead}^{commit}`]);
        if (hasLocal.ok) {
          baseMatched = true;
          startRef = sourceHead;
          appliedHeadSha = sourceHead;
        } else if (bundle.git.bundleBase64) {
          const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-handoff-imp-"));
          const bundlePath = path.join(tmpDir, "handoff.bundle");
          try {
            fs.writeFileSync(bundlePath, Buffer.from(bundle.git.bundleBase64, "base64"));
            const fetchRes = await runGit(baseCwd, ["fetch", bundlePath, `HEAD:${tempRef}`], 25_000);
            if (fetchRes.ok) {
              hasTempRef = true;
              commitsFetched = true;
              baseMatched = true;
              const shaRes = await runGit(baseCwd, ["rev-parse", "--verify", tempRef]);
              const fetchedSha = shaRes.ok ? shaRes.stdout.trim() : sourceHead;
              startRef = tempRef;
              appliedHeadSha = SHA1_RE.test(fetchedSha) ? fetchedSha : sourceHead;
            } else {
              warnings.push("未能从 Git 移交包拉取未推送提交（目标仓库可能缺少共同基线提交），将基于目标当前 HEAD 继续");
            }
          } finally {
            fs.rmSync(tmpDir, { recursive: true, force: true });
          }
        }
      }

      if (!startRef && sourceBase) {
        const hasBase = await runGit(baseCwd, ["cat-file", "-e", `${sourceBase}^{commit}`]);
        if (hasBase.ok) {
          baseMatched = true;
          startRef = sourceBase;
          appliedHeadSha = sourceBase;
        }
      }

      if (requestedMode === "new_worktree") {
        const defaultBranchName = `handoff-${sanitizeBranchSegment(bundle.git?.branch ?? bundle.source.branch)}-${transferId.slice(0, 4)}`;
        const wt = await createWorktree({
          repoCwd: baseCwd,
          worktreesBaseDir: input.worktreesBaseDir,
          threadId: newThreadId,
          branchName: input.branchName?.trim() || defaultBranchName,
          baseRef: startRef || "HEAD",
          startFromOrigin: false,
          runSetupScript: false,
        });
        if (!wt.ok) {
          throw new Error(`创建目标隔离 Worktree 失败: ${wt.error}`);
        }
        targetCwd = wt.worktreePath;
        targetWorktreePath = wt.worktreePath;
        targetBranch = wt.branch;
        worktreeCreated = true;
      } else {
        const brRes = await runGit(baseCwd, ["rev-parse", "--abbrev-ref", "HEAD"]);
        targetBranch = brRes.ok && brRes.stdout.trim() !== "HEAD" ? brRes.stdout.trim() : null;
      }

      if (applyGitChanges && bundle.git?.isRepo) {
        const applied = await applyGitChangesInWorkspace(targetCwd, bundle.git, warnings);
        patchApplied = applied.patchApplied;
        patchHasRejects = applied.patchHasRejects;
        restoredUntrackedCount = applied.restoredUntrackedCount;
      }
    } finally {
      if (hasTempRef) {
        await runGit(baseCwd, ["update-ref", "-d", tempRef]);
      }
    }
  }

  // Resolve target channel & engine cleanly
  const channels = db.listChannels();
  const enabledChannels = channels.filter((c) => c.enabled);
  const requestedCh = input.channelId ? enabledChannels.find((c) => c.id === input.channelId) : null;
  const matchedEngineCh = enabledChannels.find((c) => c.driver === bundle.thread.engine);
  const defaultCh = db.getDefaultChannel();
  const resolvedChannel = requestedCh ?? matchedEngineCh ?? defaultCh ?? enabledChannels[0] ?? null;

  const targetEngine: ThreadEngine = resolvedChannel?.driver ?? bundle.thread.engine ?? "pi";
  const sameEngine = targetEngine === bundle.thread.engine;
  const targetProvider = sameEngine
    ? (bundle.thread.provider ?? resolvedChannel?.config.defaultProvider ?? null)
    : (resolvedChannel?.config.defaultProvider ?? null);
  const targetModelId = sameEngine
    ? (bundle.thread.modelId ?? resolvedChannel?.config.defaultModelId ?? null)
    : (resolvedChannel?.config.defaultModelId ?? null);

  const finalTitle =
    input.title?.trim() ||
    bundle.thread.title?.trim() ||
    `接力 · ${bundle.source.hostname || "远端会话"}`;

  const created = db.createThread({
    id: newThreadId,
    projectId: project?.id ?? null,
    title: finalTitle,
    cwd: targetCwd,
    worktreePath: targetWorktreePath,
    branch: targetBranch,
    provider: targetProvider,
    modelId: targetModelId,
    thinkingLevel: bundle.thread.thinkingLevel ?? "medium",
    engine: targetEngine,
    channelId: resolvedChannel?.id ?? targetEngine,
    agyMode: resolvedChannel?.config.defaultMode ?? null,
    agyPermission: resolvedChannel?.config.defaultPermission ?? null,
  });

  // Persist transferred message history (without usage so costs are never double-counted)
  let lastAssistantPreview: string | null = null;
  let maxMessageTsMs = 0;
  const restoredMessages: ThreadMessage[] = [];
  for (const entry of bundle.messages) {
    const createdAt = entry.createdAt || new Date().toISOString();
    const parsedTs = Date.parse(createdAt);
    if (Number.isFinite(parsedTs) && parsedTs > maxMessageTsMs) {
      maxMessageTsMs = parsedTs;
    }
    const msg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId: created.id,
      role: entry.role,
      text: entry.text,
      thinking: entry.thinking ?? null,
      toolCalls: Array.isArray(entry.toolCalls) ? entry.toolCalls : [],
      attachments: [],
      usage: null,
      createdAt,
    };
    db.appendMessage(msg);
    restoredMessages.push(msg);
    if (msg.role === "assistant" && msg.text.trim()) {
      lastAssistantPreview = msg.text.trim().slice(0, 140);
    }
  }

  // Append clean handoff divider notice compatible with handoffNotice.ts;
  // clamp timestamp strictly after max transferred message so clock skew across hosts never misorders it.
  const fromLabel = bundle.source.hostname?.trim() || bundle.source.environmentId || "原宿主机";
  const toLabel = input.targetHostname.trim() || "当前宿主机";
  const noticeText = formatHandoffNoticeText({
    kind: "context_handoff",
    fromLabel,
    toLabel,
    carriedHistory: restoredMessages.length > 0,
    freshContext: restoredMessages.length === 0,
  });
  const noticeCreatedAt = new Date(Math.max(Date.now(), maxMessageTsMs + 1)).toISOString();
  db.appendMessage({
    id: crypto.randomUUID(),
    threadId: created.id,
    role: "system",
    text: noticeText,
    thinking: "",
    toolCalls: [],
    attachments: [],
    usage: null,
    createdAt: noticeCreatedAt,
  });

  // Restore todos
  const todos = Array.isArray(bundle.todos) ? bundle.todos : [];
  if (todos.length > 0) {
    db.setTodos(created.id, todos);
  }

  // Build final contextSeed reflecting actual restored workspace state on Target Host
  const gitNoteParts: string[] = [];
  if (worktreeCreated && targetBranch) gitNoteParts.push(`已创建隔离 Worktree 分支 ${targetBranch}`);
  if (commitsFetched) gitNoteParts.push("已同步未推送提交");
  if (patchApplied) gitNoteParts.push("已还原未提交代码改动");
  if (restoredUntrackedCount > 0) gitNoteParts.push(`已还原 ${restoredUntrackedCount} 个新建文件`);
  if (warnings.length > 0) gitNoteParts.push(`提示：${warnings.join("；")}`);
  const gitSummaryNote = gitNoteParts.length > 0 ? gitNoteParts.join("，") : null;

  const finalSeed =
    buildContextSeed(restoredMessages.slice(-40), {
      header: formatCrossHostSeedHeader({
        sourceHostname: fromLabel,
        sourceBranch: targetBranch ?? bundle.source.branch,
        todos,
        gitSummaryNote,
      }),
    }) ?? bundle.contextSeed;

  db.updateThread(created.id, {
    contextSeed: finalSeed,
    ...(lastAssistantPreview ? { latestAssistantPreview: lastAssistantPreview } : {}),
  });

  const refreshed = db.getThreadSummary(created.id) ?? created;
  return {
    thread: refreshed,
    importedMessages: restoredMessages.length,
    importedTodos: todos.length,
    worktreeCreated,
    gitReport: {
      isRepo: targetIsRepo,
      baseMatched,
      commitsFetched,
      appliedHeadSha,
      patchApplied,
      patchHasRejects,
      restoredUntrackedCount,
      warnings,
    },
  };
}
