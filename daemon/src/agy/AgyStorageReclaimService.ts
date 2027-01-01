import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

import type { KeyCodeDatabase } from "../db.ts";
import { nativeFsStatDir, nativeFsStatSubdirs } from "../native/nativeBridge.ts";
import type { AgyCapabilitiesService } from "./AgyCapabilitiesService.ts";

export type AgyStorageReclaimMode = "compact" | "clean" | "compact_and_clean";

export interface AgyStorageReclaimPolicy {
  readonly enabled: boolean;
  readonly mode: AgyStorageReclaimMode;
  readonly maxAgeDays: number;
  readonly keepRecentCount: number;
  readonly minSizeMb: number;
  readonly intervalHours: number;
  readonly protectPinned: boolean;
  readonly lastRunAt: string | null;
  readonly lastRunStatus: "ok" | "error" | null;
  readonly lastRunSummary: string | null;
  readonly lastFreedBytes: number;
  readonly lastReclaimedCount: number;
}

export interface AgyStorageReclaimCandidate {
  readonly id: string;
  readonly title: string;
  readonly sizeBytes: number;
  readonly updatedAt: string | null;
  readonly isSubagent: boolean;
  readonly action: "clean" | "compact" | "orphan_brain";
}

export interface AgyStorageReclaimRunResult {
  readonly ok: true;
  readonly dryRun: boolean;
  readonly mode: AgyStorageReclaimMode;
  readonly dataDirs: readonly string[];
  readonly matchedMainCount: number;
  readonly matchedSubagentCount: number;
  readonly orphanBrainCount: number;
  readonly estimatedFreedBytes: number;
  readonly freedBytes: number;
  readonly compactOutput: string | null;
  readonly cleanOutput: string | null;
  readonly summary: string;
  readonly sampleItems: readonly AgyStorageReclaimCandidate[];
  readonly policy: AgyStorageReclaimPolicy;
}

