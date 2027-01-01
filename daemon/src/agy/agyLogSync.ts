import fs from "node:fs";
import fsp from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

import type { KeyCodeDatabase, AgyLogLedgerRowInput } from "../db.ts";
import {
  nativeAgyLogExtractDbRows,
  nativeAgyLogScanIncrementalAsync,
} from "../native/nativeBridge.ts";

/**
 * Antigravity (CLI / Desktop / IDE / 多账号影子 HOME) 本地用量日志增量同步器。
 *
 * 设计参考 Kettu 的 `usage/readers/antigravity.ts` 与 `acp/agy-proto.ts`：
 * - 全程只读扫描（`readOnly: true` + 无锁 SQLite 头部检查 + 短连接 `busy_timeout`），绝不写入、绝不阻塞运行中的 `agy`；
 * - 仅提取时间、模型、Token 明细、会话 ID 与标题/工作区，不读取对话正文；
 * - 优先读取 `conversations/<uuid>.db`（精确步级 Protobuf），缺失 `.db` 时安全回退读取 `brain/<uuid>/.system_generated/logs/transcript.jsonl`；
 * - 过滤 `originCascadeId !== sessionId` 避免父子/克隆步骤重复计算；
 * - 基于 `usage_scan_cursors(size, mtime_ns)` 实现增量扫描，首次全量扫完后日常同步仅扫变动文件。
 */

const AGY_APP_DATA_DIRS = [
  "antigravity-cli",
  "antigravity-acp",
  "antigravity",
  "antigravity-ide",
  "antigravity-idea",
] as const;

const SESSION_DB_RE = /^([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\.db$/i;
const SESSION_UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const PLACEHOLDER_MODEL_RE = /^model_placeholder_[a-z0-9_]+$/i;
const SQLITE_MAGIC = "SQLite format 3\0";
const SQLITE_MIN_BYTES = 4096;
const BUSY_TIMEOUT_MS = 600;
const MAX_TRANSCRIPT_BYTES = 24 * 1024 * 1024;
const YIELD_EVERY_FILES = 20;

const utf8 = new TextDecoder("utf-8");

const KNOWN_MODEL_ENUMS: Readonly<Record<number, string>> = {
  246: "gemini-2.5-pro",
  281: "claude-4-sonnet",
  282: "claude-4-sonnet-thinking",
  290: "claude-4-opus",
  291: "claude-4-opus-thinking",
  312: "gemini-2.5-flash",
  313: "gemini-2.5-flash-thinking",
  330: "gemini-2.5-flash-lite",
  333: "claude-sonnet-4-5",
  334: "claude-sonnet-4-5-thinking",
  340: "claude-haiku-4-5",
  341: "claude-haiku-4-5-thinking",
  342: "gpt-oss-120b-medium",
  1320: "gemini-3.8-flash-low",
  1322: "gemini-3.8-flash-tiered",
  1402: "claude-opus-5-5",
  1417: "gemini-4-argon",
  1418: "gemini-4-argon",
  1419: "gemini-4-argon",
  1427: "gemini-4-carbon",
  1437: "gemini-4-carbon",
  1525: "gemini-4-hydrogen",
  1526: "gemini-4-hydrogen",
  1527: "gemini-4-hydrogen",
  1532: "gemini-4-neon",
  1533: "gemini-4-neon",
  1537: "gemini-pro-orchestrator-neon",
  1667: "gemini-pro-orchestrator",
  1669: "gemini-4-hydrogen-orchestrator",
  1681: "gemini-pro-orchestrator-argon",
};

const PLACEHOLDER_MODELS: Readonly<Record<string, string>> = {
  MODEL_PLACEHOLDER_M532: "gemini-4-neon",
  MODEL_PLACEHOLDER_M534: "gemini-4-neon",
  MODEL_PLACEHOLDER_M535: "gemini-4-neon",
  MODEL_PLACEHOLDER_M537: "gemini-4-neon",
  MODEL_PLACEHOLDER_M525: "gemini-4-hydrogen",
  MODEL_PLACEHOLDER_M528: "gemini-4-hydrogen",
  MODEL_PLACEHOLDER_M530: "gemini-4-hydrogen",
  MODEL_PLACEHOLDER_M427: "gemini-4-carbon",
  MODEL_PLACEHOLDER_M417: "gemini-4-argon",
  MODEL_PLACEHOLDER_M418: "gemini-4-argon",
  MODEL_PLACEHOLDER_M419: "gemini-4-argon",
  MODEL_PLACEHOLDER_M667: "gemini-pro-orchestrator",
  MODEL_PLACEHOLDER_M669: "gemini-4-hydrogen-orchestrator",
  MODEL_PLACEHOLDER_M681: "gemini-pro-orchestrator-argon",
  MODEL_PLACEHOLDER_M318: "gemini-3.8-flash",
  MODEL_PLACEHOLDER_M320: "gemini-3.8-flash",
  MODEL_PLACEHOLDER_M322: "gemini-3.8-flash",
  MODEL_PLACEHOLDER_M406: "claude-opus-5-5-max",
  MODEL_PLACEHOLDER_M402: "claude-opus-5-5-high",
  MODEL_PLACEHOLDER_M401: "claude-opus-5-5-medium",
  MODEL_PLACEHOLDER_M400: "claude-opus-5-5-low",
  MODEL_PLACEHOLDER_M368: "claude-opus-5-5",
  MODEL_PLACEHOLDER_M407: "claude-sonnet-5-5-max",
  MODEL_PLACEHOLDER_M405: "claude-sonnet-5-5-high",
  MODEL_PLACEHOLDER_M404: "claude-sonnet-5-5-medium",
  MODEL_PLACEHOLDER_M403: "claude-sonnet-5-5-low",
  MODEL_PLACEHOLDER_M26: "claude-opus-4-6-thinking",
  MODEL_PLACEHOLDER_M35: "claude-sonnet-4-6",
  MODEL_PLACEHOLDER_M12: "claude-opus-4-5-thinking",
  MODEL_PLACEHOLDER_M11: "claude-opus-4-5",
  MODEL_PLACEHOLDER_M37: "gemini-3.1-pro",
  MODEL_PLACEHOLDER_M36: "gemini-3.1-pro",
  MODEL_PLACEHOLDER_M50: "gemini-3.1-flash-lite",
  MODEL_PLACEHOLDER_M47: "gemini-3-flash",
  MODEL_PLACEHOLDER_M18: "gemini-3-flash",
  MODEL_GOOGLE_GEMINI_2_5_PRO: "gemini-2.5-pro",
  MODEL_GOOGLE_GEMINI_2_5_FLASH: "gemini-2.5-flash",
  MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING: "gemini-2.5-flash",
  MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE: "gemini-2.5-flash-lite",
  MODEL_OPENAI_GPT_OSS_120B_MEDIUM: "gpt-oss-120b-medium",
};

interface Cursor {
  off: number;
}

function asBytes(raw: unknown): Uint8Array | null {
  if (!raw) return null;
  if (raw instanceof Uint8Array) return raw;
  if (ArrayBuffer.isView(raw)) {
    return new Uint8Array(raw.buffer, raw.byteOffset, raw.byteLength);
  }
  if (raw instanceof ArrayBuffer) return new Uint8Array(raw);
  return null;
}

function readVarint(buf: Uint8Array, cursor: Cursor, limit: number): bigint {
  if (cursor.off >= limit) return 0n;
  const first = buf[cursor.off]!;
  if (first < 0x80) {
    cursor.off += 1;
    return BigInt(first);
  }
  let value = 0n;
  let shift = 0n;
  for (let i = 0; i < 10 && cursor.off < limit; i++) {
    const byte = buf[cursor.off++]!;
    value |= BigInt(byte & 0x7f) << shift;
    if ((byte & 0x80) === 0) return BigInt.asUintN(64, value);
    shift += 7n;
  }
  while (cursor.off < limit && (buf[cursor.off++]! & 0x80) !== 0) {
    // 跳过异常超长 varint
  }
  return BigInt.asUintN(64, value);
}

function readSubLimit(buf: Uint8Array, cursor: Cursor, limit: number): number {
  const len = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
  return Math.min(limit, cursor.off + Math.max(0, len));
}

function readString(buf: Uint8Array, cursor: Cursor, limit: number): string {
  const end = readSubLimit(buf, cursor, limit);
  const text = end > cursor.off ? utf8.decode(buf.subarray(cursor.off, end)) : "";
  cursor.off = end;
  return text;
}

function skipField(buf: Uint8Array, cursor: Cursor, wireType: number, limit: number): void {
  if (wireType === 0) {
    readVarint(buf, cursor, limit);
  } else if (wireType === 1) {
    cursor.off = Math.min(limit, cursor.off + 8);
  } else if (wireType === 2) {
    cursor.off = readSubLimit(buf, cursor, limit);
  } else if (wireType === 5) {
    cursor.off = Math.min(limit, cursor.off + 4);
  } else if (wireType === 3) {
    while (cursor.off < limit) {
      const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
      if ((tag & 7) === 4) break;
      skipField(buf, cursor, tag & 7, limit);
    }
  } else if (wireType !== 4) {
    cursor.off = limit;
  }
}

function readTimestampMs(buf: Uint8Array, cursor: Cursor, limit: number): number | null {
  const end = readSubLimit(buf, cursor, limit);
  let seconds = 0n;
  let nanos = 0;
  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 1 && wt === 0) seconds = BigInt.asIntN(64, readVarint(buf, cursor, end));
    else if (fn === 2 && wt === 0) nanos = Number(BigInt.asIntN(32, readVarint(buf, cursor, end)));
    else skipField(buf, cursor, wt, end);
  }
  cursor.off = end;
  if (seconds <= 0n) return null;
  return Number(seconds) * 1000 + Math.floor(nanos / 1_000_000);
}

