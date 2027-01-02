import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  BarChart3,
  CalendarClock,
  CircleDot,
  GitPullRequest,
  KeyRound,
  Loader2,
  LogOut,
  MessageSquareText,
  Moon,
  Plus,
  Server,
  Settings,
  ShieldCheck,
  Sun,
  Wifi,
  WifiOff,
  X,
} from "lucide-react";
import { ApiError, ApsisApiClient } from "./lib/api";
import {
  computeFleetSummary,
  createEmptyRuntimeState,
  displayHostName,
  loadEnvironmentsState,
  removeEnvironmentHost,
  saveEnvironmentsState,
  updateEnvironmentHostMeta,
  upsertEnvironmentHost,
  type EnvironmentRuntimeState,
  type SavedEnvironmentHost,
  type StoredEnvironmentsState,
} from "./lib/environments";
import { dedupeMessagesById, sanitizeLiveStreamForMessages } from "./lib/timeline";
import { ApsisWsClient, type DaemonWsEvent } from "./lib/ws";
import {
  DEFAULT_HUB_VOICE_PRESETS,
  WebHubVoiceCallController,
  type WebVoiceCallSnapshot,
} from "./lib/voiceCall";
import type {
  ChannelRecord,
  ContextStats,
  DeviceJoinRequest,
  HubVoiceHealthResponse,
  LiveStreamState,
  PendingUiRequest,
  QueuedMessageRecord,
  SavedSessionCreds,
  SwarmSnapshot,
  SwarmUpdatedWsEvent,
  ThreadDetail,
  ThreadMessage,
  ThreadSummary,
  ThreadSwarmSummary,
  TodoItem,
} from "./types/api";
import type { SwarmBoardOpenIntent } from "./lib/swarm";
import type { AutomationTab } from "./components/AutomationView";
import { AppDialogHost } from "./components/AppDialog";
import { ChatStage } from "./components/ChatStage";
import { PairingGate } from "./components/PairingGate";
import { Sidebar } from "./components/Sidebar";
import type { TerminalChunkEvent, TerminalStateEvent } from "./components/TerminalPane";
import type {
  ArtifactUpdatedEvent,
  InspectorTab,
  WorkspaceChangedEvent,
} from "./components/WorkspaceInspector";

const AutomationView = lazy(() =>
  import("./components/AutomationView").then((m) => ({ default: m.AutomationView })),
);
const HostFleetModal = lazy(() =>
  import("./components/HostFleetModal").then((m) => ({ default: m.HostFleetModal })),
);
const HubSwarmBoardModal = lazy(() =>
  import("./components/HubSwarmBoardModal").then((m) => ({ default: m.HubSwarmBoardModal })),
);
const HubVoiceCallModal = lazy(() =>
  import("./components/HubVoiceCallModal").then((m) => ({ default: m.HubVoiceCallModal })),
);
const HubVoiceCallMiniPill = lazy(() =>
  import("./components/HubVoiceCallModal").then((m) => ({ default: m.HubVoiceCallMiniPill })),
);
const IssuesView = lazy(() =>
  import("./components/IssuesView").then((m) => ({ default: m.IssuesView })),
);
const PullRequestsView = lazy(() =>
  import("./components/PullRequestsView").then((m) => ({ default: m.PullRequestsView })),
);
const SettingsView = lazy(() =>
  import("./components/SettingsView").then((m) => ({ default: m.SettingsView })),
);
const ThreadHandoffModal = lazy(() =>
  import("./components/ThreadHandoffModal").then((m) => ({ default: m.ThreadHandoffModal })),
);
const UsageView = lazy(() =>
  import("./components/UsageView").then((m) => ({ default: m.UsageView })),
);
const WorkspaceInspector = lazy(() =>
  import("./components/WorkspaceInspector").then((m) => ({ default: m.WorkspaceInspector })),
);

function LazyViewFallback({ label = "加载视图…" }: { label?: string }) {
  return (
    <div className="atelier-canvas flex min-h-0 flex-1 items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
      <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
      <span>{label}</span>
    </div>
  );
}

const THEME_STORAGE_KEY = "apsis.web.theme.v1";

type MainView = "chat" | "pulls" | "issues" | "usage" | "automation" | "settings";

interface EnvPoolEntry {
  sig: string;
  api: ApsisApiClient;
  ws: ApsisWsClient;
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
  const [envStore, setEnvStore] = useState<StoredEnvironmentsState>(() => loadEnvironmentsState());
  const [runtimeByEnv, setRuntimeByEnv] = useState<Record<string, EnvironmentRuntimeState>>({});
  const [poolVersion, setPoolVersion] = useState(0);

  const [theme, setTheme] = useState<"dark" | "light">(() => loadTheme());
  const [mainView, setMainView] = useState<MainView>("chat");
  const [automationTab, setAutomationTab] = useState<AutomationTab>("schedules");
  const [mobileSidebarOpen, setMobileSidebarOpen] = useState(false);

  const [activeThreadId, setActiveThreadId] = useState<string | null>(null);
  const [threadDetail, setThreadDetail] = useState<ThreadDetail | null>(null);
  const [loadingThread, setLoadingThread] = useState(false);
  const [threadLoadError, setThreadLoadError] = useState<string | null>(null);
  const [queue, setQueue] = useState<QueuedMessageRecord[]>([]);

