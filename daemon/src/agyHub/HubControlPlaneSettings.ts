import type { KeyCodeDatabase } from "../db.ts";

/**
 * Antigravity Hub Milestone 4 — Control-Plane Preferences, 20K Token Base Audit,
 * Build-with-Google Trusted Plugins, AI Feed Posts (`GetFeedPost`), Diagnostics,
 * and AI Commit Message parsers.
 */

export const HUB_CONTROL_PLANE_SETTINGS_META_KEY = "agy_hub_control_plane_settings_v1";

export type HubQueueDeliveryStrategy = "queue" | "steer";

export interface HubControlPlaneSettings {
  readonly useAiCredits: boolean;
  readonly responseLanguage: string;
  readonly queuedMessageDeliveryStrategy: HubQueueDeliveryStrategy;
}

export interface HubControlPlaneSettingsState {
  readonly hubConnected: boolean;
  readonly settings: HubControlPlaneSettings;
  readonly availableCreditsCount: number;
  readonly availablePromptCredits: number | null;
  readonly availableFlowCredits: number | null;
  readonly planName: string | null;
  readonly userTierName: string | null;
  readonly sandboxAvailable: boolean | null;
  readonly supportedLanguages: ReadonlyArray<{ readonly code: string; readonly label: string }>;
}

export const HUB_SUPPORTED_RESPONSE_LANGUAGES: ReadonlyArray<{
  readonly code: string;
  readonly label: string;
}> = [
  { code: "", label: "自动（跟随输入语言）" },
  { code: "zh-CN", label: "简体中文" },
  { code: "zh-TW", label: "繁體中文" },
  { code: "en", label: "English" },
  { code: "ja", label: "日本語" },
];

export interface HubTokenBaseChildItem {
  readonly name: string;
  readonly numTokens: number;
  readonly scope: string | null;
}

export interface HubTokenBaseGroup {
  readonly name: string;
  readonly type: string;
  readonly source: string | null;
  readonly numTokens: number;
  readonly items: readonly HubTokenBaseChildItem[];
}

export interface HubDuplicateSkillWarning {
  readonly name: string;
  readonly count: number;
  readonly totalTokens: number;
  readonly wastedTokens: number;
}

export interface HubTokenBaseAudit {
  readonly hubConnected: boolean;
  readonly customizationBudget: number;
  readonly remainingBudget: number;
  readonly usedBudget: number;
  readonly rulesBudget: number;
  readonly remainingRulesBudget: number;
  readonly groups: readonly HubTokenBaseGroup[];
  readonly truncatedGroups: readonly HubTokenBaseGroup[];
  readonly duplicateSkills: readonly HubDuplicateSkillWarning[];
  readonly fetchedAt: string;
}

export interface HubBuildWithGooglePlugin {
  readonly uid: string;
  readonly name: string;
  readonly description: string;
  readonly trustLevel: string | null;
  readonly link: string | null;
  readonly installed: boolean;
}

export interface HubBuildWithGoogleCatalog {
  readonly hubConnected: boolean;
  readonly plugins: readonly HubBuildWithGooglePlugin[];
  readonly fetchedAt: string;
}

export interface HubFeedPostAction {
  readonly id: string;
  readonly label: string;
  readonly prompt: string;
  readonly kind: "send" | "done" | "other";
}

export interface HubFeedPost {
  readonly threadId: string;
  readonly cascadeId: string;
  readonly headline: string;
  readonly actions: readonly HubFeedPostAction[];
  readonly stepCount: number;
  readonly generated: boolean;
  readonly fetchedAt: string;
}

export interface HubDiagnosticsSnapshot {
  readonly hubConnected: boolean;
  readonly sandboxAvailable: boolean | null;
  readonly antigravityHub: boolean | null;
  readonly appDataDir: string | null;
  readonly subclientType: string | null;
  readonly logs: readonly string[];
  readonly fetchedAt: string;
}

export interface HubGeneratedCommitMessage {
  readonly summary: string;
  readonly description: string | null;
  readonly fullMessage: string;
  readonly repoRoot: string | null;
}

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

function asInt(v: unknown, fallback = 0): number {
  if (typeof v === "number" && Number.isFinite(v)) return Math.round(v);
  if (typeof v === "string" && v.trim()) {
    const n = Number(v);
    if (Number.isFinite(n)) return Math.round(n);
  }
  return fallback;
}

