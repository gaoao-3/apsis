import { Hono } from "hono";
import { bodyLimit } from "hono/body-limit";
import { compress } from "hono/compress";
import { streamSSE } from "hono/streaming";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { fileURLToPath } from "node:url";
import { MAX_ARTIFACT_BYTES, normalizeArtifactKind } from "./artifacts.ts";
import { exchangePairingCode, mintPairingToken, sha256 } from "./auth.ts";
import { applyDaemonUpdate, checkDaemonUpdate } from "./update.ts";
import { detectAdvertiseUrls, type DaemonConfig } from "./config.ts";
import type { KeyCodeDatabase, UsageScope } from "./db.ts";
import {
  browseHostFolders,
  createWorkspaceEntry,
  deleteWorkspaceEntry,
  listWorkspaceDirectory,
  readWorkspaceFilePreview,
  renameWorkspaceEntry,
  resolveWorkspaceRawFile,
  saveUploadedAttachment,
  searchWorkspaceContent,
  searchWorkspaceFiles,
  writeWorkspaceFile,
} from "./files/FileService.ts";
import { discoverProjectActions } from "./files/ProjectActionsService.ts";
import {
  checkoutBranch,
  cherryPickCommit,
  commitChanges,
  createWorktree,
  deleteBranch,
  discardFileChanges,
  getGitCommitDiff,
  getGitCommitLog,
  getGitStatus,
  getStashDiff,
  getWorkingTreeDiff,
  isManagedWorktreePath,
  listBranches,
  listStashes,
  listWorktrees,
  mergeWorktreeBranch,
  normalizePathForCompare,
  pullChanges,
  pushChanges,
  removeWorktree,
  revertCommit,
  sameResolvedPath,
  stageFileChanges,
  stageHunkPatch,
  stashApply,
  stashDrop,
  stashPop,
  stashPush,
  undoLastCommit,
} from "./git/GitService.ts";
import {
  loadRepoWorktreeConfig,
  normalizeBranchNamingStrategy,
  normalizeSubmodulePolicy,
} from "./git/worktreeExtras.ts";
import type { ChannelRegistry } from "./channels/ChannelRegistry.ts";
import type { PiModelProviderStore } from "./channels/PiModelProviders.ts";
import { buildContextSeed, type EngineRouter } from "./engines.ts";
import type { AgyAccountQuota } from "./agy/quota.ts";
import { HubCapabilitiesBridge } from "./agyHub/HubCapabilitiesBridge.ts";
import {
  SwarmAssetError,
  hydrateThreadSummariesWithSwarm,
  hydrateThreadSummaryWithSwarm,
} from "./agyHub/HubSwarmReader.ts";
import { fetchHubVoiceHealth } from "./agyHub/HubVoiceBridge.ts";
import {
  closeHubTerminal,
  createHubTerminal,
  listHubTerminals,
  sendHubTerminalInput,
} from "./agyHub/HubTerminalBridge.ts";
import type { AgyLogSyncService } from "./agy/agyLogSync.ts";
import { AgyAccountError } from "./agy/accounts.ts";
import { AgyAccountLoginService } from "./agy/accountLogin.ts";
import { AgyCapabilitiesService } from "./agy/AgyCapabilitiesService.ts";
import { AgyStorageReclaimService } from "./agy/AgyStorageReclaimService.ts";
import { AgySubagentError } from "./agy/subagentTranscript.ts";
import { isAgySandboxAvailable } from "./agy/AgySessionManager.ts";
import type { ExternalSessionService, ExternalSessionSource } from "./externalSessions/ExternalSessionService.ts";
import type { ActivityService } from "./activity/ActivityService.ts";
import {
  AgentUpdateError,
  AgentUpdateService,
  isSupportedAgentDriver,
} from "./agents/AgentUpdateService.ts";
import type { DoctorService } from "./doctor/DoctorService.ts";
import type { GitHubService } from "./github/GitHubService.ts";
import type { IssueInboxService } from "./vcs/IssueInboxService.ts";
import type { PullRequestInboxService } from "./vcs/PullRequestInboxService.ts";
import type { VcsAdapterRouter } from "./vcs/VcsAdapterRouter.ts";
import { VcsProvidersService, isVcsProviderId } from "./vcs/VcsProvidersService.ts";
import type { FcmPushService } from "./fcm.ts";
import { DeviceJoinService } from "./devices/deviceJoinService.ts";
import { forkThread } from "./fork/forkThread.ts";
import {
  exportThreadHandoffBundle,
  importThreadHandoffBundle,
  matchHandoffProjects,
  type HandoffWorkspaceMode,
  type ThreadHandoffBundle,
} from "./handoff/linkedHandoff.ts";
import { getNativeRuntimeInfo } from "./native/nativeBridge.ts";
import type { CheckpointService } from "./git/CheckpointService.ts";
import type { PiSessionManager } from "./pi/PiSessionManager.ts";
import { PiPackagesError, PiPackagesService } from "./pi/PiPackagesService.ts";
import {
  PREVIEW_COOKIE_NAME,
  PREVIEW_WS_TOKEN_PARAM,
  PreviewTokenStore,
  discoverLocalWebServers,
  extractPreviewCookieToken,
  extractPreviewRefererPort,
  proxyLoopbackRequest,
} from "./preview/previewService.ts";
import {
  hasProjectFavicon,
  resolveProjectFavicon,
} from "./projects/projectFavicon.ts";
import { cloneRepositoryIntoWorkspace } from "./projects/repoClone.ts";
import { DEFAULT_AUTO_RESUME_PROMPT } from "./threads/threadAutomation.ts";
import type { MessageQueueService } from "./queue/MessageQueueService.ts";
import type { ScheduledTaskService } from "./scheduler/ScheduledTaskService.ts";
import type { SseHub, ThreadStreamEvent } from "./sse.ts";
import { TerminalService } from "./terminal/TerminalService.ts";
import {
  MAX_THEME_UPLOAD_BYTES,
  ThemeCatalogService,
  defaultThemesDir,
} from "./themes/ThemeCatalogService.ts";
import type { ThreadTitleService } from "./titles/ThreadTitleService.ts";
import { WebParseError, parseWebPage } from "./web/webParserService.ts";
import type {
  ChannelConfig,
  ChannelDriverId,
  GitWorktreeItem,
  LiveStreamState,
  PiModelEntry,
  ThinkingLevel,
  ThreadDetail,
  ThreadSummary,
  WorktreeBranchNamingStrategy,
  WorktreeOperationMeta,
  WorktreeSubmodulePolicy,
} from "./types.ts";
import type { WsHub } from "./ws.ts";

export interface AppContext {
  readonly config: DaemonConfig;
  readonly db: KeyCodeDatabase;
  readonly pi: PiSessionManager;
  readonly channels: ChannelRegistry;
  readonly providers: PiModelProviderStore;
  readonly engines: EngineRouter;
  readonly wsHub: WsHub;
  readonly sseHub: SseHub;
  readonly fcm?: FcmPushService;
  readonly agyLogSync?: AgyLogSyncService;
  readonly terminal?: TerminalService;
  readonly externalSessions?: ExternalSessionService;
  readonly scheduler?: ScheduledTaskService;
  readonly checkpoints?: CheckpointService;
  readonly messageQueue?: MessageQueueService;
  readonly doctor?: DoctorService;
  readonly github?: GitHubService;
  readonly vcsProviders?: VcsProvidersService;
  readonly vcsRouter?: VcsAdapterRouter;
  readonly pullRequests?: PullRequestInboxService;
  readonly issues?: IssueInboxService;
  readonly activity?: ActivityService;
  readonly agyCapabilities?: AgyCapabilitiesService;
  readonly agyReclaim?: AgyStorageReclaimService;
  /** 应用内 Antigravity 登录/登出服务；未注入时路由层自建一个。 */
  readonly agyLogin?: AgyAccountLoginService;
  readonly agentUpdater?: AgentUpdateService;
  readonly piPackages?: PiPackagesService;
  readonly themeCatalog?: ThemeCatalogService;
  readonly titleService?: ThreadTitleService;
  readonly environmentId: string;
  /** 仅限本机 Agent 子进程调用 /api/artifacts* 的最小权限临时令牌。 */
  readonly localArtifactToken?: string;
  /** Milestone 3: 受信任设备审批入网服务；未注入时由路由层自建。 */
  readonly deviceJoin?: DeviceJoinService;
  /** Rust Stage 2: 供 HTTP 反代路由与 WebSocket HMR 代理共享的短期预览令牌库。 */
  readonly previewTokens?: PreviewTokenStore;
}

function toAgyAccountJson(account: {
  readonly id: string;
  readonly email: string;
  readonly tokenUpdatedAt: string | null;
  readonly enabled?: boolean;
  readonly isDefault?: boolean;
  readonly label?: string | null;
  readonly disabledAt?: string | null;
  readonly health?: { readonly status: string; readonly error: string | null; readonly checkedAt: string };
  readonly quota?: AgyAccountQuota | null;
}) {
  return {
    id: account.id,
    email: account.email,
    tokenUpdatedAt: account.tokenUpdatedAt,
    enabled: account.enabled ?? true,
    isDefault: account.isDefault ?? false,
    label: account.label ?? null,
    disabledAt: account.disabledAt ?? null,
    healthStatus: account.health?.status ?? "unknown",
    healthError: account.health?.error ?? null,
    healthCheckedAt: account.health?.checkedAt ?? null,
    quota: account.quota ?? null,
  };
}

function buildAgyAccountsPayload(ctx: AppContext) {
  const inventory = ctx.engines.listAgyAccountInventory();
  return {
    accounts: inventory.enabled.map(toAgyAccountJson),
    disabledAccounts: inventory.disabled.map(toAgyAccountJson),
    defaultAccountId: inventory.defaultAccountId,
    quotaRefreshIntervalMinutes: ctx.engines.getAgyQuotaRefreshIntervalMinutes(),
  };
}

function broadcastAgyAccountsUpdated(ctx: AppContext) {
  const payload = buildAgyAccountsPayload(ctx);
  const channels = ctx.channels.listChannels();
  ctx.wsHub.broadcastAll({ type: "agy.accounts.updated", payload });
  ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
  return { ...payload, channels };
}

function agyAccountErrorStatus(err: unknown): 400 | 404 | 409 {
  if (err instanceof AgyAccountError) {
    if (err.code === "NOT_FOUND") return 404;
    if (err.code === "CONFLICT") return 409;
    return 400;
  }
  return 400;
}

export function extractBearerToken(headerValue: string | undefined): string | null {
  if (!headerValue) return null;
  const match = /^Bearer\s+(.+)$/i.exec(headerValue.trim());
  return match?.[1]?.trim() || null;
}

/**
 * 会话详情默认下发全部消息（0 = 不限），保证老客户端行为不变；
 * 新客户端传 ?limit=N 只要最近一页，更早的历史走 /api/threads/:id/messages 翻页。
 */
const FULL_HISTORY = 0;
/** 分页请求的单页上限，防止客户端用 limit 把整段历史要回去。 */
const MAX_MESSAGE_PAGE_LIMIT = 200;

function clampMessageLimit(raw: string | undefined, fallback: number): number {
  if (raw === undefined || raw.trim() === "") return fallback;
  const n = Number(raw);
  if (!Number.isFinite(n) || n <= 0) return fallback;
  return Math.min(Math.floor(n), MAX_MESSAGE_PAGE_LIMIT);
}

function getSafeLiveStream(ctx: AppContext, threadId: string): LiveStreamState | null {
  const live = ctx.engines.getLiveStream(threadId);
  if (!live?.activeMessageId) return live;
  if (ctx.db.getMessageById(threadId, live.activeMessageId) !== null) {
    return null;
  }
  return live;
}

function buildThreadDetail(ctx: AppContext, thread: ThreadSummary, limit: number): ThreadDetail {
  const totalMessages = ctx.db.countMessages(thread.id);
  const messages = limit > 0 ? ctx.db.listMessagesTail(thread.id, limit) : ctx.db.listMessages(thread.id);
  const hydratedThread = hydrateThreadSummaryWithSwarm(thread);
  return {
    thread: hydratedThread,
    messages,
    todos: ctx.db.getTodos(thread.id),
    contextStats: ctx.db.getContextStats(thread.id),
    liveStream: getSafeLiveStream(ctx, thread.id),
    availableThinkingLevels: ctx.engines.getAvailableThinkingLevels(thread.id),
    sseSeq: ctx.sseHub.currentSeq(thread.id),
    hasMoreHistory: totalMessages > messages.length,
    totalMessages,
  };
}

