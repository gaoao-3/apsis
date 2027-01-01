import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { searchWorkspaceContent, searchWorkspaceFiles } from "../files/FileService.ts";
import {
  getGitCommitDiff,
  getGitCommitLog,
  getGitStatus,
  getWorkingTreeDiff,
  listBranches,
} from "../git/GitService.ts";
import { TerminalService } from "../terminal/TerminalService.ts";
import { parseHtmlDocument, parseHtmlDocumentAsync } from "../web/webParserService.ts";
import {
  getNativeRuntimeInfo,
  isNativeFsWatchAvailable,
  isNativeWebParserAvailable,
  nativeActivePtyCount,
  nativeFsStatDir,
  nativeFsStatDirAsync,
  nativeFsStatSubdirs,
  nativeFsStatSubdirsAsync,
  nativeFsWatchActiveCount,
  nativeFsWatchOpen,
  nativeWebParseHtml,
  nativeWebParseHtmlAsync,
  resetNativeBridgeCacheForTests,
} from "./nativeBridge.ts";

async function waitFor(predicate: () => boolean, timeoutMs = 4_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (predicate()) return;
    await new Promise((r) => setTimeout(r, 35));
  }
  throw new Error("Timed out waiting for native PTY condition");
}

test("apsis-native Rust addon loads and accelerates searchWorkspaceFiles + searchWorkspaceContent", async (t) => {
  resetNativeBridgeCacheForTests();
  const info = getNativeRuntimeInfo();
  if (!info) {
    t.skip("native .node addon not built for this platform yet");
    return;
  }

  assert.ok(info.features.includes("portable-pty"));
  assert.ok(info.features.includes("ripgrep-search"));
  assert.ok(info.features.includes("preview-ws-hmr"));
  assert.ok(info.features.includes("native-port-discovery"));
  assert.ok(info.features.includes("gix-git"));
  assert.ok(info.features.includes("voice-dsp-opus"));

  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-native-search-"));
  try {
    fs.mkdirSync(path.join(root, "src/core"), { recursive: true });
    fs.mkdirSync(path.join(root, "node_modules/fake"), { recursive: true });
    fs.writeFileSync(
      path.join(root, "src/core/engine.ts"),
      [
        "export const TAG = 'ApsisNativeV1';",
        "export const greet = () => '你好 Rust Ripgrep 内核';",
      ].join("\n"),
    );
    fs.writeFileSync(path.join(root, "node_modules/fake/skip.ts"), "ApsisNativeV1\n");
    fs.writeFileSync(path.join(root, "bin.dat"), Buffer.from([0x00, 0x01, ...Buffer.from("ApsisNativeV1")]));

    const files = searchWorkspaceFiles(root, "engine", 10);
    assert.deepEqual(files, ["src/core/engine.ts"]);
    assert.deepEqual(searchWorkspaceFiles(root, "skip.ts", 10), []);

    const literal = await searchWorkspaceContent(root, "apsisnativev1");
    assert.equal(literal.engine, "native");
    assert.equal(literal.truncated, false);
    assert.equal(literal.matches.length, 1);
    assert.equal(literal.matches[0]?.relativePath, "src/core/engine.ts");
    assert.equal(literal.matches[0]?.line, 1);

    const utf8 = await searchWorkspaceContent(root, "Rust Ripgrep", { caseSensitive: true });
    assert.equal(utf8.engine, "native");
    assert.equal(utf8.matches.length, 1);
    assert.equal(utf8.matches[0]?.line, 2);
    assert.equal(utf8.matches[0]?.matchText, "Rust Ripgrep");

    const regexRes = await searchWorkspaceContent(root, "ApsisNativeV\\d+", { regex: true });
    assert.equal(regexRes.engine, "native");
    assert.equal(regexRes.matches.length, 1);
    assert.equal(regexRes.matches[0]?.matchText, "ApsisNativeV1");

    // Verify APSIS_DISABLE_NATIVE=1 gracefully falls back
    const prevEnv = process.env.APSIS_DISABLE_NATIVE;
    try {
      process.env.APSIS_DISABLE_NATIVE = "1";
      assert.equal(getNativeRuntimeInfo(), null);
      const fallback = await searchWorkspaceContent(root, "ApsisNativeV1");
      assert.notEqual(fallback.engine, "native");
      assert.equal(fallback.matches.length, 1);
    } finally {
      if (prevEnv === undefined) delete process.env.APSIS_DISABLE_NATIVE;
      else process.env.APSIS_DISABLE_NATIVE = prevEnv;
      resetNativeBridgeCacheForTests();
    }
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("TerminalService runs natively via Rust portable-pty with SIGINT, resize, and clean disposal", async (t) => {
  resetNativeBridgeCacheForTests();
  if (!getNativeRuntimeInfo()) {
    t.skip("native .node addon not built for this platform yet");
    return;
  }

  const events: Array<{ type: string; payload: unknown }> = [];
  const svc = new TerminalService({
    broadcastAll: () => {},
    broadcastThread: (_tid, ev) => events.push(ev),
  });

  try {
    const snap = svc.openOrAttach("t-native-pty", os.tmpdir(), { cols: 92, rows: 30 });
    assert.equal(snap.running, true);
    assert.equal(svc.getSessionBackend("t-native-pty"), "native");
    assert.ok(nativeActivePtyCount() >= 1);

    assert.equal(svc.writeInput("t-native-pty", 'echo NATIVE_RUST""_PTY_OK\r'), true);
    await waitFor(() => svc.getSnapshot("t-native-pty").buffer.includes("NATIVE_RUST_PTY_OK"));
    await waitFor(() => events.some((e) => e.type === "terminal.output"));

    assert.equal(svc.resize("t-native-pty", 110, 36), true);
    assert.equal(svc.getSnapshot("t-native-pty").cols, 110);

    // Interrupt blocking task with SIGINT while keeping interactive shell alive
    svc.writeInput("t-native-pty", "sleep 30\r");
    await new Promise((r) => setTimeout(r, 180));
    assert.equal(svc.sendSignal("t-native-pty", "SIGINT"), true);
    await new Promise((r) => setTimeout(r, 180));
    svc.writeInput("t-native-pty", 'echo SURVIVED""_SIGINT\r');
    await waitFor(() => svc.getSnapshot("t-native-pty").buffer.includes("SURVIVED_SIGINT"));
  } finally {
    svc.disposeAll();
  }

  await waitFor(() => nativeActivePtyCount() === 0);
  assert.equal(nativeActivePtyCount(), 0);
});

test("GitService read-only status/diff/log/branches match between gix native and git CLI fallback", async (t) => {
  resetNativeBridgeCacheForTests();
  if (!getNativeRuntimeInfo()) {
    t.skip("native .node addon not built for this platform yet");
    return;
  }

  const runGitSync = (cwd: string, args: string[]) => {
    execFileSync("git", args, {
      cwd,
      env: {
        ...process.env,
        GIT_AUTHOR_NAME: "Gix Tester",
        GIT_AUTHOR_EMAIL: "gix@apsis.dev",
        GIT_COMMITTER_NAME: "Gix Tester",
        GIT_COMMITTER_EMAIL: "gix@apsis.dev",
      },
      stdio: "pipe",
    });
  };

  const base = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-gix-parity-"));
  const repoDir = path.join(base, "repo");
  fs.mkdirSync(repoDir, { recursive: true });
  try {
    runGitSync(repoDir, ["init", "-b", "main"]);
    fs.writeFileSync(path.join(repoDir, "app.ts"), "export const a = 1;\nexport const b = 2;\n");
    runGitSync(repoDir, ["add", "."]);
    runGitSync(repoDir, ["commit", "-m", "feat: init"]);

    fs.writeFileSync(path.join(repoDir, "app.ts"), "export const a = 1;\nexport const b = 99;\n");
    fs.writeFileSync(path.join(repoDir, "extra.md"), "# Doc\n");
    runGitSync(repoDir, ["add", "."]);
    runGitSync(repoDir, ["commit", "-m", "fix: bump b", "-m", "Body line"]);
    runGitSync(repoDir, ["tag", "v1.0.0"]);

    // Dirty working tree: staged + unstaged + untracked
    fs.writeFileSync(path.join(repoDir, "staged.txt"), "one\ntwo\n");
    runGitSync(repoDir, ["add", "staged.txt"]);
    fs.writeFileSync(path.join(repoDir, "app.ts"), "export const a = 1;\nexport const b = 123;\n");
    fs.writeFileSync(path.join(repoDir, "fresh.txt"), "hello\nworld");

    const nativeStatus = await getGitStatus(repoDir);
    const nativeDiff = await getWorkingTreeDiff(repoDir);
    const nativeLog = await getGitCommitLog(repoDir, 10);
    const nativeCommitDiff = await getGitCommitDiff(repoDir, nativeLog.commits[0]!.shortHash);
    const nativeBranches = await listBranches(repoDir);

    const prevEnv = process.env.APSIS_DISABLE_NATIVE;
    let cliStatus: Awaited<ReturnType<typeof getGitStatus>>;
    let cliDiff: Awaited<ReturnType<typeof getWorkingTreeDiff>>;
    let cliLog: Awaited<ReturnType<typeof getGitCommitLog>>;
    let cliCommitDiff: Awaited<ReturnType<typeof getGitCommitDiff>>;
    let cliBranches: string[];
    try {
      process.env.APSIS_DISABLE_NATIVE = "1";
      assert.equal(getNativeRuntimeInfo(), null);
      cliStatus = await getGitStatus(repoDir);
      cliDiff = await getWorkingTreeDiff(repoDir);
      cliLog = await getGitCommitLog(repoDir, 10);
      cliCommitDiff = await getGitCommitDiff(repoDir, cliLog.commits[0]!.shortHash);
      cliBranches = await listBranches(repoDir);
    } finally {
      if (prevEnv === undefined) delete process.env.APSIS_DISABLE_NATIVE;
      else process.env.APSIS_DISABLE_NATIVE = prevEnv;
      resetNativeBridgeCacheForTests();
    }

    assert.equal(nativeStatus.isRepo, true);
    assert.equal(nativeStatus.branch, cliStatus.branch);
    assert.equal(nativeStatus.isWorktree, cliStatus.isWorktree);
    assert.equal(nativeStatus.ahead, cliStatus.ahead);
    assert.equal(nativeStatus.behind, cliStatus.behind);
    assert.deepEqual(
      [...nativeStatus.files].sort((a, b) => a.path.localeCompare(b.path)),
      [...cliStatus.files].sort((a, b) => a.path.localeCompare(b.path)),
    );

    assert.deepEqual(
      nativeDiff.map((f) => ({ path: f.path, status: f.status, ins: f.insertions, del: f.deletions })).sort((a, b) => a.path.localeCompare(b.path)),
      cliDiff.map((f) => ({ path: f.path, status: f.status, ins: f.insertions, del: f.deletions })).sort((a, b) => a.path.localeCompare(b.path)),
    );

    assert.equal(nativeLog.commits.length, cliLog.commits.length);
    assert.equal(nativeLog.commits[0]!.hash, cliLog.commits[0]!.hash);
    assert.equal(nativeLog.commits[0]!.subject, cliLog.commits[0]!.subject);
    assert.equal(nativeLog.commits[0]!.body, cliLog.commits[0]!.body);
    assert.equal(nativeLog.commits[0]!.filesChanged, cliLog.commits[0]!.filesChanged);
    assert.equal(nativeLog.commits[0]!.additions, cliLog.commits[0]!.additions);
    assert.equal(nativeLog.commits[0]!.deletions, cliLog.commits[0]!.deletions);
    assert.ok(nativeLog.commits[0]!.refs.some((r) => r.includes("tag: v1.0.0")));

    assert.equal(nativeCommitDiff.commit.hash, cliCommitDiff.commit.hash);
    assert.deepEqual(
      nativeCommitDiff.files.map((f) => ({ path: f.path, status: f.status, ins: f.insertions, del: f.deletions })).sort((a, b) => a.path.localeCompare(b.path)),
      cliCommitDiff.files.map((f) => ({ path: f.path, status: f.status, ins: f.insertions, del: f.deletions })).sort((a, b) => a.path.localeCompare(b.path)),
    );
    assert.deepEqual([...nativeBranches].sort(), [...cliBranches].sort());
  } finally {
    fs.rmSync(base, { recursive: true, force: true });
  }
});

test("Rust Stage 5 native parallel directory scanner & notify file watcher work end-to-end", async (t) => {
  const info = getNativeRuntimeInfo();
  if (!info || !isNativeFsWatchAvailable()) {
    t.skip("native fs_ops addon not loaded (e.g. APSIS_DISABLE_NATIVE=1)");
    return;
  }
  assert.ok(info.features.includes("fs-watch"));
  assert.ok(info.features.includes("parallel-dir-scan"));

  const base = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-native-fsops-"));
  try {
    const brainDir = path.join(base, "brain");
    for (let i = 0; i < 6; i++) {
      const sub = path.join(brainDir, `sess-${i}`);
      fs.mkdirSync(path.join(sub, "nested"), { recursive: true });
      fs.writeFileSync(path.join(sub, "a.txt"), "x".repeat(100 + i * 10));
      fs.writeFileSync(path.join(sub, "nested", "b.txt"), "y".repeat(250));
    }

    const syncBatch = nativeFsStatSubdirs(brainDir, 5);
    const asyncBatch = await nativeFsStatSubdirsAsync(brainDir, 5);
    assert.ok(syncBatch && asyncBatch);
    assert.equal(syncBatch.length, 6);
    assert.equal(asyncBatch.length, 6);

    const byName = new Map(syncBatch.map((s) => [s.name, s]));
    assert.equal(byName.get("sess-0")?.bytes, 350);
    assert.equal(byName.get("sess-5")?.bytes, 400);
    assert.equal(byName.get("sess-0")?.fileCount, 2);

    const singleSync = nativeFsStatDir(brainDir, 5);
    const singleAsync = await nativeFsStatDirAsync(brainDir, 5);
    assert.ok(singleSync && singleAsync);
    assert.equal(singleSync.bytes, singleAsync.bytes);
    assert.equal(singleSync.fileCount, 12);

    const workDir = path.join(base, "work");
    fs.mkdirSync(path.join(workDir, "src"), { recursive: true });
    fs.mkdirSync(path.join(workDir, "node_modules", "foo"), { recursive: true });
    fs.mkdirSync(path.join(workDir, ".git"), { recursive: true });

    const events: Array<{ paths: string[]; gitChanged: boolean }> = [];
    const handle = nativeFsWatchOpen(
      { root: workDir, debounceMs: 70, maxPathsPerEvent: 32 },
      (ev) => {
        events.push({ paths: ev.changedPaths, gitChanged: ev.gitChanged });
      },
    );
    assert.ok(handle);
    assert.equal(nativeFsWatchActiveCount() >= 1, true);

    fs.writeFileSync(path.join(workDir, "node_modules", "foo", "skip.js"), "nope");
    fs.writeFileSync(path.join(workDir, "src", "index.ts"), "export const ok = true;\n");
    fs.writeFileSync(path.join(workDir, ".git", "HEAD"), "ref: refs/heads/main\n");

    const deadline = Date.now() + 3000;
    while (Date.now() < deadline) {
      const hasSrc = events.some((e) => e.paths.includes("src/index.ts"));
      const hasGit = events.some((e) => e.gitChanged);
      if (hasSrc && hasGit) break;
      await new Promise((r) => setTimeout(r, 40));
    }

    assert.ok(events.some((e) => e.paths.includes("src/index.ts")));
    assert.ok(events.some((e) => e.gitChanged));
    assert.ok(!events.some((e) => e.paths.some((p) => p.includes("node_modules"))));

    assert.equal(handle.close(), true);
  } finally {
    fs.rmSync(base, { recursive: true, force: true });
  }
});

test("Rust Stage 6 native html5ever/scraper web parser matches contract and recovers malformed HTML", async (t) => {
  resetNativeBridgeCacheForTests();
  const info = getNativeRuntimeInfo();
  if (!info || !isNativeWebParserAvailable()) {
    t.skip("native html5-web-parser addon not loaded (e.g. APSIS_DISABLE_NATIVE=1)");
    return;
  }
  assert.ok(info.features.includes("html5-web-parser"));

  const malformedHtml = `
    <!doctype html>
    <html lang="zh-CN">
      <head>
        <title>Rust HTML5 解析测试</title>
        <meta property="og:site_name" content="Apsis Docs" />
        <meta name="author" content="Hina" />
      </head>
      <body>
        <header><nav><a href="/home">首页导航</a></nav></header>
        <article>
          <h1>Stage 6 实战指南</h1>
          <p>未闭合段落与 <strong>加粗文本 与 <a href="/guide/start">快速上手</a>
          <p>第二段自动容错闭合，包含实体 &amp; &lt;html5ever&gt; 以及懒加载图片：
            <img data-src="/img/arch.png" alt="架构图" />
          <pre><code class="language-rust">fn main() { println!("ok"); }</code></pre>
          <table>
            <tr><th>阶段</th><th>引擎</tr>
            <tr><td>Stage 6<td>html5ever
          </table>
        </article>
        <footer>Copyright 2027</footer>
      </body>
    </html>
  `;

  const url = "https://docs.apsis.dev/rust/stage6";
  const directSync = nativeWebParseHtml(malformedHtml, url);
  const directAsync = await nativeWebParseHtmlAsync(malformedHtml, url);
  assert.ok(directSync && directAsync);
  assert.deepEqual(directAsync, directSync);

  assert.equal(directSync.title, "Rust HTML5 解析测试");
  assert.equal(directSync.siteName, "Apsis Docs");
  assert.equal(directSync.author, "Hina");
  assert.equal(directSync.lang, "zh-CN");
  assert.ok(directSync.markdown.includes("# Stage 6 实战指南"));
  assert.ok(directSync.markdown.includes("[快速上手](https://docs.apsis.dev/guide/start)"));
  assert.ok(directSync.markdown.includes("![架构图](https://docs.apsis.dev/img/arch.png)"));
  assert.ok(directSync.markdown.includes("```rust\nfn main() { println!(\"ok\"); }\n```"));
  assert.ok(directSync.markdown.includes("| 阶段 | 引擎 |"));
  assert.ok(directSync.markdown.includes("| Stage 6 | html5ever |"));
  assert.ok(!directSync.markdown.includes("首页导航"));
  assert.ok(!directSync.markdown.includes("Copyright 2027"));
  assert.equal(directSync.charCount, directSync.markdown.length);
  assert.ok(directSync.wordCount > 10);

  const pageSync = parseHtmlDocument(malformedHtml, url);
  const pageAsync = await parseHtmlDocumentAsync(malformedHtml, url);
  assert.equal(pageSync.markdown, directSync.markdown);
  assert.equal(pageAsync.markdown, directSync.markdown);
  assert.equal(pageSync.finalUrl, url);
});
