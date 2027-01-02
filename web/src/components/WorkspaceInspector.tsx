import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import hljs from "highlight.js/lib/common";
import {
  Code2,
  Download,
  ExternalLink,
  Eye,
  FileCode2,
  FilePlus,
  FileText,
  Film,
  Folder,
  FolderPlus,
  GitBranch,
  Globe,
  Image as ImageIcon,
  Layers,
  Loader2,
  Maximize2,
  Monitor,
  Music,
  Pencil,
  Quote,
  RefreshCw,
  RotateCcw,
  Save,
  Search,
  ShieldCheck,
  Smartphone,
  Terminal as TerminalIcon,
  Trash2,
  X,
  ZoomIn,
  ZoomOut,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { appConfirm } from "./AppDialog";
import {
  injectApsisArtifactBridge,
  loadArtifactPersistedState,
  saveArtifactPersistedStateKey,
  type ArtifactBridgeMessage,
} from "../lib/artifactBridge";
import { copyTextToClipboard, formatBytes } from "../lib/format";
import { escapeHtmlBasic, resolveWorkspaceRelativePath } from "../lib/markdownHelpers";
import { buildRemotePreviewProxyUrl, parseLocalhostUrl } from "../lib/previewUrl";
import type {
  ArtifactDetail,
  ArtifactSummary,
  CodeSearchMatch,
  DiscoveredLocalServer,
  FileEntry,
  FilePreview,
} from "../types/api";
import { GitInspectorTab } from "./GitInspectorTab";
import { MarkdownRenderer } from "./MarkdownRenderer";
import type { TerminalChunkEvent, TerminalStateEvent } from "./TerminalPane";

const TerminalPane = lazy(() =>
  import("./TerminalPane").then((m) => ({ default: m.TerminalPane })),
);

export type InspectorTab = "files" | "git" | "terminal" | "artifacts" | "preview";

export interface WorkspaceChangedEvent {
  readonly threadId: string;
  readonly cwd: string;
  readonly paths: readonly string[];
  readonly gitChanged: boolean;
  readonly overflow: boolean;
  readonly at: string;
}

export interface ArtifactUpdatedEvent {
  readonly artifactId: string | null;
  readonly action: string;
  readonly threadId: string | null;
  readonly workspaceCwd: string | null;
}

const INSPECTOR_WIDTH_KEY = "apsis.web.inspector.width.v1";

function loadSavedInspectorWidth(): number {
  if (typeof window === "undefined") return 460;
  try {
    const raw = Number(window.localStorage.getItem(INSPECTOR_WIDTH_KEY));
    if (Number.isFinite(raw) && raw >= 340 && raw <= 820) return Math.round(raw);
  } catch {
    // ignore
  }
  return 460;
}

interface WorkspaceInspectorProps {
  api: ApsisApiClient;
  hostLabel?: string;
  threadId: string;
  workspaceCwd: string;
  theme: "dark" | "light";
  activeTab: InspectorTab;
  selectedArtifactId: string | null;
  previewTargetUrl?: string | null;
  onChangeTab: (tab: InspectorTab) => void;
  onSelectArtifact: (id: string | null) => void;
  onChangePreviewUrl?: (url: string | null) => void;
  onInsertReference: (refText: string) => void;
  onSendArtifactAction?: (text: string) => void | Promise<void>;
  onShowToast?: (msg: string) => void;
  onClose: () => void;
  subscribeTerminalOutput: (cb: (ev: TerminalChunkEvent) => void) => () => void;
  subscribeTerminalState: (cb: (ev: TerminalStateEvent) => void) => () => void;
  subscribeWorkspaceChanged?: (cb: (ev: WorkspaceChangedEvent) => void) => () => void;
  subscribeArtifactUpdated?: (cb: (ev: ArtifactUpdatedEvent) => void) => () => void;
}

export function WorkspaceInspector({
  api,
  hostLabel,
  threadId,
  workspaceCwd,
  theme,
  activeTab,
  selectedArtifactId,
  previewTargetUrl,
  onChangeTab,
  onSelectArtifact,
  onChangePreviewUrl,
  onInsertReference,
  onSendArtifactAction,
  onShowToast,
  onClose,
  subscribeTerminalOutput,
  subscribeTerminalState,
  subscribeWorkspaceChanged,
  subscribeArtifactUpdated,
}: WorkspaceInspectorProps) {
  const [widthPx, setWidthPx] = useState<number>(() => loadSavedInspectorWidth());
  const widthRef = useRef(widthPx);
  widthRef.current = widthPx;
  const [isDesktop, setIsDesktop] = useState(() =>
    typeof window !== "undefined" ? window.innerWidth >= 1024 : true,
  );
  const [mountedTabs, setMountedTabs] = useState<Set<InspectorTab>>(() => new Set([activeTab]));

  useEffect(() => {
    setMountedTabs((prev) => {
      if (prev.has(activeTab)) return prev;
      const next = new Set(prev);
      next.add(activeTab);
      return next;
    });
  }, [activeTab]);

  // Global Cmd/Ctrl+P quick-file-open shortcut when inspector is open
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && !e.shiftKey && !e.altKey && e.key.toLowerCase() === "p") {
        e.preventDefault();
        onChangeTab("files");
        window.setTimeout(() => {
          const el = document.querySelector<HTMLInputElement>("[data-apsis-files-search]");
          el?.focus();
          el?.select();
        }, 30);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [onChangeTab]);

  useEffect(() => {
    const mq = window.matchMedia("(min-width: 1024px)");
    const sync = () => setIsDesktop(mq.matches);
    sync();
    mq.addEventListener("change", sync);
    return () => mq.removeEventListener("change", sync);
  }, []);

  function startResize(e: React.MouseEvent) {
    e.preventDefault();
    const startX = e.clientX;
    const startW = widthRef.current;
    const onMove = (mv: MouseEvent) => {
      const next = Math.max(340, Math.min(820, startW + (startX - mv.clientX)));
      setWidthPx(next);
    };
    const onUp = () => {
      window.removeEventListener("mousemove", onMove);
      window.removeEventListener("mouseup", onUp);
      try {
        window.localStorage.setItem(INSPECTOR_WIDTH_KEY, String(widthRef.current));
      } catch {
        // ignore
      }
    };
    window.addEventListener("mousemove", onMove);
    window.addEventListener("mouseup", onUp);
  }

  return (
    <>
      {!isDesktop && (
        <div
          className="fixed inset-0 z-40 bg-black/50 backdrop-blur-xs lg:hidden"
          onClick={onClose}
        />
      )}
      <aside
        style={isDesktop ? { width: widthPx } : undefined}
        className={
          isDesktop
            ? "relative flex h-full shrink-0 flex-col border-l border-[var(--border-subtle)] bg-[var(--bg-shell)]"
            : "animate-slide-in-right safe-top safe-bottom fixed inset-y-0 right-0 z-50 flex h-dvh w-full max-w-[540px] flex-col border-l border-[var(--border-subtle)] bg-[var(--bg-shell)] shadow-2xl"
        }
      >
        {isDesktop && (
          <div
            onMouseDown={startResize}
            title="拖拽调整宽度"
            className="absolute top-0 bottom-0 -left-1 z-30 w-2 cursor-col-resize transition hover:bg-[var(--accent)]/40"
          />
        )}

      <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-2.5 py-2">
        <div className="flex items-center gap-1 overflow-x-auto [scrollbar-width:none]">
          {(
            [
              ["files", "文件", FileCode2],
              ["git", "Git", GitBranch],
              ["terminal", "终端", TerminalIcon],
              ["artifacts", "产物", Layers],
              ["preview", "预览", Globe],
            ] as const
          ).map(([id, label, Icon]) => (
            <button
              key={id}
              type="button"
              onClick={() => onChangeTab(id)}
              className={`inline-flex shrink-0 items-center gap-1.5 rounded-xl px-2.5 py-1.5 text-xs font-medium transition ${
                activeTab === id
                  ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                  : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              }`}
            >
              <Icon className="h-3.5 w-3.5" />
              {label}
            </button>
          ))}
        </div>

        <button
          type="button"
          onClick={onClose}
          title="收起检查器"
          className="rounded-lg p-1.5 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      <div className="min-h-0 flex-1 overflow-hidden">
        {mountedTabs.has("files") && (
          <div className={activeTab === "files" ? "h-full" : "hidden"}>
            <FilesInspectorTab
              api={api}
              threadId={threadId}
              onInsertReference={onInsertReference}
              subscribeWorkspaceChanged={subscribeWorkspaceChanged}
            />
          </div>
        )}
        {mountedTabs.has("git") && (
          <div className={activeTab === "git" ? "h-full" : "hidden"}>
            <GitInspectorTab
              api={api}
              threadId={threadId}
              subscribeWorkspaceChanged={subscribeWorkspaceChanged}
            />
          </div>
        )}
        {mountedTabs.has("terminal") && (
          <div className={activeTab === "terminal" ? "h-full" : "hidden"}>
            <Suspense
              fallback={
                <div className="flex h-full items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
                  <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
                  <span>正在加载终端组件…</span>
                </div>
              }
            >
              <TerminalPane
                api={api}
                threadId={threadId}
                theme={theme}
                visible={activeTab === "terminal"}
                subscribeTerminalOutput={subscribeTerminalOutput}
                subscribeTerminalState={subscribeTerminalState}
              />
            </Suspense>
          </div>
        )}
        {mountedTabs.has("artifacts") && (
          <div className={activeTab === "artifacts" ? "h-full" : "hidden"}>
            <ArtifactsInspectorTab
              api={api}
              threadId={threadId}
              workspaceCwd={workspaceCwd}
              theme={theme}
              selectedArtifactId={selectedArtifactId}
              onSelectArtifact={onSelectArtifact}
              onSendArtifactAction={onSendArtifactAction}
              onShowToast={onShowToast}
              subscribeArtifactUpdated={subscribeArtifactUpdated}
            />
          </div>
        )}
        {mountedTabs.has("preview") && (
          <div className={activeTab === "preview" ? "h-full" : "hidden"}>
            <RemotePreviewInspectorTab
              api={api}
              hostLabel={hostLabel}
              targetUrl={previewTargetUrl ?? null}
              onChangeTargetUrl={onChangePreviewUrl}
            />
          </div>
        )}
      </div>
    </aside>
    </>
  );
}

