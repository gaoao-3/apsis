import fs from "node:fs";
import path from "node:path";

/**
 * Antigravity 编辑工具（`replace_file_content` / `multi_replace_file_content`）实时 Diff 行号定位器
 * （参考 T3 Code `AntigravityEditLocation.ts`，零外部依赖实现）。
 *
 * Antigravity 在 `tool_call` 中通常只提供裸的 `TargetContent` / `ReplacementContent` 片段，
 * 不带真实文件行号的 unified diff。本模块在 `pending` / 首次收到未完成编辑帧时趁原文件尚未落盘
 * 读取小文件（<= 1MB），在 `StartLine..EndLine` 范围内查找唯一整行匹配并合成标准 unified diff。
 */

const PRE_EDIT_FILE_LIMIT = 1024 * 1024;
const EDIT_DIFF_BUDGET = 1_000;
const EDIT_TEXT_BUDGET = 256 * 1024;
const MAX_LCS_CELLS = 200_000;
const CONTEXT_LINES = 3;
const MAX_NORMALIZE_DEPTH = 12;
const DANGEROUS_KEYS = new Set(["__proto__", "constructor", "prototype"]);

export const AGY_EDIT_DIFF_OMITTED = Symbol("AgyEditDiffOmitted");
const SNIPPET_LABEL = " snippet, line unknown";

export function isAgySnippetPatch(patch: string): boolean {
  return /^@@ .* @@.*$/m.exec(patch)?.[0].endsWith(SNIPPET_LABEL) === true;
}

interface ReplacementChunk {
  readonly TargetContent: string;
  readonly ReplacementContent: string;
  readonly StartLine?: number;
  readonly EndLine?: number;
}

interface DiffHunk {
  readonly oldStart: number;
  readonly oldLines: number;
  readonly newStart: number;
  readonly newLines: number;
  readonly lines: readonly string[];
}

const PASCAL_KEYS: Readonly<Record<string, string>> = {
  replacement_chunks: "ReplacementChunks",
  target_content: "TargetContent",
  replacement_content: "ReplacementContent",
  start_line: "StartLine",
  end_line: "EndLine",
};

function toPositiveInt(value: unknown): number | undefined {
  return typeof value === "number" && Number.isInteger(value) && value > 0 ? value : undefined;
}

function normalizePascalKeys(value: unknown, depth = 0): unknown {
  if (depth > MAX_NORMALIZE_DEPTH) return undefined;
  if (Array.isArray(value)) return value.map((item) => normalizePascalKeys(item, depth + 1));
  if (typeof value !== "object" || value === null) return value;
  const fields = value as Record<string, unknown>;
  const result: Record<string, unknown> = Object.create(null);
  for (const [key, entry] of Object.entries(fields)) {
    if (DANGEROUS_KEYS.has(key)) continue;
    const pascal = PASCAL_KEYS[key];
    if (pascal === undefined) {
      if (!(key in result)) result[key] = normalizePascalKeys(entry, depth + 1);
    } else if (fields[pascal] == null) {
      result[pascal] = normalizePascalKeys(entry, depth + 1);
    }
  }
  return result;
}

function parseChunk(value: unknown): ReplacementChunk | null {
  if (typeof value !== "object" || value === null) return null;
  const obj = value as Record<string, unknown>;
  if (typeof obj.TargetContent !== "string" || typeof obj.ReplacementContent !== "string") {
    return null;
  }
  return {
    TargetContent: obj.TargetContent,
    ReplacementContent: obj.ReplacementContent,
    StartLine: toPositiveInt(obj.StartLine),
    EndLine: toPositiveInt(obj.EndLine),
  };
}

function parseEditChunks(rawInput: unknown): readonly ReplacementChunk[] | null {
  const normalized = normalizePascalKeys(rawInput);
  if (typeof normalized !== "object" || normalized === null) return null;
  const obj = normalized as Record<string, unknown>;
  if (Array.isArray(obj.ReplacementChunks) && obj.ReplacementChunks.length > 0) {
    const out: ReplacementChunk[] = [];
    for (const item of obj.ReplacementChunks) {
      const parsed = parseChunk(item);
      if (!parsed) return null;
      out.push(parsed);
    }
    return out;
  }
  const single = parseChunk(obj);
  return single ? [single] : null;
}

