import {
  nativeWebParseHtml,
  nativeWebParseHtmlAsync,
  type NativeParsedHtmlResult,
} from "../native/nativeBridge.ts";

export interface ParsedWebLink {
  readonly text: string;
  readonly url: string;
}

export interface ParsedWebPage {
  readonly url: string;
  readonly finalUrl: string;
  readonly title: string;
  readonly siteName: string;
  readonly description: string;
  readonly author: string;
  readonly publishedAt: string;
  readonly imageUrl: string;
  readonly lang: string;
  readonly excerpt: string;
  readonly markdown: string;
  readonly headings: readonly string[];
  readonly links: readonly ParsedWebLink[];
  readonly charCount: number;
  readonly wordCount: number;
  readonly readingMinutes: number;
  readonly truncated: boolean;
  readonly statusCode: number;
  readonly contentType: string;
  readonly source: "server-fetch" | "webview-dom";
  readonly fetchedAt: string;
}

export class WebParseError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = "WebParseError";
    this.status = status;
  }
}

/**
 * 禁止通过网页解析访问的宿主机基础设施/数据库/代理端口。
 * 注意：故意不包含 80 / 443（公网 HTTP/HTTPS 标准端口）。
 */
export const BLOCKED_WEB_PORTS: ReadonlySet<number> = new Set([
  22, 25, 53, 111, 631, 2375, 2376, 3306, 5353, 5432, 6379, 7890, 7891, 9090, 9222, 11211, 27017,
]);

const DEFAULT_MAX_CHARS = 24_000;
const MIN_MAX_CHARS = 1_000;
const MAX_MAX_CHARS = 80_000;
const DEFAULT_MAX_BYTES = 2 * 1024 * 1024;
const MAX_INLINE_HTML_CHARS = 1_000_000;
const DEFAULT_TIMEOUT_MS = 15_000;
const MAX_REDIRECTS = 5;
const MIN_MAIN_CONTENT_CHARS = 160;
const MAX_HEADINGS = 16;
const MAX_LINKS = 20;

const BROWSER_USER_AGENT =
  "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 ApsisReader/1.0";

const VOID_TAGS = new Set([
  "area",
  "base",
  "br",
  "col",
  "embed",
  "hr",
  "img",
  "input",
  "link",
  "meta",
  "param",
  "source",
  "track",
  "wbr",
]);

const NAMED_ENTITIES: Readonly<Record<string, string>> = {
  amp: "&",
  lt: "<",
  gt: ">",
  quot: '"',
  apos: "'",
  nbsp: " ",
  ensp: " ",
  emsp: " ",
  thinsp: " ",
  shy: "",
  ndash: "–",
  mdash: "—",
  hellip: "…",
  lsquo: "‘",
  rsquo: "’",
  ldquo: "“",
  rdquo: "”",
  laquo: "«",
  raquo: "»",
  bull: "•",
  middot: "·",
  copy: "©",
  reg: "®",
  trade: "™",
  times: "×",
  divide: "÷",
  plusmn: "±",
  larr: "←",
  rarr: "→",
  uarr: "↑",
  darr: "↓",
  harr: "↔",
  yen: "¥",
  euro: "€",
  pound: "£",
  cent: "¢",
};

const CONTENT_CLASS_HINT_RE =
  /\b(?:markdown-body|article-content|post-content|entry-content|doc-content|prose|rich_media_content|js_content)\b/i;

function effectivePort(u: URL): number {
  if (u.port) return Number.parseInt(u.port, 10);
  return u.protocol === "https:" ? 443 : 80;
}

function decodeIpv4MappedIpv6(h: string): string | null {
  const dotted = /^::ffff:(\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3})$/.exec(h);
  if (dotted?.[1]) return dotted[1];
  // Node WHATWG URL normalizes ::ffff:169.254.169.254 into hex form ::ffff:a9fe:a9fe
  const hex = /^::ffff:([0-9a-f]{1,4}):([0-9a-f]{1,4})$/.exec(h);
  if (!hex) return null;
  const hi = Number.parseInt(hex[1]!, 16);
  const lo = Number.parseInt(hex[2]!, 16);
  return `${(hi >> 8) & 0xff}.${hi & 0xff}.${(lo >> 8) & 0xff}.${lo & 0xff}`;
}

function isLoopbackHost(host: string): boolean {
  const h = host.trim().toLowerCase().replace(/^\[|\]$/g, "");
  if (h === "localhost" || h === "::1" || h === "::" || h.endsWith(".localhost")) {
    return true;
  }
  if (/^127\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(h)) return true;
  const mappedV4 = decodeIpv4MappedIpv6(h);
  if (mappedV4 && /^127\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(mappedV4)) return true;
  return false;
}

function isBlockedMetadataHost(host: string): boolean {
  const h = host.trim().toLowerCase().replace(/^\[|\]$/g, "");
  const checkV4 = (ip: string): boolean =>
    ip === "0.0.0.0" ||
    ip === "169.254.169.254" ||
    ip === "169.254.170.2" ||
    ip.startsWith("169.254.") ||
    ip === "100.100.100.200";
  if (
    checkV4(h) ||
    h === "metadata.google.internal" ||
    h === "metadata.goog" ||
    h === "fd00:ec2::254" ||
    h === "::" ||
    /^fe[89ab][0-9a-f]:/.test(h)
  ) {
    return true;
  }
  const mappedV4 = decodeIpv4MappedIpv6(h);
  if (mappedV4 && checkV4(mappedV4)) {
    return true;
  }
  return false;
}

