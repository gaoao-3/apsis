import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import { inspectProcessTree, terminateProcessTree } from "../processTree.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import crypto from "node:crypto";

import {
  APSIS_CLIENT_RENDER_INSTRUCTIONS,
  buildArtifactProcessEnv,
  extractInlineArtifactsFromMessage,
} from "../artifacts.ts";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type { DaemonConfig } from "../config.ts";
import type { KeyCodeDatabase } from "../db.ts";
import { computeMessageCostBreakdown } from "../modelPricing.ts";
import {
  defaultPromptCacheTtlMs,
  resolveEffectiveContextWindow,
  resolvePromptCacheAnchorIso,
} from "../modelWindow.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type {
  AttachmentRef,
  ContextStats,
  LiveStreamState,
  ThinkingLevel,
  ThreadMessage,
  TodoItem,
  ToolCallRecord,
} from "../types.ts";

export type CliHarnessDriver = "claude" | "codex";

export interface HarnessModelDescriptor {
  readonly modelId: string;
  readonly name: string;
  readonly contextWindow?: number;
}

export interface HarnessModeDescriptor {
  readonly id: string;
  readonly name: string;
  readonly description: string;
}

const STREAM_FLUSH_MS = 70;

export const CLAUDE_MODELS: readonly HarnessModelDescriptor[] = [
  { modelId: "claude-sonnet-4-6", name: "Claude Sonnet 4.6", contextWindow: 200_000 },
  { modelId: "claude-opus-4-6", name: "Claude Opus 4.6", contextWindow: 200_000 },
  { modelId: "claude-haiku-4-5", name: "Claude Haiku 4.5", contextWindow: 200_000 },
  { modelId: "sonnet", name: "Claude Sonnet (默认别名)", contextWindow: 200_000 },
  { modelId: "opus", name: "Claude Opus (默认别名)", contextWindow: 200_000 },
  { modelId: "haiku", name: "Claude Haiku (默认别名)", contextWindow: 200_000 },
];

export const CODEX_MODELS: readonly HarnessModelDescriptor[] = [
  { modelId: "gpt-5.4", name: "GPT-5.4", contextWindow: 400_000 },
  { modelId: "gpt-5.3-codex", name: "GPT-5.3 Codex", contextWindow: 400_000 },
  { modelId: "gpt-5.2-codex", name: "GPT-5.2 Codex", contextWindow: 400_000 },
  { modelId: "gpt-5-codex", name: "GPT-5 Codex", contextWindow: 400_000 },
  { modelId: "o3", name: "o3", contextWindow: 200_000 },
  { modelId: "o4-mini", name: "o4-mini", contextWindow: 200_000 },
];

export const CLAUDE_MODES: readonly HarnessModeDescriptor[] = [
  { id: "acceptEdits", name: "自动编辑", description: "自动批准工作区文件编辑，其它命令按策略询问" },
  { id: "default", name: "标准询问", description: "遵循 Claude Code 默认权限策略" },
  { id: "plan", name: "规划只读", description: "仅阅读分析与制定计划，不修改文件" },
  { id: "bypassPermissions", name: "全自动放行", description: "跳过权限确认（等同 --dangerously-skip-permissions）" },
];

export const CODEX_MODES: readonly HarnessModeDescriptor[] = [
  { id: "full-auto", name: "自动沙盒", description: "工作区内自动读写并运行沙盒命令（--full-auto）" },
  { id: "read-only", name: "只读规划", description: "仅读取与分析代码（--sandbox read-only）" },
  { id: "yolo", name: "全放行", description: "跳过沙盒与审批（--dangerously-bypass-approvals-and-sandbox）" },
];

export function getHarnessModels(driver: CliHarnessDriver): readonly HarnessModelDescriptor[] {
  return driver === "claude" ? CLAUDE_MODELS : CODEX_MODELS;
}

export function getHarnessModes(driver: CliHarnessDriver): readonly HarnessModeDescriptor[] {
  return driver === "claude" ? CLAUDE_MODES : CODEX_MODES;
}

export function getHarnessThinkingLevels(driver: CliHarnessDriver): readonly ThinkingLevel[] {
  if (driver === "codex") {
    return ["low", "medium", "high", "xhigh"];
  }
  return ["off", "low", "medium", "high", "max"];
}

export function buildClaudeExecArgs(input: {
  readonly sessionId: string | null;
  readonly modelId: string | null;
  readonly thinkingLevel?: ThinkingLevel;
  readonly mode: string | null;
  readonly permission: "follow" | "auto" | "ask";
  readonly systemPromptAppend: string | null;
  readonly extraArgs: readonly string[];
}): string[] {
  const args: string[] = [
    "-p",
    "--output-format",
    "stream-json",
    "--verbose",
    "--include-partial-messages",
  ];
  if (input.sessionId) {
    args.push("--resume", input.sessionId);
  }
  if (input.modelId?.trim()) {
    args.push("--model", input.modelId.trim());
  }
  const claudeEffort =
    input.thinkingLevel === "minimal" || input.thinkingLevel === "low"
      ? "low"
      : input.thinkingLevel === "medium"
        ? "medium"
        : input.thinkingLevel === "high"
          ? "high"
          : input.thinkingLevel === "xhigh"
            ? "xhigh"
            : input.thinkingLevel === "max"
              ? "max"
              : null;
  if (claudeEffort) {
    args.push("--effort", claudeEffort);
  }
  // 显式 plan 只读模式优先于残留的 permission="auto"
  if (input.mode === "plan") {
    args.push("--permission-mode", "plan");
  } else if (input.permission === "auto" || input.mode === "bypassPermissions") {
    args.push("--dangerously-skip-permissions");
  } else if (input.mode === "acceptEdits" || input.mode === "accept-edits") {
    args.push("--permission-mode", "acceptEdits");
  } else if (input.mode === "dontAsk") {
    args.push("--permission-mode", "dontAsk");
  } else if (input.permission === "ask" || input.mode === "default") {
    args.push("--permission-mode", "default");
  } else {
    args.push("--permission-mode", "acceptEdits");
  }
  if (!input.sessionId && input.systemPromptAppend?.trim()) {
    args.push("--append-system-prompt", input.systemPromptAppend.trim());
  }
  if (input.extraArgs.length > 0) {
    args.push(...input.extraArgs);
  }
  return args;
}

