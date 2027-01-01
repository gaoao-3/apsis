import { execFile } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import { promisify } from "node:util";

import { nativeFsStatSubdirs } from "../native/nativeBridge.ts";
import { createDirectoryLinkSync, removeLinkSync } from "../platform.ts";
import { setHostPluginEnabledInGeminiDir } from "./shadowHome.ts";

function syncMcpConfigToProfile(hostHome: string, profileDir?: string | null): void {
  const cleanProfile = profileDir?.trim();
  if (!cleanProfile) return;
  const target = path.join(cleanProfile, "config", "mcp_config.json");
  try {
    const stat = fs.lstatSync(target);
    if (!stat.isFile() || stat.isSymbolicLink()) return;
  } catch {
    return;
  }
  const hostFile = path.join(hostHome, ".gemini", "config", "mcp_config.json");
  const content = fs.existsSync(hostFile) ? fs.readFileSync(hostFile) : Buffer.from("{}", "utf8");
  fs.writeFileSync(target, content);
}

const execFileAsync = promisify(execFile);

const SAFE_NAME_RE = /^[a-zA-Z0-9._-]{1,64}$/;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const CLI_TIMEOUT_MS = 12_000;

export type AgyMcpRuntimeStatus = "ready" | "error" | "connecting" | "disabled" | "unknown";

export interface AgyMcpServerInfo {
  readonly name: string;
  readonly transport: "stdio" | "http" | "sse" | "plugin";
  readonly commandOrUrl: string;
  readonly args: readonly string[];
  readonly enabled: boolean;
  readonly envKeys: readonly string[];
  readonly source: string;
  readonly readOnly: boolean;
  /** 来自 agy --hub `GetMcpServerStates` 的实时运行态（Hub 离线时省略）。 */
  readonly runtimeStatus?: AgyMcpRuntimeStatus;
  readonly serverVersion?: string | null;
  readonly toolsCount?: number;
  readonly toolNames?: readonly string[];
  readonly toolErrors?: readonly string[];
  /** Hub 内部注册的服务名（用于 ToggleMcpServer / OAuth 授权流）。 */
  readonly hubServerName?: string | null;
  readonly hasAuthToken?: boolean;
  readonly authUrl?: string | null;
  readonly supportsOAuth?: boolean;
  readonly canHubToggle?: boolean;
}

export interface AgyPluginHookDetail {
  readonly group: string;
  readonly event: string;
  readonly command: string;
  readonly matcher?: string;
  readonly timeoutSec?: number;
}

export interface AgyPluginInfo {
  readonly name: string;
  readonly enabled: boolean;
  readonly version: string;
  readonly source: string;
  readonly path: string;
  readonly skills: readonly string[];
  readonly rules: readonly string[];
  readonly mcpServers: readonly string[];
  readonly hooks: readonly string[];
  readonly hookDetails?: readonly AgyPluginHookDetail[];
  /** 来自 agy --hub `GetAllPlugins` 与更新检查的富元数据。 */
  readonly displayName?: string | null;
  readonly description?: string | null;
  readonly readme?: string | null;
  readonly logoUrl?: string | null;
  readonly isBuiltin?: boolean;
  readonly marketplaceId?: string | null;
  readonly updateAvailableVersion?: string | null;
  readonly sidecarsCount?: number;
  readonly homepage?: string | null;
  readonly repository?: string | null;
}

export type AgyCustomizationKind = "rule" | "skill" | "hook" | "agent" | "command";
export type AgyCustomizationScope = "workspace" | "global" | "plugin" | "builtin";

export interface AgyCustomizationItem {
  readonly kind: AgyCustomizationKind;
  readonly name: string;
  readonly description: string;
  readonly scope: AgyCustomizationScope;
  readonly path: string;
  readonly sizeBytes: number;
  readonly editable: boolean;
  /** 来自 Hub `GetCustomizationStates` 的实时加载态（enabled / disabled / error）。 */
  readonly hubStatus?: "enabled" | "disabled" | "error" | null;
  readonly pluginName?: string | null;
}

export interface HubAuthAccountInfo {
  readonly accountId: string;
  readonly label: string | null;
  readonly email: string | null;
  readonly isDefault: boolean;
}

export interface HubAuthProviderInfo {
  readonly plugin: string;
  readonly provider: string;
  readonly type: string;
  readonly displayName: string;
  readonly accounts: readonly HubAuthAccountInfo[];
}

export interface HubBackgroundTaskInfo {
  readonly taskId: string;
  readonly conversationId: string;
  readonly stepIndex: number;
  readonly toolName: string;
  readonly title: string;
  readonly startedAt: string | null;
  readonly isDaemon: boolean;
}

export interface AgyCustomizationContent {
  readonly path: string;
  readonly name: string;
  readonly kind: AgyCustomizationKind;
  readonly scope: AgyCustomizationScope;
  readonly editable: boolean;
  readonly content: string;
  readonly sizeBytes: number;
  readonly truncated: boolean;
}

export interface AgyStoredConversationInfo {
  readonly id: string;
  readonly title: string;
  readonly sizeBytes: number;
  readonly updatedAt: string | null;
  readonly isSubagent: boolean;
}

export interface AgyStorageSummary {
  readonly dataDir: string;
  readonly totalBytes: number;
  readonly conversationCount: number;
  readonly subagentCount: number;
  readonly topConversations: readonly AgyStoredConversationInfo[];
  readonly reclaimPolicy?: import("./AgyStorageReclaimService.ts").AgyStorageReclaimPolicy | null;
}

