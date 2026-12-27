import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  createDirectoryLinkSync,
  createFileLinkOrHardlinkSync,
  normalizeLinkTarget,
  removeLinkSync,
  samePathForPlatform,
} from "../platform.ts";

const DEFAULT_MAX_LOG_FILES = 60;
const DEFAULT_MAX_CRASH_FILES = 20;
const DEFAULT_PRUNE_INTERVAL_MS = 60 * 60_000;
/** agy 的 composite_token_storage 在 1h 内见到该时间戳文件后会跳过 GNOME Keyring（避免 5s 阻塞和跨账号串号），直读影子 HOME 文件 token。 */
const KEYRING_BYPASS_REFRESH_MS = 30 * 60_000;

const lastPrunedAt = new Map<string, number>();

export interface ShadowEnvOptions {
  readonly baseEnv?: NodeJS.ProcessEnv;
  readonly extraEnv?: Readonly<Record<string, string>>;
  /** 宿主机真实 HOME；默认取 baseEnv.HOME 或 os.homedir()。 */
  readonly hostHome?: string;
  /** 是否透传 Git / GitHub CLI 凭据与身份（默认 true，除非 KEYCODE_AGY_SHARE_GIT_AUTH=0）。 */
  readonly shareGitAuth?: boolean;
  /** 测试用：自定义路径存在性检查。 */
  readonly existsSync?: (targetPath: string) => boolean;
  /** 测试用：覆盖目标平台判断（默认 `process.platform`）。 */
  readonly platform?: NodeJS.Platform;
}

export interface PrepareShadowHomeOptions {
  readonly hostHome?: string;
  readonly extraEnv?: Readonly<Record<string, string>>;
  readonly shareGitAuth?: boolean;
  readonly maxLogFiles?: number;
  readonly maxCrashFiles?: number;
  readonly pruneIntervalMs?: number;
  /** 首次初始化影子 HOME 时是否从宿主复制非空 settings.json（默认 true）。 */
  readonly seedSettings?: boolean;
  /** 是否幂等合并构建工具链所需的沙盒权限（默认 true）。 */
  readonly sandboxPermissions?: boolean;
}

export interface PrepareShadowHomeResult {
  readonly linked: readonly string[];
  readonly seededSettings: boolean;
  readonly syncedPluginConfigs: number;
  readonly sandboxPermissionsAdded: number;
  readonly prunedLogs: number;
  readonly prunedCrashes: number;
}

function resolveHostHome(baseEnv: NodeJS.ProcessEnv, explicit?: string): string {
  const raw = explicit ?? baseEnv.HOME ?? os.homedir();
  return raw.trim();
}

function isGitAuthShared(
  baseEnv: NodeJS.ProcessEnv,
  extraEnv?: Readonly<Record<string, string>>,
  explicit?: boolean,
): boolean {
  if (explicit !== undefined) return explicit;
  const flag =
    extraEnv?.APSIS_AGY_SHARE_GIT_AUTH ??
    baseEnv.APSIS_AGY_SHARE_GIT_AUTH ??
    extraEnv?.KEYCODE_AGY_SHARE_GIT_AUTH ??
    baseEnv.KEYCODE_AGY_SHARE_GIT_AUTH;
  return flag !== "0";
}

/**
 * 启动 `agy acp` 前必须从宿主机环境剥离的变量：
 * - Google / Gemini / Vertex / GCP 凭据变量会覆盖影子 HOME 的个人 OAuth 登录；
 * - Electron / Crashpad 遗留变量会导致子进程误按 Node 模式启动或向 stderr 狂刷 Crashpad 报错。
 * 若调用方在 `extraEnv` 中显式传入同名键，仍会按 `extraEnv` 覆盖生效。
 */
export const AGY_STRIPPED_HOST_ENV_KEYS: ReadonlySet<string> = new Set([
  "GEMINI_API_KEY",
  "GOOGLE_API_KEY",
  "GOOGLE_APPLICATION_CREDENTIALS",
  "GOOGLE_CLOUD_PROJECT",
  "GOOGLE_CLOUD_LOCATION",
  "GOOGLE_CLOUD_QUOTA_PROJECT",
  "GOOGLE_GENAI_USE_VERTEXAI",
  "GCLOUD_PROJECT",
  "CLOUDSDK_CORE_PROJECT",
  "AGY_ACP_CCPA_PROJECT",
  "AGY_ACP_ENABLE_OAUTH",
  "AGY_ACP_FORCE_FILE_STORAGE",
  "GEMINI_HOME",
  "ANTIGRAVITY_HARNESS_PATH",
  "ELECTRON_RUN_AS_NODE",
  "CHROME_CRASHPAD_PIPE_NAME",
]);

/** 从宿主机环境剥离会污染 `agy acp` 认证与运行时的变量，并合并显式 `extraEnv`。 */
export function stripAgyHostAuthEnv(
  baseEnv: NodeJS.ProcessEnv = process.env,
  extraEnv?: Readonly<Record<string, string>>,
): NodeJS.ProcessEnv {
  const cleaned: NodeJS.ProcessEnv = {};
  for (const [key, value] of Object.entries(baseEnv)) {
    if (AGY_STRIPPED_HOST_ENV_KEYS.has(key)) continue;
    cleaned[key] = value;
  }
  return extraEnv ? { ...cleaned, ...extraEnv } : cleaned;
}

