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
  validateAntigravityLoginCodeResponse,
} from "./managedAuth.ts";
import { AntigravityManagedRuntimeService } from "./managedRuntime.ts";
import { removeTempDirAsync, writeFakeNodeWrapper } from "../testUtils.ts";

function makeTempDir(): { readonly dir: string; readonly cleanup: () => Promise<void> } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-managed-auth-"));
  return {
    dir,
    cleanup: () => removeTempDirAsync(dir),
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
    writeFakeNodeWrapper(fakeServer, fakeServerScript);
    if (process.platform === "win32") {
      // 确保 platform: "linux" 的托管安装探测能看到该占位文件，实际 spawn 由 prepareCommandForSpawn 优先命中同名 .cmd
      fs.writeFileSync(fakeServer, "", { mode: 0o755 });
    }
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
      discoverPathCli: () => null,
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
    await cleanup();
  }
});

test("parseAntigravityAuthorizationUrl 拒绝超范围端口，并发 startAuth 共享启动且 forceRelogin 取消可回滚 token", async () => {
  // 端口 > 65535 应被拒绝
  assert.throws(
    () =>
      parseAntigravityAuthorizationUrl(
        "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&state=s1&redirect_uri=http%3A%2F%2F127.0.0.1%3A99999%2F",
      ),
    /安全校验/,
  );

  const { dir, cleanup } = makeTempDir();
  try {
    const binDir = path.join(dir, "antigravity", "runtime", "1.4.5");
    fs.mkdirSync(binDir, { recursive: true });
    const fakeServer = path.join(binDir, "agy_acp_server.par");
    const fakeServerScript = path.join(binDir, "fake-server-relogin.mjs");
    const fakeHarness = path.join(binDir, "localharness_external");
    const spawnCountFile = path.join(dir, "spawn-count.txt");
    fs.writeFileSync(fakeHarness, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    writeFakeNodeWrapper(fakeServer, fakeServerScript);
    if (process.platform === "win32") {
      fs.writeFileSync(fakeServer, "", { mode: 0o755 });
    }
    fs.writeFileSync(
      fakeServerScript,
      `import fs from "node:fs";
import readline from "node:readline";
fs.appendFileSync(${JSON.stringify(spawnCountFile)}, "1\\n");
const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  const msg = JSON.parse(line);
  if (msg.method === "initialize") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { protocolVersion: 1 } }) + "\\n");
  } else if (msg.method === "authenticate") {
    const authUrl = "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&state=relogin1&redirect_uri=" + encodeURIComponent("http://127.0.0.1:45555/");
    process.stdout.write("Open the following link to authenticate the ACP server: " + authUrl + "\\n");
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
      discoverPathCli: () => null,
    });
    fs.mkdirSync(path.dirname(runtimeService.tokenPath), { recursive: true });
    fs.writeFileSync(runtimeService.tokenPath, JSON.stringify({ access_token: "old-token" }));

    const authService = new AntigravityManagedAuthService({
      runtimeService,
      cwd: dir,
      onBeforeAuthOrLogout: async () => {
        await new Promise((r) => setTimeout(r, 40));
      },
    });

    // 并发两次 startAuth(forceRelogin) 必须共享同一次启动，只拉起 1 个子进程
    const [a, b] = await Promise.all([
      authService.startAuth({ forceRelogin: true }),
      authService.startAuth({ forceRelogin: true }),
    ]);
    assert.equal(a.phase, "waiting");
    assert.equal(a.flowId, b.flowId);
    assert.equal(fs.readFileSync(spawnCountFile, "utf8").trim().split("\n").length, 1);
    // forceRelogin 进行中旧 token 已被临时移走
    assert.equal(fs.existsSync(runtimeService.tokenPath), false);

    // 取消重登后旧 token 必须自动恢复
    const cancelled = authService.cancelAuth();
    assert.equal(cancelled.signedIn, true);
    assert.equal(fs.existsSync(runtimeService.tokenPath), true);
    assert.match(fs.readFileSync(runtimeService.tokenPath, "utf8"), /old-token/);
  } finally {
    await cleanup();
  }
});

test("1.5.x 单二进制 --login 授权码流：解析 code OAuth URL、提交裸授权码并校验会话", async () => {
  const codeUrl =
    "https://accounts.google.com/o/oauth2/auth?response_type=code&state=code-st-1&redirect_uri=https%3A%2F%2Fantigravity.google%2Foauth-callback";
  const parsed = parseAntigravityAuthorizationUrl(codeUrl, "code");
  assert.equal(parsed.kind, "code");
  assert.equal(validateAntigravityLoginCodeResponse(parsed, "4/0AfCode123"), "4/0AfCode123");
  assert.equal(
    validateAntigravityLoginCodeResponse(
      parsed,
      "https://antigravity.google/oauth-callback?state=code-st-1&code=4/0AfCode123",
    ),
    "https://antigravity.google/oauth-callback?state=code-st-1&code=4/0AfCode123",
  );
  assert.throws(
    () =>
      validateAntigravityLoginCodeResponse(
        parsed,
        "https://antigravity.google/oauth-callback?state=wrong&code=4/0AfCode123",
      ),
    /不属于当前/,
  );

  const { dir, cleanup } = makeTempDir();
  try {
    const binDir = path.join(dir, "antigravity", "runtime", "1.5.30");
    fs.mkdirSync(binDir, { recursive: true });
    const fakeCli = path.join(binDir, "antigravity");
    const fakeScript = path.join(binDir, "fake-cli.mjs");
    writeFakeNodeWrapper(fakeCli, fakeScript);
    if (process.platform === "win32") {
      fs.writeFileSync(fakeCli, "", { mode: 0o755 });
    }
    fs.writeFileSync(
      fakeScript,
      `import fs from "node:fs";
import path from "node:path";
import readline from "node:readline";

const args = process.argv.slice(2);
const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
if (args.includes("--login")) {
  process.stdout.write("Open this link in a browser to log in with Google:\\n\\n  ${codeUrl}\\n\\nThen paste the authorization code:\\n");
  rl.once("line", (line) => {
    const tokenDir = path.join(process.env.GEMINI_HOME, "antigravity-acp");
    fs.mkdirSync(tokenDir, { recursive: true });
    fs.writeFileSync(path.join(tokenDir, "antigravity-oauth-token"), JSON.stringify({ code: line.trim() }));
    process.exit(0);
  });
} else {
  rl.on("line", (line) => {
    if (!line.trim()) return;
    const msg = JSON.parse(line);
    if (msg.method === "initialize") {
      process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { protocolVersion: 1, agentInfo: { name: "Antigravity ACP Server", version: "1.5.30" } } }) + "\\n");
    } else if (msg.method === "session/new") {
      process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { sessionId: "s-cli-1530" } }) + "\\n");
    } else if (msg.method === "session/close") {
      process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }) + "\\n");
    }
  });
}
`,
      { mode: 0o755 },
    );

    const runtimeService = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      userHome: dir,
      discoverPathCli: () => null,
    });
    const authService = new AntigravityManagedAuthService({
      runtimeService,
      cwd: dir,
    });

    const waiting = await authService.startAuth();
    assert.equal(waiting.phase, "waiting");
    assert.equal(waiting.authMode, "code");
    assert.equal(waiting.authorizationUrl, codeUrl);

    await authService.submitCallback(waiting.flowId ?? undefined, "4/0AfCliCodeOk");
    const deadline = Date.now() + 5_000;
    while (authService.getStatus().phase !== "authenticated" && Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 25));
    }
    assert.equal(authService.getStatus().phase, "authenticated");
    assert.equal(authService.getStatus().signedIn, true);
    assert.equal(fs.existsSync(runtimeService.cliTokenPath), true);

    // markAuthRequired 即使磁盘仍有旧 token 文件，getStatus() 也必须返回 signedIn=false 与 phase=error
    authService.markAuthRequired("token expired");
    assert.equal(authService.getStatus().phase, "error");
    assert.equal(authService.getStatus().signedIn, false);
  } finally {
    await cleanup();
  }
});

test("managedAuth: --login 跨 chunk 拆分 URL 不误判，且 forceRelogin 校验失败时完整恢复旧 token 备份", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const binDir = path.join(dir, "antigravity", "runtime", "1.5.30");
    fs.mkdirSync(binDir, { recursive: true });
    const fakeCli = path.join(binDir, "antigravity");
    const fakeCliScript = path.join(binDir, "fake-cli-chunked.cjs");
    const codeUrl =
      "https://accounts.google.com/o/oauth2/auth?client_id=test-cli&redirect_uri=https%3A%2F%2Fantigravity.google%2Foauth-callback&response_type=code&state=st-chunked";
    const half = Math.floor(codeUrl.length / 2);

    fs.writeFileSync(
      fakeCliScript,
      `const fs = require("node:fs");
