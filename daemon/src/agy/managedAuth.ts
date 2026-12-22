import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";

import { AcpSessionRuntime } from "../acp/runtime.ts";
import { compareVersions } from "../update.ts";
import { terminateProcessTree } from "../processTree.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import { AgyAcpProcess } from "./AgyAcpProcess.ts";
import {
  antigravityAuthUsesBrowser,
  type AntigravityAuthMethod,
  type AntigravityManagedRuntimeService,
  type AntigravitySpawnSpec,
  resolveEffectiveAgyAuthMethod,
  validateAntigravityAuthConfig,
} from "./managedRuntime.ts";

/**
 * 单实例 Antigravity ACP 认证服务（对齐上游 T3 Code 2026-12 `AntigravityAuth.ts` + `antigravityAuthSupport.ts`）。
 *
 * 支持三种认证路径：
 * 1. `1.5.x` 单二进制 `oauth-personal`（Code 流）：
 *    拉起 `antigravity acp --gemini-dir <profile> --app-data-dir antigravity-acp --login`，
 *    捕获 `https://accounts.google.com/o/oauth2/auth?...&redirect_uri=https://antigravity.google/oauth-callback`，
 *    手机浏览器登录后直接复制授权码或完整页面 URL 提交给 `submitCallback`，写回 stdin 落盘独立 token 文件后再做 ACP 校验；
 * 2. `oauth-business` / 旧版 `.par`（Loopback 流）：
 *    拉起 ACP 进程 → `initialize` → `authenticate`，捕获 `http://127.0.0.1:<port>/` 回调并在 `submitCallback` 转发给本机监听器；
 * 3. `gemini-api-key` / `agent-platform`：
 *    直接 `initialize` → `authenticate` → `session/new` 验证凭据可用性，无需浏览器。
 */

const AUTH_FLOW_TIMEOUT_MS = 300_000;
const CALLBACK_FORWARD_TIMEOUT_MS = 10_000;
const MAX_URL_LENGTH = 16_384;
const ANTIGRAVITY_CODE_REDIRECT_URI = "https://antigravity.google/oauth-callback";

export type AntigravityOAuthKind = "loopback" | "code";

export interface ParsedAuthorizationUrl {
  readonly kind: AntigravityOAuthKind;
  readonly authorizationUrl: string;
  readonly redirectUri: string;
  readonly state: string;
}

export interface AntigravityAuthStatusSnapshot {
  readonly phase: "idle" | "starting" | "waiting" | "verifying" | "authenticated" | "error";
  readonly flowId: string | null;
  readonly authMethod: AntigravityAuthMethod;
  readonly usesBrowser: boolean;
  /** `"code"` 表示 1.5.x `--login`（可贴授权码或完整回调 URL）；`"loopback"` 表示 `127.0.0.1` 回跳。 */
  readonly authMode?: AntigravityOAuthKind | null;
  readonly signedIn: boolean;
  readonly authorizationUrl: string | null;
  readonly expiresAt: string | null;
  readonly message: string | null;
}

/** 严格校验 Antigravity 吐出的 Google OAuth 授权链接（兼容 loopback 与 1.5.x `--login` code 流）。 */
export function parseAntigravityAuthorizationUrl(
  raw: string,
  expectedKind?: AntigravityOAuthKind,
): ParsedAuthorizationUrl {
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
    !redirectUri
  ) {
    throw new Error("Antigravity 返回的 Google 登录链接未通过安全校验。");
  }

  // 1.5.x `--login` code 流：pathname=/o/oauth2/auth, redirect_uri=https://antigravity.google/oauth-callback
  if (
    (expectedKind === undefined || expectedKind === "code") &&
    (url.pathname === "/o/oauth2/auth" || url.pathname === "/o/oauth2/v2/auth") &&
    redirectUri === ANTIGRAVITY_CODE_REDIRECT_URI
  ) {
    return {
      kind: "code",
      authorizationUrl: trimmed,
      redirectUri,
      state,
    };
  }

  // Loopback 流：pathname=/o/oauth2/v2/auth, redirect_uri=http://127.0.0.1:<1024..65535>/
  const redirectMatch = /^http:\/\/127\.0\.0\.1:([1-9][0-9]{0,4})\/$/.exec(redirectUri);
  const redirectPort = redirectMatch ? Number(redirectMatch[1]) : 0;
  if (
    (expectedKind === undefined || expectedKind === "loopback") &&
    url.pathname === "/o/oauth2/v2/auth" &&
    redirectMatch &&
    redirectPort >= 1_024 &&
    redirectPort <= 65_535
  ) {
    return {
      kind: "loopback",
      authorizationUrl: trimmed,
      redirectUri,
      state,
    };
  }

  throw new Error("Antigravity 返回的 Google 登录链接未通过安全校验。");
}

