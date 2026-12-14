import crypto from "node:crypto";
import http from "node:http";

import { AcpSessionRuntime } from "../acp/runtime.ts";
import { AgyAcpProcess } from "./AgyAcpProcess.ts";
import {
  antigravityAuthUsesBrowser,
  type AntigravityAuthMethod,
  type AntigravityManagedRuntimeService,
  validateAntigravityAuthConfig,
} from "./managedRuntime.ts";

/**
 * 单实例 Antigravity ACP 原生认证服务（参考 T3 Code `AntigravityAuth.ts` + `antigravityCallback.ts`）。
 *
 * 工作流程：
 * 1. 先停掉所有活跃 agy 会话进程，避免争抢同一个 profile 目录；
 * 2. 拉起一个临时托管 ACP 进程 → `initialize` → `authenticate({ methodId })`；
 * 3. 浏览器 OAuth（`oauth-personal` / `oauth-business`）：
 *    - 进程通过 `BROWSER` helper 或 stdout 吐出 Google OAuth URL，服务端严格校验后推给前端（phase = "waiting"）；
 *    - 若在异地设备（手机）登录，浏览器最终跳 `http://127.0.0.1:<port>/?state=...&code=...` 无法加载，
 *      用户复制完整回跳 URL 提交给 `submitCallback`，服务端校验 state/origin 后向本机 `127.0.0.1` 监听器回放；
 * 4. API Key / Vertex AI（`gemini-api-key` / `agent-platform`）：
 *    - 直接通过 `authenticate` + `session/new` 验证凭据可用性，无需浏览器。
 */

const AUTH_FLOW_TIMEOUT_MS = 300_000;
const CALLBACK_FORWARD_TIMEOUT_MS = 10_000;
const MAX_URL_LENGTH = 16_384;

export interface ParsedAuthorizationUrl {
  readonly authorizationUrl: string;
  readonly redirectUri: string;
  readonly state: string;
}

export interface AntigravityAuthStatusSnapshot {
  readonly phase: "idle" | "starting" | "waiting" | "verifying" | "authenticated" | "error";
  readonly flowId: string | null;
  readonly authMethod: AntigravityAuthMethod;
  readonly usesBrowser: boolean;
  readonly signedIn: boolean;
  readonly authorizationUrl: string | null;
  readonly expiresAt: string | null;
  readonly message: string | null;
}

/** 严格校验 Antigravity 吐出的 Google OAuth 授权链接。 */
export function parseAntigravityAuthorizationUrl(raw: string): ParsedAuthorizationUrl {
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length > MAX_URL_LENGTH || /\s/.test(trimmed)) {
    throw new Error("Antigravity 返回的 Google 登录链接格式无效。");
  }
  let url: URL;
  try {
    url = new URL(trimmed);
  } catch {
    throw new Error("Antigravity 返回的 Google 登录链接无法解析。");
  }
  const state = url.searchParams.get("state");
  const redirectUri = url.searchParams.get("redirect_uri");
  if (
    url.origin !== "https://accounts.google.com" ||
    url.pathname !== "/o/oauth2/v2/auth" ||
    url.username !== "" ||
    url.password !== "" ||
    url.hash !== "" ||
    url.searchParams.getAll("state").length !== 1 ||
    url.searchParams.getAll("redirect_uri").length !== 1 ||
    url.searchParams.getAll("response_type").length !== 1 ||
    url.searchParams.get("response_type") !== "code" ||
    !state ||
    state.length > 512 ||
    /\s/.test(state) ||
    !redirectUri ||
    !/^http:\/\/127\.0\.0\.1:[1-9][0-9]{0,4}\/$/.test(redirectUri)
  ) {
    throw new Error("Antigravity 返回的 Google 登录链接未通过安全校验。");
  }
  return {
    authorizationUrl: trimmed,
    redirectUri,
    state,
  };
}