function decodeModelEnum(raw: bigint): string | null {
  const num = Number(BigInt.asUintN(32, raw));
  if (!Number.isFinite(num) || num <= 0) return null;
  if (KNOWN_MODEL_ENUMS[num]) return KNOWN_MODEL_ENUMS[num]!;
  const key = num >= 1000 ? `MODEL_PLACEHOLDER_M${num - 1000}` : `MODEL_PLACEHOLDER_M${num}`;
  return PLACEHOLDER_MODELS[key] ?? key;
}

export function isAgyPlaceholderModel(model: string | null | undefined): boolean {
  return typeof model === "string" && PLACEHOLDER_MODEL_RE.test(model.trim());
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
    if (fn === 1 && wt === 0) {
      model = decodeModelEnum(readVarint(buf, cursor, end));
    } else if (fn === 1 && wt === 2) {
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

interface DecodedStepMeta {
  readonly createdAtMs: number | null;
  readonly finishedGeneratingAtMs: number | null;
  readonly completedAtMs: number | null;
  readonly modelUsage: DecodedModelUsage | null;
  readonly generatorModel: string | null;
  readonly stepIndex: number;
  readonly genMetadataIdx: number | null;
  readonly originCascadeId: string | null;
}

export function decodeAgyLogStepMetadata(raw: unknown, fallbackIdx: number): DecodedStepMeta {
  const buf = asBytes(raw);
  if (!buf || buf.length === 0) {
    return {
      createdAtMs: null,
      finishedGeneratingAtMs: null,
      completedAtMs: null,
      modelUsage: null,
      generatorModel: null,
      stepIndex: fallbackIdx,
      genMetadataIdx: null,
      originCascadeId: null,
    };
  }
  const cursor: Cursor = { off: 0 };
  const limit = buf.length;
  let createdAtMs: number | null = null;
  let finishedGeneratingAtMs: number | null = null;
  let completedAtMs: number | null = null;
  let modelUsage: DecodedModelUsage | null = null;
  let generatorModel: string | null = null;
  let stepIndex = fallbackIdx;
  let genMetadataIdx: number | null = null;
  let originCascadeId: string | null = null;

  while (cursor.off < limit) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, limit)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 0) break;
    if (fn === 1 && wt === 2) {
      createdAtMs = readTimestampMs(buf, cursor, limit);
    } else if (fn === 7 && wt === 2) {
      finishedGeneratingAtMs = readTimestampMs(buf, cursor, limit);
    } else if (fn === 8 && wt === 2) {
      completedAtMs = readTimestampMs(buf, cursor, limit);
    } else if (fn === 9 && wt === 2) {
      modelUsage = decodeModelUsage(buf, cursor, limit);
    } else if (fn === 11 && wt === 0) {
      generatorModel = decodeModelEnum(readVarint(buf, cursor, limit));
    } else if (fn === 20 && wt === 2) {
      const subEnd = readSubLimit(buf, cursor, limit);
      while (cursor.off < subEnd) {
        const sTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, subEnd)));
        const sFn = sTag >>> 3;
        const sWt = sTag & 7;
        if (sFn === 0) break;
        if (sFn === 2 && sWt === 0) {
          stepIndex = Number(BigInt.asUintN(32, readVarint(buf, cursor, subEnd)));
        } else if (sFn === 3 && sWt === 0) {
          genMetadataIdx = Number(BigInt.asUintN(32, readVarint(buf, cursor, subEnd)));
        } else if (sFn === 4 && sWt === 2) {
          const cid = readString(buf, cursor, subEnd).trim().toLowerCase();
          if (cid) originCascadeId = cid;
        } else {
          skipField(buf, cursor, sWt, subEnd);
        }
      }
      cursor.off = subEnd;
    } else {
      skipField(buf, cursor, wt, limit);
    }
  }
  return {
    createdAtMs,
    finishedGeneratingAtMs,
    completedAtMs,
    modelUsage,
    generatorModel,
    stepIndex,
    genMetadataIdx,
    originCascadeId,
  };
}

