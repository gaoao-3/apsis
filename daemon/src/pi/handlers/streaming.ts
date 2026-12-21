import type { PiEventRuntime } from "../runtime.ts";
import { ensureActiveTurn, type ManagedSession } from "../sessionState.ts";

/**
 * 使用 `text_end` / `thinking_end` 携带的终值快照校准当前 assistant 子消息内容（对齐 t3code）：
 * - 仅当未声明 `contentIndex` 或 `contentIndex === 0` 时覆盖 `[startOffset..)`，避免多块消息的后块覆盖前块；
 * - 若终值为空字符串且已有流式内容，保留既有内容防止被空快照误清空。
 */
export function calibrateStreamSnapshot(
  current: string,
  startOffset: number,
  snapshot: unknown,
  contentIndex: unknown,
): string {
  if (typeof snapshot !== "string") return current;
  if (snapshot.length === 0) return current;
  if (typeof contentIndex === "number" && contentIndex !== 0) return current;
  const safeOffset = Math.max(0, Math.min(startOffset, current.length));
  return current.slice(0, safeOffset) + snapshot;
}

export function handleMessageStart(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const msg = (ev.message as Record<string, unknown> | undefined) ?? {};
  if (msg.role !== "assistant") return;
  const turn = ensureActiveTurn(managed);
  turn.currentMessageTextStart = turn.text.length;
  turn.currentMessageThinkingStart = turn.thinking.length;
  // 每次新的 LLM 请求发出时刷新缓存 TTL 起算点（对齐 t3code）
  turn.lastRequestStartedAt = Date.now();
  rt.scheduleStreamFlush(managed);
}

export function handleMessageUpdate(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const turn = ensureActiveTurn(managed);
  const sub = (ev.assistantMessageEvent as Record<string, unknown> | undefined) ?? {};
  const subType = typeof sub.type === "string" ? sub.type : "";

  if (subType === "text_delta" && typeof sub.delta === "string") {
    turn.text += sub.delta;
  } else if (subType === "thinking_delta" && typeof sub.delta === "string") {
    turn.thinking += sub.delta;
  } else if (subType === "text_end") {
    turn.text = calibrateStreamSnapshot(
      turn.text,
      turn.currentMessageTextStart,
      sub.content,
      sub.contentIndex,
    );
  } else if (subType === "thinking_end") {
    turn.thinking = calibrateStreamSnapshot(
      turn.thinking,
      turn.currentMessageThinkingStart,
      sub.thinking,
      sub.contentIndex,
    );
  }

  if (typeof ev.usage === "object" && ev.usage !== null) {
    rt.ingestUsage(managed, ev.usage as Record<string, unknown>, false);
  }
  rt.scheduleStreamFlush(managed);
}