/** 校验待解析 URL（协议、端口、云元数据地址与守护进程自身端口保护）。 */
export function validateWebParseUrl(rawUrl: string, selfPort = 0): URL {
  const trimmed = rawUrl.trim();
  if (!trimmed) {
    throw new WebParseError(400, "请输入要解析的网页链接");
  }
  let parsed: URL;
  try {
    parsed = new URL(trimmed);
  } catch {
    throw new WebParseError(400, "网页链接格式无效，仅支持 http:// 或 https://");
  }
  const protocol = parsed.protocol.toLowerCase();
  if (protocol !== "http:" && protocol !== "https:") {
    throw new WebParseError(400, "仅支持解析 http:// 或 https:// 网页链接");
  }
  if (!parsed.hostname) {
    throw new WebParseError(400, "网页链接缺少主机名");
  }
  if (isBlockedMetadataHost(parsed.hostname)) {
    throw new WebParseError(403, "出于安全考虑，禁止访问该地址");
  }
  const port = effectivePort(parsed);
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new WebParseError(400, "网页链接端口无效");
  }
  if (BLOCKED_WEB_PORTS.has(port)) {
    throw new WebParseError(403, `出于安全考虑，禁止访问端口 ${port}`);
  }
  if (selfPort > 0 && isLoopbackHost(parsed.hostname) && port === selfPort) {
    throw new WebParseError(403, "禁止解析守护进程自身端口");
  }
  return parsed;
}

/** 解码命名与十进制/十六进制 HTML 实体。 */
export function decodeHtmlEntities(input: string): string {
  if (!input || !input.includes("&")) return input;
  return input.replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]+);/g, (full, entity: string) => {
    if (entity.startsWith("#x") || entity.startsWith("#X")) {
      const code = Number.parseInt(entity.slice(2), 16);
      if (Number.isFinite(code) && code >= 0 && code <= 0x10ffff) {
        return String.fromCodePoint(code);
      }
      return full;
    }
    if (entity.startsWith("#")) {
      const code = Number.parseInt(entity.slice(1), 10);
      if (Number.isFinite(code) && code >= 0 && code <= 0x10ffff) {
        return String.fromCodePoint(code);
      }
      return full;
    }
    const named = NAMED_ENTITIES[entity] ?? NAMED_ENTITIES[entity.toLowerCase()];
    return named !== undefined ? named : full;
  });
}

function parseAttributes(attrText: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  const re = /([a-zA-Z_:][a-zA-Z0-9_.:-]*)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(attrText)) !== null) {
    const key = m[1]!.toLowerCase();
    const rawVal = m[2] ?? m[3] ?? m[4] ?? "";
    attrs[key] = decodeHtmlEntities(rawVal).trim();
  }
  return attrs;
}

function resolveHttpUrl(raw: string | undefined, baseUrl: string): string {
  const trimmed = raw?.trim() ?? "";
  if (!trimmed) return "";
  if (/^(?:javascript|data|vbscript|file|blob|about):/i.test(trimmed)) return "";
  try {
    const resolved = new URL(trimmed, baseUrl);
    if (resolved.protocol !== "http:" && resolved.protocol !== "https:") return "";
    return resolved.toString();
  } catch {
    return "";
  }
}

function stripTagsToPlain(html: string): string {
  return decodeHtmlEntities(html.replace(/<[^>]+>/g, " "))
    .replace(/\s+/g, " ")
    .trim();
}

function escapeMarkdownTableCell(text: string): string {
  return text.replace(/\|/g, "\\|").replace(/\r?\n+/g, " ").replace(/\s+/g, " ").trim();
}

function isTagBoundary(ch: string | undefined): boolean {
  return ch === undefined || /[\s/>]/.test(ch);
}

/** 查找与指定起始 `<tag ...>` 匹配的闭合标签范围（跟踪嵌套层级，避免内层 `<div>` 误截断）。 */
function findMatchingElementEnd(html: string, tagName: string, openTagEnd: number): number {
  const lower = html.toLowerCase();
  const tagLower = tagName.toLowerCase();
  const len = lower.length;
  let depth = 1;
  let cursor = openTagEnd;

  while (cursor < len) {
    const lt = lower.indexOf("<", cursor);
    if (lt < 0) return -1;
    // 跳过 HTML 注释
    if (lower.startsWith("<!--", lt)) {
      const commentEnd = lower.indexOf("-->", lt + 4);
      cursor = commentEnd < 0 ? len : commentEnd + 3;
      continue;
    }
    const isClosing = lower[lt + 1] === "/";
    const nameStart = isClosing ? lt + 2 : lt + 1;
    if (!lower.startsWith(tagLower, nameStart) || !isTagBoundary(lower[nameStart + tagLower.length])) {
      cursor = lt + 1;
      continue;
    }
    // 找到完整标签闭合 '>'
    let gt = nameStart + tagLower.length;
    let quote: string | null = null;
    while (gt < len) {
      const c = html[gt]!;
      if (quote) {
        if (c === quote) quote = null;
      } else if (c === '"' || c === "'") {
        quote = c;
      } else if (c === ">") {
        break;
      }
      gt++;
    }
    if (gt >= len) return -1;
    const rawBetween = html.slice(nameStart + tagLower.length, gt);
    const selfClosing = !isClosing && (VOID_TAGS.has(tagLower) || /\/\s*$/.test(rawBetween));
    if (isClosing) {
      depth--;
      if (depth === 0) return gt + 1;
    } else if (!selfClosing) {
      depth++;
    }
    cursor = gt + 1;
  }
  return -1;
}

interface ExtractedElement {
  readonly tagName: string;
  readonly attrs: Record<string, string>;
  readonly innerHtml: string;
  readonly fullHtml: string;
  readonly start: number;
  readonly end: number;
}

