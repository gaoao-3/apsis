import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { ThreadSummary, ThreadSwarmSummary } from "../types.ts";

/**
 * Antigravity Hub Milestone 6.1 — Zero-Sidecar Native Swarm Board Reader.
 *
 * Directly reads the open read-only file contract documented by Antigravity's
 * builtin `swarm_board` plugin (`<appData>/brain/<coordinatorConv>/.system_generated/swarm/`):
 * - `swarm.json` (swarm version, backend, swarm_id, created_at, optional title)
 * - `members.json` (roster, roles, wake_mode, phase, applied_model/desired_model/model, wait_since, last_read_seq, killed)
 * - `plan.json` (new Antigravity structured goal / tasks / threads plan)
 * - `view.json` (legacy narrator overview capped at 64 KB with strict enum sanitization)
 * - `board.jsonl` (append-only feed `{seq, agent, text, time, kind?, channel?}` with `@mention` extraction)
 * - `<memberConv>/.system_generated/logs/transcript.jsonl` (real-time working/waiting/stuck/error/quota status)
 *
 * Security: Every resolved conversation/file path is strictly verified via `realpath`
 * to remain inside `<appData>/brain/`.
 */

const MAX_VIEW_JSON_BYTES = 64 * 1024;
const MAX_BOARD_LINES = 300;
const MAX_BOARD_POST_CHARS = 4000;
const MAX_TRANSCRIPT_TAIL_BYTES = 64 * 1024;
const STUCK_THRESHOLD_MS = 10 * 60 * 1000;
const SWARM_SUMMARY_CACHE_TTL_MS = 1500;

export type SwarmMemberStatus = "working" | "waiting" | "killed" | "stuck" | "error" | "quota";

export interface SwarmMemberInfo {
  readonly name: string;
  readonly conversationId: string;
  readonly model: string | null;
  readonly role: string; // "coordinator" | "worker" | "narrator" | "monitor" | ...
  readonly status: SwarmMemberStatus;
  readonly wakeMode: string | null;
  readonly unreadCount: number;
  readonly lastReadSeq: number;
  readonly stepCount: number;
  readonly activity: string | null;
  readonly lastError: string | null;
  readonly killed: boolean;
  readonly updatedAtMs: number | null;
  readonly task?: string | null;
  readonly phase?: string | null;
  readonly waitSince?: number | null;
  readonly workspaceMode?: string | null;
}

