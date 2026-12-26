import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

import type { HubConnectClient } from "./HubConnectClient.ts";
import type { HubModelTranslator } from "./HubModelTranslator.ts";
import { HubTrajectoryReducer } from "./HubTrajectoryReducer.ts";

/**
 * Antigravity Hub native Battle Mode ("Best of N") orchestrator.
 *
 * Delegates worktree isolation (`GitCloneStrategy.OVERLAY` / `CLONE`), parallel
 * multi-model execution, worktree diff computation, arm elimination, and winner
 * merge-back directly to `agy --hub` (`StartBattleMode`, `GetBattleWorktreeDiff`,
 * `EliminateBattleModeArm`, `EndBattleMode`).
 */

export const BATTLE_END_TYPE = {
  UNSPECIFIED: 0,
  WINNER: 1,
  TIE: 2,
  KILL: 3,
  SKIP: 4,
  REFERENCE: 5,
  START_ERROR: 6,
} as const;

export const BATTLE_MERGE_STRATEGY = {
  UNSPECIFIED: 0,
  OVERWRITE: 1,
  SAFE_MERGE: 2,
  MERGE_WITH_CONFLICTS: 3,
  DISCARD: 4,
} as const;

export const BATTLE_GIT_CLONE_STRATEGY = {
  UNSPECIFIED: 0,
  OVERLAY: 1,
  CLONE: 2,
} as const;

export type BattleArmStatus = "running" | "completed" | "idle" | "error" | "eliminated";

export interface HubBattleArmToolItem {
  readonly toolName: string;
  readonly summary: string;
  readonly status: "running" | "done" | "error";
}

export interface HubBattleArmState {
  readonly conversationId: string;
  readonly index: number;
  readonly model: string;
  readonly modelLabel: string;
  readonly status: BattleArmStatus;
  readonly eliminated: boolean;
  readonly armWorkspaceUri: string | null;
  readonly assistantText: string;
  readonly thinkingText: string | null;
  readonly recentTools: readonly HubBattleArmToolItem[];
  readonly toolCount: number;
  readonly stepCount: number;
  readonly durationMs: number;
  readonly filesChanged: number;
  readonly additions: number;
  readonly deletions: number;
  readonly error: string | null;
}

export interface HubBattleState {
  readonly active: boolean;
  readonly battleId: string | null;
  readonly sourceConversationId: string;
  readonly parentWorkspaceUri: string;
  readonly startStepIndex: number;
  readonly endType: string;
  readonly winningConversationId: string | null;
  readonly prompt: string | null;
  readonly arms: readonly HubBattleArmState[];
}

export interface HubBattleDiffFile {
  readonly uri: string;
  readonly path: string;
  readonly operation: string;
  readonly additions: number;
  readonly deletions: number;
  readonly originalContents: string | null;
  readonly modifiedContents: string | null;
}

export interface HubBattleWorktreeDiffResult {
  readonly stepIndex: number;
  readonly turnEndIndexExclusive: number | null;
  readonly armId: string;
  readonly armWorkspaceUri: string;
  readonly parentWorkspaceUri: string;
  readonly totalAdditions: number;
  readonly totalDeletions: number;
  readonly files: readonly HubBattleDiffFile[];
}

export interface StartHubBattleInput {
  readonly sourceConversationId: string;
  readonly prompt: string;
  readonly models: readonly string[];
  readonly thinkingLevel?: string | null;
  readonly cloneStrategy?: "overlay" | "clone";
  readonly forkAtStepIndex?: number;
}

export interface EndHubBattleInput {
  readonly sourceConversationId: string;
  readonly winnerConversationId?: string | null;
  readonly endType: "winner" | "tie" | "kill" | "skip";
  readonly mergeStrategy?: "safe_merge" | "overwrite" | "merge_with_conflicts" | "discard";
  readonly forceStopRunning?: boolean;
}

const MAX_DIFF_FILE_BYTES = 200 * 1024;

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

function safeUriToPath(uri: string): string {
  const trimmed = uri.trim();
  if (!trimmed) return "";
  if (trimmed.startsWith("file://")) {
    try {
      return fileURLToPath(trimmed);
    } catch {
      try {
        return decodeURIComponent(trimmed.slice(7));
      } catch {
        return trimmed.slice(7);
      }
    }
  }
  return trimmed;
}