/**
 * 为影子 HOME 构造隔离且工具链可用的环境变量：
 * 1. 剥掉 4 个用户级 XDG_* 覆盖，确保 agy 不会顺着它们读回宿主 ~/.config 或 ~/.local；
 *    同时保留 XDG_RUNTIME_DIR，避免影响 systemd --user / dbus 等运行时通信。
 * 2. 剥掉宿主机 Google / Vertex / Electron 干扰变量，防止外部 API Key 覆盖影子账号 OAuth。
 * 3. 将不需按账号隔离的构建缓存、包管理器与（可选）Git/GH 凭据显式桥接回宿主机真实目录，
 *    避免每个影子 HOME 重复落盘几个 GB 缓存或丢失推送凭据。
 * 4. 强制把 HOME 钉在 shadowHome。
 */
export function buildShadowEnv(
  shadowHome: string,
  options: ShadowEnvOptions = {},
): NodeJS.ProcessEnv {
  const baseEnv = options.baseEnv ?? process.env;
  const {
    XDG_CONFIG_HOME: _config,
    XDG_DATA_HOME: _data,
    XDG_STATE_HOME: _state,
    XDG_CACHE_HOME: _cache,
    ...restWithoutXdg
  } = baseEnv;
  const rest = stripAgyHostAuthEnv(restWithoutXdg);

  const extraEnv = options.extraEnv ?? {};
  const hostHome = resolveHostHome(baseEnv, options.hostHome);
  const bridged = new Map<string, string>();

  if (hostHome && path.resolve(hostHome) !== path.resolve(shadowHome)) {
    const exists = options.existsSync ?? fs.existsSync;
    const setIfAvailable = (envKey: string, relPath: string): void => {
      if (baseEnv[envKey] !== undefined || extraEnv[envKey] !== undefined) return;
      const target = path.join(hostHome, relPath);
      if (exists(target)) {
        bridged.set(envKey, target);
      }
    };

    // 保留宿主机 mise 配置与数据目录：当 agy 是 mise shim 时，改写 HOME 会导致 mise 找不到全局 install（对齐 t3code #59033）。
    if ((options.platform ?? process.platform) !== "win32") {
      if (baseEnv.MISE_CONFIG_DIR === undefined && extraEnv.MISE_CONFIG_DIR === undefined) {
        const xdgCfg = baseEnv.XDG_CONFIG_HOME?.trim() || path.join(hostHome, ".config");
        const miseCfg = path.join(xdgCfg, "mise");
        if (exists(miseCfg)) bridged.set("MISE_CONFIG_DIR", miseCfg);
      }
      if (baseEnv.MISE_DATA_DIR === undefined && extraEnv.MISE_DATA_DIR === undefined) {
        const xdgData = baseEnv.XDG_DATA_HOME?.trim() || path.join(hostHome, ".local", "share");
        const miseData = path.join(xdgData, "mise");
        if (exists(miseData)) bridged.set("MISE_DATA_DIR", miseData);
      }
    }

    // 工具链与包管理器缓存（跨账号共享，避免各自重建几 GB）
    setIfAvailable("GRADLE_USER_HOME", ".gradle");
    setIfAvailable("ANDROID_USER_HOME", ".android");
    if (baseEnv.ANDROID_HOME === undefined && extraEnv.ANDROID_HOME === undefined) {
      const sdkHome = [path.join(hostHome, "Android", "Sdk"), "/opt/android-sdk"].find(exists);
      if (sdkHome) bridged.set("ANDROID_HOME", sdkHome);
    }
    setIfAvailable("npm_config_cache", ".npm");
    setIfAvailable("BUN_INSTALL", ".bun");
    setIfAvailable("NVM_DIR", ".nvm");
    setIfAvailable("PNPM_HOME", path.join(".local", "share", "pnpm"));
    setIfAvailable("CARGO_HOME", ".cargo");
    setIfAvailable("RUSTUP_HOME", ".rustup");
    setIfAvailable("PLAYWRIGHT_BROWSERS_PATH", path.join(".cache", "ms-playwright"));
    setIfAvailable("UV_CACHE_DIR", path.join(".cache", "uv"));
    setIfAvailable("PIP_CACHE_DIR", path.join(".cache", "pip"));
    setIfAvailable("GOPATH", "go");
    setIfAvailable("GOCACHE", path.join(".cache", "go-build"));
    // 本机直连 proxy.golang.org / sum.golang.org 完全不通（Google 系只走代理），
    // 沙盒内更是只能裸连，因此默认指向可达镜像；显式设置过的不覆盖。
    if (baseEnv.GOPROXY === undefined && extraEnv.GOPROXY === undefined) {
      bridged.set("GOPROXY", "https://goproxy.cn,direct");
    }

    // Git 身份与 gh 凭据按配置共享
    if (isGitAuthShared(baseEnv, extraEnv, options.shareGitAuth)) {
      setIfAvailable("GIT_CONFIG_GLOBAL", ".gitconfig");
      setIfAvailable("GH_CONFIG_DIR", path.join(".config", "gh"));
    }
  }

  // 禁止后台静默自更新，避免多账号/多会话争抢 updater/update.lock
  if (
    baseEnv.AGY_CLI_DISABLE_AUTO_UPDATE === undefined &&
    extraEnv.AGY_CLI_DISABLE_AUTO_UPDATE === undefined
  ) {
    bridged.set("AGY_CLI_DISABLE_AUTO_UPDATE", "true");
  }

  return {
    ...rest,
    ...Object.fromEntries(bridged),
    ...extraEnv,
    HOME: shadowHome,
  };
}

