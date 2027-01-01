/**
 * Browser-side Opus Low-Bandwidth Codec Engine built on standard WebCodecs
 * (`AudioEncoder` + `AudioDecoder` with raw RFC 6716 `"opus"` frames).
 *
 * Wire-compatible with Apsis Daemon Rust Stage 4 (`native/crates/apsis-core/src/voice.rs`):
 * - Uplink: Browser encodes 20ms mono frames at native Opus rate (48kHz / 24kHz / 16kHz;
 *   44.1kHz devices are resampled cleanly to 16kHz) -> raw RFC 6716 Opus packet (~60-100 B/20ms)
 *   -> Rust `OpusDecoder::new(16_000, 1)` decodes directly to 16kHz PCM + optional Rust DSP.
 * - Downlink: Daemon Rust `OpusEncoder` sends 20ms raw RFC 6716 Opus packets (24kHz VoIP)
 *   -> Browser `AudioDecoder` decodes to Float32 `AudioData` -> Web Audio plays natively at
 *   `AudioData.sampleRate` (zero manual decimation needed).
 */

export const DEFAULT_WEB_OPUS_BITRATE = 24_000;
export const OPUS_FRAME_DURATION_MS = 20;
export const OPUS_FRAME_DURATION_US = OPUS_FRAME_DURATION_MS * 1_000;
export const OPUS_DOWNLINK_CONFIG_RATE = 24_000;

export interface WebOpusEncoderExtraOptions {
  format?: "opus" | "ogg";
  frameDuration?: number;
  signal?: "auto" | "music" | "voice";
  application?: "voip" | "audio" | "lowdelay";
  complexity?: number;
  packetlossperc?: number;
  useinbandfec?: boolean;
  usedtx?: boolean;
}

export interface WebOpusAudioEncoderConfig extends AudioEncoderConfig {
  opus?: WebOpusEncoderExtraOptions;
}

export interface WebOpusSupportResult {
  readonly supported: boolean;
  readonly encoderSampleRate: 16_000 | 24_000 | 48_000;
  readonly encoderConfig: WebOpusAudioEncoderConfig | null;
  readonly reason: string | null;
}

const OPUS_HEAD_MAGIC = [0x4f, 0x70, 0x75, 0x73, 0x48, 0x65, 0x61, 0x64] as const; // "OpusHead"

/**
 * Selects the optimal RFC 6716 Opus encoder sample rate for the browser's AudioContext capture rate.
 * Native Opus rates (48kHz / 24kHz / 16kHz) pass through with zero JS resampling; non-Opus rates
 * (such as 44.1kHz Bluetooth headsets) resample cleanly to 16kHz (Hub ASR's native rate).
 */
export function selectOpusEncoderSampleRate(captureSampleRate: number): 16_000 | 24_000 | 48_000 {
  const rounded = Math.round(captureSampleRate);
  if (rounded === 48_000) return 48_000;
  if (rounded === 24_000) return 24_000;
  if (rounded === 16_000) return 16_000;
  return 16_000;
}

/**
 * Guards against forwarding an RFC 7845 `OpusHead` codec-config packet over WebSocket
 * as a raw audio frame (parity with Android `isOpusHeadPacket`).
 */
export function isOpusHeadPacket(data: Uint8Array): boolean {
  if (data.byteLength < OPUS_HEAD_MAGIC.length) return false;
  for (let i = 0; i < OPUS_HEAD_MAGIC.length; i++) {
    if (data[i] !== OPUS_HEAD_MAGIC[i]) return false;
  }
  return true;
}

/**
 * Streaming phase-continuous mono Float32 linear resampler used only when the browser's
 * hardware capture rate is not natively supported by Opus (e.g. 44.1kHz -> 16kHz).
 */
export class StreamingFloat32Resampler {
  private readonly inRate: number;
  private readonly outRate: number;
  private readonly step: number;
  private phase = 0;
  private prevSample = 0;
  private hasPrev = false;

