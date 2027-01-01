import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";

function makeStubBus(): DaemonEventBus {
  return {
    broadcastAll: () => undefined,
    broadcastThread: () => undefined,
  };
}
import { formatThreadMessagesAsMarkdown } from "../engines.ts";
import { AgyHubSessionManager, AGY_HUB_CHANNEL_ID } from "./AgyHubSessionManager.ts";
import { HubConnectClient } from "./HubConnectClient.ts";

interface RecordedRpc {
  readonly method: string;
  readonly body: Record<string, unknown>;
}

async function startMockHub(
  t: test.TestContext,
  handler: (
    method: string,
    body: Record<string, unknown>,
  ) => { status?: number; json?: unknown; stream?: unknown[] },
): Promise<{ client: HubConnectClient; recorded: RecordedRpc[] }> {
  const recorded: RecordedRpc[] = [];
  const server = http.createServer((req, res) => {
    const chunks: Buffer[] = [];
    req.on("data", (c: Buffer) => chunks.push(c));
    req.on("end", () => {
      if (req.url?.endsWith("/healthz")) {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ status: "ok" }));
        return;
      }
      const method = (req.url ?? "").split("/").pop() ?? "";
      if (req.headers["content-type"] === "application/connect+json") {
        const frames: Buffer[] = [];
        const rawStream = Buffer.concat(chunks);
        const body =
          rawStream.length > 5
            ? (JSON.parse(rawStream.subarray(5).toString("utf8")) as Record<string, unknown>)
            : {};
        const out = method === "StreamAgentStateUpdates" ? handler(method, body) : { stream: [] };
        for (const item of out.stream ?? []) {
          const payload = Buffer.from(JSON.stringify(item), "utf8");
          const hdr = Buffer.alloc(5);
          hdr[0] = 0x00;
          hdr.writeUInt32BE(payload.length, 1);
          frames.push(hdr, payload);
        }
        const endBuf = Buffer.alloc(7);
        endBuf[0] = 0x02;
        endBuf.writeUInt32BE(2, 1);
        endBuf.write("{}", 5, "utf8");
        frames.push(endBuf);
        res.writeHead(200, { "Content-Type": "application/connect+json" });
        res.end(Buffer.concat(frames));
        return;
      }
      const raw = Buffer.concat(chunks).toString("utf8");
      const body = raw ? (JSON.parse(raw) as Record<string, unknown>) : {};
      recorded.push({ method, body });
      const out = handler(method, body);
      res.writeHead(out.status ?? 200, { "Content-Type": "application/json" });
      res.end(JSON.stringify(out.json ?? {}));
    });
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");
  const client = new HubConnectClient({
    baseUrl: `http://127.0.0.1:${addr.port}`,
    csrfToken: "test-csrf",
    autoStart: false,
  });
  return { client, recorded };
}

function makeTempDb(t: test.TestContext): KeyCodeDatabase {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "agy-hub-m1-test-"));
  const db = new KeyCodeDatabase(path.join(dir, "test.db"));
  t.after(() => {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  });
  return db;
}

test("HubConnectClient Milestone 1 RPCs send exact Connect method & field names", async (t) => {
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "GetSlashCommands") return { json: { commands: [] } };
    if (method === "ForkConversation") return { json: { newCascadeId: "forked-cid-1" } };
    if (method === "ForceStopCascadeTree") return { json: {} };
    if (method === "ConvertTrajectoryToMarkdown") return { json: { markdown: "# Exported" } };
    if (method === "SearchConversations") return { json: { results: [] } };
    return { json: {} };
  });

  await client.getSlashCommands({
    cascadeConfig: { plannerConfig: { requestedModel: { model: "MODEL_PLACEHOLDER_M532" } } },
  });
  await client.forkConversation({
    sourceCascadeId: "src-1",
    forkAtStepIndex: 4,
    targetForkWorkspace: 1,
  });
  await client.forceStopCascadeTree("conv-tree-1");
  await client.convertTrajectoryToMarkdown("conv-md-1");
  await client.searchConversations({ query: "Pixel", limit: 15 });

  assert.deepEqual(
    recorded.map((r) => [r.method, r.body]),
    [
      [
        "GetSlashCommands",
        { cascadeConfig: { plannerConfig: { requestedModel: { model: "MODEL_PLACEHOLDER_M532" } } } },
      ],
      [
        "ForkConversation",
        { sourceCascadeId: "src-1", forkAtStepIndex: 4, targetForkWorkspace: 1 },
      ],
      ["ForceStopCascadeTree", { conversationId: "conv-tree-1" }],
      ["ConvertTrajectoryToMarkdown", { conversationId: "conv-md-1" }],
      ["SearchConversations", { query: "Pixel", limit: 15 }],
    ],
  );
});

