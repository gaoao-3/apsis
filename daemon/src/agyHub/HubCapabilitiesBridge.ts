import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { pathToFileURL } from "node:url";
import type {
  AgyCapabilitiesOverview,
  AgyCapabilitiesService,
  AgyCustomizationItem,
  AgyCustomizationKind,
  AgyCustomizationScope,
  AgyMcpRuntimeStatus,
  AgyMcpServerInfo,
  AgyPluginInfo,
  HubAuthAccountInfo,
  HubAuthProviderInfo,
  HubBackgroundTaskInfo,
} from "../agy/AgyCapabilitiesService.ts";
import type { HubConnectClient } from "./HubConnectClient.ts";
import {
  parseBuildWithGooglePlugins,
  parseHubDiagnostics,
  parseTokenBaseAudit,
  type HubBuildWithGoogleCatalog,
  type HubDiagnosticsSnapshot,
  type HubTokenBaseAudit,
} from "./HubControlPlaneSettings.ts";
import { parseSidecarSwarmUri } from "./HubSwarmReader.ts";

export interface HubMarketplaceGroup {
  readonly id: string;
  readonly displayName: string;
  readonly description: string;
  readonly count: number;
}

export interface HubMarketplaceItem {
  readonly id: string;
  readonly marketplace: string;
  readonly displayName: string;
  readonly description: string;
  readonly logoUrl: string | null;
  readonly version: string | null;
  readonly author: string | null;
  readonly homepage: string | null;
  readonly repository: string | null;
  readonly featured: boolean;
  readonly categoryIds: readonly string[];
  readonly installed: boolean;
  readonly installedPluginName: string | null;
  readonly installedVersion: string | null;
  readonly updateAvailable: boolean;
  readonly latestVersion: string | null;
  readonly isBuiltin: boolean;
  readonly requiresOAuthHint: boolean;
}

export interface HubCustomMarketplaceInfo {
  readonly name: string;
  readonly source: string;
  readonly gitRef: string;
  readonly autoSync: boolean;
  readonly pluginCount: number;
  readonly lastSyncedAt: string | null;
  readonly error: string | null;
}

export interface HubMarketplaceCatalog {
  readonly hubConnected: boolean;
  readonly totalCount: number;
  readonly featuredIds: readonly string[];
  readonly groups: readonly HubMarketplaceGroup[];
  readonly items: readonly HubMarketplaceItem[];
  readonly customMarketplaces: readonly HubCustomMarketplaceInfo[];
  readonly fetchedAt: string;
}

export interface HubMarketplaceItemDetail {
  readonly item: HubMarketplaceItem;
  readonly readme: string | null;
  readonly skills: readonly string[];
  readonly mcpServers: readonly string[];
  readonly sidecarsCount: number;
  readonly suggestedPrompts: readonly string[];
  readonly authProviders: readonly string[];
}

export interface HubPermissionPresetOption {
  readonly id: string;
  readonly label: string;
  readonly description: string;
}

export interface HubPluginPermissionGrant {
  readonly id: string;
  readonly pluginName: string;
  readonly scope: string;
  readonly description: string;
  readonly raw: Record<string, unknown>;
}

export interface HubPermissionGrantsConfig {
  readonly allow: readonly string[];
  readonly deny: readonly string[];
  readonly ask: readonly string[];
}

export interface HubPermissionsState {
  readonly hubConnected: boolean;
  readonly globalPreset: string | null;
  readonly availablePresets: readonly HubPermissionPresetOption[];
  readonly artifactReviewMode?: string | null;
  readonly availableArtifactReviewModes?: readonly HubPermissionPresetOption[];
  readonly grants?: HubPermissionGrantsConfig;
  readonly pluginGrants: readonly HubPluginPermissionGrant[];
}

export interface HubCloudMcpVariable {
  readonly key: string;
  readonly title: string;
  readonly description: string;
  readonly secret: boolean;
}

export interface HubCloudMcpItem {
  readonly id: string;
  readonly title: string;
  readonly description: string;
  readonly link: string | null;
  readonly readmeUrl: string | null;
  readonly trustLevel: string | null;
  readonly kind: "remote" | "local";
  readonly serverUrl: string | null;
  readonly authProviderType: string | null;
  readonly runner: string | null;
  readonly commandPreview: string | null;
  readonly variables: readonly HubCloudMcpVariable[];
  readonly installed: boolean;
  readonly requiresOAuth: boolean;
}

export interface HubCloudMcpCatalog {
  readonly hubConnected: boolean;
  readonly totalCount: number;
  readonly remoteCount: number;
  readonly localCount: number;
  readonly items: readonly HubCloudMcpItem[];
  readonly fetchedAt: string;
}

export interface HubMcpResourceInfo {
  readonly uri: string;
  readonly name: string;
  readonly title: string | null;
  readonly description: string;
  readonly mimeType: string | null;
  readonly serverName: string;
  readonly isAppUi: boolean;
  readonly promptToken: string;
}

export interface HubMcpResourcePreview {
  readonly uri: string;
  readonly serverName: string;
  readonly name: string;
  readonly mimeType: string | null;
  readonly source: "app_html" | "local_skill" | "metadata";
  readonly content: string | null;
  readonly promptToken: string;
}

export const HUB_PERMISSION_PRESETS: readonly HubPermissionPresetOption[] = [
  {
    id: "AGENT_PERMISSION_PRESET_REQUEST_REVIEW",
    label: "逐项确认",
    description: "敏感命令、改文件与外部访问前询问批准",
  },
  {
    id: "AGENT_PERMISSION_PRESET_DEFAULT",
    label: "默认平衡",
    description: "安全操作自动执行，高风险操作弹窗确认",
  },
  {
    id: "AGENT_PERMISSION_PRESET_AUTO",
    label: "自动模式",
    description: "沙箱内全自动执行，跨边界时再确认",
  },
  {
    id: "AGENT_PERMISSION_PRESET_TURBO",
    label: "极速全自动",
    description: "免确认直通执行，适合受控本机开发环境",
  },
];

const ALLOWED_PERMISSION_PRESETS = new Set<string>([
  ...HUB_PERMISSION_PRESETS.map((p) => p.id),
  "AGENT_PERMISSION_PRESET_VETTED",
]);

export const HUB_ARTIFACT_REVIEW_MODES: readonly HubPermissionPresetOption[] = [
  {
    id: "ARTIFACT_REVIEW_MODE_ALWAYS",
    label: "始终审阅",
    description: "每次生成规划或产物后暂停等待审阅确认",
  },
  {
    id: "ARTIFACT_REVIEW_MODE_AUTO",
    label: "智能判断",
    description: "仅在重大设计变更时请求审阅，小改动自动推进",
  },
  {
    id: "ARTIFACT_REVIEW_MODE_TURBO",
    label: "免审直通",
    description: "产物直接落盘并继续执行，不打断流程",
  },
];

const ALLOWED_ARTIFACT_REVIEW_MODES = new Set<string>(HUB_ARTIFACT_REVIEW_MODES.map((m) => m.id));

function parsePermissionGrantsConfig(raw: unknown): HubPermissionGrantsConfig {
  const obj = asObj(raw);
  const toList = (v: unknown): string[] =>
    Array.isArray(v)
      ? Array.from(
          new Set(
            v
              .filter((x): x is string => typeof x === "string" && x.trim().length > 0)
              .map((x) => x.trim()),
          ),
        )
      : [];
  return {
    allow: toList(obj?.allow),
    deny: toList(obj?.deny),
    ask: toList(obj?.ask),
  };
}

const OAUTH_HEURISTIC_SLUGS = new Set([
  "gmail",
  "google-drive",
  "google-docs",
  "google-sheets",
  "google-calendar",
  "google-slides",
  "google-chat",
  "notion",
  "linear",
  "slack",
  "jira",
  "confluence",
  "asana",
  "figma",
  "github",
  "gitlab",
  "sentry",
]);

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v)
    ? (v as Record<string, unknown>)
    : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" && v.trim().length > 0 ? v.trim() : null;
}

function normalizeMcpRuntimeStatus(raw: unknown): AgyMcpRuntimeStatus {
  const s = typeof raw === "string" ? raw.toUpperCase() : "";
  if (s.includes("READY") || s.includes("CONNECTED") || s.includes("RUNNING")) return "ready";
  if (s.includes("ERROR") || s.includes("FAIL")) return "error";
  if (s.includes("CONNECT") || s.includes("INIT") || s.includes("START")) return "connecting";
  if (s.includes("DISABL") || s.includes("STOP")) return "disabled";
  return "unknown";
}

function extractAuthorName(raw: unknown): string | null {
  if (typeof raw === "string" && raw.trim()) return raw.trim();
  const obj = asObj(raw);
  if (!obj) return null;
  return asStr(obj.name) ?? asStr(obj.displayName) ?? asStr(obj.organization) ?? null;
}

function normalizePluginName(raw: string): string {
  return raw.trim().toLowerCase();
}

function inferOAuthHint(id: string, displayName: string, categoryIds: readonly string[]): boolean {
  if (categoryIds.includes("google-workspace")) return true;
  const slug = (id.split("/").pop() ?? displayName).toLowerCase().replace(/[^a-z0-9-]+/g, "-");
  return OAUTH_HEURISTIC_SLUGS.has(slug);
}

function extractUpdatesMap(rawUpdates: Record<string, unknown> | null): Map<string, string> {
  const out = new Map<string, string>();
  if (!rawUpdates) return out;
  const list = Array.isArray(rawUpdates.updates)
    ? rawUpdates.updates
    : Array.isArray(rawUpdates.pluginUpdates)
      ? rawUpdates.pluginUpdates
      : [];
  for (const entry of list) {
    const o = asObj(entry);
    if (!o) continue;
    const latest =
      asStr(o.latestVersion) ??
      asStr(o.availableVersion) ??
      asStr(o.newVersion) ??
      asStr(o.version);
    if (!latest) continue;
    const id = asStr(o.customizationId) ?? asStr(o.marketplaceId) ?? asStr(o.id);
    const pluginName = asStr(o.pluginName) ?? asStr(o.pluginId) ?? asStr(o.name);
    if (id) out.set(id, latest);
    if (pluginName) out.set(normalizePluginName(pluginName), latest);
  }
  return out;
}

