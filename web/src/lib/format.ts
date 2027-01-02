export interface ParsedPairingInput {
  kind: "pair-code" | "token";
  baseUrl?: string;
  value: string;
}

/**
 * 解析用户在登录页粘贴的任意凭据：
 * - `apsis://pair?url=...&code=...` 或 `keycode://pair?...` 配对深链
 * - 已有的 `kc_...` 访问令牌
 * - 12 位一次性配对码
 */
export function parsePairingInput(raw: string): ParsedPairingInput | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;

  if (/^(apsis|keycode):\/\/pair/i.test(trimmed)) {
    try {
      const normalized = trimmed.replace(/^(apsis|keycode):\/\//i, "https://");
      const u = new URL(normalized);
      const code = u.searchParams.get("code")?.trim();
      const targetUrl = u.searchParams.get("url")?.trim();
      if (code) {
        return {
          kind: "pair-code",
          baseUrl: targetUrl ? targetUrl.replace(/\/+$/, "") : undefined,
          value: code,
        };
      }
    } catch {
      return null;
    }
  }

  if (trimmed.startsWith("kc_") && trimmed.length >= 16) {
    return { kind: "token", value: trimmed };
  }

  return { kind: "pair-code", value: trimmed };
}

export function formatTokens(n: number | null | undefined): string {
  const v = Number(n ?? 0);
  if (!Number.isFinite(v) || v <= 0) return "0";
  if (v >= 1_000_000_000) return `${(v / 1_000_000_000).toFixed(2)}B`;
  if (v >= 1_000_000) return `${(v / 1_000_000).toFixed(2)}M`;
  if (v >= 1_000) return `${(v / 1_000).toFixed(v >= 100_000 ? 0 : 1)}K`;
  return String(Math.round(v));
}

