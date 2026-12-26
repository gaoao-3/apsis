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
  await mgr2.revertToMessage({
    threadId: thread.id,
    messageId: `${thread.id}:hub-a:1`,
    conversationOnly: true,
  }).catch(() => undefined);
  assert.equal(db.listArtifacts({ threadId: thread.id }).length, 1);
  // Thread preview should use [页面产物] rather than raw HTML or marker comment
  const preview = db.getThreadSummary(thread.id)?.latestAssistantPreview ?? "";
  assert.ok(!preview.includes("<!DOCTYPE html>"), `unexpected HTML in preview: ${preview}`);
  assert.ok(!preview.includes("<!--apsis-artifact:"), `unexpected raw marker in preview: ${preview}`);
});
