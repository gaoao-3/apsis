import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  BarChart3,
  CalendarClock,
  CircleDot,
  GitPullRequest,
  KeyRound,
  LogOut,
  MessageSquareText,
  Moon,
  Settings,
  Sun,
  Wifi,
  WifiOff,
  X,
} from "lucide-react";
import { ApiError, ApsisApiClient } from "./lib/api";
import { ApsisWsClient, type DaemonWsEvent, type WsConnectionStatus } from "./lib/ws";
import type {
  BootstrapResponse,
  ContextStats,
  LiveStreamState,
  PendingUiRequest,
  QueuedMessageRecord,
  SavedSessionCreds,
  ThreadDetail,
  ThreadMessage,
  ThreadSummary,
  TodoItem,
} from "./types/api";
import { AutomationView, type AutomationTab } from "./components/AutomationView";
import { ChatStage } from "./components/ChatStage";
import { IssuesView } from "./components/IssuesView";
import { PairingGate } from "./components/PairingGate";
import { PullRequestsView } from "./components/PullRequestsView";
import { SettingsView } from "./components/SettingsView";
import { Sidebar } from "./components/Sidebar";
import type { TerminalChunkEvent, TerminalStateEvent } from "./components/TerminalPane";
import { UsageView } from "./components/UsageView";
import { WorkspaceInspector, type InspectorTab } from "./components/WorkspaceInspector";

const CREDS_STORAGE_KEY = "apsis.web.creds.v1";
const THEME_STORAGE_KEY = "apsis.web.theme.v1";

type MainView = "chat" | "pulls" | "issues" | "usage" | "automation" | "settings";

