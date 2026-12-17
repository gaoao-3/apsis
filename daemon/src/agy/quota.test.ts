import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import type { AgyAccount } from "./accounts.ts";
import {
  AgyQuotaService,
  DEFAULT_QUOTA_REFRESH_MINUTES,
  calibrateAgyUsageMarkdown,
  isAgyAcpUsageMarkdown,
  normalizeQuotaRefreshIntervalMinutes,
  parseAgyAcpUsageMarkdown,
  parseAgyUsage,
  parseAgyUsageJsonOutput,
  parseAgyUsageOutput,
} from "./quota.ts";

function makeTempDir(): { readonly dir: string; readonly cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-agy-quota-"));
  return {
    dir,
    cleanup: () => fs.rmSync(dir, { recursive: true, force: true }),
  };
}

function makeAccount(dir: string, id: string, email: string): AgyAccount {
  const homePath = path.join(dir, "accounts", id);
  fs.mkdirSync(homePath, { recursive: true });
  return {
    id,
    email,
    homePath,
    tokenUpdatedAt: new Date().toISOString(),
  };
}

test("parseAgyUsageOutput 解析 Tab 管道输出、过滤 1970 哨兵时间并按 5h 优先排序", () => {
  const nowMs = Date.parse("2026-12-04T03:00:00Z");
  const stdout = [
    "Gemini Models\tWeekly Limit Remaining\t66%\t2026-12-08T06:04:08Z",
    "Gemini Models\tFive Hour Limit Remaining\t97%\t2026-12-04T06:51:48Z",
    "Claude and GPT models\tWeekly Limit Remaining\t87%\t2026-12-08T05:17:46Z",
    "Claude and GPT models\tFive Hour Limit Remaining\t100%\t1970-01-01T00:00:00Z",
  ].join("\n");

  const groups = parseAgyUsageOutput(stdout, nowMs);
  assert.equal(groups.length, 2);

  const gemini = groups[0]!;
  assert.equal(gemini.displayName, "Gemini Models");
  assert.equal(gemini.buckets.length, 2);
  assert.equal(gemini.buckets[0]!.window, "5h");
  assert.equal(gemini.buckets[0]!.remainingFraction, 0.97);
  assert.equal(gemini.buckets[0]!.resetTime, "2026-12-04T06:51:48.000Z");
  assert.equal(gemini.buckets[1]!.window, "weekly");
  assert.equal(gemini.buckets[1]!.remainingFraction, 0.66);

  const claude = groups[1]!;
  assert.equal(claude.displayName, "Claude and GPT models");
  assert.equal(claude.buckets[0]!.window, "5h");
  assert.equal(claude.buckets[0]!.remainingFraction, 1);
  // 1970-01-01 哨兵值必须清洗为 null
  assert.equal(claude.buckets[0]!.resetTime, null);
  assert.equal(claude.buckets[1]!.window, "weekly");
  assert.equal(claude.buckets[1]!.remainingFraction, 0.87);
});

test("parseAgyUsageOutput 兼容 TTY 多空格对齐、Quota 标题、旋转进度条与 CST 时间", () => {
  const nowMs = Date.parse("2026-12-04T03:00:00Z");
  const stdout = [
    "\r⠋ Fetching usage...\rQuota:",
    "Gemini Models          Weekly Limit Remaining     66%   2026-12-08 14:04 CST",
    "Gemini Models          Five Hour Limit Remaining  100%  1970-01-01 08:00 CST",
  ].join("\n");

  const groups = parseAgyUsageOutput(stdout, nowMs);
  assert.equal(groups.length, 1);
  assert.equal(groups[0]!.buckets[0]!.window, "5h");
  assert.equal(groups[0]!.buckets[0]!.resetTime, null);
  assert.equal(groups[0]!.buckets[1]!.window, "weekly");
  assert.equal(groups[0]!.buckets[1]!.resetTime, "2026-12-08T06:04:00.000Z");
});

