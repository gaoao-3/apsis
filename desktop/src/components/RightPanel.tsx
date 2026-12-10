import React, { useEffect, useRef, useState } from "react";
import { Terminal as XTerm } from "@xterm/xterm";
import { FitAddon } from "@xterm/addon-fit";
import "@xterm/xterm/css/xterm.css";
import {
  Activity,
  ArrowDown,
  ArrowUp,
  ChevronLeft,
  FileCode2,
  Folder,
  GitBranch,
  GitCommitHorizontal,
  RefreshCw,
  RotateCcw,
  Save,
  Search,
  TerminalSquare,
  Trash2,
} from "lucide-react";
import type {
  CodeSearchMatch,
  ContextStats,
  FileEntry,
  FilePreview,
  GitDiffFile,
  GitStatusReport,
} from "../types";
import type { DaemonApiClient } from "../lib/api";

export type RightPanelTab = "git" | "files" | "terminal" | "status";

interface RightPanelProps {
  open: boolean;
  tab: RightPanelTab;
  onTabChange: (tab: RightPanelTab) => void;
  api: DaemonApiClient;
  threadId: string;
  contextStats: ContextStats;
  terminalChunkRef: React.MutableRefObject<((chunk: string) => void) | null>;
  onToast: (msg: string) => void;
}

