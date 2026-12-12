import {
  type AcpClientCapabilities,
  type AcpClientInfo,
  type AcpConfigOption,
  type AcpInitializeResult,
  type AcpListSessionsResult,
  type AcpPromptCapabilities,
  type AcpPromptMediaBlock,
  type AcpPromptResult,
  type AcpSessionSetupResult,
  isRecord,
  parsePromptCapabilities,
} from "./protocol.ts";

/** ACP 传输层的最小契约（真实实现是 AgyAcpProcess，测试可传桩）。 */
export interface AcpTransport {
  request<T = unknown>(method: string, params: unknown, timeoutMs?: number): Promise<T>;
  notify(method: string, params: unknown): void;
  readonly isClosed: boolean;
}

/**
 * provider 侧的差异都从这里注入：clientInfo / capabilities / 会话 `_meta` / 超时。
 * 运行时本身不认识任何 provider（对应 T3 的 `AcpSessionRuntime` + 各 driver 的 support 层）。
 */
export interface AcpRuntimeProfile {
  readonly clientInfo: AcpClientInfo;
  readonly clientCapabilities: AcpClientCapabilities;
  readonly protocolVersion?: number;
  readonly initTimeoutMs?: number;
  readonly sessionTimeoutMs?: number;
  readonly promptTimeoutMs?: number;
  readonly closeTimeoutMs?: number;
  /** provider 专有 `_meta`，例如 agy 的 `{antigravity:{systemPrompt:{append}}}`。 */
  readonly sessionMeta?: (input: {
    readonly contextSeed: string | null;
  }) => Readonly<Record<string, unknown>> | undefined;
  /** 非致命错误的留痕出口（默认 console.warn）。 */
  readonly onWarn?: (message: string) => void;
}

export interface AcpCreateSessionInput {
  readonly cwd: string;
  readonly mcpServers?: readonly Readonly<Record<string, unknown>>[];
  readonly additionalDirectories?: readonly string[];
  readonly contextSeed?: string | null;
}

export interface AcpResumeSessionInput {
  readonly sessionId: string;
  readonly cwd: string;
  readonly mcpServers?: readonly Readonly<Record<string, unknown>>[];
  readonly additionalDirectories?: readonly string[];
}

export interface AcpOpenedSession<TModel = unknown> {
  readonly result: AcpSessionSetupResult<TModel>;
  readonly sessionId: string;
  readonly method: "session/new" | "session/resume" | "session/load" | "session/fork";
}

const DEFAULT_INIT_TIMEOUT_MS = 60_000;
const DEFAULT_SESSION_TIMEOUT_MS = 120_000;
const DEFAULT_PROMPT_TIMEOUT_MS = 60 * 60_000;
const DEFAULT_CLOSE_TIMEOUT_MS = 5_000;

/**
 * 一次 ACP 会话的运行时封装。
 *
 * 负责：initialize（含缓存与能力解析）、session/new、resume→load 回落、
 * prompt、cancel、close、set_mode、set_config_option（model 走 set_model 回落）。
 * 不负责：线程/队列/DB/UI 事件 —— 那些留在引擎层。
 */
export class AcpSessionRuntime {
  private readonly transport: AcpTransport;
  private readonly profile: AcpRuntimeProfile;
  private initializePromise: Promise<AcpInitializeResult> | null = null;
  private promptCapabilities: AcpPromptCapabilities = {
    image: false,
    audio: false,
    embeddedContext: false,
  };

  constructor(transport: AcpTransport, profile: AcpRuntimeProfile) {
    this.transport = transport;
    this.profile = profile;
  }

  /** initialize 协商出的多模态 prompt 能力。 */
  get capabilities(): AcpPromptCapabilities {
    return this.promptCapabilities;
  }

  get isClosed(): boolean {
    return this.transport.isClosed;
  }

  /** 幂等 initialize：并发调用共享同一次握手。 */
  initialize(): Promise<AcpInitializeResult> {
    if (this.initializePromise) return this.initializePromise;
    const params = {
      protocolVersion: this.profile.protocolVersion ?? 1,
      clientCapabilities: this.profile.clientCapabilities,
      clientInfo: this.profile.clientInfo,
    };
    this.initializePromise = this.transport
      .request<AcpInitializeResult>(
        "initialize",
        params,
        this.profile.initTimeoutMs ?? DEFAULT_INIT_TIMEOUT_MS,
      )
      .then((result) => {
        this.promptCapabilities = parsePromptCapabilities(result);
        return result ?? {};
      })
      .catch((err: unknown) => {
        // 失败不缓存，允许重试（例如进程刚起、pty 还没就绪）。
        this.initializePromise = null;
        throw err;
      });
    return this.initializePromise;
  }

