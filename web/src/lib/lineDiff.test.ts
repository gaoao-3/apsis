import { describe, expect, it } from "vitest";
import {
  computeSideBySidePairs,
  computeUnifiedDiffRows,
  extractHubStepIndexFromMessageId,
  stripWorkspacePathPrefix,
} from "./lineDiff";

describe("lineDiff engine", () => {
  it("returns empty diff for identical or empty inputs", () => {
    expect(computeUnifiedDiffRows("", "")).toEqual([]);
    expect(computeUnifiedDiffRows(null, undefined)).toEqual([]);
    expect(computeUnifiedDiffRows("a\nb\nc\n", "a\nb\nc\n")).toEqual([]);
    expect(computeUnifiedDiffRows("a\r\nb\r\n", "a\nb\n")).toEqual([]);
  });

  it("handles pure newly-created and deleted files", () => {
    const added = computeUnifiedDiffRows("", "line1\nline2\n");
    expect(added).toEqual([
      { kind: "hunk", oldLine: null, newLine: null, text: "@@ -0,0 +1,2 @@" },
      { kind: "insert", oldLine: null, newLine: 1, text: "line1" },
      { kind: "insert", oldLine: null, newLine: 2, text: "line2" },
    ]);

    const removed = computeUnifiedDiffRows("old1\nold2", "");
    expect(removed).toEqual([
      { kind: "hunk", oldLine: null, newLine: null, text: "@@ -1,2 +0,0 @@" },
      { kind: "delete", oldLine: 1, newLine: null, text: "old1" },
      { kind: "delete", oldLine: 2, newLine: null, text: "old2" },
    ]);
  });

  it("computes minimal middle hunks with surrounding context and accurate line numbers", () => {
    const orig = Array.from({ length: 12 }, (_, i) => `line ${i + 1}`).join("\n");
    const modLines = Array.from({ length: 12 }, (_, i) => `line ${i + 1}`);
    modLines[5] = "line 6 UPDATED";
    modLines.splice(6, 0, "line 6.5 INSERTED");
    const mod = modLines.join("\n");

    const rows = computeUnifiedDiffRows(orig, mod, 2);
    expect(rows[0]).toEqual({ kind: "hunk", oldLine: null, newLine: null, text: "@@ -4,5 +4,6 @@" });
    expect(rows.filter((r) => r.kind === "delete")).toEqual([
      { kind: "delete", oldLine: 6, newLine: null, text: "line 6" },
    ]);
    expect(rows.filter((r) => r.kind === "insert")).toEqual([
      { kind: "insert", oldLine: null, newLine: 6, text: "line 6 UPDATED" },
      { kind: "insert", oldLine: null, newLine: 7, text: "line 6.5 INSERTED" },
    ]);
    // Context lines after hunk should show shifted newLine numbers
    const trailingContext = rows[rows.length - 1];
    expect(trailingContext).toEqual({
      kind: "context",
      oldLine: 8,
      newLine: 9,
      text: "line 8",
    });
  });

  it("aligns deletes and inserts into balanced side-by-side pairs", () => {
    const rows = computeUnifiedDiffRows("a\nb\nc\nd", "a\nB1\nB2\nc\nd", 1);
    const pairs = computeSideBySidePairs(rows);
    expect(pairs[0]).toEqual({ hunkHeader: "@@ -1,3 +1,4 @@", left: null, right: null });
    expect(pairs[1]).toEqual({
      left: { line: 1, text: "a", kind: "context" },
      right: { line: 1, text: "a", kind: "context" },
    });
    expect(pairs[2]).toEqual({
      left: { line: 2, text: "b", kind: "delete" },
      right: { line: 2, text: "B1", kind: "insert" },
    });
    expect(pairs[3]).toEqual({
      left: { line: null, text: "", kind: "empty" },
      right: { line: 3, text: "B2", kind: "insert" },
    });
    expect(pairs[4]).toEqual({
      left: { line: 3, text: "c", kind: "context" },
      right: { line: 4, text: "c", kind: "context" },
    });
  });

  it("extracts Hub stepIndex from projected Hub message IDs", () => {
    expect(extractHubStepIndexFromMessageId("conv-123:hub-a:42")).toBe(42);
    expect(extractHubStepIndexFromMessageId("conv-123:hub-u:0")).toBe(0);
    expect(extractHubStepIndexFromMessageId("local-msg-123")).toBeNull();
    expect(extractHubStepIndexFromMessageId("conv-123:hub-x:5")).toBeNull();
  });

  it("strips workspace root or file:// URI prefix for compact relative path display", () => {
    expect(
      stripWorkspacePathPrefix(
        "/home/hina/.keycode/worktrees/keycode-3af7441f/web/src/lib/api.ts",
        "/home/hina/.keycode/worktrees/keycode-3af7441f/",
      ),
    ).toBe("web/src/lib/api.ts");
    expect(
      stripWorkspacePathPrefix(
        "file:///repo/worktree/src/index.ts",
        "file:///repo/worktree",
      ),
    ).toBe("src/index.ts");
    expect(stripWorkspacePathPrefix("/other/path.ts", "/repo/root")).toBe("/other/path.ts");
  });
});
