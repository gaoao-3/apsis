import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { findOrphanHubPidsForPort, type HubConnectClient } from "./HubConnectClient.ts";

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

interface PendingLoginState {
  authUrl: string;
  label: string | null;
  previousAccountId: string | null;
  startedAt: number;
  loginPromise: Promise<Record<string, unknown>>;
  done: boolean;
  error: string | null;
  accepted: boolean;
  /** Set once authUrl has been surfaced and the state is publicly visible. */
  ready: boolean;
  timer?: ReturnType<typeof setTimeout>;
}

const HOST_TOKEN_REL = path.join(".gemini", "jetski-standalone-oauth-token");
const HOST_SCOPE_REL = path.join(".config", "antigravity", "credential-user-scope");
const SLOT_TOKEN_NAME = "jetski-standalone-oauth-token";
const SLOT_SCOPE_NAME = "credential-user-scope";
const LOGIN_TIMEOUT_MS = 5 * 60 * 1000;

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function withTimeout<T>(promise: Promise<T>, timeoutMs: number, message: string): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(message)), timeoutMs);
    timer.unref?.();
    promise.then(
      (value) => {
        clearTimeout(timer);
        resolve(value);
      },
      (err: unknown) => {
        clearTimeout(timer);
        reject(err);
      },
    );
  });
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

/**
 * Best-effort guard against killing an unrelated process whose PID got reused
 * after the old hub descriptor became stale. On Linux we can inspect cmdline;
 * other platforms keep the previous behavior.
 */