type WorkspaceMediaKind = "image" | "audio" | "video" | "pdf" | "other";

const IMAGE_EXT_MIMES: Readonly<Record<string, string>> = {
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".gif": "image/gif",
  ".svg": "image/svg+xml",
  ".bmp": "image/bmp",
  ".ico": "image/x-icon",
  ".avif": "image/avif",
};

const AUDIO_EXT_MIMES: Readonly<Record<string, string>> = {
  ".mp3": "audio/mpeg",
  ".wav": "audio/wav",
  ".ogg": "audio/ogg",
  ".m4a": "audio/mp4",
  ".flac": "audio/flac",
  ".aac": "audio/aac",
};

const VIDEO_EXT_MIMES: Readonly<Record<string, string>> = {
  ".mp4": "video/mp4",
  ".webm": "video/webm",
  ".mov": "video/quicktime",
};

function fileExtensionLower(fileName: string): string {
  const clean = fileName.trim().toLowerCase();
  const dot = clean.lastIndexOf(".");
  return dot >= 0 ? clean.slice(dot) : "";
}

function classifyWorkspaceMedia(fileName: string): { kind: WorkspaceMediaKind; mime: string } {
  const ext = fileExtensionLower(fileName);
  if (ext in IMAGE_EXT_MIMES) return { kind: "image", mime: IMAGE_EXT_MIMES[ext]! };
  if (ext in AUDIO_EXT_MIMES) return { kind: "audio", mime: AUDIO_EXT_MIMES[ext]! };
  if (ext in VIDEO_EXT_MIMES) return { kind: "video", mime: VIDEO_EXT_MIMES[ext]! };
  if (ext === ".pdf") return { kind: "pdf", mime: "application/pdf" };
  return { kind: "other", mime: "application/octet-stream" };
}

function triggerBlobDownload(blobUrl: string, fileName: string) {
  const a = document.createElement("a");
  a.href = blobUrl;
  a.download = fileName || "download";
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
}

