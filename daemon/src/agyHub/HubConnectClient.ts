import { spawn } from "node:child_process";
import { gunzipSync } from "node:zlib";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

/**
 * Connect-RPC client for a local `agy --hub` LanguageServerService HTTP endpoint.
 *
 * `agy --hub` serves Connect unary JSON (`application/json`) and Connect
 * server-streaming envelopes (`application/connect+json`, 5-byte header:
 * [flags: 1 byte][length: 4 bytes BE][payload]) guarded by the CSRF token stored
 * in `<appDataDir>/daemon/hub_<port>.json`.
 */

export const DEFAULT_HUB_DESCRIPTOR_PATH = path.join(
  os.homedir(),
  ".gemini",
  "antigravity-cli",
  "daemon",
  "hub_4400.json",
);

const SERVICE_PREFIX = "/exa.language_server_pb.LanguageServerService/";
const DEFAULT_TIMEOUT_MS = 15_000;
const STREAM_TIMEOUT_MS = 0; // streams have no fixed deadline; they are aborted by caller

export interface HubDiscoveryOptions {
  /** Path to hub_<port>.json discovery file. Ignored when baseUrl is provided. */
  readonly hubDescriptorPath?: string;
  /** Explicit base URL (e.g. http://127.0.0.1:4400). Useful for tests or fixed ports. */
  readonly baseUrl?: string;
  /** Explicit CSRF token. Falls back to descriptor file. */
  readonly csrfToken?: string;
  /** Binary used to auto-launch `agy --hub` when autoStart is enabled. */
  readonly agyBin?: string;
  /** Preferred port when launching `agy --hub --hub-port <port>`. */
  readonly hubPort?: number;
  /** Allow client to launch `agy --hub` detached if it is not running. Default false. */
  readonly autoStart?: boolean;
  /** Max time to wait for auto-started hub to become healthy. */
  readonly startupTimeoutMs?: number;
  /** Extra environment variables merged when auto-starting `agy --hub` (e.g. apsis-artifact CLI env). */
  readonly spawnEnv?: Readonly<Record<string, string>>;
}

interface ResolvedEndpoint {
  baseUrl: string;
  csrfToken: string;
}

export class HubRpcError extends Error {
  readonly code: string;
  readonly httpStatus: number;
  readonly details: unknown;

  constructor(message: string, code = "unknown", httpStatus = 0, details?: unknown) {
    super(message);
    this.name = "HubRpcError";
    this.code = code;
    this.httpStatus = httpStatus;
    this.details = details;
  }
}

export interface ConnectStreamFrame {
  readonly flags: number;
  readonly payload: Buffer;
}

/**
 * Incremental parser for Connect streaming envelopes.
 * Consumes as many complete frames as possible from `chunk` (which may contain
 * the remainder of a previously partial frame) and returns any trailing bytes.
 */
