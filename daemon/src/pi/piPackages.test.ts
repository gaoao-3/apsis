import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "../channels/PiModelProviders.ts";
import { sha256 } from "../auth.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import type { EngineRouter } from "../engines.ts";
import { createApiRouter } from "../routes.ts";
import { SseHub } from "../sse.ts";
import { WsHub } from "../ws.ts";
import type { CommandExecOutput, RegistryPackageInfo } from "../agents/AgentUpdateService.ts";
import {
  PiPackagesError,
  PiPackagesService,
  parsePiPackageSpec,
  validatePiPackageSource,
} from "./PiPackagesService.ts";

function makeStubConfig(): DaemonConfig {
  return {
    dataDir: "/tmp/keycode-test",
    dbPath: "/tmp/keycode-test/db.sqlite",
    sessionsDir: "/tmp/keycode-test/sessions",
    worktreesDir: "/tmp/keycode-test/worktrees",
    uploadsDir: "/tmp/keycode-test/uploads",
    host: "127.0.0.1",
    port: 3888,
    piBin: "pi",
    agyBin: "agy",
    claudeBin: "claude",
    codexBin: "codex",
    agyAccountsDir: "/tmp/keycode-test/agy-accounts",
    agyDisabledAccountsDir: "/tmp/keycode-test/agy-disabled",
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 120_000,
  };
}

function writeJson(filePath: string, value: unknown): void {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(filePath, JSON.stringify(value, null, 2), "utf8");
}

function makeTempAgentDir(): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-pi-pkgs-"));
  writeJson(path.join(dir, "settings.json"), {
    packages: [
      "npm:@cortexkit/pi-magic-context",
      "npm:pi-lens@4.6.1",
      { source: "git:github.com/example/pi-git-ext" },
    ],
  });
  writeJson(path.join(dir, "npm", "node_modules", "@cortexkit", "pi-magic-context", "package.json"), {
    name: "@cortexkit/pi-magic-context",
    version: "0.49.135",
    description: "Magic context memory extension",
    homepage: "https://example.com/magic",
  });
  writeJson(path.join(dir, "npm", "node_modules", "pi-lens", "package.json"), {
    name: "pi-lens",
    version: "4.6.1",
    description: "Lens viewer",
  });
  fs.mkdirSync(path.join(dir, "extensions"), { recursive: true });
  fs.writeFileSync(path.join(dir, "extensions", "antigravity-docs-trim.ts"), "export default {};\n");
  writeJson(path.join(dir, "mcp.json"), {
    mcpServers: {
      deepadb: { command: "uvx", args: ["deepadb"], description: "ADB inspector" },
    },
  });
  fs.mkdirSync(path.join(dir, "skills", "theme-helper"), { recursive: true });
  return dir;
}

describe("PiPackagesService helpers", () => {
  it("parses npm, git, and local package specs", () => {
    assert.deepEqual(parsePiPackageSpec("npm:@cortexkit/pi-magic-context"), {
      source: "npm:@cortexkit/pi-magic-context",
      name: "@cortexkit/pi-magic-context",
      kind: "npm",
    });
    assert.deepEqual(parsePiPackageSpec("npm:pi-lens@4.6.1"), {
      source: "npm:pi-lens@4.6.1",
      name: "pi-lens",
      kind: "npm",
    });
    assert.deepEqual(parsePiPackageSpec({ source: "git:github.com/foo/bar" }), {
      source: "git:github.com/foo/bar",
      name: "bar",
      kind: "git",
    });
    assert.deepEqual(parsePiPackageSpec("/opt/local/pi-plugin"), {
      source: "/opt/local/pi-plugin",
      name: "pi-plugin",
      kind: "local",
    });
    assert.equal(parsePiPackageSpec(""), null);
  });

  it("validates and normalizes user-supplied plugin sources safely", () => {
    assert.equal(validatePiPackageSource("pi-lens"), "npm:pi-lens");
    assert.equal(validatePiPackageSource("@cortexkit/pi-magic-context"), "npm:@cortexkit/pi-magic-context");
    assert.equal(validatePiPackageSource("npm:pi-lens@4.6.2"), "npm:pi-lens@4.6.2");
    assert.equal(validatePiPackageSource("git:github.com/user/repo"), "git:github.com/user/repo");

    assert.throws(() => validatePiPackageSource(""), PiPackagesError);
    assert.throws(() => validatePiPackageSource("--self"), PiPackagesError);
    assert.throws(() => validatePiPackageSource("pi-lens; rm -rf /"), PiPackagesError);
    assert.throws(() => validatePiPackageSource("foo$(whoami)"), PiPackagesError);
  });
});

