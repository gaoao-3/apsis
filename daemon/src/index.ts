import { serve } from "@hono/node-server";
import { createNodeWebSocket } from "@hono/node-ws";
import { Hono } from "hono";
import os from "node:os";
import qrcode from "qrcode-terminal";
import { mintPairingToken, sha256 } from "./auth.ts";
import { detectAdvertiseUrls, loadConfig } from "./config.ts";
import { KeyCodeDatabase } from "./db.ts";
import { AgySessionManager } from "./agy/AgySessionManager.ts";
import { ChannelRegistry } from "./channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "./channels/PiModelProviders.ts";
import { EngineRouter } from "./engines.ts";
import { PiSessionManager } from "./pi/PiSessionManager.ts";
import { createApiRouter, extractBearerToken } from "./routes.ts";
import { CompositeEventBus, SseHub } from "./sse.ts";
import { InteractiveTerminal } from "./terminal/InteractiveTerminal.ts";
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
    const pairUri = `keycode://pair?url=${encodeURIComponent(primaryUrl)}&code=${encodeURIComponent(code)}`;

    console.log("\n=== KeyCode 配对凭证（30 分钟有效）===");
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
  const wsHub = new WsHub();
  const sseHub = new SseHub();
  const eventBus = new CompositeEventBus(wsHub, sseHub);
  const channels = new ChannelRegistry(config, db);
  const providers = new PiModelProviderStore();
  const pi = new PiSessionManager(config, db, eventBus, channels);
  const agy = new AgySessionManager(config, db, eventBus, channels);
  const engines = new EngineRouter(config, db, eventBus, pi, agy, channels);

  const app = new Hono();
  const { injectWebSocket, upgradeWebSocket } = createNodeWebSocket({ app });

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
          registered = wsHub.register(ws);
          ws.send(
            JSON.stringify({
              type: "shell.snapshot",
              payload: { threads: db.listThreadSummaries(false) },
            }),
          );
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

  const activeTerminals = new Set<InteractiveTerminal>();

  app.get(
    "/ws/terminal",
    upgradeWebSocket((c) => {
      const token =
        extractBearerToken(c.req.header("authorization")) ??
        c.req.query("token")?.trim() ??
        null;
      const device = token ? db.findDeviceByTokenHash(sha256(token)) : null;
      const threadId = c.req.query("threadId")?.trim() ?? "";
      const summary = threadId ? db.getThreadSummary(threadId) : null;
      let terminal: InteractiveTerminal | null = null;

      return {
        onOpen(_evt, ws) {
          if (!device) {
            ws.close(4401, "Unauthorized");
            return;
          }
          if (!summary) {
            ws.close(4404, "Thread not found");
            return;
          }
          const cwd = summary.worktreePath || summary.cwd;
          terminal = new InteractiveTerminal(cwd, {
            onOutput(data) {
              try {
                ws.send(JSON.stringify({ type: "terminal.output", data }));
              } catch {
                // socket already closed
              }
            },
            onExit(code, signal) {
              activeTerminals.delete(terminal!);
              try {
                ws.send(JSON.stringify({ type: "terminal.exit", code, signal }));
                ws.close(1000, "terminal exited");
              } catch {
                // socket already closed
              }
            },
          });
          activeTerminals.add(terminal);
          terminal.start();
          ws.send(JSON.stringify({ type: "terminal.ready", cwd, shell: "bash" }));
        },
        onMessage(evt) {
          if (!terminal) return;
          const text = typeof evt.data === "string" ? evt.data : String(evt.data);
          let msg: Record<string, unknown>;
          try {
            msg = JSON.parse(text) as Record<string, unknown>;
          } catch {
            return;
          }
          if (msg.type === "input" && typeof msg.data === "string") {
            terminal.write(msg.data);
          }
        },
        onClose() {
          if (terminal) {
            activeTerminals.delete(terminal);
            terminal.stop();
            terminal = null;
          }
        },
      };
    }),
  );

  app.route("/", createApiRouter({ config, db, pi, engines, channels, providers, wsHub, sseHub, environmentId }));

  const server = serve(
    {
      fetch: app.fetch,
      hostname: config.host,
      port: config.port,
    },
    (info) => {
      const urls = detectAdvertiseUrls(info.port);
      console.log(`[KeyCode Daemon] 已启动 · 环境=${environmentId.slice(0, 8)} (${os.hostname()})`);
      for (const u of urls) {
        console.log(`  → ${u}`);
      }
      // Warm model/command catalog in background so clients see models immediately.
      void pi.warmCatalog(os.homedir());
    },
  );

  injectWebSocket(server);

  const gracefulStop = () => {
    for (const terminal of activeTerminals) terminal.stop();
    activeTerminals.clear();
    engines.shutdown();
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(0), 2000);
  };
  process.on("SIGINT", gracefulStop);
  process.on("SIGTERM", gracefulStop);
}

main();
