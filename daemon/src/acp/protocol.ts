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

export interface AcpConfigOption {
  readonly id: string;
  readonly name?: string;
  readonly category?: string;
  readonly type?: string;
  readonly currentValue?: string;
  readonly options?: readonly AcpConfigOptionChoice[];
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

export interface AcpToolCall {
  readonly toolCallId?: string;
  readonly title?: string;
  readonly name?: string;
  readonly kind?: string;
  readonly status?: string;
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

/** `session/prompt` 的多模态内容块（agy 支持 image / audio / resource 三种）。 */
export type AcpPromptMediaBlock =
  | { readonly type: "image"; readonly data: string; readonly mimeType: string }
  | { readonly type: "audio"; readonly data: string; readonly mimeType: string }
  | {
      readonly type: "resource";
      readonly resource: {
        readonly uri: string;
        readonly mimeType: string;
        readonly blob: string;
      };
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
    });
  }
  return out;
}
