import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  Brain,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Eraser,
  GitBranch,
  Minimize2,
  Paperclip,
  Send,
  ShieldAlert,
  Square,
  Terminal,
  Wrench,
  X,
} from "lucide-react";
import type {
  AttachmentRef,
  ModelDescriptor,
  PendingUiRequest,
  SlashCommandDescriptor,
  ThinkingLevel,
  ThreadDetail,
  ThreadMessage,
  ToolCallRecord,
} from "../types";
import type { DaemonApiClient } from "../lib/api";
import { renderMarkdownHtml } from "../lib/markdown";

interface ChatViewProps {
  api: DaemonApiClient;
  detail: ThreadDetail;
  models: readonly ModelDescriptor[];
  commands: readonly SlashCommandDescriptor[];
  sendOnEnter: boolean;
  onLoadOlder: () => Promise<void>;
  onSendMessage: (text: string, attachmentIds: string[]) => Promise<void>;
  onAbort: () => Promise<void>;
  onCompact: () => Promise<void>;
  onClear: () => Promise<void>;
  onModelChange: (patch: { provider?: string; modelId?: string; thinkingLevel?: ThinkingLevel }) => Promise<void>;
  onPermissionChange: (policy: "follow" | "auto" | "ask") => Promise<void>;
  onRespondUi: (payload: {
    requestId: string;
    value?: string;
    confirmed?: boolean;
    cancelled?: boolean;
  }) => Promise<void>;
  onToast: (msg: string) => void;
}

