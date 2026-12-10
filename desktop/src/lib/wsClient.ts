import { buildWebSocketUrl } from "./pairing";

export type WsConnectionState = "disconnected" | "connecting" | "connected";

export interface DaemonWsEvent {
  readonly type: string;
  readonly payload: unknown;
}

export class DaemonWsClient {
  private ws: WebSocket | null = null;
  private baseUrl = "";
  private accessToken = "";
  private subscribedThreadId: string | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private retryDelayMs = 1000;
  private manuallyClosed = false;

  private readonly onEvent: (event: DaemonWsEvent) => void;
  private readonly onStateChange: (state: WsConnectionState) => void;

  constructor(handlers: {
    onEvent: (event: DaemonWsEvent) => void;
    onStateChange: (state: WsConnectionState) => void;
  }) {
    this.onEvent = handlers.onEvent;
    this.onStateChange = handlers.onStateChange;
  }

  connect(baseUrl: string, accessToken: string): void {
    this.disconnect();
    this.baseUrl = baseUrl;
    this.accessToken = accessToken;
    this.manuallyClosed = false;
    this.retryDelayMs = 1000;
    this.openSocket();
  }

  disconnect(): void {
    this.manuallyClosed = true;
    this.clearTimers();
    if (this.ws) {
      try {
        this.ws.close(1000, "client disconnect");
      } catch {
        // ignore
      }
      this.ws = null;
    }
    this.onStateChange("disconnected");
  }

  subscribeThread(threadId: string | null): void {
    const prev = this.subscribedThreadId;
    if (prev && prev !== threadId) {
      this.send({ type: "unsubscribe", threadId: prev });
    }
    this.subscribedThreadId = threadId;
    if (threadId) {
      this.send({ type: "subscribe", threadId });
    }
  }

  private openSocket(): void {
    if (this.manuallyClosed || !this.baseUrl || !this.accessToken) return;
    this.onStateChange("connecting");

    let socket: WebSocket;
    try {
      socket = new WebSocket(buildWebSocketUrl(this.baseUrl, this.accessToken));
    } catch {
      this.scheduleReconnect();
      return;
    }
    this.ws = socket;

    socket.onopen = () => {
      this.retryDelayMs = 1000;
      this.onStateChange("connected");
      if (this.subscribedThreadId) {
        this.send({ type: "subscribe", threadId: this.subscribedThreadId });
      }
      this.heartbeatTimer = setInterval(() => {
        this.send({ type: "ping" });
      }, 25000);
    };

    socket.onmessage = (evt) => {
      if (typeof evt.data !== "string") return;
      try {
        const parsed = JSON.parse(evt.data) as DaemonWsEvent;
        if (parsed && typeof parsed.type === "string" && parsed.type !== "pong") {
          this.onEvent(parsed);
        }
      } catch {
        // ignore malformed frames
      }
    };

    socket.onclose = () => {
      this.clearTimers();
      this.ws = null;
      this.onStateChange("disconnected");
      if (!this.manuallyClosed) {
        this.scheduleReconnect();
      }
    };

    socket.onerror = () => {
      // onclose will handle reconnect
    };
  }

  private send(payload: unknown): void {
    if (this.ws && this.ws.readyState === WebSocket.OPEN) {
      try {
        this.ws.send(JSON.stringify(payload));
      } catch {
        // ignore
      }
    }
  }

  private scheduleReconnect(): void {
    if (this.reconnectTimer || this.manuallyClosed) return;
    const delay = this.retryDelayMs;
    this.retryDelayMs = Math.min(this.retryDelayMs * 1.6, 15000);
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      this.openSocket();
    }, delay);
  }

  private clearTimers(): void {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }
}