test("AgyHubSessionManager refreshes 60-style slash commands and encodes slashCommand scope item on dispatch", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "GetCascadeModelConfigData") {
      return {
        json: {
          clientModelConfigs: [
            { label: "Gemini Neon (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M532" } },
          ],
        },
      };
    }
    if (method === "GetSlashCommands") {
      return {
        json: {
          commands: [
            {
              info: {
                name: "goal",
                type: "SLASH_COMMAND_TYPE_SYSTEM",
                modelFacingText: "Run until goal complete",
              },
              title: "goal",
              description: "Run until goal finished.",
            },
            {
              info: {
                name: "workers-development",
                type: "SLASH_COMMAND_TYPE_SKILL",
                modelFacingText: "<SKILL>workers-development</SKILL>",
                plugin: { name: "cloudflare", displayName: "Cloudflare" },
              },
              title: "workers-development",
              description: "Debug Cloudflare Workers locally.",
            },
          ],
        },
      };
    }
    if (method === "StartCascade") return { json: { cascadeId: "cid-slash" } };
    if (method === "SendUserCascadeMessage") return { json: {} };
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());

  const cmds = await mgr.refreshSlashCommands(true);
  assert.equal(cmds.length, 2);
  assert.deepEqual(cmds[0], { name: "goal", description: "Run until goal finished.", source: "agy" });
  assert.deepEqual(cmds[1], {
    name: "workers-development",
    description: "Debug Cloudflare Workers locally.",
    source: "plugin:cloudflare",
  });

  const proj = db.upsertProject({ name: "demo", rootPath: os.tmpdir() });
  const thread = db.createThread({
    projectId: proj.id,
    title: "Slash test",
    cwd: os.tmpdir(),
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.updateThread(thread.id, { agySessionId: "cid-slash" });

  await mgr.sendMessage({ threadId: thread.id, text: "/goal finish tests", mode: "auto" });
  const sendCall = recorded.find((r) => r.method === "SendUserCascadeMessage");
  assert.ok(sendCall);
  const items = sendCall.body.items as Array<Record<string, unknown>>;
  assert.equal(items.length, 2);
  const scopeItem = (items[0] as { item?: { slashCommand?: { info?: { name?: string } } } }).item;
  assert.equal(scopeItem?.slashCommand?.info?.name, "goal");
  assert.equal((items[1] as { text?: string }).text, " finish tests");
});

test("AgyHubSessionManager.abortThread uses ForceStopCascadeTree first and falls back to CancelCascadeInvocation", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  let failForceStop = false;
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "ForceStopCascadeTree" && failForceStop) {
      return { status: 501, json: { code: "unimplemented", message: "nope" } };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());
  const proj = db.upsertProject({ name: "demo", rootPath: os.tmpdir() });
  const thread = db.createThread({
    projectId: proj.id,
    title: "Stop test",
    cwd: os.tmpdir(),
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.updateThread(thread.id, { agySessionId: "cid-stop-1", status: "running" });

  // 1. Primary path: ForceStopCascadeTree succeeds without calling CancelCascadeInvocation
  await mgr.abortThread(thread.id);
  assert.deepEqual(
    recorded.map((r) => r.method),
    ["ForceStopCascadeTree"],
  );
  assert.equal(recorded[0]?.body.conversationId, "cid-stop-1");

  // 2. Fallback path: when ForceStopCascadeTree throws, falls back to CancelCascadeInvocation
  recorded.length = 0;
  failForceStop = true;
  await mgr.abortThread(thread.id);
  assert.deepEqual(
    recorded.map((r) => r.method),
    ["ForceStopCascadeTree", "CancelCascadeInvocation"],
  );
});

test("AgyHubSessionManager.forkHubSession handles full fork, partial step fork, and cross-worktree fallback", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "GetCascadeTrajectory") {
      return {
        json: {
          trajectory: {
            trajectoryId: "tr-1",
            status: "CASCADE_RUN_STATUS_IDLE",
            steps: [
              {
                type: "CORTEX_STEP_TYPE_USER_INPUT",
                status: "CORTEX_STEP_STATUS_DONE",
                userInput: { items: [{ text: "first prompt" }] },
              },
              {
                type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                status: "CORTEX_STEP_STATUS_DONE",
                plannerResponse: { response: "first reply" },
              },
              {
                type: "CORTEX_STEP_TYPE_USER_INPUT",
                status: "CORTEX_STEP_STATUS_DONE",
                userInput: { items: [{ text: "second prompt" }] },
              },
              {
                type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                status: "CORTEX_STEP_STATUS_DONE",
                plannerResponse: { response: "second reply" },
              },
            ],
          },
        },
      };
    }
    if (method === "ForkConversation") {
      return { json: { newCascadeId: "forked-cid-99" } };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());
  const cwd = os.tmpdir();
  const proj = db.upsertProject({ name: "demo", rootPath: cwd });
  const thread = db.createThread({
    projectId: proj.id,
    title: "Fork test",
    cwd,
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.updateThread(thread.id, { agySessionId: "cid-src-1" });

  // Cross-worktree fork returns null (must not bind new worktree to old workspace)
  const crossRes = await mgr.forkHubSession(thread.id, path.join(cwd, "other-wt"), null);
  assert.equal(crossRes, null);
  assert.equal(recorded.length, 0);

  // Full fork in same workspace passes the explicit last non-USER_INPUT step index (3)
  const fullRes = await mgr.forkHubSession(thread.id, cwd, null);
  assert.equal(fullRes, "forked-cid-99");
  const fullCall = recorded.find((r) => r.method === "ForkConversation");
  assert.deepEqual(fullCall?.body, {
    sourceCascadeId: "cid-src-1",
    forkAtStepIndex: 3,
    targetForkWorkspace: 1,
  });

  // Partial fork up to turn 1 assistant message (step 1)
  recorded.length = 0;
  const partialRes = await mgr.forkHubSession(thread.id, cwd, `${thread.id}:hub-a:1`);
  assert.equal(partialRes, "forked-cid-99");
  const partialCall = recorded.find((r) => r.method === "ForkConversation");
  assert.deepEqual(partialCall?.body, {
    sourceCascadeId: "cid-src-1",
    forkAtStepIndex: 1,
    targetForkWorkspace: 1,
  });

  // Partial fork at a USER_INPUT message returns null (Hub rejects unanswered user step forks)
  recorded.length = 0;
  const userForkRes = await mgr.forkHubSession(thread.id, cwd, `${thread.id}:hub-u:0`);
  assert.equal(userForkRes, null);
  assert.equal(recorded.filter((r) => r.method === "ForkConversation").length, 0);
});

