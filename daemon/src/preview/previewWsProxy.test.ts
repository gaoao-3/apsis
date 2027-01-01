import { serve } from "@hono/node-server";
import { createNodeWebSocket } from "@hono/node-ws";
import { Hono } from "hono";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import http from "node:http";
import type { AddressInfo } from "node:net";
import test from "node:test";
import {
  getNativeRuntimeInfo,
  nativePreviewWsActiveCount,
  nativePreviewWsDisposeAll,
  resetNativeBridgeCacheForTests,
} from "../native/nativeBridge.ts";
import {
  PREVIEW_COOKIE_NAME,
  PREVIEW_WS_TOKEN_PARAM,
  PreviewTokenStore,
  discoverLocalWebServers,
  rewriteHtmlForProxy,
} from "./previewService.ts";
import {
  attachWebSocketsWithPreviewProxy,
  parsePreviewWsTarget,
  type MinimalWebSocketLike,
  type MinimalWebSocketServerCtor,
} from "./previewWsProxy.ts";

async function waitFor(predicate: () => boolean, timeoutMs = 4_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (predicate()) return;
    await new Promise((r) => setTimeout(r, 25));
  }
  throw new Error("Timed out waiting for preview WS condition");
}

interface CapturedUpgrade {
  readonly url: string;
  readonly host: string | undefined;
  readonly origin: string | undefined;
  readonly protocol: string | undefined;
  readonly cookie: string | undefined;
}

interface MockHmrServer {
  readonly port: number;
  readonly upgrades: CapturedUpgrade[];
  close(): Promise<void>;
}

