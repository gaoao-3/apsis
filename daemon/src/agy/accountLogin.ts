import { type ChildProcessWithoutNullStreams, spawn } from "node:child_process";

import { findAgyAccount, listAgyAccounts, type AgyAccount } from "./accounts.ts";
import type { AgyRuntimeSpec } from "./quota.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import { buildShadowEnv, prepareShadowHome } from "./shadowHome.ts";

/** `agy login --no-browser` 输出的登录地址前缀，官方文案见下。 */
const LOGIN_URL_LINE = /https:\/\/accounts\.google\.com\/\S+/;
/** 回调页也可能被整段贴回来（含 code 与 state），两种形式 agy 都接受。 */
const CALLBACK_URL_LINE = /^https:\/\/antigravity\.google\/oauth-callback\?\S+$/i;
/** 单次登录流程最长保留时间：超时自动取消，避免僵尸子进程。 */
const LOGIN_FLOW_TTL_MS = 10 * 60_000;
/** 等待用户把授权码贴回来的上限。 */
const LOGIN_SUBMIT_TIMEOUT_MS = 3 * 60_000;
/** 启动阶段等待 URL 出现/进程退出的上限。 */
const LOGIN_START_TIMEOUT_MS = 45_000;
const LOGOUT_TIMEOUT_MS = 30_000;
const LOGIN_STATUS_TIMEOUT_MS = 20_000;
const MAX_SUBMITTED_LENGTH = 8_192;

export interface AgyLoginFlowSnapshot {
  readonly accountId: string;
  readonly homePath: string;
  readonly url: string;
  readonly startedAt: string;
  readonly expiresAt: string;
}

export interface AgyLoginCompleted {
  readonly accountId: string;
  readonly account: AgyAccount;
}

interface LoginFlow {
  readonly accountId: string;
  readonly homePath: string;
  readonly child: ChildProcessWithoutNullStreams;
  readonly url: string;
  readonly startedAt: number;
  stdout: string;
  stderr: string;
  settled: boolean;
  timer: NodeJS.Timeout;
}

export interface AgyAccountLoginServiceOptions {
  /** 复用渠道配置解析出的 agy 运行时（二进制 + 额外 env）。 */
  readonly resolveRuntime: () => AgyRuntimeSpec;
  readonly accountsDir: string;
  readonly nowImpl?: () => number;
}

/**
 * 应用内 Antigravity 登录/登出。
 *
 * agy 自身已经提供了「打印 URL + 粘贴授权码」的无浏览器登录（`agy login --no-browser`），
 * 比在 ACP 上复刻 OAuth 回调拦截更稳：进程活着期间 URL 有效，用户把 Google 回调页给出的
 * 授权码（或整段回调 URL）贴回来即完成，凭据落在该账号的影子 HOME 里。
 * T3 Code 的「远端登录：粘贴临时码或完整 URL」走的就是同一个官方入口。
 */
export class AgyAccountLoginService {
  private readonly resolveRuntime: () => AgyRuntimeSpec;
  private readonly accountsDir: string;
  private readonly nowImpl: () => number;
  private readonly flows = new Map<string, LoginFlow>();

  constructor(options: AgyAccountLoginServiceOptions) {
    this.resolveRuntime = options.resolveRuntime;
    this.accountsDir = options.accountsDir;
    this.nowImpl = options.nowImpl ?? Date.now;
  }

  /** 进行中的登录流程（用于手机端刷新页面后恢复展示）。 */
  snapshot(accountId: string): AgyLoginFlowSnapshot | null {
    const flow = this.flows.get(accountId);
    if (!flow) return null;
    return {
      accountId: flow.accountId,
      homePath: flow.homePath,
      url: flow.url,
      startedAt: new Date(flow.startedAt).toISOString(),
      expiresAt: new Date(flow.startedAt + LOGIN_FLOW_TTL_MS).toISOString(),
    };
  }

  listPending(): readonly AgyLoginFlowSnapshot[] {
    return [...this.flows.keys()].map((id) => this.snapshot(id)).filter((s): s is AgyLoginFlowSnapshot => s !== null);
  }

  /** 启动一次登录：拉起 `agy login --no-browser` 并等到它打印出授权 URL。 */
  async start(accountId: string, homePath: string): Promise<AgyLoginFlowSnapshot> {
    this.cancel(accountId);
    prepareShadowHome(homePath, { extraEnv: this.resolveRuntime().env });
    const env = buildShadowEnv(homePath, { extraEnv: this.resolveRuntime().env });
    const prepared = prepareCommandForSpawn(this.resolveRuntime().binPath, ["login", "--no-browser"], { env });
    const child = spawn(prepared.command, prepared.args, {
      env,
      stdio: ["pipe", "pipe", "pipe"],
      windowsHide: prepared.windowsHide,
      ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
    }) as ChildProcessWithoutNullStreams;

    let stdout = "";
    let stderr = "";
    child.stdout.setEncoding("utf8");
    child.stderr.setEncoding("utf8");
    child.stdin.on("error", () => {});

    const url = await new Promise<string | null>((resolve) => {
      let done = false;
      const finish = (value: string | null): void => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        resolve(value);
      };
      const timer = setTimeout(() => finish(null), LOGIN_START_TIMEOUT_MS);
      const scan = (): void => {
        const match = LOGIN_URL_LINE.exec(stdout);
        if (match) finish(match[0].trim());
      };
      child.stdout.on("data", (chunk: string) => {
        stdout += chunk;
        scan();
      });
      child.stderr.on("data", (chunk: string) => {
        stderr += chunk;
        // 少数版本把 URL 写到 stderr
        scan();
      });
      child.on("exit", () => finish(null));
      child.on("error", () => finish(null));
    });

