import crypto from "node:crypto";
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
const MAX_BUFFERED_THREADS = 32;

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
  readonly bootEpoch = crypto.randomBytes(4).toString("hex");
  private readonly listeners = new Map<string, Map<SseListener, { unsubscribe: () => void; deviceId: string | null }>>();
  private readonly threadSeq = new Map<string, number>();
  private readonly replayBuffer = new Map<string, BufferedSseEvent[]>();
  private subscriptionHooks: SseSubscriptionHooks | null = null;

  setSubscriptionHooks(hooks: SseSubscriptionHooks | null): void {
    this.subscriptionHooks = hooks;
  }

  formatEventId(seq: number): string {
    return `${this.bootEpoch}:${seq}`;
  }

  parseEventId(raw: string | null | undefined): number {
    if (!raw) return 0;
    const trimmed = raw.trim();
    if (!trimmed) return 0;
    const colonIdx = trimmed.indexOf(":");
    if (colonIdx > 0) {
      const epoch = trimmed.slice(0, colonIdx);
      if (epoch !== this.bootEpoch) {
        // 跨守护进程重启的旧 Last-Event-ID：返回 -1 强制触发全量 thread.snapshot，绝不静默丢事件
        return -1;
      }
      const n = Number(trimmed.slice(colonIdx + 1));
      return Number.isFinite(n) && n > 0 ? n : -1;
    }
    const legacy = Number(trimmed);
    return Number.isFinite(legacy) && legacy > 0 ? legacy : 0;
  }

  currentSeq(threadId: string): number {
    return this.threadSeq.get(threadId) ?? 0;
  }

  subscribe(
    threadId: string,
    listener: SseListener,
    opts?: { readonly deviceId?: string | null; readonly onRevoked?: () => void },
  ): () => void {
    let map = this.listeners.get(threadId);
    if (!map) {
      map = new Map();
      this.listeners.set(threadId, map);
    }
    const existing = map.get(listener);
    if (existing) {
      return existing.unsubscribe;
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

    const wrappedUnsub = (): void => {
      unsubscribe();
      try {
        opts?.onRevoked?.();
      } catch {
        // ignore
      }
    };

    map.set(listener, { unsubscribe: wrappedUnsub, deviceId: opts?.deviceId ?? null });
    this.subscriptionHooks?.onThreadSubscribed?.(threadId);
    return unsubscribe;
  }

  disconnectDevice(deviceId: string): number {
    let closed = 0;
    for (const [, map] of [...this.listeners.entries()]) {
      for (const [, entry] of [...map.entries()]) {
        if (entry.deviceId !== deviceId) continue;
        entry.unsubscribe();
        closed += 1;
      }
    }
    return closed;
  }

  publish(threadId: string, event: ThreadStreamEvent): number {
    const id = (this.threadSeq.get(threadId) ?? 0) + 1;
    this.threadSeq.set(threadId, id);

    let buf = this.replayBuffer.get(threadId);
    if (buf) {
      // LRU refresh
      this.replayBuffer.delete(threadId);
      this.replayBuffer.set(threadId, buf);
    } else {
      buf = [];
      this.replayBuffer.set(threadId, buf);
      while (this.replayBuffer.size > MAX_BUFFERED_THREADS) {
        const oldestKey = this.replayBuffer.keys().next().value;
        if (!oldestKey) break;
        this.replayBuffer.delete(oldestKey);
      }
    }
    buf.push({ seq: id, event });
    if (buf.length > MAX_REPLAY_PER_THREAD) {
      buf.splice(0, buf.length - MAX_REPLAY_PER_THREAD);
    }

    const map = this.listeners.get(threadId);
    if (!map || map.size === 0) return id;
    for (const [listener, entry] of [...map.entries()]) {
      try {
        listener(id, event);
      } catch {
        entry.unsubscribe();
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
