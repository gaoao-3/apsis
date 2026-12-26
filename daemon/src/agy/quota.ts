import { execFile } from "node:child_process";
import fs from "node:fs";
import path from "node:path";

import type { AgyAccount } from "./accounts.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import { buildShadowEnv, logShadowHomePluginSync, prepareShadowHome } from "./shadowHome.ts";

export type AgyQuotaWindowKind = "5h" | "weekly" | "other";

export interface AgyQuotaBucket {
  readonly bucketId: string;
  readonly displayName: string;
  readonly window: AgyQuotaWindowKind;
  /** 0..1 剩余比例，已钳位到 [0, 1]。 */
  readonly remainingFraction: number;
  /** ISO-8601 UTC 字符串；1970 哨兵值或未动用满额滚动窗口置 null，避免误报倒计时。 */
  readonly resetTime: string | null;
  readonly description: string | null;
}

export interface AgyQuotaGroup {
  readonly displayName: string;
  readonly description: string | null;
  readonly buckets: readonly AgyQuotaBucket[];
}

export interface AgyQuotaCredit {
  readonly creditType: string;
  readonly creditAmount: string | null;
  readonly minimumCreditAmountForUsage: string | null;
}

export interface AgyModelQuotaItem {
  readonly modelId: string;
  readonly label: string;
  readonly remainingFraction: number;
  readonly resetTime: string | null;
  readonly tagTitle: string | null;
}

export interface AgyBankedQuotaReset {
  readonly resetId: string;
  readonly displayLabel: string;
  readonly remainingCount: number;
  readonly claimable: boolean;
  readonly expireTime: string | null;
  readonly bucketIds: readonly string[];
}

export interface AgyAccountQuota {
  readonly accountId: string;
  readonly planTier: string | null;
  readonly planTierId: string | null;
  readonly projectId: string | null;
  readonly groups: readonly AgyQuotaGroup[];
  readonly credits: readonly AgyQuotaCredit[];
  readonly checkedAt: string;
  readonly error: string | null;
  /** 查询来源：`hub`（59ms Connect-RPC 快路径）或 `cli`（agy usage 子进程）。 */
  readonly source?: "hub" | "cli";
  readonly latencyMs?: number | null;
  readonly planName?: string | null;
  readonly availablePromptCredits?: number | null;
  readonly availableFlowCredits?: number | null;
  readonly modelQuotas?: readonly AgyModelQuotaItem[];
  readonly bankedResets?: readonly AgyBankedQuotaReset[];
}

export interface AgyRuntimeSpec {
  readonly binPath: string;
  readonly env: Readonly<Record<string, string>>;
}

/** 默认 30 分钟本地缓存与自动刷新周期，支持自由设置（0=手动，5~720 分钟）。 */
export const DEFAULT_QUOTA_REFRESH_MINUTES = 30;
export const MIN_QUOTA_REFRESH_MINUTES = 5;
export const MAX_QUOTA_REFRESH_MINUTES = 720;
const QUOTA_TTL_MS = DEFAULT_QUOTA_REFRESH_MINUTES * 60_000;
const AGY_USAGE_TIMEOUT_MS = 60_000;
const EPOCH_SENTINEL_CUTOFF_MS = 86_400_000;

export function normalizeQuotaRefreshIntervalMinutes(raw: unknown): number {
  const n = typeof raw === "number" ? raw : typeof raw === "string" && raw.trim() !== "" ? Number(raw) : Number.NaN;
  if (!Number.isFinite(n)) return DEFAULT_QUOTA_REFRESH_MINUTES;
  const rounded = Math.round(n);
  if (rounded <= 0) return 0;
  return Math.max(MIN_QUOTA_REFRESH_MINUTES, Math.min(MAX_QUOTA_REFRESH_MINUTES, rounded));
}

const WINDOW_DURATION_MS: Readonly<Record<string, number>> = {
  "5h": 5 * 60 * 60_000,
  weekly: 7 * 24 * 60 * 60_000,
};

function clampFraction(value: number): number | null {
  if (!Number.isFinite(value)) return null;
  return Math.max(0, Math.min(1, value));
}

function detectWindowKind(label: string): AgyQuotaWindowKind {
  const lower = label.toLowerCase();
  if (lower.includes("five hour") || lower.includes("5 hour") || lower.includes("5h")) {
    return "5h";
  }
  if (lower.includes("weekly") || lower.includes("week")) {
    return "weekly";
  }
  return "other";
}

function slugifyId(input: string): string {
  return (
    input
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "-")
      .replace(/^-+|-+$/g, "") || "quota"
  );
}

function parseResetTimestamp(
  raw: string | undefined,
  window: AgyQuotaWindowKind,
  remainingFraction: number,
  requestedAtMs: number,
): string | null {
  const trimmed = raw?.trim();
  if (!trimmed || trimmed === "-" || trimmed.toLowerCase() === "n/a") return null;

  let ms = NaN;
  // 优先解析标准 ISO-8601（agy 管道模式固定输出 UTC ISO-8601）
  if (/^\d{4}-\d{2}-\d{2}T/.test(trimmed)) {
    ms = Date.parse(trimmed);
  }
  if (!Number.isFinite(ms)) {
    // 兼容 TTY 下本地时区缩写（如 "2026-12-08 14:04 CST"）：V8 默认把 CST 当作 UTC-6，这里显式按 UTC+8 解析
    const cstMatch = /^(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2})(?::(\d{2}))?\s+CST$/i.exec(trimmed);
    if (cstMatch) {
      const sec = cstMatch[3] ?? "00";
      ms = Date.parse(`${cstMatch[1]}T${cstMatch[2]}:${sec}+08:00`);
    } else {
      ms = Date.parse(trimmed);
    }
  }
  if (!Number.isFinite(ms) || ms <= EPOCH_SENTINEL_CUTOFF_MS) return null;

  const durationMs = WINDOW_DURATION_MS[window];
  if (
    remainingFraction >= 0.9999 &&
    durationMs !== undefined &&
    Math.abs(ms - (requestedAtMs + durationMs)) <= 60_000
  ) {
    return null;
  }
  return new Date(ms).toISOString();
}

