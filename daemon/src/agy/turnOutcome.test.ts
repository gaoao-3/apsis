import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

import {
  formatAgyTurnFailureMessage,
  evaluateAgyTurnOutcome,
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

test("evaluateAgyTurnOutcome 识别 INVALID_MEDIA 历史媒体损坏标记 threadBroken，且不误伤普通 400", () => {
  const enc = (s: string) => new TextEncoder().encode(s);
  const step = (text: string) => ({ type: 17, payload: enc(text) });

  // 1. 标准 API Error 文本（Gemini INVALID_MEDIA 原句）
  const f1 = evaluateAgyTurnOutcome(
    "end_turn",
    step("Error 400, Message: Unable to process input: the file or media data is empty, corrupted, or malformed., Status: INVALID_ARGUMENT"),
  );
  assert.ok(f1);
  assert.equal(f1.code, "INVALID_MEDIA");
  assert.equal(f1.kind, "provider_error");
  assert.equal(f1.threadBroken, true);
  assert.equal(f1.retryable, true);
  assert.match(formatAgyTurnFailureMessage(f1), /损坏的图片\/音视频.*INVALID_MEDIA/);

  // 2. Go 结构化 Details map 字符串形式
  const f2 = evaluateAgyTurnOutcome(
    "end_turn",
    step("Error 400, Message: input rejected, Status: INVALID_ARGUMENT, Details: [map[@type:type.googleapis.com/google.rpc.ErrorInfo reason:INVALID_MEDIA domain:cloudcode-pa.googleapis.com]]"),
  );
  assert.ok(f2);
  assert.equal(f2.code, "INVALID_MEDIA");
  assert.equal(f2.threadBroken, true);

  // 3. 日志前缀混杂嵌套 JSON（含字符串内括号与转义引号）的 google.rpc.ErrorInfo
  const f3 = evaluateAgyTurnOutcome(
    "end_turn",
    step('rpc failed payload={"request_id":"abc"} err={"error":{"code":400,"message":"media \\" {broken} \\" invalid","status":"INVALID_ARGUMENT","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"INVALID_MEDIA"}]}} trailing'),
  );
  assert.ok(f3);
  assert.equal(f3.code, "INVALID_MEDIA");
  assert.equal(f3.threadBroken, true);

  // 4. 普通 400 INVALID_ARGUMENT 或非 INVALID_MEDIA reason 不误判为 threadBroken
  const f4 = evaluateAgyTurnOutcome(
    "end_turn",
    step("Error 400, Message: prompt is too long, Status: INVALID_ARGUMENT"),
  );
  assert.ok(f4);
  assert.notEqual(f4.code, "INVALID_MEDIA");
  assert.equal(f4.threadBroken, undefined);

  const f5 = evaluateAgyTurnOutcome(
    "end_turn",
    step('{"error":{"code":400,"status":"INVALID_ARGUMENT","details":[{"reason":"INVALID_ARGUMENT"}]}}'),
  );
  assert.ok(f5);
  assert.equal(f5.threadBroken, undefined);
  assert.notEqual(f5.code, "INVALID_MEDIA");
});
