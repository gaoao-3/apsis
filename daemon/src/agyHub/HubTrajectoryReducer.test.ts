import assert from "node:assert/strict";
import test from "node:test";
import {
  HubTrajectoryReducer,
  mapStepToToolCall,
} from "./HubTrajectoryReducer.ts";
import type { ContextStats } from "../types.ts";

function step(type: string, status: string, bodyKey: string, body: Record<string, unknown>, createdAt: string) {
  return {
    type,
    status,
    metadata: { createdAt, startedAt: createdAt, completedAt: createdAt },
    [bodyKey]: body,
  };
}

test("reducer applies sparse index patches and projects settled turns cleanly", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    conversationId: "c1",
    trajectoryId: "traj-1",
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 3,
        indices: [0, 1, 2],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { items: [{ text: "你好" }], userResponse: "你好" }, "2026-12-25T10:00:00.000Z"),
          step("CORTEX_STEP_TYPE_SYSTEM_MESSAGE", "CORTEX_STEP_STATUS_DONE", "systemMessage", { message: "hook context" }, "2026-12-25T10:00:01.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { response: "你好！有什么可以帮你？", thinking: "用户打招呼" }, "2026-12-25T10:00:02.000Z"),
        ],
      },
    },
  });

  const proj = r.projectTurns("t1");
  assert.equal(proj.liveStream, null);
  assert.equal(proj.settledMessages.length, 2);
  assert.equal(proj.settledMessages[0]?.role, "user");
  assert.equal(proj.settledMessages[0]?.text, "你好");
  assert.equal(proj.settledMessages[1]?.role, "assistant");
  assert.equal(proj.settledMessages[1]?.text, "你好！有什么可以帮你？");
  assert.equal(proj.settledMessages[1]?.thinking, "用户打招呼");
  assert.ok(proj.settledMessages[0]!.createdAt < proj.settledMessages[1]!.createdAt);

  // Re-applying identical patch is idempotent by deterministic message id.
  r.applyUpdate({
    mainTrajectoryUpdate: {
      stepsUpdate: {
        indices: [2],
        steps: [
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { response: "你好！有什么可以帮你？" }, "2026-12-25T10:00:02.000Z"),
        ],
      },
    },
  });
  assert.equal(r.projectTurns("t1").settledMessages.length, 2);
});

test("active turn streams into liveStream and moves to settledMessages on idle", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 2,
        indices: [0, 1],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "列出文件" }, "2026-12-25T10:00:00.000Z"),
          step("CORTEX_STEP_TYPE_RUN_COMMAND", "CORTEX_STEP_STATUS_RUNNING", "runCommand", { commandLine: "ls -la", cwd: "/tmp" }, "2026-12-25T10:00:01.000Z"),
        ],
      },
    },
  });

  const liveProj = r.projectTurns("t1");
  assert.equal(liveProj.settledMessages.length, 1); // only user message settled
  assert.ok(liveProj.liveStream);
  assert.equal(liveProj.liveStream!.toolCalls.length, 1);
  assert.equal(liveProj.liveStream!.toolCalls[0]?.toolName, "run_command");
  assert.equal(liveProj.liveStream!.toolCalls[0]?.status, "running");

  // Complete command + add final planner response + idle
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        indices: [1, 2],
        steps: [
          step("CORTEX_STEP_TYPE_RUN_COMMAND", "CORTEX_STEP_STATUS_DONE", "runCommand", { commandLine: "ls -la", cwd: "/tmp", exitCode: 0, combinedOutput: { full: "file.txt\n" } }, "2026-12-25T10:00:01.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { response: "目录里有一个 file.txt" }, "2026-12-25T10:00:02.000Z"),
        ],
      },
    },
  });

  const doneProj = r.projectTurns("t1");
  assert.equal(doneProj.liveStream, null);
  assert.equal(doneProj.settledMessages.length, 2);
  assert.equal(doneProj.settledMessages[1]?.toolCalls[0]?.resultText, "file.txt\n");
  assert.equal(doneProj.settledMessages[1]?.text, "目录里有一个 file.txt");
});

