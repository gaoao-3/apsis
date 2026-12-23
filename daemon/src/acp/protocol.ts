/**
 * ACP（Agent Client Protocol）协议层的类型与窄化工具。
 *
 * 之前这些结构散落在 `AgySessionManager` 里，全是 `Record<string, unknown>` + 临时强转；
 * 这里集中成一份「协议契约」，transport / runtime / provider 适配层共用。
 * 参考 T3 Code 的分层：协议 schema 独立、provider 适配层只放差异。
 */

export interface AcpClientInfo {
  readonly name: string;
  readonly title?: string;
  readonly version: string;
}

export interface AcpClientCapabilities {
  readonly fs?: { readonly readTextFile: boolean; readonly writeTextFile: boolean };
  readonly terminal?: boolean;
  readonly elicitation?: { readonly form?: Record<string, unknown> };
}

/** `initialize` 响应里与多模态 prompt 相关的子集。 */
export interface AcpPromptCapabilities {
  readonly image: boolean;
  readonly audio: boolean;
  readonly embeddedContext: boolean;
}

export interface AcpInitializeResult {
  readonly protocolVersion?: number;
  readonly agentCapabilities?: {
    readonly promptCapabilities?: Partial<AcpPromptCapabilities>;
    readonly loadSession?: boolean;
    readonly sessionCapabilities?: Readonly<Record<string, unknown>>;
    readonly mcpCapabilities?: Readonly<Record<string, unknown>>;
    readonly auth?: Readonly<Record<string, unknown>>;
    readonly _meta?: Readonly<Record<string, unknown>>;
  };
  readonly agentInfo?: { readonly name?: string; readonly version?: string };
  readonly authMethods?: readonly { readonly id?: string; readonly name?: string }[];
}

export interface AcpConfigOptionChoice {
  readonly value: string;
  readonly name?: string;
  readonly description?: string;
}

export interface AcpConfigOptionGroup {
  readonly group?: string;
  readonly name?: string;
  readonly options: readonly AcpConfigOptionChoice[];
}

export type AcpConfigOptionEntry = AcpConfigOptionChoice | AcpConfigOptionGroup;

export interface AcpConfigOption {
  readonly id: string;
  readonly name?: string;
  readonly category?: string;
  readonly type?: string;
  readonly currentValue?: string;
  readonly options?: readonly AcpConfigOptionEntry[];
}

/** 展平 ACP `configOptions[].options`（兼容扁平数组与分组 `{ group, options }` 结构）。 */
export function flattenAcpConfigOptionChoices(
  option: AcpConfigOption | null | undefined,
): AcpConfigOptionChoice[] {
  const raw = option?.options;
  if (!Array.isArray(raw) || raw.length === 0) return [];
  const out: AcpConfigOptionChoice[] = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== "object") continue;
    if ("value" in entry && typeof entry.value === "string" && entry.value.trim()) {
      out.push(entry);
    } else if ("options" in entry && Array.isArray(entry.options)) {
      for (const nested of entry.options) {
        if (nested && typeof nested === "object" && typeof nested.value === "string" && nested.value.trim()) {
          out.push(nested);
        }
      }
    }
  }
  return out;
}

export interface AcpMode {
  readonly id: string;
  readonly name?: string;
  readonly description?: string;
}

export interface AcpToolContent {
  readonly type?: string;
  readonly text?: string;
  readonly [key: string]: unknown;
}

export interface AcpToolLocation {
  readonly path?: string;
  readonly line?: number;
}

export interface AcpToolCall {
  readonly toolCallId?: string;
  readonly title?: string;
  readonly name?: string;
  readonly kind?: string;
  readonly status?: string;
  readonly locations?: readonly AcpToolLocation[];
  readonly rawInput?: unknown;
  readonly rawOutput?: { readonly output?: string } | unknown;
  readonly content?: readonly AcpToolContent[];
  readonly _meta?: Readonly<Record<string, unknown>>;
}

/** provider 专有 `_meta`：agy 用它回传账号档位（tier）。 */
export interface AcpSessionSetupMeta {
  readonly antigravity?: {
    readonly tier?: { readonly name?: string; readonly id?: string };
    readonly [key: string]: unknown;
  };
  readonly [key: string]: unknown;
}

/** `session/new` / `session/resume` / `session/load` 的返回结构（agy 1.5.x 子集）。 */
export interface AcpSessionSetupResult<TModel = unknown> {
  readonly sessionId?: string;
  readonly models?: {
    readonly availableModels?: readonly TModel[];
    readonly currentModelId?: string;
  };
  readonly modes?: { readonly currentModeId?: string; readonly availableModes?: readonly AcpMode[] };
  readonly configOptions?: readonly AcpConfigOption[];
  readonly _meta?: AcpSessionSetupMeta;
}

