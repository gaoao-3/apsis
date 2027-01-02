import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  ArrowLeft,
  BookOpen,
  Brain,
  Camera,
  ChevronDown,
  ChevronRight,
  GitBranch,
  History,
  Loader2,
  MessageSquarePlus,
  Quote,
  RefreshCw,
  RotateCcw,
  Search,
  Send,
  ShieldCheck,
  Sparkles,
  Trash2,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { appConfirm } from "./AppDialog";
import { formatRelativeTime } from "../lib/format";
import type {
  CheckpointDiffSummary,
  HubChapterItem,
  HubSideQuestionItem,
  TurnCheckpointRecord,
} from "../types/api";
import { MarkdownRenderer } from "./MarkdownRenderer";

export type HubToolsTab = "side" | "chapters" | "checkpoints";

interface HubToolsDrawerModalProps {
  api: ApsisApiClient;
  threadId: string;
  threadTitle: string;
  isHubThread: boolean;
  initialTab: HubToolsTab;
  onJumpToMessage: (messageId: string) => boolean;
  onInsertDraft: (text: string) => void;
  onShowToast?: (msg: string) => void;
  onClose: () => void;
}

export function HubToolsDrawerModal({
  api,
  threadId,
  threadTitle,
  isHubThread,
  initialTab,
  onJumpToMessage,
  onInsertDraft,
  onShowToast,
  onClose,
}: HubToolsDrawerModalProps) {
  const [activeTab, setActiveTab] = useState<HubToolsTab>(initialTab);

  useEffect(() => {
    setActiveTab(initialTab);
  }, [initialTab]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [onClose]);

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Hub 高阶工具：侧聊、章节目录与代码检查点"
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/55 backdrop-blur-xs sm:items-center sm:p-4"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="luminous-glass animate-bloom safe-bottom flex h-[90dvh] w-full max-w-3xl flex-col overflow-hidden rounded-t-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] shadow-2xl sm:h-[82dvh] sm:rounded-3xl"
      >
        {/* Top Header */}
        <header className="flex shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3">
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <Sparkles className="h-4 w-4 shrink-0 text-[var(--accent)]" />
              <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                会话高阶工具
              </h2>
              {isHubThread && (
                <span className="shrink-0 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10px] font-medium text-[var(--accent)]">
                  Hub
                </span>
              )}
            </div>
            <div className="mt-0.5 truncate text-[11px] text-[var(--fg-muted)]">
              {threadTitle || "当前会话"}
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            title="关闭 (Esc)"
            className="rounded-xl p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </header>

        {/* Segmented Tab Strip */}
        <div className="flex shrink-0 items-center gap-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/50 px-4 py-2 text-xs">
          {(
            [
              ["side", "侧聊追问", MessageSquarePlus],
              ["chapters", "章节目录", BookOpen],
              ["checkpoints", "代码检查点", History],
            ] as const
          ).map(([id, label, Icon]) => (
            <button
              key={id}
              type="button"
              onClick={() => setActiveTab(id)}
              className={`inline-flex flex-1 items-center justify-center gap-1.5 rounded-xl px-3 py-1.5 font-medium transition sm:flex-initial ${
                activeTab === id
                  ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                  : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              }`}
            >
              <Icon className="h-3.5 w-3.5 shrink-0" />
              <span className="truncate">{label}</span>
            </button>
          ))}
        </div>

        {/* Tab Body */}
        <div className="min-h-0 flex-1 overflow-hidden">
          {activeTab === "side" && (
            <SideQuestionsPane
              api={api}
              threadId={threadId}
              isHubThread={isHubThread}
              onInsertDraft={(txt) => {
                onInsertDraft(txt);
                onClose();
              }}
              onShowToast={onShowToast}
            />
          )}
          {activeTab === "chapters" && (
            <ChaptersPane
              api={api}
              threadId={threadId}
              onJumpToMessage={(messageId) => {
                const found = onJumpToMessage(messageId);
                if (found) {
                  onClose();
                } else {
                  onShowToast?.("该章节对应的消息在更早历史中，请先点击顶部「加载更早历史」后再跳转");
                }
              }}
            />
          )}
          {activeTab === "checkpoints" && (
            <CheckpointsPane
              api={api}
              threadId={threadId}
              onShowToast={onShowToast}
            />
          )}
        </div>
      </div>
    </div>
  );
}