  /** 新建会话；`_meta` 由 profile 注入。 */
  async createSession<TModel = unknown>(input: AcpCreateSessionInput): Promise<AcpOpenedSession<TModel>> {
    const params: Record<string, unknown> = {
      cwd: input.cwd,
      mcpServers: [...(input.mcpServers ?? [])],
      ...this.directoryParams(input.additionalDirectories),
    };
    const meta = this.profile.sessionMeta?.({ contextSeed: input.contextSeed ?? null });
    if (meta && Object.keys(meta).length > 0) params._meta = meta;
    const result = await this.transport.request<AcpSessionSetupResult<TModel>>(
      "session/new",
      params,
      this.profile.sessionTimeoutMs ?? DEFAULT_SESSION_TIMEOUT_MS,
    );
    const sessionId = result?.sessionId;
    if (!sessionId) throw new Error("Antigravity 未返回有效会话 ID");
    return { result: result ?? {}, sessionId, method: "session/new" };
  }

  /**
   * 恢复会话：先试 `session/resume`（保留配置项），失败回落 `session/load`。
   * 两者都失败时抛出最后一次错误，由调用方决定是新建会话还是报错。
   */
  async resumeSession<TModel = unknown>(input: AcpResumeSessionInput): Promise<AcpOpenedSession<TModel>> {
    const base: Record<string, unknown> = {
      sessionId: input.sessionId,
      cwd: input.cwd,
      mcpServers: [...(input.mcpServers ?? [])],
      ...this.directoryParams(input.additionalDirectories),
    };
    let lastError: unknown = null;
    for (const method of ["session/resume", "session/load"] as const) {
      try {
        const result = await this.transport.request<AcpSessionSetupResult<TModel>>(
          method,
          base,
          this.profile.sessionTimeoutMs ?? DEFAULT_SESSION_TIMEOUT_MS,
        );
        return {
          result: result ?? {},
          sessionId: result?.sessionId ?? input.sessionId,
          method,
        };
      } catch (err) {
        lastError = err;
      }
    }
    throw lastError instanceof Error ? lastError : new Error("恢复 Antigravity 会话失败");
  }

  /**
   * 原生分叉：`session/fork`（agy 1.5.29 的 sessionCapabilities.fork 实测可用）。
   * 返回与 session/new 同构的 setup result，新会话保留源会话的 continuation key，
   * 比「新建会话 + 克隆历史 + 预算化 contextSeed」少一次上下文有损压缩。
   */
  async forkSession<TModel = unknown>(
    input: AcpResumeSessionInput,
  ): Promise<AcpOpenedSession<TModel>> {
    const params: Record<string, unknown> = {
      sessionId: input.sessionId,
      cwd: input.cwd,
      mcpServers: [...(input.mcpServers ?? [])],
      ...this.directoryParams(input.additionalDirectories),
    };
    const result = await this.transport.request<AcpSessionSetupResult<TModel>>(
      "session/fork",
      params,
      this.profile.sessionTimeoutMs ?? DEFAULT_SESSION_TIMEOUT_MS,
    );
    const sessionId = result?.sessionId;
    if (!sessionId) throw new Error("Antigravity 分叉未返回有效会话 ID");
    return { result: result ?? {}, sessionId, method: "session/fork" };
  }

  /** 列出 agent 侧已存储的会话（agy 1.5.29 返回 sessionId/cwd/title/updatedAt）。 */
  async listSessions(input: {
    readonly cwd?: string | null;
    readonly cursor?: string | null;
  } = {}): Promise<AcpListSessionsResult> {
    const params: Record<string, unknown> = {};
    if (input.cwd) params.cwd = input.cwd;
    if (input.cursor) params.cursor = input.cursor;
    return this.transport.request<AcpListSessionsResult>(
      "session/list",
      params,
      30_000,
    );
  }

  /** 恢复优先、失败即新建。 */
  async openSession<TModel = unknown>(
    input: AcpCreateSessionInput & { readonly resumeId?: string | null },
  ): Promise<AcpOpenedSession<TModel>> {
    if (input.resumeId) {
      try {
        return await this.resumeSession({
          sessionId: input.resumeId,
          cwd: input.cwd,
          mcpServers: input.mcpServers,
          additionalDirectories: input.additionalDirectories,
        });
      } catch (err) {
        this.warn(
          `session/resume 与 session/load 均失败，改为新建会话: ${err instanceof Error ? err.message : String(err)}`,
        );
      }
    }
    return this.createSession(input);
  }

