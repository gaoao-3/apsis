import type { TodoItem } from "../types.ts";

function normalizeStatus(raw: unknown): TodoItem["status"] {
  const norm = typeof raw === "string" ? raw.trim().toLowerCase() : "";
  if (norm === "completed" || norm === "done") return "completed";
  if (norm === "in_progress" || norm === "running") return "in_progress";
  if (norm === "skipped" || norm === "skip") return "skipped";
  if (norm === "failed" || norm === "error") return "failed";
  return "pending";
}

function parseIdsFromResultText(text: string | null): number[] {
  if (!text) return [];
  const ids: number[] = [];
  for (const match of text.matchAll(/Created #(\d+):/g)) {
    const n = Number.parseInt(match[1] ?? "", 10);
    if (Number.isFinite(n)) ids.push(n);
  }
  return ids;
}

/**
 * Extracts an authoritative TodoItem snapshot from `@juicesharp/rpiv-todo`'s
 * `result.details.tasks` envelope (filtering out `status === "deleted"` tombstones).
 * Returns `null` when the result does not carry a structured `tasks` array.
 */
export function extractTodoSnapshotFromResult(result: unknown): TodoItem[] | null {
  if (typeof result !== "object" || result === null) return null;
  const obj = result as Record<string, unknown>;
  const details =
    typeof obj.details === "object" && obj.details !== null
      ? (obj.details as Record<string, unknown>)
      : null;
  if (!details) return null;

  const rawTasks = Array.isArray(details.tasks)
    ? details.tasks
    : Array.isArray(details.todos)
      ? details.todos
      : Array.isArray(details.steps)
        ? details.steps
        : null;
  if (!rawTasks) return null;

  const out: TodoItem[] = [];
  rawTasks.forEach((entry, idx) => {
    if (typeof entry !== "object" || entry === null) return;
    const rec = entry as Record<string, unknown>;
    const rawStatus = typeof rec.status === "string" ? rec.status.trim().toLowerCase() : "";
    if (rawStatus === "deleted") return;
    const subject =
      (typeof rec.subject === "string" && rec.subject.trim()) ||
      (typeof rec.title === "string" && rec.title.trim()) ||
      (typeof rec.content === "string" && rec.content.trim()) ||
      "";
    if (!subject) return;
    const id = typeof rec.id === "number" && Number.isFinite(rec.id) ? rec.id : idx + 1;
    out.push({
      id,
      subject,
      description: typeof rec.description === "string" ? rec.description : "",
      activeForm: typeof rec.activeForm === "string" ? rec.activeForm : "",
      status: normalizeStatus(rec.status),
    });
  });
  return out;
}

/**
 * Fallback parser for `@juicesharp/rpiv-todo` `list` text output:
 * `[in_progress] #1 Build parser (Building parser) ⛓ #0`
 */
export function parseRpivTodoListText(text: string | null): TodoItem[] | null {
  if (!text) return null;
  if (text.trim() === "No tasks") return [];
  const lines = text.replace(/\r\n/g, "\n").split("\n");
  const out: TodoItem[] = [];
  const lineRe = /^\[(pending|in_progress|completed|done|skipped|failed|deleted)\]\s+#(\d+)\s+(.+)$/i;
  for (const raw of lines) {
    const m = lineRe.exec(raw.trim());
    if (!m) continue;
    const rawStatus = (m[1] ?? "").toLowerCase();
    if (rawStatus === "deleted") continue;
    const id = Number.parseInt(m[2] ?? "", 10);
    let rest = (m[3] ?? "").trim();
    // Strip trailing dependency annotation `⛓ #1,#2`
    rest = rest.replace(/\s+⛓\s*#\d+(?:,#\d+)*\s*$/, "").trim();
    // Extract optional trailing `(activeForm)` only when in_progress
    let activeForm = "";
    if (rawStatus === "in_progress") {
      const formMatch = /^(.*)\s+\(([^()]+)\)$/.exec(rest);
      if (formMatch && formMatch[1]?.trim()) {
        rest = formMatch[1].trim();
        activeForm = (formMatch[2] ?? "").trim();
      }
    }
    if (!rest) continue;
    out.push({
      id: Number.isFinite(id) ? id : out.length + 1,
      subject: rest,
      description: "",
      activeForm,
      status: normalizeStatus(rawStatus),
    });
  }
  return out.length > 0 ? out : null;
}

/**
 * Projects a flat `steps` / `todos` / `tasks` array argument (e.g. `update_steps`, `todowrite`, `todo`).
 */
export function projectStepsArrayTodos(argsObj: Record<string, unknown>): TodoItem[] | null {
  const rawSteps = Array.isArray(argsObj.steps)
    ? argsObj.steps
    : Array.isArray(argsObj.todos)
      ? argsObj.todos
      : Array.isArray(argsObj.tasks)
        ? argsObj.tasks
        : null;
  if (!rawSteps) return null;
  const out: TodoItem[] = [];
  rawSteps.forEach((entry, idx) => {
    if (typeof entry !== "object" || entry === null) return;
    const rec = entry as Record<string, unknown>;
    const rawStatus = typeof rec.status === "string" ? rec.status.trim().toLowerCase() : "";
    if (rawStatus === "deleted") return;
    const subject =
      (typeof rec.title === "string" && rec.title.trim()) ||
      (typeof rec.subject === "string" && rec.subject.trim()) ||
      (typeof rec.content === "string" && rec.content.trim()) ||
      "";
    if (!subject) return;
    out.push({
      id: typeof rec.id === "number" && Number.isFinite(rec.id) ? rec.id : idx + 1,
      subject,
      description: typeof rec.description === "string" ? rec.description : "",
      activeForm: typeof rec.activeForm === "string" ? rec.activeForm : "",
      status: normalizeStatus(rec.status),
    });
  });
  return out;
}

/**
 * Projects Pi's `todo` tool call (args + optional result text + optional structured result)
 * onto the current TodoItem list, preferring `@juicesharp/rpiv-todo`'s authoritative `result.details.tasks`.
 */
export function applyTodoToolCall(
  current: readonly TodoItem[],
  args: Record<string, unknown>,
  resultText: string | null,
  rawResult?: unknown,
): TodoItem[] {
  const fromDetails = extractTodoSnapshotFromResult(rawResult);
  if (fromDetails !== null) {
    return fromDetails;
  }

  const action = typeof args.action === "string" ? args.action.trim().toLowerCase() : "";
  const list = current.map((item) => ({ ...item }));

  if (action === "clear") {
    return [];
  }

  if (action === "list") {
    const parsedList = parseRpivTodoListText(resultText);
    if (parsedList !== null) return parsedList;
    return list;
  }

  if (action === "create") {
    const createdIds = parseIdsFromResultText(resultText);
    const itemsRaw = Array.isArray(args.tasks)
      ? args.tasks
      : typeof args.subject === "string"
        ? [{ subject: args.subject, description: args.description, activeForm: args.activeForm }]
        : [];

    let nextId = list.reduce((max, item) => Math.max(max, item.id), 0) + 1;
    itemsRaw.forEach((entry, index) => {
      if (typeof entry !== "object" || entry === null) return;
      const obj = entry as Record<string, unknown>;
      const subject = typeof obj.subject === "string" ? obj.subject.trim() : "";
      if (!subject) return;
      const id = createdIds[index] ?? nextId++;
      if (!list.some((existing) => existing.id === id)) {
        list.push({
          id,
          subject,
          description: typeof obj.description === "string" ? obj.description : "",
          activeForm: typeof obj.activeForm === "string" ? obj.activeForm : "",
          status: "pending",
        });
      }
    });
    return list;
  }

  if (action === "update" && typeof args.id === "number") {
    const idx = list.findIndex((item) => item.id === args.id);
    if (idx !== -1) {
      const target = list[idx]!;
      if (args.status === "deleted") {
        list.splice(idx, 1);
      } else {
        list[idx] = {
          ...target,
          subject: typeof args.subject === "string" ? args.subject : target.subject,
          description: typeof args.description === "string" ? args.description : target.description,
          activeForm: typeof args.activeForm === "string" ? args.activeForm : target.activeForm,
          status: args.status !== undefined ? normalizeStatus(args.status) : target.status,
        };
      }
    }
    return list;
  }

  if (action === "delete" && typeof args.id === "number") {
    return list.filter((item) => item.id !== args.id);
  }

  if (!action) {
    const fromFlat = projectStepsArrayTodos(args);
    if (fromFlat !== null) return fromFlat;
  }

  return list;
}

/**
 * Enriches a `todo` / step-plan tool call's `argsJson` with the settled `steps` snapshot
 * (matching Agy Hub's `update_steps` shape) so historical messages on Android & Web always
 * render exact progress without needing live incremental replay.
 */
export function serializePiTodoArgsJson(
  args: Record<string, unknown>,
  todos: readonly TodoItem[],
): string {
  const payload = {
    ...args,
    steps: todos.map((t) => ({
      id: t.id,
      title: t.subject,
      status: t.status === "completed" ? "done" : t.status,
      ...(t.activeForm ? { activeForm: t.activeForm } : {}),
    })),
  };
  return JSON.stringify(payload).slice(0, 6000);
}
