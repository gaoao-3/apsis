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