/** `session/list` 返回的会话摘要（agy 1.5.29 实际字段）。 */
export interface AcpSessionInfo {
  readonly sessionId: string;
  readonly cwd?: string;
  readonly title?: string;
  readonly updatedAt?: string;
}

export interface AcpListSessionsResult {
  readonly sessions?: readonly AcpSessionInfo[];
  readonly nextCursor?: string;
}

/** `session/prompt` 的多模态内容块（图片/音频内联，文本文件走 `resource.text`，PDF/视频优先走 `resource_link`）。 */
export type AcpPromptMediaBlock =
  | { readonly type: "image"; readonly data: string; readonly mimeType: string }
  | { readonly type: "audio"; readonly data: string; readonly mimeType: string }
  | {
      readonly type: "resource_link";
      readonly uri: string;
      readonly name: string;
      readonly mimeType: string;
      readonly size?: number;
    }
  | {
      readonly type: "resource";
      readonly resource:
        | { readonly uri: string; readonly mimeType: string; readonly blob: string }
        | { readonly uri: string; readonly mimeType: string; readonly text: string };
    };

/** `session/prompt` 的返回体。 */
export interface AcpPromptResult {
  readonly stopReason?: string;
  readonly usage?: Readonly<Record<string, number>>;
}

export interface AcpPermissionOption {
  readonly optionId: string;
  readonly name: string;
  readonly kind: string;
  readonly _meta?: Readonly<Record<string, unknown>>;
}