export interface AgyCapabilitiesOverview {
  readonly cliVersion: string | null;
  readonly homePath: string;
  readonly workspacePath: string | null;
  readonly mcpServers: readonly AgyMcpServerInfo[];
  readonly plugins: readonly AgyPluginInfo[];
  readonly customizations: readonly AgyCustomizationItem[];
  readonly storage: AgyStorageSummary;
  /** 是否已直连本机 agy --hub 实时控制面。 */
  readonly hubConnected?: boolean;
  /** 来自 Hub `GetPermissionSettings` 的全局权限预设。 */
  readonly hubPermissionPreset?: string | null;
  /** 来自 Hub `ListPluginAuthProviders` 的插件认证提供方及账号列表。 */
  readonly authProviders?: readonly HubAuthProviderInfo[];
  /** 来自 Hub `ListBackgroundTasks` 的实时后台任务。 */
  readonly backgroundTasks?: readonly HubBackgroundTaskInfo[];
}

export interface AddAgyMcpServerInput {
  readonly name: string;
  readonly transport?: "stdio" | "http";
  readonly commandOrUrl: string;
  readonly args?: readonly string[];
  readonly env?: Record<string, string>;
}

export interface CompactAgyConversationsResult {
  readonly ok: boolean;
  readonly dryRun: boolean;
  readonly undo: boolean;
  readonly output: string;
}

export type CliRunner = (
  args: readonly string[],
  opts?: { readonly homePath?: string; readonly timeoutMs?: number },
) => Promise<{ readonly stdout: string; readonly stderr: string }>;

function defaultCliRunner(resolveBin: string | (() => string)): CliRunner {
  return async (args, opts) => {
    const bin = typeof resolveBin === "function" ? resolveBin() : resolveBin;
    const env: NodeJS.ProcessEnv = { ...process.env };
    if (opts?.homePath) env.HOME = opts.homePath;
    const { stdout, stderr } = await execFileAsync(bin, [...args], {
      env,
      timeout: opts?.timeoutMs ?? CLI_TIMEOUT_MS,
      maxBuffer: 2 * 1024 * 1024,
    });
    return { stdout: String(stdout ?? ""), stderr: String(stderr ?? "") };
  };
}

export function validateSafeAgyIdentifier(raw: string, label = "名称"): string {
  const trimmed = raw.trim();
  if (!SAFE_NAME_RE.test(trimmed)) {
    throw new Error(`非法${label}：仅允许字母、数字、点、下划线和连字符（1~64 字符）`);
  }
  return trimmed;
}

/** 解析 mcp_config.json（兼容 mcpServers / servers 字段，隐藏所有敏感环境变量值）。 */
export function parseMcpConfigFile(filePath: string, source = "global"): AgyMcpServerInfo[] {
  if (!fs.existsSync(filePath)) return [];
  let raw: string;
  try {
    raw = fs.readFileSync(filePath, "utf8").trim();
  } catch {
    return [];
  }
  if (!raw) return [];
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return [];
  }
  if (!parsed || typeof parsed !== "object") return [];
  const root = parsed as Record<string, unknown>;
  const table =
    (root.mcpServers && typeof root.mcpServers === "object"
      ? (root.mcpServers as Record<string, unknown>)
      : null) ??
    (root.servers && typeof root.servers === "object"
      ? (root.servers as Record<string, unknown>)
      : null);
  if (!table) return [];

  const out: AgyMcpServerInfo[] = [];
  for (const [name, value] of Object.entries(table)) {
    if (!value || typeof value !== "object") continue;
    const cfg = value as Record<string, unknown>;
    const url = [cfg.url, cfg.serverUrl, cfg.httpUrl].find((v) => typeof v === "string" && v.trim()) as
      | string
      | undefined;
    const cmd = typeof cfg.command === "string" ? cfg.command.trim() : "";
    const rawType = typeof cfg.type === "string" ? cfg.type.trim().toLowerCase() : "";
    const transport: AgyMcpServerInfo["transport"] =
      rawType === "sse" ? "sse" : url || rawType === "http" ? "http" : "stdio";
    const args = Array.isArray(cfg.args)
      ? cfg.args.filter((item): item is string => typeof item === "string")
      : [];
    const envKeys =
      cfg.env && typeof cfg.env === "object" ? Object.keys(cfg.env as Record<string, unknown>).sort() : [];
    const disabled = cfg.disabled === true || cfg.enabled === false;
    out.push({
      name,
      transport,
      commandOrUrl: url?.trim() || cmd || "(未配置命令)",
      args,
      enabled: !disabled,
      envKeys,
      source,
      readOnly: false,
    });
  }
  out.sort((a, b) => a.name.localeCompare(b.name));
  return out;
}

/** 解析 `agy plugin list --json` 输出（过滤可能混入的日志前缀）。 */
export function parsePluginListJson(stdout: string): AgyPluginInfo[] {
  const start = stdout.indexOf("[");
  const end = stdout.lastIndexOf("]");
  if (start < 0 || end <= start) return [];
  let parsed: unknown;
  try {
    parsed = JSON.parse(stdout.slice(start, end + 1));
  } catch {
    return [];
  }
  if (!Array.isArray(parsed)) return [];
  const strArr = (v: unknown): string[] =>
    Array.isArray(v) ? v.filter((x): x is string => typeof x === "string" && x.trim().length > 0) : [];
  return parsed
    .filter((item): item is Record<string, unknown> => Boolean(item && typeof item === "object"))
    .map((item) => ({
      name: typeof item.name === "string" ? item.name.trim() : "",
      enabled: item.enabled !== false,
      version: typeof item.version === "string" ? item.version.trim() : "",
      source: typeof item.source === "string" ? item.source.trim() : "local",
      path: typeof item.path === "string" ? item.path.trim() : "",
      skills: strArr(item.skills),
      rules: strArr(item.rules),
      mcpServers: strArr(item.mcpServers),
      hooks: strArr(item.hooks),
    }))
    .filter((p) => p.name.length > 0)
    .sort((a, b) => a.name.localeCompare(b.name));
}

