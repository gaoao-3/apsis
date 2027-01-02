import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { pathToFileURL } from "node:url";

import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import { compareVersions } from "../update.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type {
  AttachmentRef,
  LiveStreamState,
  PendingUiAutoReview,
  PendingUiFormField,
  PendingUiFormOption,
  PendingUiRequest,
  SlashCommandDescriptor,
  ThreadMessage,
  ThinkingLevel,
  TodoItem,
  ToolCallRecord,
} from "../types.ts";
import {
  AcpJsonRpcError,
  AgyAcpProcess,
  ANTIGRAVITY_SIGN_IN_REQUIRED_MESSAGE,
} from "./AgyAcpProcess.ts";
import {
  AgyAccountHealthStore,
  isAccountDisabledError,
  isQuotaBlockedError,
  isStandaloneDisabledReplyText,
} from "./accountHealth.ts";
import {
  AgyAccountError,
  AgyAccountMetaStore,
  createAgyAccountHome,
  type AgyAccountState,
  deleteAgyAccount,
  findAgyAccount,
  isValidAgyAccountId,
  listAgyAccounts,
  listAgyAccountStates,
  setAgyAccountEnabled,
  updateAgyAccountLabel,
} from "./accounts.ts";
import {
  type AcpConfigOption,
  type AcpPromptMediaBlock,
  type AcpPromptResult,
  flattenAcpConfigOptionChoices,
  isReplaySessionUpdate,
  parsePermissionOptions,
  readSessionUpdateMessageId,
  readSessionUpdateSessionId,
} from "../acp/protocol.ts";
import { AcpSessionRuntime, buildPromptBlocks } from "../acp/runtime.ts";
import {
  type AgyAccountQuota,
  type AgyRuntimeSpec,
  type HubQuotaProvider,
  AgyQuotaService,
  calibrateAgyUsageMarkdown,
  isAgyAcpUsageMarkdown,
} from "./quota.ts";
import type { AgyToolBridge } from "./toolBridge.ts";
import { buildShadowEnv, logShadowHomePluginSync, prepareShadowHome } from "./shadowHome.ts";
import {
  AgySubagentError,
  type AgySubagentSummary,
  type AgySubagentTranscript,
  findNativeSubagentId,
  listAgySubagents,
  readAgySubagentAsset,
  readAgySubagentTranscript,
} from "./subagentTranscript.ts";
import { readThreadSwarmSummary } from "../agyHub/HubSwarmReader.ts";
import {
  estimateContextBreakdownFromMessages,
  readAgySessionWorkspacePaths,
  readLatestAgyCompactionInfo,
  readLatestAgyStepTelemetry,
} from "./telemetryReader.ts";
import { buildUsageLimitAutoResume } from "../threads/threadAutomation.ts";
import {
  formatAgyTurnFailureMessage,
  watchAgyTurnOutcome,
} from "./turnOutcome.ts";
import {
  buildAntigravitySessionMeta,
  AntigravityManagedRuntimeService,
  resolveEffectiveAgyAuthMethod,
} from "./managedRuntime.ts";
import { type LegacyAgyMigrationResult, runLegacyAgyMigration } from "./legacyMigration.ts";
import { AntigravityManagedAuthService } from "./managedAuth.ts";
import {
  AGY_EDIT_DIFF_OMITTED,
  buildAgyEditPatch,
  extractAgyEditTargetPath,
  isAgySnippetPatch,
  readAgyPreEditFile,
} from "./editDiffLocator.ts";
import {
  boundAgyToolText,
  extractAgyCommandLine,
  extractAgySecurityWarnings,
  extractAgyToolOutputText,
  sanitizeAgyToolPayload,
} from "./toolPayload.ts";
import {
  APSIS_CLIENT_RENDER_INSTRUCTIONS,
  buildArtifactProcessEnv,
  extractBrainArtifactsFromMessage,
  extractInlineArtifactsFromMessage,
} from "../artifacts.ts";
import {
  defaultPromptCacheTtlMs,
  resolveEffectiveContextWindow,
  resolvePromptCacheAnchorIso,
} from "../modelWindow.ts";
import { inspectProcessTree } from "../processTree.ts";
import { prepareCommandForSpawn } from "../platform.ts";

function parsePositiveDurationMs(envValue: string | undefined, fallbackMs: number): number {
  const rawStr = envValue?.trim();
  if (!rawStr) return fallbackMs;
  const raw = Number(rawStr);
  return Number.isFinite(raw) && raw > 0 ? Math.floor(raw) : fallbackMs;
}

// 对齐上游 #57252：过早回收空闲 `agy` 进程会破坏 prompt cache 粘性并在恢复时注出误导性的重连提示，默认保留 30 分钟。
const IDLE_REAP_MS = parsePositiveDurationMs(
  process.env.APSIS_IDLE_REAP_MS ?? process.env.KEYCODE_IDLE_REAP_MS,
  30 * 60_000,
);
/** 运行过子代理/swarm 的会话常驻内存显著更高，无运行中子代理且空闲 3 分钟后优先回收整棵进程树。 */
const SUBAGENT_IDLE_REAP_MS = parsePositiveDurationMs(
  process.env.APSIS_SUBAGENT_IDLE_REAP_MS ?? process.env.KEYCODE_SUBAGENT_IDLE_REAP_MS,
  3 * 60_000,
);
/** 超过该时间未更新的 "running" 子代理记录视为已崩溃/失联，不再永久阻断空闲进程回收。 */
const LIVE_SUBAGENT_STALE_MS = 30 * 60_000;
/** 常驻温热空闲 agy acp 会话上限（LRU 淘汰最久未用的空闲进程，防止切会话累积数 GB 内存）。 */
const MAX_IDLE_AGY_SESSIONS = (() => {
  const rawStr = (process.env.APSIS_MAX_IDLE_AGY_SESSIONS ?? process.env.KEYCODE_MAX_IDLE_AGY_SESSIONS)?.trim();
  if (!rawStr) return 2;
  const raw = Number(rawStr);
  return Number.isFinite(raw) && raw >= 0 ? Math.min(16, Math.floor(raw)) : 2;
})();
/** 单个工具的输出上限：保留尾部（报错通常在后面），头部明确标注被截断。 */
const TOOL_TEXT_LIMIT = 8_000;
const TOOL_ARGS_LIMIT = 2_000;
/** 单个回合的硬超时：冷构建 + 单元测试 + lint 可能跑很久，允许用环境变量放宽。 */
const PROMPT_TIMEOUT_MS =
  Number(process.env.APSIS_AGY_PROMPT_TIMEOUT_MS ?? process.env.KEYCODE_AGY_PROMPT_TIMEOUT_MS ?? "") || 60 * 60_000;
const PERMISSION_TIMEOUT_MS = 10 * 60_000;
/** ACP 原生 `/compact` 指令超时（实测 agy 1.6.3 约 5s 完成，留 3 分钟余量后回落摘要压缩）。 */
const NATIVE_COMPACT_TIMEOUT_MS = 180_000;
function formatAgyCompactionSystemText(input: {
  readonly isAuto: boolean;
  readonly tokensBefore: number | null;
  readonly tokensAfter: number | null;
  readonly summaryExcerpt?: string | null;
  readonly fallbackNote?: string | null;
}): string {
  const header = input.isAuto ? "上下文已自动压缩" : "上下文已压缩";
  const tokenPart =
    input.tokensBefore !== null && input.tokensBefore > 0 && input.tokensAfter !== null && input.tokensAfter >= 0
      ? `（${input.tokensBefore.toLocaleString()} → ${input.tokensAfter.toLocaleString()} tokens）`
      : input.tokensBefore !== null && input.tokensBefore > 0
        ? `（压缩前 ${input.tokensBefore.toLocaleString()} tokens）`
        : input.tokensAfter !== null && input.tokensAfter >= 0
          ? `（压缩后 ${input.tokensAfter.toLocaleString()} tokens）`
          : "";
  const excerpt = input.summaryExcerpt?.trim();
  if (excerpt) return `${header}${tokenPart}：${excerpt.slice(0, 240)}`;
  const fallback = input.fallbackNote?.trim();
  if (fallback) return `${header}${tokenPart ? tokenPart.slice(0, -1) + `，${fallback}）` : `（${fallback}）`}`;
  return `${header}${tokenPart}`;
}
/** agy 流空闲超时为 5m 且内部重试 2 次（约 10m 完全静默），卡死收尾线须大于两轮重试之和。 */
const AGY_TURN_STALL_TIMEOUT_MS = 16 * 60_000;
/** `session/close` 只用于让 agy 落盘会话，拿不到回包也必须继续杀进程。 */
const SESSION_CLOSE_TIMEOUT_MS = 5_000;
/** `session/cancel` 后下一轮 prompt 发起前的最大等待窗口：避免上一轮未收口时并发撞车。 */
const CANCEL_WAIT_TIMEOUT_MS = parsePositiveDurationMs(
  process.env.APSIS_AGY_CANCEL_WAIT_MS ?? process.env.KEYCODE_AGY_CANCEL_WAIT_MS,
  3_000,
);
/** agy 1.5.1 起对所有客户端开放非 Gemini 模型，早于此版本才需要伪装成 Zed。 */
const AGY_OPEN_MODEL_ACCESS_VERSION = "1.5.1";
/** 探测 `agy --version` 的超时：只用于决定 clientInfo，探测失败按最新版本处理。 */
const AGY_VERSION_PROBE_TIMEOUT_MS = 5_000;
/** 冒充 Zed 时使用其公开版本号；正常路径上报自己的客户端名与版本。 */
const APSIS_ACP_CLIENT_VERSION = "0.10.0";
const STREAM_FLUSH_INTERVAL_MS = 50;
/** 16 路并发 tool_call 突发时的短微合并窗口：首工具立推，后续 16ms 合批广播。 */
const TOOL_BURST_FLUSH_INTERVAL_MS = 16;
const VALID_THINKING_LEVELS = new Set<string>([
  "off",
  "minimal",
  "low",
  "medium",
  "high",
  "xhigh",
  "max",
]);

const AGY_LONG_COMMAND_INSTRUCTIONS = `执行构建、测试、安装依赖等可能耗时较长的命令时：
1. run_command 必须设置 WaitMsBeforeAsync=1800000、RunPersistent=false，不得使用 &、nohup 或主动转后台。
2. 若工具仍将命令转为后台，必须持续读取输出并等待进程退出；未获得最终退出码和成功/失败结果前，不得结束回合，也不得仅回复“仍在运行”。
3. 在 Apsis 仓库验证 daemon 时，统一执行 daemon/scripts/test.sh，不要依赖沙盒默认的 node/npx 版本。
4. 通过 invoke_subagent 派发的子代理在任务完成且结果已汇总、改动已合并后，若无需继续追问，应及时调用 manage_subagents(action="kill") 主动回收闲置子代理并释放其工作区与内存。

${APSIS_CLIENT_RENDER_INSTRUCTIONS}`;

/** 会话级固定规则与跨引擎历史摘要一起注入 agy 的 systemPrompt.append。 */
export function buildAgySystemPromptAppend(contextSeed: string | null): string {
  const seed = contextSeed?.trim();
  return seed ? `${AGY_LONG_COMMAND_INSTRUCTIONS}\n\n${seed}` : AGY_LONG_COMMAND_INSTRUCTIONS;
}
export interface ManagedAgyAccount extends AgyAccountState {
  readonly isDefault: boolean;
  readonly health: ReturnType<AgyAccountHealthStore["get"]>;
  readonly quota: AgyAccountQuota | null;
}

interface AgyModel {
  readonly modelId: string;
  readonly name: string;
  readonly contextWindow?: number;
}

interface AcpToolCall {
  readonly toolCallId?: string;
  readonly title?: string;
  readonly name?: string;
  readonly kind?: string;
  readonly status?: string;
  readonly locations?: readonly { readonly path?: string; readonly line?: number }[];
  readonly rawInput?: unknown;
  readonly rawOutput?: { readonly output?: string } | unknown;
  readonly content?: readonly AcpToolContent[];
  readonly _meta?: Readonly<Record<string, unknown>>;
}

interface AcpPromptSlot {
  readonly seq: number;
  readonly isSteer: boolean;
  readonly promise: Promise<AcpPromptResult>;
  settled: boolean;
}

/** 合并被 steer 切分的多个 `session/prompt` 回包 usage（累加所有有限非负数键）。 */
export function mergeAcpUsageRecords(
  base: Record<string, number> | null | undefined,
  incoming: Record<string, number> | null | undefined,
): Record<string, number> | null {
  const merged: Record<string, number> = {};
  let hasAny = false;
  for (const source of [base, incoming]) {
    if (!source) continue;
    for (const [key, rawValue] of Object.entries(source)) {
      if (typeof rawValue !== "number" || !Number.isFinite(rawValue) || rawValue < 0) continue;
      merged[key] = (merged[key] ?? 0) + rawValue;
      hasAny = true;
    }
  }
  return hasAny ? merged : null;
}

interface ActiveTurn {
  readonly messageId: string;
  /** 最近一次收到的 ACP 原生 step-keyed `messageId`，用于轮次级 `session/fork`。 */
  acpMessageId?: string | null;
  text: string;
  thinking: string;
  readonly toolCalls: Map<string, ToolCallRecord>;
  /** 每个工具调用的开始时刻，用于算出单个工具的真实耗时。 */
  readonly toolStartedAt: Map<string, number>;
  /** 在编辑工具 pending/首次出现时缓存的行号级 unified diff（避免落盘后失去原文件行号）；`null` 表示明确省略。 */
  editPatches?: Map<string, string | null>;
  /** 缓存工具首次出现时的原始元数据，供 `session/request_permission` 按 toolCallId 补齐省略字段。 */
  toolRawMeta?: Map<string, AcpToolCall>;
  readonly startedAt: number;
  /** 最近一次 prompt/steer 请求发出的时间戳（用于按请求开始时刻计算缓存 TTL）。 */
  lastRequestStartedAt?: number;
  usage: ThreadMessage["usage"];
  /** session/prompt 已返回但后台工具尚未结束时，先保存结果并继续等工具。 */
  promptCompleted: boolean;
  promptUsage: Record<string, number> | null;
  /** 本回合内递增的 prompt 序号；steer 会递增序号并接管回合完成归属。 */
  promptSeq?: number;
  /** 本回合挂接的所有 `session/prompt` 槽位（按 seq 顺序），用于 steer 失败时回退归属。 */
  promptSlots?: AcpPromptSlot[];
  /** 被 steer 提前让位的旧 `session/prompt` 返回的阶段性 usage 累加。 */
  steeredUsage?: Record<string, number> | null;
  /** 本回合的本地轨迹失败监视器（由最新接管的 prompt 在真正结束时检查）。 */
  turnOutcome?: ReturnType<typeof watchAgyTurnOutcome>;
  /** steer 发生在已有正文后，下一个正文分片前插入段落分隔。 */
  needsParagraphBreak?: boolean;
  /** steer 发生在已有思考后，下一个思考分片前插入分隔线。 */
  needsThinkingBreak?: boolean;
  contextUsed: number;
  contextWindow: number;
}

interface PendingPermission {
  readonly requestId: string;
  readonly options: readonly {
    readonly optionId: string;
    readonly name: string;
    readonly kind: string;
  }[];
  /** 原生提问（interaction_* / ask_question）而不是权限批准。 */
  readonly isQuestion: boolean;
  readonly resolve: (result: unknown) => void;
  readonly timer: NodeJS.Timeout;
}

interface PendingElicitation {
  readonly requestId: string;
  readonly fields: readonly PendingUiFormField[];
  readonly numericFieldIds: ReadonlySet<string>;
  readonly integerFieldIds: ReadonlySet<string>;
  readonly arrayBounds: ReadonlyMap<string, { readonly minItems?: number; readonly maxItems?: number }>;
  readonly v1Wrapped: boolean;
  readonly resolve: (result: unknown) => void;
  readonly timer: NodeJS.Timeout;
}

interface ElicitationSchemaProperty {
  readonly type?: string;
  readonly title?: string;
  readonly description?: string;
  readonly minItems?: number;
  readonly maxItems?: number;
  readonly enum?: readonly unknown[];
  readonly enumNames?: readonly unknown[];
  readonly oneOf?: readonly { readonly const?: unknown; readonly title?: unknown }[];
  readonly anyOf?: readonly { readonly const?: unknown; readonly title?: unknown }[];
  readonly default?: unknown;
  readonly items?: {
    readonly type?: string;
    readonly enum?: readonly unknown[];
    readonly enumNames?: readonly unknown[];
    readonly anyOf?: readonly { readonly const?: unknown; readonly title?: unknown }[];
    readonly oneOf?: readonly { readonly const?: unknown; readonly title?: unknown }[];
  };
}

export interface ParsedElicitationForm {
  readonly mode: string;
  readonly title: string;
  readonly message: string | null;
  readonly fields: readonly PendingUiFormField[];
  readonly missingRequiredFieldIds: readonly string[];
  readonly legacyOptions: readonly string[];
  readonly numericFieldIds: ReadonlySet<string>;
  readonly integerFieldIds: ReadonlySet<string>;
  readonly arrayBounds: ReadonlyMap<string, { readonly minItems?: number; readonly maxItems?: number }>;
}

function extractTitledOptions(
  list?: readonly { readonly const?: unknown; readonly title?: unknown }[],
): PendingUiFormOption[] {
  if (!Array.isArray(list)) return [];
  const out: PendingUiFormOption[] = [];
  for (const item of list) {
    if (!item || item.const === undefined || item.const === null) continue;
    const value = String(item.const);
    const label = typeof item.title === "string" && item.title.trim() ? item.title.trim() : value;
    out.push({ value, label });
  }
  return out;
}

function extractEnumOptions(
  values?: readonly unknown[],
  names?: readonly unknown[],
): PendingUiFormOption[] {
  if (!Array.isArray(values)) return [];
  return values
    .filter((v) => v !== undefined && v !== null)
    .map((v, idx) => {
      const value = String(v);
      const rawName = Array.isArray(names) ? names[idx] : undefined;
      const label = typeof rawName === "string" && rawName.trim() ? rawName.trim() : value;
      return { value, label };
    });
}

/**
 * 解析 ACP / MCP 标准 `elicitation/create` 的 `requestedSchema`，转成端上可渲染的结构化表单。
 * 支持单选（enum / oneOf）、多选（array + items.enum / items.anyOf）、布尔与自由文本。
 */
export function parseElicitationRequest(params: unknown): ParsedElicitationForm {
  const payload = (params && typeof params === "object" ? params : {}) as {
    mode?: unknown;
    message?: unknown;
    requestedSchema?: {
      type?: unknown;
      title?: unknown;
      description?: unknown;
      properties?: Record<string, ElicitationSchemaProperty>;
      required?: readonly unknown[];
    };
  };
  const mode = typeof payload.mode === "string" && payload.mode.trim() ? payload.mode.trim().toLowerCase() : "form";
  const schema = payload.requestedSchema;
  const props = schema?.properties && typeof schema.properties === "object" ? schema.properties : {};
  const requiredSet = new Set(
    Array.isArray(schema?.required) ? schema.required.map((r) => String(r)) : [],
  );
  const fields: PendingUiFormField[] = [];
  const numericFieldIds = new Set<string>();
  const integerFieldIds = new Set<string>();
  const arrayBounds = new Map<string, { readonly minItems?: number; readonly maxItems?: number }>();

  for (const [id, prop] of Object.entries(props)) {
    if (!prop || typeof prop !== "object") continue;
    if (id === "__proto__" || id === "constructor" || id === "prototype") continue;
    const rawTitle = typeof prop.title === "string" ? prop.title.trim() : "";
    const rawDesc = typeof prop.description === "string" ? prop.description.trim() : "";
    const label = rawTitle || rawDesc || id;
    const description = rawTitle && rawDesc && rawDesc !== rawTitle ? rawDesc : null;
    const required = requiredSet.has(id);

    if (prop.type === "array") {
      if (typeof prop.minItems === "number" || typeof prop.maxItems === "number") {
        arrayBounds.set(id, {
          ...(typeof prop.minItems === "number" ? { minItems: prop.minItems } : {}),
          ...(typeof prop.maxItems === "number" ? { maxItems: prop.maxItems } : {}),
        });
      }
      const multiOptions = [
        ...extractTitledOptions(prop.items?.anyOf ?? prop.items?.oneOf),
        ...extractEnumOptions(prop.items?.enum, prop.items?.enumNames),
      ];
      const deduped = multiOptions.filter(
        (opt, idx, arr) => arr.findIndex((o) => o.value === opt.value) === idx,
      );
      fields.push({
        id,
        label,
        description,
        kind: deduped.length > 0 ? "multi" : "text",
        required,
        options: deduped,
        defaultValue: Array.isArray(prop.default) ? prop.default.map((v) => String(v)) : null,
      });
      continue;
    }

    const singleOptions = [
      ...extractTitledOptions(prop.oneOf ?? prop.anyOf),
      ...extractEnumOptions(prop.enum, prop.enumNames),
    ];
    const dedupedSingle = singleOptions.filter(
      (opt, idx, arr) => arr.findIndex((o) => o.value === opt.value) === idx,
    );
    if (dedupedSingle.length > 0) {
      fields.push({
        id,
        label,
        description,
        kind: "single",
        required,
        options: dedupedSingle,
        defaultValue: typeof prop.default === "string" ? prop.default : null,
      });
      continue;
    }

    if (prop.type === "boolean") {
      fields.push({
        id,
        label,
        description,
        kind: "boolean",
        required,
        options: [],
        defaultValue: typeof prop.default === "boolean" ? prop.default : null,
      });
      continue;
    }

    if (prop.type === "number" || prop.type === "integer") {
      numericFieldIds.add(id);
      if (prop.type === "integer") integerFieldIds.add(id);
    }
    fields.push({
      id,
      label,
      description,
      kind: "text",
      required,
      options: [],
      defaultValue:
        prop.default !== undefined && prop.default !== null ? String(prop.default) : null,
    });
  }

  const rawMessage = typeof payload.message === "string" ? payload.message.trim() : "";
  const schemaTitle = typeof schema?.title === "string" ? schema.title.trim() : "";
  const title =
    schemaTitle ||
    (fields.length === 1 ? fields[0]!.label : "") ||
    rawMessage ||
    "Antigravity 向你提问";
  const message =
    rawMessage && rawMessage !== title
      ? rawMessage
      : fields.length === 1 && fields[0]!.description
        ? fields[0]!.description
        : null;
  const legacyOptions =
    fields.length === 1 && fields[0]!.kind === "single"
      ? fields[0]!.options.map((o) => o.label)
      : [];

  const fieldIds = new Set(fields.map((field) => field.id));
  const missingRequiredFieldIds = [...requiredSet].filter(
    (id) => id && !fieldIds.has(id) && id !== "__proto__" && id !== "constructor" && id !== "prototype",
  );
  return {
    mode,
    title,
    message,
    fields,
    legacyOptions,
    numericFieldIds,
    integerFieldIds,
    arrayBounds,
    missingRequiredFieldIds,
  };
}

const UNSAFE_OBJECT_KEYS = new Set(["__proto__", "constructor", "prototype"]);

/** 将手机端提交的表单回答映射回 ACP `elicitation/create` 要求的 `content` 对象（防原型污染、校验整数与数组上下限）。 */
export function buildElicitationAcceptContent(
  fields: readonly PendingUiFormField[],
  numericFieldIds: ReadonlySet<string>,
  rawValue?: string,
  confirmed?: boolean,
  options?: {
    readonly integerFieldIds?: ReadonlySet<string>;
    readonly arrayBounds?: ReadonlyMap<string, { readonly minItems?: number; readonly maxItems?: number }>;
  },
): Record<string, unknown> {
  const integerFieldIds = options?.integerFieldIds ?? new Set<string>();
  const arrayBounds = options?.arrayBounds ?? new Map<string, { readonly minItems?: number; readonly maxItems?: number }>();
  const resolveSingle = (field: PendingUiFormField, raw: unknown): string => {
    const str = String(raw ?? "").trim();
    const matched =
      field.options.find((o) => o.value === str) ??
      field.options.find((o) => o.label === str) ??
      field.options.find((o) => o.value.toLowerCase() === str.toLowerCase()) ??
      field.options.find((o) => o.label.toLowerCase() === str.toLowerCase());
    return matched ? matched.value : str;
  };

  let parsedObj: Record<string, unknown> | null = null;
  if (typeof rawValue === "string") {
    const trimmed = rawValue.trim();
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
      try {
        const candidate = JSON.parse(trimmed);
        if (candidate && typeof candidate === "object" && !Array.isArray(candidate)) {
          parsedObj = candidate as Record<string, unknown>;
        }
      } catch {
        // 普通文本，不按 JSON 解析
      }
    }
  }

  if (fields.length === 0) {
    if (parsedObj) {
      const safe = Object.create(null) as Record<string, unknown>;
      for (const [k, v] of Object.entries(parsedObj)) {
        if (!UNSAFE_OBJECT_KEYS.has(k)) safe[k] = v;
      }
      return { ...safe };
    }
    if (rawValue !== undefined) return { answer: rawValue };
    return {};
  }

  const content = Object.create(null) as Record<string, unknown>;
  for (const field of fields) {
    if (UNSAFE_OBJECT_KEYS.has(field.id)) continue;
    const hasExplicit = parsedObj !== null && Object.prototype.hasOwnProperty.call(parsedObj, field.id);
    const val = hasExplicit
      ? parsedObj![field.id]
      : fields.length === 1
        ? (rawValue ?? (field.kind === "boolean" && confirmed !== undefined ? confirmed : undefined))
        : undefined;

    if (val === undefined || val === null) continue;
    if (field.kind === "multi") {
      const list = Array.isArray(val) ? val : [val];
      let normalized = list
        .map((item) => resolveSingle(field, item))
        .filter((item) => item.length > 0);
      const bounds = arrayBounds.get(field.id);
      if (bounds?.maxItems !== undefined && normalized.length > bounds.maxItems) {
        normalized = normalized.slice(0, Math.max(0, bounds.maxItems));
      }
      if (bounds?.minItems !== undefined && normalized.length < bounds.minItems && field.options.length > 0) {
        for (const opt of field.options) {
          if (normalized.length >= bounds.minItems) break;
          if (!normalized.includes(opt.value)) normalized.push(opt.value);
        }
      }
      content[field.id] = normalized;
    } else if (field.kind === "single") {
      const resolved = resolveSingle(field, val);
      if (resolved.length > 0 || field.required) {
        content[field.id] = resolved;
      }
    } else if (field.kind === "boolean") {
      if (typeof val === "boolean") {
        content[field.id] = val;
      } else {
        const lower = String(val).trim().toLowerCase();
        content[field.id] = lower === "true" || lower === "1" || lower === "yes";
      }
    } else {
      const text = String(val);
      const num = Number(text);
      if (numericFieldIds.has(field.id) && text.trim().length > 0 && Number.isFinite(num)) {
        content[field.id] = integerFieldIds.has(field.id) ? Math.trunc(num) : num;
      } else if (text.length > 0 || field.required) {
        content[field.id] = text;
      }
    }
  }

  // 保留额外的非 schema 字段（例如自定义补充说明），严禁原型链危险键
  if (parsedObj) {
    for (const [k, v] of Object.entries(parsedObj)) {
      if (UNSAFE_OBJECT_KEYS.has(k)) continue;
      if (!(k in content) && v !== undefined && v !== null && v !== "") {
        content[k] = v;
      }
    }
  }
  return { ...content };
}

interface AcpMode {
  readonly id: string;
  readonly name?: string;
  readonly description?: string;
}

export function isAgySandboxAvailable(options?: {
  readonly readFileSync?: (filePath: string, encoding: BufferEncoding) => string;
}): boolean {
  const read = options?.readFileSync ?? fs.readFileSync;
  try {
    const restrict = read("/proc/sys/kernel/apparmor_restrict_unprivileged_userns", "utf8").trim();
    if (restrict === "1") return false;
  } catch {
    // 非 AppArmor 内核没有该 sysctl，继续检查通用开关
  }
  try {
    const clone = read("/proc/sys/kernel/unprivileged_userns_clone", "utf8").trim();
    if (clone === "0") return false;
  } catch {
    // 部分发行版不暴露该 sysctl，默认视为可用
  }
  return true;
}


/**
 * agy 的模式 id 是稳定英文标识，界面文案统一在这里汉化。
 * agy 自己返回的 name/description 是英文（Auto / Accept edits / ...），
 * 因此对外暴露前一律走 localizeAgyModes()；未知 id 保留 agy 原文。
 */
const AGY_MODE_LABELS: Readonly<Record<string, { readonly name: string; readonly description: string }>> =
  {
    default: { name: "监督询问", description: "执行命令与编辑文件前先询问确认" },
    "accept-edits": {
      name: "自动接受编辑",
      description: "自动批准工作区文件编辑，其它操作仍会询问",
    },
    auto_edit: {
      name: "自动接受编辑",
      description: "自动批准工作区文件编辑，其它操作仍会询问",
    },
    auto: {
      name: "自动",
      description: "自动批准编辑与安全命令（高风险或不可逆操作仍询问）",
    },
    yolo: {
      name: "全放行",
      description: "自动批准所有命令与编辑，不再弹窗询问（相当于 skip-permissions）",
    },
    fast: { name: "快速", description: "精简流程、优先速度的执行模式" },
  };

export function localizeAgyMode(mode: AcpMode): AcpMode {
  const label = AGY_MODE_LABELS[mode.id];
  return label ? { ...mode, name: label.name, description: label.description } : mode;
}

export function localizeAgyModes(modes: readonly AcpMode[]): AcpMode[] {
  return modes.filter((mode) => mode.id !== "plan").map(localizeAgyMode);
}

/**
 * 统一 Antigravity 4 档运行模式目录（监督询问 / 自动接受编辑 / 自动 / 全放行）：
 * agy 1.5.x CLI 原生不暴露 yolo，但 daemon 会以「CLI 保持 default + permission=auto」提供等价的全放行能力，
 * 因此对客户端统一补齐末尾的 `yolo`（全放行）选项，消除前端双胶囊冲突。
 */
export function buildUnifiedAgyModes(modes: readonly AcpMode[]): AcpMode[] {
  const localized = localizeAgyModes(modes);
  if (!localized.some((mode) => mode.id === "yolo")) {
    localized.push(localizeAgyMode({ id: "yolo", name: "YOLO" }));
  }
  return localized;
}

const AGY_AUTO_REVIEW_TRIGGER_LABELS: Readonly<Record<string, string>> = {
  effective_grant: "命中用户 Ask 规则或显式权限策略",
  default_grant: "命中内置安全保护（敏感路径或高影响操作）",
  cross_project_isolation: "跨项目隔离拦截（访问当前工作区外路径）",
  secure_mode: "安全模式限制，需要人工复核",
  default_fallback: "未命中自动放行条件，自动升级人工确认",
  force_ask_hook: "PreToolUse 钩子强制要求人工确认",
};

/** 将 agy 1.5.25+ `autoReview.trigger` 枚举转为简洁中文说明。 */
export function localizeAgyAutoReviewTrigger(trigger: string | null | undefined): string | null {
  const key = trigger?.trim().toLowerCase() ?? "";
  if (!key) return null;
  return AGY_AUTO_REVIEW_TRIGGER_LABELS[key] ?? `自动审查触发：${trigger!.trim()}`;
}

/**
 * 解析 agy 1.5.25+ 附加在 `session/request_permission` 或 `tool_call` 中的 `_meta.antigravity.autoReview`。
 * 兼容顶层 `params._meta` 与 `params.toolCall._meta` 两种挂载位置及驼峰/蛇形命名。
 */
