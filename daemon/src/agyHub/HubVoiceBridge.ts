import type { WSContext } from "hono/ws";
import {
  isNativeVoiceAvailable,
  nativeVoiceOpenSession,
  type NativeVoiceSessionHandle,
} from "../native/nativeBridge.ts";
import type { HubConnectClient } from "./HubConnectClient.ts";
import {
  ALLOWED_HUB_VOICE_NAMES,
  HUB_VOICE_PRESETS,
  decodeVoiceServerMessage,
  encodeVoiceAskQuestionProgress,
  encodeVoiceMicAudio,
  encodeVoiceSettingsUpdate,
  encodeVoiceUserTranscript,
  type HubVoicePreset,
  type VoiceAskQuestionAnswer,
} from "./VoiceProtoCodec.ts";

/**
 * Antigravity Hub Milestone 5 — Full-Duplex Live Voice Call Bridge.
 *
 * Bridges an Android client WebSocket (`/api/hub/voice/ws`) to the local
 * Antigravity Hub Voice proxy (`ws://127.0.0.1:<port>/voice/ws`, subprotocol
 * `jetski-voice-proto`):
 * - Client -> Daemon BINARY frames: raw 16kHz mono 16-bit LE PCM mic chunks
 *   -> wrapped as `VoiceClientMessage.mic_audio` protobuf frames to Hub.
 * - Client -> Daemon TEXT frames: JSON control commands (`settings_update`,
 *   `user_transcript`, `ask_question_progress`, `ping`).
 * - Hub -> Daemon BINARY protobuf (`VoiceServerMessage`):
 *   - `voice_audio` (24kHz mono 16-bit LE PCM) -> forwarded as raw BINARY frame
 *     to Android client (zero base64 overhead).
 *   - All control / transcript / barge-in (`clear_audio`) / status / timing /
 *     `ask_question_progress` events -> forwarded as clean JSON TEXT frames.
 */

export interface HubVoiceHealthResponse {
  readonly hubConnected: boolean;
  readonly ready: boolean;
  readonly state: string;
  readonly voices: readonly HubVoicePreset[];
  readonly defaultVoice: string;
  readonly supportedCodecs?: readonly ("pcm" | "opus")[];
}

export async function fetchHubVoiceHealth(
  client: HubConnectClient | null,
): Promise<HubVoiceHealthResponse> {
  const supportedCodecs: readonly ("pcm" | "opus")[] = isNativeVoiceAvailable()
    ? ["pcm", "opus"]
    : ["pcm"];
  if (!client) {
    return {
      hubConnected: false,
      ready: false,
      state: "offline",
      voices: HUB_VOICE_PRESETS,
      defaultVoice: "Fola",
      supportedCodecs,
    };
  }
  const health = await client.fetchVoiceHealth();
  if (!health) {
    return {
      hubConnected: false,
      ready: false,
      state: "offline",
      voices: HUB_VOICE_PRESETS,
      defaultVoice: "Fola",
      supportedCodecs,
    };
  }
  return {
    hubConnected: true,
    ready: health.ready,
    state: health.state,
    voices: HUB_VOICE_PRESETS,
    defaultVoice: "Fola",
    supportedCodecs,
  };
}

