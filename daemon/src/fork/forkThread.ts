import crypto from "node:crypto";
import path from "node:path";
import type { KeyCodeDatabase } from "../db.ts";
import { FORK_SEED_HEADER, buildContextSeed } from "../engines.ts";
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
  /** 优先调用 Antigravity Hub 原生 ForkConversation(targetForkWorkspace=2) 创建隔离 Worktree。 */
  readonly hubNewWorktree?: boolean;
  readonly worktreesBaseDir?: string;
  readonly branchName?: string | null;
  readonly baseRef?: string | null;
  readonly startFromOrigin?: boolean;
  readonly submodulePolicy?: WorktreeSubmodulePolicy;
  readonly branchNamingStrategy?: WorktreeBranchNamingStrategy;
  readonly branchPrefix?: string | null;
  readonly runSetupScript?: boolean;
  /**
   * 可选：原生分叉回调（ACP `session/fork` 或 Hub `ForkConversation`）。返回新的 agySessionId 时，
   * 新线程会直接续接这个会话，不再生成预算化 contextSeed；返回 null 时完整回落到「克隆历史 + contextSeed」。
   */
  readonly nativeFork?:
    | ((
        sourceThreadId: string,
        targetCwd: string,
        forkAcpMessageId?: string | null,
        upToMessageId?: string | null,
        opts?: { readonly useHubNewWorktree?: boolean },
      ) => Promise<string | null>)
    | null;
  /** 允许无 acpMessageId 的截断分叉继续调用 nativeFork（用于 Hub 渠道通过 stepIndex 原生分叉）。 */
  readonly allowStepForkWithoutAcpId?: boolean;
  /** 可选：原生分叉后直接由驱动从上游水合消息（避免随机 UUID 克隆与 Hub 实时投影重复）。 */
  readonly hydrateNativeFork?:
    | ((forkedThreadId: string, nativeSessionId: string) => Promise<number>)
    | null;
}

export interface ForkThreadResult {
  readonly thread: ThreadSummary;
  readonly copiedMessages: number;
  readonly sourceThreadId: string;
  readonly upToMessageId: string | null;
  /** 是否走了 agy 原生分叉（ACP `session/fork` 或 Hub `ForkConversation`）。 */
  readonly nativeForked: boolean;
  /** 是否实际创建并绑定了隔离 Git Worktree（严格校验路径已与原会话分离）。 */
  readonly worktreeCreated: boolean;
  /** 是否由 Hub 原生创建了隔离 Worktree。 */
  readonly hubWorktreeCreated: boolean;
  /** 当请求 Hub 原生 Worktree 分叉但未能完成时，是否已回退为 Apsis Git Worktree。 */
  readonly worktreeFallback: boolean;
  readonly worktreeMeta?: WorktreeOperationMeta;
}

function resolveNextForkTitle(db: KeyCodeDatabase, sourceTitle: string, requestedTitle?: string | null): string {
  const explicit = requestedTitle?.trim();
  if (explicit) return explicit;
  const baseTitle = sourceTitle.replace(/\s*\(分叉(?:\s*\d+)?\)\s*$/, "").trim() || "新会话";
  const existingTitles = new Set(db.listThreadSummaries(true).map((t) => t.title.trim()));
  const firstCandidate = `${baseTitle} (分叉)`;
  if (!existingTitles.has(firstCandidate)) return firstCandidate;
  for (let n = 2; n <= 999; n += 1) {
    const candidate = `${baseTitle} (分叉 ${n})`;
    if (!existingTitles.has(candidate)) return candidate;
  }
  return `${baseTitle} (分叉 ${Date.now().toString().slice(-4)})`;
}

function pathsDiffer(a: string | null | undefined, b: string | null | undefined): boolean {
  if (!a || !b) return false;
  return path.resolve(a) !== path.resolve(b);
}

/**
 * 从现有会话的指定消息节点（或末尾）分叉出一个独立新会话：
 * - 完整复制可见对话消息（不重复写入 usage_ledger）；
 * - agy 且源会话有活动进程/轨迹时，优先用原生分叉保留续接；
 *   否则生成分叉专用 contextSeed，确保下一轮在任意引擎无缝续接上下文；
 * - 若请求隔离 Worktree，必须保证最终确实落在独立目录：Hub 原生 Worktree 失败时
 *   显式回退为 GitService.createWorktree，绝不静默绑回原会话 cwd。
 */
