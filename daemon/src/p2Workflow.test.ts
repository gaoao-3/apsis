import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "./db.ts";
import { DoctorService } from "./doctor/DoctorService.ts";
import { discoverProjectActions } from "./files/ProjectActionsService.ts";
import { forkThread } from "./fork/forkThread.ts";
import { CheckpointService } from "./git/CheckpointService.ts";
import {
  checkoutBranch,
  discardFileChanges,
  listStashes,
  stashPop,
  stashPush,
} from "./git/GitService.ts";
import { MessageQueueService } from "./queue/MessageQueueService.ts";
import type { DaemonEventBus } from "./pi/runtime.ts";
import { createDirectoryLinkSync } from "./platform.ts";
import { canCreateFileSymlink } from "./testUtils.ts";
import type { ThreadMessage } from "./types.ts";

function initTempGitRepo(): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-p2-repo-"));
  execFileSync("git", ["init", "-q"], { cwd: dir });
  execFileSync("git", ["config", "core.autocrlf", "false"], { cwd: dir });
  execFileSync("git", ["config", "user.email", "test@apsis.dev"], { cwd: dir });
  execFileSync("git", ["config", "user.name", "Apsis Test"], { cwd: dir });
  fs.writeFileSync(path.join(dir, ".gitignore"), ".env\nnode_modules/\n", "utf8");
  fs.writeFileSync(path.join(dir, ".env"), "SECRET_KEY=keep-me-intact\n", "utf8");
  fs.writeFileSync(path.join(dir, "app.ts"), "export const version = 1;\n", "utf8");
  execFileSync("git", ["add", ".gitignore", "app.ts"], { cwd: dir });
  execFileSync("git", ["commit", "-q", "-m", "init"], { cwd: dir });
  return dir;
}

function createNoopEventBus(): {
  bus: DaemonEventBus;
  events: Array<{ threadId: string; type: string; payload: unknown }>;
} {
  const events: Array<{ threadId: string; type: string; payload: unknown }> = [];
  const bus: DaemonEventBus = {
    broadcastAll() {},
    broadcastThread(threadId, event) {
      events.push({ threadId, type: event.type, payload: event.payload });
    },
  };
  return { bus, events };
}

function makeMessage(
  threadId: string,
  role: "user" | "assistant" | "system",
  text: string,
  usage: ThreadMessage["usage"] = null,
): ThreadMessage {
  return {
    id: crypto.randomUUID(),
    threadId,
    role,
    text,
    thinking: null,
    toolCalls: [],
    attachments: [],
    usage,
    createdAt: new Date().toISOString(),
  };
}

