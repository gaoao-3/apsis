import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { pathToFileURL } from "node:url";

import { HubConnectClient } from "./HubConnectClient.ts";
import { HubModelTranslator } from "./HubModelTranslator.ts";
import {
  BATTLE_END_TYPE,
  BATTLE_MERGE_STRATEGY,
  HubBattleManager,
} from "./HubBattleManager.ts";
import {
  HubCapabilitiesBridge,
  parseCloudMcpTemplates,
  parseMcpResources,
  renderCloudMcpServerConfig,
} from "./HubCapabilitiesBridge.ts";

interface RecordedRpc {
  readonly method: string;
  readonly body: Record<string, unknown>;
}

async function startMockHub(
  handler: (method: string, body: Record<string, unknown>) => unknown,
): Promise<{
  readonly baseUrl: string;
  readonly recorded: RecordedRpc[];
  close(): Promise<void>;
}> {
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
      const rawBody = Buffer.concat(chunks).toString("utf8");
      const body = rawBody ? (JSON.parse(rawBody) as Record<string, unknown>) : {};
      recorded.push({ method, body });
      try {
        const out = handler(method, body);
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify(out ?? {}));
      } catch (err) {
        res.writeHead(400, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ code: "invalid_argument", message: String(err) }));
      }
    });
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", () => resolve()));
  const addr = server.address();
  assert(addr && typeof addr === "object");
  return {
    baseUrl: `http://127.0.0.1:${addr.port}`,
    recorded,
    close: () => new Promise<void>((resolve) => server.close(() => resolve())),
  };
}

test("HubConnectClient Milestone 3 RPC wrappers send verified schemas", async () => {
  const mock = await startMockHub((method) => {
    if (method === "StartBattleMode") {
      return { childrenConversationIds: ["arm-1", "arm-2"], startStepIndex: 2 };
    }
    if (method === "GetBattleWorktreeDiff") {
      return { fileChanges: [] };
    }
    if (method === "EliminateBattleModeArm") {
      return { battleModeInfo: { eliminated: [false, true] } };
    }
    if (method === "EndBattleMode") {
      return { mainConversationId: "src-1", winningModel: "MODEL_PLACEHOLDER_M1" };
    }
    if (method === "GetAvailableCascadePlugins") {
      return { plugins: [] };
    }
    if (method === "GetBuildWithGooglePlugins") {
      return { plugins: [] };
    }
    if (method === "ListMcpResources") {
      return { resources: [] };
    }
    if (method === "GetMcpAppResource") {
      return { html: "<div>ok</div>", mimeType: "text/html" };
    }
    return {};
  });

  try {
    const client = new HubConnectClient({ baseUrl: mock.baseUrl, csrfToken: "tok" });
    await client.startBattleMode({
      request: { cascadeId: "src-1", items: [{ text: "hi" }] },
      requests: [
        { cascadeId: "src-1", items: [{ text: "hi" }] },
        { cascadeId: "src-1", items: [{ text: "hi" }] },
      ],
      numForks: 2,
      models: ["MODEL_PLACEHOLDER_M1", "MODEL_PLACEHOLDER_M2"],
      childrenConversationIds: ["arm-1", "arm-2"],
      cloneStrategy: { git: 1 },
    });
    await client.getBattleWorktreeDiff({
      armWorkspaceUri: "file:///tmp/arm1",
      parentWorkspaceUri: "file:///tmp/parent",
    });
    await client.eliminateBattleModeArm({
      sourceConversationId: "src-1",
      eliminatedConversationId: "arm-2",
    });
    await client.endBattleMode({
      sourceConversationId: "src-1",
      winnerConversationId: "arm-1",
      endType: BATTLE_END_TYPE.WINNER,
      mergeStrategy: BATTLE_MERGE_STRATEGY.SAFE_MERGE,
      forceStopRunning: true,
    });
    await client.getAvailableCascadePlugins({ os: "linux", searchQuery: "cloud" });
    await client.getBuildWithGooglePlugins();
    await client.downloadBuildWithGooglePlugin("android-cli-plugin");
    await client.listMcpResources();
    await client.getMcpAppResource({ serverName: "demo", uri: "ui://panel" });

    assert.deepEqual(
      mock.recorded.map((r) => r.method),
      [
        "StartBattleMode",
        "GetBattleWorktreeDiff",
        "EliminateBattleModeArm",
        "EndBattleMode",
        "GetAvailableCascadePlugins",
        "GetBuildWithGooglePlugins",
        "DownloadBuildWithGooglePlugin",
        "ListMcpResources",
        "GetMcpAppResource",
      ],
    );
    assert.equal(mock.recorded[0]!.body.numForks, 2);
    assert.deepEqual(mock.recorded[0]!.body.cloneStrategy, { git: 1 });
    assert.equal(mock.recorded[3]!.body.mergeStrategy, 2);
    assert.equal(mock.recorded[3]!.body.forceStopRunning, true);
    assert.equal(mock.recorded[4]!.body.searchQuery, "cloud");
    assert.equal(mock.recorded[6]!.body.pluginId, "android-cli-plugin");
  } finally {
    await mock.close();
  }
});