export function loadHubControlPlaneSettings(db: KeyCodeDatabase): HubControlPlaneSettings {
  const raw = db.getMeta(HUB_CONTROL_PLANE_SETTINGS_META_KEY);
  if (!raw) {
    return {
      useAiCredits: false,
      responseLanguage: "",
      queuedMessageDeliveryStrategy: "queue",
    };
  }
  try {
    const parsed = JSON.parse(raw) as Record<string, unknown>;
    return {
      useAiCredits: parsed.useAiCredits === true,
      responseLanguage: typeof parsed.responseLanguage === "string" ? parsed.responseLanguage.trim().slice(0, 32) : "",
      queuedMessageDeliveryStrategy: parsed.queuedMessageDeliveryStrategy === "steer" ? "steer" : "queue",
    };
  } catch {
    return {
      useAiCredits: false,
      responseLanguage: "",
      queuedMessageDeliveryStrategy: "queue",
    };
  }
}

export function saveHubControlPlaneSettings(
  db: KeyCodeDatabase,
  patch: {
    readonly useAiCredits?: boolean;
    readonly responseLanguage?: string | null;
    readonly queuedMessageDeliveryStrategy?: string | null;
  },
): HubControlPlaneSettings {
  const prev = loadHubControlPlaneSettings(db);
  const next: HubControlPlaneSettings = {
    useAiCredits: typeof patch.useAiCredits === "boolean" ? patch.useAiCredits : prev.useAiCredits,
    responseLanguage:
      patch.responseLanguage !== undefined
        ? (patch.responseLanguage ?? "").trim().slice(0, 32)
        : prev.responseLanguage,
    queuedMessageDeliveryStrategy:
      patch.queuedMessageDeliveryStrategy === "steer"
        ? "steer"
        : patch.queuedMessageDeliveryStrategy === "queue"
          ? "queue"
          : prev.queuedMessageDeliveryStrategy,
  };
  db.setMeta(HUB_CONTROL_PLANE_SETTINGS_META_KEY, JSON.stringify(next));
  return next;
}

/**
 * Applies saved Hub control-plane preferences (`useAiCredits`, `responseLanguage`)
 * directly into a `CascadeConfig.plannerConfig` payload before `SendUserCascadeMessage`.
 */
export function applyControlPlaneToPlannerConfig(
  plannerConfig: Record<string, unknown>,
  settings: HubControlPlaneSettings,
): Record<string, unknown> {
  const out: Record<string, unknown> = { ...plannerConfig };
  if (settings.useAiCredits) {
    out.useAiCredits = true;
  }
  if (settings.responseLanguage.trim().length > 0) {
    out.responseLanguage = settings.responseLanguage.trim();
  }
  return out;
}

export function extractControlPlaneAccountInfo(
  userStatusRaw: Record<string, unknown> | null,
  serverCfgRaw: Record<string, unknown> | null,
): Pick<
  HubControlPlaneSettingsState,
  "availableCreditsCount" | "availablePromptCredits" | "availableFlowCredits" | "planName" | "userTierName" | "sandboxAvailable"
> {
  const us = asObj(userStatusRaw?.userStatus) ?? asObj(userStatusRaw);
  const ps = asObj(us?.planStatus);
  const pi = asObj(ps?.planInfo);
  const tier = asObj(us?.userTier);
  const creditsArr = Array.isArray(ps?.availableCredits) ? ps.availableCredits : [];
  const cfg = asObj(serverCfgRaw?.config) ?? asObj(serverCfgRaw);
  return {
    availableCreditsCount: creditsArr.length,
    availablePromptCredits:
      ps && ps.availablePromptCredits !== undefined ? asInt(ps.availablePromptCredits, 0) : null,
    availableFlowCredits:
      ps && ps.availableFlowCredits !== undefined ? asInt(ps.availableFlowCredits, 0) : null,
    planName: asStr(pi?.planName),
    userTierName: asStr(tier?.name),
    sandboxAvailable: typeof cfg?.sandboxAvailable === "boolean" ? cfg.sandboxAvailable : null,
  };
}