/** 解析插件根目录 `hooks.json` 的命令明细（兼容原生 `{ group: { Event: [...] } }` 与可移植 `{ hooks: { Event: [{ matcher, hooks: [...] }] } }`）。 */
export function parsePluginHooksFile(hooksJsonPath: string): AgyPluginHookDetail[] {
  let raw: string;
  try {
    if (!fs.existsSync(hooksJsonPath)) return [];
    raw = fs.readFileSync(hooksJsonPath, "utf8").trim();
  } catch {
    return [];
  }
  if (!raw) return [];
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return [];
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return [];
  const root = parsed as Record<string, unknown>;
  const out: AgyPluginHookDetail[] = [];
  const seen = new Set<string>();

  const pushDetail = (
    group: string,
    event: string,
    entry: unknown,
    inheritedMatcher?: string,
  ) => {
    if (!entry || typeof entry !== "object" || Array.isArray(entry)) return;
    const obj = entry as Record<string, unknown>;
    if (Array.isArray(obj.hooks)) {
      const matcher = typeof obj.matcher === "string" && obj.matcher.trim() ? obj.matcher.trim() : inheritedMatcher;
      for (const nested of obj.hooks) {
        pushDetail(group, event, nested, matcher);
      }
      return;
    }
    if (typeof obj.type === "string" && obj.type.trim() && obj.type.trim() !== "command") return;
    const command = typeof obj.command === "string" ? obj.command.trim() : "";
    if (!command) return;
    const matcher =
      (typeof obj.matcher === "string" && obj.matcher.trim() ? obj.matcher.trim() : inheritedMatcher) || undefined;
    const timeoutSec =
      typeof obj.timeout === "number" && Number.isFinite(obj.timeout) && obj.timeout > 0
        ? obj.timeout
        : undefined;
    const key = `${group}\0${event}\0${matcher ?? ""}\0${command}`;
    if (seen.has(key)) return;
    seen.add(key);
    out.push({
      group,
      event,
      command,
      ...(matcher ? { matcher } : {}),
      ...(timeoutSec !== undefined ? { timeoutSec } : {}),
    });
  };

  for (const [groupName, groupValue] of Object.entries(root)) {
    if (!groupValue || typeof groupValue !== "object" || Array.isArray(groupValue)) continue;
    for (const [eventName, entries] of Object.entries(groupValue as Record<string, unknown>)) {
      if (!Array.isArray(entries)) continue;
      for (const entry of entries) {
        pushDetail(groupName, eventName, entry);
      }
    }
  }

  out.sort(
    (a, b) =>
      a.group.localeCompare(b.group) ||
      a.event.localeCompare(b.event) ||
      a.command.localeCompare(b.command),
  );
  return out;
}

function enrichPluginWithHooks(plugin: AgyPluginInfo): AgyPluginInfo {
  if (!plugin.path) return plugin;
  const details = parsePluginHooksFile(path.join(plugin.path, "hooks.json"));
  if (details.length === 0) return plugin;
  const hookGroups =
    plugin.hooks.length > 0
      ? plugin.hooks
      : [...new Set(details.map((d) => d.group))].sort((a, b) => a.localeCompare(b));
  return {
    ...plugin,
    hooks: hookGroups,
    hookDetails: details,
  };
}

function scanFallbackPlugins(homePath: string): AgyPluginInfo[] {
  const dir = path.join(homePath, ".gemini", "config", "plugins");
  let entries: fs.Dirent[];
  try {
    entries = fs.readdirSync(dir, { withFileTypes: true });
  } catch {
    return [];
  }
  const out: AgyPluginInfo[] = [];
  for (const entry of entries) {
    if (!entry.isDirectory() && !entry.isSymbolicLink()) continue;
    const pluginDir = path.join(dir, entry.name);
    const manifestPath = path.join(pluginDir, "plugin.json");
    let version = "";
    try {
      const parsed = JSON.parse(fs.readFileSync(manifestPath, "utf8")) as { version?: unknown };
      if (typeof parsed.version === "string") version = parsed.version.trim();
    } catch {
      // ignore
    }
    out.push(
      enrichPluginWithHooks({
        name: entry.name,
        enabled: true,
        version,
        source: "local",
        path: pluginDir,
        skills: [],
        rules: [],
        mcpServers: [],
        hooks: [],
      }),
    );
  }
  return out.sort((a, b) => a.name.localeCompare(b.name));
}

function extractFrontmatterMeta(filePath: string): { readonly name?: string; readonly description?: string } {
  let head = "";
  try {
    const fd = fs.openSync(filePath, "r");
    try {
      const buf = Buffer.alloc(1600);
      const bytes = fs.readSync(fd, buf, 0, buf.length, 0);
      head = buf.subarray(0, bytes).toString("utf8");
    } finally {
      fs.closeSync(fd);
    }
  } catch {
    return {};
  }
  const fmMatch = /^---\r?\n([\s\S]*?)\r?\n---/u.exec(head);
  if (fmMatch?.[1]) {
    const block = fmMatch[1];
    const name = /^name\s*:\s*["']?([^\r\n"']+)["']?/mu.exec(block)?.[1]?.trim();
    const descLine = /^description\s*:\s*["']?([^\r\n"']+)["']?/mu.exec(block)?.[1]?.trim();
    const description = descLine && descLine !== ">-" && descLine !== "|" ? descLine : undefined;
    return { ...(name ? { name } : {}), ...(description ? { description } : {}) };
  }
  const firstHeading = /^#\s+(.+)$/mu.exec(head)?.[1]?.trim();
  return firstHeading ? { description: firstHeading } : {};
}

function safeFileStat(filePath: string): fs.Stats | null {
  try {
    const st = fs.statSync(filePath);
    return st.isFile() ? st : null;
  } catch {
    return null;
  }
}

function safeReadDir(dirPath: string): fs.Dirent[] {
  try {
    return fs.readdirSync(dirPath, { withFileTypes: true });
  } catch {
    return [];
  }
}

