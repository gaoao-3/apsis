import type { KeyCodeDatabase } from "../db.ts";
import type { ModelDescriptor, ThreadMessage } from "../types.ts";
import type { ManagedSession } from "./sessionState.ts";
import type { ExtractedPiSubagentEvent } from "./subagentTracker.ts";

export interface DaemonEventBus {
  broadcastAll(event: { readonly type: string; readonly payload: unknown }): void;
  broadcastThread(threadId: string, event: { readonly type: string; readonly payload: unknown }): void;
}

/**
 * 事件处理器能看到的全部副作用入口。
 * PiSessionManager 负责实现它，handlers 只依赖这个接口，便于单测时替换。
 */
export interface PiEventRuntime {
  readonly db: KeyCodeDatabase;
  readonly bus: DaemonEventBus;
  getCachedModels(): readonly ModelDescriptor[];
  scheduleStreamFlush(managed: ManagedSession): void;
  flushStreamNow(managed: ManagedSession): void;
  commitActiveAssistantTurn(managed: ManagedSession, errorMessage?: string): void;
  ingestUsage(
    managed: ManagedSession,
    usage: Record<string, unknown>,
    commitToTotals: boolean,
  ): ThreadMessage["usage"];
  refreshContextFromStats(managed: ManagedSession): void;
  flushHeldPrompts(managed: ManagedSession): void;
  schedulePendingRequestExpiry(managed: ManagedSession, requestId: string, timeoutMs: number): void;
  clearPendingRequestTimers(managed: ManagedSession, requestId?: string): void;
  broadcastShellSnapshot(): void;
  emitSnapshotAndSettled(
    threadId: string,
    kind: "completed" | "failed" | "needs-input",
    body: string | null,
    meta?: { readonly requestId?: string; readonly requestMethod?: string },
  ): void;
  /** 记录或更新 Pi 子代理实时状态（供 `/api/threads/:id/subagents` 与详情页读取）。 */
  recordPiSubagent?(managed: ManagedSession, event: ExtractedPiSubagentEvent, toolCallId: string): void;
}

export type PiEventHandler = (
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
) => void;
