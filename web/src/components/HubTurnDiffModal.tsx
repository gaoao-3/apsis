import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  AtSign,
  Check,
  ChevronDown,
  Columns2,
  Copy,
  FileCode2,
  Loader2,
  RefreshCw,
  Rows3,
  Undo2,
  WrapText,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { copyTextToClipboard } from "../lib/format";
import { stripWorkspacePathPrefix } from "../lib/lineDiff";
import type { HubTurnDiffFile } from "../types/api";
import { DiffCodeViewport, type DiffInlineLine } from "./DiffCodeViewport";

export interface TurnDiffFallbackFile {
  path: string;
  fileName: string;
  parentDir: string;
  action: "edit" | "create" | "delete";
  additions: number;
  deletions: number;
  stepIndex?: number | null;
  diffLines: DiffInlineLine[];
}

interface NormalizedDiffFile {
  path: string;
  displayPath: string;
  fileName: string;
  parentDir: string;
  action: "edit" | "create" | "delete";
  additions: number;
  deletions: number;
  originalContents: string | null;
  modifiedContents: string | null;
  inlineLines: DiffInlineLine[];
  stepIndex: number | null;
  source: "hub" | "inline";
}

interface HubTurnDiffModalProps {
  api: ApsisApiClient;
  threadId: string;
  workspaceCwd?: string | null;
  isHubThread: boolean;
  stepIndex: number | null;
  fallbackFiles: TurnDiffFallbackFile[];
  initialFocusPath?: string | null;
  onInsertReference?: (refText: string) => void;
  onDiscarded?: () => Promise<void> | void;
  onShowToast?: (msg: string) => void;
  onClose: () => void;
}

function splitFilePath(rawPath: string): { fileName: string; parentDir: string } {
  const clean = rawPath.replace(/\\/g, "/");
  const idx = clean.lastIndexOf("/");
  if (idx < 0) return { fileName: clean, parentDir: "" };
  return {
    fileName: clean.slice(idx + 1) || clean,
    parentDir: idx > 0 ? clean.slice(0, idx) : "",
  };
}

function pathsMatch(a: string, b: string): boolean {
  const na = a.replace(/\\/g, "/").replace(/^\/+/, "");
  const nb = b.replace(/\\/g, "/").replace(/^\/+/, "");
  if (na === nb) return true;
  if (na.endsWith(`/${nb}`) || nb.endsWith(`/${na}`)) return true;
  return false;
}

function inferActionFromContents(orig: string | null, mod: string | null): "edit" | "create" | "delete" {
  if ((orig === null || orig === "") && mod !== null && mod !== "") return "create";
  if ((mod === null || mod === "") && orig !== null && orig !== "") return "delete";
  return "edit";
}

function normalizeHubFiles(
  hubFiles: HubTurnDiffFile[],
  fallbackFiles: TurnDiffFallbackFile[],
  workspaceCwd?: string | null,
): NormalizedDiffFile[] {
  return hubFiles.map((hf) => {
    const displayPath = stripWorkspacePathPrefix(hf.path, workspaceCwd);
    const { fileName, parentDir } = splitFilePath(displayPath);
    const fb = fallbackFiles.find((f) => pathsMatch(f.path, hf.path));
    return {
      path: hf.path,
      displayPath,
      fileName,
      parentDir,
      action: fb?.action ?? inferActionFromContents(hf.originalContents, hf.modifiedContents),
      additions: hf.additions,
      deletions: hf.deletions,
      originalContents: hf.originalContents,
      modifiedContents: hf.modifiedContents,
      inlineLines: fb?.diffLines ?? [],
      stepIndex: fb?.stepIndex ?? null,
      source: "hub",
    };
  });
}

function normalizeFallbackFiles(
  fallbackFiles: TurnDiffFallbackFile[],
  workspaceCwd?: string | null,
): NormalizedDiffFile[] {
  return fallbackFiles.map((f) => {
    const displayPath = stripWorkspacePathPrefix(f.path, workspaceCwd);
    const { fileName, parentDir } = splitFilePath(displayPath);
    return {
      path: f.path,
      displayPath,
      fileName,
      parentDir,
      action: f.action,
      additions: f.additions,
      deletions: f.deletions,
      originalContents: null,
      modifiedContents: null,
      inlineLines: f.diffLines,
      stepIndex: f.stepIndex ?? null,
      source: "inline",
    };
  });
}

