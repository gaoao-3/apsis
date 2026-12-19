import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { createDirectoryLinkSync } from "../platform.ts";
import { canCreateFileSymlink } from "../testUtils.ts";

import {
  buildShadowEnv,
  ensureHostSandboxPermissions,
  logShadowHomePluginSync,
  prepareShadowHome,
  stripAgyHostAuthEnv,
} from "./shadowHome.ts";

function makeTempPair(): {
  readonly root: string;
  readonly hostHome: string;
  readonly shadowHome: string;
  readonly cleanup: () => void;
} {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-shadow-"));
  const hostHome = path.join(root, "host");
  const shadowHome = path.join(root, "shadow");
  fs.mkdirSync(hostHome, { recursive: true });
  fs.mkdirSync(shadowHome, { recursive: true });
  return {
    root,
    hostHome,
    shadowHome,
    cleanup: () => fs.rmSync(root, { recursive: true, force: true }),
  };
}

test("buildShadowEnv 剥掉用户级 XDG 覆盖、保留 XDG_RUNTIME_DIR 并桥接存在的工具链缓存", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    fs.mkdirSync(path.join(hostHome, ".gradle"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, "Android", "Sdk"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".cache", "go-build"), { recursive: true });
    fs.writeFileSync(path.join(hostHome, ".gitconfig"), "[user]\n\tname = Test\n");
    fs.mkdirSync(path.join(hostHome, ".config", "gh"), { recursive: true });

    const env = buildShadowEnv(shadowHome, {
      hostHome,
      baseEnv: {
        PATH: "/usr/bin",
        HOME: hostHome,
        XDG_CONFIG_HOME: "/tmp/custom-config",
        XDG_DATA_HOME: "/tmp/custom-data",
        XDG_STATE_HOME: "/tmp/custom-state",
        XDG_CACHE_HOME: "/tmp/custom-cache",
        XDG_RUNTIME_DIR: "/run/user/1000",
        CARGO_HOME: "/opt/cargo",
      },
      extraEnv: {
        HOME: "/should-not-win",
        HTTP_PROXY: "http://127.0.0.1:7890",
      },
    });

    assert.equal(env.HOME, shadowHome);
    assert.equal(env.XDG_CONFIG_HOME, undefined);
    assert.equal(env.XDG_DATA_HOME, undefined);
    assert.equal(env.XDG_STATE_HOME, undefined);
    assert.equal(env.XDG_CACHE_HOME, undefined);
    assert.equal(env.XDG_RUNTIME_DIR, "/run/user/1000");

    assert.equal(env.GRADLE_USER_HOME, path.join(hostHome, ".gradle"));
    assert.equal(env.ANDROID_HOME, path.join(hostHome, "Android", "Sdk"));
    assert.equal(env.GOCACHE, path.join(hostHome, ".cache", "go-build"));
    // 宿主已有显式 CARGO_HOME 时不覆盖
    assert.equal(env.CARGO_HOME, "/opt/cargo");
    // 不存在的目录不乱设环境变量
    assert.equal(env.RUSTUP_HOME, undefined);

    assert.equal(env.GIT_CONFIG_GLOBAL, path.join(hostHome, ".gitconfig"));
    assert.equal(env.GH_CONFIG_DIR, path.join(hostHome, ".config", "gh"));
    assert.equal(env.HTTP_PROXY, "http://127.0.0.1:7890");
  } finally {
    cleanup();
  }
});