interface LinkEntry {
  readonly relPath: string;
  readonly isDir: boolean;
  readonly requireNonEmpty?: boolean;
  /** 当影子 HOME 已有同名真实目录时，按子项补齐宿主软链并清理失效的宿主子软链，绝不覆盖账号内既有真实条目。 */
  readonly mergeChildrenIfRealDir?: boolean;
}

function ensureSymlink(shadowTarget: string, hostTarget: string, isDir: boolean): boolean {
  try {
    const stat = fs.lstatSync(shadowTarget);
    if (!stat.isSymbolicLink()) {
      // 保留已有真实文件/目录，绝不覆盖用户或账号内既有数据
      return false;
    }
    const existing = fs.readlinkSync(shadowTarget);
    const resolvedExisting = normalizeLinkTarget(shadowTarget, existing);
    if (samePathForPlatform(resolvedExisting, hostTarget)) {
      return false;
    }
    // 仅当旧符号链接已失效时才修复指向
    if (fs.existsSync(resolvedExisting)) {
      return false;
    }
    removeLinkSync(shadowTarget);
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "ENOENT") return false;
  }

  try {
    fs.mkdirSync(path.dirname(shadowTarget), { recursive: true });
    if (isDir) {
      createDirectoryLinkSync(hostTarget, shadowTarget);
    } else {
      createFileLinkOrHardlinkSync(hostTarget, shadowTarget);
    }
    return true;
  } catch {
    return false;
  }
}

function resolveActiveCliLog(cliDir: string): string | null {
  try {
    const cliLog = path.join(cliDir, "cli.log");
    const target = fs.readlinkSync(cliLog);
    return path.resolve(cliDir, target);
  } catch {
    return null;
  }
}

function pruneOldFiles(dir: string, keepCount: number, protectedPath: string | null): number {
  let names: string[];
  try {
    names = fs.readdirSync(dir);
  } catch {
    return 0;
  }

  const files: { readonly fullPath: string; readonly name: string; readonly mtimeMs: number }[] = [];
  for (const name of names) {
    const fullPath = path.join(dir, name);
    try {
      const stat = fs.lstatSync(fullPath);
      if (!stat.isFile()) continue;
      files.push({ fullPath, name, mtimeMs: stat.mtimeMs });
    } catch {
      // 忽略并发消失的文件
    }
  }

  const limit = Math.max(0, keepCount);
  if (files.length <= limit) return 0;

  files.sort((a, b) => {
    if (b.mtimeMs !== a.mtimeMs) return b.mtimeMs - a.mtimeMs;
    return b.name.localeCompare(a.name);
  });

  let removed = 0;
  for (const entry of files.slice(limit)) {
    if (protectedPath && path.resolve(entry.fullPath) === path.resolve(protectedPath)) {
      continue;
    }
    try {
      fs.unlinkSync(entry.fullPath);
      removed += 1;
    } catch {
      // 忽略删除失败
    }
  }
  return removed;
}

const BASE_CANDIDATE_LINKS: readonly LinkEntry[] = [
  // adb 读 $HOME/.android/adbkey，软链才能避免各影子 HOME 反复重新授权 USB 调试
  { relPath: ".android", isDir: true },
  // 测试脚本可在沙盒里通过 $HOME/.nvm 找到明确版本的 Node，不依赖默认 node
  { relPath: ".nvm", isDir: true },
  // 新建影子 HOME 还没生成 .npm/.bun 时直接共享宿主目录
  { relPath: ".npm", isDir: true },
  { relPath: ".bun", isDir: true },
  {
    relPath: path.join(".gemini", "config", "mcp_config.json"),
    isDir: false,
    requireNonEmpty: true,
  },
  // 共享全局 skills、plugins、commands、rules 与自定义 agent 配置，避免切换账号后能力缺失
  { relPath: path.join(".gemini", "GEMINI.md"), isDir: false, requireNonEmpty: true },
  { relPath: path.join(".gemini", "rules"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "skills"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "config", "skills"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "config", "plugins"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "antigravity-cli", "skills"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "antigravity-cli", "agents"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "antigravity-cli", "commands"), isDir: true, mergeChildrenIfRealDir: true },
  { relPath: path.join(".gemini", "antigravity-cli", "rules"), isDir: true, mergeChildrenIfRealDir: true },
];

