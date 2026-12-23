import { execFile, execFileSync, spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { promisify } from "node:util";

import {
  createFileLinkOrHardlinkSync,
  normalizeLinkTarget,
  prepareCommandForSpawn,
  removeLinkSync,
  samePathForPlatform,
} from "../platform.ts";
import { compareVersions } from "../update.ts";
import { ANTIGRAVITY_AUTH_BROWSER_MARKER } from "./AgyAcpProcess.ts";
import {
  applySandboxAllowRulesForGeminiDir,
  stripAgyHostAuthEnv,
  syncHostDirectoryChildren,
  syncHostPluginConfigsForGeminiDir,
} from "./shadowHome.ts";

const execFileAsync = promisify(execFile);

/**
 * Antigravity 单实例托管运行时管理服务（对齐上游 T3 Code 2026-12 `antigravityCliRelease.ts` +
 * `AntigravityInstallation.ts` + `antigravityAuthSupport.ts`）。
 *
 * 设计要点：
 * - 动态官方清单：直接拉取 Google 官方 `antigravity-cli-auto-updater` manifest（当前 1.5.30+），
 *   强校验 `storage.googleapis.com/antigravity-public/antigravity-cli/` URL 前缀与 SHA-512，
 *   解压单二进制 `antigravity`（`.tar.gz` / Windows `.exe`），支持在线检查更新与一键升级并清理旧版；
 * - 单实例隔离：所有运行态收拢在 `<dataDir>/antigravity/profile/antigravity-acp/`，通过
 *   `--gemini-dir <profileDir> --app-data-dir antigravity-acp` 与 `AGY_CLI_DISABLE_AUTO_UPDATE=true`
 *   实现凭据隔离并禁止二进制原地自更新；
 * - 解析优先级：自定义 `binaryPath` → 已安装托管单二进制 → 宿主机 PATH `agy`（≥1.5.1）；
 * - 兼容旧版：自定义路径指向旧 `.par` + `localharness_external` 时仍可正常工作。
 */

export const ANTIGRAVITY_CLI_MANIFEST_BASE =
  "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests";
export const ANTIGRAVITY_MIN_SUPPORTED_VERSION = "1.5.1";
/** `agy` 1.5.26+ 默认将客户端注入的 MCP Server 懒加载，需在 `_meta.antigravity.eagerMcpServers` 显式声明。 */
export const ANTIGRAVITY_EAGER_MCP_MIN_VERSION = "1.5.26";
/** 尚未在线拉取 manifest 时的离线展示基线版本（不写死下载 URL/哈希，安装时始终拉官方 manifest）。 */
export const ANTIGRAVITY_MANAGED_VERSION = "1.6.3";

const MAX_DOWNLOAD_BYTES = 512 * 1024 * 1024;
const UPDATE_CHECK_CACHE_MS = 60 * 60 * 1000;
const MANIFEST_FETCH_TIMEOUT_MS = 10_000;

export type AntigravityAuthMethod =
  | "oauth-personal"
  | "oauth-business"
  | "gemini-api-key"
  | "agent-platform";

export const VALID_ANTIGRAVITY_AUTH_METHODS: ReadonlySet<string> = new Set<AntigravityAuthMethod>([
  "oauth-personal",
  "oauth-business",
  "gemini-api-key",
  "agent-platform",
]);

export interface AntigravityCliReleaseAsset {
  readonly version: string;
  readonly url: string;
  readonly sha512: string;
  readonly executable: { readonly name: string };
  readonly format: "tar.gz" | "executable";
  /** 可选：测试或预检已知体积时提供；未提供时使用响应 Content-Length 或 512MB 上限。 */
  readonly archiveBytes?: number;
}

/** 根据平台/架构/musl 映射官方 manifest 文件名（如 `linux_amd64`）。 */
export function antigravityCliTarget(
  platform: NodeJS.Platform = process.platform,
  arch: string = process.arch,
  musl = false,
): string | null {
  if (!["darwin", "linux", "win32"].includes(platform) || !["x64", "arm64"].includes(arch)) {
    return null;
  }
  const osName = platform === "win32" ? "windows" : platform;
  return `${osName}_${arch === "x64" ? "amd64" : arch}${platform === "linux" && musl ? "_musl" : ""}`;
}

export function isLinuxMusl(platform: NodeJS.Platform = process.platform, arch: string = process.arch): boolean {
  if (platform !== "linux") return false;
  const loader = arch === "arm64" ? "/lib/libc.musl-aarch64.so.1" : "/lib/libc.musl-x86_64.so.1";
  try {
    return fs.existsSync(loader);
  } catch {
    return false;
  }
}

/** 严格解析并校验官方 Antigravity CLI manifest（对齐上游 `antigravityCliRelease.ts`）。 */
export function parseAntigravityCliRelease(
  value: unknown,
  platform: NodeJS.Platform = process.platform,
  arch: string = process.arch,
  musl = false,
): AntigravityCliReleaseAsset | null {
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  if (antigravityCliTarget(platform, arch, musl) === null) return null;
  const raw = value as Record<string, unknown>;
  const version = typeof raw.version === "string" ? raw.version.trim() : "";
  const url = typeof raw.url === "string" ? raw.url.trim() : "";
  const sha512 = typeof raw.sha512 === "string" ? raw.sha512.trim().toLowerCase() : "";
  if (!/^\d+\.\d+\.\d+$/.test(version) || !/^[a-f0-9]{128}$/.test(sha512)) {
    return null;
  }
  const osName = platform === "darwin" ? "mac" : platform === "win32" ? "windows" : "linux";
  const cpu = arch === "x64" ? "x64" : "arm64";
  const suffix = platform === "linux" && musl ? "_musl" : "";
  const extension = platform === "win32" ? "exe" : "tar.gz";
  const folder = `${platform === "win32" ? "windows" : platform}-${arch === "arm64" ? "arm" : "x64"}${suffix ? "-musl" : ""}`;
  const prefix = `https://storage.googleapis.com/antigravity-public/antigravity-cli/${version}-`;
  const rest = url.startsWith(prefix) ? url.slice(prefix.length) : "";
  if (!/^\d+\//.test(rest) || rest.replace(/^\d+\//, "") !== `${folder}/cli_${osName}_${cpu}${suffix}.${extension}`) {
    return null;
  }
  return {
    version,
    url,
    sha512,
    executable: { name: platform === "win32" ? "agy.exe" : "antigravity" },
    format: platform === "win32" ? "executable" : "tar.gz",
  };
}

/** 1.4.2~1.4.5 会在工作区写入 `skills/system/run-workflow/SKILL.md`，除非显式禁用 `run_workflow`。 */
export function antigravityNeedsDisableRunWorkflow(version: string | null | undefined): boolean {
  if (!version || !/\d+\.\d+\.\d+/.test(version)) return false;
  return compareVersions(version, "1.4.2") >= 0 && compareVersions(version, "1.4.5") <= 0;
}

/** 1.5.26+ 起支持通过 `_meta.antigravity.eagerMcpServers` 预加载指定客户端 MCP 工具为顶层工具。 */
export function antigravitySupportsEagerMcpServers(version: string | null | undefined): boolean {
  if (!version || !/\d+\.\d+\.\d+/.test(version)) return false;
  return compareVersions(version, ANTIGRAVITY_EAGER_MCP_MIN_VERSION) >= 0;
}

/** 构造 `session/new` / `session/resume` / `session/fork` 的 `_meta.antigravity` 扩展载荷。 */
export function buildAntigravitySessionMeta(input: {
  readonly version: string | null | undefined;
  readonly systemPromptAppend?: string;
  readonly eagerMcpServers?: readonly string[];
}): { readonly antigravity: Record<string, unknown> } | undefined {
  const antigravity: Record<string, unknown> = {};
  if (antigravityNeedsDisableRunWorkflow(input.version)) {
    antigravity.disabledTools = ["run_workflow"];
  }
  const eagerList = [...new Set((input.eagerMcpServers ?? []).map((s) => s.trim()).filter(Boolean))];
  if (eagerList.length > 0 && antigravitySupportsEagerMcpServers(input.version)) {
    antigravity.eagerMcpServers = eagerList;
  }
  if (input.systemPromptAppend !== undefined) {
    antigravity.systemPrompt = { append: input.systemPromptAppend };
  }
  return Object.keys(antigravity).length > 0 ? { antigravity } : undefined;
}

/** 判断二进制路径是否是 `agy` / `antigravity` CLI（单二进制，用 `acp` 启动）。 */
export function isAgyCliBinaryName(binPath: string): boolean {
  const base = path.basename(binPath.trim());
  return /^(?:agy|antigravity)(?:\.(?:exe|cmd|bat))?$/i.test(base);
}

export interface AntigravityOrchestratorConfig {
  readonly planner: string;
  readonly executor: string;
}

export interface AntigravityManagedConfig {
  /** 空字符串表示默认走托管/PATH 单二进制；非空表示手动指定的二进制路径。 */
  readonly binaryPath: string;
  readonly authMethod: AntigravityAuthMethod;
  readonly gcpProject: string;
  readonly gcpLocation: string;
  readonly orchestrator: AntigravityOrchestratorConfig;
}

export interface AntigravityManagedConfigUpdate {
  readonly binaryPath?: string;
  readonly authMethod?: AntigravityAuthMethod;
  readonly apiKey?: string | null;
  readonly gcpProject?: string;
  readonly gcpLocation?: string;
  readonly orchestrator?: {
    readonly planner?: string;
    readonly executor?: string;
  } | null;
}

export interface AntigravityPublicConfig extends AntigravityManagedConfig {
  readonly hasApiKey: boolean;
}

export interface AntigravityInstallProgress {
  readonly phase: "idle" | "downloading" | "verifying" | "extracting" | "ready" | "error";
  readonly downloadedBytes: number;
  readonly totalBytes: number;
  readonly percent: number;
  readonly message: string | null;
}

export interface AntigravityResolvedInstallation {
  readonly source: "managed" | "custom" | "path";
  readonly executablePath: string;
  /** null 表示 `agy`/`antigravity` CLI（通过 `acp` 启动）；非 null 表示旧版独立 `.par` 对应的 harness。 */
  readonly harnessPath: string | null;
  readonly version: string | null;
}

export interface AntigravityRuntimeStatusSnapshot {
  readonly source: "managed" | "custom" | "path" | "uninstalled";
  readonly installed: boolean;
  readonly managedInstalled: boolean;
  readonly managedVersion: string;
  readonly activeVersion: string | null;
  /** 官方 manifest 检测到的最新版本号（尚未检查时为 null）。 */
  readonly latestVersion: string | null;
  /** 存在比当前生效版本更新的官方版本。 */
  readonly updateAvailable: boolean;
  readonly executablePath: string | null;
  readonly harnessPath: string | null;
  readonly profileDir: string;
  readonly signedIn: boolean;
  /** 从本地 OAuth token 解析出的当前登录邮箱（非 OAuth 或缺失时为 null，不暴露凭据）。 */
  readonly signedInEmail: string | null;
  readonly platformSupported: boolean;
  readonly downloadBytes: number | null;
  readonly config: AntigravityPublicConfig;
  readonly install: AntigravityInstallProgress;
  readonly configIssue: string | null;
}

export interface AntigravitySpawnSpec {
  readonly source: "managed" | "custom" | "path";
  readonly bin: string;
  readonly args: readonly string[];
  readonly env: NodeJS.ProcessEnv;
  readonly version: string | null;
  readonly isCli: boolean;
  readonly profileDir: string;
  /** 仅旧版 `.par` 创建独立 PyInstaller 临时目录；1.5.x 单二进制保留宿主机 TMPDIR（为 null）。 */
  readonly processTempDir: string | null;
  readonly authMethod: AntigravityAuthMethod;
}

interface ActiveManagedRecord {
  readonly version: string;
  readonly executableName: string;
  readonly sha512?: string;
}

const DEFAULT_CONFIG: AntigravityManagedConfig = {
  binaryPath: "",
  authMethod: "oauth-personal",
  gcpProject: "",
  gcpLocation: "",
  orchestrator: {
    planner: "",
    executor: "",
  },
};

function normalizeOrchestratorModelField(raw: unknown, fieldName: string): string {
  if (typeof raw !== "string") {
    throw new Error(`orchestrator.${fieldName} 必须是字符串`);
  }
  if (/[\r\n\0]/.test(raw)) {
    throw new Error(`orchestrator.${fieldName} 不能包含控制字符`);
  }
  const trimmed = raw.trim();
  if (trimmed.length > 128) {
    throw new Error(`orchestrator.${fieldName} 长度不能超过 128 个字符`);
  }
  return trimmed;
}

function readOrchestratorConfig(raw: unknown): AntigravityOrchestratorConfig {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return { planner: "", executor: "" };
  }
  const rec = raw as Record<string, unknown>;
  const planner =
    typeof rec.planner === "string" && !/[\r\n\0]/.test(rec.planner)
      ? rec.planner.trim().slice(0, 128)
      : "";
  const executor =
    typeof rec.executor === "string" && !/[\r\n\0]/.test(rec.executor)
      ? rec.executor.trim().slice(0, 128)
      : "";
  return { planner, executor };
}

