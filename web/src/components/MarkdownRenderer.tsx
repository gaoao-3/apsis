import { memo, useEffect, useId, useMemo, useRef } from "react";
import DOMPurify from "dompurify";
import hljs from "highlight.js/lib/common";
import { Marked } from "marked";
import { Globe, Layers, Sparkles, Users } from "lucide-react";
import { copyTextToClipboard, extractArtifactRefs, stripApsisDirectives } from "../lib/format";
import {
  deferRelativeImgSrcs,
  escapeHtmlBasic,
  isRelativeAssetUrl,
  scopeSvgIds,
} from "../lib/markdownHelpers";
import { renderMermaidSvg } from "../lib/mermaidLoader";
import { extractLocalhostUrlsFromMarkdown, parseLocalhostUrl } from "../lib/previewUrl";
import {
  extractSwarmSidecarLinks,
  isSwarmSidecarUri,
  linkifyBareSwarmSidecarUris,
} from "../lib/swarm";

export { extractSwarmSidecarLinks, isSwarmSidecarUri };

const copyResetTimers = new WeakMap<HTMLButtonElement, number>();

function createMarkedRenderer(svgPrefix: string, streaming: boolean) {
  let svgIndex = 0;
  return new Marked({
    gfm: true,
    breaks: true,
    renderer: {
      code({ text, lang }: { text: string; lang?: string }) {
        const cleanLang = (lang || "").trim().split(/\s+/)[0] || "";
        const lowerLang = cleanLang.toLowerCase();
        const encoded = encodeURIComponent(text);

        if (lowerLang === "svg" && /<svg[\s>]/i.test(text)) {
          const cleanSvg = DOMPurify.sanitize(text, {
            USE_PROFILES: { svg: true, svgFilters: true },
          });
          if (cleanSvg.trim()) {
            const scopedSvg = scopeSvgIds(cleanSvg, `${svgPrefix}_s${++svgIndex}`);
            return `<div class="code-block-wrap my-3 overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/80">
              <div class="flex items-center justify-between border-b border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1 text-[11px] text-[var(--fg-muted)]">
                <span class="code-lang-badge">SVG 矢量图</span>
                <button type="button" data-copy-code="${encoded}" data-copy-label="复制源码" class="copy-code-btn rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">复制源码</button>
              </div>
              <div class="flex max-h-[420px] items-center justify-center overflow-auto p-3 [&>svg]:h-auto [&>svg]:max-w-full">${scopedSvg}</div>
            </div>`;
          }
        }

        if (lowerLang === "mermaid") {
          const escapedSource = escapeHtmlBasic(text);
          const stageMsg = streaming
            ? "流式生成中，完成后自动渲染 Mermaid 图表…"
            : "正在渲染 Mermaid 图表…";
          return `<div class="code-block-wrap my-3 overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/85">
            <div class="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1 text-[11px] text-[var(--fg-muted)]">
              <span class="code-lang-badge">Mermaid 图表</span>
              <div class="flex items-center gap-1">
                <button type="button" data-mermaid-toggle="1" class="rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">源码</button>
                <button type="button" data-copy-code="${encoded}" data-copy-label="复制源码" class="copy-code-btn rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">复制源码</button>
              </div>
            </div>
            <div data-mermaid-stage="1" data-mermaid-source="${encoded}" class="flex max-h-[460px] min-h-[72px] items-center justify-center overflow-auto p-3 text-xs text-[var(--fg-muted)] [&>svg]:h-auto [&>svg]:max-w-full">${stageMsg}</div>
            <pre data-mermaid-raw="1" class="hidden !mt-0 !rounded-none !border-0"><code class="hljs">${escapedSource}</code></pre>
          </div>`;
        }

        let highlighted: string;
        if (cleanLang && hljs.getLanguage(cleanLang)) {
          highlighted = hljs.highlight(text, { language: cleanLang, ignoreIllegals: true }).value;
        } else if (streaming) {
          highlighted = escapeHtmlBasic(text);
        } else {
          highlighted = hljs.highlightAuto(text).value;
        }
        const badge = cleanLang ? `<span class="code-lang-badge">${escapeHtmlBasic(cleanLang)}</span>` : "";
        return `<div class="code-block-wrap group relative my-2.5">
          <div class="flex items-center justify-between gap-2 rounded-t-xl border border-b-0 border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1 text-[11px] text-[var(--fg-muted)]">
            ${badge || "<span>code</span>"}
            <div class="flex items-center gap-1">
              <button type="button" data-wrap-code="1" class="rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">换行</button>
              <button type="button" data-copy-code="${encoded}" data-copy-label="复制" class="copy-code-btn rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">复制</button>
            </div>
          </div>
          <pre class="!mt-0 !rounded-t-none"><code class="hljs">${highlighted}</code></pre>
        </div>`;
      },
    },
  });
}

