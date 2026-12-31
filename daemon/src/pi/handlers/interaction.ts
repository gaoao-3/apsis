import type { PendingUiFormField, PendingUiRequest, ThreadMessage } from "../../types.ts";
import type { PiEventRuntime } from "../runtime.ts";
import type { ManagedSession } from "../sessionState.ts";
import { clearAgentEndFallbackTimer, scheduleAgentEndSettleFallback } from "./agentLifecycle.ts";

const UI_METHODS = new Set(["select", "confirm", "input", "editor", "form"]);
const MAX_NOTIFY_CHARS = 2_000;

function normalizePiFormFields(raw: unknown): PendingUiFormField[] | undefined {
  if (!Array.isArray(raw)) return undefined;
  const out: PendingUiFormField[] = [];
  raw.forEach((item, idx) => {
    if (typeof item !== "object" || item === null) return;
    const rec = item as Record<string, unknown>;
    const label = typeof rec.label === "string" ? rec.label.trim() : "";
    if (!label) return;
    const rawKind = typeof rec.kind === "string" ? rec.kind.trim().toLowerCase() : "text";
    const kind: PendingUiFormField["kind"] =
      rawKind === "single" || rawKind === "multi" || rawKind === "boolean" ? rawKind : "text";
    const options: Array<{ readonly value: string; readonly label: string }> = [];
    if (Array.isArray(rec.options)) {
      for (const opt of rec.options) {
        if (typeof opt === "string" && opt.trim()) {
          options.push({ value: opt.trim(), label: opt.trim() });
        } else if (typeof opt === "object" && opt !== null) {
          const o = opt as Record<string, unknown>;
          const optLabel =
            (typeof o.label === "string" && o.label.trim()) ||
            (typeof o.value === "string" && o.value.trim()) ||
            "";
          const optVal =
            (typeof o.value === "string" && o.value.trim()) || optLabel;
          if (optLabel) options.push({ value: optVal, label: optLabel });
        }
      }
    }
    out.push({
      id: typeof rec.id === "string" && rec.id.trim() ? rec.id.trim() : `field_${idx}`,
      kind,
      label,
      description: typeof rec.description === "string" ? rec.description : null,
      required: rec.required !== false,
      options,
    });
  });
  return out.length > 0 ? out : undefined;
}

/**
 * 归一化 Pi `select` 交互请求的候选项：兼容字符串数组与 `{ label, value }` 对象数组，
 * 避免 `String(obj)` 退化成 `"[object Object]"`。
 */
export function normalizePiUiOptions(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  const out: string[] = [];
  for (const item of raw) {
    if (typeof item === "string") {
      if (item.length > 0) out.push(item);
    } else if (typeof item === "object" && item !== null && !Array.isArray(item)) {
      const rec = item as Record<string, unknown>;
      const label =
        typeof rec.label === "string" && rec.label.trim()
          ? rec.label.trim()
          : typeof rec.value === "string" && rec.value.trim()
            ? rec.value.trim()
            : "";
      if (label) out.push(label);
    } else if (typeof item === "number" || typeof item === "boolean") {
      out.push(String(item));
    }
  }
  return out;
}

/**
 * 解析 Pi `extension_ui_request.timeout`（对齐 Pi 与 t3code 语义）：
 * - 未提供或 `0` → `null`（永不过期）；
 * - 负数 → `0`（立即过期，不应再弹出）；
 * - 正数 → 过期毫秒数。
 */
export function parsePiUiTimeoutMs(raw: unknown): number | null {
  if (typeof raw !== "number" || !Number.isFinite(raw)) return null;
  if (raw === 0) return null;
  if (raw < 0) return 0;
  return Math.trunc(raw);
}

/**
 * 提取 Pi `extension_ui_request` 中 `method === "notify"` 的系统提示文本。
 * 空内容返回 null；过长内容安全截断。
 */
export function formatPiNotifyMessage(ev: Record<string, unknown>): string | null {
  const rawMessage = typeof ev.message === "string" ? ev.message.trim() : "";
  const rawTitle = typeof ev.title === "string" ? ev.title.trim() : "";
  const body = rawMessage || rawTitle;
  if (!body) return null;
  const notifyType = typeof ev.notifyType === "string" ? ev.notifyType.toLowerCase() : "";
  const prefix = notifyType === "error" ? "⚠️ " : notifyType === "warning" ? "ℹ️ " : "";
  const text = rawMessage && rawTitle && rawTitle !== rawMessage ? `${rawTitle}：${rawMessage}` : body;
  return `${prefix}${text}`.slice(0, MAX_NOTIFY_CHARS);
}