// ── 1. Hub Side Questions (侧聊追问) ──

function SideQuestionsPane({
  api,
  threadId,
  isHubThread,
  onInsertDraft,
  onShowToast,
}: {
  api: ApsisApiClient;
  threadId: string;
  isHubThread: boolean;
  onInsertDraft: (text: string) => void;
  onShowToast?: (msg: string) => void;
}) {
  const [items, setItems] = useState<HubSideQuestionItem[]>([]);
  const [hubConnected, setHubConnected] = useState(true);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [sending, setSending] = useState(false);
  const [newQuestion, setNewQuestion] = useState("");
  const [newTitle, setNewTitle] = useState("");
  const [replyDraft, setReplyDraft] = useState("");
  const [error, setError] = useState<string | null>(null);
  const pollSeqRef = useRef(0);
  const bottomRef = useRef<HTMLDivElement | null>(null);

  const loadList = useCallback(
    async (silent = false) => {
      if (!isHubThread) {
        setLoading(false);
        return;
      }
      if (!silent) setLoading(true);
      try {
        const res = await api.listHubSideQuestions(threadId);
        setHubConnected(res.hubConnected);
        setItems(res.items ?? []);
        setError(null);
      } catch (err) {
        if (!silent) setError(err instanceof Error ? err.message : "加载侧聊列表失败");
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [api, threadId, isHubThread],
  );

  useEffect(() => {
    setSelectedId(null);
    void loadList(false);
  }, [loadList]);

  const activeItem = useMemo(
    () => items.find((item) => item.sideId === selectedId) ?? null,
    [items, selectedId],
  );

  // Poll active side question while running
  useEffect(() => {
    if (!activeItem || activeItem.status !== "running") return;
    const seq = ++pollSeqRef.current;
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      try {
        const detail = await api.getHubSideQuestionDetail(threadId, activeItem.sideId);
        if (cancelled || pollSeqRef.current !== seq) return;
        setItems((prev) =>
          prev.map((it) =>
            it.sideId === detail.sideId
              ? {
                  ...it,
                  status: detail.status,
                  messages: detail.messages,
                  messageCount: detail.messages.length,
                  lastAssistantPreview:
                    [...detail.messages].reverse().find((m) => m.role === "assistant")?.text.slice(0, 140) ??
                    it.lastAssistantPreview,
                }
              : it,
          ),
        );
      } catch {
        // retry on manual refresh
      }
    }, 1600);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [api, threadId, activeItem]);

  useEffect(() => {
    if (activeItem) {
      bottomRef.current?.scrollIntoView({ behavior: "smooth", block: "end" });
    }
  }, [activeItem?.messages.length]);

  async function handleCreate() {
    const q = newQuestion.trim();
    if (!q || creating) return;
    setCreating(true);
    setError(null);
    try {
      const created = await api.createHubSideQuestion(threadId, {
        question: q,
        title: newTitle.trim() || undefined,
      });
      const entry: HubSideQuestionItem = {
        sideId: created.sideId,
        title: created.title || q.slice(0, 42),
        status: created.status,
        messageCount: created.messages.length,
        lastAssistantPreview: "",
        messages: created.messages,
      };
      setItems((prev) => [entry, ...prev]);
      setSelectedId(created.sideId);
      setNewQuestion("");
      setNewTitle("");
    } catch (err) {
      setError(err instanceof Error ? err.message : "发起侧聊失败");
    } finally {
      setCreating(false);
    }
  }

  async function handleSendReply() {
    if (!activeItem || !replyDraft.trim() || sending) return;
    const text = replyDraft.trim();
    setSending(true);
    setError(null);
    try {
      const updated = await api.sendHubSideQuestionMessage(threadId, activeItem.sideId, text);
      setReplyDraft("");
      setItems((prev) =>
        prev.map((it) =>
          it.sideId === updated.sideId
            ? {
                ...it,
                status: updated.status,
                messages: updated.messages,
                messageCount: updated.messages.length,
              }
            : it,
        ),
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : "发送追问失败");
    } finally {
      setSending(false);
    }
  }

  async function handleDelete(sideId: string) {
    if (!(await appConfirm("确认删除这条侧聊记录？"))) return;
    try {
      await api.deleteHubSideQuestion(threadId, sideId);
      setItems((prev) => prev.filter((it) => it.sideId !== sideId));
      if (selectedId === sideId) setSelectedId(null);
      onShowToast?.("已删除侧聊");
    } catch (err) {
      setError(err instanceof Error ? err.message : "删除侧聊失败");
    }
  }

  if (!isHubThread) {
    return (
      <div className="flex h-full flex-col items-center justify-center gap-2.5 p-6 text-center text-xs text-[var(--fg-muted)]">
        <MessageSquarePlus className="h-7 w-7 text-[var(--fg-muted)]/70" />
        <div className="font-medium text-[var(--fg-primary)]">侧聊追问仅支持 Antigravity Hub 会话</div>
        <p className="max-w-sm leading-relaxed">
          在 Hub 会话中，侧聊可以继承当前上下文发起独立旁白问答，既不打断主线程任务，也不会污染主对话记录。
        </p>
      </div>
    );
  }

  return (
    <div className="flex h-full min-h-0 flex-col md:flex-row">
      {/* Left List + New Side Question */}
      <div
        className={`${activeItem ? "hidden md:flex" : "flex"} min-h-0 w-full shrink-0 flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] md:w-[270px]`}
      >
        <div className="space-y-2 border-b border-[var(--border-subtle)] p-3 text-xs">
          <div className="flex items-center justify-between">
            <span className="font-medium text-[var(--fg-primary)]">发起新侧聊</span>
            <button
              type="button"
              onClick={() => void loadList(false)}
              title="刷新侧聊"
              className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            </button>
          </div>
          <input
            type="text"
            value={newTitle}
            onChange={(e) => setNewTitle(e.target.value)}
            placeholder="侧聊标题（可选）"
            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
          />
          <textarea
            value={newQuestion}
            onChange={(e) => setNewQuestion(e.target.value)}
            onKeyDown={(e) => {
              if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
                e.preventDefault();
                void handleCreate();
              }
            }}
            rows={2}
            placeholder="基于当前上下文旁白提问（不污染主对话）…"
            className="w-full resize-none rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
          />
          <button
            type="button"
            disabled={creating || !newQuestion.trim() || !hubConnected}
            onClick={() => void handleCreate()}
            className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
          >
            {creating ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <MessageSquarePlus className="h-3.5 w-3.5" />}
            {creating ? "创建中…" : "发起侧聊"}
          </button>
        </div>

        {!hubConnected && (
          <div className="border-b border-[var(--warning)]/30 bg-[var(--warning-soft)] px-3 py-1.5 text-[11px] text-[var(--warning)]">
            Hub 服务当前未连接，暂无法同步侧聊
          </div>
        )}
        {error && (
          <div className="border-b border-[var(--danger)]/30 bg-[var(--danger-soft)] px-3 py-1.5 text-[11px] text-[var(--danger)]">
            {error}
          </div>
        )}

        <div className="flex-1 space-y-1.5 overflow-y-auto p-2.5 text-xs">
          {loading && items.length === 0 ? (
            <div className="flex items-center justify-center py-10 text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin" />
              读取侧聊…
            </div>
          ) : items.length === 0 ? (
            <div className="py-10 text-center text-[var(--fg-muted)]">
              暂无侧聊，可在上方随时发起旁白追问
            </div>
          ) : (
            items.map((item) => {
              const selected = item.sideId === selectedId;
              return (
                <div
                  key={item.sideId}
                  role="button"
                  tabIndex={0}
                  onClick={() => setSelectedId(item.sideId)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" || e.key === " ") {
                      e.preventDefault();
                      setSelectedId(item.sideId);
                    }
                  }}
                  className={`group cursor-pointer rounded-2xl border p-2.5 transition ${
                    selected
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                  }`}
                >
                  <div className="flex items-center justify-between gap-1.5">
                    <div className="flex min-w-0 items-center gap-1.5">
                      {item.status === "running" && (
                        <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--accent)] living-dot" />
                      )}
                      <span className="truncate font-medium text-[var(--fg-primary)]">{item.title}</span>
                    </div>
                    <button
                      type="button"
                      title="删除侧聊"
                      onClick={(e) => {
                        e.stopPropagation();
                        void handleDelete(item.sideId);
                      }}
                      className="shrink-0 rounded p-0.5 text-[var(--fg-muted)] opacity-75 hover:text-[var(--danger)] md:opacity-0 md:group-hover:opacity-100"
                    >
                      <Trash2 className="h-3 w-3" />
                    </button>
                  </div>
                  {item.lastAssistantPreview && (
                    <div className="mt-1 line-clamp-2 text-[11px] text-[var(--fg-muted)]">
                      {item.lastAssistantPreview}
                    </div>
                  )}
                  <div className="mt-1.5 flex items-center justify-between text-[10px] text-[var(--fg-muted)]">
                    <span>{item.messageCount} 条消息</span>
                    <span>{item.status === "running" ? "回复中…" : item.status === "error" ? "异常" : "就绪"}</span>
                  </div>
                </div>
              );
            })
          )}
        </div>
      </div>

      {/* Right Side-Chat Detail */}
      <div className={`${activeItem ? "flex" : "hidden md:flex"} min-w-0 flex-1 flex-col bg-[var(--bg-canvas)]`}>
        {!activeItem ? (
          <div className="flex flex-1 flex-col items-center justify-center gap-2 p-6 text-center text-xs text-[var(--fg-muted)]">
            <MessageSquarePlus className="h-6 w-6 opacity-60" />
            <span>选择左侧一条侧聊查看详情，或直接发起新追问</span>
          </div>
        ) : (
          <>
            <div className="flex shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/80 px-3 py-2 text-xs">
              <div className="flex min-w-0 items-center gap-2">
                <button
                  type="button"
                  onClick={() => setSelectedId(null)}
                  className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] md:hidden"
                >
                  <ArrowLeft className="h-3.5 w-3.5" />
                </button>
                <span className="truncate font-semibold text-[var(--fg-primary)]">{activeItem.title}</span>
                {activeItem.status === "running" && (
                  <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10px] text-[var(--accent)]">
                    <Loader2 className="h-2.5 w-2.5 animate-spin" />
                    回复中
                  </span>
                )}
              </div>
              <div className="flex shrink-0 items-center gap-1">
                {activeItem.messages.some((m) => m.role === "assistant") && (
                  <button
                    type="button"
                    onClick={() => {
                      const last = [...activeItem.messages].reverse().find((m) => m.role === "assistant");
                      if (!last) return;
                      onInsertDraft(`> [侧聊「${activeItem.title}」结论]\n> ${last.text.trim().slice(0, 400)}\n\n`);
                    }}
                    title="将最新侧聊结论引用到主对话输入框"
                    className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
                  >
                    <Quote className="h-3 w-3" />
                    引用到主对话
                  </button>
                )}
                <button
                  type="button"
                  title="刷新"
                  onClick={async () => {
                    try {
                      const detail = await api.getHubSideQuestionDetail(threadId, activeItem.sideId);
                      setItems((prev) =>
                        prev.map((it) =>
                          it.sideId === detail.sideId
                            ? { ...it, status: detail.status, messages: detail.messages, messageCount: detail.messages.length }
                            : it,
                        ),
                      );
                    } catch {
                      // ignore
                    }
                  }}
                  className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                </button>
              </div>
            </div>

            <div className="min-h-0 flex-1 space-y-3 overflow-y-auto p-3.5 text-xs">
              {activeItem.messages.map((m) =>
                m.role === "user" ? (
                  <div key={m.id} className="flex justify-end">
                    <div className="max-w-[85%] rounded-2xl rounded-tr-md border border-[var(--border-strong)] bg-[var(--bg-card-alt)] px-3 py-2 whitespace-pre-wrap text-[var(--fg-primary)]">
                      {m.text}
                    </div>
                  </div>
                ) : (
                  <div key={m.id} className="space-y-1.5 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3">
                    {m.thinking && (
                      <details className="rounded-xl bg-[var(--bg-shell)]/80 px-2.5 py-1.5 text-[11px] text-[var(--fg-muted)]">
                        <summary className="flex cursor-pointer items-center gap-1.5 font-medium">
                          <Brain className="h-3 w-3" />
                          思考过程（{m.thinking.length} 字）
                        </summary>
                        <div className="mt-1.5 whitespace-pre-wrap leading-relaxed">{m.thinking}</div>
                      </details>
                    )}
                    <MarkdownRenderer markdown={m.text} compact />
                  </div>
                ),
              )}
              {activeItem.status === "running" && (
                <div className="flex items-center gap-2 text-[var(--fg-muted)]">
                  <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent)]" />
                  <span>正在生成侧聊回复…</span>
                </div>
              )}
              <div ref={bottomRef} />
            </div>

            <div className="shrink-0 border-t border-[var(--border-subtle)] bg-[var(--bg-shell)] p-2.5">
              <div className="flex items-end gap-2">
                <textarea
                  value={replyDraft}
                  onChange={(e) => setReplyDraft(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
                      e.preventDefault();
                      void handleSendReply();
                    }
                  }}
                  rows={1}
                  placeholder="继续在这个侧聊中追问（Enter 发送）…"
                  className="min-w-0 flex-1 resize-none rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
                />
                <button
                  type="button"
                  disabled={sending || !replyDraft.trim()}
                  onClick={() => void handleSendReply()}
                  className="inline-flex h-8 shrink-0 items-center gap-1 rounded-xl bg-[var(--accent)] px-3 text-xs font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-45"
                >
                  {sending ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Send className="h-3.5 w-3.5" />}
                  追问
                </button>
              </div>
            </div>
          </>
        )}
      </div>
    </div>
  );
}

