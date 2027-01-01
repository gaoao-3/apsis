import assert from "node:assert/strict";
import test from "node:test";
import {
  HubTrajectoryReducer,
  mapStepToToolCall,
  normalizeHubUserInputText,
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

test("historical ERROR_MESSAGE is cleared once a later user turn or recovered response succeeds", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 4,
        indices: [0, 1, 2, 3],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "第一轮" }, "2026-12-27T12:12:00.000Z"),
          {
            type: "CORTEX_STEP_TYPE_ERROR_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2026-12-27T12:12:10.000Z" },
            errorMessage: { error: { shortError: "API error (attempt 5): TLS handshake timeout" } },
          },
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "第二轮" }, "2026-12-27T16:00:00.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { response: "v0.10.0 发布成功！" }, "2026-12-27T16:00:10.000Z"),
        ],
      },
    },
  });
  const p = r.projectTurns("t1");
  assert.equal(p.settledMessages.length, 4);
  assert.equal(r.lastError, null);

  // 同回合瞬态重试报错后若模型恢复产出正文，也不应标为异常
  const r2 = new HubTrajectoryReducer();
  r2.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 3,
        indices: [0, 1, 2],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "重试测试" }, "2026-12-27T16:01:00.000Z"),
          {
            type: "CORTEX_STEP_TYPE_ERROR_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2026-12-27T16:01:05.000Z" },
            errorMessage: { error: { shortError: "API error (attempt 1): transient" } },
          },
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { response: "已恢复正常输出" }, "2026-12-27T16:01:10.000Z"),
        ],
      },
    },
  });
  r2.projectTurns("t2");
  assert.equal(r2.lastError, null);

  // 若最新一轮在回复后仍终结于 ERROR_MESSAGE，必须保留报错
  const r3 = new HubTrajectoryReducer();
  r3.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 3,
        indices: [0, 1, 2],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "半途报错" }, "2026-12-27T16:02:00.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { response: "执行一半..." }, "2026-12-27T16:02:05.000Z"),
          {
            type: "CORTEX_STEP_TYPE_ERROR_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2026-12-27T16:02:08.000Z" },
            errorMessage: { error: { shortError: "quota exhausted" } },
          },
        ],
      },
    },
  });
  r3.projectTurns("t3");
  assert.equal(r3.lastError, "quota exhausted");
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

test("contextStats extracts lastTurnTtftMs from generatorMetadataUpdate, step metadata, and live streaming", () => {
  const prev = {
    contextTokens: 0, contextWindow: 512000, contextPercent: 0,
    turnInputTokens: 0, turnCachedTokens: 0, turnCacheHitRate: 0,
    totalInputTokens: 0, totalCachedTokens: 0, totalOutputTokens: 0,
    cumulativeCacheHitRate: 0, totalCostUsd: 0,
  } satisfies ContextStats;

  // 1. generatorMetadataUpdate with protobuf Duration string ("1.425s" -> 1425ms)
  const r1 = new HubTrajectoryReducer();
  r1.applyUpdate({
    mainTrajectoryUpdate: {
      generatorMetadataUpdate: {
        indices: [0],
        generatorMetadata: [
          { chatModel: { timeToFirstToken: "1.425s" } },
        ],
      },
      stepsUpdate: {
        totalLength: 2,
        indices: [0, 1],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "hi" }, "2026-12-26T10:00:00.000Z"),
          {
            type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: {
              createdAt: "2026-12-26T10:00:01.000Z",
              completedAt: "2026-12-26T10:00:05.000Z",
              generatorMetadataIndex: 0,
              modelUsage: { inputTokens: "1000", outputTokens: "100" },
            },
            plannerResponse: { response: "hello" },
          },
        ],
      },
    },
  });
  const st1 = r1.contextStats(prev);
  assert.equal(st1?.lastTurnTtftMs, 1425);

  // 2. Live streaming observation: empty RUNNING planner step at t0 -> first delta at t0+1350ms
  const r2 = new HubTrajectoryReducer();
  const t0 = Date.parse("2026-12-26T10:05:00.000Z");
  r2.applyUpdate(
    {
      status: "CASCADE_RUN_STATUS_RUNNING",
      mainTrajectoryUpdate: {
        stepsUpdate: {
          totalLength: 2,
          indices: [0, 1],
          steps: [
            step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "live" }, "2026-12-26T10:04:59.500Z"),
            {
              type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
              status: "CORTEX_STEP_STATUS_RUNNING",
              metadata: { createdAt: "2026-12-26T10:05:00.000Z" },
              plannerResponse: {},
            },
          ],
        },
      },
    },
    t0,
  );
  // First chunk arrives 1350ms later
  r2.applyUpdate(
    {
      status: "CASCADE_RUN_STATUS_RUNNING",
      mainTrajectoryUpdate: {
        stepsUpdate: {
          totalLength: 2,
          indices: [1],
          steps: [
            {
              type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
              status: "CORTEX_STEP_STATUS_RUNNING",
              metadata: { createdAt: "2026-12-26T10:05:00.000Z" },
              plannerResponse: { thinking: "thinking..." },
            },
          ],
        },
      },
    },
    t0 + 1350,
  );
  // Later final chunk does NOT overwrite observed TTFT
  r2.applyUpdate(
    {
      status: "CASCADE_RUN_STATUS_IDLE",
      mainTrajectoryUpdate: {
        stepsUpdate: {
          totalLength: 2,
          indices: [1],
          steps: [
            {
              type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
              status: "CORTEX_STEP_STATUS_DONE",
              metadata: {
                createdAt: "2026-12-26T10:05:00.000Z",
                completedAt: "2026-12-26T10:05:04.000Z",
                modelUsage: { inputTokens: "1200", outputTokens: "160" },
              },
              plannerResponse: { thinking: "thinking...", response: "final answer" },
            },
          ],
        },
      },
    },
    t0 + 4000,
  );
  const st2 = r2.contextStats(prev);
  assert.equal(st2?.lastTurnTtftMs, 1350);
});


