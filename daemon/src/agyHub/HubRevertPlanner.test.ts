import assert from "node:assert/strict";
import test from "node:test";
import { HubTrajectoryReducer } from "./HubTrajectoryReducer.ts";
import { planRevertByMessage } from "./HubRevertPlanner.ts";

test("planRevertByMessage maps UUID user draft & assistant draft to exact RevertToCascadeStep indices", () => {
  const r = new HubTrajectoryReducer();
  // Simulate two turns with indices [0..2] (turn 1 user at 0) and [5..8] (turn 2 user at 5)
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 9,
        indices: [0, 1, 2, 5, 6, 7, 8],
        steps: [
          { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { userResponse: "第一轮提问", clientMessageId: "uuid-user-1" }, metadata: { createdAt: "2026-12-25T12:00:00Z" } },
          { type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE", status: "CORTEX_STEP_STATUS_DONE", systemMessage: { message: "hook ctx" }, metadata: { createdAt: "2026-12-25T12:00:00.100Z" } },
          { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "第一轮回答", messageId: "pr-1" }, metadata: { createdAt: "2026-12-25T12:00:02Z" } },
          { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { userResponse: "第二轮提问", clientMessageId: "uuid-user-2" }, metadata: { createdAt: "2026-12-25T12:00:10Z" } },
          { type: "CORTEX_STEP_TYPE_RUN_COMMAND", status: "CORTEX_STEP_STATUS_DONE", runCommand: { commandLine: "touch x.txt", exitCode: 0 }, metadata: { createdAt: "2026-12-25T12:00:11Z" } },
          { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "第二轮回答", messageId: "pr-2" }, metadata: { createdAt: "2026-12-25T12:00:15Z" } },
          { type: "CORTEX_STEP_TYPE_USER_INPUT", status: "CORTEX_STEP_STATUS_DONE", userInput: { userResponse: "第三轮提问", clientMessageId: "uuid-user-3" }, metadata: { createdAt: "2026-12-25T12:00:20Z" } },
        ],
      },
    },
  });

  const proj = r.projectTurns("t1");
  // Find drafts by id
  const u1 = proj.settledMessages.find((d) => d.id === "uuid-user-1")!;
  const a1 = proj.settledMessages.find((d) => d.role === "assistant" && d.text.includes("第一轮"))!;
  const u2 = proj.settledMessages.find((d) => d.id === "uuid-user-2")!;
  const u3 = proj.settledMessages.find((d) => d.id === "uuid-user-3")!;
  assert.ok(u1 && a1 && u2 && u3);
  assert.equal(u1.hubStepIndex, 0);
  assert.equal(u2.hubStepIndex, 5);

  // 1. Withdraw second user message u2 -> stepIndex = 5 - 1 = 4; removes u2, a2, u3; prefill = 第二轮提问
  const pUser = planRevertByMessage(r, "t1", "uuid-user-2");
  assert.equal(pUser.stepIndex, 4);
  assert.equal(pUser.prefillText, "第二轮提问");
  assert.ok(pUser.draftsToRemove.some((d) => d.id === "uuid-user-2"), "UUID user message included in draftsToRemove");
  assert.ok(pUser.draftsToRemove.some((d) => d.id === "uuid-user-3"));
  assert.ok(!pUser.draftsToRemove.some((d) => d.id === "uuid-user-1"));

  // 2. Withdraw FIRST user message u1 -> stepIndex = -1 (clears all, verified supported by Hub)
  const pFirst = planRevertByMessage(r, "t1", "uuid-user-1");
  assert.equal(pFirst.stepIndex, -1);
  assert.equal(pFirst.prefillText, "第一轮提问");
  assert.equal(pFirst.draftsToRemove.length, proj.settledMessages.length);

  // 3. Revert assistant answer a1 -> keep u1 (index 0), drop a1 and everything after -> stepIndex = 0
  const pAsst = planRevertByMessage(r, "t1", a1.id);
  assert.equal(pAsst.stepIndex, 0);
  assert.equal(pAsst.prefillText, null);
  assert.ok(!pAsst.draftsToRemove.some((d) => d.id === "uuid-user-1"), "user prompt is kept");
  assert.ok(pAsst.draftsToRemove.some((d) => d.id === a1.id), "assistant answer is removed");
  assert.ok(pAsst.draftsToRemove.some((d) => d.id === "uuid-user-2"));
});