export interface ScannedAgyConversationEntry {
  readonly id: string;
  readonly title: string;
  readonly parentId: string | null;
  readonly isSubagent: boolean;
  readonly hasDb: boolean;
  readonly hasBrain: boolean;
  readonly dbBytes: number;
  readonly brainBytes: number;
  readonly totalBytes: number;
  readonly lastActiveMs: number;
  readonly updatedAt: string | null;
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const CLEAN_BATCH_SIZE = 30;
const PRECOMPACT_BACKUP_MAX_AGE_MS = 7 * 86_400_000;
const SCHEDULER_CHECK_MS = 60 * 60_000;
const INITIAL_DELAY_MS = 2 * 60_000;

export const DEFAULT_RECLAIM_POLICY: AgyStorageReclaimPolicy = {
  enabled: false,
  mode: "compact_and_clean",
  maxAgeDays: 14,
  keepRecentCount: 20,
  minSizeMb: 0,
  intervalHours: 24,
  protectPinned: true,
  lastRunAt: null,
  lastRunStatus: null,
  lastRunSummary: null,
  lastFreedBytes: 0,
  lastReclaimedCount: 0,
};

function clampInt(raw: unknown, fallback: number, min: number, max: number): number {
  const n = typeof raw === "number" ? raw : typeof raw === "string" && raw.trim() !== "" ? Number(raw) : NaN;
  if (!Number.isFinite(n)) return fallback;
  return Math.max(min, Math.min(max, Math.round(n)));
}

export function normalizeReclaimMode(raw: unknown, fallback: AgyStorageReclaimMode = "compact_and_clean"): AgyStorageReclaimMode {
  if (raw === "compact" || raw === "clean" || raw === "compact_and_clean") return raw;
  return fallback;
}

export function normalizeReclaimPolicy(
  raw: Partial<Record<keyof AgyStorageReclaimPolicy, unknown>> | null | undefined,
  base: AgyStorageReclaimPolicy = DEFAULT_RECLAIM_POLICY,
): AgyStorageReclaimPolicy {
  if (!raw || typeof raw !== "object") return { ...base };
  return {
    enabled: typeof raw.enabled === "boolean" ? raw.enabled : base.enabled,
    mode: normalizeReclaimMode(raw.mode, base.mode),
    maxAgeDays: clampInt(raw.maxAgeDays, base.maxAgeDays, 1, 365),
    keepRecentCount: clampInt(raw.keepRecentCount, base.keepRecentCount, 5, 200),
    minSizeMb: clampInt(raw.minSizeMb, base.minSizeMb, 0, 2048),
    intervalHours: clampInt(raw.intervalHours, base.intervalHours, 1, 168),
    protectPinned: typeof raw.protectPinned === "boolean" ? raw.protectPinned : base.protectPinned,
    lastRunAt: typeof raw.lastRunAt === "string" && raw.lastRunAt.trim() ? raw.lastRunAt.trim() : base.lastRunAt,
    lastRunStatus: raw.lastRunStatus === "ok" || raw.lastRunStatus === "error" ? raw.lastRunStatus : base.lastRunStatus,
    lastRunSummary:
      typeof raw.lastRunSummary === "string" && raw.lastRunSummary.trim()
        ? raw.lastRunSummary.trim()
        : base.lastRunSummary,
    lastFreedBytes:
      typeof raw.lastFreedBytes === "number" && Number.isFinite(raw.lastFreedBytes) && raw.lastFreedBytes >= 0
        ? Math.round(raw.lastFreedBytes)
        : base.lastFreedBytes,
    lastReclaimedCount:
      typeof raw.lastReclaimedCount === "number" && Number.isFinite(raw.lastReclaimedCount) && raw.lastReclaimedCount >= 0
        ? Math.round(raw.lastReclaimedCount)
        : base.lastReclaimedCount,
  };
}

function safeReadDir(dir: string): fs.Dirent[] {
  try {
    return fs.readdirSync(dir, { withFileTypes: true });
  } catch {
    return [];
  }
}

function dirSizeAndMtime(targetDir: string, depth = 0): { bytes: number; maxMtimeMs: number } {
  if (depth === 0) {
    const nativeStat = nativeFsStatDir(targetDir, 5);
    if (nativeStat) {
      return { bytes: nativeStat.bytes, maxMtimeMs: nativeStat.maxMtimeMs };
    }
  }
  if (depth > 5) return { bytes: 0, maxMtimeMs: 0 };
  let bytes = 0;
  let maxMtimeMs = 0;
  try {
    const st = fs.statSync(targetDir);
    if (Number.isFinite(st.mtimeMs)) maxMtimeMs = Math.max(maxMtimeMs, st.mtimeMs);
  } catch {
    return { bytes: 0, maxMtimeMs: 0 };
  }
  for (const entry of safeReadDir(targetDir)) {
    const full = path.join(targetDir, entry.name);
    if (entry.isSymbolicLink()) continue;
    if (entry.isFile()) {
      try {
        const st = fs.statSync(full);
        bytes += st.size;
        if (Number.isFinite(st.mtimeMs)) maxMtimeMs = Math.max(maxMtimeMs, st.mtimeMs);
      } catch {
        // ignore
      }
    } else if (entry.isDirectory()) {
      const sub = dirSizeAndMtime(full, depth + 1);
      bytes += sub.bytes;
      maxMtimeMs = Math.max(maxMtimeMs, sub.maxMtimeMs);
    }
  }
  return { bytes, maxMtimeMs };
}

function formatBytesHuman(bytes: number): string {
  const safe = Math.max(0, bytes);
  if (safe >= 1024 * 1024 * 1024) return `${(safe / (1024 * 1024 * 1024)).toFixed(2)} GB`;
  if (safe >= 1024 * 1024) return `${(safe / (1024 * 1024)).toFixed(1)} MB`;
  if (safe >= 1024) return `${(safe / 1024).toFixed(0)} KB`;
  return `${safe} B`;
}

const VALID_TIMESTAMP_MIN_MS = Date.parse("2020-01-01T00:00:00Z");

function parseSummaryTimestampMs(raw: string | null | undefined): number {
  if (!raw) return 0;
  const trimmed = raw.trim();
  if (!trimmed) return 0;
  // 兼容 Go/SQLite 格式 "2026-12-09 09:01:54.144974695+00:00"
  const iso = trimmed
    .replace(/^(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2}:\d{2})/, "$1T$2")
    .replace(/(\.\d{3})\d+/, "$1");
  const ms = Date.parse(iso);
  if (!Number.isFinite(ms) || ms < VALID_TIMESTAMP_MIN_MS) return 0;
  return ms;
}