test("normalizeHubUserInputText strips contextSeed, legacy summary prefix, and voice instructions/context", () => {
  // 1. Legacy contextSeed (Image 1)
  const legacy = [
    "以下是此前对话摘要（由 Antigravity Hub 会话整理）：",
    "用户: 貌似容易自动挂断",
    "助手: 已修复",
    "",
    "---",
    "",
    "用户最新指令：",
    "补齐",
  ].join("\n");
  assert.equal(normalizeHubUserInputText(legacy), "补齐");

  const legacyEmpty = [
    "以下是此前对话摘要（由 Antigravity Hub 会话整理）：",
    "用户: hi",
    "",
    "---",
    "",
    "用户最新指令：",
  ].join("\n");
  assert.equal(normalizeHubUserInputText(legacyEmpty), "[历史对话摘要]");

  // 2. Wrapped contextSeed should be stripped and NOT falsely satisfy hasApsisContextInjected()
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        indices: [0],
        steps: [{
          type: "CORTEX_STEP_TYPE_USER_INPUT",
          status: "CORTEX_STEP_STATUS_DONE",
          userInput: { items: [{ text: "<apsis-context>\n以下是此前对话摘要：foo\n</apsis-context>\n\n继续优化底栏" }] },
        }],
      },
    },
  });
  assert.equal(r.hasApsisContextInjected(), false);
  const p = r.projectTurns("t-seed");
  assert.equal(p.firstUserText, "继续优化底栏");
  assert.equal(p.settledMessages[0]?.text, "继续优化底栏");

  // 3. Voice instructions + talker_agent_context (Image 3)
  const voiceRaw = [
    "<voice_instructions>",
    "With <talker_agent_context>, a live voice handles casual chat.",
    "</voice_instructions>",
    "<talker_agent_context>",
    '[2026-12-26T05:53:22-08:00] user: "跟进一下这个项目的状态。"',
    '[2026-12-26T05:53:24-08:00] talker: "已完成Pi引擎首字延时的全链路埋点。"',
    '[2026-12-26T05:57:05-08:00] user: "咱们的通话是怎么实现的。"',
    '[2026-12-26T05:57:09-08:00] talker: "To proceed with updating..."',
    "</talker_agent_context>",
  ].join("\n");
  assert.equal(normalizeHubUserInputText(voiceRaw), "🎙 咱们的通话是怎么实现的。");
});

