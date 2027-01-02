import { useEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  CheckCircle2,
  CircleDot,
  ExternalLink,
  Loader2,
  Plus,
  RefreshCw,
  Send,
  Sparkles,
  X,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { formatRelativeTime } from "../lib/format";
import type { IssueDetailResponse, IssueInboxItem, ProjectRecord } from "../types/api";
import { MarkdownRenderer } from "./MarkdownRenderer";

interface IssuesViewProps {
  api: ApsisApiClient;
  projects: ProjectRecord[];
  onHandoffIssue: (projectId: string, title: string, prompt: string) => Promise<void>;
}

export function IssuesView({ api, projects, onHandoffIssue }: IssuesViewProps) {
  const [stateFilter, setStateFilter] = useState<"open" | "all">("open");
  const [issues, setIssues] = useState<IssueInboxItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState<IssueInboxItem | null>(null);
  const [detail, setDetail] = useState<IssueDetailResponse | null>(null);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [detailRetryNonce, setDetailRetryNonce] = useState(0);
  const [notice, setNotice] = useState<string | null>(null);
  const [commentText, setCommentText] = useState("");
  const [busy, setBusy] = useState(false);
  const [showCreate, setShowCreate] = useState(false);
  const [newProjectId, setNewProjectId] = useState(projects[0]?.id || "");
  const [newTitle, setNewTitle] = useState("");
  const [newBody, setNewBody] = useState("");
  const detailReqSeqRef = useRef(0);

  useEffect(() => {
    if (!newProjectId && projects.length > 0) {
      setNewProjectId(projects[0].id);
    }
  }, [projects, newProjectId]);

  async function loadList(force = false) {
    setLoading(true);
    try {
      const res = await api.listIssues(stateFilter, force);
      setIssues(res.issues);
      if (res.issues.length > 0 && !selected && (typeof window === "undefined" || window.innerWidth >= 768)) {
        setSelected(res.issues[0]);
      }
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "加载 Issues 列表失败");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadList(false);
  }, [stateFilter]);

  useEffect(() => {
    if (!selected || !selected.projectId) {
      setDetail(null);
      setLoadingDetail(false);
      return;
    }
    const reqId = ++detailReqSeqRef.current;
    setLoadingDetail(true);
    setDetail(null);
    setNotice(null);
    api
      .getIssueDetail(selected.projectId, selected.number)
      .then((res) => {
        if (detailReqSeqRef.current === reqId) setDetail(res);
      })
      .catch((err) => {
        if (detailReqSeqRef.current === reqId) {
          setDetail(null);
          setNotice(err instanceof Error ? err.message : "加载 Issue 详情失败");
        }
      })
      .finally(() => {
        if (detailReqSeqRef.current === reqId) setLoadingDetail(false);
      });
  }, [api, selected?.projectId, selected?.number, detailRetryNonce]);

  async function submitComment() {
    if (!selected || !commentText.trim() || busy) return;
    setBusy(true);
    setNotice(null);
    try {
      await api.commentIssue(selected.projectId, selected.number, commentText.trim());
      setCommentText("");
      const updated = await api.getIssueDetail(selected.projectId, selected.number);
      setDetail(updated);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "提交评论失败");
    } finally {
      setBusy(false);
    }
  }

  async function handleToggleIssueState() {
    if (!detail || busy) return;
    setBusy(true);
    setNotice(null);
    try {
      const nextState = detail.issue.state.toLowerCase() === "open" ? "closed" : "open";
      await api.updateIssueState(detail.projectId, detail.issue.number, nextState);
      const [updated] = await Promise.all([
        api.getIssueDetail(detail.projectId, detail.issue.number),
        loadList(true),
      ]);
      setDetail(updated);
      setNotice(nextState === "closed" ? "已关闭 Issue" : "已重新打开 Issue");
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "更新 Issue 状态失败");
    } finally {
      setBusy(false);
    }
  }

  async function handleCreateIssue() {
    const targetProjectId = newProjectId || projects[0]?.id || "";
    if (!targetProjectId || !newTitle.trim() || busy) return;
    setBusy(true);
    setNotice(null);
    try {
      const res = await api.createIssue(targetProjectId, {
        title: newTitle.trim(),
        body: newBody.trim() || undefined,
      });
      setShowCreate(false);
      setNewTitle("");
      setNewBody("");
      await loadList(true);
      setSelected({
        ...res.issue,
        projectId: res.issue.projectId || targetProjectId,
      });
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "创建 Issue 失败");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="atelier-canvas flex h-full min-w-0 flex-1 overflow-hidden">
      <div
        className={`${selected ? "hidden md:flex" : "flex"} safe-top w-full shrink-0 flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] md:w-[340px]`}
      >
        <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-4 py-3">
          <div className="flex items-center gap-2">
            <CircleDot className="h-4 w-4 text-[var(--accent)]" />
            <h1 className="text-sm font-semibold">Issues 收件箱</h1>
            <span className="rounded-full bg-[var(--bg-card-alt)] px-2 py-0.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
              {issues.length}
            </span>
          </div>
          <div className="flex items-center gap-1">
            {(["open", "all"] as const).map((s) => (
              <button
                key={s}
                type="button"
                onClick={() => setStateFilter(s)}
                className={`rounded-lg px-2 py-1 text-[11px] font-medium ${
                  stateFilter === s ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "text-[var(--fg-muted)]"
                }`}
              >
                {s === "open" ? "开放" : "全部"}
              </button>
            ))}
            <button
              type="button"
              onClick={() => setShowCreate(true)}
              title="新建 Issue"
              className="rounded-lg bg-[var(--accent-soft)] p-1 text-[var(--accent)]"
            >
              <Plus className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              onClick={() => void loadList(true)}
              className="rounded-lg p-1 text-[var(--fg-secondary)]"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            </button>
          </div>
        </div>

        <div className="flex-1 space-y-1.5 overflow-y-auto p-2.5">
          {loading && issues.length === 0 && (
            <div className="flex items-center justify-center py-12 text-xs text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin" />
              正在拉取跨项目 Issues…
            </div>
          )}
          {!loading && issues.length === 0 && (
            <div className="py-12 text-center text-xs text-[var(--fg-muted)]">暂无 Issue</div>
          )}
          {issues.map((issue) => {
            const active = selected?.projectId === issue.projectId && selected?.number === issue.number;
            return (
              <button
                key={`${issue.projectId}#${issue.number}`}
                type="button"
                onClick={() => setSelected(issue)}
                className={`block w-full rounded-2xl border p-3 text-left transition ${
                  active
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                }`}
              >
                <div className="flex items-center justify-between text-[11px] text-[var(--fg-muted)]">
                  <span className="truncate font-mono-tabular">
                    {issue.projectName} · #{issue.number}
                  </span>
                  <span>{formatRelativeTime(issue.updatedAt)}</span>
                </div>
                <div className="mt-1 line-clamp-2 text-[13px] font-medium text-[var(--fg-primary)]">
                  {issue.title}
                </div>
                {issue.labels.length > 0 && (
                  <div className="mt-1.5 flex flex-wrap gap-1">
                    {issue.labels.slice(0, 3).map((lb) => (
                      <span
                        key={lb}
                        className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10px] text-[var(--fg-secondary)]"
                      >
                        {lb}
                      </span>
                    ))}
                  </div>
                )}
              </button>
            );
          })}
        </div>
      </div>

      <div className={`${selected ? "flex" : "hidden md:flex"} min-w-0 flex-1 flex-col overflow-hidden`}>
        {notice && (
          <div className="border-b border-[var(--border-subtle)] bg-[var(--accent-soft)] px-4 py-1.5 text-xs text-[var(--accent)]">
            {notice}
          </div>
        )}
        {!selected ? (
          <div className="flex flex-1 items-center justify-center text-sm text-[var(--fg-muted)]">
            选择左侧 Issue 查看详情与评论
          </div>
        ) : loadingDetail ? (
          <>
            <header className="luminous-glass safe-top flex items-center gap-2 border-x-0 border-t-0 px-3.5 py-2.5 md:hidden">
              <button
                type="button"
                aria-label="返回 Issues 列表"
                onClick={() => setSelected(null)}
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
              >
                <ArrowLeft className="h-4 w-4" />
              </button>
              <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                #{selected.number} {selected.title}
              </span>
            </header>
            <div className="flex flex-1 items-center justify-center text-xs text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin" />
              正在加载 Issue 详情…
            </div>
          </>
        ) : !detail ? (
          <>
            <header className="luminous-glass safe-top flex items-center gap-2 border-x-0 border-t-0 px-3.5 py-2.5 md:hidden">
              <button
                type="button"
                aria-label="返回 Issues 列表"
                onClick={() => setSelected(null)}
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
              >
                <ArrowLeft className="h-4 w-4" />
              </button>
              <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                #{selected.number} {selected.title}
              </span>
            </header>
            <div className="flex flex-1 flex-col items-center justify-center gap-3 p-6 text-center text-xs text-[var(--fg-muted)]">
              <div>{notice || "未能加载 Issue 详情"}</div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setSelected(null)}
                  className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-xs font-medium text-[var(--fg-secondary)] md:hidden"
                >
                  返回列表
                </button>
                <button
                  type="button"
                  onClick={() => setDetailRetryNonce((n) => n + 1)}
                  className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-xs font-medium text-white"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  重新加载
                </button>
              </div>
            </div>
          </>
        ) : (
          <>
            <header className="luminous-glass safe-top flex flex-wrap items-center justify-between gap-2.5 border-x-0 border-t-0 px-3.5 py-2.5 sm:px-5 sm:py-3">
              <div className="flex min-w-0 items-start gap-2">
                <button
                  type="button"
                  onClick={() => setSelected(null)}
                  className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] md:hidden"
                >
                  <ArrowLeft className="h-4 w-4" />
                </button>
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)] sm:text-base">
                      #{detail.issue.number} {detail.issue.title}
                    </h2>
                    <a
                      href={detail.issue.url}
                      target="_blank"
                      rel="noreferrer"
                      className="shrink-0 text-[var(--fg-muted)] hover:text-[var(--accent)]"
                    >
                      <ExternalLink className="h-4 w-4" />
                    </a>
                  </div>
                  <div className="mt-0.5 truncate text-[11px] text-[var(--fg-muted)] sm:text-xs">
                    {detail.issue.author} · {detail.repo.nameWithOwner} · {detail.issue.state}
                  </div>
                </div>
              </div>
              <div className="flex flex-wrap shrink-0 items-center gap-2">
                <button
                  type="button"
                  onClick={() =>
                    void onHandoffIssue(
                      detail.projectId,
                      `Issue #${detail.issue.number}: ${detail.issue.title}`,
                      `请处理 Issue #${detail.issue.number}：${detail.issue.title}\n\n${detail.issue.body || ""}`,
                    )
                  }
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)]"
                >
                  <Sparkles className="h-3.5 w-3.5" />
                  Worktree 交办 Agent
                </button>
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleToggleIssueState()}
                  className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-45"
                >
                  <CheckCircle2 className="h-3.5 w-3.5" />
                  {detail.issue.state.toLowerCase() === "open" ? "关闭" : "重开"}
                </button>
              </div>
            </header>

            <div className="flex-1 space-y-4 overflow-y-auto p-5">
              <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-4">
                <MarkdownRenderer markdown={detail.issue.body || "（无正文说明）"} />
              </div>
              {detail.comments.map((c) => (
                <div key={c.id} className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)]/70 p-4">
                  <div className="mb-2 flex items-center justify-between text-xs text-[var(--fg-muted)]">
                    <span className="font-medium text-[var(--fg-primary)]">{c.author}</span>
                    <span>{formatRelativeTime(c.createdAt)}</span>
                  </div>
                  <MarkdownRenderer markdown={c.body} />
                </div>
              ))}
            </div>

            <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-shell)] px-5 py-3">
              <div className="flex items-end gap-2">
                <textarea
                  value={commentText}
                  onChange={(e) => setCommentText(e.target.value)}
                  rows={2}
                  placeholder="发表评论…"
                  className="flex-1 resize-none rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                />
                <button
                  type="button"
                  disabled={busy || !commentText.trim()}
                  onClick={() => void submitComment()}
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-4 py-2 text-xs font-medium text-white disabled:opacity-45"
                >
                  <Send className="h-3.5 w-3.5" />
                  回复
                </button>
              </div>
            </div>
          </>
        )}
      </div>

      {showCreate && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs" onClick={() => setShowCreate(false)}>
          <div className="luminous-glass animate-bloom w-full max-w-md space-y-3 rounded-2xl p-5 text-xs" onClick={(e) => e.stopPropagation()}>
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-semibold">新建 Issue</h3>
              <button type="button" onClick={() => setShowCreate(false)} className="text-[var(--fg-muted)]">
                <X className="h-4 w-4" />
              </button>
            </div>
            <select
              value={newProjectId}
              onChange={(e) => setNewProjectId(e.target.value)}
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)]"
            >
              {projects.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </select>
            <input
              type="text"
              value={newTitle}
              onChange={(e) => setNewTitle(e.target.value)}
              placeholder="Issue 标题"
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
            />
            <textarea
              value={newBody}
              onChange={(e) => setNewBody(e.target.value)}
              rows={4}
              placeholder="详细描述（支持 Markdown）…"
              className="w-full resize-none rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
            />
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setShowCreate(false)} className="rounded-xl border border-[var(--border-subtle)] px-3.5 py-2 text-[var(--fg-secondary)]">
                取消
              </button>
              <button
                type="button"
                disabled={busy || !newTitle.trim()}
                onClick={() => void handleCreateIssue()}
                className="rounded-xl bg-[var(--accent)] px-4 py-2 font-medium text-white disabled:opacity-45"
              >
                提交创建
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