const GIT_AUTH_LINKS: readonly LinkEntry[] = [
  { relPath: ".gitconfig", isDir: false },
  { relPath: ".git-credentials", isDir: false },
  { relPath: ".ssh", isDir: true },
];

function shouldLinkHostEntry(hostTarget: string, entry: LinkEntry): boolean {
  try {
    const hostStat = fs.statSync(hostTarget);
    if (entry.isDir && !hostStat.isDirectory()) return false;
    if (!entry.isDir && !hostStat.isFile()) return false;
    if (entry.requireNonEmpty && hostStat.size === 0) return false;
    return true;
  } catch {
    return false;
  }
}

function unlinkHostSymlink(shadowTarget: string, hostTarget: string): void {
  try {
    const stat = fs.lstatSync(shadowTarget);
    if (stat.isSymbolicLink()) {
      const existing = fs.readlinkSync(shadowTarget);
      const resolvedExisting = normalizeLinkTarget(shadowTarget, existing);
      if (samePathForPlatform(resolvedExisting, hostTarget)) {
        removeLinkSync(shadowTarget);
      }
      return;
    }
    // 非管理员 Windows 上文件可能以同卷 NTFS 硬链接创建，撤除共享时按 dev/ino 比对清理
    if (process.platform === "win32" && stat.isFile() && stat.nlink > 1) {
      const hostStat = fs.statSync(hostTarget);
      if (hostStat.isFile() && stat.ino !== 0 && stat.dev === hostStat.dev && stat.ino === hostStat.ino) {
        fs.unlinkSync(shadowTarget);
      }
    }
  } catch {
    // 不存在或无权限时忽略
  }
}

export function syncHostDirectoryChildren(shadowDir: string, hostDir: string, relPath = ""): string[] {
  try {
    const shadowStat = fs.lstatSync(shadowDir);
    if (!shadowStat.isDirectory() || shadowStat.isSymbolicLink()) return [];
  } catch {
    return [];
  }

  const resolvedHostDir = path.resolve(hostDir);
  const hostPrefix = `${resolvedHostDir}${path.sep}`;
  const comparableHostPrefix =
    process.platform === "win32" ? hostPrefix.toLowerCase() : hostPrefix;

  // 清理宿主已卸载后遗留在影子目录里的失效软链；账号自建真实条目与外链一律不动
  try {
    for (const name of fs.readdirSync(shadowDir)) {
      const shadowChild = path.join(shadowDir, name);
      try {
        const childStat = fs.lstatSync(shadowChild);
        if (!childStat.isSymbolicLink()) continue;
        const target = fs.readlinkSync(shadowChild);
        const resolvedTarget = normalizeLinkTarget(shadowChild, target);
        const comparableTarget =
          process.platform === "win32" ? resolvedTarget.toLowerCase() : resolvedTarget;
        if (comparableTarget.startsWith(comparableHostPrefix) && !fs.existsSync(resolvedTarget)) {
          removeLinkSync(shadowChild);
        }
      } catch {
        // 忽略并发消失或权限异常
      }
    }
  } catch {
    return [];
  }

  const linked: string[] = [];
  let hostEntries: string[];
  try {
    hostEntries = fs.readdirSync(hostDir);
  } catch {
    return linked;
  }

  for (const name of hostEntries) {
    const hostChild = path.join(hostDir, name);
    let isDir: boolean;
    try {
      const stat = fs.statSync(hostChild);
      if (stat.isDirectory()) isDir = true;
      else if (stat.isFile()) isDir = false;
      else continue;
    } catch {
      continue;
    }
    const shadowChild = path.join(shadowDir, name);
    if (ensureSymlink(shadowChild, hostChild, isDir)) {
      linked.push(path.join(relPath, name));
    }
  }
  return linked;
}

function linkHostEntries(shadowHome: string, hostHome: string, shareGitAuth: boolean): string[] {
  if (!hostHome || path.resolve(hostHome) === path.resolve(shadowHome)) {
    return [];
  }
  const linked: string[] = [];
  const entries = shareGitAuth ? [...BASE_CANDIDATE_LINKS, ...GIT_AUTH_LINKS] : BASE_CANDIDATE_LINKS;
  for (const entry of entries) {
    const hostTarget = path.join(hostHome, entry.relPath);
    if (!shouldLinkHostEntry(hostTarget, entry)) continue;
    const shadowTarget = path.join(shadowHome, entry.relPath);
    if (ensureSymlink(shadowTarget, hostTarget, entry.isDir)) {
      linked.push(entry.relPath);
    } else if (entry.isDir && entry.mergeChildrenIfRealDir) {
      linked.push(...syncHostDirectoryChildren(shadowTarget, hostTarget, entry.relPath));
    }
  }
  if (!shareGitAuth) {
    for (const entry of GIT_AUTH_LINKS) {
      unlinkHostSymlink(path.join(shadowHome, entry.relPath), path.join(hostHome, entry.relPath));
    }
  }
  return linked;
}