  const [inspectorOpen, setInspectorOpen] = useState(
    () => typeof window !== "undefined" && window.innerWidth >= 1024,
  );
  const [inspectorTab, setInspectorTab] = useState<InspectorTab>("files");
  const [selectedArtifactId, setSelectedArtifactId] = useState<string | null>(null);
  const [previewTargetUrl, setPreviewTargetUrl] = useState<string | null>(null);
  const [draftInsertText, setDraftInsertText] = useState<string | null>(null);
  const [pendingJoinByEnv, setPendingJoinByEnv] = useState<Record<string, DeviceJoinRequest[]>>({});
  const [joinDecisionBusyId, setJoinDecisionBusyId] = useState<string | null>(null);
  const [pairDialog, setPairDialog] = useState<{
    hostName: string;
    code: string;
    pairLink: string;
    expiresAt: string;
  } | null>(null);
  const [showAddHostModal, setShowAddHostModal] = useState(false);
  const [showHostFleetModal, setShowHostFleetModal] = useState(false);
  const [pendingDisconnectHost, setPendingDisconnectHost] = useState<{
    envId: string;
    label: string;
    isMultiHost: boolean;
  } | null>(null);
  useEffect(() => {
    if (!pendingDisconnectHost) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") setPendingDisconnectHost(null);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [pendingDisconnectHost]);
  const [handoffTarget, setHandoffTarget] = useState<{ envId: string; thread: ThreadSummary } | null>(null);
  const [handoffBanner, setHandoffBanner] = useState<string | null>(null);
  const voiceControllerRef = useRef<WebHubVoiceCallController | null>(null);
  if (!voiceControllerRef.current) {
    voiceControllerRef.current = new WebHubVoiceCallController();
  }
  const [voiceSnapshot, setVoiceSnapshot] = useState<WebVoiceCallSnapshot>(() =>
    voiceControllerRef.current!.getSnapshot(),
  );
  const [voiceModalTarget, setVoiceModalTarget] = useState<{
    envId: string;
    threadId: string;
    threadTitle: string;
    hostLabel: string;
  } | null>(null);
  const [voiceHealth, setVoiceHealth] = useState<HubVoiceHealthResponse | null>(null);
  const [voiceHealthLoading, setVoiceHealthLoading] = useState(false);
  const [swarmModalTarget, setSwarmModalTarget] = useState<{
    envId: string;
    threadId: string;
    threadTitle: string;
    initialSnapshot?: SwarmSnapshot | null;
    initialIntent?: SwarmBoardOpenIntent | null;
  } | null>(null);
  const [requestedSubagentId, setRequestedSubagentId] = useState<string | null>(null);

  const poolRef = useRef<Map<string, EnvPoolEntry>>(new Map());
  const activeEnvIdRef = useRef<string | null>(envStore.activeEnvId);
  activeEnvIdRef.current = envStore.activeEnvId;
  const activeThreadIdRef = useRef<string | null>(activeThreadId);
  activeThreadIdRef.current = activeThreadId;
  const detailReqSeqRef = useRef(0);

  const termOutputListeners = useRef(new Set<(ev: TerminalChunkEvent) => void>());
  const termStateListeners = useRef(new Set<(ev: TerminalStateEvent) => void>());
  const workspaceChangedListeners = useRef(new Set<(ev: WorkspaceChangedEvent) => void>());
  const swarmUpdatedListeners = useRef(new Set<(ev: SwarmUpdatedWsEvent) => void>());
  const artifactUpdatedListeners = useRef(new Set<(ev: ArtifactUpdatedEvent) => void>());

  useEffect(() => {
    if (typeof window === "undefined" || !window.matchMedia) return;
    const mq = window.matchMedia("(min-width: 1024px)");
    const onChange = (ev: MediaQueryListEvent) => {
      if (!ev.matches) setInspectorOpen(false);
    };
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);

  useEffect(() => {
    saveEnvironmentsState(envStore);
  }, [envStore]);

  useEffect(() => {
    const controller = voiceControllerRef.current!;
    const unsub = controller.subscribe(setVoiceSnapshot);
    return () => {
      unsub();
      controller.dispose();
    };
  }, []);

  useEffect(() => {
    if (!voiceModalTarget) return;
    void voiceControllerRef.current?.refreshOpusSupport();
    const targetApi = poolRef.current.get(voiceModalTarget.envId)?.api;
    if (!targetApi) return;
    let cancelled = false;
    setVoiceHealthLoading(true);
    void targetApi
      .getHubVoiceHealth()
      .then((res) => {
        if (!cancelled) setVoiceHealth(res);
      })
      .catch(() => {
        if (!cancelled) setVoiceHealth(null);
      })
      .finally(() => {
        if (!cancelled) setVoiceHealthLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [voiceModalTarget]);

  useEffect(() => {
    const root = document.documentElement;
    root.classList.remove("dark", "light");
    root.classList.add(theme);
    const metaTheme = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]');
    if (metaTheme) {
      metaTheme.content = theme === "light" ? "#F6F4EF" : "#0E0F12";
    }
    try {
      localStorage.setItem(THEME_STORAGE_KEY, theme);
    } catch {
      // ignore
    }
  }, [theme]);

  useEffect(() => {
    if (!handoffBanner) return;
    const timer = window.setTimeout(() => setHandoffBanner(null), 4500);
    return () => window.clearTimeout(timer);
  }, [handoffBanner]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const mod = e.metaKey || e.ctrlKey;
      if (mod && !e.shiftKey && !e.altKey && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setMainView("chat");
        if (window.innerWidth < 768) {
          setMobileSidebarOpen(true);
        }
        window.setTimeout(() => {
          const input = document.querySelector<HTMLInputElement>("[data-apsis-sidebar-search]");
          input?.focus();
          input?.select();
        }, 40);
        return;
      }
      if (mod && !e.shiftKey && !e.altKey && e.key.toLowerCase() === "b") {
        if (activeThreadIdRef.current) {
          e.preventDefault();
          setMainView("chat");
          setInspectorOpen((v) => !v);
        }
        return;
      }
      if (e.key === "Escape") {
        if (pairDialog) {
          setPairDialog(null);
        } else if (showAddHostModal) {
          setShowAddHostModal(false);
        } else if (showHostFleetModal) {
          setShowHostFleetModal(false);
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [pairDialog, showAddHostModal, showHostFleetModal]);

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

  const subscribeWorkspaceChanged = useCallback((cb: (ev: WorkspaceChangedEvent) => void) => {
    workspaceChangedListeners.current.add(cb);
    return () => {
      workspaceChangedListeners.current.delete(cb);
    };
  }, []);

  const subscribeSwarmUpdated = useCallback((cb: (ev: SwarmUpdatedWsEvent) => void) => {
    swarmUpdatedListeners.current.add(cb);
    return () => {
      swarmUpdatedListeners.current.delete(cb);
    };
  }, []);

  const subscribeArtifactUpdated = useCallback((cb: (ev: ArtifactUpdatedEvent) => void) => {
    artifactUpdatedListeners.current.add(cb);
    return () => {
      artifactUpdatedListeners.current.delete(cb);
    };
  }, []);

  const fetchBootstrapForEnv = useCallback(async (envId: string, includeArchived = false) => {
    const entry = poolRef.current.get(envId);
    if (!entry) return;
    const startedAt = performance.now();
    try {
      const res = await entry.api.bootstrap(includeArchived);
      const latencyMs = Math.max(1, Math.round(performance.now() - startedAt));
      setRuntimeByEnv((prev) => {
        const cur = prev[envId] ?? createEmptyRuntimeState(envId);
        if (includeArchived) {
          return {
            ...prev,
            [envId]: {
              ...cur,
              latencyMs,
              lastError: null,
              authFailed: false,
              archivedThreads: res.threads.filter((t) => Boolean(t.archivedAt)),
              bootstrap: {
                ...res,
                threads: res.threads.filter((t) => !t.archivedAt),
              },
            },
          };
        }
        return {
          ...prev,
          [envId]: {
            ...cur,
            latencyMs,
            lastError: null,
            authFailed: false,
            bootstrap: res,
          },
        };
      });
      if (res.hostname) {
        setEnvStore((prev) => {
          const matched = prev.hosts.find((h) => h.id === envId);
          if (!matched || matched.hostname === res.hostname) return prev;
          return { ...prev, hosts: updateEnvironmentHostMeta(prev.hosts, envId, { hostname: res.hostname }) };
        });
      }
      // Best-effort hydrate pending trusted-device join requests (ignored on older Daemons)
      void entry.api
        .listDevices()
        .then((devRes) => {
          setPendingJoinByEnv((prev) => ({
            ...prev,
            [envId]: Array.isArray(devRes.pendingRequests) ? devRes.pendingRequests : [],
          }));
        })
        .catch(() => {
          // ignore on older daemon versions
        });
    } catch (err) {
      const isAuthErr = err instanceof ApiError && err.status === 401;
      setRuntimeByEnv((prev) => {
        const cur = prev[envId] ?? createEmptyRuntimeState(envId);
        return {
          ...prev,
          [envId]: {
            ...cur,
            lastError: err instanceof Error ? err.message : "宿主机连接异常",
            authFailed: isAuthErr,
          },
        };
      });
      if (isAuthErr) {
        setEnvStore((prev) => {
          if (prev.hosts.length <= 1) {
            return removeEnvironmentHost(prev, envId);
          }
          return prev;
        });
      }
    }
  }, []);

  const loadThreadDetail = useCallback(async (envId: string, tid: string) => {
    const entry = poolRef.current.get(envId);
    if (!entry) return;
    const reqId = ++detailReqSeqRef.current;
    setLoadingThread(true);
    setThreadLoadError(null);
    try {
      const [detail, q] = await Promise.all([
        entry.api.getThread(tid, 80),
        entry.api.getQueue(tid).catch(() => ({ items: [] })),
      ]);
      if (
        detailReqSeqRef.current === reqId &&
        activeEnvIdRef.current === envId &&
        activeThreadIdRef.current === tid
      ) {
        const dedupedMessages = dedupeMessagesById(detail.messages);
        setThreadDetail({
          ...detail,
          messages: dedupedMessages,
          liveStream: sanitizeLiveStreamForMessages(dedupedMessages, detail.liveStream),
        });
        setQueue(q.items);
        setThreadLoadError(null);
      }
    } catch (err) {
      if (
        detailReqSeqRef.current === reqId &&
        activeEnvIdRef.current === envId &&
        activeThreadIdRef.current === tid
      ) {
        setThreadDetail(null);
        setQueue([]);
        setThreadLoadError(err instanceof Error ? err.message : "加载会话失败，请检查宿主机连接");
      }
    } finally {
      if (detailReqSeqRef.current === reqId) {
        setLoadingThread(false);
      }
    }
  }, []);

  const handleWsEventForEnv = useCallback(
    (envId: string, ev: DaemonWsEvent) => {
      const p = (ev.payload ?? {}) as Record<string, unknown>;
      const isActiveEnv = activeEnvIdRef.current === envId;
      const curTid = activeThreadIdRef.current;

      switch (ev.type) {
        case "shell.snapshot": {
          const threads = Array.isArray(p.threads) ? (p.threads as ThreadSummary[]) : null;
          if (threads) {
            setRuntimeByEnv((prev) => {
              const cur = prev[envId] ?? createEmptyRuntimeState(envId);
              if (!cur.bootstrap) return prev;
              return {
                ...prev,
                [envId]: {
                  ...cur,
                  bootstrap: { ...cur.bootstrap, threads },
                },
              };
            });
            if (isActiveEnv && curTid) {
              const matched = threads.find((t) => t.id === curTid);
              if (matched) {
                setThreadDetail((prev) => (prev && prev.thread.id === curTid ? { ...prev, thread: matched } : prev));
              }
            }
          }
          break;
        }
        case "projects.updated": {
          void fetchBootstrapForEnv(envId, false);
          break;
        }
        case "thread.updated": {
          const updated = (p.thread ?? p) as ThreadSummary;
          if (!updated?.id) break;
          setRuntimeByEnv((prev) => {
            const cur = prev[envId] ?? createEmptyRuntimeState(envId);
            if (!cur.bootstrap) return prev;
            const exists = cur.bootstrap.threads.some((t) => t.id === updated.id);
            const nextThreads = exists
              ? cur.bootstrap.threads.map((t) => (t.id === updated.id ? updated : t))
              : [updated, ...cur.bootstrap.threads];
            return {
              ...prev,
              [envId]: {
                ...cur,
                bootstrap: {
                  ...cur.bootstrap,
                  threads: nextThreads.filter((t) => !t.archivedAt),
                },
              },
            };
          });
          if (isActiveEnv && curTid === updated.id) {
            setThreadDetail((prev) => (prev ? { ...prev, thread: updated } : prev));
          }
          break;
        }
        case "ui.request": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const req = (p.request ?? null) as PendingUiRequest | null;
          if (!tid) break;
          // Always reflect pending approval badges across every connected host!
          setRuntimeByEnv((prev) => {
            const cur = prev[envId];
            if (!cur?.bootstrap) return prev;
            return {
              ...prev,
              [envId]: {
                ...cur,
                bootstrap: {
                  ...cur.bootstrap,
                  threads: cur.bootstrap.threads.map((t) =>
                    t.id === tid ? { ...t, pendingRequest: req } : t,
                  ),
                },
              },
            };
          });
          if (isActiveEnv && tid === curTid) {
            setThreadDetail((prev) =>
              prev && prev.thread.id === tid
                ? { ...prev, thread: { ...prev.thread, pendingRequest: req } }
                : prev,
            );
          }
          break;
        }
        case "stream.delta": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          if (!isActiveEnv || !tid || tid !== curTid) break;
          const live = (p.liveStream ?? null) as LiveStreamState | null;
          setThreadDetail((prev) =>
            prev && prev.thread.id === tid
              ? { ...prev, liveStream: sanitizeLiveStreamForMessages(prev.messages, live) }
              : prev,
          );
          break;
        }
        case "message.committed": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const msg = p.message as ThreadMessage | undefined;
          if (!isActiveEnv || !tid || !msg || tid !== curTid) break;
          setThreadDetail((prev) => {
            if (!prev || prev.thread.id !== tid) return prev;
            const exists = prev.messages.some((m) => m.id === msg.id);
            const nextMsgs = exists
              ? prev.messages.map((m) => (m.id === msg.id ? msg : m))
              : [...prev.messages, msg];
            const nextLive =
              msg.role === "assistant" && prev.liveStream?.activeMessageId === msg.id
                ? null
                : sanitizeLiveStreamForMessages(nextMsgs, prev.liveStream);
            const nextTotal =
              typeof prev.totalMessages === "number"
                ? Math.max(nextMsgs.length, prev.totalMessages + (exists ? 0 : 1))
                : prev.totalMessages;
            return { ...prev, messages: nextMsgs, totalMessages: nextTotal, liveStream: nextLive };
          });
          break;
        }
        case "todos.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const todos = Array.isArray(p.todos) ? (p.todos as TodoItem[]) : null;
          if (!isActiveEnv || !tid || !todos || tid !== curTid) break;
          setThreadDetail((prev) => (prev && prev.thread.id === tid ? { ...prev, todos } : prev));
          break;
        }
        case "context.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const stats = p.contextStats as ContextStats | undefined;
          if (!isActiveEnv || !tid || !stats || tid !== curTid) break;
          setThreadDetail((prev) => (prev && prev.thread.id === tid ? { ...prev, contextStats: stats } : prev));
          break;
        }
        case "thread.queue.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const items = Array.isArray(p.items) ? (p.items as QueuedMessageRecord[]) : null;
          if (isActiveEnv && tid && items && tid === curTid) {
            setQueue(items);
          }
          break;
        }
        case "thread.reset": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          if (isActiveEnv && tid && tid === curTid) {
            void loadThreadDetail(envId, tid);
          }
          break;
        }
        case "terminal.output": {
          if (!isActiveEnv) break;
          const evOut: TerminalChunkEvent = {
            threadId: String(p.threadId ?? ""),
            chunk: String(p.chunk ?? ""),
            seq: Number(p.seq ?? 0),
          };
          for (const cb of termOutputListeners.current) cb(evOut);
          break;
        }
        case "terminal.state": {
          if (!isActiveEnv) break;
          const evSt: TerminalStateEvent = {
            threadId: String(p.threadId ?? ""),
            running: Boolean(p.running),
            exitCode: typeof p.exitCode === "number" ? p.exitCode : null,
          };
          for (const cb of termStateListeners.current) cb(evSt);
          break;
        }
        case "device.join.updated": {
          const pending = Array.isArray(p.pendingRequests)
            ? (p.pendingRequests as DeviceJoinRequest[])
            : [];
          setPendingJoinByEnv((prev) => ({
            ...prev,
            [envId]: pending,
          }));
          break;
        }
        case "workspace.changed": {
          if (!isActiveEnv) break;
          const evPayload: WorkspaceChangedEvent = {
            threadId: String(p.threadId ?? ""),
            cwd: String(p.cwd ?? ""),
            paths: Array.isArray(p.paths) ? p.paths.map(String) : [],
            gitChanged: Boolean(p.gitChanged),
            overflow: Boolean(p.overflow),
            at: String(p.at ?? ""),
          };
          if (!evPayload.threadId) break;
          for (const cb of workspaceChangedListeners.current) cb(evPayload);
          break;
        }
        case "swarm.updated": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          if (!tid) break;
          const summary = (p.summary ?? null) as ThreadSwarmSummary | null;
          if (summary) {
            setRuntimeByEnv((prev) => {
              const cur = prev[envId];
              if (!cur?.bootstrap) return prev;
              return {
                ...prev,
                [envId]: {
                  ...cur,
                  bootstrap: {
                    ...cur.bootstrap,
                    threads: cur.bootstrap.threads.map((t) =>
                      t.id === tid ? { ...t, swarmSummary: summary } : t,
                    ),
                  },
                },
              };
            });
            if (isActiveEnv && curTid === tid) {
              setThreadDetail((prev) =>
                prev && prev.thread.id === tid
                  ? { ...prev, thread: { ...prev.thread, swarmSummary: summary } }
                  : prev,
              );
            }
          }
          const evPayload: SwarmUpdatedWsEvent = {
            threadId: tid,
            coordinatorConvId: typeof p.coordinatorConvId === "string" ? p.coordinatorConvId : null,
            headSeq: typeof p.headSeq === "number" ? p.headSeq : undefined,
            summary,
            updatedAtMs: typeof p.updatedAtMs === "number" ? p.updatedAtMs : null,
          };
          for (const cb of swarmUpdatedListeners.current) cb(evPayload);
          break;
        }
        case "artifact.updated": {
          if (!isActiveEnv) break;
          const art = p.artifact as { id?: string; threadId?: string | null; workspaceCwd?: string | null } | undefined;
          const evPayload: ArtifactUpdatedEvent = {
            artifactId: typeof art?.id === "string" ? art.id : typeof p.artifactId === "string" ? p.artifactId : null,
            action: typeof p.action === "string" ? p.action : "updated",
            threadId: typeof art?.threadId === "string" ? art.threadId : null,
            workspaceCwd: typeof art?.workspaceCwd === "string" ? art.workspaceCwd : null,
          };
          for (const cb of artifactUpdatedListeners.current) cb(evPayload);
          break;
        }
        case "thread.error": {
          const tid = typeof p.threadId === "string" ? p.threadId : null;
          const message =
            typeof p.error === "string"
              ? p.error
              : typeof p.message === "string"
                ? p.message
                : null;
          if (isActiveEnv && tid && curTid === tid && message) {
            setThreadDetail((prev) =>
              prev && prev.thread.id === tid
                ? { ...prev, thread: { ...prev.thread, lastError: message } }
                : prev,
            );
          }
          break;
        }
      }
    },
    [fetchBootstrapForEnv, loadThreadDetail],
  );

  // Sync live WebSocket + API client pool for EVERY saved host simultaneously
  useEffect(() => {
    const pool = poolRef.current;
    const desiredIds = new Set(envStore.hosts.map((h) => h.id));
    let changed = false;

    for (const [envId, entry] of pool.entries()) {
      if (!desiredIds.has(envId)) {
        entry.ws.close();
        pool.delete(envId);
        changed = true;
      }
    }

    for (const host of envStore.hosts) {
      const sig = `${host.baseUrl}|${host.token}`;
      const existing = pool.get(host.id);
      if (existing && existing.sig === sig) continue;

      existing?.ws.close();
      const api = new ApsisApiClient(host);
      const ws = new ApsisWsClient({
        baseUrl: host.baseUrl,
        token: host.token,
        onEvent: (ev) => handleWsEventForEnv(host.id, ev),
        onStatus: (status, meta) => {
          setRuntimeByEnv((prev) => {
            const cur = prev[host.id] ?? createEmptyRuntimeState(host.id);
            const nextAuthFailed =
              meta?.authFailed === true
                ? true
                : status === "connected"
                  ? false
                  : cur.authFailed;
            return { ...prev, [host.id]: { ...cur, wsStatus: status, authFailed: nextAuthFailed } };
          });
          if (status === "connected" && meta?.isReconnect) {
            void fetchBootstrapForEnv(host.id, false);
            if (activeEnvIdRef.current === host.id && activeThreadIdRef.current) {
              void loadThreadDetail(host.id, activeThreadIdRef.current);
            }
          }
        },
      });
      pool.set(host.id, { sig, api, ws });
      setRuntimeByEnv((prev) =>
        prev[host.id] ? prev : { ...prev, [host.id]: createEmptyRuntimeState(host.id) },
      );
      ws.connect();
      void fetchBootstrapForEnv(host.id, false);
      changed = true;
    }

    if (changed) {
      setRuntimeByEnv((prev) => {
        const next: Record<string, EnvironmentRuntimeState> = {};
        for (const h of envStore.hosts) {
          next[h.id] = prev[h.id] ?? createEmptyRuntimeState(h.id);
        }
        return next;
      });
      setPoolVersion((v) => v + 1);
    }
  }, [envStore.hosts, fetchBootstrapForEnv, handleWsEventForEnv]);

  // Clean up entire pool on App unmount
  useEffect(() => {
    const pool = poolRef.current;
    return () => {
      for (const entry of pool.values()) {
        entry.ws.close();
      }
      pool.clear();
    };
  }, []);

  // Subscribe active thread ONLY on activeEnvId; keep all other hosts subscribed to shell events only
  useEffect(() => {
    const activeEnvId = envStore.activeEnvId;
    for (const [envId, entry] of poolRef.current.entries()) {
      entry.ws.setSubscribedThread(envId === activeEnvId ? activeThreadId : null);
    }
    if (!activeEnvId || !activeThreadId) {
      setThreadDetail(null);
      setQueue([]);
      setThreadLoadError(null);
      return;
    }
    void loadThreadDetail(activeEnvId, activeThreadId);
  }, [envStore.activeEnvId, activeThreadId, poolVersion, loadThreadDetail]);

  const apiByEnv = useMemo(() => {
    const map: Record<string, ApsisApiClient> = {};
    for (const host of envStore.hosts) {
      const entry = poolRef.current.get(host.id);
      map[host.id] = entry ? entry.api : new ApsisApiClient(host);
    }
    return map;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [envStore.hosts, poolVersion]);

  const fleet = useMemo(() => computeFleetSummary(envStore.hosts, runtimeByEnv), [envStore.hosts, runtimeByEnv]);

  const activeHost: SavedEnvironmentHost | null = useMemo(() => {
    if (envStore.hosts.length === 0) return null;
    return envStore.hosts.find((h) => h.id === envStore.activeEnvId) ?? envStore.hosts[0];
  }, [envStore.hosts, envStore.activeEnvId]);

  const activeEnvId = activeHost?.id ?? null;
  const activeApi = activeEnvId ? apiByEnv[activeEnvId] ?? null : null;
  const activeRuntime = activeEnvId ? runtimeByEnv[activeEnvId] : undefined;
  const activeBootstrap = activeRuntime?.bootstrap ?? null;
  const activeWsStatus = activeRuntime?.wsStatus ?? "disconnected";

  const handleSelectEnvThread = useCallback((envId: string, threadId: string) => {
    setMainView("chat");
    const switching = activeEnvIdRef.current !== envId || activeThreadIdRef.current !== threadId;
    if (switching) {
      setThreadDetail(null);
      setQueue([]);
      setThreadLoadError(null);
    }
    setEnvStore((prev) => (prev.activeEnvId === envId ? prev : { ...prev, activeEnvId: envId }));
    setActiveThreadId(threadId);
  }, []);

  const handleActivateHost = useCallback((envId: string) => {
    setEnvStore((prev) => (prev.activeEnvId === envId ? prev : { ...prev, activeEnvId: envId }));
    setActiveThreadId(null);
    setThreadDetail(null);
    setQueue([]);
    setThreadLoadError(null);
  }, []);

  const handleRemoveHost = useCallback((envId: string) => {
    const removingActive = activeEnvIdRef.current === envId;
    setEnvStore((prev) => removeEnvironmentHost(prev, envId));
    setPendingJoinByEnv((prev) => {
      if (!(envId in prev)) return prev;
      const next = { ...prev };
      delete next[envId];
      return next;
    });
    if (removingActive) {
      setActiveThreadId(null);
      setThreadDetail(null);
      setQueue([]);
      setThreadLoadError(null);
    }
  }, []);

  const handleConnectedHost = useCallback((incoming: SavedSessionCreds, isAddingMore: boolean) => {
    setEnvStore((prev) => {
      const { hosts, host } = upsertEnvironmentHost(prev.hosts, incoming);
      return {
        hosts,
        activeEnvId: host.id,
        scopeEnvId: isAddingMore ? "all" : prev.scopeEnvId,
      };
    });
    if (isAddingMore) {
      setShowAddHostModal(false);
    }
  }, []);

  const handleConnectedPrimary = useCallback(
    (next: SavedSessionCreds) => handleConnectedHost(next, false),
    [handleConnectedHost],
  );

  const handleConnectedAdditional = useCallback(
    (next: SavedSessionCreds) => handleConnectedHost(next, true),
    [handleConnectedHost],
  );

  const handleChannelsUpdatedForActiveEnv = useCallback(
    (nextChannels: ChannelRecord[]) => {
      const envId = activeEnvIdRef.current;
      if (!envId) return;
      setRuntimeByEnv((prev) => {
        const cur = prev[envId];
        if (!cur?.bootstrap) return prev;
        return {
          ...prev,
          [envId]: {
            ...cur,
            bootstrap: { ...cur.bootstrap, channels: nextChannels },
          },
        };
      });
    },
    [],
  );

  const handleRefreshBootstrap = useCallback(
    (envId?: string, includeArchived = false) => {
      if (envId) {
        void fetchBootstrapForEnv(envId, includeArchived);
        return;
      }
      for (const host of envStore.hosts) {
        void fetchBootstrapForEnv(host.id, includeArchived);
      }
    },
    [envStore.hosts, fetchBootstrapForEnv],
  );

  async function handleQuickCreateAndSend(
    prompt: string,
    projectId?: string | null,
    createWorktree = false,
    title?: string,
  ) {
    if (!activeApi || !activeEnvId) return;
    const defaultCh =
      activeBootstrap?.channels.find((c) => c.enabled && c.isDefault) ||
      activeBootstrap?.channels.find((c) => c.enabled) ||
      activeBootstrap?.channels[0];
    const created = await activeApi.createThread({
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
    await fetchBootstrapForEnv(activeEnvId, false);
    await activeApi.sendMessage(created.thread.id, { text: prompt, mode: "auto" });
  }

  const allPendingJoins = useMemo(() => {
    const items: Array<{ envId: string; host: SavedEnvironmentHost; hostName: string; request: DeviceJoinRequest }> = [];
    for (const host of envStore.hosts) {
      const list = pendingJoinByEnv[host.id];
      if (!list || list.length === 0) continue;
      const hostName = displayHostName(host, runtimeByEnv[host.id]?.bootstrap?.hostname);
      for (const req of list) {
        if (req.status === "pending") {
          items.push({ envId: host.id, host, hostName, request: req });
        }
      }
    }
    return items;
  }, [envStore.hosts, pendingJoinByEnv, runtimeByEnv]);

  if (!activeHost || !activeApi || !activeEnvId) {
    return <PairingGate onConnected={handleConnectedPrimary} />;
  }

  const isMultiHost = envStore.hosts.length > 1;
  const activeHostLabel = displayHostName(activeHost, activeBootstrap?.hostname);
  const activeThread =
    (threadDetail && activeThreadId === threadDetail.thread.id ? threadDetail.thread : null) ??
    activeBootstrap?.threads.find((t) => t.id === activeThreadId) ??
    null;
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
              className={`relative flex h-9 w-9 items-center justify-center rounded-xl transition ${
                mainView === id
                  ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                  : "text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              }`}
            >
              <Icon className="h-4 w-4" />
              {id === "chat" && fleet.attentionCount > 0 && (
                <span className="absolute top-1.5 right-1.5 h-2 w-2 rounded-full bg-[var(--warning)] ring-2 ring-[var(--bg-shell)]" />
              )}
              {id === "settings" && allPendingJoins.length > 0 && (
                <span className="absolute top-1.5 right-1.5 h-2 w-2 rounded-full bg-[var(--accent)] ring-2 ring-[var(--bg-shell)]" />
              )}
            </button>
          ))}
        </div>

        <div className="flex flex-col items-center gap-2">
          <button
            type="button"
            onClick={() => setShowHostFleetModal(true)}
            title={
              isMultiHost
                ? `多宿主机舰队：${fleet.onlineHosts}/${fleet.totalHosts} 台在线（点击管理）`
                : activeWsStatus === "connected"
                  ? `${activeHostLabel} · 实时连接正常（点击管理或添加宿主机）`
                  : `${activeHostLabel} · 正在重连…`
            }
            className="relative flex h-9 w-9 flex-col items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] transition hover:border-[var(--accent-border)]"
          >
            {fleet.onlineHosts > 0 ? (
              <Wifi className="h-3.5 w-3.5 text-[var(--success)]" />
            ) : (
              <WifiOff className="h-3.5 w-3.5 text-[var(--warning)]" />
            )}
            {isMultiHost && (
              <span className="font-mono-tabular text-[9px] leading-none font-semibold text-[var(--fg-secondary)]">
                {fleet.onlineHosts}/{fleet.totalHosts}
              </span>
            )}
            {fleet.attentionCount > 0 && (
              <span className="absolute -top-0.5 -right-0.5 h-2 w-2 rounded-full bg-[var(--warning)]" />
            )}
          </button>

          <button
            type="button"
            title={`为 ${activeHostLabel} 生成新设备配对码`}
            onClick={() => {
              void activeApi.createPairingCode("Apsis Web / 移动设备").then((res) => {
                setPairDialog({
                  hostName: activeHostLabel,
                  code: res.code,
                  pairLink: res.pairLink,
                  expiresAt: res.expiresAt,
                });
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
            title={isMultiHost ? `移除当前宿主机（${activeHostLabel}）` : "退出当前宿主机连接"}
            onClick={() =>
              setPendingDisconnectHost({
                envId: activeEnvId,
                label: activeHostLabel,
                isMultiHost,
              })
            }
            className="flex h-9 w-9 items-center justify-center rounded-xl text-[var(--fg-muted)] transition hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
          >
            <LogOut className="h-4 w-4" />
          </button>
        </div>
      </nav>

      {/* Main Content Area */}
      <div className="flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden">
        {/* Compact Host Switcher Strip for Secondary Views when >= 2 hosts */}
        {mainView !== "chat" && isMultiHost && (
          <div className="flex shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)] px-3 py-2">
            <div className="flex min-w-0 flex-1 items-center gap-1.5 overflow-x-auto [scrollbar-width:none]">
              <span className="shrink-0 text-[11px] font-medium text-[var(--fg-muted)]">目标宿主机：</span>
              {envStore.hosts.map((host) => {
                const m = fleet.perHost[host.id];
                const selected = host.id === activeEnvId;
                const name = displayHostName(host, runtimeByEnv[host.id]?.bootstrap?.hostname);
                return (
                  <button
                    key={host.id}
                    type="button"
                    onClick={() => handleActivateHost(host.id)}
                    className={`inline-flex shrink-0 items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition ${
                      selected
                        ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                        : "border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    <span
                      className={`h-2 w-2 rounded-full ${m?.online ? "" : "opacity-35"}`}
                      style={{ backgroundColor: host.badgeColorHex }}
                    />
                    <span>{name}</span>
                    <span className="font-mono-tabular text-[10px] opacity-75">
                      {m?.online ? (m.latencyMs !== null ? `${m.latencyMs}ms` : "在线") : "离线"}
                    </span>
                  </button>
                );
              })}
            </div>
            <button
              type="button"
              onClick={() => setShowAddHostModal(true)}
              className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
            >
              <Plus className="h-3 w-3" />
              添加
            </button>
          </div>
        )}

        <div className="flex min-h-0 min-w-0 flex-1 overflow-hidden">
          {mainView === "chat" && (
            <>
              <Sidebar
                environments={envStore.hosts}
                runtimeByEnv={runtimeByEnv}
                apiByEnv={apiByEnv}
                activeEnvId={activeEnvId}
                scopeEnvId={envStore.scopeEnvId}
                activeThreadEnvId={activeEnvId}
                activeThreadId={activeThreadId}
                mobileOpen={mobileSidebarOpen}
                onCloseMobile={() => setMobileSidebarOpen(false)}
                onChangeScopeEnv={(scope) => setEnvStore((prev) => ({ ...prev, scopeEnvId: scope }))}
                onOpenAddHost={() => {
                  setMobileSidebarOpen(false);
                  setShowAddHostModal(true);
                }}
                onOpenManageHosts={() => {
                  setMobileSidebarOpen(false);
                  setShowHostFleetModal(true);
                }}
                mobileFooter={
                  <div className="space-y-2">
                    <div className="grid grid-cols-6 gap-0.5">
                      {(
                        [
                          ["chat", "对话", MessageSquareText],
                          ["pulls", "PR", GitPullRequest],
                          ["issues", "Issues", CircleDot],
                          ["automation", "自动化", CalendarClock],
                          ["usage", "用量", BarChart3],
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
                          className={`flex flex-col items-center gap-0.5 rounded-lg py-1 text-[10px] font-medium ${
                            mainView === id
                              ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                              : "text-[var(--fg-muted)]"
                          }`}
                        >
                          <Icon className="h-3.5 w-3.5" />
                          <span className="truncate">{label}</span>
                        </button>
                      ))}
                    </div>
                    <div className="flex items-center justify-between gap-1 text-[11px] text-[var(--fg-muted)]">
                      <button
                        type="button"
                        onClick={() => {
                          setMobileSidebarOpen(false);
                          setShowHostFleetModal(true);
                        }}
                        className="inline-flex items-center gap-1.5 rounded-lg px-1.5 py-1 transition hover:bg-[var(--bg-card-alt)]"
                      >
                        {fleet.onlineHosts > 0 ? (
                          <Wifi className="h-3.5 w-3.5 text-[var(--success)]" />
                        ) : (
                          <WifiOff className="h-3.5 w-3.5 text-[var(--warning)]" />
                        )}
                        <span>
                          {isMultiHost
                            ? `${fleet.onlineHosts}/${fleet.totalHosts} 台在线`
                            : activeWsStatus === "connected"
                              ? "实时在线"
                              : "重连中"}
                        </span>
                      </button>
                      <div className="flex items-center gap-1">
                        <button
                          type="button"
                          title="多宿主机管理"
                          onClick={() => {
                            setMobileSidebarOpen(false);
                            setShowHostFleetModal(true);
                          }}
                          className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)]"
                        >
                          <Server className="h-3.5 w-3.5" />
                        </button>
                        <button
                          type="button"
                          title="生成配对码"
                          onClick={() => {
                            setMobileSidebarOpen(false);
                            void activeApi.createPairingCode("Apsis Web / 移动设备").then((res) => {
                              setPairDialog({
                                hostName: activeHostLabel,
                                code: res.code,
                                pairLink: res.pairLink,
                                expiresAt: res.expiresAt,
                              });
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
                          title="移除当前宿主机"
                          onClick={() =>
                            setPendingDisconnectHost({
                              envId: activeEnvId,
                              label: activeHostLabel,
                              isMultiHost,
                            })
                          }
                          className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--danger)]"
                        >
                          <LogOut className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  </div>
                }
                onSelectThread={handleSelectEnvThread}
                onGoHome={() => setActiveThreadId(null)}
                onOpenImport={() => {
                  setAutomationTab("import");
                  setMainView("automation");
                  setMobileSidebarOpen(false);
                }}
                onThreadCreated={(envId, t) => {
                  handleSelectEnvThread(envId, t.id);
                  void fetchBootstrapForEnv(envId, false);
                }}
                onRefreshBootstrap={handleRefreshBootstrap}
                onPatchThread={async (envId, tid, patch) => {
                  const targetApi = apiByEnv[envId];
                  if (!targetApi) return;
                  await targetApi.patchThread(tid, patch);
                  await fetchBootstrapForEnv(envId, Boolean(patch.archived === false));
                }}
                onDeleteThread={async (envId, tid) => {
                  const targetApi = apiByEnv[envId];
                  if (!targetApi) return;
                  await targetApi.deleteThread(tid);
                  if (activeEnvId === envId && activeThreadId === tid) setActiveThreadId(null);
                  await fetchBootstrapForEnv(envId, false);
                }}
                onOpenHandoff={(envId, t) => {
                  setMobileSidebarOpen(false);
                  setHandoffTarget({ envId, thread: t });
                }}
              />

              <ChatStage
                api={activeApi}
                hostname={activeBootstrap?.hostname || activeHost.hostname || ""}
                activeHost={activeHost}
                environments={envStore.hosts}
                runtimeByEnv={runtimeByEnv}
                detail={threadDetail}
                loading={loadingThread}
                loadError={threadLoadError}
                projects={activeBootstrap?.projects ?? []}
                threads={activeBootstrap?.threads ?? []}
                channels={activeBootstrap?.channels ?? []}
                models={activeBootstrap?.models ?? []}
                harnessModels={activeBootstrap?.harnessModels}
                commands={activeBootstrap?.commands ?? []}
                agyCommands={activeBootstrap?.agyCommands ?? []}
                queue={queue}
                inspectorOpen={inspectorOpen}
                draftInsertText={draftInsertText}
                onDraftInsertConsumed={() => setDraftInsertText(null)}
                onOpenMobileMenu={() => setMobileSidebarOpen(true)}
                onToggleInspector={() => setInspectorOpen((v) => !v)}
                onOpenInspectorTab={(tab) => {
                  setInspectorOpen(true);
                  setInspectorTab(tab);
                }}
                onPatchThread={async (patch) => {
                  if (!activeEnvId || !activeThreadId) return;
                  await activeApi.patchThread(activeThreadId, patch);
                  await Promise.all([
                    loadThreadDetail(activeEnvId, activeThreadId),
                    fetchBootstrapForEnv(activeEnvId, Boolean(patch.archived === false)),
                  ]);
                }}
                onOpenArtifact={(artId) => {
                  setInspectorOpen(true);
                  setInspectorTab("artifacts");
                  setSelectedArtifactId(artId);
                }}
                onOpenRemotePreview={(url) => {
                  setInspectorOpen(true);
                  setInspectorTab("preview");
                  setPreviewTargetUrl(url);
                }}
                onSelectThread={(tid) => handleSelectEnvThread(activeEnvId, tid)}
                onSelectEnvThread={handleSelectEnvThread}
                onChangeTargetEnv={handleActivateHost}
                onOpenAddHost={() => setShowAddHostModal(true)}
                onOpenManageHosts={() => setShowHostFleetModal(true)}
                onOpenHandoff={(t) => setHandoffTarget({ envId: activeEnvId, thread: t })}
                voiceCallSnapshot={voiceSnapshot}
                onOpenVoiceCall={(t) => {
                  voiceControllerRef.current?.clearTranscriptIfDifferentThread(t.id);
                  setVoiceModalTarget({
                    envId: activeEnvId,
                    threadId: t.id,
                    threadTitle: t.title,
                    hostLabel: activeHostLabel,
                  });
                }}
                onOpenSwarmBoard={(t, snap, intent) =>
                  setSwarmModalTarget({
                    envId: activeEnvId,
                    threadId: t.id,
                    threadTitle: t.title,
                    initialSnapshot: snap ?? null,
                    initialIntent: intent ?? null,
                  })
                }
                subscribeSwarmUpdated={subscribeSwarmUpdated}
                requestedSubagentId={requestedSubagentId}
                onRequestedSubagentConsumed={() => setRequestedSubagentId(null)}
                onQuickCreateThread={(prompt, pid) => handleQuickCreateAndSend(prompt, pid)}
                onForkThread={async (upToMessageId) => {
                  if (!activeEnvId || !activeThreadId) return;
                  const res = await activeApi.forkThread(activeThreadId, { upToMessageId });
                  await fetchBootstrapForEnv(activeEnvId, false);
                  handleSelectEnvThread(activeEnvId, res.thread.id);
                  setHandoffBanner(`已从该消息分叉新会话：${res.thread.title || res.thread.id.slice(0, 8)}`);
                }}
                onShowToast={(msg) => setHandoffBanner(msg)}
                onReloadThread={async () => {
                  if (activeEnvId && activeThreadId) await loadThreadDetail(activeEnvId, activeThreadId);
                }}
                onLoadOlder={async () => {
                  if (!activeThreadId || !threadDetail || threadDetail.messages.length === 0) return;
                  const oldest = threadDetail.messages[0];
                  const older = await activeApi.getOlderMessages(
                    activeThreadId,
                    oldest.createdAt,
                    oldest.id,
                    60,
                  );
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
                <Suspense
                  fallback={
                    <aside className="hidden w-[420px] shrink-0 items-center justify-center border-l border-[var(--border-subtle)] bg-[var(--bg-shell)] text-xs text-[var(--fg-muted)] lg:flex">
                      <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
                      加载工作区检查器…
                    </aside>
                  }
                >
                  <WorkspaceInspector
                    key={`${activeEnvId}:${activeThread.id}`}
                    api={activeApi}
                    hostLabel={activeHostLabel}
                    threadId={activeThread.id}
                    workspaceCwd={activeThread.worktreePath || activeThread.cwd}
                    theme={theme}
                    activeTab={inspectorTab}
                    selectedArtifactId={selectedArtifactId}
                    previewTargetUrl={previewTargetUrl}
                    onChangeTab={setInspectorTab}
                    onSelectArtifact={setSelectedArtifactId}
                    onChangePreviewUrl={setPreviewTargetUrl}
                    onInsertReference={(txt) => setDraftInsertText(txt)}
                    onSendArtifactAction={async (text) => {
                      const clean = text.trim();
                      if (!clean || !activeThread) return;
                      try {
                        await activeApi.sendMessage(activeThread.id, { text: clean, mode: "auto" });
                        setHandoffBanner(`已发送产物交互指令：${clean.slice(0, 48)}`);
                      } catch (err) {
                        setHandoffBanner(err instanceof Error ? err.message : "发送产物指令失败");
                      }
                    }}
                    onShowToast={(msg) => setHandoffBanner(msg)}
                    onClose={() => setInspectorOpen(false)}
                    subscribeTerminalOutput={subscribeTerminalOutput}
                    subscribeTerminalState={subscribeTerminalState}
                    subscribeWorkspaceChanged={subscribeWorkspaceChanged}
                    subscribeArtifactUpdated={subscribeArtifactUpdated}
                  />
                </Suspense>
              )}
            </>
          )}

          {mainView === "pulls" && (
            <Suspense fallback={<LazyViewFallback label="加载 PR 审阅收件箱…" />}>
              <PullRequestsView
                key={activeEnvId}
                api={activeApi}
                onHandoffToAgent={(pid, title, prompt) => handleQuickCreateAndSend(prompt, pid, false, title)}
              />
            </Suspense>
          )}

          {mainView === "issues" && (
            <Suspense fallback={<LazyViewFallback label="加载 Issues…" />}>
              <IssuesView
                key={activeEnvId}
                api={activeApi}
                projects={activeBootstrap?.projects ?? []}
                onHandoffIssue={(pid, title, prompt) => handleQuickCreateAndSend(prompt, pid, true, title)}
              />
            </Suspense>
          )}

          {mainView === "usage" && (
            <Suspense fallback={<LazyViewFallback label="加载用量统计…" />}>
              <UsageView
                key={activeEnvId}
                api={activeApi}
                onOpenThread={(tid) => handleSelectEnvThread(activeEnvId, tid)}
              />
            </Suspense>
          )}

          {mainView === "automation" && (
            <Suspense fallback={<LazyViewFallback label="加载自动化与会话导入…" />}>
              <AutomationView
                key={activeEnvId}
                api={activeApi}
                projects={activeBootstrap?.projects ?? []}
                homeDir={activeBootstrap?.homeDir}
                initialTab={automationTab}
                onOpenThread={(tid) => handleSelectEnvThread(activeEnvId, tid)}
                onRefreshBootstrap={() => void fetchBootstrapForEnv(activeEnvId, false)}
              />
            </Suspense>
          )}

          {mainView === "settings" && (
            <Suspense fallback={<LazyViewFallback label="加载设置中心…" />}>
              <SettingsView
                key={activeEnvId}
                api={activeApi}
                channels={activeBootstrap?.channels ?? []}
                onChannelsUpdated={handleChannelsUpdatedForActiveEnv}
                onRefreshBootstrap={() => void fetchBootstrapForEnv(activeEnvId, false)}
              />
            </Suspense>
          )}
        </div>
      </div>

      {/* Mobile Bottom Navigation Bar */}
      {showMobileBottomBar && (
        <nav
          aria-label="主导航"
          className="luminous-glass safe-bottom flex shrink-0 items-center justify-around border-x-0 border-b-0 px-1 pt-1.5 pb-[max(0.45rem,env(safe-area-inset-bottom))] md:hidden"
        >
          {(
            [
              ["chat", "对话", MessageSquareText],
              ["pulls", "PR", GitPullRequest],
              ["issues", "Issues", CircleDot],
              ["automation", "自动化", CalendarClock],
              ["usage", "用量", BarChart3],
              ["settings", "设置", Settings],
            ] as const
          ).map(([id, label, Icon]) => (
            <button
              key={id}
              type="button"
              onClick={() => setMainView(id)}
              className={`relative flex min-h-[44px] min-w-0 flex-1 flex-col items-center justify-center gap-0.5 rounded-xl px-1 py-1 text-[10px] font-medium transition ${
                mainView === id ? "text-[var(--accent)]" : "text-[var(--fg-muted)]"
              }`}
            >
              <Icon className="h-4 w-4 shrink-0" />
              <span className="truncate">{label}</span>
              {id === "chat" && fleet.attentionCount > 0 && (
                <span className="absolute top-1.5 right-1/4 h-1.5 w-1.5 rounded-full bg-[var(--warning)]" />
              )}
            </button>
          ))}
        </nav>
      )}

      {showAddHostModal && (
        <PairingGate
          mode="add"
          onCancel={() => setShowAddHostModal(false)}
          onConnected={handleConnectedAdditional}
        />
      )}

      {showHostFleetModal && (
        <Suspense fallback={null}>
          <HostFleetModal
            hosts={envStore.hosts}
            activeEnvId={activeEnvId}
            runtimeByEnv={runtimeByEnv}
            onClose={() => setShowHostFleetModal(false)}
            onAddHost={() => setShowAddHostModal(true)}
            onActivateHost={handleActivateHost}
            onRefreshHost={(envId) => fetchBootstrapForEnv(envId, false)}
            onUpdateHostMeta={(envId, patch) =>
              setEnvStore((prev) => ({
                ...prev,
                hosts: updateEnvironmentHostMeta(prev.hosts, envId, patch),
              }))
            }
            onRemoveHost={handleRemoveHost}
          />
        </Suspense>
      )}

      {handoffTarget && (
        <Suspense fallback={null}>
          <ThreadHandoffModal
            sourceEnvId={handoffTarget.envId}
            thread={handoffTarget.thread}
            environments={envStore.hosts}
            runtimeByEnv={runtimeByEnv}
            apiByEnv={apiByEnv}
            onClose={() => setHandoffTarget(null)}
            onOpenAddHost={() => setShowAddHostModal(true)}
            onHandoffComplete={(targetEnvId, result, targetHostName) => {
              setHandoffTarget(null);
              void fetchBootstrapForEnv(targetEnvId, false);
              if (handoffTarget.envId !== targetEnvId) {
                void fetchBootstrapForEnv(handoffTarget.envId, false);
              }
              handleSelectEnvThread(targetEnvId, result.thread.id);
              const parts = [
                `已移交至 ${targetHostName}`,
                result.worktreeCreated ? "已建隔离 Worktree" : null,
                result.gitReport.commitsFetched ? "已同步未推送提交" : null,
                result.gitReport.patchApplied ? "已还原改动" : null,
                result.gitReport.restoredUntrackedCount > 0
                  ? `+${result.gitReport.restoredUntrackedCount} 新文件`
                  : null,
                `${result.importedMessages} 条消息`,
                result.importedTodos > 0 ? `${result.importedTodos} 条待办` : null,
              ].filter(Boolean);
              setHandoffBanner(parts.join(" · "));
            }}
          />
        </Suspense>
      )}

      {/* Milestone 3: Floating Trusted-Device Approval Overlay (across ALL connected hosts) */}
      {allPendingJoins.length > 0 && (
        <div className="safe-top fixed top-3 right-3 z-50 flex w-[min(360px,calc(100vw-1.5rem))] flex-col gap-2">
          {allPendingJoins.slice(0, 3).map(({ envId, host, hostName, request }) => {
            const busy = joinDecisionBusyId === request.id;
            return (
              <div
                key={`${envId}:${request.id}`}
                className="luminous-glass animate-bloom rounded-2xl border border-[var(--accent-border)] p-3.5 text-xs shadow-2xl"
              >
                <div className="flex items-start justify-between gap-2">
                  <div className="flex min-w-0 items-center gap-1.5">
                    <ShieldCheck className="h-4 w-4 shrink-0 text-[var(--accent)]" />
                    <span className="truncate font-semibold text-[var(--fg-primary)]">
                      新设备请求入网审批
                    </span>
                  </div>
                  <span className="inline-flex max-w-[130px] shrink-0 items-center gap-1 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[10px] font-medium text-[var(--fg-secondary)]">
                    <span
                      className="h-1.5 w-1.5 shrink-0 rounded-full"
                      style={{ backgroundColor: host.badgeColorHex }}
                    />
                    <span className="truncate">{hostName}</span>
                  </span>
                </div>

                <div className="mt-2 flex items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/85 px-3 py-2">
                  <div className="min-w-0">
                    <div className="truncate text-xs font-medium text-[var(--fg-primary)]">
                      {request.deviceLabel}
                    </div>
                    <div className="truncate text-[10.5px] text-[var(--fg-muted)]">
                      {request.clientPlatform} · {request.remoteIp}
                    </div>
                  </div>
                  <div className="shrink-0 rounded-lg border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2.5 py-1 font-mono-tabular text-sm font-bold tracking-widest text-[var(--accent)]">
                    {request.verificationCode}
                  </div>
                </div>

                <div className="mt-2.5 flex items-center justify-end gap-1.5">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={async () => {
                      const targetApi = apiByEnv[envId];
                      if (!targetApi) return;
                      setJoinDecisionBusyId(request.id);
                      try {
                        const res = await targetApi.denyDeviceJoin(request.id);
                        setPendingJoinByEnv((prev) => ({ ...prev, [envId]: res.pendingRequests }));
                        setHandoffBanner(`已拒绝「${request.deviceLabel}」接入 ${hostName}`);
                      } catch (err) {
                        setHandoffBanner(err instanceof Error ? err.message : "拒绝入网失败");
                      } finally {
                        setJoinDecisionBusyId(null);
                      }
                    }}
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:text-[var(--danger)] disabled:opacity-50"
                  >
                    拒绝
                  </button>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={async () => {
                      const targetApi = apiByEnv[envId];
                      if (!targetApi) return;
                      setJoinDecisionBusyId(request.id);
                      try {
                        const res = await targetApi.approveDeviceJoin(request.id);
                        setPendingJoinByEnv((prev) => ({ ...prev, [envId]: res.pendingRequests }));
                        setHandoffBanner(`已批准「${request.deviceLabel}」免密接入 ${hostName}`);
                      } catch (err) {
                        setHandoffBanner(err instanceof Error ? err.message : "批准入网失败");
                      } finally {
                        setJoinDecisionBusyId(null);
                      }
                    }}
                    className="rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white shadow-xs transition hover:bg-[var(--accent-hover)] disabled:opacity-50"
                  >
                    批准入网
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}

      {pendingDisconnectHost && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="退出宿主机连接确认"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
          onClick={() => setPendingDisconnectHost(null)}
        >
          <div
            onClick={(e) => e.stopPropagation()}
            className="luminous-glass animate-bloom w-full max-w-sm rounded-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] p-5 shadow-2xl"
          >
            <div className="flex items-start justify-between gap-2">
              <div className="flex items-center gap-2">
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-[var(--danger-soft)] text-[var(--danger)]">
                  <LogOut className="h-4 w-4" />
                </span>
                <div>
                  <h3 className="text-sm font-semibold text-[var(--fg-primary)]">
                    {pendingDisconnectHost.isMultiHost ? "移除宿主机连接" : "退出宿主机连接"}
                  </h3>
                  <p className="mt-0.5 text-[11px] text-[var(--fg-muted)]">
                    {pendingDisconnectHost.label}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setPendingDisconnectHost(null)}
                aria-label="关闭"
                className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <p className="mt-3 text-xs leading-relaxed text-[var(--fg-secondary)]">
              {pendingDisconnectHost.isMultiHost
                ? `确认移除当前宿主机「${pendingDisconnectHost.label}」的连接凭证？（其余已配对宿主机仍保持在线）`
                : `确认退出宿主机「${pendingDisconnectHost.label}」？退出后需重新输入配对码或令牌接入。`}
            </p>
            <div className="mt-4 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingDisconnectHost(null)}
                className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-1.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
              >
                取消
              </button>
              <button
                type="button"
                onClick={() => {
                  const target = pendingDisconnectHost.envId;
                  setPendingDisconnectHost(null);
                  handleRemoveHost(target);
                }}
                className="inline-flex items-center gap-1 rounded-xl bg-[var(--danger)] px-3.5 py-1.5 text-xs font-semibold text-white transition hover:brightness-110"
              >
                <LogOut className="h-3.5 w-3.5" />
                {pendingDisconnectHost.isMultiHost ? "确认移除" : "确认退出"}
              </button>
            </div>
          </div>
        </div>
      )}

      <AppDialogHost />

      {handoffBanner && (
        <div className="fixed bottom-4 left-1/2 z-50 flex max-w-[92vw] -translate-x-1/2 items-center gap-2.5 rounded-2xl border border-[var(--accent-border)] bg-[var(--bg-card)] px-4 py-2.5 text-xs font-medium text-[var(--fg-primary)] shadow-2xl">
          <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--success)]" />
          <span className="truncate">{handoffBanner}</span>
          <button
            type="button"
            onClick={() => setHandoffBanner(null)}
            className="shrink-0 rounded-lg p-0.5 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
      )}

      {voiceModalTarget && (() => {
        const serverSupportsOpus =
          !voiceHealth?.supportedCodecs?.length ||
          voiceHealth.supportedCodecs.includes("opus");
        return (
          <Suspense fallback={null}>
            <HubVoiceCallModal
              open={true}
              threadTitle={
                voiceSnapshot.isLive && voiceSnapshot.activeThreadTitle
                  ? voiceSnapshot.activeThreadTitle
                  : voiceModalTarget.threadTitle
              }
              hostLabel={
                voiceSnapshot.isLive && voiceSnapshot.activeHostLabel
                  ? voiceSnapshot.activeHostLabel
                  : voiceModalTarget.hostLabel
              }
              snapshot={voiceSnapshot}
              voices={voiceHealth?.voices ?? DEFAULT_HUB_VOICE_PRESETS}
              hubVoiceReady={voiceHealthLoading ? true : Boolean(voiceHealth?.ready)}
              serverSupportsOpus={serverSupportsOpus}
              healthLoading={voiceHealthLoading}
              onSelectVoice={(voiceName) => voiceControllerRef.current?.selectVoice(voiceName)}
              onSelectSpeed={(speed) => voiceControllerRef.current?.setPlaybackSpeed(speed)}
              onToggleDsp={(enabled) => voiceControllerRef.current?.setDspEnabled(enabled)}
              onToggleLowBandwidthOpus={(enabled) =>
                voiceControllerRef.current?.setLowBandwidthOpus(enabled)
              }
              onStartCall={() => {
                const targetHost =
                  envStore.hosts.find((h) => h.id === voiceModalTarget.envId) ?? activeHost;
                if (!targetHost) return;
                void voiceControllerRef.current?.startCall({
                  baseUrl: targetHost.baseUrl,
                  token: targetHost.token,
                  envId: targetHost.id,
                  hostLabel: voiceModalTarget.hostLabel,
                  threadId: voiceModalTarget.threadId,
                  threadTitle: voiceModalTarget.threadTitle,
                  keepTranscript: voiceSnapshot.phase === "error",
                  resetElapsed: true,
                  serverSupportsOpus,
                });
              }}
              onHangup={() => voiceControllerRef.current?.stopCall(true)}
              onToggleMute={() => voiceControllerRef.current?.toggleMute()}
              onToggleSpeakerMute={() => voiceControllerRef.current?.toggleSpeakerMute()}
              onSendText={(text) => voiceControllerRef.current?.sendTextTranscript(text)}
              onMinimize={() => setVoiceModalTarget(null)}
              onClose={() => setVoiceModalTarget(null)}
            />
          </Suspense>
        );
      })()}

      {voiceSnapshot.isLive && !voiceModalTarget && (
        <Suspense fallback={null}>
          <HubVoiceCallMiniPill
            snapshot={voiceSnapshot}
            voices={voiceHealth?.voices ?? DEFAULT_HUB_VOICE_PRESETS}
            onExpand={() =>
              setVoiceModalTarget({
                envId: voiceSnapshot.activeEnvId || activeEnvId,
                threadId: voiceSnapshot.activeThreadId || activeThreadId || "",
                threadTitle: voiceSnapshot.activeThreadTitle || activeThread?.title || "Hub 实时语音通话",
                hostLabel: voiceSnapshot.activeHostLabel || activeHostLabel,
              })
            }
            onToggleMute={() => voiceControllerRef.current?.toggleMute()}
            onHangup={() => voiceControllerRef.current?.stopCall(true)}
          />
        </Suspense>
      )}

      {swarmModalTarget && (() => {
        const targetApi = apiByEnv[swarmModalTarget.envId] ?? activeApi;
        if (!targetApi) return null;
        return (
          <Suspense fallback={null}>
            <HubSwarmBoardModal
              key={`${swarmModalTarget.envId}:${swarmModalTarget.threadId}`}
              api={targetApi}
              threadId={swarmModalTarget.threadId}
              threadTitle={swarmModalTarget.threadTitle}
              initialSnapshot={swarmModalTarget.initialSnapshot}
              initialIntent={swarmModalTarget.initialIntent}
              subscribeSwarmUpdated={subscribeSwarmUpdated}
              onInsertDraft={(text) => {
                setSwarmModalTarget(null);
                if (swarmModalTarget.envId !== activeEnvId || swarmModalTarget.threadId !== activeThreadId) {
                  handleSelectEnvThread(swarmModalTarget.envId, swarmModalTarget.threadId);
                }
                setDraftInsertText(text);
              }}
              onSelectRecentSwarm={(coordinatorConvId) => {
                const targetRuntime = runtimeByEnv[swarmModalTarget.envId];
                const allEnvThreads = [
                  ...(targetRuntime?.bootstrap?.threads ?? []),
                  ...(targetRuntime?.archivedThreads ?? []),
                ];
                const matched = allEnvThreads.find(
                  (t) =>
                    t.agySessionId === coordinatorConvId ||
                    t.swarmSummary?.coordinatorConvId === coordinatorConvId,
                );
                if (!matched) return false;
                handleSelectEnvThread(swarmModalTarget.envId, matched.id);
                setSwarmModalTarget({
                  envId: swarmModalTarget.envId,
                  threadId: matched.id,
                  threadTitle: matched.title,
                  initialSnapshot: null,
                  initialIntent: { tab: "overview" },
                });
                return true;
              }}
              onClose={() => setSwarmModalTarget(null)}
            />
          </Suspense>
        );
      })()}

      {pairDialog && (
        <div
          role="dialog"
          aria-modal="true"
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
          onClick={() => setPairDialog(null)}
        >
          <div
            className="luminous-glass animate-bloom w-full max-w-md space-y-3 rounded-2xl p-5 text-xs shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-semibold">
                {pairDialog.hostName} · 一次性配对凭证（30 分钟有效）
              </h3>
              <button
                type="button"
                onClick={() => setPairDialog(null)}
                className="text-[var(--fg-muted)]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="select-all rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] p-3 text-center font-mono-tabular text-xl font-bold tracking-widest text-[var(--accent)]">
              {pairDialog.code}
            </div>
            <div className="space-y-1">
              <div className="text-[var(--fg-muted)]">配对深链：</div>
              <code className="block select-all break-all rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)] p-2.5 font-mono-tabular text-[11px]">
                {pairDialog.pairLink}
              </code>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
