/**
 * Antigravity 工具 Payload 深度清洗、命令字段归一化与安全警告解析
 * （参考 T3 Code `AntigravityProtocol.ts`）。
 *
 * 解决三个工程痛点：
 * 1. 大型 `tool_call` / `tool_call_update` 中夹带的 `data:image/`、base64 `blob`、重复 `formatted_output`
 *    会撑爆 SQLite、SSE 广播和移动端渲染内存；
 * 2. V8 substring/slice 会钉住原始超大 JSON 字符串导致内存缓慢泄漏，截断时断开切片引用；
 * 3. `agy` 原生工具对命令/目录/输出/退出码使用多种命名变体（PascalCase/camelCase/snake_case），
 *    以及权限选项 `_meta["agy.security.warning"]` 需透传到审批卡片。
 */

export const AGY_TOOL_TEXT_LIMIT = 8_000;
export const AGY_TOOL_TEXT_TRUNCATED = "[输出过长已截断]\n";
const DEFAULT_MAX_NODES = 512;
const DEFAULT_MAX_TOTAL_TEXT = 64_000;
const MAX_DEPTH = 12;
const SECURITY_WARNING_META_KEY = "agy.security.warning";
const WARNING_TEXT_LIMIT = 512;

/** 断开 V8 sliced string 对原始超大字符串的底层引用。 */
export function copyBoundedText(text: string): string {
  return Buffer.from(text, "utf16le").toString("utf16le");
}

/** 从头部截断且不劈裂 UTF-16 代理对（避免 emoji/生僻字出现半个孤立代理码元）。 */
export function sliceUtf16SafeHead(text: string, maxLen: number): string {
  if (maxLen <= 0) return "";
  if (text.length <= maxLen) return text;
  let end = maxLen;
  const last = text.charCodeAt(end - 1);
  if (last >= 0xd800 && last <= 0xdbff) {
    end -= 1;
  }
  return text.slice(0, end);
}

/** 从尾部保留且不劈裂 UTF-16 代理对（#38837 / #39697）。 */
export function sliceUtf16SafeTail(text: string, maxLen: number): string {
  if (maxLen <= 0) return "";
  if (text.length <= maxLen) return text;
  let start = text.length - maxLen;
  const first = text.charCodeAt(start);
  if (first >= 0xdc00 && first <= 0xdfff) {
    start += 1;
  }
  return text.slice(start);
}

/** 截断超长工具文本（保留尾部，因为报错通常在末尾），断开切片引用并保持合法 Unicode。 */
export function boundAgyToolText(text: string, limit = AGY_TOOL_TEXT_LIMIT): string {
  if (text.length <= limit) return text;
  return copyBoundedText(`${AGY_TOOL_TEXT_TRUNCATED}${sliceUtf16SafeTail(text, limit)}`);
}

interface PayloadBudget {
  nodes: number;
  text: number;
}

function sanitizeValue(value: unknown, budget: PayloadBudget, depth: number, stringLimit: number): unknown {
  if (depth > MAX_DEPTH || budget.nodes-- <= 0) {
    return undefined;
  }
  if (typeof value === "string") {
    if (/^data:image\//i.test(value) || budget.text <= 0) {
      return undefined;
    }
    const text = boundAgyToolText(value, Math.min(stringLimit, budget.text));
    budget.text -= text.length;
    return text;
  }
  if (Array.isArray(value)) {
    const result: unknown[] = [];
    for (const entry of value) {
      if (budget.nodes <= 0) break;
      const sanitized = sanitizeValue(entry, budget, depth + 1, stringLimit);
      if (sanitized !== undefined) result.push(sanitized);
    }
    return result;
  }
  if (typeof value !== "object" || value === null) {
    return value;
  }

  const record = value as Record<string, unknown>;
  const entries: Array<readonly [string, unknown]> = [];
  for (const [key, entry] of Object.entries(record)) {
    if (budget.nodes <= 0) break;
    // 剥离内联图片 base64 与冗余的 formatted_output 副本
    if (
      (record.type === "image" && (key === "data" || key === "blob")) ||
      (key === "blob" && typeof record.mimeType === "string" && record.mimeType.startsWith("image/")) ||
      ((key === "formatted_output" || key === "formattedOutput") &&
        (entry === record.combinedOutput || entry === record.combined_output))
    ) {
      continue;
    }
    const sanitized = sanitizeValue(entry, budget, depth + 1, stringLimit);
    if (sanitized !== undefined) entries.push([key, sanitized]);
  }
  return Object.fromEntries(entries);
}

