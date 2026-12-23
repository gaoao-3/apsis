import assert from "node:assert/strict";
import test from "node:test";

import {
  isReplaySessionUpdate,
  parsePermissionOptions,
  readSessionUpdateSessionId,
  readSessionUpdateMessageId,
} from "./protocol.ts";
import { AcpSessionRuntime, buildPromptBlocks, hasAntigravityMeta, type AcpTransport } from "./runtime.ts";

interface Recorded {
  readonly kind: "request" | "notify";
  readonly method: string;
  readonly params: unknown;
}

function makeTransport(handlers: {
  readonly request?: (method: string, params: unknown) => unknown;
  readonly notify?: (method: string, params: unknown) => void;
}): { readonly transport: AcpTransport; readonly calls: Recorded[]; closed: boolean } {
  const calls: Recorded[] = [];
  const state = { closed: false };
  const transport: AcpTransport = {
    get isClosed() {
      return state.closed;
    },
    request: async <T,>(method: string, params: unknown) => {
      calls.push({ kind: "request", method, params });
      if (handlers.request) return (await handlers.request(method, params)) as T;
      return {} as T;
    },
    notify: (method: string, params: unknown) => {
      calls.push({ kind: "notify", method, params });
      handlers.notify?.(method, params);
    },
  };
  return { transport, calls, get closed() { return state.closed; } } as never;
}

const PROFILE = {
  clientInfo: { name: "keycode", version: "0.9.16" },
  clientCapabilities: { fs: { readTextFile: false, writeTextFile: false }, terminal: false },
  sessionMeta: ({ contextSeed }: { contextSeed: string | null }) =>
    contextSeed ? { antigravity: { systemPrompt: { append: contextSeed } } } : undefined,
};

test("AcpSessionRuntime: initialize 幂等、解析能力、失败可重试", async () => {
  let attempts = 0;
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method !== "initialize") return {};
      attempts += 1;
      if (attempts === 1) throw new Error("pty 未就绪");
      return {
        protocolVersion: 1,
        agentCapabilities: { promptCapabilities: { image: true, audio: true, embedded_context: true } },
        agentInfo: { name: "Antigravity ACP Server", version: "1.5.29" },
      };
    },
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);

  await assert.rejects(() => runtime.initialize(), /pty 未就绪/);
  // 失败不缓存 → 第二次真的再请求一次
  const result = await runtime.initialize();
  assert.equal(result.agentInfo?.version, "1.5.29");
  assert.deepEqual(runtime.capabilities, { image: true, audio: true, embeddedContext: true });
  // 成功后共享同一 promise
  await runtime.initialize();
  assert.equal(calls.filter((call) => call.method === "initialize").length, 2);
  assert.equal((calls[0]!.params as { protocolVersion: number }).protocolVersion, 1);
  assert.equal((calls[0]!.params as { clientInfo: { name: string } }).clientInfo.name, "keycode");
});