/** 扫描指定 `cliRoot`（如 `antigravity-acp` 或 `antigravity-cli`）下的全部会话与 brain 目录元数据。 */
export function scanAgyConversationEntries(cliRoot: string): ScannedAgyConversationEntry[] {
  if (!cliRoot || !fs.existsSync(cliRoot)) return [];
  const brainDir = path.join(cliRoot, "brain");
  const convDir = path.join(cliRoot, "conversations");
  const dbPath = path.join(cliRoot, "conversation_summaries.db");

  const metaById = new Map<
    string,
    { title: string; parentId: string | null; updatedAt: string | null; updatedMs: number }
  >();
  if (fs.existsSync(dbPath)) {
    let db: DatabaseSync | null = null;
    try {
      db = new DatabaseSync(dbPath, { readOnly: true });
      try {
        db.exec("PRAGMA busy_timeout = 3000;");
      } catch {
        // ignore
      }
      const cols = new Set(
        (db.prepare("PRAGMA table_info(conversation_summaries)").all() as Array<{ name?: string }>).map((c) =>
          typeof c.name === "string" ? c.name.toLowerCase() : "",
        ),
      );
      if (cols.has("conversation_id")) {
        const fields = ["conversation_id"];
        if (cols.has("title")) fields.push("title");
        if (cols.has("agent_name")) fields.push("agent_name");
        if (cols.has("parent_conversation_id")) fields.push("parent_conversation_id");
        if (cols.has("last_modified_time")) fields.push("last_modified_time AS updated_at");
        else if (cols.has("updated_at")) fields.push("updated_at");
        const rows = db.prepare(`SELECT ${fields.join(", ")} FROM conversation_summaries`).all() as Array<{
          conversation_id?: string;
          title?: string;
          agent_name?: string;
          parent_conversation_id?: string;
          updated_at?: string;
        }>;
        for (const r of rows) {
          const id = typeof r.conversation_id === "string" ? r.conversation_id.trim().toLowerCase() : "";
          if (!UUID_RE.test(id)) continue;
          const title =
            (typeof r.title === "string" && r.title.trim()) ||
            (typeof r.agent_name === "string" && r.agent_name.trim()) ||
            `会话 ${id.slice(0, 8)}`;
          const rawParent =
            typeof r.parent_conversation_id === "string" ? r.parent_conversation_id.trim().toLowerCase() : "";
          const parentId = UUID_RE.test(rawParent) ? rawParent : null;
          const rawUpdatedAt = typeof r.updated_at === "string" && r.updated_at.trim() ? r.updated_at.trim() : null;
          const parsedMs = parseSummaryTimestampMs(rawUpdatedAt);
          metaById.set(id, {
            title,
            parentId,
            updatedAt: parsedMs > 0 ? new Date(parsedMs).toISOString() : null,
            updatedMs: parsedMs,
          });
        }
      }
    } catch {
      // ignore read errors on summary db
    } finally {
      db?.close();
    }
  }

  const dbStatsById = new Map<string, { bytes: number; mtimeMs: number }>();
  for (const entry of safeReadDir(convDir)) {
    if (!entry.isFile()) continue;
    const m = /^([0-9a-f-]{36})\.db(-wal|-shm)?$/i.exec(entry.name);
    if (!m?.[1]) continue;
    const id = m[1].toLowerCase();
    const suffix = (m[2] ?? "").toLowerCase();
    try {
      const st = fs.statSync(path.join(convDir, entry.name));
      const prev = dbStatsById.get(id) ?? { bytes: 0, mtimeMs: 0 };
      // 忽略 SQLite 只读打开产生的 .db-shm 与 0 字节空 .db-wal 的 mtime，避免把旧会话误判为刚活跃
      const countsForMtime = suffix === "" || (suffix === "-wal" && st.size > 0);
      dbStatsById.set(id, {
        bytes: prev.bytes + st.size,
        mtimeMs: countsForMtime
          ? Math.max(prev.mtimeMs, Number.isFinite(st.mtimeMs) ? st.mtimeMs : 0)
          : prev.mtimeMs,
      });
    } catch {
      // ignore
    }
  }

  const brainStatsById = new Map<string, { bytes: number; mtimeMs: number }>();
  const nativeBrainStats = nativeFsStatSubdirs(brainDir, 5);
  if (nativeBrainStats) {
    for (const item of nativeBrainStats) {
      const id = item.name.toLowerCase();
      if (!UUID_RE.test(id)) continue;
      brainStatsById.set(id, { bytes: item.bytes, mtimeMs: item.maxMtimeMs });
    }
  } else {
    for (const entry of safeReadDir(brainDir)) {
      if (!entry.isDirectory() || entry.isSymbolicLink()) continue;
      const id = entry.name.toLowerCase();
      if (!UUID_RE.test(id)) continue;
      const info = dirSizeAndMtime(path.join(brainDir, entry.name));
      brainStatsById.set(id, { bytes: info.bytes, mtimeMs: info.maxMtimeMs });
    }
  }

  const allIds = new Set<string>([...dbStatsById.keys(), ...brainStatsById.keys()]);
  const out: ScannedAgyConversationEntry[] = [];
  for (const id of allIds) {
    const dbStat = dbStatsById.get(id);
    const brainStat = brainStatsById.get(id);
    const meta = metaById.get(id);
    const dbBytes = dbStat?.bytes ?? 0;
    const brainBytes = brainStat?.bytes ?? 0;
    // 有 .db 时以 conversation_summaries.db 更新时间与 .db mtime 为准（与官方 agy conversations clean 一致，
    // 避免 brain/ 迁移复制产生的新 mtime 掩盖旧会话真实年龄）；仅孤立 brain 目录回落到目录 mtime。
    const lastActiveMs =
      dbStat !== undefined
        ? Math.max(meta?.updatedMs ?? 0, dbStat.mtimeMs)
        : Math.max(meta?.updatedMs ?? 0, brainStat?.mtimeMs ?? 0);
    out.push({
      id,
      title: meta?.title ?? `会话 ${id.slice(0, 8)}`,
      parentId: meta?.parentId ?? null,
      isSubagent: Boolean(meta?.parentId),
      hasDb: dbStat !== undefined,
      hasBrain: brainStat !== undefined,
      dbBytes,
      brainBytes,
      totalBytes: dbBytes + brainBytes,
      lastActiveMs,
      updatedAt: meta?.updatedAt ?? (lastActiveMs > 0 ? new Date(lastActiveMs).toISOString() : null),
    });
  }
  return out;
}

