import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

export interface ListeningSocketInfo {
  readonly port: number;
  readonly host: string;
  readonly pid: number | null;
  readonly processName: string;
}

export interface DiscoveredLocalServer {
  readonly port: number;
  readonly url: string;
  readonly processName: string;
  readonly pid: number | null;
  readonly cwd: string | null;
  readonly projectName: string | null;
  readonly title: string | null;
  readonly statusCode: number;
  readonly contentType: string | null;
}

export const PREVIEW_COOKIE_NAME = "apsis_preview_token";

/**
 * 短期只读预览令牌仓库（`pv_...`）：
 * - 严格限定仅可访问 `/api/preview/proxy/*` 与同源静态子资源兜底，绝不授予主设备 `/api/*` 权限；
 * - 使用常量时间比对并按 TTL 自动淘汰，杜绝主设备 `kc_...` 长期凭证暴露给被代理网页。
 */
export class PreviewTokenStore {
  private readonly tokens = new Map<string, number>();
  private readonly ttlMs: number;
  private readonly maxTokens: number;

  constructor(opts?: { readonly ttlMs?: number; readonly maxTokens?: number }) {
    this.ttlMs = opts?.ttlMs ?? 4 * 60 * 60 * 1000;
    this.maxTokens = opts?.maxTokens ?? 128;
  }

  mint(nowMs: number = Date.now()): { readonly token: string; readonly expiresAt: string } {
    this.prune(nowMs);
    const token = `pv_${crypto.randomBytes(24).toString("hex")}`;
    const expiresAtMs = nowMs + this.ttlMs;
    this.tokens.set(token, expiresAtMs);
    while (this.tokens.size > this.maxTokens) {
      const oldest = this.tokens.keys().next().value;
      if (!oldest) break;
      this.tokens.delete(oldest);
    }
    return { token, expiresAt: new Date(expiresAtMs).toISOString() };
  }

  verify(candidate: string | null | undefined, nowMs: number = Date.now()): boolean {
    if (!candidate || !candidate.startsWith("pv_")) return false;
    this.prune(nowMs);
    const candBuf = Buffer.from(candidate, "utf8");
    let matched = false;
    for (const [stored, exp] of this.tokens) {
      if (exp <= nowMs) continue;
      const storedBuf = Buffer.from(stored, "utf8");
      if (storedBuf.length === candBuf.length && crypto.timingSafeEqual(storedBuf, candBuf)) {
        matched = true;
      }
    }
    return matched;
  }

  private prune(nowMs: number): void {
    for (const [tok, exp] of this.tokens) {
      if (exp <= nowMs) this.tokens.delete(tok);
    }
  }
}

const IGNORED_PROCESS_NAMES = new Set([
  "sshd",
  "cupsd",
  "systemd-resolve",
  "systemd-resolved",
  "tailscaled",
  "dockerd",
  "containerd",
  "dbus-daemon",
  "postgres",
  "mysqld",
  "mariadbd",
  "redis-server",
  "mongod",
  "avahi-daemon",
  "rpcbind",
  "dnsmasq",
  "system",
  "svchost",
  "lsass",
  "services",
  "spoolsv",
  "wininit",
]);

const IGNORED_PORTS = new Set([
  22, 25, 53, 80, 111, 443, 631, 2375, 2376, 3306, 5353, 5432, 6379, 7890, 7891, 9090, 9222, 11211, 27017,
]);

/** 禁止通过预览代理访问的宿主机敏感服务/数据库/代理管理端口（防止同源 SSRF）。 */
export const BLOCKED_PROXY_PORTS: ReadonlySet<number> = IGNORED_PORTS;

const HOP_BY_HOP_HEADERS = new Set([
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
  "host",
  "content-length",
  "accept-encoding",
  "authorization",
]);

const STRIP_RESPONSE_HEADERS = new Set([
  "connection",
  "keep-alive",
  "transfer-encoding",
  "content-encoding",
  "content-length",
  "x-frame-options",
  "content-security-policy",
  "content-security-policy-report-only",
]);

function isLocalBindHost(host: string): boolean {
  const h = host.trim().toLowerCase().replace(/^\[|\]$/g, "");
  return (
    h === "127.0.0.1" ||
    h === "::1" ||
    h === "0.0.0.0" ||
    h === "::" ||
    h === "*" ||
    h === "localhost"
  );
}

