import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import { EventEmitter } from "node:events";
import fs from "node:fs";
import { prepareCommandForSpawn } from "../platform.ts";
import { terminateProcessTree } from "../processTree.ts";

export interface PiRpcStartOptions {
  readonly piBin: string;
  readonly cwd: string;
  readonly sessionDir?: string;
  readonly sessionId?: string;
  readonly sessionFile?: string | null;
  readonly ephemeral?: boolean;
  readonly provider?: string | null;
  readonly modelId?: string | null;
  readonly thinkingLevel?: string | null;
  /** 追加到系统提示的内容；切换引擎时用来交接历史。 */
  readonly systemPromptAppend?: string | null;
  readonly extraArgs?: readonly string[];
  readonly env?: Readonly<Record<string, string>>;
}

interface PendingRpcCall {
  readonly command: string;
  readonly resolve: (data: unknown) => void;
  readonly reject: (err: Error) => void;
  readonly timer: ReturnType<typeof setTimeout>;
}

/**
 * 匹配 Pi RPC `response` 与挂起请求：
 * - 常规情况按 `id` 精确匹配；
 * - 兼容 `@mariozechner/pi-coding-agent` 0.73.x 对未知命令返回无 `id` 的错误包（按 `command` 匹配首个挂起调用）。
 */
export function matchPendingRpcResponseId(
  pending: ReadonlyMap<string, { readonly command: string }>,
  msg: Record<string, unknown>,
): string | null {
  if (typeof msg.id === "string") {
    return pending.has(msg.id) ? msg.id : null;
  }
  if (typeof msg.command === "string") {
    for (const [pendingId, pendingCall] of pending) {
      if (pendingCall.command === msg.command) {
        return pendingId;
      }
    }
  }
  return null;
}

/** 单条 Pi RPC stdout JSONL 记录上限（32 MiB，兼容多张高分辨率 base64 图片且防异常输出打爆内存）。 */
export const MAX_PI_RECORD_BYTES = 32 * 1024 * 1024;

export interface FramedLinesResult {
  readonly lines: string[];
  readonly droppedBytes: number[];
}

/**
 * 严格按 LF (`0x0a`) 切分原始 UTF-8 字节流的帧解析器（禁用 `readline`，避免 `U+2028`/`U+2029` 误切）。
 * 单条未换行记录超过 [maxBytes] 时主动丢弃直至下一个 LF，并恢复正常帧同步。
 */
export class PiByteLineFramer {
  private buffer: Buffer<ArrayBufferLike> = Buffer.alloc(0);
  private dropping = false;
  private droppedAccum = 0;
  private readonly maxBytes: number;

  constructor(maxBytes: number = MAX_PI_RECORD_BYTES) {
    this.maxBytes = Math.max(1, maxBytes);
  }

  push(chunk: Buffer): FramedLinesResult {
    const lines: string[] = [];
    const droppedBytes: number[] = [];
    let offset = 0;

    while (offset < chunk.length) {
      const nl = chunk.indexOf(0x0a, offset);
      const end = nl === -1 ? chunk.length : nl;
      const slice = chunk.subarray(offset, end);

      if (this.dropping) {
        this.droppedAccum += slice.length;
        if (nl !== -1) {
          droppedBytes.push(this.droppedAccum);
          this.dropping = false;
          this.droppedAccum = 0;
        }
      } else {
        const nextLen = this.buffer.length + slice.length;
        if (nextLen > this.maxBytes) {
          this.droppedAccum = nextLen;
          this.buffer = Buffer.alloc(0);
          if (nl !== -1) {
            droppedBytes.push(this.droppedAccum);
            this.droppedAccum = 0;
          } else {
            this.dropping = true;
          }
        } else if (nl !== -1) {
          const fullBuf =
            this.buffer.length > 0 ? Buffer.concat([this.buffer, slice]) : slice;
          this.buffer = Buffer.alloc(0);
          const line = fullBuf.toString("utf8").replace(/\r$/, "").trim();
          if (line) lines.push(line);
        } else if (slice.length > 0) {
          this.buffer =
            this.buffer.length > 0 ? Buffer.concat([this.buffer, slice]) : Buffer.from(slice);
        }
      }

      if (nl === -1) break;
      offset = nl + 1;
    }

    return { lines, droppedBytes };
  }

  reset(): void {
    this.buffer = Buffer.alloc(0);
    this.dropping = false;
    this.droppedAccum = 0;
  }
}

/**
 * Low-level JSONL framing over `pi --mode rpc`.
 * Uses strict LF splitting on raw UTF-8 buffers per Pi docs (never `readline`).
 */
export class PiRpcProcess extends EventEmitter {
  private child: ChildProcessWithoutNullStreams | null = null;
  private detached = false;
  private readonly framer = new PiByteLineFramer();
  private seq = 0;
  private pending = new Map<string, PendingRpcCall>();
  private closed = false;
  private treeReaped = false;
  private cancelEscalation: (() => void) | null = null;

