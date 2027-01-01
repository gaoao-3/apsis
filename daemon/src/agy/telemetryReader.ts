import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import type { ContextBreakdownCategory } from "../types.ts";
import {
  nativeAgyTelemetryReadCompactionAsync,
  nativeAgyTelemetryReadLatestAsync,
  nativeAgyTelemetryReadWorkspacePathsAsync,
} from "../native/nativeBridge.ts";

/**
 * Antigravity 本地只读遥测读取器（零网络请求）。
 *
 * `agy acp` 的 JSON-RPC `usage_update` 只包含 `{ used, size }`；
 * 但 `agy` 自身会将每一步的完整 `modelUsage`（input / cacheRead / output / thinking / response）、
 * 首字延迟（ttftMs）、流式耗时（streamingMs）以及上下文明细（maxContextTokens + groups）
 * 写入 `<home>/.gemini/antigravity-cli/conversations/<sessionId>.db`。
 *
 * 本模块以无锁头部检查 + 只读短连接打开该 SQLite 文件，并用轻量 Protobuf wire 解码提取真实统计，
 * 绝不写入、绝不阻塞 `agy` 进程，也不发任何外部请求。
 */

const SQLITE_MAGIC = "SQLite format 3\0";
const SQLITE_HEADER_BYTES = 100;
const SQLITE_MIN_BYTES = 4096;
const SQLITE_WAL_HEADER_BYTES = 32;
const BUSY_TIMEOUT_MS = 600;
/** 读取遥测时跳过超过该阈值的超大 metadata/data blob，避免单行大附件拖卡事件循环。 */
const MAX_TELEMETRY_BLOB_BYTES = 1024 * 1024;
/** TrajectoryMetadata proto 中记录所属会话 ID 与工作区 URI 的字段号（对齐 t3code #58438）。 */
const TRAJECTORY_WORKSPACES_FN = 1;
const WORKSPACE_URI_FN = 1;
const TRAJECTORY_SESSION_ID_FN = 6;
const TRAJECTORY_WORKSPACE_URIS_FN = 7;

/** Antigravity ContextGroup proto fn=2 分组类型枚举。 */
const CONTEXT_GROUP_TYPE_UNSPECIFIED = 0;
const CONTEXT_GROUP_TYPE_SYSTEM_PROMPT = 1;
const CONTEXT_GROUP_TYPE_TOOLS = 2;
const CONTEXT_GROUP_TYPE_RULES = 3;
const CONTEXT_GROUP_TYPE_MCP_TOOLS = 4;
const CONTEXT_GROUP_TYPE_SKILLS = 5;
const CONTEXT_GROUP_TYPE_SUBAGENTS = 6;
const CONTEXT_GROUP_TYPE_CHAT_MESSAGES = 7;

export interface AgyCompactionInfo {
  readonly stepIndex: number;
  readonly tokensBefore: number | null;
  readonly tokensAfter: number | null;
  readonly summaryExcerpt: string | null;
}

export interface AgyStepTelemetry {
  readonly stepIndex: number;
  readonly isCompaction: boolean;
  readonly model: string | null;
  readonly inputTokens: number;
  readonly cacheReadTokens: number;
  readonly outputTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly ttftMs: number | null;
  readonly streamingMs: number | null;
  readonly speedTps: number | null;
  readonly maxContextTokens: number;
  readonly estimatedContextUsed: number;
  readonly breakdown: readonly ContextBreakdownCategory[];
}

interface Cursor {
  off: number;
}

const utf8 = new TextDecoder("utf-8");

function asBytes(raw: unknown): Uint8Array | null {
  if (!raw) return null;
  if (raw instanceof Uint8Array) return raw;
  if (ArrayBuffer.isView(raw)) {
    return new Uint8Array(raw.buffer, raw.byteOffset, raw.byteLength);
  }
  return null;
}

function readVarint(buf: Uint8Array, cursor: Cursor, limit: number): bigint {
  let result = 0n;
  let shift = 0n;
  while (cursor.off < limit) {
    const byte = buf[cursor.off++]!;
    result |= BigInt(byte & 0x7f) << shift;
    if ((byte & 0x80) === 0) return result;
    shift += 7n;
    if (shift > 70n) break;
  }
  return result;
}

function readSubLimit(buf: Uint8Array, cursor: Cursor, limit: number): number {
  const len = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
  return Math.min(limit, cursor.off + Math.max(0, len));
}

function readString(buf: Uint8Array, cursor: Cursor, limit: number): string {
  const end = readSubLimit(buf, cursor, limit);
  const text = utf8.decode(buf.subarray(cursor.off, end));
  cursor.off = end;
  return text;
}

function skipField(buf: Uint8Array, cursor: Cursor, wireType: number, limit: number): void {
  switch (wireType) {
    case 0:
      readVarint(buf, cursor, limit);
      break;
    case 1:
      cursor.off = Math.min(limit, cursor.off + 8);
      break;
    case 2:
      cursor.off = readSubLimit(buf, cursor, limit);
      break;
    case 5:
      cursor.off = Math.min(limit, cursor.off + 4);
      break;
    default:
      cursor.off = limit;
      break;
  }
}

