import { useEffect, useState } from "react";
import {
  ArrowRightLeft,
  ArrowUpToLine,
  BookOpen,
  Check,
  Copy,
  Download,
  FolderOpen,
  GitBranch,
  History,
  Layers,
  Loader2,
  MessageSquarePlus,
  Minimize2,
  Pencil,
  Pin,
  Sparkles,
  Swords,
  Terminal,
  X,
} from "lucide-react";
import { copyTextToClipboard } from "../lib/format";
import {
  buildThreadMarkdownExport,
  formatThreadStatsLine,
  resolveEffectiveMessageCount,
  resolveThreadEngineLabel,
  resolveThreadPrimaryPath,
  resolveThreadSessionId,
  resolveThreadStatusMeta,
  resolveThreadThinkingLabel,
} from "../lib/threadInfo";
import type { ContextStats, ThreadMessage, ThreadSummary } from "../types/api";
import type { HubToolsTab } from "./HubToolsDrawerModal";
import type { InspectorTab } from "./WorkspaceInspector";

interface ChatThreadInfoModalProps {
  thread: ThreadSummary;
  modelLabel: string;
  messages: ThreadMessage[];
  totalMessages?: number;
  contextStats?: ContextStats | null;
  isHubThread?: boolean;
  onRenameTitle: (title: string) => Promise<void>;
  onAiSummarizeTitle: () => Promise<{ title: string; fallbackReason?: string | null }>;
  onTogglePin: () => Promise<void>;
  onCompactContext: () => Promise<void>;
  onScrollToTop: () => void;
  onOpenInspectorTab?: (tab: InspectorTab) => void;
  onOpenHubTools?: (tab: HubToolsTab) => void;
  onOpenBattle?: () => void;
  onOpenHandoff?: () => void;
  onClose: () => void;
}