/** 校验 `1.5.x --login` 模式下用户粘贴的授权码或 `antigravity.google/oauth-callback` 完整 URL。 */
export function validateAntigravityLoginCodeResponse(
  pending: Pick<ParsedAuthorizationUrl, "redirectUri" | "state">,
  rawInput: string,
): string {
  const value = rawInput.trim();
  if (!value) {
    throw new Error("请粘贴 Google 页面显示的授权码，或粘贴完整回跳 URL。");
  }
  if (/^[\w./~-]{1,2048}$/.test(value)) {
    return value;
  }
  if (value.length > MAX_URL_LENGTH || /\s/.test(value)) {
    throw new Error("授权码或回跳链接格式无效，请勿包含换行或多余空格。");
  }
  let url: URL;
  try {
    url = new URL(value);
  } catch {
    throw new Error("请粘贴有效的授权码或完整 https://antigravity.google/oauth-callback?... 链接。");
  }
  if (
    `${url.origin}${url.pathname}` !== pending.redirectUri ||
    url.username !== "" ||
    url.password !== "" ||
    url.searchParams.getAll("state").length !== 1 ||
    url.searchParams.get("state") !== pending.state ||
    url.searchParams.getAll("code").length !== 1 ||
    !url.searchParams.get("code")
  ) {
    throw new Error("该回跳链接不属于当前登录流程或缺少授权码，请重新复制。");
  }
  return value;
}

/** 校验用户从异地设备粘贴回来的 `127.0.0.1` 回跳 URL 是否属于当前正在等待的登录会话。 */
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

interface TokenBackupEntry {
  readonly originalPath: string;
  readonly backupPath: string;
}

interface ActiveAuthFlow {
  readonly flowId: string;
  readonly authMethod: AntigravityAuthMethod;
  readonly usesBrowser: boolean;
  readonly authMode: AntigravityOAuthKind | null;
  readonly expiresAt: string;
  readonly timer: NodeJS.Timeout;
  readonly tokenBackups: readonly TokenBackupEntry[];
  readonly processTempDir: string | null;
  readonly setupCwd: string;
  readonly stopProcess: () => void;
  submitCode?: (value: string) => void;
  probeSessionId: string | null;
  pendingUrl: ParsedAuthorizationUrl | null;
  callbackSent: boolean;
  cancelled: boolean;
}

