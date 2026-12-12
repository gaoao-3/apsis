import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

/** 一个 Antigravity 账号 = 一个影子 HOME（内含 `.gemini/antigravity-cli`）。 */
export interface AgyAccount {
  /** 影子 HOME 的目录名，用于落库与切换；空串表示宿主默认 HOME。 */
  readonly id: string;
  readonly email: string;
  readonly homePath: string;
  readonly tokenUpdatedAt: string | null;
}

interface OauthToken {
  readonly id_token_email?: string;
  readonly token?: { readonly expiry?: string } | string;
}

function readToken(homePath: string): OauthToken | null {
  const file = path.join(homePath, ".gemini", "antigravity-cli", "antigravity-oauth-token");
  try {
    return JSON.parse(fs.readFileSync(file, "utf8")) as OauthToken;
  } catch {
    return null;
  }
}

function tokenMtime(homePath: string): string | null {
  const file = path.join(homePath, ".gemini", "antigravity-cli", "antigravity-oauth-token");
  try {
    return fs.statSync(file).mtime.toISOString();
  } catch {
    return null;
  }
}

/**
 * 列出 `accountsDir` 下所有影子 HOME（每个子目录一个账号）。
 * 目录里没有 oauth token 的子目录会被跳过，避免把半成品目录当成账号。
 */
export function listAgyAccounts(accountsDir: string): AgyAccount[] {
  let entries: fs.Dirent[];
  try {
    entries = fs.readdirSync(accountsDir, { withFileTypes: true });
  } catch {
    return [];
  }

  const accounts: AgyAccount[] = [];
  for (const entry of entries) {
    if (!entry.isDirectory()) continue;
    const homePath = path.join(accountsDir, entry.name);
    const token = readToken(homePath);
    if (!token) continue;
    accounts.push({
      id: entry.name,
      email: token.id_token_email ?? entry.name,
      homePath,
      tokenUpdatedAt: tokenMtime(homePath),
    });
  }
  accounts.sort((a, b) => a.email.localeCompare(b.email));
  return accounts;
}

export function findAgyAccount(accountsDir: string, id: string | null): AgyAccount | null {
  if (!id) return null;
  return listAgyAccounts(accountsDir).find((account) => account.id === id) ?? null;
}

/**
 * 新建一个空的账号影子 HOME，供应用内登录使用。
 *
 * 目录名沿用既有格式（16 位十六进制）；登录成功后 token 落盘，listAgyAccounts 才会
 * 把它当成账号，失败或取消时目录里没有 token，天然不会被列出。
 */
export function createAgyAccountHome(accountsDir: string): { readonly id: string; readonly homePath: string } {
  fs.mkdirSync(accountsDir, { recursive: true, mode: 0o700 });
  for (let attempt = 0; attempt < 8; attempt += 1) {
    const id = crypto.randomBytes(8).toString("hex");
    const homePath = path.join(accountsDir, id);
    if (fs.existsSync(homePath)) continue;
    fs.mkdirSync(homePath, { recursive: true, mode: 0o700 });
    return { id, homePath };
  }
  throw new Error("无法创建 Antigravity 账号目录");
}

export interface AgyAccountMeta {
  readonly label?: string | null;
  readonly disabledAt?: string | null;
  readonly updatedAt?: string | null;
}

export interface AgyAccountState extends AgyAccount {
  readonly enabled: boolean;
  readonly label: string | null;
  readonly disabledAt: string | null;
}

export class AgyAccountError extends Error {
  readonly code: "INVALID_ID" | "NOT_FOUND" | "CONFLICT";

  constructor(code: "INVALID_ID" | "NOT_FOUND" | "CONFLICT", message: string) {
    super(message);
    this.name = "AgyAccountError";
    this.code = code;
  }
}

const VALID_ACCOUNT_ID = /^[a-zA-Z0-9._-]+$/;

export function isValidAgyAccountId(id: string): boolean {
  if (!id || id.length > 128) return false;
  if (id === "." || id === "..") return false;
  return VALID_ACCOUNT_ID.test(id);
}

