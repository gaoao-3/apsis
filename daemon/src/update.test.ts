import assert from "node:assert/strict";
import test from "node:test";
import { compareVersions, isNewerVersion, parseGitHubReleaseJson } from "./update.ts";

test("compareVersions 与 isNewerVersion 正确比较语义版本与 -fluid 后缀", () => {
  assert.equal(isNewerVersion("v0.9.26", "0.9.25"), true);
  assert.equal(isNewerVersion("0.9.25", "v0.9.25"), false);
  assert.equal(isNewerVersion("0.9.24", "0.9.25"), false);
  assert.equal(isNewerVersion("0.9.26-fluid2", "0.9.26-fluid1"), true);
  assert.equal(compareVersions("1.0.0", "0.9.99") > 0, true);
});

test("parseGitHubReleaseJson 解析 tag、说明与 APK 资产", () => {
  const parsed = parseGitHubReleaseJson({
    tag_name: "v0.9.26",
    name: "KeyCode v0.9.26",
    body: "## 更新内容\n- 流体云实况通知",
    html_url: "https://github.com/gaoao-3/keycode/releases/tag/v0.9.26",
    published_at: "2026-12-02T12:00:00Z",
    assets: [
      {
        name: "KeyCode-v0.9.26-release.apk",
        browser_download_url: "https://github.com/gaoao-3/keycode/releases/download/v0.9.26/KeyCode-v0.9.26-release.apk",
        size: 18_500_000,
      },
    ],
  });
  assert.ok(parsed);
  assert.equal(parsed.version, "0.9.26");
  assert.equal(parsed.apkSizeBytes, 18_500_000);
  assert.match(parsed.apkUrl ?? "", /\.apk$/);
});
