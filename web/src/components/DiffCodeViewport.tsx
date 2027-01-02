import { useEffect, useMemo, useState } from "react";
import {
  computeSideBySidePairs,
  computeUnifiedDiffRows,
  type SplitDiffPair,
  type UnifiedDiffRow,
} from "../lib/lineDiff";

export interface DiffInlineLine {
  text: string;
  type: "unchanged" | "insert" | "delete";
}

interface DiffCodeViewportProps {
  originalContents?: string | null;
  modifiedContents?: string | null;
  inlineLines?: readonly DiffInlineLine[] | null;
  mode: "unified" | "split";
  wrapLines?: boolean;
  contextLines?: number;
  emptyMessage?: string;
}

const INITIAL_RENDER_CAP = 2000;

interface SplitHunkSection {
  header: string | null;
  rows: SplitDiffPair[];
}

function groupSplitPairsByHunk(pairs: readonly SplitDiffPair[]): SplitHunkSection[] {
  const sections: SplitHunkSection[] = [];
  let current: SplitHunkSection | null = null;
  for (const pair of pairs) {
    if (pair.hunkHeader) {
      current = { header: pair.hunkHeader, rows: [] };
      sections.push(current);
    } else {
      if (!current) {
        current = { header: null, rows: [] };
        sections.push(current);
      }
      current.rows.push(pair);
    }
  }
  return sections;
}