export interface SwarmBoardPost {
  readonly seq: number;
  readonly agent: string;
  readonly text: string;
  readonly time: string | null;
  readonly mentions: readonly string[];
  readonly kind?: string | null;
  readonly channel?: string | null;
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

export interface SwarmWorkstreamItem {
  readonly id: string;
  readonly title: string;
  readonly owners: readonly string[];
  readonly state: "queued" | "active" | "blocked" | "review" | "done" | "failed";
  readonly note: string;
}

export interface SwarmOverviewData {
  readonly headline: string;
  readonly summary?: string | null;
  readonly source?: "view" | "plan";
  readonly phaseLabel: string | null;
  readonly phaseIndex: number | null;
  readonly phaseTotal: number | null;
  readonly asOfSeq: number;
  readonly updatedAt: string | null;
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
}

export interface SwarmSnapshot {
  readonly found: boolean;
  readonly coordinatorConvId: string | null;
  readonly title: string;
  readonly headSeq: number;
  readonly workingCount: number;
  readonly waitingCount: number;
  readonly killedCount: number;
  readonly narratorState: "absent" | "working" | "waiting" | "killed" | "paused";
  readonly overview: SwarmOverviewData | null;
  readonly plan?: SwarmPlanData | null;
  readonly swarmMeta?: SwarmMetaData | null;
  readonly systemAttention: readonly SwarmAttentionItem[];
  readonly members: readonly SwarmMemberInfo[];
  readonly posts: readonly SwarmBoardPost[];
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

/**
 * Resolves candidate `<appData>/brain` directories on the host.
 */
export function resolveBrainRoots(explicitBrainRoots?: readonly string[]): string[] {
  if (explicitBrainRoots && explicitBrainRoots.length > 0) {
    return explicitBrainRoots.filter((r) => {
      try {
        return fs.statSync(r).isDirectory();
      } catch {
        return false;
      }
    });
  }
  const candidates = new Set<string>();
  const envAppData = process.env.ANTIGRAVITY_SIDECAR_APP_DATA_DIR || process.env.ANTIGRAVITY_EXECUTABLE_DATA_DIR;
  if (envAppData) candidates.add(path.join(envAppData, "brain"));

  const geminiDir = path.join(os.homedir(), ".gemini");
  candidates.add(path.join(geminiDir, "antigravity-cli", "brain"));
  candidates.add(path.join(geminiDir, "antigravity", "brain"));
  candidates.add(path.join(os.homedir(), ".keycode", "antigravity", "profile", "antigravity-acp", "brain"));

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
  return Array.from(new Set(out));
}

/**
 * Validates that a conversation ID is either a flat safe segment or `v1/<realm>/<actor>/<id>`
 * and resolves strictly inside `brainRoot` via `realpathSync`.
 */
export function resolveSafeConvDir(brainRoot: string, convId: string): string | null {
  const clean = convId.trim();
  if (!clean || clean.includes("\0") || clean.includes("\\") || clean.includes("..")) {
    return null;
  }
  const segments = clean.split("/");
  if (segments.length !== 1 && !(segments.length === 4 && segments[0] === "v1")) {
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

export function extractBoardMentions(text: string): string[] {
  const mentions = new Set<string>();
  const regex = /(?:^|[^A-Za-z0-9_-])@([A-Za-z0-9][A-Za-z0-9_-]{0,31})\b/g;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(text)) !== null) {
    if (m[1]) mentions.add(m[1].toLowerCase());
  }
  return Array.from(mentions);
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

interface ParsedToolCallSummary {
  readonly names: string[];
  readonly focusText: string | null;
  readonly hasSwarmWait: boolean;
}

function extractPlannerToolCalls(record: Record<string, unknown>): ParsedToolCallSummary {
  const names: string[] = [];
  let focusText: string | null = null;
  let hasSwarmWait = false;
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
    names.push(name);
    if (name === "swarm_wait") hasSwarmWait = true;
    if (name === "update_focus") {
      const args = asObj(obj.args);
      const focus = unquoteArgString(args?.focus);
      if (focus) focusText = focus;
    }
  }
  return { names, focusText, hasSwarmWait };
}

function resolveMemberRole(name: string, rawRole: string | null): string {
  if (/^narrator(-\d+)?$/i.test(name)) return "narrator";
  if (/^monitor(-\d+)?$/i.test(name)) return "monitor";
  if (name === "coordinator") return "coordinator";
  if (rawRole) return rawRole;
  return "worker";
}

function isMemberKilled(rawMember: Record<string, unknown>): boolean {
  if (rawMember.killed === true) return true;
  const phase = asStr(rawMember.phase)?.toUpperCase();
  const desired = asStr(rawMember.desired_state)?.toUpperCase();
  return phase === "KILLED" || desired === "KILLED";
}

function resolveMemberModel(rawMember: Record<string, unknown>, fallbackTranscriptModel: string | null = null): string | null {
  return (
    asStr(rawMember.applied_model) ??
    asStr(rawMember.model) ??
    asStr(rawMember.desired_model) ??
    fallbackTranscriptModel
  );
}

function inspectMemberTranscript(
  brainRoot: string,
  convId: string,
  killed: boolean,
  wakeMode: string | null,
  phase: string | null,
  nowMs: number,
): {
  readonly status: SwarmMemberStatus;
  readonly stepCount: number;
  readonly activity: string | null;
  readonly lastError: string | null;
  readonly updatedAtMs: number | null;
  readonly transcriptModel: string | null;
} {
  const wakeLower = wakeMode?.trim().toLowerCase() ?? null;
  const phaseUpper = phase?.trim().toUpperCase() ?? null;

  if (killed) {
    return {
      status: "killed",
      stepCount: 0,
      activity: null,
      lastError: null,
      updatedAtMs: null,
      transcriptModel: null,
    };
  }

  const fallbackStatusWhenMissing = (hasConvDir: boolean): SwarmMemberStatus => {
    if (wakeLower === "working") return "working";
    if (wakeLower === "mentions" || wakeLower === "all" || wakeLower === "any") return "waiting";
    if (phaseUpper === "STOPPED") return "waiting";
    if (!hasConvDir) return wakeMode ? "waiting" : "working";
    return "waiting";
  };

  const convDir = convId ? resolveSafeConvDir(brainRoot, convId) : null;
  if (!convDir) {
    return {
      status: fallbackStatusWhenMissing(false),
      stepCount: 0,
      activity: wakeLower === "working" ? "正在执行" : null,
      lastError: null,
      updatedAtMs: null,
      transcriptModel: null,
    };
  }

  const transcriptPath = path.join(convDir, ".system_generated", "logs", "transcript.jsonl");
  let mtimeMs: number | null = null;
  try {
    mtimeMs = fs.statSync(transcriptPath).mtimeMs;
  } catch {
    return {
      status: fallbackStatusWhenMissing(true),
      stepCount: 0,
      activity: wakeLower === "working" ? "正在执行" : null,
      lastError: null,
      updatedAtMs: null,
      transcriptModel: null,
    };
  }

  const tail = readTailText(transcriptPath, MAX_TRANSCRIPT_TAIL_BYTES);
  const lines = tail.split("\n").filter((l) => l.trim().length > 0);
  const parsedRecords: Record<string, unknown>[] = [];
  for (let i = lines.length - 1; i >= 0 && parsedRecords.length < 16; i--) {
    try {
      const rec = JSON.parse(lines[i]!) as unknown;
      const obj = asObj(rec);
      if (obj) parsedRecords.push(obj);
    } catch {
      continue;
    }
  }

  const lastRecord = parsedRecords[0] ?? null;
  let latestModel: string | null = null;
  let latestFocus: string | null = null;
  let latestToolName: string | null = null;
  for (const rec of parsedRecords) {
    if (!latestModel) latestModel = asStr(rec.model);
    const t = (asStr(rec.type) ?? asStr(rec.kind) ?? "").toUpperCase();
    if (t.includes("PLANNER")) {
      const calls = extractPlannerToolCalls(rec);
      if (!latestFocus && calls.focusText) latestFocus = calls.focusText;
      if (!latestToolName) {
        const notable = [...calls.names].reverse().find((n) => n !== "update_focus" && n !== "swarm_wait");
        if (notable) latestToolName = notable;
      }
    } else if (!latestToolName) {
      const tn = asStr(rec.tool) ?? asStr(rec.toolName);
      if (tn && tn !== "update_focus" && tn !== "swarm_wait") latestToolName = tn;
    }
  }

  let stepCount = lines.length;
  if (lastRecord && typeof lastRecord.step_index === "number" && Number.isFinite(lastRecord.step_index)) {
    stepCount = Math.max(stepCount, Math.trunc(lastRecord.step_index) + 1);
  }

  let status: SwarmMemberStatus = "waiting";
  let activity: string | null = null;
  let lastError: string | null = null;
  let hasExplicitError = false;
  let hasExplicitRunningTool = false;

  if (lastRecord) {
    const type = (asStr(lastRecord.type) ?? asStr(lastRecord.kind) ?? "").toUpperCase();
    const errText = asStr(lastRecord.error) ?? asStr(lastRecord.errorMessage);
    const toolName = asStr(lastRecord.tool) ?? asStr(lastRecord.toolName);
    const toolStatus = (asStr(lastRecord.status) ?? "").toUpperCase();
    const summary =
      asStr(lastRecord.summary) ?? asStr(lastRecord.text) ?? asStr(lastRecord.message) ?? asStr(lastRecord.content);
    const plannerCalls = type.includes("PLANNER") ? extractPlannerToolCalls(lastRecord) : null;

    if (type.includes("ERROR") || errText) {
      hasExplicitError = true;
      const combined = `${errText ?? ""} ${summary ?? ""}`;
      if (/RESOURCE_EXHAUSTED|429|quota/i.test(combined)) {
        status = "quota";
      } else {
        status = "error";
      }
      lastError = (errText ?? summary ?? "步骤执行失败").slice(0, 160);
    } else if (
      (toolName === "swarm_wait" && (toolStatus === "DONE" || toolStatus === "COMPLETED")) ||
      (plannerCalls?.hasSwarmWait && plannerCalls.names.every((n) => n === "swarm_wait" || n === "post_message"))
    ) {
      status = "waiting";
    } else if (toolStatus === "RUNNING" || toolStatus === "PENDING") {
      hasExplicitRunningTool = true;
      status = "working";
      activity =
        latestFocus ??
        (toolName ? `运行 ${toolName}` : latestToolName ? `运行 ${latestToolName}` : summary?.slice(0, 80) ?? "正在执行");
    } else if (type.includes("TOOL") || type.includes("PLANNER")) {
      const hasAnyToolCall = Boolean(toolName) || (plannerCalls !== null && plannerCalls.names.length > 0);
      const hasReplyOnly = !hasAnyToolCall && Boolean(summary);
      if (hasReplyOnly) {
        status = "waiting";
      } else {
        status = "working";
        const activeTool =
          toolName ??
          plannerCalls?.names.find((n) => n !== "update_focus" && n !== "swarm_wait") ??
          latestToolName;
        activity = latestFocus ?? (activeTool ? `调用 ${activeTool}` : "思考中…");
      }
    } else {
      status = "waiting";
    }
  }

  // Reconcile with authoritative Antigravity `members.json` wake_mode & phase:
  // - `wake_mode === "working"` means the member is actively executing (even if transcript's latest line is a completed GENERIC tool result).
  // - `wake_mode === "mentions" | "all" | "any"` means parked/waiting (unless transcript reports an error/quota or an actively RUNNING tool call).
  if (!hasExplicitError) {
    if (wakeLower === "working") {
      status = "working";
      if (!activity) {
        activity = latestFocus ?? (latestToolName ? `调用 ${latestToolName}` : "正在执行");
      }
    } else if (
      (wakeLower === "mentions" || wakeLower === "all" || wakeLower === "any") &&
      !hasExplicitRunningTool
    ) {
      status = "waiting";
      activity = null;
    } else if (phaseUpper === "STOPPED" && !hasExplicitRunningTool) {
      status = "waiting";
      if (!activity) activity = "已暂停（待唤醒）";
    }
  }

  if (status === "working" && mtimeMs !== null && nowMs - mtimeMs > STUCK_THRESHOLD_MS) {
    status = "stuck";
    activity = "超过 10 分钟无进展";
  }

  return {
    status,
    stepCount,
    activity,
    lastError,
    updatedAtMs: mtimeMs,
    transcriptModel: latestModel,
  };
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
    };
  } catch {
    return null;
  }
}