function findBalancedElements(
  html: string,
  tagPredicate: (tagName: string, attrs: Record<string, string>) => boolean,
): ExtractedElement[] {
  const results: ExtractedElement[] = [];
  const lower = html.toLowerCase();
  const len = html.length;
  let cursor = 0;

  while (cursor < len) {
    const lt = html.indexOf("<", cursor);
    if (lt < 0) break;
    if (lower.startsWith("<!--", lt)) {
      const endComment = html.indexOf("-->", lt + 4);
      cursor = endComment < 0 ? len : endComment + 3;
      continue;
    }
    if (html[lt + 1] === "/" || html[lt + 1] === "!" || html[lt + 1] === "?") {
      cursor = lt + 1;
      continue;
    }
    let nameEnd = lt + 1;
    while (nameEnd < len && /[a-zA-Z0-9-]/.test(html[nameEnd]!)) nameEnd++;
    if (nameEnd === lt + 1) {
      cursor = lt + 1;
      continue;
    }
    const tagName = lower.slice(lt + 1, nameEnd);
    let gt = nameEnd;
    let quote: string | null = null;
    while (gt < len) {
      const c = html[gt]!;
      if (quote) {
        if (c === quote) quote = null;
      } else if (c === '"' || c === "'") {
        quote = c;
      } else if (c === ">") {
        break;
      }
      gt++;
    }
    if (gt >= len) break;
    const rawAttr = html.slice(nameEnd, gt);
    const selfClosing = VOID_TAGS.has(tagName) || /\/\s*$/.test(rawAttr);
    const attrs = parseAttributes(rawAttr);

    if (tagPredicate(tagName, attrs)) {
      if (selfClosing) {
        results.push({
          tagName,
          attrs,
          innerHtml: "",
          fullHtml: html.slice(lt, gt + 1),
          start: lt,
          end: gt + 1,
        });
        cursor = gt + 1;
        continue;
      }
      const closeEnd = findMatchingElementEnd(html, tagName, gt + 1);
      if (closeEnd > gt) {
        const closeOpenIdx = html.lastIndexOf("<", closeEnd - 1);
        results.push({
          tagName,
          attrs,
          innerHtml: html.slice(gt + 1, closeOpenIdx > gt ? closeOpenIdx : closeEnd),
          fullHtml: html.slice(lt, closeEnd),
          start: lt,
          end: closeEnd,
        });
        cursor = closeEnd;
        continue;
      }
    }
    cursor = gt + 1;
  }
  return results;
}

function removeBalancedElements(
  html: string,
  tagPredicate: (tagName: string, attrs: Record<string, string>) => boolean,
): string {
  const matches = findBalancedElements(html, tagPredicate);
  if (matches.length === 0) return html;
  let out = "";
  let prev = 0;
  for (const m of matches) {
    if (m.start < prev) continue;
    out += html.slice(prev, m.start);
    prev = m.end;
  }
  out += html.slice(prev);
  return out;
}

function extractHeadMetadata(rawHtml: string, baseUrl: string) {
  const htmlTagMatch = /<html\b([^>]*)>/i.exec(rawHtml);
  const htmlAttrs = htmlTagMatch ? parseAttributes(htmlTagMatch[1] ?? "") : {};
  const lang = htmlAttrs.lang ?? "";

  const metaValues = new Map<string, string>();
  const metaRe = /<meta\b([^>]*)>/gi;
  let metaMatch: RegExpExecArray | null;
  while ((metaMatch = metaRe.exec(rawHtml)) !== null) {
    const attrs = parseAttributes(metaMatch[1] ?? "");
    const key = (attrs.property ?? attrs.name ?? attrs.itemprop ?? "").toLowerCase();
    const content = attrs.content ?? "";
    if (key && content && !metaValues.has(key)) {
      metaValues.set(key, content);
    }
  }

  const titleMatch = /<title[^>]*>([\s\S]*?)<\/title>/i.exec(rawHtml);
  const titleTag = titleMatch?.[1] ? stripTagsToPlain(titleMatch[1]) : "";
  const h1Match = /<h1[^>]*>([\s\S]*?)<\/h1>/i.exec(rawHtml);
  const h1Text = h1Match?.[1] ? stripTagsToPlain(h1Match[1]) : "";

  const parsedBase = new URL(baseUrl);
  const hostNoWww = parsedBase.hostname.replace(/^www\./i, "");

  const title =
    metaValues.get("og:title") ||
    metaValues.get("twitter:title") ||
    titleTag ||
    h1Text ||
    hostNoWww;

  const siteName =
    metaValues.get("og:site_name") ||
    metaValues.get("application-name") ||
    hostNoWww;

  const description =
    metaValues.get("og:description") ||
    metaValues.get("description") ||
    metaValues.get("twitter:description") ||
    "";

  const author =
    metaValues.get("author") ||
    metaValues.get("article:author") ||
    metaValues.get("twitter:creator") ||
    "";

  const timeTagMatch = /<time\b([^>]*)>/i.exec(rawHtml);
  const timeAttrs = timeTagMatch ? parseAttributes(timeTagMatch[1] ?? "") : {};
  const publishedAt =
    metaValues.get("article:published_time") ||
    metaValues.get("publishdate") ||
    metaValues.get("date") ||
    metaValues.get("og:updated_time") ||
    timeAttrs.datetime ||
    "";

  const rawImage = metaValues.get("og:image") || metaValues.get("twitter:image") || "";
  const imageUrl = resolveHttpUrl(rawImage, baseUrl);

  return {
    title: (title || hostNoWww).slice(0, 200),
    siteName: (siteName || hostNoWww).slice(0, 100),
    description: description.slice(0, 400),
    author: author.slice(0, 120),
    publishedAt: publishedAt.slice(0, 80),
    imageUrl,
    lang: lang.slice(0, 24),
  };
}

function selectMainContentHtml(cleanBody: string): string {
  const articles = findBalancedElements(cleanBody, (t) => t === "article")
    .map((el) => ({ html: el.innerHtml, len: stripTagsToPlain(el.innerHtml).length }))
    .sort((a, b) => b.len - a.len);
  if (articles[0] && articles[0].len >= MIN_MAIN_CONTENT_CHARS) {
    return articles[0].html;
  }

  const mains = findBalancedElements(cleanBody, (t, a) => t === "main" || a.role?.toLowerCase() === "main")
    .map((el) => ({ html: el.innerHtml, len: stripTagsToPlain(el.innerHtml).length }))
    .sort((a, b) => b.len - a.len);
  if (mains[0] && mains[0].len >= MIN_MAIN_CONTENT_CHARS) {
    return mains[0].html;
  }

  const hinted = findBalancedElements(cleanBody, (t, a) => {
    if (!["div", "section", "article", "main"].includes(t)) return false;
    const idClass = `${a.id ?? ""} ${a.class ?? ""}`;
    return CONTENT_CLASS_HINT_RE.test(idClass);
  })
    .map((el) => ({ html: el.innerHtml, len: stripTagsToPlain(el.innerHtml).length }))
    .sort((a, b) => b.len - a.len);
  if (hinted[0] && hinted[0].len >= MIN_MAIN_CONTENT_CHARS) {
    return hinted[0].html;
  }

  return removeBalancedElements(cleanBody, (t, a) => {
    if (t === "nav" || t === "header" || t === "footer" || t === "aside") return true;
    const role = a.role?.toLowerCase();
    if (role === "navigation" || role === "banner" || role === "contentinfo") return true;
    if (a["aria-hidden"]?.toLowerCase() === "true") return true;
    return false;
  });
}

