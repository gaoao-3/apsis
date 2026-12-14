import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import {
  AntigravityManagedAuthService,
  forwardAntigravityCallback,
  parseAntigravityAuthorizationUrl,
  validateAntigravityCallbackUrl,
} from "./managedAuth.ts";
import { AntigravityManagedRuntimeService } from "./managedRuntime.ts";

function makeTempDir(): { readonly dir: string; readonly cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-managed-auth-"));
  return {
    dir,
    cleanup: () => fs.rmSync(dir, { recursive: true, force: true }),
  };
}

test("parseAntigravityAuthorizationUrl 与 validateAntigravityCallbackUrl 严格校验 OAuth URL 与回跳地址", () => {
  const validAuthUrl =
    "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&state=abc123&redirect_uri=http%3A%2F%2F127.0.0.1%3A43210%2F&client_id=test";
  const parsed = parseAntigravityAuthorizationUrl(validAuthUrl);
  assert.equal(parsed.state, "abc123");
  assert.equal(parsed.redirectUri, "http://127.0.0.1:43210/");

  // 非 Google 域名被拒绝
  assert.throws(
    () =>
      parseAntigravityAuthorizationUrl(
        "https://evil.example/o/oauth2/v2/auth?response_type=code&state=a&redirect_uri=http%3A%2F%2F127.0.0.1%3A43210%2F",
      ),
    /安全校验/,
  );

  // 合法回跳 URL 通过校验
  const callback = validateAntigravityCallbackUrl(
    parsed,
    "http://127.0.0.1:43210/?state=abc123&code=4%2F0AfJohX&iss=https%3A%2F%2Faccounts.google.com",
  );
  assert.equal(callback.searchParams.get("code"), "4/0AfJohX");

  // 错误 state / 错误端口 / 伪造 iss 被拒绝
  assert.throws(
    () => validateAntigravityCallbackUrl(parsed, "http://127.0.0.1:43210/?state=wrong&code=abc"),
    /state/,
  );
  assert.throws(
    () => validateAntigravityCallbackUrl(parsed, "http://127.0.0.1:9999/?state=abc123&code=abc"),
    /不属于当前/,
  );
  assert.throws(
    () =>
      validateAntigravityCallbackUrl(
        parsed,
        "http://127.0.0.1:43210/?state=abc123&code=abc&iss=https://evil.example",
      ),
    /accounts\.google\.com/,
  );
});

test("forwardAntigravityCallback 能向本机 127.0.0.1 监听器完整转发回跳请求", async () => {
  let receivedPath = "";
  const server = http.createServer((req, res) => {
    receivedPath = req.url ?? "";
    res.writeHead(200, { "content-type": "text/plain" });
    res.end("ok");
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");

  try {
    const url = new URL(`http://127.0.0.1:${addr.port}/?state=xyz&code=hello`);
    await forwardAntigravityCallback(url);
    assert.equal(receivedPath, "/?state=xyz&code=hello");
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

test("AntigravityManagedAuthService 端到端驱动托管 ACP 进程完成 OAuth 抓链、远程回跳与登出", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    // 构造一个假的托管版 agy_acp_server.par + localharness_external：
    // 收到 authenticate 后启本地 HTTP 监听并把 OAuth URL 写到 stdout，收到回跳后落盘 acp_token.json 并返回成功。
    const binDir = path.join(dir, "antigravity", "runtime", "1.4.5");
    fs.mkdirSync(binDir, { recursive: true });
    const fakeServer = path.join(binDir, "agy_acp_server.par");
    const fakeServerScript = path.join(binDir, "fake-server.mjs");
    const fakeHarness = path.join(binDir, "localharness_external");
    fs.writeFileSync(fakeHarness, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    fs.writeFileSync(
      fakeServer,
      `#!/bin/sh\nexec ${JSON.stringify(process.execPath)} ${JSON.stringify(fakeServerScript)} "$@"\n`,
      { mode: 0o755 },
    );
    fs.writeFileSync(
      fakeServerScript,
      `import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import readline from "node:readline";

const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  const msg = JSON.parse(line);
  if (msg.method === "initialize") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { protocolVersion: 1 } }) + "\\n");
    return;
  }
  if (msg.method === "authenticate") {
    const server = http.createServer((req, res) => {
      const tokenDir = path.join(process.env.GEMINI_HOME, "antigravity-acp");
      fs.mkdirSync(tokenDir, { recursive: true });
      fs.writeFileSync(path.join(tokenDir, "acp_token.json"), JSON.stringify({ access_token: "ok" }));
      res.writeHead(200);
      res.end("authenticated");
      server.close();
      process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }) + "\\n");
    });
    server.listen(0, "127.0.0.1", () => {
      const port = server.address().port;
      const authUrl = "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&state=st42&redirect_uri=" + encodeURIComponent("http://127.0.0.1:" + port + "/");
      process.stdout.write("Open the following link to authenticate the ACP server: " + authUrl + "\\n");
    });
    return;
  }
  if (msg.method === "session/new") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { sessionId: "s-auth-ok" } }) + "\\n");
    return;
  }
  if (msg.method === "session/close") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }) + "\\n");
  }
});
`,
      { mode: 0o755 },
    );

    const runtimeService = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      userHome: dir,
    });
    const authService = new AntigravityManagedAuthService({
      runtimeService,
      cwd: dir,
    });

    const waiting = await authService.startAuth();
    assert.equal(waiting.phase, "waiting");
    assert.ok(waiting.flowId);
    assert.ok(waiting.authorizationUrl);
    const parsed = parseAntigravityAuthorizationUrl(waiting.authorizationUrl);

    // 模拟手机端复制回跳 URL 提交给服务端
    await authService.submitCallback(waiting.flowId, `${parsed.redirectUri}?state=${parsed.state}&code=mock_code`);

    // 等待异步 authenticate + session/new 确认完成
    const deadline = Date.now() + 5_000;
    while (authService.getStatus().phase !== "authenticated" && Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 25));
    }
    assert.equal(authService.getStatus().phase, "authenticated");
    assert.equal(authService.getStatus().signedIn, true);
    assert.equal(fs.existsSync(runtimeService.tokenPath), true);

    // 登出后清理 token
    const signedOut = await authService.logout();
    assert.equal(signedOut.phase, "idle");
    assert.equal(signedOut.signedIn, false);
    assert.equal(fs.existsSync(runtimeService.tokenPath), false);
  } finally {
    cleanup();
  }
});
