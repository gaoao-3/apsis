import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import type { AgyCapabilitiesOverview } from "../agy/AgyCapabilitiesService.ts";
import { AgyQuotaService, parseHubQuotaResponse } from "../agy/quota.ts";
import {
  buildMarketplaceCatalogPayload,
  HubCapabilitiesBridge,
  mergeHubCapabilitiesData,
} from "./HubCapabilitiesBridge.ts";
import type { HubConnectClient } from "./HubConnectClient.ts";

test("parseHubQuotaResponse parses 8-decimal fractions, tier credits and deduplicated model families", () => {
  const now = Date.parse("2026-12-25T17:00:00Z");
  const quota = parseHubQuotaResponse({
    accountId: "acc-1",
    requestedAtMs: now,
    latencyMs: 59,
    quotaSummary: {
      response: {
        groups: [
          {
            displayName: "Gemini Models",
            description: "Models within this group: Gemini Neon, Gemini Helium",
            buckets: [
              {
                bucketId: "gemini-weekly",
                displayName: "Weekly Limit Remaining",
                window: "weekly",
                remainingFraction: 0.95718753,
                resetTime: "2026-12-27T03:23:02Z",
              },
              {
                bucketId: "gemini-5h",
                displayName: "Five Hour Limit Remaining",
                window: "5h",
                remainingFraction: 0.93010765,
                resetTime: "2026-12-25T18:25:01Z",
              },
            ],
          },
          {
            displayName: "Claude and GPT models",
            buckets: [
              {
                bucketId: "3p-weekly",
                displayName: "Weekly Limit Remaining",
                window: "weekly",
                remainingFraction: 1,
              },
            ],
          },
        ],
      },
    },
    userStatus: {
      userStatus: {
        userTier: {
          id: "g1-ultra",
          name: "Google AI Ultra",
          availableCredits: [{ creditType: "GOOGLE_ONE_AI", minimumCreditAmountForUsage: "50" }],
        },
        planStatus: {
          planInfo: { planName: "Pro" },
          availablePromptCredits: 500,
          availableFlowCredits: 100,
        },
        cascadeModelConfigData: {
          clientModelConfigs: [
            {
              label: "Gemini Neon (High)",
              modelId: "gemini-4-neon-high",
              tagTitle: "New",
              quotaInfo: { remainingFraction: 0.8251, resetTime: "2026-12-25T18:25:01Z" },
            },
            {
              label: "Gemini Neon (Medium)",
              modelId: "gemini-4-neon-medium",
              tagTitle: "New",
              quotaInfo: { remainingFraction: 0.8251, resetTime: "2026-12-25T18:25:01Z" },
            },
            {
              label: "Claude Opus 5.5 (High)",
              modelId: "claude-opus-5-5-high",
              quotaInfo: { remainingFraction: 1 },
            },
          ],
        },
      },
    },
  });

  assert.ok(quota);
  assert.equal(quota.source, "hub");
  assert.equal(quota.latencyMs, 59);
  assert.equal(quota.planTier, "Google AI Ultra");
  assert.equal(quota.planName, "Pro");
  assert.equal(quota.availablePromptCredits, 500);
  assert.equal(quota.availableFlowCredits, 100);
  assert.equal(quota.groups.length, 2);
  // 5h window is sorted before weekly consistently across Hub and CLI
  assert.equal(quota.groups[0]!.buckets[0]!.window, "5h");
  assert.equal(quota.groups[0]!.buckets[0]!.remainingFraction, 0.93010765);
  assert.equal(quota.groups[0]!.buckets[1]!.window, "weekly");
  assert.equal(quota.groups[0]!.buckets[1]!.remainingFraction, 0.95718753);
  assert.equal(quota.groups[1]!.buckets[0]!.resetTime, null);
  // Deduplicates Neon High & Medium into single Gemini Neon family entry
  assert.equal(quota.modelQuotas?.length, 2);
  assert.equal(quota.modelQuotas?.[0]?.label, "Gemini Neon");
  assert.equal(quota.modelQuotas?.[0]?.tagTitle, "New");
});

