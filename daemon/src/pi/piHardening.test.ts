import assert from "node:assert/strict";
import test from "node:test";

import { matchPendingRpcResponseId, PiByteLineFramer } from "./PiRpcProcess.ts";
import {
  clearAgentEndFallbackTimer,
  handleAgentEnd,
  handleAgentSettled,
  handleAgentStart,
  handleTurnStart,
} from "./handlers/agentLifecycle.ts";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  buildPiCodeActionEnrichment,
  parsePiDiffString,
} from "./codeActionMeta.ts";
import {
  buildPiSubagentSummaries,
  buildPiSubagentTranscript,
  collectPiSubagentsFromMessages,
  parsePiSubagentOutputJsonl,
  type ExtractedPiSubagentEvent,
  type PiSubagentTrackedRecord,
  upsertTrackedPiSubagent,
} from "./subagentTracker.ts";
import { applyTodoToolCall } from "./todoProjector.ts";
import { handleToolEnd, handleToolStart } from "./handlers/tools.ts";
import { handleExtensionUiRequest } from "./handlers/interaction.ts";
import { handleMessageEnd } from "./handlers/messageEnd.ts";
import { calibrateStreamSnapshot, handleMessageStart, handleMessageUpdate } from "./handlers/streaming.ts";
import { ingestUsage } from "./usageTracker.ts";
import type { ContextStats, TodoItem } from "../types.ts";
import type { PiEventRuntime } from "./runtime.ts";
import type { ManagedSession } from "./sessionState.ts";
import {
  parsePiCompactCommand,
  sanitizePiOneShotError,
  withPiBuiltinSlashCommands,
} from "./modelCatalog.ts";
import {
  formatPiAutoRetryEndNotice,
  formatPiAutoRetryStartNotice,
  formatPiCompactionEndNotice,
  formatPiExtensionErrorNotice,
  formatPiNotifyMessage,
  normalizePiUiOptions,
  parsePiUiTimeoutMs,
} from "./handlers/interaction.ts";

test("PiByteLineFramer splits strictly on LF, preserves U+2028/U+2029, and strips trailing CR", () => {
  const framer = new PiByteLineFramer(1024);
  const first = framer.push(Buffer.from('{"a":"hi\u2028there"}\r', "utf8"));
  assert.deepEqual(first.lines, []);
  assert.deepEqual(first.droppedBytes, []);

  const second = framer.push(Buffer.from('\n\n{"b":"\u2029end"}\r\n', "utf8"));
  assert.deepEqual(second.droppedBytes, []);
  assert.deepEqual(second.lines, ['{"a":"hi\u2028there"}', '{"b":"\u2029end"}']);
});

test("PiByteLineFramer drops oversized records until LF and recovers cleanly", () => {
  const framer = new PiByteLineFramer(16);
  const p1 = framer.push(Buffer.from("0123456789abcdef"));
  assert.deepEqual(p1.lines, []);
  assert.deepEqual(p1.droppedBytes, []);

  const p2 = framer.push(Buffer.from("X")); // exceeds 16 bytes
  assert.deepEqual(p2.lines, []);
  assert.deepEqual(p2.droppedBytes, []);

  const p3 = framer.push(Buffer.from('YZ\n{"ok":true}\n'));
  assert.deepEqual(p3.droppedBytes, [19]);
  assert.deepEqual(p3.lines, ['{"ok":true}']);
});

test("formatPiNotifyMessage handles plain, titled, typed, empty, and oversized messages", () => {
  assert.equal(formatPiNotifyMessage({ method: "notify", message: "  Saved  " }), "Saved");
  assert.equal(
    formatPiNotifyMessage({ method: "notify", title: "Hook", message: "Done" }),
    "Hook：Done",
  );
  assert.equal(
    formatPiNotifyMessage({ method: "notify", notifyType: "error", message: "Boom" }),
    "⚠️ Boom",
  );
  assert.equal(
    formatPiNotifyMessage({ method: "notify", notifyType: "warning", message: "Heads up" }),
    "ℹ️ Heads up",
  );
  assert.equal(formatPiNotifyMessage({ method: "notify", message: "   " }), null);
  assert.equal(
    formatPiNotifyMessage({ method: "notify", message: "x".repeat(3_000) })?.length,
    2_000,
  );
});

