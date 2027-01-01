import type {
  AttachmentRef,
  ContextStats,
  LiveStreamState,
  ToolCallRecord,
} from "../types.ts";
import type { TodoItem } from "../types.ts";

import { hasApsisContextBlock, stripApsisContextBlock } from "../artifacts.ts";
import { findNativeSubagentId } from "../agy/subagentTranscript.ts";
import { mapUpdateStepsToolCard, projectHubTodosFromSteps } from "./HubTodoProjector.ts";
/**
 * Pure state container + mappers for Antigravity Hub `StreamAgentStateUpdates`.
 *
 * Hub sends partial `update` patches. Step patches carry `indices` mapping each
 * entry in `steps` to its global trajectory step index. We maintain a sparse
 * index->step map and project user/assistant turns into Apsis messages.
 */

export type HubStep = Record<string, unknown>;

export interface HubTurnBoundary {
  readonly index: number;
  readonly startStepIndex: number;
  readonly startTime?: string;
}

export interface HubArtifactSnapshot {
  readonly artifactName: string;
  readonly artifactAbsoluteUri: string;
  readonly lastEdited?: string;
}

export interface ProjectedMessageDraft {
  readonly id: string;
  readonly role: "user" | "assistant";
  readonly text: string;
  readonly thinking: string | null;
  readonly toolCalls: readonly ToolCallRecord[];
  readonly rawMedia: readonly { name: string; mimeType: string; uri: string }[];
  readonly usage: {
    readonly inputTokens: number;
    readonly cachedTokens: number;
    readonly outputTokens: number;
    readonly thinkingTokens?: number;
    readonly responseTokens?: number;
    readonly ttftMs?: number | null;
    readonly costUsd: number;
  } | null;
  readonly createdAt: string;
  readonly acpMessageId: string | null;
  /** 对应的 Hub 全局步骤起始索引（user 为该 USER_INPUT 的 index，assistant 为段落首步 index）。 */
  readonly hubStepIndex?: number;
  readonly hubStepEndIndex?: number;
}

export interface HubTurnProjection {
  /** Historical / settled messages (already upserted to DB by caller). */
  readonly settledMessages: readonly ProjectedMessageDraft[];
  /** Active streaming turn state, null when hub is idle. */
  readonly liveStream: LiveStreamState | null;
  /** Deterministic message id reserved for the active streaming turn. */
  readonly activeAssistantId: string | null;
  /** Last assistant text preview for sidebar summaries. */
  readonly latestAssistantPreview: string | null;
  /** Earliest user message text for smart title fallback. */
  readonly firstUserText: string | null;
}

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.length > 0 ? v : null;
}

function asNum(v: unknown): number | null {
  return typeof v === "number" && Number.isFinite(v) ? v : null;
}

const MAX_PLAUSIBLE_TTFT_MS = 600_000;

function parseProtoDurationMs(v: unknown): number | null {
  if (typeof v === "string") {
    const s = v.trim();
    const secMatch = /^(\d+(?:\.\d+)?)s$/i.exec(s);
    if (secMatch) {
      const ms = Math.round(Number(secMatch[1]) * 1000);
      return Number.isFinite(ms) && ms > 0 ? ms : null;
    }
    const msMatch = /^(\d+(?:\.\d+)?)ms$/i.exec(s);
    if (msMatch) {
      const ms = Math.round(Number(msMatch[1]));
      return Number.isFinite(ms) && ms > 0 ? ms : null;
    }
    return null;
  }
  const obj = asObj(v);
  if (!obj) return null;
  const sec = Number(obj.seconds ?? 0);
  const nanos = Number(obj.nanos ?? 0);
  if (!Number.isFinite(sec) || !Number.isFinite(nanos)) return null;
  const ms = Math.round(sec * 1000 + nanos / 1e6);
  return ms > 0 ? ms : null;
}

function hasPlannerSubstantiveOutput(step: HubStep): boolean {
  const pr = asObj(step.plannerResponse);
  if (!pr) return false;
  if (asStr(pr.response)?.trim()) return true;
  if (asStr(pr.thinking)?.trim()) return true;
  if (asStr(pr.thought)?.trim()) return true;
  if (Array.isArray(pr.toolCalls) && pr.toolCalls.length > 0) return true;
  return false;
}

function isStepTerminalStatus(status: string | null): boolean {
  return (
    status === "CORTEX_STEP_STATUS_DONE" ||
    status === "CORTEX_STEP_STATUS_CLEARED" ||
    status === "CORTEX_STEP_STATUS_ERROR" ||
    status === "CORTEX_STEP_STATUS_CANCELED"
  );
}

export class HubTrajectoryReducer {
  private readonly steps = new Map<number, HubStep>();
  private readonly generatorMetadata = new Map<number, Record<string, unknown>>();
  private readonly plannerStartAtMs = new Map<number, number>();
  private readonly observedTtftMsByStep = new Map<number, number>();
  private hydrated = false;
  private totalLength = 0;
  private turns: HubTurnBoundary[] = [];
  getTurns(): readonly HubTurnBoundary[] {
    return this.turns;
  }

  status = "CASCADE_RUN_STATUS_UNSPECIFIED";
  executableStatus: string | null = null;
  executorLoopStatus: string | null = null;
  trajectoryId: string | null = null;
  lastError: string | null = null;
  contextWindowUsage: Record<string, unknown> | null = null;
  activeHook: Record<string, unknown> | null = null;
  artifactSnapshots: HubArtifactSnapshot[] = [];
  fullyIdle = true;
  removedFromIndex: number | null = null;
  trajectoryChanged = false;

  /** Apply one `update` object from `StreamAgentStateUpdatesResponse`. */
  applyUpdate(update: Record<string, unknown>, nowMs = Date.now()): { changedStepCount: number } {
    const st = asStr(update.status);
    if (st) this.status = st;
    const ex = asStr(update.executableStatus);
    if (ex) this.executableStatus = ex;
    const loop = asStr(update.executorLoopStatus);
    if (loop) this.executorLoopStatus = loop;
    const tid = asStr(update.trajectoryId);
    if (tid && this.trajectoryId && this.trajectoryId !== tid) {
      // Hub PRUNE / Revert / Fork switches trajectoryId and replays the retained prefix.
      // Drop stale sparse entries immediately so old steps never leak into new projection.
      this.steps.clear();
      this.generatorMetadata.clear();
      this.plannerStartAtMs.clear();
      this.observedTtftMsByStep.clear();
      this.hydrated = false;
      this.totalLength = 0;
      this.trajectoryChanged = true;
      this.removedFromIndex = 0;
      this.lastError = null;
    }
    if (tid) this.trajectoryId = tid;

    if (typeof update.fullyIdle === "boolean") {
      this.fullyIdle = update.fullyIdle;
    } else if (st === "CASCADE_RUN_STATUS_IDLE") {
      this.fullyIdle = true;
    } else if (st === "CASCADE_RUN_STATUS_RUNNING" || st === "CASCADE_RUN_STATUS_BUSY") {
      this.fullyIdle = false;
    }

    if ("activeHook" in update) {
      this.activeHook = asObj(update.activeHook);
    }

    const cw = asObj(update.contextWindowUsage);
    if (cw) this.contextWindowUsage = cw;

    const tu = asObj(update.turnsUpdate);
    if (tu && Array.isArray(tu.turns)) {
      this.turns = (tu.turns as unknown[])
        .map((raw): HubTurnBoundary | null => {
          const o = asObj(raw);
          if (!o) return null;
          const startStepIndex = asNum(o.startStepIndex) ?? 0;
          return {
            index: asNum(o.index) ?? 0,
            startStepIndex,
            ...(asStr(o.startTime) ? { startTime: asStr(o.startTime)! } : {}),
          };
        })
        .filter((t): t is HubTurnBoundary => t !== null);
    }

    const asu = asObj(update.artifactSnapshotsUpdate);
    if (asu && Array.isArray(asu.artifactSnapshots)) {
      this.artifactSnapshots = (asu.artifactSnapshots as unknown[])
        .map((raw): HubArtifactSnapshot | null => {
          const o = asObj(raw);
          if (!o) return null;
          const name = asStr(o.artifactName) ?? "artifact";
          const uri = asStr(o.artifactAbsoluteUri) ?? "";
          if (!uri) return null;
          return {
            artifactName: name,
            artifactAbsoluteUri: uri,
            ...(asStr(o.lastEdited) ? { lastEdited: asStr(o.lastEdited)! } : {}),
          };
        })
        .filter((a): a is HubArtifactSnapshot => a !== null);
    }

    const m = asObj(update.mainTrajectoryUpdate);
    const gmu = m ? asObj(m.generatorMetadataUpdate) : null;
    if (gmu) {
      const gmsRaw = Array.isArray(gmu.generatorMetadata)
        ? (gmu.generatorMetadata as unknown[])
        : Array.isArray(gmu.entries)
          ? (gmu.entries as unknown[])
          : [];
      const gmIdxRaw = Array.isArray(gmu.indices) ? (gmu.indices as unknown[]) : null;
      const gmBounds = asObj(gmu.pageBounds);
      let gmFallbackIdx = asNum(gmBounds?.startIndex) ?? 0;
      if (gmFallbackIdx < 0) gmFallbackIdx = 0;
      for (let i = 0; i < gmsRaw.length; i++) {
        const gmObj = asObj(gmsRaw[i]);
        if (!gmObj) continue;
        const fromIdx = gmIdxRaw ? asNum(gmIdxRaw[i]) : null;
        const idx = fromIdx ?? gmFallbackIdx + i;
        this.generatorMetadata.set(idx, gmObj);
      }
    }

    const su = m ? asObj(m.stepsUpdate) : null;
    let changed = 0;
    this.removedFromIndex = null;
    if (su) {
      const tl = asNum(su.totalLength);
      if (tl !== null) {
        if (tl < this.totalLength && tl >= 0) {
          for (const k of [...this.steps.keys()]) {
            if (k >= tl) {
              this.steps.delete(k);
              this.plannerStartAtMs.delete(k);
              this.observedTtftMsByStep.delete(k);
              this.removedFromIndex =
                this.removedFromIndex === null ? k : Math.min(this.removedFromIndex, k);
            }
          }
        }
        this.totalLength = tl;
      }
      const stepsRaw = Array.isArray(su.steps) ? (su.steps as unknown[]) : [];
      const idxRaw = Array.isArray(su.indices) ? (su.indices as unknown[]) : null;
      const bounds = asObj(su.pageBounds);
      let fallbackIdx = asNum(bounds?.startIndex) ?? 0;
      if (fallbackIdx < 0) fallbackIdx = Math.max(0, this.totalLength + fallbackIdx);

      for (let i = 0; i < stepsRaw.length; i++) {
        const stepObj = asObj(stepsRaw[i]);
        if (!stepObj) continue;
        const fromIdx = idxRaw ? asNum(idxRaw[i]) : null;
        const idx = fromIdx ?? fallbackIdx + i;
        this.steps.set(idx, stepObj);
        changed++;

        if (asStr(stepObj.type) === "CORTEX_STEP_TYPE_PLANNER_RESPONSE") {
          const terminal = isStepTerminalStatus(asStr(stepObj.status));
          const hasOut = hasPlannerSubstantiveOutput(stepObj);
          const createdIso = asStr(asObj(stepObj.metadata)?.createdAt);
          const createdMs = createdIso ? Date.parse(createdIso) : Number.NaN;
          if (!hasOut && !terminal) {
            if (!this.plannerStartAtMs.has(idx)) {
              const anchor =
                Number.isFinite(createdMs) && nowMs - createdMs >= 0 && nowMs - createdMs < MAX_PLAUSIBLE_TTFT_MS
                  ? createdMs
                  : nowMs;
              this.plannerStartAtMs.set(idx, anchor);
            }
          } else if (hasOut && !this.observedTtftMsByStep.has(idx)) {
            const startedAt = this.plannerStartAtMs.get(idx);
            if (startedAt !== undefined) {
              const ttft = Math.round(nowMs - startedAt);
              if (ttft > 0 && ttft < MAX_PLAUSIBLE_TTFT_MS) {
                this.observedTtftMsByStep.set(idx, ttft);
              }
            } else if (this.hydrated && !terminal && Number.isFinite(createdMs)) {
              const ttft = Math.round(nowMs - createdMs);
              if (ttft > 0 && ttft < MAX_PLAUSIBLE_TTFT_MS) {
                this.observedTtftMsByStep.set(idx, ttft);
              }
            }
          }
        }
      }
      if (tl === null && this.totalLength < this.steps.size) {
        this.totalLength = Math.max(...this.steps.keys()) + 1;
      }
    }

    if (changed > 0 || su !== null) {
      this.hydrated = true;
    }

    // If hub reports non-running status and explicit idle without fullyIdle field,
    // ensure settled projection becomes final.
    return { changedStepCount: changed };
  }

