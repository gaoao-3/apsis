import crypto from "node:crypto";
import fs from "node:fs";
import type { DaemonConfig } from "../config.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type {
  AttachmentRef,
  ContextStats,
  LiveStreamState,
  ModelDescriptor,
  PendingUiRequest,
  SlashCommandDescriptor,
  ThinkingLevel,
  ThreadMessage,
  ThreadSummary,
  ToolCallRecord,
} from "../types.ts";
import { PiRpcProcess } from "./PiRpcProcess.ts";
import { applyTodoToolCall } from "./todoProjector.ts";

export interface DaemonEventBus {
  broadcastAll(event: { readonly type: string; readonly payload: unknown }): void;
  broadcastThread(threadId: string, event: { readonly type: string; readonly payload: unknown }): void;
}

interface ActiveTurnState {
  messageId: string;
  text: string;
  thinking: string;
  toolCalls: Map<string, ToolCallRecord>;
  toolArgsRaw: Map<string, Record<string, unknown>>;
  lastUsage: {
    input: number;
    cacheRead: number;
    cacheWrite: number;
    output: number;
    totalTokens: number;
    costUsd: number;
  } | null;
}

interface ManagedSession {
  readonly threadId: string;
  readonly proc: PiRpcProcess;
  cwd: string;
  activeTurn: ActiveTurnState | null;
  availableThinkingLevels: ThinkingLevel[];
  lastActivityAt: number;
  streamFlushTimer: ReturnType<typeof setTimeout> | null;
  lastStderr: string | null;
}

function summarizeArgs(args: unknown): string {
  if (typeof args !== "object" || args === null) return "";
  const obj = args as Record<string, unknown>;
  if (typeof obj.command === "string") return obj.command.slice(0, 120);
  if (typeof obj.path === "string") return obj.path;
  if (typeof obj.pattern === "string") return `/${obj.pattern}/`;
  if (typeof obj.query === "string") return obj.query.slice(0, 80);
  if (typeof obj.action === "string") {
    const subj = typeof obj.subject === "string" ? `: ${obj.subject}` : "";
    return `${obj.action}${subj}`;
  }
  const keys = Object.keys(obj);
  return keys.slice(0, 4).join(", ");
}

function extractResultText(result: unknown): string {
  if (typeof result === "string") return result;
  if (typeof result !== "object" || result === null) return "";
  const obj = result as Record<string, unknown>;
  if (Array.isArray(obj.content)) {
    const chunks: string[] = [];
    for (const part of obj.content) {
      if (typeof part === "object" && part !== null) {
        const text = (part as { text?: unknown }).text;
        if (typeof text === "string") chunks.push(text);
      }
    }
    return chunks.join("\n").slice(0, 8000);
  }
  return JSON.stringify(result).slice(0, 4000);
}

