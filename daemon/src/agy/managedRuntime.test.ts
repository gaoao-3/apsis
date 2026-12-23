import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  createDirectoryLinkSync,
  normalizeLinkTarget,
  samePathForPlatform,
} from "../platform.ts";
import { canCreateFileSymlink } from "../testUtils.ts";

import {
  antigravityCliTarget,
  antigravityNeedsDisableRunWorkflow,
  antigravitySupportsEagerMcpServers,
  AntigravityManagedRuntimeService,
  buildAntigravitySessionMeta,
  isAgyCliBinaryName,
  parseAntigravityCliRelease,
  resolveEffectiveAgyAuthMethod,
  validateAntigravityAuthConfig,
} from "./managedRuntime.ts";

function makeTempDir(): { readonly dir: string; readonly cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-managed-rt-"));
  return {
    dir,
    cleanup: () => fs.rmSync(dir, { recursive: true, force: true }),
  };
}

test("antigravityCliTarget 与 parseAntigravityCliRelease 严格校验官方清单 URL 与 SHA-512", () => {
  assert.equal(antigravityCliTarget("linux", "x64", false), "linux_amd64");
  assert.equal(antigravityCliTarget("linux", "arm64", true), "linux_arm64_musl");
  assert.equal(antigravityCliTarget("darwin", "arm64"), "darwin_arm64");
  assert.equal(antigravityCliTarget("win32", "x64"), "windows_amd64");

  const validSha512 = "a".repeat(128);
  const parsed = parseAntigravityCliRelease(
    {
      version: "1.5.30",
      url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-6546581994995712/linux-x64/cli_linux_x64.tar.gz",
      sha512: validSha512,
    },
    "linux",
    "x64",
    false,
  );
  assert.ok(parsed);
  assert.equal(parsed.version, "1.5.30");
  assert.equal(parsed.format, "tar.gz");
  assert.equal(parsed.executable.name, "antigravity");

  // 恶意镜像域名或长度不足的 sha512 必须被拒绝
  assert.equal(
    parseAntigravityCliRelease(
      {
        version: "1.5.30",
        url: "https://evil.example/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: validSha512,
      },
      "linux",
      "x64",
    ),
    null,
  );
  assert.equal(
    parseAntigravityCliRelease(
      {
        version: "1.5.30",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: "deadbeef",
      },
      "linux",
      "x64",
    ),
    null,
  );

  assert.equal(isAgyCliBinaryName("/usr/local/bin/agy"), true);
  assert.equal(isAgyCliBinaryName("/opt/antigravity/antigravity"), true);
  assert.equal(isAgyCliBinaryName("/opt/antigravity/agy_acp_server.par"), false);

  assert.equal(antigravityNeedsDisableRunWorkflow("1.4.5"), true);
  assert.equal(antigravityNeedsDisableRunWorkflow("1.5.30"), false);
});

test("AntigravityManagedRuntimeService 完成动态清单拉取、SHA-512 校验、安装、升级清理旧版、prepareSpawnSpec 与卸载", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const archiveV1 = Buffer.from("FAKE_TAR_GZ_1530");
    const shaV1 = crypto.createHash("sha512").update(archiveV1).digest("hex");
    const archiveV2 = Buffer.from("FAKE_TAR_GZ_1531");
    const shaV2 = crypto.createHash("sha512").update(archiveV2).digest("hex");
    let currentTargetVersion: "1.5.30" | "1.5.31" = "1.5.30";
    let stoppedCount = 0;

    const userHome = path.join(dir, "user-home");
    fs.mkdirSync(path.join(userHome, ".gemini", "config", "rules"), { recursive: true });
    fs.writeFileSync(path.join(userHome, ".gemini", "GEMINI.md"), "# global rules\n");
    fs.writeFileSync(path.join(userHome, ".gemini", "AGENTS.md"), "# global agents\n");

    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      userHome,
      discoverPathCli: () => null,
      fetchLatestRelease: async () =>
        currentTargetVersion === "1.5.30"
          ? {
              version: "1.5.30",
              url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
              sha512: shaV1,
              archiveBytes: archiveV1.length,
              executable: { name: "antigravity" },
              format: "tar.gz",
            }
          : {
              version: "1.5.31",
              url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.31-2/linux-x64/cli_linux_x64.tar.gz",
              sha512: shaV2,
              archiveBytes: archiveV2.length,
              executable: { name: "antigravity" },
              format: "tar.gz",
            },
      fetchImpl: (async (input: string | URL | Request) => {
        const u = String(input);
        const body = u.includes("1.5.31") ? archiveV2 : archiveV1;
        return new Response(body, {
          status: 200,
          headers: { "content-length": String(body.length) },
        });
      }) as typeof fetch,
      extractArchive: async (_archivePath, destDir) => {
        fs.writeFileSync(path.join(destDir, "antigravity"), "#!/bin/sh\necho ok\n");
      },
      validateBinary: async (execPath) => {
        assert.ok(fs.readFileSync(execPath, "utf8").includes("echo ok"));
      },
      onBeforeRuntimeStop: () => {
        stoppedCount += 1;
      },
    });

    assert.equal(service.getStatus().installed, false);
    assert.equal(service.getStatus().source, "uninstalled");

    // 1. 安装 1.5.30
    const installed = await service.startInstall();
    assert.equal(installed.installed, true);
    assert.equal(installed.managedInstalled, true);
    assert.equal(installed.source, "managed");
    assert.equal(installed.activeVersion, "1.5.30");
    assert.equal(installed.harnessPath, null);
    assert.equal(installed.updateAvailable, false);
    assert.equal(installed.install.phase, "ready");
    assert.equal(stoppedCount, 1);

    // 2. 检测到官方新版 1.5.31 → 一键升级并清理旧版 1.5.30 目录
    currentTargetVersion = "1.5.31";
    const checked = await service.checkForUpdate(true);
    assert.equal(checked.latestVersion, "1.5.31");
    assert.equal(checked.updateAvailable, true);

    const upgraded = await service.startInstall({ forceUpdate: true });
    assert.equal(upgraded.activeVersion, "1.5.31");
    assert.equal(upgraded.updateAvailable, false);
    assert.equal(fs.existsSync(path.join(service.runtimeDir, "1.5.30")), false);
    assert.equal(fs.existsSync(path.join(service.runtimeDir, "1.5.31", "antigravity")), true);

    // 3. 写入 API Key 后接口只暴露 hasApiKey，spawn env 带 AGY_CLI_DISABLE_AUTO_UPDATE=true 与 --gemini-dir，且桥接规则/AGENTS.md
    await service.updateConfig({
      authMethod: "gemini-api-key",
      apiKey: "AIza-test-secret-key",
    });
    const publicStatus = service.getStatus();
    assert.equal(publicStatus.config.hasApiKey, true);
    assert.equal(publicStatus.signedIn, true);
    assert.equal(publicStatus.configIssue, null);

    const spec = service.prepareSpawnSpec(dir, undefined, { processPerSession: true });
    assert.equal(spec.source, "managed");
    assert.equal(spec.isCli, true);
    assert.deepEqual(spec.args, [
      "acp",
      "--gemini-dir",
      service.profileDir,
      "--app-data-dir",
      "antigravity-acp",
      "--process-per-session",
    ]);
    assert.equal(spec.env.GEMINI_HOME, service.profileDir);
    assert.equal(spec.env.GEMINI_API_KEY, "AIza-test-secret-key");
    assert.equal(spec.env.AGY_CLI_DISABLE_AUTO_UPDATE, "true");
    assert.equal(spec.env.AGY_ACP_FORCE_FILE_STORAGE, "1");
    assert.equal(spec.processTempDir, null);
    if (canCreateFileSymlink()) {
      assert.equal(fs.lstatSync(path.join(service.profileDir, "GEMINI.md")).isSymbolicLink(), true);
      assert.equal(fs.lstatSync(path.join(service.profileDir, "AGENTS.md")).isSymbolicLink(), true);
    } else {
      assert.equal(fs.readFileSync(path.join(service.profileDir, "GEMINI.md"), "utf8"), "# global rules\n");
      assert.equal(fs.readFileSync(path.join(service.profileDir, "AGENTS.md"), "utf8"), "# global agents\n");
    }
    assert.equal(fs.lstatSync(path.join(service.profileDir, "config", "rules")).isSymbolicLink(), true);

    // 4. 卸载托管运行时：移除二进制但保留登录凭据
    const afterUninstall = await service.uninstallManaged();
    assert.equal(afterUninstall.managedInstalled, false);
    assert.equal(afterUninstall.config.hasApiKey, true);
  } finally {
    cleanup();
  }
});

