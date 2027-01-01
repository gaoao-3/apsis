import type {
  BootstrapResponse,
  SavedSessionCreds,
  ThreadSummary,
} from "../types/api";
import type { WsConnectionStatus } from "./ws";

export const ENVIRONMENTS_STORAGE_KEY = "apsis.web.environments.v1";
export const LEGACY_CREDS_STORAGE_KEY = "apsis.web.creds.v1";

export const HOST_BADGE_COLORS = [
  "#4F46E5", // Indigo
  "#0EA5E9", // Sky
  "#10B981", // Emerald
  "#F59E0B", // Amber
  "#EC4899", // Rose
  "#8B5CF6", // Violet
] as const;

export interface SavedEnvironmentHost {
  id: string;
  baseUrl: string;
  token: string;
  hostname: string;
  deviceLabel: string;
  label: string;
  badgeColorHex: string;
  addedAt: string;
}

export interface StoredEnvironmentsState {
  hosts: SavedEnvironmentHost[];
  activeEnvId: string | null;
  scopeEnvId: string | "all";
}

export interface EnvironmentRuntimeState {
  envId: string;
  wsStatus: WsConnectionStatus;
  bootstrap: BootstrapResponse | null;
  archivedThreads: ThreadSummary[];
  latencyMs: number | null;
  lastError: string | null;
  authFailed?: boolean;
}

export interface AggregatedThreadItem {
  envId: string;
  host: SavedEnvironmentHost;
  wsStatus: WsConnectionStatus;
  thread: ThreadSummary;
}

export interface HostFleetMetrics {
  online: boolean;
  connecting: boolean;
  running: number;
  attention: number;
  threadCount: number;
  archivedCount: number;
  projectCount: number;
  latencyMs: number | null;
}

export interface FleetSummary {
  totalHosts: number;
  onlineHosts: number;
  connectingHosts: number;
  totalThreads: number;
  totalArchived: number;
  runningCount: number;
  attentionCount: number;
  perHost: Record<string, HostFleetMetrics>;
}

export function normalizeBaseUrl(url: string): string {
  return url.trim().replace(/\/+$/, "");
}

export function deriveEnvironmentId(creds: Pick<SavedSessionCreds, "environmentId" | "baseUrl">): string {
  const explicit = creds.environmentId?.trim();
  if (explicit) return explicit;
  const normalized = normalizeBaseUrl(creds.baseUrl || "");
  return normalized ? `host:${normalized}` : "host:local";
}