export interface HubVoiceSessionOptions {
  readonly hubBaseUrl: string;
  readonly conversationId: string;
  readonly voice?: string | null;
  readonly sampleRate?: number;
  readonly planModel?: number;
  readonly playbackSpeed?: number;
  /** Preferred Accept-Language header forwarded to Hub `/voice/ws` for ASR & Talker language hints. */
  readonly acceptLanguage?: string | null;
  /** Optional custom WebSocket factory (used in unit tests). */
  readonly createUpstreamSocket?: (
    url: string,
    protocols: string[],
    headers?: Readonly<Record<string, string>>,
  ) => WebSocket;
  /** Max transparent local Hub upstream reconnect attempts on abnormal drops (default 3). */
  readonly maxUpstreamReconnects?: number;
  /** Base backoff delay in ms for upstream reconnects (default 1000). */
  readonly reconnectBaseDelayMs?: number;
  /** Client inactivity timeout in ms before closing zombie sockets (default 75_000, 0 disables). */
  readonly clientIdleTimeoutMs?: number;
  /** Optional delay in ms before dialing upstream (e.g. after evicting a previous session on the same conversation). */
  readonly initialConnectDelayMs?: number;
  /** Optional callback fired once when the proxy session terminates. */
  readonly onSessionClosed?: () => void;
  /** Rust Stage 4: transport audio codec ("pcm" default for full backwards compatibility; "opus" for 12-16x bandwidth savings). */
  readonly codec?: "pcm" | "opus";
  /** Rust Stage 4: enable native 80Hz high-pass DC filter + noise-aware AGC + soft limiter + VAD on uplink mic PCM. */
  readonly enableDsp?: boolean;
  /** Target Opus bitrate in bps (8000..64000, default 24000) when codec="opus". */
  readonly opusBitrate?: number;
  /** Optional VAD speech threshold in dBFS (default -42). */
  readonly vadThresholdDb?: number;
}

export interface HubVoiceProxySession {
  handleClientMessage(data: unknown): void;
  close(code?: number, reason?: string): void;
  /** Resolves once the underlying upstream socket has closed (or immediately if already closed). */
  waitForUpstreamClosed?(timeoutMs?: number): Promise<void>;
}

const DEFAULT_ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,en;q=0.8";
const DEFAULT_CLIENT_IDLE_TIMEOUT_MS = 75_000;
const NON_RETRYABLE_FAILURE_REASONS = new Set<string>([
  "access_denied",
  "conversation_gone",
  "throttled",
]);

/**
 * RFC 6455 forbids sending pseudo status codes 1005 (No Status), 1006 (Abnormal Closure),
 * and 1015 (TLS Handshake) in a Close frame; Node `ws` throws RangeError on them.
 */
export function sanitizeWsCloseCode(code: number | undefined): number {
  if (typeof code !== "number" || !Number.isFinite(code)) return 1000;
  const n = Math.trunc(code);
  if (n === 1005 || n === 1006 || n === 1015) return 1011;
  if (n === 1000 || n === 1001 || (n >= 1002 && n <= 1014) || (n >= 3000 && n <= 4999)) {
    return n;
  }
  return 1011;
}

/** RFC 6455 close reason payload must not exceed 123 UTF-8 bytes. */
export function truncateWsCloseReason(reason: string, maxBytes = 120): string {
  const trimmed = reason.trim();
  if (!trimmed) return "";
  const enc = new TextEncoder();
  if (enc.encode(trimmed).length <= maxBytes) return trimmed;
  let out = "";
  let used = 0;
  for (const ch of trimmed) {
    const bytes = enc.encode(ch).length;
    if (used + bytes > maxBytes) break;
    out += ch;
    used += bytes;
  }
  return out;
}

export function normalizeAcceptLanguageHeader(raw: string | null | undefined): string {
  const trimmed = raw?.trim();
  if (!trimmed) return DEFAULT_ACCEPT_LANGUAGE;
  // Reject header injection characters and clamp overly long values
  const safe = trimmed.replace(/[\r\n]/g, "").slice(0, 128).trim();
  return safe || DEFAULT_ACCEPT_LANGUAGE;
}

function safeCloseClientWs(ws: WSContext, code: number, reason: string): void {
  try {
    ws.close(sanitizeWsCloseCode(code), truncateWsCloseReason(reason || "Upstream closed"));
  } catch {
    // Client socket already closed
  }
}

interface ActiveVoiceSessionEntry {
  readonly session: HubVoiceProxySession;
  readonly clientWs: WSContext;
}