export function parseAcpAutoReview(
  params?: Readonly<Record<string, unknown>> | null,
  toolCall?: AcpToolCall | null,
): PendingUiAutoReview | null {
  const candidates: Array<unknown> = [params?._meta, toolCall?._meta];
  for (const meta of candidates) {
    if (!meta || typeof meta !== "object") continue;
    const metaObj = meta as Record<string, unknown>;
    const agyMeta =
      metaObj.antigravity && typeof metaObj.antigravity === "object"
        ? (metaObj.antigravity as Record<string, unknown>)
        : null;
    if (!agyMeta) continue;
    const rawReview =
      agyMeta.autoReview && typeof agyMeta.autoReview === "object"
        ? (agyMeta.autoReview as Record<string, unknown>)
        : agyMeta.auto_review && typeof agyMeta.auto_review === "object"
          ? (agyMeta.auto_review as Record<string, unknown>)
          : null;
    if (!rawReview) continue;

    const decision = typeof rawReview.decision === "string" ? rawReview.decision.trim().toLowerCase() : "";
    const mode = typeof rawReview.mode === "string" ? rawReview.mode.trim() : "";
    const trigger = typeof rawReview.trigger === "string" && rawReview.trigger.trim() ? rawReview.trigger.trim() : null;
    if (!decision && !trigger) continue;

    const reason =
      localizeAgyAutoReviewTrigger(trigger) ??
      (decision === "escalated" ? "自动审查判定需人工确认" : null);
    return {
      decision: decision || "escalated",
      mode,
      trigger,
      reason,
    };
  }
  return null;
}

export interface AgyPermissionDecisionInput {
  readonly permission: "follow" | "auto" | "ask";
  readonly globalAutoApprove: boolean;
  readonly currentModeId: string | null;
  readonly isQuestion: boolean;
  readonly toolKind: string | null | undefined;
  readonly autoReview?: PendingUiAutoReview | null;
}

/**
 * 判断 agy 发起的 `session/request_permission` 是否应由 daemon 自动批准（参考 Kettu 原生 auto 策略）：
 * - 原生提问（`interaction_*`）绝不自动批准；
 * - 显式 `permission="auto"`（全放行）自动批准；`permission="ask"` 一律交由用户确认；
 * - 当 `permission="follow"` 且 `autoReview.decision="escalated"`（agy 1.5.25+ 在 `auto` / `accept-edits`
 *   模式下主动升级）或会话处于原生 `mode="auto"` 时，不再由 `globalAutoApprove` 或 `accept-edits` 绕过，
 *   统一交由手机端风险卡片确认并展示升级原因。
 */
export function shouldAutoApproveAgyPermission(input: AgyPermissionDecisionInput): boolean {
  if (input.isQuestion) return false;
  if (input.permission === "auto") return true;
  if (input.permission === "ask") return false;
  if (input.autoReview?.decision === "escalated") return false;
  if (input.currentModeId === "yolo") return true;
  if (input.currentModeId === "auto") return false;
  const kind = (input.toolKind ?? "").toLowerCase();
  const editOrReadSafe =
    kind.includes("edit") ||
    kind === "delete" ||
    kind === "move" ||
    kind === "read" ||
    kind === "search" ||
    kind === "think";
  if (input.currentModeId === "accept-edits" || input.currentModeId === "auto_edit") {
    return editOrReadSafe;
  }
  return input.globalAutoApprove;
}

export interface AgyPermissionRiskMeta {
  readonly riskLevel: "safe" | "caution" | "danger";
  readonly bypassedSandbox: boolean;
  readonly summary: string | null;
}

const DANGER_COMMAND_RE =
  /\b(rm\s+-[^\n]*r[^\n]*f|rm\s+-rf|git\s+push\s+[^\n]*--force|git\s+reset\s+--hard|sudo\b|mkfs\b|dd\s+if=|chmod\s+777|shutdown\b|reboot\b)/i;

export function classifyAgyPermissionRisk(
  toolCall?: AcpToolCall,
  autoReview?: PendingUiAutoReview | null,
): AgyPermissionRiskMeta {
  const raw = toolCall?.rawInput;
  const obj = raw && typeof raw === "object" ? (raw as Record<string, unknown>) : null;
  const bypassedSandbox = obj?.BypassSandbox === true || obj?.bypassSandbox === true;
  const command =
    typeof obj?.CommandLine === "string"
      ? obj.CommandLine
      : typeof obj?.command === "string"
        ? obj.command
        : null;
  const targetPath =
    typeof obj?.Path === "string"
      ? obj.Path
      : typeof obj?.TargetFile === "string"
        ? obj.TargetFile
        : typeof obj?.path === "string"
          ? obj.path
          : null;

  const titleAndKind = `${toolCall?.title ?? ""} ${toolCall?.name ?? ""} ${toolCall?.kind ?? ""}`.toLowerCase();
  let riskLevel: "safe" | "caution" | "danger" = "caution";
  if (bypassedSandbox || (command && DANGER_COMMAND_RE.test(command)) || (targetPath && /\.env(\.|$)/i.test(targetPath))) {
    riskLevel = "danger";
  } else if (/read|list|search|grep|find|view/i.test(titleAndKind) && !command) {
    riskLevel = "safe";
  }

  // agy 自动审查主动升级时，不应把已被安全策略/钩子拦截的调用降标为「安全」。
  if (riskLevel === "safe" && autoReview?.decision === "escalated") {
    riskLevel = "caution";
  }

  const summary = command
    ? `$ ${command}`
    : targetPath
      ? targetPath
      : obj
        ? JSON.stringify(obj).slice(0, 400)
        : null;

  return { riskLevel, bypassedSandbox, summary };
}

export const DEFAULT_AGY_SLASH_COMMANDS: readonly SlashCommandDescriptor[] = [
  { name: "usage", description: "查看当前会话上下文、累计 Token 与账号实时额度", source: "agy" },
  { name: "default", description: "切换到监督询问模式（执行命令与编辑前询问）", source: "agy" },
  { name: "accept-edits", description: "切换到自动接受编辑模式（免问批准工作区编辑）", source: "agy" },
  { name: "compact", description: "压缩上下文释放窗口容量", source: "agy" },
  { name: "goal", description: "长程深度执行模式，持续推进直到目标彻底达成", source: "agy" },
  { name: "schedule", description: "设置一次性定时提醒或周期性巡检任务", source: "agy" },
  { name: "browser", description: "调用浏览器检索网页或交互验证", source: "agy" },
  { name: "boost", description: "深度思考与多视角严格校验模式", source: "agy" },
  { name: "teamwork", description: "多代理自主协作推进大型项目", source: "agy" },
  { name: "grill-me", description: "通过交互式访谈敲定关键设计决策", source: "agy" },
  { name: "learn", description: "把本次经验或修正沉淀为长期规则", source: "agy" },
  { name: "swarm", description: "拉起多代理协同群组并行分工", source: "agy" },
];

const CORE_AGY_COMMAND_RANK: Readonly<Record<string, number>> = Object.fromEntries(
  DEFAULT_AGY_SLASH_COMMANDS.map((cmd, idx) => [cmd.name, idx]),
);

const CORE_AGY_LOCALIZED_DESC: Readonly<Record<string, string>> = {
  usage: "查看当前会话上下文、累计 Token 与账号实时额度",
};

export function normalizeAgyAvailableCommands(
  entries: readonly { name?: unknown; description?: unknown }[],
): SlashCommandDescriptor[] {
  const seen = new Set<string>();
  const core: Array<{ readonly rank: number; readonly item: SlashCommandDescriptor }> = [];
  const rest: SlashCommandDescriptor[] = [];

  for (const item of entries) {
    const rawName = typeof item?.name === "string" ? item.name.trim().replace(/^\/+/, "") : "";
    if (!rawName) continue;
    const key = rawName.toLowerCase();
    if (seen.has(key) || key === "plan") continue;
    seen.add(key);
    const rawDesc = typeof item?.description === "string" ? item.description.trim() : "";
    const localized =
      CORE_AGY_LOCALIZED_DESC[key] &&
      (!rawDesc || /^show session token usage/i.test(rawDesc))
        ? CORE_AGY_LOCALIZED_DESC[key]
        : rawDesc;
    const descriptor: SlashCommandDescriptor = {
      name: rawName,
      description: localized || "Antigravity 命令",
      source: "agy",
    };
    const rank = CORE_AGY_COMMAND_RANK[key];
    if (rank !== undefined) {
      core.push({ rank, item: descriptor });
    } else {
      rest.push(descriptor);
    }
  }

  // KeyCode 在 daemon 与 Android 两端统一屏蔽 agy 原生 plan 模式（用四档权限模式体系代替），
  // 避免 /plan 文本经 ACP 发给模型后口头答应规划但实际仍在 default 模式造成误导。
  for (const modeCmd of DEFAULT_AGY_SLASH_COMMANDS.slice(1, 3)) {
    if (!seen.has(modeCmd.name)) {
      core.push({ rank: CORE_AGY_COMMAND_RANK[modeCmd.name] ?? 1, item: modeCmd });
    }
  }

  core.sort((a, b) => a.rank - b.rank);
  return [...core.map((c) => c.item), ...rest];
}

export function getFallbackAgyModes(
  sandboxAvailable = isAgySandboxAvailable(),
  managedMode = false,
): readonly AcpMode[] {
  if (managedMode) {
    return buildUnifiedAgyModes([
      { id: "default", name: "Default", description: "执行命令与编辑文件前先询问确认" },
      { id: "auto_edit", name: "Auto edit", description: "自动批准工作区文件编辑" },
      { id: "yolo", name: "YOLO", description: "自动批准所有命令与编辑" },
    ]);
  }
  return buildUnifiedAgyModes([
    { id: "default", name: "Default", description: "执行命令与编辑文件前先询问确认" },
    { id: "accept-edits", name: "Accept edits", description: "自动批准工作区文件编辑" },
    ...(sandboxAvailable
      ? [
          {
            id: "auto",
            name: "Auto",
            description: "自动批准编辑与安全命令（高风险或不可逆操作仍询问）",
          },
        ]
      : []),
  ]);
}

const THINKING_ORDER: readonly ThinkingLevel[] = ["off", "minimal", "low", "medium", "high", "xhigh", "max"];
const THINKING_SUFFIX_RE = /^(.+)-(off|minimal|low|medium|high|xhigh|max)$/i;
const THINKING_NAME_SUFFIX_RE = /\s*\((?:Off|Minimal|Low|Medium|High|XHigh|Extra|Max)\)\s*$/i;

/**
 * 把 `agy models` CLI 返回的带档位后缀列表（如 gemini-4-neon-high、claude-sonnet-5-xhigh）
 * 归并成 ACP 的基础模型族 ID，并同时提取每个模型支持的思考档位；
 * gpt-oss-120b-medium 这类后缀属于模型本名的条目保持原样，不误剥。
 */
export function normalizeAgyCliModels(entries: readonly AgyModel[]): {
  readonly models: readonly AgyModel[];
  readonly thinkingLevelsByModel: ReadonlyMap<string, readonly ThinkingLevel[]>;
} {
  interface ParsedEntry {
    readonly raw: AgyModel;
    readonly baseId: string;
    readonly suffix: ThinkingLevel | null;
  }

  const parsed: ParsedEntry[] = entries.map((entry) => {
    const match = THINKING_SUFFIX_RE.exec(entry.modelId);
    if (!match) {
      return { raw: entry, baseId: entry.modelId, suffix: null };
    }
    const baseId = match[1]!;
    const suffix = match[2]!.toLowerCase() as ThinkingLevel;
    return { raw: entry, baseId, suffix };
  });


  const models: AgyModel[] = [];
  const seenIds = new Set<string>();
  const levelsByBase = new Map<string, Set<ThinkingLevel>>();

  for (const item of parsed) {
    const collapsible = item.suffix !== null && !item.baseId.startsWith("gpt-oss-");
    const effectiveId = collapsible ? item.baseId : item.raw.modelId;

    if (collapsible && item.suffix) {
      let set = levelsByBase.get(effectiveId);
      if (!set) {
        set = new Set<ThinkingLevel>();
        levelsByBase.set(effectiveId, set);
      }
      set.add(item.suffix);
    }

    if (seenIds.has(effectiveId)) continue;
    seenIds.add(effectiveId);

    const effectiveName = collapsible
      ? item.raw.name.replace(THINKING_NAME_SUFFIX_RE, "").trim() || effectiveId
      : item.raw.name;
    models.push({ modelId: effectiveId, name: effectiveName });
  }

  const thinkingLevelsByModel = new Map<string, readonly ThinkingLevel[]>();
  for (const model of models) {
    const collected = levelsByBase.get(model.modelId);
    if (!collected) {
      thinkingLevelsByModel.set(model.modelId, []);
    } else {
      thinkingLevelsByModel.set(
        model.modelId,
        THINKING_ORDER.filter((level) => collected.has(level)),
      );
    }
  }

  return { models, thinkingLevelsByModel };
}

/** `initialize` 返回的对端多模态 prompt 能力（agy 1.5.27 声明 image/audio/embeddedContext）。 */
export interface AcpPromptCapabilities {
  readonly image: boolean;
  readonly audio: boolean;
  readonly embeddedContext: boolean;
}

export const DEFAULT_ACP_PROMPT_CAPABILITIES: AcpPromptCapabilities = {
  image: true,
  audio: false,
  embeddedContext: false,
};

/** 单文件内联媒体原始字节上限（实测 agy 1.6.3 为精确 20 MiB，超出回 `-32602 media exceeds 20MB limit`）。 */
export const MAX_AGY_INLINE_MEDIA_ITEM_BYTES = 20 * 1024 * 1024;
/** 单轮 prompt 内联媒体原始字节总上限（实测 agy 1.6.3 为精确 30 MiB = 31,457,280 B，超出回 `-32602 total inline media exceeds 30MB limit`；64 MiB 是模型上下文媒体预算而非 ACP 入口限额）。 */
export const MAX_AGY_INLINE_MEDIA_TOTAL_BYTES = 30 * 1024 * 1024;
/** 零 base64 的 `resource_link`（PDF/视频 URI）单文件预算（64 MiB 为 daemon 侧保守上限；不消耗 base64 内联配额，实测 agy 1.6.3 读 70 MiB PDF 链接可正常 end_turn）。 */
export const MAX_AGY_RESOURCE_LINK_ITEM_BYTES = 64 * 1024 * 1024;
/** 零 base64 的 `resource_link`（PDF/视频 URI）单轮总预算（64 MiB，独立计算，不挤占图片/音频 base64 内联配额）。 */
export const MAX_AGY_RESOURCE_LINK_TOTAL_BYTES = 64 * 1024 * 1024;

export type { AcpPromptMediaBlock };

const MIME_ALIAS_MAP: Readonly<Record<string, string>> = {
  "image/jpg": "image/jpeg",
  "audio/mp3": "audio/mpeg",
  "audio/x-wav": "audio/wav",
  "audio/wave": "audio/wav",
  "audio/m4a": "audio/mp4",
  "audio/x-m4a": "audio/mp4",
  "audio/x-flac": "audio/flac",
  "audio/x-aac": "audio/aac",
  "video/x-m4v": "video/mp4",
};

const EXT_TO_MEDIA_MIME: Readonly<Record<string, string>> = {
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".gif": "image/gif",
  ".heic": "image/heic",
  ".heif": "image/heif",
  ".wav": "audio/wav",
  ".mp3": "audio/mpeg",
  ".m4a": "audio/mp4",
  ".aac": "audio/aac",
  ".ogg": "audio/ogg",
  ".oga": "audio/ogg",
  ".opus": "audio/opus",
  ".flac": "audio/flac",
  ".amr": "audio/amr",
  ".mp4": "video/mp4",
  ".m4v": "video/mp4",
  ".webm": "video/webm",
  ".mov": "video/quicktime",
  ".mkv": "video/x-matroska",
  ".avi": "video/x-msvideo",
  ".mpeg": "video/mpeg",
  ".mpg": "video/mpeg",
  ".ogv": "video/ogg",
  ".3gp": "video/3gpp",
  ".pdf": "application/pdf",
};

/**
 * 按 agy 版本决定 `initialize` 的 clientInfo。
 *
 * agy 1.5.1 之前只对 Zed 等白名单客户端开放非 Gemini 模型（T3 Code 同样按
 * `OPEN_MODEL_ACCESS_RELEASE = 1.5.1` 判断），此时伪装成 `zed/0.0.0` 才能看到全部模型；
 * 1.5.1 起所有客户端一视同仁，如实上报 Apsis 即可。
 */
export function buildAgyClientInfo(
  agyVersion: string | null,
  apsisVersion: string = APSIS_ACP_CLIENT_VERSION,
): { readonly name: string; readonly title?: string; readonly version: string } {
  // 参考 T3 Code：版本未知（null）或早于 1.5.1 时一律保守上报 zed，防止老二进制把模型锁死成仅 Gemini。
  if (!agyVersion || compareVersions(agyVersion, AGY_OPEN_MODEL_ACCESS_VERSION) < 0) {
    return { name: "zed", version: "0.0.0" };
  }
  return { name: "apsis", title: "Apsis", version: apsisVersion };
}

/** 从 `initialize` 响应解析 `agentCapabilities.promptCapabilities`（兼容驼峰与蛇形键）。 */
export function parseAcpPromptCapabilities(initResult: unknown): AcpPromptCapabilities {
  if (!initResult || typeof initResult !== "object") {
    return DEFAULT_ACP_PROMPT_CAPABILITIES;
  }
  const root = initResult as Record<string, unknown>;
  const agentCaps =
    (root.agentCapabilities && typeof root.agentCapabilities === "object"
      ? (root.agentCapabilities as Record<string, unknown>)
      : null) ??
    (root.agent_capabilities && typeof root.agent_capabilities === "object"
      ? (root.agent_capabilities as Record<string, unknown>)
      : null);
  if (!agentCaps) return DEFAULT_ACP_PROMPT_CAPABILITIES;

  const promptCaps =
    (agentCaps.promptCapabilities && typeof agentCaps.promptCapabilities === "object"
      ? (agentCaps.promptCapabilities as Record<string, unknown>)
      : null) ??
    (agentCaps.prompt_capabilities && typeof agentCaps.prompt_capabilities === "object"
      ? (agentCaps.prompt_capabilities as Record<string, unknown>)
      : null);
  if (!promptCaps) return DEFAULT_ACP_PROMPT_CAPABILITIES;

  return {
    // 旧版 agy 默认支持图片，仅在服务端明确返回 false 时禁用。
    image: promptCaps.image !== false,
    audio: promptCaps.audio === true,
    embeddedContext: promptCaps.embeddedContext === true || promptCaps.embedded_context === true,
  };
}

/** 归一化附件 MIME（去参数、修正非标准别名，octet-stream 时按扩展名兜底）。 */
export function resolveAgyAttachmentMimeType(att: Pick<AttachmentRef, "name" | "path" | "mimeType">): string {
  const base = (att.mimeType ?? "").split(";")[0]?.trim().toLowerCase() ?? "";
  if (base && base !== "application/octet-stream" && base !== "binary/octet-stream") {
    return MIME_ALIAS_MAP[base] ?? base;
  }
  const extFromName = path.extname(att.name || "").toLowerCase();
  const extFromPath = path.extname(att.path || "").toLowerCase();
  const inferred = EXT_TO_MEDIA_MIME[extFromName] ?? EXT_TO_MEDIA_MIME[extFromPath];
  return inferred ?? (base || "application/octet-stream");
}

/**
 * 判断当前模型是否原生接受视频块（仅 Gemini 模型支持；未传模型信息时保守放行以兼容旧调用）。
 */
export function agyModelAcceptsVideo(
  modelId?: string | null,
  modelName?: string | null,
): boolean {
  const id = modelId?.trim() ?? "";
  const name = modelName?.trim() ?? "";
  if (!id && !name) return true;
  return /^gemini-/i.test(id) || /^gemini\b/i.test(name);
}

const MAX_AGY_INLINE_TEXT_ATTACHMENT_BYTES = 1024 * 1024;
const INLINE_TEXT_MIME_TYPES = new Set([
  "application/json",
  "application/ld+json",
  "application/javascript",
  "application/typescript",
  "application/xml",
  "application/yaml",
  "application/x-yaml",
  "application/x-sh",
]);
const INLINE_TEXT_EXTENSIONS = new Set([
  ".txt", ".md", ".mdx", ".json", ".jsonl", ".yaml", ".yml", ".toml", ".xml",
  ".csv", ".tsv", ".js", ".jsx", ".mjs", ".cjs", ".ts", ".tsx", ".html", ".css",
  ".scss", ".less", ".py", ".rs", ".go", ".java", ".kt", ".swift", ".c", ".h",
  ".cc", ".cpp", ".hpp", ".cs", ".rb", ".php", ".sh", ".bash", ".zsh", ".sql",
  ".graphql", ".svelte", ".vue", ".log", ".diff", ".patch", ".ini", ".conf",
]);

function isInlineTextAttachment(mimeType: string, name: string, filePath: string): boolean {
  if (mimeType.startsWith("text/") || INLINE_TEXT_MIME_TYPES.has(mimeType)) return true;
  const ext = path.extname(name || filePath).toLowerCase();
  return ext.length > 0 && INLINE_TEXT_EXTENSIONS.has(ext);
}

function buildResumeFallbackContextSeed(
  messages: readonly ThreadMessage[],
  options?: { readonly includeTailUser?: boolean },
): string | null {
  // 仅取 user/assistant 对话；默认若末尾刚落盘的是本轮即将发出的 user 消息，则不重复塞进系统摘要
  const dialog = messages.filter((m) => m.role === "user" || m.role === "assistant");
  const prior =
    !options?.includeTailUser && dialog.length > 0 && dialog[dialog.length - 1]?.role === "user"
      ? dialog.slice(0, -1)
      : dialog;
  if (prior.length === 0) return null;
  const lines: string[] = [];
  for (const m of prior) {
    const text = (m.text ?? "").trim();
    if (!text) continue;
    const who = m.role === "user" ? "用户" : "助手";
    const body = text.length > 400 ? `${text.slice(0, 400)}…（后略）` : text;
    lines.push(`${who}：${body}`);
  }
  if (lines.length === 0) return null;
  let body = lines.join("\n\n");
  const maxChars = 6_000;
  if (body.length > maxChars) {
    body = `…（更早的内容已省略）\n\n${body.slice(-maxChars)}`;
  }
  return `下面是这段会话在重建底层运行时之前的历史摘要。请把它当作既有上下文，不要逐条复述；直接接着当前任务继续。\n\n${body}`;
}

function normalizeWorkspacePathKey(target: string): string {
  try {
    const resolved = fs.realpathSync(target);
    return process.platform === "win32" ? resolved.toLowerCase() : resolved;
  } catch {
    const fallback = path.resolve(target);
    return process.platform === "win32" ? fallback.toLowerCase() : fallback;
  }
}

function isAcpSignInRequiredError(error: unknown): boolean {
  if (error instanceof AcpJsonRpcError && error.code === -32000) return true;
  const msg = error instanceof Error ? error.message : String(error ?? "");
  if (msg.includes(ANTIGRAVITY_SIGN_IN_REQUIRED_MESSAGE)) return true;
  // 避免宽泛匹配 "unauthorized"，防止普通 MCP/工具调用 401 误把 Antigravity 标为登出。
  return /sign\s*in|unauthenticated|login required|invalid_grant|authentication required|not authenticated|re-?authenticate/i.test(
    msg,
  );
}

const UNSUPPORTED_INLINE_IMAGE_MIMES = new Set([
  "image/svg+xml",
  "image/gif",
  "image/heic",
  "image/heif",
]);
const SUPPORTED_INLINE_VIDEO_MIMES = new Set(["video/mp4", "video/webm", "video/quicktime"]);

function classifyInlineMediaKind(
  mimeType: string,
  capabilities: AcpPromptCapabilities,
  acceptsVideo: boolean,
  name: string,
  filePath: string,
): "image" | "audio" | "resource_link" | "text_resource" | null {
  // SVG / GIF / HEIC 不按光栅图片内联发送，交由路径回退让模型自行读取或提示。
  if (mimeType.startsWith("image/") && !UNSUPPORTED_INLINE_IMAGE_MIMES.has(mimeType) && capabilities.image) {
    return "image";
  }
  if (mimeType.startsWith("audio/") && capabilities.audio) return "audio";
  if (mimeType === "application/pdf" && capabilities.embeddedContext) return "resource_link";
  if (SUPPORTED_INLINE_VIDEO_MIMES.has(mimeType) && capabilities.embeddedContext && acceptsVideo) {
    return "resource_link";
  }
  if (capabilities.embeddedContext && isInlineTextAttachment(mimeType, name, filePath)) {
    return "text_resource";
  }
  return null;
}

/**
 * 将文本与附件列表构造成 `session/prompt` 所需的文本与多模态内容块。
 *
 * - 图片：`image/*` -> `{ type: "image", data, mimeType }`
 * - 音频：`audio/*`（需 `promptCapabilities.audio`）-> `{ type: "audio", data, mimeType }`
 * - PDF / 视频：`application/pdf` / `video/*`（需 `promptCapabilities.embeddedContext`，且视频仅限 Gemini）
 *   -> `{ type: "resource_link", uri, name, mimeType, size }`（避免大文件转 base64 撑爆 stdin）
 * - 文本 / 代码文件（需 `promptCapabilities.embeddedContext`，<= 1MB 且为合法 UTF-8 无 NUL）
 *   -> `{ type: "resource", resource: { uri, mimeType, text } }`
 * - 其余类型、空文件、超出单文件或总体积上限、或对端未声明能力时，自动回退为文件路径文本提示。
 */
export function buildAgyPromptPayload(input: {
  readonly text: string;
  readonly attachments: readonly AttachmentRef[];
  readonly capabilities: AcpPromptCapabilities;
  readonly modelId?: string | null;
  readonly modelName?: string | null;
  readonly maxItemBytes?: number;
  readonly maxTotalBytes?: number;
  readonly maxResourceLinkItemBytes?: number;
  readonly maxResourceLinkTotalBytes?: number;
}): { readonly text: string; readonly media: readonly AcpPromptMediaBlock[] } {
  const maxItemBytes = input.maxItemBytes ?? MAX_AGY_INLINE_MEDIA_ITEM_BYTES;
  const maxTotalBytes = input.maxTotalBytes ?? MAX_AGY_INLINE_MEDIA_TOTAL_BYTES;
  const useSeparateResourceLinkBudget =
    (input.maxItemBytes === undefined && input.maxTotalBytes === undefined) ||
    input.maxResourceLinkItemBytes !== undefined ||
    input.maxResourceLinkTotalBytes !== undefined;
  const maxResourceLinkItemBytes = input.maxResourceLinkItemBytes ?? MAX_AGY_RESOURCE_LINK_ITEM_BYTES;
  const maxResourceLinkTotalBytes = input.maxResourceLinkTotalBytes ?? MAX_AGY_RESOURCE_LINK_TOTAL_BYTES;
  const acceptsVideo = agyModelAcceptsVideo(input.modelId, input.modelName);
  const media: AcpPromptMediaBlock[] = [];
  const notes: string[] = [];
  let totalMediaBytes = 0;
  let totalResourceLinkBytes = 0;

  for (const att of input.attachments) {
    const fallbackNote = `[用户上传文件: ${att.name} | 路径: ${att.path}]`;
    const mimeType = resolveAgyAttachmentMimeType(att);
    const kind = classifyInlineMediaKind(mimeType, input.capabilities, acceptsVideo, att.name, att.path);
    if (!kind) {
      notes.push(fallbackNote);
      continue;
    }

    if (kind === "resource_link") {
      let stat: fs.Stats;
      try {
        stat = fs.statSync(att.path);
      } catch {
        notes.push(fallbackNote);
        continue;
      }
      const itemCap = useSeparateResourceLinkBudget ? maxResourceLinkItemBytes : maxItemBytes;
      const totalCap = useSeparateResourceLinkBudget ? maxResourceLinkTotalBytes : maxTotalBytes;
      const usedBytes = useSeparateResourceLinkBudget ? totalResourceLinkBytes : totalMediaBytes;
      if (
        !stat.isFile() ||
        stat.size === 0 ||
        stat.size > itemCap ||
        usedBytes + stat.size > totalCap
      ) {
        notes.push(fallbackNote);
        continue;
      }
      if (useSeparateResourceLinkBudget) totalResourceLinkBytes += stat.size;
      else totalMediaBytes += stat.size;
      media.push({
        type: "resource_link",
        uri: pathToFileURL(path.resolve(att.path)).href,
        name: att.name,
        mimeType,
        size: stat.size,
      });
      continue;
    }

    const effectiveItemLimit =
      kind === "text_resource"
        ? Math.min(maxItemBytes, MAX_AGY_INLINE_TEXT_ATTACHMENT_BYTES)
        : maxItemBytes;
    // 先 stat 校验体积上限再 readFileSync，避免超大附件把 daemon 内存撑爆（OOM）。
    let stat: fs.Stats;
    try {
      stat = fs.statSync(att.path);
    } catch {
      notes.push(fallbackNote);
      continue;
    }
    if (
      !stat.isFile() ||
      stat.size === 0 ||
      stat.size > effectiveItemLimit ||
      totalMediaBytes + stat.size > maxTotalBytes
    ) {
      notes.push(fallbackNote);
      continue;
    }

    let bytes: Buffer;
    try {
      bytes = fs.readFileSync(att.path);
    } catch {
      notes.push(fallbackNote);
      continue;
    }
    if (
      bytes.length === 0 ||
      bytes.length > effectiveItemLimit ||
      totalMediaBytes + bytes.length > maxTotalBytes
    ) {
      notes.push(fallbackNote);
      continue;
    }

    if (kind === "text_resource") {
      let decoded: string;
      try {
        decoded = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
      } catch {
        notes.push(fallbackNote);
        continue;
      }
      if (decoded.includes("\0")) {
        notes.push(fallbackNote);
        continue;
      }
      totalMediaBytes += bytes.length;
      media.push({
        type: "resource",
        resource: {
          uri: pathToFileURL(path.resolve(att.path)).href,
          mimeType: mimeType === "application/octet-stream" ? "text/plain" : mimeType,
          text: decoded,
        },
      });
      continue;
    }

    totalMediaBytes += bytes.length;
    const base64 = bytes.toString("base64");
    if (kind === "image") {
      media.push({ type: "image", data: base64, mimeType });
    } else {
      media.push({ type: "audio", data: base64, mimeType });
    }
  }

  const combinedText = [input.text.trim(), ...notes].filter(Boolean).join("\n\n");
  return { text: combinedText, media };
}

/** `session/new` / `session/resume` / `session/load` 的返回结构（agy 1.5.x）。 */
interface SessionSetupResult {
  readonly sessionId?: string;
  readonly models?: {
    readonly availableModels?: readonly AgyModel[];
    readonly currentModelId?: string;
  };
  readonly modes?: { readonly currentModeId?: string; readonly availableModes?: readonly AcpMode[] };
  readonly configOptions?: readonly AcpConfigOption[];
  readonly _meta?: {
    readonly antigravity?: {
      readonly tier?: {
        readonly name?: string;
        readonly id?: string;
      };
    };
  };
}

/** 显式 follow_up、运行中斜杠命令或旧版 agy 不支持 steering 时的待发队列。 */
interface QueuedPrompt {
  readonly text: string;
  readonly media?: readonly AcpPromptMediaBlock[];
  /** 兼容旧内部调用：等价并入 media。 */
  readonly images?: readonly { type: "image"; data: string; mimeType: string }[];
}