export interface ReclaimSelectionResult {
  readonly cleanMainIds: readonly string[];
  readonly cleanSubagentIds: readonly string[];
  readonly orphanBrainIds: readonly string[];
  readonly estimatedFreedBytes: number;
  readonly candidates: readonly AgyStorageReclaimCandidate[];
}

/**
 * 纯函数：按回收策略筛选安全可回收的旧会话（含其子代理）与孤立 `brain/` 目录。
 * 严格保护：
 * 1. `protectedIds` 中全部会话及其子代理（正在运行 / 等待审批 / 已置顶）；
 * 2. 最近 `keepRecentCount` 个活跃主会话及其子代理；
 * 3. `lastActiveMs` 未超过 `maxAgeDays` 的会话。
 */
export function selectReclaimCandidates(opts: {
  readonly entries: readonly ScannedAgyConversationEntry[];
  readonly policy: Pick<AgyStorageReclaimPolicy, "maxAgeDays" | "keepRecentCount" | "minSizeMb">;
  readonly protectedIds: ReadonlySet<string>;
  readonly nowMs: number;
}): ReclaimSelectionResult {
  const maxAgeMs = Math.max(1, opts.policy.maxAgeDays) * 86_400_000;
  const minSizeBytes = Math.max(0, opts.policy.minSizeMb) * 1024 * 1024;
  const keepRecent = Math.max(0, opts.policy.keepRecentCount);

  const byId = new Map<string, ScannedAgyConversationEntry>();
  const childrenByParent = new Map<string, ScannedAgyConversationEntry[]>();
  for (const e of opts.entries) {
    byId.set(e.id, e);
    if (e.parentId) {
      const list = childrenByParent.get(e.parentId) ?? [];
      list.push(e);
      childrenByParent.set(e.parentId, list);
    }
  }

  // 递归展开受保护集合（含所有子代理）
  const protectedSet = new Set<string>();
  const protectTree = (id: string): void => {
    const clean = id.toLowerCase();
    if (protectedSet.has(clean)) return;
    protectedSet.add(clean);
    for (const child of childrenByParent.get(clean) ?? []) {
      protectTree(child.id);
    }
  };
  for (const pid of opts.protectedIds) protectTree(pid);

  // 所有含 .db 的主会话按最近活跃降序排序，保护最近 keepRecent 个
  const mainWithDb = opts.entries
    .filter((e) => e.hasDb && !e.isSubagent)
    .sort((a, b) => b.lastActiveMs - a.lastActiveMs);
  for (const recent of mainWithDb.slice(0, keepRecent)) {
    protectTree(recent.id);
  }

  const cleanMainIds: string[] = [];
  const cleanSubagentIds: string[] = [];
  const orphanBrainIds: string[] = [];
  const candidates: AgyStorageReclaimCandidate[] = [];
  let estimatedFreedBytes = 0;

  for (const main of mainWithDb) {
    if (protectedSet.has(main.id)) continue;
    const children = childrenByParent.get(main.id) ?? [];
    const groupLastActiveMs = children.reduce((acc, c) => Math.max(acc, c.lastActiveMs), main.lastActiveMs);
    if (groupLastActiveMs <= 0 || opts.nowMs - groupLastActiveMs < maxAgeMs) continue;
    const groupTotalBytes = main.totalBytes + children.reduce((sum, c) => sum + c.totalBytes, 0);
    if (minSizeBytes > 0 && groupTotalBytes < minSizeBytes) continue;

    cleanMainIds.push(main.id);
    estimatedFreedBytes += main.totalBytes;
    candidates.push({
      id: main.id,
      title: main.title,
      sizeBytes: groupTotalBytes,
      updatedAt: main.updatedAt,
      isSubagent: false,
      action: "clean",
    });
    for (const child of children) {
      if (protectedSet.has(child.id)) continue;
      cleanSubagentIds.push(child.id);
      estimatedFreedBytes += child.totalBytes;
    }
  }

  // 孤立子代理（父会话 .db 已不存在）
  const selectedIds = new Set<string>([...cleanMainIds, ...cleanSubagentIds]);
  for (const e of opts.entries) {
    if (!e.hasDb || !e.isSubagent || protectedSet.has(e.id) || selectedIds.has(e.id)) continue;
    const parentHasDb = e.parentId ? Boolean(byId.get(e.parentId)?.hasDb) : false;
    if (parentHasDb) continue;
    if (e.lastActiveMs <= 0 || opts.nowMs - e.lastActiveMs < maxAgeMs) continue;
    if (minSizeBytes > 0 && e.totalBytes < minSizeBytes) continue;
    cleanSubagentIds.push(e.id);
    selectedIds.add(e.id);
    estimatedFreedBytes += e.totalBytes;
    candidates.push({
      id: e.id,
      title: e.title,
      sizeBytes: e.totalBytes,
      updatedAt: e.updatedAt,
      isSubagent: true,
      action: "clean",
    });
  }

  // 孤立 brain/<uuid> 目录（无对应 .db、未受保护且超过 min(maxAgeDays, 7) 天）
  const orphanMaxAgeMs = Math.min(maxAgeMs, 7 * 86_400_000);
  for (const e of opts.entries) {
    if (e.hasDb || !e.hasBrain || protectedSet.has(e.id)) continue;
    if (e.lastActiveMs > 0 && opts.nowMs - e.lastActiveMs < orphanMaxAgeMs) continue;
    orphanBrainIds.push(e.id);
    estimatedFreedBytes += e.brainBytes;
    candidates.push({
      id: e.id,
      title: `${e.title} (孤立缓存)`,
      sizeBytes: e.brainBytes,
      updatedAt: e.updatedAt,
      isSubagent: e.isSubagent,
      action: "orphan_brain",
    });
  }

  candidates.sort((a, b) => b.sizeBytes - a.sizeBytes);
  return {
    cleanMainIds,
    cleanSubagentIds,
    orphanBrainIds,
    estimatedFreedBytes,
    candidates,
  };
}