export function parseConnectFrames(
  pending: Buffer,
  onFrame: (frame: ConnectStreamFrame) => void,
): Buffer {
  let offset = 0;
  while (pending.length - offset >= 5) {
    const flags = pending[offset] ?? 0;
    const length = pending.readUInt32BE(offset + 1);
    const frameEnd = offset + 5 + length;
    if (pending.length < frameEnd) break;
    const payload = Buffer.from(pending.subarray(offset + 5, frameEnd));
    onFrame({ flags, payload });
    offset = frameEnd;
  }
  return offset === 0 ? pending : Buffer.from(pending.subarray(offset));
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function isFetchNetworkError(err: unknown): boolean {
  if (!(err instanceof Error)) return false;
  if (err.name === "AbortError" || err.name === "TimeoutError") return false;
  const cause = (err as { cause?: { code?: string } }).cause;
  const code = cause?.code;
  return (
    err instanceof TypeError ||
    code === "ECONNREFUSED" ||
    code === "ECONNRESET" ||
    code === "EPIPE" ||
    code === "UND_ERR_SOCKET"
  );
}

export function findOrphanHubPidsForPort(
  port: number,
  opts?: {
    readonly procDir?: string;
    readonly selfPid?: number;
  },
): number[] {
  const procDir = opts?.procDir ?? "/proc";
  const selfPid = opts?.selfPid ?? process.pid;
  let entries: string[];
  try {
    entries = fs.readdirSync(procDir);
  } catch {
    return [];
  }
  const matched: number[] = [];
  for (const entry of entries) {
    if (!/^\d+$/.test(entry)) continue;
    const pid = Number.parseInt(entry, 10);
    if (!Number.isInteger(pid) || pid <= 1 || pid === selfPid) continue;
    let raw: string;
    try {
      raw = fs.readFileSync(path.join(procDir, entry, "cmdline"), "utf8");
    } catch {
      continue;
    }
    const args = raw.split("\u0000").filter(Boolean);
    if (args.length === 0) continue;
    const cmd = args.join(" ");
    if (!/(^|\/)(agy|antigravity)(\s|$)/i.test(args[0] ?? "")) continue;
    if (!args.includes("--hub")) continue;
    if (args.includes("remote-control")) continue;

    let argPort: number | null = null;
    for (let i = 0; i < args.length; i++) {
      const a = args[i] ?? "";
      if (a === "--hub-port" && args[i + 1]) {
        const parsed = Number.parseInt(args[i + 1]!, 10);
        if (Number.isInteger(parsed) && parsed > 0) argPort = parsed;
      } else if (a.startsWith("--hub-port=")) {
        const parsed = Number.parseInt(a.slice("--hub-port=".length), 10);
        if (Number.isInteger(parsed) && parsed > 0) argPort = parsed;
      }
    }
    const effectivePort = argPort ?? 4400;
    if (effectivePort === port && /(^|\/)(agy|antigravity)(\s|$)/i.test(cmd)) {
      matched.push(pid);
    }
  }
  return matched;
}

export class HubConnectClient {
  private readonly options: HubDiscoveryOptions;
  private endpoint: ResolvedEndpoint | null = null;
  private startupPromise: Promise<ResolvedEndpoint> | null = null;
  private autoStartSuspendDepth = 0;

  constructor(options: HubDiscoveryOptions = {}) {
    this.options = options;
  }

  get descriptorPath(): string {
    return this.options.hubDescriptorPath ?? DEFAULT_HUB_DESCRIPTOR_PATH;
  }

  /**
   * Temporarily prevents background callers from auto-spawning `agy --hub`
   * while an intentional stop/restart (e.g. account switch) is in flight.
   */
  suspendAutoStart(): () => void {
    this.autoStartSuspendDepth += 1;
    let released = false;
    return () => {
      if (released) return;
      released = true;
      this.autoStartSuspendDepth = Math.max(0, this.autoStartSuspendDepth - 1);
    };
  }

  isAutoStartSuspended(): boolean {
    return this.autoStartSuspendDepth > 0;
  }

  invalidateConnection(): void {
    this.endpoint = null;
  }

  private readDescriptor(): HubDescriptorFile {
    try {
      const raw = fs.readFileSync(this.descriptorPath, "utf8");
      return JSON.parse(raw) as HubDescriptorFile;
    } catch {
      return {};
    }
  }

  private async resolveEndpoint(): Promise<ResolvedEndpoint> {
    if (this.options.baseUrl) {
      const csrfToken =
        this.options.csrfToken ?? this.readDescriptor().csrfToken ?? "";
      return {
        baseUrl: this.options.baseUrl.replace(/\/+$/, ""),
        csrfToken,
      };
    }
    const desc = this.readDescriptor();
    if (!desc.httpPort) {
      throw new HubRpcError(
        `未找到 agy --hub 发现文件 (${this.descriptorPath}) 或缺少 httpPort`,
        "unavailable",
      );
    }
    return {
      baseUrl: `http://127.0.0.1:${desc.httpPort}`,
      csrfToken: desc.csrfToken ?? "",
    };
  }

  private async getEndpoint(forceRefresh = false): Promise<ResolvedEndpoint> {
    if (!forceRefresh && this.endpoint) return this.endpoint;
    this.endpoint = await this.resolveEndpoint();
    return this.endpoint;
  }

  async getEndpointBaseUrl(): Promise<string> {
    const ep = await this.getEndpoint();
    return ep.baseUrl;
  }

  async fetchVoiceHealth(): Promise<{ readonly ready: boolean; readonly state: string } | null> {
    try {
      const ep = await this.getEndpoint();
      const res = await fetch(`${ep.baseUrl}/voice/health`, {
        signal: AbortSignal.timeout(3000),
      });
      if (!res.ok) return null;
      const body = (await res.json()) as { ready?: boolean; state?: string };
      return {
        ready: body.ready === true,
        state: typeof body.state === "string" ? body.state : body.ready ? "ready" : "unknown",
      };
    } catch {
      return null;
    }
  }

  async checkHealth(): Promise<boolean> {
    try {
      const ep = await this.getEndpoint();
      const res = await fetch(`${ep.baseUrl}/healthz`, {
        signal: AbortSignal.timeout(3000),
      });
      if (!res.ok) {
        if (res.status === 401) this.invalidateConnection();
        return false;
      }
      const body = (await res.json()) as { status?: string };
      return body.status === "ok";
    } catch {
      // 外部重启 Hub 更换端口/CSRF descriptor 时立即失效旧缓存，避免下次健康检查一直打旧端口
      this.invalidateConnection();
      return false;
    }
  }

  /** Ensures a healthy hub is reachable, launching `agy --hub` if configured. */
  async ensureHubRunning(): Promise<void> {
    if (await this.checkHealth()) return;
    if (this.autoStartSuspendDepth > 0) {
      throw new HubRpcError("agy --hub 正在切换账号重启中，请稍候重试", "unavailable");
    }
    if (!this.options.autoStart) {
      throw new HubRpcError("agy --hub 未在运行（autoStart 未开启）", "unavailable");
    }
    if (!this.startupPromise) {
      this.startupPromise = this.launchAndWait().finally(() => {
        this.startupPromise = null;
      });
    }
    await this.startupPromise;
  }

  private async clearOrphanHubIfPortWedged(port: number): Promise<void> {
    if (this.options.baseUrl) return;
    if (this.readDescriptor().httpPort) return;
    if (path.resolve(this.descriptorPath) !== path.resolve(DEFAULT_HUB_DESCRIPTOR_PATH)) return;

    let wedged = false;
    try {
      const res = await fetch(`http://127.0.0.1:${port}/healthz`, {
        signal: AbortSignal.timeout(1500),
      });
      if (res.ok) {
        const body = (await res.json().catch(() => ({}))) as { status?: string };
        wedged = body.status === "ok";
      }
    } catch {
      wedged = false;
    }
    if (!wedged) return;

    const pids = findOrphanHubPidsForPort(port);
    for (const pid of pids) {
      try {
        process.kill(pid, "SIGTERM");
      } catch {
        // ignore
      }
    }
    if (pids.length === 0) return;

    const deadline = Date.now() + 4000;
    while (Date.now() < deadline) {
      const anyAlive = pids.some((pid) => {
        try {
          process.kill(pid, 0);
          return true;
        } catch {
          return false;
        }
      });
      if (!anyAlive) return;
      await sleep(200);
    }
    for (const pid of pids) {
      try {
        process.kill(pid, "SIGKILL");
      } catch {
        // ignore
      }
    }
    await sleep(300);
  }

  private async launchAndWait(): Promise<ResolvedEndpoint> {
    const port = this.options.hubPort ?? 4400;
    await this.clearOrphanHubIfPortWedged(port);
    const bin = this.options.agyBin ?? process.env.AGY_HUB_BIN ?? "agy";
    const child = spawn(bin, ["--hub", "--hub-port", String(port)], {
      detached: true,
      stdio: "ignore",
      env: {
        ...process.env,
        ...(this.options.spawnEnv ?? {}),
        AGY_CLI_DISABLE_AUTO_UPDATE: "true",
      },
    });
    child.unref();

    const deadline = Date.now() + (this.options.startupTimeoutMs ?? 20_000);
    while (Date.now() < deadline) {
      await sleep(500);
      this.invalidateConnection();
      if (await this.checkHealth()) {
        return this.getEndpoint(true);
      }
    }
    throw new HubRpcError(`启动 agy --hub 超时 (port=${port})`, "deadline_exceeded");
  }

  async unary<T = Record<string, unknown>>(
    method: string,
    payload: unknown = {},
    opts: {
      readonly signal?: AbortSignal;
      readonly timeoutMs?: number;
      readonly idempotent?: boolean;
    } = {},
  ): Promise<T> {
    await this.ensureHubRunning();
    const idempotent = opts.idempotent === true;
    const timeoutMs = opts.timeoutMs ?? DEFAULT_TIMEOUT_MS;
    let refreshedAuth = false;
    let rediscovered = false;

    for (let attempt = 0; ; attempt++) {
      const ep = await this.getEndpoint(attempt > 0);
      const signals: AbortSignal[] = [AbortSignal.timeout(timeoutMs)];
      if (opts.signal) signals.push(opts.signal);
      const signal = AbortSignal.any(signals);

      try {
        const res = await fetch(`${ep.baseUrl}${SERVICE_PREFIX}${method}`, {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            Accept: "application/json",
            "Connect-Protocol-Version": "1",
            "x-antigravity-csrf-token": ep.csrfToken,
          },
          body: JSON.stringify(payload ?? {}),
          signal,
        });

        if (res.status === 401 && !refreshedAuth) {
          refreshedAuth = true;
          this.invalidateConnection();
          continue;
        }
        if (!res.ok) {
          throw await toRpcError(res);
        }
        const text = await res.text();
        if (!text) return {} as T;
        return JSON.parse(text) as T;
      } catch (err) {
        if (err instanceof HubRpcError) throw err;
        if (
          isFetchNetworkError(err) &&
          idempotent &&
          !rediscovered &&
          !opts.signal?.aborted
        ) {
          rediscovered = true;
          this.invalidateConnection();
          continue;
        }
        throw err;
      }
    }
  }

  async *stream<T = Record<string, unknown>>(
    method: string,
    payload: unknown = {},
    opts: { readonly signal?: AbortSignal } = {},
  ): AsyncGenerator<T, void, unknown> {
    await this.ensureHubRunning();

    for (let authAttempt = 0; authAttempt < 2; authAttempt++) {
      const ep = await this.getEndpoint(authAttempt > 0);
      const inner = Buffer.from(JSON.stringify(payload ?? {}), "utf8");
      const framed = Buffer.alloc(5 + inner.length);
      framed[0] = 0;
      framed.writeUInt32BE(inner.length, 1);
      inner.copy(framed, 5);

      let res: Response;
      try {
        res = await fetch(`${ep.baseUrl}${SERVICE_PREFIX}${method}`, {
          method: "POST",
          headers: {
            "Content-Type": "application/connect+json",
            Accept: "application/connect+json",
            "Connect-Protocol-Version": "1",
            "Connect-Accept-Encoding": "identity",
            "x-antigravity-csrf-token": ep.csrfToken,
          },
          body: framed,
          signal: opts.signal ?? AbortSignal.timeout(STREAM_TIMEOUT_MS || 2_147_000_000),
        });
      } catch (err) {
        if (isFetchNetworkError(err)) {
          this.invalidateConnection();
        }
        throw err;
      }

      if (res.status === 401 && authAttempt === 0) {
        await res.body?.cancel().catch(() => undefined);
        this.invalidateConnection();
        continue;
      }
      if (!res.ok) {
        throw await toRpcError(res);
      }
      if (!res.body) {
        throw new HubRpcError("流式响应缺少 body", "internal", res.status);
      }

      const reader = res.body.getReader();
      let pending: Buffer = Buffer.alloc(0);

      try {
        while (true) {
          const { done, value } = await reader.read();
          if (value && value.byteLength > 0) {
            pending =
              pending.length > 0
                ? Buffer.concat([pending, Buffer.from(value)])
                : Buffer.from(value);
            const frames: ConnectStreamFrame[] = [];
            pending = parseConnectFrames(pending, (f) => frames.push(f));
            for (const f of frames) {
              const decoded = decodeStreamFrame(f, res.status);
              if (decoded.error) throw decoded.error;
              if (decoded.hasItem) yield decoded.item as T;
              if (decoded.end) return;
            }
          }
          if (done) return;
        }
      } finally {
        try {
          await reader.cancel();
        } catch {
          // Ignore cancel errors on closed streams.
        }
      }
    }
  }

  // ---- Typed RPC conveniences ----

  startCascade(input: Record<string, unknown>): Promise<Record<string, unknown>> {
    return this.unary("StartCascade", input, { idempotent: false, timeoutMs: 30_000 });
  }

  sendUserCascadeMessage(
    input: Record<string, unknown>,
  ): Promise<Record<string, unknown>> {
    // Always pass clientMessageId from caller so a single idempotent retry is safe.
    return this.unary("SendUserCascadeMessage", input, {
      idempotent: true,
      timeoutMs: 30_000,
    });
  }

  cancelCascadeInvocation(
    input: Record<string, unknown>,
  ): Promise<Record<string, unknown>> {
    return this.unary("CancelCascadeInvocation", input, {
      idempotent: true,
      timeoutMs: 15_000,
    });
  }

  handleCascadeUserInteraction(input: {
    cascadeId: string;
    interaction: Record<string, unknown>;
  }): Promise<Record<string, unknown>> {
    return this.unary("HandleCascadeUserInteraction", input, {
      idempotent: true,
      timeoutMs: 15_000,
    });
  }

  registerInteraction(input: {
    interaction: Record<string, unknown>;
  }): Promise<Record<string, unknown>> {
    return this.unary("RegisterInteraction", input, {
      idempotent: true,
      timeoutMs: 15_000,
    });
  }

  revertToCascadeStep(input: {
    cascadeId: string;
    stepIndex: number;
    overrideConfig?: Record<string, unknown>;
    conversationOnly?: boolean;
  }): Promise<Record<string, unknown>> {
    return this.unary("RevertToCascadeStep", input, {
      idempotent: false,
      timeoutMs: 30_000,
    });
  }

  deleteCascadeTrajectory(cascadeId: string): Promise<Record<string, unknown>> {
    return this.unary("DeleteCascadeTrajectory", { cascadeId }, { idempotent: true });
  }

  deleteCascadeSummary(cascadeId: string): Promise<Record<string, unknown>> {
    return this.unary("JetboxDeleteSummary", { cascadeId }, { idempotent: true });
  }

  getConversationMetadata(
    conversationId: string,
  ): Promise<Record<string, unknown>> {
    return this.unary("GetConversationMetadata", { conversationId }, { idempotent: true });
  }

  getCascadeTrajectory(
    cascadeId: string,
    verbosity = 2,
  ): Promise<Record<string, unknown>> {
    return this.unary(
      "GetCascadeTrajectory",
      {
        cascadeId,
        trajectoryVerbosity: verbosity,
      },
      { idempotent: true },
    );
  }

  getCascadeTrajectorySteps(
    cascadeId: string,
    stepOffset: number,
    verbosity = 2,
  ): Promise<Record<string, unknown>> {
    return this.unary(
      "GetCascadeTrajectorySteps",
      {
        cascadeId,
        trajectoryVerbosity: verbosity,
        stepOffset,
      },
      { idempotent: true },
    );
  }

  getCascadeModelConfigData(): Promise<Record<string, unknown>> {
    return this.unary("GetCascadeModelConfigData", {}, { idempotent: true, timeoutMs: 20_000 });
  }

  getAvailableModels(): Promise<Record<string, unknown>> {
    return this.unary("GetAvailableModels", {}, { idempotent: true, timeoutMs: 20_000 });
  }

  getPermissionSettings(): Promise<Record<string, unknown>> {
    return this.unary("GetPermissionSettings", {}, { idempotent: true });
  }

  setAgentWorkspacePermissions(
    input: Record<string, unknown>,
  ): Promise<Record<string, unknown>> {
    return this.unary("SetAgentWorkspacePermissions", input, { idempotent: true });
  }

  updatePermissionSettings(
    input: Record<string, unknown>,
  ): Promise<Record<string, unknown>> {
    return this.unary("UpdatePermissionSettings", input, { idempotent: true });
  }

  retrieveUserQuotaSummary(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("RetrieveUserQuotaSummary", input, { idempotent: true, timeoutMs: 10_000 });
  }

  getUserStatus(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("GetUserStatus", input, { idempotent: true, timeoutMs: 10_000 });
  }

  getMcpServerStates(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("GetMcpServerStates", input, { idempotent: true, timeoutMs: 8_000 });
  }

  refreshMcpServers(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("RefreshMcpServers", input, { idempotent: true, timeoutMs: 12_000 });
  }

  getAllPlugins(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("GetAllPlugins", input, { idempotent: true, timeoutMs: 8_000 });
  }

  getAllSkills(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("GetAllSkills", input, { idempotent: true, timeoutMs: 8_000 });
  }

  getAllRules(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("GetAllRules", input, { idempotent: true, timeoutMs: 8_000 });
  }

  searchMarketplace(
    query = "",
  ): Promise<Record<string, unknown>> {
    return this.unary("SearchMarketplace", { query }, { idempotent: true, timeoutMs: 12_000 });
  }

  getMarketplaceFeatured(): Promise<Record<string, unknown>> {
    return this.unary("GetMarketplaceFeatured", {}, { idempotent: true, timeoutMs: 12_000 });
  }

  getMarketplaceCustomization(
    id: string,
  ): Promise<Record<string, unknown>> {
    return this.unary("GetMarketplaceCustomization", { id }, { idempotent: true, timeoutMs: 12_000 });
  }

  getMarketplacePluginUpdates(): Promise<Record<string, unknown>> {
    return this.unary("GetMarketplacePluginUpdates", {}, { idempotent: true, timeoutMs: 10_000 });
  }

  installCustomization(input: {
    readonly id: string;
    readonly bundleId?: string;
    readonly isUpgrade?: boolean;
    readonly excludedMemberIds?: readonly string[];
  }): Promise<Record<string, unknown>> {
    return this.unary("InstallCustomization", input, { idempotent: false, timeoutMs: 60_000 });
  }

  deletePlugin(pluginId: string): Promise<Record<string, unknown>> {
    return this.unary("DeletePlugin", { pluginId }, { idempotent: false, timeoutMs: 20_000 });
  }

  listCustomMarketplaces(): Promise<Record<string, unknown>> {
    return this.unary("ListCustomMarketplaces", {}, { idempotent: true, timeoutMs: 8_000 });
  }

  addCustomMarketplace(input: {
    readonly source: string;
    readonly gitRef?: string;
    readonly sparsePaths?: readonly string[];
    readonly autoSync?: boolean;
    readonly validateOnly?: boolean;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "AddCustomMarketplace",
      {
        source: input.source,
        gitRef: input.gitRef ?? "",
        sparsePaths: input.sparsePaths ?? [],
        autoSync: input.autoSync ?? false,
        validateOnly: input.validateOnly ?? false,
      },
      { idempotent: false, timeoutMs: 30_000 },
    );
  }

  syncCustomMarketplace(name: string): Promise<Record<string, unknown>> {
    return this.unary("SyncCustomMarketplace", { name }, { idempotent: true, timeoutMs: 30_000 });
  }

  removeCustomMarketplace(name: string): Promise<Record<string, unknown>> {
    return this.unary("RemoveCustomMarketplace", { name }, { idempotent: false, timeoutMs: 15_000 });
  }

  listPluginPermissionGrants(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("ListPluginPermissionGrants", input, { idempotent: true, timeoutMs: 8_000 });
  }

  revokePluginPermissionGrant(
    input: Record<string, unknown>,
  ): Promise<Record<string, unknown>> {
    return this.unary("RevokePluginPermissionGrant", input, { idempotent: false, timeoutMs: 10_000 });
  }

  listPluginAuthProviders(
    input: Record<string, unknown> = {},
  ): Promise<Record<string, unknown>> {
    return this.unary("ListPluginAuthProviders", input, { idempotent: true, timeoutMs: 8_000 });
  }

  startMcpOAuthSignIn(input: {
    readonly serverName: string;
    readonly mode?: number;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "StartMcpOAuthSignIn",
      { serverName: input.serverName, mode: input.mode ?? 2 },
      { idempotent: false, timeoutMs: 15_000 },
    );
  }

  completeMcpOAuth(input: {
    readonly serverName: string;
    readonly authorizationCode: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "CompleteMcpOAuth",
      { serverName: input.serverName, authorizationCode: input.authorizationCode },
      { idempotent: false, timeoutMs: 20_000 },
    );
  }

  disconnectMcpOAuth(input: {
    readonly serverName: string;
    readonly account?: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "DisconnectMcpOAuth",
      {
        serverName: input.serverName,
        ...(input.account ? { account: input.account } : {}),
      },
      { idempotent: false, timeoutMs: 15_000 },
    );
  }

  startPluginAuthSignIn(input: {
    readonly plugin: string;
    readonly provider: string;
    readonly accountId?: string;
    readonly addAccount?: boolean;
    readonly mode?: number;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "StartPluginAuthSignIn",
      {
        plugin: input.plugin,
        provider: input.provider,
        ...(input.accountId ? { accountId: input.accountId } : {}),
        ...(input.addAccount !== undefined ? { addAccount: input.addAccount } : {}),
        mode: input.mode ?? 2,
      },
      { idempotent: false, timeoutMs: 15_000 },
    );
  }

  signInPluginAuthProvider(input: {
    readonly plugin: string;
    readonly provider: string;
    readonly secret: string;
    readonly accountId?: string;
    readonly addAccount?: boolean;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "SignInPluginAuthProvider",
      {
        plugin: input.plugin,
        provider: input.provider,
        secret: input.secret,
        ...(input.accountId ? { accountId: input.accountId } : {}),
        ...(input.addAccount !== undefined ? { addAccount: input.addAccount } : {}),
      },
      { idempotent: false, timeoutMs: 20_000 },
    );
  }

  signOutPluginAuthProvider(input: {
    readonly plugin: string;
    readonly provider: string;
    readonly accountId?: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "SignOutPluginAuthProvider",
      {
        plugin: input.plugin,
        provider: input.provider,
        ...(input.accountId ? { accountId: input.accountId } : {}),
      },
      { idempotent: false, timeoutMs: 15_000 },
    );
  }

  setDefaultPluginAuthAccount(input: {
    readonly plugin: string;
    readonly provider: string;
    readonly accountId: string;
  }): Promise<Record<string, unknown>> {
    return this.unary("SetDefaultPluginAuthAccount", input, { idempotent: false, timeoutMs: 10_000 });
  }

  setPluginAuthAccountLabel(input: {
    readonly plugin: string;
    readonly provider: string;
    readonly accountId: string;
    readonly label: string;
  }): Promise<Record<string, unknown>> {
    return this.unary("SetPluginAuthAccountLabel", input, { idempotent: false, timeoutMs: 10_000 });
  }

  toggleMcpServer(input: {
    readonly serverName: string;
    readonly enabled: boolean;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "ToggleMcpServer",
      { serverName: input.serverName, enabled: input.enabled },
      { idempotent: false, timeoutMs: 15_000 },
    );
  }

  getCustomizationStates(workspaceUris: readonly string[] = []): Promise<Record<string, unknown>> {
    return this.unary("GetCustomizationStates", { workspaceUris }, { idempotent: true, timeoutMs: 8_000 });
  }

  claimBankedQuotaReset(input: {
    readonly resetId: string;
    readonly requestId: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "ClaimBankedQuotaReset",
      { resetId: input.resetId, requestId: input.requestId },
      { idempotent: false, timeoutMs: 15_000 },
    );
  }

  listBackgroundTasks(): Promise<Record<string, unknown>> {
    return this.unary("ListBackgroundTasks", {}, { idempotent: true, timeoutMs: 8_000 });
  }

  // ---- Milestone 3: Battle Mode (Best of N), Cloud MCP Catalog & MCP Resources ----

  startBattleMode(input: {
    readonly request: Record<string, unknown>;
    readonly requests: readonly Record<string, unknown>[];
    readonly numForks: number;
    readonly models: readonly string[];
    readonly childrenConversationIds: readonly string[];
    readonly forkAtStepIndex?: number;
    readonly cloneStrategy?: { readonly git?: number; readonly citc?: number };
    readonly autoTriggered?: boolean;
    readonly triggerTag?: string;
    readonly contribVariants?: readonly string[];
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "StartBattleMode",
      {
        request: input.request,
        requests: input.requests,
        numForks: input.numForks,
        models: input.models,
        childrenConversationIds: input.childrenConversationIds,
        ...(input.forkAtStepIndex !== undefined ? { forkAtStepIndex: input.forkAtStepIndex } : {}),
        ...(input.cloneStrategy ? { cloneStrategy: input.cloneStrategy } : {}),
        ...(input.autoTriggered !== undefined ? { autoTriggered: input.autoTriggered } : {}),
        ...(input.triggerTag ? { triggerTag: input.triggerTag } : {}),
        ...(input.contribVariants ? { contribVariants: input.contribVariants } : {}),
      },
      { idempotent: false, timeoutMs: 45_000 },
    );
  }

  getBattleWorktreeDiff(input: {
    readonly armWorkspaceUri: string;
    readonly parentWorkspaceUri: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "GetBattleWorktreeDiff",
      {
        armWorkspaceUri: input.armWorkspaceUri,
        parentWorkspaceUri: input.parentWorkspaceUri,
      },
      { idempotent: true, timeoutMs: 20_000 },
    );
  }

  eliminateBattleModeArm(input: {
    readonly sourceConversationId: string;
    readonly eliminatedConversationId: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "EliminateBattleModeArm",
      {
        sourceConversationId: input.sourceConversationId,
        eliminatedConversationId: input.eliminatedConversationId,
      },
      { idempotent: false, timeoutMs: 20_000 },
    );
  }

  endBattleMode(input: {
    readonly sourceConversationId: string;
    readonly winnerConversationId?: string;
    readonly endType: number;
    readonly mergeStrategy: number;
    readonly forceStopRunning?: boolean;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "EndBattleMode",
      {
        sourceConversationId: input.sourceConversationId,
        ...(input.winnerConversationId ? { winnerConversationId: input.winnerConversationId } : {}),
        endType: input.endType,
        mergeStrategy: input.mergeStrategy,
        forceStopRunning: input.forceStopRunning ?? true,
      },
      { idempotent: false, timeoutMs: 45_000 },
    );
  }

  getAvailableCascadePlugins(input: {
    readonly os?: string;
    readonly searchQuery?: string;
  } = {}): Promise<Record<string, unknown>> {
    const defaultOs =
      process.platform === "win32" ? "windows" : process.platform === "darwin" ? "darwin" : "linux";
    return this.unary(
      "GetAvailableCascadePlugins",
      {
        os: input.os ?? defaultOs,
        searchQuery: input.searchQuery ?? "",
      },
      { idempotent: true, timeoutMs: 15_000 },
    );
  }

  getBuildWithGooglePlugins(): Promise<Record<string, unknown>> {
    return this.unary("GetBuildWithGooglePlugins", {}, { idempotent: true, timeoutMs: 12_000 });
  }

  downloadBuildWithGooglePlugin(pluginId: string): Promise<Record<string, unknown>> {
    return this.unary(
      "DownloadBuildWithGooglePlugin",
      { pluginId },
      { idempotent: false, timeoutMs: 45_000 },
    );
  }

  listMcpResources(input: Record<string, unknown> = {}): Promise<Record<string, unknown>> {
    return this.unary("ListMcpResources", input, { idempotent: true, timeoutMs: 8_000 });
  }

  getMcpAppResource(input: {
    readonly serverName: string;
    readonly uri: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "GetMcpAppResource",
      { serverName: input.serverName, uri: input.uri },
      { idempotent: true, timeoutMs: 12_000 },
    );
  }

  getMendelFlags(): Promise<Record<string, unknown>> {
    return this.unary("GetMendelFlags", {}, { idempotent: true, timeoutMs: 8_000 });
  }

  getSlashCommands(input: {
    readonly cascadeConfig?: Record<string, unknown>;
    readonly cascadeId?: string;
    readonly workspaceUris?: readonly string[];
  }): Promise<Record<string, unknown>> {
    return this.unary("GetSlashCommands", input, { idempotent: true, timeoutMs: 8_000 });
  }

  forkConversation(input: {
    readonly sourceCascadeId: string;
    readonly forkAtStepIndex?: number;
    readonly targetForkWorkspace?: number;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "ForkConversation",
      {
        sourceCascadeId: input.sourceCascadeId,
        ...(input.forkAtStepIndex !== undefined ? { forkAtStepIndex: input.forkAtStepIndex } : {}),
        ...(input.targetForkWorkspace !== undefined
          ? { targetForkWorkspace: input.targetForkWorkspace }
          : {}),
      },
      { idempotent: false, timeoutMs: 30_000 },
    );
  }

  forceStopCascadeTree(conversationId: string): Promise<Record<string, unknown>> {
    return this.unary(
      "ForceStopCascadeTree",
      { conversationId },
      { idempotent: false, timeoutMs: 10_000 },
    );
  }

  convertTrajectoryToMarkdown(conversationId: string): Promise<Record<string, unknown>> {
    return this.unary(
      "ConvertTrajectoryToMarkdown",
      { conversationId },
      { idempotent: true, timeoutMs: 15_000 },
    );
  }

  // ---- Milestone 4: Token Base, AI Feed Post, Commit Message, Diagnostics & Annotations ----

  getTokenBase(workspaceUri?: string): Promise<Record<string, unknown>> {
    return this.unary(
      "GetTokenBase",
      workspaceUri ? { workspaceUri } : {},
      { idempotent: true, timeoutMs: 10_000 },
    );
  }

  getAllCascadeTrajectories(): Promise<Record<string, unknown>> {
    return this.unary("GetAllCascadeTrajectories", {}, { idempotent: true, timeoutMs: 12_000 });
  }

  getFeedPost(cascadeId: string): Promise<Record<string, unknown>> {
    return this.unary(
      "GetFeedPost",
      { cascadeId },
      { idempotent: true, timeoutMs: 10_000 },
    );
  }

  generateCommitMessage(repoRoot: string): Promise<Record<string, unknown>> {
    return this.unary(
      "GenerateCommitMessage",
      { repoRoot },
      { idempotent: true, timeoutMs: 25_000 },
    );
  }

  getDebugDiagnostics(): Promise<Record<string, unknown>> {
    return this.unary("GetDebugDiagnostics", {}, { idempotent: true, timeoutMs: 8_000 });
  }

  getServerConfiguration(): Promise<Record<string, unknown>> {
    return this.unary("GetServerConfiguration", {}, { idempotent: true, timeoutMs: 6_000 });
  }

  updateConversationAnnotations(input: {
    readonly cascadeId?: string;
    readonly cascadeIds?: readonly string[];
    readonly annotations: Record<string, unknown>;
    readonly mergeAnnotations?: boolean;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "UpdateConversationAnnotations",
      {
        ...(input.cascadeId ? { cascadeId: input.cascadeId } : {}),
        ...(input.cascadeIds && input.cascadeIds.length > 0 ? { cascadeIds: input.cascadeIds } : {}),
        annotations: input.annotations,
        mergeAnnotations: input.mergeAnnotations ?? true,
      },
      { idempotent: true, timeoutMs: 10_000 },
    );
  }

  // ---- Milestone 6: Persistent PTY Terminals, MCP Apps, Native Memory, Chapters, Snapshots, Discard ----

  createTerminal(input: Record<string, unknown>): Promise<Record<string, unknown>> {
    return this.unary("CreateTerminal", input, { timeoutMs: 15_000 });
  }

  listTerminals(input: Record<string, unknown> = {}): Promise<Record<string, unknown>> {
    return this.unary("ListTerminals", input, { idempotent: true, timeoutMs: 8_000 });
  }

  sendTerminalInput(input: Record<string, unknown>): Promise<Record<string, unknown>> {
    return this.unary("SendTerminalInput", input, { timeoutMs: 10_000 });
  }

  closeTerminal(input: { readonly terminalId: string; readonly force?: boolean }): Promise<Record<string, unknown>> {
    return this.unary(
      "CloseTerminal",
      { terminalId: input.terminalId, ...(input.force !== undefined ? { force: input.force } : {}) },
      { timeoutMs: 10_000 },
    );
  }

  streamTerminalOutput(
    input: { readonly terminalId: string },
    opts: { readonly signal?: AbortSignal } = {},
  ): AsyncGenerator<Record<string, unknown>, void, unknown> {
    return this.stream("StreamTerminalOutput", { terminalId: input.terminalId }, opts);
  }

  launchMcpApp(input: {
    readonly serverName: string;
    readonly toolName: string;
    readonly argumentsJson?: string;
    readonly cascadeId?: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "LaunchMcpApp",
      {
        serverName: input.serverName,
        toolName: input.toolName,
        argumentsJson: input.argumentsJson ?? "{}",
        cascadeId: input.cascadeId ?? "",
      },
      { timeoutMs: 25_000 },
    );
  }

  callMcpAppTool(input: {
    readonly serverName: string;
    readonly toolName: string;
    readonly argumentsJson?: string;
    readonly cascadeId?: string;
    readonly appResourceUri?: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "CallMcpAppTool",
      {
        serverName: input.serverName,
        toolName: input.toolName,
        argumentsJson: input.argumentsJson ?? "{}",
        cascadeId: input.cascadeId ?? "",
        ...(input.appResourceUri ? { appResourceUri: input.appResourceUri } : {}),
      },
      { timeoutMs: 25_000 },
    );
  }

  listNativeMemories(input: {
    readonly scope?: string;
    readonly includeContent?: boolean;
  } = {}): Promise<Record<string, unknown>> {
    return this.unary(
      "ListNativeMemories",
      {
        ...(input.scope ? { scope: input.scope } : {}),
        ...(input.includeContent && input.scope ? { includeContent: true } : {}),
      },
      { idempotent: true, timeoutMs: 10_000 },
    );
  }

  getNativeMemory(input: { readonly scope: string; readonly path: string }): Promise<Record<string, unknown>> {
    return this.unary(
      "GetNativeMemory",
      { scope: input.scope, path: input.path },
      { idempotent: true, timeoutMs: 10_000 },
    );
  }

  putNativeMemory(input: {
    readonly scope: string;
    readonly path: string;
    readonly content: string;
    readonly expectedEtag?: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "PutNativeMemory",
      {
        scope: input.scope,
        path: input.path,
        content: input.content,
        ...(input.expectedEtag ? { expectedEtag: input.expectedEtag } : {}),
      },
      { timeoutMs: 12_000 },
    );
  }

  deleteNativeMemory(input: {
    readonly scope: string;
    readonly path: string;
    readonly expectedEtag?: string;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "DeleteNativeMemory",
      {
        scope: input.scope,
        path: input.path,
        ...(input.expectedEtag ? { expectedEtag: input.expectedEtag } : {}),
      },
      { timeoutMs: 12_000 },
    );
  }

  clearNativeMemories(input: { readonly scope?: string } = {}): Promise<Record<string, unknown>> {
    return this.unary(
      "ClearNativeMemories",
      input.scope ? { scope: input.scope } : {},
      { timeoutMs: 12_000 },
    );
  }

  getChapterTitles(input: {
    readonly cascadeId: string;
    readonly ranges: ReadonlyArray<{ readonly startStepIndex: number; readonly endStepIndex: number }>;
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "GetChapterTitles",
      { cascadeId: input.cascadeId, ranges: input.ranges },
      { idempotent: true, timeoutMs: 18_000 },
    );
  }

  getArtifactSnapshots(input: { readonly cascadeId: string }): Promise<Record<string, unknown>> {
    return this.unary(
      "GetArtifactSnapshots",
      { cascadeId: input.cascadeId },
      { idempotent: true, timeoutMs: 12_000 },
    );
  }

  discardFileChanges(input: {
    readonly workspaceUri: string;
    readonly uris: readonly string[];
  }): Promise<Record<string, unknown>> {
    return this.unary(
      "DiscardFileChanges",
      { workspaceUri: input.workspaceUri, uris: input.uris },
      { timeoutMs: 15_000 },
    );
  }

  searchConversations(
    input: { readonly query: string; readonly limit?: number },
    opts: { readonly signal?: AbortSignal; readonly timeoutMs?: number } = {},
  ): Promise<Record<string, unknown>> {
    return this.unary(
      "SearchConversations",
      {
        query: input.query,
        ...(input.limit !== undefined ? { limit: input.limit } : {}),
      },
      { idempotent: true, timeoutMs: opts.timeoutMs ?? 4_000, signal: opts.signal },
    );
  }

  requestAgentStatePageUpdate(input: {
    conversationId: string;
    subscriberId: string;
    stepPageBounds: { startIndex: number; endIndexExclusive?: number };
  }): Promise<Record<string, unknown>> {
    return this.unary("RequestAgentStatePageUpdate", input, {
      idempotent: true,
      timeoutMs: 15_000,
    });
  }

  streamAgentStateUpdates(
    input: {
      readonly conversationId: string;
      readonly subscriberId: string;
      readonly initialStepsPageBounds?: {
        readonly startIndex: number;
        readonly endIndexExclusive?: number;
      };
      readonly trajectoryVerbosity?: number;
      readonly disableRehydration?: boolean;
      readonly enableLatencyTelemetry?: boolean;
    },
    opts: { readonly signal?: AbortSignal } = {},
  ): AsyncGenerator<Record<string, unknown>, void, unknown> {
    return this.stream("StreamAgentStateUpdates", input, opts);
  }

  jetboxSubscribeToSummaries(
    input: Record<string, unknown> = {},
    opts: { readonly signal?: AbortSignal } = {},
  ): AsyncGenerator<Record<string, unknown>, void, unknown> {
    return this.stream("JetboxSubscribeToSummaries", input, opts);
  }
}

