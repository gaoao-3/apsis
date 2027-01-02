import type { WSContext } from "hono/ws";
import { hydrateThreadSummariesWithSwarm } from "./agyHub/HubSwarmReader.ts";
import type { DaemonEventBus } from "./pi/runtime.ts";
import type { ThreadSummary } from "./types.ts";

const HYDRATED_SNAPSHOT_PAYLOADS = new WeakSet<object>();

export function markShellSnapshotHydrated(payload: object): void {
  HYDRATED_SNAPSHOT_PAYLOADS.add(payload);
}

interface ClientSocket {
  readonly ws: WSContext;
  readonly deviceId: string | null;
  readonly subscribedThreads: Set<string>;
}

export interface SettledAlertRecord {
  readonly threadId: string;
  readonly kind: "completed" | "failed" | "needs-input";
  readonly title: string;
  readonly body: string;
  readonly requestId?: string;
  readonly requestMethod?: string;
  readonly occurredAtMs: number;
}

const MAX_RECENT_SETTLED = 32;
const RECENT_SETTLED_TTL_MS = 10 * 60 * 1000;

export interface ThreadSubscriptionHooks {
  readonly onThreadSubscribed?: (threadId: string) => void;
  readonly onThreadUnsubscribed?: (threadId: string) => void;
}

export class WsHub implements DaemonEventBus {
  private readonly clients = new Set<ClientSocket>();
  private readonly recentSettled: SettledAlertRecord[] = [];
  private subscriptionHooks: ThreadSubscriptionHooks | null = null;

  setSubscriptionHooks(hooks: ThreadSubscriptionHooks | null): void {
    this.subscriptionHooks = hooks;
  }

  register(ws: WSContext, deviceId: string | null = null): ClientSocket {
    const client: ClientSocket = { ws, deviceId, subscribedThreads: new Set() };
    this.clients.add(client);
    return client;
  }

  unregister(client: ClientSocket): void {
    if (!this.clients.delete(client)) return;
    if (this.subscriptionHooks?.onThreadUnsubscribed) {
      for (const tid of client.subscribedThreads) {
        this.subscriptionHooks.onThreadUnsubscribed(tid);
      }
    }
    client.subscribedThreads.clear();
  }

  onlineDeviceIds(): Set<string> {
    const ids = new Set<string>();
    for (const client of this.clients) {
      if (client.deviceId) ids.add(client.deviceId);
    }
    return ids;
  }

  isDeviceOnline(deviceId: string): boolean {
    for (const client of this.clients) {
      if (client.deviceId === deviceId) return true;
    }
    return false;
  }

  disconnectDevice(deviceId: string): number {
    let closed = 0;
    for (const client of [...this.clients]) {
      if (client.deviceId !== deviceId) continue;
      this.unregister(client);
      try {
        client.ws.close(4001, "Device revoked");
      } catch {
        // ignore closed socket
      }
      closed += 1;
    }
    return closed;
  }

  disconnectAll(): void {
    for (const client of [...this.clients]) {
      this.unregister(client);
      try {
        client.ws.close(1001, "Server shutting down");
      } catch {
        // ignore
      }
    }
  }

  recordSettledAlert(record: SettledAlertRecord): void {
    this.pruneSettled(record.occurredAtMs);
    this.recentSettled.push(record);
    if (this.recentSettled.length > MAX_RECENT_SETTLED) {
      this.recentSettled.splice(0, this.recentSettled.length - MAX_RECENT_SETTLED);
    }
  }

  listSettledSince(sinceMs: number, nowMs: number = Date.now()): SettledAlertRecord[] {
    this.pruneSettled(nowMs);
    return this.recentSettled.filter((r) => r.occurredAtMs > sinceMs).slice(-20);
  }

  private pruneSettled(nowMs: number): void {
    const cutoff = nowMs - RECENT_SETTLED_TTL_MS;
    while (this.recentSettled.length > 0 && this.recentSettled[0]!.occurredAtMs < cutoff) {
      this.recentSettled.shift();
    }
  }

  handleClientMessage(client: ClientSocket, raw: string): void {
    let msg: Record<string, unknown>;
    try {
      msg = JSON.parse(raw) as Record<string, unknown>;
    } catch {
      return;
    }
    if (msg.type === "subscribe" && typeof msg.threadId === "string") {
      if (!client.subscribedThreads.has(msg.threadId)) {
        client.subscribedThreads.add(msg.threadId);
        this.subscriptionHooks?.onThreadSubscribed?.(msg.threadId);
      }
    } else if (msg.type === "unsubscribe" && typeof msg.threadId === "string") {
      if (client.subscribedThreads.delete(msg.threadId)) {
        this.subscriptionHooks?.onThreadUnsubscribed?.(msg.threadId);
      }
    } else if (msg.type === "ping") {
      this.send(client.ws, { type: "pong", payload: { ts: Date.now() } });
    }
  }

  broadcastAll(event: { readonly type: string; readonly payload: unknown }): void {
    let effectiveEvent = event;
    if (event.type === "shell.snapshot") {
      const payload = event.payload as { threads?: ThreadSummary[] } | null;
      if (payload && Array.isArray(payload.threads) && !HYDRATED_SNAPSHOT_PAYLOADS.has(payload)) {
        const nextPayload = {
          ...payload,
          threads: hydrateThreadSummariesWithSwarm(payload.threads),
        };
        HYDRATED_SNAPSHOT_PAYLOADS.add(nextPayload);
        effectiveEvent = {
          ...event,
          payload: nextPayload,
        };
      }
    }
    const encoded = JSON.stringify(effectiveEvent);
    for (const client of [...this.clients]) {
      try {
        client.ws.send(encoded);
      } catch {
        this.unregister(client);
        try {
          client.ws.close();
        } catch {
          // ignore already-closed socket
        }
      }
    }
  }

  broadcastThread(
    threadId: string,
    event: { readonly type: string; readonly payload: unknown },
  ): void {
    const encoded = JSON.stringify(event);
    for (const client of [...this.clients]) {
      if (!client.subscribedThreads.has(threadId)) continue;
      try {
        client.ws.send(encoded);
      } catch {
        this.unregister(client);
        try {
          client.ws.close();
        } catch {
          // ignore already-closed socket
        }
      }
    }
  }

  private send(ws: WSContext, data: unknown): void {
    try {
      ws.send(JSON.stringify(data));
    } catch {
      // ignore closed socket
    }
  }
}