test("AcpSessionRuntime: createSession 带上 mcpServers / additionalDirectories / _meta", async () => {
  const { transport, calls } = makeTransport({
    request: () => ({ sessionId: "sess-1", configOptions: [] }),
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  const opened = await runtime.createSession({
    cwd: "/work/repo",
    mcpServers: [{ type: "http", name: "keycode" }],
    additionalDirectories: ["/work/repo"],
    contextSeed: "历史摘要",
  });
  assert.equal(opened.method, "session/new");
  assert.equal(opened.sessionId, "sess-1");
  const params = calls[0]!.params as Record<string, unknown>;
  assert.equal(params.cwd, "/work/repo");
  assert.deepEqual(params.additionalDirectories, ["/work/repo"]);
  assert.deepEqual(params.mcpServers, [{ type: "http", name: "keycode" }]);
  assert.deepEqual(params._meta, { antigravity: { systemPrompt: { append: "历史摘要" } } });

  // 没有 sessionId 视为失败
  const failing = makeTransport({ request: () => ({}) });
  const runtime2 = new AcpSessionRuntime(failing.transport, PROFILE);
  await assert.rejects(() => runtime2.createSession({ cwd: "/tmp" }), /未返回有效会话 ID/);
});

test("AcpSessionRuntime: resume 优先、失败回落 load，两者都失败才抛错", async () => {
  const seen: string[] = [];
  const { transport } = makeTransport({
    request: (method) => {
      seen.push(method);
      if (method === "session/resume") throw new Error("unknown method");
      if (method === "session/load") return { sessionId: "sess-load" };
      return {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  const opened = await runtime.resumeSession({ sessionId: "sess-old", cwd: "/tmp" });
  assert.equal(opened.method, "session/load");
  assert.equal(opened.sessionId, "sess-load");
  assert.deepEqual(seen, ["session/resume", "session/load"]);

  const broken = makeTransport({
    request: () => {
      throw new Error("both failed");
    },
  });
  const runtime2 = new AcpSessionRuntime(broken.transport, PROFILE);
  await assert.rejects(() => runtime2.resumeSession({ sessionId: "x", cwd: "/tmp" }), /both failed/);
});

test("AcpSessionRuntime: openSession 恢复失败后自动新建", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "session/resume" || method === "session/load") throw new Error("gone");
      if (method === "session/new") return { sessionId: "fresh" };
      return {};
    },
  });
  const warnings: string[] = [];
  const runtime = new AcpSessionRuntime(transport, { ...PROFILE, onWarn: (m) => warnings.push(m) });
  const opened = await runtime.openSession({ cwd: "/tmp", resumeId: "old" });
  assert.equal(opened.method, "session/new");
  assert.equal(opened.sessionId, "fresh");
  assert.equal(calls.map((c) => c.method).join(","), "session/resume,session/load,session/new");
  assert.equal(warnings.length, 1);
  assert.match(warnings[0]!, /改为新建会话/);
});

test("AcpSessionRuntime: prompt 只放非空文本并带上媒体块", async () => {
  const { transport, calls } = makeTransport({ request: () => ({ stopReason: "end_turn" }) });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.prompt({ sessionId: "s", text: "  ", media: [{ type: "image", data: "x", mimeType: "image/png" }] });
  const params = calls[0]!.params as { prompt: Array<Record<string, unknown>> };
  assert.deepEqual(params.prompt, [{ type: "image", data: "x", mimeType: "image/png" }]);
  await runtime.prompt({ sessionId: "s", text: "你好" });
  const second = calls[1]!.params as { prompt: Array<Record<string, unknown>> };
  assert.deepEqual(second.prompt, [{ type: "text", text: "你好" }]);
});

test("buildPromptBlocks: 文本在前，媒体按 image/audio/resource 透传，旧 images 追加在后", () => {
  const blocks = buildPromptBlocks({
    text: "看一下",
    media: [
      { type: "audio", data: "AAA", mimeType: "audio/mp3" },
      { type: "resource", resource: { uri: "file:///a.txt", mimeType: "text/plain", blob: "QQ==" } },
    ],
    images: [{ type: "image", data: "BBB", mimeType: "image/jpeg" }],
  });
  assert.deepEqual(blocks, [
    { type: "text", text: "看一下" },
    { type: "audio", data: "AAA", mimeType: "audio/mp3" },
    { type: "resource", resource: { uri: "file:///a.txt", mimeType: "text/plain", blob: "QQ==" } },
    { type: "image", data: "BBB", mimeType: "image/jpeg" },
  ]);
  assert.deepEqual(buildPromptBlocks({ text: "   " }), []);
});

test("AcpSessionRuntime: prompt 透传 timeoutMs 与 usage 回包", async () => {
  const { transport, calls } = makeTransport({
    request: () => ({ stopReason: "end_turn", usage: { inputTokens: 12, outputTokens: 3 } }),
  });
  const runtime = new AcpSessionRuntime(transport, { ...PROFILE, promptTimeoutMs: 5_000 });
  const result = await runtime.prompt({ sessionId: "s", text: "hi" });
  assert.equal(result.stopReason, "end_turn");
  assert.equal(result.usage?.inputTokens, 12);
  assert.equal(calls[0]!.method, "session/prompt");
});

test("AcpSessionRuntime: setConfigOption 仅在 -32601 时 model 回落 set_model，业务错误与其它配置直接抛错", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "session/set_config_option") {
        const err = new Error("Method not found: session/set_config_option") as Error & { code?: number };
        err.code = -32601;
        throw err;
      }
      if (method === "session/set_model") return {};
      return {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.setConfigOption("s", "model", "gemini-3.8-flash");
  assert.deepEqual(calls.map((c) => c.method), ["session/set_config_option", "session/set_model"]);
  assert.deepEqual(calls[1]!.params, { sessionId: "s", modelId: "gemini-3.8-flash" });

  await assert.rejects(() => runtime.setConfigOption("s", "thought_level", "high"), /Method not found/);

  // -32602 业务错误（如模型不可用）绝不盲目回落 set_model 覆盖原始报错
  const biz = makeTransport({
    request: () => {
      const err = new Error("Unknown model: bad-model") as Error & { code?: number };
      err.code = -32602;
      throw err;
    },
  });
  await assert.rejects(
    () => new AcpSessionRuntime(biz.transport, PROFILE).setConfigOption("s", "model", "bad-model"),
    /Unknown model: bad-model/,
  );
  assert.deepEqual(biz.calls.map((c) => c.method), ["session/set_config_option"]);
});