test("mergeHubCapabilitiesData enriches MCP runtime health, plugin metadata and permission preset", () => {
  const baseOverview: AgyCapabilitiesOverview = {
    cliVersion: "1.6.2",
    homePath: "/home/test",
    workspacePath: "/work",
    mcpServers: [
      {
        name: "codegraph",
        transport: "stdio",
        commandOrUrl: "codegraph",
        args: [],
        enabled: true,
        envKeys: [],
        source: "global",
        readOnly: false,
      },
      {
        name: "cloudflare",
        transport: "plugin",
        commandOrUrl: "",
        args: [],
        enabled: true,
        envKeys: [],
        source: "plugin:cloudflare",
        readOnly: true,
      },
    ],
    plugins: [
      {
        name: "cloudflare",
        enabled: true,
        version: "1.0.4",
        source: "local",
        path: "/home/test/.gemini/config/plugins/cloudflare",
        skills: ["workers"],
        rules: [],
        mcpServers: ["cloudflare"],
        hooks: [],
      },
    ],
    customizations: [],
    storage: {
      dataDir: "/home/test/.gemini/antigravity-cli",
      totalBytes: 0,
      conversationCount: 0,
      subagentCount: 0,
      topConversations: [],
    },
  };

  const merged = mergeHubCapabilitiesData(baseOverview, {
    mcpStates: {
      states: [
        {
          spec: { serverName: "codegraph", customizationScope: "CUSTOMIZATION_SCOPE_USER_GLOBAL" },
          status: "MCP_SERVER_STATUS_ERROR",
          error: "\"codegraph\" is not installed or not on PATH",
          tools: [],
          toolErrors: ["connection refused"],
        },
        {
          spec: { serverName: "cloudflare_cloudflare", pluginName: "cloudflare" },
          status: "MCP_SERVER_STATUS_READY",
          serverInfo: { name: "cloudflare-api", version: "0.1.0" },
          tools: [{ name: "docs" }, { name: "search" }],
          toolErrors: [],
        },
      ],
    },
    allPlugins: {
      plugins: [
        {
          name: "cloudflare",
          displayName: "Cloudflare",
          description: "Deploy Workers",
          version: "1.0.4",
          logo: "https://example.com/cf.svg",
          installedFrom: { id: "antigravity-plugins-partners/plugin/cloudflare" },
        },
        {
          name: "swarm",
          displayName: "Swarm",
          isBuiltin: true,
          path: "/builtin/swarm",
          sidecars: [{ name: "monitor" }],
        },
      ],
    },
    pluginUpdates: {
      updates: [{ customizationId: "antigravity-plugins-partners/plugin/cloudflare", latestVersion: "1.0.5" }],
    },
    permissionSettings: {
      globalPreset: "AGENT_PERMISSION_PRESET_TURBO",
    },
  });

  assert.equal(merged.hubConnected, true);
  assert.equal(merged.hubPermissionPreset, "AGENT_PERMISSION_PRESET_TURBO");

  const cg = merged.mcpServers.find((m) => m.name === "codegraph");
  assert.equal(cg?.runtimeStatus, "error");
  assert.deepEqual(cg?.toolErrors, [
    "\"codegraph\" is not installed or not on PATH",
    "connection refused",
  ]);

  const cfMcp = merged.mcpServers.find((m) => m.name === "cloudflare");
  assert.equal(cfMcp?.runtimeStatus, "ready");
  assert.equal(cfMcp?.toolsCount, 2);
  assert.equal(cfMcp?.serverVersion, "0.1.0");

  const cfPlugin = merged.plugins.find((p) => p.name === "cloudflare");
  assert.equal(cfPlugin?.displayName, "Cloudflare");
  assert.equal(cfPlugin?.updateAvailableVersion, "1.0.5");

  const swarm = merged.plugins.find((p) => p.name === "swarm");
  assert.equal(swarm?.isBuiltin, true);
  assert.equal(swarm?.sidecarsCount, 1);
});

test("readMcpResourcePreview resolves sidecar://swarm/... URIs to parsed metadata", async () => {
  const bridge = new HubCapabilitiesBridge();
  const preview = await bridge.readMcpResourcePreview(null, {
    serverName: "swarm",
    uri: "sidecar://swarm/open_board?tab=board&channel=ui&seq=9",
  });
  assert.equal(preview.source, "metadata");
  assert.equal(preview.name, "Swarm Board");
  assert.equal(preview.mimeType, "application/json");
  const parsed = JSON.parse(preview.content ?? "{}") as { valid?: boolean; tab?: string; channel?: string; seq?: number };
  assert.equal(parsed.valid, true);
  assert.equal(parsed.tab, "board");
  assert.equal(parsed.channel, "ui");
  assert.equal(parsed.seq, 9);
});

