export type DiffRowKind = "context" | "insert" | "delete" | "hunk";

export interface UnifiedDiffRow {
  readonly kind: DiffRowKind;
  readonly oldLine: number | null;
  readonly newLine: number | null;
  readonly text: string;
}

export interface SplitDiffPair {
  readonly hunkHeader?: string;
  readonly left: { line: number | null; text: string; kind: "context" | "delete" | "empty" } | null;
  readonly right: { line: number | null; text: string; kind: "context" | "insert" | "empty" } | null;
}

const MAX_LCS_CELLS = 1_800_000;

function splitLines(text: string): string[] {
  if (!text) return [];
  const normalized = text.replace(/\r\n/g, "\n");
  const lines = normalized.split("\n");
  if (lines.length > 1 && lines[lines.length - 1] === "") {
    lines.pop();
  }
  return lines;
}

/**
 * Computes line-level unified diff rows with surrounding context and `@@` hunk headers
 * from raw original & modified file contents (zero external dependencies).
 */
export function computeUnifiedDiffRows(
  original: string | null | undefined,
  modified: string | null | undefined,
  contextLines = 3,
): UnifiedDiffRow[] {
  const a = splitLines(original ?? "");
  const b = splitLines(modified ?? "");

  if (a.length === 0 && b.length === 0) return [];
  if (a.length === 0) {
    return [
      { kind: "hunk", oldLine: null, newLine: null, text: `@@ -0,0 +1,${b.length} @@` },
      ...b.map((text, idx): UnifiedDiffRow => ({
        kind: "insert",
        oldLine: null,
        newLine: idx + 1,
        text,
      })),
    ];
  }
  if (b.length === 0) {
    return [
      { kind: "hunk", oldLine: null, newLine: null, text: `@@ -1,${a.length} +0,0 @@` },
      ...a.map((text, idx): UnifiedDiffRow => ({
        kind: "delete",
        oldLine: idx + 1,
        newLine: null,
        text,
      })),
    ];
  }

  // Trim identical prefix & suffix to keep DP matrix tiny on large files
  let prefix = 0;
  while (prefix < a.length && prefix < b.length && a[prefix] === b[prefix]) {
    prefix++;
  }
  let suffix = 0;
  while (
    suffix < a.length - prefix &&
    suffix < b.length - prefix &&
    a[a.length - 1 - suffix] === b[b.length - 1 - suffix]
  ) {
    suffix++;
  }

  const midA = a.slice(prefix, a.length - suffix);
  const midB = b.slice(prefix, b.length - suffix);

  const rawOps: Array<{ kind: "context" | "insert" | "delete"; oldLine: number | null; newLine: number | null; text: string }> = [];
  for (let i = 0; i < prefix; i++) {
    rawOps.push({ kind: "context", oldLine: i + 1, newLine: i + 1, text: a[i] });
  }

  if (midA.length === 0 && midB.length === 0) {
    return [];
  } else if (midA.length * midB.length <= MAX_LCS_CELLS) {
    const m = midA.length;
    const n = midB.length;
    const cols = n + 1;
    const dp = new Int32Array((m + 1) * cols);

    for (let i = m - 1; i >= 0; i--) {
      const rowOff = i * cols;
      const nextRowOff = (i + 1) * cols;
      for (let j = n - 1; j >= 0; j--) {
        if (midA[i] === midB[j]) {
          dp[rowOff + j] = dp[nextRowOff + j + 1] + 1;
        } else {
          const down = dp[nextRowOff + j];
          const right = dp[rowOff + j + 1];
          dp[rowOff + j] = down >= right ? down : right;
        }
      }
    }

    let i = 0;
    let j = 0;
    while (i < m && j < n) {
      if (midA[i] === midB[j]) {
        rawOps.push({
          kind: "context",
          oldLine: prefix + i + 1,
          newLine: prefix + j + 1,
          text: midA[i],
        });
        i++;
        j++;
      } else if (dp[(i + 1) * cols + j] >= dp[i * cols + (j + 1)]) {
        rawOps.push({ kind: "delete", oldLine: prefix + i + 1, newLine: null, text: midA[i] });
        i++;
      } else {
        rawOps.push({ kind: "insert", oldLine: null, newLine: prefix + j + 1, text: midB[j] });
        j++;
      }
    }
    while (i < m) {
      rawOps.push({ kind: "delete", oldLine: prefix + i + 1, newLine: null, text: midA[i] });
      i++;
    }
    while (j < n) {
      rawOps.push({ kind: "insert", oldLine: null, newLine: prefix + j + 1, text: midB[j] });
      j++;
    }
  } else {
    // Graceful linear fallback for very large changed regions
    for (let i = 0; i < midA.length; i++) {
      rawOps.push({ kind: "delete", oldLine: prefix + i + 1, newLine: null, text: midA[i] });
    }
    for (let j = 0; j < midB.length; j++) {
      rawOps.push({ kind: "insert", oldLine: null, newLine: prefix + j + 1, text: midB[j] });
    }
  }

  for (let s = 0; s < suffix; s++) {
    const oldIdx = a.length - suffix + s;
    const newIdx = b.length - suffix + s;
    rawOps.push({ kind: "context", oldLine: oldIdx + 1, newLine: newIdx + 1, text: a[oldIdx] });
  }

  // Filter into hunks with `contextLines` around every changed line
  const changeIndices: number[] = [];
  for (let k = 0; k < rawOps.length; k++) {
    if (rawOps[k].kind !== "context") changeIndices.push(k);
  }
  if (changeIndices.length === 0) return [];

  const ranges: Array<{ start: number; end: number }> = [];
  for (const idx of changeIndices) {
    const start = Math.max(0, idx - contextLines);
    const end = Math.min(rawOps.length - 1, idx + contextLines);
    const prev = ranges[ranges.length - 1];
    if (prev && start <= prev.end + 1) {
      prev.end = Math.max(prev.end, end);
    } else {
      ranges.push({ start, end });
    }
  }

  const out: UnifiedDiffRow[] = [];
  for (const r of ranges) {
    const slice = rawOps.slice(r.start, r.end + 1);
    const firstOld = slice.find((x) => x.oldLine !== null)?.oldLine ?? 0;
    const firstNew = slice.find((x) => x.newLine !== null)?.newLine ?? 0;
    const oldCount = slice.filter((x) => x.kind !== "insert").length;
    const newCount = slice.filter((x) => x.kind !== "delete").length;
    out.push({
      kind: "hunk",
      oldLine: null,
      newLine: null,
      text: `@@ -${firstOld},${oldCount} +${firstNew},${newCount} @@`,
    });
    for (const row of slice) out.push(row);
  }
  return out;
}