/**
 * 解析官方 `agy usage --json` 的输出为结构化分组。
 *
 * 管道模式典型输出（Tab 分隔 + ISO-8601 UTC）：
 *   Gemini Models\tWeekly Limit Remaining\t66%\t2026-12-08T06:04:08Z
 *   Gemini Models\tFive Hour Limit Remaining\t97%\t2026-12-04T06:51:48Z
 *   Claude and GPT models\tWeekly Limit Remaining\t87%\t2026-12-08T05:17:46Z
 *   Claude and GPT models\tFive Hour Limit Remaining\t100%\t1970-01-01T00:00:00Z
 *
 * 也兼容 TTY 下的多空格对齐排版。
 */
export function parseAgyUsageOutput(stdout: string, requestedAtMs: number): AgyQuotaGroup[] {
  const byGroup = new Map<string, AgyQuotaBucket[]>();

  for (const rawLine of stdout.split("\n")) {
    const cleanLine = (rawLine.includes("\r") ? (rawLine.split("\r").pop() ?? "") : rawLine).trim();
    if (!cleanLine || /^quota:?$/i.test(cleanLine)) continue;

    const parts = (cleanLine.includes("\t") ? cleanLine.split("\t") : cleanLine.split(/\s{2,}/))
      .map((part) => part.trim())
      .filter((part) => part.length > 0);
    if (parts.length < 3) continue;

    const groupName = parts[0]!;
    const windowLabel = parts[1]!;
    const pctMatch = /(\d+(?:\.\d+)?)\s*%/.exec(parts[2]!);
    if (!pctMatch) continue;

    const remainingFraction = clampFraction(Number(pctMatch[1]) / 100);
    if (remainingFraction === null) continue;

    const window = detectWindowKind(windowLabel);
    const resetTime = parseResetTimestamp(parts[3], window, remainingFraction, requestedAtMs);
    const bucketId = `${slugifyId(groupName)}-${window === "other" ? slugifyId(windowLabel) : window}`;

    const list = byGroup.get(groupName) ?? [];
    list.push({
      bucketId,
      displayName: windowLabel,
      window,
      remainingFraction,
      resetTime,
      description: null,
    });
    byGroup.set(groupName, list);
  }

  const groups: AgyQuotaGroup[] = [];
  for (const [displayName, buckets] of byGroup) {
    if (buckets.length === 0) continue;
    buckets.sort((a, b) => {
      const rank = (w: AgyQuotaWindowKind): number => (w === "5h" ? 0 : w === "weekly" ? 1 : 2);
      return rank(a.window) - rank(b.window);
    });
    groups.push({ displayName, description: null, buckets });
  }
  return groups;
}

const RANK_BY_WINDOW = (w: AgyQuotaWindowKind): number => (w === "5h" ? 0 : w === "weekly" ? 1 : 2);

/**
 * 解析 `agy acp` 原生 `/usage` 返回的 Markdown 文本（`### Quota` 段落），零额外子进程开销。
 *
 * 典型格式：
 *   ### Quota
 *   - **Gemini Models**
 *     - Weekly Limit Remaining: 68% (resets 2026-12-20 11:23 CST)
 *     - Five Hour Limit Remaining: 99% (resets 2026-12-17 17:42 CST)
 */
export function parseAgyAcpUsageMarkdown(
  markdown: string,
  requestedAtMs: number,
): AgyQuotaGroup[] {
  const byGroup = new Map<string, AgyQuotaBucket[]>();
  let currentGroup: string | null = null;
  let inQuotaSection = false;

  for (const rawLine of markdown.split(/\r?\n/)) {
    const trimmed = rawLine.trim();
    if (/^#{2,3}\s+Quota\b/i.test(trimmed)) {
      inQuotaSection = true;
      currentGroup = null;
      continue;
    }
    if (inQuotaSection && /^#{1,3}\s+/.test(trimmed)) {
      break;
    }
    if (!inQuotaSection || !trimmed) continue;

    const groupMatch = /^[-*]\s+\*\*(.+?)\*\*\s*$/.exec(trimmed);
    if (groupMatch?.[1]) {
      currentGroup = groupMatch[1].trim();
      continue;
    }

    if (!currentGroup) continue;
    const itemMatch = /^[-*]\s+([^:]+):\s*(\d+(?:\.\d+)?)\s*%(?:\s*\(\s*resets\s+([^)]+)\))?/i.exec(
      trimmed,
    );
    if (!itemMatch?.[1] || !itemMatch[2]) continue;

    const windowLabel = itemMatch[1].trim();
    const remainingFraction = clampFraction(Number(itemMatch[2]) / 100);
    if (remainingFraction === null) continue;

    const window = detectWindowKind(windowLabel);
    const resetTime = parseResetTimestamp(itemMatch[3], window, remainingFraction, requestedAtMs);
    const bucketId = `${slugifyId(currentGroup)}-${window === "other" ? slugifyId(windowLabel) : window}`;

    const list = byGroup.get(currentGroup) ?? [];
    list.push({
      bucketId,
      displayName: windowLabel,
      window,
      remainingFraction,
      resetTime,
      description: null,
    });
    byGroup.set(currentGroup, list);
  }

  const groups: AgyQuotaGroup[] = [];
  for (const [displayName, buckets] of byGroup) {
    if (buckets.length === 0) continue;
    buckets.sort((a, b) => RANK_BY_WINDOW(a.window) - RANK_BY_WINDOW(b.window));
    groups.push({ displayName, description: null, buckets });
  }
  return groups;
}

export interface AgyUsageSessionCalibration {
  /** 当前会话实测上下文占用（来自本地 gen_metadata / thread_context_stats） */
  readonly contextTokens: number;
  /** 真实有效上下文窗口上限（如 Gemini 4 = 512,000、Claude 5.5 = 840,000） */
  readonly effectiveContextWindow: number;
  /** 累计 token 数（原生报 0 时用于回填） */
  readonly cumulativeTokens?: number;
}