test("AntigravityManagedRuntimeService 在 SHA-512 不匹配、超限流、软链逃逸时拒绝安装，并支持 ~/ 展开与 disposable 清理", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    // 1. SHA-512 不匹配
    const badHash = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.5.30",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: "0".repeat(128),
        archiveBytes: 5,
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
      fetchImpl: (async () => new Response(Buffer.from("WRONG"), { status: 200 })) as typeof fetch,
      extractArchive: async () => {},
    });
    await assert.rejects(() => badHash.startInstall(), /SHA-512/);
    assert.equal(badHash.getStatus().managedInstalled, false);

    // 2. 超限下载流立刻中止
    const oversized = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.5.30",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: "0".repeat(128),
        archiveBytes: 10,
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
      fetchImpl: (async () => new Response(Buffer.alloc(64, 0x41), { status: 200 })) as typeof fetch,
      extractArchive: async () => {},
    });
    await assert.rejects(() => oversized.startInstall(), /超出官方校验上限/);

    // 3. 解压产物若为软链应被拒绝
    const goodBytes = Buffer.from("GOOD");
    const goodSha = crypto.createHash("sha512").update(goodBytes).digest("hex");
    const outsideTarget = path.join(dir, "outside-bin");
    fs.writeFileSync(outsideTarget, "#!/bin/sh\n", { mode: 0o755 });
    const symlinkInstaller = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.5.30",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: goodSha,
        archiveBytes: goodBytes.length,
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
      fetchImpl: (async () => new Response(goodBytes, { status: 200 })) as typeof fetch,
      extractArchive: async (_zip, destDir) => {
        if (canCreateFileSymlink()) {
          fs.symlinkSync(outsideTarget, path.join(destDir, "antigravity"));
        } else {
          const outsideDir = path.join(dir, "outside-bin-dir");
          fs.mkdirSync(outsideDir, { recursive: true });
          createDirectoryLinkSync(outsideDir, path.join(destDir, "antigravity"));
        }
      },
    });
    await assert.rejects(() => symlinkInstaller.startInstall(), /缺少可执行文件/);

    // 4. ~/ 展开 + 非法非字符串入参拦截 + removeDisposableSessionFiles 安全守卫
    const homeDir = path.join(dir, "mock-home");
    const customBin = path.join(homeDir, "bin", "agy");
    fs.mkdirSync(path.dirname(customBin), { recursive: true });
    fs.writeFileSync(customBin, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    const cfgService = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      userHome: homeDir,
      discoverPathCli: () => null,
    });
    await assert.rejects(
      () => cfgService.updateConfig({ binaryPath: 123 as unknown as string }),
      /binaryPath 必须是字符串/,
    );
    await cfgService.updateConfig({ binaryPath: "~/bin/agy" });
    const resolved = cfgService.resolveInstallation();
    assert.ok(resolved);
    assert.equal(resolved.source, "custom");
    assert.equal(resolved.executablePath, customBin);

    const sidOwned = "11111111-2222-4333-8444-555555555555";
    const sidForeign = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";
    const convDir = path.join(cfgService.acpDir, "conversations");
    const brainOwned = path.join(cfgService.acpDir, "brain", sidOwned);
    fs.mkdirSync(convDir, { recursive: true });
    fs.mkdirSync(brainOwned, { recursive: true });
    fs.writeFileSync(path.join(convDir, `${sidOwned}.db`), "db");
    fs.writeFileSync(path.join(convDir, `${sidOwned}.meta`), JSON.stringify({ cwd: "/tmp/disposable-1" }));
    fs.writeFileSync(path.join(convDir, `${sidForeign}.db`), "db");
    fs.writeFileSync(path.join(convDir, `${sidForeign}.meta`), JSON.stringify({ cwd: "/repo/real-project" }));

    cfgService.removeDisposableSessionFiles(sidOwned, "/tmp/disposable-1");
    cfgService.removeDisposableSessionFiles(sidForeign, "/tmp/disposable-1");
    assert.equal(fs.existsSync(path.join(convDir, `${sidOwned}.db`)), false);
    assert.equal(fs.existsSync(brainOwned), false);
    assert.equal(fs.existsSync(path.join(convDir, `${sidForeign}.db`)), true);
  } finally {
    cleanup();
  }
});

