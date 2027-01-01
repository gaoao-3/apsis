import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { ProjectRecord } from "../types.ts";

export interface HubProjectMatch {
  readonly projectId: string | null;
  readonly worktreePath: string | null;
}

/**
 * Decode a `file://...` workspace URI or plain filesystem path into a normalized POSIX/OS path.
 */
export function decodeWorkspaceUri(raw: string | null | undefined): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  let decoded = trimmed;
  if (trimmed.startsWith("file://")) {
    try {
      decoded = decodeURIComponent(trimmed.slice("file://".length));
    } catch {
      decoded = trimmed.slice("file://".length);
    }
  }
  if (!decoded) return null;
  return normalizePath(decoded);
}

function normalizePath(p: string): string {
  const resolved = path.resolve(p);
  return resolved.length > 1 && resolved.endsWith(path.sep) ? resolved.slice(0, -1) : resolved;
}

function tryRealpath(p: string): string {
  const normalized = normalizePath(p);
  try {
    return normalizePath(fs.realpathSync(normalized));
  } catch {
    return normalized;
  }
}

function isSameOrInside(candidate: string, base: string): boolean {
  if (candidate === base) return true;
  const prefix = base.endsWith(path.sep) ? base : `${base}${path.sep}`;
  return candidate.startsWith(prefix);
}

/**
 * Returns true if `rawPath` points to an ephemeral temporary directory (`/tmp`, `/var/tmp`, `os.tmpdir()`)
 * that should NOT be auto-promoted from Hub summary stream into Apsis's sidebar.
 */
export function isEphemeralHubSyncPath(
  rawPath: string | null | undefined,
  tmpDir: string = os.tmpdir(),
): boolean {
  const decoded = decodeWorkspaceUri(rawPath);
  if (!decoded) return false;
  const ephemeralRoots = new Set<string>([
    "/tmp",
    "/var/tmp",
    "/private/tmp",
    "/private/var/tmp",
  ]);
  const resolvedTmp = normalizePath(tmpDir);
  if (resolvedTmp) ephemeralRoots.add(resolvedTmp);
  const realTmp = tryRealpath(tmpDir);
  if (realTmp) ephemeralRoots.add(realTmp);

  const realDecoded = tryRealpath(decoded);
  for (const root of ephemeralRoots) {
    if (isSameOrInside(decoded, root) || isSameOrInside(realDecoded, root)) {
      return true;
    }
  }
  return false;
}

/**
 * Returns true if `rawPath` is an Antigravity ephemeral `run_workflow` or `swarm` worktree path
 * (e.g. `~/.gemini/antigravity-cli/worktrees/<convId>/workflow-self-<hash>` or `.../swarm-<name>`).
 * Unlike user worktrees, these are destroyed when the workflow/swarm agent exits and must
 * never be promoted to standalone sidebar threads even if their linked `.git` points
 * to a registered project.
 */
export function isEphemeralWorkflowWorktreePath(rawPath: string | null | undefined): boolean {
  const decoded = decodeWorkspaceUri(rawPath);
  if (!decoded) return false;
  const posix = decoded.replace(/\\/g, "/");
  return /\/\.gemini\/antigravity(?:-cli|-ide)?\/worktrees\/[^/]+\/(?:workflow|swarm)-[^/]+(?:\/|$)/i.test(posix);
}