const ACP_USAGE_CONTEXT_LINE_RE =
  /^(\s*[-*]\s*Context:\s*)([0-9,]+)(\s*\/\s*)([0-9,]+)(\s+tokens)(?:\s*\(\d+(?:\.\d+)?%\))?(.*)$/i;
const ACP_USAGE_TOTAL_LINE_RE = /^(\s*[-*]\s*Total\s+tokens:\s*)([0-9,]+)(.*)$/i;
const ACP_USAGE_MODEL_WINDOW_LINE_RE = /^\s*[-*]\s*Model\s+window:\s*[0-9,]+\s+tokens/i;

/** 判断回复正文是否为 `agy acp` 原生 `/usage` 返回的额度与会话报告。 */
export function isAgyAcpUsageMarkdown(markdown: string): boolean {
  const trimmed = markdown.trim();
  if (!trimmed) return false;
  const hasQuota = /^#{2,3}\s+Quota\b/im.test(trimmed);
  const hasSession = /^#{2,3}\s+Session\b/im.test(trimmed);
  if (!hasQuota) return false;
  return hasSession || /Remaining:\s*\d+(?:\.\d+)?%/i.test(trimmed);
}

/**
 * 校准 `agy acp` 原生 `/usage` Markdown 的 `### Session` 段落，原样保留 `### Quota` 与其他内容：
 * - 当原生 `Context` 报 `0`（如冷启动/重启后）时，回填实测 `contextTokens`；
 * - 将理论标称窗口（如 `1048576`）校准为平台真实有效压缩上限（如 `512000` / `840000`），
 *   并在有效上限低于理论上限时附注 `- Model window: <nominal> tokens` 供客户端展示双标说明；
 * - 当原生 `Total tokens` 报 `0` 时，回填线程累计 token。
 */
export function calibrateAgyUsageMarkdown(
  markdown: string,
  calibration: AgyUsageSessionCalibration,
): string {
  if (!isAgyAcpUsageMarkdown(markdown)) return markdown;
  const effectiveWindow = Math.max(0, Math.round(calibration.effectiveContextWindow));
  const fallbackContextTokens = Math.max(0, Math.round(calibration.contextTokens));
  const fallbackCumulative = Math.max(0, Math.round(calibration.cumulativeTokens ?? 0));

  const eol = markdown.includes("\r\n") ? "\r\n" : "\n";
  const lines = markdown.split(/\r?\n/);
  const out: string[] = [];
  let inSessionSection = false;
  let alreadyHasModelWindow = false;
  let pendingModelWindowLine: string | null = null;

  for (const line of lines) {
    const trimmed = line.trim();
    if (/^#{2,3}\s+Session\b/i.test(trimmed)) {
      inSessionSection = true;
      alreadyHasModelWindow = false;
      pendingModelWindowLine = null;
      out.push(line);
      continue;
    }
    if (inSessionSection && /^#{1,3}\s+/.test(trimmed)) {
      if (pendingModelWindowLine && !alreadyHasModelWindow) {
        out.push(pendingModelWindowLine);
      }
      pendingModelWindowLine = null;
      inSessionSection = false;
      out.push(line);
      continue;
    }
    if (!inSessionSection) {
      out.push(line);
      continue;
    }

    if (ACP_USAGE_MODEL_WINDOW_LINE_RE.test(line)) {
      alreadyHasModelWindow = true;
      if (!pendingModelWindowLine) {
        out.push(line);
      }
      continue;
    }

    const ctxMatch = ACP_USAGE_CONTEXT_LINE_RE.exec(line);
    if (ctxMatch) {
      const prefix = ctxMatch[1] ?? "- Context: ";
      const rawUsed = Number((ctxMatch[2] ?? "0").replace(/,/g, "")) || 0;
      const slash = ctxMatch[3] ?? " / ";
      const rawNominalWindow = Number((ctxMatch[4] ?? "0").replace(/,/g, "")) || 0;
      const tokensSuffix = ctxMatch[5] ?? " tokens";
      const trailing = ctxMatch[6] ?? "";

      const used = rawUsed > 0 ? rawUsed : fallbackContextTokens;
      const targetWindow = effectiveWindow > 0 ? effectiveWindow : rawNominalWindow;
      const pct =
        targetWindow > 0 ? Math.min(100, Math.round((used / targetWindow) * 100)) : 0;

      out.push(`${prefix}${used}${slash}${targetWindow}${tokensSuffix} (${pct}%)${trailing}`);
      if (rawNominalWindow > 0 && targetWindow > 0 && rawNominalWindow > targetWindow) {
        const indentMatch = /^(\s*[-*]\s*)/.exec(prefix);
        const bullet = indentMatch?.[1] ?? "- ";
        pendingModelWindowLine = `${bullet}Model window: ${rawNominalWindow} tokens`;
        out.push(pendingModelWindowLine);
        alreadyHasModelWindow = true;
        pendingModelWindowLine = null;
      }
      continue;
    }

    const totalMatch = ACP_USAGE_TOTAL_LINE_RE.exec(line);
    if (totalMatch) {
      const prefix = totalMatch[1] ?? "- Total tokens: ";
      const rawTotal = Number((totalMatch[2] ?? "0").replace(/,/g, "")) || 0;
      const trailing = totalMatch[3] ?? "";
      const resolvedTotal = rawTotal > 0 ? rawTotal : fallbackCumulative;
      out.push(`${prefix}${resolvedTotal}${trailing}`);
      continue;
    }

    out.push(line);
  }

  if (inSessionSection && pendingModelWindowLine && !alreadyHasModelWindow) {
    out.push(pendingModelWindowLine);
  }
  return out.join(eol);
}

