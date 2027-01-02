import { useEffect, useRef, useState } from "react";
import {
  ArrowLeft,
  Check,
  CheckCircle2,
  ExternalLink,
  Eye,
  GitMerge,
  GitPullRequest,
  Loader2,
  MessageSquare,
  RefreshCw,
  Sparkles,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { appConfirm } from "./AppDialog";
import { formatRelativeTime } from "../lib/format";
import type { PullRequestFilesDetailResponse, PullRequestInboxItem } from "../types/api";
import { MarkdownRenderer } from "./MarkdownRenderer";

interface PullRequestsViewProps {
  api: ApsisApiClient;
  onHandoffToAgent: (projectId: string, title: string, prompt: string) => Promise<void>;
}

export function PullRequestsView({ api, onHandoffToAgent }: PullRequestsViewProps) {
  const [stateFilter, setStateFilter] = useState<"open" | "all">("open");
  const [pulls, setPulls] = useState<PullRequestInboxItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [selected, setSelected] = useState<PullRequestInboxItem | null>(null);
  const [detail, setDetail] = useState<PullRequestFilesDetailResponse | null>(null);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [detailRetryNonce, setDetailRetryNonce] = useState(0);
  const [selectedFile, setSelectedFile] = useState<string | null>(null);
  const [reviewBody, setReviewBody] = useState("");
  const [actionBusy, setActionBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const detailReqSeqRef = useRef(0);

  async function loadList(force = false) {
    setLoading(true);
    try {
      const res = await api.listPullRequests(stateFilter, force);
      setPulls(res.pulls);
      if (res.pulls.length > 0 && !selected && typeof window !== "undefined" && window.innerWidth >= 768) {
        setSelected(res.pulls[0]);
      }
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "加载 PR 列表失败");
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadList(false);
  }, [stateFilter]);

  useEffect(() => {
    const reqSeq = ++detailReqSeqRef.current;
    if (!selected) {
      setDetail(null);
      setLoadingDetail(false);
      return;
    }
    setLoadingDetail(true);
    setDetail(null);
    setSelectedFile(null);
    api
      .getPullRequestFiles(selected.projectId, selected.number)
      .then((res) => {
        if (detailReqSeqRef.current !== reqSeq) return;
        setDetail(res);
        setSelectedFile(res.files[0]?.path ?? null);
      })
      .catch((err) => {
        if (detailReqSeqRef.current !== reqSeq) return;
        setDetail(null);
        setNotice(err instanceof Error ? err.message : "加载 PR 详情失败");
      })
      .finally(() => {
        if (detailReqSeqRef.current === reqSeq) {
          setLoadingDetail(false);
        }
      });
  }, [api, selected?.projectId, selected?.number, detailRetryNonce]);

  const activeFile = detail?.files.find((f) => f.path === selectedFile) ?? detail?.files[0] ?? null;

  async function toggleViewed(filePath: string, current: boolean) {
    if (!detail || !selected) return;
    const targetFile = detail.files.find((f) => f.path === filePath);
    try {
      await api.setPullRequestFileViewed(selected.projectId, selected.number, {
        repo: detail.repo.nameWithOwner,
        viewed: !current,
        files: [{ filePath, headSha: targetFile?.blobSha || detail.headSha }],
      });
      setDetail((prev) =>
        prev
          ? {
              ...prev,
              files: prev.files.map((f) =>
                f.path === filePath ? { ...f, viewed: !current, staleSinceViewed: false } : f,
              ),
            }
          : prev,
      );
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "更新文件已阅状态失败");
    }
  }

  async function submitReview(event: "APPROVE" | "COMMENT" | "REQUEST_CHANGES") {
    if (!selected) return;
    setActionBusy(true);
    setNotice(null);
    try {
      await api.submitPullRequestReview(selected.projectId, selected.number, {
        event,
        body: reviewBody.trim() || undefined,
      });
      setReviewBody("");
      setNotice(`已提交评审：${event}`);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "提交评审失败");
    } finally {
      setActionBusy(false);
    }
  }

  async function handleMerge() {
    if (!selected || !(await appConfirm(`确认以 Squash 方式合并 PR #${selected.number}？`))) return;
    setActionBusy(true);
    try {
      await api.mergePullRequest(selected.projectId, selected.number, "squash");
      setNotice(`PR #${selected.number} 已合并`);
      try {
        const refreshed = await api.getPullRequestFiles(selected.projectId, selected.number);
        setDetail(refreshed);
      } catch {
        setDetail((prev) => (prev ? { ...prev, pr: { ...prev.pr, state: "merged" } } : prev));
      }
      await loadList(true);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : "合并失败");
    } finally {
      setActionBusy(false);
    }
  }

  return (
    <div className="atelier-canvas flex h-full min-w-0 flex-1 overflow-hidden">
      {/* Left PR List */}
      <div
        className={`${selected ? "hidden md:flex" : "flex"} safe-top w-full shrink-0 flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] md:w-[340px]`}
      >
        <div className="flex items-center justify-between border-b border-[var(--border-subtle)] px-4 py-3">
          <div className="flex items-center gap-2">
            <GitPullRequest className="h-4 w-4 text-[var(--accent)]" />
            <h1 className="text-sm font-semibold">PR 审阅收件箱</h1>
            <span className="rounded-full bg-[var(--bg-card-alt)] px-2 py-0.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
              {pulls.length}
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
                {s === "open" ? "开放中" : "全部"}
              </button>
            ))}
            <button
              type="button"
              onClick={() => void loadList(true)}
              className="rounded-lg p-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            </button>
          </div>
        </div>

        {notice && !selected && (
          <div className="border-b border-[var(--border-subtle)] bg-[var(--accent-soft)] px-4 py-1.5 text-xs text-[var(--accent)] md:hidden">
            {notice}
          </div>
        )}

        <div className="flex-1 space-y-1.5 overflow-y-auto p-2.5">
          {loading && pulls.length === 0 && (
            <div className="flex items-center justify-center py-12 text-xs text-[var(--fg-muted)]">
              <Loader2 className="mr-2 h-4 w-4 animate-spin" />
              正在拉取跨项目 PR…
            </div>
          )}
          {!loading && pulls.length === 0 && (
            <div className="py-12 text-center text-xs text-[var(--fg-muted)]">暂无待审阅 PR</div>
          )}
          {pulls.map((pr) => {
            const active = selected?.projectId === pr.projectId && selected?.number === pr.number;
            return (
              <button
                key={`${pr.projectId}#${pr.number}`}
                type="button"
                onClick={() => setSelected(pr)}
                className={`block w-full rounded-2xl border p-3 text-left transition ${
                  active
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                }`}
              >
                <div className="flex items-center justify-between gap-2 text-[11px] text-[var(--fg-muted)]">
                  <span className="truncate font-mono-tabular">
                    {pr.projectName} · #{pr.number}
                  </span>
                  <span>{formatRelativeTime(pr.updatedAt)}</span>
                </div>
                <div className="mt-1 line-clamp-2 text-[13px] font-medium text-[var(--fg-primary)]">
                  {pr.isDraft && (
                    <span className="mr-1.5 rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10px] text-[var(--fg-muted)]">
                      Draft
                    </span>
                  )}
                  {pr.title}
                </div>
                <div className="mt-2 flex items-center justify-between text-[11px]">
                  <span className="truncate font-mono-tabular text-[var(--fg-muted)]">
                    {pr.headRefName} → {pr.baseRefName}
                  </span>
                  <span className="shrink-0 font-mono-tabular">
                    <span className="text-[var(--success)]">+{pr.additions}</span>{" "}
                    <span className="text-[var(--danger)]">-{pr.deletions}</span>
                  </span>
                </div>
              </button>
            );
          })}
        </div>
      </div>

      {/* Right PR Review Detail */}
      <div className={`${selected ? "flex" : "hidden md:flex"} min-w-0 flex-1 flex-col overflow-hidden`}>
        {notice && (
          <div className="border-b border-[var(--border-subtle)] bg-[var(--accent-soft)] px-4 py-1.5 text-xs text-[var(--accent)] sm:px-5">
            {notice}
          </div>
        )}
        {!selected ? (
          <div className="flex flex-1 items-center justify-center text-sm text-[var(--fg-muted)]">
            选择左侧 PR 开始审阅
          </div>
        ) : loadingDetail ? (
          <>
            <header className="luminous-glass safe-top flex items-center gap-2 border-x-0 border-t-0 px-3.5 py-2.5 md:hidden">
              <button
                type="button"
                aria-label="返回 PR 列表"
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
              正在读取变更文件与评审记录…
            </div>
          </>
        ) : detail ? (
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
                      #{detail.pr.number} {detail.pr.title}
                    </h2>
                    <a
                      href={detail.pr.url}
                      target="_blank"
                      rel="noreferrer"
                      className="shrink-0 text-[var(--fg-muted)] hover:text-[var(--accent)]"
                    >
                      <ExternalLink className="h-4 w-4" />
                    </a>
                  </div>
                  <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-[11px] text-[var(--fg-muted)] sm:gap-2 sm:text-xs">
                    <span>{detail.pr.author}</span>
                    <span>·</span>
                    <span className="font-mono-tabular">
                      {detail.pr.headRefName} → {detail.pr.baseRefName}
                    </span>
                    <span>·</span>
                    <span>
                      已阅 {detail.files.filter((f) => f.viewed).length}/{detail.files.length} 文件
                    </span>
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() =>
                    void onHandoffToAgent(
                      selected.projectId,
                      `审阅 PR #${selected.number}: ${selected.title}`,
                      `请帮我审阅并排查 PR #${selected.number}（${selected.title}，分支 ${selected.headRefName} → ${selected.baseRefName}），指出潜在风险或直接给出修复建议。`,
                    )
                  }
                  className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--accent)]"
                >
                  <Sparkles className="h-3.5 w-3.5" />
                  交办 Agent 审阅
                </button>
                {detail.pr.state.toLowerCase() === "open" && (
                  <button
                    type="button"
                    disabled={actionBusy}
                    onClick={() => void handleMerge()}
                    className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--success)]/90 px-3 py-1.5 text-xs font-medium text-black hover:opacity-90 disabled:opacity-45"
                  >
                    <GitMerge className="h-3.5 w-3.5" />
                    合并 PR
                  </button>
                )}
              </div>
            </header>

            <div className="flex min-h-0 flex-1 flex-col overflow-hidden lg:flex-row">
              {/* File Tree */}
              <div className="max-h-40 shrink-0 overflow-y-auto border-b border-[var(--border-subtle)] bg-[var(--bg-shell)]/60 p-2 text-xs lg:max-h-none lg:w-64 lg:border-r lg:border-b-0">
                <div className="mb-1.5 px-2 text-[11px] font-medium text-[var(--fg-muted)]">
                  变更文件 ({detail.files.length})
                </div>
                {detail.files.map((f) => (
                  <div
                    key={f.path}
                    onClick={() => setSelectedFile(f.path)}
                    className={`mb-1 flex cursor-pointer items-center justify-between gap-1.5 rounded-xl px-2 py-1.5 ${
                      activeFile?.path === f.path
                        ? "bg-[var(--accent-soft)] text-[var(--fg-primary)]"
                        : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)]"
                    }`}
                  >
                    <span className="min-w-0 flex-1 truncate font-mono-tabular text-[11.5px]">{f.path}</span>
                    <button
                      type="button"
                      title={f.viewed ? "标记为未阅" : "标记已阅"}
                      onClick={(e) => {
                        e.stopPropagation();
                        void toggleViewed(f.path, f.viewed);
                      }}
                      className={`rounded p-1 ${f.viewed ? "text-[var(--success)]" : "text-[var(--fg-muted)]"}`}
                    >
                      {f.viewed ? <CheckCircle2 className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                    </button>
                  </div>
                ))}
              </div>

              {/* Diff + Description + Review Box */}
              <div className="flex min-w-0 flex-1 flex-col overflow-hidden">
                <div className="min-h-0 flex-1 overflow-y-auto p-4 space-y-4">
                  {detail.pr.body && (
                    <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-4">
                      <div className="mb-2 text-xs font-semibold text-[var(--fg-muted)]">PR 说明</div>
                      <MarkdownRenderer markdown={detail.pr.body} />
                    </div>
                  )}

                  {activeFile && (
                    <div className="overflow-hidden rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-code)]">
                      <div className="flex items-center justify-between border-b border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2 text-xs">
                        <span className="font-mono-tabular font-medium text-[var(--fg-primary)]">
                          {activeFile.path}
                        </span>
                        <span className="font-mono-tabular">
                          <span className="text-[var(--success)]">+{activeFile.additions}</span>{" "}
                          <span className="text-[var(--danger)]">-{activeFile.deletions}</span>
                        </span>
                      </div>
                      <div className="overflow-x-auto p-2 font-mono-tabular text-[12px] leading-relaxed">
                        {(activeFile.patch || "（无文本 Patch）").split("\n").map((line, i) => {
                          const cls = line.startsWith("+")
                            ? "bg-[var(--diff-add-bg)] text-[var(--success)]"
                            : line.startsWith("-")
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
                    </div>
                  )}
                </div>

                {/* Review Submit Footer */}
                <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-shell)] px-3 py-2.5 sm:px-4 sm:py-3">
                  <div className="flex flex-col gap-2 sm:flex-row sm:items-end">
                    <textarea
                      value={reviewBody}
                      onChange={(e) => setReviewBody(e.target.value)}
                      rows={2}
                      placeholder="输入评审意见（可选）…"
                      className="flex-1 resize-none rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                    />
                    <div className="flex shrink-0 justify-end gap-1.5">
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={() => void submitReview("COMMENT")}
                        className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] hover:bg-[var(--bg-card-alt)]"
                      >
                        <MessageSquare className="h-3.5 w-3.5" />
                        评论
                      </button>
                      <button
                        type="button"
                        disabled={actionBusy}
                        onClick={() => void submitReview("APPROVE")}
                        className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-3.5 py-2 text-xs font-medium text-white hover:bg-[var(--accent-hover)]"
                      >
                        <Check className="h-3.5 w-3.5" />
                        Approve
                      </button>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </>
        ) : (
          <>
            <header className="luminous-glass safe-top flex items-center gap-2 border-x-0 border-t-0 px-3.5 py-2.5 md:hidden">
              <button
                type="button"
                aria-label="返回 PR 列表"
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
              <span>{notice || `未能加载 PR #${selected.number} 的详情`}</span>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setSelected(null)}
                  className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 text-[var(--fg-secondary)] md:hidden"
                >
                  返回列表
                </button>
                <button
                  type="button"
                  onClick={() => setDetailRetryNonce((n) => n + 1)}
                  className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  重新加载
                </button>
              </div>
            </div>
          </>
        )}
      </div>
    </div>
  );
}
