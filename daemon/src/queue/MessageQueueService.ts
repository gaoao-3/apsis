import type { KeyCodeDatabase } from "../db.ts";
import type { CheckpointService } from "../git/CheckpointService.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type { QueuedMessageRecord, ThreadMessage } from "../types.ts";

const MAX_QUEUE_PER_THREAD = 20;

export interface MessageQueueDispatcher {
  sendMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode?: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): Promise<{ readonly disposition: string; readonly message: ThreadMessage }>;
  abortThread(threadId: string): Promise<void>;
}

/**
 * 会话级待发消息队列：
 * - Agent 运行中时把下一条指令安全排队（持久化到 SQLite，重启不丢）；
 * - 当前回合正常结束后自动按 FIFO 出队投递，并在发送前自动拍回合代码检查点；
 * - 若回合失败或等待用户确认（needs-input），暂停自动出队，避免在异常状态盲目继续。
 */
export class MessageQueueService {
  private readonly db: KeyCodeDatabase;
  private readonly dispatcher: MessageQueueDispatcher;
  private readonly eventBus: DaemonEventBus;
  private readonly checkpoints?: CheckpointService;
  private readonly draining = new Set<string>();
  private readonly timers = new Map<string, ReturnType<typeof setTimeout>>();

  constructor(deps: {
    readonly db: KeyCodeDatabase;
    readonly dispatcher: MessageQueueDispatcher;
    readonly eventBus: DaemonEventBus;
    readonly checkpoints?: CheckpointService;
  }) {
    this.db = deps.db;
    this.dispatcher = deps.dispatcher;
    this.eventBus = deps.eventBus;
    this.checkpoints = deps.checkpoints;
  }

  list(threadId: string): QueuedMessageRecord[] {
    return this.db.listQueuedMessages(threadId);
  }

  private broadcastQueue(threadId: string): QueuedMessageRecord[] {
    const items = this.db.listQueuedMessages(threadId);
    this.eventBus.broadcastThread(threadId, {
      type: "thread.queue.updated",
      payload: { threadId, items },
    });
    return items;
  }

  enqueue(input: {
    readonly threadId: string;
    readonly text: string;
    readonly mode?: "auto" | "steer" | "follow_up";
    readonly attachmentIds?: readonly string[];
  }): { readonly item: QueuedMessageRecord; readonly items: QueuedMessageRecord[] } {
    const thread = this.db.getThreadSummary(input.threadId);
    if (!thread) {
      throw new Error("会话不存在");
    }
    const text = input.text.trim();
    const attachments = input.attachmentIds ?? [];
    if (!text && attachments.length === 0) {
      throw new Error("排队消息不能为空");
    }
    const existing = this.db.listQueuedMessages(input.threadId);
    if (existing.length >= MAX_QUEUE_PER_THREAD) {
      throw new Error(`单会话排队消息上限为 ${MAX_QUEUE_PER_THREAD} 条`);
    }
    const item = this.db.enqueueMessage({
      threadId: input.threadId,
      text: input.text,
      mode: input.mode ?? "follow_up",
      attachmentIds: attachments,
    });
    const items = this.broadcastQueue(input.threadId);

    // 若会话当前本来就是空闲状态，150ms 后自动出队执行
    if (thread.status === "idle") {
      this.scheduleDrain(input.threadId, 100);
    }
    return { item, items };
  }

  remove(threadId: string, itemId: string): QueuedMessageRecord[] {
    const removed = this.db.deleteQueuedMessage(threadId, itemId);
    if (!removed) {
      throw new Error("排队消息不存在");
    }
    return this.broadcastQueue(threadId);
  }

  update(
    threadId: string,
    itemId: string,
    patch: {
      readonly text?: string;
      readonly mode?: "auto" | "steer" | "follow_up";
    },
  ): { readonly item: QueuedMessageRecord; readonly items: QueuedMessageRecord[] } {
    const existing = this.db.getQueuedMessage(itemId);
    if (!existing || existing.threadId !== threadId) {
      throw new Error("排队消息不存在");
    }
    const nextText = patch.text !== undefined ? patch.text : existing.text;
    if (!nextText.trim() && existing.attachmentIds.length === 0) {
      throw new Error("排队消息不能为空");
    }
    const updated = this.db.updateQueuedMessage(threadId, itemId, {
      text: nextText,
      mode: patch.mode,
    });
    if (!updated) {
      throw new Error("排队消息不存在");
    }
    const items = this.broadcastQueue(threadId);
    return { item: updated, items };
  }

