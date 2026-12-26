import crypto from "node:crypto";
import { pathToFileURL } from "node:url";
import type { WSContext } from "hono/ws";
import type { HubConnectClient } from "./HubConnectClient.ts";

/**
 * Antigravity Hub Milestone 6.3 — Persistent Interactive PTY Terminal Bridge.
 *
 * Bridges Hub's `CreateTerminal` / `ListTerminals` / `StreamTerminalOutput` /
 * `SendTerminalInput` / `CloseTerminal` Connect RPCs over REST + WebSocket
 * (`/api/hub/terminals/:tid/ws`), preserving full scrollback replay, OSC titles,
 * resize events, and live multi-tab synchronization with Hub Web.
 */

export interface HubTerminalInfo {
  readonly terminalId: string;
  readonly pid: number | null;
  readonly title: string;
  readonly cwd: string | null;
  readonly conversationId: string | null;
  readonly workspaceUri: string | null;
  readonly running: boolean;
  readonly exitCode: number | null;
}

export interface HubTerminalsListResponse {
  readonly hubConnected: boolean;
  readonly terminals: readonly HubTerminalInfo[];
}

export interface HubTerminalWsSession {
  handleClientMessage(raw: unknown): void;
  close(): void;
}

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

function asIntOrNull(v: unknown): number | null {
  if (typeof v === "number" && Number.isFinite(v)) return Math.trunc(v);
  if (typeof v === "string" && v.trim()) {
    const n = Number(v);
    if (Number.isFinite(n)) return Math.trunc(n);
  }
  return null;
}

export function parseHubTerminalInfo(raw: unknown): HubTerminalInfo | null {
  const o = asObj(raw);
  if (!o) return null;
  const terminalId = asStr(o.terminalId) ?? asStr(o.id);
  if (!terminalId) return null;
  const exitCode = o.exitCode !== undefined && o.exitCode !== null ? asIntOrNull(o.exitCode) : null;
  const running =
    typeof o.running === "boolean"
      ? o.running
      : typeof o.exited === "boolean"
        ? !o.exited
        : exitCode === null;
  return {
    terminalId,
    pid: asIntOrNull(o.pid),
    title: asStr(o.title) ?? asStr(o.name) ?? "Hub PTY",
    cwd: asStr(o.cwd),
    conversationId: asStr(o.conversationId),
    workspaceUri: asStr(o.workspaceUri),
    running,
    exitCode,
  };
}

export async function listHubTerminals(
  client: HubConnectClient | null,
  conversationId?: string | null,
): Promise<HubTerminalsListResponse> {
  if (!client || !(await client.checkHealth().catch(() => false))) {
    return { hubConnected: false, terminals: [] };
  }
  const raw = await client.listTerminals().catch((): Record<string, unknown> => ({}));
  const list = Array.isArray(raw.terminals) ? raw.terminals : [];
  const parsed = list.map(parseHubTerminalInfo).filter((x): x is HubTerminalInfo => Boolean(x));
  const filtered = conversationId
    ? parsed.filter((t) => !t.conversationId || t.conversationId === conversationId)
    : parsed;
  return { hubConnected: true, terminals: filtered };
}

export async function createHubTerminal(
  client: HubConnectClient | null,
  opts: {
    readonly cwd?: string | null;
    readonly conversationId?: string | null;
    readonly splitFromTerminalId?: string | null;
  },
): Promise<HubTerminalInfo> {
  if (!client) throw new Error("Antigravity Hub 未启用");
  const workspaceUri = opts.cwd ? pathToFileURL(opts.cwd).href : undefined;
  const raw = await client.createTerminal({
    ...(workspaceUri ? { workspaceUri } : {}),
    ...(opts.conversationId ? { conversationId: opts.conversationId } : {}),
    ...(opts.splitFromTerminalId ? { splitFromTerminalId: opts.splitFromTerminalId } : {}),
  });
  const info = parseHubTerminalInfo(raw.terminal ?? raw);
  if (!info) throw new Error("Hub 未返回有效终端实例");
  return info;
}

export async function closeHubTerminal(
  client: HubConnectClient | null,
  terminalId: string,
  force = true,
): Promise<{ readonly ok: true }> {
  if (!client) throw new Error("Antigravity Hub 未启用");
  await client.closeTerminal({ terminalId, force });
  return { ok: true };
}

