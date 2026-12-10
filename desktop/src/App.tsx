import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { PanelRight, Plus, Server, Settings } from "lucide-react";
import type {
  BootstrapPayload,
  ContextStats,
  DesktopSettings,
  HostProfile,
  LiveStreamState,
  PendingUiRequest,
  ThinkingLevel,
  ThreadDetail,
  ThreadMessage,
  ThreadSummary,
  TodoItem,
} from "./types";
import { DaemonApiClient } from "./lib/api";
import { DaemonWsClient, type DaemonWsEvent, type WsConnectionState } from "./lib/wsClient";
import {
  loadActiveHostId,
  loadHosts,
  loadSettings,
  saveActiveHostId,
  saveHosts,
  saveSettings,
} from "./lib/storage";
import { ApsisLogo } from "./components/ApsisLogo";
import { Sidebar } from "./components/Sidebar";
import { ChatView } from "./components/ChatView";
import { RightPanel, type RightPanelTab } from "./components/RightPanel";
import { PairingModal } from "./components/PairingModal";
import { NewThreadModal } from "./components/NewThreadModal";
import { SettingsModal } from "./components/SettingsModal";

function resolveEffectiveMode(mode: DesktopSettings["themeMode"]): "dark" | "light" {
  if (mode === "dark" || mode === "light") return mode;
  return window.matchMedia?.("(prefers-color-scheme: light)").matches ? "light" : "dark";
}

