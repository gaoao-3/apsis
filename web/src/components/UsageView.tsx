import { useEffect, useState } from "react";
import { AlertTriangle, BarChart3, Coins, Flame, Layers, Loader2, RefreshCw, Server, Zap } from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { formatTokens, formatUsd } from "../lib/format";
import type { UsageAggregationResponse } from "../types/api";

interface UsageViewProps {
  api: ApsisApiClient;
  onOpenThread: (threadId: string) => void;
}

export function UsageView({ api, onOpenThread }: UsageViewProps) {
  const [days, setDays] = useState(30);
  const [scope, setScope] = useState<"all" | "apsis">("all");
  const [data, setData] = useState<UsageAggregationResponse | null>(null);
  const [selectedBucketDate, setSelectedBucketDate] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  async function load(sync = false) {
    setLoading(true);
    setError(null);
    try {
      const res = await api.getUsage(days, scope, sync);
      setData(res);
      setSelectedBucketDate((prev) =>
        prev && res.daily.some((b) => b.date === prev)
          ? prev
          : res.daily.length > 0
            ? res.daily[res.daily.length - 1].date
            : null,
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : "加载用量统计失败");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void load(false);
  }, [days, scope]);

  const maxBucketTotal = Math.max(1, ...(data?.daily.map((d) => d.total) ?? [1]));
  const selectedBucket =
    data?.daily.find((b) => b.date === selectedBucketDate) ??
    (data?.daily.length ? data.daily[data.daily.length - 1] : null);

  return (
    <div className="atelier-canvas safe-top flex-1 overflow-y-auto px-3.5 py-4 sm:px-6 sm:py-6">
      <div className="mx-auto max-w-5xl space-y-5">
        <header className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]">
              <BarChart3 className="h-5 w-5" />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h1 className="text-base font-semibold text-[var(--fg-primary)]">用量与成本复盘看板</h1>
                {data?.logSyncing && (
                  <span className="inline-flex items-center gap-1 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10.5px] font-medium text-[var(--accent)]">
                    <Loader2 className="h-3 w-3 animate-spin" />
                    日志同步中
                  </span>
                )}
              </div>
              <p className="text-xs text-[var(--fg-muted)]">实时聚合宿主机多引擎账本与缓存节省收益</p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 text-xs">
            <div className="flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5">
              {(
                [
                  [1, "24h"],
                  [7, "7天"],
                  [30, "30天"],
                  [90, "90天"],
                ] as const
              ).map(([d, label]) => (
                <button
                  key={d}
                  type="button"
                  onClick={() => setDays(d)}
                  className={`rounded-lg px-2.5 py-1 font-medium ${
                    days === d ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "text-[var(--fg-muted)]"
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            <div className="flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5">
              {(
                [
                  ["all", "宿主机全量"],
                  ["apsis", "仅 Apsis"],
                ] as const
              ).map(([sc, label]) => (
                <button
                  key={sc}
                  type="button"
                  onClick={() => setScope(sc)}
                  className={`rounded-lg px-2.5 py-1 font-medium ${
                    scope === sc ? "bg-[var(--bg-card-alt)] text-[var(--fg-primary)]" : "text-[var(--fg-muted)]"
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            <button
              type="button"
              disabled={loading}
              onClick={() => void load(true)}
              className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-50"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
              同步日志
            </button>
          </div>
        </header>

        {error && (
          <div className="flex items-center justify-between gap-3 rounded-2xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-4 py-3 text-xs text-[var(--danger)]">
            <div className="flex items-center gap-2">
              <AlertTriangle className="h-4 w-4 shrink-0" />
              <span>{error}</span>
            </div>
            <button
              type="button"
              onClick={() => void load(false)}
              className="shrink-0 rounded-lg border border-[var(--danger)]/40 px-2.5 py-1 font-medium hover:bg-[var(--danger)]/10"
            >
              重试
            </button>
          </div>
        )}

        {loading && !data ? (
          <div className="flex items-center justify-center py-20 text-xs text-[var(--fg-muted)]">
            <Loader2 className="mr-2 h-4 w-4 animate-spin" />
            正在汇总用量账本…
          </div>
        ) : data ? (
          <>
            {/* KPI Cards */}
            <div className="grid grid-cols-2 gap-2.5 sm:gap-3 lg:grid-cols-4">
              <KpiCard
                icon={Layers}
                label="总处理 Tokens"
                value={formatTokens(data.totalProcessed)}
                sub={`日均 ${formatTokens(data.avgDailyTokens)} · 活跃 ${data.activeDays} 天`}
              />
              <KpiCard
                icon={Coins}
                label="总计估算成本"
                value={formatUsd(data.totalCostUsd)}
                sub={`API ${formatUsd(data.apiPaidCostUsd)} · 订阅 ${formatUsd(data.subscriptionCostUsd)}`}
              />
              <KpiCard
                icon={Zap}
                label="提示词缓存命中率"
                value={`${data.overallCacheHitRate.toFixed(1)}%`}
                sub={`已节省约 ${formatUsd(data.cacheSavedUsd)}`}
                accent
              />
              <KpiCard
                icon={Flame}
                label="输出 / 思考 Tokens"
                value={formatTokens(data.totalOutput)}
                sub={`思考 ${formatTokens(data.totalThinking)} · 缓存读取 ${formatTokens(data.totalCached)}`}
              />
            </div>

            {/* Interactive Trend Bar Chart (touch + desktop hover/tap) */}
            <div className="luminous-glass rounded-2xl p-4">
              <div className="mb-2 flex flex-wrap items-center justify-between gap-2 text-xs">
                <span className="font-semibold text-[var(--fg-primary)]">
                  Token 趋势（{data.bucketUnit === "hour" ? "按小时" : "按天"}，点击柱条看明细）
                </span>
                <div className="flex items-center gap-3 text-[11px] text-[var(--fg-muted)]">
                  <span className="inline-flex items-center gap-1">
                    <span className="h-2 w-2 rounded-full bg-[var(--accent)]" />
                    缓存命中
                  </span>
                  <span className="inline-flex items-center gap-1">
                    <span className="h-2 w-2 rounded-full bg-[#60a5fa]" />
                    输入 + 输出
                  </span>
                </div>
              </div>

              {selectedBucket && (
                <div className="mb-2 flex flex-wrap items-center gap-x-3 gap-y-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/85 px-3 py-1.5 font-mono-tabular text-[11px] text-[var(--fg-secondary)]">
                  <span className="font-semibold text-[var(--fg-primary)]">{selectedBucket.date}</span>
                  <span>总计 {formatTokens(selectedBucket.total)}</span>
                  <span className="text-[var(--accent)]">
                    缓存 {formatTokens(selectedBucket.cached)} (
                    {selectedBucket.total > 0
                      ? Math.round((selectedBucket.cached / selectedBucket.total) * 100)
                      : 0}
                    %)
                  </span>
                  <span>估算 {formatUsd(selectedBucket.cost)}</span>
                  {selectedBucket.cacheSavedCost > 0 && (
                    <span className="text-[var(--success)]">省 {formatUsd(selectedBucket.cacheSavedCost)}</span>
                  )}
                </div>
              )}

              <div className="flex h-44 items-end gap-1 overflow-x-auto pt-3">
                {data.daily.map((b) => {
                  const totalH = Math.max(3, Math.round((b.total / maxBucketTotal) * 100));
                  const cachedShare = b.total > 0 ? Math.round((b.cached / b.total) * 100) : 0;
                  const isSelected = selectedBucket?.date === b.date;
                  return (
                    <button
                      key={b.date}
                      type="button"
                      onClick={() => setSelectedBucketDate(b.date)}
                      onMouseEnter={() => setSelectedBucketDate(b.date)}
                      aria-label={`${b.date} 总计 ${formatTokens(b.total)} 成本 ${formatUsd(b.cost)}`}
                      className={`group flex h-full min-w-[12px] flex-1 flex-col items-center justify-end rounded-t-md px-px transition ${
                        isSelected ? "bg-[var(--accent-soft)]/50" : ""
                      }`}
                    >
                      <div
                        style={{ height: `${totalH}%` }}
                        className={`flex w-full max-w-[24px] flex-col justify-end overflow-hidden rounded-t-md bg-[#60a5fa]/75 transition group-hover:brightness-125 ${
                          isSelected ? "ring-1 ring-[var(--accent)]" : ""
                        }`}
                      >
                        <div
                          style={{ height: `${cachedShare}%` }}
                          className="w-full bg-[var(--accent)]"
                        />
                      </div>
                    </button>
                  );
                })}
              </div>
              <div className="mt-2 flex justify-between font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                <span>{data.daily[0]?.date || ""}</span>
                <span>{data.daily[data.daily.length - 1]?.date || ""}</span>
              </div>
            </div>

            {/* Provider Breakdown */}
            {data.providers.length > 0 && (
              <div className="luminous-glass space-y-3 rounded-2xl p-4">
                <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--fg-primary)]">
                  <Server className="h-3.5 w-3.5 text-[var(--accent)]" />
                  <span>提供商 / 引擎分布 ({data.providers.length})</span>
                </div>
                <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 lg:grid-cols-3">
                  {data.providers.map((p) => (
                    <div
                      key={p.name}
                      className="space-y-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/80 p-3 text-xs"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate font-semibold text-[var(--fg-primary)]">{p.name}</span>
                        <span
                          className={`shrink-0 rounded-full px-1.5 py-px text-[10px] font-medium ${
                            p.isSubscription
                              ? "bg-[var(--success-soft)] text-[var(--success)]"
                              : "bg-[var(--bg-card-alt)] text-[var(--fg-secondary)]"
                          }`}
                        >
                          {p.isSubscription ? "订阅额度" : "API 计费"}
                        </span>
                      </div>
                      <div className="flex items-center justify-between font-mono-tabular text-[11px] text-[var(--fg-secondary)]">
                        <span>{formatTokens(p.totalTokens)} tok</span>
                        <span>
                          {formatUsd(p.costUsd)} · 缓存 {p.cacheHitRate.toFixed(0)}%
                        </span>
                      </div>
                      <div className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-card-alt)]">
                        <div
                          style={{ width: `${Math.min(100, Math.max(2, p.percentage))}%` }}
                          className="h-full rounded-full bg-[var(--accent)]"
                        />
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* Model Breakdown & Top Threads */}
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
              <div className="luminous-glass space-y-3 rounded-2xl p-4">
                <div className="text-xs font-semibold text-[var(--fg-primary)]">模型用量分布</div>
                <div className="space-y-2.5 text-xs">
                  {data.models.slice(0, 8).map((m) => (
                    <div key={`${m.provider}:${m.modelId}`} className="space-y-1">
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate font-mono-tabular text-[var(--fg-primary)]">{m.modelId}</span>
                        <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--fg-secondary)]">
                          {formatTokens(m.totalTokens)} · {formatUsd(m.costUsd)}
                        </span>
                      </div>
                      <div className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-card-alt)]">
                        <div
                          style={{ width: `${Math.min(100, Math.max(2, m.percentage))}%` }}
                          className="h-full rounded-full bg-[var(--accent)]"
                        />
                      </div>
                    </div>
                  ))}
                  {data.models.length === 0 && (
                    <div className="py-6 text-center text-[var(--fg-muted)]">暂无模型记录</div>
                  )}
                </div>
              </div>

              <div className="luminous-glass space-y-2.5 rounded-2xl p-4">
                <div className="text-xs font-semibold text-[var(--fg-primary)]">高消耗会话 Top 10</div>
                <div className="space-y-1.5 text-xs">
                  {data.threads.slice(0, 10).map((t) => (
                    <button
                      key={t.id}
                      type="button"
                      disabled={t.external}
                      onClick={() => !t.external && onOpenThread(t.id)}
                      className="flex w-full items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/70 px-3 py-2 text-left transition hover:border-[var(--accent-border)] disabled:cursor-default disabled:opacity-80"
                    >
                      <div className="min-w-0">
                        <div className="truncate font-medium text-[var(--fg-primary)]">
                          {t.title || t.id}
                        </div>
                        <div className="font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                          {t.modelId || t.source}
                        </div>
                      </div>
                      <div className="shrink-0 text-right font-mono-tabular">
                        <div className="text-[var(--fg-primary)]">{formatTokens(t.totalTokens)}</div>
                        <div className="text-[10.5px] text-[var(--fg-muted)]">{formatUsd(t.costUsd)}</div>
                      </div>
                    </button>
                  ))}
                  {data.threads.length === 0 && (
                    <div className="py-6 text-center text-[var(--fg-muted)]">当前时间范围内暂无会话消耗记录</div>
                  )}
                </div>
              </div>
            </div>
          </>
        ) : null}
      </div>
    </div>
  );
}

function KpiCard({
  icon: Icon,
  label,
  value,
  sub,
  accent = false,
}: {
  icon: typeof Layers;
  label: string;
  value: string;
  sub: string;
  accent?: boolean;
}) {
  return (
    <div className="luminous-glass rounded-2xl p-4">
      <div className="flex items-center justify-between text-xs text-[var(--fg-muted)]">
        <span>{label}</span>
        <Icon className={`h-4 w-4 ${accent ? "text-[var(--accent)]" : "text-[var(--fg-muted)]"}`} />
      </div>
      <div className={`mt-2 font-mono-tabular text-2xl font-semibold tracking-tight ${accent ? "text-[var(--accent)]" : "text-[var(--fg-primary)]"}`}>
        {value}
      </div>
      <div className="mt-1 text-[11px] text-[var(--fg-muted)]">{sub}</div>
    </div>
  );
}
