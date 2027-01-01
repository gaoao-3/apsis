import { describe, expect, it } from "vitest";
import type { LiveStreamState, ThreadMessage } from "../types/api";
import {
  dedupeMessagesById,
  reconcileVisibleMessagesAndLiveStream,
  sanitizeLiveStreamForMessages,
} from "./timeline";

function makeMsg(id: string, role: ThreadMessage["role"], text: string): ThreadMessage {
  return {
    id,
    threadId: "ffa69a30-4508-4284-9725-ae84654e3070",
    role,
    text,
    thinking: null,
    toolCalls: [],
    attachments: [],
    usage: null,
    createdAt: "2027-01-01T15:24:00.000Z",
  };
}

describe("web timeline message & liveStream reconciliation", () => {
  it("drops stale liveStream when activeMessageId already precedes a newer user message", () => {
    const prevId = "ffa69a30-4508-4284-9725-ae84654e3070:hub-a:194";
    const messages = [
      makeMsg("u1", "user", "开始排查"),
      makeMsg(prevId, "assistant", "第一轮已完成"),
      makeMsg("u2", "user", "继续验证"),
    ];
    const staleLive: LiveStreamState = {
      activeMessageId: prevId,
      text: "第一轮已完成",
      thinking: "",
      toolCalls: [],
    };

    expect(sanitizeLiveStreamForMessages(messages, staleLive)).toBeNull();
    const out = reconcileVisibleMessagesAndLiveStream(messages, staleLive);
    expect(out.effectiveLiveStream).toBeNull();
    expect(out.visibleMessages.map((m) => m.id)).toEqual(["u1", prevId, "u2"]);
  });

  it("hides committed trailing assistant duplicate while liveStream updates the same ID", () => {
    const prevId = "ffa69a30-4508-4284-9725-ae84654e3070:hub-a:194";
    const messages = [
      makeMsg("u1", "user", "开始排查"),
      makeMsg(prevId, "assistant", "partial"),
    ];
    const live: LiveStreamState = {
      activeMessageId: prevId,
      text: "partial + more",
      thinking: "",
      toolCalls: [],
    };

    const out = reconcileVisibleMessagesAndLiveStream(messages, live);
    expect(out.effectiveLiveStream).toEqual(live);
    expect(out.visibleMessages.map((m) => m.id)).toEqual(["u1"]);
  });

  it("deduplicates repeated message IDs keeping the latest version", () => {
    const messages = [
      makeMsg("a1", "assistant", "v1"),
      makeMsg("a1", "assistant", "v2"),
    ];
    const deduped = dedupeMessagesById(messages);
    expect(deduped).toHaveLength(1);
    expect(deduped[0].text).toBe("v2");
  });
});
