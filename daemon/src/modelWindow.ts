/**
 * 统一的模型实际上下文容量解析器（4 级优先级）：
 * 1. 引擎实际有效容量（Antigravity 本地 gen_metadata.maxContextTokens，如 Gemini 4 = 512K、Claude 5.5 = 840K；
 *    或 Pi get_state.model.contextWindow）
 * 2. 跨会话已记忆的同 (engine, modelId) 实测有效容量
 * 3. 模型目录声明值（Pi catalog）或引擎+模型族实际有效容量表
 * 4. 理论容量 / 兜底保护：绝不把超过兜底窗口的未知模型强行按 128K 截断成 100%
 */

export type ContextWindowSource = "runtime" | "catalog" | "inferred" | "unknown";

export interface ResolvedContextWindow {
  readonly contextWindow: number;
  readonly source: ContextWindowSource;
}

const runtimeWindowCache = new Map<string, number>();

function normalizeModelKey(modelId: string): string {
  const raw = modelId.trim().toLowerCase();
  const slashIdx = raw.lastIndexOf("/");
  const bare = slashIdx >= 0 ? raw.slice(slashIdx + 1) : raw;
  // 去掉 agy 档位后缀（-low/-medium/-high/-xhigh/-max），保留本体如 gpt-oss-120b-medium
  if (bare.startsWith("gpt-oss-")) return bare;
  return bare.replace(/-(?:off|minimal|low|medium|high|xhigh|max)$/i, "");
}

function cacheKey(engine: string | null | undefined, modelId: string): string {
  const eng = (engine ?? "").trim().toLowerCase();
  return `${eng}:${normalizeModelKey(modelId)}`;
}

/** 记录从真实引擎运行期观测到的模型实际有效上下文上限，按 (engine, modelId) 隔离缓存。 */
export function rememberRuntimeContextWindow(
  modelId: string | null | undefined,
  contextWindow: number | null | undefined,
  engine?: string | null,
): void {
  if (!modelId || typeof contextWindow !== "number" || !Number.isFinite(contextWindow) || contextWindow <= 0) {
    return;
  }
  const key = cacheKey(engine, modelId);
  if (!key.endsWith(":")) {
    runtimeWindowCache.set(key, Math.round(contextWindow));
  }
}

export function getRememberedRuntimeContextWindow(
  modelId: string | null | undefined,
  engine?: string | null,
): number {
  if (!modelId) return 0;
  return (
    runtimeWindowCache.get(cacheKey(engine, modelId)) ??
    runtimeWindowCache.get(cacheKey("", modelId)) ??
    0
  );
}

/** 仅供测试重置内存缓存。 */
export function clearRuntimeContextWindowCacheForTest(): void {
  runtimeWindowCache.clear();
}

/**
 * 依据引擎与模型 ID 推断已知的实际有效上下文容量（返回 0 表示未知，不盲猜）。
 *
 * 实测发现 Antigravity 规划器在 `gen_metadata.maxContextTokens` 执行的有效压缩上限低于理论 1M：
 * - Antigravity Gemini 4 (Neon / Carbon / Hydrogen / Orchestrator)：512,000 (512K)
 * - Antigravity Claude 5.5 (Opus / Sonnet)：840,000 (840K)
 * 而直连 API（Pi）侧保留各模型厂商公开上限。
 */