  /** Load a full trajectory snapshot (`GetCascadeTrajectory` response). */
  loadTrajectory(trajectoryObj: Record<string, unknown>): void {
    const steps = Array.isArray(trajectoryObj.steps)
      ? (trajectoryObj.steps as unknown[])
      : [];
    this.steps.clear();
    this.generatorMetadata.clear();
    this.plannerStartAtMs.clear();
    this.observedTtftMsByStep.clear();
    for (let i = 0; i < steps.length; i++) {
      const so = asObj(steps[i]);
      if (so) this.steps.set(i, so);
    }
    const gms = Array.isArray(trajectoryObj.generatorMetadata)
      ? (trajectoryObj.generatorMetadata as unknown[])
      : [];
    for (let i = 0; i < gms.length; i++) {
      const gm = asObj(gms[i]);
      if (gm) this.generatorMetadata.set(i, gm);
    }
    this.totalLength = steps.length;
    const st = asStr(trajectoryObj.status);
    if (st) this.status = st;
    const tid = asStr(trajectoryObj.trajectoryId);
    if (tid) this.trajectoryId = tid;
    this.fullyIdle = this.status === "CASCADE_RUN_STATUS_IDLE";
    this.lastError = null;
    this.trajectoryChanged = false;
    this.hydrated = true;
  }

  get totalSteps(): number {
    return this.totalLength || (this.steps.size ? Math.max(...this.steps.keys()) + 1 : 0);
  }

  getSortedSteps(): Array<{ index: number; step: HubStep }> {
    return [...this.steps.entries()]
      .sort((a, b) => a[0] - b[0])
      .map(([index, step]) => ({ index, step }));
  }

  /** Steps currently waiting for user input (`requestedInteraction` or WAITING status). */
  getPendingInteractions(): Array<{
    index: number;
    step: HubStep;
    interaction: Record<string, unknown>;
  }> {
    const out: Array<{
      index: number;
      step: HubStep;
      interaction: Record<string, unknown>;
    }> = [];
    for (const { index, step } of this.getSortedSteps()) {
      const statusStr = asStr(step.status);
      if (isStepTerminalStatus(statusStr)) continue;
      const req = asObj(step.requestedInteraction);
      const isWaiting = statusStr === "CORTEX_STEP_STATUS_WAITING";
      if (req || (isWaiting && asStr(step.type) === "CORTEX_STEP_TYPE_ASK_QUESTION")) {
        const aq = asObj(step.askQuestion) ?? {};
        out.push({ index, step, interaction: req ?? { askQuestion: aq } });
      }
    }
    return out;
  }

  getLastUserInputText(): string | null {
    let last: string | null = null;
    for (const { step } of this.getSortedSteps()) {
      if (step.type !== "CORTEX_STEP_TYPE_USER_INPUT") continue;
      const t = extractUserInputText(step);
      if (t) last = t;
    }
    return last;
  }

  hasApsisContextInjected(): boolean {
    for (const { step } of this.getSortedSteps()) {
      if (step.type !== "CORTEX_STEP_TYPE_USER_INPUT") continue;
      const raw = extractRawUserInputText(step);
      if (hasApsisContextBlock(raw) && raw.includes("apsis-artifact")) return true;
    }
    return false;
  }

  /**
   * Returns true if Hub steps already contain a `USER_INPUT` step matching `clientMessageId`
   * or appearing at `index >= baselineTotalSteps`.
   */
  hasUserStepSince(baselineTotalSteps: number, clientMessageId?: string | null): boolean {
    const wanted = clientMessageId?.trim() || null;
    for (const [index, step] of this.steps.entries()) {
      if (asStr(step.type) !== "CORTEX_STEP_TYPE_USER_INPUT") continue;
      if (wanted && extractUserClientMessageId(step) === wanted) return true;
      if (index >= baselineTotalSteps) return true;
    }
    return false;
  }

  /** Project current Todo list using Hub Web's exact update_steps projection rules. */
  extractTodos(): TodoItem[] | null {
    return projectHubTodosFromSteps(this.getSortedSteps());
  }