function readDurationMs(buf: Uint8Array, cursor: Cursor, limit: number): number | null {
  const end = readSubLimit(buf, cursor, limit);
  let seconds = 0;
  let nanos = 0;
  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 0) seconds = Number(BigInt.asIntN(64, readVarint(buf, cursor, end)));
    else if (fn === 2 && wt === 0) nanos = Number(BigInt.asIntN(32, readVarint(buf, cursor, end)));
    else skipField(buf, cursor, wt, end);
  }
  cursor.off = end;
  const ms = seconds * 1000 + Math.round(nanos / 1_000_000);
  return Number.isFinite(ms) && ms >= 0 ? ms : null;
}

interface DecodedModelUsage {
  readonly model: string | null;
  readonly inputTokens: number;
  readonly outputTokens: number;
  readonly cacheReadTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly requestId: string | null;
}

function decodeModelUsage(buf: Uint8Array, cursor: Cursor, limit: number): DecodedModelUsage {
  const end = readSubLimit(buf, cursor, limit);
  let model: string | null = null;
  let inputTokens = 0;
  let outputTokens = 0;
  let cacheReadTokens = 0;
  let thinkingTokens = 0;
  let responseTokens = 0;
  let requestId: string | null = null;

  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 2) {
      const text = readString(buf, cursor, end).trim();
      if (text) model = text;
    } else if (fn === 2 && wt === 0) {
      inputTokens = Number(BigInt.asUintN(64, readVarint(buf, cursor, end)));
    } else if (fn === 3 && wt === 0) {
      outputTokens = Number(BigInt.asUintN(64, readVarint(buf, cursor, end)));
    } else if (fn === 5 && wt === 0) {
      cacheReadTokens = Number(BigInt.asUintN(64, readVarint(buf, cursor, end)));
    } else if ((fn === 7 || fn === 11) && wt === 2) {
      const text = readString(buf, cursor, end).trim();
      if (text && !requestId) requestId = text;
    } else if (fn === 9 && wt === 0) {
      thinkingTokens = Number(BigInt.asUintN(64, readVarint(buf, cursor, end)));
    } else if (fn === 10 && wt === 0) {
      responseTokens = Number(BigInt.asUintN(64, readVarint(buf, cursor, end)));
    } else {
      skipField(buf, cursor, wt, end);
    }
  }
  cursor.off = end;
  if (responseTokens === 0 && outputTokens > 0) {
    responseTokens = Math.max(0, outputTokens - thinkingTokens);
  }
  return {
    model,
    inputTokens,
    outputTokens,
    cacheReadTokens,
    thinkingTokens,
    responseTokens,
    requestId,
  };
}

export interface RawContextGroupItem {
  readonly label: string;
  readonly tokens: number;
}

export interface RawContextGroup {
  readonly name: string;
  readonly tokens: number;
  /** ContextGroup proto fn=2 类型枚举（0=Unspecified, 1=System Prompt, 2=Tools, 3=Rules, 4=Mcp Tools, 5=Skills, 6=Subagents, 7=Chat Messages）。 */
  readonly groupType?: number;
  /** ContextGroup proto fn=3 是否为固定系统/定义开销（proto3 中 false 可能省略）。 */
  readonly isFixed?: boolean;
  /** ContextGroup proto fn=5 子项明细（如 acp_system_prompt、read_file、4: GENERIC）。 */
  readonly items?: readonly RawContextGroupItem[];
}

interface DecodedContextMeta {
  readonly estimatedTokensUsed: number;
  readonly maxContextTokens: number;
  readonly groups: readonly RawContextGroup[];
}

function decodeContextGroupItem(buf: Uint8Array, cursor: Cursor, limit: number): RawContextGroupItem {
  const end = readSubLimit(buf, cursor, limit);
  let label = "";
  let tokens = 0;
  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 2) label = readString(buf, cursor, end).trim();
    else if (fn === 3 && wt === 0) tokens = Math.max(0, Number(BigInt.asIntN(32, readVarint(buf, cursor, end))));
    else skipField(buf, cursor, wt, end);
  }
  cursor.off = end;
  return { label, tokens };
}

function decodeContextGroup(buf: Uint8Array, cursor: Cursor, limit: number): RawContextGroup {
  const end = readSubLimit(buf, cursor, limit);
  let name = "";
  let groupType: number | undefined;
  let isFixed: boolean | undefined;
  let tokens = 0;
  const items: RawContextGroupItem[] = [];
  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 2) name = readString(buf, cursor, end).trim();
    else if (fn === 2 && wt === 0) groupType = Number(BigInt.asIntN(32, readVarint(buf, cursor, end)));
    else if (fn === 3 && wt === 0) isFixed = readVarint(buf, cursor, end) !== 0n;
    else if (fn === 4 && wt === 0) tokens = Math.max(0, Number(BigInt.asIntN(32, readVarint(buf, cursor, end))));
    else if (fn === 5 && wt === 2) items.push(decodeContextGroupItem(buf, cursor, end));
    else skipField(buf, cursor, wt, end);
  }
  cursor.off = end;
  return {
    name,
    tokens,
    ...(groupType !== undefined ? { groupType } : {}),
    ...(isFixed !== undefined ? { isFixed } : {}),
    ...(items.length > 0 ? { items } : {}),
  };
}

