import crypto from "node:crypto";
import type { KeyCodeDatabase } from "../db.ts";
import { buildContextSeed } from "../engines.ts";
import { createWorktree } from "../git/GitService.ts";
import type {
  ThreadSummary,
  WorktreeBranchNamingStrategy,
  WorktreeOperationMeta,
  WorktreeSubmodulePolicy,
} from "../types.ts";

export interface ForkThreadInput {
  readonly sourceThreadId: string;
  readonly upToMessageId?: string | null;
  readonly title?: string | null;
  readonly createWorktree?: boolean;
  readonly worktreesBaseDir?: string;
  readonly branchName?: string | null;
  readonly baseRef?: string | null;
  readonly startFromOrigin?: boolean;
  readonly submodulePolicy?: WorktreeSubmodulePolicy;
  readonly branchNamingStrategy?: WorktreeBranchNamingStrategy;
  readonly branchPrefix?: string | null;
  readonly runSetupScript?: boolean;
  /**
   * 可选：ACP 原生 `session/fork` 回调。返回新的 agySessionId 时，新线程会直接
   * resume 这个会话（保留 agy 的 continuation key），不再生成预算化 contextSeed；
   * 返回 null 时完整回落到「克隆历史 + contextSeed」。
   */
  readonly nativeFork?:
    | ((sourceThreadId: string, targetCwd: string, forkAcpMessageId?: string | null) => Promise<string | null>)
    | null;
}

export interface ForkThreadResult {
  readonly thread: ThreadSummary;
  readonly copiedMessages: number;
  readonly sourceThreadId: string;
  readonly upToMessageId: string | null;
  /** 是否走了 agy 的原生 session/fork（便于日志与测试观察）。 */
  readonly nativeForked: boolean;
  readonly worktreeMeta?: WorktreeOperationMeta;
}

/**
 * 从现有会话的指定消息节点（或末尾）分叉出一个独立新会话：
 * - 完整复制可见对话消息（不重复写入 usage_ledger）；
 * - agy 且源会话有活动进程时，优先用 ACP `session/fork` 保留原生续接；
 *   否则生成 contextSeed，确保下一轮在 agy / pi / claude / codex 任意引擎无缝续接上下文；
 * - 可选基于 GitService.createWorktree 同步拉起隔离工作树，方便手机端做 A/B 方案对比。
 */
export async function forkThread(
  db: KeyCodeDatabase,
  input: ForkThreadInput,
): Promise<ForkThreadResult> {
  const source = db.getThreadSummary(input.sourceThreadId);
  if (!source) {
    throw new Error("原会话不存在");
  }

  let targetCwd = source.cwd;
  let targetWorktreePath: string | null = source.worktreePath;
  let targetBranch: string | null = source.branch;
  let worktreeMeta: WorktreeOperationMeta | undefined;

  const newThreadId = crypto.randomUUID();
  if (input.createWorktree) {
    if (!input.worktreesBaseDir) {
      throw new Error("未配置 worktrees 目录");
    }
    const rawBranch =
      input.branchName?.trim() ||
      (input.branchNamingStrategy
        ? undefined
        : `fork-${new Date().toISOString().replace(/[-:T.Z]/g, "").slice(0, 12)}`);
    const wt = await createWorktree({
      repoCwd: source.worktreePath || source.cwd,
      worktreesBaseDir: input.worktreesBaseDir,
      threadId: newThreadId,
      branchName: rawBranch,
      baseRef: input.baseRef?.trim() || undefined,
      startFromOrigin: input.startFromOrigin,
      submodulePolicy: input.submodulePolicy,
      branchNamingStrategy: input.branchNamingStrategy,
      branchPrefix: input.branchPrefix,
      branchHint: input.title?.trim() || source.title,
      runSetupScript: input.runSetupScript,
    });
    if (!wt.ok) {
      throw new Error(wt.error);
    }
    targetCwd = wt.worktreePath;
    targetWorktreePath = wt.worktreePath;
    targetBranch = wt.branch;
    worktreeMeta = wt.meta;
  }

  const baseTitle = source.title.replace(/\s*\(分叉(?:\s*\d+)?\)\s*$/, "").trim() || "新会话";
  const nextTitle = input.title?.trim() || `${baseTitle} (分叉)`;

  const forked = db.createThread({
    id: newThreadId,
    projectId: source.projectId,
    title: nextTitle,
    cwd: targetCwd,
    worktreePath: targetWorktreePath,
    branch: targetBranch,
    provider: source.provider,
    modelId: source.modelId,
    thinkingLevel: source.thinkingLevel,
    engine: source.engine,
    channelId: source.channelId,
    agyAccount: source.agyAccount,
    agyMode: source.agyMode,
    agyPermission: source.agyPermission,
  });

  try {
    // 原生分叉：
    // - 全量分叉直接调用 session/fork；
    // - 截断到指定消息节点时，仅在该消息带有 ACP step-keyed `acpMessageId` 时才调用原生轮次分叉，
    //   避免先分叉再丢弃结果导致上游泄漏孤儿会话。
    const cleanUpToId = input.upToMessageId?.trim() || null;
    let nativeSessionId: string | null = null;
    if (source.engine === "agy" && input.nativeFork) {
      if (!cleanUpToId) {
        try {
          nativeSessionId = await input.nativeFork(source.id, targetCwd, null);
        } catch {
          nativeSessionId = null;
        }
      } else {
        const targetMsg = db.getMessageById(source.id, cleanUpToId);
        const acpMsgId = targetMsg?.acpMessageId?.trim() || null;
        if (acpMsgId) {
          try {
            nativeSessionId = await input.nativeFork(source.id, targetCwd, acpMsgId);
          } catch {
            nativeSessionId = null;
          }
        }
      }
    }
    if (nativeSessionId) {
      db.updateThread(forked.id, { agySessionId: nativeSessionId });
    }

    const cloned = db.cloneMessagesIntoThread(
      source.id,
      forked.id,
      cleanUpToId,
    );
    if (!nativeSessionId) {
      const seed = buildContextSeed(cloned.slice(-40));
      if (seed) {
        db.updateThread(forked.id, { contextSeed: seed });
      }
    }
    const refreshed = db.getThreadSummary(forked.id) ?? forked;
    return {
      thread: refreshed,
      copiedMessages: cloned.length,
      sourceThreadId: source.id,
      upToMessageId: input.upToMessageId?.trim() || null,
      nativeForked: nativeSessionId !== null,
      ...(worktreeMeta ? { worktreeMeta } : {}),
    };
  } catch (err) {
    db.deleteThread(forked.id);
    throw err;
  }
}