// ── 2. Chapters Outline (章节目录) ──

function ChaptersPane({
  api,
  threadId,
  onJumpToMessage,
}: {
  api: ApsisApiClient;
  threadId: string;
  onJumpToMessage: (messageId: string) => void;
}) {
  const [chapters, setChapters] = useState<HubChapterItem[]>([]);
  const [hubConnected, setHubConnected] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.getHubChapters(threadId);
      setChapters(res.chapters ?? []);
      setHubConnected(res.hubConnected);
    } catch (err) {
      setError(err instanceof Error ? err.message : "加载章节目录失败");
    } finally {
      setLoading(false);
    }
  }, [api, threadId]);

  useEffect(() => {
    void load();
  }, [load]);

  const filtered = useMemo(() => {
    const q = filter.trim().toLowerCase();
    if (!q) return chapters;
    return chapters.filter(
      (c) => c.title.toLowerCase().includes(q) || c.preview.toLowerCase().includes(q),
    );
  }, [chapters, filter]);

  return (
    <div className="flex h-full flex-col text-xs">
      <div className="flex items-center gap-2 border-b border-[var(--border-subtle)] px-4 py-2.5">
        <div className="relative min-w-0 flex-1">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
          <input
            type="search"
            value={filter}
            onChange={(e) => setFilter(e.target.value)}
            placeholder="筛选章节标题或关键词…"
            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pr-3 pl-8 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
          />
        </div>
        <span className="hidden shrink-0 rounded-full bg-[var(--bg-card-alt)] px-2.5 py-1 text-[10.5px] text-[var(--fg-muted)] sm:inline">
          {hubConnected ? "Hub AI 章节" : "轮次大纲"} · {chapters.length} 章
        </span>
        <button
          type="button"
          onClick={() => void load()}
          title="重新生成目录"
          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
        </button>
      </div>

      {error && (
        <div className="border-b border-[var(--danger)]/30 bg-[var(--danger-soft)] px-4 py-2 text-[11px] text-[var(--danger)]">
          {error}
        </div>
      )}

      <div className="flex-1 space-y-2 overflow-y-auto p-3.5">
        {loading && chapters.length === 0 ? (
          <div className="flex items-center justify-center py-14 text-[var(--fg-muted)]">
            <Loader2 className="mr-2 h-4 w-4 animate-spin" />
            正在梳理对话章节目录…
          </div>
        ) : filtered.length === 0 ? (
          <div className="py-14 text-center text-[var(--fg-muted)]">
            {chapters.length === 0 ? "当前会话尚无章节记录" : "未找到匹配的章节"}
          </div>
        ) : (
          filtered.map((ch) => (
            <button
              key={`${ch.index}:${ch.messageId ?? ch.startStepIndex}`}
              type="button"
              disabled={!ch.messageId}
              onClick={() => ch.messageId && onJumpToMessage(ch.messageId)}
              className="flex w-full items-start gap-3 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-left transition hover:border-[var(--accent-border)] hover:bg-[var(--accent-soft)]/40 disabled:opacity-50"
            >
              <span className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-lg bg-[var(--accent-soft)] font-mono-tabular text-[11px] font-semibold text-[var(--accent)]">
                {ch.index}
              </span>
              <div className="min-w-0 flex-1">
                <div className="font-medium text-[var(--fg-primary)]">{ch.title}</div>
                {ch.preview && ch.preview !== ch.title && (
                  <div className="mt-0.5 line-clamp-2 text-[11px] text-[var(--fg-muted)]">
                    {ch.preview}
                  </div>
                )}
                <div className="mt-1 font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                  Step {ch.startStepIndex}–{ch.endStepIndex}
                </div>
              </div>
              <ChevronRight className="mt-1 h-4 w-4 shrink-0 text-[var(--fg-muted)]" />
            </button>
          ))
        )}
      </div>
    </div>
  );
}

