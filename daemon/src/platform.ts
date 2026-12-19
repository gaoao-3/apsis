import fs from "node:fs";
import os from "node:os";
import path from "node:path";

const DEFAULT_WIN_CMD_EXTS = [".exe", ".cmd", ".bat", ".com"] as const;
const ALLOWED_WIN_CMD_EXTS = new Set<string>(DEFAULT_WIN_CMD_EXTS);
const MAX_CMD_SHIM_BYTES = 16 * 1024;
const NODE_SCRIPT_EXT_RE = /\.(?:[cm]?js|ts)$/i;
const WINDOWS_DRIVE_PREFIX_RE = /^[A-Za-z]:/;

/** 读取环境变量中的 PATH 值，兼容 Windows 上 `Path` / `PATH` 大小写差异。 */
export function getEnvPath(env: NodeJS.ProcessEnv = process.env): string {
  if (typeof env.PATH === "string") return env.PATH;
  if (typeof env.Path === "string") return env.Path;
  for (const [key, value] of Object.entries(env)) {
    if (key.toLowerCase() === "path" && typeof value === "string") {
      return value;
    }
  }
  return "";
}

/** 写入 PATH 值到环境变量对象，在 Windows 上复用已有键名并避免同时残留 `PATH` 与 `Path`。 */
export function setEnvPath(env: NodeJS.ProcessEnv, value: string): void {
  const existingKeys = Object.keys(env).filter((key) => key.toLowerCase() === "path");
  if (existingKeys.length === 0) {
    env.PATH = value;
    return;
  }
  const primaryKey = existingKeys.includes("PATH") ? "PATH" : existingKeys[0]!;
  env[primaryKey] = value;
  for (const key of existingKeys) {
    if (key !== primaryKey) {
      delete env[key];
    }
  }
}

/** 返回附带常见包管理器 / 工具链目录的环境变量副本（跨平台）。 */
export function buildPlatformAugmentedEnv(
  baseEnv: NodeJS.ProcessEnv = process.env,
  platform: NodeJS.Platform = process.platform,
): NodeJS.ProcessEnv {
  const home = os.homedir();
  const sep = platform === "win32" ? ";" : ":";
  const extraDirs: string[] = [path.dirname(process.execPath)];

  if (platform === "win32") {
    const appData = baseEnv.APPDATA?.trim() || path.join(home, "AppData", "Roaming");
    const localAppData = baseEnv.LOCALAPPDATA?.trim() || path.join(home, "AppData", "Local");
    const pnpmHome = baseEnv.PNPM_HOME?.trim();
    extraDirs.push(path.join(appData, "npm"), path.join(localAppData, "pnpm"));
    if (pnpmHome) extraDirs.push(pnpmHome);
    extraDirs.push(
      path.join(home, ".local", "bin"),
      path.join(home, ".cargo", "bin"),
      path.join(home, ".bun", "bin"),
      path.join(home, "scoop", "shims"),
    );
  } else {
    extraDirs.push(
      path.join(home, ".local", "bin"),
      path.join(home, ".local", "share", "pnpm"),
      path.join(home, ".npm-global", "bin"),
      "/usr/local/bin",
      "/usr/bin",
    );
  }

  const currentEntries = getEnvPath(baseEnv).split(sep).filter(Boolean);
  const merged: string[] = [];
  const seen = new Set<string>();
  for (const dir of [...extraDirs, ...currentEntries]) {
    if (!dir) continue;
    const key = platform === "win32" ? dir.toLowerCase() : dir;
    if (seen.has(key)) continue;
    seen.add(key);
    merged.push(dir);
  }

  const nextEnv: NodeJS.ProcessEnv = { ...baseEnv };
  setEnvPath(nextEnv, merged.join(sep));
  return nextEnv;
}

/** 解析 Windows `PATHEXT`，仅保留可执行命令扩展名并保证包含 `.exe/.cmd/.bat/.com`。 */
export function getWindowsPathExts(env: NodeJS.ProcessEnv = process.env): string[] {
  const raw = env.PATHEXT ?? env.pathext ?? "";
  const out: string[] = [];
  const seen = new Set<string>();

  for (const entry of raw.split(";")) {
    const cleaned = entry.trim().toLowerCase();
    if (!cleaned) continue;
    const ext = cleaned.startsWith(".") ? cleaned : `.${cleaned}`;
    if (!ALLOWED_WIN_CMD_EXTS.has(ext) || seen.has(ext)) continue;
    seen.add(ext);
    out.push(ext);
  }

  for (const fallback of DEFAULT_WIN_CMD_EXTS) {
    if (!seen.has(fallback)) {
      seen.add(fallback);
      out.push(fallback);
    }
  }
  return out;
}

