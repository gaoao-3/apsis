import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { ThreadSummary, ThreadSwarmSummary } from "../types.ts";
import {
  AgySubagentError,
  parseSubagentTranscriptDetailed,
  type AgySubagentStatus,
  type AgySubagentTranscript,
} from "../agy/subagentTranscript.ts";

/**
 * Antigravity Hub Swarm v2 — Zero-Sidecar Native Swarm Board Reader.
 *
 * Reads the open read-only file contract of Antigravity's builtin `swarm` / `swarm_board`:
 * `<appData>/brain/<coordinatorConv>/.system_generated/swarm/`
 * - `swarm.json` (version, backend, swarm_id, created_at, optional title/db)
 * - `members.json` (roster, roles, desired_state, phase, applied_model/model/desired_model,
 *    workspace_mode/workspace, wake_mode, wait_since, last_read_seq, killed, channels)
 * - `plan.json` (Overview v2: goal.{title, line}, tasks, threads)
 * - `view.json` (legacy narrator overview capped at 64 KB with torn-write last-good cache,
 *    running_summary, now, progress, reel.frames, attention, workstreams, milestones, risks)
 * - `board.jsonl` (append-only feed `{seq, agent, text, time, kind?, channel?, control?, ...}`
 *    with channel registry/control ops, `@name`/`@#channel`/`#seq`/tags/`Screenshot:` extraction)
 * - `<memberConv>/.system_generated/logs/transcript.jsonl` (authoritative transcript-first status,
 *    background non-daemon `run_command` + undelivered stop detection, current turn activity)
 *
 * Security: Every resolved conversation, transcript, and screenshot path is strictly verified
 * via `realpathSync` to remain inside `realpathSync(<brainRoot>)`.
 */

const MAX_VIEW_JSON_BYTES = 64 * 1024;
const MAX_PLAN_JSON_BYTES = 256 * 1024;
const DEFAULT_BOARD_LIMIT = 300;
const MAX_BOARD_LIMIT = 500;
const MAX_BOARD_POST_CHARS = 4000;
const MAX_TRANSCRIPT_TAIL_BYTES = 256 * 1024;
const MAX_FULL_TRANSCRIPT_BYTES = 16 * 1024 * 1024;
const MAX_COMPACT_TRANSCRIPT_BYTES = 8 * 1024 * 1024;
const MAX_SCREENSHOT_BYTES = 8 * 1024 * 1024;
const MAX_SCREENSHOT_FRAMES = 24;
const MAX_SCREENSHOT_CAPTION_CHARS = 80;
const STUCK_THRESHOLD_MS = 10 * 60 * 1000;
const TOOL_ERROR_SETTLE_MS = 60 * 1000;
const SWARM_SUMMARY_CACHE_TTL_MS = 1500;

export const DEFAULT_OPEN_BOARD_URI = "sidecar://swarm/swarm_board/?auto_open=false";

export type SwarmMemberStatus =
  | "working"
  | "waiting"
  | "stopped"
  | "killed"
  | "stuck"
  | "error"
  | "quota";

export interface SwarmMemberInfo {
  readonly name: string;
  readonly conversationId: string;
  readonly model: string | null;
  readonly role: string; // "coordinator" | "worker" | "narrator" | "monitor" | ...
  readonly isRoleWorker: boolean;
  readonly status: SwarmMemberStatus;
  readonly wakeMode: string | null;
  readonly unreadCount: number;
  readonly lastReadSeq: number;
  readonly stepCount: number;
  readonly activity: string | null;
  readonly activityKind: "tool" | "thinking" | null;
  readonly background: boolean;
  readonly lastError: string | null;
  readonly quotaWarning: string | null;
  readonly killed: boolean;
  readonly updatedAtMs: number | null;
  readonly task?: string | null;
  readonly phase?: string | null;
  readonly waitSince?: number | null;
  readonly workspaceMode?: string | null;
  readonly workspacePath?: string | null;
  readonly desiredModel?: string | null;
  readonly channels: readonly string[];
  readonly mentionsOnly?: boolean | null;
  readonly lastPostSeq?: number | null;
}

export interface SwarmBoardControl {
  readonly op: "create" | "archive" | "subscribe" | "unsubscribe";
  readonly channel: string;
  readonly topic?: string | null;
  readonly members?: readonly string[];
}

export interface SwarmScreenshotItem {
  readonly id: string;
  readonly seq: number;
  readonly agent: string;
  readonly channel: string;
  readonly caption: string;
  readonly time: string | null;
  readonly fileName: string;
  readonly mimeType: string;
  readonly assetUrl: string;
  readonly source: "reel" | "post";
}

export interface SwarmChannelInfo {
  readonly name: string;
  readonly topic: string | null;
  readonly createdBy: string | null;
  readonly archived: boolean;
  readonly postCount: number;
  readonly headSeq: number;
  readonly subscriberCount: number;
  readonly updatedAt: string | null;
}

export interface SwarmBoardPost {
  readonly seq: number;
  readonly agent: string;
  readonly text: string;
  readonly time: string | null;
  readonly timeMs: number | null;
  readonly mentions: readonly string[];
  readonly channelMentions: readonly string[];
  readonly seqRefs: readonly number[];
  readonly tags: readonly string[];
  readonly kind?: string | null;
  readonly channel: string;
  readonly control?: SwarmBoardControl | null;
  readonly screenshots: readonly SwarmScreenshotItem[];
  readonly requestId?: string | null;
  readonly authorConversationId?: string | null;
}

export interface SwarmAttentionItem {
  readonly id: string;
  readonly kind: "decision" | "failure" | "review" | "stuck" | "quota" | "error" | "fyi";
  readonly severity: "high" | "med" | "low";
  readonly title: string;
  readonly why: string;
  readonly targetMember: string | null;
  readonly targetSeq: number | null;
}

export interface SwarmWorkstreamProgress {
  readonly done: number;
  readonly total: number;
  readonly label?: string | null;
}

export interface SwarmWorkstreamItem {
  readonly id: string;
  readonly title: string;
  readonly owners: readonly string[];
  readonly state: "queued" | "active" | "blocked" | "review" | "done" | "failed";
  readonly note: string;
  readonly progress?: SwarmWorkstreamProgress | null;
}

export interface SwarmOverviewData {
  readonly headline: string;
  readonly summary?: string | null;
  readonly runningSummary?: string | null;
  readonly source?: "view" | "plan";
  readonly phaseLabel: string | null;
  readonly phaseIndex: number | null;
  readonly phaseTotal: number | null;
  readonly asOfSeq: number;
  readonly updatedAt: string | null;
  readonly now?: Readonly<Record<string, string>> | null;
  readonly attention: readonly SwarmAttentionItem[];
  readonly workstreams: readonly SwarmWorkstreamItem[];
  readonly milestones: readonly string[];
  readonly risks: readonly string[];
}

export interface SwarmPlanThread {
  readonly id: string;
  readonly title: string;
  readonly goal: string;
  readonly tasks: readonly string[];
  readonly status?: string | null;
  readonly summary?: string | null;
}

export interface SwarmPlanData {
  readonly goalTitle: string | null;
  readonly goalLine: string | null;
  readonly tasks: Readonly<Record<string, string>>;
  readonly threads: readonly SwarmPlanThread[];
  readonly updatedAt: string | null;
}

export interface SwarmMetaData {
  readonly version: number | null;
  readonly backend: string | null;
  readonly swarmId: string | null;
  readonly createdAt: string | null;
  readonly title?: string | null;
  readonly db?: string | null;
}

export interface SwarmStallInfo {
  readonly seq: number;
  readonly agent: string;
  readonly text: string;
  readonly time: string | null;
}

export interface SwarmSnapshot {
  readonly found: boolean;
  readonly coordinatorConvId: string | null;
  readonly title: string;
  readonly headSeq: number;
  readonly workingCount: number;
  readonly waitingCount: number;
  readonly stoppedCount: number;
  readonly stuckCount: number;
  readonly quotaCount: number;
  readonly errorCount: number;
  readonly killedCount: number;
  readonly totalWorkers: number;
  readonly closed: boolean;
  readonly needsYou: boolean;
  readonly stall: SwarmStallInfo | null;
  readonly openBoardUri: string;
  readonly narratorState: "absent" | "working" | "waiting" | "killed" | "paused";
  readonly overview: SwarmOverviewData | null;
  readonly plan?: SwarmPlanData | null;
  readonly swarmMeta?: SwarmMetaData | null;
  readonly channels: readonly SwarmChannelInfo[];
  readonly screenshots: readonly SwarmScreenshotItem[];
  readonly systemAttention: readonly SwarmAttentionItem[];
  readonly members: readonly SwarmMemberInfo[];
  readonly posts: readonly SwarmBoardPost[];
  readonly hasMorePosts: boolean;
  readonly fetchedAt: string;
}

export interface SwarmSummaryBrief {
  readonly coordinatorConvId: string;
  readonly title: string;
  readonly headSeq: number;
  readonly memberCount: number;
  readonly workingCount: number;
  readonly updatedAtMs: number;
}

export interface SwarmSnapshotQueryOptions {
  readonly brainRoots?: readonly string[];
  readonly nowMs?: number;
  readonly threadId?: string | null;
  readonly channel?: string | null;
  readonly since?: number | null;
  readonly before?: number | null;
  readonly limit?: number | null;
}

export interface SwarmScreenshotAsset {
  readonly id: string;
  readonly fileName: string;
  readonly mimeType: string;
  readonly buffer: Buffer;
  readonly etag: string;
}

export interface SwarmMemberTranscriptResult extends AgySubagentTranscript {
  readonly member: SwarmMemberInfo;
}

export type SwarmBoardCanonicalTab = "overview" | "members" | "board" | "timeline";

export interface ParsedSidecarSwarmUri {
  readonly valid: boolean;
  readonly action: string;
  readonly coordinatorConvId: string | null;
  readonly tab: SwarmBoardCanonicalTab | null;
  readonly channel: string | null;
  readonly seq: number | null;
  readonly member: string | null;
}

export class SwarmAssetError extends Error {
  readonly code: "INVALID_ID" | "NOT_FOUND" | "FORBIDDEN" | "TOO_LARGE";

  constructor(code: SwarmAssetError["code"], message: string) {
    super(message);
    this.name = "SwarmAssetError";
    this.code = code;
  }
}

const VALID_ATTENTION_KINDS = new Set([
  "decision",
  "failure",
  "review",
  "stuck",
  "quota",
  "error",
  "fyi",
]);
const VALID_SEVERITIES = new Set(["high", "med", "low"]);
const VALID_WORKSTREAM_STATES = new Set(["queued", "active", "blocked", "review", "done", "failed"]);
const VALID_CHANNEL_NAME_RE = /^[a-z][a-z0-9-]{0,23}$/;
const RESERVED_CHANNEL_NAMES = new Set(["main", "all", "here"]);
const QUOTA_ERROR_RE = /RESOURCE_EXHAUSTED|quota|\b429\b|exhausted your capacity|rate.?limit/i;
const SCREENSHOT_LINE_RE =
  /^\s*(?:[-*]\s*)?screenshot:\s*`?(\/[^\s`|]+\.(?:png|jpe?g|webp))`?\s*(?:\|\s*(.+?))?\s*$/gim;
const COORDINATOR_DONE_RE = /^(@[A-Za-z0-9_-]+[\s,:–—-]*)*(?:\*\*|\*|`|_)?\[done\]/i;
const ALLOWED_SCREENSHOT_MIME_BY_EXT: Readonly<Record<string, string>> = {
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
};

let configuredExtraBrainRoots: string[] = [];

interface CachedBrainRoots {
  readonly key: string;
  readonly checkedAtMs: number;
  readonly roots: readonly string[];
}
const BRAIN_ROOTS_CACHE_TTL_MS = 30_000;
let cachedBrainRoots: CachedBrainRoots | null = null;

/**
 * Registers additional host `<appData>/brain` directories (e.g. custom `APSIS_DATA_DIR` managed
 * profile or legacy shadow account homes) to include in Swarm discovery.
 */
export function configureExtraSwarmBrainRoots(roots: readonly string[]): void {
  const clean = new Set<string>();
  for (const raw of roots) {
    const trimmed = raw.trim();
    if (!trimmed) continue;
    clean.add(path.resolve(trimmed));
  }
  configuredExtraBrainRoots = Array.from(clean);
  cachedBrainRoots = null;
}

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

function asInt(v: unknown, fallback = 0): number {
  if (typeof v === "number" && Number.isFinite(v)) return Math.trunc(v);
  if (typeof v === "string" && v.trim()) {
    const n = Number(v);
    if (Number.isFinite(n)) return Math.trunc(n);
  }
  return fallback;
}

function unquoteArgString(raw: unknown): string | null {
  const s = asStr(raw);
  if (!s) return null;
  if ((s.startsWith('"') && s.endsWith('"')) || (s.startsWith("'") && s.endsWith("'"))) {
    try {
      const parsed = JSON.parse(s);
      if (typeof parsed === "string" && parsed.trim()) return parsed.trim();
    } catch {
      const inner = s.slice(1, -1).trim();
      return inner || null;
    }
  }
  return s;
}

function safeMtimeMs(filePath: string): number {
  try {
    return fs.statSync(filePath).mtimeMs;
  } catch {
    return 0;
  }
}

export function parseBoardTimeMs(raw: string | null): number | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  // Native LS board time: "YYYY-MM-DD HH:MM:SS" in host local tz
  const localMatch = /^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?$/.exec(trimmed);
  if (localMatch) {
    const y = Number(localMatch[1]);
    const mo = Number(localMatch[2]) - 1;
    const d = Number(localMatch[3]);
    const h = Number(localMatch[4]);
    const mi = Number(localMatch[5]);
    const s = Number(localMatch[6]);
    const ms = localMatch[7] ? Number(localMatch[7].slice(0, 3).padEnd(3, "0")) : 0;
    const dt = new Date(y, mo, d, h, mi, s, ms).getTime();
    return Number.isFinite(dt) ? Math.trunc(dt) : null;
  }
  const parsed = Date.parse(trimmed);
  return Number.isFinite(parsed) ? Math.trunc(parsed) : null;
}

/**
 * Resolves candidate `<appData>/brain` directories on the host.
 */
export function resolveBrainRoots(explicitBrainRoots?: readonly string[]): string[] {
  if (explicitBrainRoots && explicitBrainRoots.length > 0) {
    const out: string[] = [];
    for (const r of explicitBrainRoots) {
      try {
        if (fs.statSync(r).isDirectory()) out.push(fs.realpathSync(r));
      } catch {
        // skip
      }
    }
    return Array.from(new Set(out));
  }

  const envAppData = process.env.ANTIGRAVITY_SIDECAR_APP_DATA_DIR || process.env.ANTIGRAVITY_EXECUTABLE_DATA_DIR || "";
  const envGeminiHome = process.env.GEMINI_HOME?.trim() || "";
  const cacheKey = `${envAppData}|${envGeminiHome}|${configuredExtraBrainRoots.join(",")}`;
  const nowMs = Date.now();
  if (
    cachedBrainRoots &&
    cachedBrainRoots.key === cacheKey &&
    nowMs - cachedBrainRoots.checkedAtMs < BRAIN_ROOTS_CACHE_TTL_MS
  ) {
    return [...cachedBrainRoots.roots];
  }

  const candidates = new Set<string>();
  if (envAppData) candidates.add(path.join(envAppData, "brain"));
  if (envGeminiHome) {
    candidates.add(path.join(envGeminiHome, "antigravity-cli", "brain"));
    candidates.add(path.join(envGeminiHome, "antigravity-acp", "brain"));
    candidates.add(path.join(envGeminiHome, "brain"));
  }

  const geminiDir = path.join(os.homedir(), ".gemini");
  candidates.add(path.join(geminiDir, "antigravity-cli", "brain"));
  candidates.add(path.join(geminiDir, "antigravity", "brain"));
  candidates.add(path.join(os.homedir(), ".keycode", "antigravity", "profile", "antigravity-acp", "brain"));

  for (const extra of configuredExtraBrainRoots) {
    candidates.add(extra);
  }

  try {
    for (const entry of fs.readdirSync(geminiDir, { withFileTypes: true })) {
      if (entry.isDirectory()) {
        candidates.add(path.join(geminiDir, entry.name, "brain"));
      }
    }
  } catch {
    // ignore missing ~/.gemini
  }

  const out: string[] = [];
  for (const dir of candidates) {
    try {
      if (fs.statSync(dir).isDirectory()) out.push(fs.realpathSync(dir));
    } catch {
      // skip
    }
  }
  const deduped = Array.from(new Set(out));
  cachedBrainRoots = { key: cacheKey, checkedAtMs: nowMs, roots: deduped };
  return [...deduped];
}