/**
 * 解析 `agy usage --json` 的结构化输出。
 *
 * 形如：
 *   {"status":"SUCCESS","response":"<同样的制表符文本>",
 *    "command":{"name":"usage","data":{"groups":[{"name","description",
 *      "buckets":[{"id","name","description","window","remaining_fraction","reset_time"}]}]}}}
 *
 * 比解析 `-p /usage` 的文本更稳：比例是浮点、`window` 直接给出、还带官方说明文案。
 * 非 JSON 或结构不符时返回空数组，由调用方回落到文本解析。
 */
export function parseAgyUsageJsonOutput(stdout: string, requestedAtMs: number): AgyQuotaGroup[] {
  const trimmed = stdout.trim();
  if (!trimmed.startsWith("{")) return [];
  let payload: unknown;
  try {
    payload = JSON.parse(trimmed);
  } catch {
    return [];
  }
  if (!payload || typeof payload !== "object") return [];
  const command = (payload as Record<string, unknown>).command;
  if (!command || typeof command !== "object") return [];
  const data = (command as Record<string, unknown>).data;
  if (!data || typeof data !== "object") return [];
  const rawGroups = (data as Record<string, unknown>).groups;
  if (!Array.isArray(rawGroups)) return [];

  const rank = (w: AgyQuotaWindowKind): number => (w === "5h" ? 0 : w === "weekly" ? 1 : 2);
  const groups: AgyQuotaGroup[] = [];
  for (const rawGroup of rawGroups) {
    if (!rawGroup || typeof rawGroup !== "object") continue;
    const group = rawGroup as Record<string, unknown>;
    const displayName =
      typeof group.name === "string" && group.name.trim() ? group.name.trim() : "Quota";
    const rawBuckets = Array.isArray(group.buckets) ? group.buckets : [];
    const buckets: AgyQuotaBucket[] = [];
    for (const rawBucket of rawBuckets) {
      if (!rawBucket || typeof rawBucket !== "object") continue;
      const bucket = rawBucket as Record<string, unknown>;
      const fractionRaw =
        typeof bucket.remaining_fraction === "number"
          ? bucket.remaining_fraction
          : Number(bucket.remaining_fraction);
      const remainingFraction = clampFraction(fractionRaw);
      if (remainingFraction === null) continue;
      const windowLabel =
        typeof bucket.name === "string" && bucket.name.trim() ? bucket.name.trim() : "Quota";
      const window = detectWindowKind(
        typeof bucket.window === "string" && bucket.window.trim() ? bucket.window : windowLabel,
      );
      const resetTime = parseResetTimestamp(
        typeof bucket.reset_time === "string" ? bucket.reset_time : undefined,
        window,
        remainingFraction,
        requestedAtMs,
      );
      buckets.push({
        bucketId: `${slugifyId(displayName)}-${window === "other" ? slugifyId(windowLabel) : window}`,
        displayName: windowLabel,
        window,
        remainingFraction,
        resetTime,
        description:
          typeof bucket.description === "string" && bucket.description.trim()
            ? bucket.description.trim()
            : null,
      });
    }
    if (buckets.length === 0) continue;
    buckets.sort((a, b) => rank(a.window) - rank(b.window));
    groups.push({
      displayName,
      description:
        typeof group.description === "string" && group.description.trim()
          ? group.description.trim()
          : null,
      buckets,
    });
  }
  return groups;
}

/** 优先按 `agy usage --json` 的结构化输出解析，回落兼容旧的制表符文本。 */
export function parseAgyUsage(stdout: string, requestedAtMs: number): AgyQuotaGroup[] {
  const structured = parseAgyUsageJsonOutput(stdout, requestedAtMs);
  if (structured.length > 0) return structured;
  return parseAgyUsageOutput(stdout, requestedAtMs);
}

function defaultRunUsageViaAgy(homePath: string, runtime: AgyRuntimeSpec): Promise<string> {
  logShadowHomePluginSync(homePath, prepareShadowHome(homePath, { extraEnv: runtime.env }), "agy usage");
  const env = buildShadowEnv(homePath, { extraEnv: runtime.env });
  return new Promise<string>((resolve, reject) => {
    const prepared = prepareCommandForSpawn(runtime.binPath, ["usage", "--json"], { env });
    execFile(
      prepared.command,
      prepared.args,
      {
        env,
        timeout: AGY_USAGE_TIMEOUT_MS,
        maxBuffer: 1024 * 1024,
        windowsHide: prepared.windowsHide,
        ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
      },
      (err, stdout, stderr) => {
        if (err) {
          const detail = String(stderr || stdout || err.message || "").trim();
          reject(new Error(detail || "agy usage 执行失败"));
          return;
        }
        resolve(String(stdout ?? ""));
      },
    );
  });
}

interface QuotaCacheMap {
  [accountId: string]: AgyAccountQuota;
}

export type HubQuotaProvider = (
  account: AgyAccount,
  previous?: AgyAccountQuota | null,
) => Promise<AgyAccountQuota | null>;

/**
 * 解析 `agy --hub` 的 `RetrieveUserQuotaSummary` + 可选 `GetUserStatus` 响应为标准 [AgyAccountQuota]。
 * 纯函数，零副作用，便于单测验证。
 */
