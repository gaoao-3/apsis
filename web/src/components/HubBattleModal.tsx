import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  ArrowLeft,
  Ban,
  Brain,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Clock,
  Columns2,
  FileCode2,
  Layers,
  Loader2,
  Play,
  Plus,
  RefreshCw,
  Rows3,
  Search,
  Swords,
  Trophy,
  WrapText,
  Wrench,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { stripWorkspacePathPrefix } from "../lib/lineDiff";
import type {
  HubBattleArmState,
  HubBattleDiffFile,
  HubBattleEndResult,
  HubBattleState,
  HubBattleWorktreeDiffResult,
  ModelDescriptor,
} from "../types/api";
import { DiffCodeViewport } from "./DiffCodeViewport";
import { MarkdownRenderer } from "./MarkdownRenderer";

type MergeStrategy = "safe_merge" | "overwrite" | "merge_with_conflicts" | "discard";
type CloneStrategy = "overlay" | "clone";

interface HubBattleModalProps {
  api: ApsisApiClient;
  threadId: string;
  threadTitle: string;
  models: ModelDescriptor[];
  modelsLoading?: boolean;
  currentModelId?: string | null;
  initialPrompt?: string;
  onBattleEnded: (result: HubBattleEndResult) => Promise<void> | void;
  onShowToast?: (msg: string) => void;
  onClose: () => void;
}

const MERGE_STRATEGY_OPTIONS: Array<{ value: MergeStrategy; label: string; hint: string }> = [
  { value: "safe_merge", label: "安全合并（推荐）", hint: "冲突时保留保护，安全合入主工作区" },
  { value: "overwrite", label: "覆盖主工作区", hint: "直接以胜出分支改动覆盖冲突文件" },
  { value: "merge_with_conflicts", label: "带冲突标记合并", hint: "写入标准 Git 冲突标记供手动解决" },
  { value: "discard", label: "仅留对话不合并代码", hint: "采纳对话轨迹，不改写本地工作区文件" },
];

function formatDurationMs(ms: number): string {
  if (!Number.isFinite(ms) || ms <= 0) return "0s";
  if (ms < 1000) return `${Math.round(ms)}ms`;
  const sec = ms / 1000;
  if (sec < 60) return `${sec.toFixed(1)}s`;
  const m = Math.floor(sec / 60);
  const s = Math.round(sec % 60);
  return `${m}m ${s}s`;
}

function splitPath(rawPath: string): { fileName: string; parentDir: string } {
  const clean = rawPath.replace(/\\/g, "/");
  const idx = clean.lastIndexOf("/");
  if (idx < 0) return { fileName: clean, parentDir: "" };
  return {
    fileName: clean.slice(idx + 1) || clean,
    parentDir: idx > 0 ? clean.slice(0, idx) : "",
  };
}