/**
 * 将 `agy --hub` 实时控制面状态（MCP 运行态、已装插件富元数据、更新、全局权限）
 * 无损合并进 `AgyCapabilitiesOverview`。Hub 离线时保持原样返回。
 */
export function mergeHubCapabilitiesData(
  overview: AgyCapabilitiesOverview,
  hubData: {
    readonly mcpStates?: Record<string, unknown> | null;
    readonly allPlugins?: Record<string, unknown> | null;
    readonly pluginUpdates?: Record<string, unknown> | null;
    readonly permissionSettings?: Record<string, unknown> | null;
    readonly authProviders?: Record<string, unknown> | null;
    readonly customizationStates?: Record<string, unknown> | null;
    readonly backgroundTasks?: Record<string, unknown> | null;
  },
): AgyCapabilitiesOverview {
  const updatesMap = extractUpdatesMap(hubData.pluginUpdates ?? null);

  // 0. 解析认证提供方与支持 OAuth 的目录 MCP 列表
  const parsedAuthProviders = parsePluginAuthProviders(hubData.authProviders ?? null);
  const oauthCatalogMcpNames = new Set<string>();
  const rawCatalogMcps = Array.isArray(hubData.authProviders?.catalogMcpServers)
    ? hubData.authProviders.catalogMcpServers
    : [];
  for (const entry of rawCatalogMcps) {
    const o = asObj(entry);
    const sn = asStr(o?.serverName);
    if (sn) oauthCatalogMcpNames.add(sn.toLowerCase());
  }

  // 1. 合并 MCP 实时状态
  const rawStates = Array.isArray(hubData.mcpStates?.states) ? hubData.mcpStates.states : [];
  const stateByKey = new Map<
    string,
    {
      readonly serverName: string;
      readonly pluginName: string | null;
      readonly runtimeStatus: AgyMcpRuntimeStatus;
      readonly serverVersion: string | null;
      readonly toolsCount: number;
      readonly toolNames: string[];
      readonly toolErrors: string[];
      readonly scope: string;
      readonly hasAuthToken: boolean;
      readonly authUrl: string | null;
      readonly supportsOAuth: boolean;
    }
  >();

  for (const rawState of rawStates) {
    const st = asObj(rawState);
    if (!st) continue;
    const spec = asObj(st.spec);
    const serverName = asStr(spec?.serverName) ?? asStr(spec?.originalServerName);
    if (!serverName) continue;
    const originalName = asStr(spec?.originalServerName);
    const pluginName = asStr(spec?.pluginName);
    const serverInfo = asObj(st.serverInfo);
    const rawTools = Array.isArray(st.tools) ? st.tools : [];
    const toolNames = rawTools
      .map((t) => asStr(asObj(t)?.name))
      .filter((x): x is string => Boolean(x));
    const serverError = asStr(st.error);
    const rawToolErrors = (Array.isArray(st.toolErrors) ? st.toolErrors : [])
      .map((e) => (typeof e === "string" ? e.trim() : ""))
      .filter((x) => x.length > 0);
    const toolErrors = Array.from(
      new Set([...(serverError ? [serverError] : []), ...rawToolErrors]),
    );
    const hasAuthToken = st.hasAuthToken === true;
    const authUrl = asStr(st.authUrl);
    const supportsOAuth =
      hasAuthToken ||
      Boolean(authUrl) ||
      oauthCatalogMcpNames.has(serverName.toLowerCase()) ||
      Boolean(asStr(spec?.serverUrl) && (hasAuthToken || authUrl));
    const parsed = {
      serverName,
      pluginName,
      runtimeStatus: normalizeMcpRuntimeStatus(st.status),
      serverVersion: asStr(serverInfo?.version),
      toolsCount: toolNames.length,
      toolNames,
      toolErrors,
      scope: asStr(spec?.customizationScope) ?? "global",
      hasAuthToken,
      authUrl,
      supportsOAuth,
    };
    stateByKey.set(serverName.toLowerCase(), parsed);
    if (originalName) stateByKey.set(originalName.toLowerCase(), parsed);
    if (pluginName) {
      stateByKey.set(`${pluginName}_${pluginName}`.toLowerCase(), parsed);
      stateByKey.set(pluginName.toLowerCase(), parsed);
    }
  }

  const matchedStateNames = new Set<string>();
  const enrichedMcps: AgyMcpServerInfo[] = overview.mcpServers.map((mcp) => {
    const key = mcp.name.toLowerCase();
    const pluginSourceName = mcp.source.startsWith("plugin:")
      ? mcp.source.slice("plugin:".length).toLowerCase()
      : null;
    const st =
      stateByKey.get(key) ??
      (pluginSourceName ? stateByKey.get(`${pluginSourceName}_${key}`) : undefined) ??
      (pluginSourceName ? stateByKey.get(pluginSourceName) : undefined);
    if (!st) return mcp;
    matchedStateNames.add(st.serverName.toLowerCase());
    return {
      ...mcp,
      enabled: st.runtimeStatus === "disabled" ? false : mcp.enabled,
      runtimeStatus: st.runtimeStatus,
      serverVersion: st.serverVersion,
      toolsCount: st.toolsCount,
      toolNames: st.toolNames,
      toolErrors: st.toolErrors,
      hubServerName: st.serverName,
      hasAuthToken: st.hasAuthToken,
      authUrl: st.authUrl,
      supportsOAuth: st.supportsOAuth,
      canHubToggle: true,
    };
  });

  // Hub 报告了运行态但本地配置文件未列出的 MCP（如插件自带重命名 MCP）也补全展示
  for (const rawState of rawStates) {
    const st = asObj(rawState);
    const spec = asObj(st?.spec);
    const serverName = asStr(spec?.serverName);
    if (!serverName || matchedStateNames.has(serverName.toLowerCase())) continue;
    const parsed = stateByKey.get(serverName.toLowerCase());
    if (!parsed) continue;
    matchedStateNames.add(serverName.toLowerCase());
    enrichedMcps.push({
      name: serverName,
      transport: parsed.pluginName ? "plugin" : "stdio",
      commandOrUrl: asStr(spec?.serverUrl) ?? "",
      args: [],
      enabled: parsed.runtimeStatus !== "disabled",
      envKeys: [],
      source: parsed.pluginName ? `plugin:${parsed.pluginName}` : "hub",
      readOnly: Boolean(parsed.pluginName),
      runtimeStatus: parsed.runtimeStatus,
      serverVersion: parsed.serverVersion,
      toolsCount: parsed.toolsCount,
      toolNames: parsed.toolNames,
      toolErrors: parsed.toolErrors,
      hubServerName: parsed.serverName,
      hasAuthToken: parsed.hasAuthToken,
      authUrl: parsed.authUrl,
      supportsOAuth: parsed.supportsOAuth,
      canHubToggle: true,
    });
  }

  // 2. 合并已装插件富元数据
  const rawPlugins = Array.isArray(hubData.allPlugins?.plugins) ? hubData.allPlugins.plugins : [];
  const hubPluginByName = new Map<string, Record<string, unknown>>();
  for (const rawP of rawPlugins) {
    const p = asObj(rawP);
    const name = asStr(p?.name);
    if (p && name) hubPluginByName.set(normalizePluginName(name), p);
  }

  const seenPlugins = new Set<string>();
  const enrichedPlugins: AgyPluginInfo[] = overview.plugins.map((plugin) => {
    const key = normalizePluginName(plugin.name);
    seenPlugins.add(key);
    const hp = hubPluginByName.get(key);
    if (!hp) return plugin;
    return applyHubPluginFields(plugin, hp, updatesMap);
  });

  // 补齐 Hub 报告但 CLI 列表未覆盖的插件（例如内置 swarm）
  for (const [key, hp] of hubPluginByName.entries()) {
    if (seenPlugins.has(key)) continue;
    const name = asStr(hp.name) ?? key;
    const userConfig = asObj(hp.userConfig);
    const enabled = userConfig?.enabled !== false;
    const rawSkills = Array.isArray(hp.skills)
      ? hp.skills.map((s) => (typeof s === "string" ? s : asStr(asObj(s)?.name) ?? "")).filter(Boolean)
      : [];
    const rawMcps = Array.isArray(hp.mcpServers)
      ? hp.mcpServers.map((m) => (typeof m === "string" ? m : asStr(asObj(m)?.name) ?? "")).filter(Boolean)
      : [];
    const base: AgyPluginInfo = {
      name,
      enabled,
      version: asStr(hp.version) ?? "",
      source: hp.isBuiltin === true ? "builtin" : "hub",
      path: asStr(hp.path) ?? "",
      skills: rawSkills,
      rules: [],
      mcpServers: rawMcps,
      hooks: [],
    };
    enrichedPlugins.push(applyHubPluginFields(base, hp, updatesMap));
  }

  // 3. 合并 Hub 实时加载态定制项（GetCustomizationStates）
  const enrichedCustomizations = mergeCustomizationStates(
    overview.customizations,
    hubData.customizationStates ?? null,
  );
  const parsedTasks = parseBackgroundTasks(hubData.backgroundTasks ?? null);
  const globalPreset = asStr(hubData.permissionSettings?.globalPreset);

  return {
    ...overview,
    mcpServers: enrichedMcps.sort((a, b) => a.name.localeCompare(b.name)),
    plugins: enrichedPlugins.sort((a, b) => a.name.localeCompare(b.name)),
    customizations: enrichedCustomizations,
    hubConnected: true,
    hubPermissionPreset: globalPreset,
    authProviders: parsedAuthProviders,
    backgroundTasks: parsedTasks,
  };
}