function decodeContextWindowMeta(buf: Uint8Array, cursor: Cursor, limit: number): DecodedContextMeta | null {
  const end = readSubLimit(buf, cursor, limit);
  let estimatedTokensUsed = 0;
  let maxContextTokens = 0;
  const groups: RawContextGroup[] = [];

  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 0) {
      estimatedTokensUsed = Math.max(0, Number(BigInt.asIntN(32, readVarint(buf, cursor, end))));
    } else if (fn === 4 && wt === 0) {
      maxContextTokens = Math.max(0, Number(BigInt.asIntN(32, readVarint(buf, cursor, end))));
    } else if (fn === 3 && wt === 2) {
      const tbEnd = readSubLimit(buf, cursor, end);
      while (cursor.off < tbEnd) {
        const tbTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, tbEnd)));
        const tbFn = tbTag >>> 3;
        const tbWt = tbTag & 7;
        if (tbFn === 0) break;
        if (tbFn === 1 && tbWt === 2) groups.push(decodeContextGroup(buf, cursor, tbEnd));
        else skipField(buf, cursor, tbWt, tbEnd);
      }
      cursor.off = tbEnd;
    } else {
      skipField(buf, cursor, wt, end);
    }
  }
  cursor.off = end;
  if (groups.length === 0 && estimatedTokensUsed === 0 && maxContextTokens === 0) return null;
  return { estimatedTokensUsed, maxContextTokens, groups };
}

interface DecodedStepMeta {
  readonly stepIndex: number;
  readonly genMetadataIdx: number | null;
  readonly modelUsage: DecodedModelUsage | null;
}

export function decodeAgyStepMetadataBlob(raw: unknown, fallbackIdx: number): DecodedStepMeta {
  const buf = asBytes(raw);
  if (!buf || buf.length === 0) {
    return { stepIndex: fallbackIdx, genMetadataIdx: null, modelUsage: null };
  }
  const cursor: Cursor = { off: 0 };
  const limit = buf.length;
  let stepIndex = fallbackIdx;
  let genMetadataIdx: number | null = null;
  let modelUsage: DecodedModelUsage | null = null;

  while (cursor.off < limit) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 9 && wt === 2) {
      modelUsage = decodeModelUsage(buf, cursor, limit);
    } else if (fn === 20 && wt === 2) {
      const subEnd = readSubLimit(buf, cursor, limit);
      while (cursor.off < subEnd) {
        const sTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, subEnd)));
        const sFn = sTag >>> 3;
        const sWt = sTag & 7;
        if (sFn === 0) break;
        if (sFn === 2 && sWt === 0) stepIndex = Number(BigInt.asUintN(32, readVarint(buf, cursor, subEnd)));
        else if (sFn === 3 && sWt === 0) genMetadataIdx = Number(BigInt.asUintN(32, readVarint(buf, cursor, subEnd)));
        else skipField(buf, cursor, sWt, subEnd);
      }
      cursor.off = subEnd;
    } else {
      skipField(buf, cursor, wt, limit);
    }
  }
  return { stepIndex, genMetadataIdx, modelUsage };
}

interface DecodedGenMeta {
  readonly model: string | null;
  readonly usage: DecodedModelUsage | null;
  readonly ttftMs: number | null;
  readonly streamingMs: number | null;
  readonly contextWindow: DecodedContextMeta | null;
}

export function decodeAgyGenMetadataBlob(raw: unknown): DecodedGenMeta | null {
  const buf = asBytes(raw);
  if (!buf || buf.length === 0) return null;
  const cursor: Cursor = { off: 0 };
  const limit = buf.length;

  while (cursor.off < limit) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 2) {
      const end = readSubLimit(buf, cursor, limit);
      let model: string | null = null;
      let usage: DecodedModelUsage | null = null;
      let ttftMs: number | null = null;
      let streamingMs: number | null = null;
      let contextWindow: DecodedContextMeta | null = null;

      while (cursor.off < end) {
        const cTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
        const cFn = cTag >>> 3;
        const cWt = cTag & 7;
        if (cFn === 0) break;
        if (cFn === 4 && cWt === 2) {
          usage = decodeModelUsage(buf, cursor, end);
        } else if (cFn === 9 && cWt === 2) {
          const csEnd = readSubLimit(buf, cursor, end);
          while (cursor.off < csEnd) {
            const csTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, csEnd)));
            const csFn = csTag >>> 3;
            const csWt = csTag & 7;
            if (csFn === 0) break;
            if (csFn === 10 && csWt === 2) contextWindow = decodeContextWindowMeta(buf, cursor, csEnd);
            else skipField(buf, cursor, csWt, csEnd);
          }
          cursor.off = csEnd;
        } else if (cFn === 11 && cWt === 2) {
          ttftMs = readDurationMs(buf, cursor, end);
        } else if (cFn === 12 && cWt === 2) {
          streamingMs = readDurationMs(buf, cursor, end);
        } else if (cFn === 19 && cWt === 2) {
          const text = readString(buf, cursor, end).trim();
          if (text) model = text;
        } else {
          skipField(buf, cursor, cWt, end);
        }
      }
      cursor.off = end;
      return { model: model ?? usage?.model ?? null, usage, ttftMs, streamingMs, contextWindow };
    }
    skipField(buf, cursor, wt, limit);
  }
  return null;
}

type ContextBucketId = "system" | "tools_mcp" | "conversation" | "tool_outputs" | "thinking";

function classifyChatMessageItemLabel(label: string): ContextBucketId {
  const normalized = label.trim().replace(/^\d+\s*:\s*/, "").toLowerCase();
  if (!normalized) return "conversation";
  if (/^(?:system_?message|system|instruction|rule|prompt)$/.test(normalized)) {
    return "system";
  }
  if (/think|reason|thought/.test(normalized)) {
    return "thinking";
  }
  if (
    /^(?:generic|tool_?(?:result|output|response|call)|function_?response|command_?output|run_?command|read_?file|view_?file|write_?file|edit_?file|grep_?search|find_?by_?name|list_?dir|mcp_?tool|browser|code_?action)/.test(
      normalized,
    ) ||
    /tool_?(?:result|output|response)|function_?response|command_?output/.test(normalized)
  ) {
    return "tool_outputs";
  }
  return "conversation";
}

