import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  HUB_VOICE_PRESETS,
  decodeVoiceServerMessage,
  encodeVoiceAskQuestionProgress,
  encodeVoiceMicAudio,
  encodeVoiceSettingsUpdate,
  encodeVoiceUserTranscript,
} from "./VoiceProtoCodec.ts";
import {
  HubVoiceSessionRegistry,
  createHubVoiceProxySession,
  normalizeAcceptLanguageHeader,
  sanitizeWsCloseCode,
  truncateWsCloseReason,
} from "./HubVoiceBridge.ts";

// Helper to construct protobuf server frames directly for codec decoder verification
function varint(n: number): number[] {
  const out: number[] = [];
  let v = BigInt(n);
  do {
    let b = Number(v & 0x7fn);
    v >>= 7n;
    if (v !== 0n) b |= 0x80;
    out.push(b);
  } while (v !== 0n);
  return out;
}
function tag(fn: number, wt: number): number[] {
  return varint((fn << 3) | wt);
}
function lenField(fn: number, payload: number[] | Uint8Array): number[] {
  const arr = Array.from(payload);
  return [...tag(fn, 2), ...varint(arr.length), ...arr];
}
function strField(fn: number, s: string): number[] {
  return lenField(fn, new TextEncoder().encode(s));
}
function intField(fn: number, n: number): number[] {
  return [...tag(fn, 0), ...varint(n)];
}
function doubleField(fn: number, d: number): number[] {
  const buf = new ArrayBuffer(8);
  new DataView(buf).setFloat64(0, d, true);
  return [...tag(fn, 1), ...new Uint8Array(buf)];
}