function hasWindowsCommandExt(filePath: string): boolean {
  const ext = path.extname(filePath).toLowerCase();
  return ALLOWED_WIN_CMD_EXTS.has(ext);
}

function isRegularFile(filePath: string): boolean {
  try {
    return fs.statSync(filePath).isFile();
  } catch {
    return false;
  }
}

function isExecutablePosixFile(filePath: string): boolean {
  try {
    if (!fs.statSync(filePath).isFile()) return false;
    fs.accessSync(filePath, fs.constants.X_OK);
    return true;
  } catch {
    return false;
  }
}

/**
 * 跨平台解析可执行文件路径，在 Windows 上尊重 `PATHEXT` 并避免误匹配无后缀 POSIX 脚本。
 */
export function resolveExecutablePath(
  cmd: string,
  options?: {
    readonly env?: NodeJS.ProcessEnv;
    readonly platform?: NodeJS.Platform;
    readonly extraDirs?: readonly string[];
  },
): string | null {
  const trimmed = cmd.trim();
  if (!trimmed) return null;

  const platform = options?.platform ?? process.platform;
  const env = options?.env ?? process.env;
  const isExplicit =
    trimmed.includes("/") ||
    trimmed.includes("\\") ||
    (platform === "win32" && WINDOWS_DRIVE_PREFIX_RE.test(trimmed));

  if (isExplicit) {
    if (platform === "win32") {
      if (!hasWindowsCommandExt(trimmed)) {
        for (const ext of getWindowsPathExts(env)) {
          const candidate = `${trimmed}${ext}`;
          if (isRegularFile(candidate)) return candidate;
        }
      }
      return isRegularFile(trimmed) ? trimmed : null;
    }
    return isExecutablePosixFile(trimmed) ? trimmed : null;
  }

  const sep = platform === "win32" ? ";" : ":";
  const pathDirs = getEnvPath(env).split(sep).filter(Boolean);
  const dirs = options?.extraDirs ? [...options.extraDirs, ...pathDirs] : pathDirs;

  if (platform === "win32") {
    const hasExt = hasWindowsCommandExt(trimmed);
    const exts = hasExt ? [""] : getWindowsPathExts(env);
    for (const dir of dirs) {
      for (const ext of exts) {
        const candidate = path.join(dir, `${trimmed}${ext}`);
        if (isRegularFile(candidate)) return candidate;
      }
    }
    return null;
  }

  for (const dir of dirs) {
    const candidate = path.join(dir, trimmed);
    if (isExecutablePosixFile(candidate)) return candidate;
  }
  return null;
}

export interface ParsedWindowsNodeShim {
  readonly nodeBin: string;
  readonly scriptPath: string;
  readonly extraPrefixArgs: readonly string[];
}

function splitCmdTokens(line: string): string[] {
  const tokens: string[] = [];
  let current = "";
  let inQuotes = false;
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i]!;
    if (ch === '"') {
      inQuotes = !inQuotes;
      continue;
    }
    if (!inQuotes && /\s/.test(ch)) {
      if (current) {
        tokens.push(current);
        current = "";
      }
      continue;
    }
    current += ch;
  }
  if (current) tokens.push(current);
  return tokens;
}

function expandCmdDirVars(raw: string, shimDir: string): string {
  const dirNoTrail = shimDir.replace(/[\\/]+$/, "");
  const dirWithTrail = `${dirNoTrail}${path.sep}`;
  const expanded = raw
    .replace(/%~dp0/gi, dirWithTrail)
    .replace(/%dp0%/gi, dirNoTrail);
  return path.sep === "/" ? expanded.replace(/\\/g, "/") : expanded;
}

function pickNodeExecutable(shimDir: string, explicitToken?: string): string {
  if (explicitToken) {
    const expanded = expandCmdDirVars(explicitToken, shimDir);
    if (expanded.toLowerCase() !== "%_prog%" && expanded.toLowerCase() !== "node" && expanded.toLowerCase() !== "node.exe") {
      if (isRegularFile(expanded)) return expanded;
    }
  }
  const siblingNode = path.join(shimDir, "node.exe");
  if (isRegularFile(siblingNode)) return siblingNode;
  if (path.basename(process.execPath).toLowerCase() === "node.exe") {
    return process.execPath;
  }
  return "node.exe";
}

