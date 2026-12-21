import type { ModelDescriptor, SlashCommandDescriptor, ThinkingLevel } from "../types.ts";

/** Pi RPC `get_commands` 会漏掉 TUI 内置命令，显式补回 `/compact`（对齐 t3code）。 */
export const PI_COMPACT_SLASH_COMMAND: SlashCommandDescriptor = {
  name: "compact",
  description: "压缩当前上下文（支持在 /compact 后附加保留说明）",
  source: "builtin",
};

export interface PiCompactCommand {
  readonly customInstructions?: string;
}

/**
 * 解析 `/compact` 及其可选自定义压缩指令：
 * - `"/compact"` → `{}`
 * - `"/compact 保留 API 契约"` → `{ customInstructions: "保留 API 契约" }`
 * - `"/compactor"` 或普通文本 → `null`
 */
export function parsePiCompactCommand(text: string): PiCompactCommand | null {
  const trimmed = text.trim();
  if (trimmed === "/compact") return {};
  if (!trimmed.startsWith("/compact")) return null;
  const rest = trimmed.slice("/compact".length);
  if (rest.length === 0) return {};
  if (!/^\s/.test(rest)) return null;
  const customInstructions = rest.trim();
  return customInstructions.length === 0 ? {} : { customInstructions };
}

/** 将内置 `/compact` 置顶并去重合并进 Pi 发现的斜杠命令列表。 */
export function withPiBuiltinSlashCommands(
  commands: readonly SlashCommandDescriptor[],
): SlashCommandDescriptor[] {
  return [
    PI_COMPACT_SLASH_COMMAND,
    ...commands.filter((cmd) => cmd.name.trim().toLowerCase() !== "compact"),
  ];
}

export const PI_THINKING_LEVELS: readonly ThinkingLevel[] = [
  "off",
  "minimal",
  "low",
  "medium",
  "high",
  "xhigh",
  "max",
];

/**
 * 依据 Pi 模型元数据（`reasoning` + `thinkingLevelMap`）计算真实支持的思考档位（对齐 t3code）：
 * - `reasoning !== true` 返回空数组；
 * - `thinkingLevelMap[level] === null` 明确禁用该档位；
 * - `xhigh` / `max` 必须由 `thinkingLevelMap` 显式映射才允许暴露，避免 `set_thinking_level` 报错。
 */
export function resolveSupportedPiThinkingLevels(model: unknown): ThinkingLevel[] {
  if (typeof model !== "object" || model === null || Array.isArray(model)) return [];
  const rec = model as Record<string, unknown>;
  if (rec.reasoning !== true) return [];
  const rawMap = rec.thinkingLevelMap;
  const map =
    typeof rawMap === "object" && rawMap !== null && !Array.isArray(rawMap)
      ? (rawMap as Record<string, unknown>)
      : undefined;
  return PI_THINKING_LEVELS.filter((level) => {
    const mapped = map?.[level];
    if (mapped === null) return false;
    if (level === "xhigh" || level === "max") return mapped !== undefined;
    return true;
  });
}

/**
 * 将请求/历史思考档位就近钳制到目标模型支持的档位列表中：
 * 精确命中 → 优先向上找最近可用档位 → 否则向下找 → 兜底列表首项。
 */
export function clampPiThinkingLevel(
  requested: string | null | undefined,
  availableLevels: readonly ThinkingLevel[],
): ThinkingLevel | null {
  if (availableLevels.length === 0) return null;
  if (!requested) return availableLevels[0]!;
  const reqIdx = PI_THINKING_LEVELS.indexOf(requested as ThinkingLevel);
  if (reqIdx === -1) return availableLevels[0]!;
  if (availableLevels.includes(requested as ThinkingLevel)) {
    return requested as ThinkingLevel;
  }
  for (let i = reqIdx + 1; i < PI_THINKING_LEVELS.length; i += 1) {
    const candidate = PI_THINKING_LEVELS[i]!;
    if (availableLevels.includes(candidate)) return candidate;
  }
  for (let i = reqIdx - 1; i >= 0; i -= 1) {
    const candidate = PI_THINKING_LEVELS[i]!;
    if (availableLevels.includes(candidate)) return candidate;
  }
  return availableLevels[0]!;
}