test("AcpSessionRuntime: close 成功返回 true，老版本不认该方法时静默，其它错误留痕", async () => {
  const ok = makeTransport({ request: () => ({}) });
  assert.equal(await new AcpSessionRuntime(ok.transport, PROFILE).close("s"), true);

  const notFound = makeTransport({
    request: () => {
      throw new Error("Method not found: session/close");
    },
  });
  const warnings: string[] = [];
  assert.equal(
    await new AcpSessionRuntime(notFound.transport, { ...PROFILE, onWarn: (m) => warnings.push(m) }).close("s"),
    false,
  );
  assert.deepEqual(warnings, []);

  const broken = makeTransport({
    request: () => {
      throw new Error("boom");
    },
  });
  const warnings2: string[] = [];
  await new AcpSessionRuntime(broken.transport, { ...PROFILE, onWarn: (m) => warnings2.push(m) }).close("s");
  assert.match(warnings2[0] ?? "", /session\/close 失败/);
});

test("AcpSessionRuntime: cancel 用 notify，空 sessionId 不发", () => {
  const { transport, calls } = makeTransport({});
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  runtime.cancel("");
  assert.equal(calls.length, 0);
  runtime.cancel("sess");
  assert.deepEqual(calls[0], { kind: "notify", method: "session/cancel", params: { sessionId: "sess" } });
});

