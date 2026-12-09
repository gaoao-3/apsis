import { execFile } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import type { EngineRouter } from "../engines.ts";
import type { ChannelDriverId } from "../types.ts";
import { isNewerVersion } from "../update.ts";

const execFileAsync = promisify(execFile);

const VERSION_PROBE_TIMEOUT_MS = 4_000;
const CHANGELOG_TIMEOUT_MS = 4_000;
const REGISTRY_TIMEOUT_MS = 8_000;
const UPDATE_CMD_TIMEOUT_MS = 180_000;
const CACHE_TTL_MS = 60_000;
const MAX_OUTPUT_CHARS = 12_000;
const MAX_CHANGELOG_CHARS = 1_800;

export const SUPPORTED_AGENT_DRIVERS: readonly ChannelDriverId[] = [
  "agy",
  "pi",
  "claude",
  "codex",
];

export type AgentInstallSource = "native" | "npm" | "pnpm" | "custom" | "missing";
export type AgentUpdateCheckMode = "npm_registry" | "self_updater";

export interface AgentUpdateActionResult {
  readonly driver: ChannelDriverId;
  readonly ok: boolean;
  readonly action: "update" | "install";
  readonly updated: boolean;
  readonly previousVersion: string | null;
  readonly currentVersion: string | null;
  readonly command: string;
  readonly durationMs: number;
  readonly recycledIdleSessions: number;
  readonly message: string;
  readonly output: string;
  readonly executedAt: string;
}

export interface AgentUpdateInfo {
  readonly driver: ChannelDriverId;
  readonly name: string;
  readonly description: string;
  readonly installed: boolean;
  readonly binPath: string | null;
  readonly installSource: AgentInstallSource;
  readonly packageName: string | null;
  readonly currentVersion: string | null;
  readonly rawVersion: string | null;
  readonly latestVersion: string | null;
  readonly latestPublishedAt: string | null;
  readonly updateCheckMode: AgentUpdateCheckMode;
  readonly updateAvailable: boolean;
  readonly canUpdate: boolean;
  readonly canInstall: boolean;
  readonly updateCommand: string;
  readonly activeRunningThreads: number;
  readonly updating: boolean;
  readonly changelogPreview: string | null;
  readonly releaseUrl: string | null;
  readonly checkError: string | null;
  readonly lastResult: AgentUpdateActionResult | null;
}

export interface AgentUpdatesOverview {
  readonly checkedAt: string;
  readonly updatingDrivers: readonly ChannelDriverId[];
  readonly installedCount: number;
  readonly updatableCount: number;
  readonly agents: readonly AgentUpdateInfo[];
}

export interface AgentUpdateApplyResponse {
  readonly result: AgentUpdateActionResult;
  readonly agent: AgentUpdateInfo;
}

export interface AgentUpdateAllResponse {
  readonly results: readonly AgentUpdateActionResult[];
  readonly overview: AgentUpdatesOverview;
}

export class AgentUpdateError extends Error {
  readonly code: "INVALID_DRIVER" | "BUSY" | "RUNNING_THREADS" | "UNSUPPORTED";
  readonly activeRunningThreads?: number;

  constructor(
    code: "INVALID_DRIVER" | "BUSY" | "RUNNING_THREADS" | "UNSUPPORTED",
    message: string,
    activeRunningThreads?: number,
  ) {
    super(message);
    this.code = code;
    this.activeRunningThreads = activeRunningThreads;
  }
}

export interface CommandExecOutput {
  readonly exitCode: number;
  readonly stdout: string;
  readonly stderr: string;
}

export interface RegistryPackageInfo {
  readonly version: string;
  readonly publishedAt: string | null;
  readonly releaseUrl: string | null;
}

export interface AgentUpdateRuntimeDeps {
  readonly resolveBinary?: (cmd: string) => Promise<string | null>;
  readonly resolveRealPath?: (binPath: string) => string;
  readonly runCommand?: (
    bin: string,
    args: readonly string[],
    timeoutMs: number,
  ) => Promise<CommandExecOutput>;
  readonly fetchNpmLatest?: (pkgName: string) => Promise<RegistryPackageInfo | null>;
  readonly onAfterUpdate?: (driver: ChannelDriverId, result: AgentUpdateActionResult) => Promise<void> | void;
}

