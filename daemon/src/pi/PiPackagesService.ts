import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { DaemonConfig } from "../config.ts";
import type { EngineRouter } from "../engines.ts";
import { isNewerVersion } from "../update.ts";
import {
  defaultFetchNpmLatest,
  defaultResolveBinary,
  defaultRunCommand,
  extractAgentVersion,
  truncateCommandOutput,
  type CommandExecOutput,
  type RegistryPackageInfo,
} from "../agents/AgentUpdateService.ts";

const CMD_TIMEOUT_MS = 180_000;
const CACHE_TTL_MS = 60_000;
const MAX_NPM_CONCURRENCY = 4;

export interface PiPackageInfo {
  readonly source: string;
  readonly name: string;
  readonly kind: "npm" | "git" | "local";
  readonly installed: boolean;
  readonly installedVersion: string | null;
  readonly latestVersion: string | null;
  readonly updateAvailable: boolean;
  readonly description: string | null;
  readonly installPath: string | null;
  readonly homepage: string | null;
  readonly checkError: string | null;
}

export interface PiLocalExtensionInfo {
  readonly name: string;
  readonly path: string;
  readonly sizeBytes: number;
}

export interface PiMcpServerSummary {
  readonly name: string;
  readonly command: string;
  readonly description: string | null;
}

export interface PiPackagesOverview {
  readonly agentDir: string;
  readonly piBin: string | null;
  readonly checkedAt: string;
  readonly installedCount: number;
  readonly updatableCount: number;
  readonly packages: readonly PiPackageInfo[];
  readonly localExtensions: readonly PiLocalExtensionInfo[];
  readonly mcpServers: readonly PiMcpServerSummary[];
  readonly skillsCount: number;
}

export interface PiPackageActionResult {
  readonly ok: boolean;
  readonly action: "update_all" | "update" | "install" | "remove";
  readonly source: string | null;
  readonly updatedCount: number;
  readonly previousVersion: string | null;
  readonly currentVersion: string | null;
  readonly recycledIdleSessions: number;
  readonly command: string;
  readonly durationMs: number;
  readonly message: string;
  readonly output: string;
  readonly overview: PiPackagesOverview;
}

export class PiPackagesError extends Error {
  readonly code: "INVALID_SOURCE" | "BUSY" | "RUNNING_THREADS" | "MISSING_CLI";
  readonly activeRunningThreads?: number;

  constructor(
    code: "INVALID_SOURCE" | "BUSY" | "RUNNING_THREADS" | "MISSING_CLI",
    message: string,
    activeRunningThreads?: number,
  ) {
    super(message);
    this.code = code;
    this.activeRunningThreads = activeRunningThreads;
  }
}

export interface PiPackagesRuntimeDeps {
  readonly agentDir?: string;
  readonly resolvePiBinary?: () => Promise<string | null>;
  readonly runCommand?: (
    bin: string,
    args: readonly string[],
    timeoutMs: number,
  ) => Promise<CommandExecOutput>;
  readonly fetchNpmLatest?: (pkgName: string) => Promise<RegistryPackageInfo | null>;
}