function findGitRoot(cwd: string): string {
  let cursor = path.resolve(cwd);
  for (let i = 0; i < 8; i++) {
    if (fs.existsSync(path.join(cursor, ".git"))) return cursor;
    const parent = path.dirname(cursor);
    if (parent === cursor) break;
    cursor = parent;
  }
  return path.resolve(cwd);
}

/** 扫描工作区（向上至 .git 根）与全局 ~/.gemini 下的 Rules / Skills / Hooks / Agents / Commands。 */
export function scanAgyCustomizations(homePath: string, workspacePath?: string | null): AgyCustomizationItem[] {
  const items: AgyCustomizationItem[] = [];
  const seenPaths = new Set<string>();
  const scannedSkillDirs = new Set<string>();

  const pushFile = (
    kind: AgyCustomizationKind,
    scope: AgyCustomizationScope,
    filePath: string,
    fallbackName: string,
    fallbackDesc: string,
  ) => {
    const st = safeFileStat(filePath);
    if (!st) return;
    let key = path.resolve(filePath);
    try {
      key = fs.realpathSync(filePath);
    } catch {
      // keep resolved path
    }
    if (seenPaths.has(key)) return;
    seenPaths.add(key);
    const meta = filePath.endsWith(".md") ? extractFrontmatterMeta(filePath) : {};
    items.push({
      kind,
      name: meta.name || fallbackName,
      description: (meta.description || fallbackDesc).slice(0, 140),
      scope,
      path: filePath,
      sizeBytes: st.size,
      editable: scope === "workspace" || scope === "global",
    });
  };

  const scanSkillDir = (dirPath: string, scope: AgyCustomizationScope) => {
    let resolvedDir = path.resolve(dirPath);
    try {
      resolvedDir = fs.realpathSync(dirPath);
    } catch {
      // keep resolved path
    }
    const dirKey = `${scope}:${resolvedDir}`;
    if (scannedSkillDirs.has(dirKey)) return;
    scannedSkillDirs.add(dirKey);
    for (const entry of safeReadDir(dirPath)) {
      if (!entry.isDirectory() && !entry.isSymbolicLink()) continue;
      const skillFile = path.join(dirPath, entry.name, "SKILL.md");
      pushFile("skill", scope, skillFile, entry.name, "Antigravity Skill");
    }
  };

  const scanMarkdownDir = (
    dirPath: string,
    kind: AgyCustomizationKind,
    scope: AgyCustomizationScope,
    fallbackDesc: string,
  ) => {
    for (const entry of safeReadDir(dirPath)) {
      if (!entry.isFile() && !entry.isSymbolicLink()) continue;
      if (!entry.name.endsWith(".md") && !entry.name.endsWith(".json")) continue;
      const base = entry.name.replace(/\.(md|json)$/i, "");
      pushFile(kind, scope, path.join(dirPath, entry.name), base, fallbackDesc);
    }
  };

  const scanSkillsJson = (skillsJsonPath: string, baseDir: string, scope: AgyCustomizationScope) => {
    try {
      if (!fs.existsSync(skillsJsonPath)) return;
      const parsed = JSON.parse(fs.readFileSync(skillsJsonPath, "utf8")) as unknown;
      const rawDirs: unknown[] = Array.isArray(parsed)
        ? parsed
        : parsed && typeof parsed === "object"
          ? (
              (parsed as Record<string, unknown>).directories ??
              (parsed as Record<string, unknown>).paths ??
              (parsed as Record<string, unknown>).skills ??
              []
            ) as unknown[]
          : [];
      if (!Array.isArray(rawDirs)) return;
      for (const entry of rawDirs) {
        if (typeof entry !== "string") continue;
        const trimmed = entry.trim();
        if (!trimmed) continue;
        const expanded =
          trimmed === "~"
            ? homePath
            : trimmed.startsWith("~/") || trimmed.startsWith("~\\")
              ? path.join(homePath, trimmed.slice(2))
              : path.isAbsolute(trimmed)
                ? trimmed
                : path.resolve(baseDir, trimmed);
        scanSkillDir(expanded, scope);
      }
    } catch {
      /* ignore malformed skills.json */
    }
  };

  // 1. 工作区发现（从 cwd 向上到 git 根）
  if (workspacePath && fs.existsSync(workspacePath)) {
    const startDir = path.resolve(workspacePath);
    const stopDir = findGitRoot(startDir);
    let cur = startDir;
    for (let i = 0; i < 8; i++) {
      pushFile("rule", "workspace", path.join(cur, "GEMINI.md"), "GEMINI.md", "项目级规则");
      pushFile("rule", "workspace", path.join(cur, "AGENTS.md"), "AGENTS.md", "项目级代理规范");
      for (const dotDir of [".agents", ".agent", ".gemini"]) {
        const base = path.join(cur, dotDir);
        if (!fs.existsSync(base)) continue;
        scanMarkdownDir(path.join(base, "rules"), "rule", "workspace", "项目规则");
        scanSkillDir(path.join(base, "skills"), "workspace");
        scanSkillsJson(path.join(base, "skills.json"), base, "workspace");
        scanMarkdownDir(path.join(base, "agents"), "agent", "workspace", "自定义代理");
        scanMarkdownDir(path.join(base, "commands"), "command", "workspace", "自定义命令");
        pushFile("hook", "workspace", path.join(base, "hooks.json"), "hooks.json", "工作区生命周期 Hook");
      }
      if (cur === stopDir) break;
      const parent = path.dirname(cur);
      if (parent === cur) break;
      cur = parent;
    }
  }

  // 2. 全局发现（~/.gemini）
  const gemini = path.join(homePath, ".gemini");
  pushFile("rule", "global", path.join(gemini, "GEMINI.md"), "GEMINI.md", "全局规则");
  pushFile("rule", "global", path.join(gemini, "AGENTS.md"), "AGENTS.md", "全局代理规范");
  scanMarkdownDir(path.join(gemini, "rules"), "rule", "global", "全局规则");
  scanMarkdownDir(path.join(gemini, "config", "rules"), "rule", "global", "全局规则");
  scanSkillDir(path.join(gemini, "skills"), "global");
  scanSkillDir(path.join(gemini, "config", "skills"), "global");
  scanSkillsJson(path.join(gemini, "config", "skills.json"), path.join(gemini, "config"), "global");
  scanSkillDir(path.join(gemini, "antigravity-cli", "skills"), "global");
  scanMarkdownDir(path.join(gemini, "antigravity-cli", "rules"), "rule", "global", "全局规则");
  scanMarkdownDir(path.join(gemini, "antigravity-cli", "agents"), "agent", "global", "全局自定义代理");
  scanMarkdownDir(path.join(gemini, "antigravity-cli", "commands"), "command", "global", "全局自定义命令");
  pushFile("hook", "global", path.join(gemini, "config", "hooks.json"), "hooks.json", "全局生命周期 Hook");

  // 3. 已安装插件与内置技能（~/.gemini/config/plugins/*、~/.gemini/antigravity-cli/builtin/skills）
  const pluginsRoot = path.join(gemini, "config", "plugins");
  for (const entry of safeReadDir(pluginsRoot)) {
    if (!entry.isDirectory() && !entry.isSymbolicLink()) continue;
    const pDir = path.join(pluginsRoot, entry.name);
    scanMarkdownDir(path.join(pDir, "rules"), "rule", "plugin", `插件 ${entry.name} 规则`);
    scanSkillDir(path.join(pDir, "skills"), "plugin");
    scanMarkdownDir(path.join(pDir, "agents"), "agent", "plugin", `插件 ${entry.name} 代理`);
    scanMarkdownDir(path.join(pDir, "commands"), "command", "plugin", `插件 ${entry.name} 命令`);
    pushFile("hook", "plugin", path.join(pDir, "hooks.json"), `${entry.name}/hooks.json`, `插件 ${entry.name} Hook`);
  }
  scanSkillDir(path.join(gemini, "antigravity-cli", "builtin", "skills"), "builtin");

  return items;
}

