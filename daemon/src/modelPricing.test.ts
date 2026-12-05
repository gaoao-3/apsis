import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { KeyCodeDatabase } from "./db.ts";
import {
  computeMessageCostBreakdown,
  normalizePricingModelKey,
  resolveModelPricing,
} from "./modelPricing.ts";

test("normalizePricingModelKey 剥离 provider/档位/日期后缀且保护 gpt-oss 本体", () => {
  assert.equal(normalizePricingModelKey("anthropic/claude-sonnet-4-5-20250514"), "claude-sonnet-4-5");
  assert.equal(normalizePricingModelKey("gemini-4-neon-high"), "gemini-4-neon");
  assert.equal(normalizePricingModelKey("claude-opus-5-xhigh"), "claude-opus-5");
  assert.equal(normalizePricingModelKey("gpt-oss-120b-medium"), "gpt-oss-120b-medium");
  assert.equal(normalizePricingModelKey("deepseek/deepseek-r1:free"), "deepseek-r1");
});

test("resolveModelPricing 覆盖全网主流模型官方单价与缓存价格", () => {
  const opus46 = resolveModelPricing("claude-opus-4-6");
  assert.ok(opus46);
  assert.equal(opus46.inputPerMillion, 5.0);
  assert.equal(opus46.cacheReadPerMillion, 0.5);
  assert.equal(opus46.cacheWritePerMillion, 6.25);
  assert.equal(opus46.outputPerMillion, 25.0);

  const opus55 = resolveModelPricing("claude-opus-5-high");
  assert.ok(opus55);
  assert.equal(opus55.inputPerMillion, 4.0);
  assert.equal(opus55.cacheReadPerMillion, 0.2);

  const gemini4Neon = resolveModelPricing("gemini-4-neon-medium");
  assert.ok(gemini4Neon);
  assert.equal(gemini4Neon.inputPerMillion, 3.0);
  assert.equal(gemini4Neon.cacheReadPerMillion, 0.15);
  assert.equal(gemini4Neon.outputPerMillion, 15.0);

  const gpt54 = resolveModelPricing("openai/gpt-5.4");
  assert.ok(gpt54);
  assert.equal(gpt54.inputPerMillion, 2.5);
  assert.equal(gpt54.cacheReadPerMillion, 0.25);
  assert.equal(gpt54.outputPerMillion, 15.0);

  const dsR1 = resolveModelPricing("deepseek-reasoner");
  assert.ok(dsR1);
  assert.equal(dsR1.inputPerMillion, 0.55);
  assert.equal(dsR1.cacheReadPerMillion, 0.14);

  const glm47 = resolveModelPricing("glm-4.7");
  assert.ok(glm47);
  assert.equal(glm47.inputPerMillion, 0.6);
  assert.equal(glm47.cacheReadPerMillion, 0.11);

  const kimi25 = resolveModelPricing("kimi-k2.5");
  assert.ok(kimi25);
  assert.equal(kimi25.inputPerMillion, 0.6);
  assert.equal(kimi25.cacheReadPerMillion, 0.1);

  const minimaxM4 = resolveModelPricing("minimax-m4");
  assert.ok(minimaxM4);
  assert.equal(minimaxM4.inputPerMillion, 0.8);
  assert.equal(minimaxM4.cacheReadPerMillion, 0.05);

  const grok47 = resolveModelPricing("grok-4.7");
  assert.ok(grok47);
  assert.equal(grok47.inputPerMillion, 2.0);
  assert.equal(grok47.cacheReadPerMillion, 0.5);

  assert.equal(resolveModelPricing("unknown-custom-local-model"), null);
});

