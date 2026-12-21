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
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("usage_ledger 独立持久化：删会话、清消息、updateMessageUsage 回写均不丢用量", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-usage-ledger-"));
  const db = new KeyCodeDatabase(path.join(dir, "keycode.sqlite"));
  try {
    const now = new Date().toISOString();
    const t1 = db.createThread({
      projectId: null,
      title: "新会话",
      cwd: dir,
      engine: "agy",
      provider: "agy",
      modelId: "gemini-4-neon",
    });

    // 先落盘无 usage 的消息，再通过 updateMessageUsage 异步回写（模拟 agy transcript 回填）
    db.appendMessage({
      id: "msg-delayed-1",
      threadId: t1.id,
      role: "assistant",
      text: "done",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: now,
      usage: null,
    });
    db.updateMessageUsage("msg-delayed-1", {
      inputTokens: 1_000_000,
      cachedTokens: 1_000_000,
      cacheWriteTokens: 0,
      thinkingTokens: 0,
      responseTokens: 100_000,
      outputTokens: 100_000,
      costUsd: 0,
    });

    // 重命名会话标题后再清空消息、彻底删除会话
    db.updateThread(t1.id, { title: "重要重构任务" });
    db.clearMessages(t1.id);
    db.deleteThread(t1.id);

    assert.equal(db.getThreadSummary(t1.id), null);
    assert.equal(db.listMessages(t1.id).length, 0);

    // 删除会话后，usage_ledger 依然完整保留 Token、费用、缓存省钱与会话标题
    // 1M input ($3) + 1M cached ($0.15) + 0.1M output ($1.50) = $4.65; saved = $2.85
    const agg = db.getUsageAggregation(30);
    assert.equal(agg.totalProcessed, 2_100_000);
    assert.ok(Math.abs(agg.totalCostUsd - 4.65) < 1e-3);
    assert.ok(Math.abs(agg.subscriptionCostUsd - 4.65) < 1e-3);
    assert.ok(Math.abs(agg.cacheSavedUsd - 2.85) < 1e-3);
    assert.equal(agg.threads.length, 1);
    assert.equal(agg.threads[0]?.title, "重要重构任务");
    assert.equal(agg.threads[0]?.modelId, "gemini-4-neon");
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("usage_ledger 同会话中途切换模型时逐轮冻结各自模型与单价快照", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-usage-switch-"));
  const db = new KeyCodeDatabase(path.join(dir, "keycode.sqlite"));
  try {
    const now = new Date().toISOString();
    const t = db.createThread({
      projectId: null,
      title: "多模型会话",
      cwd: dir,
      engine: "agy",
      provider: "agy",
      modelId: "gemini-4-neon",
    });

    // Turn 1: gemini-4-neon ($3 / $0.15 / $15) => 1M in ($3) + 0.1M out ($1.50) = $4.50
    db.appendMessage({
      id: "msg-turn-1",
      threadId: t.id,
      role: "assistant",
      text: "turn 1",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: now,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 0,
        cacheWriteTokens: 0,
        outputTokens: 100_000,
        costUsd: 0,
      },
    });

    // 中途切换到 claude-opus-4-6 ($5 / $0.50 / $25)
    db.updateThread(t.id, { modelId: "claude-opus-4-6" });

    // Turn 2: claude-opus-4-6 => 1M in ($5) + 0.1M out ($2.50) = $7.50
    db.appendMessage({
      id: "msg-turn-2",
      threadId: t.id,
      role: "assistant",
      text: "turn 2",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: now,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 0,
        cacheWriteTokens: 0,
        outputTokens: 100_000,
        costUsd: 0,
      },
    });

    const agg = db.getUsageAggregation(30);
    assert.ok(Math.abs(agg.totalCostUsd - 12.0) < 1e-3);
    assert.equal(agg.models.length, 2);
    const neon = agg.models.find((m) => m.modelId === "gemini-4-neon");
    const opus = agg.models.find((m) => m.modelId === "claude-opus-4-6");
    assert.ok(neon && opus);
    assert.ok(Math.abs(neon.costUsd - 4.5) < 1e-3);
    assert.ok(Math.abs(opus.costUsd - 7.5) < 1e-3);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("usage_ledger 自动幂等回填旧库历史 messages，并在删会话后保留", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-usage-backfill-"));
  const dbPath = path.join(dir, "keycode.sqlite");
  let db1: KeyCodeDatabase | null = null;
  let db2: KeyCodeDatabase | null = null;
  try {
    const now = new Date().toISOString();
    db1 = new KeyCodeDatabase(dbPath);
    const t = db1.createThread({
      projectId: null,
      title: "历史遗留会话",
      cwd: dir,
      engine: "agy",
      provider: "agy",
      modelId: "gemini-4-hydrogen",
    });
    db1.appendMessage({
      id: "msg-legacy-1",
      threadId: t.id,
      role: "assistant",
      text: "legacy",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: now,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 0,
        cacheWriteTokens: 0,
        outputTokens: 100_000,
        costUsd: 0,
      },
    });
    // 模拟升级前的老库状态：清空 usage_ledger 后重新打开数据库触发 migrate 回填
    db1.sqlite.exec("DELETE FROM usage_ledger");
    assert.equal(db1.getUsageAggregation(30).totalProcessed, 0);

    db2 = new KeyCodeDatabase(dbPath);
    // 1M in ($1.50) + 0.1M out ($0.75) = $2.25
    const afterBackfill = db2.getUsageAggregation(30);
    assert.equal(afterBackfill.totalProcessed, 1_100_000);
    assert.ok(Math.abs(afterBackfill.totalCostUsd - 2.25) < 1e-3);

    // 回填后再删除会话，历史数据依旧安然无恙
    db2.deleteThread(t.id);
    const afterDelete = db2.getUsageAggregation(30);
    assert.equal(afterDelete.totalProcessed, 1_100_000);
    assert.ok(Math.abs(afterDelete.totalCostUsd - 2.25) < 1e-3);
    assert.equal(afterDelete.threads[0]?.title, "历史遗留会话");
  } finally {
    db2?.sqlite.close();
    db1?.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("resolveModelPricing 精确归并 Orchestrator 与 Gemini Helium 单价", () => {
  const orchNeon = resolveModelPricing("gemini-pro-orchestrator-neon");
  assert.ok(orchNeon);
  assert.equal(orchNeon.family, "Gemini 4 Neon");
  assert.equal(orchNeon.inputPerMillion, 3.0);

  const orchCarbon = resolveModelPricing("gemini-pro-orchestrator");
  assert.ok(orchCarbon);
  assert.equal(orchCarbon.family, "Gemini 4 Carbon");
  assert.equal(orchCarbon.inputPerMillion, 4.0);

  const orchHydrogen = resolveModelPricing("gemini-4-hydrogen-orchestrator");
  assert.ok(orchHydrogen);
  assert.equal(orchHydrogen.family, "Gemini 4 Hydrogen");
  assert.equal(orchHydrogen.inputPerMillion, 1.5);

  const helium = resolveModelPricing("gemini-helium");
  assert.ok(helium);
  assert.equal(helium.family, "Gemini Helium");
  assert.equal(helium.inputPerMillion, 1.5);
  assert.equal(helium.cacheReadPerMillion, 0.075);
  assert.equal(helium.outputPerMillion, 7.5);

  const helium4 = resolveModelPricing("gemini-4-helium");
  assert.ok(helium4);
  assert.equal(helium4.family, "Gemini Helium");
  assert.equal(helium4.inputPerMillion, 1.5);
  assert.equal(helium4.cacheReadPerMillion, 0.075);
  assert.equal(helium4.outputPerMillion, 7.5);

  const heliumExtra = resolveModelPricing("gemini-helium-xhigh");
  assert.ok(heliumExtra);
  assert.equal(heliumExtra.family, "Gemini Helium");

  const flashWorker = resolveModelPricing("gemini-flash-worker-agy");
  assert.ok(flashWorker);
  assert.equal(flashWorker.family, "Gemini 3.8 Flash");
  assert.equal(flashWorker.inputPerMillion, 0.75);
  assert.equal(flashWorker.outputPerMillion, 3.75);

  const flash3 = resolveModelPricing("gemini-3-flash-preview");
  assert.ok(flash3);
  assert.equal(flash3.family, "Gemini 3 Flash");
  assert.equal(flash3.inputPerMillion, 0.5);
  assert.equal(flash3.outputPerMillion, 3.0);

  const flash31Lite = resolveModelPricing("gemini-3.1-flash-lite");
  assert.ok(flash31Lite);
  assert.equal(flash31Lite.family, "Gemini 3.1 Flash-Lite");
  assert.equal(flash31Lite.inputPerMillion, 0.25);
  assert.equal(flash31Lite.outputPerMillion, 1.5);

  const dsV4Flash = resolveModelPricing("workbuddy/deepseek-v4.1-flash");
  assert.ok(dsV4Flash);
  assert.equal(dsV4Flash.family, "DeepSeek V4.1 Flash");
  assert.equal(dsV4Flash.inputPerMillion, 0.3);
  assert.equal(dsV4Flash.cacheReadPerMillion, 0.006);
  assert.equal(dsV4Flash.outputPerMillion, 1.2);

  const dsV4Pro = resolveModelPricing("deepseek-v4-pro");
  assert.ok(dsV4Pro);
  assert.equal(dsV4Pro.family, "DeepSeek V4 Pro");
  assert.equal(dsV4Pro.inputPerMillion, 1.32);
  assert.equal(dsV4Pro.outputPerMillion, 3.96);

  const glm53Flash = resolveModelPricing("glm-5.3-flash");
  assert.ok(glm53Flash);
  assert.equal(glm53Flash.inputPerMillion, 0.15);
  assert.equal(glm53Flash.outputPerMillion, 0.5);

  const qwen4Max = resolveModelPricing("qwen4-max");
  assert.ok(qwen4Max);
  assert.equal(qwen4Max.inputPerMillion, 1.5);
  assert.equal(qwen4Max.outputPerMillion, 4.5);
});

test("getUsageAggregation 自动修正历史账本中过时的估算单价快照（如 gemini-4-helium）", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-usage-reprice-"));
  const db = new KeyCodeDatabase(path.join(dir, "keycode.sqlite"));
  try {
    const now = new Date().toISOString();
    // 模拟历史错误快照：gemini-4-helium 当时被错误落盘为 $3 / $0.15 / $15
    db.sqlite
      .prepare(
        `INSERT INTO usage_ledger (
          message_id, source, agy_session_id, thread_id, thread_title, project_id,
          provider, engine, model_id, agy_account,
          input_tokens, cached_tokens, cache_write_tokens, thinking_tokens, response_tokens, output_tokens,
          reported_cost_usd, effective_cost_usd, api_paid_cost_usd, subscription_cost_usd,
          input_cost_usd, cache_read_cost_usd, cache_write_cost_usd, output_cost_usd, cache_saved_usd,
          input_per_million, cache_read_per_million, cache_write_per_million, output_per_million,
          pricing_known, is_subscription, created_at
        ) VALUES (
          'msg-stale-helium', 'agy_log', 'sess-1', 'agy:sess-1', 'Helium 历史会话', NULL,
          'agy', 'agy', 'gemini-4-helium', NULL,
          1000000, 1000000, 0, 0, 100000, 100000,
          0, 4.65, 0, 4.65,
          3.0, 0.15, 0, 1.5, 2.85,
          3.0, 0.15, 3.0, 15.0,
          1, 1, ?
        )`,
      )
      .run(now);

    const agg = db.getUsageAggregation(30);
    // 修正后：1M in ($1.50) + 1M cached ($0.075) + 0.1M out ($0.75) = $2.325; saved = $1.425
    assert.ok(Math.abs(agg.totalCostUsd - 2.325) < 1e-3);
    assert.ok(Math.abs(agg.cacheSavedUsd - 1.425) < 1e-3);
    const helium = agg.models.find((m) => m.modelId === "gemini-4-helium");
    assert.ok(helium);
    assert.equal(helium.inputPerMillion, 1.5);
    assert.equal(helium.cacheReadPerMillion, 0.075);
    assert.equal(helium.outputPerMillion, 7.5);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
