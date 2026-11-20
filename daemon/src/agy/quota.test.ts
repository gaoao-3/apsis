import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import type { AgyAccount } from "./accounts.ts";
import {
  AgyQuotaService,
  endpointsForAuthMethod,
  isTokenFresh,
  mergeQuotaGroups,
  parseFallbackModelsQuota,
  parseLoadCodeAssist,
  parseQuotaSummary,
  readShadowOauthToken,
  resolveProxyUrl,
} from "./quota.ts";

function makeTempDir(prefix: string): { dir: string; cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), prefix));
  return { dir, cleanup: () => fs.rmSync(dir, { recursive: true, force: true }) };
}

function writeShadowOauth(
  homePath: string,
  options: {
    accessToken: string;
    expiryIso: string;
    authMethod?: string;
    email?: string;
  },
): void {
  const dir = path.join(homePath, ".gemini", "antigravity-cli");
  fs.mkdirSync(dir, { recursive: true });
  fs.writeFileSync(
    path.join(dir, "antigravity-oauth-token"),
    JSON.stringify({
      auth_method: options.authMethod ?? "consumer",
      id_token_email: options.email ?? "user@example.com",
      token: {
        access_token: options.accessToken,
        refresh_token: "never-touched-by-keycode",
        expiry: options.expiryIso,
      },
    }),
  );
}

function makeJsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

test("parseQuotaSummary 解析分组、过滤 disabled 并抑制满额未动用窗口的伪重置时间", () => {
  const nowMs = Date.parse("2026-11-19T12:00:00.000Z");
  const fiveHoursLater = new Date(nowMs + 5 * 60 * 60_000).toISOString();
  const twoHoursLater = new Date(nowMs + 2 * 60 * 60_000).toISOString();
  const groups = parseQuotaSummary(
    {
      groups: [
        {
          displayName: "Gemini Models",
          buckets: [
            {
              bucketId: "gemini-5h",
              displayName: "Five Hour Limit",
              window: "5h",
              remainingFraction: 1,
              resetTime: fiveHoursLater,
            },
            {
              bucketId: "gemini-weekly",
              displayName: "Weekly Limit",
              window: "weekly",
              remainingFraction: 0.72,
              resetTime: twoHoursLater,
            },
            {
              bucketId: "gemini-disabled",
              displayName: "Disabled",
              window: "5h",
              remainingFraction: 0,
              disabled: true,
            },
          ],
        },
        {
          displayName: "",
          buckets: [
            {
              bucketId: "3p-5h",
              remainingFraction: 1.5,
              resetTime: fiveHoursLater,
              description: "Bonus window",
            },
          ],
        },
      ],
    },
    nowMs,
  );

  assert.equal(groups.length, 2);
  assert.equal(groups[0]?.displayName, "Gemini Models");
  assert.equal(groups[0]?.buckets.length, 2);
  assert.equal(groups[0]?.buckets[0]?.resetTime, null);
  assert.equal(groups[0]?.buckets[1]?.remainingFraction, 0.72);
  assert.equal(groups[0]?.buckets[1]?.resetTime, twoHoursLater);

  // 未提供组名时按 bucketId 推断；带 description 时不抑制 resetTime；比例钳位到 [0, 1]
  assert.equal(groups[1]?.displayName, "Claude and GPT models");
  assert.equal(groups[1]?.buckets[0]?.remainingFraction, 1);
  assert.equal(groups[1]?.buckets[0]?.resetTime, fiveHoursLater);
});