/** 趁编辑尚未落盘读取原文件（仅限 <= 1MB 的普通非软链文件，并支持限制在允许的工作区根内）。 */
export function readAgyPreEditFile(filePath: string, allowedRoots?: readonly string[]): string | undefined {
  try {
    const resolvedPath =
      !path.isAbsolute(filePath) && allowedRoots && allowedRoots.length > 0
        ? path.resolve(allowedRoots[0]!, filePath)
        : path.resolve(filePath);
    const lstat = fs.lstatSync(resolvedPath);
    if (!lstat.isFile() || lstat.isSymbolicLink() || lstat.size > PRE_EDIT_FILE_LIMIT) {
      return undefined;
    }
    if (allowedRoots && allowedRoots.length > 0) {
      const realTarget = fs.realpathSync(resolvedPath);
      const insideAllowed = allowedRoots.some((root) => {
        try {
          const realRoot = fs.realpathSync(root);
          return realTarget === realRoot || realTarget.startsWith(`${realRoot}${path.sep}`);
        } catch {
          return false;
        }
      });
      if (!insideAllowed) return undefined;
    }
    return fs.readFileSync(resolvedPath, "utf8");
  } catch {
    return undefined;
  }
}

/** 在 `from..to` 范围内查找片段的唯一整行匹配起始行（1-indexed）。 */
function uniqueStartLine(
  text: string | undefined,
  snippet: string,
  from = 1,
  to = Number.POSITIVE_INFINITY,
): number | undefined {
  if (text === undefined || snippet === "") return undefined;
  let found: { readonly line: number; readonly whole: boolean } | undefined;
  let line = 1;
  let lineStart = 0;
  let nextBreak = text.indexOf("\n");
  for (let index = text.indexOf(snippet); index !== -1; index = text.indexOf(snippet, index + 1)) {
    while (nextBreak !== -1 && nextBreak < index) {
      line += 1;
      lineStart = nextBreak + 1;
      nextBreak = text.indexOf("\n", lineStart);
    }
    if (line > to) break;
    if (line < from) continue;
    if (found !== undefined) return undefined;
    const end = index + snippet.length;
    const whole =
      index === lineStart && (end === text.length || snippet.endsWith("\n") || text[end] === "\n");
    found = { line, whole };
  }
  return found?.whole === true ? found.line : undefined;
}

function splitLines(text: string): string[] {
  if (text === "") return [];
  const normalized = text.replaceAll("\r\n", "\n");
  const lines = normalized.endsWith("\n")
    ? normalized.slice(0, -1).split("\n")
    : normalized.split("\n");
  return lines;
}

type EditOp = { readonly kind: " " | "-" | "+"; readonly line: string };

/** 零依赖行级 LCS diff；超出矩阵上限时返回 undefined 交由外层省略预览。 */
function computeLineOps(oldLines: readonly string[], newLines: readonly string[]): EditOp[] | undefined {
  // 先裁剪公共前后缀，大幅缩小 DP 矩阵
  let prefix = 0;
  while (prefix < oldLines.length && prefix < newLines.length && oldLines[prefix] === newLines[prefix]) {
    prefix += 1;
  }
  let suffix = 0;
  while (
    suffix < oldLines.length - prefix &&
    suffix < newLines.length - prefix &&
    oldLines[oldLines.length - 1 - suffix] === newLines[newLines.length - 1 - suffix]
  ) {
    suffix += 1;
  }

  const midOld = oldLines.slice(prefix, oldLines.length - suffix);
  const midNew = newLines.slice(prefix, newLines.length - suffix);
  const m = midOld.length;
  const n = midNew.length;
  if (m * n > MAX_LCS_CELLS) return undefined;

  const ops: EditOp[] = [];
  for (let i = 0; i < prefix; i += 1) ops.push({ kind: " ", line: oldLines[i]! });

  if (m === 0) {
    for (const line of midNew) ops.push({ kind: "+", line });
  } else if (n === 0) {
    for (const line of midOld) ops.push({ kind: "-", line });
  } else {
    // 反向 DP 构造 LCS 表，便于正向回溯
    const cols = n + 1;
    const dp = new Int32Array((m + 1) * cols);
    for (let i = m - 1; i >= 0; i -= 1) {
      const row = i * cols;
      const nextRow = (i + 1) * cols;
      for (let j = n - 1; j >= 0; j -= 1) {
        if (midOld[i] === midNew[j]) {
          dp[row + j] = dp[nextRow + j + 1]! + 1;
        } else {
          const down = dp[nextRow + j]!;
          const right = dp[row + j + 1]!;
          dp[row + j] = down >= right ? down : right;
        }
      }
    }
    let i = 0;
    let j = 0;
    while (i < m && j < n) {
      if (midOld[i] === midNew[j]) {
        ops.push({ kind: " ", line: midOld[i]! });
        i += 1;
        j += 1;
      } else if (dp[(i + 1) * cols + j]! >= dp[i * cols + j + 1]!) {
        ops.push({ kind: "-", line: midOld[i]! });
        i += 1;
      } else {
        ops.push({ kind: "+", line: midNew[j]! });
        j += 1;
      }
    }
    while (i < m) {
      ops.push({ kind: "-", line: midOld[i]! });
      i += 1;
    }
    while (j < n) {
      ops.push({ kind: "+", line: midNew[j]! });
      j += 1;
    }
  }

  for (let i = oldLines.length - suffix; i < oldLines.length; i += 1) {
    ops.push({ kind: " ", line: oldLines[i]! });
  }
  return ops;
}

