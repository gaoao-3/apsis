import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import test from "node:test";
import {
  inspectProcessTree,
  isProcessAlive,
  listDescendantPids,
  parseProcStatPpid,
  parseProcStatStartTime,
  parseProcStatmRssBytes,
  parseProcStatusVmRssBytes,
  terminateProcessTree,
} from "./processTree.ts";

async function waitForExit(pid: number, timeoutMs = 3_000): Promise<boolean> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (!isProcessAlive(pid)) return true;
    await new Promise((r) => setTimeout(r, 30));
  }
  return !isProcessAlive(pid);
}

test("parseProcStatPpid 正确解析含空格和括号的进程名", () => {
  assert.equal(parseProcStatPpid("1234 (node) S 567 1234 567 0 -1"), 567);
  assert.equal(parseProcStatPpid("2345 (worker (sub) #1) R 890 2345 890 0 -1"), 890);
  assert.equal(parseProcStatPpid("malformed line"), null);
});

test("parseProcStatmRssBytes 与 parseProcStatusVmRssBytes 精确换算 RSS 字节数", () => {
  assert.equal(parseProcStatmRssBytes("1024 250 100 10 0 200 0", 4096), 250 * 4096);
  assert.equal(parseProcStatmRssBytes("0 0 0", 4096), 0);
  assert.equal(parseProcStatmRssBytes("invalid", 4096), 0);
  assert.equal(parseProcStatusVmRssBytes("Name:\tnode\nVmRSS:\t   4096 kB\nThreads:\t7\n"), 4096 * 1024);
  assert.equal(parseProcStatStartTime("1234 (node) S 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 987654 20"), "987654");
});

test("terminateProcessTree 拒绝误杀自身进程 PID 或非法 PID", () => {
  let called = false;
  const selfRes = terminateProcessTree(process.pid, {
    killFn: () => {
      called = true;
    },
  });
  assert.deepEqual(selfRes.signaledPids, []);
  assert.equal(called, false);
  const initRes = terminateProcessTree(1, {
    killFn: () => {
      called = true;
    },
  });
  assert.deepEqual(initRes.signaledPids, []);
  assert.equal(called, false);
});

test("terminateProcessTree 递归回收父进程与子孙子代理进程，不留孤儿", async () => {
  if (process.platform !== "linux") return;

  // 模拟：父进程（代理）派生子进程（子代理/子 shell），并通过 stdout 上报子进程 PID
  const script = `
    const { spawn } = require("node:child_process");
    const grand = spawn(process.execPath, ["-e", "setInterval(() => {}, 10000)"], {
      stdio: "ignore",
    });
    process.stdout.write(String(grand.pid) + "\\n");
    setInterval(() => {}, 10000);
  `;
  const parent = spawn(process.execPath, ["-e", script], {
    detached: true,
    stdio: ["ignore", "pipe", "ignore"],
  });
  let grandPid = 0;

  try {
    grandPid = await new Promise<number>((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error("timeout waiting grandchild pid")), 4000);
      let buf = "";
      parent.stdout.on("data", (chunk: Buffer) => {
        buf += chunk.toString("utf8");
        const nl = buf.indexOf("\n");
        if (nl >= 0) {
          clearTimeout(timer);
          resolve(Number(buf.slice(0, nl).trim()));
        }
      });
      parent.on("error", (err) => {
        clearTimeout(timer);
        reject(err);
      });
    });

    assert.ok(parent.pid && parent.pid > 1);
    assert.ok(Number.isInteger(grandPid) && grandPid > 1);
    assert.equal(isProcessAlive(grandPid), true);

    const descendants = listDescendantPids(parent.pid);
    assert.ok(descendants.includes(grandPid), `expected ${grandPid} in descendants [${descendants.join(",")}]`);

    const stats = inspectProcessTree(parent.pid);
    assert.equal(stats.alive, true);
    assert.ok(stats.processCount >= 2);
    assert.ok(stats.totalRssBytes > 0);

    terminateProcessTree(parent.pid, { detached: true, graceMs: 300 });

    assert.equal(await waitForExit(parent.pid), true, "parent process should exit");
    assert.equal(await waitForExit(grandPid), true, "grandchild subagent process should also be reaped");
  } finally {
    if (parent.pid) {
      try { process.kill(-parent.pid, "SIGKILL"); } catch { /* ignore */ }
    }
    if (grandPid > 1) {
      try { process.kill(grandPid, "SIGKILL"); } catch { /* ignore */ }
    }
  }
});