const GOOGLE_AUTH_URL_IN_TEXT_RE = /https:\/\/accounts\.google\.com\/o\/oauth2\/(?:v2\/)?auth\?[^\s"'<>]+/;

export class AntigravityManagedAuthService {
  private readonly runtimeService: AntigravityManagedRuntimeService;
  private readonly cwd: string;
  private readonly onBeforeAuthOrLogout?: () => Promise<void> | void;
  private readonly onAuthenticated?: () => void;
  private readonly onSignedOut?: () => void;
  private readonly forwardCallbackImpl: (callback: URL) => Promise<void>;

  private activeFlow: ActiveAuthFlow | null = null;
  private startingPromise: Promise<AntigravityAuthStatusSnapshot> | null = null;
  private startEpoch = 0;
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
      authMode: null,
      signedIn,
      authorizationUrl: null,
      expiresAt: null,
      message: null,
    };
  }

  getStatus(): AntigravityAuthStatusSnapshot {
    const cfg = this.runtimeService.getConfig();
    const hasSaved = this.runtimeService.hasSavedCredentials();
    if (!this.activeFlow) {
      // 运行期已明确判定 token 失效（markAuthRequired）时，不被磁盘上尚未删除的过期文件反向覆盖为 signedIn=true
      const signedIn =
        this.status.phase === "error" && this.status.signedIn === false ? false : hasSaved;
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
    return { ...this.status, signedIn: hasSaved };
  }

  /** 启动单实例 ACP 认证流程；并发调用共享同一次启动，避免孤儿进程泄漏。 */
  startAuth(options?: { readonly forceRelogin?: boolean }): Promise<AntigravityAuthStatusSnapshot> {
    if (this.startingPromise) {
      return this.startingPromise;
    }
    if (this.activeFlow) {
      return Promise.resolve(this.getStatus());
    }
    const epoch = ++this.startEpoch;
    const task = this.startAuthInternal(epoch, options?.forceRelogin === true).finally(() => {
      if (this.startingPromise === task) {
        this.startingPromise = null;
      }
    });
    this.startingPromise = task;
    return task;
  }

  private backupExistingTokens(flowId: string): TokenBackupEntry[] {
    const backups: TokenBackupEntry[] = [];
    for (const originalPath of this.runtimeService.tokenPaths) {
      if (!fs.existsSync(originalPath)) continue;
      const backupPath = `${originalPath}.bak-${flowId}`;
      try {
        fs.renameSync(originalPath, backupPath);
        backups.push({ originalPath, backupPath });
      } catch {
        /* ignore */
      }
    }
    return backups;
  }

  private async startAuthInternal(
    epoch: number,
    forceRelogin: boolean,
  ): Promise<AntigravityAuthStatusSnapshot> {
    const config = this.runtimeService.getConfig();
    const issue = validateAntigravityAuthConfig(config, this.runtimeService.getApiKey());
    if (issue) {
      throw new Error(issue);
    }

    await this.onBeforeAuthOrLogout?.();
    if (epoch !== this.startEpoch) {
      return this.getStatus();
    }

    const spec = this.runtimeService.prepareSpawnSpec(this.cwd);
    const setupCwd = fs.mkdtempSync(path.join(this.runtimeService.tempDir, "auth-cwd-"));
    const usesBrowser = antigravityAuthUsesBrowser(spec.authMethod);
    const flowId = crypto.randomUUID();
    const expiresAt = new Date(Date.now() + AUTH_FLOW_TIMEOUT_MS).toISOString();

    const tokenBackups = forceRelogin && usesBrowser ? this.backupExistingTokens(flowId) : [];

    try {
      // 1.5.x 单二进制 `oauth-personal` / `oauth-business` 均走 `--login` 授权码流（避免不可达的 127.0.0.1 回调）
      if (spec.isCli && (spec.authMethod === "oauth-personal" || spec.authMethod === "oauth-business")) {
        return await this.startCliCodeLoginFlow(spec, setupCwd, flowId, expiresAt, tokenBackups);
      }

      return await this.startAcpAuthenticateFlow(spec, setupCwd, flowId, expiresAt, usesBrowser, tokenBackups);
    } catch (err) {
      if (!this.activeFlow || this.activeFlow.flowId !== flowId) {
        this.restoreTokenBackups(tokenBackups);
        this.runtimeService.removeProcessTempDir(setupCwd);
        this.runtimeService.removeProcessTempDir(spec.processTempDir);
      }
      throw err;
    }
  }

  /** `1.5.x` 单二进制 Google 个人号登录：`antigravity acp --gemini-dir <profile> --app-data-dir antigravity-acp --login`。 */
  private async startCliCodeLoginFlow(
    spec: AntigravitySpawnSpec,
    setupCwd: string,
    flowId: string,
    expiresAt: string,
    tokenBackups: readonly TokenBackupEntry[],
  ): Promise<AntigravityAuthStatusSnapshot> {
    let resolveAuthUrl!: (url: string) => void;
    const authUrlPromise = new Promise<string>((resolve) => {
      resolveAuthUrl = resolve;
    });

    const loginArgs = [...spec.args, "--login"];
    const detached = process.platform !== "win32";
    const prepared = prepareCommandForSpawn(spec.bin, loginArgs, { env: spec.env });
    const child = spawn(prepared.command, prepared.args, {
      cwd: setupCwd,
      env: spec.env,
      detached,
      stdio: ["pipe", "pipe", "pipe"],
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    }) as ChildProcessWithoutNullStreams;
    // 防止登录子进程提前退出时写入 stdin 触发未捕获 EPIPE 导致守护进程崩溃
    child.stdin.on("error", () => {});

    let verifyProc: AgyAcpProcess | null = null;
    const stopAll = () => {
      try {
        terminateProcessTree(child.pid, { detached, graceMs: 1_000 });
      } catch {
        /* ignore */
      }
      verifyProc?.kill();
    };

    const timer = setTimeout(() => {
      this.failFlow(flowId, "登录超时（超过 5 分钟），请重新发起登录。");
    }, AUTH_FLOW_TIMEOUT_MS);
    timer.unref();

    const flow: ActiveAuthFlow = {
      flowId,
      authMethod: spec.authMethod,
      usesBrowser: true,
      authMode: "code",
      expiresAt,
      timer,
      tokenBackups,
      processTempDir: spec.processTempDir,
      setupCwd,
      stopProcess: stopAll,
      submitCode: (value: string) => {
        if (child.stdin.destroyed || !child.stdin.writable) {
          throw new Error("Antigravity 登录进程已关闭，请重新发起登录。");
        }
        child.stdin.write(`${value}\n`, (err) => {
          if (err && !flow.cancelled && this.activeFlow === flow) {
            this.failFlow(flowId, `提交授权码失败: ${err.message}`);
          }
        });
      },
      probeSessionId: null,
      pendingUrl: null,
      callbackSent: false,
      cancelled: false,
    };
    this.activeFlow = flow;
    this.status = {
      phase: "starting",
      flowId,
      authMethod: spec.authMethod,
      usesBrowser: true,
      authMode: "code",
      signedIn: false,
      authorizationUrl: null,
      expiresAt,
      message: "正在向 Antigravity 请求 Google 登录链接...",
    };

    // stdout/stderr 各自按行缓冲，避免长 OAuth URL 跨 chunk 被提前截断误判
    const tailLines: string[] = [];
    const processCompleteLine = (line: string) => {
      if (flow.cancelled || this.activeFlow !== flow) return;
      const trimmed = line.trim();
      if (trimmed) {
        tailLines.push(trimmed);
        if (tailLines.length > 20) tailLines.shift();
      }
      if (flow.pendingUrl) return;
      const match = GOOGLE_AUTH_URL_IN_TEXT_RE.exec(line);
      if (!match?.[0]) return;
      try {
        const parsed = parseAntigravityAuthorizationUrl(match[0], "code");
        flow.pendingUrl = parsed;
        this.status = {
          phase: "waiting",
          flowId,
          authMethod: spec.authMethod,
          usesBrowser: true,
          authMode: "code",
          signedIn: false,
          authorizationUrl: parsed.authorizationUrl,
          expiresAt,
          message: "请在浏览器完成 Google 登录，然后将页面显示的授权码（或完整链接）粘贴回来。",
        };
        resolveAuthUrl(parsed.authorizationUrl);
      } catch (err) {
        this.failFlow(flowId, err instanceof Error ? err.message : String(err));
      }
    };

    const attachLineReader = (stream: NodeJS.ReadableStream) => {
      let pending = "";
      stream.setEncoding("utf8");
      stream.on("data", (chunk: string) => {
        pending += chunk;
        if (pending.length > 32_768) pending = pending.slice(-16_384);
        const lines = pending.split(/\r?\n/);
        pending = lines.pop() ?? "";
        for (const line of lines) {
          processCompleteLine(line);
        }
      });
      stream.on("end", () => {
        if (pending) {
          const rest = pending;
          pending = "";
          processCompleteLine(rest);
        }
      });
    };
    attachLineReader(child.stdout);
    attachLineReader(child.stderr);

    const loginDone = new Promise<void>((resolve, reject) => {
      child.on("error", (err) => reject(new Error(`启动 Antigravity 登录进程失败: ${err.message}`)));
      child.on("exit", (code, signal) => {
        if (code === 0) {
          resolve();
        } else {
          const tail = tailLines.slice(-3).join(" ").trim();
          reject(new Error(tail || `Antigravity 登录进程异常退出 (code=${code ?? "-"} signal=${signal ?? "-"})`));
        }
      });
    });

    const flowPromise = (async () => {
      await loginDone;
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.status = {
        ...this.status,
        phase: "verifying",
        message: "正在确认账号权限与模型目录...",
      };
      // 登录落盘后用短生命周期 ACP 会话校验账号可用性
      verifyProc = new AgyAcpProcess({
        bin: spec.bin,
        cwd: setupCwd,
        args: spec.args,
        rawEnv: spec.env,
      });
      const runtime = new AcpSessionRuntime(verifyProc, {
        clientInfo: { name: "apsis", title: "Apsis", version: "0.9.60" },
        clientCapabilities: {
          fs: { readTextFile: false, writeTextFile: false },
          terminal: false,
        },
      });
      await runtime.initialize();
      const opened = await runtime.createSession({ cwd: setupCwd, mcpServers: [] });
      flow.probeSessionId = opened.sessionId;
      await runtime.close(opened.sessionId);
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.completeFlow(flowId, spec.authMethod, true);
    })().catch((err: unknown) => {
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.failFlow(flowId, formatAuthError(err));
    });

    await Promise.race([
      authUrlPromise,
      flowPromise,
      new Promise<void>((r) => {
        const t = setTimeout(r, 8_000);
        t.unref();
      }),
    ]);
    return this.getStatus();
  }

  /** ACP 原生 `authenticate` 认证流（适用于 API Key、Vertex AI、Enterprise 及旧版 `.par` loopback OAuth）。 */
  private async startAcpAuthenticateFlow(
    spec: AntigravitySpawnSpec,
    setupCwd: string,
    flowId: string,
    expiresAt: string,
    usesBrowser: boolean,
    tokenBackups: readonly TokenBackupEntry[],
  ): Promise<AntigravityAuthStatusSnapshot> {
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
          const parsed = parseAntigravityAuthorizationUrl(rawUrl, "loopback");
          this.activeFlow.pendingUrl = parsed;
          this.status = {
            phase: "waiting",
            flowId,
            authMethod: spec.authMethod,
            usesBrowser,
            authMode: "loopback",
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
      authMode: usesBrowser ? "loopback" : null,
      expiresAt,
      timer,
      tokenBackups,
      processTempDir: spec.processTempDir,
      setupCwd,
      stopProcess: () => proc.kill(),
      probeSessionId: null,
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
      authMode: flow.authMode,
      signedIn: false,
      authorizationUrl: null,
      expiresAt,
      message: usesBrowser ? "正在启动 Antigravity 托管运行时并获取登录链接..." : "正在验证凭据...",
    };

    const runtime = new AcpSessionRuntime(proc, {
      clientInfo:
        !spec.version || compareVersions(spec.version, "1.5.1") < 0
          ? { name: "zed", version: "0.0.0" }
          : { name: "apsis", title: "Apsis", version: "0.9.60" },
      clientCapabilities: {
        fs: { readTextFile: false, writeTextFile: false },
        terminal: false,
      },
    });

    const authPromise = (async () => {
      await runtime.initialize();
      const effectiveAuthMethod = resolveEffectiveAgyAuthMethod(
        spec.authMethod,
        runtime.initializeResult,
      );
      await runtime.authenticate(effectiveAuthMethod, AUTH_FLOW_TIMEOUT_MS);
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.status = {
        ...this.status,
        phase: "verifying",
        message: "正在确认账号权限与模型目录...",
      };
      const opened = await runtime.createSession({ cwd: setupCwd, mcpServers: [] });
      flow.probeSessionId = opened.sessionId;
      await runtime.close(opened.sessionId);
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.completeFlow(flowId, effectiveAuthMethod, usesBrowser);
    })().catch((err: unknown) => {
      if (flow.cancelled || this.activeFlow !== flow) return;
      this.failFlow(flowId, formatAuthError(err));
    });

    if (usesBrowser) {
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

    await authPromise;
    return this.getStatus();
  }

  /** 提交异地设备复制的授权码或回跳 URL（自动区分 `1.5.x --login` 授权码流与 `127.0.0.1` 回跳流）。 */
  async submitCallback(flowId: string | undefined, callbackUrl: string): Promise<AntigravityAuthStatusSnapshot> {
    const flow = this.activeFlow;
    if (!flow || !flow.pendingUrl) {
      throw new Error("当前没有等待回跳链接或授权码的登录流程，请先发起登录。");
    }
    if (flowId && flow.flowId !== flowId) {
      throw new Error("登录流程已过期或不匹配，请重新发起登录。");
    }
    if (flow.callbackSent) {
      return this.getStatus();
    }

    if (flow.pendingUrl.kind === "code" && flow.submitCode) {
      const validated = validateAntigravityLoginCodeResponse(flow.pendingUrl, callbackUrl);
      flow.callbackSent = true;
      this.status = {
        ...this.status,
        phase: "verifying",
        message: "正在提交授权码并确认账号...",
      };
      try {
        flow.submitCode(validated);
      } catch (err) {
        flow.callbackSent = false;
        const detail = err instanceof Error ? err.message : String(err);
        this.status = { ...this.status, phase: "waiting", message: detail };
        throw err;
      }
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
    this.startEpoch += 1;
    const flow = this.activeFlow;
    if (flow) {
      flow.cancelled = true;
      clearTimeout(flow.timer);
      flow.stopProcess();
      this.restoreTokenBackups(flow.tokenBackups);
      this.cleanupFlowArtifacts(flow);
      this.activeFlow = null;
    }
    const cfg = this.runtimeService.getConfig();
    const signedIn = this.runtimeService.hasSavedCredentials();
    this.status = {
      phase: signedIn ? "authenticated" : "idle",
      flowId: null,
      authMethod: cfg.authMethod,
      usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
      authMode: null,
      signedIn,
      authorizationUrl: null,
      expiresAt: null,
      message: flow ? "已取消登录" : null,
    };
    return this.getStatus();
  }

  /** 运行会话中检测到 token 过期/需要重新登录时，联动更新认证状态供端上提示。 */
  markAuthRequired(message: string): void {
    if (this.activeFlow) return;
    const cfg = this.runtimeService.getConfig();
    this.status = {
      phase: "error",
      flowId: null,
      authMethod: cfg.authMethod,
      usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
      authMode: null,
      signedIn: false,
      authorizationUrl: null,
      expiresAt: null,
      message: message.trim() || "Antigravity 登录凭据已失效，请重新登录。",
    };
  }

  async logout(): Promise<AntigravityAuthStatusSnapshot> {
    this.cancelAuth();
    await this.onBeforeAuthOrLogout?.();
    // 对齐 T3 Code：若已安装运行时且仍在登录态，尽力通知对端执行 ACP `logout` 撤销服务端/本机凭据，失败静默兜底清本地文件。
    if (this.runtimeService.hasSavedCredentials() && this.runtimeService.resolveInstallation()) {
      await this.tryAcpLogout();
    }
    this.runtimeService.clearCredentials();
    this.onSignedOut?.();
    const cfg = this.runtimeService.getConfig();
    this.status = {
      phase: "idle",
      flowId: null,
      authMethod: cfg.authMethod,
      usesBrowser: antigravityAuthUsesBrowser(cfg.authMethod),
      authMode: null,
      signedIn: false,
      authorizationUrl: null,
      expiresAt: null,
      message: "已退出 Antigravity 登录",
    };
    return this.getStatus();
  }

  private async tryAcpLogout(): Promise<void> {
    let spec: AntigravitySpawnSpec | null = null;
    let logoutCwd: string | null = null;
    let proc: AgyAcpProcess | null = null;
    try {
      logoutCwd = fs.mkdtempSync(path.join(this.runtimeService.tempDir, "logout-cwd-"));
      spec = this.runtimeService.prepareSpawnSpec(logoutCwd);
      proc = new AgyAcpProcess({
        bin: spec.bin,
        cwd: logoutCwd,
        args: spec.args,
        rawEnv: spec.env,
      });
      const runtime = new AcpSessionRuntime(proc, {
        clientInfo:
          !spec.version || compareVersions(spec.version, "1.5.1") < 0
            ? { name: "zed", version: "0.0.0" }
            : { name: "apsis", title: "Apsis", version: "0.9.60" },
        clientCapabilities: {
          fs: { readTextFile: false, writeTextFile: false },
          terminal: false,
        },
        initTimeoutMs: 5_000,
      });
      await runtime.initialize();
      await runtime.logout(4_000);
    } catch {
      /* best effort: 本地 clearCredentials 仍会彻底删除凭据文件 */
    } finally {
      proc?.kill();
      this.runtimeService.removeProcessTempDir(logoutCwd);
      this.runtimeService.removeProcessTempDir(spec?.processTempDir);
    }
  }

  private completeFlow(flowId: string, authMethod: AntigravityAuthMethod, usesBrowser: boolean): void {
    const flow = this.activeFlow;
    if (!flow || flow.flowId !== flowId) return;
    clearTimeout(flow.timer);
    flow.stopProcess();
    for (const entry of flow.tokenBackups) {
      fs.rmSync(entry.backupPath, { force: true });
    }
    this.cleanupFlowArtifacts(flow);
    this.activeFlow = null;
    this.status = {
      phase: "authenticated",
      flowId: null,
      authMethod,
      usesBrowser,
      authMode: null,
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
    flow.stopProcess();
    this.restoreTokenBackups(flow.tokenBackups);
    this.cleanupFlowArtifacts(flow);
    this.activeFlow = null;
    this.status = {
      phase: "error",
      flowId: null,
      authMethod: flow.authMethod,
      usesBrowser: flow.usesBrowser,
      authMode: null,
      signedIn: this.runtimeService.hasSavedCredentials(),
      authorizationUrl: null,
      expiresAt: null,
      message,
    };
  }

  private cleanupFlowArtifacts(flow: ActiveAuthFlow): void {
    this.runtimeService.removeDisposableSessionFiles(flow.probeSessionId, flow.setupCwd);
    this.runtimeService.removeProcessTempDir(flow.setupCwd);
    this.runtimeService.removeProcessTempDir(flow.processTempDir);
  }

  private restoreTokenBackups(backups: readonly TokenBackupEntry[]): void {
    for (const entry of backups) {
      try {
        if (fs.existsSync(entry.backupPath)) {
          // 无论失败的新登录是否已写出坏 token，回滚时都无条件覆盖还原旧账号备份
          if (process.platform === "win32") {
            fs.rmSync(entry.originalPath, { force: true });
          }
          fs.renameSync(entry.backupPath, entry.originalPath);
        }
      } catch {
        /* best effort */
      }
    }
  }
}

function formatAuthError(err: unknown): string {
  const raw = err instanceof Error ? err.message : String(err);
  if (/SUBSCRIPTION_REQUIRED/i.test(raw)) {
    return "该 Google 账号缺少可用的 Antigravity 订阅资格 (SUBSCRIPTION_REQUIRED)。";
  }
  if (/access_denied|cancelled/i.test(raw)) {
    return "Google 登录被取消或未授权，请重新发起登录。";
  }
  return raw;
}
