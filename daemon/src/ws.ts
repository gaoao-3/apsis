import type { WSContext } from "hono/ws";
import type { DaemonEventBus } from "./pi/PiSessionManager.ts";

interface ClientSocket {
  readonly ws: WSContext;
  readonly subscribedThreads: Set<string>;
}

export class WsHub implements DaemonEventBus {
  private readonly clients = new Set<ClientSocket>();

  register(ws: WSContext): ClientSocket {
    const client: ClientSocket = { ws, subscribedThreads: new Set() };
    this.clients.add(client);
    return client;
  }

  unregister(client: ClientSocket): void {
    this.clients.delete(client);
  }

  handleClientMessage(client: ClientSocket, raw: string): void {
    let msg: Record<string, unknown>;
    try {
      msg = JSON.parse(raw) as Record<string, unknown>;
    } catch {
      return;
    }
    if (msg.type === "subscribe" && typeof msg.threadId === "string") {
      client.subscribedThreads.add(msg.threadId);
    } else if (msg.type === "unsubscribe" && typeof msg.threadId === "string") {
      client.subscribedThreads.delete(msg.threadId);
    } else if (msg.type === "ping") {
      this.send(client.ws, { type: "pong", payload: { ts: Date.now() } });
    }
  }

  broadcastAll(event: { readonly type: string; readonly payload: unknown }): void {
    const encoded = JSON.stringify(event);
    for (const client of this.clients) {
      try {
        client.ws.send(encoded);
      } catch {
        this.clients.delete(client);
      }
    }
  }

  broadcastThread(
    threadId: string,
    event: { readonly type: string; readonly payload: unknown },
  ): void {
    const encoded = JSON.stringify(event);
    for (const client of this.clients) {
      if (!client.subscribedThreads.has(threadId)) continue;
      try {
        client.ws.send(encoded);
      } catch {
        this.clients.delete(client);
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
