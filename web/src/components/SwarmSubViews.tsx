import { useCallback, useEffect, useRef, useState } from "react";
import {
  AlertTriangle,
  ArrowLeft,
  Brain,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Columns2,
  Cpu,
  Download,
  ExternalLink,
  GitBranch,
  Hash,
  Image as ImageIcon,
  Loader2,
  MessageSquare,
  Moon,
  RefreshCw,
  RotateCcw,
  Send,
  Wrench,
  X,
  ZoomIn,
  ZoomOut,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { formatRelativeTime, formatTokens } from "../lib/format";
import {
  formatSwarmMemberStatusLabel,
  formatSwarmRoleLabel,
  parseSwarmToolCallMeta,
} from "../lib/swarm";
import type {
  SubagentStep,
  SwarmMemberInfo,
  SwarmMemberStatus,
  SwarmMemberTranscript,
  SwarmScreenshotItem,
  SwarmUpdatedWsEvent,
} from "../types/api";
import { MarkdownRenderer } from "./MarkdownRenderer";

export function swarmMemberStatusTone(status: SwarmMemberStatus | string): {
  dot: string;
  badge: string;
  pulse: boolean;
} {
  switch (status.toLowerCase()) {
    case "working":
      return {
        dot: "bg-[var(--success)]",
        badge: "border-[var(--success)]/35 bg-[var(--success-soft)] text-[var(--success)]",
        pulse: true,
      };
    case "stopped":
      return {
        dot: "bg-[var(--fg-muted)]/60",
        badge: "border-[var(--border-strong)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)]",
        pulse: false,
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
        dot: "bg-[var(--fg-muted)]/35",
        badge: "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-muted)]",
        pulse: false,
      };
    default:
      return {
        dot: "bg-[var(--fg-muted)]/75",
        badge: "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)]",
        pulse: false,
      };
  }
}

export function SwarmScreenshotThumb({
  api,
  screenshot,
  className = "h-36 w-full object-cover",
  onClick,
}: {
  api: ApsisApiClient;
  screenshot: SwarmScreenshotItem;
  className?: string;
  onClick?: () => void;
}) {
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [retryNonce, setRetryNonce] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    let created: string | null = null;
    setLoading(true);
    setFailed(false);
    setBlobUrl(null);

    void api
      .fetchSwarmScreenshotBlob(screenshot.assetUrl, controller.signal)
      .then(({ blob, contentType }) => {
        if (controller.signal.aborted) return;
        const mime =
          contentType && !contentType.startsWith("application/octet-stream")
            ? contentType
            : screenshot.mimeType || "image/png";
        const typed = blob.type === mime ? blob : new Blob([blob], { type: mime });
        created = URL.createObjectURL(typed);
        setBlobUrl(created);
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => {
      controller.abort();
      if (created) URL.revokeObjectURL(created);
    };
  }, [api, screenshot.assetUrl, screenshot.mimeType, retryNonce]);

  if (loading) {
    return (
      <div className="flex aspect-video w-full items-center justify-center bg-[var(--bg-card-alt)] text-[var(--fg-muted)]">
        <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
      </div>
    );
  }

  if (failed || !blobUrl) {
    return (
      <button
        type="button"
        onClick={(e) => {
          e.stopPropagation();
          setRetryNonce((n) => n + 1);
        }}
        className="flex aspect-video w-full flex-col items-center justify-center gap-1.5 bg-[var(--bg-card-alt)] px-3 text-center text-[11px] text-[var(--fg-muted)] transition hover:text-[var(--fg-primary)]"
      >
        <RefreshCw className="h-4 w-4" />
        <span className="truncate max-w-full">截图加载失败 · 点击重试</span>
      </button>
    );
  }

  return (
    <img
      src={blobUrl}
      alt={screenshot.caption || screenshot.fileName}
      onClick={onClick}
      className={className}
      loading="lazy"
    />
  );
}

export function SwarmScreenshotGallery({
  api,
  screenshots,
  onOpenLightbox,
  onJumpToSeq,
}: {
  api: ApsisApiClient;
  screenshots: SwarmScreenshotItem[];
  onOpenLightbox: (index: number) => void;
  onJumpToSeq?: (seq: number) => void;
}) {
  const [compareMode, setCompareMode] = useState(false);
  const [leftIdx, setLeftIdx] = useState(0);
  const [rightIdx, setRightIdx] = useState(() => Math.max(0, screenshots.length - 1));

  useEffect(() => {
    setLeftIdx((prev) => Math.min(prev, Math.max(0, screenshots.length - 1)));
    setRightIdx((prev) =>
      screenshots.length >= 2 && prev === leftIdx
        ? screenshots.length - 1
        : Math.min(prev, Math.max(0, screenshots.length - 1)),
    );
  }, [screenshots.length, leftIdx]);

  if (screenshots.length === 0) {
    return (
      <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-5 py-10 text-center text-xs text-[var(--fg-muted)]">
        <ImageIcon className="mx-auto mb-2 h-7 w-7 opacity-45" />
        <div className="font-medium text-[var(--fg-secondary)]">暂无蜂群截图时间线</div>
        <p className="mt-1 leading-relaxed">
          当成员在公告中附上 <code className="rounded bg-[var(--bg-code)] px-1 py-0.5 font-mono-tabular">Screenshot: /path/to.png | 说明</code> 或记录员生成 Reel 帧时，将在此按时间线汇总展示。
        </p>
      </div>
    );
  }

  const leftShot = screenshots[leftIdx] ?? screenshots[0];
  const rightShot = screenshots[rightIdx] ?? screenshots[screenshots.length - 1];

  return (
    <div className="space-y-3 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="text-[11.5px] text-[var(--fg-muted)]">
          共 <span className="font-mono-tabular font-semibold text-[var(--fg-primary)]">{screenshots.length}</span> 张过程截图（点击放大预览）
        </div>
        {screenshots.length >= 2 && (
          <button
            type="button"
            onClick={() => {
              setCompareMode((v) => !v);
              setLeftIdx(0);
              setRightIdx(screenshots.length - 1);
            }}
            className={`inline-flex items-center gap-1.5 rounded-xl border px-2.5 py-1 text-[11px] font-medium transition ${
              compareMode
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            }`}
          >
            <Columns2 className="h-3.5 w-3.5" />
            {compareMode ? "退出前后对比" : "前后对比"}
          </button>
        )}
      </div>

      {compareMode && screenshots.length >= 2 ? (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          {[
            { label: "对比 A（较早）", idx: leftIdx, setIdx: setLeftIdx, shot: leftShot },
            { label: "对比 B（较新）", idx: rightIdx, setIdx: setRightIdx, shot: rightShot },
          ].map(({ label, idx, setIdx, shot }) => (
            <div
              key={label}
              className="flex flex-col overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)]"
            >
              <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/70 px-3 py-2">
                <span className="font-medium text-[var(--fg-secondary)]">{label}</span>
                <select
                  value={idx}
                  onChange={(e) => setIdx(Number(e.target.value))}
                  className="max-w-[190px] truncate rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[11px] text-[var(--fg-primary)] outline-none"
                >
                  {screenshots.map((s, i) => (
                    <option key={s.id || i} value={i}>
                      {s.seq ? `#${s.seq} · ` : ""}
                      {s.agent} · {s.caption || s.fileName}
                    </option>
                  ))}
                </select>
              </div>
              <button
                type="button"
                onClick={() => onOpenLightbox(idx)}
                className="relative block w-full cursor-zoom-in overflow-hidden bg-[var(--bg-canvas)]"
              >
                <SwarmScreenshotThumb
                  api={api}
                  screenshot={shot}
                  className="h-56 w-full object-contain bg-black/20"
                />
              </button>
              <div className="space-y-1 p-3">
                <div className="line-clamp-2 font-medium text-[var(--fg-primary)]">
                  {shot.caption || shot.fileName}
                </div>
                <div className="flex items-center justify-between gap-2 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                  <span>{shot.agent}</span>
                  <span>{shot.time || ""}</span>
                </div>
              </div>
            </div>
          ))}
        </div>
      ) : (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
          {screenshots.map((shot, idx) => (
            <div
              key={shot.id || `${shot.assetUrl}:${idx}`}
              className="group flex flex-col overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] transition hover:border-[var(--accent-border)]"
            >
              <button
                type="button"
                onClick={() => onOpenLightbox(idx)}
                className="relative block w-full cursor-zoom-in overflow-hidden bg-[var(--bg-card-alt)]"
              >
                <SwarmScreenshotThumb
                  api={api}
                  screenshot={shot}
                  className="h-40 w-full object-cover transition duration-200 group-hover:scale-[1.02]"
                />
                {shot.source === "reel" && (
                  <span className="absolute top-2 right-2 rounded-md bg-black/65 px-1.5 py-0.5 font-mono-tabular text-[10px] font-medium text-white">
                    Reel
                  </span>
                )}
              </button>
              <div className="flex flex-1 flex-col justify-between gap-2 p-3">
                <div className="line-clamp-2 text-[12px] font-medium leading-snug text-[var(--fg-primary)]">
                  {shot.caption || shot.fileName}
                </div>
                <div className="flex flex-wrap items-center justify-between gap-1.5 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                  <div className="flex min-w-0 items-center gap-1.5">
                    <span className="truncate font-medium text-[var(--fg-secondary)]">{shot.agent}</span>
                    {shot.channel && shot.channel !== "main" && (
                      <span className="rounded bg-[var(--success-soft)] px-1 py-px text-[9.5px] text-[var(--success)]">
                        #{shot.channel}
                      </span>
                    )}
                  </div>
                  <div className="flex shrink-0 items-center gap-1.5">
                    {shot.seq && onJumpToSeq && (
                      <button
                        type="button"
                        onClick={() => onJumpToSeq(shot.seq!)}
                        className="rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-semibold text-[var(--accent)] transition hover:brightness-110"
                      >
                        #{shot.seq}
                      </button>
                    )}
                    {shot.time && <span>{shot.time.split(" ")[1] || shot.time}</span>}
                  </div>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

export function SwarmScreenshotLightbox({
  api,
  screenshots,
  index,
  onChangeIndex,
  onJumpToSeq,
  onClose,
}: {
  api: ApsisApiClient;
  screenshots: SwarmScreenshotItem[];
  index: number;
  onChangeIndex: (next: number) => void;
  onJumpToSeq?: (seq: number) => void;
  onClose: () => void;
}) {
  const shot = screenshots[index];
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [zoom, setZoom] = useState(1);
  const [dims, setDims] = useState<{ w: number; h: number } | null>(null);

  const shotAssetUrl = shot?.assetUrl ?? null;
  const shotMimeType = shot?.mimeType ?? "image/png";

  useEffect(() => {
    if (!shotAssetUrl) return;
    const controller = new AbortController();
    let created: string | null = null;
    setLoading(true);
    setError(null);
    setZoom(1);
    setDims(null);

    void api
      .fetchSwarmScreenshotBlob(shotAssetUrl, controller.signal)
      .then(({ blob, contentType }) => {
        if (controller.signal.aborted) return;
        const mime =
          contentType && !contentType.startsWith("application/octet-stream")
            ? contentType
            : shotMimeType;
        const typed = blob.type === mime ? blob : new Blob([blob], { type: mime });
        created = URL.createObjectURL(typed);
        setBlobUrl(created);
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setError(err instanceof Error ? err.message : "加载截图失败");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => {
      controller.abort();
      if (created) URL.revokeObjectURL(created);
    };
  }, [api, shotAssetUrl, shotMimeType]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.stopPropagation();
        onClose();
      } else if (e.key === "ArrowLeft" && screenshots.length > 1) {
        onChangeIndex((index - 1 + screenshots.length) % screenshots.length);
      } else if (e.key === "ArrowRight" && screenshots.length > 1) {
        onChangeIndex((index + 1) % screenshots.length);
      }
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [index, screenshots.length, onChangeIndex, onClose]);

  if (!shot) return null;

  const handleDownload = () => {
    if (!blobUrl) return;
    const a = document.createElement("a");
    a.href = blobUrl;
    a.download = shot.fileName || `swarm-shot-${shot.seq ?? index + 1}.png`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  };

  return (
    <div
      className="fixed inset-0 z-[70] flex flex-col bg-black/90 p-3 backdrop-blur-sm sm:p-5"
      onClick={onClose}
    >
      {/* Top Toolbar */}
      <div
        className="safe-top mx-auto flex w-full max-w-6xl items-center justify-between gap-2 pb-3 text-xs text-white/90"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-2">
            <span className="rounded-md bg-white/10 px-1.5 py-0.5 font-mono-tabular text-[11px] font-semibold">
              {index + 1} / {screenshots.length}
            </span>
            <span className="truncate font-semibold">{shot.caption || shot.fileName}</span>
          </div>
          <div className="mt-0.5 flex flex-wrap items-center gap-2 font-mono-tabular text-[11px] text-white/65">
            <span>{shot.agent}</span>
            {shot.seq && (
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onJumpToSeq?.(shot.seq!);
                }}
                className="inline-flex items-center gap-0.5 text-amber-300 hover:underline"
              >
                <Hash className="h-3 w-3" />
                {shot.seq} 定位公告
              </button>
            )}
            {shot.time && <span>{shot.time}</span>}
            {dims && (
              <span>
                {dims.w} × {dims.h}
              </span>
            )}
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            onClick={() => setZoom((z) => Math.max(0.25, Number((z - 0.25).toFixed(2))))}
            title="缩小"
            className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
          >
            <ZoomOut className="h-4 w-4" />
          </button>
          <button
            type="button"
            onClick={() => setZoom(1)}
            title="重置缩放"
            className="hidden items-center gap-1 rounded-lg bg-white/10 px-2 py-1 font-mono-tabular text-[11px] text-white hover:bg-white/20 sm:inline-flex"
          >
            <RotateCcw className="h-3 w-3" />
            {Math.round(zoom * 100)}%
          </button>
          <button
            type="button"
            onClick={() => setZoom((z) => Math.min(4, Number((z + 0.25).toFixed(2))))}
            title="放大"
            className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
          >
            <ZoomIn className="h-4 w-4" />
          </button>
          {blobUrl && (
            <button
              type="button"
              onClick={handleDownload}
              title="下载原图"
              className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
            >
              <Download className="h-4 w-4" />
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            title="关闭 (Esc)"
            className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>

      {/* Image Stage */}
      <div
        className="relative flex min-h-0 flex-1 items-center justify-center overflow-auto"
        onClick={(e) => e.stopPropagation()}
      >
        {screenshots.length > 1 && (
          <button
            type="button"
            aria-label="上一张"
            onClick={() => onChangeIndex((index - 1 + screenshots.length) % screenshots.length)}
            className="fixed top-1/2 left-2 z-10 -translate-y-1/2 rounded-full bg-black/60 p-2 text-white ring-1 ring-white/20 transition hover:bg-black/80 sm:left-5"
          >
            <ChevronLeft className="h-5 w-5" />
          </button>
        )}

        {loading ? (
          <Loader2 className="h-7 w-7 animate-spin text-white/80" />
        ) : error || !blobUrl ? (
          <div className="rounded-xl bg-rose-500/20 px-4 py-2 text-sm text-rose-200">
            {error || "截图加载失败"}
          </div>
        ) : (
          <img
            src={blobUrl}
            alt={shot.caption || shot.fileName}
            onLoad={(e) => {
              const img = e.currentTarget;
              if (img.naturalWidth > 0 && img.naturalHeight > 0) {
                setDims({ w: img.naturalWidth, h: img.naturalHeight });
              }
            }}
            style={
              zoom === 1
                ? undefined
                : {
                    width: dims ? `${Math.round(dims.w * zoom)}px` : `${Math.round(zoom * 100)}%`,
                    maxWidth: "none",
                    maxHeight: "none",
                  }
            }
            className={
              zoom === 1
                ? "max-h-full max-w-full rounded-xl object-contain shadow-2xl"
                : "h-auto rounded-xl shadow-2xl"
            }
          />
        )}

        {screenshots.length > 1 && (
          <button
            type="button"
            aria-label="下一张"
            onClick={() => onChangeIndex((index + 1) % screenshots.length)}
            className="fixed top-1/2 right-2 z-10 -translate-y-1/2 rounded-full bg-black/60 p-2 text-white ring-1 ring-white/20 transition hover:bg-black/80 sm:right-5"
          >
            <ChevronRight className="h-5 w-5" />
          </button>
        )}
      </div>
    </div>
  );
}

export function SwarmWorkerDetailPane({
  api,
  threadId,
  member,
  allMembers,
  taskDescription,
  subscribeSwarmUpdated,
  onSelectMember,
  onFilterBoardByMember,
  onJumpToSeq,
  onClose,
}: {
  api: ApsisApiClient;
  threadId: string;
  member: SwarmMemberInfo;
  allMembers: SwarmMemberInfo[];
  taskDescription?: string | null;
  subscribeSwarmUpdated?: (cb: (ev: SwarmUpdatedWsEvent) => void) => () => void;
  onSelectMember: (name: string) => void;
  onFilterBoardByMember: (name: string) => void;
  onJumpToSeq?: (seq: number) => void;
  onClose: () => void;
}) {
  const [transcript, setTranscript] = useState<SwarmMemberTranscript | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [loadFull, setLoadFull] = useState(false);
  const [expandedSteps, setExpandedSteps] = useState<Record<string, boolean>>({});
  const [replyText, setReplyText] = useState("");
  const [sending, setSending] = useState(false);
  const [sendFeedback, setSendFeedback] = useState<{ kind: "ok" | "err"; text: string } | null>(null);
  const [stickBottom, setStickBottom] = useState(true);
  const listRef = useRef<HTMLDivElement | null>(null);

  const memberKey = member.name || member.conversationId;
  const effectiveMember = transcript?.member ?? member;
  const tone = swarmMemberStatusTone(effectiveMember.status);
  const transcriptReqSeqRef = useRef(0);

  const fetchTranscript = useCallback(
    async (manual = false) => {
      const seq = ++transcriptReqSeqRef.current;
      if (manual) setRefreshing(true);
      try {
        const data = await api.getSwarmMemberTranscript(threadId, memberKey, {
          full: loadFull,
          limit: loadFull ? 400 : 120,
          fallbackConversationId: member.conversationId || null,
        });
        if (transcriptReqSeqRef.current !== seq) return;
        setTranscript(data);
        setError(null);
      } catch (err) {
        if (transcriptReqSeqRef.current !== seq) return;
        setError(err instanceof Error ? err.message : "读取成员实时轨迹失败");
      } finally {
        if (transcriptReqSeqRef.current === seq) {
          setLoading(false);
          setRefreshing(false);
        }
      }
    },
    [api, threadId, memberKey, member.conversationId, loadFull],
  );

  useEffect(() => {
    setLoading(true);
    setTranscript(null);
    setExpandedSteps({});
    setSendFeedback(null);
    setStickBottom(true);
  }, [memberKey, threadId]);

  useEffect(() => {
    let cancelled = false;
    let timer: number | null = null;
    const tick = async () => {
      if (cancelled) return;
      await fetchTranscript(false);
      if (cancelled) return;
      const delay =
        effectiveMember.status === "working"
          ? 2000
          : effectiveMember.killed
            ? 15000
            : 5000;
      timer = window.setTimeout(() => void tick(), delay);
    };
    void tick();
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [fetchTranscript, effectiveMember.status, effectiveMember.killed]);

  useEffect(() => {
    if (!subscribeSwarmUpdated) return;
    return subscribeSwarmUpdated((ev) => {
      if (ev.threadId === threadId) {
        void fetchTranscript(false);
      }
    });
  }, [subscribeSwarmUpdated, threadId, fetchTranscript]);

  useEffect(() => {
    if (!stickBottom || !listRef.current) return;
    listRef.current.scrollTop = listRef.current.scrollHeight;
  }, [transcript?.steps.length, stickBottom]);

  const steps = transcript?.steps ?? [];
  const canSendMessage = !effectiveMember.killed;

  const handleSend = async () => {
    const trimmed = replyText.trim();
    if (!trimmed || sending) return;
    setSending(true);
    setSendFeedback(null);
    try {
      await api.sendSwarmMessage(threadId, {
        text: trimmed,
        target: effectiveMember.name,
        mode: effectiveMember.status === "working" ? "steer" : "auto",
      });
      setReplyText("");
      setSendFeedback({ kind: "ok", text: `已发送给 @${effectiveMember.name}` });
      void fetchTranscript(true);
    } catch (err) {
      setSendFeedback({
        kind: "err",
        text: err instanceof Error ? err.message : "发送失败",
      });
    } finally {
      setSending(false);
    }
  };

  const stepKeyOccur = new Map<string, number>();
  const renderStep = (step: SubagentStep, idx: number) => {
    const baseKey = `${step.kind}:${step.toolName || ""}:${(step.toolArgs || "").slice(0, 32)}:${step.sender || ""}:${step.text.length}:${step.text.slice(0, 48)}`;
    const dup = stepKeyOccur.get(baseKey) ?? 0;
    stepKeyOccur.set(baseKey, dup + 1);
    const stepKey = dup === 0 ? baseKey : `${baseKey}#${dup}`;
    const isExp = Boolean(expandedSteps[stepKey]);
    const toggle = () => setExpandedSteps((prev) => ({ ...prev, [stepKey]: !prev[stepKey] }));

    if (step.kind === "user") {
      const long = step.text.length > 260;
      return (
        <div
          key={stepKey}
          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-2 text-[12px] text-[var(--fg-primary)]"
        >
          <div className="mb-1 flex items-center justify-between text-[10px] font-medium uppercase tracking-wide text-[var(--fg-muted)]">
            <span>{step.sender ? `指令 · ${step.sender}` : "输入指令"}</span>
            {long && (
              <button type="button" onClick={toggle} className="text-[var(--accent)] hover:underline">
                {isExp ? "收起" : "展开全文"}
              </button>
            )}
          </div>
          <div className="whitespace-pre-wrap break-words leading-relaxed">
            {long && !isExp ? `${step.text.slice(0, 260)}…` : step.text}
          </div>
        </div>
      );
    }

    if (step.kind === "thinking") {
      return (
        <div key={stepKey} className="rounded-xl border border-[var(--border-subtle)]/70 bg-[var(--bg-card)]/60">
          <button
            type="button"
            onClick={toggle}
            className="flex w-full items-center gap-1.5 px-2.5 py-1.5 text-left text-[11px] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          >
            <Brain className="h-3 w-3 shrink-0" />
            <span className="truncate">思考过程 · {step.text.length} 字</span>
            <span className="ml-auto shrink-0">
              {isExp ? <ChevronDown className="h-3 w-3" /> : <ChevronRight className="h-3 w-3" />}
            </span>
          </button>
          {isExp && (
            <div className="max-h-52 overflow-y-auto border-t border-[var(--border-subtle)]/70 px-3 py-2 text-[11.5px] whitespace-pre-wrap leading-relaxed text-[var(--fg-muted)]">
              {step.text}
            </div>
          )}
        </div>
      );
    }

    if (step.kind === "tool") {
      const syntheticTool = {
        toolCallId: `step-${idx}`,
        toolName: step.toolName || "tool",
        argsSummary: step.toolArgs || "",
        argsJson: step.toolArgs || "",
        status: step.status || "completed",
        resultText: step.text || null,
        durationMs: null,
      };
      const swarmMeta = parseSwarmToolCallMeta(syntheticTool);
      const outputPreview = step.text && step.text !== step.toolArgs ? step.text : "";

      return (
        <div
          key={stepKey}
          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)]/80 text-[11.5px]"
        >
          <button
            type="button"
            onClick={toggle}
            className="flex w-full items-center gap-2 px-2.5 py-1.5 text-left"
          >
            {step.status === "running" ? (
              <Loader2 className="h-3 w-3 shrink-0 animate-spin text-[var(--accent)]" />
            ) : step.status === "error" ? (
              <AlertTriangle className="h-3 w-3 shrink-0 text-[var(--danger)]" />
            ) : swarmMeta?.isParked ? (
              <Moon className="h-3 w-3 shrink-0 text-[var(--fg-muted)]" />
            ) : (
              <Wrench className="h-3 w-3 shrink-0 text-[var(--fg-muted)]" />
            )}
            <span className="shrink-0 font-medium text-[var(--fg-primary)]">
              {swarmMeta ? swarmMeta.title : step.toolName || "工具调用"}
            </span>
            <span className="min-w-0 flex-1 truncate font-mono-tabular text-[11px] text-[var(--fg-muted)]">
              {swarmMeta ? swarmMeta.subtitle : step.toolArgs || ""}
            </span>
            {swarmMeta?.seq && onJumpToSeq && (
              <span
                onClick={(e) => {
                  e.stopPropagation();
                  onJumpToSeq(swarmMeta.seq!);
                }}
                className="shrink-0 rounded bg-[var(--accent-soft)] px-1.5 py-px font-mono-tabular text-[10px] font-semibold text-[var(--accent)] hover:brightness-110"
              >
                #{swarmMeta.seq}
              </span>
            )}
            {isExp ? (
              <ChevronDown className="h-3 w-3 shrink-0 text-[var(--fg-muted)]" />
            ) : (
              <ChevronRight className="h-3 w-3 shrink-0 text-[var(--fg-muted)]" />
            )}
          </button>
          {isExp && (
            <div className="space-y-1.5 border-t border-[var(--border-subtle)] px-2.5 py-2 font-mono-tabular text-[11px]">
              {step.toolArgs && (
                <div>
                  <div className="text-[10px] uppercase text-[var(--fg-muted)]">Args</div>
                  <pre className="max-h-36 overflow-auto whitespace-pre-wrap break-all text-[var(--fg-secondary)]">
                    {step.toolArgs}
                  </pre>
                </div>
              )}
              {outputPreview && (
                <div>
                  <div className="text-[10px] uppercase text-[var(--fg-muted)]">Output</div>
                  <pre className="max-h-56 overflow-auto whitespace-pre-wrap break-words text-[var(--fg-primary)]">
                    {loadFull ? outputPreview : outputPreview.slice(0, 1200)}
                  </pre>
                </div>
              )}
            </div>
          )}
        </div>
      );
    }

    // agent output step
    return (
      <div
        key={stepKey}
        className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5"
      >
        <MarkdownRenderer markdown={step.text} compact />
      </div>
    );
  };

  return (
    <div className="flex h-full min-h-0 flex-col bg-[var(--bg-canvas)]">
      {/* Top Worker Switcher Strip */}
      {allMembers.length > 1 && (
        <div className="flex shrink-0 items-center gap-1 overflow-x-auto border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/70 px-3 py-1.5 [scrollbar-width:none]">
          {allMembers.map((m) => {
            const active = m.name === effectiveMember.name;
            const mTone = swarmMemberStatusTone(m.status);
            return (
              <button
                key={m.name}
                type="button"
                onClick={() => onSelectMember(m.name)}
                className={`inline-flex shrink-0 items-center gap-1.5 rounded-lg border px-2 py-1 font-mono-tabular text-[11px] font-medium transition ${
                  active
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                    : "border-transparent bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <span className={`h-1.5 w-1.5 rounded-full ${mTone.dot} ${mTone.pulse ? "living-dot" : ""}`} />
                <span className="max-w-[110px] truncate">{m.name}</span>
              </button>
            );
          })}
        </div>
      )}

      {/* Header */}
      <div className="flex shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/90 px-3.5 py-2.5">
        <div className="flex min-w-0 items-center gap-2">
          <button
            type="button"
            onClick={onClose}
            title="返回看板"
            className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] lg:hidden"
          >
            <ArrowLeft className="h-3.5 w-3.5" />
          </button>
          <div className="min-w-0">
            <div className="flex items-center gap-1.5">
              <span className={`h-2 w-2 shrink-0 rounded-full ${tone.dot} ${tone.pulse ? "living-dot" : ""}`} />
              <span className="truncate font-mono-tabular text-[13px] font-semibold text-[var(--fg-primary)]">
                @{effectiveMember.name}
              </span>
              <span className="shrink-0 rounded bg-[var(--bg-card-alt)] px-1.5 py-px text-[10px] text-[var(--fg-muted)]">
                {formatSwarmRoleLabel(effectiveMember.role)}
              </span>
              <span className={`shrink-0 rounded-full border px-1.5 py-px text-[10px] font-medium ${tone.badge}`}>
                {formatSwarmMemberStatusLabel(effectiveMember.status)}
              </span>
            </div>
            <div className="mt-0.5 flex flex-wrap items-center gap-1.5 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
              {effectiveMember.model && (
                <span className="inline-flex max-w-[170px] items-center gap-1 truncate">
                  <Cpu className="h-2.5 w-2.5 shrink-0 text-[var(--accent)]" />
                  <span className="truncate">{effectiveMember.model}</span>
                </span>
              )}
              {effectiveMember.workspaceMode && (
                <span className="inline-flex items-center gap-0.5">
                  <GitBranch className="h-2.5 w-2.5" />
                  {effectiveMember.workspaceMode}
                </span>
              )}
              <span>{transcript?.stepCount ?? effectiveMember.stepCount} 步</span>
              {transcript?.telemetry?.inputTokens ? (
                <span>
                  · {formatTokens((transcript.telemetry.inputTokens ?? 0) + (transcript.telemetry.outputTokens ?? 0))} tok
                </span>
              ) : null}
            </div>
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            onClick={() => onFilterBoardByMember(effectiveMember.name)}
            title="在公告板中查看该成员消息"
            className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
          >
            <MessageSquare className="h-3 w-3" />
            <span className="hidden sm:inline">公告</span>
          </button>
          <button
            type="button"
            onClick={() => setLoadFull((v) => !v)}
            title={loadFull ? "切换紧凑模式" : "加载完整轨迹 (full=1)"}
            className={`rounded-lg border px-2 py-1 text-[11px] font-medium transition ${
              loadFull
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            }`}
          >
            {loadFull ? "完整" : "精简"}
          </button>
          <button
            type="button"
            onClick={() => void fetchTranscript(true)}
            title="刷新成员轨迹"
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${refreshing ? "animate-spin text-[var(--accent)]" : ""}`} />
          </button>
          <button
            type="button"
            onClick={onClose}
            title="收起成员详情"
            className="hidden rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] lg:inline-flex"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>

      {/* Metadata Banner (Task / Channels / Error / Quota) */}
      {(taskDescription ||
        effectiveMember.lastError ||
        effectiveMember.quotaWarning ||
        (effectiveMember.channels?.length ?? 0) > 0 ||
        effectiveMember.activity) && (
        <div className="shrink-0 space-y-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/50 px-3.5 py-2 text-[11.5px]">
          {taskDescription && (
            <div className="text-[var(--fg-secondary)]">
              <span className="font-medium text-[var(--fg-muted)]">分工：</span>
              {taskDescription}
            </div>
          )}
          {effectiveMember.activity && effectiveMember.status === "working" && (
            <div className="flex items-center gap-1.5 text-[var(--accent)]">
              <Loader2 className="h-3 w-3 shrink-0 animate-spin" />
              <span className="truncate">{effectiveMember.activity}</span>
              {effectiveMember.background && (
                <span className="shrink-0 rounded bg-[var(--accent-soft)] px-1 py-px text-[10px]">后台命令</span>
              )}
            </div>
          )}
          {(effectiveMember.quotaWarning || effectiveMember.lastError) && (
            <div className="rounded-lg border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-1.5 text-[var(--danger)]">
              {effectiveMember.quotaWarning || effectiveMember.lastError}
            </div>
          )}
          {(effectiveMember.channels?.length ?? 0) > 0 && (
            <div className="flex flex-wrap items-center gap-1">
              <span className="text-[10.5px] text-[var(--fg-muted)]">频道:</span>
              {effectiveMember.channels!.map((ch) => (
                <span
                  key={ch}
                  className="rounded bg-[var(--success-soft)] px-1.5 py-px font-mono-tabular text-[10px] text-[var(--success)]"
                >
                  {ch === "*" ? "#全部" : `#${ch.replace(/^#/, "")}`}
                </span>
              ))}
              {effectiveMember.updatedAtMs && (
                <span className="ml-auto font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                  更新于 {formatRelativeTime(new Date(effectiveMember.updatedAtMs).toISOString())}
                </span>
              )}
            </div>
          )}
        </div>
      )}

      {/* Steps Timeline */}
      <div
        ref={listRef}
        onScroll={() => {
          const el = listRef.current;
          if (!el) return;
          setStickBottom(el.scrollHeight - el.scrollTop - el.clientHeight < 64);
        }}
        className="min-h-0 flex-1 space-y-2 overflow-y-auto px-3.5 py-3"
      >
        {loading && !transcript ? (
          <div className="flex items-center justify-center py-12 text-xs text-[var(--fg-muted)]">
            <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
            正在读取 @{effectiveMember.name} 实时轨迹…
          </div>
        ) : error && !transcript ? (
          <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] p-3 text-xs text-[var(--danger)]">
            <div className="font-medium">无法读取成员轨迹</div>
            <div className="mt-1 opacity-90">{error}</div>
          </div>
        ) : steps.length === 0 ? (
          <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-4 text-center text-xs text-[var(--fg-muted)]">
            暂无可展示的对话轨迹步骤（成员可能刚启动或正在待命）。
          </div>
        ) : (
          <>
            {transcript?.hasTruncatedSteps && !loadFull && (
              <div className="flex items-center justify-between rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1.5 text-[11px] text-[var(--fg-muted)]">
                <span>部分长步骤已截断以提升速度</span>
                <button
                  type="button"
                  onClick={() => setLoadFull(true)}
                  className="inline-flex items-center gap-1 font-medium text-[var(--accent)] hover:underline"
                >
                  加载完整轨迹
                  <ExternalLink className="h-3 w-3" />
                </button>
              </div>
            )}
            {steps.map((step, i) => renderStep(step, i))}
          </>
        )}
      </div>

      {/* Safe Direct Message Bar */}
      {canSendMessage && (
        <div className="safe-bottom shrink-0 border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]/85 px-3.5 py-2.5">
          {sendFeedback && (
            <div
              className={`mb-1.5 flex items-center gap-1 text-[11px] ${
                sendFeedback.kind === "ok" ? "text-[var(--success)]" : "text-[var(--danger)]"
              }`}
            >
              {sendFeedback.kind === "ok" ? (
                <CheckCircle2 className="h-3 w-3 shrink-0" />
              ) : (
                <AlertTriangle className="h-3 w-3 shrink-0" />
              )}
              <span className="truncate">{sendFeedback.text}</span>
            </div>
          )}
          <form
            className="flex items-center gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              void handleSend();
            }}
          >
            <input
              type="text"
              value={replyText}
              onChange={(e) => setReplyText(e.target.value)}
              placeholder={`向 @${effectiveMember.name} 发送追问或指令…`}
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
            />
            <button
              type="submit"
              disabled={sending || !replyText.trim()}
              className="inline-flex h-8 shrink-0 items-center gap-1 rounded-xl bg-[var(--accent)] px-3 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
            >
              {sending ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Send className="h-3.5 w-3.5" />}
              发送
            </button>
          </form>
        </div>
      )}
    </div>
  );
}
