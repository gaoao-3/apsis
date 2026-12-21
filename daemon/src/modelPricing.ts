/**
 * 全网主流大模型官方 API 计价表（USD / 1M Tokens），含 Prompt 缓存读/写单价。
 *
 * 用于在用量统计中按模型真实单价核算：
 * - 新输入（uncached input）
 * - 缓存读（cache read / cached input）
 * - 缓存写（cache creation / write，Anthropic 5m TTL 按 1.25×，隐式缓存厂商按 1×）
 * - 输出与思考（output + thinking/reasoning）
 * - 缓存直省金额（(inputRate - cacheReadRate) × cachedTokens / 1M）
 */

export interface ModelPricing {
  readonly family: string;
  readonly inputPerMillion: number;
  readonly cacheReadPerMillion: number;
  readonly cacheWritePerMillion: number;
  readonly outputPerMillion: number;
}

export interface MessageCostInput {
  readonly modelId: string | null | undefined;
  readonly provider?: string | null;
  readonly engine?: string | null;
  readonly inputTokens: number;
  readonly cachedTokens: number;
  readonly cacheWriteTokens: number;
  readonly outputTokens: number;
  readonly reportedCostUsd?: number;
}

export interface MessageCostBreakdown {
  readonly pricing: ModelPricing | null;
  readonly pricingKnown: boolean;
  readonly isSubscription: boolean;
  /** 实际纳入统计的真实模型等价消耗（上游有账单则优先采用，否则按官方单价估算）。 */
  readonly effectiveCostUsd: number;
  /** 订阅渠道（如 Antigravity）对应的等价消耗价值。 */
  readonly subscriptionCostUsd: number;
  /** 非订阅（按量 API）渠道的实际/估算费用。 */
  readonly apiPaidCostUsd: number;
  readonly inputCostUsd: number;
  readonly cacheReadCostUsd: number;
  readonly cacheWriteCostUsd: number;
  readonly outputCostUsd: number;
  /** 相比全额输入单价，Prompt 缓存直省的美元金额。 */
  readonly cacheSavedUsd: number;
}

interface PricingRule {
  readonly match: (normalizedId: string) => boolean;
  readonly pricing: ModelPricing;
}

const M = 1_000_000;

function p(
  family: string,
  inputPerMillion: number,
  cacheReadPerMillion: number,
  cacheWritePerMillion: number,
  outputPerMillion: number,
): ModelPricing {
  return {
    family,
    inputPerMillion,
    cacheReadPerMillion,
    cacheWritePerMillion,
    outputPerMillion,
  };
}

/**
 * 归一化模型 ID：剥离 provider 前缀（如 `anthropic/`）、agy 档位后缀（`-high`/`-xhigh` 等）
 * 以及常见日期/预览后缀，并把小数点版本号统一成可匹配形态。
 */
export function normalizePricingModelKey(modelId: string | null | undefined): string {
  if (!modelId) return "";
  const raw = modelId.trim().toLowerCase();
  if (!raw) return "";
  const slashIdx = raw.lastIndexOf("/");
  let bare = slashIdx >= 0 ? raw.slice(slashIdx + 1) : raw;
  // 去掉 ":free" / "@2025..." 这类网关后缀
  bare = bare.replace(/[:@].*$/, "");
  if (!bare.startsWith("gpt-oss-")) {
    // 保护 qwen*-max / mistral-*-max 等模型名本体里的 -max，仅剥离非 Qwen 模型的 -max 思考档位后缀
    bare = bare.startsWith("qwen")
      ? bare.replace(/-(?:off|minimal|low|medium|high|xhigh|thinking|preview|latest|exp)$/i, "")
      : bare.replace(/-(?:off|minimal|low|medium|high|xhigh|max|thinking|preview|latest|exp)$/i, "");
  }
  // 去掉 8 位日期快照后缀（如 -20250514、-2025-04-14）
  bare = bare.replace(/-(?:20\d{2}-?\d{2}-?\d{2})$/, "");
  return bare;
}

