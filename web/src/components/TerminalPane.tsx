import { useCallback, useEffect, useRef, useState } from "react";
import { FitAddon } from "@xterm/addon-fit";
import { Terminal, type ITheme } from "@xterm/xterm";
import "@xterm/xterm/css/xterm.css";
import { Check, ClipboardPaste, Copy, Play, Power, RotateCcw, Square, Trash2 } from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { copyTextToClipboard } from "../lib/format";
import { appPrompt } from "./AppDialog";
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
  visible?: boolean;
  subscribeTerminalOutput: (cb: (ev: TerminalChunkEvent) => void) => () => void;
  subscribeTerminalState: (cb: (ev: TerminalStateEvent) => void) => () => void;
}

function buildXtermTheme(theme: "dark" | "light"): ITheme {
  return theme === "dark"
    ? {
        background: "#111319",
        foreground: "#eeece8",
        cursor: "#d86d37",
        selectionBackground: "rgba(216, 109, 55, 0.30)",
      }
    : {
        background: "#eeebe3",
        foreground: "#171614",
        cursor: "#b44a19",
        selectionBackground: "rgba(180, 74, 25, 0.22)",
      };
}

const VIRTUAL_KEYS: ReadonlyArray<{ label: string; title: string; seq: string }> = [
  { label: "Esc", title: "Escape", seq: "\x1b" },
  { label: "Tab", title: "Tab 补全", seq: "\t" },
  { label: "↑", title: "上箭头（历史命令）", seq: "\x1b[A" },
  { label: "↓", title: "下箭头", seq: "\x1b[B" },
  { label: "←", title: "左箭头", seq: "\x1b[D" },
  { label: "→", title: "右箭头", seq: "\x1b[C" },
  { label: "|", title: "管道符 |", seq: "|" },
  { label: "/", title: "斜杠 /", seq: "/" },
  { label: "~", title: "家目录 ~", seq: "~" },
  { label: "Ctrl+D", title: "EOF / 退出子 Shell", seq: "\x04" },
  { label: "Ctrl+L", title: "清屏 (Ctrl+L)", seq: "\x0c" },
];