test("run_command exitCode != 0 maps to error and marks sandbox bypass", () => {
  const tc = mapStepToToolCall(5, {
    type: "CORTEX_STEP_TYPE_RUN_COMMAND",
    status: "CORTEX_STEP_STATUS_DONE",
    runCommand: {
      commandLine: "false",
      exitCode: 1,
      combinedOutput: { full: "failed" },
      bypassSandbox: true,
    },
  });
  assert.ok(tc);
  assert.equal(tc!.status, "error");
  assert.equal(tc!.bypassedSandbox, true);
});

test("external user turn arriving while idle and starting run creates live bubble after user", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 1,
        indices: [0],
        steps: [step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "从网页发来的问题" }, "2026-12-25T11:00:00.000Z")],
      },
    },
  });
  const p = r.projectTurns("t1");
  assert.equal(p.settledMessages.length, 1);
  assert.equal(p.settledMessages[0]?.text, "从网页发来的问题");
  assert.ok(p.liveStream);
  assert.equal(p.liveStream!.text, "");
  assert.ok(p.activeAssistantId);
});

test("contextWindowUsage maps to measured ContextStats with breakdown", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    contextWindowUsage: {
      estimatedTokensUsed: 139441,
      maxContextTokens: 512000,
      tokenGroups: [
        { name: "System Prompt", type: "TOKEN_TYPE_SYSTEM_PROMPT", numTokens: 3639 },
        { name: "Chat Messages", type: "TOKEN_TYPE_CHAT_MESSAGES", numTokens: 114133 },
      ],
    },
  });
  const prev = {
    contextTokens: 0, contextWindow: 200000, contextPercent: 0,
    turnInputTokens: 0, turnCachedTokens: 0, turnCacheHitRate: 0,
    totalInputTokens: 0, totalCachedTokens: 0, totalOutputTokens: 0,
    cumulativeCacheHitRate: 0, totalCostUsd: 0,
  } satisfies ContextStats;
  const st = r.contextStats(prev);
  assert.ok(st);
  assert.equal(st!.contextWindow, 512000);
  assert.equal(st!.contextWindowSource, "runtime");
  assert.equal(st!.breakdownSource, "measured");
  assert.equal(st!.breakdown?.length, 2);
  assert.equal(st!.contextPercent, 27.2);
});