function safeRemoveBrainDir(cliRoot: string, id: string): number {
  if (!UUID_RE.test(id)) return 0;
  const brainBase = path.resolve(cliRoot, "brain");
  const target = path.resolve(brainBase, id.toLowerCase());
  if (path.dirname(target) !== brainBase) return 0;
  if (!fs.existsSync(target)) return 0;
  try {
    if (fs.lstatSync(target).isSymbolicLink()) return 0;
    const { bytes } = dirSizeAndMtime(target);
    fs.rmSync(target, { recursive: true, force: true });
    return bytes;
  } catch {
    return 0;
  }
}

function pruneOldPrecompactBackups(cliRoot: string, nowMs: number): number {
  const backupDir = path.join(cliRoot, "conversations_precompact");
  if (!fs.existsSync(backupDir)) return 0;
  let freed = 0;
  for (const entry of safeReadDir(backupDir)) {
    const full = path.join(backupDir, entry.name);
    if (entry.isSymbolicLink()) continue;
    try {
      const st = fs.statSync(full);
      if (nowMs - st.mtimeMs < PRECOMPACT_BACKUP_MAX_AGE_MS) continue;
      if (entry.isDirectory()) {
        freed += dirSizeAndMtime(full).bytes;
        fs.rmSync(full, { recursive: true, force: true });
      } else if (entry.isFile()) {
        freed += st.size;
        fs.rmSync(full, { force: true });
      }
    } catch {
      // ignore
    }
  }
  return freed;
}

function measureStorageRootsBytes(roots: readonly string[]): number {
  let total = 0;
  for (const root of roots) {
    total += dirSizeAndMtime(path.join(root, "brain")).bytes;
    total += dirSizeAndMtime(path.join(root, "conversations")).bytes;
    total += dirSizeAndMtime(path.join(root, "conversations_precompact")).bytes;
  }
  return total;
}

