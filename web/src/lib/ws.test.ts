import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApsisWsClient, type DaemonWsEvent, type WsConnectionStatus, type WsStatusMeta } from "./ws";

class MockWebSocket {
  static readonly CONNECTING = 0;
  static readonly OPEN = 1;
  static readonly CLOSING = 2;
  static readonly CLOSED = 3;

  static instances: MockWebSocket[] = [];

  readonly url: string;
  readyState = MockWebSocket.CONNECTING;
  sent: string[] = [];
  closeCalls: Array<{ code?: number; reason?: string }> = [];

  onopen: ((ev: unknown) => void) | null = null;
  onmessage: ((ev: { data: unknown }) => void) | null = null;
  onerror: ((ev: unknown) => void) | null = null;
  onclose: ((ev: { code: number; reason: string }) => void) | null = null;

  constructor(url: string) {
    this.url = url;
    MockWebSocket.instances.push(this);
  }

  send(data: string): void {
    this.sent.push(data);
  }

  close(code = 1000, reason = ""): void {
    this.closeCalls.push({ code, reason });
    if (this.readyState === MockWebSocket.CLOSED) return;
    this.readyState = MockWebSocket.CLOSED;
    this.onclose?.({ code, reason });
  }

  emitOpen(): void {
    this.readyState = MockWebSocket.OPEN;
    this.onopen?.({});
  }

  emitMessage(data: unknown): void {
    this.onmessage?.({ data });
  }

  emitClose(code: number, reason = ""): void {
    this.readyState = MockWebSocket.CLOSED;
    this.onclose?.({ code, reason });
  }
}

