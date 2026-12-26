import type { KeyCodeDatabase } from "../db.ts";
import type { FcmPushService } from "../fcm.ts";
import type { SseHub } from "../sse.ts";
import type { ThreadAutoResumeState } from "../types.ts";
import type { WsHub } from "../ws.ts";

/** Wave P1-B：会话 Snooze 自动唤醒 + 429 配额限流解析与到点自动续跑服务。 */

export const DEFAULT_AUTO_RESUME_PROMPT = "继续完成刚才未完成的任务";

const USAGE_LIMIT_RE =
  /\b(?:429|RESOURCE_EXHAUSTED|QUOTA_EXHAUSTED|rate[_\s-]?limit(?:ed)?|too many requests|usage[_\s-]?limit)\b|配额(?:耗尽|已用完|受限|上限)|请求频率|限流/i;
const ISO_RESET_RE =
  /(?:quotaResetTimeStamp:|预计重置时间\s+|reset(?:s)?\s+at\s+)(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2}))/i;
const GO_DELAY_RE =
  /\b(?:quotaResetDelay|retryDelay):((?:\d+(?:\.\d+)?(?:ns|us|µs|μs|ms|h|m|s))+)(?=[\s\]),]|$)/i;
const HUMAN_DELAY_RE =
  /(?:try again|retry|reset(?:s)?|available)\s+(?:in|after)\s+(\d+(?:\.\d+)?)\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\b/i;
const GO_DURATION_PART_RE = /(\d+(?:\.\d+)?)(ns|us|µs|μs|ms|h|m|s)/g;

const GO_DURATION_UNIT_MS: Readonly<Record<string, number>> = {
  ns: 1e-6,
  us: 1e-3,
  µs: 1e-3,
  μs: 1e-3,
  ms: 1,
  s: 1_000,
  m: 60_000,
  h: 3_600_000,
};

function parseGoDurationMs(raw: string): number | null {
  let totalMs = 0;
  let matched = false;
  GO_DURATION_PART_RE.lastIndex = 0;
  let m: RegExpExecArray | null;
  while ((m = GO_DURATION_PART_RE.exec(raw)) !== null) {
    const val = Number(m[1]);
    const unit = m[2];
    const mult = unit ? GO_DURATION_UNIT_MS[unit] : undefined;
    if (!Number.isFinite(val) || mult === undefined) return null;
    totalMs += val * mult;
    matched = true;
  }
  return matched && totalMs > 0 ? Math.round(totalMs) : null;
}

export interface UsageLimitDetection {
  readonly isUsageLimit: boolean;
  readonly resetAt: string | null;
}

/** 从任意引擎报错文本识别 429 / 配额耗尽，并尽可能提取重置时间 ISO 时间戳。 */
export function detectUsageLimitFromError(errorText: string | null | undefined, now = new Date()): UsageLimitDetection {
  const clean = errorText?.trim() ?? "";
  if (!clean || !USAGE_LIMIT_RE.test(clean)) {
    return { isUsageLimit: false, resetAt: null };
  }

  const isoMatch = ISO_RESET_RE.exec(clean);
  if (isoMatch?.[1]) {
    const ms = Date.parse(isoMatch[1]);
    if (Number.isFinite(ms)) {
      return { isUsageLimit: true, resetAt: new Date(ms).toISOString() };
    }
  }

  const goMatch = GO_DELAY_RE.exec(clean);
  if (goMatch?.[1]) {
    const delayMs = parseGoDurationMs(goMatch[1]);
    if (delayMs !== null) {
      return { isUsageLimit: true, resetAt: new Date(now.getTime() + delayMs).toISOString() };
    }
  }

  const humanMatch = HUMAN_DELAY_RE.exec(clean);
  if (humanMatch?.[1] && humanMatch[2]) {
    const val = Number(humanMatch[1]);
    const unit = humanMatch[2].toLowerCase();
    const mult = unit.startsWith("h") ? 3_600_000 : unit.startsWith("m") ? 60_000 : 1_000;
    if (Number.isFinite(val) && val > 0) {
      return { isUsageLimit: true, resetAt: new Date(now.getTime() + Math.round(val * mult)).toISOString() };
    }
  }

  return { isUsageLimit: true, resetAt: null };
}

export function buildUsageLimitAutoResume(opts: {
  sourceError: string;
  resetAt?: string | null;
  prompt?: string;
  armed?: boolean;
  resumeAt?: string | null;
  now?: Date;
}): ThreadAutoResumeState {
  const now = opts.now ?? new Date();
  const normalizedReset =
    opts.resetAt && Number.isFinite(Date.parse(opts.resetAt))
      ? new Date(opts.resetAt).toISOString()
      : null;
  const normalizedResume =
    opts.resumeAt !== undefined
      ? opts.resumeAt && Number.isFinite(Date.parse(opts.resumeAt))
        ? new Date(opts.resumeAt).toISOString()
        : null
      : normalizedReset;
  return {
    reason: "usage_limit",
    sourceError: opts.sourceError.trim().slice(0, 400),
    resetAt: normalizedReset,
    resumeAt: normalizedResume,
    prompt: opts.prompt?.trim() || DEFAULT_AUTO_RESUME_PROMPT,
    armed: opts.armed ?? false,
    updatedAt: now.toISOString(),
  };
}

