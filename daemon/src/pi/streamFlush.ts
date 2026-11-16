import type { PiEventRuntime } from "./runtime.ts";
import type { ManagedSession } from "./sessionState.ts";

/** 流式广播合并窗口（毫秒）：期间多次 delta 只推一次全量快照。 */
const STREAM_FLUSH_INTERVAL_MS = 65;

export function scheduleStreamFlush(rt: PiEventRuntime, managed: ManagedSession): void {
  if (managed.streamFlushTimer) return;
  managed.streamFlushTimer = setTimeout(() => {
    managed.streamFlushTimer = null;
    flushStreamNow(rt, managed);
  }, STREAM_FLUSH_INTERVAL_MS);
}

export function flushStreamNow(rt: PiEventRuntime, managed: ManagedSession): void {
  if (managed.streamFlushTimer) {
    clearTimeout(managed.streamFlushTimer);
    managed.streamFlushTimer = null;
  }
  const turn = managed.activeTurn;
  if (!turn) return;
  rt.bus.broadcastThread(managed.threadId, {
    type: "stream.delta",
    payload: {
      threadId: managed.threadId,
      liveStream: {
        activeMessageId: turn.messageId,
        text: turn.text,
        thinking: turn.thinking,
        toolCalls: [...turn.toolCalls.values()],
      },
    },
  });
}
