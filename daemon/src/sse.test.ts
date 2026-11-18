import assert from "node:assert/strict";
import test from "node:test";
import { CompositeEventBus, SseHub } from "./sse.ts";

test("SseHub assigns monotonic seq and replays missed events within buffer", () => {
  const hub = new SseHub();
  const s1 = hub.publish("t1", { type: "stream.delta", payload: { n: 1 } });
  const s2 = hub.publish("t1", { type: "stream.delta", payload: { n: 2 } });
  const s3 = hub.publish("t1", { type: "message.committed", payload: { n: 3 } });

  assert.equal(s1, 1);
  assert.equal(s2, 2);
  assert.equal(s3, 3);

  const upToDate = hub.getEventsSince("t1", 3);
  assert.equal(upToDate.canReplay, true);
  assert.equal(upToDate.events.length, 0);

  const missed = hub.getEventsSince("t1", 1);
  assert.equal(missed.canReplay, true);
  assert.deepEqual(
    missed.events.map((e) => e.seq),
    [2, 3],
  );

  const future = hub.getEventsSince("t1", 99);
  assert.equal(future.canReplay, false);
});

test("SseHub evicts overflowed replay buffer and signals snapshot fallback", () => {
  const hub = new SseHub();
  for (let i = 1; i <= 70; i++) {
    hub.publish("t2", { type: "stream.delta", payload: { i } });
  }
  const tooOld = hub.getEventsSince("t2", 2);
  assert.equal(tooOld.canReplay, false);

  const recent = hub.getEventsSince("t2", 65);
  assert.equal(recent.canReplay, true);
  assert.deepEqual(
    recent.events.map((e) => e.seq),
    [66, 67, 68, 69, 70],
  );
});

test("CompositeEventBus fans out thread events and filters shell.snapshot to active SSE listeners", () => {
  const wsAll: unknown[] = [];
  const wsThread: unknown[] = [];
  const wsStub = {
    broadcastAll: (ev: { readonly type: string; readonly payload: unknown }) => wsAll.push(ev),
    broadcastThread: (tid: string, ev: { readonly type: string; readonly payload: unknown }) =>
      wsThread.push({ tid, ev }),
  };

  const sseHub = new SseHub();
  const sseReceived: Array<{ seq: number; type: string }> = [];
  const unsub = sseHub.subscribe("t-active", (seq, ev) => {
    sseReceived.push({ seq, type: ev.type });
  });

  const bus = new CompositeEventBus(wsStub, sseHub);
  bus.broadcastThread("t-active", { type: "stream.delta", payload: { ok: true } });
  bus.broadcastAll({
    type: "shell.snapshot",
    payload: {
      threads: [{ id: "t-active", status: "running" }, { id: "t-other", status: "idle" }],
    },
  });
  bus.broadcastAll({
    type: "thread.settled",
    payload: { threadId: "t-active", kind: "completed" },
  });

  unsub();

  assert.equal(wsThread.length, 1);
  assert.equal(wsAll.length, 2);
  assert.deepEqual(
    sseReceived.map((x) => x.type),
    ["stream.delta", "thread.updated", "thread.settled"],
  );
});