/** `session/update` 里我们真正消费的字段集合。 */
export interface AcpSessionUpdate {
  readonly sessionUpdate?: string;
  readonly content?: unknown;
  readonly toolCall?: AcpToolCall;
  readonly entries?: readonly { readonly content?: string; readonly status?: string }[];
  readonly configOptions?: readonly AcpConfigOption[];
  readonly availableCommands?: readonly { readonly name?: unknown; readonly description?: unknown }[];
  readonly currentModeId?: string;
  readonly used?: number;
  readonly size?: number;
  readonly [key: string]: unknown;
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** 取 `session/update` 通知里的 update 体；结构不对时返回 null。 */
export function readSessionUpdate(params: unknown): AcpSessionUpdate | null {
  if (!isRecord(params)) return null;
  const update = params.update;
  return isRecord(update) ? (update as AcpSessionUpdate) : null;
}

export function sessionUpdateKind(update: AcpSessionUpdate | null): string | null {
  const kind = update?.sessionUpdate;
  return typeof kind === "string" && kind.length > 0 ? kind : null;
}

/** 读取 `session/update` 通知的归属 `sessionId`。 */
export function readSessionUpdateSessionId(params: unknown): string | null {
  if (!isRecord(params)) return null;
  const sessionId = params.sessionId;
  return typeof sessionId === "string" && sessionId.length > 0 ? sessionId : null;
}

/** 读取 `session/update` 通知上的 step-keyed `messageId`（供轮次级 `session/fork` 使用）。 */
export function readSessionUpdateMessageId(params: unknown): string | null {
  if (!isRecord(params)) return null;
  const update = isRecord(params.update) ? params.update : null;
  const updateMeta = update && isRecord(update._meta) ? update._meta : null;
  const topMeta = isRecord(params._meta) ? params._meta : null;
  for (const candidate of [
    update?.messageId,
    update?.message_id,
    updateMeta?.messageId,
    params.messageId,
    topMeta?.messageId,
  ]) {
    if (typeof candidate === "string" && candidate.trim().length > 0) {
      return candidate.trim();
    }
  }
  return null;
}

/** 判断 `session/update` 是否为 `session/load` 产生的历史重放通知。 */
export function isReplaySessionUpdate(params: unknown): boolean {
  if (!isRecord(params)) return false;
  if (isRecord(params._meta) && params._meta.isReplay === true) return true;
  if (isRecord(params.update) && isRecord(params.update._meta) && params.update._meta.isReplay === true) {
    return true;
  }
  return false;
}

/** `initialize` 协商出的能力集合（agy 同时回驼峰与蛇形两套键）。 */
export interface AcpNegotiatedCapabilities {
  /** agentCapabilities.sessionCapabilities 中出现的键，如 resume/close/load/list/fork/additionalDirectories。 */
  readonly session: ReadonlySet<string>;
  /** agentCapabilities.mcpCapabilities 中为真值的传输类型，如 http/stdio/sse。 */
  readonly mcp: ReadonlySet<string>;
  /** 对端是否显式返回了 mcpCapabilities 字段（用于区分「未声明」与「显式 `{ http: false }`」）。 */
  readonly mcpDeclared: boolean;
  /** 对端是否声明了 `agentCapabilities.auth.logout`。 */
  readonly authLogout: boolean;
  readonly agentName: string | null;
  readonly agentVersion: string | null;
  /** initialize 确实回包了（哪怕没有能力字段）—— 用来区分「未协商」与「协商但没声明」。 */
  readonly negotiated: boolean;
}

function readCapabilityKeys(value: unknown): Set<string> {
  const keys = new Set<string>();
  if (!isRecord(value)) return keys;
  for (const [key, entry] of Object.entries(value)) {
    if (!key) continue;
    if (entry === false || entry === null || entry === undefined) continue;
    keys.add(key);
  }
  return keys;
}

/** 解析 initialize 回包的能力声明；agy 会同时给 `sessionCapabilities` 与 `session_capabilities`。 */
export function parseInitializeCapabilities(initResult: unknown): AcpNegotiatedCapabilities {
  const empty: AcpNegotiatedCapabilities = {
    session: new Set<string>(),
    mcp: new Set<string>(),
    mcpDeclared: false,
    authLogout: false,
    agentName: null,
    agentVersion: null,
    negotiated: false,
  };
  if (!isRecord(initResult)) return empty;
  const caps = isRecord(initResult.agentCapabilities)
    ? initResult.agentCapabilities
    : isRecord(initResult.agent_capabilities)
      ? initResult.agent_capabilities
      : null;
  const info = isRecord(initResult.agentInfo)
    ? initResult.agentInfo
    : isRecord(initResult.agent_info)
      ? initResult.agent_info
      : null;
  const session = caps
    ? readCapabilityKeys(caps.sessionCapabilities ?? caps.session_capabilities)
    : new Set<string>();
  if (caps && (caps.loadSession === true || caps.load_session === true)) {
    session.add("load");
  }
  const rawMcpCaps = caps ? (caps.mcpCapabilities ?? caps.mcp_capabilities) : undefined;
  const mcpDeclared = isRecord(rawMcpCaps);
  const rawAuthCaps = caps ? caps.auth : undefined;
  const authLogout =
    isRecord(rawAuthCaps) &&
    rawAuthCaps.logout !== undefined &&
    rawAuthCaps.logout !== null &&
    rawAuthCaps.logout !== false;
  return {
    negotiated: true,
    session,
    mcp: mcpDeclared ? readCapabilityKeys(rawMcpCaps) : new Set<string>(),
    mcpDeclared,
    authLogout,
    agentName: info && typeof info.name === "string" ? info.name : null,
    agentVersion: info && typeof info.version === "string" ? info.version : null,
  };
}

/** 从 `initialize` 响应解析多模态 prompt 能力（兼容驼峰与蛇形键）。 */
export function parsePromptCapabilities(initResult: unknown): AcpPromptCapabilities {
  const defaults: AcpPromptCapabilities = { image: false, audio: false, embeddedContext: false };
  if (!isRecord(initResult)) return defaults;
  const agentCaps = isRecord(initResult.agentCapabilities)
    ? initResult.agentCapabilities
    : isRecord(initResult.agent_capabilities)
      ? initResult.agent_capabilities
      : null;
  if (!agentCaps) return defaults;
  const promptCaps = isRecord(agentCaps.promptCapabilities)
    ? agentCaps.promptCapabilities
    : isRecord(agentCaps.prompt_capabilities)
      ? agentCaps.prompt_capabilities
      : null;
  if (!promptCaps) return defaults;
  return {
    image: promptCaps.image === true,
    audio: promptCaps.audio === true,
    embeddedContext: promptCaps.embeddedContext === true || promptCaps.embedded_context === true,
  };
}

/** `session/request_permission` 的 options 归一化（过滤掉缺 optionId 的脏数据）。 */
export function parsePermissionOptions(raw: unknown): AcpPermissionOption[] {
  if (!Array.isArray(raw)) return [];
  const out: AcpPermissionOption[] = [];
  for (const item of raw) {
    if (!isRecord(item)) continue;
    const optionId = typeof item.optionId === "string" ? item.optionId : null;
    if (!optionId) continue;
    out.push({
      optionId,
      name: typeof item.name === "string" && item.name ? item.name : optionId,
      kind: typeof item.kind === "string" ? item.kind : "",
      ...(isRecord(item._meta) ? { _meta: item._meta } : {}),
    });
  }
  return out;
}
