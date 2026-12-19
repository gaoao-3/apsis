import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

import { KeyCodeDatabase } from "../db.ts";
import { AgyLogSyncService, extractAgyConversationDbRows, resolveAgyLogModelName } from "./agyLogSync.ts";
import { readAgySessionWorkspacePaths } from "./telemetryReader.ts";

function encodeVarint(value: number | bigint): number[] {
  let v = typeof value === "bigint" ? value : BigInt(value);
  const out: number[] = [];
  while (v >= 0x80n) {
    out.push(Number((v & 0x7fn) | 0x80n));
    v >>= 7n;
  }
  out.push(Number(v));
  return out;
}

function pbFieldVarint(fieldNum: number, value: number | bigint): Uint8Array {
  return Uint8Array.from([...encodeVarint((fieldNum << 3) | 0), ...encodeVarint(value)]);
}

function pbFieldBytes(fieldNum: number, payload: Uint8Array): Uint8Array {
  return Uint8Array.from([
    ...encodeVarint((fieldNum << 3) | 2),
    ...encodeVarint(payload.length),
    ...payload,
  ]);
}

function pbFieldString(fieldNum: number, text: string): Uint8Array {
  return pbFieldBytes(fieldNum, new TextEncoder().encode(text));
}

function concatBytes(...parts: Uint8Array[]): Uint8Array {
  const total = parts.reduce((sum, p) => sum + p.length, 0);
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
}

function buildStepMetadata(opts: {
  createdAtSec: number;
  model: string;
  inputTokens: number;
  outputTokens: number;
  cacheReadTokens: number;
  stepIndex: number;
  originCascadeId?: string;
}): Uint8Array {
  const ts = pbFieldVarint(1, opts.createdAtSec);
  const usage = concatBytes(
    pbFieldString(1, opts.model),
    pbFieldVarint(2, opts.inputTokens),
    pbFieldVarint(3, opts.outputTokens),
    pbFieldVarint(5, opts.cacheReadTokens),
  );
  const execMetaParts = [pbFieldVarint(2, opts.stepIndex)];
  if (opts.originCascadeId) {
    execMetaParts.push(pbFieldString(4, opts.originCascadeId));
  }
  return concatBytes(
    pbFieldBytes(7, ts),
    pbFieldBytes(9, usage),
    pbFieldBytes(20, concatBytes(...execMetaParts)),
  );
}

test("resolveAgyLogModelName 解析占位符、responseModel 与显示名", () => {
  assert.equal(resolveAgyLogModelName({ model: "MODEL_PLACEHOLDER_M532" }), "gemini-4-neon");
  assert.equal(resolveAgyLogModelName({ model: "MODEL_PLACEHOLDER_M402" }), "claude-opus-5-5-high");
  assert.equal(
    resolveAgyLogModelName({ responseModel: "claude-opus-4-6", model: "MODEL_PLACEHOLDER_M999" }),
    "claude-opus-4-6",
  );
  assert.equal(
    resolveAgyLogModelName({ displayName: "Gemini 4 Neon (XHigh)" }),
    "gemini-4-neon",
  );
});

