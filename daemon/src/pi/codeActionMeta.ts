import path from "node:path";

export interface UnifiedDiffLine {
  readonly text: string;
  readonly type: "unchanged" | "insert" | "delete";
}

export interface PiCodeActionEnrichment {
  readonly path: string;
  readonly action: "create" | "edit" | "delete";
  readonly additions: number;
  readonly deletions: number;
  readonly diffLines: readonly UnifiedDiffLine[];
}

const PI_EDIT_TOOL_NAMES = new Set([
  "edit",
  "edit_file",
  "replace_file_content",
  "multi_replace_file_content",
  "replace",
  "replace_match",
  "insert",
  "copy",
  "move",
  "undo_last_change",
]);
const PI_WRITE_TOOL_NAMES = new Set(["write", "write_file", "write_to_file", "create_file"]);
const PI_DELETE_TOOL_NAMES = new Set(["delete_file", "delete", "remove_file"]);

const MAX_DIFF_LINES = 140;
const MAX_LINE_CHARS = 320;
const MAX_LCS_CELLS = 120_000;

export function isPiCodeActionTool(toolName: string): boolean {
  const norm = toolName.trim().toLowerCase();
  return PI_EDIT_TOOL_NAMES.has(norm) || PI_WRITE_TOOL_NAMES.has(norm) || PI_DELETE_TOOL_NAMES.has(norm);
}

export function isPiWriteTool(toolName: string): boolean {
  return PI_WRITE_TOOL_NAMES.has(toolName.trim().toLowerCase());
}

export function extractPiCodeActionPath(args: Record<string, unknown>): string | null {
  const raw =
    (typeof args.path === "string" && args.path) ||
    (typeof args.Path === "string" && args.Path) ||
    (typeof args.file_path === "string" && args.file_path) ||
    (typeof args.filePath === "string" && args.filePath) ||
    (typeof args.TargetFile === "string" && args.TargetFile) ||
    "";
  const cleaned = raw.trim().replace(/^@+/, "");
  return cleaned.length > 0 ? cleaned : null;
}

export function resolvePiToolAbsPath(cwd: string, rawPath: string): string {
  return path.isAbsolute(rawPath) ? rawPath : path.resolve(cwd, rawPath);
}

export function splitContentLines(content: string): string[] {
  if (!content) return [];
  const normalized = content.replace(/\r\n/g, "\n");
  const lines = normalized.split("\n");
  if (lines.length > 1 && lines[lines.length - 1] === "") {
    lines.pop();
  }
  return lines;
}

function clipLine(line: string): string {
  return line.length > MAX_LINE_CHARS ? `${line.slice(0, MAX_LINE_CHARS)}…` : line;
}

/**
 * Parse Pi's `EditToolDetails.diff` (from `generateDiffString`: `+12 code`, `-12 code`, ` 12 code`,
 * `    ...`) as well as standard unified diff (`+code`, `-code`, ` code`) into Hub-compatible diff lines.
 */
export function parsePiDiffString(diffText: string): {
  readonly additions: number;
  readonly deletions: number;
  readonly diffLines: readonly UnifiedDiffLine[];
} {
  const rawLines = splitContentLines(diffText);
  let additions = 0;
  let deletions = 0;
  const diffLines: UnifiedDiffLine[] = [];

  for (const raw of rawLines) {
    // Skip standard git diff headers
    if (
      raw.startsWith("+++") ||
      raw.startsWith("---") ||
      raw.startsWith("@@") ||
      raw.startsWith("diff --git ") ||
      raw.startsWith("index ")
    ) {
      continue;
    }
    // Pi numbered diff format: `[+- ]\s*\d+ <line>` or context ellipsis `   ...`
    const piNumbered = /^([+\- ])\s*\d+\s(.*)$/.exec(raw);
    if (piNumbered) {
      const prefix = piNumbered[1]!;
      const body = clipLine(piNumbered[2] ?? "");
      if (prefix === "+") {
        additions += 1;
        if (diffLines.length < MAX_DIFF_LINES) diffLines.push({ text: body, type: "insert" });
      } else if (prefix === "-") {
        deletions += 1;
        if (diffLines.length < MAX_DIFF_LINES) diffLines.push({ text: body, type: "delete" });
      } else {
        if (diffLines.length < MAX_DIFF_LINES) diffLines.push({ text: body, type: "unchanged" });
      }
      continue;
    }
    if (/^\s+\.\.\.\s*$/.test(raw)) {
      continue;
    }
    // Standard unified diff fallback
    if (raw.startsWith("+")) {
      additions += 1;
      if (diffLines.length < MAX_DIFF_LINES) {
        diffLines.push({ text: clipLine(raw.slice(1)), type: "insert" });
      }
    } else if (raw.startsWith("-")) {
      deletions += 1;
      if (diffLines.length < MAX_DIFF_LINES) {
        diffLines.push({ text: clipLine(raw.slice(1)), type: "delete" });
      }
    } else if (raw.startsWith(" ")) {
      if (diffLines.length < MAX_DIFF_LINES) {
        diffLines.push({ text: clipLine(raw.slice(1)), type: "unchanged" });
      }
    }
  }

  return { additions, deletions, diffLines };
}