  projectTurns(
    threadId: string,
    opts?: {
      readonly isForeignMessageId?: (id: string) => boolean;
      readonly cascadeId?: string;
      /**
       * Assistant message IDs already persisted to SQLite (e.g. settled during a prior IDLE pause).
       * Never re-promote a persisted ID back into `liveStream.activeMessageId`, otherwise clients
       * (notably Android LazyColumn keyed by `turn:<id>`) observe the same ID simultaneously in
       * committed `messages` and `liveStream` and crash with duplicate key on the next user send.
       */
      readonly persistedMessageIds?: ReadonlySet<string>;
      /**
       * Last settled `hubStepEndIndex` per persisted `hub-a:<start>` message. When new steps arrive
       * after that boundary (e.g. Swarm wakeup after `swarm_wait` IDLE), flush the settled segment
       * before accumulating the new step so live streaming gets a fresh non-colliding `hub-a:<index>`.
       */
      readonly settledAssistantStepEnd?: ReadonlyMap<string, number>;
      /**
       * True while a locally-committed user message awaits Hub's `USER_INPUT` step.
       * Prevents re-promoting a pre-user assistant segment into `liveStream`.
       */
      readonly hasPendingLocalUserMessage?: boolean;
    },
  ): HubTurnProjection {
    const sorted = this.getSortedSteps();
    const knownSubagentIds = new Set<string>();
    for (const { step } of sorted) {
      if (asStr(step.type) !== "CORTEX_STEP_TYPE_INVOKE_SUBAGENT") continue;
      for (const desc of extractSubagentChildDescriptors(step)) {
        if (desc.conversationId) knownSubagentIds.add(desc.conversationId.toLowerCase());
      }
    }
    const currentCascadeId = opts?.cascadeId?.trim().toLowerCase() || null;

    // Build ordered segments: user steps + following assistant segments.
    type Segment =
      | { kind: "user"; draft: ProjectedMessageDraft; stepIndex: number }
      | { kind: "assistant"; draft: ProjectedMessageDraft; stepIndex: number };

    const segments: Segment[] = [];
    let accText: string[] = [];
    let accThinking: string[] = [];
    let accTools: ToolCallRecord[] = [];
    let accStart: number | null = null;
    let accEndIndex = 0;
    let accCreatedAt: string | null = null;
    let accAcpId: string | null = null;
    let hasSubstantiveAssistant = false;
    let accInTok = 0;
    let accCachedTok = 0;
    let accOutTok = 0;
    let accThinkTok = 0;
    let accRespTok = 0;
    let accHasUsage = false;
    const resetAccUsage = (): void => {
      accInTok = 0; accCachedTok = 0; accOutTok = 0;
      accThinkTok = 0; accRespTok = 0; accHasUsage = false;
    };

    const flushAssistant = (): void => {
      if (accStart === null || !hasSubstantiveAssistant) {
        accText = [];
        accThinking = [];
        accTools = [];
        accStart = null;
        accCreatedAt = null;
        accAcpId = null;
        hasSubstantiveAssistant = false;
        resetAccUsage();
        return;
      }
      segments.push({
        kind: "assistant",
        stepIndex: accStart,
        draft: {
          id: `${threadId}:hub-a:${accStart}`,
          role: "assistant",
          text: accText.join("\n\n"),
          thinking: accThinking.length > 0 ? accThinking.join("\n\n---\n\n") : null,
          toolCalls: accTools,
          rawMedia: [],
          usage: accHasUsage
            ? {
                inputTokens: accInTok,
                cachedTokens: accCachedTok,
                outputTokens: accOutTok,
                thinkingTokens: accThinkTok,
                responseTokens: accRespTok,
                costUsd: 0,
              }
            : null,
          createdAt: accCreatedAt ?? new Date().toISOString(),
          acpMessageId: accAcpId,
          hubStepIndex: accStart,
          hubStepEndIndex: accEndIndex,
        },
      });
      accText = [];
      accThinking = [];
      accTools = [];
      accStart = null;
      accCreatedAt = null;
      accAcpId = null;
      hasSubstantiveAssistant = false;
      resetAccUsage();
    };

    const flushIfAlreadySettled = (nextIndex: number): void => {
      if (accStart === null) return;
      const curId = `${threadId}:hub-a:${accStart}`;
      const settledEnd = opts?.settledAssistantStepEnd?.get(curId);
      if (settledEnd !== undefined && nextIndex > settledEnd) {
        flushAssistant();
      }
    };

    const sortedLastStepIndex =
      sorted.length > 0 ? (sorted[sorted.length - 1]?.index ?? -1) : -1;
    let latestTurnError: string | null = null;

    for (const { index, step } of sorted) {
      const type = asStr(step.type) ?? "";
      if (type === "CORTEX_STEP_TYPE_USER_INPUT") {
        flushAssistant();
        // 新一轮用户消息开启后，前序历史回合的错误不再代表当前会话状态
        latestTurnError = null;
        const text = extractUserInputText(step);
        const rawCmid = extractUserClientMessageId(step);
        const cmid = rawCmid && !opts?.isForeignMessageId?.(rawCmid) ? rawCmid : null;
        const rawMedia = extractUserMedia(step);
        segments.push({
          kind: "user",
          stepIndex: index,
          draft: {
            id: cmid ?? `${threadId}:hub-u:${index}`,
            role: "user",
            text,
            thinking: null,
            toolCalls: [],
            rawMedia,
            createdAt: stepCreatedAt(step),
            acpMessageId: null,
            usage: null,
            hubStepIndex: index,
            hubStepEndIndex: index,
          },
        });
        continue;
      }

      // Skip pure internal noise that would clutter chat history.
      const agentReply = extractAgentReply(step);
      if (agentReply) {
        flushIfAlreadySettled(index);
        if (accStart === null) {
          accStart = index;
          accCreatedAt = stepCreatedAt(step);
        }
        accEndIndex = index;
        const senderLower = agentReply.sender.trim().toLowerCase();
        const isKnownSubagent =
          Boolean(senderLower) && senderLower !== "unknown" && knownSubagentIds.has(senderLower);
        let direction: "from_subagent" | "system_event" | "from_peer";
        let argsSummary: string;
        if (isKnownSubagent) {
          direction = "from_subagent";
          argsSummary = agentReply.title ?? "子代理回信";
        } else if (
          (currentCascadeId && senderLower === currentCascadeId) ||
          !senderLower ||
          senderLower === "unknown"
        ) {
          direction = "system_event";
          argsSummary = summarizeSystemEventTitle(agentReply.text);
        } else if (knownSubagentIds.size > 0 || currentCascadeId) {
          direction = "from_peer";
          argsSummary = agentReply.title ?? `来自会话 ${agentReply.sender.slice(0, 8)} 的消息`;
        } else {
          direction = "from_subagent";
          argsSummary = agentReply.title ?? "子代理回信";
        }
        accTools.push({
          toolCallId: `hub-agent-reply-${index}`,
          toolName: "send_message",
          argsSummary,
          argsJson: JSON.stringify({
            sender: agentReply.sender,
            direction,
            ...(agentReply.title ? { title: agentReply.title } : {}),
          }),
          status: "completed",
          resultText: agentReply.text,
          durationMs: null,
        });
        hasSubstantiveAssistant = true;
        continue;
      }

      // Skip pure internal noise that would clutter chat history.
      if (isSkippableSystemStep(step)) continue;

      if (type === "CORTEX_STEP_TYPE_PLANNER_RESPONSE") {
        flushIfAlreadySettled(index);
        // 多步代理循环中，一旦当前段已包含可见正文（如阶段进度播报、等待后台任务提示或瞬态错误），
        // 后续新的有效 PLANNER_RESPONSE 开启独立步骤段，使客户端执行树将前序播报折叠为 commentaryText，
        // 仅把最后一轮回复作为最终正文，避免十余段过渡播报全部粘连在最终回复顶部。
        if (accText.length > 0 && hasPlannerSubstantiveOutput(step)) {
          flushAssistant();
        }
        if (accStart === null) {
          accStart = index;
          accCreatedAt = stepCreatedAt(step);
        }
        accEndIndex = index;
        const pr = asObj(step.plannerResponse);
        if (pr) {
          const resp = asStr(pr.response);
          const think = asStr(pr.thinking) ?? asStr(pr.thought);
          if (resp && resp.trim()) {
            accText.push(resp);
            hasSubstantiveAssistant = true;
            // 同回合瞬态重试报错后若模型已恢复并产出正文，清除粘滞异常
            latestTurnError = null;
          }
          if (think && think.trim()) {
            accThinking.push(think);
            hasSubstantiveAssistant = true;
          }
          const mid = asStr(pr.messageId);
          if (mid) accAcpId = mid;
          const mu = asObj(step.metadata) ? asObj(asObj(step.metadata)?.modelUsage) : null;
          if (mu) {
            const n = (v: unknown): number => {
              const num = typeof v === "string" ? Number(v) : typeof v === "number" ? v : 0;
              return Number.isFinite(num) ? num : 0;
            };
            accInTok += n(mu.inputTokens);
            accCachedTok += n(mu.cacheReadTokens);
            accOutTok += n(mu.outputTokens);
            accThinkTok += n(mu.thinkingOutputTokens);
            accRespTok += n(mu.responseOutputTokens);
            accHasUsage = true;
          }
        }
        continue;
      }

      if (type === "CORTEX_STEP_TYPE_ERROR_MESSAGE") {
        flushIfAlreadySettled(index);
        if (accStart === null) {
          accStart = index;
          accCreatedAt = stepCreatedAt(step);
        }
        accEndIndex = index;
        const em = asObj(step.errorMessage);
        const errObj = em ? asObj(em.error) : null;
        const msg =
          asStr(errObj?.shortError) ??
          asStr(errObj?.userErrorMessage) ??
          asStr(em?.message) ??
          "Agent execution failed";
        latestTurnError = msg;
        accText.push(`⚠️ ${msg}`);
        hasSubstantiveAssistant = true;
        continue;
      }

      const tool = mapStepToToolCall(index, step);
      if (tool) {
        flushIfAlreadySettled(index);
        if (accStart === null) {
          accStart = index;
          accCreatedAt = stepCreatedAt(step);
        }
        accEndIndex = index;
        accTools.push(tool);
        hasSubstantiveAssistant = true;
      }
    }
    flushAssistant();
    this.lastError = latestTurnError;

    // Ensure deterministic strictly-increasing createdAt ordering (SQLite sorts by created_at only).
    let prevTime = 0;
    for (const seg of segments) {
      const parsed = Date.parse(seg.draft.createdAt);
      let ms = Number.isFinite(parsed) ? parsed : Date.now();
      if (ms <= prevTime) ms = prevTime + 1;
      prevTime = ms;
      (seg.draft as { createdAt: string }).createdAt = new Date(ms).toISOString();
    }

    // Decide which segment is currently streaming live (never duplicate into settledMessages).
    // Hub's `status` is the executor-loop truth. When waiting on user interaction
    // (`requestedInteraction`), hub reports `status: RUNNING` while `fullyIdle` is true —
    // so never use `fullyIdle` to mark such a turn finished!
    const isTurnRunning =
      this.status === "CASCADE_RUN_STATUS_RUNNING" ||
      this.status === "CASCADE_RUN_STATUS_BUSY"
        ? true
        : this.status === "CASCADE_RUN_STATUS_IDLE"
          ? false
          : !this.fullyIdle;

    let liveSegment: Extract<Segment, { kind: "assistant" }> | null = null;
    const lastSeg = segments.length > 0 ? segments[segments.length - 1] : undefined;

    const makePendingLiveSegment = (rawBaseIdx: number): Extract<Segment, { kind: "assistant" }> => {
      let baseIdx = Math.max(0, rawBaseIdx);
      while (opts?.persistedMessageIds?.has(`${threadId}:hub-a:${baseIdx}`)) {
        baseIdx += 1;
      }
      return {
        kind: "assistant",
        stepIndex: baseIdx,
        draft: {
          id: `${threadId}:hub-a:${baseIdx}`,
          role: "assistant",
          text: "",
          thinking: null,
          toolCalls: [],
          rawMedia: [],
          createdAt: new Date(prevTime + 1).toISOString(),
          acpMessageId: null,
          usage: null,
        },
      };
    };

    if (isTurnRunning) {
      const canPromoteLastAssistant =
        lastSeg?.kind === "assistant" &&
        !opts?.hasPendingLocalUserMessage &&
        !opts?.persistedMessageIds?.has(lastSeg.draft.id);

      if (canPromoteLastAssistant) {
        liveSegment = lastSeg;
      } else if (lastSeg?.kind === "assistant") {
        // The tail assistant segment is already persisted (e.g. settled during a prior IDLE pause)
        // or precedes a locally-committed user message not yet reflected in Hub steps.
        // Never reuse its ID in `liveStream`; synthesize a fresh non-colliding pending stream.
        const nextIdx = Math.max(
          (lastSeg.draft.hubStepEndIndex ?? lastSeg.stepIndex) + 1,
          sortedLastStepIndex + 1,
        );
        liveSegment = makePendingLiveSegment(nextIdx);
      } else if (lastSeg?.kind === "user" || segments.length === 0) {
        const nextIdx = lastSeg
          ? Math.max(lastSeg.stepIndex + 1, sortedLastStepIndex + 1)
          : Math.max(0, sortedLastStepIndex + 1);
        liveSegment = makePendingLiveSegment(nextIdx);
      }
    }

    const settledMessages: ProjectedMessageDraft[] = [];
    for (const seg of segments) {
      if (liveSegment && seg.draft.id === liveSegment.draft.id && seg.kind === "assistant") {
        continue;
      }
      settledMessages.push(seg.draft);
    }

    const liveStream: LiveStreamState | null = liveSegment
      ? {
          activeMessageId: liveSegment.draft.id,
          text: liveSegment.draft.text,
          thinking: liveSegment.draft.thinking ?? "",
          toolCalls: liveSegment.draft.toolCalls,
        }
      : null;

    // Latest assistant preview across segments.
    let preview: string | null = null;
    let firstUser: string | null = null;
    for (const seg of segments) {
      if (seg.kind === "user" && !firstUser && seg.draft.text) firstUser = seg.draft.text;
      if (seg.kind === "assistant" && seg.draft.text.trim()) {
        preview = seg.draft.text.trim().replace(/\s+/g, " ").slice(0, 120);
      }
    }

    return {
      settledMessages,
      liveStream,
      activeAssistantId: liveSegment?.draft.id ?? null,
      latestAssistantPreview: preview,
      firstUserText: firstUser,
    };
  }