test("managedRuntime: syncUserConfigIntoProfile 同步宿主 plugins、config.json 插件元数据与沙盒白名单（不覆写本地条目）", () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const userHome = path.join(dir, "host-home");
    const hostPluginsDir = path.join(userHome, ".gemini", "config", "plugins");
    fs.mkdirSync(path.join(hostPluginsDir, "magic-context"), { recursive: true });
    fs.mkdirSync(path.join(hostPluginsDir, "mobbin"), { recursive: true });
    fs.writeFileSync(
      path.join(userHome, ".gemini", "config", "config.json"),
      JSON.stringify(
        {
          plugins: {
            "magic-context": { enabled: true, source: "host" },
            mobbin: { enabled: false, source: "host" },
            "ghost-plugin": { enabled: true, source: "missing-dir" },
            swarm: { enabled: true, source: "builtin" },
          },
        },
        null,
        2,
      ),
    );

    const dataDir = path.join(dir, "keycode-data");
    const service = new AntigravityManagedRuntimeService({
      dataDir,
      platform: "linux",
      arch: "x64",
      userHome,
      discoverPathCli: () => null,
    });

    // 预置 profile 本地自定义插件目录与 config.json 覆盖项（不得被宿主覆盖）
    const profilePluginsDir = path.join(service.profileDir, "config", "plugins");
    fs.mkdirSync(path.join(profilePluginsDir, "local-only"), { recursive: true });
    fs.writeFileSync(
      path.join(service.profileDir, "config", "config.json"),
      JSON.stringify({ plugins: { swarm: { enabled: false, localOverride: true } } }, null, 2),
    );

    service.syncUserConfigIntoProfile();

    // 1. 非空真实 plugins 目录按子项合并软链，保留本地目录
    assert.equal(fs.lstatSync(profilePluginsDir).isSymbolicLink(), false);
    assert.equal(fs.existsSync(path.join(profilePluginsDir, "local-only")), true);
    assert.equal(fs.lstatSync(path.join(profilePluginsDir, "magic-context")).isSymbolicLink(), true);
    assert.equal(fs.lstatSync(path.join(profilePluginsDir, "mobbin")).isSymbolicLink(), true);

    // 2. config.json 补齐已存在目录的宿主插件，跳过不存在目录的 ghost-plugin，不覆盖本地 swarm
    const mergedCfg = JSON.parse(
      fs.readFileSync(path.join(service.profileDir, "config", "config.json"), "utf8"),
    ) as {
      plugins: Record<string, Record<string, unknown>>;
      userSettings?: { globalPermissionGrants?: { allow?: string[] } };
    };
    assert.deepEqual(mergedCfg.plugins.swarm, { enabled: false, localOverride: true });
    assert.deepEqual(mergedCfg.plugins["magic-context"], { enabled: true, source: "host" });
    assert.deepEqual(mergedCfg.plugins.mobbin, { enabled: false, source: "host" });
    assert.equal(mergedCfg.plugins["ghost-plugin"], undefined);

    // 3. 三层沙盒白名单（antigravity-acp/settings.json + config.json + default-cli-project.json）
    assert.ok(mergedCfg.userSettings?.globalPermissionGrants?.allow?.includes("command(git)"));
    const acpSettings = JSON.parse(
      fs.readFileSync(path.join(service.acpDir, "settings.json"), "utf8"),
    ) as { permissions?: { allow?: string[] } };
    assert.ok(acpSettings.permissions?.allow?.includes("command(adb)"));
    const defaultProj = JSON.parse(
      fs.readFileSync(path.join(service.profileDir, "config", "projects", "default-cli-project.json"), "utf8"),
    ) as { id?: string; permissionGrants?: { permissionGrants?: { allow?: string[] } } };
    assert.equal(defaultProj.id, "default-cli-project");
    assert.ok(defaultProj.permissionGrants?.permissionGrants?.allow?.includes("read_url(github.com)"));

    // 4. prepareSpawnSpec 保留 settings.json 里已持久化的自定义权限，不整文件覆盖
    const fakeCli = path.join(service.runtimeDir, "1.5.30", "antigravity");
    fs.mkdirSync(path.dirname(fakeCli), { recursive: true });
    fs.writeFileSync(fakeCli, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    const settingsPath = path.join(service.acpDir, "settings.json");
    fs.writeFileSync(
      settingsPath,
      JSON.stringify({
        permissions: { allow: ["custom_allow_always(foo)"], deny: ["custom_deny(bar)"] },
        customFlag: "keep-me",
      }),
    );
    service.prepareSpawnSpec(dir);
    const updatedSettings = JSON.parse(fs.readFileSync(settingsPath, "utf8")) as {
      auth?: { type?: string };
      customFlag?: string;
      permissions?: { allow?: string[]; deny?: string[] };
    };
    assert.equal(updatedSettings.auth?.type, "oauth-personal");
    assert.equal(updatedSettings.customFlag, "keep-me");
    assert.ok(updatedSettings.permissions?.allow?.includes("custom_allow_always(foo)"));
    assert.ok(updatedSettings.permissions?.deny?.includes("custom_deny(bar)"));
  } finally {
    cleanup();
  }
});