function dirSizeBytes(targetDir: string, depth = 0): number {
  if (depth > 4) return 0;
  let total = 0;
  for (const entry of safeReadDir(targetDir)) {
    const full = path.join(targetDir, entry.name);
    if (entry.isFile()) {
      try {
        total += fs.statSync(full).size;
      } catch {
        // ignore
      }
    } else if (entry.isDirectory()) {
      total += dirSizeBytes(full, depth + 1);
    }
  }
  return total;
}

/** 统计指定 HOME（或托管 `profileDir`）下 agy 会话磁盘占用与 Top 列表（毫秒级直读，无须启语言服务）。 */
export function scanAgyStorageSummary(
  homePath: string,
  topLimit = 12,
  profileDir?: string | null,
): AgyStorageSummary {
  const managedRoot = profileDir?.trim() ? path.join(profileDir.trim(), "antigravity-acp") : null;
  const cliRoot =
    managedRoot && fs.existsSync(managedRoot)
      ? managedRoot
      : path.join(homePath, ".gemini", "antigravity-cli");
  const brainDir = path.join(cliRoot, "brain");
  const convDir = path.join(cliRoot, "conversations");
  const dbPath = path.join(cliRoot, "conversation_summaries.db");

  const metaById = new Map<
    string,
    { title: string; updatedAt: string | null; isSubagent: boolean }
  >();
  if (fs.existsSync(dbPath)) {
    let db: DatabaseSync | null = null;
    try {
      db = new DatabaseSync(dbPath, { readOnly: true });
      try {
        db.exec("PRAGMA busy_timeout = 3000;");
      } catch {
        // ignore
      }
      const cols = new Set(
        (db.prepare("PRAGMA table_info(conversation_summaries)").all() as Array<{ name?: string }>).map((c) =>
          typeof c.name === "string" ? c.name.toLowerCase() : "",
        ),
      );
      if (cols.has("conversation_id")) {
        const fields = ["conversation_id"];
        if (cols.has("title")) fields.push("title");
        if (cols.has("agent_name")) fields.push("agent_name");
        if (cols.has("parent_conversation_id")) fields.push("parent_conversation_id");
        if (cols.has("last_modified_time")) fields.push("last_modified_time AS updated_at");
        else if (cols.has("updated_at")) fields.push("updated_at");
        const rows = db.prepare(`SELECT ${fields.join(", ")} FROM conversation_summaries`).all() as Array<{
          conversation_id?: string;
          title?: string;
          agent_name?: string;
          parent_conversation_id?: string;
          updated_at?: string;
        }>;
        for (const r of rows) {
          const id = typeof r.conversation_id === "string" ? r.conversation_id.trim().toLowerCase() : "";
          if (!id) continue;
          const title =
            (typeof r.title === "string" && r.title.trim()) ||
            (typeof r.agent_name === "string" && r.agent_name.trim()) ||
            `会话 ${id.slice(0, 8)}`;
          metaById.set(id, {
            title,
            updatedAt: typeof r.updated_at === "string" && r.updated_at.trim() ? r.updated_at.trim() : null,
            isSubagent: Boolean(typeof r.parent_conversation_id === "string" && r.parent_conversation_id.trim()),
          });
        }
      }
    } catch {
      // ignore
    } finally {
      db?.close();
    }
  }

  const sizeById = new Map<string, number>();
  const nativeBrainSizes = nativeFsStatSubdirs(brainDir, 4);
  if (nativeBrainSizes) {
    for (const item of nativeBrainSizes) {
      const id = item.name.toLowerCase();
      sizeById.set(id, (sizeById.get(id) ?? 0) + item.bytes);
    }
  } else {
    for (const entry of safeReadDir(brainDir)) {
      if (!entry.isDirectory()) continue;
      const id = entry.name.toLowerCase();
      const bytes = dirSizeBytes(path.join(brainDir, entry.name));
      sizeById.set(id, (sizeById.get(id) ?? 0) + bytes);
    }
  }
  for (const entry of safeReadDir(convDir)) {
    if (!entry.isFile()) continue;
    const m = /^([0-9a-f-]{36})\.db(?:-wal|-shm)?$/i.exec(entry.name);
    if (!m?.[1]) continue;
    const id = m[1].toLowerCase();
    try {
      const sz = fs.statSync(path.join(convDir, entry.name)).size;
      sizeById.set(id, (sizeById.get(id) ?? 0) + sz);
    } catch {
      // ignore
    }
  }

  let totalBytes = 0;
  let subagentCount = 0;
  const list: AgyStoredConversationInfo[] = [];
  for (const [id, bytes] of sizeById) {
    totalBytes += bytes;
    const meta = metaById.get(id);
    const isSubagent = meta?.isSubagent ?? false;
    if (isSubagent) subagentCount += 1;
    list.push({
      id,
      title: meta?.title ?? `会话 ${id.slice(0, 8)}`,
      sizeBytes: bytes,
      updatedAt: meta?.updatedAt ?? null,
      isSubagent,
    });
  }
  list.sort((a, b) => b.sizeBytes - a.sizeBytes);
  return {
    dataDir: cliRoot,
    totalBytes,
    conversationCount: list.length,
    subagentCount,
    topConversations: list.slice(0, topLimit),
  };
}