  latestGeneratorModel(): string | null {
    const ordered = [...this.steps.entries()].sort((a, b) => a[0] - b[0]);
    for (let i = ordered.length - 1; i >= 0; i--) {
      const step = ordered[i]?.[1];
      if (!step) continue;
      const meta = asObj(step.metadata);
      const gm = asStr(meta?.generatorModel);
      if (gm) return gm;
      const mu = asObj(meta?.modelUsage);
      const mm = asStr(mu?.model);
      if (mm) return mm;
    }
    return null;
  }

  contextStats(prev: ContextStats): ContextStats | null {
    const cw = this.contextWindowUsage;

    // Aggregate per-step modelUsage telemetry across the whole trajectory & latest turn.
    const num = (v: unknown): number => {
      const parsed = typeof v === "string" ? Number(v) : typeof v === "number" ? v : 0;
      return Number.isFinite(parsed) && parsed > 0 ? parsed : 0;
    };

    const ordered = [...this.steps.entries()].sort((a, b) => a[0] - b[0]);
    let lastUserStepIndex = -1;
    for (let i = ordered.length - 1; i >= 0; i--) {
      const entry = ordered[i];
      if (entry && asStr(entry[1]?.type) === "CORTEX_STEP_TYPE_USER_INPUT") {
        lastUserStepIndex = entry[0];
        break;
      }
    }

    let hasUsage = false;
    let totalIn = 0;
    let totalCached = 0;
    let totalCacheWrite = 0;
    let totalOut = 0;
    let totalThink = 0;
    let turnIn = 0;
    let turnCached = 0;
    let turnCacheWrite = 0;
    let turnOut = 0;
    let turnThink = 0;
    let turnResp = 0;
    let turnGenDurationMs = 0;
    let turnTimedOutTok = 0;
    let turnLastTtftMs: number | null = null;
    let lastRequestAt: string | null = prev.lastRequestAt ?? null;

    for (const [stepIndex, step] of ordered) {
      if (!step || asStr(step.type) !== "CORTEX_STEP_TYPE_PLANNER_RESPONSE") continue;
      const meta = asObj(step.metadata);
      if (stepIndex > lastUserStepIndex) {
        const stepTtft = this.extractStepTtftMs(stepIndex, meta);
        if (stepTtft !== null) turnLastTtftMs = stepTtft;
      }
      const mu = asObj(meta?.modelUsage);
      if (!mu) continue;

      const inTok = num(mu.inputTokens);
      const cachedTok = num(mu.cacheReadTokens);
      const writeTok = num(mu.cacheWriteTokens);
      const outTok = num(mu.outputTokens);
      const thinkTok = num(mu.thinkingOutputTokens);
      const respTok = num(mu.responseOutputTokens);
      if (inTok + cachedTok + writeTok + outTok + thinkTok + respTok <= 0) continue;

      hasUsage = true;
      totalIn += inTok;
      totalCached += cachedTok;
      totalCacheWrite += writeTok;
      totalOut += outTok;
      totalThink += thinkTok;

      const completedIso = asStr(meta?.completedAt) ?? asStr(meta?.createdAt);
      if (completedIso) lastRequestAt = completedIso;

      if (stepIndex > lastUserStepIndex) {
        turnIn += inTok;
        turnCached += cachedTok;
        turnCacheWrite += writeTok;
        turnOut += outTok;
        turnThink += thinkTok;
        turnResp += respTok;

        const cMs = asStr(meta?.createdAt) ? Date.parse(asStr(meta?.createdAt)!) : Number.NaN;
        const eMs = asStr(meta?.completedAt) ? Date.parse(asStr(meta?.completedAt)!) : Number.NaN;
        if (Number.isFinite(cMs) && Number.isFinite(eMs) && eMs > cMs && outTok > 0) {
          turnGenDurationMs += eMs - cMs;
          turnTimedOutTok += outTok;
        }
      }
    }

    if (!cw && !hasUsage && turnLastTtftMs === null) return null;

    const used = (cw ? asNum(cw.estimatedTokensUsed) : null) ?? prev.contextTokens;
    const win = (cw ? asNum(cw.maxContextTokens) : null) ?? prev.contextWindow;
    const pct = win > 0 ? Math.min(100, Math.max(0, Math.round((used / win) * 1000) / 10)) : 0;
    const groups = cw && Array.isArray(cw.tokenGroups) ? cw.tokenGroups : [];
    const breakdown = groups
      .map((g, i) => {
        const go = asObj(g);
        if (!go) return null;
        const tokens = asNum(go.numTokens) ?? 0;
        return {
          id: asStr(go.type) ?? `group-${i}`,
          label: asStr(go.name) ?? `类别 ${i + 1}`,
          tokens,
        };
      })
      .filter((g): g is { id: string; label: string; tokens: number } => g !== null);

    const turnDenom = turnIn + turnCached + turnCacheWrite;
    const turnCacheHitRate =
      hasUsage && turnDenom > 0
        ? Math.round((turnCached / turnDenom) * 1000) / 10
        : prev.turnCacheHitRate;

    const cumDenom = totalIn + totalCached + totalCacheWrite;
    const cumulativeCacheHitRate =
      hasUsage && cumDenom > 0
        ? Math.round((totalCached / cumDenom) * 1000) / 10
        : prev.cumulativeCacheHitRate;

    const computedTps =
      turnTimedOutTok > 0 && turnGenDurationMs >= 150
        ? Math.min(2000, Math.max(0.5, Math.round((turnTimedOutTok / (turnGenDurationMs / 1000)) * 10) / 10))
        : (prev.lastTurnSpeedTps ?? null);

    return {
      ...prev,
      contextTokens: used,
      contextWindow: win,
      contextPercent: pct,
      contextWindowSource: cw ? "runtime" : (prev.contextWindowSource ?? "runtime"),
      ...(hasUsage
        ? {
            turnInputTokens: turnIn,
            turnCachedTokens: turnCached,
            turnCacheWriteTokens: turnCacheWrite,
            turnThinkingTokens: turnThink,
            turnResponseTokens: turnResp > 0 ? turnResp : Math.max(0, turnOut - turnThink),
            turnCacheHitRate,
            totalInputTokens: totalIn,
            totalCachedTokens: totalCached,
            totalCacheWriteTokens: totalCacheWrite,
            totalThinkingTokens: totalThink,
            totalOutputTokens: totalOut,
            cumulativeCacheHitRate,
            lastRequestAt,
            lastTurnSpeedTps: computedTps,
          }
        : {}),
      ...(turnLastTtftMs !== null || prev.lastTurnTtftMs !== undefined
        ? { lastTurnTtftMs: turnLastTtftMs ?? prev.lastTurnTtftMs ?? null }
        : {}),
      ...(breakdown.length > 0
        ? { breakdownSource: "measured" as const, breakdown }
        : {}),
    };
  }

