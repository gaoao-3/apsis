import { execFile } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import { prepareCommandForSpawn } from "../platform.ts";
import { parseGitRemoteUrl, resolveVcsProviderForRemote } from "../vcs/remoteUrlParser.ts";
import type { VcsProviderId, VcsProvidersService } from "../vcs/VcsProvidersService.ts";

const execFileAsync = promisify(execFile);

const SHORTHAND_RE = /^[A-Za-z0-9._-]+\/[A-Za-z0-9._-]+$/;
const SCP_SSH_RE = /^([A-Za-z0-9._-]+@)?([A-Za-z0-9.-]+):([^/].+)$/;
const SAFE_FOLDER_RE = /^[A-Za-z0-9._-]+$/;
const SAFE_BRANCH_RE = /^[A-Za-z0-9._/@-]+$/;

const WEB_SUBPATH_MARKERS = new Set([
  "tree",
  "blob",
  "src",
  "raw",
  "issues",
  "pull",
  "pulls",
  "commits",
  "commit",
  "releases",
  "wiki",
  "actions",
  "settings",
  "compare",
  "discussions",
  "branches",
  "tags",
  "graph",
  "network",
  "packages",
]);

export interface NormalizedCloneTarget {
  readonly cloneUrl: string;
  readonly host: string;
  readonly origin: string | null;
  readonly repoPath: string;
  readonly repoSlug: string;
  readonly protocol: "https" | "http" | "ssh";
}

export function normalizeCloneUrlInput(rawInput: string): NormalizedCloneTarget {
  const trimmed = String(rawInput ?? "").trim();
  if (!trimmed) {
    throw new Error("请输入仓库地址（如 owner/repo 或 HTTPS / SSH 链接）");
  }
  if (/[\s\r\n\0]/.test(trimmed)) {
    throw new Error("仓库地址不能包含空格或换行符");
  }
  if (trimmed.startsWith("-")) {
    throw new Error("非法的仓库地址");
  }
  if (/^(file|ext|fd|javascript|data):/i.test(trimmed)) {
    throw new Error("不支持该协议的仓库地址，请使用 HTTPS 或 SSH 链接");
  }

  // 1. GitHub shorthand: owner/repo (optionally strip trailing .git)
  if (!trimmed.includes("://") && !trimmed.includes(":") && SHORTHAND_RE.test(trimmed)) {
    const clean = trimmed.replace(/\.git$/i, "");
    const parts = clean.split("/");
    const repoSlug = parts[1] ?? "";
    if (!repoSlug || repoSlug === "." || repoSlug === "..") {
      throw new Error("非法的仓库名称");
    }
    return {
      cloneUrl: `https://github.com/${clean}.git`,
      host: "github.com",
      origin: "https://github.com",
      repoPath: clean,
      repoSlug,
      protocol: "https",
    };
  }

  // 2. HTTPS / HTTP URL (strip #heading anchors, ?query, GitLab /-/..., GitHub/Forgejo /tree/... /src/...)
  if (/^https?:\/\//i.test(trimmed)) {
    let parsed: URL;
    try {
      parsed = new URL(trimmed);
    } catch {
      throw new Error("无法解析该 HTTP(S) 仓库链接");
    }
    const protocol = parsed.protocol === "http:" ? "http" : "https";
    const host = parsed.hostname.toLowerCase();
    if (!host) throw new Error("仓库链接缺少主机名");

    // Remove fragment & query; split path segments
    let segments = parsed.pathname.split("/").filter(Boolean);
    // GitLab uses "/-/" before merge_requests, issues, blob, tree, etc. — preserves nested subgroups!
    const dashIdx = segments.indexOf("-");
    if (dashIdx >= 2) {
      segments = segments.slice(0, dashIdx);
    } else if (segments.length >= 3 && WEB_SUBPATH_MARKERS.has(segments[2]!.toLowerCase())) {
      // GitHub / Forgejo / Codeberg web links (e.g. /owner/repo/src/branch/main/README.md#heading)
      segments = segments.slice(0, 2);
    }
    if (segments.length < 2) {
      throw new Error("仓库链接需包含 owner/repo 路径");
    }
    if (segments.some((s) => s === "." || s === "..")) {
      throw new Error("仓库路径包含非法片段");
    }

    const rawPath = segments.join("/");
    const repoPath = rawPath.replace(/\.git$/i, "");
    const repoSlug = repoPath.split("/").pop() ?? "";
    if (!repoSlug) throw new Error("无法推断仓库目录名");

    const cloneUrl = `${parsed.origin}/${repoPath}.git`;
    return {
      cloneUrl,
      host,
      origin: parsed.origin,
      repoPath,
      repoSlug,
      protocol,
    };
  }

  // 3. ssh:// URL
  if (/^ssh:\/\//i.test(trimmed)) {
    const withoutFragment = trimmed.split("#")[0]!.split("?")[0]!;
    let parsed: URL;
    try {
      parsed = new URL(withoutFragment);
    } catch {
      throw new Error("无法解析该 SSH 仓库链接");
    }
    const host = parsed.hostname.toLowerCase();
    const segments = parsed.pathname.split("/").filter(Boolean);
    if (!host || segments.length < 2 || segments.some((s) => s === "." || s === "..")) {
      throw new Error("SSH 仓库链接缺少有效的 owner/repo 路径");
    }
    const repoPath = segments.join("/").replace(/\.git$/i, "");
    const repoSlug = repoPath.split("/").pop() ?? "";
    return {
      cloneUrl: withoutFragment,
      host,
      origin: null,
      repoPath,
      repoSlug,
      protocol: "ssh",
    };
  }

  // 4. SCP-style SSH: git@host:owner/repo.git
  const withoutFragment = trimmed.split("#")[0]!.split("?")[0]!;
  const scp = SCP_SSH_RE.exec(withoutFragment);
  if (scp) {
    const host = scp[2]!.toLowerCase();
    const rawPath = scp[3]!.replace(/^\/+/, "");
    const segments = rawPath.split("/").filter(Boolean);
    if (segments.length < 2 || segments.some((s) => s === "." || s === "..")) {
      throw new Error("SSH 仓库地址缺少有效的 owner/repo 路径");
    }
    const repoPath = segments.join("/").replace(/\.git$/i, "");
    const repoSlug = repoPath.split("/").pop() ?? "";
    return {
      cloneUrl: withoutFragment,
      host,
      origin: null,
      repoPath,
      repoSlug,
      protocol: "ssh",
    };
  }

  throw new Error("无法识别的仓库地址，请输入 owner/repo、HTTPS 或 SSH 链接");
}