export interface AgyStorageReclaimServiceOptions {
  readonly dataDir: string;
  readonly db: KeyCodeDatabase;
  readonly capabilities: AgyCapabilitiesService;
  readonly resolveTargetRoots: () => readonly { readonly cliRoot: string; readonly profileDir: string | null; readonly homePath: string }[];
  readonly nowImpl?: () => number;
}

export class AgyStorageReclaimService {
  private readonly policyFile: string;
  private readonly db: KeyCodeDatabase;
  private readonly capabilities: AgyCapabilitiesService;
  private readonly resolveTargetRoots: AgyStorageReclaimServiceOptions["resolveTargetRoots"];
  private readonly nowImpl: () => number;
  private policy: AgyStorageReclaimPolicy | null = null;
  private running = false;
  private initialTimer: ReturnType<typeof setTimeout> | null = null;
  private periodicTimer: ReturnType<typeof setInterval> | null = null;

  constructor(opts: AgyStorageReclaimServiceOptions) {
    this.policyFile = path.join(opts.dataDir, "agy-storage-reclaim.json");
    this.db = opts.db;
    this.capabilities = opts.capabilities;
    this.resolveTargetRoots = opts.resolveTargetRoots;
    this.nowImpl = opts.nowImpl ?? (() => Date.now());
  }

  getPolicy(): AgyStorageReclaimPolicy {
    if (this.policy) return this.policy;
    try {
      const raw = JSON.parse(fs.readFileSync(this.policyFile, "utf8")) as Record<string, unknown>;
      this.policy = normalizeReclaimPolicy(raw);
    } catch {
      this.policy = { ...DEFAULT_RECLAIM_POLICY };
    }
    return this.policy;
  }

  updatePolicy(patch: Partial<Record<keyof AgyStorageReclaimPolicy, unknown>>): AgyStorageReclaimPolicy {
    const next = normalizeReclaimPolicy(patch, this.getPolicy());
    this.persistPolicy(next);
    return next;
  }

  start(): void {
    this.stop();
    this.initialTimer = setTimeout(() => {
      this.initialTimer = null;
      void this.tickIfDue();
    }, INITIAL_DELAY_MS);
    this.initialTimer.unref?.();

    this.periodicTimer = setInterval(() => {
      void this.tickIfDue();
    }, SCHEDULER_CHECK_MS);
    this.periodicTimer.unref?.();
  }

  stop(): void {
    if (this.initialTimer) {
      clearTimeout(this.initialTimer);
      this.initialTimer = null;
    }
    if (this.periodicTimer) {
      clearInterval(this.periodicTimer);
      this.periodicTimer = null;
    }
  }

  async tickIfDue(): Promise<AgyStorageReclaimRunResult | null> {
    const policy = this.getPolicy();
    if (!policy.enabled || this.running) return null;
    const now = this.nowImpl();
    const lastMs = policy.lastRunAt ? Date.parse(policy.lastRunAt) : NaN;
    const dueMs = policy.intervalHours * 60 * 60_000;
    if (Number.isFinite(lastMs) && now - lastMs < dueMs) return null;
    try {
      const res = await this.run({ dryRun: false });
      if (res.freedBytes > 0 || res.matchedMainCount > 0 || res.orphanBrainCount > 0) {
        console.log(`[AgyStorageReclaim] 自动回收完成 · ${res.summary}`);
      }
      return res;
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      this.persistPolicy({
        ...this.getPolicy(),
        lastRunAt: new Date(this.nowImpl()).toISOString(),
        lastRunStatus: "error",
        lastRunSummary: `自动回收失败：${msg.slice(0, 140)}`,
      });
      return null;
    }
  }

  private collectProtectedIds(protectPinned: boolean): Set<string> {
    const protectedIds = new Set<string>();
    try {
      const activeThreads = this.db.listThreadSummaries(false);
      const archivedThreads = this.db.listThreadSummaries(true);
      for (const t of [...activeThreads, ...archivedThreads]) {
        const sid = t.agySessionId?.trim().toLowerCase();
        if (!sid || !UUID_RE.test(sid)) continue;
        const isBusy = t.status === "running" || t.status === "waiting";
        const isPinned = Boolean(t.pinnedAt);
        if (isBusy || (protectPinned && isPinned)) {
          protectedIds.add(sid);
        }
      }
    } catch {
      // ignore db read errors
    }
    return protectedIds;
  }

