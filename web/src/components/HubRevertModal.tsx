import { useEffect, useState } from "react";
import { AlertTriangle, FileCode2, History, Loader2, RotateCcw, X } from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import type { ThreadRevertPreviewResponse, ThreadRevertResultResponse } from "../types/api";

interface HubRevertModalProps {
  api: ApsisApiClient;
  threadId: string;
  messageId: string;
  onReverted: (res: ThreadRevertResultResponse, refillPrompt: boolean) => Promise<void> | void;
  onClose: () => void;
}

export function HubRevertModal({
  api,
  threadId,
  messageId,
  onReverted,
  onClose,
}: HubRevertModalProps) {
  const [conversationOnly, setConversationOnly] = useState(true);
  const [refillPrompt, setRefillPrompt] = useState(true);
  const [preview, setPreview] = useState<ThreadRevertPreviewResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [executing, setExecuting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    api
      .previewThreadRevert(threadId, { messageId, conversationOnly })
      .then((res) => {
        if (active) setPreview(res);
      })
      .catch((err) => {
        if (active) {
          setPreview(null);
          setError(err instanceof Error ? err.message : "预览回退影响范围失败");
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [api, threadId, messageId, conversationOnly]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !executing) onClose();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [executing, onClose]);

  async function handleConfirmRevert() {
    if (executing) return;
    setExecuting(true);
    setError(null);
    try {
      const res = await api.revertThreadToStep(threadId, { messageId, conversationOnly });
      await onReverted(res, refillPrompt);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "步骤回退执行失败");
    } finally {
      setExecuting(false);
    }
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Hub 步骤回退确认"
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
      onClick={() => !executing && onClose()}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="luminous-glass animate-bloom flex max-h-[86dvh] w-full max-w-lg flex-col overflow-hidden rounded-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] text-xs shadow-2xl"
      >
        <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-4 py-3">
          <div className="flex items-center gap-2">
            <History className="h-4 w-4 text-[var(--accent)]" />
            <h3 className="text-sm font-semibold text-[var(--fg-primary)]">回退到此位置</h3>
          </div>
          <button
            type="button"
            disabled={executing}
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)] disabled:opacity-40"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="min-h-0 flex-1 space-y-3 overflow-y-auto p-4">
          {/* Mode selector */}
          <div className="grid grid-cols-2 gap-2">
            <button
              type="button"
              disabled={executing}
              onClick={() => setConversationOnly(true)}
              className={`rounded-2xl border p-3 text-left transition ${
                conversationOnly
                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
              }`}
            >
              <div className="font-semibold text-[var(--fg-primary)]">仅回退对话</div>
              <div className="mt-0.5 text-[11px] text-[var(--fg-muted)]">
                保留当前工作区文件修改，只裁剪对话轨迹
              </div>
            </button>
            <button
              type="button"
              disabled={executing}
              onClick={() => setConversationOnly(false)}
              className={`rounded-2xl border p-3 text-left transition ${
                !conversationOnly
                  ? "border-[var(--warning)]/50 bg-[var(--warning-soft)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
              }`}
            >
              <div className="font-semibold text-[var(--fg-primary)]">回退对话 + 文件</div>
              <div className="mt-0.5 text-[11px] text-[var(--fg-muted)]">
                同时撤销该步之后由 Hub 修改的代码文件
              </div>
            </button>
          </div>

          {loading ? (
            <div className="flex items-center justify-center py-8 text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
              正在计算回退影响范围…
            </div>
          ) : error ? (
            <div className="flex items-start gap-2 rounded-2xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] p-3 text-[var(--danger)]">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
              <span className="leading-relaxed">{error}</span>
            </div>
          ) : preview ? (
            <div className="space-y-3">
              <div className="space-y-1.5 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3">
                <div className="flex items-center justify-between text-[11px] text-[var(--fg-muted)]">
                  <span>
                    目标：{preview.targetRole === "user" ? "用户消息" : "助手回复"} · Step #{preview.stepIndex}
                  </span>
                  <span className="font-mono-tabular font-medium text-[var(--warning)]">
                    将移除 {preview.messagesToRemove} 条消息
                  </span>
                </div>
                {preview.targetPreview && (
                  <div className="line-clamp-3 rounded-xl bg-[var(--bg-code)] px-2.5 py-2 text-[11.5px] text-[var(--fg-secondary)]">
                    {preview.targetPreview}
                  </div>
                )}
              </div>

              {!conversationOnly && (
                <div className="space-y-1.5 rounded-2xl border border-[var(--warning)]/35 bg-[var(--warning-soft)]/50 p-3">
                  <div className="font-medium text-[var(--fg-primary)]">
                    涉及回滚的文件（{preview.affectedFiles.length}）
                  </div>
                  {preview.affectedFiles.length === 0 ? (
                    <div className="text-[11px] text-[var(--fg-muted)]">该步之后未检测到文件变更</div>
                  ) : (
                    <div className="max-h-36 space-y-1 overflow-y-auto">
                      {preview.affectedFiles.map((f) => (
                        <div
                          key={f.uri || f.path}
                          className="flex items-center gap-1.5 font-mono-tabular text-[11px] text-[var(--fg-primary)]"
                        >
                          <FileCode2 className="h-3 w-3 shrink-0 text-[var(--accent)]" />
                          <span className="truncate">{f.path}</span>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              )}

              {preview.prefillText && (
                <label className="flex cursor-pointer items-center gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2 text-[11.5px] text-[var(--fg-secondary)]">
                  <input
                    type="checkbox"
                    checked={refillPrompt}
                    onChange={(e) => setRefillPrompt(e.target.checked)}
                    className="accent-[var(--accent)]"
                  />
                  <span>将原用户提问回填到输入框以便修改重发</span>
                </label>
              )}
            </div>
          ) : null}
        </div>

        <div className="flex items-center justify-end gap-2 border-t border-[var(--border-subtle)] px-4 py-3">
          <button
            type="button"
            disabled={executing}
            onClick={onClose}
            className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-1.5 font-medium text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-45"
          >
            取消
          </button>
          <button
            type="button"
            disabled={loading || executing || !preview}
            onClick={() => void handleConfirmRevert()}
            className={`inline-flex items-center gap-1.5 rounded-xl px-4 py-1.5 font-medium text-white transition disabled:opacity-45 ${
              conversationOnly
                ? "bg-[var(--accent)] hover:bg-[var(--accent-hover)]"
                : "bg-[var(--danger)] hover:brightness-110"
            }`}
          >
            {executing ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <RotateCcw className="h-3.5 w-3.5" />}
            {executing ? "正在回退…" : conversationOnly ? "确认回退对话" : "确认回退对话与文件"}
          </button>
        </div>
      </div>
    </div>
  );
}