function convertTableToMarkdown(tableInnerHtml: string, baseUrl: string): string {
  const rows: string[][] = [];
  const rowRe = /<tr\b[^>]*>([\s\S]*?)<\/tr>/gi;
  let rowMatch: RegExpExecArray | null;
  while ((rowMatch = rowRe.exec(tableInnerHtml)) !== null) {
    const cells: string[] = [];
    const cellRe = /<(th|td)\b[^>]*>([\s\S]*?)<\/\1>/gi;
    let cellMatch: RegExpExecArray | null;
    while ((cellMatch = cellRe.exec(rowMatch[1] ?? "")) !== null) {
      const cellHtml = (cellMatch[2] ?? "")
        .replace(/<br\s*\/?>/gi, " ")
        .replace(/<a\b([^>]*)>([\s\S]*?)<\/a>/gi, (_, aRaw: string, inner: string) => {
          const attrs = parseAttributes(aRaw);
          const href = resolveHttpUrl(attrs.href, baseUrl);
          const label = stripTagsToPlain(inner);
          return href && label ? `[${label}](${href})` : label;
        })
        .replace(/<code\b[^>]*>([\s\S]*?)<\/code>/gi, (_, inner: string) => `\`${stripTagsToPlain(inner)}\``);
      cells.push(escapeMarkdownTableCell(stripTagsToPlain(cellHtml)));
    }
    if (cells.some((c) => c.length > 0)) {
      rows.push(cells);
    }
  }
  if (rows.length === 0) return "";
  const colCount = Math.max(...rows.map((r) => r.length));
  if (colCount === 0) return "";
  const pad = (r: string[]) => [...r, ...Array(Math.max(0, colCount - r.length)).fill("")];
  const header = pad(rows[0]!);
  const sep = header.map(() => "---");
  const lines = [
    `| ${header.join(" | ")} |`,
    `| ${sep.join(" | ")} |`,
    ...rows.slice(1).map((r) => `| ${pad(r).join(" | ")} |`),
  ];
  return `\n\n${lines.join("\n")}\n\n`;
}

function convertListToMarkdown(listHtml: string, ordered: boolean, baseUrl: string, links: ParsedWebLink[], seenLinks: Set<string>, depth = 0): string {
  const indent = "  ".repeat(depth);
  let index = 1;
  const items = findBalancedElements(listHtml, (t) => t === "li");
  if (items.length === 0) return "";
  const lines: string[] = [];
  for (const item of items) {
    // 提取内嵌子列表
    let body = item.innerHtml;
    const nestedLists: string[] = [];
    body = removeBalancedElements(body, (t) => t === "ul" || t === "ol");
    const nestedEls = findBalancedElements(item.innerHtml, (t) => t === "ul" || t === "ol");
    for (const nested of nestedEls) {
      // 仅处理直接子列表（避免递归重复提取深层节点）
      if (nested.start >= 0) {
        const rendered = convertListToMarkdown(
          nested.innerHtml,
          nested.tagName === "ol",
          baseUrl,
          links,
          seenLinks,
          depth + 1,
        );
        if (rendered.trim()) nestedLists.push(rendered);
      }
    }
    const text = convertInlineHtmlToMarkdown(body, baseUrl, links, seenLinks)
      .replace(/\s*\n+\s*/g, " ")
      .trim();
    if (text) {
      const prefix = ordered ? `${index++}. ` : "- ";
      lines.push(`${indent}${prefix}${text}`);
    }
    for (const n of nestedLists) {
      lines.push(n);
    }
  }
  return lines.length > 0 ? `\n\n${lines.join("\n")}\n\n` : "";
}

