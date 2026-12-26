import type { WSContext } from "hono/ws";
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
}

export async function fetchHubVoiceHealth(
  client: HubConnectClient | null,
): Promise<HubVoiceHealthResponse> {
  if (!client) {
    return {
      hubConnected: false,
      ready: false,
      state: "offline",
      voices: HUB_VOICE_PRESETS,
      defaultVoice: "Fola",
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
    };
  }
  return {
    hubConnected: true,
    ready: health.ready,
    state: health.state,
    voices: HUB_VOICE_PRESETS,
    defaultVoice: "Fola",
  };
}

export interface HubVoiceSessionOptions {
  readonly hubBaseUrl: string;
  readonly conversationId: string;
  readonly voice?: string | null;
  readonly sampleRate?: number;
  readonly planModel?: number;
  readonly playbackSpeed?: number;
  /** Optional custom WebSocket factory (used in unit tests). */
  readonly createUpstreamSocket?: (url: string, protocols: string[]) => WebSocket;
  /** Max transparent local Hub upstream reconnect attempts on abnormal drops (default 3). */
  readonly maxUpstreamReconnects?: number;
  /** Base backoff delay in ms for upstream reconnects (default 1000). */
  readonly reconnectBaseDelayMs?: number;
}

export interface HubVoiceProxySession {
  handleClientMessage(data: unknown): void;
  close(code?: number, reason?: string): void;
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

  const wsBase = opts.hubBaseUrl
    .replace(/^https:/i, "wss:")
    .replace(/^http:/i, "ws:")
    .replace(/\/+$/, "");
  const params = new URLSearchParams({
    conversation_id: opts.conversationId,
    plan_model: String(planModel),
    sample_rate: String(sampleRate),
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

  let closed = false;
  let micSeq = 0;
  let upstream: WebSocket | null = null;
  let upstreamChain: Promise<void> = Promise.resolve();
  let clientBinaryChain: Promise<void> = Promise.resolve();
  let emittedError = false;
  let reconnectAttempt = 0;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let lastPlaybackSpeed = initialSpeed;
  let lastPlanModel: number | undefined = planModel !== 0 ? planModel : undefined;

  const clearReconnectTimer = () => {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
  };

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
      } else {
        sendClientJson(clientWs, ev as unknown as Record<string, unknown>);
      }
    }
  };

  const connectUpstream = (isReconnect: boolean): boolean => {
    if (closed) return false;
    let sock: WebSocket;
    try {
      sock = opts.createUpstreamSocket
        ? opts.createUpstreamSocket(upstreamUrl, ["jetski-voice-proto"])
        : new WebSocket(upstreamUrl, ["jetski-voice-proto"]);
      sock.binaryType = "arraybuffer";
    } catch (err) {
      if (!isReconnect) {
        closed = true;
        sendClientJson(clientWs, {
          type: "error",
          message: err instanceof Error ? err.message : "无法建立 Hub 语音连接",
        });
        try {
          clientWs.close(1011, "Upstream failed");
        } catch {
          // ignore
        }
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
      emittedError = false;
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
      if (reconnectAttempt >= maxUpstreamReconnects) {
        sendClientJson(clientWs, {
          type: "error",
          message: "Hub 语音上游连接中断，请检查宿主机 agy --hub 状态",
        });
      }
    };

    sock.onclose = (ev) => {
      if (closed || upstream !== sock) return;
      upstream = null;
      const reason = formatUpstreamCloseMessage(ev.code, ev.reason || "");
      const abnormal = ev.code !== 1000 && ev.code !== 1001;
      if (abnormal && reconnectAttempt < maxUpstreamReconnects) {
        scheduleUpstreamReconnect(ev.code, reason);
        return;
      }
      closed = true;
      clearReconnectTimer();
      if (abnormal) {
        console.warn(
          `[HubVoiceBridge] upstream closed abnormally conv=${opts.conversationId.slice(0, 8)} code=${ev.code} reason=${reason || "none"}`,
        );
      }
      sendClientJson(clientWs, {
        type: "bridge_closed",
        code: ev.code,
        reason,
        abnormal,
      });
      try {
        clientWs.close(ev.code >= 1000 && ev.code < 5000 ? ev.code : 1000, reason || "Upstream closed");
      } catch {
        // ignore
      }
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

  if (!connectUpstream(false)) {
    return {
      handleClientMessage() {},
      close() {},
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

  const forwardMicPcm = (pcm: Uint8Array) => {
    if (closed || pcm.length === 0) return;
    if (!upstream || upstream.readyState !== WebSocket.OPEN) return;
    // Drop stale mic chunks during transient upstream stalls to prevent multi-second audio lag bursts.
    if (typeof upstream.bufferedAmount === "number" && upstream.bufferedAmount > MAX_UPSTREAM_MIC_BUFFER_BYTES) {
      return;
    }
    micSeq += 1;
    try {
      upstream.send(encodeVoiceMicAudio(pcm, micSeq));
    } catch {
      // ignore send errors on closing socket
    }
  };

  return {
    handleClientMessage(data: unknown) {
      if (closed) return;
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
      if (closed) return;
      closed = true;
      clearReconnectTimer();
      try {
        if (upstream && (upstream.readyState === WebSocket.OPEN || upstream.readyState === WebSocket.CONNECTING)) {
          upstream.close(code, reason);
        }
      } catch {
        // ignore
      }
      upstream = null;
    },
  };
}