/**
 * Compute unified diff lines and exact +/- counts between two text snapshots.
 * Uses prefix/suffix trimming + bounded LCS DP for crisp inline diffs.
 */
export function computeUnifiedDiffLines(
  original: string,
  modified: string,
): {
  readonly additions: number;
  readonly deletions: number;
  readonly diffLines: readonly UnifiedDiffLine[];
} {
  const a = splitContentLines(original);
  const b = splitContentLines(modified);
  if (a.length === 0 && b.length === 0) {
    return { additions: 0, deletions: 0, diffLines: [] };
  }
  if (a.length === 0) {
    return {
      additions: b.length,
      deletions: 0,
      diffLines: b.slice(0, MAX_DIFF_LINES).map((t) => ({ text: clipLine(t), type: "insert" })),
    };
  }
  if (b.length === 0) {
    return {
      additions: 0,
      deletions: a.length,
      diffLines: a.slice(0, MAX_DIFF_LINES).map((t) => ({ text: clipLine(t), type: "delete" })),
    };
  }

  let prefix = 0;
  while (prefix < a.length && prefix < b.length && a[prefix] === b[prefix]) {
    prefix += 1;
  }
  let suffix = 0;
  while (
    suffix < a.length - prefix &&
    suffix < b.length - prefix &&
    a[a.length - 1 - suffix] === b[b.length - 1 - suffix]
  ) {
    suffix += 1;
  }

  const midA = a.slice(prefix, a.length - suffix);
  const midB = b.slice(prefix, b.length - suffix);
  const m = midA.length;
  const n = midB.length;

  const all: UnifiedDiffLine[] = [];
  let additions = 0;
  let deletions = 0;

  // Keep up to 3 lines of leading context
  const leadStart = Math.max(0, prefix - 3);
  for (let i = leadStart; i < prefix; i += 1) {
    all.push({ text: clipLine(a[i]!), type: "unchanged" });
  }

  if (m * n <= MAX_LCS_CELLS) {
    const dp: Int32Array[] = Array.from({ length: m + 1 }, () => new Int32Array(n + 1));
    for (let i = m - 1; i >= 0; i -= 1) {
      const row = dp[i]!;
      const nextRow = dp[i + 1]!;
      for (let j = n - 1; j >= 0; j -= 1) {
        if (midA[i] === midB[j]) {
          row[j] = nextRow[j + 1]! + 1;
        } else {
          const down = nextRow[j]!;
          const right = row[j + 1]!;
          row[j] = down >= right ? down : right;
        }
      }
    }
    let i = 0;
    let j = 0;
    while (i < m && j < n) {
      if (midA[i] === midB[j]) {
        all.push({ text: clipLine(midA[i]!), type: "unchanged" });
        i += 1;
        j += 1;
      } else if (dp[i + 1]![j]! >= dp[i]![j + 1]!) {
        deletions += 1;
        all.push({ text: clipLine(midA[i]!), type: "delete" });
        i += 1;
      } else {
        additions += 1;
        all.push({ text: clipLine(midB[j]!), type: "insert" });
        j += 1;
      }
    }
    while (i < m) {
      deletions += 1;
      all.push({ text: clipLine(midA[i]!), type: "delete" });
      i += 1;
    }
    while (j < n) {
      additions += 1;
      all.push({ text: clipLine(midB[j]!), type: "insert" });
      j += 1;
    }
  } else {
    deletions += m;
    additions += n;
    for (const line of midA) all.push({ text: clipLine(line), type: "delete" });
    for (const line of midB) all.push({ text: clipLine(line), type: "insert" });
  }

  // Keep up to 3 lines of trailing context
  const trailEnd = Math.min(a.length, a.length - suffix + 3);
  for (let i = a.length - suffix; i < trailEnd; i += 1) {
    all.push({ text: clipLine(a[i]!), type: "unchanged" });
  }

  return {
    additions,
    deletions,
    diffLines: all.slice(0, MAX_DIFF_LINES),
  };
}

/** Extract `result.details.diff` emitted by Pi 0.73.x's edit tool. */
export function extractPiResultDiff(result: unknown): string | null {
  if (typeof result !== "object" || result === null) return null;
  const obj = result as Record<string, unknown>;
  const details = obj.details;
  if (typeof details === "object" && details !== null) {
    const diff = (details as Record<string, unknown>).diff;
    if (typeof diff === "string" && diff.trim().length > 0) {
      return diff;
    }
  }
  return null;
}