function convertInlineHtmlToMarkdown(
  html: string,
  baseUrl: string,
  links: ParsedWebLink[],
  seenLinks: Set<string>,
): string {
  let out = html;

  // 行内图片（兼容 data-src / data-original / data-actualsrc 懒加载属性）
  out = out.replace(/<img\b([^>]*)>/gi, (_, rawAttr: string) => {
    const attrs = parseAttributes(rawAttr);
    const width = Number.parseInt(attrs.width ?? "", 10);
    const height = Number.parseInt(attrs.height ?? "", 10);
    if ((width === 1 && height === 1) || width === 0 || height === 0) return "";
    const candidate =
      attrs["data-src"] ||
      attrs["data-original"] ||
      attrs["data-actualsrc"] ||
      attrs.src ||
      "";
    const resolved = resolveHttpUrl(candidate, baseUrl);
    if (!resolved) return "";
    const alt = (attrs.alt ?? "").replace(/[\[\]\r\n]+/g, " ").trim();
    return `![${alt}](${resolved})`;
  });

  // 链接（解析相对地址并收集最多 MAX_LINKS 条）
  out = out.replace(/<a\b([^>]*)>([\s\S]*?)<\/a>/gi, (_, rawAttr: string, inner: string) => {
    const attrs = parseAttributes(rawAttr);
    const href = resolveHttpUrl(attrs.href, baseUrl);
    const innerMd = inner
      .replace(/<img\b([^>]*)>/gi, (m) => m)
      .replace(/<code\b[^>]*>([\s\S]*?)<\/code>/gi, (__, c: string) => `\`${decodeHtmlEntities(c.replace(/<[^>]+>/g, "")).trim()}\``)
      .replace(/<[^>]+>/g, "");
    const label = decodeHtmlEntities(innerMd).replace(/\s+/g, " ").trim();
    if (!href) return label;
    if (label && links.length < MAX_LINKS && !seenLinks.has(href)) {
      seenLinks.add(href);
      links.push({ text: label.slice(0, 120), url: href });
    }
    if (!label) return "";
    if (label === href) return href;
    return `[${label}](${href})`;
  });

  // 行内格式
  out = out.replace(/<code\b[^>]*>([\s\S]*?)<\/code>/gi, (_, inner: string) => {
    const code = decodeHtmlEntities(inner.replace(/<[^>]+>/g, "")).replace(/\r?\n/g, " ").trim();
    return code ? `\`${code}\`` : "";
  });
  out = out.replace(/<(strong|b)\b[^>]*>([\s\S]*?)<\/\1>/gi, (_, _t: string, inner: string) => {
    const text = decodeHtmlEntities(inner.replace(/<[^>]+>/g, "")).trim();
    return text ? `**${text}**` : "";
  });
  out = out.replace(/<(em|i)\b[^>]*>([\s\S]*?)<\/\1>/gi, (_, _t: string, inner: string) => {
    const text = decodeHtmlEntities(inner.replace(/<[^>]+>/g, "")).trim();
    return text ? `*${text}*` : "";
  });
  out = out.replace(/<(del|s)\b[^>]*>([\s\S]*?)<\/\1>/gi, (_, _t: string, inner: string) => {
    const text = decodeHtmlEntities(inner.replace(/<[^>]+>/g, "")).trim();
    return text ? `~~${text}~~` : "";
  });
  out = out.replace(/<br\s*\/?>/gi, "\n");
  out = out.replace(/<[^>]+>/g, "");
  return decodeHtmlEntities(out);
}

