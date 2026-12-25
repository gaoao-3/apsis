import type {
  AgyCapabilitiesOverview,
  AgyMcpRuntimeStatus,
  AgyMcpServerInfo,
  AgyPluginInfo,
} from "../agy/AgyCapabilitiesService.ts";
import type { HubConnectClient } from "./HubConnectClient.ts";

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

export interface HubPermissionsState {
  readonly hubConnected: boolean;
  readonly globalPreset: string | null;
  readonly availablePresets: readonly HubPermissionPresetOption[];
  readonly pluginGrants: readonly HubPluginPermissionGrant[];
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
  },
): AgyCapabilitiesOverview {
  const updatesMap = extractUpdatesMap(hubData.pluginUpdates ?? null);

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
    const parsed = {
      serverName,
      pluginName,
      runtimeStatus: normalizeMcpRuntimeStatus(st.status),
      serverVersion: asStr(serverInfo?.version),
      toolsCount: toolNames.length,
      toolNames,
      toolErrors,
      scope: asStr(spec?.customizationScope) ?? "global",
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
      runtimeStatus: st.runtimeStatus,
      serverVersion: st.serverVersion,
      toolsCount: st.toolsCount,
      toolNames: st.toolNames,
      toolErrors: st.toolErrors,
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

  const globalPreset = asStr(hubData.permissionSettings?.globalPreset);

  return {
    ...overview,
    mcpServers: enrichedMcps.sort((a, b) => a.name.localeCompare(b.name)),
    plugins: enrichedPlugins.sort((a, b) => a.name.localeCompare(b.name)),
    hubConnected: true,
    hubPermissionPreset: globalPreset,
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

    const [mcpStates, allPlugins, pluginUpdates, permissionSettings] = await Promise.all([
      hubClient.getMcpServerStates().catch(() => null),
      hubClient.getAllPlugins().catch(() => null),
      hubClient.getMarketplacePluginUpdates().catch(() => null),
      hubClient.getPermissionSettings().catch(() => null),
    ]);
    return mergeHubCapabilitiesData(overview, {
      mcpStates,
      allPlugins,
      pluginUpdates,
      permissionSettings,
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
      pluginGrants: parsePluginPermissionGrants(grantsRes),
    };
  }

  async updateGlobalPermissionPreset(
    hubClient: HubConnectClient | null,
    preset: string,
  ): Promise<HubPermissionsState> {
    const clean = preset.trim();
    if (!ALLOWED_PERMISSION_PRESETS.has(clean)) {
      throw new Error(`不支持的权限预设: ${clean}`);
    }
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    // 官方 main.js UpdatePermissionSettingsRequest 字段名为 `preset`
    await hubClient.updatePermissionSettings({ preset: clean });
    return this.getPermissions(hubClient);
  }

  async revokePluginGrant(
    hubClient: HubConnectClient | null,
    input: Record<string, unknown>,
  ): Promise<HubPermissionsState> {
    if (!hubClient) throw new Error("Antigravity Hub 未启用");
    await hubClient.revokePluginPermissionGrant(input);
    return this.getPermissions(hubClient);
  }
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
