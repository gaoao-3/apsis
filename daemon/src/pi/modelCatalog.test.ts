import assert from "node:assert/strict";
import test from "node:test";
import type { ModelDescriptor } from "../types.ts";
import {
  clampPiThinkingLevel,
  extractClearedQueueTexts,
  filterPiThinkingLevels,
  isPiCompactingPromptRejection,
  parsePiSessionStats,
  resolveContextWindow,
  resolveModelRef,
  resolveSupportedPiThinkingLevels,
  suggestModels,
} from "./modelCatalog.ts";

const CATALOG: ModelDescriptor[] = [
  {
    provider: "kimi-coding",
    id: "k3.1-pro",
    name: "Kimi K3.1 Pro",
    reasoning: true,
    supportsImage: true,
    contextWindow: 256_000,
    maxTokens: 32_000,
  },
  {
    provider: "magpie",
    id: "workbuddy/deepseek-v4.1-flash",
    name: "DeepSeek V4.1 Flash",
    reasoning: true,
    supportsImage: false,
    contextWindow: 1_048_576,
    maxTokens: 16_384,
  },
  {
    provider: "magpie",
    id: "antigravity/claude-sonnet-4-6",
    name: "Claude Sonnet 4.6",
    reasoning: true,
    supportsImage: true,
    contextWindow: 200_000,
    maxTokens: 16_384,
  },
  {
    provider: "magpie",
    id: "auto/claude-sonnet-4-6",
    name: "Claude Sonnet 4.6 (Auto)",
    reasoning: true,
    supportsImage: true,
    contextWindow: 200_000,
    maxTokens: 16_384,
  },
];

test("resolveModelRef matches exact id and unique suffix within provider", () => {
  const exact = resolveModelRef(CATALOG, "magpie", "antigravity/claude-sonnet-4-6");
  assert.equal(exact?.id, "antigravity/claude-sonnet-4-6");

  const suffix = resolveModelRef(CATALOG, "magpie", "deepseek-v4.1-flash");
  assert.equal(suffix?.id, "workbuddy/deepseek-v4.1-flash");
});

test("resolveModelRef refuses ambiguous suffix and suggestModels lists candidates", () => {
  const ambiguous = resolveModelRef(CATALOG, "magpie", "claude-sonnet-4-6");
  assert.equal(ambiguous, null);

  const hints = suggestModels(CATALOG, "magpie", "claude-sonnet-4-6");
  assert.deepEqual(hints, [
    "magpie/antigravity/claude-sonnet-4-6",
    "magpie/auto/claude-sonnet-4-6",
  ]);
});

test("resolveContextWindow resolves exact, suffix, and returns 0 when unknown", () => {
  assert.equal(resolveContextWindow(CATALOG, "kimi-coding", "k3.1-pro"), 256_000);
  assert.equal(resolveContextWindow(CATALOG, "magpie", "deepseek-v4.1-flash"), 1_048_576);
  assert.equal(resolveContextWindow(CATALOG, "magpie", "non-existent"), 0);
});

test("thinkingLevelMap gating excludes unmapped xhigh/max and disabled levels", () => {
  assert.deepEqual(resolveSupportedPiThinkingLevels({ reasoning: false }), []);
  assert.deepEqual(resolveSupportedPiThinkingLevels({ reasoning: true }), [
    "off",
    "minimal",
    "low",
    "medium",
    "high",
  ]);
  assert.deepEqual(
    resolveSupportedPiThinkingLevels({
      reasoning: true,
      thinkingLevelMap: { minimal: null, xhigh: "extra", max: null },
    }),
    ["off", "low", "medium", "high", "xhigh"],
  );
  assert.deepEqual(
    filterPiThinkingLevels(["off", "minimal", "low", "medium", "high", "xhigh", "max"], {
      reasoning: true,
      thinkingLevelMap: { minimal: null },
    }),
    ["off", "low", "medium", "high"],
  );
  assert.deepEqual(
    filterPiThinkingLevels(["off", "low", "high"], { reasoning: false }),
    ["off"],
  );
});

test("clampPiThinkingLevel snaps unsupported levels to nearest available", () => {
  const levels = ["off", "low", "high"] as const;
  assert.equal(clampPiThinkingLevel("high", levels), "high");
  assert.equal(clampPiThinkingLevel("medium", levels), "high");
  assert.equal(clampPiThinkingLevel("xhigh", levels), "high");
  assert.equal(clampPiThinkingLevel("max", levels), "high");
  assert.equal(clampPiThinkingLevel("minimal", levels), "low");
  assert.equal(clampPiThinkingLevel("high", []), null);
});

test("extractClearedQueueTexts collects steering and followUp messages safely", () => {
  assert.deepEqual(
    extractClearedQueueTexts({ steering: ["first", ""], followUp: ["later", 123] }),
    ["first", "", "later"],
  );
  assert.deepEqual(extractClearedQueueTexts(null), []);
  assert.deepEqual(extractClearedQueueTexts({}), []);
});

test("isPiCompactingPromptRejection detects Pi 1.4+ compaction rejection errors", () => {
  assert.equal(
    isPiCompactingPromptRejection(new Error("Cannot submit a prompt while compaction is in progress")),
    true,
  );
  assert.equal(isPiCompactingPromptRejection("cannot submit a prompt while compaction is in progress."), true);
  assert.equal(isPiCompactingPromptRejection(new Error("Rate limit exceeded")), false);
  assert.equal(isPiCompactingPromptRejection(null), false);
});

test("parsePiSessionStats extracts authoritative contextUsage and validates bounds", () => {
  assert.deepEqual(
    parsePiSessionStats({
      contextUsage: { tokens: 48_250.4, contextWindow: 200_000 },
      tokens: { input: 120_000, cacheRead: 95_000, output: 8_400 },
    }),
    {
      contextTokens: 48_250,
      contextWindow: 200_000,
      totalInputTokens: 120_000,
      totalCachedTokens: 95_000,
      totalOutputTokens: 8_400,
    },
  );
  assert.deepEqual(
    parsePiSessionStats({ contextUsage: { tokens: 0, contextWindow: 128_000 } }),
    { contextTokens: 0, contextWindow: 128_000 },
  );
  assert.equal(parsePiSessionStats({ contextUsage: { tokens: 100, contextWindow: 0 } }), null);
  assert.equal(parsePiSessionStats({ contextUsage: { tokens: -5, contextWindow: 200_000 } }), null);
  assert.equal(parsePiSessionStats({}), null);
  assert.equal(parsePiSessionStats(null), null);
});
