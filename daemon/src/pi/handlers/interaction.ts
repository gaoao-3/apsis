import type { PendingUiRequest, ThreadMessage } from "../../types.ts";
import type { PiEventRuntime } from "../runtime.ts";
import type { ManagedSession } from "../sessionState.ts";

const UI_METHODS = new Set(["select", "confirm", "input", "editor"]);

/**
 * 扩展 UI 请求：模型需要用户确认/选择时，落库并进入 `waiting`，
 * 同时发出带通知的 settled 事件，让手机在后台也能提醒。
 */
export function handleExtensionUiRequest(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const method = String(ev.method ?? "");
  if (!UI_METHODS.has(method)) return;

  const threadId = managed.threadId;
  const req: PendingUiRequest = {
    id: String(ev.id ?? crypto.randomUUID()),
    threadId,
    method: method as PendingUiRequest["method"],
    title: String(ev.title ?? "需要你的确认"),
    message: typeof ev.message === "string" ? ev.message : null,
    options: Array.isArray(ev.options) ? ev.options.map((o) => String(o)) : [],
    placeholder: typeof ev.placeholder === "string" ? ev.placeholder : null,
    prefill: typeof ev.prefill === "string" ? ev.prefill : null,
    createdAt: new Date().toISOString(),
  };

  rt.db.savePendingRequest(req);
  rt.db.updateThread(threadId, { status: "waiting" });
  rt.bus.broadcastThread(threadId, {
    type: "ui.request",
    payload: { threadId, request: req },
  });
  rt.emitSnapshotAndSettled(threadId, "needs-input", req.title, {
    requestId: req.id,
    requestMethod: req.method,
  });
}

export function handleCompactionStart(rt: PiEventRuntime, managed: ManagedSession): void {
  managed.nativeCompacting = true;
  rt.db.updateThread(managed.threadId, { isCompacting: true });
  rt.broadcastShellSnapshot();
}

export function handleCompactionEnd(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const threadId = managed.threadId;
  managed.nativeCompacting = false;
  rt.db.updateThread(threadId, { isCompacting: false });

  const result = ev.result as Record<string, unknown> | undefined;
  if (result) {
    const before = typeof result.tokensBefore === "number" ? result.tokensBefore : 0;
    const after =
      typeof result.estimatedTokensAfter === "number" ? result.estimatedTokensAfter : 0;
    const sysMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId,
      role: "system",
      text: `上下文已压缩（${before.toLocaleString()} → ${after.toLocaleString()} tokens）`,
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    };
    rt.db.appendMessage(sysMsg);
    rt.bus.broadcastThread(threadId, {
      type: "message.committed",
      payload: { threadId, message: sysMsg },
    });
  }

  rt.broadcastShellSnapshot();
  rt.refreshContextFromStats(managed);
  rt.flushHeldPrompts(managed);
}
