import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { sha256 } from "./auth.ts";
import { ChannelRegistry } from "./channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "./channels/PiModelProviders.ts";
import type { DaemonConfig } from "./config.ts";
import { KeyCodeDatabase } from "./db.ts";
import {
  MAX_ATTACHMENT_BYTES,
  listWorkspaceDirectory,
  readWorkspaceFilePreview,
  resolveInsideRoot,
  saveUploadedAttachment,
  searchWorkspaceContent,
} from "./files/FileService.ts";
import { createWorktree } from "./git/GitService.ts";
import { BLOCKED_PROXY_PORTS, PreviewTokenStore, proxyLoopbackRequest } from "./preview/previewService.ts";
import { createApiRouter } from "./routes.ts";
import { SseHub } from "./sse.ts";
import { createDirectoryLinkSync } from "./platform.ts";
import { canCreateFileSymlink } from "./testUtils.ts";
import { WsHub } from "./ws.ts";

function makeTempConfig(root: string): DaemonConfig {
  return {
    port: 3888,
    host: "127.0.0.1",
    dataDir: root,
    dbPath: path.join(root, "sec.sqlite"),
    sessionsDir: path.join(root, "sessions"),
    uploadsDir: path.join(root, "uploads"),
    worktreesDir: path.join(root, "worktrees"),
    piBin: "pi",
    agyBin: "agy",
    agyAccountsDir: path.join(root, "agy-accounts"),
    agyDisabledAccountsDir: path.join(root, "disabled-agy"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 90_000,
  };
}

test("FileService 拦截工作区软链接逃逸（Symlink Escape）、超限附件与超长正则", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sec-fs-"));
  const workspace = path.join(root, "workspace");
  const outsideDir = path.join(root, "outside");
  const uploadsDir = path.join(root, "uploads");
  fs.mkdirSync(workspace, { recursive: true });
  fs.mkdirSync(outsideDir, { recursive: true });
  fs.mkdirSync(uploadsDir, { recursive: true });

  const secretFile = path.join(outsideDir, "secret.txt");
  fs.writeFileSync(secretFile, "TOP_SECRET_DATA");
  fs.writeFileSync(path.join(workspace, "ok.txt"), "hello workspace");
  const useFileSymlink = canCreateFileSymlink();
  const escapeRel = useFileSymlink ? "escape.txt" : "escape-dir/secret.txt";
  const escapeEntryName = useFileSymlink ? "escape.txt" : "escape-dir";
  if (useFileSymlink) {
    fs.symlinkSync(secretFile, path.join(workspace, "escape.txt"));
  } else {
    createDirectoryLinkSync(outsideDir, path.join(workspace, "escape-dir"));
  }

  try {
    // 软链接/Junction 指向工作区外必须被拒绝
    assert.equal(resolveInsideRoot(workspace, escapeRel), null);
    assert.equal(readWorkspaceFilePreview(workspace, escapeRel), null);

    // 正常文件可读且列表自动过滤逃逸链接
    assert.equal(readWorkspaceFilePreview(workspace, "ok.txt")?.content, "hello workspace");
    const entries = listWorkspaceDirectory(workspace);
    assert.ok(entries?.some((e) => e.name === "ok.txt"));
    assert.ok(!entries?.some((e) => e.name === escapeEntryName));

    // 超出 16MB 上限的附件在服务端被直接拒绝
    const oversizedB64 = "A".repeat(Math.ceil((MAX_ATTACHMENT_BYTES * 4) / 3) + 64);
    assert.throws(
      () =>
        saveUploadedAttachment({
          uploadsDir,
          name: "huge.bin",
          mimeType: "application/octet-stream",
          dataBase64: oversizedB64,
        }),
      /上限/,
    );

    // 超长正则在纯 Node 回退中被直接拒绝
    const longReRes = await searchWorkspaceContent(workspace, "a".repeat(250), {
      regex: true,
      forceNodeFallback: true,
    });
    assert.equal(longReRes.matches.length, 0);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("PreviewTokenStore 与 proxyLoopbackRequest 强制拦截敏感端口且预览令牌不可越权访问主 API", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sec-preview-"));
  const cfg = makeTempConfig(root);
  fs.mkdirSync(cfg.uploadsDir, { recursive: true });
  const db = new KeyCodeDatabase(cfg.dbPath);
  const deviceToken = "kc_main_device_secret_token_for_test";
  db.registerDevice("dev-1", "TestPhone", sha256(deviceToken));
  const channels = new ChannelRegistry(cfg, db);
  const app = createApiRouter({
    config: cfg,
    db,
    pi: {} as never,
    engines: {} as never,
    channels,
    providers: new PiModelProviderStore(),
    wsHub: new WsHub(),
    sseHub: new SseHub(),
    environmentId: "env-sec-test",
  });

  try {
    // 1. 敏感端口黑名单（Clash 7890 / Redis 6379 / Postgres 5432 / Docker 2375）直接返回 403
    for (const blockedPort of [2375, 5432, 6379, 7890, 9090]) {
      assert.equal(BLOCKED_PROXY_PORTS.has(blockedPort), true);
      const res = await proxyLoopbackRequest(new Request("http://127.0.0.1/"), blockedPort, "/", {
        selfPort: 3888,
      });
      assert.equal(res.status, 403);
    }

    // 2. PreviewTokenStore TTL 过期校验
    const store = new PreviewTokenStore({ ttlMs: 100 });
    const issued = store.mint(1000);
    assert.equal(store.verify(issued.token, 1050), true);
    assert.equal(store.verify(issued.token, 1200), false);
    assert.equal(store.verify(deviceToken, 1050), false);

    // 3. 签发短期受限预览令牌，验证不能越权调用主 API（如 /api/projects）
    const sessRes = await app.request("/api/preview/session", {
      method: "POST",
      headers: { authorization: `Bearer ${deviceToken}` },
    });
    assert.equal(sessRes.status, 200);
    const { previewToken } = (await sessRes.json()) as { previewToken: string };
    assert.ok(previewToken.startsWith("pv_"));

    const privRes = await app.request("/api/projects", {
      headers: { authorization: `Bearer ${previewToken}` },
    });
    assert.equal(privRes.status, 401);

    // 4. GET /api/preview/proxy/:port?token=... 立刻 302 剥离 URL 里的主令牌并下发 SameSite=Lax HttpOnly 受限 Cookie
    const redirRes = await app.request(`/api/preview/proxy/3100/?token=${encodeURIComponent(deviceToken)}`);
    assert.equal(redirRes.status, 302);
    assert.equal(redirRes.headers.get("location"), "/api/preview/proxy/3100/");
    const setCookie = redirRes.headers.get("set-cookie") ?? "";
    assert.ok(setCookie.includes("apsis_preview_token=pv_"));
    assert.ok(!setCookie.includes(deviceToken));
    assert.ok(setCookie.includes("HttpOnly"));
    assert.ok(setCookie.includes("SameSite=Lax"));

    // 5. 未鉴权 /health 不暴露 hostname 与内网/Tailscale urls
    const healthUnauth = await app.request("/health");
    const hJson = (await healthUnauth.json()) as { hostname: string; urls: string[] };
    assert.equal(hJson.hostname, "");
    assert.deepEqual(hJson.urls, []);

    const healthAuthed = await app.request("/health", {
      headers: { authorization: `Bearer ${deviceToken}` },
    });
    const hAuthedJson = (await healthAuthed.json()) as { hostname: string; urls: string[] };
    assert.ok(hAuthedJson.hostname.length > 0);
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("配对限流忽略伪造的 X-Forwarded-For 头，且 Git baseRef 拦截 - 开头参数注入", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sec-rate-"));
  const cfg = makeTempConfig(root);
  const db = new KeyCodeDatabase(cfg.dbPath);
  const channels = new ChannelRegistry(cfg, db);
  const app = createApiRouter({
    config: cfg,
    db,
    pi: {} as never,
    engines: {} as never,
    channels,
    providers: new PiModelProviderStore(),
    wsHub: new WsHub(),
    sseHub: new SseHub(),
    environmentId: "env-rate-test",
  });

  try {
    // 即使每次更换伪造 X-Forwarded-For，第 7 次仍必须触发 429 限流
    for (let i = 1; i <= 6; i += 1) {
      const r = await app.request("/api/pair/exchange", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          "x-forwarded-for": `203.0.113.${i}`,
        },
        body: JSON.stringify({ code: "INVALIDCODE0" }),
      });
      assert.equal(r.status, 401);
    }
    const blocked = await app.request("/api/pair/exchange", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-forwarded-for": "203.0.113.99",
      },
      body: JSON.stringify({ code: "INVALIDCODE0" }),
    });
    assert.equal(blocked.status, 429);

    // Git createWorktree 拦截以 - 开头的 baseRef
    const wtRes = await createWorktree({
      repoCwd: root,
      worktreesBaseDir: cfg.worktreesDir,
      threadId: "t12345678",
      branchName: "feat-safe",
      baseRef: "--exec=id",
    });
    assert.equal(wtRes.ok, false);
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("GET /api/attachments/:id 支持读取 Hub 历史消息附件并阻止目录越界", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sec-hub-att-"));
  const cfg = makeTempConfig(root);
  fs.mkdirSync(cfg.uploadsDir, { recursive: true });
  const fakeBrainDir = path.join(root, "fake-brain");
  const mediaDir = path.join(fakeBrainDir, "conv-123", ".user_uploaded");
  fs.mkdirSync(mediaDir, { recursive: true });
  const pngBytes = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
  const validMediaPath = path.join(mediaDir, "uploaded_media_1.png");
  fs.writeFileSync(validMediaPath, pngBytes);

  const outsideSecret = path.join(root, "outside-secret.txt");
  fs.writeFileSync(outsideSecret, "DO_NOT_LEAK");

  const prevBrainEnv = process.env.APSIS_HUB_BRAIN_DIR;
  process.env.APSIS_HUB_BRAIN_DIR = fakeBrainDir;

  const db = new KeyCodeDatabase(cfg.dbPath);
  const deviceToken = "kc_hub_att_test_token_0123456789abcdef";
  db.registerDevice("dev-hub-att", "Test Web", sha256(deviceToken));
  db.createThread({
    id: "thread-hub-1",
    projectId: null,
    title: "Hub Media Thread",
    cwd: root,
    engine: "agy",
    channelId: "agy-hub",
  });
  db.appendMessage({
    id: "msg-hub-1",
    threadId: "thread-hub-1",
    role: "user",
    text: "看图",
    thinking: null,
    toolCalls: [],
    attachments: [
      {
        id: "hub-att-0-uploaded_media_1.png",
        name: "uploaded_media_1.png",
        mimeType: "image/png",
        sizeBytes: 0,
        path: validMediaPath,
      },
      {
        id: "hub-att-1-escape.txt",
        name: "escape.txt",
        mimeType: "text/plain",
        sizeBytes: 0,
        path: outsideSecret,
      },
    ],
    usage: null,
    createdAt: new Date().toISOString(),
  });

  const channels = new ChannelRegistry(cfg, db);
  const app = createApiRouter({
    config: cfg,
    db,
    pi: {} as never,
    engines: {} as never,
    channels,
    providers: new PiModelProviderStore(),
    wsHub: new WsHub(),
    sseHub: new SseHub(),
    environmentId: "env-hub-att-test",
  });

  try {
    const okRes = await app.request(
      "/api/attachments/hub-att-0-uploaded_media_1.png?threadId=thread-hub-1",
      { headers: { authorization: `Bearer ${deviceToken}` } },
    );
    assert.equal(okRes.status, 200);
    assert.equal(okRes.headers.get("content-type"), "image/png");
    const gotBuf = Buffer.from(await okRes.arrayBuffer());
    assert.deepEqual(gotBuf, pngBytes);

    // 不带 threadId 也必须兼容旧客户端（如 Android）
    const okNoThread = await app.request("/api/attachments/hub-att-0-uploaded_media_1.png", {
      headers: { authorization: `Bearer ${deviceToken}` },
    });
    assert.equal(okNoThread.status, 200);

    // 越界路径必须被 403 拦截
    const blockedRes = await app.request("/api/attachments/hub-att-1-escape.txt", {
      headers: { authorization: `Bearer ${deviceToken}` },
    });
    assert.equal(blockedRes.status, 403);
  } finally {
    if (prevBrainEnv === undefined) {
      delete process.env.APSIS_HUB_BRAIN_DIR;
    } else {
      process.env.APSIS_HUB_BRAIN_DIR = prevBrainEnv;
    }
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