test("AgyHubSessionManager.importHubSession hydrates history once and deduplicates on re-import", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  const cwd = os.tmpdir();
  const { client } = await startMockHub(t, (method) => {
    if (method === "GetConversationMetadata") {
      return {
        json: {
          metadata: {
            annotations: { title: "Historical Hub Chat" },
            workspaces: [{ workspaceFolderAbsoluteUri: `file://${cwd}` }],
          },
        },
      };
    }
    if (method === "GetCascadeTrajectory") {
      return {
        json: {
          trajectory: {
            trajectoryId: "tr-hist",
            status: "CASCADE_RUN_STATUS_IDLE",
            steps: [
              {
                type: "CORTEX_STEP_TYPE_USER_INPUT",
                status: "CORTEX_STEP_STATUS_DONE",
                userInput: { items: [{ text: "hello from history" }] },
              },
              {
                type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                status: "CORTEX_STEP_STATUS_DONE",
                plannerResponse: { response: "welcome back" },
              },
            ],
          },
        },
      };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());

  const first = await mgr.importHubSession("hist-cid-42");
  assert.equal(first.alreadyImported, false);
  assert.equal(first.thread.title, "Historical Hub Chat");
  assert.equal(first.thread.agySessionId, "hist-cid-42");
  assert.equal(first.importedMessages, 2);
  assert.equal(db.listMessages(first.thread.id).length, 2);

  const second = await mgr.importHubSession("hist-cid-42");
  assert.equal(second.alreadyImported, true);
  assert.equal(second.thread.id, first.thread.id);
});

test("AgyHubSessionManager.importHubSession rejects deleted ghost cascade without creating empty thread", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  const { client } = await startMockHub(t, () => ({
    status: 404,
    json: { code: "not_found", message: "trajectory not found" },
  }));
  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());

  await assert.rejects(mgr.importHubSession("ghost-cid-404"), /不存在/);
  assert.equal(db.listThreadSummaries(true).length, 0);
});

test("AgyHubSessionManager.hydrateForkedHubThread never steals source clientMessageId PKs and avoids duplicate messages", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  const sharedCmid = "src-user-cmid-1111";
  const { client } = await startMockHub(t, (method) => {
    if (method === "GetCascadeTrajectory") {
      return {
        json: {
          trajectory: {
            trajectoryId: "tr-forked",
            status: "CASCADE_RUN_STATUS_IDLE",
            steps: [
              {
                type: "CORTEX_STEP_TYPE_USER_INPUT",
                status: "CORTEX_STEP_STATUS_DONE",
                userInput: { items: [{ text: "hello fork" }], clientMessageId: sharedCmid },
              },
              {
                type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                status: "CORTEX_STEP_STATUS_DONE",
                plannerResponse: { response: "forked answer" },
              },
            ],
          },
        },
      };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());
  const cwd = os.tmpdir();
  const proj = db.upsertProject({ name: "demo", rootPath: cwd });
  const srcThread = db.createThread({
    projectId: proj.id,
    title: "Source",
    cwd,
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.appendMessage({
    id: sharedCmid,
    threadId: srcThread.id,
    role: "user",
    text: "hello fork",
    thinking: null,
    toolCalls: [],
    attachments: [],
    usage: null,
    createdAt: new Date().toISOString(),
  });

  const forkThreadRec = db.createThread({
    projectId: proj.id,
    title: "Source (分叉)",
    cwd,
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.updateThread(forkThreadRec.id, { agySessionId: "cid-forked-new" });

  const count = await mgr.hydrateForkedHubThread(forkThreadRec.id, "cid-forked-new");
  assert.equal(count, 2);

  // Source thread must STILL own its original message!
  const srcMsgs = db.listMessages(srcThread.id);
  assert.equal(srcMsgs.length, 1);
  assert.equal(srcMsgs[0]?.id, sharedCmid);

  // Forked thread has exactly 2 non-duplicate messages with scoped Hub IDs and stripped usage
  const forkMsgs = db.listMessages(forkThreadRec.id);
  assert.equal(forkMsgs.length, 2);
  assert.equal(forkMsgs[0]?.id, `${forkThreadRec.id}:hub-u:0`);
  assert.equal(forkMsgs[1]?.usage, null);

  // Even after the source thread is deleted, re-projecting the forked thread must keep the scoped user ID
  const forkedWithParent = db.createThread({
    projectId: proj.id,
    title: "Source (分叉 2)",
    cwd,
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
    parentThreadId: srcThread.id,
  });
  db.updateThread(forkedWithParent.id, { agySessionId: "cid-forked-new" });
  await mgr.hydrateForkedHubThread(forkedWithParent.id, "cid-forked-new");
  db.deleteThread(srcThread.id);
  const pred = (mgr as unknown as {
    projectTurnsForThread: (r: unknown, tid: string) => { settledMessages: Array<{ id: string; role: string }> };
  }).projectTurnsForThread;
  const subMap = (mgr as unknown as { subscriptions: Map<string, { reducer: unknown }> }).subscriptions;
  const reProj = pred.call(mgr, subMap.get("cid-forked-new")!.reducer, forkedWithParent.id);
  assert.equal(reProj.settledMessages.find((m) => m.role === "user")?.id, `${forkedWithParent.id}:hub-u:0`);
});

test("AgyHubSessionManager.forkHubSession respects multi-segment hubStepEndIndex and falls back on trailing USER_INPUT", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  let steps: Array<Record<string, unknown>> = [
    { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { items: [{ text: "do task" }] } },
    { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "Step 1 progress" } },
    { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "Final answer" } },
  ];
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "GetCascadeTrajectory") {
      return { json: { trajectory: { trajectoryId: "tr-multi", status: "CASCADE_RUN_STATUS_IDLE", steps } } };
    }
    if (method === "ForkConversation") return { json: { newCascadeId: "forked-multi-1" } };
    return { json: {} };
  });
  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());
  const cwd = os.tmpdir();
  const thread = db.createThread({
    projectId: null,
    title: "Multi-seg fork",
    cwd,
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.updateThread(thread.id, { agySessionId: "cid-multi-src" });

  // Truncate at first assistant segment (index 1) -> must fork at step 1, NOT swallow final segment at step 2
  const segRes = await mgr.forkHubSession(thread.id, cwd, `${thread.id}:hub-a:1`);
  assert.equal(segRes, "forked-multi-1");
  assert.equal(recorded.find((r) => r.method === "ForkConversation")?.body.forkAtStepIndex, 1);

  // Full fork when trailing step is an unanswered USER_INPUT -> must return null to fall back cleanly
  recorded.length = 0;
  steps = [
    ...steps,
    { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { items: [{ text: "unanswered tail" }] } },
  ];
  const tailUserRes = await mgr.forkHubSession(thread.id, cwd, null);
  assert.equal(tailUserRes, null);
  assert.equal(recorded.filter((r) => r.method === "ForkConversation").length, 0);
});

