import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { prepareCommandForSpawn } from "./platform.ts";

export interface DaemonConfig {
  readonly dataDir: string;
  readonly dbPath: string;
  readonly sessionsDir: string;
  readonly worktreesDir: string;
  readonly uploadsDir: string;
  readonly host: string;
  readonly port: number;
  readonly piBin: string;
  /** Antigravity CLI 可执行文件（`agy`），用于 ACP 引擎。 */
  readonly agyBin: string;
  /** Claude Code CLI 可执行文件（`claude`）。 */
  readonly claudeBin?: string;
  /** OpenAI Codex CLI 可执行文件（`codex`）。 */
  readonly codexBin?: string;
  /** 每个 Antigravity 账号一个影子 HOME 的目录；每个子目录就是一个账号。 */
  readonly agyAccountsDir: string;
  /** 停用备份的 Antigravity 账号影子 HOME 目录（可随时重新启用恢复）。 */
  readonly agyDisabledAccountsDir: string;
  /** 默认使用的 Antigravity 账号目录名；空表示用当前 HOME。 */
  readonly agyDefaultAccount: string;
  /** true 时自动批准 agy 的工具权限请求（等价 `--dangerously-skip-permissions`）。 */
  readonly agyAutoApprove: boolean;
  /**
   * true 时给 `agy acp` 加 `--process-per-session`：每个会话跑在独立 worker 进程里，
   * 单个会话崩溃不会连坐同一 daemon 上的其它会话（默认关闭，便于回滚）。
   */
  readonly agyProcessPerSession?: boolean;
  /** 回合静默多久后才去探查是否卡死（毫秒）。 */
  readonly turnStallMs: number;
  /** 仅限本机 Agent 子进程调用 /api/artifacts* 的受限临时令牌。 */
  readonly artifactToken?: string;
  /** 内置 apsis-artifact CLI 脚本所在目录。 */
  readonly artifactBinDir?: string;
}

function readEnvCompat(apsisKey: string, legacyKey: string): string | undefined {
  const primary = process.env[apsisKey]?.trim();
  if (primary) return primary;
  const legacy = process.env[legacyKey]?.trim();
  return legacy || undefined;
}

export function loadConfig(): DaemonConfig {
  const envHome = readEnvCompat("APSIS_HOME", "KEYCODE_HOME");
  const dataDir = envHome ? path.resolve(envHome) : path.join(os.homedir(), ".keycode");

  const dbPath = path.join(dataDir, "keycode.sqlite");
  const sessionsDir = path.join(dataDir, "sessions");
  const worktreesDir = path.join(dataDir, "worktrees");
  const uploadsDir = path.join(dataDir, "uploads");

  for (const dir of [dataDir, sessionsDir, worktreesDir, uploadsDir]) {
    fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
  }

  const portRaw = Number.parseInt(readEnvCompat("APSIS_PORT", "KEYCODE_PORT") ?? "3888", 10);
  const port = Number.isFinite(portRaw) && portRaw > 0 && portRaw < 65536 ? portRaw : 3888;
  const host = readEnvCompat("APSIS_HOST", "KEYCODE_HOST") || "0.0.0.0";
  const piBin = readEnvCompat("APSIS_PI_BIN", "KEYCODE_PI_BIN") || "pi";
  const agyBin = readEnvCompat("APSIS_AGY_BIN", "KEYCODE_AGY_BIN") || "agy";
  const claudeBin = readEnvCompat("APSIS_CLAUDE_BIN", "KEYCODE_CLAUDE_BIN") || "claude";
  const codexBin = readEnvCompat("APSIS_CODEX_BIN", "KEYCODE_CODEX_BIN") || "codex";
  const agyAccountsDir =
    readEnvCompat("APSIS_AGY_ACCOUNTS_DIR", "KEYCODE_AGY_ACCOUNTS_DIR") ||
    path.join(os.homedir(), ".local", "state", "magpie-agy-bridge", "accounts");
  const agyDisabledAccountsDir =
    readEnvCompat("APSIS_AGY_DISABLED_ACCOUNTS_DIR", "KEYCODE_AGY_DISABLED_ACCOUNTS_DIR") ||
    path.join(dataDir, "disabled-agy-accounts");
  const agyDefaultAccount = readEnvCompat("APSIS_AGY_ACCOUNT", "KEYCODE_AGY_ACCOUNT") || "";
  const agyAutoApprove = readEnvCompat("APSIS_AGY_AUTO_APPROVE", "KEYCODE_AGY_AUTO_APPROVE") === "1";
  const turnStallMs = Number(readEnvCompat("APSIS_TURN_STALL_MS", "KEYCODE_TURN_STALL_MS") ?? "") || 120_000;

  return {
    dataDir,
    dbPath,
    sessionsDir,
    worktreesDir,
    uploadsDir,
    host,
    port,
    piBin,
    agyBin,
    claudeBin,
    codexBin,
    agyAccountsDir,
    agyDisabledAccountsDir,
    agyDefaultAccount,
    agyAutoApprove,
    agyProcessPerSession:
      readEnvCompat("APSIS_AGY_PROCESS_PER_SESSION", "KEYCODE_AGY_PROCESS_PER_SESSION") === "1",
    turnStallMs,
  };
}

export function detectAdvertiseUrls(port: number): string[] {
  const urls: string[] = [];

  try {
    const prepared = prepareCommandForSpawn("tailscale", ["ip", "-4"]);
    const tsIp = execFileSync(prepared.command, prepared.args, {
      timeout: 1500,
      encoding: "utf8",
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    })
      .trim()
      .split(/\r?\n/)[0];
    if (tsIp) {
      urls.push(`http://${tsIp}:${port}`);
    }
  } catch {
    // tailscale optional
  }

  const ifaces = os.networkInterfaces();
  for (const [name, list] of Object.entries(ifaces)) {
    if (!list) continue;
    if (name.startsWith("docker") || name.startsWith("br-") || name.startsWith("veth")) continue;
    for (const addr of list) {
      if (addr.family === "IPv4" && !addr.internal) {
        const candidate = `http://${addr.address}:${port}`;
        if (!urls.includes(candidate)) urls.push(candidate);
      }
    }
  }

  urls.push(`http://127.0.0.1:${port}`);
  return urls;
}