function applyHubPluginFields(
  plugin: AgyPluginInfo,
  hp: Record<string, unknown>,
  updatesMap: Map<string, string>,
): AgyPluginInfo {
  const installedFrom = asObj(hp.installedFrom);
  const marketplaceId = asStr(installedFrom?.id);
  const latestVer =
    (marketplaceId ? updatesMap.get(marketplaceId) : undefined) ??
    updatesMap.get(normalizePluginName(plugin.name)) ??
    null;
  const currentVer = asStr(hp.version) ?? plugin.version;
  const rawSidecars = Array.isArray(hp.sidecars) ? hp.sidecars : [];
  return {
    ...plugin,
    version: currentVer,
    displayName: asStr(hp.displayName) ?? plugin.displayName ?? null,
    description: asStr(hp.description) ?? plugin.description ?? null,
    readme: typeof hp.readme === "string" && hp.readme.trim() ? hp.readme.slice(0, 32_000) : (plugin.readme ?? null),
    logoUrl: asStr(hp.logo) ?? plugin.logoUrl ?? null,
    isBuiltin: hp.isBuiltin === true || (asStr(hp.path)?.includes("/builtin/") ?? false),
    marketplaceId,
    updateAvailableVersion: latestVer && latestVer !== currentVer ? latestVer : null,
    sidecarsCount: rawSidecars.length,
    homepage: asStr(hp.homepage) ?? null,
    repository: asStr(hp.repository) ?? null,
  };
}

const MARKETPLACE_CACHE_TTL_MS = 60_000;

export class HubCapabilitiesBridge {
  private catalogCache: { readonly data: HubMarketplaceCatalog; readonly at: number } | null = null;

  invalidateCache(): void {
    this.catalogCache = null;
  }

  async enrichOverview(
    overview: AgyCapabilitiesOverview,
    hubClient: HubConnectClient | null,
  ): Promise<AgyCapabilitiesOverview> {
    if (!hubClient) return { ...overview, hubConnected: false };
    const alive = await hubClient.checkHealth().catch(() => false);
    if (!alive) return { ...overview, hubConnected: false };

    const workspaceUris = overview.workspacePath
      ? [pathToFileURL(overview.workspacePath).href]
      : [];
    const [
      mcpStates,
      allPlugins,
      pluginUpdates,
      permissionSettings,
      authProviders,
      customizationStates,
      backgroundTasks,
    ] = await Promise.all([
      hubClient.getMcpServerStates().catch(() => null),
      hubClient.getAllPlugins().catch(() => null),
      hubClient.getMarketplacePluginUpdates().catch(() => null),
      hubClient.getPermissionSettings().catch(() => null),
      hubClient.listPluginAuthProviders().catch(() => null),
      hubClient.getCustomizationStates(workspaceUris).catch(() => null),
      hubClient.listBackgroundTasks().catch(() => null),
    ]);
    return mergeHubCapabilitiesData(overview, {
      mcpStates,
      allPlugins,
      pluginUpdates,
      permissionSettings,
      authProviders,
      customizationStates,
      backgroundTasks,
    });
  }

  async getMarketplaceCatalog(
    hubClient: HubConnectClient | null,
    opts?: { readonly query?: string; readonly force?: boolean },
  ): Promise<HubMarketplaceCatalog> {
    const query = opts?.query?.trim() ?? "";
    const force = opts?.force === true;
    const now = Date.now();

    if (!force && !query && this.catalogCache && now - this.catalogCache.at < MARKETPLACE_CACHE_TTL_MS) {
      return this.catalogCache.data;
    }

    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return {
        hubConnected: false,
        totalCount: 0,
        featuredIds: [],
        groups: [],
        items: [],
        customMarketplaces: [],
        fetchedAt: new Date(now).toISOString(),
      };
    }

    const [searchRes, featuredRes, updatesRes, installedRes, customRes] = await Promise.all([
      hubClient.searchMarketplace(query),
      hubClient.getMarketplaceFeatured().catch((): Record<string, unknown> => ({})),
      hubClient.getMarketplacePluginUpdates().catch((): Record<string, unknown> => ({})),
      hubClient.getAllPlugins().catch((): Record<string, unknown> => ({})),
      hubClient.listCustomMarketplaces().catch((): Record<string, unknown> => ({})),
    ]);

    const catalog = buildMarketplaceCatalogPayload({
      searchRes,
      featuredRes,
      updatesRes,
      installedRes,
      customRes,
      fetchedAt: new Date(now).toISOString(),
    });