test("buildMarketplaceCatalogPayload sorts updateable/featured/installed and marks OAuth hints", () => {
  const catalog = buildMarketplaceCatalogPayload({
    searchRes: {
      groups: [
        { id: "google-workspace", displayName: "Google Workspace", memberIds: ["official/plugin/gmail"] },
        { id: "developer-tools", displayName: "Developer Tools", memberIds: ["partners/plugin/context7"] },
      ],
      customizations: [
        {
          id: "official/plugin/gmail",
          marketplace: "antigravity-plugins-official",
          displayName: "Gmail",
          description: "Email",
          version: "0.0.10",
        },
        {
          id: "partners/plugin/context7",
          marketplace: "antigravity-plugins-partners",
          displayName: "Context7",
          description: "Docs lookup",
          version: "1.0.2",
        },
      ],
    },
    featuredRes: {
      featured: [{ id: "featured", memberIds: ["partners/plugin/context7"] }],
    },
    updatesRes: {},
    installedRes: {
      plugins: [
        {
          name: "context7",
          version: "1.0.1",
          installedFrom: { id: "partners/plugin/context7" },
        },
      ],
    },
    customRes: {},
    fetchedAt: "2026-12-25T17:00:00Z",
  });

  assert.equal(catalog.totalCount, 2);
  assert.equal(catalog.items[0]!.id, "partners/plugin/context7");
  assert.equal(catalog.items[0]!.featured, true);
  assert.equal(catalog.items[0]!.installed, true);
  assert.equal(catalog.items[0]!.updateAvailable, true);
  assert.equal(catalog.items[0]!.requiresOAuthHint, false);

  assert.equal(catalog.items[1]!.id, "official/plugin/gmail");
  assert.equal(catalog.items[1]!.requiresOAuthHint, true);
});

test("HubCapabilitiesBridge refuses builtin uninstall and rejects unknown permission preset", async () => {
  const bridge = new HubCapabilitiesBridge();
  const fakeClient = {
    getAllPlugins: async () => ({ plugins: [{ name: "swarm", isBuiltin: true }] }),
    deletePlugin: async () => ({}),
    updatePermissionSettings: async () => ({}),
  } as unknown as HubConnectClient;

  await assert.rejects(() => bridge.uninstallPlugin(fakeClient, "swarm"), /内置插件/);
  await assert.rejects(() => bridge.updateGlobalPermissionPreset(fakeClient, "INVALID_PRESET"), /不支持的权限预设/);
});

test("AgyQuotaService.refreshHubMatchedAccountsIfStale refreshes only stale Hub accounts and never runs CLI", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-hub-quota-test-"));
  let nowMs = Date.parse("2026-12-26T00:00:00Z");
  let cliCalls = 0;
  let hubCalls = 0;
  try {
    const service = new AgyQuotaService({
      dataDir: dir,
      resolveRuntime: () => ({ binPath: "agy", env: {} }),
      nowImpl: () => nowMs,
      runUsageImpl: async () => {
        cliCalls++;
        return "";
      },
      queryHubQuotaImpl: async (acct) => {
        hubCalls++;
        if (acct.id !== "host-1") return null;
        return {
          accountId: acct.id,
          planTier: "Google AI Ultra",
          planTierId: "g1-ultra",
          projectId: null,
          groups: [
            {
              displayName: "Gemini Models",
              description: null,
              buckets: [
                {
                  bucketId: "g-5h",
                  displayName: "Five Hour Limit Remaining",
                  window: "5h",
                  remainingFraction: 0.99,
                  resetTime: null,
                  description: null,
                },
              ],
            },
          ],
          credits: [],
          checkedAt: new Date(nowMs).toISOString(),
          error: null,
          source: "hub",
          latencyMs: 12,
        };
      },
    });
    const accounts = [
      {
        id: "host-1",
        email: "a@example.com",
        homePath: "/home/a",
        tokenUpdatedAt: null,
      },
      {
        id: "shadow-2",
        email: "b@example.com",
        homePath: "/home/b",
        tokenUpdatedAt: null,
      },
    ];

    // 1. Cold cache -> Hub refreshed for host-1, shadow-2 skipped without calling CLI
    const first = await service.refreshHubMatchedAccountsIfStale(accounts, 10_000);
    assert.equal(first.length, 1);
    assert.equal(first[0]!.accountId, "host-1");
    assert.equal(cliCalls, 0);
    assert.equal(hubCalls, 2);

    // 2. Within 10s -> host-1 skipped from Hub refresh (fresh), shadow-2 still null
    nowMs += 4_000;
    const second = await service.refreshHubMatchedAccountsIfStale(accounts, 10_000);
    assert.equal(second.length, 0);
    assert.equal(hubCalls, 3); // only shadow-2 checked, host-1 hit fresh cache
    assert.equal(cliCalls, 0);

    // 3. Past 10s -> host-1 refreshed again via Hub
    nowMs += 8_000;
    const third = await service.refreshHubMatchedAccountsIfStale(accounts, 10_000);
    assert.equal(third.length, 1);
    assert.equal(third[0]!.checkedAt, new Date(nowMs).toISOString());
    assert.equal(cliCalls, 0);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