async function startMockViteHmrServer(
  wssCtor: MinimalWebSocketServerCtor,
  opts?: { readonly acceptProtocol?: string; readonly greetText?: string },
): Promise<MockHmrServer> {
  const acceptProtocol = opts?.acceptProtocol ?? "vite-hmr";
  const greetText = opts?.greetText ?? JSON.stringify({ type: "connected", server: "mock-vite-6" });
  const upgrades: CapturedUpgrade[] = [];

  const wss = new wssCtor({
    noServer: true,
    handleProtocols: (protocols) => {
      if (acceptProtocol && protocols.has(acceptProtocol)) return acceptProtocol;
      return false;
    },
  });

  const server = http.createServer((_req, res) => {
    res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
    res.end("<html><head><title>Mock Vite 6 App</title></head><body>ok</body></html>");
  });

  server.on("upgrade", (req, socket, head) => {
    upgrades.push({
      url: req.url ?? "",
      host: req.headers.host,
      origin: req.headers.origin,
      protocol:
        typeof req.headers["sec-websocket-protocol"] === "string"
          ? req.headers["sec-websocket-protocol"]
          : undefined,
      cookie: typeof req.headers.cookie === "string" ? req.headers.cookie : undefined,
    });

    wss.handleUpgrade(req, socket, head, (ws: MinimalWebSocketLike) => {
      ws.send(greetText);
      ws.on("message", (data, isBinary) => {
        if (isBinary) {
          const buf = Array.isArray(data)
            ? Buffer.concat(data)
            : Buffer.isBuffer(data)
              ? data
              : Buffer.from(data);
          ws.send(Buffer.concat([Buffer.from([0xaa, 0xbb]), buf]));
        } else {
          const txt = Array.isArray(data)
            ? Buffer.concat(data).toString("utf8")
            : Buffer.isBuffer(data)
              ? data.toString("utf8")
              : Buffer.from(data).toString("utf8");
          ws.send(JSON.stringify({ type: "hmr-echo", received: txt }));
        }
      });
    });
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = (server.address() as AddressInfo).port;
  return {
    port,
    upgrades,
    close: () =>
      new Promise<void>((resolve) => {
        server.close(() => resolve());
      }),
  };
}

interface ProxyHarness {
  readonly port: number;
  readonly previewTokens: PreviewTokenStore;
  readonly wssCtor: MinimalWebSocketServerCtor;
  close(): Promise<void>;
}

async function startPreviewProxyHarness(): Promise<ProxyHarness> {
  const app = new Hono();
  const previewTokens = new PreviewTokenStore();
  const { wss, injectWebSocket, upgradeWebSocket } = createNodeWebSocket({ app });
  const wssCtor = wss.constructor as unknown as MinimalWebSocketServerCtor;

  // Coexistence route: normal Hono WebSocket `/ws` must stay completely unaffected
  app.get(
    "/ws",
    upgradeWebSocket(() => ({
      onOpen(_evt, ws) {
        ws.send(JSON.stringify({ type: "hono-ws-ok" }));
      },
      onMessage(evt, ws) {
        ws.send(`hono-echo:${String(evt.data)}`);
      },
    })),
  );

  let selfPort = 0;
  const server = await new Promise<ReturnType<typeof serve>>((resolve) => {
    const s = serve({ fetch: app.fetch, hostname: "127.0.0.1", port: 0 }, (info) => {
      selfPort = info.port;
      resolve(s);
    });
  });

  attachWebSocketsWithPreviewProxy(server, injectWebSocket, {
    wssCtor,
    previewTokens,
    db: null,
    selfPort,
  });

  return {
    port: selfPort,
    previewTokens,
    wssCtor,
    close: () =>
      new Promise<void>((resolve) => {
        nativePreviewWsDisposeAll();
        server.close(() => resolve());
      }),
  };
}

function rawWsUpgradeProbe(opts: {
  readonly port: number;
  readonly path: string;
  readonly headers?: Record<string, string>;
}): Promise<{
  readonly statusCode: number;
  readonly headers: http.IncomingHttpHeaders;
  readonly firstTextFrame?: string;
}> {
  return new Promise((resolve, reject) => {
    const key = crypto.randomBytes(16).toString("base64");
    const req = http.request({
      host: "127.0.0.1",
      port: opts.port,
      path: opts.path,
      headers: {
        Connection: "Upgrade",
        Upgrade: "websocket",
        "Sec-WebSocket-Version": "13",
        "Sec-WebSocket-Key": key,
        ...opts.headers,
      },
    });

    req.once("response", (res) => {
      res.resume();
      resolve({ statusCode: res.statusCode ?? 0, headers: res.headers });
    });

    req.once("upgrade", (res, socket, head) => {
      let buf: Buffer = Buffer.from(head);
      const tryParseTextFrame = (): string | null => {
        if (buf.length < 2) return null;
        const opcode = buf[0]! & 0x0f;
        const masked = (buf[1]! & 0x80) !== 0;
        let len = buf[1]! & 0x7f;
        let offset = 2;
        if (len === 126) {
          if (buf.length < 4) return null;
          len = buf.readUInt16BE(2);
          offset = 4;
        }
        if (masked || opcode !== 0x1) return null;
        if (buf.length < offset + len) return null;
        return buf.subarray(offset, offset + len).toString("utf8");
      };

      const finish = (firstTextFrame?: string) => {
        clearTimeout(timer);
        socket.destroy();
        resolve({ statusCode: res.statusCode ?? 101, headers: res.headers, firstTextFrame });
      };

      const timer = setTimeout(() => finish(undefined), 1_500);
      const immediate = tryParseTextFrame();
      if (immediate !== null) {
        finish(immediate);
        return;
      }
      socket.on("data", (chunk: Buffer) => {
        buf = Buffer.concat([buf, chunk]);
        const text = tryParseTextFrame();
        if (text !== null) finish(text);
      });
    });

    req.once("error", reject);
    req.end();
  });
}

async function runViteHmrBidirectionalCheck(
  proxyPort: number,
  upstreamPort: number,
  previewToken: string,
): Promise<void> {
  const wsUrl = `ws://127.0.0.1:${proxyPort}/api/preview/proxy/${upstreamPort}/?token=vite_hmr_secret_42&${PREVIEW_WS_TOKEN_PARAM}=${encodeURIComponent(previewToken)}`;
  const ws = new WebSocket(wsUrl, ["vite-hmr"]);
  ws.binaryType = "arraybuffer";

  const receivedText: string[] = [];
  const receivedBinary: Uint8Array[] = [];

  await new Promise<void>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error("WebSocket open timeout")), 4_000);
    ws.addEventListener("open", () => {
      clearTimeout(timer);
      resolve();
    });
    ws.addEventListener("error", () => {
      clearTimeout(timer);
      reject(new Error("WebSocket connection error"));
    });
  });

  assert.equal(ws.protocol, "vite-hmr", "must negotiate and echo vite-hmr subprotocol");

  ws.addEventListener("message", (evt) => {
    if (typeof evt.data === "string") {
      receivedText.push(evt.data);
    } else if (evt.data instanceof ArrayBuffer) {
      receivedBinary.push(new Uint8Array(evt.data));
    }
  });

  await waitFor(() => receivedText.some((m) => m.includes("mock-vite-6")));

  ws.send(JSON.stringify({ type: "ping", from: "apsis-client" }));
  await waitFor(() => receivedText.some((m) => m.includes("hmr-echo") && m.includes("apsis-client")));

  ws.send(new Uint8Array([0x10, 0x20, 0x30]));
  await waitFor(() => receivedBinary.length > 0);
  assert.deepEqual(Array.from(receivedBinary[0]!), [0xaa, 0xbb, 0x10, 0x20, 0x30]);

  const closed = new Promise<void>((resolve) => {
    ws.addEventListener("close", () => resolve());
  });
  ws.close(1000, "done");
  await closed;
}