export function inferKnownModelContextWindow(
  modelId: string | null | undefined,
  engine?: string | null,
): number {
  if (!modelId) return 0;
  const key = normalizeModelKey(modelId);
  if (!key) return 0;
  const isAgy = (engine ?? "").trim().toLowerCase() === "agy";

  // Gemini 3.8 Flash 在 Antigravity 下实测 maxContextTokens = 256,000
  if (isAgy && key.startsWith("gemini-3.8")) {
    return 256_000;
  }

  // Gemini 2.5 / 3 / 4 & Orchestrator
  if (
    key.startsWith("gemini-4") ||
    key.startsWith("gemini-helium") ||
    key.startsWith("gemini-3") ||
    key.startsWith("gemini-2.5") ||
    key.startsWith("gemini-2.0") ||
    key.startsWith("gemini-pro-orchestrator") ||
    key.startsWith("gemini-1.5-pro") ||
    key.startsWith("gemini-1.5-flash")
  ) {
    return isAgy ? 512_000 : 1_048_576;
  }

  // Claude 5.x：Antigravity 实测 maxContextTokens = 840,000；直连 1M
  if (
    key.startsWith("claude-opus-5") ||
    key.startsWith("claude-sonnet-5") ||
    key.startsWith("claude-haiku-5")
  ) {
    return isAgy ? 840_000 : 1_000_000;
  }

  // 显式标注 1m 的 Claude
  if (key.startsWith("claude-") && /(?:^|[-_])1m(?:$|[-_])/.test(key)) {
    return 1_000_000;
  }

  // Claude 3.x / 4.x 系列：Antigravity 实测 160,000 (200K×80%)；直连 200,000
  if (key.startsWith("claude-")) {
    return isAgy ? 160_000 : 200_000;
  }

  // OpenAI GPT-5 / GPT-4.1 / o3 / o4 / GPT-4o / gpt-oss
  if (key.startsWith("gpt-4.1")) return 1_047_576;
  if (key.startsWith("gpt-5")) return 400_000;
  if (/^o[134](?:-|$)/.test(key)) return 200_000;
  if (key.startsWith("gpt-oss")) return isAgy ? 80_000 : 128_000;
  if (key.startsWith("gpt-4o")) return 128_000;

  // DeepSeek / Qwen / Kimi / GLM 常见公开容量
  if (key.startsWith("deepseek-")) return 128_000;
  if (key.startsWith("kimi-k2")) return 256_000;
  if (key.startsWith("qwen3") || key.startsWith("qwen-3")) return 262_144;
  if (key.startsWith("glm-4.5") || key.startsWith("glm-4.6") || key.startsWith("glm-5")) return 128_000;

  return 0;
}

export interface ResolveContextWindowInput {
  readonly modelId?: string | null;
  readonly engine?: "pi" | "agy" | string | null;
  /** 引擎实际有效上限（如 agy gen_metadata.maxContextTokens 或 Pi get_state.model.contextWindow）。 */
  readonly effectiveWindow?: number | null;
  /** 协议上报的理论窗口（如 ACP usage_update.size = 1,048,576）。 */
  readonly runtimeWindow?: number | null;
  /** 从 Pi 模型目录读取到的声明容量。 */
  readonly catalogWindow?: number | null;
  /** 历史库中已持久化的容量。 */
  readonly persistedWindow?: number | null;
  /** 当前已用 token 数，用于在未知容量时避免假性 100%。 */
  readonly usedTokens?: number;
}

export function resolveEffectiveContextWindow(input: ResolveContextWindowInput): ResolvedContextWindow {
  const effective = typeof input.effectiveWindow === "number" && input.effectiveWindow > 0
    ? Math.round(input.effectiveWindow)
    : 0;
  if (effective > 0) {
    rememberRuntimeContextWindow(input.modelId, effective, input.engine);
    return { contextWindow: effective, source: "runtime" };
  }

  const remembered = getRememberedRuntimeContextWindow(input.modelId, input.engine);
  if (remembered > 0) {
    return { contextWindow: remembered, source: "runtime" };
  }

  const catalog = typeof input.catalogWindow === "number" && input.catalogWindow > 0
    ? Math.round(input.catalogWindow)
    : 0;
  if (catalog > 0) {
    return { contextWindow: catalog, source: "catalog" };
  }

  const inferred = inferKnownModelContextWindow(input.modelId, input.engine);
  const runtime = typeof input.runtimeWindow === "number" && input.runtimeWindow > 0
    ? Math.round(input.runtimeWindow)
    : 0;

  // 对 Antigravity，若尚未读到本地 gen_metadata.maxContextTokens，但已知该模型在 agy 下的真实有效上限（如 512K / 840K）
  // 小于 ACP usage_update 报的理论 1M，则优先采用实际有效上限，避免 512K 满载时只显示 48%。
  const isAgy = (input.engine ?? "").trim().toLowerCase() === "agy";
  if (isAgy && inferred > 0 && (runtime === 0 || runtime > inferred)) {
    return { contextWindow: inferred, source: "inferred" };
  }

  if (runtime > 0) {
    rememberRuntimeContextWindow(input.modelId, runtime, input.engine);
    return { contextWindow: runtime, source: "runtime" };
  }

  if (inferred > 0) {
    return { contextWindow: inferred, source: "inferred" };
  }

  const persisted = typeof input.persistedWindow === "number" && input.persistedWindow > 0
    ? Math.round(input.persistedWindow)
    : 0;
  if (persisted > 0 && persisted !== 128_000) {
    return { contextWindow: persisted, source: "inferred" };
  }

  // agy 未选具体模型时默认 512K（Gemini 4 有效上限）；其它未知模型兜底 128K（且绝不小于已用 token）
  const fallback = isAgy ? 512_000 : 128_000;
  const used = Math.max(0, input.usedTokens ?? 0);
  if (used > fallback) {
    return { contextWindow: 0, source: "unknown" };
  }
  return { contextWindow: fallback, source: "unknown" };
}