export interface ThreadAutomationDispatcher {
  sendMessage(input: {
    threadId: string;
    text: string;
    mode?: "auto" | "steer" | "follow_up";
  }): Promise<unknown>;
}

export class ThreadAutomationService {
  private readonly db: KeyCodeDatabase;
  private readonly engines: ThreadAutomationDispatcher;
  private readonly wsHub: Pick<WsHub, "broadcastAll" | "onlineDeviceIds">;
  private readonly sseHub: Pick<SseHub, "listenerCount" | "publish">;
  private readonly fcm?: Pick<FcmPushService, "sendToDevices">;
  private readonly intervalMs: number;
  private timer: NodeJS.Timeout | null = null;
  private runningTick = false;

  constructor(opts: {
    db: KeyCodeDatabase;
    engines: ThreadAutomationDispatcher;
    wsHub: Pick<WsHub, "broadcastAll" | "onlineDeviceIds">;
    sseHub: Pick<SseHub, "listenerCount" | "publish">;
    fcm?: Pick<FcmPushService, "sendToDevices">;
    intervalMs?: number;
  }) {
    this.db = opts.db;
    this.engines = opts.engines;
    this.wsHub = opts.wsHub;
    this.sseHub = opts.sseHub;
    this.fcm = opts.fcm;
    this.intervalMs = opts.intervalMs ?? 10_000;
  }

  start(): void {
    if (this.timer) return;
    this.timer = setInterval(() => {
      void this.tick();
    }, this.intervalMs);
    this.timer.unref?.();
  }

  stop(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  /** 执行一次到期巡检（唤醒到期 Snooze + 触发已武装的到期自动续跑），支持单测确定性直调。 */
  async tick(now = new Date()): Promise<{ wokeSnoozes: number; triggeredAutoResumes: number }> {
    if (this.runningTick) {
      return { wokeSnoozes: 0, triggeredAutoResumes: 0 };
    }
    this.runningTick = true;
    try {
      const nowIso = now.toISOString();
      let wokeSnoozes = 0;
      let triggeredAutoResumes = 0;

      // 1. 唤醒到期的 Snooze 会话
      const wokeThreads = this.db.clearDueSnoozes(nowIso);
      if (wokeThreads.length > 0) {
        wokeSnoozes = wokeThreads.length;
        this.wsHub.broadcastAll({
          type: "shell.snapshot",
          payload: { threads: this.db.listThreadSummaries(false) },
        });
        for (const t of wokeThreads) {
          if (this.sseHub.listenerCount(t.id) > 0) {
            this.sseHub.publish(t.id, {
              type: "thread.updated",
              payload: { threadId: t.id, thread: t },
            });
          }
          if (this.fcm) {
            void this.fcm
              .sendToDevices(
                {
                  threadId: t.id,
                  kind: "completed",
                  title: `稍后提醒已到期 · ${t.title || "未命名会话"}`,
                  body: "会话已自动回到主列表，点击继续处理。",
                },
                { excludeDeviceIds: this.wsHub.onlineDeviceIds() },
              )
              .catch(() => null);
          }
        }
      }

      // 2. 原子认领并触发到期的已武装 429 自动续跑
      const dueResumes = this.db.claimDueAutoResumeThreads(nowIso);
      for (const item of dueResumes) {
        const promptText = item.autoResume.prompt.trim() || DEFAULT_AUTO_RESUME_PROMPT;
        try {
          await this.engines.sendMessage({
            threadId: item.thread.id,
            text: promptText,
            mode: "auto",
          });
          triggeredAutoResumes++;
        } catch (err) {
          const errMsg = err instanceof Error ? err.message : String(err);
          this.db.updateThread(item.thread.id, {
            status: "error",
            lastError: `自动续跑触发失败：${errMsg}`,
          });
        }
        const refreshed = this.db.getThreadSummary(item.thread.id);
        if (refreshed && this.sseHub.listenerCount(item.thread.id) > 0) {
          this.sseHub.publish(item.thread.id, {
            type: "thread.updated",
            payload: { threadId: item.thread.id, thread: refreshed },
          });
        }
      }
      if (dueResumes.length > 0) {
        this.wsHub.broadcastAll({
          type: "shell.snapshot",
          payload: { threads: this.db.listThreadSummaries(false) },
        });
      }

      return { wokeSnoozes, triggeredAutoResumes };
    } finally {
      this.runningTick = false;
    }
  }
}
