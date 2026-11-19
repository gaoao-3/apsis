import type { DaemonConfig } from "./config.ts";
import type { KeyCodeDatabase } from "./db.ts";
import type { AgySessionManager } from "./agy/AgySessionManager.ts";
import type { DaemonEventBus } from "./pi/runtime.ts";
import type { PiSessionManager } from "./pi/PiSessionManager.ts";
import type {
  LiveStreamState,
  ThinkingLevel,
  ThreadEngine,
  ThreadMessage,
  ThreadSummary,
  TodoItem,
} from "./types.ts";

interface MessageInput {
  readonly threadId: string;
  readonly text: string;
  readonly mode: "auto" | "steer" | "follow_up";
  readonly attachmentIds?: readonly string[];
}

/**
 * 按会话分派到对应引擎：`pi`（原有 RPC 引擎）或 `agy`（Antigravity CLI，ACP 协议）。
 * 路由层只认这一层，因此新增引擎不需要改 HTTP 接口。
 */
export class EngineRouter {
  private readonly db: KeyCodeDatabase;
  private readonly pi: PiSessionManager;
  private readonly agy: AgySessionManager;

  constructor(
    config: DaemonConfig,
    db: KeyCodeDatabase,
    bus: DaemonEventBus,
    pi: PiSessionManager,
    agy: AgySessionManager,
  ) {
    void config;
    this.db = db;
    void bus;
    this.pi = pi;
    this.agy = agy;
  }

  /**
   * 切换会话引擎（pi ⇄ agy）。
   *
   * 两套引擎的上下文互不相通，所以切换时：
   * - 杀掉旧引擎的子进程，清掉它自己的会话句柄（pi session 文件、agy sessionId）
   * - 把最近的对话压成一段摘要写进 `context_seed`，新引擎建立会话时注入系统提示
   */
  async switchEngine(
    threadId: string,
    input: {
      readonly engine: ThreadEngine;
      readonly agyAccount?: string | null;
      readonly carryHistory?: boolean;
    },
  ): Promise<ThreadSummary> {
    const summary = this.db.getThreadSummary(threadId);
    if (!summary) throw new Error("会话不存在");
    if (summary.status === "running") {
      throw new Error("会话正在运行，请先中断再切换引擎");
    }
    if (input.engine === "agy" && this.agy.listAccounts().length === 0) {
      throw new Error("宿主机没有可用的 Antigravity 账号");
    }

    const sameEngine = summary.engine === input.engine;
    const sameAccount = (summary.agyAccount ?? null) === (input.agyAccount ?? summary.agyAccount ?? null);
    if (sameEngine && sameAccount) return summary;

    // 旧引擎的进程必须停掉，否则两边会同时持有同一个工作目录的会话。
    this.disposeSession(threadId);

    const seed =
      input.carryHistory === false || sameEngine
        ? null
        : buildContextSeed(this.db.listMessagesTail(threadId, 40));

    // pi 与 agy 的模型命名空间完全不同（agy 的 provider 是 "agy"），
    // 所以切换时要把 pi 的选择存起来、把目标引擎的选择恢复出来，
    // 否则 pi 会拿着 agy 的模型名启动不起来。
    const leavingPi = summary.engine === "pi" && input.engine === "agy";
    const piSaved = this.db.getPiModelSelection(threadId);

    this.db.updateThread(threadId, {
      engine: input.engine,
      agyAccount:
        input.engine === "agy"
          ? (input.agyAccount ?? this.agy.listAccounts()[0]?.id ?? null)
          : null,
      // 两套引擎的会话句柄互不通用，切了就重新开始（历史仍留在 messages 表里）
      agySessionId: null,
      agyMode: null,
      piSessionFile: null,
      contextSeed: seed,
      status: "idle",
      lastError: null,
      ...(leavingPi
        ? { piProvider: summary.provider, piModelId: summary.modelId }
        : {}),
      // 回到 pi 时恢复它自己的模型；切到 agy 时让 agy 自己挑默认模型
      ...(input.engine === "pi"
        ? { provider: piSaved.provider, modelId: piSaved.modelId }
        : { provider: null, modelId: null }),
    });

    const updated = this.db.getThreadSummary(threadId);
    if (!updated) throw new Error("会话不存在");
    return updated;
  }

  engineFor(threadId: string): ThreadEngine {
    return this.db.getThreadSummary(threadId)?.engine ?? "pi";
  }

  async listAgyModels(force = false): Promise<readonly { modelId: string; name: string }[]> {
    return this.agy.listModels(force);
  }

  listAgyAccounts(): ReturnType<AgySessionManager["listAccounts"]> {
    return this.agy.listAccounts();
  }

  getLiveStream(threadId: string): LiveStreamState | null {
    return this.engineFor(threadId) === "agy"
      ? this.agy.getLiveStream(threadId)
      : this.pi.getLiveStream(threadId);
  }

  getAvailableThinkingLevels(threadId: string): readonly ThinkingLevel[] {
    return this.engineFor(threadId) === "agy"
      ? this.agy.getAvailableThinkingLevels()
      : this.pi.getAvailableThinkingLevels(threadId);
  }

  getCachedCatalog(): ReturnType<PiSessionManager["getCachedCatalog"]> {
    return this.pi.getCachedCatalog();
  }

  async warmCatalog(cwd: string, opts: { readonly force?: boolean } = {}): Promise<void> {
    await this.pi.warmCatalog(cwd, opts);
  }

