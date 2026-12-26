import type { KeyCodeDatabase } from "../db.ts";
import type { HubModelCatalogEntry, HubModelTranslator } from "./HubModelTranslator.ts";

/**
 * Antigravity Hub Orchestrator (Plan + Execute dual-model) configuration.
 *
 * Ports Hub Web's exact Orchestrator model selection logic (`bHc`, `fV`, `XGc`,
 * `tIc`, `fSb`, `gSb`, `hSb` in `main.js`):
 *  - Role lists come from `GetUserStatus.userStatus.cascadeModelConfigData.orchestratorModelRoles`
 *    with fallback to `GetMendelFlags` key `"orchestrator-model-roles"`.
 *  - When an Orchestrator model (`gemini-pro-orchestrator*` / `gemini-pro-coordinator`)
 *    is active and `mode === "custom"`, `SendUserCascadeMessage` carries:
 *      * `cascadeConfig.plannerConfig.planModel = <planner>`
 *      * `cascadeConfig.plannerConfig.planExecuteConfig.executionModel = <executor>`
 *      * `customAgentSpec.builtinAgent.defaultAgent = { isInteractive: true, surface: 3, planExecute: true }`
 */

export const HUB_ORCHESTRATOR_SETTINGS_META_KEY = "agy_hub_orchestrator_settings_v1";

/** AgentSurface.HUB enum value from `cortex.proto`. */
export const HUB_AGENT_SURFACE_ENUM = 3;

export type HubOrchestratorMode = "default" | "custom";

export interface HubOrchestratorSettings {
  readonly mode: HubOrchestratorMode;
  readonly plannerModelId: string | null;
  readonly executorModelId: string | null;
}

export interface HubOrchestratorRoles {
  readonly orchestrators: readonly string[];
  readonly executors: readonly string[];
  readonly featureEnabled: boolean;
}

export interface HubOrchestratorModelCandidate {
  readonly modelId: string;
  readonly name: string;
  readonly planModel: string;
  readonly family: string;
  readonly thinking: string | null;
}

export interface HubOrchestratorModelOption {
  readonly modelId: string;
  readonly name: string;
  readonly planModel: string;
}

export interface HubOrchestratorSettingsState {
  readonly hubConnected: boolean;
  readonly enabled: boolean;
  readonly settings: HubOrchestratorSettings;
  readonly defaultPlannerModelId: string | null;
  readonly defaultExecutorModelId: string | null;
  readonly effectivePlannerModelId: string | null;
  readonly effectivePlannerLabel: string | null;
  readonly effectiveExecutorModelId: string | null;
  readonly effectiveExecutorLabel: string | null;
  readonly plannerCandidates: readonly HubOrchestratorModelCandidate[];
  readonly executorCandidates: readonly HubOrchestratorModelCandidate[];
  readonly orchestratorModels: readonly HubOrchestratorModelOption[];
}

export interface HubOrchestratorDispatchConfig {
  readonly isOrchestrator: boolean;
  readonly planModel: string;
  readonly executionModel: string | null;
  readonly customAgentSpec: Record<string, unknown> | null;
}

const EFFORT_SUFFIX_RE = /-(none|low|medium|high|xhigh|max)(?:-effort)?$/i;
const EFFORT_RANK = ["none", "low", "medium", "high", "xhigh", "max"];

const FALLBACK_ORCHESTRATOR_ROLES: HubOrchestratorRoles = {
  orchestrators: ["gemini-4-neon", "gemini-4-carbon", "gemini-4-argon", "claude-opus-5-5"],
  executors: ["gemini-helium", "gemini-4-hydrogen", "gemini-4-neon", "claude-sonnet-5-5"],
  featureEnabled: true,
};

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

function asStringArray(v: unknown): string[] {
  if (!Array.isArray(v)) return [];
  return v.filter((x): x is string => typeof x === "string" && x.trim().length > 0).map((s) => s.trim());
}

/** Matches Hub Web's `dV(modelId)` check for Orchestrator model rows. */
export function isOrchestratorModelId(modelId: string | null | undefined): boolean {
  if (!modelId) return false;
  const clean = modelId.trim().toLowerCase();
  return (
    clean === "gemini-pro-coordinator" ||
    clean === "gemini-pro-orchestrator" ||
    clean.startsWith("gemini-pro-orchestrator-") ||
    clean.startsWith("orchestrator-")
  );
}