export function formatUsd(n: number | null | undefined): string {
  const v = Number(n ?? 0);
  if (!Number.isFinite(v) || v <= 0) return "$0.00";
  if (v < 0.01) return `$${v.toFixed(4)}`;
  return `$${v.toFixed(2)}`;
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return "0 B";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function formatRelativeTime(iso: string | null | undefined): string {
  if (!iso) return "";
  const ts = Date.parse(iso);
  if (!Number.isFinite(ts)) return "";
  const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
  if (diffSec < 45) return "刚刚";
  if (diffSec < 3600) return `${Math.floor(diffSec / 60)}分钟前`;
  if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}小时前`;
  const days = Math.floor(diffSec / 86400);
  if (days < 7) return `${days}天前`;
  const d = new Date(ts);
  return `${d.getMonth() + 1}/${d.getDate()}`;
}

export function formatElapsed(startedAtIso: string | null | undefined, nowMs: number = Date.now()): string {
  if (!startedAtIso) return "0:00";
  const start = Date.parse(startedAtIso);
  if (!Number.isFinite(start)) return "0:00";
  const sec = Math.max(0, Math.floor((nowMs - start) / 1000));
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = sec % 60;
  if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  return `${m}:${String(s).padStart(2, "0")}`;
}

export interface ArtifactRefMatch {
  id: string;
  label?: string;
}

/**
 * 从回复正文提取 `<!--apsis-artifact: art_xxx-->` 与 `[标题](apsis://artifact/art_xxx)` 引用。
 */
export function extractArtifactRefs(markdown: string): ArtifactRefMatch[] {
  if (!markdown) return [];
  const seen = new Map<string, string | undefined>();
  const commentRe = /<!--\s*apsis-artifact:\s*(art_[A-Za-z0-9_-]+)\s*-->/g;
  let m: RegExpExecArray | null;
  while ((m = commentRe.exec(markdown)) !== null) {
    if (!seen.has(m[1])) seen.set(m[1], undefined);
  }
  const linkRe = /\[([^\]]+)\]\(apsis:\/\/artifact\/(art_[A-Za-z0-9_-]+)\)/g;
  while ((m = linkRe.exec(markdown)) !== null) {
    seen.set(m[2], m[1]);
  }
  return Array.from(seen.entries()).map(([id, label]) => ({ id, label }));
}

export function stripApsisDirectives(markdown: string): { clean: string; nextSteps: string[] } {
  const nextSteps: string[] = [];
  const nextRe = /<!--\s*apsis-next:\s*([\s\S]*?)\s*-->/g;
  let m: RegExpExecArray | null;
  while ((m = nextRe.exec(markdown)) !== null) {
    const line = m[1].trim();
    if (line) nextSteps.push(line);
  }
  const clean = markdown
    .replace(nextRe, "")
    .replace(/<!--\s*apsis-artifact:\s*art_[A-Za-z0-9_-]+\s*-->/g, "")
    .trim();
  return { clean, nextSteps };
}

/**
 * 剥离基础 Markdown 标记（粗体、斜体、行内代码、链接、标题符号、表格分隔符及截断残留标记等），
 * 用于单行/双行摘要卡片（包括服务端预先拍平换行并截断后的文本）纯文本展示。
 */
export function stripMarkdownForPreview(text: string | null | undefined): string {
  if (!text) return "";
  let out = text
    .replace(/<!--[\s\S]*?-->/g, "")
    .replace(/<!--[\s\S]*$/g, "")
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/```[a-zA-Z0-9_-]*/g, " ")
    .replace(/!\[([^\]]*)\]\([^)]+\)/g, "$1")
    .replace(/\[([^\]]+)\]\([^)]+\)/g, "$1")
    .replace(/`([^`]+)`/g, "$1")
    .replace(/\*\*([^*]+)\*\*/g, "$1")
    .replace(/__([^_]+)__/g, "$1")
    .replace(/\*([^*\n]+)\*/g, "$1")
    .replace(/~~([^~]+)~~/g, "$1")
    .replace(/(^|\s)#{1,6}\s+/g, "$1")
    .replace(/(^|\n)\s*>\s?/g, "$1");

  const hasMdTable =
    /\|(?:\s*:?-{2,}:?\s*\|)+/.test(out) ||
    /(?:^|\s)\|[^|]+\|[^|]+\|/.test(out);
  if (hasMdTable) {
    out = out
      .replace(/\|(?:\s*:?-{2,}:?\s*\|)+/g, " ")
      .replace(/\s*\|\s*/g, " ");
  }

  return out
    .replace(/\*\*|__|~~|`/g, "")
    .replace(/\s+/g, " ")
    .trim();
}

/**
 * 复制文本到剪贴板：优先使用 Clipboard API，非 HTTPS 局域网（`navigator.clipboard` 不可用）
 * 或权限受限时自动降级为隐藏 `<textarea>` + `document.execCommand("copy")`。
 */
export async function copyTextToClipboard(text: string): Promise<boolean> {
  if (typeof navigator !== "undefined" && typeof navigator.clipboard?.writeText === "function") {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // fall through to legacy textarea copy fallback
    }
  }
  if (typeof document === "undefined" || !document.body) {
    return false;
  }
  const textarea = document.createElement("textarea");
  textarea.value = text;
  textarea.setAttribute("readonly", "");
  textarea.style.position = "fixed";
  textarea.style.top = "-9999px";
  textarea.style.left = "-9999px";
  textarea.style.opacity = "0";
  document.body.appendChild(textarea);
  const selection = typeof window !== "undefined" ? window.getSelection() : null;
  const savedRange = selection && selection.rangeCount > 0 ? selection.getRangeAt(0) : null;
  try {
    textarea.focus();
    textarea.select();
    textarea.setSelectionRange(0, textarea.value.length);
    return typeof document.execCommand === "function" ? Boolean(document.execCommand("copy")) : false;
  } catch {
    return false;
  } finally {
    document.body.removeChild(textarea);
    if (selection && savedRange) {
      try {
        selection.removeAllRanges();
        selection.addRange(savedRange);
      } catch {
        // ignore selection restore error
      }
    }
  }
}