/**
 * Compute Hub-aligned code action metadata (`path`, `action`, `additions`, `deletions`, `diffLines`)
 * for Pi's `edit` (supporting both 0.73+ `edits[]` and legacy `oldText`/`newText`), `write`, and `delete_file`.
 */
export function buildPiCodeActionEnrichment(opts: {
  readonly toolName: string;
  readonly args: Record<string, unknown>;
  readonly preWriteContent?: string | null;
  readonly fileExistedBefore?: boolean;
  readonly resultDiffText?: string | null;
}): PiCodeActionEnrichment | null {
  const norm = opts.toolName.trim().toLowerCase();
  if (!isPiCodeActionTool(norm)) return null;
  const filePath = extractPiCodeActionPath(opts.args);
  if (!filePath) return null;

  if (PI_DELETE_TOOL_NAMES.has(norm)) {
    const preLines = opts.preWriteContent ? splitContentLines(opts.preWriteContent) : [];
    return {
      path: filePath,
      action: "delete",
      additions: 0,
      deletions: preLines.length,
      diffLines: preLines.slice(0, MAX_DIFF_LINES).map((t) => ({ text: clipLine(t), type: "delete" })),
    };
  }

  if (PI_WRITE_TOOL_NAMES.has(norm)) {
    const content = typeof opts.args.content === "string" ? opts.args.content : "";
    const existed = opts.fileExistedBefore === true;
    const action: "create" | "edit" = existed ? "edit" : "create";
    const computed = existed
      ? computeUnifiedDiffLines(opts.preWriteContent ?? "", content)
      : computeUnifiedDiffLines("", content);
    return {
      path: filePath,
      action,
      additions: computed.additions,
      deletions: computed.deletions,
      diffLines: computed.diffLines,
    };
  }

  // Edit tool: prefer Pi 0.73+'s authoritative `result.details.diff`
  if (opts.resultDiffText) {
    const parsed = parsePiDiffString(opts.resultDiffText);
    return {
      path: filePath,
      action: "edit",
      additions: parsed.additions,
      deletions: parsed.deletions,
      diffLines: parsed.diffLines,
    };
  }

  // Fallback: compute from Pi 0.73 `edits: [{ oldText, newText }]` or legacy `oldText`/`newText`
  const editPairs: Array<{ oldText: string; newText: string }> = [];
  if (Array.isArray(opts.args.edits)) {
    for (const item of opts.args.edits) {
      if (typeof item === "object" && item !== null) {
        const rec = item as Record<string, unknown>;
        const oldText = typeof rec.oldText === "string" ? rec.oldText : "";
        const newText = typeof rec.newText === "string" ? rec.newText : "";
        if (oldText || newText) editPairs.push({ oldText, newText });
      }
    }
  } else if (typeof opts.args.oldText === "string" || typeof opts.args.newText === "string") {
    editPairs.push({
      oldText: typeof opts.args.oldText === "string" ? opts.args.oldText : "",
      newText: typeof opts.args.newText === "string" ? opts.args.newText : "",
    });
  }

  let additions = 0;
  let deletions = 0;
  const diffLines: UnifiedDiffLine[] = [];
  for (const pair of editPairs) {
    const res = computeUnifiedDiffLines(pair.oldText, pair.newText);
    additions += res.additions;
    deletions += res.deletions;
    for (const line of res.diffLines) {
      if (diffLines.length < MAX_DIFF_LINES) diffLines.push(line);
    }
  }

  return {
    path: filePath,
    action: "edit",
    additions,
    deletions,
    diffLines,
  };
}

/**
 * Serialize Hub-aligned code-action argsJson cleanly without slicing mid-JSON.
 * Keeps metadata compact and parseable across WebSocket, SQLite, Android, and Web.
 */
export function serializePiCodeActionArgsJson(
  enrichment: PiCodeActionEnrichment,
  maxBytes = 14_000,
): string {
  const baseObj = {
    path: enrichment.path,
    action: enrichment.action,
    additions: enrichment.additions,
    deletions: enrichment.deletions,
    diffLines: enrichment.diffLines,
  };
  let serialized = JSON.stringify(baseObj);
  if (serialized.length <= maxBytes) return serialized;

  // Trim diffLines progressively to stay strictly valid JSON within budget
  let keep = Math.min(enrichment.diffLines.length, 60);
  while (keep > 0) {
    serialized = JSON.stringify({
      ...baseObj,
      diffLines: enrichment.diffLines.slice(0, keep),
    });
    if (serialized.length <= maxBytes) return serialized;
    keep = Math.floor(keep / 2);
  }
  return JSON.stringify({
    path: enrichment.path,
    action: enrichment.action,
    additions: enrichment.additions,
    deletions: enrichment.deletions,
  });
}