/**
 * Ensures at most one live Hub voice proxy session exists per conversationId so fast
 * client reconnects / voice switches cleanly release the prior Hub `/voice/ws` session
 * instead of colliding inside `rapVoice.claimSession`.
 */
export class HubVoiceSessionRegistry {
  private readonly active = new Map<string, ActiveVoiceSessionEntry>();

  async evictIfActive(conversationId: string, waitMs = 220): Promise<boolean> {
    const prev = this.active.get(conversationId);
    if (!prev) return false;
    this.active.delete(conversationId);
    console.log(
      `[HubVoiceBridge] replacing active session conv=${conversationId.slice(0, 8)}`,
    );
    sendClientJson(prev.clientWs, {
      type: "bridge_closed",
      code: 1000,
      reason: "已被新的语音连接接管",
      abnormal: false,
    });
    prev.session.close(1000, "Replaced by newer voice session");
    safeCloseClientWs(prev.clientWs, 1000, "Replaced by newer voice session");
    if (prev.session.waitForUpstreamClosed) {
      await prev.session.waitForUpstreamClosed(waitMs);
    }
    return true;
  }

  register(conversationId: string, session: HubVoiceProxySession, clientWs: WSContext): void {
    this.active.set(conversationId, { session, clientWs });
  }

  unregister(conversationId: string, session: HubVoiceProxySession): void {
    const cur = this.active.get(conversationId);
    if (cur && cur.session === session) {
      this.active.delete(conversationId);
    }
  }

  size(): number {
    return this.active.size;
  }
}

function openNodeUpstreamWebSocket(
  url: string,
  protocols: string[],
  headers: Readonly<Record<string, string>>,
): WebSocket {
  // Node 22+/26+ undici WebSocket supports `{ protocols, headers }`; fallback to standard 2-arg form if unavailable.
  try {
    const WsCtor = WebSocket as unknown as new (
      u: string,
      opts: { protocols: string[]; headers: Readonly<Record<string, string>> },
    ) => WebSocket;
    return new WsCtor(url, { protocols, headers });
  } catch {
    return new WebSocket(url, protocols);
  }
}

function sendClientJson(ws: WSContext, payload: Record<string, unknown>): void {
  try {
    ws.send(JSON.stringify(payload));
  } catch {
    // Client socket already closed.
  }
}

const MAX_UPSTREAM_MIC_BUFFER_BYTES = 64 * 1024;

function normalizeBinarySync(data: unknown): Uint8Array | null {
  if (data instanceof Uint8Array) return data;
  if (data instanceof ArrayBuffer) return new Uint8Array(data);
  if (ArrayBuffer.isView(data)) {
    return new Uint8Array(data.buffer, data.byteOffset, data.byteLength);
  }
  return null;
}

async function normalizeBinaryInput(data: unknown): Promise<Uint8Array | null> {
  const sync = normalizeBinarySync(data);
  if (sync) return sync;
  if (typeof Blob !== "undefined" && data instanceof Blob) {
    return new Uint8Array(await data.arrayBuffer());
  }
  return null;
}

function formatUpstreamCloseMessage(code: number, reason: string): string {
  if (reason.trim()) return reason.trim();
  if (code === 1006) return "Hub 语音连接异常断开，请确认宿主机 agy --hub 正在运行";
  if (code === 1011) return "Hub 语音服务内部错误";
  return "";
}