export async function sendHubTerminalInput(
  client: HubConnectClient | null,
  opts: {
    readonly terminalId: string;
    readonly data?: string;
    readonly cols?: number;
    readonly rows?: number;
    readonly inputStreamId?: string;
    readonly inputOffset?: number;
  },
): Promise<{ readonly ackedOffset: number }> {
  if (!client) throw new Error("Antigravity Hub 未启用");
  const payload: Record<string, unknown> = {
    terminalId: opts.terminalId,
  };
  if (opts.data !== undefined) {
    payload.input = Buffer.from(opts.data, "utf8").toString("base64");
    if (opts.inputStreamId) payload.inputStreamId = opts.inputStreamId;
    if (typeof opts.inputOffset === "number" && Number.isFinite(opts.inputOffset)) {
      payload.inputOffset = String(Math.max(0, Math.trunc(opts.inputOffset)));
    }
  } else if (typeof opts.cols === "number" && typeof opts.rows === "number") {
    payload.resize = {
      cols: Math.max(20, Math.min(320, Math.trunc(opts.cols))),
      rows: Math.max(6, Math.min(120, Math.trunc(opts.rows))),
    };
  } else {
    throw new Error("缺少终端输入或尺寸调整参数");
  }
  const res = await client.sendTerminalInput(payload);
  return { ackedOffset: asIntOrNull(res.ackedOffset) ?? 0 };
}

function decodeBase64Utf8(v: unknown): string {
  if (typeof v !== "string" || v.length === 0) return "";
  try {
    return Buffer.from(v, "base64").toString("utf8");
  } catch {
    return v;
  }
}

export function createHubTerminalWsSession(
  clientWs: WSContext,
  client: HubConnectClient,
  terminalId: string,
): HubTerminalWsSession {
  const abort = new AbortController();
  const inputStreamId = crypto.randomUUID();
  let inputOffset = 0;
  let closed = false;

  const sendJson = (obj: Record<string, unknown>) => {
    if (closed) return;
    try {
      clientWs.send(JSON.stringify(obj));
    } catch {
      // client closed
    }
  };

  sendJson({ type: "ready", terminalId });

  void (async () => {
    try {
      for await (const frame of client.streamTerminalOutput(
        { terminalId },
        { signal: abort.signal },
      )) {
        if (closed) break;
        const output = decodeBase64Utf8(frame.output);
        const title = asStr(frame.title);
        const cwd = asStr(frame.cwd);
        const exitCode = frame.exitCode !== undefined && frame.exitCode !== null ? asIntOrNull(frame.exitCode) : null;
        const isScrollback = frame.isScrollback === true;
        if (output.length > 0 || title || cwd || exitCode !== null) {
          sendJson({
            type: "output",
            terminalId,
            data: output,
            isScrollback,
            ...(title ? { title } : {}),
            ...(cwd ? { cwd } : {}),
            ...(exitCode !== null ? { exitCode } : {}),
          });
        }
      }
      if (!closed) {
        sendJson({ type: "ended", terminalId });
      }
    } catch (err) {
      if (!closed && !abort.signal.aborted) {
        sendJson({
          type: "error",
          terminalId,
          message: err instanceof Error ? err.message : "终端流已中断",
        });
      }
    }
  })();

  let sendChain: Promise<unknown> = Promise.resolve();

  return {
    handleClientMessage(raw: unknown) {
      if (closed || typeof raw !== "string") return;
      let msg: Record<string, unknown>;
      try {
        msg = JSON.parse(raw) as Record<string, unknown>;
      } catch {
        return;
      }
      const type = asStr(msg.type);
      if (type === "ping") {
        sendJson({ type: "pong", ts: Date.now() });
        return;
      }
      if (type === "input" && typeof msg.data === "string" && msg.data.length > 0) {
        const chunk = msg.data;
        const byteLen = Buffer.byteLength(chunk, "utf8");
        const offset = inputOffset;
        inputOffset += byteLen;
        sendChain = sendChain
          .then(() =>
            sendHubTerminalInput(client, {
              terminalId,
              data: chunk,
              inputStreamId,
              inputOffset: offset,
            }),
          )
          .catch((err) => {
            sendJson({
              type: "error",
              terminalId,
              message: err instanceof Error ? err.message : "发送终端输入失败",
            });
          });
        return;
      }
      if (type === "resize") {
        const cols = asIntOrNull(msg.cols);
        const rows = asIntOrNull(msg.rows);
        if (cols && rows) {
          sendChain = sendChain
            .then(() => sendHubTerminalInput(client, { terminalId, cols, rows }))
            .catch(() => {});
        }
      }
    },
    close() {
      if (closed) return;
      closed = true;
      abort.abort();
    },
  };
}
