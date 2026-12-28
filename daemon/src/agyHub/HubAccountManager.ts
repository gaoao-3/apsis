import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { HubConnectClient } from "./HubConnectClient.ts";

export interface HubAccountMeta {
  readonly id: string;
  readonly email: string;
  readonly hd: string | null;
  readonly accountType: "gmail" | "workspace";
  readonly label: string | null;
  readonly addedAt: string;
  readonly lastUsedAt: string;
}

export interface HubAccountView extends HubAccountMeta {
  readonly isActive: boolean;
  readonly hasToken: boolean;
}

interface HubAccountStoreState {
  activeAccountId: string | null;
  accounts: Record<string, HubAccountMeta>;
}

export interface PendingHubLoginInfo {
  readonly active: boolean;
  readonly authUrl: string;
  readonly label: string | null;
  readonly startedAt: string;
  readonly expiresAt: string;
}

export interface HubAccountManagerOptions {
  readonly dataDir: string;
  readonly client: HubConnectClient;
  readonly hostHome?: string;
  readonly hubPort?: number;
  readonly onSwitched?: (account: HubAccountView) => Promise<void> | void;
}

const HOST_TOKEN_REL = path.join(".gemini", "jetski-standalone-oauth-token");
const HOST_SCOPE_REL = path.join(".config", "antigravity", "credential-user-scope");
const SLOT_TOKEN_NAME = "jetski-standalone-oauth-token";
const SLOT_SCOPE_NAME = "credential-user-scope";
const LOGIN_TIMEOUT_MS = 5 * 60 * 1000;

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function classifyAccount(email: string, hd: string | null): "gmail" | "workspace" {
  const lower = email.trim().toLowerCase();
  if (hd && hd.trim().length > 0) return "workspace";
  if (lower.endsWith("@gmail.com") || lower.endsWith("@googlemail.com")) return "gmail";
  return "workspace";
}

function makeAccountId(email: string): string {
  const safe = email
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 32);
  const hash = crypto.createHash("sha256").update(email.trim().toLowerCase()).digest("hex").slice(0, 6);
  return `${safe || "account"}-${hash}`;
}

function readTokenFileInfo(filePath: string): { email: string; hd: string | null } | null {
  try {
    const raw = fs.readFileSync(filePath, "utf8");
    const parsed = JSON.parse(raw) as Record<string, unknown>;
    const email =
      (typeof parsed.id_token_email === "string" && parsed.id_token_email.trim()) ||
      (typeof parsed.email === "string" && parsed.email.trim()) ||
      "";
    if (!email) return null;
    const hd = typeof parsed.id_token_hd === "string" && parsed.id_token_hd.trim() ? parsed.id_token_hd.trim() : null;
    return { email, hd };
  } catch {
    return null;
  }
}

function extractAuthCode(input: string): string {
  const trimmed = input.trim();
  if (!trimmed) return "";
  if (/^https?:\/\//i.test(trimmed)) {
    try {
      const url = new URL(trimmed);
      const fromQuery = url.searchParams.get("code")?.trim();
      if (fromQuery) return fromQuery;
    } catch {
      // fall through
    }
  }
  const m = trimmed.match(/[?&]code=([^&\s]+)/);
  if (m?.[1]) {
    try {
      return decodeURIComponent(m[1]).trim();
    } catch {
      return m[1].trim();
    }
  }
  return trimmed;
}

function writeSecretFile(targetPath: string, content: Buffer): void {
  fs.mkdirSync(path.dirname(targetPath), { recursive: true });
  const tmpPath = `${targetPath}.tmp.${process.pid}.${Date.now()}`;
  fs.writeFileSync(tmpPath, content, { mode: 0o600 });
  fs.chmodSync(tmpPath, 0o600);
  fs.renameSync(tmpPath, targetPath);
}

function copyFileIfExists(src: string, dst: string): boolean {
  if (!fs.existsSync(src)) return false;
  writeSecretFile(dst, fs.readFileSync(src));
  return true;
}

function isPidAlive(pid: number): boolean {
  if (!Number.isInteger(pid) || pid <= 1) return false;
  try {
    process.kill(pid, 0);
    return true;
  } catch {
    return false;
  }
}