type MetaMap = Record<string, AgyAccountMeta>;

/** 账号元数据落盘缓存（自定义备注、停用时间等）。 */
export class AgyAccountMetaStore {
  private readonly file: string;
  private cache: MetaMap | null = null;

  constructor(dataDir: string) {
    this.file = path.join(dataDir, "agy-account-meta.json");
  }

  all(): MetaMap {
    if (this.cache) return this.cache;
    this.cache = parseMetaFile(this.file);
    return this.cache;
  }

  get(accountId: string): AgyAccountMeta | null {
    return this.all()[accountId] ?? null;
  }

  patch(
    accountId: string,
    patch: { readonly label?: string | null; readonly disabledAt?: string | null },
  ): AgyAccountMeta {
    const existing = this.get(accountId) ?? {};
    const nextEntry: AgyAccountMeta = {
      ...(existing.label !== undefined ? { label: existing.label } : {}),
      ...(existing.disabledAt !== undefined ? { disabledAt: existing.disabledAt } : {}),
      ...(patch.label !== undefined ? { label: normalizeLabel(patch.label) } : {}),
      ...(patch.disabledAt !== undefined ? { disabledAt: patch.disabledAt } : {}),
      updatedAt: new Date().toISOString(),
    };
    const next: MetaMap = {
      ...this.all(),
      [accountId]: nextEntry,
    };
    this.persist(next);
    return nextEntry;
  }

  delete(accountId: string): void {
    const current = this.all();
    if (!(accountId in current)) return;
    const next: MetaMap = { ...current };
    delete next[accountId];
    this.persist(next);
  }

  private persist(next: MetaMap): void {
    this.cache = next;
    try {
      fs.mkdirSync(path.dirname(this.file), { recursive: true });
      const tmp = `${this.file}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.file);
    } catch {
      // 元数据落盘失败不影响主流程
    }
  }
}

function normalizeLabel(raw: string | null | undefined): string | null {
  if (raw == null) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  return trimmed.slice(0, 60);
}

function parseMetaFile(file: string): MetaMap {
  let raw: unknown;
  try {
    raw = JSON.parse(fs.readFileSync(file, "utf8"));
  } catch {
    return {};
  }
  if (!raw || typeof raw !== "object") return {};
  const out: MetaMap = {};
  for (const [accountId, value] of Object.entries(raw as Record<string, unknown>)) {
    if (!value || typeof value !== "object") continue;
    const entry = value as { label?: unknown; disabledAt?: unknown; updatedAt?: unknown };
    out[accountId] = {
      ...(typeof entry.label === "string" ? { label: normalizeLabel(entry.label) } : {}),
      ...(typeof entry.disabledAt === "string" ? { disabledAt: entry.disabledAt } : {}),
      ...(typeof entry.updatedAt === "string" ? { updatedAt: entry.updatedAt } : {}),
    };
  }
  return out;
}

function moveDirectorySafe(from: string, to: string): void {
  fs.mkdirSync(path.dirname(to), { recursive: true, mode: 0o700 });
  if (fs.existsSync(to)) {
    throw new AgyAccountError("CONFLICT", `目标目录已存在: ${path.basename(to)}`);
  }
  try {
    fs.renameSync(from, to);
  } catch (err) {
    const code = (err as NodeJS.ErrnoException)?.code;
    if (code !== "EXDEV") throw err;
    fs.cpSync(from, to, { recursive: true, preserveTimestamps: true });
    fs.rmSync(from, { recursive: true, force: true });
  }
}

function toAccountState(
  account: AgyAccount,
  enabled: boolean,
  metaStore?: AgyAccountMetaStore,
): AgyAccountState {
  const meta = metaStore?.get(account.id) ?? null;
  return {
    ...account,
    enabled,
    label: meta?.label ?? null,
    disabledAt: enabled ? null : (meta?.disabledAt ?? null),
  };
}

export function listAgyAccountStates(options: {
  readonly accountsDir: string;
  readonly disabledAccountsDir: string;
  readonly metaStore?: AgyAccountMetaStore;
}): {
  readonly enabled: AgyAccountState[];
  readonly disabled: AgyAccountState[];
} {
  const enabledList = listAgyAccounts(options.accountsDir);
  const enabledIds = new Set(enabledList.map((a) => a.id));
  const disabledList = listAgyAccounts(options.disabledAccountsDir).filter(
    (a) => !enabledIds.has(a.id),
  );
  return {
    enabled: enabledList.map((a) => toAccountState(a, true, options.metaStore)),
    disabled: disabledList.map((a) => toAccountState(a, false, options.metaStore)),
  };
}

export function setAgyAccountEnabled(options: {
  readonly accountsDir: string;
  readonly disabledAccountsDir: string;
  readonly metaStore: AgyAccountMetaStore;
  readonly id: string;
  readonly enabled: boolean;
}): AgyAccountState {
  const id = options.id.trim();
  if (!isValidAgyAccountId(id)) {
    throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${options.id}`);
  }
  const active = findAgyAccount(options.accountsDir, id);
  const disabled = findAgyAccount(options.disabledAccountsDir, id);