const MAX_CUSTOMIZATION_BYTES = 256 * 1024;
const PLUGINS_CACHE_TTL_MS = 30_000;

function canonicalPath(filePath: string): string {
  const abs = path.resolve(filePath);
  try {
    return fs.realpathSync(abs);
  } catch {
    return abs;
  }
}

export class AgyCapabilitiesService {
  private readonly hostHome: string;
  private readonly runCli: CliRunner;
  private versionCache: { readonly value: string | null; readonly at: number } | null = null;
  private pluginsCache: { readonly value: AgyPluginInfo[]; readonly at: number } | null = null;

  constructor(opts?: {
    readonly hostHome?: string;
    readonly agyBin?: string;
    readonly resolveAgyBin?: () => string;
    readonly cliRunner?: CliRunner;
  }) {
    this.hostHome = opts?.hostHome ?? os.homedir();
    this.runCli = opts?.cliRunner ?? defaultCliRunner(opts?.resolveAgyBin ?? opts?.agyBin ?? "agy");
  }

  async getCliVersion(force = false): Promise<string | null> {
    if (!force && this.versionCache && Date.now() - this.versionCache.at < 10 * 60_000) {
      return this.versionCache.value;
    }
    try {
      const { stdout } = await this.runCli(["--version"], { homePath: this.hostHome, timeoutMs: 4_000 });
      const ver = stdout.trim().split(/\r?\n/)[0]?.trim() || null;
      this.versionCache = { value: ver, at: Date.now() };
      return ver;
    } catch {
      return null;
    }
  }

  invalidatePluginsCache(): void {
    this.pluginsCache = null;
  }

  async listPlugins(force = false): Promise<AgyPluginInfo[]> {
    if (!force && this.pluginsCache && Date.now() - this.pluginsCache.at < PLUGINS_CACHE_TTL_MS) {
      return this.pluginsCache.value;
    }
    try {
      const { stdout } = await this.runCli(["plugin", "list", "--json"], {
        homePath: this.hostHome,
        timeoutMs: 6_000,
      });
      const parsed = parsePluginListJson(stdout).map(enrichPluginWithHooks);
      this.pluginsCache = { value: parsed, at: Date.now() };
      return parsed;
    } catch {
      const fallback = scanFallbackPlugins(this.hostHome);
      this.pluginsCache = { value: fallback, at: Date.now() };
      return fallback;
    }
  }

  async getOverview(opts?: {
    readonly homePath?: string;
    readonly profileDir?: string | null;
    readonly managedVersion?: string | null;
    readonly workspacePath?: string | null;
    readonly force?: boolean;
  }): Promise<AgyCapabilitiesOverview> {
    const activeHome = opts?.homePath ?? this.hostHome;
    const force = opts?.force === true;
    const [rawCliVersion, plugins] = await Promise.all([this.getCliVersion(force), this.listPlugins(force)]);
    const cliVersion = rawCliVersion ?? (opts?.managedVersion ? `managed v${opts.managedVersion}` : null);

    const mcpByName = new Map<string, AgyMcpServerInfo>();
    const hostMcp = parseMcpConfigFile(path.join(this.hostHome, ".gemini", "config", "mcp_config.json"), "global");
    for (const s of hostMcp) mcpByName.set(s.name, s);
    if (path.resolve(activeHome) !== path.resolve(this.hostHome)) {
      const shadowMcp = parseMcpConfigFile(path.join(activeHome, ".gemini", "config", "mcp_config.json"), "account");
      for (const s of shadowMcp) mcpByName.set(s.name, s);
    }
    if (opts?.profileDir?.trim()) {
      const managedMcp = parseMcpConfigFile(path.join(opts.profileDir.trim(), "config", "mcp_config.json"), "account");
      for (const s of managedMcp) mcpByName.set(s.name, s);
    }
    // 将插件自带的 MCP Server 一并展示（标为只读来源，启停跟随所属插件）
    for (const plugin of plugins) {
      for (const mcpName of plugin.mcpServers) {
        if (mcpByName.has(mcpName)) continue;
        mcpByName.set(mcpName, {
          name: mcpName,
          transport: "plugin",
          commandOrUrl: "",
          args: [],
          enabled: plugin.enabled,
          envKeys: [],
          source: `plugin:${plugin.name}`,
          readOnly: true,
        });
      }
    }

    const customizations = scanAgyCustomizations(this.hostHome, opts?.workspacePath);
    const storage = scanAgyStorageSummary(activeHome, 12, opts?.profileDir);

    return {
      cliVersion,
      homePath: opts?.profileDir?.trim() || activeHome,
      workspacePath: opts?.workspacePath ?? null,
      mcpServers: [...mcpByName.values()].sort((a, b) => a.name.localeCompare(b.name)),
      plugins,
      customizations,
      storage,
    };
  }

