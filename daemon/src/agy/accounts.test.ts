import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { AgySessionManager } from "./AgySessionManager.ts";
import {
  AgyAccountError,
  AgyAccountMetaStore,
  deleteAgyAccount,
  isValidAgyAccountId,
  listAgyAccountStates,
  setAgyAccountEnabled,
  updateAgyAccountLabel,
} from "./accounts.ts";

function makeTempDir(prefix: string): { dir: string; cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), prefix));
  return { dir, cleanup: () => fs.rmSync(dir, { recursive: true, force: true }) };
}

function seedShadowAccount(rootDir: string, id: string, email: string): string {
  const homePath = path.join(rootDir, id);
  const tokenDir = path.join(homePath, ".gemini", "antigravity-cli");
  fs.mkdirSync(tokenDir, { recursive: true });
  fs.writeFileSync(
    path.join(tokenDir, "antigravity-oauth-token"),
    JSON.stringify({
      auth_method: "consumer",
      id_token_email: email,
      token: {
        access_token: "test-token",
        expiry: new Date(Date.now() + 3600_000).toISOString(),
      },
    }),
  );
  return homePath;
}

function makeConfig(tmpDir: string): DaemonConfig {
  return {
    dataDir: tmpDir,
    dbPath: ":memory:",
    sessionsDir: path.join(tmpDir, "sessions"),
    worktreesDir: path.join(tmpDir, "worktrees"),
    uploadsDir: path.join(tmpDir, "uploads"),
    host: "127.0.0.1",
    port: 3888,
    piBin: process.execPath,
    agyBin: "/nonexistent/agy-bin-for-test",
    agyAccountsDir: path.join(tmpDir, "accounts"),
    agyDisabledAccountsDir: path.join(tmpDir, "accounts-disabled"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 120_000,
  };
}

const noopBus: DaemonEventBus = {
  broadcastAll() {},
  broadcastThread() {},
};

test("isValidAgyAccountId 拒绝路径穿越与非法字符", () => {
  assert.equal(isValidAgyAccountId("acc_01-foo.bar"), true);
  assert.equal(isValidAgyAccountId(""), false);
  assert.equal(isValidAgyAccountId("."), false);
  assert.equal(isValidAgyAccountId(".."), false);
  assert.equal(isValidAgyAccountId("../escape"), false);
  assert.equal(isValidAgyAccountId("a/b"), false);
  assert.equal(isValidAgyAccountId("has space"), false);
});

test("accounts 停用/恢复/改备注/删除会正确移动目录并维护元数据", () => {
  const { dir, cleanup } = makeTempDir("kc-agy-acc-");
  try {
    const accountsDir = path.join(dir, "accounts");
    const disabledDir = path.join(dir, "accounts-disabled");
    const metaStore = new AgyAccountMetaStore(dir);

    seedShadowAccount(accountsDir, "acc-a", "alpha@example.com");
    seedShadowAccount(accountsDir, "acc-b", "beta@example.com");
    // 半成品目录（无 oauth token）应被忽略
    fs.mkdirSync(path.join(accountsDir, "incomplete"), { recursive: true });

    const initial = listAgyAccountStates({
      accountsDir,
      disabledAccountsDir: disabledDir,
      metaStore,
    });
    assert.deepEqual(
      initial.enabled.map((a) => a.id),
      ["acc-a", "acc-b"],
    );
    assert.equal(initial.disabled.length, 0);

    // 修改备注（含首尾空白与超长截断）
    const labeled = updateAgyAccountLabel({
      accountsDir,
      disabledAccountsDir: disabledDir,
      metaStore,
      id: "acc-a",
      label: "  Gemini 4 主力号  ",
    });
    assert.equal(labeled.label, "Gemini 4 主力号");
    assert.equal(labeled.enabled, true);

    // 停用 acc-a -> 移入 disabledDir 并记录 disabledAt
    const disabled = setAgyAccountEnabled({
      accountsDir,
      disabledAccountsDir: disabledDir,
      metaStore,
      id: "acc-a",
      enabled: false,
    });
    assert.equal(disabled.enabled, false);
    assert.equal(disabled.label, "Gemini 4 主力号");
    assert.ok(disabled.disabledAt);
    assert.equal(fs.existsSync(path.join(accountsDir, "acc-a")), false);
    assert.equal(fs.existsSync(path.join(disabledDir, "acc-a")), true);

    // 已停用账号同样可以修改备注
    const relabeled = updateAgyAccountLabel({
      accountsDir,
      disabledAccountsDir: disabledDir,
      metaStore,
      id: "acc-a",
      label: "备用停用号",
    });
    assert.equal(relabeled.enabled, false);
    assert.equal(relabeled.label, "备用停用号");

    // 恢复 acc-a -> 移回 accountsDir 并清空 disabledAt
    const reenabled = setAgyAccountEnabled({
      accountsDir,
      disabledAccountsDir: disabledDir,
      metaStore,
      id: "acc-a",
      enabled: true,
    });
    assert.equal(reenabled.enabled, true);
    assert.equal(reenabled.disabledAt, null);
    assert.equal(reenabled.label, "备用停用号");
    assert.equal(fs.existsSync(path.join(accountsDir, "acc-a")), true);
    assert.equal(fs.existsSync(path.join(disabledDir, "acc-a")), false);

    // 删除账号 -> 移除目录与元数据
    const removed = deleteAgyAccount({
      accountsDir,
      disabledAccountsDir: disabledDir,
      metaStore,
      id: "acc-a",
    });
    assert.equal(removed.id, "acc-a");
    assert.equal(fs.existsSync(path.join(accountsDir, "acc-a")), false);
    assert.equal(metaStore.get("acc-a"), null);

    // 不存在的账号抛 NOT_FOUND，非法 ID 抛 INVALID_ID
    assert.throws(
      () =>
        setAgyAccountEnabled({
          accountsDir,
          disabledAccountsDir: disabledDir,
          metaStore,
          id: "acc-missing",
          enabled: false,
        }),
      (err: unknown) => err instanceof AgyAccountError && err.code === "NOT_FOUND",
    );
    assert.throws(
      () =>
        deleteAgyAccount({
          accountsDir,
          disabledAccountsDir: disabledDir,
          metaStore,
          id: "../bad",
        }),
      (err: unknown) => err instanceof AgyAccountError && err.code === "INVALID_ID",
    );
  } finally {
    cleanup();
  }
});

test("AgySessionManager 账号管理与渠道默认账号自动联动", () => {
  const { dir, cleanup } = makeTempDir("kc-agy-mgr-");
  const config = makeConfig(dir);
  const db = new KeyCodeDatabase(":memory:");
  const channels = new ChannelRegistry(config, db);
  const manager = new AgySessionManager(config, db, noopBus, channels);

  try {
    seedShadowAccount(config.agyAccountsDir, "acc-1", "a1@example.com");
    seedShadowAccount(config.agyAccountsDir, "acc-2", "a2@example.com");

    // 初始未显式配置 defaultAccountId 时，回退首个启用账号
    const inv0 = manager.listAccountInventory();
    assert.equal(inv0.defaultAccountId, "acc-1");
    assert.equal(inv0.enabled.find((a) => a.id === "acc-1")?.isDefault, true);
    assert.equal(inv0.enabled.find((a) => a.id === "acc-2")?.isDefault, false);

    // 设 acc-2 为默认，渠道配置同步更新
    const setDef = manager.setDefaultAccount("acc-2");
    assert.equal(setDef.isDefault, true);
    assert.equal(manager.getDefaultAccountId(), "acc-2");
    assert.equal(channels.resolveChannel(null, "agy").config.defaultAccountId, "acc-2");

    // 停用当前默认账号 acc-2 -> 自动回退到 acc-1
    const disabled = manager.setAccountEnabled("acc-2", false);
    assert.equal(disabled.enabled, false);
    assert.equal(disabled.isDefault, false);
    assert.equal(manager.getDefaultAccountId(), "acc-1");
    assert.equal(channels.resolveChannel(null, "agy").config.defaultAccountId, "acc-1");

    // 停用账号不能直接设为默认
    assert.throws(
      () => manager.setDefaultAccount("acc-2"),
      (err: unknown) => err instanceof AgyAccountError && err.code === "CONFLICT",
    );

    // 修改备注后 inventory 可读到
    const labeled = manager.updateAccountLabel("acc-1", "G4 账号");
    assert.equal(labeled.label, "G4 账号");
    assert.equal(manager.listAccounts().find((a) => a.id === "acc-1")?.label, "G4 账号");

    // 删除已停用账号
    const removed = manager.deleteAccount("acc-2");
    assert.equal(removed.id, "acc-2");
    assert.equal(manager.listDisabledAccounts().length, 0);
  } finally {
    manager.shutdown();
    cleanup();
  }
});
