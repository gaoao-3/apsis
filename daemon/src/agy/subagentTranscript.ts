import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

/**
 * 读取 agy 子代理（含 invoke_subagent、swarm worker、run_workflow 及嵌套子孙代理）的列表与原生对话记录。
 *
 * agy 把每个会话（含子代理）的步骤写在影子 HOME 下
 * `.gemini/antigravity-cli/brain/<conversationId>/.system_generated/logs/transcript.jsonl`，
 * 并在 `conversation_summaries.db` 里用 `parent_conversation_id` 标明归属与运行状态。
 * 这里只读取已完成写入的行，读到半个 JSON 行时忽略该行，下一轮轮询自然补齐。
 */

export type AgySubagentStatus = "running" | "completed" | "failed" | "unknown";

export type AgySubagentStepKind = "user" | "agent" | "thinking" | "tool";

export interface AgySubagentStep {
  readonly kind: AgySubagentStepKind;
  readonly text: string;
  /** 仅 kind=tool 时出现。 */
  readonly toolName?: string;
  /** 工具关键参数摘要（如文件路径 / 命令 / 目标角色）。 */
  readonly toolArgs?: string;
  readonly status?: "completed" | "error";
}

export interface AgySubagentSummary {
  readonly childId: string;
  readonly parentId: string;
  readonly directParentId: string;
  readonly depth: number;
  readonly status: AgySubagentStatus;
  readonly title: string | null;
  readonly updatedAt: string | null;
  readonly hasTranscript: boolean;
}

export interface AgySubagentTranscript {
  readonly childId: string;
  readonly parentId: string;
  readonly directParentId?: string;
  readonly depth?: number;
  readonly title?: string | null;
  readonly updatedAt?: string | null;
  readonly status: AgySubagentStatus;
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
const MAX_TRANSCRIPT_BYTES = 8 * 1024 * 1024;
const DEFAULT_STEP_LIMIT = 400;
const DEFAULT_STEP_TEXT_LIMIT = 8_000;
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
  if (typeof value === "string") return UUID_PATTERN.exec(value)?.[0]?.toLowerCase() ?? null;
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

function brainRoot(homePath: string): string {
  return path.join(homePath, ".gemini", "antigravity-cli", "brain");
}

function summaryDbPath(homePath: string): string {
  return path.join(homePath, ".gemini", "antigravity-cli", "conversation_summaries.db");
}

interface SummaryRow {
  readonly conversation_id: string;
  readonly status?: string | null;
  readonly parent_conversation_id?: string | null;
  readonly title?: string | null;
  readonly updated_at?: string | null;
}

interface NativeSubagentState {
  readonly ownership: "matched" | "foreign" | "unavailable";
  readonly status: AgySubagentStatus;
  readonly depth: number;
  readonly directParentId: string | null;
  readonly title: string | null;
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
  if (cols.has("title")) {
    fields.push("title");
  }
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

/**
 * 归属校验（支持沿 parent_conversation_id 向上回溯多层祖先链）：
 * 只要 childId 是 parentId 的直接子代理或嵌套子孙代理（如 run_workflow / swarm worker 帮手），即允许读取。
 */
function readNativeState(homePath: string, parentId: string, childId: string): NativeSubagentState {
  const dbPath = summaryDbPath(homePath);
  if (!fs.existsSync(dbPath)) {
    return { ownership: "unavailable", status: "unknown", depth: 1, directParentId: null, title: null, updatedAt: null };
  }
  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true });
    const cols = readTableColumns(db);
    if (!cols.has("conversation_id") || !cols.has("parent_conversation_id")) {
      return { ownership: "unavailable", status: "unknown", depth: 1, directParentId: null, title: null, updatedAt: null };
    }
    const selectCols = buildSummarySelectColumns(cols);
    const stmt = db.prepare(`SELECT ${selectCols} FROM conversation_summaries WHERE conversation_id = ?`);

    const childRow = stmt.get(childId) as SummaryRow | undefined;
    if (!childRow) {
      return { ownership: "unavailable", status: "unknown", depth: 1, directParentId: null, title: null, updatedAt: null };
    }

    const directParent = normalizeOptionalText(childRow.parent_conversation_id);
    if (!directParent) {
      // 顶层会话没有 parent_conversation_id，绝不允许当子代理跨会话读取。
      return { ownership: "foreign", status: "unknown", depth: 0, directParentId: null, title: null, updatedAt: null };
    }

    let cursor: string | null = directParent;
    let depth = 1;
    const visited = new Set<string>([childId]);
    while (cursor && depth <= MAX_ANCESTOR_DEPTH) {
      if (cursor === parentId) {
        return {
          ownership: "matched",
          status: mapStatus(childRow.status ?? undefined),
          depth,
          directParentId: directParent,
          title: normalizeOptionalText(childRow.title),
          updatedAt: normalizeOptionalText(childRow.updated_at),
        };
      }
      if (visited.has(cursor)) break;
      visited.add(cursor);
      const ancestor = stmt.get(cursor) as SummaryRow | undefined;
      cursor = normalizeOptionalText(ancestor?.parent_conversation_id);
      depth += 1;
    }

    return { ownership: "foreign", status: "unknown", depth: 0, directParentId: directParent, title: null, updatedAt: null };
  } catch {
    return { ownership: "unavailable", status: "unknown", depth: 1, directParentId: null, title: null, updatedAt: null };
  } finally {
    db?.close();
  }
}

export interface ListSubagentsInput {
  readonly homePath: string;
  readonly parentId: string;
}

