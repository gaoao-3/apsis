import { execFile } from "node:child_process";
import path from "node:path";
import type { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import type {
  PiModelProviderStore,
  PiProviderInferenceConfig,
} from "../channels/PiModelProviders.ts";
import type { DaemonConfig } from "../config.ts";
import type { KeyCodeDatabase } from "../db.ts";
import type { CliHarnessDriver, HarnessModelDescriptor } from "../harness/CliHarnessSessionManager.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import type {
  AttachmentRef,
  ChannelConfig,
  ModelDescriptor,
  ThreadMessage,
  ThreadSummary,
  ThreadTitleCandidateModel,
  ThreadTitleCandidateSource,
  ThreadTitleNamingMode,
  ThreadTitleNamingSettings,
  ThreadTitleSummarizeResult,
} from "../types.ts";

const META_KEY_TITLE_NAMING = "thread_title_naming_v1";
const SMART_TITLE_MAX_CHARS = 24;
const GENERATED_TITLE_MAX_CHARS = 36;
const MODEL_SUMMARY_TIMEOUT_MS = 12_000;
const CLI_SUMMARY_TIMEOUT_MS = 15_000;

const PLACEHOLDER_TITLES = new Set([
  "",
  "新会话",
  "未命名会话",
  "新对话",
  "new chat",
  "untitled",
]);

const LIGHTWEIGHT_MODEL_HINTS = [
  "flash-lite",
  "flash",
  "mini",
  "haiku",
  "nano",
  "small",
  "8b",
  "7b",
  "turbo",
  "deepseek-chat",
];

const CN_FILLER_PREFIX_RE =
  /^(?:你好[，,!\s]*|请问[，,\s]*|请你帮我|请帮我|帮我|麻烦你|麻烦|想请你|我想让你|我想|我需要你|能否|可以帮我|请)\s*/;
const EN_FILLER_PREFIX_RE =
  /^(?:(?:hi|hello|hey)[,!\s]+)?(?:could you(?: please)?|can you(?: please)?|would you(?: please)?|please|help me(?:\s+to)?|i want(?: you)? to|i need(?: you)? to)\s+/i;

const DEFAULT_TITLE_SYSTEM_PROMPT =
  "你是一个会话标题生成器。请根据用户需求与对话上下文，总结出一个简短、精准、信息密度高的会话标题。\n" +
  "要求：\n" +
  "1. 仅输出标题本身，不要引号、书名号、序号、前缀（如“标题：”）或额外解释。\n" +
  "2. 中文尽量控制在 4~14 个字，英文尽量控制在 2~6 个词；保留关键模块名或动作（如 修复/优化/实现/排查）。\n" +
  "3. 跟随对话主要语言（中文对话输出中文标题，英文对话输出英文标题）。";

export function isPlaceholderThreadTitle(title: string | null | undefined): boolean {
  const normalized = (title ?? "").trim().toLowerCase();
  return PLACEHOLDER_TITLES.has(normalized);
}

export function normalizeTitleNamingMode(raw: unknown): ThreadTitleNamingMode {
  if (raw === "model" || raw === "manual" || raw === "smart") {
    return raw;
  }
  return "smart";
}

function truncateCleanly(text: string, maxChars: number): string {
  const clean = text.trim();
  if (clean.length <= maxChars) return clean;
  const slice = clean.slice(0, maxChars);
  // 英文/ASCII 尽量按词边界截断，避免半个单词
  const isMostlyAscii = /^[\x20-\x7e]+$/.test(slice);
  if (isMostlyAscii) {
    const lastSpace = slice.lastIndexOf(" ");
    if (lastSpace >= Math.floor(maxChars * 0.5)) {
      return slice.slice(0, lastSpace).replace(/[-–—,:;.!?/]+$/, "").trim();
    }
  }
  return slice.replace(/[-–—,:;.!?/、，。；：]+$/, "").trim() || slice.trim();
}

function formatAttachmentFallbackTitle(
  attachments?: readonly { readonly name?: string; readonly kind?: string }[],
): string | null {
  if (!attachments || attachments.length === 0) return null;
  const first = attachments[0];
  const isImage =
    first?.kind === "image" ||
    Boolean(first?.name && /\.(png|jpe?g|gif|webp|bmp|heic)$/i.test(first.name));
  if (isImage) {
    return attachments.length > 1 ? `分析 ${attachments.length} 张图片` : "查看图片";
  }
  const name = first?.name?.trim();
  if (name) {
    return truncateCleanly(`查看 ${path.basename(name)}`, SMART_TITLE_MAX_CHARS);
  }
  return `查看 ${attachments.length} 个附件`;
}

/**
 * 智能首句提炼：
 * - 移除代码块并兜底语言提示；
 * - 去掉 `/slash` 指令前缀与冗余客套话；
 * - 简化 `@path/to/File.kt` 引用为文件名；
 * - 按换行与首句标点截取核心意图，避免生硬 `slice(0, 32)` 截断。
 */
