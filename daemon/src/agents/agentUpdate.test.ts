import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import assert from "node:assert/strict";
import { describe, it } from "node:test";
import type { DaemonConfig } from "../config.ts";
import type { EngineRouter } from "../engines.ts";
import type { ChannelDriverId } from "../types.ts";
import {
  AgentUpdateError,
  AgentUpdateService,
  detectInstallSource,
  extractAgentVersion,
  extractChangelogLatestVersion,
  extractChangelogPreview,
  truncateCommandOutput,
  type CommandExecOutput,
  type RegistryPackageInfo,
} from "./AgentUpdateService.ts";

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

describe("AgentUpdateService helpers", () => {
  it("extracts semver from heterogeneous CLI version outputs", () => {
    assert.equal(extractAgentVersion("1.5.23\n"), "1.5.23");
    assert.equal(extractAgentVersion("2.1.45 (Claude Code)"), "2.1.45");
    assert.equal(extractAgentVersion("codex-cli v0.42.0-beta.1"), "0.42.0-beta.1");
    assert.equal(extractAgentVersion("\u001b[32m@mariozechner/pi-coding-agent 0.18.2\u001b[0m"), "0.18.2");
    assert.equal(extractAgentVersion("no version here"), null);
  });

  it("detects install source from binary and real paths", () => {
    assert.equal(detectInstallSource(null, null), "missing");
    assert.equal(
      detectInstallSource("/home/u/.pi/agent/bin/pi", "/home/u/.pi/agent/bin/pi"),
      "managed",
    );
    assert.equal(
      detectInstallSource("/home/u/.local/bin/pi", "/home/u/.pi/agent/bin/pi"),
      "managed",
    );
    assert.equal(
      detectInstallSource("/home/u/.local/bin/agy", "/home/u/.local/bin/agy"),
      "native",
    );
    assert.equal(
      detectInstallSource(
        "/home/u/.nvm/versions/node/v26/bin/codex",
        "/home/u/.nvm/versions/node/v26/lib/node_modules/@openai/codex/bin/codex.js",
      ),
      "npm",
    );
    assert.equal(
      detectInstallSource(
        "/home/u/.local/share/pnpm/pi",
        "/home/u/.local/share/pnpm/global/5/node_modules/@mariozechner/pi-coding-agent/bin/pi.js",
      ),
      "pnpm",
    );
  });

  it("extracts top N releases from agy changelog output", () => {
    const raw = [
      "1.5.23:",
      "· Added feature A",
      "",
      "1.5.22:",
      "· Fixed bug B",
      "",
      "1.5.21:",
      "· Old item C",
    ].join("\n");
    const preview = extractChangelogPreview(raw, 2);
    assert.ok(preview?.includes("1.5.23:"));
    assert.ok(preview?.includes("1.5.22:"));
    assert.ok(!preview?.includes("1.5.21:"));
    assert.equal(extractChangelogLatestVersion(raw), "1.5.23");
    assert.equal(extractChangelogLatestVersion("1.5.30:\n· x\n1.5.32:\n· y\n"), "1.5.32");
  });

  it("truncates long command output keeping head and tail", () => {
    const long = "A".repeat(400) + "M".repeat(400) + "Z".repeat(400);
    const out = truncateCommandOutput(long, 300);
    assert.ok(out.startsWith("AAA"));
    assert.ok(out.endsWith("ZZZ"));
    assert.ok(out.includes("中间已省略"));
  });
});

