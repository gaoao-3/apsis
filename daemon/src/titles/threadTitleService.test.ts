import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "../channels/PiModelProviders.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type { ModelDescriptor } from "../types.ts";
import {
  type AgyTitleRunner,
  type CliTitleRunner,
  deriveSmartThreadTitle,
  isPlaceholderThreadTitle,
  pickRecommendedAutoModel,
  type PiRpcTitleRunner,
  sanitizeGeneratedThreadTitle,
  ThreadTitleService,
} from "./ThreadTitleService.ts";

function makeTempEnv(opts: {
  readonly fetchFn?: typeof fetch;
  readonly piModels?: readonly ModelDescriptor[];
  readonly agyModels?: readonly { readonly modelId: string; readonly name: string }[];
  readonly withHarness?: boolean;
  readonly withChannels?: boolean;
  readonly cliRunner?: CliTitleRunner;
  readonly agyRunner?: AgyTitleRunner;
  readonly piRpcRunner?: PiRpcTitleRunner;
  readonly refreshAgyModels?: (
    force?: boolean,
  ) => Promise<readonly { readonly modelId: string; readonly name: string }[]>;
  readonly refreshPiCatalog?: (force?: boolean) => Promise<void>;
} = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-title-test-"));
  const dbPath = path.join(dir, "db.sqlite");
  const agentDir = path.join(dir, "pi-agent");
  fs.mkdirSync(agentDir, { recursive: true });
  const db = new KeyCodeDatabase(dbPath);
  const providers = new PiModelProviderStore(agentDir);
  const channels = opts.withChannels
    ? new ChannelRegistry(
        { piBin: "pi", agyBin: "agy", claudeBin: "claude", codexBin: "codex" } as DaemonConfig,
        db,
      )
    : undefined;
  const events: Array<{ scope: "all" | "thread"; threadId?: string; event: { type: string } }> = [];
  const bus: DaemonEventBus = {
    broadcastAll: (event) => events.push({ scope: "all", event }),
    broadcastThread: (threadId, event) => events.push({ scope: "thread", threadId, event }),
  };

  const service = new ThreadTitleService({
    db,
    providers,
    channels,
    getPiCatalog: () => ({ models: opts.piModels ?? [] }),
    listHarnessModels: () =>
      opts.withHarness
        ? {
            claude: [{ modelId: "claude-haiku-4-5", name: "Claude Haiku 4.5" }],
            codex: [{ modelId: "o4-mini", name: "o4-mini" }],
          }
        : { claude: [], codex: [] },
    getAgyModels: opts.agyModels ? () => opts.agyModels! : undefined,
    refreshAgyModels: opts.refreshAgyModels,
    refreshPiCatalog: opts.refreshPiCatalog,
    bus,
    fetchFn: opts.fetchFn,
    cliRunner: opts.cliRunner,
    agyRunner: opts.agyRunner,
    piRpcRunner: opts.piRpcRunner,
  });

  const cleanup = () => {
    try {
      (db as unknown as { sqlite: { close(): void } }).sqlite.close();
    } catch {
      // ignore
    }
    try {
      fs.rmSync(dir, { recursive: true, force: true });
    } catch {
      // ignore Windows lock edge case
    }
  };

  return { dir, db, providers, channels, service, events, cleanup };
}

test("isPlaceholderThreadTitle 准确识别各类占位标题", () => {
  assert.equal(isPlaceholderThreadTitle(""), true);
  assert.equal(isPlaceholderThreadTitle("  新会话 "), true);
  assert.equal(isPlaceholderThreadTitle("未命名会话"), true);
  assert.equal(isPlaceholderThreadTitle("新对话"), true);
  assert.equal(isPlaceholderThreadTitle("New Chat"), true);
  assert.equal(isPlaceholderThreadTitle("untitled"), true);
  assert.equal(isPlaceholderThreadTitle("修复 Worktree 合并冲突"), false);
});