/** 根据引擎和模型估算提示词缓存保鲜窗口（毫秒）。 */
export function defaultPromptCacheTtlMs(
  engine: string | null | undefined,
  modelId: string | null | undefined,
): number {
  const key = normalizeModelKey(modelId ?? "");
  if (key.startsWith("claude-") || key.startsWith("gemini-") || engine === "agy") {
    return 5 * 60_000;
  }
  return 5 * 60_000;
}

/**
 * 推导提示词缓存 TTL 的起算时间（ISO）：
 * 对齐 t3code ClaudeAdapterV2：缓存有效期从「请求发出时刻」开始计算，而非回复结束时刻，
 * 避免长回合（如 2~3 分钟）后倒计时偏乐观。
 *
 * 优先级：
 * 1. 明确记录的最后一次 LLM 请求开始时刻 `requestStartedAtMs`（如 Pi `message_start`）；
 * 2. 若有回合结束时刻 `finishedAtMs` 与最后一步耗时 `ttftMs + streamingMs`（如 Agy 本地遥测），
 *    反推最后一次请求发出时刻，并钳制在 `[turnStartedAtMs, finishedAtMs]` 内；
 * 3. 回落到 `turnStartedAtMs` 或 `finishedAtMs`。
 */
export function resolvePromptCacheAnchorIso(input: {
  readonly requestStartedAtMs?: number | null;
  readonly turnStartedAtMs?: number | null;
  readonly finishedAtMs?: number | null;
  readonly ttftMs?: number | null;
  readonly streamingMs?: number | null;
}): string {
  const finishedMs =
    typeof input.finishedAtMs === "number" &&
    Number.isFinite(input.finishedAtMs) &&
    input.finishedAtMs > 0
      ? input.finishedAtMs
      : Date.now();
  const turnStartMs =
    typeof input.turnStartedAtMs === "number" &&
    Number.isFinite(input.turnStartedAtMs) &&
    input.turnStartedAtMs > 0
      ? Math.min(input.turnStartedAtMs, finishedMs)
      : null;

  if (
    typeof input.requestStartedAtMs === "number" &&
    Number.isFinite(input.requestStartedAtMs) &&
    input.requestStartedAtMs > 0
  ) {
    return new Date(Math.min(input.requestStartedAtMs, finishedMs)).toISOString();
  }

  const ttft =
    typeof input.ttftMs === "number" && Number.isFinite(input.ttftMs) && input.ttftMs > 0
      ? input.ttftMs
      : 0;
  const streaming =
    typeof input.streamingMs === "number" &&
    Number.isFinite(input.streamingMs) &&
    input.streamingMs > 0
      ? input.streamingMs
      : 0;
  if (ttft + streaming > 0) {
    const inferred = finishedMs - (ttft + streaming);
    const clamped =
      turnStartMs !== null
        ? Math.max(turnStartMs, Math.min(finishedMs, inferred))
        : Math.min(finishedMs, inferred);
    return new Date(clamped).toISOString();
  }

  return new Date(turnStartMs ?? finishedMs).toISOString();
}
