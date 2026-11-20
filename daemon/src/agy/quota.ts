import { execFile } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import http from "node:http";
import tls from "node:tls";

import type { AgyAccount } from "./accounts.ts";
import { buildShadowEnv, prepareShadowHome } from "./shadowHome.ts";

export type AgyQuotaWindowKind = "5h" | "weekly" | "other";

export interface AgyQuotaBucket {
  readonly bucketId: string;
  readonly displayName: string;
  readonly window: AgyQuotaWindowKind;
  /** 0..1 剩余比例，已钳位到 [0, 1]。 */
  readonly remainingFraction: number;
  /** ISO-8601 UTC 字符串；未动用的满额滚动窗口置 null，避免误报「5小时后重置」。 */
  readonly resetTime: string | null;
  readonly description: string | null;
}

export interface AgyQuotaGroup {
  readonly displayName: string;
  readonly description: string | null;
  readonly buckets: readonly AgyQuotaBucket[];
}

export interface AgyQuotaCredit {
  readonly creditType: string;
  readonly creditAmount: string | null;
  readonly minimumCreditAmountForUsage: string | null;
}

export interface AgyAccountQuota {
  readonly accountId: string;
  readonly planTier: string | null;
  readonly planTierId: string | null;
  readonly projectId: string | null;
  readonly groups: readonly AgyQuotaGroup[];
  readonly credits: readonly AgyQuotaCredit[];
  readonly checkedAt: string;
  readonly error: string | null;
}

export interface AgyRuntimeSpec {
  readonly binPath: string;
  readonly env: Readonly<Record<string, string>>;
}

interface ShadowTokenInfo {
  readonly accessToken: string;
  readonly expiryMs: number | null;
  readonly authMethod: string;
}

interface RawBucket {
  readonly bucketId?: unknown;
  readonly displayName?: unknown;
  readonly window?: unknown;
  readonly remainingFraction?: unknown;
  readonly resetTime?: unknown;
  readonly description?: unknown;
  readonly disabled?: unknown;
}

interface RawGroup {
  readonly displayName?: unknown;
  readonly description?: unknown;
  readonly buckets?: unknown;
}

interface RawSummaryPayload {
  readonly groups?: unknown;
  readonly buckets?: unknown;
}

interface RawModelsPayload {
  readonly models?: Record<
    string,
    {
      readonly modelProvider?: unknown;
      readonly quotaInfo?: { readonly remainingFraction?: unknown; readonly resetTime?: unknown };
      readonly weeklyQuotaInfo?: { readonly remainingFraction?: unknown; readonly resetTime?: unknown };
    }
  >;
}

const DAILY_ENDPOINT = "https://daily-cloudcode-pa.googleapis.com";
const PROD_ENDPOINT = "https://cloudcode-pa.googleapis.com";
const AGY_USER_AGENT = "antigravity/cli/1.5.12";
const QUOTA_TTL_MS = 2 * 60_000;
const TOKEN_FRESH_BUFFER_MS = 60_000;
const REQUEST_TIMEOUT_MS = 12_000;
const AGY_REFRESH_TIMEOUT_MS = 35_000;
const MAX_CONCURRENCY = 3;

const WINDOW_DURATION_MS: Readonly<Record<string, number>> = {
  "5h": 5 * 60 * 60_000,
  weekly: 7 * 24 * 60 * 60_000,
};

function clampFraction(value: unknown): number | null {
  const num = typeof value === "number" ? value : typeof value === "string" ? Number(value) : NaN;
  if (!Number.isFinite(num)) return null;
  return Math.max(0, Math.min(1, num));
}

function normalizeIso(value: unknown): string | null {
  if (typeof value !== "string" || !value.trim()) return null;
  const ms = Date.parse(value);
  return Number.isFinite(ms) ? new Date(ms).toISOString() : null;
}

function normalizeWindow(value: unknown, bucketId: string): AgyQuotaWindowKind {
  if (value === "5h" || value === "weekly") return value;
  const lower = bucketId.toLowerCase();
  if (lower.includes("5h")) return "5h";
  if (lower.includes("weekly")) return "weekly";
  return "other";
}

function resolveBucketResetTime(
  bucket: RawBucket,
  window: AgyQuotaWindowKind,
  remainingFraction: number,
  requestedAtMs: number,
): string | null {
  const resetIso = normalizeIso(bucket.resetTime);
  if (!resetIso) return null;
  const durationMs = WINDOW_DURATION_MS[window];
  const hasDescription = typeof bucket.description === "string" && bucket.description.trim().length > 0;
  // 未消耗的满额桶会返回一个距今刚好一个完整窗口长度的滚动时间，不应当成倒计时展示。
  if (
    remainingFraction >= 0.9999 &&
    !hasDescription &&
    durationMs !== undefined &&
    Math.abs(Date.parse(resetIso) - (requestedAtMs + durationMs)) <= 60_000
  ) {
    return null;
  }
  return resetIso;
}

