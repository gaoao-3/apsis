import { applyTodoToolCall } from "../todoProjector.ts";
import type { PiEventRuntime } from "../runtime.ts";
import {
  ensureActiveTurn,
  extractResultText,
  summarizeArgs,
  type ManagedSession,
} from "../sessionState.ts";

export function handleToolStart(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const turn = ensureActiveTurn(managed);
  const toolCallId = String(ev.toolCallId ?? crypto.randomUUID());
  const toolName = String(ev.toolName ?? "tool");
  const argsObj =
    typeof ev.args === "object" && ev.args !== null
      ? (ev.args as Record<string, unknown>)
      : {};

  turn.toolArgsRaw.set(toolCallId, argsObj);
  turn.toolCalls.set(toolCallId, {
    toolCallId,
    toolName,
    argsSummary: summarizeArgs(argsObj),
    argsJson: JSON.stringify(argsObj, null, 2).slice(0, 4000),
    status: "running",
    resultText: null,
    durationMs: null,
  });
  rt.flushStreamNow(managed);
}

export function handleToolUpdate(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const turn = managed.activeTurn;
  if (!turn) return;
  const toolCallId = String(ev.toolCallId ?? "");
  const existing = turn.toolCalls.get(toolCallId);
  if (!existing) return;

  turn.toolCalls.set(toolCallId, {
    ...existing,
    resultText: extractResultText(ev.partialResult),
  });
  rt.scheduleStreamFlush(managed);
}

export function handleToolEnd(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const turn = managed.activeTurn;
  if (!turn) return;

  const toolCallId = String(ev.toolCallId ?? "");
  const toolName = String(ev.toolName ?? "");
  const resultText = extractResultText(ev.result);
  const isError = ev.isError === true;
  const durationMs = typeof ev.durationMs === "number" ? ev.durationMs : null;

  const existing = turn.toolCalls.get(toolCallId);
  if (existing) {
    turn.toolCalls.set(toolCallId, {
      ...existing,
      status: isError ? "error" : "completed",
      resultText,
      durationMs,
    });
  }

  if (toolName === "todo") {
    const threadId = managed.threadId;
    const argsObj = turn.toolArgsRaw.get(toolCallId) ?? {};
    const prevTodos = rt.db.getTodos(threadId);
    const nextTodos = applyTodoToolCall(prevTodos, argsObj, resultText);
    if (JSON.stringify(prevTodos) !== JSON.stringify(nextTodos)) {
      rt.db.setTodos(threadId, nextTodos);
      rt.bus.broadcastThread(threadId, {
        type: "todos.updated",
        payload: { threadId, todos: nextTodos },
      });
      rt.broadcastShellSnapshot();
    }
  }

  // 工具执行完毕后立即锚定下一次 LLM 请求开始时刻，防止无 turn_start 事件时丢失首字延迟。
  managed.pendingRequestStartedAt = Date.now();
  rt.flushStreamNow(managed);
}