export function countReadableWords(text: string): number {
  if (!text) return 0;
  const cjkChars = text.match(/[\u3400-\u9fff\uf900-\ufaff\u3040-\u30ff\uac00-\ud7af]/g)?.length ?? 0;
  const nonCjk = text.replace(/[\u3400-\u9fff\uf900-\ufaff\u3040-\u30ff\uac00-\ud7af]/g, " ");
  const latinWords = nonCjk.match(/[A-Za-z0-9]+(?:['’-][A-Za-z0-9]+)*/g)?.length ?? 0;
  return cjkChars + latinWords;
}

function truncateCleanly(markdown: string, maxChars: number): { text: string; truncated: boolean } {
  if (markdown.length <= maxChars) return { text: markdown, truncated: false };
  const slice = markdown.slice(0, maxChars);
  const lastPara = slice.lastIndexOf("\n\n");
  if (lastPara > maxChars * 0.7) {
    return { text: slice.slice(0, lastPara).trimEnd(), truncated: true };
  }
  const lastLine = slice.lastIndexOf("\n");
  if (lastLine > maxChars * 0.7) {
    return { text: slice.slice(0, lastLine).trimEnd(), truncated: true };
  }
  return { text: slice.trimEnd(), truncated: true };
}

function clampMaxChars(raw: number | undefined): number {
  if (typeof raw !== "number" || !Number.isFinite(raw)) return DEFAULT_MAX_CHARS;
  return Math.max(MIN_MAX_CHARS, Math.min(MAX_MAX_CHARS, Math.floor(raw)));
}

function normalizeMarkdownSpacing(md: string): string {
  return md
    .replace(/\r\n/g, "\n")
    .replace(/[ \t]+\n/g, "\n")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}

function buildExcerpt(markdown: string, fallbackDesc: string): string {
  const plain = markdown
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/!\[[^\]]*\]\([^)]*\)/g, " ")
    .replace(/\[([^\]]+)\]\([^)]*\)/g, "$1")
    .replace(/^#{1,6}\s+/gm, "")
    .replace(/[*_`~>|]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  const base = plain || fallbackDesc.trim();
  if (!base) return "";
  return base.length > 240 ? `${base.slice(0, 239)}…` : base;
}

export interface ParseHtmlDocumentOptions {
  readonly maxChars?: number;
  readonly statusCode?: number;
  readonly contentType?: string;
  readonly source?: "server-fetch" | "webview-dom";
  readonly initialUrl?: string;
}

function wrapNativeParsedHtml(
  nativeRes: NativeParsedHtmlResult,
  baseUrl: string,
  opts?: ParseHtmlDocumentOptions,
): ParsedWebPage {
  return {
    url: opts?.initialUrl ?? baseUrl,
    finalUrl: baseUrl,
    title: nativeRes.title,
    siteName: nativeRes.siteName,
    description: nativeRes.description,
    author: nativeRes.author,
    publishedAt: nativeRes.publishedAt,
    imageUrl: nativeRes.imageUrl,
    lang: nativeRes.lang,
    excerpt: nativeRes.excerpt,
    markdown: nativeRes.markdown,
    headings: nativeRes.headings,
    links: nativeRes.links,
    charCount: nativeRes.charCount,
    wordCount: nativeRes.wordCount,
    readingMinutes: nativeRes.readingMinutes,
    truncated: nativeRes.truncated,
    statusCode: opts?.statusCode ?? 200,
    contentType: opts?.contentType ?? "text/html",
    source: opts?.source ?? "server-fetch",
    fetchedAt: new Date().toISOString(),
  };
}

/** 将 HTML 文档解析为结构化元数据与干净的 Markdown 正文（优先走 Rust html5ever 原生内核）。 */
export function parseHtmlDocument(
  rawHtml: string,
  baseUrl: string,
  opts?: ParseHtmlDocumentOptions,
): ParsedWebPage {
  const maxChars = clampMaxChars(opts?.maxChars);
  const nativeRes = nativeWebParseHtml(rawHtml, baseUrl, maxChars);
  if (nativeRes) {
    return wrapNativeParsedHtml(nativeRes, baseUrl, opts);
  }
  return parseHtmlDocumentJsFallback(rawHtml, baseUrl, maxChars, opts);
}

/** 异步解析 HTML 文档（原生内核存在时卸载到 libuv 线程池，不阻塞 Node 事件循环）。 */
export async function parseHtmlDocumentAsync(
  rawHtml: string,
  baseUrl: string,
  opts?: ParseHtmlDocumentOptions,
): Promise<ParsedWebPage> {
  const maxChars = clampMaxChars(opts?.maxChars);
  const nativeRes = await nativeWebParseHtmlAsync(rawHtml, baseUrl, maxChars);
  if (nativeRes) {
    return wrapNativeParsedHtml(nativeRes, baseUrl, opts);
  }
  return parseHtmlDocumentJsFallback(rawHtml, baseUrl, maxChars, opts);
}

function parseHtmlDocumentJsFallback(
  rawHtml: string,
  baseUrl: string,
  maxChars: number,
  opts?: ParseHtmlDocumentOptions,
): ParsedWebPage {
  const meta = extractHeadMetadata(rawHtml, baseUrl);

  // 移除注释与非正文标签
  let working = rawHtml.replace(/<!--[\s\S]*?-->/g, "");
  working = removeBalancedElements(working, (t) =>
    t === "script" ||
    t === "style" ||
    t === "noscript" ||
    t === "template" ||
    t === "svg" ||
    t === "iframe" ||
    t === "object" ||
    t === "embed" ||
    t === "canvas" ||
    t === "head",
  );

  const bodyEls = findBalancedElements(working, (t) => t === "body");
  const bodyHtml = bodyEls[0]?.innerHtml ?? working;
  let mainHtml = selectMainContentHtml(bodyHtml);

  // 二次剔除可能残留在正文容器中的表单/工具条
  mainHtml = removeBalancedElements(mainHtml, (t, a) => {
    if (t === "button" || t === "select" || t === "option" || t === "textarea") return true;
    if (t === "nav" || t === "aside") return true;
    if (a["aria-hidden"]?.toLowerCase() === "true") return true;
    return false;
  });

  const placeholders = new Map<string, string>();
  let placeholderSeq = 0;
  const stashBlock = (content: string): string => {
    const key = `\u0000APSIS_BLOCK_${placeholderSeq++}\u0000`;
    placeholders.set(key, content);
    return `\n\n${key}\n\n`;
  };

  // 保护 <pre> 代码块并识别语言
  const preBlocks = findBalancedElements(mainHtml, (t) => t === "pre");
  if (preBlocks.length > 0) {
    let rebuilt = "";
    let prev = 0;
    for (const pre of preBlocks) {
      if (pre.start < prev) continue;
      rebuilt += mainHtml.slice(prev, pre.start);
      const codeMatch = /<code\b([^>]*)>([\s\S]*?)<\/code>/i.exec(pre.innerHtml);
      const codeAttrs = codeMatch ? parseAttributes(codeMatch[1] ?? "") : {};
      const langSource = `${codeAttrs.class ?? ""} ${pre.attrs.class ?? ""}`;
      const langMatch = /(?:language|lang)-([a-zA-Z0-9_+#.-]+)/i.exec(langSource);
      const lang = (langMatch?.[1] ?? "").toLowerCase();
      const rawCode = (codeMatch ? codeMatch[2] : pre.innerHtml) ?? "";
      const decodedCode = decodeHtmlEntities(
        rawCode.replace(/<br\s*\/?>/gi, "\n").replace(/<[^>]+>/g, ""),
      )
        .replace(/\r\n/g, "\n")
        .replace(/\n+$/, "");
      const fence = decodedCode.includes("```") ? "````" : "```";
      rebuilt += stashBlock(`${fence}${lang}\n${decodedCode}\n${fence}`);
      prev = pre.end;
    }
    rebuilt += mainHtml.slice(prev);
    mainHtml = rebuilt;
  }

  // 保护并转换 <table> 为 GFM 表格
  const tableBlocks = findBalancedElements(mainHtml, (t) => t === "table");
  if (tableBlocks.length > 0) {
    let rebuilt = "";
    let prev = 0;
    for (const tbl of tableBlocks) {
      if (tbl.start < prev) continue;
      rebuilt += mainHtml.slice(prev, tbl.start);
      const tableMd = convertTableToMarkdown(tbl.innerHtml, baseUrl).trim();
      rebuilt += tableMd ? stashBlock(tableMd) : "";
      prev = tbl.end;
    }
    rebuilt += mainHtml.slice(prev);
    mainHtml = rebuilt;
  }

  const headings: string[] = [];
  const links: ParsedWebLink[] = [];
  const seenLinks = new Set<string>();

  // 转换列表（仅顶层 ul/ol，内部递归处理子列表）
  const listBlocks = findBalancedElements(mainHtml, (t) => t === "ul" || t === "ol");
  if (listBlocks.length > 0) {
    let rebuilt = "";
    let prev = 0;
    for (const lst of listBlocks) {
      if (lst.start < prev) continue;
      rebuilt += mainHtml.slice(prev, lst.start);
      const listMd = convertListToMarkdown(
        lst.innerHtml,
        lst.tagName === "ol",
        baseUrl,
        links,
        seenLinks,
      ).trim();
      rebuilt += listMd ? stashBlock(listMd) : "";
      prev = lst.end;
    }
    rebuilt += mainHtml.slice(prev);
    mainHtml = rebuilt;
  }

  // 标题 h1-h6
  mainHtml = mainHtml.replace(/<h([1-6])\b[^>]*>([\s\S]*?)<\/h\1>/gi, (_, levelStr: string, inner: string) => {
    const level = Number.parseInt(levelStr, 10);
    const text = stripTagsToPlain(inner);
    if (!text) return "";
    if (headings.length < MAX_HEADINGS) {
      headings.push(text.slice(0, 120));
    }
    return `\n\n${"#".repeat(level)} ${text}\n\n`;
  });

  // 引用块
  const quoteBlocks = findBalancedElements(mainHtml, (t) => t === "blockquote");
  if (quoteBlocks.length > 0) {
    let rebuilt = "";
    let prev = 0;
    for (const q of quoteBlocks) {
      if (q.start < prev) continue;
      rebuilt += mainHtml.slice(prev, q.start);
      const innerText = convertInlineHtmlToMarkdown(
        q.innerHtml.replace(/<\/?(?:p|div|section|br)\b[^>]*>/gi, "\n"),
        baseUrl,
        links,
        seenLinks,
      );
      const quoted = innerText
        .split("\n")
        .map((line) => line.trim())
        .filter(Boolean)
        .map((line) => `> ${line}`)
        .join("\n");
      rebuilt += quoted ? stashBlock(quoted) : "";
      prev = q.end;
    }
    rebuilt += mainHtml.slice(prev);
    mainHtml = rebuilt;
  }

  // 分割线与块级分隔
  mainHtml = mainHtml.replace(/<hr\b[^>]*>/gi, "\n\n---\n\n");
  mainHtml = mainHtml.replace(/<\/?(?:p|div|section|article|main|header|footer|figure|figcaption|tr|dd|dt|dl)\b[^>]*>/gi, "\n\n");

  let markdown = convertInlineHtmlToMarkdown(mainHtml, baseUrl, links, seenLinks);

  // 还原代码块 / 表格 / 列表 / 引用占位符
  for (const [key, val] of placeholders) {
    markdown = markdown.replaceAll(key, val);
  }
  markdown = normalizeMarkdownSpacing(markdown);

  if (!markdown && meta.description) {
    markdown = meta.description;
  }

  const { text: finalMarkdown, truncated } = truncateCleanly(markdown, maxChars);
  const wordCount = countReadableWords(finalMarkdown);
  const readingMinutes = Math.max(1, Math.ceil(wordCount / 300));

  return {
    url: opts?.initialUrl ?? baseUrl,
    finalUrl: baseUrl,
    title: meta.title,
    siteName: meta.siteName,
    description: meta.description,
    author: meta.author,
    publishedAt: meta.publishedAt,
    imageUrl: meta.imageUrl,
    lang: meta.lang,
    excerpt: buildExcerpt(finalMarkdown, meta.description),
    markdown: finalMarkdown,
    headings,
    links,
    charCount: finalMarkdown.length,
    wordCount,
    readingMinutes,
    truncated,
    statusCode: opts?.statusCode ?? 200,
    contentType: opts?.contentType ?? "text/html",
    source: opts?.source ?? "server-fetch",
    fetchedAt: new Date().toISOString(),
  };
}

function sniffCharset(contentTypeHeader: string | null, rawBytes: Uint8Array): string {
  const fromHeader = /charset\s*=\s*["']?([a-zA-Z0-9._-]+)/i.exec(contentTypeHeader ?? "")?.[1];
  if (fromHeader) {
    const lower = fromHeader.toLowerCase();
    return lower === "gb2312" ? "gbk" : lower;
  }
  const headSample = new TextDecoder("latin1").decode(rawBytes.subarray(0, 4096));
  const metaCharset =
    /<meta[^>]+charset\s*=\s*["']?\s*([a-zA-Z0-9._-]+)/i.exec(headSample)?.[1] ??
    /<meta[^>]+http-equiv\s*=\s*["']content-type["'][^>]+content\s*=\s*["'][^"']*charset=([a-zA-Z0-9._-]+)/i.exec(headSample)?.[1];
  if (metaCharset) {
    const lower = metaCharset.toLowerCase();
    return lower === "gb2312" ? "gbk" : lower;
  }
  return "utf-8";
}

function decodeBodyBytes(rawBytes: Uint8Array, contentTypeHeader: string | null): string {
  const charset = sniffCharset(contentTypeHeader, rawBytes);
  try {
    return new TextDecoder(charset).decode(rawBytes);
  } catch {
    return new TextDecoder("utf-8").decode(rawBytes);
  }
}

async function readResponseWithLimit(res: Response, maxBytes: number): Promise<Uint8Array> {
  const contentLength = Number.parseInt(res.headers.get("content-length") ?? "", 10);
  if (Number.isFinite(contentLength) && contentLength > maxBytes) {
    await res.body?.cancel().catch(() => {});
    throw new WebParseError(413, `网页体积超过上限（${Math.round(maxBytes / 1024 / 1024)}MB）`);
  }
  if (!res.body) {
    const buf = new Uint8Array(await res.arrayBuffer());
    if (buf.byteLength > maxBytes) {
      throw new WebParseError(413, `网页体积超过上限（${Math.round(maxBytes / 1024 / 1024)}MB）`);
    }
    return buf;
  }
  const reader = res.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value) continue;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => {});
        throw new WebParseError(413, `网页体积超过上限（${Math.round(maxBytes / 1024 / 1024)}MB）`);
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return merged;
}

function buildTextPage(
  text: string,
  url: string,
  finalUrl: string,
  opts: {
    readonly maxChars: number;
    readonly statusCode: number;
    readonly contentType: string;
    readonly isJson?: boolean;
  },
): ParsedWebPage {
  const parsedUrl = new URL(finalUrl);
  const hostNoWww = parsedUrl.hostname.replace(/^www\./i, "");
  let body = text.replace(/\r\n/g, "\n").trim();
  let title = hostNoWww;
  const headings: string[] = [];

  if (opts.isJson) {
    try {
      body = `\`\`\`json\n${JSON.stringify(JSON.parse(body), null, 2)}\n\`\`\``;
    } catch {
      body = `\`\`\`json\n${body}\n\`\`\``;
    }
    title = `${hostNoWww}${parsedUrl.pathname === "/" ? "" : parsedUrl.pathname}`.slice(0, 120);
  } else {
    const firstHeading = /^#\s+(.+)$/m.exec(body)?.[1]?.trim();
    if (firstHeading) title = firstHeading.slice(0, 160);
    for (const line of body.split("\n")) {
      const m = /^#{1,6}\s+(.+)$/.exec(line.trim());
      if (m?.[1] && headings.length < MAX_HEADINGS) {
        headings.push(m[1].trim().slice(0, 120));
      }
    }
  }

  const { text: finalMarkdown, truncated } = truncateCleanly(body, opts.maxChars);
  const wordCount = countReadableWords(finalMarkdown);
  return {
    url,
    finalUrl,
    title,
    siteName: hostNoWww,
    description: "",
    author: "",
    publishedAt: "",
    imageUrl: "",
    lang: "",
    excerpt: buildExcerpt(finalMarkdown, ""),
    markdown: finalMarkdown,
    headings,
    links: [],
    charCount: finalMarkdown.length,
    wordCount,
    readingMinutes: Math.max(1, Math.ceil(wordCount / 300)),
    truncated,
    statusCode: opts.statusCode,
    contentType: opts.contentType,
    source: "server-fetch",
    fetchedAt: new Date().toISOString(),
  };
}