test("AgyQuotaService 走官方 /usage、支持 30 分钟缓存、被动套餐记录、落盘恢复与失败保旧值", async () => {
  const tmp = makeTempDir();
  try {
    const account = makeAccount(tmp.dir, "acct-ultra", "ultra@example.com");
    let nowMs = Date.parse("2026-12-04T03:00:00Z");
    let calls = 0;
    let shouldFail = false;

    const service = new AgyQuotaService({
      dataDir: tmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
      runUsageImpl: async () => {
        calls += 1;
        if (shouldFail) throw new Error("not logged in");
        return [
          "Gemini Models\tFive Hour Limit Remaining\t88%\t2026-12-04T07:00:00Z",
          "Gemini Models\tWeekly Limit Remaining\t70%\t2026-12-10T00:00:00Z",
        ].join("\n");
      },
    });

    // ACP 握手阶段被动记录套餐等级，零额外请求
    service.recordPlanTier(account.id, "Google AI Ultra", "g1-ultra-lite-tier");
    assert.equal(calls, 0);
    assert.equal(service.getCached(account.id)?.planTier, "Google AI Ultra");

    // 首次查询走官方 /usage，保留已有 planTier
    const first = await service.queryAccount(account);
    assert.equal(calls, 1);
    assert.equal(first.error, null);
    assert.equal(first.planTier, "Google AI Ultra");
    assert.equal(first.planTierId, "g1-ultra-lite-tier");
    assert.equal(first.groups[0]!.buckets[0]!.remainingFraction, 0.88);

    // 20 分钟内命中 30 分钟缓存，不再调用 /usage
    nowMs += 20 * 60_000;
    const cached = await service.queryAccount(account);
    assert.equal(calls, 1);
    assert.equal(cached.groups[0]!.buckets[0]!.remainingFraction, 0.88);

    // 重启后从 agy-quota-cache.json 完整恢复
    const reloaded = new AgyQuotaService({
      dataDir: tmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
      runUsageImpl: async () => {
        throw new Error("should not be called when cache is warm");
      },
    });
    assert.equal(reloaded.getCached(account.id)?.planTier, "Google AI Ultra");
    assert.equal(reloaded.getCached(account.id)?.groups[0]!.buckets[0]!.remainingFraction, 0.88);

    // 强制刷新失败时保留上次成功拿到的套餐与分组数据
    shouldFail = true;
    const failed = await service.queryAccount(account, true);
    assert.equal(calls, 2);
    assert.equal(failed.error, "登录态已过期，请重新登录该账号");
    assert.equal(failed.planTier, "Google AI Ultra");
    assert.equal(failed.groups[0]!.buckets[0]!.remainingFraction, 0.88);
  } finally {
    tmp.cleanup();
  }
});

test("AgyQuotaService.queryAll 严格串行执行，避免多账号同 IP 并发突发", async () => {
  const tmp = makeTempDir();
  try {
    const a1 = makeAccount(tmp.dir, "acct-1", "a1@example.com");
    const a2 = makeAccount(tmp.dir, "acct-2", "a2@example.com");
    let active = 0;
    let maxActive = 0;
    const order: string[] = [];

    const service = new AgyQuotaService({
      dataDir: tmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      runUsageImpl: async (homePath) => {
        active += 1;
        maxActive = Math.max(maxActive, active);
        order.push(path.basename(homePath));
        await new Promise((r) => setTimeout(r, 15));
        active -= 1;
        return "Gemini Models\tFive Hour Limit Remaining\t95%\t1970-01-01T00:00:00Z";
      },
    });

    const results = await service.queryAll([a1, a2], true);
    assert.equal(results.length, 2);
    assert.equal(maxActive, 1);
    assert.deepEqual(order, ["acct-1", "acct-2"]);
  } finally {
    tmp.cleanup();
  }
});

test("AgyQuotaService 支持默认 30 分钟与自由设置刷新间隔、落盘持久化及动态 TTL", async () => {
  assert.equal(DEFAULT_QUOTA_REFRESH_MINUTES, 30);
  assert.equal(normalizeQuotaRefreshIntervalMinutes(0), 0);
  assert.equal(normalizeQuotaRefreshIntervalMinutes(-5), 0);
  assert.equal(normalizeQuotaRefreshIntervalMinutes(2), 5);
  assert.equal(normalizeQuotaRefreshIntervalMinutes(45), 45);
  assert.equal(normalizeQuotaRefreshIntervalMinutes(9999), 720);
  assert.equal(normalizeQuotaRefreshIntervalMinutes("bad"), 30);

  const tmp = makeTempDir();
  try {
    const account = makeAccount(tmp.dir, "acct-ttl", "ttl@example.com");
    let now = Date.parse("2026-12-07T00:00:00Z");
    let calls = 0;

    const service = new AgyQuotaService({
      dataDir: tmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => now,
      runUsageImpl: async () => {
        calls += 1;
        return "Gemini Models\tFive Hour Limit Remaining\t90%\t1970-01-01T00:00:00Z";
      },
    });

    assert.equal(service.getRefreshIntervalMinutes(), 30);
    await service.queryAccount(account, false);
    assert.equal(calls, 1);

    // 10 分钟后按默认 30 分钟 TTL 命中缓存
    now += 10 * 60_000;
    await service.queryAccount(account, false);
    assert.equal(calls, 1);

    // 改为 5 分钟后，10 分钟前的缓存立即失效并重新刷新
    assert.equal(service.setRefreshIntervalMinutes(5), 5);
    await service.queryAccount(account, false);
    assert.equal(calls, 2);

    // 重启后恢复持久化的 5 分钟设置
    const reloaded = new AgyQuotaService({
      dataDir: tmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
    });
    assert.equal(reloaded.getRefreshIntervalMinutes(), 5);
  } finally {
    tmp.cleanup();
  }
});

