import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { promisify } from "node:util";

import { compareVersions } from "../update.ts";
import { ANTIGRAVITY_AUTH_BROWSER_MARKER } from "./AgyAcpProcess.ts";
import { stripAgyHostAuthEnv } from "./shadowHome.ts";

const execFileAsync = promisify(execFile);

/**
 * Antigravity 官方 ACP Registry 托管运行时管理服务（参考 T3 Code `antigravityRelease.ts` +
 * `AntigravityInstallation.ts` + `antigravityAuthSupport.ts`）。
 *
 * 设计要点：
 * - 单实例架构：彻底摆脱多账号影子 HOME，所有运行态收拢在 `<dataDir>/antigravity/` 下；
 * - 默认优先使用托管版 `agy_acp_server.par` + `localharness_external`，也支持用户手动指定
 *   `binaryPath`（既可指向手动下载的 `agy_acp_server.par`，也可指向系统 `agy` CLI）；
 * - 凭据隔离：API Key 单独存在 `0o600` 的 `secret.json`，接口只暴露 `hasApiKey: boolean`，绝不明文回传；
 * - 完整下载校验：流式下载带实时进度、SHA-256 严格核验、解压后二次检查二进制与 harness、原子切换。
 */

export const ANTIGRAVITY_MANAGED_VERSION = "1.4.5";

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

export interface AntigravityReleaseAsset {
  readonly version: string;
  readonly url: string;
  readonly sha256: string;
  readonly archiveBytes: number;
  readonly executable: { readonly name: string; readonly bytes: number };
  readonly harness: { readonly name: string; readonly bytes: number };
}

const RELEASE_ASSETS = new Map<string, AntigravityReleaseAsset>([
  [
    "darwin-arm64",
    {
      version: ANTIGRAVITY_MANAGED_VERSION,
      url: "https://dl.google.com/agy-extensions/releases/macos/agy-acp-server-1.4.5-darwin-arm64.zip",
      sha256: "886fff7767d08994ca39eb02c3d01a7532c7325a94aa33aaf52d52068733284f",
      archiveBytes: 97_923_855,
      executable: { name: "agy_acp_server.par", bytes: 178_915_920 },
      harness: { name: "localharness_external", bytes: 122_957_936 },
    },
  ],
  [
    "darwin-x64",
    {
      version: ANTIGRAVITY_MANAGED_VERSION,
      url: "https://dl.google.com/agy-extensions/releases/macos/agy-acp-server-1.4.5-darwin-x86_64.zip",
      sha256: "b39f3573c03b9acb9df028853f647527f1f3133f32bd77e78b796e48a205114a",
      archiveBytes: 103_577_295,
      executable: { name: "agy_acp_server.par", bytes: 183_127_600 },
      harness: { name: "localharness_external", bytes: 127_612_208 },
    },
  ],
  [
    "linux-x64",
    {
      version: ANTIGRAVITY_MANAGED_VERSION,
      url: "https://dl.google.com/agy-extensions/releases/linux/agy-acp-server-1.4.5-linux-x86_64.zip",
      sha256: "923923a0d7dc8073f66cc6f78647a3107e3a7ee2b7e1a24df8b3927b5188013b",
      archiveBytes: 321_783_181,
      executable: { name: "agy_acp_server.par", bytes: 826_226_766 },
      harness: { name: "localharness_external", bytes: 133_926_136 },
    },
  ],
  [
    "linux-arm64",
    {
      version: ANTIGRAVITY_MANAGED_VERSION,
      url: "https://dl.google.com/agy-extensions/releases/linux/agy-acp-server-1.4.5-linux-arm64.zip",
      sha256: "7d64246633ae094f67e3bbcd2d679e89048f91346d5339313336e7483f40f056",
      archiveBytes: 307_829_008,
      executable: { name: "agy_acp_server.par", bytes: 831_194_025 },
      harness: { name: "localharness_external", bytes: 127_512_832 },
    },
  ],
  [
    "win32-x64",
    {
      version: ANTIGRAVITY_MANAGED_VERSION,
      url: "https://dl.google.com/agy-extensions/releases/windows/agy-acp-server-1.4.5-windows-x86_64.zip",
      sha256: "d24f4c73c9f96d4f44384e281c855a56c72d8eaa9c5b0fad7ccb1635c6b63f50",
      archiveBytes: 100_423_655,
      executable: { name: "agy_acp_server.exe", bytes: 55_839_864 },
      harness: { name: "localharness_external.exe", bytes: 147_843_736 },
    },
  ],
  [
    "win32-arm64",
    {
      version: ANTIGRAVITY_MANAGED_VERSION,
      url: "https://dl.google.com/agy-extensions/releases/windows/agy-acp-server-1.4.5-windows-arm64.zip",
      sha256: "ab0a9aac8349e08ef289be6d16da8f89e3abe60eba5158032ef78c4a1220261c",
      archiveBytes: 102_703_121,
      executable: { name: "agy_acp_server.exe", bytes: 62_293_488 },
      harness: { name: "localharness_external.exe", bytes: 139_322_008 },
    },
  ],
]);