const BROWSER_HELPER_SOURCE =
  `process.stderr.on("error",()=>process.exit(0)).write(` +
  `"${ANTIGRAVITY_AUTH_BROWSER_MARKER}"+JSON.stringify(process.argv[1])+"\\n",` +
  `()=>process.exit(0))`;

function quoteBrowserArg(value: string): string {
  return `'${value.replaceAll("'", `'"'"'`)}'`;
}

function expandUserPath(raw: string, userHome: string): string {
  if (raw === "~") return userHome;
  if (raw.startsWith("~/") || raw.startsWith("~\\")) {
    return path.join(userHome, raw.slice(2));
  }
  return raw;
}

function isExecutableFile(filePath: string): boolean {
  try {
    const stat = fs.statSync(filePath);
    if (!stat.isFile()) return false;
    if (process.platform !== "win32") {
      fs.accessSync(filePath, fs.constants.X_OK);
    }
    return true;
  } catch {
    return false;
  }
}

export function antigravityAuthUsesBrowser(method: AntigravityAuthMethod): boolean {
  return method === "oauth-personal" || method === "oauth-business";
}

/**
 * agy CLI 1.5.29+ 已移除独立的 `oauth-business` 认证方法，并在 `oauth-personal` Google 登录内统一支持
 * Gemini Enterprise；若对端 `initialize.authMethods` 未列出 `oauth-business` 则自动回退 `oauth-personal`
 * （对齐 t3code #53364）。
 */
export function resolveEffectiveAgyAuthMethod(
  authMethod: AntigravityAuthMethod,
  initializeResult?: { readonly authMethods?: readonly { readonly id?: string }[] } | null,
): AntigravityAuthMethod {
  const methods = initializeResult?.authMethods;
  if (
    authMethod === "oauth-business" &&
    Array.isArray(methods) &&
    !methods.some((method) => method?.id === "oauth-business")
  ) {
    return "oauth-personal";
  }
  return authMethod;
}

export function validateAntigravityAuthConfig(
  config: AntigravityManagedConfig,
  apiKey: string,
): string | null {
  switch (config.authMethod) {
    case "oauth-personal":
      return null;
    case "oauth-business":
      return config.gcpProject && config.gcpLocation
        ? null
        : "Gemini Enterprise 认证需要填写 GCP Project 与 Location。";
    case "gemini-api-key":
      return apiKey ? null : "Gemini API Key 认证需要先保存 API Key。";
    case "agent-platform":
      return config.gcpProject && config.gcpLocation
        ? null
        : "Agent Platform / Vertex AI 认证需要同时填写 GCP Project 与 Location（使用 Gemini API Key 请改选 Gemini API Key 方式）。";
  }
}

export interface AntigravityManagedRuntimeOptions {
  readonly dataDir: string;
  readonly platform?: NodeJS.Platform;
  readonly arch?: string;
  readonly musl?: boolean;
  readonly nodeExecutablePath?: string;
  readonly userHome?: string;
  /** 可选：禁用探测宿主机 PATH 上的 `agy`（测试隔离用）。 */
  readonly discoverPathCli?: () => { readonly executablePath: string; readonly version: string | null } | null;
  /** 测试可注入自定义动态清单拉取、fetch 或 tar 解压实现。 */
  readonly fetchLatestRelease?: (signal?: AbortSignal) => Promise<AntigravityCliReleaseAsset | null>;
  readonly fetchImpl?: typeof fetch;
  /** 覆盖 curl 下载二进制路径（传 null 禁用 curl 优先下载；默认非 Windows 自动探测）。 */
  readonly curlBinaryPath?: string | null;
  readonly extractArchive?: (
    archivePath: string,
    destDir: string,
    format: "tar.gz" | "executable",
    signal?: AbortSignal,
  ) => Promise<void>;
  /** 可选：自定义下载后二进制冒烟校验（默认执行 `<binary> --version` 验证可执行性，测试可注入桩）。 */
  readonly validateBinary?: (executablePath: string, signal?: AbortSignal) => Promise<void>;
  /** 卸载、升级或修改认证方式前，由调用方停止所有正在运行的 agy 会话与认证进程。 */
  readonly onBeforeRuntimeStop?: () => Promise<void> | void;
}

export class AntigravityManagedRuntimeService {
  readonly rootDir: string;
  readonly runtimeDir: string;
  readonly profileDir: string;
  readonly acpDir: string;
  /** 旧版 ACP token 文件路径。 */
  readonly tokenPath: string;
  /** 1.5.x CLI 文件存储 OAuth token 路径。 */
  readonly cliTokenPath: string;
  readonly tempDir: string;
  private readonly configPath: string;
  private readonly secretPath: string;
  private readonly activeRecordPath: string;
  private readonly platform: NodeJS.Platform;
  private readonly arch: string;
  private readonly musl: boolean;
  private readonly nodeExecutablePath: string;
  private readonly userHome: string;
  private readonly discoverPathCliImpl: () => { readonly executablePath: string; readonly version: string | null } | null;
  private readonly fetchLatestReleaseImpl?: (signal?: AbortSignal) => Promise<AntigravityCliReleaseAsset | null>;
  private readonly fetchImpl: typeof fetch;
  private readonly extractArchiveImpl: (
    archivePath: string,
    destDir: string,
    format: "tar.gz" | "executable",
    signal?: AbortSignal,
  ) => Promise<void>;
  private readonly validateBinaryImpl: (executablePath: string, signal?: AbortSignal) => Promise<void>;
  private readonly onBeforeRuntimeStop?: () => Promise<void> | void;

  private installAbort: AbortController | null = null;
  private installPromise: Promise<AntigravityRuntimeStatusSnapshot> | null = null;
  private latestReleaseCache: { readonly asset: AntigravityCliReleaseAsset | null; readonly at: number } | null = null;
  private pathCliCache: { readonly entry: { readonly executablePath: string; readonly version: string | null } | null; readonly at: number } | null = null;
  private curlBinaryCache?: string | null;
  private installProgress: AntigravityInstallProgress = {
    phase: "idle",
    downloadedBytes: 0,
    totalBytes: 0,
    percent: 0,
    message: null,
  };

