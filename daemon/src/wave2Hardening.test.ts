import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { AgyHubSessionManager } from "./agyHub/AgyHubSessionManager.ts";
import { HubConnectClient } from "./agyHub/HubConnectClient.ts";
import { KeyCodeDatabase } from "./db.ts";
import {
  createWorkspaceEntry,
  readWorkspaceFilePreview,
  writeWorkspaceFile,
} from "./files/FileService.ts";
import {
  applyClaudeStreamEvent,
  applyCodexStreamEvent,
  type HarnessTurnAccumulator,
} from "./harness/CliHarnessSessionManager.ts";
import { PreviewTokenStore } from "./preview/previewService.ts";
import { MessageQueueService } from "./queue/MessageQueueService.ts";
import { createApiRouter, type AppContext } from "./routes.ts";
import { SseHub } from "./sse.ts";
import { TerminalService } from "./terminal/TerminalService.ts";
import { parseWebPage, validateWebParseUrl, WebParseError } from "./web/webParserService.ts";
import { WsHub } from "./ws.ts";

function sha256(text: string): string {
  return crypto.createHash("sha256").update(text).digest("hex");
}

function makeTestRouter(opts?: {
  wsHub?: WsHub;
  sseHub?: SseHub;
  previewTokens?: PreviewTokenStore;
  terminalCloseCalls?: string[];
  engines?: Partial<AppContext["engines"]>;
}) {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave2-route-"));
  const uploadsDir = path.join(tmpDir, "uploads");
  fs.mkdirSync(uploadsDir, { recursive: true });
  const db = new KeyCodeDatabase(path.join(tmpDir, "daemon.sqlite"));
  const wsHub = opts?.wsHub ?? new WsHub();
  const sseHub = opts?.sseHub ?? new SseHub();
  const previewTokens = opts?.previewTokens ?? new PreviewTokenStore();
  const terminalCloseCalls = opts?.terminalCloseCalls ?? [];

  const adminToken = "tok-admin-wave2";
  const victimToken = "tok-victim-wave2";
  db.registerDevice("dev-admin", "Admin", sha256(adminToken));
  db.registerDevice("dev-victim", "Victim", sha256(victimToken));

  const ctx = {
    environmentId: "env-wave2-test",
    config: {
      port: 3888,
      host: "127.0.0.1",
      dataDir: tmpDir,
      uploadsDir,
      defaultCwd: tmpDir,
    },
    db,
    engines: {
      disposeSession: () => {},
      abortThread: async () => {},
      syncHubThreadAnnotations: async () => {},
      revokeAgyTools: () => {},
      ...(opts?.engines ?? {}),
    } as unknown as AppContext["engines"],
    wsHub,
    sseHub,
    previewTokens,
    terminal: {
      close: (tid: string) => {
        terminalCloseCalls.push(tid);
      },
    } as unknown as AppContext["terminal"],
  } as unknown as AppContext;

  const app = createApiRouter(ctx);
  return {
    app,
    db,
    tmpDir,
    uploadsDir,
    wsHub,
    sseHub,
    previewTokens,
    adminToken,
    victimToken,
    terminalCloseCalls,
    cleanup: () => {
      db.sqlite.close();
      fs.rmSync(tmpDir, { recursive: true, force: true });
    },
  };
}