  private extractStepTtftMs(stepIndex: number, meta: Record<string, unknown> | null): number | null {
    if (meta) {
      const explicitMs = asNum(meta.ttftMs) ?? asNum(meta.timeToFirstTokenMs);
      if (explicitMs !== null && explicitMs > 0) return Math.round(explicitMs);

      const directDur = parseProtoDurationMs(meta.timeToFirstToken);
      if (directDur !== null) return directDur;

      const inlineGm = asObj(meta.generatorMetadata);
      const inlineChat = inlineGm ? asObj(inlineGm.chatModel) : null;
      const inlineDur = parseProtoDurationMs(inlineChat?.timeToFirstToken);
      if (inlineDur !== null) return inlineDur;

      const gmIdxRaw = meta.generatorMetadataIndex ?? meta.genMetadataIndex;
      const gmIdx =
        typeof gmIdxRaw === "number"
          ? gmIdxRaw
          : typeof gmIdxRaw === "string" && /^\d+$/.test(gmIdxRaw)
            ? Number(gmIdxRaw)
            : null;
      if (gmIdx !== null) {
        const gm = this.generatorMetadata.get(gmIdx);
        const chatModel = gm ? asObj(gm.chatModel) : null;
        const gmDur = parseProtoDurationMs(chatModel?.timeToFirstToken);
        if (gmDur !== null) return gmDur;
      }
    }
    return this.observedTtftMsByStep.get(stepIndex) ?? null;
  }
}

export function stepCreatedAt(step: HubStep): string {
  const meta = asObj(step.metadata);
  return asStr(meta?.createdAt) ?? new Date().toISOString();
}

function extractRawUserInputText(step: HubStep): string {
  const ui = asObj(step.userInput);
  if (!ui) return "";
  const ur = asStr(ui.userResponse);
  if (ur) return ur;
  const items = Array.isArray(ui.items) ? ui.items : [];
  const parts: string[] = [];
  for (const item of items) {
    const o = asObj(item);
    const t = asStr(o?.text) ?? asStr(o?.content);
    if (t) parts.push(t);
  }
  return parts.join("\n");
}

const LEGACY_CONTEXT_SEED_RE =
  /^以下是此前对话摘要（由 Antigravity Hub 会话整理）：[\s\S]*?\n---\n+用户最新指令：\n?/;
const VOICE_INSTRUCTIONS_RE = /\s*<voice_instructions>[\s\S]*?<\/voice_instructions>\s*/gi;
const TALKER_AGENT_CONTEXT_RE = /<talker_agent_context>([\s\S]*?)<\/talker_agent_context>/gi;
const TALKER_LINE_RE = /^\[[^\]]+\]\s*(user|talker):\s*([\s\S]*)$/i;

function stripLegacyHubContextSeed(text: string): string {
  if (!text.startsWith("以下是此前对话摘要（由 Antigravity Hub 会话整理）：")) {
    return text;
  }
  const match = LEGACY_CONTEXT_SEED_RE.exec(text);
  if (!match) return text;
  const remainder = text.slice(match[0].length).trim();
  return remainder || "[历史对话摘要]";
}

function unquoteVoiceUtterance(raw: string): string {
  const trimmed = raw.trim();
  if (
    (trimmed.startsWith('"') && trimmed.endsWith('"') && trimmed.length >= 2) ||
    (trimmed.startsWith("“") && trimmed.endsWith("”") && trimmed.length >= 2)
  ) {
    return trimmed.slice(1, -1).trim();
  }
  return trimmed;
}

function extractVoiceUserInput(text: string): string {
  if (!text.includes("<voice_instructions>") && !text.includes("<talker_agent_context>")) {
    return text;
  }
  let cleaned = text.replace(VOICE_INSTRUCTIONS_RE, "\n").trim();
  let lastUserLine: string | null = null;
  let hadTalkerContext = false;

  cleaned = cleaned
    .replace(TALKER_AGENT_CONTEXT_RE, (_full, inner: string) => {
      hadTalkerContext = true;
      let currentRole: "user" | "talker" | null = null;
      let currentParts: string[] = [];
      const flush = () => {
        if (currentRole === "user" && currentParts.length > 0) {
          const utterance = unquoteVoiceUtterance(currentParts.join(" "));
          if (utterance) lastUserLine = utterance;
        }
        currentRole = null;
        currentParts = [];
      };
      for (const rawLine of inner.split(/\r?\n/)) {
        const line = rawLine.trim();
        if (!line) continue;
        const m = TALKER_LINE_RE.exec(line);
        if (m) {
          flush();
          currentRole = m[1]!.toLowerCase() === "user" ? "user" : "talker";
          if (m[2]?.trim()) currentParts.push(m[2].trim());
        } else if (currentRole) {
          currentParts.push(line);
        }
      }
      flush();
      return "";
    })
    .trim();

  if (cleaned) return cleaned;
  if (lastUserLine) return `🎙 ${lastUserLine}`;
  if (hadTalkerContext) return "[语音指令]";
  return cleaned;
}

