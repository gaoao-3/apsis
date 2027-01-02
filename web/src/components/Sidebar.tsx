import { memo, useEffect, useMemo, useState, type ReactNode } from "react";
import {
  Archive,
  ArrowRightLeft,
  ChevronDown,
  ChevronRight,
  Download,
  FolderGit2,
  FolderPlus,
  GitBranch,
  Pin,
  Plus,
  Search,
  Server,
  SlidersHorizontal,
  Sparkles,
  Trash2,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { appConfirm } from "./AppDialog";
import {
  computeFleetSummary,
  displayHostName,
  isThreadAttention,
  isThreadRunning,
  isThreadSwarmAlert,
  type EnvironmentRuntimeState,
  type SavedEnvironmentHost,
} from "../lib/environments";
import { formatElapsed, formatRelativeTime } from "../lib/format";
import { getSummaryTotalWorkers } from "../lib/swarm";
import type { ChannelRecord, ModelDescriptor, ProjectRecord, ThreadSummary } from "../types/api";

type InboxFilter = "all" | "running" | "attention" | "archived";

interface SidebarProps {
  environments: SavedEnvironmentHost[];
  runtimeByEnv: Record<string, EnvironmentRuntimeState>;
  apiByEnv: Record<string, ApsisApiClient>;
  activeEnvId: string;
  scopeEnvId: string | "all";
  activeThreadEnvId: string | null;
  activeThreadId: string | null;
  mobileOpen?: boolean;
  onCloseMobile?: () => void;
  mobileFooter?: ReactNode;
  onChangeScopeEnv: (scope: string | "all") => void;
  onOpenAddHost: () => void;
  onOpenManageHosts: () => void;
  onSelectThread: (envId: string, threadId: string) => void;
  onGoHome: () => void;
  onOpenImport?: () => void;
  onThreadCreated: (envId: string, thread: ThreadSummary) => void;
  onRefreshBootstrap: (envId?: string, includeArchived?: boolean) => void;
  onPatchThread: (
    envId: string,
    threadId: string,
    patch: { pinned?: boolean; archived?: boolean },
  ) => Promise<void>;
  onDeleteThread: (envId: string, threadId: string) => Promise<void>;
  onOpenHandoff?: (envId: string, thread: ThreadSummary) => void;
}

interface EnvThreadGroups {
  host: SavedEnvironmentHost;
  runtime: EnvironmentRuntimeState | undefined;
  api: ApsisApiClient | undefined;
  projects: ProjectRecord[];
  byProject: Map<string, ThreadSummary[]>;
  ungrouped: ThreadSummary[];
  visibleCount: number;
}

const faviconBlobCache = new Map<string, string>();

const ElapsedTicker = memo(function ElapsedTicker({ sinceIso }: { sinceIso: string }) {
  const [nowMs, setNowMs] = useState(() => Date.now());
  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, []);
  return (
    <span className="font-mono-tabular text-[11px] font-medium text-[var(--accent)]">
      {formatElapsed(sinceIso, nowMs)}
    </span>
  );
});

const ProjectFavicon = memo(function ProjectFavicon({
  api,
  projectId,
}: {
  api: ApsisApiClient;
  projectId: string;
}) {
  const cacheKey = `${api.getBaseUrl()}|${projectId}`;
  const [src, setSrc] = useState<string | null>(() => faviconBlobCache.get(cacheKey) ?? null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (faviconBlobCache.has(cacheKey)) {
      setSrc(faviconBlobCache.get(cacheKey) ?? null);
      return;
    }
    const ctrl = new AbortController();
    let active = true;
    api
      .fetchProjectFaviconBlob(projectId, ctrl.signal)
      .then(({ blob }) => {
        if (!active) return;
        const url = URL.createObjectURL(blob);
        faviconBlobCache.set(cacheKey, url);
        setSrc(url);
      })
      .catch(() => {
        if (active) setFailed(true);
      });
    return () => {
      active = false;
      ctrl.abort();
    };
  }, [api, projectId, cacheKey]);

  if (failed || !src) {
    return <FolderGit2 className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />;
  }
  return <img src={src} alt="" className="h-4 w-4 shrink-0 rounded" />;
});