  /**
   * 发一轮 prompt。
   * 文本非空才放 text 块；媒体按 image / audio / resource 原样透传；
   * `images` 是旧调用方（只传图片）的兼容入口。
   */
  prompt(input: {
    readonly sessionId: string;
    readonly text: string;
    readonly media?: readonly AcpPromptMediaBlock[];
    readonly images?: readonly { readonly type: "image"; readonly data: string; readonly mimeType: string }[];
    readonly timeoutMs?: number;
  }): Promise<AcpPromptResult> {
    const blocks = buildPromptBlocks(input);
    return this.transport.request<AcpPromptResult>(
      "session/prompt",
      { sessionId: input.sessionId, prompt: blocks },
      input.timeoutMs ?? this.profile.promptTimeoutMs ?? DEFAULT_PROMPT_TIMEOUT_MS,
    );
  }

  cancel(sessionId: string): void {
    if (!sessionId) return;
    this.transport.notify("session/cancel", { sessionId });
  }

  /** 让服务端把会话落盘；失败只留痕，绝不阻塞进程回收。 */
  async close(sessionId: string): Promise<boolean> {
    if (!sessionId || this.transport.isClosed) return false;
    try {
      await this.transport.request(
        "session/close",
        { sessionId },
        this.profile.closeTimeoutMs ?? DEFAULT_CLOSE_TIMEOUT_MS,
      );
      return true;
    } catch (err) {
      const detail = err instanceof Error ? err.message : String(err);
      // 老版本不认这个方法属于正常回落。
      if (!/method not found|-32601/i.test(detail)) {
        this.warn(`session/close 失败: ${detail}`);
      }
      return false;
    }
  }

  async setMode(sessionId: string, modeId: string): Promise<void> {
    await this.transport.request("session/set_mode", { sessionId, modeId }, 30_000);
  }

  /**
   * 设置配置项（model / thought_level …）。
   * 老版本没有 `session/set_config_option`，model 回落 `session/set_model`。
   */
  async setConfigOption(
    sessionId: string,
    configId: string,
    value: string,
  ): Promise<readonly AcpConfigOption[] | undefined> {
    try {
      const result = await this.transport.request<{ configOptions?: readonly AcpConfigOption[] }>(
        "session/set_config_option",
        { sessionId, configId, value },
        30_000,
      );
      return result?.configOptions;
    } catch (err) {
      if (configId !== "model") throw err;
      await this.transport.request("session/set_model", { sessionId, modelId: value }, 30_000);
      return undefined;
    }
  }

  private directoryParams(additionalDirectories: readonly string[] | undefined): Record<string, unknown> {
    if (!additionalDirectories || additionalDirectories.length === 0) return {};
    return { additionalDirectories: [...additionalDirectories] };
  }

  private warn(message: string): void {
    if (this.profile.onWarn) {
      this.profile.onWarn(message);
      return;
    }
    console.warn(`[AcpSessionRuntime] ${message}`);
  }
}

/** 便捷判断：`_meta.antigravity` 扩展是否存在（agy 用它声明 tier / systemPrompt / autoReview）。 */
export function hasAntigravityMeta(initResult: unknown): boolean {
  if (!isRecord(initResult)) return false;
  const caps = isRecord(initResult.agentCapabilities) ? initResult.agentCapabilities : null;
  const meta = caps && isRecord(caps._meta) ? caps._meta : null;
  return meta !== null && isRecord(meta.antigravity);
}

/** 把文本、多模态媒体与旧式图片列表拼成 `session/prompt` 的 content blocks。 */
export function buildPromptBlocks(input: {
  readonly text: string;
  readonly media?: readonly AcpPromptMediaBlock[];
  readonly images?: readonly { readonly type: "image"; readonly data: string; readonly mimeType: string }[];
}): Array<Record<string, unknown>> {
  const blocks: Array<Record<string, unknown>> = [];
  if (input.text.trim() !== "") blocks.push({ type: "text", text: input.text });
  for (const block of input.media ?? []) blocks.push({ ...block });
  for (const image of input.images ?? []) blocks.push({ ...image });
  return blocks;
}