test("managedRuntime 下载后二进制冒烟校验失败时保留原有可用版本与 active.json", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const archiveGood = Buffer.from("GOOD_ARCHIVE_1530");
    const shaGood = crypto.createHash("sha512").update(archiveGood).digest("hex");
    const archiveBroken = Buffer.from("BROKEN_ARCHIVE_1531");
    const shaBroken = crypto.createHash("sha512").update(archiveBroken).digest("hex");
    let target: "1.5.30" | "1.5.31" = "1.5.30";

    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      userHome: path.join(dir, "home"),
      discoverPathCli: () => null,
      fetchLatestRelease: async () =>
        target === "1.5.30"
          ? {
              version: "1.5.30",
              url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.30-1/linux-x64/cli_linux_x64.tar.gz",
              sha512: shaGood,
              archiveBytes: archiveGood.length,
              executable: { name: "antigravity" },
              format: "tar.gz",
            }
          : {
              version: "1.5.31",
              url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.31-1/linux-x64/cli_linux_x64.tar.gz",
              sha512: shaBroken,
              archiveBytes: archiveBroken.length,
              executable: { name: "antigravity" },
              format: "tar.gz",
            },
      fetchImpl: (async (input: string | URL | Request) => {
        const body = String(input).includes("1.5.31") ? archiveBroken : archiveGood;
        return new Response(body, { status: 200, headers: { "content-length": String(body.length) } });
      }) as typeof fetch,
      extractArchive: async (_archivePath, destDir) => {
        const script =
          target === "1.5.31" ? "#!/bin/sh\necho bad-glibc >&2\nexit 127\n" : "#!/bin/sh\necho 1.5.30\n";
        fs.writeFileSync(path.join(destDir, "antigravity"), script);
      },
      validateBinary: async (execPath) => {
        const content = fs.readFileSync(execPath, "utf8");
        if (content.includes("bad-glibc")) {
          throw new Error("下载的 Antigravity 二进制校验失败（已保留原有版本）: bad-glibc");
        }
      },
    });

    const v1 = await service.startInstall();
    assert.equal(v1.activeVersion, "1.5.30");
    assert.equal(fs.existsSync(path.join(service.runtimeDir, "1.5.30", "antigravity")), true);

    target = "1.5.31";
    await assert.rejects(() => service.startInstall({ forceUpdate: true }), /二进制校验失败/);
    // 原有 1.5.30 必须毫发无损，且 activeVersion 保持 1.5.30
    assert.equal(service.getStatus().activeVersion, "1.5.30");
    assert.equal(fs.existsSync(path.join(service.runtimeDir, "1.5.30", "antigravity")), true);
    assert.equal(fs.existsSync(path.join(service.runtimeDir, "1.5.31")), false);
  } finally {
    cleanup();
  }
});

test("antigravitySupportsEagerMcpServers 与 buildAntigravitySessionMeta 按版本控制 eagerMcpServers 与 disabledTools", () => {
  assert.equal(antigravitySupportsEagerMcpServers(null), false);
  assert.equal(antigravitySupportsEagerMcpServers("dev"), false);
  assert.equal(antigravitySupportsEagerMcpServers("1.5.25"), false);
  assert.equal(antigravitySupportsEagerMcpServers("1.5.26"), true);
  assert.equal(antigravitySupportsEagerMcpServers("1.5.31"), true);

  assert.deepEqual(
    buildAntigravitySessionMeta({
      version: "1.5.31",
      systemPromptAppend: "rules",
      eagerMcpServers: ["keycode", "keycode", " "],
    }),
    {
      antigravity: {
        eagerMcpServers: ["keycode"],
        systemPrompt: { append: "rules" },
      },
    },
  );

  assert.deepEqual(
    buildAntigravitySessionMeta({
      version: "1.5.25",
      systemPromptAppend: "rules",
      eagerMcpServers: ["keycode"],
    }),
    {
      antigravity: {
        systemPrompt: { append: "rules" },
      },
    },
  );

  assert.deepEqual(
    buildAntigravitySessionMeta({
      version: "1.4.4",
      eagerMcpServers: ["keycode"],
    }),
    {
      antigravity: {
        disabledTools: ["run_workflow"],
      },
    },
  );
});

test("resolveEffectiveAgyAuthMethod 在 1.5.29+ 缺少 oauth-business 时自动回退 oauth-personal", () => {
  assert.equal(
    resolveEffectiveAgyAuthMethod("oauth-business", {
      authMethods: [{ id: "oauth-personal" }, { id: "gemini-api-key" }],
    }),
    "oauth-personal",
  );
  assert.equal(
    resolveEffectiveAgyAuthMethod("oauth-business", {
      authMethods: [{ id: "oauth-business" }, { id: "oauth-personal" }],
    }),
    "oauth-business",
  );
  assert.equal(resolveEffectiveAgyAuthMethod("agent-platform", { authMethods: [{ id: "oauth-personal" }] }), "agent-platform");
});