function timingSafeStringEqual(a: string, b: string): boolean {
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function resolveClientIp(c: {
  readonly req: { header(name: string): string | undefined };
  readonly env?: unknown;
}): string {
  const trustProxy = process.env.APSIS_TRUST_PROXY === "1" || process.env.KEYCODE_TRUST_PROXY === "1";
  if (trustProxy) {
    const fwd = c.req.header("x-forwarded-for")?.split(",")[0]?.trim() || c.req.header("x-real-ip")?.trim();
    if (fwd) return fwd;
  }
  const incoming = (c.env as { incoming?: { socket?: { remoteAddress?: string } } } | undefined)?.incoming;
  const sockAddr = incoming?.socket?.remoteAddress?.trim();
  return sockAddr || "direct";
}

export function createApiRouter(ctx: AppContext): Hono {
  const app = new Hono();
  const previewTokens = ctx.previewTokens ?? new PreviewTokenStore();
  const deviceJoin = ctx.deviceJoin ?? new DeviceJoinService();
  const authedDevices = new WeakMap<Request, { readonly id: string; readonly label: string }>();

  app.onError((err, c) => {
    console.warn(`[routes] unhandled error on ${c.req.method} ${c.req.path}:`, err instanceof Error ? err.message : err);
    return c.json({ error: "服务器内部处理失败" }, 500);
  });

  const isPrivateOrLocalOrigin = (origin: string, reqHost?: string): boolean => {
    const clean = origin.trim();
    if (!clean) return false;
    const extraAllow = (process.env.APSIS_CORS_ORIGINS ?? "")
      .split(",")
      .map((s) => s.trim().toLowerCase())
      .filter(Boolean);
    if (extraAllow.includes(clean.toLowerCase())) return true;
    if (/^(?:capacitor|ionic|app|tauri|file):\/\//i.test(clean)) return true;
    try {
      const u = new URL(clean);
      if (u.protocol !== "http:" && u.protocol !== "https:") return false;
      if (reqHost && u.host.toLowerCase() === reqHost.trim().toLowerCase()) return true;
      const h = u.hostname.toLowerCase().replace(/^\[|\]$/g, "");
      if (h === "localhost" || h === "::1" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".ts.net")) {
        return true;
      }
      if (/^127\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(h)) return true;
      if (/^10\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(h)) return true;
      if (/^192\.168\.\d{1,3}\.\d{1,3}$/.test(h)) return true;
      const m172 = /^172\.(\d{1,3})\.\d{1,3}\.\d{1,3}$/.exec(h);
      if (m172 && Number(m172[1]) >= 16 && Number(m172[1]) <= 31) return true;
      const m100 = /^100\.(\d{1,3})\.\d{1,3}\.\d{1,3}$/.exec(h);
      if (m100 && Number(m100[1]) >= 64 && Number(m100[1]) <= 127) return true;
      return false;
    } catch {
      return false;
    }
  };

  // Milestone 1 Multi-Host CORS: allow Apsis Web hosted on Host A to connect directly to
  // Host B/C over LAN / Tailscale / loopback / configured origins, while rejecting arbitrary
  // public websites from abusing Chrome Private Network Access (PNA) against localhost pairing.
  app.use("*", async (c, next) => {
    const reqOrigin = c.req.header("origin")?.trim();
    const reqHost = c.req.header("host")?.trim();
    const originAllowed = !reqOrigin || isPrivateOrLocalOrigin(reqOrigin, reqHost);
    const applyCorsHeaders = () => {
      c.header("Vary", "Origin");
      if (!originAllowed) return;
      c.header("Access-Control-Allow-Origin", reqOrigin || "*");
      c.header("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE, OPTIONS");
      c.header(
        "Access-Control-Allow-Headers",
        "Authorization, Content-Type, X-Requested-With, Last-Event-ID",
      );
      c.header("Access-Control-Max-Age", "86400");
      if (reqOrigin && c.req.header("access-control-request-private-network") === "true") {
        c.header("Access-Control-Allow-Private-Network", "true");
      }
    };

    if (c.req.method === "OPTIONS") {
      applyCorsHeaders();
      return c.body(null, originAllowed ? 204 : 403);
    }

    await next();
    applyCorsHeaders();
  });

  // 全局请求体体积分级上限，在 JSON/multipart 解析前拦截超大包防 OOM
  const rejectOversizedBody = (c: { json: (body: unknown, status: 413) => Response }) =>
    c.json({ error: "请求体体积超出上限" }, 413);
  app.use("/api/pair/*", bodyLimit({ maxSize: 64 * 1024, onError: rejectOversizedBody }));
  app.use("/api/attachments", bodyLimit({ maxSize: 36 * 1024 * 1024, onError: rejectOversizedBody }));
  app.use("/api/themes/upload", bodyLimit({ maxSize: 36 * 1024 * 1024, onError: rejectOversizedBody }));
  app.use("/api/*", async (c, next) => {
    if (
      c.req.path.startsWith("/api/pair/") ||
      c.req.path === "/api/attachments" ||
      c.req.path === "/api/themes/upload" ||
      c.req.path.startsWith("/api/preview/proxy/")
    ) {
      await next();
      return;
    }
    return bodyLimit({ maxSize: 6 * 1024 * 1024, onError: rejectOversizedBody })(c, next);
  });

  // 大响应（会话历史单次可能几 MB）统一 gzip。SSE 路由带 Cache-Control: no-transform，
  // compress() 会自动跳过，不影响流式输出。
  app.use("*", compress());

  app.get("/health", (c) => {
    const bearer = extractBearerToken(c.req.header("authorization")) ?? c.req.query("token")?.trim() ?? null;
    const isAuthed = Boolean(bearer && ctx.db.findDeviceByTokenHash(sha256(bearer)));
    const nativeInfo = getNativeRuntimeInfo();
    return c.json({
      ok: true,
      name: "apsis-daemon",
      version: "0.1.0",
      environmentId: ctx.environmentId,
      hostname: isAuthed ? os.hostname() : "",
      urls: isAuthed ? detectAdvertiseUrls(ctx.config.port) : [],
      nativeCore: nativeInfo
        ? {
            enabled: true,
            version: nativeInfo.version,
            features: nativeInfo.features,
          }
        : {
            enabled: false,
          },
    });
  });

  // Rate limiter for pairing code exchange: uses real socket remoteAddress (ignoring spoofable
  // X-Forwarded-For unless KEYCODE_TRUST_PROXY=1), prunes expired buckets, and enforces a global cap.
  const rateLimitMap = new Map<string, { count: number; resetAt: number }>();
  const PAIR_RATE_LIMIT = 6;
  const PAIR_GLOBAL_LIMIT = 24;
  const PAIR_WINDOW_MS = 5 * 60 * 1000;
  const MAX_RATE_LIMIT_BUCKETS = 1000;
  let globalPairBucket = { count: 0, resetAt: 0 };

  app.use("/api/pair/exchange", async (c, next) => {
    const ip = resolveClientIp(c);
    const now = Date.now();
    if (now >= globalPairBucket.resetAt) {
      globalPairBucket = { count: 1, resetAt: now + PAIR_WINDOW_MS };
    } else if (globalPairBucket.count >= PAIR_GLOBAL_LIMIT) {
      return c.json({ error: "全局配对尝试过于频繁，请 5 分钟后再试" }, 429);
    } else {
      globalPairBucket.count += 1;
    }

    if (rateLimitMap.size >= MAX_RATE_LIMIT_BUCKETS) {
      for (const [k, v] of rateLimitMap) {
        if (now >= v.resetAt) rateLimitMap.delete(k);
      }
      if (rateLimitMap.size >= MAX_RATE_LIMIT_BUCKETS) {
        const oldestKey = rateLimitMap.keys().next().value;
        if (oldestKey) rateLimitMap.delete(oldestKey);
      }
    }

    const entry = rateLimitMap.get(ip);
    if (entry) {
      if (now < entry.resetAt) {
        if (entry.count >= PAIR_RATE_LIMIT) {
          return c.json({ error: "尝试次数过多，请 5 分钟后再试" }, 429);
        }
        entry.count += 1;
      } else {
        rateLimitMap.set(ip, { count: 1, resetAt: now + PAIR_WINDOW_MS });
      }
    } else {
      rateLimitMap.set(ip, { count: 1, resetAt: now + PAIR_WINDOW_MS });
    }
    await next();
  });

  app.post("/api/pair/exchange", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      code?: string;
      deviceLabel?: string;
    };
    const code = body.code?.trim() ?? "";
    if (!code) {
      return c.json({ error: "缺少配对码" }, 400);
    }
    const exchanged = exchangePairingCode(ctx.db, code, body.deviceLabel);
    if (!exchanged) {
      return c.json({ error: "配对码无效或已过期" }, 401);
    }
    return c.json({
      environmentId: ctx.environmentId,
      hostname: os.hostname(),
      deviceId: exchanged.deviceId,
      label: exchanged.label,
      accessToken: exchanged.accessToken,
    });
  });

  // Milestone 3: Passwordless Trusted-Device Join Request (unauthenticated, rate-limited & bounded)
  const joinReqRateMap = new Map<string, { count: number; resetAt: number }>();
  const joinPollRateMap = new Map<string, { count: number; resetAt: number }>();
  const checkBoundedRateLimit = (
    bucketMap: Map<string, { count: number; resetAt: number }>,
    key: string,
    maxCount: number,
    now: number,
  ): boolean => {
    if (bucketMap.size >= MAX_RATE_LIMIT_BUCKETS) {
      for (const [k, v] of bucketMap) {
        if (now >= v.resetAt) bucketMap.delete(k);
      }
      if (bucketMap.size >= MAX_RATE_LIMIT_BUCKETS) {
        const oldestKey = bucketMap.keys().next().value;
        if (oldestKey) bucketMap.delete(oldestKey);
      }
    }
    const entry = bucketMap.get(key);
    if (entry && now < entry.resetAt) {
      if (entry.count >= maxCount) return false;
      entry.count += 1;
      return true;
    }
    bucketMap.set(key, { count: 1, resetAt: now + PAIR_WINDOW_MS });
    return true;
  };

  app.use("/api/pair/request", async (c, next) => {
    const ip = resolveClientIp(c);
    if (!checkBoundedRateLimit(joinReqRateMap, ip, 6, Date.now())) {
      return c.json({ error: "入网请求过于频繁，请 5 分钟后再试" }, 429);
    }
    await next();
  });

  app.use("/api/pair/request/:id/poll", async (c, next) => {
    const ip = resolveClientIp(c);
    if (!checkBoundedRateLimit(joinPollRateMap, ip, 180, Date.now())) {
      return c.json({ error: "轮询过于频繁，请稍后再试" }, 429);
    }
    await next();
  });

  app.post("/api/pair/request", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      deviceLabel?: string;
      clientPlatform?: string;
    };
    try {
      const created = deviceJoin.createRequest({
        deviceLabel: body.deviceLabel,
        clientPlatform: body.clientPlatform || c.req.header("user-agent")?.slice(0, 60) || "Apsis Client",
        remoteIp: resolveClientIp(c),
      });
      ctx.wsHub.broadcastAll({
        type: "device.join.updated",
        payload: {
          pendingRequests: deviceJoin.listPending(),
        },
      });
      return c.json(
        {
          request: created.request,
          pollSecret: created.pollSecret,
          environmentId: ctx.environmentId,
          hostname: "",
        },
        201,
      );
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "发起入网审批请求失败" }, 429);
    }
  });

  app.post("/api/pair/request/:id/poll", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { pollSecret?: string };
    const polled = deviceJoin.pollRequest(id, body.pollSecret?.trim() ?? "");
    if (!polled) {
      return c.json({ error: "入网请求不存在或凭据无效" }, 404);
    }
    if (polled.status === "approved") {
      return c.json({
        status: "approved",
        environmentId: ctx.environmentId,
        hostname: os.hostname(),
        deviceId: polled.deviceId,
        label: polled.label,
        accessToken: polled.accessToken,
      });
    }
    return c.json(polled);
  });

  app.use("*", async (c, next) => {
    const p = c.req.path;
    if (p === "/health" || p === "/ws" || p.startsWith("/api/")) {
      await next();
      return;
    }
    const refPort = extractPreviewRefererPort(c.req.header("referer"), c.req.header("host"));
    if (refPort !== null) {
      const cookieToken = extractPreviewCookieToken(c.req.header("cookie"));
      if (previewTokens.verify(cookieToken)) {
        const rawUrl = new URL(c.req.url);
        const qs = rawUrl.searchParams.toString();
        return proxyLoopbackRequest(c.req.raw, refPort, qs ? `${rawUrl.pathname}?${qs}` : rawUrl.pathname, {
          selfPort: ctx.config.port,
          authToken: null,
          previewToken: cookieToken,
        });
      }
    }
    await next();
  });

  // Auth middleware for all remaining /api/* routes
  app.use("/api/*", async (c, next) => {
    const isPreviewProxyPath = c.req.path.startsWith("/api/preview/proxy/");
    const previewCookieToken = isPreviewProxyPath
      ? extractPreviewCookieToken(c.req.header("cookie"))
      : null;
    const previewQueryToken = isPreviewProxyPath
      ? c.req.query(PREVIEW_WS_TOKEN_PARAM)?.trim() || null
      : null;
    const bearerToken = extractBearerToken(c.req.header("authorization"));
    const queryToken = c.req.query("token")?.trim() || null;

    // 预览代理路由接受短期受限预览令牌（pv_...），绝不放行其他任何 /api/*；
    // 优先检查 __apsis_pt 与 Cookie，避免被上游应用自身的 ?token=... 参数误遮挡。
    if (isPreviewProxyPath) {
      const previewCandidates = [previewQueryToken, previewCookieToken, bearerToken, queryToken];
      if (previewCandidates.some((cand) => previewTokens.verify(cand))) {
        await next();
        return;
      }
    }

    const token = bearerToken ?? queryToken ?? previewCookieToken ?? null;
    if (!token) {
      return c.json({ error: "未提供认证令牌" }, 401);
    }
    // 允许本机子进程持临时受限令牌访问页面产物接口（不放开其它任何 API）
    if (
      ctx.localArtifactToken &&
      c.req.path.startsWith("/api/artifacts") &&
      timingSafeStringEqual(token, ctx.localArtifactToken)
    ) {
      await next();
      return;
    }
    const device = ctx.db.findDeviceByTokenHash(sha256(token));
    if (!device) {
      return c.json({ error: "认证令牌无效" }, 401);
    }
    authedDevices.set(c.req.raw, { id: device.id, label: device.label });
    await next();
  });

  // Milestone 3: Trusted Device Management & Join Request Approval (authenticated)
  app.get("/api/devices", (c) => {
    const cur = authedDevices.get(c.req.raw);
    return c.json({
      currentDeviceId: cur?.id ?? null,
      devices: ctx.db.listDevices(),
      pendingRequests: deviceJoin.listPending(),
    });
  });

  app.delete("/api/devices/:id", (c) => {
    const targetId = c.req.param("id");
    const cur = authedDevices.get(c.req.raw);
    const force = c.req.query("force") === "1" || c.req.query("force") === "true";
    if (cur && cur.id === targetId && !force) {
      return c.json({ error: "不能直接撤销当前正在使用的设备，请先在其他设备操作或改用退出连接" }, 400);
    }
    const deleted = ctx.db.deleteDevice(targetId);
    if (!deleted) {
      return c.json({ error: "设备不存在或已被撤销" }, 404);
    }
    // 立即切断被吊销设备的全部实时连接并作废其签发的预览令牌
    ctx.wsHub.disconnectDevice?.(targetId);
    ctx.sseHub?.disconnectDevice?.(targetId);
    previewTokens.revokeByDevice(targetId);
    return c.json({ ok: true, devices: ctx.db.listDevices() });
  });

  app.post("/api/devices/join-requests/:id/approve", async (c) => {
    const reqId = c.req.param("id");
    const cur = authedDevices.get(c.req.raw);
    const body = (await c.req.json().catch(() => ({}))) as { label?: string };
    try {
      const approved = deviceJoin.approveRequest(ctx.db, reqId, {
        approverLabel: cur?.label ?? "受信任设备",
        overrideLabel: body.label ?? null,
      });
      const pendingRequests = deviceJoin.listPending();
      ctx.wsHub.broadcastAll({
        type: "device.join.updated",
        payload: { pendingRequests },
      });
      return c.json({
        request: approved,
        devices: ctx.db.listDevices(),
        pendingRequests,
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "批准入网失败" }, 400);
    }
  });

  app.post("/api/devices/join-requests/:id/deny", (c) => {
    const reqId = c.req.param("id");
    const cur = authedDevices.get(c.req.raw);
    try {
      const denied = deviceJoin.denyRequest(reqId, {
        approverLabel: cur?.label ?? "受信任设备",
      });
      const pendingRequests = deviceJoin.listPending();
      ctx.wsHub.broadcastAll({
        type: "device.join.updated",
        payload: { pendingRequests },
      });
      return c.json({ request: denied, pendingRequests });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "拒绝入网失败" }, 400);
    }
  });

  // Create additional pairing link from an already authenticated client
  app.post("/api/pair/create", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { label?: string };
    const { code, expiresAt } = mintPairingToken(ctx.db, body.label?.trim() || "Android 设备", 30);
    const urls = detectAdvertiseUrls(ctx.config.port);
    return c.json({
      code,
      expiresAt,
      urls,
      pairLink: `apsis://pair?url=${encodeURIComponent(urls[0] ?? "")}&code=${encodeURIComponent(code)}`,
    });
  });

  app.get("/api/bootstrap", async (c) => {
    const includeArchived = c.req.query("archived") === "1";
    // Warm Hub slash commands on first cold bootstrap (bounded 250ms so offline Hub never blocks).
    if (ctx.engines.getAgyCommands().length <= 15) {
      await Promise.race([
        ctx.engines.ensureHubSlashCommandsLoaded(false),
        new Promise((resolve) => setTimeout(resolve, 250)),
      ]);
    }
    const catalog = ctx.engines.getCachedCatalog();
    const agyInventory = buildAgyAccountsPayload(ctx);
    ctx.pullRequests?.scheduleBackgroundWarmup();
    const rawThreads = ctx.db.listThreadSummaries(includeArchived);
    const prHydratedThreads = ctx.pullRequests ? ctx.pullRequests.hydrateThreadSummaries(rawThreads) : rawThreads;
    const hydratedThreads = hydrateThreadSummariesWithSwarm(prHydratedThreads);
    return c.json({
      environmentId: ctx.environmentId,
      hostname: os.hostname(),
      homeDir: os.homedir(),
      projects: ctx.db.listProjects().map((p) => ({
        ...p,
        hasFavicon: hasProjectFavicon(p.rootPath),
      })),
      threads: hydratedThreads,
      models: catalog.models,
      commands: catalog.commands,
      agyCommands: ctx.engines.getAgyCommands(),
      // Antigravity ACP 引擎：每个影子 HOME 一个账号，新建会话时可选。
      agyAccounts: agyInventory.accounts,
      disabledAgyAccounts: agyInventory.disabledAccounts,
      defaultAgyAccountId: agyInventory.defaultAccountId,
      agyQuotaRefreshIntervalMinutes: agyInventory.quotaRefreshIntervalMinutes,
      channels: ctx.channels.listChannels(),
      piProviders: ctx.providers.listProviders(),
      harnessModels: ctx.engines.listHarnessModels(),
      titleNaming: ctx.titleService?.getSettings() ?? {
        mode: "smart",
        channelId: null,
        provider: null,
        modelId: null,
        customPrompt: null,
      },
      titleCandidateModels: ctx.titleService?.listCandidateModels() ?? [],
    });
  });

  app.get("/api/settings/title-naming", async (c) => {
    if (!ctx.titleService) {
      return c.json({
        settings: { mode: "smart", channelId: null, provider: null, modelId: null, customPrompt: null },
        candidates: [],
      });
    }
    const forceRefresh = c.req.query("refresh") === "1";
    const hydrate = c.req.query("hydrate") === "1";
    const candidates =
      forceRefresh || hydrate
        ? await ctx.titleService.refreshCandidateModels(forceRefresh)
        : ctx.titleService.listCandidateModels();
    return c.json({
      settings: ctx.titleService.getSettings(),
      candidates,
    });
  });

  app.put("/api/settings/title-naming", async (c) => {
    if (!ctx.titleService) {
      return c.json({ error: "标题命名服务未初始化" }, 503);
    }
    const body = (await c.req.json().catch(() => ({}))) as {
      mode?: string;
      channelId?: string | null;
      provider?: string | null;
      modelId?: string | null;
      customPrompt?: string | null;
    };
    if (
      body.mode !== undefined &&
      body.mode !== "smart" &&
      body.mode !== "model" &&
      body.mode !== "manual"
    ) {
      return c.json({ error: "mode 必须是 smart / model / manual" }, 400);
    }
    const settings = ctx.titleService.updateSettings({
      mode: body.mode,
      channelId: body.channelId,
      provider: body.provider,
      modelId: body.modelId,
      customPrompt: body.customPrompt,
    });
    return c.json({
      settings,
      candidates: ctx.titleService.listCandidateModels(),
    });
  });

  app.post("/api/catalog/refresh", async (c) => {
    // force：目录已加载时也要重新问一次 pi，否则这个端点等于空转。
    await ctx.engines.warmCatalog(os.homedir(), { force: true });
    return c.json(ctx.engines.getCachedCatalog());
  });

  // ── 单实例 Antigravity 托管运行时与 ACP 原生认证（T3 风格，脱离多账号影子 HOME） ──

  app.get("/api/antigravity/runtime", (c) => {
    return c.json({
      runtime: ctx.engines.getAntigravityManagedRuntime().getStatus(),
      auth: ctx.engines.getAntigravityManagedAuth().getStatus(),
    });
  });

  app.post("/api/antigravity/runtime/check-update", async (c) => {
    const rt = ctx.engines.getAntigravityManagedRuntime();
    try {
      const runtime = await rt.checkForUpdate(true);
      return c.json({
        runtime,
        auth: ctx.engines.getAntigravityManagedAuth().getStatus(),
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "检查 Antigravity 官方更新失败" }, 400);
    }
  });

  const refreshAgyChannelsInBackground = (): void => {
    const agyChannels = ctx.channels.listChannels().filter((ch) => ch.driver === "agy");
    if (agyChannels.length === 0) return;
    void Promise.all(agyChannels.map((ch) => ctx.channels.probeChannel(ch.id).catch(() => null)))
      .then(() => {
        ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels: ctx.channels.listChannels() } });
      })
      .catch(() => null);
  };

  app.post("/api/antigravity/runtime/install", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { forceUpdate?: unknown };
    const rt = ctx.engines.getAntigravityManagedRuntime();
    try {
      // 下载 ~112MB 官方单二进制属于长任务，异步启动并立即返回进度快照，前端轮询 GET /api/antigravity/runtime。
      void rt
        .startInstall({ forceUpdate: body?.forceUpdate === true })
        .then(() => refreshAgyChannelsInBackground())
        .catch(() => {});
      return c.json({ runtime: rt.getStatus() }, 202);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "启动托管运行时安装失败" }, 400);
    }
  });

  app.post("/api/antigravity/runtime/install/cancel", (c) => {
    const rt = ctx.engines.getAntigravityManagedRuntime();
    const cancelled = rt.cancelInstall();
    return c.json({ cancelled, runtime: rt.getStatus() });
  });

  app.delete("/api/antigravity/runtime", async (c) => {
    const rt = ctx.engines.getAntigravityManagedRuntime();
    try {
      const status = await rt.uninstallManaged();
      refreshAgyChannelsInBackground();
      return c.json({
        runtime: status,
        auth: ctx.engines.getAntigravityManagedAuth().getStatus(),
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "卸载托管运行时失败" }, 400);
    }
  });

  app.put("/api/antigravity/runtime/config", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      binaryPath?: string;
      authMethod?: "oauth-personal" | "oauth-business" | "gemini-api-key" | "agent-platform";
      apiKey?: string | null;
      gcpProject?: string;
      gcpLocation?: string;
      orchestrator?: { planner?: string; executor?: string } | null;
    };
    const rt = ctx.engines.getAntigravityManagedRuntime();
    try {
      const runtime = await rt.updateConfig(body);
      refreshAgyChannelsInBackground();
      return c.json({
        runtime,
        auth: ctx.engines.getAntigravityManagedAuth().getStatus(),
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "更新 Antigravity 运行时配置失败" }, 400);
    }
  });

  app.get("/api/antigravity/auth", (c) => {
    return c.json({ auth: ctx.engines.getAntigravityManagedAuth().getStatus() });
  });

  app.post("/api/antigravity/auth/start", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { forceRelogin?: unknown };
    try {
      const auth = await ctx.engines
        .getAntigravityManagedAuth()
        .startAuth({ forceRelogin: body?.forceRelogin === true });
      return c.json({ auth });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "启动 Antigravity 认证失败" }, 400);
    }
  });

  app.post("/api/antigravity/auth/callback", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { flowId?: string; callbackUrl?: string };
    const callbackUrl = typeof body.callbackUrl === "string" ? body.callbackUrl.trim() : "";
    if (!callbackUrl) {
      return c.json({ error: "请粘贴授权码或完整的登录回跳链接" }, 400);
    }
    try {
      const auth = await ctx.engines
        .getAntigravityManagedAuth()
        .submitCallback(body.flowId?.trim() || undefined, callbackUrl);
      refreshAgyChannelsInBackground();
      return c.json({ auth });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "提交登录回调失败" }, 400);
    }
  });

  app.post("/api/antigravity/auth/cancel", (c) => {
    const auth = ctx.engines.getAntigravityManagedAuth().cancelAuth();
    return c.json({ auth });
  });

  app.post("/api/antigravity/auth/logout", async (c) => {
    const auth = await ctx.engines.getAntigravityManagedAuth().logout();
    refreshAgyChannelsInBackground();
    return c.json({
      auth,
      runtime: ctx.engines.getAntigravityManagedRuntime().getStatus(),
    });
  });

  // ── 兼容旧版多账号接口（第二步清理 Android 多账号 UI 时再统一移除） ──
  app.get("/api/antigravity/accounts", (c) => {
    return c.json(buildAgyAccountsPayload(ctx));
  });

  // 应用内登录：`agy login --no-browser` 打印授权链接 → 用户贴回授权码/回调 URL → 凭据落影子 HOME。
  const agyLogin =
    ctx.agyLogin ??
    new AgyAccountLoginService({
      resolveRuntime: () => ctx.engines.resolveAgyRuntime(),
      accountsDir: ctx.config.agyAccountsDir,
    });

  /** 发起登录：不传 accountId 表示新建一个账号目录，传则重新登录既有账号。 */
  app.post("/api/antigravity/accounts/login", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { accountId?: string | null };
    const requested = body.accountId?.trim() || null;
    try {
      let target: { id: string; homePath: string };
      if (requested) {
        const account = ctx.engines.listAgyAccounts().find((item) => item.id === requested);
        if (!account) return c.json({ error: `Antigravity 账号不存在: ${requested}` }, 404);
        target = { id: account.id, homePath: account.homePath };
      } else {
        target = ctx.engines.createAgyAccountHome();
      }
      const flow = await agyLogin.start(target.id, target.homePath);
      return c.json({ ...flow, createdAccount: !requested });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "启动 Antigravity 登录失败" }, 400);
    }
  });

  /** 查询进行中的登录流程（手机端刷新后可恢复授权链接）。 */
  app.get("/api/antigravity/accounts/:id/login", (c) => {
    return c.json({ login: agyLogin.snapshot(c.req.param("id")) });
  });

  /** 回填授权码或整段回调 URL，等 agy 完成登录。 */
  app.post("/api/antigravity/accounts/:id/login", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { code?: string };
    if (typeof body.code !== "string" || body.code.trim() === "") {
      return c.json({ error: "请提供授权码或回调 URL" }, 400);
    }
    try {
      const done = await agyLogin.submit(id, body.code);
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      const state = snapshot.accounts.find((item) => item.id === done.accountId);
      return c.json({ account: state ?? toAgyAccountJson({ ...done.account, enabled: true }), ...snapshot });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "Antigravity 登录失败" }, 400);
    }
  });

  /** 取消进行中的登录。 */
  app.delete("/api/antigravity/accounts/:id/login", (c) => {
    return c.json({ cancelled: agyLogin.cancel(c.req.param("id")) });
  });

  /** 登出：清除该账号保存的凭据（账号目录保留，可再登录）。 */
  app.post("/api/antigravity/accounts/:id/logout", async (c) => {
    const id = c.req.param("id");
    try {
      const homePath = ctx.engines.resolveAgyHomePath(id);
      await agyLogin.logout(homePath);
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      return c.json({ ok: true, ...snapshot });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "Antigravity 登出失败" }, 400);
    }
  });

  const agyCapabilities =
    ctx.agyCapabilities ??
    new AgyCapabilitiesService({
      resolveAgyBin: () => {
        const installed = ctx.engines.getAntigravityManagedRuntime().resolveInstallation();
        if (installed && installed.harnessPath === null) {
          return installed.executablePath;
        }
        return ctx.config.agyBin || "agy";
      },
    });
  const hubCapsBridge = new HubCapabilitiesBridge();
  const agyReclaim =
    ctx.agyReclaim ??
    new AgyStorageReclaimService({
      dataDir: ctx.config.dataDir,
      db: ctx.db,
      capabilities: agyCapabilities,
      resolveTargetRoots: () => {
        const hostHome = os.homedir();
        const managedRt = ctx.engines.getAntigravityManagedRuntime();
        const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
        const targets: Array<{ readonly cliRoot: string; readonly profileDir: string | null; readonly homePath: string }> = [];
        if (profileDir) {
          targets.push({ cliRoot: path.join(profileDir, "antigravity-acp"), profileDir, homePath: hostHome });
        }
        targets.push({ cliRoot: path.join(hostHome, ".gemini", "antigravity-cli"), profileDir: null, homePath: hostHome });
        return targets;
      },
    });

  // Antigravity 能力中心：聚合 MCP、插件、工作区/全局 Rules & Skills & Hooks、存储占用与 CLI 版本。
  /** ACP 官方会话清单（session/list），无活动 agy 进程时回落空列表并标出来源。 */
  app.get("/api/antigravity/sessions", async (c) => {
    const native = await ctx.engines.listAgyNativeSessions();
    return c.json({
      source: native ? "acp" : "unavailable",
      sessions: native ?? [],
    });
  });

  app.get("/api/antigravity/capabilities", async (c) => {
    const threadId = c.req.query("threadId")?.trim() || null;
    const rawCwd = c.req.query("cwd")?.trim() || null;
    const accountIdParam = c.req.query("accountId")?.trim() || null;
    const force = c.req.query("force") === "1" || c.req.query("force") === "true";
    const thread = threadId ? ctx.db.getThreadSummary(threadId) : null;
    const workspacePath = rawCwd ?? thread?.cwd ?? null;
    const accountId = accountIdParam ?? thread?.agyAccount ?? null;
    const homePath = ctx.engines.resolveAgyHomePath(accountId);
    const managedRt = ctx.engines.getAntigravityManagedRuntime();
    const managedInstall = managedRt.resolveInstallation();
    const profileDir = managedInstall !== null ? managedRt.profileDir : null;
    const managedVersion = managedInstall?.version ?? null;
    try {
      const hubClient = ctx.engines.getHubClient();
      if (force && hubClient) {
        await hubClient.refreshMcpServers().catch(() => null);
      }
      const rawOverview = await agyCapabilities.getOverview({
        homePath,
        profileDir,
        managedVersion,
        workspacePath,
        force,
      });
      const overview = await hubCapsBridge.enrichOverview(rawOverview, hubClient);
      return c.json({
        ...overview,
        storage: {
          ...overview.storage,
          reclaimPolicy: agyReclaim.getPolicy(),
        },
      });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Antigravity 能力中心失败" },
        500,
      );
    }
  });

  app.get("/api/antigravity/customization", (c) => {
    const filePath = c.req.query("path")?.trim() || "";
    const threadId = c.req.query("threadId")?.trim() || null;
    const rawCwd = c.req.query("cwd")?.trim() || null;
    const thread = threadId ? ctx.db.getThreadSummary(threadId) : null;
    const workspacePath = rawCwd ?? thread?.cwd ?? null;
    try {
      const result = agyCapabilities.readCustomizationFile({ filePath, workspacePath });
      return c.json(result);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取规则或技能内容失败" },
        400,
      );
    }
  });

  app.put("/api/antigravity/customization", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      path?: string;
      content?: string;
      threadId?: string;
      cwd?: string;
    };
    const thread = body.threadId ? ctx.db.getThreadSummary(body.threadId) : null;
    const workspacePath = body.cwd?.trim() || thread?.cwd || null;
    try {
      const result = agyCapabilities.writeCustomizationFile({
        filePath: body.path ?? "",
        content: typeof body.content === "string" ? body.content : "",
        workspacePath,
      });
      return c.json(result);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "保存规则文件失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/mcp", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      transport?: "stdio" | "http";
      commandOrUrl?: string;
      args?: string[];
      env?: Record<string, string>;
    };
    try {
      const managedRt = ctx.engines.getAntigravityManagedRuntime();
      const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
      await agyCapabilities.addMcpServer(
        {
          name: body.name ?? "",
          transport: body.transport,
          commandOrUrl: body.commandOrUrl ?? "",
          args: body.args,
          env: body.env,
        },
        { profileDir },
      );
      await ctx.engines.getHubClient()?.refreshMcpServers().catch(() => null);
      return c.json({ ok: true });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "新增 MCP 服务失败" }, 400);
    }
  });

  app.post("/api/antigravity/mcp/:name/toggle", async (c) => {
    const name = c.req.param("name");
    const body = (await c.req.json().catch(() => ({}))) as {
      enabled?: boolean;
      hubServerName?: string;
    };
    const enabled = body.enabled !== false;
    try {
      const managedRt = ctx.engines.getAntigravityManagedRuntime();
      const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
      const hubClient = ctx.engines.getHubClient();
      const hubTarget = body.hubServerName?.trim() || name;
      let toggledViaHub = false;
      if (hubClient && (await hubClient.checkHealth().catch(() => false))) {
        try {
          await hubCapsBridge.toggleHubMcpServer(hubClient, hubTarget, enabled);
          toggledViaHub = true;
        } catch {
          toggledViaHub = false;
        }
      }
      if (toggledViaHub) {
        // Best-effort sync back to mcp_config.json for global custom servers (plugin MCPs aren't in mcp_config.json).
        await agyCapabilities.toggleMcpServer(name, enabled, { profileDir }).catch(() => null);
      } else {
        await agyCapabilities.toggleMcpServer(name, enabled, { profileDir });
        await hubClient?.refreshMcpServers().catch(() => null);
      }
      return c.json({ ok: true, name, hubServerName: hubTarget, enabled, viaHub: toggledViaHub });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "切换 MCP 状态失败" }, 400);
    }
  });

  app.delete("/api/antigravity/mcp/:name", async (c) => {
    const name = c.req.param("name");
    try {
      const managedRt = ctx.engines.getAntigravityManagedRuntime();
      const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
      await agyCapabilities.removeMcpServer(name, { profileDir });
      await ctx.engines.getHubClient()?.refreshMcpServers().catch(() => null);
      return c.json({ ok: true, name });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "移除 MCP 服务失败" }, 400);
    }
  });

  app.post("/api/antigravity/plugins/:name/toggle", async (c) => {
    const name = c.req.param("name");
    const body = (await c.req.json().catch(() => ({}))) as { enabled?: boolean };
    const enabled = body.enabled !== false;
    try {
      const profileDir = ctx.engines.getAntigravityManagedRuntime().profileDir;
      await agyCapabilities.togglePlugin(name, enabled, { profileDir });
      hubCapsBridge.invalidateCache();
      ctx.engines.invalidateHubSlashCommands();
      return c.json({ ok: true, name, enabled });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "切换插件状态失败" }, 400);
    }
  });

  // ---- Antigravity Hub 插件商店、自定义市场与全局权限控制面 ----
  app.get("/api/antigravity/marketplace", async (c) => {
    const query = c.req.query("query") ?? "";
    const force = c.req.query("force") === "1" || c.req.query("force") === "true";
    try {
      const catalog = await hubCapsBridge.getMarketplaceCatalog(ctx.engines.getHubClient(), {
        query,
        force,
      });
      return c.json(catalog);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Antigravity 插件商店失败" },
        502,
      );
    }
  });

  app.get("/api/antigravity/marketplace/item", async (c) => {
    const id = c.req.query("id")?.trim() ?? "";
    try {
      const detail = await hubCapsBridge.getMarketplaceItemDetail(ctx.engines.getHubClient(), id);
      return c.json(detail);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取插件详情失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/marketplace/install", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      id?: string;
      isUpgrade?: boolean;
    };
    try {
      const res = await hubCapsBridge.installMarketplacePlugin(ctx.engines.getHubClient(), {
        id: body.id ?? "",
        isUpgrade: body.isUpgrade === true,
      });
      agyCapabilities.invalidatePluginsCache();
      ctx.engines.invalidateHubSlashCommands();
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "安装或升级插件失败" },
        400,
      );
    }
  });

  app.delete("/api/antigravity/plugins/:pluginId", async (c) => {
    const pluginId = c.req.param("pluginId");
    try {
      const res = await hubCapsBridge.uninstallPlugin(ctx.engines.getHubClient(), pluginId);
      agyCapabilities.invalidatePluginsCache();
      ctx.engines.invalidateHubSlashCommands();
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "卸载插件失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/marketplaces", async (c) => {
    try {
      const marketplaces = await hubCapsBridge.listCustomMarketplaces(ctx.engines.getHubClient());
      return c.json({ marketplaces });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取自定义市场失败" },
        502,
      );
    }
  });

  app.post("/api/antigravity/marketplaces", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      source?: string;
      gitRef?: string;
      autoSync?: boolean;
    };
    try {
      const res = await hubCapsBridge.addCustomMarketplace(ctx.engines.getHubClient(), {
        source: body.source ?? "",
        gitRef: body.gitRef,
        autoSync: body.autoSync,
      });
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "添加自定义市场失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/marketplaces/:name/sync", async (c) => {
    const name = c.req.param("name");
    try {
      const res = await hubCapsBridge.syncCustomMarketplace(ctx.engines.getHubClient(), name);
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "同步自定义市场失败" },
        400,
      );
    }
  });

  app.delete("/api/antigravity/marketplaces/:name", async (c) => {
    const name = c.req.param("name");
    try {
      const res = await hubCapsBridge.removeCustomMarketplace(ctx.engines.getHubClient(), name);
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "移除自定义市场失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/permissions", async (c) => {
    try {
      const permissions = await hubCapsBridge.getPermissions(ctx.engines.getHubClient());
      return c.json(permissions);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Hub 权限配置失败" },
        502,
      );
    }
  });

  app.put("/api/antigravity/permissions", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      globalPreset?: string;
      preset?: string;
      artifactReviewMode?: string | null;
      grants?: { allow?: string[]; deny?: string[]; ask?: string[] } | null;
    };
    try {
      const permissions = await hubCapsBridge.updatePermissions(ctx.engines.getHubClient(), {
        preset: body.globalPreset ?? body.preset,
        artifactReviewMode: body.artifactReviewMode,
        grants: body.grants,
      });
      return c.json(permissions);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "更新 Hub 权限设置失败" },
        400,
      );
    }
  });

  // ---- Milestone 4: Hub Control Plane, 20K Token Base, Build-with-Google, Diagnostics & AI Feed ----

  app.get("/api/antigravity/hub/control-plane", async (c) => {
    try {
      const state = await ctx.engines.getHubControlPlaneSettings();
      return c.json(state);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Hub 控制面配置失败" },
        502,
      );
    }
  });

  app.put("/api/antigravity/hub/control-plane", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      useAiCredits?: boolean;
      responseLanguage?: string | null;
      queuedMessageDeliveryStrategy?: string | null;
    };
    try {
      const state = await ctx.engines.updateHubControlPlaneSettings(body);
      return c.json(state);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "更新 Hub 控制面配置失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/token-base", async (c) => {
    const cwd = c.req.query("cwd") ?? c.req.query("workspacePath") ?? null;
    try {
      const audit = await hubCapsBridge.getTokenBaseAudit(ctx.engines.getHubClient(), cwd);
      return c.json(audit);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 20K Token 预算审计失败" },
        502,
      );
    }
  });

  app.get("/api/antigravity/build-with-google", async (c) => {
    try {
      const catalog = await hubCapsBridge.getBuildWithGoogleCatalog(ctx.engines.getHubClient());
      return c.json(catalog);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Google 官方插件列表失败" },
        502,
      );
    }
  });

  app.post("/api/antigravity/build-with-google/install", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { uid?: string; pluginId?: string };
    try {
      const res = await hubCapsBridge.installBuildWithGooglePlugin(
        ctx.engines.getHubClient(),
        body.uid ?? body.pluginId ?? "",
      );
      agyCapabilities.invalidatePluginsCache();
      ctx.engines.invalidateHubSlashCommands();
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "安装 Google 官方插件失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/hub/diagnostics", async (c) => {
    try {
      const diag = await hubCapsBridge.getHubDiagnostics(ctx.engines.getHubClient());
      return c.json(diag);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Hub 实时诊断日志失败" },
        502,
      );
    }
  });

  app.get("/api/antigravity/hub/feed", async (c) => {
    const rawLimit = Number(c.req.query("limit") ?? "8");
    const limit = Number.isFinite(rawLimit) ? rawLimit : 8;
    try {
      const feed = await ctx.engines.getHubFeedBatch(limit);
      return c.json(feed);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Hub AI 动态失败" },
        502,
      );
    }
  });

  // ---- Milestone 5: Hub Full-Duplex Live Voice Health & Presets ----

  app.get("/api/antigravity/hub/voice/health", async (c) => {
    try {
      const health = await fetchHubVoiceHealth(ctx.engines.getHubClient());
      return c.json(health);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Hub 语音服务状态失败" },
        502,
      );
    }
  });

  // ---- Milestone 6: Swarm Board, PTY Terminals, Interactive MCP Apps & Native Memory CRUD ----

  app.get("/api/antigravity/hub/swarms", (c) => {
    const rawLimit = Number(c.req.query("limit") ?? "10");
    const swarms = ctx.engines.listHubRecentSwarms(Number.isFinite(rawLimit) ? rawLimit : 10);
    return c.json({ swarms });
  });

  app.get("/api/antigravity/hub/swarms/resolve", (c) => {
    const uri = c.req.query("uri")?.trim() ?? "";
    if (!uri) {
      return c.json({ error: "缺少 uri 参数" }, 400);
    }
    return c.json(ctx.engines.resolveSidecarSwarmUri(uri));
  });

  app.get("/api/antigravity/hub/swarms/:swarmId", (c) => {
    const swarmId = c.req.param("swarmId")?.trim() ?? "";
    if (!swarmId || !/^[A-Za-z0-9._-]+$/.test(swarmId)) {
      return c.json({ error: "无效的蜂群 ID" }, 400);
    }
    const channel = c.req.query("channel")?.trim() || null;
    const sinceRaw = c.req.query("since")?.trim();
    const beforeRaw = c.req.query("before")?.trim();
    const limitRaw = c.req.query("limit")?.trim();
    const since = sinceRaw ? Number.parseInt(sinceRaw, 10) : null;
    const before = beforeRaw ? Number.parseInt(beforeRaw, 10) : null;
    const limit = limitRaw ? Number.parseInt(limitRaw, 10) : null;
    return c.json(
      ctx.engines.getHubSwarmSnapshotByConvId(swarmId, {
        channel,
        since: since !== null && Number.isFinite(since) ? since : null,
        before: before !== null && Number.isFinite(before) ? before : null,
        limit: limit !== null && Number.isFinite(limit) ? limit : null,
      }),
    );
  });

  app.get("/api/antigravity/hub/swarms/:swarmId/members/:memberKey/transcript", (c) => {
    const swarmId = c.req.param("swarmId")?.trim() ?? "";
    const memberKey = c.req.param("memberKey")?.trim() ?? "";
    if (!swarmId || !/^[A-Za-z0-9._-]+$/.test(swarmId)) {
      return c.json({ error: "无效的蜂群 ID" }, 400);
    }
    const full = c.req.query("full") === "1" || c.req.query("full") === "true";
    const limitRaw = c.req.query("limit")?.trim();
    const defaultLimit = full ? 2000 : 200;
    const maxLimit = full ? 2000 : 800;
    const parsedLimit = limitRaw ? Number.parseInt(limitRaw, 10) : defaultLimit;
    const stepLimit = Number.isFinite(parsedLimit) && parsedLimit > 0 ? Math.min(maxLimit, parsedLimit) : defaultLimit;
    try {
      const transcript = ctx.engines.readSwarmMemberTranscriptByConvId(swarmId, memberKey, {
        full,
        stepLimit,
      });
      return c.json(transcript);
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status =
          err.code === "NOT_FOUND"
            ? 404
            : err.code === "FORBIDDEN"
              ? 403
              : err.code === "TOO_LARGE"
                ? 413
                : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取蜂群成员轨迹失败" }, 500);
    }
  });

  app.get("/api/antigravity/hub/swarms/:swarmId/screenshots/:screenshotId", (c) => {
    const swarmId = c.req.param("swarmId")?.trim() ?? "";
    const screenshotId = c.req.param("screenshotId")?.trim() ?? "";
    if (!swarmId || !/^[A-Za-z0-9._-]+$/.test(swarmId)) {
      return c.json({ error: "无效的蜂群 ID" }, 400);
    }
    const fallbackPath = c.req.query("path")?.trim() || null;
    try {
      const asset = ctx.engines.readSwarmScreenshotByConvId(swarmId, screenshotId, fallbackPath);
      const ifNoneMatch = c.req.header("if-none-match")?.trim();
      if (ifNoneMatch && ifNoneMatch === asset.etag) {
        return new Response(null, {
          status: 304,
          headers: {
            ETag: asset.etag,
            "Cache-Control": "private, max-age=3600",
            "X-Content-Type-Options": "nosniff",
          },
        });
      }
      return new Response(new Uint8Array(asset.buffer), {
        status: 200,
        headers: {
          "Content-Type": asset.mimeType,
          "Content-Length": String(asset.buffer.byteLength),
          "Content-Disposition": `inline; filename="${asset.fileName.replace(/["\\;\r\n]/g, "_")}"`,
          "Cache-Control": "private, max-age=3600",
          "X-Content-Type-Options": "nosniff",
          ETag: asset.etag,
        },
      });
    } catch (err) {
      if (err instanceof SwarmAssetError || err instanceof AgySubagentError) {
        const status =
          err.code === "NOT_FOUND"
            ? 404
            : err.code === "FORBIDDEN"
              ? 403
              : err.code === "TOO_LARGE"
                ? 413
                : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取蜂群截图失败" }, 500);
    }
  });

  app.post("/api/hub/terminals/:tid/input", async (c) => {
    const tid = c.req.param("tid");
    const body = (await c.req.json().catch(() => ({}))) as {
      data?: string;
      cols?: number;
      rows?: number;
    };
    try {
      const res = await sendHubTerminalInput(ctx.engines.getHubClient(), {
        terminalId: tid,
        data: body.data,
        cols: body.cols,
        rows: body.rows,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "写入终端失败" }, 400);
    }
  });

  app.delete("/api/hub/terminals/:tid", async (c) => {
    const tid = c.req.param("tid");
    try {
      const res = await closeHubTerminal(ctx.engines.getHubClient(), tid, true);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "关闭终端失败" }, 400);
    }
  });

  app.post("/api/hub/mcp-apps/launch", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      serverName?: string;
      toolName?: string;
      argumentsJson?: string;
      cascadeId?: string;
    };
    try {
      const res = await hubCapsBridge.launchMcpApp(ctx.engines.getHubClient(), {
        serverName: body.serverName ?? "",
        toolName: body.toolName ?? "",
        argumentsJson: body.argumentsJson,
        cascadeId: body.cascadeId,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "启动 MCP App 失败" }, 400);
    }
  });

  app.post("/api/hub/mcp-apps/call-tool", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      serverName?: string;
      toolName?: string;
      argumentsJson?: string;
      cascadeId?: string;
      appResourceUri?: string;
    };
    try {
      const res = await hubCapsBridge.callMcpAppTool(ctx.engines.getHubClient(), {
        serverName: body.serverName ?? "",
        toolName: body.toolName ?? "",
        argumentsJson: body.argumentsJson,
        cascadeId: body.cascadeId,
        appResourceUri: body.appResourceUri,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "调用 MCP App 工具失败" }, 400);
    }
  });

  app.get("/api/hub/mcp-apps/resource", async (c) => {
    const serverName = c.req.query("serverName") ?? "";
    const uri = c.req.query("uri") ?? "";
    if (!serverName.trim() || !uri.trim()) {
      return c.json({ error: "缺少 serverName 或 uri" }, 400);
    }
    try {
      const res = await hubCapsBridge.getMcpAppResourceHtml(ctx.engines.getHubClient(), {
        serverName: serverName.trim(),
        uri: uri.trim(),
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取 MCP App HTML 失败" }, 502);
    }
  });

  app.get("/api/hub/native-memories", async (c) => {
    const scope = c.req.query("scope")?.trim() || undefined;
    try {
      const res = await hubCapsBridge.listNativeMemories(ctx.engines.getHubClient(), scope);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取原生记忆列表失败" }, 502);
    }
  });

  app.get("/api/hub/native-memories/item", async (c) => {
    const scope = c.req.query("scope")?.trim() ?? "global";
    const memPath = c.req.query("path")?.trim() ?? "";
    if (!memPath) return c.json({ error: "缺少 path 参数" }, 400);
    try {
      const res = await hubCapsBridge.getNativeMemoryItem(ctx.engines.getHubClient(), scope, memPath);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取记忆内容失败" }, 502);
    }
  });

  app.put("/api/hub/native-memories/item", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      scope?: string;
      path?: string;
      content?: string;
      expectedEtag?: string;
    };
    if (!body.path?.trim()) return c.json({ error: "缺少记忆路径" }, 400);
    try {
      const res = await hubCapsBridge.putNativeMemoryItem(ctx.engines.getHubClient(), {
        scope: body.scope?.trim() || "global",
        path: body.path.trim(),
        content: body.content ?? "",
        expectedEtag: body.expectedEtag,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "保存记忆失败" }, 400);
    }
  });

  app.delete("/api/hub/native-memories/item", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      scope?: string;
      path?: string;
      expectedEtag?: string;
    };
    const scope = body.scope?.trim() || c.req.query("scope")?.trim() || "global";
    const memPath = body.path?.trim() || c.req.query("path")?.trim() || "";
    if (!memPath) return c.json({ error: "缺少记忆路径" }, 400);
    try {
      const res = await hubCapsBridge.deleteNativeMemoryItem(ctx.engines.getHubClient(), {
        scope,
        path: memPath,
        expectedEtag: body.expectedEtag,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "删除记忆失败" }, 400);
    }
  });

  app.delete("/api/hub/native-memories", async (c) => {
    const scope = c.req.query("scope")?.trim() || undefined;
    try {
      const res = await hubCapsBridge.clearNativeMemories(ctx.engines.getHubClient(), scope);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "清空记忆失败" }, 400);
    }
  });

  app.delete("/api/antigravity/plugins/grants", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as Record<string, unknown>;
    try {
      const permissions = await hubCapsBridge.revokePluginGrant(ctx.engines.getHubClient(), body);
      return c.json(permissions);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "撤销插件权限失败" },
        400,
      );
    }
  });

  // ---- Antigravity Hub 多账号切号（Bearer Token 鉴权） ----

  const buildHubAccountsState = () => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return null;
    return {
      accounts: mgr.listAccounts(),
      activeAccount: mgr.getActiveAccount(),
      pendingLogin: mgr.getPendingLogin(),
      availableModels: ctx.engines.getHubAvailableModelIds(),
    };
  };

  app.get("/api/hub/accounts", (c) => {
    const state = buildHubAccountsState();
    if (!state) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    return c.json(state);
  });

  app.post("/api/hub/accounts/switch", async (c) => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as { account?: string };
    try {
      const account = await mgr.switchAccount(body.account ?? "");
      return c.json({ account, ...buildHubAccountsState() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  app.post("/api/hub/accounts/login/start", async (c) => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as { label?: string };
    try {
      const pendingLogin = await mgr.startAddAccountLogin(body.label ?? null);
      return c.json({ pendingLogin, ...buildHubAccountsState() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  app.post("/api/hub/accounts/login/submit", async (c) => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as { code?: string };
    try {
      const account = await mgr.submitAddAccountCode(body.code ?? "");
      return c.json({ account, ...buildHubAccountsState() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  app.post("/api/hub/accounts/login/cancel", async (c) => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    try {
      await mgr.cancelAddAccountLogin();
      return c.json({ ok: true, ...buildHubAccountsState() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  app.post("/api/hub/accounts/label", async (c) => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as { account?: string; label?: string | null };
    try {
      const account = await mgr.updateAccountLabel(body.account ?? "", body.label ?? null);
      return c.json({ account, ...buildHubAccountsState() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  app.post("/api/hub/accounts/remove", async (c) => {
    const mgr = ctx.engines.getHubAccountManager();
    if (!mgr) return c.json({ error: "Hub 多账号管理未启用" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as { account?: string };
    try {
      const res = await mgr.removeAccount(body.account ?? "");
      return c.json({ ...res, ...buildHubAccountsState() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  // ---- Antigravity Hub MCP & 插件 OAuth 远程授权码闭环 + 后台任务 ----

  app.post("/api/antigravity/auth/mcp/:serverName/start", async (c) => {
    const serverName = c.req.param("serverName");
    try {
      const res = await hubCapsBridge.startMcpOAuth(ctx.engines.getHubClient(), serverName);
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "获取 MCP 授权链接失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/auth/mcp/:serverName/complete", async (c) => {
    const serverName = c.req.param("serverName");
    const body = (await c.req.json().catch(() => ({}))) as { authorizationCode?: string };
    try {
      const res = await hubCapsBridge.completeMcpOAuth(
        ctx.engines.getHubClient(),
        serverName,
        body.authorizationCode ?? "",
      );
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "提交 MCP 授权码失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/auth/mcp/:serverName/disconnect", async (c) => {
    const serverName = c.req.param("serverName");
    const body = (await c.req.json().catch(() => ({}))) as { account?: string };
    try {
      const res = await hubCapsBridge.disconnectMcpOAuth(
        ctx.engines.getHubClient(),
        serverName,
        body.account,
      );
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "断开 MCP 授权失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/auth/plugin/start", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      plugin?: string;
      provider?: string;
      accountId?: string;
      addAccount?: boolean;
    };
    try {
      const res = await hubCapsBridge.startPluginAuth(ctx.engines.getHubClient(), {
        plugin: body.plugin ?? "",
        provider: body.provider ?? "",
        accountId: body.accountId,
        addAccount: body.addAccount,
      });
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "获取插件授权链接失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/auth/plugin/complete", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      plugin?: string;
      provider?: string;
      secret?: string;
      authorizationCode?: string;
      accountId?: string;
      addAccount?: boolean;
    };
    try {
      const res = await hubCapsBridge.completePluginAuth(ctx.engines.getHubClient(), {
        plugin: body.plugin ?? "",
        provider: body.provider ?? "",
        secret: body.secret ?? body.authorizationCode ?? "",
        accountId: body.accountId,
        addAccount: body.addAccount,
      });
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "提交插件授权失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/auth/plugin/sign-out", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      plugin?: string;
      provider?: string;
      accountId?: string;
    };
    try {
      const res = await hubCapsBridge.signOutPluginAuth(ctx.engines.getHubClient(), {
        plugin: body.plugin ?? "",
        provider: body.provider ?? "",
        accountId: body.accountId,
      });
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "退出插件账号失败" },
        400,
      );
    }
  });

  app.post("/api/antigravity/auth/plugin/default-account", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      plugin?: string;
      provider?: string;
      accountId?: string;
    };
    try {
      const res = await hubCapsBridge.setDefaultPluginAuthAccount(ctx.engines.getHubClient(), {
        plugin: body.plugin ?? "",
        provider: body.provider ?? "",
        accountId: body.accountId ?? "",
      });
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "切换插件默认账号失败" },
        400,
      );
    }
  });

  // ---- Milestone 3: Cloud MCP Catalog (99 templates) & Live MCP Resources ----

  app.get("/api/antigravity/cloud-mcp", async (c) => {
    const query = c.req.query("q") ?? "";
    const force = c.req.query("force") === "1" || c.req.query("force") === "true";
    try {
      const catalog = await hubCapsBridge.getCloudMcpCatalog(ctx.engines.getHubClient(), {
        query,
        force,
      });
      return c.json(catalog);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取云端 MCP 市场失败" },
        502,
      );
    }
  });

  app.post("/api/antigravity/cloud-mcp/install", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      id?: string;
      variables?: Record<string, string>;
    };
    const managedRt = ctx.engines.getAntigravityManagedRuntime();
    const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
    try {
      const res = await hubCapsBridge.installCloudMcpTemplate(ctx.engines.getHubClient(), {
        id: body.id ?? "",
        variables: body.variables,
        profileDir,
      });
      ctx.engines.invalidateHubSlashCommands();
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "安装云端 MCP 失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/mcp/resources", async (c) => {
    const serverName = c.req.query("serverName") ?? null;
    try {
      const res = await hubCapsBridge.listMcpResources(ctx.engines.getHubClient(), serverName);
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 MCP 资源列表失败" },
        502,
      );
    }
  });

  app.get("/api/antigravity/mcp/resource-preview", async (c) => {
    const serverName = c.req.query("serverName") ?? "";
    const uri = c.req.query("uri") ?? "";
    const name = c.req.query("name") ?? null;
    const cwd = c.req.query("cwd") ?? null;
    try {
      const res = await hubCapsBridge.readMcpResourcePreview(ctx.engines.getHubClient(), {
        serverName,
        uri,
        name,
        agyCapabilities,
        workspacePath: cwd,
      });
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "预览 MCP 资源失败" },
        400,
      );
    }
  });

  // ---- Antigravity Hub Orchestrator（规划/执行双模型配置） ----

  app.get("/api/antigravity/orchestrator-settings", async (c) => {
    const force = c.req.query("force") === "1" || c.req.query("force") === "true";
    try {
      const state = await ctx.engines.getHubOrchestratorSettings(force);
      return c.json(state);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Orchestrator 模型配置失败" },
        502,
      );
    }
  });

  app.put("/api/antigravity/orchestrator-settings", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      mode?: string | null;
      plannerModelId?: string | null;
      executorModelId?: string | null;
    };
    try {
      const state = await ctx.engines.updateHubOrchestratorSettings({
        mode: body.mode,
        plannerModelId: body.plannerModelId,
        executorModelId: body.executorModelId,
      });
      return c.json(state);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "保存 Orchestrator 模型配置失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/background-tasks", async (c) => {
    try {
      const res = await hubCapsBridge.listBackgroundTasks(ctx.engines.getHubClient());
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 Hub 后台任务失败" },
        502,
      );
    }
  });

  app.post("/api/antigravity/conversations/compact", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      accountId?: string;
      threadId?: string;
      scope?: "all" | "thread";
      sessionIds?: string[];
      dryRun?: boolean;
      undo?: boolean;
    };
    try {
      const thread = body.threadId ? ctx.db.getThreadSummary(body.threadId) : null;
      const homePath = ctx.engines.resolveAgyHomePath(body.accountId ?? thread?.agyAccount ?? null);
      const ids =
        body.sessionIds && body.sessionIds.length > 0
          ? body.sessionIds
          : body.scope === "all"
            ? []
            : thread?.agySessionId
              ? [thread.agySessionId]
              : [];
      const managedRt = ctx.engines.getAntigravityManagedRuntime();
      const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
      const result = await agyCapabilities.compactConversations({
        homePath,
        profileDir,
        sessionIds: ids,
        dryRun: body.dryRun === true,
        undo: body.undo === true,
      });
      return c.json(result);
    } catch (err) {
      const raw = err instanceof Error ? err.message : "压缩会话失败";
      const friendly =
        /ENOENT|spawn (?:agy|antigravity)/i.test(raw) &&
        ctx.engines.getAntigravityManagedRuntime().resolveInstallation() !== null
          ? "当前为独立托管运行时，未安装 agy CLI 批量压缩工具；请在具体聊天会话中使用 /compact 或上下文面板压缩当前对话"
          : raw;
      return c.json({ error: friendly }, 400);
    }
  });

  app.get("/api/antigravity/storage/reclaim", (c) => {
    return c.json({ policy: agyReclaim.getPolicy() });
  });

  app.put("/api/antigravity/storage/reclaim", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as Record<string, unknown>;
    const policy = agyReclaim.updatePolicy(body);
    return c.json({ ok: true, policy });
  });

  app.post("/api/antigravity/storage/reclaim/run", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      dryRun?: boolean;
      policyOverride?: Record<string, unknown>;
    };
    try {
      const result = await agyReclaim.run({
        dryRun: body.dryRun === true,
        policyOverride: body.policyOverride,
      });
      return c.json(result);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "旧会话回收失败" },
        400,
      );
    }
  });

  app.get("/api/antigravity/changelog", async (c) => {
    try {
      const changelog = await agyCapabilities.getChangelog();
      return c.json({ changelog });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取更新日志失败" }, 500);
    }
  });

  app.post("/api/antigravity/accounts/:id/enable", (c) => {
    const id = c.req.param("id");
    try {
      const account = ctx.engines.setAgyAccountEnabled(id, true);
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      return c.json({ account: toAgyAccountJson(account), ...snapshot });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "启用 Antigravity 账号失败" },
        agyAccountErrorStatus(err),
      );
    }
  });

  app.post("/api/antigravity/accounts/:id/disable", (c) => {
    const id = c.req.param("id");
    try {
      const account = ctx.engines.setAgyAccountEnabled(id, false);
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      return c.json({ account: toAgyAccountJson(account), ...snapshot });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "停用 Antigravity 账号失败" },
        agyAccountErrorStatus(err),
      );
    }
  });

  app.post("/api/antigravity/accounts/:id/default", (c) => {
    const id = c.req.param("id");
    try {
      const account = ctx.engines.setDefaultAgyAccount(id);
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      return c.json({ account: toAgyAccountJson(account), ...snapshot });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "设置默认 Antigravity 账号失败" },
        agyAccountErrorStatus(err),
      );
    }
  });

  app.patch("/api/antigravity/accounts/:id", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      enabled?: boolean;
      label?: string | null;
      isDefault?: boolean;
    };
    if (
      typeof body.enabled !== "boolean" &&
      body.label === undefined &&
      body.isDefault !== true
    ) {
      return c.json({ error: "缺少要更新的字段（enabled / label / isDefault）" }, 400);
    }
    try {
      let account = null;
      if (body.enabled === true) {
        account = ctx.engines.setAgyAccountEnabled(id, true);
      }
      if (body.label !== undefined) {
        account = ctx.engines.updateAgyAccountLabel(id, body.label);
      }
      if (body.isDefault === true) {
        account = ctx.engines.setDefaultAgyAccount(id);
      }
      if (body.enabled === false) {
        account = ctx.engines.setAgyAccountEnabled(id, false);
      }
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      return c.json({
        account: account ? toAgyAccountJson(account) : null,
        ...snapshot,
      });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "更新 Antigravity 账号失败" },
        agyAccountErrorStatus(err),
      );
    }
  });

  app.delete("/api/antigravity/accounts/:id", (c) => {
    const id = c.req.param("id");
    try {
      const removed = ctx.engines.deleteAgyAccount(id);
      const snapshot = broadcastAgyAccountsUpdated(ctx);
      return c.json({ removed: toAgyAccountJson(removed), ...snapshot });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "删除 Antigravity 账号失败" },
        agyAccountErrorStatus(err),
      );
    }
  });

  app.get("/api/antigravity/models", async (c) => {
    const force = c.req.query("force") === "1";
    const models = await ctx.engines.listAgyModels(force);
    return c.json({ models });
  });

  app.get("/api/antigravity/quota", async (c) => {
    const accountId = c.req.query("accountId")?.trim();
    // 默认：非 Hub 账号仅读本地缓存（零后台扫号），匹配的本机 Hub 账号若超过 10s 自动走 ~15ms Hub Connect-RPC 实时更新；
    // 显式 ?cached=1 时纯读缓存；显式 ?force=1 或 ?refresh=1 时强制全量刷新。
    const force = c.req.query("force") === "1" || c.req.query("refresh") === "1";
    const explicitCached = c.req.query("cached") === "1";
    const cachedOnly = !force || explicitCached;
    if (!explicitCached && cachedOnly) {
      await ctx.engines.refreshHubMatchedAgyQuotasIfStale(10_000).catch(() => null);
    }
    if (accountId) {
      if (cachedOnly) {
        const account = ctx.engines.listAgyAccounts().find((item) => item.id === accountId);
        if (!account) return c.json({ error: "Antigravity 账号不存在" }, 404);
        return c.json({
          quota: account.quota ?? null,
          accounts: ctx.engines.listAgyAccounts().map(toAgyAccountJson),
        });
      }
      const quota = await ctx.engines.queryAgyAccountQuota(accountId, force);
      if (!quota) return c.json({ error: "Antigravity 账号不存在" }, 404);
      return c.json({
        quota,
        accounts: ctx.engines.listAgyAccounts().map(toAgyAccountJson),
      });
    }
    const rawQuotas = cachedOnly
      ? ctx.engines.getCachedAgyQuotas()
      : await ctx.engines.queryAllAgyQuotas(force);
    const hubQuota = rawQuotas.length === 0 ? await ctx.engines.queryHubDirectQuota() : null;
    const quotas = hubQuota ? [hubQuota] : rawQuotas;
    return c.json({
      quotas,
      accounts: ctx.engines.listAgyAccounts().map(toAgyAccountJson),
      refreshIntervalMinutes: ctx.engines.getAgyQuotaRefreshIntervalMinutes(),
    });
  });

  app.post("/api/antigravity/quota/refresh", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { accountId?: string };
    const accountId = typeof body.accountId === "string" ? body.accountId.trim() : "";
    if (accountId) {
      const quota = await ctx.engines.queryAgyAccountQuota(accountId, true);
      if (!quota) return c.json({ error: "Antigravity 账号不存在" }, 404);
      return c.json({
        quota,
        quotas: [quota],
        accounts: ctx.engines.listAgyAccounts().map(toAgyAccountJson),
        refreshIntervalMinutes: ctx.engines.getAgyQuotaRefreshIntervalMinutes(),
      });
    }
    const rawQuotas = await ctx.engines.queryAllAgyQuotas(true);
    const hubQuota = rawQuotas.length === 0 ? await ctx.engines.queryHubDirectQuota() : null;
    const quotas = hubQuota ? [hubQuota] : rawQuotas;
    return c.json({
      quotas,
      accounts: ctx.engines.listAgyAccounts().map(toAgyAccountJson),
      refreshIntervalMinutes: ctx.engines.getAgyQuotaRefreshIntervalMinutes(),
    });
  });

  app.post("/api/antigravity/quota/claim-reset", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      resetId?: string;
      requestId?: string;
    };
    const resetId = typeof body.resetId === "string" ? body.resetId.trim() : "";
    if (!resetId) return c.json({ error: "缺少 resetId" }, 400);
    const hubClient = ctx.engines.getHubClient();
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return c.json({ error: "Antigravity Hub 未在线，无法领取额度重置券" }, 503);
    }
    try {
      await hubClient.claimBankedQuotaReset({
        resetId,
        requestId: body.requestId?.trim() || crypto.randomUUID(),
      });
      const rawQuotas = await ctx.engines.queryAllAgyQuotas(true);
      const hubQuota = rawQuotas.length === 0 ? await ctx.engines.queryHubDirectQuota() : null;
      const quotas = hubQuota ? [hubQuota] : rawQuotas;
      return c.json({
        ok: true,
        resetId,
        quotas,
        accounts: ctx.engines.listAgyAccounts().map(toAgyAccountJson),
      });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "领取额度重置券失败" },
        400,
      );
    }
  });

  app.put("/api/antigravity/quota/settings", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { refreshIntervalMinutes?: unknown };
    const updatedMinutes = ctx.engines.setAgyQuotaRefreshIntervalMinutes(
      typeof body.refreshIntervalMinutes === "number"
        ? body.refreshIntervalMinutes
        : Number(body.refreshIntervalMinutes),
    );
    const snapshot = broadcastAgyAccountsUpdated(ctx);
    return c.json({
      refreshIntervalMinutes: updatedMinutes,
      ...snapshot,
    });
  });

  // --- Agent Channels & Pi API Model Providers ---

  app.get("/api/channels", (c) => {
    return c.json({ channels: ctx.channels.listChannels() });
  });

  app.post("/api/channels/probe-all", async (c) => {
    const channels = await ctx.channels.probeAll();
    ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
    return c.json({ channels });
  });

  app.post("/api/channels/probe-draft", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      driver?: ChannelDriverId;
      config?: ChannelConfig | null;
    };
    const validDrivers = new Set<ChannelDriverId>(["pi", "agy", "claude", "codex"]);
    if (!body.driver || !validDrivers.has(body.driver)) {
      return c.json({ error: "driver 只能是 pi / agy / claude / codex" }, 400);
    }
    const probe = await ctx.channels.probeDraft(body.driver, body.config ?? null);
    return c.json({ probe });
  });

  app.post("/api/channels", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      id?: string;
      driver?: ChannelDriverId;
      name?: string;
      description?: string;
      enabled?: boolean;
      isDefault?: boolean;
      config?: ChannelConfig;
    };
    if (
      body.driver !== "pi" &&
      body.driver !== "agy" &&
      body.driver !== "claude" &&
      body.driver !== "codex"
    ) {
      return c.json({ error: "driver 只能是 pi / agy / claude / codex" }, 400);
    }
    try {
      const channel = ctx.channels.createChannel({
        id: body.id,
        driver: body.driver,
        name: body.name ?? "",
        description: body.description,
        enabled: body.enabled,
        isDefault: body.isDefault,
        config: body.config,
      });
      const channels = ctx.channels.listChannels();
      ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
      return c.json({ channel, channels });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "创建渠道失败" }, 400);
    }
  });

  app.patch("/api/channels/:id", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      description?: string;
      enabled?: boolean;
      isDefault?: boolean;
      sortOrder?: number;
      config?: ChannelConfig;
    };
    try {
      const channel = ctx.channels.updateChannel(id, body);
      const channels = ctx.channels.listChannels();
      ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
      if (channel.driver === "agy") {
        ctx.wsHub.broadcastAll({
          type: "agy.accounts.updated",
          payload: buildAgyAccountsPayload(ctx),
        });
      }
      return c.json({ channel, channels });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "更新渠道失败" }, 400);
    }
  });

  app.post("/api/channels/:id/default", (c) => {
    const id = c.req.param("id");
    try {
      const channel = ctx.channels.setDefaultChannel(id);
      const channels = ctx.channels.listChannels();
      ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
      return c.json({ channel, channels });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "设置默认渠道失败" }, 400);
    }
  });

  app.post("/api/channels/:id/probe", async (c) => {
    const id = c.req.param("id");
    try {
      const res = await ctx.channels.probeChannel(id);
      const channels = ctx.channels.listChannels();
      ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
      return c.json({
        channel: res.channel,
        probe: res.probe,
        channels,
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "探测渠道失败" }, 400);
    }
  });

  app.delete("/api/channels/:id", (c) => {
    const id = c.req.param("id");
    try {
      ctx.channels.deleteChannel(id);
      const channels = ctx.channels.listChannels();
      ctx.wsHub.broadcastAll({ type: "channels.updated", payload: { channels } });
      return c.json({ ok: true, channels });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "删除渠道失败" }, 400);
    }
  });

  app.get("/api/pi/providers", (c) => {
    return c.json({
      providers: ctx.providers.listProviders(),
      modelsFilePath: ctx.providers.modelsFilePath,
    });
  });

  app.post("/api/pi/providers/test", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      id?: string;
      api?: string;
      baseUrl?: string;
      apiKey?: string | null;
      authHeader?: boolean;
      headers?: Record<string, string>;
    };
    const result = await ctx.providers.testProvider(body);
    return c.json(result);
  });

  app.post("/api/pi/providers", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      id?: string;
      api?: string;
      baseUrl?: string;
      apiKey?: string | null;
      authHeader?: boolean;
      headers?: Record<string, string>;
      models?: PiModelEntry[];
    };
    try {
      const provider = ctx.providers.upsertProvider({
        id: body.id ?? "",
        api: body.api ?? "openai-completions",
        baseUrl: body.baseUrl ?? "",
        apiKey: body.apiKey,
        authHeader: body.authHeader,
        headers: body.headers,
        models: body.models,
      });
      void ctx.engines.warmCatalog(os.homedir(), { force: true });
      return c.json({ provider, providers: ctx.providers.listProviders() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "保存 API 渠道失败" }, 400);
    }
  });

  app.put("/api/pi/providers/:id", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      api?: string;
      baseUrl?: string;
      apiKey?: string | null;
      authHeader?: boolean;
      headers?: Record<string, string>;
      models?: PiModelEntry[];
    };
    try {
      const provider = ctx.providers.upsertProvider({
        id,
        api: body.api ?? "openai-completions",
        baseUrl: body.baseUrl ?? "",
        apiKey: body.apiKey,
        authHeader: body.authHeader,
        headers: body.headers,
        models: body.models,
      });
      void ctx.engines.warmCatalog(os.homedir(), { force: true });
      return c.json({ provider, providers: ctx.providers.listProviders() });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "保存 API 渠道失败" }, 400);
    }
  });

  app.delete("/api/pi/providers/:id", (c) => {
    const id = c.req.param("id");
    const deleted = ctx.providers.deleteProvider(id);
    if (!deleted) return c.json({ error: "API 渠道不存在" }, 404);
    void ctx.engines.warmCatalog(os.homedir(), { force: true });
    return c.json({ ok: true, providers: ctx.providers.listProviders() });
  });

  // --- Pi Plugins / Extensions (settings.json packages + npm update) ---

  const piPackages =
    ctx.piPackages ??
    new PiPackagesService({
      config: ctx.config,
      engines: ctx.engines,
    });

  const handlePiPackagesError = (err: unknown, fallbackMessage: string) => {
    if (err instanceof PiPackagesError) {
      const status = err.code === "BUSY" || err.code === "RUNNING_THREADS" ? 409 : 400;
      return {
        status: status as 400 | 409,
        payload: {
          error: err.message,
          code: err.code,
          ...(typeof err.activeRunningThreads === "number"
            ? { activeRunningThreads: err.activeRunningThreads }
            : {}),
        },
      };
    }
    return {
      status: 500 as const,
      payload: {
        error: err instanceof Error ? err.message : fallbackMessage,
      },
    };
  };

  app.get("/api/pi/packages", async (c) => {
    const refresh = c.req.query("refresh") === "1" || c.req.query("refresh") === "true";
    try {
      const overview = await piPackages.inspectOverview({ refresh });
      return c.json(overview);
    } catch (err) {
      const handled = handlePiPackagesError(err, "获取 Pi 插件列表失败");
      return c.json(handled.payload, handled.status);
    }
  });

  app.post("/api/pi/packages/update-all", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { force?: unknown };
    try {
      const result = await piPackages.updateAll({ force: body.force === true });
      return c.json(result, result.ok ? 200 : 500);
    } catch (err) {
      const handled = handlePiPackagesError(err, "批量更新 Pi 插件失败");
      return c.json(handled.payload, handled.status);
    }
  });

  app.post("/api/pi/packages/update", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      source?: unknown;
      force?: unknown;
    };
    const source = typeof body.source === "string" ? body.source : "";
    try {
      const result = await piPackages.updateOne(source, { force: body.force === true });
      return c.json(result, result.ok ? 200 : 500);
    } catch (err) {
      const handled = handlePiPackagesError(err, "更新 Pi 插件失败");
      return c.json(handled.payload, handled.status);
    }
  });

  app.post("/api/pi/packages/install", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { source?: unknown };
    const source = typeof body.source === "string" ? body.source : "";
    try {
      const result = await piPackages.installPackage(source);
      return c.json(result, result.ok ? 200 : 500);
    } catch (err) {
      const handled = handlePiPackagesError(err, "安装 Pi 插件失败");
      return c.json(handled.payload, handled.status);
    }
  });

  app.post("/api/pi/packages/remove", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      source?: unknown;
      force?: unknown;
    };
    const source = typeof body.source === "string" ? body.source : "";
    try {
      const result = await piPackages.removePackage(source, { force: body.force === true });
      return c.json(result, result.ok ? 200 : 500);
    } catch (err) {
      const handled = handlePiPackagesError(err, "移除 Pi 插件失败");
      return c.json(handled.payload, handled.status);
    }
  });

  app.get("/api/host/status", async (c) => {
    const memTotal = os.totalmem();
    const memFree = os.freemem();
    const memUsed = memTotal - memFree;
    const processMem = process.memoryUsage();
    const cpus = os.cpus();
    const catalog = ctx.engines.getCachedCatalog();
    const advertiseUrls = detectAdvertiseUrls(ctx.config.port);

    return c.json({
      environmentId: ctx.environmentId,
      hostname: os.hostname(),
      platform: os.platform(),
      release: os.release(),
      arch: os.arch(),
      cpuCount: cpus.length,
      cpuModel: cpus[0]?.model ?? "Unknown CPU",
      systemUptimeSeconds: Math.floor(os.uptime()),
      daemonUptimeSeconds: Math.floor(process.uptime()),
      loadAvg: os.loadavg(),
      memory: {
        totalBytes: memTotal,
        freeBytes: memFree,
        usedBytes: memUsed,
        processRssBytes: processMem.rss,
        processHeapUsedBytes: processMem.heapUsed,
      },
      nodeVersion: process.version,
      port: ctx.config.port,
      advertiseUrls,
      threadsCount: ctx.db.listThreadSummaries(false).length,
      projectsCount: ctx.db.listProjects().length,
      devicesCount: ctx.db.listDevices().length,
      modelsCount: catalog.models.length,
      defaultProvider: catalog.models[0]?.provider ?? "pi",
    });
  });

  app.get("/api/usage", async (c) => {
    const daysRaw = c.req.query("days") ?? "30";
    const days = Math.max(1, Math.min(90, parseInt(daysRaw, 10) || 30));
    const scopeRaw = (c.req.query("scope") ?? "all").trim().toLowerCase();
    const scope: UsageScope = scopeRaw === "apsis" ? "apsis" : "all";
    const forceSync = c.req.query("sync") === "1" || c.req.query("sync") === "true";

    if (ctx.agyLogSync) {
      const st = ctx.agyLogSync.getStatus();
      const staleMs = st.lastSyncAt ? Date.now() - Date.parse(st.lastSyncAt) : Number.POSITIVE_INFINITY;
      if (forceSync) {
        // 增量同步通常 <100ms；首次全量扫千余库时设 4s 上限，避免阻塞客户端刷新
        await Promise.race([
          ctx.agyLogSync.syncIncremental().catch(() => null),
          new Promise((resolve) => setTimeout(resolve, 4_000)),
        ]);
      } else if (!st.lastSyncAt || staleMs > 15_000) {
        // 超过 15 秒未同步时顺手做一次轻量增量同步（最多等 1.2s），让刚结束的对话步级用量立刻上账
        await Promise.race([
          ctx.agyLogSync.syncIncremental().catch(() => null),
          new Promise((resolve) => setTimeout(resolve, 1_200)),
        ]);
      }
    }
    if (ctx.externalSessions) {
      await Promise.race([
        ctx.externalSessions.syncExternalUsageToLedger({ force: forceSync }).catch(() => null),
        new Promise((resolve) => setTimeout(resolve, forceSync ? 2_500 : 800)),
      ]);
    }

    const stats = ctx.db.getUsageAggregation(days, scope);
    return c.json({
      ...stats,
      logSyncing: ctx.agyLogSync?.getStatus().syncing ?? false,
    });
  });

  app.post("/api/usage/sync", async (c) => {
    if (!ctx.agyLogSync) {
      return c.json({
        status: {
          syncing: false,
          lastSyncAt: null,
          scannedFiles: 0,
          updatedFiles: 0,
          importedSteps: 0,
          skippedFiles: 0,
        },
        syncStats: ctx.db.getUsageSyncStats(),
      });
    }
    const status = await ctx.agyLogSync.syncIncremental();
    return c.json({
      status,
      syncStats: ctx.db.getUsageSyncStats(),
    });
  });

  // --- Built-in Preview Browser: Host Port Discovery & Loopback Proxy ---

  app.get("/api/preview/ports", async (c) => {
    const servers = await discoverLocalWebServers({ selfPort: ctx.config.port });
    return c.json({ servers });
  });

  // 为内置浏览器签发短期受限预览令牌（pv_...），避免主设备 kc_... 令牌进入 WebView URL 或 Cookie
  app.post("/api/preview/session", (c) => {
    const cur = authedDevices.get(c.req.raw);
    const issued = previewTokens.mint(Date.now(), { deviceId: cur?.id ?? null });
    return c.json({ previewToken: issued.token, expiresAt: issued.expiresAt });
  });

  const handlePreviewProxy = async (
    c: {
      readonly req: {
        param(name: string): string;
        header(name: string): string | undefined;
        query(name: string): string | undefined;
        readonly url: string;
        readonly method: string;
        readonly raw: Request;
      };
    },
    restPath: string,
  ) => {
    const port = Number.parseInt(c.req.param("port"), 10);
    const rawUrl = new URL(c.req.url);
    const existingCookie = extractPreviewCookieToken(c.req.header("cookie"));
    const bearerToken = extractBearerToken(c.req.header("authorization"));
    const queryToken = rawUrl.searchParams.get("token")?.trim() || null;
    const queryPreviewToken = rawUrl.searchParams.get(PREVIEW_WS_TOKEN_PARAM)?.trim() || null;

    rawUrl.searchParams.delete(PREVIEW_WS_TOKEN_PARAM);
    // 仅当 ?token= 属于 Apsis 鉴权令牌时剥离，保留上游应用（如 Vite/OAuth）自带的 ?token= 参数
    const hadApsisQueryToken =
      !!queryToken &&
      (previewTokens.verify(queryToken) ||
        queryToken.startsWith("pv_") ||
        queryToken.startsWith("kc_") ||
        (!existingCookie && !bearerToken && !queryPreviewToken));
    if (hadApsisQueryToken) {
      rawUrl.searchParams.delete("token");
    }
    const qs = rawUrl.searchParams.toString();

    const incomingToken =
      bearerToken ??
      queryPreviewToken ??
      (hadApsisQueryToken ? queryToken : null) ??
      existingCookie;
    // 始终仅向浏览器下发短期受限 pv_... 预览令牌，绝不把主设备 kc_... 写入 Cookie
    const authedCur = authedDevices.get(c.req.raw);
    const scopedCookieToken = previewTokens.verify(incomingToken)
      ? incomingToken!
      : previewTokens.mint(Date.now(), { deviceId: authedCur?.id ?? null }).token;

    // GET 请求若 URL 含 Apsis ?token=：
    // - 若是主设备 kc_... 令牌或顶层导航，立刻 302 剥离查询串并写入 HttpOnly SameSite=Lax Cookie；
    // - 若已是受限 pv_... 预览令牌且在 iframe 中加载（跨宿主机预览场景），直接响应并种 Cookie 避免三方 iframe 重定向丢 Cookie。
    const queryTokenIsScopedPreview = previewTokens.verify(queryToken);
    const isIframeLoad = (c.req.header("sec-fetch-dest") ?? "").toLowerCase() === "iframe";
    if (hadApsisQueryToken && c.req.method.toUpperCase() === "GET" && !(queryTokenIsScopedPreview && isIframeLoad)) {
      const cleanLocation = qs ? `${rawUrl.pathname}?${qs}` : rawUrl.pathname;
      return new Response(null, {
        status: 302,
        headers: {
          location: cleanLocation,
          "set-cookie": `${PREVIEW_COOKIE_NAME}=${encodeURIComponent(scopedCookieToken)}; Path=/; HttpOnly; SameSite=Lax`,
          "cache-control": "no-store",
        },
      });
    }

    return proxyLoopbackRequest(c.req.raw, port, qs ? `${restPath}?${qs}` : restPath, {
      selfPort: ctx.config.port,
      authToken: existingCookie === scopedCookieToken ? null : scopedCookieToken,
      previewToken: scopedCookieToken,
    });
  };

  app.all("/api/preview/proxy/:port", async (c) => handlePreviewProxy(c, "/"));

  app.all("/api/preview/proxy/:port/*", async (c) => {
    const rawUrl = new URL(c.req.url);
    const prefix = `/api/preview/proxy/${c.req.param("port")}`;
    const restPath = rawUrl.pathname.startsWith(prefix)
      ? rawUrl.pathname.slice(prefix.length) || "/"
      : "/";
    return handlePreviewProxy(c, restPath);
  });

  // --- Web Page Reader / Parser ---

  app.post("/api/web/parse", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      url?: unknown;
      html?: unknown;
      maxChars?: unknown;
    };
    const url = typeof body.url === "string" ? body.url : "";
    const html = typeof body.html === "string" ? body.html : undefined;
    const maxChars = typeof body.maxChars === "number" ? body.maxChars : undefined;
    try {
      const page = await parseWebPage({
        url,
        html,
        maxChars,
        selfPort: ctx.config.port,
      });
      return c.json(page);
    } catch (err) {
      if (err instanceof WebParseError) {
        return c.json({ error: err.message }, err.status as 400 | 403 | 413 | 415 | 502 | 504);
      }
      return c.json(
        { error: err instanceof Error ? err.message : "网页解析失败" },
        502,
      );
    }
  });

  // --- Host folder browser & projects ---

  const broadcastProjectsUpdated = () => {
    const projects = ctx.db.listProjects().map((p) => ({
      ...p,
      hasFavicon: hasProjectFavicon(p.rootPath),
    }));
    ctx.wsHub.broadcastAll({
      type: "projects.updated",
      payload: { projects },
    });
  };

  /**
   * 切换或解绑会话工作区（Worktree）时清理绑定在旧目录上的底层引擎句柄，
   * 并按近期历史生成交接 contextSeed，避免 Hub/CLI 会话下一轮继续写入旧目录。
   */
  const unbindThreadWorkspaceSession = (target: ThreadSummary) => {
    ctx.engines.disposeSession(target.id);
    if (target.agySessionId) {
      ctx.db.ignoreHubCascade(target.agySessionId, "switched", target.id);
    }
    const seed = buildContextSeed(ctx.db.listMessagesTail(target.id, 40));
    return {
      agySessionId: null as null,
      harnessSessionId: null as null,
      piSessionFile: null as null,
      ...(seed ? { contextSeed: seed } : {}),
    };
  };

  app.get("/api/fs/browse", (c) => {
    const dir = c.req.query("path");
    return c.json(browseHostFolders(dir));
  });

  app.post("/api/projects", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      rootPath?: string;
      defaultProvider?: string | null;
      defaultModelId?: string | null;
    };
    const rootPath = body.rootPath?.trim() ? path.resolve(body.rootPath.trim()) : "";
    if (!rootPath || !fs.existsSync(rootPath)) {
      return c.json({ error: "目录不存在" }, 400);
    }
    const name = body.name?.trim() || path.basename(rootPath);
    const project = ctx.db.upsertProject({
      name,
      rootPath,
      defaultProvider: body.defaultProvider,
      defaultModelId: body.defaultModelId,
    });
    broadcastProjectsUpdated();
    return c.json({ project: { ...project, hasFavicon: hasProjectFavicon(project.rootPath) } });
  });

  app.post("/api/projects/clone", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      repoUrl?: string;
      parentDir?: string | null;
      folderName?: string | null;
      branch?: string | null;
      shallow?: boolean;
      name?: string | null;
    };
    try {
      const cloned = await cloneRepositoryIntoWorkspace(
        {
          repoUrl: body.repoUrl ?? "",
          parentDir: body.parentDir ?? null,
          folderName: body.folderName ?? null,
          branch: body.branch ?? null,
          shallow: body.shallow === true,
        },
        {
          vcsProviders: ctx.vcsProviders,
        },
      );
      const name = body.name?.trim() || cloned.repoSlug;
      const project = ctx.db.upsertProject({
        name,
        rootPath: cloned.clonedPath,
      });
      ctx.pullRequests?.invalidateCache();
      ctx.issues?.invalidateCache();
      broadcastProjectsUpdated();
      return c.json(
        {
          project: { ...project, hasFavicon: hasProjectFavicon(project.rootPath) },
          clonedPath: cloned.clonedPath,
          repoSlug: cloned.repoSlug,
          cloneUrl: cloned.cloneUrl,
          provider: cloned.providerId,
          alreadyExisted: cloned.alreadyExisted,
        },
        cloned.alreadyExisted ? 200 : 201,
      );
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "克隆仓库失败" }, 400);
    }
  });

  app.get("/api/projects/:id/favicon", (c) => {
    const project = ctx.db.getProject(c.req.param("id"));
    if (!project) return c.json({ error: "项目不存在" }, 404);
    const favicon = resolveProjectFavicon(project.rootPath);
    if (!favicon) return c.body(null, 404);
    if (c.req.header("if-none-match") === favicon.etag) {
      return c.body(null, 304);
    }
    return new Response(new Uint8Array(favicon.bytes), {
      status: 200,
      headers: {
        "Content-Type": favicon.mimeType,
        "Cache-Control": "private, max-age=300",
        "X-Content-Type-Options": "nosniff",
        "Content-Security-Policy": "default-src 'none'; sandbox",
        ETag: favicon.etag,
      },
    });
  });

  app.patch("/api/projects/:id", async (c) => {
    const id = c.req.param("id");
    const existing = ctx.db.getProject(id);
    if (!existing) return c.json({ error: "项目不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      defaultProvider?: string | null;
      defaultModelId?: string | null;
    };
    const nextName = typeof body.name === "string" ? body.name.trim() : undefined;
    if (body.name !== undefined && !nextName) {
      return c.json({ error: "项目名称不能为空" }, 400);
    }
    const updated = ctx.db.updateProject(id, {
      ...(nextName !== undefined ? { name: nextName } : {}),
      ...(body.defaultProvider !== undefined ? { defaultProvider: body.defaultProvider } : {}),
      ...(body.defaultModelId !== undefined ? { defaultModelId: body.defaultModelId } : {}),
    });
    if (!updated) return c.json({ error: "更新项目失败" }, 400);
    ctx.pullRequests?.invalidateCache();
    ctx.issues?.invalidateCache();
    broadcastProjectsUpdated();
    return c.json({ project: { ...updated, hasFavicon: hasProjectFavicon(updated.rootPath) } });
  });

  app.delete("/api/projects/:id", (c) => {
    ctx.db.deleteProject(c.req.param("id"));
    ctx.pullRequests?.invalidateCache();
    ctx.issues?.invalidateCache();
    broadcastProjectsUpdated();
    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    return c.json({ ok: true });
  });

  async function buildEnrichedWorktrees(cwd: string): Promise<{
    readonly isRepo: boolean;
    readonly mainRoot: string | null;
    readonly worktrees: GitWorktreeItem[];
    readonly hasSetupScript: boolean;
    readonly setupScriptPreview: string | null;
    readonly repoSubmodulePolicy: WorktreeSubmodulePolicy | null;
  }> {
    const info = await listWorktrees(cwd);
    const allThreads = ctx.db.listThreadSummaries(true);
    const byPath = new Map<string, { id: string; title: string; isArchived: boolean; count: number }>();
    for (const t of allThreads) {
      const target = t.worktreePath || t.cwd;
      const key = normalizePathForCompare(target);
      const isArchived = t.archivedAt !== null;
      const prev = byPath.get(key);
      if (!prev) {
        byPath.set(key, { id: t.id, title: t.title, isArchived, count: 1 });
      } else {
        const useCurrent = prev.isArchived && !isArchived;
        byPath.set(key, {
          id: useCurrent ? t.id : prev.id,
          title: useCurrent ? t.title : prev.title,
          isArchived: useCurrent ? isArchived : prev.isArchived,
          count: prev.count + 1,
        });
      }
    }
    const worktrees: GitWorktreeItem[] = info.worktrees.map((w) => {
      const key = normalizePathForCompare(w.path);
      const linked = byPath.get(key);
      return {
        ...w,
        isManaged: !w.isMain && isManagedWorktreePath(w.path, ctx.config.worktreesDir),
        threadId: linked?.id ?? null,
        threadTitle: linked?.title ?? null,
        linkedThreadCount: linked?.count ?? 0,
      };
    });
    const repoCfg = info.mainRoot ? loadRepoWorktreeConfig(info.mainRoot) : null;
    const setupScriptPreview =
      repoCfg && repoCfg.setupCommands.length > 0 ? repoCfg.setupCommands.join(" && ") : null;
    return {
      isRepo: info.isRepo,
      mainRoot: info.mainRoot,
      worktrees,
      hasSetupScript: Boolean(setupScriptPreview),
      setupScriptPreview,
      repoSubmodulePolicy: repoCfg?.submodules ?? null,
    };
  }

  app.get("/api/projects/:id/git/worktree-options", async (c) => {
    const project = ctx.db.getProject(c.req.param("id"));
    if (!project) return c.json({ error: "项目不存在" }, 404);
    const [wtInfo, branches, status] = await Promise.all([
      buildEnrichedWorktrees(project.rootPath),
      listBranches(project.rootPath),
      getGitStatus(project.rootPath),
    ]);
    return c.json({
      isRepo: wtInfo.isRepo,
      mainRoot: wtInfo.mainRoot,
      currentBranch: status.branch,
      branches,
      worktrees: wtInfo.worktrees,
      hasSetupScript: wtInfo.hasSetupScript,
      setupScriptPreview: wtInfo.setupScriptPreview,
      repoSubmodulePolicy: wtInfo.repoSubmodulePolicy,
    });
  });

  // --- Threads ---

  app.get("/api/threads", (c) => {
    const includeArchived = c.req.query("archived") === "1" || c.req.query("archived") === "true";
    const rawThreads = ctx.db.listThreadSummaries(includeArchived);
    const prHydrated = ctx.pullRequests ? ctx.pullRequests.hydrateThreadSummaries(rawThreads) : rawThreads;
    const threads = hydrateThreadSummariesWithSwarm(prHydrated);
    return c.json({ threads });
  });

  app.post("/api/threads", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      projectId?: string | null;
      title?: string;
      cwd?: string;
      createWorktree?: boolean;
      createWorktreeBranch?: string | null;
      baseRef?: string | null;
      startFromOrigin?: boolean;
      submodulePolicy?: WorktreeSubmodulePolicy;
      branchNamingStrategy?: WorktreeBranchNamingStrategy;
      branchPrefix?: string | null;
      runSetupScript?: boolean;
      attachWorktreePath?: string | null;
      provider?: string | null;
      modelId?: string | null;
      thinkingLevel?: ThinkingLevel;
      engine?: ChannelDriverId;
      channelId?: string | null;
      agyAccount?: string | null;
    };

    let resolvedChannel;
    if (body.channelId?.trim()) {
      resolvedChannel = ctx.channels.getChannel(body.channelId.trim());
      if (!resolvedChannel) {
        return c.json({ error: `渠道不存在: ${body.channelId}` }, 400);
      }
      if (!resolvedChannel.enabled) {
        return c.json({ error: `渠道已停用: ${resolvedChannel.name}` }, 400);
      }
    } else if (
      body.engine === "pi" ||
      body.engine === "agy" ||
      body.engine === "claude" ||
      body.engine === "codex"
    ) {
      resolvedChannel = ctx.channels.resolveChannel(null, body.engine);
    } else {
      resolvedChannel = ctx.channels.getDefaultChannel();
    }
    const engine = resolvedChannel.driver;
    const project = body.projectId ? ctx.db.getProject(body.projectId) : null;
    let cwd = body.cwd?.trim() || project?.rootPath || os.homedir();
    let worktreePath: string | null = null;
    let branch: string | null = null;
    let worktreeMeta: WorktreeOperationMeta | undefined;

    if (!fs.existsSync(cwd)) {
      return c.json({ error: "工作目录不存在" }, 400);
    }

    const tempId = crypto.randomUUID();
    if (body.attachWorktreePath?.trim()) {
      const wtInfo = await listWorktrees(cwd);
      const matched = wtInfo.worktrees.find((w) =>
        sameResolvedPath(w.path, body.attachWorktreePath!.trim()),
      );
      if (!matched) {
        return c.json({ error: "指定的 Worktree 不属于当前仓库" }, 400);
      }
      cwd = matched.path;
      worktreePath = matched.isMain ? null : matched.path;
      branch = matched.branch;
    } else if (body.createWorktree === true || body.createWorktreeBranch?.trim()) {
      const wt = await createWorktree({
        repoCwd: cwd,
        worktreesBaseDir: ctx.config.worktreesDir,
        threadId: tempId,
        branchName: body.createWorktreeBranch?.trim() || undefined,
        baseRef: body.baseRef?.trim() || undefined,
        startFromOrigin: typeof body.startFromOrigin === "boolean" ? body.startFromOrigin : undefined,
        submodulePolicy: normalizeSubmodulePolicy(body.submodulePolicy) ?? undefined,
        branchNamingStrategy: body.branchNamingStrategy
          ? normalizeBranchNamingStrategy(body.branchNamingStrategy)
          : undefined,
        branchPrefix: body.branchPrefix ?? null,
        branchHint: body.title ?? null,
        runSetupScript: body.runSetupScript,
      });
      if (!wt.ok) {
        return c.json({ error: wt.error }, 400);
      }
      worktreePath = wt.worktreePath;
      branch = wt.branch;
      cwd = wt.worktreePath;
      worktreeMeta = wt.meta;
    } else {
      const git = await getGitStatus(cwd);
      branch = git.branch;
    }
    let resolvedAgyAccount: string | null = null;
    const useManagedAgy = ctx.engines.getAntigravityManagedRuntime().resolveInstallation() !== null;
    if (engine === "agy" && !useManagedAgy) {
      const enabledAccounts = ctx.engines.listAgyAccounts();
      const requested = body.agyAccount?.trim() || null;
      if (requested) {
        if (!enabledAccounts.some((acc) => acc.id === requested)) {
          return c.json({ error: `Antigravity 账号不可用或已停用: ${requested}` }, 400);
        }
        resolvedAgyAccount = requested;
      } else {
        const channelDefault = resolvedChannel.config.defaultAccountId?.trim() || null;
        resolvedAgyAccount =
          channelDefault && enabledAccounts.some((acc) => acc.id === channelDefault)
            ? channelDefault
            : ctx.engines.getDefaultAgyAccountId();
      }
    }

    const initialModelSpec = ctx.engines.normalizeInitialModelAndThinking({
      channelId: resolvedChannel.id,
      engine,
      provider: body.provider ?? project?.defaultProvider ?? resolvedChannel.config.defaultProvider ?? null,
      modelId: body.modelId ?? project?.defaultModelId ?? resolvedChannel.config.defaultModelId ?? null,
      thinkingLevel: body.thinkingLevel ?? resolvedChannel.config.defaultThinkingLevel ?? null,
    });

    const thread = ctx.db.createThread({
      id: tempId,
      projectId: project?.id ?? null,
      title: body.title?.trim() || "新会话",
      cwd,
      worktreePath,
      branch,
      provider: initialModelSpec.provider,
      modelId: initialModelSpec.modelId,
      thinkingLevel: initialModelSpec.thinkingLevel,
      engine,
      channelId: resolvedChannel.id,
      agyAccount: resolvedAgyAccount,
      agyMode:
        engine === "agy" || engine === "claude" || engine === "codex"
          ? (resolvedChannel.config.defaultMode ?? null)
          : null,
      agyPermission:
        engine === "agy" || engine === "claude" || engine === "codex"
          ? (resolvedChannel.config.defaultPermission ?? null)
          : null,
    });

    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });

    const hydratedThread = hydrateThreadSummaryWithSwarm(thread);
    return c.json({ thread: hydratedThread, ...(worktreeMeta ? { worktreeMeta } : {}) });
  });

  app.get("/api/threads/:id", (c) => {
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const limit = clampMessageLimit(c.req.query("limit"), FULL_HISTORY);
    const detail = buildThreadDetail(ctx, thread, limit);
    return c.json(detail);
  });

  // 历史往前翻页：(before, beforeId) 是当前已加载的最早一条消息的游标。
  app.get("/api/threads/:id/messages", (c) => {
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);

    const limit = clampMessageLimit(c.req.query("limit"), 40);
    const before = c.req.query("before")?.trim() ?? "";
    const beforeId = c.req.query("beforeId")?.trim() ?? "";
    const totalMessages = ctx.db.countMessages(id);
    const messages =
      before && beforeId
        ? ctx.db.listMessagesBefore(id, { createdAt: before, id: beforeId }, limit)
        : ctx.db.listMessagesTail(id, limit);
    const hasMoreHistory =
      before && beforeId
        ? totalMessages > 0 && messages.length === limit
        : totalMessages > messages.length;

    return c.json({ messages, hasMoreHistory, totalMessages });
  });

  app.get("/api/threads/:id/stream", (c) => {
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);

    const authedCur = authedDevices.get(c.req.raw);
    const lastEventRaw = c.req.header("last-event-id") ?? c.req.query("lastEventId");
    const lastEventId = ctx.sseHub.parseEventId(lastEventRaw);

    c.header("Cache-Control", "no-cache, no-transform");
    c.header("X-Accel-Buffering", "no");

    return streamSSE(c, async (stream) => {
      let closed = false;
      let pendingWrites = 0;
      const MAX_SSE_PENDING_WRITES = 128;
      let writeQueue = Promise.resolve();
      let unsubscribe = () => {};
      let heartbeat: ReturnType<typeof setInterval> | null = null;
      let resolveDone: (() => void) | null = null;

      const cleanup = () => {
        if (closed) return;
        closed = true;
        if (heartbeat) {
          clearInterval(heartbeat);
          heartbeat = null;
        }
        unsubscribe();
        resolveDone?.();
      };

      const enqueue = (fn: () => Promise<void>) => {
        if (closed) return;
        pendingWrites += 1;
        if (pendingWrites > MAX_SSE_PENDING_WRITES) {
          cleanup();
          return;
        }
        writeQueue = writeQueue
          .then(async () => {
            pendingWrites = Math.max(0, pendingWrites - 1);
            if (!closed && !stream.aborted && !stream.closed) {
              await fn();
            }
          })
          .catch(() => {
            cleanup();
          });
      };

      stream.onAbort(cleanup);
      c.req.raw.signal?.addEventListener("abort", cleanup, { once: true });

      const sendEvent = (seq: number, ev: ThreadStreamEvent) => {
        enqueue(() =>
          stream.writeSSE({
            id: ctx.sseHub.formatEventId(seq),
            event: ev.type,
            data: JSON.stringify(ev.payload),
            retry: 1500,
          }),
        );
      };

      const pendingLive: Array<{ seq: number; event: ThreadStreamEvent }> = [];
      let initialized = false;
      let minDeliveredSeq = 0;

      unsubscribe = ctx.sseHub.subscribe(
        id,
        (seq, event) => {
          if (!initialized) {
            pendingLive.push({ seq, event });
            return;
          }
          if (seq <= minDeliveredSeq) return;
          minDeliveredSeq = seq;
          sendEvent(seq, event);
        },
        { deviceId: authedCur?.id ?? null, onRevoked: cleanup },
      );

      if (lastEventId !== 0 && Number.isFinite(lastEventId)) {
        const replay =
          lastEventId > 0
            ? ctx.sseHub.getEventsSince(id, lastEventId)
            : { canReplay: false, currentSeq: ctx.sseHub.currentSeq(id), events: [] };
        if (replay.canReplay) {
          if (replay.events.length === 0) {
            minDeliveredSeq = replay.currentSeq;
            sendEvent(replay.currentSeq, {
              type: "stream.ready",
              payload: {
                threadId: id,
                seq: replay.currentSeq,
                thread: hydrateThreadSummaryWithSwarm(ctx.db.getThreadSummary(id) ?? thread),
                liveStream: getSafeLiveStream(ctx, id),
              },
            });
          } else {
            for (const item of replay.events) {
              minDeliveredSeq = Math.max(minDeliveredSeq, item.seq);
              sendEvent(item.seq, item.event);
            }
          }
        } else {
          const freshThread = ctx.db.getThreadSummary(id) ?? thread;
          const detail: ThreadDetail = {
            ...buildThreadDetail(ctx, freshThread, FULL_HISTORY),
            sseSeq: replay.currentSeq,
          };
          minDeliveredSeq = replay.currentSeq;
          sendEvent(replay.currentSeq, {
            type: "thread.snapshot",
            payload: detail,
          });
        }
      } else {
        const currentSeq = ctx.sseHub.currentSeq(id);
        minDeliveredSeq = currentSeq;
        sendEvent(currentSeq, {
          type: "stream.ready",
          payload: {
            threadId: id,
            seq: currentSeq,
            thread: hydrateThreadSummaryWithSwarm(ctx.db.getThreadSummary(id) ?? thread),
            liveStream: getSafeLiveStream(ctx, id),
          },
        });
      }

      initialized = true;
      for (const item of pendingLive) {
        if (item.seq > minDeliveredSeq) {
          minDeliveredSeq = item.seq;
          sendEvent(item.seq, item.event);
        }
      }
      pendingLive.length = 0;

      heartbeat = setInterval(() => {
        enqueue(() =>
          stream.writeSSE({
            event: "ping",
            data: JSON.stringify({ ts: Date.now() }),
          }),
        );
      }, 15_000);
      heartbeat.unref?.();

      await new Promise<void>((resolve) => {
        resolveDone = resolve;
        if (closed || stream.aborted || stream.closed) {
          cleanup();
        }
      });
    });
  });

  app.patch("/api/threads/:id", async (c) => {
    const id = c.req.param("id");
    const existing = ctx.db.getThreadSummary(id);
    if (!existing) return c.json({ error: "会话不存在" }, 404);

    const body = (await c.req.json().catch(() => ({}))) as {
      title?: string;
      pinned?: boolean;
      archived?: boolean;
      snoozedUntil?: string | null;
    };
    let parsedSnoozedUntil: string | null | undefined = undefined;
    if (body.snoozedUntil !== undefined) {
      if (body.snoozedUntil === null || body.snoozedUntil === "") {
        parsedSnoozedUntil = null;
      } else {
        const ms = Date.parse(body.snoozedUntil);
        if (!Number.isFinite(ms)) {
          return c.json({ error: "无效的稍后提醒时间格式" }, 400);
        }
        parsedSnoozedUntil = new Date(ms).toISOString();
      }
    }
    const now = new Date().toISOString();
    const wasActive = existing.status === "running" || existing.status === "waiting";
    ctx.db.updateThread(id, {
      title: body.title?.trim() || undefined,
      ...(body.title?.trim() ? { titleLocked: true } : {}),
      pinnedAt: body.pinned === undefined ? undefined : body.pinned ? now : null,
      archivedAt: body.archived === undefined ? undefined : body.archived ? now : null,
      ...(parsedSnoozedUntil !== undefined ? { snoozedUntil: parsedSnoozedUntil } : {}),
      ...(body.archived === true && wasActive
        ? { status: "interrupted" as const, isCompacting: false }
        : {}),
    });
    if (body.archived === true) {
      // 归档会话时清空挂起交互并同步回收其常驻代理、子代理与 PTY 终端进程树，避免状态卡死或后台占内存
      if (wasActive) {
        ctx.db.clearPendingRequestsForThread(id);
      }
      ctx.engines.disposeSession(id);
      ctx.terminal?.close(id);
    }
    if (body.title !== undefined || body.pinned !== undefined || body.archived !== undefined) {
      void ctx.engines.syncHubThreadAnnotations(id, {
        ...(body.title?.trim() ? { title: body.title.trim() } : {}),
        ...(body.pinned !== undefined ? { pinned: body.pinned } : {}),
        ...(body.archived !== undefined ? { archived: body.archived } : {}),
      });
    }
    const updated = hydrateThreadSummaryWithSwarm(ctx.db.getThreadSummary(id)!);
    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    if (ctx.sseHub.listenerCount(id) > 0) {
      ctx.sseHub.publish(id, {
        type: "thread.updated",
        payload: { threadId: id, thread: updated },
      });
    }
    return c.json({ thread: updated });
  });

  app.post("/api/threads/:id/auto-resume", async (c) => {
    const id = c.req.param("id");
    const existing = ctx.db.getThreadSummary(id);
    if (!existing) return c.json({ error: "会话不存在" }, 404);
    if (existing.archivedAt) return c.json({ error: "已归档会话无法武装自动续跑" }, 400);
    if (existing.status === "running" || existing.status === "waiting") {
      return c.json({ error: "会话正在运行或等待确认中" }, 400);
    }

    const body = (await c.req.json().catch(() => ({}))) as {
      resumeAt?: string | null;
      delayMinutes?: number;
      prompt?: string;
    };
    const nowMs = Date.now();
    let targetMs: number | null = null;
    if (typeof body.delayMinutes === "number" && Number.isFinite(body.delayMinutes) && body.delayMinutes > 0) {
      const clampedMin = Math.min(Math.max(body.delayMinutes, 0.1), 24 * 60);
      targetMs = nowMs + Math.round(clampedMin * 60_000);
    } else if (typeof body.resumeAt === "string" && body.resumeAt.trim()) {
      const parsed = Date.parse(body.resumeAt);
      if (!Number.isFinite(parsed)) {
        return c.json({ error: "无效的续跑时间格式" }, 400);
      }
      targetMs = Math.max(parsed, nowMs + 5_000);
    } else if (existing.autoResume?.resetAt) {
      const parsed = Date.parse(existing.autoResume.resetAt);
      if (Number.isFinite(parsed)) {
        targetMs = Math.max(parsed, nowMs + 5_000);
      }
    }
    if (targetMs === null) {
      targetMs = nowMs + 2 * 60_000;
    }

    const nowIso = new Date(nowMs).toISOString();
    const nextState = {
      reason: existing.autoResume?.reason ?? ("usage_limit" as const),
      sourceError: existing.autoResume?.sourceError ?? existing.lastError ?? "配额受限，等待自动续跑",
      resetAt: existing.autoResume?.resetAt ?? null,
      resumeAt: new Date(targetMs).toISOString(),
      prompt: body.prompt?.trim() || existing.autoResume?.prompt || DEFAULT_AUTO_RESUME_PROMPT,
      armed: true,
      updatedAt: nowIso,
    };
    ctx.db.updateThread(id, { autoResume: nextState });
    const updated = hydrateThreadSummaryWithSwarm(ctx.db.getThreadSummary(id)!);
    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    if (ctx.sseHub.listenerCount(id) > 0) {
      ctx.sseHub.publish(id, {
        type: "thread.updated",
        payload: { threadId: id, thread: updated },
      });
    }
    return c.json({ thread: updated });
  });

  app.delete("/api/threads/:id/auto-resume", async (c) => {
    const id = c.req.param("id");
    const existing = ctx.db.getThreadSummary(id);
    if (!existing) return c.json({ error: "会话不存在" }, 404);
    const dismiss = c.req.query("dismiss") === "1" || c.req.query("dismiss") === "true";
    const nextState =
      dismiss || !existing.autoResume
        ? null
        : {
            ...existing.autoResume,
            armed: false,
            updatedAt: new Date().toISOString(),
          };
    ctx.db.updateThread(id, { autoResume: nextState });
    const updated = hydrateThreadSummaryWithSwarm(ctx.db.getThreadSummary(id)!);
    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    if (ctx.sseHub.listenerCount(id) > 0) {
      ctx.sseHub.publish(id, {
        type: "thread.updated",
        payload: { threadId: id, thread: updated },
      });
    }
    return c.json({ thread: updated });
  });

  app.post("/api/threads/:id/title/summarize", async (c) => {
    const id = c.req.param("id");
    if (!ctx.titleService) {
      return c.json({ error: "标题命名服务未初始化" }, 503);
    }
    const body = (await c.req.json().catch(() => ({}))) as {
      channelId?: string | null;
      provider?: string | null;
      modelId?: string | null;
      mode?: string | null;
      dryRun?: boolean;
    };
    try {
      const requestedMode = body.mode === "smart" || body.mode === "model" ? body.mode : null;
      const result = await ctx.titleService.summarizeThread(id, {
        channelId: body.channelId,
        provider: body.provider,
        modelId: body.modelId,
        mode: requestedMode,
        dryRun: body.dryRun,
      });
      return c.json(result);
    } catch (err) {
      const message = err instanceof Error ? err.message : "总结标题失败";
      return c.json({ error: message }, message.includes("不存在") ? 404 : 400);
    }
  });

  app.delete("/api/threads/:id", async (c) => {
    const id = c.req.param("id");
    const existing = ctx.db.getThreadSummary(id);
    const removeWt = c.req.query("removeWorktree") === "1";
    const force = c.req.query("force") === "1";
    const deleteBranch = c.req.query("deleteBranch") === "1";

    ctx.engines.disposeSession(id);
    ctx.engines.revokeAgyTools(id);
    ctx.terminal?.close(id);
    if (existing?.agySessionId) {
      ctx.db.ignoreHubCascade(existing.agySessionId, "deleted", existing.id);
    }
    for (const sq of ctx.db.listHubSideQuestions(id)) {
      ctx.db.ignoreHubCascade(sq.sideId, "side_question", id);
    }
    ctx.db.deleteThread(id);
    ctx.sseHub.clearThread(id);

    let worktreeRemoved = false;
    let branchDeleted = false;
    let worktreeError: string | undefined;
    if (removeWt && existing?.worktreePath) {
      const sharedWithOther = ctx.db
        .listThreadSummaries(true)
        .some((t) => sameResolvedPath(t.worktreePath || t.cwd, existing.worktreePath!));
      if (sharedWithOther) {
        worktreeError = "仍有其他会话使用该 Worktree，已保留目录";
      } else {
        const res = await removeWorktree({
          repoCwd: existing.worktreePath,
          worktreePath: existing.worktreePath,
          worktreesBaseDir: ctx.config.worktreesDir,
          force,
          deleteBranch,
          branchName: existing.branch,
        });
        if (res.ok) {
          worktreeRemoved = true;
          branchDeleted = res.branchDeleted;
        } else {
          worktreeError = res.error;
        }
      }
    }

    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    return c.json({
      ok: true,
      worktreeRemoved,
      branchDeleted,
      ...(worktreeError ? { worktreeError } : {}),
    });
  });

  // --- Messaging & Session Controls ---

  app.post("/api/threads/:id/messages", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      text?: string;
      mode?: "auto" | "steer" | "follow_up";
      attachmentIds?: string[];
    };
    try {
      let checkpointId: string | null = null;
      if (ctx.checkpoints) {
        const label = (body.text ?? "").trim().replace(/\s+/g, " ").slice(0, 48) || "回合快照";
        const chk = await ctx.checkpoints
          .capture({ threadId: id, label, kind: "turn" })
          .catch(() => null);
        checkpointId = chk?.id ?? null;
      }
      const result = await ctx.engines.sendMessage({
        threadId: id,
        text: body.text ?? "",
        mode: body.mode ?? "auto",
        attachmentIds: body.attachmentIds,
      });
      if (checkpointId && result.message?.id) {
        ctx.checkpoints?.linkMessage(checkpointId, result.message.id);
      }
      return c.json(result);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "发送失败" },
        400,
      );
    }
  });

  app.post("/api/threads/:id/abort", async (c) => {
    await ctx.engines.abortThread(c.req.param("id"));
    return c.json({ ok: true });
  });

  app.post("/api/threads/:id/compact", async (c) => {
    try {
      const body = (await c.req.json().catch(() => ({}))) as {
        customInstructions?: string;
      };
      const result = await ctx.engines.compactThread(c.req.param("id"), body.customInstructions);
      return c.json({
        ok: true,
        ...(result?.mode ? { mode: result.mode } : {}),
        ...(result?.message ? { message: result.message } : {}),
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "压缩失败" }, 400);
    }
  });

  app.post("/api/threads/:id/clear", async (c) => {
    try {
      await ctx.engines.clearThreadContext(c.req.param("id"));
      return c.json({ ok: true });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "清空失败" }, 400);
    }
  });


  // Hub 原生步骤回退：预览影响范围（消息条数与涉及文件）。
  app.post("/api/threads/:id/revert-preview", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { messageId?: string; conversationOnly?: boolean };
    if (!body.messageId?.trim()) return c.json({ error: "缺少 messageId" }, 400);
    try {
      const res = await ctx.engines.previewThreadRevert(id, {
        messageId: body.messageId.trim(),
        conversationOnly: body.conversationOnly !== false,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "预览回退失败" }, 400);
    }
  });

  // Hub 原生步骤回退：执行对话回退或对话+文件回退，完成后广播 thread.reset。
  app.post("/api/threads/:id/revert", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { messageId?: string; conversationOnly?: boolean };
    if (!body.messageId?.trim()) return c.json({ error: "缺少 messageId" }, 400);
    try {
      const res = await ctx.engines.revertThreadToStep(id, {
        messageId: body.messageId.trim(),
        conversationOnly: body.conversationOnly !== false,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "步骤回退失败" }, 400);
    }
  });
  app.post("/api/threads/:id/model", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      provider?: string;
      modelId?: string;
      thinkingLevel?: ThinkingLevel;
    };
    try {
      const res = await ctx.engines.updateModelAndThinking({
        threadId: id,
        provider: body.provider,
        modelId: body.modelId,
        thinkingLevel: body.thinkingLevel,
      });
      const thread = ctx.db.getThreadSummary(id);
      if (thread && ctx.sseHub.listenerCount(id) > 0) {
        ctx.sseHub.publish(id, { type: "thread.updated", payload: { threadId: id, thread } });
      }
      return c.json({
        ...res,
        thread,
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "切换模型失败" }, 400);
    }
  });

  // Antigravity 的会话模式（default / accept-edits / plan）。agy 不认 yolo，
  // 自动放行靠客户端策略（accept-edits 自动批准文件编辑）。
  app.get("/api/antigravity/modes", (c) => {
    const threadId = c.req.query("threadId")?.trim() || undefined;
    const modes = ctx.engines.agyModes(threadId);
    return c.json({
      modes,
      sandboxAvailable: isAgySandboxAvailable(),
    });
  });

  // 列出当前会话下全部 agy 子代理（含实时运行态、标题、层级深度，覆盖 invoke_subagent / swarm / run_workflow）。
  app.get("/api/threads/:id/subagents", (c) => {
    const threadId = c.req.param("id");
    try {
      const list = ctx.engines.listAgySubagents(threadId);
      return c.json(list);
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status = err.code === "NOT_FOUND" ? 404 : err.code === "FORBIDDEN" ? 403 : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取子代理列表失败" }, 500);
    }
  });

  // 子代理的完整原生对话（只读）。agy 把子代理单独记在 brain/<id>/ 下，
  // 手机端点开任务项时按需拉取，不塞进父会话上下文；?full=1 时优先读 transcript_full.jsonl。
  app.get("/api/threads/:id/subagent/:childId", async (c) => {
    const threadId = c.req.param("id");
    const childId = c.req.param("childId");
    const full = c.req.query("full") === "1" || c.req.query("full") === "true";
    try {
      const transcript = await ctx.engines.readAgySubagentTranscript(threadId, childId, full);
      return c.json(transcript);
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status = err.code === "NOT_FOUND" ? 404 : err.code === "FORBIDDEN" ? 403 : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取子代理对话失败" }, 500);
    }
  });

  // 直接向子代理会话发送追问消息（对齐 Web 子代理标签页底部输入框）。
  app.post("/api/threads/:id/subagent/:childId/message", async (c) => {
    const threadId = c.req.param("id");
    const childId = c.req.param("childId");
    try {
      const body = await c.req.json().catch(() => ({})) as { text?: string };
      if (!body.text || !body.text.trim()) return c.json({ error: "消息不能为空" }, 400);
      const res = await ctx.engines.sendAgySubagentMessage(threadId, childId, body.text);
      return c.json(res);
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status = err.code === "NOT_FOUND" ? 404 : err.code === "FORBIDDEN" ? 403 : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "向子代理发送消息失败" }, 400);
    }
  });

  // Hub 单步代码变更 diff（对齐 Web 行内 `Edited/Created +N -M` 点击预览）。
  app.get("/api/threads/:id/hub/code-action-diff", async (c) => {
    const threadId = c.req.param("id");
    const stepRaw = c.req.query("stepIndex") ?? "";
    const stepIndex = Number.parseInt(stepRaw, 10);
    if (!Number.isInteger(stepIndex) || stepIndex < 0 || String(stepIndex) !== stepRaw.trim()) {
      return c.json({ error: "无效的 stepIndex 参数" }, 400);
    }
    try {
      const res = await ctx.engines.getHubCodeActionDiff(threadId, stepIndex);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取步骤 diff 失败" }, 400);
    }
  });

  // Hub 轮次文件变更汇总与 diff 内容（对齐 Web `changed-files-card` 与审查面板）。
  app.get("/api/threads/:id/hub/turn-diff", async (c) => {
    const threadId = c.req.param("id");
    const stepRaw = c.req.query("stepIndex") ?? "";
    const stepIndex = Number.parseInt(stepRaw, 10);
    if (!Number.isInteger(stepIndex) || stepIndex < 0 || String(stepIndex) !== stepRaw.trim()) {
      return c.json({ error: "无效的 stepIndex 参数" }, 400);
    }
    const statsOnlyRaw = c.req.query("statsOnly") ?? "";
    const statsOnly = statsOnlyRaw === "1" || statsOnlyRaw.toLowerCase() === "true";
    try {
      const res = await ctx.engines.getHubTurnDiff(threadId, stepIndex, statsOnly);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取轮次 diff 失败" }, 400);
    }
  });

  // ---- Milestone 3: Hub Battle Mode (Best of N 多模型隔离 Worktree 对比) ----

  app.post("/api/threads/:id/hub/battle/start", async (c) => {
    const threadId = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      prompt?: string;
      models?: string[];
      cloneStrategy?: string;
      forkAtStepIndex?: number;
    };
    try {
      const state = await ctx.engines.startHubBattle(threadId, {
        prompt: body.prompt ?? "",
        models: Array.isArray(body.models) ? body.models.filter((x): x is string => typeof x === "string") : [],
        cloneStrategy: body.cloneStrategy === "clone" ? "clone" : "overlay",
        ...(typeof body.forkAtStepIndex === "number" ? { forkAtStepIndex: body.forkAtStepIndex } : {}),
      });
      return c.json(state);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "启动模型对比失败" }, 400);
    }
  });

  app.get("/api/threads/:id/hub/battle", async (c) => {
    const threadId = c.req.param("id");
    try {
      const state = await ctx.engines.getHubBattleState(threadId);
      return c.json(state);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取模型对比状态失败" }, 400);
    }
  });

  app.get("/api/threads/:id/hub/battle/:armId/diff", async (c) => {
    const threadId = c.req.param("id");
    const armId = c.req.param("armId");
    try {
      const diff = await ctx.engines.getHubBattleArmDiff(threadId, armId);
      return c.json(diff);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取对比分支 diff 失败" }, 400);
    }
  });

  app.post("/api/threads/:id/hub/battle/:armId/eliminate", async (c) => {
    const threadId = c.req.param("id");
    const armId = c.req.param("armId");
    try {
      const state = await ctx.engines.eliminateHubBattleArm(threadId, armId);
      return c.json(state);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "淘汰该路模型失败" }, 400);
    }
  });

  app.post("/api/threads/:id/hub/battle/end", async (c) => {
    const threadId = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      winnerConversationId?: string | null;
      endType?: string;
      mergeStrategy?: string;
      forceStopRunning?: boolean;
    };
    const rawEnd = (body.endType ?? "winner").toLowerCase();
    const endType: "winner" | "tie" | "kill" | "skip" =
      rawEnd === "kill" || rawEnd === "tie" || rawEnd === "skip" ? rawEnd : "winner";
    const rawMerge = (body.mergeStrategy ?? "safe_merge").toLowerCase();
    const mergeStrategy: "safe_merge" | "overwrite" | "merge_with_conflicts" | "discard" =
      rawMerge === "overwrite" || rawMerge === "merge_with_conflicts" || rawMerge === "discard"
        ? rawMerge
        : "safe_merge";
    try {
      const res = await ctx.engines.endHubBattle(threadId, {
        winnerConversationId: body.winnerConversationId ?? null,
        endType,
        mergeStrategy,
        forceStopRunning: body.forceStopRunning !== false,
      });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "结束模型对比失败" }, 400);
    }
  });

  app.get("/api/threads/:id/hub/feed-post", async (c) => {
    const id = c.req.param("id");
    const force = c.req.query("force") === "1" || c.req.query("force") === "true";
    try {
      const post = await ctx.engines.getHubFeedPost(id, force);
      return c.json({ post });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "读取 AI 动态建议失败" },
        502,
      );
    }
  });

  app.post("/api/threads/:id/hub/feed-done", async (c) => {
    const id = c.req.param("id");
    try {
      const res = await ctx.engines.markHubFeedDone(id);
      return c.json(res);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "标记完成失败" },
        400,
      );
    }
  });

  app.post("/api/threads/:id/git/generate-commit-message", async (c) => {
    const id = c.req.param("id");
    const summary = ctx.db.getThreadSummary(id);
    if (!summary) return c.json({ error: "会话不存在" }, 404);
    const repoRoot = summary.worktreePath || summary.cwd;
    try {
      const generated = await ctx.engines.generateHubCommitMessage(repoRoot);
      return c.json(generated);
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "生成 AI 提交说明失败" },
        400,
      );
    }
  });

  // ---- Milestone 6 Thread-Scoped Workbench Routes (Swarm / Side Questions / PTY / Chapters / Snapshots / Discard) ----

  app.get("/api/threads/:id/hub/swarm", (c) => {
    const id = c.req.param("id");
    const channel = c.req.query("channel")?.trim() || null;
    const sinceRaw = c.req.query("since")?.trim();
    const beforeRaw = c.req.query("before")?.trim();
    const limitRaw = c.req.query("limit")?.trim();
    const since = sinceRaw ? Number.parseInt(sinceRaw, 10) : null;
    const before = beforeRaw ? Number.parseInt(beforeRaw, 10) : null;
    const limit = limitRaw ? Number.parseInt(limitRaw, 10) : null;
    return c.json(
      ctx.engines.getHubSwarmSnapshot(id, {
        channel,
        since: since !== null && Number.isFinite(since) ? since : null,
        before: before !== null && Number.isFinite(before) ? before : null,
        limit: limit !== null && Number.isFinite(limit) ? limit : null,
      }),
    );
  });

  app.get("/api/threads/:id/hub/swarm/screenshots/:screenshotId", (c) => {
    const id = c.req.param("id");
    const screenshotId = c.req.param("screenshotId");
    const fallbackPath = c.req.query("path")?.trim() || null;
    try {
      const asset = ctx.engines.readSwarmScreenshot(id, screenshotId, fallbackPath);
      const ifNoneMatch = c.req.header("if-none-match")?.trim();
      if (ifNoneMatch && ifNoneMatch === asset.etag) {
        return new Response(null, {
          status: 304,
          headers: {
            ETag: asset.etag,
            "Cache-Control": "private, max-age=3600",
            "X-Content-Type-Options": "nosniff",
          },
        });
      }
      return new Response(new Uint8Array(asset.buffer), {
        status: 200,
        headers: {
          "Content-Type": asset.mimeType,
          "Content-Length": String(asset.buffer.byteLength),
          "Content-Disposition": `inline; filename="${asset.fileName.replace(/["\\;\r\n]/g, "_")}"`,
          "Cache-Control": "private, max-age=3600",
          "X-Content-Type-Options": "nosniff",
          ETag: asset.etag,
        },
      });
    } catch (err) {
      if (err instanceof SwarmAssetError || err instanceof AgySubagentError) {
        const status =
          err.code === "NOT_FOUND"
            ? 404
            : err.code === "FORBIDDEN"
              ? 403
              : err.code === "TOO_LARGE"
                ? 413
                : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取蜂群截图失败" }, 500);
    }
  });

  app.get("/api/threads/:id/hub/swarm/members/:memberKey/transcript", async (c) => {
    const id = c.req.param("id");
    const memberKey = c.req.param("memberKey");
    const full = c.req.query("full") === "1" || c.req.query("full") === "true";
    const limitRaw = c.req.query("limit")?.trim();
    const defaultLimit = full ? 2000 : 200;
    const maxLimit = full ? 2000 : 800;
    const parsedLimit = limitRaw ? Number.parseInt(limitRaw, 10) : defaultLimit;
    const stepLimit = Number.isFinite(parsedLimit) && parsedLimit > 0 ? Math.min(maxLimit, parsedLimit) : defaultLimit;
    try {
      const transcript = await ctx.engines.readSwarmMemberTranscript(id, memberKey, {
        full,
        stepLimit,
      });
      return c.json(transcript);
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status =
          err.code === "NOT_FOUND"
            ? 404
            : err.code === "FORBIDDEN"
              ? 403
              : err.code === "TOO_LARGE"
                ? 413
                : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取蜂群成员轨迹失败" }, 500);
    }
  });

  app.post("/api/threads/:id/hub/swarm/message", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      text?: string;
      target?: string | null;
      mode?: string;
    };
    const text = body.text?.trim() ?? "";
    if (!text) return c.json({ error: "消息不能为空" }, 400);
    const mode: "auto" | "steer" | "follow_up" =
      body.mode === "steer" || body.mode === "follow_up" ? body.mode : "auto";
    try {
      const res = await ctx.engines.sendSwarmMessage(id, {
        text,
        target: body.target ?? null,
        mode,
      });
      return c.json(res);
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status = err.code === "NOT_FOUND" ? 404 : err.code === "FORBIDDEN" ? 403 : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "发送蜂群消息失败" }, 400);
    }
  });

  app.get("/api/threads/:id/hub/side-questions", async (c) => {
    const id = c.req.param("id");
    try {
      return c.json(await ctx.engines.listHubSideQuestions(id));
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取侧边追问失败" }, 502);
    }
  });

  app.post("/api/threads/:id/hub/side-questions", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { question?: string; title?: string };
    try {
      const created = await ctx.engines.createHubSideQuestion(id, body.question ?? "", body.title);
      return c.json(created, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "发起侧边追问失败" }, 400);
    }
  });

  app.get("/api/threads/:id/hub/side-questions/:sideId", async (c) => {
    const id = c.req.param("id");
    const sideId = c.req.param("sideId");
    try {
      return c.json(await ctx.engines.getHubSideQuestionDetail(id, sideId));
    } catch (err) {
      const msg = err instanceof Error ? err.message : "读取追问详情失败";
      const status = msg.includes("不存在或不属于") || msg.includes("侧聊会话不存在") ? 404 : 502;
      return c.json({ error: msg }, status);
    }
  });

  app.post("/api/threads/:id/hub/side-questions/:sideId/messages", async (c) => {
    const id = c.req.param("id");
    const sideId = c.req.param("sideId");
    const body = (await c.req.json().catch(() => ({}))) as { text?: string };
    try {
      return c.json(await ctx.engines.sendHubSideQuestionMessage(id, sideId, body.text ?? ""));
    } catch (err) {
      const msg = err instanceof Error ? err.message : "发送追问消息失败";
      const status = msg.includes("不存在或不属于") || msg.includes("侧聊会话不存在") ? 404 : 400;
      return c.json({ error: msg }, status);
    }
  });

  app.delete("/api/threads/:id/hub/side-questions/:sideId", async (c) => {
    const id = c.req.param("id");
    const sideId = c.req.param("sideId");
    try {
      return c.json(await ctx.engines.deleteHubSideQuestion(id, sideId));
    } catch (err) {
      const msg = err instanceof Error ? err.message : "删除侧边追问失败";
      const status = msg.includes("不存在或不属于") || msg.includes("侧聊会话不存在") ? 404 : 400;
      return c.json({ error: msg }, status);
    }
  });

  app.get("/api/threads/:id/hub/terminals", async (c) => {
    const id = c.req.param("id");
    const summary = ctx.db.getThreadSummary(id);
    try {
      const list = await listHubTerminals(ctx.engines.getHubClient(), summary?.agySessionId ?? null);
      return c.json(list);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "获取 Hub 终端列表失败" }, 502);
    }
  });

  app.post("/api/threads/:id/hub/terminals", async (c) => {
    const id = c.req.param("id");
    const summary = ctx.db.getThreadSummary(id);
    if (!summary) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as { splitFromTerminalId?: string };
    try {
      const created = await createHubTerminal(ctx.engines.getHubClient(), {
        cwd: summary.worktreePath || summary.cwd,
        conversationId: summary.agySessionId,
        splitFromTerminalId: body.splitFromTerminalId,
      });
      return c.json({ terminal: created }, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "创建 Hub 交互式终端失败" }, 400);
    }
  });

  app.get("/api/threads/:id/hub/chapters", async (c) => {
    const id = c.req.param("id");
    try {
      return c.json(await ctx.engines.getHubChapterTitles(id));
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取对话章节失败" }, 502);
    }
  });

  app.get("/api/threads/:id/hub/artifact-snapshots", async (c) => {
    const id = c.req.param("id");
    try {
      return c.json(await ctx.engines.getHubArtifactSnapshots(id));
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取产物快照失败" }, 502);
    }
  });

  app.post("/api/threads/:id/hub/discard-files", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { paths?: string[]; path?: string };
    const paths = Array.isArray(body.paths) ? body.paths : body.path ? [body.path] : [];
    try {
      return c.json(await ctx.engines.discardHubFileChanges(id, paths));
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "放弃文件修改失败" }, 400);
    }
  });

  // 安全读取子代理在父/子 brain 目录内生成的图片资源，供手机端内嵌缩略图与放大预览。
  app.get("/api/threads/:id/subagent/:childId/asset", (c) => {
    const threadId = c.req.param("id");
    const childId = c.req.param("childId");
    const assetPath = c.req.query("path")?.trim() ?? "";
    if (!assetPath) {
      return c.json({ error: "缺少 path 参数", code: "INVALID_ID" }, 400);
    }
    try {
      const asset = ctx.engines.readAgySubagentAsset(threadId, childId, assetPath);
      return new Response(new Uint8Array(asset.buffer), {
        status: 200,
        headers: {
          "Content-Type": asset.mimeType,
          "Content-Length": String(asset.buffer.byteLength),
          "Cache-Control": "private, max-age=3600",
        },
      });
    } catch (err) {
      if (err instanceof AgySubagentError) {
        const status = err.code === "NOT_FOUND" ? 404 : err.code === "FORBIDDEN" ? 403 : err.code === "TOO_LARGE" ? 413 : 400;
        return c.json({ error: err.message, code: err.code }, status);
      }
      return c.json({ error: err instanceof Error ? err.message : "读取子代理图片失败" }, 500);
    }
  });

  app.post("/api/threads/:id/mode", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { modeId?: string };
    const modeId = body.modeId?.trim();
    if (!modeId) return c.json({ error: "缺少 modeId" }, 400);
    try {
      await ctx.engines.updateAgyMode(id, modeId);
      return c.json({ ok: true, modeId });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "切换模式失败" }, 400);
    }
  });

  // 切换会话渠道 / 引擎（支持指定 channelId 或只传 engine）；跨引擎时把最近对话压成交接摘要注入新引擎的系统提示。
  const handleSwitchThreadChannel = async (c: import("hono").Context) => {
    const id = c.req.param("id");
    if (!id) return c.json({ error: "缺少会话 ID" }, 400);
    const body = (await c.req.json().catch(() => ({}))) as {
      engine?: string;
      channelId?: string | null;
      agyAccount?: string | null;
      carryHistory?: boolean;
    };
    const channelId = body.channelId?.trim() || null;
    const engine: ChannelDriverId | undefined =
      body.engine === "pi" ||
      body.engine === "agy" ||
      body.engine === "claude" ||
      body.engine === "codex"
        ? body.engine
        : undefined;
    if (!channelId && !engine) {
      return c.json({ error: "请提供 channelId 或有效的 engine (pi/agy/claude/codex)" }, 400);
    }
    try {
      const thread = await ctx.engines.switchEngine(id, {
        engine,
        channelId,
        agyAccount: body.agyAccount ?? null,
        carryHistory: body.carryHistory !== false,
      });
      ctx.wsHub.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: ctx.db.listThreadSummaries(false) },
      });
      if (ctx.sseHub.listenerCount(id) > 0) {
        ctx.sseHub.publish(id, { type: "thread.updated", payload: { threadId: id, thread } });
      }
      return c.json({ thread });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "切换渠道失败" }, 400);
    }
  };

  app.post("/api/threads/:id/engine", handleSwitchThreadChannel);
  app.post("/api/threads/:id/channel", handleSwitchThreadChannel);
  app.post("/api/threads/:id/permission", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { policy?: string };
    const policy = body.policy;
    if (policy !== "follow" && policy !== "auto" && policy !== "ask") {
      return c.json({ error: "policy 只能是 follow / auto / ask" }, 400);
    }
    try {
      await ctx.engines.updateAgyPermission(id, policy);
      return c.json({ ok: true, policy });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "更新权限策略失败" }, 400);
    }
  });

  app.post("/api/threads/:id/ui-response", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      requestId?: string;
      value?: string;
      confirmed?: boolean;
      cancelled?: boolean;
    };
    if (!body.requestId) return c.json({ error: "缺少 requestId" }, 400);
    await ctx.engines.respondUiRequest({
      threadId: id,
      requestId: body.requestId,
      value: body.value,
      confirmed: body.confirmed,
      cancelled: body.cancelled,
    });
    return c.json({ ok: true });
  });

  app.post("/api/threads/:id/bash", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { command?: string };
    const command = body.command?.trim() ?? "";
    if (!command) return c.json({ error: "命令不能为空" }, 400);
    try {
      const result = await ctx.engines.runBashCommand(id, command);
      return c.json(result);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "命令执行失败" }, 400);
    }
  });

  // --- P1-1: 交互式 PTY 流式终端 ---

  app.post("/api/threads/:id/terminal/open", async (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      cols?: number;
      rows?: number;
      restart?: boolean;
    };
    const cwd = thread.worktreePath?.trim() || thread.cwd;
    try {
      const snap = ctx.terminal.openOrAttach(id, cwd, {
        cols: body.cols,
        rows: body.rows,
        restart: body.restart === true,
      });
      return c.json(snap);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "打开 PTY 终端失败";
      return c.json({ error: msg }, msg.includes("上限") ? 429 : 400);
    }
  });

  app.get("/api/threads/:id/terminal", (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    const sinceRaw = c.req.query("since");
    const since = sinceRaw !== undefined ? Number(sinceRaw) : undefined;
    return c.json(ctx.terminal.getSnapshot(id, Number.isFinite(since) ? since : undefined));
  });

  app.post("/api/threads/:id/terminal/input", async (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { data?: string };
    if (typeof body.data !== "string") return c.json({ error: "缺少 data" }, 400);
    const ok = ctx.terminal.writeInput(id, body.data);
    if (!ok) return c.json({ error: "终端会话未运行，请先打开或重启 Shell" }, 409);
    return c.json({ ok: true });
  });

  app.post("/api/threads/:id/terminal/signal", async (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { signal?: string };
    const sig = body.signal === "SIGTERM" ? "SIGTERM" : "SIGINT";
    const ok = ctx.terminal.sendSignal(id, sig);
    return c.json({ ok });
  });

  app.post("/api/threads/:id/terminal/resize", async (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { cols?: number; rows?: number };
    const ok = ctx.terminal.resize(id, Number(body.cols ?? 88), Number(body.rows ?? 26));
    return c.json({ ok });
  });

  app.post("/api/threads/:id/terminal/clear", (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    return c.json({ ok: ctx.terminal.clearBuffer(id) });
  });

  app.delete("/api/threads/:id/terminal", (c) => {
    if (!ctx.terminal) return c.json({ error: "PTY 终端服务未启用" }, 503);
    const id = c.req.param("id");
    return c.json({ ok: ctx.terminal.close(id) });
  });

  // --- P1-2: 电脑端 Claude / Codex / Agy 会话接力导入 ---

  app.get("/api/external-sessions", async (c) => {
    if (!ctx.externalSessions) return c.json({ sessions: [] });
    const srcRaw = (c.req.query("source") ?? "all").trim().toLowerCase();
    const source: ExternalSessionSource | "all" =
      srcRaw === "claude" || srcRaw === "codex" || srcRaw === "agy" ? srcRaw : "all";
    const limit = Number(c.req.query("limit") ?? "40");
    const sessions = await ctx.externalSessions.listSessions({
      source,
      limit: Number.isFinite(limit) ? limit : 40,
    });
    return c.json({ sessions });
  });

  app.post("/api/external-sessions/import", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      source?: string;
      externalId?: string;
      preferHub?: boolean;
      title?: string | null;
      workspaceName?: string | null;
    };
    const source = body.source?.trim().toLowerCase();
    const externalId = body.externalId?.trim() ?? "";
    if ((source !== "claude" && source !== "codex" && source !== "agy") || !externalId) {
      return c.json({ error: "参数无效：需提供 source (claude/codex/agy) 与 externalId" }, 400);
    }
    try {
      let result: {
        readonly thread: unknown;
        readonly importedMessages: number;
        readonly alreadyImported: boolean;
      } | null = null;
      if (source === "agy" && body.preferHub === true) {
        result = await ctx.engines
          .importHubSession(externalId, { title: body.title, workspaceName: body.workspaceName })
          .catch(() => null);
      }
      if (!result) {
        if (!ctx.externalSessions) {
          if (source === "agy") {
            result = await ctx.engines.importHubSession(externalId, {
              title: body.title,
              workspaceName: body.workspaceName,
            });
          }
          if (!result) return c.json({ error: "会话导入服务未启用" }, 503);
        } else {
          try {
            result = await ctx.externalSessions.importSession(source, externalId);
          } catch (extErr) {
            if (source === "agy") {
              const hubFallback = await ctx.engines
                .importHubSession(externalId, {
                  title: body.title,
                  workspaceName: body.workspaceName,
                })
                .catch(() => null);
              if (hubFallback) result = hubFallback;
              else throw extErr;
            } else {
              throw extErr;
            }
          }
        }
      }
      ctx.wsHub.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: ctx.db.listThreadSummaries(false) },
      });
      return c.json(result);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "导入会话失败" }, 400);
    }
  });

  // --- P1-3: 定时巡检任务（ScheduledTaskService） ---

  app.get("/api/scheduled-tasks", (c) => {
    if (!ctx.scheduler) return c.json({ tasks: [] });
    return c.json({ tasks: ctx.scheduler.listTasks() });
  });

  app.post("/api/scheduled-tasks", async (c) => {
    if (!ctx.scheduler) return c.json({ error: "定时巡检服务未启用" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      projectId?: string | null;
      cwd?: string;
      cronExpr?: string;
      actionType?: string;
      payload?: string;
      enabled?: boolean;
      notifyMode?: string;
    };
    try {
      const task = ctx.scheduler.createTask({
        name: body.name ?? "",
        projectId: body.projectId ?? null,
        cwd: body.cwd ?? os.homedir(),
        cronExpr: body.cronExpr ?? "",
        actionType: body.actionType === "prompt" ? "prompt" : "shell",
        payload: body.payload ?? "",
        enabled: body.enabled,
        notifyMode:
          body.notifyMode === "always" || body.notifyMode === "never" ? body.notifyMode : "on_error",
      });
      return c.json({ task }, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "创建定时任务失败" }, 400);
    }
  });

  app.patch("/api/scheduled-tasks/:id", async (c) => {
    if (!ctx.scheduler) return c.json({ error: "定时巡检服务未启用" }, 503);
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      projectId?: string | null;
      cwd?: string;
      cronExpr?: string;
      actionType?: string;
      payload?: string;
      enabled?: boolean;
      notifyMode?: string;
    };
    try {
      const task = ctx.scheduler.updateTask(id, {
        ...(body.name !== undefined ? { name: body.name } : {}),
        ...(body.projectId !== undefined ? { projectId: body.projectId } : {}),
        ...(body.cwd !== undefined ? { cwd: body.cwd } : {}),
        ...(body.cronExpr !== undefined ? { cronExpr: body.cronExpr } : {}),
        ...(body.actionType !== undefined
          ? { actionType: body.actionType === "prompt" ? "prompt" : "shell" }
          : {}),
        ...(body.payload !== undefined ? { payload: body.payload } : {}),
        ...(body.enabled !== undefined ? { enabled: body.enabled } : {}),
        ...(body.notifyMode !== undefined
          ? {
              notifyMode:
                body.notifyMode === "always" || body.notifyMode === "never"
                  ? body.notifyMode
                  : "on_error",
            }
          : {}),
      });
      return c.json({ task });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "更新定时任务失败" }, 400);
    }
  });

  app.delete("/api/scheduled-tasks/:id", (c) => {
    if (!ctx.scheduler) return c.json({ error: "定时巡检服务未启用" }, 503);
    const id = c.req.param("id");
    return c.json({ ok: ctx.scheduler.deleteTask(id) });
  });

  app.post("/api/scheduled-tasks/:id/run", async (c) => {
    if (!ctx.scheduler) return c.json({ error: "定时巡检服务未启用" }, 503);
    const id = c.req.param("id");
    try {
      const run = await ctx.scheduler.runNow(id);
      return c.json({ run });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "立即执行失败" }, 400);
    }
  });

  app.get("/api/scheduled-tasks/:id/runs", (c) => {
    if (!ctx.scheduler) return c.json({ runs: [] });
    const id = c.req.param("id");
    const limit = Number(c.req.query("limit") ?? "15");
    return c.json({ runs: ctx.scheduler.listRuns(id, Number.isFinite(limit) ? limit : 15) });
  });

  // --- Git & Worktree ---

  app.get("/api/threads/:id/git/status", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const [status, branches] = await Promise.all([getGitStatus(cwd), listBranches(cwd)]);
    return c.json({ status, branches });
  });

  app.get("/api/threads/:id/git/diff", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const files = await getWorkingTreeDiff(cwd);
    return c.json({ files });
  });

  app.get("/api/threads/:id/git/log", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const limitRaw = Number(c.req.query("limit") ?? "30");
    const limit = Number.isFinite(limitRaw) ? Math.max(1, Math.min(100, Math.floor(limitRaw))) : 30;
    const log = await getGitCommitLog(cwd, limit);
    return c.json(log);
  });

  app.get("/api/threads/:id/git/commits/:sha/diff", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const sha = c.req.param("sha");
    try {
      const detail = await getGitCommitDiff(cwd, sha);
      return c.json(detail);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取提交 Diff 失败" }, 400);
    }
  });

  app.post("/api/threads/:id/git/commits/:sha/revert", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const res = await revertCommit({ cwd, sha: c.req.param("sha") });
    if (!res.ok) return c.json({ error: res.error, conflict: res.conflict === true }, res.conflict ? 409 : 400);
    return c.json(res);
  });

  app.post("/api/threads/:id/git/commits/:sha/cherry-pick", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const res = await cherryPickCommit({ cwd, sha: c.req.param("sha") });
    if (!res.ok) return c.json({ error: res.error, conflict: res.conflict === true }, res.conflict ? 409 : 400);
    return c.json(res);
  });

  app.post("/api/threads/:id/git/undo-last-commit", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const res = await undoLastCommit(cwd);
    if (!res.ok) return c.json({ error: res.error, pushed: res.pushed === true }, res.pushed ? 409 : 400);
    return c.json(res);
  });

  app.post("/api/threads/:id/git/worktree", async (c) => {
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      branchName?: string | null;
      baseRef?: string | null;
      startFromOrigin?: boolean;
      submodulePolicy?: WorktreeSubmodulePolicy;
      branchNamingStrategy?: WorktreeBranchNamingStrategy;
      branchPrefix?: string | null;
      runSetupScript?: boolean;
      carryUncommittedChanges?: boolean;
      attachWorktreePath?: string | null;
    };
    const activeCwd = thread.worktreePath || thread.cwd;

    if (body.attachWorktreePath?.trim()) {
      const wtInfo = await listWorktrees(activeCwd);
      const matched = wtInfo.worktrees.find((w) =>
        sameResolvedPath(w.path, body.attachWorktreePath!.trim()),
      );
      if (!matched) {
        return c.json({ error: "指定的 Worktree 不属于当前仓库" }, 400);
      }
      const workspaceChanged = !sameResolvedPath(activeCwd, matched.path);
      const sessionReset = workspaceChanged ? unbindThreadWorkspaceSession(thread) : {};
      if (!workspaceChanged) {
        ctx.engines.disposeSession(id);
      }
      ctx.db.updateThread(id, {
        cwd: matched.path,
        worktreePath: matched.isMain ? null : matched.path,
        branch: matched.branch,
        ...sessionReset,
      });
      const updated = ctx.db.getThreadSummary(id)!;
      ctx.wsHub.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: ctx.db.listThreadSummaries(false) },
      });
      if (ctx.sseHub.listenerCount(id) > 0) {
        ctx.sseHub.publish(id, {
          type: "thread.updated",
          payload: { threadId: id, thread: updated },
        });
      }
      return c.json({ thread: updated });
    }

    const res = await createWorktree({
      repoCwd: activeCwd,
      worktreesBaseDir: ctx.config.worktreesDir,
      threadId: id,
      branchName: body.branchName?.trim() || undefined,
      baseRef: body.baseRef?.trim() || undefined,
      startFromOrigin: typeof body.startFromOrigin === "boolean" ? body.startFromOrigin : undefined,
      submodulePolicy: normalizeSubmodulePolicy(body.submodulePolicy) ?? undefined,
      branchNamingStrategy: body.branchNamingStrategy
        ? normalizeBranchNamingStrategy(body.branchNamingStrategy)
        : undefined,
      branchPrefix: body.branchPrefix ?? null,
      branchHint: thread.title,
      runSetupScript: body.runSetupScript,
      carryUncommittedChanges: body.carryUncommittedChanges === true,
    });
    if (!res.ok) return c.json({ error: res.error }, 400);

    const sessionReset = unbindThreadWorkspaceSession(thread);
    ctx.db.updateThread(id, {
      cwd: res.worktreePath,
      worktreePath: res.worktreePath,
      branch: res.branch,
      ...sessionReset,
    });
    const updated = ctx.db.getThreadSummary(id)!;
    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    if (ctx.sseHub.listenerCount(id) > 0) {
      ctx.sseHub.publish(id, {
        type: "thread.updated",
        payload: { threadId: id, thread: updated },
      });
    }
    return c.json({ thread: updated, worktreeMeta: res.meta });
  });

  app.post("/api/threads/:id/git/commit", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      message?: string;
      files?: string[];
      stagedOnly?: boolean;
      amend?: boolean;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await commitChanges({
      cwd,
      message: body.message ?? "",
      files: body.files,
      stagedOnly: body.stagedOnly === true,
      amend: body.amend === true,
    });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  // --- P4-1: Selective File & Inline Hunk Staging ---

  app.post("/api/threads/:id/git/stage", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      path?: string;
      patch?: string;
      unstage?: boolean;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res =
      typeof body.patch === "string" && body.patch.trim().length > 0
        ? await stageHunkPatch({ cwd, patch: body.patch, unstage: body.unstage === true })
        : await stageFileChanges({ cwd, filePath: body.path ?? "", unstage: body.unstage === true });
    if (!res.ok) return c.json({ error: res.error }, 400);
    const status = await getGitStatus(cwd);
    return c.json({ ...res, status });
  });

  // --- P2-4: Project Actions & Git Branch/Sync/Stash/Discard ---

  app.get("/api/threads/:id/project-actions", (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    return c.json({ actions: discoverProjectActions(cwd) });
  });

  app.post("/api/threads/:id/git/checkout", async (c) => {
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      branch?: string;
      create?: boolean;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await checkoutBranch({
      cwd,
      branch: body.branch ?? "",
      create: body.create === true,
    });
    if (!res.ok) return c.json({ error: res.error }, 400);
    ctx.db.updateThread(id, { branch: res.branch });
    ctx.wsHub.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: ctx.db.listThreadSummaries(false) },
    });
    return c.json(res);
  });

  app.delete("/api/threads/:id/git/branches", async (c) => {
    const id = c.req.param("id");
    const thread = ctx.db.getThreadSummary(id);
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      branch?: string;
      force?: boolean;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await deleteBranch({
      cwd,
      branch: body.branch ?? "",
      force: body.force === true,
    });
    if (!res.ok) {
      return c.json({ error: res.error, unmerged: res.unmerged === true }, 400);
    }
    const [status, branches] = await Promise.all([getGitStatus(cwd), listBranches(cwd)]);
    return c.json({ ...res, status, branches });
  });

  app.post("/api/threads/:id/git/pull", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as { rebase?: boolean };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await pullChanges({ cwd, rebase: body.rebase !== false });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  app.post("/api/threads/:id/git/push", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as { setUpstream?: boolean };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await pushChanges({ cwd, setUpstream: body.setUpstream === true });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  app.get("/api/threads/:id/git/stashes", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const stashes = await listStashes(cwd);
    return c.json({ stashes });
  });

  app.get("/api/threads/:id/git/stashes/diff", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const ref = c.req.query("ref") ?? "";
    const cwd = thread.worktreePath || thread.cwd;
    try {
      const res = await getStashDiff(cwd, ref);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取 Stash 差异失败" }, 400);
    }
  });

  app.post("/api/threads/:id/git/stash", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      action?: "push" | "pop" | "apply" | "drop";
      message?: string;
      stashRef?: string;
      includeUntracked?: boolean;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res =
      body.action === "pop"
        ? await stashPop({ cwd, stashRef: body.stashRef })
        : body.action === "apply"
          ? await stashApply({ cwd, stashRef: body.stashRef })
          : body.action === "drop"
            ? await stashDrop({ cwd, stashRef: body.stashRef ?? "" })
            : await stashPush({
                cwd,
                message: body.message,
                includeUntracked: body.includeUntracked !== false,
              });
    if (!res.ok) return c.json({ error: res.error }, 400);
    const stashes = await listStashes(cwd);
    return c.json({ ...res, stashes });
  });

  app.post("/api/threads/:id/git/discard", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as { path?: string };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await discardFileChanges({ cwd, filePath: body.path ?? "" });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  // --- P3-4: Git Worktree Manager ---

  app.get("/api/threads/:id/git/worktrees", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const [wtInfo, branches] = await Promise.all([
      buildEnrichedWorktrees(cwd),
      listBranches(cwd),
    ]);
    return c.json({
      isRepo: wtInfo.isRepo,
      mainRoot: wtInfo.mainRoot,
      worktrees: wtInfo.worktrees,
      branches,
      hasSetupScript: wtInfo.hasSetupScript,
      setupScriptPreview: wtInfo.setupScriptPreview,
      repoSubmodulePolicy: wtInfo.repoSubmodulePolicy,
    });
  });

  app.post("/api/threads/:id/git/worktrees/merge", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      sourceBranch?: string;
      targetBranch?: string;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await mergeWorktreeBranch({
      repoCwd: cwd,
      sourceBranch: body.sourceBranch ?? "",
      targetBranch: body.targetBranch,
    });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  app.post("/api/threads/:id/git/worktrees/remove", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      worktreePath?: string;
      force?: boolean;
      deleteBranch?: boolean;
      branchName?: string | null;
    };
    const cwd = thread.worktreePath || thread.cwd;
    const res = await removeWorktree({
      repoCwd: cwd,
      worktreePath: body.worktreePath ?? "",
      worktreesBaseDir: ctx.config.worktreesDir,
      force: body.force === true,
      deleteBranch: body.deleteBranch === true,
      branchName: body.branchName ?? null,
    });
    if (!res.ok) return c.json({ error: res.error }, 400);

    // 若有会话仍绑定到被移除的 Worktree，自动安全回退到主工作区并解绑旧目录会话句柄
    let detachedAny = false;
    for (const t of ctx.db.listThreadSummaries(true)) {
      if (t.worktreePath && sameResolvedPath(t.worktreePath, res.removedPath)) {
        const sessionReset = unbindThreadWorkspaceSession(t);
        ctx.db.updateThread(t.id, {
          cwd: res.mainRoot,
          worktreePath: null,
          ...sessionReset,
        });
        detachedAny = true;
        const refreshed = ctx.db.getThreadSummary(t.id);
        if (refreshed && ctx.sseHub.listenerCount(t.id) > 0) {
          ctx.sseHub.publish(t.id, {
            type: "thread.updated",
            payload: { threadId: t.id, thread: refreshed },
          });
        }
      }
    }
    if (detachedAny) {
      ctx.wsHub.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: ctx.db.listThreadSummaries(false) },
      });
    }
    return c.json(res);
  });

  // --- Workspace Files & Attachments ---

  app.get("/api/threads/:id/files/tree", (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const root = thread.worktreePath || thread.cwd;
    const relPath = c.req.query("path") ?? "";
    const entries = listWorkspaceDirectory(root, relPath);
    if (!entries) return c.json({ error: "目录不存在或无权限" }, 404);
    return c.json({ root, path: relPath, entries });
  });

  app.get("/api/threads/:id/files/content", (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const root = thread.worktreePath || thread.cwd;
    const relPath = c.req.query("path") ?? "";
    if (!relPath) return c.json({ error: "缺少 path 参数" }, 400);
    const preview = readWorkspaceFilePreview(root, relPath);
    if (!preview) return c.json({ error: "文件不存在" }, 404);
    return c.json(preview);
  });

  app.get("/api/threads/:id/files/raw", (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const root = thread.worktreePath || thread.cwd;
    const relPath = c.req.query("path") ?? "";
    const res = resolveWorkspaceRawFile(root, relPath);
    if (!res.ok) return c.json({ error: res.error }, res.status);
    const asciiName = res.name.replace(/[^\x20-\x7e]/g, "_").replace(/["\\;\r\n]/g, "_") || "download";
    const encodedName = encodeURIComponent(res.name);
    // SAFETY: Readable.toWeb() 返回 @types/node 的 ReadableStream，与 lib.dom 的 BodyInit
    // 结构兼容但类型系统不认；Node 的 undici Response 在运行时确实接受这个流。
    const stream = Readable.toWeb(fs.createReadStream(res.absPath)) as unknown as BodyInit;
    return new Response(stream, {
      status: 200,
      headers: {
        "Content-Type": res.mimeType,
        "Content-Length": String(res.sizeBytes),
        "Content-Disposition": `attachment; filename="${asciiName}"; filename*=UTF-8''${encodedName}`,
        "Cache-Control": "private, no-store",
      },
    });
  });

  // --- P4-1: Safe Workspace File Quick-Edit ---

  app.put("/api/threads/:id/files/content", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      path?: string;
      content?: string;
      expectedSha256?: string | null;
    };
    if (typeof body.path !== "string" || typeof body.content !== "string") {
      return c.json({ error: "缺少 path 或 content 参数" }, 400);
    }
    const root = thread.worktreePath || thread.cwd;
    const res = writeWorkspaceFile({
      root,
      relPath: body.path,
      content: body.content,
      expectedSha256: body.expectedSha256,
    });
    if (!res.ok) {
      return c.json({ error: res.error, conflict: res.conflict === true }, res.conflict ? 409 : 400);
    }
    return c.json(res);
  });

  // --- Wave P10-2: Workspace File / Folder Create & Safe Delete ---

  app.post("/api/threads/:id/files/entry", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      path?: string;
      kind?: "file" | "directory";
      content?: string;
    };
    if (typeof body.path !== "string" || !body.path.trim()) {
      return c.json({ error: "缺少 path 参数" }, 400);
    }
    const kind = body.kind === "directory" ? "directory" : "file";
    const root = thread.worktreePath || thread.cwd;
    const res = createWorkspaceEntry({
      root,
      relPath: body.path,
      kind,
      content: typeof body.content === "string" ? body.content : "",
    });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  app.delete("/api/threads/:id/files/entry", (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const relPath = c.req.query("path") ?? "";
    if (!relPath.trim()) return c.json({ error: "缺少 path 参数" }, 400);
    const root = thread.worktreePath || thread.cwd;
    const res = deleteWorkspaceEntry({ root, relPath });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  app.patch("/api/threads/:id/files/entry", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      fromPath?: string;
      toPath?: string;
    };
    if (typeof body.fromPath !== "string" || typeof body.toPath !== "string") {
      return c.json({ error: "缺少 fromPath 或 toPath 参数" }, 400);
    }
    const root = thread.worktreePath || thread.cwd;
    const res = renameWorkspaceEntry({ root, fromPath: body.fromPath, toPath: body.toPath });
    if (!res.ok) return c.json({ error: res.error }, 400);
    return c.json(res);
  });

  app.get("/api/threads/:id/files/search", (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const root = thread.worktreePath || thread.cwd;
    const q = c.req.query("q") ?? "";
    const limit = Number(c.req.query("limit") ?? "50");
    return c.json({ files: searchWorkspaceFiles(root, q, Number.isFinite(limit) ? limit : 50) });
  });

  app.get("/api/threads/:id/files/grep", async (c) => {
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const root = thread.worktreePath || thread.cwd;
    const q = c.req.query("q") ?? "";
    const caseSensitive = c.req.query("caseSensitive") === "1" || c.req.query("caseSensitive") === "true";
    const regex = c.req.query("regex") === "1" || c.req.query("regex") === "true";
    const limit = Number(c.req.query("limit") ?? "80");
    const result = await searchWorkspaceContent(root, q, {
      caseSensitive,
      regex,
      limit: Number.isFinite(limit) ? limit : 80,
    });
    return c.json(result);
  });

  app.post("/api/attachments", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      name?: string;
      mimeType?: string;
      dataBase64?: string;
    };
    if (!body.name || !body.dataBase64) {
      return c.json({ error: "缺少附件内容" }, 400);
    }
    try {
      const attachment = saveUploadedAttachment({
        uploadsDir: ctx.config.uploadsDir,
        name: body.name,
        mimeType: body.mimeType ?? "application/octet-stream",
        dataBase64: body.dataBase64,
      });
      ctx.db.saveAttachment(attachment);
      return c.json({ attachment });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "附件上传失败" }, 413);
    }
  });

  app.get("/api/attachments/:id", (c) => {
    const attachmentId = c.req.param("id");
    const isHubAtt = attachmentId.startsWith("hub-att-");
    let att = ctx.db.getAttachment(attachmentId);
    let fromHubMessage = false;
    if (!att && isHubAtt) {
      att = ctx.db.findMessageAttachment(attachmentId, c.req.query("threadId") ?? null);
      fromHubMessage = Boolean(att);
    }
    if (!att || !att.path) {
      return c.json({ error: "附件不存在" }, 404);
    }

    let candidatePath = att.path;
    if (candidatePath.startsWith("file://")) {
      try {
        candidatePath = fileURLToPath(candidatePath);
      } catch {
        return c.json({ error: "附件路径无效" }, 400);
      }
    }
    if (!fs.existsSync(candidatePath)) {
      return c.json({ error: "附件不存在" }, 404);
    }

    let realPath: string;
    try {
      realPath = fs.realpathSync(candidatePath);
      if (!fs.statSync(realPath).isFile()) {
        return c.json({ error: "附件不可读" }, 404);
      }
    } catch {
      return c.json({ error: "附件不可读" }, 404);
    }

    const resolveSafeRoot = (dir: string): string => {
      try {
        return fs.realpathSync(dir);
      } catch {
        return path.resolve(dir);
      }
    };
    const allowedRoots = [resolveSafeRoot(ctx.config.uploadsDir)];
    if (fromHubMessage) {
      const hubBrainDir =
        process.env.APSIS_HUB_BRAIN_DIR?.trim() ||
        path.join(os.homedir(), ".gemini", "antigravity-cli", "brain");
      allowedRoots.push(resolveSafeRoot(hubBrainDir));
    }
    const insideAllowedRoot = allowedRoots.some((root) =>
      realPath.startsWith(root.endsWith(path.sep) ? root : root + path.sep),
    );
    if (!insideAllowedRoot) {
      return c.json({ error: "拒绝访问越界附件路径" }, 403);
    }

    const inferAttachmentContentType = (mimeType: string, filePath: string): string => {
      const trimmed = mimeType?.trim();
      if (trimmed && trimmed !== "application/octet-stream") return trimmed;
      switch (path.extname(filePath).toLowerCase()) {
        case ".png":
          return "image/png";
        case ".jpg":
        case ".jpeg":
          return "image/jpeg";
        case ".webp":
          return "image/webp";
        case ".gif":
          return "image/gif";
        case ".svg":
          return "image/svg+xml";
        case ".bmp":
          return "image/bmp";
        case ".avif":
          return "image/avif";
        case ".wav":
          return "audio/wav";
        case ".mp3":
          return "audio/mpeg";
        case ".mp4":
          return "video/mp4";
        case ".pdf":
          return "application/pdf";
        default:
          return trimmed || "application/octet-stream";
      }
    };

    const inferredMime = inferAttachmentContentType(att.mimeType, realPath).toLowerCase();
    const safeInlineMime =
      inferredMime === "image/png" ||
      inferredMime === "image/jpeg" ||
      inferredMime === "image/webp" ||
      inferredMime === "image/gif" ||
      inferredMime === "image/bmp" ||
      inferredMime === "image/avif" ||
      inferredMime === "application/pdf" ||
      inferredMime.startsWith("audio/") ||
      inferredMime.startsWith("video/");
    const safeFileName = (att.name || path.basename(realPath)).replace(/["\r\n\\]/g, "_");

    const bytes = fs.readFileSync(realPath);
    return new Response(bytes, {
      status: 200,
      headers: {
        "Content-Type": safeInlineMime ? inferredMime : "application/octet-stream",
        ...(safeInlineMime ? {} : { "Content-Disposition": `attachment; filename="${safeFileName}"` }),
        "Cache-Control": "private, max-age=3600",
        "X-Content-Type-Options": "nosniff",
        "Content-Security-Policy": "default-src 'none'; sandbox",
      },
    });
  });

  // --- Page Artifacts (Kettu-style versioned interactive pages) ---

  app.get("/api/artifacts", (c) => {
    const workspaceCwd = c.req.query("cwd") ?? null;
    const threadId = c.req.query("threadId") ?? null;
    const query = c.req.query("q") ?? null;
    const limitRaw = Number(c.req.query("limit") ?? "100");
    const limit = Number.isFinite(limitRaw) && limitRaw > 0 ? Math.min(200, Math.floor(limitRaw)) : 100;
    return c.json({
      artifacts: ctx.db.listArtifacts({ workspaceCwd, threadId, query, limit }),
    });
  });

  app.post("/api/artifacts", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      title?: string;
      kind?: string;
      content?: string;
      html?: string;
      note?: string;
      threadId?: string;
      workspaceCwd?: string;
    };
    const title = body.title?.trim() ?? "";
    const content = typeof body.content === "string" ? body.content : (typeof body.html === "string" ? body.html : "");
    if (!title) return c.json({ error: "缺少产物标题 title" }, 400);
    if (!content) return c.json({ error: "缺少产物内容 content" }, 400);
    if (Buffer.byteLength(content, "utf8") > MAX_ARTIFACT_BYTES) {
      return c.json({ error: "产物内容超过 5 MiB 上限" }, 413);
    }
    const artifact = ctx.db.createArtifact({
      title,
      kind: normalizeArtifactKind(body.kind),
      content,
      note: body.note ?? null,
      threadId: body.threadId ?? null,
      workspaceCwd: body.workspaceCwd ?? null,
    });
    ctx.wsHub.broadcastAll({
      type: "artifact.updated",
      payload: { artifact, action: "created" },
    });
    return c.json({ artifact }, 201);
  });

  app.get("/api/artifacts/:id", (c) => {
    const id = c.req.param("id");
    const versionParam = c.req.query("version");
    const version = versionParam ? Number(versionParam) : undefined;
    const artifact = ctx.db.getArtifact(id, version);
    if (!artifact) return c.json({ error: "产物或指定版本不存在" }, 404);
    return c.json({ artifact });
  });

  app.put("/api/artifacts/:id", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      title?: string;
      content?: string;
      html?: string;
      note?: string;
      baseVersion?: number;
    };
    const content =
      typeof body.content === "string"
        ? body.content
        : typeof body.html === "string"
          ? body.html
          : undefined;
    if (content !== undefined && Buffer.byteLength(content, "utf8") > MAX_ARTIFACT_BYTES) {
      return c.json({ error: "产物内容超过 5 MiB 上限" }, 413);
    }
    try {
      const artifact = ctx.db.updateArtifact(id, {
        title: body.title,
        content,
        note: body.note ?? null,
        baseVersion: typeof body.baseVersion === "number" ? body.baseVersion : undefined,
      });
      ctx.wsHub.broadcastAll({
        type: "artifact.updated",
        payload: { artifact, action: "updated" },
      });
      return c.json({ artifact });
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      if (msg.startsWith("NOT_FOUND:")) return c.json({ error: msg.slice(10) }, 404);
      if (msg.startsWith("CONFLICT:")) return c.json({ error: msg.slice(9) }, 409);
      return c.json({ error: msg }, 400);
    }
  });

  app.post("/api/artifacts/:id/versions/:version/restore", (c) => {
    const id = c.req.param("id");
    const targetVersion = Number(c.req.param("version"));
    if (!Number.isFinite(targetVersion) || targetVersion < 1) {
      return c.json({ error: "无效版本号" }, 400);
    }
    const artifact = ctx.db.restoreArtifactVersion(id, Math.floor(targetVersion));
    if (!artifact) return c.json({ error: "产物或目标版本不存在" }, 404);
    ctx.wsHub.broadcastAll({
      type: "artifact.updated",
      payload: { artifact, action: "restored" },
    });
    return c.json({ artifact });
  });

  app.delete("/api/artifacts/:id", (c) => {
    const id = c.req.param("id");
    const deleted = ctx.db.deleteArtifact(id);
    if (!deleted) return c.json({ error: "产物不存在" }, 404);
    ctx.wsHub.broadcastAll({
      type: "artifact.updated",
      payload: { id, action: "deleted" },
    });
    return c.json({ ok: true, id });
  });

  // --- FCM Offline Push Notifications ---

  const resolveAuthedDevice = (headerAuth: string | undefined, queryToken: string | undefined) => {
    const tok = extractBearerToken(headerAuth) ?? queryToken?.trim() ?? null;
    return tok ? ctx.db.findDeviceByTokenHash(sha256(tok)) : null;
  };

  app.post("/api/devices/push-token", async (c) => {
    const device = resolveAuthedDevice(c.req.header("authorization"), c.req.query("token"));
    if (!device) return c.json({ error: "仅已配对设备可注册推送令牌" }, 401);
    const body = (await c.req.json().catch(() => ({}))) as { token?: string | null };
    const token = typeof body.token === "string" ? body.token.trim() : "";
    if (token.length > 4096) {
      return c.json({ error: "推送令牌过长" }, 400);
    }
    ctx.db.updateDevicePushToken(device.id, token || null);
    const status = ctx.fcm?.getStatus();
    return c.json({
      ok: true,
      deviceId: device.id,
      registered: token.length > 0,
      registeredDevices: status?.registeredDevices ?? ctx.db.listPushTargets().length,
    });
  });

  app.get("/api/push/missed", (c) => {
    const rawSince = Number(c.req.query("since") ?? "0");
    const sinceMs = Number.isFinite(rawSince) && rawSince > 0 ? rawSince : Date.now() - 60_000;
    return c.json({
      nowMs: Date.now(),
      events: ctx.wsHub.listSettledSince(sinceMs),
    });
  });

  app.get("/api/push/status", (c) => {
    const device = resolveAuthedDevice(c.req.header("authorization"), c.req.query("token"));
    const status = ctx.fcm?.getStatus() ?? {
      configured: false,
      projectId: null,
      clientEmail: null,
      serviceAccountPath: "",
      registeredDevices: ctx.db.listPushTargets().length,
      lastSentAt: null,
      lastError: null,
    };
    return c.json({
      ...status,
      hasCurrentDeviceToken: device ? ctx.db.hasDevicePushToken(device.id) : false,
    });
  });

  app.post("/api/push/service-account", async (c) => {
    if (!ctx.fcm) return c.json({ error: "当前守护进程未启用推送模块" }, 503);
    const body = (await c.req.json().catch(() => ({}))) as { serviceAccountJson?: string };
    const raw = typeof body.serviceAccountJson === "string" ? body.serviceAccountJson.trim() : "";
    if (!raw) return c.json({ error: "缺少 serviceAccountJson" }, 400);
    try {
      const status = ctx.fcm.saveServiceAccountJson(raw);
      const device = resolveAuthedDevice(c.req.header("authorization"), c.req.query("token"));
      return c.json({
        ...status,
        hasCurrentDeviceToken: device ? ctx.db.hasDevicePushToken(device.id) : false,
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : String(err) }, 400);
    }
  });

  app.delete("/api/push/service-account", (c) => {
    if (!ctx.fcm) return c.json({ error: "当前守护进程未启用推送模块" }, 503);
    const status = ctx.fcm.removeServiceAccount();
    const device = resolveAuthedDevice(c.req.header("authorization"), c.req.query("token"));
    return c.json({
      ...status,
      hasCurrentDeviceToken: device ? ctx.db.hasDevicePushToken(device.id) : false,
    });
  });

  app.post("/api/push/test", async (c) => {
    if (!ctx.fcm) return c.json({ error: "当前守护进程未启用推送模块" }, 503);
    const device = resolveAuthedDevice(c.req.header("authorization"), c.req.query("token"));
    const result = await ctx.fcm.sendToDevices(
      {
        threadId: "fcm-test",
        kind: "test",
        title: "Apsis FCM 测试推送",
        body: `推送链路正常 · 来自 ${os.hostname()}`,
      },
      device && ctx.db.hasDevicePushToken(device.id) ? device.id : undefined,
    );
    return c.json(result, result.ok ? 200 : 400);
  });

  // --- P2-1: Turn Checkpoints & One-Click Rollback ---

  app.get("/api/threads/:id/checkpoints", (c) => {
    if (!ctx.checkpoints) return c.json({ checkpoints: [] });
    const id = c.req.param("id");
    if (!ctx.db.getThreadSummary(id)) return c.json({ error: "会话不存在" }, 404);
    const limit = Number(c.req.query("limit") ?? 50);
    return c.json({ checkpoints: ctx.checkpoints.list(id, limit) });
  });

  app.post("/api/threads/:id/checkpoints", async (c) => {
    if (!ctx.checkpoints) return c.json({ error: "检查点模块未启用" }, 503);
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as { label?: string };
    try {
      const checkpoint = await ctx.checkpoints.capture({
        threadId: id,
        label: typeof body.label === "string" && body.label.trim() ? body.label.trim() : "手动快照",
        kind: "manual",
      });
      if (!checkpoint) {
        return c.json({ error: "当前工作区不是有效的 Git 仓库，无法创建代码检查点" }, 400);
      }
      return c.json({ checkpoint, checkpoints: ctx.checkpoints.list(id) }, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "创建检查点失败" }, 400);
    }
  });

  app.get("/api/threads/:id/checkpoints/:checkpointId/diff", async (c) => {
    if (!ctx.checkpoints) return c.json({ error: "检查点模块未启用" }, 503);
    const id = c.req.param("id");
    const checkpointId = c.req.param("checkpointId");
    try {
      const diff = await ctx.checkpoints.diffAgainstWorkingTree(id, checkpointId);
      return c.json(diff);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "对比检查点失败" }, 400);
    }
  });

  app.post("/api/threads/:id/checkpoints/:checkpointId/restore", async (c) => {
    if (!ctx.checkpoints) return c.json({ error: "检查点模块未启用" }, 503);
    const id = c.req.param("id");
    const checkpointId = c.req.param("checkpointId");
    try {
      const result = await ctx.checkpoints.restore(id, checkpointId);
      return c.json({
        ...result,
        checkpoints: ctx.checkpoints.list(id),
      });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "回滚检查点失败" }, 400);
    }
  });

  // --- P2-2: Message Queue & Thread Fork ---

  app.get("/api/threads/:id/queue", (c) => {
    if (!ctx.messageQueue) return c.json({ items: [] });
    const id = c.req.param("id");
    if (!ctx.db.getThreadSummary(id)) return c.json({ error: "会话不存在" }, 404);
    return c.json({ items: ctx.messageQueue.list(id) });
  });

  app.post("/api/threads/:id/queue", async (c) => {
    if (!ctx.messageQueue) return c.json({ error: "消息队列模块未启用" }, 503);
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      text?: string;
      mode?: "auto" | "steer" | "follow_up";
      attachmentIds?: string[];
    };
    try {
      const res = ctx.messageQueue.enqueue({
        threadId: id,
        text: body.text ?? "",
        mode: body.mode ?? "follow_up",
        attachmentIds: Array.isArray(body.attachmentIds) ? body.attachmentIds : [],
      });
      return c.json(res, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "加入队列失败" }, 400);
    }
  });

  app.patch("/api/threads/:id/queue/:itemId", async (c) => {
    if (!ctx.messageQueue) return c.json({ error: "消息队列模块未启用" }, 503);
    const id = c.req.param("id");
    const itemId = c.req.param("itemId");
    const body = (await c.req.json().catch(() => ({}))) as {
      text?: string;
      mode?: "auto" | "steer" | "follow_up";
    };
    try {
      const res = ctx.messageQueue.update(id, itemId, {
        text: typeof body.text === "string" ? body.text : undefined,
        mode:
          body.mode === "auto" || body.mode === "steer" || body.mode === "follow_up"
            ? body.mode
            : undefined,
      });
      return c.json(res);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "更新排队项失败";
      return c.json({ error: msg }, msg === "排队消息不存在" ? 404 : 400);
    }
  });

  app.delete("/api/threads/:id/queue/:itemId", (c) => {
    if (!ctx.messageQueue) return c.json({ error: "消息队列模块未启用" }, 503);
    const id = c.req.param("id");
    const itemId = c.req.param("itemId");
    try {
      const items = ctx.messageQueue.remove(id, itemId);
      return c.json({ items });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "移除排队项失败" }, 404);
    }
  });

  app.delete("/api/threads/:id/queue", (c) => {
    if (!ctx.messageQueue) return c.json({ items: [] });
    const id = c.req.param("id");
    const items = ctx.messageQueue.clear(id);
    return c.json({ items });
  });

  app.post("/api/threads/:id/queue/:itemId/send-now", async (c) => {
    if (!ctx.messageQueue) return c.json({ error: "消息队列模块未启用" }, 503);
    const id = c.req.param("id");
    const itemId = c.req.param("itemId");
    try {
      const res = await ctx.messageQueue.sendNow(id, itemId);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "插队发送失败" }, 400);
    }
  });

  app.post("/api/threads/:id/fork", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      upToMessageId?: string | null;
      title?: string | null;
      createWorktree?: boolean;
      hubNewWorktree?: boolean;
      branchName?: string | null;
      baseRef?: string | null;
      startFromOrigin?: boolean;
      submodulePolicy?: WorktreeSubmodulePolicy;
      branchNamingStrategy?: WorktreeBranchNamingStrategy;
      branchPrefix?: string | null;
      runSetupScript?: boolean;
    };
    try {
      const result = await forkThread(ctx.db, {
        sourceThreadId: id,
        upToMessageId: body.upToMessageId ?? null,
        title: body.title ?? null,
        createWorktree: body.createWorktree === true,
        hubNewWorktree: body.hubNewWorktree === true,
        worktreesBaseDir: ctx.config.worktreesDir,
        branchName: body.branchName ?? null,
        baseRef: body.baseRef ?? null,
        startFromOrigin: typeof body.startFromOrigin === "boolean" ? body.startFromOrigin : undefined,
        submodulePolicy: normalizeSubmodulePolicy(body.submodulePolicy) ?? undefined,
        branchNamingStrategy: body.branchNamingStrategy
          ? normalizeBranchNamingStrategy(body.branchNamingStrategy)
          : undefined,
        branchPrefix: body.branchPrefix ?? null,
        runSetupScript: body.runSetupScript,
        allowStepForkWithoutAcpId: ctx.engines.isHubThread(id),
        nativeFork: async (sourceThreadId, targetCwd, forkAcpMessageId, upToMessageId, opts) =>
          ctx.engines.forkAgyNativeSession(sourceThreadId, targetCwd, forkAcpMessageId, upToMessageId, opts),
        hydrateNativeFork: ctx.engines.isHubThread(id)
          ? async (forkedThreadId, nativeSessionId) =>
              ctx.engines.hydrateForkedHubThread(forkedThreadId, nativeSessionId)
          : null,
      });
      ctx.wsHub.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: ctx.db.listThreadSummaries(false) },
      });
      return c.json(result, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "分叉会话失败" }, 400);
    }
  });

  app.get("/api/threads/:id/export", async (c) => {
    const id = c.req.param("id");
    const download = c.req.query("download") === "1" || c.req.query("download") === "true";
    try {
      const exported = await ctx.engines.exportThreadMarkdown(id);
      if (download) {
        c.header("Content-Type", "text/markdown; charset=utf-8");
        c.header(
          "Content-Disposition",
          `attachment; filename*=UTF-8''${encodeURIComponent(exported.filename)}`,
        );
        return c.body(exported.markdown);
      }
      return c.json(exported);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "导出会话失败";
      return c.json({ error: msg }, msg.includes("不存在") ? 404 : 400);
    }
  });

  // --- Milestone 2: Linked Environments Cross-Host Handoff ---

  app.post("/api/threads/:id/handoff/export", async (c) => {
    const id = c.req.param("id");
    const body = (await c.req.json().catch(() => ({}))) as {
      includeGit?: boolean;
      includeUncommitted?: boolean;
      maxMessages?: number;
    };
    try {
      const bundle = await exportThreadHandoffBundle(ctx.db, {
        threadId: id,
        environmentId: ctx.environmentId,
        hostname: os.hostname(),
        includeGit: body.includeGit !== false,
        includeUncommitted: body.includeUncommitted !== false,
        maxMessages: typeof body.maxMessages === "number" ? body.maxMessages : undefined,
      });
      return c.json({ bundle });
    } catch (err) {
      const msg = err instanceof Error ? err.message : "打包跨机移交快照失败";
      return c.json({ error: msg }, msg.includes("不存在") ? 404 : 400);
    }
  });

  app.post("/api/handoff/match", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      remoteOriginUrl?: string | null;
      repoFingerprint?: string | null;
      projectName?: string | null;
    };
    try {
      const candidates = await matchHandoffProjects(ctx.db, {
        remoteOriginUrl: body.remoteOriginUrl ?? null,
        repoFingerprint: body.repoFingerprint ?? null,
        projectName: body.projectName ?? null,
      });
      return c.json({ candidates });
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "匹配目标工作区失败" }, 400);
    }
  });

  app.post("/api/handoff/import", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      bundle?: ThreadHandoffBundle;
      targetProjectId?: string | null;
      workspaceMode?: string;
      branchName?: string | null;
      channelId?: string | null;
      title?: string | null;
      applyGitChanges?: boolean;
    };
    if (!body.bundle) {
      return c.json({ error: "缺少跨机交接数据包 (bundle)" }, 400);
    }
    const modeRaw = body.workspaceMode?.trim();
    const workspaceMode: HandoffWorkspaceMode =
      modeRaw === "root" || modeRaw === "context_only" ? modeRaw : "new_worktree";
    try {
      const result = await importThreadHandoffBundle(ctx.db, {
        bundle: body.bundle,
        targetHostname: os.hostname(),
        defaultCwd: os.homedir(),
        worktreesBaseDir: ctx.config.worktreesDir,
        targetProjectId: body.targetProjectId ?? null,
        workspaceMode,
        branchName: body.branchName ?? null,
        channelId: body.channelId ?? null,
        title: body.title ?? null,
        applyGitChanges: body.applyGitChanges !== false,
      });
      ctx.wsHub.broadcastAll({
        type: "shell.snapshot",
        payload: { threads: ctx.db.listThreadSummaries(false) },
      });
      return c.json(result, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "导入跨机移交会话失败" }, 400);
    }
  });

  // --- P2-3: Engine & Host Environment Doctor ---

  app.get("/api/doctor", async (c) => {
    if (!ctx.doctor) return c.json({ error: "体检模块未启用" }, 503);
    const report = await ctx.doctor.runReport();
    return c.json(report);
  });

  // --- Agent & Subagent Process Tree Visibility & Recycling ---

  app.get("/api/processes", (c) => {
    return c.json(ctx.engines.getProcessReport());
  });

  app.post("/api/processes/recycle", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as { threadId?: string };
    const threadId = typeof body.threadId === "string" ? body.threadId.trim() : "";
    if (threadId) {
      const existing = ctx.db.getThreadSummary(threadId);
      if (!existing) return c.json({ error: "会话不存在" }, 404);
      ctx.engines.disposeSession(threadId);
      return c.json({ recycledSessions: 1, threadId });
    }
    return c.json(ctx.engines.recycleAllIdleSessions());
  });

  // --- VCS & Issue Providers (Settings → 版本控制与 issue) ---

  app.get("/api/vcs/providers", async (c) => {
    if (!ctx.vcsProviders) return c.json({ error: "版本控制提供方模块未启用" }, 503);
    const res = await ctx.vcsProviders.listProviders();
    return c.json(res);
  });

  app.put("/api/vcs/providers/:id", async (c) => {
    if (!ctx.vcsProviders) return c.json({ error: "版本控制提供方模块未启用" }, 503);
    const id = c.req.param("id");
    if (!isVcsProviderId(id)) {
      return c.json({ error: `不支持的版本控制提供方：${id}` }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as {
      enabled?: boolean;
      host?: string | null;
      token?: string | null;
      clearToken?: boolean;
    };
    try {
      const res = await ctx.vcsProviders.updateProvider(id, body);
      ctx.pullRequests?.invalidateCache();
      ctx.issues?.invalidateCache();
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "保存提供方设置失败" }, 400);
    }
  });

  // --- Wave P2-B: Cross-Project PR Inbox & File-Level Viewed Tracking ---

  app.get("/api/vcs/pulls", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const stateRaw = (c.req.query("state") ?? "open").trim().toLowerCase();
    const state: "open" | "all" = stateRaw === "all" ? "all" : "open";
    const forceRefresh = c.req.query("refresh") === "1" || c.req.query("refresh") === "true";
    try {
      const res = await ctx.pullRequests.listInbox({ state, forceRefresh });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "拉取跨项目 PR 失败" }, 400);
    }
  });

  app.get("/api/vcs/pulls/:projectId/:number/files", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    try {
      const detail = await ctx.pullRequests.getPullRequestFiles(projectId, prNumber);
      return c.json(detail);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取 PR 文件变更失败" }, 400);
    }
  });

  app.put("/api/vcs/pulls/:projectId/:number/files/viewed", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as {
      repo?: string;
      viewed?: boolean;
      files?: Array<{ filePath?: string; headSha?: string }>;
    };
    const repo = typeof body.repo === "string" ? body.repo.trim() : "";
    if (!repo) return c.json({ error: "缺少仓库名 repo" }, 400);
    const files = Array.isArray(body.files)
      ? body.files
          .filter((f): f is { filePath: string; headSha?: string } => typeof f?.filePath === "string" && f.filePath.trim().length > 0)
          .map((f) => ({ filePath: f.filePath.trim(), headSha: typeof f.headSha === "string" ? f.headSha.trim() : "" }))
      : [];
    if (files.length === 0) return c.json({ error: "缺少 files 列表" }, 400);
    const result = ctx.pullRequests.setPullRequestFilesViewed(repo, prNumber, files, body.viewed !== false);
    return c.json(result);
  });

  app.post("/api/vcs/pulls/:projectId/:number/merge", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { method?: "squash" | "merge" | "rebase" };
    const method = body.method === "merge" || body.method === "rebase" ? body.method : "squash";
    try {
      const res = await ctx.pullRequests.mergePullRequest(projectId, prNumber, method);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "合并 PR 失败" }, 400);
    }
  });

  app.post("/api/vcs/pulls/:projectId/:number/comments", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { body?: string };
    try {
      const res = await ctx.pullRequests.postPullRequestComment(projectId, prNumber, body.body ?? "");
      return c.json(res, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "发表 PR 评论失败" }, 400);
    }
  });

  app.post("/api/vcs/pulls/:projectId/:number/review", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { event?: string; body?: string };
    const rawEvent = typeof body.event === "string" ? body.event.trim().toLowerCase() : "comment";
    const event =
      rawEvent === "approve"
        ? "approve"
        : rawEvent === "request_changes"
          ? "request_changes"
          : rawEvent === "comment"
            ? "comment"
            : null;
    if (!event) return c.json({ error: "非法的审阅动作（支持 approve / request_changes / comment）" }, 400);
    try {
      const res = await ctx.pullRequests.submitPullRequestReview(projectId, prNumber, event, body.body ?? "");
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "提交 PR 审阅失败" }, 400);
    }
  });

  /** Wave P12-1: 切换 PR / MR 的草稿与就绪状态 */
  app.patch("/api/vcs/pulls/:projectId/:number/draft", async (c) => {
    if (!ctx.pullRequests) return c.json({ error: "PR 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { draft?: unknown };
    if (typeof body.draft !== "boolean") {
      return c.json({ error: "缺少布尔参数 draft" }, 400);
    }
    try {
      const res = await ctx.pullRequests.setPullRequestDraft(projectId, prNumber, body.draft);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "切换 PR 草稿状态失败" }, 400);
    }
  });

  // --- Wave P3: Cross-Platform Issue Inbox & Comment Loop ---

  app.get("/api/vcs/issues", async (c) => {
    if (!ctx.issues) return c.json({ error: "Issue 收件箱模块未启用" }, 503);
    const stateRaw = (c.req.query("state") ?? "open").trim().toLowerCase();
    const state: "open" | "all" = stateRaw === "all" ? "all" : "open";
    const forceRefresh = c.req.query("refresh") === "1" || c.req.query("refresh") === "true";
    try {
      const res = await ctx.issues.listInbox({ state, forceRefresh });
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "拉取跨平台 Issue 失败" }, 400);
    }
  });

  app.post("/api/vcs/issues/:projectId", async (c) => {
    if (!ctx.issues) return c.json({ error: "Issue 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const body = (await c.req.json().catch(() => ({}))) as {
      title?: string;
      body?: string;
      labels?: unknown;
    };
    const title = typeof body.title === "string" ? body.title.trim() : "";
    if (!title) return c.json({ error: "Issue 标题不能为空" }, 400);
    const description = typeof body.body === "string" ? body.body : "";
    const labels = Array.isArray(body.labels)
      ? body.labels.filter((l): l is string => typeof l === "string" && l.trim().length > 0)
      : undefined;
    try {
      const created = await ctx.issues.createIssue(projectId, { title, body: description, labels });
      return c.json(created, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "创建 Issue 失败" }, 400);
    }
  });

  app.get("/api/vcs/issues/:projectId/:number", async (c) => {
    if (!ctx.issues) return c.json({ error: "Issue 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const issueNumber = Number(c.req.param("number"));
    if (!Number.isInteger(issueNumber) || issueNumber <= 0) {
      return c.json({ error: "非法的 Issue 编号" }, 400);
    }
    try {
      const detail = await ctx.issues.getIssueDetail(projectId, issueNumber);
      return c.json(detail);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取 Issue 详情失败" }, 400);
    }
  });

  app.patch("/api/vcs/issues/:projectId/:number", async (c) => {
    if (!ctx.issues) return c.json({ error: "Issue 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const issueNumber = Number(c.req.param("number"));
    if (!Number.isInteger(issueNumber) || issueNumber <= 0) {
      return c.json({ error: "非法的 Issue 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { state?: string };
    const rawState = typeof body.state === "string" ? body.state.trim().toLowerCase() : "";
    const state = rawState === "closed" ? "closed" : rawState === "open" ? "open" : null;
    if (!state) return c.json({ error: "非法的 Issue 状态（支持 open / closed）" }, 400);
    try {
      const res = await ctx.issues.updateIssueState(projectId, issueNumber, state);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "更新 Issue 状态失败" }, 400);
    }
  });

  app.post("/api/vcs/issues/:projectId/:number/comments", async (c) => {
    if (!ctx.issues) return c.json({ error: "Issue 收件箱模块未启用" }, 503);
    const projectId = c.req.param("projectId");
    const issueNumber = Number(c.req.param("number"));
    if (!Number.isInteger(issueNumber) || issueNumber <= 0) {
      return c.json({ error: "非法的 Issue 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { body?: string };
    const text = typeof body.body === "string" ? body.body.trim() : "";
    if (!text) return c.json({ error: "评论内容不能为空" }, 400);
    try {
      const res = await ctx.issues.postIssueComment(projectId, issueNumber, text);
      return c.json(res, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "发表评论失败" }, 400);
    }
  });

  // --- P3-1 / Wave P4: Multi-Platform Thread VCS Overview & PR/MR Loop ---

  app.get("/api/threads/:id/github/overview", async (c) => {
    if (!ctx.vcsRouter && !ctx.github) return c.json({ error: "VCS 集成模块未启用" }, 503);
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const cwd = thread.worktreePath || thread.cwd;
    const overview = ctx.vcsRouter
      ? await ctx.vcsRouter.getOverviewForDirectory(cwd)
      : { ...(await ctx.github!.getOverview(cwd)), provider: "github" as const };
    return c.json(overview);
  });

  app.get("/api/threads/:id/github/runs/:runId/logs", async (c) => {
    if (!ctx.vcsRouter && !ctx.github) return c.json({ error: "VCS 集成模块未启用" }, 503);
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const runId = Number(c.req.param("runId"));
    if (!Number.isInteger(runId) || runId <= 0) {
      return c.json({ error: "非法的 Workflow Run ID" }, 400);
    }
    const cwd = thread.worktreePath || thread.cwd;
    try {
      const detail = ctx.vcsRouter
        ? await ctx.vcsRouter.getRunFailedLogForDirectory(cwd, runId)
        : await ctx.github!.getRunFailedLog(cwd, runId);
      return c.json(detail);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "读取 CI 日志失败" }, 400);
    }
  });

  /** Wave P12-1: 一键重跑失败 CI 任务 / Pipeline */
  app.post("/api/threads/:id/github/runs/:runId/rerun", async (c) => {
    if (!ctx.vcsRouter && !ctx.github) return c.json({ error: "VCS 集成模块未启用" }, 503);
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const runId = Number(c.req.param("runId"));
    if (!Number.isInteger(runId) || runId <= 0) {
      return c.json({ error: "非法的 Workflow Run ID" }, 400);
    }
    const cwd = thread.worktreePath || thread.cwd;
    try {
      const res = ctx.vcsRouter
        ? await ctx.vcsRouter.rerunRunForDirectory(cwd, runId)
        : await ctx.github!.rerunRun(cwd, runId);
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "重跑 CI 任务失败" }, 400);
    }
  });

  app.post("/api/threads/:id/github/prs", async (c) => {
    if (!ctx.vcsRouter && !ctx.github) return c.json({ error: "VCS 集成模块未启用" }, 503);
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const body = (await c.req.json().catch(() => ({}))) as {
      title?: string;
      body?: string;
      base?: string;
      draft?: boolean;
    };
    const cwd = thread.worktreePath || thread.cwd;
    try {
      const input = {
        title: body.title,
        body: body.body,
        base: body.base,
        draft: body.draft === true,
      };
      const res = ctx.vcsRouter
        ? await ctx.vcsRouter.createPrForDirectory(cwd, input)
        : await ctx.github!.createPr(cwd, input);
      ctx.pullRequests?.invalidateCache();
      return c.json(res, 201);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "创建 PR / MR 失败" }, 400);
    }
  });

  app.post("/api/threads/:id/github/prs/:number/merge", async (c) => {
    if (!ctx.vcsRouter && !ctx.github) return c.json({ error: "VCS 集成模块未启用" }, 503);
    const thread = ctx.db.getThreadSummary(c.req.param("id"));
    if (!thread) return c.json({ error: "会话不存在" }, 404);
    const prNumber = Number(c.req.param("number"));
    if (!Number.isInteger(prNumber) || prNumber <= 0) {
      return c.json({ error: "非法的 PR 编号" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as {
      method?: "squash" | "merge" | "rebase";
    };
    const method = body.method === "merge" || body.method === "rebase" ? body.method : "squash";
    const cwd = thread.worktreePath || thread.cwd;
    try {
      const res = ctx.vcsRouter
        ? await ctx.vcsRouter.mergePrForDirectory(cwd, prNumber, method)
        : await ctx.github!.mergePr(cwd, prNumber, method);
      ctx.pullRequests?.invalidateCache();
      return c.json(res);
    } catch (err) {
      return c.json({ error: err instanceof Error ? err.message : "合并 PR / MR 失败" }, 400);
    }
  });

  // --- P3-2: Global Activity Inbox ---

  app.get("/api/activity", (c) => {
    if (!ctx.activity) {
      return c.json({
        attentionCount: 0,
        runningCount: 0,
        queuedCount: 0,
        items: [],
        generatedAt: new Date().toISOString(),
      });
    }
    return c.json(ctx.activity.getFeed());
  });

  // --- P3-4: Global Full-Text Search (SQLite FTS/LIKE + Antigravity Hub SearchConversations) ---

  app.get("/api/search", async (c) => {
    const q = (c.req.query("q") ?? "").trim();
    const limitRaw = Number(c.req.query("limit") ?? "30");
    const limit = Number.isFinite(limitRaw) ? Math.max(1, Math.min(60, Math.floor(limitRaw))) : 30;
    const local = ctx.db.searchGlobalHistory(q, limit);
    if (q.length < 2) return c.json(local);

    const hubClient = ctx.engines.getHubClient();
    if (!hubClient) return c.json(local);

    try {
      const hubRaw = await hubClient.searchConversations(
        { query: q, limit: Math.min(limit, 20) },
        { timeoutMs: 1_500 },
      );
      const rawResults = Array.isArray(hubRaw.results) ? hubRaw.results : [];
      if (rawResults.length === 0) return c.json(local);

      const seenThreadIds = new Set<string>(
        local.hits.map((h) => h.threadId).filter((id): id is string => Boolean(id)),
      );
      const seenCascades = new Set<string>();
      const hubHits: Array<{
        readonly kind: "hub_session";
        readonly id: string;
        readonly threadId: string | null;
        readonly externalId: string;
        readonly threadTitle: string;
        readonly projectName: string | null;
        readonly role: string | null;
        readonly artifactId: string | null;
        readonly artifactKind: string | null;
        readonly snippet: string;
        readonly timestamp: string;
      }> = [];

      const hubConversationsDir = path.join(os.homedir(), ".gemini", "antigravity-cli", "conversations");
      for (const item of rawResults.slice(0, 40)) {
        if (hubHits.length >= 8) break;
        if (!item || typeof item !== "object") continue;
        const rec = item as Record<string, unknown>;
        const cascadeId = typeof rec.cascadeId === "string" ? rec.cascadeId.trim() : "";
        if (!cascadeId || seenCascades.has(cascadeId)) continue;
        seenCascades.add(cascadeId);

        const existing = ctx.db.findThreadByExternalSession("agy", cascadeId);
        if (existing && seenThreadIds.has(existing.id)) continue;
        // Skip stale Hub search-index ghosts whose local .db was already cleaned up.
        if (!existing && !fs.existsSync(path.join(hubConversationsDir, `${cascadeId}.db`))) continue;
        if (existing) seenThreadIds.add(existing.id);

        const title =
          (typeof rec.title === "string" && rec.title.trim()) ||
          existing?.title ||
          "Hub 历史会话";
        let workspaceName: string | null = null;
        if (typeof rec.workspaceName === "string" && rec.workspaceName.trim()) {
          const rawWs = rec.workspaceName.trim();
          try {
            workspaceName = decodeURIComponent(rawWs);
          } catch {
            workspaceName = rawWs;
          }
        }
        const snippet =
          typeof rec.snippet === "string" ? rec.snippet.replace(/\s+/g, " ").trim().slice(0, 220) : "";
        const timestamp =
          typeof rec.lastModifiedTime === "string" ? rec.lastModifiedTime : "";
        const matchSource = typeof rec.matchSource === "string" ? rec.matchSource : "";
        const role =
          matchSource === "MATCH_SOURCE_USER"
            ? "user"
            : matchSource === "MATCH_SOURCE_AGENT"
              ? "assistant"
              : null;

        hubHits.push({
          kind: "hub_session",
          id: `hub:${cascadeId}`,
          threadId: existing?.id ?? null,
          externalId: cascadeId,
          threadTitle: title,
          projectName: workspaceName,
          role,
          artifactId: null,
          artifactKind: null,
          snippet,
          timestamp,
        });
      }

      if (hubHits.length === 0) return c.json(local);
      const localCap = Math.max(12, limit - hubHits.length);
      const mergedHits = [...local.hits.slice(0, localCap), ...hubHits];

      return c.json({
        query: local.query,
        total: mergedHits.length,
        hits: mergedHits,
      });
    } catch {
      return c.json(local);
    }
  });

  // --- System Database Storage Stats & On-Demand Compaction ---

  const readDatabaseFileSizes = () => {
    const safeFileSize = (p: string | undefined): number => {
      if (!p) return 0;
      try {
        return fs.statSync(p).size;
      } catch {
        return 0;
      }
    };
    const dbPath = ctx.config.dbPath;
    return {
      dbFileBytes: safeFileSize(dbPath),
      walFileBytes: dbPath ? safeFileSize(`${dbPath}-wal`) : 0,
      shmFileBytes: dbPath ? safeFileSize(`${dbPath}-shm`) : 0,
    };
  };

  app.get("/api/system/database/stats", (c) => {
    const stats = ctx.db.getStorageStats();
    return c.json({
      ...readDatabaseFileSizes(),
      stats,
    });
  });

  app.post("/api/system/database/compact", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      vacuum?: boolean;
      deletedArtifactRetentionDays?: number;
      purgePairingTokens?: boolean;
      purgeStaleRecords?: boolean;
      rebuildFts?: boolean;
    };
    const retentionRaw = body.deletedArtifactRetentionDays;
    const deletedArtifactRetentionDays =
      typeof retentionRaw === "number" && Number.isFinite(retentionRaw)
        ? Math.max(0, Math.min(365, Math.floor(retentionRaw)))
        : 7;
    try {
      const result = ctx.db.compactStorage({
        vacuum: body.vacuum === true,
        deletedArtifactRetentionDays,
        purgePairingTokens: body.purgePairingTokens !== false,
        purgeStaleRecords: body.purgeStaleRecords !== false,
        rebuildFts: body.rebuildFts === true,
        optimizeFts: true,
      });
      const stats = ctx.db.getStorageStats();
      return c.json({
        ok: true,
        result,
        ...readDatabaseFileSizes(),
        stats,
      });
    } catch (err) {
      return c.json(
        { error: err instanceof Error ? err.message : "数据库维护压缩失败" },
        500,
      );
    }
  });

  // --- System Self-Update (GitHub Releases + git ff-only + systemd restart) ---

  app.get("/api/system/update/check", async (c) => {
    const status = await checkDaemonUpdate();
    return c.json(status);
  });

  app.post("/api/system/update/apply", async (c) => {
    try {
      const result = await applyDaemonUpdate();
      return c.json(result, result.ok ? 200 : 409);
    } catch (err) {
      const message = err instanceof Error ? err.message : String(err);
      return c.json({ ok: false, updated: false, restarting: false, message }, 500);
    }
  });

  // --- Agent CLI Updates (agy / pi / claude / codex) ---

  const agentUpdater =
    ctx.agentUpdater ??
    new AgentUpdateService({
      config: ctx.config,
      channels: ctx.channels,
      engines: ctx.engines,
      runtime: {
        onAfterUpdate: async (driver) => {
          const matching = ctx.channels.listChannels().filter((ch) => ch.driver === driver);
          await Promise.all(matching.map((ch) => ctx.channels.probeChannel(ch.id).catch(() => null)));
          ctx.wsHub.broadcastAll({
            type: "channels.updated",
            payload: { channels: ctx.channels.listChannels() },
          });
        },
      },
    });

  app.get("/api/agents/updates", async (c) => {
    const refresh = c.req.query("refresh") === "1" || c.req.query("refresh") === "true";
    try {
      const overview = await agentUpdater.checkAll({ refresh });
      return c.json(overview);
    } catch (err) {
      const message = err instanceof Error ? err.message : "检查 Agent 更新状态失败";
      return c.json({ error: message }, 500);
    }
  });

  app.post("/api/agents/updates/apply-all", async (c) => {
    const body = (await c.req.json().catch(() => ({}))) as {
      drivers?: unknown;
      force?: unknown;
    };
    const drivers = Array.isArray(body.drivers)
      ? body.drivers.filter((d): d is ChannelDriverId => typeof d === "string" && isSupportedAgentDriver(d))
      : undefined;
    const force = body.force === true;
    try {
      const applied = await agentUpdater.applyAll({ drivers, force });
      return c.json(applied);
    } catch (err) {
      const message = err instanceof Error ? err.message : "批量更新 Agent 失败";
      return c.json({ error: message }, 500);
    }
  });

  app.post("/api/agents/updates/:driver/apply", async (c) => {
    const rawDriver = c.req.param("driver").trim().toLowerCase();
    if (!isSupportedAgentDriver(rawDriver)) {
      return c.json({ error: `不支持的 Agent 引擎: ${rawDriver}`, code: "INVALID_DRIVER" }, 400);
    }
    const body = (await c.req.json().catch(() => ({}))) as { force?: unknown };
    const force = body.force === true;
    try {
      const applied = await agentUpdater.applyUpdate(rawDriver, { force });
      return c.json(applied, applied.result.ok ? 200 : 500);
    } catch (err) {
      if (err instanceof AgentUpdateError) {
        const status = err.code === "BUSY" || err.code === "RUNNING_THREADS" ? 409 : 400;
        return c.json(
          {
            error: err.message,
            code: err.code,
            ...(typeof err.activeRunningThreads === "number"
              ? { activeRunningThreads: err.activeRunningThreads }
              : {}),
          },
          status,
        );
      }
      const message = err instanceof Error ? err.message : "执行 Agent 更新失败";
      return c.json({ error: message }, 500);
    }
  });

  const themeCatalog = ctx.themeCatalog ?? new ThemeCatalogService(defaultThemesDir(ctx.config.dataDir));

  app.get("/api/themes", (c) => {
    try {
      return c.json(themeCatalog.listThemes());
    } catch (err) {
      const message = err instanceof Error ? err.message : "读取宿主机主题库失败";
      return c.json({ error: message }, 500);
    }
  });

  app.get("/api/themes/:file/cover", (c) => {
    const file = c.req.param("file");
    const dark = c.req.query("dark") === "1" || c.req.query("dark") === "true";
    const cover = themeCatalog.readThemeCover(file, dark);
    if (!cover) return c.json({ error: "主题封面不存在" }, 404);
    return new Response(new Uint8Array(cover.bytes), {
      status: 200,
      headers: {
        "Content-Type": cover.contentType,
        "Cache-Control": "private, max-age=300",
      },
    });
  });

  app.get("/api/themes/:file/download", (c) => {
    const file = c.req.param("file");
    const archive = themeCatalog.readThemeArchive(file);
    if (!archive) return c.json({ error: "主题包不存在" }, 404);
    return new Response(new Uint8Array(archive.bytes), {
      status: 200,
      headers: {
        "Content-Type": archive.contentType,
        "Content-Disposition": `attachment; filename="${encodeURIComponent(archive.fileName)}"`,
        "Content-Length": String(archive.bytes.length),
      },
    });
  });

  app.post("/api/themes/upload", async (c) => {
    try {
      const contentType = c.req.header("content-type")?.toLowerCase() ?? "";
      let fileName = c.req.header("x-theme-filename")?.trim() ?? "";
      let bytes: Buffer;
      if (contentType.includes("multipart/form-data")) {
        const form = await c.req.formData();
        const fileField = form.get("file");
        if (!fileField || typeof fileField === "string") {
          return c.json({ error: "缺少 file 上传字段" }, 400);
        }
        if (!fileName) fileName = fileField.name || "theme.apsis-theme.zip";
        const ab = await fileField.arrayBuffer();
        if (ab.byteLength > MAX_THEME_UPLOAD_BYTES) {
          return c.json({ error: "主题包体积超过 32 MB 上限" }, 413);
        }
        bytes = Buffer.from(ab);
      } else {
        const ab = await c.req.arrayBuffer();
        if (ab.byteLength > MAX_THEME_UPLOAD_BYTES) {
          return c.json({ error: "主题包体积超过 32 MB 上限" }, 413);
        }
        bytes = Buffer.from(ab);
      }
      if (!fileName) fileName = `theme-${Date.now()}.apsis-theme.zip`;
      const entry = themeCatalog.saveUploadedThemePack(fileName, bytes);
      return c.json({ ok: true, theme: entry }, 201);
    } catch (err) {
      const message = err instanceof Error ? err.message : "上传主题包失败";
      return c.json({ error: message }, 400);
    }
  });

  app.delete("/api/themes/:file", (c) => {
    const file = c.req.param("file");
    const removed = themeCatalog.deleteThemePack(file);
    if (!removed) return c.json({ error: "主题包不存在或文件名非法" }, 404);
    return c.json({ ok: true });
  });

  return app;
}
