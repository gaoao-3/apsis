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

async function normalizeBinaryInput(data: unknown): Promise<Uint8Array | null> {
  if (data instanceof Uint8Array) return data;
  if (data instanceof ArrayBuffer) return new Uint8Array(data);
  if (ArrayBuffer.isView(data)) {
    return new Uint8Array(data.buffer, data.byteOffset, data.byteLength);
  }
  if (typeof Blob !== "undefined" && data instanceof Blob) {
    return new Uint8Array(await data.arrayBuffer());
  }
  return null;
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

  let closed = false;
  let micSeq = 0;
  let upstream: WebSocket | null = null;

  sendClientJson(clientWs, {
    type: "bridge_connecting",
    conversationId: opts.conversationId,
    voice: voiceName,
    sampleRate,
  });

  try {
    upstream = opts.createUpstreamSocket
      ? opts.createUpstreamSocket(upstreamUrl, ["jetski-voice-proto"])
      : new WebSocket(upstreamUrl, ["jetski-voice-proto"]);
    upstream.binaryType = "arraybuffer";
  } catch (err) {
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
    return {
      handleClientMessage() {},
      close() {},
    };
  }

  upstream.onopen = () => {
    if (closed || !upstream) return;
    sendClientJson(clientWs, {
      type: "bridge_open",
      conversationId: opts.conversationId,
      voice: voiceName,
      sampleRate,
      playbackSpeed: initialSpeed,
    });
    if (Math.abs(initialSpeed - 1.0) > 0.01) {
      try {
        upstream.send(encodeVoiceSettingsUpdate({ playbackSpeed: initialSpeed }));
      } catch {
        // ignore
      }
    }
  };

  upstream.onmessage = (evt) => {
    if (closed) return;
    void normalizeBinaryInput(evt.data).then((bytes) => {
      if (closed || !bytes || bytes.length === 0) return;
      const decoded = decodeVoiceServerMessage(bytes);
      for (const ev of decoded) {
        if (ev.type === "voice_audio") {
          try {
            // Send raw 24kHz PCM bytes directly as binary WS frame
            clientWs.send(new Uint8Array(ev.pcm));
          } catch {
            // Client closed
          }
        } else {
          sendClientJson(clientWs, ev as unknown as Record<string, unknown>);
        }
      }
    });
  };

  upstream.onerror = () => {
    if (closed) return;
    sendClientJson(clientWs, {
      type: "error",
      message: "Hub 语音上游连接中断",
    });
  };

  upstream.onclose = (ev) => {
    if (closed) return;
    closed = true;
    sendClientJson(clientWs, {
      type: "bridge_closed",
      code: ev.code,
      reason: ev.reason || "",
    });
    try {
      clientWs.close(ev.code >= 1000 && ev.code < 5000 ? ev.code : 1000, ev.reason || "Upstream closed");
    } catch {
      // ignore
    }
  };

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
      sendClientJson(clientWs, { type: "pong", ts: Date.now() });
      return;
    }
    if (!upstream || upstream.readyState !== WebSocket.OPEN) return;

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
      if (speed !== undefined || pm !== undefined) {
        upstream.send(encodeVoiceSettingsUpdate({ playbackSpeed: speed, planModel: pm }));
      }
      return;
    }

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

  return {
    handleClientMessage(data: unknown) {
      if (closed) return;
      if (typeof data === "string") {
        handleClientJson(data);
        return;
      }
      void normalizeBinaryInput(data).then((pcm) => {
        if (closed || !pcm || pcm.length === 0) return;
        if (!upstream || upstream.readyState !== WebSocket.OPEN) return;
        micSeq += 1;
        try {
          upstream.send(encodeVoiceMicAudio(pcm, micSeq));
        } catch {
          // ignore send errors on closing socket
        }
      });
    },
    close(code = 1000, reason = "Client closed") {
      if (closed) return;
      closed = true;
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