function buildSnippetHunks(
  oldText: string,
  newText: string,
  maxChangedLines: number,
): DiffHunk[] | undefined {
  const oldLines = splitLines(oldText);
  const newLines = splitLines(newText);
  const ops = computeLineOps(oldLines, newLines);
  if (!ops) return undefined;

  let changedCount = 0;
  for (const op of ops) {
    if (op.kind !== " ") changedCount += 1;
  }
  if (changedCount === 0) return [];
  if (changedCount > maxChangedLines) return undefined;

  // 按 CONTEXT_LINES 将变更分组为 hunks
  const changeIndices: number[] = [];
  for (let idx = 0; idx < ops.length; idx += 1) {
    if (ops[idx]!.kind !== " ") changeIndices.push(idx);
  }
  const ranges: Array<{ start: number; end: number }> = [];
  for (const idx of changeIndices) {
    const start = Math.max(0, idx - CONTEXT_LINES);
    const end = Math.min(ops.length - 1, idx + CONTEXT_LINES);
    const prev = ranges[ranges.length - 1];
    if (prev && start <= prev.end + 1) {
      prev.end = Math.max(prev.end, end);
    } else {
      ranges.push({ start, end });
    }
  }

  // 计算每个 op 对应的 1-indexed 行号前缀
  const oldPos = new Int32Array(ops.length + 1);
  const newPos = new Int32Array(ops.length + 1);
  let curOld = 1;
  let curNew = 1;
  for (let i = 0; i < ops.length; i += 1) {
    oldPos[i] = curOld;
    newPos[i] = curNew;
    const kind = ops[i]!.kind;
    if (kind !== "+") curOld += 1;
    if (kind !== "-") curNew += 1;
  }
  oldPos[ops.length] = curOld;
  newPos[ops.length] = curNew;

  return ranges.map(({ start, end }) => {
    let hunkOldLines = 0;
    let hunkNewLines = 0;
    const lines: string[] = [];
    for (let i = start; i <= end; i += 1) {
      const op = ops[i]!;
      if (op.kind !== "+") hunkOldLines += 1;
      if (op.kind !== "-") hunkNewLines += 1;
      lines.push(`${op.kind}${op.line}`);
    }
    return {
      oldStart: hunkOldLines === 0 ? Math.max(0, oldPos[start]! - 1) : oldPos[start]!,
      oldLines: hunkOldLines,
      newStart: hunkNewLines === 0 ? Math.max(0, newPos[start]! - 1) : newPos[start]!,
      newLines: hunkNewLines,
      lines,
    };
  });
}

function formatHunks(
  filePath: string,
  hunks: readonly DiffHunk[],
  headerSuffix = "",
): string {
  if (hunks.length === 0) return "";
  const out = [`--- ${filePath}`, `+++ ${filePath}`];
  for (const hunk of hunks) {
    const oldSpan = hunk.oldLines === 1 ? `${hunk.oldStart}` : `${hunk.oldStart},${hunk.oldLines}`;
    const newSpan = hunk.newLines === 1 ? `${hunk.newStart}` : `${hunk.newStart},${hunk.newLines}`;
    out.push(`@@ -${oldSpan} +${newSpan} @@${headerSuffix}`);
    out.push(...hunk.lines);
  }
  return out.join("\n");
}

