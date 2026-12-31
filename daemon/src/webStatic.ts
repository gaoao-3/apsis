import type { Hono } from "hono";
import fs from "node:fs";
import path from "node:path";

const MIME_TYPES: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".mjs": "application/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".gif": "image/gif",
  ".ico": "image/x-icon",
  ".json": "application/json; charset=utf-8",
  ".woff": "font/woff",
  ".woff2": "font/woff2",
  ".ttf": "font/ttf",
  ".wasm": "application/wasm",
  ".txt": "text/plain; charset=utf-8",
};

export interface StaticFileMatch {
  readonly filePath: string;
  readonly contentType: string;
  readonly cacheControl: string;
  readonly isFallbackHtml: boolean;
}

export function defaultWebDistDir(): string {
  const envDir = process.env.APSIS_WEB_DIST_DIR?.trim() || process.env.KEYCODE_WEB_DIST_DIR?.trim();
  if (envDir) return path.resolve(envDir);
  return path.resolve(import.meta.dirname, "../../web/dist");
}

/**
 * 纯路径解析器：阻断路径穿越，区分静态资源与 SPA 路由回退，绝不拦截 /api/*、/ws、/health。
 */
export function resolveWebStaticFile(distDir: string, rawPath: string): StaticFileMatch | null {
  if (
    rawPath === "/health" ||
    rawPath === "/ws" ||
    rawPath === "/api" ||
    rawPath.startsWith("/api/")
  ) {
    return null;
  }
  const absRoot = path.resolve(distDir);
  if (!fs.existsSync(absRoot)) return null;

  let decoded: string;
  try {
    decoded = decodeURIComponent(rawPath);
  } catch {
    return null;
  }
  if (decoded.includes("\0")) return null;

  const trimmed = decoded.replace(/^\/+/, "");
  const indexHtml = path.join(absRoot, "index.html");

  if (trimmed.length > 0) {
    const candidate = path.resolve(absRoot, trimmed);
    if (candidate !== absRoot && !candidate.startsWith(absRoot + path.sep)) {
      return null;
    }
    try {
      const stat = fs.statSync(candidate);
      if (stat.isFile()) {
        const ext = path.extname(candidate).toLowerCase();
        const isHashedAsset = trimmed.startsWith("assets/");
        return {
          filePath: candidate,
          contentType: MIME_TYPES[ext] ?? "application/octet-stream",
          cacheControl: isHashedAsset
            ? "public, max-age=31536000, immutable"
            : ext === ".html"
              ? "no-cache"
              : "public, max-age=3600",
          isFallbackHtml: false,
        };
      }
    } catch {
      // fall through to SPA check
    }
    // 带扩展名的不存在静态资源返回 null（交由 404），避免损坏 JS/CSS MIME 类型
    if (path.extname(trimmed) !== "") {
      return null;
    }
  }

  try {
    if (fs.statSync(indexHtml).isFile()) {
      return {
        filePath: indexHtml,
        contentType: "text/html; charset=utf-8",
        cacheControl: "no-cache",
        isFallbackHtml: true,
      };
    }
  } catch {
    return null;
  }
  return null;
}

/**
 * 将 web/dist 静态构建产物直接挂载到 Apsis Daemon 同端口（零 CORS、开箱即用）。
 */
export function registerWebStaticRoutes(app: Hono, distDir: string = defaultWebDistDir()): void {
  app.use("*", async (c, next) => {
    if (c.req.method !== "GET" && c.req.method !== "HEAD") {
      await next();
      return;
    }
    const reqPath = c.req.path;
    if (reqPath === "/health" || reqPath === "/ws" || reqPath === "/api" || reqPath.startsWith("/api/")) {
      await next();
      return;
    }

    const match = resolveWebStaticFile(distDir, reqPath);
    if (!match) {
      await next();
      return;
    }

    const body = c.req.method === "HEAD" ? null : fs.readFileSync(match.filePath);
    return new Response(body, {
      status: 200,
      headers: {
        "Content-Type": match.contentType,
        "Cache-Control": match.cacheControl,
        "X-Content-Type-Options": "nosniff",
      },
    });
  });
}
