import type { HubVoicePreset } from "../types/api";
import {
  DEFAULT_WEB_OPUS_BITRATE,
  hasWebCodecsAudioGlobals,
  probeWebOpusSupport,
  WebOpusDecoder,
  WebOpusEncoder,
} from "./webOpusCodec";

export type WebVoiceCallPhase =
  | "idle"
  | "connecting"
  | "listening"
  | "speaking"
  | "retrying"
  | "ended"
  | "error";

export interface WebVoiceTranscriptLine {
  readonly id: string;
  readonly speaker: "user" | "agent";
  readonly seq: number;
  readonly text: string;
  readonly interim: boolean;
}

export interface WebVoiceAskQuestionState {
  readonly cascadeStepIndex: number;
  readonly answersCount: number;
}

export interface WebVoiceCallSnapshot {
  readonly phase: WebVoiceCallPhase;
  readonly isLive: boolean;
  readonly voiceName: string;
  readonly playbackSpeed: number;
  readonly dspEnabled: boolean;
  readonly lowBandwidthOpus: boolean;
  readonly webOpusSupported: boolean;
  readonly webOpusUnsupportedReason: string | null;
  readonly muted: boolean;
  readonly speakerMuted: boolean;
  readonly hasMicAccess: boolean;
  readonly captureSampleRate: number;
  readonly negotiatedCodec: "pcm" | "opus";
  readonly negotiatedOpusBitrate: number | null;
  readonly negotiatedDsp: boolean;
  readonly elapsedSeconds: number;
  readonly rttMs: number | null;
  readonly uplinkKbps: number;
  readonly downlinkKbps: number;
  readonly micLevel: number;
  readonly agentLevel: number;
  readonly statusMessage: string | null;
  readonly errorMessage: string | null;
  readonly lines: readonly WebVoiceTranscriptLine[];
  readonly activeAskQuestion: WebVoiceAskQuestionState | null;
  readonly activeEnvId: string | null;
  readonly activeThreadId: string | null;
  readonly activeThreadTitle: string;
  readonly activeHostLabel: string;
}

export const DEFAULT_HUB_VOICE_PRESETS: readonly HubVoicePreset[] = [
  { name: "Fola", toneLabel: "清亮沉稳", deepRgb: [30, 46, 108], coreRgb: [104, 142, 228], glintRgb: [206, 222, 250] },
  { name: "Arlo", toneLabel: "温暖醇厚", deepRgb: [92, 60, 28], coreRgb: [228, 180, 104], glintRgb: [248, 228, 188] },
  { name: "Cleo", toneLabel: "轻快灵动", deepRgb: [80, 36, 78], coreRgb: [200, 126, 192], glintRgb: [240, 208, 236] },
  { name: "Finn", toneLabel: "明朗自然", deepRgb: [28, 72, 68], coreRgb: [104, 176, 162], glintRgb: [200, 236, 226] },
  { name: "Gero", toneLabel: "干练低沉", deepRgb: [94, 48, 46], coreRgb: [226, 146, 128], glintRgb: [248, 212, 200] },
  { name: "Lora", toneLabel: "柔和知性", deepRgb: [26, 68, 94], coreRgb: [114, 182, 220], glintRgb: [208, 236, 248] },
  { name: "Neno", toneLabel: "松弛温和", deepRgb: [42, 64, 38], coreRgb: [140, 178, 116], glintRgb: [216, 234, 200] },
  { name: "Olin", toneLabel: "理性通透", deepRgb: [58, 48, 104], coreRgb: [158, 142, 226], glintRgb: [224, 218, 250] },
  { name: "Tari", toneLabel: "从容明晰", deepRgb: [76, 72, 28], coreRgb: [196, 190, 96], glintRgb: [238, 236, 196] },
];

const PREFS_STORAGE_KEY = "apsis.web.voice.prefs.v1";
const DOWNLINK_PCM_RATE = 24_000;
const JITTER_BUFFER_SEC = 0.04;
const BARGE_IN_RAMP_SEC = 0.015;
const MUTED_KEEPALIVE_INTERVAL = 10;

// ── Pure testable helpers ──

export function buildWebVoiceWsUrl(opts: {
  readonly baseUrl: string;
  readonly token: string;
  readonly threadId: string;
  readonly voice: string;
  readonly sampleRate: number;
  readonly playbackSpeed: number;
  readonly dspEnabled: boolean;
  readonly codec?: "pcm" | "opus";
  readonly opusBitrate?: number;
}): string {
  const originFallback =
    typeof window !== "undefined" && window.location?.origin
      ? window.location.origin
      : "http://127.0.0.1:3888";
  const httpBase = (opts.baseUrl || originFallback).replace(/\/+$/, "");
  const u = new URL(httpBase);
  u.protocol = u.protocol === "https:" ? "wss:" : "ws:";
  const prefix = u.pathname.replace(/\/+$/, "");
  u.pathname = `${prefix}/api/hub/voice/ws`;
  u.searchParams.set("token", opts.token);
  u.searchParams.set("threadId", opts.threadId);
  u.searchParams.set("voice", opts.voice);
  const clampedRate = Math.max(8_000, Math.min(96_000, Math.round(opts.sampleRate || 48_000)));
  u.searchParams.set("sampleRate", String(clampedRate));
  const clampedSpeed = Math.max(0.5, Math.min(2.5, opts.playbackSpeed || 1.0));
  u.searchParams.set("playbackSpeed", String(clampedSpeed));
  if (opts.codec === "opus") {
    u.searchParams.set("codec", "opus");
    if (opts.opusBitrate) {
      u.searchParams.set("opusBitrate", String(Math.max(8_000, Math.min(64_000, Math.round(opts.opusBitrate)))));
    }
  }
  if (opts.dspEnabled) {
    u.searchParams.set("dsp", "1");
  }
  return u.toString();
}

export function float32ToPcm16Le(input: Float32Array): Uint8Array<ArrayBuffer> {
  const buf = new ArrayBuffer(input.length * 2);
  const view = new DataView(buf);
  for (let i = 0; i < input.length; i++) {
    const raw = input[i] ?? 0;
    const clamped = Number.isFinite(raw) ? Math.max(-1, Math.min(1, raw)) : 0;
    const s = Math.max(-32768, Math.min(32767, Math.round(clamped * 32767)));
    view.setInt16(i * 2, s, true);
  }
  return new Uint8Array(buf);
}

