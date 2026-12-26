import fs from "node:fs";
import os from "node:os";
import path from "node:path";

/**
 * Antigravity Hub Milestone 6.1 — Zero-Sidecar Native Swarm Board Reader.
 *
 * Directly reads the open read-only file contract documented by Antigravity's
 * builtin `swarm_board` plugin (`<appData>/brain/<coordinatorConv>/.system_generated/swarm/`):
 * - `members.json` (roster, roles, wake_mode, last_read_seq, killed)
 * - `board.jsonl` (append-only feed `{seq, agent, text, time}` with `@mention` extraction)
 * - `view.json` (narrator overview capped at 64 KB with strict enum sanitization)
 * - `<memberConv>/.system_generated/logs/transcript.jsonl` (real-time working/waiting/stuck/error/quota status)
 *
 * Security: Every resolved conversation/file path is strictly verified via `realpath`
 * to remain inside `<appData>/brain/`.
 */

const MAX_VIEW_JSON_BYTES = 64 * 1024;
const MAX_BOARD_LINES = 300;
const MAX_TRANSCRIPT_TAIL_BYTES = 64 * 1024;
const STUCK_THRESHOLD_MS = 10 * 60 * 1000;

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
}

export interface SwarmBoardPost {
  readonly seq: number;
  readonly agent: string;
  readonly text: string;
  readonly time: string | null;
  readonly mentions: readonly string[];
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

function inspectMemberTranscript(
  brainRoot: string,
  convId: string,
  killed: boolean,
  wakeMode: string | null,
  nowMs: number,
): {
  readonly status: SwarmMemberStatus;
  readonly stepCount: number;
  readonly activity: string | null;
  readonly lastError: string | null;
  readonly updatedAtMs: number | null;
} {
  if (killed) {
    return { status: "killed", stepCount: 0, activity: null, lastError: null, updatedAtMs: null };
  }
  const convDir = resolveSafeConvDir(brainRoot, convId);
  if (!convDir) {
    return {
      status: wakeMode ? "waiting" : "working",
      stepCount: 0,
      activity: null,
      lastError: null,
      updatedAtMs: null,
    };
  }
  const transcriptPath = path.join(convDir, ".system_generated", "logs", "transcript.jsonl");
  let mtimeMs: number | null = null;
  try {
    mtimeMs = fs.statSync(transcriptPath).mtimeMs;
  } catch {
    return {
      status: wakeMode ? "waiting" : "waiting",
      stepCount: 0,
      activity: null,
      lastError: null,
      updatedAtMs: null,
    };
  }
  const tail = readTailText(transcriptPath, MAX_TRANSCRIPT_TAIL_BYTES);
  const lines = tail.split("\n").filter((l) => l.trim().length > 0);
  let lastRecord: Record<string, unknown> | null = null;
  for (let i = lines.length - 1; i >= 0; i--) {
    try {
      lastRecord = JSON.parse(lines[i]!) as Record<string, unknown>;
      break;
    } catch {
      continue;
    }
  }

  let status: SwarmMemberStatus = "waiting";
  let activity: string | null = null;
  let lastError: string | null = null;

  if (lastRecord) {
    const type = (asStr(lastRecord.type) ?? asStr(lastRecord.kind) ?? "").toUpperCase();
    const errText = asStr(lastRecord.error) ?? asStr(lastRecord.errorMessage);
    const toolName = asStr(lastRecord.tool) ?? asStr(lastRecord.toolName);
    const toolStatus = (asStr(lastRecord.status) ?? "").toUpperCase();
    const summary = asStr(lastRecord.summary) ?? asStr(lastRecord.text) ?? asStr(lastRecord.message);

    if (type.includes("ERROR") || errText) {
      const combined = `${errText ?? ""} ${summary ?? ""}`;
      if (/RESOURCE_EXHAUSTED|429|quota/i.test(combined)) {
        status = "quota";
      } else {
        status = "error";
      }
      lastError = (errText ?? summary ?? "步骤执行失败").slice(0, 160);
    } else if (toolName === "swarm_wait" && (toolStatus === "DONE" || toolStatus === "COMPLETED")) {
      status = "waiting";
    } else if (toolStatus === "RUNNING" || toolStatus === "PENDING") {
      status = "working";
      activity = toolName ? `运行 ${toolName}` : summary?.slice(0, 80) ?? "正在执行";
    } else if (type.includes("TOOL") || type.includes("PLANNER")) {
      const hasReplyOnly = !toolName && Boolean(summary);
      if (hasReplyOnly) {
        status = "waiting";
      } else {
        status = "working";
        activity = toolName ? `调用 ${toolName}` : "思考中…";
      }
    } else {
      status = "waiting";
    }
  }

  if (status === "working" && mtimeMs !== null && nowMs - mtimeMs > STUCK_THRESHOLD_MS) {
    status = "stuck";
    activity = "超过 10 分钟无进展";
  }

  return {
    status,
    stepCount: lines.length,
    activity,
    lastError,
    updatedAtMs: mtimeMs,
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
          text: body.slice(0, 2000),
          time: asStr(obj.time),
          mentions: extractBoardMentions(body),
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

function findSwarmDirForConversation(
  conversationId: string,
  brainRoots: readonly string[],
): { readonly brainRoot: string; readonly coordinatorConvId: string; readonly swarmDir: string } | null {
  // 1. Direct coordinator match
  for (const root of brainRoots) {
    const convDir = resolveSafeConvDir(root, conversationId);
    if (!convDir) continue;
    const swarmDir = path.join(convDir, ".system_generated", "swarm");
    if (fs.existsSync(path.join(swarmDir, "members.json"))) {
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
  const nowMs = opts.nowMs ?? Date.now();

  let title = "Swarm 蜂群";
  let rawMembers: Record<string, Record<string, unknown>> = {};
  try {
    const parsed = JSON.parse(fs.readFileSync(membersPath, "utf8")) as Record<string, unknown>;
    title = asStr(parsed.title) ?? title;
    const mObj = asObj(parsed.members);
    if (mObj) {
      for (const [k, v] of Object.entries(mObj)) {
        const vo = asObj(v);
        if (vo) rawMembers[k] = vo;
      }
    }
  } catch {
    return empty;
  }

  const { posts, headSeq } = readBoardPosts(boardPath);
  const members: SwarmMemberInfo[] = [];
  const systemAttention: SwarmAttentionItem[] = [];
  let narratorConvId: string | null = null;
  let narratorState: SwarmSnapshot["narratorState"] = "absent";

  for (const [name, m] of Object.entries(rawMembers)) {
    const convId = asStr(m.conversation_id) ?? "";
    const role =
      asStr(m.role) ??
      (/^narrator(-\d+)?$/i.test(name)
        ? "narrator"
        : /^monitor(-\d+)?$/i.test(name)
          ? "monitor"
          : name === "coordinator"
            ? "coordinator"
            : "worker");
    const killed = m.killed === true;
    const wakeMode = asStr(m.wake_mode);
    const lastReadSeq = Math.max(0, asInt(m.last_read_seq, 0));
    const unreadCount = Math.max(0, headSeq - lastReadSeq);
    const transcript = inspectMemberTranscript(brainRoot, convId, killed, wakeMode, nowMs);

    const member: SwarmMemberInfo = {
      name,
      conversationId: convId,
      model: asStr(m.model),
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

  // Sort members: coordinator -> working/stuck/error -> waiting -> role workers -> killed
  const roleWeight = (m: SwarmMemberInfo): number => {
    if (m.role === "coordinator") return 0;
    if (m.killed) return 5;
    if (m.status === "error" || m.status === "quota" || m.status === "stuck") return 1;
    if (m.status === "working") return 2;
    if (m.role === "worker") return 3;
    return 4;
  };
  members.sort((a, b) => roleWeight(a) - roleWeight(b) || a.name.localeCompare(b.name));

  // Read narrator view.json (first in swarmDir, fallback to narrator's swarm_view dir)
  let overview = parseSanitizedViewJson(path.join(swarmDir, "view.json"), headSeq);
  if (!overview && narratorConvId) {
    const narDir = resolveSafeConvDir(brainRoot, narratorConvId);
    if (narDir) {
      overview = parseSanitizedViewJson(path.join(narDir, "swarm_view", "view.json"), headSeq);
    }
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
    systemAttention,
    members,
    posts,
    fetchedAt,
  };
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
        const membersFile = path.join(root, entry.name, ".system_generated", "swarm", "members.json");
        if (!fs.existsSync(membersFile)) continue;
        try {
          const st = fs.statSync(membersFile);
          const snap = readSwarmSnapshotForConversation(entry.name, { brainRoots: [root] });
          if (!snap.found) continue;
          out.push({
            coordinatorConvId: entry.name,
            title: snap.title,
            headSeq: snap.headSeq,
            memberCount: snap.members.length,
            workingCount: snap.workingCount,
            updatedAtMs: st.mtimeMs,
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
