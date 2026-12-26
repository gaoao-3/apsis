import { estimateContextBreakdownFromMessages } from "../agy/telemetryReader.ts";
import {
  defaultPromptCacheTtlMs,
  resolveEffectiveContextWindow,
  resolvePromptCacheAnchorIso,
} from "../modelWindow.ts";
import type { ContextStats, ThreadMessage } from "../types.ts";
import type { PiEventRuntime } from "./runtime.ts";
import type { ManagedSession } from "./sessionState.ts";
import { resolveContextWindow } from "./modelCatalog.ts";

/**
 * 唯一的用量入口。
 *
 * - `commitToTotals=false`：流式中间态，只更新上下文占用与命中率，不累加总量与成本。
 * - `commitToTotals=true`：回合结束（message_end 带 usage），累加线程总量与成本并估算上下文构成。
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
  const reasoning =
    typeof usage.reasoning === "number"
      ? usage.reasoning
      : typeof usage.thinking === "number"
        ? usage.thinking
        : 0;
  const totalTokens =
    typeof usage.totalTokens === "number" && usage.totalTokens > 0
      ? usage.totalTokens
      : input + cacheRead + cacheWrite + output;
  const costObj = (usage.cost as Record<string, unknown> | undefined) ?? {};
  const costUsd = typeof costObj.total === "number" ? costObj.total : 0;

  if (totalTokens === 0 && !commitToTotals) return null;

  const summary = rt.db.getThreadSummary(managed.threadId);
  const prev = rt.db.getContextStats(managed.threadId);

  const catalogWindow = resolveContextWindow(
    rt.getCachedModels(),
    summary?.provider,
    summary?.modelId,
  );
  const contextTokens = totalTokens > 0 ? totalTokens : prev.contextTokens;
  const resolvedWindow = resolveEffectiveContextWindow({
    modelId: summary?.modelId,
    engine: "pi",
    runtimeWindow: managed.contextWindow > 0 ? managed.contextWindow : 0,
    catalogWindow,
    persistedWindow: prev.contextWindow,
    usedTokens: contextTokens,
  });
  const contextWindow = resolvedWindow.contextWindow;
  if (contextWindow > 0 && resolvedWindow.source !== "unknown" && managed.contextWindow !== contextWindow) {
    managed.contextWindow = contextWindow;
  }

  const turnInputTokens = input;
  const turnCachedTokens = cacheRead;
  const turnCacheWriteTokens = cacheWrite;
  const turnDenom = turnInputTokens + turnCachedTokens + turnCacheWriteTokens;
  const turnCacheHitRate =
    turnDenom > 0
      ? Math.round((turnCachedTokens / turnDenom) * 1000) / 10
      : prev.turnCacheHitRate;

  const nextTotalInput = commitToTotals ? prev.totalInputTokens + turnInputTokens : prev.totalInputTokens;
  const nextTotalCached = commitToTotals ? prev.totalCachedTokens + turnCachedTokens : prev.totalCachedTokens;
  const nextTotalCacheWrite = commitToTotals
    ? (prev.totalCacheWriteTokens ?? 0) + turnCacheWriteTokens
    : (prev.totalCacheWriteTokens ?? 0);
  const nextTotalThinking = commitToTotals
    ? (prev.totalThinkingTokens ?? 0) + reasoning
    : (prev.totalThinkingTokens ?? 0);
  const nextTotalOutput = commitToTotals ? prev.totalOutputTokens + output : prev.totalOutputTokens;
  const nextTotalCost = commitToTotals ? prev.totalCostUsd + costUsd : prev.totalCostUsd;
  const cumDenom = nextTotalInput + nextTotalCached + nextTotalCacheWrite;
  const cumulativeCacheHitRate =
    cumDenom > 0 ? Math.round((nextTotalCached / cumDenom) * 1000) / 10 : 0;

  const contextPercent =
    contextWindow > 0 ? Math.min(100, Math.round((contextTokens / contextWindow) * 1000) / 10) : 0;

  const breakdown =
    commitToTotals && contextTokens > 0
      ? estimateContextBreakdownFromMessages(
          rt.db.listMessagesTail(managed.threadId, 40).map((m) => ({
            role: m.role,
            text: m.text,
            thinking: m.thinking,
            toolCalls: m.toolCalls.map((tc) => ({
              argsPreview: tc.argsJson,
              resultPreview: tc.resultText ?? "",
            })),
          })),
          contextTokens,
        )
      : prev.breakdown;

  const nowMs = Date.now();
  const turn = managed.activeTurn;
  const rawTtft =
    turn?.lastRequestTtftMs ??
    (turn?.currentRequestFirstTokenAt != null && turn.lastRequestStartedAt > 0
      ? Math.round(turn.currentRequestFirstTokenAt - turn.lastRequestStartedAt)
      : null);
  const measuredTtftMs = rawTtft !== null && rawTtft > 0 ? rawTtft : null;

  let measuredSpeedTps: number | null = null;
  if (commitToTotals && output > 0) {
    const streamStartMs = turn?.currentRequestFirstTokenAt ?? turn?.lastRequestStartedAt ?? null;
    const streamMs = streamStartMs !== null ? nowMs - streamStartMs : 0;
    if (streamMs >= 150) {
      measuredSpeedTps = Math.min(2000, Math.max(0.5, Math.round((output / (streamMs / 1000)) * 10) / 10));
      if (turn) turn.lastRequestSpeedTps = measuredSpeedTps;
    }
  }

  const anchorIso = resolvePromptCacheAnchorIso({
    requestStartedAtMs: managed.activeTurn?.lastRequestStartedAt ?? null,
    finishedAtMs: nowMs,
  });
  const stats: ContextStats = {
    contextTokens,
    contextWindow,
    contextPercent,
    contextWindowSource: resolvedWindow.source,
    turnInputTokens: turnInputTokens || prev.turnInputTokens,
    turnCachedTokens: turnCachedTokens || prev.turnCachedTokens,
    turnCacheWriteTokens: turnCacheWriteTokens || prev.turnCacheWriteTokens || 0,
    turnThinkingTokens: reasoning || prev.turnThinkingTokens || 0,
    turnResponseTokens: Math.max(0, output - reasoning) || prev.turnResponseTokens || 0,
    turnCacheHitRate,
    totalInputTokens: nextTotalInput,
    totalCachedTokens: nextTotalCached,
    totalCacheWriteTokens: nextTotalCacheWrite,
    totalThinkingTokens: nextTotalThinking,
    totalOutputTokens: nextTotalOutput,
    cumulativeCacheHitRate,
    totalCostUsd: Math.round(nextTotalCost * 10_000) / 10_000,
    lastRequestAt: commitToTotals ? anchorIso : (prev.lastRequestAt ?? anchorIso),
    cacheTtlMs: defaultPromptCacheTtlMs("pi", summary?.modelId),
    lastTurnSpeedTps: measuredSpeedTps ?? prev.lastTurnSpeedTps ?? null,
    lastTurnTtftMs: measuredTtftMs ?? prev.lastTurnTtftMs ?? null,
    breakdownSource: breakdown && breakdown.length > 0 ? "estimated" : (prev.breakdownSource ?? null),
    breakdown: breakdown ?? prev.breakdown,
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
    cacheWriteTokens: turnCacheWriteTokens,
    thinkingTokens: reasoning,
    responseTokens: Math.max(0, output - reasoning),
    outputTokens: output,
    speedTps: measuredSpeedTps,
    ttftMs: measuredTtftMs,
    costUsd,
  };
}