interface DecodedStreamFrame {
  readonly hasItem: boolean;
  readonly item?: unknown;
  readonly end: boolean;
  readonly error?: HubRpcError;
}

function decodeStreamFrame(
  frame: ConnectStreamFrame,
  httpStatus: number,
): DecodedStreamFrame {
  if (frame.flags & 0x02) {
    const text = frame.payload.toString("utf8").trim();
    if (!text || text === "{}") return { hasItem: false, end: true };
    const endObj = JSON.parse(text) as {
      error?: { code?: string; message?: string; details?: unknown };
    };
    if (endObj.error) {
      return {
        hasItem: false,
        end: true,
        error: new HubRpcError(
          endObj.error.message ?? "stream ended with error",
          endObj.error.code ?? "unknown",
          httpStatus,
          endObj.error.details,
        ),
      };
    }
    return { hasItem: false, end: true };
  }
  const data = frame.flags & 0x01 ? gunzipSync(frame.payload) : frame.payload;
  return { hasItem: true, item: JSON.parse(data.toString("utf8")), end: false };
}

interface HubDescriptorFile {
  readonly pid?: number;
  readonly httpPort?: number;
  readonly csrfToken?: string;
  readonly lsVersion?: string;
  readonly subclientType?: string;
}

async function toRpcError(res: Response): Promise<HubRpcError> {
  const text = await res.text();
  let code = "unknown";
  let message = text || `HTTP ${res.status}`;
  let details: unknown;
  try {
    const parsed = JSON.parse(text) as {
      code?: string;
      message?: string;
      details?: unknown;
    };
    if (parsed.code) code = parsed.code;
    if (parsed.message) message = parsed.message;
    details = parsed.details;
  } catch {
    // Keep raw text as message.
  }
  return new HubRpcError(message, code, res.status, details);
}
