import { execFile } from "node:child_process";
import os from "node:os";
import { promisify } from "node:util";
import type { KeyCodeDatabase } from "../db.ts";
import { prepareCommandForSpawn } from "../platform.ts";

const execFileAsync = promisify(execFile);

export const VCS_PROVIDERS_META_KEY = "vcs_providers_settings_v1";

export type VcsProviderId = "github" | "gitlab" | "forgejo";

export interface VcsProviderConfig {
  readonly enabled: boolean;
  readonly host: string | null;
  readonly token: string | null;
}

export type VcsProvidersStoredSettings = Record<VcsProviderId, VcsProviderConfig>;

export interface VcsProviderStatus {
  readonly id: VcsProviderId;
  readonly name: string;
  readonly cliName: string;
  readonly enabled: boolean;
  readonly installed: boolean;
  readonly version: string | null;
  readonly authenticated: boolean;
  readonly account: string | null;
  readonly statusMessage: string;
  readonly installHint: string;
  readonly host: string | null;
  readonly defaultHost: string;
  readonly supportsHost: boolean;
  readonly hasToken: boolean;
  readonly tokenPreview: string | null;
  readonly authSource: "token" | "cli" | "none";
}

export interface VcsProvidersResponse {
  readonly providers: readonly VcsProviderStatus[];
  readonly fetchedAt: string;
}

export type VcsExecFn = (
  file: string,
  args: readonly string[],
  options: { cwd: string; timeout?: number; env?: NodeJS.ProcessEnv },
) => Promise<{ stdout: string; stderr: string }>;

const defaultExec: VcsExecFn = async (file, args, options) => {
  const prepared = prepareCommandForSpawn(file, args);
  const { stdout, stderr } = await execFileAsync(prepared.command, prepared.args, {
    cwd: options.cwd,
    timeout: options.timeout ?? 8_000,
    maxBuffer: 512 * 1024,
    encoding: "utf8",
    windowsHide: prepared.windowsHide,
    ...(options.env ? { env: options.env } : {}),
    ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
  });
  return { stdout: String(stdout ?? ""), stderr: String(stderr ?? "") };
};

interface ProviderMeta {
  readonly id: VcsProviderId;
  readonly name: string;
  readonly cliName: string;
  readonly defaultEnabled: boolean;
  readonly defaultHost: string;
  readonly supportsHost: boolean;
  readonly installHint: string;
}

const PROVIDER_METAS: readonly ProviderMeta[] = [
  {
    id: "github",
    name: "GitHub",
    cliName: "gh",
    defaultEnabled: true,
    defaultHost: "github.com",
    supportsHost: false,
    installHint: "请安装 GitHub CLI（gh）并运行 `gh auth login`，或在设置中填入 GitHub Token。",
  },
  {
    id: "gitlab",
    name: "GitLab",
    cliName: "glab",
    defaultEnabled: false,
    defaultHost: "gitlab.com",
    supportsHost: true,
    installHint: "请从 https://gitlab.com/gitlab-org/cli 安装 `glab` CLI 并运行 `glab auth login`，或配置 Host 与 Token。",
  },
  {
    id: "forgejo",
    name: "Forgejo / Gitea",
    cliName: "fj",
    defaultEnabled: false,
    defaultHost: "codeberg.org",
    supportsHost: true,
    installHint: "请安装 `fj`（forgejo-cli）或直接配置自建服务器地址与访问令牌。",
  },
];

const PROVIDER_IDS = new Set<string>(PROVIDER_METAS.map((m) => m.id));

export function isVcsProviderId(raw: string): raw is VcsProviderId {
  return PROVIDER_IDS.has(raw);
}

function defaultSettings(): VcsProvidersStoredSettings {
  return {
    github: { enabled: true, host: null, token: null },
    gitlab: { enabled: false, host: null, token: null },
    forgejo: { enabled: false, host: null, token: null },
  };
}

function cleanOptionalString(raw: unknown, maxLen: number): string | null {
  if (typeof raw !== "string") return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  return trimmed.slice(0, maxLen);
}

export function maskSecretToken(token: string | null): string | null {
  if (!token) return null;
  const t = token.trim();
  if (!t) return null;
  if (t.length <= 8) return "••••";
  return `${t.slice(0, 4)}••••${t.slice(-4)}`;
}

function parseFirstLine(text: string): string | null {
  const line = text
    .split(/\r?\n/)
    .map((s) => s.trim())
    .find(Boolean);
  return line ? line.slice(0, 80) : null;
}

