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

const THINKING_ORDER: readonly ThinkingLevel[] = [
  "off",
  "minimal",
  "low",
  "medium",
  "high",
  "xhigh",
  "max",
];
const VALID_THINKING_SET = new Set<string>(THINKING_ORDER);
const THINKING_SUFFIX_RE = /-(off|minimal|low|medium|high|xhigh|max)$/i;

export function clampHubThinkingLevel(
  requested: string | null | undefined,
  available: readonly ThinkingLevel[],
): ThinkingLevel | null {
  if (available.length === 0) return null;
  const normalized = requested?.trim().toLowerCase() ?? "";
  if (normalized && available.includes(normalized as ThinkingLevel)) {
    return normalized as ThinkingLevel;
  }
  const reqIdx = THINKING_ORDER.indexOf(normalized as ThinkingLevel);
  if (reqIdx === -1) {
    return available.includes("medium") ? "medium" : available[0]!;
  }
  for (let i = reqIdx + 1; i < THINKING_ORDER.length; i += 1) {
    const candidate = THINKING_ORDER[i]!;
    if (available.includes(candidate)) return candidate;
  }
  for (let i = reqIdx - 1; i >= 0; i -= 1) {
    const candidate = THINKING_ORDER[i]!;
    if (available.includes(candidate)) return candidate;
  }
  return available[0]!;
}