export const App: React.FC = () => {
  const [hosts, setHosts] = useState<HostProfile[]>(() => loadHosts());
  const [activeHostId, setActiveHostId] = useState<string | null>(() => {
    const saved = loadActiveHostId();
    const list = loadHosts();
    if (saved && list.some((h) => h.id === saved)) return saved;
    return list[0]?.id ?? null;
  });
  const [settings, setSettings] = useState<DesktopSettings>(() => loadSettings());

  const [bootstrap, setBootstrap] = useState<BootstrapPayload | null>(null);
  const [threads, setThreads] = useState<ThreadSummary[]>([]);
  const [selectedThreadId, setSelectedThreadId] = useState<string | null>(null);
  const [detail, setDetail] = useState<ThreadDetail | null>(null);
  const [wsState, setWsState] = useState<WsConnectionState>("disconnected");
  const [loadingBootstrap, setLoadingBootstrap] = useState(false);

  const [rightOpen, setRightOpen] = useState(true);
  const [rightTab, setRightTab] = useState<RightPanelTab>("git");
  const [pairingOpen, setPairingOpen] = useState(() => loadHosts().length === 0);
  const [deepLinkDraft, setDeepLinkDraft] = useState<string | null>(null);
  const [newThreadOpen, setNewThreadOpen] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [toast, setToast] = useState<string | null>(null);

  const wsRef = useRef<DaemonWsClient | null>(null);
  const selectedThreadRef = useRef<string | null>(null);
  const settingsRef = useRef(settings);
  const terminalChunkRef = useRef<((chunk: string) => void) | null>(null);
  const toastTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  selectedThreadRef.current = selectedThreadId;
  settingsRef.current = settings;

  const showToast = useCallback((msg: string) => {
    setToast(msg);
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    toastTimerRef.current = setTimeout(() => setToast(null), 2800);
  }, []);

  const activeHost = useMemo(
    () => hosts.find((h) => h.id === activeHostId) ?? null,
    [hosts, activeHostId],
  );

  const api = useMemo(
    () => (activeHost ? new DaemonApiClient(activeHost.baseUrl, activeHost.accessToken) : null),
    [activeHost],
  );

  // Sync theme attribute & Windows titleBarOverlay colors
  useEffect(() => {
    const applyTheme = () => {
      const mode = resolveEffectiveMode(settings.themeMode);
      document.documentElement.dataset.theme = `${settings.themePalette}-${mode}`;
      const styles = getComputedStyle(document.documentElement);
      const color = styles.getPropertyValue("--titlebar-bg").trim() || "#0e1420";
      const symbolColor = styles.getPropertyValue("--titlebar-sym").trim() || "#cbd5e1";
      void window.apsisDesktop?.setTitleBarTheme({ color, symbolColor });
    };
    applyTheme();
    const mq = window.matchMedia?.("(prefers-color-scheme: light)");
    mq?.addEventListener?.("change", applyTheme);
    return () => mq?.removeEventListener?.("change", applyTheme);
  }, [settings.themeMode, settings.themePalette]);

  // Listen to Electron deep links & notification click
  useEffect(() => {
    if (!window.apsisDesktop) return;
    const offLink = window.apsisDesktop.onDeepLink((url) => {
      setDeepLinkDraft(url);
      setPairingOpen(true);
    });
    const offThread = window.apsisDesktop.onOpenThread((threadId) => {
      setSelectedThreadId(threadId);
    });
    return () => {
      offLink();
      offThread();
    };
  }, []);

  const refreshBootstrap = useCallback(async () => {
    if (!api) return;
    setLoadingBootstrap(true);
    try {
      const data = await api.getBootstrap(settingsRef.current.showArchivedThreads);
      setBootstrap(data);
      setThreads([...data.threads]);
      if (!selectedThreadRef.current && data.threads.length > 0) {
        setSelectedThreadId(data.threads[0].id);
      }
    } catch (err) {
      showToast(err instanceof Error ? err.message : "连接宿主机失败");
    } finally {
      setLoadingBootstrap(false);
    }
  }, [api, showToast]);

  const loadThreadDetail = useCallback(
    async (threadId: string) => {
      if (!api) return;
      try {
        const res = await api.getThread(threadId, 80);
        if (selectedThreadRef.current === threadId) {
          setDetail(res);
        }
      } catch (err) {
        showToast(err instanceof Error ? err.message : "加载会话详情失败");
      }
    },
    [api, showToast],
  );

  // Handle incoming WebSocket events
  const handleWsEvent = useCallback(
    (event: DaemonWsEvent) => {
      const payload = (event.payload ?? {}) as Record<string, unknown>;
      const activeId = selectedThreadRef.current;

      switch (event.type) {
        case "shell.snapshot": {
          const list = Array.isArray(payload.threads) ? (payload.threads as ThreadSummary[]) : null;
          if (list) {
            setThreads(list);
            if (activeId) {
              const updatedSummary = list.find((t) => t.id === activeId);
              if (updatedSummary) {
                setDetail((prev) => (prev && prev.thread.id === activeId ? { ...prev, thread: updatedSummary } : prev));
              }
            }
          }
          break;
        }
        case "stream.delta": {
          if (payload.threadId !== activeId) return;
          const live = (payload.liveStream ?? null) as LiveStreamState | null;
          setDetail((prev) => (prev && prev.thread.id === activeId ? { ...prev, liveStream: live } : prev));
          break;
        }
        case "message.committed": {
          if (payload.threadId !== activeId) return;
          const msg = payload.message as ThreadMessage | undefined;
          if (!msg) return;
          setDetail((prev) => {
            if (!prev || prev.thread.id !== activeId) return prev;
            const exists = prev.messages.some((m) => m.id === msg.id);
            const messages = exists
              ? prev.messages.map((m) => (m.id === msg.id ? msg : m))
              : [...prev.messages, msg];
            return { ...prev, messages };
          });
          break;
        }
        case "todos.updated": {
          if (payload.threadId !== activeId) return;
          const todos = Array.isArray(payload.todos) ? (payload.todos as TodoItem[]) : [];
          setDetail((prev) => (prev && prev.thread.id === activeId ? { ...prev, todos } : prev));
          break;
        }
        case "context.updated": {
          if (payload.threadId !== activeId) return;
          const stats = payload.contextStats as ContextStats | undefined;
          if (!stats) return;
          setDetail((prev) => (prev && prev.thread.id === activeId ? { ...prev, contextStats: stats } : prev));
          break;
        }
        case "ui.request": {
          if (payload.threadId !== activeId) return;
          const req = (payload.request ?? null) as PendingUiRequest | null;
          setDetail((prev) =>
            prev && prev.thread.id === activeId
              ? { ...prev, thread: { ...prev.thread, pendingRequest: req } }
              : prev,
          );
          break;
        }
        case "thread.reset": {
          if (payload.threadId === activeId && activeId) {
            void loadThreadDetail(activeId);
          }
          break;
        }
        case "terminal.output": {
          if (payload.threadId === activeId && typeof payload.chunk === "string") {
            terminalChunkRef.current?.(payload.chunk);
          }
          break;
        }
        case "thread.settled": {
          const title = typeof payload.title === "string" ? payload.title : "Apsis 会话更新";
          const body = typeof payload.body === "string" ? payload.body : "";
          const threadId = typeof payload.threadId === "string" ? payload.threadId : undefined;
          if (settingsRef.current.notificationsEnabled && document.hidden) {
            void window.apsisDesktop?.notify({ title, body, threadId });
          }
          break;
        }
        default:
          break;
      }
    },
    [loadThreadDetail],
  );

  // Connect WebSocket & load bootstrap on host change
  useEffect(() => {
    setBootstrap(null);
    setThreads([]);
    setSelectedThreadId(null);
    setDetail(null);

    if (!activeHost) {
      wsRef.current?.disconnect();
      return;
    }

    const ws = new DaemonWsClient({
      onEvent: handleWsEvent,
      onStateChange: setWsState,
    });
    wsRef.current = ws;
    ws.connect(activeHost.baseUrl, activeHost.accessToken);
    void refreshBootstrap();

    return () => {
      ws.disconnect();
    };
  }, [activeHost, handleWsEvent, refreshBootstrap]);

  // Reload bootstrap when archived toggle changes
  useEffect(() => {
    if (api) void refreshBootstrap();
  }, [settings.showArchivedThreads]);

  // Subscribe & load active thread
  useEffect(() => {
    wsRef.current?.subscribeThread(selectedThreadId);
    if (!selectedThreadId) {
      setDetail(null);
      return;
    }
    void loadThreadDetail(selectedThreadId);
  }, [selectedThreadId, loadThreadDetail]);

  const handleSaveHost = (host: HostProfile) => {
    const next = [...hosts.filter((h) => h.id !== host.id), host];
    setHosts(next);
    saveHosts(next);
    setActiveHostId(host.id);
    saveActiveHostId(host.id);
    showToast(`已连接宿主机 ${host.name}`);
  };

  const handleSelectHost = (id: string) => {
    setActiveHostId(id);
    saveActiveHostId(id);
  };

  const handleDeleteHost = (id: string) => {
    const next = hosts.filter((h) => h.id !== id);
    setHosts(next);
    saveHosts(next);
    if (activeHostId === id) {
      const fallback = next[0]?.id ?? null;
      setActiveHostId(fallback);
      saveActiveHostId(fallback);
    }
  };

  const handleSettingsChange = (next: DesktopSettings) => {
    setSettings(next);
    saveSettings(next);
  };

  const commands = useMemo(() => {
    if (!bootstrap) return [];
    const base = detail?.thread.engine === "agy" ? bootstrap.agyCommands ?? bootstrap.commands : bootstrap.commands;
    return base ?? [];
  }, [bootstrap, detail?.thread.engine]);

  const isWinPlatform = (window.apsisDesktop?.platform ?? "win32") === "win32";

  return (
    <div className="app-root">
      <header className={`titlebar ${isWinPlatform ? "" : "titlebar-nonwin"}`}>
        <div className="titlebar-left">
          <div className="brand-chip">
            <ApsisLogo size={18} />
            <span>Apsis</span>
          </div>

          <button className="host-pill" onClick={() => setPairingOpen(true)} title="管理或切换宿主机">
            <span className={`status-dot ${wsState}`} />
            <Server size={12} />
            <span>{activeHost ? activeHost.name : "未连接宿主机"}</span>
          </button>
        </div>

        <div className="titlebar-right">
          {detail && (
            <button
              className={`icon-btn ${rightOpen ? "active" : ""}`}
              onClick={() => setRightOpen((v) => !v)}
              title="切换工作区右栏（Git / 文件 / 终端 / 状态）"
            >
              <PanelRight size={15} />
              <span>工作区</span>
            </button>
          )}
          <button className="icon-btn" onClick={() => setSettingsOpen(true)} title="外观与偏好设置">
            <Settings size={15} />
          </button>
        </div>
      </header>

      <main className="workbench">
        {activeHost && api ? (
          <>
            <Sidebar
              threads={threads}
              selectedThreadId={selectedThreadId}
              loading={loadingBootstrap}
              onSelectThread={setSelectedThreadId}
              onNewThread={() => setNewThreadOpen(true)}
              onRefresh={() => void refreshBootstrap()}
              onTogglePin={async (t) => {
                await api.patchThread(t.id, { pinned: !t.pinnedAt });
                await refreshBootstrap();
              }}
              onToggleArchive={async (t) => {
                await api.patchThread(t.id, { archived: !t.archivedAt });
                await refreshBootstrap();
              }}
              onDeleteThread={async (t) => {
                if (!window.confirm(`确定删除会话「${t.title}」？此操作不可撤销。`)) return;
                await api.deleteThread(t.id);
                if (selectedThreadId === t.id) setSelectedThreadId(null);
                await refreshBootstrap();
                showToast("已删除会话");
              }}
            />

            {detail ? (
              <>
                <ChatView
                  api={api}
                  detail={detail}
                  models={bootstrap?.models ?? []}
                  commands={commands}
                  sendOnEnter={settings.sendOnEnter}
                  onLoadOlder={async () => {
                    const first = detail.messages[0];
                    if (!first) return;
                    const older = await api.getOlderMessages(detail.thread.id, {
                      before: first.createdAt,
                      beforeId: first.id,
                    });
                    setDetail((prev) => {
                      if (!prev || prev.thread.id !== detail.thread.id) return prev;
                      const seen = new Set(prev.messages.map((m) => m.id));
                      const merged = [...older.messages.filter((m) => !seen.has(m.id)), ...prev.messages];
                      return {
                        ...prev,
                        messages: merged,
                        hasMoreHistory: older.hasMoreHistory,
                        totalMessages: older.totalMessages,
                      };
                    });
                  }}
                  onSendMessage={async (text, attachmentIds) => {
                    await api.sendMessage(detail.thread.id, text, { attachmentIds });
                  }}
                  onAbort={async () => {
                    await api.abortThread(detail.thread.id);
                    showToast("已请求中止当前生成");
                  }}
                  onCompact={async () => {
                    try {
                      await api.compactThread(detail.thread.id);
                      showToast("上下文压缩已触发");
                    } catch (err) {
                      showToast(err instanceof Error ? err.message : "压缩失败");
                    }
                  }}
                  onClear={async () => {
                    if (!window.confirm("清空当前会话上下文？")) return;
                    await api.clearThread(detail.thread.id);
                    await loadThreadDetail(detail.thread.id);
                    showToast("上下文已清空");
                  }}
                  onModelChange={async (patch) => {
                    try {
                      await api.updateModel(detail.thread.id, patch);
                      await loadThreadDetail(detail.thread.id);
                      showToast("模型配置已更新");
                    } catch (err) {
                      showToast(err instanceof Error ? err.message : "更新失败");
                    }
                  }}
                  onPermissionChange={async (policy) => {
                    try {
                      await api.updatePermission(detail.thread.id, policy);
                      await loadThreadDetail(detail.thread.id);
                      showToast(`权限策略已设为 ${policy}`);
                    } catch (err) {
                      showToast(err instanceof Error ? err.message : "更新失败");
                    }
                  }}
                  onRespondUi={async (payload) => {
                    await api.respondUiRequest(detail.thread.id, payload);
                    showToast("已提交审批答复");
                  }}
                  onToast={showToast}
                />

                <RightPanel
                  open={rightOpen}
                  tab={rightTab}
                  onTabChange={setRightTab}
                  api={api}
                  threadId={detail.thread.id}
                  contextStats={detail.contextStats}
                  terminalChunkRef={terminalChunkRef}
                  onToast={showToast}
                />
              </>
            ) : (
              <div className="empty-state">
                <ApsisLogo size={44} />
                <div style={{ fontSize: 16, fontWeight: 650, color: "var(--text-fg)" }}>
                  欢迎使用 Apsis Windows 桌面端
                </div>
                <div style={{ maxWidth: 420, fontSize: 13 }}>
                  从左侧选择已有会话，或新建一个会话开始远程操控宿主机上的 AI 编程智能体（支持流式对话、Git Diff、文件速编与实时 PTY 终端）。
                </div>
                <button className="btn btn-primary" onClick={() => setNewThreadOpen(true)}>
                  <Plus size={14} /> 新建会话
                </button>
              </div>
            )}
          </>
        ) : (
          <div className="empty-state">
            <ApsisLogo size={50} />
            <div style={{ fontSize: 18, fontWeight: 700, color: "var(--text-fg)" }}>连接到你的 Apsis 宿主机</div>
            <div style={{ maxWidth: 440, fontSize: 13 }}>
              在开发机上运行 <code className="mono">npx tsx src/index.ts pair</code> 生成配对深链或配对码，粘贴到弹窗中即可一键接入。
            </div>
            <button className="btn btn-primary" onClick={() => setPairingOpen(true)}>
              <Server size={14} /> 配置宿主机连接
            </button>
          </div>
        )}
      </main>

      <PairingModal
        open={pairingOpen}
        canClose={hosts.length > 0}
        hosts={hosts}
        activeHostId={activeHostId}
        initialDeepLink={deepLinkDraft}
        onClose={() => {
          setPairingOpen(false);
          setDeepLinkDraft(null);
        }}
        onSaveHost={handleSaveHost}
        onSelectHost={handleSelectHost}
        onDeleteHost={handleDeleteHost}
      />

      <NewThreadModal
        open={newThreadOpen}
        api={api}
        bootstrap={bootstrap}
        onClose={() => setNewThreadOpen(false)}
        onCreated={(id) => {
          void refreshBootstrap();
          setSelectedThreadId(id);
        }}
      />

      <SettingsModal
        open={settingsOpen}
        settings={settings}
        onChange={handleSettingsChange}
        onClose={() => setSettingsOpen(false)}
      />

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
};