export function resolveAntigravityReleaseAsset(
  platform: NodeJS.Platform = process.platform,
  arch: string = process.arch,
): AntigravityReleaseAsset | null {
  return RELEASE_ASSETS.get(`${platform}-${arch}`) ?? null;
}

/** 1.4.2~1.4.5 会在工作区写入 `skills/system/run-workflow/SKILL.md`，除非显式禁用 `run_workflow`。 */
export function antigravityNeedsDisableRunWorkflow(version: string | null | undefined): boolean {
  if (!version) return false;
  return compareVersions(version, "1.4.2") >= 0 && compareVersions(version, "1.4.5") <= 0;
}

/** 判断二进制路径是否是 `agy` CLI（自带 harness，用 `agy acp` 启动）。 */
export function isAgyCliBinaryName(binPath: string): boolean {
  const base = path.basename(binPath.trim());
  return /^(?:agy|antigravity)(?:\.(?:exe|cmd|bat))?$/i.test(base);
}

export interface AntigravityManagedConfig {
  /** 空字符串表示默认使用托管版 `agy_acp_server.par`；非空表示手动指定的二进制路径。 */
  readonly binaryPath: string;
  readonly authMethod: AntigravityAuthMethod;
  readonly gcpProject: string;
  readonly gcpLocation: string;
}

export interface AntigravityManagedConfigUpdate {
  readonly binaryPath?: string;
  readonly authMethod?: AntigravityAuthMethod;
  readonly apiKey?: string | null;
  readonly gcpProject?: string;
  readonly gcpLocation?: string;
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
  readonly source: "managed" | "custom";
  readonly executablePath: string;
  /** null 表示 `agy` CLI（通过 `agy acp` 启动）；非 null 表示独立 `agy_acp_server.par` 对应的 harness 路径。 */
  readonly harnessPath: string | null;
  readonly version: string | null;
}

export interface AntigravityRuntimeStatusSnapshot {
  readonly source: "managed" | "custom" | "uninstalled";
  readonly installed: boolean;
  readonly managedInstalled: boolean;
  readonly managedVersion: string;
  readonly activeVersion: string | null;
  readonly executablePath: string | null;
  readonly harnessPath: string | null;
  readonly profileDir: string;
  readonly signedIn: boolean;
  readonly platformSupported: boolean;
  readonly downloadBytes: number | null;
  readonly config: AntigravityPublicConfig;
  readonly install: AntigravityInstallProgress;
  readonly configIssue: string | null;
}

export interface AntigravitySpawnSpec {
  readonly source: "managed" | "custom";
  readonly bin: string;
  readonly args: readonly string[];
  readonly env: NodeJS.ProcessEnv;
  readonly version: string | null;
  readonly isCli: boolean;
  readonly profileDir: string;
  readonly authMethod: AntigravityAuthMethod;
}

const DEFAULT_CONFIG: AntigravityManagedConfig = {
  binaryPath: "",
  authMethod: "oauth-personal",
  gcpProject: "",
  gcpLocation: "",
};