test("AgyQuotaService 识别 Verify your account / Eligibility check failed 为受限错误", async () => {
  const tmp = makeTempDir();
  try {
    const account = makeAccount(tmp.dir, "acct-verify", "verify@example.com");
    const service = new AgyQuotaService({
      dataDir: tmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      runUsageImpl: async () => {
        throw new Error(
          "Eligibility check failed: Your current account is not eligible for Antigravity. Verify your account to continue.",
        );
      },
    });
    const res = await service.queryAccount(account, true);
    assert.equal(res.error, "账号需要验证或暂不可用（Verify your account to continue）");
  } finally {
    tmp.cleanup();
  }
});

test("parseAgyUsageJsonOutput 解析 agy usage --json 的浮点比例、window 与官方说明", () => {
  const nowMs = Date.parse("2026-12-12T12:00:00Z");
  const stdout = JSON.stringify({
    conversation_id: "",
    status: "SUCCESS",
    response: "Gemini Models\tWeekly Limit Remaining\t82%\t2026-12-18T10:23:00Z\n",
    command: {
      name: "usage",
      data: {
        description: "Within each group, models share a weekly limit and a 5-hour limit.",
        groups: [
          {
            name: "Gemini Models",
            description: "Models within this group: Gemini 4 Neon",
            buckets: [
              {
                id: "gemini-weekly",
                name: "Weekly Limit Remaining",
                description: "You have used some of your weekly limit.",
                window: "weekly",
                remaining_fraction: 0.8152941465377808,
                reset_time: "2026-12-18T10:23:00Z",
              },
              {
                id: "gemini-5h",
                name: "Five Hour Limit Remaining",
                window: "5h",
                remaining_fraction: 1,
                reset_time: "2026-12-12T12:54:43Z",
              },
            ],
          },
          {
            name: "Claude and GPT models",
            buckets: [
              { id: "3p-weekly", name: "Weekly Limit Remaining", window: "weekly", remaining_fraction: 1 },
            ],
          },
        ],
      },
    },
  });

  const groups = parseAgyUsageJsonOutput(stdout, nowMs);
  assert.equal(groups.length, 2);
  const gemini = groups[0]!;
  assert.equal(gemini.displayName, "Gemini Models");
  assert.equal(gemini.description, "Models within this group: Gemini 4 Neon");
  // 5h 优先于 weekly
  assert.equal(gemini.buckets[0]!.window, "5h");
  const weekly = gemini.buckets[1]!;
  assert.equal(weekly.bucketId, "gemini-models-weekly");
  assert.equal(weekly.displayName, "Weekly Limit Remaining");
  assert.ok(Math.abs(weekly.remainingFraction - 0.8152941465377808) < 1e-12);
  assert.equal(weekly.resetTime, "2026-12-18T10:23:00.000Z");
  assert.equal(weekly.description, "You have used some of your weekly limit.");

  // 缺 reset_time 的满额窗口不能报倒计时
  assert.equal(groups[1]!.buckets[0]!.resetTime, null);
  assert.equal(groups[1]!.description, null);
});

test("parseAgyUsageJsonOutput 对非 JSON 或结构缺失返回空数组", () => {
  const nowMs = Date.parse("2026-12-12T12:00:00Z");
  assert.deepEqual(parseAgyUsageJsonOutput("Gemini Models\tWeekly\t82%\t-\n", nowMs), []);
  assert.deepEqual(parseAgyUsageJsonOutput('{"status":"SUCCESS"}', nowMs), []);
  assert.deepEqual(parseAgyUsageJsonOutput("{broken", nowMs), []);
});

test("parseAgyUsage 优先结构化 JSON，回落旧的制表符文本", () => {
  const nowMs = Date.parse("2026-12-12T12:00:00Z");
  const fromJson = parseAgyUsage(
    JSON.stringify({
      command: {
        name: "usage",
        data: {
          groups: [
            { name: "Gemini Models", buckets: [{ name: "Weekly Limit Remaining", window: "weekly", remaining_fraction: 0.5 }] },
          ],
        },
      },
    }),
    nowMs,
  );
  assert.equal(fromJson.length, 1);
  assert.equal(fromJson[0]!.buckets[0]!.remainingFraction, 0.5);

  const fromText = parseAgyUsage("Gemini Models\tWeekly Limit Remaining\t66%\t2026-12-18T10:23:00Z\n", nowMs);
  assert.equal(fromText.length, 1);
  assert.ok(Math.abs(fromText[0]!.buckets[0]!.remainingFraction - 0.66) < 1e-9);
});