interface ManagedAgySession {
  readonly threadId: string;
  readonly channelId: string;
  readonly proc: AgyAcpProcess;
  /** ACP 协议层运行时（initialize / 会话恢复 / 配置项 / 收尾都在这一层）。 */
  readonly runtime?: AcpSessionRuntime;
  sessionId: string | null;
  cwd: string;
  /** 额外工作区根目录（例如 git worktree 对应的主仓根），供 Edit Diff 预读白名单复用。 */
  additionalDirectories?: readonly string[];
  /** 配置项修改代际计数器，防止并发迟到的 config_option_update 覆盖较新的 setConfigOption 结果。 */
  configGen?: number;
  accountId: string | null;
  /** 本进程使用的影子 HOME（null 表示宿主机默认 HOME），供只读轨迹核对定位 `.db`。 */
  homePath?: string | null;
  /** 托管运行时独立 `GEMINI_HOME`（非空时轨迹库位于 `<profileDir>/antigravity-acp/conversations/`）。 */
  profileDir?: string | null;
  /** 按子进程隔离的 PyInstaller 临时目录（退出后由 `managedRuntime.removeProcessTempDir` 回收）。 */
  processTempDir?: string | null;
  modelId: string | null;
  lastActivityAt: number;
  activeTurn: ActiveTurn | null;
  /** 当前在途的 `session/prompt` Promise，用于 cancel 后等待上一轮收口。 */
  inFlightPrompt?: Promise<unknown> | null;
  /** 当前进程所有未结算的 `session/prompt` Promise（含 steering 并发请求）。 */
  inFlightPrompts?: Set<Promise<unknown>>;
  /** 该进程是否支持运行中 steering；仅当对端拒绝并发 steer 且原 prompt 仍在途时降级为 false。 */
  steeringSupported?: boolean;
  /** `abortThread` 发完 `session/cancel` 后的短暂收口等待句柄。 */
  cancelWaitPromise?: Promise<void> | null;
  models: readonly AgyModel[];
  /** `initialize` 协商得到的对端多模态 prompt 能力。 */
  promptCapabilities: AcpPromptCapabilities;
  /** agy 的 `session/new` / `resume` / `set_config_option` 返回的配置项。 */
  configOptions: readonly AcpConfigOption[];
  availableModes: readonly AcpMode[];
  currentModeId: string | null;
  readonly sandboxAvailableAtStart: boolean;
  /** 权限策略：follow / auto / ask。 */
  permission: "follow" | "auto" | "ask";
  /** 回合已被外部（看门狗 / 用户中断）强行收尾，后续 promise 回包不应再改状态。 */
  settledExternally: boolean;
  streamFlushTimer: NodeJS.Timeout | null;
  streamFlushDelayMs?: number | null;
  /** 当前正在进行的 ACP 自动历史压缩缓冲（`compaction_summary_chunk`）。 */
  compactionSummaryBuffer?: string;
  /** 最近一次已播报过的 `step_type = 23` 压缩步骤索引（避免恢复会话时重复写入历史压缩行）。 */
  lastSeenCompactionStepIdx?: number;
  /** 本会话是否调用过子代理/swarm/workflow 工具（用于空闲后加速回收整棵子进程树）。 */
  hasSubagentActivity: boolean;
  /** 等待当前回合结束后发出的消息队列。 */
  readonly queue: QueuedPrompt[];
  readonly pendingPermissions: Map<string, PendingPermission>;
  readonly pendingElicitations: Map<string, PendingElicitation>;
}

/**
 * Antigravity ACP 引擎：一个会话 = 一个 `agy acp` 子进程。
 *
 * 与 pi 引擎的区别：
 * - ACP 的 `session/new` 只把 cwd 加进 workspace，真正执行命令的目录是**子进程的 cwd**，
 *   所以进程必须按会话工作目录启动。
 * - 多账号靠影子 HOME 隔离（每个账号一份 oauth token），不会互相把对方踢下线。
 */
export class AgySessionManager {
  private readonly sessions = new Map<string, ManagedAgySession>();
  private readonly ensureInFlight = new Map<string, Promise<ManagedAgySession>>();
  private readonly sessionEpochs = new Map<string, number>();
  private autoRecycledSessions = 0;
  private autoReclaimedRssBytes = 0;
  private lastAutoRecycledAt: string | null = null;
  private readonly reaper: NodeJS.Timeout;
  private readonly health: AgyAccountHealthStore;
  private readonly meta: AgyAccountMetaStore;
  private readonly quota: AgyQuotaService;
  /** 单实例 Antigravity 托管运行时服务（默认优先使用官方 `agy_acp_server.par`，支持自定义二进制）。 */
  readonly managedRuntime: AntigravityManagedRuntimeService;
  /** 单实例 Antigravity ACP 原生认证服务（支持 OAuth 远程回跳、API Key、Vertex AI、Enterprise）。 */
  readonly managedAuth: AntigravityManagedAuthService;
  private quotaRefreshTimer: NodeJS.Timeout | null = null;
  private quotaInitialTimer: NodeJS.Timeout | null = null;
  private quotaAutoRefreshStarted = false;
  private quotaAutoRefreshRunning = false;
  private modelCache: { at: number; models: readonly AgyModel[] } | null = null;
  private modelListInFlight: Promise<readonly AgyModel[]> | null = null;
  private readonly modelThinkingCache = new Map<string, readonly ThinkingLevel[]>();
  private cachedCommands: readonly SlashCommandDescriptor[] = DEFAULT_AGY_SLASH_COMMANDS;
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly bus: DaemonEventBus;
  private readonly channels?: ChannelRegistry;
  /** 反向工具通道（可选）：有它才会把 KeyCode 的 MCP server 注入 `session/new`。 */
  private readonly toolBridge?: AgyToolBridge;

  constructor(
    config: DaemonConfig,
    db: KeyCodeDatabase,
    bus: DaemonEventBus,
    channels?: ChannelRegistry,
    toolBridge?: AgyToolBridge,
  ) {
    this.config = config;
    this.db = db;
    this.bus = bus;
    this.channels = channels;
    this.toolBridge = toolBridge;
    this.health = new AgyAccountHealthStore(config.dataDir);
    this.meta = new AgyAccountMetaStore(config.dataDir);
    this.quota = new AgyQuotaService({
      dataDir: config.dataDir,
      resolveRuntime: () => this.resolveAgyRuntime(),
    });
    this.managedRuntime = new AntigravityManagedRuntimeService({
      dataDir: config.dataDir,
      // 仅在未覆盖自定义 agyBin 且无旧影子账号时自动探测宿主机 PATH 上的 agy CLI，避免干扰测试或旧多账号
      ...(config.agyBin !== "agy" ? { discoverPathCli: () => null } : {}),
      onBeforeRuntimeStop: async () => {
        this.managedAuth?.cancelAuth();
        this.modelCache = null;
        this.modelThinkingCache.clear();
        this.agyVersionCache.clear();
        await this.disposeAllSessions();
      },
    });
    // 启动时后台清理上次残留的 PyInstaller 临时解压目录，避免磁盘堆积
    this.managedRuntime.retireRuntimeTempDir();
    this.managedAuth = new AntigravityManagedAuthService({
      runtimeService: this.managedRuntime,
      cwd: config.dataDir,
      onBeforeAuthOrLogout: async () => {
        await this.disposeAllSessions();
      },
      onAuthenticated: () => {
        this.modelCache = null;
      },
      onSignedOut: () => {
        this.modelCache = null;
      },
    });
    this.reaper = setInterval(() => this.reapIdle(), 60_000);
    this.reaper.unref();
  }

  /** 回收当前所有活跃与正在拉起的 Antigravity 会话进程（等待优雅关闭完成后再释放锁）。 */
  async disposeAllSessions(): Promise<void> {
    const threadIds = new Set<string>([
      ...this.sessions.keys(),
      ...this.ensureInFlight.keys(),
    ]);
    const closing: Promise<void>[] = [];
    let statusChanged = false;
    for (const threadId of threadIds) {
      this.bumpEpoch(threadId);
      const managed = this.sessions.get(threadId);
      if (!managed) continue;
      // 外部停服（运行时升级 / 切账号）：daemon 不会像重启那样再跑 resetStaleRunningThreads()。
      // 先落盘当前回合已流出的半截内容并清空 activeTurn / liveStream，再回收进程，
      // 最后把仍处于 running/waiting/isCompacting 的线程标为 interrupted（与 abortThread 的 status 语义一致，不触发完成/失败推送）。
      if (managed.activeTurn) {
        this.finishTurn(managed, null, null);
      }
      closing.push(this.killSessionResources(managed));
      const summary = this.db.getThreadSummary(threadId);
      if (
        summary &&
        (summary.status === "running" || summary.status === "waiting" || summary.isCompacting)
      ) {
        this.db.updateThread(threadId, {
          status: "interrupted",
          isCompacting: false,
          lastError: null,
        });
        statusChanged = true;
      }
    }
    if (statusChanged) {
      this.broadcastShellSnapshot();
    }
    if (closing.length > 0) {
      await Promise.allSettled(closing);
    }
  }

  private isAccountBlocked(accountId: string): boolean {
    if (this.health.get(accountId).status === "disabled") return true;
    return isQuotaBlockedError(this.quota.getCached(accountId)?.error);
  }

  private syncHealthFromQuotas(quotas: readonly AgyAccountQuota[]): void {
    for (const q of quotas) {
      if (q.error && isQuotaBlockedError(q.error)) {
        this.health.mark(q.accountId, "disabled", q.error);
      }
    }
  }

  private resolveDefaultAccountId(enabledAccounts: readonly AgyAccountState[]): string | null {
    if (enabledAccounts.length === 0) return null;
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    const explicit =
      agyChannel?.config.defaultAccountId?.trim() ||
      this.config.agyDefaultAccount?.trim() ||
      null;
    if (explicit && enabledAccounts.some((account) => account.id === explicit)) {
      return explicit;
    }
    const healthyOk = enabledAccounts.find(
      (account) => this.health.get(account.id).status === "ok" && !this.isAccountBlocked(account.id),
    );
    if (healthyOk) return healthyOk.id;
    const nonBlocked = enabledAccounts.find((account) => !this.isAccountBlocked(account.id));
    if (nonBlocked) return nonBlocked.id;
    return enabledAccounts[0]?.id ?? null;
  }

  private enrichAccount(
    account: AgyAccountState,
    defaultAccountId: string | null,
  ): ManagedAgyAccount {
    return {
      ...account,
      isDefault: account.enabled && account.id === defaultAccountId,
      health: this.health.get(account.id),
      quota: this.quota.getCached(account.id),
    };
  }

  listAccountInventory(): {
    readonly enabled: readonly ManagedAgyAccount[];
    readonly disabled: readonly ManagedAgyAccount[];
    readonly defaultAccountId: string | null;
  } {
    const states = listAgyAccountStates({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
    });
    const defaultAccountId = this.resolveDefaultAccountId(states.enabled);
    return {
      enabled: states.enabled.map((account) => this.enrichAccount(account, defaultAccountId)),
      disabled: states.disabled.map((account) => this.enrichAccount(account, null)),
      defaultAccountId,
    };
  }

  /**
   * 单实例托管 profile 首次上线时采纳旧影子账号的 OAuth token 与历史会话（幂等：profile 已有凭据/已迁移则空跑）。
   * 必须在任何 agy 子进程启动前调用 —— profile 未登录时 agy 会静默登录失败，所有 `session/*` 请求回
   * `-32000 Authentication required`，表现为「账号好好的但反重力用不了」。
   */
  migrateLegacyAccountState(): LegacyAgyMigrationResult {
    return runLegacyAgyMigration({
      profileDir: this.managedRuntime.profileDir,
      acpDir: this.managedRuntime.acpDir,
      tokenPaths: this.managedRuntime.tokenPaths,
      authMethod: this.managedRuntime.getConfig().authMethod,
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      preferredAccountId: this.getDefaultAccountId(),
      log: (message) => console.warn(`[AgyLegacyMigration] ${message}`),
    });
  }

  listAccounts(): readonly ManagedAgyAccount[] {
    return this.listAccountInventory().enabled;
  }

  listDisabledAccounts(): readonly ManagedAgyAccount[] {
    return this.listAccountInventory().disabled;
  }

  getDefaultAccountId(): string | null {
    return this.listAccountInventory().defaultAccountId;
  }

  private assertAccountNotBusy(accountId: string): void {
    for (const session of this.sessions.values()) {
      if (session.accountId === accountId && session.activeTurn) {
        throw new AgyAccountError("CONFLICT", "该账号有正在运行的会话，请先中断后再操作");
      }
    }
  }

  private disposeSessionsForAccount(accountId: string): void {
    for (const [threadId, session] of [...this.sessions.entries()]) {
      if (session.accountId === accountId) {
        this.disposeSession(threadId);
      }
    }
  }

  private syncDefaultAccountAfterRemoval(removedAccountId: string): void {
    if (!this.channels) return;
    const remaining = listAgyAccounts(this.config.agyAccountsDir);
    const fallbackId = remaining[0]?.id;
    for (const channel of this.channels.listChannels()) {
      if (channel.driver !== "agy") continue;
      if (channel.config.defaultAccountId !== removedAccountId) continue;
      this.channels.updateChannel(channel.id, {
        config: {
          ...channel.config,
          defaultAccountId: fallbackId,
        },
      });
    }
  }

