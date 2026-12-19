import assert from "node:assert/strict";
import os from "node:os";
import test from "node:test";
import { TerminalService } from "./TerminalService.ts";

async function waitFor(predicate: () => boolean, timeoutMs = process.platform === "win32" ? 15_000 : 4_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (predicate()) return;
    await new Promise((r) => setTimeout(r, 40));
  }
  throw new Error("Timed out waiting for PTY condition");
}

test("TerminalService 启动交互式 PTY、保留状态、流式输出并支持 Ctrl+C 中断长任务", async () => {
  const isWin = process.platform === "win32";
  const events: Array<{ type: string; payload: unknown }> = [];
  const svc = new TerminalService({
    broadcastAll: () => {},
    broadcastThread: (_tid, ev) => {
      events.push(ev);
    },
  });

  try {
    const snap = svc.openOrAttach("t-pty-1", os.tmpdir(), { cols: 90, rows: 28 });
    assert.equal(snap.running, true);
    assert.equal(snap.cols, 90);

    // 执行命令并验证输出与增量 seq（拆分字面量避免匹配到 PTY 输入回显而非真实命令输出）
    const cmd1 = isWin
      ? 'Write-Output ("HELLO_APSIS" + "_PTY")\r'
      : 'echo HELLO_APSIS""_PTY\r';
    assert.equal(svc.writeInput("t-pty-1", cmd1), true);
    await waitFor(() => svc.getSnapshot("t-pty-1").buffer.includes("HELLO_APSIS_PTY"));
    await waitFor(() => events.some((e) => e.type === "terminal.output"));
    const afterEcho = svc.getSnapshot("t-pty-1");
    assert.ok(afterEcho.seq > 0);

    // 验证增量 delta 只返回新内容
    const markSeq = afterEcho.seq;
    const cmd2 = isWin
      ? 'Write-Output ("SECOND_MARKER" + "_42")\r'
      : 'echo SECOND_MARKER""_42\r';
    svc.writeInput("t-pty-1", cmd2);
    await waitFor(() => svc.getSnapshot("t-pty-1", markSeq).delta.includes("SECOND_MARKER_42"));
    const deltaSnap = svc.getSnapshot("t-pty-1", markSeq);
    assert.equal(deltaSnap.fullReset, false);
    assert.ok(!deltaSnap.delta.includes("HELLO_APSIS_PTY"));

    // 启动阻塞命令并用 SIGINT (Ctrl+C) 中断，验证 shell 仍然存活可继续响应
    svc.writeInput("t-pty-1", isWin ? "Start-Sleep -Seconds 30\r" : "sleep 30\r");
    await new Promise((r) => setTimeout(r, isWin ? 500 : 200));
    assert.equal(svc.sendSignal("t-pty-1", "SIGINT"), true);
    await new Promise((r) => setTimeout(r, isWin ? 500 : 200));
    const cmd3 = isWin
      ? 'Write-Output ("ALIVE_AFTER" + "_SIGINT")\r'
      : 'echo ALIVE_AFTER""_SIGINT\r';
    svc.writeInput("t-pty-1", cmd3);
    await waitFor(() => svc.getSnapshot("t-pty-1").buffer.includes("ALIVE_AFTER_SIGINT"));
    assert.equal(svc.getSnapshot("t-pty-1").running, true);

    // 校验 resize 和 clearBuffer
    assert.equal(svc.resize("t-pty-1", 100, 32), true);
    assert.equal(svc.getSnapshot("t-pty-1").cols, 100);
    assert.equal(svc.clearBuffer("t-pty-1"), true);
    assert.equal(svc.getSnapshot("t-pty-1").buffer, "");
  } finally {
    svc.disposeAll();
  }
});
