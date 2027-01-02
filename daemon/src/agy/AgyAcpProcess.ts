import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import { terminateProcessTree } from "../processTree.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import { buildShadowEnv, logShadowHomePluginSync, prepareShadowHome, stripAgyHostAuthEnv } from "./shadowHome.ts";

interface JsonRpcMessage {
  readonly jsonrpc?: string;
  readonly id?: number | string;
  readonly method?: string;
  readonly params?: unknown;
  readonly result?: unknown;
  readonly error?: { readonly code: number; readonly message: string; readonly data?: unknown };
}

/** 供 `onRequest` 处理器抛出，或承接对端回传的标准 JSON-RPC error（保留 `data` 便于诊断）。 */
export class AcpJsonRpcError extends Error {
  readonly code: number;
  readonly data?: unknown;
  constructor(code: number, message: string, data?: unknown) {
    super(message);
    this.name = "AcpJsonRpcError";
    this.code = code;
    if (data !== undefined) this.data = data;
  }
}

export const ANTIGRAVITY_SIGN_IN_REQUIRED_MESSAGE =
  "Antigravity 需要登录认证，请先完成授权登录";

const MAX_STDERR_TAIL_CHARS = 16_384;
const MAX_STDERR_EXCERPT_CHARS = 600;
const MAX_RPC_ERROR_MESSAGE_CHARS = 500;
const MAX_STDOUT_BUFFER_CHARS = 32 * 1024 * 1024;