test("HubBattleManager orchestrates start, live arm state, real worktree file diff, eliminate & end", async () => {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-battle-test-"));
  const parentDir = path.join(tmpRoot, "parent");
  const arm1Dir = path.join(tmpRoot, "arm1");
  fs.mkdirSync(path.join(parentDir, "src"), { recursive: true });
  fs.mkdirSync(path.join(arm1Dir, "src"), { recursive: true });
  fs.writeFileSync(path.join(parentDir, "src", "app.ts"), "export const v = 1;\n", "utf8");
  fs.writeFileSync(path.join(arm1Dir, "src", "app.ts"), "export const v = 2;\nexport const ok = true;\n", "utf8");
  fs.writeFileSync(path.join(arm1Dir, "src", "new.ts"), "export const added = 1;\n", "utf8");

  const parentUri = pathToFileURL(parentDir).href;
  const arm1Uri = pathToFileURL(arm1Dir).href;

  let eliminatedArm2 = false;
  let battleEnded = false;

  const mock = await startMockHub((method, body) => {
    if (method === "StartBattleMode") {
      return {
        childrenConversationIds: ["arm-1", "arm-2"],
        startStepIndex: 0,
      };
    }
    if (method === "GetCascadeTrajectory") {
      const id = String(body.cascadeId ?? "");
      if (id === "src-1") {
        return {
          trajectory: {
            trajectoryId: "tr-src",
            status: "CASCADE_RUN_STATUS_IDLE",
            battleModeInfos: [
              {
                battleId: "b-1",
                childrenConversationIds: ["arm-1", "arm-2"],
                models: ["MODEL_PLACEHOLDER_M1", "MODEL_PLACEHOLDER_M2"],
                childrenTrajectoryStatuses: ["CASCADE_RUN_STATUS_IDLE", "CASCADE_RUN_STATUS_RUNNING"],
                eliminated: [false, eliminatedArm2],
                endType: battleEnded ? "BATTLE_END_TYPE_WINNER" : "BATTLE_END_TYPE_UNSPECIFIED",
                winningConversationId: battleEnded ? "arm-1" : "",
                startStepIndex: 0,
              },
            ],
            steps: [],
          },
        };
      }
      if (id === "arm-1") {
        return {
          trajectory: {
            trajectoryId: "tr-arm1",
            status: "CASCADE_RUN_STATUS_IDLE",
            metadata: {
              battleModeMetadata: {
                clonedWorkspaceUris: [arm1Uri],
                parentConversationId: "src-1",
              },
            },
            steps: [
              {
                type: "CORTEX_STEP_TYPE_USER_INPUT",
                status: "CORTEX_STEP_STATUS_DONE",
                userInput: { items: [{ text: "refactor app.ts" }] },
                metadata: { createdAt: "2026-12-26T08:00:00Z", completedAt: "2026-12-26T08:00:00Z" },
              },
              {
                type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                status: "CORTEX_STEP_STATUS_DONE",
                plannerResponse: { response: "Refactored app.ts cleanly." },
                metadata: { createdAt: "2026-12-26T08:00:01Z", completedAt: "2026-12-26T08:00:05Z" },
              },
            ],
          },
        };
      }
      return {
        trajectory: {
          trajectoryId: "tr-arm2",
          status: "CASCADE_RUN_STATUS_RUNNING",
          steps: [],
        },
      };
    }
    if (method === "GetBattleWorktreeDiff") {
      return {
        fileChanges: [
          {
            uri: pathToFileURL(path.join(arm1Dir, "src", "app.ts")).href,
            originalUri: pathToFileURL(path.join(parentDir, "src", "app.ts")).href,
            operation: "OPERATION_MODIFIED",
            stats: { additions: 2, deletions: 1 },
          },
          {
            uri: pathToFileURL(path.join(arm1Dir, "src", "new.ts")).href,
            operation: "OPERATION_ADDED",
            stats: { additions: 1, deletions: 0 },
          },
        ],
      };
    }
    if (method === "EliminateBattleModeArm") {
      eliminatedArm2 = true;
      return { battleModeInfo: { eliminated: [false, true] } };
    }
    if (method === "EndBattleMode") {
      battleEnded = true;
      return { mainConversationId: "src-1", winningModel: "MODEL_PLACEHOLDER_M1" };
    }
    return {};
  });

  try {
    const client = new HubConnectClient({ baseUrl: mock.baseUrl, csrfToken: "tok" });
    const translator = new HubModelTranslator();
    translator.updateFromConfigData({
      clientModelConfigs: [
        { label: "Gemini Neon", modelId: "gemini-4-neon", modelOrAlias: { model: "MODEL_PLACEHOLDER_M1" } },
        { label: "Claude Opus", modelId: "claude-opus", modelOrAlias: { model: "MODEL_PLACEHOLDER_M2" } },
      ],
    });

    const mgr = new HubBattleManager(client, translator);
    const started = await mgr.startBattle(
      {
        sourceConversationId: "src-1",
        prompt: "refactor app.ts",
        models: ["gemini-4-neon", "claude-opus"],
        cloneStrategy: "overlay",
      },
      parentDir,
    );

    assert.equal(started.active, true);
    assert.equal(started.arms.length, 2);
    assert.equal(started.arms[0]!.modelLabel, "Gemini Neon");
    assert.equal(started.arms[0]!.status, "completed");
    assert.equal(started.arms[0]!.assistantText, "Refactored app.ts cleanly.");
    assert.equal(started.arms[0]!.filesChanged, 2);
    assert.equal(started.arms[0]!.additions, 3);
    assert.equal(started.arms[0]!.deletions, 1);
    assert.equal(started.arms[1]!.status, "running");

    const diff = await mgr.getArmWorktreeDiff("src-1", "arm-1", parentDir);
    assert.equal(diff.parentWorkspaceUri, parentUri);
    assert.equal(diff.files.length, 2);
    assert.equal(diff.totalAdditions, 3);
    assert.equal(diff.totalDeletions, 1);
    const modFile = diff.files.find((f) => f.path === "src/app.ts");
    assert(modFile);
    assert.equal(modFile.originalContents, "export const v = 1;\n");
    assert.equal(modFile.modifiedContents, "export const v = 2;\nexport const ok = true;\n");
    const addFile = diff.files.find((f) => f.path === "src/new.ts");
    assert(addFile);
    assert.equal(addFile.originalContents, "");
    assert.equal(addFile.modifiedContents, "export const added = 1;\n");

    const afterElim = await mgr.eliminateArm("src-1", "arm-2", parentDir);
    assert.equal(afterElim.arms[1]!.eliminated, true);
    assert.equal(afterElim.arms[1]!.status, "eliminated");

    const ended = await mgr.endBattle({
      sourceConversationId: "src-1",
      winnerConversationId: "arm-1",
      endType: "winner",
      mergeStrategy: "safe_merge",
    });
    assert.equal(ended.ok, true);
    assert.equal(ended.winningModelLabel, "Gemini Neon");
  } finally {
    await mock.close();
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  }
});

