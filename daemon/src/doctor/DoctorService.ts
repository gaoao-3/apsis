import { execFile } from "node:child_process";
import fs from "node:fs";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { PiModelProviderStore } from "../channels/PiModelProviders.ts";
import type { DaemonConfig } from "../config.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type { EngineRouter } from "../engines.ts";
import type { FcmPushService } from "../fcm.ts";
import {
  buildPlatformAugmentedEnv,
  prepareCommandForSpawn,
  resolveExecutablePath,
  resolveInteractiveShell,
} from "../platform.ts";
import { getNativeRuntimeInfo } from "../native/nativeBridge.ts";
import { findDotNetCscExe } from "../terminal/windowsConPty.ts";
import type { DoctorCheckItem, DoctorCheckStatus, DoctorReport } from "../types.ts";

const execFileAsync = promisify(execFile);
const PROBE_TIMEOUT_MS = 3500;

async function whichBinary(cmd: string): Promise<string | null> {
  return resolveExecutablePath(cmd, { env: buildPlatformAugmentedEnv() });
}

async function readCommandVersion(binPath: string, args: readonly string[] = ["--version"]): Promise<string | null> {
  try {
    const env = buildPlatformAugmentedEnv();
    const prepared = prepareCommandForSpawn(binPath, args, { env });
    const { stdout, stderr } = await execFileAsync(prepared.command, prepared.args, {
      timeout: PROBE_TIMEOUT_MS,
      maxBuffer: 256 * 1024,
      env,
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    });
    const combined = `${stdout ?? ""}\n${stderr ?? ""}`.trim();
    const firstLine = combined
      .split(/\r?\n/)
      .map((l) => l.trim())
      .find((l) => l.length > 0);
    return firstLine ? firstLine.slice(0, 96) : null;
  } catch {
    return null;
  }
}

function redactProxyUrl(raw: string): string {
  try {
    const u = new URL(raw);
    const auth = u.username || u.password ? "***@" : "";
    return `${u.protocol}//${auth}${u.hostname}${u.port ? `:${u.port}` : ""}`;
  } catch {
    return raw.slice(0, 48);
  }
}