function classifyFixedItemLabel(label: string): ContextBucketId {
  const lower = label.trim().toLowerCase();
  if (/mcp|skill|subagent|schema|declaration|tool_?def|definition|plugin/.test(lower)) {
    return "tools_mcp";
  }
  if (/think|reason|thought/.test(lower)) {
    return "thinking";
  }
  return "system";
}

function classifyContextGroupFallback(g: RawContextGroup): ContextBucketId {
  if (g.groupType !== undefined) {
    switch (g.groupType) {
      case CONTEXT_GROUP_TYPE_SYSTEM_PROMPT:
      case CONTEXT_GROUP_TYPE_RULES:
        return "system";
      case CONTEXT_GROUP_TYPE_TOOLS:
      case CONTEXT_GROUP_TYPE_MCP_TOOLS:
      case CONTEXT_GROUP_TYPE_SKILLS:
      case CONTEXT_GROUP_TYPE_SUBAGENTS:
        return "tools_mcp";
      case CONTEXT_GROUP_TYPE_CHAT_MESSAGES:
        return "conversation";
      case CONTEXT_GROUP_TYPE_UNSPECIFIED:
        return g.isFixed === false ? "conversation" : "system";
      default:
        break;
    }
  }

  const lower = g.name.trim().toLowerCase();
  if (/system|instruction|rule|prompt|memory|context_file|workspace|persona|identity/.test(lower)) {
    return "system";
  }
  if (/^unspecified$/.test(lower)) {
    return g.isFixed === false ? "conversation" : "system";
  }
  if (
    /^(?:built[-_ ]?in[-_ ]?)?tools?$/.test(lower) ||
    /mcp|skill|subagent|schema|declaration|tool_?def|definition|plugin/.test(lower) ||
    (g.isFixed === true && /tool/.test(lower))
  ) {
    return "tools_mcp";
  }
  if (/think|reason|thought/.test(lower)) {
    return "thinking";
  }
  if (/tool|command|bash|file|search|output|result|diff|browser|artifact/.test(lower)) {
    return "tool_outputs";
  }
  return g.isFixed === true ? "system" : "conversation";
}

/** 将 agy 原始上下文分组归类为 Apsis 移动端 5 大清晰分类。 */
export function normalizeAgyContextBreakdown(
  rawGroups: readonly RawContextGroup[],
): ContextBreakdownCategory[] {
  const buckets = new Map<ContextBucketId, { label: string; tokens: number }>([
    ["system", { label: "系统指令与规则", tokens: 0 }],
    ["tools_mcp", { label: "工具与 MCP 定义", tokens: 0 }],
    ["conversation", { label: "对话历史（用户/助手）", tokens: 0 }],
    ["tool_outputs", { label: "工具调用与输出", tokens: 0 }],
    ["thinking", { label: "思考 / 推理残留", tokens: 0 }],
  ]);

  for (const g of rawGroups) {
    if (!g.tokens || g.tokens <= 0) continue;
    const lower = g.name.trim().toLowerCase();
    const isChatMessagesGroup =
      g.groupType === CONTEXT_GROUP_TYPE_CHAT_MESSAGES ||
      (g.groupType === undefined && g.isFixed !== true && /^chat\s*messages?$/.test(lower));
    const isUnspecifiedGroup =
      g.groupType === CONTEXT_GROUP_TYPE_UNSPECIFIED ||
      (g.groupType === undefined && /^unspecified$/.test(lower));
    const validItems = (g.items ?? []).filter((it) => it.tokens > 0);

    if ((isChatMessagesGroup || isUnspecifiedGroup) && validItems.length > 0) {
      const classifyItem = isChatMessagesGroup ? classifyChatMessageItemLabel : classifyFixedItemLabel;
      const itemSum = validItems.reduce((sum, it) => sum + it.tokens, 0);
      if (itemSum <= g.tokens) {
        for (const it of validItems) {
          const key = classifyItem(it.label);
          buckets.get(key)!.tokens += it.tokens;
        }
        const remainder = g.tokens - itemSum;
        if (remainder > 0) {
          const defaultKey = isChatMessagesGroup ? "conversation" : classifyContextGroupFallback(g);
          buckets.get(defaultKey)!.tokens += remainder;
        }
      } else {
        let allocated = 0;
        for (let i = 0; i < validItems.length; i++) {
          const it = validItems[i]!;
          const key = classifyItem(it.label);
          const share =
            i === validItems.length - 1
              ? Math.max(0, g.tokens - allocated)
              : Math.min(Math.max(0, g.tokens - allocated), Math.round((it.tokens / itemSum) * g.tokens));
          allocated += share;
          buckets.get(key)!.tokens += share;
        }
      }
      continue;
    }

    const key = classifyContextGroupFallback(g);
    buckets.get(key)!.tokens += g.tokens;
  }

  return Array.from(buckets.entries())
    .filter(([, item]) => item.tokens > 0)
    .map(([id, item]) => ({ id, label: item.label, tokens: item.tokens }));
}

