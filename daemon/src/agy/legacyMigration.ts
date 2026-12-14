import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

/**
 * 单实例托管运行时上线后的一次性迁移：把旧「影子账号 HOME」里的 Antigravity 状态收编进
 * `<dataDir>/antigravity/profile`，避免升级到单实例 profile 后出现「账号明明有效、会话却回
 * -32000 Authentication required」「session/resume 全回落新建」这类看似掉线的问题。
 *
 * 迁移两类数据：
 * 1. OAuth token（每次启动都尝试，profile 已有凭据则跳过）：影子 HOME 的
 *    `.gemini/antigravity-cli/antigravity-oauth-token` → `profile/antigravity-acp/antigravity-oauth-token`；
 * 2. 历史会话（一次性，落 marker 后不再执行）：`conversation_summaries.db` 行合并（INSERT OR IGNORE，
 *    不覆盖 profile 新建的会话）+ `conversations/*.db` 与 `brain/*` 目录按名合并（先 rename，跨盘回落复制）。
 *
 * 幂等：token 只在 profile 无凭据时写入；会话迁移由 marker 文件闸门，重跑不会重复搬运。
 */

const MIGRATION_VERSION = 1;
/** marker 落在 profile 根目录，profileDir 与 acpDir 同属 `<dataDir>/antigravity`。 */
const MARKER_FILE = "legacy-account-migration.json";
const CLI_APP_DIR = path.join(".gemini", "antigravity-cli");
const CLI_TOKEN_FILE = "antigravity-oauth-token";

export interface LegacyAgyMigrationOptions {
  /** `<dataDir>/antigravity/profile`。 */
  readonly profileDir: string;
  /** `<dataDir>/antigravity/profile/antigravity-acp`（托管版 app data dir）。 */
  readonly acpDir: string;
  /** 托管运行时认为「已登录」的 token 路径，第一个视为 1.5.x CLI 文件 token。 */
  readonly tokenPaths: readonly string[];
  /** 认证方式；只有 `oauth-personal` 才迁移文件 token（API Key 模式走 secret.json）。 */
  readonly authMethod: string;
  readonly accountsDir: string;
  readonly disabledAccountsDir: string;
  /** 优先采纳的账号（默认账号）。 */
  readonly preferredAccountId?: string | null;
  readonly log?: (message: string) => void;
}

export interface LegacyAgyMigrationResult {
  readonly sourceAccountId: string | null;
  readonly tokenAdopted: boolean;
  readonly conversationsMoved: number;
  readonly brainsMoved: number;
  readonly summariesMerged: number;
  /** 会话迁移已被 marker 跳过（token 阶段仍可能执行）。 */
  readonly conversationsSkipped: boolean;
  readonly markerPath: string;
}

function isFile(target: string): boolean {
  try {
    return fs.statSync(target).isFile();
  } catch {
    return false;
  }
}

function isDirectory(target: string): boolean {
  try {
    return fs.statSync(target).isDirectory();
  } catch {
    return false;
  }
}

function readDirSafe(target: string): fs.Dirent[] {
  try {
    return fs.readdirSync(target, { withFileTypes: true });
  } catch {
    return [];
  }
}

function fileSize(target: string): number {
  try {
    return fs.statSync(target).size;
  } catch {
    return 0;
  }
}

function hasCredentials(tokenPaths: readonly string[]): boolean {
  return tokenPaths.some((file) => isFile(file) && fileSize(file) > 2);
}

interface LegacyHome {
  readonly id: string;
  readonly homePath: string;
  readonly cliDir: string;
}

/**
 * 按「默认账号 → 启用账号 → 停用账号」的顺序挑第一个存在 `.gemini/antigravity-cli` 的旧影子 HOME。
 * 账号目录是 `<id>/` 布局，与 `listAgyAccounts` 一致。
 */
function pickLegacyHome(options: LegacyAgyMigrationOptions): LegacyHome | null {
  const homes: { id: string; homePath: string }[] = [];
  const seen = new Set<string>();
  const push = (id: string, homePath: string): void => {
    const resolved = path.resolve(homePath);
    if (seen.has(resolved)) return;
    seen.add(resolved);
    homes.push({ id, homePath: resolved });
  };

  const preferred = options.preferredAccountId?.trim();
  if (preferred) push(preferred, path.join(options.accountsDir, preferred));
  for (const root of [options.accountsDir, options.disabledAccountsDir]) {
    for (const entry of readDirSafe(root).sort((a, b) => a.name.localeCompare(b.name))) {
      if (!entry.isDirectory()) continue;
      push(entry.name, path.join(root, entry.name));
    }
  }

  for (const candidate of homes) {
    const cliDir = path.join(candidate.homePath, CLI_APP_DIR);
    if (isDirectory(cliDir)) return { id: candidate.id, homePath: candidate.homePath, cliDir };
  }
  return null;
}