interface DecodedGenMeta {
  readonly model: string | null;
  readonly responseModel: string | null;
  readonly modelDisplayName: string | null;
  readonly usage: DecodedModelUsage | null;
  readonly extraMeta: Record<string, string>;
}

function decodeStringMapEntry(buf: Uint8Array, cursor: Cursor, limit: number): [string, string] {
  const end = readSubLimit(buf, cursor, limit);
  let key = "";
  let val = "";
  while (cursor.off < end) {
    const tag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
    const fn = tag >>> 3;
    const wt = tag & 7;
    if (fn === 1 && wt === 2) key = readString(buf, cursor, end);
    else if (fn === 2 && wt === 2) val = readString(buf, cursor, end);
    else skipField(buf, cursor, wt, end);
  }
  cursor.off = end;
  return [key, val];
}

export function decodeAgyLogGenMetadata(raw: unknown): DecodedGenMeta | null {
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
      let responseModel: string | null = null;
      let modelDisplayName: string | null = null;
      let usage: DecodedModelUsage | null = null;
      const extraMeta: Record<string, string> = {};

      while (cursor.off < end) {
        const cTag = Number(BigInt.asUintN(32, readVarint(buf, cursor, end)));
        const cFn = cTag >>> 3;
        const cWt = cTag & 7;
        if (cFn === 0) break;
        if (cFn === 3 && cWt === 0) {
          model = decodeModelEnum(readVarint(buf, cursor, end));
        } else if (cFn === 4 && cWt === 2) {
          usage = decodeModelUsage(buf, cursor, end);
        } else if (cFn === 19 && cWt === 2) {
          const text = readString(buf, cursor, end).trim();
          if (text) responseModel = text;
        } else if (cFn === 20 && cWt === 2) {
          const [k, v] = decodeStringMapEntry(buf, cursor, end);
          if (k) extraMeta[k] = v;
        } else if (cFn === 21 && cWt === 2) {
          const text = readString(buf, cursor, end).trim();
          if (text) modelDisplayName = text;
        } else {
          skipField(buf, cursor, cWt, end);
        }
      }
      cursor.off = end;
      return { model, responseModel, modelDisplayName, usage, extraMeta };
    }
    skipField(buf, cursor, wt, limit);
  }
  return null;
}

export function resolveAgyLogModelName(input: {
  readonly responseModel?: string | null;
  readonly model?: string | null;
  readonly extraModelEnum?: string | null;
  readonly displayName?: string | null;
  readonly placeholderMap?: ReadonlyMap<string, string>;
}): string | null {
  const clean = (v: string | null | undefined): string => (typeof v === "string" ? v.trim() : "");
  const response = clean(input.responseModel);
  if (response && !isAgyPlaceholderModel(response)) return response;

  const candidates = [clean(input.model), clean(input.extraModelEnum), response];
  for (const cand of candidates) {
    if (!cand) continue;
    const upper = cand.toUpperCase();
    const dynamic = input.placeholderMap?.get(upper);
    if (dynamic && !isAgyPlaceholderModel(dynamic)) return dynamic;
    if (PLACEHOLDER_MODELS[upper]) return PLACEHOLDER_MODELS[upper]!;
    if (!isAgyPlaceholderModel(cand) && !upper.startsWith("MODEL_")) return cand;
  }

  const display = clean(input.displayName);
  if (display) {
    const base = display.replace(/\s*\([^)]*\)\s*$/, "").trim();
    if (base) {
      return base
        .toLowerCase()
        .replace(/[^a-z0-9.]+/g, "-")
        .replace(/^-+|-+$/g, "");
    }
  }
  return candidates.find(Boolean) ?? null;
}

