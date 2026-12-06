import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { searchWorkspaceContent, searchWorkspaceFiles } from "./FileService.ts";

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
