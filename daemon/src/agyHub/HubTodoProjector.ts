import type { ToolCallRecord } from "../types.ts";
import type { TodoItem } from "../types.ts";
import type { HubStep } from "./HubTrajectoryReducer.ts";

function asObj(v: unknown): Record<string, unknown> | null {
  return v !== null && typeof v === "object" && !Array.isArray(v) ? (v as Record<string, unknown>) : null;
}

function asStr(v: unknown): string | null {
  return typeof v === "string" ? v : null;
}

export interface HubRawStepItem {
  readonly title: string;
  readonly status: "pending" | "in_progress" | "done" | "skipped" | "failed";
}

const VALID_HUB_STEP_STATUSES = new Set(["pending", "in_progress", "done", "skipped", "failed"]);

/**
 * Exact port of Hub Web's `fXc` (`main.js`) list parser.
 * Accepts an array, `{ steps: [...] }` object, or a JSON string of either.
 * Returns `undefined` when nothing valid is found (so partial/empty args never wipe current todos).
 */
export function parseHubStepList(rawInput: unknown): HubRawStepItem[] | undefined {
  let raw = rawInput;
  if (typeof raw === "string") {
    try {
      raw = JSON.parse(raw);
    } catch {
      return undefined;
    }
  }
  const obj = asObj(raw);
  if (obj && "steps" in obj) {
    return parseHubStepList(obj.steps);
  }
  if (Array.isArray(raw)) {
    const out: HubRawStepItem[] = [];
    for (const entry of raw) {
      const item = asObj(entry);
      if (!item) continue;
      const title = asStr(item.title);
      if (!title || !title.trim()) continue;
      const st = asStr(item.status)?.trim().toLowerCase() ?? "pending";
      out.push({
        title: title.trim(),
        status: st && VALID_HUB_STEP_STATUSES.has(st) ? (st as HubRawStepItem["status"]) : "pending",
      });
    }
    return out.length > 0 ? out : undefined;
  }
  return undefined;
}

const MARKDOWN_CHECKBOX_RE = /^\s*[-*]\s+\[([ >xX\-!])\]\s+(\S.*)$/;
const CHECKBOX_TO_STATUS: Record<string, HubRawStepItem["status"]> = {
  " ": "pending",
  ">": "in_progress",
  x: "done",
  X: "done",
  "-": "skipped",
  "!": "failed",
};

export function isUpdateStepsToolStep(step: HubStep): boolean {
  const meta = asObj(step.metadata);
  const tc = meta ? asObj(meta.toolCall) : null;
  return (asStr(tc?.name) ?? "").trim().toLowerCase() === "update_steps" || (asStr(tc?.name) ?? "").trim().toLowerCase() === "manage_steps";
}

export function extractStepRenderMarkdown(step: HubStep): string | null {
  const gen = asObj(step.generic);
  const res = gen ? asObj(gen.result) : null;
  const renderInfo = res ? asObj(res.stepRenderInfo) : null;
  return renderInfo ? asStr(renderInfo.markdown) : null;
}

/**
 * Exact port of Hub Web's `iXc` (`main.js`) per-step extractor:
 *  - Tool must be `update_steps` and have no error.
 *  - Prefer server-rendered `generic.result.stepRenderInfo.markdown` checkbox list.
 *  - Only produce on status CLEARED / DONE / UNSPECIFIED — while PENDING/RUNNING (args still streaming)
 *    return `undefined` so callers keep the previous todo snapshot, just like Hub Web.
 *  - Fallback order: markdown -> `generic.args.steps` -> `metadata.toolCall.argumentsJson`.
 */
export function extractTodosFromStep(step: HubStep): HubRawStepItem[] | undefined {
  if (!isUpdateStepsToolStep(step)) return undefined;
  if (asObj(step.error) || step.status === "CORTEX_STEP_STATUS_ERROR") return undefined;

  let fromMarkdown: HubRawStepItem[] | undefined;
  const md = extractStepRenderMarkdown(step);
  if (md) {
    const list: HubRawStepItem[] = [];
    for (const line of md.split(/\r?\n/)) {
      const m = MARKDOWN_CHECKBOX_RE.exec(line);
      if (!m) continue;
      const title = (m[2] ?? "").trim();
      if (!title) continue;
      list.push({ title, status: CHECKBOX_TO_STATUS[m[1] ?? " "] ?? "pending" });
    }
    fromMarkdown = list.length > 0 ? list : undefined;
  }

  const status = asStr(step.status) ?? "";
  if (status === "CORTEX_STEP_STATUS_CLEARED") {
    return fromMarkdown;
  }
  if (status === "CORTEX_STEP_STATUS_DONE" || status === "CORTEX_STEP_STATUS_UNSPECIFIED" || status === "") {
    if (fromMarkdown) return fromMarkdown;
    const gen = asObj(step.generic);
    const gArgs = gen ? asObj(gen.args) : null;
    const fromArgs = parseHubStepList(gArgs ? gArgs.steps : undefined);
    if (fromArgs) return fromArgs;
    const meta = asObj(step.metadata);
    const tc = meta ? asObj(meta.toolCall) : null;
    return parseHubStepList(tc ? tc.argumentsJson : undefined);
  }
  return undefined;
}

