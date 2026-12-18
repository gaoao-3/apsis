import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

import {
  formatAgyTurnFailureMessage,
  watchAgyTurnOutcome,
} from "./turnOutcome.ts";

function makeTempHome(): { readonly home: string; readonly cleanup: () => void } {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-turn-outcome-"));
  return {
    home,
    cleanup: () => fs.rmSync(home, { recursive: true, force: true }),
  };
}

function createConversationDb(home: string, sessionId: string): string {
  const dir = path.join(home, ".gemini", "antigravity-cli", "conversations");
  fs.mkdirSync(dir, { recursive: true });
  const dbPath = path.join(dir, `${sessionId}.db`);
  const db = new DatabaseSync(dbPath);
  db.exec(`
    CREATE TABLE steps (
      idx INTEGER PRIMARY KEY,
      step_type INTEGER NOT NULL,
      step_payload BLOB
    );
  `);
  db.close();
  return dbPath;
}

function insertStep(dbPath: string, idx: number, stepType: number, payload: string): void {
  const db = new DatabaseSync(dbPath);
  db.prepare("INSERT INTO steps (idx, step_type, step_payload) VALUES (?, ?, ?)").run(
    idx,
    stepType,
    Buffer.from(payload, "utf8"),
  );
  db.close();
}

test("watchAgyTurnOutcome 仅检查本轮新增步，忽略旧轮残留的错误步", () => {
  const { home, cleanup } = makeTempHome();
  try {
    const sessionId = "sess-123";
    const dbPath = createConversationDb(home, sessionId);
    insertStep(dbPath, 1, 17, "Error 429, Message: Rate limited, Status: RESOURCE_EXHAUSTED");

    const watcher = watchAgyTurnOutcome(home, sessionId);
    // 本轮新增了一个正常步（非 17）
    insertStep(dbPath, 2, 20, "normal planner response");

    assert.equal(watcher.check("end_turn"), null);
  } finally {
    cleanup();
  }
});

test("watchAgyTurnOutcome 识别 QUOTA_EXHAUSTED 与精确重置时间戳", () => {
  const { home, cleanup } = makeTempHome();
  try {
    const sessionId = "sess-quota";
    const dbPath = createConversationDb(home, sessionId);
    insertStep(dbPath, 1, 20, "ok");

    const watcher = watchAgyTurnOutcome(home, sessionId);
    insertStep(
      dbPath,
      2,
      17,
      "Error 429, Message: Quota exceeded, Status: RESOURCE_EXHAUSTED [reason:QUOTA_EXHAUSTED quotaResetTimeStamp:2026-12-15T00:00:00Z]",
    );

    const failure = watcher.check("end_turn", new Date("2026-12-14T20:00:00Z"));
    assert.ok(failure);
    assert.equal(failure.kind, "usage_limit");
    assert.equal(failure.code, "RESOURCE_EXHAUSTED");
    assert.equal(failure.retryable, true);
    assert.equal(failure.resetAt, "2026-12-15T00:00:00.000Z");
    assert.match(formatAgyTurnFailureMessage(failure), /配额已用尽/);
    assert.match(formatAgyTurnFailureMessage(failure), /2026-12-15T00:00:00\.000Z/);
  } finally {
    cleanup();
  }
});

test("watchAgyTurnOutcome 解析 Go 格式 retryDelay 与上游 503 报错", () => {
  const { home, cleanup } = makeTempHome();
  try {
    const sessionId = "sess-503";
    // 测试 prompt 启动前 .db 尚未创建，prompt 执行过程中才创建的场景
    const watcher = watchAgyTurnOutcome(home, sessionId);
    const dbPath = createConversationDb(home, sessionId);
    insertStep(
      dbPath,
      1,
      17,
      "Error 503, Message: Backend temporarily unavailable, Status: UNAVAILABLE [retryDelay:1m30s]",
    );

    const failure = watcher.check("end_turn", new Date("2026-12-14T12:00:00Z"));
    assert.ok(failure);
    assert.equal(failure.kind, "provider_error");
    assert.equal(failure.message, "Backend temporarily unavailable");
    assert.equal(failure.code, "UNAVAILABLE");
    assert.equal(failure.retryable, true);
    assert.equal(failure.resetAt, "2026-12-14T12:01:30.000Z");
  } finally {
    cleanup();
  }
});

test("watchAgyTurnOutcome 无数据库时也能靠 stopReason=refusal 判定配额受限", () => {
  const { home, cleanup } = makeTempHome();
  try {
    const watcher = watchAgyTurnOutcome(home, "non-existent-session");
    assert.equal(watcher.check("end_turn"), null);

    const failure = watcher.check("refusal");
    assert.ok(failure);
    assert.equal(failure.kind, "usage_limit");
    assert.equal(failure.code, "QUOTA_EXHAUSTED");
    assert.equal(failure.retryable, true);
  } finally {
    cleanup();
  }
});

test("watchAgyTurnOutcome 识别内联媒体超预算与思考签名损坏并标记 threadBroken", () => {
  const { home, cleanup } = makeTempHome();
  try {
    const mediaSession = "sess-media-budget";
    const mediaDb = createConversationDb(home, mediaSession);
    const w1 = watchAgyTurnOutcome(home, mediaSession);
    insertStep(
      mediaDb,
      1,
      17,
      "Error 400, Message: mediaresolve: request inline media budget exceeded, Status: INVALID_ARGUMENT",
    );
    const f1 = w1.check("end_turn");
    assert.ok(f1);
    assert.equal(f1.kind, "provider_error");
    assert.equal(f1.code, "INLINE_MEDIA_BUDGET_EXCEEDED");
    assert.equal(f1.retryable, true);
    assert.equal(f1.threadBroken, true);

    const sigSession = "sess-bad-sig";
    const sigDb = createConversationDb(home, sigSession);
    const w2 = watchAgyTurnOutcome(home, sigSession);
    insertStep(
      sigDb,
      1,
      17,
      "messages.1.content.0.thinking.signature: Field required",
    );
    const f2 = w2.check("end_turn");
    assert.ok(f2);
    assert.equal(f2.code, "INVALID_THINKING_SIGNATURE");
    assert.equal(f2.threadBroken, true);
  } finally {
    cleanup();
  }
});