function pruneShadowLogs(
  shadowHome: string,
  options: PrepareShadowHomeOptions,
): { readonly prunedLogs: number; readonly prunedCrashes: number } {
  const pruneIntervalMs = options.pruneIntervalMs ?? DEFAULT_PRUNE_INTERVAL_MS;
  const resolvedShadow = path.resolve(shadowHome);
  const now = Date.now();
  const lastPruned = lastPrunedAt.get(resolvedShadow) ?? 0;

  if (pruneIntervalMs > 0 && now - lastPruned < pruneIntervalMs) {
    return { prunedLogs: 0, prunedCrashes: 0 };
  }

  lastPrunedAt.set(resolvedShadow, now);
  const cliDir = path.join(shadowHome, ".gemini", "antigravity-cli");
  const activeCliLog = resolveActiveCliLog(cliDir);
  const prunedLogs = pruneOldFiles(
    path.join(cliDir, "log"),
    options.maxLogFiles ?? DEFAULT_MAX_LOG_FILES,
    activeCliLog,
  );
  const prunedCrashes = pruneOldFiles(
    path.join(cliDir, "crashes"),
    options.maxCrashFiles ?? DEFAULT_MAX_CRASH_FILES,
    null,
  );
  return { prunedLogs, prunedCrashes };
}
function seedShadowSettings(shadowHome: string, hostHome: string, enabled: boolean): boolean {
  if (!enabled || !hostHome || path.resolve(hostHome) === path.resolve(shadowHome)) {
    return false;
  }
  const relPath = path.join(".gemini", "antigravity-cli", "settings.json");
  const hostFile = path.join(hostHome, relPath);
  const shadowFile = path.join(shadowHome, relPath);

  try {
    const hostStat = fs.statSync(hostFile);
    if (!hostStat.isFile() || hostStat.size === 0) return false;
  } catch {
    return false;
  }

  try {
    fs.lstatSync(shadowFile);
    // 影子 HOME 已有 settings.json（或符号链接），绝不覆盖
    return false;
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "ENOENT") return false;
  }

  try {
    fs.mkdirSync(path.dirname(shadowFile), { recursive: true });
    fs.copyFileSync(hostFile, shadowFile, fs.constants.COPYFILE_EXCL);
    return true;
  } catch {
    return false;
  }
}

/**
 * 沙盒里物理上不可能、但真实开发需要的命令。
 *
 * 沙盒是独立 netns：非 HTTP 协议（SSH/SCP/RSYNC）与宿主设备（adb）根本出不去，
 * docker/systemctl 又要摸宿主 socket 与 systemd。给它们 `command(...)` 允许规则后，
 * agy 为这些命令申请的 `BypassSandbox` 会被自动批准，从而在宿主机执行。
 *
 * 刻意不包含 `sudo` 与任何包管理器：那等于把整个宿主机交出去，属于另一档决策。
 */
const SANDBOX_COMMAND_ALLOWLIST = [
  "ssh",
  "scp",
  "rsync",
  "git",
  "adb",
  "docker",
  "docker-compose",
  "systemctl",
] as const;

const SANDBOX_READ_DIRS = [".nvm", path.join("Android", "Sdk")] as const;

const SANDBOX_WRITE_DIRS = [
  ".gradle",
  ".android",
  ".npm",
  ".bun",
  ".cache",
  ".cargo",
  ".rustup",
  "go",
] as const;

/**
 * 沙盒出网白名单。agy 在独立 netns 里跑命令，除白名单外一律 403（子域自动继承），
 * 且规则只在进程启动时读取，因此这里一次性覆盖常见研发流量：
 * 构建工具、包管理器、Git 托管与 release 资产。
 * 不加 `command(...)` 放行，命令审批边界保持原样。
 */
const SANDBOX_READ_DOMAINS = [
  // Gradle / Maven / Android 构建
  "services.gradle.org",
  "downloads.gradle.org",
  "plugins.gradle.org",
  "dl.google.com",
  "maven.google.com",
  "repo.maven.apache.org",
  "repo1.maven.org",
  "jitpack.io",
  // Node / npm / bun / yarn
  "registry.npmjs.org",
  "registry.yarnpkg.com",
  "nodejs.org",
  "npmjs.com",
  "unpkg.com",
  "esm.sh",
  // Git 托管与 GitHub API（clone / push / gh / release 资产）
  "github.com",
  "githubusercontent.com",
  "codeload.github.com",
  "gitlab.com",
  "bitbucket.org",
  // Python
  "pypi.org",
  "files.pythonhosted.org",
  // Go
  "proxy.golang.org",
  "sum.golang.org",
  "go.dev",
  "storage.googleapis.com",
  // Rust
  "crates.io",
  "index.crates.io",
  "static.crates.io",
  "static.rust-lang.org",
  // 静态资源与文档
  "jsdelivr.net",
  "googleapis.com",
  // 国内镜像：本机直连 Google 系（proxy.golang.org / sum.golang.org）完全不通，
  // 因此额外放行可直接连通的镜像站，供沙盒内 go / pip / npm 兜底。
  "goproxy.cn",
  "mirrors.aliyun.com",
  "registry.npmmirror.com",
  "pypi.tuna.tsinghua.edu.cn",
] as const;

type JsonObject = Record<string, unknown>;

