import type { KeyCodeDatabase } from "../db.ts";

export type ActivityItemKind =
  | "approval"
  | "patrol_alert"
  | "running"
  | "queued"
  | "error"
  | "recent_done";

export type ActivitySeverity = "urgent" | "active" | "warn" | "info";

export interface ActivityItem {
  readonly id: string;
  readonly kind: ActivityItemKind;
  readonly severity: ActivitySeverity;
  readonly title: string;
  readonly subtitle: string;
  readonly threadId: string | null;
  readonly projectName: string | null;
  readonly badge: string;
  readonly timestamp: string;
}

export interface ActivityFeedResponse {
  readonly attentionCount: number;
  readonly runningCount: number;
  readonly queuedCount: number;
  readonly items: readonly ActivityItem[];
  readonly generatedAt: string;
}

const KIND_PRIORITY: Record<ActivityItemKind, number> = {
  approval: 0,
  patrol_alert: 1,
  running: 2,
  queued: 3,
  error: 4,
  recent_done: 5,
};

function parseTimeMs(iso: string | null | undefined): number {
  if (!iso) return 0;
  const ms = Date.parse(iso);
  return Number.isFinite(ms) ? ms : 0;
}

function truncateText(text: string, maxLen = 88): string {
  const clean = text.replace(/\s+/g, " ").trim();
  if (clean.length <= maxLen) return clean;
  return `${clean.slice(0, maxLen - 1)}…`;
}

function cleanPreviewText(text: string, maxLen = 88): string {
  const cleaned = text
    .replace(/```[\s\S]*?```/g, " ")
    .replace(/\|?\s*:?-{2,}:?\s*(?:\|\s*:?-{2,}:?\s*)+\|?/g, " ")
    .replace(/\|/g, " ")
    .replace(/`([^`]+)`/g, "$1")
    .replace(/\*\*([^*]+)\*\*/g, "$1")
    .replace(/(^|\s)#{1,6}\s+/g, "$1");
  return truncateText(cleaned, maxLen);
}

export class ActivityService {
  private readonly db: KeyCodeDatabase;

  constructor(db: KeyCodeDatabase) {
    this.db = db;
  }

  getFeed(nowMs: number = Date.now()): ActivityFeedResponse {
    const generatedAt = new Date(nowMs).toISOString();
    const threads = this.db.listThreadSummaries(false);
    const items: ActivityItem[] = [];

    let attentionCount = 0;
    let runningCount = 0;
    let queuedCount = 0;

    const recentDoneWindowMs = 6 * 60 * 60 * 1000; // 6 小时内刚完成的会话
    const patrolAlertWindowMs = 24 * 60 * 60 * 1000; // 24 小时内的巡检异常

    for (const t of threads) {
      const proj = t.projectName || t.cwd.split("/").filter(Boolean).pop() || "workspace";

      // 1. 待审批权限 / 提问表单
      if (t.pendingRequest) {
        attentionCount += 1;
        const req = t.pendingRequest;
        const isAsk = req.method === "form" || req.method === "select" || req.method === "input" || req.method === "editor";
        items.push({
          id: `approval:${t.id}:${req.id}`,
          kind: "approval",
          severity: "urgent",
          title: isAsk ? `等待回答提问 · ${t.title}` : `等待权限审批 · ${t.title}`,
          subtitle: truncateText(req.title || req.message || "点击进入会话处理"),
          threadId: t.id,
          projectName: proj,
          badge: isAsk ? "提问" : "审批",
          timestamp: req.createdAt || t.updatedAt,
        });
      }

      // 2. 后台运行中会话
      if (t.status === "running") {
        runningCount += 1;
        const activeHint = t.todoSummary.activeSubject
          ? `进行中：${t.todoSummary.activeSubject}`
          : t.modelId
            ? `${t.engine} · ${t.modelId}`
            : `${t.engine} 正在执行回合`;
        items.push({
          id: `running:${t.id}`,
          kind: "running",
          severity: "active",
          title: t.title,
          subtitle: truncateText(activeHint),
          threadId: t.id,
          projectName: proj,
          badge: t.isCompacting ? "压缩中" : "运行中",
          timestamp: t.updatedAt,
        });
      }

      // 3. 宿主机持久化排队中的消息
      const queued = this.db.listQueuedMessages(t.id);
      if (queued.length > 0) {
        queuedCount += queued.length;
        const firstText = queued[0]?.text ?? "";
        items.push({
          id: `queued:${t.id}`,
          kind: "queued",
          severity: "info",
          title: `待发队列 (${queued.length}) · ${t.title}`,
          subtitle: truncateText(firstText || "等待当前回合结束后自动发送"),
          threadId: t.id,
          projectName: proj,
          badge: `排队 ${queued.length}`,
          timestamp: queued[0]?.createdAt || t.updatedAt,
        });
      }

      // 4. 最近报错会话
      if (t.lastError && t.status !== "running") {
        attentionCount += 1;
        items.push({
          id: `error:${t.id}`,
          kind: "error",
          severity: "warn",
          title: `回合异常 · ${t.title}`,
          subtitle: truncateText(t.lastError),
          threadId: t.id,
          projectName: proj,
          badge: "异常",
          timestamp: t.updatedAt,
        });
      } else if (
        t.status === "idle" &&
        !t.pendingRequest &&
        t.latestAssistantPreview &&
        nowMs - parseTimeMs(t.updatedAt) <= recentDoneWindowMs
      ) {
        // 5. 近 6 小时刚完成的活跃会话
        items.push({
          id: `done:${t.id}`,
          kind: "recent_done",
          severity: "info",
          title: t.title,
          subtitle: cleanPreviewText(t.latestAssistantPreview),
          threadId: t.id,
          projectName: proj,
          badge: "已完成",
          timestamp: t.updatedAt,
        });
      }
    }

    // 6. 定时巡检异常告警
    const tasks = this.db.listScheduledTasks();
    for (const task of tasks) {
      if (task.lastStatus === "failed" && task.lastRunAt && nowMs - parseTimeMs(task.lastRunAt) <= patrolAlertWindowMs) {
        attentionCount += 1;
        items.push({
          id: `patrol:${task.id}:${task.lastRunAt}`,
          kind: "patrol_alert",
          severity: "urgent",
          title: `定时巡检异常 · ${task.name}`,
          subtitle: truncateText(task.lastSummary || task.payload),
          threadId: task.threadId ?? null,
          projectName: task.cwd.split("/").filter(Boolean).pop() || null,
          badge: "巡检告警",
          timestamp: task.lastRunAt,
        });
      }
    }

    items.sort((a, b) => {
      const pDiff = KIND_PRIORITY[a.kind] - KIND_PRIORITY[b.kind];
      if (pDiff !== 0) return pDiff;
      return parseTimeMs(b.timestamp) - parseTimeMs(a.timestamp);
    });

    return {
      attentionCount,
      runningCount,
      queuedCount,
      items: items.slice(0, 40),
      generatedAt,
    };
  }
}
