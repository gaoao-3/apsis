import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type {
  PiModelEntry,
  PiModelProviderSummary,
  PiModelProviderTestResult,
} from "../types.ts";

interface RawModelsFile {
  $schema?: string;
  providers?: Record<string, RawProviderConfig>;
  [key: string]: unknown;
}

interface RawModelConfig {
  id: string;
  name?: string;
  reasoning?: boolean;
  input?: string[];
  contextWindow?: number;
  maxTokens?: number;
  [key: string]: unknown;
}

interface RawProviderConfig {
  name?: string;
  api?: string;
  baseUrl?: string;
  apiKey?: string;
  authHeader?: boolean;
  headers?: Record<string, string>;
  models?: RawModelConfig[];
  [key: string]: unknown;
}

export interface UpsertPiProviderInput {
  readonly id: string;
  readonly api: string;
  readonly baseUrl: string;
  readonly apiKey?: string | null;
  readonly authHeader?: boolean;
  readonly headers?: Readonly<Record<string, string>>;
  readonly models?: readonly PiModelEntry[];
}

export interface TestPiProviderInput {
  readonly id?: string;
  readonly api?: string;
  readonly baseUrl?: string;
  readonly apiKey?: string | null;
  readonly authHeader?: boolean;
  readonly headers?: Readonly<Record<string, string>>;
}

export interface PiProviderInferenceConfig {
  readonly id: string;
  readonly api: string;
  readonly baseUrl: string;
  readonly apiKey: string | null;
  readonly authHeader: boolean;
  readonly headers: Readonly<Record<string, string>>;
  readonly models: readonly PiModelEntry[];
}

export function resolvePiAgentDir(overrideDir?: string): string {
  if (overrideDir?.trim()) return path.resolve(overrideDir.trim());
  const envDir = process.env.PI_CODING_AGENT_DIR?.trim();
  if (envDir) return path.resolve(envDir);
  return path.join(os.homedir(), ".pi", "agent");
}