const PRICING_RULES: readonly PricingRule[] = [
  // =========================================================================
  // Anthropic Claude (Explicit Prompt Caching: 0.1x/0.05x Read, 1.25x 5m Write)
  // =========================================================================
  {
    match: (k) => k.startsWith("claude-fable-5") || k.startsWith("claude-5-fable"),
    pricing: p("Claude Fable 5", 8.0, 0.2, 10.0, 40.0),
  },
  {
    match: (k) => k.startsWith("claude-opus-5") || k.startsWith("claude-5-opus"),
    pricing: p("Claude Opus 5.5", 4.0, 0.2, 5.0, 20.0),
  },
  {
    match: (k) => k.startsWith("claude-sonnet-5") || k.startsWith("claude-5-sonnet"),
    pricing: p("Claude Sonnet 5.5", 2.0, 0.1, 2.5, 10.0),
  },
  {
    match: (k) => k.startsWith("claude-haiku-5") || k.startsWith("claude-5-haiku"),
    pricing: p("Claude Haiku 5.5", 0.1, 0.01, 0.125, 0.5),
  },
  {
    match: (k) => /claude-opus-4[.-][56789]|claude-4[.-][56789]-opus/.test(k),
    pricing: p("Claude Opus 4.6", 5.0, 0.5, 6.25, 25.0),
  },
  {
    match: (k) => /claude-opus-4|claude-4-opus|claude-3-opus/.test(k),
    pricing: p("Claude Opus 4", 15.0, 1.5, 18.75, 75.0),
  },
  {
    match: (k) => /claude-sonnet-4|claude-4[.-]?\d?-sonnet|claude-3[.-][57]-sonnet/.test(k),
    pricing: p("Claude Sonnet 4.5", 3.0, 0.3, 3.75, 15.0),
  },
  {
    match: (k) => /claude-haiku-4|claude-4[.-]?\d?-haiku/.test(k),
    pricing: p("Claude Haiku 4.5", 1.0, 0.1, 1.25, 5.0),
  },
  {
    match: (k) => /claude-3[.-]5-haiku/.test(k),
    pricing: p("Claude Haiku 3.5", 0.8, 0.08, 1.0, 4.0),
  },
  {
    match: (k) => k.startsWith("claude-3-haiku"),
    pricing: p("Claude Haiku 3", 0.25, 0.03, 0.3, 1.25),
  },
  {
    match: (k) => k.startsWith("claude-"),
    pricing: p("Claude", 3.0, 0.3, 3.75, 15.0),
  },

  // =========================================================================
  // Google Gemini (Implicit Caching: 95% off on 4+, 90% off on 2.5/3.x, no write surcharge)
  // =========================================================================
  {
    match: (k) =>
      k.startsWith("gemini-4-argon") ||
      k.startsWith("gemini-4-carbon") ||
      k === "gemini-pro-orchestrator" ||
      k === "gemini-pro-orchestrator-argon" ||
      k === "gemini-pro-orchestrator-g1-pro",
    pricing: p("Gemini 4 Carbon", 4.0, 0.2, 4.0, 20.0),
  },
  {
    match: (k) => k.startsWith("gemini-4-neon") || k === "gemini-pro-orchestrator-neon",
    pricing: p("Gemini 4 Neon", 3.0, 0.15, 3.0, 15.0),
  },
  {
    match: (k) => k.startsWith("gemini-4-hydrogen"),
    pricing: p("Gemini 4 Hydrogen", 1.5, 0.075, 1.5, 7.5),
  },
  {
    match: (k) => k.startsWith("gemini-helium") || k.startsWith("gemini-4-helium"),
    pricing: p("Gemini Helium", 1.5, 0.075, 1.5, 7.5),
  },
  {
    match: (k) => k.startsWith("gemini-4"),
    pricing: p("Gemini 4", 3.0, 0.15, 3.0, 15.0),
  },
  {
    match: (k) => /gemini-3[.-]1-flash-lite/.test(k),
    pricing: p("Gemini 3.1 Flash-Lite", 0.25, 0.025, 0.25, 1.5),
  },
  {
    match: (k) =>
      /gemini-3[.-][5678]-flash/.test(k) || k.startsWith("gemini-flash-worker"),
    pricing: p("Gemini 3.8 Flash", 0.75, 0.075, 0.75, 3.75),
  },
  {
    match: (k) => k.startsWith("gemini-3-flash"),
    pricing: p("Gemini 3 Flash", 0.5, 0.05, 0.5, 3.0),
  },
  {
    match: (k) => k.startsWith("gemini-3") || k.startsWith("gemini-pro-orchestrator"),
    pricing: p("Gemini 3 Pro", 2.0, 0.2, 2.0, 12.0),
  },
  {
    match: (k) => k.startsWith("gemini-2.5-pro") || k.startsWith("gemini-2-5-pro"),
    pricing: p("Gemini 2.5 Pro", 1.25, 0.125, 1.25, 10.0),
  },
  {
    match: (k) => /gemini-2[.-]5-flash-lite/.test(k),
    pricing: p("Gemini 2.5 Flash-Lite", 0.1, 0.01, 0.1, 0.4),
  },
  {
    match: (k) => k.startsWith("gemini-2.5-flash") || k.startsWith("gemini-2-5-flash"),
    pricing: p("Gemini 2.5 Flash", 0.3, 0.03, 0.3, 2.5),
  },
  {
    match: (k) => k.startsWith("gemini-2.0-flash") || k.startsWith("gemini-2-0-flash"),
    pricing: p("Gemini 2.0 Flash", 0.1, 0.025, 0.1, 0.4),
  },
  {
    match: (k) => k.startsWith("gemini-1.5-pro"),
    pricing: p("Gemini 1.5 Pro", 1.25, 0.3125, 1.25, 5.0),
  },
  {
    match: (k) => k.startsWith("gemini-1.5-flash"),
    pricing: p("Gemini 1.5 Flash", 0.075, 0.01875, 0.075, 0.3),
  },
  {
    match: (k) => k.startsWith("gemini-"),
    pricing: p("Gemini", 1.25, 0.125, 1.25, 10.0),
  },

  // =========================================================================
  // OpenAI (Automatic Prompt Caching: 90% off on GPT-5+, 75% off on 4.1/o3/o4, 50% off on 4o)
  // =========================================================================
  {
    match: (k) => k.startsWith("gpt-5.4-mini"),
    pricing: p("GPT-5.4 Mini", 0.75, 0.075, 0.75, 4.5),
  },
  {
    match: (k) => k.startsWith("gpt-5.4-nano"),
    pricing: p("GPT-5.4 Nano", 0.2, 0.02, 0.2, 1.25),
  },
  {
    match: (k) => k.startsWith("gpt-5.4"),
    pricing: p("GPT-5.4", 2.5, 0.25, 2.5, 15.0),
  },
  {
    match: (k) => k.startsWith("gpt-5.2-pro") || k.startsWith("gpt-5-pro"),
    pricing: p("GPT-5 Pro", 21.0, 21.0, 21.0, 168.0),
  },
  {
    match: (k) => k.startsWith("gpt-5.3") || k.startsWith("gpt-5.2"),
    pricing: p("GPT-5.3 / Codex", 1.75, 0.175, 1.75, 14.0),
  },
  {
    match: (k) => k.startsWith("gpt-5-mini") || k.startsWith("gpt-5.1-mini"),
    pricing: p("GPT-5 Mini", 0.25, 0.025, 0.25, 2.0),
  },
  {
    match: (k) => k.startsWith("gpt-5-nano"),
    pricing: p("GPT-5 Nano", 0.05, 0.005, 0.05, 0.4),
  },
  {
    match: (k) => k.startsWith("gpt-5"),
    pricing: p("GPT-5", 1.25, 0.125, 1.25, 10.0),
  },
  {
    match: (k) => k.startsWith("gpt-4.1-nano"),
    pricing: p("GPT-4.1 Nano", 0.1, 0.025, 0.1, 0.4),
  },
  {
    match: (k) => k.startsWith("gpt-4.1-mini"),
    pricing: p("GPT-4.1 Mini", 0.4, 0.1, 0.4, 1.6),
  },
  {
    match: (k) => k.startsWith("gpt-4.1"),
    pricing: p("GPT-4.1", 2.0, 0.5, 2.0, 8.0),
  },
  {
    match: (k) => k.startsWith("gpt-4o-mini"),
    pricing: p("GPT-4o Mini", 0.15, 0.075, 0.15, 0.6),
  },
  {
    match: (k) => k.startsWith("gpt-4o"),
    pricing: p("GPT-4o", 2.5, 1.25, 2.5, 10.0),
  },
  {
    match: (k) => k.startsWith("o3-pro"),
    pricing: p("o3-pro", 20.0, 20.0, 20.0, 80.0),
  },
  {
    match: (k) => k === "o3" || k.startsWith("o3-20"),
    pricing: p("o3", 2.0, 0.5, 2.0, 8.0),
  },
  {
    match: (k) => k.startsWith("o4-mini") || k.startsWith("o3-mini"),
    pricing: p("o4-mini", 1.1, 0.275, 1.1, 4.4),
  },
  {
    match: (k) => k === "o1" || k.startsWith("o1-20"),
    pricing: p("o1", 15.0, 7.5, 15.0, 60.0),
  },
  {
    match: (k) => k.startsWith("gpt-oss-120b"),
    pricing: p("gpt-oss-120b", 0.15, 0.0375, 0.15, 0.6),
  },
  {
    match: (k) => k.startsWith("gpt-oss-20b"),
    pricing: p("gpt-oss-20b", 0.05, 0.0125, 0.05, 0.2),
  },

  // =========================================================================
  // DeepSeek (Server-side Context Caching: ~98% off on V4, ~75% off on V3/R1)
  // =========================================================================
  {
    match: (k) => k.includes("deepseek-v4-pro") || k.includes("deepseek-v4.1-pro"),
    pricing: p("DeepSeek V4 Pro", 1.32, 0.044, 1.32, 3.96),
  },
  {
    match: (k) =>
      /deepseek-v4(?:[.-]\d+)?-flash|deepseek-flash/.test(k),
    pricing: p("DeepSeek V4.1 Flash", 0.3, 0.006, 0.3, 1.2),
  },
  {
    match: (k) => k.includes("deepseek-r1") || k.includes("deepseek-reasoner"),
    pricing: p("DeepSeek R1", 0.55, 0.14, 0.55, 2.19),
  },
  {
    match: (k) => k.includes("deepseek-v3") || k.includes("deepseek-chat") || k.includes("deepseek-coder"),
    pricing: p("DeepSeek V3", 0.27, 0.07, 0.27, 1.1),
  },
  {
    match: (k) => k.includes("deepseek"),
    pricing: p("DeepSeek", 0.27, 0.07, 0.27, 1.1),
  },

  // =========================================================================
  // xAI Grok
  // =========================================================================
  {
    match: (k) => /grok-4[.-][6789]/.test(k),
    pricing: p("Grok 4.7", 2.0, 0.5, 2.0, 6.0),
  },
  {
    match: (k) => k.startsWith("grok-4") || k.startsWith("grok-code"),
    pricing: p("Grok 4", 1.25, 0.2, 1.25, 2.5),
  },
  {
    match: (k) => k.startsWith("grok-3-mini"),
    pricing: p("Grok 3 Mini", 0.3, 0.075, 0.3, 0.5),
  },
  {
    match: (k) => k.startsWith("grok-3") || k.startsWith("grok-"),
    pricing: p("Grok 3", 3.0, 0.75, 3.0, 15.0),
  },

  // =========================================================================
  // Alibaba Qwen
  // =========================================================================
  {
    match: (k) => /qwen-?4-max/.test(k),
    pricing: p("Qwen 4 Max", 1.5, 0.15, 1.5, 4.5),
  },
  {
    match: (k) => /qwen3[.-]8-flash|qwen-?3-flash/.test(k),
    pricing: p("Qwen 3.8 Flash", 0.15, 0.016, 0.15, 0.47),
  },
  {
    match: (k) => /qwen3[.-]8-max|qwen-?3-max|qwen-max/.test(k),
    pricing: p("Qwen Max", 2.0, 0.25, 2.0, 6.0),
  },
  {
    match: (k) => /qwen-?3-coder|qwen3-235b|qwen-plus/.test(k),
    pricing: p("Qwen3 Coder/Plus", 0.4, 0.08, 0.4, 1.6),
  },
  {
    match: (k) => k.startsWith("qwq") || k.startsWith("qwen-turbo") || k.startsWith("qwen"),
    pricing: p("Qwen", 0.2, 0.05, 0.2, 0.6),
  },

  // =========================================================================
  // Zhipu GLM
  // =========================================================================
  {
    match: (k) => /glm-5(?:[.-]\d+)?-flashx/.test(k),
    pricing: p("GLM-5.3 FlashX", 0.37, 0.075, 0.37, 1.25),
  },
  {
    match: (k) => /glm-5(?:[.-]\d+)?-flash/.test(k),
    pricing: p("GLM-5.3 Flash", 0.15, 0.03, 0.15, 0.5),
  },
  {
    match: (k) => k.startsWith("glm-5"),
    pricing: p("GLM-5", 1.4, 0.26, 1.4, 4.4),
  },
  {
    match: (k) => /glm-4[.-][567]-flash/.test(k),
    pricing: p("GLM-4 Flash", 0.0, 0.0, 0.0, 0.0),
  },
  {
    match: (k) => /glm-4[.-][567]-air/.test(k),
    pricing: p("GLM-4.5 Air", 0.2, 0.03, 0.2, 1.1),
  },
  {
    match: (k) => /glm-4[.-][567]|glm-4-plus/.test(k),
    pricing: p("GLM-4.7", 0.6, 0.11, 0.6, 2.2),
  },
  {
    match: (k) => k.startsWith("glm-"),
    pricing: p("GLM", 0.6, 0.11, 0.6, 2.2),
  },

  // =========================================================================
  // Moonshot Kimi
  // =========================================================================
  {
    match: (k) => /kimi-k2[.-]6/.test(k),
    pricing: p("Kimi K2.6", 0.8, 0.16, 0.8, 3.4),
  },
  {
    match: (k) => k.startsWith("kimi-k2") || k.startsWith("kimi-") || k.startsWith("moonshot-"),
    pricing: p("Kimi K2.5", 0.6, 0.1, 0.6, 3.0),
  },

  // =========================================================================
  // MiniMax
  // =========================================================================
  {
    match: (k) => k.startsWith("minimax-m4"),
    pricing: p("MiniMax M4", 0.8, 0.05, 0.8, 3.1),
  },
  {
    match: (k) => k.startsWith("minimax-"),
    pricing: p("MiniMax M3/M2", 0.3, 0.06, 0.3, 1.2),
  },

  // =========================================================================
  // Mistral & Meta Llama
  // =========================================================================
  {
    match: (k) => k.startsWith("mistral-large"),
    pricing: p("Mistral Large", 2.0, 0.5, 2.0, 6.0),
  },
  {
    match: (k) => k.startsWith("codestral") || k.startsWith("devstral") || k.startsWith("mistral-"),
    pricing: p("Codestral", 0.3, 0.075, 0.3, 0.9),
  },
  {
    match: (k) => k.includes("llama-4-maverick"),
    pricing: p("Llama 4 Maverick", 0.2, 0.05, 0.2, 0.6),
  },
  {
    match: (k) => k.includes("llama-4-scout") || k.includes("llama-3"),
    pricing: p("Llama", 0.1, 0.025, 0.1, 0.3),
  },
];

