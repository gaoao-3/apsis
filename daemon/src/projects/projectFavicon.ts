import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

/** 宿主机项目 Favicon 自动探测（Wave P1-B）：只读探测、路径防越界、体积上限与 5 分钟 TTL 缓存。 */

export const MAX_PROJECT_FAVICON_BYTES = 256 * 1024;
const FAVICON_CACHE_TTL_MS = 5 * 60 * 1000;

export interface ResolvedProjectFavicon {
  readonly filePath: string;
  readonly mimeType: string;
  readonly bytes: Buffer;
  readonly etag: string;
}

interface FaviconCacheEntry {
  readonly expiresAt: number;
  readonly filePath: string | null;
  readonly mimeType: string | null;
}

const MIME_BY_EXT: Readonly<Record<string, string>> = {
  ".png": "image/png",
  ".webp": "image/webp",
  ".svg": "image/svg+xml",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".ico": "image/x-icon",
};

// 优先探测高分 PNG / WebP / SVG（移动端 Coil 3 + AndroidSVG 清晰度最佳），ICO 兜底
const FAVICON_CANDIDATES: readonly string[] = [
  "favicon.svg",
  "favicon.png",
  "favicon.webp",
  "public/favicon.svg",
  "public/favicon.png",
  "public/apple-touch-icon.png",
  "public/favicon.webp",
  "apps/web/public/favicon.svg",
  "apps/web/public/favicon.png",
  "apps/web/public/apple-touch-icon.png",
  "apps/mobile/assets/icon.png",
  "apps/mobile/assets/images/icon.png",
  "apps/desktop/resources/icon.png",
  "app/icon.svg",
  "app/icon.png",
  "src/app/icon.svg",
  "src/app/icon.png",
  "src/favicon.svg",
  "src/favicon.png",
  "assets/icon.png",
  "assets/favicon.png",
  "assets/favicon.svg",
  "icon.png",
  "src-tauri/icons/128x128.png",
  "android/app/src/main/res/mipmap-xxhdpi/ic_launcher_round.webp",
  "android/app/src/main/res/mipmap-xxhdpi/ic_launcher.webp",
  "android/app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
  "android/app/src/main/res/mipmap-xhdpi/ic_launcher.png",
  "favicon.ico",
  "public/favicon.ico",
  "apps/web/public/favicon.ico",
  "app/favicon.ico",
  "src/favicon.ico",
];

const HTML_INDEX_CANDIDATES: readonly string[] = [
  "index.html",
  "public/index.html",
  "apps/web/index.html",
];