describe("AgentUpdateService lifecycle", () => {
  it("inspects installed and missing agents and detects npm updates", async () => {
    const binaries: Record<string, string | null> = {
      agy: "/home/u/.local/bin/agy",
      pi: "/home/u/.local/share/pnpm/pi",
      claude: "/home/u/.local/bin/claude",
      codex: null,
      npm: "/home/u/.nvm/versions/node/v26/bin/npm",
      pnpm: "/home/u/.nvm/versions/node/v26/bin/pnpm",
    };
    const versions: Record<string, string> = {
      "/home/u/.local/bin/agy": "1.5.23",
      "/home/u/.local/share/pnpm/pi": "0.18.0",
      "/home/u/.local/bin/claude": "2.1.10 (Claude Code)",
    };
    const registry: Record<string, RegistryPackageInfo> = {
      "@mariozechner/pi-coding-agent": {
        version: "0.19.2",
        publishedAt: null,
        releaseUrl: "https://www.npmjs.com/package/@mariozechner/pi-coding-agent",
      },
      "@anthropic-ai/claude-code": {
        version: "2.1.10",
        publishedAt: null,
        releaseUrl: "https://www.npmjs.com/package/@anthropic-ai/claude-code",
      },
      "@openai/codex": {
        version: "0.45.0",
        publishedAt: null,
        releaseUrl: "https://www.npmjs.com/package/@openai/codex",
      },
    };

    const service = new AgentUpdateService({
      config: makeStubConfig(),
      runtime: {
        resolveBinary: async (cmd) => binaries[cmd] ?? null,
        resolveRealPath: (p) => p,
        runCommand: async (bin, args): Promise<CommandExecOutput> => {
          if (args[0] === "--version") {
            return { exitCode: 0, stdout: versions[bin] ?? "", stderr: "" };
          }
          if (args[0] === "changelog") {
            return { exitCode: 0, stdout: "1.5.23:\n· Added update manager\n", stderr: "" };
          }
          return { exitCode: 0, stdout: "", stderr: "" };
        },
        fetchNpmLatest: async (pkg) => registry[pkg] ?? null,
      },
    });

    const overview = await service.checkAll({ refresh: true });
    assert.equal(overview.installedCount, 3);
    assert.equal(overview.updatableCount, 1);

    const agy = overview.agents.find((a) => a.driver === "agy")!;
    assert.equal(agy.installed, true);
    assert.equal(agy.currentVersion, "1.5.23");
    assert.equal(agy.updateCheckMode, "self_updater");
    assert.equal(agy.updateCommand, "agy update");
    assert.ok(agy.changelogPreview?.includes("1.5.23:"));

    const pi = overview.agents.find((a) => a.driver === "pi")!;
    assert.equal(pi.installSource, "pnpm");
    assert.equal(pi.updateAvailable, true);
    assert.equal(pi.updateCommand, "pnpm add -g @mariozechner/pi-coding-agent@latest");

    const claude = overview.agents.find((a) => a.driver === "claude")!;
    assert.equal(claude.installSource, "native");
    assert.equal(claude.updateAvailable, false);
    assert.equal(claude.updateCommand, "claude update");

    const codex = overview.agents.find((a) => a.driver === "codex")!;
    assert.equal(codex.installed, false);
    assert.equal(codex.canInstall, true);
    assert.equal(codex.latestVersion, "0.45.0");
    assert.equal(codex.updateCommand, "npm install -g @openai/codex@latest");
  });

  it("blocks update when running threads exist unless force=true, and recycles idle sessions on success", async () => {
    let piVersion = "0.18.0";
    let runningPiThreads = 2;
    let recycledCalls = 0;
    const afterUpdateDrivers: ChannelDriverId[] = [];
    const executedCmds: string[] = [];

    const stubEngines = {
      countRunningThreadsByEngine: (engine: ChannelDriverId) => (engine === "pi" ? runningPiThreads : 0),
      recycleIdleSessions: (engine: ChannelDriverId) => {
        if (engine === "pi") {
          recycledCalls += 1;
          return 3;
        }
        return 0;
      },
    } as unknown as EngineRouter;

    const service = new AgentUpdateService({
      config: makeStubConfig(),
      engines: stubEngines,
      runtime: {
        resolveBinary: async (cmd) => {
          if (cmd === "pi") return "/home/u/.nvm/versions/node/v26/bin/pi";
          if (cmd === "npm") return "/home/u/.nvm/versions/node/v26/bin/npm";
          return null;
        },
        resolveRealPath: (p) => p,
        runCommand: async (bin, args): Promise<CommandExecOutput> => {
          if (args[0] === "--version") {
            return { exitCode: 0, stdout: piVersion, stderr: "" };
          }
          executedCmds.push(`${bin} ${args.join(" ")}`);
          piVersion = "0.19.2";
          return { exitCode: 0, stdout: "changed 1 package in 2s", stderr: "" };
        },
        fetchNpmLatest: async () => ({
          version: "0.19.2",
          publishedAt: null,
          releaseUrl: null,
        }),
        onAfterUpdate: (driver) => {
          afterUpdateDrivers.push(driver);
        },
      },
    });

    await assert.rejects(
      () => service.applyUpdate("pi"),
      (err: unknown) =>
        err instanceof AgentUpdateError &&
        err.code === "RUNNING_THREADS" &&
        err.activeRunningThreads === 2,
    );

    const applied = await service.applyUpdate("pi", { force: true });
    assert.equal(applied.result.ok, true);
    assert.equal(applied.result.updated, true);
    assert.equal(applied.result.previousVersion, "0.18.0");
    assert.equal(applied.result.currentVersion, "0.19.2");
    assert.equal(applied.result.recycledIdleSessions, 3);
    assert.equal(recycledCalls, 1);
    assert.deepEqual(afterUpdateDrivers, ["pi"]);
    assert.equal(applied.agent.currentVersion, "0.19.2");
    assert.equal(applied.agent.updateAvailable, false);
    assert.equal(executedCmds.length, 1);
    assert.ok(executedCmds[0]?.includes("@mariozechner/pi-coding-agent@latest"));
  });

  it("installs a missing npm agent and rejects concurrent duplicate updates", async () => {
    let codexInstalled = false;
    let releaseInstall!: () => void;
    const installBarrier = new Promise<void>((resolve) => {
      releaseInstall = resolve;
    });

    const service = new AgentUpdateService({
      config: makeStubConfig(),
      runtime: {
        resolveBinary: async (cmd) => {
          if (cmd === "codex") return codexInstalled ? "/home/u/.nvm/versions/node/v26/bin/codex" : null;
          if (cmd === "npm") return "/home/u/.nvm/versions/node/v26/bin/npm";
          return null;
        },
        resolveRealPath: (p) => p,
        runCommand: async (_bin, args): Promise<CommandExecOutput> => {
          if (args[0] === "--version") {
            return { exitCode: 0, stdout: "codex-cli 0.45.0", stderr: "" };
          }
          await installBarrier;
          codexInstalled = true;
          return { exitCode: 0, stdout: "added 1 package", stderr: "" };
        },
        fetchNpmLatest: async () => ({
          version: "0.45.0",
          publishedAt: null,
          releaseUrl: null,
        }),
      },
    });

    const first = service.applyUpdate("codex");
    // 等待前序进入执行态
    await new Promise((r) => setTimeout(r, 15));
    await assert.rejects(
      () => service.applyUpdate("codex"),
      (err: unknown) => err instanceof AgentUpdateError && err.code === "BUSY",
    );

    releaseInstall();
    const res = await first;
    assert.equal(res.result.ok, true);
    assert.equal(res.result.action, "install");
    assert.equal(res.result.updated, true);
    assert.equal(res.agent.installed, true);
    assert.equal(res.agent.currentVersion, "0.45.0");
  });

  it("applyAll updates eligible installed agents (outdated npm + self_updater agy)", async () => {
    let agyVer = "1.5.22";
    let piVer = "0.18.0";
    const ran: string[] = [];

    const service = new AgentUpdateService({
      config: makeStubConfig(),
      runtime: {
        resolveBinary: async (cmd) => {
          if (cmd === "agy") return "/home/u/.local/bin/agy";
          if (cmd === "pi") return "/home/u/.nvm/versions/node/v26/bin/pi";
          if (cmd === "claude") return "/home/u/.local/bin/claude";
          if (cmd === "npm") return "/home/u/.nvm/versions/node/v26/bin/npm";
          return null;
        },
        resolveRealPath: (p) => p,
        runCommand: async (bin, args): Promise<CommandExecOutput> => {
          if (args[0] === "--version") {
            if (bin.endsWith("agy")) return { exitCode: 0, stdout: agyVer, stderr: "" };
            if (bin.endsWith("pi")) return { exitCode: 0, stdout: piVer, stderr: "" };
            return { exitCode: 0, stdout: "2.1.10", stderr: "" };
          }
          if (args[0] === "changelog") return { exitCode: 0, stdout: "", stderr: "" };
          ran.push(`${bin} ${args.join(" ")}`);
          if (bin.endsWith("agy")) agyVer = "1.5.23";
          if (args.some((a) => a.includes("pi-coding-agent"))) piVer = "0.19.2";
          return { exitCode: 0, stdout: "ok", stderr: "" };
        },
        fetchNpmLatest: async (pkg) => {
          if (pkg === "@mariozechner/pi-coding-agent") return { version: "0.19.2", publishedAt: null, releaseUrl: null };
          if (pkg === "@anthropic-ai/claude-code") return { version: "2.1.10", publishedAt: null, releaseUrl: null };
          return { version: "0.45.0", publishedAt: null, releaseUrl: null };
        },
      },
    });

    const all = await service.applyAll();
    assert.equal(all.results.length, 2);
    assert.deepEqual(
      all.results.map((r) => r.driver),
      ["agy", "pi"],
    );
    assert.equal(all.results.every((r) => r.ok && r.updated), true);
    assert.equal(all.overview.updatableCount, 0);
    assert.equal(ran.length, 2);
  });

  it("detects managed Earendil Pi install package (@earendil-works/pi-coding-agent) and uses `pi update --self` + agy changelog latest", async () => {
    const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "kc-managed-pi-"));
    try {
      const piAgentDir = path.join(tmpRoot, ".pi", "agent");
      const binDir = path.join(piAgentDir, "bin");
      const installDir = path.join(piAgentDir, "install");
      const rel170 = path.join(installDir, "releases", "1.7.0");
      fs.mkdirSync(binDir, { recursive: true });
      fs.mkdirSync(rel170, { recursive: true });
      const piBin = path.join(binDir, "pi");
      fs.writeFileSync(piBin, "#!/bin/sh\n");
      fs.writeFileSync(
        path.join(installDir, "managed-install.json"),
        JSON.stringify({ kind: "pi-managed-install", schemaVersion: 1, layout: "releases-v1" }),
      );
      fs.writeFileSync(path.join(installDir, "current-version"), "1.7.0\n");
      fs.writeFileSync(
        path.join(rel170, "package.json"),
        JSON.stringify({ dependencies: { "@earendil-works/pi-coding-agent": "1.7.0" } }),
      );

      let piVer = "1.7.0";
      const ran: string[] = [];
      const service = new AgentUpdateService({
        config: makeStubConfig(),
        runtime: {
          resolveBinary: async (cmd) => {
            if (cmd === "pi") return piBin;
            if (cmd === "agy") return "/home/u/.local/bin/agy";
            return null;
          },
          runCommand: async (bin, args): Promise<CommandExecOutput> => {
            if (args[0] === "--version") {
              return { exitCode: 0, stdout: bin === piBin ? piVer : "1.5.30", stderr: "" };
            }
            if (args[0] === "changelog") {
              return { exitCode: 0, stdout: "1.5.32:\n· Newer agy\n1.5.30:\n· Current\n", stderr: "" };
            }
            ran.push(`${bin} ${args.join(" ")}`);
            if (bin === piBin && args[0] === "update" && args[1] === "--self") {
              piVer = "1.10.0";
              return { exitCode: 0, stdout: "Updated pi from 1.7.0 to 1.10.0", stderr: "" };
            }
            return { exitCode: 0, stdout: "", stderr: "" };
          },
          fetchNpmLatest: async (pkg) => {
            if (pkg === "@earendil-works/pi-coding-agent") {
              return {
                version: "1.10.0",
                publishedAt: null,
                releaseUrl: "https://www.npmjs.com/package/@earendil-works/pi-coding-agent",
              };
            }
            return { version: "0.73.1", publishedAt: null, releaseUrl: null };
          },
        },
      });

      const before = await service.checkAll({ refresh: true });
      const pi = before.agents.find((a) => a.driver === "pi")!;
      assert.equal(pi.installSource, "managed");
      assert.equal(pi.packageName, "@earendil-works/pi-coding-agent");
      assert.equal(pi.currentVersion, "1.7.0");
      assert.equal(pi.latestVersion, "1.10.0");
      assert.equal(pi.updateAvailable, true);
      assert.equal(pi.updateCommand, "pi update --self");

      const agy = before.agents.find((a) => a.driver === "agy")!;
      assert.equal(agy.currentVersion, "1.5.30");
      assert.equal(agy.latestVersion, "1.5.32");
      assert.equal(agy.updateAvailable, true);

      const applied = await service.applyUpdate("pi");
      assert.equal(applied.result.ok, true);
      assert.equal(applied.result.updated, true);
      assert.equal(applied.result.previousVersion, "1.7.0");
      assert.equal(applied.result.currentVersion, "1.10.0");
      assert.deepEqual(ran, [`${piBin} update --self`]);
      assert.equal(applied.agent.updateAvailable, false);
    } finally {
      fs.rmSync(tmpRoot, { recursive: true, force: true });
    }
  });

  it("prefers Antigravity managed runtime over host PATH agy and upgrades via managed runtime", async () => {
    let managedVersion = "1.5.30";
    let startInstallCalled = 0;

    const fakeManagedRuntime = {
      getStatus: () => ({
        source: "managed" as const,
        installed: true,
        managedInstalled: true,
        activeVersion: managedVersion,
        latestVersion: "1.5.32",
        updateAvailable: managedVersion !== "1.5.32",
        executablePath: `/home/u/.keycode/antigravity/runtime/${managedVersion}/antigravity`,
        platformSupported: true,
      }),
      checkForUpdate: async () => fakeManagedRuntime.getStatus(),
      startInstall: async () => {
        startInstallCalled += 1;
        managedVersion = "1.5.32";
        return fakeManagedRuntime.getStatus();
      },
    };

    const service = new AgentUpdateService({
      config: makeStubConfig(),
      runtime: {
        agyManagedRuntime: fakeManagedRuntime,
        resolveBinary: async () => "/home/u/.local/bin/agy",
        resolveRealPath: (p) => p,
        runCommand: async (bin, args): Promise<CommandExecOutput> => {
          if (args[0] === "--version") {
            return {
              exitCode: 0,
              stdout: bin.includes("antigravity") ? managedVersion : "1.5.29",
              stderr: "",
            };
          }
          if (args[0] === "changelog") {
            return { exitCode: 0, stdout: "", stderr: "" };
          }
          throw new Error(`unexpected command ${bin} ${args.join(" ")}`);
        },
        fetchNpmLatest: async () => null,
      },
    });

    const initial = await service.checkAll({ refresh: true });
    const agyBefore = initial.agents.find((a) => a.driver === "agy");
    assert.equal(agyBefore?.installSource, "managed");
    assert.equal(agyBefore?.currentVersion, "1.5.30");
    assert.equal(agyBefore?.latestVersion, "1.5.32");
    assert.equal(agyBefore?.updateAvailable, true);
    assert.equal(
      agyBefore?.binPath,
      "/home/u/.keycode/antigravity/runtime/1.5.30/antigravity",
    );

    const applied = await service.applyUpdate("agy");
    assert.equal(startInstallCalled, 1);
    assert.equal(applied.result.ok, true);
    assert.equal(applied.result.updated, true);
    assert.equal(applied.agent.currentVersion, "1.5.32");
    assert.equal(applied.agent.updateAvailable, false);

    // 已经最新后 applyAll 不应重复下载托管运行时
    const batch = await service.applyAll();
    assert.equal(startInstallCalled, 1);
    assert.equal(batch.results.filter((r) => r.driver === "agy").length, 0);
  });
});