export function validatePiPackageSource(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length > 220) {
    throw new PiPackagesError("INVALID_SOURCE", "插件源不能为空且长度不能超过 220 字符");
  }
  if (trimmed.startsWith("-")) {
    throw new PiPackagesError("INVALID_SOURCE", "非法插件源：不能以 '-' 开头");
  }
  if (/[\s\u0000-\u001f;&|`$<>\\]/.test(trimmed)) {
    throw new PiPackagesError("INVALID_SOURCE", "非法插件源：包含不允许的空白或控制字符");
  }
  if (/^(npm:|git:|https?:\/\/|github:)/i.test(trimmed)) {
    return trimmed;
  }
  // Bare npm package name (optionally scoped & pinned)
  if (/^(?:@[a-z0-9][a-z0-9._-]*\/)?[a-z0-9][a-z0-9._-]*(?:@[^\s]+)?$/i.test(trimmed)) {
    return `npm:${trimmed}`;
  }
  throw new PiPackagesError(
    "INVALID_SOURCE",
    "仅支持 npm 包名（如 pi-web-access 或 npm:@scope/pkg）及 git:/https:// 源",
  );
}

export function parsePiPackageSpec(rawEntry: unknown): {
  readonly source: string;
  readonly name: string;
  readonly kind: "npm" | "git" | "local";
} | null {
  const raw =
    typeof rawEntry === "string"
      ? rawEntry.trim()
      : rawEntry && typeof rawEntry === "object" && typeof (rawEntry as { source?: unknown }).source === "string"
        ? String((rawEntry as { source: string }).source).trim()
        : "";
  if (!raw) return null;

  if (raw.toLowerCase().startsWith("npm:")) {
    const rest = raw.slice(4).trim();
    if (!rest) return null;
    // Strip trailing @version tag if present while keeping leading @scope
    const atIdx = rest.startsWith("@") ? rest.indexOf("@", 1) : rest.indexOf("@");
    const name = atIdx > 0 ? rest.slice(0, atIdx) : rest;
    return { source: raw, name, kind: "npm" };
  }
  if (/^(git:|https?:\/\/|github:)/i.test(raw)) {
    const tail = raw.replace(/\.git$/i, "").split("/").filter(Boolean).pop() ?? raw;
    return { source: raw, name: tail, kind: "git" };
  }
  return {
    source: raw,
    name: path.basename(raw) || raw,
    kind: "local",
  };
}

function defaultResolveAgentDir(): string {
  const envDir = process.env.PI_CODING_AGENT_DIR?.trim();
  return envDir ? path.resolve(envDir) : path.join(os.homedir(), ".pi", "agent");
}

async function mapWithConcurrency<T, R>(
  items: readonly T[],
  limit: number,
  worker: (item: T) => Promise<R>,
): Promise<R[]> {
  const results = new Array<R>(items.length);
  let cursor = 0;
  const workers = Array.from({ length: Math.min(limit, Math.max(1, items.length)) }, async () => {
    while (cursor < items.length) {
      const idx = cursor++;
      results[idx] = await worker(items[idx]!);
    }
  });
  await Promise.all(workers);
  return results;
}

export class PiPackagesService {
  private readonly config: DaemonConfig;
  private readonly engines?: EngineRouter;
  private readonly agentDir: string;
  private readonly resolvePiBinary: () => Promise<string | null>;
  private readonly runCommand: (
    bin: string,
    args: readonly string[],
    timeoutMs: number,
  ) => Promise<CommandExecOutput>;
  private readonly fetchNpmLatest: (pkgName: string) => Promise<RegistryPackageInfo | null>;

  private cachedOverview: { readonly overview: PiPackagesOverview; readonly expiresAt: number } | null = null;
  private inFlightAction: Promise<PiPackageActionResult> | null = null;

  constructor(deps: {
    readonly config: DaemonConfig;
    readonly engines?: EngineRouter;
    readonly runtime?: PiPackagesRuntimeDeps;
  }) {
    this.config = deps.config;
    this.engines = deps.engines;
    this.agentDir = deps.runtime?.agentDir ?? defaultResolveAgentDir();
    this.resolvePiBinary =
      deps.runtime?.resolvePiBinary ?? (() => defaultResolveBinary(deps.config.piBin || "pi"));
    this.runCommand = deps.runtime?.runCommand ?? defaultRunCommand;
    this.fetchNpmLatest = deps.runtime?.fetchNpmLatest ?? defaultFetchNpmLatest;
  }

  private readSettingsPackageSpecs(): Array<{
    readonly source: string;
    readonly name: string;
    readonly kind: "npm" | "git" | "local";
  }> {
    const settingsPath = path.join(this.agentDir, "settings.json");
    if (!fs.existsSync(settingsPath)) return [];
    try {
      const parsed = JSON.parse(fs.readFileSync(settingsPath, "utf8")) as { packages?: unknown };
      if (!Array.isArray(parsed.packages)) return [];
      const seen = new Set<string>();
      const out: Array<{ source: string; name: string; kind: "npm" | "git" | "local" }> = [];
      for (const entry of parsed.packages) {
        const spec = parsePiPackageSpec(entry);
        if (!spec || seen.has(spec.source)) continue;
        seen.add(spec.source);
        out.push(spec);
      }
      return out;
    } catch {
      return [];
    }
  }

  private scanLocalExtensions(): PiLocalExtensionInfo[] {
    const extDir = path.join(this.agentDir, "extensions");
    if (!fs.existsSync(extDir)) return [];
    try {
      return fs
        .readdirSync(extDir, { withFileTypes: true })
        .filter((d) => (d.isFile() || d.isDirectory()) && !d.name.startsWith("."))
        .map((d) => {
          const full = path.join(extDir, d.name);
          const sizeBytes = d.isFile() ? fs.statSync(full).size : 0;
          return { name: d.name, path: full, sizeBytes };
        })
        .sort((a, b) => a.name.localeCompare(b.name));
    } catch {
      return [];
    }
  }

  private scanMcpServers(): PiMcpServerSummary[] {
    const mcpPath = path.join(this.agentDir, "mcp.json");
    if (!fs.existsSync(mcpPath)) return [];
    try {
      const parsed = JSON.parse(fs.readFileSync(mcpPath, "utf8")) as {
        mcpServers?: Record<string, { command?: unknown; args?: unknown; url?: unknown; description?: unknown }>;
      };
      const table = parsed.mcpServers;
      if (!table || typeof table !== "object") return [];
      return Object.entries(table).map(([name, cfg]) => {
        const cmd =
          typeof cfg.command === "string"
            ? `${cfg.command}${Array.isArray(cfg.args) ? ` ${cfg.args.join(" ")}` : ""}`.trim()
            : typeof cfg.url === "string"
              ? cfg.url
              : "";
        return {
          name,
          command: cmd,
          description: typeof cfg.description === "string" ? cfg.description.trim() || null : null,
        };
      });
    } catch {
      return [];
    }
  }

  private countSkills(): number {
    const skillsDir = path.join(this.agentDir, "skills");
    if (!fs.existsSync(skillsDir)) return 0;
    try {
      return fs
        .readdirSync(skillsDir, { withFileTypes: true })
        .filter((d) => (d.isDirectory() || d.isSymbolicLink()) && !d.name.startsWith("."))
        .length;
    } catch {
      return 0;
    }
  }

  private readLocalNpmPackageMeta(pkgName: string): {
    readonly installed: boolean;
    readonly version: string | null;
    readonly description: string | null;
    readonly homepage: string | null;
    readonly installPath: string | null;
  } {
    const dir = path.join(this.agentDir, "npm", "node_modules", pkgName);
    const pj = path.join(dir, "package.json");
    if (!fs.existsSync(pj)) {
      return { installed: false, version: null, description: null, homepage: null, installPath: null };
    }
    try {
      const data = JSON.parse(fs.readFileSync(pj, "utf8")) as {
        version?: unknown;
        description?: unknown;
        homepage?: unknown;
      };
      return {
        installed: true,
        version: typeof data.version === "string" ? extractAgentVersion(data.version) : null,
        description:
          typeof data.description === "string" && data.description.trim()
            ? data.description.trim().slice(0, 140)
            : null,
        homepage:
          typeof data.homepage === "string" && /^https?:\/\//i.test(data.homepage)
            ? data.homepage
            : `https://www.npmjs.com/package/${pkgName}`,
        installPath: dir,
      };
    } catch {
      return { installed: true, version: null, description: null, homepage: null, installPath: dir };
    }
  }

  async inspectOverview(opts: { readonly refresh?: boolean } = {}): Promise<PiPackagesOverview> {
    const now = Date.now();
    if (!opts.refresh && this.cachedOverview && now < this.cachedOverview.expiresAt) {
      return this.cachedOverview.overview;
    }

    const piBin = await this.resolvePiBinary();
    const specs = this.readSettingsPackageSpecs();

    const packages = await mapWithConcurrency(specs, MAX_NPM_CONCURRENCY, async (spec): Promise<PiPackageInfo> => {
      if (spec.kind === "npm") {
        const local = this.readLocalNpmPackageMeta(spec.name);
        let latestVersion: string | null = null;
        let homepage = local.homepage ?? `https://www.npmjs.com/package/${spec.name}`;
        let checkError: string | null = null;
        try {
          const reg = await this.fetchNpmLatest(spec.name);
          if (reg) {
            latestVersion = reg.version;
            homepage = reg.releaseUrl ?? homepage;
          }
        } catch (err) {
          checkError = err instanceof Error ? err.message : String(err);
        }
        const updateAvailable = Boolean(
          local.installed &&
            local.version &&
            latestVersion &&
            isNewerVersion(latestVersion, local.version),
        );
        return {
          source: spec.source,
          name: spec.name,
          kind: "npm",
          installed: local.installed,
          installedVersion: local.version,
          latestVersion,
          updateAvailable,
          description: local.description,
          installPath: local.installPath,
          homepage,
          checkError,
        };
      }

      const localExists = spec.kind === "local" ? fs.existsSync(spec.source) : true;
      return {
        source: spec.source,
        name: spec.name,
        kind: spec.kind,
        installed: localExists,
        installedVersion: null,
        latestVersion: null,
        updateAvailable: false,
        description: null,
        installPath: spec.kind === "local" ? spec.source : null,
        homepage: spec.source.startsWith("http") ? spec.source : null,
        checkError: null,
      };
    });

    const overview: PiPackagesOverview = {
      agentDir: this.agentDir,
      piBin,
      checkedAt: new Date().toISOString(),
      installedCount: packages.filter((p) => p.installed).length,
      updatableCount: packages.filter((p) => p.updateAvailable).length,
      packages,
      localExtensions: this.scanLocalExtensions(),
      mcpServers: this.scanMcpServers(),
      skillsCount: this.countSkills(),
    };
    this.cachedOverview = { overview, expiresAt: Date.now() + CACHE_TTL_MS };
    return overview;
  }

  private assertCanMutate(force: boolean): void {
    if (this.inFlightAction) {
      throw new PiPackagesError("BUSY", "Pi 插件正在执行安装或更新操作，请稍候");
    }
    const running = this.engines?.countRunningThreadsByEngine("pi") ?? 0;
    if (running > 0 && !force) {
      throw new PiPackagesError(
        "RUNNING_THREADS",
        `Pi 当前有 ${running} 个活跃会话正在运行，建议等待完成或确认强制继续`,
        running,
      );
    }
  }

  private async runPiMutation(input: {
    readonly action: "update_all" | "update" | "install" | "remove";
    readonly source: string | null;
    readonly args: readonly string[];
    readonly displayCommand: string;
    readonly force: boolean;
  }): Promise<PiPackageActionResult> {
    this.assertCanMutate(input.force);
    const piBin = await this.resolvePiBinary();
    if (!piBin) {
      throw new PiPackagesError("MISSING_CLI", "宿主机未找到可执行 pi CLI");
    }

    const task = (async (): Promise<PiPackageActionResult> => {
      const startedAt = Date.now();
      const before = await this.inspectOverview({ refresh: false });
      const prevPkg = input.source
        ? before.packages.find((p) => p.source === input.source || `npm:${p.name}` === input.source)
        : undefined;

      const out = await this.runCommand(piBin, input.args, CMD_TIMEOUT_MS);
      const ok = out.exitCode === 0;
      const combinedOutput = truncateCommandOutput(`${out.stdout}\n${out.stderr}`);

      this.cachedOverview = null;
      const after = await this.inspectOverview({ refresh: true });
      const nextPkg = input.source
        ? after.packages.find((p) => p.source === input.source || `npm:${p.name}` === input.source)
        : undefined;

      let updatedCount = 0;
      if (input.action === "update_all") {
        const beforeBySource = new Map(before.packages.map((p) => [p.source, p.installedVersion]));
        for (const p of after.packages) {
          if (p.installedVersion && p.installedVersion !== beforeBySource.get(p.source)) {
            updatedCount += 1;
          }
        }
      } else if (
        ok &&
        nextPkg?.installedVersion &&
        nextPkg.installedVersion !== prevPkg?.installedVersion
      ) {
        updatedCount = 1;
      }

      const changed =
        ok &&
        (updatedCount > 0 ||
          after.packages.length !== before.packages.length ||
          input.action === "install" ||
          input.action === "remove");
      const recycledIdleSessions = changed ? (this.engines?.recycleIdleSessions("pi") ?? 0) : 0;

      const message = !ok
        ? `Pi 插件操作失败（退出码 ${out.exitCode}）`
        : input.action === "install"
          ? `已安装插件 ${input.source}`
          : input.action === "remove"
            ? `已移除插件 ${input.source}`
            : input.action === "update_all"
              ? updatedCount > 0
                ? `已更新 ${updatedCount} 个 Pi 插件`
                : "所有 Pi 插件均已是最新版本"
              : updatedCount > 0 && prevPkg?.installedVersion && nextPkg?.installedVersion
                ? `${nextPkg.name} 已从 v${prevPkg.installedVersion} 升级至 v${nextPkg.installedVersion}`
                : `${nextPkg?.name ?? input.source} 检查完成，已是最新`;

      return {
        ok,
        action: input.action,
        source: input.source,
        updatedCount,
        previousVersion: prevPkg?.installedVersion ?? null,
        currentVersion: nextPkg?.installedVersion ?? null,
        recycledIdleSessions,
        command: input.displayCommand,
        durationMs: Date.now() - startedAt,
        message,
        output: combinedOutput,
        overview: after,
      };
    })();

    this.inFlightAction = task;
    try {
      return await task;
    } finally {
      this.inFlightAction = null;
    }
  }

  async updateAll(opts: { readonly force?: boolean } = {}): Promise<PiPackageActionResult> {
    return this.runPiMutation({
      action: "update_all",
      source: null,
      args: ["update", "--extensions"],
      displayCommand: "pi update --extensions",
      force: opts.force === true,
    });
  }

  async updateOne(
    rawSource: string,
    opts: { readonly force?: boolean } = {},
  ): Promise<PiPackageActionResult> {
    const source = validatePiPackageSource(rawSource);
    return this.runPiMutation({
      action: "update",
      source,
      args: ["update", source],
      displayCommand: `pi update ${source}`,
      force: opts.force === true,
    });
  }

  async installPackage(rawSource: string): Promise<PiPackageActionResult> {
    const source = validatePiPackageSource(rawSource);
    return this.runPiMutation({
      action: "install",
      source,
      args: ["install", source],
      displayCommand: `pi install ${source}`,
      force: true,
    });
  }

  async removePackage(
    rawSource: string,
    opts: { readonly force?: boolean } = {},
  ): Promise<PiPackageActionResult> {
    const source = validatePiPackageSource(rawSource);
    return this.runPiMutation({
      action: "remove",
      source,
      args: ["remove", source],
      displayCommand: `pi remove ${source}`,
      force: opts.force === true,
    });
  }
}
