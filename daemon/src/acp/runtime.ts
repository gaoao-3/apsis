import {
  type AcpClientCapabilities,
  type AcpClientInfo,
  type AcpConfigOption,
  type AcpInitializeResult,
  type AcpListSessionsResult,
  type AcpNegotiatedCapabilities,
  type AcpPromptCapabilities,
  type AcpPromptMediaBlock,
  type AcpPromptResult,
  type AcpSessionInfo,
  type AcpSessionSetupResult,
  isRecord,
  parseInitializeCapabilities,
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
  /** provider 专有 `_meta`，例如 agy 的 `{antigravity:{systemPrompt:{append}, eagerMcpServers}}`。 */
  readonly sessionMeta?: (input: {
    readonly contextSeed: string | null;
    readonly initResult?: AcpInitializeResult | null;
    readonly mcpServers?: readonly Readonly<Record<string, unknown>>[];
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
  /** 可选：仅用于 provider 构造 `_meta`（resume/fork 时一般为 null，仍会附带固定客户端规则）。 */
  readonly contextSeed?: string | null;
}

export interface AcpForkSessionInput extends AcpResumeSessionInput {
  /** 可选：按 `agent_message_chunk` / `agent_thought_chunk` 下发的 step-keyed `messageId` 精确分叉到该轮次后。 */
  readonly forkMessageId?: string | null;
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
/** session/list 防御性翻页上限，避免服务端给回坏 cursor 时死循环。 */
export const MAX_SESSION_LIST_PAGES = 20;
export const MAX_SESSION_LIST_ITEMS = 5_000;

/** 对端 `initialize` 明确没宣告该能力时抛出，调用方据此静默回落到应用侧实现。 */
export class AcpCapabilityError extends Error {
  readonly capability: string;
  constructor(capability: string) {
    super(`对端未宣告 ACP 能力 ${capability}`);
    this.name = "AcpCapabilityError";
    this.capability = capability;
  }
}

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
  private initResult: AcpInitializeResult | null = null;
  private promptCapabilities: AcpPromptCapabilities = {
    image: false,
    audio: false,
    embeddedContext: false,
  };
  private negotiatedCapabilities: AcpNegotiatedCapabilities | null = null;

  constructor(transport: AcpTransport, profile: AcpRuntimeProfile) {
    this.transport = transport;
    this.profile = profile;
  }

  /** initialize 协商出的多模态 prompt 能力。 */
  get capabilities(): AcpPromptCapabilities {
    return this.promptCapabilities;
  }

  /** initialize 协商出的能力声明；未 initialize 时为 null。 */
  get negotiation(): AcpNegotiatedCapabilities | null {
    return this.negotiatedCapabilities;
  }

  /** initialize 原始响应（用于判定对端声明的 `authMethods` 等元数据）。 */
  get initializeResult(): AcpInitializeResult | null {
    return this.initResult;
  }

  /**
   * 对端是否声明了某项 session 能力。
   * undefined = 还没协商（保守放行，兼容老版本）；
   * false = 协商过但没声明（不该发对应方法）。
   */
  capability(name: string): boolean | undefined {
    const negotiated = this.negotiatedCapabilities;
    if (!negotiated) return undefined;
    return negotiated.session.has(name);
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
        const normalized = result ?? {};
        this.initResult = normalized;
        this.promptCapabilities = parsePromptCapabilities(normalized);
        this.negotiatedCapabilities = parseInitializeCapabilities(normalized);
        return normalized;
      })
      .catch((err: unknown) => {
        // 失败不缓存，允许重试（例如进程刚起、pty 还没就绪）。
        this.initializePromise = null;
        throw err;
      });
    return this.initializePromise;
  }

  /**
   * 发起 ACP 标准 `authenticate` 握手（用于托管版 `agy_acp_server.par` 选择凭据源或触发 OAuth 流程）。
   */
  async authenticate(methodId: string, timeoutMs = 300_000): Promise<unknown> {
    if (!methodId.trim()) throw new Error("ACP authenticate 缺少有效的 methodId");
    return this.transport.request("authenticate", { methodId }, timeoutMs);
  }

  /** 新建会话；`_meta` 由 profile 注入。 */
  async createSession<TModel = unknown>(input: AcpCreateSessionInput): Promise<AcpOpenedSession<TModel>> {
    const mcpServers = this.filterMcpServers(input.mcpServers);
    const params: Record<string, unknown> = {
      cwd: input.cwd,
      mcpServers,
      ...this.directoryParams(input.additionalDirectories),
      ...this.sessionMetaParams(input.contextSeed, mcpServers),
    };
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
   * `agy` 不会跨进程持久化 `systemPrompt.append`，每次激活都必须重新携带 `_meta`。
   * 两者都失败时抛出最后一次错误，由调用方决定是新建会话还是报错。
   */
  async resumeSession<TModel = unknown>(input: AcpResumeSessionInput): Promise<AcpOpenedSession<TModel>> {
    const mcpServers = this.filterMcpServers(input.mcpServers);
    const base: Record<string, unknown> = {
      sessionId: input.sessionId,
      cwd: input.cwd,
      mcpServers,
      ...this.directoryParams(input.additionalDirectories),
      ...this.sessionMetaParams(input.contextSeed, mcpServers),
    };
    let lastError: unknown = null;
    const candidates: ReadonlyArray<{ readonly method: "session/resume" | "session/load"; readonly cap: string }> = [
      { method: "session/resume", cap: "resume" },
      { method: "session/load", cap: "load" },
    ];
    for (const candidate of candidates) {
      if (this.capability(candidate.cap) === false) continue;
      const method = candidate.method;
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
    if (lastError instanceof Error) throw lastError;
    throw new Error("恢复 Antigravity 会话失败（对端未宣告 resume/load 能力）");
  }

  /**
   * 原生分叉：`session/fork`（agy 1.5.29 的 sessionCapabilities.fork 实测可用）。
   * 返回与 session/new 同构的 setup result，新会话保留源会话的 continuation key，
   * 比「新建会话 + 克隆历史 + 预算化 contextSeed」少一次上下文有损压缩。
   */
  async forkSession<TModel = unknown>(
    input: AcpForkSessionInput,
  ): Promise<AcpOpenedSession<TModel>> {
    if (this.capability("fork") === false) throw new AcpCapabilityError("fork");
    const mcpServers = this.filterMcpServers(input.mcpServers);
    const metaParams = this.sessionMetaParams(input.contextSeed, mcpServers);
    const baseMeta = isRecord(metaParams._meta) ? { ...metaParams._meta } : {};
    const forkMessageId = input.forkMessageId?.trim();
    if (forkMessageId) {
      const existingJetbrains = isRecord(baseMeta.jetbrains) ? baseMeta.jetbrains : {};
      const existingAir = isRecord(existingJetbrains.air) ? existingJetbrains.air : {};
      baseMeta.jetbrains = {
        ...existingJetbrains,
        air: {
          ...existingAir,
          fork: { messageId: forkMessageId },
        },
      };
    }
    const params: Record<string, unknown> = {
      sessionId: input.sessionId,
      cwd: input.cwd,
      mcpServers,
      ...this.directoryParams(input.additionalDirectories),
      ...(Object.keys(baseMeta).length > 0 ? { _meta: baseMeta } : {}),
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
    if (this.capability("list") === false) throw new AcpCapabilityError("list");
    const sessions: AcpSessionInfo[] = [];
    let cursor = input.cursor?.trim() || null;
    let nextCursor: string | undefined;
    for (let page = 0; page < MAX_SESSION_LIST_PAGES; page += 1) {
      const params: Record<string, unknown> = {};
      if (input.cwd) params.cwd = input.cwd;
      if (cursor) params.cursor = cursor;
      const result = await this.transport.request<AcpListSessionsResult>("session/list", params, 30_000);
      sessions.push(...(result?.sessions ?? []));
      nextCursor = typeof result?.nextCursor === "string" && result.nextCursor ? result.nextCursor : undefined;
      if (!nextCursor || nextCursor === cursor || sessions.length >= MAX_SESSION_LIST_ITEMS) break;
      cursor = nextCursor;
    }
    if (sessions.length >= MAX_SESSION_LIST_ITEMS) {
      this.warn(`session/list 达到 ${MAX_SESSION_LIST_ITEMS} 条上限，停止翻页`);
    }
    return { sessions: sessions.slice(0, MAX_SESSION_LIST_ITEMS), nextCursor };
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
    if (this.capability("close") === false) return false;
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

  /** 发起 ACP 标准 `logout`（仅当对端 initialize 宣告 `agentCapabilities.auth.logout`）。 */
  async logout(timeoutMs = 5_000): Promise<boolean> {
    if (this.transport.isClosed) return false;
    if (!this.negotiatedCapabilities?.authLogout) return false;
    try {
      await this.transport.request("logout", {}, timeoutMs);
      return true;
    } catch (err) {
      const detail = err instanceof Error ? err.message : String(err);
      if (!/method not found|-32601/i.test(detail)) {
        this.warn(`ACP logout 失败: ${detail}`);
      }
      return false;
    }
  }

  /**
   * 设置配置项（model / thought_level / mode …）。
   * 仅当老版本明确不认识 `session/set_config_option`（-32601）且为 `model` 时回落 `session/set_model`，
   * 避免 `-32602`（模型不可用等业务错误）被二次报错覆盖。
   */
  async setConfigOption(
    sessionId: string,
    configId: string,
    value: string,
    timeoutMs = 30_000,
  ): Promise<readonly AcpConfigOption[] | undefined> {
    try {
      const result = await this.transport.request<{ configOptions?: readonly AcpConfigOption[] }>(
        "session/set_config_option",
        { sessionId, configId, value },
        timeoutMs,
      );
      return result?.configOptions;
    } catch (err) {
      const code = (err as { code?: unknown } | null)?.code;
      const detail = err instanceof Error ? err.message : String(err);
      const isMethodNotFound = code === -32601 || /method not found|-32601/i.test(detail);
      if (configId !== "model" || !isMethodNotFound) throw err;
      await this.transport.request("session/set_model", { sessionId, modelId: value }, timeoutMs);
      return undefined;
    }
  }

  private sessionMetaParams(
    contextSeed?: string | null,
    mcpServers?: readonly Readonly<Record<string, unknown>>[],
  ): Record<string, unknown> {
    const meta = this.profile.sessionMeta?.({
      contextSeed: contextSeed ?? null,
      initResult: this.initResult,
      mcpServers,
    });
    return meta && Object.keys(meta).length > 0 ? { _meta: meta } : {};
  }

  private directoryParams(additionalDirectories: readonly string[] | undefined): Record<string, unknown> {
    if (!additionalDirectories || additionalDirectories.length === 0) return {};
    if (this.capability("additionalDirectories") === false) return {};
    return { additionalDirectories: [...additionalDirectories] };
  }

  /**
   * agy 在 initialize 里用 `mcpCapabilities.http` 声明是否接受 HTTP MCP server。
   * 协商过但没声明时去掉 http 项，避免老版本 agy 连不上还白等握手。
   */
  private filterMcpServers(
    servers: readonly Readonly<Record<string, unknown>>[] | undefined,
  ): Array<Record<string, unknown>> {
    const list = (servers ?? []).map((server) => ({ ...server }));
    const negotiated = this.negotiatedCapabilities;
    if (!negotiated || !negotiated.mcpDeclared || negotiated.mcp.has("http")) return list;
    const kept = list.filter((server) => server.type !== "http");
    if (kept.length !== list.length) {
      this.warn("对端未宣告 mcpCapabilities.http，已跳过 HTTP 类型的 mcpServers");
    }
    return kept;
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