/** 解析 `ss -tlnpH` 输出，提取本地监听端口与进程信息。 */
export function parseSsListeners(stdout: string): ListeningSocketInfo[] {
  const byPort = new Map<number, ListeningSocketInfo>();
  for (const rawLine of stdout.split("\n")) {
    const line = rawLine.trim();
    if (!line) continue;
    const cols = line.split(/\s+/);
    // ss -tlnpH: State Recv-Q Send-Q LocalAddress:Port PeerAddress:Port [Process]
    if (cols.length < 5) continue;
    const localAddr = cols[3] ?? "";
    const lastColon = localAddr.lastIndexOf(":");
    if (lastColon <= 0) continue;
    const host = localAddr.slice(0, lastColon).replace(/%[^%]+$/, "");
    const port = Number.parseInt(localAddr.slice(lastColon + 1), 10);
    if (!Number.isInteger(port) || port < 1024 || port > 65535) continue;
    if (!isLocalBindHost(host)) continue;

    const procCol = cols.slice(5).join(" ");
    const nameMatch = /\(\("([^"]+)"/.exec(procCol);
    const pidMatch = /pid=(\d+)/.exec(procCol);
    const processName = (nameMatch?.[1] ?? "server").trim();
    const pid = pidMatch ? Number.parseInt(pidMatch[1]!, 10) : null;

    const prev = byPort.get(port);
    if (!prev || (prev.pid === null && pid !== null)) {
      byPort.set(port, { port, host, pid, processName });
    }
  }
  return [...byPort.values()].sort((a, b) => a.port - b.port);
}

/** 解析 Windows `tasklist /FO CSV /NH` 输出，建立 `pid -> processName` 映射。 */
export function parseWindowsTasklistCsv(stdout: string): Map<number, string> {
  const map = new Map<number, string>();
  for (const rawLine of stdout.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || !line.startsWith('"')) continue;
    const match = /^"([^"]+)","(\d+)"/.exec(line);
    if (!match?.[1] || !match[2]) continue;
    const pid = Number.parseInt(match[2], 10);
    if (!Number.isInteger(pid) || pid <= 0) continue;
    const name = match[1].trim().replace(/\.exe$/i, "");
    if (name) map.set(pid, name);
  }
  return map;
}

/** 解析 Windows `netstat -ano` 输出，提取本地监听 TCP 端口与进程名。 */
export function parseWindowsNetstatListeners(
  stdout: string,
  pidNames?: ReadonlyMap<number, string>,
): ListeningSocketInfo[] {
  const byPort = new Map<number, ListeningSocketInfo>();
  for (const rawLine of stdout.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;
    const cols = line.split(/\s+/);
    if (cols.length < 5) continue;
    if ((cols[0] ?? "").toUpperCase() !== "TCP") continue;
    const state = (cols[3] ?? "").toUpperCase();
    if (state !== "LISTENING" && state !== "侦听") continue;

    const localAddr = cols[1] ?? "";
    const lastColon = localAddr.lastIndexOf(":");
    if (lastColon <= 0) continue;
    const host = localAddr.slice(0, lastColon).replace(/%[^%]+$/, "");
    const port = Number.parseInt(localAddr.slice(lastColon + 1), 10);
    if (!Number.isInteger(port) || port < 1024 || port > 65535) continue;
    if (!isLocalBindHost(host)) continue;

    const rawPid = Number.parseInt(cols[4] ?? "", 10);
    const pid = Number.isInteger(rawPid) && rawPid > 0 ? rawPid : null;
    const processName = (pid !== null ? pidNames?.get(pid) : undefined) ?? "server";

    const prev = byPort.get(port);
    if (!prev || (prev.pid === null && pid !== null) || (prev.processName === "server" && processName !== "server")) {
      byPort.set(port, { port, host, pid, processName });
    }
  }
  return [...byPort.values()].sort((a, b) => a.port - b.port);
}

function readProcessCwd(pid: number | null): { cwd: string | null; projectName: string | null } {
  if (process.platform !== "linux") return { cwd: null, projectName: null };
  if (!pid || !Number.isInteger(pid) || pid <= 0) return { cwd: null, projectName: null };
  try {
    const cwd = fs.readlinkSync(`/proc/${pid}/cwd`);
    const base = path.basename(cwd);
    return {
      cwd,
      projectName: base && base !== "/" ? base : null,
    };
  } catch {
    return { cwd: null, projectName: null };
  }
}