test("Cloud MCP catalog parser, variable renderer, installer & MCP resources parser work cleanly", async () => {
  const samplePlugins: Record<string, unknown>[] = [
    {
      id: "antimetal",
      title: "Antimetal",
      description: "Remote observability MCP",
      link: "https://docs.antimetal.com",
      remote: { template: { serverUrl: "https://mcp.antimetal.com" } },
      trustLevel: "TRUSTED",
    },
    {
      id: "looker",
      title: "Looker",
      description: "Looker BI MCP",
      local: {
        commands: {
          npx: {
            template: {
              command: "npx",
              args: ["-y", "@toolbox-sdk/server", "--url", "<LOOKER_BASE_URL>"],
              env: { LOOKER_SECRET: "<LOOKER_CLIENT_SECRET>" },
            },
            variables: [
              { name: "<LOOKER_BASE_URL>", title: "Looker URL", description: "Base URL" },
              { name: "<LOOKER_CLIENT_SECRET>", title: "Client Secret", description: "API Secret" },
            ],
          },
        },
      },
    },
  ];

  const items = parseCloudMcpTemplates(samplePlugins, new Set(["antimetal"]));
  assert.equal(items.length, 2);
  assert.equal(items[0]!.id, "antimetal");
  assert.equal(items[0]!.installed, true);
  assert.equal(items[0]!.requiresOAuth, true);
  assert.equal(items[1]!.id, "looker");
  assert.equal(items[1]!.kind, "local");
  assert.equal(items[1]!.variables.length, 2);
  assert.equal(items[1]!.variables[1]!.secret, true);

  const renderedLocal = renderCloudMcpServerConfig(samplePlugins[1]!, {
    "<LOOKER_BASE_URL>": "https://bi.example.com",
    "<LOOKER_CLIENT_SECRET>": "s3cr3t",
  });
  assert.equal(renderedLocal.kind, "local");
  assert.deepEqual(renderedLocal.config.args, ["-y", "@toolbox-sdk/server", "--url", "https://bi.example.com"]);
  assert.deepEqual(renderedLocal.config.env, { LOOKER_SECRET: "s3cr3t" });

  // End-to-end install into temp mcp_config.json + ListMcpResources
  const tmpCfg = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "keycode-cloud-mcp-")), "mcp_config.json");
  const mock = await startMockHub((method) => {
    if (method === "GetAvailableCascadePlugins") return { plugins: samplePlugins };
    if (method === "GetMcpServerStates") return { states: [] };
    if (method === "RefreshMcpServers") return {};
    if (method === "ListMcpResources") {
      return {
        resources: [
          {
            uri: "skill://agents-sdk/SKILL.md",
            name: "agents-sdk",
            description: "Cloudflare Agents SDK",
            mimeType: "text/markdown",
            serverName: "cloudflare_cloudflare",
          },
          {
            uri: "ui://dashboard/main",
            name: "dashboard",
            description: "Interactive UI",
            mimeType: "text/html",
            serverName: "demo_mcp",
          },
        ],
      };
    }
    if (method === "GetMcpAppResource") {
      return { html: "<h1>Demo</h1>", mimeType: "text/html" };
    }
    return {};
  });

  try {
    const client = new HubConnectClient({ baseUrl: mock.baseUrl, csrfToken: "tok" });
    const bridge = new HubCapabilitiesBridge();

    const installed = await bridge.installCloudMcpTemplate(client, {
      id: "antimetal",
      mcpConfigPath: tmpCfg,
    });
    assert.equal(installed.ok, true);
    assert.equal(installed.kind, "remote");
    assert.equal(installed.requiresOAuth, true);
    const written = JSON.parse(fs.readFileSync(tmpCfg, "utf8")) as { mcpServers: Record<string, { serverUrl?: string }> };
    assert.equal(written.mcpServers.antimetal?.serverUrl, "https://mcp.antimetal.com");

    const parsedRes = parseMcpResources({
      resources: [
        { uri: "ui://panel", name: "panel", serverName: "demo" },
      ],
    });
    assert.equal(parsedRes[0]!.isAppUi, true);
    assert.equal(parsedRes[0]!.promptToken, "[mcp-resource:demo|panel|ui://panel]");

    const preview = await bridge.readMcpResourcePreview(client, {
      serverName: "demo_mcp",
      uri: "ui://dashboard/main",
      name: "dashboard",
    });
    assert.equal(preview.source, "app_html");
    assert.equal(preview.content, "<h1>Demo</h1>");
  } finally {
    await mock.close();
    fs.rmSync(path.dirname(tmpCfg), { recursive: true, force: true });
  }
});