export function pcm16LeToFloat32(bytes: Uint8Array): Float32Array<ArrayBuffer> {
  const count = Math.floor(bytes.byteLength / 2);
  const out = new Float32Array(count);
  const view = new DataView(bytes.buffer, bytes.byteOffset, count * 2);
  for (let i = 0; i < count; i++) {
    out[i] = view.getInt16(i * 2, true) / 32768;
  }
  return out;
}

export function computeFloat32RmsLevel(samples: Float32Array): number {
  if (samples.length === 0) return 0;
  let sumSq = 0;
  for (let i = 0; i < samples.length; i++) {
    const s = samples[i] ?? 0;
    sumSq += s * s;
  }
  const rms = Math.sqrt(sumSq / samples.length);
  return Math.max(0, Math.min(1, rms * 3.8));
}

export function smoothVoiceEnergy(previous: number, raw: number): number {
  const clamped = Math.max(0, Math.min(1, raw));
  const alpha = clamped >= previous ? 0.55 : 0.25;
  return Math.max(0, Math.min(1, previous + (clamped - previous) * alpha));
}

export function upsertWebVoiceTranscript(
  existing: readonly WebVoiceTranscriptLine[],
  speaker: "user" | "agent",
  seq: number,
  text: string,
  interim = false,
): WebVoiceTranscriptLine[] {
  const clean = text.trim();
  if (!clean) return [...existing];
  const id = `${speaker}:${seq}`;
  const idx = existing.findIndex((item) => item.id === id);
  if (idx >= 0) {
    const next = [...existing];
    next[idx] = { ...next[idx], text: clean, interim };
    return next;
  }
  const appended = [...existing, { id, speaker, seq, text: clean, interim }];
  return appended.length > 80 ? appended.slice(appended.length - 80) : appended;
}

export function formatWebVoiceDuration(seconds: number): string {
  const safe = Math.max(0, Math.floor(seconds));
  const mins = Math.floor(safe / 60);
  const secs = safe % 60;
  return `${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}`;
}

export function computeVoiceBitrateKbps(bytesDelta: number, windowMs: number): number {
  if (!Number.isFinite(bytesDelta) || !Number.isFinite(windowMs) || bytesDelta <= 0 || windowMs <= 0) {
    return 0;
  }
  return (bytesDelta * 8) / windowMs;
}

export function smoothVoiceBitrateKbps(previousKbps: number, rawKbps: number): number {
  if (!Number.isFinite(rawKbps) || rawKbps <= 0.05) return 0;
  if (!Number.isFinite(previousKbps) || previousKbps <= 0.05) return rawKbps;
  return previousKbps * 0.35 + rawKbps * 0.65;
}

export function formatVoiceBitrateKbps(kbps: number): string {
  if (!Number.isFinite(kbps) || kbps < 0.05) return "0";
  if (kbps >= 100) return String(Math.round(kbps));
  return kbps.toFixed(1);
}

export function formatWebVoiceTransportBadge(opts: {
  readonly captureSampleRate: number;
  readonly negotiatedCodec: "pcm" | "opus";
  readonly negotiatedDsp: boolean;
  readonly negotiatedOpusBitrate?: number | null;
}): string {
  const khz = opts.captureSampleRate >= 1000 ? `${Math.round(opts.captureSampleRate / 100) / 10}k` : `${opts.captureSampleRate}Hz`;
  const ratePart = opts.captureSampleRate !== 16_000 ? `${khz}→16k` : "16k PCM";
  const opusKbps = opts.negotiatedOpusBitrate
    ? `${Math.round(opts.negotiatedOpusBitrate / 1000)}k`
    : "24k";
  const codecPart = opts.negotiatedCodec === "opus" ? `Opus ${opusKbps}` : ratePart;
  return opts.negotiatedDsp ? `${codecPart} · Rust DSP` : codecPart;
}

function isLivePhase(phase: WebVoiceCallPhase): boolean {
  return (
    phase === "connecting" ||
    phase === "listening" ||
    phase === "speaking" ||
    phase === "retrying"
  );
}

interface SavedVoicePrefs {
  voiceName: string;
  playbackSpeed: number;
  dspEnabled: boolean;
  lowBandwidthOpus: boolean;
}

function loadSavedPrefs(): SavedVoicePrefs {
  const fallback: SavedVoicePrefs = {
    voiceName: "Fola",
    playbackSpeed: 1.0,
    dspEnabled: true,
    lowBandwidthOpus: true,
  };
  if (typeof window === "undefined") return fallback;
  try {
    const raw = window.localStorage.getItem(PREFS_STORAGE_KEY);
    if (!raw) return fallback;
    const parsed = JSON.parse(raw) as Partial<SavedVoicePrefs>;
    const voiceName =
      typeof parsed.voiceName === "string" &&
      DEFAULT_HUB_VOICE_PRESETS.some((v) => v.name === parsed.voiceName)
        ? parsed.voiceName
        : "Fola";
    const playbackSpeed =
      typeof parsed.playbackSpeed === "number" &&
      Number.isFinite(parsed.playbackSpeed) &&
      parsed.playbackSpeed >= 0.75 &&
      parsed.playbackSpeed <= 2.0
        ? parsed.playbackSpeed
        : 1.0;
    const dspEnabled = typeof parsed.dspEnabled === "boolean" ? parsed.dspEnabled : true;
    const lowBandwidthOpus =
      typeof parsed.lowBandwidthOpus === "boolean" ? parsed.lowBandwidthOpus : true;
    return { voiceName, playbackSpeed, dspEnabled, lowBandwidthOpus };
  } catch {
    return fallback;
  }
}

function savePrefs(prefs: SavedVoicePrefs): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(PREFS_STORAGE_KEY, JSON.stringify(prefs));
  } catch {
    // ignore storage quota errors
  }
}

/**
 * Inline AudioWorklet processor source that emits raw mono Float32 frames (~20ms batches)
 * off the main UI thread without requiring an external static worklet script URL.
 */
