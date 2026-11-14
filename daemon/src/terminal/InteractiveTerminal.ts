import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";

export interface InteractiveTerminalEvents {
  readonly onOutput: (data: string) => void;
  readonly onExit: (code: number | null, signal: string | null) => void;
}

/**
 * A small PTY bridge built on util-linux `script(1)`.
 * This avoids native node-pty rebuilds while preserving a real interactive shell.
 */
export class InteractiveTerminal {
  private proc: ChildProcessWithoutNullStreams | null = null;
  private stopped = false;
  private readonly cwd: string;
  private readonly events: InteractiveTerminalEvents;

  constructor(cwd: string, events: InteractiveTerminalEvents) {
    this.cwd = cwd;
    this.events = events;
  }
  start(): void {
    if (this.proc || this.stopped) return;
    const cwd = fs.existsSync(this.cwd) ? this.cwd : os.homedir();
    const command = "stty cols 100 rows 32; exec /bin/bash --noprofile --norc -i";

    const proc = spawn("/usr/bin/script", ["-q", "-f", "-c", command, "/dev/null"], {
      cwd,
      stdio: ["pipe", "pipe", "pipe"],
      env: {
        ...process.env,
        TERM: "xterm-256color",
        COLORTERM: "truecolor",
        LANG: process.env.LANG || "C.UTF-8",
      },
    });
    this.proc = proc;

    const emit = (chunk: Buffer | string) => {
      if (!this.stopped) this.events.onOutput(chunk.toString());
    };
    proc.stdout.on("data", emit);
    proc.stderr.on("data", emit);

    proc.on("error", (err) => {
      if (!this.stopped) {
        this.events.onOutput(`\r\n[终端启动失败] ${err.message}\r\n`);
      }
    });

    proc.on("exit", (code, signal) => {
      if (this.stopped) return;
      this.stopped = true;
      this.proc = null;
      this.events.onExit(code, signal);
    });
  }

  write(data: string): void {
    if (this.stopped || !this.proc?.stdin.writable) return;
    this.proc.stdin.write(data);
  }

  stop(): void {
    if (this.stopped) return;
    this.stopped = true;
    const proc = this.proc;
    this.proc = null;
    if (!proc) return;
    try {
      proc.stdin.end("exit\n");
    } catch {
      // already closed
    }
    setTimeout(() => {
      if (!proc.killed) proc.kill("SIGTERM");
    }, 500);
  }
}