test("computeMessageCostBreakdown 精确核算订阅等价消耗、按量实付与缓存直省美元", () => {
  // Antigravity 订阅渠道（上游 costUsd = 0）使用 Claude Sonnet 4.5：
  // 1M input ($3) + 2M cacheRead ($0.60) + 0.5M cacheWrite ($1.875) + 0.2M output ($3) = $8.475
  // 缓存直省：2M × ($3.00 - $0.30) = $5.40
  const agy = computeMessageCostBreakdown({
    modelId: "claude-sonnet-4-5-high",
    provider: "agy",
    engine: "agy",
    inputTokens: 1_000_000,
    cachedTokens: 2_000_000,
    cacheWriteTokens: 500_000,
    outputTokens: 200_000,
    reportedCostUsd: 0,
  });
  assert.equal(agy.isSubscription, true);
  assert.equal(agy.apiPaidCostUsd, 0);
  assert.ok(Math.abs(agy.effectiveCostUsd - 8.475) < 1e-6);
  assert.ok(Math.abs(agy.subscriptionCostUsd - 8.475) < 1e-6);
  assert.ok(Math.abs(agy.cacheSavedUsd - 5.4) < 1e-6);

  // 按量 API 渠道（Pi / OpenAI），上游返回了真实账单 $4.20，优先采用账单
  const api = computeMessageCostBreakdown({
    modelId: "gpt-5.4",
    provider: "openai",
    engine: "pi",
    inputTokens: 500_000,
    cachedTokens: 1_000_000,
    cacheWriteTokens: 0,
    outputTokens: 100_000,
    reportedCostUsd: 4.2,
  });
  assert.equal(api.isSubscription, false);
  assert.equal(api.subscriptionCostUsd, 0);
  assert.equal(api.apiPaidCostUsd, 4.2);
  assert.equal(api.effectiveCostUsd, 4.2);
  // 1M × ($2.50 - $0.25) = $2.25
  assert.ok(Math.abs(api.cacheSavedUsd - 2.25) < 1e-6);
});

test("KeyCodeDatabase.getUsageAggregation 聚合真实模型费用、订阅等价与缓存省钱额", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-usage-price-"));
  const db = new KeyCodeDatabase(path.join(dir, "keycode.sqlite"));
  try {
    const now = new Date().toISOString();
    const tAgy = db.createThread({
      projectId: null,
      title: "Antigravity 会话",
      cwd: dir,
      engine: "agy",
      provider: "agy",
      modelId: "gemini-4-neon-high",
    });
    const tPi = db.createThread({
      projectId: null,
      title: "Pi 会话",
      cwd: dir,
      engine: "pi",
      provider: "openai",
      modelId: "gpt-5.4",
    });

    // Agy: 1M input ($3) + 2M cached ($0.30) + 0.1M output ($1.50) = $4.80; cacheSaved = 2M * ($3 - $0.15) = $5.70
    db.appendMessage({
      id: "msg-agy-1",
      threadId: tAgy.id,
      role: "assistant",
      text: "done agy",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: now,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 2_000_000,
        cacheWriteTokens: 0,
        thinkingTokens: 20_000,
        responseTokens: 80_000,
        outputTokens: 100_000,
        costUsd: 0,
      },
    });

    // Pi: 1M input ($2.50) + 0 cached + 0.1M output ($1.50) = $4.00
    db.appendMessage({
      id: "msg-pi-1",
      threadId: tPi.id,
      role: "assistant",
      text: "done pi",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: now,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 0,
        cacheWriteTokens: 0,
        thinkingTokens: 0,
        responseTokens: 100_000,
        outputTokens: 100_000,
        costUsd: 4.0,
      },
    });

    const agg = db.getUsageAggregation(30);
    assert.ok(Math.abs(agg.totalCostUsd - 8.8) < 1e-3);
    assert.ok(Math.abs(agg.subscriptionCostUsd - 4.8) < 1e-3);
    assert.ok(Math.abs(agg.apiPaidCostUsd - 4.0) < 1e-3);
    assert.ok(Math.abs(agg.cacheSavedUsd - 5.7) < 1e-3);
    assert.equal(agg.models.length, 2);
    const agyModel = agg.models.find((m) => m.modelId === "gemini-4-neon-high");
    assert.ok(agyModel);
    assert.equal(agyModel.pricingKnown, true);
    assert.equal(agyModel.inputPerMillion, 3.0);
    assert.equal(agyModel.cacheReadPerMillion, 0.15);
    assert.equal(agyModel.outputPerMillion, 15.0);
    assert.ok(Math.abs(agyModel.costUsd - 4.8) < 1e-3);
    assert.ok(Math.abs(agyModel.cacheSavedUsd - 5.7) < 1e-3);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