/** 把影子 HOME 的 1.5.x 文件 token 复制成托管 profile 的凭据（原子写入 + 0600）。 */
function adoptCliToken(options: LegacyAgyMigrationOptions, cliDir: string): boolean {
  if (options.authMethod !== "oauth-personal") return false;
  if (hasCredentials(options.tokenPaths)) return false;
  const source = path.join(cliDir, CLI_TOKEN_FILE);
  if (!isFile(source) || fileSize(source) <= 2) return false;
  const target = options.tokenPaths[0];
  if (!target) return false;

  fs.mkdirSync(path.dirname(target), { recursive: true, mode: 0o700 });
  const tmp = `${target}.tmp-${process.pid}-${MIGRATION_VERSION}`;
  fs.copyFileSync(source, tmp);
  fs.chmodSync(tmp, 0o600);
  fs.renameSync(tmp, target);
  return true;
}

const SUMMARY_TABLE = "conversation_summaries";
const PARENTS_TABLE = "conversation_parents";
const LEGACY_SCHEMA = "legacy_migrate";
/** 目标库缺 parents 表时按 1.5.x 官方结构补建（与旧库一致，`WITHOUT ROWID` + 单列主键）。 */
const CREATE_PARENTS_SQL =
  "CREATE TABLE IF NOT EXISTS conversation_parents (conversation_id TEXT PRIMARY KEY, parent_id TEXT NOT NULL) WITHOUT ROWID";
/** 全部用字面量 SQL（表名不参与拼接），只把行内容交给 SQLite 自身的 INSERT…SELECT 处理。 */
const MERGE_SUMMARIES_SQL =
  "INSERT OR IGNORE INTO main.conversation_summaries SELECT * FROM legacy_migrate.conversation_summaries";
const MERGE_PARENTS_SQL =
  "INSERT OR IGNORE INTO main.conversation_parents SELECT * FROM legacy_migrate.conversation_parents";

type DbSchema = "main" | "legacy_migrate";

function tableExists(db: DatabaseSync, schema: DbSchema, table: string): boolean {
  const sql =
    schema === "main"
      ? "SELECT name FROM main.sqlite_master WHERE type = 'table' AND name = ?"
      : "SELECT name FROM legacy_migrate.sqlite_master WHERE type = 'table' AND name = ?";
  return db.prepare(sql).get(table) !== undefined;
}

/** 列名签名按列序号 `cid` 排序，确保 `INSERT … SELECT *` 的列位置完全一致。 */
function columnSignature(db: DatabaseSync, schema: DbSchema, table: string): string {
  const sql =
    schema === "main"
      ? "SELECT name FROM pragma_table_info(?, 'main') ORDER BY cid"
      : "SELECT name FROM pragma_table_info(?, 'legacy_migrate') ORDER BY cid";
  return (db.prepare(sql).all(table) as { name?: string }[])
    .map((row) => String(row.name ?? ""))
    .join(",");
}

function countRows(db: DatabaseSync, schema: DbSchema): number {
  const sql =
    schema === "main"
      ? "SELECT count(*) AS total FROM main.conversation_summaries"
      : "SELECT count(*) AS total FROM legacy_migrate.conversation_summaries";
  const row = db.prepare(sql).get() as { total?: number } | undefined;
  return Number(row?.total ?? 0);
}

/** 旧库把最近事务留在 WAL 里时先 checkpoint，避免只拷主库文件丢行；返回是否干净落盘。 */
function checkpointLegacyDatabase(legacyPath: string): boolean {
  let db: DatabaseSync | null = null;
  try {
    db = new DatabaseSync(legacyPath);
    db.exec("PRAGMA busy_timeout = 5000;");
    const row = db.prepare("PRAGMA wal_checkpoint(TRUNCATE)").get() as { busy?: unknown } | undefined;
    return Number(row?.busy ?? 0) === 0;
  } catch {
    return false;
  } finally {
    try {
      db?.close();
    } catch {
      /* ignore */
    }
  }
}

