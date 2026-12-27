import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { createDirectoryLinkSync } from "../platform.ts";
import { canCreateFileSymlink } from "../testUtils.ts";
import {
  createWorkspaceEntry,
  deleteWorkspaceEntry,
  inferMimeTypeFromFileName,
  renameWorkspaceEntry,
  resolveWorkspaceRawFile,
  searchWorkspaceContent,
  searchWorkspaceFiles,
} from "./FileService.ts";

function makeTempWorkspace(): string {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-files-test-"));
  // Deep Android-like nested path (9 levels deep)
  const deepDir = path.join(root, "android/app/src/main/java/dev/keycode/app/ui/screens");
  fs.mkdirSync(deepDir, { recursive: true });
  fs.writeFileSync(
    path.join(deepDir, "WorkspaceFilesScreen.kt"),
    [
      "package dev.keycode.app.ui.screens",
      "",
      "fun WorkspaceFilesScreen() {",
      "    val banner = \"Apsis Retro Pixel Search\"",
      "    println(banner)",
      "}",
    ].join("\n"),
  );

  // Ignored directory must be skipped
  fs.mkdirSync(path.join(root, "node_modules/pkg"), { recursive: true });
  fs.writeFileSync(path.join(root, "node_modules/pkg/index.js"), "const banner = 'Apsis Retro Pixel Search';\n");

  // Binary file must be skipped
  fs.writeFileSync(path.join(root, "image.bin"), Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x00, 0x41, 0x70, 0x73, 0x69, 0x73]));

  // Secondary TS file for regex & case-sensitive tests
  fs.mkdirSync(path.join(root, "daemon/src"), { recursive: true });
  fs.writeFileSync(
    path.join(root, "daemon/src/demo.ts"),
    [
      "export const VERSION = 'v0.9.41';",
      "export function greetApsis(name: string) {",
      "  return `hello ${name} -> apsis`;",
      "}",
    ].join("\n"),
  );

  return root;
}