test("contextStats aggregates step modelUsage into cache, token totals, speed, and latestGeneratorModel", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    contextWindowUsage: {
      estimatedTokensUsed: 22924,
      maxContextTokens: 512000,
      tokenGroups: [
        { name: "System Prompt", type: "TOKEN_TYPE_SYSTEM_PROMPT", numTokens: 3055 },
        { name: "Tools", type: "TOKEN_TYPE_TOOLS", numTokens: 9286 },
      ],
    },
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 3,
        indices: [0, 1, 2],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "hi" }, "2026-12-25T12:42:25.000Z"),
          {
            type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: {
              createdAt: "2026-12-25T12:42:26.000Z",
              completedAt: "2026-12-25T12:42:32.000Z",
              generatorModel: "MODEL_PLACEHOLDER_M532",
              modelUsage: {
                model: "MODEL_PLACEHOLDER_M532",
                inputTokens: "21135",
                outputTokens: "184",
                thinkingOutputTokens: "154",
                responseOutputTokens: "30",
              },
            },
            plannerResponse: { thinking: "plan", response: "" },
          },
          {
            type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: {
              createdAt: "2026-12-25T12:42:33.000Z",
              completedAt: "2026-12-25T12:42:39.000Z",
              generatorModel: "MODEL_PLACEHOLDER_M532",
              modelUsage: {
                model: "MODEL_PLACEHOLDER_M532",
                inputTokens: "2841",
                cacheReadTokens: "19078",
                outputTokens: "604",
                thinkingOutputTokens: "206",
                responseOutputTokens: "398",
              },
            },
            plannerResponse: { response: "DONE" },
          },
        ],
      },
    },
  });
  const prev = {
    contextTokens: 0, contextWindow: 200000, contextPercent: 0,
    turnInputTokens: 0, turnCachedTokens: 0, turnCacheHitRate: 0,
    totalInputTokens: 0, totalCachedTokens: 0, totalOutputTokens: 0,
    cumulativeCacheHitRate: 0, totalCostUsd: 0,
  } satisfies ContextStats;
  const st = r.contextStats(prev);
  assert.ok(st);
  assert.equal(st!.contextPercent, 4.5);
  assert.equal(st!.totalInputTokens, 23976);
  assert.equal(st!.totalCachedTokens, 19078);
  assert.equal(st!.totalOutputTokens, 788);
  assert.equal(st!.totalThinkingTokens, 360);
  assert.equal(st!.turnCacheHitRate, 44.3);
  assert.equal(st!.cumulativeCacheHitRate, 44.3);
  assert.equal(st!.lastRequestAt, "2026-12-25T12:42:39.000Z");
  assert.ok((st!.lastTurnSpeedTps ?? 0) > 60 && (st!.lastTurnSpeedTps ?? 0) < 70);
  assert.equal(r.latestGeneratorModel(), "MODEL_PLACEHOLDER_M532");
});

test("requestedInteraction keeps turn live (even when fullyIdle=true) and ask_question resolves cleanly", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    executableStatus: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true, // Hub sets fullyIdle=true while waiting for user interaction!
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 2,
        indices: [0, 1],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "问我颜色" }, "2026-12-25T10:26:00.000Z"),
          {
            type: "CORTEX_STEP_TYPE_ASK_QUESTION",
            status: "CORTEX_STEP_STATUS_WAITING",
            metadata: { createdAt: "2026-12-25T10:26:01.000Z", toolCall: { id: "call_123", name: "ask_question", argumentsJson: "{}" } },
            requestedInteraction: { askQuestion: { questions: [{ question: "选蓝色还是绿色？", options: [{ id: "1", text: "蓝色" }, { id: "2", text: "绿色" }] }] } },
          },
        ],
      },
    },
  });

  // Must remain running/live, NOT settle prematurely.
  const p1 = r.projectTurns("t1");
  assert.ok(p1.liveStream, "should still be live while awaiting user answer");
  assert.equal(p1.liveStream!.toolCalls[0]?.toolCallId, "call_123");
  assert.equal(p1.liveStream!.toolCalls[0]?.resultText, "等待你的回答…");
  assert.equal(r.getPendingInteractions().length, 1);
  assert.equal(r.getPendingInteractions()[0]?.index, 1);

  // Simulate user answer applied by hub.
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        indices: [1],
        steps: [{
          type: "CORTEX_STEP_TYPE_ASK_QUESTION",
          status: "CORTEX_STEP_STATUS_DONE",
          metadata: { createdAt: "2026-12-25T10:26:01.000Z", toolCall: { id: "call_123", name: "ask_question" } },
          askQuestion: { questions: [{ question: "选蓝色还是绿色？", options: [{ id: "1", text: "蓝色" }, { id: "2", text: "绿色" }], selectedOptionIds: ["1"] }] },
        }],
      },
    },
  });
  assert.equal(r.getPendingInteractions().length, 0);
});

test("ERROR_MESSAGE step surfaces friendly error text instead of fake tool card", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 2,
        indices: [0, 1],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "测试" }, "2026-12-25T10:21:46.000Z"),
          {
            type: "CORTEX_STEP_TYPE_ERROR_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2026-12-25T10:21:47.000Z" },
            errorMessage: { error: { shortError: "model not found", userErrorMessage: "Agent execution terminated due to error." } },
          },
        ],
      },
    },
  });
  const p = r.projectTurns("t1");
  assert.equal(p.settledMessages.length, 2);
  assert.match(p.settledMessages[1]!.text, /model not found/);
  assert.equal(p.settledMessages[1]!.toolCalls.length, 0);
  assert.equal(r.lastError, "model not found");
});

