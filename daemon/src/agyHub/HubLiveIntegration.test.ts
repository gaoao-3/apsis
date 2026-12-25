import assert from "node:assert/strict";
import test from "node:test";
import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import { EngineRouter } from "../engines.ts";
import type { AgySessionManager } from "../agy/AgySessionManager.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { HubConnectClient } from "./HubConnectClient.ts";
import { AgyHubSessionManager } from "./AgyHubSessionManager.ts";

const RUN_LIVE = process.env.AGY_HUB_LIVE_TEST === "1";

function makeConfig(dataDir: string): DaemonConfig {
  return {
    port: 0,
    host: "127.0.0.1",
    dataDir,
    token: "test",
    corsOrigins: [],
  } as unknown as DaemonConfig;
}

async function waitFor(
  cond: () => boolean,
  timeoutMs: number,
  label: string,
): Promise<void> {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    if (cond()) return;
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error(`Timed out waiting for: ${label}`);
}

test("LIVE end-to-end: Apsis EngineRouter <-> real agy --hub", { skip: !RUN_LIVE, timeout: 360_000 }, async (t) => {
  const client = new HubConnectClient({ autoStart: false });
  assert.equal(await client.checkHealth(), true, "agy --hub must be running on :4400");

  const db = new KeyCodeDatabase(":memory:");
  const tmpDataDir = `/tmp/apsis-hub-itest-${process.pid}`;
  const channels = new ChannelRegistry(makeConfig(tmpDataDir), db);
  const hubChannel = channels.getChannel("agy-hub");
  assert.ok(hubChannel, "built-in agy-hub channel seeded");
  assert.equal(hubChannel!.config.transport, "hub");

  const threadEvents: Array<{ threadId: string; type: string; payload: unknown }> = [];
  const allEvents: Array<{ type: string; payload: unknown }> = [];
  const bus: DaemonEventBus = {
    broadcastThread: (threadId, ev) => {
      threadEvents.push({ threadId, type: ev.type, payload: ev.payload });
    },
    broadcastAll: (ev) => {
      allEvents.push(ev);
    },
  };

  // Guard ACP manager with a Proxy that throws if EngineRouter ever leaks a hub thread to it!
  const acpSpyCalls: string[] = [];
  const forbiddenOnHub = new Set([
    "sendMessage",
    "abortThread",
    "updateModel",
    "updateThinking",
    "updatePermission",
    "updateMode",
    "updatePermission",
    "compactThread",
    "clearThreadContext",
    "getLiveStream",
    "respondUiRequest",
  ]);
  const realAgy = new Proxy({} as AgySessionManager, {
    get(_target, prop: string | symbol) {
      const key = String(prop);
      if (forbiddenOnHub.has(key)) {
        return (..._args: unknown[]) => {
          acpSpyCalls.push(key);
          throw new Error(`BUG: EngineRouter leaked hub thread to ACP method ${key}`);
        };
      }
      if (key === "isAvailable") return () => true;
      if (key === "managedRuntime") return { resolveInstallation: () => null, cancelInstall: () => {} };
      if (key === "getModes") return () => [{ id: "default" }];
      return (..._args: unknown[]) => undefined;
    },
  });

  const agyHub = new AgyHubSessionManager(db, bus, channels, {
    client,
    enableSummarySync: false, // drive summary frames explicitly in test D for determinism
  });
  const router = new EngineRouter(
    makeConfig(tmpDataDir),
    db,
    bus,
    {} as never, // pi unused in agy/hub tests
    realAgy,
    channels,
    undefined,
    undefined,
    agyHub,
  );

  const createdCascadeIds = new Set<string>();
  const createdThreadIds: string[] = [];
  const rawClientForTest = new HubConnectClient({ autoStart: false });

  t.after(async () => {
    agyHub.shutdown();
    // Clean up all temporary hub trajectories created during tests.
    for (const cid of createdCascadeIds) {
      try {
        await rawClientForTest.cancelCascadeInvocation({ cascadeId: cid }).catch(() => undefined);
        await rawClientForTest.deleteCascadeTrajectory(cid);
        await rawClientForTest.deleteCascadeSummary(cid);
      } catch {
        // best effort
      }
    }
    db.sqlite.close();
  });

  await t.test("Scenario A: basic stream + usage + runtime context stats via EngineRouter", async () => {
    const thread = db.createThread({
      projectId: null,
      title: "ITest A",
      cwd: "/tmp",
      engine: "agy",
      channelId: "agy-hub",
      modelId: "gemini-4-neon", // ACP-style family id -> translator must map to valid hub model!
      thinkingLevel: "low",
    });
    createdThreadIds.push(thread.id);

    const res = await router.sendMessage({
      threadId: thread.id,
      text: "只回复「Hub驱动OK」这四个字，不要调用任何工具。",
      mode: "auto",
    });
    assert.equal(res.disposition, "started");
    assert.equal(res.message.role, "user");

    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      return s?.agySessionId != null && s.status === "idle" && db.listMessages(thread.id).some((m) => m.role === "assistant");
    }, 60_000, "Scenario A turn completes to idle");

    createdCascadeIds.add(db.getThreadSummary(thread.id)!.agySessionId!);
    const msgs = db.listMessages(thread.id);
    const userMsgs = msgs.filter((m) => m.role === "user");
    const asstMsgs = msgs.filter((m) => m.role === "assistant");
    assert.equal(userMsgs.length, 1, `expected exactly 1 user message, got ${userMsgs.length}`);
    assert.equal(asstMsgs.length, 1, `expected exactly 1 assistant message, got ${asstMsgs.length}`);
    assert.match(asstMsgs[0]!.text, /Hub驱动OK/);
    assert.ok(asstMsgs[0]!.usage && asstMsgs[0]!.usage!.inputTokens > 0, "assistant usage tokens populated");
    assert.equal(router.getLiveStream(thread.id), null);
    assert.deepEqual(acpSpyCalls, [], "no ACP method leaked");

    const ctx = db.getContextStats(thread.id);
    assert.ok(ctx.contextWindow > 0);
    assert.equal(ctx.contextWindowSource, "runtime");
    assert.ok(Array.isArray(ctx.breakdown) && ctx.breakdown.length > 0, "hub measured token breakdown present");

    const settled = allEvents.filter((e) => e.type === "thread.settled" && (e.payload as { threadId?: string }).threadId === thread.id && (e.payload as { kind?: string }).kind === "completed");
    assert.ok(settled.length >= 1, "thread.settled(completed) emitted for push notification");
    console.log("[Scenario A] PASS — user=1 assistant=1 text=", JSON.stringify(asstMsgs[0]!.text), "ctxWindow=", ctx.contextWindow, "breakdownCats=", ctx.breakdown?.length);
  });

  await t.test("Scenario B: ask_question -> PendingUiRequest -> respondUiRequest -> completed", async () => {
    const thread = db.createThread({
      projectId: null,
      title: "ITest B",
      cwd: "/tmp",
      engine: "agy",
      channelId: "agy-hub",
      modelId: "gemini-4-neon-low",
      thinkingLevel: "low",
    });
    createdThreadIds.push(thread.id);

    await router.sendMessage({
      threadId: thread.id,
      text: "请使用 ask_question 工具问我一个问题：水果选苹果还是香蕉？必须调用 ask_question 工具提问。",
      mode: "auto",
    });

    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      return s?.status === "waiting" && s.pendingRequest != null;
    }, 60_000, "Scenario B pendingQuestion appears");

    const sBefore = db.getThreadSummary(thread.id)!;
    if (sBefore.agySessionId) createdCascadeIds.add(sBefore.agySessionId);
    const req = sBefore.pendingRequest!;
    console.log("[Scenario B] Pending UI card:", req.method, req.title, req.message, "options=", req.options);
    assert.equal(req.method, "select");
    assert.ok(req.options.includes("香蕉"), `options should include 香蕉, got ${JSON.stringify(req.options)}`);
    assert.equal(sBefore.status, "waiting");

    const ok = await Promise.resolve(router.respondUiRequest({
      threadId: thread.id,
      requestId: req.id,
      value: "香蕉",
    }));
    void ok;

    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      if (s?.status !== "idle") return false;
      const asst = db.listMessages(thread.id).filter((m) => m.role === "assistant");
      const last = asst[asst.length - 1];
      return Boolean(last && last.text.includes("香蕉") && last.text.length > 8);
    }, 60_000, "Scenario B completes after choosing 香蕉");

    const sAfter = db.getThreadSummary(thread.id)!;
    assert.equal(sAfter.pendingRequest, null, "pendingRequest cleared");
    assert.equal(sAfter.status, "idle");
    assert.deepEqual(acpSpyCalls, [], "no ACP method leaked");
    const allUserMsgs = db.listMessages(thread.id).filter((m) => m.role === "user");
    assert.equal(allUserMsgs.length, 1, "still only 1 user message after multi-turn tool interaction");
    console.log("[Scenario B] PASS — answered question & turn completed cleanly");
  });

  await t.test("Scenario C: cross-client live sync — message sent directly to hub appears in Apsis once", async () => {
    const thread = db.createThread({
      projectId: null,
      title: "ITest C",
      cwd: "/tmp",
      engine: "agy",
      channelId: "agy-hub",
      modelId: "gemini-4-neon-low",
      thinkingLevel: "low",
    });
    createdThreadIds.push(thread.id);

    await router.sendMessage({
      threadId: thread.id,
      text: "只回复「第一轮好」这四个字，不要调用工具。",
      mode: "auto",
    });
    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      return Boolean(s?.agySessionId) && s?.status === "idle" && db.listMessages(thread.id).filter((m) => m.role === "assistant").length >= 1;
    }, 60_000, "Scenario C round 1 done");
    const cid = db.getThreadSummary(thread.id)!.agySessionId!;
    createdCascadeIds.add(cid);
    const beforeCount = db.listMessages(thread.id).length;
    assert.equal(beforeCount, 2);

    // Simulate user typing on PC web (direct raw RPC bypassing Apsis manager's sendMessage).
    const externalCmid = crypto.randomUUID();
    await rawClientForTest.sendUserCascadeMessage({
      cascadeId: cid,
      items: [{ text: "这是从电脑网页发来的消息，请只回复「网页消息已同步」七个字。" }],
      cascadeConfig: { plannerConfig: { planModel: "MODEL_PLACEHOLDER_M534" } },
      clientMessageId: externalCmid,
    });

    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      if (s?.status !== "idle") return false;
      const msgs = db.listMessages(thread.id);
      const last = msgs[msgs.length - 1];
      return msgs.length >= beforeCount + 2 && last?.role === "assistant" && last.text.includes("网页消息已同步");
    }, 60_000, "Scenario C external web turn synced & finished");

    // Give 1.5s extra for any trailing reconcile and verify NO duplicate user messages appear.
    await new Promise((r) => setTimeout(r, 1500));
    const msgs = db.listMessages(thread.id);
    assert.equal(msgs.length, beforeCount + 2, `expected ${beforeCount + 2} total messages after external turn, got ${msgs.length}: ${msgs.map((m) => `${m.role}:${m.text.slice(0, 20)}`).join(" | ")}`);
    assert.equal(msgs.filter((m) => m.role === "user").length, 2);
    assert.equal(router.getLiveStream(thread.id), null);
    console.log("[Scenario C] PASS — web-originated turn synced live with exact dedup (total=", msgs.length, ")");
  });

  await t.test("Scenario D: hub-created conversation auto-syncs into Apsis channel with backfilled history", async () => {
    const newCid = crypto.randomUUID();
    createdCascadeIds.add(newCid);
    await rawClientForTest.startCascade({
      cascadeId: newCid,
      workspaceUris: ["file:///tmp"],
      cascadeConfig: { plannerConfig: { planModel: "MODEL_PLACEHOLDER_M534" } },
      source: "CORTEX_TRAJECTORY_SOURCE_CASCADE_CLIENT",
    });
    await rawClientForTest.sendUserCascadeMessage({
      cascadeId: newCid,
      items: [{ text: "请只回复「来自网页的新会话」这几个字，不要调用工具。" }],
      cascadeConfig: { plannerConfig: { planModel: "MODEL_PLACEHOLDER_M534" } },
      clientMessageId: crypto.randomUUID(),
    });

    // Give hub a moment to have title/summary or steps, then feed summary frame as summary stream would.
    await new Promise((r) => setTimeout(r, 1200));
    agyHub.applySummariesFrameForTest({
      updates: {
        [newCid]: {
          status: "CASCADE_RUN_STATUS_RUNNING",
          summary: "",
          annotations: { title: "外部同步测试标题" },
          workspaces: [{ workspaceFolderAbsoluteUri: "file:///tmp" }],
        },
      },
    });

    const synced = await waitForAsync(async () => {
      const all = db.listThreadSummaries(true).filter((t) => t.agySessionId === newCid);
      if (all.length === 0) return null;
      const tid = all[0]!.id;
      const msgs = db.listMessages(tid);
      const asst = msgs.filter((m) => m.role === "assistant");
      if (asst.length === 0) return null;
      return { thread: db.getThreadSummary(tid)!, msgs };
    }, 60_000, "Scenario D auto-created Apsis thread with backfilled history");

    assert.equal(synced.thread.channelId, "agy-hub");
    assert.equal(synced.thread.title, "外部同步测试标题");
    assert.ok(synced.msgs.some((m) => m.role === "user" && m.text.includes("来自网页")));
    console.log("[Scenario D] PASS — auto-created threadId=", synced.thread.id, "messages=", synced.msgs.length);
  });

  await t.test("Scenario E: switchEngine ACP <-> Hub clears session handles & seeds context", async () => {
    const tAcp = db.createThread({
      projectId: null,
      title: "ITest E",
      cwd: "/tmp",
      engine: "agy",
      channelId: "agy",
      modelId: "gemini-4-neon",
    });
    createdThreadIds.push(tAcp.id);
    db.updateThread(tAcp.id, { agySessionId: "acp-old-session-123" });
    db.appendMessage({
      id: "msg-e-1",
      threadId: tAcp.id,
      role: "user",
      text: "之前聊过的上下文内容",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });

    const switchedToHub = await router.switchEngine(tAcp.id, { channelId: "agy-hub", carryHistory: true });
    assert.equal(switchedToHub.engine, "agy");
    assert.equal(switchedToHub.channelId, "agy-hub");
    assert.equal(switchedToHub.agySessionId, null, "ACP session id cleared on transport switch");

    // Switch back to ACP: hub session id should not leak back to ACP.
    const tHub = db.createThread({ projectId: null, title: "ITest E2", cwd: "/tmp", engine: "agy", channelId: "agy-hub" });
    createdThreadIds.push(tHub.id);
    db.updateThread(tHub.id, { agySessionId: "hub-cid-should-clear" });
    const switchedBack = await router.switchEngine(tHub.id, { channelId: "agy", carryHistory: true });
    assert.equal(switchedBack.channelId, "agy");
    assert.equal(switchedBack.agySessionId, null, "hub session id cleared when switching back to ACP");
    console.log("[Scenario E] PASS — ACP <-> Hub transport switching clean");
  });

  // Keep TS happy about createdThreadIds tracking.
  void createdThreadIds;
});

async function waitForAsync<T>(
  fn: () => T | null | Promise<T | null>,
  timeoutMs: number,
  label: string,
): Promise<NonNullable<T>> {
  const t0 = Date.now();
  while (Date.now() - t0 < timeoutMs) {
    const r = await fn();
    if (r) return r as NonNullable<T>;
    await new Promise((r2) => setTimeout(r2, 300));
  }
  throw new Error(`Timed out waiting for: ${label}`);
}