  constructor(inRate: number, outRate: number) {
    this.inRate = Math.max(8_000, Math.min(192_000, Math.round(inRate || 48_000)));
    this.outRate = Math.max(8_000, Math.min(192_000, Math.round(outRate || 16_000)));
    this.step = this.inRate / this.outRate;
  }

  get inputRate(): number {
    return this.inRate;
  }

  get outputRate(): number {
    return this.outRate;
  }

  reset(): void {
    this.phase = 0;
    this.prevSample = 0;
    this.hasPrev = false;
  }

  process(input: Float32Array): Float32Array<ArrayBuffer> {
    if (input.length === 0) return new Float32Array(0);
    if (this.inRate === this.outRate) {
      const copy = new Float32Array(input.length);
      copy.set(input);
      return copy;
    }

    if (!this.hasPrev) {
      this.prevSample = input[0] ?? 0;
      this.hasPrev = true;
      this.phase = 0;
    }

    // Logical stream: index -1 is prevSample, indices [0 .. input.length - 1] are input[]
    const limit = input.length;
    const estLen = Math.max(1, Math.ceil((limit - this.phase) / this.step) + 1);
    const tmp = new Float32Array(estLen);
    let outIdx = 0;
    let pos = this.phase;

    while (pos < limit) {
      const idx = Math.floor(pos);
      const frac = pos - idx;
      const s0 = idx <= 0 ? (idx < 0 ? this.prevSample : (input[0] ?? 0)) : (input[idx] ?? 0);
      const s1 =
        idx + 1 < limit
          ? (input[idx + 1] ?? s0)
          : (input[limit - 1] ?? s0);
      const sample = s0 + (s1 - s0) * frac;
      tmp[outIdx++] = Number.isFinite(sample) ? Math.max(-1, Math.min(1, sample)) : 0;
      pos += this.step;
    }

    this.phase = pos - limit;
    this.prevSample = input[limit - 1] ?? 0;

    if (outIdx === tmp.length) return tmp;
    const exact = new Float32Array(outIdx);
    exact.set(tmp.subarray(0, outIdx));
    return exact;
  }
}

/**
 * Extracts channel-0 mono Float32 samples from a WebCodecs `AudioData` frame across
 * planar & interleaved browser formats (`f32-planar`, `f32`, `s16-planar`, `s16`, etc.).
 */
export function extractMonoFloat32FromAudioData(frame: AudioData): Float32Array<ArrayBuffer> {
  const frames = frame.numberOfFrames;
  if (frames <= 0) return new Float32Array(0);
  const out = new Float32Array(frames);

  // Fast path supported by Chromium/Blink and Firefox WebCodecs: direct conversion to f32-planar
  try {
    frame.copyTo(out, { planeIndex: 0, format: "f32-planar" });
    return out;
  } catch {
    // Fallback for WebKit / older implementations that disallow cross-format copyTo
  }

  const fmt = frame.format;
  const ch = Math.max(1, frame.numberOfChannels);
  if (fmt === "f32-planar") {
    frame.copyTo(out, { planeIndex: 0 });
    return out;
  }
  if (fmt === "f32") {
    const interleaved = new Float32Array(frames * ch);
    frame.copyTo(interleaved, { planeIndex: 0 });
    if (ch === 1) return interleaved;
    for (let i = 0; i < frames; i++) out[i] = interleaved[i * ch] ?? 0;
    return out;
  }
  if (fmt === "s16-planar") {
    const s16 = new Int16Array(frames);
    frame.copyTo(s16, { planeIndex: 0 });
    for (let i = 0; i < frames; i++) out[i] = (s16[i] ?? 0) / 32768;
    return out;
  }
  if (fmt === "s16") {
    const s16 = new Int16Array(frames * ch);
    frame.copyTo(s16, { planeIndex: 0 });
    for (let i = 0; i < frames; i++) out[i] = (s16[i * ch] ?? 0) / 32768;
    return out;
  }
  if (fmt === "s32-planar" || fmt === "s32") {
    const stride = fmt === "s32" ? ch : 1;
    const s32 = new Int32Array(frames * stride);
    frame.copyTo(s32, { planeIndex: 0 });
    for (let i = 0; i < frames; i++) out[i] = (s32[i * stride] ?? 0) / 2147483648;
    return out;
  }

  // Last-resort u8 unsigned PCM
  const stride = fmt === "u8" ? ch : 1;
  const u8 = new Uint8Array(frames * stride);
  frame.copyTo(u8, { planeIndex: 0 });
  for (let i = 0; i < frames; i++) out[i] = ((u8[i * stride] ?? 128) - 128) / 128;
  return out;
}