test("mapStepToToolCall projects CODE_ACTION edit, create, overwrite, and delete with diffStats and stepIndex", () => {
  const editTc = mapStepToToolCall(7, {
    type: "CORTEX_STEP_TYPE_CODE_ACTION",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: {
      createdAt: "2026-12-25T12:42:36.000Z",
      sourceTrajectoryStepInfo: { stepIndex: 7 },
    },
    codeAction: {
      actionSpec: { command: { isEdit: true, file: { absoluteUri: "file:///tmp/hub_diff_demo/calc.ts" } } },
      actionResult: { edit: { absoluteUri: "file:///tmp/hub_diff_demo/calc.ts" } },
      diffStats: { additions: 5, deletions: 5 },
    },
  });
  assert.ok(editTc);
  assert.equal(editTc.toolName, "edit_file");
  assert.equal(editTc.argsSummary, "/tmp/hub_diff_demo/calc.ts");
  assert.equal(editTc.resultText, "编辑文件: /tmp/hub_diff_demo/calc.ts (+5/-5 lines)");
  assert.deepEqual(JSON.parse(editTc.argsJson), {
    path: "/tmp/hub_diff_demo/calc.ts",
    uri: "file:///tmp/hub_diff_demo/calc.ts",
    stepIndex: 7,
    action: "edit",
    additions: 5,
    deletions: 5,
  });

  const createTc = mapStepToToolCall(8, {
    type: "CORTEX_STEP_TYPE_CODE_ACTION",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { createdAt: "2026-12-25T12:42:37.000Z" },
    codeAction: {
      actionSpec: { createFile: { path: { absoluteUri: "file:///tmp/hub_diff_demo/strings.ts" } } },
      actionResult: { edit: { absoluteUri: "file:///tmp/hub_diff_demo/strings.ts", createFile: true } },
      diffStats: { additions: 12 },
    },
  });
  assert.ok(createTc);
  assert.equal(createTc.toolName, "write_file");
  assert.equal(createTc.resultText, "新建文件: /tmp/hub_diff_demo/strings.ts (+12/-0 lines)");
  assert.equal(JSON.parse(createTc.argsJson).action, "create");
  assert.equal(JSON.parse(createTc.argsJson).stepIndex, 8);

  const overwriteTc = mapStepToToolCall(9, {
    type: "CORTEX_STEP_TYPE_CODE_ACTION",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { createdAt: "2026-12-25T12:42:38.000Z" },
    codeAction: {
      actionSpec: { createFile: { overwrite: true, path: { absoluteUri: "file:///tmp/hub_diff_demo/a.ts" } } },
      diffStats: { additions: 3, deletions: 1 },
    },
  });
  assert.ok(overwriteTc);
  assert.equal(overwriteTc.toolName, "edit_file");
  assert.equal(JSON.parse(overwriteTc.argsJson).action, "edit");

  const deleteTc = mapStepToToolCall(10, {
    type: "CORTEX_STEP_TYPE_CODE_ACTION",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { createdAt: "2026-12-25T12:42:39.000Z" },
    codeAction: {
      actionSpec: { deleteFile: { path: { absoluteUri: "file:///tmp/hub_diff_demo/old.ts" } } },
      diffStats: { deletions: 4 },
    },
  });
  assert.ok(deleteTc);
  assert.equal(deleteTc.toolName, "delete_file");
  assert.equal(deleteTc.resultText, "删除文件: /tmp/hub_diff_demo/old.ts (+0/-4 lines)");
  assert.equal(JSON.parse(deleteTc.argsJson).action, "delete");
});