test("formatPiCompactionEndNotice covers completed, aborted, and failed compactions", () => {
  assert.match(
    formatPiCompactionEndNotice({
      result: { tokensBefore: 12000, estimatedTokensAfter: 3000 },
    }) ?? "",
    /12,000.*3,000 tokens/,
  );
  assert.equal(
    formatPiCompactionEndNotice({ result: null, aborted: true }),
    "上下文压缩已取消",
  );
  assert.equal(
    formatPiCompactionEndNotice({ result: null, errorMessage: "Disk full" }),
    "⚠️ 上下文压缩失败：Disk full",
  );
});

test("auto retry and extension error formatters produce concise notices", () => {
  assert.equal(
    formatPiAutoRetryStartNotice({
      attempt: 1,
      maxAttempts: 3,
      delayMs: 2500,
      errorMessage: "429 Too Many Requests",
    }),
    "⏳ 请求异常，正在自动重试（第 1/3 次，2.5s 后）：429 Too Many Requests",
  );
  assert.deepEqual(formatPiAutoRetryEndNotice({ success: true, attempt: 2 }), {
    ok: true,
    text: "自动重试已恢复（第 2 次）",
    errorMessage: null,
  });
  assert.deepEqual(
    formatPiAutoRetryEndNotice({ success: false, attempt: 3, finalError: "Gateway timeout" }),
    {
      ok: false,
      text: "⚠️ 自动重试失败（共 3 次）：Gateway timeout",
      errorMessage: "Gateway timeout",
    },
  );
  assert.equal(
    formatPiExtensionErrorNotice({
      extensionPath: "/home/user/.pi/ext/my-hook.ts",
      error: "TypeError: boom",
    }),
    "⚠️ 扩展异常（my-hook.ts）：TypeError: boom",
  );
  assert.equal(formatPiExtensionErrorNotice({ extensionPath: "x.ts" }), null);
});

test("parsePiCompactCommand and withPiBuiltinSlashCommands handle /compact and custom instructions", () => {
  assert.deepEqual(parsePiCompactCommand("/compact"), {});
  assert.deepEqual(parsePiCompactCommand("  /compact   "), {});
  assert.deepEqual(parsePiCompactCommand("/compact keep API contract"), {
    customInstructions: "keep API contract",
  });
  assert.equal(parsePiCompactCommand("/compactor"), null);
  assert.equal(parsePiCompactCommand("please compact"), null);

  const merged = withPiBuiltinSlashCommands([
    { name: "git", description: "Git helper", source: "extension" },
    { name: "compact", description: "Old", source: "extension" },
  ]);
  assert.equal(merged[0]?.name, "compact");
  assert.equal(merged[0]?.source, "builtin");
  assert.equal(merged.length, 2);
});

test("calibrateStreamSnapshot replaces only the current assistant segment safely", () => {
  assert.equal(
    calibrateStreamSnapshot("step1\nhel", 6, "hello world", 0),
    "step1\nhello world",
  );
  // Multi-block contentIndex > 0 must not clobber block 0
  assert.equal(
    calibrateStreamSnapshot("block0", 0, "block1", 1),
    "block0",
  );
  // Empty snapshot must not wipe already streamed text
  assert.equal(
    calibrateStreamSnapshot("partial", 0, "", 0),
    "partial",
  );
});

test("normalizePiUiOptions and parsePiUiTimeoutMs handle Pi ask payloads safely", () => {
  assert.deepEqual(
    normalizePiUiOptions([
      "Yes",
      { label: "Skip tests", value: "skip" },
      { value: "fallback-val" },
      { bogus: true },
      "",
      42,
    ]),
    ["Yes", "Skip tests", "fallback-val", "42"],
  );
  assert.deepEqual(normalizePiUiOptions(null), []);

  assert.equal(parsePiUiTimeoutMs(undefined), null);
  assert.equal(parsePiUiTimeoutMs(0), null);
  assert.equal(parsePiUiTimeoutMs(-100), 0);
  assert.equal(parsePiUiTimeoutMs(30_000.8), 30_000);
});

