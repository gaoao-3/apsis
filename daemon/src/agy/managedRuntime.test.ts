import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import {
  antigravityNeedsDisableRunWorkflow,
  AntigravityManagedRuntimeService,
  isAgyCliBinaryName,
  resolveAntigravityReleaseAsset,
} from "./managedRuntime.ts";

function makeTempDir(): { readonly dir: string; readonly cleanup: () => void } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-managed-rt-"));
  return {
    dir,
    cleanup: () => fs.rmSync(dir, { recursive: true, force: true }),
  };
}

test("resolveAntigravityReleaseAsset 与版本/CLI 识别辅助函数正确工作", () => {
  const linux = resolveAntigravityReleaseAsset("linux", "x64");
  assert.ok(linux);
  assert.equal(linux.executable.name, "agy_acp_server.par");
  assert.equal(linux.harness.name, "localharness_external");

  assert.equal(isAgyCliBinaryName("/usr/local/bin/agy"), true);
  assert.equal(isAgyCliBinaryName("/opt/antigravity/agy_acp_server.par"), false);

  assert.equal(antigravityNeedsDisableRunWorkflow("1.4.5"), true);
  assert.equal(antigravityNeedsDisableRunWorkflow("1.4.2"), true);
  assert.equal(antigravityNeedsDisableRunWorkflow("1.5.30"), false);
  assert.equal(antigravityNeedsDisableRunWorkflow("1.4.1"), false);
});

test("AntigravityManagedRuntimeService 完成下载、SHA-256 校验、解压、prepareSpawnSpec 与卸载", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const fakeArchiveBytes = Buffer.from("FAKE_ZIP_ARCHIVE_CONTENT");
    const fakeSha256 = crypto.createHash("sha256").update(fakeArchiveBytes).digest("hex");
    let stoppedCount = 0;

    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      userHome: path.join(dir, "user-home"),
      resolveAsset: () => ({
        version: "1.4.5",
        url: "https://example.invalid/agy-1.4.5.zip",
        sha256: fakeSha256,
        archiveBytes: fakeArchiveBytes.length,
        executable: { name: "agy_acp_server.par", bytes: 10 },
        harness: { name: "localharness_external", bytes: 10 },
      }),
      fetchImpl: (async () =>
        new Response(fakeArchiveBytes, {
          status: 200,
          headers: { "content-length": String(fakeArchiveBytes.length) },
        })) as typeof fetch,
      extractZip: async (_zipPath, destDir) => {
        fs.writeFileSync(path.join(destDir, "agy_acp_server.par"), "#!/bin/sh\necho ok\n");
        fs.writeFileSync(path.join(destDir, "localharness_external"), "#!/bin/sh\necho h\n");
      },
      onBeforeRuntimeStop: () => {
        stoppedCount += 1;
      },
    });

    assert.equal(service.getStatus().installed, false);
    assert.equal(service.getStatus().source, "uninstalled");

    const installed = await service.startInstall();
    assert.equal(installed.installed, true);
    assert.equal(installed.managedInstalled, true);
    assert.equal(installed.source, "managed");
    assert.equal(installed.activeVersion, "1.4.5");
    assert.equal(installed.install.phase, "ready");

    // 写入 API Key 后接口只暴露 hasApiKey，不暴露明文，且 spawn env 携带 GEMINI_API_KEY + GEMINI_HOME + HARNESS
    await service.updateConfig({
      authMethod: "gemini-api-key",
      apiKey: "AIza-test-secret-key",
    });
    assert.equal(stoppedCount, 1);
    const publicStatus = service.getStatus();
    assert.equal(publicStatus.config.hasApiKey, true);
    assert.equal(publicStatus.signedIn, true);
    assert.equal(publicStatus.configIssue, null);

    const spec = service.prepareSpawnSpec(dir);
    assert.equal(spec.source, "managed");
    assert.equal(spec.isCli, false);
    assert.deepEqual(spec.args, ["--uid="]);
    assert.equal(spec.env.GEMINI_HOME, service.profileDir);
    assert.equal(spec.env.GEMINI_API_KEY, "AIza-test-secret-key");
    assert.equal(spec.env.AGY_ACP_FORCE_FILE_STORAGE, "1");
    assert.equal(spec.env.ANTIGRAVITY_HARNESS_PATH, installed.harnessPath);

    // 卸载托管运行时：移除二进制但保留登录凭据
    const afterUninstall = await service.uninstallManaged();
    assert.equal(stoppedCount, 2);
    assert.equal(afterUninstall.managedInstalled, false);
    assert.equal(afterUninstall.config.hasApiKey, true);
  } finally {
    cleanup();
  }
});

test("AntigravityManagedRuntimeService 在 SHA-256 不匹配时拒绝安装并清理临时目录", async () => {
  const { dir, cleanup } = makeTempDir();
  try {
    const service = new AntigravityManagedRuntimeService({
      dataDir: dir,
      platform: "linux",
      arch: "x64",
      resolveAsset: () => ({
        version: "1.4.5",
        url: "https://example.invalid/bad.zip",
        sha256: "0".repeat(64),
        archiveBytes: 5,
        executable: { name: "agy_acp_server.par", bytes: 5 },
        harness: { name: "localharness_external", bytes: 5 },
      }),
      fetchImpl: (async () => new Response(Buffer.from("WRONG"), { status: 200 })) as typeof fetch,
      extractZip: async () => {},
    });

    await assert.rejects(() => service.startInstall(), /SHA-256/);
    assert.equal(service.getStatus().managedInstalled, false);
    assert.equal(service.getStatus().install.phase, "error");
  } finally {
    cleanup();
  }
});