interface AgentDriverSpec {
  readonly driver: ChannelDriverId;
  readonly name: string;
  readonly description: string;
  readonly defaultBin: string;
  readonly packageName: string | null;
  readonly updateCheckMode: AgentUpdateCheckMode;
  readonly defaultReleaseUrl: string | null;
}

const DRIVER_SPECS: Readonly<Record<ChannelDriverId, AgentDriverSpec>> = {
  agy: {
    driver: "agy",
    name: "Antigravity CLI",
    description: "内置 agy ACP 引擎，自带 `agy update` 自更新与变更日志",
    defaultBin: "agy",
    packageName: null,
    updateCheckMode: "self_updater",
    defaultReleaseUrl: null,
  },
  pi: {
    driver: "pi",
    name: "Pi Coding Agent",
    description: "本地 RPC 编程引擎（@mariozechner/pi-coding-agent）",
    defaultBin: "pi",
    packageName: "@mariozechner/pi-coding-agent",
    updateCheckMode: "npm_registry",
    defaultReleaseUrl: "https://www.npmjs.com/package/@mariozechner/pi-coding-agent",
  },
  claude: {
    driver: "claude",
    name: "Claude Code",
    description: "Anthropic 官方 CLI（@anthropic-ai/claude-code）",
    defaultBin: "claude",
    packageName: "@anthropic-ai/claude-code",
    updateCheckMode: "npm_registry",
    defaultReleaseUrl: "https://www.npmjs.com/package/@anthropic-ai/claude-code",
  },
  codex: {
    driver: "codex",
    name: "OpenAI Codex",
    description: "OpenAI 官方 Codex CLI（@openai/codex）",
    defaultBin: "codex",
    packageName: "@openai/codex",
    updateCheckMode: "npm_registry",
    defaultReleaseUrl: "https://www.npmjs.com/package/@openai/codex",
  },
};

export function isSupportedAgentDriver(raw: string): raw is ChannelDriverId {
  return (SUPPORTED_AGENT_DRIVERS as readonly string[]).includes(raw);
}

/**
 * 从 CLI `--version` 输出中提取标准 semver（例如 `1.5.23`、`2.1.45 (Claude Code)`、`codex-cli v0.42.0`）。
 */
export function extractAgentVersion(raw: string | null | undefined): string | null {
  if (!raw) return null;
  const cleaned = stripAnsi(raw).trim();
  if (!cleaned) return null;
  const match = /\bv?(\d+\.\d+\.\d+(?:-[0-9A-Za-z][0-9A-Za-z.-]*)?)\b/.exec(cleaned);
  return match?.[1] ?? null;
}