const GitTab: React.FC<{ api: DaemonApiClient; threadId: string; onToast: (msg: string) => void }> = ({
  api,
  threadId,
  onToast,
}) => {
  const [status, setStatus] = useState<GitStatusReport | null>(null);
  const [branches, setBranches] = useState<string[]>([]);
  const [diffs, setDiffs] = useState<GitDiffFile[]>([]);
  const [selectedFile, setSelectedFile] = useState<string | null>(null);
  const [commitMsg, setCommitMsg] = useState("");
  const [loading, setLoading] = useState(false);

  const load = async () => {
    setLoading(true);
    try {
      const [st, df] = await Promise.all([api.getGitStatus(threadId), api.getGitDiff(threadId)]);
      setStatus(st.status);
      setBranches(st.branches || []);
      setDiffs(df.files || []);
    } catch (err) {
      onToast(err instanceof Error ? err.message : "加载 Git 状态失败");
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void load();
  }, [threadId]);

  const activeDiff = diffs.find((d) => d.path === selectedFile) ?? diffs[0] ?? null;

  return (
    <div className="panel-scroll" style={{ display: "flex", flexDirection: "column", gap: 10 }}>
      <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
        <select
          className="select-pill"
          style={{ flex: 1, maxWidth: "none" }}
          value={status?.branch || ""}
          onChange={async (e) => {
            if (!e.target.value) return;
            try {
              await api.checkoutGitBranch(threadId, e.target.value);
              onToast(`已切换分支 ${e.target.value}`);
              await load();
            } catch (err) {
              onToast(err instanceof Error ? err.message : "切换分支失败");
            }
          }}
        >
          {branches.map((b) => (
            <option key={b} value={b}>
              {b}
            </option>
          ))}
        </select>
        <button
          className="icon-btn"
          title="Pull (Rebase)"
          onClick={async () => {
            try {
              await api.pullGit(threadId);
              onToast("Pull 完成");
              await load();
            } catch (err) {
              onToast(err instanceof Error ? err.message : "Pull 失败");
            }
          }}
        >
          <ArrowDown size={14} />
        </button>
        <button
          className="icon-btn"
          title="Push"
          onClick={async () => {
            try {
              await api.pushGit(threadId);
              onToast("Push 完成");
              await load();
            } catch (err) {
              onToast(err instanceof Error ? err.message : "Push 失败");
            }
          }}
        >
          <ArrowUp size={14} />
        </button>
        <button className="icon-btn" title="刷新" onClick={() => void load()} disabled={loading}>
          <RefreshCw size={14} />
        </button>
      </div>

      {!status?.isRepo ? (
        <div style={{ fontSize: 12.5, color: "var(--text-muted)", padding: 14, textAlign: "center" }}>
          当前工作目录不是 Git 仓库
        </div>
      ) : (
        <>
          <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
            <div style={{ fontSize: 11.5, color: "var(--text-muted)", display: "flex", justifyContent: "space-between" }}>
              <span>工作区变更（{status.files.length}）</span>
              <span className="mono">
                ↑{status.ahead} ↓{status.behind}
              </span>
            </div>
            {status.files.length === 0 ? (
              <div style={{ fontSize: 12, color: "var(--text-dim)", padding: "8px 4px" }}>工作区干净</div>
            ) : (
              status.files.map((f) => (
                <div
                  key={f.path}
                  onClick={() => setSelectedFile(f.path)}
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: 6,
                    padding: "5px 8px",
                    borderRadius: 7,
                    cursor: "pointer",
                    background:
                      (activeDiff?.path || selectedFile) === f.path ? "var(--accent-bg)" : "var(--bg-card)",
                    border: "1px solid var(--border)",
                    fontSize: 12,
                  }}
                >
                  <span className="engine-badge">{f.status}</span>
                  <span className="mono" style={{ flex: 1, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                    {f.path}
                  </span>
                  <button
                    className="btn btn-sm"
                    style={{ height: 22, padding: "0 6px", fontSize: 11 }}
                    onClick={async (e) => {
                      e.stopPropagation();
                      try {
                        await api.stageGitFile(threadId, f.path, f.staged && !f.unstaged);
                        await load();
                      } catch (err) {
                        onToast(err instanceof Error ? err.message : "暂存操作失败");
                      }
                    }}
                  >
                    {f.staged && !f.unstaged ? "取消暂存" : "暂存"}
                  </button>
                  <button
                    className="icon-btn"
                    style={{ height: 22, minWidth: 22, padding: 0 }}
                    title="丢弃更改"
                    onClick={async (e) => {
                      e.stopPropagation();
                      try {
                        await api.discardGitFile(threadId, f.path);
                        onToast(`已还原 ${f.path}`);
                        await load();
                      } catch (err) {
                        onToast(err instanceof Error ? err.message : "丢弃失败");
                      }
                    }}
                  >
                    <Trash2 size={12} />
                  </button>
                </div>
              ))
            )}
          </div>

          {status.files.length > 0 && (
            <div style={{ display: "flex", gap: 6 }}>
              <input
                value={commitMsg}
                onChange={(e) => setCommitMsg(e.target.value)}
                placeholder="输入 Commit 信息…"
                style={{
                  flex: 1,
                  height: 30,
                  padding: "0 9px",
                  borderRadius: 7,
                  border: "1px solid var(--border)",
                  background: "var(--bg-input)",
                  fontSize: 12.5,
                }}
              />
              <button
                className="btn btn-primary btn-sm"
                style={{ height: 30 }}
                disabled={!commitMsg.trim()}
                onClick={async () => {
                  try {
                    await api.commitGit(threadId, commitMsg.trim(), false);
                    setCommitMsg("");
                    onToast("Commit 成功");
                    await load();
                  } catch (err) {
                    onToast(err instanceof Error ? err.message : "Commit 失败");
                  }
                }}
              >
                <GitCommitHorizontal size={13} /> 提交
              </button>
            </div>
          )}

          {activeDiff && (
            <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
              <div className="mono" style={{ fontSize: 11.5, color: "var(--text-muted)" }}>
                Diff: {activeDiff.path} (+{activeDiff.insertions} -{activeDiff.deletions})
              </div>
              <div className="diff-view">
                {activeDiff.patch.split("\n").map((line, i) => {
                  const cls = line.startsWith("@@")
                    ? "hunk"
                    : line.startsWith("+") && !line.startsWith("+++")
                      ? "add"
                      : line.startsWith("-") && !line.startsWith("---")
                        ? "del"
                        : "";
                  return (
                    <div key={i} className={`diff-line ${cls}`}>
                      {line || " "}
                    </div>
                  );
                })}
              </div>
            </div>
          )}
        </>
      )}
    </div>
  );
};