test("buildShadowEnv 在关闭 git 共享时不透传 Git/GH 凭据环境变量", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    fs.writeFileSync(path.join(hostHome, ".gitconfig"), "[user]\n\tname = Test\n");
    fs.mkdirSync(path.join(hostHome, ".config", "gh"), { recursive: true });

    const envFromExtra = buildShadowEnv(shadowHome, {
      hostHome,
      baseEnv: { HOME: hostHome },
      extraEnv: { KEYCODE_AGY_SHARE_GIT_AUTH: "0" },
    });
    assert.equal(envFromExtra.GIT_CONFIG_GLOBAL, undefined);
    assert.equal(envFromExtra.GH_CONFIG_DIR, undefined);

    const envFromOption = buildShadowEnv(shadowHome, {
      hostHome,
      baseEnv: { HOME: hostHome },
      shareGitAuth: false,
    });
    assert.equal(envFromOption.GIT_CONFIG_GLOBAL, undefined);
    assert.equal(envFromOption.GH_CONFIG_DIR, undefined);
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 按白名单软链宿主点文件且绝不覆盖账号已有真实文件", () => {
  const { root, hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    fs.mkdirSync(path.join(hostHome, ".android"), { recursive: true });
    fs.writeFileSync(path.join(hostHome, ".android", "adbkey"), "host-adbkey");
    fs.mkdirSync(path.join(hostHome, ".npm"), { recursive: true });
    fs.writeFileSync(path.join(hostHome, ".gitconfig"), "[user]\n\tname = Host\n");
    fs.mkdirSync(path.join(hostHome, ".gemini", "config"), { recursive: true });
    // 空的 mcp_config.json 不应被软链
    fs.writeFileSync(path.join(hostHome, ".gemini", "config", "mcp_config.json"), "");

    // shadowHome 已有真实 .npm 目录与失效的 .android 软链、以及指向另一有效目录的 .ssh 软链
    fs.mkdirSync(path.join(shadowHome, ".npm"), { recursive: true });
    fs.writeFileSync(path.join(shadowHome, ".npm", "local.txt"), "keep");
    createDirectoryLinkSync(path.join(root, "missing-android"), path.join(shadowHome, ".android"));

    const customSsh = path.join(root, "custom-ssh");
    fs.mkdirSync(customSsh, { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".ssh"), { recursive: true });
    createDirectoryLinkSync(customSsh, path.join(shadowHome, ".ssh"));

    const res1 = prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.ok(res1.linked.includes(".android"));
    assert.ok(res1.linked.includes(".gitconfig"));
    assert.ok(!res1.linked.includes(".npm"));
    assert.ok(!res1.linked.includes(".ssh"));
    assert.ok(!res1.linked.includes(path.join(".gemini", "config", "mcp_config.json")));

    // 失效软链已修复到宿主，真实目录和有效自定义软链未被破坏
    assert.equal(
      fs.realpathSync(path.join(shadowHome, ".android")),
      fs.realpathSync(path.join(hostHome, ".android")),
    );
    assert.equal(fs.lstatSync(path.join(shadowHome, ".npm")).isSymbolicLink(), false);
    assert.equal(fs.readFileSync(path.join(shadowHome, ".npm", "local.txt"), "utf8"), "keep");
    assert.equal(fs.realpathSync(path.join(shadowHome, ".ssh")), fs.realpathSync(customSsh));

    // 关闭 git 共享时只清理指向宿主的软链，不删自定义软链
    prepareShadowHome(shadowHome, { hostHome, shareGitAuth: false, pruneIntervalMs: 0 });
    assert.equal(fs.existsSync(path.join(shadowHome, ".gitconfig")), false);
    assert.equal(fs.realpathSync(path.join(shadowHome, ".ssh")), fs.realpathSync(customSsh));
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 裁剪旧 log/crashes 并保留活动 cli.log 指向的目标", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    const cliDir = path.join(shadowHome, ".gemini", "antigravity-cli");
    const logDir = path.join(cliDir, "log");
    const crashDir = path.join(cliDir, "crashes");
    fs.mkdirSync(logDir, { recursive: true });
    fs.mkdirSync(crashDir, { recursive: true });

    const baseTime = Date.now() - 100_000;
    for (let i = 0; i < 6; i += 1) {
      const logFile = path.join(logDir, `cli-${i}.log`);
      fs.writeFileSync(logFile, `log-${i}`);
      const t = new Date(baseTime + i * 1000);
      fs.utimesSync(logFile, t, t);
    }
    // 把最老的 cli-0.log 设为 cli.log 当前指向的活动日志（需文件软链权限）
    const canSym = canCreateFileSymlink();
    if (canSym) {
      fs.symlinkSync(path.join("log", "cli-0.log"), path.join(cliDir, "cli.log"));
    }

    for (let i = 0; i < 4; i += 1) {
      const crashFile = path.join(crashDir, `crash-${i}.dmp`);
      fs.writeFileSync(crashFile, `crash-${i}`);
      const t = new Date(baseTime + i * 1000);
      fs.utimesSync(crashFile, t, t);
    }

    const res = prepareShadowHome(shadowHome, {
      hostHome,
      maxLogFiles: 2,
      maxCrashFiles: 1,
      pruneIntervalMs: 0,
    });

    if (canSym) {
      // 6 个日志留最新的 2 个 (cli-4, cli-5) + 受保护的活动日志 cli-0 = 删掉 3 个
      assert.equal(res.prunedLogs, 3);
      assert.deepEqual(fs.readdirSync(logDir).sort(), ["cli-0.log", "cli-4.log", "cli-5.log"]);
    } else {
      // 无文件软链权限时只保留最新 2 个
      assert.equal(res.prunedLogs, 4);
      assert.deepEqual(fs.readdirSync(logDir).sort(), ["cli-4.log", "cli-5.log"]);
    }
    assert.equal(res.prunedCrashes, 3);
    assert.deepEqual(fs.readdirSync(crashDir).sort(), ["crash-3.dmp"]);
  } finally {
    cleanup();
  }
});