export class HubAccountManager {
  private readonly accountsRoot: string;
  private readonly statePath: string;
  private readonly hostHome: string;
  private readonly hostTokenPath: string;
  private readonly hostScopePath: string;
  private readonly descriptorPath: string;
  private readonly client: HubConnectClient;
  private readonly onSwitched?: (account: HubAccountView) => Promise<void> | void;

  private opLock: Promise<void> = Promise.resolve();
  private pendingLogin: {
    authUrl: string;
    label: string | null;
    previousAccountId: string | null;
    startedAt: number;
    loginPromise: Promise<Record<string, unknown>>;
    done: boolean;
    error: string | null;
  } | null = null;

  constructor(options: HubAccountManagerOptions) {
    this.hostHome = options.hostHome ?? os.homedir();
    this.accountsRoot = path.join(options.dataDir, "hub-accounts");
    this.statePath = path.join(this.accountsRoot, "state.json");
    this.hostTokenPath = path.join(this.hostHome, HOST_TOKEN_REL);
    this.hostScopePath = path.join(this.hostHome, HOST_SCOPE_REL);
    const port = options.hubPort ?? 4400;
    this.descriptorPath = path.join(this.hostHome, ".gemini", "antigravity-cli", "daemon", `hub_${port}.json`);
    this.client = options.client;
    this.onSwitched = options.onSwitched;
    fs.mkdirSync(this.accountsRoot, { recursive: true });
    this.bootstrapFromHost();
  }

  private async withLock<T>(fn: () => Promise<T>): Promise<T> {
    let release!: () => void;
    const prev = this.opLock;
    this.opLock = new Promise<void>((resolve) => {
      release = resolve;
    });
    await prev;
    try {
      return await fn();
    } finally {
      release();
    }
  }

  private readState(): HubAccountStoreState {
    try {
      const raw = fs.readFileSync(this.statePath, "utf8");
      const parsed = JSON.parse(raw) as Partial<HubAccountStoreState>;
      return {
        activeAccountId: typeof parsed.activeAccountId === "string" ? parsed.activeAccountId : null,
        accounts: parsed.accounts && typeof parsed.accounts === "object" ? { ...parsed.accounts } : {},
      };
    } catch {
      return { activeAccountId: null, accounts: {} };
    }
  }

  private writeState(state: HubAccountStoreState): void {
    fs.mkdirSync(this.accountsRoot, { recursive: true });
    const tmp = `${this.statePath}.tmp.${process.pid}`;
    fs.writeFileSync(tmp, JSON.stringify(state, null, 2), { mode: 0o600 });
    fs.renameSync(tmp, this.statePath);
  }

  private slotDir(id: string): string {
    return path.join(this.accountsRoot, id);
  }

  /** Capture currently logged-in host Hub credentials into the pool if not already present. */
  bootstrapFromHost(): HubAccountView | null {
    const info = readTokenFileInfo(this.hostTokenPath);
    if (!info) return null;
    const state = this.readState();
    const existing = Object.values(state.accounts).find(
      (a) => a.email.toLowerCase() === info.email.toLowerCase(),
    );
    const now = new Date().toISOString();
    const id = existing?.id ?? makeAccountId(info.email);
    const dir = this.slotDir(id);
    fs.mkdirSync(dir, { recursive: true });
    copyFileIfExists(this.hostTokenPath, path.join(dir, SLOT_TOKEN_NAME));
    copyFileIfExists(this.hostScopePath, path.join(dir, SLOT_SCOPE_NAME));

    const meta: HubAccountMeta = existing
      ? {
          ...existing,
          hd: info.hd ?? existing.hd,
          accountType: classifyAccount(info.email, info.hd ?? existing.hd),
          lastUsedAt: now,
        }
      : {
          id,
          email: info.email,
          hd: info.hd,
          accountType: classifyAccount(info.email, info.hd),
          label: null,
          addedAt: now,
          lastUsedAt: now,
        };
    state.accounts[id] = meta;
    state.activeAccountId = id;
    this.writeState(state);
    return { ...meta, isActive: true, hasToken: true };
  }

