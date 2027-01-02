import { useEffect, useMemo, useState } from "react";
import {
  AlertTriangle,
  ArrowRight,
  ArrowRightLeft,
  CheckCircle2,
  FolderGit2,
  GitBranch,
  Layers,
  Loader2,
  MessageSquare,
  Plus,
  Server,
  Sparkles,
  Wifi,
  WifiOff,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import {
  displayHostName,
  type EnvironmentRuntimeState,
  type SavedEnvironmentHost,
} from "../lib/environments";
import type {
  HandoffProjectMatchCandidate,
  HandoffWorkspaceMode,
  ThreadHandoffBundle,
  ThreadHandoffImportResult,
  ThreadSummary,
} from "../types/api";

interface ThreadHandoffModalProps {
  sourceEnvId: string;
  thread: ThreadSummary;
  environments: SavedEnvironmentHost[];
  runtimeByEnv: Record<string, EnvironmentRuntimeState>;
  apiByEnv: Record<string, ApsisApiClient>;
  onClose: () => void;
  onOpenAddHost: () => void;
  onHandoffComplete: (
    targetEnvId: string,
    result: ThreadHandoffImportResult,
    targetHostName: string,
  ) => void;
}

export function ThreadHandoffModal({
  sourceEnvId,
  thread,
  environments,
  runtimeByEnv,
  apiByEnv,
  onClose,
  onOpenAddHost,
  onHandoffComplete,
}: ThreadHandoffModalProps) {
  const sourceHost = environments.find((h) => h.id === sourceEnvId) ?? null;
  const sourceHostName = sourceHost
    ? displayHostName(sourceHost, runtimeByEnv[sourceHost.id]?.bootstrap?.hostname)
    : "当前宿主机";
  const otherHosts = useMemo(
    () => environments.filter((h) => h.id !== sourceEnvId),
    [environments, sourceEnvId],
  );

  const defaultTargetEnvId = useMemo(() => {
    const firstOnline = otherHosts.find((h) => runtimeByEnv[h.id]?.wsStatus === "connected");
    return firstOnline?.id ?? otherHosts[0]?.id ?? "";
  }, [otherHosts, runtimeByEnv]);

  const [targetEnvId, setTargetEnvId] = useState(defaultTargetEnvId);
  const [bundle, setBundle] = useState<ThreadHandoffBundle | null>(null);
  const [exportingPreview, setExportingPreview] = useState(false);
  const [exportError, setExportError] = useState<string | null>(null);

  const [candidates, setCandidates] = useState<HandoffProjectMatchCandidate[]>([]);
  const [matchingProjects, setMatchingProjects] = useState(false);
  const [targetProjectId, setTargetProjectId] = useState<string>("");
  const [workspaceMode, setWorkspaceMode] = useState<HandoffWorkspaceMode>("new_worktree");
  const [targetChannelId, setTargetChannelId] = useState<string>("");
  const [archiveSource, setArchiveSource] = useState(false);

  const [phase, setPhase] = useState<"idle" | "exporting" | "importing">("idle");
  const [submitError, setSubmitError] = useState<string | null>(null);

  useEffect(() => {
    if (!targetEnvId && defaultTargetEnvId) {
      setTargetEnvId(defaultTargetEnvId);
    }
  }, [targetEnvId, defaultTargetEnvId]);

  // Step 1: Pre-export source snapshot (read-only on source host) for rich preview & repo auto-matching
  useEffect(() => {
    if (otherHosts.length === 0) return;
    const sourceApi = apiByEnv[sourceEnvId];
    if (!sourceApi) return;
    let cancelled = false;
    setExportingPreview(true);
    setExportError(null);
    sourceApi
      .exportThreadHandoff(thread.id, { includeGit: true, includeUncommitted: true })
      .then((res) => {
        if (cancelled) return;
        setBundle(res.bundle);
        if (!res.bundle.git.isRepo) {
          setWorkspaceMode("context_only");
        }
      })
      .catch((err) => {
        if (cancelled) return;
        const raw = err instanceof Error ? err.message : "打包原宿主机快照失败";
        setExportError(
          raw.includes("404")
            ? "源宿主机 Daemon 版本较旧，尚未支持跨机移交接口（更新并重启 Daemon 后即可使用）"
            : raw,
        );
      })
      .finally(() => {
        if (!cancelled) setExportingPreview(false);
      });
    return () => {
      cancelled = true;
    };
  }, [sourceEnvId, thread.id, apiByEnv, otherHosts.length]);

  // Step 2: Smart-match target host projects using canonical Git remote fingerprint / project name
  const targetBootstrap = targetEnvId ? runtimeByEnv[targetEnvId]?.bootstrap ?? null : null;
  const targetChannels = useMemo(
    () => (targetBootstrap?.channels ?? []).filter((c) => c.enabled),
    [targetBootstrap],
  );
  const targetChannelIdsSig = targetChannels.map((c) => c.id).join(",");
  const bundleMatchKey = `${bundle?.git.remoteOriginUrl ?? ""}|${bundle?.git.repoFingerprint ?? ""}|${bundle?.source.projectName ?? thread.projectName ?? ""}`;

  useEffect(() => {
    if (!targetEnvId) return;
    const preferred =
      targetChannels.find((c) => c.driver === thread.engine) ||
      targetChannels.find((c) => c.isDefault) ||
      targetChannels[0];
    setTargetChannelId((prev) =>
      prev && targetChannels.some((c) => c.id === prev) ? prev : preferred?.id || "",
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targetEnvId, targetChannelIdsSig, thread.engine]);

  useEffect(() => {
    if (!targetEnvId) {
      setCandidates([]);
      setTargetProjectId("");
      return;
    }
    const targetApi = apiByEnv[targetEnvId];
    const fallbackProjects = runtimeByEnv[targetEnvId]?.bootstrap?.projects ?? [];
    if (!targetApi) {
      setCandidates([]);
      setTargetProjectId((prev) =>
        prev && fallbackProjects.some((p) => p.id === prev) ? prev : fallbackProjects[0]?.id ?? "",
      );
      return;
    }
    let cancelled = false;
    setMatchingProjects(true);
    targetApi
      .matchHandoffProjects({
        remoteOriginUrl: bundle?.git.remoteOriginUrl ?? null,
        repoFingerprint: bundle?.git.repoFingerprint ?? null,
        projectName: bundle?.source.projectName ?? thread.projectName ?? null,
      })
      .then((res) => {
        if (cancelled) return;
        setCandidates(res.candidates);
        const rec = res.candidates.find((c) => c.recommended) ?? res.candidates[0];
        setTargetProjectId((prev) =>
          prev && res.candidates.some((c) => c.projectId === prev) ? prev : rec?.projectId ?? "",
        );
      })
      .catch(() => {
        if (cancelled) return;
        const fallback: HandoffProjectMatchCandidate[] = fallbackProjects.map((p) => ({
          projectId: p.id,
          name: p.name,
          rootPath: p.rootPath,
          isGitRepo: true,
          remoteOriginUrl: null,
          repoFingerprint: null,
          currentBranch: null,
          matchKind:
            thread.projectName && p.name.toLowerCase() === thread.projectName.toLowerCase()
              ? "name_match"
              : "available",
          recommended: Boolean(
            thread.projectName && p.name.toLowerCase() === thread.projectName.toLowerCase(),
          ),
        }));
        setCandidates(fallback);
        const fallbackRec = fallback.find((c) => c.recommended)?.projectId ?? fallback[0]?.projectId ?? "";
        setTargetProjectId((prev) =>
          prev && fallback.some((c) => c.projectId === prev) ? prev : fallbackRec,
        );
      })
      .finally(() => {
        if (!cancelled) setMatchingProjects(false);
      });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targetEnvId, bundleMatchKey]);

  const selectedTargetHost = otherHosts.find((h) => h.id === targetEnvId) ?? null;
  const selectedTargetRuntime = targetEnvId ? runtimeByEnv[targetEnvId] : undefined;
  const selectedCandidate = candidates.find((c) => c.projectId === targetProjectId) ?? null;
  const canTransferGit = Boolean(
    bundle?.git.isRepo && (!selectedCandidate || selectedCandidate.isGitRepo),
  );

  async function handleStartHandoff() {
    const sourceApi = apiByEnv[sourceEnvId];
    const targetApi = apiByEnv[targetEnvId];
    if (!sourceApi || !targetApi || !selectedTargetHost) {
      setSubmitError("请选择一台在线的目标宿主机");
      return;
    }
    setSubmitError(null);
    try {
      setPhase("exporting");
      const effectiveMode = canTransferGit ? workspaceMode : "context_only";
      const freshExport = await sourceApi.exportThreadHandoff(thread.id, {
        includeGit: effectiveMode !== "context_only",
        includeUncommitted: effectiveMode !== "context_only",
      });

      setPhase("importing");
      const imported = await targetApi.importThreadHandoff({
        bundle: freshExport.bundle,
        targetProjectId: targetProjectId || null,
        workspaceMode: effectiveMode,
        channelId: targetChannelId || null,
        applyGitChanges: effectiveMode !== "context_only",
      });

      if (archiveSource) {
        await sourceApi.patchThread(thread.id, { archived: true }).catch(() => {
          // non-blocking
        });
      }

      const targetName = displayHostName(
        selectedTargetHost,
        selectedTargetRuntime?.bootstrap?.hostname,
      );
      onHandoffComplete(targetEnvId, imported, targetName);
    } catch (err) {
      const raw = err instanceof Error ? err.message : "跨机移交失败，请检查目标宿主机连接状态";
      setSubmitError(
        raw.includes("404")
          ? "宿主机 Daemon 版本较旧，尚未支持跨机移交接口（请先更新并重启两侧 Daemon）"
          : raw,
      );
    } finally {
      setPhase("idle");
    }
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center overflow-y-auto bg-black/55 p-4 backdrop-blur-xs"
      onClick={() => {
        if (phase === "idle") onClose();
      }}
    >
      <div
        className="luminous-glass animate-bloom my-auto flex max-h-[88dvh] w-full max-w-xl flex-col rounded-3xl p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="mb-4 flex items-start justify-between gap-3">
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <ArrowRightLeft className="h-4 w-4 text-[var(--accent)]" />
              <h2 className="text-sm font-semibold text-[var(--fg-primary)]">
                跨宿主机无缝移交 · Linked Environments
              </h2>
            </div>
            <p className="mt-0.5 truncate text-xs text-[var(--fg-muted)]">
              将「{thread.title || "未命名会话"}」的代码快照、对话上下文与待办直接接力至另一台电脑
            </p>
          </div>
          <button
            type="button"
            disabled={phase !== "idle"}
            onClick={onClose}
            className="rounded-xl p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)] disabled:opacity-40"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {otherHosts.length === 0 ? (
          <div className="space-y-4 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/80 p-5 text-center">
            <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-2xl bg-[var(--accent-soft)] text-[var(--accent)]">
              <Server className="h-5 w-5" />
            </div>
            <div className="space-y-1">
              <div className="text-sm font-semibold text-[var(--fg-primary)]">尚未添加第二台宿主机</div>
              <p className="text-xs leading-relaxed text-[var(--fg-secondary)]">
                再配对一台电脑或云端 GPU 节点后，即可一键将当前未推送提交、未提交改动、待办与会话上下文打包移交过去，继续在另一台机器上无缝开发。
              </p>
            </div>
            <div className="flex justify-center gap-2">
              <button
                type="button"
                onClick={onClose}
                className="rounded-xl border border-[var(--border-subtle)] px-3.5 py-2 text-xs text-[var(--fg-secondary)]"
              >
                稍后再说
              </button>
              <button
                type="button"
                onClick={() => {
                  onClose();
                  onOpenAddHost();
                }}
                className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-medium text-white hover:bg-[var(--accent-hover)]"
              >
                <Plus className="h-3.5 w-3.5" />
                添加另一台宿主机
              </button>
            </div>
          </div>
        ) : (
          <div className="flex-1 space-y-4 overflow-y-auto pr-0.5 text-xs">
            {/* Source Snapshot Summary */}
            <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/85 p-3">
              <div className="mb-2 flex items-center justify-between gap-2">
                <span className="inline-flex items-center gap-1.5 font-medium text-[var(--fg-primary)]">
                  {sourceHost && (
                    <span
                      className="h-2 w-2 rounded-full"
                      style={{ backgroundColor: sourceHost.badgeColorHex }}
                    />
                  )}
                  来源：{sourceHostName}
                </span>
                {exportingPreview && (
                  <span className="inline-flex items-center gap-1 text-[11px] text-[var(--fg-muted)]">
                    <Loader2 className="h-3 w-3 animate-spin" />
                    正在扫描代码与上下文…
                  </span>
                )}
              </div>

              {exportError ? (
                <div className="rounded-xl bg-[var(--danger-soft)] px-2.5 py-2 text-[11px] text-[var(--danger)]">
                  {exportError}
                </div>
              ) : bundle ? (
                <div className="flex flex-wrap items-center gap-1.5 text-[11px]">
                  <span className="inline-flex items-center gap-1 rounded-lg bg-[var(--bg-card-alt)] px-2 py-0.5 text-[var(--fg-secondary)]">
                    <MessageSquare className="h-3 w-3 text-[var(--accent)]" />
                    {bundle.messages.length} 条消息
                  </span>
                  {bundle.todos.length > 0 && (
                    <span className="rounded-lg bg-[var(--bg-card-alt)] px-2 py-0.5 text-[var(--fg-secondary)]">
                      {bundle.todos.length} 条待办
                    </span>
                  )}
                  {bundle.git.isRepo ? (
                    <>
                      {bundle.git.branch && (
                        <span className="inline-flex items-center gap-1 rounded-lg bg-[var(--accent-soft)] px-2 py-0.5 font-mono-tabular text-[var(--accent)]">
                          <GitBranch className="h-3 w-3" />
                          {bundle.git.branch}
                        </span>
                      )}
                      {bundle.git.aheadCommitsCount > 0 && (
                        <span className="rounded-lg bg-[var(--accent-soft)] px-2 py-0.5 text-[var(--accent)]">
                          +{bundle.git.aheadCommitsCount} 未推送提交
                        </span>
                      )}
                      {(bundle.git.dirtyFilesCount > 0 || bundle.git.untrackedFilesCount > 0) && (
                        <span className="rounded-lg bg-[var(--warning-soft)] px-2 py-0.5 text-[var(--warning)]">
                          {bundle.git.dirtyFilesCount} 处修改 · {bundle.git.untrackedFilesCount} 新文件
                        </span>
                      )}
                      {bundle.git.aheadCommitsCount === 0 &&
                        bundle.git.dirtyFilesCount === 0 &&
                        bundle.git.untrackedFilesCount === 0 && (
                          <span className="rounded-lg bg-[var(--success)]/12 px-2 py-0.5 text-[var(--success)]">
                            工作树干净
                          </span>
                        )}
                    </>
                  ) : (
                    <span className="rounded-lg bg-[var(--bg-card-alt)] px-2 py-0.5 text-[var(--fg-muted)]">
                      非 Git 目录（仅移交对话与待办）
                    </span>
                  )}
                </div>
              ) : null}

              {bundle && bundle.git.truncatedReasons.length > 0 && (
                <div className="mt-2 flex items-start gap-1.5 rounded-xl bg-[var(--warning-soft)] px-2.5 py-1.5 text-[11px] text-[var(--warning)]">
                  <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                  <span>{bundle.git.truncatedReasons.join("；")}</span>
                </div>
              )}
            </div>

            {/* Target Host Picker */}
            <div className="space-y-1.5">
              <span className="font-medium text-[var(--fg-secondary)]">1. 选择目标宿主机</span>
              <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                {otherHosts.map((host) => {
                  const rt = runtimeByEnv[host.id];
                  const online = rt?.wsStatus === "connected";
                  const selected = host.id === targetEnvId;
                  const name = displayHostName(host, rt?.bootstrap?.hostname);
                  return (
                    <button
                      key={host.id}
                      type="button"
                      onClick={() => setTargetEnvId(host.id)}
                      className={`flex items-center justify-between gap-2 rounded-2xl border p-3 text-left transition ${
                        selected
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)]/70 text-[var(--fg-primary)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:border-[var(--border-strong)]"
                      }`}
                    >
                      <div className="flex min-w-0 items-center gap-2">
                        <span
                          className={`h-2.5 w-2.5 shrink-0 rounded-full ${online ? "" : "opacity-35"}`}
                          style={{ backgroundColor: host.badgeColorHex }}
                        />
                        <div className="min-w-0">
                          <div className="truncate font-semibold text-[var(--fg-primary)]">{name}</div>
                          <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                            {online
                              ? `${rt?.bootstrap?.projects.length ?? 0} 工作区${rt?.latencyMs !== null && rt?.latencyMs !== undefined ? ` · ${rt.latencyMs}ms` : ""}`
                              : "当前离线"}
                          </div>
                        </div>
                      </div>
                      {online ? (
                        <Wifi className="h-3.5 w-3.5 shrink-0 text-[var(--success)]" />
                      ) : (
                        <WifiOff className="h-3.5 w-3.5 shrink-0 text-[var(--danger)]" />
                      )}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Auto-matched Target Project */}
            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <span className="font-medium text-[var(--fg-secondary)]">2. 目标宿主机项目工作区</span>
                {matchingProjects ? (
                  <span className="inline-flex items-center gap-1 text-[11px] text-[var(--fg-muted)]">
                    <Loader2 className="h-3 w-3 animate-spin" />
                    正在匹配同源仓库…
                  </span>
                ) : selectedCandidate?.matchKind === "remote_exact" ? (
                  <span className="inline-flex items-center gap-1 rounded-full bg-[var(--success)]/12 px-2 py-0.5 text-[10.5px] font-medium text-[var(--success)]">
                    <CheckCircle2 className="h-3 w-3" />
                    同源 Git 仓库已自动匹配
                  </span>
                ) : selectedCandidate?.matchKind === "name_match" ? (
                  <span className="rounded-full bg-[var(--accent-soft)] px-2 py-0.5 text-[10.5px] font-medium text-[var(--accent)]">
                    同名项目匹配
                  </span>
                ) : null}
              </div>
              <select
                value={targetProjectId}
                onChange={(e) => setTargetProjectId(e.target.value)}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
              >
                {candidates.length === 0 && <option value="">目标宿主机默认目录</option>}
                {candidates.map((c) => (
                  <option key={c.projectId} value={c.projectId}>
                    {c.matchKind === "remote_exact"
                      ? "[同源仓库] "
                      : c.matchKind === "name_match"
                        ? "[同名] "
                        : ""}
                    {c.name} — {c.rootPath}
                  </option>
                ))}
              </select>
            </div>

            {/* Workspace Mode */}
            <div className="space-y-1.5">
              <span className="font-medium text-[var(--fg-secondary)]">3. 代码与工作区移交方式</span>
              <div className="grid grid-cols-1 gap-1.5 sm:grid-cols-3">
                {(
                  [
                    [
                      "new_worktree",
                      "隔离 Worktree",
                      "新建独立分支并还原未推送提交与改动（不污染主目录）",
                      !canTransferGit,
                    ],
                    [
                      "context_only",
                      "仅上下文与待办",
                      "不改动目标机代码文件，只同步历史与进度",
                      false,
                    ],
                    [
                      "root",
                      "应用到根目录",
                      "在目标工作区根目录直接应用补丁与新建文件",
                      !canTransferGit,
                    ],
                  ] as const
                ).map(([mode, title, desc, disabled]) => {
                  const active = workspaceMode === mode;
                  return (
                    <button
                      key={mode}
                      type="button"
                      disabled={disabled}
                      onClick={() => setWorkspaceMode(mode)}
                      className={`rounded-xl border p-2.5 text-left transition ${
                        active
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)]/70"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                      } disabled:cursor-not-allowed disabled:opacity-45`}
                    >
                      <div className="flex items-center gap-1.5 font-semibold text-[var(--fg-primary)]">
                        {mode === "new_worktree" ? (
                          <GitBranch className="h-3.5 w-3.5 text-[var(--accent)]" />
                        ) : mode === "context_only" ? (
                          <Layers className="h-3.5 w-3.5 text-[var(--accent)]" />
                        ) : (
                          <FolderGit2 className="h-3.5 w-3.5 text-[var(--accent)]" />
                        )}
                        <span>{title}</span>
                      </div>
                      <p className="mt-1 text-[10.5px] leading-snug text-[var(--fg-muted)]">{desc}</p>
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Target Channel & Archive Source */}
            <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              <label className="block space-y-1">
                <span className="font-medium text-[var(--fg-secondary)]">目标机智能体渠道</span>
                <select
                  value={targetChannelId}
                  onChange={(e) => setTargetChannelId(e.target.value)}
                  className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-2 text-xs text-[var(--fg-primary)] outline-none"
                >
                  {targetChannels.length === 0 && <option value="">跟随目标机默认渠道</option>}
                  {targetChannels.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name} ({c.driver})
                    </option>
                  ))}
                </select>
              </label>

              <label className="flex cursor-pointer items-center gap-2 self-end rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2 text-[var(--fg-secondary)]">
                <input
                  type="checkbox"
                  checked={archiveSource}
                  onChange={(e) => setArchiveSource(e.target.checked)}
                  className="accent-[var(--accent)]"
                />
                <span>移交后自动归档原机旧会话</span>
              </label>
            </div>

            {submitError && (
              <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-3 py-2 text-xs text-[var(--danger)]">
                {submitError}
              </div>
            )}
          </div>
        )}

        {otherHosts.length > 0 && (
          <div className="mt-4 flex items-center justify-between gap-2 border-t border-[var(--border-subtle)] pt-3.5">
            <span className="text-[11px] text-[var(--fg-muted)]">
              {phase === "exporting"
                ? `正在从 ${sourceHostName} 打包代码与会话快照…`
                : phase === "importing"
                  ? "正在目标宿主机还原 Worktree、待办与历史上下文…"
                  : "无需 Git Push，直连传输未推送提交与未提交改动"}
            </span>
            <div className="flex shrink-0 items-center gap-2">
              <button
                type="button"
                disabled={phase !== "idle"}
                onClick={onClose}
                className="rounded-xl border border-[var(--border-subtle)] px-3.5 py-2 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-50"
              >
                取消
              </button>
              <button
                type="button"
                disabled={
                  phase !== "idle" ||
                  !targetEnvId ||
                  selectedTargetRuntime?.wsStatus !== "connected"
                }
                onClick={() => void handleStartHandoff()}
                className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-medium text-white shadow-xs transition hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-50"
              >
                {phase !== "idle" ? (
                  <Loader2 className="h-3.5 w-3.5 animate-spin" />
                ) : (
                  <Sparkles className="h-3.5 w-3.5" />
                )}
                <span>{phase !== "idle" ? "正在移交…" : "开始跨机移交"}</span>
                {phase === "idle" && <ArrowRight className="h-3.5 w-3.5" />}
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
