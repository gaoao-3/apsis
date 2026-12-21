import assert from "node:assert/strict";
import test from "node:test";

import {
  clearRuntimeContextWindowCacheForTest,
  inferKnownModelContextWindow,
  rememberRuntimeContextWindow,
  resolveEffectiveContextWindow,
  resolvePromptCacheAnchorIso,
} from "./modelWindow.ts";
import {
  calibrateContextBreakdown,
  estimateContextBreakdownFromMessages,
  normalizeAgyContextBreakdown,
} from "./agy/telemetryReader.ts";

test("inferKnownModelContextWindow 区分 Antigravity 实际有效容量与直连 API 容量", () => {
  // Antigravity 实测有效压缩上限（506 份真实会话 .db 统计）：
  // Gemini 4 = 512K，Claude 5.5 = 840K，Gemini 3.8 = 256K，Claude 4.6 = 160K，gpt-oss = 80K
  assert.equal(inferKnownModelContextWindow("gemini-4-neon", "agy"), 512_000);
  assert.equal(inferKnownModelContextWindow("gemini-4-hydrogen-high", "agy"), 512_000);
  assert.equal(inferKnownModelContextWindow("gemini-helium", "agy"), 512_000);
  assert.equal(inferKnownModelContextWindow("gemini-helium-xhigh", "agy"), 512_000);
  assert.equal(inferKnownModelContextWindow("claude-opus-5-5", "agy"), 840_000);
  assert.equal(inferKnownModelContextWindow("claude-sonnet-5-5-high", "agy"), 840_000);
  assert.equal(inferKnownModelContextWindow("gemini-3.8-flash-n", "agy"), 256_000);
  assert.equal(inferKnownModelContextWindow("claude-sonnet-4-6", "agy"), 160_000);
  assert.equal(inferKnownModelContextWindow("gpt-oss-120b-medium", "agy"), 80_000);
  // 直连 API（Pi）保留模型公开窗口
  assert.equal(inferKnownModelContextWindow("gemini-4-neon", "pi"), 1_048_576);
  assert.equal(inferKnownModelContextWindow("gemini-helium", "pi"), 1_048_576);
  assert.equal(inferKnownModelContextWindow("claude-sonnet-4-6", "pi"), 200_000);
  assert.equal(inferKnownModelContextWindow("gpt-5", "pi"), 400_000);
  assert.equal(inferKnownModelContextWindow("gpt-oss-120b-medium", "pi"), 128_000);
  assert.equal(inferKnownModelContextWindow("magpie/deepseek-v3.2", "pi"), 128_000);
  assert.equal(inferKnownModelContextWindow("totally-custom-unknown-model", "pi"), 0);
});

test("resolveEffectiveContextWindow 优先使用 agy 实际有效上限（512K/840K）而非理论 1M", () => {
  clearRuntimeContextWindowCacheForTest();

  // 1. agy 收到 ACP 理论 1,048,576 但尚未读到 gen_metadata 时，Gemini 4 使用实际有效容量 512K
  const agyInit = resolveEffectiveContextWindow({
    modelId: "gemini-4-neon",
    engine: "agy",
    runtimeWindow: 1_048_576,
  });
  assert.equal(agyInit.contextWindow, 512_000);
  assert.equal(agyInit.source, "inferred");

  // 2. 读到本地 gen_metadata.maxContextTokens=512,000 后升级为 runtime 实测并跨会话记忆
  const agyMeasured = resolveEffectiveContextWindow({
    modelId: "gemini-4-neon",
    engine: "agy",
    effectiveWindow: 512_000,
    runtimeWindow: 1_048_576,
  });
  assert.equal(agyMeasured.contextWindow, 512_000);
  assert.equal(agyMeasured.source, "runtime");

  const agyColdNext = resolveEffectiveContextWindow({
    modelId: "gemini-4-neon-high",
    engine: "agy",
  });
  assert.equal(agyColdNext.contextWindow, 512_000);
  assert.equal(agyColdNext.source, "runtime");

  // 3. Claude 5.5 在 agy 下实际有效容量 840K，互不污染 Pi 缓存
  const agyClaude = resolveEffectiveContextWindow({
    modelId: "claude-opus-5-5",
    engine: "agy",
    effectiveWindow: 840_000,
    runtimeWindow: 1_000_000,
  });
  assert.equal(agyClaude.contextWindow, 840_000);
  assert.equal(agyClaude.source, "runtime");

  // 4. Pi 模型目录声明优先于静态推断
  const piCatalog = resolveEffectiveContextWindow({
    modelId: "deepseek-v4.1-flash",
    engine: "pi",
    catalogWindow: 256_000,
  });
  assert.equal(piCatalog.contextWindow, 256_000);
  assert.equal(piCatalog.source, "catalog");

  // 5. 未知模型已用 token 超过默认 128K 时返回 0 (unknown)，绝不截断成 100%
  const unknownHigh = resolveEffectiveContextWindow({
    modelId: "custom-local-llm",
    engine: "pi",
    usedTokens: 190_000,
  });
  assert.equal(unknownHigh.contextWindow, 0);
  assert.equal(unknownHigh.source, "unknown");

  rememberRuntimeContextWindow("custom-local-llm", 300_000, "pi");
  const afterRemember = resolveEffectiveContextWindow({
    modelId: "custom-local-llm",
    engine: "pi",
    usedTokens: 190_000,
  });
  assert.equal(afterRemember.contextWindow, 300_000);
  assert.equal(afterRemember.source, "runtime");
  clearRuntimeContextWindowCacheForTest();
});