/** Strips effort suffix to match Hub Web `TGc` family names. */
export function stripEffortSuffix(modelId: string): string {
  return modelId.trim().replace(EFFORT_SUFFIX_RE, "");
}

function extractEffort(entry: HubModelCatalogEntry): string {
  const m = EFFORT_SUFFIX_RE.exec(entry.modelId);
  return (m?.[1] ?? entry.thinking ?? "").toLowerCase();
}

/**
 * Extracts `orchestratorModelRoles` from `GetUserStatus` or `GetMendelFlags`
 * (`orchestrator-model-roles` + `enable-orchestrator-model-selection`).
 */
export function parseOrchestratorRoles(
  userStatusRaw?: Record<string, unknown> | null,
  mendelFlagsRaw?: Record<string, unknown> | null,
): HubOrchestratorRoles {
  const us = asObj(userStatusRaw?.userStatus) ?? asObj(userStatusRaw);
  const cmcd = asObj(us?.cascadeModelConfigData);
  const directRoles = asObj(cmcd?.orchestratorModelRoles);

  let featureEnabled = true;
  let mendelRoles: { orchestrators: string[]; executors: string[] } | null = null;

  const expConfig = asObj(mendelFlagsRaw?.experimentConfig);
  const experiments = Array.isArray(expConfig?.experiments) ? expConfig.experiments : [];
  for (const rawExp of experiments) {
    const exp = asObj(rawExp);
    if (!exp) continue;
    const key = asStr(exp.keyString);
    if (!key) continue;
    if (key === "enable-orchestrator-model-selection") {
      featureEnabled = exp.disabled !== true;
    } else if (key === "orchestrator-model-roles" && exp.disabled !== true) {
      const jsonStr = asStr(exp.string) ?? asStr(asObj(exp.payload)?.value);
      if (jsonStr) {
        try {
          const parsed = JSON.parse(jsonStr) as Record<string, unknown>;
          const orchestrators = asStringArray(parsed.orchestrators);
          const executors = asStringArray(parsed.executors);
          if (orchestrators.length > 0 && executors.length > 0) {
            mendelRoles = { orchestrators, executors };
          }
        } catch {
          // Ignore malformed JSON string.
        }
      }
    }
  }

  if (directRoles) {
    const orchestrators = asStringArray(directRoles.orchestrators);
    const executors = asStringArray(directRoles.executors);
    if (orchestrators.length > 0 && executors.length > 0) {
      return { orchestrators, executors, featureEnabled };
    }
  }

  if (mendelRoles) {
    return {
      orchestrators: mendelRoles.orchestrators,
      executors: mendelRoles.executors,
      featureEnabled,
    };
  }

  return { ...FALLBACK_ORCHESTRATOR_ROLES, featureEnabled };
}

/**
 * Mirrors Hub Web's `fV` + `XGc`:
 *  - Filters catalog entries into planner (`orchestrators`) and executor (`executors`) candidates.
 *  - Picks default candidate by first matching role family preferring `high` effort.
 */