test("sanitizePiOneShotError redacts raw provider error bodies and keeps HTTP status", () => {
  assert.equal(
    sanitizePiOneShotError("401 Unauthorized: invalid key sk-secret-123456"),
    "Pi 标题生成失败（HTTP 401）",
  );
  assert.equal(
    sanitizePiOneShotError("503 Service Unavailable"),
    "Pi 标题生成失败（HTTP 503）",
  );
  assert.equal(
    sanitizePiOneShotError("Authorization Bearer secret-token failed"),
    "Pi 标题生成失败：模型服务返回错误",
  );
  assert.equal(sanitizePiOneShotError(null), "Pi 标题生成失败：模型服务返回错误");
});

test("matchPendingRpcResponseId matches exact id first and falls back to command name for Pi 0.73.x", () => {
  const pending = new Map<string, { readonly command: string }>([
    ["kc_1", { command: "get_state" }],
    ["kc_2", { command: "get_available_thinking_levels" }],
    ["kc_3", { command: "set_model" }],
  ]);

  assert.equal(matchPendingRpcResponseId(pending, { type: "response", id: "kc_3" }), "kc_3");
  assert.equal(matchPendingRpcResponseId(pending, { type: "response", id: "missing" }), null);
  assert.equal(
    matchPendingRpcResponseId(pending, {
      type: "response",
      command: "get_available_thinking_levels",
      success: false,
      error: "Unknown command: get_available_thinking_levels",
    }),
    "kc_2",
  );
  assert.equal(
    matchPendingRpcResponseId(pending, {
      type: "response",
      command: "nonexistent",
    }),
    null,
  );
});

test("agent_end fallback settles Pi 0.73.x once and deduplicates native agent_settled", async () => {
  const settledCalls: string[] = [];
  const rt = {
    db: {
      updateThread: () => {},
      getThreadSummary: () => ({ id: "t1", lastError: null, pendingRequest: null, latestAssistantPreview: "ok" }),
      clearPendingRequestsForThread: () => {},
    },
    bus: {
      broadcastAll: () => {},
      broadcastThread: () => {},
    },
    broadcastShellSnapshot: () => {},
    commitActiveAssistantTurn: () => {},
    clearPendingRequestTimers: () => {},
    emitSnapshotAndSettled: (_tid: string, kind: string) => {
      settledCalls.push(kind);
    },
    refreshContextFromStats: () => {},
  } as unknown as PiEventRuntime;

  const managed = {
    threadId: "t1",
    channelId: "pi",
    proc: {} as ManagedSession["proc"],
    cwd: "/tmp",
    contextWindow: 0,
    activeTurn: null,
    availableThinkingLevels: ["off", "low"],
    nativeCompacting: false,
    heldPrompts: [],
    lastActivityAt: 0,
    streamFlushTimer: null,
    lastStderr: null,
  } as ManagedSession;

  try {
    // 1. Pi 0.73.x: only agent_end fires -> fallback settles exactly once
    handleAgentStart(rt, managed);
    handleAgentEnd(rt, managed);
    await new Promise((r) => setTimeout(r, 220));
    assert.deepEqual(settledCalls, ["completed"]);

    // 2. Native agent_settled after start + end must NOT double-settle
    handleAgentStart(rt, managed);
    handleAgentEnd(rt, managed);
    handleAgentSettled(rt, managed, {});
    await new Promise((r) => setTimeout(r, 220));
    assert.deepEqual(settledCalls, ["completed", "completed"]);

    // 3. Once sawAgentSettled is true, agent_end alone does not trigger fallback
    handleAgentStart(rt, managed);
    handleAgentEnd(rt, managed);
    await new Promise((r) => setTimeout(r, 220));
    assert.deepEqual(settledCalls, ["completed", "completed"]);
  } finally {
    clearAgentEndFallbackTimer(managed);
  }
});