export function buildCodexExecArgs(input: {
  readonly sessionId: string | null;
  readonly cwd: string;
  readonly modelId: string | null;
  readonly thinkingLevel: ThinkingLevel;
  readonly mode: string | null;
  readonly permission: "follow" | "auto" | "ask";
  readonly extraArgs: readonly string[];
}): string[] {
  const effort =
    input.thinkingLevel === "minimal" || input.thinkingLevel === "low"
      ? "low"
      : input.thinkingLevel === "high"
        ? "high"
        : input.thinkingLevel === "xhigh" || input.thinkingLevel === "max"
          ? "xhigh"
          : "medium";

  const args: string[] = ["exec"];
  if (input.sessionId) {
    args.push("resume", input.sessionId);
  }
  args.push("--json");
  if (!input.sessionId) {
    args.push("--skip-git-repo-check", "-C", input.cwd);
  }
  if (input.modelId?.trim()) {
    args.push("--model", input.modelId.trim());
  }
  if (input.thinkingLevel !== "off") {
    args.push("-c", `model_reasoning_effort=${effort}`);
  }
  // 显式只读模式优先于残留的 permission="auto"，且在 exec resume 时通过 -c 持续生效
  if (input.mode === "read-only" || input.mode === "plan") {
    if (input.sessionId) {
      args.push("-c", "sandbox_mode=read-only");
    } else {
      args.push("--sandbox", "read-only");
    }
  } else if (input.permission === "auto" || input.mode === "yolo") {
    args.push("--dangerously-bypass-approvals-and-sandbox");
  } else if (input.permission === "ask") {
    args.push("-c", "approval_policy=untrusted");
  } else if (input.sessionId) {
    args.push("-c", "sandbox_mode=workspace-write");
  } else {
    args.push("--full-auto");
  }
  if (input.extraArgs.length > 0) {
    args.push(...input.extraArgs);
  }
  // 从 stdin 读取完整提示词，避免换行、引号或超长上下文受 shell 参数限制
  args.push("-");
  return args;
}

export interface HarnessTurnAccumulator {
  readonly messageId: string;
  readonly startedAt: number;
  firstTokenAt: number | null;
  sessionId: string | null;
  modelId: string | null;
  text: string;
  thinking: string;
  sawStreamTextDelta: boolean;
  sawStreamThinkingDelta: boolean;
  readonly codexTextItems?: Map<string, string>;
  readonly codexReasoningItems?: Map<string, string>;
  readonly toolCalls: Map<string, ToolCallRecord>;
  readonly toolStartedAt: Map<string, number>;
  todos: TodoItem[] | null;
  usage: {
    inputTokens: number;
    cachedTokens: number;
    cacheWriteTokens: number;
    outputTokens: number;
    costUsd: number;
  } | null;
  errorText: string | null;
}

function summarizeToolInput(name: string, input: unknown): string {
  if (!input || typeof input !== "object") return typeof input === "string" ? input.slice(0, 140) : "";
  const obj = input as Record<string, unknown>;
  const cmd = obj.command ?? obj.CommandLine ?? obj.cmd;
  if (typeof cmd === "string" && cmd.trim()) return cmd.trim().slice(0, 140);
  const pathVal = obj.file_path ?? obj.path ?? obj.TargetFile ?? obj.pattern ?? obj.query ?? obj.url;
  if (typeof pathVal === "string" && pathVal.trim()) return pathVal.trim().slice(0, 140);
  if (name === "TodoWrite" && Array.isArray(obj.todos)) {
    return `${obj.todos.length} 项待办`;
  }
  return JSON.stringify(obj).slice(0, 140);
}

function extractTextFromBlocks(content: unknown): string {
  if (typeof content === "string") return content;
  if (!Array.isArray(content)) return "";
  return content
    .map((item) => {
      if (typeof item === "string") return item;
      if (item && typeof item === "object" && typeof (item as { text?: unknown }).text === "string") {
        return (item as { text: string }).text;
      }
      return "";
    })
    .filter(Boolean)
    .join("\n");
}

function normalizeClaudeTodos(rawTodos: unknown): TodoItem[] | null {
  if (!Array.isArray(rawTodos)) return null;
  const out: TodoItem[] = [];
  rawTodos.forEach((raw, idx) => {
    if (!raw || typeof raw !== "object") return;
    const obj = raw as Record<string, unknown>;
    const subject = String(obj.content ?? obj.subject ?? obj.title ?? "").trim();
    if (!subject) return;
    const rawStatus = String(obj.status ?? "pending").toLowerCase();
    const status: TodoItem["status"] =
      rawStatus === "completed" || rawStatus === "done"
        ? "completed"
        : rawStatus === "in_progress" || rawStatus === "active" || rawStatus === "running"
          ? "in_progress"
          : rawStatus === "skipped" || rawStatus === "skip" || rawStatus === "cancelled" || rawStatus === "canceled"
            ? "skipped"
            : rawStatus === "failed" || rawStatus === "error"
              ? "failed"
              : "pending";
    out.push({
      id: idx + 1,
      subject,
      description: String(obj.description ?? ""),
      activeForm: String(obj.activeForm ?? subject),
      status,
    });
  });
  return out.length > 0 ? out : null;
}

