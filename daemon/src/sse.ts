import { hydrateThreadSummariesWithSwarm } from "./agyHub/HubSwarmReader.ts";
import type { DaemonEventBus } from "./pi/runtime.ts";
import type { ThreadSummary } from "./types.ts";
import { markShellSnapshotHydrated } from "./ws.ts";

export interface ThreadStreamEvent {
  readonly type: string;
  readonly payload: unknown;
}

export type SseListener = (seq: number, event: ThreadStreamEvent) => void;

/**
 * Per-thread Server-Sent Events hub.
 * Tracks monotonic event IDs and forwards thread-scoped events to active HTTP SSE listeners.
 */
const MAX_REPLAY_PER_THREAD = 64;

export interface BufferedSseEvent {
  readonly seq: number;
  readonly event: ThreadStreamEvent;
}

export interface SseReplayResult {
  readonly canReplay: boolean;
  readonly currentSeq: number;
  readonly events: readonly BufferedSseEvent[];
}

export interface SseSubscriptionHooks {
  readonly onThreadSubscribed?: (threadId: string) => void;
  readonly onThreadUnsubscribed?: (threadId: string) => void;
}

export class SseHub {
  private readonly listeners = new Map<string, Map<SseListener, () => void>>();
  private readonly threadSeq = new Map<string, number>();
  private readonly replayBuffer = new Map<string, BufferedSseEvent[]>();
  private subscriptionHooks: SseSubscriptionHooks | null = null;

  setSubscriptionHooks(hooks: SseSubscriptionHooks | null): void {
    this.subscriptionHooks = hooks;
  }

  currentSeq(threadId: string): number {
    return this.threadSeq.get(threadId) ?? 0;
  }

  subscribe(threadId: string, listener: SseListener): () => void {
    let map = this.listeners.get(threadId);
    if (!map) {
      map = new Map();
      this.listeners.set(threadId, map);
    }
    const existingUnsub = map.get(listener);
    if (existingUnsub) {
      return existingUnsub;
    }

    let released = false;
    const unsubscribe = (): void => {
      if (released) return;
      released = true;
      const cur = this.listeners.get(threadId);
      if (cur) {
        cur.delete(listener);
        if (cur.size === 0) {
          this.listeners.delete(threadId);
        }
      }
      this.subscriptionHooks?.onThreadUnsubscribed?.(threadId);
    };

    map.set(listener, unsubscribe);
    this.subscriptionHooks?.onThreadSubscribed?.(threadId);
    return unsubscribe;
  }

  publish(threadId: string, event: ThreadStreamEvent): number {
    const id = (this.threadSeq.get(threadId) ?? 0) + 1;
    this.threadSeq.set(threadId, id);

    let buf = this.replayBuffer.get(threadId);
    if (!buf) {
      buf = [];
      this.replayBuffer.set(threadId, buf);
    }
    buf.push({ seq: id, event });
    if (buf.length > MAX_REPLAY_PER_THREAD) {
      buf.splice(0, buf.length - MAX_REPLAY_PER_THREAD);
    }

    const map = this.listeners.get(threadId);
    if (!map || map.size === 0) return id;
    for (const [listener, unsubscribe] of [...map.entries()]) {
      try {
        listener(id, event);
      } catch {
        unsubscribe();
      }
    }
    return id;
  }

  getEventsSince(threadId: string, lastEventId: number): SseReplayResult {
    const currentSeq = this.currentSeq(threadId);
    if (!Number.isFinite(lastEventId) || lastEventId <= 0 || lastEventId > currentSeq) {
      return { canReplay: false, currentSeq, events: [] };
    }
    if (lastEventId === currentSeq) {
      return { canReplay: true, currentSeq, events: [] };
    }
    const buf = this.replayBuffer.get(threadId) ?? [];
    if (buf.length === 0 || buf[0]!.seq > lastEventId + 1) {
      return { canReplay: false, currentSeq, events: [] };
    }
    return {
      canReplay: true,
      currentSeq,
      events: buf.filter((item) => item.seq > lastEventId),
    };
  }

  clearThread(threadId: string): void {
    this.threadSeq.delete(threadId);
    this.replayBuffer.delete(threadId);
  }

  listenerCount(threadId?: string): number {
    if (threadId) return this.listeners.get(threadId)?.size ?? 0;
    let total = 0;
    for (const set of this.listeners.values()) total += set.size;
    return total;
  }
}

export class CompositeEventBus implements DaemonEventBus {
  private readonly wsHub: DaemonEventBus;
  private readonly sseHub: SseHub;
  private readonly onBroadcastAll?: (event: { readonly type: string; readonly payload: unknown }) => void;

  constructor(
    wsHub: DaemonEventBus,
    sseHub: SseHub,
    onBroadcastAll?: (event: { readonly type: string; readonly payload: unknown }) => void,
  ) {
    this.wsHub = wsHub;
    this.sseHub = sseHub;
    this.onBroadcastAll = onBroadcastAll;
  }

  broadcastAll(event: { readonly type: string; readonly payload: unknown }): void {
    let effectiveEvent = event;
    if (event.type === "shell.snapshot") {
      const payload = event.payload as { threads?: ThreadSummary[] } | null;
      if (payload && Array.isArray(payload.threads)) {
        const nextPayload = {
          ...payload,
          threads: hydrateThreadSummariesWithSwarm(payload.threads),
        };
        markShellSnapshotHydrated(nextPayload);
        effectiveEvent = {
          ...event,
          payload: nextPayload,
        };
      }
    }
    this.wsHub.broadcastAll(effectiveEvent);
    if (this.onBroadcastAll) {
      try {
        this.onBroadcastAll(effectiveEvent);
      } catch {
        // 推送等旁路观察者不得影响主事件总线
      }
    }
    if (effectiveEvent.type === "shell.snapshot" && this.sseHub.listenerCount() > 0) {
      const payload = effectiveEvent.payload as { threads?: Array<{ id?: string }> } | null;
      const threads = payload?.threads;
      if (Array.isArray(threads)) {
        for (const thread of threads) {
          if (thread && typeof thread.id === "string" && this.sseHub.listenerCount(thread.id) > 0) {
            this.sseHub.publish(thread.id, {
              type: "thread.updated",
              payload: { threadId: thread.id, thread },
            });
          }
        }
      }
    } else if (effectiveEvent.type === "thread.settled" && this.sseHub.listenerCount() > 0) {
      const payload = effectiveEvent.payload as { threadId?: string } | null;
      if (payload && typeof payload.threadId === "string" && this.sseHub.listenerCount(payload.threadId) > 0) {
        this.sseHub.publish(payload.threadId, effectiveEvent);
      }
    }
  }

  broadcastThread(
    threadId: string,
    event: { readonly type: string; readonly payload: unknown },
  ): void {
    this.wsHub.broadcastThread(threadId, event);
    this.sseHub.publish(threadId, event);
  }
}