    if (!query) {
      this.catalogCache = { data: catalog, at: now };
    }
    return catalog;
  }

  async getMarketplaceItemDetail(
    hubClient: HubConnectClient | null,
    id: string,
  ): Promise<HubMarketplaceItemDetail> {
    const cleanId = id.trim();
    if (!cleanId) throw new Error("缺少插件 ID");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");

    const [detailRes, installedRes, updatesRes, authRes] = await Promise.all([
      hubClient.getMarketplaceCustomization(cleanId),
      hubClient.getAllPlugins().catch((): Record<string, unknown> => ({})),
      hubClient.getMarketplacePluginUpdates().catch((): Record<string, unknown> => ({})),
      hubClient.listPluginAuthProviders({ pluginId: cleanId }).catch((): Record<string, unknown> => ({})),
    ]);

    const c = asObj(detailRes.customization) ?? detailRes;
    const updatesMap = extractUpdatesMap(updatesRes);
    const installedList: unknown[] = Array.isArray(installedRes.plugins) ? installedRes.plugins : [];
    const slug = (cleanId.split("/").pop() ?? cleanId).toLowerCase();
    const matchedInstalled = installedList
      .map((x) => asObj(x))
      .find((p) => {
        if (!p) return false;
        const fromId = asStr(asObj(p.installedFrom)?.id);
        const name = asStr(p.name)?.toLowerCase();
        return fromId === cleanId || name === slug;
      });

    const installedVersion = asStr(matchedInstalled?.version);
    const catalogVer = asStr(c.version);
    const latestVer = updatesMap.get(cleanId) ?? catalogVer;
    const updateAvailable = Boolean(
      matchedInstalled && latestVer && installedVersion && latestVer !== installedVersion,
    );

    const authProvidersRaw: unknown[] = Array.isArray(authRes.providers)
      ? authRes.providers
      : Array.isArray(authRes.authProviders)
        ? authRes.authProviders
        : [];
    const authProviders = authProvidersRaw
      .map((p) => asStr(asObj(p)?.displayName) ?? asStr(asObj(p)?.name) ?? asStr(asObj(p)?.id))
      .filter((x): x is string => Boolean(x));

    const item: HubMarketplaceItem = {
      id: asStr(c.id) ?? cleanId,
      marketplace: asStr(c.marketplace) ?? "official",
      displayName: asStr(c.displayName) ?? asStr(matchedInstalled?.displayName) ?? slug,
      description: asStr(c.description) ?? asStr(matchedInstalled?.description) ?? "",
      logoUrl: asStr(c.logo) ?? asStr(matchedInstalled?.logo) ?? null,
      version: catalogVer,
      author: extractAuthorName(c.author) ?? extractAuthorName(matchedInstalled?.author),
      homepage: asStr(c.homepage) ?? asStr(matchedInstalled?.homepage) ?? null,
      repository: asStr(c.repository) ?? asStr(matchedInstalled?.repository) ?? null,
      featured: false,
      categoryIds: [],
      installed: Boolean(matchedInstalled),
      installedPluginName: asStr(matchedInstalled?.name) ?? null,
      installedVersion,
      updateAvailable,
      latestVersion: latestVer,
      isBuiltin: matchedInstalled?.isBuiltin === true,
      requiresOAuthHint: authProviders.length > 0 || inferOAuthHint(cleanId, asStr(c.displayName) ?? slug, []),
    };

    const skills = Array.isArray(matchedInstalled?.skills)
      ? (matchedInstalled.skills as unknown[])
          .map((s) => (typeof s === "string" ? s : asStr(asObj(s)?.name) ?? ""))
          .filter(Boolean)
      : [];
    const mcpServers = Array.isArray(matchedInstalled?.mcpServers)
      ? (matchedInstalled.mcpServers as unknown[])
          .map((m) => (typeof m === "string" ? m : asStr(asObj(m)?.name) ?? ""))
          .filter(Boolean)
      : [];
    const suggestedPrompts = Array.isArray(matchedInstalled?.suggestedPrompts)
      ? (matchedInstalled.suggestedPrompts as unknown[])
          .map((p) => (typeof p === "string" ? p.trim() : asStr(asObj(p)?.prompt) ?? asStr(asObj(p)?.text) ?? ""))
          .filter(Boolean)
          .slice(0, 6)
      : [];

    return {
      item,
      readme:
        typeof matchedInstalled?.readme === "string" && matchedInstalled.readme.trim()
          ? matchedInstalled.readme.slice(0, 32_000)
          : null,
      skills,
      mcpServers,
      sidecarsCount: Array.isArray(matchedInstalled?.sidecars) ? matchedInstalled.sidecars.length : 0,
      suggestedPrompts,
      authProviders,
    };
  }

  async installMarketplacePlugin(
    hubClient: HubConnectClient | null,
    input: { readonly id: string; readonly isUpgrade?: boolean },
  ): Promise<{
    readonly ok: true;
    readonly id: string;
    readonly isUpgrade: boolean;
    readonly requiresOAuthHint: boolean;
  }> {
    const cleanId = input.id.trim();
    if (!cleanId) throw new Error("缺少插件 ID");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.installCustomization({
      id: cleanId,
      isUpgrade: input.isUpgrade === true,
    });
    this.invalidateCache();
    return {
      ok: true,
      id: cleanId,
      isUpgrade: input.isUpgrade === true,
      requiresOAuthHint: inferOAuthHint(cleanId, cleanId, []),
    };
  }

  async uninstallPlugin(
    hubClient: HubConnectClient | null,
    pluginId: string,
  ): Promise<{ readonly ok: true; readonly pluginId: string }> {
    const cleanId = pluginId.trim();
    if (!cleanId) throw new Error("缺少插件名称");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");

    const all = await hubClient.getAllPlugins().catch((): Record<string, unknown> => ({}));
    const list: unknown[] = Array.isArray(all.plugins) ? all.plugins : [];
    const target = list
      .map((x) => asObj(x))
      .find((p) => asStr(p?.name)?.toLowerCase() === cleanId.toLowerCase());
    if (target?.isBuiltin === true || (asStr(target?.path)?.includes("/builtin/") ?? false)) {
      throw new Error("系统内置插件不允许卸载");
    }

    await hubClient.deletePlugin(asStr(target?.name) ?? cleanId);
    this.invalidateCache();
    return { ok: true, pluginId: asStr(target?.name) ?? cleanId };
  }

  async listCustomMarketplaces(hubClient: HubConnectClient | null): Promise<readonly HubCustomMarketplaceInfo[]> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) return [];
    const res = await hubClient.listCustomMarketplaces().catch((): Record<string, unknown> => ({}));
    return parseCustomMarketplaces(res);
  }

  async addCustomMarketplace(
    hubClient: HubConnectClient | null,
    input: { readonly source: string; readonly gitRef?: string; readonly autoSync?: boolean },
  ): Promise<{ readonly ok: true; readonly marketplaces: readonly HubCustomMarketplaceInfo[] }> {
    const source = input.source.trim();
    if (!source) throw new Error("缺少自定义市场源地址");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.addCustomMarketplace({
      source,
      gitRef: input.gitRef?.trim() ?? "",
      autoSync: input.autoSync ?? true,
    });
    this.invalidateCache();
    const marketplaces = await this.listCustomMarketplaces(hubClient);
    return { ok: true, marketplaces };
  }

  async syncCustomMarketplace(
    hubClient: HubConnectClient | null,
    name: string,
  ): Promise<{ readonly ok: true; readonly name: string }> {
    const clean = name.trim();
    if (!clean) throw new Error("缺少市场名称");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.syncCustomMarketplace(clean);
    this.invalidateCache();
    return { ok: true, name: clean };
  }

  async removeCustomMarketplace(
    hubClient: HubConnectClient | null,
    name: string,
  ): Promise<{ readonly ok: true; readonly name: string }> {
    const clean = name.trim();
    if (!clean) throw new Error("缺少市场名称");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.removeCustomMarketplace(clean);
    this.invalidateCache();
    return { ok: true, name: clean };
  }

  async getPermissions(hubClient: HubConnectClient | null): Promise<HubPermissionsState> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return {
        hubConnected: false,
        globalPreset: null,
        availablePresets: HUB_PERMISSION_PRESETS,
        artifactReviewMode: null,
        availableArtifactReviewModes: HUB_ARTIFACT_REVIEW_MODES,
        grants: { allow: [], deny: [], ask: [] },
        pluginGrants: [],
      };
    }
    const [permRes, grantsRes] = await Promise.all([
      hubClient.getPermissionSettings().catch((): Record<string, unknown> => ({})),
      hubClient.listPluginPermissionGrants().catch((): Record<string, unknown> => ({})),
    ]);
    return {
      hubConnected: true,
      globalPreset: asStr(permRes.globalPreset),
      availablePresets: HUB_PERMISSION_PRESETS,
      artifactReviewMode: asStr(permRes.globalArtifactReviewMode),
      availableArtifactReviewModes: HUB_ARTIFACT_REVIEW_MODES,
      grants: parsePermissionGrantsConfig(permRes.globalGrants),
      pluginGrants: parsePluginPermissionGrants(grantsRes),
    };
  }

  async updatePermissions(
    hubClient: HubConnectClient | null,
    input: {
      readonly preset?: string | null;
      readonly artifactReviewMode?: string | null;
      readonly grants?: {
        readonly allow?: readonly string[];
        readonly deny?: readonly string[];
        readonly ask?: readonly string[];
      } | null;
    },
  ): Promise<HubPermissionsState> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const payload: Record<string, unknown> = {};
    if (input.preset !== undefined && input.preset !== null && input.preset.trim().length > 0) {
      const clean = input.preset.trim();
      if (!ALLOWED_PERMISSION_PRESETS.has(clean)) {
        throw new Error(`不支持的权限预设: ${clean}`);
      }
      payload.preset = clean;
    }
    if (
      input.artifactReviewMode !== undefined &&
      input.artifactReviewMode !== null &&
      input.artifactReviewMode.trim().length > 0
    ) {
      const cleanMode = input.artifactReviewMode.trim();
      if (!ALLOWED_ARTIFACT_REVIEW_MODES.has(cleanMode)) {
        throw new Error(`不支持的产物审批模式: ${cleanMode}`);
      }
      payload.artifactReviewMode = cleanMode;
    }
    if (input.grants !== undefined && input.grants !== null) {
      payload.grants = parsePermissionGrantsConfig(input.grants);
    }
    if (Object.keys(payload).length === 0) {
      throw new Error("请至少指定一项需要更新的权限设置");
    }
    await hubClient.updatePermissionSettings(payload);
    return this.getPermissions(hubClient);
  }

  async updateGlobalPermissionPreset(
    hubClient: HubConnectClient | null,
    preset: string,
  ): Promise<HubPermissionsState> {
    return this.updatePermissions(hubClient, { preset });
  }

  // ---- Milestone 4: 20K Token Budget Auditor, Build-with-Google & Live Diagnostics ----

  async getTokenBaseAudit(
    hubClient: HubConnectClient | null,
    workspacePath?: string | null,
  ): Promise<HubTokenBaseAudit> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return parseTokenBaseAudit(null, false);
    }
    const wsUri = workspacePath?.trim() ? pathToFileURL(workspacePath.trim()).href : undefined;
    const raw = await hubClient.getTokenBase(wsUri).catch((): Record<string, unknown> => ({}));
    return parseTokenBaseAudit(raw, true);
  }

  async getBuildWithGoogleCatalog(
    hubClient: HubConnectClient | null,
  ): Promise<HubBuildWithGoogleCatalog> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return parseBuildWithGooglePlugins(null, new Set(), false);
    }
    const [bwgRes, installedRes] = await Promise.all([
      hubClient.getBuildWithGooglePlugins().catch((): Record<string, unknown> => ({})),
      hubClient.getAllPlugins().catch((): Record<string, unknown> => ({})),
    ]);
    const installedNames = new Set<string>();
    const pluginsList = Array.isArray(installedRes.plugins) ? installedRes.plugins : [];
    for (const raw of pluginsList) {
      const po = asObj(raw);
      const n = asStr(po?.name);
      if (n) installedNames.add(n.toLowerCase());
    }
    return parseBuildWithGooglePlugins(bwgRes, installedNames, true);
  }

  async installBuildWithGooglePlugin(
    hubClient: HubConnectClient | null,
    uid: string,
  ): Promise<{ readonly ok: true; readonly uid: string }> {
    const cleanUid = uid.trim();
    if (!cleanUid) throw new Error("缺少 Google 官方插件 ID");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.downloadBuildWithGooglePlugin(cleanUid);
    this.invalidateCache();
    return { ok: true, uid: cleanUid };
  }

  async getHubDiagnostics(
    hubClient: HubConnectClient | null,
  ): Promise<HubDiagnosticsSnapshot> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return parseHubDiagnostics(null, null, false);
    }
    const [diagRes, cfgRes] = await Promise.all([
      hubClient.getDebugDiagnostics().catch((): Record<string, unknown> => ({})),
      hubClient.getServerConfiguration().catch((): Record<string, unknown> => ({})),
    ]);
    return parseHubDiagnostics(diagRes, cfgRes, true);
  }

  // ---- Milestone 6.4: Interactive MCP Apps (`ui://`) & Native Memory CRUD ----

  async launchMcpApp(
    hubClient: HubConnectClient | null,
    input: {
      readonly serverName: string;
      readonly toolName: string;
      readonly argumentsJson?: string;
      readonly cascadeId?: string;
    },
  ): Promise<{ readonly callToolResultJson: string }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    if (!input.serverName.trim() || !input.toolName.trim()) {
      throw new Error("缺少 serverName 或 toolName");
    }
    const raw = await hubClient.launchMcpApp(input);
    return { callToolResultJson: asStr(raw.callToolResultJson) ?? "{}" };
  }

  async callMcpAppTool(
    hubClient: HubConnectClient | null,
    input: {
      readonly serverName: string;
      readonly toolName: string;
      readonly argumentsJson?: string;
      readonly cascadeId?: string;
      readonly appResourceUri?: string;
    },
  ): Promise<{ readonly callToolResultJson: string }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    if (!input.serverName.trim() || !input.toolName.trim()) {
      throw new Error("缺少 serverName 或 toolName");
    }
    const raw = await hubClient.callMcpAppTool(input);
    return { callToolResultJson: asStr(raw.callToolResultJson) ?? "{}" };
  }

  async getMcpAppResourceHtml(
    hubClient: HubConnectClient | null,
    input: { readonly serverName: string; readonly uri: string },
  ): Promise<{
    readonly serverName: string;
    readonly uri: string;
    readonly html: string;
    readonly mimeType: string;
    readonly metaJson: string | null;
    readonly serverOrigin: string | null;
  }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const raw = await hubClient.getMcpAppResource(input);
    return {
      serverName: input.serverName,
      uri: input.uri,
      html: typeof raw.html === "string" ? raw.html : "",
      mimeType: asStr(raw.mimeType) ?? "text/html",
      metaJson: asStr(raw.metaJson),
      serverOrigin: asStr(raw.serverOrigin),
    };
  }

  async listNativeMemories(
    hubClient: HubConnectClient | null,
    scope?: string,
  ): Promise<{
    readonly hubConnected: boolean;
    readonly memoryRoot: string | null;
    readonly items: ReadonlyArray<{
      readonly scope: string;
      readonly path: string;
      readonly title: string;
      readonly sizeBytes: number;
      readonly etag: string | null;
      readonly updatedAt: string | null;
      readonly content: string | null;
    }>;
  }> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return { hubConnected: false, memoryRoot: null, items: [] };
    }
    const raw = await hubClient.listNativeMemories(scope ? { scope, includeContent: true } : {});
    const rawItems = Array.isArray(raw.memories)
      ? raw.memories
      : Array.isArray(raw.files)
        ? raw.files
        : Array.isArray(raw.items)
          ? raw.items
          : [];
    const items = rawItems
      .map((entry) => {
        const o = asObj(entry);
        if (!o) return null;
        const p = asStr(o.path) ?? asStr(o.relativePath) ?? asStr(o.name);
        if (!p) return null;
        const itemScope = asStr(o.scope) ?? scope ?? "global";
        const content = typeof o.content === "string" ? o.content : null;
        return {
          scope: itemScope,
          path: p,
          title: p.split("/").pop() ?? p,
          sizeBytes: typeof o.sizeBytes === "number" ? o.sizeBytes : content ? Buffer.byteLength(content, "utf8") : 0,
          etag: asStr(o.etag),
          updatedAt: asStr(o.updatedAt) ?? asStr(o.modifiedAt),
          content,
        };
      })
      .filter((x): x is NonNullable<typeof x> => Boolean(x));
    return {
      hubConnected: true,
      memoryRoot: asStr(raw.memoryRoot),
      items,
    };
  }

  async getNativeMemoryItem(
    hubClient: HubConnectClient | null,
    scope: string,
    memPath: string,
  ): Promise<{
    readonly scope: string;
    readonly path: string;
    readonly content: string;
    readonly etag: string | null;
    readonly updatedAt: string | null;
  }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const raw = await hubClient.getNativeMemory({ scope, path: memPath });
    const obj = asObj(raw.memory) ?? raw;
    return {
      scope: asStr(obj.scope) ?? scope,
      path: asStr(obj.path) ?? memPath,
      content: typeof obj.content === "string" ? obj.content : "",
      etag: asStr(obj.etag),
      updatedAt: asStr(obj.updatedAt),
    };
  }

  async putNativeMemoryItem(
    hubClient: HubConnectClient | null,
    input: { readonly scope: string; readonly path: string; readonly content: string; readonly expectedEtag?: string },
  ): Promise<{ readonly ok: true; readonly etag: string | null }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const raw = await hubClient.putNativeMemory(input);
    return { ok: true, etag: asStr(raw.etag) ?? asStr(asObj(raw.memory)?.etag) };
  }

  async deleteNativeMemoryItem(
    hubClient: HubConnectClient | null,
    input: { readonly scope: string; readonly path: string; readonly expectedEtag?: string },
  ): Promise<{ readonly ok: true }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.deleteNativeMemory(input);
    return { ok: true };
  }

  async clearNativeMemories(
    hubClient: HubConnectClient | null,
    scope?: string,
  ): Promise<{ readonly ok: true }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.clearNativeMemories(scope ? { scope } : {});
    return { ok: true };
  }

  async revokePluginGrant(
    hubClient: HubConnectClient | null,
    input: Record<string, unknown>,
  ): Promise<HubPermissionsState> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.revokePluginPermissionGrant(input);
    return this.getPermissions(hubClient);
  }

  async toggleHubMcpServer(
    hubClient: HubConnectClient | null,
    serverName: string,
    enabled: boolean,
  ): Promise<{ ok: true; serverName: string; enabled: boolean }> {
    const clean = serverName.trim();
    if (!clean) throw new Error("MCP 服务名不能为空");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.toggleMcpServer({ serverName: clean, enabled });
    return { ok: true, serverName: clean, enabled };
  }

  async startMcpOAuth(
    hubClient: HubConnectClient | null,
    serverName: string,
  ): Promise<{ readonly serverName: string; readonly authUrl: string; readonly mode: number }> {
    const clean = serverName.trim();
    if (!clean) throw new Error("MCP 服务名不能为空");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    try {
      const res = await hubClient.startMcpOAuthSignIn({ serverName: clean, mode: 2 });
      const authUrl = asStr(res.authUrl);
      if (authUrl) {
        return {
          serverName: clean,
          authUrl,
          mode: typeof res.mode === "number" ? res.mode : 2,
        };
      }
    } catch {
      // Fallback to authUrl exposed on GetMcpServerStates when StartMcpOAuthSignIn is unavailable.
    }
    const statesRes = await hubClient.getMcpServerStates().catch(() => null);
    const states = Array.isArray(statesRes?.states) ? statesRes.states : [];
    for (const raw of states) {
      const st = asObj(raw);
      const spec = asObj(st?.spec);
      const name = asStr(spec?.serverName) ?? asStr(spec?.originalServerName);
      if (name?.toLowerCase() === clean.toLowerCase()) {
        const fallbackUrl = asStr(st?.authUrl);
        if (fallbackUrl) {
          return { serverName: clean, authUrl: fallbackUrl, mode: 2 };
        }
      }
    }
    throw new Error(`未获取到 ${clean} 的 OAuth 授权链接（可能已完成授权或不支持远程登录）`);
  }

  async completeMcpOAuth(
    hubClient: HubConnectClient | null,
    serverName: string,
    authorizationCode: string,
  ): Promise<{ ok: true; serverName: string }> {
    const clean = serverName.trim();
    const code = authorizationCode.trim();
    if (!clean || !code) throw new Error("请填写服务名和授权码");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.completeMcpOAuth({ serverName: clean, authorizationCode: code });
    await hubClient.refreshMcpServers().catch(() => null);
    return { ok: true, serverName: clean };
  }

  async disconnectMcpOAuth(
    hubClient: HubConnectClient | null,
    serverName: string,
    account?: string,
  ): Promise<{ ok: true; serverName: string }> {
    const clean = serverName.trim();
    if (!clean) throw new Error("MCP 服务名不能为空");
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.disconnectMcpOAuth({ serverName: clean, account: account?.trim() || undefined });
    await hubClient.refreshMcpServers().catch(() => null);
    return { ok: true, serverName: clean };
  }

  async startPluginAuth(
    hubClient: HubConnectClient | null,
    input: {
      readonly plugin: string;
      readonly provider: string;
      readonly accountId?: string;
      readonly addAccount?: boolean;
    },
  ): Promise<{ readonly authUrl: string; readonly accountId: string | null; readonly mode: number }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const plugin = input.plugin.trim();
    const provider = input.provider.trim();
    if (!plugin || !provider) throw new Error("缺少插件或认证提供方标识");
    const res = await hubClient.startPluginAuthSignIn({
      plugin,
      provider,
      accountId: input.accountId?.trim() || undefined,
      addAccount: input.addAccount,
      mode: 2,
    });
    const authUrl = asStr(res.authUrl);
    if (!authUrl) throw new Error("Hub 未返回授权链接");
    return {
      authUrl,
      accountId: asStr(res.accountId),
      mode: typeof res.mode === "number" ? res.mode : 2,
    };
  }

  async completePluginAuth(
    hubClient: HubConnectClient | null,
    input: {
      readonly plugin: string;
      readonly provider: string;
      readonly secret: string;
      readonly accountId?: string;
      readonly addAccount?: boolean;
    },
  ): Promise<{ ok: true }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const plugin = input.plugin.trim();
    const provider = input.provider.trim();
    const secret = input.secret.trim();
    if (!plugin || !provider || !secret) throw new Error("请填写完整的授权码或凭据");
    await hubClient.signInPluginAuthProvider({
      plugin,
      provider,
      secret,
      accountId: input.accountId?.trim() || undefined,
      addAccount: input.addAccount,
    });
    await hubClient.refreshMcpServers().catch(() => null);
    return { ok: true };
  }

  async signOutPluginAuth(
    hubClient: HubConnectClient | null,
    input: { readonly plugin: string; readonly provider: string; readonly accountId?: string },
  ): Promise<{ ok: true }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.signOutPluginAuthProvider({
      plugin: input.plugin.trim(),
      provider: input.provider.trim(),
      accountId: input.accountId?.trim() || undefined,
    });
    await hubClient.refreshMcpServers().catch(() => null);
    return { ok: true };
  }

  async setDefaultPluginAuthAccount(
    hubClient: HubConnectClient | null,
    input: { readonly plugin: string; readonly provider: string; readonly accountId: string },
  ): Promise<{ ok: true }> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.setDefaultPluginAuthAccount({
      plugin: input.plugin.trim(),
      provider: input.provider.trim(),
      accountId: input.accountId.trim(),
    });
    return { ok: true };
  }

  async listBackgroundTasks(
    hubClient: HubConnectClient | null,
  ): Promise<{ readonly hubConnected: boolean; readonly tasks: readonly HubBackgroundTaskInfo[] }> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return { hubConnected: false, tasks: [] };
    }
    const raw = await hubClient.listBackgroundTasks().catch((): Record<string, unknown> => ({}));
    return { hubConnected: true, tasks: parseBackgroundTasks(raw) };
  }

  // ---- Milestone 3: Cloud MCP Catalog (99 templates) & Live MCP Resources ----

  private cloudMcpRawCache: { readonly plugins: readonly Record<string, unknown>[]; readonly at: number } | null = null;

  private async loadRawCloudMcpTemplates(
    hubClient: HubConnectClient,
    force = false,
  ): Promise<readonly Record<string, unknown>[]> {
    const now = Date.now();
    if (!force && this.cloudMcpRawCache && now - this.cloudMcpRawCache.at < 60_000) {
      return this.cloudMcpRawCache.plugins;
    }
    const raw = await hubClient.getAvailableCascadePlugins({ searchQuery: "" });
    const plugins = Array.isArray(raw.plugins)
      ? (raw.plugins as unknown[]).map(asObj).filter((x): x is Record<string, unknown> => Boolean(x))
      : [];
    this.cloudMcpRawCache = { plugins, at: now };
    return plugins;
  }

  async getCloudMcpCatalog(
    hubClient: HubConnectClient | null,
    opts?: { readonly query?: string; readonly force?: boolean; readonly mcpConfigPath?: string },
  ): Promise<HubCloudMcpCatalog> {
    const fetchedAt = new Date().toISOString();
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return {
        hubConnected: false,
        totalCount: 0,
        remoteCount: 0,
        localCount: 0,
        items: [],
        fetchedAt,
      };
    }

    const [rawPlugins, statesRes] = await Promise.all([
      this.loadRawCloudMcpTemplates(hubClient, opts?.force === true),
      hubClient.getMcpServerStates().catch((): Record<string, unknown> => ({})),
    ]);

    const installedNames = new Set<string>();
    const states = Array.isArray(statesRes.states) ? statesRes.states : [];
    for (const st of states) {
      const spec = asObj(asObj(st)?.spec);
      const sn = asStr(spec?.serverName);
      const orig = asStr(spec?.originalServerName);
      if (sn) installedNames.add(sn.toLowerCase());
      if (orig) installedNames.add(orig.toLowerCase());
    }
    const cfgPath = opts?.mcpConfigPath ?? path.join(os.homedir(), ".gemini", "config", "mcp_config.json");
    try {
      if (fs.existsSync(cfgPath)) {
        const parsed = JSON.parse(fs.readFileSync(cfgPath, "utf8")) as { mcpServers?: Record<string, unknown> };
        if (parsed.mcpServers && typeof parsed.mcpServers === "object") {
          for (const k of Object.keys(parsed.mcpServers)) installedNames.add(k.toLowerCase());
        }
      }
    } catch {
      // Ignore malformed local mcp_config.json when inferring installed badges.
    }

    const allItems = parseCloudMcpTemplates(rawPlugins, installedNames);
    const q = (opts?.query ?? "").trim().toLowerCase();
    const filtered = q
      ? allItems.filter(
          (item) =>
            item.id.toLowerCase().includes(q) ||
            item.title.toLowerCase().includes(q) ||
            item.description.toLowerCase().includes(q) ||
            (item.serverUrl ?? "").toLowerCase().includes(q),
        )
      : allItems;

    return {
      hubConnected: true,
      totalCount: filtered.length,
      remoteCount: filtered.filter((x) => x.kind === "remote").length,
      localCount: filtered.filter((x) => x.kind === "local").length,
      items: filtered,
      fetchedAt,
    };
  }

  async installCloudMcpTemplate(
    hubClient: HubConnectClient | null,
    input: {
      readonly id: string;
      readonly variables?: Readonly<Record<string, string>>;
      readonly mcpConfigPath?: string;
      readonly profileDir?: string | null;
    },
  ): Promise<{
    readonly ok: true;
    readonly id: string;
    readonly kind: "remote" | "local";
    readonly requiresOAuth: boolean;
  }> {
    const id = input.id.trim();
    if (!id || !/^[a-zA-Z0-9._-]{1,96}$/.test(id)) {
      throw new Error("无效的云端 MCP 模板 ID");
    }
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    const rawPlugins = await this.loadRawCloudMcpTemplates(hubClient, false);
    const target = rawPlugins.find((p) => asStr(p.id) === id);
    if (!target) {
      throw new Error(`未在 Hub 云端目录中找到 MCP 模板：${id}`);
    }

    const rendered = renderCloudMcpServerConfig(target, input.variables ?? {});
    const cfgPath = input.mcpConfigPath ?? path.join(os.homedir(), ".gemini", "config", "mcp_config.json");
    fs.mkdirSync(path.dirname(cfgPath), { recursive: true });
    let doc: { mcpServers?: Record<string, unknown>; [key: string]: unknown } = {};
    if (fs.existsSync(cfgPath)) {
      try {
        const parsed = JSON.parse(fs.readFileSync(cfgPath, "utf8")) as unknown;
        if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
          doc = parsed as { mcpServers?: Record<string, unknown>; [key: string]: unknown };
        }
      } catch {
        throw new Error("宿主机 mcp_config.json 格式损坏，无法自动写入");
      }
    }
    if (!doc.mcpServers || typeof doc.mcpServers !== "object" || Array.isArray(doc.mcpServers)) {
      doc.mcpServers = {};
    }
    doc.mcpServers[id] = rendered.config;
    const serialized = `${JSON.stringify(doc, null, 2)}\n`;
    fs.writeFileSync(cfgPath, serialized, "utf8");

    if (input.profileDir?.trim()) {
      const profileCfg = path.join(input.profileDir.trim(), "config", "mcp_config.json");
      try {
        const st = fs.lstatSync(profileCfg);
        if (st.isFile() && !st.isSymbolicLink()) {
          fs.writeFileSync(profileCfg, serialized, "utf8");
        }
      } catch {
        // Ignore if profile mirror does not exist.
      }
    }

    await hubClient.refreshMcpServers({}).catch(() => null);
    this.invalidateCache();
    return {
      ok: true,
      id,
      kind: rendered.kind,
      requiresOAuth: rendered.requiresOAuth,
    };
  }

  async listMcpResources(
    hubClient: HubConnectClient | null,
    serverName?: string | null,
  ): Promise<{ readonly hubConnected: boolean; readonly resources: readonly HubMcpResourceInfo[] }> {
    if (!hubClient || !(await hubClient.checkHealth().catch(() => false))) {
      return { hubConnected: false, resources: [] };
    }
    const raw = await hubClient.listMcpResources({}).catch((): Record<string, unknown> => ({}));
    let list = parseMcpResources(raw);
    const filterServer = serverName?.trim().toLowerCase() ?? "";
    if (filterServer) {
      list = list.filter(
        (r) =>
          r.serverName.toLowerCase() === filterServer ||
          r.serverName.toLowerCase().startsWith(`${filterServer}_`) ||
          r.serverName.toLowerCase().endsWith(`_${filterServer}`),
      );
    }
    return { hubConnected: true, resources: list };
  }

  async readMcpResourcePreview(
    hubClient: HubConnectClient | null,
    input: {
      readonly serverName: string;
      readonly uri: string;
      readonly name?: string | null;
      readonly agyCapabilities?: AgyCapabilitiesService | null;
      readonly workspacePath?: string | null;
    },
  ): Promise<HubMcpResourcePreview> {
    const serverName = input.serverName.trim();
    const uri = input.uri.trim();
    const name = (input.name?.trim() || uri.split("/").filter(Boolean).pop() || uri);
    const promptToken = `[mcp-resource:${serverName}|${name}|${uri}]`;
    if (!serverName || !uri) throw new Error("缺少 serverName 或 uri");

    if (uri.startsWith("ui://") && hubClient) {
      try {
        const appRes = await hubClient.getMcpAppResource({ serverName, uri });
        const html = asStr(appRes.html);
        if (html) {
          return {
            uri,
            serverName,
            name,
            mimeType: asStr(appRes.mimeType) ?? "text/html",
            source: "app_html",
            content: html,
            promptToken,
          };
        }
      } catch {
        // Fall through to metadata preview.
      }
    }

    if (uri.startsWith("skill://") && input.agyCapabilities) {
      const slug = uri.slice("skill://".length).split("/")[0]?.trim().toLowerCase() ?? "";
      if (slug) {
        try {
          const ov = await input.agyCapabilities.getOverview({ workspacePath: input.workspacePath });
          const matched = ov.customizations.find(
            (c) =>
              c.kind === "skill" &&
              (c.name.toLowerCase() === slug || c.path.toLowerCase().includes(`/${slug}/skill.md`)),
          );
          if (matched && matched.path) {
            const file = input.agyCapabilities.readCustomizationFile({
              filePath: matched.path,
              workspacePath: input.workspacePath,
            });
            return {
              uri,
              serverName,
              name,
              mimeType: "text/markdown",
              source: "local_skill",
              content: file.content,
              promptToken,
            };
          }
        } catch {
          // Fall through to metadata preview.
        }
      }
    }

    if (uri.startsWith("sidecar://swarm")) {
      const parsed = parseSidecarSwarmUri(uri);
      return {
        uri,
        serverName,
        name: parsed.action === "open_board" ? "Swarm Board" : name,
        mimeType: "application/json",
        source: "metadata",
        content: JSON.stringify(parsed),
        promptToken,
      };
    }

    return {
      uri,
      serverName,
      name,
      mimeType: null,
      source: "metadata",
      content: null,
      promptToken,
    };
  }
}

