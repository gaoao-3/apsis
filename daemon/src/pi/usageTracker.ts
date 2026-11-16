import type { ContextStats, ThreadMessage } from "../types.ts";
import type { PiEventRuntime } from "./runtime.ts";
import type { ManagedSession } from "./sessionState.ts";
import { resolveContextWindow } from "./modelCatalog.ts";

/**
 * 唯一的用量入口。
 *
 * - `commitToTotals=false`：流式中间态，只更新上下文占用与命中率，不累加总量与成本。
 * - `commitToTotals=true`：回合结束（message_end 带 usage），累加线程总量与成本。
 */
export function ingestUsage(
  rt: PiEventRuntime,
  managed: ManagedSession,
  usage: Record<string, unknown>,
  commitToTotals: boolean,
): ThreadMessage["usage"] {
  const input = typeof usage.input === "number" ? usage.input : 0;
  const cacheRead = typeof usage.cacheRead === "number" ? usage.cacheRead : 0;
  const cacheWrite = typeof usage.cacheWrite === "number" ? usage.cacheWrite : 0;
  const output = typeof usage.output === "number" ? usage.output : 0;
  const totalTokens =
    typeof usage.totalTokens === "number" && usage.totalTokens > 0
      ? usage.totalTokens
      : input + cacheRead + cacheWrite + output;
  const costObj = (usage.cost as Record<string, unknown> | undefined) ?? {};
  const costUsd = typeof costObj.total === "number" ? costObj.total : 0;

  if (totalTokens === 0 && !commitToTotals) return null;

  const summary = rt.db.getThreadSummary(managed.threadId);
  const prev = rt.db.getContextStats(managed.threadId);
  // 窗口以 pi 汇报的真实值（get_state）为准，其次查模型目录，最后沿用上一次已知值。
  // 绝不把「未知」直接当 128k——那会把 21.8% 的占用画成 100%。
  const resolved =
    managed.contextWindow > 0
      ? managed.contextWindow
      : resolveContextWindow(rt.getCachedModels(), summary?.provider, summary?.modelId);
  const contextWindow =
    resolved > 0 ? resolved : prev.contextWindow > 0 ? prev.contextWindow : 128_000;
  if (resolved > 0 && managed.contextWindow !== resolved) {
    managed.contextWindow = resolved;
  }

  const turnInputTokens = input + cacheWrite;
  const turnCachedTokens = cacheRead;
  const turnDenom = turnInputTokens + turnCachedTokens;
  const turnCacheHitRate =
    turnDenom > 0
      ? Math.round((turnCachedTokens / turnDenom) * 1000) / 10
      : prev.turnCacheHitRate;

  const nextTotalInput = commitToTotals ? prev.totalInputTokens + turnInputTokens : prev.totalInputTokens;
  const nextTotalCached = commitToTotals ? prev.totalCachedTokens + turnCachedTokens : prev.totalCachedTokens;
  const nextTotalOutput = commitToTotals ? prev.totalOutputTokens + output : prev.totalOutputTokens;
  const nextTotalCost = commitToTotals ? prev.totalCostUsd + costUsd : prev.totalCostUsd;
  const cumDenom = nextTotalInput + nextTotalCached;
  const cumulativeCacheHitRate =
    cumDenom > 0 ? Math.round((nextTotalCached / cumDenom) * 1000) / 10 : 0;

  const contextTokens = totalTokens > 0 ? totalTokens : prev.contextTokens;
  const contextPercent =
    contextWindow > 0 ? Math.min(100, Math.round((contextTokens / contextWindow) * 1000) / 10) : 0;

  const stats: ContextStats = {
    contextTokens,
    contextWindow,
    contextPercent,
    turnInputTokens: turnInputTokens || prev.turnInputTokens,
    turnCachedTokens: turnCachedTokens || prev.turnCachedTokens,
    turnCacheHitRate,
    totalInputTokens: nextTotalInput,
    totalCachedTokens: nextTotalCached,
    totalOutputTokens: nextTotalOutput,
    cumulativeCacheHitRate,
    totalCostUsd: Math.round(nextTotalCost * 10_000) / 10_000,
  };

  rt.db.setContextStats(managed.threadId, stats);
  rt.bus.broadcastThread(managed.threadId, {
    type: "context.updated",
    payload: { threadId: managed.threadId, contextStats: stats },
  });

  if (!commitToTotals) return null;
  return {
    inputTokens: turnInputTokens,
    cachedTokens: turnCachedTokens,
    outputTokens: output,
    costUsd,
  };
}
