import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import {
  AgyAccountLoginService,
  findSignedInAccount,
  normalizeSubmittedCredential,
} from "./accountLogin.ts";
import { createAgyAccountHome, listAgyAccounts } from "./accounts.ts";
import { writeFakeNodeBin } from "../testUtils.ts";

const GOOD_CODE = "4/GOODCODE";
const GOOD_CALLBACK = "https://antigravity.google/oauth-callback?code=4%2FGOOD&state=abc";

/** 用一个跨平台 Node 脚本模拟 `agy login --no-browser` / `--status` / `logout` 的真实行为。 */
function makeFakeAgy(dir: string): string {
  return writeFakeNodeBin(
    dir,
    "fake-agy",
    `import fs from "node:fs";
import path from "node:path";
import readline from "node:readline";

const args = process.argv.slice(2);
const home = process.env.HOME || process.env.USERPROFILE || "";
const tokenPath = path.join(home, ".gemini", "antigravity-cli", "antigravity-oauth-token");
if (args[0] === "login") {
  if (args[1] === "--status") {
    process.exit(fs.existsSync(tokenPath) ? 0 : 1);
  }
  console.log("Open this URL in a browser to sign in with Google:");
  console.log("");
  console.log("  https://accounts.google.com/o/oauth2/auth?state=abc&client_id=fake");
  console.log("");
  console.log("Paste the authorization code (or full callback URL) and press Enter:");
  const rl = readline.createInterface({ input: process.stdin });
  rl.once("line", (line) => {
    const code = line.trim();
    if (code === ${JSON.stringify(GOOD_CODE)} || code === ${JSON.stringify(GOOD_CALLBACK)}) {
      fs.mkdirSync(path.dirname(tokenPath), { recursive: true });
      fs.writeFileSync(tokenPath, JSON.stringify({ id_token_email: "new@example.com" }));
      process.exit(0);
    }
    process.stderr.write("Error: login cancelled: unexpected code\\n");
    process.exit(1);
  });
} else if (args[0] === "logout") {
  fs.rmSync(tokenPath, { force: true });
  process.exit(0);
} else {
  process.exit(1);
}
`,
  );
}

function makeService(): {
  readonly service: AgyAccountLoginService;
  readonly accountsDir: string;
  readonly cleanup: () => void;
} {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-agy-login-"));
  const accountsDir = path.join(dir, "accounts");
  const binPath = makeFakeAgy(dir);
  const service = new AgyAccountLoginService({
    resolveRuntime: () => ({ binPath, env: { HOME: path.join(dir, "fake-host-home") } }),
    accountsDir,
  });
  return {
    service,
    accountsDir,
    cleanup: () => {
      service.dispose();
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

test("normalizeSubmittedCredential 接受授权码与回调 URL，拒绝空白与多行垃圾", () => {
  assert.equal(normalizeSubmittedCredential(`  ${GOOD_CODE}\n`), GOOD_CODE);
  assert.equal(normalizeSubmittedCredential(GOOD_CALLBACK), GOOD_CALLBACK);
  assert.equal(normalizeSubmittedCredential("4/FOO BAR"), null);
  assert.equal(normalizeSubmittedCredential("   "), null);
  assert.equal(normalizeSubmittedCredential("a".repeat(9000)), null);
  assert.equal(normalizeSubmittedCredential("4/\u0007BAD"), null);
});

test("应用内登录：新建账号拿授权链接 → 贴回授权码 → 账号出现并可通过 status 校验", async () => {
  const { service, accountsDir, cleanup } = makeService();
  try {
    const home = createAgyAccountHome(accountsDir);
    const flow = await service.start(home.id, home.homePath);
    assert.match(flow.url, /^https:\/\/accounts\.google\.com\//);
    assert.equal(flow.accountId, home.id);
    // 进行中的流程可被手机端重新读取
    assert.equal(service.snapshot(home.id)?.url, flow.url);
    // 登录前目录里没有凭据，账号列表看不到它
    assert.deepEqual(listAgyAccounts(accountsDir), []);

    const done = await service.submit(home.id, GOOD_CODE);
    assert.equal(done.account.email, "new@example.com");
    assert.equal(listAgyAccounts(accountsDir).map((acc) => acc.id).includes(home.id), true);
    assert.equal(findSignedInAccount(accountsDir, home.id)?.email, "new@example.com");
    assert.equal(service.snapshot(home.id), null);
    assert.equal(await service.status(home.homePath), true);
  } finally {
    cleanup();
  }
});

test("应用内登录：贴回整段回调 URL 同样可用，错误授权码会失败并清掉流程", async () => {
  const { service, accountsDir, cleanup } = makeService();
  try {
    const first = createAgyAccountHome(accountsDir);
    await service.start(first.id, first.homePath);
    await assert.rejects(() => service.submit(first.id, "4/WRONG"), /unexpected code/);
    assert.equal(service.snapshot(first.id), null);
    assert.deepEqual(listAgyAccounts(accountsDir), []);

    const second = createAgyAccountHome(accountsDir);
    await service.start(second.id, second.homePath);
    const done = await service.submit(second.id, GOOD_CALLBACK);
    assert.equal(done.account.id, second.id);
    assert.equal(await service.status(second.homePath), true);

    // 登出后凭据被清除
    await service.logout(second.homePath);
    assert.equal(await service.status(second.homePath), false);
    assert.deepEqual(listAgyAccounts(accountsDir), []);
  } finally {
    cleanup();
  }
});

test("应用内登录：cancel 结束进行中的流程，重复 submit 报错", async () => {
  const { service, accountsDir, cleanup } = makeService();
  try {
    const home = createAgyAccountHome(accountsDir);
    await service.start(home.id, home.homePath);
    assert.equal(service.cancel(home.id), true);
    assert.equal(service.cancel(home.id), false);
    await assert.rejects(() => service.submit(home.id, GOOD_CODE), /没有进行中的登录流程/);
  } finally {
    cleanup();
  }
});
