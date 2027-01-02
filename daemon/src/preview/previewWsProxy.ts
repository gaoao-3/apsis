import type { IncomingMessage } from "node:http";
import net from "node:net";
import type { Duplex } from "node:stream";
import { sha256 } from "../auth.ts";
import type { KeyCodeDatabase } from "../db.ts";
import {
  isNativePreviewWsAvailable,
  nativePreviewWsOpen,
  type NativePreviewWsHandle,
} from "../native/nativeBridge.ts";
import {
  BLOCKED_PROXY_PORTS,
  extractPreviewCookieToken,
  extractPreviewRefererPort,
  PREVIEW_WS_TOKEN_PARAM,
  sanitizePreviewUpstreamPath,
  stripPreviewCookie,
  type PreviewTokenStore,
} from "./previewService.ts";

export interface MinimalWebSocketLike {
  readyState: number;
  send(data: string | Buffer): void;
  close(code?: number, reason?: string): void;
  on(event: "message", cb: (data: Buffer | ArrayBuffer | Buffer[], isBinary: boolean) => void): void;
  on(event: "close", cb: (code: number, reason: Buffer) => void): void;
  on(event: "error", cb: (err: Error) => void): void;
}

export interface MinimalWebSocketServerCtor {
  new (opts: {
    noServer: true;
    handleProtocols?: (protocols: Set<string>, req: IncomingMessage) => string | false;
  }): {
    handleUpgrade(
      req: IncomingMessage,
      socket: Duplex,
      head: Buffer,
      cb: (ws: MinimalWebSocketLike) => void,
    ): void;
  };
}

export interface PreviewWsProxyContext {
  readonly wssCtor: MinimalWebSocketServerCtor;
  readonly previewTokens: PreviewTokenStore;
  readonly db?: Pick<KeyCodeDatabase, "findDeviceByTokenHash"> | null;
  readonly selfPort: number;
}

export interface ParsedPreviewWsTarget {
  readonly port: number;
  readonly upstreamPathWithQuery: string;
}

const PREVIEW_WS_PATH_RE = /^\/api\/preview\/proxy\/(\d+)(\/.*)?$/;

export function parsePreviewWsTarget(
  rawUrl: string | undefined,
  refererHeader: string | undefined,
  requestHost?: string | undefined,
): ParsedPreviewWsTarget | null {
  let url: URL;
  try {
    url = new URL(rawUrl ?? "/", "http://127.0.0.1");
  } catch {
    return null;
  }
  const m = PREVIEW_WS_PATH_RE.exec(url.pathname);
  if (m?.[1]) {
    const port = Number.parseInt(m[1], 10);
    if (!Number.isInteger(port)) return null;
    const restPath = m[2] || "/";
    const upstreamPathWithQuery = `${restPath}${url.search}`;
    return { port, upstreamPathWithQuery };
  }

  // Leave Daemon's own WebSocket routes untouched
  if (url.pathname === "/ws" || url.pathname.startsWith("/api/")) {
    return null;
  }

  // Fallback for root-relative HMR WS (e.g. `/_next/webpack-hmr` or `/`) opened from a proxied page
  const refPort = extractPreviewRefererPort(refererHeader, requestHost);
  if (refPort !== null) {
    return {
      port: refPort,
      upstreamPathWithQuery: `${url.pathname || "/"}${url.search}`,
    };
  }
  return null;
}

function writeHttpRejection(socket: Duplex, status: number, text: string, body?: string): void {
  const payload = body ?? text;
  const resp =
    `HTTP/1.1 ${status} ${text}\r\n` +
    `Content-Type: text/plain; charset=utf-8\r\n` +
    `Content-Length: ${Buffer.byteLength(payload)}\r\n` +
    `Connection: close\r\n\r\n${payload}`;
  try {
    socket.end(resp);
  } catch {
    try {
      socket.destroy();
    } catch {
      // ignore
    }
  }
}