test("AgyHubSessionManager side-chat persists locally, ignores cascade from sidebar sync, avoids follow-up flicker, and cleans up failures", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  let failSend = false;
  let trajectoryById: Record<string, Record<string, unknown>> = {};
  const deletedIds: string[] = [];
  const { client } = await startMockHub(t, (method, body) => {
    if (method === "Health" || method === "GetServerConfiguration") return { json: {} };
    if (method === "GetAllCascadeTrajectories") return { json: { trajectorySummaries: {} } };
    if (method === "StartCascade") return { json: {} };
    if (method === "UpdateConversationAnnotations") {
      return { status: 500, json: { message: "unknown annotation field" } };
    }
    if (method === "SendUserCascadeMessage") {
      if (failSend) return { status: 500, json: { message: "boom" } };
      return { json: {} };
    }
    if (method === "GetCascadeTrajectory") {
      const cid = String(body.cascadeId ?? "");
      return { json: trajectoryById[cid] ?? { status: "CASCADE_RUN_STATUS_RUNNING", trajectory: { steps: [] } } };
    }
    if (method === "DeleteCascadeTrajectory") {
      deletedIds.push(String(body.cascadeId ?? ""));
      return { json: {} };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());
  const thread = db.createThread({
    projectId: null,
    title: "Side chat parent",
    cwd: os.tmpdir(),
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });
  db.updateThread(thread.id, { agySessionId: "cid-parent-sc" });

  // 1. Creation succeeds even when Hub rejects custom annotations, and ignores sideId from sidebar sync
  const created = await mgr.createHubSideQuestion(thread.id, "解释锁顺序");
  assert.equal(db.isHubCascadeIgnored(created.sideId), true);
  assert.equal(db.listHubSideQuestions(thread.id).length, 1);

  // 2. Listing still finds the side chat via local SQLite even with empty Hub annotations
  trajectoryById[created.sideId] = {
    status: "CASCADE_RUN_STATUS_IDLE",
    trajectory: {
      steps: [
        { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { items: [{ text: "解释锁顺序" }] } },
        { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "按固定顺序加锁。" } },
        // Terminal empty assistant step must be skipped instead of hanging on "思考中…"
        { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "" } },
      ],
    },
  };
  const listed = await mgr.listHubSideQuestions(thread.id);
  assert.equal(listed.items.length, 1);
  assert.equal(listed.items[0]?.messages.length, 2);
  assert.equal(listed.items[0]?.status, "idle");

  // 3. Follow-up optimistically keeps the user prompt when Hub trajectory lags behind
  const sent = await mgr.sendHubSideQuestionMessage(thread.id, created.sideId, "还有别的办法吗？");
  assert.equal(sent.status, "running");
  assert.equal(sent.messages[sent.messages.length - 1]?.role, "user");
  assert.equal(sent.messages[sent.messages.length - 1]?.text, "还有别的办法吗？");

  // 4. Error steps surface error status & message
  trajectoryById[created.sideId] = {
    status: "CASCADE_RUN_STATUS_IDLE",
    trajectory: {
      steps: [
        { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { items: [{ text: "q" }] } },
        { type: "CORTEX_STEP_TYPE_ERROR", status: "CORTEX_STEP_STATUS_ERROR", errorMessage: { userErrorMessage: "配额不足" } },
      ],
    },
  };
  const detail = await mgr.getHubSideQuestionDetail(thread.id, created.sideId);
  assert.equal(detail.status, "error");
  assert.equal(detail.messages[1]?.text, "配额不足");

  // 5. Delete cleans local mapping while keeping cascade ignored
  await mgr.deleteHubSideQuestion(thread.id, created.sideId);
  assert.equal(db.listHubSideQuestions(thread.id).length, 0);
  assert.equal(db.isHubCascadeIgnored(created.sideId), true);
  assert.ok(deletedIds.includes(created.sideId));

  // 6. Failed create rolls back local record and deletes orphan cascade
  failSend = true;
  await assert.rejects(() => mgr.createHubSideQuestion(thread.id, "会失败的问题"), /boom/);
  assert.equal(db.listHubSideQuestions(thread.id).length, 0);
  assert.equal(deletedIds.length, 2);
});