// ── 3. Workspace Checkpoints (代码检查点与回滚) ──

function CheckpointsPane({
  api,
  threadId,
  onShowToast,
}: {
  api: ApsisApiClient;
  threadId: string;
  onShowToast?: (msg: string) => void;
}) {
  const [checkpoints, setCheckpoints] = useState<TurnCheckpointRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [creating, setCreating] = useState(false);
  const [restoringId, setRestoringId] = useState<string | null>(null);
  const [labelInput, setLabelInput] = useState("");
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [diffsById, setDiffsById] = useState<Record<string, CheckpointDiffSummary>>({});
  const [loadingDiffId, setLoadingDiffId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.listCheckpoints(threadId, 50);
      setCheckpoints(res.checkpoints ?? []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "加载检查点列表失败");
    } finally {
      setLoading(false);
    }
  }, [api, threadId]);

  useEffect(() => {
    void load();
  }, [load]);

  async function handleCreateManual() {
    if (creating) return;
    setCreating(true);
    setError(null);
    try {
      const res = await api.createCheckpoint(threadId, labelInput.trim() || "手动快照");
      setCheckpoints(res.checkpoints ?? []);
      setLabelInput("");
      onShowToast?.(`已创建代码快照：${res.checkpoint.label}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建检查点失败");
    } finally {
      setCreating(false);
    }
  }

  async function handleToggleDiff(cpId: string) {
    if (expandedId === cpId) {
      setExpandedId(null);
      return;
    }
    setExpandedId(cpId);
    setLoadingDiffId(cpId);
    try {
      const diff = await api.getCheckpointDiff(threadId, cpId);
      setDiffsById((prev) => ({ ...prev, [cpId]: diff }));
    } catch (err) {
      setError(err instanceof Error ? err.message : "获取快照差异失败");
    } finally {
      setLoadingDiffId(null);
    }
  }

  async function handleRestore(cp: TurnCheckpointRecord) {
    if (restoringId) return;
    if (
      !(await appConfirm(
        `确认将当前工作区文件回滚到检查点 #${cp.seq}「${cp.label}」？\n（宿主机在回滚前会自动创建一份安全备份快照）`,
      ))
    ) {
      return;
    }
    setRestoringId(cp.id);
    setError(null);
    try {
      const res = await api.restoreCheckpoint(threadId, cp.id);
      setCheckpoints(res.checkpoints ?? []);
      setDiffsById({});
      setExpandedId(null);
      onShowToast?.(`工作区已回滚至 #${cp.seq}「${cp.label}」`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "回滚检查点失败");
    } finally {
      setRestoringId(null);
    }
  }

  const kindBadge = (kind: TurnCheckpointRecord["kind"]) => {
    if (kind === "manual") {
      return <span className="rounded-full bg-[var(--accent-soft)] px-2 py-px text-[10px] font-medium text-[var(--accent)]">手动快照</span>;
    }
    if (kind === "safety") {
      return <span className="rounded-full bg-[var(--warning-soft)] px-2 py-px text-[10px] font-medium text-[var(--warning)]">安全备份</span>;
    }
    return <span className="rounded-full bg-[var(--bg-card-alt)] px-2 py-px text-[10px] text-[var(--fg-secondary)]">轮次自动</span>;
  };

  return (
    <div className="flex h-full flex-col text-xs">
      <div className="flex flex-wrap items-center gap-2 border-b border-[var(--border-subtle)] px-4 py-2.5">
        <input
          type="text"
          value={labelInput}
          onChange={(e) => setLabelInput(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter") void handleCreateManual();
          }}
          placeholder="输入快照备注（可选，如「重构前备份」）…"
          className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
        />
        <button
          type="button"
          disabled={creating}
          onClick={() => void handleCreateManual()}
          className="inline-flex shrink-0 items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-45"
        >
          {creating ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Camera className="h-3.5 w-3.5" />}
          手动拍照
        </button>
        <button
          type="button"
          onClick={() => void load()}
          title="刷新检查点"
          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
        </button>
      </div>

      {error && (
        <div className="flex items-center gap-2 border-b border-[var(--danger)]/30 bg-[var(--danger-soft)] px-4 py-2 text-[11px] text-[var(--danger)]">
          <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <div className="flex-1 space-y-2 overflow-y-auto p-3.5">
        {loading && checkpoints.length === 0 ? (
          <div className="flex items-center justify-center py-14 text-[var(--fg-muted)]">
            <Loader2 className="mr-2 h-4 w-4 animate-spin" />
            加载检查点历史…
          </div>
        ) : checkpoints.length === 0 ? (
          <div className="flex flex-col items-center justify-center gap-2 py-14 text-center text-[var(--fg-muted)]">
            <ShieldCheck className="h-7 w-7 opacity-60" />
            <div>暂无代码检查点</div>
            <p className="max-w-xs text-[11px]">
              在 Git 工作区发送消息时会自动记录轮次快照，也可点击上方「手动拍照」随时备份当前代码。
            </p>
          </div>
        ) : (
          checkpoints.map((cp) => {
            const expanded = expandedId === cp.id;
            const diff = diffsById[cp.id];
            const isRestoring = restoringId === cp.id;
            return (
              <div
                key={cp.id}
                className="overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)]"
              >
                <div className="flex items-start justify-between gap-2 p-3">
                  <button
                    type="button"
                    onClick={() => void handleToggleDiff(cp.id)}
                    className="flex min-w-0 flex-1 items-start gap-2 text-left"
                  >
                    <span className="mt-0.5 text-[var(--fg-muted)]">
                      {expanded ? <ChevronDown className="h-3.5 w-3.5" /> : <ChevronRight className="h-3.5 w-3.5" />}
                    </span>
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="font-mono-tabular font-semibold text-[var(--accent)]">#{cp.seq}</span>
                        <span className="truncate font-medium text-[var(--fg-primary)]">{cp.label}</span>
                        {kindBadge(cp.kind)}
                      </div>
                      <div className="mt-1 flex flex-wrap items-center gap-2 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                        {cp.branch && (
                          <span className="inline-flex items-center gap-1">
                            <GitBranch className="h-3 w-3" />
                            {cp.branch}
                          </span>
                        )}
                        <span>{cp.treeSha.slice(0, 7)}</span>
                        <span>· {cp.fileCount} 文件</span>
                        <span>· {formatRelativeTime(cp.createdAt)}</span>
                      </div>
                    </div>
                  </button>

                  <button
                    type="button"
                    disabled={Boolean(restoringId)}
                    onClick={() => void handleRestore(cp)}
                    className="inline-flex shrink-0 items-center gap-1 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2.5 py-1 text-[11px] font-medium text-[var(--accent)] transition hover:brightness-110 disabled:opacity-45"
                  >
                    {isRestoring ? <Loader2 className="h-3 w-3 animate-spin" /> : <RotateCcw className="h-3 w-3" />}
                    回滚
                  </button>
                </div>

                {expanded && (
                  <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-code)] p-3">
                    {loadingDiffId === cp.id ? (
                      <div className="flex items-center justify-center py-4 text-[var(--fg-muted)]">
                        <Loader2 className="mr-1.5 h-3.5 w-3.5 animate-spin" />
                        对比当前工作区差异…
                      </div>
                    ) : diff ? (
                      diff.filesChanged === 0 ? (
                        <div className="py-2 text-center text-[11px] text-[var(--fg-muted)]">
                          当前工作区与该快照完全一致（无文件差异）
                        </div>
                      ) : (
                        <div className="space-y-2">
                          <div className="flex flex-wrap items-center justify-between gap-2 font-mono-tabular text-[11px]">
                            <span className="text-[var(--fg-secondary)]">
                              与当前工作区差异：{diff.filesChanged} 个文件
                            </span>
                            <span>
                              <span className="text-[var(--success)]">+{diff.insertions}</span>{" "}
                              <span className="text-[var(--danger)]">-{diff.deletions}</span>
                            </span>
                          </div>
                          {diff.statText && (
                            <pre className="overflow-x-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)]/70 p-2 font-mono-tabular text-[10.5px] text-[var(--fg-secondary)]">
                              {diff.statText}
                            </pre>
                          )}
                          {diff.diffPreview && (
                            <div className="max-h-56 overflow-auto rounded-lg border border-[var(--border-subtle)] p-1.5 font-mono-tabular text-[11px] leading-relaxed">
                              {diff.diffPreview.split("\n").map((line, i) => {
                                const cls =
                                  line.startsWith("+") && !line.startsWith("+++")
                                    ? "bg-[var(--diff-add-bg)] text-[var(--success)]"
                                    : line.startsWith("-") && !line.startsWith("---")
                                      ? "bg-[var(--diff-del-bg)] text-[var(--danger)]"
                                      : line.startsWith("@@")
                                        ? "font-semibold text-[var(--accent)]"
                                        : "text-[var(--fg-secondary)]";
                                return (
                                  <div key={i} className={`whitespace-pre px-1.5 ${cls}`}>
                                    {line || " "}
                                  </div>
                                );
                              })}
                            </div>
                          )}
                        </div>
                      )
                    ) : null}
                  </div>
                )}
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}
