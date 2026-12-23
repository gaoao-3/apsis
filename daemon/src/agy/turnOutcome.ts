import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

/**
 * Antigravity 回合结果静默报错检测器（参考 T3 Code `AntigravityTurnOutcome.ts`）。
 *
 * Antigravity 在遇到上游 429 / 配额耗尽 / 5xx 时，经常把错误当成普通回复 + `end_turn`（或 `refusal`）返回，
 * 而不是 JSON-RPC error。但其本地轨迹库 `conversations/<sessionId>.db` 会把这一轮收尾写成
 * `step_type = 17`（`CORTEX_STEP_TYPE_ERROR_MESSAGE`）。
 *
 * 这里在 `session/prompt` 发出前记录该会话 `.db` 的 `max(idx)`，返回后只读检查本轮新增的最后一步，
 * 仅在命中错误步或 `stopReason === "refusal"` 时产出结构化失败信息，绝不写入、不阻塞正常回合。
 */

const ERROR_STEP_TYPE = 17;
const MAX_ERROR_PAYLOAD_BYTES = 16_384;
const NATIVE_SESSION_ID_RE = /^[A-Za-z0-9-]+$/;

const API_ERROR_RE = /Error (\d{3}), Message: (.+?), Status: ([A-Z_]+)/s;
const QUOTA_EXHAUSTED_RE = /\breason:QUOTA_EXHAUSTED\b/;
const INVALID_THINKING_SIGNATURE_RE =
  /\bmessages\.\d+\.content\.\d+(?:\.thinking\.signature: Field required|: Invalid `signature` in `thinking` block)/;
// 对齐上游 #57144：轨迹里累计的内联媒体超出单次请求预算时，后续每轮都会在发往模型前被直接拦截，需要重建会话以携带文本上下文恢复。
const INLINE_MEDIA_BUDGET_EXCEEDED_RE = /\bmediaresolve: request inline media budget exceeded\b/;
// Gemini 对会话原生历史中已存的空、损坏或畸形媒体回 400 INVALID_MEDIA / reason: INVALID_MEDIA；
// 该坏媒体留在底层轨迹里，不重建原生会话会导致后续每条 prompt 都重复 400 卡死（对齐上游 #62364）。
const INVALID_MEDIA_MESSAGE_RE =
  /Unable to process input: the file or media data is empty, corrupted, or malformed\./;
const INVALID_MEDIA_GO_DETAILS_RE =
  /Status:\s*INVALID_ARGUMENT, Details: \[map\[[^\n]*\breason:INVALID_MEDIA\b/;
const RESET_TIMESTAMP_RE = /\bquotaResetTimeStamp:([^\s\]]+)/;
const RESET_DELAY_RE = /\bquotaResetDelay:((?:\d+(?:\.\d+)?(?:ns|us|µs|μs|ms|h|m|s))+)(?=[\s\]])/;
const RETRY_DELAY_RE = /\bretryDelay:((?:\d+(?:\.\d+)?(?:ns|us|µs|μs|ms|h|m|s))+)(?=[\s\]])/;
const GO_DURATION_PART_RE = /(\d+(?:\.\d+)?)(ns|us|µs|μs|ms|h|m|s)/g;

const GO_DURATION_UNIT_MS: Readonly<Record<string, number>> = {
  ns: 1e-6,
  us: 1e-3,
  µs: 1e-3,
  μs: 1e-3,
  ms: 1,
  s: 1_000,
  m: 60_000,
  h: 3_600_000,
};

/** 兼容 agy CLI (`antigravity-cli`) 与官方托管 ACP (`antigravity-acp`) 两种目录布局。 */
const CONVERSATION_APP_DIRS = ["antigravity-cli", "antigravity-acp"] as const;

export interface AgyTurnFailure {
  readonly kind: "usage_limit" | "provider_error";
  readonly message: string;
  readonly code: string | null;
  readonly retryable: boolean;
  readonly resetAt: string | null;
  /** 原生轨迹已不可恢复（如思考签名损坏或内联媒体超预算），需要丢弃旧 `agySessionId` 并在下轮重建会话。 */
  readonly threadBroken?: boolean;
}

export interface AgyTurnOutcomeWatcher {
  check(stopReason: string | undefined, now?: Date): AgyTurnFailure | null;
}

interface LastStepRow {
  readonly type: number;
  readonly payload: Uint8Array | null;
}

function isRegularFile(filePath: string): boolean {
  try {
    return fs.lstatSync(filePath).isFile();
  } catch {
    return false;
  }
}