test("parseAgyAcpUsageMarkdown 与 recordAcpUsageMarkdown 解析原生 /usage 响应并刷新缓存", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-quota-acp-md-"));
  const nowMs = Date.parse("2026-12-17T04:00:00Z");
  const sample = [
    "### Session",
    "- Context: 12400 / 1048576 tokens (1%)",
    "- Total tokens: 12400",
    "",
    "### Quota",
    "- **Gemini Models**",
    "  - Weekly Limit Remaining: 68% (resets 2026-12-20 11:23 CST)",
    "  - Five Hour Limit Remaining: 99% (resets 2026-12-17 17:42 CST)",
    "- **Claude and GPT models**",
    "  - Weekly Limit Remaining: 100%",
    "  - Five Hour Limit Remaining: 100%",
  ].join("\n");

  try {
    const groups = parseAgyAcpUsageMarkdown(sample, nowMs);
    assert.equal(groups.length, 2);
    assert.equal(groups[0]!.displayName, "Gemini Models");
    assert.equal(groups[0]!.buckets[0]!.window, "5h");
    assert.ok(Math.abs(groups[0]!.buckets[0]!.remainingFraction - 0.99) < 1e-9);
    assert.equal(groups[0]!.buckets[0]!.resetTime, "2026-12-17T09:42:00.000Z");
    assert.equal(groups[0]!.buckets[1]!.window, "weekly");
    assert.ok(Math.abs(groups[0]!.buckets[1]!.remainingFraction - 0.68) < 1e-9);
    assert.equal(groups[0]!.buckets[1]!.resetTime, "2026-12-20T03:23:00.000Z");

    const svc = new AgyQuotaService({
      dataDir: dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
    });
    const recorded = svc.recordAcpUsageMarkdown("acc-1", sample);
    assert.ok(recorded);
    assert.equal(svc.getCached("acc-1")?.groups.length, 2);
    assert.equal(svc.getCached("acc-1")?.error, null);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("calibrateAgyUsageMarkdown 校准 Session 实测窗口与冷启动归零并原样保留 Quota", () => {
  const coldRaw = [
    "### Session",
    "- Context: 0 / 1048576 tokens (0%)",
    "- Total tokens: 0",
    "",
    "### Quota",
    "- **Gemini Models**",
    "  - Weekly Limit Remaining: 68% (resets 2026-12-20 11:23 CST)",
    "  - Five Hour Limit Remaining: 99% (resets 2026-12-17 17:42 CST)",
  ].join("\n");

  assert.equal(isAgyAcpUsageMarkdown(coldRaw), true);
  assert.equal(isAgyAcpUsageMarkdown("普通文本，不含 Quota"), false);

  const calibrated = calibrateAgyUsageMarkdown(coldRaw, {
    contextTokens: 363_000,
    effectiveContextWindow: 512_000,
    cumulativeTokens: 10_581_503,
  });

  assert.equal(
    calibrated,
    [
      "### Session",
      "- Context: 363000 / 512000 tokens (71%)",
      "- Model window: 1048576 tokens",
      "- Total tokens: 10581503",
      "",
      "### Quota",
      "- **Gemini Models**",
      "  - Weekly Limit Remaining: 68% (resets 2026-12-20 11:23 CST)",
      "  - Five Hour Limit Remaining: 99% (resets 2026-12-17 17:42 CST)",
    ].join("\n"),
  );

  // 幂等性：重复校准不会生成重复的 Model window 行
  const again = calibrateAgyUsageMarkdown(calibrated, {
    contextTokens: 363_000,
    effectiveContextWindow: 512_000,
    cumulativeTokens: 10_581_503,
  });
  assert.equal(again, calibrated);

  // 活跃会话已有非零上下文时保留实时用量，仅按 Claude 840K 有效窗口重算占比
  const liveRaw = [
    "### Session",
    "- Context: 420000 / 1000000 tokens (42%)",
    "- Total tokens: 850000",
    "",
    "### Quota",
    "- **Claude and GPT models**",
    "  - Five Hour Limit Remaining: 100%",
  ].join("\n");
  const claudeCalibrated = calibrateAgyUsageMarkdown(liveRaw, {
    contextTokens: 100_000,
    effectiveContextWindow: 840_000,
    cumulativeTokens: 2_000_000,
  });
  assert.ok(claudeCalibrated.includes("- Context: 420000 / 840000 tokens (50%)"));
  assert.ok(claudeCalibrated.includes("- Model window: 1000000 tokens"));
  assert.ok(claudeCalibrated.includes("- Total tokens: 850000"));
  assert.ok(claudeCalibrated.includes("- **Claude and GPT models**"));

  // 非 /usage 文本原样透传
  assert.equal(
    calibrateAgyUsageMarkdown("hello world", { contextTokens: 1000, effectiveContextWindow: 512_000 }),
    "hello world",
  );
});
