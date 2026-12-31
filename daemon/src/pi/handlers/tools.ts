import fs from "node:fs";
import type { ToolCallRecord } from "../../types.ts";
import {
  buildPiCodeActionEnrichment,
  extractPiCodeActionPath,
  extractPiResultDiff,
  isPiCodeActionTool,
  isPiWriteTool,
  resolvePiToolAbsPath,
  serializePiCodeActionArgsJson,
} from "../codeActionMeta.ts";
import {
  applyTodoToolCall,
  projectStepsArrayTodos,
  serializePiTodoArgsJson,
} from "../todoProjector.ts";
import {
  extractPiSubagentEvent,
  isPiSubagentTool,
} from "../subagentTracker.ts";
import type { PiEventRuntime } from "../runtime.ts";
import {
  ensureActiveTurn,
  extractResultText,
  summarizeArgs,
  type ManagedSession,
} from "../sessionState.ts";

const MAX_PREWRITE_SNAPSHOT_BYTES = 256 * 1024;
const STEP_PLAN_TOOL_NAMES = new Set(["update_steps", "manage_steps", "write_todo", "todowrite"]);

function snapshotFileBeforeMutation(
  cwd: string,
  rawPath: string,
): { readonly existed: boolean; readonly content: string | null } {
  try {
    const absPath = resolvePiToolAbsPath(cwd, rawPath);
    if (!fs.existsSync(absPath)) {
      return { existed: false, content: null };
    }
    const stat = fs.statSync(absPath);
    if (!stat.isFile()) {
      return { existed: true, content: null };
    }
    if (stat.size > MAX_PREWRITE_SNAPSHOT_BYTES) {
      return { existed: true, content: null };
    }
    return { existed: true, content: fs.readFileSync(absPath, "utf8") };
  } catch {
    return { existed: false, content: null };
  }
}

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

  let argsJson = JSON.stringify(argsObj, null, 2).slice(0, 4000);
  let argsSummary = summarizeArgs(argsObj);

  if (isPiCodeActionTool(toolName)) {
    const rawPath = extractPiCodeActionPath(argsObj);
    if (rawPath) {
      argsSummary = rawPath;
      const snapshot = isPiWriteTool(toolName) || toolName.trim().toLowerCase().includes("delete")
        ? snapshotFileBeforeMutation(managed.cwd, rawPath)
        : undefined;
      if (snapshot) {
        (turn.preWriteSnapshots ??= new Map()).set(toolCallId, snapshot);
      }
      const initialEnrichment = buildPiCodeActionEnrichment({
        toolName,
        args: argsObj,
        preWriteContent: snapshot?.content ?? null,
        fileExistedBefore: snapshot?.existed ?? false,
      });
      if (initialEnrichment) {
        argsJson = serializePiCodeActionArgsJson(initialEnrichment);
      }
    }
  }

  let subagentFields: Partial<ToolCallRecord> = {};
  if (isPiSubagentTool(toolName)) {
    const subEvent = extractPiSubagentEvent({
      toolCallId,
      toolName,
      args: argsObj,
      toolStatus: "running",
      resultText: null,
      cwd: managed.cwd,
      piSessionId: managed.piSessionId,
    });
    if (subEvent) {
      argsSummary = subEvent.label;
      subagentFields = {
        taskKind: "subagent",
        taskId: subEvent.childId,
        taskAction: subEvent.role,
        taskLabel: subEvent.label,
        ...(subEvent.role === "invoke" ? { subagentIds: [subEvent.childId] } : {}),
      };
      rt.recordPiSubagent?.(managed, subEvent, toolCallId);
    }
  }

  turn.toolCalls.set(toolCallId, {
    toolCallId,
    toolName,
    argsSummary,
    argsJson,
    status: "running",
    resultText: null,
    durationMs: null,
    ...subagentFields,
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

  const partialText = extractResultText(ev.partialResult);
  let subagentPatch: Partial<ToolCallRecord> = {};

  if (isPiSubagentTool(existing.toolName)) {
    const argsObj = turn.toolArgsRaw.get(toolCallId) ?? {};
    const subEvent = extractPiSubagentEvent({
      toolCallId,
      toolName: existing.toolName,
      args: argsObj,
      toolStatus: "running",
      resultText: partialText,
      rawResult: ev.partialResult,
      cwd: managed.cwd,
      piSessionId: managed.piSessionId,
    });
    if (subEvent) {
      subagentPatch = {
        taskKind: "subagent",
        taskId: subEvent.childId,
        taskAction: subEvent.role,
        taskLabel: subEvent.label,
        ...(subEvent.role === "invoke" ? { subagentIds: [subEvent.childId] } : {}),
      };
      rt.recordPiSubagent?.(managed, subEvent, toolCallId);
    }
  }

  turn.toolCalls.set(toolCallId, {
    ...existing,
    ...subagentPatch,
    resultText: partialText,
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
  const normToolName = toolName.trim().toLowerCase();
  const baseResultText = extractResultText(ev.result);
  const resultDiffText = extractPiResultDiff(ev.result);
  const resultText =
    resultDiffText && !baseResultText.includes(resultDiffText)
      ? [baseResultText.trim(), resultDiffText].filter(Boolean).join("\n\n").slice(0, 8000)
      : baseResultText;
  const isError = ev.isError === true;
  const durationMs = typeof ev.durationMs === "number" ? ev.durationMs : null;

  let settledTodosForArgs: ReturnType<typeof applyTodoToolCall> | null = null;
  if (normToolName === "todo" || STEP_PLAN_TOOL_NAMES.has(normToolName)) {
    const threadId = managed.threadId;
    const argsObj = turn.toolArgsRaw.get(toolCallId) ?? {};
    const prevTodos = rt.db.getTodos(threadId);
    const nextTodos =
      normToolName === "todo"
        ? applyTodoToolCall(prevTodos, argsObj, resultText, ev.result)
        : (projectStepsArrayTodos(argsObj) ?? prevTodos);
    settledTodosForArgs = nextTodos;
    if (JSON.stringify(prevTodos) !== JSON.stringify(nextTodos)) {
      rt.db.setTodos(threadId, nextTodos);
      rt.bus.broadcastThread(threadId, {
        type: "todos.updated",
        payload: { threadId, todos: nextTodos },
      });
      rt.broadcastShellSnapshot();
    }
  }

  const existing = turn.toolCalls.get(toolCallId);
  if (existing) {
    let nextArgsJson = existing.argsJson;
    const argsObj = turn.toolArgsRaw.get(toolCallId) ?? {};
    if (isPiCodeActionTool(toolName)) {
      const snapshot = turn.preWriteSnapshots?.get(toolCallId);
      const enrichment = buildPiCodeActionEnrichment({
        toolName,
        args: argsObj,
        preWriteContent: snapshot?.content ?? null,
        fileExistedBefore: snapshot?.existed ?? false,
        resultDiffText,
      });
      if (enrichment) {
        nextArgsJson = serializePiCodeActionArgsJson(enrichment);
      }
    } else if (settledTodosForArgs !== null && !isError) {
      nextArgsJson = serializePiTodoArgsJson(argsObj, settledTodosForArgs);
    }

    let subagentPatch: Partial<ToolCallRecord> = {};
    if (isPiSubagentTool(toolName)) {
      const subEvent = extractPiSubagentEvent({
        toolCallId,
        toolName,
        args: argsObj,
        toolStatus: isError ? "error" : "completed",
        resultText,
        rawResult: ev.result,
        durationMs,
        cwd: managed.cwd,
        piSessionId: managed.piSessionId,
      });
      if (subEvent) {
        subagentPatch = {
          taskKind: "subagent",
          taskId: subEvent.childId,
          taskAction: subEvent.role,
          taskLabel: subEvent.label,
          ...(subEvent.role === "invoke" ? { subagentIds: [subEvent.childId] } : {}),
        };
        rt.recordPiSubagent?.(managed, subEvent, toolCallId);
      }
    }

    turn.toolCalls.set(toolCallId, {
      ...existing,
      ...subagentPatch,
      argsJson: nextArgsJson,
      status: isError ? "error" : "completed",
      resultText,
      durationMs,
    });
  }

  // 工具执行完毕后立即锚定下一次 LLM 请求开始时刻，防止无 turn_start 事件时丢失首字延迟。
  managed.pendingRequestStartedAt = Date.now();
  rt.flushStreamNow(managed);
}
