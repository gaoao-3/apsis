import assert from "node:assert/strict";
import http from "node:http";
import test from "node:test";

import {
  discoverLocalWebServers,
  extractPreviewCookieToken,
  extractPreviewRefererPort,
  parseSsListeners,
  parseWindowsNetstatListeners,
  parseWindowsTasklistCsv,
  proxyLoopbackRequest,
  rewriteHtmlForProxy,
} from "./previewService.ts";

test("parseSsListeners 解析 IPv4/IPv6 本地监听端口并跳过系统端口与重复端口", () => {
  const sample = [
    'LISTEN 0 511 127.0.0.1:5173 0.0.0.0:* users:(("node",pid=12345,fd=23))',
    'LISTEN 0 511 [::1]:5173 [::]:* users:(("node",pid=12345,fd=24))',
    'LISTEN 0 128 0.0.0.0:3000 0.0.0.0:* users:(("vite",pid=22222,fd=18))',
    'LISTEN 0 128 0.0.0.0:22 0.0.0.0:* users:(("sshd",pid=999,fd=3))',
    'LISTEN 0 128 192.168.1.50:8080 0.0.0.0:* users:(("python3",pid=33333,fd=5))',
  ].join("\n");

  const parsed = parseSsListeners(sample);
  assert.equal(parsed.length, 2);
  assert.deepEqual(
    parsed.map((s) => ({ port: s.port, pid: s.pid, processName: s.processName })),
    [
      { port: 3000, pid: 22222, processName: "vite" },
      { port: 5173, pid: 12345, processName: "node" },
    ],
  );
});

test("rewriteHtmlForProxy 重写根相对路径并保留外链与协议相对路径", () => {
  const input = `<!doctype html><html><head><link rel="stylesheet" href="/assets/app.css"><script src="//cdn.example.com/lib.js"></script></head><body><img src="/logo.png"><a href="https://example.com/docs">docs</a><form action="/api/submit"></form></body></html>`;
  const out = rewriteHtmlForProxy(input, "/api/preview/proxy/5173");

  assert.ok(out.includes('href="/api/preview/proxy/5173/assets/app.css"'));
  assert.ok(out.includes('src="//cdn.example.com/lib.js"'));
  assert.ok(out.includes('src="/api/preview/proxy/5173/logo.png"'));
  assert.ok(out.includes('href="https://example.com/docs"'));
  assert.ok(out.includes('action="/api/preview/proxy/5173/api/submit"'));
  assert.ok(out.includes("data-apsis-proxy"));
});

test("extractPreviewCookieToken 与 extractPreviewRefererPort 精确提取代理令牌与来源端口", () => {
  assert.equal(extractPreviewCookieToken("foo=1; apsis_preview_token=abc%20123; bar=2"), "abc 123");
  assert.equal(extractPreviewCookieToken("foo=1"), null);
  assert.equal(extractPreviewCookieToken(undefined), null);
  assert.equal(extractPreviewRefererPort("https://dev.ts.net:8443/api/preview/proxy/3100/dashboard"), 3100);
  assert.equal(extractPreviewRefererPort("https://dev.ts.net:8443/api/threads/123"), null);
  assert.equal(extractPreviewRefererPort("https://dev.ts.net:8443/api/preview/proxy/80/"), null);
});