function buildPlaceholderMap(gens: Iterable<DecodedGenMeta>): Map<string, string> {
  const map = new Map<string, string>();
  const authoritative = new Set<string>();
  for (const gen of gens) {
    const resolved = resolveAgyLogModelName({
      responseModel: gen.responseModel,
      model: gen.usage?.model ?? gen.model,
      extraModelEnum: gen.extraMeta.model_enum,
      displayName: gen.modelDisplayName,
    });
    if (!resolved || isAgyPlaceholderModel(resolved)) continue;
    const hasResponse = Boolean(gen.responseModel?.trim() && !isAgyPlaceholderModel(gen.responseModel));
    for (const raw of [gen.extraMeta.model_enum, gen.model, gen.usage?.model]) {
      if (!isAgyPlaceholderModel(raw)) continue;
      const key = raw!.trim().toUpperCase();
      if (!map.has(key) || (hasResponse && !authoritative.has(key))) {
        map.set(key, resolved);
        if (hasResponse) authoritative.add(key);
      }
    }
  }
  return map;
}

function matchGenMetadata(
  meta: DecodedStepMeta,
  genMap: ReadonlyMap<number, DecodedGenMeta>,
): DecodedGenMeta | null {
  const stepUsage = meta.modelUsage;
  if (!stepUsage) return null;
  const candidate = genMap.get(meta.genMetadataIdx ?? 0);
  const genUsage = candidate?.usage;
  if (!candidate || !genUsage) return null;
  if (stepUsage.requestId && genUsage.requestId) {
    return stepUsage.requestId === genUsage.requestId ? candidate : null;
  }
  const hasTokens =
    stepUsage.inputTokens > 0 || stepUsage.outputTokens > 0 || stepUsage.cacheReadTokens > 0;
  return hasTokens &&
    stepUsage.inputTokens === genUsage.inputTokens &&
    stepUsage.outputTokens === genUsage.outputTokens &&
    stepUsage.cacheReadTokens === genUsage.cacheReadTokens
    ? candidate
    : null;
}

function isSqliteReadyForRead(file: string): boolean {
  let fd: number | null = null;
  try {
    const st = fs.statSync(file);
    if (!st.isFile() || st.size < SQLITE_MIN_BYTES) return false;
    fd = fs.openSync(file, "r");
    const header = Buffer.alloc(16);
    const bytesRead = fs.readSync(fd, header, 0, 16, 0);
    return bytesRead === 16 && header.toString("latin1") === SQLITE_MAGIC;
  } catch {
    return false;
  } finally {
    if (fd !== null) {
      try {
        fs.closeSync(fd);
      } catch {
        // ignore
      }
    }
  }
}

async function statSqliteWithWal(
  file: string,
): Promise<{ readonly size: number; readonly mtimeNs: bigint } | null> {
  try {
    const main = await fsp.stat(file, { bigint: true });
    if (!main.isFile()) return null;
    let size = Number(main.size);
    let mtimeNs = main.mtimeNs;
    try {
      const wal = await fsp.stat(`${file}-wal`, { bigint: true });
      // 0 字节 -wal 不含任何未提交帧（只读打开 WAL 库时 SQLite 可能生成空 -wal），忽略它避免误触发全量重扫
      if (wal.isFile() && wal.size > 0n) {
        size += Number(wal.size);
        if (wal.mtimeNs > mtimeNs) mtimeNs = wal.mtimeNs;
      }
    } catch {
      // WAL file absent
    }
    return { size, mtimeNs };
  } catch {
    return null;
  }
}

function withReadOnlySqlite<T>(file: string, fn: (db: DatabaseSync) => T): T | null {
  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(file, { readOnly: true });
    try {
      db.exec(`PRAGMA busy_timeout = ${BUSY_TIMEOUT_MS};`);
    } catch {
      // ignore
    }
    return fn(db);
  } catch {
    return null;
  } finally {
    if (db) {
      try {
        db.close();
      } catch {
        // ignore
      }
    }
  }
}

interface ConversationSummaryInfo {
  readonly title: string | null;
  readonly workspaceName: string | null;
  /** 若该会话是子代理，则指向其顶层根会话 ID，使子代理 Token 自动归集到父会话用量中。 */
  readonly rootConversationId: string | null;
}

function parseWorkspaceBasename(raw: unknown): string | null {
  if (typeof raw !== "string" || !raw.trim()) return null;
  const decodeUri = (uri: string): string | null => {
    const trimmed = uri.trim();
    if (!trimmed) return null;
    let pathname = trimmed;
    if (/^file:\/\//i.test(trimmed)) {
      try {
        pathname = decodeURIComponent(new URL(trimmed).pathname);
      } catch {
        return null;
      }
    }
    const base = path.basename(pathname.replace(/\/+$/, ""));
    return base || null;
  };
  try {
    const parsed = JSON.parse(raw) as unknown;
    if (Array.isArray(parsed)) {
      for (const item of parsed) {
        if (typeof item === "string") {
          const base = decodeUri(item);
          if (base) return base;
        }
      }
      return null;
    }
    if (typeof parsed === "string") return decodeUri(parsed);
  } catch {
    // plain string
  }
  return decodeUri(raw);
}