test("AcpSessionRuntime: forkSession 发 session/fork 并返回 setup result", async () => {
  const { transport, calls } = makeTransport({
    request: () => ({ sessionId: "forked-1", configOptions: [{ id: "model", currentValue: "gemini-4-neon" }] }),
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  const opened = await runtime.forkSession({
    sessionId: "origin-1",
    cwd: "/work/repo",
    mcpServers: [{ type: "http", name: "keycode" }],
    additionalDirectories: ["/work/main"],
  });
  assert.equal(opened.method, "session/fork");
  assert.equal(opened.sessionId, "forked-1");
  assert.equal(opened.result.configOptions?.[0]?.currentValue, "gemini-4-neon");
  const params = calls[0]!.params as Record<string, unknown>;
  assert.equal(calls[0]!.method, "session/fork");
  assert.equal(params.sessionId, "origin-1");
  assert.deepEqual(params.additionalDirectories, ["/work/main"]);

  const broken = makeTransport({ request: () => ({}) });
  await assert.rejects(
    () => new AcpSessionRuntime(broken.transport, PROFILE).forkSession({ sessionId: "x", cwd: "/tmp" }),
    /分叉未返回有效会话 ID/,
  );
});

test("protocol: readSessionUpdateMessageId 读取 agy 1.6.3 实测 update.messageId 位置", () => {
  assert.equal(
    readSessionUpdateMessageId({
      sessionId: "s-1",
      update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: "OK" }, messageId: "step-2" },
    }),
    "step-2",
  );
  assert.equal(
    readSessionUpdateMessageId({ sessionId: "s-1", update: { _meta: { messageId: " step-7 " } } }),
    "step-7",
  );
  assert.equal(readSessionUpdateMessageId({ sessionId: "s-1", update: { messageId: "  " } }), null);
  assert.equal(readSessionUpdateMessageId({ sessionId: "s-1", update: { messageId: 42 } }), null);
  assert.equal(readSessionUpdateMessageId(null), null);
});

test("AcpSessionRuntime: forkSession 轮次分叉写 _meta.jetbrains.air.fork.messageId 且保留原有 _meta", async () => {
  const { transport, calls } = makeTransport({
    request: () => ({ sessionId: "fork-turn-1" }),
  });
  const runtime = new AcpSessionRuntime(
    transport,
    {
      ...PROFILE,
      sessionMeta: () => ({ antigravity: { systemPrompt: { append: "BASE_RULES" } } }),
    },
  );

  await runtime.forkSession({
    sessionId: "origin-1",
    cwd: "/work/repo",
    mcpServers: [],
    forkMessageId: " step-2 ",
  });
  const withId = calls[0]!.params as Record<string, unknown>;
  assert.deepEqual(withId._meta, {
    antigravity: { systemPrompt: { append: "BASE_RULES" } },
    jetbrains: { air: { fork: { messageId: "step-2" } } },
  });
  assert.deepEqual(withId.mcpServers, []);

  // 未传 forkMessageId 时绝不能凭空多出自造 _meta.jetbrains
  await runtime.forkSession({ sessionId: "origin-1", cwd: "/work/repo", mcpServers: [], forkMessageId: "  " });
  const withoutId = calls[1]!.params as Record<string, unknown>;
  assert.deepEqual(withoutId._meta, { antigravity: { systemPrompt: { append: "BASE_RULES" } } });
});

