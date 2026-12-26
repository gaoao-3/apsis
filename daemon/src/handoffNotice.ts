import type { ThreadEngine, ThreadMessage } from "./types.ts";

export type HandoffNoticeKind = "context_handoff" | "channel_switch" | "model_switch";

export interface HandoffNoticeSpec {
  readonly kind: HandoffNoticeKind;
  readonly fromLabel: string;
  readonly toLabel: string;
  readonly carriedHistory?: boolean;
  readonly freshContext?: boolean;
}

export interface ParsedHandoffNotice {
  readonly kind: HandoffNoticeKind;
  readonly fromLabel: string;
  readonly toLabel: string;
  readonly carriedHistory: boolean;
  readonly freshContext: boolean;
}

export type HandoffNoticePlan =
  | { readonly action: "noop" }
  | { readonly action: "append"; readonly text: string }
  | { readonly action: "update"; readonly messageId: string; readonly text: string }
  | { readonly action: "delete"; readonly messageId: string };

const ENGINE_DISPLAY_NAMES: Record<ThreadEngine, string> = {
  pi: "Pi",
  agy: "Antigravity",
  claude: "Claude Code",
  codex: "OpenAI Codex",
};

const PREFIX_TO_KIND: ReadonlyArray<readonly [string, HandoffNoticeKind]> = [
  ["上下文交接：", "context_handoff"],
  ["上下文交接:", "context_handoff"],
  ["已切换渠道：", "channel_switch"],
  ["已切换渠道:", "channel_switch"],
  ["已切换模型：", "model_switch"],
  ["已切换模型:", "model_switch"],
];

export function formatEngineFallbackName(engine: ThreadEngine): string {
  return ENGINE_DISPLAY_NAMES[engine] ?? engine;
}

export function cleanModelDisplayLabel(input: {
  readonly modelName?: string | null;
  readonly modelId?: string | null;
  readonly provider?: string | null;
}): string | null {
  const name = input.modelName?.trim();
  if (name) return name;
  const rawId = input.modelId?.trim();
  if (rawId) {
    // 去掉冗余的 provider/ 前缀（如 anthropic/claude-sonnet-4）保持灰字行紧凑
    const slashIdx = rawId.indexOf("/");
    if (slashIdx > 0 && slashIdx < rawId.length - 1) {
      return rawId.slice(slashIdx + 1);
    }
    return rawId;
  }
  const provider = input.provider?.trim();
  return provider || null;
}

export function formatChannelEndpointLabel(input: {
  readonly channelName?: string | null;
  readonly engine: ThreadEngine;
  readonly modelName?: string | null;
  readonly modelId?: string | null;
  readonly provider?: string | null;
}): string {
  const channel = input.channelName?.trim() || formatEngineFallbackName(input.engine);
  const model = cleanModelDisplayLabel({
    modelName: input.modelName,
    modelId: input.modelId,
    provider: null,
  });
  if (!model || model.toLowerCase() === channel.toLowerCase()) {
    return channel;
  }
  return `${channel} · ${model}`;
}

export function formatHandoffNoticeText(spec: HandoffNoticeSpec): string {
  const from = spec.fromLabel.trim();
  const to = spec.toLabel.trim();
  const arrow = from ? `${from} → ${to}` : to;
  if (spec.kind === "context_handoff") {
    const suffix = spec.carriedHistory
      ? "（已携带历史摘要）"
      : spec.freshContext
        ? "（新上下文）"
        : "";
    return `上下文交接：${arrow}${suffix}`;
  }
  if (spec.kind === "channel_switch") {
    return `已切换渠道：${arrow}`;
  }
  return `已切换模型：${arrow}`;
}

