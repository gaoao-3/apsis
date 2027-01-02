import type { ContextStats, ThinkingLevel, ThreadMessage, ThreadSummary } from "../types/api";

export interface ThreadInfoStatusMeta {
  label: string;
  tone: "running" | "waiting" | "error" | "archived" | "idle";
}

export function resolveThreadPrimaryPath(thread: Pick<ThreadSummary, "worktreePath" | "cwd">): string {
  const wt = thread.worktreePath?.trim();
  return wt ? wt : thread.cwd.trim();
}

export function resolveThreadEngineLabel(thread: Pick<ThreadSummary, "channelId" | "engine">): string {
  if (thread.channelId === "agy-hub") return "Antigravity Hub";
  switch (thread.engine) {
    case "agy":
      return "Antigravity";
    case "claude":
      return "Claude Code";
    case "codex":
      return "OpenAI Codex";
    default:
      return "Pi Coding Agent";
  }
}

export function resolveThreadThinkingLabel(level: ThinkingLevel | string | null | undefined): string {
  switch ((level ?? "").trim().toLowerCase()) {
    case "off":
    case "none":
      return "关闭";
    case "minimal":
      return "极简";
    case "low":
      return "低";
    case "medium":
      return "中";
    case "high":
      return "高";
    case "xhigh":
      return "极高";
    case "max":
      return "最大";
    case "":
      return "默认";
    default:
      return String(level).trim();
  }
}

export function resolveThreadStatusMeta(
  thread: Pick<ThreadSummary, "status" | "lastError" | "archivedAt">,
): ThreadInfoStatusMeta {
  if (thread.status === "running") return { label: "运行中", tone: "running" };
  if (thread.status === "waiting") return { label: "等待处理", tone: "waiting" };
  if (thread.lastError && thread.lastError.trim().length > 0) return { label: "异常", tone: "error" };
  if (thread.archivedAt && thread.archivedAt.trim().length > 0) return { label: "已归档", tone: "archived" };
  return { label: "空闲", tone: "idle" };
}

export function resolveThreadSessionId(thread: Pick<ThreadSummary, "agySessionId" | "id">): string {
  return thread.agySessionId?.trim() || thread.id.trim();
}

const KNOWN_FRIENDLY_MODEL_NAMES: Readonly<Record<string, string>> = {
  "gemini-4-neon": "Gemini Neon",
  "gemini-4-carbon": "Gemini Carbon",
  "gemini-helium": "Gemini Helium",
  "gemini-hydrogen": "Gemini Hydrogen",
  "gemini-pro-orchestrator-neon": "Orchestrator (Neon)",
  "gemini-pro-orchestrator": "Orchestrator (Carbon)",
  "claude-opus-5-5": "Claude Opus 5.5",
  "claude-sonnet-5-5": "Claude Sonnet 5.5",
};

/**
 * Resolves a human-friendly model display name using the loaded catalog first,
 * then known Antigravity/Hub model slugs so cold-start renders never flash raw IDs like `gemini-4-neon`.
 */
export function formatFriendlyModelName(
  modelId: string | null | undefined,
  catalog?: readonly { id: string; name?: string | null }[],
  fallback = "默认模型",
): string {
  const raw = (modelId ?? "").trim();
  if (!raw) return fallback;
  const matched = catalog?.find((m) => m.id === raw);
  const catalogName = matched?.name?.trim();
  if (catalogName && catalogName !== raw) return catalogName;
  const normalized = raw.toLowerCase().replace(/-(xhigh|high|medium|low|thinking)$/, "");
  const known = KNOWN_FRIENDLY_MODEL_NAMES[raw.toLowerCase()] ?? KNOWN_FRIENDLY_MODEL_NAMES[normalized];
  if (known) return known;
  return catalogName || raw;
}

export function resolveEffectiveMessageCount(
  loadedCount: number,
  totalMessages?: number | null,
): number {
  const safeLoaded = Math.max(0, Math.floor(loadedCount || 0));
  if (typeof totalMessages === "number" && Number.isFinite(totalMessages) && totalMessages > 0) {
    return Math.max(safeLoaded, Math.floor(totalMessages));
  }
  return safeLoaded;
}

export function formatThreadStatsLine(
  messageCount: number,
  contextStats?: Pick<ContextStats, "contextPercent" | "turnCacheHitRate" | "cumulativeCacheHitRate"> | null,
  fallback?: Pick<ThreadSummary, "contextPercent" | "cacheHitRate"> | null,
): string {
  const parts: string[] = [`${messageCount} 条消息`];
  const ctxPct = contextStats?.contextPercent ?? fallback?.contextPercent ?? 0;
  const cachePct =
    (contextStats?.turnCacheHitRate || contextStats?.cumulativeCacheHitRate) ??
    fallback?.cacheHitRate ??
    0;
  if (ctxPct > 0) {
    parts.push(`上下文 ${Math.round(Math.min(100, Math.max(0, ctxPct)))}%`);
  }
  if (cachePct > 0.5) {
    parts.push(`缓存 ${Math.round(Math.min(100, Math.max(0, cachePct)))}%`);
  }
  return parts.join(" · ");
}

export function buildThreadMarkdownExport(
  thread: Pick<ThreadSummary, "title" | "projectName" | "branch" | "worktreePath" | "cwd" | "engine" | "channelId" | "modelId">,
  messages: Pick<ThreadMessage, "role" | "text" | "createdAt">[],
): string {
  const title = thread.title.trim() || "未命名会话";
  const path = resolveThreadPrimaryPath(thread);
  const metaParts = [
    thread.projectName ? `项目：${thread.projectName}` : null,
    thread.branch ? `分支：${thread.branch}` : null,
    `引擎：${resolveThreadEngineLabel(thread)}`,
    thread.modelId ? `模型：${thread.modelId}` : null,
    path ? `路径：\`${path}\`` : null,
  ].filter(Boolean);

  const lines: string[] = [`# ${title}`, "", `> ${metaParts.join(" · ")}`, ""];
  for (const msg of messages) {
    const roleLabel = msg.role === "user" ? "用户" : msg.role === "assistant" ? "助手" : "系统";
    const body = msg.text.trim();
    if (!body) continue;
    lines.push(`## ${roleLabel}`, "", body, "");
  }
  return lines.join("\n").trimEnd() + "\n";
}
