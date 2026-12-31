import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type {
  AgySubagentStatus,
  AgySubagentStep,
  AgySubagentSummary,
  AgySubagentTelemetry,
  AgySubagentTranscript,
} from "../agy/subagentTranscript.ts";
import { AgySubagentError } from "../agy/subagentTranscript.ts";
import type { ThreadMessage, ToolCallRecord } from "../types.ts";

/**
 * Pi subagent tracking & transcript projection aligned with Agy Hub's
 * `/api/threads/:id/subagents` and `/api/threads/:id/subagent/:childId` contract.
 *
 * Supports `@tintinweb/pi-subagents` (`Agent`, `SubagentWorkflow`, `get_subagent_result`,
 * `steer_subagent`) as well as generic Pi subagent tool names (`subagent`, `workflow`,
 * `invoke_subagent`).
 */

const PI_SUBAGENT_SPAWN_TOOLS = new Set([
  "agent",
  "subagent",
  "subagentworkflow",
  "workflow",
  "run_workflow",
  "invoke_subagent",
]);
const PI_SUBAGENT_RESULT_TOOLS = new Set([
  "get_subagent_result",
  "subagent_result",
  "check_subagent",
]);
const PI_SUBAGENT_STEER_TOOLS = new Set([
  "steer_subagent",
  "send_subagent_message",
]);

const MAX_OUTPUT_FILE_BYTES = 8 * 1024 * 1024;
const DEFAULT_STEP_TEXT_LIMIT = 8_000;
const FULL_STEP_TEXT_LIMIT = 32_000;

export type PiSubagentToolRole = "invoke" | "status" | "message";

export interface PiSubagentTrackedRecord {
  childId: string;
  toolCallId: string;
  label: string;
  agentName: string | null;
  subagentType: string | null;
  status: AgySubagentStatus;
  prompt: string | null;
  responseText: string | null;
  activity: string | null;
  modelName: string | null;
  toolUses: number;
  turnCount: number;
  durationMs: number | null;
  outputFile: string | null;
  updatedAt: string;
}

export function classifyPiSubagentTool(toolName: string): PiSubagentToolRole | null {
  const norm = toolName.trim().toLowerCase();
  if (PI_SUBAGENT_SPAWN_TOOLS.has(norm)) return "invoke";
  if (PI_SUBAGENT_RESULT_TOOLS.has(norm)) return "status";
  if (PI_SUBAGENT_STEER_TOOLS.has(norm)) return "message";
  return null;
}

export function isPiSubagentTool(toolName: string): boolean {
  return classifyPiSubagentTool(toolName) !== null;
}

/** Matches `@tintinweb/pi-subagents/src/output-file.ts:encodeCwd`. */
export function encodePiSubagentCwd(cwd: string): string {
  return cwd
    .replace(/[/\\]/g, "-")
    .replace(/^[A-Za-z]:-/, "")
    .replace(/^-+/, "");
}