describe("PiPackagesService lifecycle", () => {
  it("inspects installed plugins, registry updates, local extensions, mcp, and skills", async () => {
    const agentDir = makeTempAgentDir();
    try {
      const svc = new PiPackagesService({
        config: makeStubConfig(),
        runtime: {
          agentDir,
          resolvePiBinary: async () => "/home/u/.pi/agent/bin/pi",
          fetchNpmLatest: async (pkg): Promise<RegistryPackageInfo | null> => {
            if (pkg === "@cortexkit/pi-magic-context") {
              return { version: "0.49.144", publishedAt: null, releaseUrl: null };
            }
            if (pkg === "pi-lens") {
              return { version: "4.6.1", publishedAt: null, releaseUrl: null };
            }
            return null;
          },
        },
      });

      const overview = await svc.inspectOverview({ refresh: true });
      assert.equal(overview.piBin, "/home/u/.pi/agent/bin/pi");
      assert.equal(overview.packages.length, 3);
      assert.equal(overview.installedCount, 3);
      assert.equal(overview.updatableCount, 1);
      assert.equal(overview.localExtensions.length, 1);
      assert.equal(overview.localExtensions[0]?.name, "antigravity-docs-trim.ts");
      assert.equal(overview.mcpServers.length, 1);
      assert.equal(overview.mcpServers[0]?.name, "deepadb");
      assert.equal(overview.skillsCount, 1);

      const magic = overview.packages.find((p) => p.name === "@cortexkit/pi-magic-context");
      assert.equal(magic?.installedVersion, "0.49.135");
      assert.equal(magic?.latestVersion, "0.49.144");
      assert.equal(magic?.updateAvailable, true);
    } finally {
      fs.rmSync(agentDir, { recursive: true, force: true });
    }
  });

  it("blocks mutation when Pi threads are active unless force=true, then runs pi update --extensions and recycles idle sessions", async () => {
    const agentDir = makeTempAgentDir();
    let runningThreads = 1;
    let recycled = 0;
    const calls: Array<{ bin: string; args: readonly string[] }> = [];
    let currentMagicVersion = "0.49.135";

    const fakeEngines = {
      countRunningThreadsByEngine: (engine: string) => (engine === "pi" ? runningThreads : 0),
      recycleIdleSessions: (engine: string) => {
        if (engine === "pi") {
          recycled += 2;
          return 2;
        }
        return 0;
      },
    } as unknown as EngineRouter;

    try {
      const svc = new PiPackagesService({
        config: makeStubConfig(),
        engines: fakeEngines,
        runtime: {
          agentDir,
          resolvePiBinary: async () => "/usr/local/bin/pi",
          fetchNpmLatest: async (pkg) =>
            pkg === "@cortexkit/pi-magic-context"
              ? { version: "0.49.144", publishedAt: null, releaseUrl: null }
              : { version: "4.6.1", publishedAt: null, releaseUrl: null },
          runCommand: async (bin, args): Promise<CommandExecOutput> => {
            calls.push({ bin, args });
            if (args[0] === "update" && args[1] === "--extensions") {
              currentMagicVersion = "0.49.144";
              writeJson(
                path.join(agentDir, "npm", "node_modules", "@cortexkit", "pi-magic-context", "package.json"),
                { name: "@cortexkit/pi-magic-context", version: currentMagicVersion },
              );
            }
            return { exitCode: 0, stdout: "Updated extensions", stderr: "" };
          },
        },
      });

      await assert.rejects(
        () => svc.updateAll(),
        (err: unknown) => err instanceof PiPackagesError && err.code === "RUNNING_THREADS" && err.activeRunningThreads === 1,
      );

      runningThreads = 0;
      const result = await svc.updateAll();
      assert.equal(result.ok, true);
      assert.equal(result.updatedCount, 1);
      assert.equal(result.recycledIdleSessions, 2);
      assert.equal(recycled, 2);
      assert.deepEqual(calls[0], { bin: "/usr/local/bin/pi", args: ["update", "--extensions"] });
      assert.equal(result.overview.updatableCount, 0);
    } finally {
      fs.rmSync(agentDir, { recursive: true, force: true });
    }
  });

  it("supports single update, install, and remove mutations", async () => {
    const agentDir = makeTempAgentDir();
    const calls: string[] = [];
    try {
      const svc = new PiPackagesService({
        config: makeStubConfig(),
        runtime: {
          agentDir,
          resolvePiBinary: async () => "/usr/local/bin/pi",
          fetchNpmLatest: async () => ({ version: "1.0.0", publishedAt: null, releaseUrl: null }),
          runCommand: async (_bin, args): Promise<CommandExecOutput> => {
            calls.push(args.join(" "));
            if (args[0] === "install" && args[1] === "npm:pi-demo") {
              writeJson(path.join(agentDir, "settings.json"), {
                packages: ["npm:@cortexkit/pi-magic-context", "npm:pi-lens@4.6.1", "npm:pi-demo"],
              });
              writeJson(path.join(agentDir, "npm", "node_modules", "pi-demo", "package.json"), {
                name: "pi-demo",
                version: "1.0.0",
              });
            } else if (args[0] === "remove" && args[1] === "npm:pi-demo") {
              writeJson(path.join(agentDir, "settings.json"), {
                packages: ["npm:@cortexkit/pi-magic-context", "npm:pi-lens@4.6.1"],
              });
            }
            return { exitCode: 0, stdout: "ok", stderr: "" };
          },
        },
      });

      const installed = await svc.installPackage("pi-demo");
      assert.equal(installed.ok, true);
      assert.equal(installed.command, "pi install npm:pi-demo");
      assert.ok(installed.overview.packages.some((p) => p.name === "pi-demo"));

      const updatedOne = await svc.updateOne("npm:pi-lens");
      assert.equal(updatedOne.ok, true);
      assert.equal(updatedOne.command, "pi update npm:pi-lens");

      const removed = await svc.removePackage("npm:pi-demo");
      assert.equal(removed.ok, true);
      assert.equal(removed.command, "pi remove npm:pi-demo");
      assert.ok(!removed.overview.packages.some((p) => p.name === "pi-demo"));
      assert.deepEqual(calls, [
        "install npm:pi-demo",
        "update npm:pi-lens",
        "remove npm:pi-demo",
      ]);
    } finally {
      fs.rmSync(agentDir, { recursive: true, force: true });
    }
  });

  it("exposes /api/pi/packages* HTTP routes with 200/400/409 semantics", async () => {
    const root = fs.mkdtempSync(path.join(os.tmpdir(), "keycode-pi-route-"));
    const agentDir = makeTempAgentDir();
    const cfg: DaemonConfig = {
      ...makeStubConfig(),
      dataDir: root,
      dbPath: path.join(root, "db.sqlite"),
      sessionsDir: path.join(root, "sessions"),
      worktreesDir: path.join(root, "worktrees"),
      uploadsDir: path.join(root, "uploads"),
    };
    const db = new KeyCodeDatabase(cfg.dbPath);
    const token = "test-pi-pkg-token";
    db.registerDevice("dev-1", "Pixel 9 Pro", sha256(token));
    let runningThreads = 1;
    const fakeEngines = {
      countRunningThreadsByEngine: (engine: string) => (engine === "pi" ? runningThreads : 0),
      recycleIdleSessions: () => 0,
    } as unknown as EngineRouter;
    const svc = new PiPackagesService({
      config: cfg,
      engines: fakeEngines,
      runtime: {
        agentDir,
        resolvePiBinary: async () => "/usr/local/bin/pi",
        fetchNpmLatest: async () => ({ version: "9.9.9", publishedAt: null, releaseUrl: null }),
        runCommand: async () => ({ exitCode: 0, stdout: "ok", stderr: "" }),
      },
    });
    const app = createApiRouter({
      config: cfg,
      db,
      pi: {} as never,
      engines: fakeEngines,
      channels: new ChannelRegistry(cfg, db),
      providers: new PiModelProviderStore(),
      wsHub: new WsHub(),
      sseHub: new SseHub(),
      piPackages: svc,
      environmentId: "env-pi-pkgs-test",
    });

    try {
      const getResp = await app.request("/api/pi/packages?refresh=1", {
        headers: { authorization: `Bearer ${token}` },
      });
      assert.equal(getResp.status, 200);
      const ov = (await getResp.json()) as { installedCount: number; updatableCount: number };
      assert.equal(ov.installedCount, 3);
      assert.equal(ov.updatableCount, 2);

      const badInstall = await app.request("/api/pi/packages/install", {
        method: "POST",
        headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
        body: JSON.stringify({ source: "--self" }),
      });
      assert.equal(badInstall.status, 400);

      const busyUpdateAll = await app.request("/api/pi/packages/update-all", {
        method: "POST",
        headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
        body: JSON.stringify({ force: false }),
      });
      assert.equal(busyUpdateAll.status, 409);

      runningThreads = 0;
      const okUpdateAll = await app.request("/api/pi/packages/update-all", {
        method: "POST",
        headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
        body: JSON.stringify({}),
      });
      assert.equal(okUpdateAll.status, 200);
    } finally {
      db.sqlite.close();
      fs.rmSync(agentDir, { recursive: true, force: true });
      fs.rmSync(root, { recursive: true, force: true });
    }
  });
});
