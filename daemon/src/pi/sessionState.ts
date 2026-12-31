import type { ThinkingLevel, ToolCallRecord } from "../types.ts";
import type { PiRpcProcess } from "./PiRpcProcess.ts";

/** 一个用户回合内累积的 assistant 输出（提交前只存在于内存）。 */
export interface ActiveTurnState {
  messageId: string;
  text: string;
  thinking: string;
  /** 当前 assistant 子消息在 `text` / `thinking` 中的起始偏移，供 `text_end` / `thinking_end` 终值校准。 */
  currentMessageTextStart: number;
  currentMessageThinkingStart: number;
  /** 最近一次 assistant 请求开始的毫秒时间戳（用于按请求发出时刻计算缓存 TTL 与 TTFT）。 */
  lastRequestStartedAt: number;
  /** 当前 assistant 子消息收到首个实质性输出的毫秒时间戳，用于计算 TTFT 与流式速率。 */
  currentRequestFirstTokenAt: number | null;
  /** 本回合最近一次测得的首字延迟（毫秒）。 */
  lastRequestTtftMs: number | null;
  /** 本回合最近一次测得的流式输出速率（tok/s）。 */
  lastRequestSpeedTps: number | null;
  toolCalls: Map<string, ToolCallRecord>;
  toolArgsRaw: Map<string, Record<string, unknown>>;
  /** 写/删文件工具执行前的原始内容快照，用于结束时计算精确 +/- 与内联 diff。 */
  preWriteSnapshots?: Map<string, { readonly existed: boolean; readonly content: string | null }>;
  lastUsage: {
    input: number;
    cacheRead: number;
    cacheWrite: number;
    output: number;
    totalTokens: number;
    speedTps?: number | null;
    ttftMs?: number | null;
    costUsd: number;
  } | null;
}

/** 压缩期间暂存的 prompt，待 `compaction_end` 后按 FIFO 顺序补发（对齐 t3code）。 */
export interface HeldPiPrompt {
  readonly command: "prompt" | "steer" | "follow_up";
  readonly params: Record<string, unknown>;
}

/** 一条线程当前绑定的 pi 子进程及其瞬时状态。 */
export interface ManagedSession {
  readonly threadId: string;
  channelId: string;
  readonly proc: PiRpcProcess;
  cwd: string;
  /** Pi 进程上报的原生 sessionId（用于定位 `@tintinweb/pi-subagents` 的 `.output` 流式日志）。 */
  piSessionId?: string | null;
  /** pi 汇报的真实上下文窗口（get_state.model.contextWindow），0 表示未知。 */
  contextWindow: number;
  activeTurn: ActiveTurnState | null;
  availableThinkingLevels: ThinkingLevel[];
  /** Pi 是否正处于原生压缩中（含扩展在 agent_settled 后触发的压缩）。 */
  nativeCompacting: boolean;
  /** 该 Pi 进程是否曾发出过原生 agent_settled（@earendil-works/pi 1.10+ 有；@mariozechner/pi 0.73 无）。 */
  sawAgentSettled?: boolean;
  /** 当前回合是否已执行过 settled 结算，避免 agent_end 兜底与 agent_settled 重复触发。 */
  turnSettled?: boolean;
  /** Pi 是否正在执行自动重试，期间禁止 agent_end 提前触发 settled 兜底。 */
  autoRetrying?: boolean;
  /** 兼容仅发 agent_end 不发 agent_settled 的 Pi 版本的短延时兜底定时器。 */
  agentEndFallbackTimer?: ReturnType<typeof setTimeout> | null;
  /** 压缩期间暂存待补发的 prompt 队列。 */
  heldPrompts: HeldPiPrompt[];
  /** 避免并发重放 heldPrompts。 */
  flushingHeldPrompts?: boolean;
  /** 按 requestId 记录带超时的 extension_ui_request 自动过期定时器。 */
  pendingRequestTimers?: Map<string, ReturnType<typeof setTimeout>>;
  /** 下一次 assistant LLM 请求发出时的毫秒时间戳（由 prompt/agent_start/turn_start/tool_end 锚定）。 */
  pendingRequestStartedAt?: number | null;
  lastActivityAt: number;
  streamFlushTimer: ReturnType<typeof setTimeout> | null;
  lastStderr: string | null;
}

export function createActiveTurn(): ActiveTurnState {
  return {
    messageId: crypto.randomUUID(),
    text: "",
    thinking: "",
    currentMessageTextStart: 0,
    currentMessageThinkingStart: 0,
    lastRequestStartedAt: Date.now(),
    currentRequestFirstTokenAt: null,
    lastRequestTtftMs: null,
    lastRequestSpeedTps: null,
    toolCalls: new Map(),
    toolArgsRaw: new Map(),
    preWriteSnapshots: new Map(),
    lastUsage: null,
  };
}

/** 幂等地保证当前会话存在一个进行中的回合。 */
export function ensureActiveTurn(managed: ManagedSession): ActiveTurnState {
  if (!managed.activeTurn) {
    managed.activeTurn = createActiveTurn();
  }
  return managed.activeTurn;
}

export function summarizeArgs(args: unknown): string {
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

export function extractResultText(result: unknown): string {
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

/** 列表/通知用的一行纯文本预览（去掉代码块与 Markdown 标记）。 */
export function cleanPreview(text: string): string | null {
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