/** 解析单行 Claude Code `--output-format stream-json` NDJSON 事件。 */
export function applyClaudeStreamEvent(
  acc: HarnessTurnAccumulator,
  ev: Record<string, unknown>,
): { readonly changed: boolean; readonly todosUpdated: boolean } {
  const type = String(ev.type ?? "");
  let changed = false;
  let todosUpdated = false;

  if (typeof ev.session_id === "string" && ev.session_id.trim()) {
    acc.sessionId = ev.session_id.trim();
  }

  if (type === "system") {
    if (typeof ev.model === "string" && ev.model.trim()) {
      acc.modelId = ev.model.trim();
    }
    return { changed: false, todosUpdated: false };
  }

  if (type === "stream_event") {
    const inner = ev.event as Record<string, unknown> | undefined;
    if (inner?.type === "message_start") {
      // 多步工具回合中每步 assistant message 开始时重置本步流式标记，避免漏吞后续步骤正文
      acc.sawStreamTextDelta = false;
      acc.sawStreamThinkingDelta = false;
      return { changed: false, todosUpdated: false };
    }
    if (inner?.type === "content_block_delta") {
      const delta = inner.delta as Record<string, unknown> | undefined;
      if (delta?.type === "text_delta" && typeof delta.text === "string" && delta.text.length > 0) {
        if (acc.firstTokenAt === null) acc.firstTokenAt = Date.now();
        if (!acc.sawStreamTextDelta && acc.text.length > 0 && !acc.text.endsWith("\n")) {
          acc.text += "\n\n";
        }
        acc.sawStreamTextDelta = true;
        acc.text += delta.text;
        changed = true;
      } else if (
        delta?.type === "thinking_delta" &&
        typeof delta.thinking === "string" &&
        delta.thinking.length > 0
      ) {
        if (!acc.sawStreamThinkingDelta && acc.thinking.length > 0 && !acc.thinking.endsWith("\n")) {
          acc.thinking += "\n";
        }
        acc.sawStreamThinkingDelta = true;
        acc.thinking += delta.thinking;
        changed = true;
      }
    }
    return { changed, todosUpdated };
  }

  if (type === "assistant") {
    const msg = ev.message as { model?: unknown; content?: unknown } | undefined;
    if (typeof msg?.model === "string" && msg.model.trim()) {
      acc.modelId = msg.model.trim();
    }
    const blocks = Array.isArray(msg?.content) ? msg.content : [];
    for (const rawBlock of blocks) {
      if (!rawBlock || typeof rawBlock !== "object") continue;
      const block = rawBlock as Record<string, unknown>;
      if (block.type === "text" && typeof block.text === "string" && block.text.length > 0) {
        if (!acc.sawStreamTextDelta) {
          if (acc.firstTokenAt === null) acc.firstTokenAt = Date.now();
          acc.text = acc.text ? `${acc.text}\n${block.text}` : block.text;
          changed = true;
        }
      } else if (
        block.type === "thinking" &&
        typeof block.thinking === "string" &&
        block.thinking.length > 0
      ) {
        if (!acc.sawStreamThinkingDelta) {
          acc.thinking = acc.thinking ? `${acc.thinking}\n${block.thinking}` : block.thinking;
          changed = true;
        }
      } else if (block.type === "tool_use") {
        const id = String(block.id ?? crypto.randomUUID());
        const name = String(block.name ?? "tool");
        const inputObj = block.input;
        acc.toolStartedAt.set(id, Date.now());
        acc.toolCalls.set(id, {
          toolCallId: id,
          toolName: name,
          argsSummary: summarizeToolInput(name, inputObj),
          argsJson: typeof inputObj === "string" ? inputObj : JSON.stringify(inputObj ?? {}),
          status: "running",
          resultText: null,
          durationMs: null,
        });
        changed = true;
        if (name === "TodoWrite" && inputObj && typeof inputObj === "object") {
          const parsedTodos = normalizeClaudeTodos((inputObj as { todos?: unknown }).todos);
          if (parsedTodos) {
            acc.todos = parsedTodos;
            todosUpdated = true;
          }
        }
      }
    }
    return { changed, todosUpdated };
  }

  if (type === "user") {
    const msg = ev.message as { content?: unknown } | undefined;
    const blocks = Array.isArray(msg?.content) ? msg.content : [];
    for (const rawBlock of blocks) {
      if (!rawBlock || typeof rawBlock !== "object") continue;
      const block = rawBlock as Record<string, unknown>;
      if (block.type === "tool_result") {
        const id = String(block.tool_use_id ?? "");
        const prev = acc.toolCalls.get(id);
        if (prev) {
          const startedAt = acc.toolStartedAt.get(id);
          const resultText = extractTextFromBlocks(block.content).slice(0, 12_000) || null;
          acc.toolCalls.set(id, {
            ...prev,
            status: block.is_error === true ? "error" : "completed",
            resultText,
            durationMs: startedAt ? Math.max(0, Date.now() - startedAt) : null,
          });
          changed = true;
        }
      }
    }
    return { changed, todosUpdated };
  }

  if (type === "result") {
    if (ev.is_error === true) {
      const errMsg = typeof ev.result === "string" ? ev.result : "Claude Code 执行失败";
      acc.errorText = errMsg;
    } else if (!acc.text.trim() && typeof ev.result === "string" && ev.result.trim()) {
      acc.text = ev.result;
      changed = true;
    }
    const usage = ev.usage as Record<string, unknown> | undefined;
    const totalCost = typeof ev.total_cost_usd === "number" ? ev.total_cost_usd : 0;
    if (usage || totalCost > 0) {
      const inputTokens = Number(usage?.input_tokens ?? 0) || 0;
      const cachedTokens = Number(usage?.cache_read_input_tokens ?? 0) || 0;
      const cacheWriteTokens = Number(usage?.cache_creation_input_tokens ?? 0) || 0;
      const outputTokens = Number(usage?.output_tokens ?? 0) || 0;
      acc.usage = {
        inputTokens: inputTokens + cachedTokens + cacheWriteTokens,
        cachedTokens,
        cacheWriteTokens,
        outputTokens,
        costUsd: totalCost,
      };
    }
    return { changed, todosUpdated };
  }

  return { changed, todosUpdated };
}