test("projectTurns classifies agent_message into from_subagent, system_event, and from_peer", () => {
  const ROOT = "0778c908-0000-0000-0000-000000000000";
  const CHILD = "aaaaaaaa-1111-2222-3333-444444444444";
  const PEER = "bbbbbbbb-5555-6666-7777-888888888888";

  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        indices: [0, 1, 2, 3, 4],
        steps: [
          {
            type: "CORTEX_STEP_TYPE_USER_INPUT",
            status: "CORTEX_STEP_STATUS_DONE",
            userInput: { items: [{ text: "start" }] },
          },
          {
            type: "CORTEX_STEP_TYPE_INVOKE_SUBAGENT",
            status: "CORTEX_STEP_STATUS_DONE",
            invokeSubagent: {
              subagents: [{ role: "Worker", typeName: "self" }],
              results: [{ conversationId: CHILD }],
            },
          },
          {
            type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            systemMessage: {
              eventType: "agent_message",
              renderInfo: { title: "Message from Worker (self)", contentBlocks: [{ markdown: "done" }] },
              agentMessage: { sender: CHILD, recipient: ROOT },
            },
          },
          {
            type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            systemMessage: {
              eventType: "agent_message",
              renderInfo: { title: "Message from 0778c908", contentBlocks: [{ markdown: "APK build finished" }] },
              agentMessage: { sender: ROOT, recipient: ROOT },
            },
          },
          {
            type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            systemMessage: {
              eventType: "agent_message",
              agentMessage: { sender: PEER, recipient: ROOT, content: "peer update" },
            },
          },
        ],
      },
    },
  });

  const proj = r.projectTurns("t-cls", { cascadeId: ROOT });
  const replies = proj.settledMessages
    .flatMap((m) => m.toolCalls)
    .filter((tc) => tc.toolName === "send_message");
  assert.equal(replies.length, 3);

  const d0 = JSON.parse(replies[0]!.argsJson) as { direction: string };
  const d1 = JSON.parse(replies[1]!.argsJson) as { direction: string };
  const d2 = JSON.parse(replies[2]!.argsJson) as { direction: string };
  assert.equal(d0.direction, "from_subagent");
  assert.equal(d1.direction, "system_event");
  assert.equal(d2.direction, "from_peer");
  assert.match(replies[1]!.argsSummary, /后台通知：APK build finished/);
  assert.match(replies[2]!.argsSummary, /来自会话 bbbbbbbb 的消息/);
});

test("multi-step turn splits intermediate progress PLANNER_RESPONSE into separate drafts so only final reply stays at tail", () => {
  const ROOT = "4f7a2f3f-0efb-4ef1-b587-256b008e5d70";
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 8,
        indices: [0, 1, 2, 3, 4, 5, 6, 7],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "继续优化优化" }, "2026-12-29T03:40:00.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { thinking: "先审计瓶颈", response: "已完成全链路热路径审计，接下来分批修复。" }, "2026-12-29T03:40:02.000Z"),
          step("CORTEX_STEP_TYPE_RUN_COMMAND", "CORTEX_STEP_STATUS_DONE", "runCommand", { commandLine: "./gradlew test", exitCode: 0, combinedOutput: { full: "OK" } }, "2026-12-29T03:40:05.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { thinking: "等待后台构建", response: "正在后台执行 10 组单元测试与 APK 构建…" }, "2026-12-29T03:41:00.000Z"),
          {
            type: "CORTEX_STEP_TYPE_SYSTEM_MESSAGE",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2026-12-29T03:43:00.000Z" },
            systemMessage: {
              eventType: "agent_message",
              renderInfo: { title: "Task finished", contentBlocks: [{ markdown: "BUILD SUCCESSFUL" }] },
              agentMessage: { sender: ROOT, recipient: ROOT },
            },
          },
          // Silent intermediate planner step after background completion -> should immediately settle step 3!
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { thinking: "准备装机复测" }, "2026-12-29T03:43:02.000Z"),
          step("CORTEX_STEP_TYPE_RUN_COMMAND", "CORTEX_STEP_STATUS_RUNNING", "runCommand", { commandLine: "adb install -r app-debug.apk" }, "2026-12-29T03:43:03.000Z"),
          {
            type: "CORTEX_STEP_TYPE_GENERIC",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2026-12-29T03:43:04.000Z", toolCall: { id: "tc-focus", name: "update_focus" } },
            generic: { args: { focus: "Installing APK" }, result: { ok: true } },
          },
        ],
      },
    },
  });

  // While step 5..6 is actively running, steps 1 & 3 are already settled and liveStream does NOT carry stale progress text!
  const midProj = r.projectTurns("t-multi", { cascadeId: ROOT });
  assert.equal(midProj.settledMessages.length, 3); // user + hub-a:1 + hub-a:3
  assert.equal(midProj.settledMessages[1]?.id, "t-multi:hub-a:1");
  assert.equal(midProj.settledMessages[1]?.text, "已完成全链路热路径审计，接下来分批修复。");
  assert.equal(midProj.settledMessages[1]?.toolCalls.length, 1);
  assert.equal(midProj.settledMessages[2]?.id, "t-multi:hub-a:3");
  assert.equal(midProj.settledMessages[2]?.text, "正在后台执行 10 组单元测试与 APK 构建…");
  assert.equal(midProj.settledMessages[2]?.toolCalls[0]?.toolName, "send_message");
  assert.ok(midProj.liveStream);
  assert.equal(midProj.liveStream!.activeMessageId, "t-multi:hub-a:5");
  assert.equal(midProj.liveStream!.text, "");
  assert.equal(midProj.liveStream!.toolCalls.length, 1); // update_focus filtered out!
  assert.equal(midProj.liveStream!.toolCalls[0]?.toolName, "run_command");

  // Finish tool and emit final report -> becomes last assistant message & sidebar preview
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 9,
        indices: [6, 8],
        steps: [
          step("CORTEX_STEP_TYPE_RUN_COMMAND", "CORTEX_STEP_STATUS_DONE", "runCommand", { commandLine: "adb install -r app-debug.apk", exitCode: 0, combinedOutput: { full: "Success" } }, "2026-12-29T03:43:03.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { thinking: "整理最终对比表", response: "已完成两轮优化，P99 下降 65%。" }, "2026-12-29T03:44:00.000Z"),
        ],
      },
    },
  });

  const doneProj = r.projectTurns("t-multi", { cascadeId: ROOT });
  assert.equal(doneProj.liveStream, null);
  assert.equal(doneProj.settledMessages.length, 4); // user + hub-a:1 + hub-a:3 + hub-a:5
  assert.equal(doneProj.settledMessages[3]?.text, "已完成两轮优化，P99 下降 65%。");
  assert.equal(doneProj.settledMessages[3]?.toolCalls.length, 1);
  assert.equal(doneProj.latestAssistantPreview, "已完成两轮优化，P99 下降 65%。");
});

