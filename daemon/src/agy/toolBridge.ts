import crypto from "node:crypto";
import http from "node:http";

/** MCP 请求体上限：足够放下一次页面产物的 HTML。 */
const MAX_BODY_BYTES = 4 * 1024 * 1024;
const DEFAULT_PROTOCOL_VERSION = "2024-11-05";

export interface AgyToolBridgeHandlers {
  /** 当前线程的工程/模型上下文，给 agent 自查用。 */
  readonly threadInfo: (threadId: string) => Promise<unknown>;
  /** 宿主与账号概览（主机名、账号列表、额度摘要）。 */
  readonly hostInfo: () => Promise<unknown>;
  /** 把一段 HTML 存成页面产物，返回 id 与 apsis:// 链接。 */
  readonly createArtifact: (
    threadId: string,
    input: { readonly title: string; readonly html: string; readonly note?: string | null },
  ) => Promise<unknown>;
  /** 列出本线程最近的页面产物。 */
  readonly listArtifacts: (threadId: string) => Promise<unknown>;
  /** 主动给用户发一条消息（写进会话 + 推送通知）。 */
  readonly sendToUser: (
    threadId: string,
    input: { readonly text: string; readonly title?: string | null },
  ) => Promise<unknown>;
  /** 迭代已有的页面产物（同一 id 递增版本，而不是再造一个）。 */
  readonly updateArtifact: (
    threadId: string,
    input: {
      readonly id: string;
      readonly html?: string;
      readonly title?: string;
      readonly note?: string | null;
      readonly baseVersion?: number;
    },
  ) => Promise<unknown>;
}

interface ToolDefinition {
  readonly name: string;
  readonly title: string;
  readonly description: string;
  readonly inputSchema: Record<string, unknown>;
  readonly run: (threadId: string, args: Record<string, unknown>) => Promise<unknown>;
}

interface JsonRpcRequest {
  readonly jsonrpc?: string;
  readonly id?: number | string | null;
  readonly method?: string;
  readonly params?: Record<string, unknown>;
}

/**
 * 反向工具通道：daemon 在 127.0.0.1 上起一个最小 MCP server，
 * 通过 ACP `session/new` 的 `mcpServers` 注入给 agy，让 agent 能反过来调用 App 侧能力
 * （对应 T3 Code 的 `t3-code` MCP server）。
 *
 * 只实现 Streamable HTTP 的 stateless 子集：initialize / tools/list / tools/call /
 * ping 与 notifications（回 202）。鉴权用每线程一枚 bearer token，绑定 127.0.0.1。
 */
export class AgyToolBridge {
  private server: http.Server | null = null;
  private port: number | null = null;
  private readonly tokenByThread = new Map<string, string>();
  private readonly threadByToken = new Map<string, string>();
  private readonly tools: readonly ToolDefinition[];

  private readonly handlers: AgyToolBridgeHandlers;
  private readonly serverInfo: { readonly name: string; readonly version: string };

  constructor(
    handlers: AgyToolBridgeHandlers,
    serverInfo: { readonly name: string; readonly version: string } = { name: "apsis", version: "0.10.0" },
  ) {
    this.handlers = handlers;
    this.serverInfo = serverInfo;
    this.tools = buildTools(handlers);
  }

  /** 启动监听（只绑 127.0.0.1，端口随机）；重复调用幂等。 */
  async start(): Promise<number> {
    if (this.port !== null) return this.port;
    const server = http.createServer((req, res) => {
      void this.handleHttp(req, res);
    });
    server.on("clientError", (_err, socket) => socket.destroy());
    await new Promise<void>((resolve, reject) => {
      server.once("error", reject);
      server.listen(0, "127.0.0.1", () => resolve());
    });
    const address = server.address();
    if (address === null || typeof address === "string") {
      server.close();
      throw new Error("无法为 agy 工具桥分配端口");
    }
    this.server = server;
    this.port = address.port;
    return this.port;
  }

  stop(): void {
    this.server?.close();
    this.server = null;
    this.port = null;
    this.tokenByThread.clear();
    this.threadByToken.clear();
  }

  /** 撤销某个线程的 token（线程被删除时调用，避免 token 表无限增长）。 */
  revokeThread(threadId: string): boolean {
    const token = this.tokenByThread.get(threadId);
    if (!token) return false;
    this.tokenByThread.delete(threadId);
    this.threadByToken.delete(token);
    return true;
  }