test("syncUserConfigIntoProfile 保留自定义软链、尊重父目录软链并替换 0 字节占位文件", () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const userHome = path.join(dir, "home");
    const dataDir = path.join(dir, "data");
    fs.mkdirSync(path.join(userHome, ".gemini", "config"), { recursive: true });
    fs.mkdirSync(path.join(userHome, ".gemini", "rules"), { recursive: true });
    fs.writeFileSync(path.join(userHome, ".gemini", "config", "mcp_config.json"), '{"mcpServers":{"x":{}}}\n');

    const svc = new AntigravityManagedRuntimeService({
      dataDir,
      userHome,
      platform: "linux",
      discoverPathCli: () => null,
    });

    // 1. 预置一个自定义 rules 软链（带 .. 相对路径）+ 一个 0 字节 mcp_config.json 占位文件
    const customRulesTarget = path.join(dir, "custom-rules");
    fs.mkdirSync(customRulesTarget, { recursive: true });
    fs.mkdirSync(path.join(svc.profileDir, "config"), { recursive: true });
    const rulesLinkPath = path.join(svc.profileDir, "rules");
    if (canCreateFileSymlink()) {
      fs.symlinkSync("../custom-rules", rulesLinkPath);
    } else {
      createDirectoryLinkSync(customRulesTarget, rulesLinkPath);
    }
    fs.writeFileSync(path.join(svc.profileDir, "config", "mcp_config.json"), "");

    svc.syncUserConfigIntoProfile();

    // 自定义软链/Junction 应原封不动保留，0 字节占位应被替换为宿主 mcp_config.json
    if (canCreateFileSymlink()) {
      assert.equal(fs.readlinkSync(rulesLinkPath), "../custom-rules");
      assert.equal(
        fs.lstatSync(path.join(svc.profileDir, "config", "mcp_config.json")).isSymbolicLink(),
        true,
      );
      assert.equal(
        fs.readlinkSync(path.join(svc.profileDir, "config", "mcp_config.json")),
        path.join(userHome, ".gemini", "config", "mcp_config.json"),
      );
    } else {
      assert.equal(
        samePathForPlatform(normalizeLinkTarget(rulesLinkPath, fs.readlinkSync(rulesLinkPath)), customRulesTarget),
        true,
      );
      assert.equal(
        fs.readFileSync(path.join(svc.profileDir, "config", "mcp_config.json"), "utf8"),
        '{"mcpServers":{"x":{}}}\n',
      );
    }

    // 若宿主目标被移除，自定义软链/Junction 也不能被误删
    fs.rmSync(path.join(userHome, ".gemini", "rules"), { recursive: true, force: true });
    svc.syncUserConfigIntoProfile();
    if (canCreateFileSymlink()) {
      assert.equal(fs.readlinkSync(rulesLinkPath), "../custom-rules");
    } else {
      assert.equal(
        samePathForPlatform(normalizeLinkTarget(rulesLinkPath, fs.readlinkSync(rulesLinkPath)), customRulesTarget),
        true,
      );
    }
  } finally {
    cleanup();
  }
});

test("managedRuntime: 优先使用 curl 下载（继承环境代理、带体积上限参数）并走完整 SHA-512 校验与切换", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const archive = Buffer.from("FAKE_TAR_GZ_CURL_163");
    const sha = crypto.createHash("sha512").update(archive).digest("hex");
    const srcPath = path.join(dir, "fixture.tar.gz");
    fs.writeFileSync(srcPath, archive);

    const fakeCurl = path.join(dir, "fake-curl");
    fs.writeFileSync(
      fakeCurl,
      `#!${process.execPath}\n` +
        `const fs = require("node:fs");\n` +
        `const args = process.argv.slice(2);\n` +
        `if (!args.includes("-fS") || !args.includes("--max-filesize")) { console.error("missing flags: " + args.join(" ")); process.exit(9); }\n` +
        `const out = args[args.indexOf("-o") + 1];\n` +
        `fs.writeFileSync(out, fs.readFileSync(${JSON.stringify(srcPath)}));\n`,
      "utf8",
    );
    fs.chmodSync(fakeCurl, 0o755);

    let fetchCalled = 0;
    let stopped = 0;
    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      curlBinaryPath: fakeCurl,
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.6.3",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.6.3-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: sha,
        archiveBytes: archive.length,
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
      fetchImpl: (async () => {
        fetchCalled += 1;
        throw new Error("should not use fetch when curl succeeds");
      }) as typeof fetch,
      extractArchive: async (_archivePath, destDir) => {
        fs.writeFileSync(path.join(destDir, "antigravity"), "#!/bin/sh\necho 1.6.3\n");
      },
      validateBinary: async () => {},
      onBeforeRuntimeStop: () => {
        stopped += 1;
      },
    });

    const st = await service.startInstall();
    assert.equal(st.install.phase, "ready");
    assert.equal(st.activeVersion, "1.6.3");
    assert.equal(fetchCalled, 0);
    assert.equal(stopped, 1);
  } finally {
    cleanup();
  }
});

test("managedRuntime: curl 二进制缺失（ENOENT）时自动回落 fetchImpl 完成安装", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const archive = Buffer.from("FAKE_TAR_GZ_FALLBACK");
    const sha = crypto.createHash("sha512").update(archive).digest("hex");
    let fetchCalled = 0;
    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      curlBinaryPath: path.join(dir, "missing-curl-binary"),
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.6.3",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.6.3-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: sha,
        archiveBytes: archive.length,
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
      fetchImpl: (async () => {
        fetchCalled += 1;
        return new Response(archive, { status: 200, headers: { "content-length": String(archive.length) } });
      }) as typeof fetch,
      extractArchive: async (_archivePath, destDir) => {
        fs.writeFileSync(path.join(destDir, "antigravity"), "#!/bin/sh\necho 1.6.3\n");
      },
      validateBinary: async () => {},
    });

    const st = await service.startInstall();
    assert.equal(st.install.phase, "ready");
    assert.equal(st.activeVersion, "1.6.3");
    assert.equal(fetchCalled, 1);
  } finally {
    cleanup();
  }
});