function parseTokenBaseGroups(rawContainer: unknown): HubTokenBaseGroup[] {
  const obj = asObj(rawContainer);
  const rawGroups = Array.isArray(obj?.groups) ? obj.groups : [];
  const out: HubTokenBaseGroup[] = [];
  for (const g of rawGroups) {
    const go = asObj(g);
    if (!go) continue;
    const rawChildren = Array.isArray(go.children) ? go.children : [];
    const items: HubTokenBaseChildItem[] = [];
    for (const c of rawChildren) {
      const co = asObj(c);
      if (!co) continue;
      const name = asStr(co.name);
      if (!name) continue;
      items.push({
        name,
        numTokens: Math.max(0, asInt(co.numTokens, 0)),
        scope: asStr(co.customizationScope),
      });
    }
    items.sort((a, b) => b.numTokens - a.numTokens);
    const numTokens = Math.max(
      0,
      asInt(go.numTokens, items.reduce((sum, x) => sum + x.numTokens, 0)),
    );
    out.push({
      name: asStr(go.name) ?? asStr(go.type) ?? "Other",
      type: asStr(go.type) ?? "TOKEN_TYPE_UNSPECIFIED",
      source: asStr(go.source),
      numTokens,
      items,
    });
  }
  out.sort((a, b) => b.numTokens - a.numTokens);
  return out;
}

export function parseTokenBaseAudit(
  raw: Record<string, unknown> | null,
  hubConnected: boolean,
  fetchedAt = new Date().toISOString(),
): HubTokenBaseAudit {
  if (!hubConnected || !raw) {
    return {
      hubConnected: false,
      customizationBudget: 20_000,
      remainingBudget: 20_000,
      usedBudget: 0,
      rulesBudget: 20_000,
      remainingRulesBudget: 20_000,
      groups: [],
      truncatedGroups: [],
      duplicateSkills: [],
      fetchedAt,
    };
  }
  const customizationBudget = Math.max(0, asInt(raw.customizationBudget, 20_000));
  const remainingBudget = Math.max(0, asInt(raw.remainingBudget, customizationBudget));
  const rulesBudget = Math.max(0, asInt(raw.rulesBudget, 20_000));
  const remainingRulesBudget = Math.max(0, asInt(raw.remainingRulesBudget, rulesBudget));
  const groups = parseTokenBaseGroups(raw.customizationTokenBase);
  const truncatedGroups = parseTokenBaseGroups(raw.truncatedCustomizationTokenBase);
  const computedUsed = Math.max(0, customizationBudget - remainingBudget);

  // Detect duplicate skills (e.g. same skill loaded from both ~/.agents/skills and plugin bundle)
  const skillBuckets = new Map<string, { displayName: string; tokens: number[] }>();
  for (const g of groups) {
    const isSkillGroup = g.type === "TOKEN_TYPE_SKILLS" || g.name.toLowerCase() === "skills";
    if (!isSkillGroup) continue;
    for (const item of g.items) {
      const key = item.name.trim().toLowerCase();
      if (!key) continue;
      const bucket = skillBuckets.get(key) ?? { displayName: item.name, tokens: [] };
      bucket.tokens.push(item.numTokens);
      skillBuckets.set(key, bucket);
    }
  }
  const duplicateSkills: HubDuplicateSkillWarning[] = [];
  for (const bucket of skillBuckets.values()) {
    if (bucket.tokens.length < 2) continue;
    const sorted = [...bucket.tokens].sort((a, b) => b - a);
    const totalTokens = sorted.reduce((s, n) => s + n, 0);
    const wastedTokens = totalTokens - (sorted[0] ?? 0);
    duplicateSkills.push({
      name: bucket.displayName,
      count: bucket.tokens.length,
      totalTokens,
      wastedTokens,
    });
  }
  duplicateSkills.sort((a, b) => b.wastedTokens - a.wastedTokens);

  return {
    hubConnected: true,
    customizationBudget,
    remainingBudget,
    usedBudget: computedUsed,
    rulesBudget,
    remainingRulesBudget,
    groups,
    truncatedGroups,
    duplicateSkills,
    fetchedAt,
  };
}

