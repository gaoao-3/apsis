import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import {
  applyClaudeStreamEvent,
  applyCodexStreamEvent,
  buildClaudeExecArgs,
  buildCodexExecArgs,
  CliHarnessSessionManager,
  type HarnessTurnAccumulator,
} from "./CliHarnessSessionManager.ts";

function makeAcc(): HarnessTurnAccumulator {
  return {
    messageId: "msg-1",
    startedAt: Date.now() - 1000,
    firstTokenAt: null,
    sessionId: null,
    modelId: null,
    text: "",
    thinking: "",
    sawStreamTextDelta: false,
    sawStreamThinkingDelta: false,
    toolCalls: new Map(),
    toolStartedAt: new Map(),
    todos: null,
    usage: null,
    errorText: null,
  };
}

function makeHarnessEnv(overrides: { claudeBin?: string; codexBin?: string } = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-harness-test-"));
  const db = new KeyCodeDatabase(path.join(dir, "db.sqlite"));
  const events: Array<{ scope: "all" | "thread"; threadId?: string; event: { type: string; payload: unknown } }> = [];
  const bus: DaemonEventBus = {
    broadcastAll: (event) => events.push({ scope: "all", event }),
    broadcastThread: (threadId, event) => events.push({ scope: "thread", threadId, event }),
  };
  const config: DaemonConfig = {
    dataDir: dir,
    dbPath: path.join(dir, "db.sqlite"),
    sessionsDir: path.join(dir, "sessions"),
    worktreesDir: path.join(dir, "worktrees"),
    uploadsDir: path.join(dir, "uploads"),
    host: "127.0.0.1",
    port: 3888,
    piBin: "pi",
    agyBin: "agy",
    claudeBin: overrides.claudeBin ?? "claude",
    codexBin: overrides.codexBin ?? "codex",
    agyAccountsDir: path.join(dir, "accounts"),
    agyDisabledAccountsDir: path.join(dir, "disabled"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 120_000,
  };
  const channels = new ChannelRegistry(config, db);
  const manager = new CliHarnessSessionManager(config, db, bus, channels);
  return {
    dir,
    db,
    events,
    channels,
    manager,
    cleanup: () => {
      manager.shutdown();
      db.sqlite.close();
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

test("buildClaudeExecArgs 与 buildCodexExecArgs 正确构造首次与 resume 参数", () => {
  const claudeFresh = buildClaudeExecArgs({
    sessionId: null,
    modelId: "claude-sonnet-4-6",
    mode: "acceptEdits",
    permission: "follow",
    systemPromptAppend: "custom note",
    extraArgs: ["--max-turns", "10"],
  });
  assert.ok(claudeFresh.includes("-p"));
  assert.ok(claudeFresh.includes("stream-json"));
  assert.ok(claudeFresh.includes("--model"));
  assert.ok(claudeFresh.includes("claude-sonnet-4-6"));
  assert.ok(claudeFresh.includes("--permission-mode"));
  assert.ok(claudeFresh.includes("acceptEdits"));
  assert.ok(claudeFresh.includes("--append-system-prompt"));
  assert.ok(!claudeFresh.includes("--resume"));

  const claudeResume = buildClaudeExecArgs({
    sessionId: "sess_claude_99",
    modelId: null,
    mode: "default",
    permission: "auto",
    systemPromptAppend: "ignored on resume",
    extraArgs: [],
  });
  assert.ok(claudeResume.includes("--resume"));
  assert.ok(claudeResume.includes("sess_claude_99"));
  assert.ok(claudeResume.includes("--dangerously-skip-permissions"));
  assert.ok(!claudeResume.includes("--append-system-prompt"));

  const codexFresh = buildCodexExecArgs({
    sessionId: null,
    cwd: "/tmp/repo",
    modelId: "gpt-5.3-codex",
    thinkingLevel: "high",
    mode: "full-auto",
    permission: "follow",
    extraArgs: [],
  });
  assert.equal(codexFresh[0], "exec");
  assert.ok(codexFresh.includes("--json"));
  assert.ok(codexFresh.includes("--full-auto"));
  assert.ok(codexFresh.includes("model_reasoning_effort=high"));
  assert.equal(codexFresh[codexFresh.length - 1], "-");

  const codexResume = buildCodexExecArgs({
    sessionId: "thread_codex_42",
    cwd: "/tmp/repo",
    modelId: "gpt-5.4",
    thinkingLevel: "xhigh",
    mode: "yolo",
    permission: "auto",
    extraArgs: [],
  });
  assert.deepEqual(codexResume.slice(0, 3), ["exec", "resume", "thread_codex_42"]);
  assert.ok(codexResume.includes("--dangerously-bypass-approvals-and-sandbox"));
  assert.ok(codexResume.includes("model_reasoning_effort=xhigh"));
});

test("applyClaudeStreamEvent 解析流式增量、工具调用、TodoWrite 与账单用量", () => {
  const acc = makeAcc();
  applyClaudeStreamEvent(acc, { type: "system", subtype: "init", session_id: "c_1", model: "claude-sonnet-4-6" });
  applyClaudeStreamEvent(acc, {
    type: "stream_event",
    event: { type: "content_block_delta", delta: { type: "thinking_delta", thinking: "分析代码中" } },
  });
  applyClaudeStreamEvent(acc, {
    type: "stream_event",
    event: { type: "content_block_delta", delta: { type: "text_delta", text: "你好，" } },
  });
  applyClaudeStreamEvent(acc, {
    type: "stream_event",
    event: { type: "content_block_delta", delta: { type: "text_delta", text: "世界" } },
  });
  const todoRes = applyClaudeStreamEvent(acc, {
    type: "assistant",
    message: {
      content: [
        {
          type: "tool_use",
          id: "tu_1",
          name: "TodoWrite",
          input: {
            todos: [
              { content: "修好 agy ask", status: "completed" },
              { content: "适配 codex", status: "in_progress" },
            ],
          },
        },
      ],
    },
  });
  assert.equal(todoRes.todosUpdated, true);
  assert.equal(acc.todos?.length, 2);
  applyClaudeStreamEvent(acc, {
    type: "user",
    message: {
      content: [{ type: "tool_result", tool_use_id: "tu_1", content: "ok", is_error: false }],
    },
  });
  applyClaudeStreamEvent(acc, {
    type: "result",
    session_id: "c_1",
    total_cost_usd: 0.042,
    usage: {
      input_tokens: 1000,
      cache_read_input_tokens: 4000,
      cache_creation_input_tokens: 200,
      output_tokens: 350,
    },
  });

  assert.equal(acc.sessionId, "c_1");
  assert.equal(acc.text, "你好，世界");
  assert.equal(acc.thinking, "分析代码中");
  assert.equal(acc.toolCalls.get("tu_1")?.status, "completed");
  assert.equal(acc.usage?.inputTokens, 5200);
  assert.equal(acc.usage?.cachedTokens, 4000);
  assert.equal(acc.usage?.costUsd, 0.042);
});

test("applyCodexStreamEvent 解析 thread.started、命令/文件变更、todo_list 与 usage", () => {
  const acc = makeAcc();
  applyCodexStreamEvent(acc, { type: "thread.started", thread_id: "0199-codex-1" });
  applyCodexStreamEvent(acc, {
    type: "item.completed",
    item: { id: "r1", type: "reasoning", text: "先跑测试" },
  });
  applyCodexStreamEvent(acc, {
    type: "item.completed",
    item: {
      id: "cmd1",
      type: "command_execution",
      command: "npm test",
      aggregated_output: "all passed",
      exit_code: 0,
      status: "completed",
    },
  });
  const todoRes = applyCodexStreamEvent(acc, {
    type: "item.completed",
    item: {
      id: "td1",
      type: "todo_list",
      items: [
        { text: "读取文件", completed: true },
        { text: "提交修改", completed: false },
      ],
    },
  });
  applyCodexStreamEvent(acc, {
    type: "item.completed",
    item: { id: "m1", type: "agent_message", text: "全部完成！" },
  });
  applyCodexStreamEvent(acc, {
    type: "turn.completed",
    usage: { input_tokens: 8000, cached_input_tokens: 6000, output_tokens: 500 },
  });

  assert.equal(acc.sessionId, "0199-codex-1");
  assert.equal(acc.thinking, "先跑测试");
  assert.equal(acc.text, "全部完成！");
  assert.equal(acc.toolCalls.get("cmd1")?.toolName, "bash");
  assert.equal(acc.toolCalls.get("cmd1")?.status, "completed");
  assert.equal(todoRes.todosUpdated, true);
  assert.equal(acc.todos?.length, 2);
  assert.equal(acc.usage?.cachedTokens, 6000);
});

test("CliHarnessSessionManager 端到端驱动伪造 claude 与 codex 进程并跨轮自动 resume", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-fake-cli-"));
  const claudeLog = path.join(dir, "claude-args.json");
  const codexLog = path.join(dir, "codex-args.json");
  const fakeClaude = path.join(dir, "fake-claude.mjs");
  const fakeCodex = path.join(dir, "fake-codex.mjs");

  fs.writeFileSync(
    fakeClaude,
    `#!/usr/bin/env node
import fs from "node:fs";
const args = process.argv.slice(2);
const prev = fs.existsSync(${JSON.stringify(claudeLog)}) ? JSON.parse(fs.readFileSync(${JSON.stringify(claudeLog)}, "utf8")) : [];
prev.push(args);
fs.writeFileSync(${JSON.stringify(claudeLog)}, JSON.stringify(prev));
console.log(JSON.stringify({ type: "system", subtype: "init", session_id: "claude_sess_abc", model: "claude-sonnet-4-6" }));
console.log(JSON.stringify({ type: "stream_event", event: { type: "content_block_delta", delta: { type: "text_delta", text: "Claude 回复 #" + prev.length } } }));
console.log(JSON.stringify({ type: "result", session_id: "claude_sess_abc", total_cost_usd: 0.01, usage: { input_tokens: 200, cache_read_input_tokens: 100, output_tokens: 40 } }));
`,
    { mode: 0o755 },
  );

  fs.writeFileSync(
    fakeCodex,
    `#!/usr/bin/env node
import fs from "node:fs";
const args = process.argv.slice(2);
const prev = fs.existsSync(${JSON.stringify(codexLog)}) ? JSON.parse(fs.readFileSync(${JSON.stringify(codexLog)}, "utf8")) : [];
prev.push(args);
fs.writeFileSync(${JSON.stringify(codexLog)}, JSON.stringify(prev));
console.log(JSON.stringify({ type: "thread.started", thread_id: "codex_thread_xyz" }));
console.log(JSON.stringify({ type: "item.completed", item: { id: "m1", type: "agent_message", text: "Codex 回复 #" + prev.length } }));
console.log(JSON.stringify({ type: "turn.completed", usage: { input_tokens: 500, cached_input_tokens: 200, output_tokens: 80 } }));
`,
    { mode: 0o755 },
  );

  const env = makeHarnessEnv({ claudeBin: fakeClaude, codexBin: fakeCodex });
  try {
    const waitIdle = async (threadId: string) => {
      for (let i = 0; i < 100; i++) {
        const s = env.db.getThreadSummary(threadId);
        if (s && s.status !== "running") return s;
        await new Promise((r) => setTimeout(r, 30));
      }
      throw new Error("timeout waiting for harness turn");
    };

    // 1. Claude Code 2 轮对话验证自动 --resume
    const cThread = env.db.createThread({
      projectId: null,
      title: "新会话",
      cwd: dir,
      engine: "claude",
      channelId: "claude",
    });
    await env.manager.sendMessage({ threadId: cThread.id, text: "第一句", mode: "auto" });
    const afterC1 = await waitIdle(cThread.id);
    assert.equal(afterC1.status, "idle");
    assert.equal(afterC1.harnessSessionId, "claude_sess_abc");

    await env.manager.sendMessage({ threadId: cThread.id, text: "第二句", mode: "auto" });
    const afterC2 = await waitIdle(cThread.id);
    assert.equal(afterC2.status, "idle");
    const cArgs = JSON.parse(fs.readFileSync(claudeLog, "utf8")) as string[][];
    assert.equal(cArgs.length, 2);
    assert.ok(cArgs[1]!.includes("--resume") && cArgs[1]!.includes("claude_sess_abc"));

    // 2. Codex CLI 2 轮对话验证自动 exec resume
    const xThread = env.db.createThread({
      projectId: null,
      title: "新会话",
      cwd: dir,
      engine: "codex",
      channelId: "codex",
    });
    await env.manager.sendMessage({ threadId: xThread.id, text: "hello codex", mode: "auto" });
    const afterX1 = await waitIdle(xThread.id);
    assert.equal(afterX1.status, "idle");
    assert.equal(afterX1.harnessSessionId, "codex_thread_xyz");

    await env.manager.sendMessage({ threadId: xThread.id, text: "second turn", mode: "auto" });
    const afterX2 = await waitIdle(xThread.id);
    assert.equal(afterX2.status, "idle");
    const xArgs = JSON.parse(fs.readFileSync(codexLog, "utf8")) as string[][];
    assert.equal(xArgs.length, 2);
    assert.deepEqual(xArgs[1]!.slice(0, 3), ["exec", "resume", "codex_thread_xyz"]);
  } finally {
    env.cleanup();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