/**
 * 扩展 UI 请求：
 * - `notify`：对齐 t3code 直接落库为系统提示，不阻塞会话也不进入 `waiting`；
 * - `select`/`confirm`/`input`/`editor`：要求合法 `id`、兼容对象候选项与 `timeout` 自动过期，
 *   落库并进入 `waiting`，同时携带 `{ requestId, requestMethod }` 发出通知供手机快捷操作。
 */
export function handleExtensionUiRequest(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const method = String(ev.method ?? "");
  const threadId = managed.threadId;

  if (method === "notify") {
    const text = formatPiNotifyMessage(ev);
    if (!text) return;
    appendSystemNotice(rt, threadId, text);
    return;
  }

  if (!UI_METHODS.has(method)) return;

  // 对齐 t3code：缺失真实 request id 时绝不伪造 UUID（否则回包 Pi 不认，导致会话永久卡死）
  const requestId = typeof ev.id === "string" ? ev.id.trim() : "";
  if (!requestId) return;

  const timeoutMs = parsePiUiTimeoutMs(ev.timeout);
  if (timeoutMs === 0) return;

  const defaultTitle =
    method === "confirm"
      ? "需要你的确认"
      : method === "select"
        ? "请选择一项"
        : method === "form"
          ? "请回答以下问题"
          : "请输入内容";
  const title =
    typeof ev.title === "string" && ev.title.trim() ? ev.title.trim() : defaultTitle;
  const fields = method === "form" ? normalizePiFormFields(ev.fields) : undefined;

  const req: PendingUiRequest = {
    id: requestId,
    threadId,
    method: method as PendingUiRequest["method"],
    title,
    message: typeof ev.message === "string" ? ev.message : null,
    options: normalizePiUiOptions(ev.options),
    placeholder: typeof ev.placeholder === "string" ? ev.placeholder : null,
    prefill: typeof ev.prefill === "string" ? ev.prefill : null,
    ...(fields ? { fields } : {}),
    createdAt: new Date().toISOString(),
  };

  rt.db.savePendingRequest(req);
  rt.db.updateThread(threadId, { status: "waiting" });
  if (timeoutMs !== null && timeoutMs > 0) {
    rt.schedulePendingRequestExpiry(managed, req.id, timeoutMs);
  }
  rt.bus.broadcastThread(threadId, {
    type: "ui.request",
    payload: { threadId, request: req },
  });
  rt.emitSnapshotAndSettled(threadId, "needs-input", req.title, {
    requestId: req.id,
    requestMethod: req.method,
  });
}

export function handleCompactionStart(rt: PiEventRuntime, managed: ManagedSession): void {
  clearAgentEndFallbackTimer(managed);
  managed.nativeCompacting = true;
  rt.db.updateThread(managed.threadId, { isCompacting: true });
  rt.broadcastShellSnapshot();
}

function appendSystemNotice(
  rt: PiEventRuntime,
  threadId: string,
  text: string,
): void {
  const sysMsg: ThreadMessage = {
    id: crypto.randomUUID(),
    threadId,
    role: "system",
    text,
    thinking: null,
    toolCalls: [],
    attachments: [],
    usage: null,
    createdAt: new Date().toISOString(),
  };
  rt.db.appendMessage(sysMsg);
  rt.bus.broadcastThread(threadId, {
    type: "message.committed",
    payload: { threadId, message: sysMsg },
  });
}

export function formatPiCompactionEndNotice(ev: Record<string, unknown>): string | null {
  const result = ev.result as Record<string, unknown> | null | undefined;
  if (!result || typeof result !== "object") {
    if (ev.aborted === true) {
      return "上下文压缩已取消";
    }
    const errMsg =
      typeof ev.errorMessage === "string" && ev.errorMessage.trim()
        ? ev.errorMessage.trim().slice(0, 1_000)
        : "未知原因";
    return `⚠️ 上下文压缩失败：${errMsg}`;
  }
  const before = typeof result.tokensBefore === "number" ? result.tokensBefore : 0;
  const after = typeof result.estimatedTokensAfter === "number" ? result.estimatedTokensAfter : 0;
  return `上下文已压缩（${before.toLocaleString()} → ${after.toLocaleString()} tokens）`;
}