describe("VoiceProtoCodec (M5)", () => {
  it("exposes all 9 official Hub voices with RGB palettes", () => {
    assert.equal(HUB_VOICE_PRESETS.length, 9);
    assert.deepEqual(
      HUB_VOICE_PRESETS.map((v) => v.name),
      ["Fola", "Arlo", "Cleo", "Finn", "Gero", "Lora", "Neno", "Olin", "Tari"],
    );
  });

  it("encodes VoiceClientMessage mic_audio, settings_update (double speed), user_transcript, and ask_question_progress", () => {
    const pcm = new Uint8Array([1, 2, 3, 4, 255, 128]);
    const micFrame = encodeVoiceMicAudio(pcm, 42);
    // Field 2 (tag 0x12), len 6, payload..., field 7 (tag 0x38), varint 42
    assert.equal(micFrame[0], 0x12);
    assert.equal(micFrame[1], 6);
    assert.deepEqual(Array.from(micFrame.subarray(2, 8)), [1, 2, 3, 4, 255, 128]);
    assert.equal(micFrame[8], 0x38);
    assert.equal(micFrame[9], 42);

    const settingsFrame = encodeVoiceSettingsUpdate({ planModel: 37, playbackSpeed: 1.5 });
    assert.equal(settingsFrame[0], (3 << 3) | 2);
    const inner = settingsFrame.subarray(2);
    // field 1 varint 37, field 2 double 1.5 LE
    assert.equal(inner[0], (1 << 3) | 0);
    assert.equal(inner[1], 37);
    assert.equal(inner[2], (2 << 3) | 1);
    const speedView = new DataView(inner.buffer, inner.byteOffset + 3, 8);
    assert.equal(speedView.getFloat64(0, true), 1.5);

    const utFrame = encodeVoiceUserTranscript("你好，帮我查一下日志", true);
    assert.equal(utFrame[0], (5 << 3) | 2);

    const aqFrame = encodeVoiceAskQuestionProgress({
      cascadeStepIndex: 12,
      answers: [{ selectedOptionIds: ["opt_a"], writeInResponse: "自定义", skipped: false }],
    });
    assert.equal(aqFrame[0], (6 << 3) | 2);
    assert.ok(aqFrame.length > 10);
  });

  it("decodes all VoiceServerMessage event variants accurately", () => {
    const pcm24k = new Uint8Array([0x10, 0x20, 0x30, 0x40]);
    const audioEvents = decodeVoiceServerMessage(new Uint8Array(lenField(1, pcm24k)));
    assert.equal(audioEvents.length, 1);
    assert.equal(audioEvents[0]!.type, "voice_audio");
    if (audioEvents[0]!.type === "voice_audio") {
      assert.deepEqual(Array.from(audioEvents[0]!.pcm), [0x10, 0x20, 0x30, 0x40]);
    }

    const statusPayload = [
      ...intField(1, 2), // LISTENING
      ...intField(2, 0),
      ...strField(3, "ready"),
      ...intField(4, 1),
      ...intField(5, 3),
      ...strField(6, "cid-123"),
    ];
    const statusEvents = decodeVoiceServerMessage(new Uint8Array(lenField(2, statusPayload)));
    assert.deepEqual(statusEvents, [
      {
        type: "status",
        state: "listening",
        failureReason: "unspecified",
        message: "ready",
        attempt: 1,
        maxAttempts: 3,
        cascadeId: "cid-123",
      },
    ]);

    const transcriptEvents = decodeVoiceServerMessage(
      new Uint8Array(lenField(7, [...strField(1, "已经帮您检查完成"), ...intField(2, 4), ...intField(3, 1850)])),
    );
    assert.deepEqual(transcriptEvents, [
      { type: "voice_transcript", text: "已经帮您检查完成", seq: 4, audioMs: 1850 },
    ]);

    const userSpeechEvents = decodeVoiceServerMessage(
      new Uint8Array(lenField(8, [...strField(1, "帮我看测试"), ...intField(2, 2), ...intField(3, 1)])),
    );
    assert.deepEqual(userSpeechEvents, [
      { type: "user_speech", text: "帮我看测试", seq: 2, interim: true },
    ]);

    const clearEvents = decodeVoiceServerMessage(new Uint8Array(lenField(9, [])));
    assert.deepEqual(clearEvents, [{ type: "clear_audio" }]);

    const timingEvents = decodeVoiceServerMessage(
      new Uint8Array(lenField(10, [...intField(1, 4), ...intField(2, 920), ...doubleField(3, 1.25)])),
    );
    assert.deepEqual(timingEvents, [
      { type: "audio_timing", seq: 4, audioMs: 920, playbackSpeed: 1.25 },
    ]);

    const ackEvents = decodeVoiceServerMessage(new Uint8Array(intField(12, 99)));
    assert.deepEqual(ackEvents, [{ type: "ack_mic_seq", seq: 99 }]);

    const convEvents = decodeVoiceServerMessage(new Uint8Array(lenField(13, strField(1, "voice-conv-9"))));
    assert.deepEqual(convEvents, [{ type: "agent_voice_conversation", conversationId: "voice-conv-9" }]);
  });

  it("bridges raw binary PCM + JSON control frames via HubVoiceProxySession", async () => {
    const clientReceived: Array<string | Uint8Array> = [];
    const upstreamSent: Uint8Array[] = [];
    let upstreamUrlCaptured = "";
    let upstreamInstance: Record<string, unknown> = {};

    const mockClientWs = {
      send(data: string | Uint8Array) {
        clientReceived.push(data);
      },
      close() {},
    } as unknown as Parameters<typeof createHubVoiceProxySession>[0];

    const session = createHubVoiceProxySession(mockClientWs, {
      hubBaseUrl: "http://127.0.0.1:4400",
      conversationId: "conv-voice-1",
      voice: "Cleo",
      sampleRate: 16000,
      playbackSpeed: 1.25,
      createUpstreamSocket: (url) => {
        upstreamUrlCaptured = url;
        const fake = {
          readyState: WebSocket.OPEN as number,
          binaryType: "arraybuffer",
          onopen: null as (() => void) | null,
          onmessage: null as ((ev: { data: unknown }) => void) | null,
          onerror: null as (() => void) | null,
          onclose: null as ((ev: { code: number; reason: string }) => void) | null,
          send(data: Uint8Array) {
            upstreamSent.push(data);
          },
          close() {
            this.readyState = WebSocket.CLOSED;
          },
        };
        upstreamInstance = fake;
        return fake as unknown as WebSocket;
      },
    });

    assert.ok(upstreamUrlCaptured.startsWith("ws://127.0.0.1:4400/voice/ws?"));
    assert.ok(upstreamUrlCaptured.includes("conversation_id=conv-voice-1"));
    assert.ok(upstreamUrlCaptured.includes("voice=Cleo"));

    // Simulate upstream open -> sends initial playbackSpeed 1.25
    (upstreamInstance.onopen as () => void)();
    assert.equal(upstreamSent.length, 1);
    assert.equal(upstreamSent[0]![0], (3 << 3) | 2);

    // Client sends raw 16kHz PCM binary chunk -> wrapped as mic_audio protobuf
    session.handleClientMessage(new Uint8Array([9, 8, 7, 6]));
    await new Promise((r) => setTimeout(r, 10));
    assert.equal(upstreamSent.length, 2);
    assert.equal(upstreamSent[1]![0], 0x12);

    // Upstream sends voice_audio + clear_audio
    (upstreamInstance.onmessage as (ev: { data: unknown }) => void)({
      data: new Uint8Array(lenField(1, [0xaa, 0xbb])).buffer,
    });
    (upstreamInstance.onmessage as (ev: { data: unknown }) => void)({
      data: new Uint8Array(lenField(9, [])).buffer,
    });
    await new Promise((r) => setTimeout(r, 10));

    const binFrames = clientReceived.filter((x) => x instanceof Uint8Array) as Uint8Array[];
    assert.equal(binFrames.length, 1);
    assert.deepEqual(Array.from(binFrames[0]!), [0xaa, 0xbb]);

    const jsonFrames = clientReceived
      .filter((x): x is string => typeof x === "string")
      .map((s) => JSON.parse(s) as { type: string });
    assert.ok(jsonFrames.some((j) => j.type === "bridge_open"));
    assert.ok(jsonFrames.some((j) => j.type === "clear_audio"));

    session.close();
  });

  it("preserves strict FIFO ordering for sync binary frames and drops stale mic audio under backpressure", () => {
    const clientReceived: Array<string | Uint8Array> = [];
    const upstreamSent: Uint8Array[] = [];
    let upstreamInstance: Record<string, unknown> = {};

    const mockClientWs = {
      send(data: string | Uint8Array) {
        clientReceived.push(data);
      },
      close() {},
    } as unknown as Parameters<typeof createHubVoiceProxySession>[0];

    const session = createHubVoiceProxySession(mockClientWs, {
      hubBaseUrl: "http://127.0.0.1:4400",
      conversationId: "conv-voice-2",
      voice: "Fola",
      maxUpstreamReconnects: 0,
      createUpstreamSocket: () => {
        const fake = {
          readyState: WebSocket.OPEN as number,
          bufferedAmount: 0,
          binaryType: "arraybuffer",
          onopen: null as (() => void) | null,
          onmessage: null as ((ev: { data: unknown }) => void) | null,
          onerror: null as (() => void) | null,
          onclose: null as ((ev: { code: number; reason: string }) => void) | null,
          send(data: Uint8Array) {
            upstreamSent.push(data);
          },
          close() {
            this.readyState = WebSocket.CLOSED;
          },
        };
        upstreamInstance = fake;
        return fake as unknown as WebSocket;
      },
    });

    (upstreamInstance.onopen as () => void)();

    // Downstream voice_audio followed immediately by clear_audio must arrive synchronously in exact order
    (upstreamInstance.onmessage as (ev: { data: unknown }) => void)({
      data: new Uint8Array(lenField(1, [0x01, 0x02])).buffer,
    });
    (upstreamInstance.onmessage as (ev: { data: unknown }) => void)({
      data: new Uint8Array(lenField(9, [])).buffer,
    });
    assert.equal(clientReceived.length, 4); // bridge_connecting, bridge_open, voice_audio, clear_audio
    assert.ok(clientReceived[2] instanceof Uint8Array);
    assert.equal(JSON.parse(clientReceived[3] as string).type, "clear_audio");

    // Normal mic audio passes through; oversized bufferedAmount drops stale mic frames
    session.handleClientMessage(new Uint8Array([1, 2, 3, 4]));
    assert.equal(upstreamSent.length, 1);
    upstreamInstance.bufferedAmount = 128 * 1024;
    session.handleClientMessage(new Uint8Array([5, 6, 7, 8]));
    assert.equal(upstreamSent.length, 1);

    // Abnormal close emits friendly 1006 message with abnormal=true
    (upstreamInstance.onclose as (ev: { code: number; reason: string }) => void)({ code: 1006, reason: "" });
    const lastJson = JSON.parse(clientReceived[clientReceived.length - 1] as string) as {
      type: string;
      abnormal?: boolean;
      reason?: string;
    };
    assert.equal(lastJson.type, "bridge_closed");
    assert.equal(lastJson.abnormal, true);
    assert.ok(lastJson.reason?.includes("agy --hub"));
  });

  it("transparently reconnects local Hub upstream without closing the phone WebSocket", async () => {
    const clientReceived: Array<string | Uint8Array> = [];
    let clientClosed = false;
    const sockets: Array<Record<string, unknown>> = [];

    const mockClientWs = {
      send(data: string | Uint8Array) {
        clientReceived.push(data);
      },
      close() {
        clientClosed = true;
      },
    } as unknown as Parameters<typeof createHubVoiceProxySession>[0];

    const session = createHubVoiceProxySession(mockClientWs, {
      hubBaseUrl: "http://127.0.0.1:4400",
      conversationId: "conv-voice-retry",
      voice: "Fola",
      playbackSpeed: 1.25,
      maxUpstreamReconnects: 2,
      reconnectBaseDelayMs: 10,
      createUpstreamSocket: () => {
        const fake = {
          readyState: WebSocket.OPEN as number,
          bufferedAmount: 0,
          binaryType: "arraybuffer",
          onopen: null as (() => void) | null,
          onmessage: null as ((ev: { data: unknown }) => void) | null,
          onerror: null as (() => void) | null,
          onclose: null as ((ev: { code: number; reason: string }) => void) | null,
          sent: [] as Uint8Array[],
          send(data: Uint8Array) {
            this.sent.push(data);
          },
          close() {
            this.readyState = WebSocket.CLOSED;
          },
        };
        sockets.push(fake);
        return fake as unknown as WebSocket;
      },
    });

    (sockets[0]!.onopen as () => void)();
    // Drop first local upstream abnormally -> client WS stays OPEN and receives retrying status
    (sockets[0]!.onclose as (ev: { code: number; reason: string }) => void)({ code: 1006, reason: "" });
    assert.equal(clientClosed, false);

    const retrying = JSON.parse(clientReceived[clientReceived.length - 1] as string) as {
      type: string;
      state: string;
      attempt: number;
    };
    assert.equal(retrying.type, "status");
    assert.equal(retrying.state, "retrying");
    assert.equal(retrying.attempt, 1);

    // Wait for reconnect timer -> second upstream socket created and re-applies playbackSpeed
    await new Promise((r) => setTimeout(r, 35));
    assert.equal(sockets.length, 2);
    (sockets[1]!.onopen as () => void)();
    assert.equal(clientClosed, false);
    assert.equal((sockets[1]!.sent as Uint8Array[]).length, 1); // re-sent settings_update

    const recovered = JSON.parse(clientReceived[clientReceived.length - 1] as string) as {
      type: string;
      state: string;
    };
    assert.equal(recovered.type, "status");
    assert.equal(recovered.state, "listening");

    session.close();
  });

  it("sanitizes RFC 6455 close codes, truncates UTF-8 close reasons, and forwards Accept-Language", () => {
    assert.equal(sanitizeWsCloseCode(1000), 1000);
    assert.equal(sanitizeWsCloseCode(1001), 1001);
    assert.equal(sanitizeWsCloseCode(1005), 1011);
    assert.equal(sanitizeWsCloseCode(1006), 1011);
    assert.equal(sanitizeWsCloseCode(1015), 1011);
    assert.equal(sanitizeWsCloseCode(4401), 4401);
    assert.equal(sanitizeWsCloseCode(99999), 1011);

    const longChineseReason = "语音连接异常：".repeat(30);
    const truncated = truncateWsCloseReason(longChineseReason, 120);
    assert.ok(new TextEncoder().encode(truncated).length <= 120);
    assert.ok(truncated.length > 0);

    assert.equal(normalizeAcceptLanguageHeader(null), "zh-CN,zh;q=0.9,en;q=0.8");
    assert.equal(normalizeAcceptLanguageHeader("zh-Hans-CN\r\nX-Injected: 1"), "zh-Hans-CNX-Injected: 1");

    let capturedHeaders: Readonly<Record<string, string>> | undefined;
    let closedCode: number | undefined;
    let upstreamInstance: Record<string, unknown> = {};
    const mockClientWs = {
      send() {},
      close(code?: number) {
        closedCode = code;
      },
    } as unknown as Parameters<typeof createHubVoiceProxySession>[0];

    createHubVoiceProxySession(mockClientWs, {
      hubBaseUrl: "http://127.0.0.1:4400",
      conversationId: "conv-lang-close",
      voice: "Fola",
      acceptLanguage: "zh-CN,zh;q=0.9",
      maxUpstreamReconnects: 0,
      clientIdleTimeoutMs: 0,
      createUpstreamSocket: (_url, _protos, headers) => {
        capturedHeaders = headers;
        const fake = {
          readyState: WebSocket.OPEN as number,
          binaryType: "arraybuffer",
          onopen: null as (() => void) | null,
          onmessage: null as ((ev: { data: unknown }) => void) | null,
          onerror: null as (() => void) | null,
          onclose: null as ((ev: { code: number; reason: string }) => void) | null,
          send() {},
          close() {
            this.readyState = WebSocket.CLOSED;
          },
        };
        upstreamInstance = fake;
        return fake as unknown as WebSocket;
      },
    });

    assert.equal(capturedHeaders?.["Accept-Language"], "zh-CN,zh;q=0.9");
    (upstreamInstance.onopen as () => void)();
    (upstreamInstance.onclose as (ev: { code: number; reason: string }) => void)({
      code: 1006,
      reason: "",
    });
    // Must map 1006 -> 1011 so Node ws never throws RangeError and leaves client half-open
    assert.equal(closedCode, 1011);
  });

  it("evicts an existing active voice session on the same conversationId and skips retry on access_denied", async () => {
    const registry = new HubVoiceSessionRegistry();
    const firstClientClosed: number[] = [];
    let firstUpstreamClosed = false;
    let firstUpstreamInstance: Record<string, unknown> = {};

    const firstClientWs = {
      send() {},
      close(code?: number) {
        firstClientClosed.push(code ?? 1000);
      },
    } as unknown as Parameters<typeof createHubVoiceProxySession>[0];

    const firstSession = createHubVoiceProxySession(firstClientWs, {
      hubBaseUrl: "http://127.0.0.1:4400",
      conversationId: "conv-evict-1",
      maxUpstreamReconnects: 2,
      clientIdleTimeoutMs: 0,
      createUpstreamSocket: () => {
        const fake = {
          readyState: WebSocket.OPEN as number,
          binaryType: "arraybuffer",
          onopen: null as (() => void) | null,
          onmessage: null as ((ev: { data: unknown }) => void) | null,
          onerror: null as (() => void) | null,
          onclose: null as ((ev: { code: number; reason: string }) => void) | null,
          send() {},
          close(code?: number, reason?: string) {
            firstUpstreamClosed = true;
            this.readyState = WebSocket.CLOSED;
            setTimeout(() => this.onclose?.({ code: code ?? 1000, reason: reason ?? "" }), 10);
          },
        };
        firstUpstreamInstance = fake;
        return fake as unknown as WebSocket;
      },
    });
    registry.register("conv-evict-1", firstSession, firstClientWs);
    (firstUpstreamInstance.onopen as () => void)();

    const evicted = await registry.evictIfActive("conv-evict-1", 100);
    assert.equal(evicted, true);
    assert.equal(firstUpstreamClosed, true);
    assert.deepEqual(firstClientClosed, [1000]);
    assert.equal(registry.size(), 0);

    // Non-retryable access_denied failure should NOT schedule upstream retries
    let createdCount = 0;
    let secondClosedCode: number | undefined;
    let secondUpstream: Record<string, unknown> = {};
    const secondClientWs = {
      send() {},
      close(code?: number) {
        secondClosedCode = code;
      },
    } as unknown as Parameters<typeof createHubVoiceProxySession>[0];

    createHubVoiceProxySession(secondClientWs, {
      hubBaseUrl: "http://127.0.0.1:4400",
      conversationId: "conv-fatal-1",
      maxUpstreamReconnects: 3,
      reconnectBaseDelayMs: 5,
      clientIdleTimeoutMs: 0,
      createUpstreamSocket: () => {
        createdCount += 1;
        const fake = {
          readyState: WebSocket.OPEN as number,
          binaryType: "arraybuffer",
          onopen: null as (() => void) | null,
          onmessage: null as ((ev: { data: unknown }) => void) | null,
          onerror: null as (() => void) | null,
          onclose: null as ((ev: { code: number; reason: string }) => void) | null,
          send() {},
          close() {
            this.readyState = WebSocket.CLOSED;
          },
        };
        secondUpstream = fake;
        return fake as unknown as WebSocket;
      },
    });

    (secondUpstream.onopen as () => void)();
    // SessionStatus: state=5 (failed), failure_reason=5 (access_denied)
    const fatalStatus = new Uint8Array(lenField(2, [...intField(1, 5), ...intField(2, 5), ...strField(3, "denied")]));
    (secondUpstream.onmessage as (ev: { data: unknown }) => void)({ data: fatalStatus.buffer });
    (secondUpstream.onclose as (ev: { code: number; reason: string }) => void)({ code: 1006, reason: "" });
    await new Promise((r) => setTimeout(r, 25));
    assert.equal(createdCount, 1);
    assert.equal(secondClosedCode, 1011);
  });
});