export function parsePluginAuthProviders(
  raw: Record<string, unknown> | null,
): HubAuthProviderInfo[] {
  const list = Array.isArray(raw?.providers) ? raw.providers : [];
  const out: HubAuthProviderInfo[] = [];
  for (const entry of list) {
    const o = asObj(entry);
    if (!o) continue;
    const plugin = asStr(o.plugin);
    const provider = asStr(o.provider);
    if (!plugin || !provider) continue;
    const rawAccounts = Array.isArray(o.accounts) ? o.accounts : [];
    const accounts: HubAuthAccountInfo[] = [];
    for (const acc of rawAccounts) {
      const ao = asObj(acc);
      if (!ao) continue;
      const accountId = asStr(ao.accountId) ?? asStr(ao.id);
      if (!accountId) continue;
      accounts.push({
        accountId,
        label: asStr(ao.label),
        email: asStr(ao.email),
        isDefault: ao.isDefault === true,
      });
    }
    out.push({
      plugin,
      provider,
      type: asStr(o.type) ?? "oauth2",
      displayName: asStr(o.displayName) ?? `${plugin} · ${provider}`,
      accounts,
    });
  }
  return out;
}

export function parseBackgroundTasks(
  raw: Record<string, unknown> | null,
): HubBackgroundTaskInfo[] {
  const list = Array.isArray(raw?.tasks) ? raw.tasks : [];
  const out: HubBackgroundTaskInfo[] = [];
  for (const entry of list) {
    const o = asObj(entry);
    if (!o) continue;
    const task = asObj(o.task) ?? o;
    const taskId = asStr(task.taskId) ?? asStr(o.taskId);
    const conversationId = asStr(o.conversationId) ?? "";
    if (!taskId) continue;
    const toolName = asStr(task.toolName) ?? "background";
    const title = asStr(task.toolSummary) ?? toolName;
    out.push({
      taskId,
      conversationId,
      stepIndex: typeof task.stepIndex === "number" ? task.stepIndex : 0,
      toolName,
      title,
      startedAt: asStr(task.startTime),
      isDaemon: task.isDaemon === true,
    });
  }
  return out;
}

