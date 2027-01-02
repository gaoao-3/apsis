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
