import { useEffect, useRef, useState } from "react";
import { FitAddon } from "@xterm/addon-fit";
import { Terminal } from "@xterm/xterm";
import "@xterm/xterm/css/xterm.css";
import { Play, RotateCcw, Square, Trash2 } from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import type { ProjectActionItem } from "../types/api";

export interface TerminalChunkEvent {
  threadId: string;
  chunk: string;
  seq: number;
}

export interface TerminalStateEvent {
  threadId: string;
  running: boolean;
  exitCode: number | null;
}

interface TerminalPaneProps {
  api: ApsisApiClient;
  threadId: string;
  theme: "dark" | "light";
  subscribeTerminalOutput: (cb: (ev: TerminalChunkEvent) => void) => () => void;
  subscribeTerminalState: (cb: (ev: TerminalStateEvent) => void) => () => void;
}

export function TerminalPane({
  api,
  threadId,
  theme,
  subscribeTerminalOutput,
  subscribeTerminalState,
}: TerminalPaneProps) {
  const hostRef = useRef<HTMLDivElement | null>(null);
  const termRef = useRef<Terminal | null>(null);
  const fitRef = useRef<FitAddon | null>(null);
  const lastSeqRef = useRef(0);

  const [running, setRunning] = useState(false);
  const [exitCode, setExitCode] = useState<number | null>(null);
  const [actions, setActions] = useState<ProjectActionItem[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api
      .getProjectActions(threadId)
      .then((res) => setActions(res.actions.slice(0, 8)))
      .catch(() => setActions([]));
  }, [api, threadId]);

  useEffect(() => {
    const container = hostRef.current;
    if (!container) return;

    const term = new Terminal({
      cursorBlink: true,
      fontSize: 12.5,
      lineHeight: 1.35,
      fontFamily: '"JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace',
      theme:
        theme === "dark"
          ? {
              background: "#111319",
              foreground: "#eeece8",
              cursor: "#e07d4b",
              selectionBackground: "rgba(224, 125, 75, 0.28)",
            }
          : {
              background: "#eeebe3",
              foreground: "#171614",
              cursor: "#b84e1d",
              selectionBackground: "rgba(184, 78, 29, 0.22)",
            },
    });
    const fitAddon = new FitAddon();
    term.loadAddon(fitAddon);
    term.open(container);
    fitAddon.fit();

    termRef.current = term;
    fitRef.current = fitAddon;
    lastSeqRef.current = 0;

    let inputQueue = "";
    let flushTimer: number | null = null;
    const flushInput = () => {
      if (!inputQueue) return;
      const chunk = inputQueue;
      inputQueue = "";
      flushTimer = null;
      void api.sendTerminalInput(threadId, chunk).catch(() => null);
    };

    const dataDisposable = term.onData((data) => {
      inputQueue += data;
      if (flushTimer === null) {
        flushTimer = window.setTimeout(flushInput, 12);
      }
    });

    let attaching = true;
    const pendingChunks: Array<{ seq: number; chunk: string }> = [];

    const unsubOut = subscribeTerminalOutput((ev) => {
      if (ev.threadId !== threadId) return;
      if (attaching) {
        pendingChunks.push({ seq: ev.seq, chunk: ev.chunk });
        if (pendingChunks.length > 500) pendingChunks.shift();
        return;
      }
      if (ev.seq > lastSeqRef.current) {
        lastSeqRef.current = ev.seq;
        term.write(ev.chunk);
      }
    });

    const unsubState = subscribeTerminalState((ev) => {
      if (ev.threadId !== threadId) return;
      setRunning(ev.running);
      setExitCode(ev.exitCode);
    });

    let active = true;
    const openShell = async (restart = false) => {
      attaching = true;
      pendingChunks.length = 0;
      setError(null);
      try {
        const snap = await api.openTerminal(threadId, {
          cols: term.cols || 88,
          rows: term.rows || 26,
          restart,
        });
        if (!active) return;
        setRunning(snap.running);
        setExitCode(snap.exitCode);
        lastSeqRef.current = snap.seq;
        term.reset();
        if (snap.buffer) {
          term.write(snap.buffer);
        }
        attaching = false;
        for (const item of pendingChunks) {
          if (item.seq > lastSeqRef.current) {
            lastSeqRef.current = item.seq;
            term.write(item.chunk);
          }
        }
        pendingChunks.length = 0;
      } catch (err) {
        attaching = false;
        pendingChunks.length = 0;
        if (active) setError(err instanceof Error ? err.message : "启动 PTY 终端失败");
      }
    };

    void openShell(false);

    const resizeObserver = new ResizeObserver(() => {
      if (!fitRef.current || !termRef.current) return;
      try {
        fitRef.current.fit();
        void api.resizeTerminal(threadId, termRef.current.cols, termRef.current.rows).catch(() => null);
      } catch {
        // ignore resize during unmount
      }
    });
    resizeObserver.observe(container);

    return () => {
      active = false;
      if (flushTimer !== null) window.clearTimeout(flushTimer);
      resizeObserver.disconnect();
      unsubOut();
      unsubState();
      dataDisposable.dispose();
      term.dispose();
      termRef.current = null;
      fitRef.current = null;
    };
  }, [api, threadId, theme, subscribeTerminalOutput, subscribeTerminalState]);

  async function handleRestart() {
    setError(null);
    const term = termRef.current;
    try {
      const snap = await api.openTerminal(threadId, {
        cols: term?.cols || 88,
        rows: term?.rows || 26,
        restart: true,
      });
      setRunning(snap.running);
      setExitCode(snap.exitCode);
      lastSeqRef.current = snap.seq;
      term?.reset();
      if (snap.buffer) term?.write(snap.buffer);
      term?.focus();
    } catch (err) {
      setError(err instanceof Error ? err.message : "重启 Shell 失败");
    }
  }

  return (
    <div className="flex h-full flex-col">
      <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3 py-2 text-xs">
        <div className="flex items-center gap-2">
          <span
            className={`h-2 w-2 rounded-full ${running ? "bg-[var(--success)]" : "bg-[var(--fg-muted)]"}`}
          />
          <span className="font-medium text-[var(--fg-primary)]">
            {running ? "交互式 PTY 运行中" : exitCode !== null ? `已退出 (${exitCode})` : "终端未运行"}
          </span>
        </div>

        <div className="flex items-center gap-1">
          <button
            type="button"
            title="发送 Ctrl+C"
            onClick={() => void api.sendTerminalSignal(threadId, "SIGINT")}
            className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--warning)]"
          >
            <Square className="h-3 w-3" />
            Ctrl+C
          </button>
          <button
            type="button"
            title="清屏"
            onClick={() => {
              termRef.current?.clear();
              void api.clearTerminal(threadId);
            }}
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <Trash2 className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            title="重启 Shell"
            onClick={() => void handleRestart()}
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--accent)]"
          >
            <RotateCcw className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>

      {actions.length > 0 && (
        <div className="flex items-center gap-1.5 overflow-x-auto border-b border-[var(--border-subtle)] px-3 py-1.5">
          {actions.map((act) => (
            <button
              key={act.id}
              type="button"
              title={act.command}
              onClick={() => {
                void api.sendTerminalInput(threadId, `${act.command}\r`);
                termRef.current?.focus();
              }}
              className="inline-flex shrink-0 items-center gap-1 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-0.5 text-[11px] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
            >
              <Play className="h-2.5 w-2.5 text-[var(--accent)]" />
              {act.label}
            </button>
          ))}
        </div>
      )}

      {error && (
        <div className="bg-[var(--danger-soft)] px-3 py-1.5 text-xs text-[var(--danger)]">{error}</div>
      )}

      <div
        ref={hostRef}
        className="min-h-0 flex-1 overflow-hidden p-2"
        style={{ background: theme === "dark" ? "#111319" : "#eeebe3" }}
      />
    </div>
  );
}
