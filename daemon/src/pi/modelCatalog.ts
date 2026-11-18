import type { ModelDescriptor } from "../types.ts";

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