function defaultGroupNameForBucket(bucketId: string): string {
  const lower = bucketId.toLowerCase();
  if (lower.startsWith("gemini-argon-")) return "Gemini Argon";
  if (lower.startsWith("gemini-carbon-")) return "Gemini Carbon";
  if (lower.startsWith("gemini-")) return "Gemini Models";
  if (lower.startsWith("3p-")) return "Claude and GPT models";
  return "Other Models";
}

/** 解析 `v1internal:retrieveUserQuotaSummary` 响应为规范化的模型组与配额桶。 */
export function parseQuotaSummary(payload: unknown, requestedAtMs: number): AgyQuotaGroup[] {
  if (!payload || typeof payload !== "object") return [];
  const raw = payload as RawSummaryPayload;
  const rawGroups: RawGroup[] =
    Array.isArray(raw.groups) && raw.groups.length > 0
      ? (raw.groups as RawGroup[])
      : Array.isArray(raw.buckets)
        ? [{ displayName: "", buckets: raw.buckets }]
        : [];

  const groups: AgyQuotaGroup[] = [];
  for (const rawGroup of rawGroups) {
    if (!rawGroup || typeof rawGroup !== "object" || !Array.isArray(rawGroup.buckets)) continue;
    const buckets: AgyQuotaBucket[] = [];
    for (const entry of rawGroup.buckets as RawBucket[]) {
      if (!entry || typeof entry !== "object") continue;
      if (entry.disabled === true) continue;
      const bucketId = typeof entry.bucketId === "string" ? entry.bucketId.trim() : "";
      if (!bucketId) continue;
      const remainingFraction = clampFraction(entry.remainingFraction);
      if (remainingFraction === null) continue;
      const window = normalizeWindow(entry.window, bucketId);
      const displayName =
        typeof entry.displayName === "string" && entry.displayName.trim()
          ? entry.displayName.trim()
          : window === "weekly"
            ? "Weekly Limit"
            : window === "5h"
              ? "Five Hour Limit"
              : bucketId;
      buckets.push({
        bucketId,
        displayName,
        window,
        remainingFraction,
        resetTime: resolveBucketResetTime(entry, window, remainingFraction, requestedAtMs),
        description:
          typeof entry.description === "string" && entry.description.trim()
            ? entry.description.trim()
            : null,
      });
    }
    if (buckets.length === 0) continue;
    const groupDisplayName =
      typeof rawGroup.displayName === "string" && rawGroup.displayName.trim()
        ? rawGroup.displayName.trim()
        : defaultGroupNameForBucket(buckets[0]?.bucketId ?? "");
    const groupDescription =
      typeof rawGroup.description === "string" && rawGroup.description.trim()
        ? rawGroup.description.trim()
        : null;
    groups.push({
      displayName: groupDisplayName,
      description: groupDescription,
      buckets,
    });
  }
  return groups;
}

/**
 * 合并主备两个 host 的配额分组：同 bucketId 严格以首选 host 为准，
 * 避免个人号在 prod host 上读到陈旧的 0% 耗尽数据覆盖 daily host 的真实额度。
 */
export function mergeQuotaGroups(
  primary: readonly AgyQuotaGroup[],
  secondary: readonly AgyQuotaGroup[],
): AgyQuotaGroup[] {
  const seenBuckets = new Set<string>();
  const merged = new Map<string, { displayName: string; description: string | null; buckets: AgyQuotaBucket[] }>();

  const ingest = (source: readonly AgyQuotaGroup[]) => {
    for (const group of source) {
      const freshBuckets = group.buckets.filter((bucket) => {
        if (seenBuckets.has(bucket.bucketId)) return false;
        seenBuckets.add(bucket.bucketId);
        return true;
      });
      if (freshBuckets.length === 0) continue;
      const key = group.displayName.toLowerCase();
      const existing = merged.get(key);
      if (existing) {
        existing.buckets.push(...freshBuckets);
        if (!existing.description && group.description) {
          existing.description = group.description;
        }
      } else {
        merged.set(key, {
          displayName: group.displayName,
          description: group.description,
          buckets: [...freshBuckets],
        });
      }
    }
  };

  ingest(primary);
  ingest(secondary);
  return [...merged.values()];
}