export function deriveSmartThreadTitle(
  text: string,
  attachments?: readonly { readonly name?: string; readonly kind?: string }[],
): string | null {
  const raw = text.trim();
  if (!raw) {
    return formatAttachmentFallbackTitle(attachments);
  }

  let firstFenceLang = "";
  const withoutCodeBlocks = raw
    .replace(/```([a-zA-Z0-9_-]*)\r?\n[\s\S]*?```/g, (_m, lang: string) => {
      if (!firstFenceLang && lang) firstFenceLang = lang.trim();
      return " ";
    })
    .replace(/```[\s\S]*?```/g, " ");

  let working = withoutCodeBlocks.trim();
  if (!working) {
    if (firstFenceLang) {
      return `${truncateCleanly(firstFenceLang, 14)} 代码片段`;
    }
    return formatAttachmentFallbackTitle(attachments) ?? "代码片段";
  }

  // 去掉开头的斜杠命令（仅当后面还有实际需求时）
  const slashMatch = working.match(/^\/[a-zA-Z0-9_:-]+(?:\s+([\s\S]+))$/);
  if (slashMatch?.[1]?.trim()) {
    working = slashMatch[1].trim();
  }

  // 选取第一行非空内容
  const firstNonEmptyLine =
    working
      .split(/\r?\n/)
      .map((line) => line.trim())
      .find((line) => line.length > 0) ?? "";

  let clean = firstNonEmptyLine
    // Markdown 列表、标题、引用与链接文本保留
    .replace(/^#{1,6}\s+/, "")
    .replace(/^[>\-*+]\s+/, "")
    .replace(/\[([^\]]+)\]\([^)]+\)/g, "$1")
    // `@src/foo/Bar.kt` -> `Bar.kt`
    .replace(/@([^\s]+)/g, (_m, ref: string) => {
      const normalized = ref.replace(/[\\/]+$/, "");
      const idx = Math.max(normalized.lastIndexOf("/"), normalized.lastIndexOf("\\"));
      return idx >= 0 && idx < normalized.length - 1 ? normalized.slice(idx + 1) : normalized;
    })
    .replace(/`([^`]+)`/g, "$1")
    .replace(/[*_~]+/g, "")
    .replace(/\s+/g, " ")
    .trim();

  // 剥离开头常见客套前缀（仅在剩余有意义文本时）
  for (let i = 0; i < 2; i++) {
    const strippedCn = clean.replace(CN_FILLER_PREFIX_RE, "").trim();
    if (strippedCn.length >= 4 && strippedCn !== clean) {
      clean = strippedCn;
      continue;
    }
    const strippedEn = clean.replace(EN_FILLER_PREFIX_RE, "").trim();
    if (strippedEn.length >= 4 && strippedEn !== clean) {
      clean = strippedEn;
      continue;
    }
    break;
  }

  // 首句/子句分割（第一句 >= 6 字时优先取首句；中文句末标点后通常无空格）
  const clauseMatch = clean.match(/^(.{6,}?)[。？！?!；;]/);
  if (clauseMatch?.[1]?.trim()) {
    clean = clauseMatch[1].trim();
  }

  clean = clean.replace(/^[，,、。.：:;；！!？?]+|[，,、。.：:;；！!？?]+$/g, "").trim();
  if (!clean) {
    return formatAttachmentFallbackTitle(attachments);
  }
  return truncateCleanly(clean, SMART_TITLE_MAX_CHARS);
}

/** 清洗大模型返回的原始标题文本（去思考标签、引号、前缀与标点）。 */
export function sanitizeGeneratedThreadTitle(raw: string): string | null {
  let cleaned = raw
    .replace(/<think>[\s\S]*?<\/think>/gi, " ")
    .trim();
  if (!cleaned) return null;

  const firstLine =
    cleaned
      .split(/\r?\n/)
      .map((line) => line.trim())
      .find((line) => line.length > 0 && !line.startsWith("```")) ?? "";

  cleaned = firstLine
    .replace(/^(?:会话标题|标题|title)\s*[:：]\s*/i, "")
    .replace(/^[-*#>\s]+/, "")
    .replace(/^["'“”‘’「」《》【】`]+|["'“”‘’「」《》【】`]+$/g, "")
    .replace(/[.。？！?!；;，,、：:]+$/g, "")
    .replace(/^["'“”‘’「」《》【】`]+|["'“”‘’「」《》【】`]+$/g, "")
    .replace(/\s+/g, " ")
    .trim();

  if (cleaned.length < 2) return null;
  return truncateCleanly(cleaned, GENERATED_TITLE_MAX_CHARS);
}

function isLightweightModelId(modelId: string): boolean {
  const lower = modelId.toLowerCase();
  return LIGHTWEIGHT_MODEL_HINTS.some((hint) => lower.includes(hint));
}

export function pickRecommendedAutoModel(
  candidates: readonly ThreadTitleCandidateModel[],
  threadProvider?: string | null,
  threadModelId?: string | null,
  threadChannelId?: string | null,
): ThreadTitleCandidateModel | null {
  if (candidates.length === 0) return null;
  const httpCandidates = candidates.filter(
    (c) => c.source === "pi-provider" || c.source === "pi-catalog",
  );
  const lightConfigured = httpCandidates.find(
    (c) => c.source === "pi-provider" && isLightweightModelId(c.modelId),
  );
  if (lightConfigured) return lightConfigured;

  const lightCatalog = httpCandidates.find((c) => isLightweightModelId(c.modelId));
  if (lightCatalog) return lightCatalog;

  if (threadProvider && threadModelId) {
    const matchingChannel = threadChannelId
      ? candidates.find(
          (c) =>
            c.channelId === threadChannelId &&
            c.provider === threadProvider &&
            c.modelId === threadModelId,
        )
      : undefined;
    if (matchingChannel) return matchingChannel;

    const matchingCurrent = candidates.find(
      (c) => c.provider === threadProvider && c.modelId === threadModelId,
    );
    if (matchingCurrent) return matchingCurrent;
  }

  const lightAgy = candidates.find(
    (c) => c.source === "agy" && isLightweightModelId(c.modelId),
  );
  if (lightAgy) return lightAgy;

  if (httpCandidates[0]) return httpCandidates[0];

  const anyAgy = candidates.find((c) => c.source === "agy");
  if (anyAgy) return anyAgy;

  const lightCli = candidates.find((c) => isLightweightModelId(c.modelId));
  return lightCli ?? candidates[0] ?? null;
}

export function buildTitleSummaryTranscript(messages: readonly ThreadMessage[]): string {
  const lines: string[] = [];
  let totalChars = 0;
  for (const msg of messages.slice(0, 6)) {
    if (msg.role !== "user" && msg.role !== "assistant") continue;
    const body = (msg.text ?? "").trim().replace(/\s+/g, " ");
    const attachNote =
      !body && msg.attachments.length > 0
        ? `[附件: ${msg.attachments.map((a) => a.name).join(", ")}]`
        : "";
    const content = body || attachNote;
    if (!content) continue;
    const slice = content.length > 420 ? `${content.slice(0, 420)}…` : content;
    const who = msg.role === "user" ? "用户" : "助手";
    const line = `${who}：${slice}`;
    if (totalChars + line.length > 1800 && lines.length > 0) break;
    lines.push(line);
    totalChars += line.length;
  }
  return lines.join("\n");
}

function resolveEnvApiKeyForProvider(providerId: string): string | null {
  switch (providerId) {
    case "openai":
      return process.env.OPENAI_API_KEY?.trim() || null;
    case "anthropic":
      return process.env.ANTHROPIC_API_KEY?.trim() || null;
    case "google":
    case "gemini":
    case "google-generative-ai":
      return (
        process.env.GEMINI_API_KEY?.trim() ||
        process.env.GOOGLE_API_KEY?.trim() ||
        null
      );
    case "deepseek":
      return process.env.DEEPSEEK_API_KEY?.trim() || null;
    case "openrouter":
      return process.env.OPENROUTER_API_KEY?.trim() || null;
    default:
      return null;
  }
}

function builtinEndpointForProvider(
  providerId: string,
): { readonly api: string; readonly baseUrl: string } | null {
  switch (providerId) {
    case "openai":
      return { api: "openai-completions", baseUrl: "https://api.openai.com/v1" };
    case "anthropic":
      return { api: "anthropic-messages", baseUrl: "https://api.anthropic.com" };
    case "google":
    case "gemini":
    case "google-generative-ai":
      return {
        api: "google-generative-ai",
        baseUrl: "https://generativelanguage.googleapis.com/v1beta",
      };
    case "deepseek":
      return { api: "openai-completions", baseUrl: "https://api.deepseek.com/v1" };
    case "openrouter":
      return { api: "openai-completions", baseUrl: "https://openrouter.ai/api/v1" };
    default:
      return null;
  }
}

function extractModelResponseText(api: string, json: unknown): string {
  if (!json || typeof json !== "object") return "";
  const obj = json as Record<string, unknown>;

  if (api === "anthropic-messages") {
    const blocks = Array.isArray(obj.content) ? obj.content : [];
    for (const block of blocks) {
      if (block && typeof block === "object") {
        const rec = block as Record<string, unknown>;
        if (rec.type === "text" && typeof rec.text === "string" && rec.text.trim()) {
          return rec.text;
        }
      }
    }
    return "";
  }

  if (api === "google-generative-ai") {
    const candidates = Array.isArray(obj.candidates) ? obj.candidates : [];
    const first = candidates[0] as Record<string, unknown> | undefined;
    const content = first?.content as Record<string, unknown> | undefined;
    const parts = Array.isArray(content?.parts) ? content.parts : [];
    for (const part of parts) {
      if (part && typeof part === "object") {
        const text = (part as Record<string, unknown>).text;
        if (typeof text === "string" && text.trim()) return text;
      }
    }
    return "";
  }

  if (api === "openai-responses") {
    if (typeof obj.output_text === "string" && obj.output_text.trim()) {
      return obj.output_text;
    }
    const output = Array.isArray(obj.output) ? obj.output : [];
    for (const item of output) {
      if (!item || typeof item !== "object") continue;
      const content = Array.isArray((item as Record<string, unknown>).content)
        ? ((item as Record<string, unknown>).content as unknown[])
        : [];
      for (const part of content) {
        if (part && typeof part === "object") {
          const text = (part as Record<string, unknown>).text;
          if (typeof text === "string" && text.trim()) return text;
        }
      }
    }
    return "";
  }

  // openai-completions
  const choices = Array.isArray(obj.choices) ? obj.choices : [];
  const first = choices[0] as Record<string, unknown> | undefined;
  const message = first?.message as Record<string, unknown> | undefined;
  if (typeof message?.content === "string") return message.content;
  if (Array.isArray(message?.content)) {
    for (const part of message.content) {
      if (part && typeof part === "object") {
        const text = (part as Record<string, unknown>).text;
        if (typeof text === "string" && text.trim()) return text;
      }
    }
  }
  return "";
}

function buildProtocolRequest(input: {
  readonly cfg: PiProviderInferenceConfig;
  readonly modelId: string;
  readonly systemPrompt: string;
  readonly userPrompt: string;
}): { readonly url: string; readonly headers: Record<string, string>; readonly body: unknown } {
  const { cfg, modelId, systemPrompt, userPrompt } = input;
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    Accept: "application/json",
    ...cfg.headers,
  };

  if (cfg.api === "anthropic-messages") {
    const url = cfg.baseUrl.endsWith("/v1")
      ? `${cfg.baseUrl}/messages`
      : `${cfg.baseUrl}/v1/messages`;
    headers["anthropic-version"] = headers["anthropic-version"] ?? "2023-06-01";
    if (cfg.apiKey) {
      if (cfg.authHeader) {
        headers["Authorization"] = `Bearer ${cfg.apiKey}`;
      } else {
        headers["x-api-key"] = cfg.apiKey;
      }
    }
    return {
      url,
      headers,
      body: {
        model: modelId,
        max_tokens: 64,
        temperature: 0.2,
        system: systemPrompt,
        messages: [{ role: "user", content: userPrompt }],
      },
    };
  }

  if (cfg.api === "google-generative-ai") {
    const sep = cfg.baseUrl.includes("?") ? "&" : "?";
    const base = `${cfg.baseUrl}/models/${encodeURIComponent(modelId)}:generateContent`;
    const url = cfg.apiKey ? `${base}${sep}key=${encodeURIComponent(cfg.apiKey)}` : base;
    return {
      url,
      headers,
      body: {
        systemInstruction: { parts: [{ text: systemPrompt }] },
        contents: [{ role: "user", parts: [{ text: userPrompt }] }],
        generationConfig: {
          temperature: 0.2,
          maxOutputTokens: 64,
        },
      },
    };
  }

  if (cfg.apiKey) {
    headers["Authorization"] = `Bearer ${cfg.apiKey}`;
  }

  if (cfg.api === "openai-responses") {
    return {
      url: `${cfg.baseUrl}/responses`,
      headers,
      body: {
        model: modelId,
        instructions: systemPrompt,
        input: userPrompt,
        max_output_tokens: 64,
        temperature: 0.2,
      },
    };
  }

  return {
    url: `${cfg.baseUrl}/chat/completions`,
    headers,
    body: {
      model: modelId,
      temperature: 0.2,
      max_tokens: 64,
      messages: [
        { role: "system", content: systemPrompt },
        { role: "user", content: userPrompt },
      ],
    },
  };
}

export type CliTitleRunner = (input: {
  readonly driver: CliHarnessDriver;
  readonly channelId?: string | null;
  readonly modelId: string;
  readonly prompt: string;
}) => Promise<string>;

export type AgyTitleRunner = (input: {
  readonly channelId?: string | null;
  readonly modelId: string;
  readonly systemPrompt: string;
  readonly userPrompt: string;
}) => Promise<string>;

export type PiRpcTitleRunner = (input: {
  readonly channelId?: string | null;
  readonly provider: string;
  readonly modelId: string;
  readonly systemPrompt: string;
  readonly userPrompt: string;
}) => Promise<string>;

export interface ThreadTitleServiceDeps {
  readonly db: KeyCodeDatabase;
  readonly providers: PiModelProviderStore;
  readonly getPiCatalog: () => { readonly models: readonly ModelDescriptor[] };
  readonly listHarnessModels: () => Readonly<
    Record<CliHarnessDriver, readonly HarnessModelDescriptor[]>
  >;
  readonly getAgyModels?: () => readonly { readonly modelId: string; readonly name: string }[];
  readonly refreshAgyModels?: (
    force?: boolean,
  ) => Promise<readonly { readonly modelId: string; readonly name: string }[]>;
  readonly refreshPiCatalog?: (force?: boolean) => Promise<void>;
  readonly channels?: ChannelRegistry;
  readonly config?: Pick<DaemonConfig, "claudeBin" | "codexBin">;
  readonly bus: DaemonEventBus;
  readonly fetchFn?: typeof fetch;
  readonly cliRunner?: CliTitleRunner;
  readonly agyRunner?: AgyTitleRunner;
  readonly piRpcRunner?: PiRpcTitleRunner;
}

export class ThreadTitleService {
  private readonly db: KeyCodeDatabase;
  private readonly providers: PiModelProviderStore;
  private readonly getPiCatalog: () => { readonly models: readonly ModelDescriptor[] };
  private readonly listHarnessModels: () => Readonly<
    Record<CliHarnessDriver, readonly HarnessModelDescriptor[]>
  >;
  private readonly getAgyModels?: () => readonly { readonly modelId: string; readonly name: string }[];
  private readonly refreshAgyModels?: (
    force?: boolean,
  ) => Promise<readonly { readonly modelId: string; readonly name: string }[]>;
  private readonly refreshPiCatalog?: (force?: boolean) => Promise<void>;
  private readonly channels?: ChannelRegistry;
  private readonly config?: Pick<DaemonConfig, "claudeBin" | "codexBin">;
  private readonly bus: DaemonEventBus;
  private readonly fetchFn: typeof fetch;
  private readonly cliRunner: CliTitleRunner;
  private readonly agyRunner?: AgyTitleRunner;
  private readonly piRpcRunner?: PiRpcTitleRunner;
  private readonly activeBackgroundJobs = new Set<Promise<void>>();

  constructor(deps: ThreadTitleServiceDeps) {
    this.db = deps.db;
    this.providers = deps.providers;
    this.getPiCatalog = deps.getPiCatalog;
    this.listHarnessModels = deps.listHarnessModels;
    this.getAgyModels = deps.getAgyModels;
    this.refreshAgyModels = deps.refreshAgyModels;
    this.refreshPiCatalog = deps.refreshPiCatalog;
    this.channels = deps.channels;
    this.config = deps.config;
    this.bus = deps.bus;
    this.fetchFn = deps.fetchFn ?? fetch;
    this.cliRunner = deps.cliRunner ?? ((input) => this.runCliOneShot(input));
    this.agyRunner = deps.agyRunner;
    this.piRpcRunner = deps.piRpcRunner;
  }

  getSettings(): ThreadTitleNamingSettings {
    const raw = this.db.getMeta(META_KEY_TITLE_NAMING);
    if (!raw) {
      return { mode: "smart", channelId: null, provider: null, modelId: null, customPrompt: null };
    }
    try {
      const parsed = JSON.parse(raw) as Partial<ThreadTitleNamingSettings>;
      const channelId =
        typeof parsed.channelId === "string" ? parsed.channelId.trim() || null : null;
      const provider = typeof parsed.provider === "string" ? parsed.provider.trim() || null : null;
      const modelId = typeof parsed.modelId === "string" ? parsed.modelId.trim() || null : null;
      const customPrompt =
        typeof parsed.customPrompt === "string" ? parsed.customPrompt.trim().slice(0, 400) || null : null;
      return {
        mode: normalizeTitleNamingMode(parsed.mode),
        channelId: provider && modelId ? channelId : null,
        provider: provider && modelId ? provider : null,
        modelId: provider && modelId ? modelId : null,
        customPrompt,
      };
    } catch {
      return { mode: "smart", channelId: null, provider: null, modelId: null, customPrompt: null };
    }
  }

  updateSettings(patch: {
    readonly mode?: unknown;
    readonly channelId?: string | null;
    readonly provider?: string | null;
    readonly modelId?: string | null;
    readonly customPrompt?: string | null;
  }): ThreadTitleNamingSettings {
    const current = this.getSettings();
    const nextMode =
      patch.mode !== undefined ? normalizeTitleNamingMode(patch.mode) : current.mode;

    let nextChannelId = current.channelId ?? null;
    let nextProvider = current.provider;
    let nextModelId = current.modelId;
    if (patch.channelId !== undefined) {
      nextChannelId = typeof patch.channelId === "string" ? patch.channelId.trim() || null : null;
    }
    if (patch.provider !== undefined || patch.modelId !== undefined) {
      const p = typeof patch.provider === "string" ? patch.provider.trim() || null : null;
      const m = typeof patch.modelId === "string" ? patch.modelId.trim() || null : null;
      nextProvider = p && m ? p : null;
      nextModelId = p && m ? m : null;
      if (!nextProvider || !nextModelId) {
        nextChannelId = null;
      } else if (patch.channelId === undefined) {
        nextChannelId = null;
      }
    }

    const nextPrompt =
      patch.customPrompt !== undefined
        ? typeof patch.customPrompt === "string"
          ? patch.customPrompt.trim().slice(0, 400) || null
          : null
        : current.customPrompt;

    const next: ThreadTitleNamingSettings = {
      mode: nextMode,
      channelId: nextProvider && nextModelId ? nextChannelId : null,
      provider: nextProvider,
      modelId: nextModelId,
      customPrompt: nextPrompt,
    };
    this.db.setMeta(META_KEY_TITLE_NAMING, JSON.stringify(next));
    return next;
  }

  async refreshCandidateModels(force = false): Promise<ThreadTitleCandidateModel[]> {
    const channels = this.channels?.listChannels() ?? [];
    const enabledDrivers = new Set(channels.filter((c) => c.enabled).map((c) => c.driver));
    const piEnabled = channels.length === 0 || enabledDrivers.has("pi");
    const agyEnabled = channels.length === 0 || enabledDrivers.has("agy");

    const withSoftTimeout = <T>(promise: Promise<T>, ms = 12_000): Promise<T | null> =>
      new Promise((resolve) => {
        const timer = setTimeout(() => resolve(null), ms);
        promise.then(
          (val) => {
            clearTimeout(timer);
            resolve(val);
          },
          () => {
            clearTimeout(timer);
            resolve(null);
          },
        );
      });

    const jobs: Promise<unknown>[] = [];
    if (piEnabled && this.refreshPiCatalog && (force || this.getPiCatalog().models.length === 0)) {
      jobs.push(withSoftTimeout(this.refreshPiCatalog(force)));
    }
    if (
      agyEnabled &&
      this.refreshAgyModels &&
      (force || (this.getAgyModels?.().length ?? 0) === 0)
    ) {
      jobs.push(withSoftTimeout(this.refreshAgyModels(force)));
    }
    if (jobs.length > 0) {
      await Promise.allSettled(jobs);
    }
    return this.listCandidateModels();
  }

  listCandidateModels(): ThreadTitleCandidateModel[] {
    const result: ThreadTitleCandidateModel[] = [];
    const seen = new Set<string>();

    const addCandidate = (entry: ThreadTitleCandidateModel): void => {
      const key = `${entry.channelId ?? ""}::${entry.provider}::${entry.modelId}`;
      if (seen.has(key)) return;
      seen.add(key);
      result.push({
        ...entry,
        ...(entry.recommended || isLightweightModelId(entry.modelId)
          ? { recommended: true }
          : {}),
      });
    };

    const channelList = this.channels?.listChannels() ?? [];
    const enabledChannels = channelList.filter((c) => c.enabled);
    const piChannels = enabledChannels.filter((c) => c.driver === "pi");
    const agyChannels = enabledChannels.filter((c) => c.driver === "agy");
    const claudeChannels = enabledChannels.filter((c) => c.driver === "claude");
    const codexChannels = enabledChannels.filter((c) => c.driver === "codex");

    // 1. 直接配置在 models.json 的自定义/代理模型（可毫秒级直连 HTTPS API）
    const piDirectAllowed = channelList.length === 0 || piChannels.length > 0;
    const primaryPiChannelId = piChannels[0]?.id ?? "pi";
    if (piDirectAllowed) {
      for (const prov of this.providers.listProviders()) {
        if (!prov.baseUrl) continue;
        for (const m of prov.models) {
          addCandidate({
            provider: prov.id,
            modelId: m.id,
            name: m.name?.trim() || m.id,
            source: "pi-provider",
            channelId: primaryPiChannelId,
            agentLabel: "直连 API",
          });
        }
      }
    }

    // 2. Antigravity Agent 内模型（托管/本地 ACP 模型目录 + 渠道默认模型）
    const knownAgyModels = this.getAgyModels?.() ?? [];
    const targetAgyChannels =
      channelList.length === 0
        ? knownAgyModels.length > 0
          ? [{ id: "agy", name: "Antigravity", config: {} as ChannelConfig }]
          : []
        : agyChannels;
    for (const ch of targetAgyChannels) {
      const defModelId = ch.config.defaultModelId?.trim();
      if (defModelId) {
        const matched = knownAgyModels.find((m) => m.modelId === defModelId);
        addCandidate({
          provider: "agy",
          modelId: defModelId,
          name: matched?.name?.trim() || defModelId,
          source: "agy",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
      for (const m of knownAgyModels) {
        addCandidate({
          provider: "agy",
          modelId: m.modelId,
          name: m.name?.trim() || m.modelId,
          source: "agy",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
    }

    // 3. Pi Coding Agent 完整可用模型（包含 OAuth / 扩展提供商模型与渠道默认模型）
    const catalogModels = this.getPiCatalog().models;
    const targetPiChannels =
      channelList.length === 0
        ? catalogModels.length > 0
          ? [{ id: "pi", name: "Pi Coding Agent", config: {} as ChannelConfig }]
          : []
        : piChannels;
    for (const ch of targetPiChannels) {
      const defProvider = ch.config.defaultProvider?.trim();
      const defModelId = ch.config.defaultModelId?.trim();
      if (defProvider && defModelId) {
        const matched = catalogModels.find(
          (m) => m.provider === defProvider && m.id === defModelId,
        );
        addCandidate({
          provider: defProvider,
          modelId: defModelId,
          name: matched?.name || defModelId,
          source: "pi-catalog",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
      for (const m of catalogModels) {
        addCandidate({
          provider: m.provider,
          modelId: m.id,
          name: m.name || m.id,
          source: "pi-catalog",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
    }

    // 4. Claude Code Agent 渠道模型
    const harnessModels = this.listHarnessModels();
    const targetClaudeChannels =
      channelList.length === 0
        ? (harnessModels.claude?.length ?? 0) > 0
          ? [{ id: "claude", name: "Claude Code", config: {} as ChannelConfig }]
          : []
        : claudeChannels;
    for (const ch of targetClaudeChannels) {
      const defModelId = ch.config.defaultModelId?.trim();
      if (defModelId) {
        const matched = harnessModels.claude?.find((m) => m.modelId === defModelId);
        addCandidate({
          provider: "claude-cli",
          modelId: defModelId,
          name: matched?.name || defModelId,
          source: "claude-cli",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
      for (const m of harnessModels.claude ?? []) {
        addCandidate({
          provider: "claude-cli",
          modelId: m.modelId,
          name: m.name,
          source: "claude-cli",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
    }

    // 5. OpenAI Codex Agent 渠道模型
    const targetCodexChannels =
      channelList.length === 0
        ? (harnessModels.codex?.length ?? 0) > 0
          ? [{ id: "codex", name: "OpenAI Codex", config: {} as ChannelConfig }]
          : []
        : codexChannels;
    for (const ch of targetCodexChannels) {
      const defModelId = ch.config.defaultModelId?.trim();
      if (defModelId) {
        const matched = harnessModels.codex?.find((m) => m.modelId === defModelId);
        addCandidate({
          provider: "codex-cli",
          modelId: defModelId,
          name: matched?.name || defModelId,
          source: "codex-cli",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
      for (const m of harnessModels.codex ?? []) {
        addCandidate({
          provider: "codex-cli",
          modelId: m.modelId,
          name: m.name,
          source: "codex-cli",
          channelId: ch.id,
          agentLabel: ch.name,
        });
      }
    }

    return result;
  }

  /**
   * 统一首条用户消息标题处理入口：
   * - `manual`: 保持占位标题（可后续手动或点 AI 总结）
   * - `smart`: 使用改进的智能首句提炼（去代码块/斜杠命令/客套话 + 句界截断）
   * - `model`: 先立即写入智能提炼作为临时标题避免延迟等待，再在后台异步用模型总结替换（并发守护：仅当用户未手动修改时替换）
   */
  onFirstUserMessage(input: {
    readonly threadId: string;
    readonly text: string;
    readonly attachments?: readonly AttachmentRef[];
    readonly wasPlaceholder: boolean;
  }): void {
    if (!input.wasPlaceholder) return;
    const settings = this.getSettings();
    if (settings.mode === "manual") return;

    const provisional = deriveSmartThreadTitle(input.text, input.attachments);
    if (provisional) {
      this.db.updateThread(input.threadId, { title: provisional });
      this.broadcastTitleUpdate(input.threadId);
    }

    if (settings.mode !== "model") return;

    const job = this.runBackgroundModelSummary(input.threadId, provisional).finally(() => {
      this.activeBackgroundJobs.delete(job);
    });
    this.activeBackgroundJobs.add(job);
  }

  async flushBackgroundTasks(): Promise<void> {
    if (this.activeBackgroundJobs.size === 0) return;
    await Promise.allSettled(Array.from(this.activeBackgroundJobs));
  }

  private async runBackgroundModelSummary(
    threadId: string,
    provisionalTitle: string | null,
  ): Promise<void> {
    try {
      const result = await this.summarizeThread(threadId, {
        dryRun: true,
        mode: "model",
      });
      if (result.source !== "model") return;

      // 并发保护：如果用户在模型总结期间已手动重命名或由其他渠道改名，则不覆盖。
      const latest = this.db.getThreadSummary(threadId);
      if (!latest) return;
      const current = latest.title.trim();
      const unchangedFromProvisional =
        provisionalTitle !== null && current === provisionalTitle;
      if (!unchangedFromProvisional && !isPlaceholderThreadTitle(current)) {
        return;
      }

      this.db.updateThread(threadId, { title: result.title });
      this.broadcastTitleUpdate(threadId);
    } catch {
      // 后台模型总结失败时静默保留已写入的智能提炼标题，不影响主对话流
    }
  }

  async summarizeThread(
    threadId: string,
    opts?: {
      readonly channelId?: string | null;
      readonly provider?: string | null;
      readonly modelId?: string | null;
      readonly mode?: ThreadTitleNamingMode | null;
      readonly dryRun?: boolean;
    },
  ): Promise<{ readonly thread: ThreadSummary } & ThreadTitleSummarizeResult> {
    const thread = this.db.getThreadSummary(threadId);
    if (!thread) {
      throw new Error("会话不存在");
    }

    const messages = this.db.listMessages(threadId);
    const firstUser = messages.find((m) => m.role === "user");
    const smartSourceText = firstUser?.text ?? messages[0]?.text ?? "";
    const smartFallback =
      deriveSmartThreadTitle(smartSourceText, firstUser?.attachments ?? messages[0]?.attachments) ??
      (!isPlaceholderThreadTitle(thread.title) ? thread.title.trim() : null);

    const transcript = buildTitleSummaryTranscript(messages);
    if (!transcript && !smartFallback) {
      throw new Error("会话暂无消息，无法总结标题");
    }

    const settings = this.getSettings();
    const effectiveMode = opts?.mode ?? "model";

    let title: string | null = null;
    let source: "model" | "smart" = "smart";
    let modelUsed: string | null = null;
    let fallbackReason: string | null = null;

    if (effectiveMode !== "smart" && transcript) {
      const candidates = this.listCandidateModels();
      const hasExplicitModel = Boolean(opts?.provider?.trim() && opts?.modelId?.trim());
      const reqChannelId = hasExplicitModel
        ? (opts?.channelId?.trim() || null)
        : (opts?.channelId?.trim() || settings.channelId || null);
      const reqProvider = opts?.provider?.trim() || settings.provider;
      const reqModelId = opts?.modelId?.trim() || settings.modelId;

      let selected: ThreadTitleCandidateModel | null = null;
      if (reqProvider && reqModelId) {
        const matched =
          (reqChannelId
            ? candidates.find(
                (c) =>
                  c.channelId === reqChannelId &&
                  c.provider === reqProvider &&
                  c.modelId === reqModelId,
              )
            : undefined) ??
          candidates.find((c) => c.provider === reqProvider && c.modelId === reqModelId);
        const inferredSource: ThreadTitleCandidateSource =
          reqProvider === "agy"
            ? "agy"
            : reqProvider === "claude-cli"
              ? "claude-cli"
              : reqProvider === "codex-cli"
                ? "codex-cli"
                : "pi-provider";
        selected = matched ?? {
          provider: reqProvider,
          modelId: reqModelId,
          name: reqModelId,
          source: inferredSource,
          ...(reqChannelId ? { channelId: reqChannelId } : {}),
        };
      } else {
        selected = pickRecommendedAutoModel(
          candidates,
          thread.provider,
          thread.modelId,
          thread.channelId,
        );
      }

      if (!selected) {
        fallbackReason = "未配置可用模型，已使用智能提炼";
      } else {
        try {
          const generated = await this.invokeModelForTitle({
            target: selected,
            transcript,
            customPrompt: settings.customPrompt,
          });
          if (generated) {
            title = generated;
            source = "model";
            const isCustomChannel =
              Boolean(selected.channelId) &&
              !["pi", "agy", "claude", "codex"].includes(selected.channelId!) &&
              selected.source !== "pi-provider";
            modelUsed = isCustomChannel
              ? `${selected.channelId}/${selected.modelId}`
              : `${selected.provider}/${selected.modelId}`;
          } else {
            fallbackReason = "模型未返回有效标题，已使用智能提炼";
          }
        } catch (err) {
          const msg = err instanceof Error ? err.message : String(err);
          fallbackReason = `模型调用失败（${msg.slice(0, 80)}），已使用智能提炼`;
        }
      }
    }

    if (!title) {
      title = smartFallback;
      source = "smart";
    }
    if (!title) {
      throw new Error("无法从会话内容中提取有效标题");
    }

    let nextThread = thread;
    if (opts?.dryRun !== true) {
      this.db.updateThread(threadId, { title });
      nextThread = this.db.getThreadSummary(threadId) ?? thread;
      this.broadcastTitleUpdate(threadId);
    }

    return {
      thread: nextThread,
      title,
      source,
      modelUsed,
      ...(fallbackReason ? { fallbackReason } : {}),
    };
  }

  private async invokeModelForTitle(input: {
    readonly target: ThreadTitleCandidateModel;
    readonly transcript: string;
    readonly customPrompt: string | null;
  }): Promise<string | null> {
    const systemPrompt = input.customPrompt
      ? `${DEFAULT_TITLE_SYSTEM_PROMPT}\n\n额外风格偏好：${input.customPrompt}`
      : DEFAULT_TITLE_SYSTEM_PROMPT;
    const userPrompt = `请为以下对话总结一个简短会话标题：\n\n${input.transcript}`;

    if (input.target.provider === "agy" || input.target.source === "agy") {
      if (!this.agyRunner) {
        throw new Error("Antigravity 运行时未启用");
      }
      const raw = await this.agyRunner({
        channelId: input.target.channelId,
        modelId: input.target.modelId,
        systemPrompt,
        userPrompt,
      });
      return sanitizeGeneratedThreadTitle(raw);
    }

    if (input.target.provider === "claude-cli" || input.target.source === "claude-cli") {
      const raw = await this.cliRunner({
        driver: "claude",
        channelId: input.target.channelId,
        modelId: input.target.modelId,
        prompt: `${systemPrompt}\n\n${userPrompt}`,
      });
      return sanitizeGeneratedThreadTitle(raw);
    }

    if (input.target.provider === "codex-cli" || input.target.source === "codex-cli") {
      const raw = await this.cliRunner({
        driver: "codex",
        channelId: input.target.channelId,
        modelId: input.target.modelId,
        prompt: `${systemPrompt}\n\n${userPrompt}`,
      });
      return sanitizeGeneratedThreadTitle(raw);
    }

    const cfg = this.resolveHttpInferenceConfig(input.target.provider);
    if (!cfg) {
      if (this.piRpcRunner) {
        const raw = await this.piRpcRunner({
          channelId: input.target.channelId,
          provider: input.target.provider,
          modelId: input.target.modelId,
          systemPrompt,
          userPrompt,
        });
        return sanitizeGeneratedThreadTitle(raw);
      }
      throw new Error(`未找到模型提供商配置: ${input.target.provider}`);
    }

    const req = buildProtocolRequest({
      cfg,
      modelId: input.target.modelId,
      systemPrompt,
      userPrompt,
    });

    const resp = await this.fetchFn(req.url, {
      method: "POST",
      headers: req.headers,
      body: JSON.stringify(req.body),
      signal: AbortSignal.timeout(MODEL_SUMMARY_TIMEOUT_MS),
    });
    const text = await resp.text();
    if (!resp.ok) {
      throw new Error(`HTTP ${resp.status}`);
    }
    const json: unknown = text ? JSON.parse(text) : null;
    const extracted = extractModelResponseText(cfg.api, json);
    return sanitizeGeneratedThreadTitle(extracted);
  }

  private resolveHttpInferenceConfig(providerId: string): PiProviderInferenceConfig | null {
    const custom = this.providers.getProviderInferenceConfig(providerId);
    if (custom) return custom;

    const builtin = builtinEndpointForProvider(providerId);
    if (!builtin) return null;
    const apiKey =
      this.providers.getAuthCredential(providerId) ?? resolveEnvApiKeyForProvider(providerId);
    if (!apiKey) return null;

    return {
      id: providerId,
      api: builtin.api,
      baseUrl: builtin.baseUrl,
      apiKey,
      authHeader: false,
      headers: {},
      models: [],
    };
  }

  private async runCliOneShot(input: {
    readonly driver: CliHarnessDriver;
    readonly channelId?: string | null;
    readonly modelId: string;
    readonly prompt: string;
  }): Promise<string> {
    const requestedChannel = input.channelId?.trim()
      ? this.channels?.getChannel(input.channelId.trim()) ?? null
      : null;
    const channel =
      (requestedChannel && requestedChannel.driver === input.driver && requestedChannel.enabled
        ? requestedChannel
        : null) ??
      this.channels?.listChannels().find((c) => c.driver === input.driver && c.enabled);
    const bin =
      channel?.config.binPath?.trim() ||
      (input.driver === "claude"
        ? this.config?.claudeBin?.trim() || "claude"
        : this.config?.codexBin?.trim() || "codex");

    const baseArgs =
      input.driver === "claude"
        ? ["-p", "--model", input.modelId, "--no-session-persistence", input.prompt]
        : ["exec", "--model", input.modelId, "--skip-git-repo-check", input.prompt];
    const extraArgs = channel?.config.extraArgs ?? [];
    const args =
      extraArgs.length > 0
        ? [...baseArgs.slice(0, -1), ...extraArgs, baseArgs[baseArgs.length - 1]!]
        : baseArgs;

    return new Promise((resolve, reject) => {
      const env: NodeJS.ProcessEnv = {
        ...process.env,
        ...(channel?.config.env ?? {}),
      };
      const prepared = prepareCommandForSpawn(bin, args, { env });
      execFile(
        prepared.command,
        prepared.args,
        {
          timeout: CLI_SUMMARY_TIMEOUT_MS,
          maxBuffer: 512 * 1024,
          windowsHide: true,
          env,
          ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
        },
        (err, stdout, stderr) => {
          if (err) {
            reject(new Error((stderr || err.message || "CLI 总结失败").trim().slice(0, 200)));
            return;
          }
          resolve(stdout);
        },
      );
    });
  }

  private broadcastTitleUpdate(threadId: string): void {
    const updated = this.db.getThreadSummary(threadId);
    if (!updated) return;
    this.bus.broadcastAll({
      type: "shell.snapshot",
      payload: { threads: this.db.listThreadSummaries(false) },
    });
    this.bus.broadcastThread(threadId, {
      type: "thread.updated",
      payload: { threadId, thread: updated },
    });
  }
}
