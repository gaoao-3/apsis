import { useEffect, useMemo, useState, type ReactNode } from "react";
import {
  Archive,
  ChevronDown,
  ChevronRight,
  Download,
  FolderGit2,
  FolderPlus,
  GitBranch,
  Pin,
  Plus,
  Search,
  Sparkles,
  Trash2,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { formatElapsed, formatRelativeTime } from "../lib/format";
import type { ChannelRecord, ModelDescriptor, ProjectRecord, ThreadSummary } from "../types/api";

type InboxFilter = "all" | "running" | "attention" | "archived";

interface SidebarProps {
  api: ApsisApiClient;
  hostname: string;
  projects: ProjectRecord[];
  threads: ThreadSummary[];
  archivedThreads: ThreadSummary[];
  channels: ChannelRecord[];
  models: ModelDescriptor[];
  activeThreadId: string | null;
  mobileOpen?: boolean;
  onCloseMobile?: () => void;
  mobileFooter?: ReactNode;
  onSelectThread: (threadId: string) => void;
  onGoHome: () => void;
  onOpenImport?: () => void;
  onThreadCreated: (thread: ThreadSummary) => void;
  onRefreshBootstrap: (includeArchived?: boolean) => void;
  onPatchThread: (threadId: string, patch: { pinned?: boolean; archived?: boolean }) => Promise<void>;
  onDeleteThread: (threadId: string) => Promise<void>;
}

export function Sidebar({
  api,
  hostname,
  projects,
  threads,
  archivedThreads,
  channels,
  models,
  activeThreadId,
  mobileOpen = false,
  onCloseMobile,
  mobileFooter,
  onSelectThread,
  onGoHome,
  onOpenImport,
  onThreadCreated,
  onRefreshBootstrap,
  onPatchThread,
  onDeleteThread,
}: SidebarProps) {
  const [filter, setFilter] = useState<InboxFilter>("all");
  const [search, setSearch] = useState("");
  const [collapsedProjects, setCollapsedProjects] = useState<Record<string, boolean>>({});
  const [nowMs, setNowMs] = useState(() => Date.now());
  const [newThreadProjectId, setNewThreadProjectId] = useState<string | null | undefined>(undefined);
  const [showAddProject, setShowAddProject] = useState(false);

  const hasRunning = useMemo(() => threads.some((t) => t.status === "running"), [threads]);
  useEffect(() => {
    if (!hasRunning) return;
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [hasRunning]);

  useEffect(() => {
    if (filter === "archived") {
      onRefreshBootstrap(true);
    }
  }, [filter, onRefreshBootstrap]);

  const counts = useMemo(() => {
    let running = 0;
    let attention = 0;
    for (const t of threads) {
      if (t.status === "running") running += 1;
      if (t.pendingRequest || t.status === "waiting" || t.status === "error") attention += 1;
    }
    return { all: threads.length, running, attention, archived: archivedThreads.length };
  }, [threads, archivedThreads]);

  const visibleThreads = useMemo(() => {
    const base = filter === "archived" ? archivedThreads : threads;
    const q = search.trim().toLowerCase();
    return base.filter((t) => {
      if (filter === "running" && t.status !== "running") return false;
      if (filter === "attention" && !(t.pendingRequest || t.status === "waiting" || t.status === "error")) {
        return false;
      }
      if (!q) return true;
      return (
        t.title.toLowerCase().includes(q) ||
        (t.projectName || "").toLowerCase().includes(q) ||
        (t.branch || "").toLowerCase().includes(q) ||
        (t.modelId || "").toLowerCase().includes(q)
      );
    });
  }, [filter, threads, archivedThreads, search]);

  const grouped = useMemo(() => {
    const byProject = new Map<string, ThreadSummary[]>();
    const ungrouped: ThreadSummary[] = [];
    for (const t of visibleThreads) {
      if (t.projectId) {
        const list = byProject.get(t.projectId) ?? [];
        list.push(t);
        byProject.set(t.projectId, list);
      } else {
        ungrouped.push(t);
      }
    }
    const sortFn = (a: ThreadSummary, b: ThreadSummary) => {
      if (a.pinnedAt && !b.pinnedAt) return -1;
      if (!a.pinnedAt && b.pinnedAt) return 1;
      return Date.parse(b.updatedAt) - Date.parse(a.updatedAt);
    };
    for (const list of byProject.values()) list.sort(sortFn);
    ungrouped.sort(sortFn);
    return { byProject, ungrouped };
  }, [visibleThreads]);

  const renderThreadRow = (t: ThreadSummary) => {
    const active = t.id === activeThreadId;
    const isArchived = Boolean(t.archivedAt);
    return (
      <div
        key={t.id}
        onClick={() => {
          onSelectThread(t.id);
          onCloseMobile?.();
        }}
        className={`group relative flex cursor-pointer items-center gap-2 rounded-xl px-2.5 py-2.5 text-left transition md:py-2 ${
          active
            ? "bg-[var(--accent-soft)] text-[var(--fg-primary)] ring-1 ring-[var(--accent-border)]"
            : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)]/80 hover:text-[var(--fg-primary)]"
        }`}
      >
        <span
          className={`h-2 w-2 shrink-0 rounded-full ${
            t.pendingRequest
              ? "bg-[var(--warning)] living-dot"
              : t.status === "running"
                ? "bg-[var(--accent)] living-dot"
                : t.status === "error"
                  ? "bg-[var(--danger)]"
                  : active
                    ? "bg-[var(--accent)]"
                    : "bg-[var(--fg-muted)]/45"
          }`}
        />

        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-1.5">
            {t.pinnedAt && <Pin className="h-3 w-3 shrink-0 text-[var(--accent)]" />}
            <span className="truncate text-[13px] font-medium leading-tight">
              {t.title || "未命名会话"}
            </span>
          </div>
          <div className="mt-0.5 flex items-center gap-1.5 text-[11px] text-[var(--fg-muted)]">
            <span className="uppercase tracking-wide text-[10px]">{t.engine}</span>
            {t.worktreePath && (
              <span className="rounded bg-[var(--bg-card)] px-1 py-px font-mono-tabular text-[9.5px] text-[var(--accent)]">
                WT
              </span>
            )}
            {t.branch && <span className="truncate max-w-[92px] font-mono-tabular">{t.branch}</span>}
          </div>
        </div>

        <div className="flex shrink-0 flex-col items-end">
          {t.pendingRequest ? (
            <span className="rounded-md bg-[var(--warning-soft)] px-1.5 py-0.5 text-[10px] font-semibold text-[var(--warning)]">
              审批
            </span>
          ) : t.status === "running" ? (
            <span className="font-mono-tabular text-[11px] font-medium text-[var(--accent)]">
              {formatElapsed(t.runningStartedAt || t.updatedAt, nowMs)}
            </span>
          ) : (
            <span className="text-[10.5px] text-[var(--fg-muted)] group-hover:hidden">
              {formatRelativeTime(t.updatedAt)}
            </span>
          )}

          <div
            className={`items-center gap-0.5 ${active ? "flex md:hidden md:group-hover:flex" : "hidden group-hover:flex"}`}
            onClick={(e) => e.stopPropagation()}
          >
            {!isArchived && (
              <button
                type="button"
                title={t.pinnedAt ? "取消置顶" : "置顶"}
                onClick={() => void onPatchThread(t.id, { pinned: !t.pinnedAt })}
                className="rounded p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
              >
                <Pin className="h-3 w-3" />
              </button>
            )}
            <button
              type="button"
              title={isArchived ? "恢复会话" : "归档会话"}
              onClick={() => void onPatchThread(t.id, { archived: !isArchived })}
              className="rounded p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
            >
              <Archive className="h-3 w-3" />
            </button>
            <button
              type="button"
              title="删除会话"
              onClick={() => {
                if (window.confirm(`确认删除会话「${t.title || "未命名会话"}」？`)) {
                  void onDeleteThread(t.id);
                }
              }}
              className="rounded p-1 text-[var(--fg-muted)] hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
            >
              <Trash2 className="h-3 w-3" />
            </button>
          </div>
        </div>
      </div>
    );
  };

  const sidebarContent = (
    <aside className="flex h-full w-full flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] md:w-[280px]">
      <div className="flex items-center justify-between px-3.5 pt-3.5 pb-2.5">
        <button
          type="button"
          onClick={() => {
            onGoHome();
            onCloseMobile?.();
          }}
          className="flex min-w-0 items-center gap-2 rounded-xl px-1.5 py-1 text-left transition hover:bg-[var(--bg-card-alt)]"
        >
          <img src="/apsis-icon.svg" alt="Apsis" className="h-5 w-5 shrink-0" />
          <div className="min-w-0">
            <div className="truncate text-sm font-semibold tracking-tight text-[var(--fg-primary)]">Apsis</div>
            <div className="truncate text-[10.5px] font-mono-tabular text-[var(--fg-muted)]">{hostname || "宿主机"}</div>
          </div>
        </button>

        <div className="flex items-center gap-1">
          {onOpenImport && (
            <button
              type="button"
              title="接力导入电脑端外部会话"
              onClick={onOpenImport}
              className="rounded-lg p-1.5 text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--accent)]"
            >
              <Download className="h-4 w-4" />
            </button>
          )}
          <button
            type="button"
            title="添加项目工作区"
            onClick={() => setShowAddProject(true)}
            className="rounded-lg p-1.5 text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <FolderPlus className="h-4 w-4" />
          </button>
          <button
            type="button"
            title="新建会话"
            onClick={() => setNewThreadProjectId(projects[0]?.id ?? null)}
            className="inline-flex items-center gap-1 rounded-lg bg-[var(--accent-soft)] px-2 py-1 text-xs font-medium text-[var(--accent)] transition hover:brightness-110"
          >
            <Plus className="h-3.5 w-3.5" />
            新对话
          </button>
          {onCloseMobile && (
            <button
              type="button"
              title="关闭侧边栏"
              onClick={onCloseMobile}
              className="rounded-lg p-1.5 text-[var(--fg-muted)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)] md:hidden"
            >
              <X className="h-4 w-4" />
            </button>
          )}
        </div>
      </div>

      <div className="px-3 pb-2">
        <div className="relative">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="筛选会话 / 分支 / 模型…"
            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pr-7 pl-8 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] outline-none transition focus:border-[var(--accent-border)]"
          />
          {search && (
            <button
              type="button"
              onClick={() => setSearch("")}
              className="absolute top-1/2 right-2 -translate-y-1/2 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
            >
              <X className="h-3 w-3" />
            </button>
          )}
        </div>

        <div className="mt-2 flex items-center gap-1">
          {(
            [
              ["all", "全部", counts.all],
              ["running", "运行中", counts.running],
              ["attention", "待处理", counts.attention],
              ["archived", "归档", counts.archived],
            ] as const
          ).map(([key, label, count]) => (
            <button
              key={key}
              type="button"
              onClick={() => setFilter(key)}
              className={`flex-1 rounded-lg px-1.5 py-1 text-[11px] font-medium transition ${
                filter === key
                  ? "bg-[var(--bg-card-alt)] text-[var(--fg-primary)] ring-1 ring-[var(--border-strong)]"
                  : "text-[var(--fg-muted)] hover:text-[var(--fg-secondary)]"
              }`}
            >
              {label}
              {count > 0 && <span className="ml-1 font-mono-tabular text-[10px] opacity-75">{count}</span>}
            </button>
          ))}
        </div>
      </div>

      <div className="flex-1 space-y-3 overflow-y-auto px-2.5 py-1.5">
        {projects.map((proj) => {
          const list = grouped.byProject.get(proj.id) ?? [];
          if (search.trim() && list.length === 0) return null;
          const collapsed = Boolean(collapsedProjects[proj.id]);
          return (
            <div key={proj.id} className="space-y-0.5">
              <div className="group flex items-center justify-between rounded-lg px-1.5 py-1 text-xs font-medium text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)]/50">
                <button
                  type="button"
                  onClick={() =>
                    setCollapsedProjects((prev) => ({ ...prev, [proj.id]: !prev[proj.id] }))
                  }
                  className="flex min-w-0 flex-1 items-center gap-1.5 text-left"
                >
                  {collapsed ? (
                    <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
                  ) : (
                    <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
                  )}
                  {proj.hasFavicon ? (
                    <img
                      src={api.urlFor(`/api/projects/${encodeURIComponent(proj.id)}/favicon`, true)}
                      alt=""
                      className="h-4 w-4 shrink-0 rounded"
                    />
                  ) : (
                    <FolderGit2 className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                  )}
                  <span className="truncate">{proj.name}</span>
                  <span className="font-mono-tabular text-[10px] text-[var(--fg-muted)]">{list.length}</span>
                </button>
                <button
                  type="button"
                  title={`在 ${proj.name} 中新建会话`}
                  onClick={() => setNewThreadProjectId(proj.id)}
                  className="rounded p-0.5 text-[var(--fg-muted)] opacity-0 transition group-hover:opacity-100 hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
                >
                  <Plus className="h-3.5 w-3.5" />
                </button>
              </div>
              {!collapsed && (
                <div className="space-y-0.5 pl-1">
                  {list.length > 0 ? (
                    list.map(renderThreadRow)
                  ) : (
                    <div className="px-3 py-1 text-[11px] text-[var(--fg-muted)]">暂无会话</div>
                  )}
                </div>
              )}
            </div>
          );
        })}

        {grouped.ungrouped.length > 0 && (
          <div className="space-y-0.5">
            <div className="px-2 py-1 text-[11px] font-medium text-[var(--fg-muted)]">其他会话</div>
            {grouped.ungrouped.map(renderThreadRow)}
          </div>
        )}

        {visibleThreads.length === 0 && (
          <div className="px-4 py-10 text-center text-xs text-[var(--fg-muted)]">
            {search ? "没有匹配的会话" : "当前筛选下暂无会话"}
          </div>
        )}
      </div>

      {mobileFooter && (
        <div className="shrink-0 border-t border-[var(--border-subtle)] px-3 py-2.5 md:hidden">
          {mobileFooter}
        </div>
      )}
    </aside>
  );

  return (
    <>
      {/* Desktop Static Sidebar */}
      <div className="hidden h-full shrink-0 md:flex">{sidebarContent}</div>

      {/* Mobile Slide-Over Drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 flex md:hidden">
          <div
            className="fixed inset-0 bg-black/55 backdrop-blur-xs"
            onClick={onCloseMobile}
          />
          <div className="animate-slide-in-left safe-top safe-bottom relative z-10 flex h-dvh w-[min(86vw,320px)] max-w-full bg-[var(--bg-shell)] shadow-2xl">
            {sidebarContent}
          </div>
        </div>
      )}

      {newThreadProjectId !== undefined && (
        <NewThreadModal
          api={api}
          projects={projects}
          channels={channels}
          models={models}
          initialProjectId={newThreadProjectId}
          onClose={() => setNewThreadProjectId(undefined)}
          onCreated={(thread) => {
            setNewThreadProjectId(undefined);
            onCloseMobile?.();
            onThreadCreated(thread);
          }}
        />
      )}

      {showAddProject && (
        <AddProjectModal
          api={api}
          onClose={() => setShowAddProject(false)}
          onAdded={() => {
            setShowAddProject(false);
            onRefreshBootstrap(filter === "archived");
          }}
        />
      )}
    </>
  );
}

function NewThreadModal({
  api,
  projects,
  channels,
  models,
  initialProjectId,
  onClose,
  onCreated,
}: {
  api: ApsisApiClient;
  projects: ProjectRecord[];
  channels: ChannelRecord[];
  models: ModelDescriptor[];
  initialProjectId: string | null;
  onClose: () => void;
  onCreated: (thread: ThreadSummary) => void;
}) {
  const defaultChannel = channels.find((c) => c.enabled && c.isDefault) || channels.find((c) => c.enabled) || channels[0];
  const [projectId, setProjectId] = useState(initialProjectId || projects[0]?.id || "");
  const [channelId, setChannelId] = useState(defaultChannel?.id || "");
  const [title, setTitle] = useState("");
  const [createWorktree, setCreateWorktree] = useState(false);
  const [baseRef, setBaseRef] = useState("");
  const [branches, setBranches] = useState<string[]>([]);
  const [isRepo, setIsRepo] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!projectId) return;
    api
      .getProjectWorktreeOptions(projectId)
      .then((res) => {
        setIsRepo(res.isRepo);
        setBranches(res.branches);
        setBaseRef(res.currentBranch || res.branches[0] || "");
      })
      .catch(() => {
        setIsRepo(false);
        setBranches([]);
      });
  }, [api, projectId]);

  const selectedChannel = channels.find((c) => c.id === channelId);

  async function handleCreate() {
    setBusy(true);
    setError(null);
    try {
      const res = await api.createThread({
        projectId: projectId || null,
        title: title.trim() || undefined,
        engine: selectedChannel?.driver || "pi",
        channelId: selectedChannel?.id || null,
        provider: selectedChannel?.config.defaultProvider ?? models[0]?.provider ?? null,
        modelId: selectedChannel?.config.defaultModelId ?? models[0]?.id ?? null,
        createWorktree: isRepo && createWorktree,
        baseRef: isRepo && createWorktree && baseRef ? baseRef : null,
      });
      onCreated(res.thread);
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建会话失败");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs" onClick={onClose}>
      <div
        className="luminous-glass animate-bloom w-full max-w-md rounded-2xl p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-4 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Sparkles className="h-4 w-4 text-[var(--accent)]" />
            <h2 className="text-sm font-semibold">新建会话</h2>
          </div>
          <button type="button" onClick={onClose} className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]">
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="space-y-3 text-xs">
          <label className="block space-y-1">
            <span className="text-[var(--fg-secondary)]">项目工作区</span>
            <select
              value={projectId}
              onChange={(e) => setProjectId(e.target.value)}
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-sm text-[var(--fg-primary)] outline-none"
            >
              {projects.length === 0 && <option value="">宿主机默认目录</option>}
              {projects.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name} — {p.rootPath}
                </option>
              ))}
            </select>
          </label>

          <label className="block space-y-1">
            <span className="text-[var(--fg-secondary)]">智能体渠道 / 引擎</span>
            <select
              value={channelId}
              onChange={(e) => setChannelId(e.target.value)}
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-sm text-[var(--fg-primary)] outline-none"
            >
              {channels.filter((c) => c.enabled).map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name} ({c.driver}{c.config.transport === "hub" ? " · Hub" : ""})
                </option>
              ))}
            </select>
          </label>

          <label className="block space-y-1">
            <span className="text-[var(--fg-secondary)]">会话标题（可选）</span>
            <input
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="留空将在首轮对话后自动命名"
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-sm text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
            />
          </label>

          {isRepo && (
            <div className="space-y-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/60 p-3">
              <label className="flex cursor-pointer items-center gap-2 text-[var(--fg-primary)]">
                <input
                  type="checkbox"
                  checked={createWorktree}
                  onChange={(e) => setCreateWorktree(e.target.checked)}
                  className="accent-[var(--accent)]"
                />
                <GitBranch className="h-3.5 w-3.5 text-[var(--accent)]" />
                <span>为本会话创建独立 Git Worktree 沙盒</span>
              </label>
              {createWorktree && branches.length > 0 && (
                <select
                  value={baseRef}
                  onChange={(e) => setBaseRef(e.target.value)}
                  className="w-full rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
                >
                  {branches.map((b) => (
                    <option key={b} value={b}>
                      基线分支: {b}
                    </option>
                  ))}
                </select>
              )}
            </div>
          )}

          {error && <div className="rounded-lg bg-[var(--danger-soft)] px-3 py-2 text-[var(--danger)]">{error}</div>}

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={onClose}
              className="rounded-xl border border-[var(--border-subtle)] px-3.5 py-2 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              取消
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={() => void handleCreate()}
              className="rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
            >
              {busy ? "创建中…" : "创建并进入"}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}

function AddProjectModal({
  api,
  onClose,
  onAdded,
}: {
  api: ApsisApiClient;
  onClose: () => void;
  onAdded: () => void;
}) {
  const [currentPath, setCurrentPath] = useState("");
  const [parentPath, setParentPath] = useState<string | null>(null);
  const [entries, setEntries] = useState<Array<{ name: string; fullPath: string; isGitRepo: boolean }>>([]);
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    void loadDir("");
  }, []);

  async function loadDir(target: string) {
    try {
      const res = await api.browseHostFolders(target);
      setCurrentPath(res.currentPath);
      setParentPath(res.parentPath);
      setEntries(res.entries);
    } catch (err) {
      setError(err instanceof Error ? err.message : "浏览目录失败");
    }
  }

  async function handleAdd() {
    if (!currentPath.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await api.createProject({ rootPath: currentPath.trim(), name: name.trim() || undefined });
      onAdded();
    } catch (err) {
      setError(err instanceof Error ? err.message : "添加项目失败");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs" onClick={onClose}>
      <div
        className="luminous-glass animate-bloom w-full max-w-lg rounded-2xl p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-sm font-semibold">添加宿主机项目目录</h2>
          <button type="button" onClick={onClose} className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]">
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="space-y-3 text-xs">
          <div className="flex gap-2">
            <input
              type="text"
              value={currentPath}
              onChange={(e) => setCurrentPath(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter") void loadDir(currentPath);
              }}
              className="flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
            />
            {parentPath && (
              <button
                type="button"
                onClick={() => void loadDir(parentPath)}
                className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-3 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
              >
                上级
              </button>
            )}
          </div>

          <div className="max-h-52 overflow-y-auto rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5">
            {entries.map((entry) => (
              <button
                key={entry.fullPath}
                type="button"
                onClick={() => void loadDir(entry.fullPath)}
                className="flex w-full items-center justify-between rounded-lg px-2.5 py-1.5 text-left hover:bg-[var(--bg-card-alt)]"
              >
                <span className="truncate text-[var(--fg-primary)]">{entry.name}</span>
                {entry.isGitRepo && (
                  <span className="rounded bg-[var(--accent-soft)] px-1.5 py-0.5 text-[10px] text-[var(--accent)]">
                    Git
                  </span>
                )}
              </button>
            ))}
            {entries.length === 0 && (
              <div className="py-6 text-center text-[var(--fg-muted)]">无子目录</div>
            )}
          </div>

          <input
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="自定义显示名称（留空默认文件夹名）"
            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
          />

          {error && <div className="rounded-lg bg-[var(--danger-soft)] px-3 py-2 text-[var(--danger)]">{error}</div>}

          <div className="flex justify-end gap-2">
            <button type="button" onClick={onClose} className="rounded-xl border border-[var(--border-subtle)] px-3.5 py-2 text-[var(--fg-secondary)]">
              取消
            </button>
            <button
              type="button"
              disabled={busy || !currentPath.trim()}
              onClick={() => void handleAdd()}
              className="rounded-xl bg-[var(--accent)] px-4 py-2 font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
            >
              {busy ? "添加中…" : "添加当前目录"}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