test("AcpSessionRuntime: listSessions 透传 cwd/cursor 并归一化 sessions", async () => {
  const { transport, calls } = makeTransport({
    request: () => ({
      sessions: [{ sessionId: "s1", cwd: "/tmp", title: "hello", updatedAt: "2026-12-12T00:00:00Z" }],
      nextCursor: "c2",
    }),
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  const result = await runtime.listSessions({ cwd: "/tmp", cursor: "c1" });
  assert.equal(result.sessions?.[0]?.title, "hello");
  assert.equal(result.nextCursor, "c2");
  assert.equal(calls[0]!.method, "session/list");
  assert.deepEqual(calls[0]!.params, { cwd: "/tmp", cursor: "c1" });
});

test("hasAntigravityMeta 识别 agy 的 _meta.antigravity 扩展", () => {
  assert.equal(
    hasAntigravityMeta({ agentCapabilities: { _meta: { antigravity: { tier: true } } } }),
    true,
  );
  assert.equal(hasAntigravityMeta({ agentCapabilities: { _meta: {} } }), false);
  assert.equal(hasAntigravityMeta(null), false);
});

test("AcpSessionRuntime: 解析 initialize 的能力声明（驼峰 / 蛇形别名、顶层 loadSession 与 false/null 忽略）", async () => {
  const { transport } = makeTransport({
    request: () => ({
      agentInfo: { name: "Antigravity ACP Server", version: "1.5.29" },
      agentCapabilities: {
        loadSession: true,
        session_capabilities: { resume: {}, close: {}, fork: null, list: false },
        mcp_capabilities: { http: true, sse: false },
      },
    }),
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.initialize();
  assert.equal(runtime.negotiation?.agentVersion, "1.5.29");
  assert.equal(runtime.negotiation?.agentName, "Antigravity ACP Server");
  assert.equal(runtime.capability("load"), true);
  assert.equal(runtime.capability("fork"), false);
  assert.equal(runtime.capability("list"), false);
  assert.equal(runtime.capability("additionalDirectories"), false);
  assert.equal(runtime.capability("resume"), true);
  assert.equal(runtime.negotiation?.mcp.has("http"), true);
  assert.equal(runtime.negotiation?.mcp.has("sse"), false);
});

test("AcpSessionRuntime: 未协商时 capability 返回 undefined 并保守放行", () => {
  const { transport } = makeTransport({});
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  assert.equal(runtime.capability("fork"), undefined);
  assert.equal(runtime.negotiation, null);
});

test("AcpSessionRuntime: 对端未宣告 fork/list 时抛 AcpCapabilityError", async () => {
  const { transport, calls } = makeTransport({
    request: () => ({ agentCapabilities: { sessionCapabilities: { resume: {}, load: {}, close: {} } } }),
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.initialize();
  await assert.rejects(
    () => runtime.forkSession({ sessionId: "s", cwd: "/tmp" }),
    /未宣告 ACP 能力 fork/,
  );
  await assert.rejects(() => runtime.listSessions(), /未宣告 ACP 能力 list/);
  assert.equal(calls.filter((c) => c.method === "session/fork" || c.method === "session/list").length, 0);
});

test("AcpSessionRuntime: resume 未宣告时直接走 load，两者都没宣告则报错", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "initialize") return { agentCapabilities: { sessionCapabilities: { load: {} } } };
      if (method === "session/load") return { sessionId: "loaded" };
      return {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.initialize();
  const opened = await runtime.resumeSession({ sessionId: "old", cwd: "/tmp" });
  assert.equal(opened.method, "session/load");
  assert.equal(calls.some((c) => c.method === "session/resume"), false);

  const empty = makeTransport({
    request: () => ({ agentCapabilities: { sessionCapabilities: { close: {} } } }),
  });
  const runtime2 = new AcpSessionRuntime(empty.transport, PROFILE);
  await runtime2.initialize();
  await assert.rejects(
    () => runtime2.resumeSession({ sessionId: "old", cwd: "/tmp" }),
    /对端未宣告 resume\/load 能力/,
  );
});

test("AcpSessionRuntime: 未宣告 additionalDirectories / close 时不发对应字段与方法", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "initialize") return { agentCapabilities: { session_capabilities: { resume: {} } } };
      if (method === "session/new") return { sessionId: "fresh" };
      return {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.initialize();
  await runtime.createSession({ cwd: "/tmp", additionalDirectories: ["/work/main"] });
  const params = calls.find((c) => c.method === "session/new")!.params as Record<string, unknown>;
  assert.equal(params.additionalDirectories, undefined);
  assert.equal(await runtime.close("fresh"), false);
  assert.equal(calls.some((c) => c.method === "session/close"), false);
});

test("AcpSessionRuntime: 未宣告 mcpCapabilities.http 时剔除 HTTP mcpServers", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "initialize") {
        return { agentCapabilities: { session_capabilities: {}, mcp_capabilities: { stdio: true } } };
      }
      if (method === "session/new") return { sessionId: "fresh" };
      return {};
    },
  });
  const warnings: string[] = [];
  const runtime = new AcpSessionRuntime(transport, { ...PROFILE, onWarn: (m) => warnings.push(m) });
  await runtime.initialize();
  await runtime.createSession({
    cwd: "/tmp",
    mcpServers: [{ type: "http", name: "keycode" }, { type: "stdio", name: "local" }],
  });
  const params = calls.find((c) => c.method === "session/new")!.params as Record<string, unknown>;
  assert.deepEqual(params.mcpServers, [{ type: "stdio", name: "local" }]);
  assert.match(warnings[0] ?? "", /mcpCapabilities.http/);
});