export function parseHubQuotaResponse(opts: {
  readonly accountId: string;
  readonly quotaSummary: Record<string, unknown> | null;
  readonly userStatus?: Record<string, unknown> | null;
  readonly previous?: AgyAccountQuota | null;
  readonly requestedAtMs: number;
  readonly latencyMs?: number | null;
}): AgyAccountQuota | null {
  const checkedAt = new Date(opts.requestedAtMs).toISOString();
  const root =
    opts.quotaSummary && typeof opts.quotaSummary.response === "object" && opts.quotaSummary.response !== null
      ? (opts.quotaSummary.response as Record<string, unknown>)
      : opts.quotaSummary;
  const rawGroups = Array.isArray(root?.groups) ? root.groups : [];
  const groups: AgyQuotaGroup[] = [];

  for (const rawGroup of rawGroups) {
    if (!rawGroup || typeof rawGroup !== "object") continue;
    const g = rawGroup as Record<string, unknown>;
    const displayName = typeof g.displayName === "string" ? g.displayName.trim() : "";
    if (!displayName) continue;
    const groupDesc = typeof g.description === "string" && g.description.trim() ? g.description.trim() : null;
    const rawBuckets = Array.isArray(g.buckets) ? g.buckets : [];
    const buckets: AgyQuotaBucket[] = [];
    for (const rawBucket of rawBuckets) {
      if (!rawBucket || typeof rawBucket !== "object") continue;
      const b = rawBucket as Record<string, unknown>;
      const fraction =
        typeof b.remainingFraction === "number" ? clampFraction(b.remainingFraction) : null;
      if (fraction === null) continue;
      const bucketDisplay =
        typeof b.displayName === "string" && b.displayName.trim() ? b.displayName.trim() : "Limit";
      const windowRaw = typeof b.window === "string" ? b.window.trim().toLowerCase() : "";
      const window: AgyQuotaWindowKind =
        windowRaw === "5h" || windowRaw === "weekly"
          ? windowRaw
          : detectWindowKind(`${windowRaw} ${bucketDisplay}`);
      const bucketId =
        typeof b.bucketId === "string" && b.bucketId.trim()
          ? b.bucketId.trim()
          : `${slugifyId(displayName)}-${window}-${buckets.length}`;
      const resetTime = parseResetTimestamp(
        typeof b.resetTime === "string" ? b.resetTime : undefined,
        window,
        fraction,
        opts.requestedAtMs,
      );
      const description =
        typeof b.description === "string" && b.description.trim() ? b.description.trim() : null;
      buckets.push({
        bucketId,
        displayName: bucketDisplay,
        window,
        remainingFraction: fraction,
        resetTime,
        description,
      });
    }
    if (buckets.length > 0) {
      buckets.sort((a, b) => RANK_BY_WINDOW(a.window) - RANK_BY_WINDOW(b.window));
      groups.push({ displayName, description: groupDesc, buckets });
    }
  }

  const us =
    opts.userStatus && typeof opts.userStatus.userStatus === "object" && opts.userStatus.userStatus !== null
      ? (opts.userStatus.userStatus as Record<string, unknown>)
      : opts.userStatus;
  const userTierObj =
    us && typeof us.userTier === "object" && us.userTier !== null
      ? (us.userTier as Record<string, unknown>)
      : null;
  const planStatusObj =
    us && typeof us.planStatus === "object" && us.planStatus !== null
      ? (us.planStatus as Record<string, unknown>)
      : null;
  const planInfoObj =
    planStatusObj && typeof planStatusObj.planInfo === "object" && planStatusObj.planInfo !== null
      ? (planStatusObj.planInfo as Record<string, unknown>)
      : null;

  const planTier =
    (typeof userTierObj?.name === "string" && userTierObj.name.trim()) ||
    opts.previous?.planTier ||
    null;
  const planTierId =
    (typeof userTierObj?.id === "string" && userTierObj.id.trim()) ||
    opts.previous?.planTierId ||
    null;
  const planName =
    (typeof planInfoObj?.planName === "string" && planInfoObj.planName.trim()) ||
    opts.previous?.planName ||
    null;
  const availablePromptCredits =
    typeof planStatusObj?.availablePromptCredits === "number" && Number.isFinite(planStatusObj.availablePromptCredits)
      ? planStatusObj.availablePromptCredits
      : (opts.previous?.availablePromptCredits ?? null);
  const availableFlowCredits =
    typeof planStatusObj?.availableFlowCredits === "number" && Number.isFinite(planStatusObj.availableFlowCredits)
      ? planStatusObj.availableFlowCredits
      : (opts.previous?.availableFlowCredits ?? null);

  const credits: AgyQuotaCredit[] = [];
  if (Array.isArray(userTierObj?.availableCredits)) {
    for (const rawCred of userTierObj.availableCredits) {
      if (!rawCred || typeof rawCred !== "object") continue;
      const c = rawCred as Record<string, unknown>;
      const creditType = typeof c.creditType === "string" ? c.creditType.trim() : "";
      if (!creditType) continue;
      credits.push({
        creditType,
        creditAmount:
          typeof c.creditAmount === "string" || typeof c.creditAmount === "number"
            ? String(c.creditAmount)
            : null,
        minimumCreditAmountForUsage:
          typeof c.minimumCreditAmountForUsage === "string" || typeof c.minimumCreditAmountForUsage === "number"
            ? String(c.minimumCreditAmountForUsage)
            : null,
      });
    }
  }

  const modelQuotas: AgyModelQuotaItem[] = [];
  const seenModels = new Set<string>();
  const cfgData =
    us && typeof us.cascadeModelConfigData === "object" && us.cascadeModelConfigData !== null
      ? (us.cascadeModelConfigData as Record<string, unknown>)
      : null;
  if (Array.isArray(cfgData?.clientModelConfigs)) {
    for (const rawCfg of cfgData.clientModelConfigs) {
      if (!rawCfg || typeof rawCfg !== "object") continue;
      const cfg = rawCfg as Record<string, unknown>;
      const qi =
        typeof cfg.quotaInfo === "object" && cfg.quotaInfo !== null
          ? (cfg.quotaInfo as Record<string, unknown>)
          : null;
      const fraction =
        typeof qi?.remainingFraction === "number" ? clampFraction(qi.remainingFraction) : null;
      if (fraction === null) continue;
      const label = typeof cfg.label === "string" ? cfg.label.trim() : "";
      const modelId = typeof cfg.modelId === "string" && cfg.modelId.trim() ? cfg.modelId.trim() : label;
      if (!modelId || seenModels.has(modelId)) continue;
      seenModels.add(modelId);
      // 合并同一模型家族不同思考档位（如 Neon High/XHigh/Medium/Low 共享同一 quotaInfo），避免 23 行冗余
      const familyKey = label.replace(/\s*\((?:Low|Medium|High|XHigh|Extra)\)\s*$/i, "").trim() || label;
      if (seenModels.has(`family:${familyKey}`)) continue;
      seenModels.add(`family:${familyKey}`);
      const resetTime = parseResetTimestamp(
        typeof qi?.resetTime === "string" ? qi.resetTime : undefined,
        "other",
        fraction,
        opts.requestedAtMs,
      );
      modelQuotas.push({
        modelId,
        label: familyKey,
        remainingFraction: fraction,
        resetTime,
        tagTitle: typeof cfg.tagTitle === "string" && cfg.tagTitle.trim() ? cfg.tagTitle.trim() : null,
      });
    }
  }

  if (groups.length === 0) return null;

  const bankedResets: AgyBankedQuotaReset[] = [];
  const rawBanked = Array.isArray(root?.bankedResets) ? root.bankedResets : [];
  for (const entry of rawBanked) {
    if (!entry || typeof entry !== "object") continue;
    const b = entry as Record<string, unknown>;
    const resetId = typeof b.resetId === "string" ? b.resetId.trim() : "";
    const remainingCount =
      typeof b.remainingCount === "number" && Number.isFinite(b.remainingCount)
        ? Math.max(0, Math.floor(b.remainingCount))
        : 0;
    if (!resetId || remainingCount <= 0) continue;
    const displayLabel =
      typeof b.displayLabel === "string" && b.displayLabel.trim()
        ? b.displayLabel.trim()
        : "额度重置券";
    const expireRaw = typeof b.expireTime === "string" && b.expireTime.trim() ? b.expireTime.trim() : null;
    const bucketIds = Array.isArray(b.bucketIds)
      ? b.bucketIds.filter((x): x is string => typeof x === "string" && x.trim().length > 0)
      : [];
    bankedResets.push({
      resetId,
      displayLabel,
      remainingCount,
      claimable: b.claimable !== false,
      expireTime: expireRaw,
      bucketIds,
    });
  }
  bankedResets.sort((a, b) => {
    const ta = a.expireTime ? Date.parse(a.expireTime) : Number.POSITIVE_INFINITY;
    const tb = b.expireTime ? Date.parse(b.expireTime) : Number.POSITIVE_INFINITY;
    const na = Number.isFinite(ta) ? ta : Number.POSITIVE_INFINITY;
    const nb = Number.isFinite(tb) ? tb : Number.POSITIVE_INFINITY;
    if (na !== nb) return na - nb;
    return a.resetId.localeCompare(b.resetId);
  });

  return {
    accountId: opts.accountId,
    planTier,
    planTierId,
    projectId: opts.previous?.projectId ?? null,
    groups,
    credits: credits.length > 0 ? credits : (opts.previous?.credits ?? []),
    checkedAt,
    error: null,
    source: "hub",
    latencyMs: opts.latencyMs ?? null,
    planName,
    availablePromptCredits,
    availableFlowCredits,
    modelQuotas: modelQuotas.length > 0 ? modelQuotas : (opts.previous?.modelQuotas ?? []),
    bankedResets,
  };
}