test("mergeQuotaGroups 主 host 优先，不被备选 host 的陈旧 0% 覆盖", () => {
  const primary = parseQuotaSummary(
    {
      groups: [
        {
          displayName: "Gemini Models",
          buckets: [{ bucketId: "gemini-5h", window: "5h", remainingFraction: 0.95 }],
        },
      ],
    },
    Date.now(),
  );
  const secondary = parseQuotaSummary(
    {
      groups: [
        {
          displayName: "Gemini Models",
          buckets: [
            { bucketId: "gemini-5h", window: "5h", remainingFraction: 0 },
            { bucketId: "gemini-weekly", window: "weekly", remainingFraction: 0.8 },
          ],
        },
        {
          displayName: "Claude and GPT models",
          buckets: [{ bucketId: "3p-5h", window: "5h", remainingFraction: 0.6 }],
        },
      ],
    },
    Date.now(),
  );

  const merged = mergeQuotaGroups(primary, secondary);
  assert.equal(merged.length, 2);
  const gemini = merged.find((g) => g.displayName === "Gemini Models");
  assert.equal(gemini?.buckets.length, 2);
  assert.equal(gemini?.buckets.find((b) => b.bucketId === "gemini-5h")?.remainingFraction, 0.95);
  assert.equal(gemini?.buckets.find((b) => b.bucketId === "gemini-weekly")?.remainingFraction, 0.8);
});

test("parseFallbackModelsQuota 按模型族聚合最低剩余比例", () => {
  const groups = parseFallbackModelsQuota({
    models: {
      "gemini-3.8-flash": {
        modelProvider: "MODEL_PROVIDER_GOOGLE",
        quotaInfo: { remainingFraction: 0.9, resetTime: "2026-11-19T15:00:00Z" },
        weeklyQuotaInfo: { remainingFraction: 0.85 },
      },
      "gemini-3.8-pro": {
        modelProvider: "MODEL_PROVIDER_GOOGLE",
        quotaInfo: { remainingFraction: 0.4, resetTime: "2026-11-19T14:00:00Z" },
      },
      "claude-sonnet-4-6": {
        modelProvider: "MODEL_PROVIDER_ANTHROPIC",
        quotaInfo: { remainingFraction: 0.65 },
      },
      "unknown-model": {
        modelProvider: "MODEL_PROVIDER_OTHER",
        quotaInfo: { remainingFraction: 0.1 },
      },
    },
  });

  assert.equal(groups.length, 2);
  const gemini = groups.find((g) => g.displayName === "Gemini Models");
  assert.equal(gemini?.buckets.find((b) => b.bucketId === "gemini-5h")?.remainingFraction, 0.4);
  assert.equal(gemini?.buckets.find((b) => b.bucketId === "gemini-weekly")?.remainingFraction, 0.85);
  const thirdParty = groups.find((g) => g.displayName === "Claude and GPT models");
  assert.equal(thirdParty?.buckets.find((b) => b.bucketId === "3p-5h")?.remainingFraction, 0.65);
});

test("parseLoadCodeAssist 优先读取 paidTier、projectId 与 credits", () => {
  const info = parseLoadCodeAssist({
    cloudaicompanionProject: "proj-123",
    currentTier: { id: "free", name: "Free" },
    paidTier: {
      id: "g1-pro-tier",
      name: "Google AI Pro",
      availableCredits: [
        {
          creditType: "GOOGLE_ONE_AI",
          creditAmount: "2500",
          minimumCreditAmountForUsage: "50",
        },
      ],
    },
  });

  assert.equal(info.projectId, "proj-123");
  assert.equal(info.planTier, "Google AI Pro");
  assert.equal(info.planTierId, "g1-pro-tier");
  assert.equal(info.credits.length, 1);
  assert.equal(info.credits[0]?.creditAmount, "2500");
});

test("endpointsForAuthMethod 与 token 读取/过期判定", () => {
  assert.deepEqual(endpointsForAuthMethod("consumer"), [
    "https://daily-cloudcode-pa.googleapis.com",
    "https://cloudcode-pa.googleapis.com",
  ]);
  assert.deepEqual(endpointsForAuthMethod("business"), [
    "https://cloudcode-pa.googleapis.com",
    "https://daily-cloudcode-pa.googleapis.com",
  ]);

  const nowMs = Date.parse("2026-11-19T12:00:00.000Z");
  assert.equal(isTokenFresh(nowMs + 120_000, nowMs), true);
  assert.equal(isTokenFresh(nowMs + 30_000, nowMs), false);
  assert.equal(isTokenFresh(null, nowMs), false);

  const tmp = makeTempDir("keycode-token-");
  try {
    writeShadowOauth(tmp.dir, {
      accessToken: "tok-abc",
      expiryIso: "2026-11-19T13:00:00.000Z",
      authMethod: "enterprise",
    });
    const parsed = readShadowOauthToken(tmp.dir);
    assert.equal(parsed?.accessToken, "tok-abc");
    assert.equal(parsed?.authMethod, "enterprise");
    assert.equal(parsed?.expiryMs, Date.parse("2026-11-19T13:00:00.000Z"));
  } finally {
    tmp.cleanup();
  }
});