function formatArmRelPath(rawPath: string, armDiff: HubBattleWorktreeDiffResult | null): string {
  if (!armDiff) return stripWorkspacePathPrefix(rawPath, null);
  const strippedArm = stripWorkspacePathPrefix(rawPath, armDiff.armWorkspaceUri);
  if (strippedArm !== rawPath.replace(/^file:\/\//i, "").replace(/\\/g, "/")) return strippedArm;
  return stripWorkspacePathPrefix(rawPath, armDiff.parentWorkspaceUri);
}

function statusMeta(arm: HubBattleArmState): { label: string; cls: string } {
  if (arm.eliminated || arm.status === "eliminated") {
    return { label: "已淘汰", cls: "bg-[var(--bg-card-alt)] text-[var(--fg-muted)] line-through" };
  }
  switch (arm.status) {
    case "running":
      return { label: "生成中", cls: "bg-[var(--accent-soft)] text-[var(--accent)]" };
    case "pending":
      return { label: "排队中", cls: "bg-[var(--warning-soft)] text-[var(--warning)]" };
    case "error":
      return { label: "执行失败", cls: "bg-[var(--danger-soft)] text-[var(--danger)]" };
    default:
      return { label: "已完成", cls: "bg-[var(--success-soft)] text-[var(--success)]" };
  }
}

function pickDefaultModels(
  catalog: readonly ModelDescriptor[],
  currentModelId?: string | null,
): string[] {
  const initial: string[] = [];
  if (currentModelId && catalog.some((m) => m.id === currentModelId)) {
    initial.push(currentModelId);
  }
  for (const m of catalog) {
    if (initial.length >= 2) break;
    if (!initial.includes(m.id)) initial.push(m.id);
  }
  return initial;
}

export function HubBattleModal({
  api,
  threadId,
  threadTitle,
  models,
  modelsLoading = false,
  currentModelId,
  initialPrompt = "",
  onBattleEnded,
  onShowToast,
  onClose,
}: HubBattleModalProps) {
  const [battle, setBattle] = useState<HubBattleState | null>(null);
  const [initialLoading, setInitialLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  // Launcher states
  const [prompt, setPrompt] = useState(initialPrompt);
  const [cloneStrategy, setCloneStrategy] = useState<CloneStrategy>("overlay");
  const [modelSearch, setModelSearch] = useState("");
  const [customModelInput, setCustomModelInput] = useState("");
  const [starting, setStarting] = useState(false);

  const uniqueCatalogModels = useMemo(() => {
    const seen = new Set<string>();
    const out: ModelDescriptor[] = [];
    for (const m of models) {
      const id = m.id.trim();
      if (!id || seen.has(id)) continue;
      seen.add(id);
      out.push(m);
    }
    return out;
  }, [models]);

  const userEditedModelsRef = useRef(false);
  const [selectedModels, setSelectedModels] = useState<string[]>(() =>
    pickDefaultModels(uniqueCatalogModels, currentModelId),
  );

  // When async Antigravity models arrive, auto-populate default 2 models unless user already edited selection
  useEffect(() => {
    if (userEditedModelsRef.current) return;
    if (uniqueCatalogModels.length === 0) return;
    setSelectedModels((prev) => {
      const stillValid = prev.filter((id) => uniqueCatalogModels.some((m) => m.id === id));
      if (stillValid.length >= 2) return stillValid;
      return pickDefaultModels(uniqueCatalogModels, currentModelId);
    });
  }, [uniqueCatalogModels, currentModelId]);

  const filteredCatalogModels = useMemo(() => {
    const q = modelSearch.trim().toLowerCase();
    if (!q) return uniqueCatalogModels;
    return uniqueCatalogModels.filter(
      (m) =>
        m.id.toLowerCase().includes(q) ||
        (m.name || "").toLowerCase().includes(q) ||
        (m.provider || "").toLowerCase().includes(q),
    );
  }, [uniqueCatalogModels, modelSearch]);

  // Arena states
  const [mergeStrategy, setMergeStrategy] = useState<MergeStrategy>("safe_merge");
  const [mobileFocusArmId, setMobileFocusArmId] = useState<string | "all">("all");
  const [confirmEliminateId, setConfirmEliminateId] = useState<string | null>(null);
  const [confirmAdoptId, setConfirmAdoptId] = useState<string | null>(null);
  const [confirmAbort, setConfirmAbort] = useState(false);
  const [actionBusy, setActionBusy] = useState(false);
  const [refreshing, setRefreshing] = useState(false);

  // Per-Arm Diff overlay states
  const [diffArm, setDiffArm] = useState<HubBattleArmState | null>(null);
  const [armDiff, setArmDiff] = useState<HubBattleWorktreeDiffResult | null>(null);
  const [armDiffLoading, setArmDiffLoading] = useState(false);
  const [armDiffError, setArmDiffError] = useState<string | null>(null);
  const [selectedDiffFilePath, setSelectedDiffFilePath] = useState<string | null>(null);
  const [diffMode, setDiffMode] = useState<"unified" | "split">(() =>
    typeof window !== "undefined" && window.innerWidth >= 1024 ? "split" : "unified",
  );
  const [wrapDiffLines, setWrapDiffLines] = useState(false);
  const [mobileDiffListOpen, setMobileDiffListOpen] = useState(false);

  const pollSeqRef = useRef(0);
  const diffSeqRef = useRef(0);

  const fetchBattleState = useCallback(
    async (silent = false) => {
      const seq = ++pollSeqRef.current;
      if (!silent) setRefreshing(true);
      try {
        const res = await api.getHubBattleState(threadId);
        if (seq !== pollSeqRef.current) return;
        setBattle(res);
        setLoadError(null);
      } catch (err) {
        if (seq !== pollSeqRef.current) return;
        if (!silent) {
          setLoadError(err instanceof Error ? err.message : "读取 Battle 状态失败");
        }
      } finally {
        if (seq === pollSeqRef.current) {
          setInitialLoading(false);
          setRefreshing(false);
        }
      }
    },
    [api, threadId],
  );

  useEffect(() => {
    void fetchBattleState(false);
  }, [fetchBattleState]);

  const hasActiveRunningArms = useMemo(() => {
    if (!battle?.active) return false;
    return battle.arms.some(
      (arm) => !arm.eliminated && (arm.status === "pending" || arm.status === "running"),
    );
  }, [battle]);

  useEffect(() => {
    if (!battle?.active || !hasActiveRunningArms) return;
    const timer = window.setInterval(() => {
      void fetchBattleState(true);
    }, 2000);
    return () => window.clearInterval(timer);
  }, [battle?.active, hasActiveRunningArms, fetchBattleState]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || actionBusy || starting) return;
      if (diffArm) {
        setDiffArm(null);
        setArmDiff(null);
        setArmDiffError(null);
      } else if (confirmAbort || confirmAdoptId || confirmEliminateId) {
        setConfirmAbort(false);
        setConfirmAdoptId(null);
        setConfirmEliminateId(null);
      } else {
        onClose();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [actionBusy, starting, diffArm, confirmAbort, confirmAdoptId, confirmEliminateId, onClose]);

  const openArmDiff = useCallback(
    async (arm: HubBattleArmState) => {
      const seq = ++diffSeqRef.current;
      setDiffArm(arm);
      setArmDiff(null);
      setArmDiffError(null);
      setSelectedDiffFilePath(null);
      setMobileDiffListOpen(false);
      setArmDiffLoading(true);
      try {
        const res = await api.getHubBattleArmDiff(threadId, arm.conversationId);
        if (seq !== diffSeqRef.current) return;
        setArmDiff(res);
        setSelectedDiffFilePath(res.files[0]?.path ?? null);
      } catch (err) {
        if (seq !== diffSeqRef.current) return;
        setArmDiffError(err instanceof Error ? err.message : "加载 Worktree Diff 失败");
      } finally {
        if (seq === diffSeqRef.current) setArmDiffLoading(false);
      }
    },
    [api, threadId],
  );

  function toggleModel(modelId: string) {
    userEditedModelsRef.current = true;
    setSelectedModels((prev) => {
      if (prev.includes(modelId)) {
        return prev.filter((id) => id !== modelId);
      }
      if (prev.length >= 4) {
        onShowToast?.("最多支持同时对比 4 路模型");
        return prev;
      }
      return [...prev, modelId];
    });
  }

  function handleAddCustomModel() {
    const trimmed = customModelInput.trim();
    if (!trimmed) return;
    if (selectedModels.length >= 4) {
      onShowToast?.("最多支持同时对比 4 路模型");
      return;
    }
    userEditedModelsRef.current = true;
    setSelectedModels((prev) => [...prev, trimmed]);
    setCustomModelInput("");
  }

  async function handleStartBattle() {
    const cleanPrompt = prompt.trim();
    if (!cleanPrompt || selectedModels.length < 2 || starting) return;
    setStarting(true);
    setLoadError(null);
    try {
      const state = await api.startHubBattle(threadId, {
        prompt: cleanPrompt,
        models: selectedModels,
        cloneStrategy,
      });
      setBattle(state);
      setMobileFocusArmId("all");
      onShowToast?.(`已启动 ${state.arms.length} 路隔离 Worktree 并行对比`);
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : "启动多模型对比失败");
    } finally {
      setStarting(false);
    }
  }

  async function handleEliminateArm(arm: HubBattleArmState) {
    if (actionBusy) return;
    setActionBusy(true);
    try {
      const next = await api.eliminateHubBattleArm(threadId, arm.conversationId);
      setBattle(next);
      setConfirmEliminateId(null);
      onShowToast?.(`已淘汰 #${arm.index + 1} ${arm.modelLabel || arm.model}`);
    } catch (err) {
      onShowToast?.(err instanceof Error ? err.message : "淘汰该路方案失败");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleAdoptWinner(arm: HubBattleArmState) {
    if (actionBusy) return;
    setActionBusy(true);
    try {
      const res = await api.endHubBattle(threadId, {
        winnerConversationId: arm.conversationId,
        endType: "winner",
        mergeStrategy,
        forceStopRunning: true,
      });
      setConfirmAdoptId(null);
      setDiffArm(null);
      await onBattleEnded(res);
      onShowToast?.(`已采纳胜出模型：${res.winningModelLabel || arm.modelLabel || arm.model}`);
      onClose();
    } catch (err) {
      onShowToast?.(err instanceof Error ? err.message : "采纳胜出方案失败");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleAbortBattle() {
    if (actionBusy) return;
    setActionBusy(true);
    try {
      const res = await api.endHubBattle(threadId, {
        winnerConversationId: null,
        endType: "kill",
        mergeStrategy: "discard",
        forceStopRunning: true,
      });
      setConfirmAbort(false);
      setDiffArm(null);
      await onBattleEnded(res);
      onShowToast?.("已结束本次多模型对比并清理隔离 Worktree");
      onClose();
    } catch (err) {
      onShowToast?.(err instanceof Error ? err.message : "结束多模型对比失败");
    } finally {
      setActionBusy(false);
    }
  }

  const activeDiffFile: HubBattleDiffFile | null = useMemo(() => {
    if (!armDiff || armDiff.files.length === 0) return null;
    return armDiff.files.find((f) => f.path === selectedDiffFilePath) ?? armDiff.files[0];
  }, [armDiff, selectedDiffFilePath]);

  const liveArms = battle?.arms ?? [];
  const runningCount = liveArms.filter(
    (a) => !a.eliminated && (a.status === "running" || a.status === "pending"),
  ).length;
  const doneCount = liveArms.filter((a) => !a.eliminated && a.status === "idle").length;
  const eliminatedCount = liveArms.filter((a) => a.eliminated || a.status === "eliminated").length;

  const gridColsCls =
    liveArms.length >= 3
      ? "grid-cols-1 lg:grid-cols-2 2xl:grid-cols-3"
      : "grid-cols-1 lg:grid-cols-2";

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Antigravity Hub 多模型隔离对比 (Battle Mode)"
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-xs sm:items-center sm:p-4"
      onClick={() => !actionBusy && !starting && onClose()}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="luminous-glass animate-bloom safe-bottom relative flex h-[92dvh] w-full max-w-7xl flex-col overflow-hidden rounded-t-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] shadow-2xl sm:h-[89dvh] sm:rounded-3xl"
      >
        {/* Top Header: strictly flex-nowrap so close button stays pinned top-right on 390px mobile */}
        <header className="flex shrink-0 flex-nowrap items-start justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3">
          <div className="min-w-0 flex-1">
            <div className="flex items-center gap-2">
              <Swords className="h-4 w-4 shrink-0 text-[var(--accent)]" />
              <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                多模型隔离对比 (Battle Mode)
              </h2>
              {battle?.active && (
                <span className="inline-flex shrink-0 items-center gap-1 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10.5px] font-medium text-[var(--accent)]">
                  {runningCount > 0 ? (
                    <>
                      <Loader2 className="h-2.5 w-2.5 animate-spin" />
                      {runningCount}/{liveArms.length}
                    </>
                  ) : (
                    <>
                      <CheckCircle2 className="h-2.5 w-2.5 text-[var(--success)]" />
                      已就绪
                    </>
                  )}
                </span>
              )}
            </div>
            <div className="mt-0.5 truncate text-[11px] text-[var(--fg-muted)]">
              {threadTitle || "当前 Hub 会话"} · 独立隔离 Worktree 并行对比代码后再合并
            </div>
          </div>

          <div className="flex shrink-0 items-center gap-1">
            {battle?.active && (
              <button
                type="button"
                disabled={refreshing}
                onClick={() => void fetchBattleState(false)}
                title="刷新各路状态"
                className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)] disabled:opacity-45"
              >
                <RefreshCw className={`h-3.5 w-3.5 ${refreshing ? "animate-spin" : ""}`} />
              </button>
            )}
            <button
              type="button"
              disabled={actionBusy || starting}
              onClick={onClose}
              title="关闭 (Esc)"
              className="rounded-xl p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)] disabled:opacity-40"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </header>

        {loadError && (
          <div className="flex shrink-0 items-center gap-2 border-b border-[var(--border-subtle)] bg-[var(--danger-soft)] px-4 py-2 text-xs text-[var(--danger)]">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
            <span className="min-w-0 flex-1 break-words">{loadError}</span>
          </div>
        )}

        {/* Body */}
        {initialLoading ? (
          <div className="flex flex-1 items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
            <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
            正在检查当前会话的 Battle 状态…
          </div>
        ) : !battle?.active ? (
          /* Launcher View with bounded model scroll + Sticky CTA Footer */
          <div className="flex min-h-0 flex-1 flex-col overflow-hidden">
            <div className="min-h-0 flex-1 overflow-y-auto px-4 py-4 sm:px-6 sm:py-5">
              <div className="mx-auto max-w-3xl space-y-4">
                {battle && battle.arms.length > 0 && battle.winningConversationId && (
                  <div className="flex items-center gap-2 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2 text-xs text-[var(--fg-secondary)]">
                    <Trophy className="h-4 w-4 shrink-0 text-[var(--warning)]" />
                    <span className="truncate">
                      上次对比已结束，胜出模型：
                      <strong className="ml-1 text-[var(--fg-primary)]">
                        {battle.arms.find((a) => a.conversationId === battle.winningConversationId)?.modelLabel ||
                          battle.winningConversationId.slice(0, 8)}
                      </strong>
                    </span>
                  </div>
                )}

                {/* Prompt Input */}
                <div className="space-y-1.5">
                  <div className="flex items-center justify-between gap-2">
                    <label htmlFor="battle-prompt-input" className="text-xs font-semibold text-[var(--fg-primary)]">
                      对比任务指令 (Prompt)
                    </label>
                    <span className="hidden text-[11px] text-[var(--fg-muted)] sm:inline">
                      ⌘/Ctrl + Enter 快速发起
                    </span>
                  </div>
                  <textarea
                    id="battle-prompt-input"
                    rows={3}
                    value={prompt}
                    onChange={(e) => setPrompt(e.target.value)}
                    onKeyDown={(e) => {
                      if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
                        e.preventDefault();
                        void handleStartBattle();
                      }
                    }}
                    placeholder="输入要让多路模型同时完成的编码或重构任务，例如：将鉴权中间件改为支持 refresh token 轮换并补齐单测…"
                    className="w-full resize-y rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-2.5 text-sm text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none transition focus:border-[var(--accent-border)]"
                  />
                </div>

                {/* Model Picker (2-4 models) with Search & Bounded Scroll */}
                <div className="space-y-2">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <div className="flex items-center gap-2 text-xs font-semibold text-[var(--fg-primary)]">
                        <span>选择参赛模型（2~4 路）</span>
                        <span className="rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10px] font-medium text-[var(--accent)]">
                          Antigravity Hub
                        </span>
                      </div>
                      <div className="text-[11px] text-[var(--fg-muted)]">
                        已选 {selectedModels.length} 路 · 至少选择 2 路模型即可并行开赛
                      </div>
                    </div>
                    {selectedModels.length > 0 && (
                      <button
                        type="button"
                        onClick={() => {
                          userEditedModelsRef.current = true;
                          setSelectedModels([]);
                        }}
                        className="text-[11px] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                      >
                        清空已选
                      </button>
                    )}
                  </div>

                  {/* Selected slots preview */}
                  {selectedModels.length > 0 && (
                    <div className="flex flex-wrap gap-1.5">
                      {selectedModels.map((id, idx) => {
                        const label = uniqueCatalogModels.find((m) => m.id === id)?.name || id;
                        return (
                          <span
                            key={`${id}-${idx}`}
                            className="inline-flex items-center gap-1.5 rounded-full border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2.5 py-1 text-xs font-medium text-[var(--accent)]"
                          >
                            <span className="font-mono-tabular text-[10.5px] opacity-80">#{idx + 1}</span>
                            <span className="max-w-[180px] truncate">{label}</span>
                            <button
                              type="button"
                              onClick={() => {
                                userEditedModelsRef.current = true;
                                setSelectedModels((prev) => prev.filter((_, i) => i !== idx));
                              }}
                              className="rounded-full p-0.5 hover:bg-black/10"
                              aria-label={`移除 ${label}`}
                            >
                              <X className="h-3 w-3" />
                            </button>
                          </span>
                        );
                      })}
                    </div>
                  )}

                  {/* Search filter when catalog has > 4 models */}
                  {uniqueCatalogModels.length > 4 && (
                    <div className="relative">
                      <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
                      <input
                        type="search"
                        value={modelSearch}
                        onChange={(e) => setModelSearch(e.target.value)}
                        placeholder={`搜索 ${uniqueCatalogModels.length} 个可用模型…`}
                        className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pl-8 pr-3 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
                      />
                    </div>
                  )}

                  {modelsLoading && uniqueCatalogModels.length === 0 ? (
                    <div className="flex items-center justify-center gap-2 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-4 text-xs text-[var(--fg-muted)]">
                      <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent)]" />
                      正在获取 Antigravity Hub 可用模型列表…
                    </div>
                  ) : filteredCatalogModels.length > 0 ? (
                    <div className="max-h-[220px] overflow-y-auto pr-0.5 sm:max-h-[250px]">
                      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                        {filteredCatalogModels.map((m) => {
                          const slotIndex = selectedModels.indexOf(m.id);
                          const isSelected = slotIndex >= 0;
                          return (
                            <button
                              key={m.id}
                              type="button"
                              onClick={() => toggleModel(m.id)}
                              className={`flex items-center justify-between gap-2 rounded-2xl border px-3 py-2 text-left transition ${
                                isSelected
                                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                              }`}
                            >
                              <div className="min-w-0">
                                <div className="truncate text-xs font-semibold text-[var(--fg-primary)]">
                                  {m.name || m.id}
                                </div>
                                <div className="mt-0.5 truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                                  {m.id}
                                </div>
                              </div>
                              <span
                                className={`flex h-6 min-w-6 shrink-0 items-center justify-center rounded-full px-1.5 font-mono-tabular text-[11px] font-semibold ${
                                  isSelected
                                    ? "bg-[var(--accent)] text-white"
                                    : "border border-[var(--border-subtle)] text-[var(--fg-muted)]"
                                }`}
                              >
                                {isSelected ? `#${slotIndex + 1}` : "+"}
                              </span>
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  ) : (
                    <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-xs text-[var(--fg-muted)]">
                      {modelSearch.trim()
                        ? `未找到匹配「${modelSearch.trim()}」的模型`
                        : "暂未获取到 Hub 模型列表，可在下方手动添加 2~4 个模型 ID。"}
                    </div>
                  )}

                  {/* Custom / Duplicate Model ID Adder */}
                  <div className="flex items-center gap-2">
                    <input
                      type="text"
                      value={customModelInput}
                      onChange={(e) => setCustomModelInput(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === "Enter") {
                          e.preventDefault();
                          handleAddCustomModel();
                        }
                      }}
                      placeholder="添加自定义模型 ID（或重复添加同一模型做 Best-of-N）…"
                      className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none focus:border-[var(--accent-border)]"
                    />
                    <button
                      type="button"
                      disabled={!customModelInput.trim() || selectedModels.length >= 4}
                      onClick={handleAddCustomModel}
                      className="inline-flex shrink-0 items-center gap-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)] disabled:opacity-45"
                    >
                      <Plus className="h-3.5 w-3.5" />
                      添加
                    </button>
                  </div>
                </div>

                {/* Worktree Isolation Strategy */}
                <div className="space-y-1.5">
                  <div className="text-xs font-semibold text-[var(--fg-primary)]">
                    工作区隔离策略
                  </div>
                  <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                    <button
                      type="button"
                      onClick={() => setCloneStrategy("overlay")}
                      className={`rounded-2xl border p-2.5 text-left transition ${
                        cloneStrategy === "overlay"
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                      }`}
                    >
                      <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--fg-primary)]">
                        <Layers className="h-3.5 w-3.5 text-[var(--accent)]" />
                        <span>Overlay 写时复制（推荐）</span>
                      </div>
                      <p className="mt-0.5 text-[11px] leading-relaxed text-[var(--fg-muted)]">
                        秒级派生轻量隔离工作区，磁盘占用低
                      </p>
                    </button>
                    <button
                      type="button"
                      onClick={() => setCloneStrategy("clone")}
                      className={`rounded-2xl border p-2.5 text-left transition ${
                        cloneStrategy === "clone"
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                      }`}
                    >
                      <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--fg-primary)]">
                        <Layers className="h-3.5 w-3.5 text-[var(--fg-secondary)]" />
                        <span>Clone 完整独立克隆</span>
                      </div>
                      <p className="mt-0.5 text-[11px] leading-relaxed text-[var(--fg-muted)]">
                        每路创建完整目录副本，彻底隔离构建产物
                      </p>
                    </button>
                  </div>
                </div>
              </div>
            </div>

            {/* Sticky Bottom CTA Footer — ALWAYS visible without scrolling */}
            <footer className="flex shrink-0 flex-wrap items-center justify-between gap-2 border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]/95 px-4 py-3 backdrop-blur-xs sm:px-6">
              <div className="text-[11px] text-[var(--fg-muted)]">
                已选 <strong className="text-[var(--fg-primary)]">{selectedModels.length}</strong>/4 路 ·{" "}
                {cloneStrategy === "overlay" ? "Overlay 隔离" : "Clone 克隆"}
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={onClose}
                  className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2 text-xs font-medium text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
                >
                  取消
                </button>
                <button
                  type="button"
                  disabled={starting || selectedModels.length < 2 || !prompt.trim()}
                  onClick={() => void handleStartBattle()}
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-semibold text-white transition hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-45"
                >
                  {starting ? (
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                  ) : (
                    <Play className="h-3.5 w-3.5" />
                  )}
                  {starting ? "创建隔离 Worktree…" : `启动 ${selectedModels.length} 路并行对比`}
                </button>
              </div>
            </footer>
          </div>
        ) : (
          /* Active Battle Arena View */
          <div className="flex min-h-0 flex-1 flex-col overflow-hidden">
            {/* Control Strip: Prompt + Merge Strategy + Abort */}
            <div className="flex shrink-0 flex-wrap items-center justify-between gap-2.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/60 px-4 py-2.5 text-xs">
              <div className="min-w-0 flex-1">
                {battle.prompt && (
                  <div className="truncate font-medium text-[var(--fg-primary)]" title={battle.prompt}>
                    任务：{battle.prompt}
                  </div>
                )}
                <div className="mt-0.5 flex flex-wrap items-center gap-2 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                  <span>共 {liveArms.length} 路</span>
                  {runningCount > 0 && <span className="text-[var(--accent)]">运行中 {runningCount}</span>}
                  {doneCount > 0 && <span className="text-[var(--success)]">已完成 {doneCount}</span>}
                  {eliminatedCount > 0 && <span>已淘汰 {eliminatedCount}</span>}
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <label className="inline-flex items-center gap-1.5 text-[11px] text-[var(--fg-secondary)]">
                  <span className="hidden sm:inline">采纳策略</span>
                  <select
                    value={mergeStrategy}
                    disabled={actionBusy}
                    onChange={(e) => setMergeStrategy(e.target.value as MergeStrategy)}
                    title={MERGE_STRATEGY_OPTIONS.find((o) => o.value === mergeStrategy)?.hint}
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2.5 py-1 text-xs font-medium text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
                  >
                    {MERGE_STRATEGY_OPTIONS.map((opt) => (
                      <option key={opt.value} value={opt.value}>
                        {opt.label}
                      </option>
                    ))}
                  </select>
                </label>

                {confirmAbort ? (
                  <div className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--danger)]/45 bg-[var(--danger-soft)] px-2.5 py-1 text-[11px]">
                    <span className="font-medium text-[var(--danger)]">放弃全部并清理？</span>
                    <button
                      type="button"
                      disabled={actionBusy}
                      onClick={() => void handleAbortBattle()}
                      className="inline-flex items-center gap-1 rounded-lg bg-[var(--danger)] px-2 py-0.5 font-medium text-white disabled:opacity-50"
                    >
                      {actionBusy && <Loader2 className="h-3 w-3 animate-spin" />}
                      确认结束
                    </button>
                    <button
                      type="button"
                      disabled={actionBusy}
                      onClick={() => setConfirmAbort(false)}
                      className="rounded-lg px-1.5 py-0.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    >
                      取消
                    </button>
                  </div>
                ) : (
                  <button
                    type="button"
                    disabled={actionBusy}
                    onClick={() => {
                      setConfirmAdoptId(null);
                      setConfirmEliminateId(null);
                      setConfirmAbort(true);
                    }}
                    className="inline-flex items-center gap-1 rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)]/70 px-2.5 py-1 text-xs font-medium text-[var(--danger)] transition hover:bg-[var(--danger-soft)] disabled:opacity-45"
                  >
                    <X className="h-3.5 w-3.5" />
                    <span>放弃全部</span>
                  </button>
                )}
              </div>
            </div>

            {/* Mobile Arm Filter Tabs */}
            {liveArms.length > 1 && (
              <div className="flex shrink-0 items-center gap-1.5 overflow-x-auto border-b border-[var(--border-subtle)] bg-[var(--bg-shell)] px-3 py-2 text-[11px] lg:hidden">
                <button
                  type="button"
                  onClick={() => setMobileFocusArmId("all")}
                  className={`shrink-0 rounded-full px-2.5 py-1 font-medium transition ${
                    mobileFocusArmId === "all"
                      ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                      : "bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                  }`}
                >
                  全部 ({liveArms.length})
                </button>
                {liveArms.map((arm) => {
                  const active = mobileFocusArmId === arm.conversationId;
                  return (
                    <button
                      key={arm.conversationId}
                      type="button"
                      onClick={() => setMobileFocusArmId(arm.conversationId)}
                      className={`inline-flex shrink-0 items-center gap-1 rounded-full px-2.5 py-1 font-medium transition ${
                        active
                          ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                          : "bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                      }`}
                    >
                      <span className="font-mono-tabular">#{arm.index + 1}</span>
                      <span className="max-w-[120px] truncate">{arm.modelLabel || arm.model}</span>
                    </button>
                  );
                })}
              </div>
            )}

            {/* Arms Grid */}
            <div className="min-h-0 flex-1 overflow-y-auto p-3 sm:p-4">
              <div className={`grid gap-3 ${gridColsCls}`}>
                {liveArms.map((arm) => {
                  const hiddenOnMobile =
                    mobileFocusArmId !== "all" && mobileFocusArmId !== arm.conversationId;
                  return (
                    <div
                      key={arm.conversationId}
                      className={hiddenOnMobile ? "hidden lg:block" : "block"}
                    >
                      <BattleArmCard
                        arm={arm}
                        actionBusy={actionBusy}
                        confirmEliminate={confirmEliminateId === arm.conversationId}
                        confirmAdopt={confirmAdoptId === arm.conversationId}
                        mergeStrategyLabel={
                          MERGE_STRATEGY_OPTIONS.find((o) => o.value === mergeStrategy)?.label ??
                          mergeStrategy
                        }
                        onRequestEliminate={() => {
                          setConfirmAbort(false);
                          setConfirmAdoptId(null);
                          setConfirmEliminateId(arm.conversationId);
                        }}
                        onCancelConfirm={() => {
                          setConfirmEliminateId(null);
                          setConfirmAdoptId(null);
                        }}
                        onConfirmEliminate={() => void handleEliminateArm(arm)}
                        onRequestAdopt={() => {
                          setConfirmAbort(false);
                          setConfirmEliminateId(null);
                          setConfirmAdoptId(arm.conversationId);
                        }}
                        onConfirmAdopt={() => void handleAdoptWinner(arm)}
                        onOpenDiff={() => void openArmDiff(arm)}
                      />
                    </div>
                  );
                })}
              </div>
            </div>
          </div>
        )}

        {/* Per-Arm Worktree Diff Drawer Overlay */}
        {diffArm && (
          <div className="absolute inset-0 z-20 flex flex-col bg-[var(--bg-shell)]">
            <header className="flex shrink-0 flex-nowrap items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3.5 py-2.5 sm:px-4 sm:py-3">
              <div className="flex min-w-0 flex-1 items-center gap-1.5 sm:gap-2">
                <button
                  type="button"
                  onClick={() => {
                    setDiffArm(null);
                    setArmDiff(null);
                    setArmDiffError(null);
                  }}
                  className="inline-flex shrink-0 items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-xs font-medium text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
                >
                  <ArrowLeft className="h-3.5 w-3.5" />
                  <span className="hidden sm:inline">返回对比</span>
                </button>
                <span className="shrink-0 rounded-full bg-[var(--accent-soft)] px-2 py-0.5 font-mono-tabular text-[11px] font-semibold text-[var(--accent)]">
                  #{diffArm.index + 1}
                </span>
                <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                  {diffArm.modelLabel || diffArm.model}
                </span>
                {armDiff && (
                  <span className="hidden shrink-0 items-center gap-1.5 font-mono-tabular text-[11px] sm:inline-flex">
                    <span className="text-[var(--fg-muted)]">{armDiff.files.length} 文件</span>
                    <span className="text-[var(--success)]">+{armDiff.totalAdditions}</span>
                    <span className="text-[var(--danger)]">-{armDiff.totalDeletions}</span>
                  </span>
                )}
              </div>

              <div className="flex shrink-0 items-center gap-1.5">
                <div className="hidden items-center gap-1.5 sm:flex">
                  <div className="inline-flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5 text-[11px]">
                    <button
                      type="button"
                      onClick={() => setDiffMode("unified")}
                      className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium transition ${
                        diffMode === "unified"
                          ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                      }`}
                    >
                      <Rows3 className="h-3 w-3" />
                      <span>Unified</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => setDiffMode("split")}
                      className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium transition ${
                        diffMode === "split"
                          ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                      }`}
                    >
                      <Columns2 className="h-3 w-3" />
                      <span>Split</span>
                    </button>
                  </div>

                  <button
                    type="button"
                    onClick={() => setWrapDiffLines((v) => !v)}
                    title={wrapDiffLines ? "关闭自动换行" : "开启自动换行"}
                    className={`rounded-xl border p-1.5 transition ${
                      wrapDiffLines
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    <WrapText className="h-3.5 w-3.5" />
                  </button>

                  <button
                    type="button"
                    disabled={armDiffLoading}
                    onClick={() => void openArmDiff(diffArm)}
                    title="刷新该路 Worktree Diff"
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)] disabled:opacity-45"
                  >
                    <RefreshCw className={`h-3.5 w-3.5 ${armDiffLoading ? "animate-spin" : ""}`} />
                  </button>
                </div>

                {!diffArm.eliminated && (
                  <button
                    type="button"
                    disabled={actionBusy}
                    onClick={() => void handleAdoptWinner(diffArm)}
                    className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-2.5 py-1.5 text-xs font-semibold text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45 sm:px-3"
                  >
                    {actionBusy ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : (
                      <Trophy className="h-3.5 w-3.5" />
                    )}
                    <span>采纳</span>
                  </button>
                )}
              </div>
            </header>

            {armDiffLoading ? (
              <div className="flex flex-1 items-center justify-center gap-2 text-xs text-[var(--fg-muted)]">
                <Loader2 className="h-4 w-4 animate-spin text-[var(--accent)]" />
                正在对比该隔离 Worktree 与主工作区的代码变更…
              </div>
            ) : armDiffError ? (
              <div className="flex flex-1 flex-col items-center justify-center gap-2 p-6 text-center text-xs text-[var(--danger)]">
                <AlertTriangle className="h-5 w-5" />
                <div>{armDiffError}</div>
              </div>
            ) : !armDiff || armDiff.files.length === 0 ? (
              <div className="flex flex-1 items-center justify-center p-6 text-xs text-[var(--fg-muted)]">
                该路模型尚未对工作区文件产生代码改动
              </div>
            ) : (
              <div className="flex min-h-0 flex-1 flex-col overflow-hidden md:flex-row">
                {/* Mobile view controls + file dropdown */}
                <div className="shrink-0 space-y-1.5 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/60 px-3 py-2 md:hidden">
                  <div className="flex items-center justify-between gap-2 sm:hidden">
                    <div className="inline-flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] p-0.5 text-[11px]">
                      <button
                        type="button"
                        onClick={() => setDiffMode("unified")}
                        className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium ${
                          diffMode === "unified"
                            ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "text-[var(--fg-secondary)]"
                        }`}
                      >
                        <Rows3 className="h-3 w-3" />
                        Unified
                      </button>
                      <button
                        type="button"
                        onClick={() => setDiffMode("split")}
                        className={`inline-flex items-center gap-1 rounded-lg px-2 py-1 font-medium ${
                          diffMode === "split"
                            ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "text-[var(--fg-secondary)]"
                        }`}
                      >
                        <Columns2 className="h-3 w-3" />
                        Split
                      </button>
                    </div>
                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        onClick={() => setWrapDiffLines((v) => !v)}
                        className={`rounded-lg border p-1.5 ${
                          wrapDiffLines
                            ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                            : "border-[var(--border-subtle)] bg-[var(--bg-shell)] text-[var(--fg-secondary)]"
                        }`}
                      >
                        <WrapText className="h-3.5 w-3.5" />
                      </button>
                      <button
                        type="button"
                        onClick={() => void openArmDiff(diffArm)}
                        className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] p-1.5 text-[var(--fg-secondary)]"
                      >
                        <RefreshCw className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => setMobileDiffListOpen((v) => !v)}
                    className="flex w-full items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2.5 py-1.5 text-left text-xs"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="truncate font-medium text-[var(--fg-primary)]">
                        {activeDiffFile ? splitPath(formatArmRelPath(activeDiffFile.path, armDiff)).fileName : "选择文件"}
                      </div>
                      {activeDiffFile && splitPath(formatArmRelPath(activeDiffFile.path, armDiff)).parentDir && (
                        <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                          {splitPath(formatArmRelPath(activeDiffFile.path, armDiff)).parentDir}
                        </div>
                      )}
                    </div>
                    {activeDiffFile && (
                      <span className="shrink-0 font-mono-tabular text-[11px]">
                        <span className="text-[var(--success)]">+{activeDiffFile.additions}</span>{" "}
                        <span className="text-[var(--danger)]">-{activeDiffFile.deletions}</span>
                      </span>
                    )}
                    <ChevronDown
                      className={`h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)] transition ${mobileDiffListOpen ? "rotate-180" : ""}`}
                    />
                  </button>
                  {mobileDiffListOpen && (
                    <div className="mt-1 max-h-44 space-y-1 overflow-y-auto rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)] p-1.5">
                      {armDiff.files.map((f) => {
                        const rel = formatArmRelPath(f.path, armDiff);
                        const sp = splitPath(rel);
                        return (
                          <button
                            key={f.path}
                            type="button"
                            onClick={() => {
                              setSelectedDiffFilePath(f.path);
                              setMobileDiffListOpen(false);
                            }}
                            className={`flex w-full items-center gap-2 rounded-lg px-2.5 py-1.5 text-left text-xs ${
                              activeDiffFile?.path === f.path
                                ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                                : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)]"
                            }`}
                          >
                            <div className="min-w-0 flex-1">
                              <div className="truncate font-medium">{sp.fileName}</div>
                              {sp.parentDir && (
                                <div className="truncate font-mono-tabular text-[10px] opacity-75">
                                  {sp.parentDir}
                                </div>
                              )}
                            </div>
                            <span className="font-mono-tabular text-[10.5px] text-[var(--success)]">+{f.additions}</span>
                            <span className="font-mono-tabular text-[10.5px] text-[var(--danger)]">-{f.deletions}</span>
                          </button>
                        );
                      })}
                    </div>
                  )}
                </div>

                {/* Desktop file sidebar */}
                <aside className="hidden w-64 shrink-0 space-y-1 overflow-y-auto border-r border-[var(--border-subtle)] bg-[var(--bg-card)]/45 p-2 md:block lg:w-72">
                  {armDiff.files.map((f) => {
                    const rel = formatArmRelPath(f.path, armDiff);
                    const { fileName, parentDir } = splitPath(rel);
                    const active = activeDiffFile?.path === f.path;
                    const op = f.operation.toLowerCase();
                    const badge =
                      op.includes("create") || op.includes("add")
                        ? { label: "A", cls: "bg-[var(--success-soft)] text-[var(--success)]" }
                        : op.includes("del") || op.includes("rem")
                          ? { label: "D", cls: "bg-[var(--danger-soft)] text-[var(--danger)]" }
                          : { label: "M", cls: "bg-[var(--accent-soft)] text-[var(--accent)]" };
                    return (
                      <button
                        key={f.path}
                        type="button"
                        onClick={() => setSelectedDiffFilePath(f.path)}
                        title={rel}
                        className={`flex w-full items-start gap-2 rounded-xl border px-2.5 py-2 text-left transition ${
                          active
                            ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                            : "border-transparent hover:bg-[var(--bg-card-alt)]"
                        }`}
                      >
                        <span
                          className={`mt-0.5 inline-flex h-4 w-4 shrink-0 items-center justify-center rounded text-[10px] font-bold ${badge.cls}`}
                        >
                          {badge.label}
                        </span>
                        <div className="min-w-0 flex-1">
                          <div className="truncate text-xs font-medium text-[var(--fg-primary)]">
                            {fileName}
                          </div>
                          {parentDir && (
                            <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                              {parentDir}
                            </div>
                          )}
                          <div className="mt-0.5 flex items-center gap-2 font-mono-tabular text-[10.5px]">
                            <span className="text-[var(--success)]">+{f.additions}</span>
                            <span className="text-[var(--danger)]">-{f.deletions}</span>
                          </div>
                        </div>
                      </button>
                    );
                  })}
                </aside>

                {/* Diff pane */}
                <div className="flex min-w-0 flex-1 flex-col overflow-hidden">
                  {activeDiffFile && (
                    <>
                      <div className="hidden shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--bg-card)]/60 px-3.5 py-2 font-mono-tabular text-xs sm:flex">
                        <span
                          className="truncate font-medium text-[var(--fg-primary)]"
                          title={activeDiffFile.path}
                        >
                          {formatArmRelPath(activeDiffFile.path, armDiff)}
                        </span>
                        <span className="shrink-0 text-[11px]">
                          <span className="text-[var(--success)]">+{activeDiffFile.additions}</span>{" "}
                          <span className="text-[var(--danger)]">-{activeDiffFile.deletions}</span>
                        </span>
                      </div>
                      <div className="min-h-0 flex-1 overflow-hidden">
                        <DiffCodeViewport
                          originalContents={activeDiffFile.originalContents}
                          modifiedContents={activeDiffFile.modifiedContents}
                          mode={diffMode}
                          wrapLines={wrapDiffLines}
                        />
                      </div>
                    </>
                  )}
                </div>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