function readConversationSummaries(rootDir: string): Map<string, ConversationSummaryInfo> {
  const map = new Map<string, ConversationSummaryInfo>();
  const summaryDb = path.join(rootDir, "conversation_summaries.db");
  if (!isSqliteReadyForRead(summaryDb)) return map;
  withReadOnlySqlite(summaryDb, (db) => {
    const tableCols = new Set(
      (db.prepare("PRAGMA table_info(conversation_summaries)").all() as Array<{ name?: string }>).map((c) =>
        typeof c.name === "string" ? c.name.toLowerCase() : "",
      ),
    );
    const hasParent = tableCols.has("parent_conversation_id");
    const selectSql = hasParent
      ? "SELECT conversation_id, title, workspace_uris, parent_conversation_id FROM conversation_summaries"
      : "SELECT conversation_id, title, workspace_uris FROM conversation_summaries";
    const rows = db.prepare(selectSql).all() as Array<{
      conversation_id?: string;
      title?: string;
      workspace_uris?: string;
      parent_conversation_id?: string;
    }>;
    const rawById = new Map<
      string,
      { title: string | null; workspaceName: string | null; parentId: string | null }
    >();
    for (const r of rows) {
      const id = typeof r.conversation_id === "string" ? r.conversation_id.trim().toLowerCase() : "";
      if (!id) continue;
      const title = typeof r.title === "string" && r.title.trim() ? r.title.trim() : null;
      const workspaceName = parseWorkspaceBasename(r.workspace_uris);
      const parentId =
        typeof r.parent_conversation_id === "string" && r.parent_conversation_id.trim()
          ? r.parent_conversation_id.trim().toLowerCase()
          : null;
      rawById.set(id, { title, workspaceName, parentId });
    }
    for (const [id, entry] of rawById) {
      let rootId: string | null = null;
      if (entry.parentId) {
        let cursor: string | null = entry.parentId;
        const visited = new Set<string>([id]);
        for (let depth = 0; depth < 8 && cursor; depth++) {
          if (visited.has(cursor)) break;
          visited.add(cursor);
          rootId = cursor;
          cursor = rawById.get(cursor)?.parentId ?? null;
        }
      }
      const rootInfo = rootId ? rawById.get(rootId) : null;
      map.set(id, {
        title: rootInfo?.title ?? entry.title,
        workspaceName: rootInfo?.workspaceName ?? entry.workspaceName,
        rootConversationId: rootId,
      });
    }
  });
  return map;
}

interface ExtractedStep {
  readonly stepIndex: number;
  readonly atMs: number;
  readonly model: string | null;
  readonly inputTokens: number;
  readonly cachedTokens: number;
  readonly cacheWriteTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly outputTokens: number;
}

function inferStepModels(steps: readonly ExtractedStep[]): Array<string | null> {
  const models = steps.map((s) => s.model);
  const isResolved = (m: string | null | undefined): m is string =>
    Boolean(m && !isAgyPlaceholderModel(m));
  for (let i = 0; i < models.length; i++) {
    if (isResolved(models[i])) continue;
    let inferred: string | null = null;
    for (let prev = i - 1; prev >= 0; prev--) {
      if (isResolved(models[prev])) {
        inferred = models[prev]!;
        break;
      }
    }
    if (!inferred) {
      for (let next = i + 1; next < models.length; next++) {
        if (isResolved(models[next])) {
          inferred = models[next]!;
          break;
        }
      }
    }
    if (inferred) models[i] = inferred;
  }
  return models;
}

function toLedgerRows(
  steps: readonly ExtractedStep[],
  sessionId: string,
  agyAccountId: string | null,
  summary: ConversationSummaryInfo | undefined,
): AgyLogLedgerRowInput[] {
  const normCid = sessionId.toLowerCase();
  const effectiveSessionId = summary?.rootConversationId ?? normCid;
  const models = inferStepModels(steps);
  const displayTitle =
    summary?.title ||
    (summary?.workspaceName ? `${summary.workspaceName} · Antigravity` : `Antigravity ${effectiveSessionId.slice(0, 8)}`);

  return steps.map((s, i) => ({
    messageId: `agylog:${normCid}:${s.stepIndex}`,
    agySessionId: effectiveSessionId,
    threadTitle: displayTitle,
    agyAccount: agyAccountId,
    modelId: models[i] ?? null,
    inputTokens: s.inputTokens,
    cachedTokens: s.cachedTokens,
    cacheWriteTokens: s.cacheWriteTokens,
    thinkingTokens: s.thinkingTokens,
    responseTokens: s.responseTokens,
    outputTokens: s.outputTokens,
    createdAt: new Date(s.atMs).toISOString(),
  }));
}

/**
 * 用 `typeof()`/`length()` 先读 SQLite 记录头再迭代游标（对齐 t3code #58403）：
 * - 超过 `INLINE_LOG_BLOB_BYTES` (128 KiB) 的大 blob 返回占位 `1`，稍后按 `rowid` 单独拉取，避免整表 `.all()` 把大体积图片/附件一次全拷进内存；
 * - 非 blob / NULL 类型直接在 SQL 层跳过或返回 `0`。
 */
const INLINE_LOG_BLOB_BYTES = 128 * 1024;

