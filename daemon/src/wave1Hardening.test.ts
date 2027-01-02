import assert from "node:assert/strict";
import fs from "node:fs";
import type { IncomingMessage } from "node:http";
import os from "node:os";
import path from "node:path";
import type { Duplex } from "node:stream";
import test from "node:test";
import { AgyHubSessionManager } from "./agyHub/AgyHubSessionManager.ts";
import { HubConnectClient } from "./agyHub/HubConnectClient.ts";
import { HubTrajectoryReducer } from "./agyHub/HubTrajectoryReducer.ts";
import { KeyCodeDatabase } from "./db.ts";
import {
  extractPreviewCookieToken,
  extractPreviewRefererPort,
  PreviewTokenStore,
} from "./preview/previewService.ts";
import {
  attachWebSocketsWithPreviewProxy,
  parsePreviewWsTarget,
} from "./preview/previewWsProxy.ts";
import { computeNextRunAt } from "./scheduler/cron.ts";
import { ScheduledTaskService } from "./scheduler/ScheduledTaskService.ts";
import { SseHub } from "./sse.ts";
import { WsHub } from "./ws.ts";

test("WsHub and SseHub run onThreadUnsubscribed cleanly when send/listener throws", () => {
  const wsEvents: string[] = [];
  const wsHub = new WsHub();
  wsHub.setSubscriptionHooks({
    onThreadSubscribed: (tid) => wsEvents.push(`sub:${tid}`),
    onThreadUnsubscribed: (tid) => wsEvents.push(`unsub:${tid}`),
  });

  let closed = false;
  const brokenWs = {
    send: () => {
      throw new Error("EPIPE");
    },
    close: () => {
      closed = true;
    },
  };
  const client = wsHub.register(brokenWs as never, "dev-1");
  wsHub.handleClientMessage(client, JSON.stringify({ type: "subscribe", threadId: "t-ws" }));
  wsHub.broadcastThread("t-ws", { type: "stream.delta", payload: {} });
  // Duplicate unregister on subsequent socket close must be a no-op
  wsHub.unregister(client);

  assert.equal(closed, true);
  assert.deepEqual(wsEvents, ["sub:t-ws", "unsub:t-ws"]);

  const sseEvents: string[] = [];
  const sseHub = new SseHub();
  sseHub.setSubscriptionHooks({
    onThreadSubscribed: (tid) => sseEvents.push(`sub:${tid}`),
    onThreadUnsubscribed: (tid) => sseEvents.push(`unsub:${tid}`),
  });
  const unsub = sseHub.subscribe("t-sse", () => {
    throw new Error("closed stream");
  });
  sseHub.publish("t-sse", { type: "stream.delta", payload: {} });
  unsub(); // must be idempotent

  assert.equal(sseHub.listenerCount("t-sse"), 0);
  assert.deepEqual(sseEvents, ["sub:t-sse", "unsub:t-sse"]);
});