export function resolveModelPricing(modelId: string | null | undefined): ModelPricing | null {
  const key = normalizePricingModelKey(modelId);
  if (!key) return null;
  for (const rule of PRICING_RULES) {
    if (rule.match(key)) return rule.pricing;
  }
  return null;
}

export function isSubscriptionChannel(
  provider?: string | null,
  engine?: string | null,
): boolean {
  const eng = (engine ?? "").trim().toLowerCase();
  const prov = (provider ?? "").trim().toLowerCase();
  return eng === "agy" || prov === "agy" || prov === "antigravity";
}

export function computeMessageCostBreakdown(input: MessageCostInput): MessageCostBreakdown {
  const pricing = resolveModelPricing(input.modelId);
  const sub = isSubscriptionChannel(input.provider, input.engine);
  const inTok = Math.max(0, input.inputTokens);
  const caTok = Math.max(0, input.cachedTokens);
  const cwTok = Math.max(0, input.cacheWriteTokens);
  const outTok = Math.max(0, input.outputTokens);
  const reported = typeof input.reportedCostUsd === "number" && Number.isFinite(input.reportedCostUsd) && input.reportedCostUsd > 0
    ? input.reportedCostUsd
    : 0;

  if (!pricing) {
    return {
      pricing: null,
      pricingKnown: false,
      isSubscription: sub,
      effectiveCostUsd: reported,
      subscriptionCostUsd: sub ? reported : 0,
      apiPaidCostUsd: sub ? 0 : reported,
      inputCostUsd: 0,
      cacheReadCostUsd: 0,
      cacheWriteCostUsd: 0,
      outputCostUsd: 0,
      cacheSavedUsd: 0,
    };
  }

  const inputCostUsd = (inTok / M) * pricing.inputPerMillion;
  const cacheReadCostUsd = (caTok / M) * pricing.cacheReadPerMillion;
  const cacheWriteCostUsd = (cwTok / M) * pricing.cacheWritePerMillion;
  const outputCostUsd = (outTok / M) * pricing.outputPerMillion;
  const estimatedTotal = inputCostUsd + cacheReadCostUsd + cacheWriteCostUsd + outputCostUsd;

  // 若上游按量 API 返回了真实账单费用则优先以账单为准，同时按比例校准四项分摊；
  // 订阅渠道（reported 通常为 0）直接使用按官方单价折算的真实模型消耗。
  let finalInputCost = inputCostUsd;
  let finalCacheReadCost = cacheReadCostUsd;
  let finalCacheWriteCost = cacheWriteCostUsd;
  let finalOutputCost = outputCostUsd;
  let effectiveCostUsd = estimatedTotal;

  if (reported > 0 && !sub) {
    effectiveCostUsd = reported;
    if (estimatedTotal > 0) {
      const scale = reported / estimatedTotal;
      finalInputCost *= scale;
      finalCacheReadCost *= scale;
      finalCacheWriteCost *= scale;
      finalOutputCost *= scale;
    }
  }

  const cacheSavedUsd = Math.max(
    0,
    (caTok / M) * Math.max(0, pricing.inputPerMillion - pricing.cacheReadPerMillion),
  );

  return {
    pricing,
    pricingKnown: true,
    isSubscription: sub,
    effectiveCostUsd,
    subscriptionCostUsd: sub ? effectiveCostUsd : 0,
    apiPaidCostUsd: sub ? 0 : effectiveCostUsd,
    inputCostUsd: finalInputCost,
    cacheReadCostUsd: finalCacheReadCost,
    cacheWriteCostUsd: finalCacheWriteCost,
    outputCostUsd: finalOutputCost,
    cacheSavedUsd,
  };
}