test("deriveSmartThreadTitle 智能提取首句意图、简化路径与代码兜底", () => {
  assert.equal(
    deriveSmartThreadTitle("请你帮我优化一下顶栏标题命名逻辑。顺便把侧边栏角标也改了"),
    "优化一下顶栏标题命名逻辑",
  );
  assert.equal(
    deriveSmartThreadTitle("/plan Review @android/app/src/ChatScreen.kt layout"),
    "Review ChatScreen.kt",
  );
  assert.equal(
    deriveSmartThreadTitle("/plan Fix @src/Bar.kt layout"),
    "Fix Bar.kt layout",
  );
  assert.equal(
    deriveSmartThreadTitle("Can you please fix the authentication token refresh bug on Android? Also add tests."),
    "fix the authentication",
  );
  assert.equal(
    deriveSmartThreadTitle("```ts\nconsole.log('hi');\n```"),
    "ts 代码片段",
  );
  assert.equal(
    deriveSmartThreadTitle("   ", [{ name: "screenshot.png", kind: "image" }]),
    "查看图片",
  );
  assert.equal(
    deriveSmartThreadTitle("", [{ name: "crash-report.txt", kind: "file" }]),
    "查看 crash-report.txt",
  );
});

test("sanitizeGeneratedThreadTitle 清除思考过程、引号与多余标点", () => {
  assert.equal(
    sanitizeGeneratedThreadTitle("<think>先分析一下对话</think>\n标题：「修复 Android Worktree 合并」\n补充说明"),
    "修复 Android Worktree 合并",
  );
  assert.equal(sanitizeGeneratedThreadTitle("  \"Optimize top bar layout.\" "), "Optimize top bar layout");
  assert.equal(sanitizeGeneratedThreadTitle("A"), null);
});

test("pickRecommendedAutoModel 优先轻量 HTTP 模型", () => {
  const best = pickRecommendedAutoModel([
    { provider: "claude-cli", modelId: "claude-sonnet-4-6", name: "Sonnet", source: "claude-cli" },
    { provider: "custom", modelId: "claude-opus-4-6", name: "Opus", source: "pi-provider" },
    { provider: "custom", modelId: "gemini-2.5-flash", name: "Flash", source: "pi-provider" },
  ]);
  assert.equal(best?.modelId, "gemini-2.5-flash");
});

test("ThreadTitleService 支持设置持久化与 4 种模型协议总结", async () => {
  const calls: Array<{ url: string; headers: Record<string, string>; body: Record<string, unknown> }> = [];
  const mockFetch = (async (input: string | URL | Request, init?: RequestInit) => {
    const url = typeof input === "string" ? input : input.toString();
    const headers = (init?.headers ?? {}) as Record<string, string>;
    const body = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
    calls.push({ url, headers, body });

    if (url.endsWith("/chat/completions")) {
      return new Response(
        JSON.stringify({ choices: [{ message: { content: "「排查 OpenAI 接口超时」" } }] }),
        { status: 200 },
      );
    }
    if (url.endsWith("/responses")) {
      return new Response(JSON.stringify({ output_text: "重构 Responses 客户端" }), { status: 200 });
    }
    if (url.endsWith("/messages")) {
      return new Response(
        JSON.stringify({ content: [{ type: "text", text: "标题：修复 Claude 流式断连" }] }),
        { status: 200 },
      );
    }
    return new Response(
      JSON.stringify({ candidates: [{ content: { parts: [{ text: "优化 Gemini 缓存配置" }] } }] }),
      { status: 200 },
    );
  }) as typeof fetch;

  const { db, providers, service, cleanup } = makeTempEnv({ fetchFn: mockFetch, withHarness: true });
  try {
    assert.deepEqual(service.getSettings(), {
      mode: "smart",
      channelId: null,
      provider: null,
      modelId: null,
      customPrompt: null,
    });

    providers.upsertProvider({
      id: "oai",
      api: "openai-completions",
      baseUrl: "https://oai.local/v1",
      apiKey: "sk-oai",
      models: [{ id: "gpt-4o-mini", name: "GPT-4o mini" }],
    });
    providers.upsertProvider({
      id: "resp",
      api: "openai-responses",
      baseUrl: "https://resp.local/v1",
      apiKey: "sk-resp",
      models: [{ id: "o4-mini", name: "o4 mini" }],
    });
    providers.upsertProvider({
      id: "ant",
      api: "anthropic-messages",
      baseUrl: "https://ant.local",
      apiKey: "sk-ant",
      models: [{ id: "claude-haiku-4-5", name: "Haiku 4.5" }],
    });
    providers.upsertProvider({
      id: "gem",
      api: "google-generative-ai",
      baseUrl: "https://gem.local/v1beta",
      apiKey: "sk-gem",
      models: [{ id: "gemini-2.5-flash", name: "Gemini Flash" }],
    });

    const candidates = service.listCandidateModels();
    assert.equal(candidates.length, 6);
    assert.equal(candidates.find((c) => c.modelId === "gpt-4o-mini")?.recommended, true);

    const updated = service.updateSettings({
      mode: "model",
      provider: "oai",
      modelId: "gpt-4o-mini",
      customPrompt: "动词开头",
    });
    assert.equal(updated.mode, "model");
    assert.equal(updated.customPrompt, "动词开头");

    const thread = db.createThread({ projectId: null, title: "新会话", cwd: os.tmpdir() });
    db.appendMessage({
      id: "m1",
      threadId: thread.id,
      role: "user",
      text: "帮我排查生产环境接口偶尔超时的日志",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });

    const r1 = await service.summarizeThread(thread.id);
    assert.equal(r1.source, "model");
    assert.equal(r1.title, "排查 OpenAI 接口超时");
    assert.equal(r1.modelUsed, "oai/gpt-4o-mini");
    assert.equal(db.getThreadSummary(thread.id)?.title, "排查 OpenAI 接口超时");

    const r2 = await service.summarizeThread(thread.id, {
      provider: "resp",
      modelId: "o4-mini",
      dryRun: true,
    });
    assert.equal(r2.title, "重构 Responses 客户端");
    assert.equal(db.getThreadSummary(thread.id)?.title, "排查 OpenAI 接口超时");

    const r3 = await service.summarizeThread(thread.id, {
      provider: "ant",
      modelId: "claude-haiku-4-5",
      dryRun: true,
    });
    assert.equal(r3.title, "修复 Claude 流式断连");

    const r4 = await service.summarizeThread(thread.id, {
      provider: "gem",
      modelId: "gemini-2.5-flash",
      dryRun: true,
    });
    assert.equal(r4.title, "优化 Gemini 缓存配置");

    assert.equal(calls.length, 4);
    assert.equal(calls[2]!.headers["x-api-key"], "sk-ant");
    assert.match(calls[3]!.url, /key=sk-gem/);
  } finally {
    cleanup();
  }
});

