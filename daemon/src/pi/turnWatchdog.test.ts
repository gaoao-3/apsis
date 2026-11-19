import assert from "node:assert/strict";
import test from "node:test";

import {
  ORPHAN_RUNNING_MESSAGE,
  shouldClearOrphanRunning,
  shouldReclaimStalledTurn,
  stalledTurnMessage,
} from "./turnWatchdog.ts";

const base = {
  silenceMs: 0,
  stallMs: 120_000,
  hasPendingRequest: false,
  status: "running" as const,
  isStreaming: null as boolean | null,
};

test("静默不够久就不探查", () => {
  assert.equal(shouldReclaimStalledTurn({ ...base, silenceMs: 90_000, isStreaming: false }), false);
});

test("还在等用户确认时不回收", () => {
  assert.equal(
    shouldReclaimStalledTurn({
      ...base,
      silenceMs: 600_000,
      hasPendingRequest: true,
      isStreaming: false,
    }),
    false,
  );
});

test("线程已经不是 running 就不动它", () => {
  for (const status of ["idle", "waiting", "error", "interrupted"]) {
    assert.equal(
      shouldReclaimStalledTurn({ ...base, silenceMs: 600_000, status, isStreaming: false }),
      false,
      status,
    );
  }
});

test("pi 说还在流式输出时只是慢，不能回收", () => {
  assert.equal(
    shouldReclaimStalledTurn({ ...base, silenceMs: 600_000, isStreaming: true }),
    false,
  );
});

test("静默够久 + pi 明确没在跑 = 僵尸回合，要回收", () => {
  assert.equal(
    shouldReclaimStalledTurn({ ...base, silenceMs: 600_000, isStreaming: false }),
    true,
  );
});

test("问不出 pi 的状态（子进程无响应）同样回收", () => {
  assert.equal(
    shouldReclaimStalledTurn({ ...base, silenceMs: 600_000, isStreaming: null }),
    true,
  );
});

test("回收文案区分「进程有应答但没输出」与「进程无响应」", () => {
  assert.match(stalledTurnMessage(true), /provider 异常/);
  assert.match(stalledTurnMessage(false), /子进程无响应/);
});

const orphanBase = {
  silenceMs: 600_000,
  stallMs: 120_000,
  hasPendingRequest: false,
  status: "running" as const,
  isStreaming: false as boolean | null,
  hasRunningToolCall: false,
};

test("回合结束事件丢失（running 但没有活跃回合）要恢复成空闲", () => {
  assert.equal(shouldClearOrphanRunning(orphanBase), true);
});

test("还有工具在跑时不抢着恢复", () => {
  assert.equal(shouldClearOrphanRunning({ ...orphanBase, hasRunningToolCall: true }), false);
});

test("pi 仍在流式输出时不恢复", () => {
  assert.equal(shouldClearOrphanRunning({ ...orphanBase, isStreaming: true }), false);
});

test("等用户确认或已不是 running 时都不恢复", () => {
  assert.equal(shouldClearOrphanRunning({ ...orphanBase, hasPendingRequest: true }), false);
  assert.equal(shouldClearOrphanRunning({ ...orphanBase, status: "idle" }), false);
  assert.equal(shouldClearOrphanRunning({ ...orphanBase, status: "waiting" }), false);
});

test("静默时间不够不恢复（避免误伤刚结束的回合）", () => {
  assert.equal(shouldClearOrphanRunning({ ...orphanBase, silenceMs: 5_000 }), false);
});

test("僵尸恢复文案说明发生了什么", () => {
  assert.match(ORPHAN_RUNNING_MESSAGE, /自动恢复/);
});