export function buildOrchestratorCandidates(
  entries: readonly HubModelCatalogEntry[],
  roles: HubOrchestratorRoles,
): {
  readonly orchestratorModels: HubOrchestratorModelOption[];
  readonly plannerCandidates: HubOrchestratorModelCandidate[];
  readonly executorCandidates: HubOrchestratorModelCandidate[];
  readonly defaultPlanner: HubOrchestratorModelCandidate | null;
  readonly defaultExecutor: HubOrchestratorModelCandidate | null;
} {
  const orchestratorModels: HubOrchestratorModelOption[] = [];
  for (const e of entries) {
    if (isOrchestratorModelId(e.modelId)) {
      orchestratorModels.push({ modelId: e.modelId, name: e.name, planModel: e.planModel });
    }
  }

  const filterRole = (familyOrder: readonly string[]): HubOrchestratorModelCandidate[] => {
    const allowed = new Set(familyOrder.map((f) => f.toLowerCase()));
    const familyRank = new Map<string, number>();
    familyOrder.forEach((f, idx) => familyRank.set(f.toLowerCase(), idx));

    const matched = entries
      .filter((e) => !isOrchestratorModelId(e.modelId) && allowed.has(stripEffortSuffix(e.modelId).toLowerCase()))
      .map((e): HubOrchestratorModelCandidate => ({
        modelId: e.modelId,
        name: e.name,
        planModel: e.planModel,
        family: stripEffortSuffix(e.modelId),
        thinking: e.thinking,
      }));

    matched.sort((a, b) => {
      const ra = familyRank.get(a.family.toLowerCase()) ?? 999;
      const rb = familyRank.get(b.family.toLowerCase()) ?? 999;
      if (ra !== rb) return ra - rb;
      // Within a family, sort high -> xhigh -> medium -> low for intuitive scanning
      const effortOrder = ["high", "xhigh", "medium", "low", "none", ""];
      const ea = effortOrder.indexOf((a.thinking ?? "").toLowerCase());
      const eb = effortOrder.indexOf((b.thinking ?? "").toLowerCase());
      return (ea === -1 ? 99 : ea) - (eb === -1 ? 99 : eb);
    });
    return matched;
  };

  const pickDefault = (
    candidates: readonly HubOrchestratorModelCandidate[],
    familyOrder: readonly string[],
  ): HubOrchestratorModelCandidate | null => {
    for (const fam of familyOrder) {
      const famMatches = candidates.filter((c) => c.family.toLowerCase() === fam.toLowerCase());
      if (famMatches.length === 0) continue;
      const high = famMatches.find((c) => (c.thinking ?? "").toLowerCase() === "high");
      if (high) return high;
      return famMatches.reduce((best, cur) => {
        const bestRank = EFFORT_RANK.indexOf((best.thinking ?? "").toLowerCase());
        const curRank = EFFORT_RANK.indexOf((cur.thinking ?? "").toLowerCase());
        return curRank > bestRank ? cur : best;
      });
    }
    return candidates[0] ?? null;
  };

  const plannerCandidates = filterRole(roles.orchestrators);
  const executorCandidates = filterRole(roles.executors);
  const defaultPlanner = pickDefault(plannerCandidates, roles.orchestrators);
  const defaultExecutor = pickDefault(executorCandidates, roles.executors);

  return {
    orchestratorModels,
    plannerCandidates,
    executorCandidates,
    defaultPlanner,
    defaultExecutor,
  };
}

export function loadHubOrchestratorSettings(db: KeyCodeDatabase): HubOrchestratorSettings {
  const raw = db.getMeta(HUB_ORCHESTRATOR_SETTINGS_META_KEY);
  if (!raw) {
    return { mode: "default", plannerModelId: null, executorModelId: null };
  }
  try {
    const parsed = JSON.parse(raw) as Record<string, unknown>;
    const mode: HubOrchestratorMode = parsed.mode === "custom" ? "custom" : "default";
    const plannerModelId = asStr(parsed.plannerModelId);
    const executorModelId = asStr(parsed.executorModelId);
    return { mode, plannerModelId, executorModelId };
  } catch {
    return { mode: "default", plannerModelId: null, executorModelId: null };
  }
}

export function saveHubOrchestratorSettings(
  db: KeyCodeDatabase,
  patch: {
    readonly mode?: string | null;
    readonly plannerModelId?: string | null;
    readonly executorModelId?: string | null;
  },
): HubOrchestratorSettings {
  const prev = loadHubOrchestratorSettings(db);
  const nextMode: HubOrchestratorMode =
    patch.mode === "custom" ? "custom" : patch.mode === "default" ? "default" : prev.mode;
  const next: HubOrchestratorSettings = {
    mode: nextMode,
    plannerModelId:
      patch.plannerModelId !== undefined
        ? (patch.plannerModelId?.trim() || null)
        : prev.plannerModelId,
    executorModelId:
      patch.executorModelId !== undefined
        ? (patch.executorModelId?.trim() || null)
        : prev.executorModelId,
  };
  db.setMeta(HUB_ORCHESTRATOR_SETTINGS_META_KEY, JSON.stringify(next));
  return next;
}

/**
 * Resolves `planModel`, optional `planExecuteConfig.executionModel`, and
 * `customAgentSpec` for a Hub `SendUserCascadeMessage` request (matching Hub Web
 * `tIc` + `fSb` + `gSb` + `hSb`).
 */