/**
 * Converts unified diff rows into aligned left/right rows for side-by-side Split Diff view.
 */
export function computeSideBySidePairs(rows: readonly UnifiedDiffRow[]): SplitDiffPair[] {
  const pairs: SplitDiffPair[] = [];
  let i = 0;
  while (i < rows.length) {
    const row = rows[i];
    if (row.kind === "hunk") {
      pairs.push({ hunkHeader: row.text, left: null, right: null });
      i++;
      continue;
    }
    if (row.kind === "context") {
      pairs.push({
        left: { line: row.oldLine, text: row.text, kind: "context" },
        right: { line: row.newLine, text: row.text, kind: "context" },
      });
      i++;
      continue;
    }
    const dels: UnifiedDiffRow[] = [];
    const ins: UnifiedDiffRow[] = [];
    while (i < rows.length && (rows[i].kind === "delete" || rows[i].kind === "insert")) {
      if (rows[i].kind === "delete") dels.push(rows[i]);
      else ins.push(rows[i]);
      i++;
    }
    const count = Math.max(dels.length, ins.length);
    for (let k = 0; k < count; k++) {
      const d = dels[k];
      const n = ins[k];
      pairs.push({
        left: d
          ? { line: d.oldLine, text: d.text, kind: "delete" }
          : { line: null, text: "", kind: "empty" },
        right: n
          ? { line: n.newLine, text: n.text, kind: "insert" }
          : { line: null, text: "", kind: "empty" },
      });
    }
  }
  return pairs;
}

/**
 * Parses a Hub trajectory stepIndex from a Hub-projected message ID (`...:hub-u:<idx>` or `...:hub-a:<idx>`).
 */
export function extractHubStepIndexFromMessageId(messageId: string): number | null {
  const m = /:hub-[ua]:(\d+)$/.exec(messageId);
  if (!m) return null;
  const n = Number.parseInt(m[1], 10);
  return Number.isInteger(n) && n >= 0 ? n : null;
}

/**
 * Strips a workspace root path or `file://` URI prefix from an absolute file path for compact UI display.
 */
export function stripWorkspacePathPrefix(rawPath: string, workspaceRoot?: string | null): string {
  const cleanPath = rawPath.replace(/^file:\/\//i, "").replace(/\\/g, "/");
  if (!workspaceRoot) return cleanPath;
  const cleanRoot = workspaceRoot
    .replace(/^file:\/\//i, "")
    .replace(/\\/g, "/")
    .replace(/\/+$/, "");
  if (!cleanRoot) return cleanPath;
  if (cleanPath === cleanRoot) return "";
  if (cleanPath.startsWith(`${cleanRoot}/`)) {
    return cleanPath.slice(cleanRoot.length + 1);
  }
  return cleanPath;
}