export interface AgyQuotaServiceOptions {
  readonly dataDir: string;
  readonly resolveRuntime: () => AgyRuntimeSpec;
  readonly runUsageImpl?: (homePath: string, runtime: AgyRuntimeSpec) => Promise<string>;
  readonly queryHubQuotaImpl?: HubQuotaProvider;
  readonly nowImpl?: () => number;
  readonly ttlMs?: number;
}

/**
 * Antigravity 账号额度查询服务（纯官方 CLI 通道）。
 *
 * 安全设计：
 * - 零自定义 HTTP / TLS / User-Agent 模拟，不直接访问任何 `cloudcode-pa` 私有接口；
 * - 所有额度查询均通过官方 `agy usage --json` 在对应账号的影子 HOME 中执行，复用官方完整路由、鉴权与刷新链路；
 * - 严格串行（并发度 1）+ 30 分钟本地落盘缓存 + 单飞去重，避免多号同 IP 并发突发请求；
 * - 套餐等级（Google AI Ultra / Pro 等）在正常 ACP 会话握手时被动记录，不额外发接口。
 */
export class AgyQuotaService {
  private readonly cacheFile: string;
  private readonly settingsFile: string;
  private readonly resolveRuntime: () => AgyRuntimeSpec;
  private readonly runUsageImpl: (homePath: string, runtime: AgyRuntimeSpec) => Promise<string>;
  private hubQuotaProvider: HubQuotaProvider | null;
  private readonly nowImpl: () => number;
  private readonly fixedTtlMs: number | null;
  private refreshIntervalMinutes: number | null = null;
  private cache: QuotaCacheMap | null = null;
  private readonly inFlight = new Map<string, Promise<AgyAccountQuota>>();

  constructor(options: AgyQuotaServiceOptions) {
    this.cacheFile = path.join(options.dataDir, "agy-quota-cache.json");
    this.settingsFile = path.join(options.dataDir, "agy-quota-settings.json");
    this.resolveRuntime = options.resolveRuntime;
    this.runUsageImpl = options.runUsageImpl ?? defaultRunUsageViaAgy;
    this.hubQuotaProvider = options.queryHubQuotaImpl ?? null;
    this.nowImpl = options.nowImpl ?? (() => Date.now());
    this.fixedTtlMs = options.ttlMs ?? null;
  }

  setHubQuotaProvider(provider: HubQuotaProvider | null): void {
    this.hubQuotaProvider = provider;
  }

  getRefreshIntervalMinutes(): number {
    if (this.refreshIntervalMinutes !== null) return this.refreshIntervalMinutes;
    this.refreshIntervalMinutes = loadQuotaSettingsFile(this.settingsFile);
    return this.refreshIntervalMinutes;
  }

