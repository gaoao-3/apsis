import assert from "node:assert/strict";
import test from "node:test";

import type { AgyCapabilitiesOverview } from "../agy/AgyCapabilitiesService.ts";
import { parseHubQuotaResponse } from "../agy/quota.ts";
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
  assert.equal(quota.groups[0]!.buckets[0]!.remainingFraction, 0.95718753);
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
  assert.deepEqual(cg?.toolErrors, ["connection refused"]);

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