export function sanitizeCloneFolderName(folderName: string | null | undefined, fallbackSlug: string): string {
  const candidate = (folderName ?? "").trim() || fallbackSlug.trim();
  if (!candidate || candidate === "." || candidate === ".." || candidate.startsWith("-") || !SAFE_FOLDER_RE.test(candidate)) {
    throw new Error("目录名仅支持字母、数字、点、下划线与连字符");
  }
  return candidate;
}

export type CloneExecFn = (
  file: string,
  args: readonly string[],
  opts: { readonly cwd: string; readonly timeout: number; readonly env?: NodeJS.ProcessEnv },
) => Promise<{ readonly stdout: string; readonly stderr: string }>;

const defaultCloneExec: CloneExecFn = async (file, args, opts) => {
  const prepared = prepareCommandForSpawn(file, args);
  const res = await execFileAsync(prepared.command, prepared.args, {
    cwd: opts.cwd,
    timeout: opts.timeout,
    maxBuffer: 2 * 1024 * 1024,
    encoding: "utf8",
    env: opts.env ?? process.env,
    windowsHide: prepared.windowsHide,
    ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
  });
  return { stdout: String(res.stdout ?? ""), stderr: String(res.stderr ?? "") };
};

export interface CloneRepositoryInput {
  readonly repoUrl: string;
  readonly parentDir?: string | null;
  readonly folderName?: string | null;
  readonly branch?: string | null;
  readonly shallow?: boolean;
}

export interface CloneRepositoryResult {
  readonly clonedPath: string;
  readonly repoSlug: string;
  readonly cloneUrl: string;
  readonly providerId: VcsProviderId | null;
  readonly alreadyExisted: boolean;
}