  setAccountEnabled(id: string, enabled: boolean): ManagedAgyAccount {
    const normalizedId = id.trim();
    if (!isValidAgyAccountId(normalizedId)) {
      throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${id}`);
    }
    if (!enabled) {
      this.assertAccountNotBusy(normalizedId);
      this.disposeSessionsForAccount(normalizedId);
    }
    const updated = setAgyAccountEnabled({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
      id: normalizedId,
      enabled,
    });
    if (!enabled) {
      this.syncDefaultAccountAfterRemoval(normalizedId);
    }
    this.modelCache = null;
    const defaultAccountId = this.getDefaultAccountId();
    return this.enrichAccount(updated, defaultAccountId);
  }

  setDefaultAccount(id: string): ManagedAgyAccount {
    const normalizedId = id.trim();
    if (!isValidAgyAccountId(normalizedId)) {
      throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${id}`);
    }
    const active = findAgyAccount(this.config.agyAccountsDir, normalizedId);
    if (!active) {
      const disabled = findAgyAccount(this.config.agyDisabledAccountsDir, normalizedId);
      if (disabled) {
        throw new AgyAccountError("CONFLICT", "已停用的账号无法设为默认，请先启用");
      }
      throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${normalizedId}`);
    }
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    if (agyChannel && this.channels) {
      this.channels.updateChannel(agyChannel.id, {
        config: {
          ...agyChannel.config,
          defaultAccountId: normalizedId,
        },
      });
    }
    this.modelCache = null;
    const found = this.listAccounts().find((account) => account.id === normalizedId);
    if (!found) {
      throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${normalizedId}`);
    }
    return found;
  }

  updateAccountLabel(id: string, label: string | null): ManagedAgyAccount {
    const updated = updateAgyAccountLabel({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
      id,
      label,
    });
    const defaultAccountId = this.getDefaultAccountId();
    return this.enrichAccount(updated, defaultAccountId);
  }

  deleteAccount(id: string): ManagedAgyAccount {
    const normalizedId = id.trim();
    if (!isValidAgyAccountId(normalizedId)) {
      throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${id}`);
    }
    this.assertAccountNotBusy(normalizedId);
    this.disposeSessionsForAccount(normalizedId);
    const previousHealth = this.health.get(normalizedId);
    const previousQuota = this.quota.getCached(normalizedId);
    const removed = deleteAgyAccount({
      accountsDir: this.config.agyAccountsDir,
      disabledAccountsDir: this.config.agyDisabledAccountsDir,
      metaStore: this.meta,
      id: normalizedId,
    });
    this.health.delete(normalizedId);
    this.quota.deleteCached(normalizedId);
    this.syncDefaultAccountAfterRemoval(normalizedId);
    this.modelCache = null;
    return {
      ...removed,
      isDefault: false,
      health: previousHealth,
      quota: previousQuota,
    };
  }

  invalidateModelCache(): void {
    this.modelCache = null;
  }

  private resolveAgyRuntime(): AgyRuntimeSpec {
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    if (agyChannel && this.channels) {
      const runtime = this.channels.resolveRuntime(agyChannel);
      return { binPath: runtime.binPath, env: runtime.env };
    }
    return { binPath: this.config.agyBin, env: {} };
  }

  getCachedQuotas(): readonly AgyAccountQuota[] {
    const accounts = listAgyAccounts(this.config.agyAccountsDir);
    const out: AgyAccountQuota[] = [];
    for (const account of accounts) {
      const cached = this.quota.getCached(account.id);
      if (cached) out.push(cached);
    }
    return out;
  }

  setHubQuotaProvider(provider: HubQuotaProvider | null): void {
    this.quota.setHubQuotaProvider(provider);
  }

  async queryAccountQuota(accountId: string, force = false): Promise<AgyAccountQuota | null> {
    const account = findAgyAccount(this.config.agyAccountsDir, accountId);
    if (!account) return null;
    const result = await this.quota.queryAccount(account, force);
    this.syncHealthFromQuotas([result]);
    return result;
  }

  async queryAllQuotas(force = false): Promise<readonly AgyAccountQuota[]> {
    const accounts = listAgyAccounts(this.config.agyAccountsDir);
    const results = await this.quota.queryAll(accounts, force);
    this.syncHealthFromQuotas(results);
    return results;
  }

  async refreshHubMatchedQuotasIfStale(maxAgeMs = 10_000): Promise<readonly AgyAccountQuota[]> {
    const accounts = listAgyAccounts(this.config.agyAccountsDir);
    const updated = await this.quota.refreshHubMatchedAccountsIfStale(accounts, maxAgeMs);
    if (updated.length > 0) {
      this.syncHealthFromQuotas(updated);
    }
    return updated;
  }

  getQuotaRefreshIntervalMinutes(): number {
    return this.quota.getRefreshIntervalMinutes();
  }

  setQuotaRefreshIntervalMinutes(minutes: number): number {
    const normalized = this.quota.setRefreshIntervalMinutes(minutes);
    if (this.quotaAutoRefreshStarted) {
      this.rescheduleQuotaAutoRefresh(normalized > 0);
    }
    return normalized;
  }

  startQuotaAutoRefresh(): void {
    this.quotaAutoRefreshStarted = true;
    this.rescheduleQuotaAutoRefresh(true);
  }

  stopQuotaAutoRefresh(): void {
    this.quotaAutoRefreshStarted = false;
    if (this.quotaInitialTimer) {
      clearTimeout(this.quotaInitialTimer);
      this.quotaInitialTimer = null;
    }
    if (this.quotaRefreshTimer) {
      clearInterval(this.quotaRefreshTimer);
      this.quotaRefreshTimer = null;
    }
  }

  private rescheduleQuotaAutoRefresh(checkSoon: boolean): void {
    if (this.quotaInitialTimer) {
      clearTimeout(this.quotaInitialTimer);
      this.quotaInitialTimer = null;
    }
    if (this.quotaRefreshTimer) {
      clearInterval(this.quotaRefreshTimer);
      this.quotaRefreshTimer = null;
    }
    const intervalMinutes = this.quota.getRefreshIntervalMinutes();
    if (intervalMinutes <= 0) return;

    const intervalMs = intervalMinutes * 60_000;
    if (checkSoon) {
      this.quotaInitialTimer = setTimeout(() => {
        this.quotaInitialTimer = null;
        void this.runAutoQuotaRefresh();
      }, 15_000);
      this.quotaInitialTimer.unref();
    }
    this.quotaRefreshTimer = setInterval(() => {
      void this.runAutoQuotaRefresh();
    }, intervalMs);
    this.quotaRefreshTimer.unref();
  }

  private async runAutoQuotaRefresh(): Promise<void> {
    if (this.quotaAutoRefreshRunning) return;
    if (this.quota.getRefreshIntervalMinutes() <= 0) return;
    const eligible = this.listAccounts().filter((acc) => !this.isAccountBlocked(acc.id));
    if (eligible.length === 0) return;

    this.quotaAutoRefreshRunning = true;
    try {
      const prevChecked = new Map(eligible.map((acc) => [acc.id, acc.quota?.checkedAt ?? ""]));
      const updated = await this.quota.queryAll(eligible, false);
      this.syncHealthFromQuotas(updated);
      const changed = updated.some((q) => (prevChecked.get(q.accountId) ?? "") !== q.checkedAt);
      if (changed) {
        const inventory = this.listAccountInventory();
        const toJson = (account: ManagedAgyAccount) => ({
          id: account.id,
          email: account.email,
          tokenUpdatedAt: account.tokenUpdatedAt,
          enabled: account.enabled,
          isDefault: account.isDefault ?? false,
          label: account.label ?? null,
          disabledAt: account.disabledAt ?? null,
          healthStatus: account.health?.status ?? "unknown",
          healthError: account.health?.error ?? null,
          healthCheckedAt: account.health?.checkedAt ?? null,
          quota: account.quota ?? null,
        });
        this.bus.broadcastAll({
          type: "agy.accounts.updated",
          payload: {
            accounts: inventory.enabled.map(toJson),
            disabledAccounts: inventory.disabled.map(toJson),
            defaultAccountId: inventory.defaultAccountId,
            quotaRefreshIntervalMinutes: this.quota.getRefreshIntervalMinutes(),
          },
        });
      }
    } catch (err) {
      console.warn("[AgyQuota] 自动刷新额度失败:", err instanceof Error ? err.message : String(err));
    } finally {
      this.quotaAutoRefreshRunning = false;
    }
  }

  isAvailable(): boolean {
    if (this.managedRuntime.resolveInstallation() !== null && this.managedRuntime.hasSavedCredentials()) {
      return true;
    }
    return this.listAccounts().length > 0 || Boolean(this.config.agyDefaultAccount);
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    const turn = this.sessions.get(threadId)?.activeTurn;
    if (!turn) return null;
    return {
      activeMessageId: turn.messageId,
      text: turn.text,
      thinking: turn.thinking,
      toolCalls: [...turn.toolCalls.values()],
    };
  }

  /**
   * agy 1.5.x 把推理档位单独暴露成 `thought_level` 配置项（low/medium/high）；
   * 更老的版本把它编码在模型 id 后缀里，那时这里就没有档位可选。
   */
  private extractThinkingLevels(configOptions: readonly AcpConfigOption[]): readonly ThinkingLevel[] {
    const option = configOptions.find(
      (candidate) => candidate.category === "thought_level" || candidate.id === "thought_level",
    );
    const values = flattenAcpConfigOptionChoices(option).map((entry) => entry.value);
    return values.filter((value): value is ThinkingLevel => VALID_THINKING_LEVELS.has(value));
  }

  private inferThinkingLevelsForModel(modelId: string | null | undefined): readonly ThinkingLevel[] {
    const normalized = modelId?.trim().toLowerCase() ?? "";
    if (!normalized) {
      return ["low", "medium", "high", "xhigh"];
    }
    if (
      normalized.startsWith("gpt-oss-") ||
      normalized.includes("orchestrator") ||
      /^claude-.*-4(?:-|$)/.test(normalized)
    ) {
      return [];
    }
    if (
      normalized.startsWith("gemini-4-neon") ||
      normalized.startsWith("gemini-helium") ||
      normalized.startsWith("gemini-4-hydrogen") ||
      normalized.startsWith("claude-sonnet-5") ||
      normalized.startsWith("claude-opus-5")
    ) {
      return ["low", "medium", "high", "xhigh"];
    }
    return ["low", "medium", "high"];
  }

  private cacheModelThinkingLevels(
    modelId: string | null | undefined,
    configOptions: readonly AcpConfigOption[],
  ): void {
    const normalized = modelId?.trim();
    if (!normalized || configOptions.length === 0) return;
    this.modelThinkingCache.set(normalized, this.extractThinkingLevels(configOptions));
  }

  private extractCurrentThinkingLevel(
    configOptions: readonly AcpConfigOption[],
  ): ThinkingLevel | null {
    const value = configOptions.find(
      (option) => option.category === "thought_level" || option.id === "thought_level",
    )?.currentValue;
    return value && VALID_THINKING_LEVELS.has(value) ? (value as ThinkingLevel) : null;
  }

  getAvailableThinkingLevels(threadId?: string): readonly ThinkingLevel[] {
    if (threadId) {
      const session = this.sessions.get(threadId);
      if (session && session.configOptions.length > 0) {
        return this.extractThinkingLevels(session.configOptions);
      }
      const modelId = this.db.getThreadSummary(threadId)?.modelId;
      if (modelId) {
        const cached = this.modelThinkingCache.get(modelId);
        if (cached) return cached;
        for (const candidate of this.sessions.values()) {
          if (candidate.modelId === modelId && candidate.configOptions.length > 0) {
            return this.extractThinkingLevels(candidate.configOptions);
          }
        }
        return this.inferThinkingLevelsForModel(modelId);
      }
      for (const candidate of this.sessions.values()) {
        if (candidate.configOptions.length > 0) {
          const levels = this.extractThinkingLevels(candidate.configOptions);
          if (levels.length > 0) return levels;
        }
      }
      return this.inferThinkingLevelsForModel(null);
    }
    for (const session of this.sessions.values()) {
      const levels = this.extractThinkingLevels(session.configOptions);
      if (levels.length > 0) return levels;
    }
    return [];
  }

  getModes(threadId?: string): readonly AcpMode[] {
    const sandboxNow = isAgySandboxAvailable();
    if (threadId) {
      const session = this.sessions.get(threadId);
      if (
        session &&
        session.availableModes.length > 0 &&
        (session.activeTurn !== null || session.sandboxAvailableAtStart === sandboxNow)
      ) {
        return buildUnifiedAgyModes(session.availableModes);
      }
    }
    const managedInstall = this.managedRuntime.resolveInstallation();
    const isManagedPar = managedInstall !== null && managedInstall.harnessPath !== null;
    return getFallbackAgyModes(sandboxNow, isManagedPar);
  }


  /** 获取 agy 原生斜杠命令与 Skill 目录（ACP available_commands_update 实时更新，未推送前用内置默认表）。 */
  getCachedCommands(): readonly SlashCommandDescriptor[] {
    return this.cachedCommands;
  }

  /**
   * 应用内登录复用的 agy 运行时：与拉起会话时同一套二进制与额外 env。
   */
  resolveRuntimeSpec(): AgyRuntimeSpec {
    return this.resolveAgyRuntime();
  }

  /** 新建一个空的账号影子 HOME；登录成功后它才会出现在账号列表里。 */
  createAccountHome(): { readonly id: string; readonly homePath: string } {
    return createAgyAccountHome(this.config.agyAccountsDir);
  }

  /** 线程被删除时撤销它的工具桥 token，避免 token 表随线程无限增长。 */
  revokeToolBridgeToken(threadId: string): boolean {
    return this.toolBridge?.revokeThread(threadId) ?? false;
  }


  /**
   * 用 ACP 原生 `session/fork` 分叉一个 agy 会话。
   * 需要源线程当前有活着的 agy 进程（runtime 挂在 managed 上）；没有时返回 null，
   * 由调用方回落到「新建会话 + 克隆历史 + 预算化 contextSeed」。
   */
  async forkNativeSession(
    sourceThreadId: string,
    targetCwd: string,
    forkMessageId?: string | null,
  ): Promise<{ readonly sessionId: string; readonly sourceSessionId: string } | null> {
    const managed = this.sessions.get(sourceThreadId);
    const sourceSessionId = managed?.sessionId;
    if (!managed?.runtime || !sourceSessionId) return null;
    try {
      const sourceSummary = this.db.getThreadSummary(sourceThreadId);
      const additionalDirectories = this.resolveAdditionalDirectories(
        { projectId: sourceSummary?.projectId ?? null },
        targetCwd,
      );
      const cleanForkMessageId = forkMessageId?.trim() || null;
      const opened = await managed.runtime.forkSession<AgyModel>({
        sessionId: sourceSessionId,
        cwd: targetCwd,
        // 关键：绝不能带源线程的 mcpServers。工具桥的 bearer token 绑定 threadId，
        // 若 fork 会话沿用源 token，agent 回调 keycode_* 工具时会以源线程身份写数据。
        // 新线程稍后 session/resume 时会注入属于自己的 spec。
        mcpServers: [],
        additionalDirectories,
        ...(cleanForkMessageId ? { forkMessageId: cleanForkMessageId } : {}),
      });
      console.log(
        `[AgySessionManager] 原生分叉 thread=${sourceThreadId} ${sourceSessionId} -> ${opened.sessionId}${cleanForkMessageId ? ` (messageId=${cleanForkMessageId})` : ""}`,
      );
      return { sessionId: opened.sessionId, sourceSessionId };
    } catch (err) {
      const detail = err instanceof Error ? err.message : String(err);
      console.warn(`[AgySessionManager] session/fork 失败，回落应用侧分叉: ${detail}`);
      return null;
    }
  }

  /** 用 ACP `session/list` 取 agy 侧已存储的会话；无活动进程时返回 null。 */
  async listNativeSessions(): Promise<readonly {
    readonly sessionId: string;
    readonly cwd?: string;
    readonly title?: string;
    readonly updatedAt?: string;
  }[] | null> {
    for (const managed of this.sessions.values()) {
      if (!managed.runtime) continue;
      try {
        const result = await managed.runtime.listSessions();
        return result.sessions ?? [];
      } catch (err) {
        const detail = err instanceof Error ? err.message : String(err);
        console.warn(`[AgySessionManager] session/list 失败: ${detail}`);
        return null;
      }
    }
    return null;
  }
  /**
   * 组装 `session/new` / `session/resume` 的 mcpServers：
   * 把 KeyCode 自己的 MCP server 注入给 agy，agent 才能回调 App（对应 T3 的 `t3-code`）。
   */
  private async buildAgyMcpServers(threadId: string, profileDir?: string | null): Promise<Record<string, unknown>[]> {
    if (!this.toolBridge) return [];
    // 桥的端口是 listen(0) 分配的，第一次需要等它就绪；之后幂等返回。
    await this.toolBridge.start();
    const spec = this.toolBridge.serverSpecFor(threadId);
    if (!spec) return [];
    // 对齐上游 #51858：若 profile 的 mcp_config.json 已配置同名 MCP Server，不再重复通过 session/new 注入
    const specName = typeof spec.name === "string" ? spec.name.trim() : "";
    if (specName && profileDir) {
      const mcpConfigPath = path.join(profileDir, "config", "mcp_config.json");
      try {
        if (fs.existsSync(mcpConfigPath)) {
          const parsed = JSON.parse(fs.readFileSync(mcpConfigPath, "utf8")) as { mcpServers?: Record<string, unknown> };
          if (parsed?.mcpServers && Object.prototype.hasOwnProperty.call(parsed.mcpServers, specName)) {
            return [];
          }
        }
      } catch {
        /* ignore malformed mcp_config.json */
      }
    }
    return [spec];
  }

  /**
   * ACP 的 `additionalDirectories`：把工程根目录一并授权给会话。
   * worktree 场景下 cwd 指向 worktree，主仓根目录不声明就不可见。
   * 对齐上游 #37997：不再把 `uploadsDir` 塞进 `additionalDirectories`，防止扰乱 agy 的工作区 cwd 边界判定。
   */
  private resolveAdditionalDirectories(
    summary: { readonly projectId: string | null },
    cwd: string,
  ): string[] {
    const roots = new Set<string>();
    if (summary.projectId) {
      const project = this.db.getProject(summary.projectId);
      if (project?.rootPath) roots.add(project.rootPath);
    }
    const resolvedCwd = path.resolve(cwd);
    return [...roots]
      .map((root) => path.resolve(root))
      .filter((root) => root !== resolvedCwd && fs.existsSync(root));
  }

  /** 对外暴露：按账号 ID 或会话解析对应的影子 HOME 路径（用于能力中心存储统计与原生 compact）。 */
  resolveHomePathForAccount(accountId: string | null): string {
    return this.resolveSubagentHomePath(accountId);
  }

  /** 解析子代理所属影子 HOME（兼容停用账号目录与默认账号回退）。 */
  private resolveSubagentHomePath(accountId: string | null): string {
    if (accountId) {
      const active = findAgyAccount(this.config.agyAccountsDir, accountId);
      if (active) return active.homePath;
      const disabled = findAgyAccount(this.config.agyDisabledAccountsDir, accountId);
      if (disabled) return disabled.homePath;
    }
    const inventory = this.listAccountInventory();
    const fallback =
      inventory.enabled.find((item) => item.id === inventory.defaultAccountId) ??
      inventory.enabled[0];
    return fallback?.homePath ?? os.homedir();
  }

  /** 解析子代理与遥测可能使用的托管 profileDir（会话优先，其次检查当前托管/隔离运行时是否激活）。 */
  private resolveProfileDirForThread(session?: ManagedAgySession): string | null {
    if (session?.profileDir) return session.profileDir;
    const managedInstall = this.managedRuntime.resolveInstallation();
    return managedInstall !== null ? this.managedRuntime.profileDir : null;
  }

  /** 列出当前会话下全部 agy 子代理（含嵌套子孙与 swarm/workflow worker 的实时运行态）。 */
  listSubagents(threadId: string): {
    readonly threadId: string;
    readonly parentId: string | null;
    readonly subagents: readonly AgySubagentSummary[];
  } {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new AgySubagentError("NOT_FOUND", `会话不存在: ${threadId}`);
    const session = this.sessions.get(threadId);
    const parentId = session?.sessionId ?? summary.agySessionId ?? null;
    if (!parentId) return { threadId, parentId: null, subagents: [] };
    const accountId = session?.accountId ?? summary.agyAccount ?? null;
    const homePath = this.resolveSubagentHomePath(accountId);
    const profileDir = this.resolveProfileDirForThread(session);
    return {
      threadId,
      parentId,
      subagents: listAgySubagents({ homePath, parentId, profileDir }),
    };
  }

  /** 读取子代理的完整原生对话；纯只读，找不到记录属于正常状态。 */
  readSubagentTranscript(threadId: string, childId: string, full = false): AgySubagentTranscript {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new AgySubagentError("NOT_FOUND", `会话不存在: ${threadId}`);
    const session = this.sessions.get(threadId);
    const parentId = session?.sessionId ?? summary.agySessionId ?? null;
    if (!parentId) throw new AgySubagentError("NOT_FOUND", "当前会话还没有 Antigravity 会话 ID");
    const accountId = session?.accountId ?? summary.agyAccount ?? null;
    const homePath = this.resolveSubagentHomePath(accountId);
    const profileDir = this.resolveProfileDirForThread(session);
    return readAgySubagentTranscript({ homePath, parentId, childId, profileDir, full });
  }

  /** 安全读取子代理在 brain 目录内生成的图片资源，供手机端内嵌缩略图预览。 */
  readSubagentAsset(threadId: string, childId: string, assetPath: string) {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new AgySubagentError("NOT_FOUND", `会话不存在: ${threadId}`);
    const session = this.sessions.get(threadId);
    const parentId = session?.sessionId ?? summary.agySessionId ?? null;
    if (!parentId) throw new AgySubagentError("NOT_FOUND", "当前会话还没有 Antigravity 会话 ID");
    const accountId = session?.accountId ?? summary.agyAccount ?? null;
    const homePath = this.resolveSubagentHomePath(accountId);
    const profileDir = this.resolveProfileDirForThread(session);
    return readAgySubagentAsset({ homePath, parentId, childId, assetPath, profileDir });
  }
  private pickAccountForModelListing(
    inventory: ReturnType<AgySessionManager["listAccountInventory"]>,
  ): ManagedAgyAccount | null | undefined {
    if (inventory.enabled.length === 0) return undefined;
    const candidates = inventory.enabled.filter((item) => !this.isAccountBlocked(item.id));
    if (candidates.length === 0) return null;
    const preferredDefault = candidates.find((item) => item.id === inventory.defaultAccountId);
    if (preferredDefault) return preferredDefault;
    return candidates.find((item) => item.health.status === "ok") ?? candidates[0];
  }

  /** 模型目录：优先用会话里 ACP 返回的，托管版走短生命周期 ACP 探针，本机 CLI 走 `agy models`（10 分钟缓存 + singleflight 去重）。 */
  async listModels(force = false): Promise<readonly AgyModel[]> {
    const cached = this.modelCache;
    if (!force && cached && Date.now() - cached.at < 10 * 60_000) return cached.models;
    const live = this.getCachedModels();
    if (live.length > 0 && !force) return live;

    if (this.modelListInFlight) {
      return this.modelListInFlight;
    }

    const managedInstall = this.managedRuntime.resolveInstallation();
    const useManagedAcpProbe = managedInstall !== null && this.managedRuntime.hasSavedCredentials();
    const pending = (useManagedAcpProbe ? this.probeManagedModels() : this.fetchModelsFromCli()).finally(() => {
      if (this.modelListInFlight === pending) {
        this.modelListInFlight = null;
      }
    });
    this.modelListInFlight = pending;
    return pending;
  }

  /** 托管版 `agy_acp_server.par` 短生命周期 ACP 模型目录探针（拉起 → authenticate → session/new → session/close + 清理临时文件）。 */
  private async probeManagedModels(): Promise<readonly AgyModel[]> {
    if (!this.managedRuntime.hasSavedCredentials()) {
      return this.modelCache?.models ?? this.getCachedModels();
    }
    let spec: ReturnType<AntigravityManagedRuntimeService["prepareSpawnSpec"]>;
    try {
      spec = this.managedRuntime.prepareSpawnSpec(this.config.dataDir);
    } catch {
      return this.modelCache?.models ?? this.getCachedModels();
    }
    const probeCwd = fs.mkdtempSync(path.join(this.managedRuntime.tempDir, "probe-cwd-"));
    const proc = new AgyAcpProcess({
      bin: spec.bin,
      cwd: probeCwd,
      args: spec.args,
      rawEnv: spec.env,
    });
    const runtime = new AcpSessionRuntime(proc, {
      clientInfo: buildAgyClientInfo(spec.version),
      clientCapabilities: {
        fs: { readTextFile: false, writeTextFile: false },
        terminal: false,
      },
    });
    let probeSessionId: string | null = null;
    try {
      await runtime.initialize();
      // 1.5.x CLI + oauth-personal 通过 `--login` 落盘文件 token，session/new 直接读取；其它模式先发 authenticate（并兼容 1.5.29+ oauth-business 回退）
      if (!spec.isCli || spec.authMethod !== "oauth-personal") {
        await runtime.authenticate(
          resolveEffectiveAgyAuthMethod(spec.authMethod, runtime.initializeResult),
          30_000,
        );
      }
      const opened = await runtime.createSession<AgyModel>({
        cwd: probeCwd,
        mcpServers: [],
      });
      probeSessionId = opened.sessionId;
      const result = opened.result;
      const configOptions = result.configOptions ?? [];
      const modelOption = configOptions.find((option) => option.id === "model" || option.category === "model");
      const choices = flattenAcpConfigOptionChoices(modelOption);
      const rawModels: readonly AgyModel[] =
        choices.length > 0
          ? choices.map((entry) => ({
              modelId: entry.value,
              name: entry.name ?? entry.value,
            }))
          : (result.models?.availableModels ?? []);
      const currentModel = modelOption?.currentValue ?? result.models?.currentModelId ?? null;
      if (currentModel && configOptions.length > 0) {
        this.cacheModelThinkingLevels(currentModel, configOptions);
      }
      // 对齐 T3 Code：在一次性探针会话里按真实 modelOption.id 遍历其余模型，捕获每个模型准确的 thought_level 档位。
      const modelConfigId = modelOption?.id ?? "model";
      if (choices.length > 1) {
        const probeTargets = choices
          .map((entry) => entry.value)
          .filter((id) => id && id !== currentModel)
          .slice(0, 24);
        let switchedAny = false;
        for (const targetModelId of probeTargets) {
          try {
            const updatedOptions = await runtime.setConfigOption(opened.sessionId, modelConfigId, targetModelId, 4_000);
            switchedAny = true;
            if (updatedOptions && updatedOptions.length > 0) {
              this.cacheModelThinkingLevels(targetModelId, updatedOptions);
            }
          } catch {
            // 若对端不支持或响应超时，立即中止后续探测避免拖慢模型目录刷新
            break;
          }
        }
        if (switchedAny && currentModel) {
          await runtime.setConfigOption(opened.sessionId, modelConfigId, currentModel, 4_000).catch(() => {});
        }
      }
      await runtime.close(opened.sessionId);
      if (rawModels.length > 0) {
        const enriched = rawModels.map((m) => ({
          ...m,
          contextWindow:
            m.contextWindow && m.contextWindow > 0
              ? m.contextWindow
              : resolveEffectiveContextWindow({ engine: "agy", modelId: m.modelId }).contextWindow,
        }));
        this.modelCache = { at: Date.now(), models: enriched };
        return enriched;
      }
      return this.modelCache?.models ?? this.getCachedModels();
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err ?? "");
      if (isAcpSignInRequiredError(err)) {
        this.managedAuth.markAuthRequired(msg);
      }
      return this.modelCache?.models ?? this.getCachedModels();
    } finally {
      proc.kill();
      this.managedRuntime.removeDisposableSessionFiles(probeSessionId, probeCwd);
      this.managedRuntime.removeProcessTempDir(probeCwd);
      this.managedRuntime.removeProcessTempDir(spec.processTempDir);
    }
  }

  private async fetchModelsFromCli(): Promise<readonly AgyModel[]> {
    const inventory = this.listAccountInventory();
    const account = this.pickAccountForModelListing(inventory);
    if (account === null) {
      return this.modelCache?.models ?? this.getCachedModels();
    }
    const agyChannel = this.channels?.resolveChannel(null, "agy");
    const runtime =
      agyChannel && this.channels
        ? this.channels.resolveRuntime(agyChannel)
        : { binPath: this.config.agyBin, extraArgs: [], env: {} };
    const { execFile } = await import("node:child_process");
    const models = await new Promise<readonly AgyModel[] | null>((resolve) => {
      if (account) {
        logShadowHomePluginSync(
          account.homePath,
          prepareShadowHome(account.homePath, { extraEnv: runtime.env }),
          "agy models",
        );
      }
      const env = account
        ? buildShadowEnv(account.homePath, { extraEnv: runtime.env })
        : { ...process.env, ...runtime.env };
      const prepared = prepareCommandForSpawn(runtime.binPath, ["models"], { env });
      execFile(
        prepared.command,
        prepared.args,
        {
          env,
          timeout: 60_000,
          windowsHide: prepared.windowsHide,
          ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
        },
        (err, stdout, stderr) => {
          const outText = String(stdout ?? "");
          const errText = String(stderr ?? "");
          if (err) {
            const detail = (errText || outText || err.message || "").trim();
            if (account && isAccountDisabledError(detail)) {
              this.health.mark(account.id, "disabled", detail.slice(0, 300));
            }
            return resolve(null);
          }
          const rawParsed = outText
            .split("\n")
            .map((line) => {
              const lastSegment = line.includes("\r") ? (line.split("\r").pop() ?? "") : line;
              return lastSegment.trim();
            })
            .filter((line) => /\t|\s{2,}/.test(line))
            .map((line) => {
              const parts = line.split(/\t+|\s{2,}/);
              const modelId = (parts[0] ?? "").trim();
              const name = (parts[1] ?? parts[0] ?? "").trim();
              return { modelId, name };
            })
            .filter((model) => model.modelId.length > 0 && !model.modelId.startsWith("Error:"));
          if (rawParsed.length === 0 && account && isAccountDisabledError(`${outText}\n${errText}`)) {
            const detail = (errText || outText).trim().slice(0, 300);
            this.health.mark(account.id, "disabled", detail);
            return resolve(null);
          }
          const normalized = normalizeAgyCliModels(rawParsed);
          for (const [modelId, levels] of normalized.thinkingLevelsByModel) {
            this.modelThinkingCache.set(modelId, levels);
          }
          resolve(normalized.models);
        },
      );
    });
    const withWindow = (list: readonly AgyModel[]): readonly AgyModel[] =>
      list.map((m) => ({
        ...m,
        contextWindow:
          m.contextWindow && m.contextWindow > 0
            ? m.contextWindow
            : resolveEffectiveContextWindow({ engine: "agy", modelId: m.modelId }).contextWindow,
      }));
    if (models && models.length > 0) {
      const enriched = withWindow(models);
      this.modelCache = { at: Date.now(), models: enriched };
      return enriched;
    }
    return this.modelCache?.models ?? this.getCachedModels();
  }

  getCachedModels(): readonly AgyModel[] {
    const enrich = (list: readonly AgyModel[]): readonly AgyModel[] =>
      list.map((m) => ({
        ...m,
        contextWindow:
          m.contextWindow && m.contextWindow > 0
            ? m.contextWindow
            : resolveEffectiveContextWindow({ engine: "agy", modelId: m.modelId }).contextWindow,
      }));
    for (const session of this.sessions.values()) {
      const modelOption = session.configOptions.find(
        (option) => option.id === "model" || option.category === "model",
      );
      const choices = flattenAcpConfigOptionChoices(modelOption);
      if (choices.length > 0) {
        return enrich(
          choices.map((entry) => ({
            modelId: entry.value,
            name: entry.name ?? entry.value,
          })),
        );
      }
    }
    for (const session of this.sessions.values()) {
      if (session.models.length > 0) return enrich(session.models);
    }
    return [];
  }

  /** 读取当前已发现的 Antigravity 模型列表（实时会话优先，回退 10 分钟内缓存），不触发新的探针进程。 */
  getKnownModels(): readonly AgyModel[] {
    const live = this.getCachedModels();
    if (live.length > 0) return live;
    return this.modelCache?.models ?? [];
  }

  /** 启动一次性隔离 ACP 会话执行轻量标题总结，禁止工具与权限交互并在完成后清理临时会话。 */
  async runOneShotPrompt(input: {
    readonly modelId?: string | null;
    readonly channelId?: string | null;
    readonly systemPrompt?: string | null;
    readonly userPrompt: string;
    readonly timeoutMs?: number;
  }): Promise<string> {
    const managedInstallation = this.managedRuntime.resolveInstallation();
    const useManagedRuntime = managedInstallation !== null;
    if (useManagedRuntime && !this.managedRuntime.hasSavedCredentials()) {
      throw new Error("Antigravity 尚未登录认证");
    }

    let managedSpec: ReturnType<AntigravityManagedRuntimeService["prepareSpawnSpec"]> | null = null;
    let probeCwd = "";
    let binPath = this.config.agyBin;
    let accountHomePath: string | null = null;
    let extraArgs: readonly string[] = [];
    let env: Record<string, string> = {};
    let agyVersion: string | null = null;

    if (useManagedRuntime) {
      const channel = this.channels?.resolveChannel(input.channelId ?? null, "agy");
      const channelRuntime = channel && this.channels ? this.channels.resolveRuntime(channel) : null;
      probeCwd = fs.mkdtempSync(path.join(this.managedRuntime.tempDir, "title-cwd-"));
      managedSpec = this.managedRuntime.prepareSpawnSpec(
        probeCwd,
        channelRuntime?.env,
        { extraArgs: channelRuntime?.extraArgs },
      );
      binPath = managedSpec.bin;
      agyVersion =
        managedSpec.version ??
        (managedSpec.isCli
          ? await this.resolveAgyVersion(managedSpec.bin, managedSpec.env)
          : null);
    } else {
      const channel = this.channels?.resolveChannel(input.channelId ?? null, "agy");
      const runtime =
        channel && this.channels
          ? this.channels.resolveRuntime(channel)
          : { binPath: this.config.agyBin, extraArgs: [] as string[], env: {} as Record<string, string> };
      const accountId =
        channel?.config.defaultAccountId?.trim() ||
        this.config.agyDefaultAccount?.trim() ||
        this.getDefaultAccountId() ||
        null;
      const account = accountId ? findAgyAccount(this.config.agyAccountsDir, accountId) : null;
      if (accountId && !account) {
        throw new Error(`Antigravity 账号不存在或已停用: ${accountId}`);
      }
      accountHomePath = account?.homePath ?? null;
      binPath = runtime.binPath;
      extraArgs = runtime.extraArgs;
      env = { ...runtime.env };
      probeCwd = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-agy-title-"));
      const versionEnv = accountHomePath
        ? buildShadowEnv(accountHomePath, { extraEnv: env })
        : { ...process.env, ...env };
      agyVersion = await this.resolveAgyVersion(binPath, versionEnv);
    }

    let activeSessionId: string | null = null;
    let collectedText = "";

    const proc = managedSpec
      ? new AgyAcpProcess({
          bin: managedSpec.bin,
          cwd: probeCwd,
          args: managedSpec.args,
          rawEnv: managedSpec.env,
          onNotification: (method, params) => {
            if (method !== "session/update" || isReplaySessionUpdate(params)) return;
            const sid = readSessionUpdateSessionId(params);
            if (sid && activeSessionId && sid !== activeSessionId) return;
            const update = (params as { update?: Record<string, unknown> })?.update;
            if (update?.sessionUpdate === "agent_message_chunk") {
              collectedText += chunkText(update.content);
            }
          },
          onRequest: async (method) => {
            if (method === "session/request_permission") {
              return { outcome: { outcome: "cancelled" } };
            }
            throw new AcpJsonRpcError(-32601, `Unsupported one-shot client method: ${method}`);
          },
        })
      : new AgyAcpProcess({
          bin: binPath,
          cwd: probeCwd,
          home: accountHomePath,
          extraArgs,
          env,
          onNotification: (method, params) => {
            if (method !== "session/update" || isReplaySessionUpdate(params)) return;
            const sid = readSessionUpdateSessionId(params);
            if (sid && activeSessionId && sid !== activeSessionId) return;
            const update = (params as { update?: Record<string, unknown> })?.update;
            if (update?.sessionUpdate === "agent_message_chunk") {
              collectedText += chunkText(update.content);
            }
          },
          onRequest: async (method) => {
            if (method === "session/request_permission") {
              return { outcome: { outcome: "cancelled" } };
            }
            throw new AcpJsonRpcError(-32601, `Unsupported one-shot client method: ${method}`);
          },
        });

    const acpRuntime = new AcpSessionRuntime(proc, {
      clientInfo: buildAgyClientInfo(agyVersion),
      clientCapabilities: {
        fs: { readTextFile: false, writeTextFile: false },
        terminal: false,
      },
      sessionMeta: ({ initResult }) =>
        buildAntigravitySessionMeta({
          version: initResult?.agentInfo?.version ?? agyVersion,
          ...(input.systemPrompt?.trim()
            ? { systemPromptAppend: input.systemPrompt.trim() }
            : {}),
        }),
    });

    try {
      await acpRuntime.initialize();
      if (managedSpec && (!managedSpec.isCli || managedSpec.authMethod !== "oauth-personal")) {
        await acpRuntime.authenticate(
          resolveEffectiveAgyAuthMethod(managedSpec.authMethod, acpRuntime.initializeResult),
          20_000,
        );
      }
      const opened = await acpRuntime.createSession<AgyModel>({
        cwd: probeCwd,
        mcpServers: [],
      });
      activeSessionId = opened.sessionId;
      let currentConfigOptions = opened.result.configOptions ?? [];

      const modelOption = currentConfigOptions.find(
        (option) => option.id === "model" || option.category === "model",
      );
      const currentModelId =
        modelOption?.currentValue ?? opened.result.models?.currentModelId ?? null;
      const requestedModelId = input.modelId?.trim();
      if (requestedModelId && requestedModelId !== currentModelId) {
        const updated = await acpRuntime.setConfigOption(
          opened.sessionId,
          modelOption?.id ?? "model",
          requestedModelId,
          8_000,
        );
        if (updated && updated.length > 0) {
          currentConfigOptions = updated;
        }
      }

      const thoughtOption = currentConfigOptions.find(
        (option) => option.category === "thought_level" || option.id === "thought_level",
      );
      if (thoughtOption) {
        const thoughtValues = flattenAcpConfigOptionChoices(thoughtOption).map((c) => c.value);
        const preferredLow = ["off", "minimal", "low"].find((v) => thoughtValues.includes(v));
        if (preferredLow && thoughtOption.currentValue !== preferredLow) {
          await acpRuntime
            .setConfigOption(opened.sessionId, thoughtOption.id, preferredLow, 4_000)
            .catch(() => {});
        }
      }

      await acpRuntime.prompt({
        sessionId: opened.sessionId,
        text: input.userPrompt,
        timeoutMs: input.timeoutMs ?? 25_000,
      });
      return collectedText.trim();
    } catch (err) {
      if (isAcpSignInRequiredError(err)) {
        this.managedAuth.markAuthRequired(err instanceof Error ? err.message : String(err ?? ""));
      }
      throw err;
    } finally {
      if (activeSessionId) {
        await acpRuntime.close(activeSessionId).catch(() => {});
      }
      proc.kill();
      if (managedSpec) {
        this.managedRuntime.removeDisposableSessionFiles(activeSessionId, probeCwd);
        this.managedRuntime.removeProcessTempDir(probeCwd);
        this.managedRuntime.removeProcessTempDir(managedSpec.processTempDir);
      } else if (probeCwd) {
        try {
          fs.rmSync(probeCwd, { recursive: true, force: true });
        } catch {
          // ignore cleanup failure
        }
      }
    }
  }

  async ensureSession(threadId: string): Promise<ManagedAgySession> {
    const inFlight = this.ensureInFlight.get(threadId);
    if (inFlight) return inFlight;

    const promise = this.createOrReuseSession(threadId).finally(() => {
      if (this.ensureInFlight.get(threadId) === promise) {
        this.ensureInFlight.delete(threadId);
      }
    });
    this.ensureInFlight.set(threadId, promise);
    return promise;
  }

  private bumpEpoch(threadId: string): number {
    const next = (this.sessionEpochs.get(threadId) ?? 0) + 1;
    this.sessionEpochs.set(threadId, next);
    this.ensureInFlight.delete(threadId);
    return next;
  }

  private killSessionResources(managed: ManagedAgySession): Promise<void> {
    managed.settledExternally = true;
    this.clearStreamFlushTimer(managed);
    this.clearPendingPermissions(managed);
    managed.queue.length = 0;
    const hadActiveTurn = managed.activeTurn !== null;
    managed.activeTurn = null;
    // 先礼后兵：给 agy 一次 `session/close` 让它把会话落盘，再杀进程释放资源。
    const closing = this.closeSessionThenKill(managed);
    const current = this.sessions.get(managed.threadId);
    const ownsThread = current === managed || current === undefined;
    if (current === managed) {
      this.sessions.delete(managed.threadId);
    }
    if (!ownsThread) return closing;
    this.db.clearPendingRequestsForThread(managed.threadId);
    if (hadActiveTurn) {
      this.bus.broadcastThread(managed.threadId, {
        type: "stream.delta",
        payload: { threadId: managed.threadId, liveStream: null },
      });
    }
    this.bus.broadcastThread(managed.threadId, {
      type: "ui.request",
      payload: { threadId: managed.threadId, request: null },
    });
    return closing;
  }

  /**
   * agy 没有优雅退出通道，直接 kill 会让服务端会话停在未落盘状态。
   * 先发 `session/close`（等不到回包就按超时放手），再回收进程组。
   */
  private closeSessionThenKill(managed: ManagedAgySession): Promise<void> {
    const proc = managed.proc;
    const killNow = (): void => {
      try {
        proc.kill();
      } catch {
        /* already gone */
      }
      this.managedRuntime.removeProcessTempDir(managed.processTempDir);
    };
    const sessionId = managed.sessionId;
    // 测试里的假进程没有 request，真实 AgyAcpProcess 才有；两者都必须能安全收尾。
    if (!sessionId || proc.isClosed || typeof proc.request !== "function") {
      killNow();
      return Promise.resolve();
    }
    const closing = managed.runtime
      ? managed.runtime.close(sessionId)
      : proc
          .request("session/close", { sessionId }, SESSION_CLOSE_TIMEOUT_MS)
          .then(() => true)
          .catch((err: unknown) => {
            // 老版本 agy 不认 session/close 属正常回落，只有其它失败值得留痕。
            const detail = err instanceof Error ? err.message : String(err);
            if (!/method not found|-32601/i.test(detail)) {
              console.warn(`[AgySessionManager] session/close 失败 thread=${managed.threadId}: ${detail}`);
            }
            return false;
          });
    return closing.finally(killNow).then(() => undefined);
  }

  /** agy 版本只影响 `initialize` 的 clientInfo，按二进制路径缓存一次即可。 */
  private readonly agyVersionCache = new Map<string, string>();

  private async resolveAgyVersion(binPath: string, env: NodeJS.ProcessEnv): Promise<string | null> {
    const cached = this.agyVersionCache.get(binPath);
    if (cached) return cached;
    const { execFile } = await import("node:child_process");
    const prepared = prepareCommandForSpawn(binPath, ["--version"], { env });
    const version = await new Promise<string | null>((resolve) => {
      execFile(
        prepared.command,
        prepared.args,
        {
          env,
          timeout: AGY_VERSION_PROBE_TIMEOUT_MS,
          maxBuffer: 64 * 1024,
          windowsHide: prepared.windowsHide,
          ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
        },
        (err, stdout, stderr) => {
          if (err) {
            resolve(null);
            return;
          }
          const text = `${stdout ?? ""} ${stderr ?? ""}`;
          resolve(/(\d+\.\d+\.\d+)/.exec(text)?.[1] ?? null);
        },
      );
    });
    // 探测失败不缓存，下次拉起会话再试；成功则整个进程生命周期复用。
    if (version) this.agyVersionCache.set(binPath, version);
    return version;
  }

  private async createOrReuseSession(threadId: string): Promise<ManagedAgySession> {
    const epoch = this.sessionEpochs.get(threadId) ?? 0;
    const assertCurrentEpoch = (): void => {
      if ((this.sessionEpochs.get(threadId) ?? 0) !== epoch) {
        throw new Error("会话在建立过程中被重置，请重试");
      }
    };

    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");

    const channel = this.channels?.resolveChannel(summary.channelId, "agy");
    const channelId = channel?.id ?? summary.channelId ?? "agy";

    const cwd =
      summary.worktreePath && fs.existsSync(summary.worktreePath)
        ? summary.worktreePath
        : summary.cwd;
    // worktree 场景下 cwd 是 worktree 路径，主仓根目录要显式声明成额外工作区根。
    const additionalDirectories = this.resolveAdditionalDirectories(summary, cwd);
    const existing = this.sessions.get(threadId);
    const managedInstallation = this.managedRuntime.resolveInstallation();
    const useManagedRuntime = managedInstallation !== null;
    const sandboxNow = isAgySandboxAvailable();
    if (
      existing &&
      !existing.proc.isClosed &&
      existing.channelId === channelId &&
      existing.cwd === cwd &&
      (useManagedRuntime || !summary.agyAccount || existing.accountId === summary.agyAccount) &&
      (existing.activeTurn !== null || existing.sandboxAvailableAtStart === sandboxNow)
    ) {
      existing.lastActivityAt = Date.now();
      return existing;
    }
    if (existing) {
      await this.killSessionResources(existing);
    }

    const channelRuntime = channel && this.channels ? this.channels.resolveRuntime(channel) : null;
    const managedSpec = useManagedRuntime
      ? this.managedRuntime.prepareSpawnSpec(
          cwd,
          buildArtifactProcessEnv(this.config, threadId, cwd, channelRuntime?.env ?? {}),
          {
            processPerSession: this.config.agyProcessPerSession,
            extraArgs: channelRuntime?.extraArgs,
          },
        )
      : null;

    let accountId: string | null = null;
    let account: ReturnType<typeof findAgyAccount> = null;
    let runtime = { binPath: this.config.agyBin, extraArgs: [] as string[], env: {} as Record<string, string> };

    if (!useManagedRuntime) {
      accountId =
        summary.agyAccount?.trim() ||
        channel?.config.defaultAccountId?.trim() ||
        this.config.agyDefaultAccount?.trim() ||
        this.getDefaultAccountId() ||
        null;
      account = accountId ? findAgyAccount(this.config.agyAccountsDir, accountId) : null;
      if (accountId && !account) {
        const disabled = findAgyAccount(this.config.agyDisabledAccountsDir, accountId);
        if (disabled) {
          throw new Error(`Antigravity 账号已停用: ${disabled.email}，请先在渠道设置中启用或切换账号`);
        }
        throw new Error(`Antigravity 账号不存在: ${accountId}`);
      }
      if (channel && this.channels) {
        const resolved = this.channels.resolveRuntime(channel);
        runtime = {
          binPath: resolved.binPath,
          extraArgs: [...resolved.extraArgs],
          env: { ...resolved.env },
        };
      }
    }

    const legacyProcEnv = managedSpec
      ? null
      : buildArtifactProcessEnv(this.config, threadId, cwd, runtime.env);
    const procEnv: NodeJS.ProcessEnv = managedSpec ? managedSpec.env : legacyProcEnv!;
    // 先探测版本号再起子进程，避免 await 期间子进程提前退出时回调读到未初始化的 managed。
    const agyVersion = managedSpec
      ? managedSpec.version ?? (managedSpec.isCli ? await this.resolveAgyVersion(managedSpec.bin, procEnv) : null)
      : await this.resolveAgyVersion(runtime.binPath, procEnv);
    assertCurrentEpoch();

    // 回调只会在子进程启动之后的事件循环里触发，此时 managed 已同步赋值。
    let managed!: ManagedAgySession;
    const proc = managedSpec
      ? new AgyAcpProcess({
          bin: managedSpec.bin,
          cwd,
          args: managedSpec.args,
          rawEnv: managedSpec.env,
          onNotification: (method, params) => {
            if (managed) this.onNotification(managed, method, params);
          },
          onRequest: (method, params) =>
            managed ? this.onAgentRequest(managed, method, params) : Promise.resolve({}),
          onExit: (reason) => {
            if (managed) this.onProcessExit(managed, reason);
          },
        })
      : new AgyAcpProcess({
          bin: runtime.binPath,
          cwd,
          home: account?.homePath ?? null,
          extraArgs: [
            ...runtime.extraArgs,
            // 可选：会话级 worker 隔离，单个会话崩掉不连坐其它会话。
            ...(this.config.agyProcessPerSession ? ["--process-per-session"] : []),
          ],
          env: legacyProcEnv ?? undefined,
          onNotification: (method, params) => {
            if (managed) this.onNotification(managed, method, params);
          },
          onRequest: (method, params) =>
            managed ? this.onAgentRequest(managed, method, params) : Promise.resolve({}),
          onExit: (reason) => {
            if (managed) this.onProcessExit(managed, reason);
          },
        });
    // 协议细节交给 AcpSessionRuntime（对齐 T3 的分层：runtime 只认协议，provider 差异在 profile 里）。
    const acpRuntime = new AcpSessionRuntime(proc, {
      clientInfo: buildAgyClientInfo(agyVersion),
      clientCapabilities: {
        fs: { readTextFile: false, writeTextFile: false },
        terminal: false,
        elicitation: { form: {} },
      },
      sessionMeta: ({ contextSeed, initResult, mcpServers }) => {
        const effectiveVersion = initResult?.agentInfo?.version ?? agyVersion;
        const eagerMcpServers = (mcpServers ?? [])
          .map((server) => (typeof server.name === "string" ? server.name.trim() : ""))
          .filter((name) => name === "apsis" || name === "keycode");
        return buildAntigravitySessionMeta({
          version: effectiveVersion,
          systemPromptAppend: buildAgySystemPromptAppend(contextSeed),
          eagerMcpServers,
        });
      },
      promptTimeoutMs: PROMPT_TIMEOUT_MS,
      onWarn: (message) => console.warn(`[AgySessionManager] ${message}`),
    });

    managed = {
      threadId,
      channelId,
      proc,
      runtime: acpRuntime,
      sessionId: null,
      cwd,
      additionalDirectories,
      configGen: 0,
      accountId,
      homePath: managedSpec ? null : (account?.homePath ?? null),
      profileDir: managedSpec ? managedSpec.profileDir : null,
      processTempDir: managedSpec ? managedSpec.processTempDir : null,
      modelId: null,
      lastActivityAt: Date.now(),
      activeTurn: null,
      inFlightPrompt: null,
      inFlightPrompts: new Set(),
      steeringSupported: true,
      cancelWaitPromise: null,
      models: [],
      promptCapabilities: DEFAULT_ACP_PROMPT_CAPABILITIES,
      configOptions: [],
      availableModes: [],
      currentModeId: null,
      sandboxAvailableAtStart: isAgySandboxAvailable(),
      permission: summary.agyPermission,
      settledExternally: false,
      streamFlushTimer: null,
      hasSubagentActivity: false,
      queue: [],
      pendingPermissions: new Map(),
      pendingElicitations: new Map(),
    };
    this.sessions.set(threadId, managed);

    try {
      await acpRuntime.initialize();
      assertCurrentEpoch();
      // 托管版/隔离 profile 启动：非 CLI 或非 oauth-personal（API Key / Vertex / Enterprise）需先发 ACP `authenticate`；
      // 1.5.x CLI + oauth-personal 通过 `--login` 落盘独立 token 文件，`session/new` 直接读取并在失效时返回 -32000。
      if (managedSpec && (!managedSpec.isCli || managedSpec.authMethod !== "oauth-personal")) {
        try {
          await acpRuntime.authenticate(
            resolveEffectiveAgyAuthMethod(managedSpec.authMethod, acpRuntime.initializeResult),
            30_000,
          );
        } catch (authErr) {
          const authMsg = authErr instanceof Error ? authErr.message : String(authErr ?? "");
          if (isAcpSignInRequiredError(authErr)) {
            this.managedAuth.markAuthRequired(authMsg);
          }
          throw authErr;
        }
        assertCurrentEpoch();
      }
      managed.promptCapabilities = acpRuntime.capabilities;

      // 恢复优先（resume → load 回落）；若旧 agySessionId 无法恢复（如本机 CLI ↔ 托管运行时切换或轨迹过期），
      // 自动把历史对话浓缩为兜底 contextSeed 注入新建会话，防止老会话突然失忆。
      const mcpServers = await this.buildAgyMcpServers(threadId, managed.profileDir);
      const savedContextSeed = this.db.getContextSeed(threadId);
      let opened: Awaited<ReturnType<AcpSessionRuntime["openSession"]>> & {
        readonly result: SessionSetupResult;
      };
      if (summary.agySessionId) {
        const recordedWorkspaces = await readAgySessionWorkspacePaths(
          managed.profileDir,
          summary.agySessionId,
          managed.homePath,
        );
        assertCurrentEpoch();
        const cwdKey = normalizeWorkspacePathKey(cwd);
        const belongsToOtherWorkspace =
          recordedWorkspaces !== null &&
          recordedWorkspaces.length > 0 &&
          !recordedWorkspaces.some((ws) => normalizeWorkspacePathKey(ws) === cwdKey);
        if (belongsToOtherWorkspace) {
          // 对齐上游 #58438：session/resume 会忽略传入 cwd，若线程已迁往 worktree 等新目录则直接携带上下文新建会话
          console.warn(
            `[AgySessionManager] 原生会话归属其他工作区（目标=${cwd}），跳过 resume 并重建会话 thread=${threadId}`,
          );
          const fallbackSeed = savedContextSeed ?? buildResumeFallbackContextSeed(this.db.listMessages(threadId));
          opened = await acpRuntime.createSession<AgyModel>({
            cwd,
            mcpServers,
            additionalDirectories,
            contextSeed: fallbackSeed,
          });
        } else {
          try {
            opened = await acpRuntime.resumeSession<AgyModel>({
              sessionId: summary.agySessionId,
              cwd,
              mcpServers,
              additionalDirectories,
            });
          } catch (resumeErr) {
            if (isAcpSignInRequiredError(resumeErr)) {
              throw resumeErr;
            }
            console.warn(
              `[AgySessionManager] 恢复会话失败，回落新建并携带历史摘要 thread=${threadId}: ${
                resumeErr instanceof Error ? resumeErr.message : String(resumeErr)
              }`,
            );
            const fallbackSeed = savedContextSeed ?? buildResumeFallbackContextSeed(this.db.listMessages(threadId));
            opened = await acpRuntime.createSession<AgyModel>({
              cwd,
              mcpServers,
              additionalDirectories,
              contextSeed: fallbackSeed,
            });
          }
        }
      } else {
        opened = await acpRuntime.createSession<AgyModel>({
          cwd,
          mcpServers,
          additionalDirectories,
          contextSeed: savedContextSeed,
        });
      }
      assertCurrentEpoch();
      managed.sessionId = opened.sessionId;
      this.applySessionSetup(managed, opened.result);
      if (opened.method === "session/new") {
        if (savedContextSeed) this.db.clearContextSeed(threadId);
        this.db.updateThread(threadId, { agySessionId: opened.sessionId });
      }

      // 一行会话摘要：排查「额外工作区根 / 工具桥 / 进程隔离」是否真的生效时看这里。
      console.log(
        `[AgySessionManager] 会话就绪 thread=${threadId} cwd=${cwd} 额外根=${additionalDirectories.length} mcp=${mcpServers.length} 进程隔离=${this.config.agyProcessPerSession ? "on" : "off"} agy=${acpRuntime.negotiation?.agentVersion ?? "?"} 能力=${[...(acpRuntime.negotiation?.session ?? [])].sort().join(",") || "未协商"}`,
      );
      // 恢复会话后把保存的模型/档位/模式重新应用一遍（冷恢复会回到默认值）。
      await this.applySavedSelections(managed, summary);
      assertCurrentEpoch();
      // 启动新会话后立即执行一次空闲 LRU 上限检查，避免多会话切换堆积常驻 agy acp 进程。
      this.enforceIdleSessionCap(threadId);
      return managed;
    } catch (error) {
      const msg = error instanceof Error ? error.message : String(error ?? "");
      if (managedSpec && isAcpSignInRequiredError(error)) {
        this.managedAuth.markAuthRequired(msg);
      }
      if (isAccountDisabledError(msg)) {
        this.health.mark(managed.accountId, "disabled", msg.slice(0, 300));
      }
      this.killSessionResources(managed);
      throw error;
    }
  }

  /** 把会话建立/恢复的结果写回内存状态，并落库当前模型。 */
  private applySessionSetup(managed: ManagedAgySession, result: SessionSetupResult): void {
    const setupModelChoices = flattenAcpConfigOptionChoices(
      (result.configOptions ?? managed.configOptions).find(
        (option) => option.id === "model" || option.category === "model",
      ),
    );
    managed.models =
      setupModelChoices.length > 0
        ? setupModelChoices.map((entry) => ({ modelId: entry.value, name: entry.name ?? entry.value }))
        : (result.models?.availableModels ?? managed.models);
    managed.configOptions = result.configOptions ?? managed.configOptions;
    const modeOption = managed.configOptions.find(
      (option) => option.category === "mode" || option.id === "mode",
    );
    const modeChoicesFromConfig = flattenAcpConfigOptionChoices(modeOption);
    managed.availableModes =
      result.modes?.availableModes && result.modes.availableModes.length > 0
        ? result.modes.availableModes
        : modeChoicesFromConfig.length > 0
          ? modeChoicesFromConfig.map((choice) => ({
              id: choice.value,
              name: choice.name ?? choice.value,
              ...(choice.description ? { description: choice.description } : {}),
            }))
          : managed.availableModes;
    managed.currentModeId =
      result.modes?.currentModeId ?? modeOption?.currentValue ?? managed.currentModeId;

    // configOptions 里的 model 列表是 agy 当前的权威目录（family id，如 gemini-3.8-flash），
    // 兼容扁平与分组选项结构。
    const modelOption = managed.configOptions.find(
      (option) => option.id === "model" || option.category === "model",
    );
    const modelChoices = flattenAcpConfigOptionChoices(modelOption);
    if (modelChoices.length > 0) {
      this.modelCache = {
        at: Date.now(),
        models: modelChoices.map((entry) => ({
          modelId: entry.value,
          name: entry.name ?? entry.value,
        })),
      };
    }

    const fromConfig = modelOption?.currentValue;
    const current = fromConfig ?? result.models?.currentModelId;
    if (current) {
      managed.modelId = current;
    }
    const tier = result._meta?.antigravity?.tier;
    if (managed.accountId && tier && (tier.name || tier.id)) {
      this.quota.recordPlanTier(managed.accountId, tier.name ?? null, tier.id ?? null);
    }
    this.cacheModelThinkingLevels(managed.modelId, managed.configOptions);
  }

  /** 冷恢复会把 model / thought_level / mode 拨回默认值，这里按库里存的重新应用一遍。 */
  private async applySavedSelections(
    managed: ManagedAgySession,
    summary: {
      readonly modelId: string | null;
      readonly thinkingLevel: ThinkingLevel;
      readonly agyMode: string | null;
      readonly agyPermission?: "follow" | "auto" | "ask" | null;
    },
  ): Promise<void> {
    if (!summary.modelId && managed.modelId) {
      this.db.updateThread(managed.threadId, { modelId: managed.modelId, provider: "agy" });
    } else if (summary.modelId && managed.modelId !== summary.modelId) {
      // 兼容老版带思考后缀的模型 ID（如 gemini-3.8-flash-high → gemini-3.8-flash）
      const modelOption = managed.configOptions.find(
        (option) => option.id === "model" || option.category === "model",
      );
      const choices = flattenAcpConfigOptionChoices(modelOption);
      const exactMatch = choices.some((entry) => entry.value === summary.modelId);
      const familyFallback = exactMatch
        ? summary.modelId
        : choices
            .map((entry) => entry.value)
            .filter((family) => summary.modelId!.startsWith(`${family}-`))
            .sort((a, b) => b.length - a.length)[0] ?? summary.modelId;
      await this.setConfigOption(managed, modelOption?.id ?? "model", familyFallback).catch(() => {});
      if (managed.modelId && managed.modelId !== summary.modelId) {
        this.db.updateThread(managed.threadId, { modelId: managed.modelId, provider: "agy" });
      }
    }
    const supportedThoughts = this.extractThinkingLevels(managed.configOptions);
    if (supportedThoughts.length > 0) {
      const thoughtOption = managed.configOptions.find(
        (option) => option.category === "thought_level" || option.id === "thought_level",
      );
      const currentThought = this.extractCurrentThinkingLevel(managed.configOptions);
      if (summary.thinkingLevel && supportedThoughts.includes(summary.thinkingLevel)) {
        if (currentThought !== summary.thinkingLevel) {
          await this.setConfigOption(managed, thoughtOption?.id ?? "thought_level", summary.thinkingLevel).catch(() => {});
          const appliedThought = this.extractCurrentThinkingLevel(managed.configOptions);
          if (appliedThought && appliedThought !== summary.thinkingLevel) {
            this.db.updateThread(managed.threadId, { thinkingLevel: appliedThought });
          }
        }
      } else {
        const fallbackThought = currentThought ?? supportedThoughts[0];
        if (fallbackThought && fallbackThought !== summary.thinkingLevel) {
          this.db.updateThread(managed.threadId, { thinkingLevel: fallbackThought });
        }
      }
    }
    const savedMode = summary.agyMode;
    if (savedMode && savedMode !== "plan") {
      const hasMode = (id: string) => managed.availableModes.some((candidate) => candidate.id === id);
      if (savedMode === "yolo") {
        // 若用户已显式保存 permission="ask"，冷启动恢复时不得静默覆写回 auto
        if (summary.agyPermission !== "ask") {
          managed.permission = "auto";
          const cliTarget = hasMode("yolo") ? "yolo" : hasMode("default") ? "default" : null;
          if (cliTarget && managed.currentModeId !== cliTarget) {
            await this.setSessionMode(managed, cliTarget).catch(() => {});
          }
        }
      } else {
        const resolvedMode = hasMode(savedMode)
          ? savedMode
          : savedMode === "accept-edits" && hasMode("auto_edit")
            ? "auto_edit"
            : savedMode === "auto_edit" && hasMode("accept-edits")
              ? "accept-edits"
              : null;
        if (resolvedMode && managed.currentModeId !== resolvedMode) {
          await this.setSessionMode(managed, resolvedMode).catch(() => {});
        }
      }
    }
  }

  /** 优先用 ACP 的 select 配置项，仅在老版本明确报 -32601 时退回 `session/set_model`。 */
  private async setConfigOption(managed: ManagedAgySession, configId: string, value: string): Promise<void> {
    if (!managed.sessionId) throw new Error("会话尚未建立");
    const sessionId = managed.sessionId;
    const isModelOption =
      configId === "model" ||
      managed.configOptions.some((option) => option.id === configId && option.category === "model");
    const gen = (managed.configGen ?? 0) + 1;
    managed.configGen = gen;
    if (managed.runtime) {
      const configOptions = await managed.runtime.setConfigOption(sessionId, configId, value);
      if (managed.configGen === gen && configOptions) {
        managed.configOptions = configOptions;
      }
      if (isModelOption) {
        const currentModel = configOptions?.find(
          (option) => option.id === configId || option.id === "model" || option.category === "model",
        )?.currentValue;
        managed.modelId = currentModel || value;
      }
      this.cacheModelThinkingLevels(managed.modelId, managed.configOptions);
      return;
    }
    try {
      const res = await managed.proc.request<{ configOptions?: readonly AcpConfigOption[] }>(
        "session/set_config_option",
        { sessionId, configId, value },
        30_000,
      );
      const configOptions = res?.configOptions;
      if (managed.configGen === gen && configOptions) {
        managed.configOptions = configOptions;
      }
      if (isModelOption) {
        const currentModel = configOptions?.find(
          (option) => option.id === configId || option.id === "model" || option.category === "model",
        )?.currentValue;
        managed.modelId = currentModel || value;
      }
      this.cacheModelThinkingLevels(managed.modelId, managed.configOptions);
    } catch (error) {
      const code = (error as { code?: unknown } | null)?.code;
      const detail = error instanceof Error ? error.message : String(error ?? "");
      const isMethodNotFound = code === -32601 || /method not found|-32601/i.test(detail);
      if (!isModelOption || !isMethodNotFound) throw error;
      await managed.proc.request("session/set_model", { sessionId, modelId: value }, 30_000);
      managed.modelId = value;
    }
  }

  private async setSessionMode(managed: ManagedAgySession, modeId: string): Promise<void> {
    if (!managed.sessionId) throw new Error("会话尚未建立");
    try {
      if (managed.runtime) {
        await managed.runtime.setMode(managed.sessionId, modeId);
      } else {
        await managed.proc.request("session/set_mode", { sessionId: managed.sessionId, modeId }, 30_000);
      }
    } catch (error) {
      const code = (error as { code?: unknown } | null)?.code;
      const detail = error instanceof Error ? error.message : String(error ?? "");
      const modeOption = managed.configOptions.find(
        (option) => option.category === "mode" || option.id === "mode",
      );
      if (modeOption && (code === -32601 || /method not found|-32601/i.test(detail))) {
        await this.setConfigOption(managed, modeOption.id, modeId);
      } else {
        throw error;
      }
    }
    managed.currentModeId = modeId;
  }

  async updatePermission(threadId: string, permission: "follow" | "auto" | "ask"): Promise<void> {
    const managed = await this.ensureSession(threadId);
    const cur = this.db.getThreadSummary(threadId);
    managed.permission = permission;
    if (permission !== "auto" && cur?.agyMode === "yolo") {
      const nextMode = permission === "ask" ? "default" : "accept-edits";
      this.db.updateThread(threadId, { agyPermission: permission, agyMode: nextMode });
      if (managed.currentModeId === "yolo") {
        await this.setSessionMode(managed, nextMode).catch(() => {});
      }
    } else {
      this.db.updateThread(threadId, { agyPermission: permission });
    }
    this.broadcastShellSnapshot();
  }

  async updateMode(threadId: string, modeId: string): Promise<void> {
    if (modeId === "plan") {
      throw new Error("Antigravity 已移除 plan 模式");
    }
    const managed = await this.ensureSession(threadId);
    const hasMode = (id: string) => managed.availableModes.some((candidate) => candidate.id === id);

    // 统一运行模式「全放行 (yolo)」：
    // - 支持原生 yolo 的运行时直接切 yolo；
    // - agy 1.5.x CLI 拒绝 yolo 时参考 T3 Code：CLI 停在 default，由 daemon permission="auto" 即时放行。
    if (modeId === "yolo") {
      if (hasMode("yolo")) {
        await this.setSessionMode(managed, "yolo");
      } else if (
        (managed.availableModes.length === 0 || hasMode("default")) &&
        managed.currentModeId !== "default"
      ) {
        await this.setSessionMode(managed, "default");
      }
      managed.permission = "auto";
      this.db.updateThread(threadId, { agyMode: "yolo", agyPermission: "auto" });
      this.broadcastShellSnapshot();
      return;
    }

    const effectiveCliMode =
      managed.availableModes.length === 0 || hasMode(modeId)
        ? modeId
        : modeId === "accept-edits" && hasMode("auto_edit")
          ? "auto_edit"
          : modeId === "auto_edit" && hasMode("accept-edits")
            ? "accept-edits"
            : null;

    if (!effectiveCliMode) {
      if (modeId === "auto" && !isAgySandboxAvailable()) {
        throw new Error("当前宿主机未启用非特权 userns 沙盒，无法开启 auto 模式（可使用 accept-edits）");
      }
      if (modeId === "auto" && !managed.sandboxAvailableAtStart && isAgySandboxAvailable()) {
        throw new Error("当前会话启动时宿主机尚未启用沙盒，请等待本轮结束后再切换为 auto 模式");
      }
      if (modeId === "auto") {
        throw new Error("当前 Antigravity 会话未开放 auto 模式（可能受服务端 rollout flag 限制，可使用 accept-edits）");
      }
      throw new Error(`当前 Antigravity 会话不支持模式: ${modeId}`);
    }

    await this.setSessionMode(managed, effectiveCliMode);
    // 统一 4 档策略联动权限：default=监督询问(ask)，accept-edits/auto=按模式自主决策(follow)
    const nextPermission: "follow" | "ask" = effectiveCliMode === "default" ? "ask" : "follow";
    managed.permission = nextPermission;
    this.db.updateThread(threadId, { agyMode: effectiveCliMode, agyPermission: nextPermission });
    this.broadcastShellSnapshot();
  }

  async updateThinking(threadId: string, level: ThinkingLevel): Promise<void> {
    const managed = await this.ensureSession(threadId);
    const option = managed.configOptions.find(
      (candidate) => candidate.category === "thought_level" || candidate.id === "thought_level",
    );
    if (!option) {
      throw new Error("当前模型没有推理档位可选（例如 Claude Thinking 系列）");
    }
    const supported = this.extractThinkingLevels(managed.configOptions);
    if (supported.length > 0 && !supported.includes(level)) {
      throw new Error(`当前模型不支持「${level}」思考档位（可选：${supported.join(" / ")}）`);
    }
    await this.setConfigOption(managed, option.id, level);
    const applied = this.extractCurrentThinkingLevel(managed.configOptions) ?? level;
    this.db.updateThread(threadId, { thinkingLevel: applied });
    this.broadcastShellSnapshot();
  }

  disposeSession(threadId: string): void {
    this.bumpEpoch(threadId);
    const managed = this.sessions.get(threadId);
    if (!managed) return;
    void this.killSessionResources(managed);
  }

  /** 优雅等待 `session/close` 与进程回收完成（供 CLI 原生 compact 在改写 `.db` 前调用）。 */
  private async disposeSessionGracefully(threadId: string): Promise<void> {
    this.bumpEpoch(threadId);
    const managed = this.sessions.get(threadId);
    if (!managed) return;
    await this.killSessionResources(managed);
  }

  private clearPendingPermissions(managed: ManagedAgySession): void {
    for (const [, pending] of managed.pendingPermissions) {
      clearTimeout(pending.timer);
      pending.resolve({ outcome: { outcome: "cancelled" } });
    }
    managed.pendingPermissions.clear();
    if (managed.pendingElicitations) {
      for (const [, pending] of managed.pendingElicitations) {
        clearTimeout(pending.timer);
        pending.resolve({ action: "cancel" });
      }
      managed.pendingElicitations.clear();
    }
  }

  private clearStreamFlushTimer(managed: ManagedAgySession): void {
    if (managed.streamFlushTimer) {
      clearTimeout(managed.streamFlushTimer);
      managed.streamFlushTimer = null;
    }
    managed.streamFlushDelayMs = null;
  }

  async sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }> {
    const threadId = input.threadId;
    const attachments: AttachmentRef[] = [];

    for (const attId of input.attachmentIds ?? []) {
      const att = this.db.getAttachment(attId);
      if (!att || !fs.existsSync(att.path)) continue;
      attachments.push(att);
    }

    const existingSummary = this.db.getThreadSummary(threadId);
    if (existingSummary?.isCompacting) {
      throw new Error("当前正在压缩历史上下文，请等待压缩完成后再发送消息");
    }

    const trimmedText = input.text.trim();
    if (!trimmedText && attachments.length === 0) throw new Error("消息内容不能为空");

    // 斜杠命令本地映射：模式切换走真实 ACP set_mode（0 模型消耗），避免把 /default 当文本发给模型。
    const slashKey = trimmedText.toLowerCase();
    if (attachments.length === 0 && (slashKey === "/plan" || slashKey === "/default" || slashKey === "/accept-edits")) {
      if (slashKey === "/plan") {
        const hintMsg: ThreadMessage = {
          id: crypto.randomUUID(),
          threadId,
          role: "system",
          text: "提示：Antigravity 当前统一使用权限模式档位（监督询问 / 自动接受编辑 / 自动 / 全放行），请用输入框下方的模式选择器切换；如需先讨论方案可直接说明需求。",
          thinking: null,
          toolCalls: [],
          attachments: [],
          usage: null,
          createdAt: new Date().toISOString(),
        };
        this.db.appendMessage(hintMsg);
        this.bus.broadcastThread(threadId, { type: "message.committed", payload: { threadId, message: hintMsg } });
        return { disposition: "mode_hint", message: hintMsg };
      }
      const targetMode = slashKey === "/default" ? "default" : "accept-edits";
      const liveManaged = this.sessions.get(threadId);
      if (liveManaged?.activeTurn || existingSummary?.status === "running") {
        throw new Error("当前会话正在运行，请等待本轮结束后再切换模式");
      }
      await this.updateMode(threadId, targetMode);
      const modeMsg: ThreadMessage = {
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text:
          targetMode === "default"
            ? "已切换到「监督询问」模式（执行命令与编辑文件前询问确认）"
            : "已切换到「自动接受编辑」模式（工作区文件编辑自动批准）",
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(modeMsg);
      this.bus.broadcastThread(threadId, { type: "message.committed", payload: { threadId, message: modeMsg } });
      this.broadcastShellSnapshot();
      return { disposition: "mode_changed", message: modeMsg };
    }

    const userMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId,
      role: "user",
      text: trimmedText || (attachments.length > 0 ? "[附件]" : ""),
      thinking: null,
      toolCalls: [],
      attachments,
      usage: null,
      createdAt: new Date().toISOString(),
    };
    this.db.appendMessage(userMsg);
    this.bus.broadcastThread(threadId, {
      type: "message.committed",
      payload: { threadId, message: userMsg },
    });

    const summary = this.db.getThreadSummary(threadId);
    let managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();

    // 若上一轮刚刚被 `session/cancel`，短暂等待旧 `session/prompt` 收口再发新一轮，避免 agy 内部回合撞车。
    if (!managed.activeTurn && managed.cancelWaitPromise) {
      await managed.cancelWaitPromise;
      if (managed.proc.isClosed || this.sessions.get(threadId) !== managed) {
        managed = await this.ensureSession(threadId);
      }
      managed.lastActivityAt = Date.now();
    }

    const currentModelName = managed.modelId
      ? managed.models.find((m) => m.modelId === managed.modelId)?.name ?? null
      : null;
    const payload = buildAgyPromptPayload({
      text: input.text,
      attachments,
      capabilities: managed.promptCapabilities,
      modelId: managed.modelId,
      modelName: currentModelName,
    });

    if (managed.activeTurn) {
      const canSteer =
        input.mode !== "follow_up" &&
        !trimmedText.startsWith("/") &&
        managed.steeringSupported !== false &&
        !managed.activeTurn.promptCompleted &&
        Boolean(managed.sessionId) &&
        Boolean(managed.inFlightPrompt);
      if (canSteer) {
        this.steerTurn(managed, payload);
        return { disposition: "steered", message: userMsg };
      }
      managed.queue.push(payload);
      if (managed.pendingPermissions.size === 0 && managed.pendingElicitations.size === 0) {
        this.db.updateThread(threadId, { status: "running", lastError: null });
        this.broadcastShellSnapshot();
      }
      return { disposition: "queued", message: userMsg };
    }

    this.startTurn(managed, payload);
    return { disposition: "started", message: userMsg };
  }

  private sendAcpPrompt(
    managed: ManagedAgySession,
    sessionId: string,
    input: QueuedPrompt,
  ): Promise<AcpPromptResult> {
    return managed.runtime
      ? managed.runtime.prompt({
          sessionId,
          text: input.text,
          media: input.media,
          images: input.images,
          timeoutMs: PROMPT_TIMEOUT_MS,
        })
      : managed.proc.request<AcpPromptResult>(
          "session/prompt",
          {
            sessionId,
            prompt: buildPromptBlocks({
              text: input.text,
              media: input.media,
              images: input.images,
            }),
          },
          PROMPT_TIMEOUT_MS,
        );
  }

  /** 发起一轮 ACP 回合。 */
  private startTurn(managed: ManagedAgySession, input: QueuedPrompt): void {
    const threadId = managed.threadId;
    this.db.updateThread(threadId, { status: "running", lastError: null });
    this.broadcastShellSnapshot();

    managed.settledExternally = false;
    const promptSessionId = managed.sessionId;
    if (!promptSessionId) throw new Error("会话尚未建立");
    const previousStats = this.db.getContextStats(threadId);
    const turnOutcome = watchAgyTurnOutcome(
      managed.homePath ?? null,
      promptSessionId,
      managed.profileDir ?? null,
    );
    const startedAt = Date.now();
    const turn: ActiveTurn = {
      messageId: crypto.randomUUID(),
      acpMessageId: null,
      text: "",
      thinking: "",
      toolCalls: new Map(),
      toolStartedAt: new Map(),
      editPatches: new Map(),
      startedAt,
      lastRequestStartedAt: startedAt,
      usage: null,
      promptCompleted: false,
      promptUsage: null,
      promptSeq: 1,
      promptSlots: [],
      steeredUsage: null,
      turnOutcome,
      contextUsed: previousStats.contextTokens,
      contextWindow:
        previousStats.contextWindow ||
        resolveEffectiveContextWindow({
          engine: "agy",
          modelId: this.db.getThreadSummary(threadId)?.modelId,
        }).contextWindow,
    };
    managed.activeTurn = turn;

    this.attachPromptToTurn(managed, turn, input, false);
  }

  /** 在当前活跃回合内发送并发 `session/prompt` 实现 ACP steering（插话纠偏）。 */
  private steerTurn(managed: ManagedAgySession, input: QueuedPrompt): void {
    const turn = managed.activeTurn;
    if (!turn || !managed.sessionId) return;
    if (turn.text.length > 0) turn.needsParagraphBreak = true;
    if (turn.thinking.length > 0) turn.needsThinkingBreak = true;
    turn.promptSeq = (turn.promptSeq ?? 1) + 1;
    turn.lastRequestStartedAt = Date.now();
    managed.lastActivityAt = Date.now();
    if (managed.pendingPermissions.size === 0 && managed.pendingElicitations.size === 0) {
      this.db.updateThread(managed.threadId, { status: "running", lastError: null });
      this.broadcastShellSnapshot();
    }
    this.attachPromptToTurn(managed, turn, input, true);
  }

  /**
   * 挂接一个 `session/prompt` 到当前回合：
   * - `agy acp` 收到并发 steer 后会让旧 prompt 提前返回 `end_turn` 并携带阶段性 usage；
   * - 仅最新 `promptSeq` 拥有回合完成权，旧 prompt 只累加 usage 后静默让位；
   * - 若 steer 请求本身被旧版/异常进程拒绝且仍有在途 prompt，则把归属回退并降级入队。
   */
  private attachPromptToTurn(
    managed: ManagedAgySession,
    turn: ActiveTurn,
    input: QueuedPrompt,
    isSteer: boolean,
  ): void {
    const threadId = managed.threadId;
    const promptSessionId = managed.sessionId;
    if (!promptSessionId) throw new Error("会话尚未建立");
    const mySeq = turn.promptSeq ?? 1;
    const promptRequest = this.sendAcpPrompt(managed, promptSessionId, input);
    const slot: AcpPromptSlot = {
      seq: mySeq,
      isSteer,
      promise: promptRequest,
      settled: false,
    };
    (turn.promptSlots ??= []).push(slot);
    managed.inFlightPrompt = promptRequest;
    (managed.inFlightPrompts ??= new Set()).add(promptRequest);

    void promptRequest
      .then((result) => {
        slot.settled = true;
        // 用 turn 引用身份判定归属：即使外部中断/收尾后立刻起了下一轮，旧回合迟到的回包也不能误伤新回合。
        if (managed.activeTurn !== turn || managed.settledExternally) return;
        if ((turn.promptSeq ?? mySeq) !== mySeq) {
          // 已被更新的 steer 接管：累计阶段性 usage，绝不提前提交回合或出队。
          turn.steeredUsage = mergeAcpUsageRecords(turn.steeredUsage, result?.usage ?? null);
          managed.lastActivityAt = Date.now();
          return;
        }
        const totalUsage = mergeAcpUsageRecords(turn.steeredUsage, result?.usage ?? null);
        const stopReason = typeof result?.stopReason === "string" ? result.stopReason.trim().toLowerCase() : "";
        if (stopReason === "cancelled" || stopReason === "canceled") {
          managed.queue.length = 0;
          this.finishTurn(managed, totalUsage, "回合已取消");
          this.db.updateThread(threadId, { status: "interrupted", lastError: null });
          this.broadcastShellSnapshot();
          managed.lastActivityAt = Date.now();
          return;
        }
        if (stopReason === "error") {
          const errorMsg = "Antigravity 因上游错误中止了本轮回复";
          managed.queue.length = 0;
          this.finishTurn(managed, totalUsage, errorMsg);
          this.db.updateThread(threadId, { status: "error", lastError: errorMsg });
          this.broadcastShellSnapshot();
          this.emitSettled(threadId, "failed", errorMsg);
          managed.lastActivityAt = Date.now();
          return;
        }
        const silentFailure = turn.turnOutcome?.check(result?.stopReason) ?? null;
        if (silentFailure) {
          const errorMsg = formatAgyTurnFailureMessage(silentFailure);
          managed.queue.length = 0;
          if (isAccountDisabledError(silentFailure.message) || isAccountDisabledError(turn.text)) {
            this.health.mark(managed.accountId, "disabled", errorMsg.slice(0, 300));
          }
          this.finishTurn(managed, totalUsage, errorMsg);
          const autoResumeCandidate =
            silentFailure.kind === "usage_limit"
              ? buildUsageLimitAutoResume({
                  sourceError: errorMsg,
                  resetAt: silentFailure.resetAt,
                })
              : null;
          if (silentFailure.threadBroken) {
            const recoverySeed =
              this.db.getContextSeed(threadId) ??
              buildResumeFallbackContextSeed(this.db.listMessages(threadId), { includeTailUser: true });
            this.db.updateThread(threadId, {
              agySessionId: null,
              ...(recoverySeed ? { contextSeed: recoverySeed } : {}),
              status: "error",
              lastError: errorMsg,
              autoResume: autoResumeCandidate,
            });
            managed.sessionId = null;
          } else {
            this.db.updateThread(threadId, {
              status: "error",
              lastError: errorMsg,
              autoResume: autoResumeCandidate,
            });
          }
          this.broadcastShellSnapshot();
          this.emitSettled(threadId, "failed", errorMsg);
          managed.lastActivityAt = Date.now();
          if (silentFailure.threadBroken) {
            this.disposeSession(threadId);
          }
          return;
        }
        if (isStandaloneDisabledReplyText(turn.text, turn.toolCalls.size)) {
          this.health.mark(managed.accountId, "disabled", turn.text.trim().slice(0, 300));
        } else {
          this.health.mark(managed.accountId, "ok");
        }
        // agy 可能先让 prompt 返回、把长命令留作后台任务。只要还有 running 工具，
        // 就不能提交回合或触发 drainQueue，否则 Android 端会提前看到“仍在运行”的假完成。
        turn.promptCompleted = true;
        turn.promptUsage = totalUsage;
        this.finishPromptWhenReady(managed);
      })
      .catch((error: unknown) => {
        slot.settled = true;
        if (managed.activeTurn !== turn || managed.settledExternally) return;
        const message = error instanceof Error ? error.message : String(error);
        const liveSlot =
          [...(turn.promptSlots ?? [])].reverse().find((candidate) => !candidate.settled) ?? null;
        if (isSteer && liveSlot && !managed.proc.isClosed) {
          if ((turn.promptSeq ?? mySeq) === mySeq) {
            turn.promptSeq = liveSlot.seq;
            managed.inFlightPrompt = liveSlot.promise;
          }
          managed.queue.push(input);
          if (!isAcpSignInRequiredError(error) && !isAccountDisabledError(message)) {
            managed.steeringSupported = false;
          }
          console.warn(
            `[AgySessionManager] steering 失败，已回退排队等待当前回合结束 (${threadId}): ${message}`,
          );
          return;
        }
        if ((turn.promptSeq ?? mySeq) !== mySeq) return;
        managed.queue.length = 0;
        if (managed.profileDir && isAcpSignInRequiredError(error)) {
          this.managedAuth.markAuthRequired(message);
        }
        if (isAccountDisabledError(message)) {
          this.health.mark(managed.accountId, "disabled", message);
        }
        this.finishTurn(managed, turn.steeredUsage ?? null, message);
        this.db.updateThread(threadId, { status: "error", lastError: message });
        this.broadcastShellSnapshot();
        this.emitSettled(threadId, "failed", message);
        managed.lastActivityAt = Date.now();
      })
      .finally(() => {
        managed.inFlightPrompts?.delete(promptRequest);
        if (managed.inFlightPrompt === promptRequest) {
          managed.inFlightPrompt = null;
        }
        this.drainQueue(managed);
      });
  }

  /** prompt 已返回且所有工具都已终结时才真正完成回合；工具仍运行时保持 running。 */
  private finishPromptWhenReady(managed: ManagedAgySession): void {
    const turn = managed.activeTurn;
    if (!turn?.promptCompleted || managed.settledExternally) return;
    if (this.sessions.get(managed.threadId) !== managed) return;
    const hasRunningTool = [...turn.toolCalls.values()].some((call) => call.status === "running");
    if (hasRunningTool) {
      managed.lastActivityAt = Date.now();
      this.broadcastShellSnapshot();
      return;
    }

    this.finishTurn(managed, turn.promptUsage, null);
    this.db.updateThread(managed.threadId, { status: "idle", lastError: null });
    managed.lastActivityAt = Date.now();
    this.broadcastShellSnapshot();
    this.emitSettled(managed.threadId, "completed", null);
    this.drainQueue(managed);
  }

  /** 当前回合结束后自动发出排队中的下一条；队列空了就停下。 */
  private drainQueue(managed: ManagedAgySession): void {
    if (this.sessions.get(managed.threadId) !== managed) return;
    if (managed.proc.isClosed || managed.activeTurn) return;
    // steer 等并发在途 prompt 尚未 settle 时不得发下一条排队消息，否则撞 agy "Turn already in progress"；
    // attachPromptToTurn 的 .finally 会在删除最后一个 inFlightPrompts 成员后再次调用本方法触发消费。
    if ((managed.inFlightPrompts?.size ?? 0) > 0) return;
    const next = managed.queue.shift();
    if (next) this.startTurn(managed, next);
  }

  private resolveManagedHomePath(managed: ManagedAgySession): string {
    const account = managed.accountId
      ? findAgyAccount(this.config.agyAccountsDir, managed.accountId)
      : null;
    return account?.homePath ?? os.homedir();
  }

  async abortThread(threadId: string): Promise<void> {
    const managed = this.sessions.get(threadId);
    if (!managed) {
      this.db.updateThread(threadId, { status: "interrupted" });
      this.broadcastShellSnapshot();
      return;
    }
    managed.lastActivityAt = Date.now();
    managed.settledExternally = true;
    this.clearPendingPermissions(managed);
    this.db.clearPendingRequestsForThread(threadId);
    this.bus.broadcastThread(threadId, {
      type: "ui.request",
      payload: { threadId, request: null },
    });
    managed.queue.length = 0;
    const unsettledPrompts =
      managed.inFlightPrompts && managed.inFlightPrompts.size > 0
        ? [...managed.inFlightPrompts]
        : managed.inFlightPrompt
          ? [managed.inFlightPrompt]
          : [];
    const pendingPrompt =
      unsettledPrompts.length > 1
        ? Promise.allSettled(unsettledPrompts)
        : (unsettledPrompts[0] ?? null);
    if (managed.sessionId) {
      if (managed.runtime) managed.runtime.cancel(managed.sessionId);
      else managed.proc.notify("session/cancel", { sessionId: managed.sessionId });
    }
    if (pendingPrompt) {
      let timer: NodeJS.Timeout | null = null;
      let promptSettled = false;
      const waitPromise = Promise.race([
        pendingPrompt.then(
          () => {
            promptSettled = true;
          },
          () => {
            promptSettled = true;
          },
        ),
        new Promise<void>((resolve) => {
          timer = setTimeout(() => {
            if (!promptSettled) {
              // 取消超时说明旧 agy 进程仍卡在 in-flight prompt 中：立即回收进程，
              // 避免下一次 sendMessage 往同一活进程并发发第二轮 prompt 导致串回合。
              if (this.sessions.get(threadId) === managed) {
                this.sessions.delete(threadId);
              }
              this.forceKillProcessAndTempDir(managed);
            }
            resolve();
          }, CANCEL_WAIT_TIMEOUT_MS);
          timer.unref();
        }),
      ]).finally(() => {
        if (timer) clearTimeout(timer);
        if (managed.cancelWaitPromise === waitPromise) {
          managed.cancelWaitPromise = null;
        }
      });
      managed.cancelWaitPromise = waitPromise;
    }
    this.finishTurn(managed, null, "已中断");
    this.db.updateThread(threadId, { status: "interrupted" });
    this.broadcastShellSnapshot();
  }

  /**
   * Antigravity 历史上下文压缩（托管与本地 agy 通用）：
   * - 优先通过当前 ACP 会话 `session/prompt` 发送 `/compact` 原地原生压缩（agy 1.6.3 实测保留 agySessionId
   *   与热态进程，原生上下文轨迹不丢失），支持透传 customInstructions；
   * - 若 ACP `/compact` 失败则回收热进程并尝试离线 CLI `runNativeCompact`，最后回落到应用侧摘要压缩。
   */
  async compactThread(
    threadId: string,
    options: {
      readonly customInstructions?: string;
      readonly buildSummarySeed: (messages: readonly ThreadMessage[]) => string | null;
      readonly runNativeCompact?: (input: { readonly homePath: string; readonly sessionId: string }) => Promise<void>;
    },
  ): Promise<{ readonly mode: "native" | "summary"; readonly message: string }> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (summary.status === "running") {
      throw new Error("当前会话正在运行中，请等待本轮结束后再压缩上下文");
    }
    if (summary.isCompacting) {
      throw new Error("当前会话正在压缩中，请稍候");
    }

    const messages = this.db
      .listMessages(threadId)
      .filter((m) => m.role === "user" || m.role === "assistant");
    const agySid = summary.agySessionId?.trim() || null;

    if (messages.length === 0 && !agySid) {
      throw new Error("当前会话还没有可压缩的历史对话");
    }

    this.db.updateThread(threadId, { isCompacting: true, lastError: null });
    this.broadcastShellSnapshot();

    try {
      let mode: "native" | "summary" = "summary";
      // 1) 优先走 ACP 原地原生 /compact：保留 agySessionId、热态进程与原生上下文轨迹（agy 1.6.3 实测原地生效）。
      const instructions = options.customInstructions?.trim() ?? "";
      const compactText = instructions ? `/compact ${instructions}` : "/compact";
      try {
        const managed = await this.ensureSession(threadId);
        const sid = managed.sessionId;
        if (!sid || managed.activeTurn) throw new Error("会话尚未就绪或存在活跃回合");
        let compactTimer: ReturnType<typeof setTimeout> | null = null;
        try {
          const timeoutPromise = new Promise<never>((_, reject) => {
            compactTimer = setTimeout(() => reject(new Error("原生 /compact 超时")), NATIVE_COMPACT_TIMEOUT_MS);
          });
          const res = await Promise.race([this.sendAcpPrompt(managed, sid, { text: compactText }), timeoutPromise]);
          const stopReason = (res as { readonly stopReason?: unknown } | null | undefined)?.stopReason;
          if (stopReason === "cancelled") throw new Error("原生压缩被取消");
        } finally {
          if (compactTimer) clearTimeout(compactTimer);
        }
        mode = "native";
      } catch (err) {
        console.warn(
          `[AgySessionManager] ACP 原生 /compact 失败，回落离线压缩 thread=${threadId}: ${
            err instanceof Error ? err.message : String(err)
          }`,
        );
        mode = "summary";
        await this.disposeSessionGracefully(threadId);
      }

      // 2) 兼容旧版离线 CLI 原生压缩兜底（仅在 ACP 路径失败且已释放热进程时）。
      if (mode !== "native" && agySid && options.runNativeCompact) {
        const homePath = this.resolveHomePathForAccount(summary.agyAccount ?? null);
        try {
          await options.runNativeCompact({ homePath, sessionId: agySid });
          mode = "native";
        } catch (err) {
          console.warn(
            `[AgySessionManager] 离线 CLI compact 失败，回落应用侧摘要压缩 thread=${threadId}: ${
              err instanceof Error ? err.message : String(err)
            }`,
          );
          mode = "summary";
        }
      }

      let sysText: string;
      if (mode === "native") {
        // 原生压缩保留了 agySessionId，清掉可能遗留的旧 contextSeed，避免后续重开新会话时误注入。
        this.db.updateThread(threadId, { contextSeed: null });
        const prevStats = this.db.getContextStats(threadId);
        const liveManaged = this.sessions.get(threadId);
        const effectiveSid = liveManaged?.sessionId ?? agySid;
        const homePath = liveManaged
          ? this.resolveManagedHomePath(liveManaged)
          : this.resolveHomePathForAccount(summary.agyAccount ?? null);
        const compactionInfo = effectiveSid
          ? await readLatestAgyCompactionInfo(
              homePath,
              effectiveSid,
              liveManaged?.profileDir,
              liveManaged?.lastSeenCompactionStepIdx,
            )
          : null;
        if (compactionInfo && liveManaged) {
          liveManaged.lastSeenCompactionStepIdx = compactionInfo.stepIndex;
        }
        const tokensBefore =
          compactionInfo?.tokensBefore && compactionInfo.tokensBefore > 0
            ? compactionInfo.tokensBefore
            : prevStats.contextTokens > 0
              ? Math.round(prevStats.contextTokens)
              : null;
        const tokensAfter =
          compactionInfo?.tokensAfter !== null &&
          compactionInfo?.tokensAfter !== undefined &&
          compactionInfo.tokensAfter >= 0
            ? compactionInfo.tokensAfter
            : null;
        const nextContextTokens = tokensAfter ?? 0;
        const resetStats = {
          ...prevStats,
          contextTokens: nextContextTokens,
          contextPercent:
            prevStats.contextWindow > 0
              ? Math.min(100, Math.round((nextContextTokens / prevStats.contextWindow) * 1000) / 10)
              : 0,
        };
        this.db.setContextStats(threadId, resetStats);
        this.bus.broadcastThread(threadId, {
          type: "context.updated",
          payload: { threadId, contextStats: resetStats },
        });
        sysText = formatAgyCompactionSystemText({
          isAuto: false,
          tokensBefore,
          tokensAfter,
          summaryExcerpt: compactionInfo?.summaryExcerpt ?? null,
          fallbackNote: tokensAfter === null ? "Antigravity 原生历史压缩" : null,
        });
      } else {
        const seed = options.buildSummarySeed(messages);
        if (!seed) {
          throw new Error("当前会话暂无有效文本消息可供压缩");
        }
        this.db.updateThread(threadId, {
          contextSeed: seed,
          agySessionId: null,
          status: "idle",
          lastError: null,
        });
        this.db.clearContextStats(threadId);
        const stats = this.db.getContextStats(threadId);
        this.bus.broadcastThread(threadId, {
          type: "context.updated",
          payload: { threadId, contextStats: stats },
        });
        sysText = `上下文已压缩（已浓缩 ${messages.length} 条历史消息，下一轮自动携带摘要衔接）`;
      }

      const sysMsg: ThreadMessage = {
        id: crypto.randomUUID(),
        threadId,
        role: "system",
        text: sysText,
        thinking: null,
        toolCalls: [],
        attachments: [],
        usage: null,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(sysMsg);
      this.bus.broadcastThread(threadId, {
        type: "message.committed",
        payload: { threadId, message: sysMsg },
      });
      return { mode, message: sysText };
    } finally {
      this.db.updateThread(threadId, { isCompacting: false });
      this.broadcastShellSnapshot();
    }
  }

  /** ACP 没有上下文压缩；清空上下文 = 丢掉 agy 会话与残留 contextSeed，下一轮重新 session/new。 */
  async clearThreadContext(threadId: string): Promise<void> {
    this.disposeSession(threadId);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.clearContextSeed(threadId);
    this.db.updateThread(threadId, { agySessionId: null, status: "idle", isCompacting: false, lastError: null });
    this.db.clearContextStats(threadId);
    const stats = this.db.getContextStats(threadId);
    this.bus.broadcastThread(threadId, {
      type: "ui.request",
      payload: { threadId, request: null },
    });
    this.bus.broadcastThread(threadId, {
      type: "context.updated",
      payload: { threadId, contextStats: stats },
    });
    this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
    this.broadcastShellSnapshot();
  }

  async updateModel(threadId: string, modelId: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    const modelOption = managed.configOptions.find(
      (option) => option.id === "model" || option.category === "model",
    );
    const choices = flattenAcpConfigOptionChoices(modelOption);
    const exactChoice = choices.some((entry) => entry.value === modelId);
    let targetModelId = modelId;
    let impliedThought: ThinkingLevel | null = null;
    if (!exactChoice && choices.length > 0) {
      // 兼容旧式带思考后缀的模型 ID（如 gemini-4-neon-xhigh → gemini-4-neon + thought_level=xhigh）
      const family = choices
        .map((entry) => entry.value)
        .filter((candidate) => candidate && modelId.startsWith(`${candidate}-`))
        .sort((a, b) => b.length - a.length)[0];
      if (family) {
        const suffix = modelId.slice(family.length + 1) as ThinkingLevel;
        const thoughtOption = managed.configOptions.find(
          (option) => option.category === "thought_level" || option.id === "thought_level",
        );
        const supportedThoughts = flattenAcpConfigOptionChoices(thoughtOption).map((c) => c.value);
        targetModelId = family;
        if (suffix && supportedThoughts.includes(suffix)) impliedThought = suffix;
      }
    }
    await this.setConfigOption(managed, modelOption?.id ?? "model", targetModelId);
    if (impliedThought) {
      const thoughtOption = managed.configOptions.find(
        (option) => option.category === "thought_level" || option.id === "thought_level",
      );
      await this.setConfigOption(managed, thoughtOption?.id ?? "thought_level", impliedThought).catch(() => {});
    }
    const appliedModel = managed.modelId ?? targetModelId;
    const appliedThought = this.extractCurrentThinkingLevel(managed.configOptions);
    this.db.updateThread(threadId, {
      modelId: appliedModel,
      provider: "agy",
      ...(appliedThought && VALID_THINKING_LEVELS.has(appliedThought)
        ? { thinkingLevel: appliedThought }
        : {}),
    });
    // 切换模型时立刻按新模型重算有效上下文上限与占比（参考 Kettu #3310），避免沿用旧模型的 512K/840K
    const prev = this.db.getContextStats(threadId);
    const resolved = resolveEffectiveContextWindow({
      engine: "agy",
      modelId: appliedModel,
      usedTokens: prev.contextTokens,
    });
    const nextWindow = resolved.contextWindow;
    const nextPercent =
      nextWindow > 0
        ? Math.min(100, Math.round((prev.contextTokens / nextWindow) * 1000) / 10)
        : 0;
    const nextStats = {
      ...prev,
      contextWindow: nextWindow,
      contextPercent: nextPercent,
      contextWindowSource: resolved.source,
    };
    this.db.setContextStats(threadId, nextStats);
    this.bus.broadcastThread(threadId, {
      type: "context.updated",
      payload: { threadId, contextStats: nextStats },
    });
    this.broadcastShellSnapshot();
  }

  respondPermission(threadId: string, requestId: string, value: string): boolean {
    return this.respondUiRequest(threadId, requestId, { value });
  }

  /**
   * 推进并发待审批 / 待填表请求队列（FIFO）：
   * 16 路并发工具同时触发多条 `session/request_permission` / `elicitation/create` 时，
   * 解决或超时当前项后若仍有存活请求，则保持 `waiting` 并立即广播下一条卡片，绝不误清为空。
   */
  private advancePendingUiRequest(
    managed: ManagedAgySession,
    options?: { readonly updateStatusOnEmpty?: boolean },
  ): void {
    const threadId = managed.threadId;
    const nextReq = this.db
      .listPendingRequests(threadId)
      .find(
        (req) => managed.pendingPermissions.has(req.id) || managed.pendingElicitations.has(req.id),
      );
    if (nextReq) {
      this.db.updateThread(threadId, { status: "waiting" });
      this.bus.broadcastThread(threadId, {
        type: "ui.request",
        payload: { threadId, request: nextReq },
      });
      const waitSummary = this.db.getThreadSummary(threadId);
      if (waitSummary) {
        const notifyParts = [
          nextReq.title,
          nextReq.autoReview?.reason ? `（${nextReq.autoReview.reason}）` : "",
          nextReq.message ? `：${nextReq.message}` : "",
        ].filter(Boolean);
        this.bus.broadcastAll({
          type: "thread.settled",
          payload: {
            threadId,
            kind: "needs-input",
            title: waitSummary.title,
            body: notifyParts.join("").slice(0, 200),
            requestId: nextReq.id,
            requestMethod: nextReq.method,
          },
        });
      }
      this.broadcastShellSnapshot();
      return;
    }
    if (options?.updateStatusOnEmpty !== false) {
      this.db.updateThread(threadId, { status: "running" });
    }
    this.bus.broadcastThread(threadId, {
      type: "ui.request",
      payload: { threadId, request: null },
    });
    this.broadcastShellSnapshot();
  }

  respondUiRequest(
    threadId: string,
    requestId: string,
    input: { readonly value?: string; readonly confirmed?: boolean; readonly cancelled?: boolean },
  ): boolean {
    const managed = this.sessions.get(threadId);
    if (!managed) return false;

    const elicitation = managed.pendingElicitations.get(requestId);
    if (elicitation) {
      managed.pendingElicitations.delete(requestId);
      clearTimeout(elicitation.timer);
      this.db.deletePendingRequest(requestId);
      const wrapElicitation = (inner: Record<string, unknown>) =>
        elicitation.v1Wrapped ? { action: inner } : inner;
      if (input.cancelled) {
        elicitation.resolve(wrapElicitation({ action: "cancel" }));
      } else if (input.confirmed === false && input.value === undefined) {
        elicitation.resolve(wrapElicitation({ action: "decline" }));
      } else {
        const content = buildElicitationAcceptContent(
          elicitation.fields,
          elicitation.numericFieldIds,
          input.value,
          input.confirmed,
          {
            integerFieldIds: elicitation.integerFieldIds,
            arrayBounds: elicitation.arrayBounds,
          },
        );
        elicitation.resolve(wrapElicitation({ action: "accept", content }));
      }
      this.advancePendingUiRequest(managed);
      return true;
    }

    const pending = managed.pendingPermissions.get(requestId);
    if (!pending) return false;

    if (input.cancelled) {
      managed.pendingPermissions.delete(requestId);
      clearTimeout(pending.timer);
      this.db.deletePendingRequest(requestId);
      pending.resolve({ outcome: { outcome: "cancelled" } });
      this.advancePendingUiRequest(managed);
      return true;
    }

    const rawWanted =
      input.value ??
      (input.confirmed === true ? "allow" : input.confirmed === false ? "deny" : "");
    // 手机端传回来的是「选项文案」（Allow / Deny），这里再映射回 ACP 的 optionId。
    const wanted = rawWanted.trim().toLowerCase();
    const matched = pending.isQuestion
      ? (pending.options.find((option) => option.optionId.toLowerCase() === wanted) ??
        pending.options.find((option) => option.name.toLowerCase() === wanted))
      : (pending.options.find((option) => option.optionId.toLowerCase() === wanted) ??
        pending.options.find((option) => option.name.toLowerCase() === wanted) ??
        (wanted === "deny" || wanted === "reject" || wanted === "cancel"
          ? (pending.options.find((option) => option.kind === "reject_once") ??
            pending.options.find((option) => option.kind === "reject_always") ??
            pending.options.find((option) => /deny|reject|cancel/i.test(option.name)))
          : (pending.options.find((option) => option.kind === "allow_once") ??
            pending.options.find((option) => option.kind === "allow_always") ??
            pending.options[0])));
    if (!matched) {
      managed.pendingPermissions.delete(requestId);
      clearTimeout(pending.timer);
      this.db.deletePendingRequest(requestId);
      pending.resolve({ outcome: { outcome: "cancelled" } });
      this.advancePendingUiRequest(managed);
      return false;
    }
    const optionId = matched.optionId;
    managed.pendingPermissions.delete(requestId);
    clearTimeout(pending.timer);
    this.db.deletePendingRequest(requestId);
    pending.resolve({ outcome: { outcome: "selected", optionId } });
    this.advancePendingUiRequest(managed);
    return true;
  }

  private hasLiveSubagents(managed: ManagedAgySession): boolean {
    if (!managed.sessionId) return false;
    try {
      if (readThreadSwarmSummary(managed.sessionId)?.active) {
        return true;
      }
    } catch {
      // ignore swarm probe errors
    }
    try {
      const homePath = this.resolveSubagentHomePath(managed.accountId);
      const profileDir = this.resolveProfileDirForThread(managed);
      const subs = listAgySubagents({ homePath, parentId: managed.sessionId, profileDir });
      const staleCutoff = Date.now() - LIVE_SUBAGENT_STALE_MS;
      return subs.some((s) => {
        if (s.status !== "running") return false;
        const updatedMs = s.updatedAt ? Date.parse(s.updatedAt) : Number.NaN;
        return !Number.isFinite(updatedMs) || updatedMs >= staleCutoff;
      });
    } catch {
      return false;
    }
  }

  private isSessionBusy(managed: ManagedAgySession): boolean {
    return (
      managed.activeTurn !== null ||
      this.ensureInFlight.has(managed.threadId) ||
      managed.queue.length > 0 ||
      managed.pendingPermissions.size > 0 ||
      managed.pendingElicitations.size > 0 ||
      this.hasLiveSubagents(managed)
    );
  }

  /** 按 LRU 淘汰超出常驻上限的空闲 agy 会话（优先淘汰更久未活跃且无运行中子代理的会话）。 */
  private enforceIdleSessionCap(excludeThreadId?: string): number {
    const idleCandidates: ManagedAgySession[] = [];
    for (const managed of this.sessions.values()) {
      if (managed.threadId === excludeThreadId) continue;
      if (this.isSessionBusy(managed)) continue;
      idleCandidates.push(managed);
    }
    if (idleCandidates.length <= MAX_IDLE_AGY_SESSIONS) return 0;
    idleCandidates.sort((a, b) => {
      // 同为空闲时优先淘汰曾派生子代理的重型会话，再按最久未活跃排序
      if (a.hasSubagentActivity !== b.hasSubagentActivity) {
        return a.hasSubagentActivity ? -1 : 1;
      }
      return a.lastActivityAt - b.lastActivityAt;
    });
    const toEvict = idleCandidates.length - MAX_IDLE_AGY_SESSIONS;
    let evicted = 0;
    for (const victim of idleCandidates.slice(0, toEvict)) {
      this.autoDisposeSession(victim);
      evicted += 1;
    }
    return evicted;
  }

  private autoDisposeSession(managed: ManagedAgySession): void {
    const pid = managed.proc.pid;
    const rss = pid ? inspectProcessTree(pid).totalRssBytes : 0;
    this.disposeSession(managed.threadId);
    this.autoRecycledSessions += 1;
    this.autoReclaimedRssBytes += rss;
    this.lastAutoRecycledAt = new Date().toISOString();
  }

  getAutoRecycleStats(): {
    readonly enabled: boolean;
    readonly subagentIdleReapMs: number;
    readonly normalIdleReapMs: number;
    readonly maxIdleAgySessions: number;
    readonly autoRecycledSessions: number;
    readonly autoReclaimedRssBytes: number;
    readonly lastAutoRecycledAt: string | null;
  } {
    return {
      enabled: true,
      subagentIdleReapMs: SUBAGENT_IDLE_REAP_MS,
      normalIdleReapMs: IDLE_REAP_MS,
      maxIdleAgySessions: MAX_IDLE_AGY_SESSIONS,
      autoRecycledSessions: this.autoRecycledSessions,
      autoReclaimedRssBytes: this.autoReclaimedRssBytes,
      lastAutoRecycledAt: this.lastAutoRecycledAt,
    };
  }

  getManagedProcesses(): Array<{
    readonly threadId: string;
    readonly engine: "agy";
    readonly pid: number;
    readonly busy: boolean;
    readonly hasSubagentActivity: boolean;
    readonly processCount: number;
    readonly descendantCount: number;
    readonly rssBytes: number;
    readonly idleMs: number;
  }> {
    const now = Date.now();
    const out = [];
    for (const [threadId, managed] of this.sessions) {
      const pid = managed.proc.pid;
      if (!pid) continue;
      const stats = inspectProcessTree(pid);
      const busy = this.isSessionBusy(managed);
      out.push({
        threadId,
        engine: "agy" as const,
        pid,
        busy,
        hasSubagentActivity: managed.hasSubagentActivity,
        processCount: stats.processCount,
        descendantCount: stats.descendantPids.length,
        rssBytes: stats.totalRssBytes,
        idleMs: busy ? 0 : Math.max(0, now - managed.lastActivityAt),
      });
    }
    return out;
  }

  /** 回收当前处于空闲态的常驻 ACP 子进程（例如 agy CLI 升级后，让后续会话自动拉起新版二进制）。 */
  recycleIdleSessions(): number {
    let recycled = 0;
    for (const [threadId, managed] of [...this.sessions.entries()]) {
      if (this.isSessionBusy(managed)) {
        continue;
      }
      this.disposeSession(threadId);
      recycled += 1;
    }
    return recycled;
  }

  shutdown(): void {
    clearInterval(this.reaper);
    this.stopQuotaAutoRefresh();
    for (const threadId of [...this.sessions.keys()]) this.disposeSession(threadId);
  }

  private reapIdle(): void {
    const now = Date.now();
    const cutoff = now - IDLE_REAP_MS;
    const subagentCutoff = now - SUBAGENT_IDLE_REAP_MS;
    // 无运行中工具时若静默超过 10 分钟，视为 provider/流卡死；prompt 未返回且工具仍在跑时不误杀。
    // prompt 已返回的后台任务若也长期无心跳，则允许收尾，避免 deferred turn 永久悬挂。
    const stallCutoff = now - Math.max(this.config.turnStallMs * 3, AGY_TURN_STALL_TIMEOUT_MS);
    for (const [threadId, managed] of [...this.sessions.entries()]) {
      if (!managed.activeTurn) {
        if (
          this.ensureInFlight.has(threadId) ||
          managed.queue.length > 0 ||
          managed.pendingPermissions.size > 0 ||
          managed.pendingElicitations.size > 0 ||
          this.hasLiveSubagents(managed)
        ) {
          continue;
        }
        const effectiveCutoff = managed.hasSubagentActivity ? subagentCutoff : cutoff;
        if (managed.lastActivityAt < effectiveCutoff) {
          this.autoDisposeSession(managed);
        }
        continue;
      }
      if (managed.lastActivityAt >= stallCutoff) continue;
      if (managed.pendingPermissions.size > 0 || managed.pendingElicitations.size > 0) continue;
      if (this.db.getLatestPendingRequest(threadId)) continue;
      const hasRunningTool = [...managed.activeTurn.toolCalls.values()].some(
        (call) => call.status === "running",
      );
      if (hasRunningTool && !managed.activeTurn.promptCompleted) continue;
      this.forceSettleStalledTurn(managed);
    }
    this.enforceIdleSessionCap();
  }

  /** 卡住的回合：取消 ACP 侧请求、回收卡死进程，提交已有文本并标成 error。 */
  private forceSettleStalledTurn(managed: ManagedAgySession): void {
    const threadId = managed.threadId;
    const message = "这个回合长时间没有任何输出，已自动结束（可能是 provider 异常）";
    console.warn(`[AgySessionManager] 收尾卡住的回合 ${threadId}`);
    managed.settledExternally = true;
    this.clearPendingPermissions(managed);
    if (managed.sessionId) {
      if (managed.runtime) managed.runtime.cancel(managed.sessionId);
      else managed.proc.notify("session/cancel", { sessionId: managed.sessionId });
    }
    this.finishTurn(managed, null, message);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, { status: "error", lastError: message });
    this.broadcastShellSnapshot();
    this.emitSettled(threadId, "failed", message);
    managed.queue.length = 0;
    // 立即退出卡死进程，确保下一轮走 session/resume 在干净子进程上执行。
    if (this.sessions.get(threadId) === managed) {
      this.sessions.delete(threadId);
    }
    this.forceKillProcessAndTempDir(managed);
  }

  private forceKillProcessAndTempDir(managed: ManagedAgySession): void {
    try {
      managed.proc.kill();
    } catch {
      /* already gone */
    }
    this.managedRuntime.removeProcessTempDir(managed.processTempDir);
  }

  private onNotification(managed: ManagedAgySession, method: string, params: unknown): void {
    if (this.sessions.get(managed.threadId) !== managed) return;
    if (method !== "session/update") return;
    // 忽略 `session/load` 回放的历史通知，避免旧消息/旧工具/旧用量覆写当前线程状态。
    if (isReplaySessionUpdate(params)) return;
    const updateSessionId = readSessionUpdateSessionId(params);
    if (updateSessionId && managed.sessionId && updateSessionId !== managed.sessionId) return;
    const update = (params as { update?: Record<string, unknown> })?.update;
    if (!update) return;
    const kind = update.sessionUpdate as string | undefined;
    // 仅在有效进展通知时刷新活跃时间，避免被动元信息（usage_update / session_info_update 等）掩盖卡死回合。
    if (
      kind !== "usage_update" &&
      kind !== "session_info_update" &&
      kind !== "available_commands_update"
    ) {
      managed.lastActivityAt = Date.now();
    }
    // 会话尚未完成 new/resume/load 握手前（sessionId === null 且无活跃回合），仅采纳配置与命令快照，
    // 屏蔽 `session/load` 期间不带 isReplay 标记的历史状态回放。
    if (
      !managed.sessionId &&
      !managed.activeTurn &&
      kind !== "available_commands_update" &&
      kind !== "config_option_update" &&
      kind !== "current_mode_update"
    ) {
      return;
    }
    const turn = managed.activeTurn;

    if (kind === "agent_message_chunk") {
      const acpMsgId = readSessionUpdateMessageId(params);
      if (turn && acpMsgId) {
        turn.acpMessageId = acpMsgId;
      }
      const text = chunkText(update.content);
      if (turn && text) {
        if (turn.needsParagraphBreak) {
          turn.needsParagraphBreak = false;
          if (turn.text.length > 0 && !turn.text.endsWith("\n\n")) {
            turn.text += turn.text.endsWith("\n") ? "\n" : "\n\n";
          }
        }
        turn.text += text;
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (kind === "agent_thought_chunk") {
      const acpMsgId = readSessionUpdateMessageId(params);
      if (turn && acpMsgId) {
        turn.acpMessageId = acpMsgId;
      }
      const text = chunkText(update.content);
      if (turn && text) {
        if (turn.needsThinkingBreak) {
          turn.needsThinkingBreak = false;
          if (turn.thinking.length > 0) {
            turn.thinking += "\n\n---\n\n";
          }
        }
        turn.thinking += text;
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (kind === "tool_call" || kind === "tool_call_update") {
      if (!turn) return;
      const shouldFlushUrgently = this.upsertToolCall(managed, turn, update as AcpToolCall);
      if (shouldFlushUrgently) {
        if (turn.toolCalls.size <= 1 || turn.promptCompleted) {
          this.flushStream(managed);
        } else {
          this.scheduleStreamFlush(managed, TOOL_BURST_FLUSH_INTERVAL_MS);
        }
      } else {
        this.scheduleStreamFlush(managed);
      }
      this.finishPromptWhenReady(managed);
      return;
    }

    if (kind === "config_option_update") {
      const options = (update.configOptions as readonly AcpConfigOption[] | undefined) ?? [];
      if (options.length > 0) {
        managed.configGen = (managed.configGen ?? 0) + 1;
        managed.configOptions = options;
      }
      const modelOption = options.find((option) => option.id === "model" || option.category === "model");
      const modelChoices = flattenAcpConfigOptionChoices(modelOption);
      if (modelChoices.length > 0) {
        this.modelCache = {
          at: Date.now(),
          models: modelChoices.map((entry) => ({
            modelId: entry.value,
            name: entry.name ?? entry.value,
          })),
        };
      }
      const modeOption = options.find((option) => option.category === "mode" || option.id === "mode");
      const modeChoices = flattenAcpConfigOptionChoices(modeOption);
      if (modeChoices.length > 0 && managed.availableModes.length === 0) {
        managed.availableModes = modeChoices.map((choice) => ({
          id: choice.value,
          name: choice.name ?? choice.value,
          ...(choice.description ? { description: choice.description } : {}),
        }));
      }
      const model = modelOption?.currentValue;
      let shouldBroadcast = false;
      if (model && model !== managed.modelId) {
        managed.modelId = model;
        // 握手完成前（sessionId === null）不把冷恢复默认值写库，避免覆盖 applySavedSelections 待恢复的设置。
        if (managed.sessionId) {
          this.db.updateThread(managed.threadId, { modelId: model, provider: "agy" });
          shouldBroadcast = true;
        }
      }
      this.cacheModelThinkingLevels(managed.modelId, managed.configOptions);
      const thought = options.find(
        (option) => option.category === "thought_level" || option.id === "thought_level",
      )?.currentValue;
      if (managed.sessionId && thought && VALID_THINKING_LEVELS.has(thought)) {
        this.db.updateThread(managed.threadId, { thinkingLevel: thought as ThinkingLevel });
        shouldBroadcast = true;
      }
      const modeFromConfig = modeOption?.currentValue;
      if (modeFromConfig && modeFromConfig !== managed.currentModeId) {
        managed.currentModeId = modeFromConfig;
        const keepVirtualYolo = modeFromConfig === "default" && managed.permission === "auto";
        if (managed.sessionId && modeFromConfig !== "plan" && !keepVirtualYolo) {
          this.db.updateThread(managed.threadId, { agyMode: modeFromConfig });
          shouldBroadcast = true;
        }
      }
      if (shouldBroadcast) {
        this.broadcastShellSnapshot();
      }
      return;
    }

    if (kind === "available_commands_update") {
      const rawList = (update.availableCommands as readonly { name?: unknown; description?: unknown }[] | undefined) ?? [];
      const parsed = normalizeAgyAvailableCommands(rawList);
      if (parsed.length > 0) {
        this.cachedCommands = parsed;
      }
      return;
    }

    if (kind === "current_mode_update") {
      const modeId = update.currentModeId;
      if (typeof modeId === "string" && modeId) {
        const changed = managed.currentModeId !== modeId;
        managed.currentModeId = modeId;
        const keepVirtualYolo = modeId === "default" && managed.permission === "auto";
        if (managed.sessionId && modeId !== "plan" && !keepVirtualYolo) {
          this.db.updateThread(managed.threadId, { agyMode: modeId });
          if (changed) this.broadcastShellSnapshot();
        }
      }
      return;
    }

    if (kind === "usage_update") {
      const prev = this.db.getContextStats(managed.threadId);
      const nextUsed = Number(update.used ?? (turn ? turn.contextUsed : prev.contextTokens));
      const nextWindow = Number(update.size ?? (turn ? turn.contextWindow : 0));
      const safeUsed = Number.isFinite(nextUsed) && nextUsed >= 0 ? nextUsed : prev.contextTokens;
      const runtimeWindow = Number.isFinite(nextWindow) && nextWindow > 0 ? nextWindow : 0;
      const rawTurnUsage = (
        update._meta as { antigravity?: { turnUsage?: Readonly<Record<string, unknown>> } } | undefined
      )?.antigravity?.turnUsage;
      let hasTurnUsage = false;
      if (turn && rawTurnUsage && typeof rawTurnUsage === "object") {
        const inp = Number(rawTurnUsage.inputTokens ?? 0);
        const cached = Number(rawTurnUsage.cachedReadTokens ?? 0);
        const out = Number(rawTurnUsage.outputTokens ?? 0) + Number(rawTurnUsage.thoughtTokens ?? 0);
        if (inp > 0 || cached > 0 || out > 0) {
          hasTurnUsage = true;
          turn.usage = { inputTokens: inp, cachedTokens: cached, outputTokens: out, costUsd: 0 };
        }
      }
      // agy acp 在冷恢复或执行 /usage 等零模型消耗指令时会推送 used=0；不应用 0 覆盖已有实测上下文
      const effectiveUsed = safeUsed > 0 || hasTurnUsage ? safeUsed : prev.contextTokens;
      const resolved = resolveEffectiveContextWindow({
        modelId: managed.modelId,
        engine: "agy",
        runtimeWindow,
        persistedWindow: prev.contextWindow,
        usedTokens: effectiveUsed,
      });
      if (turn) {
        if (effectiveUsed > 0) turn.contextUsed = effectiveUsed;
        if (resolved.contextWindow > 0) turn.contextWindow = resolved.contextWindow;
      }
      if (resolved.contextWindow > 0) {
        const nextStats = {
          ...prev,
          contextTokens: effectiveUsed,
          contextWindow: resolved.contextWindow,
          contextWindowSource: resolved.source,
          contextPercent: Math.min(100, Math.round((effectiveUsed / resolved.contextWindow) * 1000) / 10),
          cacheTtlMs: defaultPromptCacheTtlMs("agy", managed.modelId),
        };
        this.db.setContextStats(managed.threadId, nextStats);
        this.bus.broadcastThread(managed.threadId, {
          type: "context.updated",
          payload: { threadId: managed.threadId, contextStats: nextStats },
        });
      }
      return;
    }

    if (kind === "session_info_update") {
      // agy 1.6.3 原生自动标题（同语言短句摘要）：用户未手动改名时采纳，
      // 可自然覆盖首句截断的临时占位标题，但绝不覆盖用户手动改过的名字。
      const title = typeof update.title === "string" ? update.title.trim() : "";
      if (title && !this.db.isThreadTitleLocked(managed.threadId)) {
        const summary = this.db.getThreadSummary(managed.threadId);
        if (summary && summary.title !== title) {
          this.db.updateThread(managed.threadId, { title: title.slice(0, 200) });
          this.broadcastShellSnapshot();
        }
      }
      return;
    }

    if (kind === "compaction_summary_chunk") {
      const text = chunkText(update.content ?? update.text);
      if (text) {
        managed.compactionSummaryBuffer = `${managed.compactionSummaryBuffer ?? ""}${text}`.slice(-2_000);
      }
      return;
    }

    if (kind === "compaction_update") {
      const rawPhase = String(update.status ?? update.phase ?? update.state ?? "")
        .trim()
        .toLowerCase();
      if (rawPhase === "started" || rawPhase === "in_progress" || rawPhase === "running" || rawPhase === "pending") {
        managed.compactionSummaryBuffer = "";
        this.db.updateThread(managed.threadId, { isCompacting: true });
        this.broadcastShellSnapshot();
        return;
      }
      if (rawPhase === "completed" || rawPhase === "done" || rawPhase === "finished" || rawPhase === "succeeded") {
        const prevStats = this.db.getContextStats(managed.threadId);
        const payloadBefore =
          typeof update.tokensBefore === "number" && Number.isFinite(update.tokensBefore) && update.tokensBefore > 0
            ? Math.round(update.tokensBefore)
            : null;
        const fallbackBefore =
          turn && turn.contextUsed > 0
            ? Math.round(turn.contextUsed)
            : prevStats.contextTokens > 0
              ? Math.round(prevStats.contextTokens)
              : null;
        const before = payloadBefore ?? fallbackBefore;
        const after =
          typeof update.tokensAfter === "number" && Number.isFinite(update.tokensAfter) && update.tokensAfter >= 0
            ? Math.round(update.tokensAfter)
            : null;
        const tokenDetail =
          before !== null && after !== null
            ? `（${before.toLocaleString()} → ${after.toLocaleString()} tokens）`
            : before !== null
              ? `（压缩前 ${before.toLocaleString()} tokens）`
              : after !== null
                ? `（压缩后 ${after.toLocaleString()} tokens）`
                : "";
        const inlineSummary = Array.isArray(update.summary)
          ? update.summary.map((item) => chunkText(item)).filter(Boolean).join("")
          : chunkText(update.summary);
        const summaryNote = (managed.compactionSummaryBuffer || inlineSummary || "").trim();
        managed.compactionSummaryBuffer = "";

        // 参照 t3code：压缩完成瞬间立刻刷新上下文进度环（有 tokensAfter 用压缩后值，否则归零等待下轮实测），
        // 同时保留历史累计 Token / 费用与窗口分母。
        const nextContextTokens = after ?? 0;
        const nextContextPercent =
          prevStats.contextWindow > 0
            ? Math.min(100, Math.round((nextContextTokens / prevStats.contextWindow) * 1000) / 10)
            : 0;
        const nextStats = {
          ...prevStats,
          contextTokens: nextContextTokens,
          contextPercent: nextContextPercent,
        };
        if (turn) {
          turn.contextUsed = nextContextTokens;
        }
        this.db.setContextStats(managed.threadId, nextStats);

        const sysMsg: ThreadMessage = {
          id: crypto.randomUUID(),
          threadId: managed.threadId,
          role: "system",
          text: summaryNote
            ? `上下文已自动压缩${tokenDetail}：${summaryNote.slice(0, 160)}`
            : `上下文已自动压缩${tokenDetail}`,
          thinking: null,
          toolCalls: [],
          attachments: [],
          usage: null,
          createdAt: new Date().toISOString(),
        };
        this.db.updateThread(managed.threadId, { isCompacting: false });
        this.db.appendMessage(sysMsg);
        this.bus.broadcastThread(managed.threadId, {
          type: "context.updated",
          payload: { threadId: managed.threadId, contextStats: nextStats },
        });
        this.bus.broadcastThread(managed.threadId, {
          type: "message.committed",
          payload: { threadId: managed.threadId, message: sysMsg },
        });
        this.broadcastShellSnapshot();
        return;
      }
      if (rawPhase === "failed" || rawPhase === "error" || rawPhase === "cancelled") {
        managed.compactionSummaryBuffer = "";
        const errDetail = typeof update.error === "string" ? update.error.trim() : "";
        if (errDetail) {
          console.warn(`[AgySessionManager] compaction_update ${rawPhase}: ${errDetail}`);
        }
        this.db.updateThread(managed.threadId, {
          isCompacting: false,
          ...(errDetail ? { lastError: `自动压缩失败：${errDetail.slice(0, 200)}` } : {}),
        });
        this.broadcastShellSnapshot();
      }
      return;
    }

    if (kind === "plan" && turn) {
      // ACP 的 plan 条目直接映射成 Todo 卡片，保留原生 5 态语义。
      const entries = (update.entries as readonly { content?: string; status?: string; description?: string }[]) ?? [];
      if (entries.length > 0) {
        const todos: TodoItem[] = entries.map((entry, index) => ({
          id: index + 1,
          subject: (entry.content ?? "").trim(),
          description: typeof entry.description === "string" ? entry.description.trim() : "",
          activeForm: (entry.content ?? "").trim(),
          status: planStatus(entry.status),
        })).filter((item) => item.subject.length > 0);
        if (todos.length > 0) {
          this.applyAgyTodos(managed.threadId, todos);
        }
      }
    }
  }

  private async onAgentRequest(
    managed: ManagedAgySession,
    method: string,
    params: unknown,
  ): Promise<unknown> {
    // Agent → Client 的请求同样是活性证据（权限卡片 / 原生提问期间不该被收尾）。
    managed.lastActivityAt = Date.now();

    if (
      method === "elicitation/create" ||
      method === "session/elicitation" ||
      method === "_session/elicitation"
    ) {
      return this.handleElicitationRequest(managed, params, method !== "elicitation/create");
    }
    if (method !== "session/request_permission") {
      throw new AcpJsonRpcError(-32601, `Unsupported ACP client method: ${method}`);
    }
    const payload = params as {
      toolCall?: AcpToolCall;
      options?: readonly {
        optionId?: string;
        name?: string;
        kind?: string;
        _meta?: Readonly<Record<string, unknown>>;
      }[];
      _meta?: Readonly<Record<string, unknown>>;
    };
    // ACP 允许 session/request_permission 仅凭 toolCallId 引用先前推送的 tool_call 而省略 kind/title/rawInput，
    // 这里合并已追踪的 tool_call 元数据，避免 accept-edits 判断和风险分级漏判。
    const trackedTool = payload.toolCall?.toolCallId
      ? managed.activeTurn?.toolRawMeta?.get(payload.toolCall.toolCallId)
      : undefined;
    const mergedToolCall: AcpToolCall | undefined = payload.toolCall || trackedTool
      ? {
          ...trackedTool,
          ...payload.toolCall,
          kind: payload.toolCall?.kind ?? trackedTool?.kind,
          name: payload.toolCall?.name ?? trackedTool?.name,
          title: payload.toolCall?.title ?? trackedTool?.title,
          locations: payload.toolCall?.locations ?? trackedTool?.locations,
          rawInput: payload.toolCall?.rawInput !== undefined ? payload.toolCall.rawInput : trackedTool?.rawInput,
          _meta: payload.toolCall?._meta ?? trackedTool?._meta,
        }
      : undefined;
    const options = parsePermissionOptions(payload.options);

    const allowOption =
      options.find((option) => option.kind === "allow_once") ??
      options.find((option) => option.kind === "allow_always") ??
      options.find((option) => /allow|approve/i.test(option.name));
    const hasRejectKind = options.some(
      (option) =>
        option.kind === "reject_once" ||
        option.kind === "reject_always" ||
        /deny|reject/i.test(option.name),
    );

    // agy 把「原生提问」也塞进 request_permission：toolCallId 以 interaction_ 开头，
    // 或者工具名为 ask_question，或者候选项不含 allow/reject 权限语义，绝不走自动批准/误取消。
    const isQuestion =
      (mergedToolCall?.toolCallId ?? "").startsWith("interaction_") ||
      (mergedToolCall?.name ?? "").toLowerCase() === "ask_question" ||
      (options.length > 0 && !allowOption && !hasRejectKind);

    const autoReview = isQuestion ? null : parseAcpAutoReview(payload, mergedToolCall);

    if (
      shouldAutoApproveAgyPermission({
        permission: managed.permission,
        globalAutoApprove: this.config.agyAutoApprove,
        currentModeId: managed.currentModeId,
        isQuestion,
        toolKind: mergedToolCall?.kind,
        autoReview,
      })
    ) {
      if (!allowOption) {
        return { outcome: { outcome: "cancelled" } };
      }
      return { outcome: { outcome: "selected", optionId: allowOption.optionId } };
    }

    const risk = classifyAgyPermissionRisk(mergedToolCall, autoReview);
    const riskPrefix = isQuestion
      ? ""
      : risk.bypassedSandbox
        ? "[高危·突破沙箱] "
        : risk.riskLevel === "danger"
          ? "[高危] "
          : risk.riskLevel === "safe"
            ? "[安全] "
            : "";

    // 手机端批准之前先记录下来，App 里就是一个待确认卡片。
    const requestId = crypto.randomUUID();
    const requestMethod = isQuestion && options.length > 0 ? "select" : "confirm";
    const requestTitle = `${riskPrefix}${mergedToolCall?.title ?? mergedToolCall?.name ?? "Antigravity 请求权限"}`;
    const sanitizedInput = mergedToolCall?.rawInput !== undefined
      ? sanitizeAgyToolPayload(mergedToolCall.rawInput, { maxNodes: 64, maxTotalText: 2_000, stringLimit: 600 })
      : undefined;
    const baseMessage = risk.summary
      ? risk.summary.slice(0, 500)
      : typeof sanitizedInput === "object" && sanitizedInput !== null
        ? JSON.stringify(sanitizedInput).slice(0, 400)
        : null;
    const securityWarnings = isQuestion ? [] : extractAgySecurityWarnings(options);
    const warningSuffix =
      securityWarnings.length > 0
        ? securityWarnings.map((w) => `[安全提示] ${w}`).join("\n")
        : null;
    const requestMessage = [baseMessage, warningSuffix].filter(Boolean).join("\n") || null;
    const pendingReq: PendingUiRequest = {
      id: requestId,
      threadId: managed.threadId,
      method: requestMethod,
      title: requestTitle,
      message: requestMessage,
      options: options.map((option) => option.name),
      ...(autoReview ? { autoReview } : {}),
      placeholder: null,
      prefill: null,
      createdAt: new Date().toISOString(),
    };
    const hadActivePrompt =
      managed.pendingPermissions.size > 0 || managed.pendingElicitations.size > 0;
    this.db.savePendingRequest(pendingReq);
    this.db.updateThread(managed.threadId, { status: "waiting" });
    if (!hadActivePrompt) {
      this.bus.broadcastThread(managed.threadId, {
        type: "ui.request",
        payload: { threadId: managed.threadId, request: pendingReq },
      });
    }
    this.broadcastShellSnapshot();
    const waitSummary = this.db.getThreadSummary(managed.threadId);
    if (!hadActivePrompt && waitSummary) {
      const notifyParts = [
        requestTitle,
        autoReview?.reason ? `（${autoReview.reason}）` : "",
        requestMessage ? `：${requestMessage}` : "",
      ].filter(Boolean);
      this.bus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId: managed.threadId,
          kind: "needs-input",
          title: waitSummary.title,
          body: notifyParts.join("").slice(0, 200),
          requestId,
          requestMethod,
        },
      });
    }

    return new Promise<unknown>((resolve) => {
      const timer = setTimeout(() => {
        managed.pendingPermissions.delete(requestId);
        this.db.deletePendingRequest(requestId);
        this.advancePendingUiRequest(managed, {
          updateStatusOnEmpty: Boolean(managed.activeTurn),
        });
        if (isQuestion || options.length === 0) {
          resolve({ outcome: { outcome: "cancelled" } });
          return;
        }
        const deny =
          options.find((option) => option.kind === "reject_once") ??
          options.find((option) => /deny|cancel|reject/i.test(option.name));
        if (!deny) {
          resolve({ outcome: { outcome: "cancelled" } });
          return;
        }
        resolve({ outcome: { outcome: "selected", optionId: deny.optionId } });
      }, PERMISSION_TIMEOUT_MS);
      managed.pendingPermissions.set(
        requestId,
        { requestId, options, isQuestion, resolve, timer },
      );
    });
  }

  private handleElicitationRequest(
    managed: ManagedAgySession,
    params: unknown,
    v1Wrapped = false,
  ): Promise<unknown> {
    const parsed = parseElicitationRequest(params);
    if (parsed.mode !== "form") {
      // 当前端仅支持 form 模式 elicitation，url 等其它模式按 ACP 规范直接 decline。
      return Promise.resolve(v1Wrapped ? { action: { action: "decline" } } : { action: "decline" });
    }
    if (parsed.missingRequiredFieldIds.length > 0) {
      console.warn(
        `[AgySessionManager] elicitation 包含无法渲染的必填字段 (${parsed.missingRequiredFieldIds.join(",")})，直接 decline 避免提交残缺表单`,
      );
      return Promise.resolve(v1Wrapped ? { action: { action: "decline" } } : { action: "decline" });
    }
    const requestId = crypto.randomUUID();
    const pendingReq: PendingUiRequest = {
      id: requestId,
      threadId: managed.threadId,
      method: parsed.fields.length > 0 ? "form" : "input",
      title: parsed.title,
      message: parsed.message,
      options: parsed.legacyOptions,
      ...(parsed.fields.length > 0 ? { fields: parsed.fields } : {}),
      placeholder: parsed.fields.length === 0 ? "请输入你的回答…" : null,
      prefill: null,
      createdAt: new Date().toISOString(),
    };
    const hadActivePrompt =
      managed.pendingPermissions.size > 0 || managed.pendingElicitations.size > 0;
    this.db.savePendingRequest(pendingReq);
    this.db.updateThread(managed.threadId, { status: "waiting" });
    if (!hadActivePrompt) {
      this.bus.broadcastThread(managed.threadId, {
        type: "ui.request",
        payload: { threadId: managed.threadId, request: pendingReq },
      });
    }
    this.broadcastShellSnapshot();
    const waitSummary = this.db.getThreadSummary(managed.threadId);
    if (!hadActivePrompt && waitSummary) {
      this.bus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId: managed.threadId,
          kind: "needs-input",
          title: waitSummary.title,
          body: parsed.message ? `${parsed.title}：${parsed.message}`.slice(0, 200) : parsed.title,
          requestId,
          requestMethod: pendingReq.method,
        },
      });
    }

    return new Promise<unknown>((resolve) => {
      const timer = setTimeout(() => {
        managed.pendingElicitations.delete(requestId);
        this.db.deletePendingRequest(requestId);
        this.advancePendingUiRequest(managed, {
          updateStatusOnEmpty: Boolean(managed.activeTurn),
        });
        resolve(v1Wrapped ? { action: { action: "cancel" } } : { action: "cancel" });
      }, PERMISSION_TIMEOUT_MS);
      managed.pendingElicitations.set(requestId, {
        requestId,
        fields: parsed.fields,
        numericFieldIds: parsed.numericFieldIds,
        integerFieldIds: parsed.integerFieldIds,
        arrayBounds: parsed.arrayBounds,
        v1Wrapped,
        resolve,
        timer,
      });
    });
  }

  private finishTurn(
    managed: ManagedAgySession,
    usage: Record<string, number> | null,
    errorMessage: string | null,
  ): void {
    this.clearStreamFlushTimer(managed);
    const turn = managed.activeTurn;
    if (!turn) return;
    (managed as { activeTurn: ActiveTurn | null }).activeTurn = null;

    const rawText = turn.text.trim();
    const extractedArtifacts = extractInlineArtifactsFromMessage({
      text: rawText,
      db: this.db,
      bus: this.bus,
      threadId: managed.threadId,
      workspaceCwd: managed.cwd,
    });
    const extractedBrain = extractBrainArtifactsFromMessage({
      text: extractedArtifacts.text,
      db: this.db,
      bus: this.bus,
      threadId: managed.threadId,
      workspaceCwd: managed.cwd,
    });
    const text = extractedBrain.text;
    const thinking = turn.thinking.trim();
    const toolCalls = [...turn.toolCalls.values()];
    const cachedWriteTokens = usage ? Number(usage.cachedWriteTokens ?? 0) : 0;
    const thoughtTokens = usage ? Number(usage.thoughtTokens ?? 0) : 0;
    const usageRecord = usage
      ? {
          inputTokens: Number(usage.inputTokens ?? 0) + cachedWriteTokens,
          cachedTokens: Number(usage.cachedReadTokens ?? 0),
          outputTokens: Number(usage.outputTokens ?? 0) + thoughtTokens,
          costUsd: 0,
        }
      : turn.usage;

    const nowMs = Date.now();
    const nowIso = new Date(nowMs).toISOString();
    const cacheAnchorIso = resolvePromptCacheAnchorIso({
      requestStartedAtMs: turn.lastRequestStartedAt,
      turnStartedAtMs: turn.startedAt,
      finishedAtMs: nowMs,
    });
    const prevStatsBeforeTurn = this.db.getContextStats(managed.threadId);
    const isUsageReport = isAgyAcpUsageMarkdown(text);
    const calibratedText = isUsageReport
      ? (() => {
          const snapshotUsed = turn.contextUsed > 0 ? turn.contextUsed : prevStatsBeforeTurn.contextTokens;
          const resolvedWindow = resolveEffectiveContextWindow({
            modelId: managed.modelId,
            engine: "agy",
            runtimeWindow: turn.contextWindow > 0 ? turn.contextWindow : 0,
            persistedWindow: prevStatsBeforeTurn.contextWindow,
            usedTokens: snapshotUsed,
          });
          const cumulativeTokens =
            prevStatsBeforeTurn.totalInputTokens +
            prevStatsBeforeTurn.totalCachedTokens +
            prevStatsBeforeTurn.totalOutputTokens;
          return calibrateAgyUsageMarkdown(text, {
            contextTokens: snapshotUsed,
            effectiveContextWindow: resolvedWindow.contextWindow,
            cumulativeTokens,
          });
        })()
      : text;

    const committed: ThreadMessage = {
      id: turn.messageId,
      threadId: managed.threadId,
      role: "assistant",
      text: calibratedText || (errorMessage ? `⚠️ ${errorMessage}` : ""),
      thinking: thinking || null,
      toolCalls,
      attachments: [],
      usage: usageRecord,
      createdAt: nowIso,
      ...(turn.acpMessageId ? { acpMessageId: turn.acpMessageId } : {}),
    };

    if (committed.text || committed.thinking || committed.toolCalls.length > 0) {
      this.db.appendMessage(committed);
      if (calibratedText) this.db.updateThread(managed.threadId, { latestAssistantPreview: calibratedText.slice(0, 120) });
      this.bus.broadcastThread(managed.threadId, {
        type: "message.committed",
        payload: { threadId: managed.threadId, message: committed },
      });
      if (managed.accountId && calibratedText.includes("### Quota")) {
        const synced = this.quota.recordAcpUsageMarkdown(managed.accountId, calibratedText);
        if (synced) {
          this.syncHealthFromQuotas([synced]);
        }
      }
    }

    const isZeroModelUsageReport = isUsageReport && !usageRecord;
    if (!isZeroModelUsageReport && (usageRecord || turn.contextWindow > 0)) {
      const inputTokens = usageRecord?.inputTokens ?? turn.contextUsed;
      const cachedTokens = usageRecord?.cachedTokens ?? 0;
      const outputTokens = usageRecord?.outputTokens ?? 0;
      const contextTokens =
        turn.contextUsed > 0
          ? turn.contextUsed
          : inputTokens + cachedTokens > 0
            ? inputTokens + cachedTokens
            : prevStatsBeforeTurn.contextTokens;
      const resolvedWindow = resolveEffectiveContextWindow({
        modelId: managed.modelId,
        engine: "agy",
        runtimeWindow: turn.contextWindow > 0 ? turn.contextWindow : 0,
        persistedWindow: prevStatsBeforeTurn.contextWindow,
        usedTokens: contextTokens,
      });
      const contextWindow = resolvedWindow.contextWindow;
      const totalInputTokens = prevStatsBeforeTurn.totalInputTokens + inputTokens;
      const totalCachedTokens = prevStatsBeforeTurn.totalCachedTokens + cachedTokens;
      const totalOutputTokens = prevStatsBeforeTurn.totalOutputTokens + outputTokens;
      const nextStats = {
        ...prevStatsBeforeTurn,
        contextTokens,
        contextWindow,
        contextWindowSource: resolvedWindow.source,
        contextPercent:
          contextWindow > 0 ? Math.min(100, Math.round((contextTokens / contextWindow) * 1000) / 10) : 0,
        turnInputTokens: inputTokens,
        turnCachedTokens: cachedTokens,
        turnCacheHitRate:
          inputTokens + cachedTokens > 0
            ? Math.round((cachedTokens / (inputTokens + cachedTokens)) * 1000) / 10
            : 0,
        totalInputTokens,
        totalCachedTokens,
        totalOutputTokens,
        cumulativeCacheHitRate:
          totalInputTokens + totalCachedTokens > 0
            ? Math.round((totalCachedTokens / (totalInputTokens + totalCachedTokens)) * 1000) / 10
            : 0,
        totalCostUsd: prevStatsBeforeTurn.totalCostUsd + (usageRecord?.costUsd ?? 0),
        lastRequestAt: cacheAnchorIso,
        cacheTtlMs: defaultPromptCacheTtlMs("agy", managed.modelId),
      };
      this.db.setContextStats(managed.threadId, nextStats);
      this.bus.broadcastThread(managed.threadId, {
        type: "context.updated",
        payload: { threadId: managed.threadId, contextStats: nextStats },
      });
    }

    if (
      !isZeroModelUsageReport &&
      managed.sessionId &&
      (committed.text || committed.thinking || committed.toolCalls.length > 0)
    ) {
      void this.enrichTurnTelemetryFromLocalDb(
        managed,
        committed.id,
        prevStatsBeforeTurn,
        turn.contextUsed,
        turn.contextWindow,
        nowIso,
        turn.startedAt,
        turn.lastRequestStartedAt ?? turn.startedAt,
      );
    }

    this.bus.broadcastThread(managed.threadId, {
      type: "stream.delta",
      payload: { threadId: managed.threadId, liveStream: null },
    });

    // 若本回合涉及子代理活动且当前已无运行中子代理，立刻按 LRU 上限清扫其余空闲进程，无需苦等 60 秒轮询
    if (managed.hasSubagentActivity && !this.hasLiveSubagents(managed)) {
      this.enforceIdleSessionCap(managed.threadId);
    }
  }

  /**
   * 异步读取 agy 本地 `conversations/<sessionId>.db` 的最新一步遥测（零网络请求）：
   * 补齐真实缓存读、思考/正文输出拆分、首字延迟、输出速率与 5 维上下文明细，
   * 并回写该条 assistant 消息的 `usage_json` 以纳入全局用量统计。
   */
  private async enrichTurnTelemetryFromLocalDb(
    managed: ManagedAgySession,
    messageId: string,
    prevStatsBeforeTurn: ReturnType<KeyCodeDatabase["getContextStats"]>,
    turnContextUsed: number,
    turnContextWindow: number,
    finishedAtIso: string,
    turnStartedAtMs?: number,
    lastRequestStartedAtMs?: number,
  ): Promise<void> {
    const sessionId = managed.sessionId;
    if (!sessionId) return;
    const homePath = this.resolveManagedHomePath(managed);

    let telemetry = await readLatestAgyStepTelemetry(homePath, sessionId, managed.profileDir);
    if (!telemetry) {
      await new Promise((resolve) => setTimeout(resolve, 350));
      telemetry = await readLatestAgyStepTelemetry(homePath, sessionId, managed.profileDir);
    }

    // 同步检测 agy 内部自主触发的 `step_type = 23` 压缩步（agy 1.6.3 不发送 ACP compaction_update 事件）。
    if (managed.lastSeenCompactionStepIdx === undefined) {
      const existing = await readLatestAgyCompactionInfo(homePath, sessionId, managed.profileDir);
      managed.lastSeenCompactionStepIdx = existing?.stepIndex ?? -1;
    } else {
      const newCompaction = await readLatestAgyCompactionInfo(
        homePath,
        sessionId,
        managed.profileDir,
        managed.lastSeenCompactionStepIdx,
      );
      if (newCompaction) {
        managed.lastSeenCompactionStepIdx = newCompaction.stepIndex;
        const sysMsg: ThreadMessage = {
          id: crypto.randomUUID(),
          threadId: managed.threadId,
          role: "system",
          text: formatAgyCompactionSystemText({
            isAuto: true,
            tokensBefore: newCompaction.tokensBefore,
            tokensAfter: newCompaction.tokensAfter,
            summaryExcerpt: newCompaction.summaryExcerpt,
          }),
          thinking: null,
          toolCalls: [],
          attachments: [],
          usage: null,
          createdAt: new Date().toISOString(),
        };
        this.db.appendMessage(sysMsg);
        this.bus.broadcastThread(managed.threadId, {
          type: "message.committed",
          payload: { threadId: managed.threadId, message: sysMsg },
        });
      }
    }

    const latest = this.db.getContextStats(managed.threadId);
    const contextTokens =
      turnContextUsed > 0
        ? turnContextUsed
        : telemetry && telemetry.estimatedContextUsed > 0
          ? telemetry.estimatedContextUsed
          : telemetry
            ? telemetry.inputTokens + telemetry.cacheReadTokens
            : latest.contextTokens;

    // 优先采用本地 gen_metadata.maxContextTokens（如 Gemini 4 = 512K、Claude 5.5 = 840K）作为真实有效上下文容量
    const resolvedWindow = resolveEffectiveContextWindow({
      modelId: managed.modelId ?? telemetry?.model,
      engine: "agy",
      effectiveWindow: telemetry && telemetry.maxContextTokens > 0 ? telemetry.maxContextTokens : 0,
      runtimeWindow: turnContextWindow > 0 ? turnContextWindow : 0,
      persistedWindow: latest.contextWindow,
      usedTokens: contextTokens,
    });
    const contextWindow = resolvedWindow.contextWindow;

    const breakdown =
      telemetry && telemetry.breakdown.length > 0
        ? telemetry.breakdown
        : contextTokens > 0
          ? estimateContextBreakdownFromMessages(
              this.db.listMessagesTail(managed.threadId, 40).map((m) => ({
                role: m.role,
                text: m.text,
                thinking: m.thinking,
                toolCalls: m.toolCalls.map((tc) => ({
                  argsPreview: tc.argsJson,
                  resultPreview: tc.resultText ?? "",
                })),
              })),
              contextTokens,
            )
          : (latest.breakdown ?? []);
    const breakdownSource: "measured" | "estimated" | null =
      telemetry && telemetry.breakdown.length > 0
        ? "measured"
        : breakdown.length > 0
          ? "estimated"
          : (latest.breakdownSource ?? null);

    if (!telemetry) {
      if (breakdown.length > 0) {
        const updated = {
          ...latest,
          contextTokens,
          contextWindow,
          contextWindowSource: resolvedWindow.source,
          contextPercent:
            contextWindow > 0 ? Math.min(100, Math.round((contextTokens / contextWindow) * 1000) / 10) : 0,
          breakdownSource,
          breakdown,
        };
        this.db.setContextStats(managed.threadId, updated);
        this.bus.broadcastThread(managed.threadId, {
          type: "context.updated",
          payload: { threadId: managed.threadId, contextStats: updated },
        });
      }
      return;
    }

    const inputTokens = telemetry.inputTokens;
    const cachedTokens = telemetry.cacheReadTokens;
    const outputTokens = telemetry.outputTokens;
    const thinkingTokens = telemetry.thinkingTokens;
    const responseTokens = telemetry.responseTokens;

    this.db.updateMessageUsage(messageId, {
      inputTokens,
      cachedTokens,
      outputTokens,
      thinkingTokens,
      responseTokens,
      speedTps: telemetry.speedTps,
      ttftMs: telemetry.ttftMs,
      costUsd: 0,
    });

    const totalInputTokens = prevStatsBeforeTurn.totalInputTokens + inputTokens;
    const totalCachedTokens = prevStatsBeforeTurn.totalCachedTokens + cachedTokens;
    const totalOutputTokens = prevStatsBeforeTurn.totalOutputTokens + outputTokens;
    const totalThinkingTokens = (prevStatsBeforeTurn.totalThinkingTokens ?? 0) + thinkingTokens;
    const turnDenom = inputTokens + cachedTokens;
    const cumDenom = totalInputTokens + totalCachedTokens;

    const finishedAtMs = Date.parse(finishedAtIso);
    const hasStepTiming =
      (telemetry.ttftMs !== null && telemetry.ttftMs > 0) ||
      (telemetry.streamingMs !== null && telemetry.streamingMs > 0);
    const cacheAnchorIso = resolvePromptCacheAnchorIso({
      requestStartedAtMs: hasStepTiming ? null : (lastRequestStartedAtMs ?? null),
      turnStartedAtMs,
      finishedAtMs: Number.isFinite(finishedAtMs) ? finishedAtMs : Date.now(),
      ttftMs: telemetry.ttftMs,
      streamingMs: telemetry.streamingMs,
    });
    const enrichedStats = {
      ...latest,
      contextTokens,
      contextWindow,
      contextWindowSource: resolvedWindow.source,
      contextPercent:
        contextWindow > 0 ? Math.min(100, Math.round((contextTokens / contextWindow) * 1000) / 10) : 0,
      turnInputTokens: inputTokens,
      turnCachedTokens: cachedTokens,
      turnThinkingTokens: thinkingTokens,
      turnResponseTokens: responseTokens,
      turnCacheHitRate: turnDenom > 0 ? Math.round((cachedTokens / turnDenom) * 1000) / 10 : 0,
      totalInputTokens,
      totalCachedTokens,
      totalOutputTokens,
      totalThinkingTokens,
      cumulativeCacheHitRate: cumDenom > 0 ? Math.round((totalCachedTokens / cumDenom) * 1000) / 10 : 0,
      lastRequestAt: cacheAnchorIso,
      cacheTtlMs: defaultPromptCacheTtlMs("agy", managed.modelId ?? telemetry.model),
      lastTurnSpeedTps: telemetry.speedTps,
      lastTurnTtftMs: telemetry.ttftMs,
      breakdownSource,
      breakdown,
    };
    this.db.setContextStats(managed.threadId, enrichedStats);
    this.bus.broadcastThread(managed.threadId, {
      type: "context.updated",
      payload: { threadId: managed.threadId, contextStats: enrichedStats },
    });
  }

  private upsertToolCall(
    managed: ManagedAgySession,
    turn: ActiveTurn,
    call: AcpToolCall,
  ): boolean {
    const toolCallId = call.toolCallId ?? call.title ?? crypto.randomUUID();
    const existing = turn.toolCalls.get(toolCallId);
    const status = toolStatus(call.status);
    const sanitizedInput = sanitizeAgyToolPayload(call.rawInput);
    const sanitizedOutput = sanitizeAgyToolPayload(call.rawOutput);
    const sanitizedContent = Array.isArray(call.content)
      ? (sanitizeAgyToolPayload(call.content, { maxTotalText: 32_000 }) as readonly AcpToolContent[])
      : undefined;

    const toolRawMeta = (turn.toolRawMeta ??= new Map<string, AcpToolCall>());
    const prevRawMeta = toolRawMeta.get(toolCallId);
    toolRawMeta.set(toolCallId, {
      ...prevRawMeta,
      ...call,
      kind: call.kind ?? prevRawMeta?.kind,
      name: call.name ?? prevRawMeta?.name,
      title: call.title ?? prevRawMeta?.title,
      locations: call.locations ?? prevRawMeta?.locations,
      rawInput: call.rawInput !== undefined ? call.rawInput : prevRawMeta?.rawInput,
      _meta: call._meta ?? prevRawMeta?._meta,
    });

    // 趁编辑尚未落盘（pending 或首次出现）读取原文件，为裸片段定位真实行号并缓存 unified diff；
    // 超限/无法安全定位时缓存 null 哨兵，避免后续帧反复重算或退回截断片段。
    const editPatches = (turn.editPatches ??= new Map<string, string | null>());
    const isPreEditFrame =
      call.status === "pending" || (!existing && call.status !== "completed" && call.status !== "failed");
    if (!editPatches.has(toolCallId) && call.rawInput !== undefined) {
      const targetPath =
        extractAgyEditTargetPath(call.rawInput, call.locations) ??
        sanitizedContent?.find((entry) => entry?.type === "diff" && typeof entry.path === "string")?.path;
      if (targetPath) {
        const allowedRoots = [managed.cwd, ...(managed.additionalDirectories ?? [])];
        const patch = buildAgyEditPatch({
          path: targetPath,
          rawInput: call.rawInput,
          locations: call.locations,
          readPreEditFile: isPreEditFrame
            ? (filePath) => readAgyPreEditFile(filePath, allowedRoots)
            : undefined,
        });
        if (patch === AGY_EDIT_DIFF_OMITTED) {
          editPatches.set(toolCallId, null);
        } else if (typeof patch === "string") {
          editPatches.set(toolCallId, patch.length <= TOOL_TEXT_LIMIT ? patch : null);
        }
      }
    }
    const cachedPatchEntry = editPatches.get(toolCallId);
    const cachedPatch = typeof cachedPatchEntry === "string" ? cachedPatchEntry : undefined;
    const isPatchOmitted = cachedPatchEntry === null;
    const enrichedContent = isPatchOmitted
      ? undefined
      : this.enrichToolContentWithEditPatch(sanitizedContent, cachedPatch, call.rawInput, call.locations);
    const contentText = isPatchOmitted
      ? "（编辑内容过大或无法精确定位行号，已省略差异预览）"
      : describeToolContent(enrichedContent);
    const outputText = extractAgyToolOutputText(sanitizedOutput);
    const task = extractAgyTaskMetadata(call);
    if (task?.taskKind === "subagent" || task?.taskKind === "swarm") {
      managed.hasSubagentActivity = true;
    }
    if (!turn.toolStartedAt.has(toolCallId)) {
      turn.toolStartedAt.set(toolCallId, Date.now());
    }
    const startedAt = turn.toolStartedAt.get(toolCallId) ?? Date.now();
    const argsJson =
      existing?.argsJson ??
      JSON.stringify(sanitizedInput ?? {}).slice(0, TOOL_ARGS_LIMIT);
    const toolName = existing?.toolName ?? call.name ?? call.kind ?? "tool";
    const resolvedResult =
      outputText ||
      contentText ||
      (cachedPatch ? `编辑文件: ${extractAgyEditTargetPath(call.rawInput, call.locations) ?? "(unknown)"}\n${cachedPatch}` : "") ||
      existing?.resultText ||
      null;
    turn.toolCalls.set(toolCallId, {
      toolCallId,
      toolName,
      argsSummary: existing?.argsSummary ?? summarizeArgs(sanitizedInput, sanitizedOutput),
      argsJson,
      status,
      resultText: boundToolText(resolvedResult),
      durationMs: existing?.durationMs ?? (status === "completed" ? Date.now() - startedAt : null),
      taskKind: task?.taskKind ?? existing?.taskKind ?? null,
      taskId: task?.taskId ?? existing?.taskId ?? null,
      taskAction: task?.taskAction ?? existing?.taskAction ?? null,
      taskLabel: task?.taskLabel ?? existing?.taskLabel ?? null,
      // 沙盒被绕过是既成事实，后续 update 帧不再重复携带 rawInput 也要保持标记。
      bypassedSandbox: extractBypassSandbox(call.rawInput) || (existing?.bypassedSandbox ?? false),
    });
    // Antigravity 内置的 update_steps 工具通过 rawInput.steps 上报步骤清单，直接投影成 Todo 卡片与流体云分段进度。
    if (isAgyStepsToolName(toolName)) {
      const stepsTodos = extractAgyStepsTodos(call.rawInput);
      if (stepsTodos !== null) {
        const curCall = turn.toolCalls.get(toolCallId);
        if (curCall && (!curCall.argsSummary || curCall.argsSummary === "{}")) {
          turn.toolCalls.set(toolCallId, {
            ...curCall,
            argsSummary: summarizeStepsArgs(stepsTodos),
          });
        }
        this.applyAgyTodos(managed.threadId, stepsTodos);
      }
    }
    // 沙盒被突破必须留下痕迹：日志给运维，bypassedSandbox 给界面标红。
    if (turn.toolCalls.get(toolCallId)?.bypassedSandbox && !existing?.bypassedSandbox) {
      const summary = turn.toolCalls.get(toolCallId)?.argsSummary ?? "";
      console.warn(
        `[AgySessionManager] 沙盒绕过 · thread=${managed.threadId} tool=${call.name ?? call.kind ?? "tool"} ${summary}`.trim(),
      );
    }
    // 新工具出现或状态终结时立刻推一帧，避免卡片出现/结束延迟；中间输出走 50ms 合并节流。
    return !existing || existing.status !== status;
  }

  private enrichToolContentWithEditPatch(
    content: readonly AcpToolContent[] | undefined,
    cachedPatch: string | undefined,
    rawInput: unknown,
    locations?: readonly { readonly path?: string; readonly line?: number }[],
  ): readonly AcpToolContent[] | undefined {
    if (!cachedPatch) return content;
    const patchObj = isAgySnippetPatch(cachedPatch)
      ? { format: "snippet", text: cachedPatch }
      : { text: cachedPatch };
    if (!content || content.length === 0) {
      const targetPath = extractAgyEditTargetPath(rawInput, locations);
      return targetPath ? [{ type: "diff", path: targetPath, patch: patchObj }] : content;
    }
    let applied = false;
    const mapped = content.map((entry) => {
      if (entry?.type !== "diff" || entry.patch !== undefined) return entry;
      applied = true;
      return { ...entry, patch: patchObj };
    });
    return applied ? mapped : content;
  }

  private applyAgyTodos(threadId: string, todos: readonly TodoItem[]): void {
    const prev = this.db.getTodos(threadId);
    if (JSON.stringify(prev) === JSON.stringify(todos)) {
      return;
    }
    this.db.setTodos(threadId, todos);
    this.bus.broadcastThread(threadId, {
      type: "todos.updated",
      payload: { threadId, todos },
    });
    this.broadcastShellSnapshot();
  }

  private scheduleStreamFlush(managed: ManagedAgySession, delayMs = STREAM_FLUSH_INTERVAL_MS): void {
    if (managed.streamFlushTimer) {
      if ((managed.streamFlushDelayMs ?? STREAM_FLUSH_INTERVAL_MS) <= delayMs) return;
      clearTimeout(managed.streamFlushTimer);
      managed.streamFlushTimer = null;
    }
    managed.streamFlushDelayMs = delayMs;
    managed.streamFlushTimer = setTimeout(() => {
      managed.streamFlushTimer = null;
      managed.streamFlushDelayMs = null;
      this.flushStream(managed);
    }, delayMs);
    managed.streamFlushTimer.unref();
  }

  private flushStream(managed: ManagedAgySession): void {
    this.clearStreamFlushTimer(managed);
    const turn = managed.activeTurn;
    if (!turn) return;
    this.bus.broadcastThread(managed.threadId, {
      type: "stream.delta",
      payload: {
        threadId: managed.threadId,
        liveStream: {
          activeMessageId: turn.messageId,
          text: turn.text,
          thinking: turn.thinking,
          toolCalls: [...turn.toolCalls.values()],
        },
      },
    });
  }

  private onProcessExit(managed: ManagedAgySession, reason: string): void {
    // 若该会话已被新进程替换（如旧进程仍在 5s session/close 窗口中退出），绝不误删新会话或污染线程状态
    if (this.sessions.get(managed.threadId) !== managed) {
      this.clearStreamFlushTimer(managed);
      this.clearPendingPermissions(managed);
      this.managedRuntime.removeProcessTempDir(managed.processTempDir);
      return;
    }
    this.clearStreamFlushTimer(managed);
    this.clearPendingPermissions(managed);
    this.managedRuntime.removeProcessTempDir(managed.processTempDir);
    this.db.clearPendingRequestsForThread(managed.threadId);
    this.sessions.delete(managed.threadId);
    const summary = this.db.getThreadSummary(managed.threadId);
    if (!summary) return;
    if (summary.status === "running" || summary.status === "waiting") {
      this.finishTurn(managed, null, reason);
      this.db.updateThread(managed.threadId, { status: "error", isCompacting: false, lastError: reason });
      this.broadcastShellSnapshot();
    } else if (summary.isCompacting) {
      // 自动压缩中途子进程意外退出时必须复位 isCompacting，避免该会话被永久锁死。
      this.db.updateThread(managed.threadId, { isCompacting: false });
      this.broadcastShellSnapshot();
    }
  }

  private emitSettled(threadId: string, kind: "completed" | "failed", body: string | null): void {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) return;
    this.bus.broadcastAll({
      type: "thread.settled",
      payload: {
        threadId,
        kind,
        title: summary.title,
        body: body ?? summary.latestAssistantPreview ?? "已完成，点击查看结果",
      },
    });
  }

  private broadcastShellSnapshot(): void {
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: this.db.listThreadSummaries(false) },
    });
  }
}

export interface AgyTaskMetadata {
  readonly taskKind: "subagent" | "background" | "swarm";
  readonly taskId: string | null;
  readonly taskAction: string | null;
  readonly taskLabel: string | null;
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value && typeof value === "object" && !Array.isArray(value)
    ? value as Record<string, unknown>
    : null;
}

function firstString(record: Record<string, unknown> | null, keys: readonly string[]): string | null {
  for (const key of keys) {
    const value = record?.[key];
    if (typeof value === "string" && value.trim()) return value.trim();
  }
  return null;
}

function rawOutputText(rawOutput: unknown): string {
  if (typeof rawOutput === "string") return rawOutput;
  const record = asRecord(rawOutput);
  if (!record) return "";
  for (const key of ["output", "text", "message", "result"]) {
    if (typeof record[key] === "string") return record[key] as string;
  }
  return JSON.stringify(rawOutput).slice(0, 4_000);
}

/**
 * agy 用 `run_command` 的参数 `BypassSandbox: true` 表达"这条命令到宿主机跑"。
 * 这是沙盒被突破的唯一事实来源，必须原样记下来，别在主流程里靠输出字符串猜。
 */
export function extractBypassSandbox(input: unknown): boolean {
  const record = asRecord(input);
  if (!record) return false;
  const value = record.BypassSandbox ?? record.bypassSandbox ?? record.bypass_sandbox;
  return value === true || value === "true";
}

/** 从 ACP 工具调用中提取子代理/后台任务信息，保持普通工具为零额外字段。 */
export function extractAgyTaskMetadata(call: AcpToolCall): AgyTaskMetadata | null {
  if (call._meta?.is_mcp_tool_call === true) return null;
  const name = call.name ?? call.kind ?? "tool";
  const title = (call.title ?? "").trim();
  const isTitleSubagent = /^(?:running|run)\s+(?:invoke|start)_subagent\??$/i.test(title);
  const input = asRecord(call.rawInput);
  const output = asRecord(call.rawOutput);
  const outputText = rawOutputText(call.rawOutput);
  const outputTaskId = outputText.match(/(?:^|[\s/"'=:])((?:task|agent)-[a-zA-Z0-9-]+)/)?.[1] ?? null;
  const explicitTaskId =
    firstString(input, ["TaskId", "taskId", "AgentId", "agentId"]) ??
    firstString(output, ["TaskId", "taskId", "AgentId", "agentId"]) ??
    outputTaskId ??
    (call.toolCallId?.match(/^(?:task|agent)-/) ? call.toolCallId : null);

  if (name === "invoke_subagent" || name === "start_subagent" || isTitleSubagent) {
    const rawBatch = Array.isArray(input?.Subagents) ? input.Subagents : null;
    if (rawBatch && rawBatch.length > 0) {
      const roles = rawBatch
        .map((entry) => {
          const rec = asRecord(entry);
          return firstString(rec, ["Role", "role", "TypeName", "Name"]) ?? firstString(rec, ["Prompt", "Task"])?.slice(0, 40);
        })
        .filter((item): item is string => Boolean(item));
      return {
        taskKind: "subagent",
        taskId: findNativeSubagentId(call.rawOutput) ?? explicitTaskId,
        taskAction: "invoke",
        taskLabel: roles.length > 0 ? roles.join(", ").slice(0, 120) : `子代理批量任务 (${rawBatch.length})`,
      };
    }
    const role = firstString(input, ["Role", "role"]);
    const typeName = firstString(input, ["TypeName", "AgentName", "Name"]);
    const workspace = firstString(input, ["Workspace", "workspace"]);
    const model = firstString(input, ["Model", "model"]);
    const baseLabel =
      role && typeName && role.toLowerCase() !== typeName.toLowerCase()
        ? `${role} · ${typeName}`
        : role ??
          typeName ??
          firstString(input, ["Prompt", "Task", "Description"])?.slice(0, 100) ??
          "子代理";
    const qualifiers: string[] = [];
    if (workspace && workspace !== "inherit") qualifiers.push(workspace);
    if (model && model !== "inherit") qualifiers.push(model);
    const taskLabel = qualifiers.length > 0 ? `${baseLabel} [${qualifiers.join("/")}]` : baseLabel;
    return {
      taskKind: "subagent",
      // 新版 agy 在工具输出里返回 conversationId，老版本返回 subagent_id/agent_id。
      taskId: findNativeSubagentId(call.rawOutput) ?? explicitTaskId,
      taskAction: "invoke",
      taskLabel,
    };
  }

  if (name === "define_subagent") {
    const defName = firstString(input, ["Name", "name"]);
    return {
      taskKind: "subagent",
      taskId: null,
      taskAction: "define",
      taskLabel: defName ? `定义角色 · ${defName}` : "定义子代理角色",
    };
  }

  if (name === "manage_subagents") {
    const action = firstString(input, ["Action", "action"]) ?? "list";
    const targetId = findNativeSubagentId(input?.ConversationIds) ?? findNativeSubagentId(call.rawOutput);
    return {
      taskKind: "subagent",
      taskId: targetId,
      taskAction: action,
      taskLabel: `管理子代理 · ${action}`,
    };
  }

  if (name === "send_message") {
    const recipient = firstString(input, ["Recipient", "recipient"]);
    const targetId = findNativeSubagentId(recipient) ?? findNativeSubagentId(call.rawOutput);
    return {
      taskKind: "subagent",
      taskId: targetId,
      taskAction: "message",
      taskLabel: targetId ? `联系子代理 · ${targetId.slice(0, 8)}` : recipient ? `联系代理 · ${recipient.slice(0, 24)}` : "联系子代理",
    };
  }

  if (name === "swarm") {
    const action = (firstString(input, ["action", "Action"]) ?? "status").toLowerCase();
    const workerName = firstString(input, ["name", "title"]);
    const op = firstString(input, ["op", "Op"])?.toLowerCase();
    const channel = firstString(input, ["channel", "Channel"]);
    const workspace = firstString(input, ["workspace", "Workspace"]);
    const model = firstString(input, ["model", "Model"]);
    const count =
      Array.isArray(input?.tasks) && input.tasks.length > 0
        ? input.tasks.length
        : typeof input?.n === "number" && input.n > 1
          ? Math.trunc(input.n)
          : null;
    const qualifiers: string[] = [];
    if (count) qualifiers.push(`×${count}`);
    if (workspace && workspace !== "inherit") qualifiers.push(workspace);
    if (model) qualifiers.push(model);
    const suffix = qualifiers.length > 0 ? ` [${qualifiers.join("/")}]` : "";

    let taskLabel: string;
    if (action === "channel") {
      taskLabel = `蜂群频道 · ${op ?? "list"}${channel ? ` #${channel}` : ""}`;
    } else if (workerName) {
      taskLabel = `蜂群 · ${action} ${workerName}${suffix}`;
    } else {
      taskLabel = `蜂群 · ${action}${suffix}`;
    }
    return {
      taskKind: "swarm",
      taskId: findNativeSubagentId(call.rawOutput),
      taskAction: action,
      taskLabel: taskLabel.slice(0, 120),
    };
  }

  if (name === "post_message") {
    const channel = firstString(input, ["channel", "Channel"]);
    return {
      taskKind: "swarm",
      taskId: null,
      taskAction: "post",
      taskLabel: channel && channel !== "main" ? `蜂群发帖 · #${channel}` : "蜂群发帖",
    };
  }

  if (name === "read_board") {
    const isStatus = input?.status === true;
    const channel = firstString(input, ["channel", "Channel"]);
    const since = typeof input?.since === "number" ? input.since : null;
    return {
      taskKind: "swarm",
      taskId: null,
      taskAction: isStatus ? "status" : "read",
      taskLabel: isStatus
        ? "蜂群 · 查看名册"
        : since !== null
          ? `蜂群 · 读板${channel && channel !== "main" ? ` #${channel}` : ""} since #${since}`
          : channel && channel !== "main"
            ? `蜂群 · 读板 #${channel}`
            : "蜂群 · 读板",
    };
  }

  if (name === "swarm_wait") {
    const since = typeof input?.since === "number" ? input.since : null;
    const mentionsOnly = input?.mentions_only !== false && input?.mentions_only !== "false";
    const modeLabel = mentionsOnly ? "等待提及" : "等待任意消息";
    return {
      taskKind: "swarm",
      taskId: null,
      taskAction: "wait",
      taskLabel: since !== null ? `蜂群 · ${modeLabel} (#${since})` : `蜂群 · ${modeLabel}`,
    };
  }

  if (name === "run_workflow") {
    const desc = firstString(input, ["Description", "description"])?.slice(0, 72);
    return {
      taskKind: "subagent",
      taskId: findNativeSubagentId(call.rawOutput) ?? explicitTaskId,
      taskAction: "workflow",
      taskLabel: desc ? `编排工作流 · ${desc}` : "多代理编排工作流",
    };
  }

  if (name === "manage_task") {
    return {
      taskKind: "background",
      taskId: explicitTaskId,
      taskAction: firstString(input, ["Action", "action"]) ?? "status",
      taskLabel: explicitTaskId ?? "后台任务",
    };
  }

  if (name === "run_command" && (explicitTaskId || input?.RunPersistent === true)) {
    return {
      taskKind: "background",
      taskId: explicitTaskId,
      taskAction: "run",
      taskLabel:
        firstString(input, ["toolSummary", "CommandLine", "command"])?.slice(0, 100) ??
        "后台命令",
    };
  }

  return null;
}