  setRefreshIntervalMinutes(minutes: number): number {
    const normalized = normalizeQuotaRefreshIntervalMinutes(minutes);
    this.refreshIntervalMinutes = normalized;
    try {
      const tmp = `${this.settingsFile}.tmp`;
      fs.writeFileSync(
        tmp,
        JSON.stringify({ refreshIntervalMinutes: normalized, updatedAt: new Date(this.nowImpl()).toISOString() }, null, 2),
      );
      fs.renameSync(tmp, this.settingsFile);
    } catch {
      // ignore persistence error
    }
    return normalized;
  }

  private getEffectiveTtlMs(): number {
    if (this.fixedTtlMs !== null) return this.fixedTtlMs;
    const mins = this.getRefreshIntervalMinutes();
    return mins > 0 ? mins * 60_000 : QUOTA_TTL_MS;
  }

  getCached(accountId: string): AgyAccountQuota | null {
    return this.loadCache()[accountId] ?? null;
  }

  getAllCached(): Readonly<Record<string, AgyAccountQuota>> {
    return { ...this.loadCache() };
  }

  /** 在 ACP 会话建立时顺手记录官方返回的套餐信息（零额外请求）。 */
  recordPlanTier(accountId: string, planTier: string | null, planTierId: string | null): void {
    const cleanName = planTier?.trim() || null;
    const cleanId = planTierId?.trim() || null;
    if (!cleanName && !cleanId) return;
    const previous = this.getCached(accountId);
    if (previous && previous.planTier === cleanName && previous.planTierId === cleanId) {
      return;
    }
    const next: AgyAccountQuota = {
      accountId,
      planTier: cleanName ?? previous?.planTier ?? null,
      planTierId: cleanId ?? previous?.planTierId ?? null,
      projectId: previous?.projectId ?? null,
      groups: previous?.groups ?? [],
      credits: previous?.credits ?? [],
      checkedAt: previous?.checkedAt ?? new Date(this.nowImpl()).toISOString(),
      error: previous?.error ?? null,
    };
    this.persistEntry(next);
  }

  /** 在活跃 agy acp 会话执行 `/usage` 时被动刷新该账户的额度缓存（零子进程开销）。 */
  recordAcpUsageMarkdown(accountId: string, markdown: string): AgyAccountQuota | null {
    const requestedAtMs = this.nowImpl();
    const groups = parseAgyAcpUsageMarkdown(markdown, requestedAtMs);
    if (groups.length === 0) return null;
    const previous = this.getCached(accountId);
    const next: AgyAccountQuota = {
      accountId,
      planTier: previous?.planTier ?? null,
      planTierId: previous?.planTierId ?? null,
      projectId: previous?.projectId ?? null,
      groups,
      credits: previous?.credits ?? [],
      checkedAt: new Date(requestedAtMs).toISOString(),
      error: null,
    };
    this.persistEntry(next);
    return next;
  }

  deleteCached(accountId: string): void {
    const current = this.loadCache();
    if (!(accountId in current)) return;
    const next: QuotaCacheMap = { ...current };
    delete next[accountId];
    this.cache = next;
    try {
      const tmp = `${this.cacheFile}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.cacheFile);
    } catch {
      // ignore
    }
  }

  async queryAccount(account: AgyAccount, force = false): Promise<AgyAccountQuota> {
    const existing = this.getCached(account.id);
    if (
      !force &&
      existing &&
      !existing.error &&
      existing.groups.length > 0 &&
      this.nowImpl() - Date.parse(existing.checkedAt) < this.getEffectiveTtlMs()
    ) {
      return existing;
    }

    const pending = this.inFlight.get(account.id);
    if (pending) return pending;

    const promise = this.fetchAccountQuota(account, existing).finally(() => {
      this.inFlight.delete(account.id);
    });
    this.inFlight.set(account.id, promise);
    return promise;
  }

  /** 严格串行查询，避免多账号同 IP 并发突发请求。 */
  async queryAll(
    accounts: readonly AgyAccount[],
    force = false,
  ): Promise<readonly AgyAccountQuota[]> {
    const results: AgyAccountQuota[] = [];
    for (const account of accounts) {
      results.push(await this.queryAccount(account, force));
    }
    return results;
  }

  /**
   * 毫秒级 Hub 实时刷新（仅通过本地 `agy --hub` Connect-RPC，绝不触发慢速 CLI 子进程）：
   * 仅对匹配本地 Hub 的账号在缓存缺失、非 Hub 来源、报错或超过 `maxAgeMs` 时刷新，
   * 其余多账号影子池保持缓存不动，兼顾实时性与零封号风险。
   */
  async refreshHubMatchedAccountsIfStale(
    accounts: readonly AgyAccount[],
    maxAgeMs = 10_000,
  ): Promise<readonly AgyAccountQuota[]> {
    if (!this.hubQuotaProvider) return [];
    const updated: AgyAccountQuota[] = [];
    const now = this.nowImpl();
    for (const account of accounts) {
      const existing = this.getCached(account.id);
      const checkedMs = existing ? Date.parse(existing.checkedAt) : NaN;
      const isFreshHub =
        existing !== null &&
        existing.source === "hub" &&
        !existing.error &&
        existing.groups.length > 0 &&
        Number.isFinite(checkedMs) &&
        now - checkedMs < maxAgeMs;
      if (isFreshHub) continue;

      const existingInFlight = this.inFlight.get(account.id);
      if (existingInFlight) {
        const res = await existingInFlight.catch(() => null);
        if (res) updated.push(res);
        continue;
      }

      const promise = (async (): Promise<AgyAccountQuota | null> => {
        try {
          const hubQuota = await this.hubQuotaProvider!(account, existing);
          if (hubQuota && hubQuota.groups.length > 0 && !hubQuota.error) {
            this.persistEntry(hubQuota);
            return hubQuota;
          }
        } catch {
          // Hub 离线或超时静默跳过，不回退 CLI
        }
        return null;
      })();

      const wrapped = promise.then((r) => r ?? existing ?? {
        accountId: account.id,
        planTier: null,
        planTierId: null,
        projectId: null,
        groups: [],
        credits: [],
        checkedAt: new Date(this.nowImpl()).toISOString(),
        error: null,
      });
      this.inFlight.set(account.id, wrapped);
      try {
        const res = await promise;
        if (res) updated.push(res);
      } finally {
        this.inFlight.delete(account.id);
      }
    }
    return updated;
  }

  private async fetchAccountQuota(
    account: AgyAccount,
    previous: AgyAccountQuota | null,
  ): Promise<AgyAccountQuota> {
    const requestedAtMs = this.nowImpl();
    const checkedAt = new Date(requestedAtMs).toISOString();

    // 优先走 agy --hub Connect-RPC 59ms 快路径（仅当 Hub 登录邮箱/主目录匹配该账号时命中，否则自动回退 CLI）
    if (this.hubQuotaProvider) {
      try {
        const hubQuota = await this.hubQuotaProvider(account, previous);
        if (hubQuota && hubQuota.groups.length > 0 && !hubQuota.error) {
          this.persistEntry(hubQuota);
          return hubQuota;
        }
      } catch {
        // Hub 未就绪或超时时静默回退官方 CLI
      }
    }

    try {
      const stdout = await this.runUsageImpl(account.homePath, this.resolveRuntime());
      const groups = parseAgyUsage(stdout, requestedAtMs);
      if (groups.length === 0) {
        return this.saveFailure(account.id, previous, checkedAt, "官方 agy usage 未返回额度明细");
      }

      const quota: AgyAccountQuota = {
        accountId: account.id,
        planTier: previous?.planTier ?? null,
        planTierId: previous?.planTierId ?? null,
        projectId: previous?.projectId ?? null,
        groups,
        credits: previous?.credits ?? [],
        checkedAt,
        error: null,
        source: "cli",
        latencyMs: Math.max(0, this.nowImpl() - requestedAtMs),
      };
      this.persistEntry(quota);
      return quota;
    } catch (err) {
      return this.saveFailure(account.id, previous, checkedAt, formatQuotaError(err));
    }
  }

  private saveFailure(
    accountId: string,
    previous: AgyAccountQuota | null,
    checkedAt: string,
    error: string,
  ): AgyAccountQuota {
    const quota: AgyAccountQuota = {
      accountId,
      planTier: previous?.planTier ?? null,
      planTierId: previous?.planTierId ?? null,
      projectId: previous?.projectId ?? null,
      groups: previous?.groups ?? [],
      credits: previous?.credits ?? [],
      checkedAt,
      error,
    };
    this.persistEntry(quota);
    return quota;
  }

  private loadCache(): QuotaCacheMap {
    if (this.cache) return this.cache;
    this.cache = parseCacheFile(this.cacheFile);
    return this.cache;
  }

  private persistEntry(entry: AgyAccountQuota): void {
    const next: QuotaCacheMap = {
      ...this.loadCache(),
      [entry.accountId]: entry,
    };
    this.cache = next;
    try {
      const tmp = `${this.cacheFile}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.cacheFile);
    } catch {
      // 缓存写盘失败不影响当次响应
    }
  }
}