  readCustomizationFile(opts: {
    readonly filePath: string;
    readonly workspacePath?: string | null;
  }): AgyCustomizationContent {
    const rawPath = opts.filePath.trim();
    if (!rawPath) throw new Error("缺少文件路径");
    const targetKey = canonicalPath(rawPath);
    const items = scanAgyCustomizations(this.hostHome, opts.workspacePath);
    const matched = items.find((item) => canonicalPath(item.path) === targetKey);
    if (!matched) {
      throw new Error("仅允许查看已发现的 Antigravity 规则、技能或配置文件");
    }
    const buf = fs.readFileSync(matched.path);
    const truncated = buf.byteLength > MAX_CUSTOMIZATION_BYTES;
    const content = (truncated ? buf.subarray(0, MAX_CUSTOMIZATION_BYTES) : buf).toString("utf8");
    return {
      path: matched.path,
      name: matched.name,
      kind: matched.kind,
      scope: matched.scope,
      editable: matched.editable,
      content,
      sizeBytes: buf.byteLength,
      truncated,
    };
  }

  writeCustomizationFile(opts: {
    readonly filePath: string;
    readonly content: string;
    readonly workspacePath?: string | null;
  }): { readonly ok: true; readonly path: string; readonly sizeBytes: number } {
    const rawPath = opts.filePath.trim();
    if (!rawPath) throw new Error("缺少文件路径");
    const contentBuf = Buffer.from(opts.content, "utf8");
    if (contentBuf.byteLength > MAX_CUSTOMIZATION_BYTES) {
      throw new Error("文件内容超过 256 KB 上限");
    }
    const items = scanAgyCustomizations(this.hostHome, opts.workspacePath);
    const targetKey = canonicalPath(rawPath);
    const matched = items.find((item) => canonicalPath(item.path) === targetKey);
    if (matched) {
      if (!matched.editable) {
        throw new Error("插件托管或 CLI 内置文件为只读，无法直接编辑");
      }
      fs.writeFileSync(matched.path, contentBuf);
      return { ok: true, path: matched.path, sizeBytes: contentBuf.byteLength };
    }

    // 允许新建项目级 GEMINI.md / AGENTS.md / .agents/rules/<name>.md 或全局 ~/.gemini/GEMINI.md / rules/<name>.md
    const absTarget = path.resolve(rawPath);
    const baseName = path.basename(absTarget);
    const parentDir = path.dirname(absTarget);
    const allowedParents: Array<{ readonly dir: string; readonly allowAnyMd: boolean }> = [
      { dir: path.resolve(this.hostHome, ".gemini"), allowAnyMd: false },
      { dir: path.resolve(this.hostHome, ".gemini", "rules"), allowAnyMd: true },
      { dir: path.resolve(this.hostHome, ".gemini", "config", "rules"), allowAnyMd: true },
    ];
    if (opts.workspacePath && fs.existsSync(opts.workspacePath)) {
      const wsRoot = path.resolve(opts.workspacePath);
      allowedParents.push(
        { dir: wsRoot, allowAnyMd: false },
        { dir: path.join(wsRoot, ".agents", "rules"), allowAnyMd: true },
      );
    }
    const matchedParent = allowedParents.find((entry) => path.resolve(entry.dir) === path.resolve(parentDir));
    const isAllowedFileName =
      matchedParent != null &&
      (baseName === "GEMINI.md" ||
        baseName === "AGENTS.md" ||
        (matchedParent.allowAnyMd && /^[a-zA-Z0-9._-]{1,64}\.md$/.test(baseName)));
    if (!isAllowedFileName) {
      throw new Error("仅允许编辑已有用户规则，或在项目/全局目录新建 GEMINI.md / rules/*.md");
    }
    fs.mkdirSync(parentDir, { recursive: true });
    // 防止目标文件本身是指向外部的符号链接
    if (fs.existsSync(absTarget) && fs.lstatSync(absTarget).isSymbolicLink()) {
      throw new Error("禁止覆盖符号链接目标");
    }
    fs.writeFileSync(absTarget, contentBuf);
    return { ok: true, path: absTarget, sizeBytes: contentBuf.byteLength };
  }

  async addMcpServer(
    input: AddAgyMcpServerInput,
    opts?: { readonly profileDir?: string | null },
  ): Promise<void> {
    const name = validateSafeAgyIdentifier(input.name, "MCP 名称");
    const cmdOrUrl = input.commandOrUrl.trim();
    if (!cmdOrUrl) throw new Error("缺少命令或 URL");
    const transport = input.transport === "http" || /^https?:\/\//i.test(cmdOrUrl) ? "http" : "stdio";
    const cliArgs: string[] = ["mcp", "add", "-t", transport];
    if (input.env) {
      for (const [k, v] of Object.entries(input.env)) {
        const key = validateSafeAgyIdentifier(k, "环境变量名");
        cliArgs.push("-e", `${key}=${v}`);
      }
    }
    cliArgs.push(name);
    if (cmdOrUrl.startsWith("-")) cliArgs.push("--");
    cliArgs.push(cmdOrUrl);
    if (Array.isArray(input.args)) {
      for (const arg of input.args) {
        if (typeof arg === "string" && arg.length > 0) cliArgs.push(arg);
      }
    }
    await this.runCli(cliArgs, { homePath: this.hostHome });
    syncMcpConfigToProfile(this.hostHome, opts?.profileDir);
    this.pluginsCache = null;
  }