function extractHtmlTitle(html: string): string | null {
  const match = /<title[^>]*>([\s\S]*?)<\/title>/i.exec(html);
  if (!match?.[1]) return null;
  const cleaned = match[1]
    .replace(/&amp;/gi, "&")
    .replace(/&lt;/gi, "<")
    .replace(/&gt;/gi, ">")
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
    .replace(/\s+/g, " ")
    .trim();
  if (!cleaned) return null;
  return cleaned.length > 80 ? `${cleaned.slice(0, 79)}…` : cleaned;
}

function runWindowsNetstatListeners(): Promise<ListeningSocketInfo[]> {
  const execText = (bin: string, args: string[]): Promise<string> =>
    new Promise((resolve) => {
      execFile(
        bin,
        args,
        { timeout: 2_500, maxBuffer: 4 * 1024 * 1024, windowsHide: true },
        (err, stdout) => {
          if (err) {
            resolve("");
            return;
          }
          resolve(String(stdout ?? ""));
        },
      );
    });
  return Promise.all([
    execText("netstat", ["-ano"]),
    execText("tasklist", ["/FO", "CSV", "/NH"]),
  ]).then(([netstatOut, tasklistOut]) => {
    const pidNames = parseWindowsTasklistCsv(tasklistOut);
    return parseWindowsNetstatListeners(netstatOut, pidNames);
  });
}

function runSsListeners(): Promise<ListeningSocketInfo[]> {
  return new Promise((resolve) => {
    execFile("ss", ["-tlnpH"], { timeout: 2_500, maxBuffer: 2 * 1024 * 1024 }, (err, stdout) => {
      if (err) {
        resolve([]);
        return;
      }
      resolve(parseSsListeners(String(stdout ?? "")));
    });
  });
}