/**
 * 解析标准 npm/pnpm/custom Node `.cmd`/`.bat` 垫片，返回可直接用 `node.exe` 启动的目标脚本与前置参数。
 * 对含 `FOR /F` 等复杂控制流的脚本（例如 `npm.cmd`）返回 `null`，交由 `cmd.exe /d /s /c` 回退。
 */
export function parseWindowsNodeCmdShim(cmdFilePath: string): ParsedWindowsNodeShim | null {
  try {
    const ext = path.extname(cmdFilePath).toLowerCase();
    if (ext !== ".cmd" && ext !== ".bat") return null;
    const stat = fs.statSync(cmdFilePath);
    if (!stat.isFile() || stat.size <= 0 || stat.size > MAX_CMD_SHIM_BYTES) return null;
    const content = fs.readFileSync(cmdFilePath, "utf8");
    if (/\bFOR\s+\/F\b/i.test(content) || /\bSET\s+"?NODE_PATH=/i.test(content)) return null;

    const shimDir = path.dirname(path.resolve(cmdFilePath));
    const lines = content
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter((l) => l.length > 0 && !l.startsWith("::") && !/^REM\b/i.test(l));

    // 从后往前寻找最终的 `"%_prog%" ... %*` 或 `node ... %*` 执行行
    for (let idx = lines.length - 1; idx >= 0; idx -= 1) {
      let line = lines[idx]!;
      if (line.startsWith("@")) line = line.slice(1).trim();
      if (!/(?:^|\s)%\*(?:\s|$)/.test(line)) continue;
      // 兼容 npm cmd-shim 标准末行：`endLocal & goto #_undefined_# 2>NUL || title %COMSPEC% & "%_prog%"  "%dp0%\...\cli.js" %*`
      if (/^endLocal\s*&/i.test(line)) {
        const lastAmp = line.lastIndexOf("&");
        if (lastAmp >= 0) {
          line = line.slice(lastAmp + 1).trim();
        }
      }
      if (/\s\|\s|\s&&\s|\s\|\|\s/.test(line)) continue;

      const tokens = splitCmdTokens(line);
      if (tokens.length < 3) continue;
      if (tokens[tokens.length - 1] !== "%*") continue;

      const head = tokens[0]!;
      const headExpanded = expandCmdDirVars(head, shimDir);
      const headBase = path.basename(headExpanded).toLowerCase();
      const isNodeProg =
        head.toLowerCase() === "%_prog%" ||
        headBase === "node" ||
        headBase === "node.exe";
      if (!isNodeProg) continue;

      // 找到第一个匹配 JS/MJS/CJS/TS 的脚本参数，其前面的参数作为 node 前置参数（例如 --no-warnings）
      let scriptIdx = -1;
      for (let t = 1; t < tokens.length - 1; t += 1) {
        const candidate = expandCmdDirVars(tokens[t]!, shimDir);
        if (NODE_SCRIPT_EXT_RE.test(candidate)) {
          scriptIdx = t;
          break;
        }
      }
      if (scriptIdx === -1) continue;

      const rawScript = expandCmdDirVars(tokens[scriptIdx]!, shimDir);
      const scriptPath = path.resolve(shimDir, rawScript);
      if (!isRegularFile(scriptPath)) continue;

      const extraPrefixArgs = tokens
        .slice(1, scriptIdx)
        .map((arg) => expandCmdDirVars(arg, shimDir));

      // 也兼容中间脚本参数后、%* 之前的固定前缀参数? 若存在则保留在 extraPrefixArgs? 不，node 脚本参数必须位于 scriptPath 后
      if (scriptIdx !== tokens.length - 2) {
        // 如 apsis-artifact.cmd 只有 `node script %*`；若有额外固定脚本参数则交给 cmd.exe 更稳妥
        continue;
      }

      const nodeBin = pickNodeExecutable(shimDir, head);
      return {
        nodeBin,
        scriptPath,
        extraPrefixArgs,
      };
    }
  } catch {
    return null;
  }
  return null;
}

/** 面向 Windows `cmd.exe /d /s /c "..."` 的参数安全引用。 */
export function quoteWindowsCmdArg(arg: string): string {
  if (arg.length === 0) return '""';
  const needsQuotes = /[\s"&|<>^()%!]/.test(arg);
  if (!needsQuotes) return arg;
  // 转义结尾反斜杠与内嵌双引号；对 cmd 元字符在双引号内转义 `%` 和 `!` 仍需避免延迟展开，这里使用标准的 "" 逃逸
  const escaped = arg
    .replace(/(\\*)"/g, '$1$1""')
    .replace(/(\\+)$/, "$1$1");
  return `"${escaped}"`;
}

/** 构造 `cmd.exe /d /s /c "<bin> <args...>"` 参数列表（搭配 `windowsVerbatimArguments: true` 使用）。 */
export function buildWindowsCmdShellArgs(
  bin: string,
  args: readonly string[],
): string[] {
  const commandLine = [quoteWindowsCmdArg(bin), ...args.map(quoteWindowsCmdArg)].join(" ");
  return ["/d", "/s", "/c", `"${commandLine}"`];
}

export interface PreparedSpawnCommand {
  readonly command: string;
  readonly args: string[];
  readonly windowsVerbatimArguments?: boolean;
  readonly windowsHide: boolean;
}

/**
 * 统一准备跨平台 `spawn` / `execFile` 调用参数：
 * - 非 Windows 原样返回；
 * - Windows 先按 `PATHEXT` 解析；对 `.cmd`/`.bat` 优先解析 Node 垫片直连 `node.exe`，否则退回 `cmd.exe /d /s /c`。
 */
export function prepareCommandForSpawn(
  bin: string,
  args: readonly string[],
  options?: {
    readonly env?: NodeJS.ProcessEnv;
    readonly platform?: NodeJS.Platform;
  },
): PreparedSpawnCommand {
  const platform = options?.platform ?? process.platform;
  if (platform !== "win32") {
    return {
      command: bin,
      args: [...args],
      windowsHide: false,
    };
  }

  const env = options?.env ?? process.env;
  const resolved = resolveExecutablePath(bin, { env, platform }) ?? bin;
  const ext = path.extname(resolved).toLowerCase();

  if (ext === ".cmd" || ext === ".bat") {
    const shim = parseWindowsNodeCmdShim(resolved);
    if (shim) {
      return {
        command: shim.nodeBin,
        args: [...shim.extraPrefixArgs, shim.scriptPath, ...args],
        windowsHide: true,
      };
    }
    const comSpec = env.ComSpec?.trim() || env.COMSPEC?.trim() || "cmd.exe";
    return {
      command: comSpec,
      args: buildWindowsCmdShellArgs(resolved, args),
      windowsVerbatimArguments: true,
      windowsHide: true,
    };
  }

  return {
    command: resolved,
    args: [...args],
    windowsHide: true,
  };
}

/** 解析用于执行单条 Shell 命令的跨平台 shell 及参数。 */
export function resolveCommandShell(
  command: string,
  options?: {
    readonly platform?: NodeJS.Platform;
    readonly env?: NodeJS.ProcessEnv;
    readonly posixShell?: string;
  },
): PreparedSpawnCommand {
  const platform = options?.platform ?? process.platform;
  const env = options?.env ?? process.env;
  if (platform === "win32") {
    const override = env.APSIS_SHELL?.trim() || env.KEYCODE_SHELL?.trim();
    const comSpec = override || env.ComSpec?.trim() || env.COMSPEC?.trim() || "cmd.exe";
    const base = path.win32.basename(comSpec).toLowerCase();
    if (base === "pwsh.exe" || base === "pwsh" || base === "powershell.exe" || base === "powershell") {
      return {
        command: comSpec,
        args: ["-NoLogo", "-NoProfile", "-NonInteractive", "-Command", command],
        windowsHide: true,
      };
    }
    return {
      command: comSpec,
      args: ["/d", "/s", "/c", `"${command}"`],
      windowsVerbatimArguments: true,
      windowsHide: true,
    };
  }

  return {
    command: options?.posixShell ?? "bash",
    args: ["-lc", command],
    windowsHide: false,
  };
}

export interface InteractiveShellSpec {
  readonly executable: string;
  readonly args: string[];
}

/** 解析用于交互式 PTY 终端的跨平台默认 Shell 与启动参数。 */
export function resolveInteractiveShell(options?: {
  readonly platform?: NodeJS.Platform;
  readonly env?: NodeJS.ProcessEnv;
}): InteractiveShellSpec {
  const platform = options?.platform ?? process.platform;
  const env = options?.env ?? process.env;

  if (platform === "win32") {
    const override = env.APSIS_TERMINAL_SHELL?.trim() || env.KEYCODE_TERMINAL_SHELL?.trim();
    if (override) {
      const resolvedOverride = resolveExecutablePath(override, { env, platform }) ?? override;
      const base = path.win32.basename(resolvedOverride).toLowerCase();
      if (base === "cmd.exe" || base === "cmd") {
        return { executable: resolvedOverride, args: [] };
      }
      if (base === "pwsh.exe" || base === "pwsh" || base === "powershell.exe" || base === "powershell") {
        return { executable: resolvedOverride, args: ["-NoLogo"] };
      }
      return { executable: resolvedOverride, args: [] };
    }

    const pwsh = resolveExecutablePath("pwsh.exe", { env, platform });
    if (pwsh) return { executable: pwsh, args: ["-NoLogo"] };

    const ps = resolveExecutablePath("powershell.exe", { env, platform });
    if (ps) return { executable: ps, args: ["-NoLogo"] };

    const comSpec = env.ComSpec?.trim() || env.COMSPEC?.trim() || "cmd.exe";
    return { executable: comSpec, args: [] };
  }

  const envShell = env.SHELL?.trim();
  if (envShell && fs.existsSync(envShell)) {
    return { executable: envShell, args: ["-i"] };
  }
  if (fs.existsSync("/bin/bash")) {
    return { executable: "/bin/bash", args: ["-i"] };
  }
  return { executable: "/bin/sh", args: ["-i"] };
}

/** 创建目录链接：Windows 下使用无需管理员权限的 Junction，POSIX 下使用目录软链。 */
export function createDirectoryLinkSync(
  targetDir: string,
  linkPath: string,
  platform: NodeJS.Platform = process.platform,
): void {
  const linkType = platform === "win32" ? "junction" : "dir";
  fs.symlinkSync(targetDir, linkPath, linkType);
}

/**
 * 创建文件链接：先尝试普通文件软链；在 Windows 非管理员环境抛出 `EPERM`/`EACCES` 时，
 * 回退到同卷 NTFS 硬链接，跨卷 `EXDEV` 时回退到普通文件复制。
 */
export function createFileLinkOrHardlinkSync(
  targetFile: string,
  linkPath: string,
  platform: NodeJS.Platform = process.platform,
): "symlink" | "hardlink" | "copy" {
  try {
    fs.symlinkSync(targetFile, linkPath, "file");
    return "symlink";
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (platform !== "win32" || (code !== "EPERM" && code !== "EACCES")) {
      throw err;
    }
    try {
      fs.linkSync(targetFile, linkPath);
      return "hardlink";
    } catch (linkErr) {
      const linkCode = (linkErr as NodeJS.ErrnoException)?.code;
      if (linkCode === "EXDEV" || linkCode === "EPERM" || linkCode === "EACCES") {
        fs.copyFileSync(targetFile, linkPath);
        return "copy";
      }
      throw linkErr;
    }
  }
}

/** 跨平台删除软链或 Junction，避免部分 Windows 版本上 `unlinkSync` 报 `EISDIR`/`EPERM`。 */
export function removeLinkSync(linkPath: string): void {
  try {
    fs.unlinkSync(linkPath);
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code === "EISDIR" || code === "EPERM") {
      fs.rmdirSync(linkPath);
      return;
    }
    throw err;
  }
}

/** 规范化 `readlinkSync` 返回的目标路径，剥离 Windows `\\?\` 扩展前缀并解析相对路径。 */
export function normalizeLinkTarget(linkPath: string, rawTarget: string): string {
  const cleaned = rawTarget.replace(/^\\\\\?\\/, "");
  return path.resolve(path.dirname(linkPath), cleaned);
}

/** 跨平台路径等价比较（Windows 不区分大小写并自动去除末尾分隔符）。 */
export function samePathForPlatform(
  a: string,
  b: string,
  platform: NodeJS.Platform = process.platform,
): boolean {
  const pathImpl = platform === "win32" ? path.win32 : path.posix;
  const normA = pathImpl.resolve(a.replace(/^\\\\\?\\/, ""));
  const normB = pathImpl.resolve(b.replace(/^\\\\\?\\/, ""));
  if (platform === "win32") {
    return normA.toLowerCase() === normB.toLowerCase();
  }
  return normA === normB;
}