function readAgySqliteMetadataRows(
  db: DatabaseSync,
  table: "gen_metadata" | "steps",
  column: "data" | "metadata",
  skipNull: boolean,
): Array<{ idx: number; blob: unknown }> {
  const scanStmt = db.prepare(
    `SELECT rowid AS row_id, idx,
      CASE typeof(${column})
        WHEN 'null' THEN NULL
        WHEN 'blob' THEN CASE WHEN length(${column}) > ${INLINE_LOG_BLOB_BYTES} THEN 1 ELSE ${column} END
        ELSE 0
      END AS data
    FROM ${table} ORDER BY rowid ASC`,
  );
  const entries: Array<{ idx: number; blob: unknown }> = [];
  const oversized: Array<{ rowId: number; idx: number }> = [];
  for (const row of scanStmt.iterate() as IterableIterator<{ row_id?: unknown; idx?: unknown; data?: unknown }>) {
    if (skipNull && (row.data === null || row.data === 0)) continue;
    const idx = typeof row.idx === "number" ? row.idx : Number(row.idx);
    if (!Number.isFinite(idx)) continue;
    if (row.data === 1) {
      if (typeof row.row_id === "number") oversized.push({ rowId: row.row_id, idx });
      continue;
    }
    if (!row.data || typeof row.data === "number") continue;
    entries.push({ idx, blob: row.data });
  }
  if (oversized.length > 0) {
    const fetchOversizedStmt = db.prepare(`SELECT ${column} AS data FROM ${table} WHERE rowid = ?`);
    for (const item of oversized) {
      const single = fetchOversizedStmt.get(item.rowId) as { data?: unknown } | undefined;
      if (single?.data && typeof single.data !== "number") {
        entries.push({ idx: item.idx, blob: single.data });
      }
    }
  }
  entries.sort((a, b) => a.idx - b.idx);
  return entries;
}

export function extractAgyConversationDbRows(
  file: string,
  sessionId: string,
  agyAccountId: string | null,
  fallbackAtMs: number,
  summary?: ConversationSummaryInfo,
): AgyLogLedgerRowInput[] | null {
  const nativeRows = nativeAgyLogExtractDbRows(
    file,
    sessionId,
    agyAccountId,
    fallbackAtMs,
    summary,
  );
  if (nativeRows !== undefined) {
    return nativeRows;
  }
  const normCid = sessionId.toLowerCase();
  return withReadOnlySqlite(file, (db) => {
    const genMap = new Map<number, DecodedGenMeta>();
    try {
      for (const row of readAgySqliteMetadataRows(db, "gen_metadata", "data", true)) {
        const decoded = decodeAgyLogGenMetadata(row.blob);
        if (decoded) genMap.set(row.idx, decoded);
      }
    } catch {
      // 兼容无 gen_metadata 表的旧库
    }

    const placeholderMap = buildPlaceholderMap(genMap.values());
    let stepRows: Array<{ idx: number; blob: unknown }> = [];
    try {
      stepRows = readAgySqliteMetadataRows(db, "steps", "metadata", true);
    } catch {
      return [];
    }

    const extracted: ExtractedStep[] = [];
    for (const row of stepRows) {
      const idx = row.idx;
      const meta = decodeAgyLogStepMetadata(row.blob, idx);
      // 跳过从父会话/其他会话克隆来的步骤，杜绝子代理/分支会话重复计数
      if (meta.originCascadeId && meta.originCascadeId !== normCid) continue;
      const usage = meta.modelUsage;
      if (!usage) continue;
      const inputTokens = Math.max(0, usage.inputTokens);
      const outputTokens = Math.max(0, usage.outputTokens);
      const cachedTokens = Math.max(0, usage.cacheReadTokens);
      if (inputTokens === 0 && outputTokens === 0 && cachedTokens === 0) continue;

      const gen = matchGenMetadata(meta, genMap);
      const model = resolveAgyLogModelName({
        responseModel: gen?.responseModel,
        model: usage.model ?? meta.generatorModel ?? gen?.model,
        extraModelEnum: gen?.extraMeta.model_enum,
        displayName: gen?.modelDisplayName,
        placeholderMap,
      });
      const atMs = meta.finishedGeneratingAtMs ?? meta.completedAtMs ?? meta.createdAtMs ?? fallbackAtMs;

      extracted.push({
        stepIndex: meta.stepIndex,
        atMs,
        model,
        inputTokens,
        cachedTokens,
        cacheWriteTokens: 0,
        thinkingTokens: Math.max(0, usage.thinkingTokens),
        responseTokens: Math.max(0, usage.responseTokens),
        outputTokens,
      });
    }

    return toLedgerRows(extracted, normCid, agyAccountId, summary);
  });
}

function nonNegInt(value: unknown): number {
  return typeof value === "number" && Number.isFinite(value) && value > 0 ? Math.trunc(value) : 0;
}

export async function extractAgyTranscriptFallbackRows(
  file: string,
  sessionId: string,
  agyAccountId: string | null,
  fallbackAtMs: number,
  summary?: ConversationSummaryInfo,
): Promise<AgyLogLedgerRowInput[]> {
  let raw: string;
  try {
    raw = await fsp.readFile(file, "utf8");
  } catch {
    return [];
  }
  const extracted: ExtractedStep[] = [];
  let lineIndex = 0;
  for (const line of raw.split("\n")) {
    if (!line.includes('_tokens"')) continue;
    let rec: Record<string, unknown>;
    try {
      const parsed = JSON.parse(line) as unknown;
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) continue;
      rec = parsed as Record<string, unknown>;
    } catch {
      continue;
    }
    const inputTokens = nonNegInt(rec.input_tokens);
    const outputTokens = nonNegInt(rec.output_tokens);
    const cachedTokens = nonNegInt(rec.cache_read_tokens);
    const cacheWriteTokens = nonNegInt(rec.cache_write_tokens) || nonNegInt(rec.cache_creation_tokens);
    if (inputTokens === 0 && outputTokens === 0 && cachedTokens === 0 && cacheWriteTokens === 0) {
      continue;
    }
    const thinkingTokens = nonNegInt(rec.thinking_tokens);
    const responseTokens = nonNegInt(rec.response_tokens) || Math.max(0, outputTokens - thinkingTokens);
    const stepIndex =
      typeof rec.step_index === "number" && Number.isFinite(rec.step_index)
        ? Math.trunc(rec.step_index)
        : lineIndex++;
    const model = resolveAgyLogModelName({
      responseModel: typeof rec.response_model === "string" ? rec.response_model : null,
      model: typeof rec.model === "string" ? rec.model : null,
      displayName: typeof rec.model_display_name === "string" ? rec.model_display_name : null,
    });
    const parsedAt = typeof rec.created_at === "string" ? Date.parse(rec.created_at) : Number.NaN;
    extracted.push({
      stepIndex,
      atMs: Number.isFinite(parsedAt) ? parsedAt : fallbackAtMs,
      model,
      inputTokens,
      cachedTokens,
      cacheWriteTokens,
      thinkingTokens,
      responseTokens,
      outputTokens,
    });
  }
  return toLedgerRows(extracted, sessionId, agyAccountId, summary);
}

