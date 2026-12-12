import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import { terminateProcessTree } from "../processTree.ts";
import { buildShadowEnv, logShadowHomePluginSync, prepareShadowHome } from "./shadowHome.ts";

interface JsonRpcMessage {
  readonly jsonrpc?: string;
  readonly id?: number | string;
  readonly method?: string;
  readonly params?: unknown;
  readonly result?: unknown;
  readonly error?: { readonly code: number; readonly message: string };
}

interface PendingCall {
  readonly resolve: (value: unknown) => void;
  readonly reject: (error: Error) => void;
  readonly timer: NodeJS.Timeout;
}

export interface AgyAcpOptions {
  readonly bin: string;
  readonly cwd: string;
  /** 影子 HOME；不传则沿用守护进程自己的 HOME。 */
  readonly home?: string | null;
  readonly extraArgs?: readonly string[];
  readonly env?: Readonly<Record<string, string>>;
  readonly onNotification?: (method: string, params: unknown) => void;
  /** Agent → Client 请求（如 `session/request_permission`），返回值作为 JSON-RPC result。 */
  readonly onRequest?: (method: string, params: unknown) => Promise<unknown>;
  readonly onExit?: (reason: string) => void;
}

/**
 * 一个 `agy acp` 子进程：ACP 是换行分隔的 JSON-RPC 2.0，
 * 与 pi 的 RPC 分帧方式不同，但同样不需要任何 SDK 依赖。
 */

export class AgyAcpProcess {
  private readonly child: ChildProcessWithoutNullStreams;
  private readonly detached: boolean;
  private readonly pending = new Map<number | string, PendingCall>();
  private nextId = 1;
  private buffer = "";
  private closed = false;
  private treeReaped = false;
  private readonly options: AgyAcpOptions;

  constructor(options: AgyAcpOptions) {
    this.options = options;
    let env: NodeJS.ProcessEnv;
    if (options.home) {
      logShadowHomePluginSync(options.home, prepareShadowHome(options.home, { extraEnv: options.env }), "agy acp");
      env = buildShadowEnv(options.home, { extraEnv: options.env });
    } else if (options.env) {
      env = { ...process.env, ...options.env };
    } else {
      env = { ...process.env };
    }
    const args = ["acp", ...(options.extraArgs ?? [])];
    this.detached = process.platform !== "win32";

    this.child = spawn(options.bin, args, {
      cwd: options.cwd,
      env,
      detached: this.detached,
      stdio: ["pipe", "pipe", "pipe"],
    }) as ChildProcessWithoutNullStreams;

    this.child.stdout.setEncoding("utf8");
    this.child.stdout.on("data", (chunk: string) => this.onData(chunk));
    // agy 把诊断写 stderr，这里丢弃内容但保证不因背压阻塞子进程。
    this.child.stderr.on("data", () => {});
    this.child.on("error", (err) => this.fail(`agy acp 启动失败: ${err.message}`));
    this.child.on("exit", (code, signal) => {
      // 主进程已由 libuv 回收：仅兜底清扫 detached 进程组内残留的子代理 / MCP / 子 shell 孤儿进程
      this.reapChildTree(800, true);
      this.fail(`agy acp 已退出 (code=${code ?? "-"} signal=${signal ?? "-"})`);
    });
    this.child.stdin.on("error", () => {});
  }

  get pid(): number | undefined {
    return this.child.pid;
  }

  get isClosed(): boolean {
    return this.closed;
  }

  request<T = unknown>(method: string, params: unknown, timeoutMs = 60_000): Promise<T> {
    if (this.closed) return Promise.reject(new Error("agy acp 连接已关闭"));
    const id = this.nextId++;
    return new Promise<T>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`agy acp 请求超时: ${method}`));
      }, timeoutMs);
      this.pending.set(id, {
        resolve: (value) => resolve(value as T),
        reject,
        timer,
      });
      this.write({ jsonrpc: "2.0", id, method, params });
    });
  }

  notify(method: string, params: unknown): void {
    if (this.closed) return;
    this.write({ jsonrpc: "2.0", method, params });
  }

  kill(): void {
    if (this.closed) {
      this.reapChildTree(1500);
      return;
    }
    this.closed = true;
    this.rejectAll(new Error("agy acp 已关闭"));
    this.reapChildTree(1500);
  }

  private reapChildTree(graceMs: number, rootAlreadyExited = false): void {
    if (this.treeReaped) return;
    this.treeReaped = true;
    terminateProcessTree(this.child.pid, {
      detached: this.detached,
      graceMs,
      skipRootSignaling: rootAlreadyExited,
    });
  }

  private write(message: JsonRpcMessage): void {
    if (this.closed) return;
    try {
      this.child.stdin.write(`${JSON.stringify(message)}\n`);
    } catch {
      this.fail("agy acp 写入失败");
    }
  }

  private onData(chunk: string): void {
    this.buffer += chunk;
    let start = 0;
    let index: number;
    while ((index = this.buffer.indexOf("\n", start)) >= 0) {
      const line = this.buffer.slice(start, index).trim();
      start = index + 1;
      if (line) this.dispatch(line);
    }
    if (start > 0) {
      this.buffer = this.buffer.slice(start);
    }
  }

  private dispatch(line: string): void {
    let message: JsonRpcMessage;
    try {
      message = JSON.parse(line) as JsonRpcMessage;
    } catch {
      return;
    }

    // 响应：有 id、没有 method
    if (message.id !== undefined && message.method === undefined) {
      const call = this.pending.get(message.id);
      if (!call) return;
      this.pending.delete(message.id);
      clearTimeout(call.timer);
      if (message.error) {
        call.reject(new Error(message.error.message));
      } else {
        call.resolve(message.result ?? {});
      }
      return;
    }

    if (!message.method) return;

    // Agent → Client 请求：需要回一个 result
    if (message.id !== undefined) {
      const id = message.id;
      Promise.resolve(this.options.onRequest?.(message.method, message.params))
        .then((result) => this.write({ jsonrpc: "2.0", id, result: result ?? {} }))
        .catch(() => this.write({ jsonrpc: "2.0", id, result: {} }));
      return;
    }

    try {
      this.options.onNotification?.(message.method, message.params);
    } catch {
      /* 通知处理失败不应打断连接 */
    }
  }

  private fail(reason: string): void {
    if (this.closed) return;
    this.closed = true;
    this.rejectAll(new Error(reason));
    this.options.onExit?.(reason);
  }

  private rejectAll(error: Error): void {
    for (const [, call] of this.pending) {
      clearTimeout(call.timer);
      call.reject(error);
    }
    this.pending.clear();
  }
}
