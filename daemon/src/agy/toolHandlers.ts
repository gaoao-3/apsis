import type { KeyCodeDatabase } from "../db.ts";
import type { AgyToolBridgeHandlers } from "./toolBridge.ts";

/** 工具桥 handler 依赖的最小接口：真实 daemon 传 AgySessionManager，测试可传桩。 */
export interface AgyToolHandlerDeps {
  readonly db: KeyCodeDatabase;
  readonly environmentId: string;
  readonly hostname: () => string;
  readonly listAccounts: () => readonly { readonly id: string; readonly email: string }[];
  readonly listDisabledAccounts: () => readonly { readonly id: string; readonly email: string }[];
  readonly defaultAccountId: () => string | null;
  readonly cachedQuotas: () => readonly {
    readonly accountId: string;
    readonly checkedAt: string;
    readonly error: string | null;
    readonly groups: unknown;
  }[];
}

/** 页面产物大小上限：与 /api/artifacts 的上限保持一致的保守值。 */
const MAX_ARTIFACT_BYTES = 4 * 1024 * 1024;

/**
 * 反向工具通道的四个 handler。
 *
 * 之前这几个闭包直接写在 index.ts 里，无法单测；抽出来后可以对着真实 KeyCodeDatabase
 * 验证「工具调用真的落到库/真的读到账号」。
 */
export function buildAgyToolHandlers(deps: AgyToolHandlerDeps): AgyToolBridgeHandlers {
  return {
    threadInfo: async (threadId) => {
      const thread = deps.db.getThreadSummary(threadId);
      if (!thread) return { threadId, found: false };
      return {
        threadId,
        title: thread.title,
        engine: thread.engine,
        provider: thread.provider,
        modelId: thread.modelId,
        thinkingLevel: thread.thinkingLevel,
        mode: thread.agyMode,
        permission: thread.agyPermission,
        cwd: thread.cwd,
        worktreePath: thread.worktreePath,
        branch: thread.branch,
      };
    },

    hostInfo: async () => {
      const defaultAccountId = deps.defaultAccountId();
      return {
        hostname: deps.hostname(),
        environmentId: deps.environmentId,
        accounts: deps.listAccounts().map((account) => ({
          id: account.id,
          email: account.email,
          isDefault: account.id === defaultAccountId,
        })),
        disabledAccounts: deps.listDisabledAccounts().map((account) => ({
          id: account.id,
          email: account.email,
        })),
        quotas: deps.cachedQuotas().map((quota) => ({
          accountId: quota.accountId,
          checkedAt: quota.checkedAt,
          error: quota.error,
          groups: quota.groups,
        })),
      };
    },

    createArtifact: async (threadId, input) => {
      const html = input.html ?? "";
      if (html.trim() === "") throw new Error("html 不能为空");
      const sizeBytes = Buffer.byteLength(html, "utf8");
      if (sizeBytes > MAX_ARTIFACT_BYTES) {
        throw new Error(`页面产物过大（${sizeBytes} 字节，上限 ${MAX_ARTIFACT_BYTES}）`);
      }
      const detail = deps.db.createArtifact({
        title: input.title,
        kind: "html",
        content: html,
        note: input.note ?? null,
        threadId,
      });
      return {
        id: detail.id,
        title: detail.title,
        link: `apsis://artifact/${detail.id}`,
        version: detail.currentVersion,
        sizeBytes,
      };
    },

    listArtifacts: async (threadId) =>
      deps.db.listArtifacts({ threadId, limit: 20 }).map((item) => ({
        id: item.id,
        title: item.title,
        kind: item.kind,
        updatedAt: item.updatedAt,
      })),
  };
}