test("AcpSessionRuntime: listSessions 按 nextCursor 翻页、坏 cursor 不成环", async () => {
  const pages: Record<string, { sessions: Array<{ sessionId: string }>; nextCursor?: string }> = {
    "": { sessions: [{ sessionId: "a" }], nextCursor: "c1" },
    c1: { sessions: [{ sessionId: "b" }], nextCursor: "c1" }, // 坏 cursor：自指
  };
  const { transport, calls } = makeTransport({
    request: (method, params) => {
      if (method === "initialize") return { agentCapabilities: { session_capabilities: { list: {} } } };
      const cursor = String((params as Record<string, unknown>).cursor ?? "");
      return pages[cursor] ?? {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, PROFILE);
  await runtime.initialize();
  const result = await runtime.listSessions();
  assert.deepEqual(result.sessions?.map((s) => s.sessionId), ["a", "b"]);
  assert.equal(result.nextCursor, "c1");
  assert.equal(calls.filter((c) => c.method === "session/list").length, 2);
});

test("AcpSessionRuntime: resumeSession / forkSession 每次激活都重新携带 _meta（systemPrompt.append）", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "session/resume") throw new Error("resume unsupported");
      if (method === "session/load") return { sessionId: "s-resumed" };
      if (method === "session/fork") return { sessionId: "s-forked" };
      if (method === "session/new") return { sessionId: "s-new" };
      return {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, {
    ...PROFILE,
    sessionMeta: ({ contextSeed }) => ({
      antigravity: {
        systemPrompt: { append: contextSeed ? `BASE+${contextSeed}` : "BASE_RULES" },
      },
    }),
  });

  // openSession 恢复成功时应带固定规则（不含跨引擎 contextSeed）
  const resumed = await runtime.openSession({
    cwd: "/repo",
    resumeId: "s-resumed",
    contextSeed: "HISTORY_SEED",
  });
  assert.equal(resumed.method, "session/load");
  const resumeParams = calls.find((c) => c.method === "session/resume")!.params as Record<string, unknown>;
  const loadParams = calls.find((c) => c.method === "session/load")!.params as Record<string, unknown>;
  assert.deepEqual(resumeParams._meta, { antigravity: { systemPrompt: { append: "BASE_RULES" } } });
  assert.deepEqual(loadParams._meta, { antigravity: { systemPrompt: { append: "BASE_RULES" } } });

  // forkSession 同样携带 _meta
  const forked = await runtime.forkSession({ sessionId: "s-resumed", cwd: "/repo" });
  assert.equal(forked.sessionId, "s-forked");
  const forkParams = calls.find((c) => c.method === "session/fork")!.params as Record<string, unknown>;
  assert.deepEqual(forkParams._meta, { antigravity: { systemPrompt: { append: "BASE_RULES" } } });
});

test("protocol: isReplaySessionUpdate 与 readSessionUpdateSessionId 识别重放标记与会话归属", () => {
  assert.equal(isReplaySessionUpdate({ sessionId: "s1", _meta: { isReplay: true }, update: {} }), true);
  assert.equal(isReplaySessionUpdate({ sessionId: "s1", update: { _meta: { isReplay: true } } }), true);
  assert.equal(isReplaySessionUpdate({ sessionId: "s1", update: {} }), false);
  assert.equal(readSessionUpdateSessionId({ sessionId: "s1", update: {} }), "s1");
  assert.equal(readSessionUpdateSessionId({ update: {} }), null);
});

test("AcpSessionRuntime: 显式 mcpCapabilities.http=false 时剔除 HTTP MCP，并支持 auth.logout 与保留 option._meta", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "initialize") {
        return {
          protocolVersion: 1,
          agentCapabilities: {
            mcpCapabilities: { http: false },
            auth: { logout: {} },
          },
        };
      }
      if (method === "session/new") return { sessionId: "s-mcp" };
      if (method === "logout") return {};
      return {};
    },
  });
  const warnings: string[] = [];
  const runtime = new AcpSessionRuntime(transport, { ...PROFILE, onWarn: (m) => warnings.push(m) });
  await runtime.initialize();
  assert.equal(runtime.negotiation?.mcpDeclared, true);
  assert.equal(runtime.negotiation?.mcp.has("http"), false);
  assert.equal(runtime.negotiation?.authLogout, true);

  await runtime.createSession({
    cwd: "/repo",
    mcpServers: [
      { name: "local", command: "node" },
      { name: "remote", type: "http", url: "http://127.0.0.1:9999/mcp" },
    ],
  });
  const createParams = calls.find((c) => c.method === "session/new")!.params as {
    mcpServers: Array<{ name: string }>;
  };
  assert.deepEqual(createParams.mcpServers.map((s) => s.name), ["local"]);
  assert.equal(warnings.length, 1);

  assert.equal(await runtime.logout(), true);
  assert.ok(calls.some((c) => c.method === "logout"));

  const parsedOpts = parsePermissionOptions([
    {
      optionId: "allow-always",
      name: "Allow always",
      kind: "allow_always",
      _meta: { "agy.security.warning": { message: "Allows arbitrary shell commands" } },
    },
  ]);
  assert.deepEqual(parsedOpts[0]?._meta, {
    "agy.security.warning": { message: "Allows arbitrary shell commands" },
  });
});

