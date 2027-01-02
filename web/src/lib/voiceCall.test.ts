import { describe, expect, it } from "vitest";
import {
  buildWebVoiceWsUrl,
  computeFloat32RmsLevel,
  computeVoiceBitrateKbps,
  float32ToPcm16Le,
  formatVoiceBitrateKbps,
  formatWebVoiceDuration,
  formatWebVoiceTransportBadge,
  pcm16LeToFloat32,
  smoothVoiceBitrateKbps,
  smoothVoiceEnergy,
  upsertWebVoiceTranscript,
  WebHubVoiceCallController,
} from "./voiceCall";

describe("web voiceCall helpers", () => {
  it("buildWebVoiceWsUrl builds multi-host wss/ws URL with 48kHz sampleRate and dsp=1", () => {
    const url = buildWebVoiceWsUrl({
      baseUrl: "https://dev.tail.ts.net:3888/",
      token: "kc_secret_1",
      threadId: "th-123",
      voice: "Fola",
      sampleRate: 48000,
      playbackSpeed: 1.25,
      dspEnabled: true,
    });
    const parsed = new URL(url);
    expect(parsed.protocol).toBe("wss:");
    expect(parsed.pathname).toBe("/api/hub/voice/ws");
    expect(parsed.searchParams.get("token")).toBe("kc_secret_1");
    expect(parsed.searchParams.get("threadId")).toBe("th-123");
    expect(parsed.searchParams.get("voice")).toBe("Fola");
    expect(parsed.searchParams.get("sampleRate")).toBe("48000");
    expect(parsed.searchParams.get("playbackSpeed")).toBe("1.25");
    expect(parsed.searchParams.get("dsp")).toBe("1");
    expect(parsed.searchParams.get("codec")).toBeNull();

    const noDsp = buildWebVoiceWsUrl({
      baseUrl: "http://127.0.0.1:3888",
      token: "kc_2",
      threadId: "th-456",
      voice: "Cleo",
      sampleRate: 44100,
      playbackSpeed: 1,
      dspEnabled: false,
    });
    const parsedNoDsp = new URL(noDsp);
    expect(parsedNoDsp.protocol).toBe("ws:");
    expect(parsedNoDsp.searchParams.get("sampleRate")).toBe("44100");
    expect(parsedNoDsp.searchParams.get("dsp")).toBeNull();

    const opusUrl = buildWebVoiceWsUrl({
      baseUrl: "https://dev.tail.ts.net:3888",
      token: "kc_3",
      threadId: "th-789",
      voice: "Arlo",
      sampleRate: 48000,
      playbackSpeed: 1,
      dspEnabled: true,
      codec: "opus",
      opusBitrate: 24000,
    });
    const parsedOpus = new URL(opusUrl);
    expect(parsedOpus.searchParams.get("codec")).toBe("opus");
    expect(parsedOpus.searchParams.get("opusBitrate")).toBe("24000");
    expect(parsedOpus.searchParams.get("dsp")).toBe("1");
  });

  it("round-trips Float32 <-> PCM16 LE accurately and computes RMS energy", () => {
    const src = new Float32Array([0, 0.5, -0.5, 1.0, -1.0]);
    const pcm = float32ToPcm16Le(src);
    expect(pcm.byteLength).toBe(10);
    const back = pcm16LeToFloat32(pcm);
    expect(back.length).toBe(5);
    expect(Math.abs(back[1] - 0.5)).toBeLessThan(0.001);
    expect(Math.abs(back[2] + 0.5)).toBeLessThan(0.001);
    expect(computeFloat32RmsLevel(new Float32Array(64))).toBe(0);
    expect(computeFloat32RmsLevel(src)).toBeGreaterThan(0.5);
    expect(smoothVoiceEnergy(0, 1)).toBeGreaterThan(0.5);
    expect(smoothVoiceEnergy(1, 0)).toBeGreaterThan(0.7);
  });

  it("upserts interim and final transcript lines and formats badges cleanly", () => {
    const s1 = upsertWebVoiceTranscript([], "user", 1, "帮我看下", true);
    expect(s1).toHaveLength(1);
    expect(s1[0].interim).toBe(true);
    const s2 = upsertWebVoiceTranscript(s1, "user", 1, "帮我看下日志", false);
    expect(s2).toHaveLength(1);
    expect(s2[0].text).toBe("帮我看下日志");
    expect(s2[0].interim).toBe(false);

    expect(formatWebVoiceDuration(65)).toBe("01:05");
    expect(
      formatWebVoiceTransportBadge({
        captureSampleRate: 48000,
        negotiatedCodec: "pcm",
        negotiatedDsp: true,
      }),
    ).toBe("48k→16k · Rust DSP");
    expect(
      formatWebVoiceTransportBadge({
        captureSampleRate: 44100,
        negotiatedCodec: "pcm",
        negotiatedDsp: false,
      }),
    ).toBe("44.1k→16k");
    expect(
      formatWebVoiceTransportBadge({
        captureSampleRate: 48000,
        negotiatedCodec: "opus",
        negotiatedOpusBitrate: 24000,
        negotiatedDsp: true,
      }),
    ).toBe("Opus 24k · Rust DSP");
    expect(
      formatWebVoiceTransportBadge({
        captureSampleRate: 48000,
        negotiatedCodec: "opus",
        negotiatedOpusBitrate: 32000,
        negotiatedDsp: false,
      }),
    ).toBe("Opus 32k");
  });

  it("computes, smooths, and formats real-time uplink/downlink kbps telemetry", () => {
    // 3000 bytes in 1000ms = 24.0 kbps (typical Opus 24k stream)
    expect(computeVoiceBitrateKbps(3000, 1000)).toBeCloseTo(24.0, 4);
    // 96000 bytes in 1000ms = 768 kbps (raw 48kHz 16-bit mono PCM)
    expect(computeVoiceBitrateKbps(96000, 1000)).toBeCloseTo(768, 4);
    expect(computeVoiceBitrateKbps(0, 1000)).toBe(0);
    expect(computeVoiceBitrateKbps(1000, 0)).toBe(0);

    // Smoothing starts immediately from zero and drops cleanly to 0 when idle
    expect(smoothVoiceBitrateKbps(0, 24.0)).toBeCloseTo(24.0, 4);
    expect(smoothVoiceBitrateKbps(24.0, 30.0)).toBeCloseTo(27.9, 2);
    expect(smoothVoiceBitrateKbps(24.0, 0)).toBe(0);

    expect(formatVoiceBitrateKbps(0)).toBe("0");
    expect(formatVoiceBitrateKbps(0.02)).toBe("0");
    expect(formatVoiceBitrateKbps(24.16)).toBe("24.2");
    expect(formatVoiceBitrateKbps(384.4)).toBe("384");
    expect(formatVoiceBitrateKbps(768.2)).toBe("768");
  });

  it("clears stale idle transcript when switching threads and guards text send before WS opens", () => {
    const ctrl = new WebHubVoiceCallController();
    // Seed an idle snapshot with a finished thread transcript via internal update for unit coverage
    (ctrl as unknown as { update: (patch: Record<string, unknown>) => void }).update({
      phase: "ended",
      activeThreadId: "th-old",
      activeThreadTitle: "Old thread",
      lines: [{ id: "user:1", speaker: "user", seq: 1, text: "hello", interim: false }],
    });

    // Opening on the same thread preserves transcript
    ctrl.clearTranscriptIfDifferentThread("th-old");
    expect(ctrl.getSnapshot().lines).toHaveLength(1);

    // Opening on a different thread clears stale transcript
    ctrl.clearTranscriptIfDifferentThread("th-new");
    expect(ctrl.getSnapshot().lines).toHaveLength(0);
    expect(ctrl.getSnapshot().activeThreadId).toBeNull();

    // Sending text while connecting (no open WS) sets errorMessage instead of silently dropping
    (ctrl as unknown as { update: (patch: Record<string, unknown>) => void }).update({
      phase: "connecting",
    });
    ctrl.sendTextTranscript("测试文字指令");
    expect(ctrl.getSnapshot().lines).toHaveLength(0);
    expect(ctrl.getSnapshot().errorMessage).toContain("连接中");
  });
});
