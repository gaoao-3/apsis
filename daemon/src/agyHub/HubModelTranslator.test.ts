import assert from "node:assert/strict";
import test from "node:test";
import { HubModelTranslator } from "./HubModelTranslator.ts";

test("HubModelTranslator maps family ids, slugs and thinking levels to valid planModel enums", () => {
  const tr = new HubModelTranslator();
  tr.updateFromConfigData({
    clientModelConfigs: [
      { modelId: "gemini-4-neon-high", label: "Gemini Neon (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M532" } },
      { modelId: "gemini-4-neon-medium", label: "Gemini Neon (Medium)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M533" } },
      { modelId: "gemini-4-neon-low", label: "Gemini Neon (Low)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M534" } },
      { modelId: "claude-opus-5-5-high", label: "Claude Opus 5.5 (High)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M402" } },
      { modelId: "gemini-pro-orchestrator-neon", label: "Orchestrator (Neon)", modelOrAlias: { model: "MODEL_PLACEHOLDER_M537" } },
    ],
  });
  tr.setDefaultPlanModel("MODEL_PLACEHOLDER_M537");

  assert.equal(tr.catalogSize, 5);
  // Exact slug match
  assert.equal(tr.resolvePlanModel("gemini-4-neon-low"), "MODEL_PLACEHOLDER_M534");
  // Family + thinkingLevel
  assert.equal(tr.resolvePlanModel("gemini-4-neon", "high"), "MODEL_PLACEHOLDER_M532");
  assert.equal(tr.resolvePlanModel("gemini-4-neon", "low"), "MODEL_PLACEHOLDER_M534");
  // Family with suffix already present
  assert.equal(tr.resolvePlanModel("claude-opus-5-5-high"), "MODEL_PLACEHOLDER_M402");
  // Direct enum pass-through
  assert.equal(tr.resolvePlanModel("MODEL_PLACEHOLDER_M533"), "MODEL_PLACEHOLDER_M533");
  // Stale invalid placeholder like M318 must NOT be emitted — falls back to default
  assert.equal(tr.resolvePlanModel("MODEL_PLACEHOLDER_M318"), "MODEL_PLACEHOLDER_M537");
  // Unknown model falls back safely to default (never stale M318)
  assert.notEqual(tr.resolvePlanModel("gemini-3.8-flash"), "MODEL_PLACEHOLDER_M318");
  assert.equal(tr.resolvePlanModel(null, "medium"), "MODEL_PLACEHOLDER_M537");
});