export async function forkThread(
  db: KeyCodeDatabase,
  input: ForkThreadInput,
): Promise<ForkThreadResult> {
  const source = db.getThreadSummary(input.sourceThreadId);
  if (!source) {
    throw new Error("原会话不存在");
  }

  const sourceRoot = source.worktreePath || source.cwd;
  const cleanUpToId = input.upToMessageId?.trim() || null;
  let targetCwd = source.cwd;
  let targetWorktreePath: string | null = source.worktreePath;
  let targetBranch: string | null = source.branch;
  let worktreeMeta: WorktreeOperationMeta | undefined;
  let worktreeCreated = false;
  let hubWorktreeCreated = false;
  let worktreeFallback = false;

  const newThreadId = crypto.randomUUID();
  const provisionGitWorktree = async (): Promise<void> => {
    if (!input.worktreesBaseDir) {
      throw new Error("未配置 worktrees 目录，无法创建隔离工作树");
    }
    const rawBranch =
      input.branchName?.trim() ||
      (input.branchNamingStrategy
        ? undefined
        : `fork-${new Date().toISOString().replace(/[-:T.Z]/g, "").slice(0, 12)}-${newThreadId.slice(0, 6)}`);
    const wt = await createWorktree({
      repoCwd: sourceRoot,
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
    worktreeCreated = true;
  };

  const deferWorktreeToHub =
    input.createWorktree === true &&
    input.hubNewWorktree === true &&
    source.engine === "agy" &&
    Boolean(input.nativeFork);
  if (input.createWorktree && !deferWorktreeToHub) {
    await provisionGitWorktree();
  }

  const nextTitle = resolveNextForkTitle(db, source.title, input.title);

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
    parentThreadId: source.id,
    forkedFromMessageId: cleanUpToId,
  });

  try {
    // 原生分叉：
    // - 全量分叉直接调用原生分叉（ACP `session/fork` 或 Hub `ForkConversation`）；
    // - 截断到指定消息节点时，把 `acpMessageId` 与 `upToMessageId` 一并交给驱动判定
    //   （ACP 需存在 `acpMessageId`，Hub 通过 `upToMessageId` 解析 `forkAtStepIndex`）。
    let nativeSessionId: string | null = null;
    if (source.engine === "agy" && input.nativeFork) {
      const forkOpts = deferWorktreeToHub ? { useHubNewWorktree: true } : undefined;
      if (!cleanUpToId) {
        try {
          nativeSessionId = await input.nativeFork(source.id, targetCwd, null, null, forkOpts);
        } catch {
          nativeSessionId = null;
        }
      } else {
        const targetMsg = db.getMessageById(source.id, cleanUpToId);
        const acpMsgId = targetMsg?.acpMessageId?.trim() || null;
        if (acpMsgId || input.allowStepForkWithoutAcpId) {
          try {
            nativeSessionId = await input.nativeFork(source.id, targetCwd, acpMsgId, cleanUpToId, forkOpts);
          } catch {
            nativeSessionId = null;
          }
        }
      }
    }
    if (nativeSessionId) {
      db.updateThread(forked.id, { agySessionId: nativeSessionId });
    }

    let copiedMessages = 0;
    let hydratedFromNative = false;
    if (nativeSessionId && input.hydrateNativeFork) {
      try {
        const count = await input.hydrateNativeFork(forked.id, nativeSessionId);
        if (count > 0) {
          copiedMessages = count;
          hydratedFromNative = true;
        }
      } catch {
        hydratedFromNative = false;
      }
    }

    // 严格核验：用户明确勾选了「创建独立 Git Worktree」+「Hub 原生 Worktree 分叉」时，
    // 绝不允许在 Hub 未真正产出隔离工作树的情况下静默落回原会话 cwd。
    if (deferWorktreeToHub) {
      const postHydrate = db.getThreadSummary(forked.id) ?? forked;
      const postRoot = postHydrate.worktreePath || postHydrate.cwd;
      if (nativeSessionId && pathsDiffer(postRoot, sourceRoot)) {
        worktreeCreated = true;
        hubWorktreeCreated = true;
      } else {
        if (!input.worktreesBaseDir) {
          throw new Error("Hub 原生 Worktree 分叉未返回隔离目录，且未配置本地 worktrees 回退目录");
        }
        await provisionGitWorktree();
        worktreeFallback = true;
        // 新的 Git Worktree 目录已不同于原会话，旧 Hub 原生会话仍绑定在源目录，必须解绑回落到克隆历史 + contextSeed，
        // 否则后续发消息仍会修改原工作树代码。
        nativeSessionId = null;
        hydratedFromNative = false;
        db.sqlite.prepare("DELETE FROM messages WHERE thread_id = ?").run(forked.id);
        db.updateThread(forked.id, {
          cwd: targetCwd,
          worktreePath: targetWorktreePath,
          branch: targetBranch,
          agySessionId: null,
        });
      }
    }

    if (!hydratedFromNative) {
      const cloned = db.cloneMessagesIntoThread(
        source.id,
        forked.id,
        cleanUpToId,
      );
      copiedMessages = cloned.length;
      if (!nativeSessionId) {
        const seed = buildContextSeed(cloned.slice(-40), { header: FORK_SEED_HEADER });
        if (seed) {
          db.updateThread(forked.id, { contextSeed: seed });
        }
      }
    }
    const refreshed = db.getThreadSummary(forked.id) ?? forked;
    return {
      thread: refreshed,
      copiedMessages,
      sourceThreadId: source.id,
      upToMessageId: cleanUpToId,
      nativeForked: nativeSessionId !== null,
      worktreeCreated,
      hubWorktreeCreated,
      worktreeFallback,
      ...(worktreeMeta ? { worktreeMeta } : {}),
    };
  } catch (err) {
    db.deleteThread(forked.id);
    throw err;
  }
}