export async function cloneRepositoryIntoWorkspace(
  input: CloneRepositoryInput,
  deps?: {
    readonly vcsProviders?: Pick<VcsProvidersService, "loadSettings" | "getEffectiveToken">;
    readonly exec?: CloneExecFn;
    readonly defaultParentDir?: string;
  },
): Promise<CloneRepositoryResult> {
  const normalized = normalizeCloneUrlInput(input.repoUrl);
  const folder = sanitizeCloneFolderName(input.folderName, normalized.repoSlug);
  const branch = (input.branch ?? "").trim();
  if (branch && (branch.startsWith("-") || !SAFE_BRANCH_RE.test(branch))) {
    throw new Error("非法的分支名");
  }

  const parentDirRaw = (input.parentDir ?? "").trim() || deps?.defaultParentDir || os.homedir();
  const parentDir = path.resolve(parentDirRaw);
  if (!fs.existsSync(parentDir)) {
    throw new Error(`父目录不存在：${parentDir}`);
  }
  const parentStat = fs.statSync(parentDir);
  if (!parentStat.isDirectory()) {
    throw new Error(`父路径不是目录：${parentDir}`);
  }

  const targetDir = path.resolve(parentDir, folder);
  if (path.dirname(targetDir) !== parentDir) {
    throw new Error("目标路径越界，请检查目录名称");
  }

  let providerId: VcsProviderId | null = null;
  let authHeader: string | null = null;
  let secretToScrub: string | null = null;

  if (deps?.vcsProviders) {
    const parsedRemote = parseGitRemoteUrl(normalized.cloneUrl);
    if (parsedRemote) {
      providerId = resolveVcsProviderForRemote(parsedRemote, deps.vcsProviders.loadSettings());
      if (providerId && normalized.origin && normalized.protocol === "https") {
        const token = deps.vcsProviders.getEffectiveToken(providerId)?.trim();
        if (token) {
          const user = providerId === "gitlab" ? "oauth2" : "x-access-token";
          const b64 = Buffer.from(`${user}:${token}`, "utf8").toString("base64");
          authHeader = `Authorization: Basic ${b64}`;
          secretToScrub = b64;
        }
      }
    }
  }

  if (fs.existsSync(targetDir)) {
    if (fs.existsSync(path.join(targetDir, ".git"))) {
      return {
        clonedPath: targetDir,
        repoSlug: folder,
        cloneUrl: normalized.cloneUrl,
        providerId,
        alreadyExisted: true,
      };
    }
    const existingEntries = fs.readdirSync(targetDir);
    if (existingEntries.length > 0) {
      throw new Error(`目标目录已存在且非空：${targetDir}`);
    }
  }

  const args: string[] = [];
  if (authHeader && normalized.origin) {
    args.push("-c", `http.${normalized.origin}/.extraHeader=${authHeader}`);
  }
  args.push("clone");
  if (input.shallow) {
    args.push("--depth", "1");
  }
  if (branch) {
    args.push("--branch", branch);
  }
  args.push("--", normalized.cloneUrl, targetDir);

  const execFn = deps?.exec ?? defaultCloneExec;
  try {
    await execFn("git", args, {
      cwd: parentDir,
      timeout: 120_000,
      env: { ...process.env, GIT_TERMINAL_PROMPT: "0" },
    });
  } catch (err) {
    const rawMsg =
      err && typeof err === "object" && "stderr" in err && String((err as { stderr?: unknown }).stderr ?? "").trim()
        ? String((err as { stderr?: unknown }).stderr)
        : err instanceof Error
          ? err.message
          : String(err);
    let safeMsg = rawMsg.trim();
    if (secretToScrub) {
      safeMsg = safeMsg.split(secretToScrub).join("***");
    }
    safeMsg = safeMsg.replace(/Basic\s+[A-Za-z0-9+/=]+/gi, "Basic ***");
    throw new Error(safeMsg.slice(0, 320) || "git clone 执行失败");
  }

  return {
    clonedPath: targetDir,
    repoSlug: folder,
    cloneUrl: normalized.cloneUrl,
    providerId,
    alreadyExisted: false,
  };
}