function resolveSessionDbCandidates(
  homePath: string | null,
  sessionId: string,
  profileDir?: string | null,
): string[] {
  const candidates: string[] = [];
  if (profileDir?.trim()) {
    candidates.push(
      path.join(profileDir.trim(), "antigravity-acp", "conversations", `${sessionId}.db`),
    );
  }
  const baseHome = homePath?.trim() || os.homedir();
  if (baseHome) {
    for (const appDir of CONVERSATION_APP_DIRS) {
      candidates.push(path.join(baseHome, ".gemini", appDir, "conversations", `${sessionId}.db`));
    }
  }
  return candidates;
}

function findExistingSessionDb(candidates: readonly string[]): string | null {
  for (const candidate of candidates) {
    if (isRegularFile(candidate)) return candidate;
  }
  return null;
}

function readDb<T>(dbPath: string, reader: (db: DatabaseSync) => T): T | undefined {
  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true });
    db.exec("PRAGMA busy_timeout = 100");
    const hasSteps =
      db.prepare("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'steps'").get() !== undefined;
    if (!hasSteps) return undefined;
    return reader(db);
  } catch {
    return undefined;
  } finally {
    try {
      db?.close();
    } catch {
      /* ignore close error */
    }
  }
}

function readLastStepIndex(db: DatabaseSync): number {
  const row = db.prepare("SELECT max(idx) AS idx FROM steps").get() as { idx?: unknown } | undefined;
  return typeof row?.idx === "number" ? row.idx : -1;
}

function readLastStepAfter(db: DatabaseSync, afterIndex: number): LastStepRow | undefined {
  const row = db
    .prepare(
      `SELECT step_type AS type, substr(step_payload, 1, ?) AS payload
       FROM steps WHERE idx > ? ORDER BY idx DESC LIMIT 1`,
    )
    .get(MAX_ERROR_PAYLOAD_BYTES, afterIndex) as { type?: unknown; payload?: unknown } | undefined;
  if (typeof row?.type !== "number") return undefined;
  return {
    type: row.type,
    payload: row.payload instanceof Uint8Array ? row.payload : null,
  };
}