export type AcpToolContent = {
  readonly type?: string;
  readonly text?: string;
  readonly path?: string;
  readonly oldText?: string;
  readonly newText?: string;
  readonly patch?: { readonly format?: string; readonly text?: string };
  readonly content?: { readonly type?: string; readonly text?: string };
};

/** agy 的 tool content 既可能是纯文本，也可能是 diff（write_file / replace）。 */
export function describeToolContent(content: readonly AcpToolContent[] | undefined): string {
  if (!content || content.length === 0) return "";
  const parts: string[] = [];
  for (const entry of content) {
    if (!entry) continue;
    if (entry.type === "diff") {
      const path = entry.path ?? "(unknown)";
      const patchText =
        entry.patch?.format === "omitted"
          ? ""
          : (entry.patch?.text ??
            [entry.oldText ? `- ${entry.oldText}` : "", entry.newText ? `+ ${entry.newText}` : ""]
              .filter(Boolean)
              .join("\n"));
      parts.push(`编辑文件: ${path}${patchText ? `\n${patchText}` : ""}`);
      continue;
    }
    const text = entry.content?.text ?? entry.text ?? "";
    if (text) parts.push(text);
  }
  return parts.join("\n");
}

function boundToolText(text: string | null, limit = TOOL_TEXT_LIMIT): string | null {
  if (!text) return null;
  if (text.length <= limit) return text;
  return boundAgyToolText(text, limit);
}

