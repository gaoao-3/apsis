import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowRight,
  Bell,
  Bot,
  CalendarClock,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Clock,
  Download,
  Edit3,
  FolderGit2,
  History,
  Loader2,
  MessageSquareText,
  Play,
  Plus,
  RefreshCw,
  Search,
  Terminal,
  Trash2,
  X,
  XCircle,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { formatRelativeTime, stripMarkdownForPreview } from "../lib/format";
import { appConfirm } from "./AppDialog";
import type {
  ExternalSessionSource,
  ExternalSessionSummary,
  ProjectRecord,
  ScheduledTaskRecord,
  ScheduledTaskRunRecord,
} from "../types/api";

export type AutomationTab = "schedules" | "import";

interface AutomationViewProps {
  api: ApsisApiClient;
  projects: ProjectRecord[];
  homeDir?: string;
  initialTab?: AutomationTab;
  onOpenThread: (threadId: string) => void;
  onRefreshBootstrap: () => void;
}

const CRON_PRESETS: Array<{ label: string; expr: string }> = [
  { label: "每 15 分钟", expr: "*/15 * * * *" },
  { label: "每小时整点", expr: "0 * * * *" },
  { label: "每天 09:00", expr: "0 9 * * *" },
  { label: "工作日 09:30", expr: "30 9 * * 1-5" },
  { label: "每周一 08:00", expr: "0 8 * * 1" },
];

export function AutomationView({
  api,
  projects,
  homeDir = "",
  initialTab = "schedules",
  onOpenThread,
  onRefreshBootstrap,
}: AutomationViewProps) {
  const [tab, setTab] = useState<AutomationTab>(initialTab);
  const [toast, setToast] = useState<{ kind: "ok" | "err"; text: string } | null>(null);

  useEffect(() => {
    setTab(initialTab);
  }, [initialTab]);

  const notify = useCallback((text: string, kind: "ok" | "err" = "ok") => {
    setToast({ kind, text });
    window.setTimeout(() => {
      setToast((prev) => (prev?.text === text ? null : prev));
    }, 3600);
  }, []);

  return (
    <div className="atelier-canvas safe-top flex h-full min-w-0 flex-1 flex-col overflow-hidden">
      {/* Top Header & Segmented Switcher */}
      <header className="luminous-glass flex shrink-0 flex-wrap items-center justify-between gap-3 border-x-0 border-t-0 px-3.5 py-2.5 sm:px-6 sm:py-3.5">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]">
            {tab === "schedules" ? <CalendarClock className="h-4 w-4" /> : <Download className="h-4 w-4" />}
          </div>
          <div>
            <h1 className="text-sm font-semibold text-[var(--fg-primary)] sm:text-base">自动化与会话接力</h1>
            <p className="hidden text-[11.5px] text-[var(--fg-muted)] sm:block">
              Cron 定时巡检任务调度，以及将本机 Claude Code / Codex / Antigravity 会话一键接力导入工作台
            </p>
          </div>
        </div>

        <div className="flex rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5 text-xs">
          <button
            type="button"
            onClick={() => setTab("schedules")}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 font-medium transition ${
              tab === "schedules"
                ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            }`}
          >
            <Clock className="h-3.5 w-3.5" />
            定时任务
          </button>
          <button
            type="button"
            onClick={() => setTab("import")}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 font-medium transition ${
              tab === "import"
                ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                : "text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            }`}
          >
            <Download className="h-3.5 w-3.5" />
            外部会话接力
          </button>
        </div>
      </header>

      <main className="min-h-0 flex-1 overflow-y-auto px-3.5 py-4 sm:px-6 sm:py-6">
        {toast && (
          <div
            className={`animate-bloom sticky top-0 z-30 mx-auto mb-4 flex max-w-5xl items-center justify-between gap-2 rounded-2xl border px-3.5 py-2 text-xs shadow-lg backdrop-blur-md ${
              toast.kind === "err"
                ? "border-[var(--danger)]/40 bg-[var(--danger-soft)] text-[var(--danger)]"
                : "border-[var(--accent-border)] bg-[var(--bg-glass-strong)] text-[var(--fg-primary)]"
            }`}
          >
            <span>{toast.text}</span>
            <button type="button" onClick={() => setToast(null)} className="text-[var(--fg-muted)]">
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        )}

        <div className="mx-auto max-w-5xl pb-6">
          {tab === "schedules" ? (
            <ScheduledTasksPanel
              api={api}
              projects={projects}
              homeDir={homeDir}
              onOpenThread={onOpenThread}
              onNotify={notify}
            />
          ) : (
            <ExternalSessionsPanel
              api={api}
              onOpenThread={onOpenThread}
              onRefreshBootstrap={onRefreshBootstrap}
              onNotify={notify}
            />
          )}
        </div>
      </main>
    </div>
  );
}