  async toggleMcpServer(
    name: string,
    enabled: boolean,
    opts?: { readonly profileDir?: string | null },
  ): Promise<void> {
    const safe = validateSafeAgyIdentifier(name, "MCP 名称");
    await this.runCli(["mcp", enabled ? "enable" : "disable", safe], { homePath: this.hostHome });
    syncMcpConfigToProfile(this.hostHome, opts?.profileDir);
    this.pluginsCache = null;
  }

  async removeMcpServer(
    name: string,
    opts?: { readonly profileDir?: string | null },
  ): Promise<void> {
    const safe = validateSafeAgyIdentifier(name, "MCP 名称");
    await this.runCli(["mcp", "remove", safe], { homePath: this.hostHome });
    syncMcpConfigToProfile(this.hostHome, opts?.profileDir);
    this.pluginsCache = null;
  }

  async togglePlugin(
    name: string,
    enabled: boolean,
    opts?: { readonly profileDir?: string | null },
  ): Promise<void> {
    const safe = validateSafeAgyIdentifier(name, "插件名称");
    await this.runCli(["plugin", enabled ? "enable" : "disable", safe], { homePath: this.hostHome });
    if (opts?.profileDir?.trim()) {
      setHostPluginEnabledInGeminiDir(opts.profileDir.trim(), safe, enabled, this.hostHome);
    }
    this.pluginsCache = null;
  }

  private async runConversationsCli(
    cliArgs: readonly string[],
    opts?: { readonly homePath?: string; readonly profileDir?: string | null; readonly timeoutMs?: number },
  ): Promise<{ readonly stdout: string; readonly stderr: string }> {
    const managedAcpDir = opts?.profileDir?.trim()
      ? path.join(opts.profileDir.trim(), "antigravity-acp")
      : null;
    const timeoutMs = opts?.timeoutMs ?? 30_000;
    if (managedAcpDir && fs.existsSync(managedAcpDir)) {
      const tmpHome = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-agy-conv-"));
      const tmpGemini = path.join(tmpHome, ".gemini");
      const linkPath = path.join(tmpGemini, "antigravity-cli");
      try {
        fs.mkdirSync(tmpGemini, { recursive: true });
        createDirectoryLinkSync(managedAcpDir, linkPath);
        return await this.runCli(cliArgs, { homePath: tmpHome, timeoutMs });
      } finally {
        // 务必先摘除软链再删临时 HOME，避免误伤真实托管会话目录
        try {
          removeLinkSync(linkPath);
        } catch {
          /* ignore */
        }
        fs.rmSync(tmpHome, { recursive: true, force: true });
      }
    }
    return await this.runCli(cliArgs, {
      homePath: opts?.homePath ?? this.hostHome,
      timeoutMs,
    });
  }

  async compactConversations(opts?: {
    readonly homePath?: string;
    readonly profileDir?: string | null;
    readonly sessionIds?: readonly string[];
    readonly dryRun?: boolean;
    readonly undo?: boolean;
  }): Promise<CompactAgyConversationsResult> {
    const cliArgs: string[] = ["conversations", "compact", "--yes"];
    if (opts?.dryRun) cliArgs.push("--dry-run");
    if (opts?.undo) cliArgs.push("--undo");
    for (const rawId of opts?.sessionIds ?? []) {
      const clean = rawId.trim().toLowerCase();
      if (!UUID_RE.test(clean)) {
        throw new Error(`非法的会话 ID: ${rawId}`);
      }
      cliArgs.push(clean);
    }

    const { stdout, stderr } = await this.runConversationsCli(cliArgs, {
      homePath: opts?.homePath,
      profileDir: opts?.profileDir,
      timeoutMs: 30_000,
    });
    const combined = [stdout.trim(), stderr.trim()].filter(Boolean).join("\n") || "压缩任务已执行";
    return {
      ok: true,
      dryRun: Boolean(opts?.dryRun),
      undo: Boolean(opts?.undo),
      output: combined.slice(0, 4_000),
    };
  }

  async cleanConversations(opts?: {
    readonly homePath?: string;
    readonly profileDir?: string | null;
    readonly sessionIds?: readonly string[];
    readonly olderThan?: string;
    readonly keepRecent?: number;
    readonly minSize?: string;
    readonly dryRun?: boolean;
  }): Promise<{ readonly ok: true; readonly dryRun: boolean; readonly output: string }> {
    const cliArgs: string[] = ["conversations", "clean", "--yes"];
    if (opts?.dryRun) cliArgs.push("--dry-run");
    if (opts?.olderThan?.trim()) cliArgs.push("--older-than", opts.olderThan.trim());
    if (typeof opts?.keepRecent === "number" && Number.isFinite(opts.keepRecent) && opts.keepRecent > 0) {
      cliArgs.push("--keep-recent", String(Math.round(opts.keepRecent)));
    }
    if (opts?.minSize?.trim()) cliArgs.push("--min-size", opts.minSize.trim());
    for (const rawId of opts?.sessionIds ?? []) {
      const clean = rawId.trim().toLowerCase();
      if (!UUID_RE.test(clean)) {
        throw new Error(`非法的会话 ID: ${rawId}`);
      }
      cliArgs.push(clean);
    }

    const { stdout, stderr } = await this.runConversationsCli(cliArgs, {
      homePath: opts?.homePath,
      profileDir: opts?.profileDir,
      timeoutMs: 45_000,
    });
    const combined = [stdout.trim(), stderr.trim()].filter(Boolean).join("\n") || "清理任务已执行";
    return {
      ok: true,
      dryRun: Boolean(opts?.dryRun),
      output: combined.slice(0, 4_000),
    };
  }

  async getChangelog(): Promise<string> {
    const { stdout } = await this.runCli(["changelog"], {
      homePath: this.hostHome,
      timeoutMs: 8_000,
    });
    return stdout.trim().slice(0, 12_000);
  }
}