/** 按实际 API 输入总量（新输入 + 缓存读）等比校准各分组 token，使分组之和贴合真实上下文占用。 */
export function calibrateContextBreakdown(
  categories: readonly ContextBreakdownCategory[],
  actualTotalTokens: number,
): ContextBreakdownCategory[] {
  if (categories.length === 0 || actualTotalTokens <= 0) return [...categories];
  const rawSum = categories.reduce((sum, item) => sum + item.tokens, 0);
  if (rawSum <= 0) return [...categories];
  const ratio = actualTotalTokens / rawSum;
  // 误差在 2% 以内不做缩放，避免无谓抖动
  if (Math.abs(ratio - 1) <= 0.02) return [...categories];
  return categories.map((item) => ({
    ...item,
    tokens: Math.max(1, Math.round(item.tokens * ratio)),
  }));
}

/** 校验目标 SQLite 文件已完成初始化，避免在建表或回滚事务途中加锁冲突。 */
export function isSqliteReadyForRead(dbPath: string): boolean {
  let info: fs.Stats | undefined;
  try {
    info = fs.statSync(dbPath, { throwIfNoEntry: false });
  } catch {
    return false;
  }
  if (!info || !info.isFile() || info.size < SQLITE_MIN_BYTES) return false;
  try {
    const journal = fs.statSync(`${dbPath}-journal`, { throwIfNoEntry: false });
    if (journal && journal.size > 0) return false;
  } catch {
    // ignore
  }
  let fd = -1;
  try {
    fd = fs.openSync(dbPath, "r");
    const header = Buffer.allocUnsafe(SQLITE_HEADER_BYTES);
    if (fs.readSync(fd, header, 0, SQLITE_HEADER_BYTES, 0) < SQLITE_HEADER_BYTES) return false;
    if (header.toString("latin1", 0, 16) !== SQLITE_MAGIC) return false;
    const writeVersion = header[18];
    const readVersion = header[19];
    const pageCount = header.readUInt32BE(28);
    const schemaCookie = header.readUInt32BE(40);
    if (pageCount >= 2 && schemaCookie > 0) return true;
    if (writeVersion === 2 && readVersion === 2) {
      const wal = fs.statSync(`${dbPath}-wal`, { throwIfNoEntry: false });
      return Boolean(wal && wal.size > SQLITE_WAL_HEADER_BYTES);
    }
    return false;
  } catch {
    return false;
  } finally {
    if (fd >= 0) {
      try {
        fs.closeSync(fd);
      } catch {
        // ignore
      }
    }
  }
}

export function resolveAgyConversationDbPath(
  homePath: string,
  sessionId: string,
  profileDir?: string | null,
): string {
  if (profileDir?.trim()) {
    const managedPath = path.join(profileDir.trim(), "antigravity-acp", "conversations", `${sessionId}.db`);
    if (fs.existsSync(managedPath)) return managedPath;
  }
  return path.join(homePath, ".gemini", "antigravity-cli", "conversations", `${sessionId}.db`);
}

/**
 * 读取指定 Antigravity 会话本地 `.db` 中最近一条含模型用量的步骤遥测。
 * 返回 null 表示文件不存在/尚无模型步骤/正被占用，调用方安全降级即可。
 */