const FilesTab: React.FC<{ api: DaemonApiClient; threadId: string; onToast: (msg: string) => void }> = ({
  api,
  threadId,
  onToast,
}) => {
  const [relPath, setRelPath] = useState("");
  const [entries, setEntries] = useState<FileEntry[]>([]);
  const [preview, setPreview] = useState<FilePreview | null>(null);
  const [editContent, setEditContent] = useState("");
  const [dirty, setDirty] = useState(false);
  const [grepQuery, setGrepQuery] = useState("");
  const [grepResults, setGrepResults] = useState<CodeSearchMatch[] | null>(null);
  const [saving, setSaving] = useState(false);

  const loadTree = async (targetPath: string) => {
    try {
      const res = await api.getFileTree(threadId, targetPath);
      setRelPath(res.path);
      setEntries(res.entries);
      setGrepResults(null);
    } catch (err) {
      onToast(err instanceof Error ? err.message : "加载目录失败");
    }
  };

  const openFile = async (path: string) => {
    try {
      const res = await api.getFileContent(threadId, path);
      setPreview(res);
      setEditContent(res.content ?? "");
      setDirty(false);
    } catch (err) {
      onToast(err instanceof Error ? err.message : "读取文件失败");
    }
  };

  useEffect(() => {
    setPreview(null);
    void loadTree("");
  }, [threadId]);

  const parentDir = relPath.includes("/") ? relPath.split("/").slice(0, -1).join("/") : "";

  return (
    <div className="panel-scroll" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
      <form
        onSubmit={async (e) => {
          e.preventDefault();
          if (!grepQuery.trim()) {
            setGrepResults(null);
            return;
          }
          try {
            const res = await api.grepFiles(threadId, grepQuery.trim());
            setGrepResults(res.matches);
          } catch (err) {
            onToast(err instanceof Error ? err.message : "搜索失败");
          }
        }}
        className="search-box"
      >
        <Search size={13} />
        <input
          value={grepQuery}
          onChange={(e) => setGrepQuery(e.target.value)}
          placeholder="代码全文搜索（Enter 执行 grep）"
        />
      </form>

      {preview ? (
        <div style={{ display: "flex", flexDirection: "column", gap: 6, flex: 1 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
            <button className="btn btn-sm" onClick={() => setPreview(null)}>
              <ChevronLeft size={13} /> 返回
            </button>
            <span className="mono" style={{ flex: 1, fontSize: 11.5, overflow: "hidden", textOverflow: "ellipsis" }}>
              {preview.relativePath}
            </span>
            {!preview.isBinary && !preview.truncated && (
              <button
                className="btn btn-primary btn-sm"
                disabled={!dirty || saving}
                onClick={async () => {
                  setSaving(true);
                  try {
                    const res = await api.saveFileContent(
                      threadId,
                      preview.relativePath,
                      editContent,
                      preview.sha256,
                    );
                    setPreview({ ...preview, sha256: res.sha256, content: editContent });
                    setDirty(false);
                    onToast("文件已保存");
                  } catch (err) {
                    onToast(err instanceof Error ? err.message : "保存失败");
                  } finally {
                    setSaving(false);
                  }
                }}
              >
                <Save size={12} /> {saving ? "保存中…" : "保存"}
              </button>
            )}
          </div>
          {preview.isBinary ? (
            <div style={{ padding: 18, textAlign: "center", color: "var(--text-muted)" }}>
              二进制文件（{preview.sizeBytes.toLocaleString()} bytes），不支持文本编辑
            </div>
          ) : (
            <textarea
              className="mono"
              value={editContent}
              onChange={(e) => {
                setEditContent(e.target.value);
                setDirty(true);
              }}
              style={{
                flex: 1,
                minHeight: 420,
                padding: 10,
                borderRadius: 8,
                border: "1px solid var(--border)",
                background: "var(--bg-code)",
                fontSize: 12,
                lineHeight: 1.5,
                resize: "none",
              }}
            />
          )}
        </div>
      ) : grepResults ? (
        <div style={{ display: "flex", flexDirection: "column", gap: 5 }}>
          <div style={{ display: "flex", justifyContent: "space-between", fontSize: 11.5, color: "var(--text-muted)" }}>
            <span>命中 {grepResults.length} 处</span>
            <button className="btn btn-sm" onClick={() => setGrepResults(null)}>
              清除搜索
            </button>
          </div>
          {grepResults.map((m, i) => (
            <button
              key={`${m.relativePath}:${m.line}:${i}`}
              className="slash-item"
              style={{ flexDirection: "column", alignItems: "flex-start", gap: 2, border: "1px solid var(--border)" }}
              onClick={() => void openFile(m.relativePath)}
            >
              <span className="mono" style={{ fontSize: 11.5, color: "var(--accent)" }}>
                {m.relativePath}:{m.line}
              </span>
              <span className="mono" style={{ fontSize: 11, color: "var(--text-muted)", maxWidth: "100%", overflow: "hidden", textOverflow: "ellipsis" }}>
                {m.lineText.trim()}
              </span>
            </button>
          ))}
        </div>
      ) : (
        <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 6, fontSize: 11.5, color: "var(--text-muted)" }}>
            {relPath && (
              <button className="btn btn-sm" onClick={() => void loadTree(parentDir)}>
                <ChevronLeft size={12} /> 上级
              </button>
            )}
            <span className="mono">/{relPath}</span>
          </div>
          {entries.map((ent) => (
            <button
              key={ent.relativePath}
              className="slash-item"
              onClick={() =>
                ent.kind === "directory" ? void loadTree(ent.relativePath) : void openFile(ent.relativePath)
              }
            >
              <span style={{ display: "inline-flex", alignItems: "center", gap: 7, minWidth: 0 }}>
                {ent.kind === "directory" ? (
                  <Folder size={14} color="var(--accent)" />
                ) : (
                  <FileCode2 size={14} color="var(--text-muted)" />
                )}
                <span className="mono" style={{ overflow: "hidden", textOverflow: "ellipsis" }}>
                  {ent.name}
                </span>
              </span>
              {ent.kind === "file" && (
                <span style={{ fontSize: 11, color: "var(--text-dim)" }}>
                  {ent.sizeBytes > 1024 ? `${(ent.sizeBytes / 1024).toFixed(1)}KB` : `${ent.sizeBytes}B`}
                </span>
              )}
            </button>
          ))}
        </div>
      )}
    </div>
  );
};