test("syncManagedState 在外部修改 active.json 后刷新安装态与就绪文案", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const dataDir = path.join(dir, "data");
    const v1Bin = path.join(dataDir, "antigravity", "runtime", "1.5.32", "antigravity");
    const v2Bin = path.join(dataDir, "antigravity", "runtime", "1.6.0", "antigravity");
    for (const p of [v1Bin, v2Bin]) {
      fs.mkdirSync(path.dirname(p), { recursive: true });
      fs.writeFileSync(p, "#!/bin/sh\nexit 0\n", { mode: 0o755 });
    }
    const activeJson = path.join(dataDir, "antigravity", "runtime", "active.json");
    fs.writeFileSync(activeJson, JSON.stringify({ version: "1.5.32", executableName: "antigravity" }));

    const svc = new AntigravityManagedRuntimeService({
      dataDir,
      platform: "linux",
      arch: "x64",
      musl: false,
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.5.32",
        url: "https://storage.googleapis.com/antigravity-public/antigravity-cli/1.5.32-1/linux-x64/cli_linux_x64.tar.gz",
        sha512: "a".repeat(128),
        format: "tar.gz",
        executable: { name: "antigravity" },
      }),
    });

    const first = await svc.startInstall();
    assert.equal(first.activeVersion, "1.5.32");
    assert.equal(first.install.message, "托管运行时 v1.5.32 已就绪");

    // 外部进程升级 active.json 到 1.6.0
    fs.writeFileSync(activeJson, JSON.stringify({ version: "1.6.0", executableName: "antigravity" }));
    const synced = svc.syncManagedState();
    assert.equal(synced.activeVersion, "1.6.0");
    assert.equal(synced.install.message, "托管运行时 v1.6.0 已就绪");
  } finally {
    cleanup();
  }
});

test("updateConfig 持久化 orchestrator 编排并保留 settings.json 已有字段且触发重启回调", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    let stopCount = 0;
    const svc = new AntigravityManagedRuntimeService({
      dataDir: path.join(dir, "data"),
      platform: "linux",
      arch: "x64",
      musl: false,
      discoverPathCli: () => null,
      onBeforeRuntimeStop: () => {
        stopCount += 1;
      },
    });
    fs.mkdirSync(svc.acpDir, { recursive: true });
    const settingsPath = path.join(svc.acpDir, "settings.json");
    fs.writeFileSync(
      settingsPath,
      JSON.stringify({
        permissions: { allow: ["custom(a)"] },
        customFlag: "keep",
      }),
    );

    const saved = await svc.updateConfig({
      orchestrator: { planner: " gemini-4-neon ", executor: " gemini-helium-high " },
    });
    assert.equal(stopCount, 1);
    assert.deepEqual(saved.config.orchestrator, {
      planner: "gemini-4-neon",
      executor: "gemini-helium-high",
    });

    const onDisk = JSON.parse(fs.readFileSync(settingsPath, "utf8")) as {
      auth?: { type?: string };
      customFlag?: string;
      permissions?: { allow?: string[] };
      orchestrator?: { planner?: string; executor?: string };
    };
    assert.equal(onDisk.auth?.type, "oauth-personal");
    assert.equal(onDisk.customFlag, "keep");
    assert.deepEqual(onDisk.permissions?.allow, ["custom(a)"]);
    assert.deepEqual(onDisk.orchestrator, {
      planner: "gemini-4-neon",
      executor: "gemini-helium-high",
    });

    // 非法输入（控制字符 / 非字符串）必须拒绝
    await assert.rejects(
      () => svc.updateConfig({ orchestrator: { planner: "bad\nmodel" } }),
      /控制字符/,
    );
    await assert.rejects(
      () => svc.updateConfig({ orchestrator: "invalid" as unknown as null }),
      /必须是对象或 null/,
    );

    // 传入 null 恢复默认并从 settings.json 中删除 orchestrator 字段
    const reset = await svc.updateConfig({ orchestrator: null });
    assert.equal(stopCount, 2);
    assert.deepEqual(reset.config.orchestrator, { planner: "", executor: "" });
    const afterReset = JSON.parse(fs.readFileSync(settingsPath, "utf8")) as Record<string, unknown>;
    assert.equal("orchestrator" in afterReset, false);
    assert.equal(afterReset.customFlag, "keep");

    // 外部手动写入 settings.json 的 orchestrator 字段，在未显式修改 orchestrator 时必须保留
    const externalOrch = { planner: "gemini-4-carbon-high", executor: "gemini-helium-medium" };
    fs.writeFileSync(
      settingsPath,
      JSON.stringify({
        ...afterReset,
        orchestrator: externalOrch,
      }),
    );
    await svc.updateConfig({ gcpProject: "demo-proj" });
    const afterUnrelatedUpdate = JSON.parse(fs.readFileSync(settingsPath, "utf8")) as Record<string, unknown>;
    assert.deepEqual(afterUnrelatedUpdate.orchestrator, externalOrch);
    assert.equal(afterUnrelatedUpdate.customFlag, "keep");
  } finally {
    cleanup();
  }
});