  async run(opts?: {
    readonly dryRun?: boolean;
    readonly policyOverride?: Partial<Record<keyof AgyStorageReclaimPolicy, unknown>>;
  }): Promise<AgyStorageReclaimRunResult> {
    if (this.running) {
      throw new Error("当前已有旧会话回收任务正在执行，请稍后再试");
    }
    this.running = true;
    try {
      const basePolicy = this.getPolicy();
      const effectivePolicy = opts?.policyOverride
        ? normalizeReclaimPolicy(opts.policyOverride, basePolicy)
        : basePolicy;
      const dryRun = opts?.dryRun === true;
      const nowMs = this.nowImpl();
      const protectedIds = this.collectProtectedIds(effectivePolicy.protectPinned);

      const seenRoots = new Set<string>();
      const targets = this.resolveTargetRoots().filter((t) => {
        const abs = path.resolve(t.cliRoot);
        if (seenRoots.has(abs) || !fs.existsSync(abs)) return false;
        seenRoots.add(abs);
        return true;
      });
      const rootPaths = targets.map((t) => t.cliRoot);
      const beforeBytes = measureStorageRootsBytes(rootPaths);

      let matchedMainCount = 0;
      let matchedSubagentCount = 0;
      let orphanBrainCount = 0;
      let estimatedFreedBytes = 0;
      const allCandidates: AgyStorageReclaimCandidate[] = [];
      const compactOutputs: string[] = [];
      const cleanOutputs: string[] = [];

      const shouldCompact = effectivePolicy.mode === "compact" || effectivePolicy.mode === "compact_and_clean";
      const shouldClean = effectivePolicy.mode === "clean" || effectivePolicy.mode === "compact_and_clean";

      for (const target of targets) {
        // 1. 深度回收超期旧会话与孤立 brain 目录
        if (shouldClean) {
          const entries = scanAgyConversationEntries(target.cliRoot);
          const selection = selectReclaimCandidates({
            entries,
            policy: effectivePolicy,
            protectedIds,
            nowMs,
          });
          matchedMainCount += selection.cleanMainIds.length;
          matchedSubagentCount += selection.cleanSubagentIds.length;
          orphanBrainCount += selection.orphanBrainIds.length;
          estimatedFreedBytes += selection.estimatedFreedBytes;
          allCandidates.push(...selection.candidates);

          if (!dryRun) {
            const idsToClean = [...selection.cleanMainIds, ...selection.cleanSubagentIds];
            for (let i = 0; i < idsToClean.length; i += CLEAN_BATCH_SIZE) {
              const batch = idsToClean.slice(i, i + CLEAN_BATCH_SIZE);
              try {
                const cleanRes = await this.capabilities.cleanConversations({
                  homePath: target.homePath,
                  profileDir: target.profileDir,
                  sessionIds: batch,
                  dryRun: false,
                });
                if (cleanRes.output) cleanOutputs.push(cleanRes.output);
              } catch (err) {
                cleanOutputs.push(err instanceof Error ? err.message : String(err));
              }
              // 同步清理已删除会话遗留的 brain/<uuid> 大体积缓存目录
              for (const id of batch) {
                const dbStillExists = fs.existsSync(path.join(target.cliRoot, "conversations", `${id}.db`));
                if (!dbStillExists) {
                  safeRemoveBrainDir(target.cliRoot, id);
                }
              }
            }
            for (const orphanId of selection.orphanBrainIds) {
              safeRemoveBrainDir(target.cliRoot, orphanId);
            }
          }
        }

        // 2. 压缩闲置大体积会话（并回收超 7 天的 pre-compact 备份）
        if (shouldCompact) {
          try {
            const cmpRes = await this.capabilities.compactConversations({
              homePath: target.homePath,
              profileDir: target.profileDir,
              dryRun,
            });
            if (cmpRes.output) compactOutputs.push(cmpRes.output);
          } catch (err) {
            compactOutputs.push(err instanceof Error ? err.message : String(err));
          }
          if (!dryRun) {
            pruneOldPrecompactBackups(target.cliRoot, nowMs);
          }
        }
      }

      const afterBytes = dryRun ? beforeBytes : measureStorageRootsBytes(rootPaths);
      const freedBytes = dryRun ? 0 : Math.max(0, beforeBytes - afterBytes);
      const totalMatched = matchedMainCount + matchedSubagentCount + orphanBrainCount;

      allCandidates.sort((a, b) => b.sizeBytes - a.sizeBytes);

      const summary = dryRun
        ? buildDryRunSummary({
            mode: effectivePolicy.mode,
            matchedMainCount,
            matchedSubagentCount,
            orphanBrainCount,
            estimatedFreedBytes,
            compactOutputs,
          })
        : buildExecutedSummary({
            mode: effectivePolicy.mode,
            matchedMainCount,
            matchedSubagentCount,
            orphanBrainCount,
            freedBytes,
          });

      let latestPolicy = this.getPolicy();
      if (!dryRun) {
        latestPolicy = {
          ...latestPolicy,
          lastRunAt: new Date(nowMs).toISOString(),
          lastRunStatus: "ok",
          lastRunSummary: summary,
          lastFreedBytes: freedBytes,
          lastReclaimedCount: totalMatched,
        };
        this.persistPolicy(latestPolicy);
      }

      return {
        ok: true,
        dryRun,
        mode: effectivePolicy.mode,
        dataDirs: rootPaths,
        matchedMainCount,
        matchedSubagentCount,
        orphanBrainCount,
        estimatedFreedBytes,
        freedBytes,
        compactOutput: compactOutputs.length > 0 ? compactOutputs.join("\n").slice(0, 3_000) : null,
        cleanOutput: cleanOutputs.length > 0 ? cleanOutputs.join("\n").slice(0, 3_000) : null,
        summary,
        sampleItems: allCandidates.slice(0, 12),
        policy: latestPolicy,
      };
    } finally {
      this.running = false;
    }
  }

