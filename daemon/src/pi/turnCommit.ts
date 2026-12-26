import { extractInlineArtifactsFromMessage } from "../artifacts.ts";
import type { ThreadMessage } from "../types.ts";
import type { PiEventRuntime } from "./runtime.ts";
import { cleanPreview, type ManagedSession } from "./sessionState.ts";

/**
 * 把一个用户回合的全部 assistant 输出提交为**一条**消息：
 * 多轮工具调用与多阶段思考在手机上始终表现为单个气泡。
 */
export function commitActiveAssistantTurn(
  rt: PiEventRuntime,
  managed: ManagedSession,
  errorMessage?: string,
): void {
  const turn = managed.activeTurn;
  if (!turn) return;
  managed.activeTurn = null;

  const threadId = managed.threadId;
  const rawFinalText = turn.text.trim();
  const extracted = extractInlineArtifactsFromMessage({
    text: rawFinalText,
    db: rt.db,
    bus: rt.bus,
    threadId,
    workspaceCwd: managed.cwd,
  });
  const finalText = extracted.text;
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
          cacheWriteTokens: turn.lastUsage.cacheWrite,
          outputTokens: turn.lastUsage.output,
          speedTps: turn.lastUsage.speedTps ?? null,
          ttftMs: turn.lastUsage.ttftMs ?? null,
          costUsd: turn.lastUsage.costUsd,
        }
      : null,
    createdAt: new Date().toISOString(),
  };

  if (committed.text || committed.thinking || committed.toolCalls.length > 0) {
    rt.db.appendMessage(committed);
    const preview = cleanPreview(committed.text);
    if (preview) {
      rt.db.updateThread(threadId, { latestAssistantPreview: preview });
    }
    rt.bus.broadcastThread(threadId, {
      type: "message.committed",
      payload: { threadId, message: committed },
    });
  }

  rt.bus.broadcastThread(threadId, {
    type: "stream.delta",
    payload: { threadId, liveStream: null },
  });
}