test("AgyQuotaService 走缓存、落盘重启恢复、401 交由官方 agy 刷新并保留失败前数据", async () => {
  const dataTmp = makeTempDir("keycode-quota-data-");
  const homeTmp = makeTempDir("keycode-quota-home-");
  try {
    let nowMs = Date.parse("2026-11-19T12:00:00.000Z");
    const account: AgyAccount = {
      id: "acct-main",
      email: "main@example.com",
      homePath: homeTmp.dir,
      tokenUpdatedAt: new Date(nowMs).toISOString(),
    };

    // 初始写入一个刚要过期的 token，验证刷新回调会被调用
    writeShadowOauth(homeTmp.dir, {
      accessToken: "expired-token",
      expiryIso: new Date(nowMs - 1_000).toISOString(),
    });

    let refreshCalls = 0;
    let fetchCalls = 0;
    let failAll = false;

    const service = new AgyQuotaService({
      dataDir: dataTmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
      ttlMs: 120_000,
      refreshTokenImpl: async (homePath) => {
        refreshCalls++;
        writeShadowOauth(homePath, {
          accessToken: `fresh-token-${refreshCalls}`,
          expiryIso: new Date(nowMs + 3_600_000).toISOString(),
        });
      },
      fetchImpl: async (url, init) => {
        fetchCalls++;
        const authHeader = (init?.headers as Record<string, string> | undefined)?.Authorization;
        if (failAll) {
          return makeJsonResponse({ error: "forbidden" }, 403);
        }
        // 首次刷新后模拟一次 401，验证自动二次交由 agy 刷新并重试
        if (authHeader === "Bearer fresh-token-1") {
          return makeJsonResponse({ error: "unauthorized" }, 401);
        }
        if (url.endsWith(":loadCodeAssist")) {
          return makeJsonResponse({
            cloudaicompanionProject: "proj-live",
            paidTier: { id: "g1-pro-tier", name: "Google AI Pro" },
          });
        }
        if (url.includes("daily-cloudcode-pa") && url.endsWith(":retrieveUserQuotaSummary")) {
          return makeJsonResponse({
            groups: [
              {
                displayName: "Gemini Models",
                buckets: [{ bucketId: "gemini-5h", window: "5h", remainingFraction: 0.88 }],
              },
            ],
          });
        }
        return makeJsonResponse({ groups: [] });
      },
    });

    // 并发两次请求应共享 inFlight
    const [q1, q2] = await Promise.all([
      service.queryAccount(account, false),
      service.queryAccount(account, false),
    ]);
    assert.equal(refreshCalls, 2);
    assert.equal(q1.error, null);
    assert.equal(q1.planTier, "Google AI Pro");
    assert.equal(q1.groups[0]?.buckets[0]?.remainingFraction, 0.88);
    assert.deepEqual(q1, q2);

    const callsAfterFirst = fetchCalls;
    // TTL 内再次查询直接命中缓存，不发网络请求
    const cached = await service.queryAccount(account, false);
    assert.equal(fetchCalls, callsAfterFirst);
    assert.equal(cached.groups[0]?.buckets[0]?.remainingFraction, 0.88);

    // 模拟进程重启后仍能读回落盘缓存
    const reloaded = new AgyQuotaService({
      dataDir: dataTmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
    });
    assert.equal(reloaded.getCached("acct-main")?.planTier, "Google AI Pro");

    // 强制刷新遇 403：保留上次成功 groups，同时记录可读错误
    failAll = true;
    nowMs += 10_000;
    const failed = await service.queryAccount(account, true);
    assert.match(failed.error ?? "", /无权访问额度接口/);
    assert.equal(failed.groups.length, 1);
    assert.equal(failed.groups[0]?.buckets[0]?.remainingFraction, 0.88);
  } finally {
    dataTmp.cleanup();
    homeTmp.cleanup();
  }
});

