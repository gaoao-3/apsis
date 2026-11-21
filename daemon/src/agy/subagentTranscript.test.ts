import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

import {
  AgySubagentError,
  findNativeSubagentId,
  parseSubagentTranscript,
  readAgySubagentTranscript,
} from "./subagentTranscript.ts";

const CHILD_ID = "9f149c1f-89e1-4d2d-bc97-689af66d6555";
const OTHER_CHILD = "2a4bf7f1-ccee-4bbc-ac5d-278644e7ca19";
const PARENT_ID = "7645736e-0115-406b-95d3-f554b686b353";

function tmpHome(): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), "keycode-subagent-"));
}

/** 造一份最小可用的影子 HOME：brain 目录 + conversation_summaries.db。 */
function seedShadowHome(
  home: string,
  rows: readonly { id: string; parent: string; status: string }[],
): void {
  const cli = path.join(home, ".gemini", "antigravity-cli");
  fs.mkdirSync(path.join(cli, "brain"), { recursive: true });
  const db = new DatabaseSync(path.join(cli, "conversation_summaries.db"));
  db.exec(
    "CREATE TABLE conversation_summaries (conversation_id TEXT PRIMARY KEY, status TEXT, parent_conversation_id TEXT)",
  );
  const insert = db.prepare(
    "INSERT INTO conversation_summaries (conversation_id, status, parent_conversation_id) VALUES (?, ?, ?)",
  );
  for (const row of rows) insert.run(row.id, row.status, row.parent);
  db.close();
}

function writeTranscript(home: string, childId: string, lines: readonly string[]): string {
  const dir = path.join(
    home,
    ".gemini",
    "antigravity-cli",
    "brain",
    childId,
    ".system_generated",
    "logs",
  );
  fs.mkdirSync(dir, { recursive: true });
  const file = path.join(dir, "transcript.jsonl");
  fs.writeFileSync(file, lines.join("\n"), "utf8");
  return file;
}

const SAMPLE_LINES = [
  JSON.stringify({
    step_index: 0,
    source: "USER_EXPLICIT",
    type: "USER_INPUT",
    status: "DONE",
    content: "<USER_REQUEST>\n检查登录接口\n</USER_REQUEST>",
  }),
  JSON.stringify({
    step_index: 1,
    source: "MODEL",
    type: "PLANNER_RESPONSE",
    status: "DONE",
    thinking: "先看测试文件",
    content: "我先读一下相关文件。",
    tool_calls: [{ name: "read_file", args: { Path: "src/auth.ts" } }],
  }),
  JSON.stringify({
    step_index: 2,
    source: "MODEL",
    type: "GENERIC",
    status: "DONE",
    content: "已读取 src/auth.ts",
  }),
];

test("parseSubagentTranscript 还原用户/思考/回复/工具步骤", () => {
  const steps = parseSubagentTranscript(SAMPLE_LINES.join("\n"), "completed");
  assert.deepEqual(
    steps.map((step) => step.kind),
    ["user", "thinking", "agent", "tool"],
  );
  assert.equal(steps[0]?.text, "检查登录接口");
  assert.equal(steps[3]?.toolName, "read_file");
  assert.equal(steps[3]?.status, "completed");
});

test("parseSubagentTranscript 丢掉正在写入的半截 JSON 行", () => {
  const partial = '{"step_index":3,"type":"PLANNER_RESPONSE","content":"写到一半';
  const steps = parseSubagentTranscript([...SAMPLE_LINES, partial].join("\n"), "running");
  assert.equal(steps.length, 4);
});

test("parseSubagentTranscript 超长步骤折叠中间部分", () => {
  const lines = Array.from({ length: 12 }, (_, i) =>
    JSON.stringify({
      step_index: i,
      source: "MODEL",
      type: "PLANNER_RESPONSE",
      status: "DONE",
      content: `第 ${i} 步`,
    }),
  );
  const steps = parseSubagentTranscript(lines.join("\n"), "completed", { stepLimit: 4 });
  assert.equal(steps.length, 4);
  assert.match(steps[1]?.text ?? "", /省略 \d+ 步/u);
  assert.equal(steps.at(-1)?.text, "第 11 步");
});

test("findNativeSubagentId 从工具输出里取子代理会话 ID", () => {
  assert.equal(findNativeSubagentId({ subagent_id: CHILD_ID }), CHILD_ID);
  assert.equal(
    findNativeSubagentId({ result: { agentId: `agent-${OTHER_CHILD}` } }),
    OTHER_CHILD,
  );
  assert.equal(findNativeSubagentId({ output: "任务 123 已启动" }), null);
  assert.equal(findNativeSubagentId(null), null);
});

test("readAgySubagentTranscript 读取归属正确的子代理对话", () => {
  const home = tmpHome();
  seedShadowHome(home, [
    { id: PARENT_ID, parent: "", status: "CASCADE_RUN_STATUS_IDLE" },
    { id: CHILD_ID, parent: PARENT_ID, status: "CASCADE_RUN_STATUS_RUNNING" },
  ]);
  writeTranscript(home, CHILD_ID, SAMPLE_LINES);

  const transcript = readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID });
  assert.equal(transcript.status, "running");
  assert.equal(transcript.childId, CHILD_ID);
  assert.equal(transcript.steps.length, 4);
});

test("readAgySubagentTranscript 拒绝父会话不匹配的子代理", () => {
  const home = tmpHome();
  seedShadowHome(home, [{ id: CHILD_ID, parent: OTHER_CHILD, status: "CASCADE_RUN_STATUS_IDLE" }]);
  writeTranscript(home, CHILD_ID, SAMPLE_LINES);

  assert.throws(
    () => readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );
});

test("readAgySubagentTranscript 对非法 ID 与缺失记录给出明确错误", () => {
  const home = tmpHome();
  seedShadowHome(home, []);

  assert.throws(
    () => readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: "../../etc/passwd" }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "INVALID_ID",
  );
  assert.throws(
    () => readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "NOT_FOUND",
  );
});

test("readAgySubagentTranscript 拒绝把日志软链到影子 HOME 之外", () => {
  const home = tmpHome();
  seedShadowHome(home, [{ id: CHILD_ID, parent: PARENT_ID, status: "CASCADE_RUN_STATUS_IDLE" }]);
  const outside = path.join(tmpHome(), "outside.jsonl");
  fs.writeFileSync(outside, SAMPLE_LINES.join("\n"), "utf8");
  const dir = path.join(
    home,
    ".gemini",
    "antigravity-cli",
    "brain",
    CHILD_ID,
    ".system_generated",
    "logs",
  );
  fs.mkdirSync(dir, { recursive: true });
  fs.symlinkSync(outside, path.join(dir, "transcript.jsonl"));

  assert.throws(
    () => readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );
});