test("proxyLoopbackRequest 端到端反代本机 HTTP 服务、重写 HTML/重定向并拒绝自代理", async () => {
  const server = http.createServer((req, res) => {
    if (req.url === "/redirect") {
      res.writeHead(302, { Location: "/dashboard?tab=1" });
      res.end();
      return;
    }
    if (req.url === "/echo" && req.method === "POST") {
      const chunks: Buffer[] = [];
      req.on("data", (c: Buffer) => chunks.push(c));
      req.on("end", () => {
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify({ echoed: Buffer.concat(chunks).toString("utf8") }));
      });
      return;
    }
    res.writeHead(200, {
      "content-type": "text/html; charset=utf-8",
      "x-frame-options": "DENY",
    });
    res.end('<html><head><title>Demo</title></head><body><script src="/main.js"></script></body></html>');
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const addr = server.address();
  const port = typeof addr === "object" && addr ? addr.port : 0;

  try {
    // 1. 拒绝递归代理 daemon 自身端口
    const forbidden = await proxyLoopbackRequest(new Request("http://test/"), port, "/", {
      selfPort: port,
    });
    assert.equal(forbidden.status, 403);

    // 2. HTML 反代 + 重写 + 剥离 X-Frame-Options + 种植 Cookie
    const htmlRes = await proxyLoopbackRequest(new Request("http://test/"), port, "/", {
      selfPort: 19999,
      authToken: "tok-xyz",
    });
    assert.equal(htmlRes.status, 200);
    assert.equal(htmlRes.headers.get("x-frame-options"), null);
    assert.ok(htmlRes.headers.get("set-cookie")?.includes("apsis_preview_token=tok-xyz"));
    const body = await htmlRes.text();
    assert.ok(body.includes(`src="/api/preview/proxy/${port}/main.js"`));

    // 3. 302 重定向 Location 重写
    const redirRes = await proxyLoopbackRequest(new Request("http://test/redirect"), port, "/redirect", {
      selfPort: 19999,
    });
    assert.equal(redirRes.status, 302);
    assert.equal(redirRes.headers.get("location"), `/api/preview/proxy/${port}/dashboard?tab=1`);

    // 4. POST JSON 透传
    const postRes = await proxyLoopbackRequest(
      new Request("http://test/echo", { method: "POST", body: "hello-apsis" }),
      port,
      "/echo",
      { selfPort: 19999 },
    );
    assert.equal(postRes.status, 200);
    const json = (await postRes.json()) as { echoed: string };
    assert.equal(json.echoed, "hello-apsis");
  } finally {
    server.close();
  }
});

test("parseWindowsTasklistCsv 与 parseWindowsNetstatListeners 解析 IPv4/IPv6 监听端口并兼容中文状态", () => {
  const tasklistCsv = [
    '"System","4","Services","0","8,896 K"',
    '"node.exe","12345","Console","1","45,120 K"',
    '"python.exe","22222","Console","1","20,000 K"',
    '"svchost.exe","1672","Services","0","12,000 K"',
  ].join("\r\n");
  const pidNames = parseWindowsTasklistCsv(tasklistCsv);
  assert.equal(pidNames.get(12345), "node");
  assert.equal(pidNames.get(22222), "python");

  const netstatOut = [
    "Active Connections",
    "  Proto  Local Address          Foreign Address        State           PID",
    "  TCP    127.0.0.1:5173         0.0.0.0:0              LISTENING       12345",
    "  TCP    [::1]:5173             [::]:0                 LISTENING       12345",
    "  TCP    0.0.0.0:3000           0.0.0.0:0              侦听            22222",
    "  TCP    192.168.1.10:8080      0.0.0.0:0              LISTENING       12345",
    "  TCP    127.0.0.1:5174         127.0.0.1:50000        ESTABLISHED     12345",
    "  TCP    127.0.0.1:445          0.0.0.0:0              LISTENING       4",
  ].join("\r\n");

  const parsed = parseWindowsNetstatListeners(netstatOut, pidNames);
  assert.deepEqual(
    parsed.map((s) => ({ port: s.port, pid: s.pid, processName: s.processName })),
    [
      { port: 3000, pid: 22222, processName: "python" },
      { port: 5173, pid: 12345, processName: "node" },
    ],
  );
});

test("discoverLocalWebServers 在 Windows 上通过 netstat 自动发现本地回环 HTTP 服务", async () => {
  if (process.platform !== "win32") return;
  const server = http.createServer((_req, res) => {
    res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
    res.end("<html><head><title>Apsis Win Probe</title></head><body>ok</body></html>");
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const addr = server.address();
  const port = typeof addr === "object" && addr ? addr.port : 0;
  try {
    const discovered = await discoverLocalWebServers({ selfPort: 0, timeoutMs: 1_000 });
    const hit = discovered.find((item) => item.port === port);
    assert.ok(hit, `expected port ${port} in discovered servers: ${JSON.stringify(discovered.map((d) => d.port))}`);
    assert.equal(hit.title, "Apsis Win Probe");
    assert.equal(hit.processName.toLowerCase(), "node");
  } finally {
    server.close();
  }
});
