import type { PiEventRuntime } from "../runtime.ts";
import { ensureActiveTurn, type ManagedSession } from "../sessionState.ts";

export function handleMessageStart(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const msg = (ev.message as Record<string, unknown> | undefined) ?? {};
  if (msg.role !== "assistant") return;
  ensureActiveTurn(managed);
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
  }

  if (typeof ev.usage === "object" && ev.usage !== null) {
    rt.ingestUsage(managed, ev.usage as Record<string, unknown>, false);
  }
  rt.scheduleStreamFlush(managed);
}
