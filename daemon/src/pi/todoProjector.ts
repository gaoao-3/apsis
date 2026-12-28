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
 * Projects Pi's `todo` tool call (args + optional result) onto the current TodoItem list.
 */
export function applyTodoToolCall(
  current: readonly TodoItem[],
  args: Record<string, unknown>,
  resultText: string | null,
): TodoItem[] {
  const action = typeof args.action === "string" ? args.action : "";
  const list = current.map((item) => ({ ...item }));

  if (action === "clear") {
    return [];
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

  return list;
}
