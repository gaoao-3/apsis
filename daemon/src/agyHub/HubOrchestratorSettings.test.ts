import assert from "node:assert/strict";
import test from "node:test";

import { HubModelTranslator } from "./HubModelTranslator.ts";
import {
  HUB_AGENT_SURFACE_ENUM,
  buildOrchestratorCandidates,
  buildOrchestratorSettingsState,
  isOrchestratorModelId,
  parseOrchestratorRoles,
  resolveOrchestratorDispatch,
} from "./HubOrchestratorSettings.ts";

function makeTranslator(): HubModelTranslator {
  const tr = new HubModelTranslator();
  tr.updateFromConfigData({
    clientModelConfigs: [
      { label: "Gemini Neon (High)", modelId: "gemini-4-neon-high", modelOrAlias: { model: "MODEL_PLACEHOLDER_M10" } },
      { label: "Gemini Neon (Medium)", modelId: "gemini-4-neon-medium", modelOrAlias: { model: "MODEL_PLACEHOLDER_M11" } },
      { label: "Gemini Helium (High)", modelId: "gemini-helium-high", modelOrAlias: { model: "MODEL_PLACEHOLDER_M20" } },
      { label: "Gemini Helium (Low)", modelId: "gemini-helium-low", modelOrAlias: { model: "MODEL_PLACEHOLDER_M21" } },
      { label: "Claude Opus 5.5 (High)", modelId: "claude-opus-5-5-high", modelOrAlias: { model: "MODEL_PLACEHOLDER_M30" } },
      { label: "Claude Sonnet 5.5 (High)", modelId: "claude-sonnet-5-5-high", modelOrAlias: { model: "MODEL_PLACEHOLDER_M40" } },
      { label: "Orchestrator (Neon)", modelId: "gemini-pro-orchestrator-neon", modelOrAlias: { model: "MODEL_PLACEHOLDER_M537" } },
      { label: "Orchestrator (Carbon)", modelId: "gemini-pro-orchestrator", modelOrAlias: { model: "MODEL_PLACEHOLDER_M667" } },
    ],
  });
  return tr;
}

test("parseOrchestratorRoles reads Mendel orchestrator-model-roles & feature flag", () => {
  const roles = parseOrchestratorRoles(null, {
    experimentConfig: {
      experiments: [
        { keyString: "enable-orchestrator-model-selection" },
        {
          keyString: "orchestrator-model-roles",
          string: JSON.stringify({
            orchestrators: ["gemini-4-neon", "claude-opus-5-5"],
            executors: ["gemini-helium", "claude-sonnet-5-5"],
          }),
        },
      ],
    },
  });
  assert.equal(roles.featureEnabled, true);
  assert.deepEqual(roles.orchestrators, ["gemini-4-neon", "claude-opus-5-5"]);
  assert.deepEqual(roles.executors, ["gemini-helium", "claude-sonnet-5-5"]);
});

test("buildOrchestratorCandidates filters planner/executor candidates and prefers high default", () => {
  const tr = makeTranslator();
  const roles = parseOrchestratorRoles(null, {
    experimentConfig: {
      experiments: [
        {
          keyString: "orchestrator-model-roles",
          string: JSON.stringify({
            orchestrators: ["gemini-4-neon", "claude-opus-5-5"],
            executors: ["gemini-helium", "claude-sonnet-5-5"],
          }),
        },
      ],
    },
  });

  const built = buildOrchestratorCandidates(tr.getEntries(), roles);
  assert.equal(built.orchestratorModels.length, 2);
  assert.equal(built.defaultPlanner?.modelId, "gemini-4-neon-high");
  assert.equal(built.defaultExecutor?.modelId, "gemini-helium-high");
  assert.equal(built.plannerCandidates.some((c) => c.modelId === "claude-opus-5-5-high"), true);
  assert.equal(built.plannerCandidates.some((c) => c.modelId === "gemini-helium-high"), false);
  assert.equal(built.executorCandidates.some((c) => c.modelId === "claude-sonnet-5-5-high"), true);

  const state = buildOrchestratorSettingsState({
    hubConnected: true,
    entries: tr.getEntries(),
    roles,
    settings: { mode: "custom", plannerModelId: "claude-opus-5-5-high", executorModelId: "gemini-helium-high" },
  });
  assert.equal(state.enabled, true);
  assert.equal(state.effectivePlannerLabel, "Claude Opus 5.5 (High)");
  assert.equal(state.effectiveExecutorLabel, "Gemini Helium (High)");
});

test("resolveOrchestratorDispatch builds planExecuteConfig + customAgentSpec only in custom dual-model mode", () => {
  const tr = makeTranslator();
  assert.equal(isOrchestratorModelId("gemini-pro-orchestrator-neon"), true);
  assert.equal(isOrchestratorModelId("gemini-pro-orchestrator"), true);
  assert.equal(isOrchestratorModelId("gemini-4-neon-high"), false);

  // 1. Non-orchestrator model ignores orchestrator settings
  const nonOrch = resolveOrchestratorDispatch({
    requestedModelId: "gemini-4-neon-high",
    thinkingLevel: "high",
    translator: tr,
    settings: { mode: "custom", plannerModelId: "claude-opus-5-5-high", executorModelId: "gemini-helium-high" },
  });
  assert.equal(nonOrch.isOrchestrator, false);
  assert.equal(nonOrch.planModel, "MODEL_PLACEHOLDER_M10");
  assert.equal(nonOrch.executionModel, null);
  assert.equal(nonOrch.customAgentSpec, null);

  // 2. Orchestrator in server default mode uses the Orchestrator row's own planModel
  const serverDef = resolveOrchestratorDispatch({
    requestedModelId: "gemini-pro-orchestrator-neon",
    thinkingLevel: null,
    translator: tr,
    settings: { mode: "default", plannerModelId: "claude-opus-5-5-high", executorModelId: "gemini-helium-high" },
  });
  assert.equal(serverDef.isOrchestrator, true);
  assert.equal(serverDef.planModel, "MODEL_PLACEHOLDER_M537");
  assert.equal(serverDef.executionModel, null);
  assert.equal(serverDef.customAgentSpec, null);

  // 3. Orchestrator in custom dual-model mode emits planModel + executionModel + customAgentSpec(planExecute=true)
  const customDual = resolveOrchestratorDispatch({
    requestedModelId: "gemini-pro-orchestrator-neon",
    thinkingLevel: null,
    translator: tr,
    settings: { mode: "custom", plannerModelId: "claude-opus-5-5-high", executorModelId: "gemini-helium-high" },
  });
  assert.equal(customDual.isOrchestrator, true);
  assert.equal(customDual.planModel, "MODEL_PLACEHOLDER_M30");
  assert.equal(customDual.executionModel, "MODEL_PLACEHOLDER_M20");
  assert.deepEqual(customDual.customAgentSpec, {
    builtinAgent: {
      defaultAgent: {
        isInteractive: true,
        surface: HUB_AGENT_SURFACE_ENUM,
        planExecute: true,
      },
    },
  });

  // 4. Same model for planner & executor omits planExecuteConfig (matches Hub Web tIc)
  const samePair = resolveOrchestratorDispatch({
    requestedModelId: "gemini-pro-orchestrator-neon",
    thinkingLevel: null,
    translator: tr,
    settings: { mode: "custom", plannerModelId: "gemini-4-neon-high", executorModelId: "gemini-4-neon-high" },
  });
  assert.equal(samePair.planModel, "MODEL_PLACEHOLDER_M10");
  assert.equal(samePair.executionModel, null);
  assert.equal(samePair.customAgentSpec, null);
});