function summarizeSystemEventTitle(text: string): string {
  const firstLine = text
    .split(/\r?\n/)
    .map((line) => line.replace(/^#+\s*/, "").replace(/[*_`]/g, "").trim())
    .find(Boolean);
  if (!firstLine) return "后台任务通知";
  return firstLine.length > 28 ? `后台通知：${firstLine.slice(0, 27)}…` : `后台通知：${firstLine}`;
}

export function normalizeHubUserInputText(raw: string): string {
  if (!raw) return "";
  let text = stripApsisContextBlock(raw);
  text = stripLegacyHubContextSeed(text);
  text = extractVoiceUserInput(text);
  return text;
}

export function extractUserInputText(step: HubStep): string {
  return normalizeHubUserInputText(extractRawUserInputText(step));
}

export function extractUserMedia(
  step: HubStep,
): Array<{ name: string; mimeType: string; uri: string }> {
  const ui = asObj(step.userInput);
  const out: Array<{ name: string; mimeType: string; uri: string }> = [];
  const seen = new Set<string>();

  const pushMedia = (m: Record<string, unknown>, fallbackName: string): void => {
    const uri =
      asStr(m.uri) ??
      asStr(m.absolutePathUri) ??
      asStr(m.fileUri) ??
      asStr(m.path) ??
      asStr(m.artifactAbsoluteUri);
    const mime = asStr(m.mimeType) ?? "application/octet-stream";
    if (!uri || seen.has(uri)) return;
    // Only include local files we can read or reference; inline data handled separately by session manager.
    seen.add(uri);
    const cleanPath = uri.startsWith("file://") ? uri.slice(7) : uri;
    out.push({ name: cleanPath.split("/").pop() || fallbackName, mimeType: mime, uri: cleanPath });
  };

  const media = Array.isArray(ui?.media) ? ui!.media : [];
  for (let i = 0; i < media.length; i++) {
    const mo = asObj(media[i]);
    if (mo) pushMedia(mo, `attachment-${i + 1}`);
  }
  const items = Array.isArray(ui?.items) ? ui!.items : [];
  for (let i = 0; i < items.length; i++) {
    const io = asObj(items[i]);
    if (!io) continue;
    const m = asObj(io.media);
    if (m) pushMedia(m, `item-${i + 1}`);
  }
  return out;
}

function isSkippableSystemStep(step: HubStep): boolean {
  const type = asStr(step.type) ?? "";
  if (
    type === "CORTEX_STEP_TYPE_SYSTEM_MESSAGE" ||
    type === "CORTEX_STEP_TYPE_TASK_BOUNDARY" ||
    type === "CORTEX_STEP_TYPE_CHECKPOINT" ||
    type === "CORTEX_STEP_TYPE_CONFIG"
  ) {
    return true;
  }
  return false;
}

export function mapStepStatusToToolStatus(
  status: string | undefined,
): ToolCallRecord["status"] {
  switch (status) {
    case "CORTEX_STEP_STATUS_DONE":
    case "CORTEX_STEP_STATUS_CLEARED":
      return "completed";
    case "CORTEX_STEP_STATUS_ERROR":
    case "CORTEX_STEP_STATUS_CANCELED":
    case "CORTEX_STEP_STATUS_INTERRUPTED":
      return "error";
    default:
      return "running";
  }
}

function durationFromMeta(step: HubStep): number | null {
  const meta = asObj(step.metadata);
  const s = asStr(meta?.startedAt);
  const e = asStr(meta?.completedAt);
  if (!s || !e) return null;
  const ms = Date.parse(e) - Date.parse(s);
  return Number.isFinite(ms) && ms >= 0 ? ms : null;
}

function exitCodeOf(cmd: Record<string, unknown>): number | null {
  const ec = cmd.exitCode;
  if (typeof ec === "number") return ec;
  if (typeof ec === "string" && ec.trim() !== "" && Number.isFinite(Number(ec))) {
    return Number(ec);
  }
  return null;
}

/**
 * Map a Cortex tool step into Apsis's native `ToolCallRecord`.
 * Uses standard tool names (`run_command`, `read_file`, `edit_file`, `search_web`...)
 * so Apsis's existing tool icons, terminal cards and diff renderers work directly.
 */
export function mapStepToToolCall(stepIndex: number, step: HubStep): ToolCallRecord | null {
  const type = asStr(step.type) ?? "";
  if (type.startsWith("CORTEX_STEP_TYPE_") === false) return null;
  if (type === "CORTEX_STEP_TYPE_PLANNER_RESPONSE" || type === "CORTEX_STEP_TYPE_USER_INPUT") {
    return null;
  }

  const statusStr = asStr(step.status) ?? undefined;
  const metaObj = asObj(step.metadata);
  const tcObj = metaObj ? asObj(metaObj.toolCall) : null;
  const nativeToolId = tcObj ? asStr(tcObj.id) : null;
  const toolCallId = nativeToolId ?? `hub-step-${stepIndex}`;
  let status = mapStepStatusToToolStatus(statusStr);
  const durationMs = durationFromMeta(step);

  {
    const toolMeta = asObj(step.metadata);
    const tcMetaObj = toolMeta ? asObj(toolMeta.toolCall) : null;
    const toolName = (asStr(tcMetaObj?.name) ?? "").trim().toLowerCase();
    if (toolName === "update_steps" || toolName === "manage_steps") {
      return mapUpdateStepsToolCard(toolCallId, statusStr, durationMs, step);
    }
    // `update_focus` 仅用于更新折叠态实时状态文案，不作为工具卡片污染执行树。
    if (toolName === "update_focus") {
      return null;
    }
    if (
      toolName === "swarm" ||
      toolName === "post_message" ||
      toolName === "read_board" ||
      toolName === "swarm_wait"
    ) {
      return mapSwarmToolStep(toolName, toolCallId, status, durationMs, step, tcMetaObj);
    }
  }
  if (type === "CORTEX_STEP_TYPE_ASK_QUESTION") {
    const aq = asObj(step.askQuestion) ?? {};
    const qs = Array.isArray(aq.questions) ? aq.questions : [];
    const firstQ = asObj(qs[0]);
    const qText = (firstQ ? asStr(firstQ.question) : null) ?? "等待回答";
    const lines: string[] = [];
    for (const q of qs) {
      const qo = asObj(q);
      if (!qo) continue;
      const sel = Array.isArray(qo.selectedOptionIds) ? qo.selectedOptionIds : [];
      const opts = Array.isArray(qo.options) ? qo.options : [];
      const chosen = sel.map((id) => {
        const found = opts.map((o) => asObj(o)).find((o) => o && String(o.id) === String(id));
        return (found && asStr(found.text)) || String(id);
      });
      const writeIn = asStr(qo.writeInResponse);
      if (writeIn) chosen.push(writeIn);
      const answerLabel =
        chosen.length > 0
          ? chosen.join(", ")
          : qo.skipped === true
            ? "（已跳过）"
            : aq.cancelled === true
              ? "（已取消）"
              : statusStr === "CORTEX_STEP_STATUS_WAITING"
                ? "（等待你的回答…）"
                : "";
      lines.push(`${asStr(qo.question) ?? ""}: ${answerLabel}`);
    }
    const isWaiting = statusStr === "CORTEX_STEP_STATUS_WAITING";
    return {
      toolCallId,
      toolName: "ask_question",
      argsSummary: qText.slice(0, 200),
      argsJson: JSON.stringify({ questions: qs }),
      status: isWaiting ? "running" : status === "error" ? "error" : "completed",
      resultText: isWaiting ? "等待你的回答…" : lines.join("\n") || null,
      durationMs,
    };
  }

  if (type === "CORTEX_STEP_TYPE_RUN_COMMAND") {
    const rc = asObj(step.runCommand) ?? {};
    const cmd = asStr(rc.commandLine) ?? asStr(rc.proposedCommandLine) ?? "";
    const cwd = asStr(rc.cwd) ?? "";
    const exitCode = exitCodeOf(rc);
    if (exitCode !== null && exitCode !== 0 && status === "completed") status = "error";
    const co = rc.combinedOutput;
    const coObj = asObj(co);
    const outText =
      asStr(coObj?.full) ??
      asStr(co) ??
      asStr(rc.output) ??
      (exitCode !== null ? `Exit code: ${exitCode}` : null);
    return {
      toolCallId,
      toolName: "run_command",
      argsSummary: cmd.slice(0, 200),
      argsJson: JSON.stringify({ commandLine: cmd, cwd }),
      status,
      resultText: outText,
      durationMs,
      ...(rc.bypassSandbox === true || rc.bypassSandboxAndEgress === true
        ? { bypassedSandbox: true }
        : {}),
    };
  }

  if (type === "CORTEX_STEP_TYPE_CODE_ACTION" || asObj(step.codeAction)) {
    const ca = asObj(step.codeAction) ?? {};
    const actionSpec = asObj(ca.actionSpec) ?? {};
    const actionResult = asObj(ca.actionResult) ?? {};
    const diffStats = asObj(ca.diffStats) ?? {};
    const createFile = asObj(actionSpec.createFile);
    const deleteFile = asObj(actionSpec.deleteFile);
    const sedSpec = asObj(actionSpec.sed);
    const cmdSpec = asObj(actionSpec.command);
    const editResult = asObj(actionResult.edit);

    let action: "edit" | "create" | "delete" = "edit";
    let uri = "";
    if (createFile) {
      action = createFile.overwrite === true ? "edit" : "create";
      uri = asStr(asObj(createFile.path)?.absoluteUri) ?? asStr(editResult?.absoluteUri) ?? "";
    } else if (deleteFile) {
      action = "delete";
      uri = asStr(asObj(deleteFile.path)?.absoluteUri) ?? asStr(editResult?.absoluteUri) ?? "";
    } else if (sedSpec) {
      action = "edit";
      uri = asStr(asObj(sedSpec.path)?.absoluteUri) ?? asStr(editResult?.absoluteUri) ?? "";
    } else if (cmdSpec) {
      action = "edit";
      uri =
        asStr(asObj(cmdSpec.file)?.absoluteUri) ??
        asStr(asObj(cmdSpec.lineRange)?.absoluteUri) ??
        asStr(asObj(cmdSpec.contentTarget)?.absoluteUri) ??
        asStr(editResult?.absoluteUri) ??
        "";
    } else {
      action = editResult?.createFile === true ? "create" : "edit";
      uri = asStr(editResult?.absoluteUri) ?? "";
    }

    const rawPath = uri.startsWith("file://") ? uri.slice(7) : uri;
    let pathStr = rawPath;
    try {
      pathStr = decodeURIComponent(rawPath);
    } catch {
      pathStr = rawPath;
    }

    const additions = asNum(diffStats.additions) ?? 0;
    const deletions = asNum(diffStats.deletions) ?? 0;
    const sourceInfo = asObj(metaObj?.sourceTrajectoryStepInfo);
    const resolvedStepIndex = asNum(sourceInfo?.stepIndex) ?? stepIndex;
    const toolName = action === "create" ? "write_file" : action === "delete" ? "delete_file" : "edit_file";
    const verbZh = action === "create" ? "新建文件" : action === "delete" ? "删除文件" : "编辑文件";
    const errObj = asObj(step.error);
    const errText =
      status === "error" ? (asStr(errObj?.userErrorMessage) ?? asStr(errObj?.shortError) ?? null) : null;

    return {
      toolCallId,
      toolName,
      argsSummary: (pathStr || "codeAction").slice(0, 200),
      argsJson: JSON.stringify({
        path: pathStr,
        ...(uri ? { uri } : {}),
        stepIndex: resolvedStepIndex,
        action,
        additions,
        deletions,
      }),
      status,
      resultText:
        errText ?? (pathStr ? `${verbZh}: ${pathStr} (+${additions}/-${deletions} lines)` : null),
      durationMs,
    };
  }

  if (type === "CORTEX_STEP_TYPE_VIEW_FILE") {
    const vf = asObj(step.viewFile) ?? {};
    const uri = asStr(vf.absolutePathUri) ?? asStr(vf.path) ?? "";
    const pathStr = uri.startsWith("file://") ? uri.slice(7) : uri;
    const startLine = asNum(vf.startLine) ?? 1;
    const endLine = asNum(vf.endLine);
    return {
      toolCallId,
      toolName: "read_file",
      argsSummary: pathStr.split("/").pop() || pathStr,
      argsJson: JSON.stringify({ path: pathStr, startLine, ...(endLine !== null ? { endLine } : {}) }),
      status,
      resultText: asStr(vf.content) ?? `${endLine !== null ? `${startLine}-${endLine} 行` : "已读取"}`,
      durationMs,
    };
  }

  if (type === "CORTEX_STEP_TYPE_SEARCH_WEB") {
    const sw = asObj(step.searchWeb) ?? {};
    const q = asStr(sw.query) ?? "";
    const summary = asStr(sw.summary) ?? "";
    const docs = Array.isArray(sw.webDocuments) ? sw.webDocuments : [];
    const docLines = docs.slice(0, 5).map((d) => {
      const dobj = asObj(d);
      const title = asStr(dobj?.title) ?? asStr(dobj?.documentId) ?? "";
      return title ? `- ${title}` : "";
    }).filter(Boolean);
    return {
      toolCallId,
      toolName: "search_web",
      argsSummary: q.slice(0, 200),
      argsJson: JSON.stringify({ query: q, ...(asStr(sw.domain) ? { domain: sw.domain } : {}) }),
      status,
      resultText: [summary, ...docLines].filter(Boolean).join("\n\n") || null,
      durationMs,
    };
  }

  if (type === "CORTEX_STEP_TYPE_INVOKE_SUBAGENT" || asObj(step.invokeSubagent)) {
    const inv = asObj(step.invokeSubagent) ?? {};
    const subs = Array.isArray(inv.subagents) ? inv.subagents : [];
    const results = Array.isArray(inv.results) ? inv.results : [];
    const subIds = results
      .map((r) => asStr(asObj(r)?.conversationId))
      .filter((s): s is string => Boolean(s));
    const specs = subs.map((s) => asObj(s) ?? {});
    const roles = specs.map((s) => asStr(s.role) ?? asStr(s.typeName)).filter((s): s is string => Boolean(s));
    const firstPrompt =
      (specs[0] ? asStr(specs[0].initialPrompt) : null) ??
      parsePromptFromArgs(tcObj ? asStr(tcObj.argumentsJson) : null) ??
      (roles[0] ?? "委派子任务");
    const taskLabel =
      roles.length === 0
        ? firstPrompt.slice(0, 40)
        : roles.length === 1
          ? roles[0]
          : `${roles[0]} 等 ${roles.length} 个`;
    const toolStatus = mapStepStatusToToolStatus(statusStr);
    const effectiveStatus: ToolCallRecord["status"] =
      toolStatus === "error" ? "error" : subIds.length === 0 && toolStatus !== "running" ? "running" : toolStatus;
    return {
      toolCallId,
      toolName: "invoke_subagent",
      argsSummary: firstPrompt.replace(/\s+/g, " ").trim().slice(0, 200),
      argsJson: JSON.stringify(
        specs.length > 0
          ? specs.map((s) => ({
              role: asStr(s.role) ?? asStr(s.typeName) ?? null,
              prompt: asStr(s.initialPrompt) ?? null,
            }))
          : { prompt: firstPrompt },
      ),
      status: effectiveStatus,
      resultText:
        subIds.length > 0
          ? `已派发 ${subIds.length} 个子代理任务（可在下方子代理树查看实时进度或点「查看完整对话」）`
          : null,
      durationMs,
      taskKind: "subagent",
      taskId: subIds[0] ?? null,
      subagentIds: subIds,
      taskAction: "invoke",
      taskLabel,
    };
  }

  // Generic tool-like step handling for all other Cortex tool step types:
  // find the primary camelCase payload key that isn't reserved metadata.
  const reserved = new Set(["type", "status", "metadata"]);
  const payloadKey = Object.keys(step).find((k) => !reserved.has(k) && asObj(step[k]) !== null);
  if (!payloadKey && type === "CORTEX_STEP_TYPE_SYSTEM_MESSAGE") return null;

  const body = payloadKey ? (asObj(step[payloadKey]) ?? {}) : {};
  const metaToolName = tcObj ? asStr(tcObj.name) : null;
  const mappedName = friendlyToolName(type, body, metaToolName);
  if (!mappedName) return null;

  const mappedLower = mappedName.trim().toLowerCase();
  if (
    mappedLower === "swarm" ||
    mappedLower === "post_message" ||
    mappedLower === "read_board" ||
    mappedLower === "swarm_wait"
  ) {
    return mapSwarmToolStep(mappedLower, toolCallId, status, durationMs, step, tcObj);
  }

  const genericArgs = asObj(body.args);
  const summary =
    asStr(body.commandLine) ??
    asStr(body.query) ??
    asStr(body.absolutePathUri) ??
    asStr(body.path) ??
    asStr(body.filePath) ??
    asStr(body.targetFile) ??
    asStr(body.title) ??
    asStr(body.description) ??
    asStr(genericArgs?.commandLine) ??
    asStr(genericArgs?.path) ??
    asStr(genericArgs?.query) ??
    asStr(genericArgs?.description) ??
    asStr(genericArgs?.title) ??
    asStr(genericArgs?.focus) ??
    (metaToolName ?? payloadKey ?? type.replace("CORTEX_STEP_TYPE_", "").toLowerCase());

  const resultCandidate =
    body.combinedOutput && typeof body.combinedOutput === "object"
      ? asStr(asObj(body.combinedOutput)?.full)
      : null;
  const resultText =
    asStr(body.output) ??
    asStr(body.result) ??
    asStr(body.content) ??
    asStr(body.summary) ??
    asStr(body.diff) ??
    resultCandidate ??
    (status === "completed" ? JSON.stringify(body).slice(0, 1200) : null);

  const isSubagent =
    type.includes("SUBAGENT") ||
    type.includes("INVOKE_AGENT") ||
    type.includes("RUN_AGENT") ||
    payloadKey === "subagent" ||
    payloadKey === "invokeSubagent";
  const isBackground = type.includes("BACKGROUND") || body.isBackground === true;

  return {
    toolCallId,
    toolName: mappedName,
    argsSummary: summary.replace(/^file:\/\//, "").slice(0, 200),
    argsJson: JSON.stringify(sanitizeArgs(body)),
    status,
    resultText,
    durationMs,
    ...(isSubagent ? { taskKind: "subagent" as const, taskId: toolCallId } : {}),
    ...(isBackground ? { taskKind: "background" as const, taskId: toolCallId } : {}),
  };
}

function parsePromptFromArgs(raw: string | null): string | null {
  if (!raw) return null;
  try {
    const o = JSON.parse(raw) as Record<string, unknown>;
    return asStr(o.Prompt) ?? asStr(o.prompt) ?? asStr(o.task) ?? null;
  } catch {
    return null;
  }
}

function parseToolArgumentsObj(
  tcObj: Record<string, unknown> | null,
  step: HubStep,
): Record<string, unknown> {
  const rawArgs = tcObj ? asStr(tcObj.argumentsJson) : null;
  if (rawArgs) {
    try {
      const parsed = JSON.parse(rawArgs) as unknown;
      const obj = asObj(parsed);
      if (obj) return obj;
    } catch {
      // fall through
    }
  }
  const generic = asObj(step.generic);
  const genericArgs = generic ? asObj(generic.args) ?? asObj(generic.input) : null;
  if (genericArgs) return genericArgs;
  const mcp = asObj(step.mcpTool) ?? asObj(step.callMcpTool);
  const mcpArgs = mcp ? asObj(mcp.args) ?? asObj(mcp.arguments) : null;
  if (mcpArgs) return mcpArgs;
  return {};
}

function extractSwarmStepResultText(step: HubStep, status: ToolCallRecord["status"]): string | null {
  const generic = asObj(step.generic);
  const result = generic ? asObj(generic.result) : null;
  const parts: string[] = [];

  if (result) {
    const payload = asObj(result.payload);
    if (payload) {
      const direct =
        asStr(payload.output) ??
        asStr(payload.message) ??
        asStr(payload.content) ??
        asStr(payload.text) ??
        asStr(payload.summary);
      if (direct) parts.push(direct);
      const boardUri =
        asStr(payload.openBoardUri) ??
        asStr(payload.open_board_uri) ??
        asStr(payload.uri) ??
        asStr(payload.url);
      if (boardUri && !parts.some((p) => p.includes(boardUri))) {
        parts.push(boardUri);
      }
    }
    const sri = asObj(result.stepRenderInfo);
    if (sri && Array.isArray(sri.contentBlocks)) {
      const md = sri.contentBlocks
        .map((b) => {
          const bo = asObj(b);
          return asStr(bo?.markdown) ?? asStr(bo?.text) ?? "";
        })
        .filter(Boolean)
        .join("\n")
        .trim();
      if (md && !parts.some((p) => p.includes(md))) {
        parts.push(md);
      }
    }
    if (parts.length === 0 && payload) {
      parts.push(JSON.stringify(payload).slice(0, 2000));
    }
  }

  if (parts.length === 0 && generic) {
    const direct =
      asStr(generic.output) ??
      asStr(generic.result) ??
      asStr(generic.content) ??
      asStr(generic.text);
    if (direct) parts.push(direct);
  }

  if (parts.length === 0) {
    const reserved = new Set(["type", "status", "metadata"]);
    for (const [k, v] of Object.entries(step)) {
      if (reserved.has(k)) continue;
      const obj = asObj(v);
      if (!obj) continue;
      const direct = asStr(obj.output) ?? asStr(obj.result) ?? asStr(obj.content) ?? asStr(obj.text);
      if (direct) {
        parts.push(direct);
        break;
      }
    }
  }

  if (parts.length === 0 && status === "completed" && generic) {
    const serialized = JSON.stringify(generic).slice(0, 1200);
    if (serialized && serialized !== "{}") parts.push(serialized);
  }

  return parts.length > 0 ? parts.join("\n").slice(0, 6000) : null;
}

function mapSwarmToolStep(
  toolName: "swarm" | "post_message" | "read_board" | "swarm_wait",
  toolCallId: string,
  status: ToolCallRecord["status"],
  durationMs: number | null,
  step: HubStep,
  tcObj: Record<string, unknown> | null,
): ToolCallRecord {
  const args = parseToolArgumentsObj(tcObj, step);
  const resultText = extractSwarmStepResultText(step, status);
  const argsJson = JSON.stringify(args).slice(0, 8000);

  if (toolName === "swarm") {
    const action = (asStr(args.action) ?? "status").toLowerCase();
    const name = asStr(args.name);
    const title = asStr(args.title);
    const op = asStr(args.op)?.toLowerCase();
    const channel = asStr(args.channel);
    const workspace = asStr(args.workspace);
    const model = asStr(args.model);
    const count =
      Array.isArray(args.tasks) && args.tasks.length > 0
        ? args.tasks.length
        : typeof args.n === "number" && args.n > 1
          ? Math.trunc(args.n)
          : null;

    const qualifiers: string[] = [];
    if (count) qualifiers.push(`×${count}`);
    if (workspace && workspace !== "inherit") qualifiers.push(workspace);
    if (model) qualifiers.push(model);
    const qualSuffix = qualifiers.length > 0 ? ` [${qualifiers.join("/")}]` : "";

    let summaryParts: string[];
    let taskLabel: string;
    if (action === "channel") {
      const chTarget = channel ? `#${channel}` : "";
      summaryParts = ["channel", op ?? "list", chTarget].filter(Boolean);
      taskLabel = `蜂群频道 · ${op ?? "list"}${chTarget ? ` ${chTarget}` : ""}`;
    } else if (action === "title") {
      summaryParts = ["title", title ?? ""].filter(Boolean);
      taskLabel = title ? `蜂群标题 · ${title.slice(0, 60)}` : "设置蜂群标题";
    } else if (action === "add") {
      summaryParts = ["add", `${name ?? "worker"}${qualSuffix}`];
      taskLabel = `蜂群 · 新增 ${name ?? "成员"}${qualSuffix}`;
    } else if (action === "kill") {
      summaryParts = ["kill", name ?? ""].filter(Boolean);
      taskLabel = name ? `蜂群 · 终止 ${name}` : "蜂群 · 终止成员";
    } else if (action === "model") {
      summaryParts = ["model", name ?? "self", model ? `→ ${model}` : ""].filter(Boolean);
      taskLabel = `蜂群 · 切换模型 ${name ?? ""}${model ? ` → ${model}` : ""}`.trim();
    } else {
      summaryParts = [action, name ?? title ?? ""].filter(Boolean);
      taskLabel = name ? `蜂群 · ${action} ${name}` : `蜂群 · ${action}`;
    }

    const spawnedId = findNativeSubagentId(resultText) ?? findNativeSubagentId(step.generic);
    return {
      toolCallId,
      toolName: "swarm",
      argsSummary: summaryParts.join(" ").slice(0, 200),
      argsJson,
      status,
      resultText,
      durationMs,
      taskKind: "swarm",
      taskId: spawnedId,
      taskAction: action,
      taskLabel: taskLabel.slice(0, 120),
    };
  }

  if (toolName === "post_message") {
    const channel = asStr(args.channel);
    const text = (asStr(args.text) ?? "").replace(/\s+/g, " ").trim();
    const prefix = channel && channel !== "main" ? `#${channel} ` : "";
    const argsSummary = `${prefix}${text || "发布看板消息"}`.slice(0, 200);
    const taskLabel = channel && channel !== "main" ? `蜂群发帖 · #${channel}` : "蜂群发帖";
    return {
      toolCallId,
      toolName: "post_message",
      argsSummary,
      argsJson,
      status,
      resultText,
      durationMs,
      taskKind: "swarm",
      taskId: null,
      taskAction: "post",
      taskLabel,
    };
  }

  if (toolName === "read_board") {
    const isRoster = args.status === true;
    const channel = asStr(args.channel);
    const since = asNum(args.since);
    const seqs = Array.isArray(args.seqs) ? args.seqs.filter((x) => typeof x === "number") : [];
    let summary = "读取看板";
    if (isRoster) {
      summary = "读取成员名册";
    } else if (seqs.length > 0) {
      summary = `读取消息 ${seqs.slice(0, 5).map((s) => `#${s}`).join(", ")}`;
    } else if (since !== null) {
      summary = `${channel && channel !== "main" ? `#${channel} ` : ""}since #${since}`;
    } else if (channel && channel !== "main") {
      summary = `#${channel}`;
    }
    return {
      toolCallId,
      toolName: "read_board",
      argsSummary: summary.slice(0, 200),
      argsJson,
      status,
      resultText,
      durationMs,
      taskKind: "swarm",
      taskId: null,
      taskAction: isRoster ? "status" : "read",
      taskLabel: isRoster ? "蜂群 · 查看名册" : `蜂群 · ${summary}`.slice(0, 120),
    };
  }

  // swarm_wait
  const since = asNum(args.since);
  const mentionsOnly = args.mentions_only !== false && args.mentions_only !== "false";
  const modeLabel = mentionsOnly ? "等待提及" : "等待任意消息";
  const summary = since !== null ? `since #${since} (${mentionsOnly ? "mentions" : "all"})` : modeLabel;
  return {
    toolCallId,
    toolName: "swarm_wait",
    argsSummary: summary.slice(0, 200),
    argsJson,
    status,
    resultText,
    durationMs,
    taskKind: "swarm",
    taskId: null,
    taskAction: "wait",
    taskLabel: since !== null ? `蜂群 · ${modeLabel} (#${since})` : `蜂群 · ${modeLabel}`,
  };
}

export interface AgentReplyInfo {
  readonly sender: string;
  readonly recipient: string | null;
  readonly title: string | null;
  readonly text: string;
}

/** Extract subagent-to-parent reply messages (`SYSTEM_MESSAGE` with `agentMessage`). */
export function extractAgentReply(step: HubStep): AgentReplyInfo | null {
  if (asStr(step.type) !== "CORTEX_STEP_TYPE_SYSTEM_MESSAGE") return null;
  const sm = asObj(step.systemMessage);
  if (!sm) return null;
  const am = asObj(sm.agentMessage);
  const eventType = asStr(sm.eventType);
  const rawMsg = asStr(sm.message);
  const senderFromText = rawMsg ? (rawMsg.match(/sender=([0-9a-f-]{32,36})/i)?.[1] ?? null) : null;
  const sender = (am ? asStr(am.sender) : null) ?? senderFromText;
  if (!sender && eventType !== "agent_message") return null;

  const render = asObj(sm.renderInfo);
  const blocks = render && Array.isArray(render.contentBlocks) ? render.contentBlocks : [];
  const mdParts = blocks
    .map((b) => asStr(asObj(b)?.markdown) ?? asStr(asObj(b)?.text))
    .filter((s): s is string => Boolean(s));
  const text =
    mdParts.join("\n\n") ||
    (am ? asStr(am.content) ?? asStr(am.text) : null) ||
    (rawMsg ? rawMsg.replace(/^.*content=/, "").trim() : null) ||
    "（子代理已返回）";

  return {
    sender: sender ?? "unknown",
    recipient: am ? asStr(am.recipient) : null,
    title: render ? asStr(render.title) : null,
    text,
  };
}

export interface SubagentChildDescriptor {
  readonly conversationId: string;
  readonly role: string | null;
  readonly typeName: string | null;
  readonly model: string | null;
  readonly initialPrompt: string | null;
}

/** Extract child subagent conversation descriptors from an `INVOKE_SUBAGENT` step. */
export function extractSubagentChildDescriptors(step: HubStep): SubagentChildDescriptor[] {
  const inv = asObj(step.invokeSubagent);
  if (!inv) return [];
  const subs = Array.isArray(inv.subagents) ? inv.subagents : [];
  const results = Array.isArray(inv.results) ? inv.results : [];
  const out: SubagentChildDescriptor[] = [];
  for (let i = 0; i < results.length; i++) {
    const ro = asObj(results[i]);
    const cid = ro ? asStr(ro.conversationId) : null;
    if (!cid) continue;
    const so = i < subs.length ? asObj(subs[i]) ?? {} : {};
    out.push({
      conversationId: cid,
      role: asStr(so.role) ?? asStr(so.roleName),
      typeName: asStr(so.typeName),
      model: asStr(so.model),
      initialPrompt: asStr(so.initialPrompt),
    });
  }
  return out;
}

function friendlyToolName(
  type: string,
  body: Record<string, unknown>,
  metaToolName?: string | null,
): string {
  const explicit = asStr(body.toolName) ?? asStr(body.tool_name) ?? asStr(body.name) ?? asStr(metaToolName);
  const t = type.replace("CORTEX_STEP_TYPE_", "");
  switch (t) {
    case "EDIT_FILE":
    case "REPLACE_FILE_CONTENT":
    case "CODE_ACTION":
    case "WRITE_TO_FILE":
    case "PROPOSE_CODE":
      return "edit_file";
    case "WRITE_FILE":
    case "CREATE_FILE":
      return "write_file";
    case "LIST_DIR":
    case "LIST_DIRECTORY":
      return "list_dir";
    case "FIND_BY_NAME":
    case "FIND":
      return "find_by_name";
    case "GREP_SEARCH":
    case "GREP":
      return "grep_search";
    case "ASK_QUESTION":
      return "ask_question";
    case "MCP_TOOL":
    case "CALL_MCP_TOOL":
    case "USE_MCP_TOOL":
      return explicit ?? "mcp_tool";
    case "INVOKE_SUBAGENT":
    case "SUBAGENT":
    case "RUN_SUBAGENT":
      return "task";
    case "FINISH":
      return ""; // finish is terminal marker, not a tool card
    default:
      return explicit ?? t.toLowerCase();
  }
}

function sanitizeArgs(body: Record<string, unknown>): Record<string, unknown> {
  // Keep args compact and avoid dumping megabytes of base64 into DB / UI.
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(body)) {
    if (typeof v === "string") {
      out[k] = v.length > 6000 ? v.slice(0, 6000) + "\n…(已截断)" : v;
    } else if (typeof v === "number" || typeof v === "boolean" || v === null) {
      out[k] = v;
    } else if (Array.isArray(v)) {
      out[k] = `[array:${v.length}]`;
    } else if (typeof v === "object") {
      out[k] = "{…}";
    }
  }
  return out;
}

export function attachmentRefFromRaw(
  item: { name: string; mimeType: string; uri: string },
  index: number,
): AttachmentRef | null {
  try {
    return {
      id: `hub-att-${index}-${encodeURIComponent(item.name)}`,
      name: item.name,
      mimeType: item.mimeType,
      sizeBytes: 0,
      path: item.uri,
    };
  } catch {
    return null;
  }
}

export function extractUserClientMessageId(step: HubStep): string | null {
  const ui = asObj(step.userInput);
  return ui ? asStr(ui.clientMessageId) : null;
}