export function hasWebCodecsAudioGlobals(): boolean {
  return (
    typeof AudioEncoder !== "undefined" &&
    typeof AudioDecoder !== "undefined" &&
    typeof AudioData !== "undefined" &&
    typeof EncodedAudioChunk !== "undefined"
  );
}

const probeCache = new Map<string, Promise<WebOpusSupportResult>>();

export function clearWebOpusProbeCache(): void {
  probeCache.clear();
}

export function buildCandidateOpusEncoderConfigs(
  sampleRate: 16_000 | 24_000 | 48_000,
  bitrate = DEFAULT_WEB_OPUS_BITRATE,
): WebOpusAudioEncoderConfig[] {
  const safeBitrate = Math.max(8_000, Math.min(64_000, Math.round(bitrate)));
  return [
    {
      codec: "opus",
      sampleRate,
      numberOfChannels: 1,
      bitrate: safeBitrate,
      opus: {
        format: "opus",
        frameDuration: OPUS_FRAME_DURATION_US,
        application: "voip",
        signal: "voice",
        useinbandfec: true,
        packetlossperc: 5,
      },
    },
    {
      codec: "opus",
      sampleRate,
      numberOfChannels: 1,
      bitrate: safeBitrate,
      opus: {
        format: "opus",
        frameDuration: OPUS_FRAME_DURATION_US,
        signal: "voice",
      },
    },
    {
      codec: "opus",
      sampleRate,
      numberOfChannels: 1,
      bitrate: safeBitrate,
    },
  ];
}

/**
 * Probes real browser WebCodecs Opus encode + decode support (cached per sampleRate+bitrate).
 */
export function probeWebOpusSupport(
  captureSampleRate = 48_000,
  bitrate = DEFAULT_WEB_OPUS_BITRATE,
): Promise<WebOpusSupportResult> {
  const targetRate = selectOpusEncoderSampleRate(captureSampleRate);
  const key = `${targetRate}:${Math.round(bitrate)}`;
  const cached = probeCache.get(key);
  if (cached) return cached;

  const task = (async (): Promise<WebOpusSupportResult> => {
    if (!hasWebCodecsAudioGlobals()) {
      const insecure = typeof window !== "undefined" && window.isSecureContext === false;
      return {
        supported: false,
        encoderSampleRate: targetRate,
        encoderConfig: null,
        reason: insecure
          ? "非 HTTPS 安全上下文，浏览器 WebCodecs Opus 不可用"
          : "当前浏览器不支持 WebCodecs 音频编解码",
      };
    }

    try {
      const decSupport = await AudioDecoder.isConfigSupported({
        codec: "opus",
        sampleRate: OPUS_DOWNLINK_CONFIG_RATE,
        numberOfChannels: 1,
      });
      if (!decSupport.supported) {
        return {
          supported: false,
          encoderSampleRate: targetRate,
          encoderConfig: null,
          reason: "浏览器不支持 Opus 解码",
        };
      }
    } catch {
      return {
        supported: false,
        encoderSampleRate: targetRate,
        encoderConfig: null,
        reason: "浏览器 Opus 解码能力探测失败",
      };
    }

    // Try target sample rate first; if rejected, fall back to 48kHz (universal Opus default)
    const ratesToTry: Array<16_000 | 24_000 | 48_000> =
      targetRate === 48_000 ? [48_000, 16_000] : [targetRate, 48_000];

    for (const rate of ratesToTry) {
      for (const cfg of buildCandidateOpusEncoderConfigs(rate, bitrate)) {
        try {
          const res = await AudioEncoder.isConfigSupported(cfg);
          if (res.supported) {
            return {
              supported: true,
              encoderSampleRate: rate,
              encoderConfig: cfg,
              reason: null,
            };
          }
        } catch {
          // Try next candidate config
        }
      }
    }

    return {
      supported: false,
      encoderSampleRate: targetRate,
      encoderConfig: null,
      reason: "浏览器不支持单声道 Opus 编码配置",
    };
  })();

  probeCache.set(key, task);
  return task;
}