/** 校验用户从异地设备粘贴回来的回跳 URL 是否属于当前正在等待的登录会话。 */
export function validateAntigravityCallbackUrl(
  pending: Pick<ParsedAuthorizationUrl, "redirectUri" | "state">,
  callbackUrl: string,
): URL {
  const trimmed = callbackUrl.trim();
  if (!trimmed || trimmed.length > MAX_URL_LENGTH) {
    throw new Error("回跳链接为空或过长，请完整粘贴浏览器地址栏里的 URL。");
  }
  let callback: URL;
  try {
    callback = new URL(trimmed);
  } catch {
    throw new Error("请粘贴完整的 http://127.0.0.1:... 回跳地址。");
  }
  const expected = new URL(pending.redirectUri);
  if (
    callback.protocol !== "http:" ||
    callback.hostname !== "127.0.0.1" ||
    callback.origin !== expected.origin ||
    callback.pathname !== expected.pathname ||
    callback.username !== "" ||
    callback.password !== "" ||
    callback.hash !== ""
  ) {
    throw new Error("该回跳链接不属于当前这次登录流程，请重新发起登录。");
  }
  const states = callback.searchParams.getAll("state");
  if (states.length !== 1 || states[0] !== pending.state) {
    throw new Error("回跳链接的 state 不匹配当前登录会话，请勿复用旧链接。");
  }
  const codes = callback.searchParams.getAll("code");
  const errors = callback.searchParams.getAll("error");
  const hasSingleCode = codes.length === 1 && Boolean(codes[0]) && errors.length === 0;
  const hasSingleError = errors.length === 1 && Boolean(errors[0]) && codes.length === 0;
  if (!hasSingleCode && !hasSingleError) {
    throw new Error("回跳链接必须包含单个 Google 登录授权码或错误参数。");
  }
  const issuers = callback.searchParams.getAll("iss");
  if (issuers.length > 1 || (issuers.length === 1 && issuers[0] !== "https://accounts.google.com")) {
    throw new Error("回跳链接的签发方不是 accounts.google.com。");
  }
  return callback;
}

/** 将校验通过的回跳 URL 原样回放到本机 ACP 进程监听的 127.0.0.1 端口。 */
export function forwardAntigravityCallback(callback: URL): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    let settled = false;
    const finish = (err?: Error) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (err) reject(err);
      else resolve();
    };

    const req = http.request(
      {
        protocol: "http:",
        hostname: callback.hostname,
        port: callback.port,
        path: `${callback.pathname}${callback.search}`,
        method: "GET",
        agent: false,
      },
      (res) => {
        res.on("error", () => finish(new Error("无法投递登录回调，请重新发起登录。")));
        res.on("end", () => {
          const code = res.statusCode ?? 0;
          if (code >= 200 && code < 300) finish();
          else finish(new Error(`本地登录监听器拒绝了回调 (HTTP ${code})，请重新发起登录。`));
        });
        res.resume();
      },
    );

    const timer = setTimeout(() => {
      req.destroy();
      finish(new Error("投递登录回调超时，请重新发起登录。"));
    }, CALLBACK_FORWARD_TIMEOUT_MS);
    timer.unref();

    req.on("error", () => finish(new Error("无法连接本地登录监听器，请重新发起登录。")));
    req.end();
  });
}

export interface AntigravityManagedAuthOptions {
  readonly runtimeService: AntigravityManagedRuntimeService;
  readonly cwd: string;
  readonly onBeforeAuthOrLogout?: () => Promise<void> | void;
  readonly onAuthenticated?: () => void;
  readonly onSignedOut?: () => void;
  /** 测试可注入自定义回调转发器。 */
  readonly forwardCallbackImpl?: (callback: URL) => Promise<void>;
}

interface ActiveAuthFlow {
  readonly flowId: string;
  readonly authMethod: AntigravityAuthMethod;
  readonly usesBrowser: boolean;
  readonly expiresAt: string;
  readonly proc: AgyAcpProcess;
  readonly timer: NodeJS.Timeout;
  pendingUrl: ParsedAuthorizationUrl | null;
  callbackSent: boolean;
  cancelled: boolean;
}

export class AntigravityManagedAuthService {
  private readonly runtimeService: AntigravityManagedRuntimeService;
  private readonly cwd: string;
  private readonly onBeforeAuthOrLogout?: () => Promise<void> | void;
  private readonly onAuthenticated?: () => void;
  private readonly onSignedOut?: () => void;
  private readonly forwardCallbackImpl: (callback: URL) => Promise<void>;

  private activeFlow: ActiveAuthFlow | null = null;
  private status: AntigravityAuthStatusSnapshot;

  constructor(options: AntigravityManagedAuthOptions) {
    this.runtimeService = options.runtimeService;
    this.cwd = options.cwd;
    this.onBeforeAuthOrLogout = options.onBeforeAuthOrLogout;
    this.onAuthenticated = options.onAuthenticated;
    this.onSignedOut = options.onSignedOut;
    this.forwardCallbackImpl = options.forwardCallbackImpl ?? forwardAntigravityCallback;

    const cfg = this.runtimeService.getConfig();
    const signedIn = this.runtimeService.hasSavedCredentials();
    this.status = {
      phase: signedIn ? "authenticated" : "idle",
      flowId: null,
      authMethod: cfg.authMethod,
      usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
      signedIn,
      authorizationUrl: null,
      expiresAt: null,
      message: null,
    };
  }

