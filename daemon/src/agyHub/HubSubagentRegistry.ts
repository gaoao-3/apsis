import type { HubConnectClient } from "./HubConnectClient.ts";
import type { HubModelTranslator } from "./HubModelTranslator.ts";
import {
  HubTrajectoryReducer,
  extractAgentReply,
  extractSubagentChildDescriptors,
  extractUserInputText,
  mapStepToToolCall,
  type HubStep,
} from "./HubTrajectoryReducer.ts";
import {
  AgySubagentError,
  type AgySubagentStatus,
  type AgySubagentStep,
  type AgySubagentSummary,
  type AgySubagentTelemetry,
  type AgySubagentTranscript,
} from "../agy/subagentTranscript.ts";

const MAX_CHILDREN_PER_ROOT = 64;
const MAX_SUBAGENT_DEPTH = 6;

interface ChildTracker {
  readonly childId: string;
  readonly parentConversationId: string;
  readonly depth: number;
  role: string | null;
  typeName: string | null;
  model: string | null;
  initialPrompt: string | null;
  readonly reducer: HubTrajectoryReducer;
  abortCtrl: AbortController | null;
  task: Promise<void> | null;
  disposed: boolean;
  status: string;
  finishedAtMs: number | null;
  updatedAt: string;
  metaLoaded: boolean;
}

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.length > 0 ? v : null;
}