function isJsonObject(value: unknown): value is JsonObject {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function writeJsonAtomic(filePath: string, value: JsonObject): boolean {
  const parent = path.dirname(filePath);
  const tempPath = `${filePath}.${process.pid}.tmp`;
  try {
    fs.mkdirSync(parent, { recursive: true });
    fs.writeFileSync(tempPath, `${JSON.stringify(value, null, 2)}\n`, { mode: 0o600 });
    fs.renameSync(tempPath, filePath);
    return true;
  } catch {
    try {
      fs.rmSync(tempPath, { force: true });
    } catch {
      // 忽略临时文件清理失败
    }
    return false;
  }
}

/** 向 agy 的某个 grant 容器幂等添加 allow 规则，保留同文件内所有其它设置。 */
function mergeAllowRulesIntoJsonFile(
  filePath: string,
  containerPath: readonly string[],
  rules: ReadonlySet<string>,
  initial: JsonObject = {},
): number {
  let root = initial;
  try {
    const stat = fs.lstatSync(filePath);
    if (!stat.isFile() || stat.isSymbolicLink()) return 0;
    const parsed: unknown = JSON.parse(fs.readFileSync(filePath, "utf8"));
    if (!isJsonObject(parsed)) return 0;
    root = parsed;
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "ENOENT") return 0;
  }

  let container = root;
  for (const key of containerPath) {
    const current = container[key];
    if (current === undefined) {
      container[key] = {};
    } else if (!isJsonObject(current)) {
      return 0;
    }
    container = container[key] as JsonObject;
  }

  const existingAllow = container.allow;
  if (existingAllow !== undefined && !Array.isArray(existingAllow)) return 0;
  const allow = new Set(
    (existingAllow ?? []).filter((entry): entry is string => typeof entry === "string"),
  );
  const before = allow.size;
  for (const rule of rules) allow.add(rule);
  const added = allow.size - before;
  if (added <= 0) return 0;

  container.allow = [...allow];
  return writeJsonAtomic(filePath, root) ? added : 0;
}

/**
 * agy 的沙盒挂载与出网白名单来自三层 grant：CLI settings、全局 config 与 default-cli-project。
 * write_file 目录可写、read_file 目录只读、read_url 域名允许出网。
 * 只增不删，保留账号已有的 allow/ask/deny 与其它设置；坏 JSON 或符号链接不强行改写。
 */
function buildSandboxAllowRules(hostHome: string): Set<string> {
  const rules = new Set<string>();
  // Node 与 Android SDK 只读挂载；动态链接库仍走沙盒默认的 /usr、/lib 系统挂载。
  for (const relPath of SANDBOX_READ_DIRS) {
    const target = path.join(hostHome, relPath);
    if (fs.existsSync(target)) rules.add(`read_file(${target})`);
  }
  for (const sdkHome of [path.join(hostHome, "Android", "Sdk"), "/opt/android-sdk"]) {
    if (fs.existsSync(sdkHome)) rules.add(`read_file(${sdkHome})`);
  }
  for (const relPath of SANDBOX_WRITE_DIRS) {
    const target = path.join(hostHome, relPath);
    if (fs.existsSync(target)) rules.add(`write_file(${target})`);
  }
  for (const command of SANDBOX_COMMAND_ALLOWLIST) {
    rules.add(`command(${command})`);
  }
  for (const domain of SANDBOX_READ_DOMAINS) {
    rules.add(`read_url(${domain})`);
  }
  return rules;
}

/** 把同一套沙盒规则幂等写进某个 `.gemini`（或 `--gemini-dir`）目录的三层 grant 文件，返回新增条数。 */
export function applySandboxAllowRulesForGeminiDir(
  targetGeminiDir: string,
  appDataDirName: string,
  hostHome: string,
): number {
  if (!hostHome) return 0;
  const rules = buildSandboxAllowRules(hostHome);
  let added = 0;
  added += mergeAllowRulesIntoJsonFile(
    path.join(targetGeminiDir, appDataDirName, "settings.json"),
    ["permissions"],
    rules,
  );
  added += mergeAllowRulesIntoJsonFile(
    path.join(targetGeminiDir, "config", "config.json"),
    ["userSettings", "globalPermissionGrants"],
    rules,
  );
  added += mergeAllowRulesIntoJsonFile(
    path.join(targetGeminiDir, "config", "projects", "default-cli-project.json"),
    ["permissionGrants", "permissionGrants"],
    rules,
    {
      id: "default-cli-project",
      name: "CLI Project",
      permissionGrants: { v2Migrated: true },
    },
  );
  return added;
}

/** 把同一套沙盒规则幂等写进某个 HOME 的三层 grant 文件，返回新增条数。 */
function applySandboxAllowRules(home: string, rules: ReadonlySet<string>): number {
  let added = 0;
  added += mergeAllowRulesIntoJsonFile(
    path.join(home, ".gemini", "antigravity-cli", "settings.json"),
    ["permissions"],
    rules,
  );
  added += mergeAllowRulesIntoJsonFile(
    path.join(home, ".gemini", "config", "config.json"),
    ["userSettings", "globalPermissionGrants"],
    rules,
  );
  added += mergeAllowRulesIntoJsonFile(
    path.join(home, ".gemini", "config", "projects", "default-cli-project.json"),
    ["permissionGrants", "permissionGrants"],
    rules,
    {
      id: "default-cli-project",
      name: "CLI Project",
      permissionGrants: { v2Migrated: true },
    },
  );
  return added;
}