  constructor(options: AntigravityManagedRuntimeOptions) {
    this.rootDir = path.join(path.resolve(options.dataDir), "antigravity");
    this.runtimeDir = path.join(this.rootDir, "runtime");
    this.profileDir = path.join(this.rootDir, "profile");
    this.acpDir = path.join(this.profileDir, "antigravity-acp");
    this.tokenPath = path.join(this.acpDir, "acp_token.json");
    this.cliTokenPath = path.join(this.acpDir, "antigravity-oauth-token");
    this.tempDir = path.join(this.acpDir, "tmp");
    this.configPath = path.join(this.rootDir, "config.json");
    this.secretPath = path.join(this.rootDir, "secret.json");
    this.activeRecordPath = path.join(this.runtimeDir, "active.json");
    this.platform = options.platform ?? process.platform;
    this.arch = options.arch ?? process.arch;
    this.musl = options.musl ?? isLinuxMusl(this.platform, this.arch);
    this.nodeExecutablePath = options.nodeExecutablePath ?? process.execPath;
    this.userHome = options.userHome ?? os.homedir();
    this.discoverPathCliImpl = options.discoverPathCli ?? (() => defaultDiscoverPathAgy(this.platform));
    this.fetchLatestReleaseImpl = options.fetchLatestRelease;
    this.fetchImpl = options.fetchImpl ?? globalThis.fetch;
    this.curlBinaryCache = options.curlBinaryPath;
    this.extractArchiveImpl = options.extractArchive ?? defaultExtractArchive;
    this.validateBinaryImpl = options.validateBinary ?? defaultValidateExtractedBinary;
    this.onBeforeRuntimeStop = options.onBeforeRuntimeStop;
  }

  get tokenPaths(): readonly string[] {
    return [this.cliTokenPath, this.tokenPath];
  }

  getConfig(): AntigravityManagedConfig {
    try {
      const raw = JSON.parse(fs.readFileSync(this.configPath, "utf8")) as Record<string, unknown>;
      const authMethod =
        typeof raw.authMethod === "string" && VALID_ANTIGRAVITY_AUTH_METHODS.has(raw.authMethod)
          ? (raw.authMethod as AntigravityAuthMethod)
          : DEFAULT_CONFIG.authMethod;
      return {
        binaryPath: typeof raw.binaryPath === "string" ? raw.binaryPath.trim() : "",
        authMethod,
        gcpProject: typeof raw.gcpProject === "string" ? raw.gcpProject.trim() : "",
        gcpLocation: typeof raw.gcpLocation === "string" ? raw.gcpLocation.trim() : "",
        orchestrator: readOrchestratorConfig(raw.orchestrator),
      };
    } catch {
      return { ...DEFAULT_CONFIG };
    }
  }

  getApiKey(): string {
    try {
      const raw = JSON.parse(fs.readFileSync(this.secretPath, "utf8")) as { apiKey?: unknown };
      return typeof raw.apiKey === "string" ? raw.apiKey.trim() : "";
    } catch {
      return "";
    }
  }

  getPublicConfig(): AntigravityPublicConfig {
    return {
      ...this.getConfig(),
      hasApiKey: this.getApiKey().length > 0,
    };
  }

  async updateConfig(patch: AntigravityManagedConfigUpdate): Promise<AntigravityRuntimeStatusSnapshot> {
    if (patch === null || typeof patch !== "object" || Array.isArray(patch)) {
      throw new Error("配置载荷必须是 JSON 对象");
    }
    if (patch.binaryPath !== undefined && typeof patch.binaryPath !== "string") {
      throw new Error("binaryPath 必须是字符串");
    }
    if (patch.gcpProject !== undefined && typeof patch.gcpProject !== "string") {
      throw new Error("gcpProject 必须是字符串");
    }
    if (patch.gcpLocation !== undefined && typeof patch.gcpLocation !== "string") {
      throw new Error("gcpLocation 必须是字符串");
    }
    if (patch.apiKey !== undefined && patch.apiKey !== null && typeof patch.apiKey !== "string") {
      throw new Error("apiKey 必须是字符串或 null");
    }
    const prev = this.getConfig();
    if (patch.authMethod !== undefined && !VALID_ANTIGRAVITY_AUTH_METHODS.has(patch.authMethod)) {
      throw new Error(`不支持的认证方式: ${String(patch.authMethod)}`);
    }
    let nextOrchestrator = prev.orchestrator;
    if (patch.orchestrator !== undefined) {
      if (patch.orchestrator === null) {
        nextOrchestrator = { planner: "", executor: "" };
      } else if (typeof patch.orchestrator !== "object" || Array.isArray(patch.orchestrator)) {
        throw new Error("orchestrator 必须是对象或 null");
      } else {
        const planner =
          patch.orchestrator.planner !== undefined
            ? normalizeOrchestratorModelField(patch.orchestrator.planner, "planner")
            : prev.orchestrator.planner;
        const executor =
          patch.orchestrator.executor !== undefined
            ? normalizeOrchestratorModelField(patch.orchestrator.executor, "executor")
            : prev.orchestrator.executor;
        nextOrchestrator = { planner, executor };
      }
    }
    const next: AntigravityManagedConfig = {
      binaryPath: patch.binaryPath !== undefined ? patch.binaryPath.trim() : prev.binaryPath,
      authMethod: patch.authMethod ?? prev.authMethod,
      gcpProject: patch.gcpProject !== undefined ? patch.gcpProject.trim() : prev.gcpProject,
      gcpLocation: patch.gcpLocation !== undefined ? patch.gcpLocation.trim() : prev.gcpLocation,
      orchestrator: nextOrchestrator,
    };
    const runtimeChanged =
      next.binaryPath !== prev.binaryPath ||
      next.authMethod !== prev.authMethod ||
      next.gcpProject !== prev.gcpProject ||
      next.gcpLocation !== prev.gcpLocation ||
      next.orchestrator.planner !== prev.orchestrator.planner ||
      next.orchestrator.executor !== prev.orchestrator.executor ||
      patch.apiKey !== undefined;

    if (runtimeChanged) {
      await this.onBeforeRuntimeStop?.();
    }

    fs.mkdirSync(this.rootDir, { recursive: true, mode: 0o700 });
    writeJsonAtomicSync(this.configPath, next, this.platform);
    this.syncProfileSettingsFile(next, {
      clearOrchestrator: patch.orchestrator !== undefined,
    });

    if (patch.apiKey !== undefined) {
      const cleanedKey = (patch.apiKey ?? "").trim();
      if (cleanedKey) {
        writeJsonAtomicSync(this.secretPath, { apiKey: cleanedKey }, this.platform);
      } else {
        fs.rmSync(this.secretPath, { force: true });
      }
    }

    return this.getStatus();
  }

  clearCredentials(): void {
    fs.rmSync(this.tokenPath, { force: true });
    fs.rmSync(this.cliTokenPath, { force: true });
    fs.rmSync(this.secretPath, { force: true });
    // agent-platform（Vertex AI）若仅靠 GCP Project/Location 视为已凭据配置，登出时同步清空 config.json 与 settings.json
    const cfg = this.getConfig();
    if (cfg.authMethod === "agent-platform" && (cfg.gcpProject || cfg.gcpLocation)) {
      const clearedCfg: AntigravityManagedConfig = { ...cfg, gcpProject: "", gcpLocation: "" };
      writeJsonAtomicSync(this.configPath, clearedCfg, this.platform);
      this.syncProfileSettingsFile(clearedCfg);
    }
  }

  hasSavedCredentials(): boolean {
    const config = this.getConfig();
    const apiKey = this.getApiKey();
    if (config.authMethod === "gemini-api-key") return apiKey.length > 0;
    if (config.authMethod === "agent-platform") {
      return config.gcpProject.length > 0 && config.gcpLocation.length > 0;
    }
    const active = this.resolveInstallation();
    const pathsToCheck =
      active === null
        ? this.tokenPaths
        : active.harnessPath === null &&
            (config.authMethod === "oauth-personal" || config.authMethod === "oauth-business")
          ? [this.cliTokenPath, this.tokenPath]
          : [this.tokenPath];
    for (const file of pathsToCheck) {
      try {
        const stat = fs.statSync(file);
        if (stat.isFile() && stat.size > 2) return true;
      } catch {
        /* try next */
      }
    }
    return false;
  }

  /** 安全读取当前已保存 OAuth token 中的邮箱（绝不返回 token 本体）。 */
  readSignedInEmail(): string | null {
    const config = this.getConfig();
    if (config.authMethod !== "oauth-personal" && config.authMethod !== "oauth-business") {
      return null;
    }
    const active = this.resolveInstallation();
    const pathsToCheck =
      active === null
        ? this.tokenPaths
        : active.harnessPath === null &&
            (config.authMethod === "oauth-personal" || config.authMethod === "oauth-business")
          ? [this.cliTokenPath, this.tokenPath]
          : [this.tokenPath];
    for (const file of pathsToCheck) {
      try {
        const raw = fs.readFileSync(file, "utf8");
        const parsed = JSON.parse(raw) as Record<string, unknown>;
        for (const key of ["id_token_email", "email", "user_email", "account_email"] as const) {
          const val = parsed[key];
          if (typeof val === "string" && val.includes("@") && val.trim().length <= 160) {
            return val.trim();
          }
        }
      } catch {
        /* try next */
      }
    }
    return null;
  }

  private readActiveRecord(): ActiveManagedRecord | null {
    try {
      const raw = JSON.parse(fs.readFileSync(this.activeRecordPath, "utf8")) as Record<string, unknown>;
      if (typeof raw.version === "string" && typeof raw.executableName === "string") {
        return {
          version: raw.version.trim(),
          executableName: raw.executableName.trim(),
          sha512: typeof raw.sha512 === "string" ? raw.sha512 : undefined,
        };
      }
    } catch {
      /* not present */
    }
    return null;
  }

