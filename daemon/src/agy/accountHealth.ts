import fs from "node:fs";
import path from "node:path";

export type AgyAccountHealthStatus = "ok" | "disabled" | "unknown";

export interface AgyAccountHealth {
  readonly status: AgyAccountHealthStatus;
  readonly error: string | null;
  readonly checkedAt: string;
}

type HealthMap = Record<string, AgyAccountHealth>;

/**
 * 账号健康状态落盘缓存。
 * Antigravity 的 `/quota` 对被封的号照样返回 100%，只有真实生成才能发现 403，
 * 所以这里记录每次回合的真实结果，供界面区分「能用」与「已封」。
 */
export class AgyAccountHealthStore {
  private readonly file: string;
  private cache: HealthMap | null = null;

  constructor(dataDir: string) {
    this.file = path.join(dataDir, "agy-account-health.json");
  }

  all(): HealthMap {
    if (this.cache) return this.cache;
    this.cache = parseHealthFile(this.file);
    return this.cache;
  }

  get(accountId: string | null): AgyAccountHealth {
    if (!accountId) return { status: "unknown", error: null, checkedAt: "" };
    return this.all()[accountId] ?? { status: "unknown", error: null, checkedAt: "" };
  }

  mark(accountId: string | null, status: AgyAccountHealthStatus, error: string | null = null): void {
    if (!accountId) return;
    const next: HealthMap = {
      ...this.all(),
      [accountId]: { status, error, checkedAt: new Date().toISOString() },
    };
    this.cache = next;
    try {
      const tmp = `${this.file}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.file);
    } catch {
      // 健康状态只是提示，写不进去不影响会话
    }
  }

  delete(accountId: string): void {
    const current = this.all();
    if (!(accountId in current)) return;
    const next: HealthMap = { ...current };
    delete next[accountId];
    this.cache = next;
    try {
      const tmp = `${this.file}.tmp`;
      fs.writeFileSync(tmp, JSON.stringify(next, null, 2));
      fs.renameSync(tmp, this.file);
    } catch {
      // ignore
    }
  }
}

const HEALTH_STATUSES: readonly AgyAccountHealthStatus[] = ["ok", "disabled", "unknown"];

/** 磁盘内容可能是半截写入或被手改过，逐条校验后才拿来做界面提示。 */
function parseHealthFile(file: string): HealthMap {
  let raw: unknown;
  try {
    raw = JSON.parse(fs.readFileSync(file, "utf8"));
  } catch {
    return {};
  }
  if (!raw || typeof raw !== "object") return {};
  const out: HealthMap = {};
  for (const [accountId, value] of Object.entries(raw as Record<string, unknown>)) {
    if (!value || typeof value !== "object") continue;
    const entry = value as { status?: unknown; error?: unknown; checkedAt?: unknown };
    const status = HEALTH_STATUSES.find((candidate) => candidate === entry.status) ?? "unknown";
    out[accountId] = {
      status,
      error: typeof entry.error === "string" ? entry.error : null,
      checkedAt: typeof entry.checkedAt === "string" ? entry.checkedAt : "",
    };
  }
  return out;
}

/** Antigravity 封号 / 资格校验拦截返回的固定文案，用来把「账号受限」和普通网络错误区分开。 */
export function isAccountDisabledError(message: string): boolean {
  return /disabled in this account|PERMISSION_DENIED \(code 403\)|PermissionDenied, HTTP 403|Verify your account to continue|not eligible for Antigravity|Eligibility check failed/i.test(
    message,
  );
}

/**
 * agy 有时会把后端 403 封号 / 资格验证提示作为普通助手文本吐出并正常结束回合。
 * 仅在无工具调用且全文较短、首行即命中提示时判定，避免长对话正文提及该文案被误伤。
 */
export function isStandaloneDisabledReplyText(text: string, toolCallCount = 0): boolean {
  if (toolCallCount > 0) return false;
  const trimmed = text.trim();
  if (!trimmed || trimmed.length > 600) return false;
  return /^(?:⚠️?\s*|error:\s*)?(?:this service has been disabled in this account|eligibility check failed|your current account is not eligible for antigravity|permission_denied \(code 403\)|verify your account to continue)/i.test(
    trimmed,
  );
}

/** 判断额度缓存/刷新错误是否表明账号已受限或需要浏览器验证。 */
export function isQuotaBlockedError(error: string | null | undefined): boolean {
  if (!error) return false;
  return (
    isAccountDisabledError(error) ||
    /无权访问额度接口|账号可能受限或被停用|需要验证或暂不可用/i.test(error)
  );
}
