import { useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import {
  AlertTriangle,
  ArrowDownUp,
  Check,
  CheckCircle2,
  Copy,
  Cpu,
  GitBranch,
  Layers,
  Loader2,
  MessageSquare,
  RefreshCw,
  ShieldAlert,
  Sparkles,
  Users,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { copyTextToClipboard, formatRelativeTime } from "../lib/format";
import type {
  SwarmAttentionItem,
  SwarmBoardPost,
  SwarmMemberInfo,
  SwarmMemberStatus,
  SwarmSnapshot,
  SwarmSummaryBrief,
  SwarmWorkstreamItem,
} from "../types/api";

type SwarmTab = "overview" | "members" | "board";

interface HubSwarmBoardModalProps {
  api: ApsisApiClient;
  threadId: string;
  threadTitle?: string;
  initialSnapshot?: SwarmSnapshot | null;
  onOpenMemberTranscript?: (member: SwarmMemberInfo) => void;
  onClose: () => void;
}

const POLL_INTERVAL_MS = 2500;

export function formatSwarmMemberStatusLabel(status: SwarmMemberStatus | string): string {
  switch (status.toLowerCase()) {
    case "working":
      return "执行中";
    case "waiting":
      return "待命";
    case "killed":
      return "已结束";
    case "stuck":
      return "疑似卡住";
    case "error":
      return "报错";
    case "quota":
      return "额度受限";
    default:
      return status;
  }
}

export function formatWorkstreamStateLabel(state: SwarmWorkstreamItem["state"] | string): string {
  switch (state.toLowerCase()) {
    case "queued":
      return "排队";
    case "active":
      return "进行中";
    case "blocked":
      return "受阻";
    case "review":
      return "待审";
    case "done":
      return "完成";
    case "failed":
      return "失败";
    default:
      return state;
  }
}

function memberStatusTone(status: SwarmMemberStatus): {
  dot: string;
  badge: string;
  pulse: boolean;
} {
  switch (status) {
    case "working":
      return {
        dot: "bg-[var(--success)]",
        badge: "border-[var(--success)]/35 bg-[var(--success-soft)] text-[var(--success)]",
        pulse: true,
      };
    case "stuck":
    case "quota":
      return {
        dot: "bg-[var(--warning)]",
        badge: "border-[var(--warning)]/35 bg-[var(--warning-soft)] text-[var(--warning)]",
        pulse: false,
      };
    case "error":
      return {
        dot: "bg-[var(--danger)]",
        badge: "border-[var(--danger)]/35 bg-[var(--danger-soft)] text-[var(--danger)]",
        pulse: false,
      };
    case "killed":
      return {
        dot: "bg-[var(--fg-muted)]/40",
        badge: "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-muted)]",
        pulse: false,
      };
    default:
      return {
        dot: "bg-[var(--fg-muted)]/70",
        badge: "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)]",
        pulse: false,
      };
  }
}

function workstreamStateTone(state: SwarmWorkstreamItem["state"]): string {
  switch (state) {
    case "done":
      return "border-[var(--success)]/35 bg-[var(--success-soft)] text-[var(--success)]";
    case "active":
      return "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]";
    case "failed":
      return "border-[var(--danger)]/35 bg-[var(--danger-soft)] text-[var(--danger)]";
    case "blocked":
      return "border-[var(--warning)]/35 bg-[var(--warning-soft)] text-[var(--warning)]";
    case "review":
      return "border-[var(--accent-border)] bg-[var(--bg-card-alt)] text-[var(--accent)]";
    default:
      return "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-muted)]";
  }
}

function renderTextWithMentions(text: string): ReactNode[] {
  const parts: ReactNode[] = [];
  const regex = /(^|[^A-Za-z0-9_-])(@[A-Za-z0-9][A-Za-z0-9_-]{0,31})\b/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  let idx = 0;
  while ((match = regex.exec(text)) !== null) {
    const prefix = match[1] ?? "";
    const mention = match[2] ?? "";
    const start = match.index;
    if (start > lastIndex) {
      parts.push(text.slice(lastIndex, start));
    }
    if (prefix) parts.push(prefix);
    parts.push(
      <span
        key={`m-${idx++}`}
        className="rounded-md bg-[var(--accent-soft)] px-1 py-px font-medium text-[var(--accent)]"
      >
        {mention}
      </span>,
    );
    lastIndex = start + prefix.length + mention.length;
  }
  if (lastIndex < text.length) {
    parts.push(text.slice(lastIndex));
  }
  return parts;
}

export function HubSwarmBoardModal({
  api,
  threadId,
  threadTitle,
  initialSnapshot,
  onOpenMemberTranscript,
  onClose,
}: HubSwarmBoardModalProps) {
  const [snapshot, setSnapshot] = useState<SwarmSnapshot | null>(initialSnapshot ?? null);
  const [recentSwarms, setRecentSwarms] = useState<SwarmSummaryBrief[]>([]);
  const [loading, setLoading] = useState(!initialSnapshot);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<SwarmTab>("overview");
  const [newestFirst, setNewestFirst] = useState(true);
  const [mentionFilter, setMentionFilter] = useState<string | null>(null);
  const [highlightSeq, setHighlightSeq] = useState<number | null>(null);
  const [copiedCmd, setCopiedCmd] = useState(false);

  const fetchLatest = useCallback(
    async (manual = false) => {
      if (manual) setRefreshing(true);
      try {
        const snap = await api.getThreadHubSwarm(threadId);
        setSnapshot(snap);
        setError(null);
        if (!snap.found) {
          const recent = await api.listHubRecentSwarms(8).catch(() => ({ swarms: [] }));
          setRecentSwarms(recent.swarms ?? []);
        }
      } catch (err) {
        setError(err instanceof Error ? err.message : "读取 Swarm 看板失败");
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [api, threadId],
  );

  useEffect(() => {
    let cancelled = false;
    let timer: number | null = null;
    const tick = async () => {
      if (cancelled) return;
      await fetchLatest(false);
      if (!cancelled) {
        timer = window.setTimeout(() => void tick(), POLL_INTERVAL_MS);
      }
    };
    void tick();
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [fetchLatest]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const memberByName = useMemo(() => {
    const map = new Map<string, SwarmMemberInfo>();
    for (const m of snapshot?.members ?? []) {
      map.set(m.name, m);
      map.set(m.name.toLowerCase(), m);
    }
    return map;
  }, [snapshot?.members]);

  const allAttention: SwarmAttentionItem[] = useMemo(() => {
    if (!snapshot) return [];
    return [...snapshot.systemAttention, ...(snapshot.overview?.attention ?? [])];
  }, [snapshot]);

  const mentionOptions = useMemo(() => {
    const set = new Set<string>();
    for (const p of snapshot?.posts ?? []) {
      for (const m of p.mentions) set.add(m);
    }
    return Array.from(set).sort();
  }, [snapshot?.posts]);

  const filteredPosts: SwarmBoardPost[] = useMemo(() => {
    const base = snapshot?.posts ?? [];
    const list = mentionFilter
      ? base.filter((p) => p.mentions.includes(mentionFilter) || p.agent.toLowerCase() === mentionFilter)
      : base;
    return newestFirst ? [...list].reverse() : list;
  }, [snapshot?.posts, mentionFilter, newestFirst]);

  const liveTaskTotal = useMemo(() => {
    const members = snapshot?.members ?? [];
    const primary = members.filter((m) => !m.killed && m.role !== "monitor" && m.role !== "narrator");
    return primary.length > 0 ? primary.length : members.filter((m) => !m.killed).length;
  }, [snapshot?.members]);

  const handleJumpAttention = (att: SwarmAttentionItem) => {
    if (att.targetSeq !== null) {
      setMentionFilter(null);
      setHighlightSeq(att.targetSeq);
      setActiveTab("board");
    } else if (att.targetMember) {
      setActiveTab("members");
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/50 p-0 backdrop-blur-xs sm:items-center sm:p-4"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="luminous-glass animate-bloom flex h-[88dvh] w-full max-w-4xl flex-col overflow-hidden rounded-t-2xl border border-[var(--border-strong)] bg-[var(--bg-canvas)] shadow-2xl sm:h-[84dvh] sm:rounded-2xl">
        {/* Header */}
        <div className="flex items-center justify-between gap-3 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/85 px-4 py-3">
          <div className="flex min-w-0 items-center gap-2.5">
            <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]">
              <Users className="h-4.5 w-4.5" />
            </div>
            <div className="min-w-0">
              <div className="flex items-center gap-2">
                <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                  {snapshot?.found && snapshot.title ? snapshot.title : threadTitle || "Swarm 蜂群看板"}
                </h2>
                {snapshot?.swarmMeta?.backend && (
                  <span className="hidden shrink-0 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-card)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-muted)] sm:inline">
                    {snapshot.swarmMeta.backend}
                  </span>
                )}
              </div>
              <div className="mt-0.5 flex flex-wrap items-center gap-1.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                {snapshot?.found ? (
                  <>
                    <span className="inline-flex items-center gap-1 text-[var(--fg-secondary)]">
                      <span
                        className={`h-1.5 w-1.5 rounded-full ${
                          snapshot.workingCount > 0 ? "bg-[var(--success)] living-dot" : "bg-[var(--fg-muted)]/60"
                        }`}
                      />
                      {snapshot.workingCount}/{liveTaskTotal} 运行中
                    </span>
                    <span>·</span>
                    <span>{snapshot.waitingCount} 待命</span>
                    {snapshot.killedCount > 0 && (
                      <>
                        <span>·</span>
                        <span>{snapshot.killedCount} 已结束</span>
                      </>
                    )}
                    <span>·</span>
                    <span>公告 #{snapshot.headSeq}</span>
                  </>
                ) : (
                  <span>零 Sidecar 直读本机 Swarm 协作态（2.5s 自动刷新）</span>
                )}
              </div>
            </div>
          </div>

          <div className="flex shrink-0 items-center gap-1">
            <button
              type="button"
              onClick={() => void fetchLatest(true)}
              title="立即刷新"
              className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-2 text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${refreshing ? "animate-spin text-[var(--accent)]" : ""}`} />
            </button>
            <button
              type="button"
              onClick={onClose}
              title="关闭 (Esc)"
              className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-2 text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>

        {error && (
          <div className="flex items-center gap-2 border-b border-[var(--danger)]/30 bg-[var(--danger-soft)] px-4 py-2 text-xs text-[var(--danger)]">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
            <span className="truncate">{error}</span>
          </div>
        )}

        {/* Body */}
        {loading && !snapshot ? (
          <div className="flex flex-1 items-center justify-center text-xs text-[var(--fg-muted)]">
            <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
            正在读取 Swarm 蜂群状态…
          </div>
        ) : !snapshot || !snapshot.found ? (
          <div className="flex-1 space-y-4 overflow-y-auto p-4 sm:p-5">
            <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-5 text-xs">
              <div className="flex items-start gap-3">
                <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-[var(--accent-soft)] text-[var(--accent)]">
                  <Sparkles className="h-5 w-5" />
                </div>
                <div className="min-w-0 flex-1 space-y-1.5">
                  <div className="text-sm font-semibold text-[var(--fg-primary)]">
                    当前会话尚未启动 Swarm 蜂群
                  </div>
                  <p className="leading-relaxed text-[var(--fg-secondary)]">
                    在当前 Antigravity Hub 会话中发送 <code className="rounded bg-[var(--bg-code)] px-1.5 py-0.5 font-mono-tabular text-[var(--accent)]">/swarm</code>{" "}
                    即可调度协调者与多名并行子代理协作，并在此零 Sidecar 实时监控计划、花名册与共享公告板。
                  </p>
                  <div className="pt-2">
                    <button
                      type="button"
                      onClick={() => {
                        void copyTextToClipboard("/swarm ").then((copied) => {
                          if (!copied) return;
                          setCopiedCmd(true);
                          window.setTimeout(() => setCopiedCmd(false), 1800);
                        });
                      }}
                      className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--accent)] transition hover:brightness-110"
                    >
                      {copiedCmd ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}
                      {copiedCmd ? "已复制 /swarm " : "复制 /swarm 启动指令"}
                    </button>
                  </div>
                </div>
              </div>
            </div>

            {recentSwarms.length > 0 && (
              <div className="space-y-2">
                <div className="px-1 text-xs font-medium text-[var(--fg-muted)]">
                  宿主机近期 Swarm 记录（{recentSwarms.length}）
                </div>
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                  {recentSwarms.map((sw) => (
                    <div
                      key={sw.coordinatorConvId}
                      className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-xs"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate font-semibold text-[var(--fg-primary)]">{sw.title}</span>
                        {sw.workingCount > 0 && (
                          <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-[var(--success-soft)] px-2 py-0.5 font-mono-tabular text-[10px] font-medium text-[var(--success)]">
                            <span className="h-1.5 w-1.5 rounded-full bg-[var(--success)] living-dot" />
                            {sw.workingCount} 运行中
                          </span>
                        )}
                      </div>
                      <div className="mt-1 flex items-center gap-2 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                        <span>{sw.memberCount} 成员</span>
                        <span>·</span>
                        <span>公告 #{sw.headSeq}</span>
                        {sw.updatedAtMs > 0 && (
                          <>
                            <span>·</span>
                            <span>{formatRelativeTime(new Date(sw.updatedAtMs).toISOString())}</span>
                          </>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : (
          <>
            {/* Tab Bar */}
            <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/45 px-4 py-2">
              {(
                [
                  ["overview", "总览", Layers, allAttention.length],
                  ["members", `成员 (${snapshot.members.length})`, Users, 0],
                  ["board", `公告板 (${snapshot.posts.length})`, MessageSquare, 0],
                ] as const
              ).map(([id, label, Icon, badge]) => {
                const selected = activeTab === id;
                return (
                  <button
                    key={id}
                    type="button"
                    onClick={() => setActiveTab(id)}
                    className={`inline-flex items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-medium transition ${
                      selected
                        ? "border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                        : "border border-transparent bg-[var(--bg-card)]/70 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    <Icon className="h-3.5 w-3.5" />
                    <span className="font-mono-tabular">{label}</span>
                    {badge > 0 && (
                      <span className="rounded-full bg-[var(--danger)] px-1.5 py-px font-mono-tabular text-[10px] font-semibold text-white">
                        {badge}
                      </span>
                    )}
                  </button>
                );
              })}
              <span className="ml-auto hidden font-mono-tabular text-[10.5px] text-[var(--fg-muted)] sm:inline">
                实时轮询 · {formatRelativeTime(snapshot.fetchedAt) || "刚刚"}
              </span>
            </div>

            {/* Tab Content */}
            <div className="min-h-0 flex-1 overflow-y-auto p-4 sm:p-5">
              {activeTab === "overview" && (
                <div className="space-y-4 text-xs">
                  {/* Goal / Headline Card */}
                  {(snapshot.overview || snapshot.plan) && (
                    <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-4">
                      <div className="flex flex-wrap items-center gap-2">
                        {snapshot.overview?.phaseLabel && (
                          <span className="inline-flex items-center rounded-full border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2.5 py-0.5 text-[11px] font-semibold text-[var(--accent)]">
                            {snapshot.overview.phaseIndex !== null &&
                            snapshot.overview.phaseTotal !== null &&
                            snapshot.overview.phaseTotal > 0
                              ? `阶段 ${snapshot.overview.phaseIndex}/${snapshot.overview.phaseTotal} · ${snapshot.overview.phaseLabel}`
                              : snapshot.overview.phaseLabel}
                          </span>
                        )}
                        {snapshot.overview?.source && (
                          <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                            {snapshot.overview.source === "plan" ? "plan.json" : "view.json"}
                          </span>
                        )}
                      </div>
                      <h3 className="mt-2 text-[15px] font-semibold text-[var(--fg-primary)]">
                        {snapshot.overview?.headline || snapshot.plan?.goalTitle || snapshot.title}
                      </h3>
                      {(snapshot.overview?.summary || snapshot.plan?.goalLine) && (
                        <p className="mt-1 leading-relaxed text-[var(--fg-secondary)]">
                          {snapshot.overview?.summary || snapshot.plan?.goalLine}
                        </p>
                      )}
                    </div>
                  )}

                  {/* Attention Alerts */}
                  {allAttention.length > 0 && (
                    <div className="space-y-2">
                      <div className="flex items-center gap-1.5 px-1 text-xs font-semibold text-[var(--warning)]">
                        <ShieldAlert className="h-3.5 w-3.5" />
                        需关注告警 ({allAttention.length})
                      </div>
                      <div className="space-y-2">
                        {allAttention.map((att) => {
                          const isHigh = att.severity === "high";
                          return (
                            <button
                              key={att.id}
                              type="button"
                              onClick={() => handleJumpAttention(att)}
                              className={`flex w-full items-start gap-2.5 rounded-xl border p-3 text-left transition hover:brightness-105 ${
                                isHigh
                                  ? "border-[var(--danger)]/35 bg-[var(--danger-soft)]"
                                  : "border-[var(--warning)]/35 bg-[var(--warning-soft)]"
                              }`}
                            >
                              <AlertTriangle
                                className={`mt-0.5 h-4 w-4 shrink-0 ${
                                  isHigh ? "text-[var(--danger)]" : "text-[var(--warning)]"
                                }`}
                              />
                              <div className="min-w-0 flex-1 space-y-0.5">
                                <div className="font-semibold text-[var(--fg-primary)]">{att.title}</div>
                                {att.why && <div className="text-[var(--fg-secondary)]">{att.why}</div>}
                              </div>
                              {(att.targetMember || att.targetSeq !== null) && (
                                <span className="shrink-0 rounded-md bg-[var(--bg-card)]/70 px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-secondary)]">
                                  {att.targetSeq !== null ? `#${att.targetSeq}` : `@${att.targetMember}`}
                                </span>
                              )}
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}

                  {/* Workstreams / Plan Threads */}
                  {(snapshot.overview?.workstreams.length ?? 0) > 0 && (
                    <div className="space-y-2">
                      <div className="px-1 text-xs font-medium text-[var(--fg-muted)]">
                        工作流与任务分工 ({snapshot.overview!.workstreams.length})
                      </div>
                      <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
                        {snapshot.overview!.workstreams.map((ws) => (
                          <div
                            key={ws.id}
                            className="flex flex-col justify-between gap-2.5 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3.5"
                          >
                            <div className="space-y-1.5">
                              <div className="flex items-start justify-between gap-2">
                                <span className="text-[13px] font-semibold text-[var(--fg-primary)]">
                                  {ws.title}
                                </span>
                                <span
                                  className={`shrink-0 rounded-full border px-2 py-0.5 text-[10.5px] font-medium ${workstreamStateTone(ws.state)}`}
                                >
                                  {formatWorkstreamStateLabel(ws.state)}
                                </span>
                              </div>
                              {ws.note && (
                                <p className="leading-relaxed text-[var(--fg-secondary)]">{ws.note}</p>
                              )}
                            </div>

                            {ws.owners.length > 0 && (
                              <div className="flex flex-wrap gap-1.5 border-t border-[var(--border-subtle)]/70 pt-2">
                                {ws.owners.map((owner) => {
                                  const m = memberByName.get(owner) ?? memberByName.get(owner.toLowerCase());
                                  const tone = m ? memberStatusTone(m.status) : null;
                                  const taskDesc = snapshot.plan?.tasks?.[owner] ?? m?.task ?? null;
                                  return (
                                    <button
                                      key={owner}
                                      type="button"
                                      title={taskDesc || owner}
                                      onClick={() => {
                                        if (m && onOpenMemberTranscript && m.conversationId) {
                                          onOpenMemberTranscript(m);
                                        } else {
                                          setActiveTab("members");
                                        }
                                      }}
                                      className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-1 text-[11px] text-[var(--fg-primary)] transition hover:border-[var(--accent-border)]"
                                    >
                                      {tone && (
                                        <span
                                          className={`h-1.5 w-1.5 rounded-full ${tone.dot} ${
                                            tone.pulse ? "living-dot" : ""
                                          }`}
                                        />
                                      )}
                                      <span className="font-mono-tabular font-medium">{owner}</span>
                                      {m && (
                                        <span className="text-[10px] text-[var(--fg-muted)]">
                                          {formatSwarmMemberStatusLabel(m.status)}
                                        </span>
                                      )}
                                    </button>
                                  );
                                })}
                              </div>
                            )}
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  {/* Legacy Milestones & Risks */}
                  {((snapshot.overview?.milestones.length ?? 0) > 0 ||
                    (snapshot.overview?.risks.length ?? 0) > 0) && (
                    <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                      {(snapshot.overview?.milestones.length ?? 0) > 0 && (
                        <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3.5">
                          <div className="mb-2 flex items-center gap-1.5 font-semibold text-[var(--success)]">
                            <CheckCircle2 className="h-3.5 w-3.5" />
                            关键里程碑
                          </div>
                          <ul className="space-y-1 text-[var(--fg-secondary)]">
                            {snapshot.overview!.milestones.map((m, i) => (
                              <li key={i} className="flex items-start gap-1.5">
                                <span className="mt-1 h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--success)]" />
                                <span>{m}</span>
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}
                      {(snapshot.overview?.risks.length ?? 0) > 0 && (
                        <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3.5">
                          <div className="mb-2 flex items-center gap-1.5 font-semibold text-[var(--warning)]">
                            <AlertTriangle className="h-3.5 w-3.5" />
                            潜在风险
                          </div>
                          <ul className="space-y-1 text-[var(--fg-secondary)]">
                            {snapshot.overview!.risks.map((r, i) => (
                              <li key={i} className="flex items-start gap-1.5">
                                <span className="mt-1 h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--warning)]" />
                                <span>{r}</span>
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}
                    </div>
                  )}

                  {/* Quick Live Roster Strip inside Overview */}
                  {snapshot.members.length > 0 && (
                    <div className="space-y-2">
                      <div className="flex items-center justify-between px-1">
                        <span className="text-xs font-medium text-[var(--fg-muted)]">
                          成员实时状态 ({snapshot.members.length})
                        </span>
                        <button
                          type="button"
                          onClick={() => setActiveTab("members")}
                          className="text-[11px] text-[var(--accent)] hover:underline"
                        >
                          查看全部花名册 →
                        </button>
                      </div>
                      <div className="flex flex-wrap gap-1.5">
                        {snapshot.members.map((m) => {
                          const tone = memberStatusTone(m.status);
                          return (
                            <button
                              key={m.name}
                              type="button"
                              onClick={() => {
                                if (onOpenMemberTranscript && m.conversationId) {
                                  onOpenMemberTranscript(m);
                                } else {
                                  setActiveTab("members");
                                }
                              }}
                              className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs transition hover:border-[var(--accent-border)]"
                            >
                              <span
                                className={`h-2 w-2 rounded-full ${tone.dot} ${tone.pulse ? "living-dot" : ""}`}
                              />
                              <span className="font-mono-tabular font-medium text-[var(--fg-primary)]">
                                {m.name}
                              </span>
                              <span className="text-[10.5px] text-[var(--fg-muted)]">
                                {formatSwarmMemberStatusLabel(m.status)}
                              </span>
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}

                  {!snapshot.overview && !snapshot.plan && allAttention.length === 0 && (
                    <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-4 text-[var(--fg-muted)]">
                      总览计划尚未生成，可切换至「成员」或「公告板」查看各代理实时进度。
                    </div>
                  )}
                </div>
              )}

              {activeTab === "members" && (
                <div className="grid grid-cols-1 gap-2.5 text-xs sm:grid-cols-2">
                  {snapshot.members.map((member) => {
                    const tone = memberStatusTone(member.status);
                    const taskDesc = member.task || snapshot.plan?.tasks?.[member.name] || null;
                    const clickable = Boolean(onOpenMemberTranscript && member.conversationId);
                    return (
                      <div
                        key={member.name}
                        onClick={() => {
                          if (clickable && onOpenMemberTranscript) {
                            onOpenMemberTranscript(member);
                          }
                        }}
                        className={`flex flex-col gap-2 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3.5 transition ${
                          clickable ? "cursor-pointer hover:border-[var(--accent-border)]" : ""
                        }`}
                      >
                        <div className="flex items-start justify-between gap-2">
                          <div className="flex min-w-0 items-center gap-2">
                            <span
                              className={`h-2.5 w-2.5 shrink-0 rounded-full ${tone.dot} ${
                                tone.pulse ? "living-dot" : ""
                              }`}
                            />
                            <span className="truncate font-mono-tabular text-[13px] font-semibold text-[var(--fg-primary)]">
                              {member.name}
                            </span>
                            <span className="shrink-0 rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10px] text-[var(--fg-muted)]">
                              {member.role}
                            </span>
                          </div>
                          <div className="flex shrink-0 items-center gap-1.5">
                            {member.unreadCount > 0 && (
                              <span className="rounded-full bg-[var(--accent-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--accent)]">
                                {member.unreadCount} 未读
                              </span>
                            )}
                            <span
                              className={`rounded-full border px-2 py-0.5 text-[10.5px] font-medium ${tone.badge}`}
                            >
                              {formatSwarmMemberStatusLabel(member.status)}
                            </span>
                          </div>
                        </div>

                        {taskDesc && (
                          <div className="rounded-xl bg-[var(--bg-card-alt)]/75 px-2.5 py-1.5 leading-relaxed text-[var(--fg-secondary)]">
                            {taskDesc}
                          </div>
                        )}

                        {member.lastError ? (
                          <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-1.5 text-[var(--danger)]">
                            {member.lastError}
                          </div>
                        ) : member.activity ? (
                          <div className="flex items-center gap-1.5 text-[var(--accent)]">
                            {member.status === "working" && <Loader2 className="h-3 w-3 shrink-0 animate-spin" />}
                            <span className="truncate">{member.activity}</span>
                          </div>
                        ) : null}

                        <div className="mt-auto flex flex-wrap items-center gap-2 pt-1 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                          {member.model && (
                            <span className="inline-flex items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-1.5 py-0.5">
                              <Cpu className="h-2.5 w-2.5 text-[var(--accent)]" />
                              {member.model}
                            </span>
                          )}
                          {member.workspaceMode && member.workspaceMode !== "inherit" && (
                            <span className="inline-flex items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-1.5 py-0.5">
                              <GitBranch className="h-2.5 w-2.5" />
                              {member.workspaceMode}
                            </span>
                          )}
                          <span>已读 #{member.lastReadSeq}</span>
                          {member.stepCount > 0 && <span>· {member.stepCount} 步</span>}
                          {member.updatedAtMs && (
                            <span className="ml-auto">
                              {formatRelativeTime(new Date(member.updatedAtMs).toISOString())}
                            </span>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}

              {activeTab === "board" && (
                <div className="space-y-3 text-xs">
                  {/* Controls */}
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-1">
                      <button
                        type="button"
                        onClick={() => setMentionFilter(null)}
                        className={`rounded-lg px-2 py-1 text-[11px] font-medium transition ${
                          mentionFilter === null
                            ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "bg-[var(--bg-card)] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                        }`}
                      >
                        全部 ({snapshot.posts.length})
                      </button>
                      {mentionOptions.map((m) => (
                        <button
                          key={m}
                          type="button"
                          onClick={() => setMentionFilter((prev) => (prev === m ? null : m))}
                          className={`rounded-lg px-2 py-1 font-mono-tabular text-[11px] transition ${
                            mentionFilter === m
                              ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                              : "bg-[var(--bg-card)] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                          }`}
                        >
                          @{m}
                        </button>
                      ))}
                    </div>

                    <button
                      type="button"
                      onClick={() => setNewestFirst((v) => !v)}
                      className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    >
                      <ArrowDownUp className="h-3 w-3" />
                      {newestFirst ? "最新在前" : "时间正序"}
                    </button>
                  </div>

                  {filteredPosts.length === 0 ? (
                    <div className="py-12 text-center text-[var(--fg-muted)]">暂无匹配的公告消息</div>
                  ) : (
                    <div className="space-y-2.5">
                      {filteredPosts.map((post) => {
                        const agentMember =
                          memberByName.get(post.agent) ?? memberByName.get(post.agent.toLowerCase());
                        const isHighlighted = highlightSeq === post.seq;
                        const isDonePost = /\[done\]/i.test(post.text);
                        return (
                          <div
                            key={post.seq}
                            className={`rounded-2xl border p-3.5 transition ${
                              isHighlighted
                                ? "border-[var(--accent)] bg-[var(--accent-soft)]/35"
                                : "border-[var(--border-subtle)] bg-[var(--bg-card)]"
                            }`}
                          >
                            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)]/70 pb-2">
                              <div className="flex items-center gap-1.5">
                                <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[11px] font-semibold text-[var(--accent)]">
                                  #{post.seq}
                                </span>
                                <span className="font-mono-tabular font-semibold text-[var(--fg-primary)]">
                                  {post.agent}
                                </span>
                                {agentMember && (
                                  <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-px text-[10px] text-[var(--fg-muted)]">
                                    {agentMember.role}
                                  </span>
                                )}
                                {post.kind === "brief" && (
                                  <span className="rounded bg-[var(--accent-soft)] px-1.5 py-px text-[10px] text-[var(--accent)]">
                                    任务单
                                  </span>
                                )}
                                {isDonePost && (
                                  <span className="rounded bg-[var(--success-soft)] px-1.5 py-px text-[10px] font-medium text-[var(--success)]">
                                    已完成
                                  </span>
                                )}
                              </div>
                              {post.time && (
                                <span className="font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                                  {post.time}
                                </span>
                              )}
                            </div>

                            {post.mentions.length > 0 && (
                              <div className="mt-2 flex flex-wrap gap-1">
                                {post.mentions.map((m) => (
                                  <button
                                    key={m}
                                    type="button"
                                    onClick={() => setMentionFilter((prev) => (prev === m ? null : m))}
                                    className="rounded-md bg-[var(--accent-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-medium text-[var(--accent)] hover:brightness-110"
                                  >
                                    @{m}
                                  </button>
                                ))}
                              </div>
                            )}

                            <div className="mt-2 whitespace-pre-wrap break-words leading-relaxed text-[var(--fg-secondary)]">
                              {renderTextWithMentions(post.text)}
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>
              )}
            </div>
          </>
        )}
      </div>
    </div>
  );
}