  start(opts: PiRpcStartOptions): void {
    if (this.child) return;

    const args: string[] = ["--mode", "rpc"];
    if (opts.ephemeral) {
      args.push("--no-session");
    } else {
      if (opts.sessionDir) {
        try {
          fs.mkdirSync(opts.sessionDir, { recursive: true });
        } catch {
          // ignore mkdir errors; pi will report if unwritable
        }
        args.push("--session-dir", opts.sessionDir);
      }
      if (opts.sessionFile) args.push("--session", opts.sessionFile);
      else if (opts.sessionId) args.push("--session-id", opts.sessionId);
    }
    if (opts.provider && opts.modelId) {
      args.push("--provider", opts.provider, "--model", opts.modelId);
    } else if (opts.modelId) {
      args.push("--model", opts.modelId);
    }
    if (opts.thinkingLevel) {
      args.push("--thinking", opts.thinkingLevel);
    }
    if (opts.systemPromptAppend) {
      args.push("--append-system-prompt", opts.systemPromptAppend);
    }
    if (opts.extraArgs && opts.extraArgs.length > 0) {
      args.push(...opts.extraArgs);
    }

    this.detached = process.platform !== "win32";
    this.treeReaped = false;
    this.closed = false;
    this.framer.reset();
    this.cancelEscalation = null;
    const env = { ...process.env, ...(opts.env ?? {}) };
    const prepared = prepareCommandForSpawn(opts.piBin, args, { env });
    const child = spawn(prepared.command, prepared.args, {
      cwd: opts.cwd,
      detached: this.detached,
      stdio: ["pipe", "pipe", "pipe"],
      env,
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    });
    this.child = child;

    child.stdout.on("data", (chunk: Buffer) => {
      const { lines, droppedBytes } = this.framer.push(chunk);
      for (const size of droppedBytes) {
        console.warn(
          `[PiRpcProcess] 丢弃超长 stdout JSONL 记录 (${size} bytes > ${MAX_PI_RECORD_BYTES} bytes)`,
        );
      }
      for (const line of lines) {
        this.handleLine(line);
      }
    });

    child.stderr.on("data", (chunk: Buffer) => {
      const text = chunk.toString("utf8").trim();
      if (text) this.emit("stderr", text);
    });

    child.on("error", (err) => {
      this.rejectAllPending(err);
      this.emit("process_error", err);
    });

    child.on("exit", (code, signal) => {
      const exitedPid = child.pid;
      this.cancelEscalation?.();
      this.cancelEscalation = null;
      this.closed = true;
      this.child = null;
      this.framer.reset();
      try {
        child.stdin.destroy();
      } catch {
        // ignore
      }
      if (exitedPid && !this.treeReaped) {
        this.treeReaped = true;
        terminateProcessTree(exitedPid, {
          detached: this.detached,
          graceMs: 800,
          skipRootSignaling: true,
        });
      }
      this.rejectAllPending(new Error(`pi exited (code=${code ?? "null"}, signal=${signal ?? "none"})`));
      this.emit("exit", { code, signal });
    });
  }

  private handleLine(line: string): void {
    let msg: Record<string, unknown>;
    try {
      msg = JSON.parse(line) as Record<string, unknown>;
    } catch {
      return;
    }

    if (msg.type === "response") {
      const matchedId = matchPendingRpcResponseId(this.pending, msg);
      if (matchedId) {
        const call = this.pending.get(matchedId)!;
        this.pending.delete(matchedId);
        clearTimeout(call.timer);
        if (msg.success === false) {
          const errMsg = typeof msg.error === "string" ? msg.error : "RPC command failed";
          call.reject(new Error(errMsg));
        } else {
          call.resolve(msg.data ?? null);
        }
        return;
      }
    }

    this.emit("event", msg);
  }

  sendRaw(payload: Record<string, unknown>): void {
    if (!this.child || this.closed || !this.child.stdin.writable) {
      throw new Error("Pi RPC process is not writable");
    }
    this.child.stdin.write(`${JSON.stringify(payload)}\n`);
  }

  call<T = unknown>(
    type: string,
    params: Record<string, unknown> = {},
    timeoutMs = 30_000,
  ): Promise<T> {
    if (!this.child || this.closed) {
      return Promise.reject(new Error("Pi RPC process is not running"));
    }
    const id = `kc_${++this.seq}`;
    return new Promise<T>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`Pi RPC timeout for ${type}`));
      }, timeoutMs);

      this.pending.set(id, {
        command: type,
        resolve: (data) => resolve(data as T),
        reject,
        timer,
      });

      try {
        this.sendRaw({ id, type, ...params });
      } catch (err) {
        clearTimeout(timer);
        this.pending.delete(id);
        reject(err instanceof Error ? err : new Error(String(err)));
      }
    });
  }

  stop(immediate = false): void {
    const proc = this.child;
    if (!proc || this.closed) return;
    this.closed = true;
    const pid = proc.pid;
    // 若进程已被 OS 回收，直接跳过发信号，避免误杀复用了同一 PID 的无关进程
    if (!pid || proc.exitCode !== null || proc.signalCode !== null) {
      this.treeReaped = true;
      return;
    }
    if (this.treeReaped) return;
    this.treeReaped = true;
    // 对齐 t3code：先发 SIGTERM 再等宽限期升级 SIGKILL，不在 SIGTERM 前关闭 stdin
    // （Pi 收到 stdin EOF 会跳过 SIGTERM 清理直接退出）。
    const result = terminateProcessTree(pid, {
      detached: this.detached,
      graceMs: immediate ? 800 : 1500,
    });
    this.cancelEscalation = result.cancelEscalation;
  }

  get pid(): number | undefined {
    return this.child?.pid;
  }

  get isAlive(): boolean {
    return this.child !== null && !this.closed;
  }

  private rejectAllPending(err: Error): void {
    for (const [id, call] of this.pending) {
      clearTimeout(call.timer);
      call.reject(err);
      this.pending.delete(id);
    }
  }
}