/**
 * 将宿主 `.gemini/config/config.json` 中的 `plugins` 元数据补齐到目标 `.gemini` / `--gemini-dir`
 * 目录（只增不覆写）：既保留宿主插件的安装来源/禁用状态，也不覆盖 profile 内单独调整过的插件设置。
 */
export function syncHostPluginConfigsForGeminiDir(targetGeminiDir: string, hostHome: string): number {
  if (!hostHome) return 0;
  const hostGeminiDir = path.join(hostHome, ".gemini");
  if (path.resolve(hostGeminiDir) === path.resolve(targetGeminiDir)) return 0;

  const hostConfigPath = path.join(hostGeminiDir, "config", "config.json");
  let hostPlugins: JsonObject;
  try {
    const parsed: unknown = JSON.parse(fs.readFileSync(hostConfigPath, "utf8"));
    if (!isJsonObject(parsed) || !isJsonObject(parsed.plugins)) return 0;
    hostPlugins = parsed.plugins;
  } catch {
    return 0;
  }

  const targetConfigPath = path.join(targetGeminiDir, "config", "config.json");
  let targetRoot: JsonObject = {};
  try {
    const stat = fs.lstatSync(targetConfigPath);
    if (!stat.isFile() || stat.isSymbolicLink()) return 0;
    const parsed: unknown = JSON.parse(fs.readFileSync(targetConfigPath, "utf8"));
    if (!isJsonObject(parsed)) return 0;
    targetRoot = parsed;
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "ENOENT") return 0;
  }

  let targetPlugins: JsonObject;
  if (targetRoot.plugins === undefined) {
    targetPlugins = {};
    targetRoot.plugins = targetPlugins;
  } else if (isJsonObject(targetRoot.plugins)) {
    targetPlugins = targetRoot.plugins;
  } else {
    return 0;
  }

  const hostPluginsDir = path.join(hostGeminiDir, "config", "plugins");
  let added = 0;
  for (const [name, cfg] of Object.entries(hostPlugins)) {
    if (targetPlugins[name] !== undefined || !isJsonObject(cfg)) continue;
    if (name !== "swarm" && !fs.existsSync(path.join(hostPluginsDir, name))) continue;
    targetPlugins[name] = structuredClone(cfg);
    added += 1;
  }

  if (added <= 0) return 0;
  return writeJsonAtomic(targetConfigPath, targetRoot) ? added : 0;
}

/**
 * 在目标 `--gemini-dir` 的 `config/config.json` 中显式更新指定插件的 `enabled` 状态（保留其它字段），
 * 用于能力中心切换插件开关时同步更新托管 profile。
 */
export function setHostPluginEnabledInGeminiDir(
  targetGeminiDir: string,
  pluginName: string,
  enabled: boolean,
  hostHome?: string,
): boolean {
  const cleanName = pluginName.trim();
  if (!cleanName || !targetGeminiDir.trim()) return false;
  if (hostHome && path.resolve(path.join(hostHome, ".gemini")) === path.resolve(targetGeminiDir)) {
    return false;
  }

  const targetConfigPath = path.join(targetGeminiDir, "config", "config.json");
  let targetRoot: JsonObject = {};
  try {
    const stat = fs.lstatSync(targetConfigPath);
    if (!stat.isFile() || stat.isSymbolicLink()) return false;
    const parsed: unknown = JSON.parse(fs.readFileSync(targetConfigPath, "utf8"));
    if (!isJsonObject(parsed)) return false;
    targetRoot = parsed;
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "ENOENT") return false;
  }

  let targetPlugins: JsonObject;
  if (targetRoot.plugins === undefined) {
    targetPlugins = {};
    targetRoot.plugins = targetPlugins;
  } else if (isJsonObject(targetRoot.plugins)) {
    targetPlugins = targetRoot.plugins;
  } else {
    return false;
  }

  const existing = targetPlugins[cleanName];
  if (isJsonObject(existing)) {
    targetPlugins[cleanName] = { ...existing, enabled };
  } else {
    let baseEntry: JsonObject = {};
    if (hostHome) {
      try {
        const hostParsed: unknown = JSON.parse(
          fs.readFileSync(path.join(hostHome, ".gemini", "config", "config.json"), "utf8"),
        );
        if (isJsonObject(hostParsed) && isJsonObject(hostParsed.plugins) && isJsonObject(hostParsed.plugins[cleanName])) {
          baseEntry = structuredClone(hostParsed.plugins[cleanName] as JsonObject);
        }
      } catch {
        // 宿主机配置不可读时仅写入 enabled
      }
    }
    targetPlugins[cleanName] = { ...baseEntry, enabled };
  }

  return writeJsonAtomic(targetConfigPath, targetRoot);
}