  private syncActiveToSlot(state: HubAccountStoreState): void {
    const hostInfo = readTokenFileInfo(this.hostTokenPath);
    if (!hostInfo) return;
    const matched =
      (state.activeAccountId && state.accounts[state.activeAccountId]) ||
      Object.values(state.accounts).find((a) => a.email.toLowerCase() === hostInfo.email.toLowerCase());
    if (!matched) return;
    if (matched.email.toLowerCase() !== hostInfo.email.toLowerCase()) return;
    const dir = this.slotDir(matched.id);
    fs.mkdirSync(dir, { recursive: true });
    copyFileIfExists(this.hostTokenPath, path.join(dir, SLOT_TOKEN_NAME));
    copyFileIfExists(this.hostScopePath, path.join(dir, SLOT_SCOPE_NAME));
  }

  listAccounts(): HubAccountView[] {
    const state = this.readState();
    const hostInfo = readTokenFileInfo(this.hostTokenPath);
    let activeId = state.activeAccountId;
    if (hostInfo) {
      const byEmail = Object.values(state.accounts).find(
        (a) => a.email.toLowerCase() === hostInfo.email.toLowerCase(),
      );
      if (byEmail) activeId = byEmail.id;
    }
    return Object.values(state.accounts)
      .map((a) => ({
        ...a,
        isActive: a.id === activeId,
        hasToken: fs.existsSync(path.join(this.slotDir(a.id), SLOT_TOKEN_NAME)),
      }))
      .sort((a, b) => a.addedAt.localeCompare(b.addedAt));
  }

  getActiveAccount(): HubAccountView | null {
    return this.listAccounts().find((a) => a.isActive) ?? null;
  }

  getPendingLogin(): PendingHubLoginInfo | null {
    if (!this.pendingLogin || this.pendingLogin.done) return null;
    if (Date.now() - this.pendingLogin.startedAt > LOGIN_TIMEOUT_MS) {
      this.pendingLogin = null;
      return null;
    }
    return {
      active: true,
      authUrl: this.pendingLogin.authUrl,
      label: this.pendingLogin.label,
      startedAt: new Date(this.pendingLogin.startedAt).toISOString(),
      expiresAt: new Date(this.pendingLogin.startedAt + LOGIN_TIMEOUT_MS).toISOString(),
    };
  }

  resolveAccount(query: string): HubAccountView | null {
    const trimmed = query.trim();
    if (!trimmed) return null;
    const list = this.listAccounts();
    if (/^\d+$/.test(trimmed)) {
      const idx = Number.parseInt(trimmed, 10) - 1;
      if (idx >= 0 && idx < list.length) return list[idx]!;
    }
    const lower = trimmed.toLowerCase();
    return (
      list.find((a) => a.id.toLowerCase() === lower) ??
      list.find((a) => a.email.toLowerCase() === lower) ??
      list.find((a) => (a.label ?? "").toLowerCase() === lower) ??
      list.find((a) => a.email.toLowerCase().startsWith(lower)) ??
      list.find((a) => (a.label ?? "").toLowerCase().includes(lower) || a.email.toLowerCase().includes(lower)) ??
      null
    );
  }

  private async stopHubProcess(): Promise<void> {
    let pid: number | null = null;
    try {
      const raw = JSON.parse(fs.readFileSync(this.descriptorPath, "utf8")) as { pid?: unknown };
      if (typeof raw.pid === "number" && Number.isInteger(raw.pid) && raw.pid > 1) {
        pid = raw.pid;
      }
    } catch {
      pid = null;
    }

    if (pid && isPidAlive(pid)) {
      try {
        process.kill(pid, "SIGTERM");
      } catch {
        // ignore
      }
      const deadline = Date.now() + 6000;
      while (Date.now() < deadline && isPidAlive(pid)) {
        await sleep(200);
      }
      if (isPidAlive(pid)) {
        try {
          process.kill(pid, "SIGKILL");
        } catch {
          // ignore
        }
        await sleep(300);
      }
    }

    try {
      fs.unlinkSync(this.descriptorPath);
    } catch {
      // ignore
    }
    this.client.invalidateConnection();
  }

