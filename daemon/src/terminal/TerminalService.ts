import { spawn, type ChildProcess } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { StringDecoder } from "node:string_decoder";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { nativeOpenPty, type NativePtyHandle } from "../native/nativeBridge.ts";
import { resolveInteractiveShell } from "../platform.ts";
import { terminateProcessTree } from "../processTree.ts";
import { ensureWindowsConPtyBridge } from "./windowsConPty.ts";

export interface TerminalSnapshot {
  readonly sessionId: string;
  readonly threadId: string;
  readonly cwd: string;
  readonly running: boolean;
  readonly exitCode: number | null;
  readonly cols: number;
  readonly rows: number;
  readonly buffer: string;
  readonly seq: number;
  readonly startedAt: string;
}

interface ActivePtySession {
  readonly sessionId: string;
  readonly threadId: string;
  readonly cwd: string;
  readonly startedAt: string;
  cols: number;
  rows: number;
  running: boolean;
  exitCode: number | null;
  buffer: string;
  seq: number;
  backend: "native" | "bridge";
  nativePty: NativePtyHandle | null;
  proc: ChildProcess | null;
  pendingChunk: string;
  flushTimer: ReturnType<typeof setTimeout> | null;
  lastActivityAt: number;
}

const MAX_BUFFER_CHARS = 64 * 1024;
const MAX_PENDING_CHUNK_CHARS = 32 * 1024;
const OUTPUT_FLUSH_MS = 45;
const MAX_ACTIVE_TERMINAL_SESSIONS = 8;
const IDLE_PTY_TTL_MS = 45 * 60 * 1000;
const IDLE_PTY_SWEEP_MS = 5 * 60 * 1000;

/**
 * 轻量 Python3 PTY 桥接脚本：
 * - 使用 Linux 标准库 pty/termios/fcntl/select，零原生 C++ 编译依赖，跨 Node 版本零 ABI 问题；
 * - stdin 接收 JSON 行帧（i=输入base64、r=窗口resize、s=信号），stdout 直出真实 PTY 字节流（完整保留 ANSI 色彩与交互行编辑）；
 * - 子进程运行在独立 session/进程组，Ctrl+C 仅中断前台任务而不杀死交互 shell 本身。
 */
const PTY_BRIDGE_SCRIPT = String.raw`
import base64, errno, fcntl, json, os, pty, select, signal, struct, sys, termios

shell = sys.argv[1]
cols = max(20, min(240, int(sys.argv[2])))
rows = max(8, min(120, int(sys.argv[3])))

pid, master_fd = pty.fork()
if pid == 0:
    os.environ["TERM"] = "xterm-256color"
    os.environ["COLORTERM"] = "truecolor"
    os.environ["FORCE_COLOR"] = "1"
    os.environ["CLICOLOR_FORCE"] = "1"
    os.environ.setdefault("LANG", "C.UTF-8")
    os.execv(shell, [shell, "-i"])

def set_winsize(fd, r, c):
    try:
        fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack("HHHH", r, c, 0, 0))
    except OSError:
        pass

set_winsize(master_fd, rows, cols)
stdin_fd = sys.stdin.fileno()
stdout_fd = sys.stdout.fileno()
stdin_buf = b""
stdin_open = True

def handle_frame(line):
    if not line:
        return
    try:
        msg = json.loads(line.decode("utf-8", errors="ignore"))
    except Exception:
        return
    t = msg.get("t")
    if t == "i":
        raw = base64.b64decode(msg.get("d", ""))
        if raw:
            try:
                os.write(master_fd, raw)
            except OSError:
                pass
    elif t == "r":
        c = max(20, min(240, int(msg.get("c", cols))))
        r = max(8, min(120, int(msg.get("r", rows))))
        set_winsize(master_fd, r, c)
        try:
            os.kill(pid, signal.SIGWINCH)
        except OSError:
            pass
    elif t == "s":
        sig_name = msg.get("sig", "SIGINT")
        if sig_name == "SIGINT":
            try:
                os.write(master_fd, b"\x03")
            except OSError:
                pass
        elif sig_name == "SIGTERM":
            try:
                os.killpg(pid, signal.SIGTERM)
            except OSError:
                try:
                    os.kill(pid, signal.SIGTERM)
                except OSError:
                    pass

exit_code = 0
try:
    while True:
        fds = [master_fd] + ([stdin_fd] if stdin_open else [])
        try:
            rlist, _, _ = select.select(fds, [], [], 0.25)
        except (InterruptedError, OSError):
            rlist = []
        if master_fd in rlist:
            try:
                data = os.read(master_fd, 4096)
            except OSError as e:
                if e.errno == errno.EIO:
                    data = b""
                else:
                    raise
            if not data:
                break
            os.write(stdout_fd, data)
        if stdin_open and stdin_fd in rlist:
            chunk = os.read(stdin_fd, 4096)
            if not chunk:
                stdin_open = False
                try:
                    os.write(master_fd, b"\x04")
                except OSError:
                    pass
            else:
                stdin_buf += chunk
                while b"\n" in stdin_buf:
                    line, stdin_buf = stdin_buf.split(b"\n", 1)
                    handle_frame(line)
        done_pid, status = os.waitpid(pid, os.WNOHANG)
        if done_pid == pid:
            exit_code = os.waitstatus_to_exitcode(status)
            # drain remaining output
            while True:
                r2, _, _ = select.select([master_fd], [], [], 0.05)
                if not r2:
                    break
                try:
                    tail = os.read(master_fd, 4096)
                except OSError:
                    break
                if not tail:
                    break
                os.write(stdout_fd, tail)
            break
finally:
    try:
        os.close(master_fd)
    except OSError:
        pass
    try:
        done_pid, status = os.waitpid(pid, os.WNOHANG)
        if done_pid == 0:
            os.kill(pid, signal.SIGTERM)
            _, status = os.waitpid(pid, 0)
            exit_code = os.waitstatus_to_exitcode(status)
    except ChildProcessError:
        pass

sys.exit(exit_code if exit_code >= 0 else 128 + abs(exit_code))
`;