/**
 * Validates that a conversation ID is a flat safe segment, `v1/<realm>/<actor>/<leaf>`,
 * or `v2/<realm>/<actor>/<hint>/<leaf>` and resolves strictly inside `brainRoot` via `realpathSync`.
 */
export function resolveSafeConvDir(brainRoot: string, convId: string): string | null {
  const clean = convId.trim();
  if (!clean || clean.includes("\0") || clean.includes("\\") || clean.includes("..")) {
    return null;
  }
  const segments = clean.split("/");
  const validShape =
    segments.length === 1 ||
    (segments.length === 4 && segments[0] === "v1") ||
    (segments.length === 5 && segments[0] === "v2");
  if (!validShape) {
    return null;
  }
  for (const seg of segments) {
    if (!seg || seg === "." || seg === ".." || !/^[A-Za-z0-9._-]+$/.test(seg)) {
      return null;
    }
  }
  try {
    const realRoot = fs.realpathSync(brainRoot);
    const candidate = path.join(realRoot, ...segments);
    const realCandidate = fs.realpathSync(candidate);
    if (realCandidate !== realRoot && realCandidate.startsWith(realRoot + path.sep)) {
      return realCandidate;
    }
  } catch {
    return null;
  }
  return null;
}

/** Strip fenced code blocks and inline code spans so prose/code examples aren't misparsed as Swarm mentions/tags. */
export function stripMarkdownCodeSpans(text: string): string {
  return text
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/~~~[\s\S]*?~~~/g, " ")
    .replace(/`[^`\r\n]+`/g, " ");
}

export function extractBoardMentions(text: string): string[] {
  const cleaned = stripMarkdownCodeSpans(text);
  const mentions = new Set<string>();
  const regex = /(^|[^\p{L}\p{N}_-])@([\p{L}\p{N}_-]+)/gu;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(cleaned)) !== null) {
    const token = m[2]?.trim().toLowerCase();
    if (token && token.length <= 32) mentions.add(token);
  }
  return Array.from(mentions);
}

export function extractChannelMentions(text: string): string[] {
  const cleaned = stripMarkdownCodeSpans(text);
  const channels = new Set<string>();
  const regex = /(^|[^\p{L}\p{N}_-])@#([a-z][a-z0-9-]{0,23})(?![\p{L}\p{N}_-])/giu;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(cleaned)) !== null) {
    const ch = m[2]?.trim().toLowerCase();
    if (ch && !RESERVED_CHANNEL_NAMES.has(ch)) channels.add(ch);
  }
  return Array.from(channels);
}

export function extractSeqRefs(text: string, maxSeq?: number): number[] {
  const cleaned = stripMarkdownCodeSpans(text);
  const refs = new Set<number>();
  const regex = /(^|[^\p{L}\p{N}_&#/-])#([1-9]\d{0,8})(?![\p{L}\p{N}_-])/gu;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(cleaned)) !== null) {
    const n = Number(m[2]);
    if (!Number.isInteger(n) || n <= 0) continue;
    if (maxSeq !== undefined && maxSeq > 0 && n > maxSeq) continue;
    refs.add(n);
  }
  return Array.from(refs);
}

export function extractPostTags(text: string): string[] {
  const cleaned = stripMarkdownCodeSpans(text);
  const found = new Set<string>();
  for (const rawLine of cleaned.split(/\r?\n/)) {
    const trimmed = rawLine.trim();
    if (!trimmed) continue;
    // Only recognize protocol status tags at line/post header prefix (after optional leading @mentions / @#channels),
    // preventing false badges from prose/parenthetical references such as "(crash-auditor's [done] at 23:41)".
    const afterMentions = trimmed.replace(/^(?:@(?:#?[\p{L}\p{N}_-]+)\s*[,:]?\s*)+/iu, "");
    const prefixMatch = /^((?:\[(?:done|stall|quota|blocked)\]\s*)+)/i.exec(afterMentions);
    if (!prefixMatch?.[1]) continue;
    const tagRe = /\[(done|stall|quota|blocked)\]/gi;
    let m: RegExpExecArray | null;
    while ((m = tagRe.exec(prefixMatch[1])) !== null) {
      const tag = m[1]?.toLowerCase();
      if (tag) found.add(tag);
    }
  }
  const tags: string[] = [];
  for (const canonical of ["done", "stall", "quota", "blocked"]) {
    if (found.has(canonical)) tags.push(canonical);
  }
  return tags;
}

export function resolveMemberRole(name: string, rawRole: string | null): string {
  const cleaned = rawRole?.trim().toLowerCase() ?? "";
  if (cleaned && cleaned !== "worker") return cleaned;
  if (name.trim().toLowerCase() === "coordinator") return "coordinator";
  const roleMatch = /^(narrator|monitor)(?:-\d+)?$/i.exec(name.trim());
  if (roleMatch?.[1]) return roleMatch[1].toLowerCase();
  return "worker";
}

export function isRoleWorkerRole(role: string): boolean {
  const r = role.trim().toLowerCase();
  return r === "monitor" || r === "narrator";
}

function isMemberKilled(rawMember: Record<string, unknown>): boolean {
  if (rawMember.killed === true) return true;
  const phase = asStr(rawMember.phase)?.toUpperCase();
  const desired = asStr(rawMember.desired_state)?.toUpperCase();
  return phase === "KILLED" || desired === "KILLED";
}

function resolveMemberModel(
  rawMember: Record<string, unknown>,
  fallbackTranscriptModel: string | null = null,
): string | null {
  return (
    asStr(rawMember.applied_model) ??
    asStr(rawMember.model) ??
    asStr(rawMember.desired_model) ??
    fallbackTranscriptModel
  );
}

function normalizeChannelName(raw: string | null | undefined): string {
  const clean = (raw ?? "").trim().toLowerCase();
  if (!clean || clean === "main") return "main";
  return clean;
}

function readTailText(filePath: string, maxBytes: number): string {
  try {
    const st = fs.statSync(filePath);
    if (!st.isFile() || st.size === 0) return "";
    const start = Math.max(0, st.size - maxBytes);
    const len = st.size - start;
    const fd = fs.openSync(filePath, "r");
    try {
      const buf = Buffer.alloc(len);
      fs.readSync(fd, buf, 0, len, start);
      let text = buf.toString("utf8");
      if (start > 0) {
        const firstNl = text.indexOf("\n");
        if (firstNl >= 0) text = text.slice(firstNl + 1);
      }
      return text;
    } finally {
      fs.closeSync(fd);
    }
  } catch {
    return "";
  }
}

interface ParsedToolCallEntry {
  readonly name: string;
  readonly args: Record<string, unknown> | null;
}

interface ParsedToolCallSummary {
  readonly entries: readonly ParsedToolCallEntry[];
  readonly names: readonly string[];
  readonly focusText: string | null;
  readonly hasSwarmWait: boolean;
  readonly swarmWaitIndex: number;
  readonly swarmWaitMentionsOnly: boolean | null;
}

function extractPlannerToolCalls(record: Record<string, unknown>): ParsedToolCallSummary {
  const entries: ParsedToolCallEntry[] = [];
  const names: string[] = [];
  let focusText: string | null = null;
  let hasSwarmWait = false;
  let swarmWaitIndex = -1;
  let swarmWaitMentionsOnly: boolean | null = null;

  const rawCalls = Array.isArray(record.tool_calls)
    ? record.tool_calls
    : Array.isArray(record.toolCalls)
      ? record.toolCalls
      : [];
  for (const item of rawCalls) {
    const obj = asObj(item);
    if (!obj) continue;
    const name = asStr(obj.name) ?? asStr(obj.tool) ?? asStr(obj.toolName);
    if (!name) continue;
    const args = asObj(obj.args) ?? asObj(obj.arguments);
    const idx = names.length;
    entries.push({ name, args });
    names.push(name);
    if (name === "swarm_wait") {
      hasSwarmWait = true;
      swarmWaitIndex = idx;
      const rawMo = args?.mentions_only;
      if (rawMo === false || rawMo === "false") swarmWaitMentionsOnly = false;
      else if (rawMo === true || rawMo === "true") swarmWaitMentionsOnly = true;
      else swarmWaitMentionsOnly = true;
    }
    if (name === "update_focus") {
      const focus = unquoteArgString(args?.focus);
      if (focus) focusText = focus;
    }
  }
  return { entries, names, focusText, hasSwarmWait, swarmWaitIndex, swarmWaitMentionsOnly };
}

function isUiOnlySystemStep(rec: Record<string, unknown>): boolean {
  const type = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
  if (type !== "SYSTEM_MESSAGE") return false;
  const source = (asStr(rec.source) ?? "").toUpperCase();
  const status = (asStr(rec.status) ?? "").toUpperCase();
  const err = asStr(rec.error) ?? asStr(rec.errorMessage);
  const content = asStr(rec.content) ?? asStr(rec.text) ?? asStr(rec.message);
  const hasMedia = Array.isArray(rec.media) && rec.media.length > 0;
  return source === "SYSTEM_SDK" && status === "DONE" && !err && !content && !hasMedia;
}

function doesReplyAskUserQuestion(rawReply: string): boolean {
  if (!rawReply.trim()) return false;
  // Strip fenced code blocks, inline code, links, blockquotes, tables, headings
  let stripped = rawReply.replace(/```[\s\S]*?```/g, "");
  stripped = stripped.replace(/~~~[\s\S]*?~~~/g, "");
  stripped = stripped.replace(/`[^`]*`/g, "");
  stripped = stripped.replace(/\[([^\]]*)\]\([^)]*\)/g, "$1");
  const lines = stripped
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => {
      if (!l) return false;
      if (l.startsWith(">")) return false;
      if (l.startsWith("#")) return false;
      if (l.startsWith("|") && l.endsWith("|")) return false;
      if (/^[-*_]{3,}$/.test(l)) return false;
      return true;
    });
  const tailLine = lines[lines.length - 1];
  if (!tailLine) return false;
  const cleanTail = tailLine.replace(/[*_~)\]"'”’\s]+$/g, "");
  return cleanTail.endsWith("?") || cleanTail.endsWith("？");
}

function describeToolCallActivity(entry: ParsedToolCallEntry): string | null {
  const { name, args } = entry;
  if (name === "swarm_wait") return null;
  if (name === "update_focus") {
    return unquoteArgString(args?.focus);
  }
  const summary = unquoteArgString(args?.toolSummary) ?? unquoteArgString(args?.toolAction);
  if (summary) return summary.slice(0, 80);

  if (name === "run_command") {
    const cmd = unquoteArgString(args?.CommandLine) ?? unquoteArgString(args?.command);
    return cmd ? `运行 ${cmd.slice(0, 60)}` : "运行命令";
  }
  if (name === "read_file" || name === "view_file") {
    const p = unquoteArgString(args?.Path) ?? unquoteArgString(args?.path);
    return p ? `读取 ${path.basename(p)}` : "读取文件";
  }
  if (name === "edit_file" || name === "replace_file_content") {
    const p = unquoteArgString(args?.Path) ?? unquoteArgString(args?.path);
    return p ? `编辑 ${path.basename(p)}` : "编辑文件";
  }
  if (name === "write_file") {
    const p = unquoteArgString(args?.Path) ?? unquoteArgString(args?.path);
    return p ? `写入 ${path.basename(p)}` : "写入文件";
  }
  if (name === "grep_search" || name === "find_by_name" || name === "code_search") {
    const q = unquoteArgString(args?.Query) ?? unquoteArgString(args?.Pattern) ?? unquoteArgString(args?.query);
    return q ? `搜索 ${q.slice(0, 50)}` : "检索代码";
  }
  if (name === "swarm") {
    const action = unquoteArgString(args?.action) ?? "status";
    const target = unquoteArgString(args?.name) ?? unquoteArgString(args?.title);
    return target ? `swarm ${action} ${target}` : `swarm ${action}`;
  }
  if (name === "post_message") {
    const ch = unquoteArgString(args?.channel);
    return ch && ch !== "main" ? `发帖 #${ch}` : "发布看板消息";
  }
  if (name === "read_board") {
    return "读取看板";
  }
  return `调用 ${name}`;
}

function extractThinkingHeading(thinking: string | null): string | null {
  if (!thinking) return null;
  const re = /\*\*([^*\n]{2,80})\*\*/g;
  let last: string | null = null;
  let m: RegExpExecArray | null;
  while ((m = re.exec(thinking)) !== null) {
    const h = m[1]?.trim();
    if (h) last = h;
  }
  return last;
}

function readUndeliveredStopState(convDir: string): {
  readonly stoppedAll: boolean;
  readonly stoppedTaskIds: ReadonlySet<string>;
} {
  const undeliveredDir = path.join(convDir, ".system_generated", "messages", "undelivered");
  const stoppedTaskIds = new Set<string>();
  let stoppedAll = false;
  try {
    const entries = fs.readdirSync(undeliveredDir, { withFileTypes: true });
    for (const entry of entries.slice(0, 64)) {
      if (!entry.isFile()) continue;
      const fullPath = path.join(undeliveredDir, entry.name);
      try {
        const st = fs.statSync(fullPath);
        if (st.size === 0 || st.size > 64 * 1024) continue;
        const text = fs.readFileSync(fullPath, "utf8");
        if (/All your (?:subagents and )?background tasks have been stopped/i.test(text)) {
          stoppedAll = true;
        }
        const taskRe = /(?:task[_\s-]?id[:=\s]+|background task[^\n]*?)([A-Za-z0-9_-]{6,64})/gi;
        let m: RegExpExecArray | null;
        while ((m = taskRe.exec(text)) !== null) {
          if (m[1]) stoppedTaskIds.add(m[1]);
        }
      } catch {
        continue;
      }
    }
  } catch {
    // directory absent in normal case
  }
  return { stoppedAll, stoppedTaskIds };
}

