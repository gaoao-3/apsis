import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  buildPlatformAugmentedEnv,
  buildWindowsCmdShellArgs,
  createDirectoryLinkSync,
  createFileLinkOrHardlinkSync,
  getEnvPath,
  getWindowsPathExts,
  normalizeLinkTarget,
  parseWindowsNodeCmdShim,
  prepareCommandForSpawn,
  quoteWindowsCmdArg,
  removeLinkSync,
  resolveCommandShell,
  resolveExecutablePath,
  resolveInteractiveShell,
  samePathForPlatform,
  setEnvPath,
} from "./platform.ts";

function makeTempDir(prefix: string): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

test("getEnvPath / setEnvPath 处理 Windows Path/PATH 大小写并避免双键残留", () => {
  const env: NodeJS.ProcessEnv = { Path: "C:\\Windows\\System32" };
  assert.equal(getEnvPath(env), "C:\\Windows\\System32");
  setEnvPath(env, "C:\\Tools;C:\\Windows\\System32");
  assert.equal(env.Path, "C:\\Tools;C:\\Windows\\System32");
  assert.equal(env.PATH, undefined);

  const both: NodeJS.ProcessEnv = { PATH: "a", Path: "b" };
  setEnvPath(both, "c");
  assert.equal(both.PATH, "c");
  assert.equal(both.Path, undefined);
});

test("buildPlatformAugmentedEnv 与 getWindowsPathExts 正确生成平台 PATH 与后缀列表", () => {
  const winEnv = buildPlatformAugmentedEnv(
    { Path: "C:\\Windows\\System32", APPDATA: "C:\\Users\\demo\\AppData\\Roaming" },
    "win32",
  );
  const pathVal = getEnvPath(winEnv);
  assert.ok(pathVal.includes(path.join("C:\\Users\\demo\\AppData\\Roaming", "npm")));
  assert.ok(pathVal.includes(";"));
  assert.equal(winEnv.PATH, undefined);

  const exts = getWindowsPathExts({ PATHEXT: ".VBS;.CMD;.EXE" });
  assert.deepEqual(exts, [".cmd", ".exe", ".bat", ".com"]);
});

