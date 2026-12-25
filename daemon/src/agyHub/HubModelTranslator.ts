import type { ThinkingLevel } from "../types.ts";

/**
 * Translates between:
 *  - ACP-style family model IDs (`gemini-4-neon`, `claude-opus-5-5`)
 *  - Hub `clientModelConfigs` modelId slugs (`gemini-4-neon-low`, `claude-opus-5-5-high`)
 *  - Hub plannerConfig `planModel` enum keys (`MODEL_PLACEHOLDER_M534`)
 *
 * Only models present in Hub's `clientModelConfigs` are used for `planModel`
 * because stale enum placeholders (e.g. old MODEL_PLACEHOLDER_M318) cause
 * `unknown model key` runtime errors.
 */

export interface HubModelCatalogEntry {
  /** Hub modelId slug (e.g. "gemini-4-neon-low") — stored on ThreadSummary.modelId. */
  readonly modelId: string;
  /** Human label (e.g. "Gemini Neon (Low)"). */
  readonly name: string;
  /** Valid cascadeConfig.plannerConfig.planModel key. */
  readonly planModel: string;
  /** Family prefix with thinking suffix stripped (e.g. "gemini-4-neon"). */
  readonly family: string;
  /** Thinking suffix extracted from modelId or label, lowercase. */
  readonly thinking: string | null;
  readonly supportsImages: boolean;
}

export const DEFAULT_FALLBACK_PLAN_MODEL = "MODEL_PLACEHOLDER_M537";

const THINKING_SUFFIX_RE = /-(low|minimal|medium|high|xhigh|max)$/i;

function slugifyLabel(label: string): string {
  return label
    .toLowerCase()
    .replace(/\(([^)]+)\)/g, "-$1")
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
}

export class HubModelTranslator {
  private entries: HubModelCatalogEntry[] = [];
  private byPlanModel = new Map<string, HubModelCatalogEntry>();
  private byModelId = new Map<string, HubModelCatalogEntry>();
  private defaultPlanModel: string | null = null;
  getLabelForPlanModel(planModel: string): string | null {
    return this.byPlanModel.get(planModel)?.name ?? null;
  }

  updateFromConfigData(data: Record<string, unknown>): void {
    const rawList = Array.isArray(data.clientModelConfigs)
      ? (data.clientModelConfigs as unknown[])
      : [];
    const next: HubModelCatalogEntry[] = [];
    const byPm = new Map<string, HubModelCatalogEntry>();
    const byId = new Map<string, HubModelCatalogEntry>();

    for (const raw of rawList) {
      if (!raw || typeof raw !== "object") continue;
      const o = raw as Record<string, unknown>;
      const label = typeof o.label === "string" ? o.label : "";
      const explicitModelId = typeof o.modelId === "string" && o.modelId ? o.modelId : null;
      const modelOrAlias =
        o.modelOrAlias && typeof o.modelOrAlias === "object"
          ? (o.modelOrAlias as Record<string, unknown>)
          : null;
      const planModel =
        (modelOrAlias && typeof modelOrAlias.model === "string" && modelOrAlias.model) ||
        (typeof o.model === "string" && o.model) ||
        "";
      const modelId = explicitModelId || slugifyLabel(label);
      if (!planModel || !modelId) continue;

      const suffixMatch = modelId.match(THINKING_SUFFIX_RE);
      const thinking = suffixMatch ? (suffixMatch[1] ?? "").toLowerCase() : null;
      const family = suffixMatch ? modelId.replace(THINKING_SUFFIX_RE, "") : modelId;

      const entry: HubModelCatalogEntry = {
        modelId,
        name: label || modelId,
        planModel,
        family,
        thinking,
        supportsImages: o.supportsImages !== false,
      };
      next.push(entry);
      byPm.set(planModel, entry);
      byId.set(modelId, entry);
    }

    if (next.length > 0) {
      this.entries = next;
      this.byPlanModel = byPm;
      this.byModelId = byId;
    }
  }

  setDefaultPlanModel(planModel: string | null | undefined): void {
    if (planModel && this.byPlanModel.has(planModel)) {
      this.defaultPlanModel = planModel;
    }
  }

  get catalogSize(): number {
    return this.entries.length;
  }

  listModels(): Array<{ modelId: string; name: string; contextWindow?: number }> {
    return this.entries.map((e) => ({
      modelId: e.modelId,
      name: e.name,
      ...(e.supportsImages ? {} : {}),
    }));
  }

  getEntries(): readonly HubModelCatalogEntry[] {
    return this.entries;
  }

  getAvailableThinkingLevels(): readonly ThinkingLevel[] {
    return ["low", "medium", "high", "xhigh"];
  }

  /** Resolve to a valid `planModel` enum string accepted by the hub. */
  resolvePlanModel(
    requestedModelId?: string | null,
    thinkingLevel?: string | null,
  ): string {
    if (requestedModelId) {
      // Direct enum key match.
      if (this.byPlanModel.has(requestedModelId)) return requestedModelId;

      // Exact hub modelId slug match.
      const exact = this.byModelId.get(requestedModelId);
      if (exact) return exact.planModel;

      // Family + thinking suffix composition (e.g. "gemini-4-neon" + "high" -> gemini-4-neon-high).
      const combinedId =
        thinkingLevel && !THINKING_SUFFIX_RE.test(requestedModelId)
          ? `${requestedModelId}-${thinkingLevel}`
          : null;
      if (combinedId) {
        const byCombo = this.byModelId.get(combinedId);
        if (byCombo) return byCombo.planModel;
      }

      // Family match within catalog.
      const byFamily = this.entries.filter(
        (e) => e.family === requestedModelId || e.modelId.startsWith(`${requestedModelId}-`),
      );
      if (byFamily.length > 0) {
        const withThinking = thinkingLevel
          ? byFamily.find((e) => e.thinking === thinkingLevel)
          : undefined;
        return (withThinking ?? byFamily[0]!).planModel;
      }

      // Case-insensitive label / slug fragment match (e.g. "claude-sonnet-5-5").
      const lower = requestedModelId.toLowerCase();
      const fuzzy = this.entries.find((e) =>
        e.modelId.toLowerCase().includes(lower) ||
        slugifyLabel(e.name).includes(lower),
      );
      if (fuzzy) return fuzzy.planModel;
    }

    return (
      this.defaultPlanModel ??
      (this.entries.length > 0 ? this.entries[0]!.planModel : DEFAULT_FALLBACK_PLAN_MODEL)
    );
  }

  /** Canonical hub modelId slug for storage on ThreadSummary. */
  canonicalModelId(
    requestedModelId?: string | null,
    thinkingLevel?: string | null,
  ): string | null {
    const pm = this.resolvePlanModel(requestedModelId, thinkingLevel);
    return this.byPlanModel.get(pm)?.modelId ?? requestedModelId ?? null;
  }
}