/**
 * 合并 Pi RPC `get_available_thinking_levels` 与模型级 `thinkingLevelMap` 约束。
 */
export function filterPiThinkingLevels(
  rpcLevels: readonly string[] | null | undefined,
  modelMeta: unknown,
): ThinkingLevel[] {
  const validSet = new Set<string>(PI_THINKING_LEVELS);
  const normalizedRpc = Array.isArray(rpcLevels)
    ? rpcLevels.filter((lv): lv is ThinkingLevel => validSet.has(lv))
    : [];

  if (typeof modelMeta === "object" && modelMeta !== null && !Array.isArray(modelMeta)) {
    const rec = modelMeta as Record<string, unknown>;
    if (rec.reasoning === false) {
      return ["off"];
    }
    const supported = resolveSupportedPiThinkingLevels(modelMeta);
    if (supported.length > 0) {
      if (normalizedRpc.length === 0) return supported;
      const intersected = normalizedRpc.filter((lv) => supported.includes(lv));
      return intersected.length > 0 ? intersected : supported;
    }
  }

  if (normalizedRpc.length > 0) return normalizedRpc;
  return ["off", "minimal", "low", "medium", "high"];
}

/**
 * 提取 Pi `clear_queue` 返回的未读排队消息文本（同时覆盖 steering 与 followUp）。
 */
export function extractClearedQueueTexts(data: unknown): string[] {
  if (typeof data !== "object" || data === null || Array.isArray(data)) return [];
  const rec = data as Record<string, unknown>;
  return ["steering", "followUp"].flatMap((key) => {
    const items = rec[key];
    return Array.isArray(items)
      ? items.filter((item): item is string => typeof item === "string")
      : [];
  });
}

/** Pi 1.4.0+ 在压缩期间拒绝任何 prompt 的固定错误文案（对齐 t3code）。 */
export function isPiCompactingPromptRejection(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err ?? "");
  return /cannot submit a prompt while compaction is in progress/i.test(msg);
}

export interface PiSessionStatsSnapshot {
  readonly contextTokens: number;
  readonly contextWindow: number;
  readonly totalInputTokens?: number;
  readonly totalCachedTokens?: number;
  readonly totalOutputTokens?: number;
}

/**
 * 解析 Pi RPC `get_session_stats` 返回的权威上下文占用与窗口（对齐 t3code）：
 * - 仅在 `contextUsage.{tokens, contextWindow}` 合法且窗口 > 0 时返回；
 * - 旧版 Pi 不支持或缺失字段时返回 null，调用方保持现有统计不动。
 */
export function parsePiSessionStats(stats: unknown): PiSessionStatsSnapshot | null {
  if (typeof stats !== "object" || stats === null || Array.isArray(stats)) return null;
  const rec = stats as Record<string, unknown>;
  const ctx =
    typeof rec.contextUsage === "object" && rec.contextUsage !== null && !Array.isArray(rec.contextUsage)
      ? (rec.contextUsage as Record<string, unknown>)
      : null;
  if (!ctx) return null;
  const contextWindow =
    typeof ctx.contextWindow === "number" && Number.isFinite(ctx.contextWindow) && ctx.contextWindow > 0
      ? Math.round(ctx.contextWindow)
      : 0;
  const contextTokens =
    typeof ctx.tokens === "number" && Number.isFinite(ctx.tokens) && ctx.tokens >= 0
      ? Math.round(ctx.tokens)
      : -1;
  if (contextWindow <= 0 || contextTokens < 0) return null;

  const totals =
    typeof rec.tokens === "object" && rec.tokens !== null && !Array.isArray(rec.tokens)
      ? (rec.tokens as Record<string, unknown>)
      : null;
  const asNonNegInt = (v: unknown): number | undefined =>
    typeof v === "number" && Number.isFinite(v) && v >= 0 ? Math.round(v) : undefined;

  const totalInputTokens = asNonNegInt(totals?.input);
  const totalCachedTokens = asNonNegInt(totals?.cacheRead);
  const totalOutputTokens = asNonNegInt(totals?.output);
  return {
    contextTokens,
    contextWindow,
    ...(totalInputTokens !== undefined ? { totalInputTokens } : {}),
    ...(totalCachedTokens !== undefined ? { totalCachedTokens } : {}),
    ...(totalOutputTokens !== undefined ? { totalOutputTokens } : {}),
  };
}