function adoptLegacyDatabase(legacyPath: string, targetPath: string): void {
  const checkpointed = checkpointLegacyDatabase(legacyPath);
  for (const sidecar of ["-wal", "-shm"]) {
    fs.rmSync(`${targetPath}${sidecar}`, { force: true });
  }
  const tmp = `${targetPath}.tmp-${process.pid}`;
  fs.copyFileSync(legacyPath, tmp);
  fs.chmodSync(tmp, 0o600);
  fs.renameSync(tmp, targetPath);
  // 若旧库被占用导致 WAL 未能完全 checkpoint，附带复制 -wal/-shm 避免丢最近事务
  if (!checkpointed) {
    for (const sidecar of ["-wal", "-shm"]) {
      const srcSidecar = `${legacyPath}${sidecar}`;
      if (isFile(srcSidecar)) {
        try {
          fs.copyFileSync(srcSidecar, `${targetPath}${sidecar}`);
        } catch {
          /* best effort */
        }
      }
    }
  }
}

/**
 * 把旧 `conversation_summaries.db` 的行并入 profile 的同名库。
 * - profile 还没有摘要表：直接接管旧库文件（不丢旧库的全文索引），返回旧库行数；
 * - 两侧结构一致：ATTACH 后 `INSERT OR IGNORE … SELECT *`，返回真实新增行数；
 * - 结构不一致：跳过并保留 profile 现有数据，由 agy 自身重建摘要。
 */
function mergeSummaries(targetPath: string, legacyPath: string): number {
  fs.mkdirSync(path.dirname(targetPath), { recursive: true, mode: 0o700 });

  let legacyRows = 0;
  const probe = new DatabaseSync(legacyPath, { readOnly: true });
  try {
    probe.exec("PRAGMA busy_timeout = 5000;");
    if (tableExists(probe, "main", SUMMARY_TABLE)) {
      legacyRows = Number(
        (probe.prepare("SELECT count(*) AS total FROM conversation_summaries").get() as { total?: number })
          ?.total ?? 0,
      );
    }
  } finally {
    probe.close();
  }

  const target = new DatabaseSync(targetPath);
  let adoptFile = false;
  try {
    target.exec("PRAGMA busy_timeout = 5000;");
    adoptFile = !tableExists(target, "main", SUMMARY_TABLE);
  } finally {
    target.close();
  }
  if (adoptFile) {
    adoptLegacyDatabase(legacyPath, targetPath);
    return legacyRows;
  }

  const mergeDb = new DatabaseSync(targetPath);
  try {
    mergeDb.exec("PRAGMA busy_timeout = 5000;");
    mergeDb.prepare("ATTACH DATABASE ? AS legacy_migrate").run(legacyPath);
    try {
      const before = countRows(mergeDb, "main");
      if (
        tableExists(mergeDb, LEGACY_SCHEMA, SUMMARY_TABLE) &&
        columnSignature(mergeDb, "main", SUMMARY_TABLE) ===
          columnSignature(mergeDb, LEGACY_SCHEMA, SUMMARY_TABLE)
      ) {
        mergeDb.exec(MERGE_SUMMARIES_SQL);
      }
      if (tableExists(mergeDb, LEGACY_SCHEMA, PARENTS_TABLE)) {
        if (!tableExists(mergeDb, "main", PARENTS_TABLE)) mergeDb.exec(CREATE_PARENTS_SQL);
        if (
          columnSignature(mergeDb, "main", PARENTS_TABLE) ===
          columnSignature(mergeDb, LEGACY_SCHEMA, PARENTS_TABLE)
        ) {
          mergeDb.exec(MERGE_PARENTS_SQL);
        }
      }
      return Math.max(0, countRows(mergeDb, "main") - before);
    } finally {
      mergeDb.exec("DETACH DATABASE legacy_migrate");
    }
  } finally {
    mergeDb.close();
  }
}

/**
 * 按名合并一个目录（`conversations/<id>.db|.meta` 或 `brain/<id>/`）：目标已有同名条目就跳过；
 * 对 `.db` 会先 checkpoint WAL 避免丢事务；同盘用 rename，跨盘经临时路径原子复制。
 */
