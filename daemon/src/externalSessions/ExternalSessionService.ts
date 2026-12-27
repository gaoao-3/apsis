import crypto from "node:crypto";
import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import { normalizeHubUserInputText } from "../agyHub/HubTrajectoryReducer.ts";
import type { ExternalUsageLedgerRowInput, KeyCodeDatabase } from "../db.ts";
import type { ThreadSummary } from "../types.ts";

export type ExternalSessionSource = "claude" | "codex" | "agy";

export interface ExternalSessionSummary {
  readonly externalId: string;
  readonly source: ExternalSessionSource;
  readonly engine: "claude" | "codex" | "agy";
  readonly title: string;
  readonly preview: string;
  readonly cwd: string;
  readonly modelId: string | null;
  readonly messageCount: number;
  readonly updatedAt: string;
  readonly filePath: string;
  readonly importedThreadId: string | null;
  readonly agyAccount?: string | null;
}

export interface ParsedExternalMessage {
  readonly role: "user" | "assistant";
  readonly text: string;
  readonly createdAt: string;
  readonly modelId?: string | null;
  readonly usage?: {
    readonly inputTokens: number;
    readonly cachedTokens: number;
    readonly cacheWriteTokens: number;
    readonly thinkingTokens: number;
    readonly responseTokens: number;
    readonly outputTokens: number;
  };
}

export interface ExternalSessionImportResult {
  readonly thread: ThreadSummary;
  readonly importedMessages: number;
  readonly alreadyImported: boolean;
}

export interface ExternalUsageSyncResult {
  readonly scannedFiles: number;
  readonly syncedFiles: number;
  readonly syncedRows: number;
}

export interface ExternalSessionServiceOptions {
  readonly claudeDir?: string;
  readonly codexDir?: string;
  readonly agyBrainDirs?: readonly string[];
}

const MAX_SCAN_FILE_BYTES = 16 * 1024 * 1024;
const MAX_IMPORTED_MESSAGES = 40;
const USAGE_SYNC_DEBOUNCE_MS = 15_000;

function nonNegInt(v: unknown): number {
  if (typeof v !== "number" || !Number.isFinite(v) || v <= 0) return 0;
  return Math.trunc(v);
}

function asRecord(v: unknown): Record<string, unknown> | null {
  return v && typeof v === "object" && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
}

function extractTextContent(content: unknown): string {
  if (typeof content === "string") return content.trim();
  if (!Array.isArray(content)) return "";
  const parts: string[] = [];
  for (const item of content) {
    if (typeof item === "string") {
      if (item.trim()) parts.push(item.trim());
      continue;
    }
    const obj = asRecord(item);
    if (!obj) continue;
    const type = typeof obj.type === "string" ? obj.type : "";
    if (type === "text" || type === "input_text" || type === "output_text" || !type) {
      const txt = typeof obj.text === "string" ? obj.text : typeof obj.content === "string" ? obj.content : "";
      if (txt.trim()) parts.push(txt.trim());
    }
  }
  return parts.join("\n").trim();
}