interface AgyRootTarget {
  readonly rootDir: string;
  readonly agyAccountId: string | null;
}

export interface AgyLogSyncConfig {
  readonly hostHome?: string;
  readonly agyAccountsDir?: string;
  readonly disabledAgyAccountsDir?: string;
  readonly extraHomes?: readonly string[];
  /** 直接作为 GEMINI_HOME 的目录（如托管版 `<dataDir>/antigravity/profile`，其下直挂 `antigravity-acp/`）。 */
  readonly extraGeminiDirs?: readonly string[];
}

export interface AgyLogSyncStatus {
  readonly syncing: boolean;
  readonly lastSyncAt: string | null;
  readonly scannedFiles: number;
  readonly updatedFiles: number;
  readonly importedSteps: number;
  readonly skippedFiles: number;
}

function collectAccountHomes(dir: string | undefined): Array<{ homePath: string; accountId: string }> {
  if (!dir) return [];
  let entries: fs.Dirent[];
  try {
    entries = fs.readdirSync(dir, { withFileTypes: true });
  } catch {
    return [];
  }
  const out: Array<{ homePath: string; accountId: string }> = [];
  for (const entry of entries) {
    if (!entry.isDirectory()) continue;
    out.push({ homePath: path.join(dir, entry.name), accountId: entry.name });
  }
  return out;
}

async function discoverAgyRoots(cfg: AgyLogSyncConfig): Promise<AgyRootTarget[]> {
  const candidates: Array<{ geminiDir: string; agyAccountId: string | null }> = [];
  const explicitHostHome = cfg.hostHome?.trim() || "";
  const hostHome = explicitHostHome || os.homedir();
  // Explicit cfg.hostHome (used by isolated tests & multi-home scans) takes precedence over env override.
  const customGemini = explicitHostHome ? "" : (process.env.ANTIGRAVITY_GEMINI_DIR?.trim() || "");
  candidates.push({
    geminiDir: customGemini || path.join(hostHome, ".gemini"),
    agyAccountId: null,
  });

  for (const acc of collectAccountHomes(cfg.agyAccountsDir)) {
    candidates.push({
      geminiDir: path.join(acc.homePath, ".gemini"),
      agyAccountId: acc.accountId,
    });
  }
  for (const acc of collectAccountHomes(cfg.disabledAgyAccountsDir)) {
    candidates.push({
      geminiDir: path.join(acc.homePath, ".gemini"),
      agyAccountId: acc.accountId,
    });
  }
  for (const home of cfg.extraHomes ?? []) {
    if (!home.trim()) continue;
    candidates.push({
      geminiDir: path.join(home.trim(), ".gemini"),
      agyAccountId: null,
    });
  }
  for (const dir of cfg.extraGeminiDirs ?? []) {
    if (!dir.trim()) continue;
    candidates.push({
      geminiDir: dir.trim(),
      agyAccountId: null,
    });
  }

  const seen = new Set<string>();
  const roots: AgyRootTarget[] = [];
  for (const cand of candidates) {
    const canonical = await fsp.realpath(cand.geminiDir).catch(() => path.resolve(cand.geminiDir));
    if (seen.has(canonical)) continue;
    seen.add(canonical);
    for (const appDir of AGY_APP_DATA_DIRS) {
      const rootDir = path.join(canonical, appDir);
      try {
        if ((await fsp.stat(rootDir)).isDirectory()) {
          roots.push({ rootDir, agyAccountId: cand.agyAccountId });
        }
      } catch {
        // not present
      }
    }
  }
  return roots;
}

const yieldEventLoop = (): Promise<void> => new Promise((resolve) => setImmediate(resolve));

export class AgyLogSyncService {
  private readonly db: KeyCodeDatabase;
  private readonly cfg: AgyLogSyncConfig;
  private inFlight: Promise<AgyLogSyncStatus> | null = null;
  private lastStatus: AgyLogSyncStatus = {
    syncing: false,
    lastSyncAt: null,
    scannedFiles: 0,
    updatedFiles: 0,
    importedSteps: 0,
    skippedFiles: 0,
  };
  private timer: NodeJS.Timeout | null = null;

  constructor(db: KeyCodeDatabase, cfg: AgyLogSyncConfig = {}) {
    this.db = db;
    this.cfg = cfg;
  }

  getStatus(): AgyLogSyncStatus {
    return {
      ...this.lastStatus,
      syncing: this.inFlight !== null,
    };
  }

  /** 启动后台非阻塞首次同步与周期增量同步。 */
  startBackground(intervalMs = 3 * 60_000): void {
    const bootTimer = setTimeout(() => {
      void this.syncIncremental().catch((err) => {
        console.warn("[AgyLogSync] 首次后台同步失败:", (err as Error).message);
      });
    }, 2_000);
    bootTimer.unref();

    if (this.timer) clearInterval(this.timer);
    this.timer = setInterval(() => {
      void this.syncIncremental().catch((err) => {
        console.warn("[AgyLogSync] 定时增量同步失败:", (err as Error).message);
      });
    }, intervalMs);
    this.timer.unref();
  }