  private persistPolicy(next: AgyStorageReclaimPolicy): void {
    this.policy = next;
    try {
      fs.mkdirSync(path.dirname(this.policyFile), { recursive: true });
      const tmp = `${this.policyFile}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.policyFile);
    } catch {
      // ignore disk write error
    }
  }
}

function buildDryRunSummary(opts: {
  readonly mode: AgyStorageReclaimMode;
  readonly matchedMainCount: number;
  readonly matchedSubagentCount: number;
  readonly orphanBrainCount: number;
  readonly estimatedFreedBytes: number;
  readonly compactOutputs: readonly string[];
}): string {
  const parts: string[] = [];
  if (opts.mode !== "compact") {
    if (opts.matchedMainCount > 0 || opts.matchedSubagentCount > 0 || opts.orphanBrainCount > 0) {
      const segs = [
        opts.matchedMainCount > 0 ? `${opts.matchedMainCount} 个旧主会话` : null,
        opts.matchedSubagentCount > 0 ? `${opts.matchedSubagentCount} 个子代理` : null,
        opts.orphanBrainCount > 0 ? `${opts.orphanBrainCount} 个孤立缓存` : null,
      ].filter(Boolean);
      parts.push(`预计清理 ${segs.join(" + ")}，约释放 ${formatBytesHuman(opts.estimatedFreedBytes)}`);
    } else {
      parts.push("当前无超过保留策略的旧会话需要删除");
    }
  }
  if (opts.mode !== "clean") {
    const compactText = opts.compactOutputs.join("\n");
    const m = /Matched\s+(\d+)\s+conversation\(s\)\s+to\s+compact\s*\(([^)]+)\)/i.exec(compactText);
    if (m) {
      const sizeStr = (m[2] ?? "").replace(/\s+on\s+disk$/i, "").trim();
      parts.push(`可压缩 ${m[1]} 个闲置会话（占 ${sizeStr}）`);
    } else if (opts.mode === "compact") {
      parts.push("当前无需要压缩的闲置会话");
    }
  }
  return parts.join("；") || "当前无需要回收的旧会话";
}

function buildExecutedSummary(opts: {
  readonly mode: AgyStorageReclaimMode;
  readonly matchedMainCount: number;
  readonly matchedSubagentCount: number;
  readonly orphanBrainCount: number;
  readonly freedBytes: number;
}): string {
  const cleaned = opts.matchedMainCount + opts.matchedSubagentCount + opts.orphanBrainCount;
  if (cleaned === 0 && opts.freedBytes === 0) {
    return opts.mode === "compact" ? "已检查闲置会话，无需压缩" : "已检查旧会话，暂无超期内容需回收";
  }
  const segs: string[] = [];
  if (opts.matchedMainCount > 0) segs.push(`清理 ${opts.matchedMainCount} 个旧会话`);
  if (opts.matchedSubagentCount > 0) segs.push(`${opts.matchedSubagentCount} 个子代理`);
  if (opts.orphanBrainCount > 0) segs.push(`${opts.orphanBrainCount} 个孤立缓存`);
  if (opts.mode !== "clean" && segs.length === 0) segs.push("完成闲置会话压缩");
  return `${segs.join("、")}，实释放 ${formatBytesHuman(opts.freedBytes)}`;
}
