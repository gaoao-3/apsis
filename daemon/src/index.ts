import { serve } from "@hono/node-server";
import { createNodeWebSocket } from "@hono/node-ws";
import { Hono } from "hono";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import qrcode from "qrcode-terminal";
import { ensureArtifactCliDir } from "./artifacts.ts";
import { mintPairingToken, sha256 } from "./auth.ts";
import { detectAdvertiseUrls, loadConfig } from "./config.ts";
import { KeyCodeDatabase } from "./db.ts";
import { AgyCapabilitiesService } from "./agy/AgyCapabilitiesService.ts";
import { AgySessionManager } from "./agy/AgySessionManager.ts";
import { AgyStorageReclaimService } from "./agy/AgyStorageReclaimService.ts";
import { AgyHubSessionManager } from "./agyHub/AgyHubSessionManager.ts";
import {
  configureExtraSwarmBrainRoots,
  hydrateThreadSummariesWithSwarm,
} from "./agyHub/HubSwarmReader.ts";
import { SwarmWatchService } from "./agyHub/SwarmWatchService.ts";
import { createHubTerminalWsSession, type HubTerminalWsSession } from "./agyHub/HubTerminalBridge.ts";
import {
  HubVoiceSessionRegistry,
  createHubVoiceProxySession,
  type HubVoiceProxySession,
} from "./agyHub/HubVoiceBridge.ts";
import { AgyToolBridge } from "./agy/toolBridge.ts";
import { buildAgyToolHandlers } from "./agy/toolHandlers.ts";
import { AgyLogSyncService } from "./agy/agyLogSync.ts";
import { ChannelRegistry } from "./channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "./channels/PiModelProviders.ts";
import { ActivityService } from "./activity/ActivityService.ts";
import { DeviceJoinService } from "./devices/deviceJoinService.ts";
import { DoctorService } from "./doctor/DoctorService.ts";
import { GitHubService } from "./github/GitHubService.ts";
import { IssueInboxService } from "./vcs/IssueInboxService.ts";
import { PullRequestInboxService } from "./vcs/PullRequestInboxService.ts";
import { VcsAdapterRouter } from "./vcs/VcsAdapterRouter.ts";
import { VcsProvidersService } from "./vcs/VcsProvidersService.ts";
import { EngineRouter } from "./engines.ts";
import { ExternalSessionService } from "./externalSessions/ExternalSessionService.ts";
import { FcmPushService } from "./fcm.ts";
import { CheckpointService } from "./git/CheckpointService.ts";
import { CliHarnessSessionManager } from "./harness/CliHarnessSessionManager.ts";
import {
  getNativeLoadError,
  getNativeRuntimeInfo,
  nativeFsWatchDisposeAll,
  nativePreviewWsDisposeAll,
  nativeVoiceDisposeAll,
} from "./native/nativeBridge.ts";
import { WorkspaceWatchService } from "./files/WorkspaceWatchService.ts";
import { PiSessionManager } from "./pi/PiSessionManager.ts";
import { PreviewTokenStore } from "./preview/previewService.ts";
import {
  attachWebSocketsWithPreviewProxy,
  type MinimalWebSocketServerCtor,
} from "./preview/previewWsProxy.ts";
import { MessageQueueService } from "./queue/MessageQueueService.ts";
import { createApiRouter, extractBearerToken } from "./routes.ts";
import { ScheduledTaskService } from "./scheduler/ScheduledTaskService.ts";
import { CompositeEventBus, SseHub } from "./sse.ts";
import { TerminalService } from "./terminal/TerminalService.ts";
import { syncBuiltinSkills } from "./themes/builtinSkills.ts";
import { ThreadAutomationService } from "./threads/threadAutomation.ts";
import { ThreadTitleService } from "./titles/ThreadTitleService.ts";
import { registerWebStaticRoutes } from "./webStatic.ts";
import { WsHub } from "./ws.ts";

