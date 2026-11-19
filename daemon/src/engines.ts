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