    if (!url) {
      child.kill();
      const detail = (stderr || stdout).trim().split("\n").slice(-3).join(" ");
      throw new Error(detail ? `agy 登录未能获取授权链接：${detail}` : "agy 登录未能获取授权链接");
    }

    const startedAt = this.nowImpl();
    const flow: LoginFlow = {
      accountId,
      homePath,
      child,
      url,
      startedAt,
      stdout,
      stderr,
      settled: false,
      timer: setTimeout(() => this.cancel(accountId), LOGIN_FLOW_TTL_MS),
    };
    // 采集后续输出，供 submit 时拼装错误信息。
    child.stdout.on("data", (chunk: string) => {
      flow.stdout += chunk;
    });
    child.stderr.on("data", (chunk: string) => {
      flow.stderr += chunk;
    });
    child.on("exit", () => {
      flow.settled = true;
    });
    this.flows.set(accountId, flow);
    return {
      accountId,
      homePath,
      url,
      startedAt: new Date(startedAt).toISOString(),
      expiresAt: new Date(startedAt + LOGIN_FLOW_TTL_MS).toISOString(),
    };
  }

  /** 把授权码（或整段回调 URL）交给 agy，等它落盘凭据。 */
  async submit(accountId: string, codeOrUrl: string): Promise<AgyLoginCompleted> {
    const flow = this.flows.get(accountId);
    if (!flow) throw new Error("该账号没有进行中的登录流程，请先获取授权链接");
    const value = normalizeSubmittedCredential(codeOrUrl);
    if (!value) throw new Error("请粘贴授权码或完整的回调 URL");

    const exited = new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => {
        reject(new Error("等待 agy 完成登录超时"));
      }, LOGIN_SUBMIT_TIMEOUT_MS);
      flow.child.once("exit", (code) => {
        clearTimeout(timer);
        if (code === 0) {
          resolve();
          return;
        }
        const detail = (flow.stderr || flow.stdout).trim().split("\n").slice(-3).join(" ");
        reject(new Error(detail || `agy 登录失败（退出码 ${code ?? "-"}）`));
      });
      flow.child.once("error", (err) => {
        clearTimeout(timer);
        reject(new Error(`agy 登录进程异常：${err.message}`));
      });
    });

    try {
      flow.child.stdin.write(`${value}\n`);
    } catch (err) {
      throw new Error(`无法把授权码写入 agy：${err instanceof Error ? err.message : String(err)}`);
    }

    try {
      await exited;
    } finally {
      clearTimeout(flow.timer);
      this.flows.delete(accountId);
    }

    const account = findAgyAccount(this.accountsDir, accountId);
    if (!account) throw new Error("登录完成但未找到账号凭据，请重试");
    return { accountId, account };
  }

  /** 取消进行中的登录（幂等）。 */
  cancel(accountId: string): boolean {
    const flow = this.flows.get(accountId);
    if (!flow) return false;
    clearTimeout(flow.timer);
    this.flows.delete(accountId);
    try {
      flow.child.stdin.end();
      flow.child.kill();
    } catch {
      /* 已经退出 */
    }
    return true;
  }

  /** 当前账号是否已登录（`agy login --status` 的退出码）。 */
  async status(homePath: string): Promise<boolean> {
    const code = await this.runQuiet(["login", "--status"], homePath, LOGIN_STATUS_TIMEOUT_MS);
    return code === 0;
  }

  /** 登出并清除保存的凭据。 */
  async logout(homePath: string): Promise<void> {
    const code = await this.runQuiet(["logout"], homePath, LOGOUT_TIMEOUT_MS);
    if (code !== 0) throw new Error(`agy logout 失败（退出码 ${code ?? "-"}）`);
  }

  dispose(): void {
    for (const accountId of [...this.flows.keys()]) this.cancel(accountId);
  }

  private runQuiet(args: readonly string[], homePath: string, timeoutMs: number): Promise<number | null> {
    const env = buildShadowEnv(homePath, { extraEnv: this.resolveRuntime().env });
    return new Promise((resolve) => {
      const prepared = prepareCommandForSpawn(this.resolveRuntime().binPath, [...args], { env });
      const child = spawn(prepared.command, prepared.args, {
        env,
        stdio: ["ignore", "pipe", "pipe"],
        windowsHide: prepared.windowsHide,
        ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
      });
      const timer = setTimeout(() => {
        child.kill();
        resolve(null);
      }, timeoutMs);
      child.on("exit", (code) => {
        clearTimeout(timer);
        resolve(code);
      });
      child.on("error", () => {
        clearTimeout(timer);
        resolve(null);
      });
      // 丢弃输出，避免背压阻塞子进程。
      child.stdout.on("data", () => {});
      child.stderr.on("data", () => {});
    });
  }
}

/**
 * 用户可能贴回授权码，也可能贴回整段回调 URL；做最小归一：
 * 去掉首尾空白与换行、限制长度、拒绝控制字符。stdin 不是 shell，无需转义。
 */
export function normalizeSubmittedCredential(raw: string): string | null {
  const single = (raw ?? "").split(/[\r\n]+/).map((line) => line.trim()).find((line) => line.length > 0);
  if (!single || single.length > MAX_SUBMITTED_LENGTH) return null;
  // eslint-disable-next-line no-control-regex
  if (/[\u0000-\u001f\u007f]/.test(single)) return null;
  if (CALLBACK_URL_LINE.test(single)) return single;
  // 授权码是 4/ 开头的无空白 token，允许任意可见字符，但不能带空格
  if (/\s/.test(single)) return null;
  return single;
}

/** 探测账号目录里已经登录的账号（登录完成后的即时校验用）。 */
export function findSignedInAccount(accountsDir: string, accountId: string): AgyAccount | null {
  return listAgyAccounts(accountsDir).find((account) => account.id === accountId) ?? null;
}