const path = require("node:path");
const readline = require("node:readline");
const args = process.argv.slice(2);
const geminiDirIdx = args.indexOf("--gemini-dir");
const geminiDir = geminiDirIdx >= 0 ? args[geminiDirIdx + 1] : process.cwd();
const rl = readline.createInterface({ input: process.stdin });
if (args.includes("--login")) {
  // 故意将长 OAuth URL 拆成两个 stdout chunk，中间隔 30ms
  process.stdout.write(${JSON.stringify(codeUrl.slice(0, half))});
  setTimeout(() => {
    process.stdout.write(${JSON.stringify(codeUrl.slice(half) + "\n")});
  }, 30);
  rl.once("line", () => {
    const tokenDir = path.join(geminiDir, "antigravity-acp");
    fs.mkdirSync(tokenDir, { recursive: true });
    fs.writeFileSync(path.join(tokenDir, "antigravity-oauth-token"), JSON.stringify({ account: "broken-new" }));
    process.exit(0);
  });
} else {
  rl.on("line", (line) => {
    if (!line.trim()) return;
    const msg = JSON.parse(line);
    if (msg.method === "initialize") {
      process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { protocolVersion: 1 } }) + "\\n");
    } else if (msg.method === "session/new") {
      process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, error: { code: -32000, message: "SUBSCRIPTION_REQUIRED" } }) + "\\n");
    }
  });
}
`,
      { mode: 0o755 },
    );
    writeFakeNodeWrapper(fakeCli, fakeCliScript);
    if (process.platform === "win32") {
      fs.writeFileSync(fakeCli, "", { mode: 0o755 });
    }

    const runtimeService = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      userHome: dir,
      discoverPathCli: () => null,
    });
    fs.mkdirSync(runtimeService.acpDir, { recursive: true });
    fs.writeFileSync(runtimeService.cliTokenPath, JSON.stringify({ account: "good-old" }));

    const authService = new AntigravityManagedAuthService({
      runtimeService,
      cwd: dir,
    });

    const waiting = await authService.startAuth({ forceRelogin: true });
    assert.equal(waiting.phase, "waiting");
    assert.equal(waiting.authorizationUrl, codeUrl);

    await authService.submitCallback(waiting.flowId ?? undefined, "4/0AfBrokenNew");
    const deadline = Date.now() + 5_000;
    while (authService.getStatus().phase !== "error" && Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 25));
    }
    assert.equal(authService.getStatus().phase, "error");
    assert.match(authService.getStatus().message ?? "", /SUBSCRIPTION_REQUIRED/);
    // 旧账号 token 备份必须无条件覆盖还原，不能留下 broken-new
    assert.equal(
      JSON.parse(fs.readFileSync(runtimeService.cliTokenPath, "utf8")).account,
      "good-old",
    );
  } finally {
    await cleanup();
  }
});
