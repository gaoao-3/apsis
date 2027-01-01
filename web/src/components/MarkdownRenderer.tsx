import { useEffect, useMemo, useRef } from "react";
import DOMPurify from "dompurify";
import hljs from "highlight.js/lib/common";
import { Marked } from "marked";
import { Globe, Layers, Sparkles, Users } from "lucide-react";
import { copyTextToClipboard, extractArtifactRefs, stripApsisDirectives } from "../lib/format";
import { extractLocalhostUrlsFromMarkdown, parseLocalhostUrl } from "../lib/previewUrl";
import {
  extractSwarmSidecarLinks,
  isSwarmSidecarUri,
  linkifyBareSwarmSidecarUris,
} from "../lib/swarm";

export { extractSwarmSidecarLinks, isSwarmSidecarUri };

const markedInstance = new Marked({
  gfm: true,
  breaks: true,
  renderer: {
    code({ text, lang }: { text: string; lang?: string }) {
      const cleanLang = (lang || "").trim().split(/\s+/)[0] || "";
      const encoded = encodeURIComponent(text);
      if (cleanLang.toLowerCase() === "svg" && /<svg[\s>]/i.test(text)) {
        const cleanSvg = DOMPurify.sanitize(text, {
          USE_PROFILES: { svg: true, svgFilters: true },
        });
        if (cleanSvg.trim()) {
          return `<div class="code-block-wrap my-3 overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/80">
            <div class="flex items-center justify-between border-b border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1 text-[11px] text-[var(--fg-muted)]">
              <span class="code-lang-badge">SVG 矢量图</span>
              <button type="button" data-copy-code="${encoded}" class="copy-code-btn rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">复制源码</button>
            </div>
            <div class="flex max-h-[420px] items-center justify-center overflow-auto p-3 [&>svg]:h-auto [&>svg]:max-w-full">${cleanSvg}</div>
          </div>`;
        }
      }
      let highlighted: string;
      if (cleanLang && hljs.getLanguage(cleanLang)) {
        highlighted = hljs.highlight(text, { language: cleanLang, ignoreIllegals: true }).value;
      } else {
        highlighted = hljs.highlightAuto(text).value;
      }
      const badge = cleanLang ? `<span class="code-lang-badge">${cleanLang}</span>` : "";
      return `<div class="code-block-wrap group relative my-2.5">
        <div class="flex items-center justify-between rounded-t-xl border border-b-0 border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1 text-[11px] text-[var(--fg-muted)]">
          ${badge || "<span>code</span>"}
          <button type="button" data-copy-code="${encoded}" class="copy-code-btn rounded px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]">复制</button>
        </div>
        <pre class="!mt-0 !rounded-t-none"><code class="hljs">${highlighted}</code></pre>
      </div>`;
    },
  },
});

interface MarkdownRendererProps {
  markdown: string;
  compact?: boolean;
  onOpenArtifact?: (artifactId: string) => void;
  onOpenRemotePreview?: (url: string) => void;
  onOpenSwarmBoard?: (uri?: string) => void;
  onSelectNextStep?: (prompt: string) => void;
  onClickSwarmMention?: (member: string) => void;
  onClickSwarmChannel?: (channel: string) => void;
  onClickSwarmSeq?: (seq: number) => void;
}

export function MarkdownRenderer({
  markdown,
  compact = false,
  onOpenArtifact,
  onOpenRemotePreview,
  onOpenSwarmBoard,
  onSelectNextStep,
  onClickSwarmMention,
  onClickSwarmChannel,
  onClickSwarmSeq,
}: MarkdownRendererProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);

  const { html, artifacts, nextSteps, localPreviews, swarmLinks } = useMemo(() => {
    const foundArtifacts = extractArtifactRefs(markdown);
    const { clean, nextSteps: steps } = stripApsisDirectives(markdown);
    const foundLocalPreviews = extractLocalhostUrlsFromMarkdown(clean);
    const foundSwarmLinks = extractSwarmSidecarLinks(clean);
    const prepared = linkifyBareSwarmSidecarUris(clean);
    const rawHtml = markedInstance.parse(prepared, { async: false }) as string;
    const sanitized = DOMPurify.sanitize(rawHtml, {
      USE_PROFILES: { html: true, svg: true, svgFilters: true },
      ADD_ATTR: ["data-copy-code", "target", "rel"],
      ALLOWED_URI_REGEXP:
        /^(?:(?:https?|mailto|apsis|apsis-swarm|file|sidecar):|[^a-z]|[a-z+.-]+(?:[^a-z+.-:]|$))/i,
    });
    return {
      html: sanitized,
      artifacts: foundArtifacts,
      nextSteps: steps,
      localPreviews: foundLocalPreviews,
      swarmLinks: foundSwarmLinks,
    };
  }, [markdown]);

  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;
    const onClick = (evt: MouseEvent) => {
      const target = evt.target as HTMLElement | null;
      const copyBtn = target?.closest<HTMLButtonElement>("[data-copy-code]");
      if (copyBtn) {
        const raw = decodeURIComponent(copyBtn.dataset.copyCode || "");
        void copyTextToClipboard(raw).then((copied) => {
          if (!copied) return;
          const prev = copyBtn.textContent;
          copyBtn.textContent = "已复制";
          window.setTimeout(() => {
            copyBtn.textContent = prev || "复制";
          }, 1200);
        });
        return;
      }
      const anchor = target?.closest<HTMLAnchorElement>("a[href]");
      if (anchor) {
        const href = anchor.getAttribute("href") || "";
        const artMatch = /^apsis:\/\/artifact\/(art_[A-Za-z0-9_-]+)/.exec(href);
        if (artMatch && onOpenArtifact) {
          evt.preventDefault();
          onOpenArtifact(artMatch[1]);
          return;
        }
        if (isSwarmSidecarUri(href)) {
          evt.preventDefault();
          onOpenSwarmBoard?.(href);
          return;
        }
        const swarmPillMatch = /^apsis-swarm:\/\/(mention|channel|seq)\/(.+)$/i.exec(href);
        if (swarmPillMatch) {
          evt.preventDefault();
          const kind = swarmPillMatch[1].toLowerCase();
          const val = decodeURIComponent(swarmPillMatch[2]);
          if (kind === "mention") onClickSwarmMention?.(val);
          else if (kind === "channel") onClickSwarmChannel?.(val);
          else if (kind === "seq") {
            const num = Number.parseInt(val, 10);
            if (Number.isFinite(num) && num > 0) onClickSwarmSeq?.(num);
          }
          return;
        }
        const localTarget = parseLocalhostUrl(href);
        if (localTarget && onOpenRemotePreview) {
          evt.preventDefault();
          onOpenRemotePreview(localTarget.displayUrl);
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
  }, [
    onOpenArtifact,
    onOpenRemotePreview,
    onOpenSwarmBoard,
    onClickSwarmMention,
    onClickSwarmChannel,
    onClickSwarmSeq,
  ]);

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
}