export function stripAnsi(text: string): string {
  return text.replace(/\u001b\[[0-9;?]*[ -/]*[@-~]/g, "");
}

export function truncateCommandOutput(raw: string, maxChars = MAX_OUTPUT_CHARS): string {
  const cleaned = stripAnsi(raw).replace(/\r\n/g, "\n").trim();
  if (cleaned.length <= maxChars) return cleaned;
  const head = cleaned.slice(0, Math.floor(maxChars * 0.35)).trimEnd();
  const tail = cleaned.slice(-Math.floor(maxChars * 0.6)).trimStart();
  return `${head}\n\n…（中间已省略 ${cleaned.length - head.length - tail.length} 字符）…\n\n${tail}`;
}

export function extractChangelogPreview(raw: string | null | undefined, maxEntries = 2): string | null {
  if (!raw) return null;
  const cleaned = stripAnsi(raw).replace(/\r\n/g, "\n").trim();
  if (!cleaned) return null;
  const lines = cleaned.split("\n");
  const out: string[] = [];
  let versionHeaders = 0;
  for (const line of lines) {
    if (/^\d+\.\d+\.\d+.*:\s*$/.test(line.trim())) {
      versionHeaders += 1;
      if (versionHeaders > maxEntries) break;
    }
    out.push(line);
  }
  const joined = out.join("\n").trim();
  if (!joined) return null;
  if (joined.length <= MAX_CHANGELOG_CHARS) return joined;
  return `${joined.slice(0, MAX_CHANGELOG_CHARS).trimEnd()}\n…`;
}

export function detectInstallSource(binPath: string | null, realPath: string | null): AgentInstallSource {
  if (!binPath) return "missing";
  const combined = `${binPath}\n${realPath ?? ""}`.toLowerCase();
  if (combined.includes("/pnpm/") || combined.includes("pnpm-global") || combined.includes("/.local/share/pnpm")) {
    return "pnpm";
  }
  if (
    combined.includes("/node_modules/") ||
    combined.includes("/.nvm/") ||
    combined.includes("/.npm-global/") ||
    combined.includes("/npm/")
  ) {
    return "npm";
  }
  if (
    combined.includes("/.local/bin/") ||
    combined.includes("/.local/share/") ||
    combined.includes("/usr/local/bin/") ||
    combined.includes("/usr/bin/") ||
    combined.includes("/opt/homebrew/")
  ) {
    return "native";
  }
  return "custom";
}

function buildAugmentedEnv(): NodeJS.ProcessEnv {
  const home = os.homedir();
  const extraDirs = [
    path.dirname(process.execPath),
    path.join(home, ".local", "bin"),
    path.join(home, ".local", "share", "pnpm"),
    path.join(home, ".npm-global", "bin"),
    "/usr/local/bin",
    "/usr/bin",
  ];
  const currentEntries = (process.env.PATH ?? "").split(path.delimiter).filter(Boolean);
  const merged: string[] = [];
  for (const dir of [...extraDirs, ...currentEntries]) {
    if (dir && !merged.includes(dir)) merged.push(dir);
  }
  return {
    ...process.env,
    PATH: merged.join(path.delimiter),
    NO_COLOR: "1",
    CI: "1",
  };
}

async function defaultResolveBinary(cmd: string): Promise<string | null> {
  const trimmed = cmd.trim();
  if (!trimmed) return null;
  if (trimmed.includes("/") || trimmed.includes("\\")) {
    try {
      fs.accessSync(trimmed, fs.constants.X_OK);
      return trimmed;
    } catch {
      return null;
    }
  }
  const env = buildAugmentedEnv();
  const dirs = (env.PATH ?? "").split(path.delimiter).filter(Boolean);
  for (const dir of dirs) {
    const candidate = path.join(dir, trimmed);
    try {
      const stat = fs.statSync(candidate);
      if (!stat.isFile()) continue;
      fs.accessSync(candidate, fs.constants.X_OK);
      return candidate;
    } catch {
      // keep scanning
    }
  }
  return null;
}

function defaultResolveRealPath(binPath: string): string {
  try {
    return fs.realpathSync(binPath);
  } catch {
    return binPath;
  }
}

async function defaultRunCommand(
  bin: string,
  args: readonly string[],
  timeoutMs: number,
): Promise<CommandExecOutput> {
  try {
    const { stdout, stderr } = await execFileAsync(bin, [...args], {
      timeout: timeoutMs,
      maxBuffer: 2 * 1024 * 1024,
      env: buildAugmentedEnv(),
    });
    return {
      exitCode: 0,
      stdout: typeof stdout === "string" ? stdout : String(stdout ?? ""),
      stderr: typeof stderr === "string" ? stderr : String(stderr ?? ""),
    };
  } catch (err) {
    const e = err as {
      code?: number | string;
      stdout?: string | Buffer;
      stderr?: string | Buffer;
      message?: string;
    };
    const exitCode = typeof e.code === "number" ? e.code : 1;
    const stdout = e.stdout ? String(e.stdout) : "";
    const stderr = e.stderr ? String(e.stderr) : e.message ?? "";
    return { exitCode, stdout, stderr };
  }
}

function resolveNpmRegistryBaseUrl(): string {
  const configured =
    process.env.KEYCODE_NPM_REGISTRY?.trim() ||
    process.env.NPM_CONFIG_REGISTRY?.trim() ||
    process.env.npm_config_registry?.trim() ||
    "https://registry.npmjs.org";
  return configured.replace(/\/+$/, "");
}

async function defaultFetchNpmLatest(pkgName: string): Promise<RegistryPackageInfo | null> {
  const base = resolveNpmRegistryBaseUrl();
  const encoded = encodeURIComponent(pkgName);
  const url = `${base}/${encoded}/latest`;
  const resp = await fetch(url, {
    headers: {
      Accept: "application/json",
      "User-Agent": "keycode-agent-updater",
    },
    signal: AbortSignal.timeout(REGISTRY_TIMEOUT_MS),
  });
  if (resp.status === 404) return null;
  if (!resp.ok) {
    throw new Error(`npm registry HTTP ${resp.status}`);
  }
  const data = (await resp.json()) as {
    version?: unknown;
    homepage?: unknown;
    time?: unknown;
  };
  const version = typeof data.version === "string" ? extractAgentVersion(data.version) : null;
  if (!version) return null;
  const releaseUrl =
    typeof data.homepage === "string" && /^https?:\/\//i.test(data.homepage)
      ? data.homepage
      : `https://www.npmjs.com/package/${pkgName}`;
  return {
    version,
    publishedAt: null,
    releaseUrl,
  };
}

export class AgentUpdateService {
  private readonly config: DaemonConfig;
  private readonly channels?: ChannelRegistry;
  private readonly engines?: EngineRouter;
  private readonly resolveBinary: (cmd: string) => Promise<string | null>;
  private readonly resolveRealPath: (binPath: string) => string;
  private readonly runCommand: (
    bin: string,
    args: readonly string[],
    timeoutMs: number,
  ) => Promise<CommandExecOutput>;
  private readonly fetchNpmLatest: (pkgName: string) => Promise<RegistryPackageInfo | null>;
  private readonly onAfterUpdate?: (
    driver: ChannelDriverId,
    result: AgentUpdateActionResult,
  ) => Promise<void> | void;

  private cachedOverview: { readonly overview: AgentUpdatesOverview; readonly expiresAt: number } | null = null;
  private readonly inFlightUpdates = new Map<ChannelDriverId, Promise<AgentUpdateApplyResponse>>();
  private readonly lastResults = new Map<ChannelDriverId, AgentUpdateActionResult>();

  constructor(deps: {
    readonly config: DaemonConfig;
    readonly channels?: ChannelRegistry;
    readonly engines?: EngineRouter;
    readonly runtime?: AgentUpdateRuntimeDeps;
  }) {
    this.config = deps.config;
    this.channels = deps.channels;
    this.engines = deps.engines;
    this.resolveBinary = deps.runtime?.resolveBinary ?? defaultResolveBinary;
    this.resolveRealPath = deps.runtime?.resolveRealPath ?? defaultResolveRealPath;
    this.runCommand = deps.runtime?.runCommand ?? defaultRunCommand;
    this.fetchNpmLatest = deps.runtime?.fetchNpmLatest ?? defaultFetchNpmLatest;
    this.onAfterUpdate = deps.runtime?.onAfterUpdate;
  }

  private configuredBinFor(driver: ChannelDriverId): string {
    const channelBin = this.channels
      ?.listChannels()
      .find((ch) => ch.driver === driver)
      ?.config.binPath?.trim();
    if (channelBin) return channelBin;
    if (driver === "agy") return this.config.agyBin || "agy";
    if (driver === "pi") return this.config.piBin || "pi";
    if (driver === "claude") return this.config.claudeBin || "claude";
    return this.config.codexBin || "codex";
  }

  private async resolveUpdatePlan(
    driver: ChannelDriverId,
    installedPath: string | null,
    installSource: AgentInstallSource,
  ): Promise<{
    readonly bin: string;
    readonly args: readonly string[];
    readonly displayCommand: string;
    readonly executable: boolean;
  }> {
    const spec = DRIVER_SPECS[driver];
    if (driver === "agy") {
      if (installedPath) {
        return {
          bin: installedPath,
          args: ["update"],
          displayCommand: "agy update",
          executable: true,
        };
      }
      return {
        bin: "agy",
        args: ["update"],
        displayCommand: "agy update",
        executable: false,
      };
    }

    if (driver === "claude" && installedPath && installSource === "native") {
      return {
        bin: installedPath,
        args: ["update"],
        displayCommand: "claude update",
        executable: true,
      };
    }

    const pkg = spec.packageName!;
    const preferPnpm = installSource === "pnpm";
    if (preferPnpm) {
      const pnpmBin = await this.resolveBinary("pnpm");
      if (pnpmBin) {
        return {
          bin: pnpmBin,
          args: ["add", "-g", `${pkg}@latest`],
          displayCommand: `pnpm add -g ${pkg}@latest`,
          executable: true,
        };
      }
    }

    const npmBin = await this.resolveBinary("npm");
    if (npmBin) {
      return {
        bin: npmBin,
        args: ["install", "-g", `${pkg}@latest`],
        displayCommand: `npm install -g ${pkg}@latest`,
        executable: true,
      };
    }

    const pnpmFallback = await this.resolveBinary("pnpm");
    if (pnpmFallback) {
      return {
        bin: pnpmFallback,
        args: ["add", "-g", `${pkg}@latest`],
        displayCommand: `pnpm add -g ${pkg}@latest`,
        executable: true,
      };
    }

    return {
      bin: "npm",
      args: ["install", "-g", `${pkg}@latest`],
      displayCommand: `npm install -g ${pkg}@latest`,
      executable: false,
    };
  }

  private async inspectAgent(driver: ChannelDriverId): Promise<AgentUpdateInfo> {
    const spec = DRIVER_SPECS[driver];
    const configuredBin = this.configuredBinFor(driver);
    const binPath = await this.resolveBinary(configuredBin);
    const installed = Boolean(binPath);
    const realPath = binPath ? this.resolveRealPath(binPath) : null;
    const installSource = detectInstallSource(binPath, realPath);

    let rawVersion: string | null = null;
    let currentVersion: string | null = null;
    if (binPath) {
      const verRes = await this.runCommand(binPath, ["--version"], VERSION_PROBE_TIMEOUT_MS);
      const combined = `${verRes.stdout}\n${verRes.stderr}`.trim();
      const firstLine = combined
        .split(/\r?\n/)
        .map((line) => stripAnsi(line).trim())
        .find((line) => line.length > 0);
      rawVersion = firstLine ? firstLine.slice(0, 120) : null;
      currentVersion = extractAgentVersion(combined);
    }

    let latestVersion: string | null = null;
    let latestPublishedAt: string | null = null;
    let releaseUrl: string | null = spec.defaultReleaseUrl;
    let changelogPreview: string | null = null;
    let checkError: string | null = null;

    if (spec.updateCheckMode === "npm_registry" && spec.packageName) {
      try {
        const reg = await this.fetchNpmLatest(spec.packageName);
        if (reg) {
          latestVersion = reg.version;
          latestPublishedAt = reg.publishedAt;
          releaseUrl = reg.releaseUrl ?? releaseUrl;
        }
      } catch (err) {
        checkError = `检查 npm 最新版本失败：${err instanceof Error ? err.message : String(err)}`;
      }
    } else if (driver === "agy" && binPath) {
      const chRes = await this.runCommand(binPath, ["changelog"], CHANGELOG_TIMEOUT_MS);
      if (chRes.stdout.trim()) {
        changelogPreview = extractChangelogPreview(chRes.stdout, 2);
      }
    }

    const plan = await this.resolveUpdatePlan(driver, binPath, installSource);
    const updateAvailable = Boolean(
      installed &&
        currentVersion &&
        latestVersion &&
        isNewerVersion(latestVersion, currentVersion),
    );
    const canUpdate = installed && plan.executable;
    const canInstall = !installed && driver !== "agy" && plan.executable;
    const activeRunningThreads = this.engines?.countRunningThreadsByEngine(driver) ?? 0;

    return {
      driver,
      name: spec.name,
      description: spec.description,
      installed,
      binPath,
      installSource,
      packageName: spec.packageName,
      currentVersion,
      rawVersion,
      latestVersion,
      latestPublishedAt,
      updateCheckMode: spec.updateCheckMode,
      updateAvailable,
      canUpdate,
      canInstall,
      updateCommand: plan.displayCommand,
      activeRunningThreads,
      updating: this.inFlightUpdates.has(driver),
      changelogPreview,
      releaseUrl,
      checkError,
      lastResult: this.lastResults.get(driver) ?? null,
    };
  }

  async checkAll(opts: { readonly refresh?: boolean } = {}): Promise<AgentUpdatesOverview> {
    const now = Date.now();
    if (!opts.refresh && this.cachedOverview && now < this.cachedOverview.expiresAt) {
      // 刷新实时运行态字段（活跃运行中会话数、更新锁状态与最近执行结果）
      const refreshedAgents = this.cachedOverview.overview.agents.map((agent) => ({
        ...agent,
        activeRunningThreads: this.engines?.countRunningThreadsByEngine(agent.driver) ?? agent.activeRunningThreads,
        updating: this.inFlightUpdates.has(agent.driver),
        lastResult: this.lastResults.get(agent.driver) ?? agent.lastResult,
      }));
      return {
        ...this.cachedOverview.overview,
        updatingDrivers: [...this.inFlightUpdates.keys()],
        agents: refreshedAgents,
      };
    }

    const agents = await Promise.all(
      SUPPORTED_AGENT_DRIVERS.map((driver) => this.inspectAgent(driver)),
    );
    const overview: AgentUpdatesOverview = {
      checkedAt: new Date().toISOString(),
      updatingDrivers: [...this.inFlightUpdates.keys()],
      installedCount: agents.filter((a) => a.installed).length,
      updatableCount: agents.filter((a) => a.updateAvailable).length,
      agents,
    };
    this.cachedOverview = { overview, expiresAt: Date.now() + CACHE_TTL_MS };
    return overview;
  }

  async applyUpdate(
    driver: ChannelDriverId,
    opts: { readonly force?: boolean } = {},
  ): Promise<AgentUpdateApplyResponse> {
    if (!isSupportedAgentDriver(driver)) {
      throw new AgentUpdateError("INVALID_DRIVER", `不支持的 Agent 引擎: ${String(driver)}`);
    }
    if (this.inFlightUpdates.has(driver)) {
      throw new AgentUpdateError("BUSY", `${DRIVER_SPECS[driver].name} 正在更新中，请稍候`);
    }

    const runningCount = this.engines?.countRunningThreadsByEngine(driver) ?? 0;
    if (runningCount > 0 && !opts.force) {
      throw new AgentUpdateError(
        "RUNNING_THREADS",
        `${DRIVER_SPECS[driver].name} 当前有 ${runningCount} 个活跃会话正在运行，建议等待完成或确认强制更新`,
        runningCount,
      );
    }

    const task = this.executeApplyUpdate(driver);
    this.inFlightUpdates.set(driver, task);
    try {
      return await task;
    } finally {
      this.inFlightUpdates.delete(driver);
    }
  }

  private async executeApplyUpdate(driver: ChannelDriverId): Promise<AgentUpdateApplyResponse> {
    const startedAt = Date.now();
    const before = await this.inspectAgent(driver);
    const action: "update" | "install" = before.installed ? "update" : "install";

    if (!before.installed && driver === "agy") {
      throw new AgentUpdateError(
        "UNSUPPORTED",
        "宿主机尚未安装 Antigravity CLI（agy），请先按官方文档完成首次安装",
      );
    }

    const plan = await this.resolveUpdatePlan(driver, before.binPath, before.installSource);
    if (!plan.executable) {
      throw new AgentUpdateError(
        "UNSUPPORTED",
        `宿主机缺少可执行包管理器（npm / pnpm），无法自动执行：${plan.displayCommand}`,
      );
    }

    const cmdOut = await this.runCommand(plan.bin, plan.args, UPDATE_CMD_TIMEOUT_MS);
    const combinedOutput = truncateCommandOutput(`${cmdOut.stdout}\n${cmdOut.stderr}`);
    const ok = cmdOut.exitCode === 0;

    // 清掉缓存，重新探测安装后的真实版本
    this.cachedOverview = null;
    const afterProbe = await this.inspectAgent(driver);

    const versionChanged =
      before.installed !== afterProbe.installed ||
      (Boolean(afterProbe.currentVersion) && afterProbe.currentVersion !== before.currentVersion) ||
      (Boolean(afterProbe.rawVersion) && afterProbe.rawVersion !== before.rawVersion);

    let recycledIdleSessions = 0;
    if (ok && (versionChanged || action === "install")) {
      recycledIdleSessions = this.engines?.recycleIdleSessions(driver) ?? 0;
    }

    const message = buildApplyMessage({
      spec: DRIVER_SPECS[driver],
      ok,
      action,
      updated: ok && versionChanged,
      previousVersion: before.currentVersion,
      currentVersion: afterProbe.currentVersion,
      recycledIdleSessions,
      exitCode: cmdOut.exitCode,
    });

    const result: AgentUpdateActionResult = {
      driver,
      ok,
      action,
      updated: ok && versionChanged,
      previousVersion: before.currentVersion,
      currentVersion: afterProbe.currentVersion,
      command: plan.displayCommand,
      durationMs: Date.now() - startedAt,
      recycledIdleSessions,
      message,
      output: combinedOutput,
      executedAt: new Date().toISOString(),
    };
    this.lastResults.set(driver, result);
    this.cachedOverview = null;

    if (ok && this.onAfterUpdate) {
      await Promise.resolve(this.onAfterUpdate(driver, result)).catch(() => null);
    }

    const refreshedAgent: AgentUpdateInfo = {
      ...afterProbe,
      updating: false,
      lastResult: result,
    };
    return { result, agent: refreshedAgent };
  }

  async applyAll(opts: {
    readonly drivers?: readonly ChannelDriverId[];
    readonly force?: boolean;
  } = {}): Promise<AgentUpdateAllResponse> {
    const overview = await this.checkAll({ refresh: true });
    const targetSet =
      opts.drivers && opts.drivers.length > 0
        ? new Set(opts.drivers.filter(isSupportedAgentDriver))
        : null;

    const candidates = overview.agents.filter((agent) => {
      if (targetSet) return targetSet.has(agent.driver) && (agent.canUpdate || agent.canInstall);
      // 默认“一键全部更新”：更新所有检测到新版本的 npm 引擎，以及已安装的 agy（支持自更新检测）
      if (!agent.installed || !agent.canUpdate) return false;
      return agent.updateAvailable || agent.updateCheckMode === "self_updater";
    });

    const results: AgentUpdateActionResult[] = [];
    for (const agent of candidates) {
      try {
        const applied = await this.applyUpdate(agent.driver, { force: opts.force });
        results.push(applied.result);
      } catch (err) {
        results.push({
          driver: agent.driver,
          ok: false,
          action: agent.installed ? "update" : "install",
          updated: false,
          previousVersion: agent.currentVersion,
          currentVersion: agent.currentVersion,
          command: agent.updateCommand,
          durationMs: 0,
          recycledIdleSessions: 0,
          message: err instanceof Error ? err.message : String(err),
          output: "",
          executedAt: new Date().toISOString(),
        });
      }
    }

    const latestOverview = await this.checkAll({ refresh: true });
    return { results, overview: latestOverview };
  }
}

function buildApplyMessage(input: {
  readonly spec: AgentDriverSpec;
  readonly ok: boolean;
  readonly action: "update" | "install";
  readonly updated: boolean;
  readonly previousVersion: string | null;
  readonly currentVersion: string | null;
  readonly recycledIdleSessions: number;
  readonly exitCode: number;
}): string {
  const { spec, ok, action, updated, previousVersion, currentVersion, recycledIdleSessions, exitCode } =
    input;
  if (!ok) {
    return `${spec.name} ${action === "install" ? "安装" : "更新"}失败（退出码 ${exitCode}）`;
  }
  const recycleSuffix =
    recycledIdleSessions > 0 ? `，已回收 ${recycledIdleSessions} 个空闲常驻进程` : "";
  if (action === "install") {
    return currentVersion
      ? `${spec.name} 已安装 v${currentVersion}`
      : `${spec.name} 安装命令执行完成`;
  }
  if (updated) {
    if (previousVersion && currentVersion) {
      return `${spec.name} 已从 v${previousVersion} 升级至 v${currentVersion}${recycleSuffix}`;
    }
    if (currentVersion) {
      return `${spec.name} 已升级至 v${currentVersion}${recycleSuffix}`;
    }
    return `${spec.name} 更新完成${recycleSuffix}`;
  }
  return currentVersion
    ? `${spec.name} 当前 v${currentVersion} 已是最新版本`
    : `${spec.name} 检查完成，无需升级`;
}