test("Pi streaming lifecycle measures TTFT and speedTps into ContextStats and committed usage", () => {
  let savedStats: ContextStats = {
    contextTokens: 0,
    contextWindow: 200_000,
    contextPercent: 0,
    turnInputTokens: 0,
    turnCachedTokens: 0,
    turnCacheHitRate: 0,
    totalInputTokens: 0,
    totalCachedTokens: 0,
    totalOutputTokens: 0,
    cumulativeCacheHitRate: 0,
    totalCostUsd: 0,
  };
  let committedMsgUsage: Record<string, unknown> | null = null;
  const origDateNow = Date.now;
  let clock = 1_700_000_000_000;
  Date.now = () => clock;

  try {
    const rt = {
      db: {
        getThreadSummary: () => ({ id: "t-ttft", provider: "anthropic", modelId: "claude-sonnet-4-6" }),
        getContextStats: () => savedStats,
        setContextStats: (_tid: string, st: ContextStats) => {
          savedStats = st;
        },
        listMessagesTail: () => [],
        updateThread: () => {},
      },
      bus: {
        broadcastAll: () => {},
        broadcastThread: () => {},
      },
      getCachedModels: () => [],
      scheduleStreamFlush: () => {},
      flushStreamNow: () => {},
      ingestUsage: (m: ManagedSession, u: Record<string, unknown>, commit: boolean) =>
        ingestUsage(rt, m, u, commit),
      commitActiveAssistantTurn: (m: ManagedSession) => {
        committedMsgUsage = m.activeTurn?.lastUsage ?? null;
        m.activeTurn = null;
      },
    } as unknown as PiEventRuntime;

    const managed = {
      threadId: "t-ttft",
      channelId: "pi",
      proc: {} as ManagedSession["proc"],
      cwd: "/tmp",
      contextWindow: 200_000,
      activeTurn: null,
      availableThinkingLevels: ["off", "low"],
      nativeCompacting: false,
      heldPrompts: [],
      lastActivityAt: 0,
      streamFlushTimer: null,
      lastStderr: null,
    } as ManagedSession;

    // 1. Request starts at t=0
    handleTurnStart(rt, managed);
    // 2. Provider SSE headers arrive at t=+120ms -> message_start preserves turn_start anchor
    clock += 120;
    handleMessageStart(rt, managed, { message: { role: "assistant" } });
    // 3. First substantive delta arrives at t=+850ms
    clock += 730;
    handleMessageUpdate(rt, managed, {
      assistantMessageEvent: { type: "thinking_delta", delta: "let me check" },
    });
    // 4. Subsequent text delta does NOT overwrite firstTokenAt
    clock += 500;
    handleMessageUpdate(rt, managed, {
      assistantMessageEvent: { type: "text_delta", delta: "Done." },
    });
    // 5. Message finishes at t=+1850ms (1000ms streaming for 80 output tokens => 80 tok/s)
    clock += 500;
    handleMessageEnd(rt, managed, {
      message: {
        role: "assistant",
        stopReason: "stop",
        usage: { input: 2000, cacheRead: 1000, output: 80, totalTokens: 3080, cost: { total: 0.01 } },
      },
    });

    assert.equal(savedStats.lastTurnTtftMs, 850);
    assert.equal(savedStats.lastTurnSpeedTps, 80);
    assert.ok(committedMsgUsage);
    assert.equal((committedMsgUsage as { ttftMs?: number }).ttftMs, 850);
    assert.equal((committedMsgUsage as { speedTps?: number }).speedTps, 80);
  } finally {
    Date.now = origDateNow;
  }
});