function numOf(v: unknown): number {
  const n = typeof v === "string" ? Number(v) : typeof v === "number" ? v : 0;
  return Number.isFinite(n) ? n : 0;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Tracks the tree of asynchronous subagent conversations spawned by a Hub root
 * cascade. Every subagent is an independent Hub conversation whose steps stream
 * over `StreamAgentStateUpdates(conversationId = childConversationId)`.
 */
export class HubSubagentRegistry {
  readonly rootConversationId: string;
  private readonly client: HubConnectClient;
  private readonly translator?: HubModelTranslator;
  private readonly trackers = new Map<string, ChildTracker>();
  private disposed = false;

  constructor(
    rootConversationId: string,
    client: HubConnectClient,
    translator?: HubModelTranslator,
  ) {
    this.rootConversationId = rootConversationId;
    this.client = client;
    this.translator = translator;
  }

  dispose(): void {
    this.disposed = true;
    for (const t of this.trackers.values()) {
      t.disposed = true;
      t.abortCtrl?.abort();
      t.abortCtrl = null;
    }
    this.trackers.clear();
  }

  /** Feed parent root steps; registers & subscribes newly discovered subagent children. */
  observeParentSteps(reducer: HubTrajectoryReducer): void {
    this.observeSteps(reducer, this.rootConversationId, 1);
  }

  private observeSteps(reducer: HubTrajectoryReducer, parentConversationId: string, childDepth: number): void {
    if (this.disposed || childDepth > MAX_SUBAGENT_DEPTH) return;
    for (const { step } of reducer.getSortedSteps()) {
      for (const desc of extractSubagentChildDescriptors(step)) {
        if (this.trackers.has(desc.conversationId)) {
          // Backfill spec if first seen in partial frame lacked subagents array.
          const existing = this.trackers.get(desc.conversationId)!;
          if (!existing.role && desc.role) existing.role = desc.role;
          if (!existing.initialPrompt && desc.initialPrompt) existing.initialPrompt = desc.initialPrompt;
          continue;
        }
        if (this.trackers.size >= MAX_CHILDREN_PER_ROOT) return;
        // Root parent maps to rootConversationId; nested parent remains parentConversationId.
        const now = new Date().toISOString();
        const tracker: ChildTracker = {
          childId: desc.conversationId,
          parentConversationId,
          depth: childDepth,
          role: desc.role,
          typeName: desc.typeName,
          model: desc.model,
          initialPrompt: desc.initialPrompt,
          reducer: new HubTrajectoryReducer(),
          abortCtrl: null,
          task: null,
          disposed: false,
          status: "CASCADE_RUN_STATUS_RUNNING",
          finishedAtMs: null,
          updatedAt: now,
          metaLoaded: false,
        };
        this.trackers.set(desc.conversationId, tracker);
        this.ensureChildStream(tracker);
        void this.loadTrackerMetadataOnce(tracker).catch(() => undefined);
      }
    }
  }

  private ensureChildStream(tracker: ChildTracker): void {
    if (tracker.task || tracker.disposed || this.disposed) return;
    tracker.task = (async () => {
      let backoff = 800;
      while (!tracker.disposed && !this.disposed) {
        const ctrl = new AbortController();
        tracker.abortCtrl = ctrl;
        try {
          const stream = this.client.streamAgentStateUpdates(
            {
              conversationId: tracker.childId,
              subscriberId: crypto.randomUUID(),
              initialStepsPageBounds: { startIndex: -200 },
              trajectoryVerbosity: 2,
            },
            { signal: ctrl.signal },
          );
          for await (const frame of stream) {
            if (tracker.disposed || ctrl.signal.aborted || this.disposed) break;
            const update = asObj((frame as Record<string, unknown>).update);
            if (!update) continue;
            backoff = 800;
            tracker.reducer.applyUpdate(update);
            const st = asStr(update.status);
            if (st) {
              tracker.status = st;
              if (st === "CASCADE_RUN_STATUS_IDLE") {
                if (!tracker.finishedAtMs) tracker.finishedAtMs = Date.now();
              } else {
                tracker.finishedAtMs = null;
              }
            }
            tracker.updatedAt = new Date().toISOString();
            // Discover any grandchildren spawned by this subagent.
            this.observeSteps(tracker.reducer, tracker.childId, tracker.depth + 1);
            // Stop holding open long-lived streams for already-finished subagents;
            // `ensureActiveChildStream` re-subscribes immediately if the user sends a follow-up.
            if (tracker.status === "CASCADE_RUN_STATUS_IDLE" && this.computeStatus(tracker).status === "completed") {
              ctrl.abort();
              return;
            }
          }
        } catch {
          if (tracker.disposed || ctrl.signal.aborted || this.disposed) break;
          await sleep(backoff);
          backoff = Math.min(backoff * 2, 10_000);
        }
        if (tracker.disposed || this.disposed) break;
        if (tracker.status === "CASCADE_RUN_STATUS_IDLE" && this.computeStatus(tracker).status === "completed") {
          break;
        }
        await sleep(1500);
      }
    })().finally(() => {
      tracker.task = null;
    });
  }

  private async loadTrackerMetadataOnce(tracker: ChildTracker): Promise<void> {
    if (tracker.metaLoaded) return;
    tracker.metaLoaded = true;
    try {
      const res = await this.client.getConversationMetadata(tracker.childId);
      const meta = asObj(res.metadata) ?? {};
      const spec = asObj(meta.subagentSpec) ?? {};
      if (!tracker.role) tracker.role = asStr(spec.role);
      if (!tracker.typeName) tracker.typeName = asStr(spec.typeName);
      if (!tracker.initialPrompt) tracker.initialPrompt = asStr(spec.initialPrompt);
      if (!tracker.model) tracker.model = asStr(spec.model);
      if (asStr(meta.parentConversationId) && tracker.depth === 1) {
        // root already matches; nested parent comes from step traversal.
      }
    } catch {
      // best effort; spec from parent step is already available
    }
  }

  /** Compute live status of a tracker, consulting parent's agent_message inbox. */
  private computeStatus(tracker: ChildTracker): { status: AgySubagentStatus; replyText: string | null } {
    const parentReducer = this.reducerForConversation(tracker.parentConversationId);
    const minReplyTs = (tracker as { lastDispatchAtMs?: number }).lastDispatchAtMs ?? 0;
    let replyText: string | null = null;
    if (parentReducer) {
      for (const { step } of parentReducer.getSortedSteps()) {
        const r = extractAgentReply(step);
        if (r && r.sender.toLowerCase() === tracker.childId.toLowerCase()) {
          if (minReplyTs > 0) {
            const created = asStr(asObj(step.metadata)?.createdAt);
            const tMs = created ? Date.parse(created) : 0;
            if (tMs > 0 && tMs < minReplyTs) continue;
          }
          replyText = r.text;
        }
      }
    }
    if (tracker.reducer.lastError) return { status: "failed", replyText };
    if (replyText !== null) return { status: "completed", replyText };

    const st = tracker.status;
    if (st === "CASCADE_RUN_STATUS_RUNNING" || st === "CASCADE_RUN_STATUS_BUSY") {
      return { status: "running", replyText: null };
    }
    if (tracker.finishedAtMs === null && tracker.reducer.totalSteps === 0) {
      return { status: "running", replyText: null };
    }
    const sinceFinish = tracker.finishedAtMs !== null ? Date.now() - tracker.finishedAtMs : 30_000;
    if (sinceFinish < 20_000) return { status: "running", replyText: null };
    return { status: "completed", replyText: this.lastAssistantText(tracker.reducer) };
  }

  /** Ensure a child cascade has a live StreamAgentStateUpdates tracker (used before sending follow-up messages). */
  async ensureActiveChildStream(childId: string): Promise<boolean> {
    if (this.disposed) return false;
    let tracker = this.trackers.get(childId);
    if (!tracker) {
      try {
        const metaRes = await this.client.getConversationMetadata(childId);
        const meta = asObj(metaRes.metadata) ?? {};
        const spec = asObj(meta.subagentSpec) ?? {};
        const parentConv = asStr(meta.parentConversationId) ?? this.rootConversationId;
        const depth = parentConv === this.rootConversationId ? 1 : 2;
        tracker = {
          childId,
          parentConversationId: parentConv,
          depth,
          role: asStr(spec.role),
          typeName: asStr(spec.typeName),
          model: asStr(spec.model),
          initialPrompt: asStr(spec.initialPrompt),
          reducer: new HubTrajectoryReducer(),
          abortCtrl: null,
          task: null,
          disposed: false,
          status: "CASCADE_RUN_STATUS_IDLE",
          finishedAtMs: null,
          updatedAt: new Date().toISOString(),
          metaLoaded: true,
        };
        this.trackers.set(childId, tracker);
      } catch {
        return false;
      }
    }
    tracker.disposed = false;
    tracker.status = "CASCADE_RUN_STATUS_RUNNING";
    tracker.finishedAtMs = null;
    (tracker as { lastDispatchAtMs?: number }).lastDispatchAtMs = Date.now() - 1000;
    this.ensureChildStream(tracker);
    return true;
  }

  private reducerForConversation(convId: string): HubTrajectoryReducer | null {
    // Walk root? We only have root reducer passed via observeParentSteps; keep reference cached.
    if (convId === this.rootConversationId) return this.lastRootReducer;
    return this.trackers.get(convId)?.reducer ?? null;
  }

  private lastRootReducer: HubTrajectoryReducer | null = null;

  private lastAssistantText(reducer: HubTrajectoryReducer): string | null {
    const sorted = reducer.getSortedSteps();
    for (let i = sorted.length - 1; i >= 0; i--) {
      const st = sorted[i]!.step;
      if (st.type === "CORTEX_STEP_TYPE_PLANNER_RESPONSE") {
        const t = asStr(asObj(st.plannerResponse)?.response);
        if (t) return t.slice(0, 160);
      }
    }
    return null;
  }

  listSummaries(parentCascadeId: string): {
    threadId?: string;
    parentId: string;
    subagents: AgySubagentSummary[];
  } {
    const list: AgySubagentSummary[] = [];
    for (const tracker of this.trackers.values()) {
      const { status, replyText } = this.computeStatus(tracker);
      const preview = replyText ?? this.lastAssistantText(tracker.reducer) ?? tracker.initialPrompt ?? null;
      list.push({
        childId: tracker.childId,
        parentId: parentCascadeId,
        directParentId: tracker.parentConversationId,
        depth: tracker.depth,
        status,
        title: tracker.role ?? (tracker.initialPrompt ? tracker.initialPrompt.slice(0, 48) : null),
        agentName: tracker.role,
        preview: preview ? preview.slice(0, 140) : null,
        stepCount: tracker.reducer.totalSteps,
        killed: status === "killed",
        updatedAt: tracker.updatedAt,
        hasTranscript: tracker.reducer.totalSteps > 0 || Boolean(tracker.initialPrompt),
      });
    }
    // Stable ordering: depth asc, then first appearance order in map (insertion order).
    const orderMap = new Map(list.map((x, idx) => [x.childId, idx]));
    list.sort((a, b) => a.depth - b.depth || (orderMap.get(a.childId)! - orderMap.get(b.childId)!));
    return { parentId: parentCascadeId, subagents: list };
  }

  observeRoot(rootReducer: HubTrajectoryReducer): void {
    this.lastRootReducer = rootReducer;
    this.observeParentSteps(rootReducer);
  }

  /** Snapshot child steps for deterministic unit tests without streams. */
  _testInjectChild(trackerInput: {
    childId: string;
    parentConversationId?: string;
    depth?: number;
    role?: string | null;
    initialPrompt?: string | null;
    steps?: HubStep[];
    status?: string;
  }): void {
    const now = new Date().toISOString();
    const reducer = new HubTrajectoryReducer();
    if (trackerInput.steps?.length) {
      reducer.loadTrajectory({
        status: trackerInput.status ?? "CASCADE_RUN_STATUS_IDLE",
        steps: trackerInput.steps,
      });
    }
    const tracker: ChildTracker = {
      childId: trackerInput.childId,
      parentConversationId: trackerInput.parentConversationId ?? this.rootConversationId,
      depth: trackerInput.depth ?? 1,
      role: trackerInput.role ?? null,
      typeName: "self",
      model: null,
      initialPrompt: trackerInput.initialPrompt ?? null,
      reducer,
      abortCtrl: null,
      task: null,
      disposed: true,
      status: trackerInput.status ?? "CASCADE_RUN_STATUS_IDLE",
      finishedAtMs: Date.now() - 60_000,
      updatedAt: now,
      metaLoaded: true,
    };
    this.trackers.set(tracker.childId, tracker);
  }

  async readTranscript(
    childId: string,
    full = false,
    opts?: { readonly allowedConversationIds?: ReadonlySet<string> },
  ): Promise<AgySubagentTranscript> {
    const normChild = childId.trim().toLowerCase();
    const normRoot = this.rootConversationId.trim().toLowerCase();
    const isExplicitlyAllowed = Boolean(opts?.allowedConversationIds?.has(normChild));

    let tracker = this.trackers.get(childId);
    if (!tracker) {
      // Lazy discovery for threads not yet subscribed in memory (e.g. cold open),
      // with strict parent-chain or Swarm roster ownership verification.
      try {
        const metaRes = await this.client.getConversationMetadata(childId);
        const meta = asObj(metaRes.metadata) ?? {};
        const spec = asObj(meta.subagentSpec) ?? {};
        const directParent = asStr(meta.parentConversationId);
        const metaRoot = asStr(meta.rootConversationId);

        let ownsChild =
          isExplicitlyAllowed ||
          normChild === normRoot ||
          (directParent?.toLowerCase() === normRoot) ||
          (metaRoot?.toLowerCase() === normRoot);

        // Walk up ancestor chain (up to MAX_SUBAGENT_DEPTH) if direct parent is another child
        if (!ownsChild && directParent) {
          let cursor: string | null = directParent;
          const visited = new Set<string>([normChild]);
          for (let hop = 0; hop < MAX_SUBAGENT_DEPTH && cursor; hop += 1) {
            const curLower = cursor.toLowerCase();
            if (curLower === normRoot || opts?.allowedConversationIds?.has(curLower)) {
              ownsChild = true;
              break;
            }
            if (visited.has(curLower)) break;
            visited.add(curLower);
            try {
              const ancRes = await this.client.getConversationMetadata(cursor);
              const ancMeta = asObj(ancRes.metadata) ?? {};
              cursor = asStr(ancMeta.parentConversationId);
            } catch {
              break;
            }
          }
        }

        if (!ownsChild) {
          throw new AgySubagentError("FORBIDDEN", "目标会话不属于当前会话的子代理或蜂群成员");
        }

        const parentConv = directParent ?? this.rootConversationId;
        const depth =
          normChild === normRoot ? 0 : parentConv.toLowerCase() === normRoot ? 1 : 2;
        const now = new Date().toISOString();
        tracker = {
          childId,
          parentConversationId: parentConv,
          depth,
          role: asStr(spec.role),
          typeName: asStr(spec.typeName),
          model: asStr(spec.model),
          initialPrompt: asStr(spec.initialPrompt),
          reducer: new HubTrajectoryReducer(),
          abortCtrl: null,
          task: null,
          disposed: false,
          status: "CASCADE_RUN_STATUS_IDLE",
          finishedAtMs: null,
          updatedAt: now,
          metaLoaded: true,
        };
        this.trackers.set(childId, tracker);
      } catch (err) {
        if (err instanceof AgySubagentError) throw err;
        throw new AgySubagentError(
          "NOT_FOUND",
          `未找到子代理会话 ${childId.slice(0, 8)}：${err instanceof Error ? err.message : String(err)}`,
        );
      }
    }

    await this.loadTrackerMetadataOnce(tracker).catch(() => undefined);

    if (tracker.reducer.totalSteps === 0) {
      try {
        const fullRes = await this.client.getCascadeTrajectory(childId);
        const tr = asObj(fullRes.trajectory) ?? fullRes;
        if (Array.isArray(tr.steps) && tr.steps.length > 0) {
          tracker.reducer.loadTrajectory({ status: "CASCADE_RUN_STATUS_IDLE", steps: tr.steps });
        }
      } catch (err) {
        if (tracker.reducer.totalSteps === 0) {
          throw new AgySubagentError(
            "NOT_FOUND",
            `读取子代理轨迹失败：${err instanceof Error ? err.message : String(err)}`,
          );
        }
      }
    }

    const sorted = tracker.reducer.getSortedSteps();
    const steps: AgySubagentStep[] = [];
    const normalizedInitPrompt = tracker.initialPrompt?.trim() ?? "";
    let sawInitialPromptInSteps = false;

    let inputTokens = 0;
    let outputTokens = 0;
    let cacheReadTokens = 0;
    let modelLabel: string | null =
      tracker.model && this.translator
        ? (this.translator.getLabelForPlanModel(tracker.model) ?? tracker.model)
        : (tracker.model ?? null);
    let firstStartMs: number | null = null;
    let lastEndMs: number | null = null;
    let hasTruncated = false;

    for (const { index, step } of sorted) {
      const meta = asObj(step.metadata);
      const createdStr = meta ? asStr(meta.createdAt) : null;
      const endStr = meta ? asStr(meta.completedAt) : createdStr;
      if (createdStr && firstStartMs === null) firstStartMs = Date.parse(createdStr);
      if (endStr && !Number.isNaN(Date.parse(endStr))) lastEndMs = Date.parse(endStr);

      if (step.type === "CORTEX_STEP_TYPE_PLANNER_RESPONSE") {
        const pr = asObj(step.plannerResponse);
        const mu = meta ? asObj(meta.modelUsage) : null;
        if (mu) {
          inputTokens += numOf(mu.inputTokens);
          cacheReadTokens += numOf(mu.cacheReadTokens);
          outputTokens += numOf(mu.outputTokens);
          const mName = asStr(mu.model);
          if (mName) {
            modelLabel = (this.translator?.getLabelForPlanModel(mName)) ?? mName;
          }
        }
        const think = pr ? asStr(pr.thinking) ?? asStr(pr.thought) : null;
        const resp = pr ? asStr(pr.response) : null;
        if (think && think.trim()) {
          steps.push({
            kind: "thinking",
            text: full ? think : think.length > 3000 ? (hasTruncated = true, think.slice(0, 3000) + "\n…") : think,
          });
        }
        if (resp && resp.trim()) {
          steps.push({ kind: "agent", text: resp });
        }
        continue;
      }

      if (step.type === "CORTEX_STEP_TYPE_USER_INPUT") {
        const t = extractUserInputText(step);
        if (t.trim()) {
          if (normalizedInitPrompt && t.trim() === normalizedInitPrompt) sawInitialPromptInSteps = true;
          steps.push({ kind: "user", text: t });
        }
        continue;
      }

      const reply = extractAgentReply(step);
      if (reply) {
        if (normalizedInitPrompt && reply.text.trim() === normalizedInitPrompt) sawInitialPromptInSteps = true;
        steps.push({ kind: "user", sender: reply.sender, text: reply.text });
        continue;
      }

      const type = asStr(step.type) ?? "";
      if (type === "CORTEX_STEP_TYPE_SYSTEM_MESSAGE" || type === "CORTEX_STEP_TYPE_CONFIG" || type === "CORTEX_STEP_TYPE_CHECKPOINT") {
        continue;
      }

      const tc = mapStepToToolCall(index, step);
      if (tc) {
        const tcMeta = meta ? asObj(meta.toolCall) : null;
        const genericInfo = extractGenericRenderSummary(step);
        const realToolName = tc.toolName === "generic" && tcMeta ? (asStr(tcMeta.name) ?? tc.toolName) : tc.toolName;
        const displayArgs = genericInfo?.title || prettyToolArgs(tcMeta, tc.argsSummary === "generic" ? "" : tc.argsSummary);
        let resText =
          genericInfo?.body ||
          (tc.resultText && !tc.resultText.includes("fullOutputUri") ? tc.resultText : "") ||
          displayArgs;
        if (!resText || resText === "generic") resText = displayArgs;
        let truncated = false;
        if (!full && resText.length > 3000) {
          resText = resText.slice(0, 3000) + "\n…（内容过长已截断，可开启完整加载查看）";
          truncated = true;
          hasTruncated = true;
        }
        steps.push({
          kind: "tool",
          text: resText,
          toolName: realToolName,
          toolArgs: displayArgs,
          status: tc.status,
          ...(truncated ? { truncated } : {}),
        });
      }
    }

    if (normalizedInitPrompt && !sawInitialPromptInSteps) {
      steps.unshift({ kind: "user", text: normalizedInitPrompt });
    }

    const { status, replyText } = this.computeStatus(tracker);
    // If child transcript already has final agent response and status unknown, surface cleanly.
    const telemetry: AgySubagentTelemetry = {
      model: modelLabel,
      inputTokens,
      outputTokens,
      cacheReadTokens,
      durationMs:
        computeActiveWorkDurationMs(tracker.reducer) ??
        (firstStartMs !== null && lastEndMs !== null && lastEndMs >= firstStartMs ? lastEndMs - firstStartMs : null),
    };

    return {
      childId: tracker.childId,
      parentId: this.rootConversationId,
      directParentId: tracker.parentConversationId,
      depth: tracker.depth,
      title: tracker.role ?? (tracker.initialPrompt ? tracker.initialPrompt.slice(0, 48) : null),
      agentName: tracker.role,
      stepCount: sorted.length,
      killed: false,
      updatedAt: tracker.updatedAt,
      status,
      telemetry,
      hasTruncatedSteps: hasTruncated,
      fullLoaded: full,
      steps: steps.length > 0 && replyText && steps[steps.length - 1]?.kind !== "agent" ? [...steps, { kind: "agent", text: replyText }] : steps,
    };
  }
}

function extractGenericRenderSummary(
  step: HubStep,
): { readonly title: string; readonly body: string } | null {
  const generic = asObj(step.generic);
  const result = generic ? asObj(generic.result) : null;
  if (!result) return null;
  const sri = asObj(result.stepRenderInfo);
  const payload = asObj(result.payload);
  let title = "";
  if (sri) {
    const prefix = asStr(sri.titlePrefix) ?? "";
    const parts = Array.isArray(sri.titleParts)
      ? sri.titleParts
          .map((p) => asStr(asObj(p)?.text) ?? "")
          .filter(Boolean)
          .join(" ")
      : "";
    title = [prefix, parts].filter(Boolean).join(" ").trim();
  }
  if (!title && payload) {
    const recipient = asStr(payload.recipientName) ?? asStr(payload.recipient);
    if (recipient) title = `→ ${recipient}`;
  }
  let body = "";
  if (payload) {
    body = asStr(payload.message) ?? asStr(payload.content) ?? asStr(payload.text) ?? "";
  }
  if (!body && sri && Array.isArray(sri.contentBlocks)) {
    body = sri.contentBlocks
      .map((b) => asStr(asObj(b)?.markdown) ?? "")
      .filter(Boolean)
      .join("\n")
      .replace(/^>\s?/gm, "")
      .trim();
  }
  if (!title && !body) return null;
  return { title, body };
}

function prettyToolArgs(tcMeta: Record<string, unknown> | null, fallback: string): string {
  const raw = tcMeta ? asStr(tcMeta.argumentsJson) : null;
  if (!raw) return fallback;
  try {
    const o = JSON.parse(raw) as Record<string, unknown>;
    const findText = (v: unknown, depth: number): string | null => {
      if (depth > 3) return null;
      if (typeof v === "string" && v.trim().length > 0 && v.trim() !== "generic") return v.trim();
      const obj = asObj(v);
      if (!obj) return null;
      const prio = ["message", "Message", "prompt", "Prompt", "content", "Content", "text", "task", "Task"];
      for (const k of prio) {
        const hit = findText(obj[k], depth + 1);
        if (hit) return hit;
      }
      for (const val of Object.values(obj)) {
        const hit = findText(val, depth + 1);
        if (hit) return hit;
      }
      return null;
    };
    return findText(o, 0) ?? fallback;
  } catch {
    return raw.length > 300 ? raw.slice(0, 300) : raw;
  }
}
/** Accumulate real per-step execution time (excludes idle gaps while waiting between turns). */
function computeActiveWorkDurationMs(reducer: HubTrajectoryReducer): number | null {
  let total = 0;
  for (const { step } of reducer.getSortedSteps()) {
    const meta = asObj(step.metadata);
    if (!meta) continue;
    const startIso = asStr(meta.createdAt) ?? asStr(meta.startedAt);
    const endIso = asStr(meta.completedAt) ?? asStr(meta.finishedGeneratingAt);
    if (!startIso || !endIso) continue;
    const s = Date.parse(startIso);
    const e = Date.parse(endIso);
    if (Number.isFinite(s) && Number.isFinite(e) && e >= s && e - s < 180_000) {
      total += (e - s);
    }
  }
  return total > 0 ? total : null;
}
