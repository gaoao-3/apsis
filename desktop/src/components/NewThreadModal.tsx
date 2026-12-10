import React, { useEffect, useState } from "react";
import { Folder, FolderGit2, GitBranch, Sparkles, X } from "lucide-react";
import type { BootstrapPayload, ThinkingLevel } from "../types";
import type { DaemonApiClient } from "../lib/api";

interface NewThreadModalProps {
  open: boolean;
  api: DaemonApiClient | null;
  bootstrap: BootstrapPayload | null;
  onClose: () => void;
  onCreated: (threadId: string) => void;
}

export const NewThreadModal: React.FC<NewThreadModalProps> = ({
  open,
  api,
  bootstrap,
  onClose,
  onCreated,
}) => {
  const [title, setTitle] = useState("");
  const [projectId, setProjectId] = useState<string>("");
  const [cwd, setCwd] = useState("");
  const [channelId, setChannelId] = useState("");
  const [agyAccount, setAgyAccount] = useState("");
  const [thinkingLevel, setThinkingLevel] = useState<ThinkingLevel>("medium");
  const [worktreeBranch, setWorktreeBranch] = useState("");
  const [browsing, setBrowsing] = useState(false);
  const [browsePath, setBrowsePath] = useState("");
  const [browseParent, setBrowseParent] = useState<string | null>(null);
  const [browseEntries, setBrowseEntries] = useState<{ name: string; fullPath: string; isGitRepo: boolean }[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!open || !bootstrap) return;
    const defaultCh = bootstrap.channels.find((c) => c.isDefault && c.enabled) || bootstrap.channels.find((c) => c.enabled);
    setChannelId(defaultCh?.id ?? "");
    setAgyAccount(bootstrap.defaultAgyAccountId ?? bootstrap.agyAccounts[0]?.id ?? "");
    if (bootstrap.projects.length > 0 && !projectId) {
      setProjectId(bootstrap.projects[0].id);
      setCwd(bootstrap.projects[0].rootPath);
    } else if (!cwd) {
      setCwd(bootstrap.homeDir || "");
    }
    setError(null);
  }, [open, bootstrap]);

  if (!open || !api || !bootstrap) return null;

  const selectedChannel = bootstrap.channels.find((c) => c.id === channelId);
  const isAgy = selectedChannel?.driver === "agy";

  const loadDir = async (dirPath?: string) => {
    try {
      const res = await api.browseFolders(dirPath);
      setBrowsePath(res.currentPath);
      setBrowseParent(res.parentPath);
      setBrowseEntries(res.entries);
      setBrowsing(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "浏览目录失败");
    }
  };

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const res = await api.createThread({
        projectId: projectId || null,
        title: title.trim() || undefined,
        cwd: cwd.trim() || undefined,
        channelId: channelId || null,
        agyAccount: isAgy ? agyAccount || null : null,
        thinkingLevel,
        createWorktreeBranch: worktreeBranch.trim() || null,
      });
      setTitle("");
      setWorktreeBranch("");
      setBrowsing(false);
      onCreated(res.thread.id);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : "创建会话失败");
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="modal-head">
          <h3 style={{ display: "flex", alignItems: "center", gap: 7 }}>
            <Sparkles size={16} /> 新建会话
          </h3>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">
            <X size={16} />
          </button>
        </div>

        <form onSubmit={handleCreate} style={{ display: "flex", flexDirection: "column", gap: 11 }}>
          <div className="field">
            <label>会话标题（留空将根据首条提问自动命名）</label>
            <input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="例如：排查登录刷新问题"
            />
          </div>

          {bootstrap.projects.length > 0 && (
            <div className="field">
              <label>选择已有项目</label>
              <select
                value={projectId}
                onChange={(e) => {
                  const id = e.target.value;
                  setProjectId(id);
                  const found = bootstrap.projects.find((p) => p.id === id);
                  if (found) setCwd(found.rootPath);
                }}
              >
                <option value="">自定义目录（不绑定项目）</option>
                {bootstrap.projects.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name} — {p.rootPath}
                  </option>
                ))}
              </select>
            </div>
          )}

          <div className="field">
            <label>宿主机工作目录</label>
            <div style={{ display: "flex", gap: 6 }}>
              <input value={cwd} onChange={(e) => setCwd(e.target.value)} placeholder="/home/user/project" />
              <button type="button" className="btn" onClick={() => loadDir(cwd || bootstrap.homeDir)}>
                <Folder size={14} /> 浏览
              </button>
            </div>
          </div>

          {browsing && (
            <div
              style={{
                border: "1px solid var(--border)",
                borderRadius: 9,
                background: "var(--bg-card)",
                padding: 8,
                maxHeight: 190,
                overflowY: "auto",
                display: "flex",
                flexDirection: "column",
                gap: 4,
              }}
            >
              <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", fontSize: 11.5, color: "var(--text-muted)" }}>
                <span className="mono">{browsePath}</span>
                <div style={{ display: "flex", gap: 4 }}>
                  {browseParent && (
                    <button type="button" className="btn btn-sm" onClick={() => loadDir(browseParent)}>
                      上级
                    </button>
                  )}
                  <button
                    type="button"
                    className="btn btn-sm btn-primary"
                    onClick={() => {
                      setCwd(browsePath);
                      setProjectId("");
                      setBrowsing(false);
                    }}
                  >
                    选用此目录
                  </button>
                </div>
              </div>
              {browseEntries.map((ent) => (
                <button
                  key={ent.fullPath}
                  type="button"
                  className="slash-item"
                  onClick={() => loadDir(ent.fullPath)}
                >
                  <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
                    {ent.isGitRepo ? <FolderGit2 size={14} color="var(--accent)" /> : <Folder size={14} />}
                    {ent.name}
                  </span>
                  {ent.isGitRepo && <span style={{ fontSize: 10.5, color: "var(--accent)" }}>Git</span>}
                </button>
              ))}
            </div>
          )}

          <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 10 }}>
            <div className="field">
              <label>引擎渠道</label>
              <select value={channelId} onChange={(e) => setChannelId(e.target.value)}>
                {bootstrap.channels
                  .filter((c) => c.enabled)
                  .map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name} ({c.driver})
                    </option>
                  ))}
              </select>
            </div>
            <div className="field">
              <label>思考强度</label>
              <select
                value={thinkingLevel}
                onChange={(e) => setThinkingLevel(e.target.value as ThinkingLevel)}
              >
                <option value="off">off（关闭）</option>
                <option value="low">low（轻量）</option>
                <option value="medium">medium（均衡）</option>
                <option value="high">high（深度）</option>
                <option value="max">max（最大）</option>
              </select>
            </div>
          </div>

          {isAgy && bootstrap.agyAccounts.length > 0 && (
            <div className="field">
              <label>Antigravity 账号</label>
              <select value={agyAccount} onChange={(e) => setAgyAccount(e.target.value)}>
                {bootstrap.agyAccounts.map((acc) => (
                  <option key={acc.id} value={acc.id}>
                    {acc.label || acc.email || acc.id}
                  </option>
                ))}
              </select>
            </div>
          )}

          <div className="field">
            <label style={{ display: "inline-flex", alignItems: "center", gap: 5 }}>
              <GitBranch size={12} /> 隔离 Git Worktree 分支（可选）
            </label>
            <input
              value={worktreeBranch}
              onChange={(e) => setWorktreeBranch(e.target.value)}
              placeholder="留空则直接在当前工作区运行，如 feat/win-client"
            />
          </div>

          {error && <div style={{ fontSize: 12, color: "var(--danger)" }}>{error}</div>}

          <div style={{ display: "flex", justifyContent: "flex-end", gap: 8, marginTop: 4 }}>
            <button type="button" className="btn" onClick={onClose}>
              取消
            </button>
            <button type="submit" className="btn btn-primary" disabled={busy}>
              {busy ? "创建中…" : "创建会话"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
