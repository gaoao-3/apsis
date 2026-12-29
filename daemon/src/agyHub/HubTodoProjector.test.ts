import assert from "node:assert/strict";
import test from "node:test";
import { HubTrajectoryReducer } from "./HubTrajectoryReducer.ts";
import { projectHubTodosFromSteps } from "./HubTodoProjector.ts";

test("Hub Todo matches official Web: markdown stepRenderInfo takes precedence over argumentsJson", () => {
  // Real captured step from Hub spike: argumentsJson had status "done" while markdown rendered [x]
  const step = {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: {
      toolCall: {
        id: "call_1",
        name: "update_steps",
        argumentsJson: JSON.stringify({ steps: [{ title: "设计数据库表", status: "done" }, { title: "编写迁移脚本", status: "in_progress" }, { title: "编写单元测试", status: "pending" }] }),
      },
    },
    generic: {
      args: { steps: JSON.stringify({}) },
      result: {
        result: "OK",
        stepRenderInfo: {
          title: "编写迁移脚本",
          markdown: "- [x] 设计数据库表\n- [>] 编写迁移脚本\n- [ ] 编写单元测试\n",
          hidden: true,
        },
      },
    },
  };

  const todos = projectHubTodosFromSteps([{ index: 4, step }])!;
  assert.ok(todos);
  assert.equal(todos.length, 3);
  assert.equal(todos[0]!.subject, "设计数据库表");
  assert.equal(todos[0]!.status, "completed");
  assert.equal(todos[1]!.subject, "编写迁移脚本");
  assert.equal(todos[1]!.status, "in_progress");
  assert.equal(todos[2]!.subject, "编写单元测试");
  assert.equal(todos[2]!.status, "pending");

  // Tool card renders summary and markdown, not raw {"result":"OK"} envelope
  const r = new HubTrajectoryReducer();
  r.loadTrajectory({ status: "CASCADE_RUN_STATUS_IDLE", steps: [step] });
  const proj = r.projectTurns("t1");
  const tool = proj.settledMessages[0]?.toolCalls[0];
  assert.ok(tool);
  assert.equal(tool!.toolName, "update_steps");
  assert.equal(tool!.argsSummary, "1/3 · 编写迁移脚本");
  assert.match(tool!.resultText ?? "", /- \[>\] 编写迁移脚本/);
});

test("Hub Todo: PENDING/RUNNING partial generation never overwrites previous settled todos", () => {
  const doneStep = {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { id: "a", name: "update_steps", argumentsJson: '{"steps":[{"title":"Old A","status":"pending"}]}' } },
  };
  const runningStep = {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_RUNNING",
    metadata: {
      toolCall: {
        id: "b",
        name: "update_steps",
        argumentsJson: '{"steps":[{"title":"New partial',
      },
    },
  };
  const todos = projectHubTodosFromSteps([{ index: 0, step: doneStep }, { index: 1, step: runningStep }])!;
  assert.equal(todos.length, 1);
  assert.equal(todos[0]!.subject, "Old A", "stays on previous DONE plan while next update_steps is still running");
});

test("Hub Todo: last update_steps wins, skipped/failed annotations, args fallbacks and CLEARED", () => {
  const s1 = {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { name: "update_steps", argumentsJson: JSON.stringify({ steps: [{ title: "First", status: "in_progress" }] }) } },
  };
  const s2 = {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { name: "update_steps", argumentsJson: "{}" } },
    generic: { args: { steps: JSON.stringify([{ title: "DoneItem", status: "done" }, { title: "SkipItem", status: "skipped" }, { title: "FailItem", status: "failed" }]) } },
  };
  const todos = projectHubTodosFromSteps([{ index: 0, step: s1 }, { index: 1, step: s2 }])!;
  assert.deepEqual(todos.map((t) => [t.subject, t.status, t.description]), [
    ["DoneItem", "completed", ""],
    ["SkipItem", "skipped", ""],
    ["FailItem", "failed", ""],
  ]);

  // Fallback to argumentsJson when markdown & generic.args absent
  const s3 = {
    type: "CORTEX_STEP_TYPE_GENERIC",
    status: "CORTEX_STEP_STATUS_DONE",
    metadata: { toolCall: { name: "update_steps", argumentsJson: '{"steps":[{"title":"FromArgs","status":"pending"}]}' } },
  };
  assert.equal(projectHubTodosFromSteps([{ index: 0, step: s3 }])![0]!.subject, "FromArgs");

  // No update_steps at all -> null
  assert.equal(projectHubTodosFromSteps([{ index: 0, step: { type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE" } }]), null);
});

test("CORTEX_STEP_STATUS_CLEARED maps update_steps tool card to completed instead of stuck running", () => {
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
            type: "CORTEX_STEP_TYPE_GENERIC",
            status: "CORTEX_STEP_STATUS_CLEARED",
            metadata: { toolCall: { id: "tc-cleared-steps", name: "update_steps" } },
            generic: { result: { stepRenderInfo: { markdown: "- [x] Step A\n- [>] Step B\n" } } },
          },
          {
            type: "CORTEX_STEP_TYPE_RUN_COMMAND",
            status: "CORTEX_STEP_STATUS_CLEARED",
            runCommand: { commandLine: "echo hi", exitCode: 0 },
          },
        ],
      },
    },
  });
  const proj = r.projectTurns("t-cleared");
  const tools = proj.settledMessages[0]?.toolCalls ?? [];
  assert.equal(tools.length, 2);
  assert.equal(tools[0]?.toolName, "update_steps");
  assert.equal(tools[0]?.status, "completed");
  assert.equal(tools[1]?.toolName, "run_command");
  assert.equal(tools[1]?.status, "completed");
});