test("formatThreadMessagesAsMarkdown formats local fallback with metadata, thinking, and tools", () => {
  const md = formatThreadMessagesAsMarkdown(
    {
      title: "Demo Chat",
      cwd: "/tmp/demo",
      modelId: "gemini-4-neon",
      engine: "agy",
      createdAt: "2026-12-26T00:00:00Z",
    },
    [
      {
        id: "m1",
        threadId: "t1",
        role: "user",
        text: "Fix build",
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: "2026-12-26T00:00:01Z",
      },
      {
        id: "m2",
        threadId: "t1",
        role: "assistant",
        text: "Build is fixed.",
        thinking: "Checked gradle logs",
        toolCalls: [
          {
            toolCallId: "tc1",
            toolName: "run_command",
            argsSummary: "pnpm test",
            argsJson: "{}",
            status: "completed",
            resultText: "ok",
            durationMs: 120,
          },
        ],
        attachments: [],
        usage: null,
        createdAt: "2026-12-26T00:00:02Z",
      },
    ],
  );
  assert.match(md, /^# Demo Chat/m);
  assert.match(md, /## 用户/);
  assert.match(md, /Fix build/);
  assert.match(md, /## 助手/);
  assert.match(md, /Checked gradle logs/);
  assert.match(md, /`run_command — pnpm test` \(completed\)/);
  assert.match(md, /Build is fixed\./);
});

test("AgyHubSessionManager injects Apsis artifact context once and extracts inline artifacts without duplicating on replay", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  let sendCount = 0;
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "SendUserCascadeMessage") {
      sendCount += 1;
      return { json: {} };
    }
    if (method === "StreamAgentStateUpdates") {
      if (sendCount === 0) return { stream: [] };
      return {
        stream: [
          {
            update: {
              trajectoryId: "traj-art",
              status: "CASCADE_RUN_STATUS_IDLE",
              fullyIdle: true,
              mainTrajectoryUpdate: {
                stepsUpdate: {
                  indices: [0, 1],
                  steps: [
                    {
                      type: "CORTEX_STEP_TYPE_USER_INPUT",
                      status: "CORTEX_STEP_STATUS_DONE",
                      userInput: {
                        items: [{ text: "<apsis-context>\nrules\n</apsis-context>\n\n帮我做个看板" }],
                      },
                    },
                    {
                      type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                      status: "CORTEX_STEP_STATUS_DONE",
                      plannerResponse: {
                        response: [
                          "好的：",
                          '```apsis-artifact title="Hub 看板" kind="html" note="v1"',
                          "<!DOCTYPE html><html><body><h1>Hub Board</h1></body></html>",
                          "```",
                        ].join("\n"),
                      },
                    },
                  ],
                },
              },
            },
          },
        ],
      };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());

  const proj = db.upsertProject({ name: "demo", rootPath: os.tmpdir() });
  const thread = db.createThread({
    projectId: proj.id,
    title: "Hub Artifact Test",
    cwd: os.tmpdir(),
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });

  await mgr.sendMessage({ threadId: thread.id, text: "帮我做个看板", mode: "auto" });
  const firstSend = recorded.filter((r) => r.method === "SendUserCascadeMessage")[0];
  assert.ok(firstSend);
  const firstText = String(((firstSend.body.items as Array<Record<string, unknown>>)[0] as { text?: string }).text ?? "");
  assert.ok(firstText.includes("<apsis-context>"));
  assert.ok(firstText.includes("apsis-artifact"));
  assert.ok(firstText.includes("帮我做个看板"));

  // Second message on same cascade should NOT re-inject <apsis-context>
  await mgr.sendMessage({ threadId: thread.id, text: "再加一个筛选器", mode: "auto" });
  const secondSend = recorded.filter((r) => r.method === "SendUserCascadeMessage")[1];
  assert.ok(secondSend);
  const secondText = String(((secondSend.body.items as Array<Record<string, unknown>>)[0] as { text?: string }).text ?? "");
  assert.ok(!secondText.includes("<apsis-context>"));
  assert.equal(secondText, "再加一个筛选器");

  // Wait for stream reconciliation (after initial empty stream's 800ms backoff) to persist extracted artifact & stripped user message
  let artifacts = db.listArtifacts({ threadId: thread.id });
  for (let i = 0; i < 80 && artifacts.length === 0; i += 1) {
    await new Promise((r) => setTimeout(r, 25));
    artifacts = db.listArtifacts({ threadId: thread.id });
  }
  assert.equal(artifacts.length, 1);
  assert.equal(artifacts[0]!.title, "Hub 看板");

  const msgs = db.listMessages(thread.id);
  const projectedUser = msgs.find((m) => m.id.endsWith(":hub-u:0"));
  assert.equal(projectedUser?.text, "帮我做个看板");
  const projectedAssistant = msgs.find((m) => m.id.endsWith(":hub-a:1"));
  assert.equal(projectedAssistant?.text, `好的：\n<!--apsis-artifact: ${artifacts[0]!.id}-->`);

  // Also test replay after restart via importHubSession/re-sync (new manager instance against same DB) -> no duplicate artifact created
  mgr.shutdown();
  const mgr2 = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr2.shutdown());
  const cascadeId = db.getThreadSummary(thread.id)?.agySessionId ?? "";
  assert.ok(cascadeId);
  await mgr2.revertToMessage(thread.id, {
    messageId: `${thread.id}:hub-a:1`,
    conversationOnly: true,
  }).catch(() => undefined);
  assert.equal(db.listArtifacts({ threadId: thread.id }).length, 1);
  // Thread preview should use [页面产物] rather than raw HTML or marker comment
  const preview = db.getThreadSummary(thread.id)?.latestAssistantPreview ?? "";
  assert.ok(!preview.includes("<!DOCTYPE html>"), `unexpected HTML in preview: ${preview}`);
  assert.ok(!preview.includes("<!--apsis-artifact:"), `unexpected raw marker in preview: ${preview}`);
});