function readSafeTextFile(filePath: string): string | null {
  if (!filePath) return null;
  try {
    const stat = fs.statSync(filePath);
    if (!stat.isFile()) return null;
    if (stat.size === 0) return "";
    if (stat.size > MAX_DIFF_FILE_BYTES) {
      const fd = fs.openSync(filePath, "r");
      try {
        const buf = Buffer.alloc(MAX_DIFF_FILE_BYTES);
        const bytesRead = fs.readSync(fd, buf, 0, MAX_DIFF_FILE_BYTES, 0);
        const slice = buf.subarray(0, bytesRead);
        if (slice.includes(0)) return "[二进制文件，暂不支持文本 Diff 预览]";
        return `${slice.toString("utf8")}\n\n…（文件超过 200 KB，已截断预览）`;
      } finally {
        fs.closeSync(fd);
      }
    }
    const buf = fs.readFileSync(filePath);
    if (buf.includes(0)) return "[二进制文件，暂不支持文本 Diff 预览]";
    return buf.toString("utf8");
  } catch {
    return null;
  }
}

function normalizeVcsOperation(raw: unknown): string {
  if (typeof raw === "number") {
    switch (raw) {
      case 1: return "added";
      case 2: return "modified";
      case 3: return "deleted";
      case 4: return "renamed";
      case 5: return "copied";
      default: return "modified";
    }
  }
  const s = typeof raw === "string" ? raw.toUpperCase() : "";
  if (s.includes("ADD")) return "added";
  if (s.includes("DEL")) return "deleted";
  if (s.includes("RENAME")) return "renamed";
  if (s.includes("COPY")) return "copied";
  return "modified";
}

function normalizeEndType(raw: unknown): string {
  if (typeof raw === "number") {
    switch (raw) {
      case 1: return "WINNER";
      case 2: return "TIE";
      case 3: return "KILL";
      case 4: return "SKIP";
      case 5: return "REFERENCE";
      case 6: return "START_ERROR";
      default: return "UNSPECIFIED";
    }
  }
  const s = typeof raw === "string" ? raw.toUpperCase() : "";
  if (s.includes("WINNER")) return "WINNER";
  if (s.includes("TIE")) return "TIE";
  if (s.includes("KILL")) return "KILL";
  if (s.includes("SKIP")) return "SKIP";
  if (s.includes("REFERENCE")) return "REFERENCE";
  if (s.includes("START_ERROR")) return "START_ERROR";
  return "UNSPECIFIED";
}

export function resolveBattleEndTypeCode(endType: EndHubBattleInput["endType"]): number {
  switch (endType) {
    case "winner": return BATTLE_END_TYPE.WINNER;
    case "tie": return BATTLE_END_TYPE.TIE;
    case "kill": return BATTLE_END_TYPE.KILL;
    case "skip": return BATTLE_END_TYPE.SKIP;
  }
}

export function resolveBattleMergeStrategyCode(
  strategy?: EndHubBattleInput["mergeStrategy"],
): number {
  switch (strategy) {
    case "overwrite": return BATTLE_MERGE_STRATEGY.OVERWRITE;
    case "merge_with_conflicts": return BATTLE_MERGE_STRATEGY.MERGE_WITH_CONFLICTS;
    case "discard": return BATTLE_MERGE_STRATEGY.DISCARD;
    case "safe_merge":
    default:
      return BATTLE_MERGE_STRATEGY.SAFE_MERGE;
  }
}

function estimateLineDelta(original: string, modified: string): { additions: number; deletions: number } {
  const a = original ? original.split("\n") : [];
  const b = modified ? modified.split("\n") : [];
  if (a.length === 0) return { additions: b.length, deletions: 0 };
  if (b.length === 0) return { additions: 0, deletions: a.length };
  const setA = new Map<string, number>();
  for (const line of a) setA.set(line, (setA.get(line) ?? 0) + 1);
  let shared = 0;
  for (const line of b) {
    const cnt = setA.get(line) ?? 0;
    if (cnt > 0) {
      shared++;
      setA.set(line, cnt - 1);
    }
  }
  return {
    additions: Math.max(0, b.length - shared),
    deletions: Math.max(0, a.length - shared),
  };
}

function computeActiveStepDurationMs(steps: readonly unknown[]): number {
  let total = 0;
  for (const s of steps) {
    const so = asObj(s);
    const meta = so ? asObj(so.metadata) : null;
    if (!meta) continue;
    const startRaw = asStr(meta.createdAt) ?? asStr(meta.startedAt);
    const endRaw = asStr(meta.completedAt);
    if (!startRaw || !endRaw) continue;
    const startMs = Date.parse(startRaw);
    const endMs = Date.parse(endRaw);
    if (Number.isFinite(startMs) && Number.isFinite(endMs) && endMs >= startMs) {
      total += endMs - startMs;
    }
  }
  return total;
}