const HTML_ICON_LINK_RE =
  /<link\b[^>]*\brel\s*=\s*["'][^"']*(?:apple-touch-icon|icon)[^"']*["'][^>]*>/gi;
const HTML_HREF_RE = /\bhref\s*=\s*["']([^"']+)["']/i;

const probeCache = new Map<string, FaviconCacheEntry>();

export function clearProjectFaviconCache(): void {
  probeCache.clear();
}

function isPathInsideRoot(realRoot: string, realCandidate: string): boolean {
  const rel = path.relative(realRoot, realCandidate);
  return rel !== "" && !rel.startsWith("..") && !path.isAbsolute(rel);
}

function validateCandidateFile(
  realRoot: string,
  candidatePath: string,
): { filePath: string; mimeType: string } | null {
  try {
    const ext = path.extname(candidatePath).toLowerCase();
    const mimeType = MIME_BY_EXT[ext];
    if (!mimeType) return null;
    if (!fs.existsSync(candidatePath)) return null;
    const realFile = fs.realpathSync(candidatePath);
    if (!isPathInsideRoot(realRoot, realFile)) return null;
    const stat = fs.statSync(realFile);
    if (!stat.isFile() || stat.size <= 0 || stat.size > MAX_PROJECT_FAVICON_BYTES) return null;
    return { filePath: realFile, mimeType };
  } catch {
    return null;
  }
}

function probeFromHtmlIndex(realRoot: string): { filePath: string; mimeType: string } | null {
  for (const relHtml of HTML_INDEX_CANDIDATES) {
    const htmlPath = path.join(realRoot, relHtml);
    try {
      if (!fs.existsSync(htmlPath)) continue;
      const realHtml = fs.realpathSync(htmlPath);
      if (!isPathInsideRoot(realRoot, realHtml)) continue;
      const stat = fs.statSync(realHtml);
      if (!stat.isFile() || stat.size > 128 * 1024) continue;
      const html = fs.readFileSync(realHtml, "utf8");
      const baseDir = path.dirname(realHtml);
      const matches = html.match(HTML_ICON_LINK_RE);
      if (!matches) continue;
      for (const tag of matches) {
        const hrefMatch = HTML_HREF_RE.exec(tag);
        const rawHref = hrefMatch?.[1]?.trim();
        if (!rawHref || /^(?:https?:|data:|\/\/)/i.test(rawHref)) continue;
        const cleanHref = rawHref.split(/[?#]/)[0] ?? "";
        if (!cleanHref) continue;
        const attempts = cleanHref.startsWith("/")
          ? [
              path.join(baseDir, "public", cleanHref.slice(1)),
              path.join(baseDir, cleanHref.slice(1)),
              path.join(realRoot, "public", cleanHref.slice(1)),
              path.join(realRoot, cleanHref.slice(1)),
            ]
          : [path.resolve(baseDir, cleanHref)];
        for (const attempt of attempts) {
          const hit = validateCandidateFile(realRoot, attempt);
          if (hit) return hit;
        }
      }
    } catch {
      // ignore unreadable html
    }
  }
  return null;
}

function probeFaviconMeta(rootPath: string, nowMs = Date.now()): { filePath: string; mimeType: string } | null {
  const trimmed = rootPath.trim();
  if (!trimmed) return null;
  const cached = probeCache.get(trimmed);
  if (cached && cached.expiresAt > nowMs) {
    return cached.filePath && cached.mimeType
      ? { filePath: cached.filePath, mimeType: cached.mimeType }
      : null;
  }

  let realRoot: string;
  try {
    realRoot = fs.realpathSync(trimmed);
    if (!fs.statSync(realRoot).isDirectory()) {
      probeCache.set(trimmed, { expiresAt: nowMs + FAVICON_CACHE_TTL_MS, filePath: null, mimeType: null });
      return null;
    }
  } catch {
    probeCache.set(trimmed, { expiresAt: nowMs + FAVICON_CACHE_TTL_MS, filePath: null, mimeType: null });
    return null;
  }

  let found: { filePath: string; mimeType: string } | null = null;
  for (const rel of FAVICON_CANDIDATES) {
    found = validateCandidateFile(realRoot, path.join(realRoot, rel));
    if (found) break;
  }
  if (!found) {
    found = probeFromHtmlIndex(realRoot);
  }

  probeCache.set(trimmed, {
    expiresAt: nowMs + FAVICON_CACHE_TTL_MS,
    filePath: found?.filePath ?? null,
    mimeType: found?.mimeType ?? null,
  });
  return found;
}

export function hasProjectFavicon(rootPath: string, nowMs = Date.now()): boolean {
  return probeFaviconMeta(rootPath, nowMs) !== null;
}

export function resolveProjectFavicon(rootPath: string, nowMs = Date.now()): ResolvedProjectFavicon | null {
  const meta = probeFaviconMeta(rootPath, nowMs);
  if (!meta) return null;
  try {
    const bytes = fs.readFileSync(meta.filePath);
    if (bytes.length === 0 || bytes.length > MAX_PROJECT_FAVICON_BYTES) {
      probeCache.delete(rootPath.trim());
      return null;
    }
    const etag = `"${crypto.createHash("sha1").update(bytes).digest("hex").slice(0, 16)}"`;
    return {
      filePath: meta.filePath,
      mimeType: meta.mimeType,
      bytes,
      etag,
    };
  } catch {
    probeCache.delete(rootPath.trim());
    return null;
  }
}
