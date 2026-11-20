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

/** Antigravity 封号返回的固定文案，用来把「账号被封」和普通网络错误区分开。 */
export function isAccountDisabledError(message: string): boolean {
  return /disabled in this account|PERMISSION_DENIED \(code 403\)/i.test(message);
}