test("mapStepToToolCall skips update_focus noise and preserves real generic tool name from metadata", () => {
  const focusCard = mapStepToToolCall(10, {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { id: "call-focus", name: "update_focus" } },
    generic: { args: { focus: "Inspecting code" } },
  });
  assert.equal(focusCard, null);

  const realGeneric = mapStepToToolCall(11, {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { id: "call-task", name: "manage_task" } },
    generic: { args: { description: "Check background gradle task" } },
  });
  assert.ok(realGeneric);
  assert.equal(realGeneric!.toolName, "manage_task");
  assert.equal(realGeneric!.argsSummary, "Check background gradle task");
});

test("getPendingInteractions ignores terminal steps and ask_question renders writeInResponse/skipped cleanly", () => {
  const r = new HubTrajectoryReducer();
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 2,
        indices: [0, 1],
        steps: [
          {
            type: "CORTEX_STEP_TYPE_ASK_QUESTION",
            status: "CORTEX_STEP_STATUS_DONE",
            requestedInteraction: { askQuestion: { questions: [{ question: "stale?" }] } },
            askQuestion: {
              questions: [
                {
                  question: "选哪个方案？",
                  options: [{ id: "1", text: "A" }, { id: "2", text: "B" }],
                  selectedOptionIds: ["1"],
                  writeInResponse: "顺便加单测",
                },
                {
                  question: "要跳过吗？",
                  options: [{ id: "1", text: "要" }],
                  skipped: true,
                },
              ],
            },
          },
          {
            type: "CORTEX_STEP_TYPE_ASK_QUESTION",
            status: "CORTEX_STEP_STATUS_CLEARED",
            requestedInteraction: { askQuestion: { questions: [{ question: "cleared?" }] } },
          },
        ],
      },
    },
  });

  assert.equal(r.getPendingInteractions().length, 0);
  const tc = mapStepToToolCall(0, r.getSortedSteps()[0]!.step);
  assert.ok(tc);
  assert.equal(tc!.toolName, "ask_question");
  assert.match(tc!.resultText ?? "", /A, 顺便加单测/);
  assert.match(tc!.resultText ?? "", /（已跳过）/);
});

