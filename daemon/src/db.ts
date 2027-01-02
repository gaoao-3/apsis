import crypto from "node:crypto";
import { DatabaseSync, type StatementSync } from "node:sqlite";
import zlib from "node:zlib";
import type {
  ArtifactDetail,
  ArtifactKind,
  ArtifactSummary,
  ArtifactVersionMeta,
  AttachmentRef,
  ChannelConfig,
  ChannelDriverId,
  ChannelCapabilities,
  ChannelRecord,
  ChannelProbeResult,
  ContextStats,
  PendingUiAutoReview,
  PendingUiFormField,
  PendingUiRequest,
  ProjectRecord,
  QueuedMessageRecord,
  ThinkingLevel,
  ThreadAutoResumeState,
  ThreadEngine,
  ThreadMessage,
  ThreadStatus,
  ThreadSummary,
  TodoItem,
  ToolCallRecord,
  TurnCheckpointKind,
  TurnCheckpointRecord,
} from "./types.ts";
import { computeMessageCostBreakdown, resolveModelPricing } from "./modelPricing.ts";
import { resolveEffectiveContextWindow } from "./modelWindow.ts";
import { buildUsageLimitAutoResume, detectUsageLimitFromError } from "./threads/threadAutomation.ts";

export type UsageScope = "all" | "apsis";

export interface AgyLogLedgerRowInput {
  readonly messageId: string;
  readonly agySessionId: string;
  readonly threadTitle: string;
  readonly agyAccount: string | null;
  readonly modelId: string | null;
  readonly inputTokens: number;
  readonly cachedTokens: number;
  readonly cacheWriteTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly outputTokens: number;
  readonly createdAt: string;
}

export interface ExternalUsageLedgerRowInput {
  readonly messageId: string;
  readonly source: "claude_cli" | "codex_cli";
  readonly engine: "claude" | "codex";
  readonly provider: string;
  readonly externalSessionId: string;
  readonly threadTitle: string;
  readonly modelId: string | null;
  readonly inputTokens: number;
  readonly cachedTokens: number;
  readonly cacheWriteTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly outputTokens: number;
  readonly createdAt: string;
}

export interface ScheduledTaskRecord {
  readonly id: string;
  readonly name: string;
  readonly projectId: string | null;
  readonly cwd: string;
  readonly cronExpr: string;
  readonly actionType: "shell" | "prompt";
  readonly payload: string;
  readonly enabled: boolean;
  readonly notifyMode: "always" | "on_error" | "never";
  readonly threadId: string | null;
  readonly lastRunAt: string | null;
  readonly lastStatus: "idle" | "running" | "success" | "failed";
  readonly lastSummary: string | null;
  readonly nextRunAt: string | null;
  readonly createdAt: string;
  readonly updatedAt: string;
}

export interface ScheduledTaskRunRecord {
  readonly id: string;
  readonly taskId: string;
  readonly status: "running" | "success" | "failed";
  readonly exitCode: number | null;
  readonly output: string;
  readonly startedAt: string;
  readonly finishedAt: string | null;
  readonly durationMs: number | null;
}

export interface UsageScanCursor {
  readonly filePath: string;
  readonly source: string;
  readonly size: number;
  readonly mtimeNs: string;
  readonly syncedAt: string;
}

export interface DeviceRecord {
  readonly id: string;
  readonly label: string;
  readonly createdAt: string;
  readonly lastSeenAt: string;
}

export const EMPTY_CONTEXT_STATS: ContextStats = {
  contextTokens: 0,
  contextWindow: 128_000,
  contextPercent: 0,
  turnInputTokens: 0,
  turnCachedTokens: 0,
  turnCacheHitRate: 0,
  totalInputTokens: 0,
  totalCachedTokens: 0,
  totalOutputTokens: 0,
  cumulativeCacheHitRate: 0,
  totalCostUsd: 0,
};

const COMPRESSED_BLOB_MAGIC = Buffer.from([0x41, 0x50, 0x53, 0x31]); // "APS1"
const CODEC_ZSTD = 0x01;
const CODEC_GZIP = 0x02;
const COMPRESS_MIN_BYTES = 1024;
const COMPRESS_MAX_RATIO = 0.85;
const HAS_NATIVE_ZSTD =
  typeof zlib.zstdCompressSync === "function" && typeof zlib.zstdDecompressSync === "function";

type StoredTextColumn = string | Uint8Array;

/**
 * 透明压缩大于 1KB 且压缩收益 ≥ 15% 的长文本（tool_calls_json / artifact_versions.content）。
 * 利用 SQLite 动态类型直接存为紧凑二进制 BLOB（零 Base64 膨胀），小文本与不可压缩数据保持明文 TEXT。
 */
export function encodeCompressedText(raw: string): StoredTextColumn {
  const rawBytes = Buffer.byteLength(raw, "utf8");
  if (rawBytes < COMPRESS_MIN_BYTES) return raw;
  const input = Buffer.from(raw, "utf8");
  const codec = HAS_NATIVE_ZSTD ? CODEC_ZSTD : CODEC_GZIP;
  const body = codec === CODEC_ZSTD ? zlib.zstdCompressSync(input) : zlib.gzipSync(input, { level: 6 });
  if (body.byteLength + 5 >= rawBytes * COMPRESS_MAX_RATIO) {
    return raw;
  }
  const framed = Buffer.allocUnsafe(5 + body.byteLength);
  COMPRESSED_BLOB_MAGIC.copy(framed, 0);
  framed[4] = codec;
  body.copy(framed, 5);
  return framed;
}

/** 透明解压 SQLite 中存为 TEXT 或 APS1 BLOB 的文本列，兼容历史明文数据。 */
export function decodeCompressedText(raw: StoredTextColumn | null | undefined): string {
  if (raw === null || raw === undefined) return "";
  if (typeof raw === "string") return raw;
  if (
    raw.byteLength >= 6 &&
    raw[0] === 0x41 &&
    raw[1] === 0x50 &&
    raw[2] === 0x53 &&
    raw[3] === 0x31
  ) {
    const codec = raw[4];
    const payload = raw.subarray(5);
    if (codec === CODEC_ZSTD && HAS_NATIVE_ZSTD) {
      return zlib.zstdDecompressSync(payload).toString("utf8");
    }
    if (codec === CODEC_GZIP) {
      return zlib.gunzipSync(payload).toString("utf8");
    }
  }
  return Buffer.from(raw.buffer, raw.byteOffset, raw.byteLength).toString("utf8");
}

export interface StorageCompactionResult {
  readonly compressedMessages: number;
  readonly compressedThinking: number;
  readonly compressedArtifacts: number;
  readonly purgedArtifacts: number;
  readonly purgedArtifactVersions: number;
  readonly purgedPairingTokens: number;
  readonly purgedStaleRecords: number;
  readonly ftsRebuilt: boolean;
  readonly savedBytes: number;
  readonly pageCountBefore: number;
  readonly pageCountAfter: number;
  readonly freelistBefore: number;
  readonly freelistAfter: number;
  readonly vacuumed: boolean;
}

export interface DatabaseStorageStats {
  readonly pageCount: number;
  readonly pageSize: number;
  readonly freelistCount: number;
  readonly dbLogicalBytes: number;
  readonly messageCount: number;
  readonly uncompressedToolCallCount: number;
  readonly uncompressedThinkingCount: number;
  readonly uncompressedArtifactVersionCount: number;
  readonly artifactCount: number;
  readonly softDeletedArtifactCount: number;
  readonly softDeletedArtifactVersionCount: number;
  readonly softDeletedArtifactBytes: number;
  readonly stalePairingTokenCount: number;
  readonly deviceCount: number;
  readonly ftsHealthy: boolean;
  readonly ftsVersion: string;
}

type MessageRow = {
  readonly id: string;
  readonly thread_id: string;
  readonly role: "user" | "assistant" | "system";
  readonly text: string;
  readonly thinking: StoredTextColumn | null;
  readonly tool_calls_json: StoredTextColumn;
  readonly attachments_json: string;
  readonly usage_json: string | null;
  readonly created_at: string;
  readonly acp_message_id?: string | null;
};

function mapMessageRow(r: MessageRow): ThreadMessage {
  return {
    id: r.id,
    threadId: r.thread_id,
    role: r.role,
    text: r.text,
    thinking: r.thinking === null ? null : decodeCompressedText(r.thinking),
    toolCalls: JSON.parse(decodeCompressedText(r.tool_calls_json)) as ToolCallRecord[],
    attachments: JSON.parse(r.attachments_json) as AttachmentRef[],
    usage: r.usage_json ? (JSON.parse(r.usage_json) as ThreadMessage["usage"]) : null,
    createdAt: r.created_at,
    ...(r.acp_message_id ? { acpMessageId: r.acp_message_id } : {}),
  };
}

interface ChannelRow {
  readonly id: string;
  readonly driver: string;
  readonly name: string;
  readonly description: string;
  readonly enabled: number;
  readonly is_default: number;
  readonly is_builtin: number;
  readonly sort_order: number;
  readonly config_json: string;
  readonly capabilities_json: string;
  readonly last_probe_json: string | null;
  readonly created_at: string;
  readonly updated_at: string;
}