/** `retrieveUserQuotaSummary` 不可用时的兜底：从 `fetchAvailableModels` 聚合各模型族最低剩余额度。 */
export function parseFallbackModelsQuota(payload: unknown): AgyQuotaGroup[] {
  if (!payload || typeof payload !== "object") return [];
  const models = (payload as RawModelsPayload).models;
  if (!models || typeof models !== "object") return [];

  const bucketsByGroup = new Map<string, Map<string, AgyQuotaBucket>>();

  const record = (
    groupName: string,
    bucketId: string,
    window: AgyQuotaWindowKind,
    displayName: string,
    rawQuota: { readonly remainingFraction?: unknown; readonly resetTime?: unknown } | undefined,
  ) => {
    if (!rawQuota) return;
    const remainingFraction = clampFraction(rawQuota.remainingFraction);
    if (remainingFraction === null) return;
    const resetTime = normalizeIso(rawQuota.resetTime);
    let groupMap = bucketsByGroup.get(groupName);
    if (!groupMap) {
      groupMap = new Map();
      bucketsByGroup.set(groupName, groupMap);
    }
    const prev = groupMap.get(bucketId);
    if (!prev || remainingFraction < prev.remainingFraction) {
      groupMap.set(bucketId, {
        bucketId,
        displayName,
        window,
        remainingFraction,
        resetTime,
        description: null,
      });
    }
  };

  for (const [modelId, model] of Object.entries(models)) {
    if (!model || typeof model !== "object") continue;
    const provider = typeof model.modelProvider === "string" ? model.modelProvider : "";
    const isGemini = provider === "MODEL_PROVIDER_GOOGLE" || modelId.startsWith("gemini-");
    const isThirdParty =
      provider === "MODEL_PROVIDER_ANTHROPIC" ||
      provider === "MODEL_PROVIDER_OPENAI" ||
      modelId.startsWith("claude-") ||
      modelId.startsWith("gpt-");
    if (!isGemini && !isThirdParty) continue;
    const groupName = isGemini ? "Gemini Models" : "Claude and GPT models";
    const prefix = isGemini ? "gemini" : "3p";
    record(groupName, `${prefix}-weekly`, "weekly", "Weekly Limit", model.weeklyQuotaInfo);
    record(groupName, `${prefix}-5h`, "5h", "Five Hour Limit", model.quotaInfo);
  }

  const result: AgyQuotaGroup[] = [];
  for (const [displayName, map] of bucketsByGroup.entries()) {
    if (map.size === 0) continue;
    result.push({
      displayName,
      description: null,
      buckets: [...map.values()],
    });
  }
  return result;
}

export interface LoadCodeAssistInfo {
  readonly projectId: string | null;
  readonly planTier: string | null;
  readonly planTierId: string | null;
  readonly credits: readonly AgyQuotaCredit[];
}

export function parseLoadCodeAssist(payload: unknown): LoadCodeAssistInfo {
  if (!payload || typeof payload !== "object") {
    return { projectId: null, planTier: null, planTierId: null, credits: [] };
  }
  const data = payload as {
    readonly cloudaicompanionProject?: unknown;
    readonly paidTier?: {
      readonly id?: unknown;
      readonly name?: unknown;
      readonly availableCredits?: unknown;
    };
    readonly currentTier?: {
      readonly id?: unknown;
      readonly name?: unknown;
      readonly availableCredits?: unknown;
    };
  };
  const projectId =
    typeof data.cloudaicompanionProject === "string" && data.cloudaicompanionProject.trim()
      ? data.cloudaicompanionProject.trim()
      : null;
  const tier = data.paidTier ?? data.currentTier;
  const planTier =
    typeof tier?.name === "string" && tier.name.trim()
      ? tier.name.trim()
      : typeof tier?.id === "string" && tier.id.trim()
        ? tier.id.trim()
        : null;
  const planTierId = typeof tier?.id === "string" && tier.id.trim() ? tier.id.trim() : null;

  const rawCredits = Array.isArray(tier?.availableCredits) ? tier.availableCredits : [];
  const credits: AgyQuotaCredit[] = [];
  for (const item of rawCredits) {
    if (!item || typeof item !== "object") continue;
    const entry = item as {
      readonly creditType?: unknown;
      readonly creditAmount?: unknown;
      readonly minimumCreditAmountForUsage?: unknown;
    };
    const creditType = typeof entry.creditType === "string" ? entry.creditType.trim() : "";
    if (!creditType) continue;
    credits.push({
      creditType,
      creditAmount:
        typeof entry.creditAmount === "string" || typeof entry.creditAmount === "number"
          ? String(entry.creditAmount)
          : null,
      minimumCreditAmountForUsage:
        typeof entry.minimumCreditAmountForUsage === "string" ||
        typeof entry.minimumCreditAmountForUsage === "number"
          ? String(entry.minimumCreditAmountForUsage)
          : null,
    });
  }

  return { projectId, planTier, planTierId, credits };
}