  /**
   * 生成 `session/new` 用的 mcpServers 条目；返回 null 表示桥未启动（调用方退回空数组）。
   * 同一线程复用同一 token，会话 resume 后仍然有效。
   */
  serverSpecFor(threadId: string): Record<string, unknown> | null {
    if (this.port === null) return null;
    let token = this.tokenByThread.get(threadId);
    if (!token) {
      token = crypto.randomBytes(24).toString("hex");
      this.tokenByThread.set(threadId, token);
      this.threadByToken.set(token, threadId);
    }
    return {
      type: "http",
      name: "apsis",
      url: `http://127.0.0.1:${this.port}/mcp`,
      headers: [{ name: "Authorization", value: `Bearer ${token}` }],
    };
  }

  private async handleHttp(req: http.IncomingMessage, res: http.ServerResponse): Promise<void> {
    const send = (status: number, payload: unknown): void => {
      const body = payload === undefined ? "" : JSON.stringify(payload);
      res.writeHead(status, {
        "content-type": "application/json",
        "content-length": Buffer.byteLength(body),
      });
      res.end(body);
    };

    if (req.method !== "POST" || !(req.url ?? "").split("?")[0]?.endsWith("/mcp")) {
      send(404, { error: "not found" });
      return;
    }
    const token = bearerToken(req.headers.authorization);
    const threadId = token ? this.threadByToken.get(token) : undefined;
    if (!threadId) {
      send(401, { error: "unauthorized" });
      return;
    }

    let raw = "";
    try {
      raw = await readBody(req);
    } catch {
      send(413, { error: "payload too large" });
      return;
    }
    let message: JsonRpcRequest | JsonRpcRequest[];
    try {
      message = JSON.parse(raw) as JsonRpcRequest | JsonRpcRequest[];
    } catch {
      send(400, jsonRpcError(null, -32700, "Parse error"));
      return;
    }
    if (Array.isArray(message)) {
      const results = await Promise.all(message.map((item) => this.dispatch(threadId, item)));
      send(200, results.filter((item) => item !== undefined));
      return;
    }
    const result = await this.dispatch(threadId, message);
    // 通知（无 id）按 MCP 约定回 202，无响应体。
    if (result === undefined) {
      res.writeHead(202);
      res.end();
      return;
    }
    send(200, result);
  }

  private async dispatch(
    threadId: string,
    request: JsonRpcRequest,
  ): Promise<Record<string, unknown> | undefined> {
    const isNotification = request.id === undefined || request.id === null;
    const method = request.method ?? "";
    try {
      switch (method) {
        case "initialize": {
          const requested = request.params?.protocolVersion;
          // 每个会话只打印一行，方便排查「工具没出现」到底是没连上还是模型没选。
          const client = request.params?.clientInfo as { name?: unknown; version?: unknown } | undefined;
          console.log(
            `[AgyToolBridge] agy 已连接工具桥 thread=${threadId} client=${String(client?.name ?? "?")}/${String(client?.version ?? "?")} protocol=${typeof requested === "string" ? requested : DEFAULT_PROTOCOL_VERSION}`,
          );
          return {
            jsonrpc: "2.0",
            id: request.id ?? null,
            result: {
              protocolVersion: typeof requested === "string" ? requested : DEFAULT_PROTOCOL_VERSION,
              capabilities: { tools: { listChanged: false } },
              serverInfo: this.serverInfo,
            },
          };
        }
        case "ping":
          if (isNotification) return undefined;
          return { jsonrpc: "2.0", id: request.id ?? null, result: {} };
        case "tools/list":
          return {
            jsonrpc: "2.0",
            id: request.id ?? null,
            result: {
              tools: this.tools.map((tool) => ({
                name: tool.name,
                title: tool.title,
                description: tool.description,
                inputSchema: tool.inputSchema,
              })),
            },
          };
        case "tools/call": {
          const name = String(request.params?.name ?? "");
          const normalizedName = name.startsWith("keycode_") ? `apsis_${name.slice("keycode_".length)}` : name;
          const tool = this.tools.find((candidate) => candidate.name === normalizedName);
          if (!tool) {
            return jsonRpcError(request.id ?? null, -32602, `Unknown tool: ${name}`);
          }
          const args = (request.params?.arguments as Record<string, unknown> | undefined) ?? {};
          const value = await tool.run(threadId, args);
          return {
            jsonrpc: "2.0",
            id: request.id ?? null,
            result: {
              content: [{ type: "text", text: JSON.stringify(value, null, 2) }],
              isError: false,
            },
          };
        }
        default:
          if (isNotification) return undefined;
          return jsonRpcError(request.id ?? null, -32601, `Method not found: ${method}`);
      }
    } catch (err) {
      if (isNotification) return undefined;
      const detail = err instanceof Error ? err.message : String(err);
      return {
        jsonrpc: "2.0",
        id: request.id ?? null,
        result: {
          content: [{ type: "text", text: `工具执行失败：${detail}` }],
          isError: true,
        },
      };
    }
  }
}