function parseAuthAccount(id: VcsProviderId, combined: string): string | null {
  if (id === "github") {
    const m =
      /Logged in to\s+\S+\s+account\s+([^\s(]+)/i.exec(combined) ??
      /as\s+([A-Za-z0-9._-]+)/i.exec(combined);
    return m?.[1]?.trim() || null;
  }
  if (id === "gitlab") {
    const m =
      /Logged in to\s+\S+\s+as\s+([^\s(]+)/i.exec(combined) ??
      /account\s+([^\s(]+)/i.exec(combined);
    return m?.[1]?.trim() || null;
  }
  return null;
}

export class VcsProvidersService {
  private readonly db: KeyCodeDatabase;
  private readonly exec: VcsExecFn;

  constructor(db: KeyCodeDatabase, exec: VcsExecFn = defaultExec) {
    this.db = db;
    this.exec = exec;
  }

  loadSettings(): VcsProvidersStoredSettings {
    const base = defaultSettings();
    const raw = this.db.getMeta(VCS_PROVIDERS_META_KEY);
    if (!raw) return base;
    try {
      const parsed = JSON.parse(raw) as Partial<Record<VcsProviderId, Partial<VcsProviderConfig>>>;
      for (const meta of PROVIDER_METAS) {
        const entry = parsed?.[meta.id];
        if (!entry || typeof entry !== "object") continue;
        base[meta.id] = {
          enabled: typeof entry.enabled === "boolean" ? entry.enabled : meta.defaultEnabled,
          host: meta.supportsHost ? cleanOptionalString(entry.host, 200) : null,
          token: cleanOptionalString(entry.token, 512),
        };
      }
    } catch {
      // Fall back to defaults on corrupted meta JSON.
    }
    return base;
  }

  saveSettings(next: VcsProvidersStoredSettings): void {
    this.db.setMeta(VCS_PROVIDERS_META_KEY, JSON.stringify(next));
  }

  getEffectiveToken(id: VcsProviderId): string | null {
    return this.loadSettings()[id].token;
  }

  getEffectiveHost(id: VcsProviderId): string | null {
    return this.loadSettings()[id].host;
  }

  async updateProvider(
    id: VcsProviderId,
    patch: {
      readonly enabled?: boolean;
      readonly host?: string | null;
      readonly token?: string | null;
      readonly clearToken?: boolean;
    },
  ): Promise<VcsProvidersResponse> {
    const meta = PROVIDER_METAS.find((m) => m.id === id);
    if (!meta) throw new Error(`未知的版本控制提供方：${id}`);

    const settings = this.loadSettings();
    const cur = settings[id];
    const nextToken = patch.clearToken
      ? null
      : typeof patch.token === "string" && patch.token.trim().length > 0
        ? patch.token.trim().slice(0, 512)
        : cur.token;
    const nextHost = meta.supportsHost
      ? patch.host !== undefined
        ? cleanOptionalString(patch.host, 200)
        : cur.host
      : null;

    settings[id] = {
      enabled: typeof patch.enabled === "boolean" ? patch.enabled : cur.enabled,
      host: nextHost,
      token: nextToken,
    };
    this.saveSettings(settings);
    return this.listProviders();
  }

  async listProviders(): Promise<VcsProvidersResponse> {
    const settings = this.loadSettings();
    const providers = await Promise.all(
      PROVIDER_METAS.map((meta) => this.detectProvider(meta, settings[meta.id])),
    );
    return {
      providers,
      fetchedAt: new Date().toISOString(),
    };
  }

  private async detectProvider(
    meta: ProviderMeta,
    cfg: VcsProviderConfig,
  ): Promise<VcsProviderStatus> {
    const cwd = os.homedir();
    let installed = false;
    let version: string | null = null;

    try {
      const out = await this.exec(meta.cliName, ["--version"], { cwd, timeout: 5_000 });
      installed = true;
      version = parseFirstLine(out.stdout || out.stderr);
    } catch {
      installed = false;
      version = null;
    }

    const hasToken = Boolean(cfg.token);
    const tokenPreview = maskSecretToken(cfg.token);

    if (meta.id === "github") {
      if (hasToken) {
        let account: string | null = null;
        if (installed) {
          try {
            const auth = await this.exec("gh", ["auth", "status"], {
              cwd,
              timeout: 6_000,
              env: { ...process.env, GH_TOKEN: cfg.token! },
            });
            account = parseAuthAccount("github", `${auth.stdout}\n${auth.stderr}`);
          } catch (err) {
            const out = err as { stdout?: unknown; stderr?: unknown };
            account = parseAuthAccount("github", `${String(out?.stdout ?? "")}\n${String(out?.stderr ?? "")}`);
          }
        }
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed,
          version,
          authenticated: true,
          account,
          statusMessage: account
            ? `已认证为 ${account} · 使用设置中保存的令牌（优先于 GH_TOKEN 与 gh 登录态）`
            : "已保存令牌（优先于 GH_TOKEN 与 gh 登录态）",
          installHint: meta.installHint,
          host: null,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: true,
          tokenPreview,
          authSource: "token",
        };
      }

      if (!installed) {
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed: false,
          version: null,
          authenticated: false,
          account: null,
          statusMessage: `此服务器上不可用：${meta.installHint}`,
          installHint: meta.installHint,
          host: null,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: false,
          tokenPreview: null,
          authSource: "none",
        };
      }

      try {
        const auth = await this.exec("gh", ["auth", "status"], { cwd, timeout: 6_000 });
        const combined = `${auth.stdout}\n${auth.stderr}`;
        const account = parseAuthAccount("github", combined);
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed: true,
          version,
          authenticated: true,
          account,
          statusMessage: account ? `已认证为 ${account}（通过 gh 登录）` : "已通过 gh CLI 认证",
          installHint: meta.installHint,
          host: null,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: false,
          tokenPreview: null,
          authSource: "cli",
        };
      } catch (err) {
        const out = err as { stdout?: unknown; stderr?: unknown };
        const combined = `${String(out?.stdout ?? "")}\n${String(out?.stderr ?? "")}`;
        const isLoggedIn = /logged in to/i.test(combined);
        const account = isLoggedIn ? parseAuthAccount("github", combined) : null;
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed: true,
          version,
          authenticated: isLoggedIn,
          account,
          statusMessage: isLoggedIn
            ? account
              ? `已认证为 ${account}（通过 gh 登录）`
              : "已通过 gh CLI 认证"
            : "gh 已安装，但尚未登录；请运行 `gh auth login` 或在此处添加 Token。",
          installHint: meta.installHint,
          host: null,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: false,
          tokenPreview: null,
          authSource: isLoggedIn ? "cli" : "none",
        };
      }
    }

    if (meta.id === "gitlab") {
      if (hasToken) {
        const hostLabel = cfg.host || meta.defaultHost;
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed,
          version,
          authenticated: true,
          account: null,
          statusMessage: `已保存令牌 · 目标 ${hostLabel}`,
          installHint: meta.installHint,
          host: cfg.host,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: true,
          tokenPreview,
          authSource: "token",
        };
      }
      if (!installed) {
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed: false,
          version: null,
          authenticated: false,
          account: null,
          statusMessage: `此服务器上不可用：${meta.installHint}`,
          installHint: meta.installHint,
          host: cfg.host,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: false,
          tokenPreview: null,
          authSource: "none",
        };
      }
      try {
        const auth = await this.exec("glab", ["auth", "status"], { cwd, timeout: 6_000 });
        const account = parseAuthAccount("gitlab", `${auth.stdout}\n${auth.stderr}`);
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed: true,
          version,
          authenticated: true,
          account,
          statusMessage: account ? `已认证为 ${account}（通过 glab 登录）` : "已通过 glab CLI 认证",
          installHint: meta.installHint,
          host: cfg.host,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: false,
          tokenPreview: null,
          authSource: "cli",
        };
      } catch {
        return {
          id: meta.id,
          name: meta.name,
          cliName: meta.cliName,
          enabled: cfg.enabled,
          installed: true,
          version,
          authenticated: false,
          account: null,
          statusMessage: "glab 已安装，但尚未登录；请运行 `glab auth login` 或在此处添加 Token。",
          installHint: meta.installHint,
          host: cfg.host,
          defaultHost: meta.defaultHost,
          supportsHost: meta.supportsHost,
          hasToken: false,
          tokenPreview: null,
          authSource: "none",
        };
      }
    }

    // Forgejo / Gitea
    const hostLabel = cfg.host || meta.defaultHost;
    if (hasToken) {
      return {
        id: meta.id,
        name: meta.name,
        cliName: meta.cliName,
        enabled: cfg.enabled,
        installed,
        version,
        authenticated: true,
        account: null,
        statusMessage: `已保存令牌 · 目标 ${hostLabel}`,
        installHint: meta.installHint,
        host: cfg.host,
        defaultHost: meta.defaultHost,
        supportsHost: meta.supportsHost,
        hasToken: true,
        tokenPreview,
        authSource: "token",
      };
    }

    if (!installed) {
      return {
        id: meta.id,
        name: meta.name,
        cliName: meta.cliName,
        enabled: cfg.enabled,
        installed: false,
        version: null,
        authenticated: false,
        account: null,
        statusMessage: `此服务器上不可用：${meta.installHint}`,
        installHint: meta.installHint,
        host: cfg.host,
        defaultHost: meta.defaultHost,
        supportsHost: meta.supportsHost,
        hasToken: false,
        tokenPreview: null,
        authSource: "none",
      };
    }

    return {
      id: meta.id,
      name: meta.name,
      cliName: meta.cliName,
      enabled: cfg.enabled,
      installed: true,
      version,
      authenticated: false,
      account: null,
      statusMessage: "fj 已安装；可在此配置自建服务器地址与访问令牌。",
      installHint: meta.installHint,
      host: cfg.host,
      defaultHost: meta.defaultHost,
      supportsHost: meta.supportsHost,
      hasToken: false,
      tokenPreview: null,
      authSource: "none",
    };
  }
}