function readJsonFile<T>(filePath: string, fallback: T): T {
  try {
    if (!fs.existsSync(filePath)) return fallback;
    const raw = fs.readFileSync(filePath, "utf8");
    if (!raw.trim()) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function writeJsonAtomic(filePath: string, data: unknown): void {
  const dir = path.dirname(filePath);
  fs.mkdirSync(dir, { recursive: true });
  const tmpPath = `${filePath}.tmp-${process.pid}-${Date.now()}`;
  fs.writeFileSync(tmpPath, `${JSON.stringify(data, null, 2)}\n`, {
    encoding: "utf8",
    mode: 0o600,
  });
  fs.renameSync(tmpPath, filePath);
}

export function maskApiKey(raw: string | undefined): string | null {
  if (!raw || !raw.trim()) return null;
  const trimmed = raw.trim();
  if (trimmed.startsWith("$") || trimmed.startsWith("!")) return trimmed;
  if (trimmed.length <= 8) return `••••${trimmed.slice(-2)}`;
  return `${trimmed.slice(0, 4)}••••${trimmed.slice(-4)}`;
}

function resolveKeyValue(raw: string | undefined): { value: string | null; error?: string } {
  if (!raw || !raw.trim()) return { value: null };
  const trimmed = raw.trim();
  if (trimmed.startsWith("$")) {
    const envName = trimmed.slice(1).trim();
    const val = envName ? process.env[envName] : undefined;
    if (!val) {
      return { value: null, error: `环境变量 ${trimmed} 未设置` };
    }
    return { value: val };
  }
  if (trimmed.startsWith("!")) {
    return { value: null, error: "命令行形式的 apiKey 不支持在线测活，请通过 Pi CLI 验证" };
  }
  return { value: trimmed };
}

function normalizeModelEntry(entry: PiModelEntry, existing?: RawModelConfig): RawModelConfig {
  const id = entry.id.trim();
  const inputList =
    entry.input && entry.input.length > 0
      ? entry.input.map((s) => String(s).trim()).filter(Boolean)
      : undefined;

  const base: RawModelConfig = existing ? { ...existing, id } : { id };
  if (entry.name !== undefined) {
    const name = entry.name.trim();
    if (name) base.name = name;
    else delete base.name;
  }
  if (entry.reasoning !== undefined) base.reasoning = Boolean(entry.reasoning);
  if (inputList) base.input = inputList;
  if (entry.contextWindow !== undefined && Number.isFinite(entry.contextWindow) && entry.contextWindow > 0) {
    base.contextWindow = Math.floor(entry.contextWindow);
  }
  if (entry.maxTokens !== undefined && Number.isFinite(entry.maxTokens) && entry.maxTokens > 0) {
    base.maxTokens = Math.floor(entry.maxTokens);
  }
  return base;
}

function toSummary(
  id: string,
  raw: RawProviderConfig,
  authMap: Record<string, Record<string, unknown>>,
): PiModelProviderSummary {
  const hasApiKey = typeof raw.apiKey === "string" && raw.apiKey.trim().length > 0;
  const authEntry = authMap[id];
  const hasOauth = Boolean(authEntry && typeof authEntry === "object");

  let authStatus: PiModelProviderSummary["authStatus"] = "missing";
  if (hasApiKey && hasOauth) authStatus = "both";
  else if (hasApiKey) authStatus = "api_key";
  else if (hasOauth) authStatus = "oauth";

  const models: PiModelEntry[] = Array.isArray(raw.models)
    ? raw.models
        .filter((m) => m && typeof m.id === "string" && m.id.trim().length > 0)
        .map((m) => ({
          id: m.id,
          ...(m.name ? { name: m.name } : {}),
          ...(m.reasoning !== undefined ? { reasoning: Boolean(m.reasoning) } : {}),
          ...(Array.isArray(m.input) ? { input: m.input } : {}),
          ...(typeof m.contextWindow === "number" ? { contextWindow: m.contextWindow } : {}),
          ...(typeof m.maxTokens === "number" ? { maxTokens: m.maxTokens } : {}),
        }))
    : [];

  return {
    id,
    api: raw.api?.trim() || "openai-completions",
    baseUrl: raw.baseUrl?.trim() || "",
    hasApiKey,
    apiKeyPreview: maskApiKey(raw.apiKey),
    ...(raw.authHeader !== undefined ? { authHeader: Boolean(raw.authHeader) } : {}),
    ...(raw.headers && Object.keys(raw.headers).length > 0 ? { headers: raw.headers } : {}),
    models,
    authStatus,
  };
}

function extractDiscoveredModels(payload: unknown): PiModelEntry[] {
  if (!payload || typeof payload !== "object") return [];
  const obj = payload as Record<string, unknown>;
  const list = Array.isArray(obj.data)
    ? obj.data
    : Array.isArray(obj.models)
      ? obj.models
      : Array.isArray(payload)
        ? payload
        : [];

  const result: PiModelEntry[] = [];
  for (const item of list) {
    if (!item || typeof item !== "object") continue;
    const rec = item as Record<string, unknown>;
    const rawId =
      typeof rec.id === "string"
        ? rec.id
        : typeof rec.name === "string"
          ? rec.name.replace(/^models\//, "")
          : "";
    const id = rawId.trim();
    if (!id) continue;

    const displayName =
      typeof rec.display_name === "string"
        ? rec.display_name.trim()
        : typeof rec.displayName === "string"
          ? rec.displayName.trim()
          : typeof rec.name === "string" && rec.id
            ? rec.name.trim()
            : undefined;

    const contextWindow =
      typeof rec.context_length === "number"
        ? rec.context_length
        : typeof rec.inputTokenLimit === "number"
          ? rec.inputTokenLimit
          : undefined;
    const maxTokens =
      typeof rec.max_tokens === "number"
        ? rec.max_tokens
        : typeof rec.outputTokenLimit === "number"
          ? rec.outputTokenLimit
          : undefined;

    result.push({
      id,
      ...(displayName && displayName !== id ? { name: displayName } : {}),
      ...(contextWindow ? { contextWindow } : {}),
      ...(maxTokens ? { maxTokens } : {}),
    });
  }
  return result;
}

export class PiModelProviderStore {
  private readonly agentDir: string;

  constructor(agentDir?: string) {
    this.agentDir = resolvePiAgentDir(agentDir);
  }

  get modelsFilePath(): string {
    return path.join(this.agentDir, "models.json");
  }

  get authFilePath(): string {
    return path.join(this.agentDir, "auth.json");
  }

  private readModelsFile(): RawModelsFile {
    const parsed = readJsonFile<RawModelsFile>(this.modelsFilePath, {});
    return parsed && typeof parsed === "object" ? parsed : {};
  }

  private readAuthMap(): Record<string, Record<string, unknown>> {
    const parsed = readJsonFile<Record<string, Record<string, unknown>>>(this.authFilePath, {});
    return parsed && typeof parsed === "object" ? parsed : {};
  }

  listProviders(): PiModelProviderSummary[] {
    const file = this.readModelsFile();
    const providers = file.providers ?? {};
    const authMap = this.readAuthMap();
    return Object.entries(providers)
      .map(([id, raw]) => toSummary(id, raw ?? {}, authMap))
      .sort((a, b) => a.id.localeCompare(b.id));
  }

  getProvider(id: string): PiModelProviderSummary | null {
    const file = this.readModelsFile();
    const raw = file.providers?.[id];
    if (!raw) return null;
    return toSummary(id, raw, this.readAuthMap());
  }

  getAuthCredential(id: string): string | null {
    const authEntry = this.readAuthMap()[id];
    if (!authEntry || typeof authEntry !== "object") return null;
    for (const key of ["key", "apiKey", "access", "token"]) {
      const val = authEntry[key];
      if (typeof val === "string" && val.trim().length > 0) {
        return val.trim();
      }
    }
    return null;
  }

  getProviderInferenceConfig(id: string): PiProviderInferenceConfig | null {
    const file = this.readModelsFile();
    const raw = file.providers?.[id];
    if (!raw) return null;
    const baseUrl = (raw.baseUrl?.trim() || "").replace(/\/+$/, "");
    if (!baseUrl || !/^https?:\/\//i.test(baseUrl)) return null;

    const resolved = resolveKeyValue(raw.apiKey);
    const apiKey = resolved.error ? null : (resolved.value ?? this.getAuthCredential(id));
    const models: PiModelEntry[] = Array.isArray(raw.models)
      ? raw.models
          .filter((m) => m && typeof m.id === "string" && m.id.trim().length > 0)
          .map((m) => ({
            id: m.id,
            ...(m.name ? { name: m.name } : {}),
            ...(m.reasoning !== undefined ? { reasoning: Boolean(m.reasoning) } : {}),
            ...(Array.isArray(m.input) ? { input: m.input } : {}),
            ...(typeof m.contextWindow === "number" ? { contextWindow: m.contextWindow } : {}),
            ...(typeof m.maxTokens === "number" ? { maxTokens: m.maxTokens } : {}),
          }))
      : [];

    return {
      id,
      api: (raw.api?.trim() || "openai-completions").toLowerCase(),
      baseUrl,
      apiKey,
      authHeader: Boolean(raw.authHeader),
      headers: raw.headers ?? {},
      models,
    };
  }

  upsertProvider(input: UpsertPiProviderInput): PiModelProviderSummary {
    const id = input.id?.trim();
    if (!id || !/^[a-zA-Z0-9._-]+$/.test(id)) {
      throw new Error("Provider ID 仅支持字母、数字、点、下划线和连字符");
    }
    const baseUrl = input.baseUrl?.trim();
    if (!baseUrl || !/^https?:\/\//i.test(baseUrl)) {
      throw new Error("Base URL 必须以 http:// 或 https:// 开头");
    }
    const api = input.api?.trim() || "openai-completions";

    const file = this.readModelsFile();
    const providers: Record<string, RawProviderConfig> = { ...(file.providers ?? {}) };
    const existing = providers[id];

    const next: RawProviderConfig = {
      ...(existing ?? {}),
      api,
      baseUrl: baseUrl.replace(/\/+$/, ""),
    };

    if (input.apiKey !== undefined) {
      const key = input.apiKey === null ? "" : input.apiKey.trim();
      if (key) {
        next.apiKey = key;
      } else {
        delete next.apiKey;
      }
    }

    if (input.authHeader !== undefined) {
      next.authHeader = Boolean(input.authHeader);
    }

    if (input.headers !== undefined) {
      const cleaned = Object.entries(input.headers)
        .map(([k, v]) => [k.trim(), String(v)] as const)
        .filter(([k]) => k.length > 0);
      if (cleaned.length > 0) {
        next.headers = Object.fromEntries(cleaned);
      } else {
        delete next.headers;
      }
    }

    if (input.models !== undefined) {
      const existingById = new Map<string, RawModelConfig>();
      for (const m of existing?.models ?? []) {
        if (m?.id) existingById.set(m.id, m);
      }
      next.models = input.models
        .filter((m) => m && typeof m.id === "string" && m.id.trim().length > 0)
        .map((m) => normalizeModelEntry(m, existingById.get(m.id.trim())));
    } else if (!next.models) {
      next.models = [];
    }

    providers[id] = next;
    const output: RawModelsFile = {
      $schema: file.$schema ?? "https://pi.dev/schemas/models.schema.json",
      ...file,
      providers,
    };
    writeJsonAtomic(this.modelsFilePath, output);
    return toSummary(id, next, this.readAuthMap());
  }

  deleteProvider(id: string): boolean {
    const file = this.readModelsFile();
    const providers = { ...(file.providers ?? {}) };
    if (!providers[id]) return false;
    delete providers[id];
    const output: RawModelsFile = {
      ...file,
      providers,
    };
    writeJsonAtomic(this.modelsFilePath, output);
    return true;
  }

  async testProvider(input: TestPiProviderInput): Promise<PiModelProviderTestResult> {
    const startedAt = Date.now();
    const file = this.readModelsFile();
    const saved = input.id ? file.providers?.[input.id] : undefined;

    const api = (input.api?.trim() || saved?.api?.trim() || "openai-completions").toLowerCase();
    const baseUrl = (input.baseUrl?.trim() || saved?.baseUrl?.trim() || "").replace(/\/+$/, "");
    if (!baseUrl || !/^https?:\/\//i.test(baseUrl)) {
      return {
        ok: false,
        statusCode: null,
        latencyMs: Date.now() - startedAt,
        discoveredModels: [],
        error: "Base URL 无效，必须以 http:// 或 https:// 开头",
      };
    }

    const rawApiKey =
      input.apiKey !== undefined ? (input.apiKey ?? undefined) : saved?.apiKey;
    const resolvedKey = resolveKeyValue(rawApiKey);
    if (resolvedKey.error) {
      return {
        ok: false,
        statusCode: null,
        latencyMs: Date.now() - startedAt,
        discoveredModels: [],
        error: resolvedKey.error,
      };
    }

    const authHeader = input.authHeader ?? saved?.authHeader ?? false;
    const headers: Record<string, string> = {
      Accept: "application/json",
      ...(saved?.headers ?? {}),
      ...(input.headers ?? {}),
    };

    let probeUrl = `${baseUrl}/models`;
    if (api === "anthropic-messages") {
      probeUrl = baseUrl.endsWith("/v1") ? `${baseUrl}/models` : `${baseUrl}/v1/models`;
      headers["anthropic-version"] = headers["anthropic-version"] ?? "2023-06-01";
      if (resolvedKey.value) {
        if (authHeader) {
          headers["Authorization"] = `Bearer ${resolvedKey.value}`;
        } else {
          headers["x-api-key"] = resolvedKey.value;
        }
      }
    } else if (api === "google-generative-ai") {
      probeUrl = `${baseUrl}/models`;
      if (resolvedKey.value) {
        const sep = probeUrl.includes("?") ? "&" : "?";
        probeUrl = `${probeUrl}${sep}key=${encodeURIComponent(resolvedKey.value)}`;
      }
    } else {
      if (resolvedKey.value) {
        headers["Authorization"] = `Bearer ${resolvedKey.value}`;
      }
    }

    try {
      const resp = await fetch(probeUrl, {
        method: "GET",
        headers,
        signal: AbortSignal.timeout(10_000),
      });
      const latencyMs = Date.now() - startedAt;
      const text = await resp.text();
      let json: unknown = null;
      try {
        json = text ? JSON.parse(text) : null;
      } catch {
        json = null;
      }

      if (!resp.ok) {
        const errMsg =
          resp.status === 401 || resp.status === 403
            ? `认证失败（HTTP ${resp.status}）`
            : resp.status === 404 || resp.status === 405
              ? `端点可达，但未提供 /models 接口（HTTP ${resp.status}）`
              : `HTTP ${resp.status}${text ? `: ${text.slice(0, 160)}` : ""}`;
        return {
          ok: false,
          statusCode: resp.status,
          latencyMs,
          discoveredModels: [],
          error: errMsg,
        };
      }

      const discoveredModels = extractDiscoveredModels(json);
      return {
        ok: true,
        statusCode: resp.status,
        latencyMs,
        discoveredModels,
        error: null,
      };
    } catch (err) {
      return {
        ok: false,
        statusCode: null,
        latencyMs: Date.now() - startedAt,
        discoveredModels: [],
        error: err instanceof Error ? err.message : "连接失败",
      };
    }
  }
}