test("terminateProcessTree 对忽略 SIGTERM 的顽固进程自动升级 SIGKILL", async () => {
  if (process.platform !== "linux") return;

  const stubborn = spawn(
    process.execPath,
    ["-e", 'process.on("SIGTERM", () => {}); process.stdout.write("ready\\n"); setInterval(() => {}, 10000);'],
    { detached: true, stdio: ["ignore", "pipe", "ignore"] },
  );

  try {
    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error("timeout waiting ready")), 4000);
      stubborn.stdout.once("data", () => {
        clearTimeout(timer);
        resolve();
      });
    });

    assert.ok(stubborn.pid && stubborn.pid > 1);
    terminateProcessTree(stubborn.pid, { detached: true, graceMs: 120 });

    assert.equal(await waitForExit(stubborn.pid, 2500), true, "stubborn process should be SIGKILLed");
  } finally {
    if (stubborn.pid) {
      try { process.kill(-stubborn.pid, "SIGKILL"); } catch { /* ignore */ }
    }
  }
});

test("terminateProcessTree 使用 mock 信号器按进程组与独立子孙顺序发送 SIGTERM 后升级 SIGKILL", async () => {
  const calls: Array<{ pid: number; signal: NodeJS.Signals | 0 }> = [];
  const alive = new Set<number>([1000, 1001, 1002]);
  const res = terminateProcessTree(1000, {
    platform: "linux",
    detached: true,
    graceMs: 30,
    listDescendantsFn: () => [1002, 1001],
    killFn: (pid, sig) => {
      calls.push({ pid, signal: sig });
      if (sig === 0) {
        if (!alive.has(pid)) {
          const err = new Error("ESRCH") as NodeJS.ErrnoException;
          err.code = "ESRCH";
          throw err;
        }
        return;
      }
      if (sig === "SIGKILL") {
        if (pid < 0) alive.clear();
        else alive.delete(pid);
      }
    },
  });

  assert.deepEqual([...res.signaledPids].sort((a, b) => a - b), [1000, 1001, 1002]);
  assert.ok(calls.some((c) => c.pid === -1000 && c.signal === "SIGTERM"));
  assert.ok(calls.some((c) => c.pid === 1002 && c.signal === "SIGTERM"));
  assert.ok(calls.some((c) => c.pid === 1001 && c.signal === "SIGTERM"));

  await new Promise((r) => setTimeout(r, 70));
  assert.ok(calls.some((c) => c.pid === -1000 && c.signal === "SIGKILL"));
});

test("terminateProcessTree 在 Windows 上通过 taskkill /T 递归回收父进程与子孙进程", async () => {
  if (process.platform !== "win32") return;

  const script = `
    const { spawn } = require("node:child_process");
    const grand = spawn(process.execPath, ["-e", "setInterval(() => {}, 10000)"], {
      stdio: "ignore",
      windowsHide: true,
    });
    process.stdout.write(String(grand.pid) + "\\n");
    setInterval(() => {}, 10000);
  `;
  const parent = spawn(process.execPath, ["-e", script], {
    stdio: ["ignore", "pipe", "ignore"],
    windowsHide: true,
  });
  let grandPid = 0;

  try {
    grandPid = await new Promise<number>((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error("timeout waiting grandchild pid")), 5_000);
      let buf = "";
      parent.stdout.on("data", (chunk: Buffer) => {
        buf += chunk.toString("utf8");
        const nl = buf.indexOf("\n");
        if (nl >= 0) {
          clearTimeout(timer);
          resolve(Number(buf.slice(0, nl).trim()));
        }
      });
      parent.on("error", (err) => {
        clearTimeout(timer);
        reject(err);
      });
    });

    assert.ok(parent.pid && parent.pid > 1);
    assert.ok(Number.isInteger(grandPid) && grandPid > 1);
    assert.equal(isProcessAlive(grandPid), true);

    terminateProcessTree(parent.pid, { graceMs: 150 });
    assert.equal(await waitForExit(parent.pid, 5_000), true, "parent process should exit");
    assert.equal(await waitForExit(grandPid, 5_000), true, "grandchild process should exit");
  } finally {
    if (parent.pid) {
      try { terminateProcessTree(parent.pid, { graceMs: 0 }); } catch { /* ignore */ }
    }
    if (grandPid > 1) {
      try { process.kill(grandPid, "SIGKILL"); } catch { /* ignore */ }
    }
  }
});
