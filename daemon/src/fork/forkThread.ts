import crypto from "node:crypto";
import type { KeyCodeDatabase } from "../db.ts";
import { buildContextSeed } from "../engines.ts";
import { createWorktree } from "../git/GitService.ts";
import type { ThreadSummary } from "../types.ts";

export interface ForkThreadInput {
  readonly sourceThreadId: string;
  readonly upToMessageId?: string | null;
  readonly title?: string | null;
  readonly createWorktree?: boolean;
  readonly worktreesBaseDir?: string;
  readonly branchName?: string | null;
  readonly baseRef?: string | null;
}

export interface ForkThreadResult {
  readonly thread: ThreadSummary;
  readonly copiedMessages: number;
  readonly sourceThreadId: string;
  readonly upToMessageId: string | null;
}

/**
 * 从现有会话的指定消息节点（或末尾）分叉出一个独立新会话：
 * - 完整复制可见对话消息（不重复写入 usage_ledger）；
 * - 生成 contextSeed，确保下一轮在 agy / pi / claude / codex 任意引擎无缝续接上下文；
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

  const newThreadId = crypto.randomUUID();
  if (input.createWorktree) {
    if (!input.worktreesBaseDir) {
      throw new Error("未配置 worktrees 目录");
    }
    const rawBranch =
      input.branchName?.trim() ||
      `fork-${new Date().toISOString().replace(/[-:T.Z]/g, "").slice(0, 12)}`;
    const wt = await createWorktree({
      repoCwd: source.worktreePath || source.cwd,
      worktreesBaseDir: input.worktreesBaseDir,
      threadId: newThreadId,
      branchName: rawBranch,
      baseRef: input.baseRef?.trim() || undefined,
    });
    if (!wt.ok) {
      throw new Error(wt.error);
    }
    targetCwd = wt.worktreePath;
    targetWorktreePath = wt.worktreePath;
    targetBranch = wt.branch;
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
    const cloned = db.cloneMessagesIntoThread(
      source.id,
      forked.id,
      input.upToMessageId?.trim() || null,
    );
    const seed = buildContextSeed(cloned.slice(-40));
    if (seed) {
      db.updateThread(forked.id, { contextSeed: seed });
    }
    const refreshed = db.getThreadSummary(forked.id) ?? forked;
    return {
      thread: refreshed,
      copiedMessages: cloned.length,
      sourceThreadId: source.id,
      upToMessageId: input.upToMessageId?.trim() || null,
    };
  } catch (err) {
    db.deleteThread(forked.id);
    throw err;
  }
}
