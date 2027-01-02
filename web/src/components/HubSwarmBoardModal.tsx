import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  Archive,
  ArrowDownUp,
  ArrowUp,
  Brain,
  Check,
  CheckCircle2,
  Clock,
  Copy,
  Cpu,
  Eye,
  EyeOff,
  GitBranch,
  Hash,
  Image as ImageIcon,
  Layers,
  Loader2,
  MessageSquare,
  RefreshCw,
  Search,
  Send,
  ShieldAlert,
  Sparkles,
  Users,
  Wrench,
  X,
  Zap,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { copyTextToClipboard, formatRelativeTime } from "../lib/format";
import {
  computeSwarmCounts,
  deriveChannelsFromSnapshot,
  deriveScreenshotsFromSnapshot,
  extractPostChannelMentions,
  extractPostMentions,
  extractPostTags,
  extractStandalonePlanTasks,
  formatSwarmControlMessage,
  formatSwarmMemberStatusLabel,
  formatSwarmRoleLabel,
  formatWorkstreamStateLabel,
  groupPlanWorkstreamsByOutcome,
  isSwarmRoleWorker,
  normalizePostChannel,
  preprocessSwarmPostMarkdown,
  type SwarmBoardOpenIntent,
  type SwarmModalTab,
  type SwarmPostTag,
} from "../lib/swarm";
import type {
  SwarmAttentionItem,
  SwarmBoardPost,
  SwarmMemberInfo,
  SwarmScreenshotItem,
  SwarmSnapshot,
  SwarmSummaryBrief,
  SwarmUpdatedWsEvent,
  SwarmWorkstreamItem,
} from "../types/api";
import { MarkdownRenderer } from "./MarkdownRenderer";
import {
  SwarmScreenshotGallery,
  SwarmScreenshotLightbox,
  SwarmScreenshotThumb,
  SwarmWorkerDetailPane,
  swarmMemberStatusTone,
} from "./SwarmSubViews";

export { formatSwarmMemberStatusLabel, formatWorkstreamStateLabel };

type MemberFilter = "all" | "working" | "alert" | "killed";

interface HubSwarmBoardModalProps {
  api: ApsisApiClient;
  threadId: string;
  threadTitle?: string;
  initialSnapshot?: SwarmSnapshot | null;
  initialIntent?: SwarmBoardOpenIntent | null;
  subscribeSwarmUpdated?: (cb: (ev: SwarmUpdatedWsEvent) => void) => () => void;
  onInsertDraft?: (text: string) => void;
  onSelectRecentSwarm?: (coordinatorConvId: string) => boolean;
  onClose: () => void;
}

const ACTIVE_POLL_INTERVAL_MS = 3500;
const IDLE_POLL_INTERVAL_MS = 8000;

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

function postTagMeta(tag: SwarmPostTag): { label: string; className: string } {
  switch (tag) {
    case "done":
      return {
        label: "已完成",
        className: "border border-[var(--success)]/35 bg-[var(--success-soft)] text-[var(--success)]",
      };
    case "stall":
      return {
        label: "停滞告警",
        className: "border border-[var(--warning)]/40 bg-[var(--warning-soft)] text-[var(--warning)]",
      };
    case "quota":
      return {
        label: "额度受限",
        className: "border border-[var(--danger)]/40 bg-[var(--danger-soft)] text-[var(--danger)]",
      };
    case "blocked":
      return {
        label: "受阻",
        className: "border border-[var(--warning)]/35 bg-[var(--warning-soft)] text-[var(--warning)]",
      };
  }
}

