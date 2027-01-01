import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { AgyLogSyncService, extractAgyConversationDbRows } from "../agy/agyLogSync.ts";
import {
  readAgySessionWorkspacePaths,
  readLatestAgyCompactionInfo,
  readLatestAgyStepTelemetry,
} from "../agy/telemetryReader.ts";
import { KeyCodeDatabase } from "../db.ts";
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
  isNativeAgyLogScannerAvailable,
  isNativeFsWatchAvailable,
  isNativeWebParserAvailable,
  nativeActivePtyCount,
  nativeAgyLogExtractDbRows,
  nativeAgyTelemetryReadCompactionAsync,
  nativeAgyTelemetryReadLatestAsync,
  nativeAgyTelemetryReadWorkspacePathsAsync,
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

function pbEncodeVarint(value: number | bigint): number[] {
  let v = typeof value === "bigint" ? value : BigInt(value);
  const out: number[] = [];
  while (v >= 0x80n) {
    out.push(Number((v & 0x7fn) | 0x80n));
    v >>= 7n;
  }
  out.push(Number(v));
  return out;
}

function pbVarint(fieldNum: number, value: number | bigint): Uint8Array {
  return Uint8Array.from([...pbEncodeVarint((fieldNum << 3) | 0), ...pbEncodeVarint(value)]);
}

function pbBytes(fieldNum: number, payload: Uint8Array): Uint8Array {
  return Uint8Array.from([
    ...pbEncodeVarint((fieldNum << 3) | 2),
    ...pbEncodeVarint(payload.length),
    ...payload,
  ]);
}

function pbString(fieldNum: number, text: string): Uint8Array {
  return pbBytes(fieldNum, new TextEncoder().encode(text));
}

function pbConcat(...parts: Uint8Array[]): Uint8Array {
  const total = parts.reduce((sum, p) => sum + p.length, 0);
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
}

function pbDuration(ms: number): Uint8Array {
  const seconds = Math.floor(ms / 1000);
  const nanos = Math.round((ms - seconds * 1000) * 1_000_000);
  const parts: Uint8Array[] = [];
  if (seconds > 0) parts.push(pbVarint(1, seconds));
  if (nanos > 0) parts.push(pbVarint(2, nanos));
  return pbConcat(...parts);
}

function pbContextGroup(opts: {
  name: string;
  groupType?: number;
  isFixed?: boolean;
  tokens: number;
  items?: Array<{ label: string; tokens: number }>;
}): Uint8Array {
  const parts: Uint8Array[] = [pbString(1, opts.name)];
  if (opts.groupType !== undefined && opts.groupType !== 0) {
    parts.push(pbVarint(2, opts.groupType));
  }
  if (opts.isFixed !== undefined && opts.isFixed !== false) {
    parts.push(pbVarint(3, 1));
  }
  parts.push(pbVarint(4, opts.tokens));
  for (const item of opts.items ?? []) {
    parts.push(pbBytes(5, pbConcat(pbString(1, item.label), pbVarint(3, item.tokens))));
  }
  return pbConcat(...parts);
}

