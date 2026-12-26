import assert from "node:assert/strict";
import test from "node:test";
import { HubModelTranslator, clampHubThinkingLevel } from "./HubModelTranslator.ts";

test("HubModelTranslator maps family ids, slugs and thinking levels to valid planModel enums", () => {
  const tr = new HubModelTranslator();
  tr.updateFromConfigData({
    clientModelConfigs: [
      { modelId: "gemini-4-neon-high", label: "Gemini Neon (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M532" } },
      { modelId: "gemini-4-neon-medium", label: "Gemini Neon (Medium)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M533" } },
      { modelId: "gemini-4-neon-low", label: "Gemini Neon (Low)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M534" } },
      { modelId: "gemini-helium-low", label: "Gemini Helium (Low)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M558" } },
      { modelId: "gemini-helium-medium", label: "Gemini Helium (Medium)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M557" } },
      { modelId: "gemini-helium-high", label: "Gemini Helium (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M556" } },
      { modelId: "gemini-helium-xhigh", label: "Gemini Helium (XHigh)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M559" } },
      { modelId: "claude-opus-5-5-low", label: "Claude Opus 5.5 (Low)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M400" } },
      { modelId: "claude-opus-5-5-medium", label: "Claude Opus 5.5 (Medium)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M401" } },
      { modelId: "claude-opus-5-5-high", label: "Claude Opus 5.5 (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M402" } },
      { modelId: "gemini-pro-orchestrator-neon", label: "Orchestrator (Neon)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M537" } },
    ],
  });
  tr.setDefaultPlanModel("MODEL_PLACEHOLDER_M537");

  assert.equal(tr.catalogSize, 11);
  // Exact slug match when no explicit thinkingLevel override is supplied
  assert.equal(tr.resolvePlanModel("gemini-4-neon-low"), "MODEL_PLACEHOLDER_M534");
  assert.equal(tr.resolvePlanModel("claude-opus-5-5-high"), "MODEL_PLACEHOLDER_M402");
  // Family + thinkingLevel
  assert.equal(tr.resolvePlanModel("gemini-4-neon", "high"), "MODEL_PLACEHOLDER_M532");
  assert.equal(tr.resolvePlanModel("gemini-4-neon", "low"), "MODEL_PLACEHOLDER_M534");
  assert.equal(tr.resolvePlanModel("gemini-helium", "xhigh"), "MODEL_PLACEHOLDER_M559");
  // Legacy suffixed modelId + explicit thinkingLevel MUST override the stale suffix!
  assert.equal(tr.resolvePlanModel("gemini-helium-medium", "high"), "MODEL_PLACEHOLDER_M556");
  assert.equal(tr.resolvePlanModel("gemini-helium-medium", "xhigh"), "MODEL_PLACEHOLDER_M559");
  assert.equal(tr.resolvePlanModel("gemini-helium-xhigh", "low"), "MODEL_PLACEHOLDER_M558");
  assert.equal(tr.canonicalModelId("gemini-helium-medium", "high"), "gemini-helium-high");
  // Unsupported thinking tier clamps to nearest supported level in that family (NOT arbitrary first entry)
  assert.equal(tr.resolvePlanModel("claude-opus-5-5", "xhigh"), "MODEL_PLACEHOLDER_M402");
  assert.equal(tr.resolvePlanModel("claude-opus-5-5-medium", "xhigh"), "MODEL_PLACEHOLDER_M402");
  // Orchestrator models ignore thinkingLevel override and expose no thinking tiers
  assert.equal(tr.resolvePlanModel("gemini-pro-orchestrator-neon", "xhigh"), "MODEL_PLACEHOLDER_M537");
  assert.deepEqual(tr.getAvailableThinkingLevels("gemini-pro-orchestrator-neon"), []);
  // Per-model available thinking levels match actual Hub catalog variants
  assert.deepEqual(tr.getAvailableThinkingLevels("gemini-helium"), ["low", "medium", "high", "xhigh"]);
  assert.deepEqual(tr.getAvailableThinkingLevels("gemini-helium-medium"), ["low", "medium", "high", "xhigh"]);
  assert.deepEqual(tr.getAvailableThinkingLevels("claude-opus-5-5"), ["low", "medium", "high"]);
  // Family & thinking extraction
  assert.equal(tr.familyModelId("gemini-helium-medium"), "gemini-helium");
  assert.equal(tr.familyModelId("MODEL_PLACEHOLDER_M559"), "gemini-helium");
  assert.equal(tr.extractThinkingFromModelId("gemini-helium-xhigh"), "xhigh");
  assert.equal(tr.extractThinkingFromModelId("MODEL_PLACEHOLDER_M557"), "medium");
  assert.equal(tr.extractThinkingFromModelId("gemini-helium"), null);
  assert.equal(tr.extractThinkingFromModelId("gemini-pro-orchestrator-neon"), null);
  assert.equal(clampHubThinkingLevel("xhigh", ["low", "medium", "high"]), "high");
  assert.equal(clampHubThinkingLevel("off", ["low", "medium", "high"]), "low");
  // Direct enum pass-through when no thinkingLevel supplied
  assert.equal(tr.resolvePlanModel("MODEL_PLACEHOLDER_M533"), "MODEL_PLACEHOLDER_M533");
  // Stale invalid placeholder like M318 must NOT be emitted — falls back to default
  assert.equal(tr.resolvePlanModel("MODEL_PLACEHOLDER_M318"), "MODEL_PLACEHOLDER_M537");
  // Unknown model falls back safely to default (never stale M318)
  assert.notEqual(tr.resolvePlanModel("gemini-3.8-flash"), "MODEL_PLACEHOLDER_M318");
  assert.equal(tr.resolvePlanModel(null, "medium"), "MODEL_PLACEHOLDER_M537");

  // When defaultPlanModel itself belongs to a thinking family (not Orchestrator), null requestedModelId still honors thinkingLevel!
  tr.setDefaultPlanModel("MODEL_PLACEHOLDER_M532"); // gemini-4-neon-high
  assert.equal(tr.resolvePlanModel(null, "low"), "MODEL_PLACEHOLDER_M534");
  assert.equal(tr.resolvePlanModel(null, "medium"), "MODEL_PLACEHOLDER_M533");
  assert.equal(tr.resolvePlanModel(null, "high"), "MODEL_PLACEHOLDER_M532");
});