  if (options.enabled) {
    if (active) {
      if (options.metaStore.get(id)?.disabledAt) {
        options.metaStore.patch(id, { disabledAt: null });
      }
      return toAccountState(active, true, options.metaStore);
    }
    if (!disabled) {
      throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${id}`);
    }
    const target = path.join(options.accountsDir, id);
    moveDirectorySafe(disabled.homePath, target);
    options.metaStore.patch(id, { disabledAt: null });
    const restored = findAgyAccount(options.accountsDir, id);
    if (!restored) {
      throw new Error(`恢复账号后未能读取凭证: ${id}`);
    }
    return toAccountState(restored, true, options.metaStore);
  }

  // enabled === false: 停用移入备份目录
  if (disabled && !active) {
    if (!options.metaStore.get(id)?.disabledAt) {
      options.metaStore.patch(id, { disabledAt: new Date().toISOString() });
    }
    return toAccountState(disabled, false, options.metaStore);
  }
  if (!active) {
    throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${id}`);
  }
  const target = path.join(options.disabledAccountsDir, id);
  moveDirectorySafe(active.homePath, target);
  options.metaStore.patch(id, { disabledAt: new Date().toISOString() });
  const moved = findAgyAccount(options.disabledAccountsDir, id);
  if (!moved) {
    throw new Error(`停用账号后未能读取凭证: ${id}`);
  }
  return toAccountState(moved, false, options.metaStore);
}

export function updateAgyAccountLabel(options: {
  readonly accountsDir: string;
  readonly disabledAccountsDir: string;
  readonly metaStore: AgyAccountMetaStore;
  readonly id: string;
  readonly label: string | null;
}): AgyAccountState {
  const id = options.id.trim();
  if (!isValidAgyAccountId(id)) {
    throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${options.id}`);
  }
  const active = findAgyAccount(options.accountsDir, id);
  const disabled = active ? null : findAgyAccount(options.disabledAccountsDir, id);
  const target = active ?? disabled;
  if (!target) {
    throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${id}`);
  }
  options.metaStore.patch(id, { label: options.label });
  return toAccountState(target, Boolean(active), options.metaStore);
}

export function deleteAgyAccount(options: {
  readonly accountsDir: string;
  readonly disabledAccountsDir: string;
  readonly metaStore: AgyAccountMetaStore;
  readonly id: string;
}): AgyAccountState {
  const id = options.id.trim();
  if (!isValidAgyAccountId(id)) {
    throw new AgyAccountError("INVALID_ID", `非法的账号 ID: ${options.id}`);
  }
  const active = findAgyAccount(options.accountsDir, id);
  const disabled = active ? null : findAgyAccount(options.disabledAccountsDir, id);
  const target = active ?? disabled;
  if (!target) {
    throw new AgyAccountError("NOT_FOUND", `Antigravity 账号不存在: ${id}`);
  }
  const state = toAccountState(target, Boolean(active), options.metaStore);
  fs.rmSync(target.homePath, { recursive: true, force: true });
  options.metaStore.delete(id);
  return state;
}