export interface WebOpusEncoderOptions {
  readonly captureSampleRate: number;
  readonly encoderSampleRate: 16_000 | 24_000 | 48_000;
  readonly config: WebOpusAudioEncoderConfig;
  readonly onPacket: (packet: Uint8Array<ArrayBuffer>) => void;
  readonly onError?: (err: Error) => void;
}

/**
 * Stateful real-time 20ms mono Opus uplink encoder using WebCodecs `AudioEncoder`.
 */
export class WebOpusEncoder {
  private encoder: AudioEncoder | null = null;
  private readonly resampler: StreamingFloat32Resampler;
  private readonly encoderSampleRate: 16_000 | 24_000 | 48_000;
  private readonly frameSamples: number;
  private readonly ringBuf: Float32Array<ArrayBuffer>;
  private ringOffset = 0;
  private timestampUs = 0;
  private closed = false;
  private readonly onPacket: (packet: Uint8Array<ArrayBuffer>) => void;
  private readonly onError?: (err: Error) => void;

  constructor(opts: WebOpusEncoderOptions) {
    this.encoderSampleRate = opts.encoderSampleRate;
    this.frameSamples = Math.round((opts.encoderSampleRate * OPUS_FRAME_DURATION_MS) / 1000);
    this.ringBuf = new Float32Array(this.frameSamples);
    this.resampler = new StreamingFloat32Resampler(opts.captureSampleRate, opts.encoderSampleRate);
    this.onPacket = opts.onPacket;
    this.onError = opts.onError;

    const enc = new AudioEncoder({
      output: (chunk) => {
        if (this.closed || chunk.byteLength <= 0) return;
        const ab = new ArrayBuffer(chunk.byteLength);
        const bytes = new Uint8Array(ab);
        chunk.copyTo(bytes);
        if (isOpusHeadPacket(bytes)) return;
        this.onPacket(bytes);
      },
      error: (err) => {
        if (this.closed) return;
        this.onError?.(err instanceof Error ? err : new Error(String(err)));
      },
    });
    enc.configure(opts.config);
    this.encoder = enc;
  }

  get sampleRate(): 16_000 | 24_000 | 48_000 {
    return this.encoderSampleRate;
  }

  encodeSamples(samples: Float32Array): void {
    if (this.closed || !this.encoder || this.encoder.state !== "configured") return;
    if (samples.length === 0) return;

    const normalized =
      this.resampler.inputRate === this.resampler.outputRate
        ? samples
        : this.resampler.process(samples);

    let offset = 0;
    while (offset < normalized.length) {
      const copy = Math.min(normalized.length - offset, this.frameSamples - this.ringOffset);
      this.ringBuf.set(normalized.subarray(offset, offset + copy), this.ringOffset);
      this.ringOffset += copy;
      offset += copy;
      if (this.ringOffset >= this.frameSamples) {
        this.submitFrame(this.ringBuf);
        this.ringOffset = 0;
      }
    }
  }

  encodeSilenceFrame(): void {
    if (this.closed || !this.encoder || this.encoder.state !== "configured") return;
    this.submitFrame(new Float32Array(this.frameSamples));
  }