  /** 解析已安装的托管版本（优先读取 active.json，兼容历史版本目录扫描与旧 `.par` 目录）。 */
  private resolveManagedInstallation(): AntigravityResolvedInstallation | null {
    const active = this.readActiveRecord();
    if (active) {
      const candidate = path.join(this.runtimeDir, active.version, active.executableName);
      if (isExecutableFile(candidate)) {
        let harnessPath: string | null = null;
        if (!isAgyCliBinaryName(candidate)) {
          const harnessName =
            this.platform === "win32" ? "localharness_external.exe" : "localharness_external";
          const maybeHarness = path.join(path.dirname(candidate), harnessName);
          if (isExecutableFile(maybeHarness)) {
            harnessPath = maybeHarness;
          }
        }
        return {
          source: "managed",
          executablePath: candidate,
          harnessPath,
          version: active.version,
        };
      }
    }

    if (!fs.existsSync(this.runtimeDir)) return null;
    const versions = fs
      .readdirSync(this.runtimeDir, { withFileTypes: true })
      .filter((e) => e.isDirectory() && /^\d+\.\d+\.\d+$/.test(e.name))
      .map((e) => e.name)
      .sort((a, b) => compareVersions(b, a));

    const cliBinName = this.platform === "win32" ? "agy.exe" : "antigravity";
    const legacyParName = this.platform === "win32" ? "agy_acp_server.exe" : "agy_acp_server.par";
    const legacyHarnessName = this.platform === "win32" ? "localharness_external.exe" : "localharness_external";

    for (const ver of versions) {
      const versionDir = path.join(this.runtimeDir, ver);
      const cliBin = path.join(versionDir, cliBinName);
      if (isExecutableFile(cliBin)) {
        return {
          source: "managed",
          executablePath: cliBin,
          harnessPath: null,
          version: ver,
        };
      }
      const parBin = path.join(versionDir, legacyParName);
      const harnessBin = path.join(versionDir, legacyHarnessName);
      if (isExecutableFile(parBin) && isExecutableFile(harnessBin)) {
        return {
          source: "managed",
          executablePath: parBin,
          harnessPath: harnessBin,
          version: ver,
        };
      }
    }
    return null;
  }

  private resolvePathInstallation(): AntigravityResolvedInstallation | null {
    const now = Date.now();
    if (!this.pathCliCache || now - this.pathCliCache.at > 60_000) {
      this.pathCliCache = { entry: this.discoverPathCliImpl(), at: now };
    }
    const found = this.pathCliCache.entry;
    if (!found || !isExecutableFile(found.executablePath)) return null;
    if (found.version && compareVersions(found.version, ANTIGRAVITY_MIN_SUPPORTED_VERSION) < 0) {
      return null;
    }
    return {
      source: "path",
      executablePath: found.executablePath,
      harnessPath: null,
      version: found.version,
    };
  }

  /**
   * 解析当前生效的 Antigravity 二进制：
   * 1. 若用户显式设置了 `binaryPath`，优先校验并使用它；
   * 2. 否则优先使用托管下载的官方单二进制（`runtime/<ver>/antigravity`）；
   * 3. 尚未下载托管版时，若宿主机 PATH 上已有 `agy` CLI（≥1.5.1），自动复用（仍运行在独立 `profileDir` 内）。
   */
  resolveInstallation(): AntigravityResolvedInstallation | null {
    const config = this.getConfig();
    if (config.binaryPath) {
      const customBin = path.resolve(expandUserPath(config.binaryPath, this.userHome));
      if (!isExecutableFile(customBin)) return null;
      if (isAgyCliBinaryName(customBin)) {
        return {
          source: "custom",
          executablePath: customBin,
          harnessPath: null,
          version: null,
        };
      }
      const harnessName = this.platform === "win32" ? "localharness_external.exe" : "localharness_external";
      const harnessPath = path.join(path.dirname(customBin), harnessName);
      if (!isExecutableFile(harnessPath)) return null;
      return {
        source: "custom",
        executablePath: customBin,
        harnessPath,
        version: null,
      };
    }
    return this.resolveManagedInstallation() ?? this.resolvePathInstallation();
  }

  /** 在线拉取 Google 官方自动更新清单，检查最新 Antigravity CLI 版本（默认 1 小时缓存）。 */
  async checkForUpdate(force = false, signal?: AbortSignal): Promise<AntigravityRuntimeStatusSnapshot> {
    await this.fetchLatestRelease(force, signal);
    return this.getStatus();
  }

  async fetchLatestRelease(
    force = false,
    signal?: AbortSignal,
  ): Promise<AntigravityCliReleaseAsset | null> {
    if (
      !force &&
      this.latestReleaseCache &&
      Date.now() - this.latestReleaseCache.at < UPDATE_CHECK_CACHE_MS
    ) {
      return this.latestReleaseCache.asset;
    }

    let asset: AntigravityCliReleaseAsset | null = null;
    if (this.fetchLatestReleaseImpl) {
      asset = await this.fetchLatestReleaseImpl(signal);
    } else {
      const target = antigravityCliTarget(this.platform, this.arch, this.musl);
      if (!target) return null;
      const manifestUrl = `${ANTIGRAVITY_CLI_MANIFEST_BASE}/${target}.json`;
      const timeoutController = new AbortController();
      const timer = setTimeout(() => timeoutController.abort(), MANIFEST_FETCH_TIMEOUT_MS);
      timer.unref();
      const onParentAbort = () => timeoutController.abort();
      signal?.addEventListener("abort", onParentAbort, { once: true });
      try {
        const res = await this.fetchImpl(manifestUrl, { signal: timeoutController.signal });
        if (!res.ok) throw new Error(`拉取官方版本清单失败 (HTTP ${res.status})`);
        const json = (await res.json()) as unknown;
        asset = parseAntigravityCliRelease(json, this.platform, this.arch, this.musl);
        if (!asset) {
          throw new Error("官方版本清单未通过 URL 与 SHA-512 格式校验");
        }
      } finally {
        clearTimeout(timer);
        signal?.removeEventListener("abort", onParentAbort);
      }
    }

    this.latestReleaseCache = { asset, at: Date.now() };
    return asset;
  }

  /**
   * 外部进程或手动升级/回滚 `active.json` 后调用此方法，使内存态 `installProgress` 与磁盘状态对齐
   * （对齐 t3code #58781）。
   */
  syncManagedState(): AntigravityRuntimeStatusSnapshot {
    return this.getStatus();
  }

  private syncManagedProgressWithDisk(managed: AntigravityResolvedInstallation | null): void {
    if (this.installPromise) return;
    if (this.installProgress.phase !== "ready") return;
    if (!managed) {
      this.installProgress = {
        phase: "idle",
        downloadedBytes: 0,
        totalBytes: 0,
        percent: 0,
        message: null,
      };
      return;
    }
    if (managed.version) {
      const expectedMsg = `托管运行时 v${managed.version} 已就绪`;
      if (this.installProgress.message !== expectedMsg) {
        this.installProgress = {
          ...this.installProgress,
          message: expectedMsg,
        };
      }
    }
  }

  getStatus(): AntigravityRuntimeStatusSnapshot {
    const target = antigravityCliTarget(this.platform, this.arch, this.musl);
    const managed = this.resolveManagedInstallation();
    this.syncManagedProgressWithDisk(managed);
    const active = this.resolveInstallation();
    const config = this.getConfig();
    const publicConfig = this.getPublicConfig();
    const latestAsset = this.latestReleaseCache?.asset ?? null;
    const latestVersion = latestAsset?.version ?? null;
    const compareBase = managed?.version ?? active?.version ?? null;
    const updateAvailable = Boolean(
      latestVersion && (!compareBase || compareVersions(latestVersion, compareBase) > 0),
    );

    const signedIn = this.hasSavedCredentials();
    return {
      source: active ? active.source : "uninstalled",
      installed: active !== null,
      managedInstalled: managed !== null,
      managedVersion: latestVersion ?? managed?.version ?? ANTIGRAVITY_MANAGED_VERSION,
      activeVersion: active?.version ?? null,
      latestVersion,
      updateAvailable,
      executablePath: active?.executablePath ?? null,
      harnessPath: active?.harnessPath ?? null,
      profileDir: this.profileDir,
      signedIn,
      signedInEmail: signedIn ? this.readSignedInEmail() : null,
      platformSupported: target !== null,
      downloadBytes: latestAsset?.archiveBytes ?? null,
      config: publicConfig,
      install: { ...this.installProgress },
      configIssue: validateAntigravityAuthConfig(config, this.getApiKey()),
    };
  }

  /** 开始下载、校验 SHA-512 并安装/升级官方 Antigravity 单二进制运行时。并发调用共享同一次任务。 */
  startInstall(options?: { readonly forceUpdate?: boolean }): Promise<AntigravityRuntimeStatusSnapshot> {
    if (this.installPromise) return this.installPromise;
    const target = antigravityCliTarget(this.platform, this.arch, this.musl);
    if (!target) {
      throw new Error(`当前平台 (${this.platform}-${this.arch}) 暂不支持官方 Antigravity 托管运行时。`);
    }

    const abort = new AbortController();
    this.installAbort = abort;
    this.installProgress = {
      phase: "downloading",
      downloadedBytes: 0,
      totalBytes: 0,
      percent: 0,
      message: "正在查询 Google 官方 Antigravity 最新版本清单...",
    };

    const task = this.runInstallFlow(abort.signal, options?.forceUpdate === true)
      .then((installedVersion) => {
        this.installProgress = {
          phase: "ready",
          downloadedBytes: this.installProgress.totalBytes,
          totalBytes: this.installProgress.totalBytes,
          percent: 100,
          message: `托管运行时 v${installedVersion} 已就绪`,
        };
        return this.getStatus();
      })
      .catch((err: unknown) => {
        const cancelled = abort.signal.aborted;
        const detail = err instanceof Error ? err.message : String(err);
        this.installProgress = {
          phase: cancelled ? "idle" : "error",
          downloadedBytes: 0,
          totalBytes: 0,
          percent: 0,
          message: cancelled ? "已取消下载安装" : `安装失败: ${detail}`,
        };
        throw err;
      })
      .finally(() => {
        if (this.installAbort === abort) this.installAbort = null;
        this.installPromise = null;
      });

    this.installPromise = task;
    return task;
  }

