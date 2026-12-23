import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

import {
  AgyCapabilitiesService,
  parseMcpConfigFile,
  parsePluginListJson,
  parsePluginHooksFile,
  scanAgyCustomizations,
  scanAgyStorageSummary,
  validateSafeAgyIdentifier,
} from "./AgyCapabilitiesService.ts";

function tmpDir(prefix: string): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

test("parseMcpConfigFile 解析 stdio/http 配置并脱敏环境变量值", () => {
  const dir = tmpDir("kc-mcp-");
  try {
    const file = path.join(dir, "mcp_config.json");
    fs.writeFileSync(
      file,
      JSON.stringify({
        mcpServers: {
          filesystem: {
            command: "npx",
            args: ["-y", "@modelcontextprotocol/server-filesystem", "/work"],
            env: { SECRET_TOKEN: "top-secret-value", NODE_ENV: "production" },
          },
          remoteApi: {
            url: "https://example.com/mcp",
            disabled: true,
          },
        },
      }),
      "utf8",
    );

    const parsed = parseMcpConfigFile(file);
    assert.equal(parsed.length, 2);
    assert.equal(parsed[0]?.name, "filesystem");
    assert.equal(parsed[0]?.transport, "stdio");
    assert.equal(parsed[0]?.enabled, true);
    assert.deepEqual(parsed[0]?.envKeys, ["NODE_ENV", "SECRET_TOKEN"]);
    assert.equal(JSON.stringify(parsed).includes("top-secret-value"), false);

    assert.equal(parsed[1]?.name, "remoteApi");
    assert.equal(parsed[1]?.transport, "http");
    assert.equal(parsed[1]?.enabled, false);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("parsePluginListJson 解析插件清单并过滤非 JSON 前缀", () => {
  const raw = `I1208 log line\n[{"name":"magic-context","enabled":true,"version":"0.1.0","source":"antigravity","path":"/p","skills":["magic-context"],"rules":["magic-context.md"],"mcpServers":["magic-context"],"hooks":["archive"]}]`;
  const list = parsePluginListJson(raw);
  assert.equal(list.length, 1);
  assert.equal(list[0]?.name, "magic-context");
  assert.equal(list[0]?.enabled, true);
  assert.deepEqual(list[0]?.mcpServers, ["magic-context"]);
  assert.deepEqual(list[0]?.hooks, ["archive"]);
});

test("parsePluginHooksFile 解析 agy 1.6.3 原生插件 hooks.json 明细并过滤非 command 项", () => {
  const dir = tmpDir("kc-plugin-hooks-");
  try {
    const hooksPath = path.join(dir, "hooks.json");
    fs.writeFileSync(
      hooksPath,
      JSON.stringify({
        archive: {
          SessionStart: [
            { type: "command", command: "./hooks/run.sh session-start.mjs", timeout: 20 },
            { type: "command", command: "./hooks/run.sh session-start.mjs", timeout: 20 }, // 重复项去重
          ],
          PreToolUse: [
            {
              matcher: "Bash",
              hooks: [{ type: "command", command: "./hooks/guard.sh" }],
            },
          ],
          Stop: [{ type: "prompt", prompt: "非命令 hook 不应列出" }],
        },
      }),
      "utf8",
    );

    const details = parsePluginHooksFile(hooksPath);
    assert.equal(details.length, 2);
    assert.deepEqual(details[0], {
      group: "archive",
      event: "PreToolUse",
      command: "./hooks/guard.sh",
      matcher: "Bash",
    });
    assert.deepEqual(details[1], {
      group: "archive",
      event: "SessionStart",
      command: "./hooks/run.sh session-start.mjs",
      timeoutSec: 20,
    });

    fs.writeFileSync(hooksPath, "{ broken json", "utf8");
    assert.deepEqual(parsePluginHooksFile(hooksPath), []);
    assert.deepEqual(parsePluginHooksFile(path.join(dir, "missing.json")), []);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("scanAgyCustomizations 扫描工作区与全局 Rules/Skills/Hooks 并提取 frontmatter", () => {
  const home = tmpDir("kc-caps-home-");
  const repo = tmpDir("kc-caps-repo-");
  try {
    fs.mkdirSync(path.join(repo, ".git"), { recursive: true });
    fs.writeFileSync(path.join(repo, "GEMINI.md"), "# Repo Guidelines\nAlways test.\n", "utf8");
    fs.mkdirSync(path.join(repo, ".agents", "skills", "deploy-check"), { recursive: true });
    fs.writeFileSync(
      path.join(repo, ".agents", "skills", "deploy-check", "SKILL.md"),
      "---\nname: deploy-check\ndescription: Verify release checklist before deploy\n---\n# Body\n",
      "utf8",
    );
    fs.writeFileSync(path.join(repo, ".agents", "hooks.json"), '{"preToolUse":[]}', "utf8");

    fs.mkdirSync(path.join(home, ".gemini", "rules"), { recursive: true });
    fs.writeFileSync(path.join(home, ".gemini", "rules", "style.md"), "# Global Style\n", "utf8");

    const items = scanAgyCustomizations(home, repo);
    assert.ok(items.some((i) => i.scope === "workspace" && i.kind === "rule" && i.name === "GEMINI.md"));
    assert.ok(
      items.some(
        (i) =>
          i.scope === "workspace" &&
          i.kind === "skill" &&
          i.name === "deploy-check" &&
          i.description.includes("release checklist"),
      ),
    );
    assert.ok(items.some((i) => i.scope === "workspace" && i.kind === "hook" && i.name === "hooks.json"));
    assert.ok(items.some((i) => i.scope === "global" && i.kind === "rule" && i.name === "style"));
  } finally {
    fs.rmSync(home, { recursive: true, force: true });
    fs.rmSync(repo, { recursive: true, force: true });
  }
});

test("scanAgyStorageSummary 统计磁盘占用与主/子会话数，AgyCapabilitiesService 安全校验参数并委托 CLI", async () => {
  const home = tmpDir("kc-storage-home-");
  try {
    const cli = path.join(home, ".gemini", "antigravity-cli");
    const parentId = "11111111-2222-3333-4444-555555555555";
    const childId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    fs.mkdirSync(path.join(cli, "brain", parentId), { recursive: true });
    fs.mkdirSync(path.join(cli, "brain", childId), { recursive: true });
    fs.writeFileSync(path.join(cli, "brain", parentId, "data.bin"), "x".repeat(4096));
    fs.writeFileSync(path.join(cli, "brain", childId, "data.bin"), "y".repeat(1024));

    const db = new DatabaseSync(path.join(cli, "conversation_summaries.db"));
    db.exec(
      "CREATE TABLE conversation_summaries (conversation_id TEXT PRIMARY KEY, title TEXT, parent_conversation_id TEXT, last_modified_time TEXT)",
    );
    db.prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?, ?)").run(parentId, "主重构会话", "", "2026-12-08T12:00:00Z");
    db.prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?, ?)").run(childId, "", parentId, "2026-12-08T12:01:00Z");
    db.close();

    const storage = scanAgyStorageSummary(home);
    assert.equal(storage.conversationCount, 2);
    assert.equal(storage.subagentCount, 1);
    assert.equal(storage.totalBytes, 5120);
    assert.equal(storage.topConversations[0]?.id, parentId);
    assert.equal(storage.topConversations[0]?.title, "主重构会话");

    // 校验非法标识符拦截
    assert.throws(() => validateSafeAgyIdentifier("../bad;rm -rf /"));

    const calls: string[][] = [];
    const svc = new AgyCapabilitiesService({
      hostHome: home,
      cliRunner: async (args) => {
        calls.push([...args]);
        if (args[0] === "--version") return { stdout: "1.5.23\n", stderr: "" };
        if (args[0] === "plugin" && args[1] === "list") {
          return {
            stdout: JSON.stringify([
              { name: "magic-context", enabled: true, version: "0.1.0", source: "antigravity", mcpServers: ["magic-context"] },
            ]),
            stderr: "",
          };
        }
        return { stdout: "Compacted 1 conversation", stderr: "" };
      },
    });

    const overview = await svc.getOverview({ homePath: home });
    assert.equal(overview.cliVersion, "1.5.23");
    assert.equal(overview.plugins.length, 1);
    assert.equal(overview.mcpServers.length, 1);
    assert.equal(overview.mcpServers[0]?.readOnly, true);

    await svc.togglePlugin("magic-context", false);
    await svc.addMcpServer({ name: "gh", commandOrUrl: "npx", args: ["-y", "@mcp/gh"] });
    const compact = await svc.compactConversations({ homePath: home, sessionIds: [parentId], dryRun: true });
    assert.equal(compact.ok, true);
    assert.equal(compact.dryRun, true);
    assert.ok(calls.some((c) => c.join(" ") === "plugin disable magic-context"));
    assert.ok(calls.some((c) => c[0] === "mcp" && c[1] === "add" && c.includes("gh")));
    assert.ok(calls.some((c) => c.join(" ") === `conversations compact --yes --dry-run ${parentId}`));
  } finally {
    fs.rmSync(home, { recursive: true, force: true });
  }
});

test("AgyCapabilitiesService 区分 plugin/builtin 只读域、安全读写规则文件并缓存插件清单", async () => {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), "agy-cap-rw-"));
  const workspace = path.join(home, "repo");
  try {
    fs.mkdirSync(path.join(workspace, ".git"), { recursive: true });
    fs.mkdirSync(path.join(home, ".gemini", "config", "plugins", "magic-context", "rules"), { recursive: true });
    fs.mkdirSync(path.join(home, ".gemini", "antigravity-cli", "builtin", "skills", "swarm"), { recursive: true });

    const pluginRule = path.join(home, ".gemini", "config", "plugins", "magic-context", "rules", "ctx.md");
    const builtinSkill = path.join(home, ".gemini", "antigravity-cli", "builtin", "skills", "swarm", "SKILL.md");
    fs.writeFileSync(pluginRule, "# Plugin Rule\nreadonly");
    fs.writeFileSync(builtinSkill, "---\nname: swarm\ndescription: builtin\n---\nbody");

    let pluginCalls = 0;
    const svc = new AgyCapabilitiesService({
      hostHome: home,
      cliRunner: async (args) => {
        if (args[0] === "--version") return { stdout: "1.5.23\n", stderr: "" };
        if (args[0] === "plugin" && args[1] === "list") {
          pluginCalls += 1;
          return { stdout: "[]", stderr: "" };
        }
        return { stdout: "ok\n", stderr: "" };
      },
    });

    // 1. 30s 插件缓存生效，force=true 时才绕过
    await svc.getOverview({ workspacePath: workspace });
    await svc.getOverview({ workspacePath: workspace });
    assert.equal(pluginCalls, 1);
    await svc.getOverview({ workspacePath: workspace, force: true });
    assert.equal(pluginCalls, 2);

    // 2. scope 与 editable 标记准确
    const items = scanAgyCustomizations(home, workspace);
    assert.equal(items.find((i) => i.path === pluginRule)?.scope, "plugin");
    assert.equal(items.find((i) => i.path === pluginRule)?.editable, false);
    assert.equal(items.find((i) => i.path === builtinSkill)?.scope, "builtin");
    assert.equal(items.find((i) => i.path === builtinSkill)?.editable, false);

    // 3. 安全新建并读写项目级 GEMINI.md
    const wsGemini = path.join(workspace, "GEMINI.md");
    const created = svc.writeCustomizationFile({ filePath: wsGemini, content: "# My Rules\nhello", workspacePath: workspace });
    assert.equal(created.ok, true);
    const readBack = svc.readCustomizationFile({ filePath: wsGemini, workspacePath: workspace });
    assert.equal(readBack.content, "# My Rules\nhello");
    assert.equal(readBack.editable, true);
    assert.equal(readBack.scope, "workspace");

    // 4. 拒绝读取未发现的任意文件，拒绝覆写 builtin / plugin 文件
    assert.throws(() => svc.readCustomizationFile({ filePath: "/etc/hosts", workspacePath: workspace }));
    assert.throws(() => svc.writeCustomizationFile({ filePath: builtinSkill, content: "hack", workspacePath: workspace }));
    assert.throws(() => svc.writeCustomizationFile({ filePath: pluginRule, content: "hack", workspacePath: workspace }));

    // 5. 托管 profileDir 下的 antigravity-acp 存储统计与无 CLI 版本回退
    const managedProfile = path.join(home, "managed-profile");
    const acpConv = path.join(managedProfile, "antigravity-acp", "conversations");
    fs.mkdirSync(acpConv, { recursive: true });
    fs.writeFileSync(path.join(acpConv, "12345678-1234-4123-8123-1234567890ab.db"), Buffer.alloc(1024));
    const managedStorage = scanAgyStorageSummary(home, 12, managedProfile);
    assert.equal(managedStorage.dataDir, path.join(managedProfile, "antigravity-acp"));
    assert.equal(managedStorage.conversationCount, 1);
    assert.equal(managedStorage.totalBytes, 1024);

    const noCliSvc = new AgyCapabilitiesService({
      hostHome: home,
      cliRunner: async () => {
        throw new Error("ENOENT: agy not found");
      },
    });
    const managedOverview = await noCliSvc.getOverview({
      profileDir: managedProfile,
      managedVersion: "1.4.5",
    });
    assert.equal(managedOverview.cliVersion, "managed v1.4.5");
    assert.equal(managedOverview.storage.conversationCount, 1);

    // 6. 能力中心切换插件开关时，同步更新托管 profile/config/config.json（保留已有元数据字段）
    const profileConfigPath = path.join(managedProfile, "config", "config.json");
    fs.mkdirSync(path.dirname(profileConfigPath), { recursive: true });
    fs.writeFileSync(
      profileConfigPath,
      JSON.stringify({
        plugins: {
          "magic-context": { enabled: true, source: "host-marketplace" },
          swarm: { enabled: true },
        },
      }),
    );
    const cliHistory: string[][] = [];
    const toggleSvc = new AgyCapabilitiesService({
      hostHome: home,
      cliRunner: async (args) => {
        cliHistory.push([...args]);
        return { stdout: "", stderr: "" };
      },
    });
    await toggleSvc.togglePlugin("magic-context", false, { profileDir: managedProfile });
    assert.deepEqual(cliHistory, [["plugin", "disable", "magic-context"]]);
    const updatedProfileCfg = JSON.parse(fs.readFileSync(profileConfigPath, "utf8")) as {
      plugins: Record<string, Record<string, unknown>>;
    };
    assert.deepEqual(updatedProfileCfg.plugins["magic-context"], {
      enabled: false,
      source: "host-marketplace",
    });
    assert.deepEqual(updatedProfileCfg.plugins.swarm, { enabled: true });

    // 7. 扫描并支持编辑全局 ~/.gemini/AGENTS.md、~/.gemini/config/rules/*.md 以及 skills.json 的 ~/ 展开
    fs.writeFileSync(path.join(home, ".gemini", "AGENTS.md"), "# Global Agents\n", "utf8");
    const cfgRulesDir = path.join(home, ".gemini", "config", "rules");
    fs.mkdirSync(cfgRulesDir, { recursive: true });
    const cfgRulePath = path.join(cfgRulesDir, "coding-style.md");
    fs.writeFileSync(cfgRulePath, "# Style\n", "utf8");
    const extraSkillsDir = path.join(home, "custom-skills", "my-skill");
    fs.mkdirSync(extraSkillsDir, { recursive: true });
    fs.writeFileSync(
      path.join(extraSkillsDir, "SKILL.md"),
      "---\nname: tilde-skill\ndescription: Loaded via skills.json\n---\nBody\n",
      "utf8",
    );
    fs.writeFileSync(
      path.join(home, ".gemini", "config", "skills.json"),
      JSON.stringify(["~/custom-skills"]),
      "utf8",
    );

    const updatedItems = scanAgyCustomizations(home, workspace);
    assert.ok(updatedItems.some((i) => i.scope === "global" && i.kind === "rule" && i.name === "AGENTS.md"));
    assert.ok(updatedItems.some((i) => i.scope === "global" && i.kind === "rule" && i.path === cfgRulePath));
    assert.ok(updatedItems.some((i) => i.scope === "global" && i.kind === "skill" && i.name === "tilde-skill"));

    const newCfgRule = path.join(cfgRulesDir, "new-rule.md");
    const wroteCfgRule = svc.writeCustomizationFile({
      filePath: newCfgRule,
      content: "# New Global Config Rule\n",
      workspacePath: workspace,
    });
    assert.equal(wroteCfgRule.ok, true);
    assert.equal(fs.readFileSync(newCfgRule, "utf8"), "# New Global Config Rule\n");

    // 8. compactConversations({ profileDir }) 通过临时 HOME 软链指向 <profileDir>/antigravity-acp 且完成后清理不伤原数据
    const markerFile = path.join(acpConv, "keep.txt");
    fs.writeFileSync(markerFile, "stay-intact", "utf8");
    let capturedCompactHome: string | null = null;
    let sawLinkedTarget = false;
    const compactSvc = new AgyCapabilitiesService({
      hostHome: home,
      cliRunner: async (args, opts) => {
        capturedCompactHome = opts?.homePath ?? null;
        if (capturedCompactHome && args[0] === "conversations" && args[1] === "compact") {
          const linked = path.join(capturedCompactHome, ".gemini", "antigravity-cli");
          sawLinkedTarget = fs.existsSync(path.join(linked, "conversations", "keep.txt"));
        }
        return { stdout: "compacted", stderr: "" };
      },
    });
    const compactRes = await compactSvc.compactConversations({ profileDir: managedProfile, dryRun: true });
    assert.equal(compactRes.ok, true);
    assert.equal(sawLinkedTarget, true);
    assert.ok(capturedCompactHome && capturedCompactHome !== home);
    assert.equal(fs.existsSync(capturedCompactHome!), false);
    assert.equal(fs.readFileSync(markerFile, "utf8"), "stay-intact");

    // 9. toggleMcpServer 在 profile/config/mcp_config.json 为真实文件时镜像宿主机配置
    const hostMcpPath = path.join(home, ".gemini", "config", "mcp_config.json");
    const profileMcpPath = path.join(managedProfile, "config", "mcp_config.json");
    fs.mkdirSync(path.dirname(hostMcpPath), { recursive: true });
    fs.writeFileSync(hostMcpPath, JSON.stringify({ mcpServers: { demo: { command: "npx" } } }), "utf8");
    fs.writeFileSync(profileMcpPath, JSON.stringify({ mcpServers: {} }), "utf8");
    const mcpSvc = new AgyCapabilitiesService({
      hostHome: home,
      cliRunner: async () => {
        fs.writeFileSync(hostMcpPath, JSON.stringify({ mcpServers: { demo: { command: "npx", disabled: true } } }), "utf8");
        return { stdout: "", stderr: "" };
      },
    });
    await mcpSvc.toggleMcpServer("demo", false, { profileDir: managedProfile });
    assert.deepEqual(JSON.parse(fs.readFileSync(profileMcpPath, "utf8")), {
      mcpServers: { demo: { command: "npx", disabled: true } },
    });
  } finally {
    fs.rmSync(home, { recursive: true, force: true });
  }
});
