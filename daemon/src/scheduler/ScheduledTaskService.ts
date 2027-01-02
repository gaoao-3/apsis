import { execFile } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { KeyCodeDatabase, ScheduledTaskRecord, ScheduledTaskRunRecord } from "../db.ts";
import type { EngineRouter } from "../engines.ts";
import type { FcmPushService } from "../fcm.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { resolveCommandShell } from "../platform.ts";
import { computeNextRunAt, parseCronExpression } from "./cron.ts";

const TICK_INTERVAL_MS = 30_000;
const SHELL_TIMEOUT_MS = 120_000;
const MAX_SCHEDULED_TASKS = 50;
const ANSI_STRIP_RE = /\u001b\[[0-9;?]*[ -/]*[@-~]/g;

export interface CreateScheduledTaskInput {
  readonly name: string;
  readonly projectId?: string | null;
  readonly cwd: string;
  readonly cronExpr: string;
  readonly actionType: "shell" | "prompt";
  readonly payload: string;
  readonly enabled?: boolean;
  readonly notifyMode?: "always" | "on_error" | "never";
}

export interface UpdateScheduledTaskInput {
  readonly name?: string;
  readonly projectId?: string | null;
  readonly cwd?: string;
  readonly cronExpr?: string;
  readonly actionType?: "shell" | "prompt";
  readonly payload?: string;
  readonly enabled?: boolean;
  readonly notifyMode?: "always" | "on_error" | "never";
}

function stripAnsi(text: string): string {
  return text.replace(ANSI_STRIP_RE, "");
}

function summarizeOutput(text: string, fallback: string): string {
  const clean = stripAnsi(text)
    .split("\n")
    .map((l) => l.trim())
    .filter(Boolean);
  if (clean.length === 0) return fallback;
  return clean.slice(-2).join(" · ").slice(0, 220);
}

export class ScheduledTaskService {
  private readonly db: KeyCodeDatabase;
  private readonly engines?: EngineRouter;
  private readonly channels?: ChannelRegistry;
  private readonly fcm?: FcmPushService;
  private readonly eventBus?: DaemonEventBus;
  private readonly inFlight = new Set<string>();
  private timer: ReturnType<typeof setInterval> | null = null;

  constructor(deps: {
    readonly db: KeyCodeDatabase;
    readonly engines?: EngineRouter;
    readonly channels?: ChannelRegistry;
    readonly fcm?: FcmPushService;
    readonly eventBus?: DaemonEventBus;
  }) {
    this.db = deps.db;
    this.engines = deps.engines;
    this.channels = deps.channels;
    this.fcm = deps.fcm;
    this.eventBus = deps.eventBus;
  }

  start(): void {
    if (this.timer) return;
    this.refreshMissingNextRuns();
    this.timer = setInterval(() => {
      void this.tick();
    }, TICK_INTERVAL_MS);
    this.timer.unref?.();
  }

  stop(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  listTasks(): ScheduledTaskRecord[] {
    return this.db.listScheduledTasks();
  }

  listRuns(taskId: string, limit = 15): ScheduledTaskRunRecord[] {
    return this.db.listScheduledTaskRuns(taskId, limit);
  }

  createTask(input: CreateScheduledTaskInput): ScheduledTaskRecord {
    if (this.db.listScheduledTasks().length >= MAX_SCHEDULED_TASKS) {
      throw new Error(`定时巡检任务数已达上限（${MAX_SCHEDULED_TASKS}）`);
    }
    const name = input.name.trim();
    const payload = input.payload.trim();
    if (!name) throw new Error("任务名称不能为空");
    if (!payload) throw new Error("巡检命令或指令不能为空");
    parseCronExpression(input.cronExpr);
    const computedNext = computeNextRunAt(input.cronExpr);
    if (!computedNext) {
      throw new Error("Cron 表达式在未来 4 年内没有有效的触发日期");
    }
    const enabled = input.enabled !== false;
    const nextRun = enabled ? computedNext.toISOString() : null;
    const created = this.db.createScheduledTask({
      ...input,
      name,
      payload,
      cwd: input.cwd?.trim() || os.homedir(),
      enabled,
      nextRunAt: nextRun,
    });
    this.broadcastUpdated();
    return created;
  }

  updateTask(id: string, patch: UpdateScheduledTaskInput): ScheduledTaskRecord {
    const current = this.db.getScheduledTask(id);
    if (!current) throw new Error("定时任务不存在");
    const nextCron = patch.cronExpr !== undefined ? patch.cronExpr.trim() : current.cronExpr;
    if (patch.cronExpr !== undefined) {
      parseCronExpression(nextCron);
    }
    const nextEnabled = patch.enabled !== undefined ? patch.enabled : current.enabled;
    const computedNext = nextEnabled || patch.cronExpr !== undefined ? computeNextRunAt(nextCron) : null;
    if ((nextEnabled || patch.cronExpr !== undefined) && !computedNext) {
      throw new Error("Cron 表达式在未来 4 年内没有有效的触发日期");
    }
    const nextRunAt = nextEnabled ? computedNext?.toISOString() ?? null : null;
    const updated = this.db.updateScheduledTask(id, {
      ...patch,
      cronExpr: nextCron,
      enabled: nextEnabled,
      nextRunAt,
    });
    if (!updated) throw new Error("更新定时任务失败");
    this.broadcastUpdated();
    return updated;
  }

  deleteTask(id: string): boolean {
    const ok = this.db.deleteScheduledTask(id);
    if (ok) this.broadcastUpdated();
    return ok;
  }

  async tick(now: Date = new Date()): Promise<number> {
    const tasks = this.db.listScheduledTasks();
    let triggered = 0;
    for (const task of tasks) {
      if (!task.enabled || this.inFlight.has(task.id)) continue;
      if (!task.nextRunAt) {
        const next = computeNextRunAt(task.cronExpr, now)?.toISOString() ?? null;
        if (next) {
          this.db.updateScheduledTask(task.id, { nextRunAt: next });
        } else {
          // 历史库中遗留的永不触发表达式（如 2 月 31 日）：自动停用避免每 30s 重复空转
          this.db.updateScheduledTask(task.id, { enabled: false, nextRunAt: null });
        }
        continue;
      }
      const dueMs = Date.parse(task.nextRunAt);
      if (Number.isFinite(dueMs) && dueMs <= now.getTime()) {
        triggered += 1;
        void this.executeTask(task.id, now);
      }
    }
    return triggered;
  }

  async runNow(taskId: string): Promise<ScheduledTaskRunRecord> {
    const task = this.db.getScheduledTask(taskId);
    if (!task) throw new Error("定时任务不存在");
    if (this.inFlight.has(taskId)) {
      throw new Error("该巡检任务正在运行中");
    }
    return this.executeTask(taskId, new Date());
  }

  private async executeTask(taskId: string, startedClock: Date): Promise<ScheduledTaskRunRecord> {
    this.inFlight.add(taskId);
    const task = this.db.getScheduledTask(taskId);
    if (!task) {
      this.inFlight.delete(taskId);
      throw new Error("定时任务不存在");
    }

    const run = this.db.recordScheduledTaskRunStart(taskId);
    this.broadcastUpdated();
    const t0 = Date.now();
    const nextRunAt = task.enabled
      ? computeNextRunAt(task.cronExpr, startedClock)?.toISOString() ?? null
      : null;

    try {
      let status: "success" | "failed" = "success";
      let exitCode: number | null = 0;
      let output = "";
      let summary = "";

      if (task.actionType === "prompt" && this.engines) {
        const targetThreadId = await this.ensurePatrolThread(task);
        await this.engines.sendMessage({
          threadId: targetThreadId,
          text: task.payload,
          mode: "auto",
          attachmentIds: [],
        });
        output = `已向巡检会话 ${targetThreadId} 下发 AI 指令：\n${task.payload}`;
        summary = `已触发 AI 巡检（会话 ${targetThreadId.slice(0, 8)}）`;
      } else {
        const shellRes = await this.runShellCommand(task.cwd, task.payload);
        exitCode = shellRes.exitCode;
        output = shellRes.output;
        status = shellRes.exitCode === 0 ? "success" : "failed";
        summary = summarizeOutput(
          output,
          status === "success" ? "巡检通过（退出码 0）" : `巡检异常（退出码 ${shellRes.exitCode}）`,
        );
      }

      const durationMs = Date.now() - t0;
      this.db.finishScheduledTaskRun({
        runId: run.id,
        taskId: task.id,
        status,
        exitCode,
        output,
        summary,
        durationMs,
        nextRunAt,
      });
      this.broadcastUpdated();
      await this.maybeNotify(task, status, summary);

      return {
        ...run,
        status,
        exitCode,
        output,
        finishedAt: new Date().toISOString(),
        durationMs,
      };
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      const durationMs = Date.now() - t0;
      this.db.finishScheduledTaskRun({
        runId: run.id,
        taskId: task.id,
        status: "failed",
        exitCode: -1,
        output: msg,
        summary: `执行异常：${msg}`.slice(0, 220),
        durationMs,
        nextRunAt,
      });
      this.broadcastUpdated();
      await this.maybeNotify(task, "failed", `执行异常：${msg}`);
      return {
        ...run,
        status: "failed",
        exitCode: -1,
        output: msg,
        finishedAt: new Date().toISOString(),
        durationMs,
      };
    } finally {
      this.inFlight.delete(taskId);
    }
  }

  private async ensurePatrolThread(task: ScheduledTaskRecord): Promise<string> {
    if (task.threadId) {
      const existing = this.db.getThreadSummary(task.threadId);
      if (existing) return existing.id;
    }
    const cwd = fs.existsSync(task.cwd) ? task.cwd : os.homedir();
    const defaultChannel = this.channels?.getDefaultChannel();
    const created = this.db.createThread({
      projectId: task.projectId,
      title: `[巡检] ${task.name}`,
      cwd,
      ...(defaultChannel ? { engine: defaultChannel.driver, channelId: defaultChannel.id } : {}),
    });
    this.db.updateScheduledTask(task.id, { threadId: created.id });
    return created.id;
  }

  private runShellCommand(
    cwd: string,
    command: string,
  ): Promise<{ readonly exitCode: number; readonly output: string }> {
    const safeCwd = fs.existsSync(cwd) ? cwd : os.homedir();
    const shell = resolveCommandShell(command, { posixShell: "/bin/bash" });
    return new Promise((resolve) => {
      execFile(
        shell.command,
        shell.args,
        {
          cwd: safeCwd,
          timeout: SHELL_TIMEOUT_MS,
          maxBuffer: 2 * 1024 * 1024,
          windowsHide: shell.windowsHide,
          ...(shell.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
        },
        (err, stdout, stderr) => {
          const combined = [stdout, stderr].filter(Boolean).join("\n").trim();
          if (!err) {
            resolve({ exitCode: 0, output: combined });
            return;
          }
          const code = typeof (err as { code?: unknown }).code === "number" ? Number((err as { code: number }).code) : 1;
          resolve({ exitCode: code, output: combined || err.message });
        },
      );
    });
  }

  private async maybeNotify(
    task: ScheduledTaskRecord,
    status: "success" | "failed",
    summary: string,
  ): Promise<void> {
    if (!this.fcm) return;
    if (task.notifyMode === "never") return;
    if (task.notifyMode === "on_error" && status !== "failed") return;
    const title = status === "failed" ? `巡检告警 · ${task.name}` : `巡检完成 · ${task.name}`;
    await this.fcm.sendToDevices({
      threadId: task.threadId ?? `scheduler:${task.id}`,
      kind: status === "failed" ? "failed" : "completed",
      title,
      body: summary,
    });
  }

  private refreshMissingNextRuns(): void {
    const now = new Date();
    for (const task of this.db.listScheduledTasks()) {
      if (task.enabled && !task.nextRunAt) {
        try {
          const next = computeNextRunAt(task.cronExpr, now)?.toISOString() ?? null;
          this.db.updateScheduledTask(task.id, { nextRunAt: next });
        } catch {
          // ignore invalid legacy expr
        }
      }
    }
  }

  private broadcastUpdated(): void {
    this.eventBus?.broadcastAll({
      type: "scheduler.updated",
      payload: { tasks: this.db.listScheduledTasks() },
    });
  }
}