export function createHubVoiceProxySession(
  clientWs: WSContext,
  opts: HubVoiceSessionOptions,
): HubVoiceProxySession {
  const voiceName =
    opts.voice && ALLOWED_HUB_VOICE_NAMES.has(opts.voice.trim())
      ? opts.voice.trim()
      : "Fola";
  const sampleRate =
    typeof opts.sampleRate === "number" && opts.sampleRate >= 8000 && opts.sampleRate <= 48000
      ? Math.round(opts.sampleRate)
      : 16000;
  const planModel =
    typeof opts.planModel === "number" && Number.isFinite(opts.planModel)
      ? Math.trunc(opts.planModel)
      : 0;
  const initialSpeed =
    typeof opts.playbackSpeed === "number" &&
    Number.isFinite(opts.playbackSpeed) &&
    opts.playbackSpeed >= 0.5 &&
    opts.playbackSpeed <= 2.5
      ? opts.playbackSpeed
      : 1.0;

  const requestedCodec: "pcm" | "opus" = opts.codec === "opus" ? "opus" : "pcm";
  const enableDsp = opts.enableDsp === true;
  const opusBitrate =
    typeof opts.opusBitrate === "number" && Number.isFinite(opts.opusBitrate)
      ? Math.max(8_000, Math.min(64_000, Math.round(opts.opusBitrate)))
      : 24_000;
  const vadThresholdDb =
    typeof opts.vadThresholdDb === "number" && Number.isFinite(opts.vadThresholdDb)
      ? opts.vadThresholdDb
      : -42.0;

  let voicePipeline: NativeVoiceSessionHandle | null = null;
  if (requestedCodec === "opus" || enableDsp || sampleRate !== 16000) {
    try {
      voicePipeline = nativeVoiceOpenSession({
        codec: requestedCodec,
        uplinkInputRate: sampleRate,
        downlinkRate: 24_000,
        opusBitrate,
        enableDsp,
        vadThresholdDb,
      });
    } catch {
      voicePipeline = null;
    }
  }
  const effectiveCodec: "pcm" | "opus" = voicePipeline?.codec === "opus" ? "opus" : "pcm";
  const upstreamSampleRate = voicePipeline ? voicePipeline.uplinkOutputRate : sampleRate;

  const wsBase = opts.hubBaseUrl
    .replace(/^https:/i, "wss:")
    .replace(/^http:/i, "ws:")
    .replace(/\/+$/, "");
  const params = new URLSearchParams({
    conversation_id: opts.conversationId,
    plan_model: String(planModel),
    sample_rate: String(upstreamSampleRate),
    voice: voiceName,
  });
  const upstreamUrl = `${wsBase}/voice/ws?${params.toString()}`;

  const maxUpstreamReconnects =
    typeof opts.maxUpstreamReconnects === "number" && opts.maxUpstreamReconnects >= 0
      ? Math.trunc(opts.maxUpstreamReconnects)
      : 3;
  const reconnectBaseDelayMs =
    typeof opts.reconnectBaseDelayMs === "number" && opts.reconnectBaseDelayMs >= 0
      ? Math.trunc(opts.reconnectBaseDelayMs)
      : 1000;
  const clientIdleTimeoutMs =
    typeof opts.clientIdleTimeoutMs === "number" && opts.clientIdleTimeoutMs >= 0
      ? Math.trunc(opts.clientIdleTimeoutMs)
      : DEFAULT_CLIENT_IDLE_TIMEOUT_MS;
  const initialConnectDelayMs =
    typeof opts.initialConnectDelayMs === "number" && opts.initialConnectDelayMs > 0
      ? Math.trunc(opts.initialConnectDelayMs)
      : 0;
  const acceptLanguage = normalizeAcceptLanguageHeader(opts.acceptLanguage);
  const upstreamHeaders: Readonly<Record<string, string>> = {
    "Accept-Language": acceptLanguage,
  };

  let closed = false;
  let micSeq = 0;
  let upstream: WebSocket | null = null;
  let upstreamClosing = false;
  let upstreamChain: Promise<void> = Promise.resolve();
  let clientBinaryChain: Promise<void> = Promise.resolve();
  let emittedError = false;
  let reconnectAttempt = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let idleTimer: ReturnType<typeof setTimeout> | null = null;
  let lastPlaybackSpeed = initialSpeed;
  let lastPlanModel: number | undefined = planModel !== 0 ? planModel : undefined;
  let lastTerminalFailureReason: string | null = null;
  let notifiedClosed = false;
  const upstreamClosedWaiters: Array<() => void> = [];

  const resolveUpstreamClosedWaiters = () => {
    while (upstreamClosedWaiters.length > 0) {
      upstreamClosedWaiters.shift()?.();
    }
  };

  const disposeVoicePipeline = () => {
    if (voicePipeline) {
      try {
        voicePipeline.close();
      } catch {
        // ignore
      }
      voicePipeline = null;
    }
  };

  const notifySessionClosed = () => {
    disposeVoicePipeline();
    if (notifiedClosed) return;
    notifiedClosed = true;
    opts.onSessionClosed?.();
  };

  const clearReconnectTimer = () => {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
  };

  const clearIdleTimer = () => {
    if (idleTimer) {
      clearTimeout(idleTimer);
      idleTimer = null;
    }
  };

  const touchClientActivity = () => {
    if (closed || clientIdleTimeoutMs <= 0) return;
    clearIdleTimer();
    idleTimer = setTimeout(() => {
      idleTimer = null;
      if (closed) return;
      console.warn(
        `[HubVoiceBridge] client idle timeout (${clientIdleTimeoutMs}ms) conv=${opts.conversationId.slice(0, 8)}`,
      );
      closeInternal(1001, "Voice client idle timeout");
      safeCloseClientWs(clientWs, 1001, "Voice client idle timeout");
    }, clientIdleTimeoutMs);
    idleTimer.unref?.();
  };

  touchClientActivity();

  sendClientJson(clientWs, {
    type: "bridge_connecting",
    conversationId: opts.conversationId,
    voice: voiceName,
    sampleRate,
  });

  const dispatchUpstreamBytes = (bytes: Uint8Array) => {
    if (closed || bytes.length === 0) return;
    const decoded = decodeVoiceServerMessage(bytes);
    for (const ev of decoded) {
      if (ev.type === "voice_audio") {
        if (voicePipeline && effectiveCodec === "opus") {
          try {
            const down = voicePipeline.processDownlink(ev.pcm);
            for (const pkt of down.packets) {
              if (pkt.byteLength > 0) {
                clientWs.send(new Uint8Array(pkt));
              }
            }
          } catch {
            // Client closed or encoder failure
          }
        } else {
          try {
            // Send raw 24kHz PCM bytes directly as binary WS frame without extra copy when standalone
            const payload: Uint8Array<ArrayBuffer> =
              ev.pcm.byteOffset === 0 &&
              ev.pcm.byteLength === ev.pcm.buffer.byteLength &&
              ev.pcm.buffer instanceof ArrayBuffer
                ? (ev.pcm as Uint8Array<ArrayBuffer>)
                : new Uint8Array(ev.pcm);
            clientWs.send(payload);
          } catch {
            // Client closed
          }
        }
      } else {
        if (ev.type === "clear_audio") {
          // Purge any partial buffered Opus downlink samples immediately on barge-in
          voicePipeline?.resetDownlink();
        } else if (ev.type === "status") {
          if (ev.state === "listening") {
            lastTerminalFailureReason = null;
            console.log(
              `[HubVoiceBridge] listening conv=${opts.conversationId.slice(0, 8)} voice=${voiceName}`,
            );
          } else if (ev.state === "failed" && NON_RETRYABLE_FAILURE_REASONS.has(ev.failureReason)) {
            lastTerminalFailureReason = ev.failureReason;
          }
        }
        sendClientJson(clientWs, ev as unknown as Record<string, unknown>);
      }
    }
  };

  const connectUpstream = (isReconnect: boolean): boolean => {
    if (closed) return false;
    let sock: WebSocket;
    try {
      sock = opts.createUpstreamSocket
        ? opts.createUpstreamSocket(upstreamUrl, ["jetski-voice-proto"], upstreamHeaders)
        : openNodeUpstreamWebSocket(upstreamUrl, ["jetski-voice-proto"], upstreamHeaders);
      sock.binaryType = "arraybuffer";
    } catch (err) {
      if (!isReconnect) {
        closed = true;
        clearIdleTimer();
        notifySessionClosed();
        resolveUpstreamClosedWaiters();
        sendClientJson(clientWs, {
          type: "error",
          message: err instanceof Error ? err.message : "无法建立 Hub 语音连接",
        });
        safeCloseClientWs(clientWs, 1011, "Upstream failed");
        return false;
      }
      scheduleUpstreamReconnect(1006, err instanceof Error ? err.message : "无法重连 Hub 语音");
      return true;
    }

    upstream = sock;

    sock.onopen = () => {
      if (closed || upstream !== sock) return;
      const recovered = reconnectAttempt > 0;
      reconnectAttempt = 0;
      micSeq = 0;
      emittedError = false;
      lastTerminalFailureReason = null;
      console.log(
        `[HubVoiceBridge] upstream ${recovered ? "recovered" : "open"} conv=${opts.conversationId.slice(0, 8)} voice=${voiceName} lang=${acceptLanguage}`,
      );
      if (recovered) {
        sendClientJson(clientWs, {
          type: "status",
          state: "listening",
          failureReason: "unspecified",
          message: "Hub 语音已恢复",
          attempt: 0,
          maxAttempts: maxUpstreamReconnects,
          cascadeId: opts.conversationId,
        });
      } else {
        sendClientJson(clientWs, {
          type: "bridge_open",
          conversationId: opts.conversationId,
          voice: voiceName,
          sampleRate,
          playbackSpeed: lastPlaybackSpeed,
          codec: effectiveCodec,
          nativeDsp: Boolean(voicePipeline?.dspEnabled),
          downlinkSampleRate: 24000,
          ...(effectiveCodec === "opus"
            ? { opusBitrate: voicePipeline?.opusBitrate ?? opusBitrate, opusFrameMs: voicePipeline?.opusFrameMs ?? 20 }
            : {}),
        });
      }
      if (Math.abs(lastPlaybackSpeed - 1.0) > 0.01 || lastPlanModel !== undefined) {
        try {
          sock.send(
            encodeVoiceSettingsUpdate({
              playbackSpeed: Math.abs(lastPlaybackSpeed - 1.0) > 0.01 ? lastPlaybackSpeed : undefined,
              planModel: lastPlanModel,
            }),
          );
        } catch {
          // ignore
        }
      }
    };

    sock.onmessage = (evt) => {
      if (closed || upstream !== sock) return;
      const sync = normalizeBinarySync(evt.data);
      if (sync) {
        // Fast synchronous path preserves strict FIFO ordering between voice_audio and clear_audio
        dispatchUpstreamBytes(sync);
        return;
      }
      upstreamChain = upstreamChain.then(async () => {
        if (closed || upstream !== sock) return;
        const bytes = await normalizeBinaryInput(evt.data);
        if (bytes) dispatchUpstreamBytes(bytes);
      });
    };

    sock.onerror = () => {
      if (closed || upstream !== sock || emittedError) return;
      emittedError = true;
      // Avoid tearing down the client prematurely when transparent upstream reconnect is available
      if (reconnectAttempt >= maxUpstreamReconnects || lastTerminalFailureReason !== null) {
        sendClientJson(clientWs, {
          type: "error",
          message: "Hub 语音上游连接中断，请检查宿主机 agy --hub 状态",
        });
      }
    };

    sock.onclose = (ev) => {
      if (upstream === sock) {
        upstream = null;
      }
      upstreamClosing = false;
      resolveUpstreamClosedWaiters();
      if (closed) return;
      const reason = formatUpstreamCloseMessage(ev.code, ev.reason || "");
      const abnormal = ev.code !== 1000 && ev.code !== 1001;
      if (abnormal && lastTerminalFailureReason === null && reconnectAttempt < maxUpstreamReconnects) {
        scheduleUpstreamReconnect(ev.code, reason);
        return;
      }
      closed = true;
      clearReconnectTimer();
      clearIdleTimer();
      notifySessionClosed();
      if (abnormal) {
        console.warn(
          `[HubVoiceBridge] upstream closed abnormally conv=${opts.conversationId.slice(0, 8)} code=${ev.code} reason=${reason || "none"}`,
        );
      } else {
        console.log(
          `[HubVoiceBridge] upstream closed conv=${opts.conversationId.slice(0, 8)} code=${ev.code} reason=${reason || "none"}`,
        );
      }
      sendClientJson(clientWs, {
        type: "bridge_closed",
        code: ev.code,
        reason,
        abnormal,
      });
      safeCloseClientWs(clientWs, ev.code, reason || "Upstream closed");
    };

    return true;
  };

  const scheduleUpstreamReconnect = (code: number, reason: string) => {
    if (closed) return;
    reconnectAttempt += 1;
    const delayMs = reconnectBaseDelayMs * (1 << Math.min(reconnectAttempt - 1, 3));
    console.warn(
      `[HubVoiceBridge] upstream dropped conv=${opts.conversationId.slice(0, 8)} code=${code} retry=${reconnectAttempt}/${maxUpstreamReconnects} in ${delayMs}ms reason=${reason || "none"}`,
    );
    sendClientJson(clientWs, {
      type: "status",
      state: "retrying",
      failureReason: "connection_failed",
      message: `Hub 语音波动，正在自动重连 (${reconnectAttempt}/${maxUpstreamReconnects})…`,
      attempt: reconnectAttempt,
      maxAttempts: maxUpstreamReconnects,
      cascadeId: opts.conversationId,
    });
    clearReconnectTimer();
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null;
      if (!closed) {
        connectUpstream(true);
      }
    }, delayMs);
    reconnectTimer.unref?.();
  };

  const closeInternal = (code = 1000, reason = "Client closed") => {
    if (closed) return;
    closed = true;
    clearReconnectTimer();
    clearIdleTimer();
    notifySessionClosed();
    const activeUpstream = upstream;
    upstream = null;
    if (!activeUpstream) {
      resolveUpstreamClosedWaiters();
      return;
    }
    try {
      if (
        activeUpstream.readyState === WebSocket.OPEN ||
        activeUpstream.readyState === WebSocket.CONNECTING
      ) {
        upstreamClosing = true;
        activeUpstream.close(sanitizeWsCloseCode(code), truncateWsCloseReason(reason));
      } else {
        upstreamClosing = false;
        resolveUpstreamClosedWaiters();
      }
    } catch {
      upstreamClosing = false;
      resolveUpstreamClosedWaiters();
    }
  };

  if (initialConnectDelayMs > 0) {
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null;
      if (!closed) {
        connectUpstream(false);
      }
    }, initialConnectDelayMs);
    reconnectTimer.unref?.();
  } else if (!connectUpstream(false)) {
    return {
      handleClientMessage() {},
      close() {},
      waitForUpstreamClosed: async () => {},
    };
  }

  const handleClientJson = (rawText: string) => {
    if (closed) return;
    let parsed: Record<string, unknown>;
    try {
      parsed = JSON.parse(rawText) as Record<string, unknown>;
    } catch {
      return;
    }
    const type = typeof parsed.type === "string" ? parsed.type : "";
    if (type === "ping") {
      const clientTs =
        typeof parsed.ts === "number" && Number.isFinite(parsed.ts) ? parsed.ts : Date.now();
      sendClientJson(clientWs, { type: "pong", ts: clientTs, serverTs: Date.now() });
      return;
    }
    if (type === "settings_update") {
      const speed =
        typeof parsed.playbackSpeed === "number" &&
        Number.isFinite(parsed.playbackSpeed) &&
        parsed.playbackSpeed >= 0.5 &&
        parsed.playbackSpeed <= 2.5
          ? parsed.playbackSpeed
          : undefined;
      const pm =
        typeof parsed.planModel === "number" && Number.isFinite(parsed.planModel)
          ? Math.trunc(parsed.planModel)
          : undefined;
      if (speed !== undefined) lastPlaybackSpeed = speed;
      if (pm !== undefined) lastPlanModel = pm;
      if (upstream && upstream.readyState === WebSocket.OPEN && (speed !== undefined || pm !== undefined)) {
        upstream.send(encodeVoiceSettingsUpdate({ playbackSpeed: speed, planModel: pm }));
      }
      return;
    }
    if (!upstream || upstream.readyState !== WebSocket.OPEN) return;

    if (type === "user_transcript") {
      const text = typeof parsed.text === "string" ? parsed.text : "";
      const isFinal = parsed.isFinal === true;
      if (text.trim().length > 0) {
        upstream.send(encodeVoiceUserTranscript(text, isFinal));
      }
      return;
    }

    if (type === "ask_question_progress") {
      const stepIdx =
        typeof parsed.cascadeStepIndex === "number" && Number.isFinite(parsed.cascadeStepIndex)
          ? Math.trunc(parsed.cascadeStepIndex)
          : 0;
      const rawAnswers = Array.isArray(parsed.answers) ? parsed.answers : [];
      const answers: VoiceAskQuestionAnswer[] = rawAnswers.map((a) => {
        const o = (a && typeof a === "object" ? a : {}) as Record<string, unknown>;
        return {
          selectedOptionIds: Array.isArray(o.selectedOptionIds)
            ? o.selectedOptionIds.filter((s): s is string => typeof s === "string")
            : [],
          writeInResponse: typeof o.writeInResponse === "string" ? o.writeInResponse : "",
          skipped: o.skipped === true,
        };
      });
      upstream.send(encodeVoiceAskQuestionProgress({ cascadeStepIndex: stepIdx, answers }));
    }
  };

  const forwardMicPcm = (incoming: Uint8Array) => {
    if (closed || incoming.length === 0) return;
    if (!upstream || upstream.readyState !== WebSocket.OPEN) return;
    // Drop stale mic chunks during transient upstream stalls to prevent multi-second audio lag bursts.
    if (typeof upstream.bufferedAmount === "number" && upstream.bufferedAmount > MAX_UPSTREAM_MIC_BUFFER_BYTES) {
      return;
    }
    let pcmToSend: Uint8Array = incoming;
    if (voicePipeline) {
      try {
        const processed = voicePipeline.processUplink(incoming);
        if (processed.pcm16k.byteLength === 0) return;
        pcmToSend = processed.pcm16k;
      } catch {
        // Ignore corrupt/malformed Opus packet without tearing down live call
        return;
      }
    }
    micSeq += 1;
    try {
      upstream.send(encodeVoiceMicAudio(pcmToSend, micSeq));
    } catch {
      // ignore send errors on closing socket
    }
  };

  return {
    handleClientMessage(data: unknown) {
      if (closed) return;
      touchClientActivity();
      if (typeof data === "string") {
        handleClientJson(data);
        return;
      }
      const sync = normalizeBinarySync(data);
      if (sync) {
        forwardMicPcm(sync);
        return;
      }
      clientBinaryChain = clientBinaryChain.then(async () => {
        if (closed) return;
        const pcm = await normalizeBinaryInput(data);
        if (pcm) forwardMicPcm(pcm);
      });
    },
    close(code = 1000, reason = "Client closed") {
      closeInternal(code, reason);
    },
    waitForUpstreamClosed(timeoutMs = 220): Promise<void> {
      if (!upstream && !upstreamClosing) return Promise.resolve();
      return new Promise((resolve) => {
        let settled = false;
        const done = () => {
          if (settled) return;
          settled = true;
          clearTimeout(timer);
          resolve();
        };
        const timer = setTimeout(done, Math.max(0, timeoutMs));
        timer.unref?.();
        upstreamClosedWaiters.push(done);
      });
    },
  };
}