const TerminalTab: React.FC<{
  api: DaemonApiClient;
  threadId: string;
  terminalChunkRef: React.MutableRefObject<((chunk: string) => void) | null>;
  onToast: (msg: string) => void;
}> = ({ api, threadId, terminalChunkRef, onToast }) => {
  const hostRef = useRef<HTMLDivElement | null>(null);
  const termRef = useRef<XTerm | null>(null);
  const fitRef = useRef<FitAddon | null>(null);

  const attach = async (restart = false) => {
    const term = termRef.current;
    const fit = fitRef.current;
    if (!term || !fit) return;
    fit.fit();
    try {
      const snap = await api.openTerminal(threadId, term.cols || 90, term.rows || 26, restart);
      term.reset();
      if (snap.buffer) term.write(snap.buffer);
    } catch (err) {
      term.writeln(`\r\n\x1b[31m无法连接宿主机终端: ${err instanceof Error ? err.message : String(err)}\x1b[0m`);
    }
  };

  useEffect(() => {
    const container = hostRef.current;
    if (!container) return;

    const term = new XTerm({
      fontFamily: '"Cascadia Code", "JetBrains Mono", Consolas, monospace',
      fontSize: 12.5,
      cursorBlink: true,
      theme: {
        background: "#0a0e16",
        foreground: "#e2e8f0",
        cursor: "#60a5fa",
      },
    });
    const fit = new FitAddon();
    term.loadAddon(fit);
    term.open(container);
    fit.fit();

    termRef.current = term;
    fitRef.current = fit;
    terminalChunkRef.current = (chunk: string) => {
      term.write(chunk);
    };

    const dataDisp = term.onData((data) => {
      void api.sendTerminalInput(threadId, data).catch(() => {});
    });

    const ro = new ResizeObserver(() => {
      try {
        fit.fit();
        void api.resizeTerminal(threadId, term.cols || 90, term.rows || 26).catch(() => {});
      } catch {
        // ignore layout race
      }
    });
    ro.observe(container);

    void attach(false);

    return () => {
      terminalChunkRef.current = null;
      dataDisp.dispose();
      ro.disconnect();
      term.dispose();
    };
  }, [threadId, api]);

  return (
    <div style={{ display: "flex", flexDirection: "column", flex: 1, minHeight: 0 }}>
      <div
        style={{
          display: "flex",
          alignItems: "center",
          gap: 6,
          padding: "6px 10px",
          borderBottom: "1px solid var(--border)",
          background: "var(--bg-panel)",
        }}
      >
        <button
          className="btn btn-sm"
          onClick={() => void api.sendTerminalSignal(threadId, "SIGINT").catch(() => onToast("发送 Ctrl+C 失败"))}
        >
          Ctrl+C
        </button>
        <button
          className="btn btn-sm"
          onClick={() => {
            termRef.current?.clear();
            void api.clearTerminal(threadId).catch(() => {});
          }}
        >
          清屏
        </button>
        <button className="btn btn-sm" onClick={() => void attach(true)}>
          <RotateCcw size={12} /> 重启 Shell
        </button>
      </div>
      <div ref={hostRef} className="terminal-host" />
    </div>
  );
};