/** 脱敏并裁剪 agy stderr 尾部片段，避免把 OAuth token / API key 暴露到报错信息中。 */
export function sanitizeAcpStderrExcerpt(raw: string): string {
  const cleaned = raw
    .replace(/\b(Bearer\s+)[A-Za-z0-9._~+/=-]{8,}/gi, "$1[REDACTED]")
    .replace(/\b(AIza[0-9A-Za-z_-]{20,}|ya29\.[0-9A-Za-z._-]{12,}|sk-[A-Za-z0-9_-]{16,})\b/g, "[REDACTED]")
    .replace(/([?&](?:access_token|refresh_token|id_token|api_key|key|code|token)=)[^&\s"'<>]+/gi, "$1[REDACTED]")
    .replace(/("(?:access_token|refresh_token|id_token|api_?key|token|secret)"\s*:\s*")[^"]+(")/gi, "$1[REDACTED]$2")
    .replace(/\b((?:GEMINI|GOOGLE|OPENAI|ANTHROPIC)_API_KEY=)[^\s"'<>]+/gi, "$1[REDACTED]")
    .replace(/\r\n?/g, "\n")
    .trim();
  if (!cleaned) return "";
  if (cleaned.length <= MAX_STDERR_EXCERPT_CHARS) return cleaned;
  return `…${cleaned.slice(-MAX_STDERR_EXCERPT_CHARS).trimStart()}`;
}

interface PendingCall {
  readonly resolve: (value: unknown) => void;
  readonly reject: (error: Error) => void;
  readonly timer: NodeJS.Timeout;
}

export const ANTIGRAVITY_AUTH_STDOUT_PREFIX =
  "Open the following link to authenticate the ACP server: ";
export const ANTIGRAVITY_AUTH_BROWSER_MARKER = "__KEYCODE_ANTIGRAVITY_AUTH_URL__";

export interface AgyAcpOptions {
  readonly bin: string;
  readonly cwd: string;
  /** 影子 HOME；不传则沿用守护进程自己的 HOME。 */
  readonly home?: string | null;
  /** 若提供则完整覆盖子进程参数（如托管版 `["--uid="]` / `[]`）；不传则走 `["acp", ...extraArgs]`。 */
  readonly args?: readonly string[];
  readonly extraArgs?: readonly string[];
  /** 若提供则作为完整隔离环境变量直传（托管模式）；否则基于宿主机清洗并合并 `env`。 */
  readonly rawEnv?: NodeJS.ProcessEnv;
  readonly env?: Readonly<Record<string, string>>;
  readonly onNotification?: (method: string, params: unknown) => void;
  /** Agent → Client 请求（如 `session/request_permission`），返回值作为 JSON-RPC result。 */
  readonly onRequest?: (method: string, params: unknown) => Promise<unknown>;
  /** 认证流程捕获到 Google OAuth 授权链接（来自 stdout 前缀或 BROWSER helper 的 stderr 标记）。 */
  readonly onAuthorizationUrl?: (url: string) => void;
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
  private stderrLineBuffer = "";
  private stderrTail = "";
  private closed = false;
  private treeReaped = false;
  private readonly options: AgyAcpOptions;

  constructor(options: AgyAcpOptions) {
    this.options = options;
    let env: NodeJS.ProcessEnv;
    if (options.rawEnv) {
      env = { ...options.rawEnv };
    } else if (options.home) {
      logShadowHomePluginSync(options.home, prepareShadowHome(options.home, { extraEnv: options.env }), "agy acp");
      env = buildShadowEnv(options.home, { extraEnv: options.env });
    } else {
      env = stripAgyHostAuthEnv(process.env, options.env);
    }
    const args = options.args ? [...options.args] : ["acp", ...(options.extraArgs ?? [])];
    this.detached = process.platform !== "win32";

    const prepared = prepareCommandForSpawn(options.bin, args, { env });
    this.child = spawn(prepared.command, prepared.args, {
      cwd: options.cwd,
      env,
      detached: this.detached,
      stdio: ["pipe", "pipe", "pipe"],
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    }) as ChildProcessWithoutNullStreams;

    this.child.stdout.setEncoding("utf8");
    this.child.stdout.on("data", (chunk: string) => this.onData(chunk));
    this.child.stderr.setEncoding("utf8");
    this.child.stderr.on("data", (chunk: string) => {
      this.scanStderrForAuthUrl(chunk);
      this.stderrTail += chunk;
      if (this.stderrTail.length > MAX_STDERR_TAIL_CHARS) {
        this.stderrTail = this.stderrTail.slice(-MAX_STDERR_TAIL_CHARS);
      }
    });
    this.child.on("error", (err) => this.fail(`agy acp 启动失败: ${err.message}`));
    this.child.on("exit", (code, signal) => {
      // 主进程已由 libuv 回收：仅兜底清扫 detached 进程组内残留的子代理 / MCP / 子 shell 孤儿进程
      this.reapChildTree(800, true);
      const excerpt = code !== 0 || signal !== null ? this.stderrExcerpt : "";
      const suffix = excerpt ? `: ${excerpt}` : "";
      this.fail(`agy acp 已退出 (code=${code ?? "-"} signal=${signal ?? "-"})${suffix}`);
    });
    this.child.stdin.on("error", () => {});
  }

  get pid(): number | undefined {
    return this.child.pid;
  }

  get isClosed(): boolean {
    return this.closed;
  }

  /** 脱敏后的 stderr 尾部摘录，便于定位子进程崩溃或启动失败原因。 */
  get stderrExcerpt(): string {
    return sanitizeAcpStderrExcerpt(this.stderrTail);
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
    } else if (this.buffer.length > MAX_STDOUT_BUFFER_CHARS) {
      this.buffer = "";
      this.fail("agy acp stdout 单行输出超出安全上限");
      this.reapChildTree(500);
    }
  }

  private scanStderrForAuthUrl(chunk: string): void {
    this.stderrLineBuffer += chunk;
    let start = 0;
    let idx: number;
    while ((idx = this.stderrLineBuffer.indexOf("\n", start)) >= 0) {
      const line = this.stderrLineBuffer.slice(start, idx).trim();
      start = idx + 1;
      this.tryEmitAuthUrlLine(line);
    }
    if (start > 0) {
      this.stderrLineBuffer = this.stderrLineBuffer.slice(start);
    } else if (this.stderrLineBuffer.length > 32_768) {
      this.stderrLineBuffer = this.stderrLineBuffer.slice(-16_384);
    }
  }

  private tryEmitAuthUrlLine(line: string): boolean {
    if (!line) return false;
    let detectedUrl: string | null = null;
    if (line.startsWith(ANTIGRAVITY_AUTH_STDOUT_PREFIX)) {
      const url = line.slice(ANTIGRAVITY_AUTH_STDOUT_PREFIX.length).trim();
      if (url) detectedUrl = url;
    } else if (line.startsWith(ANTIGRAVITY_AUTH_BROWSER_MARKER)) {
      const raw = line.slice(ANTIGRAVITY_AUTH_BROWSER_MARKER.length).trim();
      try {
        const parsed = JSON.parse(raw) as unknown;
        if (typeof parsed === "string" && parsed.trim()) {
          detectedUrl = parsed.trim();
        }
      } catch {
        /* ignore malformed marker */
      }
    }
    if (!detectedUrl) return false;
    if (this.options.onAuthorizationUrl) {
      this.options.onAuthorizationUrl(detectedUrl);
    } else {
      // 非登录流程中若 agy 输出 OAuth 授权链接，立即中断避免干等 30s 超时并让上层精确触发 markAuthRequired。
      this.fail(ANTIGRAVITY_SIGN_IN_REQUIRED_MESSAGE);
      this.reapChildTree(500);
    }
    return true;
  }

  private dispatch(line: string): void {
    if (this.tryEmitAuthUrlLine(line)) return;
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
        const code = typeof message.error.code === "number" ? message.error.code : -32000;
        const baseMsg = message.error.message || "ACP JSON-RPC error";
        const detailsRaw =
          message.error.data &&
          typeof message.error.data === "object" &&
          typeof (message.error.data as { details?: unknown }).details === "string"
            ? sanitizeAcpStderrExcerpt((message.error.data as { details: string }).details)
            : "";
        const fullMsg = detailsRaw && !baseMsg.includes(detailsRaw) ? `${baseMsg}: ${detailsRaw}` : baseMsg;
        call.reject(new AcpJsonRpcError(code, fullMsg, message.error.data));
      } else {
        call.resolve(message.result ?? {});
      }
      return;
    }

    if (!message.method) return;

    // Agent → Client 请求：正常回 result，抛错回标准 JSON-RPC error。
    if (message.id !== undefined) {
      const id = message.id;
      Promise.resolve()
        .then(() => this.options.onRequest?.(message.method!, message.params))
        .then((result) => this.write({ jsonrpc: "2.0", id, result: result ?? {} }))
        .catch((err: unknown) => {
          const code = err instanceof AcpJsonRpcError ? err.code : -32603;
          const rawMessage = err instanceof Error ? err.message : String(err ?? "Internal error");
          const safeMessage = (rawMessage.trim() || "Internal error").slice(0, MAX_RPC_ERROR_MESSAGE_CHARS);
          this.write({ jsonrpc: "2.0", id, error: { code, message: safeMessage } });
        });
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