  getStatus(): AntigravityAuthStatusSnapshot {
    const cfg = this.runtimeService.getConfig();
    const signedIn = this.runtimeService.hasSavedCredentials();
    if (!this.activeFlow) {
      return {
        ...this.status,
        authMethod: cfg.authMethod,
        usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
        signedIn,
        phase:
          this.status.phase === "error"
            ? "error"
            : signedIn
              ? "authenticated"
              : "idle",
      };
    }
    return { ...this.status, signedIn };
  }

  /** 启动单实例 ACP 认证流程；浏览器 OAuth 返回 waiting/starting，API Key 同步校验完成。 */
  async startAuth(): Promise<AntigravityAuthStatusSnapshot> {
    if (this.activeFlow) {
      return this.getStatus();
    }

    const config = this.runtimeService.getConfig();
    const issue = validateAntigravityAuthConfig(config, this.runtimeService.getApiKey());
    if (issue) {
      throw new Error(issue);
    }

    await this.onBeforeAuthOrLogout?.();

    const spec = this.runtimeService.prepareSpawnSpec(this.cwd);
    const usesBrowser = antigravityAuthUsesBrowser(spec.authMethod);
    const flowId = crypto.randomUUID();
    const expiresAt = new Date(Date.now() + AUTH_FLOW_TIMEOUT_MS).toISOString();

    let resolveAuthUrl!: (url: string) => void;
    const authUrlPromise = new Promise<string>((resolve) => {
      resolveAuthUrl = resolve;
    });

    const proc = new AgyAcpProcess({
      bin: spec.bin,
      cwd: this.cwd,
      args: spec.args,
      rawEnv: spec.env,
      onAuthorizationUrl: (rawUrl) => {
        if (!this.activeFlow || this.activeFlow.flowId !== flowId) return;
        try {
          const parsed = parseAntigravityAuthorizationUrl(rawUrl);
          this.activeFlow.pendingUrl = parsed;
          this.status = {
            phase: "waiting",
            flowId,
            authMethod: spec.authMethod,
            usesBrowser,
            signedIn: false,
            authorizationUrl: parsed.authorizationUrl,
            expiresAt,
            message: "请在浏览器完成 Google 登录后，将最终跳转的 127.0.0.1 链接粘贴回来。",
          };
          resolveAuthUrl(parsed.authorizationUrl);
        } catch (err) {
          this.failFlow(flowId, err instanceof Error ? err.message : String(err));
        }
      },
    });

    const timer = setTimeout(() => {
      this.failFlow(flowId, "登录超时（超过 5 分钟），请重新发起登录。");
    }, AUTH_FLOW_TIMEOUT_MS);
    timer.unref();

    const flow: ActiveAuthFlow = {
      flowId,
      authMethod: spec.authMethod,
      usesBrowser,
      expiresAt,
      proc,
      timer,
      pendingUrl: null,
      callbackSent: false,
      cancelled: false,
    };
    this.activeFlow = flow;
    this.status = {
      phase: "starting",
      flowId,
      authMethod: spec.authMethod,
      usesBrowser,
      signedIn: false,
      authorizationUrl: null,
      expiresAt,
      message: usesBrowser ? "正在启动 Antigravity 托管运行时并获取登录链接..." : "正在验证凭据...",
    };

    const runtime = new AcpSessionRuntime(proc, {
      clientInfo:
        spec.version && spec.version.startsWith("1.4.")
          ? { name: "zed", version: "0.0.0" }
          : { name: "keycode", title: "KeyCode", version: "0.9.60" },
      clientCapabilities: {
        fs: { readTextFile: false, writeTextFile: false },
        terminal: false,
      },
    });

    const authPromise = (async () => {
      await runtime.initialize();
      await runtime.authenticate(spec.authMethod, AUTH_FLOW_TIMEOUT_MS);
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.status = {
        ...this.status,
        phase: "verifying",
        message: "正在确认账号权限与模型目录...",
      };
      const opened = await runtime.createSession({ cwd: this.cwd, mcpServers: [] });
      await runtime.close(opened.sessionId);
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.completeFlow(flowId, spec.authMethod, usesBrowser);
    })().catch((err: unknown) => {
      if (flow.cancelled || this.activeFlow !== flow) return;
      const raw = err instanceof Error ? err.message : String(err);
      const friendly = /SUBSCRIPTION_REQUIRED/i.test(raw)
        ? "该 Google 账号缺少可用的 Antigravity 订阅资格 (SUBSCRIPTION_REQUIRED)。"
        : /access_denied|cancelled/i.test(raw)
          ? "Google 登录被取消或未授权，请重新发起登录。"
          : raw;
      this.failFlow(flowId, friendly);
    });

    if (usesBrowser) {
      // 最多短等 8s 拿 OAuth URL，拿到立刻返回给手机端；若本机已有缓存 token 直接完成也立刻返回。
      await Promise.race([
        authUrlPromise,
        authPromise,
        new Promise<void>((r) => {
          const t = setTimeout(r, 8_000);
          t.unref();
        }),
      ]);
      return this.getStatus();
    }

    // 非浏览器模式（API Key / Vertex AI）直接等验证结束
    await authPromise;
    return this.getStatus();
  }