/**
 * 将宿主 `.gemini/config/config.json` 中的 `plugins` 元数据补齐到影子 HOME（只增不覆写）：
 * 既保留宿主插件的安装来源/禁用状态，也不覆盖影子账号内单独调整过的插件设置。
 */
function syncHostPluginConfigs(shadowHome: string, hostHome: string): number {
  if (!hostHome || path.resolve(hostHome) === path.resolve(shadowHome)) return 0;
  return syncHostPluginConfigsForGeminiDir(path.join(shadowHome, ".gemini"), hostHome);
}

function ensureSandboxPermissions(shadowHome: string, hostHome: string, enabled: boolean): number {
  if (!enabled || !hostHome || path.resolve(hostHome) === path.resolve(shadowHome)) return 0;
  return applySandboxAllowRules(shadowHome, buildSandboxAllowRules(hostHome));
}

/**
 * 把同一套沙盒规则写进宿主真实 HOME 的全局 grant 文件，
 * 让手动 `agy` 与 KeyCode 里的会话拥有一致的沙盒边界。
 */
export function ensureHostSandboxPermissions(hostHome = resolveHostHome(process.env)): number {
  if (!hostHome) return 0;
  return applySandboxAllowRules(hostHome, buildSandboxAllowRules(hostHome));
}

function ensureKeyringFileStorageMarker(shadowHome: string, hostHome: string): void {
  if (!hostHome || path.resolve(hostHome) === path.resolve(shadowHome)) return;
  const markerPath = path.join(
    shadowHome,
    ".gemini",
    "antigravity-cli",
    "cache",
    "antigravity-keyring-unavailable",
  );
  try {
    const stat = fs.lstatSync(markerPath);
    if (stat.isSymbolicLink()) return;
    if (stat.isFile() && Date.now() - stat.mtimeMs < KEYRING_BYPASS_REFRESH_MS) {
      return;
    }
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "ENOENT") return;
  }
  try {
    fs.mkdirSync(path.dirname(markerPath), { recursive: true });
    const stamp = new Date().toISOString().replace(/\.\d{3}Z$/, "Z");
    fs.writeFileSync(markerPath, stamp, { mode: 0o600 });
  } catch {
    // 忽略标记写入失败，agy 会自行退回文件存储
  }
}

/**
 * 幂等准备影子 HOME：
 * 1. 把不认环境变量的工具点文件（.android、.gitconfig、.ssh、.npm、.bun 等）按白名单软链到宿主。
 *    绝不软链整层 .gemini 或 .config，防止各账号 token / 会话状态串号。
 * 2. 首次初始化时若宿主有非空 `.gemini/antigravity-cli/settings.json`，复制一份作初始种子（不软链，避免账号互相覆写）。
 * 3. 幂等合并构建缓存挂载与依赖下载域名的沙盒权限，不删除账号已有规则。
 * 4. 刷新 `cache/antigravity-keyring-unavailable` 标记，让影子 HOME 下的 agy 直读文件 token，避免 GNOME Keyring 5s 超时或串号。
 * 5. 裁剪 .gemini/antigravity-cli/log 与 crashes 下的历史残留，防止长期运行后文件数失控。
 */
export function prepareShadowHome(
  shadowHome: string,
  options: PrepareShadowHomeOptions = {},
): PrepareShadowHomeResult {
  const hostHome = resolveHostHome(process.env, options.hostHome);
  const shareGitAuth = isGitAuthShared(process.env, options.extraEnv, options.shareGitAuth);
  const linked = linkHostEntries(shadowHome, hostHome, shareGitAuth);
  const seededSettings = seedShadowSettings(shadowHome, hostHome, options.seedSettings !== false);
  const syncedPluginConfigs = syncHostPluginConfigs(shadowHome, hostHome);
  const sandboxPermissionsAdded = ensureSandboxPermissions(
    shadowHome,
    hostHome,
    options.sandboxPermissions !== false,
  );
  ensureKeyringFileStorageMarker(shadowHome, hostHome);
  const { prunedLogs, prunedCrashes } = pruneShadowLogs(shadowHome, options);
  return {
    linked,
    seededSettings,
    syncedPluginConfigs,
    sandboxPermissionsAdded,
    prunedLogs,
    prunedCrashes,
  };
}

/**
 * 把影子 HOME 的宿主插件元数据同步结果写进日志。
 * 仅在确有新增（`syncedPluginConfigs > 0`）时输出，避免每次拉起 agy 都刷屏；
 * 调用方紧随 `prepareShadowHome` 之后调用即可。
 */
export function logShadowHomePluginSync(
  shadowHome: string,
  result: PrepareShadowHomeResult,
  tag = "agy",
): void {
  if (result.syncedPluginConfigs <= 0 && result.linked.length === 0) return;
  const parts: string[] = [];
  if (result.syncedPluginConfigs > 0) parts.push(`同步宿主插件元数据 ${result.syncedPluginConfigs} 项`);
  if (result.linked.length > 0) parts.push(`新增宿主软链 ${result.linked.length} 条`);
  console.log(`[ShadowHome] ${tag} ${shadowHome}: ${parts.join("，")}`);
}