test("oauth-business 与 agent-platform 认证对齐单二进制 CLI，并桥接 config/hooks.json", async () => {
  const { dir, cleanup } = makeTempDir();
  const prevAdc = process.env.GOOGLE_APPLICATION_CREDENTIALS;
  try {
    const userHome = path.join(dir, "home");
    const hooksDir = path.join(userHome, ".gemini", "config");
    fs.mkdirSync(hooksDir, { recursive: true });
    fs.writeFileSync(path.join(hooksDir, "hooks.json"), '{"preToolUse":[]}', "utf8");

    const fakeBinDir = path.join(dir, "bin");
    fs.mkdirSync(fakeBinDir, { recursive: true });
    const fakeBin = path.join(fakeBinDir, "antigravity");
    fs.writeFileSync(fakeBin, "#!/bin/sh\necho 1.6.1\n", { mode: 0o755 });

    const svc = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      userHome,
      discoverPathCli: () => ({ executablePath: fakeBin, version: "1.6.1" }),
    });

    // 1. agent-platform 校验要求 gcpProject + gcpLocation（拒绝纯 API Key）
    assert.match(
      validateAntigravityAuthConfig(
        {
          binaryPath: "",
          authMethod: "agent-platform",
          gcpProject: "",
          gcpLocation: "",
          orchestrator: { planner: "", executor: "" },
        },
        "AIza-only",
      ) ?? "",
      /GCP Project/,
    );
    await svc.updateConfig({
      authMethod: "agent-platform",
      gcpProject: "my-gcp",
      gcpLocation: "us-central1",
    });
    assert.equal(svc.hasSavedCredentials(), true);

    // 宿主机 ADC 环境变量在 agent-platform 无 API Key 时必须保留
    process.env.GOOGLE_APPLICATION_CREDENTIALS = "/tmp/fake-adc.json";
    const adcSpec = svc.prepareSpawnSpec(dir);
    assert.equal(adcSpec.env.GOOGLE_APPLICATION_CREDENTIALS, "/tmp/fake-adc.json");
    if (canCreateFileSymlink()) {
      assert.equal(fs.lstatSync(path.join(svc.profileDir, "config", "hooks.json")).isSymbolicLink(), true);
    }

    // clearCredentials 必须同步清除 settings.json 中的 gcp
    svc.clearCredentials();
    const afterClear = JSON.parse(
      fs.readFileSync(path.join(svc.acpDir, "settings.json"), "utf8"),
    ) as Record<string, unknown>;
    assert.equal("gcp" in afterClear, false);

    // 2. oauth-business 在单二进制 CLI 下识别 cliTokenPath 并设置 SSH_CONNECTION
    await svc.updateConfig({
      authMethod: "oauth-business",
      gcpProject: "biz-proj",
      gcpLocation: "global",
    });
    fs.mkdirSync(path.dirname(svc.cliTokenPath), { recursive: true });
    fs.writeFileSync(svc.cliTokenPath, JSON.stringify({ email: "biz@example.com" }), "utf8");
    assert.equal(svc.hasSavedCredentials(), true);
    assert.equal(svc.readSignedInEmail(), "biz@example.com");
    const bizSpec = svc.prepareSpawnSpec(dir);
    assert.ok(Boolean(bizSpec.env.SSH_CONNECTION));
  } finally {
    if (prevAdc === undefined) delete process.env.GOOGLE_APPLICATION_CREDENTIALS;
    else process.env.GOOGLE_APPLICATION_CREDENTIALS = prevAdc;
    cleanup();
  }
});

test("managedRuntime: curl 中断后保留 .downloads 分片并在下次断点续传（-C offset），用响应头算出真实进度", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const archive = crypto.randomBytes(256 * 1024);
    const half = archive.length / 2;
    const sha = crypto.createHash("sha512").update(archive).digest("hex");
    const srcPath = path.join(dir, "full.bin");
    fs.writeFileSync(srcPath, archive);
    const modeFile = path.join(dir, "mode.txt");
    const logFile = path.join(dir, "calls.log");
    fs.writeFileSync(modeFile, "partial-first");

    const fakeCurl = path.join(dir, "fake-curl-resume");
    fs.writeFileSync(
      fakeCurl,
      `#!${process.execPath}\n` +
        `const fs = require("node:fs");\n` +
        `const args = process.argv.slice(2);\n` +
        `const out = args[args.indexOf("-o") + 1];\n` +
        `const hdr = args[args.indexOf("--dump-header") + 1];\n` +
        `const cont = args.includes("-C") ? Number(args[args.indexOf("-C") + 1]) : 0;\n` +
        `const prevSize = fs.existsSync(out) ? fs.statSync(out).size : 0;\n` +
        `fs.appendFileSync(${JSON.stringify(logFile)}, JSON.stringify({ cont, prevSize }) + "\\n");\n` +
        `const mode = fs.readFileSync(${JSON.stringify(modeFile)}, "utf8");\n` +
        `const full = fs.readFileSync(${JSON.stringify(srcPath)});\n` +
        `if (mode === "partial-first") {\n` +
        `  fs.writeFileSync(hdr, "HTTP/1.1 200 OK\\r\\nContent-Length: " + full.length + "\\r\\n\\r\\n");\n` +
        `  fs.writeFileSync(out, full.subarray(0, ${half}));\n` +
        `  console.error("transfer closed with outstanding read data remaining");\n` +
        `  process.exit(18);\n` +
        `}\n` +
        `fs.writeFileSync(hdr, "HTTP/1.1 206 Partial Content\\r\\nContent-Range: bytes " + cont + "-${archive.length - 1}/${archive.length}\\r\\nContent-Length: " + (full.length - cont) + "\\r\\n\\r\\n");\n` +
        `setTimeout(() => { fs.appendFileSync(out, full.subarray(cont)); process.exit(0); }, 700);\n`,
      "utf8",
    );
    fs.chmodSync(fakeCurl, 0o755);

    let extractBytesMatch = false;
    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      curlBinaryPath: fakeCurl,
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.6.3",
        url: "https://storage.googleapis.com/antigravity-public/test/cli_linux_x64.tar.gz",
        sha512: sha,
        executable: { name: "antigravity" },
        format: "tar.gz",
        // 故意不提供 archiveBytes，验证从响应头 Content-Range 实时计算百分比
      }),
      fetchImpl: (async () => {
        throw new Error("curl 存在时不应使用 fetch");
      }) as typeof fetch,
      extractArchive: async (archivePath, destDir) => {
        extractBytesMatch = fs.readFileSync(archivePath).equals(archive);
        fs.writeFileSync(path.join(destDir, "antigravity"), "#!/bin/sh\necho 1.6.3\n");
      },
      validateBinary: async () => {},
    });

    try {
      await service.startInstall();
    } catch {
      /* 第一次预期下载失败 */
    }
    assert.equal(service.getStatus().install.phase, "error");
    const downloadsDir = path.join(dir, "antigravity", "runtime", ".downloads");
    const partials = fs.readdirSync(downloadsDir).filter((n) => n.endsWith("release.tar.gz"));
    assert.equal(partials.length, 1);
    assert.equal(fs.statSync(path.join(downloadsDir, partials[0]!)).size, half, "中断后已下载的一半分片保留在 .downloads");

    fs.writeFileSync(modeFile, "resume");
    let maxDownloadingPercent = 0;
    const poll = setInterval(() => {
      const p = service.getStatus().install;
      if (p.phase === "downloading") maxDownloadingPercent = Math.max(maxDownloadingPercent, p.percent);
    }, 80);
    const st = await service.startInstall().finally(() => clearInterval(poll));
    assert.equal(st.install.phase, "ready");
    assert.equal(extractBytesMatch, true, "续传拼合后的压缩包字节完整且通过 SHA-512");

    const logs = fs
      .readFileSync(logFile, "utf8")
      .trim()
      .split("\n")
      .map((line) => JSON.parse(line) as { cont: number; prevSize: number });
    assert.equal(logs.length, 2);
    assert.equal(logs[0]!.cont, 0, "首次下载不带 -C");
    assert.equal(logs[1]!.cont, half, "第二次带 -C <已下载字节数> 请求续传");
    assert.ok(maxDownloadingPercent > 0 && maxDownloadingPercent < 100, `续传期间应显示非 0 实时进度，实际 ${maxDownloadingPercent}%`);
    assert.equal(fs.readdirSync(downloadsDir).filter((n) => n.endsWith("release.tar.gz")).length, 0, "成功后分片已移走清理");
  } finally {
    cleanup();
  }
});

