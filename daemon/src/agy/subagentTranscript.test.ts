import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { createDirectoryLinkSync } from "../platform.ts";
import { canCreateFileSymlink } from "../testUtils.ts";

import {
  AgySubagentError,
  findNativeSubagentId,
  listAgySubagents,
  parseSubagentTranscript,
  parseSubagentTranscriptDetailed,
  readAgySubagentAsset,
  readAgySubagentTranscript,
} from "./subagentTranscript.ts";

const CHILD_ID = "9f149c1f-89e1-4d2d-bc97-689af66d6555";
const GRANDCHILD_ID = "d4e5f6a7-1234-4bcd-8ef0-112233445566";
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
  assert.equal(steps[3]?.toolArgs, "src/auth.ts");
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

test("findNativeSubagentId 从工具输出里取子代理会话 ID（优先识别 conversationId）", () => {
  assert.equal(findNativeSubagentId({ subagent_id: CHILD_ID }), CHILD_ID);
  assert.equal(
    findNativeSubagentId({ other: OTHER_CHILD, conversationId: CHILD_ID }),
    CHILD_ID,
  );
  assert.equal(
    findNativeSubagentId({ conversation_id: CHILD_ID.toUpperCase() }),
    CHILD_ID,
  );
  assert.equal(
    findNativeSubagentId({ result: { agentId: `agent-${OTHER_CHILD}` } }),
    OTHER_CHILD,
  );
  assert.equal(findNativeSubagentId([CHILD_ID]), CHILD_ID);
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

test("parseSubagentTranscriptDetailed 支持 SYSTEM_MESSAGE、并行工具防错位、在途 running 步、send_message 正文与遥测统计", () => {
  const lines = [
    JSON.stringify({
      step_index: 0,
      source: "SYSTEM_SDK",
      type: "SYSTEM_MESSAGE",
      status: "DONE",
      created_at: "2026-12-08T14:00:00.000Z",
      content: "[Message] timestamp=2026-12-08T14:00:00Z sender=7645736e-0115-406b-95d3-f554b686b353 content=请并行审计 auth.ts 与 db.ts",
    }),
    JSON.stringify({
      step_index: 1,
      source: "SYSTEM_SDK",
      type: "SYSTEM_MESSAGE",
      status: "DONE",
      content: "The following system message was injected by a PreInvocation hook: ignore me",
    }),
    JSON.stringify({
      step_index: 2,
      source: "MODEL",
      type: "PLANNER_RESPONSE",
      status: "DONE",
      created_at: "2026-12-08T14:00:02.000Z",
      model: "gemini-3-flash",
      input_tokens: 12000,
      cache_read_tokens: 9000,
      output_tokens: 350,
      tool_calls: [
        { name: "read_file", args: { Path: "src/auth.ts" } },
        { name: "send_message", args: { Recipient: PARENT_ID, Message: "已定位鉴权竞态根因" } },
        { name: "run_command", args: { CommandLine: "npm test" } },
      ],
    }),
    // 穿插一条非 MODEL 系统消息，绝不能把 pendingCalls 错位！
    JSON.stringify({
      step_index: 3,
      source: "SYSTEM_SDK",
      type: "SYSTEM_MESSAGE",
      status: "DONE",
      content: "[Message] timestamp=2026-12-08T14:00:03Z sender=parent content=顺便检查重试逻辑",
    }),
    JSON.stringify({
      step_index: 4,
      source: "MODEL",
      type: "GENERIC",
      status: "DONE",
      created_at: "2026-12-08T14:00:04.000Z",
      truncated_fields: ["content"],
      content: "auth.ts 内容片段",
    }),
    JSON.stringify({
      step_index: 5,
      source: "MODEL",
      type: "GENERIC",
      status: "DONE",
      created_at: "2026-12-08T14:00:06.000Z",
      content: "Message sent",
    }),
  ];

  const parsed = parseSubagentTranscriptDetailed(lines.join("\n"), "running");
  assert.equal(parsed.telemetry.model, "gemini-3-flash");
  assert.equal(parsed.telemetry.inputTokens, 12000);
  assert.equal(parsed.telemetry.cacheReadTokens, 9000);
  assert.equal(parsed.telemetry.outputTokens, 350);
  assert.equal(parsed.telemetry.durationMs, 6000);
  assert.equal(parsed.hasTruncatedSteps, true);

  // 确认：派发任务 + 穿插父消息 + 3 个工具（前 2 个严格对齐未错位，第 3 个在途 running）
  assert.equal(parsed.steps[0]?.kind, "user");
  assert.equal(parsed.steps[0]?.text, "请并行审计 auth.ts 与 db.ts");
  assert.equal(parsed.steps[1]?.kind, "user");
  assert.equal(parsed.steps[1]?.text, "顺便检查重试逻辑");

  const tools = parsed.steps.filter((s) => s.kind === "tool");
  assert.equal(tools.length, 3);
  assert.equal(tools[0]?.toolName, "read_file");
  assert.equal(tools[0]?.toolArgs, "src/auth.ts");
  assert.equal(tools[0]?.truncated, true);
  assert.equal(tools[1]?.toolName, "send_message");
  assert.equal(tools[1]?.toolArgs, "已定位鉴权竞态根因");
  assert.equal(tools[2]?.toolName, "run_command");
  assert.equal(tools[2]?.status, "running");
});

test("readAgySubagentTranscript 支持 full=true 读取 transcript_full.jsonl、大小写无关匹配与 killed/agent_name 字段", () => {
  const home = tmpHome();
  const cli = path.join(home, ".gemini", "antigravity-cli");
  fs.mkdirSync(path.join(cli, "brain"), { recursive: true });
  const db = new DatabaseSync(path.join(cli, "conversation_summaries.db"));
  db.exec(
    "CREATE TABLE conversation_summaries (conversation_id TEXT PRIMARY KEY, status TEXT, parent_conversation_id TEXT, title TEXT, agent_name TEXT, preview TEXT, step_count INTEGER, killed INTEGER, not_fully_idle INTEGER, last_modified_time TEXT)",
  );
  db.prepare(
    "INSERT INTO conversation_summaries VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
  ).run(
    CHILD_ID.toUpperCase(),
    "CASCADE_RUN_STATUS_IDLE",
    PARENT_ID.toUpperCase(),
    "",
    "research",
    "已完成审计",
    9,
    1,
    0,
    "2026-12-08T14:01:00Z",
  );
  db.close();

  const compactFile = writeTranscript(home, CHILD_ID, [
    JSON.stringify({ type: "USER_INPUT", content: "<USER_REQUEST>摘要指令</USER_REQUEST>", truncated_fields: ["content"] }),
  ]);
  fs.writeFileSync(
    path.join(path.dirname(compactFile), "transcript_full.jsonl"),
    JSON.stringify({ type: "USER_INPUT", content: "<USER_REQUEST>完整未截断指令正文</USER_REQUEST>" }),
    "utf8",
  );

  const compact = readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID });
  assert.equal(compact.status, "killed");
  assert.equal(compact.killed, true);
  assert.equal(compact.agentName, "research");
  assert.equal(compact.stepCount, 9);
  assert.equal(compact.hasTruncatedSteps, true);
  assert.equal(compact.fullLoaded, false);
  assert.equal(compact.steps[0]?.text, "摘要指令");

  const full = readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID, full: true });
  assert.equal(full.fullLoaded, true);
  assert.equal(full.steps[0]?.text, "完整未截断指令正文");

  const list = listAgySubagents({ homePath: home, parentId: PARENT_ID });
  assert.equal(list.length, 1);
  assert.equal(list[0]?.status, "killed");
  assert.equal(list[0]?.agentName, "research");
  assert.equal(list[0]?.stepCount, 9);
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
  const outsideDir = tmpHome();
  const outside = path.join(outsideDir, "transcript.jsonl");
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
  if (canCreateFileSymlink()) {
    fs.mkdirSync(dir, { recursive: true });
    fs.symlinkSync(outside, path.join(dir, "transcript.jsonl"));
  } else {
    fs.mkdirSync(path.dirname(dir), { recursive: true });
    createDirectoryLinkSync(outsideDir, dir);
  }

  assert.throws(
    () => readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );
});

