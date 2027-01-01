import type { LiveStreamState, ThreadMessage } from "../types/api";

/**
 * Deduplicate messages by non-empty `id` while preserving chronological order
 * and keeping the latest version of each message ID.
 */
export function dedupeMessagesById(messages: readonly ThreadMessage[]): ThreadMessage[] {
  if (messages.length <= 1) return [...messages];
  const lastIdxById = new Map<string, number>();
  messages.forEach((m, idx) => {
    if (m.id) lastIdxById.set(m.id, idx);
  });
  return messages.filter((m, idx) => !m.id || lastIdxById.get(m.id) === idx);
}

/**
 * Drop a stale `liveStream` whose `activeMessageId` already exists in `messages`
 * prior to a newer `user` or `system` message boundary (e.g. Swarm wakeup or
 * user sending a new prompt before the prior live stream cleared).
 */
export function sanitizeLiveStreamForMessages(
  messages: readonly ThreadMessage[],
  liveStream: LiveStreamState | null,
): LiveStreamState | null {
  if (!liveStream) return null;
  const activeId = liveStream.activeMessageId?.trim();
  if (!activeId) return liveStream;
  let existingIdx = -1;
  for (let i = messages.length - 1; i >= 0; i--) {
    if (messages[i].id === activeId) {
      existingIdx = i;
      break;
    }
  }
  if (existingIdx < 0) return liveStream;
  const supersededByBoundary = messages
    .slice(existingIdx + 1)
    .some((m) => m.role === "user" || m.role === "system");
  return supersededByBoundary ? null : liveStream;
}

/**
 * Prepare deduplicated rendered messages and non-duplicating `effectiveLiveStream`
 * for Web's ChatStage:
 * - Drops stale liveStream superseded by a newer user/system message;
 * - When liveStream updates a trailing committed assistant message in-place, hides
 *   the committed duplicate from `visibleMessages` so Web never renders two bubbles
 *   for the same message ID.
 */
export function reconcileVisibleMessagesAndLiveStream(
  messages: readonly ThreadMessage[],
  liveStream: LiveStreamState | null,
): {
  readonly visibleMessages: ThreadMessage[];
  readonly effectiveLiveStream: LiveStreamState | null;
} {
  const deduped = dedupeMessagesById(messages);
  const safeLive = sanitizeLiveStreamForMessages(deduped, liveStream);
  const activeId = safeLive?.activeMessageId?.trim() || null;
  if (!safeLive || !activeId) {
    return { visibleMessages: deduped, effectiveLiveStream: safeLive };
  }
  const hasMatchingCommitted = deduped.some((m) => m.id === activeId);
  if (!hasMatchingCommitted) {
    return { visibleMessages: deduped, effectiveLiveStream: safeLive };
  }
  return {
    visibleMessages: deduped.filter((m) => m.id !== activeId),
    effectiveLiveStream: safeLive,
  };
}