test("AgyQuotaService 在 retrieveUserQuotaSummary 为空时自动降级到 fetchAvailableModels", async () => {
  const dataTmp = makeTempDir("keycode-quota-fb-data-");
  const homeTmp = makeTempDir("keycode-quota-fb-home-");
  try {
    const nowMs = Date.parse("2026-11-19T12:00:00.000Z");
    const account: AgyAccount = {
      id: "acct-fb",
      email: "fb@example.com",
      homePath: homeTmp.dir,
      tokenUpdatedAt: new Date(nowMs).toISOString(),
    };
    writeShadowOauth(homeTmp.dir, {
      accessToken: "ok-token",
      expiryIso: new Date(nowMs + 3_600_000).toISOString(),
    });

    const service = new AgyQuotaService({
      dataDir: dataTmp.dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
      fetchImpl: async (url) => {
        if (url.endsWith(":loadCodeAssist")) {
          return makeJsonResponse({ cloudaicompanionProject: "p1" });
        }
        if (url.endsWith(":retrieveUserQuotaSummary")) {
          return makeJsonResponse({ error: "not found" }, 404);
        }
        if (url.includes("daily-cloudcode-pa") && url.endsWith(":fetchAvailableModels")) {
          return makeJsonResponse({
            models: {
              "claude-opus-4-6-thinking": {
                modelProvider: "MODEL_PROVIDER_ANTHROPIC",
                quotaInfo: { remainingFraction: 0.55 },
              },
            },
          });
        }
        return makeJsonResponse({});
      },
    });

    const quota = await service.queryAccount(account, true);
    assert.equal(quota.error, null);
    assert.equal(quota.groups.length, 1);
    assert.equal(quota.groups[0]?.displayName, "Claude and GPT models");
    assert.equal(quota.groups[0]?.buckets[0]?.remainingFraction, 0.55);
  } finally {
    dataTmp.cleanup();
    homeTmp.cleanup();
  }
});

test("resolveProxyUrl 按渠道 env → 进程 env → agy wrapper 脚本顺序解析代理", () => {
  const binTmp = makeTempDir("keycode-quota-proxy-");
  try {
    const wrapperPath = path.join(binTmp.dir, "agy");
    fs.writeFileSync(
      wrapperPath,
      [
        "#!/bin/sh",
        ': "${AGY_PROXY:=http://127.0.0.1:7890}"',
        'HTTPS_PROXY="$AGY_PROXY"; export HTTPS_PROXY',
        'exec /bin/true "$@"',
      ].join("\n"),
    );

    assert.equal(
      resolveProxyUrl(
        { binPath: "agy", env: { HTTPS_PROXY: "http://127.0.0.1:8888" } },
        { HTTPS_PROXY: "http://127.0.0.1:9999", PATH: binTmp.dir },
      ),
      "http://127.0.0.1:8888/",
    );

    assert.equal(
      resolveProxyUrl(
        { binPath: "agy", env: {} },
        { HTTPS_PROXY: "http://127.0.0.1:9999", PATH: binTmp.dir },
      ),
      "http://127.0.0.1:9999/",
    );

    assert.equal(
      resolveProxyUrl({ binPath: "agy", env: {} }, { PATH: binTmp.dir }),
      "http://127.0.0.1:7890/",
    );

    assert.equal(
      resolveProxyUrl({ binPath: wrapperPath, env: {} }, {}),
      "http://127.0.0.1:7890/",
    );
  } finally {
    binTmp.cleanup();
  }
});