function main(): void {
  const args = process.argv.slice(2);
  const subcommand = args[0] ?? "serve";
  const config = loadConfig();
  const db = new KeyCodeDatabase(config.dbPath);

  if (subcommand === "pair") {
    const labelIdx = args.indexOf("--label");
    const label = labelIdx !== -1 && args[labelIdx + 1] ? args[labelIdx + 1]! : "Android 手机";
    const { code, expiresAt } = mintPairingToken(db, label, 30);
    const urls = detectAdvertiseUrls(config.port);
    const primaryUrl = urls[0] ?? `http://127.0.0.1:${config.port}`;
    const pairUri = `apsis://pair?url=${encodeURIComponent(primaryUrl)}&code=${encodeURIComponent(code)}`;

    console.log("\n=== Apsis 配对凭证（30 分钟有效）===");
    console.log("设备标签 :", label);
    console.log("配对码   :", code);
    console.log("有效期至 :", expiresAt);
    console.log("可用地址 :");
    for (const u of urls) console.log("  -", u);
    console.log("配对深链 :", pairUri);
    console.log("");
    qrcode.generate(pairUri, { small: true });
    process.exit(0);
  }

  db.resetStaleRunningThreads();
  const environmentId = db.getOrCreateEnvironmentId();
  const localArtifactToken = `arttok_${crypto.randomBytes(24).toString("hex")}`;
  const artifactBinDir = ensureArtifactCliDir(config.dataDir);
  try {
    const skillSync = syncBuiltinSkills({ dataDir: config.dataDir });
    if (skillSync.synced.length > 0) {
      console.log(
        `[skills] synced ${skillSync.skills.join(", ")} -> ${skillSync.synced.length} target(s)`,
      );
    }
  } catch (err) {
    console.warn("[skills] builtin skill sync failed:", err);
  }
  const runtimeConfig = {
    ...config,
    artifactToken: localArtifactToken,
    artifactBinDir,
  };
  const wsHub = new WsHub();
  const sseHub = new SseHub();
  const fcm = new FcmPushService({ db, dataDir: config.dataDir });
  let messageQueue: MessageQueueService | null = null;
  const eventBus = new CompositeEventBus(wsHub, sseHub, (event) => {
    if (event.type !== "thread.settled") return;
    const p = event.payload as {
      threadId?: string;
      kind?: string;
      title?: string;
      body?: string;
      requestId?: string;
      requestMethod?: string;
    } | null;
    if (!p?.threadId) return;
    const kind =
      p.kind === "failed" || p.kind === "needs-input" ? p.kind : "completed";
    messageQueue?.onThreadSettled(p.threadId, kind);
    const title = p.title || "会话更新";
    const body = p.body || "点击查看结果";
    wsHub.recordSettledAlert({
      threadId: p.threadId,
      kind,
      title,
      body,
      requestId: p.requestId,
      requestMethod: p.requestMethod,
      occurredAtMs: Date.now(),
    });
    // 仅向当前未连着活跃 WebSocket 的离线设备发 FCM，避免双通道竞态与配额浪费
    void fcm.sendToDevices(
      {
        threadId: p.threadId,
        kind,
        title,
        body,
        requestId: p.requestId,
        requestMethod: p.requestMethod,
      },
      { excludeDeviceIds: wsHub.onlineDeviceIds() },
    );
  });
  const channels = new ChannelRegistry(runtimeConfig, db);
  const providers = new PiModelProviderStore();
  const pi = new PiSessionManager(runtimeConfig, db, eventBus, channels);
  // 反向工具通道：daemon 自建一个 127.0.0.1 上的 MCP server，通过 session/new 注入给 agy，
  // 让 agent 能反过来查会话/账号，或把结果直接做成手机端可打开的页面产物。
  const agyToolBridge: AgyToolBridge = new AgyToolBridge(
    buildAgyToolHandlers({
      db,
      environmentId,
      hostname: () => os.hostname(),
      listAccounts: () => agy.listAccounts(),
      listDisabledAccounts: () => agy.listDisabledAccounts(),
      defaultAccountId: () => agy.getDefaultAccountId(),
      cachedQuotas: () => agy.getCachedQuotas(),
      // 主动消息：写进会话并广播，手机端会像普通回复一样出现在对话里。
      appendUserFacingMessage: (threadId, text) => {
        const message = {
          id: crypto.randomUUID(),
          threadId,
          role: "assistant" as const,
          text,
          thinking: null,
          toolCalls: [],
          attachments: [],
          usage: null,
          createdAt: new Date().toISOString(),
        };
        db.appendMessage(message);
        eventBus.broadcastThread(threadId, {
          type: "message.committed",
          payload: { threadId, message },
        });
        return { id: message.id };
      },
      // 推送只在设备离线时发，避免和活跃 WebSocket 双通道竞态。
      pushNotification: async (threadId, title, body) => {
        await fcm.sendToDevices(
          { threadId, kind: "needs-input", title, body },
          { excludeDeviceIds: wsHub.onlineDeviceIds() },
        );
      },
    }),
  );
  const agy = new AgySessionManager(runtimeConfig, db, eventBus, channels, agyToolBridge);
  channels.setAntigravityRuntimeProvider(() => agy.managedRuntime);
  // 单实例托管 profile 接管旧影子账号的 token / 历史会话（幂等），必须在任何 agy 子进程启动前完成。
  agy.migrateLegacyAccountState();
  const extraSwarmBrainRoots = [
    path.join(agy.managedRuntime.profileDir, "antigravity-acp", "brain"),
    path.join(runtimeConfig.dataDir, "antigravity", "profile", "antigravity-acp", "brain"),
  ];
  try {
    for (const entry of fs.readdirSync(runtimeConfig.agyAccountsDir, { withFileTypes: true })) {
      if (entry.isDirectory()) {
        extraSwarmBrainRoots.push(
          path.join(runtimeConfig.agyAccountsDir, entry.name, ".gemini", "antigravity-cli", "brain"),
        );
      }
    }
  } catch {
    // ignore missing shadow accounts dir
  }
  configureExtraSwarmBrainRoots(extraSwarmBrainRoots);
  const harness = new CliHarnessSessionManager(runtimeConfig, db, eventBus, channels);
  const agyLogSync = new AgyLogSyncService(db, {
    agyAccountsDir: runtimeConfig.agyAccountsDir,
    disabledAgyAccountsDir: runtimeConfig.agyDisabledAccountsDir,
    extraGeminiDirs: [agy.managedRuntime.profileDir],
  });
  const agyHub = new AgyHubSessionManager(db, eventBus, channels, { config: runtimeConfig });
  const engines = new EngineRouter(runtimeConfig, db, eventBus, pi, agy, channels, harness, undefined, agyHub);
  agyHub.start();
  const titleService = new ThreadTitleService({
    db,
    providers,
    getPiCatalog: () => engines.getCachedCatalog(),
    listHarnessModels: () => engines.listHarnessModels(),
    getAgyModels: () => engines.getKnownAgyModels(),
    refreshAgyModels: (force) => engines.listAgyModels(force),
    refreshPiCatalog: (force) => engines.warmCatalog(os.homedir(), { force }),
    channels,
    config: runtimeConfig,
    bus: eventBus,
    agyRunner: (input) => engines.runAgyTitlePrompt(input),
    piRpcRunner: (input) => engines.runPiTitlePrompt(input),
  });
  engines.setTitleService(titleService);
  const terminal = new TerminalService(eventBus, { dataDir: config.dataDir });
  const externalSessions = new ExternalSessionService(db, channels);
  const scheduler = new ScheduledTaskService({ db, engines, channels, fcm, eventBus });
  const threadAutomation = new ThreadAutomationService({ db, engines, wsHub, sseHub, fcm });
  const checkpoints = new CheckpointService(db);
  messageQueue = new MessageQueueService({ db, dispatcher: engines, eventBus, checkpoints });
  const doctor = new DoctorService({
    config: runtimeConfig,
    db,
    engines,
    channels,
    providers,
    fcm,
  });
  const vcsProviders = new VcsProvidersService(db);
  const github = new GitHubService(undefined, {
    resolveToken: () => vcsProviders.getEffectiveToken("github"),
  });
  const vcsRouter = VcsAdapterRouter.createDefault({ github, vcsProviders });
  const pullRequests = new PullRequestInboxService(db, github, vcsRouter);
  const issues = new IssueInboxService(db, vcsRouter);
  const activity = new ActivityService(db);
  const agyCapabilities = new AgyCapabilitiesService({
    resolveAgyBin: () => {
      const installed = engines.getAntigravityManagedRuntime().resolveInstallation();
      if (installed && installed.harnessPath === null) {
        return installed.executablePath;
      }
      return runtimeConfig.agyBin || "agy";
    },
  });
  const agyReclaim = new AgyStorageReclaimService({
    dataDir: runtimeConfig.dataDir,
    db,
    capabilities: agyCapabilities,
    resolveTargetRoots: () => {
      const targets: Array<{ readonly cliRoot: string; readonly profileDir: string | null; readonly homePath: string }> = [];
      const hostHome = os.homedir();
      const managedRt = engines.getAntigravityManagedRuntime();
      const profileDir = managedRt.resolveInstallation() !== null ? managedRt.profileDir : null;
      if (profileDir) {
        targets.push({
          cliRoot: path.join(profileDir, "antigravity-acp"),
          profileDir,
          homePath: hostHome,
        });
      }
      targets.push({
        cliRoot: path.join(hostHome, ".gemini", "antigravity-cli"),
        profileDir: null,
        homePath: hostHome,
      });
      return targets;
    },
  });

  const app = new Hono();
  const deviceJoin = new DeviceJoinService();
  const previewTokens = new PreviewTokenStore();
  const { wss, injectWebSocket, upgradeWebSocket } = createNodeWebSocket({ app });

  app.get(
    "/ws",
    upgradeWebSocket((c) => {
      const token =
        extractBearerToken(c.req.header("authorization")) ??
        c.req.query("token")?.trim() ??
        null;
      const device = token ? db.findDeviceByTokenHash(sha256(token)) : null;

      let registered: ReturnType<WsHub["register"]> | null = null;
      return {
        onOpen(_evt, ws) {
          if (!device) {
            ws.close(4401, "Unauthorized");
            return;
          }
          registered = wsHub.register(ws, device.id);
          ws.send(
            JSON.stringify({
              type: "shell.snapshot",
              payload: { threads: hydrateThreadSummariesWithSwarm(db.listThreadSummaries(false)) },
            }),
          );
          const pendingJoinRequests = deviceJoin.listPending();
          if (pendingJoinRequests.length > 0) {
            ws.send(
              JSON.stringify({
                type: "device.join.updated",
                payload: { pendingRequests: pendingJoinRequests },
              }),
            );
          }
        },
        onMessage(evt) {
          if (!registered) return;
          const text = typeof evt.data === "string" ? evt.data : String(evt.data);
          wsHub.handleClientMessage(registered, text);
        },
        onClose() {
          if (registered) wsHub.unregister(registered);
        },
      };
    }),
  );

  // Milestone 5: Full-Duplex Hub Voice Call WebSocket Bridge (16kHz PCM up / 24kHz PCM + JSON down)
  const voiceSessionRegistry = new HubVoiceSessionRegistry();
  app.get(
    "/api/hub/voice/ws",
    upgradeWebSocket((c) => {
      const token =
        extractBearerToken(c.req.header("authorization")) ??
        c.req.query("token")?.trim() ??
        null;
      const device = token ? db.findDeviceByTokenHash(sha256(token)) : null;
      const threadId = c.req.query("threadId")?.trim() ?? "";
      const voice = c.req.query("voice")?.trim() ?? "Fola";
      const sampleRate = Number(c.req.query("sampleRate") ?? "16000");
      const playbackSpeed = Number(c.req.query("playbackSpeed") ?? "1.0");
      const planModel = Number(c.req.query("planModel") ?? "0");
      const codecParam = c.req.query("codec")?.trim().toLowerCase();
      const codec: "pcm" | "opus" = codecParam === "opus" ? "opus" : "pcm";
      const dspParam = c.req.query("dsp")?.trim().toLowerCase();
      const enableDsp = dspParam === "1" || dspParam === "true";
      const opusBitrateRaw = Number(c.req.query("opusBitrate") ?? "");
      const opusBitrate = Number.isFinite(opusBitrateRaw) && opusBitrateRaw > 0 ? opusBitrateRaw : undefined;
      const acceptLanguage = c.req.header("accept-language") ?? null;

      let voiceSession: HubVoiceProxySession | null = null;
      let boundCascadeId: string | null = null;
      let closedEarly = false;
      const pendingMessages: unknown[] = [];

      const cleanupClientSocket = (reason: string) => {
        if (closedEarly) return;
        closedEarly = true;
        pendingMessages.length = 0;
        if (voiceSession && boundCascadeId) {
          voiceSessionRegistry.unregister(boundCascadeId, voiceSession);
        }
        voiceSession?.close(1000, reason);
        voiceSession = null;
      };

      return {
        onOpen(_evt, ws) {
          if (!device) {
            ws.close(4401, "Unauthorized");
            return;
          }
          if (!threadId) {
            ws.send(JSON.stringify({ type: "error", message: "缺少 threadId 参数" }));
            ws.close(4400, "Missing threadId");
            return;
          }
          void engines
            .ensureHubCascadeForVoice(threadId)
            .then(async ({ cascadeId, hubBaseUrl }) => {
              if (closedEarly) return;
              const evicted = await voiceSessionRegistry.evictIfActive(cascadeId);
              if (closedEarly) return;
              boundCascadeId = cascadeId;
              const created = createHubVoiceProxySession(ws, {
                hubBaseUrl,
                conversationId: cascadeId,
                voice,
                sampleRate: Number.isFinite(sampleRate) ? sampleRate : 16000,
                playbackSpeed: Number.isFinite(playbackSpeed) ? playbackSpeed : 1.0,
                planModel: Number.isFinite(planModel) ? planModel : 0,
                codec,
                enableDsp,
                opusBitrate,
                acceptLanguage,
                initialConnectDelayMs: evicted ? 120 : 0,
                onSessionClosed: () => {
                  voiceSessionRegistry.unregister(cascadeId, created);
                },
              });
              voiceSession = created;
              voiceSessionRegistry.register(cascadeId, created, ws);
              for (const queued of pendingMessages) {
                created.handleClientMessage(queued);
              }
              pendingMessages.length = 0;
            })
            .catch((err: unknown) => {
              if (closedEarly) return;
              ws.send(
                JSON.stringify({
                  type: "error",
                  message: err instanceof Error ? err.message : "初始化语音通话失败",
                }),
              );
              ws.close(1011, "Voice init failed");
            });
        },
        onMessage(evt) {
          if (closedEarly) return;
          if (voiceSession) {
            voiceSession.handleClientMessage(evt.data);
          } else if (pendingMessages.length < 16) {
            pendingMessages.push(evt.data);
          }
        },
        onError() {
          cleanupClientSocket("Client socket error");
        },
        onClose() {
          cleanupClientSocket("Client disconnected");
        },
      };
    }),
  );

  // Milestone 6.3: Persistent Hub Interactive PTY Terminal WebSocket Stream
  app.get(
    "/api/hub/terminals/:tid/ws",
    upgradeWebSocket((c) => {
      const token =
        extractBearerToken(c.req.header("authorization")) ??
        c.req.query("token")?.trim() ??
        null;
      const device = token ? db.findDeviceByTokenHash(sha256(token)) : null;
      const terminalId = c.req.param("tid")?.trim() ?? "";

      let termSession: HubTerminalWsSession | null = null;
      return {
        onOpen(_evt, ws) {
          if (!device) {
            ws.close(4401, "Unauthorized");
            return;
          }
          const hubClient = engines.getHubClient();
          if (!hubClient || !terminalId) {
            ws.send(JSON.stringify({ type: "error", message: "Hub 终端未就绪" }));
            ws.close(1011, "Hub unavailable");
            return;
          }
          termSession = createHubTerminalWsSession(ws, hubClient, terminalId);
        },
        onMessage(evt) {
          termSession?.handleClientMessage(evt.data);
        },
        onClose() {
          termSession?.close();
          termSession = null;
        },
      };
    }),
  );


  app.route(
    "/",
    createApiRouter({
      config: runtimeConfig,
      db,
      pi,
      engines,
      channels,
      providers,
      wsHub,
      sseHub,
      fcm,
      agyLogSync,
      terminal,
      externalSessions,
      scheduler,
      checkpoints,
      messageQueue,
      doctor,
      github,
      vcsProviders,
      vcsRouter,
      pullRequests,
      issues,
      activity,
      agyCapabilities,
      agyReclaim,
      titleService,
      environmentId,
      localArtifactToken,
      deviceJoin,
      previewTokens,
    }),
  );

  // 同端口托管 Apsis Web 静态构建产物（web/dist），开发期可通过 Vite 代理直连本端口
  registerWebStaticRoutes(app);

  let dbMaintenanceBootTimer: ReturnType<typeof setTimeout> | null = null;
  let dbMaintenanceInterval: ReturnType<typeof setInterval> | null = null;
  const runDbMaintenance = () => {
    try {
      const res = db.compactStorage({
        vacuum: false,
        deletedArtifactRetentionDays: 7,
        purgePairingTokens: true,
        purgeStaleRecords: true,
        optimizeFts: true,
      });
      const freedPages = Math.max(0, res.pageCountBefore - res.pageCountAfter);
      if (
        res.compressedMessages > 0 ||
        res.compressedThinking > 0 ||
        res.compressedArtifacts > 0 ||
        res.purgedArtifacts > 0 ||
        res.purgedPairingTokens > 0 ||
        res.purgedStaleRecords > 0 ||
        res.ftsRebuilt ||
        freedPages > 0
      ) {
        const savedMb = (res.savedBytes / (1024 * 1024)).toFixed(2);
        console.log(
          `[Apsis DB] 自动维护完成：压缩(tc=${res.compressedMessages}, think=${res.compressedThinking}, art=${res.compressedArtifacts}) 清理(art=${res.purgedArtifacts}, pair=${res.purgedPairingTokens}, stale=${res.purgedStaleRecords}) 释放=${savedMb}MB 页=${res.pageCountBefore}->${res.pageCountAfter}${res.ftsRebuilt ? " FTS已重建" : ""}`,
        );
      }
    } catch (err) {
      console.warn("[Apsis DB] 自动存储维护失败:", err instanceof Error ? err.message : err);
    }
  };
  const scheduleDbMaintenance = () => {
    dbMaintenanceBootTimer = setTimeout(() => {
      dbMaintenanceBootTimer = null;
      runDbMaintenance();
      dbMaintenanceInterval = setInterval(runDbMaintenance, 24 * 60 * 60 * 1000);
      dbMaintenanceInterval.unref?.();
    }, 30_000);
    dbMaintenanceBootTimer.unref?.();
  };

  const server = serve(
    {
      fetch: app.fetch,
      hostname: config.host,
      port: config.port,
    },
    (info) => {
      const urls = detectAdvertiseUrls(info.port);
      console.log(`[Apsis Daemon] 已启动 · 环境=${environmentId.slice(0, 8)} (${os.hostname()})`);
      const nativeInfo = getNativeRuntimeInfo();
      if (nativeInfo) {
        console.log(
          `[Apsis Native] Rust 内核 v${nativeInfo.version} (${nativeInfo.platform}/${nativeInfo.arch}) 已预热 · ${nativeInfo.features.length} 项特性: ${nativeInfo.features.join(", ")}`,
        );
      } else {
        const loadErr = getNativeLoadError();
        console.log(
          `[Apsis Native] 未加载原生加速包（已平滑运行于 TS 回退模式${loadErr ? `: ${loadErr}` : ""}）`,
        );
      }
      for (const u of urls) {
        console.log(`  → ${u}`);
      }
      // Warm model/command catalog in background so clients see models immediately.
      void pi.warmCatalog(os.homedir());
      // 启动后后台重探一次全部 Agent 渠道，确保托管运行时升级或重启后版本/路径实时同步到客户端
      void channels
        .probeAll()
        .then((list) => {
          eventBus.broadcastAll({ type: "channels.updated", payload: { channels: list } });
        })
        .catch(() => null);
      // 后台增量同步本机 Antigravity（CLI/IDE/多账号）会话日志至 usage_ledger
      agyLogSync.startBackground();
      // 后台增量同步本机 Claude Code / Codex 会话用量至 usage_ledger
      void externalSessions.syncExternalUsageToLedger().catch(() => null);
      // 启动定时巡检任务调度器
      scheduler.start();
      // 启动会话 Snooze 唤醒与 429 自动续跑巡检
      threadAutomation.start();
      // 按用户配置的周期（默认 30 分钟，可自由调整/关闭）串行自动刷新 Antigravity 账号额度
      engines.startAgyQuotaAutoRefresh();
      // 按用户策略（默认关闭，开启后定期巡检）自动回收超期旧会话与孤立缓存
      agyReclaim.start();
      // 启动后延迟 30 秒执行一次轻量 SQLite 存储维护，之后每 24 小时增量瘦身与 WAL 截断
      scheduleDbMaintenance();
    },
  );

  attachWebSocketsWithPreviewProxy(server, injectWebSocket, {
    wssCtor: wss.constructor as unknown as MinimalWebSocketServerCtor,
    previewTokens,
    db,
    selfPort: config.port,
  });

  const workspaceWatch = new WorkspaceWatchService({ db, eventBus });
  const swarmWatch = new SwarmWatchService({ db, eventBus });
  swarmWatch.start();
  const watchHooks = {
    onThreadSubscribed: (tid: string) => {
      workspaceWatch.retainThread(tid);
      swarmWatch.retainThread(tid);
    },
    onThreadUnsubscribed: (tid: string) => {
      workspaceWatch.releaseThread(tid);
      swarmWatch.releaseThread(tid);
    },
  };
  wsHub.setSubscriptionHooks(watchHooks);
  sseHub.setSubscriptionHooks(watchHooks);

  const gracefulStop = () => {
    if (dbMaintenanceBootTimer) {
      clearTimeout(dbMaintenanceBootTimer);
      dbMaintenanceBootTimer = null;
    }
    if (dbMaintenanceInterval) {
      clearInterval(dbMaintenanceInterval);
      dbMaintenanceInterval = null;
    }
    agyReclaim.stop();
    threadAutomation.stop();
    scheduler.stop();
    messageQueue?.dispose();
    terminal.disposeAll();
    workspaceWatch.disposeAll();
    swarmWatch.disposeAll();
    nativeFsWatchDisposeAll();
    nativePreviewWsDisposeAll();
    nativeVoiceDisposeAll();
    agyLogSync.stop();
    wsHub.disconnectAll();
    engines.shutdown();
    const finalizeDbAndExit = () => {
      try {
        db.sqlite.exec("PRAGMA optimize;");
        db.sqlite.exec("PRAGMA wal_checkpoint(PASSIVE);");
      } catch {
        // ignore
      }
      try {
        db.close();
      } catch {
        // ignore double-close
      }
      process.exit(0);
    };
    server.close(finalizeDbAndExit);
    (server as { closeAllConnections?: () => void }).closeAllConnections?.();
    const forceTimer = setTimeout(finalizeDbAndExit, 2000);
    forceTimer.unref?.();
  };
  process.on("SIGINT", gracefulStop);
  process.on("SIGTERM", gracefulStop);
}

main();
