import { describe, expect, it } from "vitest";
import {
  buildCandidateOpusEncoderConfigs,
  isOpusHeadPacket,
  selectOpusEncoderSampleRate,
  StreamingFloat32Resampler,
} from "./webOpusCodec";

describe("webOpusCodec helpers", () => {
  it("selects native Opus sample rates directly and maps non-Opus rates to 16kHz", () => {
    expect(selectOpusEncoderSampleRate(48_000)).toBe(48_000);
    expect(selectOpusEncoderSampleRate(24_000)).toBe(24_000);
    expect(selectOpusEncoderSampleRate(16_000)).toBe(16_000);
    expect(selectOpusEncoderSampleRate(44_100)).toBe(16_000);
    expect(selectOpusEncoderSampleRate(32_000)).toBe(16_000);
    expect(selectOpusEncoderSampleRate(96_000)).toBe(16_000);
  });

  it("detects RFC 7845 OpusHead header packets and ignores raw Opus audio packets", () => {
    const head = new TextEncoder().encode("OpusHead\x01\x01\x00\x00\x80\xbb\x00\x00\x00\x00\x00");
    expect(isOpusHeadPacket(head)).toBe(true);
    expect(isOpusHeadPacket(new Uint8Array([0x78, 0x01, 0x02, 0x03]))).toBe(false);
    expect(isOpusHeadPacket(new Uint8Array([0x4f, 0x70]))).toBe(false);
  });

  it("builds descending fallback WebCodecs Opus encoder configs", () => {
    const configs = buildCandidateOpusEncoderConfigs(48_000, 24_000);
    expect(configs).toHaveLength(3);
    expect(configs[0].codec).toBe("opus");
    expect(configs[0].sampleRate).toBe(48_000);
    expect(configs[0].opus?.application).toBe("voip");
    expect(configs[0].opus?.useinbandfec).toBe(true);
    expect(configs[2].opus).toBeUndefined();
  });

  it("resamples 44.1kHz mono Float32 streams continuously to 16kHz with accurate length & sine fidelity", () => {
    const resampler = new StreamingFloat32Resampler(44_100, 16_000);
    // 100ms @ 44.1kHz = 4410 samples in 10 chunks -> should yield ~1600 samples @ 16kHz
    const totalIn = 4_410;
    const freq = 440;
    const fullIn = new Float32Array(totalIn);
    for (let i = 0; i < totalIn; i++) {
      fullIn[i] = Math.sin((2 * Math.PI * freq * i) / 44_100) * 0.5;
    }

    const chunks: Float32Array[] = [];
    for (let offset = 0; offset < totalIn; offset += 441) {
      chunks.push(resampler.process(fullIn.subarray(offset, offset + 441)));
    }
    const totalOut = chunks.reduce((acc, c) => acc + c.length, 0);
    expect(totalOut).toBeGreaterThanOrEqual(1_595);
    expect(totalOut).toBeLessThanOrEqual(1_605);

    const joined = new Float32Array(totalOut);
    let cursor = 0;
    for (const c of chunks) {
      joined.set(c, cursor);
      cursor += c.length;
    }
    // Check RMS of 0.5 amplitude sine wave is close to 0.5 / sqrt(2) ~= 0.3535
    let sumSq = 0;
    for (let i = 20; i < joined.length - 20; i++) sumSq += joined[i] * joined[i];
    const rms = Math.sqrt(sumSq / (joined.length - 40));
    expect(rms).toBeGreaterThan(0.33);
    expect(rms).toBeLessThan(0.37);
  });

  it("passes through bit-exact samples when input and output rates match", () => {
    const resampler = new StreamingFloat32Resampler(48_000, 48_000);
    const src = new Float32Array([0.1, -0.5, 0.9, 0.0]);
    const out = resampler.process(src);
    expect(Array.from(out)).toEqual(Array.from(src));
  });
});