function asRecord(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asNonEmptyStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

/**
 * Returns true if a Hub conversation summary or `GetConversationMetadata` payload
 * represents a hidden child conversation (such as a `run_workflow` agent or subagent)
 * that Antigravity hides from the conversation list and Apsis must NOT promote into a
 * standalone sidebar thread.
 */
export function isHiddenHubChildConversation(
  cascadeId: string,
  payload: unknown,
): boolean {
  const obj = asRecord(payload);
  if (!obj) return false;

  const tm = asRecord(obj.trajectoryMetadata);
  const sources = tm ? [obj, tm] : [obj];
  const normCascade = cascadeId.trim().toLowerCase();

  for (const src of sources) {
    if (asNonEmptyStr(src.parentConversationId)) return true;
    if (asRecord(src.subagentSpec)) return true;
    if (src.hideFromConversationList === true) return true;

    const sourceStr = asNonEmptyStr(src.source)?.toUpperCase();
    if (
      sourceStr &&
      (sourceStr.includes("SUBAGENT") || sourceStr.includes("WORKFLOW") || sourceStr.includes("SWARM"))
    ) {
      return true;
    }

    const rootCid = asNonEmptyStr(src.rootConversationId);
    if (rootCid && normCascade && rootCid.toLowerCase() !== normCascade) {
      return true;
    }

    const sm = asRecord(src.sourceMetadata);
    if (sm) {
      if (sm.hideFromConversationList === true) return true;
      const toolMeta = asRecord(sm.tool);
      const toolParentCid = asNonEmptyStr(toolMeta?.conversationId);
      if (toolParentCid && normCascade && toolParentCid.toLowerCase() !== normCascade) {
        return true;
      }
    }
  }

  return false;
}

/**
 * If `cwd` is inside a linked git worktree (where `.git` is a regular file containing
 * `gitdir: /path/to/main/.git/worktrees/<name>`), return the main repository root directory.
 * Returns null for normal repos or non-git directories.
 */
export function resolveGitMainRepoFromWorktree(cwd: string): string | null {
  let cursor = normalizePath(cwd);
  for (let depth = 0; depth < 6; depth += 1) {
    const dotGit = path.join(cursor, ".git");
    try {
      const st = fs.lstatSync(dotGit);
      if (st.isDirectory()) {
        // Normal primary git repository, not a linked worktree.
        return null;
      }
      if (st.isFile()) {
        const content = fs.readFileSync(dotGit, "utf8");
        const match = /^gitdir:\s*(.+)$/m.exec(content);
        if (!match?.[1]) return null;
        const gitDir = normalizePath(path.resolve(cursor, match[1].trim()));
        // Prefer `.git/worktrees/<name>/commondir` if present.
        const commonDirFile = path.join(gitDir, "commondir");
        if (fs.existsSync(commonDirFile)) {
          const relCommon = fs.readFileSync(commonDirFile, "utf8").trim();
          if (relCommon) {
            const commonGitDir = normalizePath(path.resolve(gitDir, relCommon));
            if (path.basename(commonGitDir) === ".git") {
              return normalizePath(path.dirname(commonGitDir));
            }
          }
        }
        // Fallback: parse `<repo>/.git/worktrees/<name>` structure directly.
        const wtMarker = `${path.sep}.git${path.sep}worktrees${path.sep}`;
        const idx = gitDir.indexOf(wtMarker);
        if (idx > 0) {
          return normalizePath(gitDir.slice(0, idx));
        }
        return null;
      }
    } catch {
      // `.git` does not exist at this level; walk up.
    }
    const parent = normalizePath(path.dirname(cursor));
    if (parent === cursor) break;
    cursor = parent;
  }
  return null;
}

/**
 * Resolve which registered Apsis project a Hub workspace `rawCwd` belongs to.
 *
 * Precedence:
 * 1. Exact project `rootPath` match.
 * 2. Linked git worktree whose main repo matches a registered project (checked BEFORE
 *    prefix matching so worktrees living under `~/.keycode/worktrees` or
 *    `~/.gemini/antigravity-cli/worktrees` match the real repo instead of a `$HOME` project).
 * 3. Longest-prefix subdirectory of a registered project (excluding hidden dot-directories
 *    directly under `$HOME` from matching a `$HOME` project).
 */
export function resolveProjectMatchForHubCwd(
  projects: readonly ProjectRecord[],
  rawCwd: string | null | undefined,
  options: {
    readonly resolveWorktreeMainRepo?: (cwd: string) => string | null;
    readonly homeDir?: string;
  } = {},
): HubProjectMatch {
  const decoded = decodeWorkspaceUri(rawCwd);
  if (!decoded || projects.length === 0) {
    return { projectId: null, worktreePath: null };
  }

  const normalizedCwd = tryRealpath(decoded);
  const homeDir = tryRealpath(options.homeDir ?? os.homedir());
  const normalizedProjects = projects
    .filter((p) => Boolean(p.rootPath && p.rootPath.trim()))
    .map((p) => ({
      project: p,
      root: tryRealpath(p.rootPath),
    }));

  // 1. Exact project root match.
  const exact = normalizedProjects.find((p) => p.root === normalizedCwd);
  if (exact) {
    return { projectId: exact.project.id, worktreePath: null };
  }

  // 2. Linked git worktree -> resolve main repository and match against projects.
  const resolveWorktree = options.resolveWorktreeMainRepo ?? resolveGitMainRepoFromWorktree;
  const mainRepoRaw = resolveWorktree(normalizedCwd);
  if (mainRepoRaw) {
    const mainRepo = tryRealpath(mainRepoRaw);
    const worktreeOwner = normalizedProjects
      .filter((p) => isSameOrInside(mainRepo, p.root) && !(p.root === homeDir && mainRepo !== homeDir))
      .sort((a, b) => b.root.length - a.root.length)[0];
    if (worktreeOwner) {
      return {
        projectId: worktreeOwner.project.id,
        worktreePath: mainRepo !== normalizedCwd ? normalizedCwd : null,
      };
    }
  }

  // 3. Longest-prefix subdirectory match (avoid matching hidden dot-dirs under $HOME to $HOME project).
  const prefixMatch = normalizedProjects
    .filter((p) => {
      if (!isSameOrInside(normalizedCwd, p.root)) return false;
      if (p.root === homeDir && normalizedCwd !== homeDir) {
        const rel = path.relative(homeDir, normalizedCwd);
        const firstSeg = rel.split(path.sep)[0] ?? "";
        if (firstSeg.startsWith(".")) return false;
      }
      return true;
    })
    .sort((a, b) => b.root.length - a.root.length)[0];

  if (prefixMatch) {
    return { projectId: prefixMatch.project.id, worktreePath: null };
  }

  return { projectId: null, worktreePath: null };
}