test("onFirstUserMessage 覆盖 smart / manual / model 与并发重命名保护", async () => {
  let resolveFetch!: (val: Response) => void;
  const pendingFetch = new Promise<Response>((res) => {
    resolveFetch = res;
  });
  const mockFetch = (async () => pendingFetch) as unknown as typeof fetch;

  const { db, providers, service, cleanup } = makeTempEnv({ fetchFn: mockFetch });
  try {
    // 1. manual 模式不自动改名
    service.updateSettings({ mode: "manual" });
    const tManual = db.createThread({ projectId: null, title: "新会话", cwd: os.tmpdir() });
    db.appendMessage({
      id: "m-manual",
      threadId: tManual.id,
      role: "user",
      text: "请帮我写个单元测试",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });
    service.onFirstUserMessage({ threadId: tManual.id, text: "请帮我写个单元测试", wasPlaceholder: true });
    assert.equal(db.getThreadSummary(tManual.id)?.title, "新会话");

    // 2. model 模式：先写智能首句，期间若用户手动改名，模型返回后不得覆盖
    providers.upsertProvider({
      id: "p1",
      api: "openai-completions",
      baseUrl: "https://llm.local/v1",
      apiKey: "sk-1",
      models: [{ id: "mini-model", name: "Mini" }],
    });
    service.updateSettings({ mode: "model", provider: "p1", modelId: "mini-model" });
    const tRace = db.createThread({ projectId: null, title: "新会话", cwd: os.tmpdir() });
    db.appendMessage({
      id: "m-race",
      threadId: tRace.id,
      role: "user",
      text: "帮我检查支付回调幂等性问题",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });
    service.onFirstUserMessage({
      threadId: tRace.id,
      text: "帮我检查支付回调幂等性问题",
      wasPlaceholder: true,
    });
    assert.equal(db.getThreadSummary(tRace.id)?.title, "检查支付回调幂等性问题");

    // 模拟用户立即手动重命名
    db.updateThread(tRace.id, { title: "支付幂等排查专项" });
    resolveFetch(
      new Response(
        JSON.stringify({ choices: [{ message: { content: "AI 生成的标题不应覆盖" } }] }),
        { status: 200 },
      ),
    );
    await service.flushBackgroundTasks();
    assert.equal(db.getThreadSummary(tRace.id)?.title, "支付幂等排查专项");
  } finally {
    cleanup();
  }
});