test("projectTurns never re-promotes a persisted hub-a:<idx> segment into liveStream on Swarm wakeup or pre-USER_INPUT send", () => {
  const tid = "ffa69a30-4508-4284-9725-ae84654e3070";
  const r = new HubTrajectoryReducer();

  // 1. Prior coordinator turn settles on IDLE (step 194 has thinking + swarm_wait, no text).
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_IDLE",
    fullyIdle: true,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 196,
        indices: [193, 194, 195],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "开始排查" }, "2027-01-01T15:24:00.000Z"),
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_DONE", "plannerResponse", { thinking: "等待 worker 汇报" }, "2027-01-01T15:24:02.000Z"),
          {
            type: "CORTEX_STEP_TYPE_GENERIC",
            status: "CORTEX_STEP_STATUS_DONE",
            metadata: { createdAt: "2027-01-01T15:24:03.000Z", toolCall: { id: "call-wait", name: "swarm_wait" } },
            generic: { args: { since: 30 }, result: { ok: true } },
          },
        ],
      },
    },
  });

  const settledProj = r.projectTurns(tid);
  assert.equal(settledProj.liveStream, null);
  assert.equal(settledProj.settledMessages.length, 2);
  const settledAssistant = settledProj.settledMessages[1]!;
  assert.equal(settledAssistant.id, `${tid}:hub-a:194`);
  assert.equal(settledAssistant.hubStepEndIndex, 195);

  const persistedIds = new Set<string>(settledProj.settledMessages.map((m) => m.id));
  const settledEnds = new Map<string, number>([[settledAssistant.id, settledAssistant.hubStepEndIndex!]]);

  // 2. Hub flips RUNNING before new USER_INPUT (or Swarm wakeup before next step arrives):
  //    MUST NOT reuse `${tid}:hub-a:194` as liveStream.activeMessageId!
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
  });

  const preStepProj = r.projectTurns(tid, {
    persistedMessageIds: persistedIds,
    settledAssistantStepEnd: settledEnds,
    hasPendingLocalUserMessage: true,
  });
  assert.ok(preStepProj.liveStream, "running turn should still show a pending live stream");
  assert.notEqual(preStepProj.liveStream!.activeMessageId, `${tid}:hub-a:194`);
  assert.equal(preStepProj.liveStream!.activeMessageId, `${tid}:hub-a:196`);
  assert.equal(preStepProj.settledMessages.some((m) => m.id === `${tid}:hub-a:194`), true);

  // 3. Swarm wakes up coordinator and appends step 196 (PLANNER_RESPONSE) without any USER_INPUT:
  //    settledAssistantStepEnd must split at step 196 so `hub-a:194` stays untouched in SQLite
  //    and new live tokens stream under fresh `${tid}:hub-a:196`!
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 197,
        indices: [196],
        steps: [
          step("CORTEX_STEP_TYPE_PLANNER_RESPONSE", "CORTEX_STEP_STATUS_RUNNING", "plannerResponse", { thinking: "收到 worker 汇报", response: "正在整理结论" }, "2027-01-01T15:25:00.000Z"),
        ],
      },
    },
  });

  const wakeupProj = r.projectTurns(tid, {
    persistedMessageIds: persistedIds,
    settledAssistantStepEnd: settledEnds,
  });
  assert.equal(wakeupProj.settledMessages.some((m) => m.id === `${tid}:hub-a:194`), true);
  assert.ok(wakeupProj.liveStream);
  assert.equal(wakeupProj.liveStream!.activeMessageId, `${tid}:hub-a:196`);
  assert.equal(wakeupProj.liveStream!.text, "正在整理结论");
  assert.equal(r.hasUserStepSince(196, "client-u2"), false);

  // 4. Once Hub appends the new USER_INPUT step, hasUserStepSince returns true.
  r.applyUpdate({
    status: "CASCADE_RUN_STATUS_RUNNING",
    fullyIdle: false,
    mainTrajectoryUpdate: {
      stepsUpdate: {
        totalLength: 198,
        indices: [197],
        steps: [
          step("CORTEX_STEP_TYPE_USER_INPUT", "CORTEX_STEP_STATUS_DONE", "userInput", { userResponse: "下一轮", clientMessageId: "client-u2" }, "2027-01-01T15:26:06.000Z"),
        ],
      },
    },
  });
  assert.equal(r.hasUserStepSince(196, "client-u2"), true);
});