export function parseBuildWithGooglePlugins(
  raw: Record<string, unknown> | null,
  installedNames: ReadonlySet<string>,
  hubConnected: boolean,
  fetchedAt = new Date().toISOString(),
): HubBuildWithGoogleCatalog {
  if (!hubConnected || !raw) {
    return { hubConnected: false, plugins: [], fetchedAt };
  }
  const list = Array.isArray(raw.plugins) ? raw.plugins : [];
  const plugins: HubBuildWithGooglePlugin[] = [];
  for (const entry of list) {
    const eo = asObj(entry);
    const pl = asObj(eo?.plugin) ?? eo;
    if (!pl) continue;
    const uid = asStr(pl.uid) ?? asStr(pl.id) ?? asStr(pl.name);
    if (!uid) continue;
    const name = asStr(pl.name) ?? uid;
    const gstatic = asObj(eo?.gstatic);
    const link = asStr(gstatic?.link) ?? asStr(pl.link);
    plugins.push({
      uid,
      name,
      description: asStr(pl.description) ?? "",
      trustLevel: asStr(pl.trustLevel),
      link,
      installed:
        installedNames.has(uid.toLowerCase()) || installedNames.has(name.toLowerCase()),
    });
  }
  return { hubConnected: true, plugins, fetchedAt };
}

export function parseFeedPost(
  raw: Record<string, unknown> | null,
  threadId: string,
  cascadeId: string,
  fetchedAt = new Date().toISOString(),
): HubFeedPost | null {
  if (!raw) return null;
  const headline = asStr(raw.headline);
  const rawActions = Array.isArray(raw.actions) ? raw.actions : [];
  const actions: HubFeedPostAction[] = [];
  for (const entry of rawActions) {
    const ao = asObj(entry);
    if (!ao) continue;
    const label = asStr(ao.label);
    if (!label) continue;
    const rawKind = (asStr(ao.kind) ?? "").toUpperCase();
    const kind: HubFeedPostAction["kind"] = rawKind.includes("DONE")
      ? "done"
      : rawKind.includes("SEND") || !rawKind
        ? "send"
        : "other";
    const prompt = asStr(ao.prompt) ?? label;
    actions.push({
      id: asStr(ao.id) ?? `action-${actions.length + 1}`,
      label,
      prompt,
      kind,
    });
  }
  if (!headline && actions.length === 0) return null;
  return {
    threadId,
    cascadeId,
    headline: headline ?? "",
    actions,
    stepCount: Math.max(0, asInt(raw.stepCount, 0)),
    generated: raw.generated === true,
    fetchedAt,
  };
}

export function parseHubDiagnostics(
  diagRaw: Record<string, unknown> | null,
  serverCfgRaw: Record<string, unknown> | null,
  hubConnected: boolean,
  fetchedAt = new Date().toISOString(),
): HubDiagnosticsSnapshot {
  if (!hubConnected) {
    return {
      hubConnected: false,
      sandboxAvailable: null,
      antigravityHub: null,
      appDataDir: null,
      subclientType: null,
      logs: [],
      fetchedAt,
    };
  }
  const cfg = asObj(serverCfgRaw?.config) ?? asObj(serverCfgRaw);
  const lsDiag = asObj(diagRaw?.languageServerDiagnostics);
  const rawLogs = Array.isArray(lsDiag?.logs) ? lsDiag.logs : [];
  const logs = rawLogs
    .filter((l): l is string => typeof l === "string" && l.trim().length > 0)
    .map((l) => l.trimEnd())
    .slice(-120);

  return {
    hubConnected: true,
    sandboxAvailable: typeof cfg?.sandboxAvailable === "boolean" ? cfg.sandboxAvailable : null,
    antigravityHub: typeof cfg?.antigravityHub === "boolean" ? cfg.antigravityHub : null,
    appDataDir: asStr(cfg?.appDataDir),
    subclientType: asStr(cfg?.subclientType),
    logs,
    fetchedAt,
  };
}

export function parseGeneratedCommitMessage(
  raw: Record<string, unknown> | null,
): HubGeneratedCommitMessage | null {
  const cm = asObj(raw?.commitMessage) ?? asObj(raw);
  if (!cm) return null;
  const summary = asStr(cm.commitMessageSummary) ?? asStr(cm.summary);
  if (!summary) return null;
  if (/^no changes provided to summarize$/i.test(summary)) {
    return null;
  }
  const description = asStr(cm.commitMessageDescription) ?? asStr(cm.description);
  const fullMessage = description ? `${summary}\n\n${description}` : summary;
  return {
    summary,
    description,
    fullMessage,
    repoRoot: asStr(cm.repoRoot),
  };
}