export function parseHandoffNoticeText(raw: string | null | undefined): ParsedHandoffNotice | null {
  const text = (raw ?? "").trim();
  if (!text) return null;

  let matchedKind: HandoffNoticeKind | null = null;
  let body = "";
  for (const [prefix, kind] of PREFIX_TO_KIND) {
    if (text.startsWith(prefix)) {
      matchedKind = kind;
      body = text.slice(prefix.length).trim();
      break;
    }
  }
  if (!matchedKind || !body) return null;

  let carriedHistory = false;
  let freshContext = false;
  const suffixMatch = /[（(]([^）)]+)[）)]$/.exec(body);
  if (suffixMatch) {
    const tag = suffixMatch[1]!.trim();
    if (tag.includes("摘要") || tag.includes("历史")) {
      carriedHistory = true;
    } else if (tag.includes("新上下文")) {
      freshContext = true;
    }
    body = body.slice(0, suffixMatch.index).trim();
  }

  const arrowIdx = body.indexOf("→");
  if (arrowIdx < 0) return null;
  const fromLabel = body.slice(0, arrowIdx).trim();
  const toLabel = body.slice(arrowIdx + 1).trim();
  if (!fromLabel || !toLabel) return null;

  return {
    kind: matchedKind,
    fromLabel,
    toLabel,
    carriedHistory,
    freshContext,
  };
}

function norm(label: string): string {
  return label
    .trim()
    .replace(/\s*[（(](?:low|medium|high|xhigh)[）)]\s*$/i, "")
    .toLowerCase();
}

/**
 * 规划交接/切换灰字提示的落库动作（对齐 T3 Code：零刷屏合并连续切换）：
 * 1. 会话尚无任何 user/assistant 消息时不插入，避免污染空会话；
 * 2. 若末尾已有同类切换提示，保留最初起点、合并为 A → C；
 * 3. 若连续切回原点（A → B → A），自动删除末尾冗余提示；
 * 4. 刚切完渠道紧接着改模型，直接把目标模型合并进交接终点，保持单行清爽。
 */
export function planHandoffNoticeUpdate(input: {
  readonly hasConversationMessages: boolean;
  readonly lastMessage: Pick<ThreadMessage, "id" | "role" | "text"> | null;
  readonly next: HandoffNoticeSpec;
  readonly nextChannelLabelWithModel?: string | null;
}): HandoffNoticePlan {
  if (!input.hasConversationMessages) return { action: "noop" };
  const from = input.next.fromLabel.trim();
  const to = input.next.toLabel.trim();
  if (!from || !to || norm(from) === norm(to)) {
    return { action: "noop" };
  }

  const last = input.lastMessage;
  if (last && last.role === "system") {
    const prev = parseHandoffNoticeText(last.text);
    if (prev) {
      const sameFamily =
        prev.kind === input.next.kind ||
        ((prev.kind === "context_handoff" || prev.kind === "channel_switch") &&
          (input.next.kind === "context_handoff" || input.next.kind === "channel_switch"));

      if (sameFamily) {
        if (norm(prev.fromLabel) === norm(to)) {
          return { action: "delete", messageId: last.id };
        }
        const mergedKind: HandoffNoticeKind =
          prev.kind === "context_handoff" || input.next.kind === "context_handoff"
            ? "context_handoff"
            : input.next.kind;
        const carriedHistory =
          mergedKind === "context_handoff" &&
          Boolean(input.next.carriedHistory ?? prev.carriedHistory);
        const freshContext =
          mergedKind === "context_handoff" &&
          !carriedHistory &&
          Boolean(input.next.freshContext ?? prev.freshContext);
        return {
          action: "update",
          messageId: last.id,
          text: formatHandoffNoticeText({
            kind: mergedKind,
            fromLabel: prev.fromLabel,
            toLabel: to,
            carriedHistory,
            freshContext,
          }),
        };
      }

      // 刚切完渠道/交接，发送前顺手改目标模型 -> 合并到同一条交接行终点，不连发两条灰字
      if (
        (prev.kind === "context_handoff" || prev.kind === "channel_switch") &&
        input.next.kind === "model_switch" &&
        input.nextChannelLabelWithModel?.trim()
      ) {
        const mergedTo = input.nextChannelLabelWithModel.trim();
        if (norm(prev.fromLabel) === norm(mergedTo)) {
          return { action: "delete", messageId: last.id };
        }
        return {
          action: "update",
          messageId: last.id,
          text: formatHandoffNoticeText({
            kind: prev.kind,
            fromLabel: prev.fromLabel,
            toLabel: mergedTo,
            carriedHistory: prev.carriedHistory,
            freshContext: prev.freshContext,
          }),
        };
      }
    }
  }

  return {
    action: "append",
    text: formatHandoffNoticeText(input.next),
  };
}