describe("ApsisWsClient", () => {
  const windowListeners = new Map<string, Set<() => void>>();
  const docListeners = new Map<string, Set<() => void>>();
  let visibilityState: "visible" | "hidden" = "visible";

  const origWindow = globalThis.window;
  const origDocument = globalThis.document;
  const origWebSocket = globalThis.WebSocket;

  beforeEach(() => {
    vi.useFakeTimers();
    MockWebSocket.instances = [];
    windowListeners.clear();
    docListeners.clear();
    visibilityState = "visible";

    Object.defineProperty(globalThis, "window", {
      configurable: true,
      writable: true,
      value: {
        location: { origin: "http://127.0.0.1:3888" },
        setTimeout: (...args: Parameters<typeof setTimeout>) => globalThis.setTimeout(...args),
        clearTimeout: (...args: Parameters<typeof clearTimeout>) => globalThis.clearTimeout(...args),
        setInterval: (...args: Parameters<typeof setInterval>) => globalThis.setInterval(...args),
        clearInterval: (...args: Parameters<typeof clearInterval>) => globalThis.clearInterval(...args),
        addEventListener: (event: string, fn: () => void) => {
          if (!windowListeners.has(event)) windowListeners.set(event, new Set());
          windowListeners.get(event)!.add(fn);
        },
        removeEventListener: (event: string, fn: () => void) => {
          windowListeners.get(event)?.delete(fn);
        },
      },
    });

    Object.defineProperty(globalThis, "document", {
      configurable: true,
      writable: true,
      value: {
        get visibilityState() {
          return visibilityState;
        },
        addEventListener: (event: string, fn: () => void) => {
          if (!docListeners.has(event)) docListeners.set(event, new Set());
          docListeners.get(event)!.add(fn);
        },
        removeEventListener: (event: string, fn: () => void) => {
          docListeners.get(event)?.delete(fn);
        },
      },
    });

    Object.defineProperty(globalThis, "WebSocket", {
      configurable: true,
      writable: true,
      value: MockWebSocket,
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    Object.defineProperty(globalThis, "window", { configurable: true, writable: true, value: origWindow });
    Object.defineProperty(globalThis, "document", { configurable: true, writable: true, value: origDocument });
    Object.defineProperty(globalThis, "WebSocket", { configurable: true, writable: true, value: origWebSocket });
  });

  it("distinguishes initial connect vs reconnect and resubscribes active thread", () => {
    const statuses: Array<{ status: WsConnectionStatus; meta?: WsStatusMeta }> = [];
    const events: DaemonWsEvent[] = [];
    const client = new ApsisWsClient({
      baseUrl: "http://127.0.0.1:3888",
      token: "tok_1",
      onEvent: (ev) => events.push(ev),
      onStatus: (status, meta) => statuses.push({ status, meta }),
    });

    client.setSubscribedThread("th-1");
    client.connect();
    expect(MockWebSocket.instances).toHaveLength(1);
    const ws1 = MockWebSocket.instances[0];
    ws1.emitOpen();

    expect(statuses.at(-1)).toEqual({
      status: "connected",
      meta: { isReconnect: false, authFailed: false },
    });
    expect(ws1.sent).toEqual([JSON.stringify({ type: "subscribe", threadId: "th-1" })]);

    // Simulate network drop and backoff reconnect
    ws1.emitClose(1006, "network drop");
    expect(statuses.at(-1)).toEqual({
      status: "disconnected",
      meta: { authFailed: false },
    });

    vi.advanceTimersByTime(800);
    expect(MockWebSocket.instances).toHaveLength(2);
    const ws2 = MockWebSocket.instances[1];
    ws2.emitOpen();

    expect(statuses.at(-1)).toEqual({
      status: "connected",
      meta: { isReconnect: true, authFailed: false },
    });
    expect(ws2.sent).toEqual([JSON.stringify({ type: "subscribe", threadId: "th-1" })]);

    // Stale socket events from ws1 must be ignored
    ws1.emitMessage(JSON.stringify({ type: "thread.updated", payload: { id: "stale" } }));
    expect(events).toHaveLength(0);

    client.close();
  });

  it("closes zombie sockets when pong watchdog expires and clears watchdog on inbound frames", () => {
    const statuses: Array<{ status: WsConnectionStatus; meta?: WsStatusMeta }> = [];
    const events: DaemonWsEvent[] = [];
    const client = new ApsisWsClient({
      baseUrl: "http://127.0.0.1:3888",
      token: "tok_2",
      onEvent: (ev) => events.push(ev),
      onStatus: (status, meta) => statuses.push({ status, meta }),
    });

    client.connect();
    const ws1 = MockWebSocket.instances[0];
    ws1.emitOpen();

    // 25s -> ping sent, reply with pong within 10s keeps socket alive
    vi.advanceTimersByTime(25_000);
    expect(ws1.sent).toContain(JSON.stringify({ type: "ping" }));
    ws1.emitMessage(JSON.stringify({ type: "pong" }));
    expect(events).toHaveLength(0);

    vi.advanceTimersByTime(10_000);
    expect(ws1.closeCalls).toHaveLength(0);

    // Next ping (at t=50s) goes unanswered -> watchdog closes with 4000 at t=60s
    vi.advanceTimersByTime(15_000); // t=50s -> second ping
    expect(ws1.sent.filter((m) => m === JSON.stringify({ type: "ping" }))).toHaveLength(2);
    vi.advanceTimersByTime(10_000); // t=60s -> watchdog fires
    expect(ws1.closeCalls).toEqual([{ code: 4000, reason: "heartbeat timeout" }]);

    // Reconnect fires automatically after backoff
    vi.advanceTimersByTime(800);
    expect(MockWebSocket.instances).toHaveLength(2);

    client.close();
  });

  it("propagates 4401 authFailed and stops reconnecting even on online/visibility events", () => {
    const statuses: Array<{ status: WsConnectionStatus; meta?: WsStatusMeta }> = [];
    const client = new ApsisWsClient({
      baseUrl: "http://127.0.0.1:3888",
      token: "expired_tok",
      onEvent: () => {},
      onStatus: (status, meta) => statuses.push({ status, meta }),
    });

    client.connect();
    const ws1 = MockWebSocket.instances[0];
    ws1.emitClose(4401, "unauthorized");

    expect(statuses.at(-1)).toEqual({
      status: "disconnected",
      meta: { authFailed: true },
    });

    // Must not schedule reconnect
    vi.advanceTimersByTime(30_000);
    expect(MockWebSocket.instances).toHaveLength(1);

    // Online and visibilitychange must remain halted after 4401
    for (const fn of windowListeners.get("online") ?? []) fn();
    visibilityState = "visible";
    for (const fn of docListeners.get("visibilitychange") ?? []) fn();
    expect(MockWebSocket.instances).toHaveLength(1);

    client.close();
    expect(windowListeners.get("online")?.size ?? 0).toBe(0);
    expect(docListeners.get("visibilitychange")?.size ?? 0).toBe(0);
  });

  it("reconnects immediately on online event when disconnected", () => {
    const client = new ApsisWsClient({
      baseUrl: "http://127.0.0.1:3888",
      token: "tok_3",
      onEvent: () => {},
      onStatus: () => {},
    });

    client.connect();
    const ws1 = MockWebSocket.instances[0];
    ws1.emitOpen();
    ws1.emitClose(1006, "offline");
    expect(MockWebSocket.instances).toHaveLength(1);

    // Browser fires 'online' before backoff timer expires -> reconnect immediately
    for (const fn of windowListeners.get("online") ?? []) fn();
    expect(MockWebSocket.instances).toHaveLength(2);

    client.close();
  });
});
