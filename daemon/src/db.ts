import crypto from "node:crypto";
import { DatabaseSync } from "node:sqlite";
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
  PendingUiRequest,
  ProjectRecord,
  ThinkingLevel,
  ThreadEngine,
  ThreadMessage,
  ThreadStatus,
  ThreadSummary,
  TodoItem,
  ToolCallRecord,
} from "./types.ts";
import { computeMessageCostBreakdown, resolveModelPricing } from "./modelPricing.ts";
import { resolveEffectiveContextWindow } from "./modelWindow.ts";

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

type MessageRow = {
  readonly id: string;
  readonly thread_id: string;
  readonly role: "user" | "assistant" | "system";
  readonly text: string;
  readonly thinking: string | null;
  readonly tool_calls_json: string;
  readonly attachments_json: string;
  readonly usage_json: string | null;
  readonly created_at: string;
};

function mapMessageRow(r: MessageRow): ThreadMessage {
  return {
    id: r.id,
    threadId: r.thread_id,
    role: r.role,
    text: r.text,
    thinking: r.thinking,
    toolCalls: JSON.parse(r.tool_calls_json) as ToolCallRecord[],
    attachments: JSON.parse(r.attachments_json) as AttachmentRef[],
    usage: r.usage_json ? (JSON.parse(r.usage_json) as ThreadMessage["usage"]) : null,
    createdAt: r.created_at,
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

function mapChannelRow(row: ChannelRow): ChannelRecord {
  const driver = (row.driver === "agy" ? "agy" : "pi") as ChannelDriverId;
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
      steering: driver === "pi",
      compact: driver === "pi",
      multiAccount: driver === "agy",
      apiProviders: driver === "pi",
      modes: driver === "agy",
      permissions: driver === "agy",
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
  created_at: string;
  updated_at: string;
  context_json: string | null;
}

export class KeyCodeDatabase {
  readonly sqlite: DatabaseSync;

  constructor(dbPath: string) {
    this.sqlite = new DatabaseSync(dbPath);
    this.sqlite.exec("PRAGMA journal_mode = WAL;");
    this.sqlite.exec("PRAGMA foreign_keys = ON;");
    this.migrate();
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
        pi_provider TEXT,
        pi_model_id TEXT,
        last_error TEXT,
        latest_assistant_preview TEXT,
        pinned_at TEXT,
        archived_at TEXT,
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
    this.sqlite.exec("UPDATE threads SET channel_id = engine WHERE channel_id IS NULL");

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
  }

  getOrCreateEnvironmentId(): string {
    const row = this.sqlite
      .prepare("SELECT value FROM meta WHERE key = 'environment_id'")
      .get() as { value: string } | undefined;
    if (row) return row.value;
    const id = crypto.randomUUID();
    this.sqlite
      .prepare("INSERT INTO meta (key, value) VALUES ('environment_id', ?)")
      .run(id);
    return id;
  }

  // --- Pairing & Auth ---

  createPairingToken(tokenHash: string, label: string, expiresAt: string): void {
    this.sqlite
      .prepare("INSERT INTO pairing_tokens (token_hash, label, expires_at) VALUES (?, ?, ?)")
      .run(tokenHash, label, expiresAt);
  }

  consumePairingToken(tokenHash: string): { label: string } | null {
    const now = new Date().toISOString();
    const row = this.sqlite
      .prepare(
        "SELECT label, expires_at, used_at FROM pairing_tokens WHERE token_hash = ?",
      )
      .get(tokenHash) as { label: string; expires_at: string; used_at: string | null } | undefined;
    if (!row || row.used_at !== null || row.expires_at < now) {
      return null;
    }
    this.sqlite
      .prepare("UPDATE pairing_tokens SET used_at = ? WHERE token_hash = ?")
      .run(now, tokenHash);
    return { label: row.label };
  }

  registerDevice(id: string, label: string, tokenHash: string): DeviceRecord {
    const now = new Date().toISOString();
    this.sqlite
      .prepare(
        "INSERT INTO devices (id, label, token_hash, created_at, last_seen_at) VALUES (?, ?, ?, ?, ?)",
      )
      .run(id, label, tokenHash, now, now);
    return { id, label, createdAt: now, lastSeenAt: now };
  }

  updateDevicePushToken(deviceId: string, fcmToken: string | null): boolean {
    const clean = fcmToken?.trim() || null;
    const now = clean ? new Date().toISOString() : null;
    const res = this.sqlite
      .prepare("UPDATE devices SET fcm_token = ?, fcm_updated_at = ? WHERE id = ?")
      .run(clean, now, deviceId);
    return res.changes > 0;
  }

  clearDevicePushTokenByValue(fcmToken: string): number {
    const res = this.sqlite
      .prepare("UPDATE devices SET fcm_token = NULL, fcm_updated_at = NULL WHERE fcm_token = ?")
      .run(fcmToken);
    return Number(res.changes ?? 0);
  }

  hasDevicePushToken(deviceId: string): boolean {
    const row = this.sqlite
      .prepare("SELECT fcm_token FROM devices WHERE id = ?")
      .get(deviceId) as { fcm_token?: string | null } | undefined;
    return Boolean(row?.fcm_token && row.fcm_token.trim().length > 0);
  }

  listPushTargets(): Array<{ readonly deviceId: string; readonly label: string; readonly fcmToken: string }> {
    const rows = this.sqlite
      .prepare("SELECT id, label, fcm_token FROM devices WHERE fcm_token IS NOT NULL AND TRIM(fcm_token) != ''")
      .all() as Array<{ id: string; label: string; fcm_token: string }>;
    return rows.map((r) => ({
      deviceId: r.id,
      label: r.label,
      fcmToken: r.fcm_token,
    }));
  }

  findDeviceByTokenHash(tokenHash: string): DeviceRecord | null {
    const row = this.sqlite
      .prepare("SELECT id, label, created_at, last_seen_at FROM devices WHERE token_hash = ?")
      .get(tokenHash) as
      | { id: string; label: string; created_at: string; last_seen_at: string }
      | undefined;
    if (!row) return null;
    const now = new Date().toISOString();
    this.sqlite.prepare("UPDATE devices SET last_seen_at = ? WHERE id = ?").run(now, row.id);
    return {
      id: row.id,
      label: row.label,
      createdAt: row.created_at,
      lastSeenAt: now,
    };
  }

  listDevices(): DeviceRecord[] {
    const rows = this.sqlite
      .prepare("SELECT id, label, created_at, last_seen_at FROM devices ORDER BY last_seen_at DESC")
      .all() as Array<{ id: string; label: string; created_at: string; last_seen_at: string }>;
    return rows.map((r) => ({
      id: r.id,
      label: r.label,
      createdAt: r.created_at,
      lastSeenAt: r.last_seen_at,
    }));
  }

  // --- Projects ---

  listProjects(): ProjectRecord[] {
    const rows = this.sqlite
      .prepare(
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
    const r = this.sqlite
      .prepare(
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
    const existing = this.sqlite
      .prepare("SELECT id, created_at FROM projects WHERE root_path = ?")
      .get(input.rootPath) as { id: string; created_at: string } | undefined;
    if (existing) {
      this.sqlite
        .prepare(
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
    this.sqlite
      .prepare(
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

  deleteProject(id: string): void {
    this.sqlite.prepare("DELETE FROM projects WHERE id = ?").run(id);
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
  }): ThreadSummary {
    const now = new Date().toISOString();
    const id = input.id ?? crypto.randomUUID();
    this.sqlite
      .prepare(
        `INSERT INTO threads (
          id, project_id, title, cwd, worktree_path, branch,
          status, is_compacting, provider, model_id, thinking_level,
          engine, channel_id, agy_account, agy_mode, agy_permission, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, 'idle', 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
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
        now,
        now,
      );
    return this.getThreadSummary(id)!;
  }

  getThreadRaw(id: string): { piSessionFile: string | null } | null {
    const row = this.sqlite
      .prepare("SELECT pi_session_file FROM threads WHERE id = ?")
      .get(id) as { pi_session_file: string | null } | undefined;
    return row ? { piSessionFile: row.pi_session_file } : null;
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
      agyAccount: string | null;
      agyMode: string | null;
      agyPermission: "follow" | "auto" | "ask";
      /** 切换引擎时要交接给新引擎的历史摘要，会话建立时消费一次。 */
      contextSeed: string | null;
      piProvider: string | null;
      piModelId: string | null;
      lastError: string | null;
      latestAssistantPreview: string | null;
      pinnedAt: string | null;
      archivedAt: string | null;
    }>,
  ): void {
    const sets: string[] = [];
    const values: Array<string | number | null> = [];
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
    mapField("agy_account", patch.agyAccount);
    mapField("agy_mode", patch.agyMode);
    mapField("agy_permission", patch.agyPermission);
    mapField("context_seed", patch.contextSeed);
    mapField("pi_provider", patch.piProvider);
    mapField("pi_model_id", patch.piModelId);
    mapField("last_error", patch.lastError);
    mapField("latest_assistant_preview", patch.latestAssistantPreview);
    mapField("pinned_at", patch.pinnedAt);
    mapField("archived_at", patch.archivedAt);

    if (sets.length === 0) return;
    sets.push("updated_at = ?");
    values.push(new Date().toISOString());
    values.push(id);

    this.sqlite.prepare(`UPDATE threads SET ${sets.join(", ")} WHERE id = ?`).run(...values);
  }

  deleteThread(id: string): void {
    this.sqlite.prepare("DELETE FROM threads WHERE id = ?").run(id);
  }

  listThreadSummaries(includeArchived = false): ThreadSummary[] {
    const where = includeArchived ? "" : "WHERE t.archived_at IS NULL";
    // SAFETY: node:sqlite 的 all() 只给出 unknown[]，列集合由上面的 SELECT 与 ThreadRow 保证一致。
    const rows = this.sqlite
      .prepare(
        `SELECT t.*, p.name AS project_name, c.context_json
         FROM threads t
         LEFT JOIN projects p ON t.project_id = p.id
         LEFT JOIN thread_context_stats c ON t.id = c.thread_id
         ${where}
         ORDER BY (t.pinned_at IS NOT NULL) DESC, t.updated_at DESC`,
      )
      .all() as unknown as ThreadRow[];

    return rows.map((row) => this.hydrateSummary(row));
  }

  getThreadSummary(id: string): ThreadSummary | null {
    // SAFETY: 同上，单行查询的列集合与 ThreadRow 一一对应。
    const row = this.sqlite
      .prepare(
        `SELECT t.*, p.name AS project_name, c.context_json
         FROM threads t
         LEFT JOIN projects p ON t.project_id = p.id
         LEFT JOIN thread_context_stats c ON t.id = c.thread_id
         WHERE t.id = ?`,
      )
      .get(id) as unknown as ThreadRow | undefined;
    return row ? this.hydrateSummary(row) : null;
  }

  private hydrateSummary(row: ThreadRow): ThreadSummary {
    const todos = this.getTodos(row.id);
    const activeTodo = todos.find((t) => t.status === "in_progress") ?? null;
    const completedTodos = todos.filter((t) => t.status === "completed").length;
    const pendingRequest = this.getLatestPendingRequest(row.id);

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
      engine: (row.engine ?? "pi") as ThreadEngine,
      channelId: row.channel_id ?? (row.engine === "agy" ? "agy" : "pi"),
      agySessionId: row.agy_session_id ?? null,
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
        activeSubject: activeTodo?.activeForm || activeTodo?.subject || null,
      },
      contextPercent,
      cacheHitRate,
      pinnedAt: row.pinned_at,
      archivedAt: row.archived_at,
      updatedAt: row.updated_at,
      createdAt: row.created_at,
    };
  }

  // --- Messages ---

  appendMessage(msg: ThreadMessage): void {
    this.sqlite
      .prepare(
        `INSERT OR REPLACE INTO messages (
          id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        msg.id,
        msg.threadId,
        msg.role,
        msg.text,
        msg.thinking,
        JSON.stringify(msg.toolCalls),
        JSON.stringify(msg.attachments),
        msg.usage ? JSON.stringify(msg.usage) : null,
        msg.createdAt,
      );
  }

  listMessages(threadId: string): ThreadMessage[] {
    const rows = this.sqlite
      .prepare(
        "SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at FROM messages WHERE thread_id = ? ORDER BY created_at ASC",
      )
      .all(threadId) as MessageRow[];

    return rows.map(mapMessageRow);
  }

  countMessages(threadId: string): number {
    const row = this.sqlite.prepare("SELECT COUNT(*) AS n FROM messages WHERE thread_id = ?").get(threadId) as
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
    const rows = this.sqlite
      .prepare(
        `SELECT * FROM (
           SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at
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
    const rows = this.sqlite
      .prepare(
        `SELECT * FROM (
           SELECT id, thread_id, role, text, thinking, tool_calls_json, attachments_json, usage_json, created_at
           FROM messages
           WHERE thread_id = ? AND (created_at < ? OR (created_at = ? AND id < ?))
           ORDER BY created_at DESC, id DESC LIMIT ?
         ) ORDER BY created_at ASC, id ASC`,
      )
      .all(threadId, before.createdAt, before.createdAt, before.id, limit) as MessageRow[];

    return rows.map(mapMessageRow);
  }

  getUsageAggregation(rangeDays: number = 30) {
    const cutoff = new Date(Date.now() - rangeDays * 24 * 60 * 60 * 1000).toISOString();
    const rows = this.sqlite
      .prepare(
        `SELECT m.thread_id, t.title, t.provider, t.engine, t.model_id, m.usage_json, m.created_at
         FROM messages m
         JOIN threads t ON m.thread_id = t.id
         WHERE m.role = 'assistant' AND m.usage_json IS NOT NULL AND m.created_at >= ?
         ORDER BY m.created_at ASC`,
      )
      .all(cutoff) as Array<{
      thread_id: string;
      title: string;
      provider: string | null;
      engine: string | null;
      model_id: string | null;
      usage_json: string;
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
    const providerMap = new Map<string, UsageBucket & { isSubscription: boolean }>();
    const modelMap = new Map<string, UsageBucket & { provider: string }>();
    const threadMap = new Map<string, UsageBucket & { title: string; modelId: string }>();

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
      const u = JSON.parse(r.usage_json) as {
        inputTokens?: number;
        cachedTokens?: number;
        cacheWriteTokens?: number;
        thinkingTokens?: number;
        responseTokens?: number;
        outputTokens?: number;
        costUsd?: number;
      };
      const input = u.inputTokens ?? 0;
      const cached = u.cachedTokens ?? 0;
      const cacheWrite = u.cacheWriteTokens ?? 0;
      const thinking = u.thinkingTokens ?? 0;
      const output = u.outputTokens ?? 0;
      const reportedCost = u.costUsd ?? 0;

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

      const cost = cb.effectiveCostUsd;

      totalInput += input;
      totalCached += cached;
      totalCacheWrite += cacheWrite;
      totalThinking += thinking;
      totalOutput += output;
      totalCost += cost;
      apiPaidCostUsd += cb.apiPaidCostUsd;
      subscriptionCostUsd += cb.subscriptionCostUsd;
      cacheSavedUsd += cb.cacheSavedUsd;
      totalInputCostUsd += cb.inputCostUsd;
      totalCacheReadCostUsd += cb.cacheReadCostUsd;
      totalCacheWriteCostUsd += cb.cacheWriteCostUsd;
      totalOutputCostUsd += cb.outputCostUsd;

      const addTo = (b: UsageBucket) => {
        b.input += input;
        b.cached += cached;
        b.cacheWrite += cacheWrite;
        b.thinking += thinking;
        b.output += output;
        b.cost += cost;
        b.inputCost += cb.inputCostUsd;
        b.cacheReadCost += cb.cacheReadCostUsd;
        b.cacheWriteCost += cb.cacheWriteCostUsd;
        b.outputCost += cb.outputCostUsd;
        b.cacheSavedCost += cb.cacheSavedUsd;
      };

      const dateKey = r.created_at.slice(0, 10);
      const daily = dailyMap.get(dateKey) ?? emptyBucket();
      addTo(daily);
      dailyMap.set(dateKey, daily);

      const provKey = (r.provider || r.engine || "pi").toLowerCase();
      const prov = providerMap.get(provKey) ?? { ...emptyBucket(), isSubscription: cb.isSubscription };
      addTo(prov);
      providerMap.set(provKey, prov);

      const modelKey = (r.model_id || `${provKey}/default`).trim();
      const mod = modelMap.get(modelKey) ?? { ...emptyBucket(), provider: provKey };
      addTo(mod);
      modelMap.set(modelKey, mod);

      const thr = threadMap.get(r.thread_id) ?? {
        ...emptyBucket(),
        title: r.title || "未命名会话",
        modelId: modelKey,
      };
      addTo(thr);
      threadMap.set(r.thread_id, thr);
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
        const pricing = resolveModelPricing(modelId);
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
          inputPerMillion: pricing?.inputPerMillion ?? 0,
          cacheReadPerMillion: pricing?.cacheReadPerMillion ?? 0,
          cacheWritePerMillion: pricing?.cacheWritePerMillion ?? 0,
          outputPerMillion: pricing?.outputPerMillion ?? 0,
          pricingKnown: pricing !== null,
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
      }))
      .sort((a, b) => b.totalTokens - a.totalTokens);

    const activeDays = daily.filter((d) => d.total > 0).length;
    const avgDailyTokens = activeDays > 0 ? Math.round(totalProcessed / activeDays) : 0;

    return {
      rangeDays,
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
    this.sqlite.prepare("DELETE FROM messages WHERE thread_id = ?").run(threadId);
    this.sqlite.prepare("DELETE FROM thread_todos WHERE thread_id = ?").run(threadId);
    this.sqlite.prepare("DELETE FROM thread_context_stats WHERE thread_id = ?").run(threadId);
  }

  /** 读取切换引擎时需要保留的 pi 侧模型选择。 */
  getPiModelSelection(threadId: string): { provider: string | null; modelId: string | null } {
    const row = this.sqlite
      .prepare("SELECT pi_provider, pi_model_id FROM threads WHERE id = ?")
      .get(threadId) as { pi_provider: string | null; pi_model_id: string | null } | undefined;
    return { provider: row?.pi_provider ?? null, modelId: row?.pi_model_id ?? null };
  }

  /** 取出待交接的历史摘要（不消费）。 */
  getContextSeed(threadId: string): string | null {
    const row = this.sqlite
      .prepare("SELECT context_seed FROM threads WHERE id = ?")
      .get(threadId) as { context_seed: string | null } | undefined;
    return row?.context_seed ?? null;
  }

  /** 会话建立后清掉摘要，避免每次重启都重复注入。 */
  clearContextSeed(threadId: string): void {
    this.sqlite.prepare("UPDATE threads SET context_seed = NULL WHERE id = ?").run(threadId);
  }

  // --- Todos ---

  getTodos(threadId: string): TodoItem[] {
    const row = this.sqlite
      .prepare("SELECT todos_json FROM thread_todos WHERE thread_id = ?")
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
    this.sqlite
      .prepare(
        "INSERT OR REPLACE INTO thread_todos (thread_id, todos_json, updated_at) VALUES (?, ?, ?)",
      )
      .run(threadId, JSON.stringify(todos), now);
  }

  // --- Context Stats ---

  updateMessageUsage(messageId: string, usage: ThreadMessage["usage"]): void {
    this.sqlite
      .prepare("UPDATE messages SET usage_json = ? WHERE id = ?")
      .run(usage ? JSON.stringify(usage) : null, messageId);
  }

  getContextStats(threadId: string): ContextStats {
    const row = this.sqlite
      .prepare("SELECT context_json FROM thread_context_stats WHERE thread_id = ?")
      .get(threadId) as { context_json: string } | undefined;
    const threadRow = this.sqlite
      .prepare("SELECT engine, model_id FROM threads WHERE id = ?")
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
    this.sqlite.prepare("DELETE FROM thread_context_stats WHERE thread_id = ?").run(threadId);
  }

  setContextStats(threadId: string, stats: ContextStats): void {
    const now = new Date().toISOString();
    this.sqlite
      .prepare(
        "INSERT OR REPLACE INTO thread_context_stats (thread_id, context_json, updated_at) VALUES (?, ?, ?)",
      )
      .run(threadId, JSON.stringify(stats), now);
  }

  // --- Pending UI Requests ---

  savePendingRequest(req: PendingUiRequest): void {
    this.sqlite
      .prepare(
        `INSERT OR REPLACE INTO pending_requests (
          id, thread_id, method, title, message, options_json, placeholder, prefill, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        req.id,
        req.threadId,
        req.method,
        req.title,
        req.message,
        JSON.stringify(req.options),
        req.placeholder,
        req.prefill,
        req.createdAt,
      );
  }

  getLatestPendingRequest(threadId: string): PendingUiRequest | null {
    const row = this.sqlite
      .prepare(
        "SELECT id, thread_id, method, title, message, options_json, placeholder, prefill, created_at FROM pending_requests WHERE thread_id = ? ORDER BY created_at DESC LIMIT 1",
      )
      .get(threadId) as
      | {
          id: string;
          thread_id: string;
          method: PendingUiRequest["method"];
          title: string;
          message: string | null;
          options_json: string;
          placeholder: string | null;
          prefill: string | null;
          created_at: string;
        }
      | undefined;
    if (!row) return null;
    return {
      id: row.id,
      threadId: row.thread_id,
      method: row.method,
      title: row.title,
      message: row.message,
      options: JSON.parse(row.options_json) as string[],
      placeholder: row.placeholder,
      prefill: row.prefill,
      createdAt: row.created_at,
    };
  }

  deletePendingRequest(id: string): void {
    this.sqlite.prepare("DELETE FROM pending_requests WHERE id = ?").run(id);
  }

  clearPendingRequestsForThread(threadId: string): void {
    this.sqlite.prepare("DELETE FROM pending_requests WHERE thread_id = ?").run(threadId);
  }

  // --- Attachments ---

  saveAttachment(att: AttachmentRef): void {
    this.sqlite
      .prepare(
        "INSERT INTO attachments (id, name, mime_type, size_bytes, path, created_at) VALUES (?, ?, ?, ?, ?, ?)",
      )
      .run(att.id, att.name, att.mimeType, att.sizeBytes, att.path, new Date().toISOString());
  }

  getAttachment(id: string): AttachmentRef | null {
    const row = this.sqlite
      .prepare("SELECT id, name, mime_type, size_bytes, path FROM attachments WHERE id = ?")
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

  resetStaleRunningThreads(): void {
    const now = new Date().toISOString();
    this.sqlite
      .prepare(
        "UPDATE threads SET status = 'interrupted', is_compacting = 0, updated_at = ? WHERE status IN ('running', 'waiting') OR is_compacting = 1",
      )
      .run(now);
    this.sqlite.prepare("DELETE FROM pending_requests").run();
  }

  // --- Agent Channels ---

  listChannels(): ChannelRecord[] {
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const rows = this.sqlite
      .prepare("SELECT * FROM channels ORDER BY sort_order ASC, created_at ASC")
      .all() as unknown as ChannelRow[];
    return rows.map(mapChannelRow);
  }

  getChannel(id: string): ChannelRecord | null {
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const row = this.sqlite
      .prepare("SELECT * FROM channels WHERE id = ?")
      .get(id) as unknown as ChannelRow | undefined;
    return row ? mapChannelRow(row) : null;
  }

  getDefaultChannel(): ChannelRecord | null {
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const def = this.sqlite
      .prepare("SELECT * FROM channels WHERE is_default = 1 AND enabled = 1 LIMIT 1")
      .get() as unknown as ChannelRow | undefined;
    if (def) return mapChannelRow(def);
    // SAFETY: channels 表字段与 ChannelRow 一一对应。
    const fallback = this.sqlite
      .prepare("SELECT * FROM channels WHERE enabled = 1 ORDER BY sort_order ASC, created_at ASC LIMIT 1")
      .get() as unknown as ChannelRow | undefined;
    return fallback ? mapChannelRow(fallback) : null;
  }

  seedBuiltinChannels(defaults: readonly ChannelRecord[]): void {
    const insertStmt = this.sqlite.prepare(
      `INSERT INTO channels (
        id, driver, name, description, enabled, is_default, is_builtin, sort_order,
        config_json, capabilities_json, last_probe_json, created_at, updated_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );
    const existsStmt = this.sqlite.prepare("SELECT id FROM channels WHERE id = ?");

    for (const ch of defaults) {
      const exists = existsStmt.get(ch.id) as { id: string } | undefined;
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
      }
    }

    const activeDefault = this.sqlite
      .prepare("SELECT id FROM channels WHERE is_default = 1 AND enabled = 1 LIMIT 1")
      .get() as { id: string } | undefined;
    if (!activeDefault) {
      const firstEnabled = this.sqlite
        .prepare("SELECT id FROM channels WHERE enabled = 1 ORDER BY sort_order ASC, created_at ASC LIMIT 1")
        .get() as { id: string } | undefined;
      if (firstEnabled) {
        this.sqlite.exec("UPDATE channels SET is_default = 0");
        this.sqlite.prepare("UPDATE channels SET is_default = 1 WHERE id = ?").run(firstEnabled.id);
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
      this.sqlite
        .prepare(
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
      this.sqlite
        .prepare(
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
    this.sqlite
      .prepare("UPDATE channels SET is_default = 1, enabled = 1, updated_at = ? WHERE id = ?")
      .run(now, id);
    return this.getChannel(id);
  }

  updateChannelProbe(id: string, probe: ChannelProbeResult): void {
    this.sqlite
      .prepare("UPDATE channels SET last_probe_json = ? WHERE id = ?")
      .run(JSON.stringify(probe), id);
  }

  deleteChannel(id: string): boolean {
    const existing = this.getChannel(id);
    if (!existing || existing.isBuiltin) return false;
    // 若已有会话关联该自定义渠道，回退到其底层驱动对应的内置渠道，避免会话变成孤儿
    this.sqlite
      .prepare("UPDATE threads SET channel_id = engine WHERE channel_id = ?")
      .run(id);
    const res = this.sqlite
      .prepare("DELETE FROM channels WHERE id = ? AND is_builtin = 0")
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

    this.sqlite
      .prepare(
        `INSERT INTO artifacts (
          id, title, kind, thread_id, workspace_cwd, current_version, latest_note, size_bytes, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?)`,
      )
      .run(id, title, kind, threadId, workspaceCwd, note, sizeBytes, now, now);

    this.sqlite
      .prepare(
        `INSERT INTO artifact_versions (artifact_id, version, content, note, size_bytes, created_at)
         VALUES (?, 1, ?, ?, ?, ?)`,
      )
      .run(id, input.content, note, sizeBytes, now);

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
    const row = this.sqlite
      .prepare(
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

    const versionsRows = this.sqlite
      .prepare(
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

    const verRow = this.sqlite
      .prepare(
        `SELECT version, content, note, size_bytes, created_at
         FROM artifact_versions
         WHERE artifact_id = ? AND version = ?`,
      )
      .get(id, targetVersion) as
      | { version: number; content: string; note: string | null; size_bytes: number; created_at: string }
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
      content: verRow.content,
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
      this.sqlite
        .prepare(
          `INSERT INTO artifact_versions (artifact_id, version, content, note, size_bytes, created_at)
           VALUES (?, ?, ?, ?, ?, ?)`,
        )
        .run(id, nextVersion, patch.content, nextNote, sizeBytes, now);

      this.sqlite
        .prepare(
          `UPDATE artifacts
           SET title = ?, current_version = ?, latest_note = ?, size_bytes = ?, updated_at = ?
           WHERE id = ?`,
        )
        .run(nextTitle, nextVersion, nextNote, sizeBytes, now, id);
    } else if (nextTitle !== current.title) {
      this.sqlite
        .prepare("UPDATE artifacts SET title = ?, updated_at = ? WHERE id = ?")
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
    const res = this.sqlite
      .prepare("UPDATE artifacts SET deleted_at = ?, updated_at = ? WHERE id = ? AND deleted_at IS NULL")
      .run(now, now, id);
    return res.changes > 0;
  }
}