  cancelInstall(): boolean {
    if (!this.installAbort) return false;
    this.installAbort.abort();
    return true;
  }

  async uninstallManaged(): Promise<AntigravityRuntimeStatusSnapshot> {
    if (this.installPromise) {
      this.cancelInstall();
      await this.installPromise.catch(() => {});
    }
    await this.onBeforeRuntimeStop?.();
    await fsp.rm(this.runtimeDir, { recursive: true, force: true });
    this.installProgress = {
      phase: "idle",
      downloadedBytes: 0,
      totalBytes: 0,
      percent: 0,
      message: "已移除托管运行时（登录态已保留）",
    };
    return this.getStatus();
  }

  private async runInstallFlow(signal: AbortSignal, forceUpdate: boolean): Promise<string> {
    const asset = await this.fetchLatestRelease(true, signal);
    if (!asset) {
      throw new Error("无法获取当前平台的官方 Antigravity 发布清单");
    }
    if (compareVersions(asset.version, ANTIGRAVITY_MIN_SUPPORTED_VERSION) < 0) {
      throw new Error(`官方清单版本 (${asset.version}) 低于最低要求 (${ANTIGRAVITY_MIN_SUPPORTED_VERSION})`);
    }

    const existing = this.resolveManagedInstallation();
    if (
      !forceUpdate &&
      existing &&
      existing.harnessPath === null &&
      existing.version &&
      compareVersions(existing.version, asset.version) >= 0
    ) {
      return existing.version;
    }

    await this.runInstall(asset, signal);
    return asset.version;
  }

  /** 探测可用的 curl（原生 fetch 默认忽略 HTTPS_PROXY 且大文件跨境极慢，curl 自动吃环境代理）。 */
  private resolveCurlBinary(): string | null {
    if (this.curlBinaryCache !== undefined) return this.curlBinaryCache;
    // 测试注入了自定义 fetchImpl 时不走外部 curl，保证桩测试确定性
    if (this.platform === "win32" || this.fetchImpl !== globalThis.fetch) {
      this.curlBinaryCache = null;
      return null;
    }
    const dirs = (process.env.PATH ?? "").split(path.delimiter).filter(Boolean);
    dirs.push("/usr/bin", "/usr/local/bin", "/opt/homebrew/bin");
    for (const dir of dirs) {
      const candidate = path.join(dir, "curl");
      if (isExecutableFile(candidate)) {
        this.curlBinaryCache = candidate;
        return candidate;
      }
    }
    this.curlBinaryCache = null;
    return null;
  }

  private async downloadWithCurl(
    curlBin: string,
    asset: AntigravityCliReleaseAsset,
    archivePath: string,
    maxArchiveBytes: number,
    signal: AbortSignal,
  ): Promise<{ readonly digest: string; readonly downloaded: number; readonly totalBytes: number }> {
    try {
      return await this.runCurlDownload(curlBin, asset, archivePath, maxArchiveBytes, signal, true);
    } catch (err) {
      const exitCode = (err as Error & { exitCode?: number } | undefined)?.exitCode;
      // curl 退出码 33 表示服务端不支持 Range（对续传请求回了 200 全量）：
      // 丢弃旧分片重新全量下一次，避免把新全量追加到旧分片后面拼坏文件。
      if (!signal.aborted && exitCode === 33) {
        fs.rmSync(archivePath, { force: true });
        return this.runCurlDownload(curlBin, asset, archivePath, maxArchiveBytes, signal, false);
      }
      throw err;
    }
  }

  private pruneStalePartialDownloads(downloadsDir: string, maxAgeMs = 24 * 3_600_000): void {
    try {
      const now = Date.now();
      for (const entry of fs.readdirSync(downloadsDir)) {
        const filePath = path.join(downloadsDir, entry);
        try {
          const st = fs.statSync(filePath);
          if (st.isFile() && now - st.mtimeMs > maxAgeMs) fs.rmSync(filePath, { force: true });
        } catch {
          /* ignore individual stale entry */
        }
      }
    } catch {
      /* .downloads not created yet */
    }
  }

  private async runCurlDownload(
    curlBin: string,
    asset: AntigravityCliReleaseAsset,
    archivePath: string,
    maxArchiveBytes: number,
    signal: AbortSignal,
    allowResume: boolean,
  ): Promise<{ readonly digest: string; readonly downloaded: number; readonly totalBytes: number }> {
    let resumeOffset = 0;
    if (allowResume) {
      try {
        const st = fs.statSync(archivePath);
        if (st.isFile() && st.size > 0 && st.size <= maxArchiveBytes) resumeOffset = st.size;
      } catch {
        /* no existing partial */
      }
    }
    if (resumeOffset === 0) {
      fs.rmSync(archivePath, { force: true });
    }
    const headersPath = `${archivePath}.hdr-${process.pid}-${crypto.randomUUID().slice(0, 8)}`;

    const expectedTotalFromHeaders = (): number => {
      if (asset.archiveBytes && asset.archiveBytes > 0) return asset.archiveBytes;
      try {
        const raw = fs.readFileSync(headersPath, "utf8").slice(-16_384);
        const statusRe = /^HTTP\/[\d.]+\s+(\d{3})\b/gm;
        let lastMatch: RegExpExecArray | null = null;
        for (const m of raw.matchAll(statusRe)) lastMatch = m;
        if (!lastMatch || lastMatch.index === undefined) return 0;
        const statusCode = Number(lastMatch[1]);
        const tail = raw.slice(lastMatch.index);
        if (statusCode === 206) {
          const rangeTotal = Number(/content-range:\s*bytes\s+\d+-\d+\/(\d+)/i.exec(tail)?.[1] ?? "");
          if (Number.isFinite(rangeTotal) && rangeTotal > 0) return rangeTotal;
        }
        if (statusCode === 200) {
          const len = Number(/content-length:\s*(\d+)/i.exec(tail)?.[1] ?? "");
          if (Number.isFinite(len) && len > 0) return len;
        }
      } catch {
        /* header dump not flushed yet */
      }
      return 0;
    };

    const initialTotal = asset.archiveBytes ?? 0;
    this.installProgress = {
      phase: "downloading",
      downloadedBytes: resumeOffset,
      totalBytes: initialTotal || resumeOffset,
      percent: initialTotal > 0 ? Math.min(99, Math.round((resumeOffset / initialTotal) * 100)) : 0,
      message:
        resumeOffset > 0
          ? `正在断点续传 Antigravity v${asset.version}（已下载 ${(resumeOffset / 1024 / 1024).toFixed(1)} MB）...`
          : `正在下载 Antigravity v${asset.version}...`,
    };

    try {
      await new Promise<void>((resolve, reject) => {
        let settled = false;
        const args = [
          "-fS",
          "--connect-timeout",
          "15",
          "--max-filesize",
          String(maxArchiveBytes),
          "--dump-header",
          headersPath,
        ];
        if (resumeOffset > 0) args.push("-C", String(resumeOffset));
        args.push("-o", archivePath, asset.url);
        const child = spawn(curlBin, args, { stdio: ["ignore", "ignore", "pipe"], env: process.env });
        let stderr = "";
        child.stderr?.on("data", (c: Buffer) => {
          stderr = (stderr + c.toString()).slice(-2000);
        });

        const cleanup = () => {
          clearInterval(timer);
          signal.removeEventListener("abort", onAbort);
        };
        const finishError = (err: Error & { exitCode?: number }) => {
          if (settled) return;
          settled = true;
          cleanup();
          reject(err);
        };
        const onAbort = () => {
          try {
            child.kill("SIGKILL");
          } catch {
            /* already exited */
          }
          finishError(new Error("安装已取消"));
        };
        const timer = setInterval(() => {
          try {
            const size = fs.statSync(archivePath).size;
            if (size > maxArchiveBytes) {
              try {
                child.kill("SIGKILL");
              } catch {
                /* ignore */
              }
              finishError(new Error(`下载体积超出上限 (${size} > ${maxArchiveBytes} 字节)`));
              return;
            }
            const totalBytes = expectedTotalFromHeaders();
            const percent =
              totalBytes > 0 ? Math.min(99, Math.round((size / totalBytes) * 100)) : 0;
            this.installProgress = {
              phase: "downloading",
              downloadedBytes: size,
              totalBytes: totalBytes || size,
              percent,
              message: `正在下载 v${asset.version} (${percent}%)...`,
            };
          } catch {
            /* 文件尚未创建 */
          }
        }, 500);
        timer.unref?.();

        if (signal.aborted) {
          onAbort();
          return;
        }
        signal.addEventListener("abort", onAbort, { once: true });
        child.on("error", (err: Error & { code?: string }) => finishError(err));
        child.on("close", (code) => {
          if (settled) return;
          if (signal.aborted) {
            finishError(new Error("安装已取消"));
            return;
          }
          if (code !== 0) {
            const err = new Error(
              `curl 下载失败 (code=${code}): ${stderr.trim() || "unknown error"}`,
            ) as Error & { exitCode?: number };
            err.exitCode = code ?? undefined;
            finishError(err);
            return;
          }
          settled = true;
          cleanup();
          resolve();
        });
      });
    } finally {
      try {
        fs.rmSync(headersPath, { force: true });
      } catch {
        /* ignore header cleanup */
      }
    }

    const downloaded = fs.statSync(archivePath).size;
    const hash = crypto.createHash("sha512");
    for await (const chunk of fs.createReadStream(archivePath)) {
      hash.update(chunk as Buffer);
    }
    return { digest: hash.digest("hex"), downloaded, totalBytes: asset.archiveBytes || downloaded };
  }