test("无可用模型时手动触发 summarizeThread 优雅回退到智能首句提炼", async () => {
  const { db, service, cleanup } = makeTempEnv();
  try {
    const t = db.createThread({ projectId: null, title: "新会话", cwd: os.tmpdir() });
    db.appendMessage({
      id: "m1",
      threadId: t.id,
      role: "user",
      text: "帮我重构数据库迁移脚本",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });
    const res = await service.summarizeThread(t.id);
    assert.equal(res.source, "smart");
    assert.equal(res.title, "重构数据库迁移脚本");
    assert.ok(res.fallbackReason?.includes("智能提炼"));
  } finally {
    cleanup();
  }
});

test("listCandidateModels 聚合全部启用 Agent 内模型与自定义渠道，并跳过停用渠道", () => {
  const { channels, providers, service, cleanup } = makeTempEnv({
    withChannels: true,
    withHarness: true,
    piModels: [
      {
        provider: "openai-codex",
        id: "gpt-5.1-codex-mini",
        name: "Codex Mini (OAuth)",
        reasoning: false,
        supportsImage: false,
        contextWindow: 128_000,
        maxTokens: 8192,
      },
      {
        provider: "fast-api",
        id: "gemini-2.5-flash",
        name: "Gemini 2.5 Flash",
        reasoning: false,
        supportsImage: false,
        contextWindow: 128_000,
        maxTokens: 8192,
      },
    ],
    agyModels: [
      { modelId: "gemini-2.5-flash", name: "Gemini 2.5 Flash (Agy)" },
      { modelId: "claude-sonnet-4-6", name: "Claude Sonnet 4.6 (Agy)" },
    ],
  });
  try {
    providers.upsertProvider({
      id: "fast-api",
      api: "openai-completions",
      baseUrl: "https://fast.local/v1",
      apiKey: "sk-fast",
      models: [{ id: "gemini-2.5-flash", name: "Gemini 2.5 Flash" }],
    });

    channels!.createChannel({
      id: "claude-work",
      driver: "claude",
      name: "Claude 企业版",
      config: { defaultModelId: "claude-sonnet-4-5-custom" },
    });
    channels!.updateChannel("codex", { enabled: false });

    const list = service.listCandidateModels();
    assert.ok(list.some((m) => m.source === "pi-provider" && m.agentLabel === "直连 API"));
    assert.equal(
      list.filter((m) => m.channelId === "pi" && m.provider === "fast-api").length,
      1,
    );
    assert.ok(
      list.some(
        (m) =>
          m.source === "pi-catalog" &&
          m.provider === "openai-codex" &&
          m.modelId === "gpt-5.1-codex-mini" &&
          m.agentLabel === "Pi Coding Agent",
      ),
    );
    assert.ok(
      list.some(
        (m) =>
          m.source === "agy" &&
          m.provider === "agy" &&
          m.modelId === "claude-sonnet-4-6" &&
          m.agentLabel === "Antigravity",
      ),
    );
    assert.ok(
      list.some(
        (m) =>
          m.channelId === "claude-work" &&
          m.source === "claude-cli" &&
          m.modelId === "claude-sonnet-4-5-custom" &&
          m.agentLabel === "Claude 企业版",
      ),
    );
    assert.equal(
      list.some((m) => m.source === "codex-cli"),
      false,
    );
  } finally {
    cleanup();
  }
});