test("buildShadowEnv 默认禁用 agy 后台自更新并支持显式覆盖", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    const defaultEnv = buildShadowEnv(shadowHome, { hostHome, baseEnv: { HOME: hostHome } });
    assert.equal(defaultEnv.AGY_CLI_DISABLE_AUTO_UPDATE, "true");

    const explicitEnv = buildShadowEnv(shadowHome, {
      hostHome,
      baseEnv: { HOME: hostHome },
      extraEnv: { AGY_CLI_DISABLE_AUTO_UPDATE: "false" },
    });
    assert.equal(explicitEnv.AGY_CLI_DISABLE_AUTO_UPDATE, "false");
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 仅首次复制宿主非空 settings.json 且绝不覆盖账号已有配置", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    const hostSettings = path.join(hostHome, ".gemini", "antigravity-cli", "settings.json");
    const shadowSettings = path.join(shadowHome, ".gemini", "antigravity-cli", "settings.json");
    fs.mkdirSync(path.dirname(hostSettings), { recursive: true });

    // 空文件不应复制
    fs.writeFileSync(hostSettings, "");
    const resEmpty = prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.equal(resEmpty.seededSettings, false);
    const emptySettings = JSON.parse(fs.readFileSync(shadowSettings, "utf8"));
    assert.equal(emptySettings.theme, undefined);
    assert.ok(Array.isArray(emptySettings.permissions.allow));
    // 写入非空宿主配置，seedSettings=false 时仍跳过
    fs.writeFileSync(hostSettings, '{"theme":"dark"}\n');
    const resDisabled = prepareShadowHome(shadowHome, {
      hostHome,
      seedSettings: false,
      pruneIntervalMs: 0,
    });
    assert.equal(resDisabled.seededSettings, false);
    const disabledSettings = JSON.parse(fs.readFileSync(shadowSettings, "utf8"));
    assert.equal(disabledSettings.theme, undefined);
    // 默认开启时首次复制为独立副本（非软链）
    // 用未初始化的新账号状态验证宿主种子复制（前两次已生成权限配置）
    fs.rmSync(shadowSettings);
    const resSeeded = prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.equal(resSeeded.seededSettings, true);
    assert.equal(fs.lstatSync(shadowSettings).isSymbolicLink(), false);
    assert.equal(JSON.parse(fs.readFileSync(shadowSettings, "utf8")).theme, "dark");
    // 修改账号副本后再次 prepare，绝不回滚或覆盖
    fs.writeFileSync(shadowSettings, '{"theme":"light"}\n');
    fs.writeFileSync(hostSettings, '{"theme":"ocean"}\n');
    const resAgain = prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.equal(resAgain.seededSettings, false);
    assert.equal(JSON.parse(fs.readFileSync(shadowSettings, "utf8")).theme, "light");
  } finally {
    cleanup();
  }
});


