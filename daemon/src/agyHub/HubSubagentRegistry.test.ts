import assert from "node:assert/strict";
import test from "node:test";
import { HubConnectClient } from "./HubConnectClient.ts";
import { HubModelTranslator } from "./HubModelTranslator.ts";
import { HubTrajectoryReducer, mapStepToToolCall } from "./HubTrajectoryReducer.ts";
import { HubSubagentRegistry } from "./HubSubagentRegistry.ts";

const ROOT = "11111111-1111-1111-1111-111111111111";
const CHILD_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
const CHILD_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
const GRAND_C = "cccccccc-cccc-cccc-cccc-cccccccccccc";

function makeFakeClient(): HubConnectClient {
  // Return non-connecting baseUrl so even accidental stream attempts fail fast and stay inert.
  return new HubConnectClient({ baseUrl: "http://127.0.0.1:1", csrfToken: "x", autoStart: false });
}

test("mapStepToToolCall maps INVOKE_SUBAGENT with real child conversationIds and role labels", () => {
  const tc = mapStepToToolCall(10, {
    type: "CORTEX_STEP_TYPE_INVOKE_SUBAGENT",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { id: "call_abc", name: "invoke_subagent", argumentsJson: "{\"Prompt\":\"fallback\"}" } },
    invokeSubagent: {
      subagents: [
        { role: "File and Math Worker", typeName: "self", initialPrompt: "Create b.txt and compute 123+456" },
        { role: "Reviewer", typeName: "self", initialPrompt: "Review b.txt" },
      ],
      results: [{ conversationId: CHILD_A }, { conversationId: CHILD_B }],
    },
  });
  assert.ok(tc);
  assert.equal(tc!.toolName, "invoke_subagent");
  assert.equal(tc!.toolCallId, "call_abc");
  assert.equal(tc!.taskKind, "subagent");
  assert.equal(tc!.taskId, CHILD_A);
  assert.deepEqual(tc!.subagentIds, [CHILD_A, CHILD_B]);
  assert.equal(tc!.taskAction, "invoke");
  assert.match(tc!.taskLabel ?? "", /File and Math Worker/);
});