  private async downloadWithFetch(
    asset: AntigravityCliReleaseAsset,
    archivePath: string,
    maxArchiveBytes: number,
    signal: AbortSignal,
  ): Promise<{ readonly digest: string; readonly downloaded: number; readonly totalBytes: number }> {
    this.installProgress = {
      phase: "downloading",
      downloadedBytes: 0,
      totalBytes: asset.archiveBytes ?? 0,
      percent: 0,
      message: `正在下载 Antigravity v${asset.version}...`,
    };
    const response = await this.fetchImpl(asset.url, { signal });
    if (!response.ok || !response.body) {
      throw new Error(`下载失败 (HTTP ${response.status})`);
    }

    const contentLengthHeader = Number(response.headers.get("content-length") ?? "");
    if (Number.isFinite(contentLengthHeader) && contentLengthHeader > maxArchiveBytes) {
      throw new Error(`下载体积超出官方校验上限 (${contentLengthHeader} > ${maxArchiveBytes} 字节)`);
    }
    const totalBytes =
      Number.isFinite(contentLengthHeader) && contentLengthHeader > 0
        ? contentLengthHeader
        : (asset.archiveBytes ?? 0);
    const hash = crypto.createHash("sha512");
    const out = fs.createWriteStream(archivePath, { mode: 0o600 });
    let downloaded = 0;

    const bodyStream = Readable.fromWeb(response.body as Parameters<typeof Readable.fromWeb>[0]);
    await new Promise<void>((resolve, reject) => {
      let settled = false;
      const finishError = (err: Error) => {
        if (settled) return;
        settled = true;
        signal.removeEventListener("abort", onAbort);
        bodyStream.destroy();
        out.destroy();
        reject(err);
      };
      const onAbort = () => finishError(new Error("安装已取消"));
      signal.addEventListener("abort", onAbort, { once: true });
      bodyStream.on("data", (chunk: Buffer) => {
        downloaded += chunk.length;
        if (downloaded > maxArchiveBytes) {
          finishError(new Error(`下载体积超出官方校验上限 (${maxArchiveBytes} 字节)`));
          return;
        }
        hash.update(chunk);
        const percent = totalBytes > 0 ? Math.min(99, Math.round((downloaded / totalBytes) * 100)) : 0;
        this.installProgress = {
          phase: "downloading",
          downloadedBytes: downloaded,
          totalBytes: totalBytes || downloaded,
          percent,
          message: `正在下载 v${asset.version} (${percent}%)...`,
        };
      });
      bodyStream.on("error", (err) => finishError(err instanceof Error ? err : new Error(String(err))));
      out.on("error", (err) => finishError(err instanceof Error ? err : new Error(String(err))));
      out.on("finish", () => {
        if (settled) return;
        settled = true;
        signal.removeEventListener("abort", onAbort);
        resolve();
      });
      bodyStream.pipe(out);
    });

    return { digest: hash.digest("hex"), downloaded, totalBytes };
  }

  private async runInstall(asset: AntigravityCliReleaseAsset, signal: AbortSignal): Promise<void> {
    await fsp.mkdir(this.runtimeDir, { recursive: true, mode: 0o700 });
    const stageDir = await fsp.mkdtemp(path.join(this.runtimeDir, ".install-"));
    const archiveFilename = asset.format === "tar.gz" ? "release.tar.gz" : asset.executable.name;
    const archivePath = path.join(stageDir, archiveFilename);
    const extractDir = path.join(stageDir, "extracted");
    // 未下完的分片持久存放在独立 .downloads 目录，跨重试/取消可断点续传；校验通过移入 stageDir 后随暂存清理。
    const downloadsDir = path.join(this.runtimeDir, ".downloads");
    await fsp.mkdir(downloadsDir, { recursive: true, mode: 0o700 });
    const partialArchivePath = path.join(
      downloadsDir,
      `${asset.version}-${asset.sha512.toLowerCase().slice(0, 16)}-${archiveFilename}`,
    );

    try {
      const maxArchiveBytes =
        asset.archiveBytes && asset.archiveBytes > 0
          ? Math.min(asset.archiveBytes, MAX_DOWNLOAD_BYTES)
          : MAX_DOWNLOAD_BYTES;
      this.pruneStalePartialDownloads(downloadsDir);
      const curlBin = this.resolveCurlBinary();
      let result: { readonly digest: string; readonly downloaded: number; readonly totalBytes: number } | null = null;
      if (curlBin) {
        try {
          result = await this.downloadWithCurl(curlBin, asset, partialArchivePath, maxArchiveBytes, signal);
        } catch (err) {
          if (signal.aborted || (err as NodeJS.ErrnoException | undefined)?.code !== "ENOENT") throw err;
          fs.rmSync(partialArchivePath, { force: true });
          result = null;
        }
      }
      if (!result) {
        fs.rmSync(partialArchivePath, { force: true });
        result = await this.downloadWithFetch(asset, partialArchivePath, maxArchiveBytes, signal);
      }
      const { digest, downloaded, totalBytes } = result;

      if (signal.aborted) {
        throw new Error("安装已取消");
      }

      this.installProgress = {
        phase: "verifying",
        downloadedBytes: downloaded,
        totalBytes: totalBytes || downloaded,
        percent: 99,
        message: "正在校验 SHA-512 摘要...",
      };
      if (digest !== asset.sha512.toLowerCase()) {
        // SHA-512 不通过说明续传拼接或源数据损坏：立即删除分片，防止下次续传永远复用坏数据。
        fs.rmSync(partialArchivePath, { force: true });
        throw new Error(`SHA-512 校验失败（期望 ${asset.sha512.slice(0, 12)}…，实际 ${digest.slice(0, 12)}…）`);
      }
      await fsp.rename(partialArchivePath, archivePath);

      if (signal.aborted) {
        throw new Error("安装已取消");
      }

      this.installProgress = {
        phase: "extracting",
        downloadedBytes: downloaded,
        totalBytes: totalBytes || downloaded,
        percent: 99,
        message: "正在解压运行时文件...",
      };
      await fsp.mkdir(extractDir, { recursive: true, mode: 0o700 });
      await this.extractArchiveImpl(archivePath, extractDir, asset.format, signal);

      if (signal.aborted) {
        throw new Error("安装已取消");
      }

      const execFile =
        findSafeExtractedFile(extractDir, asset.executable.name) ??
        (asset.format === "tar.gz" ? findSafeExtractedFile(extractDir, "agy") : null);
      if (!execFile) {
        throw new Error(`压缩包缺少可执行文件 (${asset.executable.name})`);
      }

      if (signal.aborted) {
        throw new Error("安装已取消");
      }

      const finalDir = path.join(this.runtimeDir, asset.version);
      const readyDir = path.join(stageDir, "ready");
      await fsp.mkdir(readyDir, { recursive: true, mode: 0o755 });
      const stagedExec = path.join(readyDir, asset.executable.name);
      await fsp.rename(execFile, stagedExec);
      if (this.platform !== "win32") {
        await fsp.chmod(stagedExec, 0o755);
      }

      // 切换 active.json 与清理旧版本前，先在暂存目录做可执行冒烟校验；失败时不破坏既有可用版本。
      this.installProgress = {
        ...this.installProgress,
        phase: "verifying",
        message: `正在校验 Antigravity ${asset.version} 可执行性...`,
      };
      await this.validateBinaryImpl(stagedExec, signal);

      if (signal.aborted) {
        throw new Error("安装已取消");
      }

      // 校验通过后再优雅停止正在运行的旧托管进程并原子切换版本
      await this.onBeforeRuntimeStop?.();

      await fsp.rm(finalDir, { recursive: true, force: true });
      await fsp.rename(readyDir, finalDir);

      const record: ActiveManagedRecord = {
        version: asset.version,
        executableName: asset.executable.name,
        sha512: asset.sha512,
      };
      await writeJsonAtomicAsync(this.activeRecordPath, record, this.platform);

      // 清理已被替换的旧托管版本目录（#38740）
      await this.pruneOldManagedVersions(asset.version);
    } finally {
      await fsp.rm(stageDir, { recursive: true, force: true }).catch(() => {});
    }
  }

  private async pruneOldManagedVersions(keepVersion: string): Promise<void> {
    try {
      const entries = await fsp.readdir(this.runtimeDir, { withFileTypes: true });
      for (const entry of entries) {
        if (!entry.isDirectory()) continue;
        if (!/^\d+\.\d+\.\d+$/.test(entry.name) || entry.name === keepVersion) continue;
        await fsp.rm(path.join(this.runtimeDir, entry.name), { recursive: true, force: true }).catch(() => {});
      }
    } catch {
      /* best effort */
    }
  }