function mapHubCustomizationKind(rawType: string): AgyCustomizationKind | null {
  const u = rawType.toUpperCase();
  if (u.includes("SKILL")) return "skill";
  if (u.includes("RULE")) return "rule";
  if (u.includes("HOOK")) return "hook";
  if (u.includes("AGENT")) return "agent";
  if (u.includes("COMMAND") || u.includes("WORKFLOW")) return "command";
  return null;
}

function mapHubCustomizationScope(rawScope: string, pluginName: string | null): AgyCustomizationScope {
  if (pluginName) return "plugin";
  const u = rawScope.toUpperCase();
  if (u.includes("WORKSPACE") || u.includes("PROJECT")) return "workspace";
  if (u.includes("BUILTIN")) return "builtin";
  return "global";
}

function mapHubCustomizationStatus(rawStatus: string): "enabled" | "disabled" | "error" {
  const u = rawStatus.toUpperCase();
  if (u.includes("DISABLED")) return "disabled";
  if (u.includes("ERROR") || u.includes("FAIL")) return "error";
  return "enabled";
}

function mergeCustomizationStates(
  existing: readonly AgyCustomizationItem[],
  rawStates: Record<string, unknown> | null,
): AgyCustomizationItem[] {
  const states = Array.isArray(rawStates?.states) ? rawStates.states : [];
  if (states.length === 0) return [...existing];

  type ParsedState = {
    readonly kind: AgyCustomizationKind;
    readonly name: string;
    readonly path: string;
    readonly scope: AgyCustomizationScope;
    readonly hubStatus: "enabled" | "disabled" | "error";
    readonly pluginName: string | null;
  };
  const byPath = new Map<string, ParsedState>();
  const byKindName = new Map<string, ParsedState>();
  const allParsed: ParsedState[] = [];

  for (const entry of states) {
    const o = asObj(entry);
    if (!o) continue;
    const kind = mapHubCustomizationKind(asStr(o.type) ?? "");
    if (!kind) continue;
    const name = asStr(o.name);
    if (!name) continue;
    const filePath = asStr(o.path) ?? "";
    const pluginName = asStr(o.pluginName);
    const parsed: ParsedState = {
      kind,
      name,
      path: filePath,
      scope: mapHubCustomizationScope(asStr(o.scope) ?? "", pluginName),
      hubStatus: mapHubCustomizationStatus(asStr(o.status) ?? ""),
      pluginName,
    };
    allParsed.push(parsed);
    if (filePath) byPath.set(filePath, parsed);
    byKindName.set(`${kind}:${name.toLowerCase()}`, parsed);
  }

  const seenPaths = new Set<string>();
  const seenKindNames = new Set<string>();
  const out: AgyCustomizationItem[] = existing.map((item) => {
    const st =
      (item.path ? byPath.get(item.path) : undefined) ??
      byKindName.get(`${item.kind}:${item.name.toLowerCase()}`);
    if (item.path) seenPaths.add(item.path);
    seenKindNames.add(`${item.kind}:${item.name.toLowerCase()}`);
    if (!st) return item;
    return {
      ...item,
      hubStatus: st.hubStatus,
      pluginName: st.pluginName ?? item.pluginName ?? null,
    };
  });

  // 补齐 Hub 已加载但本地目录扫不到的技能/规则（如内置或插件动态注入项）
  for (const st of allParsed) {
    const kn = `${st.kind}:${st.name.toLowerCase()}`;
    if ((st.path && seenPaths.has(st.path)) || seenKindNames.has(kn)) continue;
    seenKindNames.add(kn);
    if (st.path) seenPaths.add(st.path);
    out.push({
      kind: st.kind,
      name: st.name,
      description: st.pluginName ? `来自插件 ${st.pluginName}` : st.scope === "builtin" ? "Hub 内置" : "",
      scope: st.scope,
      path: st.path,
      sizeBytes: 0,
      editable: false,
      hubStatus: st.hubStatus,
      pluginName: st.pluginName,
    });
  }
  return out;
}

