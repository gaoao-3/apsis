import assert from "node:assert/strict";
import http from "node:http";
import test from "node:test";
import { parseHubQuotaResponse } from "../agy/quota.ts";
import type { AgyCapabilitiesOverview } from "../agy/AgyCapabilitiesService.ts";
import {
  HubCapabilitiesBridge,
  mergeHubCapabilitiesData,
  parseBackgroundTasks,
  parsePluginAuthProviders,
} from "./HubCapabilitiesBridge.ts";
import { HubConnectClient } from "./HubConnectClient.ts";

interface RecordedRpc {
  readonly method: string;
  readonly body: Record<string, unknown>;
}

async function startMockHub(
  t: test.TestContext,
  handler: (method: string, body: Record<string, unknown>) => { status?: number; json: unknown },
): Promise<{ client: HubConnectClient; recorded: RecordedRpc[] }> {
  const recorded: RecordedRpc[] = [];
  const server = http.createServer((req, res) => {
    const chunks: Buffer[] = [];
    req.on("data", (c: Buffer) => chunks.push(c));
    req.on("end", () => {
      if (req.url?.endsWith("/healthz")) {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ status: "ok" }));
        return;
      }
      const method = (req.url ?? "").split("/").pop() ?? "";
      const raw = Buffer.concat(chunks).toString("utf8");
      const body = raw ? (JSON.parse(raw) as Record<string, unknown>) : {};
      recorded.push({ method, body });
      const out = handler(method, body);
      res.writeHead(out.status ?? 200, { "Content-Type": "application/json" });
      res.end(JSON.stringify(out.json));
    });
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");
  const client = new HubConnectClient({
    baseUrl: `http://127.0.0.1:${addr.port}`,
    csrfToken: "test-csrf",
    autoStart: false,
  });
  return { client, recorded };
}

test("HubConnectClient Milestone 2 RPCs emit exact Connect methods and fields", async (t) => {
  const { client, recorded } = await startMockHub(t, (method) => {
    if (method === "StartMcpOAuthSignIn") return { json: { authUrl: "https://auth.example/mcp", mode: 2 } };
    if (method === "StartPluginAuthSignIn") return { json: { authUrl: "https://auth.example/plugin", accountId: "acc1", mode: 2 } };
    return { json: {} };
  });

  await client.startMcpOAuthSignIn({ serverName: "cloudflare_cloudflare" });
  await client.completeMcpOAuth({ serverName: "cloudflare_cloudflare", authorizationCode: "code-123" });
  await client.disconnectMcpOAuth({ serverName: "cloudflare_cloudflare", account: "user@ex.com" });
  await client.startPluginAuthSignIn({ plugin: "notion", provider: "oauth", addAccount: true });
  await client.signInPluginAuthProvider({ plugin: "notion", provider: "oauth", secret: "code-456" });
  await client.signOutPluginAuthProvider({ plugin: "notion", provider: "oauth", accountId: "acc1" });
  await client.setDefaultPluginAuthAccount({ plugin: "notion", provider: "oauth", accountId: "acc2" });
  await client.toggleMcpServer({ serverName: "cloudflare_cloudflare", enabled: false });
  await client.getCustomizationStates(["file:///tmp/ws"]);
  await client.claimBankedQuotaReset({ resetId: "reset-1", requestId: "req-1" });
  await client.listBackgroundTasks();

  assert.deepEqual(
    recorded.map((r) => [r.method, r.body]),
    [
      ["StartMcpOAuthSignIn", { serverName: "cloudflare_cloudflare", mode: 2 }],
      ["CompleteMcpOAuth", { serverName: "cloudflare_cloudflare", authorizationCode: "code-123" }],
      ["DisconnectMcpOAuth", { serverName: "cloudflare_cloudflare", account: "user@ex.com" }],
      ["StartPluginAuthSignIn", { plugin: "notion", provider: "oauth", addAccount: true, mode: 2 }],
      ["SignInPluginAuthProvider", { plugin: "notion", provider: "oauth", secret: "code-456" }],
      ["SignOutPluginAuthProvider", { plugin: "notion", provider: "oauth", accountId: "acc1" }],
      ["SetDefaultPluginAuthAccount", { plugin: "notion", provider: "oauth", accountId: "acc2" }],
      ["ToggleMcpServer", { serverName: "cloudflare_cloudflare", enabled: false }],
      ["GetCustomizationStates", { workspaceUris: ["file:///tmp/ws"] }],
      ["ClaimBankedQuotaReset", { resetId: "reset-1", requestId: "req-1" }],
      ["ListBackgroundTasks", {}],
    ],
  );
});

