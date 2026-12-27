import { execFile, spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { promisify } from "node:util";
import { prepareCommandForSpawn } from "./platform.ts";

const execFileAsync = promisify(execFile);

export const DEFAULT_GITHUB_REPO = "gaoao-3/apsis";

export interface GitHubReleaseSummary {
  readonly tagName: string;
  readonly version: string;
  readonly name: string;
  readonly notes: string;
  readonly htmlUrl: string;
  readonly publishedAt: string | null;
  readonly apkUrl: string | null;
  readonly apkSizeBytes: number;
}

export interface DaemonUpdateStatus {
  readonly currentVersion: string;
  readonly gitBranch: string | null;
  readonly gitCommit: string | null;
  readonly workingTreeClean: boolean;
  readonly latestVersion: string | null;
  readonly latestTag: string | null;
  readonly releaseUrl: string | null;
  readonly releaseNotes: string | null;
  readonly updateAvailable: boolean;
  readonly canSelfUpdate: boolean;
  readonly reason: string | null;
  readonly checkedAt: string;
}

export interface DaemonUpdateApplyResult {
  readonly ok: boolean;
  readonly updated: boolean;
  readonly previousCommit: string | null;
  readonly currentCommit: string | null;
  readonly restarting: boolean;
  readonly message: string;
}

export interface ParsedVersion {
  readonly major: number;
  readonly minor: number;
  readonly patch: number;
  readonly suffixName: string | null;
  readonly suffixNum: number | null;
}

export function normalizeVersion(raw: string): string {
  return raw.trim().replace(/^v/i, "");
}

export function parseVersion(raw: string): ParsedVersion | null {
  const clean = normalizeVersion(raw);
  const match = /^(\d+)\.(\d+)\.(\d+)(?:-([a-zA-Z]+)(\d+)?)?/.exec(clean);
  if (!match) return null;
  return {
    major: Number(match[1]),
    minor: Number(match[2]),
    patch: Number(match[3]),
    suffixName: match[4]?.toLowerCase() ?? null,
    suffixNum: match[5] ? Number(match[5]) : null,
  };
}

/**
 * 比较语义化版本（支持 -fluidN 等后缀）：
 * - 主版本/次版本/修订号优先比较；
 * - 同主次修订号时，带后缀（如 0.9.26-fluid2）按后缀号递增，纯正式版视作高于普通预发布，
 *   但若两者后缀名相同则按数字比较。
 */
export function compareVersions(aRaw: string, bRaw: string): number {
  const a = parseVersion(aRaw);
  const b = parseVersion(bRaw);
  if (!a || !b) return normalizeVersion(aRaw).localeCompare(normalizeVersion(bRaw));
  if (a.major !== b.major) return a.major - b.major;
  if (a.minor !== b.minor) return a.minor - b.minor;
  if (a.patch !== b.patch) return a.patch - b.patch;
  if (a.suffixName === b.suffixName) {
    return (a.suffixNum ?? 0) - (b.suffixNum ?? 0);
  }
  if (!a.suffixName && b.suffixName) return 1;
  if (a.suffixName && !b.suffixName) return -1;
  return (a.suffixName ?? "").localeCompare(b.suffixName ?? "");
}

export function isNewerVersion(candidate: string, current: string): boolean {
  return compareVersions(candidate, current) > 0;
}

export function parseGitHubReleaseJson(raw: unknown): GitHubReleaseSummary | null {
  if (!raw || typeof raw !== "object") return null;
  const obj = raw as Record<string, unknown>;
  const tagName = typeof obj.tag_name === "string" ? obj.tag_name.trim() : "";
  if (!tagName) return null;
  const assets = Array.isArray(obj.assets) ? (obj.assets as Record<string, unknown>[]) : [];
  const apkAsset = assets.find((a) => {
    const name = typeof a.name === "string" ? a.name.toLowerCase() : "";
    return name.endsWith(".apk");
  });
  return {
    tagName,
    version: normalizeVersion(tagName),
    name: typeof obj.name === "string" && obj.name.trim() ? obj.name.trim() : tagName,
    notes: typeof obj.body === "string" ? obj.body.trim() : "",
    htmlUrl: typeof obj.html_url === "string" ? obj.html_url : "",
    publishedAt: typeof obj.published_at === "string" ? obj.published_at : null,
    apkUrl: typeof apkAsset?.browser_download_url === "string" ? apkAsset.browser_download_url : null,
    apkSizeBytes: typeof apkAsset?.size === "number" ? apkAsset.size : 0,
  };
}

async function runGit(cwd: string, args: string[], timeoutMs = 15_000): Promise<string> {
  const { stdout } = await execFileAsync("git", args, { cwd, timeout: timeoutMs });
  return stdout.trim();
}

export function resolveRepoRoot(fromDir: string = process.cwd()): string {
  let cursor = path.resolve(fromDir);
  for (let i = 0; i < 4; i++) {
    if (fs.existsSync(path.join(cursor, ".git"))) return cursor;
    const parent = path.dirname(cursor);
    if (parent === cursor) break;
    cursor = parent;
  }
  return path.resolve(fromDir);
}

async function detectLocalVersion(repoRoot: string): Promise<{
  version: string;
  branch: string | null;
  commit: string | null;
  clean: boolean;
  isGitRepo: boolean;
}> {
  const isGitRepo = fs.existsSync(path.join(repoRoot, ".git"));
  let branch: string | null = null;
  let commit: string | null = null;
  let clean = false;
  let tagVersion: string | null = null;

  if (isGitRepo) {
    branch = await runGit(repoRoot, ["rev-parse", "--abbrev-ref", "HEAD"]).catch(() => null);
    commit = await runGit(repoRoot, ["rev-parse", "--short", "HEAD"]).catch(() => null);
    const status = await runGit(repoRoot, ["status", "--porcelain"]).catch(() => null);
    clean = status !== null && status.length === 0;
    const tag = await runGit(repoRoot, ["describe", "--tags", "--abbrev=0"]).catch(() => null);
    if (tag) tagVersion = normalizeVersion(tag);
  }

  let pkgVersion = "0.0.0";
  const pkgPath = path.join(repoRoot, "daemon", "package.json");
  if (fs.existsSync(pkgPath)) {
    try {
      const parsed = JSON.parse(fs.readFileSync(pkgPath, "utf8")) as { version?: string };
      if (parsed.version) pkgVersion = normalizeVersion(parsed.version);
    } catch {
      // ignore malformed package.json
    }
  }

  return {
    version: tagVersion ?? pkgVersion,
    branch,
    commit,
    clean,
    isGitRepo,
  };
}

export async function fetchLatestGitHubRelease(
  repo: string = process.env.APSIS_UPDATE_REPO?.trim() || process.env.KEYCODE_UPDATE_REPO?.trim() || DEFAULT_GITHUB_REPO,
): Promise<GitHubReleaseSummary | null> {
  const url = `https://api.github.com/repos/${repo}/releases/latest`;
  const resp = await fetch(url, {
    headers: {
      Accept: "application/vnd.github+json",
      "User-Agent": "apsis-daemon-updater",
    },
    signal: AbortSignal.timeout(12_000),
  });
  if (resp.status === 404) return null;
  if (!resp.ok) {
    throw new Error(`GitHub API HTTP ${resp.status}`);
  }
  const data = await resp.json();
  return parseGitHubReleaseJson(data);
}

export async function checkDaemonUpdate(repoRoot: string = resolveRepoRoot()): Promise<DaemonUpdateStatus> {
  const local = await detectLocalVersion(repoRoot);
  const checkedAt = new Date().toISOString();

  let release: GitHubReleaseSummary | null = null;
  let fetchError: string | null = null;
  try {
    release = await fetchLatestGitHubRelease();
  } catch (err) {
    fetchError = err instanceof Error ? err.message : String(err);
  }

  const updateAvailable = release ? isNewerVersion(release.version, local.version) : false;
  const canSelfUpdate = local.isGitRepo && local.clean;
  const reason = fetchError
    ? `检查 GitHub Release 失败：${fetchError}`
    : !local.isGitRepo
      ? "当前运行目录不是 Git 仓库，不支持自动拉取更新"
      : !local.clean
        ? "宿主机工作区存在未提交改动，为避免覆盖本地代码已禁用自动拉取"
        : null;

  return {
    currentVersion: local.version,
    gitBranch: local.branch,
    gitCommit: local.commit,
    workingTreeClean: local.clean,
    latestVersion: release?.version ?? null,
    latestTag: release?.tagName ?? null,
    releaseUrl: release?.htmlUrl ?? null,
    releaseNotes: release?.notes ?? null,
    updateAvailable,
    canSelfUpdate,
    reason,
    checkedAt,
  };
}

export async function applyDaemonUpdate(repoRoot: string = resolveRepoRoot()): Promise<DaemonUpdateApplyResult> {
  const local = await detectLocalVersion(repoRoot);
  if (!local.isGitRepo) {
    return {
      ok: false,
      updated: false,
      previousCommit: null,
      currentCommit: null,
      restarting: false,
      message: "当前目录不是 Git 仓库，无法执行自更新。",
    };
  }
  if (!local.clean) {
    return {
      ok: false,
      updated: false,
      previousCommit: local.commit,
      currentCommit: local.commit,
      restarting: false,
      message: "宿主机工作区有未提交改动，请先提交或清理后再更新。",
    };
  }

  const pnpmLockPath = path.join(repoRoot, "daemon", "pnpm-lock.yaml");
  const npmLockPath = path.join(repoRoot, "daemon", "package-lock.json");
  const lockPath = fs.existsSync(pnpmLockPath) ? pnpmLockPath : npmLockPath;
  const beforeLock = fs.existsSync(lockPath) ? fs.readFileSync(lockPath, "utf8") : "";

  await runGit(repoRoot, ["fetch", "origin", "--tags", "--prune"], 30_000);
  await runGit(repoRoot, ["pull", "--ff-only"], 30_000);
  const afterCommit = await runGit(repoRoot, ["rev-parse", "--short", "HEAD"]).catch(() => local.commit);
  const updated = afterCommit !== local.commit;

  const afterLock = fs.existsSync(lockPath) ? fs.readFileSync(lockPath, "utf8") : "";

  if (updated && beforeLock !== afterLock) {
    if (lockPath === pnpmLockPath) {
      const prepared = prepareCommandForSpawn("pnpm", ["install", "--frozen-lockfile"]);
      await execFileAsync(prepared.command, prepared.args, {
        cwd: path.join(repoRoot, "daemon"),
        timeout: 120_000,
        windowsHide: prepared.windowsHide,
        ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
      });
    } else {
      const prepared = prepareCommandForSpawn("npm", ["install", "--omit=dev"]);
      await execFileAsync(prepared.command, prepared.args, {
        cwd: path.join(repoRoot, "daemon"),
        timeout: 120_000,
        windowsHide: prepared.windowsHide,
        ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
      });
    }
  }

  let restarting = false;
  if (updated && process.platform === "linux") {
    restarting = true;
    const child = spawn(
      "sh",
      ["-c", "sleep 0.8 && if systemctl --user is-active --quiet apsis; then systemctl --user restart apsis; else systemctl --user restart keycode; fi"],
      {
        detached: true,
        stdio: "ignore",
      },
    );
    child.unref();
  }

  return {
    ok: true,
    updated,
    previousCommit: local.commit,
    currentCommit: afterCommit,
    restarting,
    message: updated
      ? restarting
        ? `已更新到 ${afterCommit}，守护进程将在 1 秒后自动重启。`
        : `已更新到 ${afterCommit}，请手动重启守护进程。`
      : `当前已是最新提交（${afterCommit ?? "unknown"}），无需重启。`,
  };
}
