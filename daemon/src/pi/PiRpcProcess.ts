import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import { EventEmitter } from "node:events";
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
  readonly resolve: (data: unknown) => void;
  readonly reject: (err: Error) => void;
  readonly timer: ReturnType<typeof setTimeout>;
}

/**
 * Low-level JSONL framing over `pi --mode rpc`.
 * Uses strict LF splitting on raw UTF-8 buffers per Pi docs (never `readline`).
 */
export class PiRpcProcess extends EventEmitter {
  private child: ChildProcessWithoutNullStreams | null = null;
  private detached = false;
  private buffer: Buffer<ArrayBufferLike> = Buffer.alloc(0);
  private seq = 0;
  private pending = new Map<string, PendingRpcCall>();
  private closed = false;
  private treeReaped = false;
  private stopTimer: NodeJS.Timeout | null = null;

  start(opts: PiRpcStartOptions): void {
    if (this.child) return;

    const args: string[] = ["--mode", "rpc"];
    if (opts.ephemeral) {
      args.push("--no-session");
    } else {
      if (opts.sessionDir) args.push("--session-dir", opts.sessionDir);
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
      this.buffer = Buffer.concat([this.buffer, chunk]);
      this.drainLines();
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
      if (this.stopTimer) {
        clearTimeout(this.stopTimer);
        this.stopTimer = null;
      }
      this.closed = true;
      this.child = null;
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

  private drainLines(): void {
    while (true) {
      const nl = this.buffer.indexOf(0x0a);
      if (nl === -1) break;
      const lineBuf = this.buffer.subarray(0, nl);
      this.buffer = this.buffer.subarray(nl + 1);
      const line = lineBuf.toString("utf8").replace(/\r$/, "").trim();
      if (!line) continue;

      let msg: Record<string, unknown>;
      try {
        msg = JSON.parse(line) as Record<string, unknown>;
      } catch {
        continue;
      }

      if (msg.type === "response" && typeof msg.id === "string") {
        const call = this.pending.get(msg.id);
        if (call) {
          this.pending.delete(msg.id);
          clearTimeout(call.timer);
          if (msg.success === false) {
            const errMsg = typeof msg.error === "string" ? msg.error : "RPC command failed";
            call.reject(new Error(errMsg));
          } else {
            call.resolve(msg.data ?? null);
          }
          continue;
        }
      }

      this.emit("event", msg);
    }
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
    try {
      proc.stdin.end();
    } catch {
      // ignore
    }
    if (immediate) {
      if (this.stopTimer) {
        clearTimeout(this.stopTimer);
        this.stopTimer = null;
      }
      if (!this.treeReaped) {
        this.treeReaped = true;
        terminateProcessTree(pid, { detached: this.detached, graceMs: 1200 });
      }
      return;
    }
    this.stopTimer = setTimeout(() => {
      this.stopTimer = null;
      if (this.treeReaped) return;
      this.treeReaped = true;
      terminateProcessTree(pid, { detached: this.detached, graceMs: 1500 });
    }, 1000);
    this.stopTimer.unref();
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