  private async applySlotAndRestartHub(id: string): Promise<void> {
    const dir = this.slotDir(id);
    const tokenSrc = path.join(dir, SLOT_TOKEN_NAME);
    const scopeSrc = path.join(dir, SLOT_SCOPE_NAME);
    if (!fs.existsSync(tokenSrc)) {
      throw new Error(`账号槽位 ${id} 缺少凭据文件，请重新登录`);
    }

    await this.stopHubProcess();

    writeSecretFile(this.hostTokenPath, fs.readFileSync(tokenSrc));
    if (fs.existsSync(scopeSrc)) {
      writeSecretFile(this.hostScopePath, fs.readFileSync(scopeSrc));
    } else {
      try {
        fs.unlinkSync(this.hostScopePath);
      } catch {
        // ignore
      }
    }

    this.client.invalidateConnection();
    await this.client.ensureHubRunning();
    // Wait briefly for Hub post-auth initialization to finish loading token and models.
    const authDeadline = Date.now() + 12_000;
    while (Date.now() < authDeadline) {
      try {
        const res = await this.client.unary<{ hasToken?: boolean }>("HasAuthToken", {}, { timeoutMs: 3000 });
        if (res.hasToken) break;
      } catch {
        // keep waiting
      }
      await sleep(400);
    }
  }

  async switchAccount(query: string): Promise<HubAccountView> {
    return this.withLock(async () => {
      if (this.pendingLogin && !this.pendingLogin.done) {
        throw new Error("当前有正在进行的新账号登录流程，请先完成或取消登录");
      }
      const target = this.resolveAccount(query);
      if (!target) {
        throw new Error(`未找到匹配的 Hub 账号：「${query}」`);
      }
      const state = this.readState();
      this.syncActiveToSlot(state);

      await this.applySlotAndRestartHub(target.id);

      const now = new Date().toISOString();
      const updatedMeta: HubAccountMeta = {
        ...state.accounts[target.id]!,
        lastUsedAt: now,
      };
      state.accounts[target.id] = updatedMeta;
      state.activeAccountId = target.id;
      this.writeState(state);

      const view: HubAccountView = { ...updatedMeta, isActive: true, hasToken: true };
      if (this.onSwitched) {
        await this.onSwitched(view);
      }
      return view;
    });
  }