const WORKLET_PROCESSOR_SOURCE = `
class ApsisMicCaptureProcessor extends AudioWorkletProcessor {
  constructor(options) {
    super();
    const target = (options && options.processorOptions && options.processorOptions.frameSamples) || 960;
    this._target = Math.max(128, target);
    this._buf = new Float32Array(this._target);
    this._offset = 0;
  }
  process(inputs) {
    const input = inputs && inputs[0] && inputs[0][0];
    if (!input || input.length === 0) return true;
    let i = 0;
    while (i < input.length) {
      const copy = Math.min(input.length - i, this._target - this._offset);
      this._buf.set(input.subarray(i, i + copy), this._offset);
      this._offset += copy;
      i += copy;
      if (this._offset >= this._target) {
        const chunk = this._buf.slice();
        this.port.postMessage(chunk.buffer, [chunk.buffer]);
        this._offset = 0;
      }
    }
    return true;
  }
}
registerProcessor("apsis-mic-capture", ApsisMicCaptureProcessor);
`;

export interface StartWebVoiceCallParams {
  readonly baseUrl: string;
  readonly token: string;
  readonly envId: string;
  readonly hostLabel: string;
  readonly threadId: string;
  readonly threadTitle: string;
  readonly keepTranscript?: boolean;
  readonly resetElapsed?: boolean;
  readonly serverSupportsOpus?: boolean;
}

/**
 * Browser full-duplex Hub live voice call controller (`/api/hub/voice/ws`).
 * - Captures native browser sample rate (48kHz / 44.1kHz) via AudioWorklet (with ScriptProcessor fallback)
 *   and delegates Catmull-Rom cubic resampling -> 16kHz + 80Hz HPF + AGC + soft limiter + VAD to Rust Stage 4 Daemon (`dsp=1`).
 * - Schedules 24kHz downlink PCM frames on Web Audio with 40ms jitter smoothing and click-free 15ms barge-in ramp.
 */
export class WebHubVoiceCallController {
  private listeners = new Set<(snap: WebVoiceCallSnapshot) => void>();
  private snapshot: WebVoiceCallSnapshot;

  private ws: WebSocket | null = null;
  private audioCtx: AudioContext | null = null;
  private micStream: MediaStream | null = null;
  private micSource: MediaStreamAudioSourceNode | null = null;
  private workletNode: AudioWorkletNode | null = null;
  private scriptNode: ScriptProcessorNode | null = null;
  private silentSinkGain: GainNode | null = null;
  private playbackGain: GainNode | null = null;
  private workletBlobUrl: string | null = null;
  private scheduledSources = new Set<AudioBufferSourceNode>();
  private nextPlayTime = 0;
  private opusEncoder: WebOpusEncoder | null = null;
  private opusDecoder: WebOpusDecoder | null = null;
  private negotiatedCodecRuntime: "pcm" | "opus" = "pcm";

  private sessionSeq = 0;
  private bridgeReady = false;
  private userStopped = true;
  private mutedSkippedFrames = 0;
  private syntheticSeq = 0;
  private lastAgentAudioAt = 0;
  private lastMicEmitAt = 0;
  private lastAgentEmitAt = 0;
  private lastPingAt = 0;
  private smoothedMic = 0;
  private smoothedAgent = 0;
  private txBytesWindow = 0;
  private rxBytesWindow = 0;
  private smoothedTxKbps = 0;
  private smoothedRxKbps = 0;
  private tickInterval: number | null = null;
  private lastParams: StartWebVoiceCallParams | null = null;

  constructor() {
    const prefs = loadSavedPrefs();
    const initialWebOpus = hasWebCodecsAudioGlobals();
    const insecureContext = typeof window !== "undefined" && window.isSecureContext === false;
    this.snapshot = {
      phase: "idle",
      isLive: false,
      voiceName: prefs.voiceName,
      playbackSpeed: prefs.playbackSpeed,
      dspEnabled: prefs.dspEnabled,
      lowBandwidthOpus: prefs.lowBandwidthOpus,
      webOpusSupported: initialWebOpus,
      webOpusUnsupportedReason: initialWebOpus
        ? null
        : insecureContext
          ? "非 HTTPS 安全上下文，浏览器 WebCodecs Opus 不可用"
          : "当前浏览器不支持 WebCodecs Opus 编解码",
      muted: false,
      speakerMuted: false,
      hasMicAccess: true,
      captureSampleRate: 48_000,
      negotiatedCodec: "pcm",
      negotiatedOpusBitrate: null,
      negotiatedDsp: false,
      elapsedSeconds: 0,
      rttMs: null,
      uplinkKbps: 0,
      downlinkKbps: 0,
      micLevel: 0,
      agentLevel: 0,
      statusMessage: null,
      errorMessage: null,
      lines: [],
      activeAskQuestion: null,
      activeEnvId: null,
      activeThreadId: null,
      activeThreadTitle: "",
      activeHostLabel: "",
    };
  }

  getSnapshot(): WebVoiceCallSnapshot {
    return this.snapshot;
  }

  subscribe(cb: (snap: WebVoiceCallSnapshot) => void): () => void {
    this.listeners.add(cb);
    return () => {
      this.listeners.delete(cb);
    };
  }

  private update(patch: Partial<WebVoiceCallSnapshot> | ((prev: WebVoiceCallSnapshot) => WebVoiceCallSnapshot)): void {
    const next = typeof patch === "function" ? patch(this.snapshot) : { ...this.snapshot, ...patch };
    const normalized: WebVoiceCallSnapshot = {
      ...next,
      isLive: isLivePhase(next.phase),
    };
    this.snapshot = normalized;
    for (const cb of this.listeners) {
      cb(normalized);
    }
  }

  selectVoice(voiceName: string): void {
    if (this.snapshot.voiceName === voiceName) return;
    this.update({ voiceName });
    savePrefs({
      voiceName,
      playbackSpeed: this.snapshot.playbackSpeed,
      dspEnabled: this.snapshot.dspEnabled,
      lowBandwidthOpus: this.snapshot.lowBandwidthOpus,
    });
    if (this.snapshot.isLive && this.lastParams) {
      void this.startCall({ ...this.lastParams, keepTranscript: true, resetElapsed: false });
    }
  }