function parseJsonSafe<T>(raw: string | null, fallback: T): T {
  if (!raw) return fallback;
  try {
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function normalizeDriverId(raw: string | null | undefined): ChannelDriverId {
  switch (raw) {
    case "agy":
    case "claude":
    case "codex":
      return raw;
    default:
      return "pi";
  }
}

function mapChannelRow(row: ChannelRow): ChannelRecord {
  const driver = normalizeDriverId(row.driver);
  return {
    id: row.id,
    driver,
    name: row.name,
    description: row.description,
    enabled: row.enabled === 1,
    isDefault: row.is_default === 1,
    isBuiltin: row.is_builtin === 1,
    sortOrder: row.sort_order,
    config: parseJsonSafe<ChannelConfig>(row.config_json, {}),
    capabilities: parseJsonSafe<ChannelCapabilities>(row.capabilities_json, {
      streaming: true,
      steering: driver === "pi" || driver === "agy",
      compact: driver === "pi" || driver === "agy",
      multiAccount: false,
      apiProviders: driver === "pi",
      modes: driver === "agy" || driver === "claude" || driver === "codex",
      permissions: driver === "agy" || driver === "claude" || driver === "codex",
    }),
    lastProbe: parseJsonSafe<ChannelProbeResult | null>(row.last_probe_json, null),
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

interface ThreadRow {
  id: string;
  project_id: string | null;
  project_name: string | null;
  title: string;
  cwd: string;
  worktree_path: string | null;
  branch: string | null;
  status: string;
  is_compacting: number;
  pi_session_file: string | null;
  provider: string | null;
  model_id: string | null;
  thinking_level: string;
  engine: string | null;
  channel_id: string | null;
  agy_session_id: string | null;
  harness_session_id: string | null;
  agy_account: string | null;
  agy_mode: string | null;
  agy_permission: string | null;
  context_seed: string | null;
  pi_provider: string | null;
  pi_model_id: string | null;
  last_error: string | null;
  latest_assistant_preview: string | null;
  pinned_at: string | null;
  archived_at: string | null;
  snoozed_until: string | null;
  auto_resume_json: string | null;
  running_started_at: string | null;
  parent_thread_id: string | null;
  forked_from_message_id: string | null;
  created_at: string;
  updated_at: string;
  context_json: string | null;
  todos_json?: string | null;
}

export class KeyCodeDatabase {
  readonly sqlite: DatabaseSync;
  private readonly stmtCache = new Map<string, StatementSync>();

  constructor(dbPath: string) {
    this.sqlite = new DatabaseSync(dbPath);
    this.sqlite.exec("PRAGMA journal_mode = WAL;");
    this.sqlite.exec("PRAGMA synchronous = NORMAL;");
    this.sqlite.exec("PRAGMA foreign_keys = ON;");
    this.sqlite.exec("PRAGMA recursive_triggers = ON;");
    this.sqlite.exec("PRAGMA busy_timeout = 5000;");
    this.sqlite.exec("PRAGMA temp_store = MEMORY;");
    this.sqlite.exec("PRAGMA cache_size = -16384;");
    this.sqlite.exec("PRAGMA wal_autocheckpoint = 1000;");
    this.sqlite.exec("PRAGMA auto_vacuum = INCREMENTAL;");
    this.migrate();
  }

  /** 缓存高频静态 SQL 预编译语句，避免每次读写重复编译与 GC 抖动。 */
  private stmt(sql: string): StatementSync {
    let cached = this.stmtCache.get(sql);
    if (!cached) {
      if (this.stmtCache.size >= 256) {
        this.stmtCache.clear();
      }
      cached = this.sqlite.prepare(sql);
      this.stmtCache.set(sql, cached);
    }
    return cached;
  }

  getPreparedStatementCacheSize(): number {
    return this.stmtCache.size;
  }

  close(): void {
    this.stmtCache.clear();
    this.sqlite.close();
  }

  private migrate(): void {
    this.sqlite.exec(`
      CREATE TABLE IF NOT EXISTS meta (
        key TEXT PRIMARY KEY,
        value TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS pairing_tokens (
        token_hash TEXT PRIMARY KEY,
        label TEXT NOT NULL,
        expires_at TEXT NOT NULL,
        used_at TEXT
      );

      CREATE TABLE IF NOT EXISTS devices (
        id TEXT PRIMARY KEY,
        label TEXT NOT NULL,
        token_hash TEXT NOT NULL UNIQUE,
        push_token TEXT,
        created_at TEXT NOT NULL,
        last_seen_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS projects (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        root_path TEXT NOT NULL UNIQUE,
        default_provider TEXT,
        default_model_id TEXT,
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS pr_viewed_files (
        repo TEXT NOT NULL,
        pr_number INTEGER NOT NULL,
        file_path TEXT NOT NULL,
        head_sha TEXT NOT NULL,
        viewed_at TEXT NOT NULL,
        PRIMARY KEY (repo, pr_number, file_path)
      );

      CREATE TABLE IF NOT EXISTS threads (
        id TEXT PRIMARY KEY,
        project_id TEXT REFERENCES projects(id) ON DELETE SET NULL,
        title TEXT NOT NULL,
        cwd TEXT NOT NULL,
        worktree_path TEXT,
        branch TEXT,
        status TEXT NOT NULL DEFAULT 'idle',
        is_compacting INTEGER NOT NULL DEFAULT 0,
        pi_session_file TEXT,
        provider TEXT,
        model_id TEXT,
        thinking_level TEXT NOT NULL DEFAULT 'medium',
        engine TEXT NOT NULL DEFAULT 'pi',
        channel_id TEXT,
        agy_session_id TEXT,
        agy_account TEXT,
        agy_mode TEXT,
        agy_permission TEXT,
        context_seed TEXT,
        title_locked INTEGER NOT NULL DEFAULT 0,
        pi_provider TEXT,
        pi_model_id TEXT,
        last_error TEXT,
        latest_assistant_preview TEXT,
        pinned_at TEXT,
        archived_at TEXT,
        snoozed_until TEXT,
        auto_resume_json TEXT,
        running_started_at TEXT,
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS messages (
        id TEXT PRIMARY KEY,
        thread_id TEXT NOT NULL REFERENCES threads(id) ON DELETE CASCADE,
        role TEXT NOT NULL,
        text TEXT NOT NULL,
        thinking TEXT,
        tool_calls_json TEXT NOT NULL DEFAULT '[]',
        attachments_json TEXT NOT NULL DEFAULT '[]',
        usage_json TEXT,
        acp_message_id TEXT,
        created_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_messages_thread ON messages(thread_id, created_at);

      CREATE TABLE IF NOT EXISTS thread_todos (
        thread_id TEXT PRIMARY KEY REFERENCES threads(id) ON DELETE CASCADE,
        todos_json TEXT NOT NULL DEFAULT '[]',
        updated_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS thread_context_stats (
        thread_id TEXT PRIMARY KEY REFERENCES threads(id) ON DELETE CASCADE,
        context_json TEXT NOT NULL,
        updated_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS usage_ledger (
        message_id TEXT PRIMARY KEY,
        source TEXT NOT NULL DEFAULT 'apsis',
        agy_session_id TEXT,
        thread_id TEXT NOT NULL,
        thread_title TEXT NOT NULL DEFAULT '',
        project_id TEXT,
        provider TEXT,
        engine TEXT NOT NULL DEFAULT 'pi',
        model_id TEXT,
        agy_account TEXT,
        input_tokens INTEGER NOT NULL DEFAULT 0,
        cached_tokens INTEGER NOT NULL DEFAULT 0,
        cache_write_tokens INTEGER NOT NULL DEFAULT 0,
        thinking_tokens INTEGER NOT NULL DEFAULT 0,
        response_tokens INTEGER NOT NULL DEFAULT 0,
        output_tokens INTEGER NOT NULL DEFAULT 0,
        reported_cost_usd REAL NOT NULL DEFAULT 0,
        effective_cost_usd REAL NOT NULL DEFAULT 0,
        api_paid_cost_usd REAL NOT NULL DEFAULT 0,
        subscription_cost_usd REAL NOT NULL DEFAULT 0,
        input_cost_usd REAL NOT NULL DEFAULT 0,
        cache_read_cost_usd REAL NOT NULL DEFAULT 0,
        cache_write_cost_usd REAL NOT NULL DEFAULT 0,
        output_cost_usd REAL NOT NULL DEFAULT 0,
        cache_saved_usd REAL NOT NULL DEFAULT 0,
        input_per_million REAL NOT NULL DEFAULT 0,
        cache_read_per_million REAL NOT NULL DEFAULT 0,
        cache_write_per_million REAL NOT NULL DEFAULT 0,
        output_per_million REAL NOT NULL DEFAULT 0,
        pricing_known INTEGER NOT NULL DEFAULT 0,
        is_subscription INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_usage_ledger_created ON usage_ledger(created_at);
      CREATE INDEX IF NOT EXISTS idx_usage_ledger_thread ON usage_ledger(thread_id, created_at);

      CREATE TABLE IF NOT EXISTS usage_scan_cursors (
        file_path TEXT PRIMARY KEY,
        source TEXT NOT NULL,
        size INTEGER NOT NULL DEFAULT 0,
        mtime_ns TEXT NOT NULL DEFAULT '0',
        synced_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_usage_scan_cursors_source ON usage_scan_cursors(source);

      CREATE TABLE IF NOT EXISTS pending_requests (
        id TEXT PRIMARY KEY,
        thread_id TEXT NOT NULL REFERENCES threads(id) ON DELETE CASCADE,
        method TEXT NOT NULL,
        title TEXT NOT NULL,
        message TEXT,
        options_json TEXT NOT NULL DEFAULT '[]',
        placeholder TEXT,
        prefill TEXT,
        created_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_pending_requests_thread
        ON pending_requests(thread_id, created_at ASC);

      CREATE TABLE IF NOT EXISTS attachments (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        mime_type TEXT NOT NULL,
        size_bytes INTEGER NOT NULL,
        path TEXT NOT NULL,
        created_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS channels (
        id TEXT PRIMARY KEY,
        driver TEXT NOT NULL,
        name TEXT NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        enabled INTEGER NOT NULL DEFAULT 1,
        is_default INTEGER NOT NULL DEFAULT 0,
        is_builtin INTEGER NOT NULL DEFAULT 0,
        sort_order INTEGER NOT NULL DEFAULT 0,
        config_json TEXT NOT NULL DEFAULT '{}',
        capabilities_json TEXT NOT NULL DEFAULT '{}',
        last_probe_json TEXT,
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS artifacts (
        id TEXT PRIMARY KEY,
        title TEXT NOT NULL,
        kind TEXT NOT NULL DEFAULT 'html',
        thread_id TEXT,
        workspace_cwd TEXT,
        current_version INTEGER NOT NULL DEFAULT 1,
        latest_note TEXT,
        size_bytes INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL,
        deleted_at TEXT
      );
      CREATE INDEX IF NOT EXISTS idx_artifacts_workspace ON artifacts(workspace_cwd, updated_at);
      CREATE INDEX IF NOT EXISTS idx_artifacts_thread ON artifacts(thread_id, updated_at);

      CREATE TABLE IF NOT EXISTS artifact_versions (
        artifact_id TEXT NOT NULL REFERENCES artifacts(id) ON DELETE CASCADE,
        version INTEGER NOT NULL,
        content TEXT NOT NULL,
        note TEXT,
        size_bytes INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL,
        PRIMARY KEY (artifact_id, version)
      );

      CREATE TABLE IF NOT EXISTS scheduled_tasks (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        project_id TEXT REFERENCES projects(id) ON DELETE SET NULL,
        cwd TEXT NOT NULL,
        cron_expr TEXT NOT NULL,
        action_type TEXT NOT NULL DEFAULT 'shell',
        payload TEXT NOT NULL,
        enabled INTEGER NOT NULL DEFAULT 1,
        notify_mode TEXT NOT NULL DEFAULT 'on_error',
        thread_id TEXT,
        last_run_at TEXT,
        last_status TEXT NOT NULL DEFAULT 'idle',
        last_summary TEXT,
        next_run_at TEXT,
        created_at TEXT NOT NULL,
        updated_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS scheduled_task_runs (
        id TEXT PRIMARY KEY,
        task_id TEXT NOT NULL REFERENCES scheduled_tasks(id) ON DELETE CASCADE,
        status TEXT NOT NULL DEFAULT 'running',
        exit_code INTEGER,
        output TEXT NOT NULL DEFAULT '',
        started_at TEXT NOT NULL,
        finished_at TEXT,
        duration_ms INTEGER
      );
      CREATE INDEX IF NOT EXISTS idx_scheduled_task_runs_task ON scheduled_task_runs(task_id, started_at DESC);

      CREATE TABLE IF NOT EXISTS turn_checkpoints (
        id TEXT PRIMARY KEY,
        thread_id TEXT NOT NULL REFERENCES threads(id) ON DELETE CASCADE,
        message_id TEXT,
        seq INTEGER NOT NULL,
        label TEXT NOT NULL,
        kind TEXT NOT NULL DEFAULT 'turn',
        tree_sha TEXT NOT NULL,
        base_head TEXT,
        branch TEXT,
        file_count INTEGER NOT NULL DEFAULT 0,
        created_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_turn_checkpoints_thread ON turn_checkpoints(thread_id, seq DESC);

      CREATE TABLE IF NOT EXISTS queued_messages (
        id TEXT PRIMARY KEY,
        thread_id TEXT NOT NULL REFERENCES threads(id) ON DELETE CASCADE,
        text TEXT NOT NULL,
        mode TEXT NOT NULL DEFAULT 'follow_up',
        attachment_ids_json TEXT NOT NULL DEFAULT '[]',
        position INTEGER NOT NULL,
        created_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_queued_messages_thread ON queued_messages(thread_id, position ASC);

      CREATE TABLE IF NOT EXISTS hub_ignored_cascades (
        cascade_id TEXT PRIMARY KEY,
        reason TEXT NOT NULL DEFAULT 'retired',
        thread_id TEXT,
        created_at TEXT NOT NULL
      );

      CREATE TABLE IF NOT EXISTS hub_side_questions (
        side_id TEXT PRIMARY KEY,
        thread_id TEXT NOT NULL REFERENCES threads(id) ON DELETE CASCADE,
        parent_cascade_id TEXT,
        title TEXT NOT NULL,
        created_at TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_hub_side_questions_thread ON hub_side_questions(thread_id, created_at ASC);
    `);

    // 0.9.17：会话可以选引擎（pi / agy）并记录 ACP 会话与所用账号。
    // 老库就地补列；SQL 全部是字面量，不拼接任何外部输入。
    const threadColumns = new Set(
      (this.sqlite.prepare("PRAGMA table_info(threads)").all() as { name: string }[]).map(
        (row) => row.name,
      ),
    );
    if (!threadColumns.has("engine")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN engine TEXT NOT NULL DEFAULT 'pi'");
    }
    if (!threadColumns.has("agy_session_id")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN agy_session_id TEXT");
    }
    if (!threadColumns.has("agy_account")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN agy_account TEXT");
    }
    if (!threadColumns.has("agy_mode")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN agy_mode TEXT");
    }
    if (!threadColumns.has("agy_permission")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN agy_permission TEXT");
    }
    if (!threadColumns.has("context_seed")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN context_seed TEXT");
    }
    // 切换引擎时记住 pi 侧的模型选择，切回来还能接上
    if (!threadColumns.has("pi_provider")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN pi_provider TEXT");
    }
    if (!threadColumns.has("pi_model_id")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN pi_model_id TEXT");
    }

    if (!threadColumns.has("channel_id")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN channel_id TEXT");
    }
    if (!threadColumns.has("harness_session_id")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN harness_session_id TEXT");
    }
    if (!threadColumns.has("title_locked")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN title_locked INTEGER NOT NULL DEFAULT 0");
    }
    if (!threadColumns.has("running_started_at")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN running_started_at TEXT");
    }
    if (!threadColumns.has("snoozed_until")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN snoozed_until TEXT");
    }
    if (!threadColumns.has("auto_resume_json")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN auto_resume_json TEXT");
    }
    if (!threadColumns.has("parent_thread_id")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN parent_thread_id TEXT");
    }
    if (!threadColumns.has("forked_from_message_id")) {
      this.sqlite.exec("ALTER TABLE threads ADD COLUMN forked_from_message_id TEXT");
    }
    this.sqlite.exec("UPDATE threads SET channel_id = engine WHERE channel_id IS NULL");
    this.sqlite.exec("CREATE INDEX IF NOT EXISTS idx_threads_agy_session ON threads(agy_session_id);");

    const pendingColumns = new Set(
      (this.sqlite.prepare("PRAGMA table_info(pending_requests)").all() as Array<{ name: string }>).map(
        (row) => row.name,
      ),
    );
    if (!pendingColumns.has("fields_json")) {
      this.sqlite.exec("ALTER TABLE pending_requests ADD COLUMN fields_json TEXT");
    }
    if (!pendingColumns.has("auto_review_json")) {
      this.sqlite.exec("ALTER TABLE pending_requests ADD COLUMN auto_review_json TEXT");
    }
    this.sqlite.exec(
      "CREATE INDEX IF NOT EXISTS idx_pending_requests_thread ON pending_requests(thread_id, created_at ASC);",
    );

    const deviceColumns = new Set(
      (this.sqlite.prepare("PRAGMA table_info(devices)").all() as { name: string }[]).map(
        (row) => row.name,
      ),
    );
    if (!deviceColumns.has("fcm_token")) {
      this.sqlite.exec("ALTER TABLE devices ADD COLUMN fcm_token TEXT");
    }
    if (!deviceColumns.has("fcm_updated_at")) {
      this.sqlite.exec("ALTER TABLE devices ADD COLUMN fcm_updated_at TEXT");
    }

    const messageColumns = new Set(
      (this.sqlite.prepare("PRAGMA table_info(messages)").all() as Array<{ name: string }>).map(
        (row) => row.name,
      ),
    );
    if (!messageColumns.has("acp_message_id")) {
      this.sqlite.exec("ALTER TABLE messages ADD COLUMN acp_message_id TEXT");
    }

    // 兼容升级已存在但缺少 source / agy_session_id 列的旧 usage_ledger
    const ledgerColumns = new Set(
      (this.sqlite.prepare("PRAGMA table_info(usage_ledger)").all() as { name: string }[]).map(
        (row) => row.name,
      ),
    );
    if (!ledgerColumns.has("source")) {
      this.sqlite.exec("ALTER TABLE usage_ledger ADD COLUMN source TEXT NOT NULL DEFAULT 'apsis'");
    }
    if (!ledgerColumns.has("agy_session_id")) {
      this.sqlite.exec("ALTER TABLE usage_ledger ADD COLUMN agy_session_id TEXT");
    }
    this.sqlite.exec(
      "CREATE INDEX IF NOT EXISTS idx_usage_ledger_source_created ON usage_ledger(source, created_at);",
    );
    this.sqlite.exec(
      "CREATE INDEX IF NOT EXISTS idx_usage_ledger_agy_session ON usage_ledger(agy_session_id);",
    );
    // 为已入账的 Apsis 会话补齐 agy_session_id，便于和 agy 本地日志精确去重
    this.sqlite.exec(
      `UPDATE usage_ledger
       SET agy_session_id = LOWER((SELECT agy_session_id FROM threads WHERE threads.id = usage_ledger.thread_id))
       WHERE source = 'apsis'
         AND (agy_session_id IS NULL OR TRIM(agy_session_id) = '')
         AND EXISTS (
           SELECT 1 FROM threads
           WHERE threads.id = usage_ledger.thread_id
             AND threads.agy_session_id IS NOT NULL
             AND TRIM(threads.agy_session_id) != ''
         )`,
    );

    // 幂等将历史 messages.usage_json 迁移至独立持久化账本 usage_ledger（删会话/清消息不再丢用量）
    this.backfillUsageLedgerFromMessages();

    // P3-4: 全历史消息 FTS5 索引 + 自动触发器 + 一次性存量回填
    this.ensureMessagesFtsIndex();
  }

  private ensureMessagesFtsIndex(): void {
    const migratedV2 = this.sqlite
      .prepare("SELECT value FROM meta WHERE key = 'fts5_messages_ext_v2'")
      .get() as { value: string } | undefined;

    if (!migratedV2) {
      // 一次性幂等升级为外部内容 FTS5（零重复正文存储 + rowid O(log N) 更新/删除），
      // 彻底清除旧版 INSERT OR REPLACE 产生的重复行与孤儿行。
      this.sqlite.exec("BEGIN IMMEDIATE;");
      try {
        this.sqlite.exec(`
          DROP TRIGGER IF EXISTS trg_messages_fts_ai;
          DROP TRIGGER IF EXISTS trg_messages_fts_ad;
          DROP TRIGGER IF EXISTS trg_messages_fts_au;
          DROP TRIGGER IF EXISTS trg_threads_fts_bd;
          DROP TABLE IF EXISTS messages_fts;

          CREATE VIRTUAL TABLE messages_fts USING fts5(
            text,
            content='messages',
            content_rowid='rowid',
            tokenize='unicode61'
          );

          CREATE TRIGGER trg_messages_fts_ai AFTER INSERT ON messages BEGIN
            INSERT INTO messages_fts(rowid, text) VALUES (new.rowid, new.text);
          END;

          CREATE TRIGGER trg_messages_fts_ad AFTER DELETE ON messages BEGIN
            INSERT INTO messages_fts(messages_fts, rowid, text)
            VALUES ('delete', old.rowid, old.text);
          END;

          CREATE TRIGGER trg_messages_fts_au AFTER UPDATE OF text ON messages
          WHEN old.text IS NOT new.text BEGIN
            INSERT INTO messages_fts(messages_fts, rowid, text)
            VALUES ('delete', old.rowid, old.text);
            INSERT INTO messages_fts(rowid, text) VALUES (new.rowid, new.text);
          END;

          INSERT INTO messages_fts(messages_fts) VALUES('rebuild');
        `);
        this.sqlite
          .prepare("INSERT OR REPLACE INTO meta (key, value) VALUES ('fts5_messages_ext_v2', '1')")
          .run();
        this.sqlite
          .prepare("INSERT OR REPLACE INTO meta (key, value) VALUES ('fts5_messages_backfilled_v1', '1')")
          .run();
        this.sqlite.exec("COMMIT;");
      } catch (err) {
        this.sqlite.exec("ROLLBACK;");
        throw err;
      }
      return;
    }

    // 幂等兜底：确保外部内容表与触发器存在
    this.sqlite.exec(`
      CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(
        text,
        content='messages',
        content_rowid='rowid',
        tokenize='unicode61'
      );

      CREATE TRIGGER IF NOT EXISTS trg_messages_fts_ai AFTER INSERT ON messages BEGIN
        INSERT INTO messages_fts(rowid, text) VALUES (new.rowid, new.text);
      END;

      CREATE TRIGGER IF NOT EXISTS trg_messages_fts_ad AFTER DELETE ON messages BEGIN
        INSERT INTO messages_fts(messages_fts, rowid, text)
        VALUES ('delete', old.rowid, old.text);
      END;

      CREATE TRIGGER IF NOT EXISTS trg_messages_fts_au AFTER UPDATE OF text ON messages
      WHEN old.text IS NOT new.text BEGIN
        INSERT INTO messages_fts(messages_fts, rowid, text)
        VALUES ('delete', old.rowid, old.text);
        INSERT INTO messages_fts(rowid, text) VALUES (new.rowid, new.text);
      END;
    `);
  }

  checkMessagesFtsIntegrity(): boolean {
    try {
      this.sqlite.exec("INSERT INTO messages_fts(messages_fts) VALUES('integrity-check');");
      return true;
    } catch {
      return false;
    }
  }

  rebuildMessagesFts(): void {
    this.sqlite.exec("INSERT INTO messages_fts(messages_fts) VALUES('rebuild');");
    this.sqlite.exec("INSERT INTO messages_fts(messages_fts) VALUES('optimize');");
  }

  getMeta(key: string): string | null {
    const row = this.stmt("SELECT value FROM meta WHERE key = ?")
      .get(key) as { value: string } | undefined;
    return row?.value ?? null;
  }

  setMeta(key: string, value: string): void {
    this.stmt("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)")
      .run(key, value);
  }

  getOrCreateEnvironmentId(): string {
    const row = this.stmt("SELECT value FROM meta WHERE key = 'environment_id'")
      .get() as { value: string } | undefined;
    if (row) return row.value;
    const id = crypto.randomUUID();
    this.stmt("INSERT INTO meta (key, value) VALUES ('environment_id', ?)")
      .run(id);
    return id;
  }

  // --- Pairing & Auth ---

  createPairingToken(tokenHash: string, label: string, expiresAt: string): void {
    this.purgeExpiredPairingTokens(1);
    this.stmt("INSERT INTO pairing_tokens (token_hash, label, expires_at) VALUES (?, ?, ?)")
      .run(tokenHash, label, expiresAt);
  }

  purgeExpiredPairingTokens(olderThanDays = 1, nowMs: number = Date.now()): number {
    const nowIso = new Date(nowMs).toISOString();
    const safeDays = Math.max(0, Number.isFinite(olderThanDays) ? olderThanDays : 1);
    if (safeDays === 0) {
      const res = this.stmt(
        "DELETE FROM pairing_tokens WHERE used_at IS NOT NULL OR expires_at <= ?",
      ).run(nowIso);
      return Number(res.changes ?? 0);
    }
    const cutoffIso = new Date(nowMs - safeDays * 86_400_000).toISOString();
    const res = this.stmt(
      "DELETE FROM pairing_tokens WHERE expires_at <= ? OR (used_at IS NOT NULL AND used_at <= ?)",
    ).run(nowIso, cutoffIso);
    return Number(res.changes ?? 0);
  }

  consumePairingToken(tokenHash: string): { label: string } | null {
    const now = new Date().toISOString();
    const row = this.stmt(
        "SELECT label, expires_at, used_at FROM pairing_tokens WHERE token_hash = ?",
      )
      .get(tokenHash) as { label: string; expires_at: string; used_at: string | null } | undefined;
    if (!row || row.used_at !== null || row.expires_at < now) {
      return null;
    }
    this.stmt("UPDATE pairing_tokens SET used_at = ? WHERE token_hash = ?")
      .run(now, tokenHash);
    return { label: row.label };
  }

  registerDevice(id: string, label: string, tokenHash: string): DeviceRecord {
    const now = new Date().toISOString();
    this.stmt(
        "INSERT INTO devices (id, label, token_hash, created_at, last_seen_at) VALUES (?, ?, ?, ?, ?)",
      )
      .run(id, label, tokenHash, now, now);
    return { id, label, createdAt: now, lastSeenAt: now };
  }

  updateDevicePushToken(deviceId: string, fcmToken: string | null): boolean {
    const clean = fcmToken?.trim() || null;
    const now = clean ? new Date().toISOString() : null;
    const res = this.stmt("UPDATE devices SET fcm_token = ?, fcm_updated_at = ? WHERE id = ?")
      .run(clean, now, deviceId);
    return res.changes > 0;
  }

  clearDevicePushTokenByValue(fcmToken: string): number {
    const res = this.stmt("UPDATE devices SET fcm_token = NULL, fcm_updated_at = NULL WHERE fcm_token = ?")
      .run(fcmToken);
    return Number(res.changes ?? 0);
  }

  hasDevicePushToken(deviceId: string): boolean {
    const row = this.stmt("SELECT fcm_token FROM devices WHERE id = ?")
      .get(deviceId) as { fcm_token?: string | null } | undefined;
    return Boolean(row?.fcm_token && row.fcm_token.trim().length > 0);
  }

  listPushTargets(): Array<{ readonly deviceId: string; readonly label: string; readonly fcmToken: string }> {
    const rows = this.stmt("SELECT id, label, fcm_token FROM devices WHERE fcm_token IS NOT NULL AND TRIM(fcm_token) != ''")
      .all() as Array<{ id: string; label: string; fcm_token: string }>;
    return rows.map((r) => ({
      deviceId: r.id,
      label: r.label,
      fcmToken: r.fcm_token,
    }));
  }

  findDeviceByTokenHash(tokenHash: string): DeviceRecord | null {
    const row = this.stmt("SELECT id, label, created_at, last_seen_at FROM devices WHERE token_hash = ?")
      .get(tokenHash) as
      | { id: string; label: string; created_at: string; last_seen_at: string }
      | undefined;
    if (!row) return null;
    const nowMs = Date.now();
    const prevMs = Date.parse(row.last_seen_at);
    // 节流 last_seen_at 写入（每设备每 60s 最多写一次），避免每次只读 GET 请求争抢 SQLite 写锁
    if (!Number.isFinite(prevMs) || nowMs - prevMs >= 60_000) {
      const now = new Date(nowMs).toISOString();
      this.stmt("UPDATE devices SET last_seen_at = ? WHERE id = ?").run(now, row.id);
      return {
        id: row.id,
        label: row.label,
        createdAt: row.created_at,
        lastSeenAt: now,
      };
    }
    return {
      id: row.id,
      label: row.label,
      createdAt: row.created_at,
      lastSeenAt: row.last_seen_at,
    };
  }

  listDevices(): DeviceRecord[] {
    const rows = this.stmt("SELECT id, label, created_at, last_seen_at FROM devices ORDER BY last_seen_at DESC")
      .all() as Array<{ id: string; label: string; created_at: string; last_seen_at: string }>;
    return rows.map((r) => ({
      id: r.id,
      label: r.label,
      createdAt: r.created_at,
      lastSeenAt: r.last_seen_at,
    }));
  }

  deleteDevice(id: string): boolean {
    const res = this.stmt("DELETE FROM devices WHERE id = ?").run(id);
    return Number(res.changes ?? 0) > 0;
  }

  // --- Projects ---

  listProjects(): ProjectRecord[] {
    const rows = this.stmt(
        "SELECT id, name, root_path, default_provider, default_model_id, created_at, updated_at FROM projects ORDER BY updated_at DESC",
      )
      .all() as Array<{
      id: string;
      name: string;
      root_path: string;
      default_provider: string | null;
      default_model_id: string | null;
      created_at: string;
      updated_at: string;
    }>;
    return rows.map((r) => ({
      id: r.id,
      name: r.name,
      rootPath: r.root_path,
      defaultProvider: r.default_provider,
      defaultModelId: r.default_model_id,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    }));
  }

  getProject(id: string): ProjectRecord | null {
    const r = this.stmt(
        "SELECT id, name, root_path, default_provider, default_model_id, created_at, updated_at FROM projects WHERE id = ?",
      )
      .get(id) as
      | {
          id: string;
          name: string;
          root_path: string;
          default_provider: string | null;
          default_model_id: string | null;
          created_at: string;
          updated_at: string;
        }
      | undefined;
    if (!r) return null;
    return {
      id: r.id,
      name: r.name,
      rootPath: r.root_path,
      defaultProvider: r.default_provider,
      defaultModelId: r.default_model_id,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    };
  }

  upsertProject(input: {
    readonly id?: string;
    readonly name: string;
    readonly rootPath: string;
    readonly defaultProvider?: string | null;
    readonly defaultModelId?: string | null;
  }): ProjectRecord {
    const now = new Date().toISOString();
    const existing = this.stmt("SELECT id, created_at FROM projects WHERE root_path = ?")
      .get(input.rootPath) as { id: string; created_at: string } | undefined;
    if (existing) {
      this.stmt(
          "UPDATE projects SET name = ?, default_provider = COALESCE(?, default_provider), default_model_id = COALESCE(?, default_model_id), updated_at = ? WHERE id = ?",
        )
        .run(
          input.name,
          input.defaultProvider ?? null,
          input.defaultModelId ?? null,
          now,
          existing.id,
        );
      return this.getProject(existing.id)!;
    }
    const id = input.id ?? crypto.randomUUID();
    this.stmt(
        "INSERT INTO projects (id, name, root_path, default_provider, default_model_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
      )
      .run(
        id,
        input.name,
        input.rootPath,
        input.defaultProvider ?? null,
        input.defaultModelId ?? null,
        now,
        now,
      );
    return this.getProject(id)!;
  }

  updateProject(
    id: string,
    patch: {
      readonly name?: string;
      readonly defaultProvider?: string | null;
      readonly defaultModelId?: string | null;
    },
  ): ProjectRecord | null {
    const existing = this.getProject(id);
    if (!existing) return null;
    const nextName = patch.name !== undefined ? patch.name.trim() : existing.name;
    if (!nextName) return null;
    const nextProvider = patch.defaultProvider !== undefined ? patch.defaultProvider : existing.defaultProvider;
    const nextModel = patch.defaultModelId !== undefined ? patch.defaultModelId : existing.defaultModelId;
    const now = new Date().toISOString();
    this.stmt(
        "UPDATE projects SET name = ?, default_provider = ?, default_model_id = ?, updated_at = ? WHERE id = ?",
      )
      .run(nextName, nextProvider ?? null, nextModel ?? null, now, id);
    return this.getProject(id);
  }

  deleteProject(id: string): void {
    this.stmt("DELETE FROM projects WHERE id = ?").run(id);
  }

  // --- Threads ---

  createThread(input: {
    readonly id?: string;
    readonly projectId: string | null;
    readonly title: string;
    readonly cwd: string;
    readonly worktreePath?: string | null;
    readonly branch?: string | null;
    readonly provider?: string | null;
    readonly modelId?: string | null;
    readonly thinkingLevel?: ThinkingLevel;
    readonly engine?: ThreadEngine;
    readonly agyAccount?: string | null;
    readonly channelId?: string | null;
    readonly agyMode?: string | null;
    readonly agyPermission?: "follow" | "auto" | "ask" | null;
    readonly parentThreadId?: string | null;
    readonly forkedFromMessageId?: string | null;
  }): ThreadSummary {
    const now = new Date().toISOString();
    const id = input.id ?? crypto.randomUUID();
    this.stmt(
        `INSERT INTO threads (
          id, project_id, title, cwd, worktree_path, branch,
          status, is_compacting, provider, model_id, thinking_level,
          engine, channel_id, agy_account, agy_mode, agy_permission,
          parent_thread_id, forked_from_message_id, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, 'idle', 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        id,
        input.projectId,
        input.title,
        input.cwd,
        input.worktreePath ?? null,
        input.branch ?? null,
        input.provider ?? null,
        input.modelId ?? null,
        input.thinkingLevel ?? "medium",
        input.engine ?? "pi",
        input.channelId ?? input.engine ?? "pi",
        input.agyAccount ?? null,
        input.agyMode ?? null,
        input.agyPermission ?? null,
        input.parentThreadId ?? null,
        input.forkedFromMessageId ?? null,
        now,
        now,
      );
    return this.getThreadSummary(id)!;
  }

  getThreadRaw(id: string): { piSessionFile: string | null } | null {
    const row = this.stmt("SELECT pi_session_file FROM threads WHERE id = ?")
      .get(id) as { pi_session_file: string | null } | undefined;
    return row ? { piSessionFile: row.pi_session_file } : null;
  }

  isThreadTitleLocked(id: string): boolean {
    const row = this.stmt("SELECT title_locked FROM threads WHERE id = ?").get(id) as
      | { title_locked: number | null }
      | undefined;
    return Boolean(row && Number(row.title_locked) === 1);
  }
  updateThread(
    id: string,
    patch: Partial<{
      title: string;
      cwd: string;
      worktreePath: string | null;
      branch: string | null;
      status: ThreadStatus;
      isCompacting: boolean;
      piSessionFile: string | null;
      provider: string | null;
      modelId: string | null;
      thinkingLevel: ThinkingLevel;
      engine: ThreadEngine;
      channelId: string | null;
      agySessionId: string | null;
      harnessSessionId: string | null;
      agyAccount: string | null;
      agyMode: string | null;
      agyPermission: "follow" | "auto" | "ask";
      /** 切换引擎时要交接给新引擎的历史摘要，会话建立时消费一次。 */
      contextSeed: string | null;
      /** 用户手动改名后锁定标题，agy 原生 session_info_update 不再覆盖。 */
      titleLocked: boolean;
      piProvider: string | null;
      piModelId: string | null;
      lastError: string | null;
      latestAssistantPreview: string | null;
      pinnedAt: string | null;
      archivedAt: string | null;
      snoozedUntil: string | null;
      autoResume: ThreadAutoResumeState | null;
      runningStartedAt: string | null;
    }>,
  ): void {
    const sets: string[] = [];
    const values: Array<string | number | null> = [];
    const nowIso = new Date().toISOString();
    const mapField = (col: string, val: string | number | null | undefined) => {
      if (val !== undefined) {
        sets.push(`${col} = ?`);
        values.push(val);
      }
    };
    mapField("title", patch.title);
    mapField("cwd", patch.cwd);
    mapField("worktree_path", patch.worktreePath);
    mapField("branch", patch.branch);
    mapField("status", patch.status);
    if (patch.runningStartedAt !== undefined) {
      mapField("running_started_at", patch.runningStartedAt);
    } else if (patch.status !== undefined) {
      if (patch.status === "running") {
        const cur = this.stmt("SELECT status, running_started_at FROM threads WHERE id = ?")
          .get(id) as { status: string; running_started_at: string | null } | undefined;
        if (!cur || cur.status !== "running" || !cur.running_started_at) {
          mapField("running_started_at", nowIso);
        }
      } else {
        mapField("running_started_at", null);
      }
    }
    if (patch.isCompacting !== undefined) {
      mapField("is_compacting", patch.isCompacting ? 1 : 0);
    }
    mapField("pi_session_file", patch.piSessionFile);
    mapField("provider", patch.provider);
    mapField("model_id", patch.modelId);
    mapField("thinking_level", patch.thinkingLevel);
    mapField("engine", patch.engine);
    mapField("channel_id", patch.channelId);
    mapField("agy_session_id", patch.agySessionId);
    mapField("harness_session_id", patch.harnessSessionId);
    mapField("agy_account", patch.agyAccount);
    mapField("agy_mode", patch.agyMode);
    mapField("agy_permission", patch.agyPermission);
    mapField("context_seed", patch.contextSeed);
    if (patch.titleLocked !== undefined) {
      mapField("title_locked", patch.titleLocked ? 1 : 0);
    }
    mapField("pi_provider", patch.piProvider);
    mapField("pi_model_id", patch.piModelId);
    mapField("last_error", patch.lastError);
    mapField("latest_assistant_preview", patch.latestAssistantPreview);
    mapField("pinned_at", patch.pinnedAt);
    mapField("archived_at", patch.archivedAt);
    if (patch.snoozedUntil !== undefined) {
      mapField("snoozed_until", patch.snoozedUntil);
    } else if (patch.status === "running" || patch.status === "waiting" || patch.archivedAt) {
      // 用户继续发消息、收到待审批/提问、或归档时自动解除稍后提醒
      mapField("snoozed_until", null);
    }
    if (patch.autoResume !== undefined) {
      mapField("auto_resume_json", patch.autoResume ? JSON.stringify(patch.autoResume) : null);
    } else if (
      patch.status === "running" ||
      patch.archivedAt ||
      patch.modelId !== undefined ||
      patch.provider !== undefined ||
      patch.channelId !== undefined
    ) {
      // 开始新回合、归档或切换模型/渠道后自动撤防旧的限流续跑状态
      mapField("auto_resume_json", null);
    } else if (patch.status === "error" && patch.lastError) {
      const detected = detectUsageLimitFromError(patch.lastError, new Date(nowIso));
      if (detected.isUsageLimit) {
        const candidate = buildUsageLimitAutoResume({
          sourceError: patch.lastError,
          resetAt: detected.resetAt,
          now: new Date(nowIso),
        });
        mapField("auto_resume_json", JSON.stringify(candidate));
      }
    }

    if (sets.length === 0) return;
    sets.push("updated_at = ?");
    values.push(nowIso);
    values.push(id);

    this.sqlite.prepare(`UPDATE threads SET ${sets.join(", ")} WHERE id = ?`).run(...values);

    // 同步会话标题到独立用量账本，这样将来删除会话时账本里依然保留完整可读的会话标题
    if (patch.title !== undefined && patch.title.trim().length > 0) {
      this.stmt("UPDATE usage_ledger SET thread_title = ? WHERE thread_id = ? AND source = 'apsis'")
        .run(patch.title, id);
    }
    if (patch.agySessionId !== undefined && patch.agySessionId && patch.agySessionId.trim().length > 0) {
      this.stmt("UPDATE usage_ledger SET agy_session_id = ? WHERE thread_id = ? AND source = 'apsis'")
        .run(patch.agySessionId.trim().toLowerCase(), id);
    }
  }

  deleteThread(id: string): void {
    this.stmt("DELETE FROM threads WHERE id = ?").run(id);
  }

  /**
   * 标记某 Hub Cascade ID 不再通过 summaries 流自动同步回主侧边栏
   * （用于上下文压缩/清空退役旧 ID、跨引擎解绑、或用户在 Apsis 中显式删除会话）。
   */
  ignoreHubCascade(
    cascadeId: string,
    reason: "compacted" | "cleared" | "switched" | "deleted" | "retired" | "side_question" = "retired",
    threadId: string | null = null,
  ): void {
    const clean = cascadeId.trim().toLowerCase();
    if (!clean) return;
    this.stmt(
        `INSERT INTO hub_ignored_cascades (cascade_id, reason, thread_id, created_at)
         VALUES (?, ?, ?, ?)
         ON CONFLICT(cascade_id) DO UPDATE SET
           reason = excluded.reason,
           thread_id = COALESCE(excluded.thread_id, hub_ignored_cascades.thread_id),
           created_at = excluded.created_at`,
      )
      .run(clean, reason, threadId, new Date().toISOString());
  }

  /** 用户主动从外部历史导入时解除忽略。 */
  unignoreHubCascade(cascadeId: string): void {
    const clean = cascadeId.trim().toLowerCase();
    if (!clean) return;
    this.stmt("DELETE FROM hub_ignored_cascades WHERE cascade_id = ?").run(clean);
  }

  isHubCascadeIgnored(cascadeId: string): boolean {
    const clean = cascadeId.trim().toLowerCase();
    if (!clean) return false;
    const row = this.stmt("SELECT 1 AS hit FROM hub_ignored_cascades WHERE cascade_id = ? LIMIT 1")
      .get(clean) as { hit: number } | undefined;
    return Boolean(row?.hit);
  }

  listIgnoredHubCascades(): Array<{
    readonly cascadeId: string;
    readonly reason: string;
    readonly threadId: string | null;
    readonly createdAt: string;
  }> {
    const rows = this.stmt(
        "SELECT cascade_id, reason, thread_id, created_at FROM hub_ignored_cascades ORDER BY created_at DESC",
      )
      .all() as Array<{
      cascade_id: string;
      reason: string;
      thread_id: string | null;
      created_at: string;
    }>;
    return rows.map((r) => ({
      cascadeId: r.cascade_id,
      reason: r.reason,
      threadId: r.thread_id,
      createdAt: r.created_at,
    }));
  }

  upsertHubSideQuestion(input: {
    readonly sideId: string;
    readonly threadId: string;
    readonly parentCascadeId: string | null;
    readonly title: string;
    readonly createdAt?: string;
  }): void {
    const sideId = input.sideId.trim();
    if (!sideId) return;
    this.stmt(
        `INSERT INTO hub_side_questions (side_id, thread_id, parent_cascade_id, title, created_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(side_id) DO UPDATE SET
           title = excluded.title,
           parent_cascade_id = COALESCE(excluded.parent_cascade_id, hub_side_questions.parent_cascade_id)`,
      )
      .run(
        sideId,
        input.threadId,
        input.parentCascadeId ?? null,
        input.title.trim() || "侧聊",
        input.createdAt ?? new Date().toISOString(),
      );
  }

  listHubSideQuestions(threadId: string): Array<{
    readonly sideId: string;
    readonly threadId: string;
    readonly parentCascadeId: string | null;
    readonly title: string;
    readonly createdAt: string;
  }> {
    const rows = this.stmt(
        `SELECT side_id, thread_id, parent_cascade_id, title, created_at
         FROM hub_side_questions WHERE thread_id = ? ORDER BY created_at ASC`,
      )
      .all(threadId) as Array<{
      side_id: string;
      thread_id: string;
      parent_cascade_id: string | null;
      title: string;
      created_at: string;
    }>;
    return rows.map((r) => ({
      sideId: r.side_id,
      threadId: r.thread_id,
      parentCascadeId: r.parent_cascade_id,
      title: r.title,
      createdAt: r.created_at,
    }));
  }

  deleteHubSideQuestion(threadId: string, sideId: string): void {
    this.stmt("DELETE FROM hub_side_questions WHERE thread_id = ? AND side_id = ?")
      .run(threadId, sideId.trim());
  }

  listThreadSummaries(includeArchived = false): ThreadSummary[] {
    const sql = includeArchived
      ? `SELECT t.*, p.name AS project_name, c.context_json, td.todos_json
         FROM threads t
         LEFT JOIN projects p ON t.project_id = p.id
         LEFT JOIN thread_context_stats c ON t.id = c.thread_id
         LEFT JOIN thread_todos td ON t.id = td.thread_id
         ORDER BY (t.pinned_at IS NOT NULL) DESC, t.updated_at DESC`
      : `SELECT t.*, p.name AS project_name, c.context_json, td.todos_json
         FROM threads t
         LEFT JOIN projects p ON t.project_id = p.id
         LEFT JOIN thread_context_stats c ON t.id = c.thread_id
         LEFT JOIN thread_todos td ON t.id = td.thread_id
         WHERE t.archived_at IS NULL
         ORDER BY (t.pinned_at IS NOT NULL) DESC, t.updated_at DESC`;
    // SAFETY: node:sqlite 的 all() 只给出 unknown[]，列集合由上面的 SELECT 与 ThreadRow 保证一致。
    const rows = this.stmt(sql).all() as unknown as ThreadRow[];
    if (rows.length === 0) return [];
    const pendingByThread = this.loadEarliestPendingRequestsByThread();
    return rows.map((row) => this.hydrateSummary(row, pendingByThread.get(row.id) ?? null));
  }

  getThreadSummary(id: string): ThreadSummary | null {
    // SAFETY: 同上，单行查询的列集合与 ThreadRow 一一对应。
    const row = this.stmt(
        `SELECT t.*, p.name AS project_name, c.context_json, td.todos_json
         FROM threads t
         LEFT JOIN projects p ON t.project_id = p.id
         LEFT JOIN thread_context_stats c ON t.id = c.thread_id
         LEFT JOIN thread_todos td ON t.id = td.thread_id
         WHERE t.id = ?`,
      )
      .get(id) as unknown as ThreadRow | undefined;
    return row ? this.hydrateSummary(row) : null;
  }

  private hydrateSummary(row: ThreadRow, preloadedPending?: PendingUiRequest | null): ThreadSummary {
    const todos =
      row.todos_json !== undefined
        ? parseJsonSafe<TodoItem[]>(row.todos_json, [])
        : this.getTodos(row.id);
    const activeTodo = todos.find((t) => t.status === "in_progress") ?? null;
    const completedTodos = todos.filter((t) => t.status === "completed").length;
    const skippedTodos = todos.filter((t) => t.status === "skipped").length;
    const failedTodos = todos.filter((t) => t.status === "failed").length;
    const pendingRequest =
      preloadedPending !== undefined ? preloadedPending : this.getLatestPendingRequest(row.id);

    let contextPercent = 0;
    let cacheHitRate = 0;
    if (row.context_json) {
      try {
        const parsed = JSON.parse(row.context_json) as ContextStats;
        contextPercent = parsed.contextPercent ?? 0;
        cacheHitRate = parsed.turnCacheHitRate || parsed.cumulativeCacheHitRate || 0;
      } catch {
        // ignore malformed cache
      }
    }

    let autoResume: ThreadAutoResumeState | null = null;
    if (row.auto_resume_json) {
      try {
        const parsed = JSON.parse(row.auto_resume_json) as Partial<ThreadAutoResumeState>;
        if (parsed && typeof parsed.prompt === "string") {
          autoResume = {
            reason: parsed.reason === "manual" ? "manual" : "usage_limit",
            sourceError: typeof parsed.sourceError === "string" ? parsed.sourceError : "",
            resetAt: typeof parsed.resetAt === "string" ? parsed.resetAt : null,
            resumeAt: typeof parsed.resumeAt === "string" ? parsed.resumeAt : null,
            prompt: parsed.prompt,
            armed: Boolean(parsed.armed),
            updatedAt: typeof parsed.updatedAt === "string" ? parsed.updatedAt : row.updated_at,
          };
        }
      } catch {
        // ignore malformed json
      }
    }

    return {
      id: row.id,
      projectId: row.project_id,
      projectName: row.project_name,
      title: row.title,
      cwd: row.cwd,
      worktreePath: row.worktree_path,
      branch: row.branch,
      status: row.status as ThreadStatus,
      isCompacting: row.is_compacting === 1,
      engine: normalizeDriverId(row.engine),
      channelId: row.channel_id ?? normalizeDriverId(row.engine),
      agySessionId: row.agy_session_id ?? null,
      harnessSessionId: row.harness_session_id ?? null,
      agyAccount: row.agy_account ?? null,
      agyMode: row.agy_mode ?? null,
      agyPermission: (row.agy_permission ?? "follow") as "follow" | "auto" | "ask",
      provider: row.provider,
      modelId: row.model_id,
      thinkingLevel: (row.thinking_level || "medium") as ThinkingLevel,
      lastError: row.last_error,
      latestAssistantPreview: row.latest_assistant_preview,
      pendingRequest,
      todoSummary: {
        total: todos.length,
        completed: completedTodos,
        skipped: skippedTodos,
        failed: failedTodos,
        activeSubject: activeTodo?.activeForm || activeTodo?.subject || null,
      },
      contextPercent,
      cacheHitRate,
      pinnedAt: row.pinned_at,
      archivedAt: row.archived_at,
      snoozedUntil: row.snoozed_until ?? null,
      autoResume,
      runningStartedAt: row.running_started_at ?? null,
      parentThreadId: row.parent_thread_id ?? null,
      forkedFromMessageId: row.forked_from_message_id ?? null,
      updatedAt: row.updated_at,
      createdAt: row.created_at,
    };
  }

  /** 唤醒所有已到点的 Snooze 会话，返回唤醒后的最新摘要列表。 */
  clearDueSnoozes(nowIso: string): ThreadSummary[] {
    const dueRows = this.stmt(
        `SELECT id FROM threads
         WHERE archived_at IS NULL AND snoozed_until IS NOT NULL AND snoozed_until <= ?`,
      )
      .all(nowIso) as Array<{ id: string }>;
    if (dueRows.length === 0) return [];
    const woke: ThreadSummary[] = [];
    for (const row of dueRows) {
      this.stmt("UPDATE threads SET snoozed_until = NULL, updated_at = ? WHERE id = ?")
        .run(nowIso, row.id);
      const summary = this.getThreadSummary(row.id);
      if (summary) woke.push(summary);
    }
    return woke;
  }

  /**
   * 原子认领所有已武装且到点的自动续跑会话：
   * 仅认领非归档且非运行/待审批状态的线程，并立即清空 `auto_resume_json` 避免并发重触发。
   */
  claimDueAutoResumeThreads(
    nowIso: string,
  ): Array<{ thread: ThreadSummary; autoResume: ThreadAutoResumeState }> {
    const candidates = this.stmt(
        `SELECT t.*, p.name AS project_name, c.context_json
         FROM threads t
         LEFT JOIN projects p ON t.project_id = p.id
         LEFT JOIN thread_context_stats c ON t.id = c.thread_id
         WHERE t.archived_at IS NULL
           AND t.auto_resume_json IS NOT NULL
           AND t.status NOT IN ('running', 'waiting')`,
      )
      .all() as unknown as ThreadRow[];
    const nowMs = Date.parse(nowIso);
    if (!Number.isFinite(nowMs) || candidates.length === 0) return [];
    const claimed: Array<{ thread: ThreadSummary; autoResume: ThreadAutoResumeState }> = [];
    for (const row of candidates) {
      const summary = this.hydrateSummary(row);
      const ar = summary.autoResume;
      if (!ar || !ar.armed || !ar.resumeAt) continue;
      const dueMs = Date.parse(ar.resumeAt);
      if (!Number.isFinite(dueMs) || dueMs > nowMs) continue;
      const res = this.stmt("UPDATE threads SET auto_resume_json = NULL, updated_at = ? WHERE id = ? AND auto_resume_json IS NOT NULL")
        .run(nowIso, summary.id);
      if (Number(res.changes ?? 0) > 0) {
        claimed.push({ thread: { ...summary, autoResume: null }, autoResume: ar });
      }
    }
    return claimed;
  }

  // --- Messages ---

  getMessageThreadId(messageId: string): string | null {
    const row = this.stmt("SELECT thread_id FROM messages WHERE id = ? LIMIT 1")
      .get(messageId) as { thread_id: string } | undefined;
    return row?.thread_id ?? null;
  }

  findThreadsByAgySessionId(agySessionId: string): Array<{ readonly id: string; readonly channelId: string }> {
    const rows = this.stmt(
      "SELECT id, COALESCE(channel_id, engine) AS channel_id FROM threads WHERE agy_session_id = ?",
    ).all(agySessionId) as Array<{ id: string; channel_id: string }>;
    return rows.map((r) => ({ id: r.id, channelId: r.channel_id }));
  }

  threadHasCodeActionToolCall(threadId: string): boolean {
    const rows = this.stmt(
      "SELECT tool_calls_json FROM messages WHERE thread_id = ? AND tool_calls_json != '[]'",
    ).all(threadId) as Array<{ tool_calls_json: StoredTextColumn }>;
    for (const r of rows) {
      const raw = decodeCompressedText(r.tool_calls_json);
      if (!raw.includes('"codeAction"')) continue;
      try {
        const calls = JSON.parse(raw) as ToolCallRecord[];
        if (calls.some((tc) => tc.argsSummary === "codeAction")) return true;
      } catch {
        // ignore malformed json
      }
    }
    return false;
  }

  appendMessage(msg: ThreadMessage): void {
    const encodedToolCalls = encodeCompressedText(JSON.stringify(msg.toolCalls));
    const encodedThinking = msg.thinking !== null ? encodeCompressedText(msg.thinking) : null;
    this.stmt(
      `INSERT INTO messages (
        id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, acp_message_id, created_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(id) DO UPDATE SET
        thread_id = excluded.thread_id,
        role = excluded.role,
        text = excluded.text,
        thinking = excluded.thinking,
        tool_calls_json = excluded.tool_calls_json,
        attachments_json = excluded.attachments_json,
        usage_json = excluded.usage_json,
        acp_message_id = excluded.acp_message_id,
        created_at = excluded.created_at`,
    ).run(
      msg.id,
      msg.threadId,
      msg.role,
      msg.text,
      encodedThinking,
      encodedToolCalls,
      JSON.stringify(msg.attachments),
      msg.usage ? JSON.stringify(msg.usage) : null,
      msg.acpMessageId ?? null,
      msg.createdAt,
    );

    if (msg.role === "assistant" && msg.usage) {
      this.upsertUsageLedgerEntry({
        messageId: msg.id,
        threadId: msg.threadId,
        usage: msg.usage,
        createdAt: msg.createdAt,
      });
    }
  }

  getMessageById(threadId: string, messageId: string): ThreadMessage | null {
    const row = this.stmt(
        "SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, acp_message_id, created_at FROM messages WHERE thread_id = ? AND id = ?",
      )
      .get(threadId, messageId) as MessageRow | undefined;
    return row ? mapMessageRow(row) : null;
  }

  updateMessageText(threadId: string, messageId: string, text: string, createdAt = new Date().toISOString()): void {
    this.stmt("UPDATE messages SET text = ?, created_at = ? WHERE thread_id = ? AND id = ?")
      .run(text, createdAt, threadId, messageId);
  }

  deleteMessage(threadId: string, messageId: string): void {
    this.stmt("DELETE FROM messages WHERE thread_id = ? AND id = ?").run(threadId, messageId);
  }

  hasConversationMessages(threadId: string): boolean {
    const row = this.stmt("SELECT 1 AS ok FROM messages WHERE thread_id = ? AND role != 'system' LIMIT 1")
      .get(threadId) as { ok?: number } | undefined;
    return Boolean(row?.ok);
  }

  listMessages(threadId: string): ThreadMessage[] {
    const rows = this.stmt(
        "SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, acp_message_id, created_at FROM messages WHERE thread_id = ? ORDER BY created_at ASC",
      )
      .all(threadId) as MessageRow[];

    return rows.map(mapMessageRow);
  }

  countMessages(threadId: string): number {
    const row = this.stmt("SELECT COUNT(*) AS n FROM messages WHERE thread_id = ?").get(threadId) as
      | { n: number }
      | undefined;
    return row?.n ?? 0;
  }

  /**
   * 会话详情只下发最近的若干条，避免上千条历史（几十 MB）在打开时就整包传输。
   * 返回按 created_at 升序，调用方再用 hasMoreHistory/countMessages 判断是否还有更早的。
   */
  listMessagesTail(threadId: string, limit: number): ThreadMessage[] {
    if (limit <= 0) return [];
    const rows = this.stmt(
        `SELECT * FROM (
           SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, acp_message_id, created_at
           FROM messages WHERE thread_id = ? ORDER BY created_at DESC, id DESC LIMIT ?
         ) ORDER BY created_at ASC, id ASC`,
      )
      .all(threadId, limit) as MessageRow[];

    return rows.map(mapMessageRow);
  }

  /** 以 (createdAt, id) 为游标向前翻页，返回按 created_at 升序的一页。 */
  listMessagesBefore(
    threadId: string,
    before: { readonly createdAt: string; readonly id: string },
    limit: number,
  ): ThreadMessage[] {
    if (limit <= 0) return [];
    const rows = this.stmt(
        `SELECT * FROM (
           SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, acp_message_id, created_at
           FROM messages
           WHERE thread_id = ? AND (created_at < ? OR (created_at = ? AND id < ?))
           ORDER BY created_at DESC, id DESC LIMIT ?
         ) ORDER BY created_at ASC, id ASC`,
      )
      .all(threadId, before.createdAt, before.createdAt, before.id, limit) as MessageRow[];

    return rows.map(mapMessageRow);
  }

  /**
   * 幂等将历史 messages.usage_json 迁移至独立持久化账本 usage_ledger。
   * 仅补齐尚未进入账本的 assistant 消息，避免覆盖已冻结的账本快照。
   */
  private backfillUsageLedgerFromMessages(): void {
    const missing = this.stmt(
        `SELECT m.id, m.thread_id, m.usage_json, m.created_at,
                t.title, t.project_id, t.provider, t.engine, t.model_id, t.agy_account, t.agy_session_id
         FROM messages m
         JOIN threads t ON m.thread_id = t.id
         LEFT JOIN usage_ledger l ON l.message_id = m.id
         WHERE m.role = 'assistant' AND m.usage_json IS NOT NULL AND l.message_id IS NULL`,
      )
      .all() as Array<{
      id: string;
      thread_id: string;
      usage_json: string;
      created_at: string;
      title: string;
      project_id: string | null;
      provider: string | null;
      engine: string | null;
      model_id: string | null;
      agy_account: string | null;
      agy_session_id: string | null;
    }>;

    if (missing.length === 0) return;

    this.sqlite.exec("BEGIN");
    try {
      for (const row of missing) {
        let usage: ThreadMessage["usage"] = null;
        try {
          usage = JSON.parse(row.usage_json) as ThreadMessage["usage"];
        } catch {
          continue;
        }
        if (!usage) continue;
        this.upsertUsageLedgerEntry({
          messageId: row.id,
          threadId: row.thread_id,
          usage,
          createdAt: row.created_at,
          threadMeta: {
            title: row.title,
            projectId: row.project_id,
            provider: row.provider,
            engine: row.engine,
            modelId: row.model_id,
            agyAccount: row.agy_account,
            agySessionId: row.agy_session_id,
          },
          ignoreExisting: true,
        });
      }
      this.sqlite.exec("COMMIT");
    } catch (err) {
      this.sqlite.exec("ROLLBACK");
      throw err;
    }
  }

  /**
   * 写入/更新单条独立用量账本快照，固化该轮实际使用的模型、渠道、Token 明细及官方单价成本。
   */
  private upsertUsageLedgerEntry(input: {
    readonly messageId: string;
    readonly threadId: string;
    readonly usage: NonNullable<ThreadMessage["usage"]>;
    readonly createdAt: string;
    readonly threadMeta?: {
      readonly title: string;
      readonly projectId: string | null;
      readonly provider: string | null;
      readonly engine: string | null;
      readonly modelId: string | null;
      readonly agyAccount: string | null;
      readonly agySessionId: string | null;
    };
    readonly ignoreExisting?: boolean;
  }): void {
    const u = input.usage;
    const inputTokens = u.inputTokens ?? 0;
    const cachedTokens = u.cachedTokens ?? 0;
    const cacheWriteTokens = u.cacheWriteTokens ?? 0;
    const thinkingTokens = u.thinkingTokens ?? 0;
    const outputTokens = u.outputTokens ?? 0;
    const responseTokens = u.responseTokens ?? Math.max(0, outputTokens - thinkingTokens);
    const reportedCostUsd = u.costUsd ?? 0;

    if (
      inputTokens <= 0 &&
      cachedTokens <= 0 &&
      cacheWriteTokens <= 0 &&
      outputTokens <= 0 &&
      reportedCostUsd <= 0
    ) {
      return;
    }

    const meta =
      input.threadMeta ??
      (() => {
        const row = this.stmt(
            "SELECT title, project_id, provider, engine, model_id, agy_account, agy_session_id FROM threads WHERE id = ?",
          )
          .get(input.threadId) as
          | {
              title: string;
              project_id: string | null;
              provider: string | null;
              engine: string | null;
              model_id: string | null;
              agy_account: string | null;
              agy_session_id: string | null;
            }
          | undefined;
        return row
          ? {
              title: row.title,
              projectId: row.project_id,
              provider: row.provider,
              engine: row.engine,
              modelId: row.model_id,
              agyAccount: row.agy_account,
              agySessionId: row.agy_session_id,
            }
          : {
              title: "未命名会话",
              projectId: null,
              provider: null,
              engine: "pi",
              modelId: null,
              agyAccount: null,
              agySessionId: null,
            };
      })();

    const cb = computeMessageCostBreakdown({
      modelId: meta.modelId,
      provider: meta.provider,
      engine: meta.engine,
      inputTokens,
      cachedTokens,
      cacheWriteTokens,
      outputTokens,
      reportedCostUsd,
    });
    const pricing = resolveModelPricing(meta.modelId);
    const normAgySid = meta.agySessionId?.trim().toLowerCase() || null;

    const verb = input.ignoreExisting ? "INSERT OR IGNORE" : "INSERT OR REPLACE";
    this.sqlite
      .prepare(
        `${verb} INTO usage_ledger (
          message_id, source, agy_session_id, thread_id, thread_title, project_id, provider, engine, model_id, agy_account,
          input_tokens, cached_tokens, cache_write_tokens, thinking_tokens, response_tokens, output_tokens,
          reported_cost_usd, effective_cost_usd, api_paid_cost_usd, subscription_cost_usd,
          input_cost_usd, cache_read_cost_usd, cache_write_cost_usd, output_cost_usd, cache_saved_usd,
          input_per_million, cache_read_per_million, cache_write_per_million, output_per_million,
          pricing_known, is_subscription, created_at
        ) VALUES (?, 'apsis', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        input.messageId,
        normAgySid,
        input.threadId,
        meta.title || "未命名会话",
        meta.projectId,
        meta.provider,
        meta.engine || "pi",
        meta.modelId,
        meta.agyAccount,
        inputTokens,
        cachedTokens,
        cacheWriteTokens,
        thinkingTokens,
        responseTokens,
        outputTokens,
        reportedCostUsd,
        cb.effectiveCostUsd,
        cb.apiPaidCostUsd,
        cb.subscriptionCostUsd,
        cb.inputCostUsd,
        cb.cacheReadCostUsd,
        cb.cacheWriteCostUsd,
        cb.outputCostUsd,
        cb.cacheSavedUsd,
        pricing?.inputPerMillion ?? 0,
        pricing?.cacheReadPerMillion ?? 0,
        pricing?.cacheWritePerMillion ?? 0,
        pricing?.outputPerMillion ?? 0,
        pricing ? 1 : 0,
        cb.isSubscription ? 1 : 0,
        input.createdAt,
      );
  }

  /** 读取增量扫描游标表（用于跳过未修改的本地日志文件）。 */
  listUsageScanCursors(source: string): Map<string, UsageScanCursor> {
    const rows = this.stmt("SELECT file_path, source, size, mtime_ns, synced_at FROM usage_scan_cursors WHERE source = ?")
      .all(source) as Array<{
      file_path: string;
      source: string;
      size: number;
      mtime_ns: string;
      synced_at: string;
    }>;
    const map = new Map<string, UsageScanCursor>();
    for (const r of rows) {
      map.set(r.file_path, {
        filePath: r.file_path,
        source: r.source,
        size: r.size,
        mtimeNs: r.mtime_ns,
        syncedAt: r.synced_at,
      });
    }
    return map;
  }

  /** 将单个 Antigravity 本地会话提取出的步级用量与扫描游标原子入账。 */
  upsertAgyLogUsageBatch(
    rows: readonly AgyLogLedgerRowInput[],
    cursor: { readonly filePath: string; readonly source: string; readonly size: number; readonly mtimeNs: string },
  ): void {
    const now = new Date().toISOString();
    const stmt = this.stmt(
      `INSERT OR REPLACE INTO usage_ledger (
        message_id, source, agy_session_id, thread_id, thread_title, project_id, provider, engine, model_id, agy_account,
        input_tokens, cached_tokens, cache_write_tokens, thinking_tokens, response_tokens, output_tokens,
        reported_cost_usd, effective_cost_usd, api_paid_cost_usd, subscription_cost_usd,
        input_cost_usd, cache_read_cost_usd, cache_write_cost_usd, output_cost_usd, cache_saved_usd,
        input_per_million, cache_read_per_million, cache_write_per_million, output_per_million,
        pricing_known, is_subscription, created_at
      ) VALUES (?, 'agy_log', ?, ?, ?, NULL, 'agy', 'agy', ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    const cursorStmt = this.stmt(
      `INSERT OR REPLACE INTO usage_scan_cursors (file_path, source, size, mtime_ns, synced_at)
       VALUES (?, ?, ?, ?, ?)`,
    );

    this.sqlite.exec("BEGIN");
    try {
      for (const r of rows) {
        const cb = computeMessageCostBreakdown({
          modelId: r.modelId,
          provider: "agy",
          engine: "agy",
          inputTokens: r.inputTokens,
          cachedTokens: r.cachedTokens,
          cacheWriteTokens: r.cacheWriteTokens,
          outputTokens: r.outputTokens,
          reportedCostUsd: 0,
        });
        const pricing = resolveModelPricing(r.modelId);
        const normSid = r.agySessionId.trim().toLowerCase();
        stmt.run(
          r.messageId,
          normSid,
          `agy:${normSid}`,
          r.threadTitle || `Antigravity ${normSid.slice(0, 8)}`,
          r.modelId,
          r.agyAccount,
          r.inputTokens,
          r.cachedTokens,
          r.cacheWriteTokens,
          r.thinkingTokens,
          r.responseTokens,
          r.outputTokens,
          cb.effectiveCostUsd,
          cb.apiPaidCostUsd,
          cb.subscriptionCostUsd,
          cb.inputCostUsd,
          cb.cacheReadCostUsd,
          cb.cacheWriteCostUsd,
          cb.outputCostUsd,
          cb.cacheSavedUsd,
          pricing?.inputPerMillion ?? 0,
          pricing?.cacheReadPerMillion ?? 0,
          pricing?.cacheWritePerMillion ?? 0,
          pricing?.outputPerMillion ?? 0,
          pricing ? 1 : 0,
          cb.isSubscription ? 1 : 0,
          r.createdAt,
        );
      }
      cursorStmt.run(cursor.filePath, cursor.source, cursor.size, cursor.mtimeNs, now);
      this.sqlite.exec("COMMIT");
    } catch (err) {
      this.sqlite.exec("ROLLBACK");
      throw err;
    }
  }

  getUsageSyncStats(): { readonly syncedLogFiles: number; readonly syncedLogSteps: number; readonly lastLogSyncAt: string | null } {
    const fileRow = this.stmt("SELECT COUNT(*) AS n, MAX(synced_at) AS last_at FROM usage_scan_cursors WHERE source = 'agy_log'")
      .get() as { n?: number; last_at?: string | null } | undefined;
    const stepRow = this.stmt("SELECT COUNT(*) AS n FROM usage_ledger WHERE source = 'agy_log'")
      .get() as { n?: number } | undefined;
    return {
      syncedLogFiles: Number(fileRow?.n ?? 0),
      syncedLogSteps: Number(stepRow?.n ?? 0),
      lastLogSyncAt: fileRow?.last_at ?? null,
    };
  }

  getUsageAggregation(rangeDays: number = 30, scope: UsageScope = "all") {
    const normalizedScope: UsageScope = scope === "apsis" ? "apsis" : "all";
    const clampedDays = Math.max(1, Math.min(90, Math.trunc(rangeDays) || 30));
    const isHourly = clampedDays === 1;
    const pad2 = (n: number): string => String(n).padStart(2, "0");
    const formatLocalDate = (d: Date): string =>
      `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
    const formatLocalHour = (d: Date): string =>
      `${formatLocalDate(d)} ${pad2(d.getHours())}:00`;

    const now = new Date();
    const bucketKeys: string[] = [];
    let cutoffDate: Date;
    if (isHourly) {
      const endHour = new Date(now.getFullYear(), now.getMonth(), now.getDate(), now.getHours(), 0, 0, 0);
      cutoffDate = new Date(endHour.getTime() - 23 * 60 * 60 * 1000);
      for (let i = 0; i < 24; i += 1) {
        bucketKeys.push(formatLocalHour(new Date(cutoffDate.getTime() + i * 60 * 60 * 1000)));
      }
    } else {
      const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0);
      cutoffDate = new Date(todayStart.getFullYear(), todayStart.getMonth(), todayStart.getDate() - (clampedDays - 1), 0, 0, 0, 0);
      for (let i = 0; i < clampedDays; i += 1) {
        const d = new Date(cutoffDate.getFullYear(), cutoffDate.getMonth(), cutoffDate.getDate() + i, 0, 0, 0, 0);
        bucketKeys.push(formatLocalDate(d));
      }
    }
    const cutoff = cutoffDate.toISOString();

    const scopeWhere =
      normalizedScope === "apsis"
        ? `(
            (
              l.source = 'agy_log'
              AND l.agy_session_id IS NOT NULL
              AND (
                EXISTS (
                  SELECT 1 FROM threads t_own
                  WHERE t_own.agy_session_id IS NOT NULL AND LOWER(t_own.agy_session_id) = l.agy_session_id
                )
                OR EXISTS (
                  SELECT 1 FROM usage_ledger a_own
                  WHERE a_own.source = 'apsis' AND a_own.agy_session_id IS NOT NULL AND LOWER(a_own.agy_session_id) = l.agy_session_id
                )
              )
            )
            OR (
              l.source = 'apsis'
              AND (
                l.agy_session_id IS NULL
                OR TRIM(l.agy_session_id) = ''
                OR NOT EXISTS (
                  SELECT 1 FROM usage_ledger g
                  WHERE g.source = 'agy_log' AND g.agy_session_id = LOWER(l.agy_session_id)
                )
              )
            )
          )`
        : `(
            l.source = 'agy_log'
            OR l.agy_session_id IS NULL
            OR TRIM(l.agy_session_id) = ''
            OR NOT EXISTS (
              SELECT 1 FROM usage_ledger g
              WHERE g.source = 'agy_log' AND g.agy_session_id = LOWER(l.agy_session_id)
            )
          )`;
    const rows = this.sqlite
      .prepare(
        `SELECT COALESCE(t_live.id, t_agy.id, l.thread_id) AS resolved_thread_id,
                CASE WHEN t_live.id IS NOT NULL OR t_agy.id IS NOT NULL THEN 0 ELSE 1 END AS is_external_or_deleted,
                l.source,
                COALESCE(NULLIF(t_live.title, ''), NULLIF(t_agy.title, ''), NULLIF(l.thread_title, ''), '未命名会话') AS title,
                l.provider, l.engine, l.model_id,
                l.input_tokens, l.cached_tokens, l.cache_write_tokens,
                l.thinking_tokens, l.response_tokens, l.output_tokens,
                l.reported_cost_usd, l.effective_cost_usd, l.api_paid_cost_usd, l.subscription_cost_usd,
                l.input_cost_usd, l.cache_read_cost_usd, l.cache_write_cost_usd, l.output_cost_usd,
                l.cache_saved_usd, l.input_per_million, l.cache_read_per_million,
                l.cache_write_per_million, l.output_per_million,
                l.pricing_known, l.is_subscription, l.created_at
         FROM usage_ledger l
         LEFT JOIN threads t_live ON l.source = 'apsis' AND l.thread_id = t_live.id
         LEFT JOIN threads t_agy ON l.source = 'agy_log' AND l.agy_session_id IS NOT NULL AND LOWER(t_agy.agy_session_id) = l.agy_session_id
         WHERE l.created_at >= ? AND ${scopeWhere}
         ORDER BY l.created_at ASC`,
      )
      .all(cutoff) as Array<{
      resolved_thread_id: string;
      is_external_or_deleted: number;
      source: string;
      title: string;
      provider: string | null;
      engine: string | null;
      model_id: string | null;
      input_tokens: number;
      cached_tokens: number;
      cache_write_tokens: number;
      thinking_tokens: number;
      response_tokens: number;
      output_tokens: number;
      reported_cost_usd: number;
      effective_cost_usd: number;
      api_paid_cost_usd: number;
      subscription_cost_usd: number;
      input_cost_usd: number;
      cache_read_cost_usd: number;
      cache_write_cost_usd: number;
      output_cost_usd: number;
      cache_saved_usd: number;
      input_per_million: number;
      cache_read_per_million: number;
      cache_write_per_million: number;
      output_per_million: number;
      pricing_known: number;
      is_subscription: number;
      created_at: string;
    }>;

    type UsageBucket = {
      input: number;
      cached: number;
      cacheWrite: number;
      thinking: number;
      output: number;
      cost: number;
      inputCost: number;
      cacheReadCost: number;
      cacheWriteCost: number;
      outputCost: number;
      cacheSavedCost: number;
    };
    const emptyBucket = (): UsageBucket => ({
      input: 0,
      cached: 0,
      cacheWrite: 0,
      thinking: 0,
      output: 0,
      cost: 0,
      inputCost: 0,
      cacheReadCost: 0,
      cacheWriteCost: 0,
      outputCost: 0,
      cacheSavedCost: 0,
    });

    const dailyMap = new Map<string, UsageBucket>();
    for (const key of bucketKeys) {
      dailyMap.set(key, emptyBucket());
    }
    const activeLocalDates = new Set<string>();
    const providerMap = new Map<string, UsageBucket & { isSubscription: boolean }>();
    const modelMap = new Map<
      string,
      UsageBucket & {
        provider: string;
        inputPerMillion: number;
        cacheReadPerMillion: number;
        cacheWritePerMillion: number;
        outputPerMillion: number;
        pricingKnown: boolean;
      }
    >();
    const threadMap = new Map<
      string,
      UsageBucket & { title: string; modelId: string; external: boolean; source: string }
    >();

    let totalInput = 0;
    let totalCached = 0;
    let totalCacheWrite = 0;
    let totalThinking = 0;
    let totalOutput = 0;
    let totalCost = 0;
    let apiPaidCostUsd = 0;
    let subscriptionCostUsd = 0;
    let cacheSavedUsd = 0;
    let totalInputCostUsd = 0;
    let totalCacheReadCostUsd = 0;
    let totalCacheWriteCostUsd = 0;
    let totalOutputCostUsd = 0;

    const round4 = (n: number): number => Math.round(n * 10_000) / 10_000;

    for (const r of rows) {
      const input = r.input_tokens ?? 0;
      const cached = r.cached_tokens ?? 0;
      const cacheWrite = r.cache_write_tokens ?? 0;
      const thinking = r.thinking_tokens ?? 0;
      const output = r.output_tokens ?? 0;
      const reportedCost = r.reported_cost_usd ?? 0;

      // 优先采用落盘时的真实成本快照；若当时尚无该模型单价（pricing_known=0），尝试按最新单价表补算
      let cost = r.effective_cost_usd ?? 0;
      let rowApiPaid = r.api_paid_cost_usd ?? 0;
      let rowSubCost = r.subscription_cost_usd ?? 0;
      let rowInCost = r.input_cost_usd ?? 0;
      let rowCaReadCost = r.cache_read_cost_usd ?? 0;
      let rowCaWriteCost = r.cache_write_cost_usd ?? 0;
      let rowOutCost = r.output_cost_usd ?? 0;
      let rowSaved = r.cache_saved_usd ?? 0;
      let isSubscription = r.is_subscription === 1;
      let pricingKnown = r.pricing_known === 1;
      let inRate = r.input_per_million ?? 0;
      let caReadRate = r.cache_read_per_million ?? 0;
      let caWriteRate = r.cache_write_per_million ?? 0;
      let outRate = r.output_per_million ?? 0;

      // 若当时尚无单价（pricing_known=0），或无上游实付账单（订阅/估算行）且最新官方单价表已修正该模型单价，
      // 实时按最新官方单价重算，确保单价表修正（如 gemini-4-helium / deepseek-v4.1-flash）立刻生效于历史统计。
      const latestPricing = resolveModelPricing(r.model_id);
      const pricingStale =
        latestPricing !== null &&
        (!pricingKnown ||
          ((reportedCost <= 0 || isSubscription) &&
            (Math.abs(inRate - latestPricing.inputPerMillion) > 1e-9 ||
              Math.abs(caReadRate - latestPricing.cacheReadPerMillion) > 1e-9 ||
              Math.abs(caWriteRate - latestPricing.cacheWritePerMillion) > 1e-9 ||
              Math.abs(outRate - latestPricing.outputPerMillion) > 1e-9)));

      if (pricingStale && latestPricing) {
        const cb = computeMessageCostBreakdown({
          modelId: r.model_id,
          provider: r.provider,
          engine: r.engine,
          inputTokens: input,
          cachedTokens: cached,
          cacheWriteTokens: cacheWrite,
          outputTokens: output,
          reportedCostUsd: reportedCost,
        });
        cost = cb.effectiveCostUsd;
        rowApiPaid = cb.apiPaidCostUsd;
        rowSubCost = cb.subscriptionCostUsd;
        rowInCost = cb.inputCostUsd;
        rowCaReadCost = cb.cacheReadCostUsd;
        rowCaWriteCost = cb.cacheWriteCostUsd;
        rowOutCost = cb.outputCostUsd;
        rowSaved = cb.cacheSavedUsd;
        isSubscription = cb.isSubscription;
        pricingKnown = true;
        inRate = latestPricing.inputPerMillion;
        caReadRate = latestPricing.cacheReadPerMillion;
        caWriteRate = latestPricing.cacheWritePerMillion;
        outRate = latestPricing.outputPerMillion;
      }

      totalInput += input;
      totalCached += cached;
      totalCacheWrite += cacheWrite;
      totalThinking += thinking;
      totalOutput += output;
      totalCost += cost;
      apiPaidCostUsd += rowApiPaid;
      subscriptionCostUsd += rowSubCost;
      cacheSavedUsd += rowSaved;
      totalInputCostUsd += rowInCost;
      totalCacheReadCostUsd += rowCaReadCost;
      totalCacheWriteCostUsd += rowCaWriteCost;
      totalOutputCostUsd += rowOutCost;

      const addTo = (b: UsageBucket) => {
        b.input += input;
        b.cached += cached;
        b.cacheWrite += cacheWrite;
        b.thinking += thinking;
        b.output += output;
        b.cost += cost;
        b.inputCost += rowInCost;
        b.cacheReadCost += rowCaReadCost;
        b.cacheWriteCost += rowCaWriteCost;
        b.outputCost += rowOutCost;
        b.cacheSavedCost += rowSaved;
      };

      const createdDate = new Date(r.created_at);
      const validCreated = Number.isFinite(createdDate.getTime());
      const localDateKey = validCreated ? formatLocalDate(createdDate) : r.created_at.slice(0, 10);
      const dateKey = isHourly
        ? (validCreated ? formatLocalHour(createdDate) : `${localDateKey} 00:00`)
        : localDateKey;
      const daily = dailyMap.get(dateKey) ?? emptyBucket();
      addTo(daily);
      dailyMap.set(dateKey, daily);
      if (input + cached + cacheWrite + output > 0) {
        activeLocalDates.add(localDateKey);
      }

      const provKey = (r.provider || r.engine || "pi").toLowerCase();
      const prov = providerMap.get(provKey) ?? { ...emptyBucket(), isSubscription };
      addTo(prov);
      providerMap.set(provKey, prov);

      const modelKey = (r.model_id || `${provKey}/default`).trim();
      const mod = modelMap.get(modelKey) ?? {
        ...emptyBucket(),
        provider: provKey,
        inputPerMillion: inRate,
        cacheReadPerMillion: caReadRate,
        cacheWritePerMillion: caWriteRate,
        outputPerMillion: outRate,
        pricingKnown,
      };
      if (pricingKnown) {
        mod.inputPerMillion = inRate;
        mod.cacheReadPerMillion = caReadRate;
        mod.cacheWritePerMillion = caWriteRate;
        mod.outputPerMillion = outRate;
        mod.pricingKnown = true;
      }
      addTo(mod);
      modelMap.set(modelKey, mod);

      const thr = threadMap.get(r.resolved_thread_id) ?? {
        ...emptyBucket(),
        title: r.title || "未命名会话",
        modelId: modelKey,
        external: r.is_external_or_deleted === 1,
        source: r.source || "apsis",
      };
      thr.modelId = modelKey;
      addTo(thr);
      threadMap.set(r.resolved_thread_id, thr);
    }

    const totalResponse = Math.max(0, totalOutput - totalThinking);
    const totalProcessed = totalInput + totalCached + totalCacheWrite + totalOutput;
    const overallCacheHitRate = (totalCached + totalInput) > 0
      ? (totalCached / (totalCached + totalInput)) * 100
      : 0;

    const daily = Array.from(dailyMap.entries())
      .sort((a, b) => a[0].localeCompare(b[0]))
      .map(([date, v]) => ({
        date,
        input: v.input,
        cached: v.cached,
        cacheWrite: v.cacheWrite,
        thinking: v.thinking,
        output: v.output,
        cost: round4(v.cost),
        inputCost: round4(v.inputCost),
        cacheReadCost: round4(v.cacheReadCost),
        cacheWriteCost: round4(v.cacheWriteCost),
        outputCost: round4(v.outputCost),
        cacheSavedCost: round4(v.cacheSavedCost),
        total: v.input + v.cached + v.cacheWrite + v.output,
      }));

    const providers = Array.from(providerMap.entries())
      .map(([name, v]) => {
        const tot = v.input + v.cached + v.cacheWrite + v.output;
        return {
          name,
          totalTokens: tot,
          cachedTokens: v.cached,
          cacheHitRate: v.input + v.cached > 0 ? Math.round((v.cached / (v.input + v.cached)) * 1000) / 10 : 0,
          costUsd: round4(v.cost),
          cacheSavedUsd: round4(v.cacheSavedCost),
          isSubscription: v.isSubscription,
          percentage: totalProcessed > 0 ? (tot / totalProcessed) * 100 : 0,
        };
      })
      .sort((a, b) => b.totalTokens - a.totalTokens);

    const models = Array.from(modelMap.entries())
      .map(([modelId, v]) => {
        const tot = v.input + v.cached + v.cacheWrite + v.output;
        const fallbackPricing = v.pricingKnown ? null : resolveModelPricing(modelId);
        return {
          modelId,
          provider: v.provider,
          totalTokens: tot,
          inputTokens: v.input,
          cachedTokens: v.cached,
          cacheHitRate: v.input + v.cached > 0 ? Math.round((v.cached / (v.input + v.cached)) * 1000) / 10 : 0,
          costUsd: round4(v.cost),
          inputCostUsd: round4(v.inputCost),
          cacheReadCostUsd: round4(v.cacheReadCost),
          cacheWriteCostUsd: round4(v.cacheWriteCost),
          outputCostUsd: round4(v.outputCost),
          cacheSavedUsd: round4(v.cacheSavedCost),
          inputPerMillion: v.pricingKnown ? v.inputPerMillion : (fallbackPricing?.inputPerMillion ?? 0),
          cacheReadPerMillion: v.pricingKnown ? v.cacheReadPerMillion : (fallbackPricing?.cacheReadPerMillion ?? 0),
          cacheWritePerMillion: v.pricingKnown ? v.cacheWritePerMillion : (fallbackPricing?.cacheWritePerMillion ?? 0),
          outputPerMillion: v.pricingKnown ? v.outputPerMillion : (fallbackPricing?.outputPerMillion ?? 0),
          pricingKnown: v.pricingKnown || fallbackPricing !== null,
          percentage: totalProcessed > 0 ? (tot / totalProcessed) * 100 : 0,
        };
      })
      .sort((a, b) => b.totalTokens - a.totalTokens);

    const threadUsage = Array.from(threadMap.entries())
      .map(([id, v]) => ({
        id,
        title: v.title,
        modelId: v.modelId,
        totalTokens: v.input + v.cached + v.cacheWrite + v.output,
        cachedTokens: v.cached,
        costUsd: round4(v.cost),
        cacheSavedUsd: round4(v.cacheSavedCost),
        external: v.external,
        source: v.source,
      }))
      .sort((a, b) => b.totalTokens - a.totalTokens);

    const activeDays = activeLocalDates.size;
    const avgDailyTokens = activeDays > 0 ? Math.round(totalProcessed / activeDays) : 0;
    const syncStats = this.getUsageSyncStats();

    return {
      rangeDays: clampedDays,
      bucketUnit: isHourly ? ("hour" as const) : ("day" as const),
      scope: normalizedScope,
      syncedLogFiles: syncStats.syncedLogFiles,
      syncedLogSteps: syncStats.syncedLogSteps,
      lastLogSyncAt: syncStats.lastLogSyncAt,
      totalInput,
      totalCached,
      totalCacheWrite,
      totalThinking,
      totalResponse,
      totalOutput,
      totalProcessed,
      totalCostUsd: round4(totalCost),
      apiPaidCostUsd: round4(apiPaidCostUsd),
      subscriptionCostUsd: round4(subscriptionCostUsd),
      cacheSavedUsd: round4(cacheSavedUsd),
      totalInputCostUsd: round4(totalInputCostUsd),
      totalCacheReadCostUsd: round4(totalCacheReadCostUsd),
      totalCacheWriteCostUsd: round4(totalCacheWriteCostUsd),
      totalOutputCostUsd: round4(totalOutputCostUsd),
      overallCacheHitRate: Math.round(overallCacheHitRate * 10) / 10,
      activeDays,
      avgDailyTokens,
      daily,
      providers,
      models,
      threads: threadUsage,
    };
  }
  clearMessages(threadId: string): void {
    this.stmt("DELETE FROM messages WHERE thread_id = ?").run(threadId);
    this.stmt("DELETE FROM thread_todos WHERE thread_id = ?").run(threadId);
    this.stmt("DELETE FROM thread_context_stats WHERE thread_id = ?").run(threadId);
  }

  /** 读取切换引擎时需要保留的 pi 侧模型选择。 */
  getPiModelSelection(threadId: string): { provider: string | null; modelId: string | null } {
    const row = this.stmt("SELECT pi_provider, pi_model_id FROM threads WHERE id = ?")
      .get(threadId) as { pi_provider: string | null; pi_model_id: string | null } | undefined;
    return { provider: row?.pi_provider ?? null, modelId: row?.pi_model_id ?? null };
  }

  /** 取出待交接的历史摘要（不消费）。 */
  getContextSeed(threadId: string): string | null {
    const row = this.stmt("SELECT context_seed FROM threads WHERE id = ?")
      .get(threadId) as { context_seed: string | null } | undefined;
    return row?.context_seed ?? null;
  }

  /** 会话建立后清掉摘要，避免每次重启都重复注入。 */
  clearContextSeed(threadId: string): void {
    this.stmt("UPDATE threads SET context_seed = NULL WHERE id = ?").run(threadId);
  }

  // --- Todos ---

  getTodos(threadId: string): TodoItem[] {
    const row = this.stmt("SELECT todos_json FROM thread_todos WHERE thread_id = ?")
      .get(threadId) as { todos_json: string } | undefined;
    if (!row) return [];
    try {
      return JSON.parse(row.todos_json) as TodoItem[];
    } catch {
      return [];
    }
  }

  setTodos(threadId: string, todos: readonly TodoItem[]): void {
    const now = new Date().toISOString();
    this.stmt(
        "INSERT OR REPLACE INTO thread_todos (thread_id, todos_json, updated_at) VALUES (?, ?, ?)",
      )
      .run(threadId, JSON.stringify(todos), now);
  }

  // --- Context Stats ---

  updateMessageUsage(messageId: string, usage: ThreadMessage["usage"]): void {
    this.stmt("UPDATE messages SET usage_json = ? WHERE id = ?")
      .run(usage ? JSON.stringify(usage) : null, messageId);

    if (usage) {
      const msgRow = this.stmt("SELECT thread_id, role, created_at FROM messages WHERE id = ?")
        .get(messageId) as { thread_id: string; role: string; created_at: string } | undefined;
      if (msgRow && msgRow.role === "assistant") {
        this.upsertUsageLedgerEntry({
          messageId,
          threadId: msgRow.thread_id,
          usage,
          createdAt: msgRow.created_at,
        });
      }
    }
  }

  getContextStats(threadId: string): ContextStats {
    const row = this.stmt("SELECT context_json FROM thread_context_stats WHERE thread_id = ?")
      .get(threadId) as { context_json: string } | undefined;
    const threadRow = this.stmt("SELECT engine, model_id FROM threads WHERE id = ?")
      .get(threadId) as { engine?: string; model_id?: string | null } | undefined;
    if (row) {
      try {
        const parsed = JSON.parse(row.context_json) as ContextStats;
        if (!parsed.contextWindowSource || parsed.contextWindow <= 0) {
          const resolved = resolveEffectiveContextWindow({
            modelId: threadRow?.model_id,
            engine: threadRow?.engine,
            persistedWindow: parsed.contextWindow,
            usedTokens: parsed.contextTokens,
          });
          const pct =
            resolved.contextWindow > 0
              ? Math.min(100, Math.round((parsed.contextTokens / resolved.contextWindow) * 1000) / 10)
              : 0;
          return {
            ...parsed,
            contextWindow: resolved.contextWindow,
            contextPercent: pct,
            contextWindowSource: resolved.source,
          };
        }
        return parsed;
      } catch {
        // fall through to engine+model-aware default
      }
    }
    const resolved = resolveEffectiveContextWindow({
      modelId: threadRow?.model_id,
      engine: threadRow?.engine,
    });
    return {
      ...EMPTY_CONTEXT_STATS,
      contextWindow: resolved.contextWindow,
      contextWindowSource: resolved.source,
    };
  }

  clearContextStats(threadId: string): void {
    this.stmt("DELETE FROM thread_context_stats WHERE thread_id = ?").run(threadId);
  }

  setContextStats(threadId: string, stats: ContextStats): void {
    const now = new Date().toISOString();
    this.stmt(
        "INSERT OR REPLACE INTO thread_context_stats (thread_id, context_json, updated_at) VALUES (?, ?, ?)",
      )
      .run(threadId, JSON.stringify(stats), now);
  }

  // --- Pending UI Requests ---

  savePendingRequest(req: PendingUiRequest): void {
    this.stmt(
        `INSERT OR REPLACE INTO pending_requests (
          id, thread_id, method, title, message, options_json, fields_json, auto_review_json, placeholder, prefill, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        req.id,
        req.threadId,
        req.method,
        req.title,
        req.message,
        JSON.stringify(req.options),
        req.fields && req.fields.length > 0 ? JSON.stringify(req.fields) : null,
        req.autoReview ? JSON.stringify(req.autoReview) : null,
        req.placeholder,
        req.prefill,
        req.createdAt,
      );
  }

  /**
   * 返回当前队首待处理请求（FIFO：created_at ASC, rowid ASC）。
   * 必须与 AgySessionManager.advancePendingUiRequest 的推进顺序一致：
   * Android 聊天卡片同时被 ThreadSummary.pendingRequest 与 WS `ui.request` 更新，二者指向不同卡片会闪烁/跳变。
   */
  getLatestPendingRequest(threadId: string): PendingUiRequest | null {
    const row = this.stmt(
        "SELECT id, thread_id, method, title, message, options_json, fields_json, auto_review_json, placeholder, prefill, created_at FROM pending_requests WHERE thread_id = ? ORDER BY created_at ASC, rowid ASC LIMIT 1",
      )
      .get(threadId) as
      | {
          id: string;
          thread_id: string;
          method: PendingUiRequest["method"];
          title: string;
          message: string | null;
          options_json: string;
          fields_json: string | null;
          auto_review_json: string | null;
          placeholder: string | null;
          prefill: string | null;
          created_at: string;
        }
      | undefined;
    if (!row) return null;
    const fields = parseJsonSafe<PendingUiFormField[] | undefined>(row.fields_json, undefined);
    const autoReview = parseJsonSafe<PendingUiAutoReview | null>(row.auto_review_json, null);
    return {
      id: row.id,
      threadId: row.thread_id,
      method: row.method,
      title: row.title,
      message: row.message,
      options: parseJsonSafe<string[]>(row.options_json, []),
      ...(fields && fields.length > 0 ? { fields } : {}),
      ...(autoReview ? { autoReview } : {}),
      placeholder: row.placeholder,
      prefill: row.prefill,
      createdAt: row.created_at,
    };
  }

  private loadEarliestPendingRequestsByThread(): Map<string, PendingUiRequest> {
    const rows = this.stmt(
        "SELECT id, thread_id, method, title, message, options_json, fields_json, auto_review_json, placeholder, prefill, created_at FROM pending_requests ORDER BY created_at ASC, rowid ASC",
      )
      .all() as Array<{
      id: string;
      thread_id: string;
      method: PendingUiRequest["method"];
      title: string;
      message: string | null;
      options_json: string;
      fields_json: string | null;
      auto_review_json: string | null;
      placeholder: string | null;
      prefill: string | null;
      created_at: string;
    }>;
    const out = new Map<string, PendingUiRequest>();
    for (const row of rows) {
      if (out.has(row.thread_id)) continue;
      const fields = parseJsonSafe<PendingUiFormField[] | undefined>(row.fields_json, undefined);
      const autoReview = parseJsonSafe<PendingUiAutoReview | null>(row.auto_review_json, null);
      out.set(row.thread_id, {
        id: row.id,
        threadId: row.thread_id,
        method: row.method,
        title: row.title,
        message: row.message,
        options: parseJsonSafe<string[]>(row.options_json, []),
        ...(fields && fields.length > 0 ? { fields } : {}),
        ...(autoReview ? { autoReview } : {}),
        placeholder: row.placeholder,
        prefill: row.prefill,
        createdAt: row.created_at,
      });
    }
    return out;
  }

  listPendingRequests(threadId: string): PendingUiRequest[] {
    const rows = this.stmt(
        "SELECT id, thread_id, method, title, message, options_json, fields_json, auto_review_json, placeholder, prefill, created_at FROM pending_requests WHERE thread_id = ? ORDER BY created_at ASC, rowid ASC",
      )
      .all(threadId) as Array<{
      id: string;
      thread_id: string;
      method: PendingUiRequest["method"];
      title: string;
      message: string | null;
      options_json: string;
      fields_json: string | null;
      auto_review_json: string | null;
      placeholder: string | null;
      prefill: string | null;
      created_at: string;
    }>;
    return rows.map((row) => {
      const fields = parseJsonSafe<PendingUiFormField[] | undefined>(row.fields_json, undefined);
      const autoReview = parseJsonSafe<PendingUiAutoReview | null>(row.auto_review_json, null);
      return {
        id: row.id,
        threadId: row.thread_id,
        method: row.method,
        title: row.title,
        message: row.message,
        options: parseJsonSafe<string[]>(row.options_json, []),
        ...(fields && fields.length > 0 ? { fields } : {}),
        ...(autoReview ? { autoReview } : {}),
        placeholder: row.placeholder,
        prefill: row.prefill,
        createdAt: row.created_at,
      };
    });
  }

  deletePendingRequest(id: string): void {
    this.stmt("DELETE FROM pending_requests WHERE id = ?").run(id);
  }

  clearPendingRequestsForThread(threadId: string): void {
    this.stmt("DELETE FROM pending_requests WHERE thread_id = ?").run(threadId);
  }

  // --- Attachments ---

  saveAttachment(att: AttachmentRef): void {
    this.stmt(
        "INSERT INTO attachments (id, name, mime_type, size_bytes, path, created_at) VALUES (?, ?, ?, ?, ?, ?)",
      )
      .run(att.id, att.name, att.mimeType, att.sizeBytes, att.path, new Date().toISOString());
  }

  getAttachment(id: string): AttachmentRef | null {
    const row = this.stmt("SELECT id, name, mime_type, size_bytes, path FROM attachments WHERE id = ?")
      .get(id) as
      | { id: string; name: string; mime_type: string; size_bytes: number; path: string }
      | undefined;
    if (!row) return null;
    return {
      id: row.id,
      name: row.name,
      mimeType: row.mime_type,
      sizeBytes: row.size_bytes,
      path: row.path,
    };
  }

  /**
   * Look up a synthesized attachment ref stored inside `messages.attachments_json`
   * (e.g. `hub-att-*` media projected from Antigravity Hub trajectories).
   */
  findMessageAttachment(id: string, threadId?: string | null): AttachmentRef | null {
    const trimmedId = id.trim();
    if (!trimmedId) return null;
    const escaped = trimmedId.replace(/[\\%_]/g, "\\$&");
    const likePattern = `%${escaped}%`;

    const scanRows = (rows: Array<{ attachments_json: string }>): AttachmentRef | null => {
      for (const row of rows) {
        let parsed: unknown;
        try {
          parsed = JSON.parse(row.attachments_json);
        } catch {
          continue;
        }
        if (!Array.isArray(parsed)) continue;
        for (const item of parsed) {
          if (item && typeof item === "object" && (item as AttachmentRef).id === trimmedId) {
            return item as AttachmentRef;
          }
        }
      }
      return null;
    };

    const trimmedThreadId = threadId?.trim();
    if (trimmedThreadId) {
      const scoped = this.stmt(
        "SELECT attachments_json FROM messages WHERE thread_id = ? AND attachments_json LIKE ? ESCAPE '\\' ORDER BY created_at DESC LIMIT 25",
      ).all(trimmedThreadId, likePattern) as Array<{ attachments_json: string }>;
      const hit = scanRows(scoped);
      if (hit) return hit;
    }

    const globalRows = this.stmt(
      "SELECT attachments_json FROM messages WHERE attachments_json LIKE ? ESCAPE '\\' ORDER BY created_at DESC LIMIT 40",
    ).all(likePattern) as Array<{ attachments_json: string }>;
    return scanRows(globalRows);
  }

  resetStaleRunningThreads(): void {
    const now = new Date().toISOString();
    this.stmt(
        "UPDATE threads SET status = 'interrupted', is_compacting = 0, running_started_at = NULL, updated_at = ? WHERE status IN ('running', 'waiting') OR is_compacting = 1",
      )
      .run(now);
    this.stmt("DELETE FROM pending_requests").run();
  }

  // --- Agent Channels ---

  listChannels(): ChannelRecord[] {
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const rows = this.stmt("SELECT * FROM channels ORDER BY sort_order ASC, created_at ASC")
      .all() as unknown as ChannelRow[];
    return rows.map(mapChannelRow);
  }

  getChannel(id: string): ChannelRecord | null {
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const row = this.stmt("SELECT * FROM channels WHERE id = ?")
      .get(id) as unknown as ChannelRow | undefined;
    return row ? mapChannelRow(row) : null;
  }

  getDefaultChannel(): ChannelRecord | null {
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const def = this.stmt("SELECT * FROM channels WHERE is_default = 1 AND enabled = 1 LIMIT 1")
      .get() as unknown as ChannelRow | undefined;
    if (def) return mapChannelRow(def);
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const fallback = this.stmt("SELECT * FROM channels WHERE enabled = 1 ORDER BY sort_order ASC, created_at ASC LIMIT 1")
      .get() as unknown as ChannelRow | undefined;
    return fallback ? mapChannelRow(fallback) : null;
  }

  seedBuiltinChannels(defaults: readonly ChannelRecord[]): void {
    const insertStmt = this.stmt(
      `INSERT INTO channels (
        id, driver, name, description, enabled, is_default, is_builtin, sort_order,
        config_json, capabilities_json, last_probe_json, created_at, updated_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    const existsStmt = this.stmt(
      "SELECT id, description, is_builtin FROM channels WHERE id = ?",
    );
    const syncBuiltinCapsStmt = this.stmt(
      "UPDATE channels SET capabilities_json = ? WHERE id = ? AND is_builtin = 1",
    );
    const syncBuiltinDescStmt = this.stmt(
      "UPDATE channels SET description = ? WHERE id = ? AND is_builtin = 1",
    );
    const LEGACY_AGY_DESC = "本机 agy ACP 引擎：多账号调度、内置 Gemini / Claude / GPT-OSS";

    for (const ch of defaults) {
      const exists = existsStmt.get(ch.id) as
        | { id: string; description: string; is_builtin: number }
        | undefined;
      if (!exists) {
        insertStmt.run(
          ch.id,
          ch.driver,
          ch.name,
          ch.description,
          ch.enabled ? 1 : 0,
          ch.isDefault ? 1 : 0,
          ch.isBuiltin ? 1 : 0,
          ch.sortOrder,
          JSON.stringify(ch.config),
          JSON.stringify(ch.capabilities),
          ch.lastProbe ? JSON.stringify(ch.lastProbe) : null,
          ch.createdAt,
          ch.updatedAt,
        );
      } else if (exists.is_builtin === 1) {
        // 内置渠道能力由驱动代码定义，升级后自动同步（避免旧库滞留过时的 multiAccount/compact 标记）
        syncBuiltinCapsStmt.run(JSON.stringify(ch.capabilities), ch.id);
        if (ch.id === "agy" && exists.description === LEGACY_AGY_DESC) {
          syncBuiltinDescStmt.run(ch.description, ch.id);
        }
      }
    }

    const activeDefault = this.stmt("SELECT id FROM channels WHERE is_default = 1 AND enabled = 1 LIMIT 1")
      .get() as { id: string } | undefined;
    if (!activeDefault) {
      const firstEnabled = this.stmt("SELECT id FROM channels WHERE enabled = 1 ORDER BY sort_order ASC, created_at ASC LIMIT 1")
        .get() as { id: string } | undefined;
      if (firstEnabled) {
        this.sqlite.exec("UPDATE channels SET is_default = 0");
        this.stmt("UPDATE channels SET is_default = 1 WHERE id = ?").run(firstEnabled.id);
      }
    }
  }

  saveChannel(record: ChannelRecord): ChannelRecord {
    const now = new Date().toISOString();
    const existing = this.getChannel(record.id);
    if (record.isDefault) {
      this.sqlite.exec("UPDATE channels SET is_default = 0");
    }
    if (existing) {
      this.stmt(
          `UPDATE channels SET
            driver = ?, name = ?, description = ?, enabled = ?, is_default = ?,
            sort_order = ?, config_json = ?, capabilities_json = ?, updated_at = ?
           WHERE id = ?`,
        )
        .run(
          record.driver,
          record.name,
          record.description,
          record.enabled ? 1 : 0,
          record.isDefault ? 1 : 0,
          record.sortOrder,
          JSON.stringify(record.config),
          JSON.stringify(record.capabilities),
          now,
          record.id,
        );
    } else {
      this.stmt(
          `INSERT INTO channels (
            id, driver, name, description, enabled, is_default, is_builtin, sort_order,
            config_json, capabilities_json, last_probe_json, created_at, updated_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        )
        .run(
          record.id,
          record.driver,
          record.name,
          record.description,
          record.enabled ? 1 : 0,
          record.isDefault ? 1 : 0,
          record.isBuiltin ? 1 : 0,
          record.sortOrder,
          JSON.stringify(record.config),
          JSON.stringify(record.capabilities),
          record.lastProbe ? JSON.stringify(record.lastProbe) : null,
          record.createdAt || now,
          now,
        );
    }
    return this.getChannel(record.id)!;
  }

  setDefaultChannel(id: string): ChannelRecord | null {
    const existing = this.getChannel(id);
    if (!existing) return null;
    const now = new Date().toISOString();
    this.sqlite.exec("UPDATE channels SET is_default = 0");
    this.stmt("UPDATE channels SET is_default = 1, enabled = 1, updated_at = ? WHERE id = ?")
      .run(now, id);
    return this.getChannel(id);
  }

  updateChannelProbe(id: string, probe: ChannelProbeResult): void {
    this.stmt("UPDATE channels SET last_probe_json = ? WHERE id = ?")
      .run(JSON.stringify(probe), id);
  }

  deleteChannel(id: string): boolean {
    const existing = this.getChannel(id);
    if (!existing || existing.isBuiltin) return false;
    // 若已有会话关联该自定义渠道，回退到其底层驱动对应的内置渠道，避免会话变成孤儿
    this.stmt("UPDATE threads SET channel_id = engine WHERE channel_id = ?")
      .run(id);
    const res = this.stmt("DELETE FROM channels WHERE id = ? AND is_builtin = 0")
      .run(id);
    if (existing.isDefault) {
      const next = this.getDefaultChannel();
      if (next) this.setDefaultChannel(next.id);
    }
    return res.changes > 0;
  }

  // --- Page Artifacts (Kettu-style versioned interactive pages) ---

  private mapArtifactSummaryRow(row: {
    id: string;
    title: string;
    kind: string;
    thread_id: string | null;
    workspace_cwd: string | null;
    current_version: number;
    latest_note: string | null;
    size_bytes: number;
    created_at: string;
    updated_at: string;
  }): ArtifactSummary {
    const kind: ArtifactKind =
      row.kind === "markdown" || row.kind === "svg" || row.kind === "mermaid" ? row.kind : "html";
    return {
      id: row.id,
      title: row.title,
      kind,
      threadId: row.thread_id,
      workspaceCwd: row.workspace_cwd,
      currentVersion: row.current_version,
      latestNote: row.latest_note,
      sizeBytes: row.size_bytes,
      createdAt: row.created_at,
      updatedAt: row.updated_at,
    };
  }

  createArtifact(input: {
    readonly title: string;
    readonly kind?: ArtifactKind;
    readonly content: string;
    readonly note?: string | null;
    readonly threadId?: string | null;
    readonly workspaceCwd?: string | null;
  }): ArtifactDetail {
    const id = `art_${crypto.randomBytes(8).toString("hex")}`;
    const now = new Date().toISOString();
    const title = input.title.trim().slice(0, 120) || "交互页面产物";
    const kind: ArtifactKind = input.kind ?? "html";
    const note = input.note?.trim().slice(0, 200) || null;
    const sizeBytes = Buffer.byteLength(input.content, "utf8");
    const threadId = input.threadId?.trim() || null;
    let workspaceCwd = input.workspaceCwd?.trim() || null;
    if (!workspaceCwd && threadId) {
      const t = this.getThreadSummary(threadId);
      workspaceCwd = t?.worktreePath || t?.cwd || null;
    }

    this.stmt(
        `INSERT INTO artifacts (
          id, title, kind, thread_id, workspace_cwd, current_version, latest_note, size_bytes, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?)`,
      )
      .run(id, title, kind, threadId, workspaceCwd, note, sizeBytes, now, now);

    this.stmt(
      `INSERT INTO artifact_versions (artifact_id, version, content, note, size_bytes, created_at)
       VALUES (?, 1, ?, ?, ?, ?)`,
    ).run(id, encodeCompressedText(input.content), note, sizeBytes, now);

    return this.getArtifact(id)!;
  }

  listArtifacts(options?: {
    readonly workspaceCwd?: string | null;
    readonly threadId?: string | null;
    readonly query?: string | null;
    readonly limit?: number;
  }): ArtifactSummary[] {
    const clauses: string[] = ["deleted_at IS NULL"];
    const params: Array<string | number> = [];

    if (options?.threadId?.trim()) {
      clauses.push("thread_id = ?");
      params.push(options.threadId.trim());
    } else if (options?.workspaceCwd?.trim()) {
      clauses.push("workspace_cwd = ?");
      params.push(options.workspaceCwd.trim());
    }

    if (options?.query?.trim()) {
      clauses.push("(LOWER(title) LIKE ? OR LOWER(COALESCE(latest_note, '')) LIKE ?)");
      const pattern = `%${options.query.trim().toLowerCase()}%`;
      params.push(pattern, pattern);
    }

    const limit = Math.max(1, Math.min(200, options?.limit ?? 100));
    params.push(limit);

    const rows = this.sqlite
      .prepare(
        `SELECT id, title, kind, thread_id, workspace_cwd, current_version, latest_note, size_bytes, created_at, updated_at
         FROM artifacts
         WHERE ${clauses.join(" AND ")}
         ORDER BY updated_at DESC
         LIMIT ?`,
      )
      .all(...params) as Array<{
      id: string;
      title: string;
      kind: string;
      thread_id: string | null;
      workspace_cwd: string | null;
      current_version: number;
      latest_note: string | null;
      size_bytes: number;
      created_at: string;
      updated_at: string;
    }>;

    return rows.map((r) => this.mapArtifactSummaryRow(r));
  }

  getArtifact(id: string, requestedVersion?: number): ArtifactDetail | null {
    const row = this.stmt(
        `SELECT id, title, kind, thread_id, workspace_cwd, current_version, latest_note, size_bytes, created_at, updated_at
         FROM artifacts WHERE id = ? AND deleted_at IS NULL`,
      )
      .get(id) as
      | {
          id: string;
          title: string;
          kind: string;
          thread_id: string | null;
          workspace_cwd: string | null;
          current_version: number;
          latest_note: string | null;
          size_bytes: number;
          created_at: string;
          updated_at: string;
        }
      | undefined;
    if (!row) return null;

    const versionsRows = this.stmt(
        `SELECT version, note, size_bytes, created_at
         FROM artifact_versions
         WHERE artifact_id = ?
         ORDER BY version DESC`,
      )
      .all(id) as Array<{ version: number; note: string | null; size_bytes: number; created_at: string }>;

    const targetVersion =
      typeof requestedVersion === "number" && Number.isFinite(requestedVersion) && requestedVersion >= 1
        ? Math.floor(requestedVersion)
        : row.current_version;

    const verRow = this.stmt(
      `SELECT version, content, note, size_bytes, created_at
       FROM artifact_versions
       WHERE artifact_id = ? AND version = ?`,
    ).get(id, targetVersion) as
      | { version: number; content: StoredTextColumn; note: string | null; size_bytes: number; created_at: string }
      | undefined;

    if (!verRow) return null;

    const versions: ArtifactVersionMeta[] = versionsRows.map((v) => ({
      version: v.version,
      note: v.note,
      sizeBytes: v.size_bytes,
      createdAt: v.created_at,
    }));

    return {
      ...this.mapArtifactSummaryRow(row),
      version: verRow.version,
      content: decodeCompressedText(verRow.content),
      note: verRow.note,
      versions,
    };
  }

  updateArtifact(
    id: string,
    patch: {
      readonly title?: string;
      readonly content?: string;
      readonly note?: string | null;
      readonly baseVersion?: number;
    },
  ): ArtifactDetail {
    const current = this.getArtifact(id);
    if (!current) {
      throw new Error("NOT_FOUND:产物不存在");
    }
    if (
      typeof patch.baseVersion === "number" &&
      Number.isFinite(patch.baseVersion) &&
      patch.baseVersion !== current.currentVersion
    ) {
      throw new Error(`CONFLICT:产物已更新到 v${current.currentVersion}，请重新读取后再修改`);
    }

    const now = new Date().toISOString();
    const nextTitle = patch.title?.trim() ? patch.title.trim().slice(0, 120) : current.title;

    if (typeof patch.content === "string") {
      const nextVersion = current.currentVersion + 1;
      const nextNote = patch.note?.trim() ? patch.note.trim().slice(0, 200) : null;
      const sizeBytes = Buffer.byteLength(patch.content, "utf8");
      this.stmt(
        `INSERT INTO artifact_versions (artifact_id, version, content, note, size_bytes, created_at)
         VALUES (?, ?, ?, ?, ?, ?)`,
      ).run(id, nextVersion, encodeCompressedText(patch.content), nextNote, sizeBytes, now);

      this.stmt(
          `UPDATE artifacts
           SET title = ?, current_version = ?, latest_note = ?, size_bytes = ?, updated_at = ?
           WHERE id = ?`,
        )
        .run(nextTitle, nextVersion, nextNote, sizeBytes, now, id);
    } else if (nextTitle !== current.title) {
      this.stmt("UPDATE artifacts SET title = ?, updated_at = ? WHERE id = ?")
        .run(nextTitle, now, id);
    }

    return this.getArtifact(id)!;
  }

  restoreArtifactVersion(id: string, targetVersion: number): ArtifactDetail | null {
    const target = this.getArtifact(id, targetVersion);
    if (!target) return null;
    return this.updateArtifact(id, {
      content: target.content,
      note: `恢复自 v${targetVersion}`,
    });
  }

  deleteArtifact(id: string): boolean {
    const now = new Date().toISOString();
    const res = this.stmt("UPDATE artifacts SET deleted_at = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL")
      .run(now, now, id);
    return res.changes > 0;
  }

  // --- 外部会话接力 & 全引擎用量写入 ---

  findThreadByExternalSession(engine: "claude" | "codex" | "agy", externalId: string): ThreadSummary | null {
    const clean = externalId.trim();
    if (!clean) return null;
    const row =
      engine === "agy"
        ? (this.stmt("SELECT id FROM threads WHERE LOWER(agy_session_id) = LOWER(?) LIMIT 1")
            .get(clean) as { id: string } | undefined)
        : (this.stmt("SELECT id FROM threads WHERE engine = ? AND harness_session_id = ? LIMIT 1")
            .get(engine, clean) as { id: string } | undefined);
    return row ? this.getThreadSummary(row.id) : null;
  }

  upsertExternalUsageLedgerEntries(
    rows: readonly ExternalUsageLedgerRowInput[],
    cursor: { readonly filePath: string; readonly source: string; readonly size: number; readonly mtimeNs: string },
  ): void {
    const now = new Date().toISOString();
    const stmt = this.stmt(
      `INSERT OR REPLACE INTO usage_ledger (
        message_id, source, agy_session_id, thread_id, thread_title, project_id, provider, engine, model_id, agy_account,
        input_tokens, cached_tokens, cache_write_tokens, thinking_tokens, response_tokens, output_tokens,
        reported_cost_usd, effective_cost_usd, api_paid_cost_usd, subscription_cost_usd,
        input_cost_usd, cache_read_cost_usd, cache_write_cost_usd, output_cost_usd, cache_saved_usd,
        input_per_million, cache_read_per_million, cache_write_per_million, output_per_million,
        pricing_known, is_subscription, created_at
      ) VALUES (?, ?, NULL, ?, ?, NULL, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    const cursorStmt = this.stmt(
      `INSERT OR REPLACE INTO usage_scan_cursors (file_path, source, size, mtime_ns, synced_at)
       VALUES (?, ?, ?, ?, ?)`,
    );
    this.sqlite.exec("BEGIN");
    try {
      for (const r of rows) {
        const cb = computeMessageCostBreakdown({
          engine: r.engine,
          provider: r.provider,
          modelId: r.modelId,
          inputTokens: r.inputTokens,
          cachedTokens: r.cachedTokens,
          cacheWriteTokens: r.cacheWriteTokens,
          outputTokens: r.outputTokens,
          reportedCostUsd: 0,
        });
        const pricing = cb.pricing;
        stmt.run(
          r.messageId,
          r.source,
          `${r.engine}:${r.externalSessionId}`,
          r.threadTitle || `${r.engine.toUpperCase()} ${r.externalSessionId.slice(0, 8)}`,
          r.provider,
          r.engine,
          r.modelId,
          r.inputTokens,
          r.cachedTokens,
          r.cacheWriteTokens,
          r.thinkingTokens,
          r.responseTokens,
          r.outputTokens,
          cb.effectiveCostUsd,
          cb.apiPaidCostUsd,
          cb.subscriptionCostUsd,
          cb.inputCostUsd,
          cb.cacheReadCostUsd,
          cb.cacheWriteCostUsd,
          cb.outputCostUsd,
          cb.cacheSavedUsd,
          pricing?.inputPerMillion ?? 0,
          pricing?.cacheReadPerMillion ?? 0,
          pricing?.cacheWritePerMillion ?? 0,
          pricing?.outputPerMillion ?? 0,
          pricing ? 1 : 0,
          cb.isSubscription ? 1 : 0,
          r.createdAt,
        );
      }
      cursorStmt.run(cursor.filePath, cursor.source, cursor.size, cursor.mtimeNs, now);
      this.sqlite.exec("COMMIT");
    } catch (err) {
      this.sqlite.exec("ROLLBACK");
      throw err;
    }
  }

  // --- 定时巡检任务（ScheduledTaskService） ---

  private mapScheduledTaskRow(row: Record<string, unknown>): ScheduledTaskRecord {
    return {
      id: String(row.id),
      name: String(row.name),
      projectId: (row.project_id as string | null) ?? null,
      cwd: String(row.cwd),
      cronExpr: String(row.cron_expr),
      actionType: row.action_type === "prompt" ? "prompt" : "shell",
      payload: String(row.payload),
      enabled: Number(row.enabled) !== 0,
      notifyMode:
        row.notify_mode === "always" || row.notify_mode === "never" ? row.notify_mode : "on_error",
      threadId: (row.thread_id as string | null) ?? null,
      lastRunAt: (row.last_run_at as string | null) ?? null,
      lastStatus:
        row.last_status === "running" || row.last_status === "success" || row.last_status === "failed"
          ? row.last_status
          : "idle",
      lastSummary: (row.last_summary as string | null) ?? null,
      nextRunAt: (row.next_run_at as string | null) ?? null,
      createdAt: String(row.created_at),
      updatedAt: String(row.updated_at),
    };
  }

  listScheduledTasks(): ScheduledTaskRecord[] {
    const rows = this.stmt("SELECT * FROM scheduled_tasks ORDER BY created_at DESC")
      .all() as Record<string, unknown>[];
    return rows.map((r) => this.mapScheduledTaskRow(r));
  }

  getScheduledTask(id: string): ScheduledTaskRecord | null {
    const row = this.stmt("SELECT * FROM scheduled_tasks WHERE id = ?")
      .get(id) as Record<string, unknown> | undefined;
    return row ? this.mapScheduledTaskRow(row) : null;
  }

  createScheduledTask(input: {
    readonly name: string;
    readonly projectId?: string | null;
    readonly cwd: string;
    readonly cronExpr: string;
    readonly actionType: "shell" | "prompt";
    readonly payload: string;
    readonly enabled?: boolean;
    readonly notifyMode?: "always" | "on_error" | "never";
    readonly nextRunAt?: string | null;
  }): ScheduledTaskRecord {
    const id = `task_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const now = new Date().toISOString();
    this.stmt(
        `INSERT INTO scheduled_tasks (
          id, name, project_id, cwd, cron_expr, action_type, payload, enabled, notify_mode,
          thread_id, last_run_at, last_status, last_summary, next_run_at, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, 'idle', NULL, ?, ?, ?)`,
      )
      .run(
        id,
        input.name.trim(),
        input.projectId ?? null,
        input.cwd.trim(),
        input.cronExpr.trim(),
        input.actionType,
        input.payload.trim(),
        input.enabled === false ? 0 : 1,
        input.notifyMode ?? "on_error",
        input.nextRunAt ?? null,
        now,
        now,
      );
    return this.getScheduledTask(id)!;
  }

  updateScheduledTask(
    id: string,
    patch: {
      readonly name?: string;
      readonly projectId?: string | null;
      readonly cwd?: string;
      readonly cronExpr?: string;
      readonly actionType?: "shell" | "prompt";
      readonly payload?: string;
      readonly enabled?: boolean;
      readonly notifyMode?: "always" | "on_error" | "never";
      readonly threadId?: string | null;
      readonly lastRunAt?: string | null;
      readonly lastStatus?: "idle" | "running" | "success" | "failed";
      readonly lastSummary?: string | null;
      readonly nextRunAt?: string | null;
    },
  ): ScheduledTaskRecord | null {
    const current = this.getScheduledTask(id);
    if (!current) return null;
    const now = new Date().toISOString();
    this.stmt(
        `UPDATE scheduled_tasks
         SET name = ?, project_id = ?, cwd = ?, cron_expr = ?, action_type = ?, payload = ?,
             enabled = ?, notify_mode = ?, thread_id = ?, last_run_at = ?, last_status = ?,
             last_summary = ?, next_run_at = ?, updated_at = ?
         WHERE id = ?`,
      )
      .run(
        patch.name !== undefined ? patch.name.trim() : current.name,
        patch.projectId !== undefined ? patch.projectId : current.projectId,
        patch.cwd !== undefined ? patch.cwd.trim() : current.cwd,
        patch.cronExpr !== undefined ? patch.cronExpr.trim() : current.cronExpr,
        patch.actionType !== undefined ? patch.actionType : current.actionType,
        patch.payload !== undefined ? patch.payload.trim() : current.payload,
        patch.enabled !== undefined ? (patch.enabled ? 1 : 0) : current.enabled ? 1 : 0,
        patch.notifyMode !== undefined ? patch.notifyMode : current.notifyMode,
        patch.threadId !== undefined ? patch.threadId : current.threadId,
        patch.lastRunAt !== undefined ? patch.lastRunAt : current.lastRunAt,
        patch.lastStatus !== undefined ? patch.lastStatus : current.lastStatus,
        patch.lastSummary !== undefined ? patch.lastSummary : current.lastSummary,
        patch.nextRunAt !== undefined ? patch.nextRunAt : current.nextRunAt,
        now,
        id,
      );
    return this.getScheduledTask(id);
  }

  deleteScheduledTask(id: string): boolean {
    const res = this.stmt("DELETE FROM scheduled_tasks WHERE id = ?").run(id);
    return res.changes > 0;
  }

  recordScheduledTaskRunStart(taskId: string): ScheduledTaskRunRecord {
    const id = `run_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const now = new Date().toISOString();
    this.stmt(
        `INSERT INTO scheduled_task_runs (id, task_id, status, exit_code, output, started_at, finished_at, duration_ms)
         VALUES (?, ?, 'running', NULL, '', ?, NULL, NULL)`,
      )
      .run(id, taskId, now);
    this.updateScheduledTask(taskId, { lastRunAt: now, lastStatus: "running" });
    return {
      id,
      taskId,
      status: "running",
      exitCode: null,
      output: "",
      startedAt: now,
      finishedAt: null,
      durationMs: null,
    };
  }

  finishScheduledTaskRun(input: {
    readonly runId: string;
    readonly taskId: string;
    readonly status: "success" | "failed";
    readonly exitCode: number | null;
    readonly output: string;
    readonly summary: string;
    readonly durationMs: number;
    readonly nextRunAt?: string | null;
  }): void {
    const now = new Date().toISOString();
    this.stmt(
        `UPDATE scheduled_task_runs
         SET status = ?, exit_code = ?, output = ?, finished_at = ?, duration_ms = ?
         WHERE id = ?`,
      )
      .run(input.status, input.exitCode, input.output.slice(0, 24_000), now, input.durationMs, input.runId);
    // 仅保留最近 30 条运行记录避免库膨胀
    this.stmt(
        `DELETE FROM scheduled_task_runs
         WHERE task_id = ? AND id NOT IN (
           SELECT id FROM scheduled_task_runs WHERE task_id = ? ORDER BY started_at DESC LIMIT 30
         )`,
      )
      .run(input.taskId, input.taskId);
    this.updateScheduledTask(input.taskId, {
      lastStatus: input.status,
      lastSummary: input.summary.slice(0, 400),
      ...(input.nextRunAt !== undefined ? { nextRunAt: input.nextRunAt } : {}),
    });
  }

  listScheduledTaskRuns(taskId: string, limit = 15): ScheduledTaskRunRecord[] {
    const clamped = Math.max(1, Math.min(50, Math.trunc(limit) || 15));
    const rows = this.stmt("SELECT * FROM scheduled_task_runs WHERE task_id = ? ORDER BY started_at DESC LIMIT ?")
      .all(taskId, clamped) as Record<string, unknown>[];
    return rows.map((r) => ({
      id: String(r.id),
      taskId: String(r.task_id),
      status: r.status === "success" || r.status === "failed" ? r.status : "running",
      exitCode: typeof r.exit_code === "number" ? r.exit_code : null,
      output: String(r.output ?? ""),
      startedAt: String(r.started_at),
      finishedAt: (r.finished_at as string | null) ?? null,
      durationMs: typeof r.duration_ms === "number" ? r.duration_ms : null,
    }));
  }

  // --- Turn Checkpoints (P2-1) ---

  private mapCheckpointRow(r: Record<string, unknown>): TurnCheckpointRecord {
    const rawKind = String(r.kind ?? "turn");
    const kind: TurnCheckpointKind =
      rawKind === "manual" || rawKind === "safety" ? rawKind : "turn";
    return {
      id: String(r.id),
      threadId: String(r.thread_id),
      messageId: (r.message_id as string | null) ?? null,
      seq: Number(r.seq ?? 0),
      label: String(r.label ?? ""),
      kind,
      treeSha: String(r.tree_sha ?? ""),
      baseHead: (r.base_head as string | null) ?? null,
      branch: (r.branch as string | null) ?? null,
      fileCount: Number(r.file_count ?? 0),
      createdAt: String(r.created_at),
    };
  }

  createTurnCheckpoint(input: {
    readonly id?: string;
    readonly threadId: string;
    readonly messageId?: string | null;
    readonly label: string;
    readonly kind?: TurnCheckpointKind;
    readonly treeSha: string;
    readonly baseHead?: string | null;
    readonly branch?: string | null;
    readonly fileCount?: number;
  }): TurnCheckpointRecord {
    const id = input.id ?? `chk_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const now = new Date().toISOString();
    const maxRow = this.stmt("SELECT COALESCE(MAX(seq), 0) AS max_seq FROM turn_checkpoints WHERE thread_id = ?")
      .get(input.threadId) as { max_seq?: number } | undefined;
    const seq = Number(maxRow?.max_seq ?? 0) + 1;
    this.stmt(
        `INSERT INTO turn_checkpoints (
          id, thread_id, message_id, seq, label, kind, tree_sha, base_head, branch, file_count, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        id,
        input.threadId,
        input.messageId ?? null,
        seq,
        input.label.slice(0, 160),
        input.kind ?? "turn",
        input.treeSha,
        input.baseHead ?? null,
        input.branch ?? null,
        Math.max(0, Math.trunc(input.fileCount ?? 0)),
        now,
      );
    return this.getTurnCheckpoint(id)!;
  }

  linkTurnCheckpointMessage(checkpointId: string, messageId: string): void {
    this.stmt("UPDATE turn_checkpoints SET message_id = ? WHERE id = ?")
      .run(messageId, checkpointId);
  }

  getTurnCheckpoint(id: string): TurnCheckpointRecord | null {
    const row = this.stmt("SELECT * FROM turn_checkpoints WHERE id = ?")
      .get(id) as Record<string, unknown> | undefined;
    return row ? this.mapCheckpointRow(row) : null;
  }

  listTurnCheckpoints(threadId: string, limit = 50): TurnCheckpointRecord[] {
    const clamped = Math.max(1, Math.min(100, Math.trunc(limit) || 50));
    const rows = this.stmt("SELECT * FROM turn_checkpoints WHERE thread_id = ? ORDER BY seq DESC LIMIT ?")
      .all(threadId, clamped) as Record<string, unknown>[];
    return rows.map((r) => this.mapCheckpointRow(r));
  }

  pruneTurnCheckpoints(threadId: string, maxKeep = 60): TurnCheckpointRecord[] {
    const keep = Math.max(5, Math.min(200, Math.trunc(maxKeep) || 60));
    const stale = this.stmt(
        `SELECT * FROM turn_checkpoints
         WHERE thread_id = ? AND id NOT IN (
           SELECT id FROM turn_checkpoints WHERE thread_id = ? ORDER BY seq DESC LIMIT ?
         )`,
      )
      .all(threadId, threadId, keep) as Record<string, unknown>[];
    if (stale.length === 0) return [];
    const mapped = stale.map((r) => this.mapCheckpointRow(r));
    const del = this.stmt("DELETE FROM turn_checkpoints WHERE id = ?");
    for (const item of mapped) {
      del.run(item.id);
    }
    return mapped;
  }

  deleteTurnCheckpoint(id: string): boolean {
    const res = this.stmt("DELETE FROM turn_checkpoints WHERE id = ?").run(id);
    return res.changes > 0;
  }

  // --- Queued Messages (P2-2) ---

  private mapQueuedMessageRow(r: Record<string, unknown>): QueuedMessageRecord {
    const rawMode = String(r.mode ?? "follow_up");
    const mode: "auto" | "steer" | "follow_up" =
      rawMode === "auto" || rawMode === "steer" ? rawMode : "follow_up";
    const attachmentIds = parseJsonSafe<string[]>(
      typeof r.attachment_ids_json === "string" ? r.attachment_ids_json : null,
      [],
    ).filter((id): id is string => typeof id === "string" && id.trim().length > 0);
    return {
      id: String(r.id),
      threadId: String(r.thread_id),
      text: String(r.text ?? ""),
      mode,
      attachmentIds,
      position: Number(r.position ?? 0),
      createdAt: String(r.created_at),
    };
  }

  listQueuedMessages(threadId: string): QueuedMessageRecord[] {
    const rows = this.stmt("SELECT * FROM queued_messages WHERE thread_id = ? ORDER BY position ASC, created_at ASC")
      .all(threadId) as Record<string, unknown>[];
    return rows.map((r) => this.mapQueuedMessageRow(r));
  }

  getQueuedMessage(id: string): QueuedMessageRecord | null {
    const row = this.stmt("SELECT * FROM queued_messages WHERE id = ?")
      .get(id) as Record<string, unknown> | undefined;
    return row ? this.mapQueuedMessageRow(row) : null;
  }

  enqueueMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode?: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): QueuedMessageRecord {
    const id = `qmsg_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`;
    const now = new Date().toISOString();
    const maxRow = this.stmt("SELECT COALESCE(MAX(position), 0) AS max_pos FROM queued_messages WHERE thread_id = ?")
      .get(input.threadId) as { max_pos?: number } | undefined;
    const position = Number(maxRow?.max_pos ?? 0) + 1;
    const attachments = (input.attachmentIds ?? []).filter((s) => typeof s === "string" && s.trim().length > 0);
    this.stmt(
        `INSERT INTO queued_messages (id, thread_id, text, mode, attachment_ids_json, position, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        id,
        input.threadId,
        input.text,
        input.mode ?? "follow_up",
        JSON.stringify(attachments),
        position,
        now,
      );
    return this.getQueuedMessage(id)!;
  }

  dequeueNextMessage(threadId: string): QueuedMessageRecord | null {
    const row = this.stmt("SELECT * FROM queued_messages WHERE thread_id = ? ORDER BY position ASC, created_at ASC LIMIT 1")
      .get(threadId) as Record<string, unknown> | undefined;
    if (!row) return null;
    const item = this.mapQueuedMessageRow(row);
    const res = this.stmt("DELETE FROM queued_messages WHERE id = ?").run(item.id);
    return res.changes > 0 ? item : null;
  }

  deleteQueuedMessage(threadId: string, itemId: string): boolean {
    const res = this.stmt("DELETE FROM queued_messages WHERE thread_id = ? AND id = ?")
      .run(threadId, itemId);
    return res.changes > 0;
  }

  updateQueuedMessage(
    threadId: string,
    itemId: string,
    patch: {
      readonly text?: string;
      readonly mode?: "auto" | "steer" | "follow_up";
    },
  ): QueuedMessageRecord | null {
    const existing = this.getQueuedMessage(itemId);
    if (!existing || existing.threadId !== threadId) return null;
    const nextText = patch.text !== undefined ? patch.text : existing.text;
    const nextMode =
      patch.mode === "auto" || patch.mode === "steer" || patch.mode === "follow_up"
        ? patch.mode
        : existing.mode;
    this.stmt("UPDATE queued_messages SET text = ?, mode = ? WHERE thread_id = ? AND id = ?")
      .run(nextText, nextMode, threadId, itemId);
    return this.getQueuedMessage(itemId);
  }

  clearQueuedMessages(threadId: string): number {
    const res = this.stmt("DELETE FROM queued_messages WHERE thread_id = ?")
      .run(threadId);
    return Number(res.changes ?? 0);
  }

  // --- Thread Fork Helper (P2-2) ---

  /**
   * 克隆原会话指定消息节点（含）之前的全部消息到新分叉会话中；
   * 刻意不写入 usage_ledger，避免分叉后重复统计历史费用。
   */
  cloneMessagesIntoThread(
    sourceThreadId: string,
    targetThreadId: string,
    upToMessageId?: string | null,
  ): ThreadMessage[] {
    const rows = this.stmt(
        `SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at, acp_message_id
         FROM messages WHERE thread_id = ? ORDER BY rowid ASC`,
      )
      .all(sourceThreadId) as MessageRow[];

    let slice = rows;
    if (upToMessageId) {
      const idx = rows.findIndex((r) => r.id === upToMessageId);
      if (idx === -1) {
        throw new Error("指定的分叉消息不存在于当前会话中");
      }
      slice = rows.slice(0, idx + 1);
    }

    const insert = this.stmt(
      `INSERT INTO messages (
        id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at, acp_message_id
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    const cloned: ThreadMessage[] = [];
    let lastAssistantPreview: string | null = null;
    for (const row of slice) {
      const newId = crypto.randomUUID();
      insert.run(
        newId,
        targetThreadId,
        row.role,
        row.text,
        row.thinking,
        row.tool_calls_json,
        row.attachments_json,
        null, // 历史消息已在原会话计费，克隆消息不再携带 usage 以防二次统计
        row.created_at,
        row.acp_message_id ?? null,
      );
      if (row.role === "assistant" && row.text.trim()) {
        lastAssistantPreview = row.text.trim().slice(0, 140);
      }
      cloned.push(
        mapMessageRow({
          ...row,
          id: newId,
          thread_id: targetThreadId,
          usage_json: null,
        }),
      );
    }
    if (lastAssistantPreview) {
      this.updateThread(targetThreadId, { latestAssistantPreview: lastAssistantPreview });
    }
    return cloned;
  }

  // --- P3-4: Global Full-Text Search across Threads, Messages (FTS5 + CJK), and Artifacts ---

  searchGlobalHistory(
    rawQuery: string,
    limit = 30,
  ): {
    readonly query: string;
    readonly total: number;
    readonly hits: ReadonlyArray<{
      readonly kind: "thread" | "message" | "artifact";
      readonly id: string;
      readonly threadId: string | null;
      readonly threadTitle: string;
      readonly projectName: string | null;
      readonly role: string | null;
      readonly artifactId: string | null;
      readonly artifactKind: string | null;
      readonly snippet: string;
      readonly timestamp: string;
    }>;
  } {
    const query = rawQuery.trim();
    if (!query) {
      return { query: "", total: 0, hits: [] };
    }
    const maxTotal = Math.max(1, Math.min(60, Math.floor(limit || 30)));
    const escapedLike = `%${query.replace(/\\/g, "\\\\").replace(/%/g, "\\%").replace(/_/g, "\\_")}%`;

    const buildSnippet = (source: string, needle: string): string => {
      const normalized = source.replace(/\s+/g, " ").trim();
      if (!normalized) return "";
      const lower = normalized.toLowerCase();
      const idx = lower.indexOf(needle.toLowerCase());
      if (idx === -1) {
        return normalized.length > 120 ? `${normalized.slice(0, 120)}…` : normalized;
      }
      const start = Math.max(0, idx - 36);
      const end = Math.min(normalized.length, idx + needle.length + 72);
      const prefix = start > 0 ? "…" : "";
      const suffix = end < normalized.length ? "…" : "";
      return `${prefix}${normalized.slice(start, end)}${suffix}`;
    };

    type SearchHit = {
      readonly kind: "thread" | "message" | "artifact";
      readonly id: string;
      readonly threadId: string | null;
      readonly threadTitle: string;
      readonly projectName: string | null;
      readonly role: string | null;
      readonly artifactId: string | null;
      readonly artifactKind: string | null;
      readonly snippet: string;
      readonly timestamp: string;
    };

    const hits: SearchHit[] = [];

    // 1. Thread titles & branch matches
    const threadLimit = Math.min(8, maxTotal);
    const threadRows = this.stmt(
        `SELECT t.id, t.title, t.branch, t.latest_assistant_preview, t.updated_at, p.name AS project_name
         FROM threads t
         LEFT JOIN projects p ON p.id = t.project_id
         WHERE t.title LIKE ? ESCAPE '\\'
            OR COALESCE(t.branch, '') LIKE ? ESCAPE '\\'
            OR COALESCE(t.latest_assistant_preview, '') LIKE ? ESCAPE '\\'
         ORDER BY t.updated_at DESC
         LIMIT ?`,
      )
      .all(escapedLike, escapedLike, escapedLike, threadLimit) as Array<{
      id: string;
      title: string;
      branch: string | null;
      latest_assistant_preview: string | null;
      updated_at: string;
      project_name: string | null;
    }>;

    for (const r of threadRows) {
      const snippetSource =
        r.latest_assistant_preview?.trim() || (r.branch ? `分支 ${r.branch}` : r.title);
      hits.push({
        kind: "thread",
        id: `thread:${r.id}`,
        threadId: r.id,
        threadTitle: r.title,
        projectName: r.project_name,
        role: null,
        artifactId: null,
        artifactKind: null,
        snippet: buildSnippet(snippetSource, query),
        timestamp: r.updated_at,
      });
    }

    // 2. Artifact title / note / latest version content matches (handles both plain TEXT and compressed BLOB rows)
    const artifactLimit = Math.min(10, Math.max(4, maxTotal - hits.length));
    type ArtifactSearchRow = {
      id: string;
      title: string;
      kind: string;
      thread_id: string | null;
      latest_note: string | null;
      updated_at: string;
      thread_title: string | null;
      project_name: string | null;
      version_content: StoredTextColumn | null;
    };
    // 限制搜索期解压的压缩产物单条大小与上限，防止全量解压数十 MB 的内嵌图库 HTML 造成内存尖峰与事件循环阻塞
    const MAX_SEARCHABLE_ARTIFACT_BLOB_BYTES = 512 * 1024;
    const artifactRows = this.stmt(
      `SELECT a.id, a.title, a.kind, a.thread_id, a.latest_note, a.updated_at,
              t.title AS thread_title, p.name AS project_name,
              CASE WHEN typeof(v.content) = 'blob' AND LENGTH(v.content) > ? THEN NULL ELSE v.content END AS version_content
       FROM artifacts a
       LEFT JOIN threads t ON t.id = a.thread_id
       LEFT JOIN projects p ON p.id = t.project_id
       LEFT JOIN artifact_versions v ON v.artifact_id = a.id AND v.version = a.current_version
       WHERE a.deleted_at IS NULL
         AND (
           a.title LIKE ? ESCAPE '\\'
           OR COALESCE(a.latest_note, '') LIKE ? ESCAPE '\\'
           OR (typeof(v.content) = 'text' AND v.content LIKE ? ESCAPE '\\')
         )
       ORDER BY a.updated_at DESC
       LIMIT ?`,
    ).all(MAX_SEARCHABLE_ARTIFACT_BLOB_BYTES, escapedLike, escapedLike, escapedLike, artifactLimit) as ArtifactSearchRow[];

    const seenArtifactIds = new Set<string>(artifactRows.map((a) => a.id));
    if (artifactRows.length < artifactLimit) {
      const needleLower = query.toLowerCase();
      const MAX_SCANNED_ARTIFACT_BLOBS = 120;
      const blobStmt = this.stmt(
        `SELECT a.id, a.title, a.kind, a.thread_id, a.latest_note, a.updated_at,
                t.title AS thread_title, p.name AS project_name,
                v.content AS version_content
         FROM artifacts a
         LEFT JOIN threads t ON t.id = a.thread_id
         LEFT JOIN projects p ON p.id = t.project_id
         LEFT JOIN artifact_versions v ON v.artifact_id = a.id AND v.version = a.current_version
         WHERE a.deleted_at IS NULL
           AND typeof(v.content) = 'blob'
           AND LENGTH(v.content) <= ?
         ORDER BY a.updated_at DESC
         LIMIT ?`,
      );
      for (const raw of blobStmt.iterate(MAX_SEARCHABLE_ARTIFACT_BLOB_BYTES, MAX_SCANNED_ARTIFACT_BLOBS)) {
        const b = raw as unknown as ArtifactSearchRow;
        if (artifactRows.length >= artifactLimit) break;
        if (seenArtifactIds.has(b.id)) continue;
        const decoded = decodeCompressedText(b.version_content);
        if (decoded.toLowerCase().includes(needleLower)) {
          seenArtifactIds.add(b.id);
          artifactRows.push({ ...b, version_content: decoded });
        }
      }
    }

    for (const a of artifactRows) {
      const decodedContent = a.version_content ? decodeCompressedText(a.version_content) : null;
      const snippetSource =
        (a.latest_note && a.latest_note.toLowerCase().includes(query.toLowerCase()) ? a.latest_note : null) ||
        (decodedContent && decodedContent.toLowerCase().includes(query.toLowerCase())
          ? decodedContent.replace(/<[^>]+>/g, " ")
          : null) ||
        a.latest_note ||
        a.title;
      hits.push({
        kind: "artifact",
        id: `artifact:${a.id}`,
        threadId: a.thread_id,
        threadTitle: a.title,
        projectName: a.project_name ?? a.thread_title,
        role: null,
        artifactId: a.id,
        artifactKind: a.kind,
        snippet: buildSnippet(snippetSource, query),
        timestamp: a.updated_at,
      });
    }

    // 3. Message full-text search: FTS5 for Latin/alphanumeric tokens + CJK-safe LIKE fallback
    const remaining = Math.max(0, maxTotal - hits.length);
    if (remaining > 0) {
      const seenMsgIds = new Set<string>();
      const hasCjk = /[\u3400-\u9fff\uf900-\ufaff]/.test(query);
      const asciiTokens = query
        .split(/\s+/)
        .map((t) => t.replace(/["'()*^~]/g, "").trim())
        .filter((t) => /^[a-zA-Z0-9_]{2,}$/.test(t));

      const pushMsgRows = (
        rows: Array<{
          id: string;
          thread_id: string;
          role: string;
          text: string;
          created_at: string;
          thread_title: string;
          project_name: string | null;
        }>,
      ) => {
        for (const m of rows) {
          if (seenMsgIds.has(m.id) || hits.length >= maxTotal) continue;
          seenMsgIds.add(m.id);
          hits.push({
            kind: "message",
            id: `msg:${m.id}`,
            threadId: m.thread_id,
            threadTitle: m.thread_title,
            projectName: m.project_name,
            role: m.role,
            artifactId: null,
            artifactKind: null,
            snippet: buildSnippet(m.text, query),
            timestamp: m.created_at,
          });
        }
      };

      if (!hasCjk && asciiTokens.length > 0 && asciiTokens.join(" ").length >= 2) {
        const ftsExpr = asciiTokens.map((t) => `"${t}"*`).join(" AND ");
        try {
          const ftsRows = this.stmt(
              `SELECT m.id, m.thread_id, m.role, m.text, m.created_at,
                      t.title AS thread_title, p.name AS project_name
               FROM messages_fts f
               JOIN messages m ON m.rowid = f.rowid
               JOIN threads t ON t.id = m.thread_id
               LEFT JOIN projects p ON p.id = t.project_id
               WHERE messages_fts MATCH ?
               ORDER BY m.created_at DESC
               LIMIT ?`,
            )
            .all(ftsExpr, remaining) as Array<{
            id: string;
            thread_id: string;
            role: string;
            text: string;
            created_at: string;
            thread_title: string;
            project_name: string | null;
          }>;
          pushMsgRows(ftsRows);
        } catch {
          // FTS5 expression fallback to LIKE below
        }
      }

      if (hits.length < maxTotal) {
        const likeLimit = maxTotal - hits.length;
        const likeRows = this.stmt(
            `SELECT m.id, m.thread_id, m.role, m.text, m.created_at,
                    t.title AS thread_title, p.name AS project_name
             FROM messages m
             JOIN threads t ON t.id = m.thread_id
             LEFT JOIN projects p ON p.id = t.project_id
             WHERE m.text LIKE ? ESCAPE '\\'
             ORDER BY m.created_at DESC
             LIMIT ?`,
          )
          .all(escapedLike, likeLimit + seenMsgIds.size) as Array<{
          id: string;
          thread_id: string;
          role: string;
          text: string;
          created_at: string;
          thread_title: string;
          project_name: string | null;
        }>;
        pushMsgRows(likeRows);
      }
    }

    return { query, total: hits.length, hits };
  }

  // --- Wave P2-B: PR File-level Viewed Tracking ---

  listPrViewedFiles(
    repo: string,
    prNumber: number,
  ): Array<{ readonly filePath: string; readonly headSha: string; readonly viewedAt: string }> {
    const cleanRepo = repo.trim().toLowerCase();
    if (!cleanRepo || !Number.isInteger(prNumber) || prNumber <= 0) return [];
    const rows = this.stmt(
        `SELECT file_path, head_sha, viewed_at
         FROM pr_viewed_files
         WHERE repo = ? AND pr_number = ?
         ORDER BY file_path ASC`,
      )
      .all(cleanRepo, prNumber) as Array<{ file_path: string; head_sha: string; viewed_at: string }>;
    return rows.map((r) => ({
      filePath: r.file_path,
      headSha: r.head_sha,
      viewedAt: r.viewed_at,
    }));
  }

  countPrViewedFilesForRepos(repos: readonly string[]): Map<string, number> {
    const counts = new Map<string, number>();
    const unique = [...new Set(repos.map((r) => r.trim().toLowerCase()).filter(Boolean))];
    if (unique.length === 0) return counts;
    const placeholders = unique.map(() => "?").join(", ");
    const rows = this.sqlite
      .prepare(
        `SELECT repo, pr_number, COUNT(*) AS cnt
         FROM pr_viewed_files
         WHERE repo IN (${placeholders})
         GROUP BY repo, pr_number`,
      )
      .all(...unique) as Array<{ repo: string; pr_number: number; cnt: number }>;
    for (const row of rows) {
      counts.set(`${row.repo}#${row.pr_number}`, Number(row.cnt ?? 0));
    }
    return counts;
  }

  setPrFilesViewed(
    repo: string,
    prNumber: number,
    files: ReadonlyArray<{ readonly filePath: string; readonly headSha: string }>,
    viewed: boolean,
  ): void {
    const cleanRepo = repo.trim().toLowerCase();
    if (!cleanRepo || !Number.isInteger(prNumber) || prNumber <= 0 || files.length === 0) return;
    const now = new Date().toISOString();
    const upsertStmt = this.stmt(
      `INSERT INTO pr_viewed_files (repo, pr_number, file_path, head_sha, viewed_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(repo, pr_number, file_path) DO UPDATE SET
         head_sha = excluded.head_sha,
         viewed_at = excluded.viewed_at`,
    );
    const deleteStmt = this.stmt(
      `DELETE FROM pr_viewed_files WHERE repo = ? AND pr_number = ? AND file_path = ?`,
    );
    for (const f of files) {
      const fp = f.filePath.trim();
      if (!fp) continue;
      if (viewed) {
        upsertStmt.run(cleanRepo, prNumber, fp, f.headSha.trim() || "unknown", now);
      } else {
        deleteStmt.run(cleanRepo, prNumber, fp);
      }
    }
  }

  /**
   * 物理清理已软删除且超过保留期的产物（ON DELETE CASCADE 同步释放 artifact_versions 体积）。
   * 传入 olderThanDays = 0 可立即清理全部软删除产物。
   */
  purgeDeletedArtifacts(
    olderThanDays = 7,
    nowMs: number = Date.now(),
  ): { readonly purgedArtifacts: number; readonly purgedVersions: number; readonly freedBytes: number } {
    const safeDays = Math.max(0, Number.isFinite(olderThanDays) ? olderThanDays : 7);
    const cutoffIso = safeDays === 0 ? null : new Date(nowMs - safeDays * 86_400_000).toISOString();

    const statsRow = cutoffIso
      ? (this.stmt(
          `SELECT COUNT(DISTINCT a.id) AS art_cnt,
                  COUNT(v.version) AS ver_cnt,
                  COALESCE(SUM(LENGTH(v.content)), 0) AS total_bytes
           FROM artifacts a
           LEFT JOIN artifact_versions v ON v.artifact_id = a.id
           WHERE a.deleted_at IS NOT NULL AND a.deleted_at <= ?`,
        ).get(cutoffIso) as { art_cnt?: number; ver_cnt?: number; total_bytes?: number } | undefined)
      : (this.stmt(
          `SELECT COUNT(DISTINCT a.id) AS art_cnt,
                  COUNT(v.version) AS ver_cnt,
                  COALESCE(SUM(LENGTH(v.content)), 0) AS total_bytes
           FROM artifacts a
           LEFT JOIN artifact_versions v ON v.artifact_id = a.id
           WHERE a.deleted_at IS NOT NULL`,
        ).get() as { art_cnt?: number; ver_cnt?: number; total_bytes?: number } | undefined);

    const artCnt = Number(statsRow?.art_cnt ?? 0);
    if (artCnt <= 0) {
      return { purgedArtifacts: 0, purgedVersions: 0, freedBytes: 0 };
    }

    const delRes = cutoffIso
      ? this.stmt("DELETE FROM artifacts WHERE deleted_at IS NOT NULL AND deleted_at <= ?").run(cutoffIso)
      : this.stmt("DELETE FROM artifacts WHERE deleted_at IS NOT NULL").run();

    return {
      purgedArtifacts: Number(delRes.changes ?? artCnt),
      purgedVersions: Number(statsRow?.ver_cnt ?? 0),
      freedBytes: Number(statsRow?.total_bytes ?? 0),
    };
  }

  /** 清理超期的 PR 已读状态（>90 天）与陈旧的 Hub 忽略记录（>180 天）。 */
  purgeStaleMaintenanceRecords(nowMs: number = Date.now()): number {
    const cutoff90d = new Date(nowMs - 90 * 86_400_000).toISOString();
    const cutoff180d = new Date(nowMs - 180 * 86_400_000).toISOString();
    const r1 = this.stmt("DELETE FROM pr_viewed_files WHERE viewed_at <= ?").run(cutoff90d);
    const r2 = this.stmt("DELETE FROM hub_ignored_cascades WHERE created_at <= ?").run(cutoff180d);
    return Number(r1.changes ?? 0) + Number(r2.changes ?? 0);
  }

  /** 读取数据库存储健康统计（页数、空闲页、未压缩长文本、软删除产物占比、FTS5 完整性等）。 */
  getStorageStats(nowMs: number = Date.now()): DatabaseStorageStats {
    const pageCount = Number(
      (this.sqlite.prepare("PRAGMA page_count").get() as { page_count?: number } | undefined)?.page_count ?? 0,
    );
    const pageSize = Number(
      (this.sqlite.prepare("PRAGMA page_size").get() as { page_size?: number } | undefined)?.page_size ?? 4096,
    );
    const freelistCount = Number(
      (this.sqlite.prepare("PRAGMA freelist_count").get() as { freelist_count?: number } | undefined)
        ?.freelist_count ?? 0,
    );
    const msgStats = this.stmt(
      `SELECT COUNT(*) AS total,
              COALESCE(SUM(CASE WHEN typeof(tool_calls_json) = 'text' AND LENGTH(tool_calls_json) >= ? THEN 1 ELSE 0 END), 0) AS uncomp_tc,
              COALESCE(SUM(CASE WHEN typeof(thinking) = 'text' AND LENGTH(thinking) >= ? THEN 1 ELSE 0 END), 0) AS uncomp_thinking
       FROM messages`,
    ).get(COMPRESS_MIN_BYTES, COMPRESS_MIN_BYTES) as
      | { total?: number; uncomp_tc?: number; uncomp_thinking?: number }
      | undefined;

    const artStats = this.stmt(
      `SELECT COUNT(*) AS total_arts,
              COALESCE(SUM(CASE WHEN deleted_at IS NOT NULL THEN 1 ELSE 0 END), 0) AS deleted_arts
       FROM artifacts`,
    ).get() as { total_arts?: number; deleted_arts?: number } | undefined;

    const artVerStats = this.stmt(
      `SELECT COALESCE(SUM(CASE WHEN typeof(v.content) = 'text' AND LENGTH(v.content) >= ? THEN 1 ELSE 0 END), 0) AS uncomp_vers,
              COALESCE(SUM(CASE WHEN a.deleted_at IS NOT NULL THEN 1 ELSE 0 END), 0) AS del_vers,
              COALESCE(SUM(CASE WHEN a.deleted_at IS NOT NULL THEN LENGTH(v.content) ELSE 0 END), 0) AS del_bytes
       FROM artifact_versions v
       JOIN artifacts a ON a.id = v.artifact_id`,
    ).get(COMPRESS_MIN_BYTES) as
      | { uncomp_vers?: number; del_vers?: number; del_bytes?: number }
      | undefined;

    const nowIso = new Date(nowMs).toISOString();
    const pairingStats = this.stmt(
      "SELECT COUNT(*) AS stale FROM pairing_tokens WHERE used_at IS NOT NULL OR expires_at <= ?",
    ).get(nowIso) as { stale?: number } | undefined;

    const devStats = this.stmt("SELECT COUNT(*) AS cnt FROM devices").get() as { cnt?: number } | undefined;
    const ftsVersion = this.getMeta("fts5_messages_ext_v2") === "1" ? "ext-v2" : "legacy-v1";

    return {
      pageCount,
      pageSize,
      freelistCount,
      dbLogicalBytes: pageCount * pageSize,
      messageCount: Number(msgStats?.total ?? 0),
      uncompressedToolCallCount: Number(msgStats?.uncomp_tc ?? 0),
      uncompressedThinkingCount: Number(msgStats?.uncomp_thinking ?? 0),
      uncompressedArtifactVersionCount: Number(artVerStats?.uncomp_vers ?? 0),
      artifactCount: Number(artStats?.total_arts ?? 0),
      softDeletedArtifactCount: Number(artStats?.deleted_arts ?? 0),
      softDeletedArtifactVersionCount: Number(artVerStats?.del_vers ?? 0),
      softDeletedArtifactBytes: Number(artVerStats?.del_bytes ?? 0),
      stalePairingTokenCount: Number(pairingStats?.stale ?? 0),
      deviceCount: Number(devStats?.cnt ?? 0),
      ftsHealthy: this.checkMessagesFtsIntegrity(),
      ftsVersion,
    };
  }

  /**
   * 压缩存量未压缩的 messages.tool_calls_json / messages.thinking / artifact_versions.content，
   * 清理超期软删除产物、失效配对令牌与陈旧记录，校验/优化 FTS5，并执行增量回收或 VACUUM 与 WAL 截断检查点。
   */
  compactStorage(options?: {
    readonly vacuum?: boolean;
    readonly deletedArtifactRetentionDays?: number;
    readonly purgePairingTokens?: boolean;
    readonly purgeStaleRecords?: boolean;
    readonly optimizeFts?: boolean;
    readonly rebuildFts?: boolean;
    readonly nowMs?: number;
  }): StorageCompactionResult {
    const nowMs = options?.nowMs ?? Date.now();
    const readPageCount = () =>
      Number(
        (this.sqlite.prepare("PRAGMA page_count").get() as { page_count?: number } | undefined)?.page_count ?? 0,
      );
    const readFreelistCount = () =>
      Number(
        (this.sqlite.prepare("PRAGMA freelist_count").get() as { freelist_count?: number } | undefined)
          ?.freelist_count ?? 0,
      );
    const pageCountBefore = readPageCount();
    const freelistBefore = readFreelistCount();
    let compressedMessages = 0;
    let compressedThinking = 0;
    let compressedArtifacts = 0;
    let savedBytes = 0;

    const msgRows = this.stmt(
        `SELECT id, tool_calls_json FROM messages
         WHERE typeof(tool_calls_json) = 'text' AND LENGTH(tool_calls_json) >= ?`,
      )
      .all(COMPRESS_MIN_BYTES) as Array<{ id: string; tool_calls_json: string }>;

    const thinkingRows = this.stmt(
        `SELECT id, thinking FROM messages
         WHERE typeof(thinking) = 'text' AND LENGTH(thinking) >= ?`,
      )
      .all(COMPRESS_MIN_BYTES) as Array<{ id: string; thinking: string }>;

    const artRows = this.stmt(
        `SELECT artifact_id, version, content FROM artifact_versions
         WHERE typeof(content) = 'text' AND LENGTH(content) >= ?`,
      )
      .all(COMPRESS_MIN_BYTES) as Array<{ artifact_id: string; version: number; content: string }>;

    const updateMsg = this.stmt("UPDATE messages SET tool_calls_json = ? WHERE id = ?");
    const updateThinking = this.stmt("UPDATE messages SET thinking = ? WHERE id = ?");
    const updateArt = this.stmt(
      "UPDATE artifact_versions SET content = ? WHERE artifact_id = ? AND version = ?",
    );

    if (msgRows.length > 0 || thinkingRows.length > 0 || artRows.length > 0) {
      this.sqlite.exec("BEGIN IMMEDIATE;");
      try {
        for (const r of msgRows) {
          const encoded = encodeCompressedText(r.tool_calls_json);
          if (encoded instanceof Uint8Array) {
            const rawLen = Buffer.byteLength(r.tool_calls_json, "utf8");
            updateMsg.run(encoded, r.id);
            compressedMessages += 1;
            savedBytes += Math.max(0, rawLen - encoded.byteLength);
          }
        }
        for (const r of thinkingRows) {
          const encoded = encodeCompressedText(r.thinking);
          if (encoded instanceof Uint8Array) {
            const rawLen = Buffer.byteLength(r.thinking, "utf8");
            updateThinking.run(encoded, r.id);
            compressedThinking += 1;
            savedBytes += Math.max(0, rawLen - encoded.byteLength);
          }
        }
        for (const r of artRows) {
          const encoded = encodeCompressedText(r.content);
          if (encoded instanceof Uint8Array) {
            const rawLen = Buffer.byteLength(r.content, "utf8");
            updateArt.run(encoded, r.artifact_id, r.version);
            compressedArtifacts += 1;
            savedBytes += Math.max(0, rawLen - encoded.byteLength);
          }
        }
        this.sqlite.exec("COMMIT;");
      } catch (err) {
        this.sqlite.exec("ROLLBACK;");
        throw err;
      }
    }

    const retentionDays = options?.deletedArtifactRetentionDays ?? 7;
    const purgedArt =
      retentionDays >= 0
        ? this.purgeDeletedArtifacts(retentionDays, nowMs)
        : { purgedArtifacts: 0, purgedVersions: 0, freedBytes: 0 };
    savedBytes += purgedArt.freedBytes;

    const purgedPairingTokens =
      options?.purgePairingTokens === false ? 0 : this.purgeExpiredPairingTokens(1, nowMs);
    const purgedStaleRecords =
      options?.purgeStaleRecords === false ? 0 : this.purgeStaleMaintenanceRecords(nowMs);

    let ftsRebuilt = false;
    if (options?.rebuildFts === true || !this.checkMessagesFtsIntegrity()) {
      this.rebuildMessagesFts();
      ftsRebuilt = true;
    } else if (options?.optimizeFts !== false) {
      this.sqlite.exec("INSERT INTO messages_fts(messages_fts) VALUES('optimize');");
    }

    let vacuumed = false;
    if (options?.vacuum) {
      this.stmtCache.clear();
      this.sqlite.exec("VACUUM;");
      // VACUUM 后同步重建一次 FTS5（仅用 sqlite.exec，不污染刚清空的 stmtCache）
      this.sqlite.exec("INSERT INTO messages_fts(messages_fts) VALUES('rebuild');");
      vacuumed = true;
      ftsRebuilt = true;
    } else if (savedBytes > 0 || purgedArt.purgedArtifacts > 0 || readFreelistCount() > 0) {
      this.sqlite.exec("PRAGMA incremental_vacuum;");
    }
    this.sqlite.exec("PRAGMA optimize;");
    this.sqlite.exec("PRAGMA wal_checkpoint(TRUNCATE);");

    return {
      compressedMessages,
      compressedThinking,
      compressedArtifacts,
      purgedArtifacts: purgedArt.purgedArtifacts,
      purgedArtifactVersions: purgedArt.purgedVersions,
      purgedPairingTokens,
      purgedStaleRecords,
      ftsRebuilt,
      savedBytes,
      pageCountBefore,
      pageCountAfter: readPageCount(),
      freelistBefore,
      freelistAfter: readFreelistCount(),
      vacuumed,
    };
  }
}