test("AgyHubSessionManager maps multi-question ask_question to form, clears desktop-resolved cards, and fixes chapters/snapshots", async (t) => {
  const db = makeTempDb(t);
  const bus = makeStubBus();
  let releaseSecondPass = false;
  let capturedChapterRanges: unknown = null;
  let sentClientMsgId = "";

  const { client, recorded } = await startMockHub(t, (method, body) => {
    if (method === "SendUserCascadeMessage") {
      if (typeof body.clientMessageId === "string") sentClientMsgId = body.clientMessageId;
      return { json: {} };
    }
    if (method === "GetCascadeModelConfigData") {
      return {
        json: {
          clientModelConfigs: [
            { label: "Gemini Neon (Medium)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M533" } },
          ],
        },
      };
    }
    if (method === "GetChapterTitles") {
      capturedChapterRanges = body.ranges;
      return { json: { titles: ["首轮排查", "二轮回归"] } };
    }
    if (method === "GetArtifactSnapshots") {
      return {
        json: {
          artifactSnapshots: [
            {
              artifactName: "report.md",
              artifactAbsoluteUri: "file:///tmp/report.md",
              lastEdited: "2026-12-29T10:00:00Z",
            },
          ],
        },
      };
    }
    if (method === "StreamAgentStateUpdates") {
      if (!sentClientMsgId) return { stream: [] };
      if (!releaseSecondPass) {
        return {
          stream: [
            {
              update: {
                trajectoryId: "traj-ask-1",
                status: "CASCADE_RUN_STATUS_RUNNING",
                fullyIdle: true,
                mainTrajectoryUpdate: {
                  stepsUpdate: {
                    totalLength: 2,
                    indices: [0, 1],
                    steps: [
                      {
                        type: "CORTEX_STEP_TYPE_USER_INPUT",
                        status: "CORTEX_STEP_STATUS_DONE",
                        metadata: { createdAt: "2026-12-29T10:00:00Z" },
                        userInput: {
                          userResponse: "帮我配置",
                          ...(sentClientMsgId ? { clientMessageId: sentClientMsgId } : {}),
                        },
                      },
                      {
                        type: "CORTEX_STEP_TYPE_ASK_QUESTION",
                        status: "CORTEX_STEP_STATUS_WAITING",
                        metadata: { createdAt: "2026-12-29T10:00:01Z" },
                        requestedInteraction: {
                          askQuestion: {
                            questions: [
                              {
                                question: "选哪个主题？",
                                isMultiSelect: false,
                                options: [
                                  { id: "opt_a", text: "浅色" },
                                  { id: "opt_b", text: "深色" },
                                ],
                              },
                              {
                                question: "开启哪些功能？",
                                isMultiSelect: true,
                                options: [
                                  { id: "feat_1", text: "推送" },
                                  { id: "feat_2", text: "语音" },
                                ],
                              },
                            ],
                          },
                        },
                      },
                    ],
                  },
                },
              },
            },
          ],
        };
      }
      // Second pass simulates desktop answering the pending interaction + adding turn 2 (step index 4)
      return {
        stream: [
          {
            update: {
              trajectoryId: "traj-ask-1",
              status: "CASCADE_RUN_STATUS_IDLE",
              fullyIdle: true,
              mainTrajectoryUpdate: {
                stepsUpdate: {
                  totalLength: 6,
                  indices: [1, 2, 3, 4, 5],
                  steps: [
                    {
                      type: "CORTEX_STEP_TYPE_ASK_QUESTION",
                      status: "CORTEX_STEP_STATUS_DONE",
                      metadata: { createdAt: "2026-12-29T10:00:01Z" },
                      askQuestion: { questions: [] },
                    },
                    {
                      type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                      status: "CORTEX_STEP_STATUS_DONE",
                      metadata: { createdAt: "2026-12-29T10:00:02Z" },
                      plannerResponse: { response: "首轮完成" },
                    },
                    {
                      type: "CORTEX_STEP_TYPE_RUN_COMMAND",
                      status: "CORTEX_STEP_STATUS_DONE",
                      metadata: { createdAt: "2026-12-29T10:00:03Z" },
                      runCommand: { commandLine: "echo ok", exitCode: 0 },
                    },
                    {
                      type: "CORTEX_STEP_TYPE_USER_INPUT",
                      status: "CORTEX_STEP_STATUS_DONE",
                      metadata: { createdAt: "2026-12-29T10:00:10Z" },
                      userInput: { userResponse: "再跑测试" },
                    },
                    {
                      type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                      status: "CORTEX_STEP_STATUS_DONE",
                      metadata: { createdAt: "2026-12-29T10:00:12Z" },
                      plannerResponse: { response: "全部通过" },
                    },
                  ],
                },
              },
            },
          },
        ],
      };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());

  const proj = db.upsertProject({ name: "demo", rootPath: os.tmpdir() });
  const thread = db.createThread({
    projectId: proj.id,
    title: "Ask Form & Hub Fixes",
    cwd: os.tmpdir(),
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });

  await mgr.sendMessage({ threadId: thread.id, text: "帮我配置", mode: "auto" });

  let pending = db.getLatestPendingRequest(thread.id);
  for (let i = 0; i < 60 && !pending; i += 1) {
    await new Promise((r) => setTimeout(r, 25));
    pending = db.getLatestPendingRequest(thread.id);
  }
  assert.ok(pending, "multi-question ask_question should produce PendingUiRequest");
  assert.equal(pending!.method, "form");
  assert.equal(pending!.fields?.length, 2);
  assert.equal(pending!.fields?.[0]?.kind, "single");
  assert.equal(pending!.fields?.[1]?.kind, "multi");
  assert.equal(pending!.fields?.[1]?.allowOther, true);

  // Submit atomic form response with both selected option id + custom write-in on Q2
  const handled = mgr.respondUiRequest(thread.id, pending!.id, {
    value: JSON.stringify({ q0: "opt_b", q1: ["feat_1", "自动重试"] }),
  });
  assert.equal(handled, true);

  for (let i = 0; i < 40 && !recorded.some((r) => r.method === "HandleCascadeUserInteraction"); i += 1) {
    await new Promise((r) => setTimeout(r, 20));
  }
  const interactionCall = recorded.find((r) => r.method === "HandleCascadeUserInteraction");
  assert.ok(interactionCall, "HandleCascadeUserInteraction must be sent");
  const aqResp = (interactionCall!.body.interaction as Record<string, unknown>).askQuestion as {
    responses: Array<{ selectedOptionIds: string[]; writeInResponse?: string; skipped: boolean }>;
    cancelled: boolean;
  };
  assert.equal(aqResp.cancelled, false);
  assert.equal(aqResp.responses.length, 2);
  assert.deepEqual(aqResp.responses[0]!.selectedOptionIds, ["opt_b"]);
  assert.deepEqual(aqResp.responses[1]!.selectedOptionIds, ["feat_1"]);
  assert.equal(aqResp.responses[1]!.writeInResponse, "自动重试");

  // Re-insert a stale pending request in DB and release pass 2 (desktop-resolved DONE) to auto-clear it
  db.savePendingRequest(pending!);
  releaseSecondPass = true;
  for (let i = 0; i < 80 && db.getLatestPendingRequest(thread.id) !== null; i += 1) {
    await new Promise((r) => setTimeout(r, 25));
  }
  assert.equal(db.getLatestPendingRequest(thread.id), null, "resolved interaction must auto-clear even when interactionMeta existed");

  // Verify getHubChapterTitles sends real Hub step ranges [0,4) and [4,6) instead of DB message indices
  const chapters = await mgr.getHubChapterTitles(thread.id);
  assert.equal(chapters.hubConnected, true);
  assert.equal(chapters.chapters.length, 2);
  assert.equal(chapters.chapters[0]!.title, "首轮排查");
  assert.equal(chapters.chapters[1]!.title, "二轮回归");
  assert.deepEqual(capturedChapterRanges, [
    { startStepIndex: 0, endStepIndex: 4 },
    { startStepIndex: 4, endStepIndex: 6 },
  ]);

  // Verify getHubArtifactSnapshots parses Hub's real artifactName / artifactAbsoluteUri / lastEdited fields
  const snaps = await mgr.getHubArtifactSnapshots(thread.id);
  assert.equal(snaps.hubConnected, true);
  assert.equal(snaps.snapshots.length, 1);
  assert.equal(snaps.snapshots[0]!.name, "report.md");
  assert.equal(snaps.snapshots[0]!.uri, "file:///tmp/report.md");
  assert.equal(snaps.snapshots[0]!.updatedAt, "2026-12-29T10:00:00Z");
});

test("AgyHubSessionManager never emits a liveStream activeMessageId that collides with a persisted hub-a message on Swarm wakeup or user send", async (t) => {
  const db = makeTempDb(t);
  const emittedEvents: Array<{ threadId: string; type: string; payload: Record<string, unknown> }> = [];
  const bus: DaemonEventBus = {
    broadcastAll: () => undefined,
    broadcastThread: (threadId, event) => {
      emittedEvents.push({
        threadId,
        type: event.type,
        payload: (event.payload ?? {}) as Record<string, unknown>,
      });
    },
  };

  let streamPhase = 0;
  let capturedFirstClientMsgId = "";
  let capturedSecondClientMsgId = "";
  const { client } = await startMockHub(t, (method, body) => {
    if (method === "GetCascadeModelConfigData") {
      return {
        json: {
          clientModelConfigs: [
            { label: "Gemini Neon (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M532" } },
          ],
        },
      };
    }
    if (method === "StartCascade") return { json: { cascadeId: "cid-dup-guard" } };
    if (method === "SendUserCascadeMessage") {
      const cmid = typeof body.clientMessageId === "string" ? body.clientMessageId : "";
      if (!capturedFirstClientMsgId) {
        capturedFirstClientMsgId = cmid;
      } else {
        capturedSecondClientMsgId = cmid;
        streamPhase = 1;
      }
      return { json: {} };
    }
    if (method === "StreamAgentStateUpdates") {
      if (streamPhase === 0) {
        return {
          stream: [
            {
              update: {
                conversationId: "cid-dup-guard",
                trajectoryId: "traj-dup-guard",
                status: "CASCADE_RUN_STATUS_IDLE",
                fullyIdle: true,
                mainTrajectoryUpdate: {
                  stepsUpdate: {
                    totalLength: 2,
                    indices: [0, 1],
                    steps: [
                      {
                        type: "CORTEX_STEP_TYPE_USER_INPUT",
                        status: "CORTEX_STEP_STATUS_DONE",
                        metadata: { createdAt: "2027-01-01T15:24:00.000Z" },
                        userInput: { userResponse: "先看状态", clientMessageId: capturedFirstClientMsgId },
                      },
                      {
                        type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                        status: "CORTEX_STEP_STATUS_DONE",
                        metadata: { createdAt: "2027-01-01T15:24:05.000Z" },
                        plannerResponse: { response: "第一轮已完成" },
                      },
                    ],
                  },
                },
              },
            },
          ],
        };
      }
      if (streamPhase === 1) {
        // Frame 1: Hub flips RUNNING BEFORE appending the new USER_INPUT step (exact trigger of Android crash!)
        // Frame 2: Hub then appends USER_INPUT + new PLANNER_RESPONSE at step 3
        streamPhase = 2;
        return {
          stream: [
            {
              update: {
                conversationId: "cid-dup-guard",
                trajectoryId: "traj-dup-guard",
                status: "CASCADE_RUN_STATUS_RUNNING",
                fullyIdle: false,
                mainTrajectoryUpdate: {
                  stepsUpdate: {
                    totalLength: 2,
                    indices: [0, 1],
                    steps: [
                      {
                        type: "CORTEX_STEP_TYPE_USER_INPUT",
                        status: "CORTEX_STEP_STATUS_DONE",
                        metadata: { createdAt: "2027-01-01T15:24:00.000Z" },
                        userInput: { userResponse: "先看状态", clientMessageId: capturedFirstClientMsgId },
                      },
                      {
                        type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                        status: "CORTEX_STEP_STATUS_DONE",
                        metadata: { createdAt: "2027-01-01T15:24:05.000Z" },
                        plannerResponse: { response: "第一轮已完成" },
                      },
                    ],
                  },
                },
              },
            },
            {
              update: {
                conversationId: "cid-dup-guard",
                trajectoryId: "traj-dup-guard",
                status: "CASCADE_RUN_STATUS_RUNNING",
                fullyIdle: false,
                mainTrajectoryUpdate: {
                  stepsUpdate: {
                    totalLength: 4,
                    indices: [2, 3],
                    steps: [
                      {
                        type: "CORTEX_STEP_TYPE_USER_INPUT",
                        status: "CORTEX_STEP_STATUS_DONE",
                        metadata: { createdAt: "2027-01-01T15:24:59.000Z" },
                        userInput: { userResponse: "继续修", clientMessageId: capturedSecondClientMsgId },
                      },
                      {
                        type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                        status: "CORTEX_STEP_STATUS_RUNNING",
                        metadata: { createdAt: "2027-01-01T15:25:00.000Z" },
                        plannerResponse: { response: "正在修复" },
                      },
                    ],
                  },
                },
              },
            },
          ],
        };
      }
      return { stream: [] };
    }
    return { json: {} };
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, { client, enableSummarySync: false });
  t.after(() => mgr.shutdown());

  const proj = db.upsertProject({ name: "dup-guard", rootPath: os.tmpdir() });
  const thread = db.createThread({
    projectId: proj.id,
    title: "Swarm Dup Key Guard",
    cwd: os.tmpdir(),
    engine: "agy",
    channelId: AGY_HUB_CHANNEL_ID,
  });

  // Turn 1 settles at IDLE -> persists `${thread.id}:hub-a:1` into SQLite
  await mgr.sendMessage({ threadId: thread.id, text: "先看状态", mode: "auto" });
  const settledAssistantId = `${thread.id}:hub-a:1`;
  for (let i = 0; i < 60 && db.getMessageById(thread.id, settledAssistantId) === null; i += 1) {
    await new Promise((r) => setTimeout(r, 20));
  }
  assert.ok(db.getMessageById(thread.id, settledAssistantId), "turn 1 assistant must be persisted in SQLite");

  // User sends follow-up message -> Hub flips RUNNING before USER_INPUT step arrives
  await mgr.sendMessage({ threadId: thread.id, text: "继续修", mode: "auto" });

  // Wait for phase 1 (pre-USER_INPUT RUNNING) & phase 2 (new PLANNER_RESPONSE at step 3) to reconcile
  for (let i = 0; i < 80; i += 1) {
    const live = mgr.getLiveStream(thread.id);
    if (live?.activeMessageId === `${thread.id}:hub-a:3`) break;
    await new Promise((r) => setTimeout(r, 25));
  }

  // Assert NO emitted stream.delta EVER carried the already-persisted `${thread.id}:hub-a:1`!
  const streamDeltas = emittedEvents
    .filter((e) => e.threadId === thread.id && e.type === "stream.delta")
    .map((e) => (e.payload.liveStream as { activeMessageId?: string } | null)?.activeMessageId ?? null);
  assert.equal(
    streamDeltas.includes(settledAssistantId),
    false,
    `stream.delta must never re-emit persisted ${settledAssistantId}, got: ${JSON.stringify(streamDeltas)}`,
  );
  const currentLive = mgr.getLiveStream(thread.id);
  assert.equal(currentLive?.activeMessageId, `${thread.id}:hub-a:3`);
});
