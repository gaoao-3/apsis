import assert from "node:assert/strict";
import fs from "node:fs";
import test from "node:test";
import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import { EngineRouter } from "../engines.ts";
import type { AgySessionManager } from "../agy/AgySessionManager.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { projectHubTodosFromSteps } from "./HubTodoProjector.ts";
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
    allowEphemeralSummarySync: true,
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

  await t.test("Scenario F: subagent tree discovery, live child subscription, transcript read", async () => {
    const ws = fs.mkdtempSync("/tmp/apsis-hub-itest-sub-");
    try {
      const thread = db.createThread({
        projectId: null,
        title: "ITest F Subagent",
        cwd: ws,
        engine: "agy",
        channelId: "agy-hub",
        modelId: "gemini-4-neon-medium",
        thinkingLevel: "low",
      });
      createdThreadIds.push(thread.id);

      await router.sendMessage({
        threadId: thread.id,
        text: "Delegate to exactly one subagent using invoke_subagent: ask the subagent to compute 12 times 13 and return only the number. Do not compute it yourself. When the subagent finishes and sends its result back to you, reply with that number.",
        mode: "auto",
      });

      const snapshot = await waitForAsync(async () => {
        const tid = thread.id;
        const s = db.getThreadSummary(tid);
        if (s?.agySessionId) createdCascadeIds.add(s.agySessionId);
        const subs = router.listAgySubagents(tid).subagents;
        for (const sub of subs) createdCascadeIds.add(sub.childId);
        const msgs = db.listMessages(tid);
        const hasFinalNum = msgs.some((m) => m.role === "assistant" && (m.text ?? "").includes("156"));
        if (s?.status === "idle" && !router.getLiveStream(tid) && subs.length >= 1 && subs.some((x) => x.status === "completed") && hasFinalNum) {
          return { subs, msgs };
        }
        return null;
      }, 150_000, "Scenario F subagent completes, replies to parent and parent answers 156");

      assert.ok(snapshot.subs.length >= 1);
      const target = snapshot.subs[0]!;
      assert.ok(/^[0-9a-f]{8}-/i.test(target.childId), `childId must be real conversation UUID, got ${target.childId}`);
      assert.equal(target.depth, 1);
      assert.equal(target.directParentId, db.getThreadSummary(thread.id)!.agySessionId);
      assert.equal(target.status, "completed");

      // Verify invoke_subagent toolCall in parent assistant messages carries matching taskId & label.
      const parentToolCalls = snapshot.msgs.flatMap((m) => m.toolCalls);
      const subTool = parentToolCalls.find((tc) => tc.taskKind === "subagent");
      assert.ok(subTool, "invoke_subagent tool call present in assistant message");
      assert.equal(subTool!.toolName, "invoke_subagent");
      assert.equal(subTool!.taskId, target.childId, "taskId must equal child conversation UUID so Android sheet works");
      assert.ok(subTool!.taskLabel && subTool!.taskLabel.length > 0, "taskLabel populated");

      // Verify readAgySubagentTranscript via EngineRouter returns real child trajectory & telemetry.
      const transcript = await router.readAgySubagentTranscript(thread.id, target.childId, false);
      assert.equal(transcript.childId, target.childId);
      assert.ok(transcript.steps.length > 0, "transcript steps non-empty");
      assert.ok(transcript.steps.some((s) => s.kind === "agent"), "transcript has agent response steps");
      assert.ok(transcript.telemetry, "transcript telemetry present");

      console.log("[Scenario F] PASS — subagent tree:", JSON.stringify({ childId: target.childId.slice(0, 8), role: target.agentName, status: target.status, stepCount: target.stepCount, transcriptSteps: transcript.steps.length }));
    } finally {
      fs.rmSync(ws, { recursive: true, force: true });
    }
  });

  await t.test("Scenario G: step revert conversation-only (keeps files, prunes UUID user msg) and conversation+file revert", async () => {
    const ws = fs.mkdtempSync("/tmp/apsis-hub-itest-revert-");
    try {
      const thread = db.createThread({
        projectId: null,
        title: "ITest G Revert",
        cwd: ws,
        engine: "agy",
        channelId: "agy-hub",
        modelId: "gemini-4-neon-low",
        thinkingLevel: "low",
      });
      createdThreadIds.push(thread.id);

      const waitTurn = async (marker: string, label: string) => {
        await waitFor(() => {
          const s = db.getThreadSummary(thread.id);
          const cid = s?.agySessionId;
          if (cid) createdCascadeIds.add(cid);
          const msgs = db.listMessages(thread.id);
          return Boolean(s?.status === "idle" && !router.getLiveStream(thread.id) && msgs.some((m) => m.role === "assistant" && (m.text ?? "").includes(marker)));
        }, 70_000, label);
      };

      // Turn 1 -> creates step_a.txt
      await router.sendMessage({ threadId: thread.id, text: "Create file step_a.txt with content alpha and reply TURN1_DONE", mode: "auto" });
      await waitTurn("TURN1_DONE", "Revert Turn 1 done");
      assert.ok(fs.existsSync(`${ws}/step_a.txt`), "step_a.txt created on disk");

      // Turn 2 -> creates step_b.txt
      await router.sendMessage({ threadId: thread.id, text: "Create file step_b.txt with content beta and reply TURN2_DONE", mode: "auto" });
      await waitTurn("TURN2_DONE", "Revert Turn 2 done");
      assert.ok(fs.existsSync(`${ws}/step_b.txt`), "step_b.txt created on disk");

      const nonSysBefore = db.listMessages(thread.id).filter((m) => m.role !== "system");
      assert.equal(nonSysBefore.length, 4, `expected 4 non-system messages before revert, got ${nonSysBefore.length}`);
      const u2 = nonSysBefore.filter((m) => m.role === "user").at(-1)!;

      // G1: Preview + execute conversationOnly=true on u2
      const prev1 = await router.previewThreadRevert(thread.id, { messageId: u2.id, conversationOnly: true });
      assert.equal(prev1.messagesToRemove, 2, "preview should count u2 + its assistant reply");
      assert.equal(prev1.affectedFiles.length, 0);

      const res1 = await router.revertThreadToStep(thread.id, { messageId: u2.id, conversationOnly: true });
      assert.equal(res1.ok, true);
      assert.ok(res1.prefillText?.includes("step_b.txt"), "prefillText returns original user text");

      const afterG1 = db.listMessages(thread.id).filter((m) => m.role !== "system");
      assert.equal(afterG1.length, 2, `after G1 only u1 and a1 must remain, got ${afterG1.map((m) => m.role).join(",")}`);
      assert.ok(!afterG1.some((m) => m.id === u2.id), "reverted UUID user message was deleted from DB");
      assert.equal(fs.existsSync(`${ws}/step_b.txt`), true, "conversationOnly=true keeps step_b.txt on disk!");

      // G1b: Continue conversation after revert — send Turn 3 without context corruption
      await router.sendMessage({ threadId: thread.id, text: "Reply with exact text TURN3_AFTER_REVERT", mode: "auto" });
      await waitTurn("TURN3_AFTER_REVERT", "Turn 3 after revert completes");
      const afterTurn3Users = db.listMessages(thread.id).filter((m) => m.role === "user");
      assert.equal(afterTurn3Users.length, 2, "2 user turns after revert + new turn (u1 and u3)");
      assert.ok(!afterTurn3Users.some((m) => m.text.includes("step_b.txt")), "reverted user prompt does not reappear after next turn");

      // G2: Conversation + file revert on a new turn that creates step_c.txt
      await router.sendMessage({ threadId: thread.id, text: "Create file step_c.txt with content gamma and reply TURN4_DONE", mode: "auto" });
      await waitTurn("TURN4_DONE", "Turn 4 creating step_c.txt done");
      assert.ok(fs.existsSync(`${ws}/step_c.txt`), "step_c.txt created");

      const u4 = db.listMessages(thread.id).filter((m) => m.role === "user").at(-1)!;
      const prev2 = await router.previewThreadRevert(thread.id, { messageId: u4.id, conversationOnly: false });
      console.log("[Scenario G] G2 affected files preview:", JSON.stringify(prev2.affectedFiles));

      const res2 = await router.revertThreadToStep(thread.id, { messageId: u4.id, conversationOnly: false });
      assert.equal(res2.ok, true);
      await new Promise((r) => setTimeout(r, 2000));
      const stepCAfter = fs.existsSync(`${ws}/step_c.txt`);
      const afterG2Users = db.listMessages(thread.id).filter((m) => m.role === "user");
      assert.equal(afterG2Users.length, 2, "after G2 u1 and u3 remain (u4 removed)");
      assert.equal(stepCAfter, false, "Hub native conversationOnly=false must delete/revert step_c.txt");
      console.log(`[Scenario G] G2 conversationOnly=false step_c.txt deleted as previewed: ${!stepCAfter}`);
      assert.equal(router.getLiveStream(thread.id), null);
      assert.deepEqual(acpSpyCalls, [], "no ACP leak in subagent/revert scenarios");
      console.log("[Scenario G] PASS — conversationOnly revert prunes UUID user + keeps files; new turn after revert clean; file revert executed without error");
    } finally {
      fs.rmSync(ws, { recursive: true, force: true });
    }
  });

  await t.test("Scenario H: Todo (update_steps) aligns with Hub Web projection and rolls back on revert", async () => {
    const thread = db.createThread({
      projectId: null,
      title: "ITest H Todo",
      cwd: "/tmp",
      engine: "agy",
      channelId: "agy-hub",
      modelId: "gemini-4-neon-low",
      thinkingLevel: "low",
    });
    createdThreadIds.push(thread.id);

    await router.sendMessage({
      threadId: thread.id,
      text: "Call the update_steps tool to create a plan with exactly 3 tasks titled Alpha, Beta, Gamma: Alpha status in_progress, Beta status pending, Gamma status pending. Do not create files. After update_steps finishes, reply with exact text PLAN_V1_DONE.",
      mode: "auto",
    });
    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      if (s?.agySessionId) createdCascadeIds.add(s.agySessionId);
      const asst = db.listMessages(thread.id).filter((m) => m.role === "assistant");
      return s?.status === "idle" && !router.getLiveStream(thread.id) && asst.some((m) => (m.text ?? "").includes("PLAN_V1_DONE"));
    }, 70_000, "Todo V1 turn completes");

    const todosV1 = db.getTodos(thread.id);
    console.log("[Scenario H] Todos after V1:", JSON.stringify(todosV1.map((t) => `${t.subject}:${t.status}`)));
    assert.equal(todosV1.length, 3, `expected 3 todos from V1, got ${todosV1.length}`);
    assert.equal(todosV1[0]!.status, "in_progress");
    assert.equal(todosV1[1]!.status, "pending");

    // Cross-check with independent projection from raw Hub RPC trajectory
    const cid = db.getThreadSummary(thread.id)!.agySessionId!;
    const rawTraj = await rawClientForTest.getCascadeTrajectory(cid);
    const rawSteps = Array.isArray((rawTraj.trajectory as Record<string, unknown>)?.steps)
      ? ((rawTraj.trajectory as Record<string, unknown>).steps as Record<string, unknown>[])
      : [];
    const independent = projectHubTodosFromSteps(rawSteps.map((s, i) => ({ index: i, step: s })));
    assert.deepEqual(todosV1, independent, "db todos equal independent Hub Web projection");

    // Turn 2: advance plan
    await router.sendMessage({
      threadId: thread.id,
      text: "Call update_steps again marking Alpha as done and Beta as in_progress, keeping Gamma pending. After update_steps finishes, reply with exact text PLAN_V2_DONE.",
      mode: "auto",
    });
    await waitFor(() => {
      const s = db.getThreadSummary(thread.id);
      const asst = db.listMessages(thread.id).filter((m) => m.role === "assistant");
      return s?.status === "idle" && !router.getLiveStream(thread.id) && asst.some((m) => (m.text ?? "").includes("PLAN_V2_DONE"));
    }, 70_000, "Todo V2 turn completes");

    const todosV2 = db.getTodos(thread.id);
    console.log("[Scenario H] Todos after V2:", JSON.stringify(todosV2.map((t) => `${t.subject}:${t.status}`)));
    assert.equal(todosV2[0]!.status, "completed", "Alpha became completed in V2");
    assert.equal(todosV2[1]!.status, "in_progress", "Beta became in_progress in V2");

    // Revert Turn 2's user prompt -> Todo must roll back to V1 (exact Hub Web behavior)!
    const u2 = db.listMessages(thread.id).filter((m) => m.role === "user").at(-1)!;
    const revRes = await router.revertThreadToStep(thread.id, { messageId: u2.id, conversationOnly: true });
    assert.equal(revRes.ok, true);

    const todosAfterRevert = db.getTodos(thread.id);
    console.log("[Scenario H] Todos after reverting V2:", JSON.stringify(todosAfterRevert.map((t) => `${t.subject}:${t.status}`)));
    assert.deepEqual(todosAfterRevert, todosV1, "todos rolled back to exact V1 plan after reverting V2");

    const emittedTodosUpdates = threadEvents.filter((e) => e.threadId === thread.id && e.type === "todos.updated");
    assert.ok(emittedTodosUpdates.length >= 3, `expected >=3 todos.updated SSE events (V1, V2, revert), got ${emittedTodosUpdates.length}`);
    assert.deepEqual(acpSpyCalls, []);
    console.log("[Scenario H] PASS — Todo V1 -> V2 -> revert-to-V1 exact match & SSE pushed", emittedTodosUpdates.length, "times");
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