// ============================================================================
// 1. 定时巡检任务面板
// ============================================================================

function ScheduledTasksPanel({
  api,
  projects,
  homeDir,
  onOpenThread,
  onNotify,
}: {
  api: ApsisApiClient;
  projects: ProjectRecord[];
  homeDir: string;
  onOpenThread: (threadId: string) => void;
  onNotify: (text: string, kind?: "ok" | "err") => void;
}) {
  const [tasks, setTasks] = useState<ScheduledTaskRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [editingTask, setEditingTask] = useState<ScheduledTaskRecord | "new" | null>(null);
  const [expandedRunsTaskId, setExpandedRunsTaskId] = useState<string | null>(null);
  const [runsByTask, setRunsByTask] = useState<Record<string, ScheduledTaskRunRecord[]>>({});
  const [loadingRunsId, setLoadingRunsId] = useState<string | null>(null);

  const loadTasks = useCallback(async () => {
    setLoading(true);
    try {
      const res = await api.listScheduledTasks();
      setTasks(res.tasks);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "读取定时任务失败", "err");
    } finally {
      setLoading(false);
    }
  }, [api, onNotify]);

  useEffect(() => {
    void loadTasks();
  }, [loadTasks]);

  const [mutatingTaskId, setMutatingTaskId] = useState<string | null>(null);

  async function toggleRuns(taskId: string) {
    if (expandedRunsTaskId === taskId) {
      setExpandedRunsTaskId(null);
      return;
    }
    setExpandedRunsTaskId(taskId);
    setLoadingRunsId(taskId);
    try {
      const res = await api.listScheduledTaskRuns(taskId, 12);
      setRunsByTask((prev) => ({ ...prev, [taskId]: res.runs }));
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "加载执行日志失败", "err");
    } finally {
      setLoadingRunsId(null);
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2.5">
        <div>
          <h2 className="text-sm font-semibold text-[var(--fg-primary)] sm:text-base">
            定时巡检任务 ({tasks.length})
          </h2>
          <p className="text-xs text-[var(--fg-muted)]">
            按 5 段标准 Cron 表达式在宿主机后台自动执行 Shell 脚本或唤醒 Agent 巡检
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={loading}
            onClick={() => void loadTasks()}
            className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            刷新
          </button>
          <button
            type="button"
            onClick={() => setEditingTask("new")}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)]"
          >
            <Plus className="h-3.5 w-3.5" />
            新建定时任务
          </button>
        </div>
      </div>

      {editingTask && (
        <TaskEditorCard
          key={editingTask === "new" ? "new" : editingTask.id}
          api={api}
          projects={projects}
          homeDir={homeDir}
          initial={editingTask === "new" ? null : editingTask}
          onCancel={() => setEditingTask(null)}
          onSaved={async (msg) => {
            setEditingTask(null);
            await loadTasks();
            onNotify(msg);
          }}
          onError={(msg) => onNotify(msg, "err")}
        />
      )}

      {loading && tasks.length === 0 ? (
        <div className="flex items-center justify-center py-16 text-xs text-[var(--fg-muted)]">
          <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
          正在读取定时任务…
        </div>
      ) : tasks.length === 0 ? (
        <div className="luminous-glass flex flex-col items-center justify-center gap-3 rounded-2xl px-6 py-14 text-center">
          <CalendarClock className="h-8 w-8 text-[var(--fg-muted)]" />
          <div className="space-y-1">
            <div className="text-sm font-medium text-[var(--fg-primary)]">还没有配置定时巡检任务</div>
            <p className="text-xs text-[var(--fg-muted)]">
              可设置每日代码巡检、自动跑单测、依赖安全检查或定期汇报宿主机状态
            </p>
          </div>
          <button
            type="button"
            onClick={() => setEditingTask("new")}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-medium text-white"
          >
            <Plus className="h-3.5 w-3.5" />
            创建第一个定时任务
          </button>
        </div>
      ) : (
        <div className="space-y-3">
          {tasks.map((task) => {
            const runsOpen = expandedRunsTaskId === task.id;
            const runs = runsByTask[task.id] ?? [];
            const isBusy = busyId === task.id;
            return (
              <div key={task.id} className="luminous-glass overflow-hidden rounded-2xl text-xs">
                <div className="flex flex-col justify-between gap-3 p-4 sm:flex-row sm:items-start">
                  <div className="min-w-0 flex-1 space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <span
                        className={`h-2 w-2 shrink-0 rounded-full ${
                          task.lastStatus === "running"
                            ? "bg-[var(--accent)] living-dot"
                            : task.lastStatus === "failed"
                              ? "bg-[var(--danger)]"
                              : task.lastStatus === "success"
                                ? "bg-[var(--success)]"
                                : "bg-[var(--fg-muted)]"
                        }`}
                      />
                      <span className="text-sm font-semibold text-[var(--fg-primary)]">{task.name}</span>
                      <span className="inline-flex items-center gap-1 rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10.5px] text-[var(--fg-secondary)]">
                        {task.actionType === "prompt" ? (
                          <>
                            <Bot className="h-3 w-3 text-[var(--accent)]" />
                            AI 指令
                          </>
                        ) : (
                          <>
                            <Terminal className="h-3 w-3 text-[var(--accent)]" />
                            Shell
                          </>
                        )}
                      </span>
                      <span className="rounded-md border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 font-mono-tabular text-[10.5px] text-[var(--accent)]">
                        {task.cronExpr}
                      </span>
                      <span className="inline-flex items-center gap-1 text-[10.5px] text-[var(--fg-muted)]">
                        <Bell className="h-3 w-3" />
                        {task.notifyMode === "always"
                          ? "每次通知"
                          : task.notifyMode === "never"
                            ? "静默"
                            : "仅失败通知"}
                      </span>
                    </div>

                    <div className="rounded-xl bg-[var(--bg-code)] px-3 py-2 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] break-all">
                      {task.payload}
                    </div>

                    <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-[var(--fg-muted)]">
                      <span className="truncate max-w-full font-mono-tabular">目录：{task.cwd}</span>
                      {task.nextRunAt && task.enabled && (
                        <span>下次：{new Date(task.nextRunAt).toLocaleString()}</span>
                      )}
                      {task.lastRunAt && <span>上次：{formatRelativeTime(task.lastRunAt)}</span>}
                    </div>

                    {task.lastSummary && (
                      <div className="text-[11.5px] text-[var(--fg-secondary)]">
                        最近摘要：{task.lastSummary}
                      </div>
                    )}
                  </div>

                  <div className="flex flex-wrap shrink-0 items-center gap-1.5">
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={async () => {
                        setBusyId(task.id);
                        try {
                          const res = await api.runScheduledTaskNow(task.id);
                          await loadTasks();
                          setRunsByTask((prev) => ({
                            ...prev,
                            [task.id]: [res.run, ...(prev[task.id] ?? []).filter((r) => r.id !== res.run.id)],
                          }));
                          setExpandedRunsTaskId(task.id);
                          onNotify(`任务「${task.name}」执行结束（${res.run.status}）`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "立即执行失败", "err");
                        } finally {
                          setBusyId(null);
                        }
                      }}
                      className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-2.5 py-1.5 font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
                    >
                      {isBusy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Play className="h-3.5 w-3.5" />}
                      立即跑
                    </button>

                    {task.threadId && (
                      <button
                        type="button"
                        onClick={() => onOpenThread(task.threadId!)}
                        className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                      >
                        <MessageSquareText className="h-3.5 w-3.5" />
                        会话
                      </button>
                    )}

                    <button
                      type="button"
                      onClick={() => void toggleRuns(task.id)}
                      className={`inline-flex items-center gap-1 rounded-xl border px-2.5 py-1.5 transition ${
                        runsOpen
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                      }`}
                    >
                      <History className="h-3.5 w-3.5" />
                      日志
                      {runsOpen ? <ChevronUp className="h-3 w-3" /> : <ChevronDown className="h-3 w-3" />}
                    </button>

                    <button
                      type="button"
                      disabled={mutatingTaskId === task.id}
                      onClick={async () => {
                        if (mutatingTaskId === task.id) return;
                        setMutatingTaskId(task.id);
                        try {
                          await api.updateScheduledTask(task.id, { enabled: !task.enabled });
                          await loadTasks();
                          onNotify(task.enabled ? `已暂停「${task.name}」` : `已启用「${task.name}」`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "切换状态失败", "err");
                        } finally {
                          setMutatingTaskId(null);
                        }
                      }}
                      className={`rounded-xl border px-2.5 py-1.5 font-medium disabled:opacity-45 ${
                        task.enabled
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-muted)]"
                      }`}
                    >
                      {task.enabled ? "已启用" : "已暂停"}
                    </button>

                    <button
                      type="button"
                      title="编辑任务"
                      onClick={() => setEditingTask(task)}
                      className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                    >
                      <Edit3 className="h-3.5 w-3.5" />
                    </button>

                    <button
                      type="button"
                      title="删除任务"
                      disabled={mutatingTaskId === task.id}
                      onClick={async () => {
                        if (mutatingTaskId === task.id) return;
                        if (!(await appConfirm(`确认删除定时任务「${task.name}」？`))) return;
                        setMutatingTaskId(task.id);
                        try {
                          await api.deleteScheduledTask(task.id);
                          if (editingTask && editingTask !== "new" && editingTask.id === task.id) {
                            setEditingTask(null);
                          }
                          await loadTasks();
                          onNotify(`已删除任务「${task.name}」`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "删除失败", "err");
                        } finally {
                          setMutatingTaskId(null);
                        }
                      }}
                      className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-muted)] hover:text-[var(--danger)] disabled:opacity-45"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>

                {/* Expandable Run History */}
                {runsOpen && (
                  <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-shell)]/70 p-3.5 space-y-2">
                    <div className="text-[11px] font-semibold text-[var(--fg-muted)]">最近执行记录</div>
                    {loadingRunsId === task.id ? (
                      <div className="py-3 text-center text-[var(--fg-muted)]">
                        <Loader2 className="mr-1.5 inline h-3.5 w-3.5 animate-spin" />
                        加载中…
                      </div>
                    ) : runs.length === 0 ? (
                      <div className="py-3 text-center text-[var(--fg-muted)]">暂无执行历史</div>
                    ) : (
                      runs.map((run) => (
                        <div
                          key={run.id}
                          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-2.5 space-y-1.5"
                        >
                          <div className="flex flex-wrap items-center justify-between gap-2 text-[11px]">
                            <div className="flex items-center gap-1.5">
                              {run.status === "success" ? (
                                <CheckCircle2 className="h-3.5 w-3.5 text-[var(--success)]" />
                              ) : run.status === "failed" ? (
                                <XCircle className="h-3.5 w-3.5 text-[var(--danger)]" />
                              ) : (
                                <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent)]" />
                              )}
                              <span className="font-medium text-[var(--fg-primary)]">{run.status}</span>
                              {run.exitCode != null && (
                                <span className="font-mono-tabular text-[var(--fg-muted)]">exit {run.exitCode}</span>
                              )}
                              {run.durationMs != null && (
                                <span className="font-mono-tabular text-[var(--fg-muted)]">
                                  {(run.durationMs / 1000).toFixed(1)}s
                                </span>
                              )}
                            </div>
                            <span className="font-mono-tabular text-[var(--fg-muted)]">
                              {new Date(run.startedAt).toLocaleString()}
                            </span>
                          </div>
                          {run.output && (
                            <pre className="max-h-40 overflow-auto rounded-lg bg-[var(--bg-code)] p-2 font-mono-tabular text-[11px] leading-relaxed text-[var(--fg-secondary)] whitespace-pre-wrap">
                              {run.output}
                            </pre>
                          )}
                        </div>
                      ))
                    )}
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

function TaskEditorCard({
  api,
  projects,
  homeDir,
  initial,
  onCancel,
  onSaved,
  onError,
}: {
  api: ApsisApiClient;
  projects: ProjectRecord[];
  homeDir: string;
  initial: ScheduledTaskRecord | null;
  onCancel: () => void;
  onSaved: (msg: string) => Promise<void>;
  onError: (msg: string) => void;
}) {
  const [name, setName] = useState(initial?.name ?? "");
  const [projectId, setProjectId] = useState<string>(initial?.projectId ?? projects[0]?.id ?? "");
  const [cwd, setCwd] = useState(initial?.cwd ?? projects[0]?.rootPath ?? homeDir);
  const [actionType, setActionType] = useState<"shell" | "prompt">(initial?.actionType ?? "prompt");
  const [cronExpr, setCronExpr] = useState(initial?.cronExpr ?? "0 9 * * *");
  const [notifyMode, setNotifyMode] = useState<"always" | "on_error" | "never">(
    initial?.notifyMode ?? "on_error",
  );
  const [payload, setPayload] = useState(initial?.payload ?? "");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape" && !saving) onCancel();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [saving, onCancel]);

  async function handleSubmit() {
    if (!name.trim() || !cronExpr.trim() || !payload.trim()) {
      onError("请填写任务名称、Cron 表达式与执行内容");
      return;
    }
    setSaving(true);
    try {
      if (initial) {
        await api.updateScheduledTask(initial.id, {
          name: name.trim(),
          projectId: projectId || null,
          cwd: cwd.trim() || homeDir,
          actionType,
          cronExpr: cronExpr.trim(),
          notifyMode,
          payload: payload.trim(),
        });
        await onSaved(`已更新定时任务「${name.trim()}」`);
      } else {
        await api.createScheduledTask({
          name: name.trim(),
          projectId: projectId || null,
          cwd: cwd.trim() || homeDir,
          actionType,
          cronExpr: cronExpr.trim(),
          notifyMode,
          payload: payload.trim(),
          enabled: true,
        });
        await onSaved(`已创建定时任务「${name.trim()}」`);
      }
    } catch (err) {
      onError(err instanceof Error ? err.message : "保存定时任务失败");
    } finally {
      setSaving(false);
    }
  }

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={initial ? "编辑定时任务" : "新建定时巡检任务"}
      className="fixed inset-0 z-50 flex items-end justify-center bg-black/55 backdrop-blur-xs sm:items-center sm:p-4"
      onClick={() => !saving && onCancel()}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="luminous-glass animate-bloom safe-bottom flex max-h-[90dvh] w-full max-w-2xl flex-col overflow-hidden rounded-t-3xl border border-[var(--border-strong)] bg-[var(--bg-shell)] text-xs shadow-2xl sm:max-h-[85dvh] sm:rounded-3xl"
      >
        <div className="flex shrink-0 items-center justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3 sm:px-5">
          <div className="flex items-center gap-2">
            <CalendarClock className="h-4 w-4 text-[var(--accent)]" />
            <span className="text-sm font-semibold text-[var(--fg-primary)]">
              {initial ? "编辑定时任务" : "新建定时巡检任务"}
            </span>
          </div>
          <button
            type="button"
            disabled={saving}
            onClick={onCancel}
            aria-label="关闭"
            className="rounded-lg p-1 text-[var(--fg-muted)] hover:text-[var(--fg-primary)] disabled:opacity-40"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="min-h-0 flex-1 space-y-3.5 overflow-y-auto px-4 py-3.5 sm:px-5 sm:py-4">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">任务名称</span>
              <input
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="例如：每日构建与依赖巡检"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
              />
            </label>

            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">关联项目（自动填充工作目录）</span>
              <select
                value={projectId}
                onChange={(e) => {
                  const pid = e.target.value;
                  setProjectId(pid);
                  const found = projects.find((p) => p.id === pid);
                  if (found) setCwd(found.rootPath);
                }}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
              >
                <option value="">自定义目录</option>
                {projects.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name}
                  </option>
                ))}
              </select>
            </label>

            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">工作目录 (cwd)</span>
              <input
                type="text"
                value={cwd}
                onChange={(e) => setCwd(e.target.value)}
                placeholder="/path/to/repo"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
              />
            </label>

            <div className="grid grid-cols-2 gap-2">
              <label className="space-y-1">
                <span className="text-[var(--fg-muted)]">执行方式</span>
                <select
                  value={actionType}
                  onChange={(e) => setActionType(e.target.value as "shell" | "prompt")}
                  className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
                >
                  <option value="prompt">AI 智能体指令</option>
                  <option value="shell">Shell 脚本命令</option>
                </select>
              </label>
              <label className="space-y-1">
                <span className="text-[var(--fg-muted)]">推送通知</span>
                <select
                  value={notifyMode}
                  onChange={(e) => setNotifyMode(e.target.value as "always" | "on_error" | "never")}
                  className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
                >
                  <option value="on_error">仅失败时通知</option>
                  <option value="always">每次执行都通知</option>
                  <option value="never">静默执行</option>
                </select>
              </label>
            </div>
          </div>

          <div className="space-y-1.5">
            <span className="text-[var(--fg-muted)]">Cron 表达式（分 时 日 月 周）</span>
            <div className="flex flex-wrap items-center gap-2">
              <input
                type="text"
                value={cronExpr}
                onChange={(e) => setCronExpr(e.target.value)}
                placeholder="0 9 * * *"
                className="w-40 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 font-mono-tabular text-xs text-[var(--accent)] outline-none focus:border-[var(--accent)]"
              />
              {CRON_PRESETS.map((preset) => (
                <button
                  key={preset.expr}
                  type="button"
                  onClick={() => setCronExpr(preset.expr)}
                  className={`rounded-lg border px-2 py-1 text-[11px] transition ${
                    cronExpr === preset.expr
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  }`}
                >
                  {preset.label}
                </button>
              ))}
            </div>
          </div>

          <label className="block space-y-1">
            <span className="text-[var(--fg-muted)]">
              {actionType === "prompt" ? "AI 巡检指令（将自动投递到关联会话）" : "Shell 执行命令（超时 120s）"}
            </span>
            <textarea
              rows={3}
              value={payload}
              onChange={(e) => setPayload(e.target.value)}
              placeholder={
                actionType === "prompt"
                  ? "例如：检查 git status、运行单元测试并总结昨晚新增的 PR / Issue 变化"
                  : "例如：git fetch --all && npm test"
              }
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] p-2.5 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
            />
          </label>
        </div>

        <footer className="flex shrink-0 items-center justify-end gap-2 border-t border-[var(--border-subtle)] bg-[var(--bg-shell)] px-4 py-3 sm:px-5">
          <button
            type="button"
            disabled={saving}
            onClick={onCancel}
            className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2 text-xs font-medium text-[var(--fg-secondary)] transition hover:text-[var(--fg-primary)] disabled:opacity-45"
          >
            取消
          </button>
          <button
            type="button"
            disabled={saving}
            onClick={() => void handleSubmit()}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-semibold text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-50"
          >
            {saving && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
            {initial ? "保存修改" : "创建任务"}
          </button>
        </footer>
      </div>
    </div>
  );
}

