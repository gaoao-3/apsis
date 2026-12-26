import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { KeyCodeDatabase } from "./db.ts";

function makeTempDb() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-running-started-"));
  const dbPath = path.join(dir, "keycode.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  return {
    db,
    cleanup: () => {
      db.sqlite.close();
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

test("runningStartedAt 仅在进入 running 时写入、持续 running 时保持、离开 running 时清空", () => {
  const { db, cleanup } = makeTempDb();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "计时测试会话",
      cwd: "/tmp",
    });
    assert.equal(thread.runningStartedAt, null);

    // idle -> running：自动记录 runningStartedAt
    db.updateThread(thread.id, { status: "running" });
    const started = db.getThreadSummary(thread.id);
    assert.ok(started?.runningStartedAt, "进入 running 后应写入 runningStartedAt");
    const firstTs = started!.runningStartedAt!;

    // 持续 running（重复写 status 或更新摘要）不应重置计时
    db.updateThread(thread.id, { status: "running", latestAssistantPreview: "streaming..." });
    const stillRunning = db.getThreadSummary(thread.id);
    assert.equal(stillRunning?.runningStartedAt, firstTs);

    // running -> waiting：清空
    db.updateThread(thread.id, { status: "waiting" });
    assert.equal(db.getThreadSummary(thread.id)?.runningStartedAt, null);

    // waiting -> running：写入新的时间戳
    db.updateThread(thread.id, { status: "running", runningStartedAt: "2026-12-27T01:00:00.000Z" });
    assert.equal(db.getThreadSummary(thread.id)?.runningStartedAt, "2026-12-27T01:00:00.000Z");

    // running -> idle：清空
    db.updateThread(thread.id, { status: "idle" });
    assert.equal(db.getThreadSummary(thread.id)?.runningStartedAt, null);

    // resetStaleRunningThreads：清空
    db.updateThread(thread.id, { status: "running" });
    assert.ok(db.getThreadSummary(thread.id)?.runningStartedAt);
    db.resetStaleRunningThreads();
    const afterReset = db.getThreadSummary(thread.id);
    assert.equal(afterReset?.status, "interrupted");
    assert.equal(afterReset?.runningStartedAt, null);
  } finally {
    cleanup();
  }
});
