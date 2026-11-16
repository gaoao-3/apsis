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