test("Rust Stage 7A native agy-log-scanner matches TS fallback end-to-end across sync, db rows, telemetry, compaction, and workspace paths", async (t) => {
  resetNativeBridgeCacheForTests();
  const info = getNativeRuntimeInfo();
  if (!info || !isNativeAgyLogScannerAvailable()) {
    t.skip("native agy-log-scanner addon not loaded (e.g. APSIS_DISABLE_NATIVE=1)");
    return;
  }
  assert.ok(info.features.includes("agy-log-scanner"));

  const base = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-stage7a-parity-"));
  try {
    const hostHome = path.join(base, "host-home");
    const agyCliRoot = path.join(hostHome, ".gemini", "antigravity-cli");
    const convDir = path.join(agyCliRoot, "conversations");
    const brainDir = path.join(agyCliRoot, "brain");
    const profileDir = path.join(base, "profile");
    const profileConvDir = path.join(profileDir, "antigravity-acp", "conversations");
    fs.mkdirSync(convDir, { recursive: true });
    fs.mkdirSync(brainDir, { recursive: true });
    fs.mkdirSync(profileConvDir, { recursive: true });

    const rootSid = "11111111-2222-3333-4444-555555555555";
    const subSid = "22222222-3333-4444-5555-666666666666";
    const txSid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    const metaSid = "sess-stage7a-meta";
    const missingSid = "00000000-0000-0000-0000-000000000000";
    const nowSec = Math.floor(Date.now() / 1000) - 120;
    const fallbackAtMs = (nowSec - 60) * 1000;

    // 1. conversation_summaries.db with parent_conversation_id root chain
    const summaryDb = new DatabaseSync(path.join(agyCliRoot, "conversation_summaries.db"));
    summaryDb.exec(`
      CREATE TABLE conversation_summaries (
        conversation_id TEXT PRIMARY KEY,
        title TEXT NOT NULL DEFAULT '',
        workspace_uris TEXT NOT NULL DEFAULT '',
        parent_conversation_id TEXT
      );
    `);
    summaryDb
      .prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?, ?)")
      .run(rootSid, "Stage 7A 主会话", '["file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/projects/keycode"]', null);
    summaryDb
      .prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?, ?)")
      .run(subSid, "子代理会话", "", rootSid);
    summaryDb
      .prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?, ?)")
      .run(txSid, "Transcript 回退会话", '["file:///workspace/kettu"]', null);
    summaryDb.close();

    // 2. rootSid.db: steps (normal + cloned + compaction + post-compaction), gen_metadata, trajectory_metadata_blob
    const rootDbPath = path.join(convDir, `${rootSid}.db`);
    const rootDb = new DatabaseSync(rootDbPath);
    rootDb.exec(`
      CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB, step_payload BLOB);
      CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);
      CREATE TABLE trajectory_metadata_blob (data BLOB);
    `);

    const step1Usage = pbConcat(
      pbString(1, "MODEL_PLACEHOLDER_M532"),
      pbVarint(2, 50_000),
      pbVarint(3, 1_200),
      pbVarint(5, 40_000),
      pbString(7, "req-step-1"),
      pbVarint(9, 400),
      pbVarint(10, 800),
    );
    const step1Meta = pbConcat(
      pbBytes(7, pbVarint(1, nowSec)),
      pbBytes(9, step1Usage),
      pbBytes(20, pbConcat(pbVarint(2, 1), pbVarint(3, 0), pbString(4, rootSid))),
    );
    const gen0Blob = pbBytes(
      1,
      pbConcat(
        pbBytes(4, step1Usage),
        pbBytes(11, pbDuration(450)),
        pbBytes(12, pbDuration(2000)),
        pbString(19, "gemini-4-neon"),
      ),
    );

    // Cloned step from another cascade — must be filtered out by agyLogSync
    const step2Meta = pbConcat(
      pbBytes(7, pbVarint(1, nowSec + 5)),
      pbBytes(
        9,
        pbConcat(
          pbString(1, "MODEL_PLACEHOLDER_M532"),
          pbVarint(2, 999_000),
          pbVarint(3, 99_000),
          pbVarint(5, 0),
        ),
      ),
      pbBytes(
        20,
        pbConcat(pbVarint(2, 2), pbString(4, "99999999-9999-9999-9999-999999999999")),
      ),
    );

    // Compaction step (step_type = 23) with summary payload (fn=30 -> fn=5)
    const step3Payload = pbBytes(
      30,
      pbString(5, "## Compaction Summary\nRetained key context   for Stage 7A parity."),
    );

    // Post-compaction step (step_type = 15) with Antigravity 1.6.0 ContextGroup breakdown
    const step4Usage = pbConcat(
      pbVarint(1, 1537),
      pbVarint(2, 12_000),
      pbVarint(3, 600),
      pbVarint(5, 8_000),
      pbString(7, "req-step-4"),
      pbVarint(9, 100),
      pbVarint(10, 500),
    );
    const step4Meta = pbConcat(
      pbBytes(7, pbVarint(1, nowSec + 20)),
      pbBytes(9, step4Usage),
      pbBytes(20, pbConcat(pbVarint(2, 4), pbVarint(3, 1), pbString(4, rootSid))),
    );
    const ctxGroups = pbConcat(
      pbBytes(1, pbContextGroup({ name: "System Prompt", groupType: 1, isFixed: true, tokens: 2_000 })),
      pbBytes(1, pbContextGroup({ name: "Tools", groupType: 2, isFixed: true, tokens: 3_000 })),
      pbBytes(
        1,
        pbContextGroup({
          name: "Chat Messages",
          groupType: 7,
          isFixed: false,
          tokens: 7_000,
          items: [
            { label: "0: USER_INPUT", tokens: 1_500 },
            { label: "1: SYSTEM_MESSAGE", tokens: 500 },
            { label: "2: GENERIC", tokens: 5_000 },
          ],
        }),
      ),
    );
    const ctxMeta = pbConcat(pbVarint(1, 12_000), pbBytes(3, ctxGroups), pbVarint(4, 512_000));
    const gen1Blob = pbBytes(
      1,
      pbConcat(
        pbBytes(4, step4Usage),
        pbBytes(9, pbBytes(10, ctxMeta)),
        pbBytes(11, pbDuration(320)),
        pbBytes(12, pbDuration(1500)),
        pbString(19, "gemini-pro-orchestrator-neon"),
      ),
    );

    const wsUri = "file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/projects/keycode";
    const trajBlob = pbConcat(
      pbBytes(1, pbString(1, wsUri)),
      pbString(6, rootSid),
      pbString(7, wsUri),
    );

    rootDb.prepare("INSERT INTO gen_metadata (idx, data) VALUES (?, ?)").run(0, gen0Blob);
    rootDb.prepare("INSERT INTO gen_metadata (idx, data) VALUES (?, ?)").run(1, gen1Blob);
    rootDb.prepare("INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (?, ?, ?, ?)").run(1, 15, step1Meta, null);
    rootDb.prepare("INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (?, ?, ?, ?)").run(2, 1, step2Meta, null);
    rootDb.prepare("INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (?, ?, ?, ?)").run(3, 23, null, step3Payload);
    rootDb.prepare("INSERT INTO steps (idx, step_type, metadata, step_payload) VALUES (?, ?, ?, ?)").run(4, 15, step4Meta, null);
    rootDb.prepare("INSERT INTO trajectory_metadata_blob (data) VALUES (?)").run(trajBlob);
    rootDb.close();

    // 3. subSid.db: child session attributed to rootSid via parent_conversation_id, using enum 1667
    const subDbPath = path.join(convDir, `${subSid}.db`);
    const subDb = new DatabaseSync(subDbPath);
    subDb.exec("CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB);");
    const subStepMeta = pbConcat(
      pbBytes(7, pbVarint(1, nowSec + 30)),
      pbBytes(9, pbConcat(pbVarint(1, 1667), pbVarint(2, 4_000), pbVarint(3, 250))),
      pbBytes(20, pbVarint(2, 1)),
    );
    subDb.prepare("INSERT INTO steps (idx, step_type, metadata) VALUES (?, ?, ?)").run(1, 15, subStepMeta);
    subDb.close();

    // 4. transcript.jsonl fallback for txSid (no .db)
    const txDir = path.join(brainDir, txSid, ".system_generated", "logs");
    fs.mkdirSync(txDir, { recursive: true });
    fs.writeFileSync(
      path.join(txDir, "transcript.jsonl"),
      [
        JSON.stringify({ event: "ignore_me", text: "hello" }),
        JSON.stringify({
          step_index: 7,
          model: "gemini-4-hydrogen",
          input_tokens: 10_000,
          output_tokens: 500,
          cache_read_tokens: 2_000,
          thinking_tokens: 150,
          created_at: new Date((nowSec + 40) * 1000).toISOString(),
        }),
      ].join("\n") + "\n",
    );

    // 5. .meta workspace path file with percent-encoded Chinese URI
    fs.writeFileSync(
      path.join(profileConvDir, `${metaSid}.meta`),
      JSON.stringify({ cwd: "file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/worktree" }),
    );

    const readLedgerSnapshot = (sqliteDb: KeyCodeDatabase) =>
      sqliteDb.sqlite
        .prepare(
          `SELECT message_id, agy_session_id, thread_title, agy_account, model_id,
                  input_tokens, cached_tokens, cache_write_tokens, thinking_tokens,
                  response_tokens, output_tokens, created_at
           FROM usage_ledger
           ORDER BY message_id ASC`,
        )
        .all();

    const runAllChecks = async (dbFile: string) => {
      const kcDb = new KeyCodeDatabase(dbFile);
      try {
        const syncer = new AgyLogSyncService(kcDb, { hostHome });
        const syncFirst = await syncer.syncIncremental();
        const syncSecond = await syncer.syncIncremental();
        const ledgerRows = readLedgerSnapshot(kcDb);

        const extracted = extractAgyConversationDbRows(
          rootDbPath,
          rootSid,
          "acct-1",
          fallbackAtMs,
          { title: "Override Title", workspaceName: null, rootConversationId: null },
        );
        const extractedMissing = extractAgyConversationDbRows(
          path.join(base, "does-not-exist.db"),
          rootSid,
          null,
          fallbackAtMs,
        );
        const telemetry = await readLatestAgyStepTelemetry(hostHome, rootSid);
        const telemetryMissing = await readLatestAgyStepTelemetry(hostHome, missingSid);
        const compaction = await readLatestAgyCompactionInfo(hostHome, rootSid);
        const compactionFiltered = await readLatestAgyCompactionInfo(hostHome, rootSid, null, 3);
        const wsDb = await readAgySessionWorkspacePaths(null, rootSid, hostHome);
        const wsMeta = await readAgySessionWorkspacePaths(profileDir, metaSid, hostHome);
        const wsMissing = await readAgySessionWorkspacePaths(profileDir, missingSid, hostHome);

        return {
          syncFirst: {
            scannedFiles: syncFirst.scannedFiles,
            updatedFiles: syncFirst.updatedFiles,
            importedSteps: syncFirst.importedSteps,
            skippedFiles: syncFirst.skippedFiles,
          },
          syncSecond: {
            scannedFiles: syncSecond.scannedFiles,
            updatedFiles: syncSecond.updatedFiles,
            importedSteps: syncSecond.importedSteps,
            skippedFiles: syncSecond.skippedFiles,
          },
          ledgerRows,
          extracted,
          extractedMissing,
          telemetry,
          telemetryMissing,
          compaction,
          compactionFiltered,
          wsDb,
          wsMeta,
          wsMissing,
        };
      } finally {
        kcDb.sqlite.close();
      }
    };

    // Native mode checks + verify null (not undefined) on missing targets
    assert.equal(nativeAgyLogExtractDbRows(path.join(base, "does-not-exist.db"), rootSid, null, fallbackAtMs), null);
    assert.equal(await nativeAgyTelemetryReadLatestAsync(hostHome, missingSid), null);
    assert.equal(await nativeAgyTelemetryReadCompactionAsync(hostHome, missingSid), null);
    assert.equal(await nativeAgyTelemetryReadWorkspacePathsAsync(profileDir, missingSid, hostHome), null);

    const nativeRes = await runAllChecks(path.join(base, "native.sqlite"));

    // Pure-TS fallback mode checks + verify undefined on disabled native wrappers
    const prevEnv = process.env.APSIS_DISABLE_NATIVE;
    let fallbackRes: Awaited<ReturnType<typeof runAllChecks>>;
    try {
      process.env.APSIS_DISABLE_NATIVE = "1";
      assert.equal(isNativeAgyLogScannerAvailable(), false);
      assert.equal(nativeAgyLogExtractDbRows(rootDbPath, rootSid, null, fallbackAtMs), undefined);
      assert.equal(await nativeAgyTelemetryReadLatestAsync(hostHome, rootSid), undefined);
      assert.equal(await nativeAgyTelemetryReadCompactionAsync(hostHome, rootSid), undefined);
      assert.equal(await nativeAgyTelemetryReadWorkspacePathsAsync(profileDir, metaSid, hostHome), undefined);

      fallbackRes = await runAllChecks(path.join(base, "fallback.sqlite"));
    } finally {
      if (prevEnv === undefined) delete process.env.APSIS_DISABLE_NATIVE;
      else process.env.APSIS_DISABLE_NATIVE = prevEnv;
      resetNativeBridgeCacheForTests();
    }

    // Sanity assertions on expected values
    assert.deepEqual(nativeRes.syncFirst, {
      scannedFiles: 3,
      updatedFiles: 3,
      importedSteps: 4,
      skippedFiles: 0,
    });
    assert.deepEqual(nativeRes.syncSecond, {
      scannedFiles: 3,
      updatedFiles: 0,
      importedSteps: 0,
      skippedFiles: 3,
    });
    assert.equal(nativeRes.extractedMissing, null);
    assert.equal(nativeRes.telemetryMissing, null);
    assert.equal(nativeRes.compactionFiltered, null);
    assert.equal(nativeRes.wsMissing, null);
    assert.equal(nativeRes.telemetry?.stepIndex, 4);
    assert.equal(nativeRes.telemetry?.model, "gemini-pro-orchestrator-neon");
    assert.equal(nativeRes.compaction?.stepIndex, 3);
    assert.equal(nativeRes.compaction?.tokensBefore, 50_000);
    assert.equal(nativeRes.compaction?.tokensAfter, 12_000);
    assert.equal(
      nativeRes.compaction?.summaryExcerpt,
      "Compaction Summary Retained key context for Stage 7A parity.",
    );
    assert.deepEqual(nativeRes.wsDb, ["/home/hina/数据盘/projects/keycode"]);
    assert.deepEqual(nativeRes.wsMeta, ["/home/hina/数据盘/worktree"]);

    // Exact native vs pure-TS fallback parity across all 5 Stage 7A surfaces
    assert.deepEqual(nativeRes, fallbackRes);
  } finally {
    fs.rmSync(base, { recursive: true, force: true });
  }
});
