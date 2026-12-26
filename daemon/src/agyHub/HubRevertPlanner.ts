import type { HubTrajectoryReducer, ProjectedMessageDraft } from "./HubTrajectoryReducer.ts";

export interface HubRevertPlan {
  readonly messageId: string;
  /** Hub RevertToCascadeStep stepIndex (keeps steps 0..stepIndex inclusive; -1 clears all). */
  readonly stepIndex: number;
  /** Original user text to prefill back into composer when withdrawing a user message. */
  readonly prefillText: string | null;
  readonly targetRole: "user" | "assistant";
  readonly targetPreview: string;
  readonly draftsToRemove: readonly ProjectedMessageDraft[];
  readonly allProjectedIds: readonly string[];
}

/**
 * Pure planner mapping an Apsis `ThreadMessage.id` to Hub's `RevertToCascadeStep` stepIndex.
 *
 * Verified Hub semantics (live spike):
 *  - `stepIndex: N` keeps global step indices `0..N` inclusive and drops all steps `> N`.
 *  - `stepIndex: -1` clears all steps (supported by Hub, returns 200).
 *
 * Rules:
 *  - Reverting a `user` message withdraws that message AND everything after it:
 *    `stepIndex = userHubStepIndex - 1`, and returns `prefillText` for composer refill.
 *  - Reverting an `assistant` message keeps that turn's user prompt and discards the
 *    assistant's answer onwards:
 *    `stepIndex = turnUserStepIndex` (the turn's `USER_INPUT` global index).
 */
export function planRevertByMessage(
  reducer: HubTrajectoryReducer,
  threadId: string,
  messageId: string,
  opts?: { readonly isForeignMessageId?: (id: string) => boolean },
): HubRevertPlan {
  const proj = reducer.projectTurns(threadId, opts);
  const allDrafts = [...proj.settledMessages];
  const activeId = proj.activeAssistantId;
  if (activeId && proj.liveStream) {
    // Include active streaming draft position if resolvable (callers abort busy turns first).
  }

  const target = allDrafts.find((d) => d.id === messageId);
  if (!target) {
    throw new Error("未找到该消息对应的 Hub 轨迹位置（会话可能尚未完成历史同步，请稍候重试）");
  }

  const allProjectedIds = allDrafts.map((d) => d.id);
  const allSortedSteps = reducer.getSortedSteps();

  if (target.role === "user") {
    const uIdx = target.hubStepIndex ?? 0;
    const stepIndex = uIdx - 1; // 0 -> -1 (clears all)
    const draftsToRemove = allDrafts.filter((d) => (d.hubStepIndex ?? Number.MAX_SAFE_INTEGER) > stepIndex);
    return {
      messageId,
      stepIndex,
      prefillText: target.text,
      targetRole: "user",
      targetPreview: target.text.slice(0, 100),
      draftsToRemove,
      allProjectedIds,
    };
  }

  // Assistant message: keep this turn's user input (and its preceding context), drop assistant answer after it.
  const anchorIdx = target.hubStepIndex ?? 0;
  let turnUserStepIndex: number | null = null;
  for (const { index, step } of allSortedSteps) {
    if (index >= anchorIdx) break;
    if (step.type === "CORTEX_STEP_TYPE_USER_INPUT") turnUserStepIndex = index;
  }
  const stepIndex = turnUserStepIndex ?? Math.max(-1, anchorIdx - 1);
  const draftsToRemove = allDrafts.filter((d) => (d.hubStepIndex ?? Number.MAX_SAFE_INTEGER) > stepIndex);

  return {
    messageId,
    stepIndex,
    prefillText: null,
    targetRole: "assistant",
    targetPreview: target.text.slice(0, 100),
    draftsToRemove,
    allProjectedIds,
  };
}