export async function readLatestAgyStepTelemetry(
  homePath: string,
  sessionId: string,
  profileDir?: string | null,
): Promise<AgyStepTelemetry | null> {
  if ((!homePath && !profileDir?.trim()) || !sessionId || !/^[a-zA-Z0-9._-]+$/.test(sessionId)) return null;
  const nativeTelemetry = await nativeAgyTelemetryReadLatestAsync(homePath, sessionId, profileDir);
  if (nativeTelemetry !== undefined) return nativeTelemetry;
  const dbPath = resolveAgyConversationDbPath(homePath, sessionId, profileDir);
  if (!isSqliteReadyForRead(dbPath)) return null;

  const { DatabaseSync } = await import("node:sqlite");
  let db: InstanceType<typeof DatabaseSync> | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true, timeout: BUSY_TIMEOUT_MS });
    try {
      db.exec(`PRAGMA busy_timeout = ${BUSY_TIMEOUT_MS};`);
    } catch {
      // ignore
    }

    // 先用 typeof()/length() 只读记录头过滤，避免把超过 1 MiB 的多模态大 blob 直接搬进 JS 内存。
    const stepRows = db
      .prepare(
        `SELECT idx, step_type,
          CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ? THEN metadata ELSE NULL END AS metadata
         FROM steps ORDER BY idx DESC LIMIT 20`,
      )
      .all(MAX_TELEMETRY_BLOB_BYTES) as Array<{ idx: number; step_type: number; metadata: Uint8Array | null }>;

    if (stepRows.length === 0) return null;

    const getGenByIdx = (genIdx: number): DecodedGenMeta | null => {
      const row = db!
        .prepare(
          `SELECT CASE WHEN typeof(data) = 'blob' AND length(data) <= ? THEN data ELSE NULL END AS data
           FROM gen_metadata WHERE idx = ?`,
        )
        .get(MAX_TELEMETRY_BLOB_BYTES, genIdx) as { data: Uint8Array | null } | undefined;
      return row ? decodeAgyGenMetadataBlob(row.data) : null;
    };

    const getLatestGen = (): DecodedGenMeta | null => {
      const row = db!
        .prepare(
          `SELECT CASE WHEN typeof(data) = 'blob' AND length(data) <= ? THEN data ELSE NULL END AS data
           FROM gen_metadata ORDER BY idx DESC LIMIT 1`,
        )
        .get(MAX_TELEMETRY_BLOB_BYTES) as { data: Uint8Array | null } | undefined;
      return row ? decodeAgyGenMetadataBlob(row.data) : null;
    };

    for (const row of stepRows) {
      const stepMeta = decodeAgyStepMetadataBlob(row.metadata, row.idx);
      const stepUsage = stepMeta.modelUsage;
      if (!stepUsage && stepMeta.genMetadataIdx === null) continue;

      const matchedGen =
        stepMeta.genMetadataIdx !== null
          ? getGenByIdx(stepMeta.genMetadataIdx)
          : getGenByIdx(0);
      const gen =
        matchedGen &&
        (!stepUsage ||
          (stepUsage.requestId && matchedGen.usage?.requestId
            ? stepUsage.requestId === matchedGen.usage.requestId
            : stepUsage.inputTokens === matchedGen.usage?.inputTokens &&
              stepUsage.outputTokens === matchedGen.usage?.outputTokens))
          ? matchedGen
          : getLatestGen();

      const usage = stepUsage ?? gen?.usage;
      if (!usage) continue;

      const rawInput = usage.inputTokens;
      const cacheReadTokens = usage.cacheReadTokens;
      // 某些上游将 inputTokens 报为含缓存的总输入，若 inputTokens >= cacheReadTokens 且 cacheRead > 0，
      // 统一按非缓存新输入口径拆分，避免与 cacheRead 重复计算。
      const inputTokens =
        cacheReadTokens > 0 && rawInput >= cacheReadTokens ? rawInput - cacheReadTokens : rawInput;
      const outputTokens = usage.outputTokens;
      const thinkingTokens = usage.thinkingTokens;
      const responseTokens =
        usage.responseTokens > 0 ? usage.responseTokens : Math.max(0, outputTokens - thinkingTokens);

      const streamingMs = gen?.streamingMs ?? null;
      const ttftMs = gen?.ttftMs ?? null;
      const speedTps =
        streamingMs !== null && streamingMs > 0 && outputTokens > 0
          ? Math.round((outputTokens / (streamingMs / 1000)) * 10) / 10
          : null;

      const ctxMeta = gen?.contextWindow ?? null;
      const rawBreakdown = ctxMeta ? normalizeAgyContextBreakdown(ctxMeta.groups) : [];
      const apiInputTotal = inputTokens + cacheReadTokens;
      const breakdown = calibrateContextBreakdown(rawBreakdown, apiInputTotal);

      return {
        stepIndex: stepMeta.stepIndex,
        isCompaction: row.step_type === 23,
        model: gen?.model ?? usage.model ?? null,
        inputTokens,
        cacheReadTokens,
        outputTokens,
        thinkingTokens,
        responseTokens,
        ttftMs,
        streamingMs,
        speedTps,
        maxContextTokens: ctxMeta?.maxContextTokens ?? 0,
        estimatedContextUsed: ctxMeta?.estimatedTokensUsed ?? 0,
        breakdown,
      };
    }
    return null;
  } catch {
    return null;
  } finally {
    try {
      db?.close();
    } catch {
      // ignore
    }
  }
}