function parseResetAt(text: string, now: Date): string | null {
  const timestamp = RESET_TIMESTAMP_RE.exec(text)?.[1];
  if (timestamp) {
    const parsed = Date.parse(timestamp);
    if (Number.isFinite(parsed)) return new Date(parsed).toISOString();
  }
  const delay = RESET_DELAY_RE.exec(text)?.[1] ?? RETRY_DELAY_RE.exec(text)?.[1];
  if (!delay) return null;
  let delayMs = 0;
  for (const [, amount, unit] of delay.matchAll(GO_DURATION_PART_RE)) {
    const factor = unit ? GO_DURATION_UNIT_MS[unit] ?? 0 : 0;
    delayMs += Number(amount) * factor;
  }
  if (!Number.isFinite(delayMs) || delayMs <= 0) return null;
  return new Date(now.getTime() + delayMs).toISOString();
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

function isInvalidMediaErrorJson(parsed: unknown): boolean {
  if (!isRecord(parsed) || !isRecord(parsed.error)) return false;
  const err = parsed.error;
  if (err.code !== 400 || err.status !== "INVALID_ARGUMENT" || !Array.isArray(err.details)) return false;
  return err.details.some(
    (detail) => isRecord(detail) && detail.reason === "INVALID_MEDIA",
  );
}

/** 从混杂了日志前缀/Go map 的错误文本中稳妥提取平衡的 JSON 对象字符串（处理字符串内转义与括号）。 */
function* embeddedJsonObjects(text: string): Generator<string> {
  let yielded = 0;
  for (let i = 0; i < text.length && yielded < 64; i++) {
    if (text[i] !== "{") continue;
    let depth = 0;
    let inString = false;
    let escaped = false;
    for (let j = i; j < Math.min(text.length, i + 65_536); j++) {
      const ch = text[j];
      if (inString) {
        if (escaped) escaped = false;
        else if (ch === "\\") escaped = true;
        else if (ch === '"') inString = false;
        continue;
      }
      if (ch === '"') inString = true;
      else if (ch === "{") depth++;
      else if (ch === "}") {
        depth--;
        if (depth === 0) {
          yielded++;
          yield text.slice(i, j + 1);
          break;
        }
      }
    }
  }
}

function hasEmbeddedInvalidMediaJson(text: string): boolean {
  if (!text.includes("INVALID_MEDIA")) return false;
  for (const json of embeddedJsonObjects(text)) {
    if (!json.includes("INVALID_MEDIA")) continue;
    try {
      if (isInvalidMediaErrorJson(JSON.parse(json))) return true;
    } catch {
      /* ignore malformed JSON fragment */
    }
  }
  return false;
}

function isInvalidMediaFailure(text: string, apiError: RegExpExecArray | null): boolean {
  if (apiError && (apiError[1] !== "400" || apiError[3] !== "INVALID_ARGUMENT")) return false;
  if (INVALID_MEDIA_MESSAGE_RE.test(text)) return true;
  if (INVALID_MEDIA_GO_DETAILS_RE.test(text)) return true;
  return hasEmbeddedInvalidMediaJson(text);
}

export function evaluateAgyTurnOutcome(
  stopReason: string | undefined,
  step: LastStepRow | undefined,
  now: Date = new Date(),
): AgyTurnFailure | null {
  const errorText =
    step?.type === ERROR_STEP_TYPE
      ? new TextDecoder("utf-8", { fatal: false }).decode(step.payload ?? new Uint8Array())
      : undefined;
  if (errorText === undefined && stopReason !== "refusal") return null;

  const text = errorText ?? "";
  const apiError = API_ERROR_RE.exec(text);
  if (stopReason === "refusal" || QUOTA_EXHAUSTED_RE.test(text)) {
    return {
      kind: "usage_limit",
      message: "Antigravity 当前周期配额已用尽",
      code: apiError?.[3] ?? "QUOTA_EXHAUSTED",
      retryable: true,
      resetAt: parseResetAt(text, now),
    };
  }
  if (INVALID_THINKING_SIGNATURE_RE.test(text)) {
    return {
      kind: "provider_error",
      message: "Antigravity 历史思考签名已损坏，已重置底层会话；请重新发送消息继续",
      code: "INVALID_THINKING_SIGNATURE",
      retryable: true,
      resetAt: null,
      threadBroken: true,
    };
  }
  if (INLINE_MEDIA_BUDGET_EXCEEDED_RE.test(text)) {
    return {
      kind: "provider_error",
      message: "Antigravity 会话累计的图片/音视频已超出单次请求上限，已重置底层会话；请重发消息携带文字上下文继续",
      code: "INLINE_MEDIA_BUDGET_EXCEEDED",
      retryable: true,
      resetAt: null,
      threadBroken: true,
    };
  }
  if (isInvalidMediaFailure(text, apiError)) {
    return {
      kind: "provider_error",
      message:
        "Antigravity 会话历史中包含空或损坏的图片/音视频，已重置底层会话；请重新发送消息携带文字上下文继续（重新发送时请暂时去掉原损坏附件）",
      code: "INVALID_MEDIA",
      retryable: true,
      resetAt: null,
      threadBroken: true,
    };
  }
  if (!apiError) {
    return {
      kind: "provider_error",
      message: "Antigravity 因上游错误中止了本轮回复",
      code: null,
      retryable: false,
      resetAt: null,
    };
  }
  const [, httpStatus, rawMessage, status] = apiError;
  const rateLimited = httpStatus === "429" || status === "RESOURCE_EXHAUSTED";
  return {
    kind: rateLimited ? "usage_limit" : "provider_error",
    message: (rawMessage ?? "").trim() || "Antigravity 上游请求失败",
    code: status ?? null,
    retryable: rateLimited || Number(httpStatus) >= 500,
    resetAt: parseResetAt(text, now),
  };
}

/**
 * 在发起 `session/prompt` 前调用，返回一个检查器供 prompt 返回后核对本轮是否静默报错。
 */
export function watchAgyTurnOutcome(
  homePath: string | null,
  sessionId: string,
  profileDir?: string | null,
): AgyTurnOutcomeWatcher {
  const typedOnly: AgyTurnOutcomeWatcher = {
    check: (stopReason, now) => evaluateAgyTurnOutcome(stopReason, undefined, now),
  };
  if (!sessionId || !NATIVE_SESSION_ID_RE.test(sessionId)) return typedOnly;

  const candidates = resolveSessionDbCandidates(homePath, sessionId, profileDir);
  if (candidates.length === 0) return typedOnly;

  const existingBefore = findExistingSessionDb(candidates);
  const startIndex = existingBefore ? readDb(existingBefore, readLastStepIndex) : -1;
  if (existingBefore && startIndex === undefined) {
    // 已有库但无法安全读取，保守回退为仅靠 stopReason 判断。
    return typedOnly;
  }

  return {
    check(stopReason: string | undefined, now: Date = new Date()): AgyTurnFailure | null {
      const targetDb = existingBefore && isRegularFile(existingBefore)
        ? existingBefore
        : findExistingSessionDb(candidates);
      const step = targetDb ? readDb(targetDb, (db) => readLastStepAfter(db, startIndex ?? -1)) : undefined;
      return evaluateAgyTurnOutcome(stopReason, step, now);
    },
  };
}

/** 把结构化失败转成适合写入 lastError 与端上展示的简短文案。 */
export function formatAgyTurnFailureMessage(failure: AgyTurnFailure): string {
  const parts = [failure.message];
  if (failure.code) parts.push(`(${failure.code})`);
  if (failure.resetAt) parts.push(`· 预计重置时间 ${failure.resetAt}`);
  return parts.join(" ");
}