test("CORS/PNA blocks arbitrary public origins while keeping LAN/localhost allowed, and bodyLimit rejects >64KiB pair requests", async () => {
  const env = makeTestRouter();
  try {
    // Public origin preflight with PNA must be rejected with 403 and no PNA/ACA-Origin headers
    const evilOpt = await env.app.request("/api/bootstrap", {
      method: "OPTIONS",
      headers: {
        Origin: "https://evil.example",
        "Access-Control-Request-Method": "GET",
        "Access-Control-Request-Private-Network": "true",
      },
    });
    assert.equal(evilOpt.status, 403);
    assert.equal(evilOpt.headers.get("access-control-allow-origin"), null);
    assert.equal(evilOpt.headers.get("access-control-allow-private-network"), null);

    // Public origin GET should not receive Access-Control-Allow-Origin
    const evilGet = await env.app.request("/health", {
      method: "GET",
      headers: { Origin: "https://evil.example" },
    });
    assert.equal(evilGet.status, 200);
    assert.equal(evilGet.headers.get("access-control-allow-origin"), null);

    // Tailscale / RFC1918 LAN origin stays allowed
    const tsOpt = await env.app.request("/api/bootstrap", {
      method: "OPTIONS",
      headers: {
        Origin: "http://100.88.12.34:3888",
        "Access-Control-Request-Method": "GET",
        "Access-Control-Request-Private-Network": "true",
      },
    });
    assert.equal(tsOpt.status, 204);
    assert.equal(tsOpt.headers.get("access-control-allow-origin"), "http://100.88.12.34:3888");
    assert.equal(tsOpt.headers.get("access-control-allow-private-network"), "true");

    // >64 KiB body on /api/pair/request must be rejected with HTTP 413
    const hugeBody = JSON.stringify({ label: "x".repeat(80 * 1024) });
    const tooBig = await env.app.request("/api/pair/request", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: hugeBody,
    });
    assert.equal(tooBig.status, 413);

    // Unauthenticated /api/pair/request must not leak host hostname and must enforce per-IP pending cap (2)
    const r1 = await env.app.request("/api/pair/request", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Forwarded-For": "192.168.1.99" },
      body: JSON.stringify({ label: "Phone 1" }),
    });
    assert.equal(r1.status, 201);
    const b1 = (await r1.json()) as { hostname?: string };
    assert.equal(b1.hostname, "");

    const r2 = await env.app.request("/api/pair/request", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Forwarded-For": "192.168.1.99" },
      body: JSON.stringify({ label: "Phone 2" }),
    });
    assert.equal(r2.status, 201);

    const r3 = await env.app.request("/api/pair/request", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Forwarded-For": "192.168.1.99" },
      body: JSON.stringify({ label: "Phone 3" }),
    });
    assert.equal(r3.status, 429);
  } finally {
    env.cleanup();
  }
});