const ThinkingFold: React.FC<{ thinking: string; running?: boolean }> = ({ thinking, running }) => {
  // 遵循项目规范：思考块默认折叠，点击展开
  const [open, setOpen] = useState(false);
  return (
    <div className="fold-block">
      <button type="button" className="fold-trigger" onClick={() => setOpen((v) => !v)}>
        {open ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
        <Brain size={13} color="var(--accent-2)" />
        <span>{running ? "思考中…" : "思考过程"}</span>
        <span style={{ marginLeft: "auto", fontSize: 11, color: "var(--text-dim)" }}>
          {thinking.length} 字
        </span>
      </button>
      {open && <div className="fold-body">{thinking}</div>}
    </div>
  );
};

const ToolCallsFold: React.FC<{ toolCalls: readonly ToolCallRecord[] }> = ({ toolCalls }) => {
  // 遵循项目规范：工具调用组和单步均默认折叠，点击展开
  const [groupOpen, setGroupOpen] = useState(false);
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({});

  if (toolCalls.length === 0) return null;

  const runningCount = toolCalls.filter((t) => t.status === "running").length;
  const errorCount = toolCalls.filter((t) => t.status === "error").length;

  return (
    <div className="fold-block">
      <button type="button" className="fold-trigger" onClick={() => setGroupOpen((v) => !v)}>
        {groupOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
        <Wrench size={13} color="var(--accent)" />
        <span>
          工具调用（{toolCalls.length} 步
          {runningCount > 0 ? ` · ${runningCount} 执行中` : ""}
          {errorCount > 0 ? ` · ${errorCount} 失败` : ""}）
        </span>
      </button>

      {groupOpen && (
        <div style={{ padding: "6px 8px", borderTop: "1px solid var(--border)" }} className="tool-list">
          {toolCalls.map((tc) => {
            const open = Boolean(expandedIds[tc.toolCallId]);
            return (
              <div key={tc.toolCallId} className="fold-block" style={{ marginBottom: 0 }}>
                <button
                  type="button"
                  className="fold-trigger"
                  onClick={() =>
                    setExpandedIds((prev) => ({ ...prev, [tc.toolCallId]: !prev[tc.toolCallId] }))
                  }
                >
                  {open ? <ChevronDown size={13} /> : <ChevronRight size={13} />}
                  <Terminal size={12} />
                  <span className="mono" style={{ fontWeight: 600, color: "var(--text-fg)" }}>
                    {tc.taskLabel || tc.toolName}
                  </span>
                  {tc.taskKind && <span className="engine-badge">{tc.taskKind}</span>}
                  {tc.bypassedSandbox && (
                    <span className="tool-tag bypass" title="绕过沙盒在宿主机执行">
                      BypassSandbox
                    </span>
                  )}
                  <span
                    style={{
                      flex: 1,
                      overflow: "hidden",
                      textOverflow: "ellipsis",
                      whiteSpace: "nowrap",
                      fontSize: 11.5,
                      color: "var(--text-dim)",
                    }}
                  >
                    {tc.argsSummary}
                  </span>
                  <span className={`tool-tag ${tc.status}`}>
                    {tc.status === "running"
                      ? "运行中"
                      : tc.status === "error"
                        ? "失败"
                        : tc.durationMs != null
                          ? `${tc.durationMs}ms`
                          : "完成"}
                  </span>
                </button>
                {open && (
                  <div className="fold-body mono" style={{ fontSize: 11.5 }}>
                    {tc.argsJson && (
                      <>
                        <div style={{ color: "var(--accent)", marginBottom: 4 }}>参数:</div>
                        <div style={{ marginBottom: 8 }}>{tc.argsJson}</div>
                      </>
                    )}
                    {tc.resultText && (
                      <>
                        <div style={{ color: "var(--success)", marginBottom: 4 }}>输出:</div>
                        <div>{tc.resultText}</div>
                      </>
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
};

const MarkdownContent: React.FC<{ text: string; onCopied: () => void }> = ({ text, onCopied }) => {
  const html = useMemo(() => renderMarkdownHtml(text), [text]);
  const handleClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement;
    const copyBtn = target.closest<HTMLButtonElement>("[data-copy-code]");
    if (copyBtn) {
      const encoded = copyBtn.getAttribute("data-copy-code") || "";
      try {
        void navigator.clipboard.writeText(decodeURIComponent(encoded));
        onCopied();
      } catch {
        // ignore clipboard error
      }
      return;
    }
    const anchor = target.closest<HTMLAnchorElement>("a[href]");
    if (anchor && window.apsisDesktop) {
      const href = anchor.getAttribute("href") || "";
      if (/^https?:\/\//i.test(href)) {
        e.preventDefault();
        void window.apsisDesktop.openExternal(href);
      }
    }
  };
  return <div className="markdown-body" onClick={handleClick} dangerouslySetInnerHTML={{ __html: html }} />;
};

const PendingApprovalCard: React.FC<{
  request: PendingUiRequest;
  onRespond: ChatViewProps["onRespondUi"];
}> = ({ request, onRespond }) => {
  const [inputVal, setInputVal] = useState(request.prefill || "");
  const [formState, setFormState] = useState<Record<string, unknown>>(() => {
    const init: Record<string, unknown> = {};
    for (const f of request.fields ?? []) {
      if (f.defaultValue !== undefined && f.defaultValue !== null) {
        init[f.id] = f.defaultValue;
      } else if (f.kind === "multi") {
        init[f.id] = [];
      } else if (f.kind === "boolean") {
        init[f.id] = false;
      } else {
        init[f.id] = "";
      }
    }
    return init;
  });
  const [busy, setBusy] = useState(false);

  const submit = async (payload: { value?: string; confirmed?: boolean; cancelled?: boolean }) => {
    setBusy(true);
    try {
      await onRespond({ requestId: request.id, ...payload });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="approval-card">
      <div style={{ display: "flex", alignItems: "center", gap: 8, fontWeight: 650 }}>
        <ShieldAlert size={16} color="var(--warn)" />
        <span>{request.title || "等待审批或确认"}</span>
        <span className="engine-badge" style={{ marginLeft: "auto" }}>
          {request.method}
        </span>
      </div>

      {request.autoReview?.reason && (
        <div
          style={{
            fontSize: 12,
            padding: "6px 9px",
            borderRadius: 7,
            background: "var(--bg-card)",
            border: "1px solid var(--border)",
            color: "var(--warn)",
          }}
        >
          自动审查升级原因：{request.autoReview.reason}
        </div>
      )}

      {request.message && (
        <div style={{ fontSize: 12.5, whiteSpace: "pre-wrap", color: "var(--text-fg)" }}>{request.message}</div>
      )}

      {request.method === "confirm" && (
        <div style={{ display: "flex", gap: 8 }}>
          <button className="btn btn-primary btn-sm" disabled={busy} onClick={() => submit({ confirmed: true })}>
            批准 / 确认
          </button>
          <button className="btn btn-danger btn-sm" disabled={busy} onClick={() => submit({ confirmed: false, cancelled: true })}>
            拒绝 / 取消
          </button>
        </div>
      )}

      {request.method === "select" && (
        <div style={{ display: "flex", flexWrap: "wrap", gap: 7 }}>
          {request.options.map((opt) => (
            <button key={opt} className="btn btn-sm" disabled={busy} onClick={() => submit({ value: opt })}>
              {opt}
            </button>
          ))}
          <button className="btn btn-danger btn-sm" disabled={busy} onClick={() => submit({ cancelled: true })}>
            取消
          </button>
        </div>
      )}

      {(request.method === "input" || request.method === "editor") && (
        <div style={{ display: "flex", flexDirection: "column", gap: 7 }}>
          <textarea
            rows={request.method === "editor" ? 4 : 2}
            value={inputVal}
            onChange={(e) => setInputVal(e.target.value)}
            placeholder={request.placeholder || "输入答复内容…"}
            style={{
              padding: "8px 10px",
              borderRadius: 8,
              border: "1px solid var(--border)",
              background: "var(--bg-input)",
            }}
          />
          <div style={{ display: "flex", gap: 8 }}>
            <button className="btn btn-primary btn-sm" disabled={busy} onClick={() => submit({ value: inputVal })}>
              提交
            </button>
            <button className="btn btn-sm" disabled={busy} onClick={() => submit({ cancelled: true })}>
              取消
            </button>
          </div>
        </div>
      )}

      {request.method === "form" && request.fields && (
        <div style={{ display: "flex", flexDirection: "column", gap: 9 }}>
          {request.fields.map((field) => (
            <div key={field.id} className="field">
              <label>{field.label}</label>
              {field.kind === "single" ? (
                <select
                  value={String(formState[field.id] ?? "")}
                  onChange={(e) => setFormState((prev) => ({ ...prev, [field.id]: e.target.value }))}
                >
                  <option value="">请选择…</option>
                  {field.options.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.label}
                    </option>
                  ))}
                </select>
              ) : field.kind === "multi" ? (
                <div style={{ display: "flex", flexWrap: "wrap", gap: 6 }}>
                  {field.options.map((o) => {
                    const current = Array.isArray(formState[field.id]) ? (formState[field.id] as string[]) : [];
                    const checked = current.includes(o.value);
                    return (
                      <button
                        key={o.value}
                        type="button"
                        className={`btn btn-sm ${checked ? "btn-primary" : ""}`}
                        onClick={() => {
                          const next = checked
                            ? current.filter((v) => v !== o.value)
                            : [...current, o.value];
                          setFormState((prev) => ({ ...prev, [field.id]: next }));
                        }}
                      >
                        {o.label}
                      </button>
                    );
                  })}
                </div>
              ) : (
                <input
                  value={String(formState[field.id] ?? "")}
                  onChange={(e) => setFormState((prev) => ({ ...prev, [field.id]: e.target.value }))}
                />
              )}
            </div>
          ))}
          <div style={{ display: "flex", gap: 8 }}>
            <button
              className="btn btn-primary btn-sm"
              disabled={busy}
              onClick={() => submit({ value: JSON.stringify(formState) })}
            >
              提交表单
            </button>
            <button className="btn btn-sm" disabled={busy} onClick={() => submit({ cancelled: true })}>
              取消
            </button>
          </div>
        </div>
      )}
    </div>
  );
};

export const ChatView: React.FC<ChatViewProps> = ({
  api,
  detail,
  models,
  commands,
  sendOnEnter,
  onLoadOlder,
  onSendMessage,
  onAbort,
  onCompact,
  onClear,
  onModelChange,
  onPermissionChange,
  onRespondUi,
  onToast,
}) => {
  const { thread, messages, liveStream, todos, contextStats } = detail;
  const [draft, setDraft] = useState("");
  const [attachments, setAttachments] = useState<AttachmentRef[]>([]);
  const [uploading, setUploading] = useState(false);
  const [sending, setSending] = useState(false);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [todoExpanded, setTodoExpanded] = useState(false);
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const stickBottomRef = useRef(true);

  useEffect(() => {
    const el = scrollRef.current;
    if (!el || !stickBottomRef.current) return;
    el.scrollTop = el.scrollHeight;
  }, [messages.length, liveStream?.text, liveStream?.thinking, liveStream?.toolCalls.length, thread.id]);

  const handleScroll = () => {
    const el = scrollRef.current;
    if (!el) return;
    stickBottomRef.current = el.scrollHeight - el.scrollTop - el.clientHeight < 120;
  };

  const slashSuggestions = useMemo(() => {
    if (!draft.startsWith("/") || draft.includes(" ") || draft.includes("\n")) return [];
    const q = draft.slice(1).toLowerCase();
    return commands.filter((c) => c.name.toLowerCase().includes(q)).slice(0, 8);
  }, [draft, commands]);

  const handleFileUpload = async (files: FileList | null) => {
    if (!files || files.length === 0) return;
    setUploading(true);
    try {
      for (const file of Array.from(files)) {
        const base64 = await new Promise<string>((resolve, reject) => {
          const reader = new FileReader();
          reader.onload = () => {
            const raw = String(reader.result || "");
            resolve(raw.includes(",") ? raw.split(",")[1] : raw);
          };
          reader.onerror = () => reject(new Error("读取文件失败"));
          reader.readAsDataURL(file);
        });
        const res = await api.uploadAttachment(file.name, file.type || "application/octet-stream", base64);
        if (res.attachment) {
          setAttachments((prev) => [...prev, res.attachment]);
        }
      }
    } catch (err) {
      onToast(err instanceof Error ? err.message : "上传附件失败");
    } finally {
      setUploading(false);
      if (fileInputRef.current) fileInputRef.current.value = "";
    }
  };

  const handleSend = async () => {
    const text = draft.trim();
    if (!text && attachments.length === 0) return;
    setSending(true);
    stickBottomRef.current = true;
    try {
      const ids = attachments.map((a) => a.id);
      setDraft("");
      setAttachments([]);
      await onSendMessage(text, ids);
    } catch (err) {
      setDraft(text);
      onToast(err instanceof Error ? err.message : "发送失败");
    } finally {
      setSending(false);
    }
  };

  const isRunning = thread.status === "running" || Boolean(liveStream);
  const currentModelValue = thread.provider && thread.modelId ? `${thread.provider}::${thread.modelId}` : "";

  const renderMessage = (msg: ThreadMessage) => {
    if (msg.role === "system") {
      return (
        <div key={msg.id} className="message-wrap">
          <div className="message-system">{msg.text}</div>
        </div>
      );
    }
    if (msg.role === "user") {
      return (
        <div key={msg.id} className="message-wrap user">
          <div className="message-bubble-user">
            {msg.attachments.length > 0 && (
              <div style={{ display: "flex", flexWrap: "wrap", gap: 6, marginBottom: msg.text ? 8 : 0 }}>
                {msg.attachments.map((att) =>
                  att.mimeType.startsWith("image/") ? (
                    <img
                      key={att.id}
                      src={api.getAttachmentUrl(att.id)}
                      alt={att.name}
                      style={{ maxWidth: 220, maxHeight: 160, borderRadius: 8, objectFit: "cover" }}
                    />
                  ) : (
                    <span key={att.id} className="attachment-chip" style={{ color: "var(--text-fg)" }}>
                      <Paperclip size={11} /> {att.name}
                    </span>
                  ),
                )}
              </div>
            )}
            {msg.text}
          </div>
        </div>
      );
    }

    return (
      <div key={msg.id} className="message-wrap">
        <div className="message-assistant">
          {msg.thinking && <ThinkingFold thinking={msg.thinking} />}
          {msg.toolCalls.length > 0 && <ToolCallsFold toolCalls={msg.toolCalls} />}
          {msg.text && <MarkdownContent text={msg.text} onCopied={() => onToast("代码已复制到剪贴板")} />}
          {msg.usage && (
            <div className="msg-meta mono">
              <span>in {msg.usage.inputTokens.toLocaleString()}</span>
              {msg.usage.cachedTokens > 0 && <span>cache {msg.usage.cachedTokens.toLocaleString()}</span>}
              <span>out {msg.usage.outputTokens.toLocaleString()}</span>
              {msg.usage.speedTps ? <span>{msg.usage.speedTps.toFixed(1)} tok/s</span> : null}
              {msg.usage.costUsd > 0 && <span>${msg.usage.costUsd.toFixed(4)}</span>}
            </div>
          )}
        </div>
      </div>
    );
  };

  return (
    <section className="chat-pane">
      <div className="chat-header">
        <div className="chat-header-info">
          <div className="chat-title-row">
            <span className={`status-dot ${thread.status}`} />
            <h2>{thread.title}</h2>
            <span className={`engine-badge ${thread.engine}`}>{thread.engine}</span>
          </div>
          <div className="chat-sub-row mono">
            <span>{thread.worktreePath || thread.cwd}</span>
            {thread.branch && (
              <span style={{ display: "inline-flex", alignItems: "center", gap: 3, color: "var(--accent)" }}>
                <GitBranch size={11} /> {thread.branch}
              </span>
            )}
          </div>
        </div>

        <div className="chat-header-controls">
          <div
            className="context-bar mono"
            title={`上下文 ${contextStats.contextTokens.toLocaleString()} / ${contextStats.contextWindow.toLocaleString()} · 缓存命中 ${Math.round(contextStats.turnCacheHitRate * 100)}%`}
          >
            <span>{Math.round(contextStats.contextPercent)}%</span>
            <div className="context-track">
              <div
                className="context-fill"
                style={{
                  width: `${Math.min(100, Math.max(0, contextStats.contextPercent))}%`,
                  background:
                    contextStats.contextPercent > 82
                      ? "var(--danger)"
                      : contextStats.contextPercent > 60
                        ? "var(--warn)"
                        : "var(--accent)",
                }}
              />
            </div>
          </div>

          {models.length > 0 && (
            <select
              className="select-pill"
              value={currentModelValue}
              title="切换模型"
              onChange={(e) => {
                const [provider, modelId] = e.target.value.split("::");
                if (provider && modelId) void onModelChange({ provider, modelId });
              }}
            >
              {!currentModelValue && <option value="">默认模型</option>}
              {models.map((m) => (
                <option key={`${m.provider}::${m.id}`} value={`${m.provider}::${m.id}`}>
                  {m.name || m.id}
                </option>
              ))}
            </select>
          )}

          <select
            className="select-pill"
            style={{ width: 92 }}
            value={thread.thinkingLevel}
            title="思考等级"
            onChange={(e) => void onModelChange({ thinkingLevel: e.target.value as ThinkingLevel })}
          >
            {(detail.availableThinkingLevels.length > 0
              ? detail.availableThinkingLevels
              : (["off", "low", "medium", "high", "max"] as ThinkingLevel[])
            ).map((lvl) => (
              <option key={lvl} value={lvl}>
                {lvl}
              </option>
            ))}
          </select>

          {thread.engine === "agy" && (
            <select
              className="select-pill"
              style={{ width: 88 }}
              value={thread.agyPermission}
              title="权限策略"
              onChange={(e) => void onPermissionChange(e.target.value as "follow" | "auto" | "ask")}
            >
              <option value="follow">跟随</option>
              <option value="auto">自动放行</option>
              <option value="ask">逐项确认</option>
            </select>
          )}

          <button className="icon-btn" title="压缩上下文 (/compact)" onClick={() => void onCompact()}>
            <Minimize2 size={14} />
          </button>
          <button className="icon-btn" title="清空上下文 (/clear)" onClick={() => void onClear()}>
            <Eraser size={14} />
          </button>
        </div>
      </div>

      <div className="chat-scroll" ref={scrollRef} onScroll={handleScroll}>
        {detail.hasMoreHistory && (
          <div style={{ textAlign: "center" }}>
            <button
              className="btn btn-sm"
              disabled={loadingOlder}
              onClick={async () => {
                setLoadingOlder(true);
                try {
                  await onLoadOlder();
                } finally {
                  setLoadingOlder(false);
                }
              }}
            >
              {loadingOlder ? "加载中…" : `加载更早的历史消息（共 ${detail.totalMessages ?? messages.length} 条）`}
            </button>
          </div>
        )}

        {messages.length === 0 && !liveStream && (
          <div className="empty-state">
            <div style={{ fontSize: 15, fontWeight: 600, color: "var(--text-fg)" }}>准备就绪</div>
            <div style={{ fontSize: 12.5 }}>
              直接输入需求、粘贴图片，或输入 <code className="mono">/</code> 调用快捷斜杠命令
            </div>
          </div>
        )}

        {messages.map(renderMessage)}

        {liveStream && (
          <div className="message-wrap">
            <div className="message-assistant" style={{ borderColor: "color-mix(in srgb, var(--accent) 45%, transparent)" }}>
              {liveStream.thinking && <ThinkingFold thinking={liveStream.thinking} running />}
              {liveStream.toolCalls.length > 0 && <ToolCallsFold toolCalls={liveStream.toolCalls} />}
              {liveStream.text ? (
                <MarkdownContent text={liveStream.text} onCopied={() => onToast("代码已复制到剪贴板")} />
              ) : (
                <div style={{ fontSize: 12.5, color: "var(--text-muted)" }}>智能体正在处理中…</div>
              )}
            </div>
          </div>
        )}

        {thread.lastError && (
          <div
            className="message-wrap"
            style={{
              padding: "9px 12px",
              borderRadius: 9,
              border: "1px solid color-mix(in srgb, var(--danger) 45%, transparent)",
              background: "color-mix(in srgb, var(--danger) 10%, transparent)",
              color: "var(--danger)",
              fontSize: 12.5,
              display: "flex",
              alignItems: "center",
              gap: 8,
            }}
          >
            <AlertTriangle size={14} /> {thread.lastError}
          </div>
        )}
      </div>

      <div className="composer-area">
        {thread.pendingRequest && (
          <PendingApprovalCard request={thread.pendingRequest} onRespond={onRespondUi} />
        )}

        {todos.length > 0 && (
          <div className="todo-strip">
            <button
              type="button"
              style={{
                width: "100%",
                display: "flex",
                alignItems: "center",
                gap: 7,
                background: "transparent",
                border: "none",
                padding: 0,
                textAlign: "left",
              }}
              onClick={() => setTodoExpanded((v) => !v)}
            >
              {todoExpanded ? <ChevronDown size={13} /> : <ChevronRight size={13} />}
              <CheckCircle2 size={13} color="var(--success)" />
              <span style={{ fontWeight: 600 }}>
                任务进度 {todos.filter((t) => t.status === "completed").length}/{todos.length}
              </span>
              <span style={{ color: "var(--text-muted)", marginLeft: 4 }}>
                {todos.find((t) => t.status === "in_progress")?.subject || ""}
              </span>
            </button>
            {todoExpanded && (
              <div style={{ marginTop: 6, display: "flex", flexDirection: "column", gap: 4 }}>
                {todos.map((item) => (
                  <div
                    key={item.id}
                    style={{
                      display: "flex",
                      alignItems: "center",
                      gap: 6,
                      color: item.status === "completed" ? "var(--text-dim)" : "var(--text-fg)",
                      textDecoration: item.status === "completed" ? "line-through" : "none",
                    }}
                  >
                    <span className={`status-dot ${item.status === "in_progress" ? "running" : item.status === "completed" ? "connected" : "idle"}`} />
                    <span>{item.subject}</span>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {slashSuggestions.length > 0 && (
          <div className="slash-popover">
            {slashSuggestions.map((cmd) => (
              <button
                key={cmd.name}
                type="button"
                className="slash-item"
                onClick={() => setDraft(`/${cmd.name} `)}
              >
                <span className="mono" style={{ color: "var(--accent)", fontWeight: 600 }}>
                  /{cmd.name}
                </span>
                <span style={{ fontSize: 11.5, color: "var(--text-muted)" }}>{cmd.description}</span>
              </button>
            ))}
          </div>
        )}

        <div className="composer-box">
          {attachments.length > 0 && (
            <div className="attachment-chips">
              {attachments.map((att) => (
                <span key={att.id} className="attachment-chip">
                  <Paperclip size={11} />
                  <span>{att.name}</span>
                  <button
                    type="button"
                    style={{ border: "none", background: "transparent", padding: 0, display: "inline-flex" }}
                    onClick={() => setAttachments((prev) => prev.filter((x) => x.id !== att.id))}
                  >
                    <X size={12} />
                  </button>
                </span>
              ))}
            </div>
          )}

          <textarea
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            onPaste={(e) => {
              const items = e.clipboardData?.files;
              if (items && items.length > 0) {
                e.preventDefault();
                void handleFileUpload(items);
              }
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing && sendOnEnter) {
                e.preventDefault();
                void handleSend();
              } else if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) {
                e.preventDefault();
                void handleSend();
              }
            }}
            placeholder={
              sendOnEnter
                ? "输入指令（Enter 发送 · Shift+Enter 换行 · 支持粘贴图片或 / 快捷指令）"
                : "输入指令（Ctrl+Enter 发送 · 支持粘贴图片或 / 快捷指令）"
            }
          />

          <div className="composer-toolbar">
            <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
              <input
                ref={fileInputRef}
                type="file"
                multiple
                style={{ display: "none" }}
                onChange={(e) => void handleFileUpload(e.target.files)}
              />
              <button
                type="button"
                className="icon-btn"
                disabled={uploading}
                onClick={() => fileInputRef.current?.click()}
                title="上传图片或文件附件"
              >
                <Paperclip size={14} />
                <span>{uploading ? "上传中…" : "附件"}</span>
              </button>
            </div>

            <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
              {isRunning && (
                <button type="button" className="btn btn-danger btn-sm" onClick={() => void onAbort()}>
                  <Square size={12} /> 停止
                </button>
              )}
              <button
                type="button"
                className="btn btn-primary btn-sm"
                disabled={sending || (!draft.trim() && attachments.length === 0)}
                onClick={() => void handleSend()}
              >
                <Send size={13} /> 发送
              </button>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
};