function extractBearerToken(headerValue: string | undefined): string | null {
  if (!headerValue) return null;
  const match = /^Bearer\s+(.+)$/i.exec(headerValue.trim());
  return match?.[1]?.trim() || null;
}

function isAuthorizedPreviewWsUpgrade(
  req: IncomingMessage,
  ctx: Pick<PreviewWsProxyContext, "previewTokens" | "db">,
): boolean {
  let url: URL;
  try {
    url = new URL(req.url ?? "/", "http://127.0.0.1");
  } catch {
    return false;
  }
  const cookieHeader = typeof req.headers.cookie === "string" ? req.headers.cookie : undefined;
  const authHeader =
    typeof req.headers.authorization === "string" ? req.headers.authorization : undefined;

  const candidates = [
    extractPreviewCookieToken(cookieHeader),
    url.searchParams.get(PREVIEW_WS_TOKEN_PARAM)?.trim() || null,
    extractBearerToken(authHeader),
    url.searchParams.get("token")?.trim() || null,
  ];

  for (const tok of candidates) {
    if (!tok) continue;
    if (ctx.previewTokens.verify(tok)) return true;
    if (ctx.db && ctx.db.findDeviceByTokenHash(sha256(tok))) return true;
  }
  return false;
}

function sanitizeWsCloseCode(code: number): number {
  if (!Number.isInteger(code)) return 1000;
  // RFC 6455 reserved status codes that MUST NOT be sent in a Close frame on the wire
  if (code === 1004 || code === 1005 || code === 1006 || code === 1015) return 1000;
  if (code >= 1000 && code <= 4999) return code;
  return 1000;
}

function parseRequestedProtocols(header: string | string[] | undefined): string[] {
  const raw = Array.isArray(header) ? header.join(",") : header ?? "";
  return raw
    .split(",")
    .map((p) => p.trim())
    .filter(Boolean);
}

function proxyRawUpgradeFallback(
  req: IncomingMessage,
  clientSocket: Duplex,
  head: Buffer,
  target: ParsedPreviewWsTarget,
): void {
  const cleanPath = sanitizePreviewUpstreamPath(target.upstreamPathWithQuery);
  const upstream = net.connect({ host: "127.0.0.1", port: target.port });

  const cleanup = () => {
    try {
      upstream.destroy();
    } catch {
      // ignore
    }
    try {
      clientSocket.destroy();
    } catch {
      // ignore
    }
  };

  upstream.setTimeout(5_000, () => {
    if (!upstream.writableEnded) {
      writeHttpRejection(clientSocket, 504, "Gateway Timeout", "Upstream WebSocket timeout");
    }
    cleanup();
  });

  upstream.once("error", () => {
    writeHttpRejection(clientSocket, 502, "Bad Gateway", "Upstream WebSocket unreachable");
    cleanup();
  });

  upstream.once("connect", () => {
    upstream.setTimeout(0);
    const lines: string[] = [`GET ${cleanPath} HTTP/1.1`];
    const skip = new Set(["host", "origin", "cookie", "authorization"]);
    for (let i = 0; i < req.rawHeaders.length; i += 2) {
      const k = req.rawHeaders[i];
      const v = req.rawHeaders[i + 1];
      if (!k || v === undefined) continue;
      if (skip.has(k.toLowerCase())) continue;
      lines.push(`${k}: ${v}`);
    }
    lines.push(`Host: localhost:${target.port}`);
    lines.push(`Origin: http://localhost:${target.port}`);
    const rawCookie = typeof req.headers.cookie === "string" ? req.headers.cookie : "";
    const cleanedCookie = rawCookie ? stripPreviewCookie(rawCookie) : "";
    if (cleanedCookie) {
      lines.push(`Cookie: ${cleanedCookie}`);
    }
    lines.push("", "");

    upstream.write(lines.join("\r\n"));
    if (head.length > 0) upstream.write(head);

    upstream.pipe(clientSocket);
    clientSocket.pipe(upstream);
  });

  clientSocket.once("error", cleanup);
  clientSocket.once("close", () => {
    try {
      upstream.end();
    } catch {
      // ignore
    }
  });
  upstream.once("close", () => {
    try {
      clientSocket.end();
    } catch {
      // ignore
    }
  });
}