  disposeSession(threadId: string): void {
    if (this.engineFor(threadId) === "agy") {
      this.agy.disposeSession(threadId);
      return;
    }
    this.pi.disposeSession(threadId);
  }

  async sendMessage(input: MessageInput): Promise<{
    readonly disposition: string;
    readonly message: ThreadMessage;
  }> {
    return this.engineFor(input.threadId) === "agy"
      ? this.agy.sendMessage(input)
      : this.pi.sendMessage(input);
  }

  async abortThread(threadId: string): Promise<void> {
    if (this.engineFor(threadId) === "agy") {
      await this.agy.abortThread(threadId);
      return;
    }
    await this.pi.abortThread(threadId);
  }

  async compactThread(threadId: string): Promise<void> {
    if (this.engineFor(threadId) === "agy") {
      throw new Error("Antigravity 会话不支持压缩上下文，可用「清空上下文」重开");
    }
    await this.pi.compactThread(threadId);
  }

  async clearThreadContext(threadId: string): Promise<void> {
    if (this.engineFor(threadId) === "agy") {
      await this.agy.clearThreadContext(threadId);
      return;
    }
    await this.pi.clearThreadContext(threadId);
  }

  async updateModelAndThinking(input: {
    readonly threadId: string;
    readonly provider?: string;
    readonly modelId?: string;
    readonly thinkingLevel?: ThinkingLevel;
  }): Promise<{ readonly availableThinkingLevels: readonly ThinkingLevel[] }> {
    if (this.engineFor(input.threadId) !== "agy") {
      return this.pi.updateModelAndThinking(input);
    }
    if (input.modelId) {
      await this.agy.updateModel(input.threadId, input.modelId);
    }
    if (input.thinkingLevel) {
      await this.agy.updateThinking(input.threadId, input.thinkingLevel);
    }
    return { availableThinkingLevels: this.agy.getAvailableThinkingLevels() };
  }

  async updateAgyPermission(threadId: string, permission: "follow" | "auto" | "ask"): Promise<void> {
    await this.agy.updatePermission(threadId, permission);
  }

  async updateAgyMode(threadId: string, modeId: string): Promise<void> {
    await this.agy.updateMode(threadId, modeId);
  }

  agyModes(): readonly { readonly id: string; readonly name?: string; readonly description?: string }[] {
    return this.agy.getModes();
  }

  async respondUiRequest(input: {
    readonly threadId: string;
    readonly requestId: string;
    readonly value?: string;
    readonly confirmed?: boolean;
    readonly cancelled?: boolean;
  }): Promise<void> {
    if (this.engineFor(input.threadId) !== "agy") {
      await this.pi.respondUiRequest(input);
      return;
    }
    // ACP 的权限请求只有「选项」，所以 phone 传回来的 value 就是 optionId；
    // 取消则挑一个 reject 选项（agy 的 deny）。
    const optionId = input.cancelled ? "deny" : (input.value ?? (input.confirmed ? "allow" : "deny"));
    this.agy.respondPermission(input.threadId, input.requestId, optionId);
  }

  async runBashCommand(
    threadId: string,
    command: string,
  ): Promise<{ readonly output: string; readonly exitCode: number }> {
    if (this.engineFor(threadId) !== "agy") {
      return this.pi.runBashCommand(threadId, command);
    }
    const { execFile } = await import("node:child_process");
    const summary = this.db.getThreadSummary(threadId);
    const cwd = summary?.worktreePath ?? summary?.cwd ?? process.cwd();
    return new Promise((resolve) => {
      execFile("bash", ["-lc", command], { cwd, timeout: 120_000, maxBuffer: 4 * 1024 * 1024 }, (err, stdout, stderr) => {
        const code = typeof (err as { code?: number } | null)?.code === "number" ? (err as { code: number }).code : err ? 1 : 0;
        resolve({ output: `${stdout}${stderr}`.trim(), exitCode: code });
      });
    });
  }

  setTodos(threadId: string, todos: readonly TodoItem[]): void {
    this.db.setTodos(threadId, todos);
  }

  shutdown(): void {
    this.agy.shutdown();
    this.pi.shutdown();
  }
}

const SEED_MAX_CHARS = 6_000;
const SEED_MESSAGE_CHARS = 400;
const SEED_HEADER =
  "下面是这段会话在你接手之前的记录（来自另一个引擎）。请把它当作既有上下文，不要逐条复述；继续任务时直接接着做。";

/** 把最近若干条消息压成交接摘要；超长时保留尾部（最近的更相关）。 */
export function buildContextSeed(messages: readonly ThreadMessage[]): string | null {
  const lines: string[] = [];
  for (const message of messages) {
    const text = (message.text ?? "").trim();
    if (!text) continue;
    const who = message.role === "user" ? "用户" : "助手";
    const body =
      text.length > SEED_MESSAGE_CHARS ? `${text.slice(0, SEED_MESSAGE_CHARS)}…（后略）` : text;
    lines.push(`${who}：${body}`);
  }
  if (lines.length === 0) return null;

  let body = lines.join("\n\n");
  if (body.length > SEED_MAX_CHARS) {
    body = `…（更早的内容已省略）\n\n${body.slice(-SEED_MAX_CHARS)}`;
  }
  return `${SEED_HEADER}\n\n${body}`;
}
