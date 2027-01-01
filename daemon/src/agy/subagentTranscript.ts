import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

/**
 * 读取 agy 子代理（含 invoke_subagent、swarm worker、run_workflow 及嵌套子孙代理）的列表、遥测与原生对话记录。
 *
 * agy 把每个会话（含子代理）的步骤写在影子 HOME 下
 * `.gemini/antigravity-cli/brain/<conversationId>/.system_generated/logs/transcript.jsonl`（含完整版 `transcript_full.jsonl`），
 * 并在 `conversation_summaries.db` 里用 `parent_conversation_id` 标明归属与运行状态。
 * 这里只读取已完成写入的行，读到半个 JSON 行时忽略该行，下一轮轮询自然补齐。
 */

export type AgySubagentStatus = "running" | "completed" | "failed" | "killed" | "unknown";

export type AgySubagentStepKind = "user" | "agent" | "thinking" | "tool";

export interface AgySubagentStep {
  readonly kind: AgySubagentStepKind;
  readonly text: string;
  /** 仅 kind=user 且来源于代理间 SYSTEM_MESSAGE 时出现。 */
  readonly sender?: string;
  /** 仅 kind=tool 时出现。 */
  readonly toolName?: string;
  /** 工具关键参数摘要（如文件路径 / 命令 / 消息正文 / 目标角色）。 */
  readonly toolArgs?: string;
  readonly status?: "running" | "completed" | "error";
  /** 紧凑日志中存在截断字段时为 true，可按需带 ?full=1 展开完整日志。 */
  readonly truncated?: boolean;
}

export interface AgySubagentTelemetry {
  readonly model: string | null;
  readonly inputTokens: number;
  readonly outputTokens: number;
  readonly cacheReadTokens: number;
  readonly durationMs: number | null;
}

export interface AgySubagentSummary {
  readonly childId: string;
  readonly parentId: string;
  readonly directParentId: string;
  readonly depth: number;
  readonly status: AgySubagentStatus;
  readonly title: string | null;
  readonly agentName: string | null;
  readonly preview: string | null;
  readonly stepCount: number;
  readonly killed: boolean;
  readonly updatedAt: string | null;
  readonly hasTranscript: boolean;
}

export interface AgySubagentTranscript {
  readonly childId: string;
  readonly parentId: string;
  readonly directParentId?: string;
  readonly depth?: number;
  readonly title?: string | null;
  readonly agentName?: string | null;
  readonly stepCount?: number;
  readonly killed?: boolean;
  readonly updatedAt?: string | null;
  readonly status: AgySubagentStatus;
  readonly telemetry?: AgySubagentTelemetry;
  readonly hasTruncatedSteps?: boolean;
  readonly fullLoaded?: boolean;
  readonly steps: readonly AgySubagentStep[];
}

export class AgySubagentError extends Error {
  readonly code: "INVALID_ID" | "NOT_FOUND" | "FORBIDDEN" | "TOO_LARGE";

  constructor(code: AgySubagentError["code"], message: string) {
    super(message);
    this.name = "AgySubagentError";
    this.code = code;
  }
}

const UUID_PATTERN =
  /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
