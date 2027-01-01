import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase, decodeCompressedText, encodeCompressedText } from "./db.ts";

test("encodeCompressedText / decodeCompressedText compresses large repetitive payloads and preserves small text", () => {
  const small = JSON.stringify([{ toolCallId: "tc1", toolName: "read", status: "completed" }]);
  const encSmall = encodeCompressedText(small);
  assert.equal(typeof encSmall, "string");
  assert.equal(decodeCompressedText(encSmall), small);

  const large = JSON.stringify(
    Array.from({ length: 40 }, (_, i) => ({
      toolCallId: `tc-${i}`,
      toolName: "read_file",
      argsSummary: "src/daemon/index.ts",
      argsJson: "{}",
      resultText: "export const exampleLine = 'repeated payload for zstd compression test';\n".repeat(12),
      status: "completed",
      durationMs: 12,
    })),
  );
  const encLarge = encodeCompressedText(large);
  assert.ok(encLarge instanceof Uint8Array);
  assert.ok(encLarge.byteLength < Buffer.byteLength(large, "utf8") * 0.25);
  assert.equal(decodeCompressedText(encLarge), large);
});

test("KeyCodeDatabase transparently compresses tool_calls_json + artifacts, caches statements, searches blobs, and compacts legacy rows", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-db-opt-"));
  const dbPath = path.join(dir, "test.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  try {
    const thread = db.createThread({
      projectId: null,
      title: "DB 优化测试",
      cwd: dir,
      engine: "agy",
      channelId: "agy-hub",
    });
    db.updateThread(thread.id, { agySessionId: "cascade-opt-001" });

    assert.deepEqual(db.findThreadsByAgySessionId("cascade-opt-001"), [
      { id: thread.id, channelId: "agy-hub" },
    ]);

    const bigOutput = "line of verbose command output for compression verification\n".repeat(120);
    db.appendMessage({
      id: "m-big",
      threadId: thread.id,
      role: "assistant",
      text: "已完成构建",
      thinking: null,
      toolCalls: [
        {
          toolCallId: "tc-big",
          toolName: "run_command",
          argsSummary: "codeAction",
          argsJson: "{}",
          status: "completed",
          resultText: bigOutput,
          durationMs: 42,
        },
      ],
      attachments: [],
      usage: null,
      createdAt: "2027-01-01T10:00:00.000Z",
    });

    // Verify stored as compact BLOB in SQLite while decoding identically
    const rawType = db.sqlite
      .prepare("SELECT typeof(tool_calls_json) AS ty, LENGTH(tool_calls_json) AS sz FROM messages WHERE id = ?")
      .get("m-big") as { ty: string; sz: number };
    assert.equal(rawType.ty, "blob");
    assert.ok(rawType.sz < 512, `expected compressed blob < 512 bytes, got ${rawType.sz}`);

    const loaded = db.getMessageById(thread.id, "m-big");
    assert.ok(loaded);
    assert.equal(loaded.toolCalls.length, 1);
    assert.equal(loaded.toolCalls[0]?.resultText, bigOutput);
    assert.equal(db.threadHasCodeActionToolCall(thread.id), true);

    // Clone into forked thread preserves compressed payload and decodes cleanly
    const forkThread = db.createThread({ projectId: null, title: "分叉测试", cwd: dir });
    const cloned = db.cloneMessagesIntoThread(thread.id, forkThread.id);
    assert.equal(cloned.length, 1);
    assert.equal(cloned[0]?.toolCalls[0]?.resultText, bigOutput);

    // Large artifact content stored compressed & remains searchable via searchGlobalHistory
    const htmlBody = `<html><body><h1>独一无二的压缩检索锚点_ZSTD_TOKEN</h1>${"<p>重复正文段落用于压缩测试。</p>".repeat(120)}</body></html>`;
    const art = db.createArtifact({
      title: "压测报告",
      kind: "html",
      content: htmlBody,
      threadId: thread.id,
      note: "v1",
    });
    const artType = db.sqlite
      .prepare("SELECT typeof(content) AS ty FROM artifact_versions WHERE artifact_id = ? AND version = 1")
      .get(art.id) as { ty: string };
    assert.equal(artType.ty, "blob");
    assert.equal(db.getArtifact(art.id)?.content, htmlBody);

    const searchRes = db.searchGlobalHistory("ZSTD_TOKEN", 10);
    assert.ok(
      searchRes.hits.some((h) => h.kind === "artifact" && h.artifactId === art.id),
      "compressed artifact content should still match searchGlobalHistory",
    );

    // Legacy uncompressed plain-text rows get compacted in-place by compactStorage()
    const legacyJson = JSON.stringify([
      {
        toolCallId: "tc-old",
        toolName: "grep",
        argsSummary: "foo",
        argsJson: "{}",
        status: "completed",
        resultText: "legacy uncompressed text ".repeat(150),
        durationMs: 10,
      },
    ]);
    db.sqlite
      .prepare(
        `INSERT INTO messages (id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at)
         VALUES (?, ?, 'assistant', 'legacy', NULL, ?, '[]', NULL, '2027-01-01T09:00:00.000Z')`,
      )
      .run("m-legacy", thread.id, legacyJson);

    assert.ok(db.getPreparedStatementCacheSize() > 5);

    const stats = db.compactStorage({ vacuum: true });
    assert.equal(stats.compressedMessages, 1);
    assert.ok(stats.savedBytes > 2000);
    assert.equal(stats.vacuumed, true);
    assert.equal(db.getMessageById(thread.id, "m-legacy")?.toolCalls[0]?.toolCallId, "tc-old");
    assert.equal(db.getPreparedStatementCacheSize(), 1);
  } finally {
    db.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