/** 解析单行 OpenAI Codex CLI `codex exec --json` JSONL 事件。 */
export function applyCodexStreamEvent(
  acc: HarnessTurnAccumulator,
  ev: Record<string, unknown>,
): { readonly changed: boolean; readonly todosUpdated: boolean } {
  const type = String(ev.type ?? "");
  let changed = false;
  let todosUpdated = false;

  if (type === "thread.started" && typeof ev.thread_id === "string" && ev.thread_id.trim()) {
    acc.sessionId = ev.thread_id.trim();
    return { changed: false, todosUpdated: false };
  }

  if (type === "item.started" || type === "item.updated" || type === "item.completed") {
    const item = ev.item as Record<string, unknown> | undefined;
    if (!item) return { changed: false, todosUpdated: false };
    const itemType = String(item.type ?? "");
    const itemId = String(item.id ?? crypto.randomUUID());
    const itemStatus = String(item.status ?? (type === "item.completed" ? "completed" : "in_progress"));

    if (itemType === "agent_message" && typeof item.text === "string" && item.text.length > 0) {
      if (acc.firstTokenAt === null) acc.firstTokenAt = Date.now();
      if (acc.codexTextItems) {
        acc.codexTextItems.set(itemId, item.text);
        acc.text = Array.from(acc.codexTextItems.values()).join("\n\n");
      } else {
        acc.text = item.text;
      }
      changed = true;
    } else if (itemType === "reasoning" && typeof item.text === "string" && item.text.length > 0) {
      if (acc.codexReasoningItems) {
        acc.codexReasoningItems.set(itemId, item.text);
        acc.thinking = Array.from(acc.codexReasoningItems.values()).join("\n");
      } else {
        acc.thinking = item.text;
      }
      changed = true;
    } else if (itemType === "command_execution") {
      if (!acc.toolStartedAt.has(itemId)) acc.toolStartedAt.set(itemId, Date.now());
      const command = String(item.command ?? "");
      const out = typeof item.aggregated_output === "string" ? item.aggregated_output : null;
      const exitCode = typeof item.exit_code === "number" ? item.exit_code : null;
      const status: ToolCallRecord["status"] =
        itemStatus === "failed" || (exitCode !== null && exitCode !== 0)
          ? "error"
          : type === "item.completed" || itemStatus === "completed"
            ? "completed"
            : "running";
      const startedAt = acc.toolStartedAt.get(itemId);
      acc.toolCalls.set(itemId, {
        toolCallId: itemId,
        toolName: "bash",
        argsSummary: command.slice(0, 140),
        argsJson: JSON.stringify({ command }),
        status,
        resultText: out ? out.slice(0, 12_000) : null,
        durationMs: status !== "running" && startedAt ? Math.max(0, Date.now() - startedAt) : null,
      });
      changed = true;
    } else if (itemType === "file_change") {
      if (!acc.toolStartedAt.has(itemId)) acc.toolStartedAt.set(itemId, Date.now());
      const changes = Array.isArray(item.changes) ? item.changes : [];
      const paths = changes
        .map((c) => (c && typeof c === "object" ? String((c as { path?: unknown }).path ?? "") : ""))
        .filter(Boolean);
      const status: ToolCallRecord["status"] =
        itemStatus === "failed"
          ? "error"
          : type === "item.completed" || itemStatus === "completed"
            ? "completed"
            : "running";
      const startedAt = acc.toolStartedAt.get(itemId);
      acc.toolCalls.set(itemId, {
        toolCallId: itemId,
        toolName: "edit_file",
        argsSummary: paths.slice(0, 3).join(", ") || "文件变更",
        argsJson: JSON.stringify({ changes }),
        status,
        resultText: paths.length > 0 ? paths.join("\n") : null,
        durationMs: status !== "running" && startedAt ? Math.max(0, Date.now() - startedAt) : null,
      });
      changed = true;
    } else if (itemType === "mcp_tool_call" || itemType === "web_search") {
      if (!acc.toolStartedAt.has(itemId)) acc.toolStartedAt.set(itemId, Date.now());
      const toolName =
        itemType === "web_search"
          ? "web_search"
          : String(item.tool ?? item.name ?? "mcp_tool");
      const summary =
        itemType === "web_search"
          ? String(item.query ?? "")
          : summarizeToolInput(toolName, item.arguments ?? item.input);
      const status: ToolCallRecord["status"] =
        itemStatus === "failed"
          ? "error"
          : type === "item.completed" || itemStatus === "completed"
            ? "completed"
            : "running";
      const startedAt = acc.toolStartedAt.get(itemId);
      acc.toolCalls.set(itemId, {
        toolCallId: itemId,
        toolName,
        argsSummary: summary.slice(0, 140),
        argsJson: JSON.stringify(item.arguments ?? item.input ?? { query: item.query }),
        status,
        resultText:
          typeof item.result === "string"
            ? item.result.slice(0, 12_000)
            : item.result
              ? JSON.stringify(item.result).slice(0, 12_000)
              : null,
        durationMs: status !== "running" && startedAt ? Math.max(0, Date.now() - startedAt) : null,
      });
      changed = true;
    } else if (itemType === "todo_list" && Array.isArray(item.items)) {
      const todos: TodoItem[] = [];
      item.items.forEach((raw, idx) => {
        if (!raw || typeof raw !== "object") return;
        const t = raw as { text?: unknown; completed?: unknown };
        const subject = String(t.text ?? "").trim();
        if (!subject) return;
        todos.push({
          id: idx + 1,
          subject,
          description: "",
          activeForm: subject,
          status: t.completed === true ? "completed" : "pending",
        });
      });
      if (todos.length > 0) {
        acc.todos = todos;
        todosUpdated = true;
      }
    } else if (itemType === "error" && typeof item.message === "string") {
      acc.errorText = item.message;
    }
    return { changed, todosUpdated };
  }

  if (type === "turn.completed") {
    const usage = ev.usage as Record<string, unknown> | undefined;
    if (usage) {
      const inputTokens = Number(usage.input_tokens ?? 0) || 0;
      const cachedTokens = Number(usage.cached_input_tokens ?? 0) || 0;
      const outputTokens = Number(usage.output_tokens ?? 0) || 0;
      acc.usage = {
        inputTokens,
        cachedTokens,
        cacheWriteTokens: 0,
        outputTokens,
        costUsd: 0,
      };
    }
    return { changed, todosUpdated };
  }

  if (type === "turn.failed" || type === "error") {
    const errObj = ev.error as { message?: unknown } | undefined;
    const msg =
      typeof ev.message === "string"
        ? ev.message
        : typeof errObj?.message === "string"
          ? errObj.message
          : "Codex 执行失败";
    acc.errorText = msg;
    return { changed: false, todosUpdated: false };
  }

  return { changed, todosUpdated };
}

