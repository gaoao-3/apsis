export type WsConnectionStatus = "connecting" | "connected" | "disconnected";

export interface WsStatusMeta {
  authFailed?: boolean;
  isReconnect?: boolean;
}

export interface DaemonWsEvent {
  type: string;
  payload: unknown;
}

const PING_INTERVAL_MS = 25_000;
const PONG_WATCHDOG_MS = 10_000;

export class ApsisWsClient {
  private readonly baseUrl: string;
  private readonly token: string;
  private readonly onEvent: (ev: DaemonWsEvent) => void;
  private readonly onStatus: (status: WsConnectionStatus, meta?: WsStatusMeta) => void;

  private ws: WebSocket | null = null;
  private subscribedThreadId: string | null = null;
  private closedByUser = false;
  private authHalted = false;
  private hasConnectedOnce = false;
  private reconnectAttempt = 0;
  private reconnectTimer: number | null = null;
  private pingTimer: number | null = null;
  private pongWatchdogTimer: number | null = null;
  private lifecycleBound = false;

  private readonly handleOnline = () => {
    if (this.closedByUser || this.authHalted) return;
    if (!this.ws || this.ws.readyState === WebSocket.CLOSED || this.ws.readyState === WebSocket.CLOSING) {
      this.reconnectAttempt = 0;
      this.openSocket();
    } else if (this.ws.readyState === WebSocket.OPEN) {
      this.sendHeartbeatPing(this.ws);
    }
  };

  private readonly handleVisibilityChange = () => {
    if (typeof document === "undefined" || document.visibilityState !== "visible") return;
    if (this.closedByUser || this.authHalted) return;
    if (!this.ws || this.ws.readyState === WebSocket.CLOSED || this.ws.readyState === WebSocket.CLOSING) {
      this.reconnectAttempt = 0;
      this.openSocket();
    } else if (this.ws.readyState === WebSocket.OPEN) {
      this.sendHeartbeatPing(this.ws);
    }
  };

  constructor(opts: {
    baseUrl: string;
    token: string;
    onEvent: (ev: DaemonWsEvent) => void;
    onStatus: (status: WsConnectionStatus, meta?: WsStatusMeta) => void;
  }) {
    this.baseUrl = opts.baseUrl.replace(/\/+$/, "");
    this.token = opts.token;
    this.onEvent = opts.onEvent;
    this.onStatus = opts.onStatus;
  }

  connect(): void {
    this.closedByUser = false;
    this.authHalted = false;
    this.bindLifecycleListeners();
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
    this.unbindLifecycleListeners();
    this.clearTimers();
    const prev = this.ws;
    this.ws = null;
    if (prev) {
      try {
        prev.close(1000, "client close");
      } catch {
        // ignore
      }
    }
    this.onStatus("disconnected");
  }

  private bindLifecycleListeners(): void {
    if (this.lifecycleBound || typeof window === "undefined") return;
    this.lifecycleBound = true;
    window.addEventListener("online", this.handleOnline);
    if (typeof document !== "undefined") {
      document.addEventListener("visibilitychange", this.handleVisibilityChange);
    }
  }

  private unbindLifecycleListeners(): void {
    if (!this.lifecycleBound || typeof window === "undefined") return;
    this.lifecycleBound = false;
    window.removeEventListener("online", this.handleOnline);
    if (typeof document !== "undefined") {
      document.removeEventListener("visibilitychange", this.handleVisibilityChange);
    }
  }

  private buildWsUrl(): string {
    const httpUrl = this.baseUrl || window.location.origin;
    const u = new URL(httpUrl);
    u.protocol = u.protocol === "https:" ? "wss:" : "ws:";
    u.pathname = `${u.pathname.replace(/\/+$/, "")}/ws`;
    u.searchParams.set("token", this.token);
    return u.toString();
  }

  private sendHeartbeatPing(ws: WebSocket): void {
    if (this.ws !== ws || ws.readyState !== WebSocket.OPEN) return;
    try {
      ws.send(JSON.stringify({ type: "ping" }));
    } catch {
      try {
        ws.close();
      } catch {
        // ignore
      }
      return;
    }
    if (this.pongWatchdogTimer === null) {
      this.pongWatchdogTimer = window.setTimeout(() => {
        this.pongWatchdogTimer = null;
        if (this.ws === ws && !this.closedByUser) {
          try {
            ws.close(4000, "heartbeat timeout");
          } catch {
            // ignore
          }
        }
      }, PONG_WATCHDOG_MS);
    }
  }

  private clearPongWatchdog(): void {
    if (this.pongWatchdogTimer !== null) {
      window.clearTimeout(this.pongWatchdogTimer);
      this.pongWatchdogTimer = null;
    }
  }

  private openSocket(): void {
    if (this.closedByUser || this.authHalted) return;
    this.clearTimers();
    const prev = this.ws;
    this.ws = null;
    if (prev && prev.readyState !== WebSocket.CLOSED) {
      try {
        prev.close(1000, "superseded");
      } catch {
        // ignore
      }
    }

    this.onStatus("connecting");
    const ws = new WebSocket(this.buildWsUrl());
    this.ws = ws;

    ws.onopen = () => {
      if (this.ws !== ws) return;
      const isReconnect = this.hasConnectedOnce;
      this.hasConnectedOnce = true;
      this.reconnectAttempt = 0;
      this.onStatus("connected", { isReconnect, authFailed: false });
      if (this.subscribedThreadId) {
        ws.send(JSON.stringify({ type: "subscribe", threadId: this.subscribedThreadId }));
      }
      this.pingTimer = window.setInterval(() => {
        this.sendHeartbeatPing(ws);
      }, PING_INTERVAL_MS);
    };

    ws.onmessage = (evt) => {
      if (this.ws !== ws) return;
      // Any inbound frame proves socket liveness
      this.clearPongWatchdog();
      if (typeof evt.data !== "string") return;
      try {
        const parsed = JSON.parse(evt.data) as DaemonWsEvent;
        if (parsed && typeof parsed.type === "string") {
          if (parsed.type === "pong") return;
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
      if (this.ws !== ws) return;
      this.ws = null;
      this.clearTimers();
      const authFailed = evt.code === 4401;
      if (authFailed) {
        this.authHalted = true;
      }
      this.onStatus("disconnected", { authFailed });
      if (this.closedByUser || authFailed) return;
      const delayMs = Math.min(12_000, 800 * Math.pow(1.6, this.reconnectAttempt));
      this.reconnectAttempt += 1;
      this.reconnectTimer = window.setTimeout(() => this.openSocket(), delayMs);
    };
  }

  private clearTimers(): void {
    this.clearPongWatchdog();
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
