/** 判断一个「看起来还在跑」的回合是否其实已经死了。 */
export interface StalledTurnInput {
  /** 距离上一次 pi 事件过去了多少毫秒。 */
  readonly silenceMs: number;
  /** 触发探查的静默阈值。 */
  readonly stallMs: number;
  /** 线程此刻在等用户回答（权限卡片 / 提问）。 */
  readonly hasPendingRequest: boolean;
  /** 数据库里线程的状态。 */
  readonly status: string;
  /** `get_state` 明确说还在流式输出时为 true，没问出来是 null。 */
  readonly isStreaming: boolean | null;
}

/**
 * 只在「静默够久 + 没有等用户 + 线程仍标 running」时才探查；
 * 探查结果 `isStreaming === true` 说明只是慢，不回收。
 */
export function shouldReclaimStalledTurn(input: StalledTurnInput): boolean {
  if (input.silenceMs < input.stallMs) return false;
  if (input.hasPendingRequest) return false;
  if (input.status !== "running") return false;
  return input.isStreaming !== true;
}

/**
 * 另一种僵尸形态：线程标着 running，但回合已经结束了（`agent_end` 丢了），
 * 此时 activeTurn 为 null、pi 也明确不在流式输出。窗口期极短，靠静默阈值兜住。
 */
export interface OrphanRunningInput {
  readonly silenceMs: number;
  readonly stallMs: number;
  readonly hasPendingRequest: boolean;
  readonly status: string;
  readonly isStreaming: boolean | null;
  /** 还有工具调用标着 running（可能只是跑得久）。 */
  readonly hasRunningToolCall: boolean;
}

export function shouldClearOrphanRunning(input: OrphanRunningInput): boolean {
  if (input.silenceMs < input.stallMs) return false;
  if (input.hasPendingRequest) return false;
  if (input.status !== "running") return false;
  if (input.hasRunningToolCall) return false;
  return input.isStreaming !== true;
}

/** 卡死回收时写进 lastError 的文案（也用于提交那条空回合）。 */
export function stalledTurnMessage(processResponded: boolean): string {
  return processResponded
    ? "这个回合长时间没有任何输出，已自动结束（可能是 provider 异常）"
    : "pi 子进程无响应，回合已自动结束";
}

/** 回合已经结束却没收尾的文案。 */
export const ORPHAN_RUNNING_MESSAGE = "回合结束事件丢失，已自动恢复为空闲";