test("Preview cookie/WS upgrade parsers never throw on malformed inputs and enforce referer host", () => {
  assert.equal(extractPreviewCookieToken("apsis_preview_token=%ZZ"), null);
  assert.equal(extractPreviewCookieToken("apsis_preview_token=pv_ok%201"), "pv_ok 1");

  assert.equal(
    extractPreviewRefererPort("http://127.0.0.1:3888/api/preview/proxy/5173/", "127.0.0.1:3888"),
    5173,
  );
  assert.equal(
    extractPreviewRefererPort("https://evil.example/api/preview/proxy/5173/", "127.0.0.1:3888"),
    null,
  );

  assert.equal(parsePreviewWsTarget("http://[bad::host", undefined, "127.0.0.1:3888"), null);

  // attachWebSocketsWithPreviewProxy must catch synchronous upgrade exceptions cleanly with HTTP 400
  const listeners = new Map<string, (...args: unknown[]) => void>();
  const fakeServer = {
    on(event: string, cb: (...args: unknown[]) => void) {
      listeners.set(event, cb);
      return fakeServer;
    },
  };
  attachWebSocketsWithPreviewProxy(
    fakeServer,
    (srv) => {
      srv.on("upgrade", () => {
        throw new URIError("boom");
      });
    },
    {
      wssCtor: class {} as never,
      previewTokens: new PreviewTokenStore(),
      selfPort: 3888,
    },
  );

  let written = "";
  const fakeSocket = {
    end(chunk: string) {
      written += chunk;
    },
    destroy() {
      // noop
    },
  } as unknown as Duplex;
  const fakeReq = {
    url: "/ws",
    headers: { cookie: "apsis_preview_token=%ZZ", host: "127.0.0.1:3888" },
  } as unknown as IncomingMessage;

  const upgradeHandler = listeners.get("upgrade");
  assert.ok(upgradeHandler);
  assert.doesNotThrow(() => upgradeHandler(fakeReq, fakeSocket, Buffer.alloc(0)));
  assert.match(written, /^HTTP\/1\.1 400 Bad Request/);
});

