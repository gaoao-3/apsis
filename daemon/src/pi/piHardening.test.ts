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
import { handleMessageEnd } from "./handlers/messageEnd.ts";
import { calibrateStreamSnapshot, handleMessageStart, handleMessageUpdate } from "./handlers/streaming.ts";
import { ingestUsage } from "./usageTracker.ts";
import type { ContextStats } from "../types.ts";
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