function hasActiveBackgroundRunCommand(
  turnRecordsChronological: readonly Record<string, unknown>[],
  convDir: string,
): boolean {
  const pendingCalls: ParsedToolCallEntry[] = [];
  const activeBgTasks = new Set<string>();
  let hasAnonymousBg = false;

  for (const rec of turnRecordsChronological) {
    const type = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
    const source = (asStr(rec.source) ?? "").toUpperCase();
    const status = (asStr(rec.status) ?? "").toUpperCase();
    const content = asStr(rec.content) ?? asStr(rec.text) ?? asStr(rec.message) ?? "";

    if (type === "SYSTEM_MESSAGE") {
      if (/All your (?:subagents and )?background tasks have been stopped/i.test(content)) {
        activeBgTasks.clear();
        hasAnonymousBg = false;
        continue;
      }
      for (const tid of [...activeBgTasks]) {
        if (content.includes(tid)) {
          activeBgTasks.delete(tid);
        }
      }
      continue;
    }

    if (type.includes("PLANNER")) {
      const calls = extractPlannerToolCalls(rec);
      pendingCalls.push(...calls.entries);
      for (const c of calls.entries) {
        if (c.name === "manage_task") {
          const act = unquoteArgString(c.args?.Action)?.toLowerCase();
          const tid = unquoteArgString(c.args?.TaskId);
          if (act === "kill" && tid) activeBgTasks.delete(tid);
        }
      }
      continue;
    }

    if (source === "MODEL" || type.includes("TOOL") || type === "GENERIC") {
      const paired = pendingCalls.shift();
      const toolName = asStr(rec.tool) ?? asStr(rec.toolName) ?? paired?.name ?? "";
      if (toolName === "run_command") {
        const isDaemonRaw = paired?.args?.IsDaemon ?? paired?.args?.isDaemon;
        const isDaemon = isDaemonRaw === true || unquoteArgString(isDaemonRaw) === "true";
        if (!isDaemon) {
          const bgMatch = /background task with task id:\s*([^\s.,;)'"]+)/i.exec(content);
          if (bgMatch?.[1]) {
            activeBgTasks.add(bgMatch[1]);
          } else if (status === "RUNNING") {
            hasAnonymousBg = true;
          }
        }
      }
    }
  }

  if (activeBgTasks.size === 0 && !hasAnonymousBg) return false;
  const undelivered = readUndeliveredStopState(convDir);
  if (undelivered.stoppedAll) return false;
  for (const tid of undelivered.stoppedTaskIds) {
    activeBgTasks.delete(tid);
  }
  return activeBgTasks.size > 0 || hasAnonymousBg;
}

interface MemberTranscriptInspection {
  readonly status: SwarmMemberStatus;
  readonly stepCount: number;
  readonly activity: string | null;
  readonly activityKind: "tool" | "thinking" | null;
  readonly background: boolean;
  readonly lastError: string | null;
  readonly quotaWarning: string | null;
  readonly updatedAtMs: number | null;
  readonly transcriptModel: string | null;
  readonly mentionsOnly: boolean | null;
  readonly asksUserQuestion: boolean;
}

function inspectMemberTranscript(
  brainRoot: string,
  convId: string,
  killed: boolean,
  wakeMode: string | null,
  phase: string | null,
  nowMs: number,
  isCoordinator: boolean,
): MemberTranscriptInspection {
  const wakeLower = wakeMode?.trim().toLowerCase() ?? null;
  const phaseUpper = phase?.trim().toUpperCase() ?? null;
  const fallbackMentionsOnly =
    wakeLower === "mentions"
      ? true
      : wakeLower === "all" || wakeLower === "anything" || wakeLower === "any"
        ? false
        : null;

  if (killed) {
    return {
      status: "killed",
      stepCount: 0,
      activity: null,
      activityKind: null,
      background: false,
      lastError: null,
      quotaWarning: null,
      updatedAtMs: null,
      transcriptModel: null,
      mentionsOnly: fallbackMentionsOnly,
      asksUserQuestion: false,
    };
  }

  const fallbackWhenNoTranscript = (): MemberTranscriptInspection => {
    let status: SwarmMemberStatus;
    if (phaseUpper === "STOPPED") {
      status = "stopped";
    } else if (
      wakeLower === "mentions" ||
      wakeLower === "anything" ||
      wakeLower === "all" ||
      wakeLower === "any"
    ) {
      status = "waiting";
    } else {
      status = "working";
    }
    return {
      status,
      stepCount: 0,
      activity: status === "working" ? "正在执行" : null,
      activityKind: null,
      background: false,
      lastError: null,
      quotaWarning: null,
      updatedAtMs: null,
      transcriptModel: null,
      mentionsOnly: fallbackMentionsOnly,
      asksUserQuestion: false,
    };
  };

  const convDir = convId ? resolveSafeConvDir(brainRoot, convId) : null;
  if (!convDir) return fallbackWhenNoTranscript();

  const transcriptPath = path.join(convDir, ".system_generated", "logs", "transcript.jsonl");
  let mtimeMs: number | null = null;
  try {
    mtimeMs = Math.trunc(fs.statSync(transcriptPath).mtimeMs);
  } catch {
    return fallbackWhenNoTranscript();
  }

  const tail = readTailText(transcriptPath, MAX_TRANSCRIPT_TAIL_BYTES);
  const rawLines = tail.split("\n").filter((l) => l.trim().length > 0);
  const chronoRecords: Record<string, unknown>[] = [];
  for (const line of rawLines) {
    try {
      const obj = asObj(JSON.parse(line) as unknown);
      if (obj) chronoRecords.push(obj);
    } catch {
      // ignore torn EOF or invalid line
    }
  }

  if (chronoRecords.length === 0) return fallbackWhenNoTranscript();

  let stepCount = chronoRecords.length;
  let latestModel: string | null = null;
  let mentionsOnly: boolean | null = fallbackMentionsOnly;

  for (let i = chronoRecords.length - 1; i >= 0; i -= 1) {
    const rec = chronoRecords[i]!;
    if (typeof rec.step_index === "number" && Number.isFinite(rec.step_index)) {
      stepCount = Math.max(stepCount, Math.trunc(rec.step_index) + 1);
    }
    if (!latestModel) {
      latestModel = asStr(rec.model);
    }
    const t = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
    if (t.includes("PLANNER")) {
      const calls = extractPlannerToolCalls(rec);
      if (calls.hasSwarmWait && calls.swarmWaitMentionsOnly !== null && mentionsOnly === fallbackMentionsOnly) {
        mentionsOnly = calls.swarmWaitMentionsOnly;
      }
    }
  }

  // Filter out UI-only SYSTEM_SDK steps to find authoritative latest step
  const substantiveRecords = chronoRecords.filter((rec) => !isUiOnlySystemStep(rec));
  const lastRecord = substantiveRecords[substantiveRecords.length - 1] ?? chronoRecords[chronoRecords.length - 1]!;

  // Slice current turn (from latest USER_INPUT or prior swarm_wait boundary)
  let turnStartIdx = 0;
  for (let i = substantiveRecords.length - 1; i >= 0; i -= 1) {
    const rec = substantiveRecords[i]!;
    const t = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
    if (t === "USER_INPUT") {
      turnStartIdx = i;
      break;
    }
    if (i < substantiveRecords.length - 1 && t.includes("PLANNER")) {
      const calls = extractPlannerToolCalls(rec);
      // Stop at an earlier turn's swarm_wait (keep current turn's own trailing swarm_wait)
      if (calls.hasSwarmWait && i < substantiveRecords.length - 2) {
        turnStartIdx = i + 1;
        break;
      }
    }
  }
  const turnRecords = substantiveRecords.slice(turnStartIdx);

  // Extract quota warnings in current turn
  let quotaWarning: string | null = null;
  for (let i = turnRecords.length - 1; i >= 0; i -= 1) {
    const rec = turnRecords[i]!;
    const errText = asStr(rec.error) ?? asStr(rec.errorMessage) ?? "";
    const contentText = asStr(rec.content) ?? asStr(rec.summary) ?? asStr(rec.text) ?? "";
    const combined = `${errText} ${contentText}`.trim();
    if (combined && QUOTA_ERROR_RE.test(combined)) {
      quotaWarning = (errText || contentText).slice(0, 160);
      break;
    }
  }

  const lastType = (asStr(lastRecord.type) ?? asStr(lastRecord.kind) ?? "").toUpperCase();
  const lastStatus = (asStr(lastRecord.status) ?? "").toUpperCase();
  const lastErrText = asStr(lastRecord.error) ?? asStr(lastRecord.errorMessage);
  const lastToolName = asStr(lastRecord.tool) ?? asStr(lastRecord.toolName);
  const lastContent =
    asStr(lastRecord.summary) ?? asStr(lastRecord.text) ?? asStr(lastRecord.message) ?? asStr(lastRecord.content);
  const lastCreatedMs = parseBoardTimeMs(asStr(lastRecord.created_at)) ?? mtimeMs;

  let status: SwarmMemberStatus = "waiting";
  let lastError: string | null = null;
  let background = false;
  let asksUserQuestion = false;
  let hasExplicitFailure = false;

  // 1. Explicit failure / quota detection
  const isImmediateError = lastType.includes("ERROR") || Boolean(lastErrText);
  const isSettledToolError =
    !isImmediateError &&
    lastStatus === "ERROR" &&
    lastCreatedMs !== null &&
    nowMs - lastCreatedMs >= TOOL_ERROR_SETTLE_MS;

  if (isImmediateError || isSettledToolError) {
    hasExplicitFailure = true;
    const combined = `${lastErrText ?? ""} ${lastContent ?? ""}`;
    status = QUOTA_ERROR_RE.test(combined) ? "quota" : "error";
    lastError = (lastErrText ?? lastContent ?? "步骤执行失败").slice(0, 160);
    if (status === "quota" && !quotaWarning) quotaWarning = lastError;
  }

  // 2. Transcript-first turnEnded evaluation (transcript ALWAYS beats wake_mode!)
  if (!hasExplicitFailure) {
    let turnEnded = false;
    let finalReplyText = "";

    if (lastType.includes("PLANNER")) {
      const calls = extractPlannerToolCalls(lastRecord);
      if (lastStatus === "RUNNING" || lastStatus === "PENDING") {
        turnEnded = false;
      } else if (calls.names.length === 0) {
        turnEnded = true;
        finalReplyText = lastContent ?? "";
      } else if (
        calls.hasSwarmWait &&
        calls.names.every((n) => n === "swarm_wait" || n === "post_message" || n === "update_focus")
      ) {
        turnEnded = true;
      } else {
        turnEnded = false;
      }
    } else if (lastType === "USER_INPUT") {
      turnEnded = false;
    } else if (lastType === "SYSTEM_MESSAGE") {
      if (/All your (?:subagents and )?background tasks have been stopped/i.test(lastContent ?? "")) {
        turnEnded = true;
      } else {
        // Fresh wakeup message delivered to agent
        turnEnded = false;
      }
    } else {
      // GENERIC / TOOL_CALL / tool result step
      if (lastToolName === "swarm_wait" && (lastStatus === "DONE" || lastStatus === "COMPLETED")) {
        turnEnded = true;
      } else if (lastStatus === "RUNNING" || lastStatus === "PENDING") {
        // Check if this is a sibling bg tool in a batch where swarm_wait ALREADY finished DONE
        turnEnded = isBatchEndedBySwarmWait(substantiveRecords);
      } else {
        // Completed tool result: turn ends ONLY if owning PLANNER_RESPONSE called swarm_wait
        // and swarm_wait's own result is DONE. Otherwise model is still processing next step!
        turnEnded = isBatchEndedBySwarmWait(substantiveRecords);
      }
    }

    if (turnEnded && isCoordinator && finalReplyText) {
      asksUserQuestion = doesReplyAskUserQuestion(finalReplyText);
    }

    // Background non-daemon run_command exception (only if turn ended without asking user)
    if (turnEnded && !asksUserQuestion && phaseUpper !== "STOPPED") {
      if (hasActiveBackgroundRunCommand(turnRecords, convDir)) {
        background = true;
        turnEnded = false;
      }
    }

    if (phaseUpper === "STOPPED") {
      status = "stopped";
    } else {
      status = turnEnded ? "waiting" : "working";
    }
  }

  // 3. Extract current-turn activity & activityKind when working
  let activity: string | null = null;
  let activityKind: "tool" | "thinking" | null = null;

  if (status === "working") {
    for (let i = turnRecords.length - 1; i >= 0; i -= 1) {
      const rec = turnRecords[i]!;
      const t = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
      if (t.includes("PLANNER")) {
        const calls = extractPlannerToolCalls(rec);
        if (calls.focusText) {
          activity = calls.focusText.slice(0, 80);
          activityKind = "tool";
          break;
        }
        for (let j = calls.entries.length - 1; j >= 0; j -= 1) {
          const desc = describeToolCallActivity(calls.entries[j]!);
          if (desc) {
            activity = desc;
            activityKind = "tool";
            break;
          }
        }
        if (activity) break;
        const heading = extractThinkingHeading(asStr(rec.thinking));
        if (heading) {
          activity = heading;
          activityKind = "thinking";
          break;
        }
      } else if (t.includes("TOOL")) {
        const tn = asStr(rec.tool) ?? asStr(rec.toolName);
        if (tn && tn !== "swarm_wait" && tn !== "update_focus") {
          activity = `运行 ${tn}`;
          activityKind = "tool";
          break;
        }
      }
    }
    if (!activity) {
      activity = background ? "后台命令运行中" : "正在执行";
    }
  } else if (status === "stopped") {
    activity = "已暂停（待唤醒）";
  }

  // 4. Stuck detection (working && !background && > 10m without transcript update)
  if (status === "working" && !background && mtimeMs !== null && nowMs - mtimeMs > STUCK_THRESHOLD_MS) {
    status = "stuck";
    activity = "超过 10 分钟无进展";
    activityKind = null;
  }

  return {
    status,
    stepCount,
    activity,
    activityKind,
    background,
    lastError,
    quotaWarning,
    updatedAtMs: mtimeMs,
    transcriptModel: latestModel,
    mentionsOnly,
    asksUserQuestion,
  };
}

/**
 * Checks whether the trailing tool-result batch following the latest `PLANNER_RESPONSE`
 * has a completed (`DONE`/`COMPLETED`) `swarm_wait` result (sibling `RUNNING` bg tools do not hold the turn).
 */
function isBatchEndedBySwarmWait(substantiveRecords: readonly Record<string, unknown>[]): boolean {
  let lastPlannerIdx = -1;
  for (let i = substantiveRecords.length - 1; i >= 0; i -= 1) {
    const t = (asStr(substantiveRecords[i]!.type) ?? asStr(substantiveRecords[i]!.kind) ?? "").toUpperCase();
    if (t.includes("PLANNER")) {
      lastPlannerIdx = i;
      break;
    }
    if (t === "USER_INPUT") return false;
  }
  if (lastPlannerIdx < 0) return false;

  const planner = substantiveRecords[lastPlannerIdx]!;
  const calls = extractPlannerToolCalls(planner);
  if (!calls.hasSwarmWait) return false;

  const afterSteps = substantiveRecords.slice(lastPlannerIdx + 1);
  if (afterSteps.length === 0) return false;

  // Collect MODEL tool-result steps after this PLANNER_RESPONSE
  const toolResults = afterSteps.filter((rec) => {
    const src = (asStr(rec.source) ?? "").toUpperCase();
    const t = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
    return src === "MODEL" || t === "GENERIC" || t.includes("TOOL");
  });

  // Match by explicit tool name or positional index in planner's tool_calls
  const explicitWait = toolResults.find((rec) => (asStr(rec.tool) ?? asStr(rec.toolName)) === "swarm_wait");
  if (explicitWait) {
    const st = (asStr(explicitWait.status) ?? "").toUpperCase();
    return st === "DONE" || st === "COMPLETED";
  }

  if (calls.swarmWaitIndex >= 0 && calls.swarmWaitIndex < toolResults.length) {
    const posRec = toolResults[calls.swarmWaitIndex]!;
    const st = (asStr(posRec.status) ?? "").toUpperCase();
    return st === "DONE" || st === "COMPLETED";
  }

  // Also check content cue for waiting result
  for (const rec of toolResults) {
    const st = (asStr(rec.status) ?? "").toUpperCase();
    const content = asStr(rec.content) ?? asStr(rec.text) ?? "";
    if ((st === "DONE" || st === "COMPLETED") && /Waiting for a message|swarm_wait/i.test(content)) {
      return true;
    }
  }
  return false;
}

function parseSwarmMetaJson(filePath: string): SwarmMetaData | null {
  try {
    const st = fs.statSync(filePath);
    if (!st.isFile() || st.size === 0 || st.size > MAX_VIEW_JSON_BYTES) return null;
    const raw = JSON.parse(fs.readFileSync(filePath, "utf8")) as unknown;
    const obj = asObj(raw);
    if (!obj) return null;
    return {
      version: obj.version !== undefined ? asInt(obj.version, 1) : null,
      backend: asStr(obj.backend),
      swarmId: asStr(obj.swarm_id) ?? asStr(obj.swarmId),
      createdAt: asStr(obj.created_at) ?? asStr(obj.createdAt),
      title: asStr(obj.title) ?? asStr(obj.name),
      db: asStr(obj.db),
    };
  } catch {
    return null;
  }
}

function parsePlanJson(filePath: string): SwarmPlanData | null {
  try {
    const st = fs.statSync(filePath);
    if (!st.isFile() || st.size === 0 || st.size > MAX_PLAN_JSON_BYTES) return null;
    const raw = JSON.parse(fs.readFileSync(filePath, "utf8")) as unknown;
    const obj = asObj(raw);
    if (!obj) return null;

    const goalObj = asObj(obj.goal);
    const goalTitle = asStr(goalObj?.title) ?? asStr(obj.title);
    const goalLine = asStr(goalObj?.line) ?? asStr(goalObj?.summary) ?? asStr(obj.line);

    const tasks: Record<string, string> = {};
    const rawTasks = asObj(obj.tasks);
    if (rawTasks) {
      for (const [k, v] of Object.entries(rawTasks).slice(0, 64)) {
        const key = k.trim();
        let desc = asStr(v);
        if (!desc) {
          const vo = asObj(v);
          desc = asStr(vo?.description) ?? asStr(vo?.goal) ?? asStr(vo?.title) ?? asStr(vo?.line);
        }
        if (key && desc) {
          tasks[key] = desc.slice(0, 320);
        }
      }
    }

    const threads: SwarmPlanThread[] = [];
    const rawThreads = Array.isArray(obj.threads) ? obj.threads : [];
    for (const item of rawThreads.slice(0, 32)) {
      const to = asObj(item);
      if (!to) continue;
      const title = asStr(to.title);
      const goal = asStr(to.goal) ?? "";
      const threadTasks = Array.isArray(to.tasks)
        ? to.tasks
            .filter((x): x is string => typeof x === "string" && x.trim().length > 0)
            .map((x) => x.trim())
            .slice(0, 16)
        : [];
      if (!title && !goal && threadTasks.length === 0) continue;
      threads.push({
        id: asStr(to.id) ?? `thread-${threads.length + 1}`,
        title: (title ?? goal ?? `工作流 ${threads.length + 1}`).slice(0, 140),
        goal: goal.slice(0, 280),
        tasks: threadTasks,
        status: asStr(to.status) ?? asStr(to.state),
        summary: asStr(to.summary) ?? asStr(to.outcome),
      });
    }

    if (!goalTitle && !goalLine && Object.keys(tasks).length === 0 && threads.length === 0) {
      return null;
    }

    return {
      goalTitle: goalTitle ? goalTitle.slice(0, 200) : null,
      goalLine: goalLine ? goalLine.slice(0, 320) : null,
      tasks,
      threads,
      updatedAt: new Date(st.mtimeMs).toISOString(),
    };
  } catch {
    return null;
  }
}

interface ParsedViewJsonResult {
  readonly overview: SwarmOverviewData;
  readonly reelFrames: ReadonlyArray<{ readonly path: string; readonly seq: number; readonly caption: string }>;
}

const lastGoodViewCache = new Map<string, ParsedViewJsonResult>();
const MAX_LAST_GOOD_VIEW_ENTRIES = 64;

function setLastGoodView(filePath: string, parsed: ParsedViewJsonResult): void {
  if (lastGoodViewCache.has(filePath)) {
    lastGoodViewCache.delete(filePath);
  } else if (lastGoodViewCache.size >= MAX_LAST_GOOD_VIEW_ENTRIES) {
    const oldest = lastGoodViewCache.keys().next().value;
    if (oldest) lastGoodViewCache.delete(oldest);
  }
  lastGoodViewCache.set(filePath, parsed);
}

function parseSanitizedViewJson(filePath: string, headSeq: number): ParsedViewJsonResult | null {
  try {
    if (!fs.existsSync(filePath)) {
      lastGoodViewCache.delete(filePath);
      return null;
    }
    const st = fs.statSync(filePath);
    if (!st.isFile() || st.size === 0 || st.size > MAX_VIEW_JSON_BYTES) {
      return lastGoodViewCache.get(filePath) ?? null;
    }
    const raw = JSON.parse(fs.readFileSync(filePath, "utf8")) as Record<string, unknown>;
    const obj = asObj(raw);
    if (!obj) return lastGoodViewCache.get(filePath) ?? null;

    const phaseObj = asObj(obj.phase);
    const rawAttention = Array.isArray(obj.attention) ? obj.attention : [];
    const attention: SwarmAttentionItem[] = [];
    for (const item of rawAttention.slice(0, 20)) {
      const ao = asObj(item);
      if (!ao) continue;
      const title = asStr(ao.title);
      if (!title) continue;
      const rawKind = (asStr(ao.kind) ?? "fyi").toLowerCase();
      const rawSev = (asStr(ao.severity) ?? "med").toLowerCase();
      const refs = Array.isArray(ao.refs) ? ao.refs : [];
      let targetMember: string | null = null;
      let targetSeq: number | null = null;
      for (const r of refs) {
        const ro = asObj(r);
        if (!ro) continue;
        if (!targetMember && asStr(ro.member)) targetMember = asStr(ro.member);
        if (targetSeq === null && typeof ro.seq === "number" && ro.seq <= headSeq) targetSeq = ro.seq;
      }
      attention.push({
        id: asStr(ao.id) ?? `att-${attention.length + 1}`,
        kind: (VALID_ATTENTION_KINDS.has(rawKind) ? rawKind : "fyi") as SwarmAttentionItem["kind"],
        severity: (VALID_SEVERITIES.has(rawSev) ? rawSev : "med") as SwarmAttentionItem["severity"],
        title: title.slice(0, 140),
        why: (asStr(ao.why) ?? "").slice(0, 280),
        targetMember,
        targetSeq,
      });
    }

    const rawWorkstreams = Array.isArray(obj.workstreams) ? obj.workstreams : [];
    const workstreams: SwarmWorkstreamItem[] = [];
    for (const item of rawWorkstreams.slice(0, 24)) {
      const wo = asObj(item);
      if (!wo) continue;
      const title = asStr(wo.title);
      if (!title) continue;
      const rawState = (asStr(wo.state) ?? "active").toLowerCase();
      const owners = Array.isArray(wo.owners)
        ? wo.owners.filter((x): x is string => typeof x === "string" && x.trim().length > 0).slice(0, 8)
        : [];
      const progObj = asObj(wo.progress);
      const progress: SwarmWorkstreamProgress | null =
        progObj && progObj.total !== undefined
          ? {
              done: Math.max(0, asInt(progObj.done, 0)),
              total: Math.max(0, asInt(progObj.total, 0)),
              label: asStr(progObj.label),
            }
          : null;
      workstreams.push({
        id: asStr(wo.id) ?? `ws-${workstreams.length + 1}`,
        title: title.slice(0, 140),
        owners,
        state: (VALID_WORKSTREAM_STATES.has(rawState) ? rawState : "active") as SwarmWorkstreamItem["state"],
        note: (asStr(wo.note) ?? "").slice(0, 240),
        ...(progress ? { progress } : {}),
      });
    }

    const milestones = (Array.isArray(obj.milestones) ? obj.milestones : [])
      .map((m) => (typeof m === "string" ? asStr(m) : asStr(asObj(m)?.text)))
      .filter((s): s is string => Boolean(s))
      .slice(0, 12);

    const risks = (Array.isArray(obj.risks) ? obj.risks : [])
      .map((r) => (typeof r === "string" ? asStr(r) : asStr(asObj(r)?.text)))
      .filter((s): s is string => Boolean(s))
      .slice(0, 12);

    const rawNow = asObj(obj.now);
    let nowMap: Record<string, string> | null = null;
    if (rawNow) {
      const entries: Record<string, string> = {};
      for (const [k, v] of Object.entries(rawNow).slice(0, 32)) {
        const val = asStr(v);
        if (k.trim() && val) entries[k.trim()] = val.slice(0, 200);
      }
      if (Object.keys(entries).length > 0) nowMap = entries;
    }

    const reelObj = asObj(obj.reel);
    const rawFrames = Array.isArray(reelObj?.frames) ? reelObj.frames : [];
    const reelFrames: Array<{ readonly path: string; readonly seq: number; readonly caption: string }> = [];
    for (const f of rawFrames.slice(0, MAX_SCREENSHOT_FRAMES)) {
      const fo = asObj(f);
      if (!fo) continue;
      const p = asStr(fo.path);
      if (!p) continue;
      reelFrames.push({
        path: p,
        seq: Math.max(0, asInt(fo.seq, 0)),
        caption: (asStr(fo.caption) ?? path.basename(p)).slice(0, MAX_SCREENSHOT_CAPTION_CHARS),
      });
    }

    const result: ParsedViewJsonResult = {
      overview: {
        headline: (asStr(obj.headline) ?? "").slice(0, 200),
        summary: asStr(obj.summary)?.slice(0, 320) ?? null,
        runningSummary: asStr(obj.running_summary)?.slice(0, 320) ?? asStr(obj.runningSummary)?.slice(0, 320) ?? null,
        source: "view",
        phaseLabel: asStr(phaseObj?.label),
        phaseIndex: phaseObj && phaseObj.index !== undefined ? asInt(phaseObj.index, 0) : null,
        phaseTotal: phaseObj && phaseObj.total !== undefined ? asInt(phaseObj.total, 0) : null,
        asOfSeq: Math.max(0, asInt(obj.as_of_seq, 0)),
        updatedAt: asStr(obj.updated_at),
        ...(nowMap ? { now: nowMap } : {}),
        attention,
        workstreams,
        milestones,
        risks,
      },
      reelFrames,
    };
    setLastGoodView(filePath, result);
    return result;
  } catch {
    // Retain last good parse on torn concurrent write
    return lastGoodViewCache.get(filePath) ?? null;
  }
}

function computeDoneAgentsWithReassignReset(
  posts: readonly RawParsedBoardPost[],
  memberNames: ReadonlySet<string>,
): Set<string> {
  const lastDoneSeq = new Map<string, number>();
  const lastReassignedSeq = new Map<string, number>();

  for (const p of posts) {
    if (p.control) continue;
    const authorLower = p.agent.toLowerCase();
    if (p.tags.includes("done")) {
      lastDoneSeq.set(authorLower, Math.max(lastDoneSeq.get(authorLower) ?? 0, p.seq));
    }
    // Coordinator re-mentioning / briefing a worker after their previous [done] resets done state!
    if (authorLower === "coordinator") {
      for (const m of p.mentions) {
        if (m === "all") {
          for (const mn of memberNames) {
            if (mn !== "coordinator") {
              lastReassignedSeq.set(mn, Math.max(lastReassignedSeq.get(mn) ?? 0, p.seq));
            }
          }
        } else {
          lastReassignedSeq.set(m, Math.max(lastReassignedSeq.get(m) ?? 0, p.seq));
          // Also match numbered group prefix (e.g. @worker -> worker-1, worker-2)
          for (const mn of memberNames) {
            if (mn.startsWith(`${m}-`) && /^\d+$/.test(mn.slice(m.length + 1))) {
              lastReassignedSeq.set(mn, Math.max(lastReassignedSeq.get(mn) ?? 0, p.seq));
            }
          }
        }
      }
    }
  }

  const done = new Set<string>();
  for (const [agent, doneSeq] of lastDoneSeq.entries()) {
    const reassigned = lastReassignedSeq.get(agent) ?? 0;
    if (doneSeq > reassigned) {
      done.add(agent);
    }
  }
  return done;
}

function deriveWorkstreamStateFromOwners(
  owners: readonly string[],
  memberByName: ReadonlyMap<string, SwarmMemberInfo>,
  doneAgents: ReadonlySet<string>,
  anyWorkingFallback: boolean,
): SwarmWorkstreamItem["state"] {
  if (owners.length === 0) {
    return anyWorkingFallback ? "active" : "queued";
  }
  const resolved = owners
    .map((o) => ({ name: o, member: memberByName.get(o) ?? memberByName.get(o.toLowerCase()) }))
    .filter((x) => x.name.length > 0);
  const nonAux = resolved.filter((x) => !x.member?.isRoleWorker);
  const primary = nonAux.length > 0 ? nonAux : resolved;

  if (primary.some((x) => x.member?.status === "error")) return "failed";
  if (primary.some((x) => x.member?.status === "stuck" || x.member?.status === "quota")) return "blocked";
  if (primary.some((x) => x.member?.status === "working")) return "active";

  const isOwnerDone = (x: { name: string; member: SwarmMemberInfo | undefined }): boolean =>
    Boolean(x.member?.killed) || doneAgents.has(x.name.toLowerCase());

  if (primary.every(isOwnerDone)) return "done";
  if (primary.some(isOwnerDone)) return "review";
  return "queued";
}

function synthesizeOverviewFromPlan(
  plan: SwarmPlanData,
  fallbackTitle: string,
  members: readonly SwarmMemberInfo[],
  allPosts: readonly RawParsedBoardPost[],
  headSeq: number,
): SwarmOverviewData {
  const memberByName = new Map<string, SwarmMemberInfo>();
  const memberNamesLower = new Set<string>();
  for (const m of members) {
    memberByName.set(m.name, m);
    memberByName.set(m.name.toLowerCase(), m);
    memberNamesLower.add(m.name.toLowerCase());
  }
  const doneAgents = computeDoneAgentsWithReassignReset(allPosts, memberNamesLower);
  const anyWorking = members.some((m) => m.status === "working" && !m.isRoleWorker && m.role !== "coordinator");

  const workstreams: SwarmWorkstreamItem[] = [];
  if (plan.threads.length > 0) {
    for (const thread of plan.threads) {
      const state = deriveWorkstreamStateFromOwners(thread.tasks, memberByName, doneAgents, anyWorking);
      const fallbackNotes = thread.tasks
        .map((owner) => plan.tasks[owner])
        .filter((desc): desc is string => Boolean(desc))
        .join(" · ");
      const primaryOwners = thread.tasks.filter((o) => {
        const m = memberByName.get(o) ?? memberByName.get(o.toLowerCase());
        return !m?.isRoleWorker;
      });
      const doneCount = primaryOwners.filter((o) => {
        const m = memberByName.get(o) ?? memberByName.get(o.toLowerCase());
        return Boolean(m?.killed) || doneAgents.has(o.toLowerCase());
      }).length;
      workstreams.push({
        id: thread.id,
        title: thread.title.slice(0, 140),
        owners: [...thread.tasks],
        state,
        note: (thread.summary || thread.goal || fallbackNotes).slice(0, 240),
        ...(primaryOwners.length > 0
          ? { progress: { done: doneCount, total: primaryOwners.length, label: `${doneCount}/${primaryOwners.length}` } }
          : {}),
      });
    }
  } else {
    for (const [worker, desc] of Object.entries(plan.tasks)) {
      const state = deriveWorkstreamStateFromOwners([worker], memberByName, doneAgents, anyWorking);
      workstreams.push({
        id: `task-${worker}`,
        title: worker,
        owners: [worker],
        state,
        note: desc.slice(0, 240),
      });
    }
  }

  const doneWs = workstreams.filter((w) => w.state === "done").length;
  const blockedWs = workstreams.filter((w) => w.state === "blocked" || w.state === "failed").length;
  const activeWs = workstreams.filter((w) => w.state === "active").length;
  let phaseLabel = "Swarm 计划";
  if (workstreams.length > 0 && doneWs === workstreams.length) {
    phaseLabel = `全部完成 (${doneWs}/${workstreams.length})`;
  } else if (blockedWs > 0) {
    phaseLabel = `存在阻塞 (${doneWs}/${workstreams.length} 完成)`;
  } else if (activeWs > 0) {
    phaseLabel = doneWs > 0 ? `并行推进中 (${doneWs}/${workstreams.length} 完成)` : "并行推进中";
  } else if (workstreams.length > 0) {
    phaseLabel = `计划总览 (${doneWs}/${workstreams.length} 完成)`;
  }

  return {
    headline: (plan.goalTitle ?? plan.goalLine ?? fallbackTitle).slice(0, 200),
    summary: plan.goalTitle && plan.goalLine ? plan.goalLine.slice(0, 320) : null,
    source: "plan",
    phaseLabel,
    phaseIndex: null,
    phaseTotal: null,
    asOfSeq: headSeq,
    updatedAt: plan.updatedAt,
    attention: [],
    workstreams,
    milestones: [],
    risks: [],
  };
}

interface RawParsedBoardPost {
  readonly seq: number;
  readonly agent: string;
  readonly text: string;
  readonly time: string | null;
  readonly timeMs: number | null;
  readonly mentions: readonly string[];
  readonly channelMentions: readonly string[];
  readonly tags: readonly string[];
  readonly kind: string | null;
  readonly channel: string;
  readonly control: {
    readonly op: "create" | "archive" | "subscribe" | "unsubscribe";
    readonly channel: string;
    readonly topic: string | null;
    readonly members: readonly string[] | undefined;
    readonly next: Readonly<Record<string, readonly string[]>> | null;
  } | null;
  readonly requestId: string | null;
  readonly authorConversationId: string | null;
}

interface CachedBoardParse {
  readonly mtimeMs: number;
  readonly size: number;
  readonly posts: readonly RawParsedBoardPost[];
  readonly headSeq: number;
}

const boardParseCache = new Map<string, CachedBoardParse>();
const MAX_BOARD_CACHE_ENTRIES = 64;

function parseControlObj(raw: unknown): RawParsedBoardPost["control"] {
  const obj = asObj(raw);
  if (!obj) return null;
  const opRaw = asStr(obj.op)?.toLowerCase();
  if (opRaw !== "create" && opRaw !== "archive" && opRaw !== "subscribe" && opRaw !== "unsubscribe") {
    return null;
  }
  const channel = normalizeChannelName(asStr(obj.channel));
  const topic = asStr(obj.topic);
  const members = Array.isArray(obj.members)
    ? obj.members.filter((x): x is string => typeof x === "string" && x.trim().length > 0).map((x) => x.trim())
    : undefined;
  let next: Record<string, readonly string[]> | null = null;
  const rawNext = asObj(obj.next);
  if (rawNext) {
    next = {};
    for (const [k, v] of Object.entries(rawNext)) {
      if (Array.isArray(v)) {
        next[k] = v
          .filter((x): x is string => typeof x === "string" && x.trim().length > 0)
          .map((x) => x.trim().toLowerCase());
      }
    }
  }
  return { op: opRaw, channel, topic, members, next };
}

function readAllBoardPostsCached(boardPath: string): {
  readonly posts: readonly RawParsedBoardPost[];
  readonly headSeq: number;
} {
  try {
    const st = fs.statSync(boardPath);
    if (!st.isFile() || st.size === 0) return { posts: [], headSeq: 0 };
    const cached = boardParseCache.get(boardPath);
    if (cached && cached.mtimeMs === st.mtimeMs && cached.size === st.size) {
      return { posts: cached.posts, headSeq: cached.headSeq };
    }

    const text = fs.readFileSync(boardPath, "utf8");
    const lines = text.split("\n");
    const posts: RawParsedBoardPost[] = [];
    let headSeq = 0;

    for (const line of lines) {
      if (!line.trim()) continue;
      let obj: Record<string, unknown> | null = null;
      try {
        obj = asObj(JSON.parse(line) as unknown);
      } catch {
        continue;
      }
      if (!obj) continue;
      const seq = Math.max(0, asInt(obj.seq, posts.length + 1));
      if (seq > headSeq) headSeq = seq;
      const agent = asStr(obj.agent) ?? "unknown";
      const body = typeof obj.text === "string" ? obj.text : "";
      const time = asStr(obj.time);
      const control = parseControlObj(obj.control);
      const channel = normalizeChannelName(asStr(obj.channel) ?? control?.channel);

      posts.push({
        seq,
        agent,
        text: body.slice(0, MAX_BOARD_POST_CHARS),
        time,
        timeMs: parseBoardTimeMs(time),
        mentions: control ? [] : extractBoardMentions(body),
        channelMentions: control ? [] : extractChannelMentions(body),
        tags: control ? [] : extractPostTags(body),
        kind: asStr(obj.kind),
        channel,
        control,
        requestId: asStr(obj.request_id) ?? asStr(obj.requestId),
        authorConversationId: asStr(obj.author_conversation_id) ?? asStr(obj.authorConversationId),
      });
    }

    if (boardParseCache.has(boardPath)) {
      boardParseCache.delete(boardPath);
    } else if (boardParseCache.size >= MAX_BOARD_CACHE_ENTRIES) {
      const oldest = boardParseCache.keys().next().value;
      if (oldest) boardParseCache.delete(oldest);
    }
    boardParseCache.set(boardPath, { mtimeMs: st.mtimeMs, size: st.size, posts, headSeq });
    return { posts, headSeq };
  } catch {
    return { posts: [], headSeq: 0 };
  }
}

interface VerifiedScreenshotEntry {
  readonly item: SwarmScreenshotItem;
  readonly realPath: string;
}

function validateBrainScreenshotPath(
  brainRoot: string,
  rawPath: string,
): { readonly realPath: string; readonly mimeType: string; readonly fileName: string } | null {
  const clean = rawPath.trim();
  if (
    !clean ||
    !clean.startsWith("/") ||
    clean.includes("%") ||
    clean.includes("\0") ||
    clean.includes("\\") ||
    /(?:^|\/)\.\.?(?:\/|$)/.test(clean)
  ) {
    return null;
  }
  const fileName = path.basename(clean);
  const ext = path.extname(fileName).toLowerCase();
  const mimeType = ALLOWED_SCREENSHOT_MIME_BY_EXT[ext];
  if (!mimeType || !fileName || fileName === "." || fileName === "..") return null;

  try {
    const realRoot = fs.realpathSync(brainRoot);
    const realCandidate = fs.realpathSync(clean);
    if (realCandidate === realRoot || !realCandidate.startsWith(realRoot + path.sep)) {
      return null;
    }
    const stat = fs.statSync(realCandidate);
    if (!stat.isFile() || stat.size <= 0 || stat.size > MAX_SCREENSHOT_BYTES) {
      return null;
    }
    return { realPath: realCandidate, mimeType, fileName };
  } catch {
    return null;
  }
}

function makeScreenshotId(realPath: string): string {
  return `ss_${crypto.createHash("sha256").update(realPath).digest("hex").slice(0, 16)}`;
}

function buildScreenshotAssetUrl(
  threadId: string | null | undefined,
  coordinatorConvId: string | null | undefined,
  screenshotId: string,
): string {
  if (threadId?.trim()) {
    return `/api/threads/${encodeURIComponent(threadId.trim())}/hub/swarm/screenshots/${encodeURIComponent(screenshotId)}`;
  }
  if (coordinatorConvId?.trim()) {
    return `/api/antigravity/hub/swarms/${encodeURIComponent(coordinatorConvId.trim())}/screenshots/${encodeURIComponent(screenshotId)}`;
  }
  return `screenshots/${encodeURIComponent(screenshotId)}`;
}

function collectVerifiedScreenshots(input: {
  readonly brainRoot: string;
  readonly threadId?: string | null;
  readonly coordinatorConvId?: string | null;
  readonly allPosts: readonly RawParsedBoardPost[];
  readonly memberRoleByName: ReadonlyMap<string, string>;
  readonly reelFrames: ReadonlyArray<{ readonly path: string; readonly seq: number; readonly caption: string }>;
}): {
  readonly timeline: SwarmScreenshotItem[];
  readonly bySeq: Map<number, SwarmScreenshotItem[]>;
  readonly byId: Map<string, VerifiedScreenshotEntry>;
  readonly byRealPath: Map<string, VerifiedScreenshotEntry>;
} {
  const byRealPath = new Map<string, VerifiedScreenshotEntry>();
  const postBySeq = new Map<number, RawParsedBoardPost>();
  for (const p of input.allPosts) postBySeq.set(p.seq, p);

  const orderedRealPaths: string[] = [];

  // 1. view.json reel.frames take precedence
  for (const frame of input.reelFrames) {
    const verified = validateBrainScreenshotPath(input.brainRoot, frame.path);
    if (!verified) continue;
    if (byRealPath.has(verified.realPath)) continue;
    const id = makeScreenshotId(verified.realPath);
    const matchingPost = frame.seq > 0 ? postBySeq.get(frame.seq) : undefined;
    const item: SwarmScreenshotItem = {
      id,
      seq: frame.seq,
      agent: matchingPost?.agent ?? "narrator",
      channel: matchingPost?.channel ?? "main",
      caption: (frame.caption || verified.fileName).slice(0, MAX_SCREENSHOT_CAPTION_CHARS),
      time: matchingPost?.time ?? null,
      fileName: verified.fileName,
      mimeType: verified.mimeType,
      assetUrl: buildScreenshotAssetUrl(input.threadId, input.coordinatorConvId, id),
      source: "reel",
    };
    byRealPath.set(verified.realPath, { item, realPath: verified.realPath });
    orderedRealPaths.push(verified.realPath);
    if (orderedRealPaths.length >= MAX_SCREENSHOT_FRAMES) break;
  }

  // 2. Worker Screenshot: lines in board.jsonl (exclude coordinator & role workers; latest seq wins per path)
  const postFramesByPath = new Map<string, { readonly entry: VerifiedScreenshotEntry; readonly orderSeq: number }>();
  const bySeq = new Map<number, SwarmScreenshotItem[]>();

  for (const p of input.allPosts) {
    if (p.control) continue;
    const role = input.memberRoleByName.get(p.agent.toLowerCase()) ?? resolveMemberRole(p.agent, null);
    if (role === "coordinator" || isRoleWorkerRole(role)) continue;

    SCREENSHOT_LINE_RE.lastIndex = 0;
    let m: RegExpExecArray | null;
    while ((m = SCREENSHOT_LINE_RE.exec(p.text)) !== null) {
      const rawPath = m[1]?.trim();
      if (!rawPath) continue;
      const verified = validateBrainScreenshotPath(input.brainRoot, rawPath);
      if (!verified) continue;
      const id = makeScreenshotId(verified.realPath);
      const caption = (m[2]?.trim() || verified.fileName).slice(0, MAX_SCREENSHOT_CAPTION_CHARS);
      const item: SwarmScreenshotItem = {
        id,
        seq: p.seq,
        agent: p.agent,
        channel: p.channel,
        caption,
        time: p.time,
        fileName: verified.fileName,
        mimeType: verified.mimeType,
        assetUrl: buildScreenshotAssetUrl(input.threadId, input.coordinatorConvId, id),
        source: "post",
      };
      const list = bySeq.get(p.seq);
      if (list) {
        if (!list.some((x) => x.id === item.id)) list.push(item);
      } else {
        bySeq.set(p.seq, [item]);
      }

      if (!byRealPath.has(verified.realPath)) {
        postFramesByPath.set(verified.realPath, {
          entry: { item, realPath: verified.realPath },
          orderSeq: p.seq,
        });
      }
    }
  }

  const extraWorkerFrames = [...postFramesByPath.values()].sort((a, b) => a.orderSeq - b.orderSeq);
  for (const { entry } of extraWorkerFrames) {
    if (orderedRealPaths.length >= MAX_SCREENSHOT_FRAMES) break;
    byRealPath.set(entry.realPath, entry);
    orderedRealPaths.push(entry.realPath);
  }

  // Also ensure reel frames referencing a post seq appear in bySeq if not already there
  for (const entry of byRealPath.values()) {
    if (entry.item.source === "reel" && entry.item.seq > 0) {
      const list = bySeq.get(entry.item.seq);
      if (list) {
        if (!list.some((x) => x.id === entry.item.id)) list.push(entry.item);
      } else {
        bySeq.set(entry.item.seq, [entry.item]);
      }
    }
  }

  const byId = new Map<string, VerifiedScreenshotEntry>();
  const timeline: SwarmScreenshotItem[] = [];
  for (const rp of orderedRealPaths) {
    const entry = byRealPath.get(rp);
    if (!entry) continue;
    byId.set(entry.item.id, entry);
    timeline.push(entry.item);
  }

  return { timeline, bySeq, byId, byRealPath };
}

interface ChannelRegistryBuild {
  readonly channels: SwarmChannelInfo[];
  readonly effectiveSubscriptions: Map<string, readonly string[]>;
  readonly archivedChannels: Set<string>;
}

function buildChannelRegistry(
  rawMembers: Readonly<Record<string, Record<string, unknown>>>,
  allPosts: readonly RawParsedBoardPost[],
): ChannelRegistryBuild {
  interface MutableChannel {
    name: string;
    topic: string | null;
    createdBy: string | null;
    archived: boolean;
    postCount: number;
    headSeq: number;
    updatedAt: string | null;
  }

  const registry = new Map<string, MutableChannel>();
  const ensureChannel = (name: string): MutableChannel => {
    const norm = normalizeChannelName(name);
    let ch = registry.get(norm);
    if (!ch) {
      ch = {
        name: norm,
        topic: null,
        createdBy: null,
        archived: false,
        postCount: 0,
        headSeq: 0,
        updatedAt: null,
      };
      registry.set(norm, ch);
    }
    return ch;
  };

  // Always start with main channel
  ensureChannel("main");

  // Seed subscriptions from members.json
  const effectiveSubscriptions = new Map<string, readonly string[]>();
  for (const [name, m] of Object.entries(rawMembers)) {
    const role = resolveMemberRole(name, asStr(m.role));
    const rawCh = m.channels;
    if (Array.isArray(rawCh)) {
      effectiveSubscriptions.set(
        name,
        rawCh
          .filter((x): x is string => typeof x === "string" && x.trim().length > 0)
          .map((x) => x.trim().toLowerCase()),
      );
    } else if (role === "coordinator" || isRoleWorkerRole(role)) {
      effectiveSubscriptions.set(name, ["*"]);
    } else {
      effectiveSubscriptions.set(name, []);
    }
  }

  // Replay control ops & posts in chronological order
  for (const p of allPosts) {
    if (p.control) {
      const { op, channel, topic, next } = p.control;
      if (op === "create" && channel !== "main" && VALID_CHANNEL_NAME_RE.test(channel)) {
        const ch = ensureChannel(channel);
        if (!ch.createdBy) ch.createdBy = p.agent;
        if (topic) ch.topic = topic;
        ch.archived = false;
        if (p.time) ch.updatedAt = p.time;
      } else if (op === "archive" && channel !== "main") {
        const ch = ensureChannel(channel);
        ch.archived = true;
        if (p.time) ch.updatedAt = p.time;
      } else if (op === "subscribe" || op === "unsubscribe") {
        if (channel !== "main" && VALID_CHANNEL_NAME_RE.test(channel)) {
          ensureChannel(channel);
        }
        if (next) {
          for (const [memberName, chList] of Object.entries(next)) {
            effectiveSubscriptions.set(memberName, [...chList]);
          }
        } else if (p.control.members) {
          for (const memberName of p.control.members) {
            const cur = new Set(effectiveSubscriptions.get(memberName) ?? []);
            if (op === "subscribe") cur.add(channel);
            else cur.delete(channel);
            effectiveSubscriptions.set(memberName, Array.from(cur));
          }
        }
      }
      continue;
    }

    const ch = ensureChannel(p.channel);
    ch.postCount += 1;
    if (p.seq > ch.headSeq) ch.headSeq = p.seq;
    if (p.time) ch.updatedAt = p.time;
  }

  const archivedChannels = new Set<string>();
  const channels: SwarmChannelInfo[] = [];

  for (const ch of registry.values()) {
    if (ch.archived) archivedChannels.add(ch.name);
    let subscriberCount = 0;
    for (const [memberName, m] of Object.entries(rawMembers)) {
      if (isMemberKilled(m)) continue;
      const subs = effectiveSubscriptions.get(memberName) ?? [];
      if (ch.name === "main" || subs.includes("*") || subs.includes(ch.name)) {
        subscriberCount += 1;
      }
    }
    channels.push({
      name: ch.name,
      topic: ch.topic,
      createdBy: ch.createdBy,
      archived: ch.archived,
      postCount: ch.postCount,
      headSeq: ch.headSeq,
      subscriberCount,
      updatedAt: ch.updatedAt,
    });
  }

  return { channels, effectiveSubscriptions, archivedChannels };
}

function isPostVisibleToMember(
  post: RawParsedBoardPost,
  memberName: string,
  memberChannels: readonly string[],
  archivedChannels: ReadonlySet<string>,
): boolean {
  if (post.control) return false;
  if (post.channel === "main") return true;
  if (post.agent.toLowerCase() === memberName.toLowerCase()) return true;
  if (memberChannels.includes("*") || memberChannels.includes(post.channel)) return true;

  const lower = memberName.toLowerCase();
  const groupPrefixMatch = /^(.+)-\d+$/.exec(lower);
  const groupPrefix = groupPrefixMatch?.[1] ?? null;

  for (const mention of post.mentions) {
    if (mention === "all" || mention === lower || (groupPrefix && mention === groupPrefix)) {
      return true;
    }
  }
  for (const chMention of post.channelMentions) {
    if (archivedChannels.has(chMention)) continue;
    if (memberChannels.includes("*") || memberChannels.includes(chMention)) {
      return true;
    }
  }
  return false;
}

function hasSwarmMarkerFiles(swarmDir: string): boolean {
  return (
    fs.existsSync(path.join(swarmDir, "members.json")) ||
    fs.existsSync(path.join(swarmDir, "swarm.json")) ||
    fs.existsSync(path.join(swarmDir, "plan.json"))
  );
}

export function locateSwarmDirForConversation(
  conversationId: string,
  brainRoots: readonly string[],
  opts: { readonly skipWorkerScan?: boolean } = {},
): { readonly brainRoot: string; readonly coordinatorConvId: string; readonly swarmDir: string } | null {
  const clean = conversationId.trim();
  if (!clean) return null;

  // 1. Direct coordinator match
  for (const root of brainRoots) {
    const convDir = resolveSafeConvDir(root, clean);
    if (!convDir) continue;
    const swarmDir = path.join(convDir, ".system_generated", "swarm");
    if (hasSwarmMarkerFiles(swarmDir)) {
      return { brainRoot: root, coordinatorConvId: clean, swarmDir };
    }
  }
  if (opts.skipWorkerScan) {
    return null;
  }
  // 2. Worker roster scan across recent brain dirs
  for (const root of brainRoots) {
    try {
      const entries = fs.readdirSync(root, { withFileTypes: true });
      for (const entry of entries) {
        if (!entry.isDirectory()) continue;
        const membersFile = path.join(root, entry.name, ".system_generated", "swarm", "members.json");
        if (!fs.existsSync(membersFile)) continue;
        try {
          const parsed = JSON.parse(fs.readFileSync(membersFile, "utf8")) as {
            members?: Record<string, { conversation_id?: string }>;
          };
          const members = parsed.members ?? {};
          for (const m of Object.values(members)) {
            if (m?.conversation_id === clean) {
              return {
                brainRoot: root,
                coordinatorConvId: entry.name,
                swarmDir: path.join(root, entry.name, ".system_generated", "swarm"),
              };
            }
          }
        } catch {
          continue;
        }
      }
    } catch {
      continue;
    }
  }
  return null;
}

interface ComputedSwarmState {
  readonly coordinatorConvId: string;
  readonly brainRoot: string;
  readonly swarmDir: string;
  readonly title: string;
  readonly headSeq: number;
  readonly workingCount: number;
  readonly waitingCount: number;
  readonly stoppedCount: number;
  readonly stuckCount: number;
  readonly quotaCount: number;
  readonly errorCount: number;
  readonly killedCount: number;
  readonly totalWorkers: number;
  readonly activeWorkers: readonly string[];
  readonly closed: boolean;
  readonly needsYou: boolean;
  readonly stall: SwarmStallInfo | null;
  readonly narratorState: SwarmSnapshot["narratorState"];
  readonly overview: SwarmOverviewData | null;
  readonly plan: SwarmPlanData | null;
  readonly swarmMeta: SwarmMetaData | null;
  readonly channels: readonly SwarmChannelInfo[];
  readonly screenshots: readonly SwarmScreenshotItem[];
  readonly screenshotEntriesById: ReadonlyMap<string, VerifiedScreenshotEntry>;
  readonly screenshotEntriesByRealPath: ReadonlyMap<string, VerifiedScreenshotEntry>;
  readonly screenshotsBySeq: ReadonlyMap<number, SwarmScreenshotItem[]>;
  readonly systemAttention: readonly SwarmAttentionItem[];
  readonly members: readonly SwarmMemberInfo[];
  readonly allPosts: readonly RawParsedBoardPost[];
  readonly latestMtimeMs: number;
}

function computeFullSwarmState(
  conversationId: string,
  opts: {
    readonly brainRoots?: readonly string[];
    readonly nowMs?: number;
    readonly threadId?: string | null;
    readonly skipWorkerScan?: boolean;
  } = {},
): ComputedSwarmState | null {
  const clean = conversationId.trim();
  if (!clean) return null;

  const brainRoots = resolveBrainRoots(opts.brainRoots);
  let located: { readonly brainRoot: string; readonly coordinatorConvId: string; readonly swarmDir: string } | null =
    null;

  if (opts.skipWorkerScan) {
    for (const root of brainRoots) {
      const convDir = resolveSafeConvDir(root, clean);
      if (!convDir) continue;
      const swarmDir = path.join(convDir, ".system_generated", "swarm");
      if (hasSwarmMarkerFiles(swarmDir)) {
        located = { brainRoot: root, coordinatorConvId: clean, swarmDir };
        break;
      }
    }
  } else {
    located = locateSwarmDirForConversation(clean, brainRoots);
  }
  if (!located) return null;

  const { brainRoot, coordinatorConvId, swarmDir } = located;
  const membersPath = path.join(swarmDir, "members.json");
  const boardPath = path.join(swarmDir, "board.jsonl");
  const swarmMetaPath = path.join(swarmDir, "swarm.json");
  const planPath = path.join(swarmDir, "plan.json");
  const viewPath = path.join(swarmDir, "view.json");
  const nowMs = opts.nowMs ?? Date.now();

  const swarmMeta = parseSwarmMetaJson(swarmMetaPath);
  const plan = parsePlanJson(planPath);

  let membersTitle: string | null = null;
  const rawMembers: Record<string, Record<string, unknown>> = {};
  if (fs.existsSync(membersPath)) {
    try {
      const parsed = JSON.parse(fs.readFileSync(membersPath, "utf8")) as Record<string, unknown>;
      membersTitle = asStr(parsed.title);
      const mObj = asObj(parsed.members);
      if (mObj) {
        for (const [k, v] of Object.entries(mObj)) {
          const vo = asObj(v);
          if (vo) rawMembers[k] = vo;
        }
      }
    } catch {
      if (!plan && !swarmMeta) return null;
    }
  } else if (!plan && !swarmMeta) {
    return null;
  }

  const title = membersTitle ?? swarmMeta?.title ?? plan?.goalTitle ?? "Swarm 蜂群";
  const { posts: allPosts, headSeq } = readAllBoardPostsCached(boardPath);

  const { channels, effectiveSubscriptions, archivedChannels } = buildChannelRegistry(rawMembers, allPosts);

  const lastPostSeqByAgent = new Map<string, number>();
  for (const p of allPosts) {
    if (p.control) continue;
    const key = p.agent.toLowerCase();
    lastPostSeqByAgent.set(key, Math.max(lastPostSeqByAgent.get(key) ?? 0, p.seq));
  }

  const memberRoleByName = new Map<string, string>();
  const members: SwarmMemberInfo[] = [];
  const systemAttention: SwarmAttentionItem[] = [];
  let narratorConvId: string | null = null;
  let narratorState: SwarmSnapshot["narratorState"] = "absent";
  let coordinatorNeedsYou = false;
  let latestMtimeMs = Math.max(
    safeMtimeMs(membersPath),
    safeMtimeMs(boardPath),
    safeMtimeMs(planPath),
    safeMtimeMs(swarmMetaPath),
    safeMtimeMs(viewPath),
  );

  for (const [name, m] of Object.entries(rawMembers)) {
    const convId = asStr(m.conversation_id) ?? "";
    const role = resolveMemberRole(name, asStr(m.role));
    const isRoleWorker = isRoleWorkerRole(role);
    const isCoordinator = role === "coordinator";
    memberRoleByName.set(name.toLowerCase(), role);

    const killed = isMemberKilled(m);
    const wakeMode = asStr(m.wake_mode);
    const phase = asStr(m.phase) ?? asStr(m.desired_state);
    const waitSince =
      m.wait_since !== undefined && m.wait_since !== null ? Math.max(0, asInt(m.wait_since, 0)) : null;
    const workspaceMode = asStr(m.workspace_mode);
    const workspacePath = asStr(m.workspace) ?? asStr(m.workspace_path) ?? asStr(m.worktree_path);
    const desiredModel = asStr(m.desired_model);
    const lastReadSeq = Math.max(0, asInt(m.last_read_seq, 0));
    const memberChannels = effectiveSubscriptions.get(name) ?? (isCoordinator || isRoleWorker ? ["*"] : []);

    let unreadCount = 0;
    if (!killed) {
      for (const p of allPosts) {
        if (p.seq <= lastReadSeq) continue;
        if (isPostVisibleToMember(p, name, memberChannels, archivedChannels)) {
          unreadCount += 1;
        }
      }
    }

    const transcript = inspectMemberTranscript(brainRoot, convId, killed, wakeMode, phase, nowMs, isCoordinator);
    if (transcript.updatedAtMs && transcript.updatedAtMs > latestMtimeMs) {
      latestMtimeMs = transcript.updatedAtMs;
    }

    const model = resolveMemberModel(m, transcript.transcriptModel);
    const assignedTask = plan?.tasks[name] ?? asStr(m.brief) ?? null;

    if (isCoordinator) {
      coordinatorNeedsYou =
        transcript.asksUserQuestion || transcript.status === "error" || transcript.status === "quota";
    }

    const member: SwarmMemberInfo = {
      name,
      conversationId: convId,
      model,
      role,
      isRoleWorker,
      status: transcript.status,
      wakeMode,
      unreadCount,
      lastReadSeq,
      stepCount: transcript.stepCount,
      activity: transcript.activity,
      activityKind: transcript.activityKind,
      background: transcript.background,
      lastError: transcript.lastError,
      quotaWarning: transcript.quotaWarning,
      killed,
      updatedAtMs: transcript.updatedAtMs,
      task: assignedTask,
      phase,
      waitSince,
      workspaceMode,
      workspacePath,
      desiredModel,
      channels: memberChannels,
      mentionsOnly: transcript.mentionsOnly,
      lastPostSeq: lastPostSeqByAgent.get(name.toLowerCase()) ?? null,
    };
    members.push(member);

    if (role === "narrator") {
      narratorConvId = convId || narratorConvId;
      narratorState = killed
        ? "killed"
        : transcript.status === "quota" || transcript.status === "error"
          ? "paused"
          : transcript.status === "working"
            ? "working"
            : "waiting";
    }

    if (transcript.status === "error" || transcript.status === "quota" || transcript.status === "stuck") {
      systemAttention.push({
        id: `sys-${name}`,
        kind: transcript.status,
        severity: transcript.status === "stuck" ? "med" : "high",
        title:
          transcript.status === "quota"
            ? `${name} 额度受限`
            : transcript.status === "stuck"
              ? `${name} 疑似卡住`
              : `${name} 执行出错`,
        why: transcript.lastError ?? transcript.activity ?? "请点击打开成员详情检查轨迹",
        targetMember: name,
        targetSeq: null,
      });
    }
  }

  // Sort members: coordinator -> error/quota/stuck -> working -> worker -> stopped -> aux (monitor/narrator) -> killed
  const roleWeight = (m: SwarmMemberInfo): number => {
    if (m.role === "coordinator") return 0;
    if (m.killed) return 6;
    if (m.status === "error" || m.status === "quota" || m.status === "stuck") return 1;
    if (m.status === "working") return 2;
    if (!m.isRoleWorker && m.status !== "stopped") return 3;
    if (!m.isRoleWorker && m.status === "stopped") return 4;
    return 5;
  };
  members.sort((a, b) => roleWeight(a) - roleWeight(b) || a.name.localeCompare(b.name));

  // Read legacy view.json (first in swarmDir, fallback to narrator's swarm_view dir),
  // then synthesize from plan.json if absent.
  let parsedView = parseSanitizedViewJson(viewPath, headSeq);
  if (!parsedView && narratorConvId) {
    const narDir = resolveSafeConvDir(brainRoot, narratorConvId);
    if (narDir) {
      parsedView = parseSanitizedViewJson(path.join(narDir, "swarm_view", "view.json"), headSeq);
    }
  }
  let overview: SwarmOverviewData | null = parsedView?.overview ?? null;
  if (!overview && plan) {
    overview = synthesizeOverviewFromPlan(plan, title, members, allPosts, headSeq);
  }

  // Unified Count Semantics (Contract v2 #1):
  // Exclude role workers (`monitor`, `narrator`, `*-N`) AND `coordinator` from worker counts.
  const taskWorkers = members.filter((m) => m.role !== "coordinator" && !m.isRoleWorker);
  const liveTaskWorkers = taskWorkers.filter((m) => !m.killed);
  const workingWorkers = liveTaskWorkers.filter((m) => m.status === "working");
  const workingCount = workingWorkers.length;
  const waitingCount = liveTaskWorkers.filter((m) => m.status === "waiting").length;
  const stoppedCount = liveTaskWorkers.filter((m) => m.status === "stopped").length;
  const stuckCount = liveTaskWorkers.filter((m) => m.status === "stuck").length;
  const quotaCount = liveTaskWorkers.filter((m) => m.status === "quota").length;
  const errorCount = liveTaskWorkers.filter((m) => m.status === "error" || m.status === "quota").length;
  const killedCount = taskWorkers.filter((m) => m.killed).length;
  const totalWorkers = liveTaskWorkers.length;
  const activeWorkers = workingWorkers.map((m) => m.name);

  // Determine `closed` (Contract v2 / #8):
  // No live non-role worker working (nor coordinator working), no live systemAttention,
  // and latest non-control, non-role team post is from coordinator starting with [done].
  const anyNonRoleWorking = members.some((m) => !m.killed && !m.isRoleWorker && m.status === "working");
  let latestTeamPost: RawParsedBoardPost | null = null;
  for (let i = allPosts.length - 1; i >= 0; i -= 1) {
    const p = allPosts[i]!;
    if (p.control) continue;
    const role = memberRoleByName.get(p.agent.toLowerCase()) ?? resolveMemberRole(p.agent, null);
    if (isRoleWorkerRole(role)) continue;
    latestTeamPost = p;
    break;
  }
  const closed =
    !anyNonRoleWorking &&
    systemAttention.length === 0 &&
    latestTeamPost !== null &&
    latestTeamPost.agent.toLowerCase() === "coordinator" &&
    COORDINATOR_DONE_RE.test(latestTeamPost.text);

  // Determine `stall` (Contract v2 / #8):
  // Monitor's latest [stall] post ONLY while !closed, !anyNonRoleWorking, !coordinatorNeedsYou,
  // coordinator hasn't read+replied past it, and no newer team post superseded it.
  let stall: SwarmStallInfo | null = null;
  if (!closed && !anyNonRoleWorking && !coordinatorNeedsYou) {
    let latestStallPost: RawParsedBoardPost | null = null;
    for (let i = allPosts.length - 1; i >= 0; i -= 1) {
      const p = allPosts[i]!;
      if (p.control) continue;
      const role = memberRoleByName.get(p.agent.toLowerCase()) ?? resolveMemberRole(p.agent, null);
      if (role === "monitor" && p.tags.includes("stall")) {
        latestStallPost = p;
        break;
      }
    }
    if (latestStallPost) {
      const supersededByTeam = latestTeamPost !== null && latestTeamPost.seq > latestStallPost.seq;
      const coordMember = members.find((m) => m.role === "coordinator");
      const coordReadAndReplied =
        Boolean(coordMember && coordMember.lastReadSeq >= latestStallPost.seq) &&
        (lastPostSeqByAgent.get("coordinator") ?? 0) > latestStallPost.seq;
      if (!supersededByTeam && !coordReadAndReplied) {
        stall = {
          seq: latestStallPost.seq,
          agent: latestStallPost.agent,
          text: latestStallPost.text.slice(0, 320),
          time: latestStallPost.time,
        };
      }
    }
  }

  // Screenshots (reel.frames > worker Screenshot: lines)
  const screenshotData = collectVerifiedScreenshots({
    brainRoot,
    threadId: opts.threadId,
    coordinatorConvId,
    allPosts,
    memberRoleByName,
    reelFrames: parsedView?.reelFrames ?? [],
  });

  return {
    coordinatorConvId,
    brainRoot,
    swarmDir,
    title,
    headSeq,
    workingCount,
    waitingCount,
    stoppedCount,
    stuckCount,
    quotaCount,
    errorCount,
    killedCount,
    totalWorkers,
    activeWorkers,
    closed,
    needsYou: coordinatorNeedsYou,
    stall,
    narratorState,
    overview,
    plan,
    swarmMeta,
    channels,
    screenshots: screenshotData.timeline,
    screenshotEntriesById: screenshotData.byId,
    screenshotEntriesByRealPath: screenshotData.byRealPath,
    screenshotsBySeq: screenshotData.bySeq,
    systemAttention,
    members,
    allPosts,
    latestMtimeMs,
  };
}

export function buildEmptySwarmSnapshot(nowMs = Date.now()): SwarmSnapshot {
  return {
    found: false,
    coordinatorConvId: null,
    title: "",
    headSeq: 0,
    workingCount: 0,
    waitingCount: 0,
    stoppedCount: 0,
    stuckCount: 0,
    quotaCount: 0,
    errorCount: 0,
    killedCount: 0,
    totalWorkers: 0,
    closed: false,
    needsYou: false,
    stall: null,
    openBoardUri: DEFAULT_OPEN_BOARD_URI,
    narratorState: "absent",
    overview: null,
    plan: null,
    swarmMeta: null,
    channels: [],
    screenshots: [],
    systemAttention: [],
    members: [],
    posts: [],
    hasMorePosts: false,
    fetchedAt: new Date(nowMs).toISOString(),
  };
}

export function buildThreadSwarmSummaryFromState(state: ComputedSwarmState): ThreadSwarmSummary {
  const overviewAttentionCount = state.overview?.attention.length ?? 0;
  const stallAlert = state.stuckCount > 0 || state.stall !== null;
  const quotaAlert = state.quotaCount > 0;
  const attentionCount =
    state.systemAttention.length + overviewAttentionCount + (state.stall ? 1 : 0);

  return {
    title: state.title,
    active: state.workingCount > 0,
    workingCount: state.workingCount,
    waitingCount: state.waitingCount,
    errorCount: state.errorCount,
    totalCount: state.totalWorkers,
    totalWorkers: state.totalWorkers,
    updatedAtMs: state.latestMtimeMs > 0 ? Math.trunc(state.latestMtimeMs) : null,
    coordinatorConvId: state.coordinatorConvId,
    stoppedCount: state.stoppedCount,
    stuckCount: state.stuckCount,
    quotaCount: state.quotaCount,
    stallAlert,
    quotaAlert,
    needsYou: state.needsYou,
    closed: state.closed,
    attentionCount,
    headSeq: state.headSeq,
    activeWorkers: state.activeWorkers,
    headline: state.overview?.headline ?? state.plan?.goalTitle ?? null,
  };
}

export function readSwarmSnapshotForConversation(
  conversationId: string,
  opts: SwarmSnapshotQueryOptions = {},
): SwarmSnapshot {
  const nowMs = opts.nowMs ?? Date.now();
  const state = computeFullSwarmState(conversationId, {
    brainRoots: opts.brainRoots,
    nowMs,
    threadId: opts.threadId,
  });
  if (!state) return buildEmptySwarmSnapshot(nowMs);

  const channelFilter = opts.channel?.trim().toLowerCase() || null;
  const sinceSeq = typeof opts.since === "number" && Number.isFinite(opts.since) && opts.since > 0
    ? Math.trunc(opts.since)
    : null;
  const beforeSeq = typeof opts.before === "number" && Number.isFinite(opts.before) && opts.before > 0
    ? Math.trunc(opts.before)
    : null;
  const limit =
    typeof opts.limit === "number" && Number.isFinite(opts.limit) && opts.limit > 0
      ? Math.min(MAX_BOARD_LIMIT, Math.trunc(opts.limit))
      : DEFAULT_BOARD_LIMIT;

  let filtered = state.allPosts;
  if (channelFilter && channelFilter !== "all") {
    filtered = filtered.filter((p) => p.channel === channelFilter);
  }
  if (sinceSeq !== null) {
    filtered = filtered.filter((p) => p.seq > sinceSeq);
  }
  if (beforeSeq !== null) {
    filtered = filtered.filter((p) => p.seq < beforeSeq);
  }

  const hasMorePosts = filtered.length > limit;
  const pagedRaw =
    sinceSeq !== null && beforeSeq === null
      ? filtered.slice(0, limit)
      : filtered.slice(-limit);

  // Constrain mentions/channelMentions to real Swarm members/channels when known,
  // avoiding false chips from code annotations (e.g. @Immutable) or doc examples (@#channel).
  const knownMentionTargets = new Set<string>(["all"]);
  for (const m of state.members) {
    const lower = m.name.trim().toLowerCase();
    if (!lower) continue;
    knownMentionTargets.add(lower);
    const groupMatch = /^(.+)-\d+$/.exec(lower);
    if (groupMatch?.[1]) knownMentionTargets.add(groupMatch[1]);
  }
  for (const p of state.allPosts) {
    const author = p.agent.trim().toLowerCase();
    if (author) knownMentionTargets.add(author);
  }
  const hasKnownMembers = state.members.length > 0;
  const knownChannels = new Set<string>(state.channels.map((ch) => ch.name.trim().toLowerCase()).filter(Boolean));
  const hasKnownChannels = knownChannels.size > 0;

  const posts: SwarmBoardPost[] = pagedRaw.map((p) => ({
    seq: p.seq,
    agent: p.agent,
    text: p.text,
    time: p.time,
    timeMs: p.timeMs,
    mentions: hasKnownMembers ? p.mentions.filter((m) => knownMentionTargets.has(m)) : p.mentions,
    channelMentions: hasKnownChannels ? p.channelMentions.filter((ch) => knownChannels.has(ch)) : p.channelMentions,
    seqRefs: p.control ? [] : extractSeqRefs(p.text, state.headSeq),
    tags: p.tags,
    kind: p.kind,
    channel: p.channel,
    control: p.control
      ? {
          op: p.control.op,
          channel: p.control.channel,
          ...(p.control.topic !== null ? { topic: p.control.topic } : {}),
          ...(p.control.members ? { members: p.control.members } : {}),
        }
      : null,
    screenshots: state.screenshotsBySeq.get(p.seq) ?? [],
    requestId: p.requestId,
    authorConversationId: p.authorConversationId,
  }));

  return {
    found: true,
    coordinatorConvId: state.coordinatorConvId,
    title: state.title,
    headSeq: state.headSeq,
    workingCount: state.workingCount,
    waitingCount: state.waitingCount,
    stoppedCount: state.stoppedCount,
    stuckCount: state.stuckCount,
    quotaCount: state.quotaCount,
    errorCount: state.errorCount,
    killedCount: state.killedCount,
    totalWorkers: state.totalWorkers,
    closed: state.closed,
    needsYou: state.needsYou,
    stall: state.stall,
    openBoardUri: DEFAULT_OPEN_BOARD_URI,
    narratorState: state.narratorState,
    overview: state.overview,
    plan: state.plan,
    swarmMeta: state.swarmMeta,
    channels: state.channels,
    screenshots: state.screenshots,
    systemAttention: state.systemAttention,
    members: state.members,
    posts,
    hasMorePosts,
    fetchedAt: new Date(nowMs).toISOString(),
  };
}

/**
 * Serves a verified screenshot belonging strictly to this conversation's Swarm
 * (`view.json` `reel.frames` or non-role worker `Screenshot:` board posts), enforcing
 * `.png/.jpg/.jpeg/.webp`, `<= 8 MiB`, and `realpathSync` containment inside `brainRoot`.
 */
export function readSwarmScreenshotAsset(
  conversationId: string,
  screenshotId: string,
  opts: {
    readonly brainRoots?: readonly string[];
    readonly threadId?: string | null;
    readonly fallbackPath?: string | null;
  } = {},
): SwarmScreenshotAsset {
  const cleanId = screenshotId.trim();
  const fallbackPath = opts.fallbackPath?.trim() ?? "";
  if (!cleanId && !fallbackPath) {
    throw new SwarmAssetError("INVALID_ID", "缺少截图 ID 或路径");
  }
  if (cleanId && !/^[A-Za-z0-9._-]+$/.test(cleanId)) {
    throw new SwarmAssetError("INVALID_ID", `非法的截图 ID: ${cleanId}`);
  }
  if (
    fallbackPath &&
    (fallbackPath.includes("%") ||
      fallbackPath.includes("\0") ||
      fallbackPath.includes("\\") ||
      /(?:^|\/)\.\.?(?:\/|$)/.test(fallbackPath))
  ) {
    throw new SwarmAssetError("FORBIDDEN", "非法的截图路径");
  }

  const state = computeFullSwarmState(conversationId, {
    brainRoots: opts.brainRoots,
    threadId: opts.threadId,
  });
  if (!state) {
    throw new SwarmAssetError("NOT_FOUND", "当前会话没有关联的 Swarm 蜂群");
  }

  let matched: VerifiedScreenshotEntry | undefined;
  if (cleanId && cleanId !== "by-path") {
    matched = state.screenshotEntriesById.get(cleanId);
  }
  if (!matched && fallbackPath) {
    // Validate brain-root containment before allowlist lookup and return uniform FORBIDDEN
    // for any path outside brainRoot, non-existent, or absent from this Swarm's allowlist
    // so `?path=` cannot act as a host filesystem existence oracle.
    const validated = validateBrainScreenshotPath(state.brainRoot, fallbackPath);
    if (!validated) {
      throw new SwarmAssetError("FORBIDDEN", "该路径不在当前蜂群的截图白名单内");
    }
    matched = state.screenshotEntriesByRealPath.get(validated.realPath);
    if (!matched) {
      throw new SwarmAssetError("FORBIDDEN", "该路径不在当前蜂群的截图白名单内");
    }
  }
  if (!matched) {
    throw new SwarmAssetError("NOT_FOUND", "未找到该蜂群截图");
  }

  // Re-verify containment & bounds at read time
  const rechecked = validateBrainScreenshotPath(state.brainRoot, matched.realPath);
  if (!rechecked) {
    // Distinguish TOO_LARGE vs FORBIDDEN/NOT_FOUND
    try {
      const st = fs.statSync(matched.realPath);
      if (st.isFile() && st.size > MAX_SCREENSHOT_BYTES) {
        throw new SwarmAssetError("TOO_LARGE", "截图文件超过 8 MiB 上限");
      }
    } catch (err) {
      if (err instanceof SwarmAssetError) throw err;
    }
    throw new SwarmAssetError("FORBIDDEN", "截图文件不可访问或越出安全目录");
  }

  const buffer = fs.readFileSync(rechecked.realPath);
  const etag = `"${crypto.createHash("sha1").update(buffer).digest("hex").slice(0, 20)}"`;
  return {
    id: matched.item.id,
    fileName: rechecked.fileName,
    mimeType: rechecked.mimeType,
    buffer,
    etag,
  };
}

/**
 * Resolves a member (by roster name OR conversationId) strictly within a conversation's Swarm roster.
 */
export function resolveSwarmMember(
  conversationId: string,
  memberKey: string,
  opts: { readonly brainRoots?: readonly string[]; readonly nowMs?: number } = {},
): {
  readonly brainRoot: string;
  readonly coordinatorConvId: string;
  readonly member: SwarmMemberInfo;
} | null {
  const key = memberKey.trim();
  if (!key) return null;
  const state = computeFullSwarmState(conversationId, {
    brainRoots: opts.brainRoots,
    nowMs: opts.nowMs,
  });
  if (!state) return null;
  const keyLower = key.toLowerCase();
  const member = state.members.find(
    (m) => m.name.toLowerCase() === keyLower || m.conversationId.toLowerCase() === keyLower,
  );
  if (!member) return null;
  return {
    brainRoot: state.brainRoot,
    coordinatorConvId: state.coordinatorConvId,
    member,
  };
}

/**
 * Returns the set of all member `conversation_id`s (lowercased) belonging to this conversation's Swarm.
 */
export function listSwarmMemberConversationIds(
  conversationId: string,
  opts: { readonly brainRoots?: readonly string[] } = {},
): Set<string> {
  const out = new Set<string>();
  const state = computeFullSwarmState(conversationId, { brainRoots: opts.brainRoots });
  if (!state) return out;
  if (state.coordinatorConvId) out.add(state.coordinatorConvId.toLowerCase());
  for (const m of state.members) {
    if (m.conversationId) out.add(m.conversationId.toLowerCase());
  }
  return out;
}

function mapSwarmStatusToSubagentStatus(status: SwarmMemberStatus): AgySubagentStatus {
  switch (status) {
    case "working":
    case "stuck":
      return "running";
    case "killed":
      return "killed";
    case "error":
    case "quota":
      return "failed";
    case "waiting":
    case "stopped":
      return "completed";
  }
}

/**
 * Reads a verified Swarm member's live `transcript.jsonl` / `transcript_full.jsonl` directly from disk
 * (bounded, safe `realpathSync` containment inside `brainRoot`).
 */
export function readSwarmMemberTranscriptFromDisk(
  conversationId: string,
  memberKey: string,
  opts: {
    readonly brainRoots?: readonly string[];
    readonly full?: boolean;
    readonly stepLimit?: number;
    readonly nowMs?: number;
  } = {},
): SwarmMemberTranscriptResult {
  const cleanKey = memberKey.trim();
  if (!cleanKey) {
    throw new AgySubagentError("INVALID_ID", "缺少蜂群成员标识");
  }
  const resolved = resolveSwarmMember(conversationId, cleanKey, {
    brainRoots: opts.brainRoots,
    nowMs: opts.nowMs,
  });
  if (!resolved) {
    throw new AgySubagentError("FORBIDDEN", `目标成员「${cleanKey}」不属于当前蜂群`);
  }

  const { brainRoot, coordinatorConvId, member } = resolved;
  const subStatus = mapSwarmStatusToSubagentStatus(member.status);
  const wantFull = opts.full === true;
  const maxStepLimit = wantFull ? 2000 : 800;
  const defaultStepLimit = wantFull ? 2000 : 200;
  const stepLimit =
    typeof opts.stepLimit === "number" && Number.isFinite(opts.stepLimit) && opts.stepLimit > 0
      ? Math.min(maxStepLimit, Math.trunc(opts.stepLimit))
      : defaultStepLimit;

  if (!member.conversationId) {
    return {
      childId: member.name,
      parentId: coordinatorConvId,
      directParentId: coordinatorConvId,
      depth: member.role === "coordinator" ? 0 : 1,
      title: member.name,
      agentName: member.name,
      stepCount: member.stepCount,
      killed: member.killed,
      updatedAt: member.updatedAtMs ? new Date(member.updatedAtMs).toISOString() : null,
      status: subStatus,
      telemetry: {
        model: member.model,
        inputTokens: 0,
        outputTokens: 0,
        cacheReadTokens: 0,
        durationMs: null,
      },
      hasTruncatedSteps: false,
      fullLoaded: opts.full === true,
      steps: [],
      member,
    };
  }

  const convDir = resolveSafeConvDir(brainRoot, member.conversationId);
  if (!convDir) {
    throw new AgySubagentError("FORBIDDEN", "成员对话目录越出安全边界");
  }

  const logsDir = path.join(convDir, ".system_generated", "logs");
  const fullFile = path.join(logsDir, "transcript_full.jsonl");
  const compactFile = path.join(logsDir, "transcript.jsonl");
  const useFullFile = wantFull && fs.existsSync(fullFile);
  const targetFile = useFullFile ? fullFile : compactFile;

  if (!fs.existsSync(targetFile)) {
    return {
      childId: member.conversationId,
      parentId: coordinatorConvId,
      directParentId: coordinatorConvId,
      depth: member.role === "coordinator" ? 0 : 1,
      title: member.name,
      agentName: member.name,
      stepCount: member.stepCount,
      killed: member.killed,
      updatedAt: member.updatedAtMs ? new Date(member.updatedAtMs).toISOString() : null,
      status: subStatus,
      telemetry: {
        model: member.model,
        inputTokens: 0,
        outputTokens: 0,
        cacheReadTokens: 0,
        durationMs: null,
      },
      hasTruncatedSteps: false,
      fullLoaded: useFullFile,
      steps: [],
      member,
    };
  }

  let realTarget: string;
  let realRoot: string;
  try {
    realRoot = fs.realpathSync(brainRoot);
    realTarget = fs.realpathSync(targetFile);
  } catch {
    throw new AgySubagentError("NOT_FOUND", "成员对话尚未产生记录");
  }
  if (!realTarget.startsWith(realRoot + path.sep)) {
    throw new AgySubagentError("FORBIDDEN", "成员日志指向非法位置");
  }

  const stat = fs.statSync(realTarget);
  const maxBytes = useFullFile ? MAX_FULL_TRANSCRIPT_BYTES : MAX_COMPACT_TRANSCRIPT_BYTES;
  const text =
    stat.size > maxBytes
      ? readTailText(realTarget, maxBytes)
      : fs.readFileSync(realTarget, "utf8");

  const parsed = parseSubagentTranscriptDetailed(text, subStatus, {
    stepLimit,
    textLimit: useFullFile ? 32_000 : 8_000,
  });

  return {
    childId: member.conversationId,
    parentId: coordinatorConvId,
    directParentId: coordinatorConvId,
    depth: member.role === "coordinator" ? 0 : 1,
    title: member.name,
    agentName: member.name,
    stepCount: Math.max(member.stepCount, parsed.steps.length),
    killed: member.killed,
    updatedAt: member.updatedAtMs
      ? new Date(member.updatedAtMs).toISOString()
      : new Date(stat.mtimeMs).toISOString(),
    status: subStatus,
    telemetry: {
      ...parsed.telemetry,
      model: parsed.telemetry.model ?? member.model,
    },
    hasTruncatedSteps: parsed.hasTruncatedSteps || stat.size > maxBytes,
    fullLoaded: useFullFile,
    steps: parsed.steps,
    member,
  };
}

/**
 * Normalizes sidecar Swarm deep-link tab names and aliases to canonical board tabs.
 */
export function normalizeSidecarSwarmTab(
  raw: string | null | undefined,
): SwarmBoardCanonicalTab | null {
  const clean = raw?.trim().toLowerCase() ?? "";
  if (!clean) return null;
  if (clean === "overview" || clean === "plan" || clean === "summary") return "overview";
  if (clean === "members" || clean === "roster" || clean === "workers") return "members";
  if (clean === "board" || clean === "feed" || clean === "posts" || clean === "messages") {
    return "board";
  }
  if (
    clean === "timeline" ||
    clean === "screenshots" ||
    clean === "reel" ||
    clean === "gallery"
  ) {
    return "timeline";
  }
  return null;
}

/**
 * Parses a `sidecar://swarm/...` URI into actionable navigation metadata.
 */
export function parseSidecarSwarmUri(rawUri: string): ParsedSidecarSwarmUri {
  const empty: ParsedSidecarSwarmUri = {
    valid: false,
    action: "open_board",
    coordinatorConvId: null,
    tab: null,
    channel: null,
    seq: null,
    member: null,
  };
  const trimmed = rawUri.trim();
  if (!/^sidecar:\/\/swarm(?:\/|\?|#|$)/i.test(trimmed)) return empty;

  try {
    const url = new URL(trimmed);
    if (url.protocol.toLowerCase() !== "sidecar:" || url.hostname.toLowerCase() !== "swarm") {
      return empty;
    }
    const segs = url.pathname
      .split("/")
      .map((s) => s.trim())
      .filter(Boolean);
    const first = segs[0]?.toLowerCase() ?? "";
    const firstTab = normalizeSidecarSwarmTab(first);
    let action = "open_board";
    let pathConvId: string | null = null;
    let pathTab: SwarmBoardCanonicalTab | null = null;
    let pathMember: string | null = null;
    if (first === "swarm_board" || first === "open_board" || first === "") {
      action = "open_board";
      const seg1 = segs[1];
      if (seg1) {
        const seg1Tab = normalizeSidecarSwarmTab(seg1);
        if (seg1Tab) {
          pathTab = seg1Tab;
          if (seg1Tab === "members" && segs[2]) pathMember = segs[2];
        } else {
          pathConvId = seg1;
        }
      }
    } else if (firstTab) {
      action = "open_board";
      pathTab = firstTab;
      if (firstTab === "members" && segs[1]) {
        pathMember = segs[1];
      }
    } else if (/^[0-9a-f-]{8,}$/i.test(first)) {
      action = "open_board";
      pathConvId = segs[0] ?? null;
      const seg1Tab = normalizeSidecarSwarmTab(segs[1]);
      if (seg1Tab) pathTab = seg1Tab;
    } else {
      action = first;
      if (segs[1]) pathConvId = segs[1];
    }

    const q = url.searchParams;
    const coordinatorConvId =
      asStr(q.get("coordinatorConvId")) ??
      asStr(q.get("swarmId")) ??
      asStr(q.get("swarm")) ??
      asStr(q.get("conv")) ??
      asStr(q.get("conversationId")) ??
      pathConvId;

    const tab =
      normalizeSidecarSwarmTab(asStr(q.get("tab")) ?? asStr(q.get("view"))) ??
      pathTab;
    const rawChannel = asStr(q.get("channel")) ?? asStr(q.get("ch"));
    const channel = rawChannel ? rawChannel.replace(/^#/, "").toLowerCase() || null : null;
    const rawSeq =
      asStr(q.get("seq")) ??
      asStr(q.get("post")) ??
      asStr(url.hash.replace(/^#(?:seq[-_]?)?/i, ""));
    const seqClean = rawSeq?.replace(/^#/, "") ?? "";
    const seqNum = /^\d+$/.test(seqClean) ? Number.parseInt(seqClean, 10) : Number.NaN;
    const seq = Number.isInteger(seqNum) && seqNum > 0 ? seqNum : null;
    const rawMember = asStr(q.get("member")) ?? asStr(q.get("worker")) ?? pathMember;
    const member = rawMember ? rawMember.replace(/^@/, "").trim() || null : null;

    return {
      valid: true,
      action,
      coordinatorConvId,
      tab,
      channel,
      seq,
      member,
    };
  } catch {
    return empty;
  }
}

interface SwarmSummaryCacheEntry {
  readonly checkedAtMs: number;
  readonly mtimeMs: number;
  readonly summary: ThreadSwarmSummary | null;
}

const threadSwarmSummaryCache = new Map<string, SwarmSummaryCacheEntry>();
const MAX_SWARM_SUMMARY_CACHE_ENTRIES = 256;

function setSwarmSummaryCache(key: string, entry: SwarmSummaryCacheEntry): void {
  if (threadSwarmSummaryCache.has(key)) {
    threadSwarmSummaryCache.delete(key);
  } else if (threadSwarmSummaryCache.size >= MAX_SWARM_SUMMARY_CACHE_ENTRIES) {
    const oldestKey = threadSwarmSummaryCache.keys().next().value;
    if (oldestKey) threadSwarmSummaryCache.delete(oldestKey);
  }
  threadSwarmSummaryCache.set(key, entry);
}

export function invalidateSwarmSummaryCache(conversationId?: string): void {
  if (!conversationId) {
    threadSwarmSummaryCache.clear();
    return;
  }
  threadSwarmSummaryCache.delete(conversationId.trim());
}

/**
 * Lightweight, fast cached Swarm status summary for a conversation (used to hydrate `ThreadSummary.swarmSummary`
 * across `/api/bootstrap`, `/api/threads`, `/api/threads/:id`, `stream.ready`, `shell.snapshot`, and `thread.updated`).
 * Uses the EXACT same unified count & transcript-first semantics as `SwarmSnapshot`.
 */
export function readThreadSwarmSummary(
  conversationId: string,
  opts: { readonly brainRoots?: readonly string[]; readonly nowMs?: number; readonly bypassCache?: boolean } = {},
): ThreadSwarmSummary | null {
  const cleanId = conversationId.trim();
  if (!cleanId) return null;
  const nowMs = opts.nowMs ?? Date.now();
  const useCache = !opts.bypassCache && !opts.brainRoots;

  if (useCache) {
    const cached = threadSwarmSummaryCache.get(cleanId);
    if (cached && nowMs - cached.checkedAtMs < SWARM_SUMMARY_CACHE_TTL_MS) {
      if (cached.summary === null) return null;
      // Fast stat check on key files before returning cached positive summary
      const brainRoots = resolveBrainRoots();
      for (const root of brainRoots) {
        const convDir = resolveSafeConvDir(root, cleanId);
        if (!convDir) continue;
        const swarmDir = path.join(convDir, ".system_generated", "swarm");
        if (!hasSwarmMarkerFiles(swarmDir)) continue;
        const quickMtime = Math.max(
          safeMtimeMs(path.join(swarmDir, "members.json")),
          safeMtimeMs(path.join(swarmDir, "plan.json")),
          safeMtimeMs(path.join(swarmDir, "board.jsonl")),
          safeMtimeMs(path.join(swarmDir, "swarm.json")),
          safeMtimeMs(path.join(swarmDir, "view.json")),
        );
        if (quickMtime <= cached.mtimeMs) {
          return cached.summary;
        }
        break;
      }
    }
  }

  const state = computeFullSwarmState(cleanId, {
    brainRoots: opts.brainRoots,
    nowMs,
    skipWorkerScan: true,
  });

  if (!state) {
    if (useCache) {
      setSwarmSummaryCache(cleanId, { checkedAtMs: nowMs, mtimeMs: 0, summary: null });
    }
    return null;
  }

  const summary = buildThreadSwarmSummaryFromState(state);
  if (useCache) {
    setSwarmSummaryCache(cleanId, {
      checkedAtMs: nowMs,
      mtimeMs: state.latestMtimeMs,
      summary,
    });
  }
  return summary;
}

export function hydrateThreadSummaryWithSwarm<T extends ThreadSummary>(
  thread: T,
  opts?: { readonly brainRoots?: readonly string[]; readonly nowMs?: number; readonly bypassCache?: boolean },
): T {
  if (thread.swarmSummary !== undefined || thread.engine !== "agy" || !thread.agySessionId) {
    return thread;
  }
  const summary = readThreadSwarmSummary(thread.agySessionId, opts);
  if (!summary) return thread;
  return { ...thread, swarmSummary: summary };
}

export function hydrateThreadSummariesWithSwarm<T extends ThreadSummary>(
  threads: readonly T[],
  opts?: { readonly brainRoots?: readonly string[]; readonly nowMs?: number; readonly bypassCache?: boolean },
): T[] {
  return threads.map((t) => hydrateThreadSummaryWithSwarm(t, opts));
}

export function listRecentSwarms(
  opts: { readonly brainRoots?: readonly string[]; readonly limit?: number } = {},
): SwarmSummaryBrief[] {
  const roots = resolveBrainRoots(opts.brainRoots);
  const limit = Math.max(1, Math.min(20, opts.limit ?? 10));
  const out: SwarmSummaryBrief[] = [];

  for (const root of roots) {
    try {
      const entries = fs.readdirSync(root, { withFileTypes: true });
      for (const entry of entries) {
        if (!entry.isDirectory()) continue;
        const swarmDir = path.join(root, entry.name, ".system_generated", "swarm");
        if (!hasSwarmMarkerFiles(swarmDir)) continue;
        try {
          const updatedAtMs = Math.max(
            safeMtimeMs(path.join(swarmDir, "members.json")),
            safeMtimeMs(path.join(swarmDir, "board.jsonl")),
            safeMtimeMs(path.join(swarmDir, "plan.json")),
            safeMtimeMs(path.join(swarmDir, "swarm.json")),
          );
          const snap = readSwarmSnapshotForConversation(entry.name, { brainRoots: [root] });
          if (!snap.found) continue;
          out.push({
            coordinatorConvId: entry.name,
            title: snap.title,
            headSeq: snap.headSeq,
            memberCount: snap.members.length,
            workingCount: snap.workingCount,
            updatedAtMs: Math.trunc(updatedAtMs),
          });
        } catch {
          continue;
        }
      }
    } catch {
      continue;
    }
  }
  out.sort((a, b) => b.updatedAtMs - a.updatedAtMs);
  return out.slice(0, limit);
}