function buildTools(handlers: AgyToolBridgeHandlers): readonly ToolDefinition[] {
  return [
    {
      name: "apsis_thread_info",
      title: "Apsis 会话信息",
      description:
        "读取当前 Apsis 会话的工程路径、分支、引擎、模型与权限策略。需要确认自己在哪个工作区/哪个引擎时调用。",
      inputSchema: { type: "object", properties: {}, additionalProperties: false },
      run: (threadId) => handlers.threadInfo(threadId),
    },
    {
      name: "apsis_host_info",
      title: "Apsis 主机与账号概览",
      description:
        "读取 Apsis 宿主机信息：环境、Antigravity 账号列表（邮箱/是否默认/是否停用）与最近额度摘要。避免自己去翻 ~/.gemini 目录。",
      inputSchema: { type: "object", properties: {}, additionalProperties: false },
      run: () => handlers.hostInfo(),
    },
    {
      name: "apsis_create_artifact",
      title: "创建页面产物",
      description:
        "把一段自包含 HTML 存成 Apsis 页面产物，返回 id 与 apsis://artifact/<id> 深链，手机端可直接打开互动。适合报告、对比页、可视化。",
      inputSchema: {
        type: "object",
        properties: {
          title: { type: "string", description: "产物标题" },
          html: { type: "string", description: "完整的单文件 HTML（移动端友好，勿依赖外网 CDN）" },
          note: { type: "string", description: "版本说明（可选）" },
        },
        required: ["title", "html"],
        additionalProperties: false,
      },
      run: (threadId, args) =>
        handlers.createArtifact(threadId, {
          title: String(args.title ?? ""),
          html: String(args.html ?? ""),
          note: args.note === undefined || args.note === null ? null : String(args.note),
        }),
    },
    {
      name: "apsis_list_artifacts",
      title: "列出页面产物",
      description: "列出当前会话最近创建的页面产物（id / 标题 / 类型 / 更新时间）。",
      inputSchema: { type: "object", properties: {}, additionalProperties: false },
      run: (threadId) => handlers.listArtifacts(threadId),
    },
    {
      name: "apsis_send_to_user",
      title: "给用户发消息",
      description:
        "主动给用户发一条消息：写进当前会话并推送通知到手机。适合长任务中途汇报进度、需要用户回来确认、或任务完成时提醒。不要在正常回复里重复调用。",
      inputSchema: {
        type: "object",
        properties: {
          text: { type: "string", description: "要发给用户的内容（纯文本，建议 1~3 句）" },
          title: { type: "string", description: "通知标题（可选，默认用会话标题）" },
        },
        required: ["text"],
        additionalProperties: false,
      },
      run: (threadId, args) =>
        handlers.sendToUser(threadId, {
          text: String(args.text ?? ""),
          title: args.title === undefined || args.title === null ? null : String(args.title),
        }),
    },
    {
      name: "apsis_update_artifact",
      title: "更新页面产物",
      description:
        "就地迭代一个已存在的页面产物：同一个 id 递增版本（保留历史版本），而不是再造一个新产物。改 HTML 时建议带上 baseVersion，版本对不上会报冲突，避免覆盖别人的修改。",
      inputSchema: {
        type: "object",
        properties: {
          id: { type: "string", description: "产物 id（art_ 开头）" },
          html: { type: "string", description: "新的完整单文件 HTML（可选）" },
          title: { type: "string", description: "新标题（可选）" },
          note: { type: "string", description: "版本说明（可选）" },
          baseVersion: { type: "number", description: "基于哪个版本修改（可选，冲突检测）" },
        },
        required: ["id"],
        additionalProperties: false,
      },
      run: (threadId, args) =>
        handlers.updateArtifact(threadId, {
          id: String(args.id ?? ""),
          html: args.html === undefined ? undefined : String(args.html),
          title: args.title === undefined ? undefined : String(args.title),
          note: args.note === undefined || args.note === null ? null : String(args.note),
          baseVersion: typeof args.baseVersion === "number" ? args.baseVersion : undefined,
        }),
    },
  ];
}

function bearerToken(header: string | undefined): string | null {
  if (!header) return null;
  const match = /^Bearer\s+(\S+)$/i.exec(header.trim());
  return match?.[1] ?? null;
}

function readBody(req: http.IncomingMessage): Promise<string> {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks: Buffer[] = [];
    req.on("data", (chunk: Buffer) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        reject(new Error("payload too large"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

function jsonRpcError(id: number | string | null, code: number, message: string): Record<string, unknown> {
  return { jsonrpc: "2.0", id, error: { code, message } };
}