test("mergeHubCapabilitiesData enriches OAuth metadata, customization live states, and background tasks", () => {
  const base: AgyCapabilitiesOverview = {
    cliVersion: "1.6.3",
    homePath: "/home/demo",
    workspacePath: "/tmp/ws",
    mcpServers: [
      {
        name: "cloudflare",
        transport: "plugin",
        commandOrUrl: "https://mcp.cloudflare.com/mcp",
        args: [],
        enabled: true,
        envKeys: [],
        source: "plugin:cloudflare",
        readOnly: true,
      },
    ],
    plugins: [],
    customizations: [
      {
        kind: "skill",
        name: "agents-sdk",
        description: "Cloudflare Agents SDK",
        scope: "plugin",
        path: "/home/demo/.gemini/config/plugins/cloudflare/skills/agents-sdk/SKILL.md",
        sizeBytes: 1200,
        editable: false,
      },
    ],
    storage: {
      dataDir: "/home/demo/.gemini/antigravity-cli",
      totalBytes: 0,
      conversationCount: 0,
      subagentCount: 0,
      topConversations: [],
    },
  };

  const merged = mergeHubCapabilitiesData(base, {
    mcpStates: {
      states: [
        {
          spec: { serverName: "cloudflare_cloudflare", originalServerName: "cloudflare", pluginName: "cloudflare" },
          status: "MCP_SERVER_STATUS_READY",
          hasAuthToken: true,
          tools: [{ name: "docs" }],
        },
      ],
    },
    authProviders: {
      catalogMcpServers: [{ plugin: "cloudflare", serverName: "cloudflare_cloudflare" }],
      providers: [
        {
          plugin: "notion",
          provider: "oauth",
          type: "oauth2",
          displayName: "Notion OAuth",
          accounts: [{ accountId: "a1", email: "hi@ex.com", isDefault: true }],
        },
      ],
    },
    customizationStates: {
      states: [
        {
          type: "REFRESH_CUSTOMIZATION_TYPE_SKILL",
          name: "agents-sdk",
          path: "/home/demo/.gemini/config/plugins/cloudflare/skills/agents-sdk/SKILL.md",
          scope: "SCOPE_GLOBAL",
          status: "STATUS_ENABLED",
          pluginName: "cloudflare",
        },
        {
          type: "REFRESH_CUSTOMIZATION_TYPE_SKILL",
          name: "agy-customizations",
          path: "/builtin/skills/agy-customizations/SKILL.md",
          scope: "SCOPE_BUILTIN",
          status: "STATUS_ENABLED",
        },
      ],
    },
    backgroundTasks: {
      tasks: [
        {
          conversationId: "cid-1",
          task: {
            taskId: "bg-1",
            stepIndex: 3,
            toolName: "run_command",
            toolSummary: "Dev server",
            startTime: "2026-12-26T07:00:00Z",
            isDaemon: true,
          },
        },
      ],
    },
  });

  const cf = merged.mcpServers[0]!;
  assert.equal(cf.hubServerName, "cloudflare_cloudflare");
  assert.equal(cf.hasAuthToken, true);
  assert.equal(cf.supportsOAuth, true);
  assert.equal(cf.canHubToggle, true);

  assert.equal(merged.customizations.length, 2);
  assert.equal(merged.customizations[0]?.hubStatus, "enabled");
  assert.equal(merged.customizations[0]?.pluginName, "cloudflare");
  assert.equal(merged.customizations[1]?.name, "agy-customizations");
  assert.equal(merged.customizations[1]?.scope, "builtin");

  assert.equal(merged.authProviders?.length, 1);
  assert.equal(merged.authProviders?.[0]?.accounts[0]?.email, "hi@ex.com");

  assert.equal(merged.backgroundTasks?.length, 1);
  assert.equal(merged.backgroundTasks?.[0]?.title, "Dev server");
  assert.equal(merged.backgroundTasks?.[0]?.isDaemon, true);
});

test("HubCapabilitiesBridge.startMcpOAuth falls back to GetMcpServerStates.authUrl", async (t) => {
  const { client } = await startMockHub(t, (method) => {
    if (method === "StartMcpOAuthSignIn") {
      return { status: 501, json: { code: "unimplemented", message: "unsupported" } };
    }
    if (method === "GetMcpServerStates") {
      return {
        json: {
          states: [
            {
              spec: { serverName: "linear_linear" },
              authUrl: "https://linear.app/oauth/authorize?client_id=1",
            },
          ],
        },
      };
    }
    return { json: {} };
  });
  const bridge = new HubCapabilitiesBridge();
  const res = await bridge.startMcpOAuth(client, "linear_linear");
  assert.equal(res.authUrl, "https://linear.app/oauth/authorize?client_id=1");
  assert.equal(res.mode, 2);
});

test("parseHubQuotaResponse parses and sorts bankedResets by expireTime", () => {
  const quota = parseHubQuotaResponse({
    accountId: "default",
    requestedAtMs: Date.parse("2026-12-26T08:00:00Z"),
    quotaSummary: {
      response: {
        groups: [
          {
            displayName: "Gemini Models",
            buckets: [{ bucketId: "gemini-5h", displayName: "5h", window: "5h", remainingFraction: 0.4 }],
          },
        ],
        bankedResets: [
          {
            resetId: "later",
            displayLabel: "Weekly Reset",
            remainingCount: 2,
            claimable: true,
            expireTime: "2027-01-10T00:00:00Z",
            bucketIds: ["gemini-weekly"],
          },
          {
            resetId: "empty-one",
            displayLabel: "Used Up",
            remainingCount: 0,
            claimable: false,
          },
          {
            resetId: "sooner",
            displayLabel: "5h Reset Coupon",
            remainingCount: 1,
            claimable: true,
            expireTime: "2026-12-28T00:00:00Z",
            bucketIds: ["gemini-5h"],
          },
        ],
      },
    },
  });
  assert.ok(quota);
  assert.deepEqual(
    quota.bankedResets?.map((r) => r.resetId),
    ["sooner", "later"],
  );
  assert.equal(quota.bankedResets?.[0]?.remainingCount, 1);
  assert.equal(quota.bankedResets?.[0]?.displayLabel, "5h Reset Coupon");
});

test("parsePluginAuthProviders and parseBackgroundTasks tolerate empty responses", () => {
  assert.deepEqual(parsePluginAuthProviders({}), []);
  assert.deepEqual(parseBackgroundTasks({}), []);
});