function adoptDirectory(
  sourceDir: string,
  targetDir: string,
  accept: (entry: fs.Dirent) => boolean,
  options?: { readonly checkpointSqlite?: boolean },
): number {
  if (!isDirectory(sourceDir)) return 0;
  let adopted = 0;
  for (const entry of readDirSafe(sourceDir)) {
    if (!accept(entry)) continue;
    const source = path.join(sourceDir, entry.name);
    const target = path.join(targetDir, entry.name);
    if (fs.existsSync(target)) continue;
    if (options?.checkpointSqlite && entry.isFile() && entry.name.endsWith(".db")) {
      checkpointLegacyDatabase(source);
    }
    try {
      fs.mkdirSync(targetDir, { recursive: true, mode: 0o700 });
      fs.renameSync(source, target);
      adopted += 1;
    } catch {
      const tmpTarget = `${target}.tmp-${process.pid}`;
      try {
        fs.rmSync(tmpTarget, { recursive: true, force: true });
        fs.cpSync(source, tmpTarget, { recursive: entry.isDirectory(), force: true });
        fs.renameSync(tmpTarget, target);
        adopted += 1;
      } catch {
        try {
          fs.rmSync(tmpTarget, { recursive: true, force: true });
        } catch {
          /* ignore */
        }
      }
    }
  }
  return adopted;
}

function writeMarkerAtomic(markerPath: string, payload: Record<string, unknown>): void {
  fs.mkdirSync(path.dirname(markerPath), { recursive: true, mode: 0o700 });
  const tmp = `${markerPath}.tmp-${process.pid}`;
  try {
    fs.writeFileSync(tmp, `${JSON.stringify(payload, null, 2)}\n`, { mode: 0o600 });
    fs.chmodSync(tmp, 0o600);
    fs.renameSync(tmp, markerPath);
  } catch (err) {
    try {
      fs.rmSync(tmp, { force: true });
    } catch {
      /* ignore */
    }
    throw err;
  }
}

export function runLegacyAgyMigration(options: LegacyAgyMigrationOptions): LegacyAgyMigrationResult {
  const markerPath = path.join(options.profileDir, MARKER_FILE);
  const alreadyMigrated = isFile(markerPath);
  const result = {
    sourceAccountId: null as string | null,
    tokenAdopted: false,
    conversationsMoved: 0,
    brainsMoved: 0,
    summariesMerged: 0,
    conversationsSkipped: alreadyMigrated,
    markerPath,
  };

  try {
    const legacy = pickLegacyHome(options);
    if (!legacy) return result;
    result.sourceAccountId = legacy.id;

    // 一旦已迁移（落盘 marker），不再重复采纳旧 token，避免用户显式登出后重启又被静默重新登录
    if (alreadyMigrated) return result;

    if (adoptCliToken(options, legacy.cliDir)) {
      result.tokenAdopted = true;
      options.log?.(`已采纳旧账号 ${legacy.id} 的 OAuth token 到单实例 profile`);
    }

    const legacySummaries = path.join(legacy.cliDir, "conversation_summaries.db");
    const tracked = { ...result };
    if (isFile(legacySummaries)) {
      tracked.summariesMerged = mergeSummaries(
        path.join(options.acpDir, "conversation_summaries.db"),
        legacySummaries,
      );
    }
    tracked.conversationsMoved = adoptDirectory(
      path.join(legacy.cliDir, "conversations"),
      path.join(options.acpDir, "conversations"),
      (entry) => entry.isFile() && (entry.name.endsWith(".db") || entry.name.endsWith(".meta")),
      { checkpointSqlite: true },
    );
    tracked.brainsMoved = adoptDirectory(
      path.join(legacy.cliDir, "brain"),
      path.join(options.acpDir, "brain"),
      (entry) => entry.isDirectory(),
    );

    if (
      tracked.tokenAdopted ||
      tracked.summariesMerged > 0 ||
      tracked.conversationsMoved > 0 ||
      tracked.brainsMoved > 0
    ) {
      writeMarkerAtomic(markerPath, {
        version: MIGRATION_VERSION,
        migratedAt: new Date().toISOString(),
        sourceAccountId: legacy.id,
        tokenAdopted: tracked.tokenAdopted,
        summariesMerged: tracked.summariesMerged,
        conversationsMoved: tracked.conversationsMoved,
        brainsMoved: tracked.brainsMoved,
      });
      if (tracked.summariesMerged > 0 || tracked.conversationsMoved > 0 || tracked.brainsMoved > 0) {
        options.log?.(
          `已并入旧账号 ${legacy.id} 的历史：摘要 +${tracked.summariesMerged} 会话 +${tracked.conversationsMoved} brain +${tracked.brainsMoved}`,
        );
      }
      return {
        ...result,
        conversationsSkipped: false,
        summariesMerged: tracked.summariesMerged,
        conversationsMoved: tracked.conversationsMoved,
        brainsMoved: tracked.brainsMoved,
      };
    }
    return { ...result, conversationsSkipped: false };
  } catch (err) {
    options.log?.(
      `旧账号状态迁移失败（不影响启动）：${err instanceof Error ? err.message : String(err)}`,
    );
    return result;
  }
}
