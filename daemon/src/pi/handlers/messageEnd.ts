import type { PiEventRuntime } from "../runtime.ts";
import type { ManagedSession } from "../sessionState.ts";
import { resolvePiSubagentOutputFile } from "../subagentTracker.ts";

function ingestSubagentNotificationDetails(
  rt: PiEventRuntime,
  managed: ManagedSession,
  details: unknown,
): void {
  if (typeof details !== "object" || details === null) return;
  const rec = details as Record<string, unknown>;
  const items: Record<string, unknown>[] = [rec];
  if (Array.isArray(rec.others)) {
    for (const extra of rec.others) {
      if (typeof extra === "object" && extra !== null) {
        items.push(extra as Record<string, unknown>);
      }
    }
  }
  for (const item of items) {
    const id = typeof item.id === "string" ? item.id.trim() : "";
    const statusRaw = typeof item.status === "string" ? item.status.trim().toLowerCase() : "";
    if (!id || !statusRaw) continue;
    const status =
      statusRaw === "completed" || statusRaw === "steered"
        ? "completed"
        : statusRaw === "error" || statusRaw === "failed"
          ? "failed"
          : statusRaw === "aborted" || statusRaw === "stopped" || statusRaw === "killed"
            ? "killed"
            : "running";
    const outputFile =
      (typeof item.outputFile === "string" && item.outputFile.trim()) ||
      resolvePiSubagentOutputFile(managed.cwd, managed.piSessionId, id);
    rt.recordPiSubagent?.(
      managed,
      {
        role: "status",
        childId: id,
        label:
          (typeof item.description === "string" && item.description.trim()) || `子代理 ${id.slice(0, 8)}`,
        agentName: null,
        subagentType: null,
        status,
        prompt: null,
        responseText:
          typeof item.resultPreview === "string" && item.resultPreview.trim()
            ? item.resultPreview
            : typeof item.error === "string" && item.error.trim()
              ? `Error: ${item.error}`
              : null,
        activity: null,
        modelName: null,
        toolUses: typeof item.toolUses === "number" ? Math.max(0, Math.floor(item.toolUses)) : 0,
        turnCount: typeof item.turnCount === "number" ? Math.max(0, Math.floor(item.turnCount)) : 0,
        durationMs: typeof item.durationMs === "number" ? Math.max(0, Math.floor(item.durationMs)) : null,
        outputFile,
      },
      id,
    );
  }
}

/**
 * `message_end` 是回合边界的判定点：
 * - 带 usage → 提交累计用量；
 * - `stopReason` 为 `tool_use`/`tool_calls` → 回合未结束，只刷新流式快照；
 * - 否则提交统一消息（一次用户输入 = 一个 assistant 气泡）。
 */
export function handleMessageEnd(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const msg = (ev.message as Record<string, unknown> | undefined) ?? {};
  if (msg.role === "user") {
    managed.pendingRequestStartedAt = Date.now();
    return;
  }
  if (msg.role !== "assistant") {
    // Capture `@tintinweb/pi-subagents` completion notification custom messages so background subagents settle immediately.
    const customType = typeof msg.customType === "string" ? msg.customType.toLowerCase() : "";
    if (customType.includes("subagent") || customType.includes("agent") || customType.includes("workflow")) {
      ingestSubagentNotificationDetails(rt, managed, msg.details);
    }
    return;
  }

  if (managed.streamFlushTimer) {
    clearTimeout(managed.streamFlushTimer);
    managed.streamFlushTimer = null;
  }

  const stopReason = typeof msg.stopReason === "string" ? msg.stopReason : "";
  const errorMessage = typeof msg.errorMessage === "string" ? msg.errorMessage : "";
  if (stopReason === "error" && errorMessage) {
    rt.db.updateThread(managed.threadId, { lastError: errorMessage });
  }

  const turn = managed.activeTurn;
  if (Array.isArray(msg.content) && turn) {
    const textParts: string[] = [];
    const thinkingParts: string[] = [];
    for (const part of msg.content) {
      if (typeof part !== "object" || part === null) continue;
      const p = part as Record<string, unknown>;
      if (p.type === "text" && typeof p.text === "string") textParts.push(p.text);
      else if (p.type === "thinking" && typeof p.thinking === "string") {
        thinkingParts.push(p.thinking);
      }
    }
    if (textParts.length > 0) {
      const joinedText = textParts.join("");
      if (!turn.text.includes(joinedText)) {
        turn.text = (turn.text ? `${turn.text}\n` : "") + joinedText;
      }
    }
    if (thinkingParts.length > 0) {
      const joinedThinking = thinkingParts.join("\n\n---\n\n");
      if (!turn.thinking.includes(joinedThinking)) {
        turn.thinking =
          (turn.thinking ? `${turn.thinking}\n\n---\n\n` : "") + joinedThinking;
      }
    }
  }

  if (turn && turn.currentRequestFirstTokenAt === null && (turn.text.length > 0 || turn.thinking.length > 0 || turn.toolCalls.size > 0)) {
    const now = Date.now();
    turn.currentRequestFirstTokenAt = now;
    const rawTtft = now - turn.lastRequestStartedAt;
    if (rawTtft > 0) {
      turn.lastRequestTtftMs = Math.round(rawTtft);
    }
  }

  const usageObj =
    typeof msg.usage === "object" && msg.usage !== null
      ? (msg.usage as Record<string, unknown>)
      : null;
  if (usageObj) {
    const committedUsage = rt.ingestUsage(managed, usageObj, true);
    // 用量也要挂到这条消息上，否则客户端每条气泡的 token/成本永远是空的。
    if (committedUsage && turn) {
      turn.lastUsage = {
        input: committedUsage.inputTokens,
        cacheRead: committedUsage.cachedTokens,
        cacheWrite: committedUsage.cacheWriteTokens ?? 0,
        output: committedUsage.outputTokens,
        totalTokens:
          committedUsage.inputTokens + committedUsage.cachedTokens + committedUsage.outputTokens,
        speedTps: committedUsage.speedTps ?? null,
        ttftMs: committedUsage.ttftMs ?? null,
        costUsd: committedUsage.costUsd,
      };
    }
  }

  // 模型停下来调用工具：回合仍在继续，不能提前提交。
  if (stopReason === "tool_use" || stopReason === "tool_calls") {
    rt.flushStreamNow(managed);
    return;
  }

  rt.commitActiveAssistantTurn(managed, errorMessage);
}