const LABELED_ID_IN_TEXT_RE =
  /["']?(?:conversationId|conversation_id|subagent_id|subagentId|agent_id|agentId)["']?\s*[:=]\s*["']?([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/i;
const MAX_TRANSCRIPT_BYTES = 8 * 1024 * 1024;
const MAX_FULL_TRANSCRIPT_BYTES = 16 * 1024 * 1024;
const DEFAULT_STEP_LIMIT = 400;
const DEFAULT_STEP_TEXT_LIMIT = 8_000;
const FULL_STEP_TEXT_LIMIT = 32_000;
const MAX_ANCESTOR_DEPTH = 8;

const PRIORITY_ID_KEYS = [
  "conversationId",
  "conversation_id",
  "subagent_id",
  "subagentId",
  "agent_id",
  "agentId",
  "session_id",
  "cascade_id",
  "recipient",
  "Recipient",
] as const;

/** 从工具输入/输出里定位子代理的原生会话 ID（优先识别新版 agy 的 conversationId）。 */
export function findNativeSubagentId(value: unknown): string | null {
  if (typeof value === "string") {
    const labeled = LABELED_ID_IN_TEXT_RE.exec(value)?.[1];
    if (labeled) return labeled.toLowerCase();
    return UUID_PATTERN.exec(value)?.[0]?.toLowerCase() ?? null;
  }
  if (Array.isArray(value)) {
    for (const item of value) {
      const id = findNativeSubagentId(item);
      if (id) return id;
    }
    return null;
  }
  if (!value || typeof value !== "object") return null;
  const record = value as Record<string, unknown>;
  for (const key of PRIORITY_ID_KEYS) {
    const hit = record[key];
    if (typeof hit === "string") {
      const id = UUID_PATTERN.exec(hit)?.[0];
      if (id) return id.toLowerCase();
    }
  }
  for (const nested of Object.values(record)) {
    const id = findNativeSubagentId(nested);
    if (id) return id;
  }
  return null;
}

function appDataRoot(homePath: string, profileDir?: string | null): string {
  if (profileDir?.trim()) {
    const managed = path.join(profileDir.trim(), "antigravity-acp");
    if (fs.existsSync(managed)) return managed;
  }
  return path.join(homePath, ".gemini", "antigravity-cli");
}

function brainRoot(homePath: string, profileDir?: string | null): string {
  return path.join(appDataRoot(homePath, profileDir), "brain");
}

function summaryDbPath(homePath: string, profileDir?: string | null): string {
  return path.join(appDataRoot(homePath, profileDir), "conversation_summaries.db");
}

function openReadOnlySummaryDb(dbPath: string): DatabaseSync {
  const db = new DatabaseSync(dbPath, { readOnly: true });
  try {
    db.exec("PRAGMA busy_timeout = 3000;");
  } catch {
    // 某些只读环境可能拒绝 PRAGMA，忽略继续尝试查询
  }
  return db;
}

interface SummaryRow {
  readonly conversation_id: string;
  readonly status?: string | null;
  readonly parent_conversation_id?: string | null;
  readonly title?: string | null;
  readonly agent_name?: string | null;
  readonly preview?: string | null;
  readonly step_count?: number | null;
  readonly killed?: number | boolean | null;
  readonly not_fully_idle?: number | boolean | null;
  readonly updated_at?: string | null;
}

interface NativeSubagentState {
  readonly ownership: "matched" | "foreign" | "unavailable";
  readonly status: AgySubagentStatus;
  readonly depth: number;
  readonly directParentId: string | null;
  readonly title: string | null;
  readonly agentName: string | null;
  readonly preview: string | null;
  readonly stepCount: number;
  readonly killed: boolean;
  readonly updatedAt: string | null;
}

function readTableColumns(db: DatabaseSync): Set<string> {
  try {
    const cols = db.prepare("PRAGMA table_info(conversation_summaries)").all() as { name?: string }[];
    return new Set(cols.map((c) => (typeof c.name === "string" ? c.name.toLowerCase() : "")));
  } catch {
    return new Set();
  }
}

function buildSummarySelectColumns(cols: ReadonlySet<string>): string {
  const fields = ["conversation_id", "status", "parent_conversation_id"];
  if (cols.has("title")) fields.push("title");
  if (cols.has("agent_name")) fields.push("agent_name");
  if (cols.has("preview")) fields.push("preview");
  if (cols.has("step_count")) fields.push("step_count");
  if (cols.has("killed")) fields.push("killed");
  if (cols.has("not_fully_idle")) fields.push("not_fully_idle");
  if (cols.has("updated_at")) {
    fields.push("updated_at");
  } else if (cols.has("last_modified_time")) {
    fields.push("last_modified_time AS updated_at");
  }
  return fields.join(", ");
}

function normalizeOptionalText(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  return trimmed ? trimmed : null;
}

function isTruthyFlag(value: unknown): boolean {
  return value === true || value === 1 || value === "1" || value === "true";
}

function normalizeStepCount(value: unknown): number {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.trunc(n) : 0;
}

function resolveRowStatus(row: SummaryRow): AgySubagentStatus {
  if (isTruthyFlag(row.killed)) return "killed";
  const mapped = mapStatus(row.status ?? undefined);
  if (mapped === "completed" && isTruthyFlag(row.not_fully_idle)) {
    return "running";
  }
  return mapped;
}

/**
 * 归属校验（大小写无关，支持沿 parent_conversation_id 向上回溯多层祖先链）：
 * 只要 childId 是 parentId 的直接子代理或嵌套子孙代理（如 run_workflow / swarm worker 帮手），即允许读取。
 */
function readNativeState(
  homePath: string,
  parentId: string,
  childId: string,
  profileDir?: string | null,
): NativeSubagentState {
  const emptyState: NativeSubagentState = {
    ownership: "unavailable",
    status: "unknown",
    depth: 1,
    directParentId: null,
    title: null,
    agentName: null,
    preview: null,
    stepCount: 0,
    killed: false,
    updatedAt: null,
  };
  const dbPath = summaryDbPath(homePath, profileDir);
  if (!fs.existsSync(dbPath)) return emptyState;
  const normParent = parentId.trim().toLowerCase();
  const normChild = childId.trim().toLowerCase();
  let db: DatabaseSync | null = null;
  try {
    db = openReadOnlySummaryDb(dbPath);
    const cols = readTableColumns(db);
    if (!cols.has("conversation_id") || !cols.has("parent_conversation_id")) {
      return emptyState;
    }
    const selectCols = buildSummarySelectColumns(cols);
    const stmt = db.prepare(`SELECT ${selectCols} FROM conversation_summaries WHERE LOWER(conversation_id) = ?`);

    const childRow = stmt.get(normChild) as unknown as SummaryRow | undefined;
    if (!childRow) return emptyState;

    const directParent = normalizeOptionalText(childRow.parent_conversation_id)?.toLowerCase() ?? null;
    if (!directParent) {
      // 顶层会话没有 parent_conversation_id，绝不允许当子代理跨会话读取。
      return { ...emptyState, ownership: "foreign", depth: 0 };
    }

    let cursor: string | null = directParent;
    let depth = 1;
    const visited = new Set<string>([normChild]);
    while (cursor && depth <= MAX_ANCESTOR_DEPTH) {
      if (cursor === normParent) {
        return {
          ownership: "matched",
          status: resolveRowStatus(childRow),
          depth,
          directParentId: directParent,
          title: normalizeOptionalText(childRow.title),
          agentName: normalizeOptionalText(childRow.agent_name),
          preview: normalizeOptionalText(childRow.preview),
          stepCount: normalizeStepCount(childRow.step_count),
          killed: isTruthyFlag(childRow.killed),
          updatedAt: normalizeOptionalText(childRow.updated_at),
        };
      }
      if (visited.has(cursor)) break;
      visited.add(cursor);
      const ancestor = stmt.get(cursor) as unknown as SummaryRow | undefined;
      cursor = normalizeOptionalText(ancestor?.parent_conversation_id)?.toLowerCase() ?? null;
      depth += 1;
    }

    return { ...emptyState, ownership: "foreign", depth: 0, directParentId: directParent };
  } catch {
    return emptyState;
  } finally {
    db?.close();
  }
}

export interface ListSubagentsInput {
  readonly homePath: string;
  readonly parentId: string;
  /** 托管运行时独立 `GEMINI_HOME`（优先扫描 `<profileDir>/antigravity-acp`）。 */
  readonly profileDir?: string | null;
}

/** 递归列出某父会话在 agy 本地数据库中的全部子孙代理（含实时运行态、角色名、步数与层级深度）。 */
export function listAgySubagents(input: ListSubagentsInput): AgySubagentSummary[] {
  const parentId = input.parentId.trim().toLowerCase();
  if (!parentId) return [];
  const dbPath = summaryDbPath(input.homePath, input.profileDir);
  if (!fs.existsSync(dbPath)) return [];

  let db: DatabaseSync | null = null;
  try {
    db = openReadOnlySummaryDb(dbPath);
    const cols = readTableColumns(db);
    if (!cols.has("conversation_id") || !cols.has("parent_conversation_id")) return [];
    const selectCols = buildSummarySelectColumns(cols);
    const rows = db
      .prepare(`SELECT ${selectCols} FROM conversation_summaries WHERE parent_conversation_id IS NOT NULL AND parent_conversation_id != ''`)
      .all() as unknown as SummaryRow[];

    const byParent = new Map<string, SummaryRow[]>();
    for (const row of rows) {
      const p = normalizeOptionalText(row.parent_conversation_id)?.toLowerCase();
      if (!p) continue;
      const list = byParent.get(p);
      if (list) list.push(row);
      else byParent.set(p, [row]);
    }

    const root = brainRoot(input.homePath, input.profileDir);
    const results: AgySubagentSummary[] = [];
    const visited = new Set<string>([parentId]);
    const queue: { id: string; depth: number }[] = [{ id: parentId, depth: 0 }];

    while (queue.length > 0) {
      const current = queue.shift()!;
      if (current.depth >= MAX_ANCESTOR_DEPTH) continue;
      const children = byParent.get(current.id) ?? [];
      for (const child of children) {
        const cid = normalizeOptionalText(child.conversation_id)?.toLowerCase();
        if (!cid || visited.has(cid)) continue;
        visited.add(cid);
        const nextDepth = current.depth + 1;
        const transcriptPath = path.join(root, cid, ".system_generated", "logs", "transcript.jsonl");
        results.push({
          childId: cid,
          parentId,
          directParentId: current.id,
          depth: nextDepth,
          status: resolveRowStatus(child),
          title: normalizeOptionalText(child.title),
          agentName: normalizeOptionalText(child.agent_name),
          preview: normalizeOptionalText(child.preview),
          stepCount: normalizeStepCount(child.step_count),
          killed: isTruthyFlag(child.killed),
          updatedAt: normalizeOptionalText(child.updated_at),
          hasTranscript: fs.existsSync(transcriptPath),
        });
        queue.push({ id: cid, depth: nextDepth });
      }
    }

    // 排序：运行中优先，其次按深度升序、最后按更新时间倒序
    results.sort((a, b) => {
      const aRun = a.status === "running" ? 1 : 0;
      const bRun = b.status === "running" ? 1 : 0;
      if (aRun !== bRun) return bRun - aRun;
      if (a.depth !== b.depth) return a.depth - b.depth;
      return (b.updatedAt ?? "").localeCompare(a.updatedAt ?? "");
    });
    return results;
  } catch {
    return [];
  } finally {
    db?.close();
  }
}

function mapStatus(raw: string | undefined): AgySubagentStatus {
  if (!raw) return "unknown";
  if (raw === "CASCADE_RUN_STATUS_RUNNING" || raw.includes("RUNNING")) return "running";
  if (raw === "CASCADE_RUN_STATUS_IDLE" || raw.includes("IDLE") || raw.includes("COMPLETED")) return "completed";
  if (raw.includes("ERROR") || raw.includes("FAILED")) return "failed";
  return "unknown";
}

interface RawStep {
  readonly type?: unknown;
  readonly source?: unknown;
  readonly status?: unknown;
  readonly content?: unknown;
  readonly thinking?: unknown;
  readonly tool_calls?: unknown;
  readonly model?: unknown;
  readonly input_tokens?: unknown;
  readonly output_tokens?: unknown;
  readonly cache_read_tokens?: unknown;
  readonly created_at?: unknown;
  readonly truncated_fields?: unknown;
}

function textOf(value: unknown): string {
  return typeof value === "string" ? value : "";
}

function nonNegInt(value: unknown): number {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.trunc(n) : 0;
}

function parseTimestampMs(value: unknown): number | null {
  if (typeof value !== "string" || !value.trim()) return null;
  const ms = Date.parse(value);
  return Number.isFinite(ms) ? ms : null;
}

function unquoteTranscriptArg(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  if ((trimmed.startsWith('"') && trimmed.endsWith('"')) || (trimmed.startsWith("'") && trimmed.endsWith("'"))) {
    try {
      const parsed = JSON.parse(trimmed);
      if (typeof parsed === "string" && parsed.trim()) return parsed.trim();
    } catch {
      const inner = trimmed.slice(1, -1).trim();
      return inner || null;
    }
  }
  return trimmed;
}

function extractToolCallInfo(call: unknown): { readonly name: string; readonly argsSummary?: string } {
  if (!call || typeof call !== "object") return { name: "tool" };
  const rec = call as { name?: unknown; args?: unknown; arguments?: unknown };
  const name = typeof rec.name === "string" && rec.name.trim() ? rec.name.trim() : "tool";
  const argsObj =
    rec.args && typeof rec.args === "object"
      ? (rec.args as Record<string, unknown>)
      : rec.arguments && typeof rec.arguments === "object"
        ? (rec.arguments as Record<string, unknown>)
        : null;
  if (!argsObj) return { name };

  if (name === "swarm") {
    const action = unquoteTranscriptArg(argsObj.action) ?? "status";
    const target = unquoteTranscriptArg(argsObj.name) ?? unquoteTranscriptArg(argsObj.title) ?? unquoteTranscriptArg(argsObj.channel);
    const op = unquoteTranscriptArg(argsObj.op);
    const summary = [action, op, target].filter(Boolean).join(" ");
    return { name, argsSummary: summary.slice(0, 110) };
  }
  if (name === "post_message") {
    const ch = unquoteTranscriptArg(argsObj.channel);
    const txt = (unquoteTranscriptArg(argsObj.text) ?? "").replace(/\s+/g, " ");
    const prefix = ch && ch !== "main" ? `#${ch} ` : "";
    const combined = `${prefix}${txt}`.trim();
    return combined
      ? { name, argsSummary: combined.length > 110 ? `${combined.slice(0, 110)}…` : combined }
      : { name };
  }
  if (name === "read_board") {
    const ch = unquoteTranscriptArg(argsObj.channel);
    const since = argsObj.since !== undefined ? String(argsObj.since) : null;
    const isStatus = argsObj.status === true || argsObj.status === "true";
    const summary = isStatus
      ? "status"
      : since
        ? `${ch && ch !== "main" ? `#${ch} ` : ""}since #${since}`
        : ch && ch !== "main"
          ? `#${ch}`
          : "board";
    return { name, argsSummary: summary };
  }
  if (name === "swarm_wait") {
    const since = argsObj.since !== undefined ? String(argsObj.since) : null;
    const mentionsOnly = argsObj.mentions_only !== false && argsObj.mentions_only !== "false";
    const summary = since ? `since #${since} (${mentionsOnly ? "mentions" : "all"})` : mentionsOnly ? "mentions" : "all";
    return { name, argsSummary: summary };
  }

  // send_message 优先展示消息正文；generate_image 优先展示图片名或绘制提示词
  const preferredKeys =
    name === "send_message"
      ? ["Message", "message", "Recipient", "recipient"]
      : name === "generate_image" || name === "edit_image"
        ? ["ImageName", "imageName", "Prompt", "prompt", "Description"]
        : [
            "Path",
            "path",
            "CommandLine",
            "command",
            "toolSummary",
            "ImageName",
            "Prompt",
            "Role",
            "TypeName",
            "query",
            "Query",
            "Pattern",
            "Description",
            "Message",
            "text",
            "name",
            "action",
            "Recipient",
          ];

  for (const key of preferredKeys) {
    const val = unquoteTranscriptArg(argsObj[key]);
    if (val) {
      const compact = val.replace(/\s+/g, " ");
      return { name, argsSummary: compact.length > 110 ? `${compact.slice(0, 110)}…` : compact };
    }
  }
  return { name };
}

/**
 * 解析 agy 子代理里的 SYSTEM_MESSAGE（派发任务与父/兄弟代理发来的 [Message]）。
 * 跳过系统框架注入的 PreInvocation 记忆回忆和服务器重启 Notice，避免噪声刷屏。
 */
function parseSystemAgentMessage(content: string): { readonly text: string; readonly sender?: string } | null {
  const trimmed = content.trim();
  if (!trimmed) return null;
  if (
    trimmed.includes("injected by a PreInvocation hook") ||
    trimmed.includes("All your subagents and background tasks have been stopped")
  ) {
    return null;
  }
  const userReq = /<USER_REQUEST>\s*([\s\S]*?)\s*<\/USER_REQUEST>/u.exec(trimmed)?.[1]?.trim();
  if (userReq) return { text: userReq };

  const msgMatch = /\[Message\][^\n]*?sender=([^\s\]]+)[^\n]*?content=([\s\S]+)$/u.exec(trimmed);
  if (msgMatch?.[2]) {
    const senderRaw = msgMatch[1]?.trim() ?? "";
    const body = msgMatch[2].replace(/<\/SYSTEM_MESSAGE>\s*$/u, "").trim();
    if (!body || body.startsWith("[Notice]")) return null;
    const sender = senderRaw === "system" ? "system" : senderRaw.length > 12 ? senderRaw.slice(0, 8) : senderRaw;
    return { text: body, sender };
  }
  return null;
}

function bound(text: string, limit: number): string {
  return text.length > limit ? `${text.slice(0, limit)}\n…（已截断 ${text.length - limit} 字符）` : text;
}

export interface ParsedSubagentTranscriptData {
  readonly steps: AgySubagentStep[];
  readonly telemetry: AgySubagentTelemetry;
  readonly hasTruncatedSteps: boolean;
}

/** 解析 transcript.jsonl，返回步骤流 + 单子代理模型/Token/耗时遥测 + 截断标记。 */
export function parseSubagentTranscriptDetailed(
  text: string,
  status: AgySubagentStatus,
  options: { stepLimit?: number; textLimit?: number } = {},
): ParsedSubagentTranscriptData {
  const stepLimit = options.stepLimit ?? DEFAULT_STEP_LIMIT;
  const textLimit = options.textLimit ?? DEFAULT_STEP_TEXT_LIMIT;
  const lines = text.split("\n");
  // 最后一行可能是正在写入的半截 JSON，直接丢弃等下次轮询。
  if (lines.at(-1)?.trim()) {
    try {
      JSON.parse(lines.at(-1) ?? "");
    } catch {
      lines.pop();
    }
  }

  const steps: AgySubagentStep[] = [];
  /** PLANNER_RESPONSE 里声明、等待随后 GENERIC 步配对的工具调用。 */
  const pendingCalls: unknown[] = [];

  let lastModel: string | null = null;
  let inputTokens = 0;
  let outputTokens = 0;
  let cacheReadTokens = 0;
  let firstTsMs: number | null = null;
  let lastTsMs: number | null = null;
  let hasTruncatedSteps = false;

  for (const line of lines) {
    if (!line.trim()) continue;
    let raw: RawStep;
    try {
      raw = JSON.parse(line) as RawStep;
    } catch {
      continue;
    }
    const ts = parseTimestampMs(raw.created_at);
    if (ts !== null) {
      if (firstTsMs === null || ts < firstTsMs) firstTsMs = ts;
      if (lastTsMs === null || ts > lastTsMs) lastTsMs = ts;
    }

    const type = textOf(raw.type);
    const content = textOf(raw.content);
    const truncated = Array.isArray(raw.truncated_fields) && raw.truncated_fields.length > 0;
    if (truncated) hasTruncatedSteps = true;

    if (type === "USER_INPUT") {
      const inner = /<USER_REQUEST>\s*([\s\S]*?)\s*<\/USER_REQUEST>/u.exec(content)?.[1] ?? content;
      if (inner.trim()) {
        steps.push({
          kind: "user",
          text: bound(inner.trim(), textLimit),
          ...(truncated ? { truncated: true } : {}),
        });
      }
      continue;
    }

    if (type === "SYSTEM_MESSAGE") {
      const parsedMsg = parseSystemAgentMessage(content);
      if (parsedMsg) {
        steps.push({
          kind: "user",
          text: bound(parsedMsg.text, textLimit),
          ...(parsedMsg.sender ? { sender: parsedMsg.sender } : {}),
          ...(truncated ? { truncated: true } : {}),
        });
      }
      continue;
    }

    const thinking = textOf(raw.thinking).trim();
    if (thinking) {
      steps.push({
        kind: "thinking",
        text: bound(thinking, textLimit),
        ...(truncated ? { truncated: true } : {}),
      });
    }

    if (type === "PLANNER_RESPONSE") {
      if (typeof raw.model === "string" && raw.model.trim()) {
        lastModel = raw.model.trim();
      }
      inputTokens += nonNegInt(raw.input_tokens);
      outputTokens += nonNegInt(raw.output_tokens);
      cacheReadTokens += nonNegInt(raw.cache_read_tokens);

      // 工具名与参数记在这一步的 tool_calls 上，真正输出落在随后的 GENERIC 步，先排队再配对。
      if (Array.isArray(raw.tool_calls)) pendingCalls.push(...raw.tool_calls);
      if (content.trim()) {
        steps.push({
          kind: "agent",
          text: bound(content.trim(), textLimit),
          ...(truncated ? { truncated: true } : {}),
        });
      }
      continue;
    }

    // 仅在 MODEL 产出的工具结果步消费 pendingCalls，防止穿插的 SYSTEM_MESSAGE 等非工具步造成并行工具名永久错位。
    if (raw.source !== "MODEL") continue;
    const pendingCall = pendingCalls.shift();
    if (!content.trim() && !pendingCall) continue;
    const callInfo = extractToolCallInfo(pendingCall);
    steps.push({
      kind: "tool",
      toolName: callInfo.name,
      ...(callInfo.argsSummary ? { toolArgs: callInfo.argsSummary } : {}),
      text: content.trim() ? bound(content.trim(), textLimit) : "（无文本输出）",
      status: raw.status === "ERROR" ? "error" : "completed",
      ...(truncated ? { truncated: true } : {}),
    });
  }

  // 运行中的子代理若仍有未返回结果的在途工具调用，展示为 running 步，避免界面看起来卡住。
  if (status === "running" && pendingCalls.length > 0) {
    for (const inflight of pendingCalls) {
      const callInfo = extractToolCallInfo(inflight);
      steps.push({
        kind: "tool",
        toolName: callInfo.name,
        ...(callInfo.argsSummary ? { toolArgs: callInfo.argsSummary } : {}),
        text: "正在执行…",
        status: "running",
      });
    }
  }

  const finalSteps =
    steps.length > stepLimit
      ? [
          ...steps.slice(0, 1),
          { kind: "agent" as const, text: `（省略 ${steps.length - 1 - Math.max(1, stepLimit - 2)} 步）` },
          ...steps.slice(-Math.max(1, stepLimit - 2)),
        ]
      : steps;

  return {
    steps: finalSteps,
    telemetry: {
      model: lastModel,
      inputTokens,
      outputTokens,
      cacheReadTokens,
      durationMs: firstTsMs !== null && lastTsMs !== null && lastTsMs >= firstTsMs ? lastTsMs - firstTsMs : null,
    },
    hasTruncatedSteps,
  };
}

/** 把 transcript.jsonl 转成客户端可渲染的步骤流（向后兼容旧签名）。 */
export function parseSubagentTranscript(
  text: string,
  status: AgySubagentStatus,
  options: { stepLimit?: number; textLimit?: number } = {},
): AgySubagentStep[] {
  return parseSubagentTranscriptDetailed(text, status, options).steps;
}

export interface ReadSubagentTranscriptInput {
  readonly homePath: string;
  readonly parentId: string;
  readonly childId: string;
  readonly profileDir?: string | null;
  readonly full?: boolean;
  readonly stepLimit?: number;
  readonly textLimit?: number;
}

export function readAgySubagentTranscript(input: ReadSubagentTranscriptInput): AgySubagentTranscript {
  const childId = input.childId.trim().toLowerCase();
  if (!UUID_PATTERN.test(childId) || UUID_PATTERN.exec(childId)?.[0] !== childId) {
    throw new AgySubagentError("INVALID_ID", `非法的子代理 ID: ${input.childId}`);
  }

  const state = readNativeState(input.homePath, input.parentId.trim().toLowerCase(), childId, input.profileDir);
  if (state.ownership === "foreign") {
    throw new AgySubagentError("FORBIDDEN", "该子代理不属于当前会话");
  }

  const root = brainRoot(input.homePath, input.profileDir);
  const logsDir = path.join(root, childId, ".system_generated", "logs");
  const wantFull = input.full === true;
  const fullFile = path.join(logsDir, "transcript_full.jsonl");
  const compactFile = path.join(logsDir, "transcript.jsonl");
  const useFullFile = wantFull && fs.existsSync(fullFile);
  const targetFilename = useFullFile ? "transcript_full.jsonl" : "transcript.jsonl";
  const file = useFullFile ? fullFile : compactFile;

  let resolved: string;
  try {
    resolved = fs.realpathSync(file);
  } catch {
    throw new AgySubagentError("NOT_FOUND", "子代理对话尚未产生记录");
  }
  // 防止子代理日志被软链到影子 HOME 之外（账号之间不该互读）。
  const expected = path.join(fs.realpathSync(root), childId, ".system_generated", "logs", targetFilename);
  if (resolved !== expected) {
    throw new AgySubagentError("FORBIDDEN", "子代理日志指向非法位置");
  }

  const size = fs.statSync(resolved).size;
  const maxBytes = useFullFile ? MAX_FULL_TRANSCRIPT_BYTES : MAX_TRANSCRIPT_BYTES;
  if (size > maxBytes) {
    throw new AgySubagentError("TOO_LARGE", "子代理对话记录过大");
  }
  const text = fs.readFileSync(resolved, "utf8");
  const parsed = parseSubagentTranscriptDetailed(text, state.status, {
    stepLimit: input.stepLimit,
    textLimit: input.textLimit ?? (useFullFile ? FULL_STEP_TEXT_LIMIT : DEFAULT_STEP_TEXT_LIMIT),
  });
  return {
    childId,
    parentId: input.parentId,
    directParentId: state.directParentId ?? input.parentId,
    depth: state.depth,
    title: state.title,
    agentName: state.agentName,
    stepCount: state.stepCount > 0 ? state.stepCount : parsed.steps.length,
    killed: state.killed,
    updatedAt: state.updatedAt,
    status: state.status,
    telemetry: parsed.telemetry,
    hasTruncatedSteps: parsed.hasTruncatedSteps,
    fullLoaded: useFullFile,
    steps: parsed.steps,
  };
}

const MAX_SUBAGENT_ASSET_BYTES = 15 * 1024 * 1024;
const ALLOWED_IMAGE_MIME_BY_EXT: Record<string, string> = {
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".gif": "image/gif",
};

export interface ReadSubagentAssetInput {
  readonly homePath: string;
  readonly parentId: string;
  readonly childId: string;
  readonly assetPath: string;
  readonly profileDir?: string | null;
}

export interface AgySubagentAsset {
  readonly fileName: string;
  readonly mimeType: string;
  readonly buffer: Buffer;
}

/**
 * 安全读取子代理在父/子 brain 目录内生成的图片文件（供手机端内嵌缩略图与放大预览）：
 * - 校验子代理归属关系（防跨会话越权）；
 * - 仅允许常见图片扩展名（png/jpg/jpeg/webp/gif），单文件上限 15MB；
 * - 严防 `..` 路径穿越与软链逃逸到父/子 brain 目录之外。
 */
export function readAgySubagentAsset(input: ReadSubagentAssetInput): AgySubagentAsset {
  const childId = input.childId.trim().toLowerCase();
  const parentId = input.parentId.trim().toLowerCase();
  if (!UUID_PATTERN.test(childId) || UUID_PATTERN.exec(childId)?.[0] !== childId) {
    throw new AgySubagentError("INVALID_ID", `非法的子代理 ID: ${input.childId}`);
  }
  if (!UUID_PATTERN.test(parentId) || UUID_PATTERN.exec(parentId)?.[0] !== parentId) {
    throw new AgySubagentError("INVALID_ID", `非法的父会话 ID: ${input.parentId}`);
  }

  const rawAsset = input.assetPath.trim();
  if (!rawAsset || rawAsset.includes("\0") || /(?:^|[/\\])\.\.(?:[/\\]|$)/.test(rawAsset)) {
    throw new AgySubagentError("FORBIDDEN", "非法的资源路径");
  }

  const state = readNativeState(input.homePath, parentId, childId, input.profileDir);
  if (state.ownership === "foreign") {
    throw new AgySubagentError("FORBIDDEN", "该子代理不属于当前会话");
  }

  const fileName = path.basename(rawAsset);
  const ext = path.extname(fileName).toLowerCase();
  const mimeType = ALLOWED_IMAGE_MIME_BY_EXT[ext];
  if (!mimeType || !fileName || fileName === "." || fileName === "..") {
    throw new AgySubagentError("FORBIDDEN", "仅支持预览图片资源文件");
  }

  const root = brainRoot(input.homePath, input.profileDir);
  const allowedDirs = [
    path.join(root, childId),
    path.join(root, parentId),
    path.join(root, childId, ".user_uploaded"),
    path.join(root, parentId, ".user_uploaded"),
  ];
  const resolvedAllowedRoots: string[] = [];
  for (const dir of allowedDirs) {
    try {
      resolvedAllowedRoots.push(fs.realpathSync(dir));
    } catch {
      // 目录不存在时跳过
    }
  }

  // 优先尝试原始绝对路径（须落在合法目录内），否则在子/父 brain 目录按文件名查找
  const candidates: string[] = [];
  if (path.isAbsolute(rawAsset)) {
    candidates.push(rawAsset);
  }
  for (const dir of allowedDirs) {
    candidates.push(path.join(dir, fileName));
  }

  let sawEscape = false;
  for (const candidate of candidates) {
    if (!fs.existsSync(candidate)) continue;
    let resolved: string;
    try {
      resolved = fs.realpathSync(candidate);
    } catch {
      continue;
    }
    const insideAllowed = resolvedAllowedRoots.some(
      (allowedRoot) => resolved.startsWith(allowedRoot + path.sep),
    );
    if (!insideAllowed) {
      sawEscape = true;
      continue;
    }
    const stat = fs.statSync(resolved);
    if (!stat.isFile()) continue;
    if (stat.size > MAX_SUBAGENT_ASSET_BYTES) {
      throw new AgySubagentError("TOO_LARGE", "图片文件过大，无法预览");
    }
    return {
      fileName,
      mimeType,
      buffer: fs.readFileSync(resolved),
    };
  }

  if (sawEscape) {
    throw new AgySubagentError("FORBIDDEN", "图片资源指向非法位置");
  }
  throw new AgySubagentError("NOT_FOUND", `找不到图片资源: ${fileName}`);
}