test("Cron impossible dates bail out fast and ScheduledTaskService rejects/auto-disables them", async () => {
  const t0 = Date.now();
  const neverDate = computeNextRunAt("0 0 31 2 *", new Date(2027, 0, 2, 12, 0, 0));
  const elapsedMs = Date.now() - t0;
  assert.equal(neverDate, null);
  assert.ok(elapsedMs < 200, `expected <200ms, got ${elapsedMs}ms`);

  // Leap year Feb 29 must still be found within 4 years
  const feb29 = computeNextRunAt("0 9 29 2 *", new Date(2027, 0, 2, 12, 0, 0));
  assert.ok(feb29);
  assert.equal(feb29.getFullYear(), 2028);
  assert.equal(feb29.getMonth(), 1);
  assert.equal(feb29.getDate(), 29);

  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-cron-p0-"));
  const db = new KeyCodeDatabase(path.join(root, "cron.sqlite"));
  const svc = new ScheduledTaskService({ db });
  try {
    assert.throws(
      () =>
        svc.createTask({
          name: "不可能日期",
          cwd: root,
          cronExpr: "0 0 31 2 *",
          actionType: "shell",
          payload: "echo hi",
        }),
      /没有有效的触发日期/,
    );

    // Legacy impossible task already in DB must auto-disable on tick instead of spinning forever
    const legacy = db.createScheduledTask({
      name: "legacy",
      cwd: root,
      cronExpr: "0 0 31 2 *",
      actionType: "shell",
      payload: "echo hi",
      enabled: true,
      nextRunAt: null,
    });
    await svc.tick(new Date(2027, 0, 2, 12, 0, 0));
    const after = db.getScheduledTask(legacy.id);
    assert.equal(after?.enabled, false);
  } finally {
    svc.stop();
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("HubConnectClient.unary defaults to non-idempotent and does not replay mutating RPCs on network error", async () => {
  const origFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = (async () => {
    calls += 1;
    if (calls === 1) {
      const err = new TypeError("fetch failed");
      (err as { cause?: { code?: string } }).cause = { code: "ECONNRESET" };
      throw err;
    }
    return new Response(JSON.stringify({ ok: true }), {
      status: 200,
      headers: { "content-type": "application/json" },
    });
  }) as typeof fetch;

  const client = new HubConnectClient({ autoStart: false });
  // Stub private endpoint discovery so unary exercises fetch directly
  (client as unknown as { ensureHubRunning: () => Promise<void> }).ensureHubRunning = async () => {};
  (client as unknown as { getEndpoint: () => Promise<{ baseUrl: string; csrfToken: string }> }).getEndpoint =
    async () => ({ baseUrl: "http://127.0.0.1:4400", csrfToken: "csrf-test" });

  try {
    // 1. Mutating RPC (default idempotent=false) MUST NOT retry on ECONNRESET
    calls = 0;
    await assert.rejects(() => client.createTerminal({ cwd: "/tmp" }), /fetch failed/);
    assert.equal(calls, 1);

    // 2. startCascade MUST NOT retry on ECONNRESET
    calls = 0;
    await assert.rejects(() => client.startCascade({}), /fetch failed/);
    assert.equal(calls, 1);

    // 3. Read-only getAvailableModels (idempotent=true) SHOULD retry once
    calls = 0;
    const res = await client.getAvailableModels();
    assert.deepEqual(res, { ok: true });
    assert.equal(calls, 2);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("AgyHubSessionManager maps mode 'auto' to yolo/auto and deduplicates repeated interaction RPCs", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-hub-p0-"));
  const db = new KeyCodeDatabase(path.join(root, "hub.sqlite"));
  const interactionCalls: Array<Record<string, unknown>> = [];
  const fakeClient = {
    handleCascadeUserInteraction: async (input: Record<string, unknown>) => {
      interactionCalls.push(input);
      // Hold slightly to simulate RPC RTT while repeated stream frames arrive
      await new Promise((r) => setTimeout(r, 20));
      return {};
    },
  };
  const fakeBus = {
    broadcastAll: () => {},
    broadcastThread: () => {},
  };
  const mgr = new AgyHubSessionManager(db, fakeBus, undefined, {
    client: fakeClient as never,
    enableSummarySync: false,
    hubAutoStart: false,
  });

  try {
    const thread = db.createThread({
      projectId: null,
      title: "Hub P0",
      cwd: root,
      engine: "agy",
      channelId: "agy-hub",
      agyMode: "default",
      agyPermission: "ask",
    });
    db.updateThread(thread.id, { agySessionId: "cascade-p0-1" });

    await mgr.updateMode(thread.id, "auto");
    const updated = db.getThreadSummary(thread.id);
    assert.equal(updated?.agyMode, "yolo");
    assert.equal(updated?.agyPermission, "auto");

    // Simulate repeated StreamAgentStateUpdates frames arriving for the same waiting permission step
    const reducer = new HubTrajectoryReducer();
    reducer.applyUpdate({
      conversationId: "cascade-p0-1",
      status: "CASCADE_RUN_STATUS_WAITING_FOR_USER",
      trajectoryId: "traj-1",
      mainTrajectoryUpdate: {
        stepsUpdate: {
          totalLength: 1,
          indices: [0],
          steps: [
            {
              type: "CORTEX_STEP_TYPE_RUN_COMMAND",
              status: "CORTEX_STEP_STATUS_WAITING",
              runCommand: { commandLine: "ls -la" },
              requestedInteraction: {
                permission: { commandLine: "ls -la" },
              },
            },
          ],
        },
      },
    });
    const fakeSub = {
      cascadeId: "cascade-p0-1",
      reducer,
      notifiedRequestIds: new Set<string>(),
    };
    const syncFn = (
      mgr as unknown as {
        syncPendingInteractions: (
          sub: typeof fakeSub,
          tid: string,
          policy: "follow" | "auto" | "ask",
        ) => void;
      }
    ).syncPendingInteractions.bind(mgr);

    syncFn(fakeSub, thread.id, "auto");
    syncFn(fakeSub, thread.id, "auto");
    syncFn(fakeSub, thread.id, "auto");
    await new Promise((r) => setTimeout(r, 40));

    assert.equal(interactionCalls.length, 1);

    // Also test manual respondUiRequest does NOT re-pop modal when stream frame arrives mid-RTT
    const reducer2 = new HubTrajectoryReducer();
    reducer2.applyUpdate({
      conversationId: "cascade-p0-1",
      status: "CASCADE_RUN_STATUS_WAITING_FOR_USER",
      trajectoryId: "traj-1",
      mainTrajectoryUpdate: {
        stepsUpdate: {
          totalLength: 2,
          indices: [1],
          steps: [
            {
              type: "CORTEX_STEP_TYPE_RUN_COMMAND",
              status: "CORTEX_STEP_STATUS_WAITING",
              runCommand: { commandLine: "echo ok" },
              requestedInteraction: {
                permission: { commandLine: "echo ok" },
              },
            },
          ],
        },
      },
    });
    const fakeSub2 = {
      cascadeId: "cascade-p0-1",
      reducer: reducer2,
      notifiedRequestIds: new Set<string>(),
    };
    syncFn(fakeSub2, thread.id, "ask");
    const createdReq = db.getLatestPendingRequest(thread.id);
    assert.ok(createdReq);
    const handled = mgr.respondUiRequest(thread.id, createdReq.id, { confirmed: true });
    assert.equal(handled, true);
    // Stream frame arrives while RPC is still in flight -> must NOT re-insert pending request
    syncFn(fakeSub2, thread.id, "ask");
    assert.equal(db.getLatestPendingRequest(thread.id), null);
    await new Promise((r) => setTimeout(r, 40));
    assert.equal(interactionCalls.length, 2);
  } finally {
    await mgr.shutdown();
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("KeyCodeDatabase batch-hydrates listThreadSummaries, indexes pending_requests, and throttles last_seen_at writes", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-db-p0-"));
  const db = new KeyCodeDatabase(path.join(root, "db.sqlite"));
  try {
    const plan = db.sqlite
      .prepare(
        "EXPLAIN QUERY PLAN SELECT id FROM pending_requests WHERE thread_id = ? ORDER BY created_at ASC, rowid ASC LIMIT 1",
      )
      .all("t1") as Array<{ detail: string }>;
    assert.ok(
      plan.some((p) => p.detail.includes("idx_pending_requests_thread")),
      `expected idx_pending_requests_thread in query plan: ${JSON.stringify(plan)}`,
    );

    const t1 = db.createThread({ projectId: null, title: "T1", cwd: root });
    const t2 = db.createThread({ projectId: null, title: "T2", cwd: root });
    db.setTodos(t1.id, [
      { id: 1, subject: "step1", description: "", activeForm: "", status: "completed" },
      { id: 2, subject: "step2", description: "", activeForm: "", status: "in_progress" },
    ]);
    db.savePendingRequest({
      id: "req-1",
      threadId: t1.id,
      method: "confirm",
      title: "First",
      message: "first",
      options: ["ok"],
      placeholder: null,
      prefill: null,
      createdAt: "2027-01-02T00:00:01.000Z",
    });
    db.savePendingRequest({
      id: "req-2",
      threadId: t1.id,
      method: "confirm",
      title: "Second",
      message: "second",
      options: ["ok"],
      placeholder: null,
      prefill: null,
      createdAt: "2027-01-02T00:00:02.000Z",
    });

    const summaries = db.listThreadSummaries(false);
    const s1 = summaries.find((s) => s.id === t1.id);
    const s2 = summaries.find((s) => s.id === t2.id);
    assert.ok(s1 && s2);
    assert.equal(s1.todoSummary.total, 2);
    assert.equal(s1.todoSummary.completed, 1);
    assert.equal(s1.todoSummary.activeSubject, "step2");
    assert.equal(s1.pendingRequest?.id, "req-1");
    assert.equal(s2.pendingRequest, null);

    // Throttled last_seen_at updates
    db.registerDevice("dev-p0-1", "TestPhone", "hash-throttle-1");
    const first = db.findDeviceByTokenHash("hash-throttle-1");
    assert.ok(first);
    const changesBefore = db.sqlite.prepare("SELECT total_changes() as n").get() as { n: number };
    const second = db.findDeviceByTokenHash("hash-throttle-1");
    const changesAfter = db.sqlite.prepare("SELECT total_changes() as n").get() as { n: number };
    assert.equal(second?.lastSeenAt, first.lastSeenAt);
    assert.equal(changesAfter.n, changesBefore.n);
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