test("AcpSessionRuntime: sessionMeta 接收过滤后的 mcpServers，支持按实际注入结果附带 eagerMcpServers", async () => {
  const { transport, calls } = makeTransport({
    request: (method) => {
      if (method === "initialize") {
        return {
          agentInfo: { name: "antigravity", version: "1.5.31" },
          agentCapabilities: {
            mcpCapabilities: { http: true },
            sessionCapabilities: { resume: {}, fork: {} },
          },
        };
      }
      if (method === "session/new") return { sessionId: "s-eager-1" };
      if (method === "session/resume") return { sessionId: "s-eager-1" };
      if (method === "session/fork") return { sessionId: "s-eager-2" };
      return {};
    },
  });
  const runtime = new AcpSessionRuntime(transport, {
    ...PROFILE,
    sessionMeta: ({ initResult, mcpServers }) => {
      const eager = (mcpServers ?? [])
        .map((s) => (typeof s.name === "string" ? s.name : ""))
        .filter((n) => n === "keycode");
      return {
        antigravity: {
          version: initResult?.agentInfo?.version,
          ...(eager.length > 0 ? { eagerMcpServers: eager } : {}),
        },
      };
    },
  });
  await runtime.initialize();
  await runtime.createSession({
    cwd: "/repo",
    mcpServers: [{ type: "http", name: "keycode", url: "http://127.0.0.1:9/mcp" }],
  });
  await runtime.forkSession({
    sessionId: "s-eager-1",
    cwd: "/repo",
    mcpServers: [],
  });

  const newParams = calls.find((c) => c.method === "session/new")!.params as {
    _meta?: { antigravity?: Record<string, unknown> };
  };
  const forkParams = calls.find((c) => c.method === "session/fork")!.params as {
    _meta?: { antigravity?: Record<string, unknown> };
  };
  assert.deepEqual(newParams._meta?.antigravity?.eagerMcpServers, ["keycode"]);
  assert.equal(forkParams._meta?.antigravity?.eagerMcpServers, undefined);
});