function cleanSnippet(text: string, maxLen: number): string {
  const cleaned = text
    .replace(/<!--\s*apsis-[a-z0-9_-]+:[\s\S]*?-->/gi, " ")
    .replace(/\[([^\]]+)\]\((?:file|https?|apsis):\/\/[^)]+\)/g, "$1")
    .replace(/`([^`]+)`/g, "$1")
    .replace(/\s+/g, " ")
    .trim();
  if (cleaned.length <= maxLen) return cleaned;
  return `${cleaned.slice(0, maxLen - 1)}…`;
}

function sanitizeAgyTranscriptUserText(rawContent: string): string {
  const userReqMatch = rawContent.match(/<USER_REQUEST>\s*([\s\S]*?)\s*<\/USER_REQUEST>/);
  let text = (userReqMatch?.[1] ?? rawContent)
    .replace(/^\s*<USER_REQUEST>\s*/i, "")
    .replace(/\s*<\/USER_REQUEST>\s*$/i, "")
    .replace(/<ADDITIONAL_METADATA>[\s\S]*?(?:<\/ADDITIONAL_METADATA>|$)/gi, "")
    .replace(/<USER_SETTINGS_CHANGE>[\s\S]*?(?:<\/USER_SETTINGS_CHANGE>|$)/gi, "")
    .trim();
  text = normalizeHubUserInputText(text).trim();
  // compact transcript.jsonl 会截断超长首条消息导致 </apsis-context> 或 "---\n用户最新指令：" 丢失
  if (text.includes("<apsis-context>")) {
    text = text.replace(/\s*<apsis-context>[\s\S]*$/i, "").trim();
  }
  if (text.startsWith("以下是此前对话摘要（由 Antigravity Hub 会话整理）：")) {
    text = "";
  }
  return text;
}

function isUsefulUserPrompt(text: string): boolean {
  const t = text.trim();
  if (!t) return false;
  if (
    t.startsWith("<SYSTEM_MESSAGE>") ||
    t.startsWith("<CONTEXT_SUMMARY>") ||
    t === "[历史对话摘要]"
  ) {
    return false;
  }
  return true;
}

/**
 * 解析单份 Claude Code JSONL 会话文件（~/.claude/projects/<slug>/<sessionId>.jsonl）。
 */
export function parseClaudeJsonl(
  raw: string,
  filePath: string,
  fallbackUpdatedAt: string,
): {
  readonly externalId: string;
  readonly cwd: string;
  readonly modelId: string | null;
  readonly updatedAt: string;
  readonly messages: ParsedExternalMessage[];
  readonly usageRows: ExternalUsageLedgerRowInput[];
} {
  let externalId = path.basename(filePath, ".jsonl");
  let cwd = "";
  let modelId: string | null = null;
  let updatedAt = fallbackUpdatedAt;
  const messages: ParsedExternalMessage[] = [];
  const usageRows: ExternalUsageLedgerRowInput[] = [];
  let lineNo = 0;

  for (const line of raw.split("\n")) {
    lineNo += 1;
    const trimmed = line.trim();
    if (!trimmed || !trimmed.startsWith("{")) continue;
    let rec: Record<string, unknown>;
    try {
      rec = JSON.parse(trimmed) as Record<string, unknown>;
    } catch {
      continue;
    }

    if (typeof rec.sessionId === "string" && rec.sessionId.trim()) {
      externalId = rec.sessionId.trim();
    }
    if (typeof rec.cwd === "string" && rec.cwd.trim()) {
      cwd = rec.cwd.trim();
    }
    const ts =
      typeof rec.timestamp === "string" && rec.timestamp.trim()
        ? rec.timestamp.trim()
        : fallbackUpdatedAt;
    if (ts > updatedAt) updatedAt = ts;

    const msgObj = asRecord(rec.message);
    const roleRaw =
      (typeof msgObj?.role === "string" ? msgObj.role : null) ??
      (rec.type === "user" || rec.type === "assistant" ? String(rec.type) : null);

    if (typeof msgObj?.model === "string" && msgObj.model.trim()) {
      modelId = msgObj.model.trim();
    }

    if (roleRaw === "user" || roleRaw === "assistant") {
      const content = msgObj ? msgObj.content : rec.content;
      const text = extractTextContent(content);
      const usageObj = asRecord(msgObj?.usage);
      let parsedUsage: ParsedExternalMessage["usage"] | undefined;
      if (roleRaw === "assistant" && usageObj) {
        const inputTokens = nonNegInt(usageObj.input_tokens);
        const cachedTokens = nonNegInt(usageObj.cache_read_input_tokens);
        const cacheWriteTokens = nonNegInt(usageObj.cache_creation_input_tokens);
        const outputTokens = nonNegInt(usageObj.output_tokens);
        if (inputTokens + cachedTokens + cacheWriteTokens + outputTokens > 0) {
          parsedUsage = {
            inputTokens,
            cachedTokens,
            cacheWriteTokens,
            thinkingTokens: 0,
            responseTokens: outputTokens,
            outputTokens,
          };
          const rowId =
            typeof rec.uuid === "string" && rec.uuid.trim()
              ? `claude:${externalId}:${rec.uuid.trim()}`
              : `claude:${externalId}:L${lineNo}`;
          usageRows.push({
            messageId: rowId,
            source: "claude_cli",
            engine: "claude",
            provider: "anthropic",
            externalSessionId: externalId,
            threadTitle: "",
            modelId,
            inputTokens,
            cachedTokens,
            cacheWriteTokens,
            thinkingTokens: 0,
            responseTokens: outputTokens,
            outputTokens,
            createdAt: ts,
          });
        }
      }
      if (text) {
        messages.push({
          role: roleRaw,
          text,
          createdAt: ts,
          modelId,
          usage: parsedUsage,
        });
      }
    }
  }

  const firstUser = messages.find((m) => m.role === "user" && isUsefulUserPrompt(m.text));
  const title = firstUser ? cleanSnippet(firstUser.text, 56) : `Claude ${externalId.slice(0, 8)}`;
  const finalizedUsage = usageRows.map((u) => ({ ...u, threadTitle: title }));
  return { externalId, cwd, modelId, updatedAt, messages, usageRows: finalizedUsage };
}

/**
 * 解析单份 OpenAI Codex JSONL 会话文件（~/.codex/sessions/YYYY/MM/DD/*.jsonl）。
 */
export function parseCodexJsonl(
  raw: string,
  filePath: string,
  fallbackUpdatedAt: string,
): {
  readonly externalId: string;
  readonly cwd: string;
  readonly modelId: string | null;
  readonly updatedAt: string;
  readonly messages: ParsedExternalMessage[];
  readonly usageRows: ExternalUsageLedgerRowInput[];
} {
  let externalId = path.basename(filePath, ".jsonl");
  let cwd = "";
  let modelId: string | null = null;
  let updatedAt = fallbackUpdatedAt;
  const messages: ParsedExternalMessage[] = [];
  const usageRows: ExternalUsageLedgerRowInput[] = [];
  let lineNo = 0;

  for (const line of raw.split("\n")) {
    lineNo += 1;
    const trimmed = line.trim();
    if (!trimmed || !trimmed.startsWith("{")) continue;
    let rec: Record<string, unknown>;
    try {
      rec = JSON.parse(trimmed) as Record<string, unknown>;
    } catch {
      continue;
    }

    const ts =
      typeof rec.timestamp === "string" && rec.timestamp.trim()
        ? rec.timestamp.trim()
        : fallbackUpdatedAt;
    if (ts > updatedAt) updatedAt = ts;

    const payload = asRecord(rec.payload);
    if (rec.type === "session_meta" && payload) {
      if (typeof payload.id === "string" && payload.id.trim()) externalId = payload.id.trim();
      if (typeof payload.cwd === "string" && payload.cwd.trim()) cwd = payload.cwd.trim();
      if (typeof payload.model === "string" && payload.model.trim()) modelId = payload.model.trim();
      continue;
    }

    if (rec.type === "turn_context" && payload) {
      if (typeof payload.cwd === "string" && payload.cwd.trim()) cwd = payload.cwd.trim();
      if (typeof payload.model === "string" && payload.model.trim()) modelId = payload.model.trim();
      continue;
    }

    if (rec.type === "response_item" && payload && payload.type === "message") {
      const roleRaw = payload.role === "user" || payload.role === "assistant" ? payload.role : null;
      if (roleRaw) {
        const text = extractTextContent(payload.content);
        if (text) {
          messages.push({ role: roleRaw, text, createdAt: ts, modelId });
        }
      }
      continue;
    }

    if (rec.type === "event_msg" && payload) {
      if (payload.type === "user_message" && typeof payload.message === "string" && payload.message.trim()) {
        messages.push({ role: "user", text: payload.message.trim(), createdAt: ts, modelId });
      } else if (payload.type === "agent_message" && typeof payload.message === "string" && payload.message.trim()) {
        messages.push({ role: "assistant", text: payload.message.trim(), createdAt: ts, modelId });
      } else if (payload.type === "token_count") {
        const info = asRecord(payload.info);
        const lastUsage = asRecord(info?.last_token_usage) ?? asRecord(payload.usage);
        if (lastUsage) {
          const inputTokens = nonNegInt(lastUsage.input_tokens);
          const cachedTokens = nonNegInt(lastUsage.cached_input_tokens);
          const reasoningTokens = nonNegInt(lastUsage.reasoning_output_tokens);
          const outputTokens = nonNegInt(lastUsage.output_tokens);
          if (inputTokens + cachedTokens + outputTokens > 0) {
            usageRows.push({
              messageId: `codex:${externalId}:L${lineNo}`,
              source: "codex_cli",
              engine: "codex",
              provider: "openai",
              externalSessionId: externalId,
              threadTitle: "",
              modelId: (typeof payload.model === "string" && payload.model.trim()) || modelId || "gpt-5-codex",
              inputTokens,
              cachedTokens,
              cacheWriteTokens: 0,
              thinkingTokens: reasoningTokens,
              responseTokens: Math.max(0, outputTokens - reasoningTokens),
              outputTokens,
              createdAt: ts,
            });
          }
        }
      }
    }
  }

  const firstUser = messages.find((m) => m.role === "user" && isUsefulUserPrompt(m.text));
  const title = firstUser ? cleanSnippet(firstUser.text, 56) : `Codex ${externalId.slice(0, 8)}`;
  const finalizedUsage = usageRows.map((u) => ({ ...u, threadTitle: title }));
  return { externalId, cwd, modelId, updatedAt, messages, usageRows: finalizedUsage };
}

/**
 * 解析 Antigravity (agy) 本地 brain/<uuid>/.system_generated/logs/transcript.jsonl。
 */
export function parseAgyTranscriptJsonl(
  raw: string,
  externalId: string,
  fallbackUpdatedAt: string,
): {
  readonly externalId: string;
  readonly cwd: string;
  readonly modelId: string | null;
  readonly updatedAt: string;
  readonly messages: ParsedExternalMessage[];
} {
  let cwd = "";
  let modelId: string | null = null;
  let updatedAt = fallbackUpdatedAt;
  const messages: ParsedExternalMessage[] = [];

  for (const line of raw.split("\n")) {
    const trimmed = line.trim();
    if (!trimmed || !trimmed.startsWith("{")) continue;
    let rec: Record<string, unknown>;
    try {
      rec = JSON.parse(trimmed) as Record<string, unknown>;
    } catch {
      continue;
    }
    const ts =
      typeof rec.created_at === "string" && rec.created_at.trim()
        ? rec.created_at.trim()
        : fallbackUpdatedAt;
    if (ts > updatedAt) updatedAt = ts;
    if (typeof rec.model === "string" && rec.model.trim()) modelId = rec.model.trim();

    const type = typeof rec.type === "string" ? rec.type : "";
    const content = typeof rec.content === "string" ? rec.content.trim() : "";
    if (!content) continue;

    if (type === "USER_INPUT" || rec.source === "USER") {
      if (!cwd) {
        const wsMatch = content.match(/Active Workspaces:\s*\n-\s*(\/[^\n]+)/);
        if (wsMatch?.[1]) cwd = wsMatch[1].trim();
      }
      const clean = sanitizeAgyTranscriptUserText(content);
      if (isUsefulUserPrompt(clean)) {
        messages.push({ role: "user", text: clean, createdAt: ts });
      }
    } else if (type === "PLANNER_RESPONSE" || (!type && rec.source === "MODEL")) {
      // 跳过工具执行输出（type === "GENERIC" 等）与空回复，避免把 "Created At: ... OK" 当作助手消息
      messages.push({ role: "assistant", text: content, createdAt: ts, modelId });
    }
  }

  return { externalId, cwd, modelId, updatedAt, messages };
}

async function collectFilesRecursive(dir: string, suffix: string, maxDepth: number, depth = 0): Promise<string[]> {
  if (depth > maxDepth) return [];
  let entries: fs.Dirent[];
  try {
    entries = await fsp.readdir(dir, { withFileTypes: true });
  } catch {
    return [];
  }
  const results: string[] = [];
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isFile() && entry.name.endsWith(suffix)) {
      results.push(full);
    } else if (entry.isDirectory()) {
      const sub = await collectFilesRecursive(full, suffix, maxDepth, depth + 1);
      results.push(...sub);
    }
  }
  return results;
}

function inferAgyAccountFromBrainDir(brainDir: string): string | null {
  const normalized = path.resolve(brainDir);
  const match = /(?:^|[/\\])(?:agy-accounts|accounts)[/\\]([^/\\]+)[/\\]\.gemini[/\\]antigravity-cli[/\\]brain$/i.exec(
    normalized,
  );
  return match?.[1]?.trim() || null;
}

function readSubagentConversationIds(brainDir: string): Set<string> {
  const ids = new Set<string>();
  const summaryDb = path.join(path.dirname(brainDir), "conversation_summaries.db");
  if (!fs.existsSync(summaryDb)) return ids;
  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(summaryDb, { readOnly: true });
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
    if (!cols.has("conversation_id") || !cols.has("parent_conversation_id")) return ids;
    const rows = db
      .prepare("SELECT conversation_id FROM conversation_summaries WHERE parent_conversation_id IS NOT NULL AND parent_conversation_id != ''")
      .all() as Array<{ conversation_id?: string }>;
    for (const row of rows) {
      if (typeof row.conversation_id === "string" && row.conversation_id.trim()) {
        ids.add(row.conversation_id.trim().toLowerCase());
      }
    }
  } catch {
    // ignore read failures
  } finally {
    db?.close();
  }
  return ids;
}

function defaultAgyBrainDirs(): string[] {
  const home = os.homedir();
  const dirs: string[] = [
    path.join(home, ".gemini", "antigravity-cli", "brain"),
    path.join(home, ".gemini", "antigravity", "brain"),
  ];
  const accountsRoot = path.join(home, ".local", "state", "magpie-agy-bridge", "accounts");
  try {
    for (const entry of fs.readdirSync(accountsRoot, { withFileTypes: true })) {
      if (!entry.isDirectory()) continue;
      dirs.push(path.join(accountsRoot, entry.name, ".gemini", "antigravity-cli", "brain"));
    }
  } catch {
    // ignore
  }
  return dirs.filter((d) => fs.existsSync(d));
}

export class ExternalSessionService {
  private readonly db: KeyCodeDatabase;
  private readonly channels: ChannelRegistry;
  private readonly claudeDir: string;
  private readonly codexDir: string;
  private readonly agyBrainDirs: readonly string[];
  private lastUsageSyncAtMs = 0;
  private usageSyncPromise: Promise<ExternalUsageSyncResult> | null = null;

  constructor(
    db: KeyCodeDatabase,
    channels: ChannelRegistry,
    opts?: ExternalSessionServiceOptions,
  ) {
    this.db = db;
    this.channels = channels;
    this.claudeDir = opts?.claudeDir ?? path.join(os.homedir(), ".claude", "projects");
    this.codexDir = opts?.codexDir ?? path.join(os.homedir(), ".codex", "sessions");
    this.agyBrainDirs = opts?.agyBrainDirs ?? defaultAgyBrainDirs();
  }

  async listSessions(opts?: {
    readonly source?: ExternalSessionSource | "all";
    readonly limit?: number;
  }): Promise<ExternalSessionSummary[]> {
    const filter = opts?.source ?? "all";
    const limit = Math.max(1, Math.min(80, Math.trunc(opts?.limit ?? 40)));
    const summaries: ExternalSessionSummary[] = [];

    if (filter === "all" || filter === "claude") {
      const files = await collectFilesRecursive(this.claudeDir, ".jsonl", 2);
      for (const filePath of files) {
        const s = await this.inspectClaudeFile(filePath);
        if (s) summaries.push(s);
      }
    }

    if (filter === "all" || filter === "codex") {
      const files = await collectFilesRecursive(this.codexDir, ".jsonl", 4);
      for (const filePath of files) {
        const s = await this.inspectCodexFile(filePath);
        if (s) summaries.push(s);
      }
    }

    if (filter === "all" || filter === "agy") {
      const seenAgy = new Set<string>();
      for (const brainDir of this.agyBrainDirs) {
        let entries: fs.Dirent[];
        try {
          entries = await fsp.readdir(brainDir, { withFileTypes: true });
        } catch {
          continue;
        }
        const subagentIds = readSubagentConversationIds(brainDir);
        const agyAccount = inferAgyAccountFromBrainDir(brainDir);
        for (const entry of entries) {
          const lowerId = entry.name.toLowerCase();
          if (!entry.isDirectory() || seenAgy.has(lowerId) || subagentIds.has(lowerId)) continue;
          const transcriptPath = path.join(brainDir, entry.name, ".system_generated", "logs", "transcript.jsonl");
          if (!fs.existsSync(transcriptPath)) continue;
          seenAgy.add(lowerId);
          const s = await this.inspectAgyTranscript(transcriptPath, entry.name, agyAccount);
          if (s) summaries.push(s);
        }
      }
    }

    summaries.sort((a, b) => b.updatedAt.localeCompare(a.updatedAt));
    return summaries.slice(0, limit);
  }

  async importSession(source: ExternalSessionSource, externalId: string): Promise<ExternalSessionImportResult> {
    const existing = this.db.findThreadByExternalSession(source, externalId);
    if (existing) {
      return { thread: existing, importedMessages: 0, alreadyImported: true };
    }

    const candidates = await this.listSessions({ source, limit: 80 });
    const target = candidates.find((c) => c.externalId === externalId && c.source === source);
    if (!target) {
      throw new Error("未找到对应的本机会话文件");
    }

    const raw = await fsp.readFile(target.filePath, "utf8");
    const parsed =
      source === "claude"
        ? parseClaudeJsonl(raw, target.filePath, target.updatedAt)
        : source === "codex"
          ? parseCodexJsonl(raw, target.filePath, target.updatedAt)
          : parseAgyTranscriptJsonl(raw, target.externalId, target.updatedAt);

    const cwd = target.cwd && fs.existsSync(target.cwd) ? target.cwd : os.homedir();
    const project = this.db.upsertProject({
      name: path.basename(cwd) || "Workspace",
      rootPath: cwd,
    });
    const channel = this.channels.listChannels().find((c) => c.driver === source && c.enabled);

    const thread = this.db.createThread({
      projectId: project.id,
      title: target.title,
      cwd,
      engine: source,
      channelId: channel?.id ?? null,
      provider: source === "claude" ? "anthropic" : source === "codex" ? "openai" : "agy",
      modelId: target.modelId,
    });

    if (source === "agy") {
      this.db.updateThread(thread.id, {
        agySessionId: target.externalId,
        ...(target.agyAccount ? { agyAccount: target.agyAccount } : {}),
      });
    } else {
      this.db.updateThread(thread.id, { harnessSessionId: target.externalId });
    }

    const slice = parsed.messages.slice(-MAX_IMPORTED_MESSAGES);
    for (let i = 0; i < slice.length; i += 1) {
      const m = slice[i]!;
      this.db.appendMessage({
        id: `imp_${crypto.randomUUID().replace(/-/g, "").slice(0, 12)}`,
        threadId: thread.id,
        role: m.role,
        text: m.text.slice(0, 32_000),
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: m.createdAt,
      });
    }

    const refreshed = this.db.getThreadSummary(thread.id) ?? thread;
    return { thread: refreshed, importedMessages: slice.length, alreadyImported: false };
  }

  /**
   * 增量扫描本机 Claude Code / Codex 会话 JSONL 中的 Token 用量并汇入 usage_ledger。
   */
  async syncExternalUsageToLedger(opts?: { readonly force?: boolean }): Promise<ExternalUsageSyncResult> {
    if (!opts?.force && Date.now() - this.lastUsageSyncAtMs < USAGE_SYNC_DEBOUNCE_MS) {
      return { scannedFiles: 0, syncedFiles: 0, syncedRows: 0 };
    }
    if (this.usageSyncPromise) return this.usageSyncPromise;

    this.usageSyncPromise = (async () => {
      let scannedFiles = 0;
      let syncedFiles = 0;
      let syncedRows = 0;
      const jobs: Array<{ readonly filePath: string; readonly kind: "claude" | "codex" }> = [];

      const claudeFiles = await collectFilesRecursive(this.claudeDir, ".jsonl", 2);
      for (const f of claudeFiles) jobs.push({ filePath: f, kind: "claude" });
      const codexFiles = await collectFilesRecursive(this.codexDir, ".jsonl", 4);
      for (const f of codexFiles) jobs.push({ filePath: f, kind: "codex" });

      const claudeCursors = this.db.listUsageScanCursors("claude_cli");
      const codexCursors = this.db.listUsageScanCursors("codex_cli");

      for (const job of jobs) {
        scannedFiles += 1;
        let st: fs.BigIntStats;
        try {
          st = await fsp.stat(job.filePath, { bigint: true });
        } catch {
          continue;
        }
        const size = Number(st.size);
        if (size === 0 || size > MAX_SCAN_FILE_BYTES) continue;
        const mtimeNs = st.mtimeNs.toString();
        const cursor = (job.kind === "claude" ? claudeCursors : codexCursors).get(job.filePath);
        if (!opts?.force && cursor && cursor.size === size && cursor.mtimeNs === mtimeNs) {
          continue;
        }
        let raw: string;
        try {
          raw = await fsp.readFile(job.filePath, "utf8");
        } catch {
          continue;
        }
        const fallbackIso = new Date(Number(st.mtimeMs)).toISOString();
        const parsed =
          job.kind === "claude"
            ? parseClaudeJsonl(raw, job.filePath, fallbackIso)
            : parseCodexJsonl(raw, job.filePath, fallbackIso);

        // 若该外部会话已由 Apsis harness 直接驱动记录过 usage_ledger，跳过重复入账
        const existingThread = this.db.findThreadByExternalSession(job.kind, parsed.externalId);
        const rowsToWrite = existingThread ? [] : parsed.usageRows;
        this.db.upsertExternalUsageLedgerEntries(rowsToWrite, {
          filePath: job.filePath,
          source: job.kind === "claude" ? "claude_cli" : "codex_cli",
          size,
          mtimeNs,
        });
        syncedFiles += 1;
        syncedRows += rowsToWrite.length;
      }

      this.lastUsageSyncAtMs = Date.now();
      return { scannedFiles, syncedFiles, syncedRows };
    })().finally(() => {
      this.usageSyncPromise = null;
    });

    return this.usageSyncPromise;
  }

  private async inspectClaudeFile(filePath: string): Promise<ExternalSessionSummary | null> {
    let st: fs.Stats;
    try {
      st = await fsp.stat(filePath);
    } catch {
      return null;
    }
    if (st.size === 0 || st.size > MAX_SCAN_FILE_BYTES) return null;
    const raw = await fsp.readFile(filePath, "utf8").catch(() => "");
    if (!raw) return null;
    const parsed = parseClaudeJsonl(raw, filePath, st.mtime.toISOString());
    if (parsed.messages.length === 0) return null;
    const firstUser = parsed.messages.find((m) => m.role === "user" && isUsefulUserPrompt(m.text));
    const lastMsg = parsed.messages[parsed.messages.length - 1]!;
    const imported = this.db.findThreadByExternalSession("claude", parsed.externalId);
    return {
      externalId: parsed.externalId,
      source: "claude",
      engine: "claude",
      title: firstUser ? cleanSnippet(firstUser.text, 56) : `Claude ${parsed.externalId.slice(0, 8)}`,
      preview: cleanSnippet(lastMsg.text, 96),
      cwd: parsed.cwd || os.homedir(),
      modelId: parsed.modelId,
      messageCount: parsed.messages.length,
      updatedAt: parsed.updatedAt,
      filePath,
      importedThreadId: imported?.id ?? null,
    };
  }

  private async inspectCodexFile(filePath: string): Promise<ExternalSessionSummary | null> {
    let st: fs.Stats;
    try {
      st = await fsp.stat(filePath);
    } catch {
      return null;
    }
    if (st.size === 0 || st.size > MAX_SCAN_FILE_BYTES) return null;
    const raw = await fsp.readFile(filePath, "utf8").catch(() => "");
    if (!raw) return null;
    const parsed = parseCodexJsonl(raw, filePath, st.mtime.toISOString());
    if (parsed.messages.length === 0) return null;
    const firstUser = parsed.messages.find((m) => m.role === "user" && isUsefulUserPrompt(m.text));
    const lastMsg = parsed.messages[parsed.messages.length - 1]!;
    const imported = this.db.findThreadByExternalSession("codex", parsed.externalId);
    return {
      externalId: parsed.externalId,
      source: "codex",
      engine: "codex",
      title: firstUser ? cleanSnippet(firstUser.text, 56) : `Codex ${parsed.externalId.slice(0, 8)}`,
      preview: cleanSnippet(lastMsg.text, 96),
      cwd: parsed.cwd || os.homedir(),
      modelId: parsed.modelId,
      messageCount: parsed.messages.length,
      updatedAt: parsed.updatedAt,
      filePath,
      importedThreadId: imported?.id ?? null,
    };
  }

  private async inspectAgyTranscript(
    filePath: string,
    externalId: string,
    agyAccount: string | null = null,
  ): Promise<ExternalSessionSummary | null> {
    let st: fs.Stats;
    try {
      st = await fsp.stat(filePath);
    } catch {
      return null;
    }
    if (st.size === 0 || st.size > MAX_SCAN_FILE_BYTES) return null;
    const raw = await fsp.readFile(filePath, "utf8").catch(() => "");
    if (!raw) return null;
    const parsed = parseAgyTranscriptJsonl(raw, externalId, st.mtime.toISOString());
    if (parsed.messages.length === 0) return null;
    const firstUser = parsed.messages.find((m) => m.role === "user" && isUsefulUserPrompt(m.text));
    const lastMsg = parsed.messages[parsed.messages.length - 1]!;
    const imported = this.db.findThreadByExternalSession("agy", externalId);
    const importedTitle = imported?.title?.trim();
    const resolvedTitle =
      importedTitle && importedTitle !== "新会话"
        ? importedTitle
        : firstUser
          ? cleanSnippet(firstUser.text, 56)
          : `Antigravity ${externalId.slice(0, 8)}`;
    return {
      externalId,
      source: "agy",
      engine: "agy",
      title: resolvedTitle,
      preview: cleanSnippet(lastMsg.text, 96),
      cwd: parsed.cwd || os.homedir(),
      modelId: parsed.modelId,
      messageCount: parsed.messages.length,
      updatedAt: parsed.updatedAt,
      filePath,
      importedThreadId: imported?.id ?? null,
      agyAccount,
    };
  }
}