interface ActiveHarnessRun {
  readonly threadId: string;
  readonly driver: CliHarnessDriver;
  readonly child: ChildProcessWithoutNullStreams;
  readonly acc: HarnessTurnAccumulator;
  aborted: boolean;
  treeReaped: boolean;
  flushTimer: NodeJS.Timeout | null;
}

interface QueuedHarnessMessage {
  readonly text: string;
  readonly attachments: readonly AttachmentRef[];
}

/**
 * 主流 CLI AI Harness 统一会话管理器：原生适配 Claude Code (`claude`) 与 OpenAI Codex CLI (`codex`)。
 * 每个回合以非交互流式子进程启动，自动持久化并复用各家原生的 `--resume` / `exec resume` 会话句柄。
 */
export class CliHarnessSessionManager {
  private readonly activeRuns = new Map<string, ActiveHarnessRun>();
  private readonly queues = new Map<string, QueuedHarnessMessage[]>();
  private readonly config: DaemonConfig;
  private readonly db: KeyCodeDatabase;
  private readonly bus: DaemonEventBus;
  private readonly channels?: ChannelRegistry;

  constructor(
    config: DaemonConfig,
    db: KeyCodeDatabase,
    bus: DaemonEventBus,
    channels?: ChannelRegistry,
  ) {
    this.config = config;
    this.db = db;
    this.bus = bus;
    this.channels = channels;
  }

  listModels(driver: CliHarnessDriver): readonly HarnessModelDescriptor[] {
    return getHarnessModels(driver);
  }

  getModes(driver: CliHarnessDriver): readonly HarnessModeDescriptor[] {
    return getHarnessModes(driver);
  }

  getAvailableThinkingLevels(driver: CliHarnessDriver): readonly ThinkingLevel[] {
    return getHarnessThinkingLevels(driver);
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    const run = this.activeRuns.get(threadId);
    if (!run) return null;
    return {
      activeMessageId: run.acc.messageId,
      text: run.acc.text,
      thinking: run.acc.thinking,
      toolCalls: [...run.acc.toolCalls.values()],
    };
  }

  disposeSession(threadId: string): void {
    this.queues.delete(threadId);
    const run = this.activeRuns.get(threadId);
    if (!run) return;
    run.aborted = true;
    this.clearFlushTimer(run);
    this.activeRuns.delete(threadId);
    if (!run.treeReaped) {
      run.treeReaped = true;
      terminateProcessTree(run.child.pid, {
        detached: process.platform !== "win32",
        graceMs: 1500,
      });
    }
  }

  async abortThread(threadId: string): Promise<void> {
    this.queues.delete(threadId);
    const run = this.activeRuns.get(threadId);
    if (!run) {
      this.db.updateThread(threadId, { status: "interrupted" });
      this.broadcastShellSnapshot();
      return;
    }
    run.aborted = true;
    this.clearFlushTimer(run);
    this.activeRuns.delete(threadId);
    if (!run.treeReaped) {
      run.treeReaped = true;
      terminateProcessTree(run.child.pid, {
        detached: process.platform !== "win32",
        graceMs: 1500,
      });
    }
    this.commitTurn(run, "已中断", "interrupted");
  }

  async clearThreadContext(threadId: string): Promise<void> {
    this.disposeSession(threadId);
    this.db.clearPendingRequestsForThread(threadId);
    this.db.updateThread(threadId, {
      harnessSessionId: null,
      status: "idle",
      lastError: null,
    });
    this.db.clearContextStats(threadId);
    const stats = this.db.getContextStats(threadId);
    this.bus.broadcastThread(threadId, {
      type: "context.updated",
      payload: { threadId, contextStats: stats },
    });
    this.bus.broadcastThread(threadId, { type: "thread.reset", payload: { threadId } });
    this.broadcastShellSnapshot();
  }

  async updateModelAndThinking(input: {
    readonly threadId: string;
    readonly modelId?: string;
    readonly thinkingLevel?: ThinkingLevel;
  }): Promise<{ readonly availableThinkingLevels: readonly ThinkingLevel[] }> {
    const summary = this.db.getThreadSummary(input.threadId);
    if (!summary) throw new Error("会话不存在");
    const driver = summary.engine === "codex" ? "codex" : "claude";
    this.db.updateThread(input.threadId, {
      ...(input.modelId ? { modelId: input.modelId, provider: driver } : {}),
      ...(input.thinkingLevel ? { thinkingLevel: input.thinkingLevel } : {}),
    });
    this.broadcastShellSnapshot();
    return { availableThinkingLevels: this.getAvailableThinkingLevels(driver) };
  }

