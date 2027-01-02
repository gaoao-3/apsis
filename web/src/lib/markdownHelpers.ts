/**
 * Scopes all internal SVG `id` attributes and fragment references (`url(#id)`,
 * `href="#id"`, `xlink:href="#id"`) with a unique per-block prefix so multiple
 * inline SVGs rendered in the same chat timeline never collide.
 */
export function scopeSvgIds(svgMarkup: string, prefix: string): string {
  const safePrefix = prefix.replace(/[^a-zA-Z0-9_-]/g, "");
  if (!safePrefix || !svgMarkup) return svgMarkup;

  const ids = new Set<string>();
  const idRegex = /\bid\s*=\s*(["'])([^"']+)\1/gi;
  let match: RegExpExecArray | null;
  while ((match = idRegex.exec(svgMarkup)) !== null) {
    const id = match[2]?.trim();
    if (id) ids.add(id);
  }
  if (ids.size === 0) return svgMarkup;

  let out = svgMarkup;
  for (const id of ids) {
    const scoped = `${safePrefix}_${id}`;
    const escaped = id.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
    out = out.replace(new RegExp(`(\\bid\\s*=\\s*["'])${escaped}(["'])`, "g"), `$1${scoped}$2`);
    out = out.replace(new RegExp(`(url\\(\\s*["']?#)${escaped}(["']?\\s*\\))`, "g"), `$1${scoped}$2`);
    out = out.replace(
      new RegExp(`((?:xlink:)?href\\s*=\\s*["']#)${escaped}(["'])`, "g"),
      `$1${scoped}$2`,
    );
    out = out.replace(
      new RegExp(`(aria-(?:labelledby|describedby)\\s*=\\s*["'][^"']*\\b)${escaped}(\\b[^"']*["'])`, "g"),
      `$1${scoped}$2`,
    );
  }
  return out;
}

export function escapeHtmlBasic(input: string): string {
  return input
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

/**
 * Extracts an `@file` query right before the textarea cursor position.
 * Supports empty `@` (shows top files immediately) as well as `@path/to/file`.
 */
export function extractAtMentionAtCursor(
  text: string,
  cursorPos: number,
): { query: string; start: number; end: number } | null {
  const pos = Math.max(0, Math.min(text.length, cursorPos));
  const before = text.slice(0, pos);
  const match = /(?:^|\s)@([^\s@]{0,60})$/.exec(before);
  if (!match) return null;
  const full = match[0];
  const atOffsetInFull = full.indexOf("@");
  const start = before.length - full.length + atOffsetInFull;
  return {
    query: match[1] ?? "",
    start,
    end: pos,
  };
}

/**
 * Replaces the `@mention` span at `[start, end]` with `@replacement ` and returns
 * the updated text and next caret offset.
 */
export function applyAtMentionReplacement(
  text: string,
  span: { start: number; end: number },
  replacement: string,
): { text: string; nextCursor: number } {
  const inserted = `@${replacement} `;
  const next = `${text.slice(0, span.start)}${inserted}${text.slice(span.end)}`;
  return {
    text: next,
    nextCursor: span.start + inserted.length,
  };
}

const TRANSPARENT_PIXEL_DATA_URI =
  "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7";

/**
 * Returns true if a URL/href points to a relative workspace resource
 * (not an absolute scheme like http/https/data/blob/mailto/apsis, protocol-relative //, or #hash).
 */
export function isRelativeAssetUrl(raw: string | null | undefined): boolean {
  const s = (raw || "").trim();
  if (!s || s.startsWith("#") || s.startsWith("//")) return false;
  if (/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(s)) return false;
  return true;
}

/**
 * Resolves a relative path from a workspace Markdown file (e.g. `docs/guide.md` + `../assets/logo.svg`)
 * into a clean workspace-root relative path. Rejects path traversal escaping above the workspace root.
 */
export function resolveWorkspaceRelativePath(
  baseFilePath: string,
  rawRef: string,
): string | null {
  if (!isRelativeAssetUrl(rawRef)) return null;
  let clean = rawRef.trim().split("#")[0]?.split("?")[0] ?? "";
  try {
    clean = decodeURIComponent(clean);
  } catch {
    // Keep raw path when percent-encoding is malformed
  }
  clean = clean.replace(/\\/g, "/").trim();
  if (!clean) return null;

  const isRootAnchored = clean.startsWith("/");
  const baseParts = isRootAnchored
    ? []
    : baseFilePath
        .replace(/\\/g, "/")
        .split("/")
        .slice(0, -1)
        .filter(Boolean);
  const segments = [...baseParts];

  for (const part of clean.split("/")) {
    if (!part || part === ".") continue;
    if (part === "..") {
      if (segments.length === 0) return null;
      segments.pop();
    } else {
      segments.push(part);
    }
  }

  return segments.length > 0 ? segments.join("/") : null;
}

/**
 * Moves relative `<img src="...">` attributes in sanitized HTML to `data-workspace-src`
 * with a 1×1 transparent placeholder so the browser does not emit broken 404 requests
 * before authenticated workspace blobs are hydrated.
 */
export function deferRelativeImgSrcs(sanitizedHtml: string): string {
  if (!sanitizedHtml || !sanitizedHtml.includes("<img")) return sanitizedHtml;
  return sanitizedHtml.replace(/<img\b[^>]*>/gi, (imgTag) =>
    imgTag.replace(/\bsrc\s*=\s*(["'])([^"']+)\1/i, (full, _quote: string, rawSrc: string) => {
      if (!isRelativeAssetUrl(rawSrc)) return full;
      return `data-workspace-src="${escapeHtmlBasic(rawSrc)}" src="${TRANSPARENT_PIXEL_DATA_URI}"`;
    }),
  );
}