/**
 * Handles an incoming HTTP `Upgrade: websocket` request if it targets Apsis Preview Proxy.
 * Returns `true` when claimed (even if rejected with 401/403/502), or `false` to let Hono handle it.
 */
export function tryHandlePreviewWsUpgrade(
  req: IncomingMessage,
  socket: Duplex,
  head: Buffer,
  ctx: PreviewWsProxyContext,
): boolean {
  const referer = typeof req.headers.referer === "string" ? req.headers.referer : undefined;
  const reqHost = typeof req.headers.host === "string" ? req.headers.host : undefined;
  const target = parsePreviewWsTarget(req.url, referer, reqHost);
  if (!target) {
    return false;
  }

  if (!isAuthorizedPreviewWsUpgrade(req, ctx)) {
    writeHttpRejection(socket, 401, "Unauthorized", "未提供有效的预览认证令牌");
    return true;
  }

  if (target.port < 1024 || target.port > 65535) {
    writeHttpRejection(socket, 400, "Bad Request", "仅允许代理 1024-65535 范围的本机端口");
    return true;
  }
  if (ctx.selfPort > 0 && target.port === ctx.selfPort) {
    writeHttpRejection(socket, 403, "Forbidden", "禁止递归代理 Apsis 守护进程自身端口");
    return true;
  }
  if (BLOCKED_PROXY_PORTS.has(target.port)) {
    writeHttpRejection(socket, 403, "Forbidden", `端口 ${target.port} 已禁止代理访问`);
    return true;
  }

  if (!isNativePreviewWsAvailable()) {
    // Graceful fallback when native Rust addon is absent or APSIS_DISABLE_NATIVE=1
    proxyRawUpgradeFallback(req, socket, head, target);
    return true;
  }

  const requestedProtocols = parseRequestedProtocols(req.headers["sec-websocket-protocol"]);
  const rawCookie = typeof req.headers.cookie === "string" ? req.headers.cookie : null;
  const headCopy = Buffer.from(head);

  // Primary path: non-blocking async Rust `apsis-native` full-duplex tokio-tungstenite tunnel
  const queuedFromUpstream: Array<{ kind: "text"; data: string } | { kind: "bin"; data: Buffer }> = [];
  let earlyClose: { code: number; reason: string } | null = null;
  let clientWs: MinimalWebSocketLike | null = null;
  let closed = false;
  let abortedBeforeUpgrade = false;

  const onSocketAborted = () => {
    abortedBeforeUpgrade = true;
  };
  socket.once("close", onSocketAborted);
  socket.once("error", onSocketAborted);

  void nativePreviewWsOpen(
    {
      port: target.port,
      selfPort: ctx.selfPort,
      upstreamPathAndQuery: target.upstreamPathWithQuery,
      protocols: requestedProtocols,
      cookie: rawCookie,
      connectTimeoutMs: 3_500,
    },
    (text) => {
      if (closed) return;
      if (clientWs && clientWs.readyState === 1) {
        clientWs.send(text);
      } else {
        queuedFromUpstream.push({ kind: "text", data: text });
      }
    },
    (bin) => {
      if (closed) return;
      if (clientWs && clientWs.readyState === 1) {
        clientWs.send(bin);
      } else {
        queuedFromUpstream.push({ kind: "bin", data: bin });
      }
    },
    (code, reason) => {
      if (closed) return;
      closed = true;
      if (clientWs) {
        try {
          if (clientWs.readyState === 0 || clientWs.readyState === 1) {
            clientWs.close(sanitizeWsCloseCode(code), reason.slice(0, 120));
          }
        } catch {
          // ignore
        }
      } else {
        earlyClose = { code, reason };
      }
    },
  )
    .then((handle: NativePreviewWsHandle | null) => {
      socket.off("close", onSocketAborted);
      socket.off("error", onSocketAborted);

      if (!handle) {
        if (!abortedBeforeUpgrade && !socket.destroyed) {
          proxyRawUpgradeFallback(req, socket, headCopy, target);
        }
        return;
      }

      if (abortedBeforeUpgrade || socket.destroyed) {
        closed = true;
        handle.close(1001, "client closed before upgrade");
        return;
      }

      const negotiated = handle.negotiatedProtocol;
      const wss = new ctx.wssCtor({
        noServer: true,
        handleProtocols: () => (negotiated ? negotiated : false),
      });

      wss.handleUpgrade(req, socket, headCopy, (ws) => {
        clientWs = ws;
        for (const item of queuedFromUpstream) {
          if (ws.readyState !== 1) break;
          ws.send(item.data);
        }
        queuedFromUpstream.length = 0;

        if (earlyClose) {
          try {
            ws.close(sanitizeWsCloseCode(earlyClose.code), earlyClose.reason.slice(0, 120));
          } catch {
            // ignore
          }
          return;
        }

        ws.on("message", (data, isBinary) => {
          if (closed) return;
          if (isBinary) {
            const buf = Array.isArray(data)
              ? Buffer.concat(data)
              : Buffer.isBuffer(data)
                ? data
                : Buffer.from(data);
            handle.sendBinary(buf);
          } else {
            const str = Array.isArray(data)
              ? Buffer.concat(data).toString("utf8")
              : Buffer.isBuffer(data)
                ? data.toString("utf8")
                : Buffer.from(data).toString("utf8");
            handle.sendText(str);
          }
        });

        ws.on("close", (code, reasonBuf) => {
          if (closed) return;
          closed = true;
          handle.close(sanitizeWsCloseCode(code), reasonBuf.toString("utf8").slice(0, 120));
        });

        ws.on("error", () => {
          if (closed) return;
          closed = true;
          handle.close(1011, "client socket error");
        });
      });
    })
    .catch((err: unknown) => {
      socket.off("close", onSocketAborted);
      socket.off("error", onSocketAborted);
      if (!abortedBeforeUpgrade && !socket.destroyed) {
        const msg = err instanceof Error ? err.message : "Upstream WebSocket connection failed";
        writeHttpRejection(socket, 502, "Bad Gateway", msg);
      }
    });

  return true;
}

