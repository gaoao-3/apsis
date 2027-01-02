import { useCallback, useEffect, useState } from "react";
import {
  Archive,
  ArrowDownToLine,
  ArrowUpFromLine,
  Check,
  ChevronDown,
  ChevronRight,
  FolderGit2,
  GitBranch,
  GitCommitHorizontal,
  GitMerge,
  Loader2,
  Plus,
  RefreshCw,
  RotateCcw,
  Sparkles,
  Trash2,
  Undo2,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { formatRelativeTime } from "../lib/format";
import { appConfirm } from "./AppDialog";
import type {
  GitCommitDiffResponse,
  GitCommitSummary,
  GitDiffFile,
  GitStashEntry,
  GitStatusReport,
  GitWorktreesResponse,
} from "../types/api";
import type { WorkspaceChangedEvent } from "./WorkspaceInspector";

type GitSubTab = "changes" | "branches" | "stashes" | "log" | "worktrees";

function isRemoteTrackingBranch(branch: string): boolean {
  const b = branch.trim();
  return /^(?:origin|upstream|remotes\/)\//i.test(b) || b.includes(" -> ");
}

function DiffPatchLines({ patch }: { patch: string }) {
  return (
    <div className="overflow-x-auto bg-[var(--bg-code)] p-2 font-mono-tabular text-[11.5px] leading-relaxed">
      {patch.split("\n").map((line, i) => {
        const cls =
          line.startsWith("+") && !line.startsWith("+++")
            ? "bg-[var(--diff-add-bg)] text-[var(--success)]"
            : line.startsWith("-") && !line.startsWith("---")
              ? "bg-[var(--diff-del-bg)] text-[var(--danger)]"
              : line.startsWith("@@")
                ? "text-[var(--accent)] font-semibold"
                : "text-[var(--fg-secondary)]";
        return (
          <div key={i} className={`whitespace-pre px-2 ${cls}`}>
            {line || " "}
          </div>
        );
      })}
    </div>
  );
}

export function GitInspectorTab({
  api,
  threadId,
  subscribeWorkspaceChanged,
}: {
  api: ApsisApiClient;
  threadId: string;
  subscribeWorkspaceChanged?: (cb: (ev: WorkspaceChangedEvent) => void) => () => void;
}) {
  const [subTab, setSubTab] = useState<GitSubTab>("changes");
  const [status, setStatus] = useState<GitStatusReport | null>(null);
  const [branches, setBranches] = useState<string[]>([]);
  const [diffs, setDiffs] = useState<GitDiffFile[]>([]);
  const [commits, setCommits] = useState<GitCommitSummary[]>([]);
  const [stashes, setStashes] = useState<GitStashEntry[]>([]);
  const [worktreesRes, setWorktreesRes] = useState<GitWorktreesResponse | null>(null);

  const [selectedPath, setSelectedPath] = useState<string | null>(null);
  const [commitMsg, setCommitMsg] = useState("");
  const [newBranchName, setNewBranchName] = useState("");
  const [stashMessage, setStashMessage] = useState("");
  const [newWtBranch, setNewWtBranch] = useState("");
  const [expandedCommitHash, setExpandedCommitHash] = useState<string | null>(null);
  const [commitDiffsByHash, setCommitDiffsByHash] = useState<Record<string, GitCommitDiffResponse>>({});
  const [loadingCommitHash, setLoadingCommitHash] = useState<string | null>(null);

  const [loading, setLoading] = useState(false);
  const [busyMsg, setBusyMsg] = useState<string | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  const showToast = useCallback((msg: string) => {
    setToast(msg);
  }, []);

  const refresh = useCallback(
    async (silent = false) => {
      if (!silent) setLoading(true);
      try {
        const [st, df, lg] = await Promise.all([
          api.getGitStatus(threadId),
          api.getGitDiff(threadId),
          api.getGitLog(threadId, 30),
        ]);
        setStatus(st.status);
        setBranches(st.branches ?? []);
        setDiffs(df.files);
        setCommits(lg.commits);
        setSelectedPath((prev) =>
          prev && df.files.some((d) => d.path === prev) ? prev : df.files[0]?.path ?? null,
        );
      } catch (err) {
        if (!silent) showToast(err instanceof Error ? err.message : "加载 Git 状态失败");
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [api, threadId, showToast],
  );

  const refreshStashes = useCallback(async () => {
    try {
      const res = await api.listGitStashes(threadId);
      setStashes(res.stashes ?? []);
    } catch (err) {
      showToast(err instanceof Error ? err.message : "加载 Stash 失败");
    }
  }, [api, threadId, showToast]);

  const refreshWorktrees = useCallback(async () => {
    try {
      const res = await api.listGitWorktrees(threadId);
      setWorktreesRes(res);
      if (res.branches?.length) setBranches(res.branches);
    } catch (err) {
      showToast(err instanceof Error ? err.message : "加载 Worktree 列表失败");
    }
  }, [api, threadId, showToast]);

  useEffect(() => {
    setSelectedPath(null);
    setExpandedCommitHash(null);
    setCommitDiffsByHash({});
    void refresh(false);
  }, [threadId, refresh]);

  useEffect(() => {
    if (subTab === "stashes") void refreshStashes();
    else if (subTab === "worktrees" || subTab === "branches") void refreshWorktrees();
  }, [subTab, refreshStashes, refreshWorktrees]);

  useEffect(() => {
    if (!subscribeWorkspaceChanged) return;
    let timer: number | null = null;
    const unsub = subscribeWorkspaceChanged((ev) => {
      if (ev.threadId !== threadId) return;
      if (timer !== null) window.clearTimeout(timer);
      timer = window.setTimeout(() => {
        timer = null;
        void refresh(true);
      }, 300);
    });
    return () => {
      unsub();
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [threadId, subscribeWorkspaceChanged, refresh]);

  const activeDiff = diffs.find((d) => d.path === selectedPath) ?? diffs[0] ?? null;
  const stagedCount = status?.files.filter((f) => f.staged).length ?? 0;

  async function runBusy(label: string, fn: () => Promise<void>) {
    if (busyMsg) return;
    setBusyMsg(label);
    try {
      await fn();
    } catch (err) {
      showToast(err instanceof Error ? err.message : `${label}失败`);
    } finally {
      setBusyMsg(null);
    }
  }

  async function handleGenerateMsg() {
    await runBusy("AI 生成中…", async () => {
      const res = await api.generateCommitMessage(threadId);
      if (res.message) setCommitMsg(res.message);
    });
  }

  async function handleCommit() {
    if (!commitMsg.trim()) return;
    const useStagedOnly = stagedCount > 0;
    await runBusy("提交中…", async () => {
      await api.commitGit(threadId, commitMsg.trim(), { stagedOnly: useStagedOnly });
      setCommitMsg("");
      showToast(useStagedOnly ? `已提交 ${stagedCount} 个暂存文件` : "提交成功");
      await refresh();
    });
  }

  async function handleToggleCommitDiff(sha: string) {
    if (expandedCommitHash === sha) {
      setExpandedCommitHash(null);
      return;
    }
    setExpandedCommitHash(sha);
    if (commitDiffsByHash[sha]) return;
    setLoadingCommitHash(sha);
    try {
      const detail = await api.getGitCommitDiff(threadId, sha);
      setCommitDiffsByHash((prev) => ({ ...prev, [sha]: detail }));
    } catch (err) {
      showToast(err instanceof Error ? err.message : "加载提交 Diff 失败");
    } finally {
      setLoadingCommitHash(null);
    }
  }

  return (
    <div className="flex h-full flex-col text-xs">
      {/* Header */}
      <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-3 py-2">
        <div className="flex min-w-0 items-center gap-2">
          <GitBranch className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
          <span className="truncate font-mono-tabular font-semibold text-[var(--fg-primary)]">
            {status?.branch || "非 Git 仓库"}
          </span>
          {status && (status.ahead > 0 || status.behind > 0) && (
            <span className="shrink-0 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
              ↑{status.ahead} ↓{status.behind}
            </span>
          )}
        </div>
        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            disabled={Boolean(busyMsg)}
            onClick={() =>
              void runBusy("拉取中…", async () => {
                await api.gitPull(threadId);
                showToast("已 Pull 最新代码");
                await refresh();
              })
            }
            title="Git Pull (Rebase)"
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-45"
          >
            <ArrowDownToLine className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            disabled={Boolean(busyMsg)}
            onClick={() =>
              void runBusy("推送中…", async () => {
                try {
                  await api.gitPush(threadId, false);
                } catch {
                  await api.gitPush(threadId, true);
                }
                showToast("已 Push 到远端");
                await refresh();
              })
            }
            title="Git Push（自动处理上游分支）"
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-45"
          >
            <ArrowUpFromLine className="h-3.5 w-3.5" />
          </button>
          <button
            type="button"
            onClick={() => {
              void refresh();
              if (subTab === "stashes") void refreshStashes();
              if (subTab === "worktrees" || subTab === "branches") void refreshWorktrees();
            }}
            title="刷新 Git 状态"
            className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
          </button>
        </div>
      </div>

      {/* Sub-Tabs */}
      <div className="flex items-center gap-1 overflow-x-auto border-b border-[var(--border-subtle)] px-2.5 py-1.5 [scrollbar-width:none]">
        {(
          [
            ["changes", `变更 (${status?.files.length ?? 0})`],
            ["branches", `分支 (${branches.length})`],
            ["stashes", `Stash${stashes.length > 0 ? ` (${stashes.length})` : ""}`],
            ["log", `历史 (${commits.length})`],
            ["worktrees", `Worktree${worktreesRes ? ` (${worktreesRes.worktrees.length})` : ""}`],
          ] as const
        ).map(([id, label]) => (
          <button
            key={id}
            type="button"
            onClick={() => setSubTab(id)}
            className={`shrink-0 rounded-lg px-2 py-1 text-[11px] font-medium transition ${
              subTab === id
                ? "bg-[var(--bg-card-alt)] text-[var(--fg-primary)] ring-1 ring-[var(--border-subtle)]"
                : "text-[var(--fg-muted)] hover:text-[var(--fg-secondary)]"
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {toast && (
        <div className="flex items-center justify-between gap-2 border-b border-[var(--border-subtle)] bg-[var(--accent-soft)] px-3 py-1 text-[11px] text-[var(--accent)]">
          <span className="truncate">{toast}</span>
          <button
            type="button"
            onClick={() => setToast(null)}
            className="shrink-0 opacity-75 hover:opacity-100"
          >
            ✕
          </button>
        </div>
      )}

      {/* 1. Changes */}
      {subTab === "changes" && (
        <div className="flex min-h-0 flex-1 flex-col">
          {(status?.files.length ?? 0) > 0 && (
            <div className="space-y-1.5 border-b border-[var(--border-subtle)] p-2.5">
              <textarea
                value={commitMsg}
                onChange={(e) => setCommitMsg(e.target.value)}
                rows={2}
                placeholder="输入提交信息…"
                className="w-full resize-none rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
              />
              <div className="flex items-center justify-between gap-2">
                <button
                  type="button"
                  disabled={Boolean(busyMsg)}
                  onClick={() => void handleGenerateMsg()}
                  className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2.5 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--accent)]"
                >
                  <Sparkles className="h-3 w-3 text-[var(--accent)]" />
                  AI 生成提交信息
                </button>
                <button
                  type="button"
                  disabled={Boolean(busyMsg) || !commitMsg.trim()}
                  onClick={() => void handleCommit()}
                  title={
                    stagedCount > 0
                      ? `仅提交已暂存的 ${stagedCount} 个文件`
                      : "未单独暂存文件，将暂存并提交当前全部变更"
                  }
                  className="inline-flex items-center gap-1 rounded-lg bg-[var(--accent)] px-3 py-1 text-[11px] font-medium text-white disabled:opacity-45"
                >
                  <Check className="h-3 w-3" />
                  {busyMsg || (stagedCount > 0 ? `提交已暂存 (${stagedCount})` : "全量提交")}
                </button>
              </div>
            </div>
          )}

          <div className="max-h-44 space-y-0.5 overflow-y-auto border-b border-[var(--border-subtle)] p-2">
            {status?.files.map((f) => (
              <div
                key={f.path}
                onClick={() => setSelectedPath(f.path)}
                className={`group flex cursor-pointer items-center justify-between gap-2 rounded-lg px-2 py-1.5 ${
                  activeDiff?.path === f.path
                    ? "bg-[var(--accent-soft)] text-[var(--fg-primary)]"
                    : "hover:bg-[var(--bg-card-alt)]"
                }`}
              >
                <span className="min-w-0 flex-1 truncate font-mono-tabular text-[11.5px]">{f.path}</span>
                <div className="flex shrink-0 items-center gap-1.5 font-mono-tabular text-[10.5px]">
                  {f.insertions > 0 && <span className="text-[var(--success)]">+{f.insertions}</span>}
                  {f.deletions > 0 && <span className="text-[var(--danger)]">-{f.deletions}</span>}
                  <button
                    type="button"
                    title={f.staged ? "取消暂存" : "暂存"}
                    onClick={(e) => {
                      e.stopPropagation();
                      void api
                        .stageGitFiles(threadId, [f.path], f.staged)
                        .then(() => refresh())
                        .catch((err) => showToast(err instanceof Error ? err.message : "暂存操作失败"));
                    }}
                    className={`rounded px-1.5 py-0.5 text-[10px] ${
                      f.staged
                        ? "bg-[var(--success-soft)] text-[var(--success)]"
                        : "bg-[var(--bg-card)] text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    {f.staged ? "已暂存" : "暂存"}
                  </button>
                  <button
                    type="button"
                    title="还原工作区修改"
                    onClick={async (e) => {
                      e.stopPropagation();
                      if (await appConfirm(`确定放弃 ${f.path} 的未提交更改？`)) {
                        void api
                          .discardGitFiles(threadId, [f.path])
                          .then(() => refresh())
                          .catch((err) => showToast(err instanceof Error ? err.message : "放弃修改失败"));
                      }
                    }}
                    className="rounded p-0.5 text-[var(--fg-muted)] opacity-75 transition hover:text-[var(--danger)] md:opacity-0 md:group-hover:opacity-100 md:focus:opacity-100"
                  >
                    <Undo2 className="h-3 w-3" />
                  </button>
                </div>
              </div>
            ))}
            {(status?.files.length ?? 0) === 0 && (
              <div className="py-6 text-center text-[var(--fg-muted)]">工作区干净，暂无未提交改动</div>
            )}
          </div>

          <div className="min-h-0 flex-1 overflow-auto bg-[var(--bg-code)]">
            {activeDiff ? (
              <DiffPatchLines patch={activeDiff.patch} />
            ) : (
              <div className="py-10 text-center text-[var(--fg-muted)]">选择上方变更文件查看 Diff</div>
            )}
          </div>
        </div>
      )}

      {/* 2. Branches */}
      {subTab === "branches" && (
        <div className="flex min-h-0 flex-1 flex-col">
          <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] p-2.5">
            <input
              type="text"
              value={newBranchName}
              onChange={(e) => setNewBranchName(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter" && newBranchName.trim()) {
                  void runBusy("新建分支…", async () => {
                    const name = newBranchName.trim();
                    await api.checkoutGitBranch(threadId, name, true);
                    setNewBranchName("");
                    showToast(`已新建并切换到 ${name}`);
                    await Promise.all([refresh(), refreshWorktrees()]);
                  });
                }
              }}
              placeholder="新分支名（如 feat/xxx）"
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
            />
            <button
              type="button"
              disabled={Boolean(busyMsg) || !newBranchName.trim()}
              onClick={() =>
                void runBusy("新建分支…", async () => {
                  const name = newBranchName.trim();
                  await api.checkoutGitBranch(threadId, name, true);
                  setNewBranchName("");
                  showToast(`已新建并切换到 ${name}`);
                  await Promise.all([refresh(), refreshWorktrees()]);
                })
              }
              className="inline-flex shrink-0 items-center gap-1 rounded-xl bg-[var(--accent)] px-2.5 py-1.5 text-[11px] font-medium text-white disabled:opacity-45"
            >
              <Plus className="h-3.5 w-3.5" />
              新建切换
            </button>
          </div>
          <div className="flex-1 space-y-1 overflow-y-auto p-2.5">
            {branches.map((b) => {
              const isCurrent = status?.branch === b;
              const isRemote = isRemoteTrackingBranch(b);
              return (
                <div
                  key={b}
                  className={`flex items-center justify-between gap-2 rounded-xl border px-3 py-2 ${
                    isCurrent
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)]"
                  }`}
                >
                  <div className="flex min-w-0 items-center gap-2">
                    <GitBranch className={`h-3.5 w-3.5 shrink-0 ${isCurrent ? "text-[var(--accent)]" : "text-[var(--fg-muted)]"}`} />
                    <span className="truncate font-mono-tabular font-medium text-[var(--fg-primary)]">{b}</span>
                    {isCurrent && (
                      <span className="shrink-0 rounded-full bg-[var(--accent)]/20 px-1.5 py-px text-[10px] font-medium text-[var(--accent)]">
                        当前
                      </span>
                    )}
                    {!isCurrent && isRemote && (
                      <span className="shrink-0 rounded-full bg-[var(--bg-card-alt)] px-1.5 py-px text-[10px] font-medium text-[var(--fg-muted)]">
                        远端
                      </span>
                    )}
                  </div>
                  {!isCurrent && (
                    <div className="flex shrink-0 items-center gap-1">
                      <button
                        type="button"
                        disabled={Boolean(busyMsg)}
                        onClick={() =>
                          void runBusy("切换分支…", async () => {
                            await api.checkoutGitBranch(threadId, b, false);
                            showToast(`已切换到 ${b}`);
                            await Promise.all([refresh(), refreshWorktrees()]);
                          })
                        }
                        className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
                      >
                        切换
                      </button>
                      {!isRemote && (
                        <button
                          type="button"
                          disabled={Boolean(busyMsg)}
                          title="删除本地分支"
                          onClick={async () => {
                            if (!(await appConfirm(`确认删除本地分支「${b}」？`))) return;
                            void runBusy("删除分支…", async () => {
                              try {
                                await api.deleteGitBranch(threadId, b, false);
                              } catch {
                                if (await appConfirm(`分支「${b}」尚未合并，是否强制删除 (-D)？`)) {
                                  await api.deleteGitBranch(threadId, b, true);
                                } else {
                                  return;
                                }
                              }
                              showToast(`已删除分支 ${b}`);
                              await Promise.all([refresh(), refreshWorktrees()]);
                            });
                          }}
                          className="rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
            {branches.length === 0 && (
              <div className="py-10 text-center text-[var(--fg-muted)]">暂无本地分支</div>
            )}
          </div>
        </div>
      )}

      {/* 3. Stashes */}
      {subTab === "stashes" && (
        <div className="flex min-h-0 flex-1 flex-col">
          <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] p-2.5">
            <input
              type="text"
              value={stashMessage}
              onChange={(e) => setStashMessage(e.target.value)}
              placeholder="Stash 备注（可选，含未追踪文件）…"
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
            />
            <button
              type="button"
              disabled={Boolean(busyMsg) || (status?.files.length ?? 0) === 0}
              onClick={() =>
                void runBusy("暂存 Stash…", async () => {
                  const res = await api.runGitStash(threadId, {
                    action: "push",
                    message: stashMessage.trim() || undefined,
                    includeUntracked: true,
                  });
                  setStashMessage("");
                  if (res.stashes) setStashes(res.stashes);
                  showToast("已将工作区改动收入 Stash");
                  await refresh();
                })
              }
              className="inline-flex shrink-0 items-center gap-1 rounded-xl bg-[var(--accent)] px-2.5 py-1.5 text-[11px] font-medium text-white disabled:opacity-45"
            >
              <Archive className="h-3.5 w-3.5" />
              存入 Stash
            </button>
          </div>
          <div className="flex-1 space-y-1.5 overflow-y-auto p-2.5">
            {stashes.map((s) => (
              <div
                key={s.ref}
                className="space-y-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-2.5"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-mono-tabular text-[11px] font-semibold text-[var(--accent)]">{s.ref}</span>
                  <span className="text-[10.5px] text-[var(--fg-muted)]">{s.relativeTime}</span>
                </div>
                <div className="text-[11.5px] text-[var(--fg-primary)]">{s.summary}</div>
                <div className="flex items-center gap-1.5 pt-0.5">
                  <button
                    type="button"
                    disabled={Boolean(busyMsg)}
                    onClick={() =>
                      void runBusy("恢复 Stash…", async () => {
                        const res = await api.runGitStash(threadId, { action: "pop", stashRef: s.ref });
                        if (res.stashes) setStashes(res.stashes);
                        showToast(`已 Pop ${s.ref}`);
                        await refresh();
                      })
                    }
                    className="rounded-lg bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--accent)]"
                  >
                    Pop
                  </button>
                  <button
                    type="button"
                    disabled={Boolean(busyMsg)}
                    onClick={() =>
                      void runBusy("应用 Stash…", async () => {
                        const res = await api.runGitStash(threadId, { action: "apply", stashRef: s.ref });
                        if (res.stashes) setStashes(res.stashes);
                        showToast(`已 Apply ${s.ref}`);
                        await refresh();
                      })
                    }
                    className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  >
                    Apply
                  </button>
                  <button
                    type="button"
                    disabled={Boolean(busyMsg)}
                    onClick={async () => {
                      if (!(await appConfirm(`确认永久丢弃 ${s.ref}？`))) return;
                      void runBusy("丢弃 Stash…", async () => {
                        const res = await api.runGitStash(threadId, { action: "drop", stashRef: s.ref });
                        if (res.stashes) setStashes(res.stashes);
                        showToast(`已丢弃 ${s.ref}`);
                      });
                    }}
                    className="ml-auto rounded-lg p-1 text-[var(--fg-muted)] hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            ))}
            {stashes.length === 0 && (
              <div className="py-10 text-center text-[var(--fg-muted)]">暂无 Stash 记录</div>
            )}
          </div>
        </div>
      )}

      {/* 4. Commit Log + Expandable Diff + Undo/Revert */}
      {subTab === "log" && (
        <div className="flex min-h-0 flex-1 flex-col">
          {commits.length > 0 && (
            <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-3 py-1.5 text-[11px] text-[var(--fg-muted)]">
              <span>点击任意提交展开文件 Diff</span>
              <button
                type="button"
                disabled={Boolean(busyMsg)}
                onClick={async () => {
                  if (!(await appConfirm("确认撤销最近一次本地提交（改动将保留在工作区）？"))) return;
                  void runBusy("撤销提交…", async () => {
                    await api.undoLastGitCommit(threadId);
                    showToast("已撤销最近一次本地提交");
                    await refresh();
                  });
                }}
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[var(--fg-secondary)] hover:border-[var(--warning)]/40 hover:text-[var(--warning)]"
              >
                <Undo2 className="h-3 w-3" />
                撤销上次提交
              </button>
            </div>
          )}
          <div className="flex-1 space-y-1.5 overflow-y-auto p-2.5">
            {commits.map((c) => {
              const expanded = expandedCommitHash === c.hash;
              const detail = commitDiffsByHash[c.hash];
              return (
                <div
                  key={c.hash}
                  className="overflow-hidden rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]"
                >
                  <button
                    type="button"
                    onClick={() => void handleToggleCommitDiff(c.hash)}
                    className="w-full p-2.5 text-left transition hover:bg-[var(--bg-card-alt)]/50"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="inline-flex items-center gap-1 font-mono-tabular text-[11px] font-semibold text-[var(--accent)]">
                        {expanded ? <ChevronDown className="h-3 w-3" /> : <ChevronRight className="h-3 w-3" />}
                        <GitCommitHorizontal className="h-3.5 w-3.5" />
                        {c.shortHash}
                      </span>
                      <span className="text-[10.5px] text-[var(--fg-muted)]">{formatRelativeTime(c.authoredAt)}</span>
                    </div>
                    <div className="mt-1 font-medium text-[var(--fg-primary)]">{c.subject}</div>
                    <div className="mt-1 flex items-center justify-between text-[10.5px] text-[var(--fg-muted)]">
                      <span>{c.authorName}</span>
                      <span className="font-mono-tabular">
                        {c.filesChanged} 文件 · <span className="text-[var(--success)]">+{c.additions}</span>{" "}
                        <span className="text-[var(--danger)]">-{c.deletions}</span>
                      </span>
                    </div>
                  </button>
                  {expanded && (
                    <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]/70">
                      <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-2.5 py-1.5 text-[11px]">
                        <span className="text-[var(--fg-muted)]">
                          {detail ? `${detail.files.length} 个变更文件` : "正在加载 Diff…"}
                        </span>
                        <button
                          type="button"
                          disabled={Boolean(busyMsg)}
                          onClick={async () => {
                            if (!(await appConfirm(`确认创建一条 Revert 提交以回滚 ${c.shortHash}？`))) return;
                            void runBusy("Revert 中…", async () => {
                              await api.revertGitCommit(threadId, c.hash);
                              showToast(`已 Revert ${c.shortHash}`);
                              await refresh();
                            });
                          }}
                          className="inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--warning)]"
                        >
                          <RotateCcw className="h-3 w-3" />
                          Revert
                        </button>
                      </div>
                      {loadingCommitHash === c.hash ? (
                        <div className="flex items-center justify-center py-6 text-[var(--fg-muted)]">
                          <Loader2 className="mr-1.5 h-3.5 w-3.5 animate-spin" />
                          读取提交 Diff…
                        </div>
                      ) : detail ? (
                        <div className="max-h-72 space-y-2 overflow-y-auto p-2">
                          {detail.files.map((f) => (
                            <div
                              key={f.path}
                              className="overflow-hidden rounded-lg border border-[var(--border-subtle)]"
                            >
                              <div className="flex items-center justify-between bg-[var(--bg-card)] px-2.5 py-1 font-mono-tabular text-[11px]">
                                <span className="truncate text-[var(--fg-primary)]">{f.path}</span>
                                <span className="shrink-0">
                                  <span className="text-[var(--success)]">+{f.insertions}</span>{" "}
                                  <span className="text-[var(--danger)]">-{f.deletions}</span>
                                </span>
                              </div>
                              <DiffPatchLines patch={f.patch} />
                            </div>
                          ))}
                        </div>
                      ) : null}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* 5. Worktrees */}
      {subTab === "worktrees" && (
        <div className="flex min-h-0 flex-1 flex-col">
          <div className="flex items-center gap-1.5 border-b border-[var(--border-subtle)] p-2.5">
            <input
              type="text"
              value={newWtBranch}
              onChange={(e) => setNewWtBranch(e.target.value)}
              placeholder="新分支名（留空自动）"
              className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
            />
            <button
              type="button"
              disabled={Boolean(busyMsg)}
              onClick={() =>
                void runBusy("创建 Worktree…", async () => {
                  const res = await api.createGitWorktree(threadId, {
                    branchName: newWtBranch.trim() || undefined,
                  });
                  setNewWtBranch("");
                  showToast(`已创建 Worktree (${res.branch || "完成"})`);
                  await Promise.all([refresh(), refreshWorktrees()]);
                })
              }
              className="inline-flex shrink-0 items-center gap-1 rounded-xl bg-[var(--accent)] px-2.5 py-1.5 text-[11px] font-medium text-white disabled:opacity-45"
            >
              <Plus className="h-3.5 w-3.5" />
              新建 WT
            </button>
          </div>
          <div className="flex-1 space-y-2 overflow-y-auto p-2.5">
            {(worktreesRes?.worktrees ?? []).map((wt) => (
              <div
                key={wt.path}
                className={`space-y-1.5 rounded-xl border p-2.5 ${
                  wt.isCurrent
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)]"
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <div className="flex min-w-0 items-center gap-1.5">
                    <FolderGit2 className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                    <span className="truncate font-mono-tabular font-semibold text-[var(--fg-primary)]">
                      {wt.branch || wt.head.slice(0, 7)}
                    </span>
                    {wt.isMain && (
                      <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-px text-[10px] text-[var(--fg-secondary)]">
                        主仓
                      </span>
                    )}
                    {wt.isCurrent && (
                      <span className="rounded bg-[var(--accent)]/20 px-1.5 py-px text-[10px] font-medium text-[var(--accent)]">
                        当前
                      </span>
                    )}
                    {wt.dirtyCount > 0 && (
                      <span className="rounded bg-[var(--warning-soft)] px-1.5 py-px font-mono-tabular text-[10px] text-[var(--warning)]">
                        {wt.dirtyCount} 改动
                      </span>
                    )}
                  </div>
                </div>
                <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]" title={wt.path}>
                  {wt.path}
                </div>
                {wt.threadTitle && (
                  <div className="truncate text-[10.5px] text-[var(--fg-secondary)]">
                    关联会话：{wt.threadTitle}
                    {wt.linkedThreadCount > 1 ? ` 等 ${wt.linkedThreadCount} 个` : ""}
                  </div>
                )}
                {!wt.isMain && (
                  <div className="flex items-center gap-1.5 pt-0.5">
                    {wt.branch && (
                      <button
                        type="button"
                        disabled={Boolean(busyMsg)}
                        onClick={async () => {
                          if (!(await appConfirm(`确认将分支「${wt.branch}」合并回主分支？`))) return;
                          void runBusy("合并 Worktree…", async () => {
                            await api.mergeGitWorktree(threadId, wt.branch!);
                            showToast(`已合并分支 ${wt.branch}`);
                            await Promise.all([refresh(), refreshWorktrees()]);
                          });
                        }}
                        className="inline-flex items-center gap-1 rounded-lg bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--accent)]"
                      >
                        <GitMerge className="h-3 w-3" />
                        合并回主分支
                      </button>
                    )}
                    <button
                      type="button"
                      disabled={Boolean(busyMsg)}
                      onClick={async () => {
                        const warn =
                          wt.dirtyCount > 0
                            ? `该 Worktree 仍有 ${wt.dirtyCount} 个未提交改动，确认强制移除？`
                            : `确认移除 Worktree「${wt.branch || wt.path}」？`;
                        if (!(await appConfirm(warn))) return;
                        void runBusy("移除 Worktree…", async () => {
                          await api.removeGitWorktree(threadId, {
                            worktreePath: wt.path,
                            force: wt.dirtyCount > 0,
                            deleteBranch: false,
                            branchName: wt.branch,
                          });
                          showToast(`已移除 Worktree ${wt.branch || ""}`);
                          await Promise.all([refresh(), refreshWorktrees()]);
                        });
                      }}
                      className="ml-auto inline-flex items-center gap-1 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)] hover:border-[var(--danger)]/40 hover:text-[var(--danger)]"
                    >
                      <Trash2 className="h-3 w-3" />
                      移除
                    </button>
                  </div>
                )}
              </div>
            ))}
            {(worktreesRes?.worktrees.length ?? 0) === 0 && (
              <div className="py-10 text-center text-[var(--fg-muted)]">暂无 Worktree</div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