/** 从 `rawInput` / `locations` 提取编辑目标文件路径。 */
export function extractAgyEditTargetPath(rawInput: unknown, locations?: unknown): string | undefined {
  if (Array.isArray(locations)) {
    for (const loc of locations) {
      if (typeof loc === "object" && loc !== null && typeof (loc as { path?: unknown }).path === "string") {
        const p = (loc as { path: string }).path.trim();
        if (p) return p;
      }
    }
  }
  if (typeof rawInput === "object" && rawInput !== null) {
    const obj = rawInput as Record<string, unknown>;
    const candidate =
      obj.TargetFile ?? obj.target_file ?? obj.AbsolutePath ?? obj.absolute_path ?? obj.Path ?? obj.path;
    if (typeof candidate === "string" && candidate.trim()) return candidate.trim();
  }
  return undefined;
}

/**
 * 把 Antigravity 的 `replace_file_content` / `multi_replace_file_content` 入参合成为带真实行号的 unified diff。
 * 仅在编辑尚未落盘（`pending` / 首次 `in_progress`）时传入 `readPreEditFile`。
 */
export function buildAgyEditPatch(input: {
  readonly path: string;
  readonly rawInput: unknown;
  readonly locations?: unknown;
  readonly readPreEditFile?: ((filePath: string) => string | undefined) | undefined;
}): string | typeof AGY_EDIT_DIFF_OMITTED | undefined {
  const listed = parseEditChunks(input.rawInput);
  if (!listed) return undefined;

  let announcedLine: number | undefined;
  if (Array.isArray(input.locations) && input.locations.length > 0) {
    const first = input.locations[0];
    if (typeof first === "object" && first !== null) {
      announcedLine = toPositiveInt((first as { line?: unknown }).line);
    }
  }

  const chunks = listed.map((chunk) => ({
    ...chunk,
    StartLine: chunk.StartLine ?? (listed.length === 1 ? announcedLine : undefined),
    EndLine: chunk.EndLine,
  }));

  const textSize = chunks.reduce(
    (sum, chunk) => sum + chunk.TargetContent.length + chunk.ReplacementContent.length,
    0,
  );
  if (textSize > EDIT_TEXT_BUDGET) return AGY_EDIT_DIFF_OMITTED;

  let budget = EDIT_DIFF_BUDGET;
  let fileContent: string | undefined;
  let fileRead = false;
  const placed: Array<{ readonly start: number; readonly hunks: readonly DiffHunk[] }> = [];
  const snippets: DiffHunk[] = [];

  for (const chunk of chunks) {
    const targetEndsLine = chunk.TargetContent.endsWith("\n");
    if (
      chunk.ReplacementContent === ""
        ? !targetEndsLine
        : targetEndsLine !== chunk.ReplacementContent.endsWith("\n")
    ) {
      return AGY_EDIT_DIFF_OMITTED;
    }

    const hunks = buildSnippetHunks(chunk.TargetContent, chunk.ReplacementContent, budget);
    if (hunks === undefined || (hunks.length === 0 && chunk.TargetContent !== chunk.ReplacementContent)) {
      return AGY_EDIT_DIFF_OMITTED;
    }
    const changed = hunks.reduce(
      (sum, h) => sum + h.lines.filter((l) => l.startsWith("+") || l.startsWith("-")).length,
      0,
    );
    budget -= changed;
    if (budget < 0) return AGY_EDIT_DIFF_OMITTED;

    let start: number | undefined;
    if (input.readPreEditFile) {
      if (!fileRead) {
        fileContent = input.readPreEditFile(input.path)?.replaceAll("\r\n", "\n");
        fileRead = true;
      }
      start = uniqueStartLine(
        fileContent,
        chunk.TargetContent.replaceAll("\r\n", "\n"),
        chunk.StartLine,
        chunk.EndLine,
      );
    }

    if (start === undefined) snippets.push(...hunks);
    else placed.push({ start, hunks });
  }

  // 不混排已定位与未定位 hunk，避免未定位 hunk 误标成第 1 行。
  if (placed.length > 0 && snippets.length > 0) return AGY_EDIT_DIFF_OMITTED;

  if (placed.length > 0) {
    let shift = 0;
    const placedHunks = [...placed]
      .sort((a, b) => a.start - b.start)
      .flatMap(({ start, hunks }) => {
        const shifted = hunks.map((hunk) => ({
          ...hunk,
          oldStart: hunk.oldStart + start - 1,
          newStart: hunk.newStart + start - 1 + shift,
        }));
        for (const hunk of hunks) shift += hunk.newLines - hunk.oldLines;
        return shifted;
      });
    return formatHunks(input.path, placedHunks) || undefined;
  }

  return formatHunks(input.path, snippets, SNIPPET_LABEL) || undefined;
}