function pickLatestBattleModeInfo(trajectory: Record<string, unknown>): Record<string, unknown> | null {
  const list = Array.isArray(trajectory.battleModeInfos)
    ? (trajectory.battleModeInfos as unknown[]).map(asObj).filter((x): x is Record<string, unknown> => Boolean(x))
    : [];
  if (list.length === 0) return null;
  // Prefer the newest still-active battle; otherwise return the latest completed one.
  for (let i = list.length - 1; i >= 0; i--) {
    const item = list[i]!;
    if (normalizeEndType(item.endType) === "UNSPECIFIED") return item;
  }
  return list[list.length - 1] ?? null;
}

export class HubBattleManager {
  private readonly client: HubConnectClient;
  private readonly translator: HubModelTranslator;
  private readonly promptHints = new Map<string, string>();
  private readonly armModelsHint = new Map<string, readonly { conversationId: string; planModel: string; label: string }[]>();

  constructor(client: HubConnectClient, translator: HubModelTranslator) {
    this.client = client;
    this.translator = translator;
  }

  async startBattle(input: StartHubBattleInput, parentCwd: string): Promise<HubBattleState> {
    const prompt = input.prompt.trim();
    if (!prompt) throw new Error("请输入模型对比的提示词");
    if (!Array.isArray(input.models) || input.models.length < 2) {
      throw new Error("至少需要选择 2 个模型进行并行对比");
    }
    if (input.models.length > 4) {
      throw new Error("单次最多支持 4 路模型并行对比");
    }

    const planModels = input.models.map((m) =>
      this.translator.resolvePlanModel(m, input.thinkingLevel),
    );
    const childrenConversationIds = planModels.map(() => crypto.randomUUID());

    const requests = planModels.map((planModel) => ({
      cascadeId: input.sourceConversationId,
      items: [{ text: prompt }],
      cascadeConfig: {
        plannerConfig: {
          planModel,
        },
      },
    }));

    const gitStrategy =
      input.cloneStrategy === "clone"
        ? BATTLE_GIT_CLONE_STRATEGY.CLONE
        : BATTLE_GIT_CLONE_STRATEGY.OVERLAY;

    let raw: Record<string, unknown>;
    try {
      raw = await this.client.startBattleMode({
        request: requests[0]!,
        requests,
        numForks: planModels.length,
        models: planModels,
        childrenConversationIds,
        ...(input.forkAtStepIndex !== undefined ? { forkAtStepIndex: input.forkAtStepIndex } : {}),
        cloneStrategy: { git: gitStrategy },
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      if (/invalid cross-device link/i.test(msg)) {
        throw new Error(
          "当前会话目录与 Hub 隔离目录 (~/.gemini/antigravity-cli/battle-clones) 不在同一挂载文件系统（例如 /tmp 内存盘），Antigravity Hub 无法执行 git clone --local 硬链接隔离；请在主磁盘项目目录的 Hub 会话中发起对比。",
        );
      }
      throw err;
    }

    const returnedIds = Array.isArray(raw.childrenConversationIds)
      ? (raw.childrenConversationIds as unknown[]).map(asStr).filter((s): s is string => Boolean(s))
      : childrenConversationIds;
    const armIds = returnedIds.length > 0 ? returnedIds : childrenConversationIds;

    this.promptHints.set(input.sourceConversationId, prompt);
    this.armModelsHint.set(
      input.sourceConversationId,
      armIds.map((cid, idx) => {
        const pm = planModels[idx] ?? planModels[0]!;
        return {
          conversationId: cid,
          planModel: pm,
          label: this.translator.getLabelForPlanModel(pm) ?? input.models[idx] ?? pm,
        };
      }),
    );

    return this.getBattleState(input.sourceConversationId, parentCwd);
  }

  async getBattleState(sourceConversationId: string, parentCwd: string): Promise<HubBattleState> {
    const parentWorkspaceUri = pathToFileURL(parentCwd).href;
    const rawSource = await this.client.getCascadeTrajectory(sourceConversationId);
    const sourceTr = asObj(rawSource.trajectory) ?? rawSource;
    const info = pickLatestBattleModeInfo(sourceTr);

    if (!info) {
      return {
        active: false,
        battleId: null,
        sourceConversationId,
        parentWorkspaceUri,
        startStepIndex: 0,
        endType: "NONE",
        winningConversationId: null,
        prompt: this.promptHints.get(sourceConversationId) ?? null,
        arms: [],
      };
    }

    const battleId = asStr(info.battleId);
    const endType = normalizeEndType(info.endType);
    const winningConversationId = asStr(info.winningConversationId);
    const startStepIndex = typeof info.startStepIndex === "number" ? info.startStepIndex : 0;
    const childIds = Array.isArray(info.childrenConversationIds)
      ? (info.childrenConversationIds as unknown[]).map(asStr).filter((s): s is string => Boolean(s))
      : [];
    const rawModels = Array.isArray(info.models) ? info.models : [];
    const rawOriginalModels = Array.isArray(info.originalModels) ? info.originalModels : [];
    const rawStatuses = Array.isArray(info.childrenTrajectoryStatuses) ? info.childrenTrajectoryStatuses : [];
    const rawEliminated = Array.isArray(info.eliminated) ? info.eliminated : [];
    const hints = this.armModelsHint.get(sourceConversationId) ?? [];

    let discoveredPrompt = this.promptHints.get(sourceConversationId) ?? null;

    const arms = await Promise.all(
      childIds.map(async (cid, index): Promise<HubBattleArmState> => {
        const eliminated = rawEliminated[index] === true;
        const hint = hints.find((h) => h.conversationId === cid);
        const modelKey =
          asStr(rawModels[index]) ??
          asStr(rawOriginalModels[index]) ??
          hint?.planModel ??
          "";
        let modelLabel =
          (modelKey ? this.translator.getLabelForPlanModel(modelKey) : null) ??
          hint?.label ??
          (modelKey || `模型 ${index + 1}`);

        let armWorkspaceUri: string | null = null;
        let assistantText = "";
        let thinkingText: string | null = null;
        let recentTools: HubBattleArmToolItem[] = [];
        let toolCount = 0;
        let stepCount = 0;
        let durationMs = 0;
        let filesChanged = 0;
        let additions = 0;
        let deletions = 0;
        let error: string | null = null;
        let status: BattleArmStatus = eliminated ? "eliminated" : "idle";

        try {
          const rawArm = await this.client.getCascadeTrajectory(cid);
          const armTr = asObj(rawArm.trajectory) ?? rawArm;
          const armMeta = asObj(armTr.metadata);
          const bmMeta = armMeta ? asObj(armMeta.battleModeMetadata) : null;
          const clonedUris = bmMeta && Array.isArray(bmMeta.clonedWorkspaceUris)
            ? (bmMeta.clonedWorkspaceUris as unknown[]).map(asStr).filter((s): s is string => Boolean(s))
            : [];
          armWorkspaceUri = clonedUris[0] ?? null;
          if (!armWorkspaceUri && armMeta && Array.isArray(armMeta.workspaces)) {
            const firstWs = asObj(armMeta.workspaces[0]);
            armWorkspaceUri = firstWs ? asStr(firstWs.workspaceFolderAbsoluteUri) : null;
          }

          const overrideModel = bmMeta ? asObj(bmMeta.modelInfoOverride) : null;
          const overrideLabel = overrideModel ? asStr(overrideModel.label) : null;
          if (overrideLabel) modelLabel = overrideLabel;

          const rawSteps = Array.isArray(armTr.steps) ? armTr.steps : [];
          stepCount = rawSteps.length;
          durationMs = computeActiveStepDurationMs(rawSteps.slice(startStepIndex));

          const reducer = new HubTrajectoryReducer();
          reducer.loadTrajectory({
            ...armTr,
            status: asStr(armTr.status) ?? asStr(rawStatuses[index]) ?? "CASCADE_RUN_STATUS_IDLE",
          });
          const proj = reducer.projectTurns(`battle-${cid}`);

          // Pick the battle turn (the last turn generated by this arm)
          const settled = proj.settledMessages;
          if (!discoveredPrompt) {
            for (let si = settled.length - 1; si >= 0; si--) {
              if (settled[si]!.role === "user" && settled[si]!.text.trim()) {
                discoveredPrompt = settled[si]!.text.trim();
                break;
              }
            }
          }

          const live = proj.liveStream;
          const lastAssistantSettled = [...settled].reverse().find((m) => m.role === "assistant");
          const activeAssistant =
            live && (live.text || live.thinking || live.toolCalls.length > 0)
              ? {
                  text: live.text,
                  thinking: live.thinking,
                  toolCalls: live.toolCalls,
                }
              : lastAssistantSettled
                ? {
                    text: lastAssistantSettled.text,
                    thinking: lastAssistantSettled.thinking,
                    toolCalls: lastAssistantSettled.toolCalls,
                  }
                : null;

          if (activeAssistant) {
            assistantText = activeAssistant.text;
            thinkingText = activeAssistant.thinking || null;
            toolCount = activeAssistant.toolCalls.length;
            recentTools = activeAssistant.toolCalls.slice(-6).map((tc) => ({
              toolName: tc.toolName,
              summary: tc.argsSummary || tc.toolName,
              status: tc.status === "error" ? "error" : tc.status === "running" ? "running" : "done",
            }));
          }

          const rawRunStatus = (
            asStr(armTr.status) ??
            asStr(rawStatuses[index]) ??
            ""
          ).toUpperCase();
          if (eliminated) {
            status = "eliminated";
          } else if (rawRunStatus.includes("RUNNING") || rawRunStatus.includes("BUSY")) {
            status = "running";
          } else if (rawRunStatus.includes("ERROR") || reducer.lastError) {
            status = "error";
            error = reducer.lastError;
          } else if (assistantText.trim().length > 0 || toolCount > 0 || stepCount > startStepIndex + 1) {
            status = "completed";
          } else {
            status = "idle";
          }

          // Lightweight worktree diff stats (without reading file contents)
          if (armWorkspaceUri && armWorkspaceUri !== parentWorkspaceUri && !eliminated) {
            try {
              const diffRes = await this.client.getBattleWorktreeDiff({
                armWorkspaceUri,
                parentWorkspaceUri,
              });
              const changes = Array.isArray(diffRes.fileChanges) ? diffRes.fileChanges : [];
              filesChanged = changes.length;
              for (const fc of changes) {
                const fco = asObj(fc);
                const stats = fco ? asObj(fco.stats) : null;
                if (stats) {
                  additions += typeof stats.additions === "number" ? stats.additions : 0;
                  deletions += typeof stats.deletions === "number" ? stats.deletions : 0;
                }
              }
            } catch {
              // Worktree may not be materialized yet while starting.
            }
          }
        } catch (err) {
          error = err instanceof Error ? err.message : String(err);
          if (!eliminated) status = "error";
        }

        return {
          conversationId: cid,
          index,
          model: modelKey,
          modelLabel,
          status,
          eliminated,
          armWorkspaceUri,
          assistantText,
          thinkingText,
          recentTools,
          toolCount,
          stepCount,
          durationMs,
          filesChanged,
          additions,
          deletions,
          error,
        };
      }),
    );

    if (discoveredPrompt) this.promptHints.set(sourceConversationId, discoveredPrompt);

    return {
      active: endType === "UNSPECIFIED" && arms.length > 0,
      battleId,
      sourceConversationId,
      parentWorkspaceUri,
      startStepIndex,
      endType,
      winningConversationId,
      prompt: discoveredPrompt,
      arms,
    };
  }

  async getArmWorktreeDiff(
    sourceConversationId: string,
    armId: string,
    parentCwd: string,
  ): Promise<HubBattleWorktreeDiffResult> {
    const parentWorkspaceUri = pathToFileURL(parentCwd).href;
    const rawArm = await this.client.getCascadeTrajectory(armId);
    const armTr = asObj(rawArm.trajectory) ?? rawArm;
    const armMeta = asObj(armTr.metadata);
    const bmMeta = armMeta ? asObj(armMeta.battleModeMetadata) : null;
    const clonedUris = bmMeta && Array.isArray(bmMeta.clonedWorkspaceUris)
      ? (bmMeta.clonedWorkspaceUris as unknown[]).map(asStr).filter((s): s is string => Boolean(s))
      : [];
    let armWorkspaceUri = clonedUris[0] ?? null;
    if (!armWorkspaceUri && armMeta && Array.isArray(armMeta.workspaces)) {
      const firstWs = asObj(armMeta.workspaces[0]);
      armWorkspaceUri = firstWs ? asStr(firstWs.workspaceFolderAbsoluteUri) : null;
    }
    if (!armWorkspaceUri) {
      throw new Error(`找不到对比分支 ${armId.slice(0, 8)} 对应的隔离工作区`);
    }

    const diffRaw = await this.client.getBattleWorktreeDiff({
      armWorkspaceUri,
      parentWorkspaceUri,
    });
    const rawChanges = Array.isArray(diffRaw.fileChanges) ? diffRaw.fileChanges : [];
    const parentDir = path.resolve(parentCwd);
    const armDir = path.resolve(safeUriToPath(armWorkspaceUri));

    const files: HubBattleDiffFile[] = [];
    let totalAdditions = 0;
    let totalDeletions = 0;

    for (const fc of rawChanges) {
      const fco = asObj(fc);
      if (!fco) continue;
      const uri = asStr(fco.uri) ?? "";
      const originalUri = asStr(fco.originalUri) ?? "";
      const operation = normalizeVcsOperation(fco.operation);
      const targetPath = safeUriToPath(uri || originalUri);
      if (!targetPath) continue;

      let displayPath = targetPath;
      if (armDir && targetPath.startsWith(armDir + path.sep)) {
        displayPath = path.relative(armDir, targetPath);
      } else if (targetPath.startsWith(parentDir + path.sep)) {
        displayPath = path.relative(parentDir, targetPath);
      }

      const originalPath = originalUri
        ? safeUriToPath(originalUri)
        : path.join(parentDir, displayPath);
      const modifiedPath = uri ? safeUriToPath(uri) : "";

      const originalContents = operation === "added" ? "" : (readSafeTextFile(originalPath) ?? "");
      const modifiedContents = operation === "deleted" ? "" : (readSafeTextFile(modifiedPath) ?? "");

      const stats = asObj(fco.stats);
      let additions = stats && typeof stats.additions === "number" ? stats.additions : -1;
      let deletions = stats && typeof stats.deletions === "number" ? stats.deletions : -1;
      if (additions < 0 || deletions < 0) {
        const est = estimateLineDelta(originalContents, modifiedContents);
        additions = additions >= 0 ? additions : est.additions;
        deletions = deletions >= 0 ? deletions : est.deletions;
      }

      totalAdditions += additions;
      totalDeletions += deletions;
      files.push({
        uri: uri || originalUri,
        path: displayPath,
        operation,
        additions,
        deletions,
        originalContents,
        modifiedContents,
      });
    }

    files.sort((a, b) => a.path.localeCompare(b.path));
    return {
      stepIndex: 0,
      turnEndIndexExclusive: null,
      armId,
      armWorkspaceUri,
      parentWorkspaceUri,
      totalAdditions,
      totalDeletions,
      files,
    };
  }

  async eliminateArm(
    sourceConversationId: string,
    armId: string,
    parentCwd: string,
  ): Promise<HubBattleState> {
    await this.client.eliminateBattleModeArm({
      sourceConversationId,
      eliminatedConversationId: armId,
    });
    return this.getBattleState(sourceConversationId, parentCwd);
  }

  async endBattle(input: EndHubBattleInput): Promise<{
    readonly ok: true;
    readonly mainConversationId: string;
    readonly winningModel: string | null;
    readonly winningModelLabel: string | null;
  }> {
    const endTypeCode = resolveBattleEndTypeCode(input.endType);
    const mergeStrategyCode =
      input.endType === "kill" || input.endType === "skip"
        ? BATTLE_MERGE_STRATEGY.DISCARD
        : resolveBattleMergeStrategyCode(input.mergeStrategy);

    const raw = await this.client.endBattleMode({
      sourceConversationId: input.sourceConversationId,
      ...(input.winnerConversationId ? { winnerConversationId: input.winnerConversationId } : {}),
      endType: endTypeCode,
      mergeStrategy: mergeStrategyCode,
      forceStopRunning: input.forceStopRunning ?? true,
    });

    const errObj = asObj(raw.error);
    if (errObj) {
      const errType = asStr(errObj.errorType) ?? "";
      const errMsg = asStr(errObj.errorMessage) ?? "";
      if (errMsg || (errType && !errType.includes("UNSPECIFIED"))) {
        throw new Error(errMsg || `结束对比失败 (${errType})`);
      }
    }

    const mainConversationId = asStr(raw.mainConversationId) ?? input.sourceConversationId;
    const winningModel = asStr(raw.winningModel);
    const winningModelLabel = winningModel
      ? this.translator.getLabelForPlanModel(winningModel) ?? winningModel
      : null;

    this.promptHints.delete(input.sourceConversationId);
    this.armModelsHint.delete(input.sourceConversationId);

    return {
      ok: true,
      mainConversationId,
      winningModel,
      winningModelLabel,
    };
  }
}
