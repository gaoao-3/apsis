import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonConfig } from "../config.ts";
import { ExternalSessionService } from "./ExternalSessionService.ts";

function makeTempConfig(root: string): DaemonConfig {
  return {
    port: 7391,
    host: "127.0.0.1",
    dataDir: root,
    dbPath: path.join(root, "test.sqlite"),
    sessionsDir: path.join(root, "sessions"),
    uploadsDir: path.join(root, "uploads"),
    worktreesDir: path.join(root, "worktrees"),
    piBin: "pi",
    agyBin: "agy",
    claudeBin: "claude",
    codexBin: "codex",
    agyAccountsDir: path.join(root, "agy-accounts"),
    agyDisabledAccountsDir: path.join(root, "disabled-agy"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 90_000,
  };
}

test("ExternalSessionService 扫描并导入 Claude Code / Codex 会话且同步用量至 usage_ledger", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-ext-"));
  const workDir = path.join(root, "demo-repo");
  const claudeDir = path.join(root, "claude-projects", "demo-repo");
  const codexDir = path.join(root, "codex-sessions", "2026", "12", "07");
  fs.mkdirSync(workDir, { recursive: true });
  fs.mkdirSync(claudeDir, { recursive: true });
  fs.mkdirSync(codexDir, { recursive: true });

  const nowIso = new Date().toISOString();

  // 写入一份模拟 Claude Code JSONL
  fs.writeFileSync(
    path.join(claudeDir, "claude-sess-001.jsonl"),
    [
      JSON.stringify({
        type: "user",
        uuid: "u1",
        sessionId: "claude-sess-001",
        cwd: workDir,
        timestamp: nowIso,
        message: { role: "user", content: "请帮我排查登录态失效问题" },
      }),
      JSON.stringify({
        type: "assistant",
        uuid: "a1",
        sessionId: "claude-sess-001",
        cwd: workDir,
        timestamp: nowIso,
        message: {
          role: "assistant",
          model: "claude-sonnet-4-5",
          content: [{ type: "text", text: "我先检查一下 token 刷新逻辑。" }],
          usage: {
            input_tokens: 1200,
            cache_read_input_tokens: 4800,
            cache_creation_input_tokens: 300,
            output_tokens: 450,
          },
        },
      }),
    ].join("\n"),
  );

  // 写入一份模拟 Codex JSONL
  fs.writeFileSync(
    path.join(codexDir, "rollout-codex-002.jsonl"),
    [
      JSON.stringify({
        type: "session_meta",
        timestamp: nowIso,
        payload: { id: "codex-sess-002", cwd: workDir, model: "gpt-5-codex" },
      }),
      JSON.stringify({
        type: "response_item",
        timestamp: nowIso,
        payload: {
          type: "message",
          role: "user",
          content: [{ type: "input_text", text: "优化一下 SQLite 查询索引" }],
        },
      }),
      JSON.stringify({
        type: "response_item",
        timestamp: nowIso,
        payload: {
          type: "message",
          role: "assistant",
          content: [{ type: "output_text", text: "已添加联合索引，查询耗时降至 2ms。" }],
        },
      }),
      JSON.stringify({
        type: "event_msg",
        timestamp: nowIso,
        payload: {
          type: "token_count",
          model: "gpt-5-codex",
          info: {
            last_token_usage: {
              input_tokens: 900,
              cached_input_tokens: 2100,
              output_tokens: 320,
              reasoning_output_tokens: 120,
            },
          },
        },
      }),
    ].join("\n"),
  );

  const cfg = makeTempConfig(root);
  const db = new KeyCodeDatabase(cfg.dbPath);
  const channels = new ChannelRegistry(cfg, db);
  const svc = new ExternalSessionService(db, channels, {
    claudeDir: path.join(root, "claude-projects"),
    codexDir: path.join(root, "codex-sessions"),
    agyBrainDirs: [],
  });

  try {
    // 1. 列表发现 Claude + Codex 会话
    const list = await svc.listSessions({ source: "all" });
    assert.equal(list.length, 2);
    const claudeItem = list.find((s) => s.source === "claude");
    const codexItem = list.find((s) => s.source === "codex");
    assert.ok(claudeItem);
    assert.ok(codexItem);
    assert.equal(claudeItem.title, "请帮我排查登录态失效问题");
    assert.equal(codexItem.title, "优化一下 SQLite 查询索引");

    // 2. 外部用量同步进 usage_ledger
    const syncRes = await svc.syncExternalUsageToLedger({ force: true });
    assert.equal(syncRes.syncedFiles, 2);
    assert.equal(syncRes.syncedRows, 2);

    const aggAll = db.getUsageAggregation(30, "all");
    assert.equal(aggAll.threads.length, 2);
    assert.ok(aggAll.totalInput >= 2100);
    assert.ok(aggAll.totalCached >= 6900);
    assert.ok(aggAll.totalOutput >= 770);

    // 仅 Apsis 范围不应混入外部 CLI 用量
    const aggApsis = db.getUsageAggregation(30, "apsis");
    assert.equal(aggApsis.threads.length, 0);

    // 3. 接力导入 Claude 会话到 Apsis 线程，验证幂等与消息回填
    const imported1 = await svc.importSession("claude", "claude-sess-001");
    assert.equal(imported1.alreadyImported, false);
    assert.equal(imported1.importedMessages, 2);
    assert.equal(imported1.thread.engine, "claude");
    assert.equal(imported1.thread.harnessSessionId, "claude-sess-001");

    const imported2 = await svc.importSession("claude", "claude-sess-001");
    assert.equal(imported2.alreadyImported, true);
    assert.equal(imported2.thread.id, imported1.thread.id);

    const msgs = db.listMessages(imported1.thread.id);
    assert.equal(msgs.length, 2);
    assert.equal(msgs[0]!.role, "user");
    assert.equal(msgs[1]!.role, "assistant");
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
