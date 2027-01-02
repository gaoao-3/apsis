import { useEffect, useRef, useState } from "react";
import { AlertTriangle, HelpCircle, X } from "lucide-react";

export interface ConfirmDialogOptions {
  title?: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  tone?: "danger" | "accent";
}

export interface PromptDialogOptions {
  title?: string;
  message?: string;
  defaultValue?: string;
  placeholder?: string;
  confirmLabel?: string;
  cancelLabel?: string;
  multiline?: boolean;
}

type ActiveDialogRequest =
  | {
      kind: "confirm";
      title: string;
      message: string;
      confirmLabel: string;
      cancelLabel: string;
      tone: "danger" | "accent";
      resolve: (ok: boolean) => void;
    }
  | {
      kind: "prompt";
      title: string;
      message: string;
      defaultValue: string;
      placeholder: string;
      confirmLabel: string;
      cancelLabel: string;
      multiline: boolean;
      resolve: (value: string | null) => void;
    };

type DialogListener = (req: ActiveDialogRequest) => void;

let activeListener: DialogListener | null = null;

export function appConfirm(opts: string | ConfirmDialogOptions): Promise<boolean> {
  const normalized: ConfirmDialogOptions =
    typeof opts === "string" ? { message: opts } : opts;
  return new Promise<boolean>((resolve) => {
    if (!activeListener) {
      resolve(false);
      return;
    }
    const isDanger =
      normalized.tone === "danger" ||
      (!normalized.tone && /删除|放弃|丢弃|撤销|移除|清理|强制|永久|合并|回滚/.test(normalized.message));
    activeListener({
      kind: "confirm",
      title: normalized.title ?? (isDanger ? "操作确认" : "确认继续"),
      message: normalized.message,
      confirmLabel: normalized.confirmLabel ?? (isDanger ? "确认执行" : "确认"),
      cancelLabel: normalized.cancelLabel ?? "取消",
      tone: normalized.tone ?? (isDanger ? "danger" : "accent"),
      resolve,
    });
  });
}

export function appPrompt(opts: string | PromptDialogOptions): Promise<string | null> {
  const normalized: PromptDialogOptions =
    typeof opts === "string" ? { title: opts } : opts;
  return new Promise<string | null>((resolve) => {
    if (!activeListener) {
      resolve(null);
      return;
    }
    activeListener({
      kind: "prompt",
      title: normalized.title ?? "输入内容",
      message: normalized.message ?? "",
      defaultValue: normalized.defaultValue ?? "",
      placeholder: normalized.placeholder ?? "",
      confirmLabel: normalized.confirmLabel ?? "确定",
      cancelLabel: normalized.cancelLabel ?? "取消",
      multiline: normalized.multiline === true,
      resolve,
    });
  });
}

export function AppDialogHost() {
  const [queue, setQueue] = useState<ActiveDialogRequest[]>([]);
  const [draft, setDraft] = useState("");
  const inputRef = useRef<HTMLInputElement | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);

  const current = queue[0] ?? null;

  useEffect(() => {
    const handler: DialogListener = (req) => {
      setQueue((prev) => [...prev, req]);
    };
    activeListener = handler;
    return () => {
      if (activeListener === handler) activeListener = null;
    };
  }, []);

  useEffect(() => {
    if (!current) return;
    if (current.kind === "prompt") {
      setDraft(current.defaultValue);
      window.setTimeout(() => {
        const el = current.multiline ? textareaRef.current : inputRef.current;
        if (el) {
          el.focus();
          el.select();
        }
      }, 20);
    }
  }, [current]);

  const dismissCurrent = () => {
    if (!current) return;
    setQueue((prev) => prev.slice(1));
    if (current.kind === "confirm") current.resolve(false);
    else current.resolve(null);
  };

  const acceptCurrent = () => {
    if (!current) return;
    setQueue((prev) => prev.slice(1));
    if (current.kind === "confirm") current.resolve(true);
    else current.resolve(draft);
  };

  useEffect(() => {
    if (!current) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        dismissCurrent();
      } else if (
        e.key === "Enter" &&
        (current.kind === "confirm" || (!current.multiline && !e.isComposing))
      ) {
        if (current.kind === "prompt") {
          e.preventDefault();
          acceptCurrent();
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  });

  if (!current) return null;

  const isDanger = current.kind === "confirm" && current.tone === "danger";

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={current.title}
      className="fixed inset-0 z-[70] flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
      onClick={dismissCurrent}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="luminous-glass animate-bloom w-full max-w-sm rounded-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] p-5 shadow-2xl"
      >
        <div className="flex items-start justify-between gap-2">
          <div className="flex min-w-0 items-center gap-2.5">
            <span
              className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-xl ${
                isDanger
                  ? "bg-[var(--danger-soft)] text-[var(--danger)]"
                  : "bg-[var(--accent-soft)] text-[var(--accent)]"
              }`}
            >
              {isDanger ? <AlertTriangle className="h-4 w-4" /> : <HelpCircle className="h-4 w-4" />}
            </span>
            <h3 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
              {current.title}
            </h3>
          </div>
          <button
            type="button"
            onClick={dismissCurrent}
            aria-label="关闭"
            className="shrink-0 rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {current.message && (
          <p className="mt-3 break-words whitespace-pre-wrap text-xs leading-relaxed text-[var(--fg-secondary)]">
            {current.message}
          </p>
        )}

        {current.kind === "prompt" && (
          <div className="mt-3">
            {current.multiline ? (
              <textarea
                ref={textareaRef}
                rows={4}
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                placeholder={current.placeholder}
                className="w-full resize-y rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
              />
            ) : (
              <input
                ref={inputRef}
                type="text"
                value={draft}
                onChange={(e) => setDraft(e.target.value)}
                placeholder={current.placeholder}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
              />
            )}
          </div>
        )}

        <div className="mt-4 flex items-center justify-end gap-2">
          <button
            type="button"
            onClick={dismissCurrent}
            className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-1.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
          >
            {current.cancelLabel}
          </button>
          <button
            type="button"
            onClick={acceptCurrent}
            className={`rounded-xl px-3.5 py-1.5 text-xs font-semibold text-white transition hover:brightness-110 ${
              isDanger ? "bg-[var(--danger)]" : "bg-[var(--accent)] hover:bg-[var(--accent-hover)]"
            }`}
          >
            {current.confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}