test("summarizeThread 与 updateSettings 支持路由到 Agy、OAuth Pi RPC 与自定义渠道并持久化 channelId", async () => {
  const agyCalls: Array<{ channelId?: string | null; modelId: string }> = [];
  const piRpcCalls: Array<{ channelId?: string | null; provider: string; modelId: string }> = [];
  const cliCalls: Array<{ driver: string; channelId?: string | null; modelId: string }> = [];

  const { db, channels, service, cleanup } = makeTempEnv({
    withChannels: true,
    withHarness: true,
    piModels: [
      {
        provider: "openai-codex",
        id: "gpt-5.1-codex-mini",
        name: "Codex Mini OAuth",
        reasoning: false,
        supportsImage: false,
        contextWindow: 128_000,
        maxTokens: 8192,
      },
    ],
    agyModels: [{ modelId: "gemini-2.5-flash", name: "Gemini 2.5 Flash (Agy)" }],
    agyRunner: async (input) => {
      agyCalls.push({ channelId: input.channelId, modelId: input.modelId });
      return "「修复 Agy 会话认证逻辑」";
    },
    piRpcRunner: async (input) => {
      piRpcCalls.push({ channelId: input.channelId, provider: input.provider, modelId: input.modelId });
      return "优化 OAuth 令牌续期";
    },
    cliRunner: async (input) => {
      cliCalls.push({ driver: input.driver, channelId: input.channelId, modelId: input.modelId });
      return "新增多渠道标题路由";
    },
  });

  try {
    channels!.createChannel({
      id: "claude-team",
      driver: "claude",
      name: "Claude 团队版",
      config: { defaultModelId: "claude-haiku-4-5" },
    });

    const thread = db.createThread({ projectId: null, title: "新会话", cwd: os.tmpdir() });
    db.appendMessage({
      id: "m1",
      threadId: thread.id,
      role: "user",
      text: "请帮我排查 Agy 认证过期问题",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });

    const agySet = service.updateSettings({
      mode: "model",
      channelId: "agy",
      provider: "agy",
      modelId: "gemini-2.5-flash",
    });
    assert.equal(agySet.channelId, "agy");
    assert.equal(service.getSettings().channelId, "agy");

    const rAgy = await service.summarizeThread(thread.id, { dryRun: true });
    assert.equal(rAgy.source, "model");
    assert.equal(rAgy.title, "修复 Agy 会话认证逻辑");
    assert.equal(rAgy.modelUsed, "agy/gemini-2.5-flash");
    assert.deepEqual(agyCalls, [{ channelId: "agy", modelId: "gemini-2.5-flash" }]);

    const rPi = await service.summarizeThread(thread.id, {
      channelId: "pi",
      provider: "openai-codex",
      modelId: "gpt-5.1-codex-mini",
      dryRun: true,
    });
    assert.equal(rPi.source, "model");
    assert.equal(rPi.title, "优化 OAuth 令牌续期");
    assert.equal(rPi.modelUsed, "openai-codex/gpt-5.1-codex-mini");
    assert.deepEqual(piRpcCalls, [
      { channelId: "pi", provider: "openai-codex", modelId: "gpt-5.1-codex-mini" },
    ]);

    const rCli = await service.summarizeThread(thread.id, {
      channelId: "claude-team",
      provider: "claude-cli",
      modelId: "claude-haiku-4-5",
      dryRun: true,
    });
    assert.equal(rCli.source, "model");
    assert.equal(rCli.title, "新增多渠道标题路由");
    assert.equal(rCli.modelUsed, "claude-team/claude-haiku-4-5");
    assert.deepEqual(cliCalls, [
      { driver: "claude", channelId: "claude-team", modelId: "claude-haiku-4-5" },
    ]);

    const cleared = service.updateSettings({ channelId: null, provider: null, modelId: null });
    assert.equal(cleared.channelId, null);
    assert.equal(cleared.provider, null);
    assert.equal(cleared.modelId, null);
  } finally {
    cleanup();
  }
});

test("pickRecommendedAutoModel 与 refreshCandidateModels 覆盖 Agent 目录优先级与并发刷新容错", async () => {
  const best = pickRecommendedAutoModel(
    [
      { provider: "claude-cli", modelId: "claude-sonnet-4-6", name: "Sonnet", source: "claude-cli" },
      { provider: "agy", modelId: "claude-opus-4-6", name: "Opus", source: "agy" },
      { provider: "agy", modelId: "gemini-2.5-flash", name: "Flash", source: "agy" },
    ],
    "agy",
    "claude-opus-4-6",
  );
  assert.equal(best?.modelId, "claude-opus-4-6");

  const agyLight = pickRecommendedAutoModel([
    { provider: "claude-cli", modelId: "claude-haiku-4-5", name: "Haiku", source: "claude-cli" },
    { provider: "agy", modelId: "gemini-2.5-flash", name: "Flash", source: "agy" },
  ]);
  assert.equal(agyLight?.source, "agy");

  let agyList: Array<{ modelId: string; name: string }> = [];
  const { service, cleanup } = makeTempEnv({
    agyModels: agyList,
    refreshPiCatalog: async () => {
      throw new Error("pi 探针模拟超时");
    },
    refreshAgyModels: async () => {
      agyList.push({ modelId: "gemini-2.5-flash", name: "Gemini 2.5 Flash" });
      return agyList;
    },
  });
  try {
    const refreshed = await service.refreshCandidateModels(true);
    assert.ok(refreshed.some((m) => m.source === "agy" && m.modelId === "gemini-2.5-flash"));
  } finally {
    cleanup();
  }
});