test("resolveExecutablePath 在 Windows 下优先匹配 .cmd 而非同名无后缀 POSIX 脚本", () => {
  const dir = makeTempDir("apsis-plat-resolve-");
  try {
    const posixScript = path.join(dir, "pi");
    const cmdShim = path.join(dir, "pi.cmd");
    fs.writeFileSync(posixScript, "#!/bin/sh\necho posix\n");
    fs.writeFileSync(cmdShim, "@ECHO OFF\r\necho win\r\n");

    const env: NodeJS.ProcessEnv = { Path: dir, PATHEXT: ".COM;.EXE;.BAT;.CMD" };
    assert.equal(resolveExecutablePath("pi", { env, platform: "win32" }), cmdShim);
    assert.equal(resolveExecutablePath(posixScript, { env, platform: "win32" }), cmdShim);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("parseWindowsNodeCmdShim 与 prepareCommandForSpawn 正确直连 Node 垫片并回退复杂 cmd", () => {
  const dir = makeTempDir("apsis-plat-shim-");
  try {
    const scriptPath = path.join(dir, "cli.mjs");
    fs.writeFileSync(scriptPath, "console.log('ok');\n");

    // 1. npm/pnpm cmd-shim 格式
    const npmShim = path.join(dir, "mycli.cmd");
    fs.writeFileSync(
      npmShim,
      [
        "@ECHO off",
        "GOTO start",
        ":find_dp0",
        "SET dp0=%~dp0",
        "EXIT /b",
        ":start",
        "SETLOCAL",
        'SET "_prog=node"',
        '"%_prog%" --no-warnings "%dp0%\\cli.mjs" %*',
        "",
      ].join("\r\n"),
    );
    const parsed = parseWindowsNodeCmdShim(npmShim);
    assert.ok(parsed);
    assert.equal(parsed.scriptPath, scriptPath);
    assert.deepEqual(parsed.extraPrefixArgs, ["--no-warnings"]);

    const prepShim = prepareCommandForSpawn(npmShim, ["--version"], {
      platform: "win32",
      env: { Path: dir, PATHEXT: ".EXE;.CMD" },
    });
    assert.equal(prepShim.windowsVerbatimArguments, undefined);
    assert.equal(prepShim.windowsHide, true);
    assert.deepEqual(prepShim.args, ["--no-warnings", scriptPath, "--version"]);

    // 2. 自定义单行 node 垫片（类似 apsis-artifact.cmd）
    const simpleShim = path.join(dir, "simple.cmd");
    fs.writeFileSync(simpleShim, '@echo off\r\nnode "%~dp0cli.mjs" %*\r\n');
    const parsedSimple = parseWindowsNodeCmdShim(simpleShim);
    assert.ok(parsedSimple);
    assert.equal(parsedSimple.scriptPath, scriptPath);

    // 3. 真实 npm cmd-shim 末行（含 endLocal & goto ... || title %COMSPEC% & "%_prog%"）
    const npmGlobalShim = path.join(dir, "npm-global.cmd");
    fs.writeFileSync(
      npmGlobalShim,
      [
        "@ECHO off",
        "GOTO start",
        ":find_dp0",
        "SET dp0=%~dp0",
        "EXIT /b",
        ":start",
        "SETLOCAL",
        'SET "_prog=node"',
        'endLocal & goto #_undefined_# 2>NUL || title %COMSPEC% & "%_prog%"  "%dp0%\\cli.mjs" %*',
        "",
      ].join("\r\n"),
    );
    const parsedGlobal = parseWindowsNodeCmdShim(npmGlobalShim);
    assert.ok(parsedGlobal);
    assert.equal(parsedGlobal.scriptPath, scriptPath);

    // 4. pnpm 修改 NODE_PATH 的 .CMD 应回退 cmd.exe，避免丢失 NODE_PATH
    const pnpmShim = path.join(dir, "pnpm-tool.CMD");
    fs.writeFileSync(
      pnpmShim,
      [
        "@SETLOCAL",
        '@SET "NODE_PATH=C:\\pnpm\\node_modules"',
        'node "%~dp0cli.mjs" %*',
        "",
      ].join("\r\n"),
    );
    assert.equal(parseWindowsNodeCmdShim(pnpmShim), null);

    // 5. 含 FOR /F 的复杂 npm.cmd 应返回 null 并走 cmd.exe /d /s /c 回退
    const complexCmd = path.join(dir, "npm.cmd");
    fs.writeFileSync(
      complexCmd,
      '@ECHO OFF\r\nFOR /F "delims=" %%F IN (\'node -v\') DO SET V=%%F\r\nnode "%~dp0cli.mjs" %*\r\n',
    );
    assert.equal(parseWindowsNodeCmdShim(complexCmd), null);
    const prepComplex = prepareCommandForSpawn(complexCmd, ["install", "foo bar"], {
      platform: "win32",
      env: { ComSpec: "C:\\Windows\\system32\\cmd.exe", Path: dir, PATHEXT: ".EXE;.CMD" },
    });
    assert.equal(prepComplex.command, "C:\\Windows\\system32\\cmd.exe");
    assert.equal(prepComplex.windowsVerbatimArguments, true);
    assert.equal(prepComplex.windowsHide, true);
    assert.deepEqual(prepComplex.args.slice(0, 3), ["/d", "/s", "/c"]);
    assert.ok(prepComplex.args[3]?.includes('"foo bar"'));
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("quoteWindowsCmdArg / buildWindowsCmdShellArgs / Shell 解析符合平台语义", () => {
  assert.equal(quoteWindowsCmdArg("simple"), "simple");
  assert.equal(quoteWindowsCmdArg("hello world"), '"hello world"');
  assert.equal(quoteWindowsCmdArg(""), '""');
  const args = buildWindowsCmdShellArgs("C:\\Program Files\\tool.cmd", ["--msg", "a b"]);
  assert.deepEqual(args, ["/d", "/s", "/c", '""C:\\Program Files\\tool.cmd" --msg "a b""']);

  const winShell = resolveCommandShell("echo ok && exit 0", {
    platform: "win32",
    env: { ComSpec: "C:\\Windows\\system32\\cmd.exe" },
  });
  assert.equal(winShell.command, "C:\\Windows\\system32\\cmd.exe");
  assert.equal(winShell.windowsVerbatimArguments, true);
  assert.deepEqual(winShell.args, ["/d", "/s", "/c", '"echo ok && exit 0"']);

  const posixShell = resolveCommandShell("echo ok", { platform: "linux", posixShell: "/bin/bash" });
  assert.equal(posixShell.command, "/bin/bash");
  assert.deepEqual(posixShell.args, ["-lc", "echo ok"]);

  const interactiveWin = resolveInteractiveShell({
    platform: "win32",
    env: { APSIS_TERMINAL_SHELL: "cmd.exe", ComSpec: "C:\\Windows\\system32\\cmd.exe" },
  });
  assert.deepEqual(interactiveWin.args, []);
});

test("目录 Junction / 文件链接回退 / 目标路径归一化与删除在当前平台正常工作", () => {
  const root = makeTempDir("apsis-plat-link-");
  try {
    const targetDir = path.join(root, "target-dir");
    const linkDir = path.join(root, "link-dir");
    fs.mkdirSync(targetDir, { recursive: true });
    fs.writeFileSync(path.join(targetDir, "hello.txt"), "hi");

    createDirectoryLinkSync(targetDir, linkDir);
    assert.equal(fs.lstatSync(linkDir).isSymbolicLink(), true);
    assert.equal(fs.readFileSync(path.join(linkDir, "hello.txt"), "utf8"), "hi");

    const rawTarget = fs.readlinkSync(linkDir);
    assert.equal(samePathForPlatform(normalizeLinkTarget(linkDir, rawTarget), targetDir), true);
    removeLinkSync(linkDir);
    assert.equal(fs.existsSync(linkDir), false);
    assert.equal(fs.existsSync(path.join(targetDir, "hello.txt")), true);

    const targetFile = path.join(root, "src.txt");
    const linkFile = path.join(root, "dst.txt");
    fs.writeFileSync(targetFile, "payload");
    const kind = createFileLinkOrHardlinkSync(targetFile, linkFile);
    assert.ok(["symlink", "hardlink", "copy"].includes(kind));
    assert.equal(fs.readFileSync(linkFile, "utf8"), "payload");

    assert.equal(samePathForPlatform("C:\\Repo\\Sub\\", "c:\\repo\\sub", "win32"), true);
    assert.equal(samePathForPlatform("/tmp/Repo", "/tmp/repo", "linux"), false);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