const BROWSER_HELPER_SOURCE =
  `process.stderr.on("error",()=>process.exit(0)).write(` +
  `"${ANTIGRAVITY_AUTH_BROWSER_MARKER}"+JSON.stringify(process.argv[1])+"\\n",` +
  `()=>process.exit(0))`;

function quoteBrowserArg(value: string): string {
  return `'${value.replaceAll("'", `'"'"'`)}'`;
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
      return apiKey || (config.gcpProject && config.gcpLocation)
        ? null
        : "Agent Platform / Vertex AI 认证需要填写 API Key，或同时填写 GCP Project 与 Location。";
  }
}

export interface AntigravityManagedRuntimeOptions {
  readonly dataDir: string;
  readonly platform?: NodeJS.Platform;
  readonly arch?: string;
  readonly nodeExecutablePath?: string;
  readonly userHome?: string;
  /** 测试可注入自定义 release 清单或 fetch/unzip 实现。 */
  readonly resolveAsset?: (platform: NodeJS.Platform, arch: string) => AntigravityReleaseAsset | null;
  readonly fetchImpl?: typeof fetch;
  readonly extractZip?: (zipPath: string, destDir: string) => Promise<void>;
  /** 卸载或修改认证方式前，由调用方停止所有正在运行的 agy 会话进程。 */
  readonly onBeforeRuntimeStop?: () => Promise<void> | void;
}

export class AntigravityManagedRuntimeService {
  readonly rootDir: string;
  readonly runtimeDir: string;
  readonly profileDir: string;
  readonly acpDir: string;
  readonly tokenPath: string;
  readonly tempDir: string;
  private readonly configPath: string;
  private readonly secretPath: string;
  private readonly platform: NodeJS.Platform;
  private readonly arch: string;
  private readonly nodeExecutablePath: string;
  private readonly userHome: string;
  private readonly resolveAsset: (platform: NodeJS.Platform, arch: string) => AntigravityReleaseAsset | null;
  private readonly fetchImpl: typeof fetch;
  private readonly extractZipImpl: (zipPath: string, destDir: string) => Promise<void>;
  private readonly onBeforeRuntimeStop?: () => Promise<void> | void;

  private installAbort: AbortController | null = null;
  private installPromise: Promise<AntigravityRuntimeStatusSnapshot> | null = null;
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
    this.tempDir = path.join(this.acpDir, "tmp");
    this.configPath = path.join(this.rootDir, "config.json");
    this.secretPath = path.join(this.rootDir, "secret.json");
    this.platform = options.platform ?? process.platform;
    this.arch = options.arch ?? process.arch;
    this.nodeExecutablePath = options.nodeExecutablePath ?? process.execPath;
    this.userHome = options.userHome ?? os.homedir();
    this.resolveAsset = options.resolveAsset ?? resolveAntigravityReleaseAsset;
    this.fetchImpl = options.fetchImpl ?? globalThis.fetch;
    this.extractZipImpl = options.extractZip ?? defaultExtractZip;
    this.onBeforeRuntimeStop = options.onBeforeRuntimeStop;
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
    const prev = this.getConfig();
    if (patch.authMethod !== undefined && !VALID_ANTIGRAVITY_AUTH_METHODS.has(patch.authMethod)) {
      throw new Error(`不支持的认证方式: ${String(patch.authMethod)}`);
    }
    const next: AntigravityManagedConfig = {
      binaryPath: patch.binaryPath !== undefined ? patch.binaryPath.trim() : prev.binaryPath,
      authMethod: patch.authMethod ?? prev.authMethod,
      gcpProject: patch.gcpProject !== undefined ? patch.gcpProject.trim() : prev.gcpProject,
      gcpLocation: patch.gcpLocation !== undefined ? patch.gcpLocation.trim() : prev.gcpLocation,
    };
    const runtimeChanged =
      next.binaryPath !== prev.binaryPath ||
      next.authMethod !== prev.authMethod ||
      next.gcpProject !== prev.gcpProject ||
      next.gcpLocation !== prev.gcpLocation ||
      patch.apiKey !== undefined;