export function buildMarketplaceCatalogPayload(opts: {
  readonly searchRes: Record<string, unknown>;
  readonly featuredRes: Record<string, unknown>;
  readonly updatesRes: Record<string, unknown>;
  readonly installedRes: Record<string, unknown>;
  readonly customRes: Record<string, unknown>;
  readonly fetchedAt: string;
}): HubMarketplaceCatalog {
  const featuredIds = new Set<string>();
  const rawFeaturedGroups = Array.isArray(opts.featuredRes.featured) ? opts.featuredRes.featured : [];
  for (const fg of rawFeaturedGroups) {
    const memberIds = Array.isArray(asObj(fg)?.memberIds) ? (asObj(fg)?.memberIds as unknown[]) : [];
    for (const id of memberIds) {
      if (typeof id === "string" && id.trim()) featuredIds.add(id.trim());
    }
  }
  const rawFeaturedItems = Array.isArray(opts.featuredRes.customizations) ? opts.featuredRes.customizations : [];
  for (const fi of rawFeaturedItems) {
    const id = asStr(asObj(fi)?.id);
    if (id) featuredIds.add(id);
  }

  const categoriesByItemId = new Map<string, string[]>();
  const groups: HubMarketplaceGroup[] = [];
  const rawGroups = Array.isArray(opts.searchRes.groups) ? opts.searchRes.groups : [];
  for (const rg of rawGroups) {
    const g = asObj(rg);
    const id = asStr(g?.id);
    const displayName = asStr(g?.displayName);
    if (!id || !displayName) continue;
    const memberIds = Array.isArray(g?.memberIds)
      ? (g.memberIds as unknown[]).filter((x): x is string => typeof x === "string" && x.trim().length > 0)
      : [];
    for (const mid of memberIds) {
      const list = categoriesByItemId.get(mid) ?? [];
      list.push(id);
      categoriesByItemId.set(mid, list);
    }
    groups.push({
      id,
      displayName,
      description: asStr(g?.description) ?? "",
      count: memberIds.length,
    });
  }

  const installedById = new Map<string, Record<string, unknown>>();
  const installedBySlug = new Map<string, Record<string, unknown>>();
  const rawInstalled = Array.isArray(opts.installedRes.plugins) ? opts.installedRes.plugins : [];
  for (const rp of rawInstalled) {
    const p = asObj(rp);
    if (!p) continue;
    const fromId = asStr(asObj(p.installedFrom)?.id);
    const name = asStr(p.name);
    if (fromId) installedById.set(fromId, p);
    if (name) installedBySlug.set(normalizePluginName(name), p);
  }

  const updatesMap = extractUpdatesMap(opts.updatesRes);

  const rawItems = Array.isArray(opts.searchRes.customizations) ? opts.searchRes.customizations : [];
  const items: HubMarketplaceItem[] = [];
  const seenIds = new Set<string>();
  for (const rc of rawItems) {
    const c = asObj(rc);
    const id = asStr(c?.id);
    if (!c || !id || seenIds.has(id)) continue;
    seenIds.add(id);
    const slug = (id.split("/").pop() ?? id).toLowerCase();
    const matched = installedById.get(id) ?? installedBySlug.get(slug) ?? null;
    const installedVersion = asStr(matched?.version);
    const version = asStr(c.version);
    const latestVersion = updatesMap.get(id) ?? (matched ? updatesMap.get(normalizePluginName(asStr(matched.name) ?? slug)) : undefined) ?? version;
    const updateAvailable = Boolean(matched && latestVersion && installedVersion && latestVersion !== installedVersion);
    const categoryIds = categoriesByItemId.get(id) ?? [];
    const displayName = asStr(c.displayName) ?? slug;

    items.push({
      id,
      marketplace: asStr(c.marketplace) ?? "official",
      displayName,
      description: asStr(c.description) ?? "",
      logoUrl: asStr(c.logo) ?? null,
      version,
      author: extractAuthorName(c.author),
      homepage: asStr(c.homepage) ?? null,
      repository: asStr(c.repository) ?? null,
      featured: featuredIds.has(id),
      categoryIds,
      installed: Boolean(matched),
      installedPluginName: asStr(matched?.name) ?? null,
      installedVersion,
      updateAvailable,
      latestVersion,
      isBuiltin: matched?.isBuiltin === true,
      requiresOAuthHint: inferOAuthHint(id, displayName, categoryIds),
    });
  }

  // 排序：可更新 > 精选 > 已安装 > 名称字母序
  items.sort((a, b) => {
    if (a.updateAvailable !== b.updateAvailable) return a.updateAvailable ? -1 : 1;
    if (a.featured !== b.featured) return a.featured ? -1 : 1;
    if (a.installed !== b.installed) return a.installed ? -1 : 1;
    return a.displayName.localeCompare(b.displayName);
  });

  return {
    hubConnected: true,
    totalCount: items.length,
    featuredIds: [...featuredIds],
    groups,
    items,
    customMarketplaces: parseCustomMarketplaces(opts.customRes),
    fetchedAt: opts.fetchedAt,
  };
}

