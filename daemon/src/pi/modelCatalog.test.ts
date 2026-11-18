import assert from "node:assert/strict";
import test from "node:test";
import type { ModelDescriptor } from "../types.ts";
import { resolveContextWindow, resolveModelRef, suggestModels } from "./modelCatalog.ts";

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