function cleanPreview(text: string): string | null {
  const flat = text
    .replace(/```[\s\S]*?```/g, " [代码] ")
    .replace(/`([^`]*)`/g, "$1")
    .replace(/^\s{0,3}#{1,6}\s+/gm, "")
    .replace(/[*_~]{1,2}([^*_~]+)[*_~]{1,2}/g, "$1")
    .replace(/\s+/g, " ")
    .trim();
  if (!flat) return null;
  return flat.length > 140 ? `${flat.slice(0, 139)}…` : flat;
}

export class PiSessionManager {
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly bus: DaemonEventBus;
  private readonly sessions = new Map<string, ManagedSession>();
  private cachedModels: ModelDescriptor[] = [];
  private cachedCommands: SlashCommandDescriptor[] = [];
  private catalogLoaded = false;
  private reaperTimer: ReturnType<typeof setInterval>;

  constructor(config: DaemonConfig, db: KeyCodeDatabase, bus: DaemonEventBus) {
    this.config = config;
    this.db = db;
    this.bus = bus;

    // Reap idle Pi child processes after 20 minutes to keep host memory lean.
    this.reaperTimer = setInterval(() => {
      const cutoff = Date.now() - 20 * 60_000;
      for (const [threadId, managed] of this.sessions) {
        const summary = this.db.getThreadSummary(threadId);
        if (!summary || (summary.status !== "running" && summary.status !== "waiting")) {
          if (managed.lastActivityAt < cutoff) {
            this.disposeSession(threadId);
          }
        }
      }
    }, 60_000);
  }

  shutdown(): void {
    clearInterval(this.reaperTimer);
    for (const threadId of [...this.sessions.keys()]) {
      this.disposeSession(threadId);
    }
  }

  getCachedCatalog(): {
    readonly models: readonly ModelDescriptor[];
    readonly commands: readonly SlashCommandDescriptor[];
  } {
    return { models: this.cachedModels, commands: this.cachedCommands };
  }

  async warmCatalog(cwd: string): Promise<void> {
    if (this.catalogLoaded && this.cachedModels.length > 0) return;
    const proc = new PiRpcProcess();
    try {
      proc.start({
        piBin: this.config.piBin,
        cwd: fs.existsSync(cwd) ? cwd : process.cwd(),
        ephemeral: true,
      });
      await this.refreshCatalogFromProc(proc);
      this.catalogLoaded = true;
    } catch (err) {
      console.warn("[PiSessionManager] warmCatalog warning:", err);
    } finally {
      proc.stop();
    }
  }

  private async refreshCatalogFromProc(proc: PiRpcProcess): Promise<void> {
    try {
      const modelsRes = (await proc.call<{ models?: Array<Record<string, unknown>> }>(
        "get_available_models",
        {},
        15_000,
      )) ?? {};
      if (Array.isArray(modelsRes.models)) {
        this.cachedModels = modelsRes.models.map((m) => ({
          provider: String(m.provider ?? ""),
          id: String(m.id ?? ""),
          name: String(m.name ?? m.id ?? ""),
          reasoning: Boolean(m.reasoning),
          supportsImage: Array.isArray(m.input) ? m.input.includes("image") : false,
          contextWindow: typeof m.contextWindow === "number" ? m.contextWindow : 128_000,
          maxTokens: typeof m.maxTokens === "number" ? m.maxTokens : 8192,
        }));
      }
    } catch {
      // ignore catalog errors
    }

    try {
      const cmdRes = (await proc.call<{ commands?: Array<Record<string, unknown>> }>(
        "get_commands",
        {},
        10_000,
      )) ?? {};
      if (Array.isArray(cmdRes.commands)) {
        this.cachedCommands = cmdRes.commands.map((c) => ({
          name: String(c.name ?? ""),
          description: String(c.description ?? ""),
          source: String(c.source ?? "extension"),
        }));
      }
    } catch {
      // ignore command discovery errors
    }
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    const turn = this.sessions.get(threadId)?.activeTurn;
    if (!turn) return null;
    return {
      activeMessageId: turn.messageId,
      text: turn.text,
      thinking: turn.thinking,
      toolCalls: [...turn.toolCalls.values()],
    };
  }

  getAvailableThinkingLevels(threadId: string): ThinkingLevel[] {
    return this.sessions.get(threadId)?.availableThinkingLevels ?? [
      "off",
      "minimal",
      "low",
      "medium",
      "high",
    ];
  }

  async ensureSession(threadId: string): Promise<ManagedSession> {
    const existing = this.sessions.get(threadId);
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) {
      throw new Error(`会话 ${threadId} 不存在`);
    }

    const effectiveCwd = summary.worktreePath && fs.existsSync(summary.worktreePath)
      ? summary.worktreePath
      : summary.cwd;

    if (existing && existing.proc.isAlive && existing.cwd === effectiveCwd) {
      existing.lastActivityAt = Date.now();
      return existing;
    }
    if (existing) {
      this.disposeSession(threadId);
    }

    const raw = this.db.getThreadRaw(threadId);
    const proc = new PiRpcProcess();
    const managed: ManagedSession = {
      threadId,
      proc,
      cwd: fs.existsSync(effectiveCwd) ? effectiveCwd : process.cwd(),
      activeTurn: null,
      availableThinkingLevels: ["off", "minimal", "low", "medium", "high"],
      lastActivityAt: Date.now(),
      streamFlushTimer: null,
      lastStderr: null,
    };

    proc.on("stderr", (text: string) => {
      managed.lastStderr = text.slice(-800);
    });

    proc.on("event", (ev: Record<string, unknown>) => {
      this.handlePiEvent(managed, ev);
    });

    proc.on("exit", ({ code }) => {
      if (managed.streamFlushTimer) {
        clearTimeout(managed.streamFlushTimer);
        managed.streamFlushTimer = null;
      }
      if (this.sessions.get(threadId) === managed) {
        this.sessions.delete(threadId);
      }
      const cur = this.db.getThreadSummary(threadId);
      if (cur && (cur.status === "running" || cur.status === "waiting")) {
        const errText =
          code !== 0 && code !== null
            ? managed.lastStderr || `Pi 进程意外退出（退出码 ${code}）`
            : null;
        this.db.clearPendingRequestsForThread(threadId);
        this.db.updateThread(threadId, {
          status: errText ? "error" : "idle",
          lastError: errText,
          isCompacting: false,
        });
        this.emitSnapshotAndSettled(threadId, errText ? "failed" : "completed", errText);
      }
    });

    proc.start({
      piBin: this.config.piBin,
      cwd: managed.cwd,
      sessionDir: this.config.sessionsDir,
      sessionId: threadId,
      sessionFile: raw?.piSessionFile && fs.existsSync(raw.piSessionFile) ? raw.piSessionFile : null,
      provider: summary.provider,
      modelId: summary.modelId,
      thinkingLevel: summary.thinkingLevel,
    });

    this.sessions.set(threadId, managed);

    try {
      const state = (await proc.call<Record<string, unknown>>("get_state", {}, 15_000)) ?? {};
      const piSessionFile = typeof state.sessionFile === "string" ? state.sessionFile : null;
      const model = (state.model as Record<string, unknown> | undefined) ?? undefined;
      const thinkingLevel =
        typeof state.thinkingLevel === "string"
          ? (state.thinkingLevel as ThinkingLevel)
          : summary.thinkingLevel;

      this.db.updateThread(threadId, {
        piSessionFile,
        provider: typeof model?.provider === "string" ? model.provider : summary.provider,
        modelId: typeof model?.id === "string" ? model.id : summary.modelId,
        thinkingLevel,
      });

      const levelsRes = (await proc.call<{ levels?: string[] }>(
        "get_available_thinking_levels",
        {},
        8_000,
      )) ?? {};
      if (Array.isArray(levelsRes.levels) && levelsRes.levels.length > 0) {
        managed.availableThinkingLevels = levelsRes.levels as ThinkingLevel[];
      }

      if (!this.catalogLoaded) {
        void this.refreshCatalogFromProc(proc).then(() => {
          this.catalogLoaded = true;
        });
      }
    } catch (err) {
      console.warn(`[PiSessionManager] initial state sync warning for ${threadId}:`, err);
    }

    return managed;
  }

  disposeSession(threadId: string): void {
    const managed = this.sessions.get(threadId);
    if (!managed) return;
    if (managed.streamFlushTimer) clearTimeout(managed.streamFlushTimer);
    this.sessions.delete(threadId);
    managed.proc.stop();
  }

  async sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }> {
    const managed = await this.ensureSession(input.threadId);
    managed.lastActivityAt = Date.now();

    const attachments: AttachmentRef[] = [];
    const piImages: Array<{ type: "image"; data: string; mimeType: string }> = [];
    const extraFileNotes: string[] = [];

    for (const attId of input.attachmentIds ?? []) {
      const att = this.db.getAttachment(attId);
      if (!att || !fs.existsSync(att.path)) continue;
      attachments.push(att);
      if (att.mimeType.startsWith("image/")) {
        const data = fs.readFileSync(att.path).toString("base64");
        piImages.push({ type: "image", data, mimeType: att.mimeType });
      } else {
        extraFileNotes.push(`[用户上传文件: ${att.name} | 路径: ${att.path}]`);
      }
    }

    const combinedText = [input.text.trim(), ...extraFileNotes].filter(Boolean).join("\n\n");
    if (!combinedText && piImages.length === 0) {
      throw new Error("消息内容不能为空");
    }

    const userMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId: input.threadId,
      role: "user",
      text: input.text.trim() || (attachments.length > 0 ? "[附件]" : ""),
      thinking: null,
      toolCalls: [],
      attachments,
      usage: null,
      createdAt: new Date().toISOString(),
    };
    this.db.appendMessage(userMsg);
    this.bus.broadcastThread(input.threadId, {
      type: "message.committed",
      payload: { threadId: input.threadId, message: userMsg },
    });

    const summary = this.db.getThreadSummary(input.threadId);
    if (summary && (summary.title === "新会话" || summary.title === "未命名会话") && input.text.trim()) {
      const autoTitle = input.text.trim().replace(/\s+/g, " ").slice(0, 32);
      this.db.updateThread(input.threadId, { title: autoTitle });
    }

    const isLive = summary?.status === "running" || summary?.status === "waiting";
    let command: "prompt" | "steer" | "follow_up" = "prompt";
    if (input.mode === "steer" && isLive) command = "steer";
    else if (input.mode === "follow_up" && isLive) command = "follow_up";
    else if (isLive && !combinedText.startsWith("/")) command = "steer";

    this.db.updateThread(input.threadId, { status: "running", lastError: null });
    this.broadcastShellSnapshot();

    const params: Record<string, unknown> = { message: combinedText || "请查看图片" };
    if (piImages.length > 0) params.images = piImages;

    const res = (await managed.proc.call<{ disposition?: string }>(command, params, 20_000)) ?? {};
    return { disposition: res.disposition ?? "started", message: userMsg };
  }

  async abortThread(threadId: string): Promise<void> {
    const managed = this.sessions.get(threadId);
    if (!managed) {
      this.db.updateThread(threadId, { status: "interrupted", isCompacting: false });
      this.db.clearPendingRequestsForThread(threadId);
      this.broadcastShellSnapshot();
      return;
    }
    managed.lastActivityAt = Date.now();
    await managed.proc.call("abort", {}, 10_000).catch(() => {});
  }

  async compactThread(threadId: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();
    this.db.updateThread(threadId, { isCompacting: true });
    this.broadcastShellSnapshot();
    await managed.proc.call("compact", {}, 60_000);
  }

  async clearThreadContext(threadId: string): Promise<void> {
    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();
    await managed.proc.call("new_session", {}, 15_000);
    const state = (await managed.proc.call<Record<string, unknown>>("get_state", {}, 10_000)) ?? {};
    this.db.clearMessages(threadId);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, {
      piSessionFile: typeof state.sessionFile === "string" ? state.sessionFile : null,
      status: "idle",
      lastError: null,
      latestAssistantPreview: null,
    });
    this.bus.broadcastThread(threadId, {
      type: "thread.reset",
      payload: { threadId },
    });
    this.broadcastShellSnapshot();
  }

  async updateModelAndThinking(input: {
    readonly threadId: string;
    readonly provider?: string;
    readonly modelId?: string;
    readonly thinkingLevel?: ThinkingLevel;
  }): Promise<{ readonly availableThinkingLevels: ThinkingLevel[] }> {
    const managed = await this.ensureSession(input.threadId);
    managed.lastActivityAt = Date.now();

    if (input.provider && input.modelId) {
      await managed.proc.call("set_model", {
        provider: input.provider,
        modelId: input.modelId,
      });
      this.db.updateThread(input.threadId, {
        provider: input.provider,
        modelId: input.modelId,
      });
      const levelsRes = (await managed.proc.call<{ levels?: string[] }>(
        "get_available_thinking_levels",
        {},
        8_000,
      )) ?? {};
      if (Array.isArray(levelsRes.levels) && levelsRes.levels.length > 0) {
        managed.availableThinkingLevels = levelsRes.levels as ThinkingLevel[];
      }
    }

    if (input.thinkingLevel) {
      await managed.proc.call("set_thinking_level", { level: input.thinkingLevel });
      this.db.updateThread(input.threadId, { thinkingLevel: input.thinkingLevel });
    }

    this.broadcastShellSnapshot();
    return { availableThinkingLevels: managed.availableThinkingLevels };
  }

  async respondUiRequest(input: {
    readonly threadId: string;
    readonly requestId: string;
    readonly value?: string;
    readonly confirmed?: boolean;
    readonly cancelled?: boolean;
  }): Promise<void> {
    const managed = this.sessions.get(input.threadId);
    this.db.deletePendingRequest(input.requestId);
    if (managed && managed.proc.isAlive) {
      managed.lastActivityAt = Date.now();
      managed.proc.sendRaw({
        type: "extension_ui_response",
        id: input.requestId,
        ...(input.cancelled
          ? { cancelled: true }
          : input.confirmed !== undefined
            ? { confirmed: input.confirmed }
            : { value: input.value ?? "" }),
      });
      this.db.updateThread(input.threadId, { status: "running" });
    }
    this.bus.broadcastThread(input.threadId, {
      type: "ui.request",
      payload: { threadId: input.threadId, request: null },
    });
    this.broadcastShellSnapshot();
  }

  async runBashCommand(threadId: string, command: string): Promise<{ readonly output: string; readonly exitCode: number }> {
    const managed = await this.ensureSession(threadId);
    managed.lastActivityAt = Date.now();
    const res = (await managed.proc.call<{ output?: string; exitCode?: number }>(
      "bash",
      { command },
      120_000,
    )) ?? {};
    return {
      output: res.output ?? "",
      exitCode: typeof res.exitCode === "number" ? res.exitCode : 0,
    };
  }

  private handlePiEvent(managed: ManagedSession, ev: Record<string, unknown>): void {
    managed.lastActivityAt = Date.now();
    const type = typeof ev.type === "string" ? ev.type : "";
    const threadId = managed.threadId;

    if (type === "agent_start") {
      this.db.updateThread(threadId, { status: "running", lastError: null });
      this.broadcastShellSnapshot();
      return;
    }

    if (type === "message_start") {
      const msg = (ev.message as Record<string, unknown> | undefined) ?? {};
      if (msg.role === "assistant") {
        if (!managed.activeTurn) {
          managed.activeTurn = {
            messageId: crypto.randomUUID(),
            text: "",
            thinking: "",
            toolCalls: new Map(),
            toolArgsRaw: new Map(),
            lastUsage: null,
          };
        }
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (type === "message_update") {
      if (!managed.activeTurn) {
        managed.activeTurn = {
          messageId: crypto.randomUUID(),
          text: "",
          thinking: "",
          toolCalls: new Map(),
          toolArgsRaw: new Map(),
          lastUsage: null,
        };
      }
      const sub = (ev.assistantMessageEvent as Record<string, unknown> | undefined) ?? {};
      const subType = typeof sub.type === "string" ? sub.type : "";
      if (subType === "text_delta" && typeof sub.delta === "string") {
        managed.activeTurn.text += sub.delta;
      } else if (subType === "thinking_delta" && typeof sub.delta === "string") {
        managed.activeTurn.thinking += sub.delta;
      }

      if (typeof ev.usage === "object" && ev.usage !== null) {
        this.ingestUsage(managed, ev.usage as Record<string, unknown>, false);
      }
      this.scheduleStreamFlush(managed);
      return;
    }

    if (type === "tool_execution_start") {
      const toolCallId = String(ev.toolCallId ?? crypto.randomUUID());
      const toolName = String(ev.toolName ?? "tool");
      const argsObj =
        typeof ev.args === "object" && ev.args !== null
          ? (ev.args as Record<string, unknown>)
          : {};
      if (!managed.activeTurn) {
        managed.activeTurn = {
          messageId: crypto.randomUUID(),
          text: "",
          thinking: "",
          toolCalls: new Map(),
          toolArgsRaw: new Map(),
          lastUsage: null,
        };
      }
      managed.activeTurn.toolArgsRaw.set(toolCallId, argsObj);
      managed.activeTurn.toolCalls.set(toolCallId, {
        toolCallId,
        toolName,
        argsSummary: summarizeArgs(argsObj),
        argsJson: JSON.stringify(argsObj, null, 2).slice(0, 4000),
        status: "running",
        resultText: null,
        durationMs: null,
      });
      this.flushStreamNow(managed);
      return;
    }

    if (type === "tool_execution_update") {
      const toolCallId = String(ev.toolCallId ?? "");
      const existing = managed.activeTurn?.toolCalls.get(toolCallId);
      if (existing && managed.activeTurn) {
        managed.activeTurn.toolCalls.set(toolCallId, {
          ...existing,
          resultText: extractResultText(ev.partialResult),
        });
        this.scheduleStreamFlush(managed);
      }
      return;
    }

    if (type === "tool_execution_end") {
      const toolCallId = String(ev.toolCallId ?? "");
      const toolName = String(ev.toolName ?? "");
      const resultText = extractResultText(ev.result);
      const isError = ev.isError === true;
      const durationMs = typeof ev.durationMs === "number" ? ev.durationMs : null;

      if (managed.activeTurn) {
        const existing = managed.activeTurn.toolCalls.get(toolCallId);
        if (existing) {
          managed.activeTurn.toolCalls.set(toolCallId, {
            ...existing,
            status: isError ? "error" : "completed",
            resultText,
            durationMs,
          });
        }
        if (toolName === "todo") {
          const argsObj = managed.activeTurn.toolArgsRaw.get(toolCallId) ?? {};
          const nextTodos = applyTodoToolCall(this.db.getTodos(threadId), argsObj, resultText);
          this.db.setTodos(threadId, nextTodos);
          this.bus.broadcastThread(threadId, {
            type: "todos.updated",
            payload: { threadId, todos: nextTodos },
          });
          this.broadcastShellSnapshot();
        }
        this.flushStreamNow(managed);
      }
      return;
    }

    if (type === "message_end") {
      const msg = (ev.message as Record<string, unknown> | undefined) ?? {};
      if (msg.role === "assistant") {
        if (managed.streamFlushTimer) {
          clearTimeout(managed.streamFlushTimer);
          managed.streamFlushTimer = null;
        }

        const stopReason = typeof msg.stopReason === "string" ? msg.stopReason : "";
        const errorMessage = typeof msg.errorMessage === "string" ? msg.errorMessage : "";
        if (stopReason === "error" && errorMessage) {
          this.db.updateThread(threadId, { lastError: errorMessage });
        }

        if (Array.isArray(msg.content) && managed.activeTurn) {
          const textParts: string[] = [];
          const thinkingParts: string[] = [];
          for (const part of msg.content) {
            if (typeof part !== "object" || part === null) continue;
            const p = part as Record<string, unknown>;
            if (p.type === "text" && typeof p.text === "string") textParts.push(p.text);
            else if (p.type === "thinking" && typeof p.thinking === "string")
              thinkingParts.push(p.thinking);
          }
          if (textParts.length > 0) {
            const joinedText = textParts.join("");
            if (!managed.activeTurn.text.includes(joinedText)) {
              managed.activeTurn.text = (managed.activeTurn.text ? managed.activeTurn.text + "\n" : "") + joinedText;
            }
          }
          if (thinkingParts.length > 0) {
            const joinedThinking = thinkingParts.join("\n\n---\n\n");
            if (!managed.activeTurn.thinking.includes(joinedThinking)) {
              managed.activeTurn.thinking = (managed.activeTurn.thinking ? managed.activeTurn.thinking + "\n\n---\n\n" : "") + joinedThinking;
            }
          }
        }

        const usageObj =
          typeof msg.usage === "object" && msg.usage !== null
            ? (msg.usage as Record<string, unknown>)
            : null;
        if (usageObj) {
          this.ingestUsage(managed, usageObj, true);
        }

        // If the model stopped to call tools, DO NOT commit early!
        // The assistant turn is still running tool executions.
        if (stopReason === "tool_use" || stopReason === "tool_calls") {
          this.flushStreamNow(managed);
          return;
        }

        // Otherwise, the assistant response has concluded. Commit the unified message.
        this.commitActiveAssistantTurn(managed, errorMessage);
      }
      return;
    }

    if (type === "agent_end" || type === "agent_settled") {
      if (managed.activeTurn) {
        this.commitActiveAssistantTurn(managed);
      }
      this.db.updateThread(threadId, { status: "idle" });
      this.broadcastShellSnapshot();
      return;
    }

    if (type === "extension_ui_request") {
      const method = String(ev.method ?? "");
      if (method === "select" || method === "confirm" || method === "input" || method === "editor") {
        const req: PendingUiRequest = {
          id: String(ev.id ?? crypto.randomUUID()),
          threadId,
          method,
          title: String(ev.title ?? "需要你的确认"),
          message: typeof ev.message === "string" ? ev.message : null,
          options: Array.isArray(ev.options) ? ev.options.map((o) => String(o)) : [],
          placeholder: typeof ev.placeholder === "string" ? ev.placeholder : null,
          prefill: typeof ev.prefill === "string" ? ev.prefill : null,
          createdAt: new Date().toISOString(),
        };
        this.db.savePendingRequest(req);
        this.db.updateThread(threadId, { status: "waiting" });
        this.bus.broadcastThread(threadId, {
          type: "ui.request",
          payload: { threadId, request: req },
        });
        this.emitSnapshotAndSettled(threadId, "needs-input", req.title);
      }
      return;
    }

    if (type === "compaction_start") {
      this.db.updateThread(threadId, { isCompacting: true });
      this.broadcastShellSnapshot();
      return;
    }

    if (type === "compaction_end") {
      this.db.updateThread(threadId, { isCompacting: false });
      const result = ev.result as Record<string, unknown> | undefined;
      if (result) {
        const before = typeof result.tokensBefore === "number" ? result.tokensBefore : 0;
        const after =
          typeof result.estimatedTokensAfter === "number" ? result.estimatedTokensAfter : 0;
        const sysMsg: ThreadMessage = {
          id: crypto.randomUUID(),
          threadId,
          role: "system",
          text: `上下文已压缩（${before.toLocaleString()} → ${after.toLocaleString()} tokens）`,
          thinking: null,
          toolCalls: [],
          attachments: [],
          usage: null,
          createdAt: new Date().toISOString(),
        };
        this.db.appendMessage(sysMsg);
        this.bus.broadcastThread(threadId, {
          type: "message.committed",
          payload: { threadId, message: sysMsg },
        });
      }
      this.broadcastShellSnapshot();
      return;
    }

    if (type === "thinking_level_changed" && typeof ev.level === "string") {
      this.db.updateThread(threadId, { thinkingLevel: ev.level as ThinkingLevel });
      this.broadcastShellSnapshot();
      return;
    }

    if (type === "agent_settled") {
      const aborted = ev.aborted === true;
      const cur = this.db.getThreadSummary(threadId);
      const nextStatus = aborted ? "interrupted" : cur?.lastError ? "error" : "idle";
      this.db.updateThread(threadId, { status: nextStatus, isCompacting: false });
      const kind = aborted || nextStatus === "error" ? "failed" : "completed";
      const detail =
        kind === "failed"
          ? cur?.lastError || "运行已中断"
          : cur?.latestAssistantPreview || "已完成，点击查看结果";
      this.emitSnapshotAndSettled(threadId, kind, detail);
    }
  }

  private commitActiveAssistantTurn(managed: ManagedSession, errorMessage?: string): void {
    const turn = managed.activeTurn;
    if (!turn) return;
    managed.activeTurn = null;

    const threadId = managed.threadId;
    const finalText = turn.text.trim();
    const finalThinking = turn.thinking.trim();
    const toolCalls = [...turn.toolCalls.values()];

    const committed: ThreadMessage = {
      id: turn.messageId,
      threadId,
      role: "assistant",
      text: finalText || (errorMessage ? `⚠️ ${errorMessage}` : ""),
      thinking: finalThinking || null,
      toolCalls,
      attachments: [],
      usage: turn.lastUsage
        ? {
            inputTokens: turn.lastUsage.input,
            cachedTokens: turn.lastUsage.cacheRead,
            outputTokens: turn.lastUsage.output,
            costUsd: turn.lastUsage.costUsd,
          }
        : null,
      createdAt: new Date().toISOString(),
    };

    if (committed.text || committed.thinking || committed.toolCalls.length > 0) {
      this.db.appendMessage(committed);
      const preview = cleanPreview(committed.text);
      if (preview) {
        this.db.updateThread(threadId, { latestAssistantPreview: preview });
      }
      this.bus.broadcastThread(threadId, {
        type: "message.committed",
        payload: { threadId, message: committed },
      });
    }

    this.bus.broadcastThread(threadId, {
      type: "stream.delta",
      payload: { threadId, liveStream: null },
    });
  }
  private ingestUsage(
    managed: ManagedSession,
    usage: Record<string, unknown>,
    commitToTotals: boolean,
  ): ThreadMessage["usage"] {
    const input = typeof usage.input === "number" ? usage.input : 0;
    const cacheRead = typeof usage.cacheRead === "number" ? usage.cacheRead : 0;
    const cacheWrite = typeof usage.cacheWrite === "number" ? usage.cacheWrite : 0;
    const output = typeof usage.output === "number" ? usage.output : 0;
    const totalTokens =
      typeof usage.totalTokens === "number" && usage.totalTokens > 0
        ? usage.totalTokens
        : input + cacheRead + cacheWrite + output;
    const costObj = (usage.cost as Record<string, unknown> | undefined) ?? {};
    const costUsd = typeof costObj.total === "number" ? costObj.total : 0;

    if (totalTokens === 0 && !commitToTotals) return null;

    const summary = this.db.getThreadSummary(managed.threadId);
    const modelMeta = this.cachedModels.find(
      (m) => m.provider === summary?.provider && m.id === summary?.modelId,
    );
    const contextWindow = modelMeta?.contextWindow ?? 128_000;
    const prev = this.db.getContextStats(managed.threadId);

    const turnInputTokens = input + cacheWrite;
    const turnCachedTokens = cacheRead;
    const turnDenom = turnInputTokens + turnCachedTokens;
    const turnCacheHitRate = turnDenom > 0 ? Math.round((turnCachedTokens / turnDenom) * 1000) / 10 : prev.turnCacheHitRate;

    const nextTotalInput = commitToTotals ? prev.totalInputTokens + turnInputTokens : prev.totalInputTokens;
    const nextTotalCached = commitToTotals ? prev.totalCachedTokens + turnCachedTokens : prev.totalCachedTokens;
    const nextTotalOutput = commitToTotals ? prev.totalOutputTokens + output : prev.totalOutputTokens;
    const nextTotalCost = commitToTotals ? prev.totalCostUsd + costUsd : prev.totalCostUsd;
    const cumDenom = nextTotalInput + nextTotalCached;
    const cumulativeCacheHitRate = cumDenom > 0 ? Math.round((nextTotalCached / cumDenom) * 1000) / 10 : 0;

    const contextTokens = totalTokens > 0 ? totalTokens : prev.contextTokens;
    const contextPercent = contextWindow > 0 ? Math.min(100, Math.round((contextTokens / contextWindow) * 1000) / 10) : 0;

    const stats: ContextStats = {
      contextTokens,
      contextWindow,
      contextPercent,
      turnInputTokens: turnInputTokens || prev.turnInputTokens,
      turnCachedTokens: turnCachedTokens || prev.turnCachedTokens,
      turnCacheHitRate,
      totalInputTokens: nextTotalInput,
      totalCachedTokens: nextTotalCached,
      totalOutputTokens: nextTotalOutput,
      cumulativeCacheHitRate,
      totalCostUsd: Math.round(nextTotalCost * 10_000) / 10_000,
    };

    this.db.setContextStats(managed.threadId, stats);
    this.bus.broadcastThread(managed.threadId, {
      type: "context.updated",
      payload: { threadId: managed.threadId, contextStats: stats },
    });

    if (!commitToTotals) return null;
    return {
      inputTokens: turnInputTokens,
      cachedTokens: turnCachedTokens,
      outputTokens: output,
      costUsd,
    };
  }

  private scheduleStreamFlush(managed: ManagedSession): void {
    if (managed.streamFlushTimer) return;
    managed.streamFlushTimer = setTimeout(() => {
      managed.streamFlushTimer = null;
      this.flushStreamNow(managed);
    }, 65);
  }

  private flushStreamNow(managed: ManagedSession): void {
    if (managed.streamFlushTimer) {
      clearTimeout(managed.streamFlushTimer);
      managed.streamFlushTimer = null;
    }
    const turn = managed.activeTurn;
    if (!turn) return;
    this.bus.broadcastThread(managed.threadId, {
      type: "stream.delta",
      payload: {
        threadId: managed.threadId,
        liveStream: {
          activeMessageId: turn.messageId,
          text: turn.text,
          thinking: turn.thinking,
          toolCalls: [...turn.toolCalls.values()],
        },
      },
    });
  }

  private broadcastShellSnapshot(): void {
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: this.db.listThreadSummaries(false) },
    });
  }

  private emitSnapshotAndSettled(
    threadId: string,
    kind: "completed" | "failed" | "needs-input",
    body: string | null,
  ): void {
    const summary = this.db.getThreadSummary(threadId);
    this.broadcastShellSnapshot();
    if (summary) {
      this.bus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId,
          kind,
          title: summary.title,
          body: body ?? "已完成，点击查看结果",
        },
      });
    }
  }
}