export function DiffCodeViewport({
  originalContents,
  modifiedContents,
  inlineLines,
  mode,
  wrapLines = false,
  contextLines = 3,
  emptyMessage = "该文件没有可展示的文本差异",
}: DiffCodeViewportProps) {
  const [showAll, setShowAll] = useState(false);

  const hasRawContents = typeof originalContents === "string" || typeof modifiedContents === "string";

  const unifiedRows = useMemo<UnifiedDiffRow[]>(() => {
    if (hasRawContents) {
      return computeUnifiedDiffRows(originalContents ?? "", modifiedContents ?? "", contextLines);
    }
    if (inlineLines && inlineLines.length > 0) {
      return inlineLines.map((line) => ({
        kind: line.type === "insert" ? "insert" : line.type === "delete" ? "delete" : "context",
        oldLine: null,
        newLine: null,
        text: line.text,
      }));
    }
    return [];
  }, [hasRawContents, originalContents, modifiedContents, contextLines, inlineLines]);

  useEffect(() => {
    setShowAll(false);
  }, [originalContents, modifiedContents, inlineLines, mode]);

  const splitPairs = useMemo(
    () => (mode === "split" ? computeSideBySidePairs(unifiedRows) : []),
    [mode, unifiedRows],
  );

  // Detect pure-insert (new file) or pure-delete (deleted file) to avoid wasting gutter space on narrow viewports
  const { showOldGutter, showNewGutter } = useMemo(() => {
    let hasOld = false;
    let hasNew = false;
    for (const r of unifiedRows) {
      if (r.kind === "hunk") continue;
      if (r.oldLine !== null) hasOld = true;
      if (r.newLine !== null) hasNew = true;
      if (hasOld && hasNew) break;
    }
    if (!hasOld && !hasNew) {
      return { showOldGutter: false, showNewGutter: false };
    }
    return { showOldGutter: hasOld, showNewGutter: hasNew };
  }, [unifiedRows]);

  if (unifiedRows.length === 0) {
    return (
      <div className="flex h-full min-h-[180px] items-center justify-center p-6 text-center text-xs text-[var(--fg-muted)]">
        {emptyMessage}
      </div>
    );
  }

  if (mode === "split") {
    const truncated = !showAll && splitPairs.length > INITIAL_RENDER_CAP;
    const visiblePairs = truncated ? splitPairs.slice(0, INITIAL_RENDER_CAP) : splitPairs;

    // Wrap mode: 2-column grid at exact 100% viewport width so multi-line wrapped cells stay vertically aligned
    if (wrapLines) {
      return (
        <div className="h-full overflow-y-auto overflow-x-auto bg-[var(--bg-code)] font-mono-tabular text-[11.5px] leading-[1.55]">
          <div className="w-full min-w-[520px]">
            {visiblePairs.map((pair, idx) => {
              if (pair.hunkHeader) {
                return (
                  <div
                    key={`h-${idx}`}
                    className="border-y border-[var(--border-subtle)] bg-[var(--accent-soft)]/70 px-3 py-1 text-[11px] font-medium text-[var(--accent)]"
                  >
                    {pair.hunkHeader}
                  </div>
                );
              }
              const left = pair.left;
              const right = pair.right;
              const leftBg =
                left?.kind === "delete"
                  ? "bg-[var(--diff-del-bg)]"
                  : left?.kind === "empty"
                    ? "bg-[var(--bg-card)]/35"
                    : "";
              const rightBg =
                right?.kind === "insert"
                  ? "bg-[var(--diff-add-bg)]"
                  : right?.kind === "empty"
                    ? "bg-[var(--bg-card)]/35"
                    : "";

              return (
                <div
                  key={`sw-${idx}`}
                  className="grid grid-cols-2 border-b border-[var(--border-subtle)]/25"
                >
                  <div className={`flex min-w-0 border-r border-[var(--border-subtle)]/60 ${leftBg}`}>
                    <span className="w-9 shrink-0 select-none border-r border-[var(--border-subtle)]/35 px-1.5 text-right text-[10.5px] text-[var(--fg-muted)]/75">
                      {left?.line ?? ""}
                    </span>
                    <span
                      className={`w-4 shrink-0 select-none text-center ${
                        left?.kind === "delete" ? "font-semibold text-[var(--danger)]" : "text-[var(--fg-muted)]/50"
                      }`}
                    >
                      {left?.kind === "delete" ? "-" : " "}
                    </span>
                    <span
                      className={`min-w-0 flex-1 pr-2 whitespace-pre-wrap break-all ${
                        left?.kind === "delete" ? "text-[var(--fg-primary)]" : "text-[var(--fg-secondary)]"
                      }`}
                    >
                      {left?.text ?? ""}
                    </span>
                  </div>

                  <div className={`flex min-w-0 ${rightBg}`}>
                    <span className="w-9 shrink-0 select-none border-r border-[var(--border-subtle)]/35 px-1.5 text-right text-[10.5px] text-[var(--fg-muted)]/75">
                      {right?.line ?? ""}
                    </span>
                    <span
                      className={`w-4 shrink-0 select-none text-center ${
                        right?.kind === "insert" ? "font-semibold text-[var(--success)]" : "text-[var(--fg-muted)]/50"
                      }`}
                    >
                      {right?.kind === "insert" ? "+" : " "}
                    </span>
                    <span
                      className={`min-w-0 flex-1 pr-2 whitespace-pre-wrap break-all ${
                        right?.kind === "insert" ? "text-[var(--fg-primary)]" : "text-[var(--fg-secondary)]"
                      }`}
                    >
                      {right?.text ?? ""}
                    </span>
                  </div>
                </div>
              );
            })}
          </div>
          {truncated && (
            <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-card)] px-4 py-2.5 text-center">
              <button
                type="button"
                onClick={() => setShowAll(true)}
                className="rounded-lg border border-[var(--border-strong)] bg-[var(--bg-shell)] px-3 py-1 text-xs font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
              >
                展开剩余 {splitPairs.length - INITIAL_RENDER_CAP} 行对比
              </button>
            </div>
          )}
        </div>
      );
    }

    // Non-wrap Split mode: split into hunk sections where each half stays strictly 50% width
    // with independent horizontal scrolling and fixed 20px row height so left/right stay aligned.
    const sections = groupSplitPairsByHunk(visiblePairs);

    return (
      <div className="h-full overflow-y-auto overflow-x-auto bg-[var(--bg-code)] font-mono-tabular text-[11.5px]">
        <div className="w-full min-w-[560px]">
          {sections.map((sec, sIdx) => (
            <div key={`sec-${sIdx}`}>
              {sec.header && (
                <div className="border-y border-[var(--border-subtle)] bg-[var(--accent-soft)]/70 px-3 py-1 text-[11px] font-medium text-[var(--accent)]">
                  {sec.header}
                </div>
              )}
              <div className="grid grid-cols-2">
                {/* Left 50% pane (Old) */}
                <div className="min-w-0 overflow-x-auto border-r border-[var(--border-subtle)]/70">
                  <div className="w-max min-w-full">
                    {sec.rows.map((pair, rIdx) => {
                      const left = pair.left;
                      const leftBg =
                        left?.kind === "delete"
                          ? "bg-[var(--diff-del-bg)]"
                          : left?.kind === "empty"
                            ? "bg-[var(--bg-card)]/35"
                            : "";
                      return (
                        <div
                          key={`l-${rIdx}`}
                          className={`flex h-[20px] items-center border-b border-[var(--border-subtle)]/20 leading-[20px] ${leftBg}`}
                        >
                          <span className="w-9 shrink-0 select-none border-r border-[var(--border-subtle)]/35 px-1.5 text-right text-[10.5px] text-[var(--fg-muted)]/75">
                            {left?.line ?? ""}
                          </span>
                          <span
                            className={`w-4 shrink-0 select-none text-center ${
                              left?.kind === "delete"
                                ? "font-semibold text-[var(--danger)]"
                                : "text-[var(--fg-muted)]/50"
                            }`}
                          >
                            {left?.kind === "delete" ? "-" : " "}
                          </span>
                          <span
                            className={`pr-3 whitespace-pre ${
                              left?.kind === "delete"
                                ? "text-[var(--fg-primary)]"
                                : "text-[var(--fg-secondary)]"
                            }`}
                          >
                            {left?.text || "\u00a0"}
                          </span>
                        </div>
                      );
                    })}
                  </div>
                </div>

                {/* Right 50% pane (New) */}
                <div className="min-w-0 overflow-x-auto">
                  <div className="w-max min-w-full">
                    {sec.rows.map((pair, rIdx) => {
                      const right = pair.right;
                      const rightBg =
                        right?.kind === "insert"
                          ? "bg-[var(--diff-add-bg)]"
                          : right?.kind === "empty"
                            ? "bg-[var(--bg-card)]/35"
                            : "";
                      return (
                        <div
                          key={`r-${rIdx}`}
                          className={`flex h-[20px] items-center border-b border-[var(--border-subtle)]/20 leading-[20px] ${rightBg}`}
                        >
                          <span className="w-9 shrink-0 select-none border-r border-[var(--border-subtle)]/35 px-1.5 text-right text-[10.5px] text-[var(--fg-muted)]/75">
                            {right?.line ?? ""}
                          </span>
                          <span
                            className={`w-4 shrink-0 select-none text-center ${
                              right?.kind === "insert"
                                ? "font-semibold text-[var(--success)]"
                                : "text-[var(--fg-muted)]/50"
                            }`}
                          >
                            {right?.kind === "insert" ? "+" : " "}
                          </span>
                          <span
                            className={`pr-3 whitespace-pre ${
                              right?.kind === "insert"
                                ? "text-[var(--fg-primary)]"
                                : "text-[var(--fg-secondary)]"
                            }`}
                          >
                            {right?.text || "\u00a0"}
                          </span>
                        </div>
                      );
                    })}
                  </div>
                </div>
              </div>
            </div>
          ))}
        </div>
        {truncated && (
          <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-card)] px-4 py-2.5 text-center">
            <button
              type="button"
              onClick={() => setShowAll(true)}
              className="rounded-lg border border-[var(--border-strong)] bg-[var(--bg-shell)] px-3 py-1 text-xs font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
            >
              展开剩余 {splitPairs.length - INITIAL_RENDER_CAP} 行对比
            </button>
          </div>
        )}
      </div>
    );
  }

  const wrapCls = wrapLines ? "whitespace-pre-wrap break-all" : "whitespace-pre";
  const truncated = !showAll && unifiedRows.length > INITIAL_RENDER_CAP;
  const visibleRows = truncated ? unifiedRows.slice(0, INITIAL_RENDER_CAP) : unifiedRows;

  return (
    <div className="h-full overflow-auto bg-[var(--bg-code)] font-mono-tabular text-[11.5px] leading-[1.55]">
      <div className={wrapLines ? "min-w-0" : "w-max min-w-full"}>
        {visibleRows.map((row, idx) => {
          if (row.kind === "hunk") {
            return (
              <div
                key={`uh-${idx}`}
                className="border-y border-[var(--border-subtle)] bg-[var(--accent-soft)]/70 px-3 py-1 text-[11px] font-medium text-[var(--accent)]"
              >
                {row.text}
              </div>
            );
          }

          const rowCls =
            row.kind === "insert"
              ? "bg-[var(--diff-add-bg)] border-l-2 border-[var(--success)]"
              : row.kind === "delete"
                ? "bg-[var(--diff-del-bg)] border-l-2 border-[var(--danger)]"
                : "border-l-2 border-transparent";

          const signCls =
            row.kind === "insert"
              ? "font-semibold text-[var(--success)]"
              : row.kind === "delete"
                ? "font-semibold text-[var(--danger)]"
                : "text-[var(--fg-muted)]/50";

          return (
            <div key={`u-${idx}`} className={`flex min-w-0 ${rowCls}`}>
              {showOldGutter && (
                <span className="w-8 shrink-0 select-none border-r border-[var(--border-subtle)]/30 px-1 text-right text-[10.5px] text-[var(--fg-muted)]/70 sm:w-10 sm:px-1.5">
                  {row.oldLine ?? ""}
                </span>
              )}
              {showNewGutter && (
                <span className="w-8 shrink-0 select-none border-r border-[var(--border-subtle)]/30 px-1 text-right text-[10.5px] text-[var(--fg-muted)]/70 sm:w-10 sm:px-1.5">
                  {row.newLine ?? ""}
                </span>
              )}
              <span className={`w-4 shrink-0 select-none text-center sm:w-5 ${signCls}`}>
                {row.kind === "insert" ? "+" : row.kind === "delete" ? "-" : " "}
              </span>
              <span
                className={`min-w-0 flex-1 pr-3 ${wrapCls} ${
                  row.kind === "context" ? "text-[var(--fg-secondary)]" : "text-[var(--fg-primary)]"
                }`}
              >
                {row.text}
              </span>
            </div>
          );
        })}
      </div>
      {truncated && (
        <div className="border-t border-[var(--border-subtle)] bg-[var(--bg-card)] px-4 py-2.5 text-center">
          <button
            type="button"
            onClick={() => setShowAll(true)}
            className="rounded-lg border border-[var(--border-strong)] bg-[var(--bg-shell)] px-3 py-1 text-xs font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
          >
            展开剩余 {unifiedRows.length - INITIAL_RENDER_CAP} 行差异
          </button>
        </div>
      )}
    </div>
  );
}