test("searchWorkspaceFiles 支持深层目录（超过 6 层）并跳过 node_modules", () => {
  const root = makeTempWorkspace();
  try {
    const found = searchWorkspaceFiles(root, "WorkspaceFiles", 20);
    assert.deepEqual(found, ["android/app/src/main/java/dev/keycode/app/ui/screens/WorkspaceFilesScreen.kt"]);

    const ignored = searchWorkspaceFiles(root, "index.js", 20);
    assert.deepEqual(ignored, []);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("searchWorkspaceContent 支持默认检索、大小写区分、正则检索与二进制/忽略目录过滤", async () => {
  const root = makeTempWorkspace();
  try {
    const basic = await searchWorkspaceContent(root, "apsis", { forceNodeFallback: true });
    assert.equal(basic.engine, "node");
    assert.equal(basic.truncated, false);
    assert.ok(basic.matches.length >= 3);
    assert.ok(basic.matches.every((m) => !m.relativePath.includes("node_modules") && !m.relativePath.endsWith(".bin")));

    const caseSens = await searchWorkspaceContent(root, "Apsis Retro", {
      caseSensitive: true,
      forceNodeFallback: true,
    });
    assert.equal(caseSens.matches.length, 1);
    assert.equal(caseSens.matches[0]?.line, 4);
    assert.equal(caseSens.matches[0]?.relativePath, "android/app/src/main/java/dev/keycode/app/ui/screens/WorkspaceFilesScreen.kt");

    const regexRes = await searchWorkspaceContent(root, "v0\\.9\\.\\d+", {
      regex: true,
      forceNodeFallback: true,
    });
    assert.equal(regexRes.matches.length, 1);
    assert.equal(regexRes.matches[0]?.matchText, "v0.9.41");
    assert.equal(regexRes.matches[0]?.line, 1);

    const limited = await searchWorkspaceContent(root, "a", { limit: 2, forceNodeFallback: true });
    assert.equal(limited.matches.length, 2);
    assert.equal(limited.truncated, true);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("inferMimeTypeFromFileName 与 resolveWorkspaceRawFile 支持二进制下载并拦截越界/受保护路径", () => {
  assert.equal(inferMimeTypeFromFileName("murasame.apsis-theme.zip"), "application/zip");
  assert.equal(inferMimeTypeFromFileName("murasame.apsis-theme.png"), "image/png");
  assert.equal(inferMimeTypeFromFileName("murasame.cmo.png"), "image/png");
  assert.equal(inferMimeTypeFromFileName("apsis-release.apk"), "application/vnd.android.package-archive");
  assert.equal(inferMimeTypeFromFileName("unknown.custombin"), "application/octet-stream");

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-raw-dl-"));
  const outsideFile = path.join(tmpDir, "outside.txt");
  const root = path.join(tmpDir, "workspace");
  fs.mkdirSync(path.join(root, ".git"), { recursive: true });
  fs.mkdirSync(path.join(root, "themes"), { recursive: true });
  fs.writeFileSync(outsideFile, "top-secret");
  fs.writeFileSync(path.join(root, ".git/config"), "[core]\n");
  const themeBytes = Buffer.from([0x50, 0x4b, 0x03, 0x04, 0x00, 0x01, 0x02]);
  fs.writeFileSync(path.join(root, "themes/丛雨.apsis-theme.zip"), themeBytes);
  const useFileSymlink = canCreateFileSymlink();
  let escapeRel = "escape.txt";
  let outsideDir: string | null = null;
  if (useFileSymlink) {
    fs.symlinkSync(outsideFile, path.join(root, "escape.txt"));
  } else {
    outsideDir = path.join(tmpDir, "outside-dir");
    fs.mkdirSync(outsideDir, { recursive: true });
    fs.writeFileSync(path.join(outsideDir, "secret.txt"), "top-secret");
    createDirectoryLinkSync(outsideDir, path.join(root, "escape-dir"));
    escapeRel = "escape-dir/secret.txt";
  }

  try {
    const okRes = resolveWorkspaceRawFile(root, "themes/丛雨.apsis-theme.zip");
    assert.equal(okRes.ok, true);
    if (okRes.ok) {
      assert.equal(okRes.name, "丛雨.apsis-theme.zip");
      assert.equal(okRes.sizeBytes, themeBytes.length);
      assert.equal(okRes.mimeType, "application/zip");
      assert.equal(okRes.relativePath, "themes/丛雨.apsis-theme.zip");
    }

    const emptyRes = resolveWorkspaceRawFile(root, "   ");
    assert.deepEqual(emptyRes, { ok: false, status: 400, error: "缺少 path 参数" });

    const traversalRes = resolveWorkspaceRawFile(root, "../outside.txt");
    assert.equal(traversalRes.ok, false);
    if (!traversalRes.ok) assert.equal(traversalRes.status, 404);

    const gitRes = resolveWorkspaceRawFile(root, ".git/config");
    assert.equal(gitRes.ok, false);
    if (!gitRes.ok) assert.equal(gitRes.status, 404);

    const symlinkRes = resolveWorkspaceRawFile(root, escapeRel);
    assert.equal(symlinkRes.ok, false);
    if (!symlinkRes.ok) assert.equal(symlinkRes.status, 404);

    const dirRes = resolveWorkspaceRawFile(root, "themes");
    assert.equal(dirRes.ok, false);
    if (!dirRes.ok) assert.equal(dirRes.status, 404);

    const missingRes = resolveWorkspaceRawFile(root, "themes/missing.zip");
    assert.equal(missingRes.ok, false);
    if (!missingRes.ok) assert.equal(missingRes.status, 404);

    const tooLargeRes = resolveWorkspaceRawFile(root, "themes/丛雨.apsis-theme.zip", 4);
    assert.equal(tooLargeRes.ok, false);
    if (!tooLargeRes.ok) assert.equal(tooLargeRes.status, 413);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("createWorkspaceEntry 与 deleteWorkspaceEntry 安全创建和删除文件/空目录，拦截越界与非空目录", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-entry-p10-"));
  try {
    // Reject unsafe paths
    assert.equal(createWorkspaceEntry({ root, relPath: "../escape.txt", kind: "file" }).ok, false);
    assert.equal(createWorkspaceEntry({ root, relPath: ".git/hooks/evil", kind: "file" }).ok, false);
    assert.equal(createWorkspaceEntry({ root, relPath: "   ", kind: "file" }).ok, false);

    // Create nested file & directory
    const dirRes = createWorkspaceEntry({ root, relPath: "notes/empty-dir", kind: "directory" });
    assert.equal(dirRes.ok, true);
    const fileRes = createWorkspaceEntry({
      root,
      relPath: "notes/todo.md",
      kind: "file",
      content: "# Hello P10\n",
    });
    assert.equal(fileRes.ok, true);
    assert.equal(fs.readFileSync(path.join(root, "notes/todo.md"), "utf8"), "# Hello P10\n");

    // Duplicate refused
    assert.equal(createWorkspaceEntry({ root, relPath: "notes/todo.md", kind: "file" }).ok, false);

    // Non-empty directory delete refused
    const nonEmpty = deleteWorkspaceEntry({ root, relPath: "notes" });
    assert.equal(nonEmpty.ok, false);

    // Empty directory and single file delete succeed
    const delEmpty = deleteWorkspaceEntry({ root, relPath: "notes/empty-dir" });
    assert.equal(delEmpty.ok, true);
    const delFile = deleteWorkspaceEntry({ root, relPath: "notes/todo.md" });
    assert.equal(delFile.ok, true);
    assert.equal(fs.existsSync(path.join(root, "notes/todo.md")), false);

    // Now notes is empty and can be deleted cleanly
    const delNotes = deleteWorkspaceEntry({ root, relPath: "notes" });
    assert.equal(delNotes.ok, true);

    // Protected/traversal delete refused
    assert.equal(deleteWorkspaceEntry({ root, relPath: "../outside" }).ok, false);
    assert.equal(deleteWorkspaceEntry({ root, relPath: ".git" }).ok, false);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("renameWorkspaceEntry 支持重命名、跨目录移动并拦截越界、覆盖与目录移入自身", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-rename-p11-"));
  try {
    assert.equal(createWorkspaceEntry({ root, relPath: "draft.md", kind: "file", content: "hello\n" }).ok, true);
    assert.equal(createWorkspaceEntry({ root, relPath: "existing.md", kind: "file", content: "keep\n" }).ok, true);
    assert.equal(createWorkspaceEntry({ root, relPath: "docs/sub", kind: "directory" }).ok, true);

    // Move & rename file into nested dir
    const mv = renameWorkspaceEntry({ root, fromPath: "draft.md", toPath: "docs/archive/final.md" });
    assert.equal(mv.ok, true);
    assert.equal(fs.existsSync(path.join(root, "draft.md")), false);
    assert.equal(fs.readFileSync(path.join(root, "docs/archive/final.md"), "utf8"), "hello\n");

    // Refuse overwrite
    assert.equal(renameWorkspaceEntry({ root, fromPath: "docs/archive/final.md", toPath: "existing.md" }).ok, false);
    // Refuse self-same path
    assert.equal(renameWorkspaceEntry({ root, fromPath: "existing.md", toPath: "existing.md" }).ok, false);
    // Refuse moving dir into itself
    assert.equal(renameWorkspaceEntry({ root, fromPath: "docs", toPath: "docs/nested/docs" }).ok, false);
    // Refuse traversal and .git
    assert.equal(renameWorkspaceEntry({ root, fromPath: "existing.md", toPath: "../escape.md" }).ok, false);
    assert.equal(renameWorkspaceEntry({ root, fromPath: "existing.md", toPath: ".git/evil" }).ok, false);

    // Rename directory succeeds
    const mvDir = renameWorkspaceEntry({ root, fromPath: "docs/sub", toPath: "docs/sub-renamed" });
    assert.equal(mvDir.ok, true);
    assert.equal(fs.existsSync(path.join(root, "docs/sub-renamed")), true);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
