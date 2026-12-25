import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import {
  DEFAULT_RECLAIM_POLICY,
  normalizeReclaimPolicy,
  scanAgyConversationEntries,
  selectReclaimCandidates,
  type ScannedAgyConversationEntry,
} from "./AgyStorageReclaimService.ts";

function makeEntry(overrides: Partial<ScannedAgyConversationEntry> & { id: string }): ScannedAgyConversationEntry {
  const dbBytes = overrides.dbBytes ?? 10 * 1024 * 1024;
  const brainBytes = overrides.brainBytes ?? 20 * 1024 * 1024;
  return {
    id: overrides.id,
    title: overrides.title ?? `Thread ${overrides.id.slice(0, 6)}`,
    parentId: overrides.parentId ?? null,
    isSubagent: overrides.isSubagent ?? Boolean(overrides.parentId),
    hasDb: overrides.hasDb ?? true,
    hasBrain: overrides.hasBrain ?? true,
    dbBytes,
    brainBytes,
    totalBytes: overrides.totalBytes ?? dbBytes + brainBytes,
    lastActiveMs: overrides.lastActiveMs ?? Date.parse("2026-12-01T00:00:00Z"),
    updatedAt: overrides.updatedAt ?? "2026-12-01T00:00:00Z",
  };
}

test("normalizeReclaimPolicy clamps invalid values to safe bounds", () => {
  const policy = normalizeReclaimPolicy({
    enabled: true,
    mode: "invalid" as unknown as "clean",
    maxAgeDays: -5,
    keepRecentCount: 1,
    minSizeMb: 99999,
    intervalHours: 0,
    protectPinned: false,
  });
  assert.equal(policy.enabled, true);
  assert.equal(policy.mode, DEFAULT_RECLAIM_POLICY.mode);
  assert.equal(policy.maxAgeDays, 1);
  assert.equal(policy.keepRecentCount, 5);
  assert.equal(policy.minSizeMb, 2048);
  assert.equal(policy.intervalHours, 1);
  assert.equal(policy.protectPinned, false);
});

test("selectReclaimCandidates protects running/pinned, recent N, fresh sessions, and picks old sessions + subagents + orphan brains", () => {
  const nowMs = Date.parse("2026-12-26T00:00:00Z");
  const day = 86_400_000;

  const entries: ScannedAgyConversationEntry[] = [
    // Recent #1 (protected by keepRecentCount=2)
    makeEntry({ id: "00000000-0000-0000-0000-000000000001", lastActiveMs: nowMs - 2 * day }),
    // Recent #2 (protected by keepRecentCount=2, even if 20 days old!)
    makeEntry({ id: "00000000-0000-0000-0000-000000000002", lastActiveMs: nowMs - 20 * day }),
    // Pinned old session (protected via protectedIds + its child subagent)
    makeEntry({ id: "00000000-0000-0000-0000-000000000003", lastActiveMs: nowMs - 30 * day }),
    makeEntry({
      id: "00000000-0000-0000-0000-00000000003a",
      parentId: "00000000-0000-0000-0000-000000000003",
      lastActiveMs: nowMs - 30 * day,
    }),
    // Eligible old main session + child subagent (30d old, not in top 2, not protected)
    makeEntry({
      id: "00000000-0000-0000-0000-000000000004",
      lastActiveMs: nowMs - 25 * day,
      dbBytes: 15 * 1024 * 1024,
      brainBytes: 35 * 1024 * 1024,
    }),
    makeEntry({
      id: "00000000-0000-0000-0000-00000000004a",
      parentId: "00000000-0000-0000-0000-000000000004",
      lastActiveMs: nowMs - 25 * day,
      dbBytes: 2 * 1024 * 1024,
      brainBytes: 3 * 1024 * 1024,
    }),
    // Orphan brain dir (no .db, 10d old)
    makeEntry({
      id: "00000000-0000-0000-0000-000000000005",
      hasDb: false,
      hasBrain: true,
      dbBytes: 0,
      brainBytes: 12 * 1024 * 1024,
      totalBytes: 12 * 1024 * 1024,
      lastActiveMs: nowMs - 10 * day,
    }),
  ];

  const sel = selectReclaimCandidates({
    entries,
    policy: { maxAgeDays: 14, keepRecentCount: 2, minSizeMb: 0 },
    protectedIds: new Set(["00000000-0000-0000-0000-000000000003"]),
    nowMs,
  });

  assert.deepEqual(sel.cleanMainIds, ["00000000-0000-0000-0000-000000000004"]);
  assert.deepEqual(sel.cleanSubagentIds, ["00000000-0000-0000-0000-00000000004a"]);
  assert.deepEqual(sel.orphanBrainIds, ["00000000-0000-0000-0000-000000000005"]);
  assert.equal(sel.estimatedFreedBytes, (15 + 35 + 2 + 3 + 12) * 1024 * 1024);
});

test("scanAgyConversationEntries detects both db and orphan brain directories on disk", () => {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "kc-reclaim-scan-"));
  try {
    const convDir = path.join(tmpRoot, "conversations");
    const brainDir = path.join(tmpRoot, "brain");
    fs.mkdirSync(convDir, { recursive: true });
    fs.mkdirSync(brainDir, { recursive: true });

    const id1 = "11111111-1111-1111-1111-111111111111";
    const id2 = "22222222-2222-2222-2222-222222222222";
    const oldDbPath = path.join(convDir, `${id1}.db`);
    fs.writeFileSync(oldDbPath, Buffer.alloc(4096));
    const oldTime = new Date("2026-12-01T00:00:00Z");
    fs.utimesSync(oldDbPath, oldTime, oldTime);
    // Fresh .db-shm and 0-byte .db-wal created by read-only SQLite access must NOT inflate lastActiveMs
    fs.writeFileSync(path.join(convDir, `${id1}.db-shm`), Buffer.alloc(1024));
    fs.writeFileSync(path.join(convDir, `${id1}.db-wal`), Buffer.alloc(0));
    // Even if brain/ has a freshly-copied file, lastActiveMs should track the .db mtime
    fs.mkdirSync(path.join(brainDir, id1), { recursive: true });
    fs.writeFileSync(path.join(brainDir, id1, "step.json"), Buffer.alloc(2048));
    fs.mkdirSync(path.join(brainDir, id2), { recursive: true });
    fs.writeFileSync(path.join(brainDir, id2, "orphan.bin"), Buffer.alloc(8192));

    const scanned = scanAgyConversationEntries(tmpRoot);
    const e1 = scanned.find((e) => e.id === id1);
    const e2 = scanned.find((e) => e.id === id2);
    assert.ok(e1);
    assert.equal(e1.hasDb, true);
    assert.equal(e1.hasBrain, true);
    assert.equal(e1.dbBytes, 5120);
    assert.equal(e1.brainBytes, 2048);
    assert.equal(e1.lastActiveMs, oldTime.getTime());

    assert.ok(e2);
    assert.equal(e2.hasDb, false);
    assert.equal(e2.hasBrain, true);
    assert.equal(e2.brainBytes, 8192);
  } finally {
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  }
});