export function extractHostFromUrl(baseUrl: string): string {
  try {
    const parsed = new URL(baseUrl);
    return parsed.host || baseUrl;
  } catch {
    return baseUrl.replace(/^https?:\/\//i, "").replace(/\/.*$/, "") || "宿主机";
  }
}

export function displayHostName(
  host: Pick<SavedEnvironmentHost, "label" | "hostname" | "baseUrl">,
  runtimeHostname?: string | null,
): string {
  if (host.label?.trim()) return host.label.trim();
  if (runtimeHostname?.trim()) return runtimeHostname.trim();
  if (host.hostname?.trim()) return host.hostname.trim();
  return extractHostFromUrl(host.baseUrl);
}

export function pickNextBadgeColor(existingHosts: Pick<SavedEnvironmentHost, "badgeColorHex">[]): string {
  const used = new Set(existingHosts.map((h) => h.badgeColorHex.toUpperCase()));
  for (const hex of HOST_BADGE_COLORS) {
    if (!used.has(hex.toUpperCase())) return hex;
  }
  return HOST_BADGE_COLORS[existingHosts.length % HOST_BADGE_COLORS.length];
}

export function isThreadSwarmAlert(
  thread: Pick<ThreadSummary, "swarmSummary">,
): boolean {
  const sw = thread.swarmSummary;
  if (!sw) return false;
  return (
    (sw.errorCount ?? 0) > 0 ||
    (sw.stuckCount ?? 0) > 0 ||
    (sw.quotaCount ?? 0) > 0 ||
    Boolean(sw.stallAlert) ||
    Boolean(sw.quotaAlert) ||
    Boolean(sw.needsYou)
  );
}

export function isThreadRunning(
  thread: Pick<ThreadSummary, "status" | "swarmSummary">,
): boolean {
  return thread.status === "running" || Boolean(thread.swarmSummary?.active);
}

export function isThreadAttention(
  thread: Pick<ThreadSummary, "pendingRequest" | "status" | "swarmSummary">,
): boolean {
  return (
    Boolean(thread.pendingRequest) ||
    thread.status === "waiting" ||
    thread.status === "error" ||
    isThreadSwarmAlert(thread)
  );
}

export function createEmptyRuntimeState(envId: string): EnvironmentRuntimeState {
  return {
    envId,
    wsStatus: "disconnected",
    bootstrap: null,
    archivedThreads: [],
    latencyMs: null,
    lastError: null,
    authFailed: false,
  };
}

export function upsertEnvironmentHost(
  existingHosts: SavedEnvironmentHost[],
  incoming: SavedSessionCreds,
  opts?: { label?: string; badgeColorHex?: string; nowIso?: string },
): { hosts: SavedEnvironmentHost[]; host: SavedEnvironmentHost } {
  const normalizedUrl = normalizeBaseUrl(incoming.baseUrl);
  const envId = deriveEnvironmentId({
    environmentId: incoming.environmentId,
    baseUrl: normalizedUrl,
  });
  const nowIso = opts?.nowIso ?? new Date().toISOString();

  const existingIdx = existingHosts.findIndex(
    (h) => h.id === envId || (normalizedUrl && normalizeBaseUrl(h.baseUrl) === normalizedUrl),
  );

  if (existingIdx >= 0) {
    const prev = existingHosts[existingIdx];
    const updated: SavedEnvironmentHost = {
      ...prev,
      id: envId,
      baseUrl: normalizedUrl,
      token: incoming.token,
      hostname: incoming.hostname?.trim() || prev.hostname || extractHostFromUrl(normalizedUrl),
      deviceLabel: incoming.deviceLabel?.trim() || prev.deviceLabel || "Apsis Web",
      label: opts?.label !== undefined ? opts.label.trim() : prev.label,
      badgeColorHex: opts?.badgeColorHex || prev.badgeColorHex || HOST_BADGE_COLORS[0],
    };
    const nextHosts = existingHosts.map((h, idx) => (idx === existingIdx ? updated : h));
    return { hosts: nextHosts, host: updated };
  }

  const created: SavedEnvironmentHost = {
    id: envId,
    baseUrl: normalizedUrl,
    token: incoming.token,
    hostname: incoming.hostname?.trim() || extractHostFromUrl(normalizedUrl),
    deviceLabel: incoming.deviceLabel?.trim() || "Apsis Web",
    label: opts?.label?.trim() || "",
    badgeColorHex: opts?.badgeColorHex || pickNextBadgeColor(existingHosts),
    addedAt: nowIso,
  };
  return { hosts: [...existingHosts, created], host: created };
}

export function updateEnvironmentHostMeta(
  hosts: SavedEnvironmentHost[],
  envId: string,
  patch: { label?: string; badgeColorHex?: string; hostname?: string },
): SavedEnvironmentHost[] {
  return hosts.map((h) => {
    if (h.id !== envId) return h;
    return {
      ...h,
      label: patch.label !== undefined ? patch.label.trim() : h.label,
      badgeColorHex: patch.badgeColorHex !== undefined ? patch.badgeColorHex : h.badgeColorHex,
      hostname: patch.hostname !== undefined && patch.hostname.trim() ? patch.hostname.trim() : h.hostname,
    };
  });
}

export function removeEnvironmentHost(
  state: StoredEnvironmentsState,
  envId: string,
): StoredEnvironmentsState {
  const nextHosts = state.hosts.filter((h) => h.id !== envId);
  const nextActive =
    state.activeEnvId === envId
      ? (nextHosts[0]?.id ?? null)
      : state.activeEnvId && nextHosts.some((h) => h.id === state.activeEnvId)
        ? state.activeEnvId
        : (nextHosts[0]?.id ?? null);
  const nextScope: string | "all" =
    state.scopeEnvId === envId
      ? "all"
      : state.scopeEnvId === "all" || nextHosts.some((h) => h.id === state.scopeEnvId)
        ? state.scopeEnvId
        : "all";
  return {
    hosts: nextHosts,
    activeEnvId: nextActive,
    scopeEnvId: nextScope,
  };
}

export function loadEnvironmentsState(
  storage: Pick<Storage, "getItem"> = localStorage,
): StoredEnvironmentsState {
  try {
    const raw = storage.getItem(ENVIRONMENTS_STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw) as Partial<StoredEnvironmentsState>;
      const validHosts = Array.isArray(parsed.hosts)
        ? parsed.hosts
            .filter((h): h is SavedEnvironmentHost => Boolean(h && typeof h.token === "string" && h.token.trim()))
            .map((h, idx) => ({
              id: h.id?.trim() || deriveEnvironmentId({ baseUrl: h.baseUrl || "", environmentId: undefined }),
              baseUrl: normalizeBaseUrl(h.baseUrl || ""),
              token: h.token,
              hostname: h.hostname?.trim() || extractHostFromUrl(h.baseUrl || ""),
              deviceLabel: h.deviceLabel?.trim() || "Apsis Web",
              label: typeof h.label === "string" ? h.label.trim() : "",
              badgeColorHex:
                typeof h.badgeColorHex === "string" && h.badgeColorHex.startsWith("#")
                  ? h.badgeColorHex
                  : HOST_BADGE_COLORS[idx % HOST_BADGE_COLORS.length],
              addedAt: typeof h.addedAt === "string" ? h.addedAt : new Date().toISOString(),
            }))
        : [];
      if (validHosts.length > 0) {
        const activeEnvId =
          parsed.activeEnvId && validHosts.some((h) => h.id === parsed.activeEnvId)
            ? parsed.activeEnvId
            : validHosts[0].id;
        const scopeEnvId: string | "all" =
          parsed.scopeEnvId === "all" ||
          (typeof parsed.scopeEnvId === "string" && validHosts.some((h) => h.id === parsed.scopeEnvId))
            ? parsed.scopeEnvId
            : "all";
        return { hosts: validHosts, activeEnvId, scopeEnvId };
      }
    }
  } catch {
    // ignore malformed v1 state and try legacy fallback
  }

  try {
    const legacyRaw = storage.getItem(LEGACY_CREDS_STORAGE_KEY);
    if (legacyRaw) {
      const legacy = JSON.parse(legacyRaw) as SavedSessionCreds;
      if (legacy?.token) {
        const { hosts, host } = upsertEnvironmentHost([], legacy);
        return { hosts, activeEnvId: host.id, scopeEnvId: "all" };
      }
    }
  } catch {
    // ignore malformed legacy state
  }

  return { hosts: [], activeEnvId: null, scopeEnvId: "all" };
}

