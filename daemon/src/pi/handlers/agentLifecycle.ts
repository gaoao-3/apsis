import type { ThinkingLevel } from "../../types.ts";
import type { PiEventRuntime } from "../runtime.ts";
import type { ManagedSession } from "../sessionState.ts";

export function handleAgentStart(rt: PiEventRuntime, managed: ManagedSession): void {
  rt.db.updateThread(managed.threadId, { status: "running", lastError: null });
  rt.broadcastShellSnapshot();
}

export function handleAgentEnd(rt: PiEventRuntime, managed: ManagedSession): void {
  if (managed.activeTurn) {
    rt.commitActiveAssistantTurn(managed);
  }
  rt.db.updateThread(managed.threadId, { status: "idle" });
  rt.broadcastShellSnapshot();
}

/**
 * pi 的 `agent_settled` 是**回合真正结束**的信号：提交兜底、确定最终状态、并发出
 * `thread.settled` 供手机端通知。此前 `agent_end` 分支把 `agent_settled` 一并 return 掉，
 * 导致该事件永远收不到（死代码），这里修复为独立处理。
 */
export function handleAgentSettled(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  if (managed.activeTurn) {
    rt.commitActiveAssistantTurn(managed);
  }
  const aborted = ev.aborted === true;
  const cur = rt.db.getThreadSummary(managed.threadId);
  const nextStatus = aborted ? "interrupted" : cur?.lastError ? "error" : "idle";
  // 回合终态时清理可能残留的孤儿交互请求，防止前端出现幽灵审批卡片
  rt.clearPendingRequestTimers(managed);
  if (cur?.pendingRequest) {
    rt.db.clearPendingRequestsForThread(managed.threadId);
    rt.bus.broadcastThread(managed.threadId, {
      type: "ui.request",
      payload: { threadId: managed.threadId, request: null },
    });
  }
  rt.db.updateThread(managed.threadId, { status: nextStatus, isCompacting: false });
  const kind = aborted || nextStatus === "error" ? "failed" : "completed";
  const detail =
    kind === "failed"
      ? cur?.lastError || "运行已中断"
      : cur?.latestAssistantPreview || "已完成，点击查看结果";
  rt.emitSnapshotAndSettled(managed.threadId, kind, detail);
  rt.refreshContextFromStats(managed);
}

export function handleThinkingLevelChanged(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  if (typeof ev.level !== "string") return;
  rt.db.updateThread(managed.threadId, { thinkingLevel: ev.level as ThinkingLevel });
  rt.broadcastShellSnapshot();
}