// ============================================================================
// 2. 外部会话接力导入面板（Claude Code / Codex / Antigravity）
// ============================================================================

function ExternalSessionsPanel({
  api,
  onOpenThread,
  onRefreshBootstrap,
  onNotify,
}: {
  api: ApsisApiClient;
  onOpenThread: (threadId: string) => void;
  onRefreshBootstrap: () => void;
  onNotify: (text: string, kind?: "ok" | "err") => void;
}) {
  const [source, setSource] = useState<ExternalSessionSource | "all">("all");
  const [query, setQuery] = useState("");
  const [sessions, setSessions] = useState<ExternalSessionSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [importingId, setImportingId] = useState<string | null>(null);
  const loadSeqRef = useRef(0);

  const load = useCallback(async () => {
    const seq = ++loadSeqRef.current;
    setLoading(true);
    try {
      const res = await api.listExternalSessions(source, 60);
      if (loadSeqRef.current === seq) {
        setSessions(res.sessions);
      }
    } catch (err) {
      if (loadSeqRef.current === seq) {
        onNotify(err instanceof Error ? err.message : "扫描外部会话失败", "err");
      }
    } finally {
      if (loadSeqRef.current === seq) {
        setLoading(false);
      }
    }
  }, [api, source, onNotify]);

  useEffect(() => {
    void load();
  }, [load]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return sessions;
    return sessions.filter(
      (s) =>
        s.title.toLowerCase().includes(q) ||
        s.preview.toLowerCase().includes(q) ||
        s.cwd.toLowerCase().includes(q) ||
        (s.modelId || "").toLowerCase().includes(q),
    );
  }, [sessions, query]);

  async function handleImport(item: ExternalSessionSummary) {
    if (item.importedThreadId) {
      onOpenThread(item.importedThreadId);
      return;
    }
    setImportingId(item.externalId);
    try {
      const res = await api.importExternalSession({
        source: item.source,
        externalId: item.externalId,
        preferHub: item.source === "agy",
        title: item.title,
      });
      onRefreshBootstrap();
      onNotify(
        res.alreadyImported
          ? "该会话已导入过，已为你直接打开"
          : `接力导入成功（已同步 ${res.importedMessages} 条消息）`,
      );
      onOpenThread(res.thread.id);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "接力导入失败", "err");
    } finally {
      setImportingId(null);
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2.5">
        <div>
          <h2 className="text-sm font-semibold text-[var(--fg-primary)] sm:text-base">
            电脑端外部会话接力导入 ({filtered.length})
          </h2>
          <p className="text-xs text-[var(--fg-muted)]">
            自动扫描宿主机上的 Antigravity (CLI/IDE)、Claude Code 与 Codex 会话记录，一键导入并无缝继续对话
          </p>
        </div>
        <button
          type="button"
          disabled={loading}
          onClick={() => void load()}
          className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
          重新扫描
        </button>
      </div>

      {/* Filters & Search */}
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-wrap gap-1.5 text-xs">
          {(
            [
              ["all", "全部来源"],
              ["agy", "Antigravity"],
              ["claude", "Claude Code"],
              ["codex", "Codex"],
            ] as const
          ).map(([id, label]) => (
            <button
              key={id}
              type="button"
              onClick={() => setSource(id)}
              className={`rounded-xl border px-3 py-1.5 font-medium transition ${
                source === id
                  ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                  : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="relative w-full sm:w-72">
          <Search className="pointer-events-none absolute top-1/2 left-3 h-3.5 w-3.5 -translate-y-1/2 text-[var(--fg-muted)]" />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="按标题 / 路径 / 模型筛选…"
            className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] py-1.5 pr-8 pl-8 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)]"
          />
          {query && (
            <button
              type="button"
              onClick={() => setQuery("")}
              className="absolute top-1/2 right-2.5 -translate-y-1/2 text-[var(--fg-muted)]"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          )}
        </div>
      </div>

      {loading && sessions.length === 0 ? (
        <div className="flex items-center justify-center py-16 text-xs text-[var(--fg-muted)]">
          <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
          正在扫描宿主机外部会话记录…
        </div>
      ) : filtered.length === 0 ? (
        <div className="luminous-glass rounded-2xl p-10 text-center text-xs text-[var(--fg-muted)]">
          未找到符合条件的外部会话记录
        </div>
      ) : (
        <div className="space-y-2.5">
          {filtered.map((item) => {
            const busy = importingId === item.externalId;
            const imported = Boolean(item.importedThreadId);
            return (
              <div
                key={`${item.source}:${item.externalId}`}
                className="luminous-glass flex flex-col justify-between gap-3 rounded-2xl p-4 text-xs sm:flex-row sm:items-center"
              >
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="rounded-md border border-[var(--accent-border)] bg-[var(--accent-soft)] px-1.5 py-0.5 font-mono-tabular text-[10px] font-semibold uppercase text-[var(--accent)]">
                      {item.source}
                    </span>
                    <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                      {item.title || "未命名外部会话"}
                    </span>
                    {imported && (
                      <span className="inline-flex items-center gap-1 rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 text-[10px] font-medium text-[var(--success)]">
                        <CheckCircle2 className="h-3 w-3" />
                        已接力导入
                      </span>
                    )}
                  </div>

                  {item.preview && (
                    <p className="line-clamp-2 text-[12px] text-[var(--fg-secondary)]">
                      {stripMarkdownForPreview(item.preview)}
                    </p>
                  )}

                  <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-[var(--fg-muted)]">
                    <span className="inline-flex items-center gap-1 truncate max-w-full font-mono-tabular">
                      <FolderGit2 className="h-3 w-3 shrink-0" />
                      {item.cwd}
                    </span>
                    {item.modelId && <span className="font-mono-tabular">{item.modelId}</span>}
                    <span className="font-mono-tabular">{item.messageCount} 条消息</span>
                    <span>{formatRelativeTime(item.updatedAt)}</span>
                  </div>
                </div>

                <div className="flex shrink-0 items-center">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void handleImport(item)}
                    className={`inline-flex items-center gap-1.5 rounded-xl px-3.5 py-2 text-xs font-medium transition disabled:opacity-50 ${
                      imported
                        ? "border border-[var(--border-strong)] bg-[var(--bg-card)] text-[var(--fg-primary)] hover:border-[var(--accent-border)]"
                        : "bg-[var(--accent)] text-white hover:bg-[var(--accent-hover)]"
                    }`}
                  >
                    {busy ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : imported ? (
                      <ArrowRight className="h-3.5 w-3.5" />
                    ) : (
                      <Download className="h-3.5 w-3.5" />
                    )}
                    {imported ? "打开会话" : "接力导入"}
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