test("prepareShadowHome 幂等合并沙盒权限并保留账号已有规则", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    fs.mkdirSync(path.join(hostHome, ".nvm"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".gradle"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".cache"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, "Android", "Sdk"), { recursive: true });
    const settingsPath = path.join(shadowHome, ".gemini", "antigravity-cli", "settings.json");
    fs.mkdirSync(path.dirname(settingsPath), { recursive: true });
    fs.writeFileSync(settingsPath, JSON.stringify({
      theme: "ocean",
      permissions: {
        allow: ["command(git)", `write_file(${path.join(hostHome, ".gradle")})`],
        deny: ["command(rm -rf)"],
      },
    }));

    const first = prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.ok(first.sandboxPermissionsAdded > 0);
    const merged = JSON.parse(fs.readFileSync(settingsPath, "utf8"));
    assert.equal(merged.theme, "ocean");
    assert.deepEqual(merged.permissions.deny, ["command(rm -rf)"]);
    assert.ok(merged.permissions.allow.includes("command(git)"));
    assert.ok(merged.permissions.allow.includes(`read_file(${path.join(hostHome, ".nvm")})`));
    assert.ok(merged.permissions.allow.includes(`read_file(${path.join(hostHome, "Android", "Sdk")})`));
    assert.ok(merged.permissions.allow.includes(`write_file(${path.join(hostHome, ".gradle")})`));
    assert.ok(merged.permissions.allow.includes(`write_file(${path.join(hostHome, ".cache")})`));
    assert.ok(merged.permissions.allow.includes("read_url(services.gradle.org)"));
    assert.ok(merged.permissions.allow.includes("read_url(repo.maven.apache.org)"));
    assert.ok(merged.permissions.allow.includes("read_url(registry.npmjs.org)"));
    // 沙盒内物理上不可能的命令（SSH/docker/adb）用 command(...) 放到宿主机跑
    assert.ok(merged.permissions.allow.includes("command(ssh)"));
    assert.ok(merged.permissions.allow.includes("command(adb)"));
    assert.ok(merged.permissions.allow.includes("command(systemctl)"));
    // 绝不放行 sudo：那等于取消沙盒
    assert.equal(merged.permissions.allow.includes("command(sudo)"), false);
    const globalConfig = JSON.parse(fs.readFileSync(
      path.join(shadowHome, ".gemini", "config", "config.json"),
      "utf8",
    ));
    assert.ok(globalConfig.userSettings.globalPermissionGrants.allow.includes(
      `write_file(${path.join(hostHome, ".gradle")})`,
    ));
    const projectConfig = JSON.parse(fs.readFileSync(
      path.join(shadowHome, ".gemini", "config", "projects", "default-cli-project.json"),
      "utf8",
    ));
    assert.equal(projectConfig.id, "default-cli-project");
    assert.ok(projectConfig.permissionGrants.permissionGrants.allow.includes(
      "read_url(services.gradle.org)",
    ));

    const second = prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.equal(second.sandboxPermissionsAdded, 0);
    assert.deepEqual(
      JSON.parse(fs.readFileSync(settingsPath, "utf8")).permissions.allow,
      merged.permissions.allow,
    );
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 不覆盖损坏的 settings.json 或跟随其符号链接", () => {
  const { root, hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    const settingsPath = path.join(shadowHome, ".gemini", "antigravity-cli", "settings.json");
    fs.mkdirSync(path.dirname(settingsPath), { recursive: true });
    fs.writeFileSync(settingsPath, "{broken");
    prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
    assert.equal(fs.readFileSync(settingsPath, "utf8"), "{broken");
    assert.equal(fs.readFileSync(settingsPath, "utf8"), "{broken");

    if (canCreateFileSymlink()) {
      const target = path.join(root, "shared-settings.json");
      fs.writeFileSync(target, "{}\n");
      fs.rmSync(settingsPath);
      fs.symlinkSync(target, settingsPath);
      prepareShadowHome(shadowHome, { hostHome, pruneIntervalMs: 0 });
      assert.equal(fs.readFileSync(target, "utf8"), "{}\n");
      assert.equal(fs.readFileSync(target, "utf8"), "{}\n");
    }
  } finally {
    cleanup();
  }
});