function extractCompactionSummaryText(rawPayload: unknown): string | null {
  const buf = asBytes(rawPayload);
  if (!buf || buf.length === 0) return null;
  const cursor: Cursor = { off: 0 };
  while (cursor.off < buf.length) {
    const tag = readVarint(buf, cursor, buf.length);
    const fn = Number(tag >> 3n);
    const wt = Number(tag & 7n);
    if (fn === 0) break;
    if (fn === 30 && wt === 2) {
      const subEnd = readSubLimit(buf, cursor, buf.length);
      while (cursor.off < subEnd) {
        const sTag = readVarint(buf, cursor, subEnd);
        const sFn = Number(sTag >> 3n);
        const sWt = Number(sTag & 7n);
        if (sFn === 0) break;
        if (sFn === 5 && sWt === 2) {
          const text = readString(buf, cursor, subEnd).trim();
          if (!text) return null;
          const cleaned = text
            .replace(/^#+\s*/gm, "")
            .replace(/\s+/g, " ")
            .trim();
          return cleaned ? (cleaned.length > 240 ? `${cleaned.slice(0, 240)}…` : cleaned) : null;
        }
        skipField(buf, cursor, sWt, subEnd);
      }
      return null;
    }
    skipField(buf, cursor, wt, buf.length);
  }
  return null;
}

function sumStepContextTokens(rawMeta: unknown, idx: number): number | null {
  const meta = decodeAgyStepMetadataBlob(rawMeta, idx);
  const usage = meta.modelUsage;
  if (!usage) return null;
  const rawInput = usage.inputTokens;
  const cacheRead = usage.cacheReadTokens;
  if (rawInput <= 0 && cacheRead <= 0) return null;
  // 与 readLatestAgyStepTelemetry 同口径：inputTokens 若已包含 cacheRead 则不重复相加
  const nonCached = cacheRead > 0 && rawInput >= cacheRead ? rawInput - cacheRead : rawInput;
  const total = nonCached + cacheRead;
  return total > 0 ? total : null;
}

/**
 * 读取指定 Antigravity 会话本地 `.db` 中最新一次 `step_type = 23` 压缩/检查点信息。
 * 仅做只读查询；若传入 `minStepIndex`，则仅返回 `idx > minStepIndex` 的新压缩记录。
 */
export async function readLatestAgyCompactionInfo(
  homePath: string,
  sessionId: string,
  profileDir?: string | null,
  minStepIndex?: number,
): Promise<AgyCompactionInfo | null> {
  if ((!homePath && !profileDir?.trim()) || !sessionId || !/^[a-zA-Z0-9._-]+$/.test(sessionId)) return null;
  const nativeCompaction = await nativeAgyTelemetryReadCompactionAsync(
    homePath,
    sessionId,
    profileDir,
    minStepIndex,
  );
  if (nativeCompaction !== undefined) return nativeCompaction;
  const dbPath = resolveAgyConversationDbPath(homePath, sessionId, profileDir);
  if (!isSqliteReadyForRead(dbPath)) return null;

  const { DatabaseSync } = await import("node:sqlite");
  let db: InstanceType<typeof DatabaseSync> | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true, timeout: BUSY_TIMEOUT_MS });
    try {
      db.exec(`PRAGMA busy_timeout = ${BUSY_TIMEOUT_MS};`);
    } catch {
      // ignore
    }

    const row = db
      .prepare(
        `SELECT idx,
          CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ? THEN metadata ELSE NULL END AS metadata,
          CASE WHEN typeof(step_payload) = 'blob' AND length(step_payload) <= ? THEN step_payload ELSE NULL END AS step_payload
         FROM steps
         WHERE step_type = 23 AND idx > ?
         ORDER BY idx DESC LIMIT 1`,
      )
      .get(MAX_TELEMETRY_BLOB_BYTES, MAX_TELEMETRY_BLOB_BYTES, minStepIndex ?? -1) as
      | { idx: number; metadata: Uint8Array | null; step_payload: Uint8Array | null }
      | undefined;

    if (!row) return null;

    let tokensBefore = sumStepContextTokens(row.metadata, row.idx);
    if (tokensBefore === null) {
      const prevRow = db
        .prepare(
          `SELECT idx,
            CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ? THEN metadata ELSE NULL END AS metadata
           FROM steps
           WHERE step_type = 15 AND idx < ?
           ORDER BY idx DESC LIMIT 5`,
        )
        .all(MAX_TELEMETRY_BLOB_BYTES, row.idx) as Array<{ idx: number; metadata: Uint8Array | null }>;
      for (const candidate of prevRow) {
        tokensBefore = sumStepContextTokens(candidate.metadata, candidate.idx);
        if (tokensBefore !== null) break;
      }
    }

    let tokensAfter: number | null = null;
    const nextRows = db
      .prepare(
        `SELECT idx,
          CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ? THEN metadata ELSE NULL END AS metadata
         FROM steps
         WHERE step_type = 15 AND idx > ?
         ORDER BY idx ASC LIMIT 5`,
      )
      .all(MAX_TELEMETRY_BLOB_BYTES, row.idx) as Array<{ idx: number; metadata: Uint8Array | null }>;
    for (const candidate of nextRows) {
      tokensAfter = sumStepContextTokens(candidate.metadata, candidate.idx);
      if (tokensAfter !== null) break;
    }

    return {
      stepIndex: row.idx,
      tokensBefore,
      tokensAfter,
      summaryExcerpt: extractCompactionSummaryText(row.step_payload),
    };
  } catch {
    return null;
  } finally {
    try {
      db?.close();
    } catch {
      // ignore
    }
  }
}