/** Extract Pi session UUID from a `.jsonl` session filename (e.g. `2026-..._<uuid>.jsonl`). */
export function extractPiSessionIdFromFile(sessionFile: string | null | undefined): string | null {
  if (!sessionFile) return null;
  const base = path.basename(sessionFile, path.extname(sessionFile));
  const uuidMatch = /([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$/i.exec(base);
  if (uuidMatch?.[1]) return uuidMatch[1];
  const parts = base.split("_");
  const tail = parts[parts.length - 1]?.trim();
  return tail && tail.length >= 6 ? tail : null;
}

export function resolvePiSubagentOutputFile(
  cwd: string,
  sessionId: string | null | undefined,
  agentId: string,
): string | null {
  if (!cwd || !sessionId || !agentId) return null;
  if (!/^[a-zA-Z0-9._-]+$/.test(agentId) || agentId.includes("..")) return null;
  const uid = typeof process.getuid === "function" ? process.getuid() : 0;
  const encoded = encodePiSubagentCwd(cwd);
  return path.join(os.tmpdir(), `pi-subagents-${uid}`, encoded, sessionId, "tasks", `${agentId}.output`);
}

function mapPiSubagentStatus(
  rawDetailsStatus: unknown,
  fallbackToolStatus: "running" | "completed" | "error",
  isBackgroundRequested: boolean,
): AgySubagentStatus {
  const norm = typeof rawDetailsStatus === "string" ? rawDetailsStatus.trim().toLowerCase() : "";
  if (norm === "running" || norm === "queued" || norm === "background") return "running";
  if (norm === "completed" || norm === "steered" || norm === "done") return "completed";
  if (norm === "aborted" || norm === "stopped" || norm === "killed") return "killed";
  if (norm === "error" || norm === "failed") return "failed";
  if (fallbackToolStatus === "error") return "failed";
  if (fallbackToolStatus === "running") return "running";
  return isBackgroundRequested ? "running" : "completed";
}

function extractDetailsObject(result: unknown): Record<string, unknown> | null {
  if (typeof result !== "object" || result === null) return null;
  const rec = result as Record<string, unknown>;
  if (typeof rec.details === "object" && rec.details !== null) {
    return rec.details as Record<string, unknown>;
  }
  return null;
}

function extractAgentIdFromText(text: string | null | undefined): string | null {
  if (!text) return null;
  const patterns = [
    /\(ID:\s*([a-zA-Z0-9._-]{4,64})\)/i,
    /\bAgent:\s*([a-zA-Z0-9._-]{4,64})\b/i,
    /\b(?:agentId|agent_id|taskId|task_id|runId|conversationId)["']?\s*[:=]\s*["']?([a-zA-Z0-9._-]{4,64})/i,
  ];
  for (const re of patterns) {
    const m = re.exec(text);
    if (m?.[1]) return m[1];
  }
  return null;
}

function pickNonEmptyString(...values: unknown[]): string | null {
  for (const v of values) {
    if (typeof v === "string" && v.trim().length > 0) return v.trim();
  }
  return null;
}

export interface ExtractedPiSubagentEvent {
  readonly role: PiSubagentToolRole;
  readonly childId: string;
  readonly label: string;
  readonly agentName: string | null;
  readonly subagentType: string | null;
  readonly status: AgySubagentStatus;
  readonly prompt: string | null;
  readonly responseText: string | null;
  readonly activity: string | null;
  readonly modelName: string | null;
  readonly toolUses: number;
  readonly turnCount: number;
  readonly durationMs: number | null;
  readonly outputFile: string | null;
}

export function extractPiSubagentEvent(input: {
  readonly toolCallId: string;
  readonly toolName: string;
  readonly args: Record<string, unknown>;
  readonly toolStatus: "running" | "completed" | "error";
  readonly resultText: string | null;
  readonly rawResult?: unknown;
  readonly durationMs?: number | null;
  readonly cwd?: string;
  readonly piSessionId?: string | null;
}): ExtractedPiSubagentEvent | null {
  const role = classifyPiSubagentTool(input.toolName);
  if (!role) return null;

  const details = extractDetailsObject(input.rawResult);
  const childId =
    pickNonEmptyString(
      details?.agentId,
      details?.taskId,
      details?.id,
      details?.runId,
      input.args.agent_id,
      input.args.agentId,
      input.args.resume,
      extractAgentIdFromText(input.resultText),
    ) ?? input.toolCallId;

  const subagentType = pickNonEmptyString(
    details?.subagentType,
    input.args.subagent_type,
    input.args.typeName,
    input.args.TypeName,
  );
  const agentName = pickNonEmptyString(
    input.args.name,
    input.args.Role,
    input.args.role,
    details?.displayName,
    subagentType,
  );
  const description = pickNonEmptyString(
    details?.description,
    input.args.description,
    input.args.Description,
    input.args.scriptPath,
  );
  const label =
    description ??
    agentName ??
    (input.toolName.trim().toLowerCase().includes("workflow") ? "子代理工作流" : "子代理");

  const isBgHint =
    details?.status === "background" ||
    (input.resultText !== null && /Running in background\s*\(ID:/i.test(input.resultText));

  const status =
    role === "message"
      ? "running"
      : mapPiSubagentStatus(details?.status, input.toolStatus, isBgHint);

  const prompt = pickNonEmptyString(input.args.prompt, input.args.Prompt, input.args.message);
  const activity = pickNonEmptyString(details?.activity);
  const modelName = pickNonEmptyString(details?.modelName, input.args.model);
  const toolUses =
    typeof details?.toolUses === "number" && Number.isFinite(details.toolUses)
      ? Math.max(0, Math.floor(details.toolUses))
      : 0;
  const turnCount =
    typeof details?.turnCount === "number" && Number.isFinite(details.turnCount)
      ? Math.max(0, Math.floor(details.turnCount))
      : 0;
  const durationMs =
    typeof details?.durationMs === "number" && Number.isFinite(details.durationMs)
      ? Math.max(0, Math.floor(details.durationMs))
      : typeof input.durationMs === "number" && Number.isFinite(input.durationMs)
        ? Math.max(0, Math.floor(input.durationMs))
        : null;

  const explicitOutputFile = pickNonEmptyString(details?.outputFile);
  const derivedOutputFile =
    explicitOutputFile ??
    (input.cwd && input.piSessionId
      ? resolvePiSubagentOutputFile(input.cwd, input.piSessionId, childId)
      : null);

  return {
    role,
    childId,
    label,
    agentName,
    subagentType,
    status,
    prompt,
    responseText: input.resultText && input.resultText.trim().length > 0 ? input.resultText : null,
    activity,
    modelName,
    toolUses,
    turnCount,
    durationMs,
    outputFile: derivedOutputFile,
  };
}

/** Merge a new Pi subagent event into the per-thread tracked map. */
export function upsertTrackedPiSubagent(
  map: Map<string, PiSubagentTrackedRecord>,
  event: ExtractedPiSubagentEvent,
  toolCallId: string,
): PiSubagentTrackedRecord {
  const key = event.childId.toLowerCase();
  const prev = map.get(key);
  const nowIso = new Date().toISOString();

  // If this tool call started with a synthetic toolCallId key and later resolved to a real
  // agentId (e.g. from `details.agentId`), migrate the previous provisional entry so we don't duplicate.
  const provisionalKey = toolCallId.toLowerCase();
  const provisional = provisionalKey !== key ? map.get(provisionalKey) : undefined;
  if (provisional && provisionalKey !== key) {
    map.delete(provisionalKey);
  }
  const base = prev ?? provisional;

  const next: PiSubagentTrackedRecord = {
    childId: event.childId,
    toolCallId: base?.toolCallId ?? toolCallId,
    label: event.role === "invoke" || !base?.label ? event.label : base.label,
    agentName: event.agentName ?? base?.agentName ?? null,
    subagentType: event.subagentType ?? base?.subagentType ?? null,
    status: event.status,
    prompt: event.role === "invoke" ? (event.prompt ?? base?.prompt ?? null) : (base?.prompt ?? event.prompt ?? null),
    responseText:
      event.role === "message"
        ? (base?.responseText ?? null)
        : (event.responseText ?? base?.responseText ?? null),
    activity: event.activity ?? base?.activity ?? null,
    modelName: event.modelName ?? base?.modelName ?? null,
    toolUses: Math.max(event.toolUses, base?.toolUses ?? 0),
    turnCount: Math.max(event.turnCount, base?.turnCount ?? 0),
    durationMs: event.durationMs ?? base?.durationMs ?? null,
    outputFile: event.outputFile ?? base?.outputFile ?? null,
    updatedAt: nowIso,
  };
  map.set(key, next);
  return next;
}

/** Reconstruct Pi subagent records from persisted thread messages + live tool calls. */
export function collectPiSubagentsFromMessages(input: {
  readonly messages: readonly ThreadMessage[];
  readonly liveToolCalls?: readonly ToolCallRecord[];
  readonly liveTracked?: ReadonlyMap<string, PiSubagentTrackedRecord>;
  readonly cwd?: string;
  readonly piSessionId?: string | null;
}): Map<string, PiSubagentTrackedRecord> {
  const merged = new Map<string, PiSubagentTrackedRecord>();

  const ingestToolCall = (tc: ToolCallRecord) => {
    if (!isPiSubagentTool(tc.toolName) && tc.taskKind !== "subagent") return;
    let argsObj: Record<string, unknown> = {};
    if (tc.argsJson && tc.argsJson.trim().startsWith("{")) {
      try {
        const parsed = JSON.parse(tc.argsJson) as unknown;
        if (typeof parsed === "object" && parsed !== null) {
          argsObj = parsed as Record<string, unknown>;
        }
      } catch {
        argsObj = {};
      }
    }
    const extracted = extractPiSubagentEvent({
      toolCallId: tc.toolCallId,
      toolName: tc.toolName,
      args: argsObj,
      toolStatus: tc.status,
      resultText: tc.resultText,
      durationMs: tc.durationMs,
      cwd: input.cwd,
      piSessionId: input.piSessionId,
    });
    if (!extracted) return;
    const childId = tc.taskId?.trim() || extracted.childId;
    const label = tc.taskLabel?.trim() || extracted.label;
    upsertTrackedPiSubagent(
      merged,
      { ...extracted, childId, label },
      tc.toolCallId,
    );
  };

  for (const msg of input.messages) {
    for (const tc of msg.toolCalls) ingestToolCall(tc);
  }
  for (const tc of input.liveToolCalls ?? []) {
    ingestToolCall(tc);
  }

  // Live in-memory records have the freshest runtime status, toolUses, activity, outputFile.
  if (input.liveTracked) {
    for (const [k, rec] of input.liveTracked.entries()) {
      const existing = merged.get(k);
      merged.set(k, {
        ...existing,
        ...rec,
        prompt: rec.prompt ?? existing?.prompt ?? null,
        responseText: rec.responseText ?? existing?.responseText ?? null,
        outputFile: rec.outputFile ?? existing?.outputFile ?? null,
      });
    }
  }

  return merged;
}

function summarizeToolArgsBrief(args: unknown): string | undefined {
  if (typeof args !== "object" || args === null) return undefined;
  const obj = args as Record<string, unknown>;
  for (const key of ["path", "file_path", "command", "pattern", "query", "description", "subject"]) {
    const val = obj[key];
    if (typeof val === "string" && val.trim()) {
      return val.trim().slice(0, 140);
    }
  }
  return undefined;
}

/**
 * Parses `@tintinweb/pi-subagents`'s `.output` JSONL file into `AgySubagentStep[]` + telemetry.
 */
export function parsePiSubagentOutputJsonl(
  rawText: string,
  full = false,
): {
  readonly steps: readonly AgySubagentStep[];
  readonly telemetry: AgySubagentTelemetry;
} {
  const limit = full ? FULL_STEP_TEXT_LIMIT : DEFAULT_STEP_TEXT_LIMIT;
  const steps: AgySubagentStep[] = [];
  const pendingToolsById = new Map<string, number>();

  let model: string | null = null;
  let inputTokens = 0;
  let outputTokens = 0;
  let cacheReadTokens = 0;
  let firstTs: number | null = null;
  let lastTs: number | null = null;

  for (const rawLine of rawText.split("\n")) {
    const line = rawLine.trim();
    if (!line || !line.startsWith("{")) continue;
    let entry: Record<string, unknown>;
    try {
      entry = JSON.parse(line) as Record<string, unknown>;
    } catch {
      continue; // Ignore half-written streaming JSONL tail
    }

    if (typeof entry.timestamp === "string") {
      const parsedTs = Date.parse(entry.timestamp);
      if (Number.isFinite(parsedTs)) {
        if (firstTs === null) firstTs = parsedTs;
        lastTs = parsedTs;
      }
    }

    const msg =
      typeof entry.message === "object" && entry.message !== null
        ? (entry.message as Record<string, unknown>)
        : null;
    if (!msg) continue;

    const role = typeof msg.role === "string" ? msg.role : String(entry.type ?? "");
    if (typeof msg.model === "string" && msg.model.trim()) {
      model = msg.model.trim();
    }
    if (typeof msg.usage === "object" && msg.usage !== null) {
      const u = msg.usage as Record<string, unknown>;
      if (typeof u.input === "number") inputTokens += u.input;
      if (typeof u.output === "number") outputTokens += u.output;
      if (typeof u.cacheRead === "number") cacheReadTokens += u.cacheRead;
    }

    const content = msg.content;
    if (role === "user") {
      const text =
        typeof content === "string"
          ? content
          : Array.isArray(content)
            ? content
                .map((b) => (typeof b === "object" && b !== null && typeof (b as { text?: unknown }).text === "string" ? (b as { text: string }).text : ""))
                .filter(Boolean)
                .join("\n")
            : "";
      if (text.trim()) {
        steps.push({ kind: "user", text: text.slice(0, limit) });
      }
      continue;
    }

    if (role === "assistant") {
      if (typeof content === "string" && content.trim()) {
        steps.push({ kind: "agent", text: content.slice(0, limit) });
        continue;
      }
      if (!Array.isArray(content)) continue;
      for (const block of content) {
        if (typeof block !== "object" || block === null) continue;
        const b = block as Record<string, unknown>;
        const bType = typeof b.type === "string" ? b.type : "";
        if (bType === "thinking") {
          const t = typeof b.thinking === "string" ? b.thinking : typeof b.text === "string" ? b.text : "";
          if (t.trim()) steps.push({ kind: "thinking", text: t.slice(0, limit) });
        } else if (bType === "text") {
          const t = typeof b.text === "string" ? b.text : "";
          if (t.trim()) steps.push({ kind: "agent", text: t.slice(0, limit) });
        } else if (bType === "toolCall" || bType === "tool_use") {
          const toolName = pickNonEmptyString(b.name, b.toolName) ?? "tool";
          const toolArgs = summarizeToolArgsBrief(b.arguments ?? b.input);
          const idx = steps.length;
          steps.push({
            kind: "tool",
            text: toolArgs ?? "",
            toolName,
            toolArgs,
            status: "completed",
          });
          const id = pickNonEmptyString(b.id, b.toolCallId);
          if (id) pendingToolsById.set(id, idx);
        }
      }
      continue;
    }

    if (role === "toolResult" || entry.type === "toolResult") {
      const id = pickNonEmptyString(msg.toolCallId, msg.tool_use_id);
      const isErr = msg.isError === true;
      const resultText = Array.isArray(content)
        ? content
            .map((b) => (typeof b === "object" && b !== null && typeof (b as { text?: unknown }).text === "string" ? (b as { text: string }).text : ""))
            .filter(Boolean)
            .join("\n")
        : typeof content === "string"
          ? content
          : "";
      if (id && pendingToolsById.has(id)) {
        const idx = pendingToolsById.get(id)!;
        const prev = steps[idx]!;
        steps[idx] = {
          ...prev,
          text: resultText ? resultText.slice(0, Math.min(limit, 1200)) : prev.text,
          status: isErr ? "error" : "completed",
        };
      }
    }
  }

  return {
    steps,
    telemetry: {
      model,
      inputTokens,
      outputTokens,
      cacheReadTokens,
      durationMs: firstTs !== null && lastTs !== null && lastTs >= firstTs ? lastTs - firstTs : null,
    },
  };
}

function readOutputFileSafely(outputFile: string | null): string | null {
  if (!outputFile) return null;
  try {
    if (!fs.existsSync(outputFile)) return null;
    const stat = fs.statSync(outputFile);
    if (!stat.isFile() || stat.size > MAX_OUTPUT_FILE_BYTES) return null;
    return fs.readFileSync(outputFile, "utf8");
  } catch {
    return null;
  }
}

export function buildPiSubagentSummaries(
  threadId: string,
  records: ReadonlyMap<string, PiSubagentTrackedRecord>,
): readonly AgySubagentSummary[] {
  const out: AgySubagentSummary[] = [];
  for (const rec of records.values()) {
    const hasFile = Boolean(rec.outputFile && fs.existsSync(rec.outputFile));
    const preview = (rec.activity || rec.responseText || rec.prompt || "")
      .replace(/\s+/g, " ")
      .trim()
      .slice(0, 140) || null;
    out.push({
      childId: rec.childId,
      parentId: threadId,
      directParentId: threadId,
      depth: 1,
      status: rec.status,
      title: rec.label,
      agentName: rec.agentName ?? rec.subagentType,
      preview,
      stepCount: Math.max(rec.toolUses + rec.turnCount, rec.responseText ? 1 : 0),
      killed: rec.status === "killed",
      updatedAt: rec.updatedAt,
      hasTranscript: hasFile || Boolean(rec.prompt || rec.responseText),
    });
  }
  return out.sort((a, b) => {
    const rank = (s: AgySubagentStatus) => (s === "running" ? 0 : s === "failed" ? 1 : 2);
    return rank(a.status) - rank(b.status);
  });
}

export function buildPiSubagentTranscript(input: {
  readonly threadId: string;
  readonly childId: string;
  readonly records: ReadonlyMap<string, PiSubagentTrackedRecord>;
  readonly full?: boolean;
}): AgySubagentTranscript {
  const targetKey = input.childId.trim().toLowerCase();
  const rec = input.records.get(targetKey);
  if (!rec) {
    throw new AgySubagentError("NOT_FOUND", `未找到 Pi 子代理记录: ${input.childId}`);
  }

  const rawJsonl = readOutputFileSafely(rec.outputFile);
  let steps: readonly AgySubagentStep[] = [];
  let telemetry: AgySubagentTelemetry = {
    model: rec.modelName,
    inputTokens: 0,
    outputTokens: 0,
    cacheReadTokens: 0,
    durationMs: rec.durationMs,
  };

  if (rawJsonl) {
    const parsed = parsePiSubagentOutputJsonl(rawJsonl, input.full === true);
    steps = parsed.steps;
    telemetry = {
      model: parsed.telemetry.model ?? rec.modelName,
      inputTokens: parsed.telemetry.inputTokens,
      outputTokens: parsed.telemetry.outputTokens,
      cacheReadTokens: parsed.telemetry.cacheReadTokens,
      durationMs: rec.durationMs ?? parsed.telemetry.durationMs,
    };
  }

  // Synthesize readable steps when `.output` file isn't present on disk (or still empty)
  if (steps.length === 0) {
    const fallbackSteps: AgySubagentStep[] = [];
    if (rec.prompt) {
      fallbackSteps.push({ kind: "user", text: rec.prompt });
    }
    if (rec.activity && rec.status === "running") {
      fallbackSteps.push({ kind: "thinking", text: rec.activity });
    }
    if (rec.responseText) {
      fallbackSteps.push({ kind: "agent", text: rec.responseText });
    }
    steps = fallbackSteps;
  }

  return {
    childId: rec.childId,
    parentId: input.threadId,
    directParentId: input.threadId,
    depth: 1,
    title: rec.label,
    agentName: rec.agentName ?? rec.subagentType,
    stepCount: Math.max(steps.length, rec.toolUses + rec.turnCount),
    killed: rec.status === "killed",
    updatedAt: rec.updatedAt,
    status: rec.status,
    telemetry,
    hasTruncatedSteps: false,
    fullLoaded: input.full === true,
    steps,
  };
}