  private submitFrame(frame: Float32Array<ArrayBuffer>): void {
    const enc = this.encoder;
    if (this.closed || !enc || enc.state !== "configured") return;
    // Drop stale frames under transient encoder backpressure to keep voice real-time
    if (enc.encodeQueueSize > 8) {
      this.timestampUs += OPUS_FRAME_DURATION_US;
      return;
    }
    const copy = new Float32Array(frame.length);
    copy.set(frame);
    let audioData: AudioData | null = null;
    try {
      audioData = new AudioData({
        format: "f32",
        sampleRate: this.encoderSampleRate,
        numberOfFrames: this.frameSamples,
        numberOfChannels: 1,
        timestamp: this.timestampUs,
        data: copy,
      });
      this.timestampUs += OPUS_FRAME_DURATION_US;
      enc.encode(audioData);
    } catch (err) {
      this.onError?.(err instanceof Error ? err : new Error(String(err)));
    } finally {
      audioData?.close();
    }
  }

  close(): void {
    if (this.closed) return;
    this.closed = true;
    this.ringOffset = 0;
    this.resampler.reset();
    const enc = this.encoder;
    this.encoder = null;
    if (enc && enc.state !== "closed") {
      try {
        enc.close();
      } catch {
        // ignore
      }
    }
  }
}

export interface WebOpusDecoderOptions {
  readonly sampleRate?: number;
  readonly onPcm: (samples: Float32Array<ArrayBuffer>, sampleRate: number) => void;
  readonly onError?: (err: Error) => void;
}

/**
 * Stateful real-time raw RFC 6716 Opus downlink decoder using WebCodecs `AudioDecoder`.
 * Supports atomic `reset()` on `clear_audio` barge-in so stale lookahead buffers never play.
 */
export class WebOpusDecoder {
  private decoder: AudioDecoder | null = null;
  private readonly config: AudioDecoderConfig;
  private timestampUs = 0;
  private closed = false;
  private readonly onPcm: (samples: Float32Array<ArrayBuffer>, sampleRate: number) => void;
  private readonly onError?: (err: Error) => void;

  constructor(opts: WebOpusDecoderOptions) {
    this.config = {
      codec: "opus",
      sampleRate: opts.sampleRate ?? OPUS_DOWNLINK_CONFIG_RATE,
      numberOfChannels: 1,
    };
    this.onPcm = opts.onPcm;
    this.onError = opts.onError;
    this.openDecoder();
  }

  private openDecoder(): void {
    const dec = new AudioDecoder({
      output: (frame) => {
        try {
          if (this.closed) return;
          const samples = extractMonoFloat32FromAudioData(frame);
          if (samples.length > 0) {
            this.onPcm(samples, frame.sampleRate || OPUS_DOWNLINK_CONFIG_RATE);
          }
        } finally {
          frame.close();
        }
      },
      error: (err) => {
        if (this.closed) return;
        this.onError?.(err instanceof Error ? err : new Error(String(err)));
      },
    });
    dec.configure(this.config);
    this.decoder = dec;
  }

  decodePacket(packet: Uint8Array): void {
    if (this.closed || packet.byteLength === 0 || isOpusHeadPacket(packet)) return;
    const dec = this.decoder;
    if (!dec || dec.state !== "configured") return;
    if (dec.decodeQueueSize > 24) {
      this.timestampUs += OPUS_FRAME_DURATION_US;
      return;
    }
    try {
      const chunk = new EncodedAudioChunk({
        type: "key",
        timestamp: this.timestampUs,
        duration: OPUS_FRAME_DURATION_US,
        data: packet,
      });
      this.timestampUs += OPUS_FRAME_DURATION_US;
      dec.decode(chunk);
    } catch (err) {
      this.onError?.(err instanceof Error ? err : new Error(String(err)));
    }
  }

  reset(): void {
    if (this.closed) return;
    this.timestampUs = 0;
    const dec = this.decoder;
    if (!dec || dec.state === "closed") {
      this.openDecoder();
      return;
    }
    try {
      dec.reset();
      dec.configure(this.config);
    } catch {
      try {
        dec.close();
      } catch {
        // ignore
      }
      this.openDecoder();
    }
  }

  close(): void {
    if (this.closed) return;
    this.closed = true;
    const dec = this.decoder;
    this.decoder = null;
    if (dec && dec.state !== "closed") {
      try {
        dec.close();
      } catch {
        // ignore
      }
    }
  }
}