/**
 * 抓取并解析指定网页（或直接解析客户端 WebView 传回的渲染后 HTML DOM）。
 */
export async function parseWebPage(input: {
  readonly url: string;
  readonly html?: string | null;
  readonly maxChars?: number;
  readonly selfPort?: number;
  readonly timeoutMs?: number;
  readonly maxBytes?: number;
}): Promise<ParsedWebPage> {
  const initialUrl = validateWebParseUrl(input.url, input.selfPort ?? 0);
  const maxChars = clampMaxChars(input.maxChars);

  if (typeof input.html === "string" && input.html.trim().length > 0) {
    if (input.html.length > MAX_INLINE_HTML_CHARS) {
      throw new WebParseError(413, "传入的页面 DOM 内容过大，超出解析上限");
    }
    return await parseHtmlDocumentAsync(input.html, initialUrl.toString(), {
      maxChars,
      statusCode: 200,
      contentType: "text/html",
      source: "webview-dom",
      initialUrl: initialUrl.toString(),
    });
  }

  const timeoutMs = input.timeoutMs ?? DEFAULT_TIMEOUT_MS;
  const maxBytes = input.maxBytes ?? DEFAULT_MAX_BYTES;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);

  try {
    let currentUrl = initialUrl;
    let res: Response | null = null;
    for (let hop = 0; hop <= MAX_REDIRECTS; hop++) {
      res = await fetch(currentUrl.toString(), {
        method: "GET",
        redirect: "manual",
        signal: controller.signal,
        headers: {
          "user-agent": BROWSER_USER_AGENT,
          accept: "text/html,application/xhtml+xml,text/markdown,text/plain,application/json;q=0.9,*/*;q=0.8",
          "accept-language": "zh-CN,zh;q=0.9,en;q=0.8",
        },
      });
      if (res.status >= 300 && res.status < 400) {
        const location = res.headers.get("location")?.trim();
        await res.body?.cancel().catch(() => {});
        if (!location) {
          throw new WebParseError(502, `网页重定向缺少目标地址（HTTP ${res.status}）`);
        }
        if (hop === MAX_REDIRECTS) {
          throw new WebParseError(502, "网页重定向次数过多");
        }
        let nextRaw: string;
        try {
          nextRaw = new URL(location, currentUrl.toString()).toString();
        } catch {
          throw new WebParseError(502, "网页重定向地址无效");
        }
        currentUrl = validateWebParseUrl(nextRaw, input.selfPort ?? 0);
        continue;
      }
      break;
    }

    if (!res) {
      throw new WebParseError(502, "未能获取网页响应");
    }
    if (!res.ok) {
      await res.body?.cancel().catch(() => {});
      throw new WebParseError(502, `目标网页返回异常状态：HTTP ${res.status}`);
    }

    const contentTypeHeader = res.headers.get("content-type");
    const mime = (contentTypeHeader?.split(";")[0]?.trim().toLowerCase() ?? "");
    const clearlySupportedMime =
      !mime ||
      mime === "text/html" ||
      mime === "application/xhtml+xml" ||
      mime === "application/json" ||
      mime.endsWith("+json") ||
      mime === "text/markdown" ||
      mime === "text/plain" ||
      mime === "text/csv" ||
      mime === "application/xml" ||
      mime === "text/xml";
    if (!clearlySupportedMime) {
      await res.body?.cancel().catch(() => {});
      throw new WebParseError(415, `暂不支持解析该内容类型：${mime}`);
    }
    const rawBytes = await readResponseWithLimit(res, maxBytes);
    const decoded = decodeBodyBytes(rawBytes, contentTypeHeader);

    const looksLikeHtml =
      mime === "text/html" ||
      mime === "application/xhtml+xml" ||
      (!mime && /<!doctype\s+html|<html\b|<body\b/i.test(decoded.slice(0, 2048)));

    if (looksLikeHtml) {
      return await parseHtmlDocumentAsync(decoded, currentUrl.toString(), {
        maxChars,
        statusCode: res.status,
        contentType: mime || "text/html",
        source: "server-fetch",
        initialUrl: initialUrl.toString(),
      });
    }

    if (mime === "application/json" || mime.endsWith("+json")) {
      return buildTextPage(decoded, initialUrl.toString(), currentUrl.toString(), {
        maxChars,
        statusCode: res.status,
        contentType: mime,
        isJson: true,
      });
    }

    if (
      mime === "text/markdown" ||
      mime === "text/plain" ||
      mime === "text/csv" ||
      mime === "application/xml" ||
      mime === "text/xml"
    ) {
      return buildTextPage(decoded, initialUrl.toString(), currentUrl.toString(), {
        maxChars,
        statusCode: res.status,
        contentType: mime,
      });
    }

    throw new WebParseError(415, `暂不支持解析该内容类型：${mime || "unknown"}`);
  } catch (err) {
    if (err instanceof WebParseError) throw err;
    if (err instanceof Error && err.name === "AbortError") {
      throw new WebParseError(504, "抓取网页超时，请稍后重试或先在浏览器打开");
    }
    throw new WebParseError(502, `抓取网页失败：${err instanceof Error ? err.message : String(err)}`);
  } finally {
    clearTimeout(timer);
  }
}