function BattleArmCard({
  arm,
  actionBusy,
  confirmEliminate,
  confirmAdopt,
  mergeStrategyLabel,
  onRequestEliminate,
  onCancelConfirm,
  onConfirmEliminate,
  onRequestAdopt,
  onConfirmAdopt,
  onOpenDiff,
}: {
  arm: HubBattleArmState;
  actionBusy: boolean;
  confirmEliminate: boolean;
  confirmAdopt: boolean;
  mergeStrategyLabel: string;
  onRequestEliminate: () => void;
  onCancelConfirm: () => void;
  onConfirmEliminate: () => void;
  onRequestAdopt: () => void;
  onConfirmAdopt: () => void;
  onOpenDiff: () => void;
}) {
  const [thinkingOpen, setThinkingOpen] = useState(false);
  const meta = statusMeta(arm);
  const isEliminated = arm.eliminated || arm.status === "eliminated";
  const isRunning = !isEliminated && (arm.status === "running" || arm.status === "pending");

  return (
    <article
      className={`flex flex-col overflow-hidden rounded-2xl border bg-[var(--bg-card)] transition ${
        isEliminated
          ? "border-[var(--border-subtle)] opacity-60"
          : isRunning
            ? "border-[var(--accent-border)] shadow-xs"
            : "border-[var(--border-strong)]"
      }`}
    >
      {/* Card Header */}
      <div className="flex items-start justify-between gap-2 border-b border-[var(--border-subtle)] px-3.5 py-2.5">
        <div className="min-w-0">
          <div className="flex items-center gap-1.5">
            <span className="inline-flex h-5 shrink-0 items-center rounded-md bg-[var(--accent-soft)] px-1.5 font-mono-tabular text-[11px] font-bold text-[var(--accent)]">
              #{arm.index + 1}
            </span>
            <h3 className="truncate text-xs font-semibold text-[var(--fg-primary)]" title={arm.model}>
              {arm.modelLabel || arm.model}
            </h3>
          </div>
          <div className="mt-1 flex flex-wrap items-center gap-2 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
            <span className="inline-flex items-center gap-0.5">
              <Clock className="h-3 w-3" />
              {formatDurationMs(arm.durationMs)}
            </span>
            <span className="inline-flex items-center gap-0.5">
              <Wrench className="h-3 w-3" />
              {arm.toolCount} 工具
            </span>
            <button
              type="button"
              onClick={onOpenDiff}
              className="inline-flex items-center gap-1 rounded px-1 py-px hover:bg-[var(--bg-card-alt)]"
              title="查看该路 Worktree 代码 Diff"
            >
              <FileCode2 className="h-3 w-3 text-[var(--accent)]" />
              <span>{arm.filesChanged} 文件</span>
              {(arm.additions > 0 || arm.deletions > 0) && (
                <>
                  <span className="text-[var(--success)]">+{arm.additions}</span>
                  <span className="text-[var(--danger)]">-{arm.deletions}</span>
                </>
              )}
            </button>
          </div>
        </div>

        <span
          className={`inline-flex shrink-0 items-center gap-1 rounded-full px-2 py-0.5 text-[10.5px] font-semibold ${meta.cls}`}
        >
          {isRunning && <Loader2 className="h-2.5 w-2.5 animate-spin" />}
          {meta.label}
        </span>
      </div>

      {/* Card Content */}
      <div className="flex max-h-[380px] min-h-[190px] flex-1 flex-col gap-2 overflow-y-auto px-3.5 py-3 text-xs">
        {arm.error && (
          <div className="flex items-start gap-1.5 rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-2 text-[11px] text-[var(--danger)]">
            <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" />
            <span className="min-w-0 break-words">{arm.error}</span>
          </div>
        )}

        {arm.thinkingText && arm.thinkingText.trim().length > 0 && (
          <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-shell)]/70">
            <button
              type="button"
              onClick={() => setThinkingOpen((v) => !v)}
              className="flex w-full items-center gap-1.5 px-2.5 py-1.5 text-left text-[11px] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
            >
              <Brain className="h-3 w-3 shrink-0" />
              <span>思考过程 · {arm.thinkingText.trim().length} 字</span>
              <span className="ml-auto">
                {thinkingOpen ? <ChevronDown className="h-3 w-3" /> : <ChevronRight className="h-3 w-3" />}
              </span>
            </button>
            {thinkingOpen && (
              <div className="max-h-36 overflow-y-auto border-t border-[var(--border-subtle)] px-2.5 py-2 text-[11px] whitespace-pre-wrap text-[var(--fg-muted)]">
                {arm.thinkingText}
              </div>
            )}
          </div>
        )}

        {arm.recentTools.length > 0 && (
          <div className="flex flex-wrap gap-1">
            {arm.recentTools.slice(-4).map((tool, idx) => (
              <span
                key={`${tool.toolName}-${idx}`}
                title={tool.summary || tool.toolName}
                className={`inline-flex max-w-full items-center gap-1 rounded-lg border px-2 py-0.5 text-[10.5px] ${
                  tool.status === "running"
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                    : tool.status === "error"
                      ? "border-[var(--danger)]/35 bg-[var(--danger-soft)] text-[var(--danger)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-shell)] text-[var(--fg-secondary)]"
                }`}
              >
                {tool.status === "running" ? (
                  <Loader2 className="h-2.5 w-2.5 shrink-0 animate-spin" />
                ) : tool.status === "error" ? (
                  <AlertTriangle className="h-2.5 w-2.5 shrink-0" />
                ) : (
                  <Check className="h-2.5 w-2.5 shrink-0 opacity-70" />
                )}
                <span className="truncate font-mono-tabular">
                  {tool.toolName}
                  {tool.summary ? `: ${tool.summary}` : ""}
                </span>
              </span>
            ))}
          </div>
        )}

        {arm.assistantText.trim() ? (
          <div className="min-w-0 flex-1">
            <MarkdownRenderer markdown={arm.assistantText} streaming={isRunning} />
          </div>
        ) : (
          <div className="flex flex-1 items-center justify-center py-6 text-[11.5px] text-[var(--fg-muted)]">
            {isRunning ? "模型正在隔离工作区中分析与编码…" : isEliminated ? "该路方案已被淘汰" : "暂无文本回复"}
          </div>
        )}
      </div>

      {/* Card Footer Actions */}
      <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]/65 px-3 py-2">
        {confirmAdopt ? (
          <div className="space-y-1.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] p-2 text-[11px]">
            <div className="font-medium text-[var(--fg-primary)]">
              确认采纳 #{arm.index + 1} 为胜出方案？（{mergeStrategyLabel}）
            </div>
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                disabled={actionBusy}
                onClick={onConfirmAdopt}
                className="inline-flex flex-1 items-center justify-center gap-1 rounded-lg bg-[var(--accent)] px-2.5 py-1 font-semibold text-white disabled:opacity-50"
              >
                {actionBusy && <Loader2 className="h-3 w-3 animate-spin" />}
                确认采纳并合入
              </button>
              <button
                type="button"
                disabled={actionBusy}
                onClick={onCancelConfirm}
                className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2.5 py-1 text-[var(--fg-secondary)]"
              >
                取消
              </button>
            </div>
          </div>
        ) : confirmEliminate ? (
          <div className="space-y-1.5 rounded-xl border border-[var(--danger)]/40 bg-[var(--danger-soft)] p-2 text-[11px]">
            <div className="font-medium text-[var(--danger)]">
              确认淘汰并停止 #{arm.index + 1} 路模型？
            </div>
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                disabled={actionBusy}
                onClick={onConfirmEliminate}
                className="inline-flex flex-1 items-center justify-center gap-1 rounded-lg bg-[var(--danger)] px-2.5 py-1 font-semibold text-white disabled:opacity-50"
              >
                {actionBusy && <Loader2 className="h-3 w-3 animate-spin" />}
                确认淘汰
              </button>
              <button
                type="button"
                disabled={actionBusy}
                onClick={onCancelConfirm}
                className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-shell)] px-2.5 py-1 text-[var(--fg-secondary)]"
              >
                取消
              </button>
            </div>
          </div>
        ) : (
          <div className="flex flex-wrap items-center justify-between gap-1.5">
            <button
              type="button"
              onClick={onOpenDiff}
              className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[11.5px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
            >
              <FileCode2 className="h-3.5 w-3.5" />
              <span>代码 Diff ({arm.filesChanged})</span>
            </button>

            {!isEliminated && (
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  disabled={actionBusy}
                  onClick={onRequestEliminate}
                  title="淘汰并停止该路模型"
                  className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[11.5px] font-medium text-[var(--fg-secondary)] transition hover:border-[var(--danger)]/40 hover:text-[var(--danger)] disabled:opacity-45"
                >
                  <Ban className="h-3.5 w-3.5" />
                  <span>淘汰</span>
                </button>
                <button
                  type="button"
                  disabled={actionBusy}
                  onClick={onRequestAdopt}
                  className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-[11.5px] font-semibold text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-45"
                >
                  <Trophy className="h-3.5 w-3.5" />
                  <span>采纳胜出</span>
                </button>
              </div>
            )}
          </div>
        )}
      </div>
    </article>
  );
}