/**
 * 脱敏一次性后台 Pi 请求的错误信息（对齐 t3code textGeneration.ts）：
 * Pi 的 `errorMessage` 可能是模型提供商原始响应体，可能回显 API Key / 凭据，
 * 因此只保留开头的 HTTP 状态码（4xx/5xx），绝不透出原文。
 */
export function sanitizePiOneShotError(errorMessage: unknown): string {
  const raw = typeof errorMessage === "string" ? errorMessage.trim() : "";
  const status = raw.match(/^([45]\d\d)\b/)?.[1];
  return status ? `Pi 标题生成失败（HTTP ${status}）` : "Pi 标题生成失败：模型服务返回错误";
}

/**
 * 从模型目录里解析上下文窗口。
 *
 * 匹配顺序：provider + id 精确 → 仅 id → 后缀（provider 可能给 id 加前缀）→ 名称。
 * 返回 0 表示未命中，调用方必须自行决定回退值——绝不能把「未知」当成 128k，
 * 否则 UI 会把 21.8% 的占用画成 100%。
 */
export function resolveContextWindow(
  models: readonly ModelDescriptor[],
  provider: string | null | undefined,
  modelId: string | null | undefined,
): number {
  if (!modelId) return 0;

  const exact = models.find((m) => m.provider === provider && m.id === modelId);
  if (exact) return exact.contextWindow;

  const byId = models.find((m) => m.id === modelId);
  if (byId) return byId.contextWindow;

  const bySuffix = models.find(
    (m) => modelId.endsWith(`/${m.id}`) || m.id.endsWith(`/${modelId}`),
  );
  if (bySuffix) return bySuffix.contextWindow;

  const byName = models.find((m) => m.name === modelId);
  return byName?.contextWindow ?? 0;
}

/**
 * 把「用户/历史会话里存的模型 id」规范化成 pi 能识别的完整 id。
 *
 * 背景：magpie 这类聚合 provider 的模型 id 自带分组前缀（`antigravity/claude-sonnet-4-6`），
 * pi 的 `set_model` 要求原样传回；一旦调用方把前缀剥掉（`magpie/claude-sonnet-4-6`），
 * pi 就直接抛 `Model not found`。这里统一在 daemon 侧兜底，手机端/旧会话数据不用改。
 *
 * 匹配顺序：provider+id 精确 → 同 provider 下唯一后缀 → 全局唯一 id → 全局唯一后缀。
 * 命中多个候选时返回 null（宁可报错也不要乱选），调用方负责给出可读的错误信息。
 */
export function resolveModelRef(
  models: readonly ModelDescriptor[],
  provider: string | null | undefined,
  modelId: string | null | undefined,
): ModelDescriptor | null {
  if (!modelId) return null;

  if (provider) {
    const exact = models.find((m) => m.provider === provider && m.id === modelId);
    if (exact) return exact;

    const suffix = models.filter(
      (m) => m.provider === provider && m.id.endsWith(`/${modelId}`),
    );
    if (suffix.length === 1) return suffix[0]!;
  }

  const byId = models.filter((m) => m.id === modelId);
  if (byId.length === 1 && (!provider || byId[0]!.provider === provider)) return byId[0]!;

  const bySuffix = models.filter((m) => m.id.endsWith(`/${modelId}`));
  if (bySuffix.length === 1) return bySuffix[0]!;

  return null;
}

/**
 * 「找不到模型」时给出候选提示，避免手机端只弹一句干巴巴的 Model not found。
 */
export function suggestModels(
  models: readonly ModelDescriptor[],
  provider: string | null | undefined,
  modelId: string | null | undefined,
  limit = 5,
): string[] {
  const needle = (modelId ?? "").toLowerCase();
  if (!needle) return [];
  const pool = provider ? models.filter((m) => m.provider === provider) : models;
  return pool
    .filter((m) => m.id.toLowerCase().includes(needle) || m.name.toLowerCase().includes(needle))
    .slice(0, limit)
    .map((m) => `${m.provider}/${m.id}`);
}