export function formatPiAutoRetryStartNotice(ev: Record<string, unknown>): string {
  const attempt =
    typeof ev.attempt === "number" && Number.isFinite(ev.attempt)
      ? Math.max(1, Math.trunc(ev.attempt))
      : 1;
  const maxAttempts =
    typeof ev.maxAttempts === "number" && Number.isFinite(ev.maxAttempts)
      ? Math.max(attempt, Math.trunc(ev.maxAttempts))
      : attempt;
  const delayMs =
    typeof ev.delayMs === "number" && Number.isFinite(ev.delayMs)
      ? Math.max(0, Math.trunc(ev.delayMs))
      : 0;
  const delayText = delayMs >= 1_000 ? `，${Math.round(delayMs / 100) / 10}s 后` : delayMs > 0 ? `，${delayMs}ms 后` : "";
  const errMsg =
    typeof ev.errorMessage === "string" && ev.errorMessage.trim()
      ? `：${ev.errorMessage.trim().slice(0, 500)}`
      : "";
  return `⏳ 请求异常，正在自动重试（第 ${attempt}/${maxAttempts} 次${delayText}）${errMsg}`;
}

export function formatPiAutoRetryEndNotice(ev: Record<string, unknown>): {
  readonly ok: boolean;
  readonly text: string;
  readonly errorMessage: string | null;
} {
  const attempt =
    typeof ev.attempt === "number" && Number.isFinite(ev.attempt)
      ? Math.max(1, Math.trunc(ev.attempt))
      : 1;
  if (ev.success === true) {
    return {
      ok: true,
      text: `自动重试已恢复（第 ${attempt} 次）`,
      errorMessage: null,
    };
  }
  const finalError =
    typeof ev.finalError === "string" && ev.finalError.trim()
      ? ev.finalError.trim().slice(0, 1_000)
      : "Pi 自动重试失败";
  return {
    ok: false,
    text: `⚠️ 自动重试失败（共 ${attempt} 次）：${finalError}`,
    errorMessage: finalError,
  };
}

export function formatPiExtensionErrorNotice(ev: Record<string, unknown>): string | null {
  const rawErr =
    typeof ev.error === "string"
      ? ev.error.trim()
      : typeof ev.message === "string"
        ? ev.message.trim()
        : "";
  if (!rawErr) return null;
  const rawSource =
    typeof ev.extensionPath === "string" && ev.extensionPath.trim()
      ? ev.extensionPath.trim().split(/[/\\]/).pop() ?? ev.extensionPath.trim()
      : typeof ev.event === "string" && ev.event.trim()
        ? ev.event.trim()
        : "";
  const header = rawSource ? `⚠️ 扩展异常（${rawSource}）` : "⚠️ 扩展异常";
  return `${header}：${rawErr}`.slice(0, MAX_NOTIFY_CHARS);
}

export function handleCompactionEnd(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const threadId = managed.threadId;
  managed.nativeCompacting = false;
  const willRetry = ev.result !== null && ev.result !== undefined && ev.willRetry === true;
  rt.db.updateThread(threadId, {
    isCompacting: false,
    // 对齐 t3code：溢出后压缩且即将自动重试时清除上一条错误，避免 settled 误标失败
    ...(willRetry ? { lastError: null } : {}),
  });

  const notice = formatPiCompactionEndNotice(ev);
  if (notice) {
    appendSystemNotice(rt, threadId, notice);
  }

  rt.broadcastShellSnapshot();
  rt.refreshContextFromStats(managed);
  rt.flushHeldPrompts(managed);
}

export function handleAutoRetryStart(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  clearAgentEndFallbackTimer(managed);
  managed.autoRetrying = true;
  appendSystemNotice(rt, managed.threadId, formatPiAutoRetryStartNotice(ev));
  rt.db.updateThread(managed.threadId, { status: "running" });
  rt.broadcastShellSnapshot();
}

export function handleAutoRetryEnd(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  managed.autoRetrying = false;
  const outcome = formatPiAutoRetryEndNotice(ev);
  if (outcome.ok) {
    managed.pendingRequestStartedAt = Date.now();
  }
  appendSystemNotice(rt, managed.threadId, outcome.text);
  // 重试成功时清除此前暂存的错误，避免 agent_settled 误判回合失败
  rt.db.updateThread(managed.threadId, {
    lastError: outcome.ok ? null : outcome.errorMessage,
  });
  rt.broadcastShellSnapshot();
  if (!outcome.ok && !managed.sawAgentSettled && !managed.turnSettled) {
    scheduleAgentEndSettleFallback(rt, managed);
  }
}

export function handleExtensionError(
  rt: PiEventRuntime,
  managed: ManagedSession,
  ev: Record<string, unknown>,
): void {
  const notice = formatPiExtensionErrorNotice(ev);
  if (!notice) return;
  appendSystemNotice(rt, managed.threadId, notice);
}