  setPlaybackSpeed(speed: number): void {
    const clamped = Math.max(0.75, Math.min(2.0, speed));
    this.update({ playbackSpeed: clamped });
    savePrefs({
      voiceName: this.snapshot.voiceName,
      playbackSpeed: clamped,
      dspEnabled: this.snapshot.dspEnabled,
      lowBandwidthOpus: this.snapshot.lowBandwidthOpus,
    });
    this.sendJson({ type: "settings_update", playbackSpeed: clamped });
  }

  setDspEnabled(enabled: boolean): void {
    if (this.snapshot.dspEnabled === enabled) return;
    this.update({ dspEnabled: enabled });
    savePrefs({
      voiceName: this.snapshot.voiceName,
      playbackSpeed: this.snapshot.playbackSpeed,
      dspEnabled: enabled,
      lowBandwidthOpus: this.snapshot.lowBandwidthOpus,
    });
    if (this.snapshot.isLive && this.lastParams) {
      void this.startCall({ ...this.lastParams, keepTranscript: true, resetElapsed: false });
    }
  }

  setLowBandwidthOpus(enabled: boolean): void {
    if (this.snapshot.lowBandwidthOpus === enabled) return;
    this.update({ lowBandwidthOpus: enabled });
    savePrefs({
      voiceName: this.snapshot.voiceName,
      playbackSpeed: this.snapshot.playbackSpeed,
      dspEnabled: this.snapshot.dspEnabled,
      lowBandwidthOpus: enabled,
    });
    if (this.snapshot.isLive && this.lastParams) {
      void this.startCall({ ...this.lastParams, keepTranscript: true, resetElapsed: false });
    }
  }

  async refreshOpusSupport(sampleRate?: number): Promise<boolean> {
    const res = await probeWebOpusSupport(
      sampleRate ?? this.snapshot.captureSampleRate,
      DEFAULT_WEB_OPUS_BITRATE,
    );
    this.update({
      webOpusSupported: res.supported,
      webOpusUnsupportedReason: res.reason,
    });
    return res.supported;
  }

  toggleMute(): void {
    if (!this.snapshot.isLive) return;
    if (!this.snapshot.hasMicAccess && this.snapshot.muted) {
      this.update({ statusMessage: "当前浏览器未授予麦克风权限（或处于非 HTTPS 局域网地址），可使用文字指令" });
      return;
    }
    const next = !this.snapshot.muted;
    this.update({ muted: next, micLevel: next ? 0 : this.snapshot.micLevel });
  }

  toggleSpeakerMute(): void {
    const next = !this.snapshot.speakerMuted;
    this.update({ speakerMuted: next });
    if (this.playbackGain && this.audioCtx) {
      this.playbackGain.gain.setTargetAtTime(next ? 0 : 1, this.audioCtx.currentTime, 0.01);
    }
  }

  clearTranscriptIfDifferentThread(threadId: string): void {
    if (this.snapshot.isLive) return;
    if (this.snapshot.activeThreadId && this.snapshot.activeThreadId !== threadId && this.snapshot.lines.length > 0) {
      this.update((prev) => ({
        ...prev,
        activeThreadId: null,
        activeThreadTitle: "",
        lines: [],
        errorMessage: null,
      }));
    }
  }

