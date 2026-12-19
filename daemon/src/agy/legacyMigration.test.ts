import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";

import { runLegacyAgyMigration, type LegacyAgyMigrationOptions } from "./legacyMigration.ts";

const SUMMARY_DDL =
  "CREATE TABLE conversation_summaries (conversation_id TEXT PRIMARY KEY, title TEXT NOT NULL DEFAULT '', preview TEXT NOT NULL DEFAULT '', last_modified_time DATETIME NOT NULL, workspace_uris TEXT NOT NULL DEFAULT '[]')";

function makeTmpDir(prefix: string): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), `${prefix}-`));
}

function writeToken(homePath: string, email: string, token = "token-value"): void {
  const dir = path.join(homePath, ".gemini", "antigravity-cli");
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(
    path.join(dir, "antigravity-oauth-token"),
    JSON.stringify({ id_token_email: email, token: { access_token: token, expiry: "2099-01-01T00:00:00Z" } }),
    { mode: 0o600 },
  );
}

function seedSummaries(dbPath: string, ids: readonly string[]): void {
  const db = new DatabaseSync(dbPath);
  try {
    db.exec(SUMMARY_DDL);
    for (const id of ids) {
      db.prepare(
        "INSERT INTO conversation_summaries (conversation_id, title, preview, last_modified_time, workspace_uris) VALUES (?, ?, ?, ?, ?)",
      ).run(id, `会话 ${id}`, "", "2026-12-01T00:00:00Z", "[]");
    }
  } finally {
    db.close();
  }
}

function countSummaries(dbPath: string): number {
  const db = new DatabaseSync(dbPath, { readOnly: true });
  try {
    return Number((db.prepare("SELECT count(*) AS total FROM conversation_summaries").get() as { total?: number }).total ?? 0);
  } finally {
    db.close();
  }
}

interface Fixture {
  readonly root: string;
  readonly accountsDir: string;
  readonly disabledAccountsDir: string;
  readonly profileDir: string;
  readonly acpDir: string;
  readonly options: LegacyAgyMigrationOptions;
}

function makeFixture(overrides?: Partial<LegacyAgyMigrationOptions>): Fixture {
  const root = makeTmpDir("keycode-legacy-migration");
  const accountsDir = path.join(root, "accounts");
  const disabledAccountsDir = path.join(root, "accounts-disabled");
  const profileDir = path.join(root, "antigravity", "profile");
  const acpDir = path.join(profileDir, "antigravity-acp");
  fs.mkdirSync(accountsDir, { recursive: true });
  fs.mkdirSync(disabledAccountsDir, { recursive: true });
  fs.mkdirSync(acpDir, { recursive: true });
  return {
    root,
    accountsDir,
    disabledAccountsDir,
    profileDir,
    acpDir,
    options: {
      profileDir,
      acpDir,
      tokenPaths: [path.join(acpDir, "antigravity-oauth-token")],
      authMethod: "oauth-personal",
      accountsDir,
      disabledAccountsDir,
      preferredAccountId: null,
      ...overrides,
    },
  };
}

test("把默认旧账号的 OAuth token 采纳到单实例 profile", () => {
  const fixture = makeFixture();
  const legacyHome = path.join(fixture.accountsDir, "acc-default");
  writeToken(legacyHome, "user@example.com", "legacy-token");
  fs.mkdirSync(path.join(fixture.accountsDir, "acc-other"), { recursive: true });
  writeToken(path.join(fixture.accountsDir, "acc-other"), "other@example.com", "other-token");

  const result = runLegacyAgyMigration({ ...fixture.options, preferredAccountId: "acc-default" });

  assert.equal(result.tokenAdopted, true);
  assert.equal(result.sourceAccountId, "acc-default");
  const target = path.join(fixture.acpDir, "antigravity-oauth-token");
  assert.match(fs.readFileSync(target, "utf8"), /legacy-token/);
  if (process.platform !== "win32") {
    assert.equal(fs.statSync(target).mode & 0o777, 0o600);
  }
});

