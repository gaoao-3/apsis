import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { prepareCommandForSpawn } from "../platform.ts";
import type { VcsProviderId, VcsProvidersStoredSettings } from "./VcsProvidersService.ts";

const execFileAsync = promisify(execFile);

export interface ParsedGitRemote {
  readonly rawUrl: string;
  readonly host: string;
  readonly hostWithPort: string;
  readonly repoPath: string; // e.g. "owner/repo" or "group/sub/repo"
  readonly protocol: "https" | "http" | "ssh";
  readonly webBaseUrl: string; // e.g. "https://gitlab.example.com"
}

export interface ResolvedProjectVcs {
  readonly providerId: VcsProviderId;
  readonly remote: ParsedGitRemote;
}

/**
 * 解析常见 Git 远端地址（HTTPS / HTTP / SCP-style SSH / ssh://）：
 * - https://github.com/owner/repo.git
 * - git@github.com:owner/repo.git
 * - ssh://git@git.company.com:2222/group/subgroup/repo.git
 * - http://192.168.1.10:3000/hina/demo.git
 */
export function parseGitRemoteUrl(rawUrl: string): ParsedGitRemote | null {
  const trimmed = rawUrl.trim();
  if (!trimmed) return null;

  // 1. Standard URL: https://, http://, ssh://
  if (/^(https?|ssh):\/\//i.test(trimmed)) {
    try {
      const parsed = new URL(trimmed);
      const protocolRaw = parsed.protocol.replace(/:$/, "").toLowerCase();
      const protocol: "https" | "http" | "ssh" =
        protocolRaw === "http" ? "http" : protocolRaw === "ssh" ? "ssh" : "https";
      const host = parsed.hostname.toLowerCase();
      if (!host) return null;
      const port = parsed.port;
      const hostWithPort = port ? `${host}:${port}` : host;
      const repoPath = parsed.pathname
        .replace(/^\/+/, "")
        .replace(/\/+$/, "")
        .replace(/\.git$/i, "");
      if (!repoPath || !repoPath.includes("/")) return null;
      const webScheme = protocol === "http" ? "http" : "https";
      // For ssh:// with custom SSH port (e.g. :2222), web base omits SSH port unless http/https
      const webAuthority = protocol === "ssh" ? host : hostWithPort;
      return {
        rawUrl: trimmed,
        host,
        hostWithPort,
        repoPath,
        protocol,
        webBaseUrl: `${webScheme}://${webAuthority}`,
      };
    } catch {
      return null;
    }
  }

  // 2. SCP-style SSH: git@github.com:owner/repo.git or user@host:group/sub/repo
  const scpMatch = /^(?:[^@\s]+@)?([A-Za-z0-9.-]+):([^/\s][^:\s]*)$/.exec(trimmed);
  if (scpMatch) {
    const host = scpMatch[1]!.toLowerCase();
    const repoPath = scpMatch[2]!
      .replace(/^\/+/, "")
      .replace(/\/+$/, "")
      .replace(/\.git$/i, "");
    if (!host || !repoPath || !repoPath.includes("/")) return null;
    return {
      rawUrl: trimmed,
      host,
      hostWithPort: host,
      repoPath,
      protocol: "ssh",
      webBaseUrl: `https://${host}`,
    };
  }

  return null;
}

export function normalizeConfiguredHost(raw: string | null | undefined, fallback: string): string {
  const clean = (raw ?? "").trim();
  if (!clean) return fallback.toLowerCase();
  const stripped = clean
    .replace(/^https?:\/\//i, "")
    .replace(/\/.*$/, "")
    .toLowerCase();
  return stripped || fallback.toLowerCase();
}

export function normalizeHostBaseUrl(raw: string | null | undefined, fallbackHost: string): string {
  const clean = (raw ?? "").trim().replace(/\/+$/, "");
  if (!clean) return `https://${fallbackHost}`;
  if (/^https?:\/\//i.test(clean)) return clean;
  return `https://${clean}`;
}

/**
 * 结合远端域名与设置中的 VCS Provider Host/开关，自动路由该仓库归属的提供方。
 */
export function resolveVcsProviderForRemote(
  remote: ParsedGitRemote,
  settings: VcsProvidersStoredSettings,
): VcsProviderId | null {
  const host = remote.host.toLowerCase();
  const hostPort = remote.hostWithPort.toLowerCase();

  const gitlabHost = normalizeConfiguredHost(settings.gitlab.host, "gitlab.com");
  const forgejoHost = normalizeConfiguredHost(settings.forgejo.host, "codeberg.org");

  const matches = (target: string): boolean => {
    const targetNoPort = target.replace(/:\d+$/, "");
    return host === target || hostPort === target || host === targetNoPort;
  };

  if (host === "github.com" || host.endsWith(".github.com")) {
    return settings.github.enabled ? "github" : null;
  }
  if (matches(gitlabHost) || host.includes("gitlab")) {
    return settings.gitlab.enabled ? "gitlab" : null;
  }
  if (matches(forgejoHost) || host.includes("forgejo") || host.includes("gitea") || host === "codeberg.org") {
    return settings.forgejo.enabled ? "forgejo" : null;
  }
  // 兜底：若用户自建无关键字域名，直接精确匹配已配置的 custom host
  if (settings.gitlab.enabled && settings.gitlab.host && matches(gitlabHost)) {
    return "gitlab";
  }
  if (settings.forgejo.enabled && settings.forgejo.host && matches(forgejoHost)) {
    return "forgejo";
  }
  return null;
}

export async function readOriginRemoteUrl(cwd: string): Promise<string | null> {
  try {
    const prepared = prepareCommandForSpawn("git", ["remote", "get-url", "origin"]);
    const { stdout } = await execFileAsync(prepared.command, prepared.args, {
      cwd,
      timeout: 5_000,
      maxBuffer: 64 * 1024,
      encoding: "utf8",
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    });
    const url = String(stdout ?? "").trim();
    return url || null;
  } catch {
    return null;
  }
}
