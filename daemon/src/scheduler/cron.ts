// 轻量标准 5 字段 Cron 表达式解析器（分 时 日 月 周）。
// 支持：`*`、`*/n`、`a`、`a-b`、`a-b/n` 以及逗号组合，周一~周日支持 `0` 与 `7` 均表示周日。

export interface ParsedCron {
  readonly expr: string;
  readonly minutes: ReadonlySet<number>;
  readonly hours: ReadonlySet<number>;
  readonly daysOfMonth: ReadonlySet<number>;
  readonly months: ReadonlySet<number>;
  readonly daysOfWeek: ReadonlySet<number>;
}

function parseField(raw: string, min: number, max: number, normalizeDow = false): Set<number> {
  const out = new Set<number>();
  const parts = raw.split(",").map((p) => p.trim()).filter(Boolean);
  if (parts.length === 0) {
    throw new Error(`Cron 字段为空：${raw}`);
  }
  for (const part of parts) {
    const [rangePart, stepRaw] = part.split("/");
    const step = stepRaw !== undefined ? Number(stepRaw) : 1;
    if (!Number.isInteger(step) || step <= 0) {
      throw new Error(`非法步长：${part}`);
    }
    let start: number;
    let end: number;
    if (rangePart === "*") {
      start = min;
      end = max;
    } else if (rangePart!.includes("-")) {
      const [sRaw, eRaw] = rangePart!.split("-");
      start = Number(sRaw);
      end = Number(eRaw);
      if (!Number.isInteger(start) || !Number.isInteger(end) || start > end) {
        throw new Error(`非法区间：${part}`);
      }
    } else {
      const val = Number(rangePart);
      if (!Number.isInteger(val)) {
        throw new Error(`非法数值：${part}`);
      }
      start = val;
      end = stepRaw !== undefined ? max : val;
    }
    const maxBound = normalizeDow ? 7 : max;
    if (start < min || end > maxBound) {
      throw new Error(`数值超出范围 [${min}-${maxBound}]：${part}`);
    }
    for (let v = start; v <= end; v += step) {
      out.add(normalizeDow && v === 7 ? 0 : v);
    }
  }
  return out;
}

export function parseCronExpression(expr: string): ParsedCron {
  const clean = expr.trim().replace(/\s+/g, " ");
  const fields = clean.split(" ");
  if (fields.length !== 5) {
    throw new Error("Cron 表达式必须包含 5 个字段（分 时 日 月 周），例如 '0 8 * * *'");
  }
  return {
    expr: clean,
    minutes: parseField(fields[0]!, 0, 59),
    hours: parseField(fields[1]!, 0, 23),
    daysOfMonth: parseField(fields[2]!, 1, 31),
    months: parseField(fields[3]!, 1, 12),
    daysOfWeek: parseField(fields[4]!, 0, 6, true),
  };
}

export function matchesCron(parsed: ParsedCron, date: Date): boolean {
  return (
    parsed.minutes.has(date.getMinutes()) &&
    parsed.hours.has(date.getHours()) &&
    parsed.daysOfMonth.has(date.getDate()) &&
    parsed.months.has(date.getMonth() + 1) &&
    parsed.daysOfWeek.has(date.getDay())
  );
}

/**
 * 计算严格晚于 `after` 的下一次触发时间（最多向前搜索 4 个闰年周期以覆盖 2 月 29 日，
 * 并用真实日历时间上限截断，避免 `0 0 31 2 *` 等非法日期空转 52 万次）。
 */
export function computeNextRunAt(expr: string, after: Date = new Date()): Date | null {
  const parsed = parseCronExpression(expr);
  const cursor = new Date(after.getTime());
  cursor.setSeconds(0, 0);
  cursor.setMinutes(cursor.getMinutes() + 1);

  const maxTimeMs = after.getTime() + 4 * 366 * 24 * 60 * 60 * 1000;
  const maxSteps = 366 * 24 * 60;
  for (let i = 0; i < maxSteps && cursor.getTime() <= maxTimeMs; i += 1) {
    if (!parsed.months.has(cursor.getMonth() + 1)) {
      cursor.setMonth(cursor.getMonth() + 1, 1);
      cursor.setHours(0, 0, 0, 0);
      continue;
    }
    if (!parsed.daysOfMonth.has(cursor.getDate()) || !parsed.daysOfWeek.has(cursor.getDay())) {
      cursor.setDate(cursor.getDate() + 1);
      cursor.setHours(0, 0, 0, 0);
      continue;
    }
    if (!parsed.hours.has(cursor.getHours())) {
      cursor.setHours(cursor.getHours() + 1, 0, 0, 0);
      continue;
    }
    if (parsed.minutes.has(cursor.getMinutes())) {
      return new Date(cursor.getTime());
    }
    cursor.setMinutes(cursor.getMinutes() + 1);
  }
  return null;
}