export function HubSwarmBoardModal({
  api,
  threadId,
  threadTitle,
  initialSnapshot,
  initialIntent,
  subscribeSwarmUpdated,
  onInsertDraft,
  onSelectRecentSwarm,
  onClose,
}: HubSwarmBoardModalProps) {
  const [snapshot, setSnapshot] = useState<SwarmSnapshot | null>(initialSnapshot ?? null);
  const [olderPosts, setOlderPosts] = useState<SwarmBoardPost[]>([]);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [hasMoreOlder, setHasMoreOlder] = useState<boolean | null>(null);
  const [recentSwarms, setRecentSwarms] = useState<SwarmSummaryBrief[]>([]);
  const [loading, setLoading] = useState(!initialSnapshot);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [liveSyncedAt, setLiveSyncedAt] = useState<number | null>(null);

  const [activeTab, setActiveTab] = useState<SwarmModalTab>(initialIntent?.tab ?? "overview");
  const [channelFilter, setChannelFilter] = useState<string>(initialIntent?.channel ?? "all");
  const [newestFirst, setNewestFirst] = useState(true);
  const [mentionFilter, setMentionFilter] = useState<string | null>(null);
  const [boardSearch, setBoardSearch] = useState("");
  const [highlightSeq, setHighlightSeq] = useState<number | null>(initialIntent?.seq ?? null);
  const [pendingScrollSeq, setPendingScrollSeq] = useState<number | null>(initialIntent?.seq ?? null);

  const [memberFilter, setMemberFilter] = useState<MemberFilter>("all");
  const [showRoleWorkers, setShowRoleWorkers] = useState(true);
  const [selectedMemberName, setSelectedMemberName] = useState<string | null>(
    initialIntent?.member ?? null,
  );

  const [lightboxIndex, setLightboxIndex] = useState<number | null>(null);
  const [copiedCmd, setCopiedCmd] = useState(false);
  const [copiedSeq, setCopiedSeq] = useState<number | null>(null);

  const [coordMsgText, setCoordMsgText] = useState("");
  const [sendingCoordMsg, setSendingCoordMsg] = useState(false);
  const [coordMsgStatus, setCoordMsgStatus] = useState<{ kind: "ok" | "err"; text: string } | null>(null);

  // Scroll preservation state for Board feed
  const [previewSwarmConvId, setPreviewSwarmConvId] = useState<string | null>(null);
  const scrollContainerRef = useRef<HTMLDivElement | null>(null);
  const activeTabRef = useRef(activeTab);
  activeTabRef.current = activeTab;
  const newestFirstRef = useRef(newestFirst);
  newestFirstRef.current = newestFirst;
  const prevHeadSeqRef = useRef<number>(initialSnapshot?.headSeq ?? 0);
  const pendingScrollCompensationRef = useRef<{ prevScrollHeight: number; prevScrollTop: number } | null>(null);
  const [unseenNewCount, setUnseenNewCount] = useState(0);

  const fetchLatest = useCallback(
    async (manual = false) => {
      if (manual) setRefreshing(true);
      try {
        const snap = previewSwarmConvId
          ? await api.getHubSwarmById(previewSwarmConvId)
          : await api.getThreadHubSwarm(threadId);
        // Capture scroll geometry before prepending new posts in newestFirst mode
        const sc = scrollContainerRef.current;
        if (
          sc &&
          activeTabRef.current === "board" &&
          snap.found &&
          snap.headSeq > prevHeadSeqRef.current &&
          prevHeadSeqRef.current > 0
        ) {
          const delta = snap.headSeq - prevHeadSeqRef.current;
          if (newestFirstRef.current && sc.scrollTop > 48) {
            pendingScrollCompensationRef.current = {
              prevScrollHeight: sc.scrollHeight,
              prevScrollTop: sc.scrollTop,
            };
            setUnseenNewCount((n) => n + delta);
          } else if (!newestFirstRef.current && sc.scrollHeight - sc.scrollTop - sc.clientHeight > 64) {
            setUnseenNewCount((n) => n + delta);
          }
        }
        prevHeadSeqRef.current = snap.headSeq;
        setSnapshot(snap);
        setLiveSyncedAt(Date.now());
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
    [api, threadId, previewSwarmConvId],
  );

  // Restore scroll position after prepending new posts in newestFirst mode
  useLayoutEffect(() => {
    const comp = pendingScrollCompensationRef.current;
    const sc = scrollContainerRef.current;
    if (!comp || !sc) return;
    pendingScrollCompensationRef.current = null;
    const addedHeight = sc.scrollHeight - comp.prevScrollHeight;
    if (addedHeight > 0) {
      sc.scrollTop = comp.prevScrollTop + addedHeight;
    }
  }, [snapshot?.posts.length, snapshot?.headSeq]);

  // Apply deep-link open intent if changed
  useEffect(() => {
    if (!initialIntent) return;
    if (initialIntent.tab) setActiveTab(initialIntent.tab);
    if (initialIntent.channel) setChannelFilter(initialIntent.channel);
    if (initialIntent.seq) {
      setHighlightSeq(initialIntent.seq);
      setPendingScrollSeq(initialIntent.seq);
      setActiveTab("board");
    }
    if (initialIntent.member) {
      setSelectedMemberName(initialIntent.member);
    }
  }, [initialIntent]);

  // Smart polling fallback (slower when WS push is active or swarm is idle)
  useEffect(() => {
    let cancelled = false;
    let timer: number | null = null;
    const tick = async () => {
      if (cancelled) return;
      await fetchLatest(false);
      if (!cancelled) {
        const isBusy = Boolean(snapshot?.workingCount && snapshot.workingCount > 0);
        const interval = isBusy ? ACTIVE_POLL_INTERVAL_MS : IDLE_POLL_INTERVAL_MS;
        timer = window.setTimeout(() => void tick(), interval);
      }
    };
    void tick();
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [fetchLatest, snapshot?.workingCount]);

  // Real-time WS push subscription (`swarm.updated`)
  useEffect(() => {
    if (!subscribeSwarmUpdated) return;
    return subscribeSwarmUpdated((ev) => {
      if (ev.threadId !== threadId) return;
      void fetchLatest(false);
    });
  }, [subscribeSwarmUpdated, threadId, fetchLatest]);

  // Esc key priority: Lightbox -> Worker Detail Drawer -> Modal
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== "Escape") return;
      if (lightboxIndex !== null) {
        setLightboxIndex(null);
      } else if (selectedMemberName) {
        setSelectedMemberName(null);
      } else {
        onClose();
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [lightboxIndex, selectedMemberName, onClose]);

  const counts = useMemo(
    () => (snapshot?.found ? computeSwarmCounts(snapshot) : null),
    [snapshot],
  );

  const memberByName = useMemo(() => {
    const map = new Map<string, SwarmMemberInfo>();
    for (const m of snapshot?.members ?? []) {
      map.set(m.name, m);
      map.set(m.name.toLowerCase(), m);
    }
    return map;
  }, [snapshot?.members]);

  const selectedMember = useMemo(() => {
    if (!selectedMemberName) return null;
    return (
      memberByName.get(selectedMemberName) ??
      memberByName.get(selectedMemberName.toLowerCase()) ??
      null
    );
  }, [selectedMemberName, memberByName]);

  const channels = useMemo(
    () => (snapshot?.found ? deriveChannelsFromSnapshot(snapshot) : []),
    [snapshot],
  );

  const activeChannelMeta = useMemo(() => {
    if (channelFilter === "all") return null;
    return channels.find((c) => normalizePostChannel(c.name) === channelFilter) ?? null;
  }, [channels, channelFilter]);

  const screenshots: SwarmScreenshotItem[] = useMemo(
    () => (snapshot?.found ? deriveScreenshotsFromSnapshot(snapshot) : []),
    [snapshot],
  );

  const screenshotIndexById = useMemo(() => {
    const map = new Map<string, number>();
    screenshots.forEach((s, idx) => {
      if (s.id) map.set(s.id, idx);
      if (s.assetUrl) map.set(s.assetUrl, idx);
    });
    return map;
  }, [screenshots]);

  const allAttention: SwarmAttentionItem[] = useMemo(() => {
    if (!snapshot) return [];
    const items: SwarmAttentionItem[] = [];
    const seen = new Set<string>();
    const pushUnique = (prefix: string, item: SwarmAttentionItem) => {
      const key = `${prefix}:${item.id}`;
      if (seen.has(key)) return;
      seen.add(key);
      items.push({ ...item, id: key });
    };
    if (snapshot.stall) {
      pushUnique("stall", {
        id: `seq-${snapshot.stall.seq}`,
        kind: "stuck",
        severity: "high",
        title: `蜂群停滞告警 (${snapshot.stall.agent})`,
        why: snapshot.stall.text.slice(0, 220),
        targetMember: null,
        targetSeq: snapshot.stall.seq,
      });
    }
    for (const a of snapshot.systemAttention) pushUnique("sys", a);
    for (const a of snapshot.overview?.attention ?? []) pushUnique("ov", a);
    return items;
  }, [snapshot]);

  const workstreams = useMemo<SwarmWorkstreamItem[]>(() => {
    if (!snapshot) return [];
    if ((snapshot.overview?.workstreams.length ?? 0) > 0) {
      return snapshot.overview!.workstreams;
    }
    // Synthesize directly from plan.json if overview is null
    if (snapshot.plan) {
      if (snapshot.plan.threads.length > 0) {
        return snapshot.plan.threads.map((th) => ({
          id: th.id,
          title: th.title,
          owners: th.tasks,
          state:
            th.status === "done" ||
            th.status === "active" ||
            th.status === "blocked" ||
            th.status === "review" ||
            th.status === "failed" ||
            th.status === "queued"
              ? th.status
              : "active",
          note: th.summary || th.goal || "",
        }));
      }
      return Object.entries(snapshot.plan.tasks).map(([worker, desc]) => ({
        id: `task-${worker}`,
        title: worker,
        owners: [worker],
        state: "active",
        note: desc,
      }));
    }
    return [];
  }, [snapshot]);

  const outcomeGroups = useMemo(() => groupPlanWorkstreamsByOutcome(workstreams), [workstreams]);
  const standaloneTasks = useMemo(
    () => (snapshot?.found ? extractStandalonePlanTasks(snapshot) : []),
    [snapshot],
  );

  const visibleMembers = useMemo(() => {
    const base = snapshot?.members ?? [];
    return base.filter((m) => {
      if (!showRoleWorkers && isSwarmRoleWorker(m)) return false;
      if (memberFilter === "working") return m.status === "working";
      if (memberFilter === "alert") {
        return m.status === "error" || m.status === "quota" || m.status === "stuck";
      }
      if (memberFilter === "killed") return m.killed || m.status === "killed";
      return true;
    });
  }, [snapshot?.members, showRoleWorkers, memberFilter]);

  useEffect(() => {
    setOlderPosts([]);
    setHasMoreOlder(null);
    setPreviewSwarmConvId(null);
  }, [threadId]);

  const allPosts: SwarmBoardPost[] = useMemo(() => {
    const current = snapshot?.posts ?? [];
    if (olderPosts.length === 0) return current;
    const bySeq = new Map<number, SwarmBoardPost>();
    for (const p of olderPosts) bySeq.set(p.seq, p);
    for (const p of current) bySeq.set(p.seq, p);
    return Array.from(bySeq.values()).sort((a, b) => a.seq - b.seq);
  }, [olderPosts, snapshot?.posts]);

  const canLoadOlderPosts = hasMoreOlder ?? Boolean(snapshot?.hasMorePosts);

  const handleLoadOlderPosts = async () => {
    if (loadingOlder || allPosts.length === 0) return;
    const oldestSeq = allPosts[0].seq;
    if (oldestSeq <= 1) {
      setHasMoreOlder(false);
      return;
    }
    setLoadingOlder(true);
    try {
      const older = previewSwarmConvId
        ? await api.getHubSwarmById(previewSwarmConvId, { before: oldestSeq, limit: 100 })
        : await api.getThreadHubSwarm(threadId, { before: oldestSeq, limit: 100 });
      if (older.posts.length > 0) {
        setOlderPosts((prev) => {
          const map = new Map<number, SwarmBoardPost>();
          for (const p of older.posts) map.set(p.seq, p);
          for (const p of prev) map.set(p.seq, p);
          return Array.from(map.values()).sort((a, b) => a.seq - b.seq);
        });
      }
      setHasMoreOlder(Boolean(older.hasMorePosts) && older.posts.length > 0);
    } catch (err) {
      setError(err instanceof Error ? err.message : "加载更早公告失败");
    } finally {
      setLoadingOlder(false);
    }
  };

  const mentionOptions = useMemo(() => {
    const set = new Set<string>();
    for (const p of allPosts) {
      if (p.control) continue;
      for (const m of extractPostMentions(p)) set.add(m);
    }
    return Array.from(set).sort();
  }, [allPosts]);

  const filteredPosts: SwarmBoardPost[] = useMemo(() => {
    const q = boardSearch.trim().toLowerCase();
    const list = allPosts.filter((p) => {
      const ch = normalizePostChannel(p.channel);
      if (channelFilter !== "all") {
        const chMentions = extractPostChannelMentions(p);
        const controlTarget = p.control ? normalizePostChannel(p.control.channel) : null;
        if (ch !== channelFilter && !chMentions.includes(channelFilter) && controlTarget !== channelFilter) {
          return false;
        }
      }
      if (mentionFilter) {
        const mentions = extractPostMentions(p);
        if (!mentions.includes(mentionFilter) && p.agent.toLowerCase() !== mentionFilter) {
          return false;
        }
      }
      if (q) {
        const hit =
          p.text.toLowerCase().includes(q) ||
          p.agent.toLowerCase().includes(q) ||
          `#${p.seq}` === q ||
          ch.includes(q);
        if (!hit) return false;
      }
      return true;
    });
    return newestFirst ? [...list].reverse() : list;
  }, [allPosts, channelFilter, mentionFilter, boardSearch, newestFirst]);

  // Smoothly scroll to jumped #seq once Board tab renders
  useEffect(() => {
    if (activeTab !== "board" || pendingScrollSeq === null) return;
    const seq = pendingScrollSeq;
    const raf = window.requestAnimationFrame(() => {
      const container = scrollContainerRef.current;
      const el = container?.querySelector<HTMLElement>(`[data-swarm-seq="${seq}"]`);
      if (el) {
        el.scrollIntoView({ behavior: "smooth", block: "center" });
        setPendingScrollSeq(null);
      }
    });
    return () => window.cancelAnimationFrame(raf);
  }, [activeTab, pendingScrollSeq, filteredPosts.length]);

  const jumpToSeq = useCallback(
    (seq: number) => {
      const targetPost = allPosts.find((p) => p.seq === seq);
      if (targetPost) {
        const targetCh = normalizePostChannel(targetPost.channel);
        if (channelFilter !== "all" && channelFilter !== targetCh) {
          setChannelFilter("all");
        }
      } else {
        setChannelFilter("all");
      }
      setMentionFilter(null);
      setBoardSearch("");
      setHighlightSeq(seq);
      setPendingScrollSeq(seq);
      setActiveTab("board");
      setUnseenNewCount(0);
    },
    [allPosts, channelFilter],
  );

  const openMemberDrillDown = useCallback((name: string) => {
    const clean = name.trim().replace(/^@/, "");
    const matched = memberByName.get(clean) ?? memberByName.get(clean.toLowerCase());
    if (matched) {
      setSelectedMemberName(matched.name);
    } else {
      setMentionFilter(clean.toLowerCase());
      setActiveTab("board");
    }
  }, [memberByName]);

  const handleJumpAttention = (att: SwarmAttentionItem) => {
    if (att.targetSeq !== null) {
      jumpToSeq(att.targetSeq);
    } else if (att.targetMember) {
      openMemberDrillDown(att.targetMember);
    }
  };

  const handleJumpToLatestPosts = () => {
    setUnseenNewCount(0);
    const sc = scrollContainerRef.current;
    if (!sc) return;
    sc.scrollTo({ top: newestFirst ? 0 : sc.scrollHeight, behavior: "smooth" });
  };

  const handleSendCoordinatorMessage = async () => {
    const txt = coordMsgText.trim();
    if (!txt || sendingCoordMsg) return;
    setSendingCoordMsg(true);
    setCoordMsgStatus(null);
    try {
      await api.sendSwarmMessage(threadId, { text: txt, target: "coordinator", mode: "auto" });
      setCoordMsgText("");
      setCoordMsgStatus({ kind: "ok", text: "已向协调者发送指令" });
      void fetchLatest(true);
    } catch (err) {
      setCoordMsgStatus({
        kind: "err",
        text: err instanceof Error ? err.message : "发送失败",
      });
    } finally {
      setSendingCoordMsg(false);
    }
  };

  const openSplitView = Boolean(selectedMember);

  return (
    <>
      <div
        className="fixed inset-0 z-50 flex items-end justify-center bg-black/55 p-0 backdrop-blur-xs sm:items-center sm:p-4"
        onClick={(e) => {
          if (e.target === e.currentTarget) onClose();
        }}
      >
        <div
          className={`animate-bloom flex h-[90dvh] w-full flex-col overflow-hidden rounded-t-2xl border border-[var(--border-strong)] bg-[var(--bg-canvas)] shadow-2xl transition-[max-width] duration-200 sm:h-[86dvh] sm:rounded-2xl ${
            openSplitView ? "max-w-6xl" : "max-w-5xl"
          }`}
        >
          {/* Header */}
          <div className="flex shrink-0 items-center justify-between gap-2.5 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)] px-4 py-3">
            <div className="flex min-w-0 items-center gap-2.5">
              <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]">
                <Users className="h-4.5 w-4.5" />
              </div>
              <div className="min-w-0">
                <div className="flex flex-wrap items-center gap-1.5">
                  <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                    {snapshot?.found && snapshot.title ? snapshot.title : threadTitle || "Swarm 蜂群看板"}
                  </h2>
                  {snapshot?.found && snapshot.closed && (
                    <span className="shrink-0 rounded-full border border-[var(--success)]/35 bg-[var(--success-soft)] px-2 py-px text-[10px] font-medium text-[var(--success)]">
                      已完结
                    </span>
                  )}
                  {snapshot?.found && snapshot.needsYou && (
                    <span className="shrink-0 rounded-full border border-[var(--warning)]/40 bg-[var(--warning-soft)] px-2 py-px text-[10px] font-semibold text-[var(--warning)]">
                      等待你的回复
                    </span>
                  )}
                  {snapshot?.swarmMeta?.backend && (
                    <span className="hidden shrink-0 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-card)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-muted)] sm:inline">
                      {snapshot.swarmMeta.backend}
                    </span>
                  )}
                </div>

                <div className="mt-0.5 flex flex-wrap items-center gap-x-1.5 gap-y-0.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                  {snapshot?.found && counts ? (
                    <>
                      <span className="inline-flex items-center gap-1 text-[var(--fg-secondary)]">
                        <span
                          className={`h-1.5 w-1.5 rounded-full ${
                            counts.workingCount > 0
                              ? "bg-[var(--success)] living-dot"
                              : counts.errorCount > 0 || counts.stuckCount > 0
                                ? "bg-[var(--warning)]"
                                : "bg-[var(--fg-muted)]/60"
                          }`}
                        />
                        {counts.workingCount}/{counts.totalWorkers} 运行中
                      </span>
                      <span>·</span>
                      <span>{counts.waitingCount} 待命</span>
                      {counts.stoppedCount > 0 && (
                        <>
                          <span>·</span>
                          <span>{counts.stoppedCount} 已暂停</span>
                        </>
                      )}
                      {counts.errorCount > 0 && (
                        <>
                          <span>·</span>
                          <span className="text-[var(--danger)]">{counts.errorCount} 异常</span>
                        </>
                      )}
                      {counts.stuckCount > 0 && (
                        <>
                          <span>·</span>
                          <span className="text-[var(--warning)]">{counts.stuckCount} 卡住</span>
                        </>
                      )}
                      {counts.killedCount > 0 && (
                        <>
                          <span>·</span>
                          <span>{counts.killedCount} 已结束</span>
                        </>
                      )}
                      <span>·</span>
                      <span>公告 #{snapshot.headSeq}</span>
                    </>
                  ) : (
                    <span>直读本机 Swarm 协作态 · WS 实时同步</span>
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
            <div className="flex shrink-0 items-center gap-2 border-b border-[var(--danger)]/30 bg-[var(--danger-soft)] px-4 py-2 text-xs text-[var(--danger)]">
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
            <div className="safe-bottom flex-1 space-y-4 overflow-y-auto p-4 sm:p-5">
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
                      在当前 Antigravity Hub 会话中发送{" "}
                      <code className="rounded bg-[var(--bg-code)] px-1.5 py-0.5 font-mono-tabular text-[var(--accent)]">
                        /swarm
                      </code>{" "}
                      即可调度协调者与多名并行子代理协作，并在此实时监控计划、频道公告板、截图时间线与成员轨迹。
                    </p>
                    <div className="flex flex-wrap items-center gap-2 pt-2">
                      {onInsertDraft && (
                        <button
                          type="button"
                          onClick={() => onInsertDraft("/swarm ")}
                          className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)]"
                        >
                          <Sparkles className="h-3.5 w-3.5" />
                          插入 /swarm 到输入框
                        </button>
                      )}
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
                    {recentSwarms.map((sw) => {
                      return (
                        <button
                          key={sw.coordinatorConvId}
                          type="button"
                          onClick={() => {
                            const switched = onSelectRecentSwarm?.(sw.coordinatorConvId);
                            if (!switched) {
                              setLoading(true);
                              setOlderPosts([]);
                              setHasMoreOlder(null);
                              prevHeadSeqRef.current = 0;
                              setPreviewSwarmConvId(sw.coordinatorConvId);
                            }
                          }}
                          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-left text-xs transition hover:border-[var(--accent-border)]"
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
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}
            </div>
          ) : (
            <div className="flex min-h-0 flex-1 overflow-hidden">
              {/* Primary Left / Full Pane (hidden on mobile when Worker Drill-Down is open) */}
              <div
                className={`flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden ${
                  openSplitView ? "hidden lg:flex" : "flex"
                }`}
              >
                {/* Tab Bar (horizontally scrollable on 390px mobile) */}
                <div className="flex shrink-0 items-center gap-1.5 overflow-x-auto border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/60 px-4 py-2 [scrollbar-width:none]">
                  {(
                    [
                      ["overview", "总览", Layers, allAttention.length],
                      ["members", `成员 (${snapshot.members.length})`, Users, counts ? counts.errorCount + counts.stuckCount : 0],
                      ["board", `公告板 (${allPosts.filter((p) => !p.control).length})`, MessageSquare, 0],
                      ["timeline", `截图 (${screenshots.length})`, ImageIcon, 0],
                    ] as const
                  ).map(([id, label, Icon, badge]) => {
                    const selected = activeTab === id;
                    return (
                      <button
                        key={id}
                        type="button"
                        onClick={() => {
                          setActiveTab(id);
                          if (id === "board") setUnseenNewCount(0);
                        }}
                        className={`inline-flex shrink-0 items-center gap-1.5 whitespace-nowrap rounded-xl px-3 py-1.5 text-xs font-medium transition ${
                          selected
                            ? "border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "border border-transparent bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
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
                  <span className="ml-auto hidden shrink-0 font-mono-tabular text-[10.5px] text-[var(--fg-muted)] sm:inline">
                    {subscribeSwarmUpdated ? "实时同步" : "自动刷新"} ·{" "}
                    {formatRelativeTime(
                      liveSyncedAt ? new Date(liveSyncedAt).toISOString() : snapshot.fetchedAt,
                    ) || "刚刚"}
                  </span>
                </div>

                {/* Scrollable Tab Content */}
                <div
                  ref={scrollContainerRef}
                  onScroll={() => {
                    if (activeTab !== "board" || unseenNewCount === 0) return;
                    const sc = scrollContainerRef.current;
                    if (!sc) return;
                    const atLiveEdge = newestFirst
                      ? sc.scrollTop < 32
                      : sc.scrollHeight - sc.scrollTop - sc.clientHeight < 48;
                    if (atLiveEdge) setUnseenNewCount(0);
                  }}
                  className="safe-bottom relative min-h-0 flex-1 overflow-y-auto p-4 sm:p-5"
                >
                  {/* TAB 1: OVERVIEW */}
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
                            {(snapshot.overview?.source || snapshot.plan) && (
                              <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                                {snapshot.overview?.source === "view" ? "view.json" : "plan.json"}
                              </span>
                            )}
                            {channels.length > 1 && (
                              <span className="rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--success)]">
                                {channels.filter((c) => !c.archived).length} 个活跃频道
                              </span>
                            )}
                          </div>
                          <h3 className="mt-2 text-[15px] font-semibold text-[var(--fg-primary)]">
                            {snapshot.plan?.goalTitle || snapshot.overview?.headline || snapshot.title}
                          </h3>
                          {(snapshot.plan?.goalLine || snapshot.overview?.summary || snapshot.overview?.runningSummary) && (
                            <p className="mt-1 leading-relaxed text-[var(--fg-secondary)]">
                              {snapshot.plan?.goalLine || snapshot.overview?.summary || snapshot.overview?.runningSummary}
                            </p>
                          )}
                        </div>
                      )}

                      {/* Attention & Stall Alerts */}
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
                                    <span className="shrink-0 rounded-md bg-[var(--bg-card)]/85 px-1.5 py-0.5 font-mono-tabular text-[10px] font-medium text-[var(--fg-secondary)]">
                                      {att.targetSeq !== null ? `#${att.targetSeq}` : `@${att.targetMember}`}
                                    </span>
                                  )}
                                </button>
                              );
                            })}
                          </div>
                        </div>
                      )}

                      {/* Outcome-Grouped Plan Threads / Workstreams */}
                      {outcomeGroups.length > 0 && (
                        <div className="space-y-3">
                          {outcomeGroups.map((group) => (
                            <div key={group.key} className="space-y-2">
                              <div className="flex items-center justify-between px-1">
                                <span
                                  className={`text-xs font-semibold ${
                                    group.key === "attention"
                                      ? "text-[var(--danger)]"
                                      : group.key === "active"
                                        ? "text-[var(--accent)]"
                                        : group.key === "done"
                                          ? "text-[var(--success)]"
                                          : "text-[var(--fg-muted)]"
                                  }`}
                                >
                                  {group.label} ({group.items.length})
                                </span>
                              </div>
                              <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
                                {group.items.map((ws) => {
                                  const pct =
                                    ws.progress && ws.progress.total > 0
                                      ? Math.min(100, Math.round((ws.progress.done / ws.progress.total) * 100))
                                      : null;
                                  return (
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
                                        {pct !== null && (
                                          <div className="space-y-1 pt-0.5">
                                            <div className="flex items-center justify-between font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                                              <span>{ws.progress?.label || "进度"}</span>
                                              <span>
                                                {ws.progress!.done}/{ws.progress!.total} ({pct}%)
                                              </span>
                                            </div>
                                            <div className="h-1.5 overflow-hidden rounded-full bg-[var(--bg-card-alt)]">
                                              <div
                                                className="h-full rounded-full bg-[var(--accent)] transition-all"
                                                style={{ width: `${pct}%` }}
                                              />
                                            </div>
                                          </div>
                                        )}
                                      </div>

                                      {ws.owners.length > 0 && (
                                        <div className="space-y-1.5 border-t border-[var(--border-subtle)]/70 pt-2">
                                          {ws.owners.map((owner) => {
                                            const m =
                                              memberByName.get(owner) ?? memberByName.get(owner.toLowerCase());
                                            const tone = m ? swarmMemberStatusTone(m.status) : null;
                                            const taskDesc =
                                              snapshot.plan?.tasks?.[owner] ??
                                              m?.task ??
                                              snapshot.overview?.now?.[owner] ??
                                              null;
                                            return (
                                              <button
                                                key={owner}
                                                type="button"
                                                onClick={() => openMemberDrillDown(owner)}
                                                className="flex w-full items-start gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/70 px-2.5 py-1.5 text-left transition hover:border-[var(--accent-border)]"
                                              >
                                                {tone && (
                                                  <span
                                                    className={`mt-1.5 h-1.5 w-1.5 shrink-0 rounded-full ${tone.dot} ${
                                                      tone.pulse ? "living-dot" : ""
                                                    }`}
                                                  />
                                                )}
                                                <div className="min-w-0 flex-1">
                                                  <div className="flex items-center justify-between gap-2">
                                                    <span className="truncate font-mono-tabular text-[11.5px] font-medium text-[var(--fg-primary)]">
                                                      @{owner}
                                                    </span>
                                                    {m && (
                                                      <span className="shrink-0 text-[10px] text-[var(--fg-muted)]">
                                                        {formatSwarmMemberStatusLabel(m.status)}
                                                      </span>
                                                    )}
                                                  </div>
                                                  {taskDesc && (
                                                    <div className="mt-0.5 line-clamp-2 text-[11px] leading-snug text-[var(--fg-secondary)]">
                                                      {taskDesc}
                                                    </div>
                                                  )}
                                                </div>
                                              </button>
                                            );
                                          })}
                                        </div>
                                      )}
                                    </div>
                                  );
                                })}
                              </div>
                            </div>
                          ))}
                        </div>
                      )}

                      {/* Standalone Plan Tasks not mapped to a thread */}
                      {standaloneTasks.length > 0 && (
                        <div className="space-y-2">
                          <div className="px-1 text-xs font-medium text-[var(--fg-muted)]">
                            其他成员任务 ({standaloneTasks.length})
                          </div>
                          <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                            {standaloneTasks.map(({ worker, task }) => {
                              const m = memberByName.get(worker) ?? memberByName.get(worker.toLowerCase());
                              const tone = m ? swarmMemberStatusTone(m.status) : null;
                              return (
                                <button
                                  key={worker}
                                  type="button"
                                  onClick={() => openMemberDrillDown(worker)}
                                  className="flex items-start gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-left transition hover:border-[var(--accent-border)]"
                                >
                                  {tone && (
                                    <span
                                      className={`mt-1.5 h-2 w-2 shrink-0 rounded-full ${tone.dot} ${
                                        tone.pulse ? "living-dot" : ""
                                      }`}
                                    />
                                  )}
                                  <div className="min-w-0 flex-1">
                                    <div className="font-mono-tabular font-semibold text-[var(--fg-primary)]">
                                      @{worker}
                                    </div>
                                    <div className="mt-0.5 text-[11.5px] leading-relaxed text-[var(--fg-secondary)]">
                                      {task}
                                    </div>
                                  </div>
                                </button>
                              );
                            })}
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
                                    <span className="mt-1.5 h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--success)]" />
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
                                    <span className="mt-1.5 h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--warning)]" />
                                    <span>{r}</span>
                                  </li>
                                ))}
                              </ul>
                            </div>
                          )}
                        </div>
                      )}

                      {/* Quick Screenshot Timeline Strip */}
                      {screenshots.length > 0 && (
                        <div className="space-y-2">
                          <div className="flex items-center justify-between px-1">
                            <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--fg-muted)]">
                              <ImageIcon className="h-3.5 w-3.5 text-[var(--accent)]" />
                              最新过程截图 ({screenshots.length})
                            </span>
                            <button
                              type="button"
                              onClick={() => setActiveTab("timeline")}
                              className="text-[11px] text-[var(--accent)] hover:underline"
                            >
                              查看时间线画廊 →
                            </button>
                          </div>
                          <div className="flex gap-2.5 overflow-x-auto pb-1 [scrollbar-width:none]">
                            {screenshots.slice(-4).map((shot) => {
                              const idx = screenshotIndexById.get(shot.id || shot.assetUrl) ?? 0;
                              return (
                                <button
                                  key={shot.id || shot.assetUrl}
                                  type="button"
                                  onClick={() => setLightboxIndex(idx)}
                                  className="w-44 shrink-0 overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-left transition hover:border-[var(--accent-border)]"
                                >
                                  <SwarmScreenshotThumb
                                    api={api}
                                    screenshot={shot}
                                    className="h-24 w-full object-cover"
                                  />
                                  <div className="truncate px-2 py-1.5 text-[11px] text-[var(--fg-secondary)]">
                                    {shot.seq ? `#${shot.seq} · ` : ""}
                                    {shot.caption || shot.fileName}
                                  </div>
                                </button>
                              );
                            })}
                          </div>
                        </div>
                      )}

                      {/* Quick Live Roster Strip */}
                      {snapshot.members.length > 0 && (
                        <div className="space-y-2">
                          <div className="flex items-center justify-between px-1">
                            <span className="text-xs font-medium text-[var(--fg-muted)]">
                              成员实时状态（点击查看实时轨迹）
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
                              const tone = swarmMemberStatusTone(m.status);
                              const isSelected = selectedMemberName === m.name;
                              return (
                                <button
                                  key={m.name}
                                  type="button"
                                  onClick={() => setSelectedMemberName(m.name)}
                                  className={`inline-flex items-center gap-1.5 rounded-xl border px-2.5 py-1.5 text-xs transition ${
                                    isSelected
                                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--accent-border)]"
                                  }`}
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

                  {/* TAB 2: MEMBERS */}
                  {activeTab === "members" && (
                    <div className="space-y-3 text-xs">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-1">
                          {(
                            [
                              ["all", "全部"],
                              ["working", "执行中"],
                              ["alert", "告警/异常"],
                              ["killed", "已结束"],
                            ] as const
                          ).map(([key, label]) => (
                            <button
                              key={key}
                              type="button"
                              onClick={() => setMemberFilter(key)}
                              className={`rounded-lg px-2.5 py-1 text-[11px] font-medium transition ${
                                memberFilter === key
                                  ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                                  : "bg-[var(--bg-card)] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                              }`}
                            >
                              {label}
                            </button>
                          ))}
                        </div>
                        <button
                          type="button"
                          onClick={() => setShowRoleWorkers((v) => !v)}
                          className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                        >
                          {showRoleWorkers ? <Eye className="h-3 w-3" /> : <EyeOff className="h-3 w-3" />}
                          {showRoleWorkers ? "显示辅助角色" : "已隐藏监控/记录员"}
                        </button>
                      </div>

                      {visibleMembers.length === 0 ? (
                        <div className="py-10 text-center text-[var(--fg-muted)]">暂无匹配的成员</div>
                      ) : (
                        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                          {visibleMembers.map((member) => {
                            const tone = swarmMemberStatusTone(member.status);
                            const taskDesc = member.task || snapshot.plan?.tasks?.[member.name] || null;
                            const isSelected = selectedMemberName === member.name;
                            const modelSwitching =
                              member.desiredModel &&
                              member.model &&
                              member.desiredModel !== member.model;

                            return (
                              <button
                                key={member.name}
                                type="button"
                                onClick={() => setSelectedMemberName(member.name)}
                                className={`flex flex-col gap-2 rounded-2xl border p-3.5 text-left transition ${
                                  isSelected
                                    ? "border-[var(--accent)] bg-[var(--accent-soft)]/25 ring-1 ring-[var(--accent-border)]"
                                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--accent-border)]"
                                }`}
                              >
                                <div className="flex w-full items-start justify-between gap-2">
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
                                      {formatSwarmRoleLabel(member.role)}
                                    </span>
                                  </div>
                                  <div className="flex shrink-0 items-center gap-1.5">
                                    {member.unreadCount > 0 && !member.killed && (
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
                                  <div className="w-full rounded-xl bg-[var(--bg-card-alt)]/75 px-2.5 py-1.5 leading-relaxed text-[var(--fg-secondary)]">
                                    {taskDesc}
                                  </div>
                                )}

                                {(member.quotaWarning || member.status === "quota") && (
                                  <div className="flex w-full items-start gap-1.5 rounded-xl border border-[var(--warning)]/40 bg-[var(--warning-soft)] px-2.5 py-1.5 text-[var(--warning)]">
                                    <Zap className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                                    <span className="min-w-0 flex-1 break-words">
                                      {member.quotaWarning || member.lastError || "额度受限，建议切换模型"}
                                    </span>
                                  </div>
                                )}

                                {member.lastError && member.status !== "quota" && (
                                  <div className="w-full rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-1.5 break-words text-[var(--danger)]">
                                    {member.lastError}
                                  </div>
                                )}

                                {!member.lastError && member.activity && (
                                  <div className="flex w-full items-center gap-1.5 text-[var(--accent)]">
                                    {member.status === "working" ? (
                                      <Loader2 className="h-3 w-3 shrink-0 animate-spin" />
                                    ) : member.activityKind === "thinking" ? (
                                      <Brain className="h-3 w-3 shrink-0" />
                                    ) : (
                                      <Wrench className="h-3 w-3 shrink-0" />
                                    )}
                                    <span className="truncate">{member.activity}</span>
                                    {member.background && (
                                      <span className="shrink-0 rounded bg-[var(--accent-soft)] px-1 py-px text-[9.5px]">
                                        后台
                                      </span>
                                    )}
                                  </div>
                                )}

                                {/* Channels Chips */}
                                {(member.channels?.length ?? 0) > 0 && (
                                  <div className="flex w-full flex-wrap items-center gap-1">
                                    {member.channels!.map((ch) => (
                                      <span
                                        key={ch}
                                        className="rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--success)]"
                                      >
                                        {ch === "*" ? "#全部频道" : `#${ch.replace(/^#/, "")}`}
                                      </span>
                                    ))}
                                  </div>
                                )}

                                <div className="mt-auto flex w-full flex-wrap items-center gap-1.5 pt-1 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                                  {member.model && (
                                    <span
                                      title={
                                        modelSwitching
                                          ? `当前: ${member.model} → 切换至: ${member.desiredModel}`
                                          : member.model
                                      }
                                      className="inline-flex max-w-[180px] items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-1.5 py-0.5"
                                    >
                                      <Cpu className="h-2.5 w-2.5 shrink-0 text-[var(--accent)]" />
                                      <span className="truncate">{member.model}</span>
                                    </span>
                                  )}
                                  {member.workspaceMode && (
                                    <span
                                      title={member.workspacePath || `工作区模式: ${member.workspaceMode}`}
                                      className="inline-flex items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-1.5 py-0.5"
                                    >
                                      <GitBranch className="h-2.5 w-2.5" />
                                      {member.workspaceMode}
                                    </span>
                                  )}
                                  {member.waitSince !== null && member.waitSince !== undefined && member.status === "waiting" && (
                                    <span className="inline-flex items-center gap-0.5">
                                      <Clock className="h-2.5 w-2.5" />
                                      等 #{member.waitSince}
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
                              </button>
                            );
                          })}
                        </div>
                      )}
                    </div>
                  )}

                  {/* TAB 3: BOARD FEED */}
                  {activeTab === "board" && (
                    <div className="space-y-3 text-xs">
                      {/* Channel Filter Tabs */}
                      <div className="flex items-center gap-1 overflow-x-auto pb-0.5 [scrollbar-width:none]">
                        <button
                          type="button"
                          onClick={() => setChannelFilter("all")}
                          className={`inline-flex shrink-0 items-center gap-1 rounded-xl border px-2.5 py-1 text-[11px] font-medium transition ${
                            channelFilter === "all"
                              ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                              : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                          }`}
                        >
                          <span>全部频道</span>
                          <span className="font-mono-tabular opacity-75">
                            {allPosts.filter((p) => !p.control).length}
                          </span>
                        </button>
                        {channels.map((ch) => {
                          const norm = normalizePostChannel(ch.name);
                          const selected = channelFilter === norm;
                          return (
                            <button
                              key={norm}
                              type="button"
                              onClick={() => setChannelFilter(norm)}
                              title={ch.topic || `#${norm}`}
                              className={`inline-flex shrink-0 items-center gap-1 rounded-xl border px-2.5 py-1 font-mono-tabular text-[11px] font-medium transition ${
                                selected
                                  ? "border-[var(--success)]/45 bg-[var(--success-soft)] text-[var(--success)]"
                                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                              } ${ch.archived ? "opacity-65" : ""}`}
                            >
                              <Hash className="h-3 w-3" />
                              <span>{norm}</span>
                              {ch.archived && <Archive className="h-2.5 w-2.5 opacity-75" />}
                              <span className="opacity-70">{ch.postCount}</span>
                            </button>
                          );
                        })}
                      </div>

                      {activeChannelMeta?.topic && (
                        <div className="flex items-center gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/70 px-3 py-1.5 text-[11.5px] text-[var(--fg-secondary)]">
                          <Hash className="h-3.5 w-3.5 shrink-0 text-[var(--success)]" />
                          <span className="min-w-0 flex-1 truncate">{activeChannelMeta.topic}</span>
                          {activeChannelMeta.archived && (
                            <span className="shrink-0 rounded bg-[var(--bg-card)] px-1.5 py-px text-[10px] text-[var(--fg-muted)]">
                              已归档
                            </span>
                          )}
                        </div>
                      )}

                      {/* Search, Mention Filter & Sort Controls */}
                      <div className="flex flex-wrap items-center gap-2">
                        <div className="relative min-w-[160px] flex-1">
                          <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
                          <input
                            type="text"
                            value={boardSearch}
                            onChange={(e) => setBoardSearch(e.target.value)}
                            placeholder="搜索公告内容 / 成员 / #seq…"
                            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pr-7 pl-8 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
                          />
                          {boardSearch && (
                            <button
                              type="button"
                              onClick={() => setBoardSearch("")}
                              className="absolute top-1/2 right-2 -translate-y-1/2 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                            >
                              <X className="h-3 w-3" />
                            </button>
                          )}
                        </div>

                        <button
                          type="button"
                          onClick={() => {
                            setNewestFirst((v) => !v);
                            setUnseenNewCount(0);
                          }}
                          className="inline-flex shrink-0 items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                        >
                          <ArrowDownUp className="h-3 w-3" />
                          {newestFirst ? "最新在前" : "时间正序"}
                        </button>
                      </div>

                      {mentionOptions.length > 0 && (
                        <div className="flex flex-wrap items-center gap-1">
                          <button
                            type="button"
                            onClick={() => setMentionFilter(null)}
                            className={`rounded-lg px-2 py-0.5 text-[11px] font-medium transition ${
                              mentionFilter === null
                                ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                                : "bg-[var(--bg-card)] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                            }`}
                          >
                            全部成员
                          </button>
                          {mentionOptions.map((m) => (
                            <button
                              key={m}
                              type="button"
                              onClick={() => setMentionFilter((prev) => (prev === m ? null : m))}
                              className={`rounded-lg px-2 py-0.5 font-mono-tabular text-[11px] transition ${
                                mentionFilter === m
                                  ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                                  : "bg-[var(--bg-card)] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                              }`}
                            >
                              @{m}
                            </button>
                          ))}
                        </div>
                      )}

                      {/* Floating Unseen New Posts Banner (Zero Scroll Jump!) */}
                      {unseenNewCount > 0 && (
                        <div className="sticky top-0 z-10 flex justify-center">
                          <button
                            type="button"
                            onClick={handleJumpToLatestPosts}
                            className="inline-flex items-center gap-1.5 rounded-full border border-[var(--accent-border)] bg-[var(--bg-shell)] px-3.5 py-1 text-[11px] font-medium text-[var(--accent)] shadow-lg transition hover:brightness-110"
                          >
                            <ArrowUp className={`h-3 w-3 ${newestFirst ? "" : "rotate-180"}`} />
                            有 {unseenNewCount} 条新公告 · 查看最新
                          </button>
                        </div>
                      )}

                      {filteredPosts.length === 0 ? (
                        <div className="py-12 text-center text-[var(--fg-muted)]">暂无匹配的公告消息</div>
                      ) : (
                        <div className="space-y-2.5">
                          {canLoadOlderPosts && !newestFirst && (
                            <div className="flex justify-center">
                              <button
                                type="button"
                                disabled={loadingOlder}
                                onClick={() => void handleLoadOlderPosts()}
                                className="inline-flex items-center gap-1.5 rounded-full border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-1 text-[11px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)] disabled:opacity-50"
                              >
                                {loadingOlder && <Loader2 className="h-3 w-3 animate-spin" />}
                                加载更早公告
                              </button>
                            </div>
                          )}
                          {filteredPosts.map((post) => {
                            // Quiet inline system event line for channel control rows
                            if (post.control) {
                              return (
                                <div
                                  key={post.seq}
                                  data-swarm-seq={post.seq}
                                  className="flex items-center justify-between gap-2 rounded-xl border border-dashed border-[var(--border-subtle)] bg-[var(--bg-card)]/55 px-3 py-1.5 text-[11px] text-[var(--fg-muted)]"
                                >
                                  <div className="flex min-w-0 items-center gap-1.5">
                                    <span className="font-mono-tabular text-[10px] opacity-75">#{post.seq}</span>
                                    <span className="truncate">
                                      {formatSwarmControlMessage(post.control, post.agent)}
                                    </span>
                                  </div>
                                  {post.time && (
                                    <span className="shrink-0 font-mono-tabular text-[10px]">{post.time}</span>
                                  )}
                                </div>
                              );
                            }

                            const agentMember =
                              memberByName.get(post.agent) ?? memberByName.get(post.agent.toLowerCase());
                            const isHighlighted = highlightSeq === post.seq;
                            const postTags = extractPostTags(post);
                            const postChannel = normalizePostChannel(post.channel);
                            const postScreenshots = post.screenshots ?? [];
                            const processedMd = preprocessSwarmPostMarkdown(post.text, {
                              stripScreenshots: postScreenshots.length > 0,
                            });

                            return (
                              <div
                                key={post.seq}
                                data-swarm-seq={post.seq}
                                className={`rounded-2xl border p-3.5 transition ${
                                  isHighlighted
                                    ? "border-[var(--accent)] bg-[var(--accent-soft)]/30 ring-1 ring-[var(--accent-border)]"
                                    : "border-[var(--border-subtle)] bg-[var(--bg-card)]"
                                }`}
                              >
                                <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)]/70 pb-2">
                                  <div className="flex flex-wrap items-center gap-1.5">
                                    <button
                                      type="button"
                                      title="复制编号并高亮"
                                      onClick={() => {
                                        setHighlightSeq(post.seq);
                                        void copyTextToClipboard(`#${post.seq}`).then((ok) => {
                                          if (!ok) return;
                                          setCopiedSeq(post.seq);
                                          window.setTimeout(() => setCopiedSeq(null), 1200);
                                        });
                                      }}
                                      className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[11px] font-semibold text-[var(--accent)] transition hover:brightness-110"
                                    >
                                      {copiedSeq === post.seq ? "已复制" : `#${post.seq}`}
                                    </button>
                                    <button
                                      type="button"
                                      onClick={() => openMemberDrillDown(post.agent)}
                                      className="font-mono-tabular font-semibold text-[var(--fg-primary)] hover:text-[var(--accent)] hover:underline"
                                    >
                                      {post.agent}
                                    </button>
                                    {agentMember && (
                                      <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-px text-[10px] text-[var(--fg-muted)]">
                                        {formatSwarmRoleLabel(agentMember.role)}
                                      </span>
                                    )}
                                    {(channelFilter === "all" || postChannel !== "main") && (
                                      <button
                                        type="button"
                                        onClick={() => setChannelFilter(postChannel)}
                                        className="rounded bg-[var(--success-soft)] px-1.5 py-px font-mono-tabular text-[10px] font-medium text-[var(--success)] hover:brightness-110"
                                      >
                                        #{postChannel}
                                      </button>
                                    )}
                                    {post.kind === "brief" && (
                                      <span className="rounded bg-[var(--accent-soft)] px-1.5 py-px text-[10px] text-[var(--accent)]">
                                        任务单
                                      </span>
                                    )}
                                    {postTags.map((tag) => {
                                      const tm = postTagMeta(tag);
                                      return (
                                        <span
                                          key={tag}
                                          className={`rounded px-1.5 py-px text-[10px] font-medium ${tm.className}`}
                                        >
                                          {tm.label}
                                        </span>
                                      );
                                    })}
                                  </div>
                                  {post.time && (
                                    <span className="font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                                      {post.time}
                                    </span>
                                  )}
                                </div>

                                {processedMd && (
                                  <div className="mt-2">
                                    <MarkdownRenderer
                                      markdown={processedMd}
                                      compact
                                      onClickSwarmMention={(name) => {
                                        if (name === "all") {
                                          setMentionFilter((prev) => (prev === "all" ? null : "all"));
                                        } else {
                                          openMemberDrillDown(name);
                                        }
                                      }}
                                      onClickSwarmChannel={(ch) => setChannelFilter(normalizePostChannel(ch))}
                                      onClickSwarmSeq={(seq) => jumpToSeq(seq)}
                                    />
                                  </div>
                                )}

                                {postScreenshots.length > 0 && (
                                  <div className="mt-2.5 grid grid-cols-1 gap-2 sm:grid-cols-2">
                                    {postScreenshots.map((shot, sIdx) => {
                                      const lbIdx =
                                        screenshotIndexById.get(shot.id || shot.assetUrl) ?? 0;
                                      return (
                                        <button
                                          key={shot.id || `${shot.assetUrl}:${sIdx}`}
                                          type="button"
                                          onClick={() => setLightboxIndex(lbIdx)}
                                          className="group overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-left transition hover:border-[var(--accent-border)]"
                                        >
                                          <SwarmScreenshotThumb
                                            api={api}
                                            screenshot={shot}
                                            className="h-32 w-full object-cover transition group-hover:scale-[1.02]"
                                          />
                                          <div className="truncate px-2.5 py-1.5 text-[11px] text-[var(--fg-secondary)]">
                                            {shot.caption || shot.fileName}
                                          </div>
                                        </button>
                                      );
                                    })}
                                  </div>
                                )}
                              </div>
                            );
                          })}
                          {canLoadOlderPosts && newestFirst && (
                            <div className="flex justify-center pt-1">
                              <button
                                type="button"
                                disabled={loadingOlder}
                                onClick={() => void handleLoadOlderPosts()}
                                className="inline-flex items-center gap-1.5 rounded-full border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-1 text-[11px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)] disabled:opacity-50"
                              >
                                {loadingOlder && <Loader2 className="h-3 w-3 animate-spin" />}
                                加载更早公告
                              </button>
                            </div>
                          )}
                        </div>
                      )}
                    </div>
                  )}

                  {/* TAB 4: SCREENSHOT TIMELINE */}
                  {activeTab === "timeline" && (
                    <SwarmScreenshotGallery
                      api={api}
                      screenshots={screenshots}
                      onOpenLightbox={(idx) => setLightboxIndex(idx)}
                      onJumpToSeq={(seq) => jumpToSeq(seq)}
                    />
                  )}
                </div>

                {/* Safe Coordinator Message Footer (on Board tab) */}
                {activeTab === "board" && !snapshot.closed && (
                  <div className="safe-bottom shrink-0 border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]/85 px-4 py-2.5">
                    {coordMsgStatus && (
                      <div
                        className={`mb-1.5 flex items-center gap-1 text-[11px] ${
                          coordMsgStatus.kind === "ok" ? "text-[var(--success)]" : "text-[var(--danger)]"
                        }`}
                      >
                        {coordMsgStatus.kind === "ok" ? (
                          <CheckCircle2 className="h-3 w-3 shrink-0" />
                        ) : (
                          <AlertTriangle className="h-3 w-3 shrink-0" />
                        )}
                        <span className="truncate">{coordMsgStatus.text}</span>
                      </div>
                    )}
                    <form
                      className="flex items-center gap-2"
                      onSubmit={(e) => {
                        e.preventDefault();
                        void handleSendCoordinatorMessage();
                      }}
                    >
                      <input
                        type="text"
                        value={coordMsgText}
                        onChange={(e) => setCoordMsgText(e.target.value)}
                        placeholder="向协调者发送补充指令或调整分工…"
                        className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
                      />
                      <button
                        type="submit"
                        disabled={sendingCoordMsg || !coordMsgText.trim()}
                        className="inline-flex h-8 shrink-0 items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
                      >
                        {sendingCoordMsg ? (
                          <Loader2 className="h-3.5 w-3.5 animate-spin" />
                        ) : (
                          <Send className="h-3.5 w-3.5" />
                        )}
                        发送
                      </button>
                    </form>
                  </div>
                )}
              </div>

              {/* Integrated In-Modal Worker Drill-Down Pane */}
              {selectedMember && (
                <div className="flex min-h-0 w-full shrink-0 flex-col border-[var(--border-subtle)] lg:w-[44%] lg:min-w-[380px] lg:border-l">
                  <SwarmWorkerDetailPane
                    api={api}
                    threadId={threadId}
                    member={selectedMember}
                    allMembers={snapshot.members}
                    taskDescription={selectedMember.task || snapshot.plan?.tasks?.[selectedMember.name] || null}
                    subscribeSwarmUpdated={subscribeSwarmUpdated}
                    onSelectMember={(name) => setSelectedMemberName(name)}
                    onFilterBoardByMember={(name) => {
                      setMentionFilter(name.toLowerCase());
                      setActiveTab("board");
                      if (typeof window !== "undefined" && window.innerWidth < 1024) {
                        setSelectedMemberName(null);
                      }
                    }}
                    onJumpToSeq={(seq) => {
                      jumpToSeq(seq);
                      if (typeof window !== "undefined" && window.innerWidth < 1024) {
                        setSelectedMemberName(null);
                      }
                    }}
                    onClose={() => setSelectedMemberName(null)}
                  />
                </div>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Fullscreen Authenticated Screenshot Lightbox */}
      {lightboxIndex !== null && screenshots.length > 0 && (
        <SwarmScreenshotLightbox
          api={api}
          screenshots={screenshots}
          index={Math.min(lightboxIndex, screenshots.length - 1)}
          onChangeIndex={setLightboxIndex}
          onJumpToSeq={(seq) => {
            setLightboxIndex(null);
            jumpToSeq(seq);
          }}
          onClose={() => setLightboxIndex(null)}
        />
      )}
    </>
  );
}