export function saveEnvironmentsState(
  state: StoredEnvironmentsState,
  storage: Pick<Storage, "setItem" | "removeItem"> = localStorage,
): void {
  try {
    if (state.hosts.length === 0) {
      storage.removeItem(ENVIRONMENTS_STORAGE_KEY);
      storage.removeItem(LEGACY_CREDS_STORAGE_KEY);
      return;
    }
    storage.setItem(ENVIRONMENTS_STORAGE_KEY, JSON.stringify(state));
    const active = state.hosts.find((h) => h.id === state.activeEnvId) ?? state.hosts[0];
    if (active) {
      const legacy: SavedSessionCreds = {
        baseUrl: active.baseUrl,
        token: active.token,
        hostname: active.hostname,
        environmentId: active.id,
        deviceLabel: active.deviceLabel,
      };
      storage.setItem(LEGACY_CREDS_STORAGE_KEY, JSON.stringify(legacy));
    }
  } catch {
    // ignore storage quota errors
  }
}

export function computeFleetSummary(
  hosts: SavedEnvironmentHost[],
  runtimeByEnv: Record<string, EnvironmentRuntimeState>,
): FleetSummary {
  let onlineHosts = 0;
  let connectingHosts = 0;
  let totalThreads = 0;
  let totalArchived = 0;
  let runningCount = 0;
  let attentionCount = 0;
  const perHost: Record<string, HostFleetMetrics> = {};

  for (const host of hosts) {
    const rt = runtimeByEnv[host.id];
    const online = rt?.wsStatus === "connected";
    const connecting = rt?.wsStatus === "connecting";
    if (online) onlineHosts += 1;
    else if (connecting) connectingHosts += 1;

    const threads = rt?.bootstrap?.threads ?? [];
    const archived = rt?.archivedThreads ?? [];
    let hostRunning = 0;
    let hostAttention = 0;
    for (const t of threads) {
      if (isThreadRunning(t)) hostRunning += 1;
      if (isThreadAttention(t)) hostAttention += 1;
    }
    totalThreads += threads.length;
    totalArchived += archived.length;
    runningCount += hostRunning;
    attentionCount += hostAttention;

    perHost[host.id] = {
      online,
      connecting,
      running: hostRunning,
      attention: hostAttention,
      threadCount: threads.length,
      archivedCount: archived.length,
      projectCount: rt?.bootstrap?.projects.length ?? 0,
      latencyMs: rt?.latencyMs ?? null,
    };
  }

  return {
    totalHosts: hosts.length,
    onlineHosts,
    connectingHosts,
    totalThreads,
    totalArchived,
    runningCount,
    attentionCount,
    perHost,
  };
}