  stop(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  /** 触发一次增量同步（并发调用自动复用同一个进行中的 Promise）。 */
  syncIncremental(): Promise<AgyLogSyncStatus> {
    if (this.inFlight) return this.inFlight;
    const run = this.runSync().finally(() => {
      this.inFlight = null;
    });
    this.inFlight = run;
    return run;
  }

  private async runSync(): Promise<AgyLogSyncStatus> {
    const roots = await discoverAgyRoots(this.cfg);
    const cursors = this.db.listUsageScanCursors("agy_log");

    const nativeScan = await nativeAgyLogScanIncrementalAsync(
      roots.map((r) => ({ rootDir: r.rootDir, agyAccountId: r.agyAccountId })),
      Array.from(cursors.values(), (c) => ({
        filePath: c.filePath,
        size: c.size,
        mtimeNs: c.mtimeNs,
      })),
    );
    if (nativeScan !== null) {
      let updatedFiles = 0;
      let importedSteps = 0;
      let processedSinceYield = 0;

      for (const batch of nativeScan.batches) {
        this.db.upsertAgyLogUsageBatch(batch.rows, {
          filePath: batch.filePath,
          source: "agy_log",
          size: batch.size,
          mtimeNs: batch.mtimeNs,
        });
        updatedFiles += 1;
        importedSteps += batch.rows.length;

        if (++processedSinceYield >= YIELD_EVERY_FILES) {
          processedSinceYield = 0;
          await yieldEventLoop();
        }
      }

      const finished: AgyLogSyncStatus = {
        syncing: false,
        lastSyncAt: new Date().toISOString(),
        scannedFiles: nativeScan.scannedFiles,
        updatedFiles,
        importedSteps,
        skippedFiles: nativeScan.skippedFiles,
      };
      this.lastStatus = finished;
      return finished;
    }

    const readyDbSessions = new Set<string>();

    let scannedFiles = 0;
    let updatedFiles = 0;
    let importedSteps = 0;
    let skippedFiles = 0;
    let processedSinceYield = 0;

    for (const target of roots) {
      const summaries = readConversationSummaries(target.rootDir);

      // 1. 扫描 conversations/*.db
      const convDir = path.join(target.rootDir, "conversations");
      const convEntries = await fsp.readdir(convDir, { withFileTypes: true }).catch(() => null);
      if (convEntries) {
        for (const entry of convEntries) {
          if (entry.isDirectory()) continue;
          const match = SESSION_DB_RE.exec(entry.name);
          if (!match?.[1]) continue;
          const sessionId = match[1].toLowerCase();
          const file = path.join(convDir, entry.name);
          const stat = await statSqliteWithWal(file);
          if (!stat) continue;

          scannedFiles += 1;
          readyDbSessions.add(sessionId);

          const prev = cursors.get(file);
          const mtimeKey = String(stat.mtimeNs);
          if (prev && prev.size === stat.size && prev.mtimeNs === mtimeKey) {
            skippedFiles += 1;
            continue;
          }

          if (!isSqliteReadyForRead(file)) {
            skippedFiles += 1;
            continue;
          }

          const fallbackAtMs = Number(stat.mtimeNs / 1_000_000n);
          const rows = extractAgyConversationDbRows(
            file,
            sessionId,
            target.agyAccountId,
            fallbackAtMs,
            summaries.get(sessionId),
          );
          if (rows !== null) {
            this.db.upsertAgyLogUsageBatch(rows, {
              filePath: file,
              source: "agy_log",
              size: stat.size,
              mtimeNs: mtimeKey,
            });
            updatedFiles += 1;
            importedSteps += rows.length;
          }

          if (++processedSinceYield >= YIELD_EVERY_FILES) {
            processedSinceYield = 0;
            await yieldEventLoop();
          }
        }
      }

      // 2. 对没有可用 .db 的会话回退扫描 brain/<uuid>/.system_generated/logs/transcript.jsonl
      const brainDir = path.join(target.rootDir, "brain");
      const brainEntries = await fsp.readdir(brainDir, { withFileTypes: true }).catch(() => null);
      if (brainEntries) {
        for (const entry of brainEntries) {
          if (!entry.isDirectory() && !entry.isSymbolicLink()) continue;
          if (!SESSION_UUID_RE.test(entry.name)) continue;
          const sessionId = entry.name.toLowerCase();
          if (readyDbSessions.has(sessionId)) continue;

          const file = path.join(brainDir, entry.name, ".system_generated", "logs", "transcript.jsonl");
          const st = await fsp.stat(file, { bigint: true }).catch(() => null);
          if (!st || !st.isFile()) continue;
          const size = Number(st.size);
          if (size <= 0 || size > MAX_TRANSCRIPT_BYTES) continue;

          scannedFiles += 1;
          const mtimeKey = String(st.mtimeNs);
          const prev = cursors.get(file);
          if (prev && prev.size === size && prev.mtimeNs === mtimeKey) {
            skippedFiles += 1;
            continue;
          }

          const fallbackAtMs = Number(st.mtimeNs / 1_000_000n);
          const rows = await extractAgyTranscriptFallbackRows(
            file,
            sessionId,
            target.agyAccountId,
            fallbackAtMs,
            summaries.get(sessionId),
          );
          this.db.upsertAgyLogUsageBatch(rows, {
            filePath: file,
            source: "agy_log",
            size,
            mtimeNs: mtimeKey,
          });
          updatedFiles += 1;
          importedSteps += rows.length;

          if (++processedSinceYield >= YIELD_EVERY_FILES) {
            processedSinceYield = 0;
            await yieldEventLoop();
          }
        }
      }
    }

    const finished: AgyLogSyncStatus = {
      syncing: false,
      lastSyncAt: new Date().toISOString(),
      scannedFiles,
      updatedFiles,
      importedSteps,
      skippedFiles,
    };
    this.lastStatus = finished;
    return finished;
  }
}