test("parsePreviewWsTarget 正确路由前缀代理路径、Referer 根路径并放行 Daemon 自有 WS", () => {
  assert.deepEqual(
    parsePreviewWsTarget("/api/preview/proxy/5173/?token=vite_tok&__apsis_pt=pv_1", undefined),
    { port: 5173, upstreamPathWithQuery: "/?token=vite_tok&__apsis_pt=pv_1" },
  );
  assert.deepEqual(
    parsePreviewWsTarget("/_next/webpack-hmr?page=/", "https://dev.ts.net/api/preview/proxy/3000/dashboard"),
    { port: 3000, upstreamPathWithQuery: "/_next/webpack-hmr?page=/" },
  );
  assert.equal(parsePreviewWsTarget("/ws?token=kc_1", "https://dev.ts.net/api/preview/proxy/3000/"), null);
  assert.equal(parsePreviewWsTarget("/api/hub/voice/ws", "https://dev.ts.net/api/preview/proxy/3000/"), null);
  assert.equal(parsePreviewWsTarget("/_next/webpack-hmr", undefined), null);
});

test("rewriteHtmlForProxy 注入 WebSocket + EventSource HMR 垫片并携带预览令牌", () => {
  const html = "<html><head><title>Vite</title></head><body><script type=\"module\" src=\"/@vite/client\"></script></body></html>";
  const out = rewriteHtmlForProxy(html, "/api/preview/proxy/5173", "pv_test_token");
  assert.ok(out.includes('src="/api/preview/proxy/5173/@vite/client"'));
  assert.ok(out.includes("window.WebSocket"));
  assert.ok(out.includes("window.EventSource"));
  assert.ok(out.includes("__apsis_pt"));
  assert.ok(out.includes("pv_test_token"));
});