function planStatus(value: string | undefined): TodoItem["status"] {
  const norm = value?.trim().toLowerCase();
  if (norm === "completed" || norm === "done") return "completed";
  if (norm === "in_progress" || norm === "running") return "in_progress";
  if (norm === "skipped" || norm === "skip") return "skipped";
  if (norm === "failed" || norm === "error") return "failed";
  return "pending";
}

function isAgyStepsToolName(toolName: string): boolean {
  const norm = toolName.trim().toLowerCase();
  return norm === "update_steps" || norm.endsWith(":update_steps") || norm.endsWith("/update_steps");
}

/**
 * 将 Antigravity 的 `update_steps` 工具入参（`{ steps: [{ title, status }] }`）投影为共享 TodoItem 列表。
 * 非步骤入参返回 null，避免误清空已有 Todo。
 */
export function extractAgyStepsTodos(rawInput: unknown): TodoItem[] | null {
  if (!rawInput || typeof rawInput !== "object") return null;
  const record = rawInput as Record<string, unknown>;
  if (!Array.isArray(record.steps)) return null;
  const todos: TodoItem[] = [];
  for (const raw of record.steps) {
    if (!raw || typeof raw !== "object") continue;
    const item = raw as Record<string, unknown>;
    const rawTitle =
      (typeof item.title === "string" && item.title) ||
      (typeof item.subject === "string" && item.subject) ||
      (typeof item.content === "string" && item.content) ||
      "";
    const subject = rawTitle.trim();
    if (!subject) continue;
    const rawStatus = typeof item.status === "string" ? item.status.trim().toLowerCase() : undefined;
    const description = typeof item.description === "string" ? item.description.trim() : "";
    todos.push({
      id: todos.length + 1,
      subject,
      description,
      activeForm: typeof item.activeForm === "string" && item.activeForm.trim() ? item.activeForm.trim() : subject,
      status: planStatus(rawStatus),
    });
  }
  return todos;
}