export function Sidebar({
  environments,
  runtimeByEnv,
  apiByEnv,
  activeEnvId,
  scopeEnvId,
  activeThreadEnvId,
  activeThreadId,
  mobileOpen = false,
  onCloseMobile,
  mobileFooter,
  onChangeScopeEnv,
  onOpenAddHost,
  onOpenManageHosts,
  onSelectThread,
  onGoHome,
  onOpenImport,
  onThreadCreated,
  onRefreshBootstrap,
  onPatchThread,
  onDeleteThread,
  onOpenHandoff,
}: SidebarProps) {
  const [filter, setFilter] = useState<InboxFilter>("all");
  const [search, setSearch] = useState("");
  const [collapsedHosts, setCollapsedHosts] = useState<Record<string, boolean>>({});
  const [collapsedProjects, setCollapsedProjects] = useState<Record<string, boolean>>({});
  const [newThreadTarget, setNewThreadTarget] = useState<{ envId: string; projectId: string | null } | null>(null);
  const [addProjectEnvId, setAddProjectEnvId] = useState<string | null>(null);

  const fleet = useMemo(() => computeFleetSummary(environments, runtimeByEnv), [environments, runtimeByEnv]);
  const isMultiHost = environments.length > 1;
  const scopedEnvs = useMemo(
    () => (scopeEnvId === "all" ? environments : environments.filter((e) => e.id === scopeEnvId)),
    [environments, scopeEnvId],
  );
  const showHostHeaders = scopedEnvs.length > 1;

  useEffect(() => {
    if (filter === "archived") {
      onRefreshBootstrap(scopeEnvId === "all" ? undefined : scopeEnvId, true);
    }
  }, [filter, scopeEnvId, onRefreshBootstrap]);

  const counts = useMemo(() => {
    let all = 0;
    let running = 0;
    let attention = 0;
    let archived = 0;
    for (const host of scopedEnvs) {
      const m = fleet.perHost[host.id];
      if (!m) continue;
      all += m.threadCount;
      running += m.running;
      attention += m.attention;
      archived += m.archivedCount;
    }
    return { all, running, attention, archived };
  }, [scopedEnvs, fleet]);

  const envGroups = useMemo<EnvThreadGroups[]>(() => {
    const q = search.trim().toLowerCase();
    const sortFn = (a: ThreadSummary, b: ThreadSummary) => {
      if (a.pinnedAt && !b.pinnedAt) return -1;
      if (!a.pinnedAt && b.pinnedAt) return 1;
      return Date.parse(b.updatedAt) - Date.parse(a.updatedAt);
    };

    return scopedEnvs.map((host) => {
      const rt = runtimeByEnv[host.id];
      const hostNameLower = displayHostName(host, rt?.bootstrap?.hostname).toLowerCase();
      const base = filter === "archived" ? (rt?.archivedThreads ?? []) : (rt?.bootstrap?.threads ?? []);
      const filtered = base.filter((t) => {
        if (filter === "running" && !isThreadRunning(t)) return false;
        if (filter === "attention" && !isThreadAttention(t)) return false;
        if (!q) return true;
        return (
          (t.title || "").toLowerCase().includes(q) ||
          (t.projectName || "").toLowerCase().includes(q) ||
          (t.branch || "").toLowerCase().includes(q) ||
          (t.modelId || "").toLowerCase().includes(q) ||
          (t.swarmSummary?.title || "").toLowerCase().includes(q) ||
          hostNameLower.includes(q)
        );
      });

      const byProject = new Map<string, ThreadSummary[]>();
      const ungrouped: ThreadSummary[] = [];
      for (const t of filtered) {
        if (t.projectId) {
          const list = byProject.get(t.projectId) ?? [];
          list.push(t);
          byProject.set(t.projectId, list);
        } else {
          ungrouped.push(t);
        }
      }
      for (const list of byProject.values()) list.sort(sortFn);
      ungrouped.sort(sortFn);

      return {
        host,
        runtime: rt,
        api: apiByEnv[host.id],
        projects: rt?.bootstrap?.projects ?? [],
        byProject,
        ungrouped,
        visibleCount: filtered.length,
      };
    });
  }, [scopedEnvs, runtimeByEnv, apiByEnv, filter, search]);

  const totalVisibleThreads = useMemo(
    () => envGroups.reduce((acc, g) => acc + g.visibleCount, 0),
    [envGroups],
  );

  const defaultActionEnvId = scopeEnvId !== "all" ? scopeEnvId : activeEnvId;
  const activeHost = environments.find((e) => e.id === activeEnvId) ?? environments[0];
  const activeHostName = activeHost
    ? displayHostName(activeHost, runtimeByEnv[activeHost.id]?.bootstrap?.hostname)
    : "宿主机";

  const renderThreadRow = (envId: string, t: ThreadSummary) => {
    const active = t.id === activeThreadId && envId === activeThreadEnvId;
    const isArchived = Boolean(t.archivedAt);
    const sw = t.swarmSummary;
    const swAlert = isThreadSwarmAlert(t);
    const swTotal = sw ? getSummaryTotalWorkers(sw) : 0;
    const swAlertLabel = sw
      ? (sw.quotaCount ?? 0) > 0 || sw.quotaAlert
        ? "额度"
        : sw.needsYou
          ? "待确认"
          : (sw.stuckCount ?? 0) > 0 || sw.stallAlert
            ? "卡住"
            : "告警"
      : "";
    return (
      <div
        key={`${envId}:${t.id}`}
        role="button"
        tabIndex={0}
        onClick={() => {
          onSelectThread(envId, t.id);
          onCloseMobile?.();
        }}
        onKeyDown={(e) => {
          if (e.key === "Enter" || e.key === " ") {
            e.preventDefault();
            onSelectThread(envId, t.id);
            onCloseMobile?.();
          }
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
              : swAlert
                ? (sw?.errorCount ?? 0) > 0
                  ? "bg-[var(--danger)] living-dot"
                  : "bg-[var(--warning)] living-dot"
                : t.status === "running"
                  ? "bg-[var(--accent)] living-dot"
                  : sw?.active
                    ? "bg-[var(--success)] living-dot"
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
            <span className="text-[10px] uppercase tracking-wide">{t.engine}</span>
            {t.worktreePath && (
              <span className="rounded bg-[var(--bg-card)] px-1 py-px font-mono-tabular text-[9.5px] text-[var(--accent)]">
                WT
              </span>
            )}
            {sw && (
              <span
                title={sw.title}
                className={`rounded px-1 py-px font-mono-tabular text-[9.5px] ${
                  swAlert
                    ? "bg-[var(--warning-soft)] text-[var(--warning)]"
                    : sw.active
                      ? "bg-[var(--success-soft)] text-[var(--success)]"
                      : "bg-[var(--bg-card)] text-[var(--fg-muted)]"
                }`}
              >
                {sw.active ? `蜂群 ${sw.workingCount}/${swTotal}` : sw.closed ? "蜂群·完" : "蜂群"}
              </span>
            )}
            {t.branch && <span className="max-w-[92px] truncate font-mono-tabular">{t.branch}</span>}
          </div>
        </div>

        <div className="flex shrink-0 flex-col items-end">
          {t.pendingRequest ? (
            <span className="rounded-md bg-[var(--warning-soft)] px-1.5 py-0.5 text-[10px] font-semibold text-[var(--warning)]">
              审批
            </span>
          ) : swAlert ? (
            <span className="rounded-md bg-[var(--warning-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--warning)] group-hover:hidden">
              蜂群·{swAlertLabel}
            </span>
          ) : t.status === "running" ? (
            <ElapsedTicker sinceIso={t.runningStartedAt || t.updatedAt} />
          ) : sw?.active ? (
            <span className="rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold text-[var(--success)] group-hover:hidden">
              蜂群 {sw.workingCount}/{swTotal}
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
            {!isArchived && onOpenHandoff && isMultiHost && (
              <button
                type="button"
                title="移交到另一台宿主机"
                onClick={() => onOpenHandoff(envId, t)}
                className="rounded p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card)] hover:text-[var(--accent)]"
              >
                <ArrowRightLeft className="h-3 w-3" />
              </button>
            )}
            {!isArchived && (
              <button
                type="button"
                title={t.pinnedAt ? "取消置顶" : "置顶"}
                onClick={() => void onPatchThread(envId, t.id, { pinned: !t.pinnedAt })}
                className="rounded p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
              >
                <Pin className="h-3 w-3" />
              </button>
            )}
            <button
              type="button"
              title={isArchived ? "恢复会话" : "归档会话"}
              onClick={() => void onPatchThread(envId, t.id, { archived: !isArchived })}
              className="rounded p-1 text-[var(--fg-muted)] hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
            >
              <Archive className="h-3 w-3" />
            </button>
            <button
              type="button"
              title="删除会话"
              onClick={async () => {
                if (await appConfirm(`确认删除会话「${t.title || "未命名会话"}」？`)) {
                  void onDeleteThread(envId, t.id);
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

  const renderProjectTree = (group: EnvThreadGroups) => {
    const envId = group.host.id;
    return (
      <div className="space-y-2">
        {group.projects.map((proj) => {
          const list = group.byProject.get(proj.id) ?? [];
          if ((search.trim() || filter !== "all") && list.length === 0) return null;
          const collapseKey = `${envId}:${proj.id}`;
          const collapsed = Boolean(collapsedProjects[collapseKey]);
          return (
            <div key={collapseKey} className="space-y-0.5">
              <div className="group flex items-center justify-between rounded-lg px-1.5 py-1 text-xs font-medium text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)]/50">
                <button
                  type="button"
                  onClick={() =>
                    setCollapsedProjects((prev) => ({ ...prev, [collapseKey]: !prev[collapseKey] }))
                  }
                  className="flex min-w-0 flex-1 items-center gap-1.5 text-left"
                >
                  {collapsed ? (
                    <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
                  ) : (
                    <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
                  )}
                  {proj.hasFavicon && group.api ? (
                    <ProjectFavicon api={group.api} projectId={proj.id} />
                  ) : (
                    <FolderGit2 className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" />
                  )}
                  <span className="truncate">{proj.name}</span>
                  <span className="font-mono-tabular text-[10px] text-[var(--fg-muted)]">{list.length}</span>
                </button>
                <button
                  type="button"
                  title={`在 ${proj.name} 中新建会话`}
                  onClick={() => setNewThreadTarget({ envId, projectId: proj.id })}
                  className="rounded p-1 text-[var(--fg-muted)] opacity-75 transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)] md:p-0.5 md:opacity-0 md:group-hover:opacity-100 md:focus:opacity-100"
                >
                  <Plus className="h-3.5 w-3.5" />
                </button>
              </div>
              {!collapsed && (
                <div className="space-y-0.5 pl-1">
                  {list.length > 0 ? (
                    list.map((t) => renderThreadRow(envId, t))
                  ) : (
                    <div className="px-3 py-1 text-[11px] text-[var(--fg-muted)]">暂无会话</div>
                  )}
                </div>
              )}
            </div>
          );
        })}

        {group.ungrouped.length > 0 && (
          <div className="space-y-0.5">
            <div className="px-2 py-1 text-[11px] font-medium text-[var(--fg-muted)]">其他会话</div>
            {group.ungrouped.map((t) => renderThreadRow(envId, t))}
          </div>
        )}
      </div>
    );
  };

  const sidebarContent = (
    <aside className="flex h-full w-full flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] md:w-[292px]">
      {/* Brand & Quick Actions */}
      <div className="flex items-center justify-between px-3.5 pt-3.5 pb-2">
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
            <div className="truncate font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
              {isMultiHost ? `${fleet.onlineHosts}/${fleet.totalHosts} 台宿主机在线` : activeHostName}
            </div>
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
            onClick={() => setAddProjectEnvId(defaultActionEnvId)}
            className="rounded-lg p-1.5 text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <FolderPlus className="h-4 w-4" />
          </button>
          <button
            type="button"
            title="新建会话"
            onClick={() => {
              const targetProj = runtimeByEnv[defaultActionEnvId]?.bootstrap?.projects[0]?.id ?? null;
              setNewThreadTarget({ envId: defaultActionEnvId, projectId: targetProj });
            }}
            className="inline-flex shrink-0 items-center gap-1 whitespace-nowrap rounded-lg bg-[var(--accent-soft)] px-2 py-1 text-xs font-medium text-[var(--accent)] transition hover:brightness-110"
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

      {/* Host Fleet Selector Strip */}
      <div className="px-3 pb-2">
        {isMultiHost ? (
          <div className="space-y-1.5">
            <div className="flex flex-wrap items-center gap-1">
              <button
                type="button"
                onClick={() => onChangeScopeEnv("all")}
                className={`inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 text-[11px] font-medium transition ${
                  scopeEnvId === "all"
                    ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                    : "border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <Server className="h-3 w-3" />
                <span>全部</span>
                <span className="font-mono-tabular text-[10px] opacity-80">{environments.length}</span>
              </button>
              {environments.map((host) => {
                const m = fleet.perHost[host.id];
                const selected = scopeEnvId === host.id;
                const name = displayHostName(host, runtimeByEnv[host.id]?.bootstrap?.hostname);
                return (
                  <button
                    key={host.id}
                    type="button"
                    onClick={() => onChangeScopeEnv(host.id)}
                    title={`${name} (${m?.online ? "在线" : m?.connecting ? "重连中" : "离线"})`}
                    className={`inline-flex max-w-[126px] shrink-0 items-center gap-1.5 rounded-lg px-2 py-1 text-[11px] font-medium transition ${
                      selected
                        ? "bg-[var(--bg-card-alt)] text-[var(--fg-primary)] ring-1 ring-[var(--border-strong)]"
                        : "border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    <span
                      className={`h-2 w-2 shrink-0 rounded-full ${m?.online ? "" : "opacity-35"}`}
                      style={{ backgroundColor: host.badgeColorHex }}
                    />
                    <span className="truncate">{name}</span>
                    {(m?.attention ?? 0) > 0 ? (
                      <span className="rounded bg-[var(--warning-soft)] px-1 font-mono-tabular text-[9.5px] font-semibold text-[var(--warning)]">
                        {m.attention}
                      </span>
                    ) : (m?.running ?? 0) > 0 ? (
                      <span className="h-1.5 w-1.5 shrink-0 rounded-full bg-[var(--accent)] living-dot" />
                    ) : null}
                  </button>
                );
              })}
              <button
                type="button"
                title="添加宿主机"
                onClick={onOpenAddHost}
                className="shrink-0 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
              >
                <Plus className="h-3.5 w-3.5" />
              </button>
              <button
                type="button"
                title="管理多宿主机"
                onClick={onOpenManageHosts}
                className="shrink-0 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1 text-[var(--fg-secondary)] transition hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
              >
                <SlidersHorizontal className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>
        ) : (
          activeHost && (
            <div className="flex items-center justify-between gap-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/75 px-2.5 py-1.5 text-[11px]">
              <button
                type="button"
                onClick={onOpenManageHosts}
                className="flex min-w-0 flex-1 items-center gap-1.5 text-left text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)]"
              >
                <span
                  className="h-2 w-2 shrink-0 rounded-full"
                  style={{ backgroundColor: activeHost.badgeColorHex }}
                />
                <span className="truncate font-medium">{activeHostName}</span>
                {fleet.perHost[activeHost.id]?.online ? (
                  <span className="shrink-0 font-mono-tabular text-[10px] text-[var(--success)]">
                    在线
                    {fleet.perHost[activeHost.id]?.latencyMs !== null
                      ? ` · ${fleet.perHost[activeHost.id]?.latencyMs}ms`
                      : ""}
                  </span>
                ) : (
                  <span className="shrink-0 text-[10px] text-[var(--warning)]">重连中</span>
                )}
              </button>
              <button
                type="button"
                onClick={onOpenAddHost}
                title="连接更多宿主机，开启多机同时在线工作台"
                className="inline-flex shrink-0 items-center gap-0.5 rounded-lg px-1.5 py-0.5 text-[10.5px] font-medium text-[var(--accent)] transition hover:bg-[var(--accent-soft)]"
              >
                <Plus className="h-3 w-3" />
                加主机
              </button>
            </div>
          )
        )}
      </div>

      {/* Search & Filter */}
      <div className="px-3 pb-2">
        <div className="relative">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
          <input
            type="text"
            data-apsis-sidebar-search="1"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder={isMultiHost ? "筛选跨主机 / 会话 / 分支… (⌘K)" : "筛选会话 / 分支 / 模型… (⌘K)"}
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

      {/* Host -> Project -> Threads Tree */}
      <div className="flex-1 space-y-3 overflow-y-auto px-2.5 py-1.5">
        {envGroups.map((group) => {
          const envId = group.host.id;
          const m = fleet.perHost[envId];
          const hostName = displayHostName(group.host, group.runtime?.bootstrap?.hostname);
          const hostCollapsed = Boolean(collapsedHosts[envId]);

          if (showHostHeaders && (search.trim() || filter !== "all") && group.visibleCount === 0) {
            return null;
          }

          if (!showHostHeaders) {
            return <div key={envId}>{renderProjectTree(group)}</div>;
          }

          return (
            <div key={envId} className="space-y-1.5">
              <div className="group flex items-center justify-between gap-1 rounded-xl border border-[var(--border-subtle)]/80 bg-[var(--bg-card)]/75 px-2 py-1.5">
                <button
                  type="button"
                  onClick={() =>
                    setCollapsedHosts((prev) => ({ ...prev, [envId]: !prev[envId] }))
                  }
                  className="flex min-w-0 flex-1 items-center gap-1.5 text-left"
                >
                  {hostCollapsed ? (
                    <ChevronRight className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
                  ) : (
                    <ChevronDown className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
                  )}
                  <span
                    className={`h-2.5 w-2.5 shrink-0 rounded-full ${m?.online ? "" : "opacity-35"}`}
                    style={{ backgroundColor: group.host.badgeColorHex }}
                  />
                  <span className="truncate text-xs font-semibold text-[var(--fg-primary)]">
                    {hostName}
                  </span>
                  <span
                    className={`shrink-0 font-mono-tabular text-[10px] ${
                      m?.online
                        ? "text-[var(--success)]"
                        : m?.connecting
                          ? "text-[var(--warning)]"
                          : "text-[var(--fg-muted)]"
                    }`}
                  >
                    {m?.online
                      ? m.latencyMs !== null
                        ? `${m.latencyMs}ms`
                        : "在线"
                      : m?.connecting
                        ? "连接中"
                        : "离线"}
                  </span>
                </button>
                <div className="flex shrink-0 items-center gap-1">
                  {(m?.attention ?? 0) > 0 && (
                    <span className="rounded bg-[var(--warning-soft)] px-1 py-px font-mono-tabular text-[9.5px] font-semibold text-[var(--warning)]">
                      {m.attention} 审批
                    </span>
                  )}
                  {(m?.running ?? 0) > 0 && (
                    <span className="rounded bg-[var(--accent-soft)] px-1 py-px font-mono-tabular text-[9.5px] font-semibold text-[var(--accent)]">
                      {m.running} 运行
                    </span>
                  )}
                  <button
                    type="button"
                    title={`在 ${hostName} 新建会话`}
                    onClick={() =>
                      setNewThreadTarget({
                        envId,
                        projectId: group.projects[0]?.id ?? null,
                      })
                    }
                    className="rounded p-0.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
                  >
                    <Plus className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>

              {!hostCollapsed && (
                <div className="pl-1">
                  {group.projects.length === 0 && group.ungrouped.length === 0 ? (
                    <div className="px-3 py-1.5 text-[11px] text-[var(--fg-muted)]">
                      {m?.online ? "暂无会话" : group.runtime?.lastError || "等待宿主机连通…"}
                    </div>
                  ) : (
                    renderProjectTree(group)
                  )}
                </div>
              )}
            </div>
          );
        })}

        {totalVisibleThreads === 0 && (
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
          <div className="fixed inset-0 bg-black/55 backdrop-blur-xs" onClick={onCloseMobile} />
          <div className="animate-slide-in-left safe-top safe-bottom relative z-10 flex h-dvh w-[min(86vw,320px)] max-w-full bg-[var(--bg-shell)] shadow-2xl">
            {sidebarContent}
          </div>
        </div>
      )}

      {newThreadTarget && (
        <NewThreadModal
          environments={environments}
          runtimeByEnv={runtimeByEnv}
          apiByEnv={apiByEnv}
          initialEnvId={newThreadTarget.envId}
          initialProjectId={newThreadTarget.projectId}
          onClose={() => setNewThreadTarget(null)}
          onCreated={(envId, thread) => {
            setNewThreadTarget(null);
            onCloseMobile?.();
            onThreadCreated(envId, thread);
          }}
        />
      )}

      {addProjectEnvId && (
        <AddProjectModal
          environments={environments}
          runtimeByEnv={runtimeByEnv}
          apiByEnv={apiByEnv}
          initialEnvId={addProjectEnvId}
          onClose={() => setAddProjectEnvId(null)}
          onAdded={(envId) => {
            setAddProjectEnvId(null);
            onRefreshBootstrap(envId, filter === "archived");
          }}
        />
      )}
    </>
  );
}

function NewThreadModal({
  environments,
  runtimeByEnv,
  apiByEnv,
  initialEnvId,
  initialProjectId,
  onClose,
  onCreated,
}: {
  environments: SavedEnvironmentHost[];
  runtimeByEnv: Record<string, EnvironmentRuntimeState>;
  apiByEnv: Record<string, ApsisApiClient>;
  initialEnvId: string;
  initialProjectId: string | null;
  onClose: () => void;
  onCreated: (envId: string, thread: ThreadSummary) => void;
}) {
  const [targetEnvId, setTargetEnvId] = useState(initialEnvId);
  const targetBootstrap = runtimeByEnv[targetEnvId]?.bootstrap;
  const targetApi = apiByEnv[targetEnvId];
  const projects: ProjectRecord[] = targetBootstrap?.projects ?? [];
  const channels: ChannelRecord[] = targetBootstrap?.channels ?? [];
  const models: ModelDescriptor[] = targetBootstrap?.models ?? [];

  const defaultChannel =
    channels.find((c) => c.enabled && c.isDefault) || channels.find((c) => c.enabled) || channels[0];

  const [projectId, setProjectId] = useState(initialProjectId || projects[0]?.id || "");
  const [channelId, setChannelId] = useState(defaultChannel?.id || "");
  const [title, setTitle] = useState("");
  const [createWorktree, setCreateWorktree] = useState(false);
  const [baseRef, setBaseRef] = useState("");
  const [branches, setBranches] = useState<string[]>([]);
  const [isRepo, setIsRepo] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const projectIdsSig = projects.map((p) => p.id).join(",");
  const channelIdsSig = channels.map((c) => `${c.id}:${c.enabled ? 1 : 0}:${c.isDefault ? 1 : 0}`).join(",");

  useEffect(() => {
    setProjectId((prev) => (projects.some((p) => p.id === prev) ? prev : projects[0]?.id || ""));
    const nextDefault =
      channels.find((c) => c.enabled && c.isDefault) ||
      channels.find((c) => c.enabled) ||
      channels[0];
    setChannelId((prev) => (prev && channels.some((c) => c.id === prev) ? prev : nextDefault?.id || ""));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targetEnvId, projectIdsSig, channelIdsSig]);

  useEffect(() => {
    if (!projectId || !targetApi) {
      setIsRepo(false);
      setBranches([]);
      return;
    }
    targetApi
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
  }, [targetApi, projectId]);

  const selectedChannel = channels.find((c) => c.id === channelId);

  async function handleCreate() {
    if (!targetApi) {
      setError("目标宿主机尚未连接");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await targetApi.createThread({
        projectId: projectId || null,
        title: title.trim() || undefined,
        engine: selectedChannel?.driver || "pi",
        channelId: selectedChannel?.id || null,
        provider: selectedChannel?.config.defaultProvider ?? models[0]?.provider ?? null,
        modelId: selectedChannel?.config.defaultModelId ?? models[0]?.id ?? null,
        createWorktree: isRepo && createWorktree,
        baseRef: isRepo && createWorktree && baseRef ? baseRef : null,
      });
      onCreated(targetEnvId, res.thread);
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建会话失败");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
      onClick={onClose}
    >
      <div
        className="luminous-glass animate-bloom w-full max-w-md rounded-2xl p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-4 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Sparkles className="h-4 w-4 text-[var(--accent)]" />
            <h2 className="text-sm font-semibold">新建会话</h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="space-y-3 text-xs">
          {environments.length > 1 && (
            <label className="block space-y-1">
              <span className="text-[var(--fg-secondary)]">目标宿主机</span>
              <select
                value={targetEnvId}
                onChange={(e) => setTargetEnvId(e.target.value)}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-sm text-[var(--fg-primary)] outline-none"
              >
                {environments.map((host) => {
                  const rt = runtimeByEnv[host.id];
                  const status = rt?.wsStatus === "connected" ? "在线" : "离线";
                  return (
                    <option key={host.id} value={host.id}>
                      {displayHostName(host, rt?.bootstrap?.hostname)} ({status})
                    </option>
                  );
                })}
              </select>
            </label>
          )}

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
              {channels
                .filter((c) => c.enabled)
                .map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name} ({c.driver}
                    {c.config.transport === "hub" ? " · Hub" : ""})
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
  environments,
  runtimeByEnv,
  apiByEnv,
  initialEnvId,
  onClose,
  onAdded,
}: {
  environments: SavedEnvironmentHost[];
  runtimeByEnv: Record<string, EnvironmentRuntimeState>;
  apiByEnv: Record<string, ApsisApiClient>;
  initialEnvId: string;
  onClose: () => void;
  onAdded: (envId: string) => void;
}) {
  const [targetEnvId, setTargetEnvId] = useState(initialEnvId);
  const api = apiByEnv[targetEnvId];
  const [currentPath, setCurrentPath] = useState("");
  const [parentPath, setParentPath] = useState<string | null>(null);
  const [entries, setEntries] = useState<Array<{ name: string; fullPath: string; isGitRepo: boolean }>>([]);
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setError(null);
    void loadDir("");
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targetEnvId]);

  async function loadDir(target: string) {
    if (!api) {
      setError("目标宿主机未连接");
      return;
    }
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
    if (!api || !currentPath.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await api.createProject({ rootPath: currentPath.trim(), name: name.trim() || undefined });
      onAdded(targetEnvId);
    } catch (err) {
      setError(err instanceof Error ? err.message : "添加项目失败");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
      onClick={onClose}
    >
      <div
        className="luminous-glass animate-bloom w-full max-w-lg rounded-2xl p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-sm font-semibold">添加宿主机项目目录</h2>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="space-y-3 text-xs">
          {environments.length > 1 && (
            <label className="block space-y-1">
              <span className="text-[var(--fg-secondary)]">目标宿主机</span>
              <select
                value={targetEnvId}
                onChange={(e) => setTargetEnvId(e.target.value)}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
              >
                {environments.map((host) => (
                  <option key={host.id} value={host.id}>
                    {displayHostName(host, runtimeByEnv[host.id]?.bootstrap?.hostname)}
                  </option>
                ))}
              </select>
            </label>
          )}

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
            {entries.length === 0 && <div className="py-6 text-center text-[var(--fg-muted)]">无子目录</div>}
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
            <button
              type="button"
              onClick={onClose}
              className="rounded-xl border border-[var(--border-subtle)] px-3.5 py-2 text-[var(--fg-secondary)]"
            >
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