interface MarkdownRendererProps {
  markdown: string;
  compact?: boolean;
  streaming?: boolean;
  onOpenArtifact?: (artifactId: string) => void;
  onOpenRemotePreview?: (url: string) => void;
  onOpenSwarmBoard?: (uri?: string) => void;
  onSelectNextStep?: (prompt: string) => void;
  onClickSwarmMention?: (member: string) => void;
  onClickSwarmChannel?: (channel: string) => void;
  onClickSwarmSeq?: (seq: number) => void;
  resolveRelativeImage?: (rawSrc: string, signal: AbortSignal) => Promise<Blob | null>;
  onOpenRelativeFile?: (rawHref: string) => void;
}

export const MarkdownRenderer = memo(function MarkdownRenderer({
  markdown,
  compact = false,
  streaming = false,
  onOpenArtifact,
  onOpenRemotePreview,
  onOpenSwarmBoard,
  onSelectNextStep,
  onClickSwarmMention,
  onClickSwarmChannel,
  onClickSwarmSeq,
  resolveRelativeImage,
  onOpenRelativeFile,
}: MarkdownRendererProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const rawUid = useId();
  const svgPrefix = useMemo(() => `md${rawUid.replace(/[^a-zA-Z0-9]/g, "")}`, [rawUid]);
  const hasRelativeImageResolver = Boolean(resolveRelativeImage);

  const handlersRef = useRef({
    onOpenArtifact,
    onOpenRemotePreview,
    onOpenSwarmBoard,
    onClickSwarmMention,
    onClickSwarmChannel,
    onClickSwarmSeq,
    onOpenRelativeFile,
  });
  handlersRef.current = {
    onOpenArtifact,
    onOpenRemotePreview,
    onOpenSwarmBoard,
    onClickSwarmMention,
    onClickSwarmChannel,
    onClickSwarmSeq,
    onOpenRelativeFile,
  };

  const { html, artifacts, nextSteps, localPreviews, swarmLinks, hasMermaid } = useMemo(() => {
    const foundArtifacts = extractArtifactRefs(markdown);
    const { clean, nextSteps: steps } = stripApsisDirectives(markdown);
    const foundLocalPreviews = extractLocalhostUrlsFromMarkdown(clean);
    const foundSwarmLinks = extractSwarmSidecarLinks(clean);
    const prepared = linkifyBareSwarmSidecarUris(clean);
    const marked = createMarkedRenderer(svgPrefix, streaming);
    const rawHtml = marked.parse(prepared, { async: false }) as string;
    const sanitized = DOMPurify.sanitize(rawHtml, {
      USE_PROFILES: { html: true, svg: true, svgFilters: true },
      ADD_ATTR: [
        "data-copy-code",
        "data-copy-label",
        "data-wrap-code",
        "data-mermaid-stage",
        "data-mermaid-source",
        "data-mermaid-toggle",
        "data-mermaid-raw",
        "target",
        "rel",
      ],
      ALLOWED_URI_REGEXP:
        /^(?:(?:https?|mailto|apsis|apsis-swarm|file|sidecar):|[^a-z]|[a-z+.-]+(?:[^a-z+.-:]|$))/i,
    });
    const finalHtml = hasRelativeImageResolver ? deferRelativeImgSrcs(sanitized) : sanitized;
    return {
      html: finalHtml,
      artifacts: foundArtifacts,
      nextSteps: steps,
      localPreviews: foundLocalPreviews,
      swarmLinks: foundSwarmLinks,
      hasMermaid: finalHtml.includes("data-mermaid-stage"),
    };
  }, [markdown, svgPrefix, streaming, hasRelativeImageResolver]);

  // Bind delegated click listener ONCE per mounted Markdown container
  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;
    const onClick = (evt: MouseEvent) => {
      const target = evt.target as HTMLElement | null;
      const copyBtn = target?.closest<HTMLButtonElement>("[data-copy-code]");
      if (copyBtn) {
        const raw = decodeURIComponent(copyBtn.dataset.copyCode || "");
        const baseLabel = copyBtn.dataset.copyLabel || "复制";
        void copyTextToClipboard(raw).then((copied) => {
          if (!copied) return;
          const prevTimer = copyResetTimers.get(copyBtn);
          if (prevTimer !== undefined) window.clearTimeout(prevTimer);
          copyBtn.textContent = "已复制";
          const nextTimer = window.setTimeout(() => {
            copyBtn.textContent = baseLabel;
            copyResetTimers.delete(copyBtn);
          }, 1200);
          copyResetTimers.set(copyBtn, nextTimer);
        });
        return;
      }

      const wrapBtn = target?.closest<HTMLButtonElement>("[data-wrap-code]");
      if (wrapBtn) {
        const wrap = wrapBtn.closest(".code-block-wrap");
        const pre = wrap?.querySelector("pre");
        if (pre) {
          const wrapped = pre.classList.toggle("whitespace-pre-wrap");
          pre.classList.toggle("break-words", wrapped);
          wrapBtn.textContent = wrapped ? "不换行" : "换行";
        }
        return;
      }

      const mmdToggle = target?.closest<HTMLButtonElement>("[data-mermaid-toggle]");
      if (mmdToggle) {
        const wrap = mmdToggle.closest(".code-block-wrap");
        const stage = wrap?.querySelector<HTMLElement>("[data-mermaid-stage]");
        const raw = wrap?.querySelector<HTMLElement>("[data-mermaid-raw]");
        if (stage && raw) {
          const showingRaw = !raw.classList.contains("hidden");
          raw.classList.toggle("hidden", showingRaw);
          stage.classList.toggle("hidden", !showingRaw);
          mmdToggle.textContent = showingRaw ? "源码" : "图表";
        }
        return;
      }

      const anchor = target?.closest<HTMLAnchorElement>("a[href]");
      if (anchor) {
        const h = handlersRef.current;
        const href = anchor.getAttribute("href") || "";
        const artMatch = /^apsis:\/\/artifact\/(art_[A-Za-z0-9_-]+)/.exec(href);
        if (artMatch && h.onOpenArtifact) {
          evt.preventDefault();
          h.onOpenArtifact(artMatch[1]);
          return;
        }
        if (isSwarmSidecarUri(href)) {
          evt.preventDefault();
          h.onOpenSwarmBoard?.(href);
          return;
        }
        const swarmPillMatch = /^apsis-swarm:\/\/(mention|channel|seq)\/(.+)$/i.exec(href);
        if (swarmPillMatch) {
          evt.preventDefault();
          const kind = swarmPillMatch[1].toLowerCase();
          const val = decodeURIComponent(swarmPillMatch[2]);
          if (kind === "mention") h.onClickSwarmMention?.(val);
          else if (kind === "channel") h.onClickSwarmChannel?.(val);
          else if (kind === "seq") {
            const num = Number.parseInt(val, 10);
            if (Number.isFinite(num) && num > 0) h.onClickSwarmSeq?.(num);
          }
          return;
        }
        const localTarget = parseLocalhostUrl(href);
        if (localTarget && h.onOpenRemotePreview) {
          evt.preventDefault();
          h.onOpenRemotePreview(localTarget.displayUrl);
          return;
        }
        if (h.onOpenRelativeFile && isRelativeAssetUrl(href)) {
          evt.preventDefault();
          h.onOpenRelativeFile(href);
          return;
        }
        if (/^https?:\/\//i.test(href)) {
          anchor.target = "_blank";
          anchor.rel = "noopener noreferrer";
        }
      }
    };
    el.addEventListener("click", onClick);
    return () => el.removeEventListener("click", onClick);
  }, []);

  // Hydrate workspace-relative images via authenticated blob resolver and revoke ObjectURLs on cleanup
  useEffect(() => {
    if (!resolveRelativeImage) return;
    const el = containerRef.current;
    if (!el) return;
    const imgs = Array.from(el.querySelectorAll<HTMLImageElement>("img[data-workspace-src]"));
    if (imgs.length === 0) return;

    const controller = new AbortController();
    const createdUrls: string[] = [];
    const blobUrlPromises = new Map<string, Promise<string | null>>();

    const resolveUrl = (rawSrc: string): Promise<string | null> => {
      const existing = blobUrlPromises.get(rawSrc);
      if (existing) return existing;
      const promise = resolveRelativeImage(rawSrc, controller.signal)
        .then((blob) => {
          if (controller.signal.aborted || !blob) return null;
          const url = URL.createObjectURL(blob);
          createdUrls.push(url);
          return url;
        })
        .catch(() => null);
      blobUrlPromises.set(rawSrc, promise);
      return promise;
    };

    for (const img of imgs) {
      const rawSrc = img.dataset.workspaceSrc;
      if (!rawSrc) continue;
      void resolveUrl(rawSrc).then((url) => {
        if (!controller.signal.aborted && url) {
          img.src = url;
        }
      });
    }

    return () => {
      controller.abort();
      for (const url of createdUrls) {
        URL.revokeObjectURL(url);
      }
    };
  }, [html, resolveRelativeImage]);

  // Lazily render offline Mermaid diagrams after HTML commit and on theme toggle
  useEffect(() => {
    if (!hasMermaid || streaming) return;
    const el = containerRef.current;
    if (!el) return;
    let cancelled = false;

    const hydrateAll = () => {
      const stages = el.querySelectorAll<HTMLElement>("[data-mermaid-stage]");
      if (stages.length === 0) return;
      const theme: "dark" | "light" = document.documentElement.classList.contains("light")
        ? "light"
        : "dark";

      stages.forEach((stage) => {
        const source = decodeURIComponent(stage.dataset.mermaidSource || "");
        if (!source.trim()) return;
        void renderMermaidSvg(source, theme)
          .then((svg) => {
            if (cancelled) return;
            stage.innerHTML = svg;
          })
          .catch((err) => {
            if (cancelled) return;
            const msg = err instanceof Error ? err.message : "语法解析失败";
            stage.textContent = `Mermaid 渲染失败（${msg}），已切回源码`;
            const wrap = stage.closest(".code-block-wrap");
            const raw = wrap?.querySelector<HTMLElement>("[data-mermaid-raw]");
            const toggle = wrap?.querySelector<HTMLButtonElement>("[data-mermaid-toggle]");
            raw?.classList.remove("hidden");
            if (toggle) toggle.textContent = "图表";
          });
      });
    };

    hydrateAll();

    const observer = new MutationObserver(() => {
      if (!cancelled) hydrateAll();
    });
    observer.observe(document.documentElement, { attributes: true, attributeFilter: ["class"] });

    return () => {
      cancelled = true;
      observer.disconnect();
    };
  }, [html, hasMermaid, streaming]);

  return (
    <div className={compact ? "space-y-1.5" : "space-y-2.5"}>
      <div
        ref={containerRef}
        className={compact ? "apsis-markdown apsis-markdown-compact" : "apsis-markdown"}
        dangerouslySetInnerHTML={{ __html: html }}
      />

      {(artifacts.length > 0 ||
        (localPreviews.length > 0 && Boolean(onOpenRemotePreview)) ||
        (swarmLinks.length > 0 && Boolean(onOpenSwarmBoard))) && (
        <div className="flex flex-wrap gap-2 pt-1">
          {onOpenSwarmBoard &&
            swarmLinks.map((sw) => (
              <button
                key={sw.uri}
                type="button"
                onClick={() => onOpenSwarmBoard(sw.uri)}
                className="inline-flex items-center gap-2 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--fg-primary)] transition hover:brightness-110"
              >
                <Users className="h-3.5 w-3.5 text-[var(--accent)]" />
                <span>{sw.label}</span>
                <span className="font-mono-tabular text-[10px] text-[var(--accent)]">打开蜂群看板</span>
              </button>
            ))}
          {artifacts.map((art) => (
            <button
              key={art.id}
              type="button"
              onClick={() => onOpenArtifact?.(art.id)}
              className="inline-flex items-center gap-2 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--fg-primary)] transition hover:brightness-110"
            >
              <Layers className="h-3.5 w-3.5 text-[var(--accent)]" />
              <span>{art.label || art.id}</span>
              <span className="font-mono-tabular text-[10px] text-[var(--fg-muted)]">打开产物</span>
            </button>
          ))}
          {onOpenRemotePreview &&
            localPreviews.map((target) => (
              <button
                key={target.displayUrl}
                type="button"
                onClick={() => onOpenRemotePreview(target.displayUrl)}
                className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card-alt)] px-3 py-1.5 text-xs font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
              >
                <Globe className="h-3.5 w-3.5 text-[var(--accent)]" />
                <span className="font-mono-tabular">{target.hostLabel}</span>
                <span className="text-[10.5px] text-[var(--fg-muted)]">远端一键预览</span>
              </button>
            ))}
        </div>
      )}

      {nextSteps.length > 0 && onSelectNextStep && (
        <div className="flex flex-wrap gap-1.5 pt-1">
          {nextSteps.map((step) => (
            <button
              key={step}
              type="button"
              onClick={() => onSelectNextStep(step)}
              className="inline-flex items-center gap-1.5 rounded-full border border-[var(--border-strong)] bg-[var(--bg-card-alt)] px-3 py-1 text-xs text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
            >
              <Sparkles className="h-3 w-3 text-[var(--accent)]" />
              <span>{step}</span>
            </button>
          ))}
        </div>
      )}
    </div>
  );
});
