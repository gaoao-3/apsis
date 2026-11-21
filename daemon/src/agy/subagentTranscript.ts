import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

/**
 * 读取 agy 子代理的原生对话记录。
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
  readonly status?: "completed" | "error";
}

export interface AgySubagentTranscript {
  readonly childId: string;
  readonly parentId: string;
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

/** 从工具输出里定位子代理的原生会话 ID（invoke_subagent 的 subagent_id 等字段）。 */
export function findNativeSubagentId(value: unknown): string | null {
  if (typeof value === "string") return UUID_PATTERN.exec(value)?.[0]?.toLowerCase() ?? null;
  if (!value || typeof value !== "object") return null;
  const record = value as Record<string, unknown>;
  for (const key of ["subagent_id", "subagentId", "agent_id", "agentId", "session_id", "cascade_id"]) {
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

interface NativeSubagentState {
  readonly ownership: "matched" | "foreign" | "unavailable";
  readonly status: AgySubagentStatus;
}

/** 归属校验：只有 parent_conversation_id 对得上的子会话才允许读取。 */
function readNativeState(homePath: string, parentId: string, childId: string): NativeSubagentState {
  const dbPath = path.join(homePath, ".gemini", "antigravity-cli", "conversation_summaries.db");
  if (!fs.existsSync(dbPath)) return { ownership: "unavailable", status: "unknown" };
  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true });
    const row = db
      .prepare("SELECT status, parent_conversation_id FROM conversation_summaries WHERE conversation_id = ?")
      .get(childId) as { status?: string; parent_conversation_id?: string } | undefined;
    if (!row) return { ownership: "unavailable", status: "unknown" };
    // 必须严格等于父会话：顶层会话的 parent 是空串，不能当成子代理读。
    if (row.parent_conversation_id !== parentId) {
      return { ownership: "foreign", status: "unknown" };
    }
    return { ownership: "matched", status: mapStatus(row.status) };
  } catch {
    return { ownership: "unavailable", status: "unknown" };
  } finally {
    db?.close();
  }
}

function mapStatus(raw: string | undefined): AgySubagentStatus {
  if (raw === "CASCADE_RUN_STATUS_RUNNING") return "running";
  if (raw === "CASCADE_RUN_STATUS_IDLE") return "completed";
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

function toolNameOf(calls: readonly unknown[]): string {
  const first = calls[0];
  if (first && typeof first === "object") {
    const name = (first as { name?: unknown }).name;
    if (typeof name === "string" && name.trim()) return name.trim();
  }
  return "tool";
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
      // 工具名记在这一步的 tool_calls 上，真正输出落在随后的 GENERIC 步，先排队再配对。
      if (Array.isArray(raw.tool_calls)) pendingCalls.push(...raw.tool_calls);
      if (content.trim()) steps.push({ kind: "agent", text: bound(content.trim(), textLimit) });
      continue;
    }
    const pendingCall = pendingCalls.shift();
    if (raw.source !== "MODEL" || !content.trim()) continue;
    steps.push({
      kind: "tool",
      toolName: toolNameOf(pendingCall ? [pendingCall] : []),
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

  const state = readNativeState(input.homePath, input.parentId, childId);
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
    status: state.status,
    steps: parseSubagentTranscript(text, state.status, {
      stepLimit: input.stepLimit,
      textLimit: input.textLimit,
    }),
  };
}