test("normalizeAgyContextBreakdown、calibrateContextBreakdown 与消息估算正确工作", () => {
  const measured = normalizeAgyContextBreakdown([
    { name: "system_prompt", tokens: 3800 },
    { name: "mcp_tool_declarations", tokens: 1400 },
    { name: "user_messages", tokens: 1100 },
    { name: "tool_results", tokens: 8500 },
    { name: "thought_tokens", tokens: 600 },
  ]);
  assert.equal(measured.length, 5);
  assert.equal(measured.find((x) => x.id === "system")?.tokens, 3800);
  assert.equal(measured.find((x) => x.id === "tool_outputs")?.tokens, 8500);

  const calibrated = calibrateContextBreakdown(measured, 10_000);
  const calSum = calibrated.reduce((acc, item) => acc + item.tokens, 0);
  assert.ok(calSum >= 9_950 && calSum <= 10_050);

  const estimated = estimateContextBreakdownFromMessages(
    [
      { role: "user", text: "请帮我分析一下代码结构".repeat(20) },
      {
        role: "assistant",
        text: "好的，分析结果如下".repeat(30),
        thinking: "先读一下关键文件".repeat(15),
        toolCalls: [{ argsPreview: "{\"path\":\"a.ts\"}", resultPreview: "export const x = 1;\n".repeat(40) }],
      },
    ],
    20_000,
  );
  const sum = estimated.reduce((acc, item) => acc + item.tokens, 0);
  assert.ok(sum >= 19_900 && sum <= 20_100);
});

test("resolvePromptCacheAnchorIso 优先按请求开始时间或反推最后一步开始时间起算缓存 TTL", () => {
  const turnStart = Date.parse("2026-12-22T00:00:00.000Z");
  const finished = Date.parse("2026-12-22T00:03:00.000Z");
  const reqStart = Date.parse("2026-12-22T00:02:15.000Z");

  // 1. 明确记录了请求发出时刻（如 Pi message_start）时优先使用
  assert.equal(
    resolvePromptCacheAnchorIso({
      requestStartedAtMs: reqStart,
      turnStartedAtMs: turnStart,
      finishedAtMs: finished,
      ttftMs: 5_000,
      streamingMs: 10_000,
    }),
    "2026-12-22T00:02:15.000Z",
  );

  // 2. 无明确 requestStartedAtMs 时，用 finishedAtMs - ttftMs - streamingMs 反推最后一步请求开始时刻
  assert.equal(
    resolvePromptCacheAnchorIso({
      turnStartedAtMs: turnStart,
      finishedAtMs: finished,
      ttftMs: 3_000,
      streamingMs: 27_000,
    }),
    "2026-12-22T00:02:30.000Z",
  );

  // 3. 反推时刻早于回合开始时钳制到 turnStartedAtMs
  assert.equal(
    resolvePromptCacheAnchorIso({
      turnStartedAtMs: turnStart,
      finishedAtMs: finished,
      ttftMs: 120_000,
      streamingMs: 120_000,
    }),
    "2026-12-22T00:00:00.000Z",
  );

  // 4. 没有任何耗时信息时回落到回合开始时刻，而不是结束时刻
  assert.equal(
    resolvePromptCacheAnchorIso({
      turnStartedAtMs: turnStart,
      finishedAtMs: finished,
    }),
    "2026-12-22T00:00:00.000Z",
  );
});