test("ensureHostSandboxPermissions 把同一套规则写进宿主全局 grant 且幂等", () => {
  const { hostHome, cleanup } = makeTempPair();
  try {
    fs.mkdirSync(path.join(hostHome, ".gradle"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".gemini", "config"), { recursive: true });
    const globalSettings = path.join(hostHome, ".gemini", "antigravity-cli", "settings.json");
    fs.mkdirSync(path.dirname(globalSettings), { recursive: true });
    fs.writeFileSync(globalSettings, JSON.stringify({ theme: "dark" }));
    const globalConfigPath = path.join(hostHome, ".gemini", "config", "config.json");
    fs.writeFileSync(globalConfigPath, JSON.stringify({ plugins: { swarm: { enabled: true } } }));

    const added = ensureHostSandboxPermissions(hostHome);
    assert.ok(added > 0);

    const settings = JSON.parse(fs.readFileSync(globalSettings, "utf8"));
    assert.equal(settings.theme, "dark");
    // 沙盒网络白名单必须覆盖 Git 托管，否则沙盒内 git clone / push 一律 403
    assert.ok(settings.permissions.allow.includes("read_url(github.com)"));
    assert.ok(settings.permissions.allow.includes("read_url(pypi.org)"));
    assert.ok(settings.permissions.allow.includes("read_url(proxy.golang.org)"));
    assert.ok(settings.permissions.allow.includes(`write_file(${path.join(hostHome, ".gradle")})`));
    assert.ok(settings.permissions.allow.includes("command(ssh)"));
    assert.ok(settings.permissions.allow.includes("command(docker)"));

    const globalConfig = JSON.parse(fs.readFileSync(globalConfigPath, "utf8"));
    assert.equal(globalConfig.plugins.swarm.enabled, true);
    assert.ok(globalConfig.userSettings.globalPermissionGrants.allow.includes("read_url(github.com)"));

    const projectConfig = JSON.parse(fs.readFileSync(
      path.join(hostHome, ".gemini", "config", "projects", "default-cli-project.json"),
      "utf8",
    ));
    assert.ok(projectConfig.permissionGrants.permissionGrants.allow.includes("read_url(github.com)"));

    assert.equal(ensureHostSandboxPermissions(hostHome), 0);
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 写入 keyring 跳过时间戳以避免影子 HOME 5s 超时与串号", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    prepareShadowHome(shadowHome, { hostHome, seedSettings: false, sandboxPermissions: false });
    const markerPath = path.join(
      shadowHome,
      ".gemini",
      "antigravity-cli",
      "cache",
      "antigravity-keyring-unavailable",
    );
    assert.equal(fs.existsSync(markerPath), true);
    const content = fs.readFileSync(markerPath, "utf8").trim();
    assert.match(content, /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/);
    assert.ok(Number.isFinite(Date.parse(content)));

    // 宿主 HOME 本身不写该标记
    prepareShadowHome(hostHome, { hostHome, seedSettings: false, sandboxPermissions: false });
    assert.equal(
      fs.existsSync(
        path.join(hostHome, ".gemini", "antigravity-cli", "cache", "antigravity-keyring-unavailable"),
      ),
      false,
    );
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 同步宿主 plugins、commands、GEMINI.md 与 rules 软链", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    fs.mkdirSync(path.join(hostHome, ".gemini", "config", "plugins", "magic-context"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".gemini", "antigravity-cli", "commands"), { recursive: true });
    fs.mkdirSync(path.join(hostHome, ".gemini", "rules"), { recursive: true });
    fs.writeFileSync(path.join(hostHome, ".gemini", "GEMINI.md"), "# Global Rules\n", "utf8");

    prepareShadowHome(shadowHome, { hostHome, seedSettings: false, sandboxPermissions: false });

    assert.equal(fs.lstatSync(path.join(shadowHome, ".gemini", "config", "plugins")).isSymbolicLink(), true);
    assert.equal(fs.lstatSync(path.join(shadowHome, ".gemini", "antigravity-cli", "commands")).isSymbolicLink(), true);
    assert.equal(fs.lstatSync(path.join(shadowHome, ".gemini", "rules")).isSymbolicLink(), true);
    if (canCreateFileSymlink()) {
      assert.equal(fs.lstatSync(path.join(shadowHome, ".gemini", "GEMINI.md")).isSymbolicLink(), true);
    } else {
      assert.equal(
        fs.readFileSync(path.join(shadowHome, ".gemini", "GEMINI.md"), "utf8"),
        "# Global Rules\n",
      );
    }
  } finally {
    cleanup();
  }
});