function toApsisStatus(s: HubRawStepItem["status"]): TodoItem["status"] {
  if (s === "done") return "completed";
  if (s === "in_progress") return "in_progress";
  if (s === "skipped") return "skipped";
  if (s === "failed") return "failed";
  return "pending";
}

/**
 * Port of Hub Web's `jXc` trajectory reducer for Todo panel:
 * scans all steps in global order and keeps the LAST non-undefined `update_steps` result.
 * Returns `null` if trajectory has no settled `update_steps` yet.
 */
export function projectHubTodosFromSteps(sorted: ReadonlyArray<{ index: number; step: HubStep }>): TodoItem[] | null {
  let last: HubRawStepItem[] | undefined;
  for (const { step } of sorted) {
    const r = extractTodosFromStep(step);
    if (r !== undefined) last = r;
  }
  if (last === undefined) return null;
  return last.map((it, idx) => ({
    id: idx + 1,
    subject: it.title,
    description: "",
    activeForm: it.title,
    status: toApsisStatus(it.status),
  }));
}

export function summarizeHubSteps(items: readonly { title?: string; subject?: string; status: string }[]): string {
  if (items.length === 0) return "清空步骤列表";
  const doneCount = items.filter((s) => s.status === "done" || s.status === "completed").length;
  const skippedCount = items.filter((s) => s.status === "skipped").length;
  const failedCount = items.filter((s) => s.status === "failed").length;
  const resolvedCount = doneCount + skippedCount;
  const active = items.find((s) => s.status === "in_progress");
  const labelOf = (s: { title?: string; subject?: string }): string => (s.title ?? s.subject ?? "");
  if (active) {
    return `${resolvedCount}/${items.length} · ${labelOf(active)}`.slice(0, 160);
  }
  if (failedCount > 0) {
    const failed = items.find((s) => s.status === "failed");
    return `${resolvedCount}/${items.length} · ${failedCount} 项失败${failed ? ` · ${labelOf(failed)}` : ""}`.slice(0, 160);
  }
  if (resolvedCount === items.length) {
    return skippedCount > 0
      ? `${doneCount}/${items.length} 已结束 · ${skippedCount} 跳过`
      : `${doneCount}/${items.length} 全部完成`;
  }
  return `共 ${items.length} 步 · ${labelOf(items[0]!)}`.slice(0, 160);
}

/** Map `update_steps` step to a compact, readable Apsis tool card (no raw envelope JSON). */
export function mapUpdateStepsToolCard(
  toolCallId: string,
  statusStr: string | undefined,
  durationMs: number | null,
  step: HubStep,
): ToolCallRecord {
  const fromOfficial = extractTodosFromStep(step);
  const gen = asObj(step.generic);
  const gArgs = gen ? asObj(gen.args) : null;
  const meta = asObj(step.metadata);
  const tc = meta ? asObj(meta.toolCall) : null;
  const items =
    fromOfficial ??
    parseHubStepList(gArgs ? gArgs.steps : undefined) ??
    parseHubStepList(tc ? tc.argumentsJson : undefined) ??
    [];
  const md = extractStepRenderMarkdown(step);
  const status: ToolCallRecord["status"] =
    statusStr === "CORTEX_STEP_STATUS_DONE" || statusStr === "CORTEX_STEP_STATUS_CLEARED"
      ? "completed"
      : statusStr === "CORTEX_STEP_STATUS_ERROR" || statusStr === "CORTEX_STEP_STATUS_CANCELED" || statusStr === "CORTEX_STEP_STATUS_INTERRUPTED"
        ? "error"
        : "running";

  return {
    toolCallId,
    toolName: "update_steps",
    argsSummary: summarizeHubSteps(items),
    argsJson: JSON.stringify({ steps: items.map((i) => ({ title: i.title, status: i.status })) }),
    status,
    resultText: md && md.trim() ? md.trim() : summarizeHubSteps(items),
    durationMs,
  };
}