/** 递归列出某父会话在 agy 本地数据库中的全部子孙代理（含实时运行态与层级深度）。 */
export function listAgySubagents(input: ListSubagentsInput): AgySubagentSummary[] {
  const parentId = input.parentId.trim().toLowerCase();
  if (!parentId) return [];
  const dbPath = summaryDbPath(input.homePath);
  if (!fs.existsSync(dbPath)) return [];

  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true });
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

    const root = brainRoot(input.homePath);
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
          status: mapStatus(child.status ?? undefined),
          title: normalizeOptionalText(child.title),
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
}

function textOf(value: unknown): string {
  return typeof value === "string" ? value : "";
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
  for (const key of [
    "Path",
    "path",
    "CommandLine",
    "command",
    "toolSummary",
    "Role",
    "TypeName",
    "query",
    "Query",
    "Pattern",
    "Recipient",
    "name",
    "action",
    "Description",
  ]) {
    const val = argsObj[key];
    if (typeof val === "string" && val.trim()) {
      const compact = val.trim().replace(/\s+/g, " ");
      return { name, argsSummary: compact.length > 96 ? `${compact.slice(0, 96)}…` : compact };
    }
  }
  return { name };
}

function bound(text: string, limit: number): string {
  return text.length > limit ? `${text.slice(0, limit)}\n…（已截断 ${text.length - limit} 字符）` : text;
}

/** 把 transcript.jsonl 转成客户端可渲染的步骤流。 */
export function parseSubagentTranscript(
  text: string,
  status: AgySubagentStatus,
  options: { stepLimit?: number; textLimit?: number } = {},
): AgySubagentStep[] {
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
  for (const line of lines) {
    if (!line.trim()) continue;
    let raw: RawStep;
    try {
      raw = JSON.parse(line) as RawStep;
    } catch {
      continue;
    }
    const type = textOf(raw.type);
    const content = textOf(raw.content);
    if (type === "USER_INPUT") {
      const inner = /<USER_REQUEST>\s*([\s\S]*?)\s*<\/USER_REQUEST>/u.exec(content)?.[1] ?? content;
      if (inner.trim()) steps.push({ kind: "user", text: bound(inner.trim(), textLimit) });
      continue;
    }
    const thinking = textOf(raw.thinking).trim();
    if (thinking) steps.push({ kind: "thinking", text: bound(thinking, textLimit) });
    if (type === "PLANNER_RESPONSE") {
      // 工具名与参数记在这一步的 tool_calls 上，真正输出落在随后的 GENERIC 步，先排队再配对。
      if (Array.isArray(raw.tool_calls)) pendingCalls.push(...raw.tool_calls);
      if (content.trim()) steps.push({ kind: "agent", text: bound(content.trim(), textLimit) });
      continue;
    }
    const pendingCall = pendingCalls.shift();
    if (raw.source !== "MODEL" || !content.trim()) continue;
    const callInfo = extractToolCallInfo(pendingCall);
    steps.push({
      kind: "tool",
      toolName: callInfo.name,
      ...(callInfo.argsSummary ? { toolArgs: callInfo.argsSummary } : {}),
      text: bound(content.trim(), textLimit),
      status: raw.status === "ERROR" ? "error" : "completed",
    });
  }
  if (steps.length > stepLimit) {
    const head = steps.slice(0, 1);
    const tail = steps.slice(-Math.max(1, stepLimit - 2));
    return [
      ...head,
      { kind: "agent", text: `（省略 ${steps.length - 1 - tail.length} 步）` },
      ...tail,
    ];
  }
  void status;
  return steps;
}

export interface ReadSubagentTranscriptInput {
  readonly homePath: string;
  readonly parentId: string;
  readonly childId: string;
  readonly stepLimit?: number;
  readonly textLimit?: number;
}

export function readAgySubagentTranscript(input: ReadSubagentTranscriptInput): AgySubagentTranscript {
  const childId = input.childId.trim().toLowerCase();
  if (!UUID_PATTERN.test(childId) || UUID_PATTERN.exec(childId)?.[0] !== childId) {
    throw new AgySubagentError("INVALID_ID", `非法的子代理 ID: ${input.childId}`);
  }

  const state = readNativeState(input.homePath, input.parentId.trim().toLowerCase(), childId);
  if (state.ownership === "foreign") {
    throw new AgySubagentError("FORBIDDEN", "该子代理不属于当前会话");
  }

  const root = brainRoot(input.homePath);
  const file = path.join(root, childId, ".system_generated", "logs", "transcript.jsonl");
  let resolved: string;
  try {
    resolved = fs.realpathSync(file);
  } catch {
    throw new AgySubagentError("NOT_FOUND", "子代理对话尚未产生记录");
  }
  // 防止子代理日志被软链到影子 HOME 之外（账号之间不该互读）。
  const expected = path.join(fs.realpathSync(root), childId, ".system_generated", "logs", "transcript.jsonl");
  if (resolved !== expected) {
    throw new AgySubagentError("FORBIDDEN", "子代理日志指向非法位置");
  }

  const size = fs.statSync(resolved).size;
  if (size > MAX_TRANSCRIPT_BYTES) {
    throw new AgySubagentError("TOO_LARGE", "子代理对话记录过大");
  }
  const text = fs.readFileSync(resolved, "utf8");
  return {
    childId,
    parentId: input.parentId,
    directParentId: state.directParentId ?? input.parentId,
    depth: state.depth,
    title: state.title,
    updatedAt: state.updatedAt,
    status: state.status,
    steps: parseSubagentTranscript(text, state.status, {
      stepLimit: input.stepLimit,
      textLimit: input.textLimit,
    }),
  };
}
