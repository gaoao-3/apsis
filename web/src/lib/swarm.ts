import type {
  SwarmBoardControl,
  SwarmBoardPost,
  SwarmChannelInfo,
  SwarmMemberInfo,
  SwarmMemberStatus,
  SwarmScreenshotItem,
  SwarmSnapshot,
  SwarmWorkstreamItem,
  ThreadSwarmSummary,
  ToolCallRecord,
} from "../types/api";

export type SwarmModalTab = "overview" | "members" | "board" | "timeline";

export interface SwarmBoardOpenIntent {
  tab?: SwarmModalTab;
  channel?: string | null;
  seq?: number | null;
  member?: string | null;
  rawUri?: string;
}

export interface SwarmUnifiedCounts {
  totalWorkers: number;
  workingCount: number;
  waitingCount: number;
  stoppedCount: number;
  stuckCount: number;
  quotaCount: number;
  errorCount: number;
  killedCount: number;
  active: boolean;
  attentionCount: number;
}

export interface SwarmBadgeState extends SwarmUnifiedCounts {
  title: string;
  closed: boolean;
  needsYou: boolean;
  stallAlert: boolean;
  quotaAlert: boolean;
  headSeq: number;
  activeWorkers: string[];
  headline: string | null;
}

export type SwarmPostTag = "done" | "stall" | "quota" | "blocked";

export interface SwarmOutcomeGroup {
  key: "attention" | "active" | "queued" | "done";
  label: string;
  items: SwarmWorkstreamItem[];
}

export interface SwarmToolCallMeta {
  kind: "swarm" | "post_message" | "read_board" | "swarm_wait";
  action: string;
  title: string;
  subtitle: string;
  badge?: string | null;
  channel?: string | null;
  targetMember?: string | null;
  model?: string | null;
  workspaceMode?: string | null;
  tags: SwarmPostTag[];
  mentions: string[];
  channelMentions: string[];
  seq?: number | null;
  openBoardUri?: string | null;
  isParked: boolean;
}