  private syncProfileSettingsFile(
    config: AntigravityManagedConfig,
    options?: { readonly clearOrchestrator?: boolean },
  ): void {
    for (const dir of [this.profileDir, this.acpDir]) {
      fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
      if (this.platform !== "win32") {
        try {
          fs.chmodSync(dir, 0o700);
        } catch {
          /* ignore */
        }
      }
    }
    // 合并保留 settings.json 中已持久化的 permissions 等字段，仅原子更新 auth / gcp / orchestrator
    const settingsPath = path.join(this.acpDir, "settings.json");
    let existingSettings: Record<string, unknown> = {};
    try {
      const stat = fs.lstatSync(settingsPath);
      if (stat.isFile() && !stat.isSymbolicLink()) {
        const parsed: unknown = JSON.parse(fs.readFileSync(settingsPath, "utf8"));
        if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
          existingSettings = { ...(parsed as Record<string, unknown>) };
        }
      }
    } catch {
      /* 不存在或不可读时从空对象起步 */
    }
    existingSettings.auth = { type: config.authMethod };
    if (config.gcpProject || config.gcpLocation) {
      existingSettings.gcp = {
        ...(config.gcpProject ? { project: config.gcpProject } : {}),
        ...(config.gcpLocation ? { location: config.gcpLocation } : {}),
      };
    } else {
      delete existingSettings.gcp;
    }
    if (config.orchestrator.planner || config.orchestrator.executor) {
      existingSettings.orchestrator = {
        planner: config.orchestrator.planner,
        executor: config.orchestrator.executor,
      };
    } else if (options?.clearOrchestrator) {
      delete existingSettings.orchestrator;
    }
    writeJsonAtomicSync(settingsPath, existingSettings, this.platform);
  }

  /**
   * 准备独立 `GEMINI_HOME` profile 目录、写 `settings.json`、桥接用户全局配置（skills/rules/GEMINI.md/AGENTS.md），
   * 并返回启动进程所需的完整干净环境变量与参数。
   */
  prepareSpawnSpec(
    cwd: string,
    extraEnv?: Readonly<Record<string, string>>,
    options?: { readonly processPerSession?: boolean; readonly extraArgs?: readonly string[] },
  ): AntigravitySpawnSpec {
    const installation = this.resolveInstallation();
    if (!installation) {
      const cfg = this.getConfig();
      if (cfg.binaryPath) {
        throw new Error(
          `自定义的 Antigravity 二进制不可用 (${cfg.binaryPath})：请确认文件可执行且路径有效。`,
        );
      }
      throw new Error(
        `Antigravity 运行时尚未安装，请先在设置页点击「安装托管运行时」或指定自定义二进制路径。`,
      );
    }

    const config = this.getConfig();
    const apiKey = this.getApiKey();
    for (const dir of [this.profileDir, this.acpDir, this.tempDir]) {
      fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
      if (this.platform !== "win32") {
        try {
          fs.chmodSync(dir, 0o700);
        } catch {
          /* ignore */
        }
      }
    }

    this.syncProfileSettingsFile(config);

    this.linkUserConfigIntoProfile();

    const baseClean = stripAgyHostAuthEnv(process.env);
    const hostAdcPath = process.env.GOOGLE_APPLICATION_CREDENTIALS?.trim() ?? "";
    const credentialEnv: Record<string, string> =
      config.authMethod === "gemini-api-key" && apiKey
        ? { GEMINI_API_KEY: apiKey }
        : config.authMethod === "agent-platform" && !apiKey && hostAdcPath
          ? { GOOGLE_APPLICATION_CREDENTIALS: hostAdcPath }
          : config.authMethod === "agent-platform" && apiKey
            ? { GOOGLE_API_KEY: apiKey }
            : {};

    const caBundlePath = this.detectLinuxCaBundle(baseClean);
    const helperExec =
      this.platform === "win32"
        ? this.nodeExecutablePath.replaceAll("\\", "/")
        : this.nodeExecutablePath;
    const browserCommand = [helperExec, "-e", BROWSER_HELPER_SOURCE, "--", "%s"]
      .map(quoteBrowserArg)
      .join(" ");

    const isCli = installation.harnessPath === null;
    // 仅旧版 PyInstaller `.par` 需要私有 TMPDIR；1.5.x 单二进制保留宿主机临时目录（#45979）
    let processTempDir: string | null = null;
    if (!isCli) {
      processTempDir = fs.mkdtempSync(path.join(this.tempDir, "run-"));
      if (this.platform !== "win32") {
        try {
          fs.chmodSync(processTempDir, 0o700);
        } catch {
          /* ignore */
        }
      }
    }

    const env: NodeJS.ProcessEnv = {
      ...baseClean,
      ...credentialEnv,
      ...(caBundlePath && !baseClean.SSL_CERT_FILE && !baseClean.SSL_CERT_DIR
        ? { SSL_CERT_FILE: caBundlePath }
        : {}),
      // 1.5.x CLI 遇到 oauth-personal 时，仅在存在 SSH_CONNECTION 或 FORCE_FILE_TOKEN_STORAGE 时把 token 存成独立文件，
      // 避免污染或争抢宿主机 OS Keyring。
      ...(isCli && (config.authMethod === "oauth-personal" || config.authMethod === "oauth-business")
        ? { SSH_CONNECTION: baseClean.SSH_CONNECTION || "127.0.0.1 0 127.0.0.1 0" }
        : {}),
      GEMINI_HOME: this.profileDir,
      AGY_ACP_FORCE_FILE_STORAGE: "1",
      AGY_CLI_FORCE_FILE_TOKEN_STORAGE: "1",
      // 必须为 "true"（官方文档要求），禁止托管二进制原地自更新（#39363）
      AGY_CLI_DISABLE_AUTO_UPDATE: "true",
      BROWSER: browserCommand,
      PYTHONUNBUFFERED: "1",
      ...(processTempDir
        ? this.platform === "win32"
          ? { TEMP: processTempDir, TMP: processTempDir }
          : { TMPDIR: processTempDir }
        : {}),
      ...(installation.harnessPath ? { ANTIGRAVITY_HARNESS_PATH: installation.harnessPath } : {}),
      ...(extraEnv ?? {}),
    };

    const args: readonly string[] = isCli
      ? [
          "acp",
          "--gemini-dir",
          this.profileDir,
          "--app-data-dir",
          "antigravity-acp",
          ...(options?.processPerSession ? ["--process-per-session"] : []),
          ...(options?.extraArgs ?? []),
        ]
      : this.platform === "linux"
        ? ["--uid=", ...(options?.extraArgs ?? [])]
        : [...(options?.extraArgs ?? [])];

    return {
      source: installation.source,
      bin: installation.executablePath,
      args,
      env,
      version: installation.version,
      isCli,
      profileDir: this.profileDir,
      processTempDir,
      authMethod: config.authMethod,
    };
  }

  /** 安全回收单个临时目录（不阻塞主流程）。 */
  removeProcessTempDir(dir: string | null | undefined): void {
    if (!dir) return;
    try {
      const resolved = path.resolve(dir);
      const base = path.resolve(this.tempDir);
      if (!resolved.startsWith(`${base}${path.sep}`)) return;
      void fsp.rm(resolved, { recursive: true, force: true }).catch(() => {});
    } catch {
      /* best effort */
    }
  }

  /**
   * 清理登录校验 / 模型探针这类一次性会话留下的本地轨迹与 brain 目录
   * （核对 `.meta.cwd === expectedCwd` 后才删除，绝不误伤正常会话）。
   */
  removeDisposableSessionFiles(sessionId: string | null | undefined, expectedCwd: string): void {
    const sid = sessionId?.trim() ?? "";
    if (!sid || !/^[A-Za-z0-9-]{8,64}$/.test(sid)) return;
    try {
      const base = path.join(this.acpDir, "conversations", sid);
      const metaPath = `${base}.meta`;
      if (!fs.existsSync(metaPath)) return;
      const meta = JSON.parse(fs.readFileSync(metaPath, "utf8")) as { cwd?: unknown };
      if (typeof meta.cwd !== "string" || path.resolve(meta.cwd) !== path.resolve(expectedCwd)) {
        return;
      }
      for (const suffix of [".db", ".db-wal", ".db-shm", ".db-journal", ".meta"]) {
        fs.rmSync(`${base}${suffix}`, { force: true });
      }
      fs.rmSync(path.join(this.acpDir, "brain", sid), { recursive: true, force: true });
    } catch {
      /* best effort */
    }
  }

  /** 清理历史遗留的临时目录与上次残留的 `tmp.old-*`（移开后异步删除，不拖慢启动）。 */
  retireRuntimeTempDir(): void {
    try {
      const parent = path.dirname(this.tempDir);
      const prefix = `${path.basename(this.tempDir)}.old-`;
      if (fs.existsSync(this.tempDir)) {
        const retired = path.join(parent, `${prefix}${Date.now()}-${Math.random().toString(16).slice(2, 8)}`);
        fs.renameSync(this.tempDir, retired);
        fs.mkdirSync(this.tempDir, { recursive: true, mode: 0o700 });
      }
      if (fs.existsSync(parent)) {
        for (const entry of fs.readdirSync(parent)) {
          if (!entry.startsWith(prefix)) continue;
          void fsp.rm(path.join(parent, entry), { recursive: true, force: true }).catch(() => {});
        }
      }
    } catch {
      /* best effort */
    }
  }

  private detectLinuxCaBundle(env: NodeJS.ProcessEnv): string | undefined {
    if (this.platform !== "linux") return undefined;
    const candidates = [
      env.NIX_SSL_CERT_FILE,
      "/etc/ssl/certs/ca-bundle.crt",
      "/etc/ssl/certs/ca-certificates.crt",
      "/etc/pki/tls/certs/ca-bundle.crt",
      "/etc/ssl/cert.pem",
    ];
    for (const candidate of candidates) {
      if (candidate && path.isAbsolute(candidate) && fs.existsSync(candidate)) {
        return candidate;
      }
    }
    return undefined;
  }

  /**
   * 桥接宿主机 `~/.gemini` 的全局 skills、rules、plugins、GEMINI.md、AGENTS.md、skills.json、
   * mcp_config.json、config.json 插件元数据与沙盒权限白名单到独立 profile
   * （对齐上游 #39531 / #39765 / #55557 以及旧 shadowHome 插件/沙盒桥接逻辑）。
   */
  syncUserConfigIntoProfile(): void {
    this.linkUserConfigIntoProfile();
  }

  private linkUserConfigIntoProfile(): void {
    const userGemini = path.join(this.userHome, ".gemini");
    if (path.resolve(this.profileDir) === path.resolve(userGemini)) return;

    const dirPairs = [
      [path.join(this.profileDir, "config", "skills"), path.join(userGemini, "config", "skills")],
      [path.join(this.profileDir, "config", "rules"), path.join(userGemini, "config", "rules")],
      [path.join(this.profileDir, "config", "plugins"), path.join(userGemini, "config", "plugins")],
      [path.join(this.profileDir, "rules"), path.join(userGemini, "rules")],
      [path.join(this.profileDir, "skills"), path.join(userGemini, "skills")],
      [path.join(this.profileDir, "antigravity-cli", "skills"), path.join(userGemini, "antigravity-cli", "skills")],
      [path.join(this.profileDir, "antigravity-acp", "skills"), path.join(userGemini, "antigravity-cli", "skills")],
      [path.join(this.profileDir, "antigravity-acp", "agents"), path.join(userGemini, "antigravity-cli", "agents")],
      [path.join(this.profileDir, "antigravity-acp", "commands"), path.join(userGemini, "antigravity-cli", "commands")],
      [path.join(this.profileDir, "antigravity-acp", "rules"), path.join(userGemini, "antigravity-cli", "rules")],
    ] as const;

    const dirKind = this.platform === "win32" ? "junction" : "dir";
    for (const [linkPath, targetPath] of dirPairs) {
      this.syncSymlink(linkPath, targetPath, dirKind);
    }

    const filePairs = [
      [path.join(this.profileDir, "GEMINI.md"), path.join(userGemini, "GEMINI.md")],
      [path.join(this.profileDir, "AGENTS.md"), path.join(userGemini, "AGENTS.md")],
      [path.join(this.profileDir, "config", "skills.json"), path.join(userGemini, "config", "skills.json")],
      [path.join(this.profileDir, "config", "hooks.json"), path.join(userGemini, "config", "hooks.json")],
      [path.join(this.profileDir, "config", "mcp_config.json"), path.join(userGemini, "config", "mcp_config.json")],
    ] as const;

    for (const [linkPath, targetPath] of filePairs) {
      this.syncSymlink(linkPath, targetPath, "file");
    }

    // 幂等合并宿主 config.json 的 plugins 元数据（只增不覆写）及三层沙盒权限白名单。
    syncHostPluginConfigsForGeminiDir(this.profileDir, this.userHome);
    applySandboxAllowRulesForGeminiDir(this.profileDir, "antigravity-acp", this.userHome);
  }

  private syncSymlink(linkPath: string, targetPath: string, kind: "dir" | "junction" | "file"): void {
    try {
      const parentDir = path.dirname(linkPath);
      // 若父目录（如 config/）已被用户替换成自定义软链，则不穿越它修改子项（对齐 t3code #59029）。
      if (parentDir !== this.profileDir) {
        try {
          if (fs.lstatSync(parentDir).isSymbolicLink()) return;
        } catch {
          /* parent does not exist yet */
        }
      }

      if (!fs.existsSync(targetPath)) {
        try {
          if (
            fs.lstatSync(linkPath).isSymbolicLink() &&
            samePathForPlatform(
              normalizeLinkTarget(linkPath, fs.readlinkSync(linkPath)),
              targetPath,
            )
          ) {
            removeLinkSync(linkPath);
          }
        } catch {
          /* not present */
        }
        return;
      }

      let replacePlaceholderFile = false;
      try {
        const stat = fs.lstatSync(linkPath);
        if (stat.isSymbolicLink()) {
          // 保留用户自定义的相对/绝对软链，不再用 path.resolve 对比并覆盖（#59029）。
          return;
        }
        if (kind !== "file" && stat.isDirectory()) {
          if (fs.readdirSync(linkPath).length === 0) {
            fs.rmdirSync(linkPath);
          } else {
            // profile 内已有非空真实目录时，按子项补齐宿主软链并清理失效宿主软链，不覆盖本地条目
            syncHostDirectoryChildren(linkPath, targetPath);
            return;
          }
        } else if (kind === "file" && stat.isFile() && stat.size === 0) {
          // agy 启动时会在无链接的空 profile 中写下 0 字节占位文件（如 mcp_config.json），可安全替换
          replacePlaceholderFile = true;
        } else {
          return;
        }
      } catch {
        /* does not exist yet */
      }
      if (replacePlaceholderFile) {
        fs.unlinkSync(linkPath);
      }
      fs.mkdirSync(parentDir, { recursive: true });
      if (kind === "file") {
        createFileLinkOrHardlinkSync(targetPath, linkPath);
      } else {
        fs.symlinkSync(targetPath, linkPath, kind);
      }
    } catch {
      /* non-fatal */
    }
  }
}