    if (runtimeChanged) {
      await this.onBeforeRuntimeStop?.();
    }

    fs.mkdirSync(this.rootDir, { recursive: true, mode: 0o700 });
    fs.writeFileSync(this.configPath, `${JSON.stringify(next, null, 2)}\n`, { mode: 0o600 });

    if (patch.apiKey !== undefined) {
      const cleanedKey = (patch.apiKey ?? "").trim();
      if (cleanedKey) {
        fs.writeFileSync(this.secretPath, `${JSON.stringify({ apiKey: cleanedKey })}\n`, { mode: 0o600 });
        if (this.platform !== "win32") {
          try {
            fs.chmodSync(this.secretPath, 0o600);
          } catch {
            /* ignore */
          }
        }
      } else {
        fs.rmSync(this.secretPath, { force: true });
      }
    }

    return this.getStatus();
  }

  clearCredentials(): void {
    fs.rmSync(this.tokenPath, { force: true });
    fs.rmSync(this.secretPath, { force: true });
  }

  hasSavedCredentials(): boolean {
    const config = this.getConfig();
    const apiKey = this.getApiKey();
    if (config.authMethod === "gemini-api-key") return apiKey.length > 0;
    if (config.authMethod === "agent-platform") {
      return apiKey.length > 0 || (config.gcpProject.length > 0 && config.gcpLocation.length > 0);
    }
    try {
      const stat = fs.statSync(this.tokenPath);
      return stat.isFile() && stat.size > 2;
    } catch {
      return false;
    }
  }

  private managedVersionDir(version = ANTIGRAVITY_MANAGED_VERSION): string {
    return path.join(this.runtimeDir, version);
  }

  private resolveManagedInstallation(): AntigravityResolvedInstallation | null {
    const asset = this.resolveAsset(this.platform, this.arch);
    if (!asset) return null;
    const versionDir = this.managedVersionDir(asset.version);
    const executablePath = path.join(versionDir, asset.executable.name);
    const harnessPath = path.join(versionDir, asset.harness.name);
    if (!isExecutableFile(executablePath) || !isExecutableFile(harnessPath)) {
      return null;
    }
    return {
      source: "managed",
      executablePath,
      harnessPath,
      version: asset.version,
    };
  }

  /**
   * 解析当前生效的 Antigravity 二进制：
   * 1. 若用户显式设置了 `binaryPath`，优先校验并使用它；
   * 2. 否则默认使用托管下载的 `agy_acp_server.par` + `localharness_external`。
   */
  resolveInstallation(): AntigravityResolvedInstallation | null {
    const config = this.getConfig();
    if (config.binaryPath) {
      const customBin = path.resolve(config.binaryPath);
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
        version: ANTIGRAVITY_MANAGED_VERSION,
      };
    }
    return this.resolveManagedInstallation();
  }

  getStatus(): AntigravityRuntimeStatusSnapshot {
    const asset = this.resolveAsset(this.platform, this.arch);
    const managed = this.resolveManagedInstallation();
    const active = this.resolveInstallation();
    const config = this.getConfig();
    const publicConfig = this.getPublicConfig();

    return {
      source: active ? active.source : "uninstalled",
      installed: active !== null,
      managedInstalled: managed !== null,
      managedVersion: asset?.version ?? ANTIGRAVITY_MANAGED_VERSION,
      activeVersion: active?.version ?? null,
      executablePath: active?.executablePath ?? null,
      harnessPath: active?.harnessPath ?? null,
      profileDir: this.profileDir,
      signedIn: this.hasSavedCredentials(),
      platformSupported: asset !== null,
      downloadBytes: asset?.archiveBytes ?? null,
      config: publicConfig,
      install: { ...this.installProgress },
      configIssue: validateAntigravityAuthConfig(config, this.getApiKey()),
    };
  }

  /** 开始下载、校验 SHA-256 并安装官方托管版 `agy_acp_server.par`。并发调用共享同一次安装任务。 */
  startInstall(): Promise<AntigravityRuntimeStatusSnapshot> {
    if (this.installPromise) return this.installPromise;
    const asset = this.resolveAsset(this.platform, this.arch);
    if (!asset) {
      throw new Error(`当前平台 (${this.platform}-${this.arch}) 暂不支持官方 Antigravity 托管运行时。`);
    }
    const existing = this.resolveManagedInstallation();
    if (existing) {
      this.installProgress = {
        phase: "ready",
        downloadedBytes: asset.archiveBytes,
        totalBytes: asset.archiveBytes,
        percent: 100,
        message: `托管运行时 v${asset.version} 已就绪`,
      };
      return Promise.resolve(this.getStatus());
    }

    const abort = new AbortController();
    this.installAbort = abort;
    this.installProgress = {
      phase: "downloading",
      downloadedBytes: 0,
      totalBytes: asset.archiveBytes,
      percent: 0,
      message: `正在下载 Antigravity 托管运行时 v${asset.version}...`,
    };

    const task = this.runInstall(asset, abort.signal)
      .then(() => {
        this.installProgress = {
          phase: "ready",
          downloadedBytes: asset.archiveBytes,
          totalBytes: asset.archiveBytes,
          percent: 100,
          message: `托管运行时 v${asset.version} 安装完成`,
        };
        return this.getStatus();
      })
      .catch((err: unknown) => {
        const cancelled = abort.signal.aborted;
        const detail = err instanceof Error ? err.message : String(err);
        this.installProgress = {
          phase: cancelled ? "idle" : "error",
          downloadedBytes: 0,
          totalBytes: asset.archiveBytes,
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

  private async runInstall(asset: AntigravityReleaseAsset, signal: AbortSignal): Promise<void> {
    await fsp.mkdir(this.runtimeDir, { recursive: true, mode: 0o700 });
    const stageDir = await fsp.mkdtemp(path.join(this.runtimeDir, ".install-"));
    const zipPath = path.join(stageDir, "release.zip");
    const extractDir = path.join(stageDir, "extracted");

    try {
      const response = await this.fetchImpl(asset.url, { signal });
      if (!response.ok || !response.body) {
        throw new Error(`下载失败 (HTTP ${response.status})`);
      }

      const contentLengthHeader = Number(response.headers.get("content-length") ?? "");
      const totalBytes =
        Number.isFinite(contentLengthHeader) && contentLengthHeader > 0
          ? contentLengthHeader
          : asset.archiveBytes;
      const hash = crypto.createHash("sha256");
      const out = fs.createWriteStream(zipPath, { mode: 0o600 });
      let downloaded = 0;

      const bodyStream = Readable.fromWeb(response.body as Parameters<typeof Readable.fromWeb>[0]);
      await new Promise<void>((resolve, reject) => {
        const onAbort = () => {
          bodyStream.destroy(new Error("安装已取消"));
          out.destroy();
          reject(new Error("安装已取消"));
        };
        signal.addEventListener("abort", onAbort, { once: true });
        bodyStream.on("data", (chunk: Buffer) => {
          hash.update(chunk);
          downloaded += chunk.length;
          const percent = totalBytes > 0 ? Math.min(99, Math.round((downloaded / totalBytes) * 100)) : 0;
          this.installProgress = {
            phase: "downloading",
            downloadedBytes: downloaded,
            totalBytes,
            percent,
            message: `正在下载 v${asset.version} (${percent}%)...`,
          };
        });
        bodyStream.on("error", (err) => {
          signal.removeEventListener("abort", onAbort);
          reject(err);
        });
        out.on("error", (err) => {
          signal.removeEventListener("abort", onAbort);
          reject(err);
        });
        out.on("finish", () => {
          signal.removeEventListener("abort", onAbort);
          resolve();
        });
        bodyStream.pipe(out);
      });

      this.installProgress = {
        phase: "verifying",
        downloadedBytes: downloaded,
        totalBytes,
        percent: 99,
        message: "正在校验 SHA-256 摘要...",
      };
      const digest = hash.digest("hex");
      if (digest !== asset.sha256) {
        throw new Error(`SHA-256 校验失败（期望 ${asset.sha256.slice(0, 12)}…，实际 ${digest.slice(0, 12)}…）`);
      }

      this.installProgress = {
        phase: "extracting",
        downloadedBytes: downloaded,
        totalBytes,
        percent: 99,
        message: "正在解压运行时文件...",
      };
      await fsp.mkdir(extractDir, { recursive: true, mode: 0o700 });
      await this.extractZipImpl(zipPath, extractDir);

      const execFile = findFileRecursive(extractDir, asset.executable.name);
      const harnessFile = findFileRecursive(extractDir, asset.harness.name);
      if (!execFile || !harnessFile) {
        throw new Error(`压缩包缺少必要文件 (${asset.executable.name} 或 ${asset.harness.name})`);
      }

      const finalDir = this.managedVersionDir(asset.version);
      const readyDir = path.join(stageDir, "ready");
      await fsp.mkdir(readyDir, { recursive: true, mode: 0o755 });
      await fsp.rename(execFile, path.join(readyDir, asset.executable.name));
      await fsp.rename(harnessFile, path.join(readyDir, asset.harness.name));
      if (this.platform !== "win32") {
        await fsp.chmod(path.join(readyDir, asset.executable.name), 0o755);
        await fsp.chmod(path.join(readyDir, asset.harness.name), 0o755);
      }

      await fsp.rm(finalDir, { recursive: true, force: true });
      await fsp.rename(readyDir, finalDir);
    } finally {
      await fsp.rm(stageDir, { recursive: true, force: true }).catch(() => {});
    }
  }

  /**
   * 准备独立 `GEMINI_HOME` profile 目录、写 `settings.json`、桥接用户全局 skills，
   * 并返回启动托管进程所需的完整干净环境变量与参数。
   */
  prepareSpawnSpec(
    cwd: string,
    extraEnv?: Readonly<Record<string, string>>,
  ): AntigravitySpawnSpec {
    const installation = this.resolveInstallation();
    if (!installation) {
      const cfg = this.getConfig();
      if (cfg.binaryPath) {
        throw new Error(
          `自定义的 Antigravity 二进制不可用 (${cfg.binaryPath})：请确认文件可执行且同目录下存在 localharness_external（agy CLI 除外）。`,
        );
      }
      throw new Error(
        `Antigravity 托管运行时 (v${ANTIGRAVITY_MANAGED_VERSION}) 尚未安装，请先调用安装接口或指定自定义二进制路径。`,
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

    const settingsPayload: Record<string, unknown> = {
      auth: { type: config.authMethod },
    };
    if (config.gcpProject || config.gcpLocation) {
      settingsPayload.gcp = {
        ...(config.gcpProject ? { project: config.gcpProject } : {}),
        ...(config.gcpLocation ? { location: config.gcpLocation } : {}),
      };
    }
    fs.writeFileSync(
      path.join(this.acpDir, "settings.json"),
      `${JSON.stringify(settingsPayload)}\n`,
      { mode: 0o600 },
    );

    this.linkUserSkillsIntoProfile();

    const baseClean = stripAgyHostAuthEnv(process.env);
    const credentialEnv: Record<string, string> =
      config.authMethod === "gemini-api-key" && apiKey
        ? { GEMINI_API_KEY: apiKey }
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

    const env: NodeJS.ProcessEnv = {
      ...baseClean,
      ...credentialEnv,
      ...(caBundlePath && !baseClean.SSL_CERT_FILE && !baseClean.SSL_CERT_DIR
        ? { SSL_CERT_FILE: caBundlePath }
        : {}),
      GEMINI_HOME: this.profileDir,
      AGY_ACP_FORCE_FILE_STORAGE: "1",
      BROWSER: browserCommand,
      PYTHONUNBUFFERED: "1",
      ...(this.platform === "win32"
        ? { TEMP: this.tempDir, TMP: this.tempDir }
        : { TMPDIR: this.tempDir }),
      ...(installation.harnessPath ? { ANTIGRAVITY_HARNESS_PATH: installation.harnessPath } : {}),
      ...(extraEnv ?? {}),
    };

    const isCli = installation.harnessPath === null;
    const args: readonly string[] = isCli
      ? ["acp"]
      : this.platform === "linux"
        ? ["--uid="]
        : [];

    return {
      source: installation.source,
      bin: installation.executablePath,
      args,
      env,
      version: installation.version,
      isCli,
      profileDir: this.profileDir,
      authMethod: config.authMethod,
    };
  }

  /** 清理 PyInstaller 遗留的旧临时解压目录（移开后异步删除，不拖慢启动）。 */
  retireRuntimeTempDir(): void {
    try {
      if (!fs.existsSync(this.tempDir)) return;
      const parent = path.dirname(this.tempDir);
      const retired = path.join(parent, `tmp.old-${Date.now()}-${Math.random().toString(16).slice(2, 8)}`);
      fs.renameSync(this.tempDir, retired);
      fs.mkdirSync(this.tempDir, { recursive: true, mode: 0o700 });
      void fsp.rm(retired, { recursive: true, force: true }).catch(() => {});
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

  /** 把宿主机 `~/.gemini/config/skills` 与 `~/.gemini/antigravity-cli/skills` 软链到独立 profile。 */
  private linkUserSkillsIntoProfile(): void {
    const pairs = [
      [path.join(this.profileDir, "config", "skills"), path.join(this.userHome, ".gemini", "config", "skills")],
      [
        path.join(this.profileDir, "antigravity-cli", "skills"),
        path.join(this.userHome, ".gemini", "antigravity-cli", "skills"),
      ],
    ] as const;

    for (const [linkPath, targetPath] of pairs) {
      try {
        if (!fs.existsSync(targetPath)) {
          try {
            if (fs.lstatSync(linkPath).isSymbolicLink()) fs.unlinkSync(linkPath);
          } catch {
            /* not present */
          }
          continue;
        }
        try {
          const stat = fs.lstatSync(linkPath);
          if (stat.isSymbolicLink()) {
            const existing = path.resolve(path.dirname(linkPath), fs.readlinkSync(linkPath));
            if (existing === path.resolve(targetPath)) continue;
            fs.unlinkSync(linkPath);
          } else if (stat.isDirectory()) {
            // 仅在空占位目录时删除后建软链；非空目录绝不误删
            if (fs.readdirSync(linkPath).length === 0) {
              fs.rmdirSync(linkPath);
            } else {
              continue;
            }
          } else {
            continue;
          }
        } catch {
          /* does not exist yet */
        }
        fs.mkdirSync(path.dirname(linkPath), { recursive: true });
        fs.symlinkSync(targetPath, linkPath, this.platform === "win32" ? "junction" : "dir");
      } catch {
        /* non-fatal */
      }
    }
  }
}

function findFileRecursive(dir: string, filename: string, depth = 0): string | null {
  if (depth > 4) return null;
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isFile() && entry.name === filename) return full;
    if (entry.isDirectory()) {
      const nested = findFileRecursive(full, filename, depth + 1);
      if (nested) return nested;
    }
  }
  return null;
}

async function defaultExtractZip(zipPath: string, destDir: string): Promise<void> {
  if (process.platform === "win32") {
    await execFileAsync(
      "powershell.exe",
      [
        "-NoProfile",
        "-NonInteractive",
        "-Command",
        `Expand-Archive -LiteralPath '${zipPath.replaceAll("'", "''")}' -DestinationPath '${destDir.replaceAll("'", "''")}' -Force`,
      ],
      { timeout: 180_000 },
    );
    return;
  }
  try {
    await execFileAsync("unzip", ["-qo", zipPath, "-d", destDir], { timeout: 180_000 });
  } catch {
    // 兜底使用 python3 内置 zipfile
    await execFileAsync(
      "python3",
      ["-m", "zipfile", "-e", zipPath, destDir],
      { timeout: 180_000 },
    );
  }
}
