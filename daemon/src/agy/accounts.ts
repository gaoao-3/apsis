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