function processLooksLikeHub(pid: number): boolean {
  try {
    const raw = fs.readFileSync(`/proc/${pid}/cmdline`, "utf8");
    const cmd = raw.split("\u0000").filter(Boolean).join(" ");
    if (!cmd) return true;
    return /(^|\/)(agy|antigravity)(\s|$)/i.test(cmd) && /--hub(\s|$)/.test(cmd);
  } catch {
    return true;
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

export class HubAccountManager {
  private readonly accountsRoot: string;
  private readonly statePath: string;
  private readonly hostHome: string;
  private readonly hostTokenPath: string;
  private readonly hostScopePath: string;
  private readonly hubPort: number;
  private readonly descriptorPath: string;
  private readonly client: HubConnectClient;
  private readonly onSwitched?: (account: HubAccountView) => Promise<void> | void;

  private opLock: Promise<void> = Promise.resolve();
  private pendingLogin: PendingLoginState | null = null;

  constructor(options: HubAccountManagerOptions) {
    this.hostHome = options.hostHome ?? os.homedir();
    this.accountsRoot = path.join(options.dataDir, "hub-accounts");
    this.statePath = path.join(this.accountsRoot, "state.json");
    this.hostTokenPath = path.join(this.hostHome, HOST_TOKEN_REL);
    this.hostScopePath = path.join(this.hostHome, HOST_SCOPE_REL);
    const port = options.hubPort ?? 4400;
    this.hubPort = port;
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
      const accounts: Record<string, HubAccountMeta> = {};
      const rawAccounts = isRecord(parsed.accounts) ? parsed.accounts : {};
      for (const [key, value] of Object.entries(rawAccounts)) {
        if (!isRecord(value)) continue;
        const email = typeof value.email === "string" ? value.email.trim() : "";
        const id = key.trim() || (typeof value.id === "string" ? value.id.trim() : "");
        if (!id || !email) continue;
        const hd = typeof value.hd === "string" && value.hd.trim() ? value.hd.trim() : null;
        const label = typeof value.label === "string" && value.label.trim() ? value.label.trim() : null;
        const accountType =
          value.accountType === "gmail" || value.accountType === "workspace"
            ? value.accountType
            : classifyAccount(email, hd);
        const addedAt =
          typeof value.addedAt === "string" && value.addedAt.trim()
            ? value.addedAt
            : new Date(0).toISOString();
        const lastUsedAt =
          typeof value.lastUsedAt === "string" && value.lastUsedAt.trim()
            ? value.lastUsedAt
            : addedAt;
        accounts[id] = { id, email, hd, accountType, label, addedAt, lastUsedAt };
      }
      return {
        activeAccountId:
          typeof parsed.activeAccountId === "string" && accounts[parsed.activeAccountId]
            ? parsed.activeAccountId
            : null,
        accounts,
      };
    } catch {
      return { activeAccountId: null, accounts: {} };
    }
  }

  private writeState(state: HubAccountStoreState): void {
    fs.mkdirSync(this.accountsRoot, { recursive: true });
    const tmp = `${this.statePath}.tmp.${process.pid}.${crypto.randomUUID().slice(0, 8)}`;
    fs.writeFileSync(tmp, JSON.stringify(state, null, 2), { mode: 0o600 });
    fs.chmodSync(tmp, 0o600);
    fs.renameSync(tmp, this.statePath);
  }

  private slotDir(id: string): string {
    return path.join(this.accountsRoot, id);
  }

  private slotTokenPath(id: string): string {
    return path.join(this.slotDir(id), SLOT_TOKEN_NAME);
  }

  private slotScopePath(id: string): string {
    return path.join(this.slotDir(id), SLOT_SCOPE_NAME);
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
    copyFileIfExists(this.hostTokenPath, this.slotTokenPath(id));
    copyFileIfExists(this.hostScopePath, this.slotScopePath(id));

    const hd = info.hd ?? existing?.hd ?? null;
    const meta: HubAccountMeta = existing
      ? {
          ...existing,
          hd,
          accountType: classifyAccount(info.email, hd),
          lastUsedAt: now,
        }
      : {
          id,
          email: info.email,
          hd,
          accountType: classifyAccount(info.email, hd),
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
    copyFileIfExists(this.hostTokenPath, this.slotTokenPath(matched.id));
    copyFileIfExists(this.hostScopePath, this.slotScopePath(matched.id));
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
        hasToken: fs.existsSync(this.slotTokenPath(a.id)),
      }))
      .sort((a, b) => a.addedAt.localeCompare(b.addedAt));
  }

  getActiveAccount(): HubAccountView | null {
    return this.listAccounts().find((a) => a.isActive) ?? null;
  }

  private clearPendingTimer(pending: PendingLoginState): void {
    if (!pending.timer) return;
    clearTimeout(pending.timer);
    pending.timer = undefined;
  }

  private schedulePendingTimer(pending: PendingLoginState): void {
    this.clearPendingTimer(pending);
    const delay = Math.max(0, pending.startedAt + LOGIN_TIMEOUT_MS - Date.now()) + 200;
    const timer = setTimeout(() => {
      if (this.pendingLogin !== pending) return;
      pending.timer = undefined;
      if (pending.done) return;
      pending.done = true;
      pending.error = "登录已超时";
      void this.withLock(async () => {
        await this.cleanupFailedPendingLocked(pending);
      }).catch(() => undefined);
    }, delay);
    timer.unref?.();
    pending.timer = timer;
  }

  getPendingLogin(): PendingHubLoginInfo | null {
    const pending = this.pendingLogin;
    if (!pending || pending.done) return null;
    if (Date.now() - pending.startedAt > LOGIN_TIMEOUT_MS) {
      this.clearPendingTimer(pending);
      pending.done = true;
      pending.error = "登录已超时";
      void this.withLock(async () => {
        await this.cleanupFailedPendingLocked(pending);
      }).catch(() => undefined);
      return null;
    }
    return {
      active: true,
      authUrl: pending.authUrl,
      label: pending.label,
      startedAt: new Date(pending.startedAt).toISOString(),
      expiresAt: new Date(pending.startedAt + LOGIN_TIMEOUT_MS).toISOString(),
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

  private readDescriptorPid(): number | null {
    try {
      const raw = JSON.parse(fs.readFileSync(this.descriptorPath, "utf8")) as { pid?: unknown };
      if (typeof raw.pid === "number" && Number.isInteger(raw.pid) && raw.pid > 1) {
        return raw.pid;
      }
    } catch {
      // ignore missing/corrupt descriptor
    }
    return null;
  }

  private async terminateHubPid(pid: number): Promise<void> {
    if (!isPidAlive(pid) || !processLooksLikeHub(pid)) return;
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

  private async stopHubProcess(): Promise<void> {
    const killedPids = new Set<number>();

    for (let round = 0; round < 2; round++) {
      const pid = this.readDescriptorPid();
      if (pid && !killedPids.has(pid)) {
        killedPids.add(pid);
        await this.terminateHubPid(pid);
      } else {
        break;
      }
    }

    // If the descriptor was already missing on the real host, also clean up any
    // wedged orphan `agy --hub --hub-port <port>` still holding the port.
    if (killedPids.size === 0 && path.resolve(this.hostHome) === path.resolve(os.homedir())) {
      for (const orphanPid of findOrphanHubPidsForPort(this.hubPort)) {
        if (!killedPids.has(orphanPid)) {
          killedPids.add(orphanPid);
          await this.terminateHubPid(orphanPid);
        }
      }
    }

    // Guard against unlinking a brand-new discovery file written by another
    // live `agy --hub` process that raced with shutdown.
    const latestPid = this.readDescriptorPid();
    const ownedByLiveForeignHub =
      latestPid !== null &&
      !killedPids.has(latestPid) &&
      isPidAlive(latestPid) &&
      processLooksLikeHub(latestPid);
    if (!ownedByLiveForeignHub) {
      try {
        fs.unlinkSync(this.descriptorPath);
      } catch {
        // ignore
      }
    }
    this.client.invalidateConnection();
  }

  private writeSlotToHost(id: string): void {
    const tokenSrc = this.slotTokenPath(id);
    const scopeSrc = this.slotScopePath(id);
    if (!fs.existsSync(tokenSrc)) {
      throw new Error(`账号槽位 ${id} 缺少凭据文件，请重新登录`);
    }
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
  }

  private async waitForHubAuth(timeoutMs: number): Promise<boolean> {
    const deadline = Date.now() + timeoutMs;
    while (true) {
      try {
        const res = await this.client.unary<{ hasToken?: boolean }>("HasAuthToken", {}, { timeoutMs: 3000 });
        if (res.hasToken) return true;
      } catch {
        // keep waiting until deadline
      }
      if (Date.now() >= deadline) return false;
      await sleep(400);
    }
  }

  private async restartHubAndWaitAuth(): Promise<void> {
    this.client.invalidateConnection();
    await this.client.ensureHubRunning();
    const ready = await this.waitForHubAuth(12_000);
    if (!ready) {
      throw new Error("切换账号后 Hub 未完成认证，请检查该账号凭据是否有效或重新登录");
    }
  }

  private async applySlotAndRestartHub(id: string): Promise<void> {
    if (!fs.existsSync(this.slotTokenPath(id))) {
      throw new Error(`账号槽位 ${id} 缺少凭据文件，请重新登录`);
    }
    const releaseAutoStart =
      typeof this.client.suspendAutoStart === "function"
        ? this.client.suspendAutoStart()
        : () => {};
    try {
      await this.stopHubProcess();
      this.writeSlotToHost(id);
    } finally {
      releaseAutoStart();
    }
    await this.restartHubAndWaitAuth();
  }

  private async waitForHostToken(timeoutMs: number): Promise<{ email: string; hd: string | null } | null> {
    const deadline = Date.now() + timeoutMs;
    let info = readTokenFileInfo(this.hostTokenPath);
    while (!info && Date.now() < deadline) {
      await sleep(250);
      info = readTokenFileInfo(this.hostTokenPath);
    }
    return info;
  }

  private async finalizeResolvedPendingLocked(pending: PendingLoginState): Promise<HubAccountView> {
    if (this.pendingLogin !== pending) {
      throw new Error("Hub 登录会话已失效，请重新发起添加账号");
    }
    const info = await this.waitForHostToken(5000);
    if (!info) {
      throw new Error("登录已返回成功，但未在宿主机找到新写入的凭据文件");
    }
    const state = this.readState();
    const existing = Object.values(state.accounts).find(
      (a) => a.email.toLowerCase() === info.email.toLowerCase(),
    );
    const now = new Date().toISOString();
    const id = existing?.id ?? makeAccountId(info.email);
    const dir = this.slotDir(id);
    fs.mkdirSync(dir, { recursive: true });
    copyFileIfExists(this.hostTokenPath, this.slotTokenPath(id));
    copyFileIfExists(this.hostScopePath, this.slotScopePath(id));

    const hd = info.hd ?? existing?.hd ?? null;
    const meta: HubAccountMeta = {
      id,
      email: info.email,
      hd,
      accountType: classifyAccount(info.email, hd),
      label: pending.label ?? existing?.label ?? null,
      addedAt: existing?.addedAt ?? now,
      lastUsedAt: now,
    };
    state.accounts[id] = meta;
    state.activeAccountId = id;
    this.writeState(state);
    this.clearPendingTimer(pending);
    this.pendingLogin = null;
    return { ...meta, isActive: true, hasToken: true };
  }

  private async cleanupFailedPendingLocked(pending: PendingLoginState): Promise<void> {
    if (this.pendingLogin !== pending) return;
    this.clearPendingTimer(pending);
    this.pendingLogin = null;
    await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);
    const prevId = pending.previousAccountId;
    if (prevId && fs.existsSync(this.slotTokenPath(prevId))) {
      try {
        await this.applySlotAndRestartHub(prevId);
        const active = this.getActiveAccount();
        if (active && this.onSwitched) await this.onSwitched(active);
      } catch {
        // Best-effort restore; the original failure / pending state is cleared.
      }
    }
  }

  private attachLoginHandlers(pending: PendingLoginState): void {
    pending.loginPromise.then(
      () => {
        pending.done = true;
        if (!pending.ready) return;
        void this.withLock(async () => {
          if (this.pendingLogin !== pending || pending.error) return;
          try {
            const view = await this.finalizeResolvedPendingLocked(pending);
            if (this.onSwitched) await this.onSwitched(view);
          } catch (err) {
            pending.error = err instanceof Error ? err.message : String(err);
            await this.cleanupFailedPendingLocked(pending);
          }
        }).catch(() => undefined);
      },
      (err: unknown) => {
        pending.done = true;
        pending.error = err instanceof Error ? err.message : String(err);
        if (!pending.ready) return;
        void this.withLock(async () => {
          await this.cleanupFailedPendingLocked(pending);
        }).catch(() => undefined);
      },
    );
  }

  async switchAccount(query: string): Promise<HubAccountView> {
    return this.withLock(async () => {
      const stalePending = this.pendingLogin;
      if (stalePending) {
        if (!stalePending.done) {
          throw new Error("当前有正在进行的新账号登录流程，请先完成或取消登录");
        }
        this.clearPendingTimer(stalePending);
        if (stalePending.error) {
          await this.cleanupFailedPendingLocked(stalePending);
        } else {
          const view = await this.finalizeResolvedPendingLocked(stalePending);
          if (this.onSwitched) await this.onSwitched(view);
        }
      }

      // Capture whichever account is currently live on the host before switching away.
      this.bootstrapFromHost();
      const state = this.readState();
      this.syncActiveToSlot(state);
      const target = this.resolveAccount(query);
      if (!target) {
        throw new Error(`未找到匹配的 Hub 账号：「${query}」`);
      }
      const previousAccountId = state.activeAccountId;

      try {
        await this.applySlotAndRestartHub(target.id);
      } catch (err) {
        if (previousAccountId && previousAccountId !== target.id) {
          await this.applySlotAndRestartHub(previousAccountId).catch(() => undefined);
        }
        throw err;
      }

      const now = new Date().toISOString();
      const currentMeta = state.accounts[target.id] ?? {
        id: target.id,
        email: target.email,
        hd: target.hd,
        accountType: target.accountType,
        label: target.label,
        addedAt: target.addedAt,
        lastUsedAt: target.lastUsedAt,
      };
      const updatedMeta: HubAccountMeta = {
        ...currentMeta,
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
      const existingPending = this.pendingLogin;
      if (existingPending && !existingPending.done) {
        throw new Error("当前已有进行中的新账号登录流程，请先完成或取消登录");
      }
      if (existingPending) {
        this.clearPendingTimer(existingPending);
        this.pendingLogin = null;
      }

      // Capture current host credentials before logging out so we can always restore them.
      this.bootstrapFromHost();
      const state = this.readState();
      this.syncActiveToSlot(state);
      let previousAccountId = state.activeAccountId;
      if (previousAccountId && !fs.existsSync(this.slotTokenPath(previousAccountId))) {
        if (readTokenFileInfo(this.hostTokenPath)) {
          throw new Error("当前 Hub 账号凭据备份失败，无法安全开始新账号登录");
        }
        previousAccountId = null;
      }

      // Cancel any stale login session first
      await this.client.ensureHubRunning();
      await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);

      // Clear current hub login cleanly so Login RPC starts fresh
      await this.client.unary("AuthLogout", {}, { timeoutMs: 5000 }).catch(() => undefined);
      await sleep(300);

      // Kick off Login RPC in background (blocks until auth completes or times out).
      const startedAt = Date.now();
      const pending: PendingLoginState = {
        authUrl: "",
        label: label?.trim() || null,
        previousAccountId,
        startedAt,
        loginPromise: Promise.resolve({}),
        done: false,
        error: null,
        accepted: false,
        ready: false,
      };
      const loginPromise = this.client.unary<Record<string, unknown>>(
        "Login",
        {},
        { timeoutMs: LOGIN_TIMEOUT_MS + 15_000, idempotent: false },
      );
      pending.loginPromise = loginPromise;
      // Attach failure handlers immediately so an early Login rejection never becomes unhandled.
      this.attachLoginHandlers(pending);

      // Poll briefly until Login session becomes active, then switch to auth-code mode
      let authUrl = "";
      const readyDeadline = Date.now() + 8000;
      while (Date.now() < readyDeadline) {
        await sleep(350);
        if (pending.done) break;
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
        if (pending.done && !pending.error) {
          // Login completed through another path (e.g. browser callback) before we got an auth URL.
          this.pendingLogin = pending;
          pending.ready = true;
          try {
            const view = await this.finalizeResolvedPendingLocked(pending);
            if (this.onSwitched) await this.onSwitched(view);
            throw new Error(`浏览器已完成授权，账号 ${view.email} 已添加并激活`);
          } catch (err) {
            if (this.pendingLogin === pending) this.pendingLogin = null;
            throw err;
          }
        }
        pending.done = true;
        pending.error = pending.error ?? "无法获取无头登录链接";
        this.pendingLogin = null;
        await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);
        if (previousAccountId && fs.existsSync(this.slotTokenPath(previousAccountId))) {
          await this.applySlotAndRestartHub(previousAccountId).catch(() => undefined);
        }
        throw new Error(
          pending.error && pending.error !== "无法获取无头登录链接"
            ? `Hub 登录失败：${pending.error}`
            : "无法从 Hub 获取无头登录链接，请稍后重试",
        );
      }

      pending.authUrl = authUrl;
      pending.ready = true;
      this.pendingLogin = pending;
      this.schedulePendingTimer(pending);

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
      if (!pending) {
        throw new Error("当前没有等待中的 Hub 登录会话，请先发起添加账号");
      }
      if (pending.error) {
        throw new Error(`Hub 登录失败：${pending.error}`);
      }

      if (!pending.done) {
        if (!pending.accepted) {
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
          pending.accepted = true;
        }
        // Wait for background Login RPC to finish exchanging token & persisting credentials.
        await withTimeout(
          pending.loginPromise,
          60_000,
          "等待 Hub 完成 OAuth 令牌交换超时，请稍后重试或取消",
        );
      }

      const view = await this.finalizeResolvedPendingLocked(pending);
      if (this.onSwitched) {
        await this.onSwitched(view);
      }
      return view;
    });
  }

  async cancelAddAccountLogin(): Promise<{ restored: HubAccountView | null }> {
    return this.withLock(async () => {
      const pending = this.pendingLogin;
      if (!pending) {
        return { restored: null };
      }
      this.clearPendingTimer(pending);
      this.pendingLogin = null;
      await this.client.unary("CancelLogin", {}, { timeoutMs: 3000 }).catch(() => undefined);
      const prevId = pending.previousAccountId ?? this.readState().activeAccountId;
      if (prevId && fs.existsSync(this.slotTokenPath(prevId))) {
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

  async updateAccountLabel(query: string, label: string | null): Promise<HubAccountView> {
    return this.withLock(async () => {
      const target = this.resolveAccount(query);
      if (!target) throw new Error(`未找到 Hub 账号：「${query}」`);
      const state = this.readState();
      if (!state.accounts[target.id]) {
        throw new Error(`未找到 Hub 账号：「${query}」`);
      }
      const cleanLabel = label?.trim() || null;
      state.accounts[target.id] = {
        ...state.accounts[target.id]!,
        label: cleanLabel,
      };
      this.writeState(state);
      return { ...target, label: cleanLabel };
    });
  }

  async removeAccount(query: string): Promise<{ removed: HubAccountView }> {
    return this.withLock(async () => {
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
    });
  }
}