async function probeLocalHttpServer(
  sock: ListeningSocketInfo,
  timeoutMs: number,
): Promise<DiscoveredLocalServer | null> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(`http://127.0.0.1:${sock.port}/`, {
      method: "GET",
      redirect: "manual",
      signal: controller.signal,
      headers: {
        accept: "text/html,application/xhtml+xml,*/*;q=0.8",
        "user-agent": "Apsis-Preview-Probe/1.0",
      },
    });
    const contentType = res.headers.get("content-type")?.split(";")[0]?.trim() ?? null;
    let title: string | null = null;
    if (contentType && contentType.toLowerCase().includes("html")) {
      const text = (await res.text().catch(() => "")).slice(0, 16_384);
      title = extractHtmlTitle(text);
    } else {
      await res.body?.cancel().catch(() => {});
    }
    const { cwd, projectName } = readProcessCwd(sock.pid);
    return {
      port: sock.port,
      url: `http://localhost:${sock.port}`,
      processName: sock.processName,
      pid: sock.pid,
      cwd,
      projectName,
      title,
      statusCode: res.status,
      contentType,
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

export async function discoverLocalWebServers(opts?: {
  readonly selfPort?: number;
  readonly timeoutMs?: number;
}): Promise<DiscoveredLocalServer[]> {
  const selfPort = opts?.selfPort ?? 0;
  const timeoutMs = opts?.timeoutMs ?? 500;
  const sockets =
    process.platform === "win32"
      ? await runWindowsNetstatListeners()
      : await runSsListeners();
  const candidates = sockets.filter((sock) => {
    if (sock.port === selfPort) return false;
    if (IGNORED_PORTS.has(sock.port)) return false;
    const normalizedName = sock.processName.toLowerCase().replace(/\.exe$/i, "");
    if (IGNORED_PROCESS_NAMES.has(normalizedName)) return false;
    return true;
  });

  const probed = await Promise.all(candidates.map((s) => probeLocalHttpServer(s, timeoutMs)));
  return probed
    .filter((item): item is DiscoveredLocalServer => item !== null)
    .sort((a, b) => a.port - b.port);
}

export function extractPreviewRefererPort(refererHeader: string | undefined): number | null {
  if (!refererHeader) return null;
  try {
    const u = new URL(refererHeader);
    const match = /^\/api\/preview\/proxy\/(\d+)(?:\/|$)/.exec(u.pathname);
    if (!match?.[1]) return null;
    const port = Number.parseInt(match[1], 10);
    return Number.isInteger(port) && port >= 1024 && port <= 65535 ? port : null;
  } catch {
    return null;
  }
}

export function extractPreviewCookieToken(cookieHeader: string | undefined): string | null {
  if (!cookieHeader) return null;
  for (const part of cookieHeader.split(";")) {
    const eq = part.indexOf("=");
    if (eq <= 0) continue;
    const name = part.slice(0, eq).trim();
    if (name === PREVIEW_COOKIE_NAME) {
      const val = part.slice(eq + 1).trim();
      return val ? decodeURIComponent(val) : null;
    }
  }
  return null;
}

function stripPreviewCookie(cookieHeader: string): string {
  return cookieHeader
    .split(";")
    .map((p) => p.trim())
    .filter((p) => p && !p.startsWith(`${PREVIEW_COOKIE_NAME}=`))
    .join("; ");
}

/**
 * 为通过 `/api/preview/proxy/:port` 访问的本地开发页重写根相对路径，
 * 并注入轻量 fetch/XHR 路径补丁，使 Vite/Next/React 等 SPA 子资源与接口调用无缝工作。
 */
export function rewriteHtmlForProxy(html: string, proxyPrefix: string): string {
  const cleanPrefix = proxyPrefix.replace(/\/+$/, "");
  const escapedPrefix = cleanPrefix.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  const alreadyPrefixedRe = new RegExp(`^${escapedPrefix}(?:/|$)`);

  // 重写 src="/...", href="/...", action="/...", poster="/..."（跳过 "//..." 协议相对与已带前缀路径）
  let out = html.replace(
    /(\b(?:src|href|action|poster)\s*=\s*)(["'])(\/(?!\/)[^"']*)\2/gi,
    (_m, attr: string, quote: string, target: string) => {
      if (alreadyPrefixedRe.test(target)) return `${attr}${quote}${target}${quote}`;
      return `${attr}${quote}${cleanPrefix}${target}${quote}`;
    },
  );

  // 注入轻量 fetch / XHR / DOM 动态属性（img.src / script.src / link.href / setAttribute）根路径重写脚本，
  // 保证 React/Vue/Vite SPA 动态加载的图片、头像、静态资源与 API 全部走同一代理前缀
  const shim = `<script data-apsis-proxy>(function(){if(window.__apsisProxyShim)return;window.__apsisProxyShim=1;var P=${JSON.stringify(cleanPrefix)};function rw(u){if(typeof u!=="string")return u;if(u.indexOf(P+"/")===0||u===P)return u;if(u.length>0&&u[0]==="/"&&u[1]!=="/")return P+u;return u;}var f=window.fetch;if(typeof f==="function"){window.fetch=function(i,n){if(typeof i==="string")return f.call(this,rw(i),n);if(i&&typeof i.url==="string"){var next=rw(i.url);if(next!==i.url)return f.call(this,new Request(next,i),n);}return f.call(this,i,n);};}var xo=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(m,u){var args=Array.prototype.slice.call(arguments);if(typeof u==="string")args[1]=rw(u);return xo.apply(this,args);};var sa=Element.prototype.setAttribute;Element.prototype.setAttribute=function(k,v){if(typeof k==="string"&&typeof v==="string"){var lk=k.toLowerCase();if(lk==="src"||lk==="href"||lk==="poster"||lk==="action")v=rw(v);}return sa.call(this,k,v);};function patchProp(proto,prop){try{var d=Object.getOwnPropertyDescriptor(proto,prop);if(d&&d.set){Object.defineProperty(proto,prop,{configurable:true,enumerable:d.enumerable,get:d.get,set:function(v){return d.set.call(this,typeof v==="string"?rw(v):v);}});}}catch(e){}}if(typeof HTMLImageElement!=="undefined")patchProp(HTMLImageElement.prototype,"src");if(typeof HTMLScriptElement!=="undefined")patchProp(HTMLScriptElement.prototype,"src");if(typeof HTMLLinkElement!=="undefined")patchProp(HTMLLinkElement.prototype,"href");if(typeof HTMLMediaElement!=="undefined")patchProp(HTMLMediaElement.prototype,"src");})();</script>`;

  const headRe = /<head\b[^>]*>/i;
  if (headRe.test(out)) {
    out = out.replace(headRe, (m) => `${m}${shim}`);
  } else {
    out = `${shim}${out}`;
  }
  return out;
}

function rewriteProxyRedirectLocation(location: string, port: number, proxyPrefix: string): string {
  const trimmed = location.trim();
  if (!trimmed) return location;
  if (trimmed.startsWith(`${proxyPrefix}/`) || trimmed === proxyPrefix) return trimmed;
  if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
    return `${proxyPrefix}${trimmed}`;
  }
  try {
    const u = new URL(trimmed);
    const isLocal = u.hostname === "localhost" || u.hostname === "127.0.0.1" || u.hostname === "0.0.0.0";
    const targetPort = u.port ? Number.parseInt(u.port, 10) : u.protocol === "https:" ? 443 : 80;
    if (isLocal && targetPort === port) {
      return `${proxyPrefix}${u.pathname}${u.search}${u.hash}`;
    }
  } catch {
    // keep as-is
  }
  return location;
}

export async function proxyLoopbackRequest(
  req: Request,
  port: number,
  upstreamPathWithQuery: string,
  opts: { readonly selfPort: number; readonly authToken?: string | null },
): Promise<Response> {
  if (!Number.isInteger(port) || port < 1024 || port > 65535) {
    return new Response(JSON.stringify({ error: "仅允许代理 1024-65535 范围的本机端口" }), {
      status: 400,
      headers: { "content-type": "application/json; charset=utf-8" },
    });
  }
  if (port === opts.selfPort) {
    return new Response(JSON.stringify({ error: "禁止递归代理 Apsis 守护进程自身端口" }), {
      status: 403,
      headers: { "content-type": "application/json; charset=utf-8" },
    });
  }
  if (BLOCKED_PROXY_PORTS.has(port)) {
    return new Response(JSON.stringify({ error: `端口 ${port} 属于受保护的宿主机敏感服务端口，已禁止代理访问` }), {
      status: 403,
      headers: { "content-type": "application/json; charset=utf-8" },
    });
  }

  const proxyPrefix = `/api/preview/proxy/${port}`;
  const cleanUpstreamPath = upstreamPathWithQuery.startsWith("/")
    ? upstreamPathWithQuery
    : `/${upstreamPathWithQuery}`;
  const targetUrl = `http://127.0.0.1:${port}${cleanUpstreamPath}`;

  const forwardHeaders = new Headers();
  req.headers.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (HOP_BY_HOP_HEADERS.has(lower)) return;
    if (lower === "cookie") {
      const cleaned = stripPreviewCookie(value);
      if (cleaned) forwardHeaders.set("cookie", cleaned);
      return;
    }
    forwardHeaders.set(key, value);
  });
  forwardHeaders.set("host", `localhost:${port}`);
  forwardHeaders.set("accept-encoding", "identity");

  const method = req.method.toUpperCase();
  const hasBody = method !== "GET" && method !== "HEAD";
  const bodyBuf = hasBody ? await req.arrayBuffer().catch(() => undefined) : undefined;

  let upstream: Response;
  try {
    upstream = await fetch(targetUrl, {
      method,
      headers: forwardHeaders,
      body: bodyBuf && bodyBuf.byteLength > 0 ? bodyBuf : undefined,
      redirect: "manual",
    });
  } catch (err) {
    const msg = err instanceof Error ? err.message : String(err);
    const html = `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>端口 ${port} 无法连接</title><style>body{font-family:ui-monospace,monospace;background:#121511;color:#e8efe2;padding:24px;line-height:1.6}code{background:#22281f;padding:2px 6px;border-radius:4px;color:#5fe664}</style></head><body><h3>无法连接宿主机 <code>localhost:${port}</code></h3><p>服务可能尚未启动或已退出。</p><p style="color:#8f9c88;font-size:12px">${msg.replace(/</g, "&lt;")}</p></body></html>`;
    return new Response(html, {
      status: 502,
      headers: { "content-type": "text/html; charset=utf-8" },
    });
  }

  const resHeaders = new Headers();
  upstream.headers.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (STRIP_RESPONSE_HEADERS.has(lower)) return;
    if (lower === "location") {
      resHeaders.set("location", rewriteProxyRedirectLocation(value, port, proxyPrefix));
      return;
    }
    resHeaders.append(key, value);
  });

  if (opts.authToken) {
    resHeaders.append(
      "set-cookie",
      `${PREVIEW_COOKIE_NAME}=${encodeURIComponent(opts.authToken)}; Path=/; HttpOnly; SameSite=Strict`,
    );
  }

  const contentType = upstream.headers.get("content-type") ?? "";
  if (contentType.toLowerCase().includes("text/html") && method !== "HEAD") {
    const rawHtml = await upstream.text();
    const rewritten = rewriteHtmlForProxy(rawHtml, proxyPrefix);
    resHeaders.set("content-type", "text/html; charset=utf-8");
    return new Response(rewritten, {
      status: upstream.status,
      headers: resHeaders,
    });
  }

  const rawBody = method === "HEAD" ? null : await upstream.arrayBuffer();
  return new Response(rawBody, {
    status: upstream.status,
    headers: resHeaders,
  });
}