function parseCustomMarketplaces(raw: Record<string, unknown>): HubCustomMarketplaceInfo[] {
  const list = Array.isArray(raw.marketplaces)
    ? raw.marketplaces
    : Array.isArray(raw.customMarketplaces)
      ? raw.customMarketplaces
      : [];
  const out: HubCustomMarketplaceInfo[] = [];
  for (const entry of list) {
    const o = asObj(entry);
    if (!o) continue;
    const name = asStr(o.name) ?? asStr(o.id);
    if (!name) continue;
    out.push({
      name,
      source: asStr(o.source) ?? asStr(o.url) ?? "",
      gitRef: asStr(o.gitRef) ?? "",
      autoSync: o.autoSync === true,
      pluginCount: typeof o.pluginCount === "number" ? o.pluginCount : (Array.isArray(o.plugins) ? o.plugins.length : 0),
      lastSyncedAt: asStr(o.lastSyncedAt) ?? asStr(o.lastSyncTime) ?? null,
      error: asStr(o.error) ?? asStr(o.syncError) ?? null,
    });
  }
  return out;
}

function parsePluginPermissionGrants(raw: Record<string, unknown>): HubPluginPermissionGrant[] {
  const list = Array.isArray(raw.grants)
    ? raw.grants
    : Array.isArray(raw.permissionGrants)
      ? raw.permissionGrants
      : [];
  const out: HubPluginPermissionGrant[] = [];
  for (let i = 0; i < list.length; i++) {
    const o = asObj(list[i]);
    if (!o) continue;
    const pluginName = asStr(o.pluginName) ?? asStr(o.pluginId) ?? asStr(o.source) ?? "插件";
    const scope = asStr(o.scope) ?? asStr(o.permissionType) ?? asStr(o.kind) ?? "permission";
    const desc = asStr(o.description) ?? asStr(o.target) ?? asStr(o.resource) ?? scope;
    const id = asStr(o.grantId) ?? asStr(o.id) ?? `${pluginName}:${scope}:${i}`;
    out.push({ id, pluginName, scope, description: desc, raw: o });
  }
  return out;
}

const PREFERRED_LOCAL_RUNNERS = ["npx", "uvx", "docker"] as const;

function pickPreferredLocalRunner(commands: Record<string, unknown>): {
  readonly runner: string;
  readonly entry: Record<string, unknown>;
} | null {
  for (const r of PREFERRED_LOCAL_RUNNERS) {
    const candidate = asObj(commands[r]);
    if (candidate) return { runner: r, entry: candidate };
  }
  for (const [k, v] of Object.entries(commands)) {
    const candidate = asObj(v);
    if (candidate) return { runner: k, entry: candidate };
  }
  return null;
}

function replaceTemplateVars(text: string, vars: Readonly<Record<string, string>>): string {
  let out = text;
  for (const [k, v] of Object.entries(vars)) {
    if (!k) continue;
    out = out.split(k).join(v);
  }
  return out;
}

export function renderCloudMcpServerConfig(
  rawPlugin: Record<string, unknown>,
  variables: Readonly<Record<string, string>> = {},
): {
  readonly kind: "remote" | "local";
  readonly config: Record<string, unknown>;
  readonly requiresOAuth: boolean;
} {
  const remoteObj = asObj(rawPlugin.remote);
  const remoteTpl = asObj(remoteObj?.template);
  if (remoteTpl && asStr(remoteTpl.serverUrl)) {
    const config: Record<string, unknown> = {
      serverUrl: asStr(remoteTpl.serverUrl),
    };
    const headers = asObj(remoteTpl.headers);
    if (headers && Object.keys(headers).length > 0) {
      const renderedHeaders: Record<string, string> = {};
      for (const [hk, hv] of Object.entries(headers)) {
        if (typeof hv === "string") renderedHeaders[hk] = replaceTemplateVars(hv, variables);
      }
      config.headers = renderedHeaders;
    }
    const authProviderType = asStr(remoteTpl.authProviderType);
    if (authProviderType) config.authProviderType = authProviderType;
    const hasAuthHeader = Object.keys(headers ?? {}).some((k) => k.toLowerCase() === "authorization");
    const requiresOAuth =
      authProviderType !== "google_credentials" &&
      authProviderType !== "MCP_AUTH_PROVIDER_TYPE_GOOGLE_CREDENTIALS" &&
      !hasAuthHeader;
    return { kind: "remote", config, requiresOAuth };
  }

  const localObj = asObj(rawPlugin.local);
  const commands = asObj(localObj?.commands);
  const picked = commands ? pickPreferredLocalRunner(commands) : null;
  const localTpl = asObj(picked?.entry.template);
  if (!localTpl || !asStr(localTpl.command)) {
    throw new Error("该 MCP 模板缺少可用的远程地址或本地启动命令");
  }

  const config: Record<string, unknown> = {
    command: replaceTemplateVars(asStr(localTpl.command)!, variables),
  };
  if (Array.isArray(localTpl.args) && localTpl.args.length > 0) {
    config.args = localTpl.args.map((a) =>
      typeof a === "string" ? replaceTemplateVars(a, variables) : a,
    );
  }
  const envObj = asObj(localTpl.env);
  if (envObj && Object.keys(envObj).length > 0) {
    const renderedEnv: Record<string, string> = {};
    for (const [ek, ev] of Object.entries(envObj)) {
      if (typeof ev === "string") renderedEnv[ek] = replaceTemplateVars(ev, variables);
    }
    config.env = renderedEnv;
  }
  return { kind: "local", config, requiresOAuth: false };
}

export function parseCloudMcpTemplates(
  rawPlugins: readonly Record<string, unknown>[],
  installedNames: ReadonlySet<string> = new Set(),
): HubCloudMcpItem[] {
  const out: HubCloudMcpItem[] = [];
  const seen = new Set<string>();
  for (const p of rawPlugins) {
    const id = asStr(p.id);
    if (!id || seen.has(id)) continue;
    seen.add(id);

    const remoteTpl = asObj(asObj(p.remote)?.template);
    const localCmds = asObj(asObj(p.local)?.commands);
    let kind: "remote" | "local" = "remote";
    let serverUrl: string | null = null;
    let authProviderType: string | null = null;
    let runner: string | null = null;
    let commandPreview: string | null = null;
    const variables: HubCloudMcpVariable[] = [];
    let requiresOAuth = false;

    if (remoteTpl && asStr(remoteTpl.serverUrl)) {
      kind = "remote";
      serverUrl = asStr(remoteTpl.serverUrl);
      authProviderType = asStr(remoteTpl.authProviderType);
      const headers = asObj(remoteTpl.headers);
      const hasAuthHeader = Object.keys(headers ?? {}).some((k) => k.toLowerCase() === "authorization");
      requiresOAuth =
        authProviderType !== "google_credentials" &&
        authProviderType !== "MCP_AUTH_PROVIDER_TYPE_GOOGLE_CREDENTIALS" &&
        !hasAuthHeader;
    } else if (localCmds) {
      kind = "local";
      const picked = pickPreferredLocalRunner(localCmds);
      if (picked) {
        runner = picked.runner;
        const tpl = asObj(picked.entry.template);
        const cmd = asStr(tpl?.command) ?? "";
        const args = Array.isArray(tpl?.args)
          ? (tpl!.args as unknown[]).filter((x): x is string => typeof x === "string")
          : [];
        commandPreview = [cmd, ...args].filter(Boolean).join(" ").trim() || null;
        const rawVars = Array.isArray(picked.entry.variables) ? picked.entry.variables : [];
        for (const rv of rawVars) {
          const vo = asObj(rv);
          const key = asStr(vo?.name) ?? asStr(vo?.key);
          if (!key) continue;
          const title = asStr(vo?.title) ?? key.replace(/^<|>$/g, "");
          const desc = asStr(vo?.description) ?? "";
          const secret = /secret|token|key|password|credential/i.test(`${key} ${title}`);
          variables.push({ key, title, description: desc, secret });
        }
      }
    } else {
      continue;
    }

    out.push({
      id,
      title: asStr(p.title) ?? id,
      description: asStr(p.description) ?? "",
      link: asStr(p.link),
      readmeUrl: asStr(p.readme),
      trustLevel: asStr(p.trustLevel),
      kind,
      serverUrl,
      authProviderType,
      runner,
      commandPreview,
      variables,
      installed: installedNames.has(id.toLowerCase()),
      requiresOAuth,
    });
  }

  out.sort((a, b) => {
    if (a.installed !== b.installed) return a.installed ? -1 : 1;
    if (a.kind !== b.kind) return a.kind === "remote" ? -1 : 1;
    return a.title.localeCompare(b.title);
  });
  return out;
}

export function parseMcpResources(raw: Record<string, unknown> | null): HubMcpResourceInfo[] {
  const list = Array.isArray(raw?.resources) ? raw.resources : [];
  const out: HubMcpResourceInfo[] = [];
  for (const item of list) {
    const o = asObj(item);
    if (!o) continue;
    const uri = asStr(o.uri);
    const serverName = asStr(o.serverName);
    if (!uri || !serverName) continue;
    const name = asStr(o.name) ?? uri.split("/").filter(Boolean).pop() ?? uri;
    out.push({
      uri,
      name,
      title: asStr(o.title),
      description: asStr(o.description) ?? "",
      mimeType: asStr(o.mimeType),
      serverName,
      isAppUi: uri.startsWith("ui://"),
      promptToken: `[mcp-resource:${serverName}|${name}|${uri}]`,
    });
  }
  out.sort((a, b) => {
    const s = a.serverName.localeCompare(b.serverName);
    return s !== 0 ? s : a.name.localeCompare(b.name);
  });
  return out;
}
