import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { KeyCodeDatabase } from "./db.ts";
import { DoctorService } from "./doctor/DoctorService.ts";
import { createApiRouter, type AppContext } from "./routes.ts";
import { SseHub } from "./sse.ts";
import { WsHub } from "./ws.ts";

function sha256(text: string): string {
  return crypto.createHash("sha256").update(text).digest("hex");
}

test("FTS5 v2 migration eliminates legacy duplicate/orphan rows and enforces zero drift across upserts and cascade deletes", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave3-fts-"));
  const dbPath = path.join(dir, "legacy.sqlite");
  try {
    // 1. Initialize schema cleanly, then downgrade messages_fts to legacy v1 with duplicate + orphan rows
    const seed = new KeyCodeDatabase(dbPath);
    seed.createThread({ id: "t-live", projectId: null, title: "Live Thread", cwd: "/tmp" });
    seed.appendMessage({
      id: "m-live",
      threadId: "t-live",
      role: "assistant",
      text: "quantum_live_token ready",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: "2027-01-01T00:00:01Z",
    });
    seed.close();

    const raw = new DatabaseSync(dbPath);
    raw.exec(`
      DROP TRIGGER IF EXISTS trg_messages_fts_ai;
      DROP TRIGGER IF EXISTS trg_messages_fts_ad;
      DROP TRIGGER IF EXISTS trg_messages_fts_au;
      DROP TABLE IF EXISTS messages_fts;
      DELETE FROM meta WHERE key = 'fts5_messages_ext_v2';
      CREATE VIRTUAL TABLE messages_fts USING fts5(
        message_id UNINDEXED,
        thread_id UNINDEXED,
        role UNINDEXED,
        text,
        tokenize='unicode61'
      );
      INSERT INTO meta (key, value) VALUES ('fts5_messages_backfilled_v1', '1')
        ON CONFLICT(key) DO UPDATE SET value = '1';
      -- Simulate 3 legacy duplicate rows + 2 orphan rows from deleted threads
      INSERT INTO messages_fts (message_id, thread_id, role, text) VALUES
        ('m-live', 't-live', 'assistant', 'quantum_live_token stale_v1'),
        ('m-live', 't-live', 'assistant', 'quantum_live_token stale_v2'),
        ('m-live', 't-live', 'assistant', 'quantum_live_token ready'),
        ('m-orphan-1', 't-deleted', 'user', 'ghost_orphan_token_one'),
        ('m-orphan-2', 't-deleted', 'assistant', 'ghost_orphan_token_two');
    `);
    raw.close();

    // 2. Reopen with KeyCodeDatabase -> migrates automatically to external-content ext-v2
    const db = new KeyCodeDatabase(dbPath);
    try {
      const stats = db.getStorageStats();
      assert.equal(stats.ftsVersion, "ext-v2");
      assert.equal(stats.ftsHealthy, true);

      // Orphan and stale duplicate tokens must be gone; live token hits exactly once
      assert.equal(db.searchGlobalHistory("ghost_orphan_token_one", 10).hits.length, 0);
      assert.equal(db.searchGlobalHistory("stale_v1", 10).hits.length, 0);
      const liveHits = db.searchGlobalHistory("quantum_live_token", 10).hits;
      assert.equal(liveHits.length, 1);
      assert.equal(liveHits[0]?.id, "msg:m-live");

      // 3. Repeated appendMessage() upserts with same ID must not create duplicate/stale FTS entries
      for (let i = 1; i <= 4; i += 1) {
        db.appendMessage({
          id: "m-live",
          threadId: "t-live",
          role: "assistant",
          text: `updated_iteration_${i}_token`,
          thinking: null,
          toolCalls: [],
          attachments: [],
          usage: null,
          createdAt: "2027-01-01T00:00:02Z",
        });
      }
      assert.equal(db.checkMessagesFtsIntegrity(), true);
      assert.equal(db.searchGlobalHistory("updated_iteration_1_token", 10).hits.length, 0);
      assert.equal(db.searchGlobalHistory("updated_iteration_4_token", 10).hits.length, 1);

      // 4. Raw INSERT OR REPLACE must ALSO keep FTS5 spotless thanks to recursive_triggers=ON
      db.sqlite
        .prepare(
          `INSERT OR REPLACE INTO messages (id, thread_id, role, text, created_at)
           VALUES ('m-live', 't-live', 'assistant', 'raw_replace_final_token', '2027-01-01T00:00:03Z')`,
        )
        .run();
      assert.equal(db.checkMessagesFtsIntegrity(), true);
      assert.equal(db.searchGlobalHistory("updated_iteration_4_token", 10).hits.length, 0);
      assert.equal(db.searchGlobalHistory("raw_replace_final_token", 10).hits.length, 1);

      // 5. deleteThread() cascade must remove child message from FTS5 with zero orphans
      db.deleteThread("t-live");
      assert.equal(db.checkMessagesFtsIntegrity(), true);
      assert.equal(db.searchGlobalHistory("raw_replace_final_token", 10).hits.length, 0);
    } finally {
      db.close();
    }
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("messages.thinking compresses transparently on write, fork-clone, and legacy compaction", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave3-think-"));
  const dbPath = path.join(dir, "think.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  try {
    const t1 = db.createThread({ projectId: null, title: "Thinking Test", cwd: dir });
    const longThinking = "Step-by-step architectural reasoning trace for Wave 3 SQLite compaction.\n".repeat(80);
    db.appendMessage({
      id: "m-think-new",
      threadId: t1.id,
      role: "assistant",
      text: "Done.",
      thinking: longThinking,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: "2027-01-01T01:00:00Z",
    });

    // Stored as compact blob in SQLite and decoded identically
    const rawRow = db.sqlite
      .prepare("SELECT typeof(thinking) AS ty, LENGTH(thinking) AS sz FROM messages WHERE id = ?")
      .get("m-think-new") as { ty: string; sz: number };
    assert.equal(rawRow.ty, "blob");
    assert.ok(rawRow.sz < 512, `expected compressed thinking < 512B, got ${rawRow.sz}`);
    assert.equal(db.getMessageById(t1.id, "m-think-new")?.thinking, longThinking);

    // Forking thread preserves compressed thinking cleanly
    const t2 = db.createThread({ projectId: null, title: "Forked", cwd: dir });
    const cloned = db.cloneMessagesIntoThread(t1.id, t2.id);
    assert.equal(cloned.length, 1);
    assert.equal(cloned[0]?.thinking, longThinking);

    // Legacy uncompressed plain-text thinking row gets compacted in-place
    const legacyThinking = "Legacy plain-text reasoning chain before Wave 3.\n".repeat(90);
    db.sqlite
      .prepare(
        `INSERT INTO messages (id, thread_id, role, text, thinking, created_at)
         VALUES ('m-think-legacy', ?, 'assistant', 'legacy reply', ?, '2027-01-01T00:50:00Z')`,
      )
      .run(t1.id, legacyThinking);
    assert.equal(db.getStorageStats().uncompressedThinkingCount, 1);

    const res = db.compactStorage({ vacuum: false });
    assert.equal(res.compressedThinking, 1);
    assert.ok(res.savedBytes > 2000);
    assert.equal(db.getStorageStats().uncompressedThinkingCount, 0);
    assert.equal(db.getMessageById(t1.id, "m-think-legacy")?.thinking, legacyThinking);
  } finally {
    db.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("compactStorage purges expired soft-deleted artifacts, stale pairing tokens, and old maintenance records", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave3-purge-"));
  const dbPath = path.join(dir, "purge.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  const nowMs = Date.parse("2027-01-15T12:00:00Z");
  try {
    const oldArt = db.createArtifact({
      title: "Old Deleted",
      kind: "html",
      content: "<html><body>" + "old artifact content ".repeat(100) + "</body></html>",
    });
    const recentArt = db.createArtifact({
      title: "Recent Deleted",
      kind: "html",
      content: "<html><body>" + "recent artifact content ".repeat(100) + "</body></html>",
    });
    const liveArt = db.createArtifact({
      title: "Live Artifact",
      kind: "html",
      content: "<html><body>keep me</body></html>",
    });

    db.deleteArtifact(oldArt.id);
    db.deleteArtifact(recentArt.id);
    // Backdate oldArt deletion to 10 days ago, recentArt to 1 day ago
    db.sqlite
      .prepare("UPDATE artifacts SET deleted_at = ? WHERE id = ?")
      .run(new Date(nowMs - 10 * 86_400_000).toISOString(), oldArt.id);
    db.sqlite
      .prepare("UPDATE artifacts SET deleted_at = ? WHERE id = ?")
      .run(new Date(nowMs - 1 * 86_400_000).toISOString(), recentArt.id);

    // Pairing tokens: expired, old-used, and valid-future
    db.sqlite
      .prepare("INSERT INTO pairing_tokens (token_hash, label, expires_at, used_at) VALUES (?, ?, ?, ?)")
      .run("h-expired", "Expired", new Date(nowMs - 3600_000).toISOString(), null);
    db.sqlite
      .prepare("INSERT INTO pairing_tokens (token_hash, label, expires_at, used_at) VALUES (?, ?, ?, ?)")
      .run(
        "h-used",
        "Used",
        new Date(nowMs + 3600_000).toISOString(),
        new Date(nowMs - 2 * 86_400_000).toISOString(),
      );
    db.sqlite
      .prepare("INSERT INTO pairing_tokens (token_hash, label, expires_at, used_at) VALUES (?, ?, ?, ?)")
      .run("h-valid", "Valid", new Date(nowMs + 3600_000).toISOString(), null);

    // Stale pr_viewed_files & hub_ignored_cascades
    db.sqlite
      .prepare("INSERT INTO pr_viewed_files (repo, pr_number, file_path, head_sha, viewed_at) VALUES (?, ?, ?, ?, ?)")
      .run("o/r", 1, "old.ts", "abc", new Date(nowMs - 120 * 86_400_000).toISOString());
    db.sqlite
      .prepare("INSERT INTO pr_viewed_files (repo, pr_number, file_path, head_sha, viewed_at) VALUES (?, ?, ?, ?, ?)")
      .run("o/r", 2, "new.ts", "def", new Date(nowMs - 2 * 86_400_000).toISOString());
    db.sqlite
      .prepare("INSERT INTO hub_ignored_cascades (cascade_id, reason, thread_id, created_at) VALUES (?, ?, ?, ?)")
      .run("cid-old", "deleted", null, new Date(nowMs - 200 * 86_400_000).toISOString());
    db.sqlite
      .prepare("INSERT INTO hub_ignored_cascades (cascade_id, reason, thread_id, created_at) VALUES (?, ?, ?, ?)")
      .run("cid-new", "deleted", null, new Date(nowMs - 5 * 86_400_000).toISOString());

    const preStats = db.getStorageStats(nowMs);
    assert.equal(preStats.softDeletedArtifactCount, 2);
    assert.equal(preStats.stalePairingTokenCount, 2);

    // Retention = 7 days: purges oldArt only, keeps recentArt & liveArt
    const r1 = db.compactStorage({ deletedArtifactRetentionDays: 7, nowMs });
    assert.equal(r1.purgedArtifacts, 1);
    assert.equal(r1.purgedArtifactVersions, 1);
    assert.equal(r1.purgedPairingTokens, 2);
    assert.equal(r1.purgedStaleRecords, 2);

    const remainingTokens = db.sqlite.prepare("SELECT token_hash FROM pairing_tokens").all() as Array<{
      token_hash: string;
    }>;
    assert.deepEqual(
      remainingTokens.map((r) => r.token_hash),
      ["h-valid"],
    );
    assert.equal(db.getArtifact(liveArt.id)?.id, liveArt.id);
    assert.equal(db.getStorageStats(nowMs).softDeletedArtifactCount, 1);

    // Retention = 0 + vacuum: purges recentArt immediately and preserves FTS5 health
    const r2 = db.compactStorage({ deletedArtifactRetentionDays: 0, vacuum: true, nowMs });
    assert.equal(r2.purgedArtifacts, 1);
    assert.equal(r2.vacuumed, true);
    assert.equal(db.getStorageStats(nowMs).softDeletedArtifactCount, 0);
    assert.equal(db.checkMessagesFtsIntegrity(), true);
  } finally {
    db.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("searchGlobalHistory streams small artifact blobs and skips oversized >512KiB blobs without breaking title hits", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave3-search-"));
  const dbPath = path.join(dir, "search.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  try {
    // Oversized incompressible blob (>512 KiB stored compressed)
    const hugeRandom = crypto.randomBytes(600 * 1024).toString("base64");
    const hugeArt = db.createArtifact({
      title: "Giant Gallery TitleAnchor99",
      kind: "html",
      content: `<html><body>HUGE_BODY_NEEDLE_SKIP ${hugeRandom}</body></html>`,
    });
    // Force compressed-blob representation > 512 KiB to verify LENGTH(v.content) <= 524288 guard
    const fakeGiantBlob = Buffer.concat([Buffer.from("APS1\x02"), crypto.randomBytes(560 * 1024)]);
    db.sqlite
      .prepare("UPDATE artifact_versions SET content = ? WHERE artifact_id = ? AND version = 1")
      .run(fakeGiantBlob, hugeArt.id);

    // Small compressed artifact still searchable by body
    const smallArt = db.createArtifact({
      title: "Compact Report",
      kind: "html",
      content: `<html><body>SMALL_BLOB_NEEDLE_HIT ${"<p>repeated</p>".repeat(120)}</body></html>`,
    });

    const titleHit = db.searchGlobalHistory("TitleAnchor99", 10);
    assert.ok(titleHit.hits.some((h) => h.artifactId === hugeArt.id));

    const smallBodyHit = db.searchGlobalHistory("SMALL_BLOB_NEEDLE_HIT", 10);
    assert.ok(smallBodyHit.hits.some((h) => h.artifactId === smallArt.id));

    // Must not throw or decompress corrupt/giant >512KiB blob during body scan
    const giantBodyHit = db.searchGlobalHistory("HUGE_BODY_NEEDLE_SKIP", 10);
    assert.equal(
      giantBodyHit.hits.some((h) => h.artifactId === hugeArt.id),
      false,
    );
  } finally {
    db.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("Database maintenance HTTP endpoints and DoctorService report storage health accurately", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wave3-api-"));
  const dbPath = path.join(tmpDir, "daemon.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  const token = "tok-wave3-admin";
  db.registerDevice("dev-1", "Admin", sha256(token));

  const doctor = new DoctorService({
    config: {
      port: 3888,
      host: "127.0.0.1",
      dataDir: tmpDir,
      dbPath,
      uploadsDir: path.join(tmpDir, "uploads"),
      defaultCwd: tmpDir,
    } as never,
    db,
  });

  const app = createApiRouter({
    environmentId: "env-wave3",
    config: {
      port: 3888,
      host: "127.0.0.1",
      dataDir: tmpDir,
      dbPath,
      uploadsDir: path.join(tmpDir, "uploads"),
      defaultCwd: tmpDir,
    },
    db,
    doctor,
    engines: {} as AppContext["engines"],
    wsHub: new WsHub(),
    sseHub: new SseHub(),
  } as unknown as AppContext);

  try {
    // Unauthenticated access rejected
    const unauth = await app.request("/api/system/database/stats");
    assert.equal(unauth.status, 401);

    // Seed a soft-deleted artifact and expired pairing token
    const art = db.createArtifact({
      title: "To Purge",
      kind: "html",
      content: "<div>" + "a".repeat(3000) + "</div>",
    });
    db.deleteArtifact(art.id);
    db.sqlite
      .prepare("INSERT INTO pairing_tokens (token_hash, label, expires_at) VALUES (?, ?, ?)")
      .run("expired-tok", "Old", "2020-01-01T00:00:00Z");

    const statsRes = await app.request("/api/system/database/stats", {
      headers: { Authorization: `Bearer ${token}` },
    });
    assert.equal(statsRes.status, 200);
    const statsJson = (await statsRes.json()) as {
      dbFileBytes: number;
      stats: { ftsHealthy: boolean; ftsVersion: string; softDeletedArtifactCount: number; stalePairingTokenCount: number };
    };
    assert.ok(statsJson.dbFileBytes > 0);
    assert.equal(statsJson.stats.ftsHealthy, true);
    assert.equal(statsJson.stats.ftsVersion, "ext-v2");
    assert.equal(statsJson.stats.softDeletedArtifactCount, 1);
    assert.equal(statsJson.stats.stalePairingTokenCount, 1);

    const compactRes = await app.request("/api/system/database/compact", {
      method: "POST",
      headers: {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ deletedArtifactRetentionDays: 0, vacuum: true }),
    });
    assert.equal(compactRes.status, 200);
    const compactJson = (await compactRes.json()) as {
      ok: boolean;
      result: { purgedArtifacts: number; purgedPairingTokens: number; vacuumed: boolean };
      stats: { softDeletedArtifactCount: number; stalePairingTokenCount: number; ftsHealthy: boolean };
    };
    assert.equal(compactJson.ok, true);
    assert.equal(compactJson.result.purgedArtifacts, 1);
    assert.equal(compactJson.result.purgedPairingTokens, 1);
    assert.equal(compactJson.result.vacuumed, true);
    assert.equal(compactJson.stats.softDeletedArtifactCount, 0);
    assert.equal(compactJson.stats.stalePairingTokenCount, 0);
    assert.equal(compactJson.stats.ftsHealthy, true);

    const doctorReport = await doctor.runReport();
    const sqliteItem = doctorReport.checks.find((c) => c.id === "runtime_sqlite");
    assert.ok(sqliteItem);
    assert.equal(sqliteItem.status, "ok");
    assert.match(sqliteItem.detail ?? "", /FTS5 ext-v2\(正常\)/);
  } finally {
    db.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