test("managedRuntime: 服务端不支持 Range（curl exit 33）自动丢弃旧分片全量重下；SHA 不匹配清除坏分片", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const archive = Buffer.from("FULL_ARCHIVE_BYTES_FOR_RESUME_FALLBACK");
    const sha = crypto.createHash("sha512").update(archive).digest("hex");
    const fakeCurl = path.join(dir, "fake-curl-no-range");
    const logFile = path.join(dir, "fallback.log");
    fs.writeFileSync(
      fakeCurl,
      `#!${process.execPath}\n` +
        `const fs = require("node:fs");\n` +
        `const args = process.argv.slice(2);\n` +
        `const out = args[args.indexOf("-o") + 1];\n` +
        `const hdr = args[args.indexOf("--dump-header") + 1];\n` +
        `if (args.includes("-C")) {\n` +
        `  fs.appendFileSync(${JSON.stringify(logFile)}, "resume-attempt\\n");\n` +
        `  console.error("HTTP server doesn't seem to support byte ranges. Cannot resume.");\n` +
        `  process.exit(33);\n` +
        `}\n` +
        `fs.appendFileSync(${JSON.stringify(logFile)}, "fresh-download\\n");\n` +
        `fs.writeFileSync(hdr, "HTTP/1.1 200 OK\\r\\nContent-Length: ${archive.length}\\r\\n\\r\\n");\n` +
        `fs.writeFileSync(out, ${JSON.stringify(archive.toString("utf8"))});\n`,
      "utf8",
    );
    fs.chmodSync(fakeCurl, 0o755);

    const downloadsDir = path.join(dir, "antigravity", "runtime", ".downloads");
    fs.mkdirSync(downloadsDir, { recursive: true });
    const partialPath = path.join(downloadsDir, `1.6.3-${sha.slice(0, 16)}-release.tar.gz`);
    fs.writeFileSync(partialPath, "STALE_PARTIAL_");

    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      curlBinaryPath: fakeCurl,
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.6.3",
        url: "https://storage.googleapis.com/antigravity-public/test/cli_linux_x64.tar.gz",
        sha512: sha,
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
      extractArchive: async (_archivePath, destDir) => {
        fs.writeFileSync(path.join(destDir, "antigravity"), "#!/bin/sh\necho 1.6.3\n");
      },
      validateBinary: async () => {},
    });

    const st = await service.startInstall();
    assert.equal(st.install.phase, "ready");
    assert.deepEqual(fs.readFileSync(logFile, "utf8").trim().split("\n"), ["resume-attempt", "fresh-download"]);
    assert.equal(fs.readdirSync(downloadsDir).length, 0);

    // SHA-512 不匹配时坏分片也必须删除
    const badShaService = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      musl: false,
      curlBinaryPath: fakeCurl,
      discoverPathCli: () => null,
      fetchLatestRelease: async () => ({
        version: "1.6.4",
        url: "https://storage.googleapis.com/antigravity-public/test/cli_linux_x64.tar.gz",
        sha512: "0".repeat(128),
        executable: { name: "antigravity" },
        format: "tar.gz",
      }),
    });
    try {
      await badShaService.startInstall();
    } catch {
      /* 预期 SHA 失败 */
    }
    assert.equal(fs.readdirSync(downloadsDir).length, 0, "SHA 校验失败不得遗留坏分片供后续续传");
  } finally {
    cleanup();
  }
});