export function aggregateThreadsAcrossEnvs(
  hosts: SavedEnvironmentHost[],
  runtimeByEnv: Record<string, EnvironmentRuntimeState>,
  opts: {
    scopeEnvId?: string | "all";
    filter?: "all" | "running" | "attention" | "archived";
    search?: string;
  } = {},
): AggregatedThreadItem[] {
  const scope = opts.scopeEnvId ?? "all";
  const filter = opts.filter ?? "all";
  const q = (opts.search ?? "").trim().toLowerCase();

  const targetHosts = scope === "all" ? hosts : hosts.filter((h) => h.id === scope);
  const items: AggregatedThreadItem[] = [];

  for (const host of targetHosts) {
    const rt = runtimeByEnv[host.id];
    const wsStatus = rt?.wsStatus ?? "disconnected";
    const hostName = displayHostName(host, rt?.bootstrap?.hostname).toLowerCase();
    const list = filter === "archived" ? (rt?.archivedThreads ?? []) : (rt?.bootstrap?.threads ?? []);
    for (const thread of list) {
      if (filter === "running" && !isThreadRunning(thread)) continue;
      if (filter === "attention" && !isThreadAttention(thread)) continue;
      if (q) {
        const hit =
          (thread.title || "").toLowerCase().includes(q) ||
          (thread.projectName || "").toLowerCase().includes(q) ||
          (thread.branch || "").toLowerCase().includes(q) ||
          (thread.modelId || "").toLowerCase().includes(q) ||
          (thread.swarmSummary?.title || "").toLowerCase().includes(q) ||
          hostName.includes(q);
        if (!hit) continue;
      }
      items.push({ envId: host.id, host, wsStatus, thread });
    }
  }

  return items;
}

export function prioritizeRecentThreads(
  items: AggregatedThreadItem[],
  limit = 8,
): AggregatedThreadItem[] {
  const score = (t: ThreadSummary): number => {
    if (t.pendingRequest) return 4;
    if (isThreadSwarmAlert(t)) return 3;
    if (isThreadRunning(t)) return 2;
    if (t.status === "waiting" || t.status === "error") return 1;
    return 0;
  };
  return [...items]
    .sort((a, b) => {
      const diff = score(b.thread) - score(a.thread);
      if (diff !== 0) return diff;
      return Date.parse(b.thread.updatedAt || "0") - Date.parse(a.thread.updatedAt || "0");
    })
    .slice(0, limit);
}
