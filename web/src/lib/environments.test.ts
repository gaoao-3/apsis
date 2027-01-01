import { describe, expect, it } from "vitest";
import type { BootstrapResponse, ThreadSummary } from "../types/api";
import {
  ENVIRONMENTS_STORAGE_KEY,
  HOST_BADGE_COLORS,
  LEGACY_CREDS_STORAGE_KEY,
  aggregateThreadsAcrossEnvs,
  computeFleetSummary,
  displayHostName,
  loadEnvironmentsState,
  prioritizeRecentThreads,
  removeEnvironmentHost,
  saveEnvironmentsState,
  updateEnvironmentHostMeta,
  upsertEnvironmentHost,
  type EnvironmentRuntimeState,
} from "./environments";

function createMemoryStorage(initial: Record<string, string> = {}) {
  const map = new Map<string, string>(Object.entries(initial));
  return {
    getItem: (k: string) => map.get(k) ?? null,
    setItem: (k: string, v: string) => {
      map.set(k, v);
    },
    removeItem: (k: string) => {
      map.delete(k);
    },
    raw: map,
  };
}

function makeThread(overrides: Partial<ThreadSummary> & { id: string }): ThreadSummary {
  return {
    projectId: "proj-1",
    projectName: "keycode",
    title: "Demo Thread",
    cwd: "/workspace/keycode",
    worktreePath: null,
    branch: "main",
    engine: "pi",
    channelId: "ch-pi",
    isCompacting: false,
    agySessionId: null,
    agyAccount: null,
    agyMode: null,
    agyPermission: "follow",
    status: "idle",
    provider: "anthropic",
    modelId: "claude-sonnet",
    thinkingLevel: "medium",
    lastError: null,
    latestAssistantPreview: null,
    pendingRequest: null,
    todoSummary: { total: 0, completed: 0, activeSubject: null },
    contextPercent: 12,
    cacheHitRate: 0.8,
    pinnedAt: null,
    archivedAt: null,
    updatedAt: "2027-01-01T10:00:00.000Z",
    createdAt: "2027-01-01T09:00:00.000Z",
    ...overrides,
  };
}

function makeBootstrap(envId: string, hostname: string, threads: ThreadSummary[]): BootstrapResponse {
  return {
    environmentId: envId,
    hostname,
    homeDir: "/home/dev",
    projects: [
      {
        id: "proj-1",
        name: "keycode",
        rootPath: "/workspace/keycode",
        defaultProvider: null,
        defaultModelId: null,
        createdAt: "2027-01-01T00:00:00.000Z",
        updatedAt: "2027-01-01T00:00:00.000Z",
      },
    ],
    threads,
    models: [],
    commands: [],
    agyCommands: [],
    agyAccounts: [],
    channels: [],
  };
}