test("prepareShadowHome 在影子 plugins 已是真实目录时补齐宿主子插件软链并合并 config.json 元数据", () => {
  const { hostHome, shadowHome, cleanup } = makeTempPair();
  try {
    const hostPluginsDir = path.join(hostHome, ".gemini", "config", "plugins");
    const shadowPluginsDir = path.join(shadowHome, ".gemini", "config", "plugins");
    fs.mkdirSync(path.join(hostPluginsDir, "magic-context"), { recursive: true });
    fs.mkdirSync(path.join(hostPluginsDir, "chrome-devtools-plugin"), { recursive: true });
    fs.mkdirSync(path.join(hostPluginsDir, "mobbin"), { recursive: true });

    fs.mkdirSync(path.join(shadowPluginsDir, "local-only"), { recursive: true });
    fs.writeFileSync(path.join(shadowPluginsDir, "local-only", "plugin.json"), "{}");
    createDirectoryLinkSync(path.join(hostPluginsDir, "magic-context"), path.join(shadowPluginsDir, "magic-context"));
    // 模拟宿主卸载某插件后遗留的失效子软链
    createDirectoryLinkSync(path.join(hostPluginsDir, "removed-plugin"), path.join(shadowPluginsDir, "removed-plugin"));

    fs.writeFileSync(
      path.join(hostHome, ".gemini", "config", "config.json"),
      JSON.stringify({
        plugins: {
          "magic-context": { enabled: true },
          "chrome-devtools-plugin": { enabled: true, installedFrom: { marketplace: "antigravity-plugins-official" } },
          mobbin: { installedFrom: { marketplace: "antigravity-plugins-partners" } },
          "ghost-plugin": { enabled: true },
          swarm: { enabled: true },
        },
      }),
    );
    fs.writeFileSync(
      path.join(shadowHome, ".gemini", "config", "config.json"),
      JSON.stringify({
        plugins: {
          swarm: { enabled: true },
          "chrome-devtools-plugin": { enabled: false },
        },
      }),
    );

    const res = prepareShadowHome(shadowHome, { hostHome, seedSettings: false, sandboxPermissions: false });

    assert.equal(fs.lstatSync(shadowPluginsDir).isSymbolicLink(), false);
    assert.equal(fs.lstatSync(path.join(shadowPluginsDir, "mobbin")).isSymbolicLink(), true);
    assert.equal(fs.lstatSync(path.join(shadowPluginsDir, "chrome-devtools-plugin")).isSymbolicLink(), true);
    assert.equal(fs.lstatSync(path.join(shadowPluginsDir, "local-only")).isSymbolicLink(), false);
    assert.equal(fs.existsSync(path.join(shadowPluginsDir, "removed-plugin")), false);
    assert.throws(() => fs.lstatSync(path.join(shadowPluginsDir, "removed-plugin")));

    assert.equal(res.syncedPluginConfigs, 2); // magic-context + mobbin；chrome-devtools-plugin 保留账号覆盖，ghost-plugin 无目录跳过
    const shadowCfg = JSON.parse(
      fs.readFileSync(path.join(shadowHome, ".gemini", "config", "config.json"), "utf8"),
    );
    assert.deepEqual(shadowCfg.plugins.swarm, { enabled: true });
    assert.deepEqual(shadowCfg.plugins["chrome-devtools-plugin"], { enabled: false });
    assert.deepEqual(shadowCfg.plugins["magic-context"], { enabled: true });
    assert.deepEqual(shadowCfg.plugins.mobbin, { installedFrom: { marketplace: "antigravity-plugins-partners" } });
    assert.equal(shadowCfg.plugins["ghost-plugin"], undefined);

    // 幂等性
    const res2 = prepareShadowHome(shadowHome, { hostHome, seedSettings: false, sandboxPermissions: false });
    assert.equal(res2.syncedPluginConfigs, 0);
  } finally {
    cleanup();
  }
});