test("AgyLogSyncService 增量同步 .db 与 transcript 回退，并在 scope=all 时与 Apsis 精确去重", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-agy-log-sync-"));
  try {
    const hostHome = path.join(dir, "host-home");
    const agyCliRoot = path.join(hostHome, ".gemini", "antigravity-cli");
    const convDir = path.join(agyCliRoot, "conversations");
    const brainDir = path.join(agyCliRoot, "brain");
    fs.mkdirSync(convDir, { recursive: true });
    fs.mkdirSync(brainDir, { recursive: true });

    const sharedSessionId = "11111111-2222-3333-4444-555555555555";
    const externalSessionId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    const nowSec = Math.floor(Date.now() / 1000) - 60;

    // 1. 创建 conversation_summaries.db 提供会话标题
    const summaryDb = new DatabaseSync(path.join(agyCliRoot, "conversation_summaries.db"));
    summaryDb.exec(`
      CREATE TABLE conversation_summaries (
        conversation_id TEXT PRIMARY KEY,
        title TEXT NOT NULL DEFAULT '',
        workspace_uris TEXT NOT NULL DEFAULT ''
      );
    `);
    summaryDb
      .prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?)")
      .run(sharedSessionId, "Apsis 同源会话", '["file:///workspace/keycode"]');
    summaryDb
      .prepare("INSERT INTO conversation_summaries VALUES (?, ?, ?)")
      .run(externalSessionId, "终端 Kettu 会话", '["file:///workspace/kettu"]');
    summaryDb.close();

    // 2. 创建 sharedSessionId 的 .db（含 1 条正常步 + 1 条应被过滤的克隆步）
    const convDbPath = path.join(convDir, `${sharedSessionId}.db`);
    const convDb = new DatabaseSync(convDbPath);
    convDb.exec(`
      CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB);
      CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);
    `);
    // 正常步：gemini-4-neon 1M in ($3) + 1M cached ($0.15) + 0.1M out ($1.50) = $4.65; saved = $2.85
    const goodMeta = buildStepMetadata({
      createdAtSec: nowSec,
      model: "MODEL_PLACEHOLDER_M532",
      inputTokens: 1_000_000,
      outputTokens: 100_000,
      cacheReadTokens: 1_000_000,
      stepIndex: 1,
      originCascadeId: sharedSessionId,
    });
    // 克隆步（来自别的父会话），必须跳过
    const clonedMeta = buildStepMetadata({
      createdAtSec: nowSec,
      model: "MODEL_PLACEHOLDER_M532",
      inputTokens: 9_000_000,
      outputTokens: 900_000,
      cacheReadTokens: 0,
      stepIndex: 2,
      originCascadeId: "99999999-9999-9999-9999-999999999999",
    });
    convDb.prepare("INSERT INTO steps VALUES (1, 1, ?)").run(goodMeta);
    convDb.prepare("INSERT INTO steps VALUES (2, 1, ?)").run(clonedMeta);
    convDb.close();

    // 3. 创建 externalSessionId 的 transcript.jsonl 回退日志（无 .db）
    const extLogDir = path.join(brainDir, externalSessionId, ".system_generated", "logs");
    fs.mkdirSync(extLogDir, { recursive: true });
    // gemini-4-hydrogen ($1.5 / $0.075 / $7.5): 1M in ($1.50) + 0.1M out ($0.75) = $2.25
    fs.writeFileSync(
      path.join(extLogDir, "transcript.jsonl"),
      `${JSON.stringify({
        step_index: 5,
        model: "gemini-4-hydrogen",
        input_tokens: 1_000_000,
        output_tokens: 100_000,
        cache_read_tokens: 0,
        created_at: new Date(nowSec * 1000).toISOString(),
      })}\n`,
    );

    // 4. 在 KeyCodeDatabase 中创建两条 Apsis 会话：一条绑定 sharedSessionId（模拟同源），一条 Pi 会话
    const db = new KeyCodeDatabase(path.join(dir, "keycode.sqlite"));
    const nowIso = new Date(nowSec * 1000).toISOString();
    try {
    const tAgy = db.createThread({
      projectId: null,
      title: "Apsis 实时会话",
      cwd: dir,
      engine: "agy",
      provider: "agy",
      modelId: "gemini-4-neon",
    });
    db.updateThread(tAgy.id, { agySessionId: sharedSessionId });
    db.appendMessage({
      id: "apsis-agy-msg-1",
      threadId: tAgy.id,
      role: "assistant",
      text: "ok",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: nowIso,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 1_000_000,
        cacheWriteTokens: 0,
        outputTokens: 100_000,
        costUsd: 0,
      },
    });

    const tPi = db.createThread({
      projectId: null,
      title: "Pi API 会话",
      cwd: dir,
      engine: "pi",
      provider: "openai",
      modelId: "gpt-5.4",
    });
    db.appendMessage({
      id: "apsis-pi-msg-1",
      threadId: tPi.id,
      role: "assistant",
      text: "pi ok",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: nowIso,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 0,
        cacheWriteTokens: 0,
        outputTokens: 100_000,
        costUsd: 4.0,
      },
    });

    const syncer = new AgyLogSyncService(db, { hostHome });
    const first = await syncer.syncIncremental();
    assert.equal(first.scannedFiles, 2);
    assert.equal(first.updatedFiles, 2);
    assert.equal(first.importedSteps, 2);
    assert.equal(first.skippedFiles, 0);

    // 二次增量同步应全部命中游标跳过
    const second = await syncer.syncIncremental();
    assert.equal(second.scannedFiles, 2);
    assert.equal(second.updatedFiles, 0);
    assert.equal(second.skippedFiles, 2);

    // scope = "apsis": 仅包含 Apsis 的 2 条（$4.65 + $4.00 = $8.65）
    const apsisOnly = db.getUsageAggregation(30, "apsis");
    assert.equal(apsisOnly.scope, "apsis");
    assert.ok(Math.abs(apsisOnly.totalCostUsd - 8.65) < 1e-3);
    assert.equal(apsisOnly.threads.length, 2);

    // scope = "all": 包含 sharedSessionId（去重，只算 1 次 $4.65）+ externalSessionId ($2.25) + Pi ($4.00) = $10.90
    const allScope = db.getUsageAggregation(30, "all");
    assert.equal(allScope.scope, "all");
    assert.equal(allScope.syncedLogFiles, 2);
    assert.equal(allScope.syncedLogSteps, 2);
    assert.ok(Math.abs(allScope.totalCostUsd - 10.9) < 1e-3);
    assert.ok(Math.abs(allScope.subscriptionCostUsd - 6.9) < 1e-3);
    assert.ok(Math.abs(allScope.apiPaidCostUsd - 4.0) < 1e-3);
    assert.ok(Math.abs(allScope.cacheSavedUsd - 2.85) < 1e-3);

    // 验证同源会话自动挂回 Apsis 活线程（external=false），外部会话标记 external=true 且带真实标题
    const linkedThread = allScope.threads.find((t) => t.id === tAgy.id);
    const extThread = allScope.threads.find((t) => t.id === `agy:${externalSessionId}`);
    assert.ok(linkedThread);
    assert.equal(linkedThread.external, false);
    assert.equal(linkedThread.title, "Apsis 实时会话");
    assert.ok(extThread);
    assert.equal(extThread.external, true);
    assert.equal(extThread.source, "agy_log");
    assert.equal(extThread.title, "终端 Kettu 会话");

    // 验证 7 天返回 7 个连续本地自然日、24h 返回 24 个连续本地小时桶
    const weekStats = db.getUsageAggregation(7, "all");
    assert.equal(weekStats.bucketUnit, "day");
    assert.equal(weekStats.daily.length, 7);
    const dayStats = db.getUsageAggregation(1, "all");
    assert.equal(dayStats.bucketUnit, "hour");
    assert.equal(dayStats.daily.length, 24);
    assert.ok(dayStats.daily.every((b) => /^\d{4}-\d{2}-\d{2} \d{2}:00$/.test(b.date)));
    } finally {
      db.sqlite.close();
    }
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("scope=apsis 优先采用 Apsis 会话对应的 agy_log 完整步级用量，不漏算中间工具步且排除外部会话", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-usage-apsis-scope-"));
  try {
    const db = new KeyCodeDatabase(path.join(dir, "keycode.sqlite"));
    try {
      const apsisSid = "22222222-3333-4444-5555-666666666666";
    const extSid = "77777777-8888-9999-aaaa-bbbbbbbbbbbb";
    const nowIso = new Date().toISOString();

    const tAgy = db.createThread({
      projectId: null,
      title: "多步工具调用会话",
      cwd: dir,
      engine: "agy",
      provider: "agy",
      modelId: "gemini-4-neon",
    });
    db.updateThread(tAgy.id, { agySessionId: apsisSid });

    // Apsis 消息表只落了最后 1 步（$4.65）
    db.appendMessage({
      id: "apsis-last-step-only",
      threadId: tAgy.id,
      role: "assistant",
      text: "done",
      thinking: "",
      toolCalls: [],
      attachments: [],
      createdAt: nowIso,
      usage: {
        inputTokens: 1_000_000,
        cachedTokens: 1_000_000,
        cacheWriteTokens: 0,
        outputTokens: 100_000,
        costUsd: 0,
      },
    });

    // agy_log 同步到了该 Apsis 会话的 2 步（共 $9.30）+ 外部会话 1 步（$4.65）
    db.upsertAgyLogUsageBatch(
      [
        {
          messageId: `agylog:${apsisSid}:1`,
          agySessionId: apsisSid,
          threadTitle: "多步工具调用会话",
          agyAccount: null,
          modelId: "gemini-4-neon",
          inputTokens: 1_000_000,
          cachedTokens: 1_000_000,
          cacheWriteTokens: 0,
          thinkingTokens: 0,
          responseTokens: 100_000,
          outputTokens: 100_000,
          createdAt: nowIso,
        },
        {
          messageId: `agylog:${apsisSid}:2`,
          agySessionId: apsisSid,
          threadTitle: "多步工具调用会话",
          agyAccount: null,
          modelId: "gemini-4-neon",
          inputTokens: 1_000_000,
          cachedTokens: 1_000_000,
          cacheWriteTokens: 0,
          thinkingTokens: 0,
          responseTokens: 100_000,
          outputTokens: 100_000,
          createdAt: nowIso,
        },
        {
          messageId: `agylog:${extSid}:1`,
          agySessionId: extSid,
          threadTitle: "外部 CLI 会话",
          agyAccount: null,
          modelId: "gemini-4-neon",
          inputTokens: 1_000_000,
          cachedTokens: 1_000_000,
          cacheWriteTokens: 0,
          thinkingTokens: 0,
          responseTokens: 100_000,
          outputTokens: 100_000,
          createdAt: nowIso,
        },
      ],
      { filePath: "/tmp/test.db", source: "agy_log", size: 100, mtimeNs: "1" },
    );

    const apsisOnly = db.getUsageAggregation(7, "apsis");
    assert.ok(Math.abs(apsisOnly.totalCostUsd - 9.3) < 1e-3, `expected 9.30, got ${apsisOnly.totalCostUsd}`);
    assert.equal(apsisOnly.threads.length, 1);
    assert.equal(apsisOnly.threads[0]!.id, tAgy.id);

      const allScope = db.getUsageAggregation(7, "all");
      assert.ok(Math.abs(allScope.totalCostUsd - 13.95) < 1e-3, `expected 13.95, got ${allScope.totalCostUsd}`);
      assert.equal(allScope.threads.length, 2);
    } finally {
      db.sqlite.close();
    }
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("extractAgyConversationDbRows 流式扫描并支持 >128KiB 大 blob 按 rowid 单独读取", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-agylog-large-blob-"));
  try {
    const dbPath = path.join(dir, "big.db");
    const db = new DatabaseSync(dbPath);
    db.exec(`
      CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);
      CREATE TABLE steps (idx INTEGER PRIMARY KEY, metadata BLOB);
    `);

    const bigPad = new Uint8Array(140 * 1024).fill(0x41);
    const bigGenBlob = pbFieldBytes(
      1,
      concatBytes(
        pbFieldBytes(99, bigPad),
        pbFieldBytes(4, concatBytes(pbFieldVarint(2, 1200), pbFieldVarint(3, 300))),
        pbFieldString(19, "claude-opus-4-6"),
      ),
    );
    db.prepare("INSERT INTO gen_metadata (idx, data) VALUES (?, ?)").run(0, bigGenBlob);

    const stepMeta = concatBytes(
      pbFieldBytes(7, pbFieldVarint(1, Math.floor(Date.now() / 1000))),
      pbFieldBytes(
        9,
        concatBytes(
          pbFieldString(1, "MODEL_PLACEHOLDER_M999"),
          pbFieldVarint(2, 1200),
          pbFieldVarint(3, 300),
        ),
      ),
      pbFieldBytes(20, concatBytes(pbFieldVarint(2, 1), pbFieldVarint(3, 0))),
    );
    db.prepare("INSERT INTO steps (idx, metadata) VALUES (?, ?)").run(1, stepMeta);
    db.close();

    const rows = extractAgyConversationDbRows(dbPath, "sess-big", null, Date.now());
    assert.ok(rows && rows.length === 1);
    assert.equal(rows[0]!.inputTokens, 1200);
    assert.equal(rows[0]!.outputTokens, 300);
    assert.equal(rows[0]!.modelId, "claude-opus-4-6");
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("readAgySessionWorkspacePaths 解析 trajectory_metadata_blob 中的工作区路径用于 worktree 防串会话", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-agy-ws-"));
  try {
    const sid = "sess-ws-1";
    const profileDir = path.join(dir, "profile");
    const dbDir = path.join(profileDir, "antigravity-acp", "conversations");
    fs.mkdirSync(dbDir, { recursive: true });
    const dbPath = path.join(dbDir, `${sid}.db`);
    const db = new DatabaseSync(dbPath);
    db.exec("CREATE TABLE trajectory_metadata_blob (data BLOB);");
    const enc = new TextEncoder();
    const uriBytes = enc.encode("file:///tmp/repo-main");
    const sidBytes = enc.encode(sid);
    const metaBlob = Uint8Array.from([
      ...pbFieldBytes(1, pbFieldBytes(1, uriBytes)),
      ...pbFieldBytes(6, sidBytes),
    ]);
    db.prepare("INSERT INTO trajectory_metadata_blob (data) VALUES (?)").run(metaBlob);
    db.close();

    const paths = await readAgySessionWorkspacePaths(profileDir, sid);
    assert.deepEqual(paths, ["/tmp/repo-main"]);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("extractAgyConversationDbRows 精确解析 Orchestrator 新模型枚举 ID", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-agy-orch-"));
  try {
    const cases: Array<[number, string]> = [
      [1537, "gemini-pro-orchestrator-neon"],
      [1667, "gemini-pro-orchestrator"],
      [1669, "gemini-4-hydrogen-orchestrator"],
      [1681, "gemini-pro-orchestrator-argon"],
    ];
    const dbPath = path.join(dir, "orch.db");
    const db = new DatabaseSync(dbPath);
    db.exec("CREATE TABLE steps (idx INTEGER PRIMARY KEY, metadata BLOB);");
    const nowSec = Math.floor(Date.now() / 1000);
    cases.forEach(([enumId], i) => {
      const stepMeta = concatBytes(
        pbFieldBytes(7, pbFieldVarint(1, nowSec + i)),
        pbFieldBytes(
          9,
          concatBytes(
            pbFieldVarint(1, enumId),
            pbFieldVarint(2, 100 + i),
            pbFieldVarint(3, 50 + i),
          ),
        ),
        pbFieldBytes(20, concatBytes(pbFieldVarint(2, 1), pbFieldVarint(3, i))),
      );
      db.prepare("INSERT INTO steps (idx, metadata) VALUES (?, ?)").run(i + 1, stepMeta);
    });
    db.close();

    const rows = extractAgyConversationDbRows(dbPath, "sess-orch", null, Date.now());
    assert.ok(rows);
    assert.deepEqual(
      rows.map((r) => r.modelId),
      cases.map(([, expected]) => expected),
    );
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