test("P2-1 CheckpointService 非侵入快照、diff 对比、回滚与防误触保护点撤销", async () => {
  const repoDir = initTempGitRepo();
  const dbPath = path.join(os.tmpdir(), `apsis-p2-chk-${Date.now()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  const checkpoints = new CheckpointService(db);

  try {
    const thread = db.createThread({ projectId: null, title: "Checkpoint 测试", cwd: repoDir });
    const headBefore = execFileSync("git", ["rev-parse", "HEAD"], { cwd: repoDir, encoding: "utf8" }).trim();

    // 拍第 1 个快照（v1 状态）
    const chk1 = await checkpoints.capture({ threadId: thread.id, label: "第一轮前", kind: "turn" });
    assert.ok(chk1, "应成功生成 Git 检查点");
    assert.equal(chk1.seq, 1);

    // 模拟 Agent 修改 app.ts 并新建未跟踪文件 extra.ts
    fs.writeFileSync(path.join(repoDir, "app.ts"), "export const version = 2;\n", "utf8");
    fs.writeFileSync(path.join(repoDir, "extra.ts"), "export const extra = true;\n", "utf8");

    const diff = await checkpoints.diffAgainstWorkingTree(thread.id, chk1.id);
    assert.equal(diff.filesChanged, 2);
    assert.match(diff.statText, /app\.ts/);
    assert.match(diff.statText, /extra\.ts/);

    // 回滚到 chk1
    const restored = await checkpoints.restore(thread.id, chk1.id);
    assert.equal(restored.restored.id, chk1.id);
    assert.equal(restored.removedFiles, 1);
    assert.ok(restored.safetyCheckpoint, "回滚前必须自动创建 safety 保护点");
    assert.equal(restored.safetyCheckpoint.kind, "safety");

    // 校验工作区：app.ts 回到 v1，extra.ts 已清理，.env 忽略文件纹丝不动，HEAD 未被篡改
    assert.equal(fs.readFileSync(path.join(repoDir, "app.ts"), "utf8"), "export const version = 1;\n");
    assert.equal(fs.existsSync(path.join(repoDir, "extra.ts")), false);
    assert.equal(fs.readFileSync(path.join(repoDir, ".env"), "utf8"), "SECRET_KEY=keep-me-intact\n");
    const headAfter = execFileSync("git", ["rev-parse", "HEAD"], { cwd: repoDir, encoding: "utf8" }).trim();
    assert.equal(headAfter, headBefore);

    // 一键撤销回滚（恢复到 safetyCheckpoint）
    await checkpoints.restore(thread.id, restored.safetyCheckpoint.id);
    assert.equal(fs.readFileSync(path.join(repoDir, "app.ts"), "utf8"), "export const version = 2;\n");
    assert.equal(fs.existsSync(path.join(repoDir, "extra.ts")), true);
  } finally {
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
    fs.rmSync(repoDir, { recursive: true, force: true });
  }
});

test("P2-2 MessageQueueService FIFO 排队、失败暂停、完成后自动出队与插队发送", async () => {
  const dbPath = path.join(os.tmpdir(), `apsis-p2-q-${Date.now()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  const { bus, events } = createNoopEventBus();
  const dispatched: string[] = [];
  const aborted: string[] = [];

  const queue = new MessageQueueService({
    db,
    eventBus: bus,
    dispatcher: {
      async sendMessage(input) {
        dispatched.push(input.text);
        const msg = makeMessage(input.threadId, "user", input.text);
        db.appendMessage(msg);
        return { disposition: "sent", message: msg };
      },
      async abortThread(threadId) {
        aborted.push(threadId);
      },
    },
  });

  try {
    const thread = db.createThread({ projectId: null, title: "Queue 测试", cwd: os.tmpdir() });
    db.updateThread(thread.id, { status: "running" });

    assert.throws(() => queue.enqueue({ threadId: thread.id, text: "   " }), /不能为空/);

    const q1 = queue.enqueue({ threadId: thread.id, text: "先补单测" });
    const q2 = queue.enqueue({ threadId: thread.id, text: "再构建 APK" });
    assert.equal(q2.items.length, 2);
    assert.equal(q1.item.text, "先补单测");

    // 失败/等待输入时绝不盲目自动出队
    db.updateThread(thread.id, { status: "idle" });
    queue.onThreadSettled(thread.id, "failed");
    await new Promise((r) => setTimeout(r, 240));
    assert.equal(dispatched.length, 0);

    // 正常完成时自动 FIFO 出队第 1 条
    const drained = await queue.drainNext(thread.id);
    assert.equal(drained, true);
    assert.deepEqual(dispatched, ["先补单测"]);
    assert.equal(queue.list(thread.id).length, 1);

    // 运行中插队立即发送第 2 条：应先 abort 再派发
    db.updateThread(thread.id, { status: "running" });
    const nowRes = await queue.sendNow(thread.id, q2.item.id);
    assert.equal(aborted.length, 1);
    assert.deepEqual(dispatched, ["先补单测", "再构建 APK"]);
    assert.equal(nowRes.items.length, 0);
    assert.ok(events.some((e) => e.type === "thread.queue.updated"));
  } finally {
    queue.dispose();
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
  }
});

test("P2-2 forkThread 支持截断节点克隆、生成 contextSeed、不重复计费并可选建 Worktree", async () => {
  const repoDir = initTempGitRepo();
  const dbPath = path.join(os.tmpdir(), `apsis-p2-fork-${Date.now()}.db`);
  const db = new KeyCodeDatabase(dbPath);

  try {
    const src = db.createThread({
      projectId: null,
      title: "方案设计",
      cwd: repoDir,
      engine: "agy",
      modelId: "claude-opus-4-6-thinking",
    });
    const m1 = makeMessage(src.id, "user", "第一步分析架构");
    db.appendMessage(m1);
    const m2 = makeMessage(src.id, "assistant", "这是架构方案 A 与 B 的对比", {
      inputTokens: 1000,
      cachedTokens: 200,
      outputTokens: 300,
      costUsd: 0.05,
    });
    db.appendMessage(m2);
    db.appendMessage(makeMessage(src.id, "user", "后续跑偏的第三条消息"));

    const ledgerBefore = db.getUsageAggregation(30, "all").totalInput;
    const worktreesBaseDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-p2-wt-"));

    // 从 m2 节点分叉并同步拉起隔离 Git Worktree
    const res = await forkThread(db, {
      sourceThreadId: src.id,
      upToMessageId: m2.id,
      title: "方案设计 · 备选路径",
      createWorktree: true,
      worktreesBaseDir,
      branchName: "p2-fork-test",
    });

    assert.equal(res.copiedMessages, 2);
    assert.equal(res.thread.title, "方案设计 · 备选路径");
    assert.equal(res.thread.branch, "p2-fork-test");
    assert.ok(res.thread.worktreePath && fs.existsSync(res.thread.worktreePath));

    const forkedMsgs = db.listMessages(res.thread.id);
    assert.equal(forkedMsgs.length, 2);
    assert.equal(forkedMsgs[0]!.text, m1.text);
    assert.equal(forkedMsgs[1]!.text, m2.text);

    // 必须注入 context_seed 以便新引擎会话继承历史，且不重复写 usage_ledger
    const seedRow = db.sqlite
      .prepare("SELECT context_seed FROM threads WHERE id = ?")
      .get(res.thread.id) as { context_seed: string | null };
    assert.ok(seedRow.context_seed && seedRow.context_seed.includes("架构方案 A"));

    const ledgerAfter = db.getUsageAggregation(30, "all").totalInput;
    assert.equal(ledgerAfter, ledgerBefore, "分叉会话绝不应重复统计历史费用");

    // 清理临时 worktree
    fs.rmSync(worktreesBaseDir, { recursive: true, force: true });
  } finally {
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
    fs.rmSync(repoDir, { recursive: true, force: true });
  }
});

test("forkThread 优先用 ACP 原生 session/fork，跳过 contextSeed 但保留历史气泡", async () => {
  const dbPath = path.join(os.tmpdir(), `apsis-p2-forknative-${Date.now()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  try {
    const src = db.createThread({ projectId: null, title: "原生分叉源", cwd: os.tmpdir(), engine: "agy" });
    db.appendMessage(makeMessage(src.id, "user", "第一步"));
    db.appendMessage(makeMessage(src.id, "assistant", "第二步"));
    const calls: Array<{ readonly sid: string; readonly cwd: string }> = [];

    const res = await forkThread(db, {
      sourceThreadId: src.id,
      nativeFork: async (sid, cwd) => {
        calls.push({ sid, cwd });
        return "native-forked-session";
      },
    });
    assert.equal(res.nativeForked, true);
    assert.equal(res.thread.agySessionId, "native-forked-session");
    assert.equal(res.copiedMessages, 2);
    assert.deepEqual(calls, [{ sid: src.id, cwd: os.tmpdir() }]);
    const seedRow = db.sqlite.prepare("SELECT context_seed FROM threads WHERE id = ?").get(res.thread.id) as {
      context_seed: string | null;
    };
    assert.equal(seedRow.context_seed, null, "原生分叉保留 continuation key，不该再压上下文摘要");

    // 截断到某条消息时不走原生 fork（agy 会保留完整历史，与截断语义冲突）
    const m1 = db.listMessages(src.id)[0]!;
    const truncated = await forkThread(db, {
      sourceThreadId: src.id,
      upToMessageId: m1.id,
      nativeFork: async () => "should-not-be-used",
    });
    assert.equal(truncated.nativeForked, false);
    assert.equal(truncated.thread.agySessionId, null);
    const truncatedSeed = db.sqlite.prepare("SELECT context_seed FROM threads WHERE id = ?").get(truncated.thread.id) as {
      context_seed: string | null;
    };
    assert.ok(truncatedSeed.context_seed, "回落路径应生成 contextSeed");

    // 回调失败/返回 null 时完整回落
    const fallback = await forkThread(db, { sourceThreadId: src.id, nativeFork: async () => null });
    assert.equal(fallback.nativeForked, false);
    assert.equal(fallback.copiedMessages, 2);
    const fallbackSeed = db.sqlite.prepare("SELECT context_seed FROM threads WHERE id = ?").get(fallback.thread.id) as {
      context_seed: string | null;
    };
    assert.ok(fallbackSeed.context_seed);
  } finally {
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
  }
});

test("forkThread 截断到带 acpMessageId 的助手消息时走原生轮次分叉，否则安全回落", async () => {
  const dbPath = path.join(os.tmpdir(), `apsis-p2-forkturn-${crypto.randomUUID()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  try {
    const src = db.createThread({ projectId: null, title: "轮次分叉源", cwd: os.tmpdir(), engine: "agy" });
    const base = Date.parse("2026-12-23T12:00:00.000Z");
    const withTime = (m: ThreadMessage, offsetMs: number): ThreadMessage => ({
      ...m,
      createdAt: new Date(base + offsetMs).toISOString(),
    });
    const m1 = withTime(makeMessage(src.id, "user", "第一轮"), 0);
    const a1 = { ...withTime(makeMessage(src.id, "assistant", "回复一"), 1000), acpMessageId: "step-2" };
    const m2 = withTime(makeMessage(src.id, "user", "第二轮"), 2000);
    const a2 = { ...withTime(makeMessage(src.id, "assistant", "回复二"), 3000), acpMessageId: "step-5" };
    for (const m of [m1, a1, m2, a2]) db.appendMessage(m);

    // getMessageById 必须按 threadId 隔离
    assert.equal(db.getMessageById(src.id, a1.id)?.acpMessageId, "step-2");
    assert.equal(db.getMessageById(crypto.randomUUID(), a1.id), null);
    assert.equal(db.getMessageById(src.id, "missing-id"), null);

    // 1. 截断到带 acpMessageId 的助手消息 -> 原生轮次分叉，不生成 contextSeed，且只克隆到该消息（含）
    const calls: Array<{ sid: string; cwd: string; mid?: string | null }> = [];
    const turnFork = await forkThread(db, {
      sourceThreadId: src.id,
      upToMessageId: a1.id,
      nativeFork: async (sid, cwd, mid) => {
        calls.push({ sid, cwd, mid });
        return "native-turn-fork-sid";
      },
    });
    assert.equal(turnFork.nativeForked, true);
    assert.equal(turnFork.thread.agySessionId, "native-turn-fork-sid");
    assert.equal(turnFork.copiedMessages, 2);
    assert.deepEqual(calls, [{ sid: src.id, cwd: src.cwd, mid: "step-2" }]);
    assert.deepEqual(
      db.listMessages(turnFork.thread.id).map((m) => m.text),
      ["第一轮", "回复一"],
    );
    const seed1 = db.sqlite.prepare("SELECT context_seed FROM threads WHERE id = ?").get(turnFork.thread.id) as {
      context_seed: string | null;
    };
    assert.equal(seed1.context_seed, null);

    // 2. 截断到无 acpMessageId 的用户消息（Edit from here 语义）-> 不调原生 fork，走克隆 + contextSeed
    let userCallCount = 0;
    const userTruncated = await forkThread(db, {
      sourceThreadId: src.id,
      upToMessageId: m2.id,
      nativeFork: async () => {
        userCallCount += 1;
        return "should-not-be-used";
      },
    });
    assert.equal(userCallCount, 0);
    assert.equal(userTruncated.nativeForked, false);
    assert.equal(userTruncated.thread.agySessionId, null);
    assert.equal(userTruncated.copiedMessages, 3);
    const seed2 = db.sqlite.prepare("SELECT context_seed FROM threads WHERE id = ?").get(userTruncated.thread.id) as {
      context_seed: string | null;
    };
    assert.ok(seed2.context_seed);

    // 3. 轮次原生 fork 抛错/返回 null（例如 agy 回 -32602 unknown messageId）-> 完整回落克隆 + contextSeed
    const fallback = await forkThread(db, {
      sourceThreadId: src.id,
      upToMessageId: a2.id,
      nativeFork: async () => {
        throw new Error('fork point message "step-5" is not a message of this agent');
      },
    });
    assert.equal(fallback.nativeForked, false);
    assert.equal(fallback.thread.agySessionId, null);
    assert.equal(fallback.copiedMessages, 4);
    const seed3 = db.sqlite.prepare("SELECT context_seed FROM threads WHERE id = ?").get(fallback.thread.id) as {
      context_seed: string | null;
    };
    assert.ok(seed3.context_seed);
    assert.ok(!seed3.context_seed.includes("来自另一个引擎"), "同引擎分叉不应复用跨引擎提示文案");
    assert.ok(seed3.context_seed.includes("分叉前"));
    assert.equal(fallback.thread.parentThreadId, src.id);
    assert.equal(fallback.thread.forkedFromMessageId, a2.id);
    const clonedA2 = db.listMessages(fallback.thread.id).find((m) => m.text === "回复二");
    assert.equal(clonedA2?.acpMessageId, "step-5", "克隆回落路径应保留 acpMessageId");
  } finally {
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
  }
});

test("forkThread 请求 Hub 原生 Worktree 分叉失败时绝不静默绑回原 cwd，而是显式回退本地 Git Worktree 或报错", async () => {
  const repoDir = initTempGitRepo();
  const worktreesBaseDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-p2-hub-wt-fb-"));
  const dbPath = path.join(os.tmpdir(), `apsis-p2-hub-wt-fb-${crypto.randomUUID()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  try {
    const src = db.createThread({
      projectId: null,
      title: "主分支方案",
      cwd: repoDir,
      engine: "agy",
      channelId: "agy-hub",
    });
    db.appendMessage(makeMessage(src.id, "user", "hi"));
    db.appendMessage(makeMessage(src.id, "assistant", "hello"));

    // 1. Hub 原生分叉返回 null 且有 worktreesBaseDir -> 显式回退本地 Git Worktree
    const fb1 = await forkThread(db, {
      sourceThreadId: src.id,
      createWorktree: true,
      hubNewWorktree: true,
      worktreesBaseDir,
      nativeFork: async () => null,
    });
    assert.equal(fb1.worktreeCreated, true);
    assert.equal(fb1.hubWorktreeCreated, false);
    assert.equal(fb1.worktreeFallback, true);
    assert.equal(fb1.nativeForked, false);
    assert.equal(fb1.thread.agySessionId, null);
    assert.notEqual(path.resolve(fb1.thread.cwd), path.resolve(repoDir));
    assert.equal(fb1.thread.title, "主分支方案 (分叉)");

    // 2. 连续分叉标题自动递增为 (分叉 2)
    const fb2 = await forkThread(db, {
      sourceThreadId: src.id,
      createWorktree: true,
      hubNewWorktree: true,
      worktreesBaseDir,
      nativeFork: async () => "hub-cid-same-cwd",
      hydrateNativeFork: async () => 2,
    });
    assert.equal(fb2.thread.title, "主分支方案 (分叉 2)");
    assert.equal(fb2.worktreeCreated, true);
    assert.equal(fb2.hubWorktreeCreated, false);
    assert.equal(fb2.worktreeFallback, true, "Hub 未真正产出不同目录时也必须回退本地隔离 Worktree 并解绑旧 Hub 会话");
    assert.equal(fb2.thread.agySessionId, null);
    assert.notEqual(path.resolve(fb2.thread.cwd), path.resolve(repoDir));

    // 3. Hub 失败且没有 worktreesBaseDir -> 直接抛错且不残留脏线程
    const countBefore = db.listThreadSummaries(true).length;
    await assert.rejects(
      () =>
        forkThread(db, {
          sourceThreadId: src.id,
          createWorktree: true,
          hubNewWorktree: true,
          nativeFork: async () => null,
        }),
      /未返回隔离目录|worktrees/,
    );
    assert.equal(db.listThreadSummaries(true).length, countBefore);
  } finally {
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
    fs.rmSync(worktreesBaseDir, { recursive: true, force: true });
    fs.rmSync(repoDir, { recursive: true, force: true });
  }
});

test("P2-3 DoctorService 检测多引擎/工具链并对代理凭据脱敏", async () => {
  const dbPath = path.join(os.tmpdir(), `apsis-p2-doc-${Date.now()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  const prevProxy = process.env.HTTPS_PROXY;
  process.env.HTTPS_PROXY = "http://alice:super-secret-pass@127.0.0.1:9";

  try {
    const doctor = new DoctorService({
      config: {
        host: "127.0.0.1",
        port: 3888,
        dataDir: os.tmpdir(),
        dbPath,
        sessionsDir: os.tmpdir(),
        worktreesDir: os.tmpdir(),
        uploadsDir: os.tmpdir(),
        piBin: "pi",
        agyBin: "agy",
        agyAccountsDir: os.tmpdir(),
        agyDisabledAccountsDir: os.tmpdir(),
        agyDefaultAccount: "",
        agyAutoApprove: false,
        turnStallMs: 90_000,
      },
      db,
    });
    const report = await doctor.runReport();
    assert.ok(report.checks.length >= 10);
    const gitCheck = report.checks.find((c) => c.id === "tool_git");
    const nodeCheck = report.checks.find((c) => c.id === "runtime_node");
    const proxyCheck = report.checks.find((c) => c.id === "net_proxy");
    assert.equal(gitCheck?.status, "ok");
    assert.equal(nodeCheck?.status, "ok");
    assert.ok(proxyCheck);
    assert.equal(JSON.stringify(report).includes("super-secret-pass"), false, "体检输出不得泄露代理密码");
  } finally {
    if (prevProxy === undefined) delete process.env.HTTPS_PROXY;
    else process.env.HTTPS_PROXY = prevProxy;
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
  }
});

test("DoctorService 识别单实例 Antigravity 托管运行时并遵循 channel.binPath 与 KEYCODE_*_BIN", async () => {
  const dbPath = path.join(os.tmpdir(), `apsis-doc-managed-${Date.now()}.db`);
  const db = new KeyCodeDatabase(dbPath);
  try {
    let signedIn = true;
    const doctor = new DoctorService({
      config: {
        host: "127.0.0.1",
        port: 3888,
        dataDir: os.tmpdir(),
        dbPath,
        sessionsDir: os.tmpdir(),
        worktreesDir: os.tmpdir(),
        uploadsDir: os.tmpdir(),
        piBin: "/nonexistent/pi",
        agyBin: "/nonexistent/agy",
        claudeBin: process.execPath,
        codexBin: process.execPath,
        agyAccountsDir: os.tmpdir(),
        agyDisabledAccountsDir: os.tmpdir(),
        agyDefaultAccount: "",
        agyAutoApprove: false,
        turnStallMs: 90_000,
      },
      db,
      channels: {
        listChannels: () => [
          { driver: "pi", config: { binPath: process.execPath } },
        ],
      } as never,
      engines: {
        getAntigravityManagedRuntime: () => ({
          getStatus: () => ({
            source: "managed",
            installed: true,
            activeVersion: "1.6.1",
            executablePath: "/opt/antigravity",
            signedIn,
            signedInEmail: signedIn ? "dev@example.com" : null,
            configIssue: null,
            config: { authMethod: "oauth-personal" },
          }),
        }),
      } as never,
    });

    const okReport = await doctor.runReport();
    const agyOk = okReport.checks.find((c) => c.id === "engine_agy");
    assert.equal(agyOk?.status, "ok");
    assert.match(agyOk?.summary ?? "", /托管运行时/);
    assert.match(agyOk?.summary ?? "", /dev@example\.com/);
    assert.equal(okReport.checks.find((c) => c.id === "engine_pi")?.status, "ok");
    assert.equal(okReport.checks.find((c) => c.id === "engine_claude")?.path, process.execPath);
    assert.equal(okReport.checks.find((c) => c.id === "engine_codex")?.path, process.execPath);

    signedIn = false;
    const warnReport = await doctor.runReport();
    const agyWarn = warnReport.checks.find((c) => c.id === "engine_agy");
    assert.equal(agyWarn?.status, "warn");
    assert.doesNotMatch(agyWarn?.fixCommand ?? "", /agy auth login/);
  } finally {
    db.sqlite.close();
    fs.rmSync(dbPath, { force: true });
  }
});

test("P2-4 discoverProjectActions 自动发现自定义命令、脚本、package.json 与 Makefile 并忽略越界软链", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-p2-act-"));
  const outsideFile = path.join(os.tmpdir(), `apsis-outside-${Date.now()}.json`);
  fs.writeFileSync(outsideFile, JSON.stringify([{ label: "逃逸命令", command: "id" }]), "utf8");

  try {
    fs.mkdirSync(path.join(dir, ".apsis"), { recursive: true });
    fs.writeFileSync(
      path.join(dir, ".apsis", "commands.json"),
      JSON.stringify([{ label: "一键构建", command: "bash scripts/build.sh" }]),
      "utf8",
    );
    fs.mkdirSync(path.join(dir, "scripts"), { recursive: true });
    fs.writeFileSync(path.join(dir, "scripts", "test.sh"), "#!/bin/sh\necho ok\n", "utf8");
    fs.writeFileSync(
      path.join(dir, "package.json"),
      JSON.stringify({ scripts: { dev: "vite", lint: "eslint ." } }),
      "utf8",
    );
    fs.writeFileSync(path.join(dir, "Makefile"), "build:\n\techo build\n.PHONY: build\n", "utf8");
    // 越界软链/Junction 的 subproject package.json 应被忽略
    if (canCreateFileSymlink()) {
      fs.mkdirSync(path.join(dir, "web"), { recursive: true });
      fs.symlinkSync(outsideFile, path.join(dir, "web", "package.json"));
    } else {
      const outsideWebDir = path.join(os.tmpdir(), `apsis-outside-web-${Date.now()}`);
      fs.mkdirSync(outsideWebDir, { recursive: true });
      fs.writeFileSync(
        path.join(outsideWebDir, "package.json"),
        JSON.stringify({ scripts: { "逃逸命令": "id" } }),
        "utf8",
      );
      createDirectoryLinkSync(outsideWebDir, path.join(dir, "web"));
      try {
        const actions = discoverProjectActions(dir);
        assert.ok(actions.some((a) => a.source === "custom" && a.label === "一键构建"));
        assert.ok(actions.some((a) => a.source === "script" && a.command === "bash scripts/test.sh"));
        assert.ok(actions.some((a) => a.source === "npm" && a.command === "npm run dev"));
        assert.ok(actions.some((a) => a.source === "make" && a.command === "make build"));
        assert.equal(actions.some((a) => a.label.includes("逃逸命令")), false);
        return;
      } finally {
        fs.rmSync(outsideWebDir, { recursive: true, force: true });
      }
    }

    const actions = discoverProjectActions(dir);
    assert.ok(actions.some((a) => a.source === "custom" && a.label === "一键构建"));
    assert.ok(actions.some((a) => a.source === "script" && a.command === "bash scripts/test.sh"));
    assert.ok(actions.some((a) => a.source === "npm" && a.command === "npm run dev"));
    assert.ok(actions.some((a) => a.source === "make" && a.command === "make build"));
    assert.equal(actions.some((a) => a.label === "逃逸命令"), false);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
    fs.rmSync(outsideFile, { force: true });
  }
});

test("P2-4 GitService 分支切换、Stash 暂存/恢复、单文件撤销与非法参数拦截", async () => {
  const repoDir = initTempGitRepo();
  try {
    // 非法分支名拦截
    const badCo = await checkoutBranch({ cwd: repoDir, branch: "--evil", create: true });
    assert.equal(badCo.ok, false);

    // 创建并切换新分支
    const coRes = await checkoutBranch({ cwd: repoDir, branch: "feat/p2-sync", create: true });
    assert.equal(coRes.ok, true);
    if (coRes.ok) assert.equal(coRes.branch, "feat/p2-sync");

    // 改文件 + 新建未跟踪文件，验证 stash push / list / pop
    fs.writeFileSync(path.join(repoDir, "app.ts"), "export const version = 99;\n", "utf8");
    fs.writeFileSync(path.join(repoDir, "temp.txt"), "hello\n", "utf8");

    const pushRes = await stashPush({ cwd: repoDir, message: "p2-wip", includeUntracked: true });
    assert.equal(pushRes.ok, true);
    assert.equal(fs.readFileSync(path.join(repoDir, "app.ts"), "utf8"), "export const version = 1;\n");
    assert.equal(fs.existsSync(path.join(repoDir, "temp.txt")), false);

    const stashes = await listStashes(repoDir);
    assert.equal(stashes.length, 1);
    assert.equal(stashes[0]!.ref, "stash@{0}");

    // 非法 stashRef 拦截
    const badPop = await stashPop({ cwd: repoDir, stashRef: "--index" });
    assert.equal(badPop.ok, false);

    const popRes = await stashPop({ cwd: repoDir, stashRef: "stash@{0}" });
    assert.equal(popRes.ok, true);
    assert.equal(fs.readFileSync(path.join(repoDir, "app.ts"), "utf8"), "export const version = 99;\n");
    assert.equal(fs.existsSync(path.join(repoDir, "temp.txt")), true);

    // 单文件撤销：越界路径拦截 + 已跟踪恢复 + 未跟踪删除
    const badDiscard = await discardFileChanges({ cwd: repoDir, filePath: "../outside.txt" });
    assert.equal(badDiscard.ok, false);

    const revTracked = await discardFileChanges({ cwd: repoDir, filePath: "app.ts" });
    assert.equal(revTracked.ok, true);
    if (revTracked.ok) assert.equal(revTracked.kind, "restored");
    assert.equal(fs.readFileSync(path.join(repoDir, "app.ts"), "utf8"), "export const version = 1;\n");

    const revUntracked = await discardFileChanges({ cwd: repoDir, filePath: "temp.txt" });
    assert.equal(revUntracked.ok, true);
    if (revUntracked.ok) assert.equal(revUntracked.kind, "removed");
    assert.equal(fs.existsSync(path.join(repoDir, "temp.txt")), false);
  } finally {
    fs.rmSync(repoDir, { recursive: true, force: true });
  }
});