describe("environments multi-host storage & aggregation", () => {
  it("migrates legacy single-host credentials seamlessly and persists v1 + legacy sync", () => {
    const store = createMemoryStorage({
      [LEGACY_CREDS_STORAGE_KEY]: JSON.stringify({
        baseUrl: "http://127.0.0.1:3888/",
        token: "kc_legacy_token",
        hostname: "workstation-1",
        environmentId: "env-local",
        deviceLabel: "Apsis Web",
      }),
    });

    const loaded = loadEnvironmentsState(store);
    expect(loaded.hosts).toHaveLength(1);
    expect(loaded.activeEnvId).toBe("env-local");
    expect(loaded.scopeEnvId).toBe("all");
    expect(loaded.hosts[0].baseUrl).toBe("http://127.0.0.1:3888");
    expect(loaded.hosts[0].badgeColorHex).toBe(HOST_BADGE_COLORS[0]);

    const { hosts, host } = upsertEnvironmentHost(loaded.hosts, {
      baseUrl: "http://100.64.0.9:3888/",
      token: "kc_remote_token",
      hostname: "gpu-box",
      environmentId: "env-gpu",
      deviceLabel: "Apsis Web",
    });
    expect(hosts).toHaveLength(2);
    expect(host.badgeColorHex).toBe(HOST_BADGE_COLORS[1]);

    saveEnvironmentsState({ hosts, activeEnvId: "env-gpu", scopeEnvId: "all" }, store);
    expect(store.raw.has(ENVIRONMENTS_STORAGE_KEY)).toBe(true);

    const legacyAfter = JSON.parse(store.getItem(LEGACY_CREDS_STORAGE_KEY) || "{}");
    expect(legacyAfter.environmentId).toBe("env-gpu");
    expect(legacyAfter.token).toBe("kc_remote_token");

    const reloaded = loadEnvironmentsState(store);
    expect(reloaded.hosts.map((h) => h.id)).toEqual(["env-local", "env-gpu"]);
    expect(reloaded.activeEnvId).toBe("env-gpu");
  });

  it("deduplicates re-paired host while preserving alias and badge color", () => {
    const first = upsertEnvironmentHost([], {
      baseUrl: "http://10.0.0.2:3888",
      token: "kc_old",
      hostname: "macbook",
      environmentId: "env-mac",
    });
    const renamed = updateEnvironmentHostMeta(first.hosts, "env-mac", {
      label: "公司 MacBook",
      badgeColorHex: "#10B981",
    });
    const repaired = upsertEnvironmentHost(renamed, {
      baseUrl: "http://10.0.0.2:3888/",
      token: "kc_new",
      hostname: "macbook-pro",
      environmentId: "env-mac",
    });

    expect(repaired.hosts).toHaveLength(1);
    expect(repaired.host.token).toBe("kc_new");
    expect(repaired.host.label).toBe("公司 MacBook");
    expect(repaired.host.badgeColorHex).toBe("#10B981");
    expect(displayHostName(repaired.host)).toBe("公司 MacBook");
  });

  it("removes active/scoped host cleanly and falls back to remaining host", () => {
    const s1 = upsertEnvironmentHost([], {
      baseUrl: "http://a:3888",
      token: "t1",
      environmentId: "env-a",
      hostname: "alpha",
    });
    const s2 = upsertEnvironmentHost(s1.hosts, {
      baseUrl: "http://b:3888",
      token: "t2",
      environmentId: "env-b",
      hostname: "beta",
    });

    const after = removeEnvironmentHost(
      { hosts: s2.hosts, activeEnvId: "env-b", scopeEnvId: "env-b" },
      "env-b",
    );
    expect(after.hosts.map((h) => h.id)).toEqual(["env-a"]);
    expect(after.activeEnvId).toBe("env-a");
    expect(after.scopeEnvId).toBe("all");
  });

  it("computes multi-host fleet summary and prioritizes pending/running threads across hosts", () => {
    const s1 = upsertEnvironmentHost([], {
      baseUrl: "http://a:3888",
      token: "t1",
      environmentId: "env-a",
      hostname: "workstation",
    });
    const s2 = upsertEnvironmentHost(s1.hosts, {
      baseUrl: "http://b:3888",
      token: "t2",
      environmentId: "env-b",
      hostname: "gpu-server",
    });

    const tIdle = makeThread({
      id: "t-idle",
      title: "Docs update",
      status: "idle",
      updatedAt: "2027-01-01T11:00:00.000Z",
    });
    const tRun = makeThread({
      id: "t-run",
      title: "Training script",
      status: "running",
      updatedAt: "2027-01-01T10:30:00.000Z",
    });
    const tApprove = makeThread({
      id: "t-approve",
      title: "Deploy prod",
      status: "waiting",
      pendingRequest: {
        id: "req-1",
        threadId: "t-approve",
        method: "confirm",
        title: "确认执行",
        message: null,
        options: ["允许", "拒绝"],
        placeholder: null,
        prefill: null,
        createdAt: "2027-01-01T10:15:00.000Z",
      },
      updatedAt: "2027-01-01T10:15:00.000Z",
    });

    const runtimeByEnv: Record<string, EnvironmentRuntimeState> = {
      "env-a": {
        envId: "env-a",
        wsStatus: "connected",
        bootstrap: makeBootstrap("env-a", "workstation", [tIdle, tApprove]),
        archivedThreads: [],
        latencyMs: 14,
        lastError: null,
      },
      "env-b": {
        envId: "env-b",
        wsStatus: "connected",
        bootstrap: makeBootstrap("env-b", "gpu-server", [tRun]),
        archivedThreads: [],
        latencyMs: 38,
        lastError: null,
      },
    };

    const fleet = computeFleetSummary(s2.hosts, runtimeByEnv);
    expect(fleet.totalHosts).toBe(2);
    expect(fleet.onlineHosts).toBe(2);
    expect(fleet.totalThreads).toBe(3);
    expect(fleet.runningCount).toBe(1);
    expect(fleet.attentionCount).toBe(1);
    expect(fleet.perHost["env-b"].latencyMs).toBe(38);

    const allItems = aggregateThreadsAcrossEnvs(s2.hosts, runtimeByEnv, { scopeEnvId: "all" });
    expect(allItems).toHaveLength(3);

    const prioritized = prioritizeRecentThreads(allItems, 3);
    expect(prioritized.map((x) => `${x.envId}:${x.thread.id}`)).toEqual([
      "env-a:t-approve",
      "env-b:t-run",
      "env-a:t-idle",
    ]);

    const byHostQuery = aggregateThreadsAcrossEnvs(s2.hosts, runtimeByEnv, {
      scopeEnvId: "all",
      search: "gpu-server",
    });
    expect(byHostQuery).toHaveLength(1);
    expect(byHostQuery[0].thread.id).toBe("t-run");
  });

  it("treats idle coordinator threads with active or alerted Swarms as running/attention and searchable", () => {
    const s1 = upsertEnvironmentHost([], {
      baseUrl: "http://a:3888",
      token: "t1",
      environmentId: "env-a",
      hostname: "workstation",
    });

    const tSwarmRunning = makeThread({
      id: "t-swarm-run",
      title: "Upgrade Swarm",
      status: "idle",
      swarmSummary: {
        title: "Swarm v2 Compatibility",
        active: true,
        workingCount: 2,
        waitingCount: 1,
        errorCount: 0,
        totalCount: 3,
        totalWorkers: 3,
        updatedAtMs: Date.now(),
      },
      updatedAt: "2027-01-01T10:10:00.000Z",
    });

    const tSwarmAlert = makeThread({
      id: "t-swarm-alert",
      title: "Blocked Swarm",
      status: "idle",
      swarmSummary: {
        title: "Quota Alert Swarm",
        active: false,
        workingCount: 0,
        waitingCount: 1,
        errorCount: 1,
        quotaCount: 1,
        quotaAlert: true,
        totalCount: 2,
        totalWorkers: 2,
        updatedAtMs: Date.now(),
      },
      updatedAt: "2027-01-01T10:05:00.000Z",
    });

    const tPlainIdle = makeThread({
      id: "t-idle",
      title: "Idle Chat",
      status: "idle",
      updatedAt: "2027-01-01T11:00:00.000Z",
    });

    const runtimeByEnv: Record<string, EnvironmentRuntimeState> = {
      "env-a": {
        envId: "env-a",
        wsStatus: "connected",
        bootstrap: makeBootstrap("env-a", "workstation", [tPlainIdle, tSwarmRunning, tSwarmAlert]),
        archivedThreads: [],
        latencyMs: 12,
        lastError: null,
      },
    };

    const fleet = computeFleetSummary(s1.hosts, runtimeByEnv);
    expect(fleet.runningCount).toBe(1);
    expect(fleet.attentionCount).toBe(1);

    const runningOnly = aggregateThreadsAcrossEnvs(s1.hosts, runtimeByEnv, { filter: "running" });
    expect(runningOnly.map((x) => x.thread.id)).toEqual(["t-swarm-run"]);

    const attentionOnly = aggregateThreadsAcrossEnvs(s1.hosts, runtimeByEnv, { filter: "attention" });
    expect(attentionOnly.map((x) => x.thread.id)).toEqual(["t-swarm-alert"]);

    const searchBySwarmTitle = aggregateThreadsAcrossEnvs(s1.hosts, runtimeByEnv, {
      search: "compatibility",
    });
    expect(searchBySwarmTitle.map((x) => x.thread.id)).toEqual(["t-swarm-run"]);

    const all = aggregateThreadsAcrossEnvs(s1.hosts, runtimeByEnv);
    const prioritized = prioritizeRecentThreads(all, 3);
    expect(prioritized.map((x) => x.thread.id)).toEqual(["t-swarm-alert", "t-swarm-run", "t-idle"]);
  });
});