const StatusTab: React.FC<{
  api: DaemonApiClient;
  contextStats: ContextStats;
}> = ({ api, contextStats }) => {
  const [hostStatus, setHostStatus] = useState<Record<string, unknown> | null>(null);
  const [usage, setUsage] = useState<Record<string, unknown> | null>(null);

  useEffect(() => {
    void Promise.all([
      api.getHostStatus().catch(() => null),
      api.getUsage(14).catch(() => null),
    ]).then(([hs, u]) => {
      setHostStatus(hs);
      setUsage(u);
    });
  }, [api]);

  return (
    <div className="panel-scroll" style={{ display: "flex", flexDirection: "column", gap: 12 }}>
      <div style={{ padding: 12, borderRadius: 10, border: "1px solid var(--border)", background: "var(--bg-card)" }}>
        <div style={{ fontWeight: 650, marginBottom: 8 }}>当前会话上下文</div>
        <div className="mono" style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 8, fontSize: 12 }}>
          <div>窗口占用：{Math.round(contextStats.contextPercent)}%</div>
          <div>缓存命中：{Math.round(contextStats.turnCacheHitRate * 100)}%</div>
          <div>上下文：{contextStats.contextTokens.toLocaleString()}</div>
          <div>窗口上限：{contextStats.contextWindow.toLocaleString()}</div>
          <div>累计输入：{contextStats.totalInputTokens.toLocaleString()}</div>
          <div>累计输出：{contextStats.totalOutputTokens.toLocaleString()}</div>
          <div>累计费用：${contextStats.totalCostUsd.toFixed(4)}</div>
          {contextStats.lastTurnSpeedTps ? <div>速度：{contextStats.lastTurnSpeedTps.toFixed(1)} tok/s</div> : null}
        </div>
      </div>

      {hostStatus && (
        <div style={{ padding: 12, borderRadius: 10, border: "1px solid var(--border)", background: "var(--bg-card)" }}>
          <div style={{ fontWeight: 650, marginBottom: 6 }}>宿主机状态</div>
          <pre className="mono" style={{ margin: 0, fontSize: 11.5, whiteSpace: "pre-wrap", color: "var(--text-muted)" }}>
            {JSON.stringify(hostStatus, null, 2)}
          </pre>
        </div>
      )}

      {usage && (
        <div style={{ padding: 12, borderRadius: 10, border: "1px solid var(--border)", background: "var(--bg-card)" }}>
          <div style={{ fontWeight: 650, marginBottom: 6 }}>近 14 天用量汇总</div>
          <pre className="mono" style={{ margin: 0, fontSize: 11.5, whiteSpace: "pre-wrap", color: "var(--text-muted)", maxHeight: 260, overflow: "auto" }}>
            {JSON.stringify(usage, null, 2)}
          </pre>
        </div>
      )}
    </div>
  );
};

export const RightPanel: React.FC<RightPanelProps> = ({
  open,
  tab,
  onTabChange,
  api,
  threadId,
  contextStats,
  terminalChunkRef,
  onToast,
}) => {
  if (!open) return null;

  return (
    <aside className="right-panel">
      <div className="right-tabs">
        <button className={`right-tab ${tab === "git" ? "active" : ""}`} onClick={() => onTabChange("git")}>
          <GitBranch size={13} /> Git
        </button>
        <button className={`right-tab ${tab === "files" ? "active" : ""}`} onClick={() => onTabChange("files")}>
          <FileCode2 size={13} /> 文件
        </button>
        <button className={`right-tab ${tab === "terminal" ? "active" : ""}`} onClick={() => onTabChange("terminal")}>
          <TerminalSquare size={13} /> 终端
        </button>
        <button className={`right-tab ${tab === "status" ? "active" : ""}`} onClick={() => onTabChange("status")}>
          <Activity size={13} /> 状态
        </button>
      </div>

      <div className="right-body">
        {tab === "git" && <GitTab api={api} threadId={threadId} onToast={onToast} />}
        {tab === "files" && <FilesTab api={api} threadId={threadId} onToast={onToast} />}
        {tab === "terminal" && (
          <TerminalTab
            api={api}
            threadId={threadId}
            terminalChunkRef={terminalChunkRef}
            onToast={onToast}
          />
        )}
        {tab === "status" && <StatusTab api={api} contextStats={contextStats} />}
      </div>
    </aside>
  );
};