export function HubTurnDiffModal({
  api,
  threadId,
  workspaceCwd,
  isHubThread,
  stepIndex,
  fallbackFiles,
  initialFocusPath,
  onInsertReference,
  onDiscarded,
  onShowToast,
  onClose,
}: HubTurnDiffModalProps) {
  const [files, setFiles] = useState<NormalizedDiffFile[]>(() =>
    normalizeFallbackFiles(fallbackFiles, workspaceCwd),
  );
  const [sourceKind, setSourceKind] = useState<"hub" | "inline">("inline");
  const [loading, setLoading] = useState<boolean>(Boolean(isHubThread && stepIndex !== null));
  const [notice, setNotice] = useState<string | null>(null);
  const [selectedPath, setSelectedPath] = useState<string | null>(null);
  const [mobileListOpen, setMobileListOpen] = useState(false);
  const [diffMode, setDiffMode] = useState<"unified" | "split">(() =>
    typeof window !== "undefined" && window.innerWidth >= 1024 ? "split" : "unified",
  );
  const [wrapLines, setWrapLines] = useState(false);
  const [copiedPath, setCopiedPath] = useState(false);
  const [confirmDiscardTarget, setConfirmDiscardTarget] = useState<"single" | "all" | null>(null);
  const [discarding, setDiscarding] = useState(false);
  const [enrichedInlineByPath, setEnrichedInlineByPath] = useState<Record<string, DiffInlineLine[]>>({});
  const [enrichingPath, setEnrichingPath] = useState<string | null>(null);

  const reqSeqRef = useRef(0);
  const activeSidebarItemRef = useRef<HTMLButtonElement | null>(null);

  const loadTurnDiff = useCallback(async () => {
    const seq = ++reqSeqRef.current;
    if (!isHubThread || stepIndex === null) {
      setFiles(normalizeFallbackFiles(fallbackFiles, workspaceCwd));
      setSourceKind("inline");
      setLoading(false);
      setNotice(null);
      return;
    }

    setLoading(true);
    setNotice(null);
    try {
      const res = await api.getHubTurnDiff(threadId, stepIndex, false);
      if (seq !== reqSeqRef.current) return;
      if (Array.isArray(res.files) && res.files.length > 0) {
        setFiles(normalizeHubFiles(res.files, fallbackFiles, workspaceCwd));
        setSourceKind("hub");
      } else {
        setFiles(normalizeFallbackFiles(fallbackFiles, workspaceCwd));
        setSourceKind("inline");
        if (fallbackFiles.length > 0) {
          setNotice("Hub 未返回本轮原始全文快照，已自动降级展示工具调用内联 Diff");
        }
      }
    } catch (err) {
      if (seq !== reqSeqRef.current) return;
      setFiles(normalizeFallbackFiles(fallbackFiles, workspaceCwd));
      setSourceKind("inline");
      const msg = err instanceof Error ? err.message : "加载 Hub Turn Diff 失败";
      setNotice(`${msg}，已降级展示工具记录快照`);
    } finally {
      if (seq === reqSeqRef.current) setLoading(false);
    }
  }, [api, threadId, isHubThread, stepIndex, fallbackFiles, workspaceCwd]);

  useEffect(() => {
    void loadTurnDiff();
  }, [loadTurnDiff]);

  useEffect(() => {
    if (files.length === 0) {
      setSelectedPath(null);
      return;
    }
    setSelectedPath((prev) => {
      if (prev && files.some((f) => f.path === prev)) return prev;
      if (initialFocusPath) {
        const hit = files.find((f) => pathsMatch(f.path, initialFocusPath));
        if (hit) return hit.path;
      }
      return files[0].path;
    });
  }, [files, initialFocusPath]);

  // Auto-scroll active sidebar item into view when selected file changes
  useEffect(() => {
    if (activeSidebarItemRef.current) {
      activeSidebarItemRef.current.scrollIntoView({ block: "nearest" });
    }
  }, [selectedPath, files.length]);

  const activeFile = useMemo(
    () => files.find((f) => f.path === selectedPath) ?? files[0] ?? null,
    [files, selectedPath],
  );

  // Lazy enrich via Hub code-action-diff if fallback file has stepIndex but no inline lines or raw contents
  useEffect(() => {
    if (!activeFile || !isHubThread) return;
    const hasRaw = typeof activeFile.originalContents === "string" || typeof activeFile.modifiedContents === "string";
    if (hasRaw || activeFile.inlineLines.length > 0) return;
    if (activeFile.stepIndex === null || enrichedInlineByPath[activeFile.path]) return;

    let alive = true;
    setEnrichingPath(activeFile.path);
    api
      .getHubCodeActionDiff(threadId, activeFile.stepIndex)
      .then((res) => {
        if (!alive) return;
        if (Array.isArray(res.lines) && res.lines.length > 0) {
          setEnrichedInlineByPath((prev) => ({ ...prev, [activeFile.path]: res.lines }));
        }
      })
      .catch(() => {
        // optional enrichment; ignore failure
      })
      .finally(() => {
        if (alive) setEnrichingPath((cur) => (cur === activeFile.path ? null : cur));
      });
    return () => {
      alive = false;
    };
  }, [activeFile, api, isHubThread, threadId, enrichedInlineByPath]);

  useEffect(() => {
    setConfirmDiscardTarget(null);
  }, [selectedPath]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !discarding) {
        if (confirmDiscardTarget) {
          setConfirmDiscardTarget(null);
        } else {
          onClose();
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [confirmDiscardTarget, discarding, onClose]);

  const totalAdditions = useMemo(() => files.reduce((acc, f) => acc + f.additions, 0), [files]);
  const totalDeletions = useMemo(() => files.reduce((acc, f) => acc + f.deletions, 0), [files]);

  async function handleCopyPath() {
    if (!activeFile) return;
    const ok = await copyTextToClipboard(activeFile.displayPath);
    if (ok) {
      setCopiedPath(true);
      onShowToast?.("已复制文件路径");
      window.setTimeout(() => setCopiedPath(false), 1400);
    }
  }

  async function handleDiscard(paths: string[]) {
    if (discarding || paths.length === 0) return;
    setDiscarding(true);
    try {
      await api.discardHubFileChanges(threadId, paths);
      onShowToast?.(
        paths.length === 1
          ? `已放弃 ${splitFilePath(paths[0]).fileName} 的更改`
          : `已放弃 ${paths.length} 个文件的更改`,
      );
      setConfirmDiscardTarget(null);
      setFiles((prev) => prev.filter((f) => !paths.some((p) => pathsMatch(f.path, p))));
      await onDiscarded?.();
      if (isHubThread && stepIndex !== null) {
        void loadTurnDiff();
      }
    } catch (err) {
      onShowToast?.(err instanceof Error ? err.message : "放弃文件修改失败");
    } finally {
      setDiscarding(false);
    }
  }

  const activeInlineLines = activeFile
    ? activeFile.inlineLines.length > 0
      ? activeFile.inlineLines
      : enrichedInlineByPath[activeFile.path] ?? []
    : [];

  const renderViewControls = () => (
    <div className="flex shrink-0 items-center gap-1.5">
      <div className="inline-flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5 text-[11px]">
        <button
          type="button"
          onClick={() => setDiffMode("unified")}
          className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium transition ${
            diffMode === "unified"
              ? "bg-[var(--accent-soft)] text-[var(--accent)]"
              : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          }`}
        >
          <Rows3 className="h-3 w-3" />
          <span>Unified</span>
        </button>
        <button
          type="button"
          onClick={() => setDiffMode("split")}
          className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium transition ${
            diffMode === "split"
              ? "bg-[var(--accent-soft)] text-[var(--accent)]"
              : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          }`}
        >
          <Columns2 className="h-3 w-3" />
          <span>Split</span>
        </button>
      </div>

      <button
        type="button"
        onClick={() => setWrapLines((v) => !v)}
        title={wrapLines ? "关闭自动换行" : "开启自动换行"}
        className={`rounded-xl border p-1.5 transition ${
          wrapLines
            ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
            : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        }`}
      >
        <WrapText className="h-3.5 w-3.5" />
      </button>

      {isHubThread && stepIndex !== null && (
        <button
          type="button"
          disabled={loading}
          onClick={() => void loadTurnDiff()}
          title="重新拉取 Hub Turn Diff"
          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)] disabled:opacity-45"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
        </button>
      )}
    </div>
  );

  const renderActiveFileActions = (compact = false) => {
    if (!activeFile) return null;
    return (
      <div className="flex shrink-0 items-center gap-1.5">
        <button
          type="button"
          onClick={() => void handleCopyPath()}
          title="复制相对路径"
          className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
        >
          {copiedPath ? <Check className="h-3 w-3 text-[var(--success)]" /> : <Copy className="h-3 w-3" />}
          {!compact && <span className="hidden lg:inline">{copiedPath ? "已复制" : "复制路径"}</span>}
        </button>

        {onInsertReference && (
          <button
            type="button"
            onClick={() => {
              onInsertReference(`@${activeFile.displayPath} `);
              onClose();
            }}
            title="引用该文件到输入框"
            className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
          >
            <AtSign className="h-3 w-3" />
            {!compact && <span className="hidden lg:inline">引用文件</span>}
          </button>
        )}

        {isHubThread &&
          (confirmDiscardTarget === "single" ? (
            <div className="inline-flex items-center gap-1 rounded-lg border border-[var(--danger)]/45 bg-[var(--danger-soft)] px-2 py-0.5 text-[11px]">
              <span className="font-medium text-[var(--danger)]">放弃？</span>
              <button
                type="button"
                disabled={discarding}
                onClick={() => void handleDiscard([activeFile.path])}
                className="inline-flex items-center gap-1 rounded bg-[var(--danger)] px-1.5 py-0.5 font-medium text-white disabled:opacity-50"
              >
                {discarding && <Loader2 className="h-2.5 w-2.5 animate-spin" />}
                确认
              </button>
              <button
                type="button"
                disabled={discarding}
                onClick={() => setConfirmDiscardTarget(null)}
                className="rounded px-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
              >
                取消
              </button>
            </div>
          ) : (
            <button
              type="button"
              onClick={() => setConfirmDiscardTarget("single")}
              title="通过 Hub 撤销此文件的未提交更改"
              className="inline-flex items-center gap-1 rounded-lg border border-[var(--danger)]/35 bg-[var(--danger-soft)]/70 px-2 py-1 text-[11px] font-medium text-[var(--danger)] transition hover:bg-[var(--danger-soft)]"
            >
              <Undo2 className="h-3 w-3" />
              <span>放弃</span>
            </button>
          ))}
      </div>
    );
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="本轮代码变更审阅 (Turn Diff)"
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-xs sm:items-center sm:p-4"
      onClick={() => !discarding && onClose()}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="luminous-glass animate-bloom safe-bottom flex h-[92dvh] w-full max-w-6xl flex-col overflow-hidden rounded-t-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] shadow-2xl sm:h-[88dvh] sm:rounded-3xl"
      >
        {/* Top Bar: strictly single-row header with close button always pinned top-right */}
        <header className="flex shrink-0 flex-nowrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3.5 py-2.5 sm:px-4 sm:py-3">
          <div className="flex min-w-0 flex-1 items-center gap-1.5 sm:gap-2">
            <FileCode2 className="h-4 w-4 shrink-0 text-[var(--accent)]" />
            <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
              代码变更审阅
            </h2>
            <span className="shrink-0 rounded-full bg-[var(--bg-card-alt)] px-2 py-0.5 font-mono-tabular text-[11px] text-[var(--fg-secondary)]">
              {files.length} 文件
            </span>
            <span className="shrink-0 font-mono-tabular text-[11px] font-medium text-[var(--success)]">
              +{totalAdditions}
            </span>
            <span className="shrink-0 font-mono-tabular text-[11px] font-medium text-[var(--danger)]">
              -{totalDeletions}
            </span>
            <span className="hidden shrink-0 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10px] font-medium text-[var(--accent)] lg:inline-flex">
              {sourceKind === "hub" ? "Hub Turn Diff" : "内联变更快照"}
            </span>
          </div>

          <div className="flex shrink-0 items-center gap-1.5">
            <div className="hidden sm:flex">{renderViewControls()}</div>
            <button
              type="button"
              disabled={discarding}
              onClick={onClose}
              title="关闭 (Esc)"
              className="rounded-xl p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)] disabled:opacity-40"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </header>

        {notice && (
          <div className="flex shrink-0 items-center gap-2 border-b border-[var(--border-subtle)] bg-[var(--warning-soft)] px-4 py-1.5 text-[11px] text-[var(--warning)]">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
            <span className="min-w-0 truncate">{notice}</span>
          </div>
        )}

        {/* Mobile Unified Control + File Selector Strip (eliminates double path bar & header wrap) */}
        <div className="shrink-0 space-y-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/60 px-3 py-2 md:hidden">
          <div className="flex items-center justify-between gap-2 sm:hidden">
            {renderViewControls()}
            {renderActiveFileActions(true)}
          </div>
          {files.length > 0 && (
            <div>
              <button
                type="button"
                onClick={() => setMobileListOpen((v) => !v)}
                className="flex w-full items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2.5 py-1.5 text-left text-xs"
              >
                <div className="min-w-0 flex-1">
                  <div className="truncate font-medium text-[var(--fg-primary)]">
                    {activeFile?.fileName ?? "选择文件"}
                  </div>
                  {activeFile?.parentDir && (
                    <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                      {activeFile.parentDir}
                    </div>
                  )}
                </div>
                {activeFile && (
                  <span className="shrink-0 font-mono-tabular text-[11px]">
                    <span className="text-[var(--success)]">+{activeFile.additions}</span>{" "}
                    <span className="text-[var(--danger)]">-{activeFile.deletions}</span>
                  </span>
                )}
                <ChevronDown
                  className={`h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)] transition ${mobileListOpen ? "rotate-180" : ""}`}
                />
              </button>
              {mobileListOpen && (
                <div className="mt-1.5 max-h-48 space-y-1 overflow-y-auto rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] p-1.5">
                  {files.map((f) => {
                    const active = activeFile?.path === f.path;
                    return (
                      <button
                        key={f.path}
                        type="button"
                        onClick={() => {
                          setSelectedPath(f.path);
                          setMobileListOpen(false);
                        }}
                        className={`flex w-full items-center gap-2 rounded-lg px-2.5 py-1.5 text-left text-xs transition ${
                          active
                            ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)]"
                        }`}
                      >
                        <div className="min-w-0 flex-1">
                          <div className="truncate font-medium">{f.fileName}</div>
                          {f.parentDir && (
                            <div className="truncate font-mono-tabular text-[10px] opacity-75">
                              {f.parentDir}
                            </div>
                          )}
                        </div>
                        <span className="shrink-0 font-mono-tabular text-[10.5px] text-[var(--success)]">
                          +{f.additions}
                        </span>
                        <span className="shrink-0 font-mono-tabular text-[10.5px] text-[var(--danger)]">
                          -{f.deletions}
                        </span>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          )}
        </div>

        {/* Master-Detail Body */}
        <div className="flex min-h-0 flex-1 overflow-hidden">
          {/* Desktop Sidebar */}
          <aside className="hidden w-64 shrink-0 flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-card)]/45 md:flex lg:w-72">
            <div className="min-h-0 flex-1 space-y-1 overflow-y-auto p-2">
              {files.map((f) => {
                const active = activeFile?.path === f.path;
                const badge =
                  f.action === "create"
                    ? { label: "A", cls: "bg-[var(--success-soft)] text-[var(--success)]" }
                    : f.action === "delete"
                      ? { label: "D", cls: "bg-[var(--danger-soft)] text-[var(--danger)]" }
                      : { label: "M", cls: "bg-[var(--accent-soft)] text-[var(--accent)]" };
                return (
                  <button
                    key={f.path}
                    ref={active ? activeSidebarItemRef : undefined}
                    type="button"
                    onClick={() => setSelectedPath(f.path)}
                    title={f.displayPath}
                    className={`flex w-full items-start gap-2 rounded-xl border px-2.5 py-2 text-left transition ${
                      active
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                        : "border-transparent hover:bg-[var(--bg-card-alt)]"
                    }`}
                  >
                    <span
                      className={`mt-0.5 inline-flex h-4 w-4 shrink-0 items-center justify-center rounded text-[10px] font-bold ${badge.cls}`}
                    >
                      {badge.label}
                    </span>
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-xs font-medium text-[var(--fg-primary)]">
                        {f.fileName}
                      </div>
                      {f.parentDir && (
                        <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                          {f.parentDir}
                        </div>
                      )}
                      <div className="mt-0.5 flex items-center gap-2 font-mono-tabular text-[10.5px]">
                        <span className="text-[var(--success)]">+{f.additions}</span>
                        <span className="text-[var(--danger)]">-{f.deletions}</span>
                      </div>
                    </div>
                  </button>
                );
              })}
              {!loading && files.length === 0 && (
                <div className="p-4 text-center text-xs text-[var(--fg-muted)]">
                  本轮没有剩余文件变更
                </div>
              )}
            </div>

            {isHubThread && files.length > 1 && (
              <div className="shrink-0 border-t border-[var(--border-subtle)] p-2.5">
                {confirmDiscardTarget === "all" ? (
                  <div className="space-y-1.5 rounded-xl border border-[var(--danger)]/40 bg-[var(--danger-soft)] p-2 text-[11px]">
                    <div className="font-medium text-[var(--danger)]">
                      确认放弃全部 {files.length} 个文件的更改？
                    </div>
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        disabled={discarding}
                        onClick={() => void handleDiscard(files.map((f) => f.path))}
                        className="inline-flex flex-1 items-center justify-center gap-1 rounded-lg bg-[var(--danger)] px-2 py-1 font-medium text-white disabled:opacity-50"
                      >
                        {discarding && <Loader2 className="h-3 w-3 animate-spin" />}
                        确认放弃
                      </button>
                      <button
                        type="button"
                        disabled={discarding}
                        onClick={() => setConfirmDiscardTarget(null)}
                        className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2 py-1 text-[var(--fg-secondary)]"
                      >
                        取消
                      </button>
                    </div>
                  </div>
                ) : (
                  <button
                    type="button"
                    onClick={() => setConfirmDiscardTarget("all")}
                    className="inline-flex w-full items-center justify-center gap-1.5 rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)]/70 px-3 py-1.5 text-xs font-medium text-[var(--danger)] transition hover:bg-[var(--danger-soft)]"
                  >
                    <Undo2 className="h-3.5 w-3.5" />
                    放弃本轮全部更改
                  </button>
                )}
              </div>
            )}
          </aside>

          {/* Right Diff Viewport */}
          <div className="flex min-w-0 flex-1 flex-col overflow-hidden">
            {loading && files.length === 0 ? (
              <div className="flex flex-1 items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
                <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
                正在从 Hub 加载本轮 Diff…
              </div>
            ) : !activeFile ? (
              <div className="flex flex-1 items-center justify-center p-6 text-xs text-[var(--fg-muted)]">
                暂无可审阅的文件变更
              </div>
            ) : (
              <>
                {/* Desktop Single-Row Active File Strip (hidden on <sm where mobile strip handles actions) */}
                <div className="hidden shrink-0 flex-nowrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/60 px-3.5 py-2 text-xs sm:flex">
                  <div className="flex min-w-0 flex-1 items-center gap-2">
                    <span
                      className="truncate font-mono-tabular font-medium text-[var(--fg-primary)]"
                      title={activeFile.path}
                    >
                      {activeFile.displayPath}
                    </span>
                    <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--success)]">
                      +{activeFile.additions}
                    </span>
                    <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--danger)]">
                      -{activeFile.deletions}
                    </span>
                  </div>
                  {renderActiveFileActions(false)}
                </div>

                {/* Diff Content */}
                <div className="min-h-0 flex-1 overflow-hidden">
                  {enrichingPath === activeFile.path ? (
                    <div className="flex h-full items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
                      <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
                      正在拉取该步详细 Diff…
                    </div>
                  ) : (
                    <DiffCodeViewport
                      originalContents={activeFile.originalContents}
                      modifiedContents={activeFile.modifiedContents}
                      inlineLines={activeInlineLines}
                      mode={diffMode}
                      wrapLines={wrapLines}
                      emptyMessage={
                        loading
                          ? "正在拉取完整对比内容…"
                          : "该文件没有可显示的文本行差异（可能是二进制文件或无内容变更）"
                      }
                    />
                  )}
                </div>
              </>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