export function endpointsForAuthMethod(authMethod: string): readonly [string, string] {
  const lower = authMethod.toLowerCase();
  if (lower.includes("business") || lower.includes("enterprise")) {
    return [PROD_ENDPOINT, DAILY_ENDPOINT];
  }
  return [DAILY_ENDPOINT, PROD_ENDPOINT];
}

export function readShadowOauthToken(homePath: string): ShadowTokenInfo | null {
  const file = path.join(homePath, ".gemini", "antigravity-cli", "antigravity-oauth-token");
  try {
    const raw = JSON.parse(fs.readFileSync(file, "utf8")) as {
      readonly auth_method?: unknown;
      readonly token?: {
        readonly access_token?: unknown;
        readonly expiry?: unknown;
      };
    };
    const accessToken =
      typeof raw.token?.access_token === "string" ? raw.token.access_token.trim() : "";
    if (!accessToken) return null;
    const expiryRaw = typeof raw.token?.expiry === "string" ? Date.parse(raw.token.expiry) : NaN;
    const authMethod =
      typeof raw.auth_method === "string" && raw.auth_method.trim()
        ? raw.auth_method.trim()
        : "consumer";
    return {
      accessToken,
      expiryMs: Number.isFinite(expiryRaw) ? expiryRaw : null,
      authMethod,
    };
  } catch {
    return null;
  }
}

export function isTokenFresh(expiryMs: number | null, nowMs = Date.now()): boolean {
  if (expiryMs === null) return false;
  return expiryMs > nowMs + TOKEN_FRESH_BUFFER_MS;
}

async function defaultRefreshTokenViaAgy(homePath: string, runtime: AgyRuntimeSpec): Promise<void> {
  prepareShadowHome(homePath, { extraEnv: runtime.env });
  const env = buildShadowEnv(homePath, { extraEnv: runtime.env });
  await new Promise<void>((resolve, reject) => {
    execFile(
      runtime.binPath,
      ["models"],
      {
        env,
        timeout: AGY_REFRESH_TIMEOUT_MS,
      },
      (err) => {
        if (err) {
          reject(err);
          return;
        }
        resolve();
      },
    );
  });
}

const PROXY_ENV_KEYS = [
  "AGY_PROXY",
  "HTTPS_PROXY",
  "https_proxy",
  "HTTP_PROXY",
  "http_proxy",
  "ALL_PROXY",
  "all_proxy",
] as const;

function normalizeHttpProxyUrl(raw: string | undefined): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === "http:" || parsed.protocol === "https:") {
      return parsed.toString();
    }
  } catch {
    // 忽略格式非法的代理地址
  }
  return null;
}

function resolveExecutablePath(binPath: string, pathEnv: string | undefined): string | null {
  if (!binPath.trim()) return null;
  if (binPath.includes(path.sep) || binPath.includes("/")) {
    return fs.existsSync(binPath) ? binPath : null;
  }
  if (!pathEnv) return null;
  for (const dir of pathEnv.split(path.delimiter)) {
    if (!dir) continue;
    const candidate = path.join(dir, binPath);
    try {
      const stat = fs.statSync(candidate);
      if (stat.isFile()) return candidate;
    } catch {
      // 继续尝试下一个 PATH 项
    }
  }
  return null;
}