test("logShadowHomePluginSync 仅在确有新增时输出，且带调用方标签与影子 HOME 路径", () => {
  const logs: string[] = [];
  const original = console.log;
  console.log = (...args: unknown[]) => {
    logs.push(args.map((v) => String(v)).join(" "));
  };
  try {
    logShadowHomePluginSync(
      "/shadow/agy",
      { linked: [], seededSettings: false, syncedPluginConfigs: 0, sandboxPermissionsAdded: 0, prunedLogs: 0, prunedCrashes: 0 },
      "agy acp",
    );
    assert.deepEqual(logs, []);

    logShadowHomePluginSync(
      "/shadow/agy",
      { linked: ["a", "b"], seededSettings: false, syncedPluginConfigs: 2, sandboxPermissionsAdded: 0, prunedLogs: 0, prunedCrashes: 0 },
      "agy acp",
    );
    assert.equal(logs.length, 1);
    assert.match(logs[0] ?? "", /^\[ShadowHome\] agy acp \/shadow\/agy: /);
    assert.match(logs[0] ?? "", /同步宿主插件元数据 2 项/);
    assert.match(logs[0] ?? "", /新增宿主软链 2 条/);
  } finally {
    console.log = original;
  }
});

test("buildShadowEnv 与 stripAgyHostAuthEnv 剥离宿主机 Google/Vertex/Electron 干扰变量并保留显式 extraEnv", () => {
  const dirtyHostEnv: NodeJS.ProcessEnv = {
    PATH: "/usr/bin",
    GEMINI_API_KEY: "host-gemini-key",
    GOOGLE_API_KEY: "host-google-key",
    GOOGLE_APPLICATION_CREDENTIALS: "/tmp/sa.json",
    GOOGLE_CLOUD_PROJECT: "host-gcp",
    GOOGLE_GENAI_USE_VERTEXAI: "true",
    ELECTRON_RUN_AS_NODE: "1",
    CHROME_CRASHPAD_PIPE_NAME: "/tmp/crashpad",
    CUSTOM_KEEP: "yes",
  };

  const stripped = stripAgyHostAuthEnv(dirtyHostEnv, { GOOGLE_CLOUD_PROJECT: "explicit-gcp" });
  assert.equal(stripped.GEMINI_API_KEY, undefined);
  assert.equal(stripped.GOOGLE_API_KEY, undefined);
  assert.equal(stripped.GOOGLE_APPLICATION_CREDENTIALS, undefined);
  assert.equal(stripped.GOOGLE_GENAI_USE_VERTEXAI, undefined);
  assert.equal(stripped.ELECTRON_RUN_AS_NODE, undefined);
  assert.equal(stripped.CHROME_CRASHPAD_PIPE_NAME, undefined);
  assert.equal(stripped.GOOGLE_CLOUD_PROJECT, "explicit-gcp");
  assert.equal(stripped.CUSTOM_KEEP, "yes");

  const shadow = buildShadowEnv("/tmp/shadow-home", {
    baseEnv: dirtyHostEnv,
    hostHome: "/tmp/host-home",
    existsSync: () => false,
  });
  assert.equal(shadow.HOME, "/tmp/shadow-home");
  assert.equal(shadow.GEMINI_API_KEY, undefined);
  assert.equal(shadow.GOOGLE_APPLICATION_CREDENTIALS, undefined);
  assert.equal(shadow.ELECTRON_RUN_AS_NODE, undefined);
  assert.equal(shadow.CUSTOM_KEEP, "yes");
});

test("buildShadowEnv 在迁移 HOME 时保留宿主机 mise 配置与数据目录", () => {
  const hostHome = "/tmp/real-mise-home";
  const shadow = buildShadowEnv("/tmp/shadow-home", {
    baseEnv: { PATH: "/usr/bin" },
    hostHome,
    platform: "linux",
    existsSync: (p) =>
      p === path.join(hostHome, ".config", "mise") ||
      p === path.join(hostHome, ".local", "share", "mise"),
  });
  assert.equal(shadow.MISE_CONFIG_DIR, path.join(hostHome, ".config", "mise"));
  assert.equal(shadow.MISE_DATA_DIR, path.join(hostHome, ".local", "share", "mise"));
});