function WorkspaceBinaryMediaPreview({
  api,
  threadId,
  preview,
  media,
}: {
  api: ApsisApiClient;
  threadId: string;
  preview: FilePreview;
  media: { kind: WorkspaceMediaKind; mime: string };
}) {
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);
  const [downloading, setDownloading] = useState(false);
  const [zoom, setZoom] = useState<number>(1);
  const [naturalDims, setNaturalDims] = useState<{ w: number; h: number } | null>(null);
  const [lightboxOpen, setLightboxOpen] = useState(false);

  const shouldAutoFetch = media.kind !== "other";

  useEffect(() => {
    setZoom(1);
    setNaturalDims(null);
    setLightboxOpen(false);
    setError(null);
    if (!shouldAutoFetch) {
      setBlobUrl(null);
      setLoading(false);
      return;
    }

    const controller = new AbortController();
    let createdUrl: string | null = null;
    setLoading(true);
    setBlobUrl(null);

    void api
      .fetchWorkspaceRawBlob(threadId, preview.relativePath, controller.signal)
      .then(({ blob, contentType }) => {
        if (controller.signal.aborted) return;
        const effectiveType =
          contentType && !contentType.startsWith("application/octet-stream") ? contentType : media.mime;
        const typedBlob = blob.type === effectiveType ? blob : new Blob([blob], { type: effectiveType });
        createdUrl = URL.createObjectURL(typedBlob);
        setBlobUrl(createdUrl);
        setError(null);
      })
      .catch((err) => {
        if (controller.signal.aborted) return;
        setError(err instanceof Error ? err.message : "加载文件预览失败");
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => {
      controller.abort();
      if (createdUrl) {
        URL.revokeObjectURL(createdUrl);
      }
    };
  }, [api, threadId, preview.relativePath, media.mime, shouldAutoFetch, reloadNonce]);

  useEffect(() => {
    if (!lightboxOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setLightboxOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [lightboxOpen]);

  async function handleDownload() {
    if (blobUrl) {
      triggerBlobDownload(blobUrl, preview.name);
      return;
    }
    setDownloading(true);
    setError(null);
    try {
      const { blob } = await api.fetchWorkspaceRawBlob(threadId, preview.relativePath);
      const url = URL.createObjectURL(blob);
      triggerBlobDownload(url, preview.name);
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (err) {
      setError(err instanceof Error ? err.message : "下载文件失败");
    } finally {
      setDownloading(false);
    }
  }

  if (media.kind === "other") {
    return (
      <div className="flex flex-1 flex-col items-center justify-center gap-3 p-6 text-center">
        <div className="flex h-12 w-12 items-center justify-center rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-muted)]">
          <FileText className="h-5 w-5" />
        </div>
        <div className="space-y-1">
          <div className="font-mono-tabular text-xs font-medium text-[var(--fg-primary)]">{preview.name}</div>
          <div className="font-mono-tabular text-[11.5px] text-[var(--fg-muted)]">
            二进制文件 · {formatBytes(preview.sizeBytes)}
          </div>
        </div>
        {error && <div className="text-[11px] text-[var(--danger)]">{error}</div>}
        <button
          type="button"
          disabled={downloading}
          onClick={() => void handleDownload()}
          className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3.5 py-1.5 text-xs font-medium text-[var(--accent)] transition hover:brightness-110 disabled:opacity-50"
        >
          {downloading ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Download className="h-3.5 w-3.5" />}
          {downloading ? "下载中…" : "下载文件"}
        </button>
      </div>
    );
  }

  if (loading) {
    return (
      <div className="flex flex-1 items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
        <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
        <span>正在加载预览…</span>
      </div>
    );
  }

  if (error || !blobUrl) {
    return (
      <div className="flex flex-1 flex-col items-center justify-center gap-2.5 p-6 text-center text-xs">
        <div className="text-[var(--danger)]">{error || "无法加载文件预览"}</div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setReloadNonce((n) => n + 1)}
            className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            重试
          </button>
          <button
            type="button"
            disabled={downloading}
            onClick={() => void handleDownload()}
            className="inline-flex items-center gap-1 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-[var(--accent)]"
          >
            <Download className="h-3.5 w-3.5" />
            下载
          </button>
        </div>
      </div>
    );
  }

  if (media.kind === "image") {
    return (
      <div className="flex min-h-0 flex-1 flex-col">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/60 px-3 py-1.5 text-[11px] text-[var(--fg-muted)]">
          <div className="flex items-center gap-2 font-mono-tabular">
            <span>{formatBytes(preview.sizeBytes)}</span>
            {naturalDims && (
              <>
                <span>·</span>
                <span>
                  {naturalDims.w} × {naturalDims.h}
                </span>
              </>
            )}
          </div>
          <div className="flex items-center gap-1">
            <button
              type="button"
              title="缩小"
              onClick={() => setZoom((z) => Math.max(0.25, Number((z - 0.25).toFixed(2))))}
              className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              <ZoomOut className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              title="重置缩放"
              onClick={() => setZoom(1)}
              className="min-w-[44px] rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-1.5 py-0.5 text-center font-mono-tabular text-[10.5px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              {Math.round(zoom * 100)}%
            </button>
            <button
              type="button"
              title="放大"
              onClick={() => setZoom((z) => Math.min(4, Number((z + 0.25).toFixed(2))))}
              className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              <ZoomIn className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              title="全屏灯箱预览"
              onClick={() => setLightboxOpen(true)}
              className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--accent)]"
            >
              <Maximize2 className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              title="下载图片"
              onClick={() => void handleDownload()}
              className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--accent)]"
            >
              <Download className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>

        <div
          className="flex min-h-0 flex-1 items-center justify-center overflow-auto p-4"
          style={{
            backgroundImage:
              "linear-gradient(45deg, rgba(128,128,128,0.10) 25%, transparent 25%), linear-gradient(-45deg, rgba(128,128,128,0.10) 25%, transparent 25%), linear-gradient(45deg, transparent 75%, rgba(128,128,128,0.10) 75%), linear-gradient(-45deg, transparent 75%, rgba(128,128,128,0.10) 75%)",
            backgroundSize: "16px 16px",
            backgroundPosition: "0 0, 0 8px, 8px -8px, -8px 0px",
          }}
        >
          <img
            src={blobUrl}
            alt={preview.name}
            onClick={() => setLightboxOpen(true)}
            onLoad={(e) => {
              const img = e.currentTarget;
              if (img.naturalWidth > 0 && img.naturalHeight > 0) {
                setNaturalDims({ w: img.naturalWidth, h: img.naturalHeight });
              }
            }}
            style={
              zoom === 1
                ? undefined
                : {
                    width: naturalDims ? `${Math.round(naturalDims.w * zoom)}px` : `${Math.round(zoom * 100)}%`,
                    maxWidth: "none",
                    maxHeight: "none",
                  }
            }
            className={`cursor-zoom-in rounded-xl border border-[var(--border-subtle)] shadow-sm transition-transform ${
              zoom === 1 ? "max-h-full max-w-full object-contain" : "h-auto shrink-0"
            }`}
          />
        </div>

        {lightboxOpen && (
          <div
            className="fixed inset-0 z-[60] flex flex-col bg-black/85 p-4 backdrop-blur-sm"
            onClick={() => setLightboxOpen(false)}
          >
            <div
              className="mx-auto flex w-full max-w-5xl items-center justify-between gap-2 pb-3 text-xs text-white/90"
              onClick={(e) => e.stopPropagation()}
            >
              <div className="min-w-0 truncate font-mono-tabular">
                <span className="font-semibold">{preview.name}</span>
                <span className="ml-2 text-white/60">
                  {formatBytes(preview.sizeBytes)}
                  {naturalDims ? ` · ${naturalDims.w} × ${naturalDims.h}` : ""}
                </span>
              </div>
              <div className="flex shrink-0 items-center gap-1.5">
                <button
                  type="button"
                  onClick={() => setZoom((z) => Math.max(0.25, Number((z - 0.25).toFixed(2))))}
                  className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
                  title="缩小"
                >
                  <ZoomOut className="h-4 w-4" />
                </button>
                <button
                  type="button"
                  onClick={() => setZoom(1)}
                  className="rounded-lg bg-white/10 px-2 py-1 font-mono-tabular text-[11px] text-white hover:bg-white/20"
                  title="重置"
                >
                  <RotateCcw className="inline h-3 w-3 mr-1" />
                  {Math.round(zoom * 100)}%
                </button>
                <button
                  type="button"
                  onClick={() => setZoom((z) => Math.min(4, Number((z + 0.25).toFixed(2))))}
                  className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
                  title="放大"
                >
                  <ZoomIn className="h-4 w-4" />
                </button>
                <button
                  type="button"
                  onClick={() => void handleDownload()}
                  className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
                  title="下载图片"
                >
                  <Download className="h-4 w-4" />
                </button>
                <button
                  type="button"
                  onClick={() => setLightboxOpen(false)}
                  className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
                  title="关闭 (Esc)"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
            </div>
            <div
              className="flex min-h-0 flex-1 items-center justify-center overflow-auto"
              onClick={(e) => e.stopPropagation()}
            >
              <img
                src={blobUrl}
                alt={preview.name}
                style={
                  zoom === 1
                    ? undefined
                    : {
                        width: naturalDims ? `${Math.round(naturalDims.w * zoom)}px` : `${Math.round(zoom * 100)}%`,
                        maxWidth: "none",
                        maxHeight: "none",
                      }
                }
                className={zoom === 1 ? "max-h-full max-w-full rounded-lg object-contain shadow-2xl" : "h-auto rounded-lg shadow-2xl"}
              />
            </div>
          </div>
        )}
      </div>
    );
  }

  if (media.kind === "audio") {
    return (
      <div className="flex flex-1 flex-col items-center justify-center gap-4 p-6">
        <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-[var(--accent-soft)] text-[var(--accent)]">
          <Music className="h-6 w-6" />
        </div>
        <div className="text-center">
          <div className="font-mono-tabular text-xs font-medium text-[var(--fg-primary)]">{preview.name}</div>
          <div className="mt-0.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
            {formatBytes(preview.sizeBytes)}
          </div>
        </div>
        <audio controls src={blobUrl} className="w-full max-w-md" />
        <button
          type="button"
          onClick={() => void handleDownload()}
          className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        >
          <Download className="h-3.5 w-3.5" />
          下载音频
        </button>
      </div>
    );
  }

  if (media.kind === "video") {
    return (
      <div className="flex min-h-0 flex-1 flex-col">
        <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-3 py-1.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
          <span>视频文件 · {formatBytes(preview.sizeBytes)}</span>
          <button
            type="button"
            onClick={() => void handleDownload()}
            className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[var(--fg-secondary)] hover:text-[var(--accent)]"
          >
            <Download className="h-3 w-3" />
            下载
          </button>
        </div>
        <div className="flex min-h-0 flex-1 items-center justify-center bg-black/90 p-3">
          <video controls src={blobUrl} className="max-h-full max-w-full rounded-lg" />
        </div>
      </div>
    );
  }

  // PDF viewer
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-3 py-1.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
        <span>PDF 文档 · {formatBytes(preview.sizeBytes)}</span>
        <button
          type="button"
          onClick={() => void handleDownload()}
          className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[var(--fg-secondary)] hover:text-[var(--accent)]"
        >
          <Download className="h-3 w-3" />
          下载
        </button>
      </div>
      <iframe title={preview.name} src={blobUrl} className="min-h-0 flex-1 w-full border-0 bg-white" />
    </div>
  );
}

const EXT_TO_HLJS_LANG: Readonly<Record<string, string>> = {
  ".ts": "typescript",
  ".tsx": "typescript",
  ".js": "javascript",
  ".jsx": "javascript",
  ".mjs": "javascript",
  ".cjs": "javascript",
  ".json": "json",
  ".css": "css",
  ".scss": "scss",
  ".html": "xml",
  ".xml": "xml",
  ".svg": "xml",
  ".md": "markdown",
  ".mdx": "markdown",
  ".py": "python",
  ".rs": "rust",
  ".go": "go",
  ".kt": "kotlin",
  ".java": "java",
  ".sh": "bash",
  ".bash": "bash",
  ".zsh": "bash",
  ".yml": "yaml",
  ".yaml": "yaml",
  ".toml": "ini",
  ".sql": "sql",
  ".c": "c",
  ".h": "c",
  ".cpp": "cpp",
  ".hpp": "cpp",
};

function highlightFileLines(name: string, content: string): string[] | null {
  if (content.length > 80_000) return null;
  const ext = fileExtensionLower(name);
  const lang = EXT_TO_HLJS_LANG[ext];
  if (!lang || !hljs.getLanguage(lang)) return null;
  try {
    return content.split("\n").map((line) => {
      if (!line) return " ";
      return hljs.highlight(line, { language: lang, ignoreIllegals: true }).value;
    });
  } catch {
    return content.split("\n").map((line) => (line ? escapeHtmlBasic(line) : " "));
  }
}

