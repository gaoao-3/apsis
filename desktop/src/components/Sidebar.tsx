import React, { useMemo, useState } from "react";
import { Archive, Pin, Plus, RefreshCw, Search, Trash2, AlertTriangle } from "lucide-react";
import type { ThreadSummary } from "../types";

interface SidebarProps {
  threads: readonly ThreadSummary[];
  selectedThreadId: string | null;
  loading: boolean;
  onSelectThread: (id: string) => void;
  onNewThread: () => void;
  onRefresh: () => void;
  onTogglePin: (thread: ThreadSummary) => void;
  onToggleArchive: (thread: ThreadSummary) => void;
  onDeleteThread: (thread: ThreadSummary) => void;
}

function formatRelativeTime(iso: string): string {
  const ts = Date.parse(iso);
  if (!Number.isFinite(ts)) return "";
  const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
  if (diffSec < 60) return "刚刚";
  if (diffSec < 3600) return `${Math.floor(diffSec / 60)}m`;
  if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}h`;
  return `${Math.floor(diffSec / 86400)}d`;
}

export const Sidebar: React.FC<SidebarProps> = ({
  threads,
  selectedThreadId,
  loading,
  onSelectThread,
  onNewThread,
  onRefresh,
  onTogglePin,
  onToggleArchive,
  onDeleteThread,
}) => {
  const [query, setQuery] = useState("");

  const grouped = useMemo(() => {
    const q = query.trim().toLowerCase();
    const filtered = q
      ? threads.filter(
          (t) =>
            t.title.toLowerCase().includes(q) ||
            (t.projectName || "").toLowerCase().includes(q) ||
            t.cwd.toLowerCase().includes(q) ||
            (t.branch || "").toLowerCase().includes(q),
        )
      : threads;

    const sorted = [...filtered].sort((a, b) => {
      const pinA = a.pinnedAt ? 1 : 0;
      const pinB = b.pinnedAt ? 1 : 0;
      if (pinA !== pinB) return pinB - pinA;
      return Date.parse(b.updatedAt) - Date.parse(a.updatedAt);
    });

    const map = new Map<string, ThreadSummary[]>();
    for (const t of sorted) {
      const key = t.projectName?.trim() || t.cwd.split(/[\\/]/).filter(Boolean).pop() || "未分类";
      const list = map.get(key) ?? [];
      list.push(t);
      map.set(key, list);
    }
    return Array.from(map.entries());
  }, [threads, query]);

  return (
    <aside className="sidebar">
      <div className="sidebar-head">
        <div className="sidebar-actions">
          <button className="btn btn-primary" style={{ flex: 1 }} onClick={onNewThread}>
            <Plus size={14} /> 新建会话
          </button>
          <button
            className="btn"
            style={{ width: 34, padding: 0 }}
            onClick={onRefresh}
            title="刷新会话列表"
            disabled={loading}
          >
            <RefreshCw size={14} className={loading ? "spin" : ""} />
          </button>
        </div>

        <div className="search-box">
          <Search size={13} />
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="搜索会话 / 项目 / 分支…"
          />
        </div>
      </div>

      <div className="thread-list">
        {grouped.length === 0 ? (
          <div style={{ padding: "28px 12px", textAlign: "center", fontSize: 12, color: "var(--text-dim)" }}>
            {query ? "没有匹配的会话" : "暂无会话，点击上方「新建会话」开始"}
          </div>
        ) : (
          grouped.map(([groupName, items]) => (
            <div key={groupName} className="project-group">
              <div className="project-group-title">
                <span>{groupName}</span>
                <span>{items.length}</span>
              </div>
              {items.map((thread) => {
                const selected = thread.id === selectedThreadId;
                return (
                  <div
                    key={thread.id}
                    className={`thread-item ${selected ? "selected" : ""}`}
                    onClick={() => onSelectThread(thread.id)}
                  >
                    <div className="thread-item-top">
                      <span className={`status-dot ${thread.status}`} title={thread.status} />
                      <span className="thread-item-title">{thread.title}</span>
                      {thread.pendingRequest && (
                        <span title="等待你的审批/输入" style={{ color: "var(--warn)", display: "inline-flex" }}>
                          <AlertTriangle size={13} />
                        </span>
                      )}
                      {thread.pinnedAt && (
                        <Pin size={11} style={{ color: "var(--accent)", flexShrink: 0 }} />
                      )}
                      <div className="thread-item-hover-actions" onClick={(e) => e.stopPropagation()}>
                        <button
                          className="icon-btn"
                          style={{ height: 22, minWidth: 22, padding: 0 }}
                          title={thread.pinnedAt ? "取消置顶" : "置顶"}
                          onClick={() => onTogglePin(thread)}
                        >
                          <Pin size={12} />
                        </button>
                        <button
                          className="icon-btn"
                          style={{ height: 22, minWidth: 22, padding: 0 }}
                          title={thread.archivedAt ? "取消归档" : "归档"}
                          onClick={() => onToggleArchive(thread)}
                        >
                          <Archive size={12} />
                        </button>
                        <button
                          className="icon-btn"
                          style={{ height: 22, minWidth: 22, padding: 0 }}
                          title="删除会话"
                          onClick={() => onDeleteThread(thread)}
                        >
                          <Trash2 size={12} />
                        </button>
                      </div>
                    </div>

                    <div className="thread-item-meta">
                      <span className={`engine-badge ${thread.engine}`}>{thread.engine}</span>
                      {thread.branch && (
                        <span
                          className="mono"
                          style={{
                            maxWidth: 110,
                            overflow: "hidden",
                            textOverflow: "ellipsis",
                            whiteSpace: "nowrap",
                          }}
                        >
                          {thread.branch}
                        </span>
                      )}
                      <span style={{ marginLeft: "auto" }}>{formatRelativeTime(thread.updatedAt)}</span>
                    </div>
                  </div>
                );
              })}
            </div>
          ))
        )}
      </div>
    </aside>
  );
};