/** 对工具入参/出参/内容数组执行节点数与总文本预算递归清洗。 */
export function sanitizeAgyToolPayload(
  payload: unknown,
  options: { readonly maxNodes?: number; readonly maxTotalText?: number; readonly stringLimit?: number } = {},
): unknown {
  const budget: PayloadBudget = {
    nodes: options.maxNodes ?? DEFAULT_MAX_NODES,
    text: options.maxTotalText ?? DEFAULT_MAX_TOTAL_TEXT,
  };
  return sanitizeValue(payload, budget, 0, options.stringLimit ?? AGY_TOOL_TEXT_LIMIT);
}

function readStringField(record: Record<string, unknown>, keys: readonly string[]): string | undefined {
  for (const key of keys) {
    const value = record[key];
    if (typeof value === "string" && value.trim()) return value.trim();
  }
  return undefined;
}

function readIntField(record: Record<string, unknown>, keys: readonly string[]): number | undefined {
  for (const key of keys) {
    const value = record[key];
    if (typeof value === "number" && Number.isInteger(value)) return value;
  }
  return undefined;
}

/** 统一提取命令类工具的命令行字符串（兼容 PascalCase / camelCase / snake_case）。 */
export function extractAgyCommandLine(rawInput: unknown, rawOutput?: unknown): string | undefined {
  const keys = ["CommandLine", "command_line", "commandLine", "command"] as const;
  if (typeof rawInput === "object" && rawInput !== null) {
    const found = readStringField(rawInput as Record<string, unknown>, keys);
    if (found) return found;
  }
  if (typeof rawOutput === "object" && rawOutput !== null) {
    return readStringField(rawOutput as Record<string, unknown>, keys);
  }
  return undefined;
}

/** 统一提取工具输出文本（兼容 output / combinedOutput / combined_output / stdout+stderr / 纯字符串）。 */
export function extractAgyToolOutputText(rawOutput: unknown): string | undefined {
  if (typeof rawOutput === "string") {
    return rawOutput.length > 0 ? rawOutput : undefined;
  }
  if (typeof rawOutput !== "object" || rawOutput === null) return undefined;
  const record = rawOutput as Record<string, unknown>;
  const direct = readStringField(record, ["output", "combinedOutput", "combined_output"]);
  const exitCode = readIntField(record, ["exitCode", "exit_code"]);
  if (direct) {
    return exitCode !== undefined && exitCode !== 0 && !/exit\s*code/i.test(direct)
      ? `${direct}\n[exitCode=${exitCode}]`
      : direct;
  }
  const stdout = typeof record.stdout === "string" ? record.stdout.trim() : "";
  const stderr = typeof record.stderr === "string" ? record.stderr.trim() : "";
  const combined = [stdout, stderr].filter(Boolean).join("\n");
  if (combined) {
    return exitCode !== undefined && exitCode !== 0 ? `${combined}\n[exitCode=${exitCode}]` : combined;
  }
  if (exitCode !== undefined && exitCode !== 0) {
    return `[exitCode=${exitCode}]`;
  }
  return undefined;
}

/**
 * 提取权限请求选项上的 `_meta["agy.security.warning"]`（例如 shell/web `allow_always` 的风险提示）。
 */
export function extractAgySecurityWarnings(
  options: readonly { readonly optionId?: string; readonly name?: string; readonly kind?: string; readonly _meta?: unknown }[] | undefined,
): string[] {
  if (!options || options.length === 0) return [];
  const seen = new Set<string>();
  const warnings: string[] = [];
  for (const option of options) {
    const meta = option._meta;
    if (typeof meta !== "object" || meta === null) continue;
    const rawWarning = (meta as Record<string, unknown>)[SECURITY_WARNING_META_KEY];
    if (typeof rawWarning !== "object" || rawWarning === null) continue;
    const warning = rawWarning as { title?: unknown; message?: unknown };
    const text =
      (typeof warning.message === "string" && warning.message.trim()) ||
      (typeof warning.title === "string" && warning.title.trim()) ||
      "";
    if (!text) continue;
    const bounded =
      text.length > WARNING_TEXT_LIMIT
        ? copyBoundedText(`${sliceUtf16SafeHead(text, WARNING_TEXT_LIMIT - 3)}...`)
        : text;
    if (seen.has(bounded)) continue;
    seen.add(bounded);
    warnings.push(bounded);
  }
  return warnings;
}