  clear(threadId: string): QueuedMessageRecord[] {
    const timer = this.timers.get(threadId);
    if (timer) {
      clearTimeout(timer);
      this.timers.delete(threadId);
    }
    this.db.clearQueuedMessages(threadId);
    return this.broadcastQueue(threadId);
  }

  /**
   * 立即插队发送指定排队项：若当前正在跑回合则先尝试中止/引导，再派发该条消息。
   */
  async sendNow(
    threadId: string,
    itemId: string,
  ): Promise<{ readonly message: ThreadMessage; readonly items: QueuedMessageRecord[] }> {
    const item = this.db.getQueuedMessage(itemId);
    if (!item || item.threadId !== threadId) {
      throw new Error("排队消息不存在");
    }
    this.db.deleteQueuedMessage(threadId, itemId);
    const items = this.broadcastQueue(threadId);

    const thread = this.db.getThreadSummary(threadId);
    if (thread && thread.status === "running") {
      await this.dispatcher.abortThread(threadId).catch(() => {});
    }

    const result = await this.dispatchItem(item);
    return { message: result.message, items };
  }

  /**
   * 由 CompositeEventBus 的 thread.settled 钩子触发。
   * 仅在回合正常完成（completed）时自动续发队列下一条。
   */
  onThreadSettled(threadId: string, kind: "completed" | "failed" | "needs-input"): void {
    if (kind !== "completed") return;
    const pending = this.db.listQueuedMessages(threadId);
    if (pending.length === 0) return;
    this.scheduleDrain(threadId, 180);
  }

  scheduleDrain(threadId: string, delayMs = 150): void {
    if (this.timers.has(threadId)) return;
    const timer = setTimeout(() => {
      this.timers.delete(threadId);
      void this.drainNext(threadId);
    }, delayMs);
    this.timers.set(threadId, timer);
  }

  async drainNext(threadId: string): Promise<boolean> {
    if (this.draining.has(threadId)) return false;
    const thread = this.db.getThreadSummary(threadId);
    if (!thread || thread.status === "running" || thread.pendingRequest) {
      return false;
    }
    const pendingList = this.db.listQueuedMessages(threadId);
    const next = pendingList[0];
    if (!next) return false;

    this.draining.add(threadId);
    try {
      await this.dispatchItem(next);
      // 仅在真正派发成功后才从 SQLite 出队删除，杜绝瞬时发送失败时静默丢失用户排队消息
      this.db.deleteQueuedMessage(threadId, next.id);
      this.broadcastQueue(threadId);
      return true;
    } catch (err) {
      // 出队派发失败时保留队列原条目，并发出错误事件提示
      this.broadcastQueue(threadId);
      this.eventBus.broadcastThread(threadId, {
        type: "thread.error",
        payload: {
          threadId,
          error: `队列消息自动发送失败：${err instanceof Error ? err.message : String(err)}`,
        },
      });
      return false;
    } finally {
      this.draining.delete(threadId);
    }
  }

  private async dispatchItem(item: QueuedMessageRecord): Promise<{
    readonly disposition: string;
    readonly message: ThreadMessage;
  }> {
    let checkpointId: string | null = null;
    if (this.checkpoints) {
      const label = item.text.trim().replace(/\s+/g, " ").slice(0, 48) || "队列回合快照";
      const chk = await this.checkpoints
        .capture({ threadId: item.threadId, label, kind: "turn" })
        .catch(() => null);
      checkpointId = chk?.id ?? null;
    }
    const result = await this.dispatcher.sendMessage({
      threadId: item.threadId,
      text: item.text,
      mode: item.mode,
      attachmentIds: item.attachmentIds,
    });
    if (checkpointId && result.message?.id) {
      this.checkpoints?.linkMessage(checkpointId, result.message.id);
    }
    return result;
  }

  dispose(): void {
    for (const timer of this.timers.values()) {
      clearTimeout(timer);
    }
    this.timers.clear();
  }
}
