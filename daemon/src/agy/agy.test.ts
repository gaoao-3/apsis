import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { AgyAccountHealthStore, isAccountDisabledError } from "./accountHealth.ts";
import { findAgyAccount, listAgyAccounts } from "./accounts.ts";
import { describeToolContent } from "./AgySessionManager.ts";
import { buildContextSeed } from "../engines.ts";

function makeAccountsDir(): { dir: string; cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-agy-"));
  return { dir, cleanup: () => fs.rmSync(dir, { recursive: true, force: true }) };
}

function writeToken(home: string, email: string): void {
  const tokenDir = path.join(home, ".gemini", "antigravity-cli");
  fs.mkdirSync(tokenDir, { recursive: true });
  fs.writeFileSync(
    path.join(tokenDir, "antigravity-oauth-token"),
    JSON.stringify({ token: "t", auth_method: "consumer", id_token_email: email }),
  );
}

test("listAgyAccounts 只认带 oauth token 的影子 HOME", () => {
  const { dir, cleanup } = makeAccountsDir();
  try {
    writeToken(path.join(dir, "acct-b"), "b@example.com");
    writeToken(path.join(dir, "acct-a"), "a@example.com");
    fs.mkdirSync(path.join(dir, "half-baked"), { recursive: true });

    const accounts = listAgyAccounts(dir);
    assert.deepEqual(
      accounts.map((account) => account.email),
      ["a@example.com", "b@example.com"],
    );
    assert.equal(accounts[0]?.id, "acct-a");
    assert.ok(accounts[0]?.tokenUpdatedAt);
  } finally {
    cleanup();
  }
});

test("listAgyAccounts 对不存在的目录返回空数组而不是抛错", () => {
  assert.deepEqual(listAgyAccounts(path.join(os.tmpdir(), "keycode-missing-agy-dir")), []);
});

test("findAgyAccount 按目录名查账号，找不到返回 null", () => {
  const { dir, cleanup } = makeAccountsDir();
  try {
    writeToken(path.join(dir, "acct-a"), "a@example.com");
    assert.equal(findAgyAccount(dir, "acct-a")?.email, "a@example.com");
    assert.equal(findAgyAccount(dir, "nope"), null);
    assert.equal(findAgyAccount(dir, null), null);
  } finally {
    cleanup();
  }
});

test("健康状态落盘后能读回，坏文件退化为空表", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-health-"));
  try {
    const store = new AgyAccountHealthStore(dir);
    assert.equal(store.get("acct").status, "unknown");

    store.mark("acct", "disabled", "disabled in this account");
    assert.equal(store.get("acct").status, "disabled");
    assert.match(store.get("acct").error ?? "", /disabled/);

    // 重新加载（模拟进程重启）
    const reloaded = new AgyAccountHealthStore(dir);
    assert.equal(reloaded.get("acct").status, "disabled");

    // 非法内容要被丢弃，而不是把脏数据当状态用
    fs.writeFileSync(path.join(dir, "agy-account-health.json"), JSON.stringify({ acct: { status: "wat" } }));
    const dirty = new AgyAccountHealthStore(dir);
    assert.equal(dirty.get("acct").status, "unknown");
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("只有 Google 的封号文案才算账号被停用", () => {
  assert.equal(
    isAccountDisabledError(
      "PERMISSION_DENIED (code 403): This service has been disabled in this account for violation of Terms of Service.",
    ),
    true,
  );
  assert.equal(isAccountDisabledError("agy acp 请求超时: session/prompt"), false);
  assert.equal(isAccountDisabledError("connect ECONNREFUSED 127.0.0.1:443"), false);
});

test("describeToolContent 处理文本与 diff 两种形状", () => {
  const text = describeToolContent([{ type: "text", text: "hello" }]);
  assert.equal(text, "hello");

  const diff = describeToolContent([
    {
      type: "diff",
      path: "/tmp/a.txt",
      oldText: "old",
      newText: "new",
    },
  ]);
  assert.match(diff, /编辑文件: \/tmp\/a\.txt/);
  assert.match(diff, /- old/);
  assert.match(diff, /\+ new/);

  // 空内容 / omitted patch 不应炸
  assert.equal(describeToolContent([]), "");
  assert.equal(describeToolContent(undefined), "");
  assert.match(describeToolContent([{ type: "diff", path: "/tmp/a.txt", patch: { format: "omitted" } }]), /编辑文件/);
});

test("buildContextSeed 压缩历史并保留尾部", () => {
  const messages = [
    { role: "user", text: "第一条" },
    { role: "assistant", text: "" },
    { role: "assistant", text: "第二条" },
  ] as never[];
  const seed = buildContextSeed(messages);
  assert.ok(seed);
  assert.match(seed ?? "", /用户：第一条/);
  assert.match(seed ?? "", /助手：第二条/);
  // 空消息不参与
  assert.equal((seed ?? "").match(/助手：/g)?.length, 1);

  assert.equal(buildContextSeed([]), null);
  assert.equal(buildContextSeed([{ role: "user", text: "   " }] as never[]), null);
});
