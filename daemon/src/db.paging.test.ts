import assert from "node:assert/strict";
import test from "node:test";
import { KeyCodeDatabase } from "./db.ts";
import type { ThreadMessage } from "./types.ts";

function makeDb(): KeyCodeDatabase {
  return new KeyCodeDatabase(":memory:");
}

function seed(db: KeyCodeDatabase, threadId: string, count: number): void {
  for (let i = 0; i < count; i += 1) {
    // 同毫秒的两条消息必须有不同 id，游标才需要 (created_at, id) 复合比较。
    const createdAt = new Date(Date.UTC(2026, 0, 1, 0, 0, Math.floor(i / 2), (i % 2) * 500)).toISOString();
    const msg: ThreadMessage = {
      id: String(i).padStart(4, "0"),
      threadId,
      role: i % 2 === 0 ? "user" : "assistant",
      text: `消息 ${i}`,
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt,
    };
    db.appendMessage(msg);
  }
}

function newThread(db: KeyCodeDatabase): string {
  const thread = db.createThread({ projectId: null, title: "分页测试", cwd: "/tmp" });
  return thread.id;
}

test("countMessages 统计会话消息条数", () => {
  const db = makeDb();
  const threadId = newThread(db);
  seed(db, threadId, 7);

  assert.equal(db.countMessages(threadId), 7);
  assert.equal(db.countMessages("no-such-thread"), 0);
});

test("listMessagesTail 只取最近 N 条且按时间升序", () => {
  const db = makeDb();
  const threadId = newThread(db);
  seed(db, threadId, 10);

  const tail = db.listMessagesTail(threadId, 3);
  assert.deepEqual(
    tail.map((m) => m.id),
    ["0007", "0008", "0009"],
  );

  const all = db.listMessagesTail(threadId, 100);
  assert.equal(all.length, 10);
  assert.deepEqual(
    all.map((m) => m.id),
    Array.from({ length: 10 }, (_, i) => String(i).padStart(4, "0")),
  );

  assert.deepEqual(db.listMessagesTail(threadId, 0), []);
});

test("listMessagesBefore 以 (createdAt,id) 游标向前翻页且不重不漏", () => {
  const db = makeDb();
  const threadId = newThread(db);
  seed(db, threadId, 9);

  const pages: string[][] = [];
  let cursor: { createdAt: string; id: string } | null = null;
  for (;;) {
    const page: ThreadMessage[] = cursor
      ? db.listMessagesBefore(threadId, cursor, 4)
      : db.listMessagesTail(threadId, 4);
    if (page.length === 0) break;
    pages.push(page.map((m) => m.id));
    const oldest = page[0];
    if (!oldest) break;
    cursor = { createdAt: oldest.createdAt, id: oldest.id };
    if (page.length < 4) break;
  }

  // 页内升序，页与页之间不重复，合起来覆盖全部 9 条。
  for (const page of pages) {
    assert.deepEqual(page, [...page].sort());
  }
  // 页是「从新到旧」取的，倒过来拼就是完整升序历史。
  const oldestFirst = [...pages].reverse().flat();
  assert.equal(new Set(oldestFirst).size, oldestFirst.length);
  assert.deepEqual(oldestFirst, [
    "0000",
    "0001",
    "0002",
    "0003",
    "0004",
    "0005",
    "0006",
    "0007",
    "0008",
  ]);
});

test("listMessagesBefore 处理同毫秒消息的 id 决胜", () => {
  const db = makeDb();
  const threadId = newThread(db);
  const createdAt = "2026-01-01T00:00:00.000Z";
  for (const id of ["a", "b", "c"]) {
    db.appendMessage({
      id,
      threadId,
      role: "user",
      text: id,
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt,
    });
  }

  const page = db.listMessagesBefore(threadId, { createdAt, id: "c" }, 5);
  assert.deepEqual(
    page.map((m) => m.id),
    ["a", "b"],
  );
});