  /** 提交异地设备复制的回跳 URL 并转发给本机 ACP OAuth 监听器。 */
  async submitCallback(flowId: string | undefined, callbackUrl: string): Promise<AntigravityAuthStatusSnapshot> {
    const flow = this.activeFlow;
    if (!flow || !flow.pendingUrl) {
      throw new Error("当前没有等待回跳链接的登录流程，请先发起登录。");
    }
    if (flowId && flow.flowId !== flowId) {
      throw new Error("登录流程已过期或不匹配，请重新发起登录。");
    }
    if (flow.callbackSent) {
      return this.getStatus();
    }

    const validated = validateAntigravityCallbackUrl(flow.pendingUrl, callbackUrl);
    flow.callbackSent = true;
    this.status = {
      ...this.status,
      phase: "verifying",
      message: "正在提交授权回调并确认账号...",
    };

    try {
      await this.forwardCallbackImpl(validated);
    } catch (err) {
      flow.callbackSent = false;
      const detail = err instanceof Error ? err.message : String(err);
      this.status = {
        ...this.status,
        phase: "waiting",
        message: detail,
      };
      throw err;
    }

    return this.getStatus();
  }

  cancelAuth(): AntigravityAuthStatusSnapshot {
    const flow = this.activeFlow;
    if (flow) {
      flow.cancelled = true;
      clearTimeout(flow.timer);
      flow.proc.kill();
      this.activeFlow = null;
    }
    const cfg = this.runtimeService.getConfig();
    const signedIn = this.runtimeService.hasSavedCredentials();
    this.status = {
      phase: signedIn ? "authenticated" : "idle",
      flowId: null,
      authMethod: cfg.authMethod,
      usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
      signedIn,
      authorizationUrl: null,
      expiresAt: null,
      message: flow ? "已取消登录" : null,
    };
    return this.getStatus();
  }

  async logout(): Promise<AntigravityAuthStatusSnapshot> {
    this.cancelAuth();
    await this.onBeforeAuthOrLogout?.();
    this.runtimeService.clearCredentials();
    this.onSignedOut?.();
    const cfg = this.runtimeService.getConfig();
    this.status = {
      phase: "idle",
      flowId: null,
      authMethod: cfg.authMethod,
      usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
      signedIn: false,
      authorizationUrl: null,
      expiresAt: null,
      message: "已退出 Antigravity 登录",
    };
    return this.getStatus();
  }

  private completeFlow(flowId: string, authMethod: AntigravityAuthMethod, usesBrowser: boolean): void {
    const flow = this.activeFlow;
    if (!flow || flow.flowId !== flowId) return;
    clearTimeout(flow.timer);
    flow.proc.kill();
    this.activeFlow = null;
    this.status = {
      phase: "authenticated",
      flowId: null,
      authMethod,
      usesBrowser,
      signedIn: true,
      authorizationUrl: null,
      expiresAt: null,
      message: "Antigravity 登录成功",
    };
    this.onAuthenticated?.();
  }

  private failFlow(flowId: string, message: string): void {
    const flow = this.activeFlow;
    if (!flow || flow.flowId !== flowId) return;
    clearTimeout(flow.timer);
    flow.proc.kill();
    this.activeFlow = null;
    this.status = {
      phase: "error",
      flowId: null,
      authMethod: flow.authMethod,
      usesBrowser: flow.usesBrowser,
      signedIn: this.runtimeService.hasSavedCredentials(),
      authorizationUrl: null,
      expiresAt: null,
      message,
    };
  }
}