function loadSavedCreds(): SavedSessionCreds | null {
  try {
    const raw = localStorage.getItem(CREDS_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as SavedSessionCreds;
    if (parsed?.token) return parsed;
  } catch {
    // ignore
  }
  return null;
}

function loadTheme(): "dark" | "light" {
  try {
    const saved = localStorage.getItem(THEME_STORAGE_KEY);
    if (saved === "light" || saved === "dark") return saved;
  } catch {
    // ignore
  }
  return window.matchMedia?.("(prefers-color-scheme: light)").matches ? "light" : "dark";
}

export function App() {
  const [creds, setCreds] = useState<SavedSessionCreds | null>(() => loadSavedCreds());
  const [theme, setTheme] = useState<"dark" | "light">(() => loadTheme());
  const [mainView, setMainView] = useState<MainView>("chat");
  const [automationTab, setAutomationTab] = useState<AutomationTab>("schedules");
  const [mobileSidebarOpen, setMobileSidebarOpen] = useState(false);
  const [wsStatus, setWsStatus] = useState<WsConnectionStatus>("disconnected");
  const [bootstrap, setBootstrap] = useState<BootstrapResponse | null>(null);
  const [archivedThreads, setArchivedThreads] = useState<ThreadSummary[]>([]);
  const [activeThreadId, setActiveThreadId] = useState<string | null>(null);
  const [threadDetail, setThreadDetail] = useState<ThreadDetail | null>(null);
  const [loadingThread, setLoadingThread] = useState(false);
  const [queue, setQueue] = useState<QueuedMessageRecord[]>([]);
  const [inspectorOpen, setInspectorOpen] = useState(
    () => typeof window !== "undefined" && window.innerWidth >= 1024,
  );
  useEffect(() => {
    if (typeof window === "undefined" || !window.matchMedia) return;
    const mq = window.matchMedia("(min-width: 1024px)");
    const onChange = (ev: MediaQueryListEvent) => {
      if (!ev.matches) setInspectorOpen(false);
    };
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);
  const [inspectorTab, setInspectorTab] = useState<InspectorTab>("files");
  const [selectedArtifactId, setSelectedArtifactId] = useState<string | null>(null);
  const [draftInsertText, setDraftInsertText] = useState<string | null>(null);
  const [pairDialog, setPairDialog] = useState<{ code: string; pairLink: string; expiresAt: string } | null>(null);

  const wsRef = useRef<ApsisWsClient | null>(null);
  const activeThreadIdRef = useRef<string | null>(null);
  activeThreadIdRef.current = activeThreadId;

  const termOutputListeners = useRef(new Set<(ev: TerminalChunkEvent) => void>());
  const termStateListeners = useRef(new Set<(ev: TerminalStateEvent) => void>());

  const subscribeTerminalOutput = useCallback((cb: (ev: TerminalChunkEvent) => void) => {
    termOutputListeners.current.add(cb);
    return () => {
      termOutputListeners.current.delete(cb);
    };
  }, []);

  const subscribeTerminalState = useCallback((cb: (ev: TerminalStateEvent) => void) => {
    termStateListeners.current.add(cb);
    return () => {
      termStateListeners.current.delete(cb);
    };
  }, []);

  useEffect(() => {
    const root = document.documentElement;
    root.classList.remove("dark", "light");
    root.classList.add(theme);
    try {
      localStorage.setItem(THEME_STORAGE_KEY, theme);
    } catch {
      // ignore
    }
  }, [theme]);

  const api = useMemo(() => (creds ? new ApsisApiClient(creds) : null), [creds]);

  const handleDisconnect = useCallback(() => {
    wsRef.current?.close();
    wsRef.current = null;
    try {
      localStorage.removeItem(CREDS_STORAGE_KEY);
    } catch {
      // ignore
    }
    setCreds(null);
    setBootstrap(null);
    setActiveThreadId(null);
    setThreadDetail(null);
  }, []);

  const fetchBootstrap = useCallback(
    async (includeArchived = false) => {
      if (!api) return;
      try {
        const res = await api.bootstrap(includeArchived);
        if (includeArchived) {
          setArchivedThreads(res.threads.filter((t) => Boolean(t.archivedAt)));
          setBootstrap((prev) => ({
            ...res,
            threads: res.threads.filter((t) => !t.archivedAt),
            ...(prev ? {} : {}),
          }));
        } else {
          setBootstrap(res);
        }
      } catch (err) {
        if (err instanceof ApiError && err.status === 401) {
          handleDisconnect();
        }
      }
    },
    [api, handleDisconnect],
  );

  const loadThreadDetail = useCallback(
    async (tid: string) => {
      if (!api) return;
      setLoadingThread(true);
      try {
        const [detail, q] = await Promise.all([
          api.getThread(tid, 80),
          api.getQueue(tid).catch(() => ({ items: [] })),
        ]);
        if (activeThreadIdRef.current === tid) {
          setThreadDetail(detail);
          setQueue(q.items);
        }
      } finally {
        setLoadingThread(false);
      }
    },
    [api],
  );

  // Initial bootstrap + WebSocket setup
  useEffect(() => {
    if (!creds || !api) return;
    void fetchBootstrap(false);

    const handleWsEvent = (ev: DaemonWsEvent) => {
      const p = (ev.payload ?? {}) as Record<string, unknown>;
      switch (ev.type) {
        case "shell.snapshot": {
          const threads = Array.isArray(p.threads) ? (p.threads as ThreadSummary[]) : null;
          if (threads) {
            setBootstrap((prev) => (prev ? { ...prev, threads } : prev));
            const curId = activeThreadIdRef.current;
            if (curId) {
              const matched = threads.find((t) => t.id === curId);
              if (matched) {
                setThreadDetail((prev) => (prev && prev.thread.id === curId ? { ...prev, thread: matched } : prev));
              }
            }
          }
          break;
        }
        case "projects.updated": {
          void fetchBootstrap(false);
          break;
        }
        case "thread.updated": {
          const updated = (p.thread ?? p) as ThreadSummary;
          if (!updated?.id) break;
          setBootstrap((prev) => {
            if (!prev) return prev;
            const exists = prev.threads.some((t) => t.id === updated.id);
            const nextThreads = exists
              ? prev.threads.map((t) => (t.id === updated.id ? updated : t))
              : [updated, ...prev.threads];
            return { ...prev, threads: nextThreads.filter((t) => !t.archivedAt) };
          });
          if (activeThreadIdRef.current === updated.id) {
            setThreadDetail((prev) => (prev ? { ...prev, thread: updated } : prev));
          }
          break;
        }
        case "stream.delta": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          if (!tid || tid !== activeThreadIdRef.current) break;
          const live = (p.liveStream ?? null) as LiveStreamState | null;
          setThreadDetail((prev) => (prev && prev.thread.id === tid ? { ...prev, liveStream: live } : prev));
          break;
        }
        case "message.committed": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const msg = p.message as ThreadMessage | undefined;
          if (!tid || !msg || tid !== activeThreadIdRef.current) break;
          setThreadDetail((prev) => {
            if (!prev || prev.thread.id !== tid) return prev;
            const exists = prev.messages.some((m) => m.id === msg.id);
            const nextMsgs = exists
              ? prev.messages.map((m) => (m.id === msg.id ? msg : m))
              : [...prev.messages, msg];
            return { ...prev, messages: nextMsgs };
          });
          break;
        }
        case "todos.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const todos = Array.isArray(p.todos) ? (p.todos as TodoItem[]) : null;
          if (!tid || !todos || tid !== activeThreadIdRef.current) break;
          setThreadDetail((prev) => (prev && prev.thread.id === tid ? { ...prev, todos } : prev));
          break;
        }
        case "context.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const stats = p.contextStats as ContextStats | undefined;
          if (!tid || !stats || tid !== activeThreadIdRef.current) break;
          setThreadDetail((prev) => (prev && prev.thread.id === tid ? { ...prev, contextStats: stats } : prev));
          break;
        }
        case "ui.request": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const req = (p.request ?? null) as PendingUiRequest | null;
          if (!tid || tid !== activeThreadIdRef.current) break;
          setThreadDetail((prev) =>
            prev && prev.thread.id === tid
              ? { ...prev, thread: { ...prev.thread, pendingRequest: req } }
              : prev,
          );
          break;
        }
        case "thread.queue.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const items = Array.isArray(p.items) ? (p.items as QueuedMessageRecord[]) : null;
          if (tid && items && tid === activeThreadIdRef.current) {
            setQueue(items);
          }
          break;
        }
        case "thread.reset": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          if (tid && tid === activeThreadIdRef.current) {
            void loadThreadDetail(tid);
          }
          break;
        }
        case "terminal.output": {
          const evOut: TerminalChunkEvent = {
            threadId: String(p.threadId ?? ""),
            chunk: String(p.chunk ?? ""),
            seq: Number(p.seq ?? 0),
          };
          for (const cb of termOutputListeners.current) cb(evOut);
          break;
        }
        case "terminal.state": {
          const evSt: TerminalStateEvent = {
            threadId: String(p.threadId ?? ""),
            running: Boolean(p.running),
            exitCode: typeof p.exitCode === "number" ? p.exitCode : null,
          };
          for (const cb of termStateListeners.current) cb(evSt);
          break;
        }
      }
    };

    const ws = new ApsisWsClient({
      baseUrl: creds.baseUrl,
      token: creds.token,
      onEvent: handleWsEvent,
      onStatus: setWsStatus,
    });
    wsRef.current = ws;
    ws.connect();

    return () => {
      ws.close();
      wsRef.current = null;
    };
  }, [creds, api, fetchBootstrap, loadThreadDetail]);

  // Subscribe WS & fetch detail when activeThreadId changes
  useEffect(() => {
    wsRef.current?.setSubscribedThread(activeThreadId);
    if (!activeThreadId) {
      setThreadDetail(null);
      setQueue([]);
      return;
    }
    void loadThreadDetail(activeThreadId);
  }, [activeThreadId, loadThreadDetail]);

  async function handleQuickCreateAndSend(prompt: string, projectId?: string | null, createWorktree = false, title?: string) {
    if (!api) return;
    const defaultCh =
      bootstrap?.channels.find((c) => c.enabled && c.isDefault) ||
      bootstrap?.channels.find((c) => c.enabled) ||
      bootstrap?.channels[0];
    const created = await api.createThread({
      projectId: projectId ?? null,
      title: title || prompt.slice(0, 36),
      engine: defaultCh?.driver || "pi",
      channelId: defaultCh?.id || null,
      provider: defaultCh?.config.defaultProvider ?? null,
      modelId: defaultCh?.config.defaultModelId ?? null,
      createWorktree,
    });
    setMainView("chat");
    setActiveThreadId(created.thread.id);
    await fetchBootstrap(false);
    await api.sendMessage(created.thread.id, { text: prompt, mode: "auto" });
  }

  if (!creds || !api) {
    return (
      <PairingGate
        onConnected={(next) => {
          try {
            localStorage.setItem(CREDS_STORAGE_KEY, JSON.stringify(next));
          } catch {
            // ignore
          }
          setCreds(next);
        }}
      />
    );
  }

  const activeThread = threadDetail?.thread ?? bootstrap?.threads.find((t) => t.id === activeThreadId) ?? null;
  const showMobileBottomBar = !(mainView === "chat" && activeThreadId !== null);

  return (
    <div className="flex h-dvh w-full flex-col overflow-hidden bg-[var(--bg-canvas)] text-[var(--fg-primary)] md:flex-row">
      {/* Desktop Far-left Activity Rail */}
      <nav className="hidden w-[54px] shrink-0 flex-col items-center justify-between border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] py-3 md:flex">
        <div className="flex flex-col items-center gap-2">
          <button
            type="button"
            onClick={() => {
              setMainView("chat");
              setActiveThreadId(null);
            }}
            title="Apsis 首页"
            className="mb-2 flex h-9 w-9 items-center justify-center rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] shadow-xs transition hover:border-[var(--accent-border)]"
          >
            <img src="/apsis-icon.svg" alt="Apsis" className="h-5 w-5" />
          </button>

          {(
            [
              ["chat", "工作台对话", MessageSquareText],
              ["pulls", "PR 审阅收件箱", GitPullRequest],
              ["issues", "Issues 收件箱", CircleDot],
              ["usage", "用量与成本看板", BarChart3],
              ["automation", "定时任务与外部会话接力", CalendarClock],
              ["settings", "控制中心与设置", Settings],
            ] as const
          ).map(([id, label, Icon]) => (
            <button
              key={id}
              type="button"
              title={label}
              onClick={() => setMainView(id)}
              className={`flex h-9 w-9 items-center justify-center rounded-xl transition ${
                mainView === id
                  ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                  : "text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              }`}
            >
              <Icon className="h-4 w-4" />
            </button>
          ))}
        </div>

        <div className="flex flex-col items-center gap-2">
          <div
            title={
              wsStatus === "connected"
                ? "WebSocket 实时连接正常"
                : wsStatus === "connecting"
                  ? "正在重连…"
                  : "连接已断开"
            }
            className="flex h-8 w-8 items-center justify-center rounded-xl"
          >
            {wsStatus === "connected" ? (
              <Wifi className="h-4 w-4 text-[var(--success)]" />
            ) : (
              <WifiOff className="h-4 w-4 text-[var(--warning)]" />
            )}
          </div>

          <button
            type="button"
            title="生成新设备配对码"
            onClick={() => {
              void api.createPairingCode("Apsis Web / 移动设备").then((res) => {
                setPairDialog({ code: res.code, pairLink: res.pairLink, expiresAt: res.expiresAt });
              });
            }}
            className="flex h-9 w-9 items-center justify-center rounded-xl text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <KeyRound className="h-4 w-4" />
          </button>

          <button
            type="button"
            title={theme === "dark" ? "切换浅色「精工墨纸 · 宣」" : "切换深色「精工墨纸 · 暗」"}
            onClick={() => setTheme((t) => (t === "dark" ? "light" : "dark"))}
            className="flex h-9 w-9 items-center justify-center rounded-xl text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            {theme === "dark" ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
          </button>

          <button
            type="button"
            title="退出当前宿主机连接"
            onClick={() => {
              if (window.confirm("确认退出当前宿主机连接？")) handleDisconnect();
            }}
            className="flex h-9 w-9 items-center justify-center rounded-xl text-[var(--fg-muted)] transition hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
          >
            <LogOut className="h-4 w-4" />
          </button>
        </div>
      </nav>

      {/* Main Content Area */}
      <div className="flex min-h-0 min-w-0 flex-1 overflow-hidden">
      {mainView === "chat" && (
        <>
          <Sidebar
            api={api}
            hostname={bootstrap?.hostname || creds.hostname || ""}
            projects={bootstrap?.projects ?? []}
            threads={bootstrap?.threads ?? []}
            archivedThreads={archivedThreads}
            channels={bootstrap?.channels ?? []}
            models={bootstrap?.models ?? []}
            activeThreadId={activeThreadId}
            mobileOpen={mobileSidebarOpen}
            onCloseMobile={() => setMobileSidebarOpen(false)}
            mobileFooter={
              <div className="space-y-2.5">
                <div className="grid grid-cols-3 gap-1">
                  {(
                    [
                      ["chat", "对话", MessageSquareText],
                      ["pulls", "PR", GitPullRequest],
                      ["issues", "Issues", CircleDot],
                      ["usage", "用量", BarChart3],
                      ["automation", "定时/接力", CalendarClock],
                      ["settings", "设置", Settings],
                    ] as const
                  ).map(([id, label, Icon]) => (
                    <button
                      key={id}
                      type="button"
                      onClick={() => {
                        setMainView(id);
                        setMobileSidebarOpen(false);
                      }}
                      className={`flex flex-col items-center gap-0.5 rounded-xl py-1.5 text-[10.5px] font-medium ${
                        mainView === id
                          ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "text-[var(--fg-muted)]"
                      }`}
                    >
                      <Icon className="h-3.5 w-3.5" />
                      {label}
                    </button>
                  ))}
                </div>
                <div className="flex items-center justify-between gap-1 text-[11px] text-[var(--fg-muted)]">
                  <span className="inline-flex items-center gap-1.5">
                    {wsStatus === "connected" ? (
                      <Wifi className="h-3.5 w-3.5 text-[var(--success)]" />
                    ) : (
                      <WifiOff className="h-3.5 w-3.5 text-[var(--warning)]" />
                    )}
                    {wsStatus === "connected" ? "实时在线" : "重连中"}
                  </span>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      title="生成配对码"
                      onClick={() => {
                        setMobileSidebarOpen(false);
                        void api.createPairingCode("Apsis Web / 移动设备").then((res) => {
                          setPairDialog({ code: res.code, pairLink: res.pairLink, expiresAt: res.expiresAt });
                        });
                      }}
                      className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)]"
                    >
                      <KeyRound className="h-3.5 w-3.5" />
                    </button>
                    <button
                      type="button"
                      title="切换深浅色"
                      onClick={() => setTheme((t) => (t === "dark" ? "light" : "dark"))}
                      className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)]"
                    >
                      {theme === "dark" ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
                    </button>
                    <button
                      type="button"
                      title="断开连接"
                      onClick={() => {
                        if (window.confirm("确认退出当前宿主机连接？")) handleDisconnect();
                      }}
                      className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--danger)]"
                    >
                      <LogOut className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>
              </div>
            }
            onSelectThread={(tid) => setActiveThreadId(tid)}
            onGoHome={() => setActiveThreadId(null)}
            onOpenImport={() => {
              setAutomationTab("import");
              setMainView("automation");
              setMobileSidebarOpen(false);
            }}
            onThreadCreated={(t) => {
              setActiveThreadId(t.id);
              void fetchBootstrap(false);
            }}
            onRefreshBootstrap={(inc) => void fetchBootstrap(inc)}
            onPatchThread={async (tid, patch) => {
              await api.patchThread(tid, patch);
              await fetchBootstrap(Boolean(patch.archived === false));
            }}
            onDeleteThread={async (tid) => {
              await api.deleteThread(tid);
              if (activeThreadId === tid) setActiveThreadId(null);
              await fetchBootstrap(false);
            }}
          />

          <ChatStage
            api={api}
            hostname={bootstrap?.hostname || creds.hostname || ""}
            detail={threadDetail}
            loading={loadingThread}
            projects={bootstrap?.projects ?? []}
            threads={bootstrap?.threads ?? []}
            channels={bootstrap?.channels ?? []}
            models={bootstrap?.models ?? []}
            harnessModels={bootstrap?.harnessModels}
            commands={bootstrap?.commands ?? []}
            agyCommands={bootstrap?.agyCommands ?? []}
            queue={queue}
            inspectorOpen={inspectorOpen}
            draftInsertText={draftInsertText}
            onDraftInsertConsumed={() => setDraftInsertText(null)}
            onOpenMobileMenu={() => setMobileSidebarOpen(true)}
            onToggleInspector={() => setInspectorOpen((v) => !v)}
            onOpenArtifact={(artId) => {
              setInspectorOpen(true);
              setInspectorTab("artifacts");
              setSelectedArtifactId(artId);
            }}
            onSelectThread={(tid) => setActiveThreadId(tid)}
            onQuickCreateThread={(prompt, pid) => handleQuickCreateAndSend(prompt, pid)}
            onReloadThread={async () => {
              if (activeThreadId) await loadThreadDetail(activeThreadId);
            }}
            onLoadOlder={async () => {
              if (!activeThreadId || !threadDetail || threadDetail.messages.length === 0) return;
              const oldest = threadDetail.messages[0];
              const older = await api.getOlderMessages(activeThreadId, oldest.createdAt, oldest.id, 60);
              setThreadDetail((prev) =>
                prev && prev.thread.id === activeThreadId
                  ? {
                      ...prev,
                      messages: [...older.messages, ...prev.messages],
                      hasMoreHistory: older.hasMoreHistory,
                    }
                  : prev,
              );
            }}
          />

          {inspectorOpen && activeThread && (
            <WorkspaceInspector
              api={api}
              threadId={activeThread.id}
              workspaceCwd={activeThread.worktreePath || activeThread.cwd}
              theme={theme}
              activeTab={inspectorTab}
              selectedArtifactId={selectedArtifactId}
              onChangeTab={setInspectorTab}
              onSelectArtifact={setSelectedArtifactId}
              onInsertReference={(txt) => setDraftInsertText(txt)}
              onClose={() => setInspectorOpen(false)}
              subscribeTerminalOutput={subscribeTerminalOutput}
              subscribeTerminalState={subscribeTerminalState}
            />
          )}
        </>
      )}

      {mainView === "pulls" && (
        <PullRequestsView
          api={api}
          onHandoffToAgent={(pid, title, prompt) => handleQuickCreateAndSend(prompt, pid, false, title)}
        />
      )}

      {mainView === "issues" && (
        <IssuesView
          api={api}
          projects={bootstrap?.projects ?? []}
          onHandoffIssue={(pid, title, prompt) => handleQuickCreateAndSend(prompt, pid, true, title)}
        />
      )}

      {mainView === "usage" && (
        <UsageView
          api={api}
          onOpenThread={(tid) => {
            setMainView("chat");
            setActiveThreadId(tid);
          }}
        />
      )}

      {mainView === "automation" && (
        <AutomationView
          api={api}
          projects={bootstrap?.projects ?? []}
          homeDir={bootstrap?.homeDir}
          initialTab={automationTab}
          onOpenThread={(tid) => {
            setMainView("chat");
            setActiveThreadId(tid);
          }}
          onRefreshBootstrap={() => void fetchBootstrap(false)}
        />
      )}

      {mainView === "settings" && (
        <SettingsView
          api={api}
          channels={bootstrap?.channels ?? []}
          onChannelsUpdated={(nextChannels) =>
            setBootstrap((prev) => (prev ? { ...prev, channels: nextChannels } : prev))
          }
          onRefreshBootstrap={() => void fetchBootstrap(false)}
        />
      )}
      </div>

      {/* Mobile Bottom Navigation Bar */}
      {showMobileBottomBar && (
        <nav className="luminous-glass safe-bottom flex shrink-0 items-center justify-around border-x-0 border-b-0 px-1.5 pt-1.5 pb-[max(0.45rem,env(safe-area-inset-bottom))] md:hidden">
          {(
            [
              ["chat", "对话", MessageSquareText],
              ["pulls", "PR", GitPullRequest],
              ["issues", "Issues", CircleDot],
              ["usage", "用量", BarChart3],
              ["settings", "设置", Settings],
            ] as const
          ).map(([id, label, Icon]) => (
            <button
              key={id}
              type="button"
              onClick={() => setMainView(id)}
              className={`flex min-w-[54px] flex-col items-center gap-0.5 rounded-xl px-2 py-1 text-[10.5px] font-medium transition ${
                mainView === id ? "text-[var(--accent)]" : "text-[var(--fg-muted)]"
              }`}
            >
              <Icon className="h-4 w-4" />
              <span>{label}</span>
            </button>
          ))}
        </nav>
      )}

      {pairDialog && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
          onClick={() => setPairDialog(null)}
        >
          <div
            className="luminous-glass animate-bloom w-full max-w-md space-y-3 rounded-2xl p-5 text-xs shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-semibold">一次性配对凭证（30 分钟有效）</h3>
              <button type="button" onClick={() => setPairDialog(null)} className="text-[var(--fg-muted)]">
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] p-3 text-center font-mono-tabular text-xl font-bold tracking-widest text-[var(--accent)] select-all">
              {pairDialog.code}
            </div>
            <div className="space-y-1">
              <div className="text-[var(--fg-muted)]">配对深链：</div>
              <code className="block break-all rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)] p-2.5 font-mono-tabular text-[11px] select-all">
                {pairDialog.pairLink}
              </code>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
