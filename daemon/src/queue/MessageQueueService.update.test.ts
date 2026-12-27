import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { MessageQueueService } from "./MessageQueueService.ts";

test("MessageQueueService.update edits queued text and delivery mode in place and broadcasts update", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-qedit-"));
  const db = new KeyCodeDatabase(path.join(dir, "db.sqlite"));
  try {
    const thread = db.createThread({ projectId: null, title: "Queue Edit Test", cwd: dir, engine: "pi" });
    db.updateThread(thread.id, { status: "running" });

    const queueEvents: unknown[] = [];
    const eventBus = {
      broadcastThread(_tid: string, ev: { type: string; payload?: unknown }) {
        if (ev.type === "thread.queue.updated") {
          queueEvents.push(ev.payload);
        }
      },
    } as unknown as DaemonEventBus;

    const service = new MessageQueueService({
      db,
      eventBus,
      dispatcher: {
        async sendMessage() {
          throw new Error("not used");
        },
        async abortThread() {},
      },
    });

    const first = service.enqueue({ threadId: thread.id, text: "First step", mode: "follow_up" });
    const second = service.enqueue({ threadId: thread.id, text: "Second step", mode: "follow_up" });
    assert.equal(second.items.length, 2);

    const edited = service.update(thread.id, first.item.id, {
      text: "First step revised",
      mode: "steer",
    });
    assert.equal(edited.item.id, first.item.id);
    assert.equal(edited.item.text, "First step revised");
    assert.equal(edited.item.mode, "steer");
    assert.equal(edited.items[0]?.text, "First step revised");
    assert.equal(edited.items[0]?.mode, "steer");
    assert.equal(edited.items[1]?.id, second.item.id);
    assert.ok(queueEvents.length >= 3);

    assert.throws(
      () => service.update(thread.id, first.item.id, { text: "   " }),
      /不能为空/,
    );
    assert.throws(
      () => service.update(thread.id, "qmsg_missing", { text: "nope" }),
      /不存在/,
    );
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