test("parseSubagentTranscriptDetailed 支持 SYSTEM_MESSAGE、并行工具防错位、在途 running 步、send_message 正文与遥测统计", () => {
  const lines = [
    JSON.stringify({
      step_index: 0,
      source: "SYSTEM_SDK",
      type: "SYSTEM_MESSAGE",
      status: "DONE",
      created_at: "2026-12-08T14:00:00.000Z",
      content: "[Message] timestamp=2026-12-08T14:00:00Z sender=7645736e-0115-406b-95d3-f554b686b353 content=请并行审计 auth.ts 与 db.ts",
    }),
    JSON.stringify({
      step_index: 1,
      source: "SYSTEM_SDK",
      type: "SYSTEM_MESSAGE",
      status: "DONE",
      content: "The following system message was injected by a PreInvocation hook: ignore me",
    }),
    JSON.stringify({
      step_index: 2,
      source: "MODEL",
      type: "PLANNER_RESPONSE",
      status: "DONE",
      created_at: "2026-12-08T14:00:02.000Z",
      model: "gemini-3-flash",
      input_tokens: 12000,
      cache_read_tokens: 9000,
      output_tokens: 350,
      tool_calls: [
        { name: "read_file", args: { Path: "src/auth.ts" } },
        { name: "send_message", args: { Recipient: PARENT_ID, Message: "已定位鉴权竞态根因" } },
        { name: "run_command", args: { CommandLine: "npm test" } },
      ],
    }),
    // 穿插一条非 MODEL 系统消息，绝不能把 pendingCalls 错位！
    JSON.stringify({
      step_index: 3,
      source: "SYSTEM_SDK",
      type: "SYSTEM_MESSAGE",
      status: "DONE",
      content: "[Message] timestamp=2026-12-08T14:00:03Z sender=parent content=顺便检查重试逻辑",
    }),
    JSON.stringify({
      step_index: 4,
      source: "MODEL",
      type: "GENERIC",
      status: "DONE",
      created_at: "2026-12-08T14:00:04.000Z",
      truncated_fields: ["content"],
      content: "auth.ts 内容片段",
    }),
    JSON.stringify({
      step_index: 5,
      source: "MODEL",
      type: "GENERIC",
      status: "DONE",
      created_at: "2026-12-08T14:00:06.000Z",
      content: "Message sent",
    }),
  ];

  const parsed = parseSubagentTranscriptDetailed(lines.join("\n"), "running");
  assert.equal(parsed.telemetry.model, "gemini-3-flash");
  assert.equal(parsed.telemetry.inputTokens, 12000);
  assert.equal(parsed.telemetry.cacheReadTokens, 9000);
  assert.equal(parsed.telemetry.outputTokens, 350);
  assert.equal(parsed.telemetry.durationMs, 6000);
  assert.equal(parsed.hasTruncatedSteps, true);

  // 确认：派发任务 + 穿插父消息 + 3 个工具（前 2 个严格对齐未错位，第 3 个在途 running）
  assert.equal(parsed.steps[0]?.kind, "user");
  assert.equal(parsed.steps[0]?.text, "请并行审计 auth.ts 与 db.ts");
  assert.equal(parsed.steps[1]?.kind, "user");
  assert.equal(parsed.steps[1]?.text, "顺便检查重试逻辑");

  const tools = parsed.steps.filter((s) => s.kind === "tool");
  assert.equal(tools.length, 3);
  assert.equal(tools[0]?.toolName, "read_file");
  assert.equal(tools[0]?.toolArgs, "src/auth.ts");
  assert.equal(tools[0]?.truncated, true);
  assert.equal(tools[1]?.toolName, "send_message");
  assert.equal(tools[1]?.toolArgs, "已定位鉴权竞态根因");
  assert.equal(tools[2]?.toolName, "run_command");
  assert.equal(tools[2]?.status, "running");
});