function decodeWorkspaceUriToPath(uriText: string): string | null {
  const trimmed = uriText.trim();
  if (!trimmed) return null;
  if (!/^file:\/\//i.test(trimmed)) return trimmed;
  try {
    return fileURLToPath(trimmed);
  } catch {
    try {
      const rawPathname = new URL(trimmed).pathname;
      try {
        return decodeURIComponent(rawPathname);
      } catch {
        return rawPathname;
      }
    } catch {
      return null;
    }
  }
}

export function decodeAgyTrajectoryWorkspaceUris(raw: unknown): {
  readonly sessionId: string | null;
  readonly workspacePaths: readonly string[];
} | null {
  const buf = asBytes(raw);
  if (!buf || buf.length === 0) return null;
  try {
    const cursor: Cursor = { off: 0 };
    const limit = buf.length;
    let sessionId: string | null = null;
    const workspacePaths: string[] = [];
    const seenPaths = new Set<string>();
    const pushUri = (uriText: string) => {
      const decoded = decodeWorkspaceUriToPath(uriText);
      if (!decoded || seenPaths.has(decoded)) return;
      seenPaths.add(decoded);
      workspacePaths.push(decoded);
    };
    while (cursor.off < limit) {
      const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
      const fn = tag >>> 3;
      const wt = tag & 7;
      if (fn === 0) break;
      if (fn === TRAJECTORY_SESSION_ID_FN && wt === 2) {
        const val = readString(buf, cursor, limit).trim();
        if (val && !sessionId) sessionId = val;
      } else if (fn === TRAJECTORY_WORKSPACES_FN && wt === 2) {
        const end = readSubLimit(buf, cursor, limit);
        while (cursor.off < end) {
          const nTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
          const nFn = nTag >>> 3;
          const nWt = nTag & 7;
          if (nFn === 0) break;
          if (nFn === WORKSPACE_URI_FN && nWt === 2) {
            pushUri(readString(buf, cursor, end));
          } else {
            skipField(buf, cursor, nWt, end);
          }
        }
        cursor.off = end;
      } else if (fn === TRAJECTORY_WORKSPACE_URIS_FN && wt === 2) {
        pushUri(readString(buf, cursor, limit));
      } else {
        skipField(buf, cursor, wt, limit);
      }
    }
    return { sessionId, workspacePaths };
  } catch {
    return null;
  }
}

/**
 * 读取 Antigravity 原生会话绑定的工作区路径（先查 `.meta`，缺失时查 `.db` 的 `trajectory_metadata_blob`）。
 * 返回 `null` 表示未记录或无法读取，调用方保守放行恢复。
 */
export async function readAgySessionWorkspacePaths(
  profileDir: string | null | undefined,
  sessionId: string,
  homePath?: string | null,
): Promise<readonly string[] | null> {
  if (!sessionId || !/^[a-zA-Z0-9._-]+$/.test(sessionId)) return null;
  const nativePaths = await nativeAgyTelemetryReadWorkspacePathsAsync(
    profileDir,
    sessionId,
    homePath,
  );
  if (nativePaths !== undefined) return nativePaths;
  const bases: string[] = [];
  if (profileDir?.trim()) {
    bases.push(path.join(profileDir.trim(), "antigravity-acp", "conversations", sessionId));
  }
  if (homePath?.trim()) {
    bases.push(path.join(homePath.trim(), ".gemini", "antigravity-cli", "conversations", sessionId));
  }

  for (const base of bases) {
    const metaPath = `${base}.meta`;
    if (fs.existsSync(metaPath)) {
      try {
        const meta = JSON.parse(fs.readFileSync(metaPath, "utf8")) as { cwd?: unknown };
        if (typeof meta.cwd === "string") {
          const decodedCwd = decodeWorkspaceUriToPath(meta.cwd);
          if (decodedCwd) {
            return [decodedCwd];
          }
        }
      } catch {
        // ignore broken .meta
      }
    }
  }

  const dbPath = resolveAgyConversationDbPath(homePath ?? "", sessionId, profileDir);
  if (!isSqliteReadyForRead(dbPath)) return null;

  const { DatabaseSync } = await import("node:sqlite");
  let db: InstanceType<typeof DatabaseSync> | null = null;
  try {
    db = new DatabaseSync(dbPath, { readOnly: true, timeout: BUSY_TIMEOUT_MS });
    try {
      db.exec(`PRAGMA busy_timeout = ${BUSY_TIMEOUT_MS};`);
    } catch {
      // ignore
    }
    const rows = db
      .prepare("SELECT data FROM trajectory_metadata_blob WHERE length(data) <= ? LIMIT 2")
      .all(MAX_TELEMETRY_BLOB_BYTES) as Array<{ data?: unknown }>;
    if (rows.length !== 1) return null;
    const decoded = decodeAgyTrajectoryWorkspaceUris(rows[0]?.data);
    if (!decoded || decoded.workspacePaths.length === 0) return null;
    if (decoded.sessionId && decoded.sessionId !== sessionId) return null;
    return decoded.workspacePaths;
  } catch {
    return null;
  } finally {
    try {
      db?.close();
    } catch {
      // ignore
    }
  }
}

/** 兜底估算上下文构成（供 Pi 或 agy 尚无 gen_metadata 分组时使用）。 */
export function estimateContextBreakdownFromMessages(
  messages: readonly {
    readonly role: string;
    readonly text: string;
    readonly thinking?: string | null;
    readonly toolCalls?: readonly { readonly argsPreview?: string; readonly resultPreview?: string }[];
  }[],
  totalContextTokens: number,
): ContextBreakdownCategory[] {
  if (totalContextTokens <= 0) return [];
  const approxTokens = (s: string | null | undefined): number => {
    if (!s) return 0;
    // 中英混合约 2.8 chars / token
    return Math.ceil(s.length / 2.8);
  };

  let convRaw = 0;
  let toolRaw = 0;
  let thinkRaw = 0;
  for (const m of messages) {
    convRaw += approxTokens(m.text);
    thinkRaw += approxTokens(m.thinking);
    for (const tc of m.toolCalls ?? []) {
      toolRaw += approxTokens(tc.argsPreview) + approxTokens(tc.resultPreview);
    }
  }

  const contentSum = convRaw + toolRaw + thinkRaw;
  // 若实测总上下文大于消息正文估算，差额即系统指令 + 工具/MCP 定义固定开销
  const overhead = Math.max(0, totalContextTokens - contentSum);
  const scale = contentSum > totalContextTokens && contentSum > 0 ? totalContextTokens / contentSum : 1;

  const sysTokens = Math.round(overhead * 0.55);
  const mcpTokens = Math.max(0, overhead - sysTokens);
  const convTokens = Math.round(convRaw * scale);
  const toolTokens = Math.round(toolRaw * scale);
  const thinkTokens = Math.round(thinkRaw * scale);

  const items: ContextBreakdownCategory[] = [];
  if (sysTokens > 0) items.push({ id: "system", label: "系统指令与规则", tokens: sysTokens });
  if (mcpTokens > 0) items.push({ id: "tools_mcp", label: "工具与 MCP 定义", tokens: mcpTokens });
  if (convTokens > 0) items.push({ id: "conversation", label: "对话历史（用户/助手）", tokens: convTokens });
  if (toolTokens > 0) items.push({ id: "tool_outputs", label: "工具调用与输出", tokens: toolTokens });
  if (thinkTokens > 0) items.push({ id: "thinking", label: "思考 / 推理残留", tokens: thinkTokens });
  return items;
}
