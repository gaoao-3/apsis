import {
  lazy,
  memo,
  Suspense,
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ClipboardEvent,
  type DragEvent,
  type KeyboardEvent,
  type RefObject,
} from "react";
import { createPortal } from "react-dom";
import {
  AlertTriangle,
  ArrowDown,
  ArrowRightLeft,
  Bell,
  BookOpen,
  Bot,
  Brain,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  Circle,
  Clock,
  Columns2,
  Copy,
  Cpu,
  Download,
  FileCode2,
  GitBranch,
  GitFork,
  History,
  ListTodo,
  Loader2,
  Menu,
  MessageSquare,
  MessageSquarePlus,
  Minimize2,
  Moon,
  MoreHorizontal,
  PanelRight,
  Paperclip,
  PauseCircle,
  Phone,
  Plus,
  Quote,
  RefreshCw,
  RotateCcw,
  Search,
  Send,
  Server,
  ShieldAlert,
  Sparkles,
  Square,
  Swords,
  Trash2,
  Users,
  Wrench,
  X,
  ZoomIn,
  ZoomOut,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import {
  aggregateThreadsAcrossEnvs,
  computeFleetSummary,
  displayHostName,
  isThreadSwarmAlert,
  prioritizeRecentThreads,
  type EnvironmentRuntimeState,
  type SavedEnvironmentHost,
} from "../lib/environments";
import { copyTextToClipboard, formatBytes, formatRelativeTime, formatTokens, formatUsd } from "../lib/format";
import { extractHubStepIndexFromMessageId } from "../lib/lineDiff";
import { applyAtMentionReplacement, extractAtMentionAtCursor } from "../lib/markdownHelpers";
import { computeFixedPopoverLayout, type ComputedPopoverStyle } from "../lib/popover";
import {
  BUILTIN_SWARM_SLASH_COMMAND,
  deriveSwarmSummaryBadge,
  getSummaryTotalWorkers,
  isSwarmToolCall,
  normalizeSwarmModalTab,
  parseSwarmSidecarUri,
  parseSwarmToolCallMeta,
  type SwarmBoardOpenIntent,
} from "../lib/swarm";
import { formatFriendlyModelName } from "../lib/threadInfo";
import { reconcileVisibleMessagesAndLiveStream } from "../lib/timeline";
import { formatWebVoiceDuration, type WebVoiceCallSnapshot } from "../lib/voiceCall";
import type {
  AttachmentRef,
  ChannelRecord,
  LiveStreamState,
  ModelDescriptor,
  PendingUiRequest,
  ProjectRecord,
  QueuedMessageRecord,
  SlashCommandDescriptor,
  SubagentSummary,
  SubagentTranscript,
  SwarmSnapshot,
  SwarmUpdatedWsEvent,
  ThinkingLevel,
  ThreadDetail,
  ThreadMessage,
  ThreadSummary,
  TodoItem,
  ToolCallRecord,
} from "../types/api";
import { MarkdownRenderer } from "./MarkdownRenderer";
import type { HubToolsTab } from "./HubToolsDrawerModal";
import type { TurnDiffFallbackFile } from "./HubTurnDiffModal";
import type { InspectorTab } from "./WorkspaceInspector";

const agyModelsCache = new WeakMap<ApsisApiClient, ModelDescriptor[]>();

const ChatThreadInfoModal = lazy(() =>
  import("./ChatThreadInfoModal").then((m) => ({ default: m.ChatThreadInfoModal })),
);
const HubToolsDrawerModal = lazy(() =>
  import("./HubToolsDrawerModal").then((m) => ({ default: m.HubToolsDrawerModal })),
);
const HubRevertModal = lazy(() =>
  import("./HubRevertModal").then((m) => ({ default: m.HubRevertModal })),
);
const HubTurnDiffModal = lazy(() =>
  import("./HubTurnDiffModal").then((m) => ({ default: m.HubTurnDiffModal })),
);
const HubBattleModal = lazy(() =>
  import("./HubBattleModal").then((m) => ({ default: m.HubBattleModal })),
);

const DRAFTS_STORAGE_KEY = "apsis.web.drafts.v1";

function loadSavedDrafts(): Record<string, string> {
  if (typeof window === "undefined") return {};
  try {
    const raw = window.localStorage.getItem(DRAFTS_STORAGE_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed)
      ? (parsed as Record<string, string>)
      : {};
  } catch {
    return {};
  }
}

function saveDraftForThread(drafts: Record<string, string>, threadId: string, text: string): Record<string, string> {
  const next = { ...drafts };
  if (text.trim()) {
    next[threadId] = text;
  } else {
    delete next[threadId];
  }
  const keys = Object.keys(next);
  if (keys.length > 40) {
    for (const oldKey of keys.slice(0, keys.length - 40)) {
      delete next[oldKey];
    }
  }
  if (typeof window !== "undefined") {
    try {
      window.localStorage.setItem(DRAFTS_STORAGE_KEY, JSON.stringify(next));
    } catch {
      // ignore storage errors
    }
  }
  return next;
}

interface ChatStageProps {
  api: ApsisApiClient;
  hostname?: string;
  activeHost?: SavedEnvironmentHost | null;
  environments?: SavedEnvironmentHost[];
  runtimeByEnv?: Record<string, EnvironmentRuntimeState>;
  detail: ThreadDetail | null;
  loading: boolean;
  loadError?: string | null;
  projects: ProjectRecord[];
  threads: ThreadSummary[];
  channels: ChannelRecord[];
  models: ModelDescriptor[];
  harnessModels?: Record<string, ModelDescriptor[]>;
  commands: SlashCommandDescriptor[];
  agyCommands: SlashCommandDescriptor[];
  queue: QueuedMessageRecord[];
  inspectorOpen: boolean;
  draftInsertText: string | null;
  onDraftInsertConsumed: () => void;
  onOpenMobileMenu?: () => void;
  onToggleInspector: () => void;
  onOpenInspectorTab?: (tab: InspectorTab) => void;
  onPatchThread?: (patch: { title?: string; pinned?: boolean; archived?: boolean }) => Promise<void>;
  onOpenArtifact: (artifactId: string) => void;
  onOpenRemotePreview?: (url: string) => void;
  onSelectThread: (threadId: string) => void;
  onSelectEnvThread?: (envId: string, threadId: string) => void;
  onChangeTargetEnv?: (envId: string) => void;
  onOpenAddHost?: () => void;
  onOpenManageHosts?: () => void;
  onOpenHandoff?: (thread: ThreadSummary) => void;
  voiceCallSnapshot?: WebVoiceCallSnapshot | null;
  onOpenVoiceCall?: (thread: ThreadSummary) => void;
  onOpenSwarmBoard?: (
    thread: ThreadSummary,
    snapshot?: SwarmSnapshot | null,
    intent?: SwarmBoardOpenIntent | null,
  ) => void;
  subscribeSwarmUpdated?: (cb: (ev: SwarmUpdatedWsEvent) => void) => () => void;
  requestedSubagentId?: string | null;
  onRequestedSubagentConsumed?: () => void;
  onQuickCreateThread: (prompt: string, projectId?: string | null) => Promise<void>;
  onForkThread?: (upToMessageId: string) => Promise<void>;
  onShowToast?: (msg: string) => void;
  onReloadThread: () => Promise<void>;
  onLoadOlder: () => Promise<void>;
}

export function ChatStage({
  api,
  hostname,
  activeHost,
  environments,
  runtimeByEnv,
  detail,
  loading,
  loadError,
  projects,
  threads,
  channels,
  models,
  harnessModels,
  commands,
  agyCommands,
  queue,
  inspectorOpen,
  draftInsertText,
  onDraftInsertConsumed,
  onOpenMobileMenu,
  onToggleInspector,
  onOpenInspectorTab,
  onPatchThread,
  onOpenArtifact,
  onOpenRemotePreview,
  onSelectThread,
  onSelectEnvThread,
  onChangeTargetEnv,
  onOpenAddHost,
  onOpenManageHosts,
  onOpenHandoff,
  voiceCallSnapshot,
  onOpenVoiceCall,
  onOpenSwarmBoard,
  subscribeSwarmUpdated,
  requestedSubagentId,
  onRequestedSubagentConsumed,
  onQuickCreateThread,
  onForkThread,
  onShowToast,
  onReloadThread,
  onLoadOlder,
}: ChatStageProps) {
  const [input, setInput] = useState("");
  const [cursorPos, setCursorPos] = useState(0);
  const [slashDismissed, setSlashDismissed] = useState(false);
  const [sendMode, setSendMode] = useState<"steer" | "follow_up">("follow_up");
  const [sending, setSending] = useState(false);
  const [attachments, setAttachments] = useState<AttachmentRef[]>([]);
  const [uploading, setUploading] = useState(false);
  const [draggingFile, setDraggingFile] = useState(false);
  const [showModelMenu, setShowModelMenu] = useState(false);
  const [showHeaderToolsMenu, setShowHeaderToolsMenu] = useState(false);
  const [agyModels, setAgyModels] = useState<ModelDescriptor[]>(() => agyModelsCache.get(api) ?? []);
  const [agyModelsLoading, setAgyModelsLoading] = useState(false);
  const [showThreadInfoModal, setShowThreadInfoModal] = useState(false);
  const [hubToolsTab, setHubToolsTab] = useState<HubToolsTab | null>(null);
  const [showBattleModal, setShowBattleModal] = useState(false);
  const [turnDiffIntent, setTurnDiffIntent] = useState<{
    stepIndex: number | null;
    fallbackFiles: TurnDiffFallbackFile[];
    focusPath?: string | null;
  } | null>(null);
  const [revertMessageId, setRevertMessageId] = useState<string | null>(null);
  const [flashMessageId, setFlashMessageId] = useState<string | null>(null);
  const [showTodos, setShowTodos] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState("");
  const [searchMatchIdx, setSearchMatchIdx] = useState(0);
  const [liveSubagents, setLiveSubagents] = useState<SubagentSummary[]>([]);
  const [openSubagentId, setOpenSubagentId] = useState<string | null>(null);
  const [swarmSnapshot, setSwarmSnapshot] = useState<SwarmSnapshot | null>(null);
  const [lightboxAttachment, setLightboxAttachment] = useState<AttachmentRef | null>(null);
  const [atMatches, setAtMatches] = useState<string[]>([]);
  const [atSpan, setAtSpan] = useState<{ start: number; end: number } | null>(null);
  const [activeSuggestIdx, setActiveSuggestIdx] = useState(0);
  const [stickToBottom, setStickToBottom] = useState(true);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [homeProjectId, setHomeProjectId] = useState<string>(projects[0]?.id || "");
  const [statusError, setStatusError] = useState<string | null>(null);

  const scrollRef = useRef<HTMLDivElement | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const modelMenuBtnRef = useRef<HTMLButtonElement | null>(null);
  const headerToolsBtnRef = useRef<HTMLButtonElement | null>(null);
  const headerToolsMenuRef = useRef<HTMLDivElement | null>(null);
  const sendingRef = useRef(false);
  const dragDepthRef = useRef(0);
  const draftsRef = useRef<Record<string, string>>(loadSavedDrafts());
  const prevThreadIdRef = useRef<string | null>(null);
  const inputRef = useRef(input);
  inputRef.current = input;

  const thread = detail?.thread ?? null;
  useEffect(() => {
    const prevId = prevThreadIdRef.current;
    const nextId = thread?.id ?? null;
    if (prevId && prevId !== nextId) {
      draftsRef.current = saveDraftForThread(draftsRef.current, prevId, inputRef.current);
    }
    if (prevId !== nextId) {
      prevThreadIdRef.current = nextId;
      const restored = nextId ? draftsRef.current[nextId] ?? "" : "";
      setInput(restored);
      setCursorPos(restored.length);
      setSlashDismissed(false);
      setAtMatches([]);
      setAtSpan(null);
      setAttachments([]);
      setStatusError(null);
      setStickToBottom(true);
      setDraggingFile(false);
      dragDepthRef.current = 0;
      setSearchOpen(false);
      setSearchQuery("");
      setSearchMatchIdx(0);
    }
    setShowThreadInfoModal(false);
    setShowModelMenu(false);
    setShowHeaderToolsMenu(false);
    setHubToolsTab(null);
    setShowBattleModal(false);
    setTurnDiffIntent(null);
    setRevertMessageId(null);
    setFlashMessageId(null);
    setOpenSubagentId(null);
  }, [thread?.id]);
  const { visibleMessages, effectiveLiveStream } = useMemo(() => {
    if (!detail) {
      return { visibleMessages: [] as ThreadMessage[], effectiveLiveStream: null as ThreadDetail["liveStream"] };
    }
    return reconcileVisibleMessagesAndLiveStream(detail.messages, detail.liveStream);
  }, [detail]);
  const isRunning = thread?.status === "running" || Boolean(effectiveLiveStream);
  const supportsSubagents = thread?.engine === "agy" || thread?.engine === "pi";
  const isHubThread = useMemo(() => {
    if (!thread) return false;
    if (thread.channelId === "agy-hub") return true;
    return channels.some(
      (c) => c.id === thread.channelId && c.driver === "agy" && c.config.transport === "hub",
    );
  }, [thread, channels]);
  const isHubSwarmCapable = useMemo(() => {
    if (!thread) return false;
    if (thread.swarmSummary) return true;
    if (thread.channelId === "agy-hub") return true;
    if (
      channels.some(
        (c) => c.id === thread.channelId && c.driver === "agy" && c.config.transport === "hub",
      )
    ) {
      return true;
    }
    return thread.engine === "agy" && Boolean(thread.agySessionId);
  }, [thread, channels]);

  const hasSwarmSignalInMessages = useMemo(() => {
    if (!detail) return false;
    const isSwarmTool = (name: string) => {
      const n = name.trim().toLowerCase();
      return n === "swarm" || n === "post_message" || n === "read_board" || n === "swarm_wait";
    };
    if (detail.liveStream) {
      if (detail.liveStream.toolCalls.some((tc) => isSwarmTool(tc.toolName))) return true;
      if (/sidecar:\/\/swarm/i.test(detail.liveStream.text)) return true;
    }
    for (let i = detail.messages.length - 1; i >= 0; i--) {
      const m = detail.messages[i];
      if (m.toolCalls.some((tc) => isSwarmTool(tc.toolName))) return true;
      if (/sidecar:\/\/swarm/i.test(m.text)) return true;
    }
    return false;
  }, [detail]);

  // Honor external request to open a specific subagent/swarm member transcript
  useEffect(() => {
    if (requestedSubagentId) {
      setOpenSubagentId(requestedSubagentId);
      onRequestedSubagentConsumed?.();
    }
  }, [requestedSubagentId, onRequestedSubagentConsumed]);

  // Clear swarmSnapshot ONLY when switching threads (never flicker on message arrival)
  useEffect(() => {
    setSwarmSnapshot(null);
  }, [thread?.id]);

  // Fetch & gently poll `/api/threads/:id/hub/swarm` + subscribe to live WS `swarm.updated`
  useEffect(() => {
    if (!thread || !isHubSwarmCapable) return;
    let cancelled = false;
    let timer: number | null = null;
    const pollSwarm = async () => {
      try {
        const snap = await api.getThreadHubSwarm(thread.id);
        if (cancelled) return;
        setSwarmSnapshot(snap);
        if (snap.found && !snap.closed) {
          const fast = isRunning || snap.workingCount > 0;
          timer = window.setTimeout(() => void pollSwarm(), fast ? 5000 : 12000);
        } else if (!snap.found && (isRunning || hasSwarmSignalInMessages)) {
          timer = window.setTimeout(() => void pollSwarm(), 6000);
        }
      } catch {
        // ignore on older daemons
      }
    };
    void pollSwarm();
    const unsub = subscribeSwarmUpdated?.((ev) => {
      if (ev.threadId !== thread.id) return;
      if (timer !== null) {
        window.clearTimeout(timer);
        timer = null;
      }
      void pollSwarm();
    });
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
      unsub?.();
    };
  }, [api, thread?.id, isHubSwarmCapable, isRunning, hasSwarmSignalInMessages, subscribeSwarmUpdated]);

  const effectiveSwarmBadge = useMemo(
    () => deriveSwarmSummaryBadge(swarmSnapshot, thread?.swarmSummary),
    [swarmSnapshot, thread?.swarmSummary],
  );

  const openSwarmWithUri = (uri?: string, explicitIntent?: SwarmBoardOpenIntent | null) => {
    if (!thread || !onOpenSwarmBoard) return;
    const intent = explicitIntent ?? parseSwarmSidecarUri(uri);
    onOpenSwarmBoard(thread, swarmSnapshot, intent);
    if (uri && !explicitIntent && !effectiveSwarmBadge) {
      void api
        .resolveSwarmUri(uri)
        .then((res) => {
          if (!res.found) return;
          const resolvedIntent: SwarmBoardOpenIntent = {
            tab: normalizeSwarmModalTab(res.tab) ?? intent?.tab,
            channel: res.channel ?? intent?.channel ?? null,
            seq: res.seq ?? intent?.seq ?? null,
            member: res.member ?? intent?.member ?? null,
            rawUri: uri,
          };
          const targetThread =
            (res.threadId ? threads.find((t) => t.id === res.threadId) : null) ?? thread;
          onOpenSwarmBoard(targetThread, targetThread.id === thread.id ? swarmSnapshot : null, resolvedIntent);
        })
        .catch(() => {
          // ignore on older daemons
        });
    }
  };

  // Poll `/api/threads/:id/subagents` for Agy & Pi threads (fast when running, single fetch when idle)
  useEffect(() => {
    if (!thread || !supportsSubagents) {
      setLiveSubagents([]);
      return;
    }
    let cancelled = false;
    let timer: number | null = null;
    const poll = async () => {
      try {
        const res = await api.getSubagents(thread.id);
        if (cancelled) return;
        setLiveSubagents(res.subagents ?? []);
        const anyRunning = (res.subagents ?? []).some((s) => s.status === "running");
        if (isRunning || anyRunning) {
          timer = window.setTimeout(() => void poll(), 3000);
        }
      } catch {
        if (!cancelled) setLiveSubagents([]);
      }
    };
    void poll();
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [api, thread?.id, supportsSubagents, isRunning, detail?.messages.length]);

  const mergedSubagents = useMemo(() => {
    if (!detail) return [];
    const allToolCalls: ToolCallRecord[] = [];
    for (const m of detail.messages) {
      for (const tc of m.toolCalls) allToolCalls.push(tc);
    }
    if (detail.liveStream) {
      for (const tc of detail.liveStream.toolCalls) allToolCalls.push(tc);
    }
    return mergeWebSubagentRefs(extractWebSubagentRefs(allToolCalls, liveSubagents), liveSubagents);
  }, [detail, liveSubagents]);

  const lastAssistantMessageId = useMemo(() => {
    for (let i = visibleMessages.length - 1; i >= 0; i--) {
      if (visibleMessages[i].role === "assistant") return visibleMessages[i].id;
    }
    return null;
  }, [visibleMessages]);

  useEffect(() => {
    if (projects.length === 0) {
      if (homeProjectId) setHomeProjectId("");
      return;
    }
    if (!homeProjectId || !projects.some((p) => p.id === homeProjectId)) {
      setHomeProjectId(projects[0].id);
    }
  }, [projects, homeProjectId]);

  useEffect(() => {
    if (draftInsertText) {
      setInput((prev) => (prev ? `${prev}\n${draftInsertText}` : draftInsertText));
      onDraftInsertConsumed();
      textareaRef.current?.focus();
    }
  }, [draftInsertText, onDraftInsertConsumed]);

  // 自动跟随底部（仅当处于追底状态）
  useEffect(() => {
    if (!stickToBottom || !scrollRef.current) return;
    scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
  }, [detail?.messages.length, detail?.liveStream?.text, detail?.liveStream?.thinking, detail?.liveStream?.toolCalls.length, stickToBottom]);

  // Auto-resize textarea
  useEffect(() => {
    const ta = textareaRef.current;
    if (!ta) return;
    ta.style.height = "auto";
    ta.style.height = `${Math.min(200, Math.max(44, ta.scrollHeight))}px`;
  }, [input]);

  // @ 文件引用补全（按当前光标位置匹配，支持空 `@` 立即列出）
  useEffect(() => {
    if (!thread) {
      setAtMatches([]);
      setAtSpan(null);
      return;
    }
    const found = extractAtMentionAtCursor(input, cursorPos);
    if (!found) {
      setAtMatches([]);
      setAtSpan(null);
      return;
    }
    setAtSpan({ start: found.start, end: found.end });
    let active = true;
    const timer = window.setTimeout(() => {
      api
        .searchFiles(thread.id, found.query)
        .then((res) => {
          if (active) setAtMatches(res.files.slice(0, 8));
        })
        .catch(() => {
          if (active) setAtMatches([]);
        });
    }, 120);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [api, input, cursorPos, thread]);

  // Persist current thread draft lazily so reload/switch preserves work
  useEffect(() => {
    if (!thread?.id) return;
    const timer = window.setTimeout(() => {
      draftsRef.current = saveDraftForThread(draftsRef.current, thread.id, input);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [thread?.id, input]);

  // In-thread search matches & Cmd/Ctrl+F shortcut
  const searchMatchIds = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!searchOpen || !q) return [] as string[];
    const ids: string[] = [];
    for (const msg of visibleMessages) {
      const hitText = msg.text.toLowerCase().includes(q);
      const hitTools = msg.toolCalls.some(
        (tc) => tc.toolName.toLowerCase().includes(q) || tc.argsSummary.toLowerCase().includes(q),
      );
      if (hitText || hitTools) ids.push(msg.id);
    }
    return ids;
  }, [searchOpen, searchQuery, visibleMessages]);

  const activeSearchMatchId =
    searchMatchIds.length > 0
      ? searchMatchIds[Math.min(searchMatchIdx, searchMatchIds.length - 1)]
      : null;

  useEffect(() => {
    setSearchMatchIdx(0);
  }, [searchQuery]);

  useEffect(() => {
    if (!activeSearchMatchId || !scrollRef.current) return;
    const escaped =
      typeof CSS !== "undefined" && typeof CSS.escape === "function"
        ? CSS.escape(activeSearchMatchId)
        : activeSearchMatchId.replace(/"/g, '\\"');
    const target = scrollRef.current.querySelector<HTMLElement>(`[data-message-id="${escaped}"]`);
    if (target) {
      setStickToBottom(false);
      target.scrollIntoView({ behavior: "smooth", block: "center" });
    }
  }, [activeSearchMatchId, searchMatchIdx]);

  useEffect(() => {
    if (!thread) return;
    const onKeyDown = (e: globalThis.KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && !e.shiftKey && !e.altKey && e.key.toLowerCase() === "f") {
        e.preventDefault();
        setSearchOpen(true);
        window.setTimeout(() => {
          searchInputRef.current?.focus();
          searchInputRef.current?.select();
        }, 20);
      } else if (e.key === "Escape" && searchOpen) {
        setSearchOpen(false);
        setSearchQuery("");
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [thread, searchOpen]);

  const defaultChannelIsAgy = useMemo(() => {
    const def = channels.find((c) => c.enabled && c.isDefault) || channels.find((c) => c.enabled) || channels[0];
    return def?.driver === "agy";
  }, [channels]);

  const slashSuggestions = useMemo(() => {
    if (slashDismissed || !input.startsWith("/") || input.includes(" ")) return [];
    const q = input.slice(1).toLowerCase();
    const includeAgy = thread ? thread.engine === "agy" : defaultChannelIsAgy;
    const pool: SlashCommandDescriptor[] = includeAgy
      ? [BUILTIN_SWARM_SLASH_COMMAND, ...agyCommands, ...commands]
      : [...commands];
    const dedup = new Map<string, SlashCommandDescriptor>();
    for (const c of pool) {
      if (!dedup.has(c.name) || c.source !== "builtin") {
        dedup.set(c.name, c);
      }
    }
    return Array.from(dedup.values())
      .filter((c) => c.name.toLowerCase().includes(q) || c.description.toLowerCase().includes(q))
      .sort((a, b) => {
        const aExact = a.name.toLowerCase().startsWith(q) ? 0 : 1;
        const bExact = b.name.toLowerCase().startsWith(q) ? 0 : 1;
        if (aExact !== bExact) return aExact - bExact;
        if (a.name === "swarm") return -1;
        if (b.name === "swarm") return 1;
        return a.name.localeCompare(b.name);
      })
      .slice(0, 8);
  }, [slashDismissed, input, thread, defaultChannelIsAgy, agyCommands, commands]);

  useEffect(() => {
    setActiveSuggestIdx(0);
  }, [slashSuggestions.length, atMatches.length, input]);

  // Sync cached Antigravity models immediately on host switch & refresh in background
  useEffect(() => {
    const cached = agyModelsCache.get(api);
    if (cached && cached.length > 0) {
      setAgyModels(cached);
    }
    if (thread?.engine !== "agy") return;
    let alive = true;
    setAgyModelsLoading(!(cached && cached.length > 0));
    api
      .listAntigravityModels(false)
      .then(async (res) => {
        if (!alive) return;
        const list: ModelDescriptor[] = (res.models ?? [])
          .filter((m) => typeof m.modelId === "string" && m.modelId.trim().length > 0)
          .map((m) => ({
            provider: "agy",
            id: m.modelId.trim(),
            name: m.name?.trim() || formatFriendlyModelName(m.modelId.trim()),
            reasoning: true,
            supportsImage: true,
            contextWindow: typeof m.contextWindow === "number" ? m.contextWindow : 0,
            maxTokens: 0,
          }));
        if (list.length > 0) {
          agyModelsCache.set(api, list);
          setAgyModels(list);
          return;
        }
        if (isHubThread) {
          try {
            const hub = await api.getHubAccounts();
            if (!alive) return;
            const ids = Array.isArray(hub.availableModels) ? hub.availableModels : [];
            if (ids.length > 0) {
              const fallbackList = ids.map((id) => ({
                provider: "agy",
                id,
                name: formatFriendlyModelName(id),
                reasoning: true,
                supportsImage: true,
                contextWindow: 0,
                maxTokens: 0,
              }));
              agyModelsCache.set(api, fallbackList);
              setAgyModels(fallbackList);
            }
          } catch {
            // optional fallback
          }
        }
      })
      .catch(() => {
        // retain previous cached agyModels on transient error
      })
      .finally(() => {
        if (alive) setAgyModelsLoading(false);
      });
    return () => {
      alive = false;
    };
  }, [api, thread?.engine, isHubThread]);

  // Close header tools dropdown on outside click or Escape
  useEffect(() => {
    if (!showHeaderToolsMenu) return;
    const onPointerDown = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        headerToolsMenuRef.current?.contains(target) ||
        headerToolsBtnRef.current?.contains(target)
      ) {
        return;
      }
      setShowHeaderToolsMenu(false);
    };
    const onKeyDown = (e: globalThis.KeyboardEvent) => {
      if (e.key === "Escape") setShowHeaderToolsMenu(false);
    };
    document.addEventListener("mousedown", onPointerDown);
    window.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("mousedown", onPointerDown);
      window.removeEventListener("keydown", onKeyDown);
    };
  }, [showHeaderToolsMenu]);

  const availableModels = useMemo((): ModelDescriptor[] => {
    if (!thread) return models;
    if (thread.engine === "agy") {
      if (agyModels.length > 0) return agyModels;
      if (thread.modelId) {
        return [
          {
            provider: "agy",
            id: thread.modelId,
            name: formatFriendlyModelName(thread.modelId),
            reasoning: true,
            supportsImage: true,
            contextWindow: 0,
            maxTokens: 0,
          },
        ];
      }
      return [];
    }
    if (thread.engine !== "pi" && harnessModels?.[thread.engine]?.length) {
      return harnessModels[thread.engine];
    }
    return models;
  }, [thread, models, harnessModels, agyModels]);

  const historicalTodos = useMemo(
    () => extractHistoricalWebTodos(detail?.messages ?? []),
    [detail?.messages],
  );

  const fleetSummary = useMemo(() => {
    if (!environments || !runtimeByEnv) return null;
    return computeFleetSummary(environments, runtimeByEnv);
  }, [environments, runtimeByEnv]);

  const welcomeRecentItems = useMemo(() => {
    if (environments && runtimeByEnv && environments.length > 0) {
      const aggregated = aggregateThreadsAcrossEnvs(environments, runtimeByEnv, { scopeEnvId: "all" });
      return prioritizeRecentThreads(aggregated, environments.length > 1 ? 8 : 6);
    }
    return [];
  }, [environments, runtimeByEnv]);

  async function handleFilesUpload(fileList: FileList | File[] | null) {
    if (!fileList || fileList.length === 0) return;
    setUploading(true);
    setStatusError(null);
    try {
      const uploaded: AttachmentRef[] = [];
      for (const file of Array.from(fileList)) {
        uploaded.push(await api.uploadAttachment(file));
      }
      setAttachments((prev) => [...prev, ...uploaded]);
    } catch (err) {
      setStatusError(err instanceof Error ? err.message : "上传附件失败");
    } finally {
      setUploading(false);
    }
  }

  function handlePaste(e: ClipboardEvent<HTMLTextAreaElement>) {
    const items = e.clipboardData?.items;
    if (!items || items.length === 0) return;
    const pastedFiles: File[] = [];
    for (let i = 0; i < items.length; i++) {
      const item = items[i];
      if (item.kind === "file") {
        const f = item.getAsFile();
        if (f) pastedFiles.push(f);
      }
    }
    if (pastedFiles.length > 0) {
      e.preventDefault();
      void handleFilesUpload(pastedFiles);
    }
  }

  async function handleLoadOlderPreservingScroll() {
    if (loadingOlder) return;
    const el = scrollRef.current;
    const prevBottomOffset = el ? el.scrollHeight - el.scrollTop : null;
    setLoadingOlder(true);
    try {
      await onLoadOlder();
      if (el && prevBottomOffset !== null) {
        requestAnimationFrame(() => {
          el.scrollTop = Math.max(0, el.scrollHeight - prevBottomOffset);
        });
      }
    } finally {
      setLoadingOlder(false);
    }
  }

  async function handleSend(overrideText?: string) {
    if (sendingRef.current) return;
    const text = (overrideText ?? input).trim();
    if (!text && attachments.length === 0) return;
    sendingRef.current = true;
    setStatusError(null);
    setSending(true);
    try {
      if (!thread) {
        await onQuickCreateThread(text, homeProjectId || null);
        setInput("");
        return;
      }
      const attachmentIds = attachments.map((a) => a.id);
      if (isRunning && sendMode === "follow_up") {
        await api.addToQueue(thread.id, {
          text,
          mode: "follow_up",
          attachmentIds: attachmentIds.length > 0 ? attachmentIds : undefined,
        });
      } else {
        await api.sendMessage(thread.id, {
          text,
          mode: isRunning ? sendMode : "auto",
          attachmentIds,
        });
      }
      setInput("");
      setCursorPos(0);
      setSlashDismissed(false);
      draftsRef.current = saveDraftForThread(draftsRef.current, thread.id, "");
      setAttachments([]);
      setStickToBottom(true);
    } catch (err) {
      setStatusError(err instanceof Error ? err.message : "发送失败");
    } finally {
      sendingRef.current = false;
      setSending(false);
    }
  }

  // Stable refs/callbacks so memoized MessageBubble rows don't re-render while typing
  const sendRef = useRef(handleSend);
  sendRef.current = handleSend;
  const openSwarmRef = useRef(openSwarmWithUri);
  openSwarmRef.current = openSwarmWithUri;
  const forkRef = useRef(onForkThread);
  forkRef.current = onForkThread;
  const toastRef = useRef(onShowToast);
  toastRef.current = onShowToast;

  const stableOpenSwarm = useCallback(
    (uri?: string, intent?: SwarmBoardOpenIntent | null) => openSwarmRef.current(uri, intent),
    [],
  );
  const stablePreviewAttachment = useCallback((att: AttachmentRef) => setLightboxAttachment(att), []);
  const stableOpenSubagent = useCallback((childId: string) => setOpenSubagentId(childId), []);
  const stableSelectNextStep = useCallback((prompt: string) => {
    void sendRef.current(prompt);
  }, []);
  const stableQuoteMessage = useCallback((msg: ThreadMessage) => {
    const clean = msg.text.trim();
    if (!clean) return;
    const excerpt = clean
      .split("\n")
      .slice(0, 4)
      .map((line) => `> ${line}`)
      .join("\n");
    const block = `${excerpt}\n\n`;
    setInput((prev) => (prev.trim() ? `${prev}\n${block}` : block));
    setSlashDismissed(false);
    window.setTimeout(() => {
      const ta = textareaRef.current;
      if (ta) {
        ta.focus();
        ta.setSelectionRange(ta.value.length, ta.value.length);
        setCursorPos(ta.value.length);
      }
    }, 10);
  }, []);
  const stableResendMessage = useCallback((msg: ThreadMessage) => {
    const clean = msg.text.trim();
    if (!clean) return;
    void sendRef.current(clean);
  }, []);
  const stableForkFromMessage = useCallback(async (messageId: string) => {
    if (!forkRef.current) return;
    try {
      await forkRef.current(messageId);
    } catch (err) {
      toastRef.current?.(err instanceof Error ? err.message : "分叉会话失败");
    }
  }, []);
  const stableCopyMessage = useCallback((text: string) => {
    void copyTextToClipboard(text).then((ok) => {
      if (ok) toastRef.current?.("已复制消息全文");
    });
  }, []);
  const stableOpenRevert = useCallback((messageId: string) => {
    setRevertMessageId(messageId);
  }, []);
  const stableOpenTurnDiff = useCallback(
    (stepIndex: number | null, fallbackFiles: TurnDiffFallbackFile[], focusPath?: string | null) => {
      setTurnDiffIntent({ stepIndex, fallbackFiles, focusPath: focusPath ?? null });
    },
    [],
  );
  const jumpToMessageById = useCallback((messageId: string): boolean => {
    const container = scrollRef.current;
    if (!container) return false;
    const escaped =
      typeof CSS !== "undefined" && typeof CSS.escape === "function"
        ? CSS.escape(messageId)
        : messageId.replace(/"/g, '\\"');
    const target = container.querySelector<HTMLElement>(`[data-message-id="${escaped}"]`);
    if (!target) return false;
    setStickToBottom(false);
    target.scrollIntoView({ behavior: "smooth", block: "center" });
    setFlashMessageId(messageId);
    window.setTimeout(() => {
      setFlashMessageId((cur) => (cur === messageId ? null : cur));
    }, 2200);
    return true;
  }, []);

  function selectAtMatch(rel: string) {
    if (!atSpan) {
      setInput((prev) => prev.replace(/(^|\s)@[^\s@]*$/, `$1@${rel} `));
      setAtMatches([]);
      setAtSpan(null);
      textareaRef.current?.focus();
      return;
    }
    const { text: nextText, nextCursor } = applyAtMentionReplacement(input, atSpan, rel);
    setInput(nextText);
    setCursorPos(nextCursor);
    setAtMatches([]);
    setAtSpan(null);
    window.setTimeout(() => {
      const ta = textareaRef.current;
      if (ta) {
        ta.focus();
        ta.setSelectionRange(nextCursor, nextCursor);
      }
    }, 0);
  }

  function handleKeyDown(e: KeyboardEvent<HTMLTextAreaElement>) {
    const suggestionCount = slashSuggestions.length > 0 ? slashSuggestions.length : atMatches.length;
    if (suggestionCount > 0) {
      if (e.key === "ArrowDown") {
        e.preventDefault();
        setActiveSuggestIdx((i) => (i + 1) % suggestionCount);
        return;
      }
      if (e.key === "ArrowUp") {
        e.preventDefault();
        setActiveSuggestIdx((i) => (i - 1 + suggestionCount) % suggestionCount);
        return;
      }
      if (e.key === "Escape") {
        e.preventDefault();
        if (slashSuggestions.length > 0) setSlashDismissed(true);
        setAtMatches([]);
        setAtSpan(null);
        return;
      }
      if ((e.key === "Tab" || (e.key === "Enter" && !e.shiftKey)) && !e.nativeEvent.isComposing) {
        e.preventDefault();
        const idx = Math.min(activeSuggestIdx, suggestionCount - 1);
        if (slashSuggestions.length > 0) {
          const nextVal = `/${slashSuggestions[idx].name} `;
          setInput(nextVal);
          setCursorPos(nextVal.length);
        } else if (atMatches.length > 0) {
          selectAtMatch(atMatches[idx]);
        }
        return;
      }
    }

    const isTouchPrimary =
      typeof window !== "undefined" && window.matchMedia("(pointer: coarse)").matches;
    const isImeComposing = e.nativeEvent.isComposing || e.keyCode === 229;
    if (!isTouchPrimary && e.key === "Enter" && !e.shiftKey && !isImeComposing) {
      e.preventDefault();
      if (!sendingRef.current) {
        void handleSend();
      }
    }
  }

  function hasDraggedFiles(e: DragEvent<HTMLElement>): boolean {
    return Array.from(e.dataTransfer?.types ?? []).includes("Files");
  }

  function handleDragEnter(e: DragEvent<HTMLDivElement>) {
    if (!hasDraggedFiles(e)) return;
    e.preventDefault();
    dragDepthRef.current += 1;
    setDraggingFile(true);
  }

  function handleDragOver(e: DragEvent<HTMLDivElement>) {
    if (!hasDraggedFiles(e)) return;
    e.preventDefault();
    if (!draggingFile) setDraggingFile(true);
  }

  function handleDragLeave(e: DragEvent<HTMLDivElement>) {
    if (!hasDraggedFiles(e)) return;
    dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
    if (dragDepthRef.current === 0) setDraggingFile(false);
  }

  function handleDrop(e: DragEvent<HTMLDivElement>) {
    if (!hasDraggedFiles(e)) return;
    e.preventDefault();
    dragDepthRef.current = 0;
    setDraggingFile(false);
    void handleFilesUpload(e.dataTransfer.files);
  }

  // --- Welcome Canvas when no thread selected ---
  if (!thread) {
    if (loadError) {
      return (
        <div className="atelier-canvas flex min-h-0 flex-1 flex-col items-center justify-center gap-3 px-6 text-center">
          <AlertTriangle className="h-7 w-7 text-[var(--danger)]" />
          <div className="text-sm font-semibold text-[var(--fg-primary)]">无法加载所选会话</div>
          <p className="max-w-md text-xs text-[var(--fg-muted)]">{loadError}</p>
          <button
            type="button"
            onClick={() => void onReloadThread()}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)]"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            重新加载
          </button>
        </div>
      );
    }
    const isMultiHost = (environments?.length ?? 0) > 1;
    const totalThreadsCount = fleetSummary ? fleetSummary.totalThreads : threads.length;
    const fallbackRecent = [...threads]
      .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
      .slice(0, 6);
    return (
      <div className="atelier-canvas flex min-h-0 flex-1 flex-col overflow-hidden">
        {onOpenMobileMenu && (
          <header className="luminous-glass safe-top flex shrink-0 items-center justify-between border-x-0 border-t-0 px-3 pt-[max(0.5rem,env(safe-area-inset-top))] pb-2 md:hidden">
            <button
              type="button"
              onClick={onOpenMobileMenu}
              className="inline-flex items-center gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs font-medium text-[var(--fg-primary)]"
            >
              <Menu className="h-4 w-4 text-[var(--accent)]" />
              <span>会话列表</span>
              {totalThreadsCount > 0 && (
                <span className="rounded-full bg-[var(--bg-card-alt)] px-1.5 py-px font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                  {totalThreadsCount}
                </span>
              )}
            </button>
            <button
              type="button"
              onClick={onOpenManageHosts}
              className="flex items-center gap-1.5 rounded-xl px-2 py-1 text-xs text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)]"
            >
              {activeHost && (
                <span
                  className="h-2 w-2 shrink-0 rounded-full"
                  style={{ backgroundColor: activeHost.badgeColorHex }}
                />
              )}
              <span className="max-w-[140px] truncate font-mono-tabular">
                {isMultiHost && fleetSummary
                  ? `${fleetSummary.onlineHosts}/${fleetSummary.totalHosts} 台在线`
                  : hostname || "Apsis"}
              </span>
            </button>
          </header>
        )}

        <div className="flex flex-1 flex-col items-center justify-start overflow-y-auto px-3.5 py-5 sm:justify-center sm:px-6 sm:py-10">
          <div className="w-full max-w-2xl space-y-5 sm:space-y-6">
            <div className="space-y-2 text-center">
              <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-card)] shadow-sm sm:h-12 sm:w-12">
                <img src="/apsis-icon.svg" alt="Apsis" className="h-6 w-6 sm:h-7 sm:w-7" />
              </div>
              <h2 className="text-xl font-semibold tracking-tight text-[var(--fg-primary)] sm:text-2xl">
                {isMultiHost ? "多宿主机聚合 · 智能体开发工作台" : "精工墨纸 · 智能体开发工作台"}
              </h2>
              <p className="text-xs text-[var(--fg-secondary)] sm:text-sm">
                <span className="md:hidden">点击左上角选择会话，或直接在下方输入指令发起新任务</span>
                <span className="hidden md:inline">
                  {isMultiHost
                    ? "所有宿主机保持实时在线，随时跨机切换对话或在指定主机发起新任务"
                    : "选择左侧会话继续协作，或直接在下方输入指令发起新任务"}
                </span>
              </p>

              {isMultiHost && environments && runtimeByEnv && fleetSummary && (
                <div className="flex flex-wrap items-center justify-center gap-1.5 pt-1">
                  {environments.map((host) => {
                    const m = fleetSummary.perHost[host.id];
                    const selected = host.id === activeHost?.id;
                    const name = displayHostName(host, runtimeByEnv[host.id]?.bootstrap?.hostname);
                    return (
                      <button
                        key={host.id}
                        type="button"
                        onClick={() => onChangeTargetEnv?.(host.id)}
                        className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] font-medium transition ${
                          selected
                            ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "border-[var(--border-subtle)] bg-[var(--bg-card)]/85 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                        }`}
                      >
                        <span
                          className={`h-2 w-2 rounded-full ${m?.online ? "" : "opacity-35"}`}
                          style={{ backgroundColor: host.badgeColorHex }}
                        />
                        <span className="max-w-[120px] truncate">{name}</span>
                        <span className="font-mono-tabular text-[10px] opacity-75">
                          {m?.online ? (m.latencyMs !== null ? `${m.latencyMs}ms` : "在线") : "离线"}
                        </span>
                        {(m?.running ?? 0) > 0 && (
                          <span className="rounded bg-[var(--accent)]/15 px-1 font-mono-tabular text-[9.5px] text-[var(--accent)]">
                            {m.running}
                          </span>
                        )}
                      </button>
                    );
                  })}
                  {onOpenAddHost && (
                    <button
                      type="button"
                      onClick={onOpenAddHost}
                      className="inline-flex items-center gap-1 rounded-full border border-dashed border-[var(--border-strong)] px-2.5 py-1 text-[11px] text-[var(--fg-muted)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
                    >
                      <Plus className="h-3 w-3" />
                      添加宿主机
                    </button>
                  )}
                </div>
              )}
            </div>

            <div className="space-y-2">
              {slashSuggestions.length > 0 && (
                <div className="luminous-glass animate-bloom max-h-48 overflow-y-auto rounded-2xl p-1.5 text-xs shadow-xl">
                  {slashSuggestions.map((cmd, idx) => (
                    <button
                      key={cmd.name}
                      type="button"
                      onClick={() => {
                        setInput(`/${cmd.name} `);
                        textareaRef.current?.focus();
                      }}
                      className={`flex w-full items-center justify-between gap-3 rounded-xl px-3 py-1.5 text-left transition ${
                        idx === activeSuggestIdx
                          ? "bg-[var(--accent-soft)] text-[var(--fg-primary)]"
                          : "hover:bg-[var(--bg-card-alt)]"
                      }`}
                    >
                      <span className="font-mono-tabular font-medium text-[var(--accent)]">/{cmd.name}</span>
                      <span className="truncate text-[var(--fg-muted)]">{cmd.description}</span>
                    </button>
                  ))}
                </div>
              )}
              <div className="luminous-composer focus-prism-bar rounded-2xl p-3">
                <textarea
                  ref={textareaRef}
                  value={input}
                  onChange={(e) => setInput(e.target.value)}
                  onKeyDown={handleKeyDown}
                  rows={2}
                  placeholder="输入开发需求、问题排查或 /swarm 多代理协作指令，Enter 立即开始…"
                  className="w-full resize-none bg-transparent px-2 py-1 text-sm text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none"
                />
              <div className="mt-2 flex flex-wrap items-center justify-between gap-2 border-t border-[var(--border-subtle)] pt-2">
                <div className="flex min-w-0 flex-wrap items-center gap-1.5">
                  {isMultiHost && environments && runtimeByEnv && activeHost && (
                    <select
                      aria-label="选择目标宿主机"
                      value={activeHost.id}
                      onChange={(e) => onChangeTargetEnv?.(e.target.value)}
                      className="max-w-[140px] truncate rounded-lg border border-[var(--accent-border)] bg-[var(--accent-soft)]/50 px-2 py-1 text-xs font-medium text-[var(--fg-primary)] outline-none sm:max-w-[170px]"
                    >
                      {environments.map((host) => (
                        <option key={host.id} value={host.id}>
                          {displayHostName(host, runtimeByEnv[host.id]?.bootstrap?.hostname)}
                        </option>
                      ))}
                    </select>
                  )}
                  <select
                    aria-label="选择项目工作区"
                    value={homeProjectId}
                    onChange={(e) => setHomeProjectId(e.target.value)}
                    className="max-w-[155px] truncate rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-xs text-[var(--fg-secondary)] outline-none sm:max-w-[200px]"
                  >
                    {projects.length === 0 && <option value="">默认工作目录</option>}
                    {projects.map((p) => (
                      <option key={p.id} value={p.id}>
                        {p.name}
                      </option>
                    ))}
                  </select>
                </div>
                <button
                  type="button"
                  disabled={sending || !input.trim()}
                  onClick={() => void handleSend()}
                  className="inline-flex shrink-0 items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
                >
                  {sending ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Send className="h-3.5 w-3.5" />}
                  发起会话
                </button>
              </div>
              </div>
            </div>

            {welcomeRecentItems.length > 0 ? (
              <div className="space-y-2">
                <div className="flex items-center justify-between px-1 text-xs font-medium text-[var(--fg-muted)]">
                  <span>{isMultiHost ? "跨宿主机最近与活跃会话" : "继续最近会话"}</span>
                  {isMultiHost && fleetSummary && (
                    <span className="inline-flex items-center gap-1 font-mono-tabular text-[11px]">
                      <Server className="h-3 w-3" />
                      {fleetSummary.onlineHosts}/{fleetSummary.totalHosts} 在线
                    </span>
                  )}
                </div>
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                  {welcomeRecentItems.map((item) => {
                    const t = item.thread;
                    const hostLabel = displayHostName(
                      item.host,
                      runtimeByEnv?.[item.envId]?.bootstrap?.hostname,
                    );
                    return (
                      <button
                        key={`${item.envId}:${t.id}`}
                        type="button"
                        onClick={() =>
                          onSelectEnvThread ? onSelectEnvThread(item.envId, t.id) : onSelectThread(t.id)
                        }
                        className="luminous-glass flex flex-col items-start gap-1 rounded-2xl p-3.5 text-left transition hover:border-[var(--accent-border)]"
                      >
                        <div className="flex w-full items-center justify-between gap-2">
                          <span className="truncate text-sm font-medium text-[var(--fg-primary)]">
                            {t.title || "未命名会话"}
                          </span>
                          {t.pendingRequest ? (
                            <span className="shrink-0 rounded-md bg-[var(--warning-soft)] px-1.5 py-0.5 text-[10px] font-semibold text-[var(--warning)]">
                              待审批
                            </span>
                          ) : isThreadSwarmAlert(t) ? (
                            <span className="shrink-0 rounded-md bg-[var(--warning-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--warning)]">
                              蜂群告警
                            </span>
                          ) : t.swarmSummary?.active ? (
                            <span className="inline-flex shrink-0 items-center gap-1 rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--success)]">
                              <span className="h-1.5 w-1.5 rounded-full bg-[var(--success)] living-dot" />
                              蜂群 {t.swarmSummary.workingCount}/{getSummaryTotalWorkers(t.swarmSummary)}
                            </span>
                          ) : t.status === "running" ? (
                            <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--accent)] living-dot" />
                          ) : null}
                        </div>
                        <div className="flex w-full flex-wrap items-center gap-1.5 text-[11px] text-[var(--fg-muted)]">
                          {isMultiHost && (
                            <span className="inline-flex max-w-[110px] items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-1.5 py-px text-[10px] font-medium text-[var(--fg-secondary)]">
                              <span
                                className="h-1.5 w-1.5 shrink-0 rounded-full"
                                style={{ backgroundColor: item.host.badgeColorHex }}
                              />
                              <span className="truncate">{hostLabel}</span>
                            </span>
                          )}
                          <span className="truncate">{t.projectName || "默认目录"}</span>
                          <span>·</span>
                          <span className="uppercase">{t.engine}</span>
                          {t.branch && (
                            <>
                              <span>·</span>
                              <span className="max-w-[100px] truncate font-mono-tabular">{t.branch}</span>
                            </>
                          )}
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>
            ) : (
              fallbackRecent.length > 0 && (
                <div className="space-y-2">
                  <div className="px-1 text-xs font-medium text-[var(--fg-muted)]">继续最近会话</div>
                  <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                    {fallbackRecent.map((t) => (
                      <button
                        key={t.id}
                        type="button"
                        onClick={() => onSelectThread(t.id)}
                        className="luminous-glass flex flex-col items-start gap-1 rounded-2xl p-3.5 text-left transition hover:border-[var(--accent-border)]"
                      >
                        <div className="flex w-full items-center justify-between gap-2">
                          <span className="truncate text-sm font-medium text-[var(--fg-primary)]">
                            {t.title || "未命名会话"}
                          </span>
                          {isThreadSwarmAlert(t) ? (
                            <span className="shrink-0 rounded-md bg-[var(--warning-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--warning)]">
                              蜂群告警
                            </span>
                          ) : t.swarmSummary?.active ? (
                            <span className="inline-flex shrink-0 items-center gap-1 rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--success)]">
                              <span className="h-1.5 w-1.5 rounded-full bg-[var(--success)] living-dot" />
                              蜂群 {t.swarmSummary.workingCount}/{getSummaryTotalWorkers(t.swarmSummary)}
                            </span>
                          ) : t.status === "running" ? (
                            <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--accent)] living-dot" />
                          ) : null}
                        </div>
                        <div className="flex items-center gap-1.5 text-[11px] text-[var(--fg-muted)]">
                          <span>{t.projectName || "默认目录"}</span>
                          <span>·</span>
                          <span className="uppercase">{t.engine}</span>
                          {t.branch && (
                            <>
                              <span>·</span>
                              <span className="truncate font-mono-tabular">{t.branch}</span>
                            </>
                          )}
                        </div>
                      </button>
                    ))}
                  </div>
                </div>
              )
            )}
          </div>
        </div>
      </div>
    );
  }

  const todos = (detail?.todos?.length ?? 0) > 0 ? (detail?.todos ?? []) : historicalTodos;
  const completedTodos = todos.filter((t) => t.status === "completed").length;

  return (
    <section
      className="atelier-canvas relative flex h-full min-w-0 flex-1 flex-col"
      onDragEnter={handleDragEnter}
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
    >
      {draggingFile && (
        <div className="pointer-events-none absolute inset-3 z-40 flex items-center justify-center rounded-3xl border-2 border-dashed border-[var(--accent)] bg-[var(--bg-canvas)]/80 backdrop-blur-sm">
          <div className="text-sm font-medium text-[var(--accent)]">松开以上传附件到当前会话</div>
        </div>
      )}

      {/* Top Glass Header */}
      <header className="luminous-glass safe-top z-20 flex shrink-0 items-center justify-between gap-2 border-x-0 border-t-0 px-2.5 pt-[max(0.5rem,env(safe-area-inset-top))] pb-2 sm:gap-3 sm:px-4 sm:pt-[max(0.625rem,env(safe-area-inset-top))] sm:pb-2.5">
        <div className="flex min-w-0 flex-1 items-center gap-2">
          {onOpenMobileMenu && (
            <button
              type="button"
              title="打开会话列表"
              onClick={onOpenMobileMenu}
              className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] md:hidden"
            >
              <Menu className="h-4 w-4" />
            </button>
          )}
          <div className="min-w-0 flex-1">
            <div className="flex items-center gap-1.5 sm:gap-2">
              <button
                type="button"
                onClick={() => setShowThreadInfoModal(true)}
                title="查看会话信息、工作路径、重命名与快捷操作"
                className="group -mx-1.5 -my-1 flex min-w-0 max-w-full flex-col rounded-xl px-1.5 py-1 text-left transition hover:bg-[var(--bg-card-alt)]/80"
              >
                <div className="flex min-w-0 max-w-full items-center gap-1.5 sm:gap-2">
                  <h1 className="truncate text-[13.5px] font-semibold text-[var(--fg-primary)] transition group-hover:text-[var(--accent)] sm:text-sm">
                    {thread.title || "未命名会话"}
                  </h1>
                  {thread.worktreePath && (
                    <span className="shrink-0 rounded-md border border-[var(--accent-border)] bg-[var(--accent-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-medium text-[var(--accent)]">
                      WT
                    </span>
                  )}
                </div>
                <div className="mt-0.5 flex items-center gap-1.5 truncate text-[11px] text-[var(--fg-muted)] sm:gap-2">
                  {thread.projectName && <span className="max-w-[110px] truncate sm:max-w-none">{thread.projectName}</span>}
                  {thread.branch && (
                    <span className="hidden items-center gap-1 font-mono-tabular sm:inline-flex">
                      <GitBranch className="h-3 w-3" />
                      {thread.branch}
                    </span>
                  )}
                  <span className="shrink-0 uppercase">{thread.engine}</span>
                  {detail?.contextStats && (
                    <span className="hidden font-mono-tabular sm:inline">
                      上下文 {Math.round(detail.contextStats.contextPercent)}% · 缓存 {Math.round(detail.contextStats.turnCacheHitRate || detail.contextStats.cumulativeCacheHitRate)}%
                    </span>
                  )}
                </div>
              </button>
              {activeHost && (environments?.length ?? 0) > 1 && (
                <button
                  type="button"
                  onClick={onOpenManageHosts}
                  title="查看多宿主机在线状态"
                  className="inline-flex max-w-[110px] shrink-0 items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-card)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)]"
                >
                  <span
                    className="h-1.5 w-1.5 shrink-0 rounded-full"
                    style={{ backgroundColor: activeHost.badgeColorHex }}
                  />
                  <span className="truncate">{displayHostName(activeHost, hostname)}</span>
                </button>
              )}
            </div>
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1 sm:gap-1.5">
          {onOpenSwarmBoard && (effectiveSwarmBadge || hasSwarmSignalInMessages) && (() => {
            const hasAlert = Boolean(
              effectiveSwarmBadge &&
                (effectiveSwarmBadge.errorCount > 0 ||
                  effectiveSwarmBadge.stuckCount > 0 ||
                  effectiveSwarmBadge.stallAlert ||
                  effectiveSwarmBadge.quotaAlert ||
                  effectiveSwarmBadge.needsYou),
            );
            return (
              <button
                type="button"
                onClick={() => openSwarmWithUri(undefined, null)}
                title={
                  effectiveSwarmBadge
                    ? `${effectiveSwarmBadge.title} · 点击打开 Swarm 蜂群看板`
                    : "打开 Swarm 蜂群看板"
                }
                className={`inline-flex items-center gap-1.5 rounded-xl border px-2 py-1.5 text-xs font-medium transition sm:px-2.5 ${
                  hasAlert
                    ? "border-[var(--warning)]/45 bg-[var(--warning-soft)] text-[var(--warning)]"
                    : effectiveSwarmBadge?.active
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
                }`}
              >
                {hasAlert ? (
                  <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
                ) : effectiveSwarmBadge?.active ? (
                  <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--success)] living-dot" />
                ) : (
                  <Users className="h-3.5 w-3.5 shrink-0" />
                )}
                <span className="font-mono-tabular whitespace-nowrap">
                  {effectiveSwarmBadge ? (
                    effectiveSwarmBadge.workingCount > 0 ? (
                      <>
                        <span className="sm:hidden">
                          {effectiveSwarmBadge.workingCount}/{effectiveSwarmBadge.totalWorkers}
                        </span>
                        <span className="hidden sm:inline">
                          蜂群 · {effectiveSwarmBadge.workingCount}/{effectiveSwarmBadge.totalWorkers} 运行中
                        </span>
                      </>
                    ) : hasAlert ? (
                      <>
                        <span className="sm:hidden">告警</span>
                        <span className="hidden sm:inline">
                          蜂群 · {effectiveSwarmBadge.quotaAlert ? "额度受限" : effectiveSwarmBadge.needsYou ? "待回复" : "需关注"}
                        </span>
                      </>
                    ) : (
                      <>
                        <span className="sm:hidden">{effectiveSwarmBadge.totalWorkers}</span>
                        <span className="hidden sm:inline">
                          蜂群 · {effectiveSwarmBadge.closed ? "已完结" : effectiveSwarmBadge.totalWorkers}
                        </span>
                      </>
                    )
                  ) : (
                    "蜂群"
                  )}
                </span>
              </button>
            );
          })()}
          {mergedSubagents.length > 0 && (
            <button
              type="button"
              onClick={() => setOpenSubagentId(mergedSubagents[0].childId)}
              title="查看子代理执行详情"
              className="hidden items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)] lg:inline-flex lg:gap-1.5 lg:px-2.5"
            >
              <Bot className={`h-3.5 w-3.5 ${mergedSubagents.some((s) => s.status === "running") ? "text-[var(--accent)] living-dot" : ""}`} />
              <span className="font-mono-tabular">{mergedSubagents.length}</span>
            </button>
          )}
          {todos.length > 0 && (
            <button
              type="button"
              onClick={() => setShowTodos((v) => !v)}
              title="查看当前任务步骤进度"
              className={`hidden items-center gap-1 rounded-xl border px-2 py-1.5 text-xs font-medium transition lg:inline-flex lg:gap-1.5 lg:px-2.5 ${
                showTodos
                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
              }`}
            >
              <ListTodo className="h-3.5 w-3.5" />
              <span className="font-mono-tabular">
                {completedTodos}/{todos.length}
              </span>
            </button>
          )}

          {onOpenVoiceCall &&
            isHubThread &&
            Boolean(voiceCallSnapshot?.isLive) &&
            voiceCallSnapshot?.activeThreadId === thread.id && (
              <button
                type="button"
                title="展开当前实时语音通话面板"
                onClick={() => onOpenVoiceCall(thread)}
                className="inline-flex items-center gap-1 rounded-xl border border-[var(--success)]/45 bg-[var(--success-soft)] px-2 py-1.5 text-xs font-medium text-[var(--success)] transition"
              >
                <Phone className="h-3.5 w-3.5 animate-pulse" />
                <span className="font-mono-tabular">
                  {formatWebVoiceDuration(voiceCallSnapshot?.elapsedSeconds ?? 0)}
                </span>
              </button>
            )}

          {/* Consolidated Hub & Thread Tools Dropdown (prevents header crowding on 1440px & 390px) */}
          <div className="relative">
            <button
              ref={headerToolsBtnRef}
              type="button"
              aria-expanded={showHeaderToolsMenu}
              aria-haspopup="menu"
              title={isHubThread ? "Hub 高阶工具与会话操作（侧聊 / 多模型对比 / 章节 / 检查点 / 语音 / 移交）" : "更多会话工具"}
              onClick={() => setShowHeaderToolsMenu((v) => !v)}
              className={`inline-flex items-center gap-1 rounded-xl border px-2 py-1.5 text-xs font-medium transition sm:px-2.5 ${
                showHeaderToolsMenu
                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
              }`}
            >
              {isHubThread ? (
                <Sparkles className="h-3.5 w-3.5 text-[var(--accent)]" />
              ) : (
                <MoreHorizontal className="h-3.5 w-3.5" />
              )}
              <span className="hidden xl:inline">{isHubThread ? "工具" : "更多"}</span>
              <ChevronDown className="hidden h-3 w-3 opacity-70 sm:inline" />
            </button>

            {showHeaderToolsMenu && (
              <div
                ref={headerToolsMenuRef}
                role="menu"
                className="animate-bloom absolute right-0 top-full z-40 mt-1.5 w-56 overflow-hidden rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-shell)] p-1.5 text-xs shadow-2xl"
              >
                {isHubThread && (
                  <>
                    <div className="px-2.5 py-1 text-[10px] font-semibold uppercase tracking-wider text-[var(--fg-muted)]">
                      Antigravity Hub
                    </div>
                    <button
                      type="button"
                      role="menuitem"
                      onClick={() => {
                        setShowHeaderToolsMenu(false);
                        setShowBattleModal(true);
                      }}
                      className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                    >
                      <Swords className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                      <span className="min-w-0 flex-1 truncate font-medium">多模型对比 (Battle)</span>
                    </button>
                    <button
                      type="button"
                      role="menuitem"
                      onClick={() => {
                        setShowHeaderToolsMenu(false);
                        setHubToolsTab("side");
                      }}
                      className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                    >
                      <MessageSquarePlus className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                      <span className="min-w-0 flex-1 truncate">侧聊追问</span>
                    </button>
                    {onOpenVoiceCall && (
                      <button
                        type="button"
                        role="menuitem"
                        onClick={() => {
                          setShowHeaderToolsMenu(false);
                          onOpenVoiceCall(thread);
                        }}
                        className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                      >
                        <Phone className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                        <span className="min-w-0 flex-1 truncate">Hub 实时语音通话</span>
                      </button>
                    )}
                    <div className="my-1 border-t border-[var(--border-subtle)]" />
                  </>
                )}

                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setShowHeaderToolsMenu(false);
                    setHubToolsTab("chapters");
                  }}
                  className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                >
                  <BookOpen className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                  <span className="min-w-0 flex-1 truncate">对话章节目录</span>
                </button>
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setShowHeaderToolsMenu(false);
                    setHubToolsTab("checkpoints");
                  }}
                  className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                >
                  <History className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                  <span className="min-w-0 flex-1 truncate">代码检查点与回滚</span>
                </button>

                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setShowHeaderToolsMenu(false);
                    setSearchOpen(true);
                    window.setTimeout(() => searchInputRef.current?.focus(), 20);
                  }}
                  className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)] sm:hidden"
                >
                  <Search className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                  <span className="min-w-0 flex-1 truncate">会话内搜索</span>
                </button>

                {todos.length > 0 && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setShowHeaderToolsMenu(false);
                      setShowTodos((v) => !v);
                    }}
                    className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)] lg:hidden"
                  >
                    <ListTodo className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                    <span className="min-w-0 flex-1 truncate">任务进度</span>
                    <span className="font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                      {completedTodos}/{todos.length}
                    </span>
                  </button>
                )}

                {mergedSubagents.length > 0 && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setShowHeaderToolsMenu(false);
                      setOpenSubagentId(mergedSubagents[0].childId);
                    }}
                    className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)] lg:hidden"
                  >
                    <Bot className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                    <span className="min-w-0 flex-1 truncate">子代理执行详情</span>
                    <span className="font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                      {mergedSubagents.length}
                    </span>
                  </button>
                )}

                <div className="my-1 border-t border-[var(--border-subtle)]" />

                {onOpenHandoff && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setShowHeaderToolsMenu(false);
                      onOpenHandoff(thread);
                    }}
                    className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                  >
                    <ArrowRightLeft className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                    <span className="min-w-0 flex-1 truncate">跨宿主机移交</span>
                  </button>
                )}

                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setShowHeaderToolsMenu(false);
                    void api.compactThread(thread.id);
                    onShowToast?.("已触发上下文压缩");
                  }}
                  className="flex w-full items-center gap-2 rounded-xl px-2.5 py-2 text-left text-[var(--fg-primary)] transition hover:bg-[var(--bg-card-alt)]"
                >
                  <Minimize2 className="h-3.5 w-3.5 shrink-0 text-[var(--fg-secondary)]" />
                  <span className="min-w-0 flex-1 truncate">压缩上下文</span>
                </button>
              </div>
            )}
          </div>

          <button
            type="button"
            title="会话内搜索 (⌘F / Ctrl+F)"
            onClick={() => {
              setSearchOpen((v) => {
                const next = !v;
                if (next) {
                  window.setTimeout(() => searchInputRef.current?.focus(), 20);
                } else {
                  setSearchQuery("");
                }
                return next;
              });
            }}
            className={`hidden items-center justify-center rounded-xl border p-1.5 text-xs transition sm:inline-flex ${
              searchOpen
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            }`}
          >
            <Search className="h-4 w-4" />
          </button>

          <button
            type="button"
            title={inspectorOpen ? "收起右侧工作区检查器" : "展开右侧工作区检查器"}
            onClick={onToggleInspector}
            className={`inline-flex items-center gap-1.5 rounded-xl border px-2 py-1.5 text-xs font-medium transition sm:px-2.5 ${
              inspectorOpen
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            }`}
          >
            <PanelRight className="h-3.5 w-3.5" />
            <span className="hidden xl:inline">工作区</span>
          </button>
        </div>
      </header>

      {/* Expandable Todo Progress Bar */}
      {showTodos && todos.length > 0 && (
        <TodoBanner todos={todos} onClose={() => setShowTodos(false)} />
      )}

      {/* In-Thread Search Bar */}
      {searchOpen && (
        <div className="z-20 shrink-0 border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/92 px-3 py-2 backdrop-blur-md sm:px-6">
          <div className="mx-auto flex w-full max-w-3xl items-center gap-2">
            <Search className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
            <input
              ref={searchInputRef}
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter" && searchMatchIds.length > 0) {
                  e.preventDefault();
                  setSearchMatchIdx((i) =>
                    e.shiftKey
                      ? (i - 1 + searchMatchIds.length) % searchMatchIds.length
                      : (i + 1) % searchMatchIds.length,
                  );
                } else if (e.key === "Escape") {
                  e.preventDefault();
                  setSearchOpen(false);
                  setSearchQuery("");
                }
              }}
              placeholder="在当前会话中搜索消息或工具调用…"
              className="min-w-0 flex-1 bg-transparent text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none"
            />
            {searchQuery.trim() && (
              <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                {searchMatchIds.length > 0
                  ? `${Math.min(searchMatchIdx + 1, searchMatchIds.length)} / ${searchMatchIds.length}`
                  : "0 条匹配"}
              </span>
            )}
            <div className="flex shrink-0 items-center gap-0.5">
              <button
                type="button"
                disabled={searchMatchIds.length === 0}
                title="上一条匹配 (Shift+Enter)"
                onClick={() =>
                  setSearchMatchIdx((i) => (i - 1 + searchMatchIds.length) % searchMatchIds.length)
                }
                className="rounded-lg p-1 text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)] disabled:opacity-35"
              >
                <ChevronUp className="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                disabled={searchMatchIds.length === 0}
                title="下一条匹配 (Enter)"
                onClick={() => setSearchMatchIdx((i) => (i + 1) % searchMatchIds.length)}
                className="rounded-lg p-1 text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)] disabled:opacity-35"
              >
                <ChevronDown className="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                title="关闭搜索 (Esc)"
                onClick={() => {
                  setSearchOpen(false);
                  setSearchQuery("");
                }}
                className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Timeline */}
      <div
        ref={scrollRef}
        onScroll={() => {
          const el = scrollRef.current;
          if (!el) return;
          const distFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight;
          setStickToBottom(distFromBottom < 80);
        }}
        className="flex-1 overflow-y-auto px-3 py-4 sm:px-7 sm:py-5"
      >
        <div className="mx-auto flex w-full max-w-3xl flex-col gap-5 pb-4">
          {loading && !detail && (
            <div className="flex items-center justify-center py-16 text-xs text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin" />
              正在加载会话历史…
            </div>
          )}

          {detail?.hasMoreHistory && (
            <div className="flex justify-center">
              <button
                type="button"
                disabled={loadingOlder}
                onClick={() => void handleLoadOlderPreservingScroll()}
                className="inline-flex items-center gap-1.5 rounded-full border border-[var(--border-strong)] bg-[var(--bg-card)] px-4 py-1.5 text-xs text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)] disabled:opacity-55"
              >
                {loadingOlder && <Loader2 className="h-3 w-3 animate-spin" />}
                加载更早历史（共 {detail.totalMessages ?? "?"} 条）
              </button>
            </div>
          )}

          {visibleMessages.map((msg, idx) => (
            <MessageBubble
              key={msg.id}
              api={api}
              message={msg}
              todos={todos}
              showInlinePlan={!effectiveLiveStream && msg.id === lastAssistantMessageId && todos.length > 0}
              isPlanStreaming={isRunning}
              liveSubagents={liveSubagents}
              isLast={idx === visibleMessages.length - 1 && !effectiveLiveStream}
              isSearchHit={activeSearchMatchId === msg.id || flashMessageId === msg.id}
              onOpenArtifact={onOpenArtifact}
              onOpenRemotePreview={onOpenRemotePreview}
              onOpenSwarmBoard={onOpenSwarmBoard ? stableOpenSwarm : undefined}
              onPreviewAttachment={stablePreviewAttachment}
              onOpenSubagent={stableOpenSubagent}
              onSelectNextStep={stableSelectNextStep}
              onCopyMessage={stableCopyMessage}
              onQuoteMessage={stableQuoteMessage}
              onResendMessage={stableResendMessage}
              onForkMessage={onForkThread ? stableForkFromMessage : undefined}
              onRevertMessage={isHubThread ? stableOpenRevert : undefined}
              onOpenTurnDiff={stableOpenTurnDiff}
            />
          ))}

          {effectiveLiveStream && (
            <LiveStreamCard
              live={effectiveLiveStream}
              todos={todos}
              liveSubagents={liveSubagents}
              onOpenArtifact={onOpenArtifact}
              onOpenRemotePreview={onOpenRemotePreview}
              onOpenSwarmBoard={
                onOpenSwarmBoard ? (uri, intent) => openSwarmWithUri(uri, intent) : undefined
              }
              onOpenSubagent={(childId) => setOpenSubagentId(childId)}
            />
          )}

          {thread.lastError && !isRunning && (
            <div className="flex items-start gap-2 rounded-2xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-4 py-3 text-xs text-[var(--danger)]">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
              <div className="whitespace-pre-wrap">{thread.lastError}</div>
            </div>
          )}
        </div>
      </div>

      {/* Bottom Three-Tier Luminous Glass Composer */}
      <div className="relative z-30 shrink-0 px-2.5 pt-1 pb-[max(0.65rem,env(safe-area-inset-bottom))] sm:px-7 sm:pb-4">
        <div className="mx-auto w-full max-w-3xl space-y-2">
          {/* Docked Running / Swarm Active / Swarm Alert / Scroll-To-Bottom Status Bar */}
          {(() => {
            const swarmHasAlert = Boolean(
              effectiveSwarmBadge &&
                (effectiveSwarmBadge.errorCount > 0 ||
                  effectiveSwarmBadge.stuckCount > 0 ||
                  effectiveSwarmBadge.stallAlert ||
                  effectiveSwarmBadge.quotaAlert ||
                  effectiveSwarmBadge.needsYou),
            );
            const showSwarmPill = Boolean(onOpenSwarmBoard && (effectiveSwarmBadge?.active || swarmHasAlert));
            if (thread.pendingRequest || (stickToBottom && !isRunning && !showSwarmPill)) return null;
            return (
              <div className="flex flex-wrap items-center justify-center gap-2">
                {isRunning && (
                  <div className="luminous-glass flex items-center gap-2 rounded-full px-3.5 py-1 text-xs shadow-sm">
                    <span className="h-2 w-2 rounded-full bg-[var(--accent)] living-dot" />
                    <span className="font-medium text-[var(--fg-primary)]">
                      {detail?.liveStream ? "回复中" : "运行中"}
                    </span>
                    <button
                      type="button"
                      onClick={() => void api.abortThread(thread.id)}
                      className="ml-1 inline-flex items-center gap-1 rounded-full bg-[var(--danger-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--danger)] transition hover:brightness-110"
                    >
                      <Square className="h-2.5 w-2.5 fill-current" />
                      停止
                    </button>
                  </div>
                )}
                {showSwarmPill && effectiveSwarmBadge && (
                  <button
                    type="button"
                    onClick={() => openSwarmWithUri(undefined, { tab: "overview" })}
                    className={`luminous-glass inline-flex max-w-full items-center gap-2 rounded-full border px-3.5 py-1 text-xs shadow-sm transition hover:brightness-105 ${
                      swarmHasAlert
                        ? "border-[var(--warning)]/45 bg-[var(--warning-soft)]/80"
                        : "border-[var(--accent-border)]"
                    }`}
                  >
                    {swarmHasAlert ? (
                      <AlertTriangle className="h-3.5 w-3.5 shrink-0 text-[var(--warning)]" />
                    ) : (
                      <span className="h-2 w-2 shrink-0 rounded-full bg-[var(--success)] living-dot" />
                    )}
                    <span className="truncate font-medium text-[var(--fg-primary)]">
                      {swarmHasAlert
                        ? effectiveSwarmBadge.quotaAlert
                          ? "蜂群额度受限"
                          : effectiveSwarmBadge.needsYou
                            ? "蜂群等待你的回复"
                            : "蜂群存在告警"
                        : isRunning
                          ? "蜂群协作中"
                          : "蜂群后台协作中"}
                      {effectiveSwarmBadge.workingCount > 0 && (
                        <>
                          {" · "}
                          <span className="font-mono-tabular text-[var(--accent)]">
                            {effectiveSwarmBadge.workingCount}/{effectiveSwarmBadge.totalWorkers} 运行中
                          </span>
                        </>
                      )}
                      {effectiveSwarmBadge.activeWorkers.length > 0 && (
                        <span className="hidden font-mono-tabular text-[11px] text-[var(--fg-muted)] sm:inline">
                          {" "}
                          ({effectiveSwarmBadge.activeWorkers.slice(0, 2).map((w) => `@${w}`).join(", ")}
                          {effectiveSwarmBadge.activeWorkers.length > 2 ? "…" : ""})
                        </span>
                      )}
                    </span>
                    <span className="shrink-0 text-[11px] text-[var(--accent)]">查看看板 →</span>
                  </button>
                )}
                {!stickToBottom && (
                  <button
                    type="button"
                    onClick={() => {
                      setStickToBottom(true);
                      if (scrollRef.current) {
                        scrollRef.current.scrollTo({ top: scrollRef.current.scrollHeight, behavior: "smooth" });
                      }
                    }}
                    className="luminous-glass flex h-7 w-7 items-center justify-center rounded-full text-[var(--fg-primary)] shadow-sm transition hover:border-[var(--accent-border)]"
                    title="回到底部"
                  >
                    <ArrowDown className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>
            );
          })()}

          {/* Sticky Docked Ask / Approval Card (always above composer, max-height bounded, never obscured) */}
          {thread.pendingRequest && (
            <PendingApprovalCard
              request={thread.pendingRequest}
              onRespond={async (payload) => {
                await api.respondUiRequest(thread.id, payload);
                await onReloadThread();
              }}
            />
          )}

          {/* Attached Queue Drawer */}
          {queue.length > 0 && (
            <div className="luminous-glass rounded-2xl px-3.5 py-2 text-xs">
              <div className="mb-1.5 flex items-center justify-between text-[11px] text-[var(--fg-muted)]">
                <span className="flex items-center gap-1.5 font-medium text-[var(--warning)]">
                  <Clock className="h-3.5 w-3.5" />
                  待发队列 ({queue.length})
                </span>
              </div>
              <div className="space-y-1">
                {queue.map((item) => (
                  <div
                    key={item.id}
                    className="flex items-center justify-between gap-2 rounded-lg bg-[var(--bg-card)]/70 px-2.5 py-1.5"
                  >
                    <span className="min-w-0 truncate text-[var(--fg-primary)]">
                      {item.attachmentIds && item.attachmentIds.length > 0 && (
                        <span className="mr-1.5 inline-flex items-center rounded bg-[var(--accent-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--accent)]">
                          {item.attachmentIds.length} 附件
                        </span>
                      )}
                      {item.text || "(仅附件)"}
                    </span>
                    <div className="flex shrink-0 items-center gap-1">
                      <button
                        type="button"
                        onClick={() => void api.sendQueuedNow(thread.id, item.id)}
                        className="rounded px-2 py-0.5 text-[11px] text-[var(--accent)] hover:bg-[var(--accent-soft)]"
                      >
                        立即发送
                      </button>
                      <button
                        type="button"
                        onClick={() => void api.removeQueued(thread.id, item.id)}
                        className="rounded p-1 text-[var(--fg-muted)] hover:text-[var(--danger)]"
                      >
                        <Trash2 className="h-3 w-3" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* Slash / @ Autocomplete Popup */}
          {(slashSuggestions.length > 0 || atMatches.length > 0) && (
            <div className="luminous-glass animate-bloom max-h-48 overflow-y-auto rounded-2xl p-1.5 text-xs shadow-xl">
              {slashSuggestions.map((cmd, idx) => (
                <button
                  key={cmd.name}
                  type="button"
                  onClick={() => {
                    setInput(`/${cmd.name} `);
                    textareaRef.current?.focus();
                  }}
                  className={`flex w-full items-center justify-between gap-3 rounded-xl px-3 py-1.5 text-left transition ${
                    idx === activeSuggestIdx
                      ? "bg-[var(--accent-soft)] text-[var(--fg-primary)]"
                      : "hover:bg-[var(--bg-card-alt)]"
                  }`}
                >
                  <span className="font-mono-tabular font-medium text-[var(--accent)]">/{cmd.name}</span>
                  <span className="truncate text-[var(--fg-muted)]">{cmd.description}</span>
                </button>
              ))}
              {atMatches.map((rel, idx) => (
                <button
                  key={rel}
                  type="button"
                  onClick={() => selectAtMatch(rel)}
                  className={`flex w-full items-center gap-2 rounded-xl px-3 py-1.5 text-left font-mono-tabular transition ${
                    slashSuggestions.length === 0 && idx === activeSuggestIdx
                      ? "bg-[var(--accent-soft)] text-[var(--fg-primary)]"
                      : "hover:bg-[var(--bg-card-alt)]"
                  }`}
                >
                  <span className="text-[var(--accent)]">@</span>
                  <span className="truncate text-[var(--fg-primary)]">{rel}</span>
                </button>
              ))}
            </div>
          )}

          {statusError && (
            <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-3 py-1.5 text-xs text-[var(--danger)]">
              {statusError}
            </div>
          )}

          <div className="luminous-composer focus-prism-bar rounded-2xl p-2.5">
            {attachments.length > 0 && (
              <div className="mb-2 flex flex-wrap gap-1.5 px-1">
                {attachments.map((att) => {
                  const isImg = isImageAttachment(att);
                  return (
                    <span
                      key={att.id}
                      className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-1 text-[11px] text-[var(--fg-primary)]"
                    >
                      {isImg ? (
                        <button
                          type="button"
                          onClick={() => setLightboxAttachment(att)}
                          title="点击放大预览"
                          className="h-7 w-7 shrink-0 overflow-hidden rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)]"
                        >
                          <AuthenticatedAttachmentImage
                            api={api}
                            attachment={att}
                            threadId={thread?.id}
                            compact
                            className="h-full w-full object-cover"
                          />
                        </button>
                      ) : (
                        <Paperclip className="h-3 w-3 shrink-0 text-[var(--accent)]" />
                      )}
                      <span className="max-w-[160px] truncate">{att.name}</span>
                      <span className="text-[var(--fg-muted)]">{formatBytes(att.sizeBytes)}</span>
                      <button
                        type="button"
                        onClick={() => setAttachments((prev) => prev.filter((x) => x.id !== att.id))}
                        className="text-[var(--fg-muted)] hover:text-[var(--danger)]"
                      >
                        <X className="h-3 w-3" />
                      </button>
                    </span>
                  );
                })}
              </div>
            )}

            <textarea
              ref={textareaRef}
              value={input}
              onChange={(e) => {
                setInput(e.target.value);
                setCursorPos(e.target.selectionStart ?? e.target.value.length);
                if (slashDismissed) setSlashDismissed(false);
              }}
              onClick={(e) => setCursorPos(e.currentTarget.selectionStart ?? input.length)}
              onKeyUp={(e) => setCursorPos(e.currentTarget.selectionStart ?? input.length)}
              onPaste={handlePaste}
              onKeyDown={handleKeyDown}
              rows={1}
              placeholder={
                isRunning
                  ? sendMode === "steer"
                    ? "输入指令中途插话（Steer）…"
                    : "输入消息加入待发队列（Queue）…"
                  : "发送消息，/ 技能 · @ 文件 · 支持 Ctrl+V 贴图…"
              }
              className="w-full resize-none bg-transparent px-2 py-1 text-sm leading-snug text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none"
            />

            <div className="mt-1.5 flex flex-wrap items-center justify-between gap-x-2 gap-y-1.5 px-1">
              <div className="flex min-w-0 flex-1 flex-wrap items-center gap-1.5">
                <input
                  ref={fileInputRef}
                  type="file"
                  multiple
                  className="hidden"
                  onChange={(e) => {
                    void handleFilesUpload(e.target.files);
                    e.target.value = "";
                  }}
                />
                <button
                  type="button"
                  disabled={uploading}
                  onClick={() => fileInputRef.current?.click()}
                  title="上传附件（也支持拖拽文件到窗口）"
                  className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
                >
                  {uploading ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Paperclip className="h-3.5 w-3.5" />}
                </button>

                <button
                  ref={modelMenuBtnRef}
                  type="button"
                  aria-expanded={showModelMenu}
                  aria-haspopup="dialog"
                  onClick={() => setShowModelMenu((v) => !v)}
                  title="切换模型、思考深度与渠道"
                  className="inline-flex h-8 min-w-0 max-w-full items-center gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 text-xs text-[var(--fg-secondary)] transition hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)] sm:px-2.5"
                >
                  <Cpu className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                  <span className="max-w-[112px] truncate sm:max-w-[180px]">
                    {formatFriendlyModelName(thread.modelId, availableModels)}
                  </span>
                  <ChevronDown className="h-3 w-3 shrink-0" />
                </button>

                {showModelMenu && (
                  <ModelChannelPopover
                    anchorRef={modelMenuBtnRef}
                    placement="top"
                    thread={thread}
                    channels={channels}
                    models={availableModels}
                    thinkingLevels={detail?.availableThinkingLevels ?? ["off", "low", "medium", "high"]}
                    onSelectModel={async (provider, modelId) => {
                      setShowModelMenu(false);
                      try {
                        await api.switchModel(thread.id, { provider, modelId });
                        await onReloadThread();
                      } catch (err) {
                        setStatusError(err instanceof Error ? err.message : "切换模型失败");
                      }
                    }}
                    onSelectThinking={async (thinkingLevel) => {
                      setShowModelMenu(false);
                      try {
                        await api.switchModel(thread.id, { thinkingLevel });
                        await onReloadThread();
                      } catch (err) {
                        setStatusError(err instanceof Error ? err.message : "切换思考深度失败");
                      }
                    }}
                    onSelectChannel={async (channelId) => {
                      setShowModelMenu(false);
                      try {
                        await api.switchChannel(thread.id, channelId);
                        await onReloadThread();
                      } catch (err) {
                        setStatusError(err instanceof Error ? err.message : "切换渠道失败");
                      }
                    }}
                    onClose={() => setShowModelMenu(false)}
                  />
                )}

                {isRunning && (
                  <div className="flex shrink-0 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5 text-[11px]">
                    <button
                      type="button"
                      onClick={() => setSendMode("follow_up")}
                      className={`rounded-lg px-2 py-1 font-medium transition ${
                        sendMode === "follow_up"
                          ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                      }`}
                    >
                      排队
                    </button>
                    <button
                      type="button"
                      onClick={() => setSendMode("steer")}
                      className={`rounded-lg px-2 py-1 font-medium transition ${
                        sendMode === "steer"
                          ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                      }`}
                    >
                      插话
                    </button>
                  </div>
                )}

                <span className="hidden text-[11px] text-[var(--fg-muted)] lg:inline">
                  Enter 发送 · Shift+Enter 换行
                </span>
              </div>

              <div className="ml-auto flex shrink-0 items-center gap-1.5">
                {isRunning && Boolean(thread.pendingRequest) && (
                  <button
                    type="button"
                    onClick={() => void api.abortThread(thread.id)}
                    className="inline-flex h-8 items-center gap-1 rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 text-xs font-medium text-[var(--danger)] transition hover:brightness-110"
                  >
                    <Square className="h-3 w-3 fill-current" />
                    中止
                  </button>
                )}
                <button
                  type="button"
                  disabled={sending || (!input.trim() && attachments.length === 0)}
                  onClick={() => void handleSend()}
                  className="inline-flex h-8 items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-45"
                >
                  {sending ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Send className="h-3.5 w-3.5" />}
                  {isRunning ? (sendMode === "steer" ? "插话" : "入队") : "发送"}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      {showThreadInfoModal && (
        <Suspense fallback={null}>
          <ChatThreadInfoModal
            thread={thread}
            modelLabel={formatFriendlyModelName(thread.modelId, availableModels)}
            messages={visibleMessages}
            totalMessages={detail?.totalMessages}
            contextStats={detail?.contextStats}
            isHubThread={isHubThread}
            onRenameTitle={async (nextTitle) => {
              if (onPatchThread) {
                await onPatchThread({ title: nextTitle });
              } else {
                await api.patchThread(thread.id, { title: nextTitle });
                await onReloadThread();
              }
            }}
            onAiSummarizeTitle={() => api.summarizeThreadTitle(thread.id, { dryRun: true })}
            onTogglePin={async () => {
              const nextPinned = !thread.pinnedAt;
              if (onPatchThread) {
                await onPatchThread({ pinned: nextPinned });
              } else {
                await api.patchThread(thread.id, { pinned: nextPinned });
                await onReloadThread();
              }
            }}
            onCompactContext={async () => {
              await api.compactThread(thread.id);
            }}
            onScrollToTop={() => {
              setStickToBottom(false);
              scrollRef.current?.scrollTo({ top: 0, behavior: "smooth" });
            }}
            onOpenInspectorTab={onOpenInspectorTab}
            onOpenHubTools={(tab) => setHubToolsTab(tab)}
            onOpenBattle={isHubThread ? () => setShowBattleModal(true) : undefined}
            onOpenHandoff={onOpenHandoff ? () => onOpenHandoff(thread) : undefined}
            onClose={() => setShowThreadInfoModal(false)}
          />
        </Suspense>
      )}

      {hubToolsTab && (
        <Suspense fallback={null}>
          <HubToolsDrawerModal
            api={api}
            threadId={thread.id}
            threadTitle={thread.title}
            isHubThread={isHubThread}
            initialTab={hubToolsTab}
            onJumpToMessage={jumpToMessageById}
            onInsertDraft={(txt) => {
              setInput((prev) => (prev.trim() ? `${prev}\n${txt}` : txt));
              window.setTimeout(() => textareaRef.current?.focus(), 20);
            }}
            onShowToast={onShowToast}
            onClose={() => setHubToolsTab(null)}
          />
        </Suspense>
      )}

      {revertMessageId && (
        <Suspense fallback={null}>
          <HubRevertModal
            api={api}
            threadId={thread.id}
            messageId={revertMessageId}
            onReverted={async (res, refill) => {
              await onReloadThread();
              if (refill && res.prefillText) {
                setInput(res.prefillText);
                setCursorPos(res.prefillText.length);
                window.setTimeout(() => textareaRef.current?.focus(), 30);
              }
              onShowToast?.(
                res.conversationOnly
                  ? `已回退对话（移除 ${res.removedMessages} 条消息，文件保持原状）`
                  : `已回退对话与工作区文件（移除 ${res.removedMessages} 条消息）`,
              );
            }}
            onClose={() => setRevertMessageId(null)}
          />
        </Suspense>
      )}

      {turnDiffIntent && (
        <Suspense fallback={null}>
          <HubTurnDiffModal
            api={api}
            threadId={thread.id}
            workspaceCwd={thread.worktreePath || thread.cwd}
            isHubThread={isHubThread}
            stepIndex={turnDiffIntent.stepIndex}
            fallbackFiles={turnDiffIntent.fallbackFiles}
            initialFocusPath={turnDiffIntent.focusPath}
            onInsertReference={(refText) => {
              setInput((prev) => (prev.trim() ? `${prev}\n${refText}` : refText));
              window.setTimeout(() => textareaRef.current?.focus(), 20);
            }}
            onDiscarded={async () => {
              await onReloadThread();
            }}
            onShowToast={onShowToast}
            onClose={() => setTurnDiffIntent(null)}
          />
        </Suspense>
      )}

      {showBattleModal && isHubThread && (
        <Suspense fallback={null}>
          <HubBattleModal
            api={api}
            threadId={thread.id}
            threadTitle={thread.title}
            models={availableModels}
            modelsLoading={agyModelsLoading}
            currentModelId={thread.modelId}
            initialPrompt={input.trim() ? input : ""}
            onBattleEnded={async () => {
              await onReloadThread();
            }}
            onShowToast={onShowToast}
            onClose={() => setShowBattleModal(false)}
          />
        </Suspense>
      )}

      {openSubagentId && (
        <WebSubagentTranscriptModal
          api={api}
          threadId={thread.id}
          childId={openSubagentId}
          allSubagents={mergedSubagents}
          allowDirectMessage={isHubSwarmCapable}
          onOpenSwarmBoard={onOpenSwarmBoard ? (uri) => openSwarmWithUri(uri) : undefined}
          onSwitchSubagent={(id) => setOpenSubagentId(id)}
          onClose={() => setOpenSubagentId(null)}
        />
      )}

      {lightboxAttachment && (
        <AttachmentLightboxModal
          api={api}
          attachment={lightboxAttachment}
          threadId={thread?.id}
          onClose={() => setLightboxAttachment(null)}
        />
      )}
    </section>
  );
}

const ATTACHMENT_IMAGE_EXT_MIMES: Readonly<Record<string, string>> = {
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".gif": "image/gif",
  ".svg": "image/svg+xml",
  ".bmp": "image/bmp",
  ".ico": "image/x-icon",
  ".avif": "image/avif",
};

function inferAttachmentImageMime(att: AttachmentRef): string | null {
  if (att.mimeType?.toLowerCase().startsWith("image/")) {
    return att.mimeType;
  }
  const lower = att.name.trim().toLowerCase();
  const dot = lower.lastIndexOf(".");
  const ext = dot >= 0 ? lower.slice(dot) : "";
  return ATTACHMENT_IMAGE_EXT_MIMES[ext] ?? null;
}

function isImageAttachment(att: AttachmentRef): boolean {
  return inferAttachmentImageMime(att) !== null;
}

function AuthenticatedAttachmentImage({
  api,
  attachment,
  threadId,
  compact = false,
  className,
  onClick,
}: {
  api: ApsisApiClient;
  attachment: AttachmentRef;
  threadId?: string | null;
  compact?: boolean;
  className?: string;
  onClick?: () => void;
}) {
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [nonce, setNonce] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    let createdUrl: string | null = null;
    setLoading(true);
    setFailed(false);
    setBlobUrl(null);

    void api
      .fetchAttachmentBlob(attachment.id, controller.signal, threadId)
      .then(({ blob, contentType }) => {
        if (controller.signal.aborted) return;
        const fallbackMime = inferAttachmentImageMime(attachment) || "image/png";
        const effectiveType =
          contentType && !contentType.startsWith("application/octet-stream") ? contentType : fallbackMime;
        const typed = blob.type === effectiveType ? blob : new Blob([blob], { type: effectiveType });
        createdUrl = URL.createObjectURL(typed);
        setBlobUrl(createdUrl);
      })
      .catch(() => {
        if (!controller.signal.aborted) setFailed(true);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => {
      controller.abort();
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [api, attachment.id, attachment.mimeType, attachment.name, threadId, nonce]);

  if (loading) {
    return (
      <div
        className={`flex items-center justify-center bg-[var(--bg-card)] text-[var(--fg-muted)] ${
          compact ? "h-full w-full" : "h-28 w-40 rounded-xl"
        }`}
      >
        <Loader2 className={compact ? "h-3 w-3 animate-spin" : "h-4 w-4 animate-spin"} />
      </div>
    );
  }

  if (failed || !blobUrl) {
    if (compact) {
      return (
        <div className="flex h-full w-full items-center justify-center bg-[var(--bg-card)] text-[var(--fg-muted)]">
          <Paperclip className="h-3 w-3" />
        </div>
      );
    }
    return (
      <button
        type="button"
        onClick={() => setNonce((n) => n + 1)}
        className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
      >
        <RefreshCw className="h-3.5 w-3.5" />
        <span>图片加载失败 · 点击重试 ({attachment.name})</span>
      </button>
    );
  }

  if (compact) {
    return (
      <img
        src={blobUrl}
        alt={attachment.name}
        onClick={onClick}
        className={className}
      />
    );
  }

  return (
    <button
      type="button"
      onClick={onClick}
      title={`${attachment.name} (${formatBytes(attachment.sizeBytes)}) · 点击放大预览`}
      className="group relative block overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-left transition hover:border-[var(--accent-border)]"
    >
      <img
        src={blobUrl}
        alt={attachment.name}
        className={className}
      />
    </button>
  );
}

function AttachmentLightboxModal({
  api,
  attachment,
  threadId,
  onClose,
}: {
  api: ApsisApiClient;
  attachment: AttachmentRef;
  threadId?: string | null;
  onClose: () => void;
}) {
  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [zoom, setZoom] = useState(1);
  const [dims, setDims] = useState<{ w: number; h: number } | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    let createdUrl: string | null = null;
    setLoading(true);
    setError(null);
    setZoom(1);
    setDims(null);

    void api
      .fetchAttachmentBlob(attachment.id, controller.signal, threadId)
      .then(({ blob, contentType }) => {
        if (controller.signal.aborted) return;
        const fallbackMime = inferAttachmentImageMime(attachment) || "image/png";
        const effectiveType =
          contentType && !contentType.startsWith("application/octet-stream") ? contentType : fallbackMime;
        const typed = blob.type === effectiveType ? blob : new Blob([blob], { type: effectiveType });
        createdUrl = URL.createObjectURL(typed);
        setBlobUrl(createdUrl);
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setError(err instanceof Error ? err.message : "加载图片失败");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => {
      controller.abort();
      if (createdUrl) URL.revokeObjectURL(createdUrl);
    };
  }, [api, attachment, threadId]);

  useEffect(() => {
    const onKey = (e: globalThis.KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  function handleDownload() {
    if (!blobUrl) return;
    const a = document.createElement("a");
    a.href = blobUrl;
    a.download = attachment.name || "attachment";
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  }

  return (
    <div
      className="fixed inset-0 z-[60] flex flex-col bg-black/85 p-4 backdrop-blur-sm"
      onClick={onClose}
    >
      <div
        className="mx-auto flex w-full max-w-5xl items-center justify-between gap-2 pb-3 text-xs text-white/90"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="min-w-0 truncate font-mono-tabular">
          <span className="font-semibold">{attachment.name}</span>
          <span className="ml-2 text-white/60">
            {formatBytes(attachment.sizeBytes)}
            {dims ? ` · ${dims.w} × ${dims.h}` : ""}
          </span>
        </div>
        <div className="flex shrink-0 items-center gap-1.5">
          <button
            type="button"
            onClick={() => setZoom((z) => Math.max(0.25, Number((z - 0.25).toFixed(2))))}
            className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
            title="缩小"
          >
            <ZoomOut className="h-4 w-4" />
          </button>
          <button
            type="button"
            onClick={() => setZoom(1)}
            className="inline-flex items-center gap-1 rounded-lg bg-white/10 px-2 py-1 font-mono-tabular text-[11px] text-white hover:bg-white/20"
            title="重置缩放"
          >
            <RotateCcw className="h-3 w-3" />
            {Math.round(zoom * 100)}%
          </button>
          <button
            type="button"
            onClick={() => setZoom((z) => Math.min(4, Number((z + 0.25).toFixed(2))))}
            className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
            title="放大"
          >
            <ZoomIn className="h-4 w-4" />
          </button>
          {blobUrl && (
            <button
              type="button"
              onClick={handleDownload}
              className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
              title="下载原图"
            >
              <Download className="h-4 w-4" />
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg bg-white/10 p-1.5 text-white hover:bg-white/20"
            title="关闭 (Esc)"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>

      <div
        className="flex min-h-0 flex-1 items-center justify-center overflow-auto"
        onClick={(e) => e.stopPropagation()}
      >
        {loading ? (
          <Loader2 className="h-6 w-6 animate-spin text-white/80" />
        ) : error || !blobUrl ? (
          <div className="text-sm text-rose-300">{error || "图片加载失败"}</div>
        ) : (
          <img
            src={blobUrl}
            alt={attachment.name}
            onLoad={(e) => {
              const img = e.currentTarget;
              if (img.naturalWidth > 0 && img.naturalHeight > 0) {
                setDims({ w: img.naturalWidth, h: img.naturalHeight });
              }
            }}
            style={
              zoom === 1
                ? undefined
                : {
                    width: dims ? `${Math.round(dims.w * zoom)}px` : `${Math.round(zoom * 100)}%`,
                    maxWidth: "none",
                    maxHeight: "none",
                  }
            }
            className={
              zoom === 1
                ? "max-h-full max-w-full rounded-lg object-contain shadow-2xl"
                : "h-auto rounded-lg shadow-2xl"
            }
          />
        )}
      </div>
    </div>
  );
}

const MessageBubble = memo(function MessageBubble({
  api,
  message,
  todos,
  showInlinePlan,
  isPlanStreaming,
  liveSubagents,
  isLast,
  isSearchHit,
  onOpenArtifact,
  onOpenRemotePreview,
  onOpenSwarmBoard,
  onPreviewAttachment,
  onOpenSubagent,
  onSelectNextStep,
  onCopyMessage,
  onQuoteMessage,
  onResendMessage,
  onForkMessage,
  onRevertMessage,
  onOpenTurnDiff,
}: {
  api: ApsisApiClient;
  message: ThreadMessage;
  todos: TodoItem[];
  showInlinePlan: boolean;
  isPlanStreaming: boolean;
  liveSubagents: SubagentSummary[];
  isLast: boolean;
  isSearchHit?: boolean;
  onOpenArtifact: (id: string) => void;
  onOpenRemotePreview?: (url: string) => void;
  onOpenSwarmBoard?: (uri?: string, intent?: SwarmBoardOpenIntent | null) => void;
  onPreviewAttachment?: (att: AttachmentRef) => void;
  onOpenSubagent: (childId: string) => void;
  onSelectNextStep: (prompt: string) => void;
  onCopyMessage?: (text: string) => void;
  onQuoteMessage?: (msg: ThreadMessage) => void;
  onResendMessage?: (msg: ThreadMessage) => void;
  onForkMessage?: (messageId: string) => Promise<void>;
  onRevertMessage?: (messageId: string) => void;
  onOpenTurnDiff?: (
    stepIndex: number | null,
    fallbackFiles: TurnDiffFallbackFile[],
    focusPath?: string | null,
  ) => void;
}) {
  const [copied, setCopied] = useState(false);
  const [forking, setForking] = useState(false);
  const isAssistant = message.role === "assistant";
  const changedFiles = useMemo(
    () => (isAssistant ? extractWebChangedFiles(message.toolCalls) : []),
    [isAssistant, message.toolCalls],
  );
  const turnStepIndex = useMemo(() => {
    let maxStep: number | null = null;
    for (const f of changedFiles) {
      if (typeof f.stepIndex === "number" && (maxStep === null || f.stepIndex > maxStep)) {
        maxStep = f.stepIndex;
      }
    }
    return maxStep ?? extractHubStepIndexFromMessageId(message.id);
  }, [changedFiles, message.id]);
  const subagentRefs = useMemo(
    () => (isAssistant ? extractWebSubagentRefs(message.toolCalls, liveSubagents) : []),
    [isAssistant, message.toolCalls, liveSubagents],
  );
  const { agentReplies, systemNotices } = useMemo(
    () =>
      isAssistant
        ? extractWebAgentRepliesAndNotices(message.toolCalls, liveSubagents)
        : { agentReplies: [], systemNotices: [] },
    [isAssistant, message.toolCalls, liveSubagents],
  );

  const handleCopyClick = () => {
    if (!message.text.trim()) return;
    onCopyMessage?.(message.text);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1200);
  };

  const handleForkClick = async () => {
    if (!onForkMessage || forking) return;
    setForking(true);
    try {
      await onForkMessage(message.id);
    } finally {
      setForking(false);
    }
  };

  const searchRing = isSearchHit
    ? "rounded-2xl ring-2 ring-[var(--accent)] ring-offset-2 ring-offset-[var(--bg-canvas)]"
    : "";

  if (message.role === "system") {
    return (
      <div data-message-id={message.id} className={`flex items-center justify-center py-1 ${searchRing}`}>
        <div className="rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)]/70 px-3.5 py-1 text-[11.5px] text-[var(--fg-muted)]">
          {message.text}
        </div>
      </div>
    );
  }

  if (message.role === "user") {
    const handleDownloadAttachment = async (att: AttachmentRef) => {
      try {
        const { blob } = await api.fetchAttachmentBlob(att.id, undefined, message.threadId);
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url;
        a.download = att.name || "attachment";
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
      } catch {
        // ignore download error
      }
    };

    return (
      <div data-message-id={message.id} className={`group/msg flex flex-col items-end gap-1 ${searchRing}`}>
        <div className="max-w-[90%] space-y-2 rounded-2xl rounded-tr-md border border-[var(--border-strong)] bg-[var(--bg-card-alt)] px-3.5 py-2.5 text-sm text-[var(--fg-primary)] shadow-xs sm:max-w-[82%] sm:px-4">
          {message.attachments.length > 0 && (
            <div className="flex flex-wrap gap-1.5">
              {message.attachments.map((att) =>
                isImageAttachment(att) ? (
                  <AuthenticatedAttachmentImage
                    key={att.id}
                    api={api}
                    attachment={att}
                    threadId={message.threadId}
                    onClick={() => onPreviewAttachment?.(att)}
                    className="max-h-44 max-w-[240px] cursor-zoom-in object-cover"
                  />
                ) : (
                  <button
                    key={att.id}
                    type="button"
                    onClick={() => void handleDownloadAttachment(att)}
                    title="点击下载附件"
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-xs text-[var(--accent)] transition hover:border-[var(--accent-border)]"
                  >
                    <Paperclip className="h-3 w-3 shrink-0" />
                    <span className="max-w-[180px] truncate">{att.name}</span>
                    {att.sizeBytes > 0 && (
                      <span className="font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                        {formatBytes(att.sizeBytes)}
                      </span>
                    )}
                    <Download className="h-3 w-3 shrink-0 opacity-75" />
                  </button>
                ),
              )}
            </div>
          )}
          {message.text && <div className="break-words whitespace-pre-wrap leading-relaxed">{message.text}</div>}
        </div>
        <div className="flex items-center gap-1.5 px-1 text-[10.5px] text-[var(--fg-muted)] opacity-80 transition sm:opacity-0 sm:group-hover/msg:opacity-100 sm:focus-within:opacity-100">
          {message.createdAt && <span title={message.createdAt}>{formatRelativeTime(message.createdAt)}</span>}
          {message.text.trim() && (
            <>
              <button
                type="button"
                onClick={handleCopyClick}
                title="复制消息"
                className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                {copied ? <Check className="h-3 w-3 text-[var(--success)]" /> : <Copy className="h-3 w-3" />}
                <span>{copied ? "已复制" : "复制"}</span>
              </button>
              <button
                type="button"
                onClick={() => onQuoteMessage?.(message)}
                title="引用到输入框"
                className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                <Quote className="h-3 w-3" />
                <span>引用</span>
              </button>
              <button
                type="button"
                onClick={() => onResendMessage?.(message)}
                title="重新发送此消息"
                className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                <RotateCcw className="h-3 w-3" />
                <span>重发</span>
              </button>
            </>
          )}
          {onForkMessage && (
            <button
              type="button"
              disabled={forking}
              onClick={() => void handleForkClick()}
              title="从此消息分叉新会话"
              className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--accent)] disabled:opacity-50"
            >
              <GitFork className="h-3 w-3" />
              <span>分叉</span>
            </button>
          )}
          {onRevertMessage && (
            <button
              type="button"
              onClick={() => onRevertMessage(message.id)}
              title="回退到此位置（支持预览影响与文件回滚）"
              className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--warning)]"
            >
              <History className="h-3 w-3" />
              <span>回退</span>
            </button>
          )}
        </div>
      </div>
    );
  }

  const hasTodos = todos.length > 0;

  return (
    <div data-message-id={message.id} className={`group/msg space-y-2 ${searchRing}`}>
      {(Boolean(message.thinking) || message.toolCalls.length > 0) && (
        <WebExecutionTrace
          thinking={message.thinking}
          toolCalls={message.toolCalls}
          live={false}
          hidePlanTools={hasTodos}
          hideSubagentTools={subagentRefs.length > 0}
          onOpenSwarmBoard={onOpenSwarmBoard}
        />
      )}
      {subagentRefs.length > 0 && (
        <WebSubagentInlineSection
          refs={subagentRefs}
          isTurnStreaming={false}
          onOpenSubagent={onOpenSubagent}
        />
      )}
      {(agentReplies.length > 0 || systemNotices.length > 0) && (
        <WebAgentRepliesAndNotices replies={agentReplies} notices={systemNotices} />
      )}
      {showInlinePlan && (
        <WebStepPlanCard todos={todos} isStreaming={isPlanStreaming} />
      )}
      {message.text.trim() && (
        <MarkdownRenderer
          markdown={message.text}
          onOpenArtifact={onOpenArtifact}
          onOpenRemotePreview={onOpenRemotePreview}
          onOpenSwarmBoard={onOpenSwarmBoard ? (uri) => onOpenSwarmBoard(uri) : undefined}
          onSelectNextStep={isLast ? onSelectNextStep : undefined}
        />
      )}
      {changedFiles.length > 0 && (
        <WebChangedFilesCard
          files={changedFiles}
          onOpenReview={
            onOpenTurnDiff
              ? (focusPath) => onOpenTurnDiff(turnStepIndex, changedFiles, focusPath)
              : undefined
          }
        />
      )}
      <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5 text-[11px] text-[var(--fg-muted)]">
        <div className="flex flex-wrap items-center gap-2 font-mono-tabular">
          {message.createdAt && <span title={message.createdAt}>{formatRelativeTime(message.createdAt)}</span>}
          {message.usage && (
            <>
              <span>· {formatTokens(message.usage.inputTokens + message.usage.outputTokens)} tok</span>
              {message.usage.cachedTokens > 0 && (
                <span>
                  · 缓存 {Math.round((message.usage.cachedTokens / Math.max(1, message.usage.inputTokens + message.usage.cachedTokens)) * 100)}%
                </span>
              )}
              {message.usage.costUsd > 0 && <span>· {formatUsd(message.usage.costUsd)}</span>}
              {message.usage.speedTps && <span>· {message.usage.speedTps.toFixed(1)} tok/s</span>}
            </>
          )}
        </div>
        <div className="flex items-center gap-1 opacity-80 transition sm:opacity-0 sm:group-hover/msg:opacity-100 sm:focus-within:opacity-100">
          {message.text.trim() && (
            <>
              <button
                type="button"
                onClick={handleCopyClick}
                title="复制回复全文"
                className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                {copied ? <Check className="h-3 w-3 text-[var(--success)]" /> : <Copy className="h-3 w-3" />}
                <span>{copied ? "已复制" : "复制"}</span>
              </button>
              <button
                type="button"
                onClick={() => onQuoteMessage?.(message)}
                title="引用此回复"
                className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                <Quote className="h-3 w-3" />
                <span>引用</span>
              </button>
            </>
          )}
          {onForkMessage && (
            <button
              type="button"
              disabled={forking}
              onClick={() => void handleForkClick()}
              title="从此回复分叉新会话"
              className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--accent)] disabled:opacity-50"
            >
              <GitFork className="h-3 w-3" />
              <span>分叉</span>
            </button>
          )}
          {onRevertMessage && (
            <button
              type="button"
              onClick={() => onRevertMessage(message.id)}
              title="回退到此位置（支持预览影响与文件回滚）"
              className="inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 hover:bg-[var(--bg-card-alt)] hover:text-[var(--warning)]"
            >
              <History className="h-3 w-3" />
              <span>回退</span>
            </button>
          )}
        </div>
      </div>
    </div>
  );
});

function LiveStreamCard({
  live,
  todos,
  liveSubagents,
  onOpenArtifact,
  onOpenRemotePreview,
  onOpenSwarmBoard,
  onOpenSubagent,
}: {
  live: LiveStreamState;
  todos: TodoItem[];
  liveSubagents: SubagentSummary[];
  onOpenArtifact: (id: string) => void;
  onOpenRemotePreview?: (url: string) => void;
  onOpenSwarmBoard?: (uri?: string, intent?: SwarmBoardOpenIntent | null) => void;
  onOpenSubagent: (childId: string) => void;
}) {
  const subagentRefs = useMemo(
    () => extractWebSubagentRefs(live.toolCalls, liveSubagents),
    [live.toolCalls, liveSubagents],
  );
  const { agentReplies, systemNotices } = useMemo(
    () => extractWebAgentRepliesAndNotices(live.toolCalls, liveSubagents),
    [live.toolCalls, liveSubagents],
  );
  const hasTodos = todos.length > 0;
  const hasTrace = Boolean(live.thinking) || live.toolCalls.length > 0;
  return (
    <div className="space-y-2">
      {hasTrace ? (
        <WebExecutionTrace
          thinking={live.thinking}
          toolCalls={live.toolCalls}
          live
          hidePlanTools={hasTodos}
          hideSubagentTools={subagentRefs.length > 0}
          onOpenSwarmBoard={onOpenSwarmBoard}
        />
      ) : (
        <div className="flex items-center gap-2 py-1 text-[13px] text-[var(--fg-secondary)]">
          <span className="h-2 w-2 rounded-full bg-[var(--accent)] living-dot" />
          <span>正在思考…</span>
        </div>
      )}
      {subagentRefs.length > 0 && (
        <WebSubagentInlineSection
          refs={subagentRefs}
          isTurnStreaming
          onOpenSubagent={onOpenSubagent}
        />
      )}
      {(agentReplies.length > 0 || systemNotices.length > 0) && (
        <WebAgentRepliesAndNotices replies={agentReplies} notices={systemNotices} />
      )}
      {hasTodos && <WebStepPlanCard todos={todos} isStreaming />}
      {live.text && (
        <MarkdownRenderer
          markdown={live.text}
          streaming
          onOpenArtifact={onOpenArtifact}
          onOpenRemotePreview={onOpenRemotePreview}
          onOpenSwarmBoard={onOpenSwarmBoard ? (uri) => onOpenSwarmBoard(uri) : undefined}
        />
      )}
    </div>
  );
}

const WEB_TOOL_DISPLAY_NAMES: Record<string, string> = {
  run_command: "运行命令",
  bash: "运行命令",
  sh: "运行命令",
  shell: "运行命令",
  zsh: "运行命令",
  terminal: "运行命令",
  run_command_background: "后台运行命令",
  read_file: "读取文件",
  read: "读取文件",
  view: "读取文件",
  write_file: "写入文件",
  write: "写入文件",
  create_file: "新建文件",
  edit_file: "编辑文件",
  edit: "编辑文件",
  replace: "编辑文件",
  replace_match: "编辑文件",
  replace_file_content: "编辑文件",
  multi_replace_file_content: "编辑文件",
  insert: "插入内容",
  copy: "复制代码块",
  move: "移动代码块",
  undo_last_change: "撤销修改",
  apply_patch: "应用补丁",
  call_mcp_tool: "调用 MCP",
  list_dir: "列出目录",
  ls: "列出目录",
  glob: "匹配文件",
  find: "查找文件",
  delete_file: "删除文件",
  grep: "搜索内容",
  grep_search: "搜索内容",
  search: "搜索内容",
  codebase_search: "检索代码库",
  semantic_search: "语义检索",
  read_url: "抓取网页",
  fetch: "抓取网页",
  web_fetch: "抓取网页",
  browse: "浏览网页",
  search_web: "网页搜索",
  web_search: "网页搜索",
  todo: "更新待办",
  write_todo: "更新待办",
  todowrite: "更新待办",
  ask_question: "向你提问",
  ask_user_question: "向你提问",
  define_subagent: "定义子代理",
  invoke_subagent: "调用子代理",
  agent: "调用子代理",
  subagent: "调用子代理",
  subagentworkflow: "子代理工作流",
  get_subagent_result: "查询子代理结果",
  steer_subagent: "引导子代理",
  manage_subagents: "管理子代理",
  send_message: "消息通知",
  swarm: "多代理群组",
  post_message: "发布蜂群公告",
  read_board: "读取蜂群公告",
  swarm_wait: "等待蜂群消息",
  run_workflow: "编排工作流",
  manage_task: "管理后台任务",
  update_steps: "更新任务计划",
  manage_steps: "更新任务计划",
  update_focus: "更新任务焦点",
  generic: "工具",
  screenshot: "截图",
  generate_image: "生成图片",
};

function webToolDisplayName(toolName: string): string {
  const raw = toolName.trim();
  if (!raw) return "工具";
  return WEB_TOOL_DISPLAY_NAMES[raw.toLowerCase()] ?? raw;
}

function formatWorkedDurationCompact(totalMs: number): string {
  if (totalMs <= 0) return "";
  if (totalMs < 1000) return `${Math.round(totalMs)}ms`;
  const totalSec = totalMs / 1000;
  if (totalSec < 60) return `${totalSec.toFixed(1)}s`;
  const mins = Math.floor(totalSec / 60);
  const secs = Math.round(totalSec % 60);
  return `${mins}m ${secs}s`;
}

interface WebDiffLine {
  text: string;
  type: "unchanged" | "insert" | "delete";
}

interface WebCodeActionMeta {
  path: string;
  fileName: string;
  parentDir: string;
  action: "edit" | "create" | "delete";
  additions: number;
  deletions: number;
  stepIndex: number | null;
  diffLines: WebDiffLine[];
}

const WEB_EDIT_TOOL_NAMES = new Set([
  "edit",
  "edit_file",
  "write",
  "write_file",
  "write_to_file",
  "create_file",
  "delete_file",
  "delete",
  "remove_file",
  "replace_file_content",
  "multi_replace_file_content",
  "replace",
  "replace_match",
  "insert",
  "copy",
  "move",
  "undo_last_change",
]);
const WEB_PLAN_TOOL_NAMES = new Set(["update_steps", "manage_steps", "todo", "write_todo", "todowrite"]);

function normalizeWebTodoStatus(raw: unknown): TodoItem["status"] {
  const s = typeof raw === "string" ? raw.trim().toLowerCase() : "";
  if (s === "completed" || s === "done") return "completed";
  if (s === "in_progress" || s === "running") return "in_progress";
  if (s === "skipped" || s === "skip") return "skipped";
  if (s === "failed" || s === "error") return "failed";
  return "pending";
}

function extractHistoricalWebTodos(messages: ThreadMessage[]): TodoItem[] {
  let latest: TodoItem[] = [];
  for (const msg of messages) {
    for (const tc of msg.toolCalls) {
      const norm = tc.toolName.trim().toLowerCase();
      if (!WEB_PLAN_TOOL_NAMES.has(norm) || tc.status !== "completed") continue;
      let parsedObj: Record<string, unknown> | null = null;
      if (tc.argsJson.trim().startsWith("{")) {
        try {
          parsedObj = JSON.parse(tc.argsJson) as Record<string, unknown>;
        } catch {
          parsedObj = null;
        }
      }
      if (norm === "todo" && String(parsedObj?.action ?? "").toLowerCase() === "clear") {
        latest = [];
        continue;
      }
      // 1. Markdown checkboxes in resultText
      if (tc.resultText) {
        const mdItems: TodoItem[] = [];
        for (const line of tc.resultText.split("\n")) {
          const m = /^\s*[-*]\s+\[([ >xX\-!])]\s+(\S.*)$/.exec(line.trimEnd());
          if (!m) continue;
          const ch = m[1];
          const st: TodoItem["status"] =
            ch === "x" || ch === "X"
              ? "completed"
              : ch === ">"
                ? "in_progress"
                : ch === "-"
                  ? "skipped"
                  : ch === "!"
                    ? "failed"
                    : "pending";
          mdItems.push({ id: mdItems.length + 1, subject: m[2].trim(), description: "", activeForm: "", status: st });
        }
        if (mdItems.length > 0) {
          latest = mdItems;
          continue;
        }
        // 2. rpiv-todo list text format
        const rpivItems: TodoItem[] = [];
        for (const line of tc.resultText.split("\n")) {
          const m = /^\[(pending|in_progress|completed|done|skipped|failed|deleted)]\s+#(\d+)\s+(.+)$/i.exec(line.trim());
          if (!m) continue;
          if (m[1].toLowerCase() === "deleted") continue;
          const subject = m[3].replace(/\s+⛓\s*#\d+(?:,#\d+)*\s*$/, "").trim();
          if (!subject) continue;
          rpivItems.push({
            id: Number.parseInt(m[2], 10) || rpivItems.length + 1,
            subject,
            description: "",
            activeForm: "",
            status: normalizeWebTodoStatus(m[1]),
          });
        }
        if (rpivItems.length > 0) {
          latest = rpivItems;
          continue;
        }
      }
      // 3. Structured steps / tasks / todos in argsJson
      const rawArr = Array.isArray(parsedObj?.steps)
        ? parsedObj.steps
        : Array.isArray(parsedObj?.tasks)
          ? parsedObj.tasks
          : Array.isArray(parsedObj?.todos)
            ? parsedObj.todos
            : null;
      if (rawArr) {
        const items: TodoItem[] = [];
        rawArr.forEach((entry, idx) => {
          if (typeof entry !== "object" || entry === null) return;
          const rec = entry as Record<string, unknown>;
          if (String(rec.status ?? "").trim().toLowerCase() === "deleted") return;
          const subject = String(rec.title ?? rec.subject ?? rec.content ?? "").trim();
          if (!subject) return;
          items.push({
            id: typeof rec.id === "number" && Number.isFinite(rec.id) ? rec.id : idx + 1,
            subject,
            description: typeof rec.description === "string" ? rec.description : "",
            activeForm: typeof rec.activeForm === "string" ? rec.activeForm : "",
            status: normalizeWebTodoStatus(rec.status),
          });
        });
        if (items.length > 0) latest = items;
      }
    }
  }
  return latest;
}

function getWebSendMessageDirection(tc: ToolCallRecord): string | null {
  if (tc.toolName.trim().toLowerCase() !== "send_message") return null;
  if (!tc.argsJson.includes("direction")) return null;
  try {
    const obj = JSON.parse(tc.argsJson) as Record<string, unknown>;
    return typeof obj.direction === "string" ? obj.direction : null;
  } catch {
    return null;
  }
}

function isWebNoticeOrReplyTool(tc: ToolCallRecord): boolean {
  const dir = getWebSendMessageDirection(tc);
  return dir === "from_subagent" || dir === "system_event" || dir === "from_peer";
}

interface WebAgentReplyItem {
  toolCallId: string;
  label: string;
  body: string;
}

interface WebSystemNoticeItem {
  toolCallId: string;
  label: string;
  body: string;
}

function extractWebAgentRepliesAndNotices(
  toolCalls: ToolCallRecord[],
  summaries: SubagentSummary[],
): { agentReplies: WebAgentReplyItem[]; systemNotices: WebSystemNoticeItem[] } {
  const byId = new Map<string, SubagentSummary>();
  for (const s of summaries) byId.set(s.childId.toLowerCase(), s);
  const agentReplies: WebAgentReplyItem[] = [];
  const systemNotices: WebSystemNoticeItem[] = [];

  for (const tc of toolCalls) {
    const dir = getWebSendMessageDirection(tc);
    if (!dir) continue;
    if (dir === "from_subagent") {
      let sender = "";
      try {
        sender = String((JSON.parse(tc.argsJson) as Record<string, unknown>).sender ?? "");
      } catch {
        sender = "";
      }
      const sum = byId.get(sender.toLowerCase());
      const rawTitle = tc.argsSummary.trim();
      const msgMatch = /^Message from\s+(.+?)(?:\s*\(([^)]+)\))?$/i.exec(rawTitle);
      const label = msgMatch
        ? `来自 ${msgMatch[1].trim()}${msgMatch[2] ? `（${msgMatch[2].trim()}）` : ""}的消息`
        : `来自 ${sum?.agentName || sum?.title || sender.slice(0, 8) || "子代理"} 的消息`;
      agentReplies.push({ toolCallId: tc.toolCallId, label, body: tc.resultText ?? "" });
    } else if (dir === "system_event" || dir === "from_peer") {
      const label = tc.argsSummary.trim() || (dir === "from_peer" ? "来自其他会话的消息" : "后台任务通知");
      systemNotices.push({ toolCallId: tc.toolCallId, label, body: tc.resultText ?? "" });
    }
  }
  return { agentReplies, systemNotices };
}

function WebAgentRepliesAndNotices({
  replies,
  notices,
}: {
  replies: WebAgentReplyItem[];
  notices: WebSystemNoticeItem[];
}) {
  const [openReplies, setOpenReplies] = useState<Record<string, boolean>>({});
  const [noticesOpen, setNoticesOpen] = useState(false);

  return (
    <div className="space-y-1 text-xs">
      {replies.map((r) => {
        const exp = Boolean(openReplies[r.toolCallId]);
        return (
          <div key={r.toolCallId} className="space-y-1">
            <button
              type="button"
              onClick={() => setOpenReplies((prev) => ({ ...prev, [r.toolCallId]: !prev[r.toolCallId] }))}
              className="inline-flex max-w-full items-center gap-1.5 rounded-lg px-1.5 py-1 text-left text-[13px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
            >
              <MessageSquare className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
              <span className="truncate">{r.label}</span>
              {exp ? <ChevronDown className="h-3.5 w-3.5 shrink-0 opacity-70" /> : <ChevronRight className="h-3.5 w-3.5 shrink-0 opacity-70" />}
            </button>
            {exp && r.body.trim() && (
              <div className="ml-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/65 px-3 py-2 text-[12.5px] whitespace-pre-wrap text-[var(--fg-secondary)]">
                {r.body}
              </div>
            )}
          </div>
        );
      })}

      {notices.length > 0 && (
        <div className="space-y-1">
          <button
            type="button"
            onClick={() => setNoticesOpen((v) => !v)}
            className="inline-flex max-w-full items-center gap-1.5 rounded-lg px-1.5 py-1 text-left text-[13px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
          >
            <Bell className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
            <span className="truncate">
              {notices.length === 1 ? notices[0].label : `后台通知 (${notices.length})`}
            </span>
            {noticesOpen ? <ChevronDown className="h-3.5 w-3.5 shrink-0 opacity-70" /> : <ChevronRight className="h-3.5 w-3.5 shrink-0 opacity-70" />}
          </button>
          {noticesOpen && (
            <div className="ml-2 space-y-1.5 border-l border-[var(--border-subtle)] pl-3">
              {notices.map((n) => (
                <div
                  key={n.toolCallId}
                  className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/65 px-3 py-2 text-[12px]"
                >
                  <div className="font-medium text-[var(--fg-primary)]">{n.label}</div>
                  {n.body.trim() && (
                    <pre className="mt-1 max-h-40 overflow-auto whitespace-pre-wrap font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                      {n.body}
                    </pre>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
const WEB_SUBAGENT_INVOKE_NAMES = new Set([
  "invoke_subagent",
  "agent",
  "subagent",
  "subagentworkflow",
  "workflow",
  "run_workflow",
]);
const WEB_SUBAGENT_AUX_NAMES = new Set([
  "get_subagent_result",
  "steer_subagent",
  "subagent_result",
  "check_subagent",
  "send_subagent_message",
]);

interface WebSubagentRef {
  childId: string;
  label: string;
  status: "running" | "completed" | "error" | "killed";
}

function isWebSubagentInvokeTool(tc: ToolCallRecord): boolean {
  const norm = tc.toolName.trim().toLowerCase();
  if (WEB_SUBAGENT_AUX_NAMES.has(norm)) return false;
  if (tc.taskKind === "subagent") {
    const act = tc.taskAction?.trim().toLowerCase();
    return act !== "status" && act !== "message";
  }
  return WEB_SUBAGENT_INVOKE_NAMES.has(norm);
}

function isWebSubagentAuxTool(tc: ToolCallRecord): boolean {
  const norm = tc.toolName.trim().toLowerCase();
  if (WEB_SUBAGENT_AUX_NAMES.has(norm)) return true;
  if (tc.taskKind === "subagent") {
    const act = tc.taskAction?.trim().toLowerCase();
    return act === "status" || act === "message";
  }
  return false;
}

function extractWebSubagentRoleFromArgs(argsJson: string, index: number): string | null {
  const trimmed = argsJson.trim();
  if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null;
  try {
    const parsed = JSON.parse(trimmed) as unknown;
    const arr = Array.isArray(parsed)
      ? parsed
      : typeof parsed === "object" && parsed !== null
        ? ((parsed as Record<string, unknown>).subagents as unknown[] | undefined) ??
          ((parsed as Record<string, unknown>).Subagents as unknown[] | undefined)
        : undefined;
    const obj = (arr ? arr[index] : parsed) as Record<string, unknown> | undefined;
    if (!obj || typeof obj !== "object") return null;
    for (const k of ["description", "Description", "name", "role", "Role", "subagent_type", "typeName", "TypeName"]) {
      const val = obj[k];
      if (typeof val === "string" && val.trim()) return val.trim();
    }
    return null;
  } catch {
    return null;
  }
}

function extractWebSubagentRefs(
  toolCalls: ToolCallRecord[],
  summaries: SubagentSummary[],
): WebSubagentRef[] {
  const byId = new Map<string, SubagentSummary>();
  for (const s of summaries) byId.set(s.childId.toLowerCase(), s);
  const out = new Map<string, WebSubagentRef>();

  for (const tc of toolCalls) {
    if (!isWebSubagentInvokeTool(tc)) continue;
    const idMatch = /(?:\(ID:\s*|\bAgent:\s*)([a-zA-Z0-9._-]{4,64})/i.exec(tc.resultText ?? "");
    const ids =
      tc.subagentIds && tc.subagentIds.length > 0
        ? tc.subagentIds.filter(Boolean)
        : [tc.taskId || idMatch?.[1] || tc.toolCallId].filter(Boolean);
    ids.forEach((rawId, idx) => {
      const key = rawId.toLowerCase();
      if (out.has(key)) return;
      const sum = byId.get(key);
      const label = (
        sum?.title?.trim() ||
        sum?.agentName?.trim() ||
        extractWebSubagentRoleFromArgs(tc.argsJson, idx) ||
        tc.taskLabel?.split(",")[0]?.trim() ||
        tc.argsSummary.trim() ||
        `子代理 ${idx + 1}`
      ).trim();
      const status: WebSubagentRef["status"] =
        sum?.status === "running"
          ? "running"
          : sum?.status === "killed"
            ? "killed"
            : sum?.status === "failed"
              ? "error"
              : sum?.status === "completed"
                ? "completed"
                : tc.status === "running"
                  ? "running"
                  : tc.status === "error"
                    ? "error"
                    : /Running in background/i.test(tc.resultText ?? "")
                      ? "running"
                      : "completed";
      out.set(key, { childId: rawId, label, status });
    });
  }
  return [...out.values()];
}

function mergeWebSubagentRefs(
  fromTools: WebSubagentRef[],
  summaries: SubagentSummary[],
): WebSubagentRef[] {
  const merged = new Map<string, WebSubagentRef>();
  for (const ref of fromTools) merged.set(ref.childId.toLowerCase(), ref);
  for (const s of summaries) {
    const key = s.childId.toLowerCase();
    const prev = merged.get(key);
    const status: WebSubagentRef["status"] =
      s.killed || s.status === "killed"
        ? "killed"
        : s.status === "running"
          ? "running"
          : s.status === "failed"
            ? "error"
            : "completed";
    merged.set(key, {
      childId: s.childId,
      label: prev?.label || s.title || s.agentName || `子代理 ${s.childId.slice(0, 6)}`,
      status,
    });
  }
  return [...merged.values()].sort((a, b) => {
    const rank = (x: WebSubagentRef["status"]) => (x === "running" ? 0 : x === "error" ? 1 : 2);
    return rank(a.status) - rank(b.status);
  });
}

function WebStepPlanCard({ todos, isStreaming }: { todos: TodoItem[]; isStreaming: boolean }) {
  const [expanded, setExpanded] = useState(false);
  if (todos.length === 0) return null;

  const skipped = todos.filter((t) => t.status === "skipped").length;
  const failed = todos.filter((t) => t.status === "failed").length;
  const done = todos.filter((t) => t.status === "completed").length;
  const total = todos.length - skipped;
  const pct = total > 0 ? Math.min(1, Math.max(0, done / total)) : 0;
  const radius = 4.5;
  const circ = 2 * Math.PI * radius;

  const summaryParts = [
    total > 0 ? `${done}/${total} 步` : null,
    failed > 0 ? `${failed} 失败` : null,
    skipped > 0 ? `${skipped} 已跳过` : null,
  ].filter(Boolean);

  return (
    <div className="space-y-1.5 text-xs">
      <button
        type="button"
        onClick={() => setExpanded((v) => !v)}
        className="inline-flex items-center gap-1.5 rounded-lg px-1.5 py-1 text-[13px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
      >
        <svg className="h-3.5 w-3.5 -rotate-90" viewBox="0 0 14 14" aria-hidden="true">
          <circle cx="7" cy="7" r={radius} fill="none" stroke="currentColor" strokeOpacity="0.25" strokeWidth="2" />
          {pct > 0 && (
            <circle
              cx="7"
              cy="7"
              r={radius}
              fill="none"
              stroke="currentColor"
              strokeWidth="2"
              strokeLinecap="round"
              strokeDasharray={`${circ * pct} ${circ}`}
            />
          )}
        </svg>
        <span className="font-mono-tabular">{summaryParts.join(" · ")}</span>
        {expanded ? <ChevronDown className="h-3.5 w-3.5 opacity-70" /> : <ChevronRight className="h-3.5 w-3.5 opacity-70" />}
      </button>

      {expanded && (
        <div className="space-y-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/45 px-3 py-2.5">
          {todos.map((item) => {
            const isActive = item.status === "in_progress";
            const label =
              isActive && item.activeForm && item.activeForm !== item.subject
                ? `${item.subject} · ${item.activeForm}`
                : item.subject;
            return (
              <div key={item.id} className="flex items-center gap-2.5 text-[13px]">
                <span className="flex h-4 w-4 shrink-0 items-center justify-center">
                  {item.status === "completed" ? (
                    <CheckCircle2 className="h-4 w-4 text-[var(--fg-muted)]" />
                  ) : item.status === "failed" ? (
                    <AlertTriangle className="h-4 w-4 text-[var(--danger)]" />
                  ) : isActive ? (
                    isStreaming ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent)]" />
                    ) : (
                      <PauseCircle className="h-4 w-4 text-[var(--fg-muted)]" />
                    )
                  ) : item.status === "skipped" ? (
                    <Circle className="h-3.5 w-3.5 stroke-dashed text-[var(--fg-muted)] opacity-60" />
                  ) : (
                    <Circle className="h-3.5 w-3.5 text-[var(--fg-muted)]" />
                  )}
                </span>
                <span
                  className={`min-w-0 flex-1 truncate ${
                    item.status === "completed"
                      ? "text-[var(--fg-muted)]"
                      : item.status === "skipped"
                        ? "text-[var(--fg-muted)] line-through"
                        : "text-[var(--fg-primary)]"
                  }`}
                >
                  {label}
                </span>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

function WebSubagentInlineSection({
  refs,
  isTurnStreaming,
  onOpenSubagent,
}: {
  refs: WebSubagentRef[];
  isTurnStreaming: boolean;
  onOpenSubagent: (childId: string) => void;
}) {
  const [expanded, setExpanded] = useState(false);
  if (refs.length === 0) return null;

  const renderRow = (ref: WebSubagentRef) => (
    <button
      key={ref.childId}
      type="button"
      onClick={() => onOpenSubagent(ref.childId)}
      className="flex min-h-8 w-full items-center gap-2 rounded-lg px-2 py-1 text-left text-[13px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
    >
      {ref.status === "running" ? (
        <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-[var(--accent)]" />
      ) : ref.status === "error" ? (
        <AlertTriangle className="h-3.5 w-3.5 shrink-0 text-[var(--danger)]" />
      ) : (
        <CheckCircle2 className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)] opacity-70" />
      )}
      <span className="min-w-0 flex-1 truncate">{ref.label}</span>
      <ChevronRight className="h-3.5 w-3.5 shrink-0 opacity-60" />
    </button>
  );

  if (refs.length === 1) {
    return <div className="space-y-0.5">{renderRow(refs[0])}</div>;
  }

  const anyRunning = isTurnStreaming && refs.some((r) => r.status === "running");
  return (
    <div className="space-y-1">
      <button
        type="button"
        onClick={() => setExpanded((v) => !v)}
        className="flex min-h-8 w-full items-center gap-1.5 rounded-lg px-2 py-1 text-left text-[13px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
      >
        {anyRunning ? (
          <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-[var(--accent)]" />
        ) : (
          <Bot className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
        )}
        <span>{anyRunning ? `正在启动 ${refs.length} 个子代理` : `已启动 ${refs.length} 个子代理`}</span>
        {expanded ? <ChevronDown className="h-3.5 w-3.5 opacity-70" /> : <ChevronRight className="h-3.5 w-3.5 opacity-70" />}
      </button>
      {expanded && (
        <div className="ml-3 space-y-0.5 border-l border-[var(--border-subtle)] pl-2">
          {refs.map(renderRow)}
        </div>
      )}
    </div>
  );
}

function WebSubagentTranscriptModal({
  api,
  threadId,
  childId,
  allSubagents,
  allowDirectMessage = false,
  onOpenSwarmBoard,
  onSwitchSubagent,
  onClose,
}: {
  api: ApsisApiClient;
  threadId: string;
  childId: string;
  allSubagents: WebSubagentRef[];
  allowDirectMessage?: boolean;
  onOpenSwarmBoard?: (uri?: string) => void;
  onSwitchSubagent: (id: string) => void;
  onClose: () => void;
}) {
  const [transcript, setTranscript] = useState<SubagentTranscript | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [traceOpen, setTraceOpen] = useState(false);
  const [replyInput, setReplyInput] = useState("");
  const [sendingReply, setSendingReply] = useState(false);
  const [sendError, setSendError] = useState<string | null>(null);
  const [refreshNonce, setRefreshNonce] = useState(0);

  useEffect(() => {
    let cancelled = false;
    let timer: number | null = null;
    if (refreshNonce === 0) {
      setLoading(true);
      setTraceOpen(false);
    }
    setError(null);

    const load = async () => {
      try {
        const res = await api.getSubagentTranscript(threadId, childId, false);
        if (cancelled) return;
        setTranscript(res);
        setLoading(false);
        setError(null);
        if (res.status === "running") {
          timer = window.setTimeout(() => void load(), 1500);
        }
      } catch (err) {
        if (cancelled) return;
        setLoading(false);
        setError(err instanceof Error ? err.message : "读取子代理对话失败");
      }
    };
    void load();
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [api, threadId, childId, refreshNonce]);

  useEffect(() => {
    const onKey = (e: globalThis.KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const steps = transcript?.steps ?? [];
  const replyBody = useMemo(() => {
    for (let i = steps.length - 1; i >= 0; i--) {
      if (steps[i].kind === "agent" && steps[i].text.trim()) return steps[i].text;
    }
    return null;
  }, [steps]);
  const traceSteps = useMemo(() => steps.filter((s) => s.kind !== "agent"), [steps]);
  const durationSec = transcript?.telemetry?.durationMs ? Math.round(transcript.telemetry.durationMs / 1000) : 0;
  const workedLabel =
    transcript?.status === "running" && durationSec === 0
      ? "正在工作…"
      : durationSec >= 60
        ? `已工作 ${Math.floor(durationSec / 60)}m ${durationSec % 60}s`
        : `已工作 ${durationSec}s`;

  const currentRef = allSubagents.find((s) => s.childId.toLowerCase() === childId.toLowerCase());
  const headerTitle = transcript?.title || transcript?.agentName || currentRef?.label || `子代理 ${childId.slice(0, 8)}`;

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/45 p-0 backdrop-blur-xs sm:items-center sm:p-4"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="luminous-glass flex max-h-[84dvh] w-full max-w-2xl flex-col overflow-hidden rounded-t-2xl border border-[var(--border-strong)] bg-[var(--bg-canvas)] shadow-2xl sm:rounded-2xl">
        {/* Top multi-subagent switch strip */}
        {allSubagents.length > 1 && (
          <div className="flex items-center gap-1.5 overflow-x-auto border-b border-[var(--border-subtle)] px-3 py-2">
            {allSubagents.map((s) => {
              const active = s.childId.toLowerCase() === childId.toLowerCase();
              return (
                <button
                  key={s.childId}
                  type="button"
                  onClick={() => onSwitchSubagent(s.childId)}
                  className={`inline-flex shrink-0 items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition ${
                    active
                      ? "border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border border-transparent bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  }`}
                >
                  {s.status === "running" && <Loader2 className="h-3 w-3 animate-spin" />}
                  <span className="max-w-[160px] truncate">{s.label}</span>
                </button>
              );
            })}
          </div>
        )}

        {/* Header */}
        <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3">
          <div className="flex min-w-0 items-center gap-2">
            <Bot className="h-4 w-4 shrink-0 text-[var(--accent)]" />
            <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">{headerTitle}</span>
            {transcript?.agentName && transcript.agentName !== headerTitle && (
              <span className="shrink-0 rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[11px] text-[var(--fg-muted)]">
                {transcript.agentName}
              </span>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Body */}
        <div className="flex-1 space-y-3 overflow-y-auto px-4 py-3.5 text-sm">
          {loading && !transcript && (
            <div className="flex items-center justify-center py-10 text-xs text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin" />
              正在加载子代理对话…
            </div>
          )}

          {error && (
            <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-3 py-2 text-xs text-[var(--danger)]">
              {error}
            </div>
          )}

          {transcript && (
            <>
              <button
                type="button"
                onClick={() => setTraceOpen((v) => !v)}
                className="flex w-full items-center gap-1.5 rounded-lg px-2 py-1.5 text-xs text-[var(--fg-secondary)] hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
              >
                {transcript.status === "running" && <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent)]" />}
                <span>{workedLabel}</span>
                {traceSteps.length > 0 && (
                  <span className="font-mono-tabular text-[var(--fg-muted)]">· {traceSteps.length} 步轨迹</span>
                )}
                {transcript.telemetry?.model && (
                  <span className="ml-auto font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                    {transcript.telemetry.model}
                  </span>
                )}
                {traceOpen ? <ChevronDown className="h-3.5 w-3.5" /> : <ChevronRight className="h-3.5 w-3.5" />}
              </button>

              {traceOpen && traceSteps.length > 0 && (
                <div className="space-y-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/60 p-3 text-xs">
                  {traceSteps.map((step, i) => (
                    <div key={i} className="space-y-1">
                      {step.kind === "user" && (
                        <div className="rounded-lg bg-[var(--bg-card-alt)] px-2.5 py-2 whitespace-pre-wrap text-[var(--fg-primary)]">
                          {step.text}
                        </div>
                      )}
                      {step.kind === "thinking" && (
                        <div className="whitespace-pre-wrap text-[var(--fg-muted)]">{step.text}</div>
                      )}
                      {step.kind === "tool" && (
                        <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-code)] px-2.5 py-1.5 font-mono-tabular text-[11px]">
                          <div className="font-medium text-[var(--fg-primary)]">
                            {step.toolName}
                            {step.toolArgs ? ` · ${step.toolArgs}` : ""}
                          </div>
                          {step.text && step.text !== step.toolArgs && (
                            <pre className="mt-1 max-h-28 overflow-auto whitespace-pre-wrap text-[var(--fg-muted)]">
                              {step.text.slice(0, 500)}
                            </pre>
                          )}
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              )}

              {replyBody ? (
                <MarkdownRenderer
                  markdown={replyBody}
                  onOpenArtifact={() => {}}
                  onOpenSwarmBoard={onOpenSwarmBoard}
                />
              ) : transcript.status !== "running" ? (
                <div className="text-xs text-[var(--fg-muted)]">子代理已完成执行。</div>
              ) : null}
            </>
          )}
        </div>

        {/* Direct follow-up composer for Agy Hub subagents */}
        {allowDirectMessage && (
          <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-card)]/60 px-4 py-2.5">
            {sendError && (
              <div className="mb-1.5 text-xs text-[var(--danger)]">{sendError}</div>
            )}
            <form
              className="flex items-center gap-2"
              onSubmit={(e) => {
                e.preventDefault();
                const txt = replyInput.trim();
                if (!txt || sendingReply) return;
                setSendingReply(true);
                setSendError(null);
                void api
                  .sendSubagentMessage(threadId, childId, txt)
                  .then(() => {
                    setReplyInput("");
                    setRefreshNonce((n) => n + 1);
                  })
                  .catch((err) => {
                    setSendError(err instanceof Error ? err.message : "发送失败");
                  })
                  .finally(() => setSendingReply(false));
              }}
            >
              <input
                type="text"
                value={replyInput}
                onChange={(e) => setReplyInput(e.target.value)}
                placeholder="向子代理发送追问消息…"
                className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-3 py-1.5 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
              />
              <button
                type="submit"
                disabled={sendingReply || !replyInput.trim()}
                className="inline-flex h-8 items-center gap-1 rounded-xl bg-[var(--accent)] px-3 text-xs font-medium text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
              >
                {sendingReply ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Send className="h-3.5 w-3.5" />}
                发送
              </button>
            </form>
          </div>
        )}
      </div>
    </div>
  );
}

function parseWebCodeAction(tc: ToolCallRecord): WebCodeActionMeta | null {
  const norm = tc.toolName.trim().toLowerCase();
  if (!WEB_EDIT_TOOL_NAMES.has(norm)) return null;
  let obj: Record<string, unknown> | null = null;
  if (tc.argsJson.trim().startsWith("{")) {
    try {
      obj = JSON.parse(tc.argsJson) as Record<string, unknown>;
    } catch {
      obj = null;
    }
  }
  const rawPath = String(
    obj?.path ?? obj?.Path ?? obj?.file_path ?? obj?.filePath ?? obj?.TargetFile ?? tc.argsSummary ?? "",
  )
    .trim()
    .replace(/^@+/, "");
  if (!rawPath || rawPath.includes("\n")) return null;

  const rawAction = typeof obj?.action === "string" ? obj.action.toLowerCase() : "";
  const action: "edit" | "create" | "delete" =
    rawAction === "create" || rawAction === "delete" || rawAction === "edit"
      ? rawAction
      : norm === "write" || norm === "write_file" || norm === "create_file"
        ? "create"
        : norm.includes("delete") || norm.includes("remove")
          ? "delete"
          : "edit";

  const diffLines: WebDiffLine[] = [];
  if (Array.isArray(obj?.diffLines)) {
    for (const item of obj.diffLines) {
      if (typeof item === "object" && item !== null) {
        const rec = item as Record<string, unknown>;
        if (typeof rec.text === "string") {
          const t = rec.type === "insert" || rec.type === "delete" ? rec.type : "unchanged";
          diffLines.push({ text: rec.text, type: t });
        }
      }
    }
  }
  const additions =
    typeof obj?.additions === "number"
      ? obj.additions
      : diffLines.filter((l) => l.type === "insert").length;
  const deletions =
    typeof obj?.deletions === "number"
      ? obj.deletions
      : diffLines.filter((l) => l.type === "delete").length;
  const stepIndex =
    typeof obj?.stepIndex === "number" && Number.isFinite(obj.stepIndex) && obj.stepIndex >= 0
      ? Math.floor(obj.stepIndex)
      : null;
  const slashIdx = rawPath.lastIndexOf("/");
  const fileName = slashIdx >= 0 ? rawPath.slice(slashIdx + 1) || rawPath : rawPath;
  const parentDir = slashIdx > 0 ? rawPath.slice(0, slashIdx) : "";
  return { path: rawPath, fileName, parentDir, action, additions, deletions, stepIndex, diffLines };
}

function extractWebChangedFiles(toolCalls: ToolCallRecord[]): WebCodeActionMeta[] {
  const byPath = new Map<string, WebCodeActionMeta>();
  for (const tc of toolCalls) {
    if (tc.status === "error") continue;
    const meta = parseWebCodeAction(tc);
    if (!meta) continue;
    const prev = byPath.get(meta.path);
    if (!prev) {
      byPath.set(meta.path, { ...meta, diffLines: [...meta.diffLines] });
    } else {
      const mergedStep =
        prev.stepIndex === null
          ? meta.stepIndex
          : meta.stepIndex === null
            ? prev.stepIndex
            : Math.max(prev.stepIndex, meta.stepIndex);
      byPath.set(meta.path, {
        ...prev,
        action: meta.action === "delete" ? "delete" : prev.action === "create" ? "create" : "edit",
        additions: prev.additions + meta.additions,
        deletions: prev.deletions + meta.deletions,
        stepIndex: mergedStep,
        diffLines: [...prev.diffLines, ...meta.diffLines].slice(0, 180),
      });
    }
  }
  return [...byPath.values()];
}

function WebDiffLinesPreview({ lines }: { lines: WebDiffLine[] }) {
  if (lines.length === 0) return null;
  return (
    <div className="max-h-56 overflow-auto rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-code)] font-mono-tabular text-[11px] leading-[1.45]">
      {lines.map((line, idx) => (
        <div
          key={idx}
          className={`flex gap-2 px-2 py-px whitespace-pre-wrap break-all ${
            line.type === "insert"
              ? "border-l-2 border-[var(--success)] bg-[var(--diff-add-bg)] text-[var(--success)]"
              : line.type === "delete"
                ? "border-l-2 border-[var(--danger)] bg-[var(--diff-del-bg)] text-[var(--danger)]"
                : "border-l-2 border-transparent text-[var(--fg-muted)]"
          }`}
        >
          <span className="w-3 shrink-0 select-none opacity-70">
            {line.type === "insert" ? "+" : line.type === "delete" ? "-" : " "}
          </span>
          <span className="min-w-0 flex-1">{line.text}</span>
        </div>
      ))}
    </div>
  );
}

function WebChangedFilesCard({
  files,
  onOpenReview,
}: {
  files: WebCodeActionMeta[];
  onOpenReview?: (focusPath?: string | null) => void;
}) {
  const [open, setOpen] = useState(false);
  const [expandedPath, setExpandedPath] = useState<string | null>(null);
  const totalAdd = files.reduce((acc, f) => acc + f.additions, 0);
  const totalDel = files.reduce((acc, f) => acc + f.deletions, 0);

  return (
    <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/70 text-xs">
      <div className="flex items-center gap-1.5 px-3 py-2">
        <button
          type="button"
          onClick={() => setOpen((v) => !v)}
          className="flex min-w-0 flex-1 items-center gap-2 text-left text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        >
          <FileCode2 className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
          <span className="truncate font-medium">已更改 {files.length} 个文件</span>
          <span className="shrink-0 font-mono-tabular text-[var(--success)]">+{totalAdd}</span>
          <span className="shrink-0 font-mono-tabular text-[var(--danger)]">-{totalDel}</span>
          <span className="ml-auto shrink-0">
            {open ? <ChevronDown className="h-3.5 w-3.5" /> : <ChevronRight className="h-3.5 w-3.5" />}
          </span>
        </button>
        {onOpenReview && (
          <button
            type="button"
            onClick={() => onOpenReview(null)}
            title="打开全屏 Unified / Split 代码变更审阅面板"
            className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2 py-0.5 text-[11px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
          >
            <Columns2 className="h-3 w-3" />
            <span>审阅 Diff</span>
          </button>
        )}
      </div>
      {open && (
        <div className="divide-y divide-[var(--border-subtle)] border-t border-[var(--border-subtle)]">
          {files.map((f) => {
            const isExp = expandedPath === f.path;
            return (
              <div key={f.path} className="px-3 py-2">
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => setExpandedPath(isExp ? null : f.path)}
                    className="flex min-w-0 flex-1 items-center gap-2 text-left"
                  >
                    <span className="truncate font-medium text-[var(--fg-primary)]">{f.fileName}</span>
                    {f.parentDir && (
                      <span className="min-w-0 flex-1 truncate text-[11px] text-[var(--fg-muted)]">
                        {f.parentDir}
                      </span>
                    )}
                    {!f.parentDir && <span className="flex-1" />}
                    <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--success)]">+{f.additions}</span>
                    <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--danger)]">-{f.deletions}</span>
                  </button>
                  {onOpenReview && (
                    <button
                      type="button"
                      onClick={() => onOpenReview(f.path)}
                      title={`在 Diff 面板中审阅 ${f.fileName}`}
                      className="shrink-0 rounded-md px-1.5 py-0.5 text-[10.5px] font-medium text-[var(--accent)] hover:bg-[var(--accent-soft)]"
                    >
                      审阅
                    </button>
                  )}
                </div>
                {isExp && f.diffLines.length > 0 && (
                  <div className="mt-2">
                    <WebDiffLinesPreview lines={f.diffLines} />
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

function WebExecutionTrace({
  thinking,
  toolCalls,
  live,
  hidePlanTools = false,
  hideSubagentTools = false,
  onOpenSwarmBoard,
}: {
  thinking: string | null | undefined;
  toolCalls: ToolCallRecord[];
  live: boolean;
  hidePlanTools?: boolean;
  hideSubagentTools?: boolean;
  onOpenSwarmBoard?: (uri?: string, intent?: SwarmBoardOpenIntent | null) => void;
}) {
  const visibleCalls = useMemo(
    () =>
      toolCalls.filter((tc) => {
        if (hidePlanTools && WEB_PLAN_TOOL_NAMES.has(tc.toolName.trim().toLowerCase())) return false;
        if (
          hideSubagentTools &&
          !isSwarmToolCall(tc) &&
          (isWebSubagentInvokeTool(tc) || isWebSubagentAuxTool(tc))
        ) {
          return false;
        }
        if (isWebNoticeOrReplyTool(tc)) return false;
        return true;
      }),
    [toolCalls, hidePlanTools, hideSubagentTools],
  );
  // 对齐移动端与 Agy Hub：无论历史、报错还是流式进行中，默认一律折叠为单行紧凑摘要。
  const [open, setOpen] = useState(false);
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const hasThinking = Boolean(thinking && thinking.trim().length > 0);
  if (!hasThinking && visibleCalls.length === 0) return null;

  const runningTool = [...visibleCalls].reverse().find((t) => t.status === "running");
  const errorCount = visibleCalls.filter((t) => t.status === "error").length;
  const totalDurationMs = visibleCalls.reduce(
    (acc, tc) => acc + (typeof tc.durationMs === "number" && tc.durationMs > 0 ? tc.durationMs : 0),
    0,
  );
  const durationLabel = formatWorkedDurationCompact(totalDurationMs);

  let triggerLabel: string;
  if (live) {
    if (runningTool) {
      const swarmRunning = parseSwarmToolCallMeta(runningTool);
      const codeMeta = parseWebCodeAction(runningTool);
      if (swarmRunning?.isParked) {
        triggerLabel = "休眠等待蜂群消息…";
      } else if (swarmRunning) {
        triggerLabel = `${swarmRunning.title}…`;
      } else {
        const activeDesc = codeMeta
          ? `${codeMeta.action === "create" ? "新建" : codeMeta.action === "delete" ? "删除" : "编辑"} ${codeMeta.fileName}`
          : webToolDisplayName(runningTool.toolName);
        triggerLabel = `正在调用 ${activeDesc}…`;
      }
    } else if (visibleCalls.length > 0) {
      triggerLabel = `正在执行 · ${visibleCalls.length} 步`;
    } else {
      triggerLabel = "正在深度思考…";
    }
  } else if (visibleCalls.length === 0) {
    triggerLabel = `思考过程 · ${thinking!.trim().length} 字`;
  } else if (durationLabel) {
    triggerLabel = `已工作 ${durationLabel}`;
  } else {
    triggerLabel = `已执行 ${visibleCalls.length} 项操作`;
  }

  return (
    <div className="space-y-1.5 text-xs">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className="inline-flex max-w-full items-center gap-1.5 rounded-lg px-1.5 py-1 text-left text-[13px] text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
      >
        {live ? (
          <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-[var(--accent)]" />
        ) : visibleCalls.length === 0 ? (
          <Brain className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
        ) : (
          <Wrench className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
        )}
        <span className={`truncate ${live ? "font-medium text-[var(--accent)]" : ""}`}>{triggerLabel}</span>
        {visibleCalls.length > 0 && (!live ? Boolean(durationLabel) : Boolean(runningTool)) && (
          <span className="shrink-0 font-mono-tabular text-[11.5px] text-[var(--fg-muted)]">
            · {visibleCalls.length} 步
          </span>
        )}
        {errorCount > 0 && (
          <span className="shrink-0 font-mono-tabular text-[11.5px] text-[var(--danger)]">
            · {errorCount} 报错
          </span>
        )}
        {open ? (
          <ChevronDown className="h-3.5 w-3.5 shrink-0 opacity-70" />
        ) : (
          <ChevronRight className="h-3.5 w-3.5 shrink-0 opacity-70" />
        )}
      </button>

      {open && (
        <div className="ml-2 space-y-1.5 border-l border-[var(--border-subtle)] pl-3">
          {hasThinking && (
            <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/65 px-3 py-2">
              <div className="mb-1 flex items-center gap-1.5 text-[11px] font-medium text-[var(--fg-muted)]">
                <Brain className="h-3 w-3" />
                <span>思考过程 · {thinking!.trim().length} 字</span>
              </div>
              <div className="max-h-52 overflow-y-auto whitespace-pre-wrap leading-relaxed text-[var(--fg-muted)]">
                {thinking}
              </div>
            </div>
          )}

          {visibleCalls.length > 0 && (
            <div className="divide-y divide-[var(--border-subtle)] rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/65">
              {visibleCalls.map((tc) => {
                const isExp = expandedId === tc.toolCallId;
                const codeMeta = parseWebCodeAction(tc);
                const swarmMeta = parseSwarmToolCallMeta(tc);
                const verb = codeMeta
                  ? codeMeta.action === "create"
                    ? tc.status === "running"
                      ? "正在新建"
                      : "已新建"
                    : codeMeta.action === "delete"
                      ? tc.status === "running"
                        ? "正在删除"
                        : "已删除"
                      : tc.status === "running"
                        ? "正在编辑"
                        : "已编辑"
                  : null;
                const displayName = webToolDisplayName(tc.toolName);
                const cleanSummary =
                  tc.argsSummary && tc.argsSummary.trim().toLowerCase() !== "generic" ? tc.argsSummary.trim() : "";
                return (
                  <div key={tc.toolCallId} className="px-2.5 py-1.5">
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => setExpandedId(isExp ? null : tc.toolCallId)}
                        className="flex min-w-0 flex-1 items-center gap-2 text-left"
                      >
                        {swarmMeta?.isParked ? (
                          <Moon className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                        ) : tc.status === "running" ? (
                          <Loader2 className="h-3.5 w-3.5 shrink-0 animate-spin text-[var(--accent)]" />
                        ) : tc.status === "error" ? (
                          <AlertTriangle className="h-3.5 w-3.5 shrink-0 text-[var(--danger)]" />
                        ) : swarmMeta ? (
                          swarmMeta.kind === "post_message" ? (
                            <MessageSquare className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                          ) : (
                            <Users className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                          )
                        ) : codeMeta ? (
                          <FileCode2 className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                        ) : (
                          <CheckCircle2 className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)] opacity-70" />
                        )}
                        {codeMeta ? (
                          <>
                            <span className="shrink-0 text-[var(--fg-muted)]">{verb}</span>
                            <span className="truncate font-mono-tabular font-medium text-[var(--fg-primary)]">
                              {codeMeta.fileName}
                            </span>
                            <span className="flex-1" />
                            {tc.status !== "running" && (
                              <span className="shrink-0 font-mono-tabular text-[11px]">
                                <span className="text-[var(--success)]">+{codeMeta.additions}</span>{" "}
                                <span className="text-[var(--danger)]">-{codeMeta.deletions}</span>
                              </span>
                            )}
                          </>
                        ) : swarmMeta ? (
                          <>
                            <span className="shrink-0 font-medium text-[var(--fg-primary)]">
                              {swarmMeta.title}
                            </span>
                            {swarmMeta.channel && (
                              <span className="shrink-0 rounded bg-[var(--success-soft)] px-1.5 py-px font-mono-tabular text-[10px] text-[var(--success)]">
                                #{swarmMeta.channel}
                              </span>
                            )}
                            {swarmMeta.tags.map((tag) => (
                              <span
                                key={tag}
                                className={`shrink-0 rounded px-1.5 py-px text-[10px] font-medium ${
                                  tag === "done"
                                    ? "bg-[var(--success-soft)] text-[var(--success)]"
                                    : tag === "quota"
                                      ? "bg-[var(--danger-soft)] text-[var(--danger)]"
                                      : "bg-[var(--warning-soft)] text-[var(--warning)]"
                                }`}
                              >
                                {tag === "done" ? "完成" : tag === "stall" ? "停滞" : tag === "quota" ? "额度" : "受阻"}
                              </span>
                            ))}
                            {swarmMeta.badge && !swarmMeta.seq && (
                              <span className="shrink-0 rounded bg-[var(--accent-soft)] px-1.5 py-px font-mono-tabular text-[10px] text-[var(--accent)]">
                                {swarmMeta.badge}
                              </span>
                            )}
                            <span className="min-w-0 flex-1 truncate font-mono-tabular text-[11.5px] text-[var(--fg-muted)]">
                              {swarmMeta.subtitle}
                            </span>
                          </>
                        ) : (
                          <>
                            <span className="shrink-0 font-medium text-[var(--fg-primary)]">{displayName}</span>
                            {tc.bypassedSandbox && (
                              <span className="inline-flex items-center gap-0.5 rounded bg-[var(--warning-soft)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--warning)]">
                                <ShieldAlert className="h-2.5 w-2.5" />
                                宿主机直跑
                              </span>
                            )}
                            <span className="min-w-0 flex-1 truncate font-mono-tabular text-[11.5px] text-[var(--fg-muted)]">
                              {cleanSummary}
                            </span>
                          </>
                        )}
                        {tc.durationMs !== null && (
                          <span className="shrink-0 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                            {tc.durationMs < 1000 ? `${tc.durationMs}ms` : `${(tc.durationMs / 1000).toFixed(1)}s`}
                          </span>
                        )}
                      </button>

                      {swarmMeta && onOpenSwarmBoard && (
                        <>
                          {swarmMeta.seq && (
                            <button
                              type="button"
                              onClick={() =>
                                onOpenSwarmBoard(undefined, {
                                  tab: "board",
                                  seq: swarmMeta.seq,
                                  channel: swarmMeta.channel ?? null,
                                })
                              }
                              className="shrink-0 rounded-md bg-[var(--accent-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--accent)] transition hover:brightness-110"
                              title="在蜂群公告板定位此消息"
                            >
                              #{swarmMeta.seq}
                            </button>
                          )}
                          {(swarmMeta.openBoardUri || swarmMeta.isParked || swarmMeta.kind === "swarm") && (
                            <button
                              type="button"
                              onClick={() =>
                                onOpenSwarmBoard(
                                  swarmMeta.openBoardUri ?? undefined,
                                  swarmMeta.openBoardUri
                                    ? null
                                    : swarmMeta.targetMember
                                      ? { tab: "members", member: swarmMeta.targetMember }
                                      : { tab: "overview" },
                                )
                              }
                              className="shrink-0 rounded-md border border-[var(--accent-border)] bg-[var(--accent-soft)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--accent)] transition hover:brightness-110"
                            >
                              看板
                            </button>
                          )}
                        </>
                      )}
                    </div>
                    {isExp && (
                      <div className="mt-2 space-y-1.5">
                        {codeMeta && codeMeta.diffLines.length > 0 ? (
                          <WebDiffLinesPreview lines={codeMeta.diffLines} />
                        ) : (
                          <div className="space-y-1.5 rounded-lg bg-[var(--bg-code)] p-2.5 font-mono-tabular text-[11px]">
                            {tc.argsJson && (
                              <div>
                                <div className="mb-0.5 text-[10px] uppercase text-[var(--fg-muted)]">Arguments</div>
                                <pre className="max-h-36 overflow-auto whitespace-pre-wrap text-[var(--fg-secondary)]">
                                  {tc.argsJson}
                                </pre>
                              </div>
                            )}
                            {tc.resultText && (
                              <div>
                                <div className="mb-0.5 text-[10px] uppercase text-[var(--fg-muted)]">Output</div>
                                <pre className="max-h-48 overflow-auto whitespace-pre-wrap text-[var(--fg-primary)]">
                                  {tc.resultText}
                                </pre>
                              </div>
                            )}
                          </div>
                        )}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </div>
  );
}

function TodoBanner({ todos, onClose }: { todos: TodoItem[]; onClose: () => void }) {
  return (
    <div className="border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/85 px-5 py-3 text-xs">
      <div className="mx-auto max-w-3xl space-y-2">
        <div className="flex items-center justify-between">
          <span className="font-semibold text-[var(--fg-primary)]">任务清单</span>
          <button type="button" onClick={onClose} className="text-[var(--fg-muted)] hover:text-[var(--fg-primary)]">
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
        <div className="flex gap-1">
          {todos.map((t) => (
            <div
              key={t.id}
              className={`h-1.5 flex-1 rounded-full ${
                t.status === "completed"
                  ? "bg-[var(--success)]"
                  : t.status === "in_progress"
                    ? "bg-[var(--accent)]"
                    : t.status === "failed"
                      ? "bg-[var(--danger)]"
                      : "bg-[var(--border-strong)]"
              }`}
            />
          ))}
        </div>
        <div className="max-h-40 space-y-1 overflow-y-auto">
          {todos.map((t) => (
            <div key={t.id} className="flex items-center gap-2">
              <span
                className={`h-1.5 w-1.5 rounded-full ${
                  t.status === "completed"
                    ? "bg-[var(--success)]"
                    : t.status === "in_progress"
                      ? "bg-[var(--accent)] living-dot"
                      : t.status === "failed"
                        ? "bg-[var(--danger)]"
                        : "bg-[var(--fg-muted)]"
                }`}
              />
              <span
                className={
                  t.status === "completed"
                    ? "text-[var(--fg-muted)] line-through"
                    : t.status === "in_progress"
                      ? "font-medium text-[var(--fg-primary)]"
                      : "text-[var(--fg-secondary)]"
                }
              >
                {t.status === "in_progress" && t.activeForm ? t.activeForm : t.subject}
              </span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

function PendingApprovalCard({
  request,
  onRespond,
}: {
  request: PendingUiRequest;
  onRespond: (payload: { requestId: string; value?: string; confirmed?: boolean; cancelled?: boolean }) => Promise<void>;
}) {
  const [collapsed, setCollapsed] = useState(false);
  const [textValue, setTextValue] = useState(request.prefill || "");
  const [otherMode, setOtherMode] = useState(false);
  const [otherText, setOtherText] = useState("");
  const [formAnswers, setFormAnswers] = useState<Record<string, string | string[] | boolean>>({});
  const [fieldOtherOpen, setFieldOtherOpen] = useState<Record<string, boolean>>({});
  const [fieldOtherText, setFieldOtherText] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setCollapsed(false);
    setTextValue(request.prefill || "");
    setOtherMode(false);
    setOtherText("");
    const defaults: Record<string, string | string[] | boolean> = {};
    for (let idx = 0; idx < (request.fields ?? []).length; idx++) {
      const field = request.fields![idx];
      const key = field.id.trim() || `field_${idx}`;
      if (field.defaultValue !== undefined && field.defaultValue !== null) {
        defaults[key] = field.defaultValue;
      }
    }
    setFormAnswers(defaults);
    setFieldOtherOpen({});
    setFieldOtherText({});
  }, [request.id, request.title, request.message]);

  const isStructuredForm = request.method === "form" && Array.isArray(request.fields) && request.fields.length > 0;
  const isConfirm = request.method === "confirm";

  async function submit(payload: { value?: string; confirmed?: boolean; cancelled?: boolean }) {
    setBusy(true);
    try {
      await onRespond({ requestId: request.id, ...payload });
    } finally {
      setBusy(false);
    }
  }

  const canSubmitForm =
    !isStructuredForm ||
    (request.fields ?? []).every((field, idx) => {
      if (!field.required) return true;
      const key = field.id.trim() || `field_${idx}`;
      const val = formAnswers[key];
      if (field.kind === "boolean") return typeof val === "boolean";
      if (field.kind === "multi") return Array.isArray(val) && val.length > 0;
      return typeof val === "string" && val.trim().length > 0;
    });

  return (
    <div
      className={`luminous-glass animate-bloom flex max-h-[42dvh] flex-col overflow-hidden rounded-2xl text-sm shadow-xl ${
        isConfirm ? "border-[var(--warning)]/45" : "border-[var(--border-strong)]"
      }`}
    >
      {/* Pinned Collapsible Header */}
      <div className="flex shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3.5 py-2">
        <button
          type="button"
          onClick={() => setCollapsed((v) => !v)}
          className="flex min-w-0 flex-1 items-center gap-2 text-left"
        >
          <ShieldAlert className={`h-3.5 w-3.5 shrink-0 ${isConfirm ? "text-[var(--warning)]" : "text-[var(--accent)]"}`} />
          <span className="truncate text-xs font-semibold text-[var(--fg-primary)]">{request.title}</span>
        </button>
        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            title={collapsed ? "展开" : "收起"}
            onClick={() => setCollapsed((v) => !v)}
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            {collapsed ? <ChevronRight className="h-3.5 w-3.5" /> : <ChevronDown className="h-3.5 w-3.5" />}
          </button>
          <button
            type="button"
            title="取消"
            disabled={busy}
            onClick={() => void submit({ cancelled: true })}
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--danger)]"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>

      {!collapsed && (
        <>
          {/* Scrollable Content Body */}
          <div className="min-h-0 flex-1 space-y-2.5 overflow-y-auto px-3.5 py-2.5">
            {request.message && (
              <div className="whitespace-pre-wrap text-xs leading-relaxed text-[var(--fg-secondary)]">
                {request.message}
              </div>
            )}
            {request.autoReview?.reason && (
              <div className="rounded-lg bg-[var(--warning-soft)] px-2.5 py-1 text-[11px] text-[var(--warning)]">
                审查升级原因：{request.autoReview.reason}
              </div>
            )}

            {request.method === "select" && (
              <div className="space-y-1.5">
                <div className="flex flex-wrap gap-1.5">
                  {request.options.map((opt) => (
                    <button
                      key={opt}
                      type="button"
                      disabled={busy}
                      onClick={() => void submit({ value: opt })}
                      className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:bg-[var(--accent-soft)]"
                    >
                      {opt}
                    </button>
                  ))}
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => setOtherMode((v) => !v)}
                    className={`rounded-xl border px-3 py-1.5 text-xs font-medium transition ${
                      otherMode
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    其他（自定义输入）
                  </button>
                </div>
                {otherMode && (
                  <input
                    type="text"
                    value={otherText}
                    onChange={(e) => setOtherText(e.target.value)}
                    placeholder="输入你的回答…"
                    className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                  />
                )}
              </div>
            )}

            {isStructuredForm && (
              <div className="space-y-3">
                {(request.fields ?? []).map((field, idx) => {
                  const key = field.id.trim() || `field_${idx}`;
                  const curVal = formAnswers[key];
                  return (
                    <div key={key} className="space-y-1.5">
                      <div className="text-xs font-medium text-[var(--fg-primary)]">
                        {field.label}
                        {field.kind === "multi" && <span className="ml-1 text-[11px] text-[var(--fg-muted)]">（可多选）</span>}
                      </div>
                      {field.description && (
                        <div className="text-[11px] text-[var(--fg-muted)]">{field.description}</div>
                      )}
                      {field.kind === "single" && (
                        <div className="space-y-1.5">
                          <div className="flex flex-wrap gap-1.5">
                            {(field.options ?? []).map((opt) => (
                              <button
                                key={opt.value}
                                type="button"
                                onClick={() => {
                                  setFieldOtherOpen((prev) => ({ ...prev, [key]: false }));
                                  setFormAnswers((prev) => ({ ...prev, [key]: opt.value }));
                                }}
                                className={`rounded-xl border px-3 py-1.5 text-xs transition ${
                                  !fieldOtherOpen[key] && curVal === opt.value
                                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]"
                                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                                }`}
                              >
                                {opt.label}
                              </button>
                            ))}
                            {field.allowOther && (
                              <button
                                type="button"
                                onClick={() => {
                                  const next = !fieldOtherOpen[key];
                                  setFieldOtherOpen((prev) => ({ ...prev, [key]: next }));
                                  if (next) {
                                    setFormAnswers((prev) => ({ ...prev, [key]: fieldOtherText[key] ?? "" }));
                                  }
                                }}
                                className={`rounded-xl border px-3 py-1.5 text-xs transition ${
                                  fieldOtherOpen[key]
                                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]"
                                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                                }`}
                              >
                                其他（自定义）
                              </button>
                            )}
                          </div>
                          {field.allowOther && fieldOtherOpen[key] && (
                            <input
                              type="text"
                              value={fieldOtherText[key] ?? ""}
                              onChange={(e) => {
                                const v = e.target.value;
                                setFieldOtherText((prev) => ({ ...prev, [key]: v }));
                                setFormAnswers((prev) => ({ ...prev, [key]: v }));
                              }}
                              placeholder="输入自定义回答…"
                              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                            />
                          )}
                        </div>
                      )}
                      {field.kind === "multi" && (
                        <div className="space-y-1.5">
                          <div className="flex flex-wrap gap-1.5">
                            {(field.options ?? []).map((opt) => {
                              const arr = Array.isArray(curVal) ? curVal : [];
                              const active = arr.includes(opt.value);
                              return (
                                <button
                                  key={opt.value}
                                  type="button"
                                  onClick={() =>
                                    setFormAnswers((prev) => ({
                                      ...prev,
                                      [key]: active ? arr.filter((x) => x !== opt.value) : [...arr, opt.value],
                                    }))
                                  }
                                  className={`rounded-xl border px-3 py-1.5 text-xs transition ${
                                    active
                                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]"
                                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                                  }`}
                                >
                                  {opt.label}
                                </button>
                              );
                            })}
                            {field.allowOther && (
                              <button
                                type="button"
                                onClick={() => setFieldOtherOpen((prev) => ({ ...prev, [key]: !prev[key] }))}
                                className={`rounded-xl border px-3 py-1.5 text-xs transition ${
                                  fieldOtherOpen[key]
                                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]"
                                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                                }`}
                              >
                                其他（自定义）
                              </button>
                            )}
                          </div>
                          {field.allowOther && fieldOtherOpen[key] && (
                            <input
                              type="text"
                              value={fieldOtherText[key] ?? ""}
                              onChange={(e) => {
                                const prevOther = (fieldOtherText[key] ?? "").trim();
                                const nextRaw = e.target.value;
                                const nextOther = nextRaw.trim();
                                setFieldOtherText((prev) => ({ ...prev, [key]: nextRaw }));
                                setFormAnswers((prev) => {
                                  const arr = Array.isArray(prev[key]) ? (prev[key] as string[]) : [];
                                  const withoutOld = prevOther ? arr.filter((x) => x !== prevOther) : arr;
                                  return {
                                    ...prev,
                                    [key]: nextOther ? [...withoutOld, nextOther] : withoutOld,
                                  };
                                });
                              }}
                              placeholder="输入补充选项…"
                              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                            />
                          )}
                        </div>
                      )}
                      {field.kind === "boolean" && (
                        <div className="flex gap-1.5">
                          {[
                            { v: true, l: "是" },
                            { v: false, l: "否" },
                          ].map((opt) => (
                            <button
                              key={opt.l}
                              type="button"
                              onClick={() => setFormAnswers((prev) => ({ ...prev, [key]: opt.v }))}
                              className={`rounded-xl border px-3.5 py-1.5 text-xs transition ${
                                curVal === opt.v
                                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)] font-medium text-[var(--accent)]"
                                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                              }`}
                            >
                              {opt.l}
                            </button>
                          ))}
                        </div>
                      )}
                      {field.kind === "text" && (
                        <input
                          type="text"
                          value={typeof curVal === "string" ? curVal : ""}
                          onChange={(e) => setFormAnswers((prev) => ({ ...prev, [key]: e.target.value }))}
                          placeholder="请输入回答…"
                          className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                        />
                      )}
                    </div>
                  );
                })}
              </div>
            )}

            {(request.method === "input" || request.method === "editor" || (request.method === "form" && !isStructuredForm)) && (
              <textarea
                value={textValue}
                onChange={(e) => setTextValue(e.target.value)}
                rows={request.method === "editor" ? 3 : 2}
                placeholder={request.placeholder || "输入回复内容…"}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
              />
            )}
          </div>

          {/* Pinned Bottom Action Footer (never scrolled away or obscured) */}
          {(isConfirm ||
            (request.method === "select" && otherMode) ||
            isStructuredForm ||
            request.method === "input" ||
            request.method === "editor" ||
            request.method === "form") && (
            <div className="flex shrink-0 items-center justify-end gap-2 border-t border-[var(--border-subtle)] px-3.5 py-2">
              {isConfirm && (
                <>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void submit({ confirmed: false })}
                    className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  >
                    拒绝
                  </button>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void submit({ confirmed: true })}
                    className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
                  >
                    <Check className="h-3.5 w-3.5" />
                    批准继续
                  </button>
                </>
              )}
              {request.method === "select" && otherMode && (
                <button
                  type="button"
                  disabled={busy || !otherText.trim()}
                  onClick={() => void submit({ value: otherText.trim() })}
                  className="rounded-xl bg-[var(--accent)] px-4 py-1.5 text-xs font-medium text-white disabled:opacity-50"
                >
                  提交
                </button>
              )}
              {isStructuredForm && (
                <button
                  type="button"
                  disabled={busy || !canSubmitForm}
                  onClick={() => void submit({ value: JSON.stringify(formAnswers) })}
                  className="rounded-xl bg-[var(--accent)] px-4 py-1.5 text-xs font-medium text-white disabled:opacity-50"
                >
                  提交
                </button>
              )}
              {(request.method === "input" || request.method === "editor" || (request.method === "form" && !isStructuredForm)) && (
                <button
                  type="button"
                  disabled={busy || !textValue.trim()}
                  onClick={() => void submit({ value: textValue })}
                  className="rounded-xl bg-[var(--accent)] px-4 py-1.5 text-xs font-medium text-white disabled:opacity-50"
                >
                  提交
                </button>
              )}
            </div>
          )}
        </>
      )}
    </div>
  );
}

function ModelChannelPopover({
  anchorRef,
  placement = "top",
  thread,
  channels,
  models,
  thinkingLevels,
  onSelectModel,
  onSelectThinking,
  onSelectChannel,
  onClose,
}: {
  anchorRef?: RefObject<HTMLElement | null>;
  placement?: "top" | "bottom";
  thread: ThreadSummary;
  channels: ChannelRecord[];
  models: ModelDescriptor[];
  thinkingLevels: ThinkingLevel[];
  onSelectModel: (provider: string, modelId: string) => Promise<void>;
  onSelectThinking: (level: ThinkingLevel) => Promise<void>;
  onSelectChannel: (channelId: string) => Promise<void>;
  onClose: () => void;
}) {
  const [pos, setPos] = useState<ComputedPopoverStyle | null>(null);

  useEffect(() => {
    const updatePosition = () => {
      const el = anchorRef?.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      setPos(
        computeFixedPopoverLayout(
          {
            top: rect.top,
            left: rect.left,
            right: rect.right,
            bottom: rect.bottom,
            width: rect.width,
            height: rect.height,
          },
          { width: window.innerWidth, height: window.innerHeight },
          { placement, preferredWidth: 320, margin: 12, gap: 8 },
        ),
      );
    };
    updatePosition();
    const onKeyDown = (e: globalThis.KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("resize", updatePosition);
    window.addEventListener("scroll", updatePosition, true);
    window.addEventListener("keydown", onKeyDown);
    return () => {
      window.removeEventListener("resize", updatePosition);
      window.removeEventListener("scroll", updatePosition, true);
      window.removeEventListener("keydown", onKeyDown);
    };
  }, [anchorRef, placement, onClose]);

  const content = (
    <>
      <div className="fixed inset-0 z-40" onClick={onClose} />
      <div
        role="dialog"
        aria-label="切换模型、思考深度与渠道"
        style={
          pos
            ? {
                left: `${pos.left}px`,
                width: `${pos.width}px`,
                maxHeight: `${pos.maxHeight}px`,
                ...(pos.bottom !== undefined ? { bottom: `${pos.bottom}px` } : {}),
                ...(pos.top !== undefined ? { top: `${pos.top}px` } : {}),
              }
            : {
                left: "12px",
                bottom: "76px",
                width: "min(320px, calc(100vw - 24px))",
                maxHeight: "70vh",
              }
        }
        className="luminous-glass animate-bloom fixed z-50 flex flex-col overflow-y-auto rounded-2xl p-3 text-xs shadow-2xl"
      >
        <div className="mb-2 flex items-center justify-between text-[11px] font-semibold text-[var(--fg-muted)]">
          <span>渠道与引擎</span>
          <span className="uppercase text-[var(--accent)]">{thread.engine}</span>
        </div>
        <div className="mb-3 flex flex-wrap gap-1">
          {channels
            .filter((c) => c.enabled)
            .map((ch) => (
              <button
                key={ch.id}
                type="button"
                onClick={() => void onSelectChannel(ch.id)}
                className={`rounded-lg border px-2 py-1 text-[11px] transition ${
                  thread.channelId === ch.id
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                }`}
              >
                {ch.name}
              </button>
            ))}
        </div>

        <div className="mb-1.5 text-[11px] font-semibold text-[var(--fg-muted)]">思考深度</div>
        <div className="mb-3 flex flex-wrap gap-1">
          {thinkingLevels.map((lvl) => (
            <button
              key={lvl}
              type="button"
              onClick={() => void onSelectThinking(lvl)}
              className={`rounded-lg border px-2 py-1 text-[11px] uppercase transition ${
                thread.thinkingLevel === lvl
                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
              }`}
            >
              {lvl}
            </button>
          ))}
        </div>

        <div className="mb-1.5 text-[11px] font-semibold text-[var(--fg-muted)]">模型列表 ({models.length})</div>
        <div className="max-h-56 space-y-0.5 overflow-y-auto">
          {models.map((m) => {
            const active = m.id === thread.modelId;
            return (
              <button
                key={`${m.provider}:${m.id}`}
                type="button"
                onClick={() => void onSelectModel(m.provider, m.id)}
                className={`flex w-full items-center justify-between rounded-lg px-2.5 py-1.5 text-left transition ${
                  active
                    ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                    : "text-[var(--fg-primary)] hover:bg-[var(--bg-card-alt)]"
                }`}
              >
                <span className="truncate">{m.name || m.id}</span>
                <span className="ml-2 shrink-0 font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                  {m.provider}
                </span>
              </button>
            );
          })}
        </div>
      </div>
    </>
  );

  if (typeof document === "undefined") return content;
  return createPortal(content, document.body);
}