  async startAddAccountLogin(label?: string | null): Promise<PendingHubLoginInfo> {
    return this.withLock(async () => {
      const state = this.readState();
      this.syncActiveToSlot(state);
      const previousAccountId = state.activeAccountId;

      // Cancel any stale login session first
      await this.client.ensureHubRunning();
      await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);

      // Clear current hub login cleanly so Login RPC starts fresh
      await this.client.unary("AuthLogout", {}, { timeoutMs: 5000 }).catch(() => undefined);
      await sleep(300);

      // Kick off Login RPC in background (blocks until auth completes or times out)
      const loginPromise = this.client.unary<Record<string, unknown>>(
        "Login",
        {},
        { timeoutMs: LOGIN_TIMEOUT_MS + 15_000, idempotent: false },
      );

      // Poll briefly until Login session becomes active, then switch to auth-code mode
      let authUrl = "";
      const readyDeadline = Date.now() + 8000;
      while (Date.now() < readyDeadline) {
        await sleep(350);
        try {
          const switched = await this.client.unary<{ active?: boolean; authUrl?: string; mode?: string }>(
            "SwitchLoginToAuthCode",
            {},
            { timeoutMs: 4000, idempotent: false },
          );
          if (switched.authUrl) {
            authUrl = switched.authUrl;
            break;
          }
        } catch {
          // wait until Login binds session
        }
      }

      if (!authUrl) {
        await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);
        if (previousAccountId) {
          await this.applySlotAndRestartHub(previousAccountId).catch(() => undefined);
        }
        throw new Error("无法从 Hub 获取无头登录链接，请稍后重试");
      }

      const startedAt = Date.now();
      const pending = {
        authUrl,
        label: label?.trim() || null,
        previousAccountId,
        startedAt,
        loginPromise,
        done: false,
        error: null as string | null,
      };
      this.pendingLogin = pending;

      loginPromise.then(
        () => {
          pending.done = true;
        },
        (err: unknown) => {
          pending.done = true;
          pending.error = err instanceof Error ? err.message : String(err);
        },
      );

      return {
        active: true,
        authUrl,
        label: pending.label,
        startedAt: new Date(startedAt).toISOString(),
        expiresAt: new Date(startedAt + LOGIN_TIMEOUT_MS).toISOString(),
      };
    });
  }

  async submitAddAccountCode(rawInput: string): Promise<HubAccountView> {
    return this.withLock(async () => {
      const pending = this.pendingLogin;
      if (!pending || pending.done) {
        throw new Error("当前没有等待中的 Hub 登录会话，请先发起添加账号");
      }
      const code = extractAuthCode(rawInput);
      if (!code) {
        throw new Error("授权码不能为空");
      }

      const submitRes = await this.client.unary<{ accepted?: boolean; retryError?: string }>(
        "SubmitLoginAuthCode",
        { code },
        { timeoutMs: 15_000, idempotent: false },
      );
      if (!submitRes.accepted) {
        throw new Error(submitRes.retryError || "Hub 拒绝了该授权码，请检查是否复制完整");
      }

      // Wait for background Login RPC to finish exchanging token & persisting credentials
      await Promise.race([
        pending.loginPromise,
        sleep(30_000).then(() => {
          throw new Error("等待 Hub 完成 OAuth 令牌交换超时");
        }),
      ]);

      // Wait briefly for token file to flush to disk
      let info: { email: string; hd: string | null } | null = null;
      const diskDeadline = Date.now() + 5000;
      while (Date.now() < diskDeadline) {
        info = readTokenFileInfo(this.hostTokenPath);
        if (info) break;
        await sleep(250);
      }
      if (!info) {
        throw new Error("登录已返回成功，但未在宿主机找到新写入的凭据文件");
      }

      const state = this.readState();
      const existing = Object.values(state.accounts).find(
        (a) => a.email.toLowerCase() === info!.email.toLowerCase(),
      );
      const now = new Date().toISOString();
      const id = existing?.id ?? makeAccountId(info.email);
      const dir = this.slotDir(id);
      fs.mkdirSync(dir, { recursive: true });
      copyFileIfExists(this.hostTokenPath, path.join(dir, SLOT_TOKEN_NAME));
      copyFileIfExists(this.hostScopePath, path.join(dir, SLOT_SCOPE_NAME));

      const meta: HubAccountMeta = {
        id,
        email: info.email,
        hd: info.hd,
        accountType: classifyAccount(info.email, info.hd),
        label: pending.label ?? existing?.label ?? null,
        addedAt: existing?.addedAt ?? now,
        lastUsedAt: now,
      };
      state.accounts[id] = meta;
      state.activeAccountId = id;
      this.writeState(state);
      this.pendingLogin = null;

      const view: HubAccountView = { ...meta, isActive: true, hasToken: true };
      if (this.onSwitched) {
        await this.onSwitched(view);
      }
      return view;
    });
  }

  async cancelAddAccountLogin(): Promise<{ restored: HubAccountView | null }> {
    return this.withLock(async () => {
      const prevId = this.pendingLogin?.previousAccountId ?? this.readState().activeAccountId;
      this.pendingLogin = null;
      await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);
      if (prevId && fs.existsSync(path.join(this.slotDir(prevId), SLOT_TOKEN_NAME))) {
        await this.applySlotAndRestartHub(prevId);
        const active = this.getActiveAccount();
        if (active && this.onSwitched) {
          await this.onSwitched(active);
        }
        return { restored: active };
      }
      return { restored: null };
    });
  }

  updateAccountLabel(query: string, label: string | null): HubAccountView {
    const target = this.resolveAccount(query);
    if (!target) throw new Error(`未找到 Hub 账号：「${query}」`);
    const state = this.readState();
    const cleanLabel = label?.trim() || null;
    state.accounts[target.id] = {
      ...state.accounts[target.id]!,
      label: cleanLabel,
    };
    this.writeState(state);
    return { ...target, label: cleanLabel };
  }

  removeAccount(query: string): { removed: HubAccountView } {
    const target = this.resolveAccount(query);
    if (!target) throw new Error(`未找到 Hub 账号：「${query}」`);
    if (target.isActive) {
      throw new Error("不能删除当前正在使用的账号，请先切换到其他账号后再删除");
    }
    const state = this.readState();
    delete state.accounts[target.id];
    this.writeState(state);
    fs.rmSync(this.slotDir(target.id), { recursive: true, force: true });
    return { removed: target };
  }
}
