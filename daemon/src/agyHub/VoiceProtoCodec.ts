/**
 * Zero-dependency Protobuf wire codec for Antigravity Hub's full-duplex Voice Call
 * (`exa.remote_agent_proxy_pb/voice.proto` over `ws://127.0.0.1:<port>/voice/ws`
 * using WebSocket subprotocol `jetski-voice-proto`).
 *
 * Field numbers & wire types verified directly from Hub v1.6.4 FileDescriptorProto:
 * - VoiceClientMessage:
 *     2: bytes mic_audio (16kHz mono 16-bit LE PCM)
 *     3: SettingsUpdate { 1: enum plan_model (varint), 2: double playback_speed (64-bit LE) }
 *     5: UserTranscript { 1: string text, 2: bool is_final }
 *     6: AskQuestionProgress { 1: int32 cascade_step_index, 2: repeated AskQuestionAnswer }
 *     7: int64 mic_seq
 * - VoiceServerMessage:
 *     1: bytes voice_audio (24kHz mono 16-bit LE PCM)
 *     2: SessionStatus { 1: enum state, 2: enum failure_reason, 3: string message, 4: int32 attempt, 5: int32 max_attempts, 6: string cascade_id }
 *     4: VoiceEvent { 1: string event_name, 2: repeated AttributesEntry { 1: string key, 2: string value } }
 *     7: VoiceTranscript { 1: string text, 2: int32 seq, 3: int32 audio_ms }
 *     8: UserSpeech { 1: string text, 2: int32 seq, 3: bool interim }
 *     9: ClearAudio {}
 *    10: AudioTiming { 1: int32 seq, 2: int32 audio_ms, 3: double playback_speed }
 *    11: AskQuestionProgress { 1: int32 cascade_step_index, 2: repeated AskQuestionAnswer }
 *    12: int64 ack_mic_seq
 *    13: AgentVoiceConversation { 1: string conversation_id }
 */

export interface HubVoicePreset {
  readonly name: string;
  readonly toneLabel: string;
  readonly deepRgb: readonly [number, number, number];
  readonly coreRgb: readonly [number, number, number];
  readonly glintRgb: readonly [number, number, number];
}