function clampCols(v?: number): number {
  if (!Number.isFinite(v)) return 88;
  return Math.max(20, Math.min(240, Math.round(v!)));
}

function clampRows(v?: number): number {
  if (!Number.isFinite(v)) return 26;
  return Math.max(8, Math.min(120, Math.round(v!)));
}

function resolveShell(): string {
  const envShell = process.env.SHELL?.trim();
  if (envShell && fs.existsSync(envShell)) return envShell;
  if (fs.existsSync("/bin/bash")) return "/bin/bash";
  return "/bin/sh";
}

function appendRingBuffer(existing: string, chunk: string): string {
  const combined = existing + chunk;
  if (combined.length <= MAX_BUFFER_CHARS) return combined;
  return combined.slice(combined.length - MAX_BUFFER_CHARS);
}

function quoteWindowsCommandLineArg(arg: string): string {
  if (/[\s"&|<>^()]/.test(arg)) {
    return `"${arg.replace(/"/g, '\\"')}"`;
  }
  return arg;
}

export class TerminalService {
  private readonly sessions = new Map<string, ActivePtySession>();
  private readonly eventBus?: DaemonEventBus;
  private readonly cacheDir: string;
  private readonly idleTimer: ReturnType<typeof setInterval>;

  constructor(eventBus?: DaemonEventBus, options?: { readonly dataDir?: string }) {
    this.eventBus = eventBus;
    this.cacheDir = options?.dataDir
      ? path.join(options.dataDir, "bin")
      : path.join(os.tmpdir(), "apsis-conpty-bin");
    this.idleTimer = setInterval(() => this.reapIdleSessions(), IDLE_PTY_SWEEP_MS);
    this.idleTimer.unref?.();
  }

  reapIdleSessions(nowMs: number = Date.now(), ttlMs: number = IDLE_PTY_TTL_MS): number {
    let reaped = 0;
    for (const [tid, session] of [...this.sessions.entries()]) {
      if (!session.running || nowMs - session.lastActivityAt >= ttlMs) {
        this.terminateSession(session);
        this.sessions.delete(tid);
        reaped += 1;
      }
    }
    return reaped;
  }

  openOrAttach(
    threadId: string,
    cwd: string,
    opts?: { readonly cols?: number; readonly rows?: number; readonly restart?: boolean },
  ): TerminalSnapshot {
    const existing = this.sessions.get(threadId);
    if (existing && existing.running && !opts?.restart) {
      existing.lastActivityAt = Date.now();
      if (opts?.cols !== undefined || opts?.rows !== undefined) {
        this.resize(threadId, opts.cols ?? existing.cols, opts.rows ?? existing.rows);
      }
      return this.toSnapshot(existing);
    }
    if (existing) {
      this.terminateSession(existing);
      this.sessions.delete(threadId);
    }

    // 清理已退出会话并限制并发活跃 PTY 数量，防止资源耗尽
    for (const [tid, s] of this.sessions) {
      if (!s.running) this.sessions.delete(tid);
    }
    if (this.sessions.size >= MAX_ACTIVE_TERMINAL_SESSIONS) {
      throw new Error(`同时运行的 PTY 终端数已达上限（${MAX_ACTIVE_TERMINAL_SESSIONS}），请先关闭不用的会话终端`);
    }

    const cols = clampCols(opts?.cols);
    const rows = clampRows(opts?.rows);
    const safeCwd = fs.existsSync(cwd) ? cwd : process.cwd();
    const env: NodeJS.ProcessEnv = {
      ...process.env,
      TERM: "xterm-256color",
      COLORTERM: "truecolor",
      FORCE_COLOR: "1",
    };

    const session: ActivePtySession = {
      sessionId: crypto.randomUUID().slice(0, 12),
      threadId,
      cwd: safeCwd,
      startedAt: new Date().toISOString(),
      cols,
      rows,
      running: true,
      exitCode: null,
      buffer: "",
      seq: 0,
      backend: "bridge",
      nativePty: null,
      proc: null,
      pendingChunk: "",
      flushTimer: null,
      lastActivityAt: Date.now(),
    };

    const onTextData = (text: string) => {
      if (!text) return;
      session.lastActivityAt = Date.now();
      session.buffer = appendRingBuffer(session.buffer, text);
      session.seq += text.length;
      session.pendingChunk += text;
      if (session.pendingChunk.length >= MAX_PENDING_CHUNK_CHARS) {
        this.flushOutput(session);
      } else if (!session.flushTimer) {
        session.flushTimer = setTimeout(() => this.flushOutput(session), OUTPUT_FLUSH_MS);
      }
    };

    const onExit = (code: number | null) => {
      this.flushOutput(session);
      session.running = false;
      session.exitCode = typeof code === "number" ? code : 0;
      session.proc = null;
      session.nativePty = null;
      this.eventBus?.broadcastThread(threadId, {
        type: "terminal.state",
        payload: {
          threadId,
          sessionId: session.sessionId,
          running: false,
          exitCode: session.exitCode,
          seq: session.seq,
        },
      });
    };

    const nativeHandle = nativeOpenPty(
      {
        cwd: safeCwd,
        cols,
        rows,
        shell: process.platform === "win32" ? undefined : resolveShell(),
      },
      onTextData,
      onExit,
    );

    if (nativeHandle) {
      session.backend = "native";
      session.nativePty = nativeHandle;
      this.sessions.set(threadId, session);
      return this.toSnapshot(session);
    }

    const proc =
      process.platform === "win32"
        ? (() => {
            const bridgeExe = ensureWindowsConPtyBridge(this.cacheDir);
            const shellSpec = resolveInteractiveShell({ platform: "win32", env });
            const shellCmdLine = [
              quoteWindowsCommandLineArg(shellSpec.executable),
              ...shellSpec.args.map(quoteWindowsCommandLineArg),
            ].join(" ");
            return spawn(bridgeExe, [String(cols), String(rows), shellCmdLine], {
              cwd: safeCwd,
              stdio: ["pipe", "pipe", "pipe"],
              windowsHide: true,
              env,
            });
          })()
        : (() => {
            const shell = resolveShell();
            return spawn("python3", ["-u", "-c", PTY_BRIDGE_SCRIPT, shell, String(cols), String(rows)], {
              cwd: safeCwd,
              detached: true,
              stdio: ["pipe", "pipe", "pipe"],
              env,
            });
          })();

    session.proc = proc;
    this.sessions.set(threadId, session);

    const stdoutDecoder = new StringDecoder("utf8");
    const stderrDecoder = new StringDecoder("utf8");
    proc.stdout?.on("data", (raw: Buffer) => onTextData(stdoutDecoder.write(raw)));
    proc.stderr?.on("data", (raw: Buffer) => onTextData(stderrDecoder.write(raw)));

    proc.on("close", (code) => {
      const tail = stdoutDecoder.end() + stderrDecoder.end();
      if (tail) onTextData(tail);
      onExit(code);
    });

    proc.on("error", (err) => {
      const msg = `\r\n\u001b[31m[PTY 启动失败] ${err.message}\u001b[0m\r\n`;
      session.buffer = appendRingBuffer(session.buffer, msg);
      session.seq += msg.length;
      session.running = false;
      session.exitCode = -1;
      session.proc = null;
      this.eventBus?.broadcastThread(threadId, {
        type: "terminal.output",
        payload: { threadId, sessionId: session.sessionId, chunk: msg, seq: session.seq },
      });
    });

    return this.toSnapshot(session);
  }

  getSnapshot(threadId: string, sinceSeq?: number): TerminalSnapshot & { readonly delta: string; readonly fullReset: boolean } {
    const session = this.sessions.get(threadId);
    if (!session) {
      return {
        sessionId: "",
        threadId,
        cwd: "",
        running: false,
        exitCode: null,
        cols: 88,
        rows: 26,
        buffer: "",
        seq: 0,
        startedAt: "",
        delta: "",
        fullReset: false,
      };
    }
    const snap = this.toSnapshot(session);
    if (sinceSeq === undefined || sinceSeq < 0) {
      return { ...snap, delta: snap.buffer, fullReset: true };
    }
    const deltaLen = session.seq - sinceSeq;
    if (deltaLen <= 0) {
      return { ...snap, delta: "", fullReset: false };
    }
    if (deltaLen <= session.buffer.length) {
      return {
        ...snap,
        delta: session.buffer.slice(session.buffer.length - deltaLen),
        fullReset: false,
      };
    }
    return { ...snap, delta: snap.buffer, fullReset: true };
  }

  getSessionBackend(threadId: string): "native" | "bridge" | null {
    return this.sessions.get(threadId)?.backend ?? null;
  }

  writeInput(threadId: string, data: string): boolean {
    const session = this.sessions.get(threadId);
    if (!session || !session.running) return false;
    session.lastActivityAt = Date.now();
    if (session.nativePty) {
      return session.nativePty.write(data);
    }
    if (!session.proc?.stdin?.writable) return false;
    const frame = JSON.stringify({ t: "i", d: Buffer.from(data, "utf8").toString("base64") });
    session.proc.stdin.write(`${frame}\n`);
    return true;
  }

  sendSignal(threadId: string, signal: "SIGINT" | "SIGTERM" = "SIGINT"): boolean {
    const session = this.sessions.get(threadId);
    if (!session || !session.running) return false;
    if (session.nativePty) {
      return session.nativePty.sendSignal(signal);
    }
    if (!session.proc?.stdin?.writable) return false;
    const frame = JSON.stringify({ t: "s", sig: signal });
    session.proc.stdin.write(`${frame}\n`);
    return true;
  }

  resize(threadId: string, cols: number, rows: number): boolean {
    const session = this.sessions.get(threadId);
    if (!session || !session.running) return false;
    session.lastActivityAt = Date.now();
    session.cols = clampCols(cols);
    session.rows = clampRows(rows);
    if (session.nativePty) {
      return session.nativePty.resize(session.cols, session.rows);
    }
    if (!session.proc?.stdin?.writable) return false;
    const frame = JSON.stringify({ t: "r", c: session.cols, r: session.rows });
    session.proc.stdin.write(`${frame}\n`);
    return true;
  }

  clearBuffer(threadId: string): boolean {
    const session = this.sessions.get(threadId);
    if (!session) return false;
    session.buffer = "";
    return true;
  }

  close(threadId: string): boolean {
    const session = this.sessions.get(threadId);
    if (!session) return false;
    this.terminateSession(session);
    this.sessions.delete(threadId);
    return true;
  }

  disposeAll(): void {
    clearInterval(this.idleTimer);
    for (const session of this.sessions.values()) {
      this.terminateSession(session);
    }
    this.sessions.clear();
  }

  private flushOutput(session: ActivePtySession): void {
    if (session.flushTimer) {
      clearTimeout(session.flushTimer);
      session.flushTimer = null;
    }
    const chunk = session.pendingChunk;
    if (!chunk) return;
    session.pendingChunk = "";
    this.eventBus?.broadcastThread(session.threadId, {
      type: "terminal.output",
      payload: {
        threadId: session.threadId,
        sessionId: session.sessionId,
        chunk,
        seq: session.seq,
      },
    });
  }

  private terminateSession(session: ActivePtySession): void {
    if (session.flushTimer) {
      clearTimeout(session.flushTimer);
      session.flushTimer = null;
    }
    if (session.nativePty) {
      try {
        session.nativePty.kill();
      } catch {
        // ignore
      }
      session.nativePty = null;
    }
    if (session.proc) {
      const proc = session.proc;
      try {
        if (proc.stdin?.writable) {
          proc.stdin.write('{"t":"s","sig":"SIGTERM"}\n');
        }
      } catch {
        // ignore
      }
      try {
        proc.stdin?.end();
      } catch {
        // ignore
      }
      if (proc.pid) {
        terminateProcessTree(proc.pid, {
          detached: process.platform !== "win32",
          graceMs: process.platform === "win32" ? 0 : 1200,
        });
      } else {
        try {
          proc.kill("SIGTERM");
        } catch {
          // ignore
        }
      }
      session.proc = null;
    }
    session.running = false;
  }

  private toSnapshot(s: ActivePtySession): TerminalSnapshot {
    return {
      sessionId: s.sessionId,
      threadId: s.threadId,
      cwd: s.cwd,
      running: s.running,
      exitCode: s.exitCode,
      cols: s.cols,
      rows: s.rows,
      buffer: s.buffer,
      seq: s.seq,
      startedAt: s.startedAt,
    };
  }
}