function loadQuotaSettingsFile(file: string): number {
  try {
    const raw = JSON.parse(fs.readFileSync(file, "utf8")) as { refreshIntervalMinutes?: unknown };
    return normalizeQuotaRefreshIntervalMinutes(raw?.refreshIntervalMinutes);
  } catch {
    return DEFAULT_QUOTA_REFRESH_MINUTES;
  }
}

function parseCacheFile(file: string): QuotaCacheMap {
  let raw: unknown;
  try {
    raw = JSON.parse(fs.readFileSync(file, "utf8"));
  } catch {
    return {};
  }
  if (!raw || typeof raw !== "object") return {};
  const out: QuotaCacheMap = {};
  for (const [accountId, value] of Object.entries(raw as Record<string, unknown>)) {
    if (!value || typeof value !== "object") continue;
    const entry = value as Partial<AgyAccountQuota>;
    if (!Array.isArray(entry.groups) || typeof entry.checkedAt !== "string") continue;
    out[accountId] = {
      accountId,
      planTier: typeof entry.planTier === "string" ? entry.planTier : null,
      planTierId: typeof entry.planTierId === "string" ? entry.planTierId : null,
      projectId: typeof entry.projectId === "string" ? entry.projectId : null,
      groups: entry.groups,
      credits: Array.isArray(entry.credits) ? entry.credits : [],
      checkedAt: entry.checkedAt,
      error: typeof entry.error === "string" ? entry.error : null,
      ...(entry.source === "hub" || entry.source === "cli" ? { source: entry.source } : {}),
      ...(typeof entry.latencyMs === "number" ? { latencyMs: entry.latencyMs } : {}),
      ...(typeof entry.planName === "string" ? { planName: entry.planName } : {}),
      ...(typeof entry.availablePromptCredits === "number" ? { availablePromptCredits: entry.availablePromptCredits } : {}),
      ...(typeof entry.availableFlowCredits === "number" ? { availableFlowCredits: entry.availableFlowCredits } : {}),
      ...(Array.isArray(entry.modelQuotas) ? { modelQuotas: entry.modelQuotas } : {}),
    };
  }
  return out;
}

function formatQuotaError(err: unknown): string {
  const raw = err instanceof Error ? err.message : String(err ?? "");
  if (/not logged in|please sign in|auth_required|401/i.test(raw)) {
    return "登录态已过期，请重新登录该账号";
  }
  if (/verify your account|not eligible for antigravity|eligibility check failed/i.test(raw)) {
    return "账号需要验证或暂不可用（Verify your account to continue）";
  }
  if (/403|permission_denied|suspended|disabled/i.test(raw)) {
    return "无权访问额度接口（账号可能受限或被停用）";
  }
  if (/timed?\s*out|etimedout|killed/i.test(raw)) {
    return "查询额度超时";
  }
  const firstLine = raw
    .split("\n")
    .map((line) => line.trim())
    .find((line) => line.length > 0);
  return firstLine ? firstLine.slice(0, 180) : "查询额度失败";
}