function summarizeStepsArgs(steps: readonly TodoItem[]): string {
  if (steps.length === 0) return "清空步骤列表";
  const doneCount = steps.filter((s) => s.status === "completed").length;
  const skippedCount = steps.filter((s) => s.status === "skipped").length;
  const failedCount = steps.filter((s) => s.status === "failed").length;
  const resolvedCount = doneCount + skippedCount;
  const active = steps.find((s) => s.status === "in_progress");
  if (active) {
    return `${resolvedCount}/${steps.length} · ${active.subject}`.slice(0, 160);
  }
  if (failedCount > 0) {
    const failed = steps.find((s) => s.status === "failed");
    return `${resolvedCount}/${steps.length} · ${failedCount} 项失败${failed ? ` · ${failed.subject}` : ""}`.slice(0, 160);
  }
  if (resolvedCount === steps.length) {
    return skippedCount > 0
      ? `${doneCount}/${steps.length} 已结束 · ${skippedCount} 跳过`
      : `${doneCount}/${steps.length} 全部完成`;
  }
  return `共 ${steps.length} 步 · ${steps[0]!.subject}`.slice(0, 160);
}

function toolStatus(value: string | undefined): ToolCallRecord["status"] {
  if (value === "completed") return "completed";
  if (value === "failed") return "error";
  return "running";
}

