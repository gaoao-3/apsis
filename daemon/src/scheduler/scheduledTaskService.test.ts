import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import { computeNextRunAt, parseCronExpression } from "./cron.ts";
import { ScheduledTaskService } from "./ScheduledTaskService.ts";

test("parseCronExpression 与 computeNextRunAt 精确解析步长、范围、星期并计算下次触发时间", () => {
  const parsed = parseCronExpression("*/15 9-18 * * 1-5");
  assert.equal(parsed.minutes.has(0), true);
  assert.equal(parsed.minutes.has(45), true);
  assert.equal(parsed.minutes.has(10), false);
  assert.equal(parsed.daysOfWeek.has(1), true);
  assert.equal(parsed.daysOfWeek.has(0), false);

  // 周一 08:50 -> 下一次应为 09:00
  const monMorning = new Date(2026, 11, 7, 8, 50, 0); // 2026-12-07 is Monday
  const next = computeNextRunAt("*/15 9-18 * * 1-5", monMorning);
  assert.ok(next);
  assert.equal(next.getHours(), 9);
  assert.equal(next.getMinutes(), 0);

  assert.throws(() => parseCronExpression("bad cron"));
});

test("ScheduledTaskService 支持创建、立即执行 Shell 巡检、记录运行日志与错误触发推送", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sched-"));
  const db = new KeyCodeDatabase(path.join(root, "sched.sqlite"));
  const pushed: Array<{ title: string; kind: string; body: string }> = [];
  const fakeFcm = {
    sendToDevices: async (payload: { title: string; kind: string; body: string }) => {
      pushed.push(payload);
    },
  };
  const svc = new ScheduledTaskService({
    db,
    fcm: fakeFcm as never,
  });

  try {
    // 1. 成功任务（notifyMode=on_error 时不打扰）
    const okTask = svc.createTask({
      name: "健康检查",
      cwd: root,
      cronExpr: "0 * * * *",
      actionType: "shell",
      payload: "echo ALL_GREEN_OK",
      notifyMode: "on_error",
    });
    assert.ok(okTask.nextRunAt);
    const run1 = await svc.runNow(okTask.id);
    assert.equal(run1.status, "success");
    assert.equal(run1.exitCode, 0);
    assert.ok(run1.output.includes("ALL_GREEN_OK"));
    assert.equal(pushed.length, 0);

    // 2. 失败任务（notifyMode=on_error 应触发 FCM 告警）
    const failTask = svc.createTask({
      name: "单测巡检",
      cwd: root,
      cronExpr: "*/30 * * * *",
      actionType: "shell",
      payload: process.platform === "win32" ? "echo TEST_BROKEN 1>&2 & exit 2" : "echo TEST_BROKEN >&2; exit 2",
      notifyMode: "on_error",
    });
    const run2 = await svc.runNow(failTask.id);
    assert.equal(run2.status, "failed");
    assert.equal(run2.exitCode, 2);
    assert.equal(pushed.length, 1);
    assert.equal(pushed[0]!.kind, "failed");
    assert.ok(pushed[0]!.title.includes("单测巡检"));

    // 3. 运行历史可查询且删除任务生效
    const runs = svc.listRuns(failTask.id);
    assert.equal(runs.length, 1);
    assert.equal(svc.deleteTask(failTask.id), true);
    assert.equal(svc.listTasks().length, 1);
  } finally {
    svc.stop();
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("ScheduledTaskService prompt 巡检线程默认使用 ChannelRegistry 的默认渠道而非硬编码 pi", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sched-prompt-"));
  const db = new KeyCodeDatabase(path.join(root, "sched.sqlite"));
  const dispatched: Array<{ threadId: string; text: string }> = [];
  const fakeEngines = {
    sendMessage: async (input: { threadId: string; text: string }) => {
      dispatched.push({ threadId: input.threadId, text: input.text });
    },
  };
  const fakeChannels = {
    getDefaultChannel: () => ({
      id: "agy-default",
      driver: "agy",
      name: "Antigravity",
    }),
  };
  const svc = new ScheduledTaskService({
    db,
    engines: fakeEngines as never,
    channels: fakeChannels as never,
  });

  try {
    const task = svc.createTask({
      name: "代码巡检",
      cwd: root,
      cronExpr: "0 9 * * *",
      actionType: "prompt",
      payload: "检查未提交改动",
      notifyMode: "never",
    });
    const run = await svc.runNow(task.id);
    assert.equal(run.status, "success");
    assert.equal(dispatched.length, 1);
    const thread = db.getThreadSummary(dispatched[0]!.threadId);
    assert.ok(thread);
    assert.equal(thread.engine, "agy");
    assert.equal(thread.channelId, "agy-default");
  } finally {
    svc.stop();
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