test("readAgySubagentTranscript 支持 full=true 读取 transcript_full.jsonl、大小写无关匹配与 killed/agent_name 字段", () => {
  const home = tmpHome();
  const cli = path.join(home, ".gemini", "antigravity-cli");
  fs.mkdirSync(path.join(cli, "brain"), { recursive: true });
  const db = new DatabaseSync(path.join(cli, "conversation_summaries.db"));
  db.exec(
    "CREATE TABLE conversation_summaries (conversation_id TEXT PRIMARY KEY, status TEXT, parent_conversation_id TEXT, title TEXT, agent_name TEXT, preview TEXT, step_count INTEGER, killed INTEGER, not_fully_idle INTEGER, last_modified_time TEXT)",
  );
  db.prepare(
    "INSERT INTO conversation_summaries VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
  ).run(
    CHILD_ID.toUpperCase(),
    "CASCADE_RUN_STATUS_IDLE",
    PARENT_ID.toUpperCase(),
    "",
    "research",
    "已完成审计",
    9,
    1,
    0,
    "2026-12-08T14:01:00Z",
  );
  db.close();

  const compactFile = writeTranscript(home, CHILD_ID, [
    JSON.stringify({ type: "USER_INPUT", content: "<USER_REQUEST>摘要指令</USER_REQUEST>", truncated_fields: ["content"] }),
  ]);
  fs.writeFileSync(
    path.join(path.dirname(compactFile), "transcript_full.jsonl"),
    JSON.stringify({ type: "USER_INPUT", content: "<USER_REQUEST>完整未截断指令正文</USER_REQUEST>" }),
    "utf8",
  );

  const compact = readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID });
  assert.equal(compact.status, "killed");
  assert.equal(compact.killed, true);
  assert.equal(compact.agentName, "research");
  assert.equal(compact.stepCount, 9);
  assert.equal(compact.hasTruncatedSteps, true);
  assert.equal(compact.fullLoaded, false);
  assert.equal(compact.steps[0]?.text, "摘要指令");

  const full = readAgySubagentTranscript({ homePath: home, parentId: PARENT_ID, childId: CHILD_ID, full: true });
  assert.equal(full.fullLoaded, true);
  assert.equal(full.steps[0]?.text, "完整未截断指令正文");

  const list = listAgySubagents({ homePath: home, parentId: PARENT_ID });
  assert.equal(list.length, 1);
  assert.equal(list[0]?.status, "killed");
  assert.equal(list[0]?.agentName, "research");
  assert.equal(list[0]?.stepCount, 9);
});