function chunkText(content: unknown): string {
  if (typeof content === "string") return content;
  const item = content as { type?: string; text?: string } | undefined;
  return item?.text ?? "";
}

function summarizeArgs(rawInput: unknown, rawOutput?: unknown): string {
  if (!rawInput || typeof rawInput !== "object") {
    const cmd = extractAgyCommandLine(rawInput, rawOutput);
    return cmd ? cmd.slice(0, 160) : "";
  }
  const steps = extractAgyStepsTodos(rawInput);
  if (steps !== null) return summarizeStepsArgs(steps);
  const cmd = extractAgyCommandLine(rawInput, rawOutput);
  if (cmd) return cmd.slice(0, 160);
  const record = rawInput as Record<string, unknown>;
  const preferred =
    record.path ??
    record.Path ??
    record.TargetFile ??
    record.target_file ??
    record.AbsolutePath ??
    record.absolute_path ??
    record.file_path ??
    record.toolSummary ??
    record.Query ??
    record.text ??
    record.title ??
    record.name ??
    record.action;
  if (typeof preferred === "string") return preferred.slice(0, 160);
  const first = Object.values(record).find((value) => typeof value === "string");
  return typeof first === "string" ? first.slice(0, 160) : JSON.stringify(record).slice(0, 160);
}
