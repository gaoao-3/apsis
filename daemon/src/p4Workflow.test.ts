import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { createDirectoryLinkSync } from "./platform.ts";
import { canCreateFileSymlink } from "./testUtils.ts";

import { readWorkspaceFilePreview, writeWorkspaceFile } from "./files/FileService.ts";
import {
  commitChanges,
  getGitStatus,
  stageFileChanges,
  stageHunkPatch,
} from "./git/GitService.ts";

test("P4-1 writeWorkspaceFile 支持原子写入、SHA-256 乐观锁冲突检测、拦截 .git 与软链接逃逸", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-p4-edit-"));
  const outsideFile = path.join(tmpDir, "outside.txt");
  const wsRoot = path.join(tmpDir, "workspace");
  fs.mkdirSync(wsRoot, { recursive: true });
  fs.writeFileSync(outsideFile, "secret\n");
  try {
    const target = path.join(wsRoot, "config.ts");
    fs.writeFileSync(target, "export const PORT = 3000;\n");

    const preview = readWorkspaceFilePreview(wsRoot, "config.ts");
    assert.ok(preview?.sha256);

    // 正常带 expectedSha256 原子写入
    const okRes = writeWorkspaceFile({
      root: wsRoot,
      relPath: "config.ts",
      content: "export const PORT = 8080;\n",
      expectedSha256: preview.sha256,
    });
    assert.equal(okRes.ok, true);
    assert.equal(fs.readFileSync(target, "utf8"), "export const PORT = 8080;\n");

    // 再次使用旧 sha256 应触发 409 冲突拦截
    const conflictRes = writeWorkspaceFile({
      root: wsRoot,
      relPath: "config.ts",
      content: "export const PORT = 9999;\n",
      expectedSha256: preview.sha256,
    });
    assert.equal(conflictRes.ok, false);
    if (!conflictRes.ok) {
      assert.equal(conflictRes.conflict, true);
    }

    // 安全拦截：路径穿越、.git 目录、二进制 NUL 字节、逃逸软链接
    assert.equal(writeWorkspaceFile({ root: wsRoot, relPath: "../outside.txt", content: "hack" }).ok, false);
    assert.equal(writeWorkspaceFile({ root: wsRoot, relPath: ".git/config", content: "hack" }).ok, false);
    assert.equal(writeWorkspaceFile({ root: wsRoot, relPath: "config.ts", content: "a\u0000b" }).ok, false);

    if (canCreateFileSymlink()) {
      const escapeLink = path.join(wsRoot, "escape.txt");
      fs.symlinkSync(outsideFile, escapeLink);
      assert.equal(writeWorkspaceFile({ root: wsRoot, relPath: "escape.txt", content: "hack" }).ok, false);
    } else {
      const outsideDir = path.join(tmpDir, "outside-dir");
      fs.mkdirSync(outsideDir, { recursive: true });
      const outsideDirFile = path.join(outsideDir, "secret.txt");
      fs.writeFileSync(outsideDirFile, "secret\n");
      createDirectoryLinkSync(outsideDir, path.join(wsRoot, "escape-dir"));
      assert.equal(writeWorkspaceFile({ root: wsRoot, relPath: "escape-dir/secret.txt", content: "hack" }).ok, false);
      assert.equal(fs.readFileSync(outsideDirFile, "utf8"), "secret\n");
    }
    assert.equal(fs.readFileSync(outsideFile, "utf8"), "secret\n");
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("P4-1 Git 选择性文件暂存、逐 Hunk 暂存/撤销与 stagedOnly 精准提交", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-p4-stage-"));
  try {
    const git = (args: string[]) =>
      execFileSync("git", args, { cwd: tmpDir, stdio: "pipe" }).toString("utf8");

    git(["init", "-b", "main"]);
    git(["config", "user.name", "Test"]);
    git(["config", "user.email", "test@example.com"]);

    const lines = Array.from({ length: 20 }, (_, i) => `line ${i + 1}`);
    fs.writeFileSync(path.join(tmpDir, "app.txt"), `${lines.join("\n")}\n`);
    fs.writeFileSync(path.join(tmpDir, "other.txt"), "hello\n");
    git(["add", "."]);
    git(["commit", "-m", "init"]);

    // 制造两个互不相连的 Hunk（第 2 行与第 19 行）+ 另一个文件改动
    const edited = [...lines];
    edited[1] = "line 2 UPDATED";
    edited[18] = "line 19 UPDATED";
    fs.writeFileSync(path.join(tmpDir, "app.txt"), `${edited.join("\n")}\n`);
    fs.writeFileSync(path.join(tmpDir, "other.txt"), "hello world\n");

    // 1. 只暂存第 1 个 Hunk（line 2）
    const hunk1Patch = [
      "diff --git a/app.txt b/app.txt",
      "--- a/app.txt",
      "+++ b/app.txt",
      "@@ -1,4 +1,4 @@",
      " line 1",
      "-line 2",
      "+line 2 UPDATED",
      " line 3",
      " line 4",
    ].join("\n");
    const stHunk = await stageHunkPatch({ cwd: tmpDir, patch: hunk1Patch });
    assert.equal(stHunk.ok, true);

    const statusMid = await getGitStatus(tmpDir);
    const appFile = statusMid.files.find((f) => f.path === "app.txt");
    assert.equal(appFile?.staged, true);
    assert.equal(appFile?.unstaged, true);

    // 2. stagedOnly 提交：应仅提交第 1 个 Hunk，第 2 个 Hunk 和 other.txt 仍保留在工作区
    const committed = await commitChanges({
      cwd: tmpDir,
      message: "feat: stage only hunk 1",
      stagedOnly: true,
    });
    assert.equal(committed.ok, true);

    const headApp = git(["show", "HEAD:app.txt"]);
    assert.ok(headApp.includes("line 2 UPDATED"));
    assert.ok(!headApp.includes("line 19 UPDATED"));

    // 3. 测试文件级暂存与取消暂存
    const stFile = await stageFileChanges({ cwd: tmpDir, filePath: "other.txt" });
    assert.equal(stFile.ok, true);
    let stAfter = await getGitStatus(tmpDir);
    assert.equal(stAfter.files.find((f) => f.path === "other.txt")?.staged, true);

    const unStFile = await stageFileChanges({ cwd: tmpDir, filePath: "other.txt", unstage: true });
    assert.equal(unStFile.ok, true);
    stAfter = await getGitStatus(tmpDir);
    assert.equal(stAfter.files.find((f) => f.path === "other.txt")?.staged, false);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
