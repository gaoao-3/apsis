import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import {
  DEFAULT_AUTO_RESUME_PROMPT,
  detectUsageLimitFromError,
  ThreadAutomationService,
} from "./threadAutomation.ts";

function createTestDb(): { db: KeyCodeDatabase; dir: string } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-auto-"));
  const db = new KeyCodeDatabase(path.join(dir, "test.db"));
  return { db, dir };
}

test("detectUsageLimitFromError extracts ISO timestamps, Go delays, and human durations", () => {
  const now = new Date("2026-12-27T04:00:00.000Z");

  const r1 = detectUsageLimitFromError(
    "Error 429 RESOURCE_EXHAUSTED · 预计重置时间 2026-12-27T04:15:00Z",
    now,
  );
  assert.equal(r1.isUsageLimit, true);
  assert.equal(r1.resetAt, "2026-12-27T04:15:00.000Z");

  const r2 = detectUsageLimitFromError("429 Too Many Requests [retryDelay:2m30s]", now);
  assert.equal(r2.isUsageLimit, true);
  assert.equal(r2.resetAt, "2026-12-27T04:02:30.000Z");

  const r3 = detectUsageLimitFromError("Rate limit reached, please try again in 5 minutes", now);
  assert.equal(r3.isUsageLimit, true);
  assert.equal(r3.resetAt, "2026-12-27T04:05:00.000Z");

  const r4 = detectUsageLimitFromError("SyntaxError: unexpected token", now);
  assert.equal(r4.isUsageLimit, false);
  assert.equal(r4.resetAt, null);
});

test("db snooze & usage-limit autoResume lifecycle clears automatically on running/model-switch", () => {
  const { db, dir } = createTestDb();
  try {
    const t = db.createThread({ projectId: null, title: "Auto test", cwd: dir, engine: "agy" });

    // 1. Snooze persists and clears automatically when entering waiting/running
    db.updateThread(t.id, { snoozedUntil: "2026-12-27T06:00:00.000Z" });
    assert.equal(db.getThreadSummary(t.id)?.snoozedUntil, "2026-12-27T06:00:00.000Z");
    db.updateThread(t.id, { status: "waiting" });
    assert.equal(db.getThreadSummary(t.id)?.snoozedUntil, null);

    // 2. Setting a 429 error auto-populates an unarmed usage_limit autoResume candidate
    db.updateThread(t.id, {
      status: "error",
      lastError: "Error 429 RESOURCE_EXHAUSTED · 预计重置时间 2026-12-27T05:00:00Z",
    });
    const afterErr = db.getThreadSummary(t.id);
    assert.equal(afterErr?.autoResume?.reason, "usage_limit");
    assert.equal(afterErr?.autoResume?.armed, false);
    assert.equal(afterErr?.autoResume?.resetAt, "2026-12-27T05:00:00.000Z");

    // 3. Switching model clears stale autoResume automatically
    db.updateThread(t.id, { modelId: "gemini-flash" });
    assert.equal(db.getThreadSummary(t.id)?.autoResume, null);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("ThreadAutomationService wakes due snoozes and fires armed auto-resume exactly once", async () => {
  const { db, dir } = createTestDb();
  try {
    const tSnooze = db.createThread({ projectId: null, title: "Snoozed thread", cwd: dir, engine: "pi" });
    const tResume = db.createThread({ projectId: null, title: "Limited thread", cwd: dir, engine: "agy" });
    db.updateThread(tSnooze.id, { snoozedUntil: "2026-12-27T04:10:00.000Z" });
    db.updateThread(tResume.id, {
      status: "error",
      lastError: "429 quota exceeded",
      autoResume: {
        reason: "usage_limit",
        sourceError: "429 quota exceeded",
        resetAt: "2026-12-27T04:10:00.000Z",
        resumeAt: "2026-12-27T04:10:00.000Z",
        prompt: DEFAULT_AUTO_RESUME_PROMPT,
        armed: true,
        updatedAt: "2026-12-27T04:00:00.000Z",
      },
    });

    const dispatched: Array<{ threadId: string; text: string }> = [];
    const broadcasts: unknown[] = [];
    const service = new ThreadAutomationService({
      db,
      engines: {
        async sendMessage(input) {
          dispatched.push({ threadId: input.threadId, text: input.text });
        },
      },
      wsHub: {
        broadcastAll(evt) {
          broadcasts.push(evt);
        },
        onlineDeviceIds() {
          return new Set<string>();
        },
      },
      sseHub: {
        listenerCount: () => 0,
        publish: () => 0,
      },
    });

    // Before due time: nothing fires
    const early = await service.tick(new Date("2026-12-27T04:05:00.000Z"));
    assert.deepEqual(early, { wokeSnoozes: 0, triggeredAutoResumes: 0 });
    assert.equal(dispatched.length, 0);

    // At due time: wakes snooze & fires auto-resume once
    const due = await service.tick(new Date("2026-12-27T04:10:01.000Z"));
    assert.deepEqual(due, { wokeSnoozes: 1, triggeredAutoResumes: 1 });
    assert.equal(db.getThreadSummary(tSnooze.id)?.snoozedUntil, null);
    assert.equal(db.getThreadSummary(tResume.id)?.autoResume, null);
    assert.equal(dispatched.length, 1);
    assert.equal(dispatched[0]?.threadId, tResume.id);
    assert.equal(dispatched[0]?.text, DEFAULT_AUTO_RESUME_PROMPT);
    assert.ok(broadcasts.length >= 2);

    // Subsequent tick must not double-fire
    const second = await service.tick(new Date("2026-12-27T04:11:00.000Z"));
    assert.deepEqual(second, { wokeSnoozes: 0, triggeredAutoResumes: 0 });
    assert.equal(dispatched.length, 1);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
