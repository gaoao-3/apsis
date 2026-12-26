import { describe, it } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import type { AddressInfo } from "node:net";
import { KeyCodeDatabase } from "../db.ts";
import { HubConnectClient } from "./HubConnectClient.ts";
import { HubCapabilitiesBridge } from "./HubCapabilitiesBridge.ts";
import {
  applyControlPlaneToPlannerConfig,
  loadHubControlPlaneSettings,
  parseBuildWithGooglePlugins,
  parseFeedPost,
  parseGeneratedCommitMessage,
  parseHubDiagnostics,
  parseTokenBaseAudit,
  saveHubControlPlaneSettings,
} from "./HubControlPlaneSettings.ts";

describe("HubMilestone4 — Control Plane, 20K Token Base, BWG, Feed Post, Diagnostics & Commit Msg", () => {
  it("persists and applies Hub control-plane settings into plannerConfig", () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-m4-test-"));
    const db = new KeyCodeDatabase(path.join(tmpDir, "test.db"));
    try {
      const initial = loadHubControlPlaneSettings(db);
      assert.equal(initial.useAiCredits, false);
      assert.equal(initial.responseLanguage, "");
      assert.equal(initial.queuedMessageDeliveryStrategy, "queue");

      const saved = saveHubControlPlaneSettings(db, {
        useAiCredits: true,
        responseLanguage: "zh-CN",
        queuedMessageDeliveryStrategy: "steer",
      });
      assert.equal(saved.useAiCredits, true);
      assert.equal(saved.responseLanguage, "zh-CN");
      assert.equal(saved.queuedMessageDeliveryStrategy, "steer");

      const reloaded = loadHubControlPlaneSettings(db);
      assert.deepEqual(reloaded, saved);

      const pc = applyControlPlaneToPlannerConfig({ planModel: "MODEL_PLACEHOLDER_M18" }, reloaded);
      assert.equal(pc.planModel, "MODEL_PLACEHOLDER_M18");
      assert.equal(pc.useAiCredits, true);
      assert.equal(pc.responseLanguage, "zh-CN");

      const disabled = applyControlPlaneToPlannerConfig(
        { planModel: "MODEL_PLACEHOLDER_M18" },
        { useAiCredits: false, responseLanguage: "", queuedMessageDeliveryStrategy: "queue" },
      );
      assert.equal("useAiCredits" in disabled, false);
      assert.equal("responseLanguage" in disabled, false);
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it("audits 20K customization token budget and flags duplicate skills", () => {
    const audit = parseTokenBaseAudit(
      {
        customizationBudget: 20000,
        remainingBudget: 15256,
        rulesBudget: 20000,
        remainingRulesBudget: 19257,
        customizationTokenBase: {
          groups: [
            {
              name: "Rules",
              type: "TOKEN_TYPE_RULES",
              source: "TOKEN_SOURCE_USER",
              numTokens: 743,
              children: [
                { name: "/home/u/.gemini/GEMINI.md", numTokens: 292, customizationScope: "CUSTOMIZATION_SCOPE_USER_GLOBAL" },
                { name: "magic-context.md", numTokens: 451, customizationScope: "CUSTOMIZATION_SCOPE_USER_GLOBAL" },
              ],
            },
            {
              name: "Skills",
              type: "TOKEN_TYPE_SKILLS",
              source: "TOKEN_SOURCE_USER",
              numTokens: 500,
              children: [
                { name: "android-cli", numTokens: 176 },
                { name: "android-cli", numTokens: 168 },
                { name: "a11y-debugging", numTokens: 156 },
              ],
            },
          ],
        },
        truncatedCustomizationTokenBase: {
          groups: [
            {
              name: "Skills",
              type: "TOKEN_TYPE_SKILLS",
              numTokens: 120,
              children: [{ name: "overflow-skill", numTokens: 120 }],
            },
          ],
        },
      },
      true,
    );

    assert.equal(audit.hubConnected, true);
    assert.equal(audit.usedBudget, 4744);
    assert.equal(audit.groups.length, 2);
    assert.equal(audit.groups[0]!.name, "Rules");
    assert.equal(audit.groups[0]!.items[0]!.name, "magic-context.md");
    assert.equal(audit.truncatedGroups.length, 1);
    assert.equal(audit.duplicateSkills.length, 1);
    assert.equal(audit.duplicateSkills[0]!.name, "android-cli");
    assert.equal(audit.duplicateSkills[0]!.count, 2);
    assert.equal(audit.duplicateSkills[0]!.wastedTokens, 168);
  });

  it("parses Build-with-Google plugins, FeedPost actions, Diagnostics, and CommitMessage", () => {
    const bwg = parseBuildWithGooglePlugins(
      {
        plugins: [
          {
            plugin: { name: "Android CLI", uid: "android-cli-plugin", description: "Android tools", trustLevel: "TRUSTED" },
            gstatic: { link: "https://example.invalid/android-cli.zip" },
          },
          {
            plugin: { name: "Firebase", uid: "firebase", description: "Firebase suite", trustLevel: "TRUSTED" },
          },
        ],
      },
      new Set(["android-cli-plugin"]),
      true,
    );
    assert.equal(bwg.plugins.length, 2);
    assert.equal(bwg.plugins[0]!.installed, true);
    assert.equal(bwg.plugins[1]!.installed, false);

    const feed = parseFeedPost(
      {
        headline: "发现端口冲突并完成修复",
        actions: [
          { id: "ai-1", label: "重启服务", prompt: "重启 keycode.service", kind: "FEED_POST_ACTION_KIND_SEND" },
          { id: "ai-2", label: "标记完成", prompt: "完成", kind: "FEED_POST_ACTION_KIND_DONE" },
        ],
        stepCount: 42,
        generated: true,
      },
      "t1",
      "c1",
    );
    assert.ok(feed);
    assert.equal(feed.headline, "发现端口冲突并完成修复");
    assert.equal(feed.actions[0]!.kind, "send");
    assert.equal(feed.actions[1]!.kind, "done");

    const diag = parseHubDiagnostics(
      { languageServerDiagnostics: { logs: ["line 1\n", "line 2\n"] } },
      { config: { sandboxAvailable: true, antigravityHub: true, appDataDir: "antigravity-cli", subclientType: "hub" } },
      true,
    );
    assert.equal(diag.sandboxAvailable, true);
    assert.deepEqual(diag.logs, ["line 1", "line 2"]);

    const cm = parseGeneratedCommitMessage({
      commitMessage: {
        repoRoot: "/repo",
        commitMessageSummary: "fix(android): block composer touch pass-through",
        commitMessageDescription: "Add pointerInput barrier and expand telemetry strip target.",
      },
    });
    assert.ok(cm);
    assert.equal(cm.summary, "fix(android): block composer touch pass-through");
    assert.ok(cm.fullMessage.includes("pointerInput"));

    assert.equal(
      parseGeneratedCommitMessage({
        commitMessage: { commitMessageSummary: "No changes provided to summarize" },
      }),
      null,
    );
  });

  it("bridges granular permissions (artifactReviewMode + grants), token-base, BWG, and diagnostics over mock Hub", async () => {
    let savedPermissions: Record<string, unknown> = {
      globalPreset: "AGENT_PERMISSION_PRESET_DEFAULT",
      globalArtifactReviewMode: "ARTIFACT_REVIEW_MODE_AUTO",
      globalGrants: { allow: ["git status"], deny: ["rm -rf /"], ask: [] },
    };
    const installedBwg: string[] = [];

    const server = http.createServer(async (req, res) => {
      const url = req.url ?? "";
      if (url === "/healthz") {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ status: "ok" }));
        return;
      }
      const chunks: Buffer[] = [];
      for await (const ch of req) chunks.push(ch as Buffer);
      const body = JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}") as Record<string, unknown>;
      res.writeHead(200, { "Content-Type": "application/json" });

      if (url.endsWith("/GetPermissionSettings")) {
        res.end(JSON.stringify(savedPermissions));
      } else if (url.endsWith("/ListPluginPermissionGrants")) {
        res.end(JSON.stringify({ grants: [] }));
      } else if (url.endsWith("/UpdatePermissionSettings")) {
        savedPermissions = {
          globalPreset: body.preset ?? savedPermissions.globalPreset,
          globalArtifactReviewMode: body.artifactReviewMode ?? savedPermissions.globalArtifactReviewMode,
          globalGrants: body.grants ?? savedPermissions.globalGrants,
        };
        res.end(JSON.stringify({}));
      } else if (url.endsWith("/GetTokenBase")) {
        res.end(JSON.stringify({ customizationBudget: 20000, remainingBudget: 18000, customizationTokenBase: { groups: [] } }));
      } else if (url.endsWith("/GetBuildWithGooglePlugins")) {
        res.end(
          JSON.stringify({
            plugins: [{ plugin: { uid: "firebase", name: "Firebase", description: "FB", trustLevel: "TRUSTED" } }],
          }),
        );
      } else if (url.endsWith("/GetAllPlugins")) {
        res.end(JSON.stringify({ plugins: installedBwg.map((n) => ({ name: n })) }));
      } else if (url.endsWith("/DownloadBuildWithGooglePlugin")) {
        if (typeof body.pluginId === "string") installedBwg.push(body.pluginId);
        res.end(JSON.stringify({}));
      } else if (url.endsWith("/GetDebugDiagnostics")) {
        res.end(JSON.stringify({ languageServerDiagnostics: { logs: ["I1226 ready"] } }));
      } else if (url.endsWith("/GetServerConfiguration")) {
        res.end(JSON.stringify({ config: { sandboxAvailable: true, antigravityHub: true } }));
      } else {
        res.end(JSON.stringify({}));
      }
    });

    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
    const port = (server.address() as AddressInfo).port;
    const client = new HubConnectClient({ baseUrl: `http://127.0.0.1:${port}`, csrfToken: "test-csrf" });
    const bridge = new HubCapabilitiesBridge();

    try {
      const initialPerms = await bridge.getPermissions(client);
      assert.equal(initialPerms.artifactReviewMode, "ARTIFACT_REVIEW_MODE_AUTO");
      assert.deepEqual(initialPerms.grants?.allow, ["git status"]);
      assert.deepEqual(initialPerms.grants?.deny, ["rm -rf /"]);

      const updatedPerms = await bridge.updatePermissions(client, {
        preset: "AGENT_PERMISSION_PRESET_TURBO",
        artifactReviewMode: "ARTIFACT_REVIEW_MODE_TURBO",
        grants: { allow: ["git status", "npm test"], deny: ["rm -rf /"], ask: ["git push"] },
      });
      assert.equal(updatedPerms.globalPreset, "AGENT_PERMISSION_PRESET_TURBO");
      assert.equal(updatedPerms.artifactReviewMode, "ARTIFACT_REVIEW_MODE_TURBO");
      assert.deepEqual(updatedPerms.grants?.allow, ["git status", "npm test"]);
      assert.deepEqual(updatedPerms.grants?.ask, ["git push"]);

      const tb = await bridge.getTokenBaseAudit(client);
      assert.equal(tb.usedBudget, 2000);

      const bwgBefore = await bridge.getBuildWithGoogleCatalog(client);
      assert.equal(bwgBefore.plugins[0]!.installed, false);
      await bridge.installBuildWithGooglePlugin(client, "firebase");
      const bwgAfter = await bridge.getBuildWithGoogleCatalog(client);
      assert.equal(bwgAfter.plugins[0]!.installed, true);

      const diag = await bridge.getHubDiagnostics(client);
      assert.equal(diag.sandboxAvailable, true);
      assert.deepEqual(diag.logs, ["I1226 ready"]);
    } finally {
      server.close();
    }
  });
});
