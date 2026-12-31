export type WsConnectionStatus = "connecting" | "connected" | "disconnected";

export interface DaemonWsEvent {
  type: string;
  payload: unknown;
}

export class ApsisWsClient {
  private readonly baseUrl: string;
  private readonly token: string;
  private readonly onEvent: (ev: DaemonWsEvent) => void;
  private readonly onStatus: (status: WsConnectionStatus) => void;

  private ws: WebSocket | null = null;
  private subscribedThreadId: string | null = null;
  private closedByUser = false;
  private reconnectAttempt = 0;
  private reconnectTimer: number | null = null;
  private pingTimer: number | null = null;

  constructor(opts: {
    baseUrl: string;
    token: string;
    onEvent: (ev: DaemonWsEvent) => void;
    onStatus: (status: WsConnectionStatus) => void;
  }) {
    this.baseUrl = opts.baseUrl.replace(/\/+$/, "");
    this.token = opts.token;
    this.onEvent = opts.onEvent;
    this.onStatus = opts.onStatus;
  }

  connect(): void {
    this.closedByUser = false;
    this.openSocket();
  }

  setSubscribedThread(threadId: string | null): void {
    const prev = this.subscribedThreadId;
    if (prev === threadId) return;
    if (prev && this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(JSON.stringify({ type: "unsubscribe", threadId: prev }));
    }
    this.subscribedThreadId = threadId;
    if (threadId && this.ws?.readyState === WebSocket.OPEN) {
      this.ws.send(JSON.stringify({ type: "subscribe", threadId }));
    }
  }

  close(): void {
    this.closedByUser = true;
    this.clearTimers();
    if (this.ws) {
      try {
        this.ws.close(1000, "client close");
      } catch {
        // ignore
      }
      this.ws = null;
    }
    this.onStatus("disconnected");
  }

  private buildWsUrl(): string {
    const httpUrl = this.baseUrl || window.location.origin;
    const u = new URL(httpUrl);
    u.protocol = u.protocol === "https:" ? "wss:" : "ws:";
    u.pathname = `${u.pathname.replace(/\/+$/, "")}/ws`;
    u.searchParams.set("token", this.token);
    return u.toString();
  }

  private openSocket(): void {
    if (this.closedByUser) return;
    this.clearTimers();
    this.onStatus("connecting");
    const ws = new WebSocket(this.buildWsUrl());
    this.ws = ws;

    ws.onopen = () => {
      this.reconnectAttempt = 0;
      this.onStatus("connected");
      if (this.subscribedThreadId) {
        ws.send(JSON.stringify({ type: "subscribe", threadId: this.subscribedThreadId }));
      }
      this.pingTimer = window.setInterval(() => {
        if (ws.readyState === WebSocket.OPEN) {
          ws.send(JSON.stringify({ type: "ping" }));
        }
      }, 25_000);
    };

    ws.onmessage = (evt) => {
      if (typeof evt.data !== "string") return;
      try {
        const parsed = JSON.parse(evt.data) as DaemonWsEvent;
        if (parsed && typeof parsed.type === "string") {
          this.onEvent(parsed);
        }
      } catch {
        // ignore malformed frame
      }
    };

    ws.onerror = () => {
      // onclose handles reconnect
    };

    ws.onclose = (evt) => {
      this.clearTimers();
      this.onStatus("disconnected");
      if (this.closedByUser || evt.code === 4401) return;
      const delayMs = Math.min(12_000, 800 * Math.pow(1.6, this.reconnectAttempt));
      this.reconnectAttempt += 1;
      this.reconnectTimer = window.setTimeout(() => this.openSocket(), delayMs);
    };
  }

  private clearTimers(): void {
    if (this.reconnectTimer !== null) {
      window.clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    if (this.pingTimer !== null) {
      window.clearInterval(this.pingTimer);
      this.pingTimer = null;
    }
  }
}