test("HubSubagentRegistry builds nested depth=1/2 tree and completes child on agent_message reply", async () => {
  const rootReducer = new HubTrajectoryReducer();
  rootReducer.loadTrajectory({
    status: "CASCADE_RUN_STATUS_RUNNING",
    steps: [
      { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { userResponse: "delegate" }, metadata: { createdAt: "2026-12-25T11:00:00Z" } },
      {
        type: "CORTEX_STEP_TYPE_INVOKE_SUBAGENT",
        status: "CORTEX_STEP_STATUS_DONE",
        invokeSubagent: {
          subagents: [{ role: "Worker A", initialPrompt: "do task A" }],
          results: [{ conversationId: CHILD_A }],
        },
      },
      // While child still running, parent replies mid-status and goes idle briefly (no reply yet).
      { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "Delegated; waiting." } },
    ],
  });

  const reg = new HubSubagentRegistry(ROOT, makeFakeClient());
  reg._testInjectChild({ childId: CHILD_A, role: "Worker A", initialPrompt: "do task A", status: "CASCADE_RUN_STATUS_RUNNING", steps: [{ type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_RUNNING", plannerResponse: {} }] });
  // Grandchild C spawned by child A:
  reg._testInjectChild({ childId: GRAND_C, parentConversationId: CHILD_A, depth: 2, role: "Grandchild C", initialPrompt: "nested task", status: "CASCADE_RUN_STATUS_COMPLETED" });

  reg.observeRoot(rootReducer);
  // observeRoot would discover CHILD_A from rootReducer steps and create a live-streaming tracker replacing?
  // Our observeSteps skips existing tracker IDs, so injected CHILD_A is preserved with its custom reducer!
  const list1 = reg.listSummaries(ROOT).subagents;
  assert.equal(list1.length, 2);
  const a1 = list1.find((s) => s.childId === CHILD_A)!;
  const c1 = list1.find((s) => s.childId === GRAND_C)!;
  assert.equal(a1.status, "running", "subagent should still be running even though INVOKE_SUBAGENT step is DONE");
  assert.equal(a1.directParentId, ROOT);
  assert.equal(a1.depth, 1);
  assert.equal(c1.status, "completed");
  assert.equal(c1.directParentId, CHILD_A);
  assert.equal(c1.depth, 2);

  // Now hub delivers agent_message reply from CHILD_A in parent's stream:
  rootReducer.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    mainTrajectoryUpdate: {
      stepsUpdate: {
        indices: [4],
        steps: [{
          type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
          status: "CORTEX_STEP_STATUS_DONE",
          metadata: { source: "CORTEX_STEP_SOURCE_SYSTEM" },
          systemMessage: {
            eventType: "agent_message",
            message: "[Message] content=579",
            renderInfo: { title: "Message from Worker A (self)", contentBlocks: [{ markdown: "579" }] },
            agentMessage: { sender: CHILD_A, recipient: ROOT },
          },
        }],
      },
    },
  });
  reg.observeRoot(rootReducer);
  const list2 = reg.listSummaries(ROOT).subagents;
  const a2 = list2.find((s) => s.childId === CHILD_A)!;
  assert.equal(a2.status, "completed");
  assert.match(a2.preview ?? "", /579/);

  // Main chat projection must include agent_message as a tool/message card, NOT a fake user bubble:
  const proj = rootReducer.projectTurns("t1");
  const allUser = proj.settledMessages.filter((m) => m.role === "user");
  assert.equal(allUser.length, 1, "agent_message must not create a user bubble");
  const allTools = proj.settledMessages.flatMap((m) => m.toolCalls);
  assert.ok(allTools.some((t) => t.toolName === "send_message" && (t.resultText ?? "").includes("579")), "agent reply surfaced as tool card");

  // readTranscript deduplicates initialPrompt against incoming agent_message and extracts generic send_message render info:
  reg._testInjectChild({
    childId: CHILD_A,
    role: "Worker A",
    initialPrompt: "do task A",
    status: "CASCADE_RUN_STATUS_IDLE",
    steps: [
      {
        type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
        status: "CORTEX_STEP_STATUS_DONE",
        systemMessage: {
          eventType: "agent_message",
          message: "[Message] content=do task A",
          renderInfo: { title: "Message from Parent Agent", contentBlocks: [{ markdown: "do task A" }] },
        },
      },
      {
        type: "CORTEX_STEP_TYPE_GENERIC",
        status: "CORTEX_STEP_STATUS_DONE",
        metadata: { toolCall: { id: "call_1", name: "send_message" } },
        generic: {
          result: {
            payload: { recipientName: "Parent Agent", message: "579" },
            stepRenderInfo: { titlePrefix: "Messaged", titleParts: [{ text: "Parent Agent" }], contentBlocks: [{ markdown: "> 579" }] },
          },
        },
      },
      { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "579", thinking: "11*53..." }, metadata: { createdAt: "2026-12-25T11:00:02Z", completedAt: "2026-12-25T11:00:08Z", modelUsage: { model: "MODEL_PLACEHOLDER_M533", inputTokens: "1000", outputTokens: "20", cacheReadTokens: "500" } } },
    ],
  });
  reg.observeRoot(rootReducer);
  const tr = await reg.readTranscript(CHILD_A, false);
  assert.equal(tr.status, "completed");
  assert.equal(tr.agentName, "Worker A");
  assert.equal(tr.steps.filter((s) => s.kind === "user" && s.text === "do task A").length, 1, "initialPrompt must not be duplicated");
  const sendTool = tr.steps.find((s) => s.kind === "tool" && s.toolName === "send_message");
  assert.equal(sendTool?.toolArgs, "Messaged Parent Agent");
  assert.equal(sendTool?.text, "579");
  assert.ok(tr.steps.some((s) => s.kind === "thinking"));
  assert.ok(tr.steps.some((s) => s.kind === "agent" && s.text === "579"));
  assert.equal(tr.telemetry?.inputTokens, 1000);
  assert.equal(tr.telemetry?.cacheReadTokens, 500);
  assert.equal(tr.telemetry?.outputTokens, 20);
  assert.equal(tr.telemetry?.durationMs, 6000);
  reg.dispose();
});

test("HubModelTranslator.getLabelForPlanModel resolves catalog label", () => {
  const tr = new HubModelTranslator();
  tr.updateFromConfigData({
    clientModelConfigs: [{ modelId: "gemini-4-neon-medium", label: "Gemini Neon (Medium)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M533" } }],
  });
  assert.equal(tr.getLabelForPlanModel("MODEL_PLACEHOLDER_M533"), "Gemini Neon (Medium)");
  assert.equal(tr.getLabelForPlanModel("MODEL_PLACEHOLDER_UNKNOWN"), null);
});