export function TerminalPane({
  api,
  threadId,
  theme,
  visible = true,
  subscribeTerminalOutput,
  subscribeTerminalState,
}: TerminalPaneProps) {
  const hostRef = useRef<HTMLDivElement | null>(null);
  const termRef = useRef<Terminal | null>(null);
  const fitRef = useRef<FitAddon | null>(null);
  const lastSeqRef = useRef(0);
  const lastSentSizeRef = useRef<{ cols: number; rows: number } | null>(null);
  const themeRef = useRef(theme);
  themeRef.current = theme;
  const ctrlArmedRef = useRef(false);

  const [running, setRunning] = useState(false);
  const [closedPty, setClosedPty] = useState(false);
  const [exitCode, setExitCode] = useState<number | null>(null);
  const [actions, setActions] = useState<ProjectActionItem[]>([]);
  const [ctrlArmed, setCtrlArmed] = useState(false);
  const [fontSize, setFontSize] = useState<number>(() =>
    typeof window !== "undefined" && window.innerWidth < 640 ? 11 : 12.5,
  );
  const fontSizeRef = useRef(fontSize);
  fontSizeRef.current = fontSize;
  const [copiedNotice, setCopiedNotice] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const sendRawInput = useCallback(
    (data: string) => {
      if (!data) return;
      void api.sendTerminalInput(threadId, data).catch(() => null);
    },
    [api, threadId],
  );

  useEffect(() => {
    api
      .getProjectActions(threadId)
      .then((res) => setActions(res.actions.slice(0, 8)))
      .catch(() => setActions([]));
  }, [api, threadId]);

  // Update xterm colors IN-PLACE on theme change without disposing or reconnecting PTY
  useEffect(() => {
    const term = termRef.current;
    if (!term) return;
    term.options.theme = buildXtermTheme(theme);
  }, [theme]);

  // Update xterm fontSize IN-PLACE and refit PTY cols/rows cleanly
  useEffect(() => {
    const term = termRef.current;
    const fit = fitRef.current;
    const container = hostRef.current;
    if (!term || !fit || !container) return;
    term.options.fontSize = fontSize;
    if (container.clientWidth === 0 || container.clientHeight === 0) return;
    const timer = window.setTimeout(() => {
      try {
        fit.fit();
        const cols = term.cols;
        const rows = term.rows;
        const prev = lastSentSizeRef.current;
        if (!prev || prev.cols !== cols || prev.rows !== rows) {
          lastSentSizeRef.current = { cols, rows };
          void api.resizeTerminal(threadId, cols, rows).catch(() => null);
        }
      } catch {
        // ignore
      }
    }, 30);
    return () => window.clearTimeout(timer);
  }, [fontSize, api, threadId]);

  // Refit & refocus cleanly when switching back to this keep-alive tab
  useEffect(() => {
    if (!visible) return;
    const container = hostRef.current;
    const fit = fitRef.current;
    const term = termRef.current;
    if (!container || !fit || !term) return;
    if (container.clientWidth === 0 || container.clientHeight === 0) return;
    const timer = window.setTimeout(() => {
      try {
        fit.fit();
        const cols = term.cols;
        const rows = term.rows;
        const prev = lastSentSizeRef.current;
        if (!prev || prev.cols !== cols || prev.rows !== rows) {
          lastSentSizeRef.current = { cols, rows };
          void api.resizeTerminal(threadId, cols, rows).catch(() => null);
        }
      } catch {
        // ignore
      }
    }, 30);
    return () => window.clearTimeout(timer);
  }, [visible, api, threadId]);

  useEffect(() => {
    const container = hostRef.current;
    if (!container) return;

    const term = new Terminal({
      cursorBlink: true,
      fontSize: fontSizeRef.current,
      lineHeight: 1.32,
      fontFamily: '"JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace',
      theme: buildXtermTheme(themeRef.current),
    });
    const fitAddon = new FitAddon();
    term.loadAddon(fitAddon);
    term.open(container);
    if (container.clientWidth > 0 && container.clientHeight > 0) {
      fitAddon.fit();
    }

    termRef.current = term;
    fitRef.current = fitAddon;
    lastSeqRef.current = 0;
    lastSentSizeRef.current = { cols: term.cols || 88, rows: term.rows || 26 };

    // Copy/Paste keyboard shortcuts (Ctrl/Cmd+Shift+C, Ctrl/Cmd+C when selecting, Ctrl/Cmd+V)
    term.attachCustomKeyEventHandler((ev) => {
      if (ev.type !== "keydown") return true;
      const mod = ev.ctrlKey || ev.metaKey;
      const key = ev.key.toLowerCase();
      if (mod && key === "c" && (ev.shiftKey || term.hasSelection())) {
        const sel = term.getSelection();
        if (sel) {
          ev.preventDefault();
          void copyTextToClipboard(sel).then((ok) => {
            if (ok) {
              setCopiedNotice(true);
              window.setTimeout(() => setCopiedNotice(false), 1100);
            }
          });
          return false;
        }
      }
      if (mod && key === "v" && (ev.shiftKey || ev.metaKey)) {
        if (navigator.clipboard?.readText) {
          ev.preventDefault();
          void navigator.clipboard
            .readText()
            .then((txt) => {
              if (txt) sendRawInput(txt);
            })
            .catch(() => null);
          return false;
        }
      }
      return true;
    });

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
      let payload = data;
      if (ctrlArmedRef.current && data.length === 1) {
        const code = data.toUpperCase().charCodeAt(0);
        if (code >= 65 && code <= 90) {
          payload = String.fromCharCode(code - 64);
        }
        ctrlArmedRef.current = false;
        setCtrlArmed(false);
      }
      inputQueue += payload;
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
      if (ev.running) setClosedPty(false);
    });

    let active = true;
    const openShell = async (restart = false) => {
      attaching = true;
      pendingChunks.length = 0;
      setError(null);
      setClosedPty(false);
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

    // Debounced ResizeObserver (100ms) + skip zero-size (hidden tab) & duplicate sizes
    let resizeTimer: number | null = null;
    const resizeObserver = new ResizeObserver(() => {
      if (!fitRef.current || !termRef.current) return;
      if (container.clientWidth === 0 || container.clientHeight === 0) return;
      if (resizeTimer !== null) window.clearTimeout(resizeTimer);
      resizeTimer = window.setTimeout(() => {
        resizeTimer = null;
        if (!fitRef.current || !termRef.current) return;
        if (container.clientWidth === 0 || container.clientHeight === 0) return;
        try {
          fitRef.current.fit();
          const cols = termRef.current.cols;
          const rows = termRef.current.rows;
          const prev = lastSentSizeRef.current;
          if (!prev || prev.cols !== cols || prev.rows !== rows) {
            lastSentSizeRef.current = { cols, rows };
            void api.resizeTerminal(threadId, cols, rows).catch(() => null);
          }
        } catch {
          // ignore resize during unmount
        }
      }, 100);
    });
    resizeObserver.observe(container);

    return () => {
      active = false;
      if (flushTimer !== null) window.clearTimeout(flushTimer);
      if (resizeTimer !== null) window.clearTimeout(resizeTimer);
      resizeObserver.disconnect();
      unsubOut();
      unsubState();
      dataDisposable.dispose();
      term.dispose();
      termRef.current = null;
      fitRef.current = null;
    };
  }, [api, threadId, subscribeTerminalOutput, subscribeTerminalState, sendRawInput]);

  async function handleRestart() {
    setError(null);
    setClosedPty(false);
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

  async function handleClosePty() {
    setError(null);
    try {
      await api.closeTerminal(threadId);
      setRunning(false);
      setClosedPty(true);
      termRef.current?.reset();
    } catch (err) {
      setError(err instanceof Error ? err.message : "关闭 PTY 失败");
    }
  }

  async function handlePasteClick() {
    if (navigator.clipboard?.readText) {
      try {
        const text = await navigator.clipboard.readText();
        if (text) {
          sendRawInput(text);
          termRef.current?.focus();
          return;
        }
      } catch {
        // fall through to manual prompt fallback on non-HTTPS LAN
      }
    }
    const fallback = await appPrompt({
      title: "粘贴到终端",
      message: "当前环境无法直接读取系统剪贴板，请输入或粘贴要发送到终端的文本：",
      placeholder: "粘贴命令或文本…",
      confirmLabel: "发送",
      multiline: true,
    });
    if (fallback) {
      sendRawInput(fallback);
      termRef.current?.focus();
    }
  }

  return (
    <div className="flex h-full flex-col">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3 py-2 text-xs">
        <div className="flex items-center gap-2">
          <span
            className={`h-2 w-2 rounded-full ${running ? "bg-[var(--success)]" : "bg-[var(--fg-muted)]"}`}
          />
          <span className="font-medium text-[var(--fg-primary)]">
            {closedPty
              ? "PTY 已关闭"
              : running
                ? "交互式 PTY 运行中"
                : exitCode !== null
                  ? `已退出 (${exitCode})`
                  : "终端未运行"}
          </span>
        </div>

        <div className="flex items-center gap-1">
          <div className="inline-flex items-center rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[10.5px] font-medium text-[var(--fg-secondary)]">
            <button
              type="button"
              title="缩小终端字号（显示更多列）"
              disabled={fontSize <= 9}
              onClick={() => setFontSize((s) => Math.max(9, Math.round((s - 1) * 2) / 2))}
              className="px-1.5 py-1 hover:text-[var(--fg-primary)] disabled:opacity-35"
            >
              A-
            </button>
            <span className="h-3 w-px bg-[var(--border-subtle)]" />
            <button
              type="button"
              title="放大终端字号"
              disabled={fontSize >= 16}
              onClick={() => setFontSize((s) => Math.min(16, Math.round((s + 1) * 2) / 2))}
              className="px-1.5 py-1 hover:text-[var(--fg-primary)] disabled:opacity-35"
            >
              A+
            </button>
          </div>
          <button
            type="button"
            title="发送 Ctrl+C"
            disabled={closedPty}
            onClick={() => void api.sendTerminalSignal(threadId, "SIGINT")}
            className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--warning)] disabled:opacity-40"
          >
            <Square className="h-3 w-3" />
            Ctrl+C
          </button>
          <button
            type="button"
            title="复制选中文本"
            onClick={() => {
              const sel = termRef.current?.getSelection() || "";
              if (!sel) return;
              void copyTextToClipboard(sel).then((ok) => {
                if (ok) {
                  setCopiedNotice(true);
                  window.setTimeout(() => setCopiedNotice(false), 1100);
                }
              });
            }}
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            {copiedNotice ? <Check className="h-3.5 w-3.5 text-[var(--success)]" /> : <Copy className="h-3.5 w-3.5" />}
          </button>
          <button
            type="button"
            title="粘贴到终端"
            disabled={closedPty}
            onClick={() => void handlePasteClick()}
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-40"
          >
            <ClipboardPaste className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            title="清屏"
            disabled={closedPty}
            onClick={() => {
              termRef.current?.clear();
              void api.clearTerminal(threadId);
            }}
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-40"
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
          <button
            type="button"
            title="关闭并释放宿主机 PTY（释放 8 路并发配额）"
            disabled={closedPty}
            onClick={() => void handleClosePty()}
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:border-[var(--danger)]/40 hover:text-[var(--danger)] disabled:opacity-40"
          >
            <Power className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>

      {actions.length > 0 && !closedPty && (
        <div className="flex items-center gap-1.5 overflow-x-auto border-b border-[var(--border-subtle)] px-3 py-1.5 [scrollbar-width:none]">
          {actions.map((act) => (
            <button
              key={act.id}
              type="button"
              title={act.command}
              onClick={() => {
                sendRawInput(`${act.command}\r`);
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

      <div className="relative min-h-0 flex-1 overflow-hidden">
        <div
          ref={hostRef}
          className="h-full w-full p-2"
          style={{ background: theme === "dark" ? "#111319" : "#eeebe3" }}
        />
        {closedPty && (
          <div className="absolute inset-0 flex flex-col items-center justify-center gap-3 bg-[var(--bg-shell)]/92 p-4 text-center text-xs backdrop-blur-xs">
            <Power className="h-6 w-6 text-[var(--fg-muted)]" />
            <div className="font-medium text-[var(--fg-primary)]">终端 PTY 已关闭并释放宿主机配额</div>
            <button
              type="button"
              onClick={() => void handleRestart()}
              className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 font-medium text-white transition hover:bg-[var(--accent-hover)]"
            >
              <RotateCcw className="h-3.5 w-3.5" />
              重新启动终端
            </button>
          </div>
        )}
      </div>

      {/* Touch & Mobile Virtual Key Bar with horizontal scroll fade hint */}
      {!closedPty && (
        <div className="relative shrink-0 border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]">
          <div className="flex items-center gap-1 overflow-x-auto px-2 py-1.5 pr-7 [scrollbar-width:none]">
            <button
              type="button"
              title="组合键 Ctrl（点亮后再按字母键发送 Ctrl+X）"
              onClick={() => {
                const next = !ctrlArmedRef.current;
                ctrlArmedRef.current = next;
                setCtrlArmed(next);
                termRef.current?.focus();
              }}
              className={`shrink-0 rounded-lg border px-2 py-1 font-mono-tabular text-[11px] font-medium transition ${
                ctrlArmed
                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
              }`}
            >
              Ctrl
            </button>
            {VIRTUAL_KEYS.map((vk) => (
              <button
                key={vk.label}
                type="button"
                title={vk.title}
                onClick={() => {
                  sendRawInput(vk.seq);
                  termRef.current?.focus();
                }}
                className="shrink-0 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 font-mono-tabular text-[11px] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
              >
                {vk.label}
              </button>
            ))}
          </div>
          <div className="pointer-events-none absolute inset-y-0 right-0 w-7 bg-gradient-to-l from-[var(--bg-shell)] to-transparent" />
        </div>
      )}
    </div>
  );
}