function FilesInspectorTab({
  api,
  threadId,
  onInsertReference,
  subscribeWorkspaceChanged,
}: {
  api: ApsisApiClient;
  threadId: string;
  onInsertReference: (text: string) => void;
  subscribeWorkspaceChanged?: (cb: (ev: WorkspaceChangedEvent) => void) => () => void;
}) {
  const [relPath, setRelPath] = useState("");
  const relPathRef = useRef("");
  relPathRef.current = relPath;
  const [entries, setEntries] = useState<FileEntry[]>([]);
  const [loadingTree, setLoadingTree] = useState(false);
  const [preview, setPreview] = useState<FilePreview | null>(null);
  const [highlightLine, setHighlightLine] = useState<number | null>(null);
  const [editing, setEditing] = useState(false);
  const [showSvgSource, setShowSvgSource] = useState(false);
  const [showMdPreview, setShowMdPreview] = useState(true);
  const editingRef = useRef(false);
  editingRef.current = editing;
  const [editDraft, setEditDraft] = useState("");
  const [saving, setSaving] = useState(false);

  const [searchMode, setSearchMode] = useState<"files" | "grep">("files");
  const [searchQuery, setSearchQuery] = useState("");
  const [fileSearchResults, setFileSearchResults] = useState<string[] | null>(null);
  const [grepMatches, setGrepMatches] = useState<CodeSearchMatch[] | null>(null);
  const [searching, setSearching] = useState(false);

  const [creatingKind, setCreatingKind] = useState<"file" | "directory" | null>(null);
  const [createName, setCreateName] = useState("");
  const [renamingPath, setRenamingPath] = useState<string | null>(null);
  const [renameDraft, setRenameDraft] = useState("");
  const [notice, setNotice] = useState<string | null>(null);
  const codeContainerRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    setRelPath("");
    setPreview(null);
    setHighlightLine(null);
    setGrepMatches(null);
    setFileSearchResults(null);
    setCreatingKind(null);
    setRenamingPath(null);
    void loadTree("");
  }, [threadId]);

  useEffect(() => {
    if (!subscribeWorkspaceChanged) return;
    let timer: number | null = null;
    const unsub = subscribeWorkspaceChanged((ev) => {
      if (ev.threadId !== threadId || editingRef.current) return;
      if (timer !== null) window.clearTimeout(timer);
      timer = window.setTimeout(() => {
        timer = null;
        void api
          .getFileTree(threadId, relPathRef.current)
          .then((res) => {
            setEntries(res.entries);
          })
          .catch(() => {});
      }, 240);
    });
    return () => {
      unsub();
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [api, threadId, subscribeWorkspaceChanged]);

  // Debounced live file-name quick search
  useEffect(() => {
    if (searchMode !== "files") return;
    const q = searchQuery.trim();
    if (!q) {
      setFileSearchResults(null);
      return;
    }
    let active = true;
    setSearching(true);
    const timer = window.setTimeout(() => {
      api
        .searchFiles(threadId, q)
        .then((res) => {
          if (active) setFileSearchResults(res.files.slice(0, 60));
        })
        .catch(() => {
          if (active) setFileSearchResults([]);
        })
        .finally(() => {
          if (active) setSearching(false);
        });
    }, 140);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [api, threadId, searchMode, searchQuery]);

  // Scroll to highlighted line when opening a file from Grep match
  useEffect(() => {
    if (!preview || !highlightLine || editing) return;
    const timer = window.setTimeout(() => {
      const target = codeContainerRef.current?.querySelector<HTMLElement>(
        `[data-code-line="${highlightLine}"]`,
      );
      target?.scrollIntoView({ behavior: "smooth", block: "center" });
    }, 40);
    return () => window.clearTimeout(timer);
  }, [preview?.relativePath, highlightLine, editing]);

  const highlightedLines = useMemo(() => {
    if (!preview || preview.isBinary || editing) return null;
    return highlightFileLines(preview.name, preview.content ?? "");
  }, [preview, editing]);

  async function loadTree(target: string) {
    setLoadingTree(true);
    try {
      const res = await api.getFileTree(threadId, target);
      setRelPath(res.path);
      setEntries(res.entries);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "读取目录失败");
    } finally {
      setLoadingTree(false);
    }
  }

  async function openFile(path: string, line?: number) {
    setEditing(false);
    setShowSvgSource(false);
    setShowMdPreview(true);
    setHighlightLine(line ?? null);
    setNotice(null);
    try {
      const res = await api.getFileContent(threadId, path);
      setPreview(res);
      setEditDraft(res.content ?? "");
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "读取文件失败");
    }
  }

  async function handleSave() {
    if (!preview) return;
    setSaving(true);
    setNotice(null);
    try {
      const saved = await api.saveFileContent(threadId, {
        path: preview.relativePath,
        content: editDraft,
        expectedSha256: preview.sha256,
      });
      setPreview({ ...preview, content: editDraft, sha256: saved.sha256, sizeBytes: saved.sizeBytes });
      setEditing(false);
      setNotice("已保存到宿主机");
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "保存失败");
    } finally {
      setSaving(false);
    }
  }

  async function handleCreateEntry() {
    if (!creatingKind || !createName.trim()) return;
    const clean = createName.trim().replace(/^\/+/, "");
    const targetPath = relPath ? `${relPath}/${clean}` : clean;
    setNotice(null);
    try {
      await api.createFileEntry(threadId, targetPath, creatingKind, "");
      const createdKind = creatingKind;
      setCreatingKind(null);
      setCreateName("");
      await loadTree(relPath);
      if (createdKind === "file") {
        await openFile(targetPath);
        setEditing(true);
      } else {
        setNotice(`已创建目录 ${targetPath}`);
      }
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "创建失败");
    }
  }

  async function handleRenameSubmit(fromPath: string) {
    const nextPath = renameDraft.trim().replace(/^\/+/, "");
    if (!nextPath || nextPath === fromPath) {
      setRenamingPath(null);
      return;
    }
    setNotice(null);
    try {
      await api.renameFileEntry(threadId, fromPath, nextPath);
      setRenamingPath(null);
      setRenameDraft("");
      await loadTree(relPath);
      if (preview?.relativePath === fromPath) {
        await openFile(nextPath);
      }
      setNotice(`已重命名为 ${nextPath}`);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "重命名失败");
    }
  }

  async function handleDeleteEntry(targetPath: string) {
    if (!(await appConfirm(`确认删除「${targetPath}」？此操作不可撤销。`))) return;
    setNotice(null);
    try {
      await api.deleteFileEntry(threadId, targetPath);
      if (preview?.relativePath === targetPath) {
        setPreview(null);
      }
      await loadTree(relPath);
      setNotice(`已删除 ${targetPath}`);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "删除失败");
    }
  }

  async function runGrep() {
    const q = searchQuery.trim();
    if (!q) {
      setGrepMatches(null);
      return;
    }
    setSearching(true);
    setNotice(null);
    try {
      const res = await api.grepFiles(threadId, q);
      setGrepMatches(res.matches);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "代码搜索失败");
    } finally {
      setSearching(false);
    }
  }

  const previewRelPath = preview?.relativePath ?? "";
  const resolveMarkdownRelativeImage = useCallback(
    async (rawSrc: string, signal: AbortSignal): Promise<Blob | null> => {
      const resolved = resolveWorkspaceRelativePath(previewRelPath, rawSrc);
      if (!resolved) return null;
      const { blob, contentType } = await api.fetchWorkspaceRawBlob(threadId, resolved, signal);
      const fallbackMime = classifyWorkspaceMedia(resolved).mime;
      const effectiveType =
        contentType && !contentType.startsWith("application/octet-stream")
          ? contentType
          : fallbackMime;
      return blob.type === effectiveType ? blob : new Blob([blob], { type: effectiveType });
    },
    [api, threadId, previewRelPath],
  );

  const handleOpenMarkdownRelativeFile = useCallback(
    (rawHref: string) => {
      const resolved = resolveWorkspaceRelativePath(previewRelPath, rawHref);
      if (resolved) void openFile(resolved);
    },
    [previewRelPath, openFile],
  );

  const breadcrumbs = relPath ? relPath.split("/").filter(Boolean) : [];

  return (
    <div className="flex h-full flex-col text-xs">
      <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] px-2.5 py-2">
        <div className="flex shrink-0 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5 text-[10.5px]">
          <button
            type="button"
            onClick={() => {
              setSearchMode("files");
              setGrepMatches(null);
            }}
            className={`rounded-md px-1.5 py-0.5 font-medium ${
              searchMode === "files" ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "text-[var(--fg-muted)]"
            }`}
          >
            文件
          </button>
          <button
            type="button"
            onClick={() => {
              setSearchMode("grep");
              setFileSearchResults(null);
            }}
            className={`rounded-md px-1.5 py-0.5 font-medium ${
              searchMode === "grep" ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "text-[var(--fg-muted)]"
            }`}
          >
            Grep
          </button>
        </div>

        <div className="relative min-w-0 flex-1">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
          <input
            type="text"
            data-apsis-files-search="1"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && searchMode === "grep") void runGrep();
              if (e.key === "Escape") {
                setSearchQuery("");
                setGrepMatches(null);
                setFileSearchResults(null);
              }
            }}
            placeholder={searchMode === "files" ? "按文件名快搜 (⌘P)…" : "全文 Grep 搜索（Enter）…"}
            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pr-7 pl-8 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
          />
          {searchQuery && (
            <button
              type="button"
              onClick={() => {
                setSearchQuery("");
                setGrepMatches(null);
                setFileSearchResults(null);
              }}
              className="absolute top-1/2 right-2 -translate-y-1/2 text-[var(--fg-muted)]"
            >
              <X className="h-3 w-3" />
            </button>
          )}
        </div>
        <button
          type="button"
          onClick={() => void loadTree(relPath)}
          className="shrink-0 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          title="刷新目录"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loadingTree || searching ? "animate-spin" : ""}`} />
        </button>
      </div>

      {notice && !preview && (
        <div className="flex items-center justify-between border-b border-[var(--border-subtle)] bg-[var(--accent-soft)] px-3 py-1 text-[11px] text-[var(--accent)]">
          <span className="truncate">{notice}</span>
          <button type="button" onClick={() => setNotice(null)}>
            ✕
          </button>
        </div>
      )}

      {preview ? (() => {
        const media = classifyWorkspaceMedia(preview.name);
        const extLower = fileExtensionLower(preview.name);
        const isSvgPreview = !preview.isBinary && extLower === ".svg";
        const isMdPreview = !preview.isBinary && (extLower === ".md" || extLower === ".mdx");
        const renderMedia = preview.isBinary || (isSvgPreview && !showSvgSource && !editing);
        const renderMarkdown = isMdPreview && showMdPreview && !editing;
        return (
        <div className="flex min-h-0 flex-1 flex-col">
          <div className="flex flex-wrap items-center justify-between gap-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/70 px-3 py-2">
            <div className="flex min-w-0 items-center gap-1.5">
              <button
                type="button"
                onClick={() => {
                  setPreview(null);
                  setHighlightLine(null);
                }}
                className="shrink-0 rounded-lg bg-[var(--bg-card-alt)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
              >
                返回
              </button>
              <span className="truncate font-mono-tabular font-medium text-[var(--fg-primary)]" title={preview.relativePath}>
                {preview.relativePath}
              </span>
            </div>
            <div className="flex shrink-0 items-center gap-1">
              <button
                type="button"
                onClick={() => onInsertReference(`@${preview.relativePath} `)}
                title="引用文件到输入框"
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--accent)]"
              >
                <Quote className="h-3 w-3" />
                引用
              </button>
              {isMdPreview && !editing && (
                <button
                  type="button"
                  onClick={() => setShowMdPreview((v) => !v)}
                  className={`inline-flex items-center gap-1 rounded-lg border px-2 py-1 text-[11px] transition ${
                    showMdPreview
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  }`}
                >
                  <Eye className="h-3 w-3" />
                  {showMdPreview ? "源码" : "预览"}
                </button>
              )}
              {isSvgPreview && !editing && (
                <button
                  type="button"
                  onClick={() => setShowSvgSource((v) => !v)}
                  className={`rounded-lg border px-2 py-1 text-[11px] transition ${
                    showSvgSource
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  }`}
                >
                  {showSvgSource ? "图像预览" : "源码"}
                </button>
              )}
              {!preview.isBinary && !preview.truncated && (
                editing ? (
                  <button
                    type="button"
                    disabled={saving}
                    onClick={() => void handleSave()}
                    className="inline-flex items-center gap-1 rounded-lg bg-[var(--accent)] px-2.5 py-1 text-[11px] font-medium text-white"
                  >
                    <Save className="h-3 w-3" />
                    {saving ? "保存中" : "保存"}
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => {
                      setShowSvgSource(true);
                      setShowMdPreview(false);
                      setEditing(true);
                    }}
                    className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  >
                    编辑
                  </button>
                )
              )}
              <button
                type="button"
                title="重命名文件"
                onClick={() => {
                  setRenamingPath(preview.relativePath);
                  setRenameDraft(preview.relativePath);
                }}
                className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                <Pencil className="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                title="删除文件"
                onClick={() => void handleDeleteEntry(preview.relativePath)}
                className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          {renamingPath === preview.relativePath && (
            <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)] px-3 py-1.5">
              <input
                type="text"
                autoFocus
                value={renameDraft}
                onChange={(e) => setRenameDraft(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === "Enter") void handleRenameSubmit(preview.relativePath);
                  if (e.key === "Escape") setRenamingPath(null);
                }}
                className="min-w-0 flex-1 rounded-lg border border-[var(--accent-border)] bg-[var(--bg-card)] px-2 py-1 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] outline-none"
              />
              <button
                type="button"
                onClick={() => void handleRenameSubmit(preview.relativePath)}
                className="rounded-lg bg-[var(--accent)] px-2.5 py-1 text-[11px] font-medium text-white"
              >
                确定
              </button>
              <button
                type="button"
                onClick={() => setRenamingPath(null)}
                className="rounded-lg px-2 py-1 text-[11px] text-[var(--fg-muted)]"
              >
                取消
              </button>
            </div>
          )}

          {notice && (
            <div className="bg-[var(--accent-soft)] px-3 py-1 text-[11px] text-[var(--accent)]">{notice}</div>
          )}

          {renderMedia ? (
            <WorkspaceBinaryMediaPreview
              api={api}
              threadId={threadId}
              preview={preview}
              media={media}
            />
          ) : editing ? (
            <textarea
              value={editDraft}
              onChange={(e) => setEditDraft(e.target.value)}
              spellCheck={false}
              className="flex-1 resize-none bg-[var(--bg-code)] p-3 font-mono-tabular text-[12px] leading-relaxed text-[var(--fg-primary)] outline-none"
            />
          ) : renderMarkdown ? (
            <div className="flex-1 overflow-auto bg-[var(--bg-card)] p-4">
              <MarkdownRenderer
                markdown={preview.content ?? ""}
                resolveRelativeImage={resolveMarkdownRelativeImage}
                onOpenRelativeFile={handleOpenMarkdownRelativeFile}
              />
            </div>
          ) : (
            <div
              ref={codeContainerRef}
              className="flex-1 overflow-auto bg-[var(--bg-code)] p-2 font-mono-tabular text-[12px] leading-relaxed"
            >
              {(preview.content ?? "").split("\n").map((line, i) => {
                const lineNum = i + 1;
                const isHit = highlightLine === lineNum;
                const htmlLine = highlightedLines?.[i];
                return (
                  <div
                    key={i}
                    data-code-line={lineNum}
                    onClick={() => onInsertReference(`${preview.relativePath}:L${lineNum} `)}
                    title="点击引用该行到输入框"
                    className={`group flex cursor-pointer rounded px-1.5 ${
                      isHit ? "bg-[var(--accent-soft)] ring-1 ring-[var(--accent-border)]" : "hover:bg-[var(--bg-card-alt)]/70"
                    }`}
                  >
                    <span className="mr-3 w-9 shrink-0 select-none text-right text-[11px] text-[var(--fg-muted)]">
                      {lineNum}
                    </span>
                    {htmlLine ? (
                      <span
                        className="whitespace-pre text-[var(--fg-primary)]"
                        dangerouslySetInnerHTML={{ __html: htmlLine }}
                      />
                    ) : (
                      <span className="whitespace-pre text-[var(--fg-primary)]">{line || " "}</span>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
        );
      })() : fileSearchResults !== null ? (
        <div className="flex-1 space-y-1 overflow-y-auto p-2.5">
          <div className="px-1 text-[11px] text-[var(--fg-muted)]">
            匹配 {fileSearchResults.length} 个文件
          </div>
          {fileSearchResults.map((rel) => (
            <button
              key={rel}
              type="button"
              onClick={() => void openFile(rel)}
              className="flex w-full items-center gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-2 text-left font-mono-tabular text-[11.5px] text-[var(--fg-primary)] transition hover:border-[var(--accent-border)]"
            >
              <FileText className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
              <span className="truncate">{rel}</span>
            </button>
          ))}
          {fileSearchResults.length === 0 && (
            <div className="py-8 text-center text-[var(--fg-muted)]">未找到匹配文件</div>
          )}
        </div>
      ) : grepMatches !== null ? (
        <div className="flex-1 space-y-1 overflow-y-auto p-2.5">
          <div className="px-1 text-[11px] text-[var(--fg-muted)]">
            找到 {grepMatches.length} 处匹配（点击定位到行）
          </div>
          {grepMatches.map((m, idx) => (
            <button
              key={`${m.relativePath}:${m.line}:${idx}`}
              type="button"
              onClick={() => void openFile(m.relativePath, m.line)}
              className="block w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-2 text-left transition hover:border-[var(--accent-border)]"
            >
              <div className="font-mono-tabular text-[11px] font-medium text-[var(--accent)]">
                {m.relativePath}:{m.line}
              </div>
              <div className="mt-0.5 truncate font-mono-tabular text-[11.5px] text-[var(--fg-secondary)]">
                {m.lineText.trim()}
              </div>
            </button>
          ))}
        </div>
      ) : (
        <div className="flex min-h-0 flex-1 flex-col">
          <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3 py-1.5">
            <div className="flex min-w-0 flex-wrap items-center gap-1 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
              <button type="button" onClick={() => void loadTree("")} className="hover:text-[var(--accent)]">
                root
              </button>
              {breadcrumbs.map((seg, i) => {
                const partial = breadcrumbs.slice(0, i + 1).join("/");
                return (
                  <span key={partial} className="inline-flex items-center gap-1">
                    <span>/</span>
                    <button type="button" onClick={() => void loadTree(partial)} className="hover:text-[var(--accent)]">
                      {seg}
                    </button>
                  </span>
                );
              })}
            </div>
            <div className="flex shrink-0 items-center gap-1">
              <button
                type="button"
                title="在当前目录新建文件"
                onClick={() => {
                  setCreatingKind("file");
                  setCreateName("");
                }}
                className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--accent)]"
              >
                <FilePlus className="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                title="在当前目录新建文件夹"
                onClick={() => {
                  setCreatingKind("directory");
                  setCreateName("");
                }}
                className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--accent)]"
              >
                <FolderPlus className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          {creatingKind && (
            <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/80 px-3 py-1.5">
              <input
                type="text"
                autoFocus
                value={createName}
                onChange={(e) => setCreateName(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === "Enter") void handleCreateEntry();
                  if (e.key === "Escape") setCreatingKind(null);
                }}
                placeholder={creatingKind === "file" ? "新文件名（如 notes.md）…" : "新文件夹名…"}
                className="min-w-0 flex-1 rounded-lg border border-[var(--accent-border)] bg-[var(--bg-shell)] px-2 py-1 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] outline-none"
              />
              <button
                type="button"
                disabled={!createName.trim()}
                onClick={() => void handleCreateEntry()}
                className="rounded-lg bg-[var(--accent)] px-2.5 py-1 text-[11px] font-medium text-white disabled:opacity-45"
              >
                创建
              </button>
              <button
                type="button"
                onClick={() => setCreatingKind(null)}
                className="rounded-lg px-1.5 py-1 text-[11px] text-[var(--fg-muted)]"
              >
                取消
              </button>
            </div>
          )}

          <div className="flex-1 space-y-0.5 overflow-y-auto p-2">
            {entries.map((entry) => (
              <div
                key={entry.relativePath}
                className="group flex items-center justify-between gap-1 rounded-xl px-2 py-1 transition hover:bg-[var(--bg-card-alt)]"
              >
                {renamingPath === entry.relativePath ? (
                  <div className="flex min-w-0 flex-1 items-center gap-1">
                    <input
                      type="text"
                      autoFocus
                      value={renameDraft}
                      onChange={(e) => setRenameDraft(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === "Enter") void handleRenameSubmit(entry.relativePath);
                        if (e.key === "Escape") setRenamingPath(null);
                      }}
                      className="min-w-0 flex-1 rounded-lg border border-[var(--accent-border)] bg-[var(--bg-card)] px-2 py-0.5 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] outline-none"
                    />
                    <button
                      type="button"
                      onClick={() => void handleRenameSubmit(entry.relativePath)}
                      className="rounded-md bg-[var(--accent)] px-2 py-0.5 text-[10.5px] text-white"
                    >
                      保存
                    </button>
                  </div>
                ) : (
                  <>
                    <button
                      type="button"
                      onClick={() =>
                        entry.kind === "directory"
                          ? void loadTree(entry.relativePath)
                          : void openFile(entry.relativePath)
                      }
                      className="flex min-w-0 flex-1 items-center gap-2 py-0.5 text-left"
                    >
                      {entry.kind === "directory" ? (
                        <Folder className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                      ) : (() => {
                        const mKind = classifyWorkspaceMedia(entry.name).kind;
                        if (mKind === "image") return <ImageIcon className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />;
                        if (mKind === "video") return <Film className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />;
                        if (mKind === "audio") return <Music className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />;
                        return <FileText className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />;
                      })()}
                      <span className="truncate text-[var(--fg-primary)]">{entry.name}</span>
                    </button>
                    <div className="flex shrink-0 items-center gap-1">
                      {entry.kind === "file" && (
                        <span className="font-mono-tabular text-[10.5px] text-[var(--fg-muted)] group-hover:hidden">
                          {formatBytes(entry.sizeBytes)}
                        </span>
                      )}
                      <button
                        type="button"
                        title="重命名"
                        onClick={() => {
                          setRenamingPath(entry.relativePath);
                          setRenameDraft(entry.relativePath);
                        }}
                        className="rounded p-1 text-[var(--fg-muted)] opacity-75 hover:text-[var(--fg-primary)] md:opacity-0 md:group-hover:opacity-100"
                      >
                        <Pencil className="h-3 w-3" />
                      </button>
                      <button
                        type="button"
                        title="删除"
                        onClick={() => void handleDeleteEntry(entry.relativePath)}
                        className="rounded p-1 text-[var(--fg-muted)] opacity-75 hover:text-[var(--danger)] md:opacity-0 md:group-hover:opacity-100"
                      >
                        <Trash2 className="h-3 w-3" />
                      </button>
                    </div>
                  </>
                )}
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}

function triggerBrowserDownload(name: string, contentOrDataUrl: string, mimeType = "text/plain") {
  const safeName = (name || "artifact-export").replace(/[/\\]/g, "_");
  const a = document.createElement("a");
  a.download = safeName;
  if (/^data:/i.test(contentOrDataUrl)) {
    a.href = contentOrDataUrl;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    return;
  }
  const blob = new Blob([contentOrDataUrl], { type: mimeType || "text/plain;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  a.href = url;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function ArtifactsInspectorTab({
  api,
  threadId,
  workspaceCwd,
  theme,
  selectedArtifactId,
  onSelectArtifact,
  onSendArtifactAction,
  onShowToast,
  subscribeArtifactUpdated,
}: {
  api: ApsisApiClient;
  threadId: string;
  workspaceCwd: string;
  theme: "dark" | "light";
  selectedArtifactId: string | null;
  onSelectArtifact: (id: string | null) => void;
  onSendArtifactAction?: (text: string) => void | Promise<void>;
  onShowToast?: (msg: string) => void;
  subscribeArtifactUpdated?: (cb: (ev: ArtifactUpdatedEvent) => void) => () => void;
}) {
  const [list, setList] = useState<ArtifactSummary[]>([]);
  const [detail, setDetail] = useState<ArtifactDetail | null>(null);
  const [showSource, setShowSource] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [busyAction, setBusyAction] = useState(false);
  const [loading, setLoading] = useState(false);
  const [historyStack, setHistoryStack] = useState<string[]>([]);
  const iframeRef = useRef<HTMLIFrameElement | null>(null);

  const loadList = useCallback(() => {
    setLoading(true);
    api
      .listArtifacts({ workspaceCwd })
      .then((res) => {
        setList(res.artifacts);
      })
      .catch(() => {})
      .finally(() => setLoading(false));
  }, [api, workspaceCwd]);

  useEffect(() => {
    loadList();
  }, [loadList, threadId]);

  useEffect(() => {
    if (!selectedArtifactId) {
      setDetail(null);
      setIsFullscreen(false);
      return;
    }
    let active = true;
    api
      .getArtifact(selectedArtifactId)
      .then((art) => {
        if (active) setDetail(art);
      })
      .catch(() => {
        if (active) setDetail(null);
      });
    return () => {
      active = false;
    };
  }, [api, selectedArtifactId]);

  // Live refresh when Agent creates/updates/restores/deletes artifacts
  useEffect(() => {
    if (!subscribeArtifactUpdated) return;
    return subscribeArtifactUpdated((ev) => {
      loadList();
      if (selectedArtifactId && ev.artifactId === selectedArtifactId) {
        if (ev.action === "deleted") {
          onSelectArtifact(null);
          setDetail(null);
          setIsFullscreen(false);
        } else {
          void api
            .getArtifact(selectedArtifactId)
            .then(setDetail)
            .catch(() => {});
        }
      }
    });
  }, [subscribeArtifactUpdated, loadList, selectedArtifactId, onSelectArtifact, api]);

  // Close fullscreen overlay on Escape
  useEffect(() => {
    if (!isFullscreen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setIsFullscreen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [isFullscreen]);

  const bridgeToken = useMemo(() => {
    const idPart = detail?.id || "none";
    const verPart = detail?.version || 0;
    const rand = Math.random().toString(36).slice(2, 10);
    return `${idPart}_${verPart}_${rand}`;
  }, [detail?.id, detail?.version, theme]);

  const bridgedSrcDoc = useMemo(() => {
    if (!detail) return "";
    if (detail.kind === "svg") {
      const bg = theme === "light" ? "#faf8f4" : "#0e0f12";
      return injectApsisArtifactBridge(
        `<!doctype html><html><body style="margin:0;display:flex;align-items:center;justify-content:center;min-height:100vh;background:${bg}">${detail.content}</body></html>`,
        {
          artifactId: detail.id,
          version: detail.version,
          theme,
          bridgeToken,
          initialState: loadArtifactPersistedState(detail.id),
        },
      );
    }
    if (detail.kind === "html") {
      return injectApsisArtifactBridge(detail.content, {
        artifactId: detail.id,
        version: detail.version,
        theme,
        bridgeToken,
        initialState: loadArtifactPersistedState(detail.id),
      });
    }
    return "";
  }, [detail, theme, bridgeToken]);

  // Handle verified postMessage bridge actions from sandboxed Artifact iframe
  useEffect(() => {
    if (!detail) return;
    const onMessage = (ev: MessageEvent) => {
      if (!iframeRef.current || ev.source !== iframeRef.current.contentWindow) return;
      const data = ev.data as Partial<ArtifactBridgeMessage> | null;
      if (!data || data.__apsisArtifact !== true || data.bridgeToken !== bridgeToken) return;

      switch (data.action) {
        case "sendAction":
          if (typeof data.text === "string" && data.text.trim()) {
            void onSendArtifactAction?.(data.text.trim());
          }
          break;
        case "copyText":
          if (typeof data.text === "string") {
            void copyTextToClipboard(data.text).then((ok) => {
              if (ok) onShowToast?.("已复制到剪贴板");
            });
          }
          break;
        case "toast":
          if (typeof data.message === "string" && data.message.trim()) {
            onShowToast?.(data.message.trim());
          }
          break;
        case "haptic":
          if (typeof navigator !== "undefined" && typeof navigator.vibrate === "function") {
            const ms = data.style === "heavy" ? 28 : data.style === "confirm" ? 18 : 10;
            try {
              navigator.vibrate(ms);
            } catch {
              // ignore
            }
          }
          break;
        case "openArtifact":
          if (typeof data.artifactId === "string" && data.artifactId.trim()) {
            setHistoryStack((prev) => [...prev, detail.id]);
            onSelectArtifact(data.artifactId.trim());
          }
          break;
        case "downloadFile":
          if (typeof data.name === "string" && typeof data.content === "string") {
            triggerBrowserDownload(data.name, data.content, data.mimeType || "text/plain");
            onShowToast?.(`已导出 ${data.name}`);
          }
          break;
        case "setState":
          if (typeof data.key === "string") {
            saveArtifactPersistedStateKey(detail.id, data.key, data.value);
          }
          break;
      }
    };
    window.addEventListener("message", onMessage);
    return () => window.removeEventListener("message", onMessage);
  }, [detail, bridgeToken, onSendArtifactAction, onShowToast, onSelectArtifact]);

  if (detail) {
    const latestVersion = detail.versions.reduce((max, v) => Math.max(max, v.version), detail.version);
    const isOlderVersion = detail.version < latestVersion;

    const handleRestoreVersion = async () => {
      if (!isOlderVersion || busyAction) return;
      setBusyAction(true);
      try {
        const restored = await api.restoreArtifactVersion(detail.id, detail.version);
        setDetail(restored);
        loadList();
        onShowToast?.(`已基于 v${detail.version} 恢复为新版本 v${restored.version}`);
      } catch (err) {
        onShowToast?.(err instanceof Error ? err.message : "恢复版本失败");
      } finally {
        setBusyAction(false);
      }
    };

    const handleDeleteArtifact = async () => {
      if (busyAction || !(await appConfirm(`确认删除页面产物「${detail.title || detail.id}」及其全部版本？`))) {
        return;
      }
      setBusyAction(true);
      try {
        await api.deleteArtifact(detail.id);
        setIsFullscreen(false);
        setDetail(null);
        onSelectArtifact(null);
        loadList();
        onShowToast?.("已删除页面产物");
      } catch (err) {
        onShowToast?.(err instanceof Error ? err.message : "删除产物失败");
      } finally {
        setBusyAction(false);
      }
    };

    const renderPreviewContent = () => {
      if (showSource) {
        return (
          <pre className="p-3 font-mono-tabular text-[11.5px] whitespace-pre-wrap text-[var(--fg-primary)]">
            {detail.content}
          </pre>
        );
      }
      if (detail.kind === "html" || detail.kind === "svg") {
        return (
          <iframe
            ref={iframeRef}
            key={bridgeToken}
            title={detail.title}
            sandbox="allow-scripts allow-forms allow-modals allow-downloads"
            srcDoc={bridgedSrcDoc}
            className="h-full w-full border-0 bg-[var(--bg-canvas)]"
          />
        );
      }
      return (
        <div className="p-4">
          <MarkdownRenderer markdown={detail.content} />
        </div>
      );
    };

    const toolbar = (
      <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3 py-2">
        <div className="flex min-w-0 items-center gap-1.5">
          {historyStack.length > 0 ? (
            <button
              type="button"
              onClick={() => {
                const prevId = historyStack[historyStack.length - 1];
                setHistoryStack((s) => s.slice(0, -1));
                onSelectArtifact(prevId);
              }}
              className="shrink-0 rounded-lg bg-[var(--bg-card-alt)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              返回上一页
            </button>
          ) : (
            <button
              type="button"
              onClick={() => {
                setIsFullscreen(false);
                onSelectArtifact(null);
              }}
              className="shrink-0 rounded-lg bg-[var(--bg-card-alt)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              返回列表
            </button>
          )}
          <span className="truncate font-medium text-[var(--fg-primary)]">{detail.title}</span>
          <span className="shrink-0 font-mono-tabular text-[10.5px] text-[var(--accent)]">v{detail.version}</span>
        </div>
        <div className="flex shrink-0 items-center gap-1">
          {detail.versions.length > 1 && (
            <select
              value={detail.version}
              onChange={(e) => {
                void api.getArtifact(detail.id, Number(e.target.value)).then(setDetail);
              }}
              className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-1.5 py-0.5 font-mono-tabular text-[11px]"
            >
              {detail.versions.map((v) => (
                <option key={v.version} value={v.version}>
                  v{v.version}
                </option>
              ))}
            </select>
          )}
          {isOlderVersion && (
            <button
              type="button"
              disabled={busyAction}
              onClick={() => void handleRestoreVersion()}
              title="将此历史版本恢复为最新版本"
              className="inline-flex items-center gap-1 rounded-lg border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--accent)] disabled:opacity-50"
            >
              <RotateCcw className="h-3 w-3" />
              恢复
            </button>
          )}
          <button
            type="button"
            onClick={() => setShowSource((v) => !v)}
            title="切换预览 / 源码"
            className={`rounded-lg p-1 ${showSource ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"}`}
          >
            <Code2 className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            onClick={() => setIsFullscreen((v) => !v)}
            title={isFullscreen ? "退出全屏" : "全屏预览"}
            className={`rounded-lg p-1 ${isFullscreen ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"}`}
          >
            {isFullscreen ? <X className="h-3.5 w-3.5" /> : <Maximize2 className="h-3.5 w-3.5" />}
          </button>
          <button
            type="button"
            title="下载产物"
            onClick={() => {
              const ext = detail.kind === "html" ? "html" : detail.kind === "svg" ? "svg" : "md";
              triggerBrowserDownload(`${detail.title || detail.id}.${ext}`, detail.content, "text/plain;charset=utf-8");
            }}
            className="rounded-lg p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <Download className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            disabled={busyAction}
            title="删除产物"
            onClick={() => void handleDeleteArtifact()}
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--danger)] disabled:opacity-50"
          >
            <Trash2 className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>
    );

    if (isFullscreen) {
      return (
        <div
          role="dialog"
          aria-modal="true"
          aria-label={`全屏预览 ${detail.title}`}
          className="safe-top safe-bottom fixed inset-0 z-50 flex flex-col bg-[var(--bg-shell)] text-xs"
        >
          {toolbar}
          <div className="min-h-0 flex-1 overflow-auto">{renderPreviewContent()}</div>
        </div>
      );
    }

    return (
      <div className="flex h-full flex-col text-xs">
        {toolbar}
        <div className="min-h-0 flex-1 overflow-auto">{renderPreviewContent()}</div>
      </div>
    );
  }

  return (
    <div className="h-full overflow-y-auto p-3 text-xs">
      {loading && (
        <div className="flex items-center justify-center py-8 text-[var(--fg-muted)]">
          <Loader2 className="mr-2 h-4 w-4 animate-spin" />
          加载产物列表…
        </div>
      )}
      {!loading && list.length === 0 && (
        <div className="py-12 text-center text-[var(--fg-muted)]">
          当前工作区暂无页面产物（Artifacts）
        </div>
      )}
      <div className="space-y-2">
        {list.map((item) => (
          <button
            key={item.id}
            type="button"
            onClick={() => onSelectArtifact(item.id)}
            className="flex w-full items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-left transition hover:border-[var(--accent-border)]"
          >
            <div className="min-w-0">
              <div className="truncate font-medium text-[var(--fg-primary)]">{item.title}</div>
              <div className="mt-0.5 flex items-center gap-2 text-[11px] text-[var(--fg-muted)]">
                <span className="uppercase">{item.kind}</span>
                <span>·</span>
                <span className="font-mono-tabular">v{item.currentVersion}</span>
                <span>·</span>
                <span>{formatBytes(item.sizeBytes)}</span>
              </div>
            </div>
            <Layers className="h-4 w-4 shrink-0 text-[var(--accent)]" />
          </button>
        ))}
      </div>
    </div>
  );
}

const QUICK_PREVIEW_PORTS = [5173, 3000, 8080, 4173];

function RemotePreviewInspectorTab({
  api,
  hostLabel,
  targetUrl,
  onChangeTargetUrl,
}: {
  api: ApsisApiClient;
  hostLabel?: string;
  targetUrl: string | null;
  onChangeTargetUrl?: (url: string | null) => void;
}) {
  const [servers, setServers] = useState<DiscoveredLocalServer[]>([]);
  const [loadingPorts, setLoadingPorts] = useState(false);
  const [previewToken, setPreviewToken] = useState<string | null>(null);
  const [mintingToken, setMintingToken] = useState(false);
  const [addressDraft, setAddressDraft] = useState(targetUrl || "");
  const [activeUrl, setActiveUrl] = useState<string | null>(targetUrl || null);
  const [viewport, setViewport] = useState<"desktop" | "mobile">("desktop");
  const [reloadNonce, setReloadNonce] = useState(0);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (targetUrl) {
      setAddressDraft(targetUrl);
      setActiveUrl(targetUrl);
      setError(null);
    }
  }, [targetUrl]);

  const ensureSession = useCallback(async () => {
    setMintingToken(true);
    try {
      const res = await api.createPreviewSession();
      setPreviewToken(res.previewToken);
      return res.previewToken;
    } catch (err) {
      setError(err instanceof Error ? err.message : "签发受限预览令牌失败");
      return null;
    } finally {
      setMintingToken(false);
    }
  }, [api]);

  const refreshPorts = useCallback(async () => {
    setLoadingPorts(true);
    try {
      const res = await api.getPreviewPorts();
      setServers(res.servers ?? []);
    } catch {
      setServers([]);
    } finally {
      setLoadingPorts(false);
    }
  }, [api]);

  useEffect(() => {
    void refreshPorts();
    void ensureSession();
  }, [refreshPorts, ensureSession]);

  function openTarget(raw: string) {
    const parsed = parseLocalhostUrl(raw, { allowBarePort: true });
    if (!parsed) {
      setError("请输入宿主机本机端口或 localhost 地址（如 localhost:5173 或 3000）");
      return;
    }
    setError(null);
    setAddressDraft(parsed.displayUrl);
    setActiveUrl(parsed.displayUrl);
    onChangeTargetUrl?.(parsed.displayUrl);
    setReloadNonce((n) => n + 1);
    if (!previewToken) {
      void ensureSession();
    }
  }

  const parsedActive = useMemo(
    () => (activeUrl ? parseLocalhostUrl(activeUrl, { allowBarePort: true }) : null),
    [activeUrl],
  );

  const proxiedUrl = useMemo(() => {
    if (!parsedActive || !previewToken) return null;
    return buildRemotePreviewProxyUrl(api.getBaseUrl(), parsedActive, previewToken);
  }, [api, parsedActive, previewToken]);

  return (
    <div className="flex h-full flex-col text-xs">
      {/* Address Bar & Controls */}
      <div className="space-y-2 border-b border-[var(--border-subtle)] px-3 py-2.5">
        <form
          onSubmit={(e) => {
            e.preventDefault();
            openTarget(addressDraft);
          }}
          className="flex items-center gap-1.5"
        >
          <div className="relative min-w-0 flex-1">
            <Globe className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--accent)]" />
            <input
              type="text"
              value={addressDraft}
              onChange={(e) => setAddressDraft(e.target.value)}
              placeholder="localhost:5173 或端口"
              className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pr-2.5 pl-8 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
            />
          </div>
          <button
            type="submit"
            className="shrink-0 rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white transition hover:bg-[var(--accent-hover)]"
          >
            预览
          </button>
          <button
            type="button"
            title="刷新宿主机监听端口与预览画面"
            onClick={() => {
              void refreshPorts();
              if (proxiedUrl) setReloadNonce((n) => n + 1);
            }}
            className="shrink-0 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loadingPorts || mintingToken ? "animate-spin" : ""}`} />
          </button>
        </form>

        {/* Discovered Servers / Quick Ports (single horizontal scroll row to maximize iframe height) */}
        <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5 [scrollbar-width:none]">
          {servers.length > 0 ? (
            servers.map((srv) => {
              const isSelected = parsedActive?.port === srv.port;
              return (
                <button
                  key={srv.port}
                  type="button"
                  onClick={() => openTarget(`http://localhost:${srv.port}`)}
                  className={`inline-flex shrink-0 items-center gap-1.5 rounded-lg border px-2 py-1 text-[11px] transition ${
                    isSelected
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
                  }`}
                >
                  <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--success)]" />
                  <span className="font-mono-tabular font-semibold">:{srv.port}</span>
                  <span className="max-w-[110px] truncate text-[10.5px] opacity-80">
                    {srv.title || srv.projectName || srv.processName}
                  </span>
                </button>
              );
            })
          ) : (
            <>
              <span className="shrink-0 text-[10.5px] text-[var(--fg-muted)]">
                {loadingPorts ? "正在探测宿主机端口…" : "快捷端口："}
              </span>
              {QUICK_PREVIEW_PORTS.map((port) => (
                <button
                  key={port}
                  type="button"
                  onClick={() => openTarget(`http://localhost:${port}`)}
                  className="shrink-0 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 font-mono-tabular text-[11px] text-[var(--fg-secondary)] hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
                >
                  :{port}
                </button>
              ))}
            </>
          )}
        </div>

        {/* Toolbar: Security Badge + Viewport Switcher + External Open */}
        <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5 text-[11px] text-[var(--fg-muted)]">
          <span className="inline-flex items-center gap-1 truncate">
            <ShieldCheck className="h-3.5 w-3.5 shrink-0 text-[var(--success)]" />
            <span className="truncate">
              {hostLabel ? `${hostLabel} · ` : ""}受限令牌直通代理
            </span>
          </span>
          <div className="flex shrink-0 items-center gap-1">
            <div className="flex rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5">
              <button
                type="button"
                title="桌面自适应宽度"
                onClick={() => setViewport("desktop")}
                className={`rounded-md p-1 transition ${
                  viewport === "desktop"
                    ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                    : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <Monitor className="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                title="移动端视口 (390px)"
                onClick={() => setViewport("mobile")}
                className={`rounded-md p-1 transition ${
                  viewport === "mobile"
                    ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                    : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <Smartphone className="h-3.5 w-3.5" />
              </button>
            </div>
            {proxiedUrl &&
              (() => {
                let isSameOriginAsApp = true;
                try {
                  isSameOriginAsApp = new URL(proxiedUrl, window.location.origin).origin === window.location.origin;
                } catch {
                  isSameOriginAsApp = true;
                }
                if (isSameOriginAsApp) {
                  return (
                    <span
                      title="同源预览已在沙箱 iframe 中隔离，禁止同源新标签打开以保护宿主机令牌"
                      className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[10.5px] text-[var(--fg-muted)]"
                    >
                      沙箱隔离
                    </span>
                  );
                }
                return (
                  <a
                    href={proxiedUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    title="在新浏览器标签页中全屏打开"
                    className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
                  >
                    <ExternalLink className="h-3 w-3" />
                    新标签
                  </a>
                );
              })()}
          </div>
        </div>

        {error && (
          <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-1.5 text-[11px] text-[var(--danger)]">
            {error}
          </div>
        )}
      </div>

      {/* Preview Frame */}
      <div className="relative flex min-h-0 flex-1 items-stretch justify-center overflow-auto bg-[var(--bg-canvas)]/90">
        {proxiedUrl ? (
          <div
            className={
              viewport === "mobile"
                ? "my-3 flex h-[min(780px,calc(100%-1.5rem))] w-[390px] max-w-[calc(100%-1.5rem)] shrink-0 overflow-hidden rounded-3xl border border-[var(--border-strong)] bg-white shadow-2xl"
                : "h-full w-full bg-white"
            }
          >
            <iframe
              key={`${proxiedUrl}:${reloadNonce}`}
              title={`远端预览 ${parsedActive?.hostLabel || ""}`}
              src={proxiedUrl}
              sandbox="allow-scripts allow-forms allow-popups allow-downloads allow-modals"
              referrerPolicy="no-referrer"
              className="h-full w-full border-0 bg-white"
            />
          </div>
        ) : (
          <div className="flex flex-1 flex-col items-center justify-center gap-2.5 px-6 text-center">
            <div className="flex h-11 w-11 items-center justify-center rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--accent)]">
              <Globe className="h-5 w-5" />
            </div>
            <div className="text-sm font-medium text-[var(--fg-primary)]">
              远端宿主机 localhost 一键预览
            </div>
            <p className="max-w-[280px] text-[11.5px] leading-relaxed text-[var(--fg-muted)]">
              无需配置 SSH 隧道或内网穿透。点击上方自动探测到的开发端口，或在对话中直接点击 AI 输出的{" "}
              <span className="font-mono-tabular text-[var(--fg-primary)]">localhost:PORT</span> 链接即可直连预览。
            </p>
          </div>
        )}
      </div>
    </div>
  );
}