function parsePlanJson(filePath: string): SwarmPlanData | null {
  try {
    const st = fs.statSync(filePath);
    if (!st.isFile() || st.size === 0 || st.size > MAX_VIEW_JSON_BYTES) return null;
    const raw = JSON.parse(fs.readFileSync(filePath, "utf8")) as unknown;
    const obj = asObj(raw);
    if (!obj) return null;

    const goalObj = asObj(obj.goal);
    const goalTitle = asStr(goalObj?.title) ?? asStr(obj.title);
    const goalLine = asStr(goalObj?.line) ?? asStr(goalObj?.summary) ?? asStr(obj.line);

    const tasks: Record<string, string> = {};
    const rawTasks = asObj(obj.tasks);
    if (rawTasks) {
      for (const [k, v] of Object.entries(rawTasks).slice(0, 40)) {
        const key = k.trim();
        const desc = asStr(v);
        if (key && desc) {
          tasks[key] = desc.slice(0, 320);
        }
      }
    }

    const threads: SwarmPlanThread[] = [];
    const rawThreads = Array.isArray(obj.threads) ? obj.threads : [];
    for (const item of rawThreads.slice(0, 24)) {
      const to = asObj(item);
      if (!to) continue;
      const title = asStr(to.title);
      const goal = asStr(to.goal) ?? "";
      const threadTasks = Array.isArray(to.tasks)
        ? to.tasks.filter((x): x is string => typeof x === "string" && x.trim().length > 0).map((x) => x.trim()).slice(0, 12)
        : [];
      if (!title && !goal && threadTasks.length === 0) continue;
      threads.push({
        id: asStr(to.id) ?? `thread-${threads.length + 1}`,
        title: (title ?? goal ?? `工作流 ${threads.length + 1}`).slice(0, 140),
        goal: goal.slice(0, 280),
        tasks: threadTasks,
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
  const nonAux = resolved.filter((x) => x.member?.role !== "monitor" && x.member?.role !== "narrator");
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
  posts: readonly SwarmBoardPost[],
  headSeq: number,
): SwarmOverviewData {
  const memberByName = new Map<string, SwarmMemberInfo>();
  for (const m of members) {
    memberByName.set(m.name, m);
    memberByName.set(m.name.toLowerCase(), m);
  }
  const doneAgents = new Set<string>();
  for (const p of posts) {
    if (/\[done\]/i.test(p.text)) {
      doneAgents.add(p.agent.toLowerCase());
    }
  }
  const anyWorking = members.some((m) => m.status === "working" && m.role !== "monitor" && m.role !== "narrator");

  const workstreams: SwarmWorkstreamItem[] = [];
  if (plan.threads.length > 0) {
    for (const thread of plan.threads) {
      const state = deriveWorkstreamStateFromOwners(thread.tasks, memberByName, doneAgents, anyWorking);
      const fallbackNotes = thread.tasks
        .map((owner) => plan.tasks[owner])
        .filter((desc): desc is string => Boolean(desc))
        .join(" · ");
      workstreams.push({
        id: thread.id,
        title: thread.title.slice(0, 140),
        owners: [...thread.tasks],
        state,
        note: (thread.goal || fallbackNotes).slice(0, 240),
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

function parseSanitizedViewJson(filePath: string, headSeq: number): SwarmOverviewData | null {
  try {
    const st = fs.statSync(filePath);
    if (!st.isFile() || st.size === 0 || st.size > MAX_VIEW_JSON_BYTES) return null;
    const raw = JSON.parse(fs.readFileSync(filePath, "utf8")) as Record<string, unknown>;
    const obj = asObj(raw);
    if (!obj) return null;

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
    for (const item of rawWorkstreams.slice(0, 20)) {
      const wo = asObj(item);
      if (!wo) continue;
      const title = asStr(wo.title);
      if (!title) continue;
      const rawState = (asStr(wo.state) ?? "active").toLowerCase();
      const owners = Array.isArray(wo.owners)
        ? wo.owners.filter((x): x is string => typeof x === "string" && x.trim().length > 0).slice(0, 8)
        : [];
      workstreams.push({
        id: asStr(wo.id) ?? `ws-${workstreams.length + 1}`,
        title: title.slice(0, 140),
        owners,
        state: (VALID_WORKSTREAM_STATES.has(rawState) ? rawState : "active") as SwarmWorkstreamItem["state"],
        note: (asStr(wo.note) ?? "").slice(0, 240),
      });
    }

    const milestones = (Array.isArray(obj.milestones) ? obj.milestones : [])
      .map((m) => asStr(asObj(m)?.text))
      .filter((s): s is string => Boolean(s))
      .slice(0, 12);

    const risks = (Array.isArray(obj.risks) ? obj.risks : [])
      .map((r) => asStr(asObj(r)?.text))
      .filter((s): s is string => Boolean(s))
      .slice(0, 12);

    return {
      headline: (asStr(obj.headline) ?? "").slice(0, 200),
      summary: asStr(obj.summary)?.slice(0, 320) ?? null,
      source: "view",
      phaseLabel: asStr(phaseObj?.label),
      phaseIndex: phaseObj && phaseObj.index !== undefined ? asInt(phaseObj.index, 0) : null,
      phaseTotal: phaseObj && phaseObj.total !== undefined ? asInt(phaseObj.total, 0) : null,
      asOfSeq: Math.max(0, asInt(obj.as_of_seq, 0)),
      updatedAt: asStr(obj.updated_at),
      attention,
      workstreams,
      milestones,
      risks,
    };
  } catch {
    return null;
  }
}

function readBoardPosts(boardPath: string): { readonly posts: SwarmBoardPost[]; readonly headSeq: number } {
  const posts: SwarmBoardPost[] = [];
  let headSeq = 0;
  try {
    if (!fs.existsSync(boardPath)) return { posts: [], headSeq: 0 };
    const text = fs.readFileSync(boardPath, "utf8");
    const lines = text.split("\n").filter((l) => l.trim().length > 0);
    for (const line of lines.slice(-MAX_BOARD_LINES)) {
      try {
        const obj = JSON.parse(line) as Record<string, unknown>;
        const seq = Math.max(0, asInt(obj.seq, posts.length + 1));
        if (seq > headSeq) headSeq = seq;
        const agent = asStr(obj.agent) ?? "unknown";
        const body = typeof obj.text === "string" ? obj.text : "";
        posts.push({
          seq,
          agent,
          text: body.slice(0, MAX_BOARD_POST_CHARS),
          time: asStr(obj.time),
          mentions: extractBoardMentions(body),
          kind: asStr(obj.kind),
          channel: asStr(obj.channel),
        });
      } catch {
        continue;
      }
    }
  } catch {
    return { posts: [], headSeq: 0 };
  }
  return { posts, headSeq };
}

function hasSwarmMarkerFiles(swarmDir: string): boolean {
  return (
    fs.existsSync(path.join(swarmDir, "members.json")) ||
    fs.existsSync(path.join(swarmDir, "swarm.json")) ||
    fs.existsSync(path.join(swarmDir, "plan.json"))
  );
}

function findSwarmDirForConversation(
  conversationId: string,
  brainRoots: readonly string[],
): { readonly brainRoot: string; readonly coordinatorConvId: string; readonly swarmDir: string } | null {
  // 1. Direct coordinator match
  for (const root of brainRoots) {
    const convDir = resolveSafeConvDir(root, conversationId);
    if (!convDir) continue;
    const swarmDir = path.join(convDir, ".system_generated", "swarm");
    if (hasSwarmMarkerFiles(swarmDir)) {
      return { brainRoot: root, coordinatorConvId: conversationId, swarmDir };
    }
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
            if (m?.conversation_id === conversationId) {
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

export function readSwarmSnapshotForConversation(
  conversationId: string,
  opts: { readonly brainRoots?: readonly string[]; readonly nowMs?: number } = {},
): SwarmSnapshot {
  const fetchedAt = new Date(opts.nowMs ?? Date.now()).toISOString();
  const empty: SwarmSnapshot = {
    found: false,
    coordinatorConvId: null,
    title: "",
    headSeq: 0,
    workingCount: 0,
    waitingCount: 0,
    killedCount: 0,
    narratorState: "absent",
    overview: null,
    plan: null,
    swarmMeta: null,
    systemAttention: [],
    members: [],
    posts: [],
    fetchedAt,
  };
  if (!conversationId.trim()) return empty;

  const brainRoots = resolveBrainRoots(opts.brainRoots);
  const located = findSwarmDirForConversation(conversationId.trim(), brainRoots);
  if (!located) return empty;

  const { brainRoot, coordinatorConvId, swarmDir } = located;
  const membersPath = path.join(swarmDir, "members.json");
  const boardPath = path.join(swarmDir, "board.jsonl");
  const swarmMetaPath = path.join(swarmDir, "swarm.json");
  const planPath = path.join(swarmDir, "plan.json");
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
      if (!plan && !swarmMeta) return empty;
    }
  } else if (!plan && !swarmMeta) {
    return empty;
  }

  const title = membersTitle ?? swarmMeta?.title ?? plan?.goalTitle ?? "Swarm 蜂群";

  const { posts, headSeq } = readBoardPosts(boardPath);
  const members: SwarmMemberInfo[] = [];
  const systemAttention: SwarmAttentionItem[] = [];
  let narratorConvId: string | null = null;
  let narratorState: SwarmSnapshot["narratorState"] = "absent";

  for (const [name, m] of Object.entries(rawMembers)) {
    const convId = asStr(m.conversation_id) ?? "";
    const role = resolveMemberRole(name, asStr(m.role));
    const killed = isMemberKilled(m);
    const wakeMode = asStr(m.wake_mode);
    const phase = asStr(m.phase) ?? asStr(m.desired_state);
    const waitSince = m.wait_since !== undefined && m.wait_since !== null ? Math.max(0, asInt(m.wait_since, 0)) : null;
    const workspaceMode = asStr(m.workspace_mode);
    const lastReadSeq = Math.max(0, asInt(m.last_read_seq, 0));
    const unreadCount = Math.max(0, headSeq - lastReadSeq);
    const transcript = inspectMemberTranscript(brainRoot, convId, killed, wakeMode, phase, nowMs);
    const model = resolveMemberModel(m, transcript.transcriptModel);
    const assignedTask = plan?.tasks[name] ?? null;

    const member: SwarmMemberInfo = {
      name,
      conversationId: convId,
      model,
      role,
      status: transcript.status,
      wakeMode,
      unreadCount,
      lastReadSeq,
      stepCount: transcript.stepCount,
      activity: transcript.activity,
      lastError: transcript.lastError,
      killed,
      updatedAtMs: transcript.updatedAtMs,
      task: assignedTask,
      phase,
      waitSince,
      workspaceMode,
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

  // Sort members: coordinator -> stuck/error/quota -> working -> worker -> aux (monitor/narrator) -> killed
  const roleWeight = (m: SwarmMemberInfo): number => {
    if (m.role === "coordinator") return 0;
    if (m.killed) return 5;
    if (m.status === "error" || m.status === "quota" || m.status === "stuck") return 1;
    if (m.status === "working") return 2;
    if (m.role === "worker") return 3;
    return 4;
  };
  members.sort((a, b) => roleWeight(a) - roleWeight(b) || a.name.localeCompare(b.name));

  // Read narrator view.json (first in swarmDir, fallback to narrator's swarm_view dir),
  // then fall back to synthesizing a full backward-compatible overview from new Antigravity `plan.json`!
  let overview = parseSanitizedViewJson(path.join(swarmDir, "view.json"), headSeq);
  if (!overview && narratorConvId) {
    const narDir = resolveSafeConvDir(brainRoot, narratorConvId);
    if (narDir) {
      overview = parseSanitizedViewJson(path.join(narDir, "swarm_view", "view.json"), headSeq);
    }
  }
  if (!overview && plan) {
    overview = synthesizeOverviewFromPlan(plan, title, members, posts, headSeq);
  }

  const taskWorkers = members.filter((m) => m.role === "worker" || m.role === "coordinator");
  const workingCount = taskWorkers.filter((m) => m.status === "working" || m.status === "stuck").length;
  const waitingCount = taskWorkers.filter((m) => m.status === "waiting").length;
  const killedCount = taskWorkers.filter((m) => m.killed).length;

  return {
    found: true,
    coordinatorConvId,
    title,
    headSeq,
    workingCount,
    waitingCount,
    killedCount,
    narratorState,
    overview,
    plan,
    swarmMeta,
    systemAttention,
    members,
    posts,
    fetchedAt,
  };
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

/**
 * Lightweight, fast cached Swarm status summary for a conversation (used to hydrate `ThreadSummary.swarmSummary`
 * on `/api/bootstrap`, `/api/threads/:id`, and `shell.snapshot` without scanning unrelated directories).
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
    if (cached && cached.summary === null && nowMs - cached.checkedAtMs < SWARM_SUMMARY_CACHE_TTL_MS) {
      return null;
    }
  }

  const brainRoots = resolveBrainRoots(opts.brainRoots);
  if (brainRoots.length === 0) return null;

  let swarmDir: string | null = null;
  let matchedBrainRoot: string | null = null;
  for (const root of brainRoots) {
    const convDir = resolveSafeConvDir(root, cleanId);
    if (!convDir) continue;
    const candidate = path.join(convDir, ".system_generated", "swarm");
    if (fs.existsSync(path.join(candidate, "members.json"))) {
      swarmDir = candidate;
      matchedBrainRoot = root;
      break;
    }
  }

  if (!swarmDir || !matchedBrainRoot) {
    if (useCache) {
      setSwarmSummaryCache(cleanId, { checkedAtMs: nowMs, mtimeMs: 0, summary: null });
    }
    return null;
  }

  const membersPath = path.join(swarmDir, "members.json");
  const planPath = path.join(swarmDir, "plan.json");
  const boardPath = path.join(swarmDir, "board.jsonl");
  const latestMtime = Math.max(safeMtimeMs(membersPath), safeMtimeMs(planPath), safeMtimeMs(boardPath));

  if (useCache) {
    const cached = threadSwarmSummaryCache.get(cleanId);
    if (cached && cached.mtimeMs === latestMtime && nowMs - cached.checkedAtMs < SWARM_SUMMARY_CACHE_TTL_MS) {
      return cached.summary;
    }
  }

  let parsedMembers: Record<string, unknown>;
  try {
    parsedMembers = JSON.parse(fs.readFileSync(membersPath, "utf8")) as Record<string, unknown>;
  } catch {
    return null;
  }
  const mObj = asObj(parsedMembers.members);
  if (!mObj) return null;

  let title = asStr(parsedMembers.title);
  if (!title) {
    const plan = parsePlanJson(planPath);
    title = plan?.goalTitle ?? asStr(parseSwarmMetaJson(path.join(swarmDir, "swarm.json"))?.title) ?? "Swarm 蜂群";
  }

  let workingCount = 0;
  let waitingCount = 0;
  let errorCount = 0;
  let totalCount = 0;
  let anyActiveWorker = false;

  for (const [name, raw] of Object.entries(mObj)) {
    const m = asObj(raw);
    if (!m) continue;
    const killed = isMemberKilled(m);
    if (killed) continue;
    const role = resolveMemberRole(name, asStr(m.role));
    const wakeMode = asStr(m.wake_mode);
    const phase = asStr(m.phase) ?? asStr(m.desired_state);
    const convId = asStr(m.conversation_id) ?? "";
    const transcript = inspectMemberTranscript(matchedBrainRoot, convId, false, wakeMode, phase, nowMs);

    const isAux = role === "monitor" || role === "narrator";
    if (!isAux) {
      totalCount += 1;
      if (transcript.status === "working") {
        workingCount += 1;
        anyActiveWorker = true;
      } else if (transcript.status === "error" || transcript.status === "quota" || transcript.status === "stuck") {
        errorCount += 1;
      } else if (transcript.status === "waiting") {
        waitingCount += 1;
      }
    }
  }

  const summary: ThreadSwarmSummary = {
    title,
    active: anyActiveWorker,
    workingCount,
    waitingCount,
    errorCount,
    totalCount,
    updatedAtMs: latestMtime > 0 ? Math.trunc(latestMtime) : null,
  };

  if (useCache) {
    setSwarmSummaryCache(cleanId, { checkedAtMs: nowMs, mtimeMs: latestMtime, summary });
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
            updatedAtMs,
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