test("Rust native tokio-tungstenite 全双工穿透 Vite 6 HMR（子协议、文本+二进制、鉴权剥离、Referer Next.js、安全拦截与 Hono /ws 共存）", async (t) => {
  resetNativeBridgeCacheForTests();
  if (!getNativeRuntimeInfo()) {
    t.skip("native .node addon not built for this platform yet");
    return;
  }

  const proxy = await startPreviewProxyHarness();
  const viteMock = await startMockViteHmrServer(proxy.wssCtor, {
    acceptProtocol: "vite-hmr",
    greetText: JSON.stringify({ type: "connected", server: "mock-vite-6" }),
  });
  const nextMock = await startMockViteHmrServer(proxy.wssCtor, {
    acceptProtocol: "",
    greetText: JSON.stringify({ action: "built", hash: "next-hmr-ok" }),
  });

  try {
    const pvToken = proxy.previewTokens.mint().token;

    // 1. Live Vite 6 HMR full-duplex tunnel through Rust tokio-tungstenite
    await runViteHmrBidirectionalCheck(proxy.port, viteMock.port, pvToken);
    assert.equal(viteMock.upgrades.length, 1);
    const viteReq = viteMock.upgrades[0]!;
    assert.equal(viteReq.url, "/?token=vite_hmr_secret_42", "must preserve Vite ?token= and strip __apsis_pt");
    assert.equal(viteReq.host, `localhost:${viteMock.port}`);
    assert.equal(viteReq.origin, `http://localhost:${viteMock.port}`);
    assert.equal(viteReq.protocol, "vite-hmr");

    await waitFor(() => nativePreviewWsActiveCount() === 0);
    assert.equal(nativePreviewWsActiveCount(), 0);

    // 2. Referer-matched Next.js `/_next/webpack-hmr` with HttpOnly Cookie (strips apsis_preview_token, preserves app cookie)
    const nextProbe = await rawWsUpgradeProbe({
      port: proxy.port,
      path: "/_next/webpack-hmr?page=/dashboard",
      headers: {
        Referer: `http://127.0.0.1:${proxy.port}/api/preview/proxy/${nextMock.port}/dashboard`,
        Cookie: `app_sid=keepme; ${PREVIEW_COOKIE_NAME}=${encodeURIComponent(pvToken)}`,
      },
    });
    assert.equal(nextProbe.statusCode, 101);
    assert.ok(nextProbe.firstTextFrame?.includes("next-hmr-ok"));
    assert.equal(nextMock.upgrades.length, 1);
    assert.equal(nextMock.upgrades[0]!.url, "/_next/webpack-hmr?page=/dashboard");
    assert.equal(nextMock.upgrades[0]!.cookie, "app_sid=keepme");

    // 3. Security gates: unauthenticated -> 401, blocked DB port 5432 -> 403, self-port recursion -> 403
    const unauth = await rawWsUpgradeProbe({
      port: proxy.port,
      path: `/api/preview/proxy/${viteMock.port}/`,
    });
    assert.equal(unauth.statusCode, 401);

    const blocked = await rawWsUpgradeProbe({
      port: proxy.port,
      path: `/api/preview/proxy/5432/?${PREVIEW_WS_TOKEN_PARAM}=${encodeURIComponent(pvToken)}`,
    });
    assert.equal(blocked.statusCode, 403);

    const selfBlocked = await rawWsUpgradeProbe({
      port: proxy.port,
      path: `/api/preview/proxy/${proxy.port}/?${PREVIEW_WS_TOKEN_PARAM}=${encodeURIComponent(pvToken)}`,
    });
    assert.equal(selfBlocked.statusCode, 403);

    // 4. Coexistence: Hono `/ws` route still works undisturbed
    const honoWs = new WebSocket(`ws://127.0.0.1:${proxy.port}/ws`);
    const honoMsgs: string[] = [];
    await new Promise<void>((resolve, reject) => {
      honoWs.addEventListener("open", () => resolve());
      honoWs.addEventListener("error", () => reject(new Error("Hono /ws failed")));
    });
    honoWs.addEventListener("message", (evt) => honoMsgs.push(String(evt.data)));
    await waitFor(() => honoMsgs.some((m) => m.includes("hono-ws-ok")));
    honoWs.send("ping-hono");
    await waitFor(() => honoMsgs.includes("hono-echo:ping-hono"));
    honoWs.close();

    // 5. Linux native /proc/net/tcp port discovery finds the live mock HTTP server without spawning `ss`
    if (process.platform === "linux") {
      const discovered = await discoverLocalWebServers({ selfPort: proxy.port, timeoutMs: 1_000 });
      const hit = discovered.find((d) => d.port === viteMock.port);
      assert.ok(hit, `expected mock Vite port ${viteMock.port} in native discovery`);
      assert.equal(hit.title, "Mock Vite 6 App");
    }
  } finally {
    await viteMock.close();
    await nextMock.close();
    await proxy.close();
  }
});

test("APSIS_DISABLE_NATIVE=1 纯 Node TCP 降级通道同样完整支持 Vite 6 HMR WebSocket 穿透", async () => {
  const prevEnv = process.env.APSIS_DISABLE_NATIVE;
  process.env.APSIS_DISABLE_NATIVE = "1";
  resetNativeBridgeCacheForTests();
  assert.equal(getNativeRuntimeInfo(), null);

  const proxy = await startPreviewProxyHarness();
  const viteMock = await startMockViteHmrServer(proxy.wssCtor, {
    acceptProtocol: "vite-hmr",
    greetText: JSON.stringify({ type: "connected", server: "mock-vite-6" }),
  });

  try {
    const pvToken = proxy.previewTokens.mint().token;
    await runViteHmrBidirectionalCheck(proxy.port, viteMock.port, pvToken);
    assert.equal(viteMock.upgrades.length, 1);
    assert.equal(viteMock.upgrades[0]!.url, "/?token=vite_hmr_secret_42");
    assert.equal(viteMock.upgrades[0]!.host, `localhost:${viteMock.port}`);
    assert.equal(viteMock.upgrades[0]!.origin, `http://localhost:${viteMock.port}`);
    assert.equal(viteMock.upgrades[0]!.protocol, "vite-hmr");
  } finally {
    await viteMock.close();
    await proxy.close();
    if (prevEnv === undefined) delete process.env.APSIS_DISABLE_NATIVE;
    else process.env.APSIS_DISABLE_NATIVE = prevEnv;
    resetNativeBridgeCacheForTests();
  }
});