test("Pi 0.73.x edit/write tools enrich Hub-aligned codeAction metadata & unified diff lines", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-pi-diff-"));
  const existingFile = path.join(tmpDir, "calc.ts");
  fs.writeFileSync(existingFile, "export const a = 1;\nexport const b = 2;\n", "utf8");

  try {
    // 1. Parse Pi 0.73 EditToolDetails.diff numbered format
    const parsed = parsePiDiffString(" 1 export const a = 1;\n-2 export const b = 2;\n+2 export const b = 42;\n+3 export const c = 3;\n");
    assert.equal(parsed.additions, 2);
    assert.equal(parsed.deletions, 1);
    assert.equal(parsed.diffLines.length, 4);
    assert.deepEqual(parsed.diffLines[1], { text: "export const b = 2;", type: "delete" });
    assert.deepEqual(parsed.diffLines[2], { text: "export const b = 42;", type: "insert" });

    // 2. Fallback edit using Pi 0.73 `edits: [{ oldText, newText }]`
    const editsFallback = buildPiCodeActionEnrichment({
      toolName: "edit",
      args: {
        path: "calc.ts",
        edits: [{ oldText: "export const b = 2;", newText: "export const b = 99;\nexport const d = 4;" }],
      },
    });
    assert.ok(editsFallback);
    assert.equal(editsFallback.action, "edit");
    assert.equal(editsFallback.additions, 2);
    assert.equal(editsFallback.deletions, 1);

    // 3. Full tool lifecycle: write existing file -> action="edit" with exact pre-write diff;
    //    write new file -> action="create" with additions; edit with details.diff -> exact counts
    let lastTodos: unknown[] = [];
    const rt = {
      db: {
        getTodos: () => lastTodos,
        setTodos: (_tid: string, next: unknown[]) => {
          lastTodos = next;
        },
      },
      bus: {
        broadcastAll: () => {},
        broadcastThread: () => {},
      },
      flushStreamNow: () => {},
      scheduleStreamFlush: () => {},
      broadcastShellSnapshot: () => {},
    } as unknown as PiEventRuntime;

    const managed = {
      threadId: "t-pi-code",
      channelId: "pi",
      proc: {} as ManagedSession["proc"],
      cwd: tmpDir,
      contextWindow: 128_000,
      activeTurn: null,
      availableThinkingLevels: ["off", "high"],
      nativeCompacting: false,
      heldPrompts: [],
      lastActivityAt: 0,
      streamFlushTimer: null,
      lastStderr: null,
    } as ManagedSession;

    // 3a. write existing file
    handleToolStart(rt, managed, {
      toolCallId: "tc-write-existing",
      toolName: "write",
      args: { path: "calc.ts", content: "export const a = 1;\nexport const b = 20;\n" },
    });
    handleToolEnd(rt, managed, {
      toolCallId: "tc-write-existing",
      toolName: "write",
      result: { content: [{ type: "text", text: "Successfully wrote calc.ts" }] },
    });
    const tcWriteExisting = managed.activeTurn?.toolCalls.get("tc-write-existing");
    assert.ok(tcWriteExisting);
    const meta1 = JSON.parse(tcWriteExisting.argsJson) as Record<string, unknown>;
    assert.equal(meta1.path, "calc.ts");
    assert.equal(meta1.action, "edit");
    assert.equal(meta1.additions, 1);
    assert.equal(meta1.deletions, 1);

    // 3b. write brand new file
    handleToolStart(rt, managed, {
      toolCallId: "tc-write-new",
      toolName: "write",
      args: { path: "fresh.ts", content: "line1\nline2\nline3\n" },
    });
    handleToolEnd(rt, managed, {
      toolCallId: "tc-write-new",
      toolName: "write",
      result: { content: [{ type: "text", text: "Successfully wrote fresh.ts" }] },
    });
    const meta2 = JSON.parse(managed.activeTurn!.toolCalls.get("tc-write-new")!.argsJson) as Record<string, unknown>;
    assert.equal(meta2.action, "create");
    assert.equal(meta2.additions, 3);
    assert.equal(meta2.deletions, 0);

    // 3c. edit with Pi 0.73 details.diff
    handleToolStart(rt, managed, {
      toolCallId: "tc-edit-073",
      toolName: "edit",
      args: { path: "calc.ts", edits: [{ oldText: "b = 20;", newText: "b = 21;" }] },
    });
    handleToolEnd(rt, managed, {
      toolCallId: "tc-edit-073",
      toolName: "edit",
      result: {
        content: [{ type: "text", text: "Successfully replaced text in calc.ts." }],
        details: { diff: " 1 export const a = 1;\n-2 export const b = 20;\n+2 export const b = 21;\n", firstChangedLine: 2 },
      },
    });
    const tcEdit = managed.activeTurn!.toolCalls.get("tc-edit-073")!;
    const meta3 = JSON.parse(tcEdit.argsJson) as Record<string, unknown>;
    assert.equal(meta3.action, "edit");
    assert.equal(meta3.additions, 1);
    assert.equal(meta3.deletions, 1);
    assert.ok(Array.isArray(meta3.diffLines) && meta3.diffLines.length === 3);

    // 3d. update_steps projects into todos identically to Agy Hub
    handleToolStart(rt, managed, {
      toolCallId: "tc-steps",
      toolName: "update_steps",
      args: { steps: [{ title: "Inspect Pi RPC", status: "done" }, { title: "Unify UI", status: "in_progress" }] },
    });
    handleToolEnd(rt, managed, {
      toolCallId: "tc-steps",
      toolName: "update_steps",
      result: { content: [{ type: "text", text: "OK" }] },
    });
    assert.equal(lastTodos.length, 2);

    // 3e. extension_ui_request supports structured form fields
    let savedReq: Record<string, unknown> | null = null;
    const uiRt = {
      db: {
        savePendingRequest: (r: Record<string, unknown>) => {
          savedReq = r;
        },
        updateThread: () => {},
      },
      bus: { broadcastThread: () => {} },
      schedulePendingRequestExpiry: () => {},
      emitSnapshotAndSettled: () => {},
    } as unknown as PiEventRuntime;
    handleExtensionUiRequest(uiRt, managed, {
      id: "req-form-1",
      method: "form",
      title: "确认发布策略",
      fields: [{ id: "mode", kind: "single", label: "模式", options: ["快速", "完整"] }],
    });
    assert.ok(savedReq);
    assert.equal((savedReq as { method?: string }).method, "form");
    assert.equal(((savedReq as { fields?: unknown[] }).fields ?? []).length, 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("Pi @juicesharp/rpiv-todo details.tasks snapshot & deleted tombstones project cleanly into todos and argsJson.steps", () => {
  let storedTodos: TodoItem[] = [];
  const broadcasted: unknown[] = [];

  const rt = {
    db: {
      getTodos: () => storedTodos,
      setTodos: (_tid: string, next: TodoItem[]) => {
        storedTodos = next;
      },
    },
    bus: {
      broadcastAll: () => {},
      broadcastThread: (_tid: string, ev: unknown) => {
        broadcasted.push(ev);
      },
    },
    flushStreamNow: () => {},
    scheduleStreamFlush: () => {},
    broadcastShellSnapshot: () => {},
  } as unknown as PiEventRuntime;

  const managed = {
    threadId: "t-rpiv-todo",
    channelId: "pi",
    proc: {} as ManagedSession["proc"],
    cwd: "/tmp",
    contextWindow: 200_000,
    activeTurn: null,
    availableThinkingLevels: ["off"],
    nativeCompacting: false,
    heldPrompts: [],
    lastActivityAt: 0,
    streamFlushTimer: null,
    lastStderr: null,
  } as ManagedSession;

  handleToolStart(rt, managed, {
    toolCallId: "tc-todo-1",
    toolName: "todo",
    args: { action: "update", id: 2, status: "in_progress" },
  });
  handleToolEnd(rt, managed, {
    toolCallId: "tc-todo-1",
    toolName: "todo",
    result: {
      content: [{ type: "text", text: "Updated #2 (pending → in_progress)" }],
      details: {
        action: "update",
        tasks: [
          { id: 1, subject: "Audit schema", status: "completed", description: "", activeForm: "" },
          { id: 2, subject: "Wire subagents", status: "in_progress", activeForm: "Wiring subagents" },
          { id: 3, subject: "Obsolete step", status: "deleted" },
        ],
        nextId: 4,
      },
    },
  });

  assert.equal(storedTodos.length, 2);
  assert.equal(storedTodos[0]?.status, "completed");
  assert.equal(storedTodos[1]?.status, "in_progress");
  assert.equal(storedTodos[1]?.activeForm, "Wiring subagents");
  assert.equal(broadcasted.length, 1);

  const tcRecord = managed.activeTurn!.toolCalls.get("tc-todo-1")!;
  const enrichedArgs = JSON.parse(tcRecord.argsJson) as { steps?: Array<{ title: string; status: string }> };
  assert.equal(enrichedArgs.steps?.length, 2);
  assert.equal(enrichedArgs.steps?.[0]?.status, "done");
  assert.equal(enrichedArgs.steps?.[1]?.status, "in_progress");

  const fromList = applyTodoToolCall(
    [],
    { action: "list" },
    "[completed] #1 Prepare tests\n[in_progress] #2 Run QA (Running QA) ⛓ #1\n[deleted] #3 Removed",
  );
  assert.equal(fromList.length, 2);
  assert.equal(fromList[1]?.subject, "Run QA");
  assert.equal(fromList[1]?.activeForm, "Running QA");
});

test("Pi @tintinweb/pi-subagents lifecycle tracks live/background agents, tags toolCalls, and parses .output JSONL transcripts", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-pi-sub-"));
  const outputPath = path.join(tmpDir, "ag_abc123.output");
  fs.writeFileSync(
    outputPath,
    [
      JSON.stringify({
        isSidechain: true,
        agentId: "ag_abc123",
        type: "user",
        message: { role: "user", content: "Inspect daemon routes" },
        timestamp: "2026-12-31T10:00:00.000Z",
      }),
      JSON.stringify({
        isSidechain: true,
        agentId: "ag_abc123",
        type: "assistant",
        message: {
          role: "assistant",
          model: "claude-sonnet-4-6",
          usage: { input: 1200, output: 180, cacheRead: 400 },
          content: [
            { type: "thinking", thinking: "Checking routes.ts" },
            { type: "toolCall", id: "sub-tc-1", name: "read", arguments: { path: "daemon/src/routes.ts" } },
          ],
        },
        timestamp: "2026-12-31T10:00:02.000Z",
      }),
      JSON.stringify({
        isSidechain: true,
        agentId: "ag_abc123",
        type: "toolResult",
        message: {
          role: "toolResult",
          toolCallId: "sub-tc-1",
          isError: false,
          content: [{ type: "text", text: "app.get('/api/threads/:id/subagents')" }],
        },
        timestamp: "2026-12-31T10:00:03.000Z",
      }),
      JSON.stringify({
        isSidechain: true,
        agentId: "ag_abc123",
        type: "assistant",
        message: {
          role: "assistant",
          content: [{ type: "text", text: "Found subagent endpoints in routes.ts." }],
        },
        timestamp: "2026-12-31T10:00:05.000Z",
      }),
    ].join("\n"),
    "utf8",
  );

  try {
    const tracked = new Map<string, PiSubagentTrackedRecord>();
    const rt = {
      db: { getTodos: () => [], setTodos: () => {} },
      bus: { broadcastAll: () => {}, broadcastThread: () => {} },
      flushStreamNow: () => {},
      scheduleStreamFlush: () => {},
      broadcastShellSnapshot: () => {},
      recordPiSubagent: (_m: ManagedSession, ev: ExtractedPiSubagentEvent, tcId: string) => {
        upsertTrackedPiSubagent(tracked, ev, tcId);
      },
    } as unknown as PiEventRuntime;

    const managed = {
      threadId: "t-pi-sub",
      channelId: "pi",
      proc: {} as ManagedSession["proc"],
      cwd: tmpDir,
      piSessionId: "sess-1234",
      contextWindow: 200_000,
      activeTurn: null,
      availableThinkingLevels: ["off"],
      nativeCompacting: false,
      heldPrompts: [],
      lastActivityAt: 0,
      streamFlushTimer: null,
      lastStderr: null,
    } as ManagedSession;

    handleToolStart(rt, managed, {
      toolCallId: "tc-agent-1",
      toolName: "Agent",
      args: {
        description: "Audit daemon subagent routes",
        subagent_type: "Explore",
        prompt: "Inspect daemon routes",
        run_in_background: true,
      },
    });
    handleToolEnd(rt, managed, {
      toolCallId: "tc-agent-1",
      toolName: "Agent",
      result: {
        content: [{ type: "text", text: "Running in background (ID: ag_abc123)" }],
        details: {
          agentId: "ag_abc123",
          displayName: "Explore",
          description: "Audit daemon subagent routes",
          subagentType: "Explore",
          status: "background",
          toolUses: 0,
          durationMs: 120,
          outputFile: outputPath,
        },
      },
    });

    const tc = managed.activeTurn!.toolCalls.get("tc-agent-1")!;
    assert.equal(tc.taskKind, "subagent");
    assert.equal(tc.taskId, "ag_abc123");
    assert.deepEqual(tc.subagentIds, ["ag_abc123"]);
    assert.equal(tracked.get("ag_abc123")?.status, "running");

    handleMessageEnd(rt, managed, {
      message: {
        role: "custom",
        customType: "subagent-notification",
        details: {
          id: "ag_abc123",
          description: "Audit daemon subagent routes",
          status: "completed",
          toolUses: 1,
          turnCount: 2,
          durationMs: 5000,
          outputFile: outputPath,
          resultPreview: "Found subagent endpoints in routes.ts.",
        },
      },
    });

    assert.equal(tracked.get("ag_abc123")?.status, "completed");

    const summaries = buildPiSubagentSummaries("t-pi-sub", tracked);
    assert.equal(summaries.length, 1);
    assert.equal(summaries[0]?.childId, "ag_abc123");
    assert.equal(summaries[0]?.status, "completed");
    assert.equal(summaries[0]?.agentName, "Explore");

    const transcript = buildPiSubagentTranscript({
      threadId: "t-pi-sub",
      childId: "ag_abc123",
      records: tracked,
    });
    assert.equal(transcript.status, "completed");
    assert.equal(transcript.telemetry?.model, "claude-sonnet-4-6");
    assert.equal(transcript.telemetry?.inputTokens, 1200);
    assert.equal(transcript.telemetry?.outputTokens, 180);
    assert.equal(transcript.steps.map((s) => s.kind).join(","), "user,thinking,tool,agent");

    const historical = collectPiSubagentsFromMessages({
      messages: [
        {
          id: "m1",
          threadId: "t-pi-sub",
          role: "assistant",
          text: "Done",
          thinking: null,
          toolCalls: [tc],
          attachments: [],
          usage: null,
          createdAt: new Date().toISOString(),
        },
      ],
    });
    assert.equal(historical.size, 1);
    assert.ok(historical.has("ag_abc123"));

    const hashlineEdit = buildPiCodeActionEnrichment({
      toolName: "replace",
      args: { path: "src/app.ts" },
      resultDiffText: "-10 const old = 1;\n+10 const next = 2;\n",
    });
    assert.ok(hashlineEdit);
    assert.equal(hashlineEdit.action, "edit");
    assert.equal(hashlineEdit.additions, 1);
    assert.equal(hashlineEdit.deletions, 1);

    const hashlineMove = buildPiCodeActionEnrichment({
      toolName: "move",
      args: { path: "src/app.ts" },
      resultDiffText: "-5 const moved = true;\n+20 const moved = true;\n",
    });
    assert.ok(hashlineMove);
    assert.equal(hashlineMove.action, "edit");
    assert.equal(hashlineMove.additions, 1);
    assert.equal(hashlineMove.deletions, 1);

    const parsedPartial = parsePiSubagentOutputJsonl(`${fs.readFileSync(outputPath, "utf8")}\n{"broken": `);
    assert.equal(parsedPartial.steps.length, 4);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