function writeJsonAtomicSync(
  filePath: string,
  payload: unknown,
  platform: NodeJS.Platform,
): void {
  const dir = path.dirname(filePath);
  fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
  const tmpPath = `${filePath}.${process.pid}.${Date.now()}.tmp`;
  try {
    fs.writeFileSync(tmpPath, `${JSON.stringify(payload, null, 2)}\n`, { mode: 0o600 });
    if (platform !== "win32") {
      try {
        fs.chmodSync(tmpPath, 0o600);
      } catch {
        /* ignore */
      }
    }
    fs.renameSync(tmpPath, filePath);
  } catch (err) {
    try {
      fs.rmSync(tmpPath, { force: true });
    } catch {
      /* ignore */
    }
    throw err;
  }
}

async function writeJsonAtomicAsync(
  filePath: string,
  payload: unknown,
  platform: NodeJS.Platform,
): Promise<void> {
  const dir = path.dirname(filePath);
  await fsp.mkdir(dir, { recursive: true, mode: 0o700 });
  const tmpPath = `${filePath}.${process.pid}.${Date.now()}.tmp`;
  try {
    await fsp.writeFile(tmpPath, `${JSON.stringify(payload, null, 2)}\n`, { mode: 0o600 });
    if (platform !== "win32") {
      await fsp.chmod(tmpPath, 0o600).catch(() => {});
    }
    await fsp.rename(tmpPath, filePath);
  } catch (err) {
    await fsp.rm(tmpPath, { force: true }).catch(() => {});
    throw err;
  }
}

function probeBinarySemver(executablePath: string): string | null {
  try {
    const prepared = prepareCommandForSpawn(executablePath, ["--version"]);
    const out = execFileSync(prepared.command, prepared.args, {
      encoding: "utf8",
      timeout: 2_500,
      stdio: ["ignore", "pipe", "pipe"],
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    });
    const match = /\b(\d+\.\d+\.\d+)\b/.exec(out);
    return match?.[1] ?? null;
  } catch {
    return null;
  }
}

function defaultDiscoverPathAgy(
  platform: NodeJS.Platform,
): { readonly executablePath: string; readonly version: string | null } | null {
  const names = platform === "win32" ? ["agy.exe", "antigravity.exe"] : ["agy", "antigravity"];
  const pathEnv = process.env.PATH ?? "";
  const sep = platform === "win32" ? ";" : ":";
  const dirs = pathEnv.split(sep).filter(Boolean);
  for (const dir of dirs) {
    for (const name of names) {
      const candidate = path.join(dir, name);
      if (!isExecutableFile(candidate)) continue;
      const version = probeBinarySemver(candidate);
      if (!version || compareVersions(version, ANTIGRAVITY_MIN_SUPPORTED_VERSION) < 0) {
        continue;
      }
      return { executablePath: candidate, version };
    }
  }
  return null;
}

function findSafeExtractedFile(extractRoot: string, filename: string): string | null {
  const realRoot = fs.realpathSync(extractRoot);
  const found = findFileRecursive(realRoot, filename);
  if (!found) return null;
  const stat = fs.lstatSync(found);
  if (!stat.isFile() || stat.isSymbolicLink()) return null;
  const realTarget = fs.realpathSync(found);
  if (!realTarget.startsWith(`${realRoot}${path.sep}`)) return null;
  return realTarget;
}

function findFileRecursive(dir: string, filename: string, depth = 0): string | null {
  if (depth > 4) return null;
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  for (const entry of entries) {
    if (entry.isSymbolicLink()) continue;
    const full = path.join(dir, entry.name);
    if (entry.isFile() && entry.name === filename) return full;
    if (entry.isDirectory()) {
      const nested = findFileRecursive(full, filename, depth + 1);
      if (nested) return nested;
    }
  }
  return null;
}

async function defaultExtractArchive(
  archivePath: string,
  destDir: string,
  format: "tar.gz" | "executable",
  signal?: AbortSignal,
): Promise<void> {
  if (signal?.aborted) {
    throw new Error("安装已取消");
  }
  if (format === "executable") {
    await fsp.copyFile(archivePath, path.join(destDir, path.basename(archivePath)));
    return;
  }
  await execFileAsync("tar", ["-xzf", archivePath, "-C", destDir], { timeout: 180_000, signal });
}

async function defaultValidateExtractedBinary(
  executablePath: string,
  signal?: AbortSignal,
): Promise<void> {
  if (signal?.aborted) {
    throw new Error("安装已取消");
  }
  try {
    const env = { ...process.env, AGY_CLI_DISABLE_AUTO_UPDATE: "true" };
    const prepared = prepareCommandForSpawn(executablePath, ["--version"], { env });
    await execFileAsync(prepared.command, prepared.args, {
      timeout: 15_000,
      signal,
      env,
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    });
  } catch (err) {
    const detail = err instanceof Error ? err.message : String(err ?? "");
    throw new Error(`下载的 Antigravity 二进制校验失败（已保留原有版本）: ${detail}`);
  }
}