function checkTcpReachable(host: string, port: number, timeoutMs = 1500): Promise<boolean> {
  return new Promise((resolve) => {
    const socket = net.createConnection({ host, port });
    const done = (ok: boolean) => {
      socket.removeAllListeners();
      socket.destroy();
      resolve(ok);
    };
    socket.setTimeout(timeoutMs);
    socket.once("connect", () => done(true));
    socket.once("error", () => done(false));
    socket.once("timeout", () => done(false));
  });
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export class DoctorService {
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly engines?: EngineRouter;
  private readonly channels?: ChannelRegistry;
  private readonly providers?: PiModelProviderStore;
  private readonly fcm?: FcmPushService;

  constructor(deps: {
    readonly config: DaemonConfig;
    readonly db: KeyCodeDatabase;
    readonly engines?: EngineRouter;
    readonly channels?: ChannelRegistry;
    readonly providers?: PiModelProviderStore;
    readonly fcm?: FcmPushService;
  }) {
    this.config = deps.config;
    this.db = deps.db;
    this.engines = deps.engines;
    this.channels = deps.channels;
    this.providers = deps.providers;
    this.fcm = deps.fcm;
  }

  async runReport(): Promise<DoctorReport> {
    const isWin = process.platform === "win32";
    const checks = await Promise.all([
      this.checkAgyEngine(),
      this.checkPiEngine(),
      this.checkClaudeEngine(),
      this.checkCodexEngine(),
      this.checkBinaryTool(
        "tool_git",
        "Git",
        "git",
        ["--version"],
        isWin ? "winget install Git.Git" : "sudo apt install -y git",
      ),
      this.checkSearchRuntime(),
      this.checkPtyRuntime(),
      this.checkNativeKernel(),
      this.checkNodeRuntime(),
      this.checkDatabaseRuntime(),
      this.checkFcmRuntime(),
      this.checkProxyNetwork(),
    ]);

    let okCount = 0;
    let warnCount = 0;
    let errorCount = 0;
    for (const c of checks) {
      if (c.status === "ok") okCount += 1;
      else if (c.status === "warn") warnCount += 1;
      else errorCount += 1;
    }
    const overallStatus: DoctorCheckStatus =
      errorCount > 0 ? "error" : warnCount > 0 ? "warn" : "ok";

    return {
      checkedAt: new Date().toISOString(),
      overallStatus,
      okCount,
      warnCount,
      errorCount,
      checks,
    };
  }

  private async checkAgyEngine(): Promise<DoctorCheckItem> {
    const channel = this.channels?.listChannels().find((ch) => ch.driver === "agy");
    const customChannelBin = channel?.config.binPath?.trim() || "";
    const managedRt = !customChannelBin ? this.engines?.getAntigravityManagedRuntime?.() : null;
    if (managedRt) {
      const status = managedRt.getStatus();
      if (status.installed) {
        const sourceLabel =
          status.source === "managed"
            ? "托管运行时"
            : status.source === "custom"
              ? "自定义二进制"
              : "系统 CLI";
        if (status.configIssue) {
          return {
            id: "engine_agy",
            category: "engine",
            name: "Antigravity (agy)",
            status: "warn",
            summary: status.configIssue,
            detail: `认证方式: ${status.config.authMethod}`,
            version: status.activeVersion,
            path: status.executablePath,
            fixCommand: null,
          };
        }
        if (!status.signedIn) {
          return {
            id: "engine_agy",
            category: "engine",
            name: "Antigravity (agy)",
            status: "warn",
            summary: `已安装（${sourceLabel}）但尚未登录认证`,
            detail: "请在「设置 → Agent 管理 → Antigravity」完成登录或配置凭据",
            version: status.activeVersion,
            path: status.executablePath,
            fixCommand: status.source === "path" ? "agy login" : null,
          };
        }
        return {
          id: "engine_agy",
          category: "engine",
          name: "Antigravity (agy)",
          status: "ok",
          summary: `就绪 · ${sourceLabel}${status.signedInEmail ? ` (${status.signedInEmail})` : ""}`,
          detail: `认证方式: ${status.config.authMethod}`,
          version: status.activeVersion,
          path: status.executablePath,
          fixCommand: null,
        };
      }
      return {
        id: "engine_agy",
        category: "engine",
        name: "Antigravity (agy)",
        status: "warn",
        summary: "未安装 Antigravity 运行时",
        detail: "可在「设置 → Agent 管理 → Antigravity」一键安装托管运行时或指定二进制路径",
        version: null,
        path: null,
        fixCommand: null,
      };
    }

    const bin = customChannelBin || this.config.agyBin || "agy";
    const resolved = await whichBinary(bin);
    if (!resolved) {
      return {
        id: "engine_agy",
        category: "engine",
        name: "Antigravity (agy)",
        status: "warn",
        summary: "未检测到 agy 可执行文件",
        detail: `配置路径: ${bin}`,
        version: null,
        path: null,
        fixCommand:
          process.platform === "win32"
            ? "where.exe agy"
            : "which agy || echo '请安装 Antigravity CLI 并配置 APSIS_AGY_BIN'",
      };
    }
    const version = await readCommandVersion(resolved);
    const inventory = this.engines?.listAgyAccountInventory();
    const enabledCount = inventory?.enabled.length ?? 0;
    const defaultId = inventory?.defaultAccountId ?? null;
    if (enabledCount === 0) {
      return {
        id: "engine_agy",
        category: "engine",
        name: "Antigravity (agy)",
        status: "warn",
        summary: "已安装但尚未登录可用账号",
        detail: "账号池为空，无法直接使用 agy 引擎",
        version,
        path: resolved,
        fixCommand: "agy login",
      };
    }
    const disabledCount = inventory?.disabled.length ?? 0;
    return {
      id: "engine_agy",
      category: "engine",
      name: "Antigravity (agy)",
      status: "ok",
      summary: `就绪 · ${enabledCount} 个活跃账号${disabledCount > 0 ? `（${disabledCount} 个已停用）` : ""}`,
      detail: defaultId ? `默认账号: ${defaultId}` : null,
      version,
      path: resolved,
      fixCommand: null,
    };
  }

  private async checkPiEngine(): Promise<DoctorCheckItem> {
    const channel = this.channels?.listChannels().find((ch) => ch.driver === "pi");
    const bin = channel?.config.binPath?.trim() || this.config.piBin || "pi";
    const resolved = await whichBinary(bin);
    const providerCount = this.providers?.listProviders().length ?? 0;
    if (!resolved) {
      return {
        id: "engine_pi",
        category: "engine",
        name: "Pi Coding Agent",
        status: "warn",
        summary: "未检测到 pi CLI",
        detail: `已配置自定义 Provider: ${providerCount} 个`,
        version: null,
        path: null,
        fixCommand: "npm i -g @mariozechner/pi-coding-agent",
      };
    }
    const version = await readCommandVersion(resolved);
    return {
      id: "engine_pi",
      category: "engine",
      name: "Pi Coding Agent",
      status: "ok",
      summary: `就绪 · ${providerCount} 个模型提供商`,
      detail: null,
      version,
      path: resolved,
      fixCommand: null,
    };
  }

  private async checkClaudeEngine(): Promise<DoctorCheckItem> {
    const channel = this.channels?.listChannels().find((ch) => ch.driver === "claude");
    const bin = channel?.config.binPath?.trim() || this.config.claudeBin || "claude";
    const resolved = await whichBinary(bin);
    if (!resolved) {
      return {
        id: "engine_claude",
        category: "engine",
        name: "Claude Code",
        status: "warn",
        summary: "未安装 claude CLI（可选引擎）",
        detail: null,
        version: null,
        path: null,
        fixCommand: "npm i -g @anthropic-ai/claude-code",
      };
    }
    const version = await readCommandVersion(resolved);
    const home = os.homedir();
    const hasAuth =
      Boolean(process.env.ANTHROPIC_API_KEY) ||
      fs.existsSync(path.join(home, ".claude", ".credentials.json")) ||
      fs.existsSync(path.join(home, ".claude.json"));
    return {
      id: "engine_claude",
      category: "engine",
      name: "Claude Code",
      status: hasAuth ? "ok" : "warn",
      summary: hasAuth ? "就绪 · 已检测到本机登录凭据" : "已安装但未检测到登录态/API Key",
      detail: null,
      version,
      path: resolved,
      fixCommand: hasAuth ? null : "claude login",
    };
  }

  private async checkCodexEngine(): Promise<DoctorCheckItem> {
    const channel = this.channels?.listChannels().find((ch) => ch.driver === "codex");
    const bin = channel?.config.binPath?.trim() || this.config.codexBin || "codex";
    const resolved = await whichBinary(bin);
    if (!resolved) {
      return {
        id: "engine_codex",
        category: "engine",
        name: "OpenAI Codex",
        status: "warn",
        summary: "未安装 codex CLI（可选引擎）",
        detail: null,
        version: null,
        path: null,
        fixCommand: "npm i -g @openai/codex",
      };
    }
    const version = await readCommandVersion(resolved);
    const home = os.homedir();
    const hasAuth =
      Boolean(process.env.OPENAI_API_KEY) ||
      fs.existsSync(path.join(home, ".codex", "auth.json"));
    return {
      id: "engine_codex",
      category: "engine",
      name: "OpenAI Codex",
      status: hasAuth ? "ok" : "warn",
      summary: hasAuth ? "就绪 · 已检测到本机登录凭据" : "已安装但未检测到 auth.json / API Key",
      detail: null,
      version,
      path: resolved,
      fixCommand: hasAuth ? null : "codex login",
    };
  }

  private async checkNativeKernel(): Promise<DoctorCheckItem> {
    const info = getNativeRuntimeInfo();
    if (info) {
      return {
        id: "tool_native_kernel",
        category: "toolchain",
        name: "Rust 原生内核 (apsis-native)",
        status: "ok",
        summary: `已启用 · ${info.features.join(" + ")}`,
        detail: `${info.platform}/${info.arch} · 进程内 napi-rs 零 IPC 绑定`,
        version: `v${info.version}`,
        path: info.addonPath,
        fixCommand: null,
      };
    }
    return {
      id: "tool_native_kernel",
      category: "toolchain",
      name: "Rust 原生内核 (apsis-native)",
      status: "ok",
      summary: "未构建原生加速包（已自动平滑回退至 TS 实现）",
      detail: "可选加速：提供 portable-pty 原生终端与内置 ripgrep 检索",
      version: null,
      path: null,
      fixCommand: "cd native && npm run build",
    };
  }

  private async checkSearchRuntime(): Promise<DoctorCheckItem> {
    const info = getNativeRuntimeInfo();
    if (info?.features.includes("ripgrep-search")) {
      return {
        id: "tool_rg",
        category: "toolchain",
        name: "ripgrep (代码搜索)",
        status: "ok",
        summary: "已启用 Rust 内置 ripgrep 检索引擎（零外部依赖）",
        detail: info.addonPath,
        version: `apsis-native v${info.version}`,
        path: info.addonPath,
        fixCommand: null,
      };
    }
    const isWin = process.platform === "win32";
    return this.checkBinaryTool(
      "tool_rg",
      "ripgrep (代码搜索)",
      "rg",
      ["--version"],
      isWin ? "winget install BurntSushi.ripgrep.MSVC" : "sudo apt install -y ripgrep",
    );
  }

  private async checkPtyRuntime(): Promise<DoctorCheckItem> {
    const info = getNativeRuntimeInfo();
    if (info?.features.includes("portable-pty")) {
      return {
        id: "tool_pty",
        category: "toolchain",
        name: "原生 PTY 终端 (portable-pty)",
        status: "ok",
        summary: "已启用 Rust portable-pty 原生跨平台终端引擎",
        detail: `${info.platform}/${info.arch} · 无需 Python3 / ConPTY 外置桥接`,
        version: `apsis-native v${info.version}`,
        path: info.addonPath,
        fixCommand: null,
      };
    }
    if (process.platform === "win32") {
      const cscExe = findDotNetCscExe();
      const shell = resolveInteractiveShell({ platform: "win32" });
      if (!cscExe) {
        return {
          id: "tool_pty",
          category: "toolchain",
          name: "Windows ConPTY (PTY 终端)",
          status: "warn",
          summary: "未找到系统 .NET Framework csc.exe",
          detail: `默认 Shell: ${shell.executable}`,
          version: null,
          path: shell.executable,
          fixCommand: "启用 Windows .NET Framework 4.x 功能或确认 SystemRoot\\Microsoft.NET\\Framework64",
        };
      }
      return {
        id: "tool_pty",
        category: "toolchain",
        name: "Windows ConPTY (PTY 终端)",
        status: "ok",
        summary: `可用 · 默认 Shell: ${path.basename(shell.executable)}`,
        detail: `ConPTY 编译器: ${cscExe} · Shell: ${shell.executable}`,
        version: "ConPTY",
        path: cscExe,
        fixCommand: null,
      };
    }
    return this.checkBinaryTool(
      "tool_python3",
      "Python 3 (PTY 终端)",
      "python3",
      ["--version"],
      "sudo apt install -y python3",
    );
  }

  private async checkBinaryTool(
    id: string,
    name: string,
    bin: string,
    args: readonly string[],
    fixCommand: string,
  ): Promise<DoctorCheckItem> {
    const resolved = await whichBinary(bin);
    if (!resolved) {
      return {
        id,
        category: "toolchain",
        name,
        status: id === "tool_git" || id === "tool_python3" ? "error" : "warn",
        summary: `未找到 ${bin}`,
        detail:
          id === "tool_python3"
            ? "交互式 PTY 终端依赖 python3 pty 模块"
            : id === "tool_rg"
              ? "缺少 ripgrep 时代码搜索会回退到较慢的 Node 遍历"
              : "Git 检查点、Diff 审查与 Worktree 均依赖 git",
        version: null,
        path: null,
        fixCommand,
      };
    }
    const version = await readCommandVersion(resolved, args);
    return {
      id,
      category: "toolchain",
      name,
      status: "ok",
      summary: "可用",
      detail: null,
      version,
      path: resolved,
      fixCommand: null,
    };
  }

  private async checkNodeRuntime(): Promise<DoctorCheckItem> {
    const major = Number(process.versions.node.split(".")[0] ?? 0);
    const ok = major >= 22;
    return {
      id: "runtime_node",
      category: "runtime",
      name: "Node.js 守护进程运行时",
      status: ok ? "ok" : "error",
      summary: ok ? `运行正常 (${process.version})` : `版本过低 (${process.version}，需要 Node ≥22)`,
      detail: `PID ${process.pid} · 监听端口 ${this.config.port}`,
      version: process.version,
      path: process.execPath,
      fixCommand: ok ? null : "nvm install 24 && nvm use 24",
    };
  }

  private async checkDatabaseRuntime(): Promise<DoctorCheckItem> {
    try {
      const stat = fs.existsSync(this.config.dbPath) ? fs.statSync(this.config.dbPath) : null;
      const walPath = `${this.config.dbPath}-wal`;
      const walBytes = fs.existsSync(walPath) ? fs.statSync(walPath).size : 0;
      const threadCount = this.db.listThreadSummaries(true).length;
      const taskCount = this.db.listScheduledTasks().length;
      const stats = this.db.getStorageStats();
      const uncompCount =
        stats.uncompressedToolCallCount +
        stats.uncompressedThinkingCount +
        stats.uncompressedArtifactVersionCount;
      const reclaimableArtBytes = stats.softDeletedArtifactBytes;
      const needsAttention =
        !stats.ftsHealthy ||
        reclaimableArtBytes >= 20 * 1024 * 1024 ||
        uncompCount >= 200;

      const detailParts = [
        path.basename(this.config.dbPath),
        walBytes > 0 ? `WAL ${formatBytes(walBytes)}` : null,
        `FTS5 ${stats.ftsVersion}(${stats.ftsHealthy ? "正常" : "需重建"})`,
        reclaimableArtBytes > 0
          ? `可回收软删产物 ${stats.softDeletedArtifactCount} 个 (${formatBytes(reclaimableArtBytes)})`
          : null,
        stats.stalePairingTokenCount > 0 ? `失效配对码 ${stats.stalePairingTokenCount} 条` : null,
      ].filter(Boolean);

      return {
        id: "runtime_sqlite",
        category: "runtime",
        name: "SQLite 数据库",
        status: needsAttention ? "warn" : "ok",
        summary: `${stat ? formatBytes(stat.size) : "内存库"} · ${threadCount} 个会话 · ${taskCount} 个巡检任务${!stats.ftsHealthy ? " · FTS5 索引需修复" : ""}`,
        detail: detailParts.join(" · "),
        version: "WAL",
        path: null,
        fixCommand: needsAttention ? "POST /api/system/database/compact" : null,
      };
    } catch (err) {
      return {
        id: "runtime_sqlite",
        category: "runtime",
        name: "SQLite 数据库",
        status: "error",
        summary: "数据库读取异常",
        detail: err instanceof Error ? err.message : String(err),
        version: null,
        path: null,
        fixCommand: null,
      };
    }
  }

  private async checkFcmRuntime(): Promise<DoctorCheckItem> {
    const status = this.fcm?.getStatus();
    if (!status) {
      return {
        id: "runtime_fcm",
        category: "runtime",
        name: "FCM 离线推送",
        status: "warn",
        summary: "推送模块未挂载",
        detail: null,
        version: null,
        path: null,
        fixCommand: null,
      };
    }
    const configured = status.configured;
    const tokens = status.registeredDevices;
    return {
      id: "runtime_fcm",
      category: "runtime",
      name: "FCM 离线推送",
      status: configured ? "ok" : "warn",
      summary: configured
        ? `已启用 · 已注册 ${tokens} 台设备令牌`
        : "未配置 Firebase 服务账号（离线通知不可用）",
      detail: status.projectId ? `项目: ${status.projectId}` : null,
      version: null,
      path: null,
      fixCommand: null,
    };
  }

  private async checkProxyNetwork(): Promise<DoctorCheckItem> {
    const rawProxy =
      process.env.HTTPS_PROXY ||
      process.env.https_proxy ||
      process.env.HTTP_PROXY ||
      process.env.http_proxy ||
      "";
    if (!rawProxy.trim()) {
      return {
        id: "net_proxy",
        category: "network",
        name: "宿主机出站代理",
        status: "ok",
        summary: "直连模式（未设置 HTTP_PROXY）",
        detail: null,
        version: null,
        path: null,
        fixCommand: null,
      };
    }
    const display = redactProxyUrl(rawProxy.trim());
    try {
      const u = new URL(rawProxy.trim());
      const host = u.hostname || "127.0.0.1";
      const port = Number(u.port || (u.protocol === "https:" ? 443 : 80));
      const reachable = await checkTcpReachable(host, port);
      return {
        id: "net_proxy",
        category: "network",
        name: "宿主机出站代理",
        status: reachable ? "ok" : "error",
        summary: reachable ? `代理连通 (${display})` : `代理端口不可达 (${display})`,
        detail: reachable ? null : "模型 API 与 FCM 推送可能因代理离线而超时",
        version: null,
        path: null,
        fixCommand: reachable
          ? null
          : process.platform === "win32"
            ? `netstat -ano | findstr :${port}`
            : `ss -tlnp | grep ${port}`,
      };
    } catch {
      return {
        id: "net_proxy",
        category: "network",
        name: "宿主机出站代理",
        status: "warn",
        summary: `代理地址格式异常 (${display})`,
        detail: null,
        version: null,
        path: null,
        fixCommand: null,
      };
    }
  }
}