  async updateMode(threadId: string, modeId: string): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    const driver = summary.engine === "codex" ? "codex" : "claude";
    const nextPermission: "follow" | "auto" | "ask" =
      driver === "claude"
        ? modeId === "bypassPermissions"
          ? "auto"
          : modeId === "default"
            ? "ask"
            : "follow"
        : modeId === "yolo"
          ? "auto"
          : "follow";
    this.db.updateThread(threadId, { agyMode: modeId, agyPermission: nextPermission });
    this.broadcastShellSnapshot();
  }

  async updatePermission(threadId: string, policy: "follow" | "auto" | "ask"): Promise<void> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    const driver = summary.engine === "codex" ? "codex" : "claude";
    let nextMode: string | undefined;
    if (policy === "auto") {
      nextMode = driver === "codex" ? "yolo" : "bypassPermissions";
    } else if (driver === "claude" && summary.agyMode === "bypassPermissions") {
      nextMode = policy === "ask" ? "default" : "acceptEdits";
    } else if (driver === "codex" && summary.agyMode === "yolo") {
      nextMode = "full-auto";
    }
    this.db.updateThread(threadId, {
      agyPermission: policy,
      ...(nextMode !== undefined ? { agyMode: nextMode } : {}),
    });
    this.broadcastShellSnapshot();
  }

  async sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }> {
    const summary = this.db.getThreadSummary(input.threadId);
    if (!summary) throw new Error("会话不存在");
    if (summary.engine !== "claude" && summary.engine !== "codex") {
      throw new Error(`会话引擎不是 CLI Harness: ${summary.engine}`);
    }

    const attachments: AttachmentRef[] = [];
    for (const attId of input.attachmentIds ?? []) {
      const ref = this.db.getAttachment(attId);
      if (ref) attachments.push(ref);
    }

    const userMsg: ThreadMessage = {
      id: crypto.randomUUID(),
      threadId: input.threadId,
      role: "user",
      text: input.text,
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

    if (this.activeRuns.has(input.threadId)) {
      const q = this.queues.get(input.threadId) ?? [];
      q.push({ text: input.text, attachments });
      this.queues.set(input.threadId, q);
      this.broadcastShellSnapshot();
      return { disposition: "queued", message: userMsg };
    }

    this.startTurn(input.threadId, summary.engine, input.text, attachments);
    return { disposition: "started", message: userMsg };
  }

  getManagedProcesses(): Array<{
    readonly threadId: string;
    readonly engine: CliHarnessDriver;
    readonly pid: number;
    readonly busy: boolean;
    readonly hasSubagentActivity: boolean;
    readonly processCount: number;
    readonly descendantCount: number;
    readonly rssBytes: number;
    readonly idleMs: number;
  }> {
    const out = [];
    for (const [threadId, run] of this.activeRuns) {
      const pid = run.child.pid;
      if (!pid) continue;
      const stats = inspectProcessTree(pid);
      out.push({
        threadId,
        engine: run.driver,
        pid,
        busy: true,
        hasSubagentActivity: false,
        processCount: stats.processCount,
        descendantCount: stats.descendantPids.length,
        rssBytes: stats.totalRssBytes,
        idleMs: 0,
      });
    }
    return out;
  }

  shutdown(): void {
    for (const threadId of [...this.activeRuns.keys()]) {
      this.disposeSession(threadId);
    }
  }

  private startTurn(
    threadId: string,
    driver: CliHarnessDriver,
    rawText: string,
    attachments: readonly AttachmentRef[],
  ): void {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) return;
    const cwd = summary.worktreePath ?? summary.cwd;
    const channel = this.channels?.resolveChannel(summary.channelId, driver) ?? null;
    const runtime = channel
      ? this.channels!.resolveRuntime(channel)
      : {
          binPath: driver === "claude" ? (this.config.claudeBin || "claude") : (this.config.codexBin || "codex"),
          extraArgs: [] as readonly string[],
          env: {} as Readonly<Record<string, string>>,
        };

    const sessionId = summary.harnessSessionId ?? null;
    const contextSeed = !sessionId ? this.db.getContextSeed(threadId) : null;
    const appendNotes = [APSIS_CLIENT_RENDER_INSTRUCTIONS, contextSeed?.trim() || ""]
      .filter(Boolean)
      .join("\n\n");

    const attachmentNote =
      attachments.length > 0
        ? `\n\n[用户附带的文件路径]\n${attachments.map((a) => `- ${a.name}: ${a.path}`).join("\n")}`
        : "";
    let promptText = `${rawText}${attachmentNote}`;
    // Codex 没有独立 --append-system-prompt 标志；首次建会话时温和前置系统协作提示
    if (driver === "codex" && !sessionId && appendNotes) {
      promptText = `[Apsis 移动端渲染与会话交接上下文]\n${appendNotes}\n\n[用户请求]\n${promptText}`;
    }

    const args =
      driver === "claude"
        ? buildClaudeExecArgs({
            sessionId,
            modelId: summary.modelId,
            thinkingLevel: summary.thinkingLevel,
            mode: summary.agyMode,
            permission: summary.agyPermission,
            systemPromptAppend: appendNotes || null,
            extraArgs: runtime.extraArgs,
          })
        : buildCodexExecArgs({
            sessionId,
            cwd,
            modelId: summary.modelId,
            thinkingLevel: summary.thinkingLevel,
            mode: summary.agyMode,
            permission: summary.agyPermission,
            extraArgs: runtime.extraArgs,
          });

    const artifactEnv = buildArtifactProcessEnv(this.config, threadId, cwd, runtime.env);
    const env: NodeJS.ProcessEnv = {
      ...process.env,
      ...(driver === "claude" && summary.thinkingLevel === "off" && runtime.env.MAX_THINKING_TOKENS === undefined
        ? { MAX_THINKING_TOKENS: "0" }
        : {}),
      ...artifactEnv,
    };

    this.db.updateThread(threadId, { status: "running", lastError: null });
    this.broadcastShellSnapshot();

    const prepared = prepareCommandForSpawn(runtime.binPath, args, { env });
    const child = spawn(prepared.command, prepared.args, {
      cwd,
      env,
      detached: process.platform !== "win32",
      stdio: ["pipe", "pipe", "pipe"],
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    }) as ChildProcessWithoutNullStreams;

    if (contextSeed && child.pid) {
      this.db.clearContextSeed(threadId);
    }

    const acc: HarnessTurnAccumulator = {
      messageId: crypto.randomUUID(),
      startedAt: Date.now(),
      firstTokenAt: null,
      sessionId,
      modelId: summary.modelId,
      text: "",
      thinking: "",
      sawStreamTextDelta: false,
      sawStreamThinkingDelta: false,
      codexTextItems: new Map(),
      codexReasoningItems: new Map(),
      toolCalls: new Map(),
      toolStartedAt: new Map(),
      todos: null,
      usage: null,
      errorText: null,
    };

    const run: ActiveHarnessRun = {
      threadId,
      driver,
      child,
      acc,
      aborted: false,
      treeReaped: false,
      flushTimer: null,
    };
    this.activeRuns.set(threadId, run);

    const MAX_HARNESS_STDOUT_BUFFER_CHARS = 32 * 1024 * 1024;
    let stdoutBuf = "";
    let stderrBuf = "";
    child.stdout.setEncoding("utf8");
    child.stderr.setEncoding("utf8");

    child.stdout.on("data", (chunk: string) => {
      stdoutBuf += chunk;
      let start = 0;
      let nl: number;
      while ((nl = stdoutBuf.indexOf("\n", start)) >= 0) {
        const line = stdoutBuf.slice(start, nl).trim();
        start = nl + 1;
        if (!line) continue;
        this.handleStreamLine(run, line);
      }
      if (start > 0) {
        stdoutBuf = stdoutBuf.slice(start);
      } else if (stdoutBuf.length > MAX_HARNESS_STDOUT_BUFFER_CHARS) {
        stdoutBuf = "";
        run.acc.errorText = `${driver} stdout 单行输出超出 32 MiB 安全上限`;
        if (!run.treeReaped) {
          run.treeReaped = true;
          terminateProcessTree(child.pid, { detached: process.platform !== "win32", graceMs: 500 });
        }
      }
    });

    child.stderr.on("data", (chunk: string) => {
      if (stderrBuf.length < 4000) stderrBuf += chunk;
    });

    child.stdin.on("error", () => {});
    try {
      child.stdin.end(promptText);
    } catch {
      /* child may exit immediately */
    }

    let finished = false;
    const finalize = (code: number | null, signal: NodeJS.Signals | null, spawnErr?: Error) => {
      if (finished) return;
      finished = true;
      // 根进程已由 libuv 回收：仅对尚未回收的进程组清扫残留子进程 / 子代理
      if (!run.treeReaped) {
        run.treeReaped = true;
        terminateProcessTree(child.pid, {
          detached: process.platform !== "win32",
          graceMs: 800,
          skipRootSignaling: true,
        });
      }
      if (stdoutBuf.trim()) {
        this.handleStreamLine(run, stdoutBuf.trim());
      }
      if (run.aborted) return;
      this.clearFlushTimer(run);
      this.activeRuns.delete(threadId);

      let errMsg: string | null = run.acc.errorText;
      if (spawnErr) {
        const isNotFound = (spawnErr as NodeJS.ErrnoException).code === "ENOENT";
        const label = driver === "claude" ? "Claude Code (`claude`)" : "OpenAI Codex (`codex`)";
        errMsg = isNotFound
          ? `找不到 ${label} 可执行文件 (${runtime.binPath})，请先在宿主机安装或在渠道设置中配置路径`
          : `${label} 启动失败: ${spawnErr.message}`;
      } else if (!errMsg && code !== 0) {
        errMsg = stderrBuf.trim() || `${driver} 进程异常退出 (code=${code ?? "-"} signal=${signal ?? "-"})`;
      }

      this.commitTurn(run, errMsg, errMsg ? "error" : "idle");

      if (!errMsg) {
        const next = this.queues.get(threadId)?.shift();
        if (next) {
          this.startTurn(threadId, driver, next.text, next.attachments);
        }
      }
    };

    child.on("error", (err) => finalize(null, null, err));
    child.on("close", (code, signal) => finalize(code, signal));
  }

  private handleStreamLine(run: ActiveHarnessRun, line: string): void {
    let ev: Record<string, unknown>;
    try {
      const parsed = JSON.parse(line);
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return;
      ev = parsed as Record<string, unknown>;
    } catch {
      return;
    }

    const prevSessionId = run.acc.sessionId;
    const res =
      run.driver === "claude"
        ? applyClaudeStreamEvent(run.acc, ev)
        : applyCodexStreamEvent(run.acc, ev);

    if (run.acc.sessionId && run.acc.sessionId !== prevSessionId) {
      this.db.updateThread(run.threadId, { harnessSessionId: run.acc.sessionId });
    }
    if (res.todosUpdated && run.acc.todos) {
      const prevTodos = this.db.getTodos(run.threadId);
      if (JSON.stringify(prevTodos) !== JSON.stringify(run.acc.todos)) {
        this.db.setTodos(run.threadId, run.acc.todos);
        this.bus.broadcastThread(run.threadId, {
          type: "todos.updated",
          payload: { threadId: run.threadId, todos: run.acc.todos },
        });
        this.broadcastShellSnapshot();
      }
    }
    if (res.changed) {
      this.scheduleStreamFlush(run);
    }
  }

  private scheduleStreamFlush(run: ActiveHarnessRun): void {
    if (run.flushTimer) return;
    run.flushTimer = setTimeout(() => {
      run.flushTimer = null;
      this.flushStreamNow(run);
    }, STREAM_FLUSH_MS);
  }

  private clearFlushTimer(run: ActiveHarnessRun): void {
    if (run.flushTimer) {
      clearTimeout(run.flushTimer);
      run.flushTimer = null;
    }
  }

  private flushStreamNow(run: ActiveHarnessRun): void {
    const liveStream: LiveStreamState = {
      activeMessageId: run.acc.messageId,
      text: run.acc.text,
      thinking: run.acc.thinking,
      toolCalls: [...run.acc.toolCalls.values()],
    };
    this.bus.broadcastThread(run.threadId, {
      type: "stream.delta",
      payload: { threadId: run.threadId, liveStream },
    });
  }

  private commitTurn(
    run: ActiveHarnessRun,
    errorMessage: string | null,
    finalStatus: "idle" | "error" | "interrupted",
  ): void {
    const threadId = run.threadId;
    const summary = this.db.getThreadSummary(threadId);
    const cwd = summary?.worktreePath ?? summary?.cwd ?? null;
    const effectiveModel = run.acc.modelId ?? summary?.modelId ?? null;

    // 持久化会话句柄与模型名
    if (run.acc.sessionId || (effectiveModel && effectiveModel !== summary?.modelId)) {
      this.db.updateThread(threadId, {
        ...(run.acc.sessionId ? { harnessSessionId: run.acc.sessionId } : {}),
        ...(effectiveModel ? { modelId: effectiveModel, provider: run.driver } : {}),
      });
    }

    const rawText = run.acc.text.trim();
    const extracted = extractInlineArtifactsFromMessage({
      db: this.db,
      bus: this.bus,
      threadId,
      workspaceCwd: cwd,
      text: rawText,
    });
    const finalText = extracted.text;

    const toolCalls: ToolCallRecord[] = [...run.acc.toolCalls.values()].map((tc) =>
      tc.status === "running"
        ? { ...tc, status: errorMessage ? "error" : "completed" }
        : tc,
    );

    const ttftMs =
      run.acc.firstTokenAt !== null ? Math.max(0, run.acc.firstTokenAt - run.acc.startedAt) : null;
    const elapsedSec = Math.max(0.1, (Date.now() - run.acc.startedAt) / 1000);

    let msgUsage: ThreadMessage["usage"] = null;
    if (run.acc.usage) {
      const u = run.acc.usage;
      const pricing = computeMessageCostBreakdown({
        modelId: effectiveModel,
        provider: run.driver,
        engine: run.driver,
        inputTokens: u.inputTokens,
        cachedTokens: u.cachedTokens,
        cacheWriteTokens: u.cacheWriteTokens,
        outputTokens: u.outputTokens,
        reportedCostUsd: u.costUsd,
      });
      const speedTps = u.outputTokens > 0 ? Math.round((u.outputTokens / elapsedSec) * 10) / 10 : null;
      msgUsage = {
        inputTokens: u.inputTokens,
        cachedTokens: u.cachedTokens,
        cacheWriteTokens: u.cacheWriteTokens,
        outputTokens: u.outputTokens,
        speedTps,
        ttftMs,
        costUsd: u.costUsd > 0 ? u.costUsd : pricing.effectiveCostUsd,
      };

      const prevStats = this.db.getContextStats(threadId);
      const ctxWin = resolveEffectiveContextWindow({
        engine: run.driver,
        modelId: effectiveModel,
        usedTokens: u.inputTokens,
      });
      const totalInput = prevStats.totalInputTokens + u.inputTokens;
      const totalCached = prevStats.totalCachedTokens + u.cachedTokens;
      const totalOutput = prevStats.totalOutputTokens + u.outputTokens;
      const turnCacheHit =
        u.inputTokens > 0 ? Math.min(100, Math.round((u.cachedTokens / u.inputTokens) * 1000) / 10) : 0;
      const cumCacheHit =
        totalInput > 0 ? Math.min(100, Math.round((totalCached / totalInput) * 1000) / 10) : 0;
      const cacheAnchorIso = resolvePromptCacheAnchorIso({
        turnStartedAtMs: run.acc.startedAt,
        finishedAtMs: Date.now(),
      });
      const nextStats: ContextStats = {
        ...prevStats,
        contextTokens: u.inputTokens,
        contextWindow: ctxWin.contextWindow,
        contextPercent:
          ctxWin.contextWindow > 0
            ? Math.min(100, Math.round((u.inputTokens / ctxWin.contextWindow) * 1000) / 10)
            : 0,
        contextWindowSource: ctxWin.source,
        turnInputTokens: u.inputTokens,
        turnCachedTokens: u.cachedTokens,
        turnCacheWriteTokens: u.cacheWriteTokens,
        turnCacheHitRate: turnCacheHit,
        totalInputTokens: totalInput,
        totalCachedTokens: totalCached,
        totalOutputTokens: totalOutput,
        cumulativeCacheHitRate: cumCacheHit,
        totalCostUsd: prevStats.totalCostUsd + msgUsage.costUsd,
        lastRequestAt: cacheAnchorIso,
        cacheTtlMs: defaultPromptCacheTtlMs(run.driver, effectiveModel),
        lastTurnSpeedTps: speedTps,
        lastTurnTtftMs: ttftMs,
      };
      this.db.setContextStats(threadId, nextStats);
      this.bus.broadcastThread(threadId, {
        type: "context.updated",
        payload: { threadId, contextStats: nextStats },
      });
    }

    if (finalText || run.acc.thinking.trim() || toolCalls.length > 0) {
      const assistantMsg: ThreadMessage = {
        id: run.acc.messageId,
        threadId,
        role: "assistant",
        text: finalText,
        thinking: run.acc.thinking.trim() || null,
        toolCalls,
        attachments: [],
        usage: msgUsage,
        createdAt: new Date().toISOString(),
      };
      this.db.appendMessage(assistantMsg);
      this.bus.broadcastThread(threadId, {
        type: "message.committed",
        payload: { threadId, message: assistantMsg },
      });
    }

    this.db.updateThread(threadId, {
      status: finalStatus,
      lastError: errorMessage,
      ...(finalText ? { latestAssistantPreview: finalText.slice(0, 140) } : {}),
    });

    this.bus.broadcastThread(threadId, {
      type: "stream.delta",
      payload: { threadId, liveStream: null },
    });
    this.broadcastShellSnapshot();

    const latestSummary = this.db.getThreadSummary(threadId);
    if (latestSummary && finalStatus !== "interrupted") {
      this.bus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId,
          kind: finalStatus === "error" ? "failed" : "completed",
          title: latestSummary.title,
          body: errorMessage
            ? errorMessage.slice(0, 200)
            : (finalText || "执行已完成").slice(0, 200),
        },
      });
    }
  }

  private broadcastShellSnapshot(): void {
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: this.db.listThreadSummaries(false) },
    });
  }
}
