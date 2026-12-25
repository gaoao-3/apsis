import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import { ChannelRegistry } from "./ChannelRegistry.ts";
import { PiModelProviderStore, maskApiKey } from "./PiModelProviders.ts";

function makeConfig(tmpDir: string): DaemonConfig {
  return {
    dataDir: tmpDir,
    dbPath: ":memory:",
    sessionsDir: path.join(tmpDir, "sessions"),
    worktreesDir: path.join(tmpDir, "worktrees"),
    uploadsDir: path.join(tmpDir, "uploads"),
    host: "127.0.0.1",
    port: 3888,
    piBin: process.execPath,
    agyBin: "/nonexistent/agy-bin-for-test",
    agyAccountsDir: path.join(tmpDir, "agy-accounts"),
    agyDisabledAccountsDir: path.join(tmpDir, "agy-accounts-disabled"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 120_000,
  };
}

function makeTempDir(prefix: string): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

test("ChannelRegistry 首次启动自动注入内置 pi / agy / claude / codex 渠道，默认渠道为 pi", () => {
  const tmpDir = makeTempDir("kc-ch-");
  try {
    const db = new KeyCodeDatabase(":memory:");
    const registry = new ChannelRegistry(makeConfig(tmpDir), db);

    const channels = registry.listChannels();
    assert.equal(channels.length, 5);
    assert.deepEqual(
      channels.map((c) => c.id),
      ["pi", "agy", "claude", "codex", "agy-hub"],
    );
    assert.equal(channels[0]?.isBuiltin, true);
    assert.equal(channels[0]?.isDefault, true);
    assert.equal(channels[1]?.isBuiltin, true);
    assert.equal(channels[1]?.isDefault, false);
    assert.equal(channels[2]?.isBuiltin, true);
    assert.equal(channels[3]?.isBuiltin, true);
    assert.equal(channels[4]?.config.transport, "hub");
    const updatedHub = registry.updateChannel("agy-hub", { config: { transport: "hub", defaultMode: "default" } });
    assert.equal(updatedHub.config.transport, "hub");

    assert.equal(registry.getDefaultChannel().id, "pi");
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("ChannelRegistry 支持创建、设默认、停用校验与删除保护", () => {
  const tmpDir = makeTempDir("kc-ch-crud-");
  try {
    const db = new KeyCodeDatabase(":memory:");
    const registry = new ChannelRegistry(makeConfig(tmpDir), db);

    const created = registry.createChannel({
      driver: "pi",
      name: "本地镜像 Pi",
      description: "测试用自定义配置",
      config: {
        binPath: "/usr/local/bin/pi-custom",
        extraArgs: ["--no-extensions", "  "],
        env: { PI_CODING_AGENT_DIR: "/tmp/custom-pi" },
      },
    });
    assert.equal(created.isBuiltin, false);
    assert.equal(created.driver, "pi");
    assert.deepEqual(created.config.extraArgs, ["--no-extensions"]);
    assert.deepEqual(created.config.env, { PI_CODING_AGENT_DIR: "/tmp/custom-pi" });

    const runtime = registry.resolveRuntime(created);
    assert.equal(runtime.binPath, "/usr/local/bin/pi-custom");
    assert.deepEqual(runtime.extraArgs, ["--no-extensions"]);
    assert.deepEqual(runtime.env, { PI_CODING_AGENT_DIR: "/tmp/custom-pi" });

    // 切换默认渠道会原子清除原默认标记
    const newDefault = registry.setDefaultChannel(created.id);
    assert.equal(newDefault.isDefault, true);
    assert.equal(registry.getChannel("pi")?.isDefault, false);
    assert.equal(registry.getDefaultChannel().id, created.id);

    // 内置渠道不允许删除
    assert.throws(() => registry.deleteChannel("pi"), /内置渠道不可删除/);

    // 停用全部渠道时拒绝最后一个
    registry.updateChannel("pi", { enabled: false });
    registry.updateChannel("agy", { enabled: false });
    registry.updateChannel("claude", { enabled: false });
    registry.updateChannel("codex", { enabled: false });
    registry.updateChannel("agy-hub", { enabled: false });
    assert.throws(() => registry.updateChannel(created.id, { enabled: false }), /至少需要保留一个启用的渠道/);

    // 重新启用 pi 后删除自定义渠道，默认会自动回落
    registry.updateChannel("pi", { enabled: true });
    registry.deleteChannel(created.id);
    assert.equal(registry.getChannel(created.id), null);
    assert.equal(registry.getDefaultChannel().id, "pi");
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("ChannelRegistry probeChannel / probeDraft 能检测可用二进制与 ENOENT 缺失二进制", async () => {
  const tmpDir = makeTempDir("kc-ch-probe-");
  try {
    const db = new KeyCodeDatabase(":memory:");
    const registry = new ChannelRegistry(makeConfig(tmpDir), db);

    // piBin 在 makeConfig 里指向 process.execPath (node)，支持 --version
    const piProbe = await registry.probeChannel("pi");
    assert.equal(piProbe.probe.available, true);
    assert.ok(piProbe.probe.version?.startsWith("v"));
    assert.equal(piProbe.channel.lastProbe?.available, true);

    // agyBin 指向不存在的路径，应返回 available=false 和清晰错误信息
    const agyProbe = await registry.probeChannel("agy");
    assert.equal(agyProbe.probe.available, false);
    assert.match(agyProbe.probe.error ?? "", /找不到可执行文件/);

    const draftOk = await registry.probeDraft("pi", { binPath: process.execPath });
    assert.equal(draftOk.available, true);

    // 绑定托管运行时后，probeDraft("agy", {}) 应使用托管 executablePath 探测而非失效的 agyBin
    registry.setAntigravityRuntimeProvider(() => ({
      getStatus: () => ({
        installed: true,
        executablePath: process.execPath,
      }),
    }) as never);
    const agyDraft = await registry.probeDraft("agy", {});
    assert.equal(agyDraft.available, true);

    assert.equal(registry.getChannel("agy")?.capabilities.permissions, true);
    assert.equal(registry.getChannel("claude")?.capabilities.permissions, false);
    assert.equal(registry.getChannel("codex")?.capabilities.permissions, false);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("KeyCodeDatabase 删除渠道后将关联会话的 channel_id 回退到对应引擎", () => {
  const tmpDir = makeTempDir("kc-ch-db-");
  try {
    const db = new KeyCodeDatabase(":memory:");
    const registry = new ChannelRegistry(makeConfig(tmpDir), db);
    const custom = registry.createChannel({ driver: "agy", name: "备用 AGY" });

    const thread = db.createThread({
      projectId: null,
      title: "渠道会话",
      cwd: tmpDir,
      engine: "agy",
      channelId: custom.id,
    });
    assert.equal(thread.channelId, custom.id);

    registry.deleteChannel(custom.id);
    const reloaded = db.getThreadSummary(thread.id);
    assert.equal(reloaded?.channelId, "agy");
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("PiModelProviderStore 支持增删改、Key 掩码保留及本地 mock 接口测活", async () => {
  const tmpDir = makeTempDir("kc-pi-prov-");
  const server = http.createServer((req, res) => {
    if (req.url === "/v1/models" && req.headers.authorization === "Bearer sk-test-1234567890") {
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(
        JSON.stringify({
          data: [
            { id: "deepseek-chat", context_length: 64000 },
            { id: "deepseek-reasoner", max_tokens: 8192 },
          ],
        }),
      );
      return;
    }
    if (req.url === "/anthropic/v1/models" && req.headers["x-api-key"] === "ak-anthro-987654321") {
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(
        JSON.stringify({
          data: [{ id: "claude-sonnet-4-5", display_name: "Claude Sonnet 4.5" }],
        }),
      );
      return;
    }
    res.writeHead(401, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ error: "unauthorized" }));
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const addr = server.address();
  const port = typeof addr === "object" && addr ? addr.port : 0;

  try {
    const store = new PiModelProviderStore(tmpDir);
    assert.equal(maskApiKey("sk-1234567890abcd"), "sk-1••••abcd");
    assert.equal(maskApiKey("$MY_API_KEY"), "$MY_API_KEY");

    const saved = store.upsertProvider({
      id: "custom-openai",
      api: "openai-completions",
      baseUrl: `http://127.0.0.1:${port}/v1`,
      apiKey: "sk-test-1234567890",
      models: [{ id: "deepseek-chat", name: "DeepSeek Chat", contextWindow: 64000 }],
    });
    assert.equal(saved.hasApiKey, true);
    assert.equal(saved.authStatus, "api_key");
    assert.equal(saved.apiKeyPreview, "sk-t••••7890");

    // 不传 apiKey 更新其他字段时应保留既有 apiKey
    const updated = store.upsertProvider({
      id: "custom-openai",
      api: "openai-completions",
      baseUrl: `http://127.0.0.1:${port}/v1`,
      models: [{ id: "deepseek-chat" }, { id: "deepseek-reasoner" }],
    });
    assert.equal(updated.hasApiKey, true);
    assert.equal(updated.models.length, 2);

    // 测活已保存的 provider（不重传 apiKey 也应复用已存密钥）
    const okTest = await store.testProvider({ id: "custom-openai" });
    assert.equal(okTest.ok, true);
    assert.equal(okTest.statusCode, 200);
    assert.deepEqual(
      okTest.discoveredModels.map((m) => m.id),
      ["deepseek-chat", "deepseek-reasoner"],
    );

    // 测活 Anthropic 风格接口（x-api-key）
    const anthroTest = await store.testProvider({
      api: "anthropic-messages",
      baseUrl: `http://127.0.0.1:${port}/anthropic`,
      apiKey: "ak-anthro-987654321",
    });
    assert.equal(anthroTest.ok, true);
    assert.equal(anthroTest.discoveredModels[0]?.id, "claude-sonnet-4-5");
    assert.equal(anthroTest.discoveredModels[0]?.name, "Claude Sonnet 4.5");

    // 传错误 key 应返回 401 失败
    const badTest = await store.testProvider({ id: "custom-openai", apiKey: "wrong-key" });
    assert.equal(badTest.ok, false);
    assert.equal(badTest.statusCode, 401);

    // 传空字符串清空 apiKey
    const cleared = store.upsertProvider({
      id: "custom-openai",
      api: "openai-completions",
      baseUrl: `http://127.0.0.1:${port}/v1`,
      apiKey: "",
    });
    assert.equal(cleared.hasApiKey, false);
    assert.equal(cleared.authStatus, "missing");

    assert.equal(store.deleteProvider("custom-openai"), true);
    assert.equal(store.listProviders().length, 0);
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