/**
 * Wraps `@hono/node-ws`'s `injectWebSocket` so Preview Proxy WebSocket upgrades (Vite/Next HMR)
 * are exclusively handled BEFORE Hono's catch-all upgrade listener, while keeping `/ws`,
 * `/api/hub/voice/ws`, and `/api/hub/terminals/:tid/ws` routed identically to Hono.
 */
export function attachWebSocketsWithPreviewProxy<TServer extends { on(event: string, cb: (...args: any[]) => void): unknown }>(
  server: TServer,
  injectWebSocket: (s: TServer) => void,
  ctx: PreviewWsProxyContext,
): void {
  const honoUpgradeListeners: Array<(req: IncomingMessage, socket: Duplex, head: Buffer) => void> = [];
  const proxyServer = {
    on(event: string, listener: (...args: any[]) => void) {
      if (event === "upgrade") {
        honoUpgradeListeners.push(listener);
      } else {
        server.on(event, listener);
      }
      return proxyServer;
    },
  };

  injectWebSocket(proxyServer as unknown as TServer);

  server.on("upgrade", (req: IncomingMessage, socket: Duplex, head: Buffer) => {
    try {
      if (tryHandlePreviewWsUpgrade(req, socket, head, ctx)) {
        return;
      }
      for (const listener of honoUpgradeListeners) {
        listener(req, socket, head);
      }
    } catch {
      writeHttpRejection(socket, 400, "Bad Request");
    }
  });
}