export function ChatThreadInfoModal({
  thread,
  modelLabel,
  messages,
  totalMessages,
  contextStats,
  isHubThread = false,
  onRenameTitle,
  onAiSummarizeTitle,
  onTogglePin,
  onCompactContext,
  onScrollToTop,
  onOpenInspectorTab,
  onOpenHubTools,
  onOpenBattle,
  onOpenHandoff,
  onClose,
}: ChatThreadInfoModalProps) {
  const [isRenaming, setIsRenaming] = useState(false);
  const [draftTitle, setDraftTitle] = useState(thread.title);
  const [savingTitle, setSavingTitle] = useState(false);
  const [summarizingTitle, setSummarizingTitle] = useState(false);
  const [togglingPin, setTogglingPin] = useState(false);
  const [compacting, setCompacting] = useState(false);
  const [copiedField, setCopiedField] = useState<"path" | "id" | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  useEffect(() => {
    setDraftTitle(thread.title);
  }, [thread.id, thread.title]);

  useEffect(() => {
    const onKeyDown = (e: globalThis.KeyboardEvent) => {
      if (e.key === "Escape") {
        if (isRenaming) {
          setIsRenaming(false);
          setDraftTitle(thread.title);
        } else {
          onClose();
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [isRenaming, onClose, thread.title]);

  const statusMeta = resolveThreadStatusMeta(thread);
  const primaryPath = resolveThreadPrimaryPath(thread);
  const isWorktree = Boolean(thread.worktreePath && thread.worktreePath.trim().length > 0);
  const isPinned = Boolean(thread.pinnedAt);
  const engineLabel = resolveThreadEngineLabel(thread);
  const thinkingLabel = resolveThreadThinkingLabel(thread.thinkingLevel);
  const sessionId = resolveThreadSessionId(thread);
  const totalMessageCount = resolveEffectiveMessageCount(messages.length, totalMessages);
  const statsLine = formatThreadStatsLine(totalMessageCount, contextStats, thread);

  const statusBadgeClass =
    statusMeta.tone === "running"
      ? "bg-[var(--success-soft)] text-[var(--success)]"
      : statusMeta.tone === "waiting"
        ? "bg-[var(--warning-soft)] text-[var(--warning)]"
        : statusMeta.tone === "error"
          ? "bg-[var(--danger-soft)] text-[var(--danger)]"
          : "bg-[var(--bg-card-alt)] text-[var(--fg-secondary)]";

  const showToast = (msg: string) => {
    setFeedback(msg);
    window.setTimeout(() => {
      setFeedback((cur) => (cur === msg ? null : cur));
    }, 2200);
  };

  const handleCopy = async (field: "path" | "id", value: string, label: string) => {
    const ok = await copyTextToClipboard(value);
    if (ok) {
      setCopiedField(field);
      showToast(`已复制${label}`);
      window.setTimeout(() => setCopiedField((cur) => (cur === field ? null : cur)), 1600);
    } else {
      showToast("复制失败，请检查剪贴板权限");
    }
  };

  const handleSaveRename = async () => {
    const trimmed = draftTitle.trim();
    if (!trimmed || savingTitle) return;
    setSavingTitle(true);
    try {
      await onRenameTitle(trimmed);
      setIsRenaming(false);
      showToast("已更新会话标题");
    } catch (err) {
      showToast(err instanceof Error ? err.message : "重命名失败");
    } finally {
      setSavingTitle(false);
    }
  };

  const handleAiSummarize = async () => {
    if (summarizingTitle || savingTitle) return;
    setSummarizingTitle(true);
    try {
      const res = await onAiSummarizeTitle();
      if (res.title?.trim()) {
        setDraftTitle(res.title.trim());
      }
      if (res.fallbackReason) {
        showToast(res.fallbackReason);
      }
    } catch (err) {
      showToast(err instanceof Error ? err.message : "AI 起名失败");
    } finally {
      setSummarizingTitle(false);
    }
  };

  const handleExportMarkdown = () => {
    const content = buildThreadMarkdownExport(thread, messages);
    const blob = new Blob([content], { type: "text/markdown;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const safeName = (thread.title.trim() || "apsis-thread").replace(/[\\/:*?"<>|]+/g, "_").slice(0, 64);
    const a = document.createElement("a");
    a.href = url;
    a.download = `${safeName}.md`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    showToast("已导出 Markdown");
  };

  const projectBranch = [
    thread.projectName?.trim() || null,
    thread.branch?.trim() ? (isWorktree ? `WT · ${thread.branch.trim()}` : thread.branch.trim()) : null,
  ]
    .filter(Boolean)
    .join("  /  ");

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-3 backdrop-blur-sm sm:p-4"
      onClick={onClose}
      role="dialog"
      aria-modal="true"
      aria-label="会话信息与快捷操作"
    >
      <div
        className="luminous-glass animate-bloom flex max-h-[88vh] w-full max-w-[520px] flex-col overflow-hidden rounded-3xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3.5 sm:px-5">
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="text-[15px] font-semibold text-[var(--fg-primary)]">会话信息</h2>
            <span className={`rounded-md px-2 py-0.5 text-[11px] font-semibold ${statusBadgeClass}`}>
              {statusMeta.label}
            </span>
            {isPinned && (
              <span className="rounded-md bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-semibold text-[var(--accent)]">
                已置顶
              </span>
            )}
            {isWorktree && (
              <span className="rounded-md bg-[var(--accent-soft)] px-2 py-0.5 font-mono-tabular text-[11px] font-semibold text-[var(--accent)]">
                Worktree
              </span>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭"
            className="flex h-8 w-8 items-center justify-center rounded-xl text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Body */}
        <div className="space-y-3 overflow-y-auto px-4 py-3.5 sm:px-5 sm:py-4">
          {feedback && (
            <div className="rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--accent)]">
              {feedback}
            </div>
          )}

          {/* Title & Inline Rename */}
          <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3.5">
            <div className="mb-1.5 flex items-center justify-between gap-2">
              <span className="text-[11px] font-medium text-[var(--fg-muted)]">会话标题</span>
              {!isRenaming && (
                <button
                  type="button"
                  onClick={() => {
                    setDraftTitle(thread.title);
                    setIsRenaming(true);
                  }}
                  className="inline-flex items-center gap-1 rounded-lg bg-[var(--accent-soft)] px-2.5 py-1 text-[11px] font-semibold text-[var(--accent)] transition hover:brightness-110"
                >
                  <Pencil className="h-3 w-3" />
                  重命名
                </button>
              )}
            </div>

            {!isRenaming ? (
              <p className="break-words text-sm font-semibold leading-snug text-[var(--fg-primary)]">
                {thread.title.trim() || "未命名会话"}
              </p>
            ) : (
              <div className="space-y-2.5">
                <input
                  type="text"
                  autoFocus
                  value={draftTitle}
                  disabled={savingTitle || summarizingTitle}
                  onChange={(e) => setDraftTitle(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      e.preventDefault();
                      void handleSaveRename();
                    }
                  }}
                  placeholder="输入会话标题…"
                  className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-canvas)] px-3 py-2 text-sm text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                />
                <div className="flex items-center justify-between gap-2">
                  <button
                    type="button"
                    disabled={savingTitle || summarizingTitle}
                    onClick={() => void handleAiSummarize()}
                    className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2.5 py-1.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)] disabled:opacity-50"
                  >
                    {summarizingTitle ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : (
                      <Sparkles className="h-3.5 w-3.5" />
                    )}
                    {summarizingTitle ? "生成中…" : "AI 起名"}
                  </button>
                  <div className="flex items-center gap-1.5">
                    <button
                      type="button"
                      disabled={savingTitle}
                      onClick={() => {
                        setDraftTitle(thread.title);
                        setIsRenaming(false);
                      }}
                      className="rounded-xl px-3 py-1.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
                    >
                      取消
                    </button>
                    <button
                      type="button"
                      disabled={savingTitle || summarizingTitle || !draftTitle.trim()}
                      onClick={() => void handleSaveRename()}
                      className="rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-semibold text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
                    >
                      {savingTitle ? "保存中…" : "保存"}
                    </button>
                  </div>
                </div>
              </div>
            )}
          </div>

          {/* Workspace & Runtime Metadata */}
          <div className="divide-y divide-[var(--border-subtle)] rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5">
            <MetaRow label="项目与分支" value={projectBranch || "未绑定项目"} />
            {primaryPath && (
              <MetaRow
                label={isWorktree ? "Worktree 路径" : "工作路径"}
                value={primaryPath}
                monospace
                copied={copiedField === "path"}
                onCopy={() => void handleCopy("path", primaryPath, "工作路径")}
              />
            )}
            <MetaRow
              label="引擎与模型"
              value={[engineLabel, modelLabel, `思考 ${thinkingLabel}`].filter(Boolean).join(" · ")}
            />
            <MetaRow label="会话状态" value={statsLine} />
            <MetaRow
              label="会话 ID"
              value={sessionId}
              monospace
              copied={copiedField === "id"}
              onCopy={() => void handleCopy("id", sessionId, "会话 ID")}
            />
          </div>

          {/* Quick Actions Grid */}
          <div>
            <div className="mb-2 pl-0.5 text-[11px] font-medium text-[var(--fg-muted)]">快捷操作</div>
            <div className="grid grid-cols-2 gap-2">
              <ActionTile
                icon={<ArrowUpToLine className="h-4 w-4" />}
                label="回到顶部"
                onClick={() => {
                  onClose();
                  onScrollToTop();
                }}
              />
              <ActionTile
                icon={<Pin className="h-4 w-4" />}
                label={isPinned ? "取消置顶" : "置顶会话"}
                highlighted={isPinned}
                disabled={togglingPin}
                onClick={async () => {
                  if (togglingPin) return;
                  setTogglingPin(true);
                  try {
                    await onTogglePin();
                    showToast(isPinned ? "已取消置顶" : "已置顶会话");
                  } catch (err) {
                    showToast(err instanceof Error ? err.message : "操作失败");
                  } finally {
                    setTogglingPin(false);
                  }
                }}
              />
              {onOpenInspectorTab && (
                <ActionTile
                  icon={<FolderOpen className="h-4 w-4" />}
                  label="工作区文件"
                  onClick={() => {
                    onClose();
                    onOpenInspectorTab("files");
                  }}
                />
              )}
              {onOpenInspectorTab && (
                <ActionTile
                  icon={<GitBranch className="h-4 w-4" />}
                  label={isWorktree ? "Worktree / Git" : "Git 变更"}
                  onClick={() => {
                    onClose();
                    onOpenInspectorTab("git");
                  }}
                />
              )}
              {onOpenInspectorTab && (
                <ActionTile
                  icon={<Terminal className="h-4 w-4" />}
                  label="终端 PTY"
                  onClick={() => {
                    onClose();
                    onOpenInspectorTab("terminal");
                  }}
                />
              )}
              <ActionTile
                icon={compacting ? <Loader2 className="h-4 w-4 animate-spin" /> : <Minimize2 className="h-4 w-4" />}
                label={compacting ? "压缩中…" : "压缩上下文"}
                disabled={compacting}
                onClick={async () => {
                  if (compacting) return;
                  setCompacting(true);
                  try {
                    await onCompactContext();
                    showToast("已触发上下文压缩");
                  } catch (err) {
                    showToast(err instanceof Error ? err.message : "压缩失败");
                  } finally {
                    setCompacting(false);
                  }
                }}
              />
              {onOpenHandoff ? (
                <ActionTile
                  icon={<ArrowRightLeft className="h-4 w-4" />}
                  label="跨机移交"
                  onClick={() => {
                    onClose();
                    onOpenHandoff();
                  }}
                />
              ) : onOpenInspectorTab ? (
                <ActionTile
                  icon={<Layers className="h-4 w-4" />}
                  label="页面产物"
                  onClick={() => {
                    onClose();
                    onOpenInspectorTab("artifacts");
                  }}
                />
              ) : null}
              {onOpenHubTools && isHubThread && (
                <ActionTile
                  icon={<MessageSquarePlus className="h-4 w-4" />}
                  label="侧聊追问"
                  onClick={() => {
                    onClose();
                    onOpenHubTools("side");
                  }}
                />
              )}
              {onOpenBattle && isHubThread && (
                <ActionTile
                  icon={<Swords className="h-4 w-4" />}
                  label="多模型对比"
                  onClick={() => {
                    onClose();
                    onOpenBattle();
                  }}
                />
              )}
              {onOpenHubTools && (
                <ActionTile
                  icon={<BookOpen className="h-4 w-4" />}
                  label="章节目录"
                  onClick={() => {
                    onClose();
                    onOpenHubTools("chapters");
                  }}
                />
              )}
              {onOpenHubTools && (
                <ActionTile
                  icon={<History className="h-4 w-4" />}
                  label="代码检查点"
                  onClick={() => {
                    onClose();
                    onOpenHubTools("checkpoints");
                  }}
                />
              )}
              <ActionTile
                icon={<Download className="h-4 w-4" />}
                label="导出 Markdown"
                onClick={handleExportMarkdown}
              />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

function MetaRow({
  label,
  value,
  monospace = false,
  copied = false,
  onCopy,
}: {
  label: string;
  value: string;
  monospace?: boolean;
  copied?: boolean;
  onCopy?: () => void;
}) {
  return (
    <div className="flex items-center justify-between gap-2.5 py-2.5">
      <div className="min-w-0 flex-1">
        <div className="text-[11px] text-[var(--fg-muted)]">{label}</div>
        <div
          className={`mt-0.5 break-all text-[12.5px] leading-snug text-[var(--fg-primary)] ${
            monospace ? "font-mono-tabular text-[12px]" : ""
          }`}
        >
          {value}
        </div>
      </div>
      {onCopy && (
        <button
          type="button"
          onClick={onCopy}
          title={`复制${label}`}
          className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
        >
          {copied ? <Check className="h-3.5 w-3.5 text-[var(--success)]" /> : <Copy className="h-3.5 w-3.5" />}
        </button>
      )}
    </div>
  );
}

function ActionTile({
  icon,
  label,
  highlighted = false,
  disabled = false,
  onClick,
}: {
  icon: React.ReactNode;
  label: string;
  highlighted?: boolean;
  disabled?: boolean;
  onClick: () => void | Promise<void>;
}) {
  return (
    <button
      type="button"
      disabled={disabled}
      onClick={() => void onClick()}
      className={`flex items-center gap-2 rounded-xl border px-3 py-2.5 text-left text-xs font-medium transition disabled:opacity-50 ${
        highlighted
          ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
          : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-primary)] hover:border-[var(--border-strong)] hover:bg-[var(--bg-card-alt)]"
      }`}
    >
      <span className={highlighted ? "text-[var(--accent)]" : "text-[var(--fg-secondary)]"}>{icon}</span>
      <span className="truncate">{label}</span>
    </button>
  );
}