function inferThinkingLevelsWithoutCatalog(modelId: string | null | undefined): readonly ThinkingLevel[] {
  const normalized = modelId?.trim().toLowerCase() ?? "";
  if (!normalized) return ["low", "medium", "high", "xhigh"];
  if (
    normalized.startsWith("gpt-oss-") ||
    normalized.includes("orchestrator") ||
    /^claude-.*-4(?:-|$)/.test(normalized)
  ) {
    return [];
  }
  if (
    normalized.startsWith("gemini-4-neon") ||
    normalized.startsWith("gemini-helium") ||
    normalized.startsWith("gemini-4-hydrogen")
  ) {
    return ["low", "medium", "high", "xhigh"];
  }
  return ["low", "medium", "high"];
}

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

  getAvailableThinkingLevels(modelId?: string | null): readonly ThinkingLevel[] {
    if (!modelId || !modelId.trim()) {
      return ["low", "medium", "high", "xhigh"];
    }
    if (this.entries.length === 0) {
      return inferThinkingLevelsWithoutCatalog(modelId);
    }
    const family = this.familyModelId(modelId);
    if (!family) return inferThinkingLevelsWithoutCatalog(modelId);
    const levels = new Set<ThinkingLevel>();
    let matchedFamily = false;
    for (const entry of this.entries) {
      if (entry.family === family) {
        matchedFamily = true;
        if (entry.thinking && VALID_THINKING_SET.has(entry.thinking)) {
          levels.add(entry.thinking as ThinkingLevel);
        }
      }
    }
    if (!matchedFamily) {
      return inferThinkingLevelsWithoutCatalog(modelId);
    }
    return THINKING_ORDER.filter((lv) => levels.has(lv));
  }

  /** Returns the base family model ID without thinking suffix (e.g. "gemini-helium-medium" -> "gemini-helium"). */
  familyModelId(requestedModelId?: string | null): string | null {
    const trimmed = requestedModelId?.trim();
    if (!trimmed) return null;
    const byPm = this.byPlanModel.get(trimmed);
    if (byPm) return byPm.family;
    const byId = this.byModelId.get(trimmed);
    if (byId) return byId.family;
    const byFam = this.entries.find((e) => e.family === trimmed);
    if (byFam) return byFam.family;
    const stripped = trimmed.replace(THINKING_SUFFIX_RE, "");
    if (stripped !== trimmed) {
      const strippedFam = this.entries.find((e) => e.family === stripped);
      if (strippedFam) return strippedFam.family;
      if (this.entries.length === 0 && !trimmed.toLowerCase().startsWith("gpt-oss-")) {
        return stripped;
      }
    }
    return trimmed;
  }

  /** Extracts an explicit thinking tier encoded in a Hub slug or planModel enum key, if any. */
  extractThinkingFromModelId(requestedModelId?: string | null): ThinkingLevel | null {
    const trimmed = requestedModelId?.trim();
    if (!trimmed) return null;
    const byPm = this.byPlanModel.get(trimmed);
    if (byPm) {
      return byPm.thinking && VALID_THINKING_SET.has(byPm.thinking)
        ? (byPm.thinking as ThinkingLevel)
        : null;
    }
    const byId = this.byModelId.get(trimmed);
    if (byId) {
      return byId.thinking && VALID_THINKING_SET.has(byId.thinking)
        ? (byId.thinking as ThinkingLevel)
        : null;
    }
    if (this.entries.length === 0 && !trimmed.toLowerCase().startsWith("gpt-oss-")) {
      const m = trimmed.match(THINKING_SUFFIX_RE);
      const raw = m?.[1]?.toLowerCase() ?? "";
      if (raw && VALID_THINKING_SET.has(raw)) return raw as ThinkingLevel;
    }
    return null;
  }

  private resolveFamilyPlanModel(
    family: string,
    thinkingLevel?: string | null,
  ): string | null {
    const byFamily = this.entries.filter((e) => e.family === family);
    if (byFamily.length === 0) return null;
    const supported = THINKING_ORDER.filter((lv) =>
      byFamily.some((e) => e.thinking === lv),
    );
    if (supported.length > 0 && thinkingLevel) {
      const clamped = clampHubThinkingLevel(thinkingLevel, supported);
      if (clamped) {
        const matched = byFamily.find((e) => e.thinking === clamped);
        if (matched) return matched.planModel;
      }
    }
    const medium = byFamily.find((e) => e.thinking === "medium");
    return (medium ?? byFamily[0]!).planModel;
  }

  /** Resolve to a valid `planModel` enum string accepted by the hub. */
  resolvePlanModel(
    requestedModelId?: string | null,
    thinkingLevel?: string | null,
  ): string {
    const normalizedThinking = thinkingLevel?.trim().toLowerCase() || null;

    if (requestedModelId) {
      const trimmed = requestedModelId.trim();

      // Direct enum key match: honor explicit thinkingLevel override when the family has thinking tiers.
      const byPm = this.byPlanModel.get(trimmed);
      if (byPm) {
        if (normalizedThinking && byPm.thinking !== null) {
          const overridden = this.resolveFamilyPlanModel(byPm.family, normalizedThinking);
          if (overridden) return overridden;
        }
        return trimmed;
      }

      // Exact hub modelId slug match: when no explicit thinkingLevel is given, return the exact slug;
      // when an explicit thinkingLevel IS provided (e.g. legacy suffixed thread.modelId="gemini-helium-medium"
      // with thinkingLevel="high"), override the family's thinking tier so thinking switches take effect.
      const exact = this.byModelId.get(trimmed);
      if (exact) {
        if (normalizedThinking && exact.thinking !== null) {
          const overridden = this.resolveFamilyPlanModel(exact.family, normalizedThinking);
          if (overridden) return overridden;
        }
        return exact.planModel;
      }

      // Family + thinking suffix composition (e.g. "gemini-4-neon" + "high" -> gemini-4-neon-high).
      const familyBase = trimmed.replace(THINKING_SUFFIX_RE, "");
      const fromFamily = this.resolveFamilyPlanModel(
        familyBase,
        normalizedThinking ?? (THINKING_SUFFIX_RE.exec(trimmed)?.[1]?.toLowerCase() || null),
      );
      if (fromFamily) return fromFamily;

      // Prefix family match within catalog.
      const byPrefix = this.entries.filter((e) => e.modelId.startsWith(`${trimmed}-`));
      if (byPrefix.length > 0) {
        const overridden = this.resolveFamilyPlanModel(byPrefix[0]!.family, normalizedThinking);
        if (overridden) return overridden;
      }

      // Case-insensitive label / slug fragment match (e.g. "claude-sonnet-5-5").
      const lower = trimmed.toLowerCase();
      const fuzzy = this.entries.find((e) =>
        e.modelId.toLowerCase().includes(lower) ||
        slugifyLabel(e.name).includes(lower),
      );
      if (fuzzy) {
        if (normalizedThinking && fuzzy.thinking !== null) {
          const overridden = this.resolveFamilyPlanModel(fuzzy.family, normalizedThinking);
          if (overridden) return overridden;
        }
        return fuzzy.planModel;
      }
    }

    const fallbackPlanModel =
      this.defaultPlanModel ??
      (this.entries.length > 0 ? this.entries[0]!.planModel : DEFAULT_FALLBACK_PLAN_MODEL);
    if (normalizedThinking) {
      const fallbackEntry = this.byPlanModel.get(fallbackPlanModel);
      if (fallbackEntry && fallbackEntry.thinking !== null) {
        const overridden = this.resolveFamilyPlanModel(fallbackEntry.family, normalizedThinking);
        if (overridden) return overridden;
      }
    }
    return fallbackPlanModel;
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