  sendTextTranscript(text: string): void {
    const clean = text.trim();
    if (!clean || !this.snapshot.isLive) return;
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) {
      this.update({ errorMessage: "语音通道连接中，请接通后再发送文字指令" });
      return;
    }
    this.sendJson({ type: "user_transcript", text: clean, isFinal: true });
    this.syntheticSeq -= 1;
    this.update((prev) => ({
      ...prev,
      errorMessage: null,
      lines: upsertWebVoiceTranscript(prev.lines, "user", this.syntheticSeq, clean, false),
    }));
  }

  async startCall(params: StartWebVoiceCallParams): Promise<void> {
    const seq = ++this.sessionSeq;
    this.teardownResources(false);
    this.lastParams = params;
    this.userStopped = false;
    this.bridgeReady = false;
    this.mutedSkippedFrames = 0;
    this.lastAgentAudioAt = 0;
    this.smoothedMic = 0;
    this.smoothedAgent = 0;
    this.lastPingAt = performance.now();

    this.update((prev) => ({
      ...prev,
      phase: "connecting",
      activeEnvId: params.envId,
      activeThreadId: params.threadId,
      activeThreadTitle: params.threadTitle,
      activeHostLabel: params.hostLabel,
      elapsedSeconds: params.resetElapsed === false ? prev.elapsedSeconds : 0,
      rttMs: null,
      uplinkKbps: 0,
      downlinkKbps: 0,
      micLevel: 0,
      agentLevel: 0,
      negotiatedCodec: "pcm",
      negotiatedOpusBitrate: null,
      negotiatedDsp: false,
      statusMessage: "正在初始化浏览器音频与 Hub 语音通道…",
      errorMessage: null,
      activeAskQuestion: null,
      lines: params.keepTranscript ? prev.lines : [],
    }));

    // 1. Initialize Web AudioContext (must be created inside user gesture call stack)
    let audioCtx: AudioContext | null = null;
    try {
      const AudioCtxCtor =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
      if (AudioCtxCtor) {
        audioCtx = new AudioCtxCtor({ latencyHint: "interactive" });
        if (audioCtx.state === "suspended") {
          await audioCtx.resume().catch(() => {});
        }
      }
    } catch {
      audioCtx = null;
    }

    if (seq !== this.sessionSeq || this.userStopped) {
      audioCtx?.close().catch(() => {});
      return;
    }

    this.audioCtx = audioCtx;
    const captureSampleRate = audioCtx?.sampleRate ?? 48_000;
    if (audioCtx) {
      const gain = audioCtx.createGain();
      gain.gain.value = this.snapshot.speakerMuted ? 0 : 1;
      gain.connect(audioCtx.destination);
      this.playbackGain = gain;
    }

    // 2. Request microphone permission gracefully (listen + text-inject fallback if unavailable/denied)
    let hasMicAccess = false;
    let micNotice: string | null = null;
    if (audioCtx && typeof navigator !== "undefined" && navigator.mediaDevices?.getUserMedia) {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({
          audio: {
            channelCount: 1,
            echoCancellation: true,
            noiseSuppression: true,
            autoGainControl: true,
          },
          video: false,
        });
        if (seq !== this.sessionSeq || this.userStopped) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        this.micStream = stream;
        hasMicAccess = true;
        await this.attachMicCapturePipeline(audioCtx, stream, seq);
      } catch (err) {
        hasMicAccess = false;
        const name = err instanceof Error ? err.name : "";
        micNotice =
          name === "NotAllowedError"
            ? "未授予麦克风权限，已切为收听 + 文字指令模式"
            : "麦克风暂不可用，已切为收听 + 文字指令模式";
      }
    } else {
      hasMicAccess = false;
      micNotice =
        typeof window !== "undefined" && !window.isSecureContext
          ? "非 HTTPS 安全上下文无法采集麦克风，已切为收听 + 文字指令模式"
          : "浏览器不支持麦克风采集，已切为收听 + 文字指令模式";
    }

    if (seq !== this.sessionSeq || this.userStopped) return;

    // 3. Negotiate browser-side WebCodecs Opus encoder/decoder if low-bandwidth mode is enabled
    let requestedCodec: "pcm" | "opus" = "pcm";
    let wsSampleRate = captureSampleRate;
    let opusFallbackNotice: string | null = null;
    const wantsOpus = this.snapshot.lowBandwidthOpus && params.serverSupportsOpus !== false;
    if (wantsOpus) {
      const probe = await probeWebOpusSupport(captureSampleRate, DEFAULT_WEB_OPUS_BITRATE);
      if (seq !== this.sessionSeq || this.userStopped) return;
      this.update({
        webOpusSupported: probe.supported,
        webOpusUnsupportedReason: probe.reason,
      });
      if (probe.supported && probe.encoderConfig) {
        try {
          this.opusEncoder = new WebOpusEncoder({
            captureSampleRate,
            encoderSampleRate: probe.encoderSampleRate,
            config: probe.encoderConfig,
            onPacket: (packet) => {
              if (seq !== this.sessionSeq || this.userStopped || !this.bridgeReady) return;
              const sock = this.ws;
              if (!sock || sock.readyState !== WebSocket.OPEN) return;
              if (sock.bufferedAmount > 64 * 1024) return;
              this.txBytesWindow += packet.byteLength;
              sock.send(packet);
            },
            onError: () => {
              // Transient encoder drop is ignored to preserve live call stability
            },
          });
          this.opusDecoder = new WebOpusDecoder({
            sampleRate: DOWNLINK_PCM_RATE,
            onPcm: (samples, decodedSampleRate) => {
              if (seq !== this.sessionSeq || this.userStopped) return;
              this.handleDecodedAgentAudio(samples, decodedSampleRate);
            },
            onError: () => {
              // Reset decoder cleanly on malformed packet rather than crashing call
              this.opusDecoder?.reset();
            },
          });
          requestedCodec = "opus";
          wsSampleRate = probe.encoderSampleRate;
        } catch {
          this.closeOpusCodecs();
          requestedCodec = "pcm";
          opusFallbackNotice = "浏览器 Opus 初始化失败，已自动回退 48k→16k PCM";
        }
      } else {
        opusFallbackNotice = probe.reason ? `${probe.reason}，已自动回退 48k→16k PCM` : null;
      }
    }

    const connectingStatus =
      micNotice ??
      opusFallbackNotice ??
      (requestedCodec === "opus"
        ? `正在连接 Hub 语音 (Opus 24k${this.snapshot.dspEnabled ? " · Rust DSP" : ""})…`
        : `正在连接 Hub 语音 (${Math.round(captureSampleRate / 100) / 10}kHz${this.snapshot.dspEnabled ? " · Rust DSP" : ""})…`);

    const preserveMuted = params.resetElapsed === false ? this.snapshot.muted : false;
    this.update({
      captureSampleRate,
      hasMicAccess,
      muted: !hasMicAccess || preserveMuted,
      statusMessage: connectingStatus,
    });

    // 4. Open WebSocket to Daemon `/api/hub/voice/ws`
    const wsUrl = buildWebVoiceWsUrl({
      baseUrl: params.baseUrl,
      token: params.token,
      threadId: params.threadId,
      voice: this.snapshot.voiceName,
      sampleRate: wsSampleRate,
      playbackSpeed: this.snapshot.playbackSpeed,
      dspEnabled: this.snapshot.dspEnabled,
      codec: requestedCodec,
      opusBitrate: requestedCodec === "opus" ? DEFAULT_WEB_OPUS_BITRATE : undefined,
    });

    let ws: WebSocket;
    try {
      ws = new WebSocket(wsUrl);
      ws.binaryType = "arraybuffer";
    } catch (err) {
      this.finishWithError(err instanceof Error ? err.message : "无法建立语音 WebSocket 连接");
      return;
    }

    this.ws = ws;
    this.startTickMonitor(seq);

    const dispatchBinaryDownlink = (bytes: Uint8Array) => {
      this.rxBytesWindow += bytes.byteLength;
      if (this.negotiatedCodecRuntime === "opus" && this.opusDecoder) {
        this.opusDecoder.decodePacket(bytes);
      } else {
        this.handleDownlinkPcm24k(bytes);
      }
    };

    ws.onmessage = (evt) => {
      if (seq !== this.sessionSeq || this.userStopped) return;
      if (typeof evt.data === "string") {
        this.handleServerJson(evt.data);
      } else if (evt.data instanceof ArrayBuffer) {
        dispatchBinaryDownlink(new Uint8Array(evt.data));
      } else if (evt.data instanceof Blob) {
        void evt.data.arrayBuffer().then((ab) => {
          if (seq === this.sessionSeq && !this.userStopped) {
            dispatchBinaryDownlink(new Uint8Array(ab));
          }
        });
      }
    };

    ws.onerror = () => {
      if (seq !== this.sessionSeq || this.userStopped) return;
      this.update({ statusMessage: "Hub 语音连接出现波动…" });
    };

    ws.onclose = (ev) => {
      if (seq !== this.sessionSeq || this.userStopped) return;
      const clean = ev.code === 1000 || ev.code === 1001;
      if (clean) {
        this.finishCleanly(ev.reason || "通话已结束");
      } else {
        this.finishWithError(ev.reason || `语音连接异常断开 (code=${ev.code})`);
      }
    };
  }

  stopCall(keepTranscript = true): void {
    this.sessionSeq += 1;
    this.userStopped = true;
    this.teardownResources(true);
    this.update((prev) => ({
      ...prev,
      phase: "idle",
      micLevel: 0,
      agentLevel: 0,
      rttMs: null,
      uplinkKbps: 0,
      downlinkKbps: 0,
      statusMessage: null,
      errorMessage: null,
      activeAskQuestion: null,
      lines: keepTranscript ? prev.lines : [],
    }));
  }

  dispose(): void {
    this.stopCall(false);
    this.listeners.clear();
  }

  private async attachMicCapturePipeline(
    audioCtx: AudioContext,
    stream: MediaStream,
    seq: number,
  ): Promise<void> {
    const source = audioCtx.createMediaStreamSource(stream);
    this.micSource = source;
    const silentGain = audioCtx.createGain();
    silentGain.gain.value = 0;
    silentGain.connect(audioCtx.destination);
    this.silentSinkGain = silentGain;

    const frameSamples = Math.max(160, Math.round(audioCtx.sampleRate * 0.02));
    const onCapturedFloat32 = (samples: Float32Array) => {
      if (seq !== this.sessionSeq || this.userStopped || !this.bridgeReady) return;
      this.handleCapturedMicSamples(samples);
    };

    if (audioCtx.audioWorklet && typeof Blob !== "undefined" && typeof URL !== "undefined") {
      try {
        const blob = new Blob([WORKLET_PROCESSOR_SOURCE], { type: "application/javascript" });
        const url = URL.createObjectURL(blob);
        this.workletBlobUrl = url;
        await audioCtx.audioWorklet.addModule(url);
        if (seq !== this.sessionSeq || this.userStopped) return;
        const worklet = new AudioWorkletNode(audioCtx, "apsis-mic-capture", {
          numberOfInputs: 1,
          numberOfOutputs: 1,
          channelCount: 1,
          processorOptions: { frameSamples },
        });
        worklet.port.onmessage = (ev: MessageEvent<ArrayBuffer>) => {
          onCapturedFloat32(new Float32Array(ev.data));
        };
        source.connect(worklet);
        worklet.connect(silentGain);
        this.workletNode = worklet;
        return;
      } catch {
        // Fallback to ScriptProcessorNode below
      }
    }

    const legacyProc = audioCtx.createScriptProcessor(1024, 1, 1);
    legacyProc.onaudioprocess = (ev) => {
      const ch = ev.inputBuffer.getChannelData(0);
      onCapturedFloat32(ch);
    };
    source.connect(legacyProc);
    legacyProc.connect(silentGain);
    this.scriptNode = legacyProc;
  }

  private handleCapturedMicSamples(samples: Float32Array): void {
    const ws = this.ws;
    if (!ws || ws.readyState !== WebSocket.OPEN) return;

    if (this.snapshot.muted) {
      if (this.smoothedMic > 0) {
        this.smoothedMic = 0;
        this.update({ micLevel: 0 });
      }
      this.mutedSkippedFrames += 1;
      if (this.mutedSkippedFrames % MUTED_KEEPALIVE_INTERVAL === 0) {
        if (this.negotiatedCodecRuntime === "opus" && this.opusEncoder) {
          this.opusEncoder.encodeSilenceFrame();
        } else {
          const silence = new Uint8Array(samples.length * 2);
          this.txBytesWindow += silence.byteLength;
          ws.send(silence);
        }
      }
      return;
    }

    this.mutedSkippedFrames = 0;
    const rawLevel = computeFloat32RmsLevel(samples);
    const nextSmooth = smoothVoiceEnergy(this.smoothedMic, rawLevel);
    this.smoothedMic = nextSmooth;
    const now = performance.now();
    if (now - this.lastMicEmitAt >= 45 && Math.abs(nextSmooth - this.snapshot.micLevel) >= 0.03) {
      this.lastMicEmitAt = now;
      this.update({ micLevel: nextSmooth });
    }

    if (this.negotiatedCodecRuntime === "opus" && this.opusEncoder) {
      this.opusEncoder.encodeSamples(samples);
      return;
    }

    // Drop stale mic audio under transient WebSocket backpressure (> 64 KB queued)
    if (ws.bufferedAmount > 64 * 1024) return;
    const pcmBytes = float32ToPcm16Le(samples);
    this.txBytesWindow += pcmBytes.byteLength;
    ws.send(pcmBytes);
  }

  private handleDownlinkPcm24k(bytes: Uint8Array): void {
    if (bytes.byteLength < 2) return;
    const samples = pcm16LeToFloat32(bytes);
    this.handleDecodedAgentAudio(samples, DOWNLINK_PCM_RATE);
  }

  private handleDecodedAgentAudio(samples: Float32Array<ArrayBuffer>, sampleRate: number): void {
    if (samples.length === 0) return;
    const now = performance.now();
    this.lastAgentAudioAt = now;

    const rawLevel = computeFloat32RmsLevel(samples);
    const nextSmooth = smoothVoiceEnergy(this.smoothedAgent, rawLevel);
    this.smoothedAgent = nextSmooth;

    const shouldFlipSpeaking =
      this.snapshot.phase === "connecting" || this.snapshot.phase === "listening";
    if (
      shouldFlipSpeaking ||
      (now - this.lastAgentEmitAt >= 45 && Math.abs(nextSmooth - this.snapshot.agentLevel) >= 0.03)
    ) {
      this.lastAgentEmitAt = now;
      this.update((prev) => ({
        ...prev,
        phase:
          prev.phase === "connecting" || prev.phase === "listening" || prev.phase === "speaking"
            ? "speaking"
            : prev.phase,
        agentLevel: nextSmooth,
      }));
    }

    const ctx = this.audioCtx;
    const gain = this.playbackGain;
    if (!ctx || !gain) return;
    if (ctx.state === "suspended") {
      void ctx.resume().catch(() => {});
    }

    try {
      const safeRate = Math.max(8_000, Math.min(96_000, Math.round(sampleRate || DOWNLINK_PCM_RATE)));
      const audioBuf = ctx.createBuffer(1, samples.length, safeRate);
      audioBuf.copyToChannel(samples, 0);
      const src = ctx.createBufferSource();
      src.buffer = audioBuf;
      src.connect(gain);

      const currentTime = ctx.currentTime;
      const startAt = Math.max(currentTime + JITTER_BUFFER_SEC, this.nextPlayTime);
      this.nextPlayTime = startAt + audioBuf.duration;

      this.scheduledSources.add(src);
      src.onended = () => {
        this.scheduledSources.delete(src);
      };
      src.start(startAt);
    } catch {
      // ignore closed AudioContext
    }
  }

  private bargeInClearAudio(): void {
    const ctx = this.audioCtx;
    const gain = this.playbackGain;
    this.lastAgentAudioAt = 0;
    this.smoothedAgent = 0;
    this.nextPlayTime = 0;

    if (ctx && gain) {
      const now = ctx.currentTime;
      try {
        gain.gain.cancelScheduledValues(now);
        gain.gain.setValueAtTime(gain.gain.value, now);
        gain.gain.linearRampToValueAtTime(0, now + BARGE_IN_RAMP_SEC);
      } catch {
        // ignore
      }
      const toStop = Array.from(this.scheduledSources);
      this.scheduledSources.clear();
      for (const src of toStop) {
        try {
          src.stop(now + BARGE_IN_RAMP_SEC + 0.002);
        } catch {
          // ignore
        }
      }
      try {
        gain.gain.setValueAtTime(this.snapshot.speakerMuted ? 0 : 1, now + BARGE_IN_RAMP_SEC + 0.005);
      } catch {
        // ignore
      }
    } else {
      this.scheduledSources.clear();
    }
  }

  private handleServerJson(raw: string): void {
    let msg: Record<string, unknown>;
    try {
      msg = JSON.parse(raw) as Record<string, unknown>;
    } catch {
      return;
    }
    const type = typeof msg.type === "string" ? msg.type : "";
    switch (type) {
      case "bridge_connecting":
        this.update({ phase: "connecting", statusMessage: "正在接入 Hub 语音…" });
        break;
      case "bridge_open": {
        this.bridgeReady = true;
        const negotiatedCodec = msg.codec === "opus" && this.opusEncoder && this.opusDecoder ? "opus" : "pcm";
        const negotiatedDsp = msg.nativeDsp === true;
        const negotiatedOpusBitrate =
          negotiatedCodec === "opus"
            ? typeof msg.opusBitrate === "number" && Number.isFinite(msg.opusBitrate)
              ? msg.opusBitrate
              : DEFAULT_WEB_OPUS_BITRATE
            : null;
        this.negotiatedCodecRuntime = negotiatedCodec;
        if (negotiatedCodec !== "opus") {
          this.closeOpusCodecs();
        }
        this.update((prev) => ({
          ...prev,
          negotiatedCodec,
          negotiatedOpusBitrate,
          negotiatedDsp,
          phase: prev.phase === "listening" || prev.phase === "speaking" ? prev.phase : "connecting",
          statusMessage:
            prev.phase === "listening" || prev.phase === "speaking"
              ? prev.statusMessage
              : "通道已连，正在唤醒语音模型…",
        }));
        this.sendJson({ type: "ping", ts: Date.now() });
        break;
      }
      case "pong": {
        const ts = typeof msg.ts === "number" ? msg.ts : 0;
        const rtt = ts > 0 ? Date.now() - ts : -1;
        if (rtt >= 0 && rtt <= 60_000) {
          this.update({ rttMs: rtt });
        }
        break;
      }
      case "status": {
        const state = typeof msg.state === "string" ? msg.state : "";
        const text = typeof msg.message === "string" ? msg.message : "";
        if (state === "listening") {
          this.bridgeReady = true;
          this.update({
            phase: "listening",
            statusMessage: this.snapshot.hasMicAccess ? "正在聆听…" : "收听中（文字指令可用）…",
          });
        } else if (state === "starting") {
          this.update({ phase: "connecting", statusMessage: "正在建立语音会话…" });
        } else if (state === "retrying") {
          this.update({ phase: "retrying", statusMessage: text || "网络波动，正在重连…" });
        } else if (state === "stopping") {
          this.finishCleanly(text || "通话已结束");
        } else if (state === "failed") {
          this.finishWithError(text || "Hub 语音通话失败");
        }
        break;
      }
      case "user_speech": {
        const text = typeof msg.text === "string" ? msg.text : "";
        const seq = typeof msg.seq === "number" ? msg.seq : 0;
        const interim = msg.interim === true;
        this.update((prev) => ({
          ...prev,
          lines: upsertWebVoiceTranscript(prev.lines, "user", seq, text, interim),
        }));
        break;
      }
      case "voice_transcript": {
        const text = typeof msg.text === "string" ? msg.text : "";
        const seq = typeof msg.seq === "number" ? msg.seq : 0;
        this.update((prev) => ({
          ...prev,
          lines: upsertWebVoiceTranscript(prev.lines, "agent", seq, text, false),
        }));
        break;
      }
      case "clear_audio":
        this.opusDecoder?.reset();
        this.bargeInClearAudio();
        this.update((prev) => ({
          ...prev,
          phase: prev.phase === "speaking" ? "listening" : prev.phase,
          agentLevel: 0,
          statusMessage: "已打断，正在聆听…",
        }));
        break;
      case "ask_question_progress": {
        const stepIdx = typeof msg.cascadeStepIndex === "number" ? msg.cascadeStepIndex : 0;
        const answers = Array.isArray(msg.answers) ? msg.answers.length : 0;
        this.update({
          activeAskQuestion: { cascadeStepIndex: stepIdx, answersCount: answers },
        });
        break;
      }
      case "bridge_closed": {
        const abnormal = msg.abnormal === true;
        const reason = typeof msg.reason === "string" ? msg.reason : "";
        if (abnormal) {
          this.finishWithError(reason || "Hub 语音连接异常断开");
        } else {
          this.finishCleanly(reason || "通话已结束");
        }
        break;
      }
      case "error": {
        const text = typeof msg.message === "string" ? msg.message : "语音通道错误";
        this.finishWithError(text);
        break;
      }
      default:
        break;
    }
  }

  private startTickMonitor(seq: number): void {
    if (this.tickInterval !== null) {
      window.clearInterval(this.tickInterval);
    }
    let lastSecTick = performance.now();
    let lastBitrateTick = lastSecTick;
    this.tickInterval = window.setInterval(() => {
      if (seq !== this.sessionSeq || this.userStopped) return;
      const now = performance.now();
      if (
        this.lastAgentAudioAt > 0 &&
        this.scheduledSources.size === 0 &&
        now - this.lastAgentAudioAt >= 420
      ) {
        this.lastAgentAudioAt = 0;
        this.smoothedAgent = 0;
        this.update((prev) => ({
          ...prev,
          phase: prev.phase === "speaking" ? "listening" : prev.phase,
          agentLevel: 0,
        }));
      }
      if (now - this.lastPingAt >= 20_000) {
        this.lastPingAt = now;
        this.sendJson({ type: "ping", ts: Date.now() });
      }
      const bitrateDt = now - lastBitrateTick;
      if (bitrateDt >= 1000) {
        lastBitrateTick = now;
        const txBytes = this.txBytesWindow;
        const rxBytes = this.rxBytesWindow;
        this.txBytesWindow = 0;
        this.rxBytesWindow = 0;
        const nextTx = smoothVoiceBitrateKbps(
          this.smoothedTxKbps,
          computeVoiceBitrateKbps(txBytes, bitrateDt),
        );
        const nextRx = smoothVoiceBitrateKbps(
          this.smoothedRxKbps,
          computeVoiceBitrateKbps(rxBytes, bitrateDt),
        );
        this.smoothedTxKbps = nextTx;
        this.smoothedRxKbps = nextRx;
        const shouldBumpSec =
          (this.snapshot.phase === "listening" || this.snapshot.phase === "speaking") &&
          now - lastSecTick >= 1000;
        if (shouldBumpSec) {
          lastSecTick += 1000;
        }
        if (
          shouldBumpSec ||
          Math.abs(nextTx - this.snapshot.uplinkKbps) >= 0.05 ||
          Math.abs(nextRx - this.snapshot.downlinkKbps) >= 0.05
        ) {
          this.update((prev) => ({
            ...prev,
            elapsedSeconds: shouldBumpSec ? prev.elapsedSeconds + 1 : prev.elapsedSeconds,
            uplinkKbps: nextTx,
            downlinkKbps: nextRx,
          }));
        }
      } else if (
        (this.snapshot.phase === "listening" || this.snapshot.phase === "speaking") &&
        now - lastSecTick >= 1000
      ) {
        lastSecTick += 1000;
        this.update((prev) => ({ ...prev, elapsedSeconds: prev.elapsedSeconds + 1 }));
      }
    }, 150);
  }

  private finishCleanly(message: string): void {
    this.userStopped = true;
    this.teardownResources(true);
    this.update((prev) => ({
      ...prev,
      phase: prev.phase === "error" ? "error" : "ended",
      statusMessage: message,
      micLevel: 0,
      agentLevel: 0,
      uplinkKbps: 0,
      downlinkKbps: 0,
    }));
  }

  private finishWithError(message: string): void {
    this.userStopped = true;
    this.teardownResources(true);
    this.update({
      phase: "error",
      errorMessage: message,
      statusMessage: message,
      micLevel: 0,
      agentLevel: 0,
      uplinkKbps: 0,
      downlinkKbps: 0,
    });
  }

  private sendJson(payload: Record<string, unknown>): void {
    if (this.ws && this.ws.readyState === WebSocket.OPEN) {
      try {
        this.ws.send(JSON.stringify(payload));
      } catch {
        // ignore
      }
    }
  }

  private closeOpusCodecs(): void {
    if (this.opusEncoder) {
      try {
        this.opusEncoder.close();
      } catch {
        // ignore
      }
      this.opusEncoder = null;
    }
    if (this.opusDecoder) {
      try {
        this.opusDecoder.close();
      } catch {
        // ignore
      }
      this.opusDecoder = null;
    }
  }

  private teardownResources(closeSocket: boolean): void {
    this.bridgeReady = false;
    this.negotiatedCodecRuntime = "pcm";
    this.txBytesWindow = 0;
    this.rxBytesWindow = 0;
    this.smoothedTxKbps = 0;
    this.smoothedRxKbps = 0;
    this.closeOpusCodecs();
    if (this.tickInterval !== null) {
      window.clearInterval(this.tickInterval);
      this.tickInterval = null;
    }
    if (closeSocket && this.ws) {
      const sock = this.ws;
      this.ws = null;
      try {
        sock.close(1000, "Client hangup");
      } catch {
        // ignore
      }
    } else if (this.ws) {
      const sock = this.ws;
      this.ws = null;
      try {
        sock.close(1000, "Reconnect");
      } catch {
        // ignore
      }
    }

    for (const src of this.scheduledSources) {
      try {
        src.stop();
      } catch {
        // ignore
      }
    }
    this.scheduledSources.clear();
    this.nextPlayTime = 0;

    try {
      this.workletNode?.disconnect();
    } catch {
      // ignore
    }
    this.workletNode = null;
    try {
      this.scriptNode?.disconnect();
    } catch {
      // ignore
    }
    this.scriptNode = null;
    try {
      this.micSource?.disconnect();
    } catch {
      // ignore
    }
    this.micSource = null;
    try {
      this.silentSinkGain?.disconnect();
    } catch {
      // ignore
    }
    this.silentSinkGain = null;
    try {
      this.playbackGain?.disconnect();
    } catch {
      // ignore
    }
    this.playbackGain = null;

    if (this.micStream) {
      this.micStream.getTracks().forEach((t) => t.stop());
      this.micStream = null;
    }
    if (this.audioCtx) {
      const ctx = this.audioCtx;
      this.audioCtx = null;
      void ctx.close().catch(() => {});
    }
    if (this.workletBlobUrl) {
      URL.revokeObjectURL(this.workletBlobUrl);
      this.workletBlobUrl = null;
    }
  }
}