function extractProxyFromWrapperScript(
  binPath: string,
  pathEnv: string | undefined,
): string | null {
  const resolved = resolveExecutablePath(binPath, pathEnv);
  if (!resolved) return null;
  let fd: number | null = null;
  try {
    fd = fs.openSync(resolved, "r");
    const buf = Buffer.alloc(4096);
    const bytesRead = fs.readSync(fd, buf, 0, buf.length, 0);
    if (bytesRead < 2 || buf[0] !== 0x23 || buf[1] !== 0x21) {
      return null;
    }
    const head = buf.subarray(0, bytesRead).toString("utf8");
    const patterns = [
      /AGY_PROXY:=([^\s}"']+)/,
      /(?:^|[\s;])(?:export\s+)?AGY_PROXY=["']?(https?:\/\/[^"'\s;]+)/m,
      /(?:^|[\s;])(?:export\s+)?HTTPS_PROXY=["']?(https?:\/\/[^"'\s;]+)/m,
      /(?:^|[\s;])(?:export\s+)?HTTP_PROXY=["']?(https?:\/\/[^"'\s;]+)/m,
    ];
    for (const pattern of patterns) {
      const match = head.match(pattern);
      const proxy = normalizeHttpProxyUrl(match?.[1]);
      if (proxy) return proxy;
    }
  } catch {
    return null;
  } finally {
    if (fd !== null) {
      try {
        fs.closeSync(fd);
      } catch {
        // 忽略关闭错误
      }
    }
  }
  return null;
}

export function resolveProxyUrl(
  runtime: AgyRuntimeSpec,
  env: Readonly<Record<string, string | undefined>> = process.env,
): string | null {
  for (const key of PROXY_ENV_KEYS) {
    const fromRuntime = normalizeHttpProxyUrl(runtime.env[key]);
    if (fromRuntime) return fromRuntime;
  }
  for (const key of PROXY_ENV_KEYS) {
    const fromEnv = normalizeHttpProxyUrl(env[key]);
    if (fromEnv) return fromEnv;
  }
  return extractProxyFromWrapperScript(runtime.binPath, runtime.env.PATH ?? env.PATH);
}

const ALLOWED_CLOUDCODE_HOSTS = new Set([
  "daily-cloudcode-pa.googleapis.com",
  "cloudcode-pa.googleapis.com",
  "autopush-cloudcode-pa.googleapis.com",
]);

function toFetchResponse(resp: http.IncomingMessage, chunks: readonly Buffer[]): Response {
  const headers = new Headers();
  for (const [key, value] of Object.entries(resp.headers)) {
    if (Array.isArray(value)) {
      for (const item of value) headers.append(key, item);
    } else if (typeof value === "string") {
      headers.set(key, value);
    }
  }
  const status = resp.statusCode ?? 502;
  const payload = Buffer.concat(chunks);
  const responseBody =
    payload.length > 0 && status !== 204 && status !== 304 ? payload : null;
  return new Response(responseBody, {
    status,
    statusText: resp.statusMessage ?? "",
    headers,
  });
}

function fetchViaHttpProxy(
  proxyUrl: string,
  targetUrl: string,
  init?: RequestInit,
): Promise<Response> {
  const proxy = new URL(proxyUrl);
  const target = new URL(targetUrl);
  if (proxy.protocol !== "http:") {
    return Promise.reject(new Error(`不支持的代理协议: ${proxy.protocol}`));
  }
  if (target.protocol !== "https:" || !ALLOWED_CLOUDCODE_HOSTS.has(target.hostname)) {
    return Promise.reject(new Error(`拒绝请求非允许的额度主机: ${target.hostname}`));
  }

  const targetPort = Number(target.port || 443);
  const proxyPort = Number(proxy.port || 80);
  const connectHeaders: Record<string, string> = {
    Host: `${target.hostname}:${targetPort}`,
  };
  if (proxy.username || proxy.password) {
    const cred = Buffer.from(
      `${decodeURIComponent(proxy.username)}:${decodeURIComponent(proxy.password)}`,
    ).toString("base64");
    connectHeaders["Proxy-Authorization"] = `Basic ${cred}`;
  }

  const reqHeaders: Record<string, string> = {};
  new Headers(init?.headers).forEach((value, key) => {
    reqHeaders[key] = value;
  });

  const bodyBuf =
    typeof init?.body === "string"
      ? Buffer.from(init.body, "utf8")
      : init?.body instanceof Uint8Array
        ? Buffer.from(init.body)
        : null;
  if (!("host" in reqHeaders)) {
    reqHeaders.host = targetPort === 443 ? target.hostname : `${target.hostname}:${targetPort}`;
  }
  if (!("connection" in reqHeaders)) {
    reqHeaders.connection = "close";
  }
  if (bodyBuf && !("content-length" in reqHeaders)) {
    reqHeaders["content-length"] = String(bodyBuf.length);
  }
  return new Promise<Response>((resolve, reject) => {
    const signal = init?.signal ?? undefined;
    let settled = false;
    let connectReq: http.ClientRequest | null = null;
    let tunnelSocket: import("node:stream").Duplex | null = null;
    let tlsSocket: tls.TLSSocket | null = null;
    let httpsReq: http.ClientRequest | null = null;

    const cleanupSignal = () => {
      if (signal) signal.removeEventListener("abort", onAbort);
    };

    const fail = (err: unknown) => {
      if (settled) return;
      settled = true;
      cleanupSignal();
      connectReq?.destroy();
      httpsReq?.destroy();
      tlsSocket?.destroy();
      tunnelSocket?.destroy();
      reject(err);
    };

    const onAbort = () => {
      const reason = signal?.reason ?? new DOMException("The operation was aborted.", "AbortError");
      fail(reason);
    };

    if (signal?.aborted) {
      onAbort();
      return;
    }
    signal?.addEventListener("abort", onAbort, { once: true });

    connectReq = http.request({
      host: proxy.hostname,
      port: proxyPort,
      method: "CONNECT",
      path: `${target.hostname}:${targetPort}`,
      headers: connectHeaders,
    });

    connectReq.on("connect", (res, socket) => {
      tunnelSocket = socket;
      if (settled) {
        socket.destroy();
        return;
      }
      if (res.statusCode !== 200) {
        fail(new Error(`代理 CONNECT 失败: HTTP ${res.statusCode ?? 0}`));
        return;
      }

      const upgraded = tls.connect({
        socket,
        servername: target.hostname,
      });
      tlsSocket = upgraded;
      upgraded.on("error", fail);

      upgraded.once("secureConnect", () => {
        if (settled) {
          upgraded.destroy();
          return;
        }
        httpsReq = http.request(
          {
            host: target.hostname,
            port: targetPort,
            path: `${target.pathname}${target.search}`,
            method: init?.method ?? "GET",
            headers: reqHeaders,
            // 注意：不能传 agent: false，否则 Node 会新建单次 Agent 覆盖 createConnection
            createConnection: () => upgraded,
          },
          (resp) => {
            const chunks: Buffer[] = [];
            resp.on("data", (chunk: Buffer | string) => {
              chunks.push(typeof chunk === "string" ? Buffer.from(chunk) : chunk);
            });
            resp.on("error", fail);
            resp.on("end", () => {
              if (settled) return;
              settled = true;
              cleanupSignal();
              resolve(toFetchResponse(resp, chunks));
            });
          },
        );

        httpsReq.on("error", fail);
        if (bodyBuf) httpsReq.write(bodyBuf);
        httpsReq.end();
      });
    });

    connectReq.on("error", fail);
    connectReq.end();
  });
}

type FetchLike = (url: string, init?: RequestInit) => Promise<Response>;

interface QuotaCacheMap {
  [accountId: string]: AgyAccountQuota;
}

class HttpStatusError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export interface AgyQuotaServiceOptions {
  readonly dataDir: string;
  readonly resolveRuntime: () => AgyRuntimeSpec;
  readonly fetchImpl?: FetchLike;
  readonly refreshTokenImpl?: (homePath: string, runtime: AgyRuntimeSpec) => Promise<void>;
  readonly nowImpl?: () => number;
  readonly ttlMs?: number;
}

/**
 * Antigravity 账号额度查询服务。
 *
 * 安全设计：
 * - 永远不接触 `refresh_token` 或模拟 Google OAuth 客户端刷新；
 * - 未过期时直接用影子 HOME 里现成的 `access_token` 做只读查询；
 * - 过期或 401 时交由官方 `agy models`（以该账号影子 HOME 运行）自行刷新并落盘，
 *   确保 refresh token 轮换始终由 `agy` 单一持有，不会把运行中的 `agy acp` 踢下线。
 */
export class AgyQuotaService {
  private readonly cacheFile: string;
  private readonly resolveRuntime: () => AgyRuntimeSpec;
  private readonly fetchImpl: FetchLike;
  private readonly refreshTokenImpl: (homePath: string, runtime: AgyRuntimeSpec) => Promise<void>;
  private readonly nowImpl: () => number;
  private readonly ttlMs: number;
  private cache: QuotaCacheMap | null = null;
  private readonly inFlight = new Map<string, Promise<AgyAccountQuota>>();

  constructor(options: AgyQuotaServiceOptions) {
    this.cacheFile = path.join(options.dataDir, "agy-quota-cache.json");
    this.resolveRuntime = options.resolveRuntime;
    this.fetchImpl =
      options.fetchImpl ??
      ((url, init) => {
        const proxyUrl = resolveProxyUrl(this.resolveRuntime());
        return proxyUrl ? fetchViaHttpProxy(proxyUrl, url, init) : fetch(url, init);
      });
    this.refreshTokenImpl = options.refreshTokenImpl ?? defaultRefreshTokenViaAgy;
    this.nowImpl = options.nowImpl ?? (() => Date.now());
    this.ttlMs = options.ttlMs ?? QUOTA_TTL_MS;
  }

  getCached(accountId: string): AgyAccountQuota | null {
    return this.loadCache()[accountId] ?? null;
  }

  getAllCached(): Readonly<Record<string, AgyAccountQuota>> {
    return { ...this.loadCache() };
  }

  deleteCached(accountId: string): void {
    const current = this.loadCache();
    if (!(accountId in current)) return;
    const next: QuotaCacheMap = { ...current };
    delete next[accountId];
    this.cache = next;
    try {
      const tmp = `${this.cacheFile}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.cacheFile);
    } catch {
      // ignore
    }
  }

  async queryAccount(account: AgyAccount, force = false): Promise<AgyAccountQuota> {
    const existing = this.getCached(account.id);
    if (
      !force &&
      existing &&
      !existing.error &&
      existing.groups.length > 0 &&
      this.nowImpl() - Date.parse(existing.checkedAt) < this.ttlMs
    ) {
      return existing;
    }

    const pending = this.inFlight.get(account.id);
    if (pending) return pending;

    const promise = this.fetchAccountQuota(account, existing).finally(() => {
      this.inFlight.delete(account.id);
    });
    this.inFlight.set(account.id, promise);
    return promise;
  }

  async queryAll(
    accounts: readonly AgyAccount[],
    force = false,
  ): Promise<readonly AgyAccountQuota[]> {
    if (accounts.length === 0) return [];
    const results = Array.from<AgyAccountQuota>({ length: accounts.length });
    let cursor = 0;

    const worker = async () => {
      while (true) {
        const index = cursor++;
        const account = accounts[index];
        if (!account) return;
        results[index] = await this.queryAccount(account, force);
      }
    };

    const workerCount = Math.min(MAX_CONCURRENCY, accounts.length);
    await Promise.all(Array.from({ length: workerCount }, () => worker()));
    return results;
  }

  private async fetchAccountQuota(
    account: AgyAccount,
    previous: AgyAccountQuota | null,
  ): Promise<AgyAccountQuota> {
    const checkedAt = new Date(this.nowImpl()).toISOString();
    try {
      let tokenInfo = readShadowOauthToken(account.homePath);
      if (!tokenInfo || !isTokenFresh(tokenInfo.expiryMs, this.nowImpl())) {
        await this.refreshTokenImpl(account.homePath, this.resolveRuntime());
        tokenInfo = readShadowOauthToken(account.homePath);
      }
      if (!tokenInfo) {
        return this.saveFailure(account.id, previous, checkedAt, "未找到有效的 Antigravity 登录凭证");
      }

      try {
        return await this.queryWithToken(account.id, tokenInfo, checkedAt);
      } catch (err) {
        if (err instanceof HttpStatusError && err.status === 401) {
          await this.refreshTokenImpl(account.homePath, this.resolveRuntime());
          const refreshed = readShadowOauthToken(account.homePath);
          if (!refreshed) {
            return this.saveFailure(account.id, previous, checkedAt, "登录态已过期，请重新登录该账号");
          }
          return await this.queryWithToken(account.id, refreshed, checkedAt);
        }
        throw err;
      }
    } catch (err) {
      const message = formatQuotaError(err);
      return this.saveFailure(account.id, previous, checkedAt, message);
    }
  }

  private async queryWithToken(
    accountId: string,
    tokenInfo: ShadowTokenInfo,
    checkedAt: string,
  ): Promise<AgyAccountQuota> {
    const [primaryHost, secondaryHost] = endpointsForAuthMethod(tokenInfo.authMethod);

    // 1. 拉取套餐信息与真实 projectId（默认优先主 host，失败再试备选 host）
    let assistInfo: LoadCodeAssistInfo = {
      projectId: null,
      planTier: null,
      planTierId: null,
      credits: [],
    };
    let lastAuthError: unknown = null;
    for (const host of [primaryHost, secondaryHost]) {
      try {
        const lca = await this.postCloudCode(host, "loadCodeAssist", tokenInfo.accessToken, {
          metadata: {
            ideType: "ANTIGRAVITY",
            platform: "PLATFORM_UNSPECIFIED",
            pluginType: "GEMINI",
          },
        });
        assistInfo = parseLoadCodeAssist(lca);
        break;
      } catch (err) {
        if (err instanceof HttpStatusError && err.status === 401) {
          throw err;
        }
        lastAuthError = err;
      }
    }

    const body = assistInfo.projectId ? { project: assistInfo.projectId } : {};

    // 2. 并发拉取主/备 host 的 retrieveUserQuotaSummary，并严格按主 host 优先合并
    const summaryResult = await this.fetchMergedGroups(
      [primaryHost, secondaryHost],
      "retrieveUserQuotaSummary",
      tokenInfo.accessToken,
      body,
      (payload, requestedAtMs) => parseQuotaSummary(payload, requestedAtMs),
    );

    // 3. 若 summary 不可用或为空，降级到 fetchAvailableModels
    const fallbackResult =
      summaryResult.groups.length > 0
        ? null
        : await this.fetchMergedGroups(
            [primaryHost, secondaryHost],
            "fetchAvailableModels",
            tokenInfo.accessToken,
            body,
            (payload) => parseFallbackModelsQuota(payload),
          );
    const groups = fallbackResult ? fallbackResult.groups : summaryResult.groups;

    if (groups.length === 0) {
      const failure = fallbackResult?.error ?? summaryResult.error ?? lastAuthError;
      if (failure) throw failure;
    }

    const quota: AgyAccountQuota = {
      accountId,
      planTier: assistInfo.planTier,
      planTierId: assistInfo.planTierId,
      projectId: assistInfo.projectId,
      groups,
      credits: assistInfo.credits,
      checkedAt,
      error: groups.length === 0 ? "未返回可用的额度信息" : null,
    };
    this.persistEntry(quota);
    return quota;
  }

  private async fetchMergedGroups(
    hosts: readonly [string, string],
    operation: string,
    accessToken: string,
    body: Record<string, unknown>,
    parse: (payload: unknown, requestedAtMs: number) => AgyQuotaGroup[],
  ): Promise<{ groups: AgyQuotaGroup[]; error: unknown | null }> {
    const settled = await Promise.allSettled(
      hosts.map(async (host) => {
        const requestedAtMs = this.nowImpl();
        const payload = await this.postCloudCode(host, operation, accessToken, body);
        return parse(payload, requestedAtMs);
      }),
    );

    // 只要任一 host 报 401，就向上抛出触发官方 agy 刷新
    for (const item of settled) {
      if (item.status === "rejected" && item.reason instanceof HttpStatusError && item.reason.status === 401) {
        throw item.reason;
      }
    }

    const primary = settled[0]?.status === "fulfilled" ? settled[0].value : [];
    const secondary = settled[1]?.status === "fulfilled" ? settled[1].value : [];
    const groups = mergeQuotaGroups(primary, secondary);
    const firstError = settled.find((item) => item.status === "rejected");
    return {
      groups,
      error: groups.length === 0 && firstError?.status === "rejected" ? firstError.reason : null,
    };
  }

  private async postCloudCode(
    host: string,
    operation: string,
    accessToken: string,
    body: Record<string, unknown>,
  ): Promise<unknown> {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
    try {
      const response = await this.fetchImpl(`${host}/v1internal:${operation}`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
          "User-Agent": AGY_USER_AGENT,
        },
        body: JSON.stringify(body),
        redirect: "manual",
        signal: controller.signal,
      });
      if (!response.ok) {
        const snippet = await response.text().catch(() => "");
        throw new HttpStatusError(
          response.status,
          `HTTP ${response.status}${snippet ? `: ${snippet.slice(0, 160)}` : ""}`,
        );
      }
      return await response.json();
    } finally {
      clearTimeout(timer);
    }
  }

  private saveFailure(
    accountId: string,
    previous: AgyAccountQuota | null,
    checkedAt: string,
    error: string,
  ): AgyAccountQuota {
    const quota: AgyAccountQuota = {
      accountId,
      planTier: previous?.planTier ?? null,
      planTierId: previous?.planTierId ?? null,
      projectId: previous?.projectId ?? null,
      groups: previous?.groups ?? [],
      credits: previous?.credits ?? [],
      checkedAt,
      error,
    };
    this.persistEntry(quota);
    return quota;
  }

  private loadCache(): QuotaCacheMap {
    if (this.cache) return this.cache;
    this.cache = parseCacheFile(this.cacheFile);
    return this.cache;
  }

  private persistEntry(entry: AgyAccountQuota): void {
    const next: QuotaCacheMap = {
      ...this.loadCache(),
      [entry.accountId]: entry,
    };
    this.cache = next;
    try {
      const tmp = `${this.cacheFile}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.cacheFile);
    } catch {
      // 缓存写盘失败不影响当次响应
    }
  }
}

function parseCacheFile(file: string): QuotaCacheMap {
  let raw: unknown;
  try {
    raw = JSON.parse(fs.readFileSync(file, "utf8"));
  } catch {
    return {};
  }
  if (!raw || typeof raw !== "object") return {};
  const out: QuotaCacheMap = {};
  for (const [accountId, value] of Object.entries(raw as Record<string, unknown>)) {
    if (!value || typeof value !== "object") continue;
    const entry = value as Partial<AgyAccountQuota>;
    if (!Array.isArray(entry.groups) || typeof entry.checkedAt !== "string") continue;
    out[accountId] = {
      accountId,
      planTier: typeof entry.planTier === "string" ? entry.planTier : null,
      planTierId: typeof entry.planTierId === "string" ? entry.planTierId : null,
      projectId: typeof entry.projectId === "string" ? entry.projectId : null,
      groups: entry.groups,
      credits: Array.isArray(entry.credits) ? entry.credits : [],
      checkedAt: entry.checkedAt,
      error: typeof entry.error === "string" ? entry.error : null,
    };
  }
  return out;
}

function formatQuotaError(err: unknown): string {
  if (err instanceof HttpStatusError) {
    if (err.status === 401) return "登录态已过期，请重新登录该账号";
    if (err.status === 403) return "无权访问额度接口（账号可能受限或被停用）";
    return `额度接口返回 ${err.status}`;
  }
  if (err instanceof Error) {
    if (err.name === "AbortError") return "查询额度超时";
    return err.message || "查询额度失败";
  }
  return "查询额度失败";
}