test("readAgySubagentAsset 支持按文件名和绝对路径读取父/子 brain 目录内图片", () => {
  const home = tmpHome();
  seedShadowHome(home, [
    { id: PARENT_ID, parent: "", status: "CASCADE_RUN_STATUS_IDLE" },
    { id: CHILD_ID, parent: PARENT_ID, status: "CASCADE_RUN_STATUS_IDLE" },
  ]);
  const parentBrain = path.join(home, ".gemini", "antigravity-cli", "brain", PARENT_ID);
  const childBrain = path.join(home, ".gemini", "antigravity-cli", "brain", CHILD_ID);
  fs.mkdirSync(parentBrain, { recursive: true });
  fs.mkdirSync(childBrain, { recursive: true });

  const jpgBytes = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10]);
  const pngBytes = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
  const parentImg = path.join(parentBrain, "hakimi_avatar.jpg");
  const childImg = path.join(childBrain, "preview.png");
  fs.writeFileSync(parentImg, jpgBytes);
  fs.writeFileSync(childImg, pngBytes);

  const byName = readAgySubagentAsset({
    homePath: home,
    parentId: PARENT_ID,
    childId: CHILD_ID,
    assetPath: "hakimi_avatar.jpg",
  });
  assert.equal(byName.mimeType, "image/jpeg");
  assert.equal(byName.fileName, "hakimi_avatar.jpg");
  assert.deepEqual(byName.buffer, jpgBytes);

  const byAbs = readAgySubagentAsset({
    homePath: home,
    parentId: PARENT_ID,
    childId: CHILD_ID,
    assetPath: childImg,
  });
  assert.equal(byAbs.mimeType, "image/png");
  assert.equal(byAbs.fileName, "preview.png");
  assert.deepEqual(byAbs.buffer, pngBytes);
});

test("readAgySubagentAsset 拒绝路径穿越、非图片扩展名、软链逃逸与跨会话越权", () => {
  const home = tmpHome();
  seedShadowHome(home, [
    { id: PARENT_ID, parent: "", status: "CASCADE_RUN_STATUS_IDLE" },
    { id: CHILD_ID, parent: PARENT_ID, status: "CASCADE_RUN_STATUS_IDLE" },
    { id: OTHER_CHILD, parent: GRANDCHILD_ID, status: "CASCADE_RUN_STATUS_IDLE" },
  ]);
  const childBrain = path.join(home, ".gemini", "antigravity-cli", "brain", CHILD_ID);
  fs.mkdirSync(childBrain, { recursive: true });
  fs.writeFileSync(path.join(childBrain, "transcript.jsonl"), "secret", "utf8");

  const outsideDir = tmpHome();
  const outsideImg = path.join(outsideDir, "escape.png");
  fs.writeFileSync(outsideImg, Buffer.from([0x89, 0x50, 0x4e, 0x47]));
  let escapeAssetPath = "escape_link.png";
  if (canCreateFileSymlink()) {
    fs.symlinkSync(outsideImg, path.join(childBrain, "escape_link.png"));
  } else {
    createDirectoryLinkSync(outsideDir, path.join(childBrain, "escape_dir"));
    escapeAssetPath = path.join(childBrain, "escape_dir", "escape.png");
  }

  // 1) 路径穿越
  assert.throws(
    () =>
      readAgySubagentAsset({
        homePath: home,
        parentId: PARENT_ID,
        childId: CHILD_ID,
        assetPath: "../../etc/passwd.png",
      }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );

  // 2) 非图片扩展名
  assert.throws(
    () =>
      readAgySubagentAsset({
        homePath: home,
        parentId: PARENT_ID,
        childId: CHILD_ID,
        assetPath: "transcript.jsonl",
      }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );

  // 3) 软链逃逸到 brain 之外
  assert.throws(
    () =>
      readAgySubagentAsset({
        homePath: home,
        parentId: PARENT_ID,
        childId: CHILD_ID,
        assetPath: escapeAssetPath,
      }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );

  // 4) 跨会话越权
  assert.throws(
    () =>
      readAgySubagentAsset({
        homePath: home,
        parentId: PARENT_ID,
        childId: OTHER_CHILD,
        assetPath: escapeAssetPath,
      }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "FORBIDDEN",
  );

  // 5) 不存在的文件返回 NOT_FOUND
  assert.throws(
    () =>
      readAgySubagentAsset({
        homePath: home,
        parentId: PARENT_ID,
        childId: CHILD_ID,
        assetPath: "missing.jpg",
      }),
    (err: unknown) => err instanceof AgySubagentError && err.code === "NOT_FOUND",
  );
});