test("DELETE /api/devices/:id immediately severs WS, SSE, and preview tokens for the revoked device", async () => {
  const env = makeTestRouter();
  try {
    let victimWsClosed = false;
    let adminWsClosed = false;
    env.wsHub.register(
      {
        send: () => {},
        close: () => {
          victimWsClosed = true;
        },
      } as never,
      "dev-victim",
    );
    env.wsHub.register(
      {
        send: () => {},
        close: () => {
          adminWsClosed = true;
        },
      } as never,
      "dev-admin",
    );

    let victimSseRevoked = false;
    let adminSseRevoked = false;
    env.sseHub.subscribe("t-rev", () => {}, {
      deviceId: "dev-victim",
      onRevoked: () => {
        victimSseRevoked = true;
      },
    });
    env.sseHub.subscribe("t-rev", () => {}, {
      deviceId: "dev-admin",
      onRevoked: () => {
        adminSseRevoked = true;
      },
    });

    const victimPv = env.previewTokens.mint(Date.now(), { deviceId: "dev-victim" });
    const adminPv = env.previewTokens.mint(Date.now(), { deviceId: "dev-admin" });
    assert.equal(env.previewTokens.verify(victimPv.token), true);
    assert.equal(env.previewTokens.verify(adminPv.token), true);

    const res = await env.app.request("/api/devices/dev-victim", {
      method: "DELETE",
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    assert.equal(res.status, 200);

    assert.equal(victimWsClosed, true);
    assert.equal(adminWsClosed, false);
    assert.equal(victimSseRevoked, true);
    assert.equal(adminSseRevoked, false);
    assert.equal(env.sseHub.listenerCount("t-rev"), 1);
    assert.equal(env.previewTokens.verify(victimPv.token), false);
    assert.equal(env.previewTokens.verify(adminPv.token), true);
  } finally {
    env.cleanup();
  }
});

test("Attachments & project favicon enforce CSP sandbox and force download for SVG/HTML", async () => {
  const env = makeTestRouter();
  try {
    const svgPath = path.join(env.uploadsDir, "xss.svg");
    const pngPath = path.join(env.uploadsDir, "ok.png");
    fs.writeFileSync(svgPath, '<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>');
    fs.writeFileSync(pngPath, Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]));

    env.db.saveAttachment({
      id: "att-svg",
      name: "xss.svg",
      mimeType: "image/svg+xml",
      sizeBytes: fs.statSync(svgPath).size,
      path: svgPath,
    });
    env.db.saveAttachment({
      id: "att-png",
      name: "ok.png",
      mimeType: "image/png",
      sizeBytes: fs.statSync(pngPath).size,
      path: pngPath,
    });

    const svgRes = await env.app.request("/api/attachments/att-svg", {
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    assert.equal(svgRes.status, 200);
    assert.equal(svgRes.headers.get("content-type"), "application/octet-stream");
    assert.match(svgRes.headers.get("content-disposition") ?? "", /^attachment;/);
    assert.equal(svgRes.headers.get("content-security-policy"), "default-src 'none'; sandbox");
    assert.equal(svgRes.headers.get("x-content-type-options"), "nosniff");

    const pngRes = await env.app.request("/api/attachments/att-png", {
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    assert.equal(pngRes.status, 200);
    assert.equal(pngRes.headers.get("content-type"), "image/png");
    assert.equal(pngRes.headers.get("content-disposition"), null);
    assert.equal(pngRes.headers.get("content-security-policy"), "default-src 'none'; sandbox");

    // Project favicon SVG must also carry CSP sandbox + nosniff
    const projRoot = path.join(env.tmpDir, "proj-fav");
    fs.mkdirSync(projRoot, { recursive: true });
    fs.writeFileSync(path.join(projRoot, "favicon.svg"), '<svg xmlns="http://www.w3.org/2000/svg"/>');
    const proj = env.db.upsertProject({ name: "FavProj", rootPath: projRoot });
    const favRes = await env.app.request(`/api/projects/${proj.id}/favicon`, {
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    assert.equal(favRes.status, 200);
    assert.equal(favRes.headers.get("content-security-policy"), "default-src 'none'; sandbox");
    assert.equal(favRes.headers.get("x-content-type-options"), "nosniff");
  } finally {
    env.cleanup();
  }
});

test("FileService blocks nested symlink escape, dangling symlink creation, and .git file preview", () => {
  const base = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave2-fs-"));
  const root = path.join(base, "repo");
  const outside = path.join(base, "outside");
  fs.mkdirSync(path.join(root, ".git"), { recursive: true });
  fs.mkdirSync(outside, { recursive: true });
  fs.writeFileSync(path.join(root, ".git", "config"), "[core]\n\trepositoryformatversion = 0\n");

  try {
    // 1. Nested symlink write escape: repo/link-out -> ../outside
    fs.symlinkSync(outside, path.join(root, "link-out"));
    const writeRes = writeWorkspaceFile({
      root,
      relPath: "link-out/nested/pwn.txt",
      content: "owned",
    });
    assert.equal(writeRes.ok, false);
    assert.equal(fs.existsSync(path.join(outside, "nested", "pwn.txt")), false);

    // 2. Dangling symlink creation via createWorkspaceEntry
    fs.symlinkSync(path.join(outside, "dangling-target.txt"), path.join(root, "dangling.txt"));
    const createRes = createWorkspaceEntry({
      root,
      relPath: "dangling.txt",
      kind: "file",
      content: "should-not-write",
    });
    assert.equal(createRes.ok, false);
    assert.equal(fs.existsSync(path.join(outside, "dangling-target.txt")), false);

    // 3. .git/config must be blocked from preview
    assert.equal(readWorkspaceFilePreview(root, ".git/config"), null);
    assert.equal(readWorkspaceFilePreview(root, ".git"), null);

    // 4. Legitimate nested file write & preview still works cleanly
    const okCreate = createWorkspaceEntry({
      root,
      relPath: "src/hello.txt",
      kind: "file",
      content: "hello wave2",
    });
    assert.equal(okCreate.ok, true);
    const preview = readWorkspaceFilePreview(root, "src/hello.txt");
    assert.equal(preview?.content, "hello wave2");
  } finally {
    fs.rmSync(base, { recursive: true, force: true });
  }
});

test("webParserService blocks IPv4-mapped IPv6 metadata/loopback URLs and rejects unsupported MIME before reading body", async () => {
  const blockedUrls = [
    "http://[::ffff:169.254.169.254]/latest/meta-data/",
    "http://[0:0:0:0:0:ffff:169.254.169.254]/",
    "http://[::ffff:127.0.0.1]:3888/api/bootstrap",
    "http://127.0.0.2:3888/api/bootstrap",
    "http://[fe80::1]/",
    "http://[::]:3888/",
  ];
  for (const url of blockedUrls) {
    assert.throws(
      () => validateWebParseUrl(url, 3888),
      (err: unknown) => err instanceof WebParseError && err.status === 403,
      `Expected 403 WebParseError for ${url}`,
    );
  }

  // Unsupported MIME should cancel body stream immediately without pulling chunks
  const origFetch = globalThis.fetch;
  let pulled = 0;
  let cancelled = false;
  globalThis.fetch = (async () => {
    const stream = new ReadableStream<Uint8Array>(
      {
        pull(controller) {
          pulled += 1;
          controller.enqueue(new Uint8Array(64 * 1024));
        },
        cancel() {
          cancelled = true;
        },
      },
      { highWaterMark: 0 },
    );
    return new Response(stream, {
      status: 200,
      headers: { "content-type": "application/octet-stream" },
    });
  }) as typeof fetch;

  try {
    await assert.rejects(
      () => parseWebPage({ url: "https://example.com/archive.bin", selfPort: 3888 }),
      (err: unknown) => err instanceof WebParseError && err.status === 415,
    );
    assert.equal(cancelled, true);
    assert.equal(pulled, 0);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("SseHub boot-epoch event IDs force snapshot across restarts and replayBuffer evicts LRU over 32 threads", () => {
  const hub = new SseHub();
  const seq = hub.publish("t-1", { type: "stream.delta", payload: { x: 1 } });
  const formatted = hub.formatEventId(seq);
  assert.equal(hub.parseEventId(formatted), seq);
  // Different boot epoch prefix must return -1 to force a fresh snapshot
  assert.equal(hub.parseEventId(`otherboot:${seq}`), -1);
  // Legacy numeric-only ID still parses safely
  assert.equal(hub.parseEventId("42"), 42);

  // Publish 2 events to thread-0, then saturate with 39 newer threads so thread-0 is evicted (cap=32)
  hub.publish("thread-0", { type: "stream.delta", payload: { n: 1 } });
  hub.publish("thread-0", { type: "stream.delta", payload: { n: 2 } });
  for (let i = 1; i <= 39; i += 1) {
    hub.publish(`thread-${i}`, { type: "stream.delta", payload: { n: 1 } });
    hub.publish(`thread-${i}`, { type: "stream.delta", payload: { n: 2 } });
  }
  assert.equal(hub.getEventsSince("thread-0", 1).canReplay, false);
  const recent = hub.getEventsSince("thread-39", 1);
  assert.equal(recent.canReplay, true);
  assert.equal(recent.events.length, 1);
});

test("GET /api/threads/:id/messages computes hasMoreHistory accurately on initial tail requests", async () => {
  const env = makeTestRouter();
  try {
    const thread = env.db.createThread({
      projectId: null,
      title: "Paging Test",
      cwd: env.tmpDir,
      engine: "pi",
    });
    for (let i = 0; i < 5; i += 1) {
      env.db.appendMessage({
        id: `m-page-${i}`,
        threadId: thread.id,
        role: i % 2 === 0 ? "user" : "assistant",
        text: `msg-${i}`,
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date(1_700_000_000_000 + i * 1000).toISOString(),
      });
    }

    const rSmall = await env.app.request(`/api/threads/${thread.id}/messages?limit=2`, {
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    assert.equal(rSmall.status, 200);
    const bSmall = (await rSmall.json()) as {
      messages: unknown[];
      hasMoreHistory: boolean;
      totalMessages: number;
    };
    assert.equal(bSmall.messages.length, 2);
    assert.equal(bSmall.totalMessages, 5);
    assert.equal(bSmall.hasMoreHistory, true);

    const rAll = await env.app.request(`/api/threads/${thread.id}/messages?limit=10`, {
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    const bAll = (await rAll.json()) as {
      messages: unknown[];
      hasMoreHistory: boolean;
      totalMessages: number;
    };
    assert.equal(bAll.messages.length, 5);
    assert.equal(bAll.hasMoreHistory, false);
  } finally {
    env.cleanup();
  }
});

test("MessageQueueService preserves queued message on transient dispatch error and deletes only on success", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave2-queue-"));
  const db = new KeyCodeDatabase(path.join(root, "q.sqlite"));
  let attempts = 0;
  const svc = new MessageQueueService({
    db,
    eventBus: { broadcastAll: () => {}, broadcastThread: () => {} },
    dispatcher: {
      sendMessage: async () => {
        attempts += 1;
        if (attempts === 1) {
          throw new Error("temporary network outage");
        }
        return {
          disposition: "started",
          message: {
            id: "m1",
            threadId: "t1",
            role: "user",
            text: "hello",
            thinking: null,
            toolCalls: [],
            attachments: [],
            usage: null,
            createdAt: new Date().toISOString(),
          },
        };
      },
      abortThread: async () => {},
    },
  });

  try {
    const thread = db.createThread({
      projectId: null,
      title: "Queue Test",
      cwd: root,
      engine: "pi",
    });
    // Mark running while enqueueing so auto-timer doesn't fire prematurely
    db.updateThread(thread.id, { status: "running" });
    svc.enqueue({ threadId: thread.id, text: "do not lose me" });
    assert.equal(svc.list(thread.id).length, 1);

    // First drain fails -> message MUST remain in SQLite
    db.updateThread(thread.id, { status: "idle" });
    await svc.drainNext(thread.id);
    assert.equal(attempts, 1);
    assert.equal(svc.list(thread.id).length, 1);
    assert.equal(svc.list(thread.id)[0]?.text, "do not lose me");

    // Second drain succeeds -> message MUST now be deleted
    await svc.drainNext(thread.id);
    assert.equal(attempts, 2);
    assert.equal(svc.list(thread.id).length, 0);
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("AgyHubSessionManager enforces side-question thread ownership (anti-IDOR) and reaps idle subscriptions", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave2-hub-"));
  const db = new KeyCodeDatabase(path.join(root, "hub.sqlite"));
  let rpcCalls = 0;
  const fakeClient = {
    getCascadeTrajectory: async () => {
      rpcCalls += 1;
      return { trajectory: { steps: [] } };
    },
    sendUserCascadeMessage: async () => {
      rpcCalls += 1;
      return {};
    },
    deleteCascadeTrajectory: async () => {
      rpcCalls += 1;
      return {};
    },
    updateConversationAnnotations: async () => {
      rpcCalls += 1;
      return {};
    },
  };
  const mgr = new AgyHubSessionManager(
    db,
    { broadcastAll: () => {}, broadcastThread: () => {} },
    undefined,
    {
      client: fakeClient as never,
      enableSummarySync: false,
      hubAutoStart: false,
    },
  );

  try {
    const tA = db.createThread({
      projectId: null,
      title: "Thread A",
      cwd: root,
      engine: "agy",
      channelId: "agy-hub",
    });
    const tB = db.createThread({
      projectId: null,
      title: "Thread B",
      cwd: root,
      engine: "agy",
      channelId: "agy-hub",
    });
    db.updateThread(tA.id, { agySessionId: "cascade-A" });
    db.updateThread(tB.id, { agySessionId: "cascade-B" });
    db.upsertHubSideQuestion({
      sideId: "side-belongs-to-B",
      threadId: tB.id,
      parentCascadeId: "cascade-B",
      title: "Secret Side",
    });

    // Accessing Thread B's side-question through Thread A must fail before hitting Hub RPCs
    await assert.rejects(
      () => mgr.getHubSideQuestionDetail(tA.id, "side-belongs-to-B"),
      /不存在或不属于/,
    );
    await assert.rejects(
      () => mgr.sendHubSideQuestionMessage(tA.id, "side-belongs-to-B", "hi"),
      /不存在或不属于/,
    );
    await assert.rejects(
      () => mgr.deleteHubSideQuestion(tA.id, "side-belongs-to-B"),
      /不存在或不属于/,
    );
    assert.equal(rpcCalls, 0);

    // Accessing through owning Thread B succeeds
    const okDetail = await mgr.getHubSideQuestionDetail(tB.id, "side-belongs-to-B");
    assert.equal(okDetail.sideId, "side-belongs-to-B");
    assert.equal(rpcCalls, 1);

    // Idle subscription reaper evicts old idle subscription created via real getOrCreateSubscription
    const internalMgr = mgr as unknown as {
      getOrCreateSubscription: (cascadeId: string, threadId: string) => {
        abortCtrl: AbortController | null;
        lastActivityAt: number;
      };
      subscriptions: Map<string, unknown>;
    };
    const oldSub = internalMgr.getOrCreateSubscription("cascade-old", tA.id);
    const oldAc = new AbortController();
    oldSub.abortCtrl = oldAc;
    oldSub.lastActivityAt = 1_000;
    const reaped = mgr.reapIdleSubscriptions(1_000 + 31 * 60 * 1000, 30 * 60 * 1000);
    assert.equal(reaped, 1);
    assert.equal(oldAc.signal.aborted, true);
    assert.equal(internalMgr.subscriptions.has("cascade-old"), false);
  } finally {
    mgr.shutdown();
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("CliHarnessSessionManager preserves multi-step Claude and Codex stream outputs", () => {
  const makeAcc = (): HarnessTurnAccumulator => ({
    messageId: "m-1",
    startedAt: Date.now(),
    firstTokenAt: null,
    sessionId: null,
    modelId: null,
    text: "",
    thinking: "",
    sawStreamTextDelta: false,
    sawStreamThinkingDelta: false,
    codexTextItems: new Map<string, string>(),
    codexReasoningItems: new Map<string, string>(),
    toolCalls: new Map(),
    toolStartedAt: new Map(),
    todos: null,
    usage: null,
    errorText: null,
  });

  // Claude multi-step: step 1 delta -> tool -> message_start -> step 2 non-delta assistant block & delta
  const cAcc = makeAcc();
  applyClaudeStreamEvent(cAcc, {
    type: "stream_event",
    event: { type: "message_start" },
  });
  applyClaudeStreamEvent(cAcc, {
    type: "stream_event",
    event: { type: "content_block_delta", delta: { type: "text_delta", text: "Step one." } },
  });
  // Step 2 begins with a new message_start -> sawStreamTextDelta resets!
  applyClaudeStreamEvent(cAcc, {
    type: "stream_event",
    event: { type: "message_start" },
  });
  applyClaudeStreamEvent(cAcc, {
    type: "assistant",
    message: { content: [{ type: "text", text: "Step two complete." }] },
  });
  assert.equal(cAcc.text, "Step one.\nStep two complete.");

  // Codex multi-step: distinct agent_message item IDs accumulate instead of overwriting
  const xAcc = makeAcc();
  applyCodexStreamEvent(xAcc, {
    type: "item.updated",
    item: { id: "msg-1", type: "agent_message", text: "Investigating..." },
  });
  applyCodexStreamEvent(xAcc, {
    type: "item.completed",
    item: { id: "msg-2", type: "agent_message", text: "Fixed the bug." },
  });
  assert.equal(xAcc.text, "Investigating...\n\nFixed the bug.");
});

test("TerminalService reaps idle sessions and thread archive/delete closes terminal PTY", async () => {
  const svc = new TerminalService();
  try {
    let killed = false;
    const sessionsMap = (
      svc as unknown as {
        sessions: Map<string, Record<string, unknown>>;
      }
    ).sessions;
    sessionsMap.set("t-idle", {
      sessionId: "s-idle",
      threadId: "t-idle",
      cwd: "/tmp",
      startedAt: new Date(1000).toISOString(),
      cols: 80,
      rows: 24,
      running: true,
      exitCode: null,
      buffer: "",
      seq: 1,
      backend: "native",
      nativePty: {
        kill: () => {
          killed = true;
        },
        close: () => {},
      },
      proc: null,
      pendingChunk: "",
      flushTimer: null,
      lastActivityAt: 1000,
    });
    const reaped = svc.reapIdleSessions(1000 + 46 * 60 * 1000, 45 * 60 * 1000);
    assert.equal(reaped, 1);
    assert.equal(killed, true);
    const snap = svc.getSnapshot("t-idle");
    assert.equal(snap.running, false);
    assert.equal(snap.sessionId, "");
  } finally {
    svc.disposeAll();
  }

  // Thread archive & delete routes must close associated terminal PTY
  const closedThreads: string[] = [];
  const env = makeTestRouter({ terminalCloseCalls: closedThreads });
  try {
    const t1 = env.db.createThread({
      projectId: null,
      title: "Archive PTY",
      cwd: env.tmpDir,
      engine: "pi",
    });
    const rArch = await env.app.request(`/api/threads/${t1.id}`, {
      method: "PATCH",
      headers: {
        Authorization: `Bearer ${env.adminToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ archived: true }),
    });
    assert.equal(rArch.status, 200);
    assert.ok(closedThreads.includes(t1.id));

    closedThreads.length = 0;
    const rDel = await env.app.request(`/api/threads/${t1.id}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${env.adminToken}` },
    });
    assert.equal(rDel.status, 200);
    assert.ok(closedThreads.includes(t1.id));
  } finally {
    env.cleanup();
  }
});

test("HubConnectClient.checkHealth invalidates cached endpoint on network failure", async () => {
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async () => {
    throw new TypeError("fetch failed");
  }) as typeof fetch;

  const client = new HubConnectClient({ autoStart: false });
  const internal = client as unknown as {
    endpoint: { baseUrl: string; csrfToken: string } | null;
    getEndpoint: () => Promise<{ baseUrl: string; csrfToken: string }>;
  };
  internal.endpoint = { baseUrl: "http://127.0.0.1:4400", csrfToken: "c" };
  internal.getEndpoint = async () => internal.endpoint!;

  try {
    const ok = await client.checkHealth();
    assert.equal(ok, false);
    assert.equal(internal.endpoint, null);
  } finally {
    globalThis.fetch = origFetch;
  }
});