test("profile 已有凭据时不覆盖，只做会话归属判定", () => {
  const fixture = makeFixture();
  writeToken(path.join(fixture.accountsDir, "acc-default"), "user@example.com", "legacy-token");
  const target = path.join(fixture.acpDir, "antigravity-oauth-token");
  fs.writeFileSync(target, "profile-token", { mode: 0o600 });

  const result = runLegacyAgyMigration(fixture.options);

  assert.equal(result.tokenAdopted, false);
  assert.equal(fs.readFileSync(target, "utf8"), "profile-token");
});

test("合并摘要、搬移 conversations 与 brain，且 marker 保证只跑一次", () => {
  const fixture = makeFixture();
  const legacyHome = path.join(fixture.accountsDir, "acc-default");
  const cliDir = path.join(legacyHome, ".gemini", "antigravity-cli");
  writeToken(legacyHome, "user@example.com");
  fs.mkdirSync(path.join(cliDir, "conversations"), { recursive: true });
  fs.mkdirSync(path.join(cliDir, "brain", "conv-1"), { recursive: true });
  fs.writeFileSync(path.join(cliDir, "brain", "conv-1", "notes.json"), "{}");
  fs.writeFileSync(path.join(cliDir, "conversations", "conv-1.db"), "legacy-db");
  fs.writeFileSync(path.join(cliDir, "conversations", "conv-1.db-wal"), "");
  seedSummaries(path.join(cliDir, "conversation_summaries.db"), ["conv-1", "conv-2"]);
  seedSummaries(path.join(fixture.acpDir, "conversation_summaries.db"), ["profile-only"]);

  const first = runLegacyAgyMigration(fixture.options);

  assert.equal(first.tokenAdopted, true);
  assert.equal(first.summariesMerged, 2);
  assert.equal(first.conversationsMoved, 1);
  assert.equal(first.brainsMoved, 1);
  assert.equal(countSummaries(path.join(fixture.acpDir, "conversation_summaries.db")), 3);
  assert.equal(fs.existsSync(path.join(fixture.acpDir, "conversations", "conv-1.db")), true);
  assert.equal(fs.existsSync(path.join(fixture.acpDir, "conversations", "conv-1.db-wal")), false);
  assert.equal(fs.existsSync(path.join(fixture.acpDir, "brain", "conv-1", "notes.json")), true);
  assert.equal(fs.existsSync(path.join(fixture.profileDir, "legacy-account-migration.json")), true);

  const second = runLegacyAgyMigration(fixture.options);

  assert.equal(second.conversationsSkipped, true);
  assert.equal(second.summariesMerged, 0);
  assert.equal(second.tokenAdopted, false);
  assert.equal(countSummaries(path.join(fixture.acpDir, "conversation_summaries.db")), 3);
});

test("API Key 认证方式不迁移文件 token", () => {
  const fixture = makeFixture({ authMethod: "gemini-api-key" });
  writeToken(path.join(fixture.accountsDir, "acc-default"), "user@example.com");

  const result = runLegacyAgyMigration(fixture.options);

  assert.equal(result.tokenAdopted, false);
  assert.equal(fs.existsSync(path.join(fixture.acpDir, "antigravity-oauth-token")), false);
});

test("没有旧影子账号时安全空跑", () => {
  const fixture = makeFixture();

  const result = runLegacyAgyMigration(fixture.options);

  assert.equal(result.sourceAccountId, null);
  assert.equal(result.tokenAdopted, false);
  assert.equal(result.summariesMerged, 0);
  assert.equal(result.conversationsMoved, 0);
  assert.equal(fs.existsSync(path.join(fixture.profileDir, "legacy-account-migration.json")), false);
});

test("显式登出清空 profile token 后，下次重启不会再次采纳旧影子 HOME 的 token", () => {
  const fixture = makeFixture();
  writeToken(path.join(fixture.accountsDir, "acc-default"), "user@example.com", "legacy-token");

  const first = runLegacyAgyMigration(fixture.options);
  assert.equal(first.tokenAdopted, true);
  assert.equal(fs.existsSync(path.join(fixture.profileDir, "legacy-account-migration.json")), true);

  // 模拟用户显式登出
  const target = path.join(fixture.acpDir, "antigravity-oauth-token");
  fs.rmSync(target, { force: true });

  const afterRestart = runLegacyAgyMigration(fixture.options);
  assert.equal(afterRestart.tokenAdopted, false);
  assert.equal(afterRestart.conversationsSkipped, true);
  assert.equal(fs.existsSync(target), false);
});