export const SWARM_SIDECAR_URI_RE = /^sidecar:\/\/swarm(?:\/|$|\?|#)/i;
const SWARM_SIDECAR_MD_LINK_RE = /\[([^\]]+)\]\((sidecar:\/\/swarm[^\s)]*)\)/gi;
const SWARM_SIDECAR_BARE_URI_RE = /(^|[\s<(])(sidecar:\/\/swarm[^\s>)`"']+)/gi;
const ROLE_WORKER_NAME_RE = /^(?:narrator|monitor)(?:-\d+)?$/i;
const MENTION_RE = /(^|[^\p{L}\p{N}_-])@([\p{L}\p{N}][\p{L}\p{N}_-]{0,31})(?![\p{L}\p{N}_-])/gu;
const CHANNEL_MENTION_RE = /(^|[^\p{L}\p{N}_-])@#([a-z][a-z0-9-]{0,23})(?![\p{L}\p{N}_-])/giu;
const SEQ_REF_RE = /(^|[^\p{L}\p{N}_&#/-])#([1-9]\d{0,8})(?![\p{L}\p{N}_-])/gu;
const SCREENSHOT_LINE_RE = /^\s*(?:[-*]\s*)?screenshot:\s*`?(\/[^\s`|]+\.(?:png|jpe?g|webp))`?\s*(?:\|\s*(.+?))?\s*$/gim;
const SWARM_TOOL_NAMES = new Set(["swarm", "post_message", "read_board", "swarm_wait"]);

export function isSwarmSidecarUri(href: string): boolean {
  return SWARM_SIDECAR_URI_RE.test(href.trim());
}

export function extractSwarmSidecarLinks(markdown: string): Array<{ label: string; uri: string }> {
  if (!markdown) return [];
  const out: Array<{ label: string; uri: string }> = [];
  const seen = new Set<string>();

  let m: RegExpExecArray | null;
  SWARM_SIDECAR_MD_LINK_RE.lastIndex = 0;
  while ((m = SWARM_SIDECAR_MD_LINK_RE.exec(markdown)) !== null) {
    const uri = (m[2] ?? "").trim();
    if (!uri || seen.has(uri)) continue;
    seen.add(uri);
    out.push({ label: (m[1] ?? "").trim() || "打开蜂群看板", uri });
  }

  // Strip fenced/inline code and markdown links before scanning bare sidecar://swarm/... URIs
  const withoutCodeAndMdLinks = markdown
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/`[^`\n]+`/g, " ")
    .replace(SWARM_SIDECAR_MD_LINK_RE, " ");
  SWARM_SIDECAR_BARE_URI_RE.lastIndex = 0;
  while ((m = SWARM_SIDECAR_BARE_URI_RE.exec(withoutCodeAndMdLinks)) !== null) {
    const uri = (m[2] ?? "").trim().replace(/[),.;!?]+$/, "");
    if (!uri || seen.has(uri)) continue;
    seen.add(uri);
    out.push({ label: "打开蜂群看板", uri });
  }

  return out;
}

/**
 * Turns bare `sidecar://swarm/...` URLs (outside code blocks & existing markdown links)
 * into clickable markdown links before rendering with `marked`.
 */
export function linkifyBareSwarmSidecarUris(markdown: string): string {
  if (!markdown || !/sidecar:\/\/swarm/i.test(markdown)) return markdown;
  return transformOutsideCode(markdown, (chunk) => {
    const shieldedLinks: string[] = [];
    const shielded = chunk.replace(/\[[^\]]+\]\([^)]+\)/g, (lnk) => {
      const idx = shieldedLinks.length;
      shieldedLinks.push(lnk);
      return `\u0000MDLINK${idx}\u0000`;
    });

    const linked = shielded.replace(
      /(^|[\s(])(?:<)?(sidecar:\/\/swarm[^\s>)`"']+)(?:>)?/gi,
      (_, prefix: string, rawUri: string) => {
        const trailingMatch = /([),.;!?]+)$/.exec(rawUri);
        const trailing = trailingMatch ? trailingMatch[1] : "";
        const uri = trailing ? rawUri.slice(0, -trailing.length) : rawUri;
        return `${prefix}[打开蜂群看板](${uri})${trailing}`;
      },
    );

    return linked.replace(
      /\u0000MDLINK(\d+)\u0000/g,
      (_, idxStr: string) => shieldedLinks[Number(idxStr)] ?? "",
    );
  });
}

export function normalizeSwarmModalTab(raw: string | null | undefined): SwarmModalTab | undefined {
  const clean = (raw ?? "").trim().toLowerCase();
  if (!clean) return undefined;
  if (clean === "overview" || clean === "plan" || clean === "summary") return "overview";
  if (clean === "members" || clean === "roster" || clean === "workers") return "members";
  if (clean === "board" || clean === "feed" || clean === "posts" || clean === "messages") return "board";
  if (clean === "timeline" || clean === "screenshots" || clean === "gallery" || clean === "reel") {
    return "timeline";
  }
  return undefined;
}

export function parseSwarmSidecarUri(uri: string | null | undefined): SwarmBoardOpenIntent | null {
  if (!uri) return null;
  const trimmed = uri.trim();
  if (!isSwarmSidecarUri(trimmed)) return null;

  const intent: SwarmBoardOpenIntent = { rawUri: trimmed };
  try {
    const normalized = trimmed.replace(/^sidecar:\/\//i, "https://");
    const url = new URL(normalized);
    const tabParam = (url.searchParams.get("tab") || url.searchParams.get("view") || "").trim().toLowerCase();
    const pathSegs = url.pathname
      .split("/")
      .map((s) => s.trim().toLowerCase())
      .filter(Boolean);

    const explicitTab =
      normalizeSwarmModalTab(tabParam) ?? pathSegs.map((s) => normalizeSwarmModalTab(s)).find(Boolean);
    if (explicitTab) intent.tab = explicitTab;

    const ch = (url.searchParams.get("channel") || "").trim().replace(/^#/, "").toLowerCase();
    if (ch) {
      intent.channel = ch;
      if (!intent.tab) intent.tab = "board";
    }

    const seqRaw = (url.searchParams.get("seq") || url.hash.replace(/^#(?:seq[-_]?)?/i, "")).trim();
    if (/^\d+$/.test(seqRaw)) {
      const n = Number.parseInt(seqRaw, 10);
      if (Number.isFinite(n) && n > 0) {
        intent.seq = n;
        if (!intent.tab) intent.tab = "board";
      }
    }

    const member = (url.searchParams.get("member") || url.searchParams.get("worker") || "").trim().replace(/^@/, "");
    if (member) {
      intent.member = member;
    }
  } catch {
    // Fallback to raw intent opening default Overview tab
  }
  return intent;
}

export function isSwarmRoleWorker(member: Pick<SwarmMemberInfo, "name" | "role" | "isRoleWorker">): boolean {
  if (member.isRoleWorker === true) return true;
  const role = member.role?.trim().toLowerCase();
  if (role === "monitor" || role === "narrator") return true;
  return ROLE_WORKER_NAME_RE.test(member.name.trim());
}

export function isSwarmTaskWorker(member: Pick<SwarmMemberInfo, "name" | "role" | "killed" | "isRoleWorker">): boolean {
  if (member.killed) return false;
  if (member.role?.trim().toLowerCase() === "coordinator") return false;
  return !isSwarmRoleWorker(member);
}

export function formatSwarmMemberStatusLabel(status: SwarmMemberStatus | string): string {
  switch (status.toLowerCase()) {
    case "working":
      return "执行中";
    case "waiting":
      return "待命";
    case "stopped":
      return "已暂停";
    case "killed":
      return "已结束";
    case "stuck":
      return "疑似卡住";
    case "error":
      return "报错";
    case "quota":
      return "额度受限";
    default:
      return status;
  }
}

export function formatSwarmRoleLabel(role: string): string {
  switch (role.trim().toLowerCase()) {
    case "coordinator":
      return "协调者";
    case "worker":
      return "成员";
    case "monitor":
      return "监控器";
    case "narrator":
      return "记录员";
    default:
      return role;
  }
}

export function formatWorkstreamStateLabel(state: SwarmWorkstreamItem["state"] | string): string {
  switch (state.toLowerCase()) {
    case "queued":
      return "排队";
    case "active":
      return "进行中";
    case "blocked":
      return "受阻";
    case "review":
      return "待审";
    case "done":
      return "完成";
    case "failed":
      return "失败";
    case "stopped":
      return "已暂停";
    default:
      return state;
  }
}

export function computeSwarmCounts(snapshot: SwarmSnapshot): SwarmUnifiedCounts {
  const taskWorkers = snapshot.members.filter((m) => isSwarmTaskWorker(m));
  const allNonRole = snapshot.members.filter(
    (m) => m.role.trim().toLowerCase() !== "coordinator" && !isSwarmRoleWorker(m),
  );

  const computedWorking = taskWorkers.filter((m) => m.status === "working").length;
  const computedWaiting = taskWorkers.filter((m) => m.status === "waiting").length;
  const computedStopped = taskWorkers.filter((m) => m.status === "stopped").length;
  const computedStuck = taskWorkers.filter((m) => m.status === "stuck").length;
  const computedQuota = taskWorkers.filter((m) => m.status === "quota").length;
  const computedError = taskWorkers.filter((m) => m.status === "error" || m.status === "quota").length;
  const computedKilled = allNonRole.filter((m) => m.killed || m.status === "killed").length;

  // Prefer Contract v2 authoritative counts when present, falling back to task-worker counts
  const hasV2Counts =
    typeof snapshot.totalWorkers === "number" ||
    typeof snapshot.stoppedCount === "number" ||
    typeof snapshot.stuckCount === "number" ||
    typeof snapshot.errorCount === "number";

  const totalWorkers = hasV2Counts
    ? (snapshot.totalWorkers ?? taskWorkers.length)
    : taskWorkers.length;
  const workingCount = hasV2Counts ? snapshot.workingCount : computedWorking;
  const waitingCount = hasV2Counts ? snapshot.waitingCount : computedWaiting;
  const stoppedCount = snapshot.stoppedCount ?? computedStopped;
  const stuckCount = snapshot.stuckCount ?? computedStuck;
  const quotaCount = snapshot.quotaCount ?? computedQuota;
  const errorCount = snapshot.errorCount ?? computedError;
  const killedCount = hasV2Counts ? snapshot.killedCount : computedKilled;
  const attentionCount =
    snapshot.systemAttention.length +
    (snapshot.overview?.attention.length ?? 0) +
    (snapshot.stall ? 1 : 0);

  return {
    totalWorkers,
    workingCount,
    waitingCount,
    stoppedCount,
    stuckCount,
    quotaCount,
    errorCount,
    killedCount,
    active: workingCount > 0,
    attentionCount,
  };
}

export function getSummaryTotalWorkers(summary: Pick<ThreadSwarmSummary, "totalWorkers" | "totalCount">): number {
  if (typeof summary.totalWorkers === "number" && Number.isFinite(summary.totalWorkers)) {
    return summary.totalWorkers;
  }
  return summary.totalCount ?? 0;
}

export function deriveSwarmSummaryBadge(
  snapshot: SwarmSnapshot | null | undefined,
  summary: ThreadSwarmSummary | null | undefined,
): SwarmBadgeState | null {
  if (snapshot?.found) {
    const counts = computeSwarmCounts(snapshot);
    const activeWorkers = snapshot.members
      .filter((m) => isSwarmTaskWorker(m) && m.status === "working")
      .map((m) => m.name);
    return {
      ...counts,
      title: snapshot.title || summary?.title || "Swarm 蜂群",
      closed: Boolean(snapshot.closed),
      needsYou: Boolean(snapshot.needsYou),
      stallAlert: Boolean(snapshot.stall) || counts.stuckCount > 0,
      quotaAlert: counts.quotaCount > 0,
      headSeq: snapshot.headSeq,
      activeWorkers,
      headline: snapshot.overview?.headline || snapshot.plan?.goalTitle || summary?.headline || null,
    };
  }
  if (summary) {
    const totalWorkers = getSummaryTotalWorkers(summary);
    const workingCount = summary.workingCount ?? 0;
    const errorCount = summary.errorCount ?? 0;
    const stuckCount = summary.stuckCount ?? 0;
    const quotaCount = summary.quotaCount ?? 0;
    const stoppedCount = summary.stoppedCount ?? 0;
    const attentionCount =
      summary.attentionCount ??
      errorCount + stuckCount + (summary.stallAlert ? 1 : 0) + (summary.needsYou ? 1 : 0);
    return {
      title: summary.title || "Swarm 蜂群",
      totalWorkers,
      workingCount,
      waitingCount: summary.waitingCount ?? 0,
      stoppedCount,
      stuckCount,
      quotaCount,
      errorCount,
      killedCount: 0,
      active: Boolean(summary.active) || workingCount > 0,
      attentionCount,
      closed: Boolean(summary.closed),
      needsYou: Boolean(summary.needsYou),
      stallAlert: Boolean(summary.stallAlert) || stuckCount > 0,
      quotaAlert: Boolean(summary.quotaAlert) || quotaCount > 0,
      headSeq: summary.headSeq ?? 0,
      activeWorkers: summary.activeWorkers ?? [],
      headline: summary.headline ?? null,
    };
  }
  return null;
}

export function normalizePostChannel(channel?: string | null): string {
  const clean = (channel ?? "").trim().replace(/^#/, "").toLowerCase();
  return clean || "main";
}

export function extractPostTags(post: Pick<SwarmBoardPost, "text" | "tags">): SwarmPostTag[] {
  const set = new Set<SwarmPostTag>();
  for (const raw of post.tags ?? []) {
    const t = raw.trim().toLowerCase();
    if (t === "done" || t === "stall" || t === "quota" || t === "blocked") {
      set.add(t);
    }
  }
  const text = post.text || "";
  if (/\[done\]/i.test(text)) set.add("done");
  if (/\[stall\]/i.test(text)) set.add("stall");
  if (/\[quota\]/i.test(text)) set.add("quota");
  if (/\[blocked\]/i.test(text)) set.add("blocked");
  return Array.from(set);
}

export function extractPostMentions(post: Pick<SwarmBoardPost, "text" | "mentions">): string[] {
  const set = new Set<string>();
  for (const m of post.mentions ?? []) {
    const clean = m.trim().replace(/^@/, "").toLowerCase();
    if (clean) set.add(clean);
  }
  MENTION_RE.lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = MENTION_RE.exec(post.text || "")) !== null) {
    if (match[2]) set.add(match[2].toLowerCase());
  }
  return Array.from(set);
}

export function extractPostChannelMentions(post: Pick<SwarmBoardPost, "text" | "channelMentions">): string[] {
  const set = new Set<string>();
  for (const ch of post.channelMentions ?? []) {
    const clean = ch.trim().replace(/^@#?/, "").toLowerCase();
    if (clean) set.add(clean);
  }
  CHANNEL_MENTION_RE.lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = CHANNEL_MENTION_RE.exec(post.text || "")) !== null) {
    if (match[2]) set.add(match[2].toLowerCase());
  }
  return Array.from(set);
}

export function extractPostSeqRefs(post: Pick<SwarmBoardPost, "text" | "seqRefs">): number[] {
  const set = new Set<number>();
  for (const n of post.seqRefs ?? []) {
    if (typeof n === "number" && Number.isInteger(n) && n > 0) set.add(n);
  }
  SEQ_REF_RE.lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = SEQ_REF_RE.exec(post.text || "")) !== null) {
    const n = Number.parseInt(match[2], 10);
    if (Number.isFinite(n) && n > 0) set.add(n);
  }
  return Array.from(set).sort((a, b) => a - b);
}

export function stripInlineScreenshotLines(text: string): string {
  if (!text) return "";
  SCREENSHOT_LINE_RE.lastIndex = 0;
  return text.replace(SCREENSHOT_LINE_RE, "").replace(/\n{3,}/g, "\n\n").trim();
}

/**
 * Splits markdown into code vs non-code segments (fenced ``` blocks & inline `code`)
 * so Swarm pill transformations never mutate code examples.
 */
function transformOutsideCode(text: string, fn: (segment: string) => string): string {
  const codeRe = /(```[\s\S]*?```|`[^`\n]+`)/g;
  const parts: string[] = [];
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = codeRe.exec(text)) !== null) {
    if (m.index > last) {
      parts.push(fn(text.slice(last, m.index)));
    }
    parts.push(m[0]);
    last = m.index + m[0].length;
  }
  if (last < text.length) {
    parts.push(fn(text.slice(last)));
  }
  return parts.join("");
}

/**
 * Enhances a Swarm board post markdown body with interactive links for:
 * - `@#channel` -> `[#@channel](apsis-swarm://channel/<ch>)`
 * - `@member` -> `[@member](apsis-swarm://mention/<member>)`
 * - `#seq` -> `[#seq](apsis-swarm://seq/<seq>)`
 * while leaving fenced and inline code blocks untouched.
 */
export function preprocessSwarmPostMarkdown(
  rawText: string,
  opts?: { stripScreenshots?: boolean },
): string {
  const base = opts?.stripScreenshots ? stripInlineScreenshotLines(rawText) : rawText;
  if (!base) return "";

  return transformOutsideCode(base, (chunk) => {
    // Protect existing markdown links `[label](url)` from inner replacement
    const linkTokens: string[] = [];
    const shielded = chunk.replace(/\[[^\]]+\]\([^)]+\)/g, (lnk) => {
      const idx = linkTokens.length;
      linkTokens.push(lnk);
      return `\u0000LNK${idx}\u0000`;
    });

    let out = shielded;
    // 1. @#channel before @mention
    out = out.replace(
      CHANNEL_MENTION_RE,
      (_, prefix: string, ch: string) => `${prefix}[@#${ch}](apsis-swarm://channel/${encodeURIComponent(ch.toLowerCase())})`,
    );
    // 2. @mention
    out = out.replace(
      MENTION_RE,
      (_, prefix: string, name: string) => `${prefix}[@${name}](apsis-swarm://mention/${encodeURIComponent(name.toLowerCase())})`,
    );
    // 3. #seq citation
    out = out.replace(
      SEQ_REF_RE,
      (_, prefix: string, num: string) => `${prefix}[#${num}](apsis-swarm://seq/${num})`,
    );

    return out.replace(/\u0000LNK(\d+)\u0000/g, (_, idxStr: string) => linkTokens[Number(idxStr)] ?? "");
  });
}

export function formatSwarmControlMessage(control: SwarmBoardControl, agent: string): string {
  const ch = `#${normalizePostChannel(control.channel)}`;
  const members = (control.members ?? []).map((m) => `@${m}`).join("、");
  switch (control.op.toLowerCase()) {
    case "create":
      return `${agent} 创建了频道 ${ch}${control.topic ? `：${control.topic}` : ""}`;
    case "archive":
      return `${agent} 归档了频道 ${ch}`;
    case "subscribe":
      return `${agent} 将 ${members || "成员"} 加入频道 ${ch}`;
    case "unsubscribe":
      return `${agent} 将 ${members || "成员"} 移出频道 ${ch}`;
    default:
      return `${agent} 更新了频道 ${ch} (${control.op})`;
  }
}

export function deriveChannelsFromSnapshot(snapshot: SwarmSnapshot): SwarmChannelInfo[] {
  if (Array.isArray(snapshot.channels) && snapshot.channels.length > 0) {
    const hasMain = snapshot.channels.some((c) => normalizePostChannel(c.name) === "main");
    if (hasMain) return snapshot.channels;
    const mainPosts = snapshot.posts.filter((p) => !p.control && normalizePostChannel(p.channel) === "main");
    return [
      {
        name: "main",
        topic: null,
        createdBy: null,
        archived: false,
        postCount: mainPosts.length,
        headSeq: mainPosts.reduce((max, p) => Math.max(max, p.seq), 0),
        subscriberCount: snapshot.members.filter((m) => !m.killed).length,
        updatedAt: null,
      },
      ...snapshot.channels,
    ];
  }

  const map = new Map<string, SwarmChannelInfo>();
  const ensure = (name?: string | null) => {
    const norm = normalizePostChannel(name);
    let entry = map.get(norm);
    if (!entry) {
      entry = {
        name: norm,
        topic: null,
        createdBy: null,
        archived: false,
        postCount: 0,
        headSeq: 0,
        subscriberCount: 0,
        updatedAt: null,
      };
      map.set(norm, entry);
    }
    return entry;
  };

  ensure("main");
  for (const post of snapshot.posts) {
    if (post.control) {
      const target = ensure(post.control.channel);
      if (post.control.op === "create") {
        target.topic = post.control.topic ?? target.topic;
        target.createdBy = post.agent;
      } else if (post.control.op === "archive") {
        target.archived = true;
      }
      continue;
    }
    const target = ensure(post.channel);
    target.postCount += 1;
    if (post.seq > target.headSeq) {
      target.headSeq = post.seq;
      target.updatedAt = post.time;
    }
  }

  return Array.from(map.values());
}

export function deriveScreenshotsFromSnapshot(snapshot: SwarmSnapshot): SwarmScreenshotItem[] {
  const out: SwarmScreenshotItem[] = [];
  const seen = new Set<string>();
  const add = (item: SwarmScreenshotItem) => {
    const key = item.id || item.assetUrl;
    if (!key || !item.assetUrl || seen.has(key)) return;
    seen.add(key);
    out.push(item);
  };
  for (const sc of snapshot.screenshots ?? []) add(sc);
  for (const p of snapshot.posts ?? []) {
    for (const sc of p.screenshots ?? []) add(sc);
  }
  return out.sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0));
}

export function groupPlanWorkstreamsByOutcome(
  workstreams: readonly SwarmWorkstreamItem[],
): SwarmOutcomeGroup[] {
  const buckets: Record<SwarmOutcomeGroup["key"], SwarmWorkstreamItem[]> = {
    attention: [],
    active: [],
    queued: [],
    done: [],
  };

  for (const ws of workstreams) {
    if (ws.state === "failed" || ws.state === "blocked") {
      buckets.attention.push(ws);
    } else if (ws.state === "active" || ws.state === "review") {
      buckets.active.push(ws);
    } else if (ws.state === "done") {
      buckets.done.push(ws);
    } else {
      buckets.queued.push(ws);
    }
  }

  const ordered: SwarmOutcomeGroup[] = [
    { key: "attention", label: "受阻 / 需处理", items: buckets.attention },
    { key: "active", label: "并行推进中", items: buckets.active },
    { key: "queued", label: "待开始 / 排队", items: buckets.queued },
    { key: "done", label: "已完成", items: buckets.done },
  ];
  return ordered.filter((g) => g.items.length > 0);
}

export function extractStandalonePlanTasks(
  snapshot: SwarmSnapshot,
): Array<{ worker: string; task: string }> {
  const tasks = snapshot.plan?.tasks;
  if (!tasks) return [];
  const covered = new Set<string>();
  for (const ws of snapshot.overview?.workstreams ?? []) {
    for (const owner of ws.owners) covered.add(owner.toLowerCase());
  }
  for (const th of snapshot.plan?.threads ?? []) {
    for (const owner of th.tasks) covered.add(owner.toLowerCase());
  }
  return Object.entries(tasks)
    .filter(([worker, desc]) => Boolean(worker.trim() && desc.trim()) && !covered.has(worker.toLowerCase()))
    .map(([worker, task]) => ({ worker, task }));
}

export function isSwarmToolCall(tc: Pick<ToolCallRecord, "toolName" | "taskKind">): boolean {
  if (tc.taskKind === "swarm") return true;
  return SWARM_TOOL_NAMES.has(tc.toolName.trim().toLowerCase());
}

function safeParseJsonObject(raw: string | null | undefined): Record<string, unknown> | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed.startsWith("{")) return null;
  try {
    const parsed = JSON.parse(trimmed) as unknown;
    return parsed && typeof parsed === "object" && !Array.isArray(parsed)
      ? (parsed as Record<string, unknown>)
      : null;
  } catch {
    return null;
  }
}

function readStr(obj: Record<string, unknown> | null, ...keys: string[]): string | null {
  if (!obj) return null;
  for (const k of keys) {
    const v = obj[k];
    if (typeof v === "string" && v.trim()) return v.trim();
  }
  return null;
}

export function parseSwarmToolCallMeta(tc: ToolCallRecord): SwarmToolCallMeta | null {
  if (!isSwarmToolCall(tc)) return null;
  const norm = tc.toolName.trim().toLowerCase();
  const args = safeParseJsonObject(tc.argsJson);
  const result = safeParseJsonObject(tc.resultText);
  const sidecarLinks = extractSwarmSidecarLinks(tc.resultText || "");
  const openBoardUri = sidecarLinks[0]?.uri ?? null;

  if (norm === "post_message" || tc.taskAction === "post") {
    const text = readStr(args, "text", "message", "body") || tc.argsSummary || "";
    const channel = readStr(args, "channel");
    const seqVal =
      typeof result?.seq === "number"
        ? result.seq
        : (() => {
            const m = /"seq"\s*:\s*(\d+)|#(\d+)/.exec(tc.resultText || "");
            return m ? Number.parseInt(m[1] || m[2], 10) : null;
          })();
    const tags = extractPostTags({ text, tags: [] });
    const mentions = extractPostMentions({ text, mentions: [] });
    const channelMentions = extractPostChannelMentions({ text, channelMentions: [] });
    const firstLine = text.split("\n").find((l) => l.trim())?.trim() || "";
    return {
      kind: "post_message",
      action: "post",
      title: channel ? `发布公告至 #${normalizePostChannel(channel)}` : "发布蜂群公告",
      subtitle: firstLine.slice(0, 120),
      badge: seqVal ? `#${seqVal}` : null,
      channel: channel ? normalizePostChannel(channel) : null,
      tags,
      mentions,
      channelMentions,
      seq: seqVal,
      openBoardUri,
      isParked: false,
    };
  }

  if (norm === "read_board" || tc.taskAction === "read") {
    const statusMode = args?.status === true;
    const since = typeof args?.since === "number" ? args.since : null;
    const channel = readStr(args, "channel");
    const seqs = Array.isArray(args?.seqs) ? args.seqs.filter((x) => typeof x === "number") : [];
    const msgCount = Array.isArray(result?.messages) ? result.messages.length : null;
    const headSeq = typeof result?.head === "number" ? result.head : null;

    const parts: string[] = [];
    if (statusMode) parts.push("读取花名册状态");
    if (channel) parts.push(`#${normalizePostChannel(channel)}`);
    if (since !== null) parts.push(`since #${since}`);
    if (seqs.length > 0) parts.push(`指定 #${seqs.join(", #")}`);
    if (msgCount !== null) parts.push(`返回 ${msgCount} 条`);
    if (headSeq !== null) parts.push(`head #${headSeq}`);

    return {
      kind: "read_board",
      action: "read",
      title: statusMode ? "查看蜂群花名册" : "读取蜂群公告",
      subtitle: parts.join(" · ") || tc.argsSummary || "读取最新公告",
      badge: headSeq !== null ? `#${headSeq}` : null,
      channel: channel ? normalizePostChannel(channel) : null,
      tags: [],
      mentions: [],
      channelMentions: [],
      seq: headSeq,
      openBoardUri,
      isParked: false,
    };
  }

  if (norm === "swarm_wait" || tc.taskAction === "wait") {
    const since = typeof args?.since === "number" ? args.since : null;
    const mentionsOnly = args?.mentions_only !== false;
    const parts: string[] = [];
    if (since !== null) parts.push(`since #${since}`);
    parts.push(mentionsOnly ? "仅 @提及 唤醒" : "监听全部公告");
    return {
      kind: "swarm_wait",
      action: "wait",
      title: tc.status === "running" ? "休眠等待蜂群消息" : "等待蜂群消息结束",
      subtitle: parts.join(" · "),
      badge: tc.status === "running" ? "休眠中" : null,
      tags: [],
      mentions: [],
      channelMentions: [],
      openBoardUri,
      isParked: tc.status === "running",
    };
  }

  // `swarm` management tool
  const action = (readStr(args, "action") || tc.taskAction || "status").toLowerCase();
  const name = readStr(args, "name");
  const model = readStr(args, "model");
  const workspaceMode = readStr(args, "workspace");
  const titleArg = readStr(args, "title");
  const op = readStr(args, "op");
  const channel = readStr(args, "channel");
  const count = typeof args?.n === "number" ? args.n : Array.isArray(args?.tasks) ? args.tasks.length : null;

  let title = "管理蜂群";
  let subtitle = tc.argsSummary || "";
  let badge: string | null = null;

  switch (action) {
    case "add":
      title = name
        ? count && count > 1
          ? `召集成员 @${name}-1..${count}`
          : `召集成员 @${name}`
        : "召集蜂群成员";
      subtitle = [workspaceMode ? `工作区 ${workspaceMode}` : null, model || null, readStr(args, "brief")?.slice(0, 80) || null]
        .filter(Boolean)
        .join(" · ");
      badge = workspaceMode || null;
      break;
    case "kill":
      title = name ? `结束成员 @${name}` : "结束蜂群成员";
      subtitle = tc.argsSummary || "释放成员工作区";
      break;
    case "model":
      title = name ? `切换 @${name} 模型` : "切换蜂群模型";
      subtitle = model || tc.argsSummary || "";
      badge = model;
      break;
    case "title":
      title = titleArg ? `命名蜂群「${titleArg}」` : "设置蜂群标题";
      subtitle = titleArg || tc.argsSummary || "";
      break;
    case "status":
      title = "查看蜂群状态";
      subtitle = tc.taskLabel || tc.argsSummary || "同步各成员实时状态";
      break;
    case "models":
      title = "查询可用模型";
      subtitle = args?.all ? "全部支持模型" : "推荐模型列表";
      break;
    case "channel":
      title = channel ? `频道管理 #${normalizePostChannel(channel)}` : "频道管理";
      subtitle = [op, readStr(args, "topic")].filter(Boolean).join(" · ") || tc.argsSummary || "";
      badge = op || null;
      break;
    default:
      title = tc.taskLabel || `蜂群操作 (${action})`;
      subtitle = tc.argsSummary || "";
  }

  return {
    kind: "swarm",
    action,
    title,
    subtitle,
    badge,
    channel: channel ? normalizePostChannel(channel) : null,
    targetMember: name,
    model,
    workspaceMode,
    tags: [],
    mentions: name ? [name.toLowerCase()] : [],
    channelMentions: channel ? [normalizePostChannel(channel)] : [],
    openBoardUri,
    isParked: false,
  };
}

export const BUILTIN_SWARM_SLASH_COMMAND = {
  name: "swarm",
  description: "启动多代理蜂群并行协作（Coordinator + Workers + 共享公告板）",
  source: "builtin",
} as const;