export const HUB_VOICE_PRESETS: readonly HubVoicePreset[] = [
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

export const ALLOWED_HUB_VOICE_NAMES = new Set(HUB_VOICE_PRESETS.map((v) => v.name));

export interface VoiceAskQuestionAnswer {
  readonly selectedOptionIds: readonly string[];
  readonly writeInResponse: string;
  readonly skipped: boolean;
}

export type VoiceSessionStateName =
  | "unspecified"
  | "starting"
  | "listening"
  | "retrying"
  | "stopping"
  | "failed";

export type VoiceFailureReasonName =
  | "unspecified"
  | "server_unavailable"
  | "throttled"
  | "setup_stalled"
  | "connection_failed"
  | "access_denied"
  | "timeout"
  | "other"
  | "voice_stalled"
  | "conversation_gone";

export type DecodedVoiceServerEvent =
  | { readonly type: "voice_audio"; readonly pcm: Uint8Array }
  | {
      readonly type: "status";
      readonly state: VoiceSessionStateName;
      readonly failureReason: VoiceFailureReasonName;
      readonly message: string;
      readonly attempt: number;
      readonly maxAttempts: number;
      readonly cascadeId: string;
    }
  | {
      readonly type: "event";
      readonly eventName: string;
      readonly attributes: Readonly<Record<string, string>>;
    }
  | {
      readonly type: "voice_transcript";
      readonly text: string;
      readonly seq: number;
      readonly audioMs: number;
    }
  | {
      readonly type: "user_speech";
      readonly text: string;
      readonly seq: number;
      readonly interim: boolean;
    }
  | { readonly type: "clear_audio" }
  | {
      readonly type: "audio_timing";
      readonly seq: number;
      readonly audioMs: number;
      readonly playbackSpeed: number;
    }
  | {
      readonly type: "ask_question_progress";
      readonly cascadeStepIndex: number;
      readonly answers: readonly VoiceAskQuestionAnswer[];
    }
  | { readonly type: "ack_mic_seq"; readonly seq: number }
  | { readonly type: "agent_voice_conversation"; readonly conversationId: string };

const SESSION_STATES: readonly VoiceSessionStateName[] = [
  "unspecified",
  "starting",
  "listening",
  "retrying",
  "stopping",
  "failed",
];

const FAILURE_REASONS: readonly VoiceFailureReasonName[] = [
  "unspecified",
  "server_unavailable",
  "throttled",
  "setup_stalled",
  "connection_failed",
  "access_denied",
  "timeout",
  "other",
  "voice_stalled",
  "conversation_gone",
];

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder("utf-8", { fatal: false });

// ── Low-level Protobuf Wire Primitives ──

function encodeVarint(value: number | bigint): Uint8Array {
  let n = typeof value === "bigint" ? value : BigInt(Math.trunc(value));
  if (n < 0n) {
    // 64-bit two's complement for negative int32/int64
    n = BigInt.asUintN(64, n);
  }
  const bytes: number[] = [];
  do {
    let byte = Number(n & 0x7fn);
    n >>= 7n;
    if (n !== 0n) byte |= 0x80;
    bytes.push(byte);
  } while (n !== 0n);
  return new Uint8Array(bytes);
}

function encodeTag(fieldNumber: number, wireType: number): Uint8Array {
  return encodeVarint((fieldNumber << 3) | (wireType & 7));
}

function encodeDoubleLE(value: number): Uint8Array {
  const buf = new ArrayBuffer(8);
  new DataView(buf).setFloat64(0, value, true);
  return new Uint8Array(buf);
}

function concatBytes(parts: readonly Uint8Array[]): Uint8Array {
  let total = 0;
  for (const p of parts) total += p.length;
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
}

function encodeBytesField(fieldNumber: number, payload: Uint8Array): Uint8Array {
  return concatBytes([encodeTag(fieldNumber, 2), encodeVarint(payload.length), payload]);
}

function encodeStringField(fieldNumber: number, text: string): Uint8Array {
  return encodeBytesField(fieldNumber, textEncoder.encode(text));
}

function encodeVarintField(fieldNumber: number, value: number | bigint): Uint8Array {
  return concatBytes([encodeTag(fieldNumber, 0), encodeVarint(value)]);
}

function encodeDoubleField(fieldNumber: number, value: number): Uint8Array {
  return concatBytes([encodeTag(fieldNumber, 1), encodeDoubleLE(value)]);
}

interface RawField {
  readonly fieldNumber: number;
  readonly wireType: number;
  readonly varint?: bigint;
  readonly bytes?: Uint8Array;
  readonly fixed64?: Uint8Array;
  readonly fixed32?: Uint8Array;
}

function readVarint(buf: Uint8Array, offset: number): { value: bigint; nextOffset: number } | null {
  let result = 0n;
  let shift = 0n;
  let pos = offset;
  while (pos < buf.length && shift < 70n) {
    const byte = buf[pos++]!;
    result |= BigInt(byte & 0x7f) << shift;
    if ((byte & 0x80) === 0) {
      return { value: result, nextOffset: pos };
    }
    shift += 7n;
  }
  return null;
}

function parseFields(buf: Uint8Array): RawField[] {
  const fields: RawField[] = [];
  let offset = 0;
  while (offset < buf.length) {
    const tag = readVarint(buf, offset);
    if (!tag) break;
    offset = tag.nextOffset;
    const fieldNumber = Number(tag.value >> 3n);
    const wireType = Number(tag.value & 7n);
    if (wireType === 0) {
      const v = readVarint(buf, offset);
      if (!v) break;
      offset = v.nextOffset;
      fields.push({ fieldNumber, wireType, varint: v.value });
    } else if (wireType === 1) {
      if (offset + 8 > buf.length) break;
      fields.push({ fieldNumber, wireType, fixed64: buf.subarray(offset, offset + 8) });
      offset += 8;
    } else if (wireType === 2) {
      const len = readVarint(buf, offset);
      if (!len) break;
      const n = Number(len.value);
      offset = len.nextOffset;
      if (n < 0 || offset + n > buf.length) break;
      fields.push({ fieldNumber, wireType, bytes: buf.subarray(offset, offset + n) });
      offset += n;
    } else if (wireType === 5) {
      if (offset + 4 > buf.length) break;
      fields.push({ fieldNumber, wireType, fixed32: buf.subarray(offset, offset + 4) });
      offset += 4;
    } else {
      // Unsupported wire type (e.g. deprecated group) — abort parse safely
      break;
    }
  }
  return fields;
}

function readDoubleLE(bytes: Uint8Array | undefined): number {
  if (!bytes || bytes.length < 8) return 0;
  return new DataView(bytes.buffer, bytes.byteOffset, 8).getFloat64(0, true);
}

function readSafeInt(v: bigint | undefined): number {
  if (v === undefined) return 0;
  const signed = BigInt.asIntN(64, v);
  const clamped = Number(signed);
  return Number.isFinite(clamped) ? clamped : 0;
}

// ── VoiceClientMessage Encoders ──

export function encodeVoiceMicAudio(pcm16k: Uint8Array, micSeq?: number): Uint8Array {
  const parts: Uint8Array[] = [encodeBytesField(2, pcm16k)];
  if (typeof micSeq === "number" && Number.isFinite(micSeq) && micSeq > 0) {
    parts.push(encodeVarintField(7, Math.trunc(micSeq)));
  }
  return concatBytes(parts);
}

export function encodeVoiceSettingsUpdate(input: {
  readonly planModel?: number;
  readonly playbackSpeed?: number;
}): Uint8Array {
  const inner: Uint8Array[] = [];
  if (typeof input.planModel === "number" && Number.isFinite(input.planModel) && input.planModel !== 0) {
    inner.push(encodeVarintField(1, Math.trunc(input.planModel)));
  }
  if (typeof input.playbackSpeed === "number" && Number.isFinite(input.playbackSpeed) && input.playbackSpeed > 0) {
    inner.push(encodeDoubleField(2, input.playbackSpeed));
  }
  return encodeBytesField(3, concatBytes(inner));
}

export function encodeVoiceUserTranscript(text: string, isFinal: boolean): Uint8Array {
  const inner: Uint8Array[] = [];
  if (text.length > 0) inner.push(encodeStringField(1, text));
  if (isFinal) inner.push(encodeVarintField(2, 1));
  return encodeBytesField(5, concatBytes(inner));
}

export function encodeVoiceAskQuestionProgress(input: {
  readonly cascadeStepIndex: number;
  readonly answers: readonly VoiceAskQuestionAnswer[];
}): Uint8Array {
  const inner: Uint8Array[] = [];
  if (input.cascadeStepIndex !== 0) {
    inner.push(encodeVarintField(1, input.cascadeStepIndex));
  }
  for (const ans of input.answers) {
    const aParts: Uint8Array[] = [];
    for (const optId of ans.selectedOptionIds) {
      if (optId) aParts.push(encodeStringField(1, optId));
    }
    if (ans.writeInResponse) {
      aParts.push(encodeStringField(2, ans.writeInResponse));
    }
    if (ans.skipped) {
      aParts.push(encodeVarintField(3, 1));
    }
    inner.push(encodeBytesField(2, concatBytes(aParts)));
  }
  return encodeBytesField(6, concatBytes(inner));
}

// ── VoiceServerMessage Decoder ──

function decodeAskQuestionProgress(buf: Uint8Array): {
  readonly cascadeStepIndex: number;
  readonly answers: VoiceAskQuestionAnswer[];
} {
  let cascadeStepIndex = 0;
  const answers: VoiceAskQuestionAnswer[] = [];
  for (const f of parseFields(buf)) {
    if (f.fieldNumber === 1 && f.wireType === 0) {
      cascadeStepIndex = readSafeInt(f.varint);
    } else if (f.fieldNumber === 2 && f.wireType === 2 && f.bytes) {
      const selectedOptionIds: string[] = [];
      let writeInResponse = "";
      let skipped = false;
      for (const af of parseFields(f.bytes)) {
        if (af.fieldNumber === 1 && af.wireType === 2 && af.bytes) {
          selectedOptionIds.push(textDecoder.decode(af.bytes));
        } else if (af.fieldNumber === 2 && af.wireType === 2 && af.bytes) {
          writeInResponse = textDecoder.decode(af.bytes);
        } else if (af.fieldNumber === 3 && af.wireType === 0) {
          skipped = af.varint !== 0n;
        }
      }
      answers.push({ selectedOptionIds, writeInResponse, skipped });
    }
  }
  return { cascadeStepIndex, answers };
}

/**
 * Decodes a binary `VoiceServerMessage` frame into zero or more structured events.
 * (A single protobuf message usually carries one `kind` oneof field plus optional `ack_mic_seq`.)
 */
export function decodeVoiceServerMessage(buf: Uint8Array): DecodedVoiceServerEvent[] {
  const events: DecodedVoiceServerEvent[] = [];
  for (const f of parseFields(buf)) {
    switch (f.fieldNumber) {
      case 1: {
        // voice_audio (bytes, 24kHz mono 16-bit LE PCM)
        if (f.wireType === 2 && f.bytes && f.bytes.length > 0) {
          events.push({ type: "voice_audio", pcm: new Uint8Array(f.bytes) });
        }
        break;
      }
      case 2: {
        // SessionStatus
        if (f.wireType === 2 && f.bytes) {
          let stateIdx = 0;
          let reasonIdx = 0;
          let message = "";
          let attempt = 0;
          let maxAttempts = 0;
          let cascadeId = "";
          for (const sf of parseFields(f.bytes)) {
            if (sf.fieldNumber === 1 && sf.wireType === 0) stateIdx = readSafeInt(sf.varint);
            else if (sf.fieldNumber === 2 && sf.wireType === 0) reasonIdx = readSafeInt(sf.varint);
            else if (sf.fieldNumber === 3 && sf.wireType === 2 && sf.bytes) message = textDecoder.decode(sf.bytes);
            else if (sf.fieldNumber === 4 && sf.wireType === 0) attempt = readSafeInt(sf.varint);
            else if (sf.fieldNumber === 5 && sf.wireType === 0) maxAttempts = readSafeInt(sf.varint);
            else if (sf.fieldNumber === 6 && sf.wireType === 2 && sf.bytes) cascadeId = textDecoder.decode(sf.bytes);
          }
          events.push({
            type: "status",
            state: SESSION_STATES[stateIdx] ?? "unspecified",
            failureReason: FAILURE_REASONS[reasonIdx] ?? "unspecified",
            message,
            attempt,
            maxAttempts,
            cascadeId,
          });
        }
        break;
      }
      case 4: {
        // VoiceEvent
        if (f.wireType === 2 && f.bytes) {
          let eventName = "";
          const attributes: Record<string, string> = {};
          for (const ef of parseFields(f.bytes)) {
            if (ef.fieldNumber === 1 && ef.wireType === 2 && ef.bytes) {
              eventName = textDecoder.decode(ef.bytes);
            } else if (ef.fieldNumber === 2 && ef.wireType === 2 && ef.bytes) {
              let k = "";
              let v = "";
              for (const af of parseFields(ef.bytes)) {
                if (af.fieldNumber === 1 && af.wireType === 2 && af.bytes) k = textDecoder.decode(af.bytes);
                else if (af.fieldNumber === 2 && af.wireType === 2 && af.bytes) v = textDecoder.decode(af.bytes);
              }
              if (k) attributes[k] = v;
            }
          }
          events.push({ type: "event", eventName, attributes });
        }
        break;
      }
      case 7: {
        // VoiceTranscript
        if (f.wireType === 2 && f.bytes) {
          let text = "";
          let seq = 0;
          let audioMs = 0;
          for (const tf of parseFields(f.bytes)) {
            if (tf.fieldNumber === 1 && tf.wireType === 2 && tf.bytes) text = textDecoder.decode(tf.bytes);
            else if (tf.fieldNumber === 2 && tf.wireType === 0) seq = readSafeInt(tf.varint);
            else if (tf.fieldNumber === 3 && tf.wireType === 0) audioMs = readSafeInt(tf.varint);
          }
          events.push({ type: "voice_transcript", text, seq, audioMs });
        }
        break;
      }
      case 8: {
        // UserSpeech
        if (f.wireType === 2 && f.bytes) {
          let text = "";
          let seq = 0;
          let interim = false;
          for (const uf of parseFields(f.bytes)) {
            if (uf.fieldNumber === 1 && uf.wireType === 2 && uf.bytes) text = textDecoder.decode(uf.bytes);
            else if (uf.fieldNumber === 2 && uf.wireType === 0) seq = readSafeInt(uf.varint);
            else if (uf.fieldNumber === 3 && uf.wireType === 0) interim = uf.varint !== 0n;
          }
          events.push({ type: "user_speech", text, seq, interim });
        }
        break;
      }
      case 9: {
        // ClearAudio (empty message -> instant barge-in)
        if (f.wireType === 2) {
          events.push({ type: "clear_audio" });
        }
        break;
      }
      case 10: {
        // AudioTiming
        if (f.wireType === 2 && f.bytes) {
          let seq = 0;
          let audioMs = 0;
          let playbackSpeed = 1.0;
          for (const af of parseFields(f.bytes)) {
            if (af.fieldNumber === 1 && af.wireType === 0) seq = readSafeInt(af.varint);
            else if (af.fieldNumber === 2 && af.wireType === 0) audioMs = readSafeInt(af.varint);
            else if (af.fieldNumber === 3 && af.wireType === 1) playbackSpeed = readDoubleLE(af.fixed64);
          }
          events.push({ type: "audio_timing", seq, audioMs, playbackSpeed });
        }
        break;
      }
      case 11: {
        // AskQuestionProgress
        if (f.wireType === 2 && f.bytes) {
          const parsed = decodeAskQuestionProgress(f.bytes);
          events.push({ type: "ask_question_progress", ...parsed });
        }
        break;
      }
      case 12: {
        // ack_mic_seq
        if (f.wireType === 0) {
          events.push({ type: "ack_mic_seq", seq: readSafeInt(f.varint) });
        }
        break;
      }
      case 13: {
        // AgentVoiceConversation
        if (f.wireType === 2 && f.bytes) {
          let conversationId = "";
          for (const cf of parseFields(f.bytes)) {
            if (cf.fieldNumber === 1 && cf.wireType === 2 && cf.bytes) {
              conversationId = textDecoder.decode(cf.bytes);
            }
          }
          events.push({ type: "agent_voice_conversation", conversationId });
        }
        break;
      }
      default:
        break;
    }
  }
  return events;
}