export function resolveOrchestratorDispatch(opts: {
  readonly requestedModelId: string | null | undefined;
  readonly thinkingLevel: string | null | undefined;
  readonly translator: HubModelTranslator;
  readonly settings: HubOrchestratorSettings;
  readonly defaultPlannerModelId?: string | null;
  readonly defaultExecutorModelId?: string | null;
}): HubOrchestratorDispatchConfig {
  const canonicalId =
    opts.translator.canonicalModelId(opts.requestedModelId, opts.thinkingLevel) ??
    opts.requestedModelId ??
    null;
  const basePlanModel = opts.translator.resolvePlanModel(opts.requestedModelId, opts.thinkingLevel);

  if (!isOrchestratorModelId(canonicalId) && !isOrchestratorModelId(opts.requestedModelId)) {
    return {
      isOrchestrator: false,
      planModel: basePlanModel,
      executionModel: null,
      customAgentSpec: null,
    };
  }

  if (opts.settings.mode !== "custom") {
    return {
      isOrchestrator: true,
      planModel: basePlanModel,
      executionModel: null,
      customAgentSpec: null,
    };
  }

  const plannerId = opts.settings.plannerModelId ?? opts.defaultPlannerModelId ?? null;
  const executorId = opts.settings.executorModelId ?? opts.defaultExecutorModelId ?? null;
  if (!plannerId && !executorId) {
    return {
      isOrchestrator: true,
      planModel: basePlanModel,
      executionModel: null,
      customAgentSpec: null,
    };
  }

  const plannerPlanModel = plannerId
    ? opts.translator.resolvePlanModel(plannerId, null)
    : basePlanModel;
  const executorPlanModel = executorId
    ? opts.translator.resolvePlanModel(executorId, null)
    : null;

  // Match Hub Web `tIc`: when planner === executor, run single-model without planExecuteConfig.
  if (!executorPlanModel || executorPlanModel === plannerPlanModel) {
    return {
      isOrchestrator: true,
      planModel: plannerPlanModel,
      executionModel: null,
      customAgentSpec: null,
    };
  }

  return {
    isOrchestrator: true,
    planModel: plannerPlanModel,
    executionModel: executorPlanModel,
    customAgentSpec: {
      builtinAgent: {
        defaultAgent: {
          isInteractive: true,
          surface: HUB_AGENT_SURFACE_ENUM,
          planExecute: true,
        },
      },
    },
  };
}

export function buildOrchestratorSettingsState(opts: {
  readonly hubConnected: boolean;
  readonly entries: readonly HubModelCatalogEntry[];
  readonly roles: HubOrchestratorRoles;
  readonly settings: HubOrchestratorSettings;
}): HubOrchestratorSettingsState {
  const {
    orchestratorModels,
    plannerCandidates,
    executorCandidates,
    defaultPlanner,
    defaultExecutor,
  } = buildOrchestratorCandidates(opts.entries, opts.roles);

  const validPlanner = opts.settings.plannerModelId
    ? plannerCandidates.find((c) => c.modelId === opts.settings.plannerModelId) ?? null
    : null;
  const validExecutor = opts.settings.executorModelId
    ? executorCandidates.find((c) => c.modelId === opts.settings.executorModelId) ?? null
    : null;

  const effectivePlanner = validPlanner ?? defaultPlanner;
  const effectiveExecutor = validExecutor ?? defaultExecutor;

  return {
    hubConnected: opts.hubConnected,
    enabled:
      opts.hubConnected &&
      opts.roles.featureEnabled &&
      orchestratorModels.length > 0 &&
      plannerCandidates.length > 0 &&
      executorCandidates.length > 0,
    settings: opts.settings,
    defaultPlannerModelId: defaultPlanner?.modelId ?? null,
    defaultExecutorModelId: defaultExecutor?.modelId ?? null,
    effectivePlannerModelId: effectivePlanner?.modelId ?? null,
    effectivePlannerLabel: effectivePlanner?.name ?? null,
    effectiveExecutorModelId: effectiveExecutor?.modelId ?? null,
    effectiveExecutorLabel: effectiveExecutor?.name ?? null,
    plannerCandidates,
    executorCandidates,
    orchestratorModels,
  };
}
