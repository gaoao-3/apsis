import { describe, expect, it } from "vitest";
import type { SwarmMemberInfo, SwarmSnapshot, ToolCallRecord } from "../types/api";
import {
  computeSwarmCounts,
  deriveChannelsFromSnapshot,
  deriveScreenshotsFromSnapshot,
  deriveSwarmSummaryBadge,
  extractPostChannelMentions,
  extractPostMentions,
  extractPostSeqRefs,
  extractPostTags,
  extractStandalonePlanTasks,
  extractSwarmSidecarLinks,
  formatSwarmControlMessage,
  formatSwarmMemberStatusLabel,
  groupPlanWorkstreamsByOutcome,
  isSwarmSidecarUri,
  linkifyBareSwarmSidecarUris,
  normalizeSwarmModalTab,
  parseSwarmSidecarUri,
  parseSwarmToolCallMeta,
  preprocessSwarmPostMarkdown,
  stripInlineScreenshotLines,
} from "./swarm";

function makeMember(overrides: Partial<SwarmMemberInfo> & { name: string }): SwarmMemberInfo {
  return {
    conversationId: `conv-${overrides.name}`,
    model: "claude-sonnet",
    role: "worker",
    status: "waiting",
    wakeMode: "mentions",
    unreadCount: 0,
    lastReadSeq: 5,
    stepCount: 10,
    activity: null,
    lastError: null,
    killed: false,
    updatedAtMs: 1_700_000_000_000,
    ...overrides,
  };
}

function makeSnapshot(overrides: Partial<SwarmSnapshot> = {}): SwarmSnapshot {
  return {
    found: true,
    coordinatorConvId: "coord-1",
    title: "Apsis Swarm Upgrade",
    headSeq: 12,
    workingCount: 1,
    waitingCount: 1,
    killedCount: 0,
    narratorState: "absent",
    overview: null,
    plan: null,
    swarmMeta: null,
    systemAttention: [],
    members: [],
    posts: [],
    fetchedAt: "2027-01-01T12:00:00.000Z",
    ...overrides,
  };
}

describe("Swarm sidecar URI parsing & linkification", () => {
  it("recognizes and parses deep-link params from sidecar://swarm URIs", () => {
    expect(isSwarmSidecarUri("sidecar://swarm/swarm_board/?auto_open=false")).toBe(true);
    expect(isSwarmSidecarUri("https://example.com")).toBe(false);

    const parsed = parseSwarmSidecarUri(
      "sidecar://swarm/open_board?tab=board&channel=ui&seq=14&member=web-swarm",
    );
    expect(parsed).toEqual({
      rawUri: "sidecar://swarm/open_board?tab=board&channel=ui&seq=14&member=web-swarm",
      tab: "board",
      channel: "ui",
      seq: 14,
      member: "web-swarm",
    });

    const hashSeq = parseSwarmSidecarUri("sidecar://swarm/swarm_board/#27");
    expect(hashSeq?.tab).toBe("board");
    expect(hashSeq?.seq).toBe(27);

    expect(normalizeSwarmModalTab("screenshots")).toBe("timeline");
    expect(normalizeSwarmModalTab("reel")).toBe("timeline");
    expect(normalizeSwarmModalTab("feed")).toBe("board");
    expect(normalizeSwarmModalTab("posts")).toBe("board");
    expect(normalizeSwarmModalTab("roster")).toBe("members");
    expect(normalizeSwarmModalTab("summary")).toBe("overview");
    expect(normalizeSwarmModalTab("unknown")).toBeUndefined();
  });

  it("extracts both markdown links and bare sidecar://swarm URIs while ignoring code spans", () => {
    const md = [
      "See [Open the Swarm UI](sidecar://swarm/swarm_board/?auto_open=false).",
      "Or jump directly: sidecar://swarm/open_board?tab=timeline",
      "Ignored in code: `sidecar://swarm/ignored`",
    ].join("\n");

    const links = extractSwarmSidecarLinks(md);
    expect(links).toEqual([
      { label: "Open the Swarm UI", uri: "sidecar://swarm/swarm_board/?auto_open=false" },
      { label: "打开蜂群看板", uri: "sidecar://swarm/open_board?tab=timeline" },
    ]);

    const linkified = linkifyBareSwarmSidecarUris(md);
    expect(linkified).toContain("[Open the Swarm UI](sidecar://swarm/swarm_board/?auto_open=false)");
    expect(linkified).toContain("[打开蜂群看板](sidecar://swarm/open_board?tab=timeline)");
    expect(linkified).toContain("`sidecar://swarm/ignored`");
  });
});

describe("Swarm unified counts & badge consistency", () => {
  it("excludes coordinator and role workers (monitor/narrator) and counts stopped/stuck/quota/error accurately", () => {
    const snap = makeSnapshot({
      workingCount: 1,
      waitingCount: 1,
      stoppedCount: 1,
      stuckCount: 1,
      quotaCount: 1,
      errorCount: 1,
      killedCount: 1,
      totalWorkers: 5,
      members: [
        makeMember({ name: "coordinator", role: "coordinator", status: "waiting" }),
        makeMember({ name: "monitor", role: "monitor", status: "working", isRoleWorker: true }),
        makeMember({ name: "narrator-1", role: "worker", status: "working" }),
        makeMember({ name: "web-swarm", status: "working" }),
        makeMember({ name: "daemon-swarm", status: "waiting" }),
        makeMember({ name: "android-swarm", status: "stopped" }),
        makeMember({ name: "verifier", status: "stuck" }),
        makeMember({ name: "helper-1", status: "quota" }),
        makeMember({ name: "old-worker", status: "killed", killed: true }),
      ],
    });

    const counts = computeSwarmCounts(snap);
    expect(counts.totalWorkers).toBe(5);
    expect(counts.workingCount).toBe(1);
    expect(counts.waitingCount).toBe(1);
    expect(counts.stoppedCount).toBe(1);
    expect(counts.stuckCount).toBe(1);
    expect(counts.quotaCount).toBe(1);
    expect(counts.errorCount).toBe(1);
    expect(counts.killedCount).toBe(1);
    expect(counts.active).toBe(true);

    const badge = deriveSwarmSummaryBadge(snap, null);
    expect(badge?.activeWorkers).toEqual(["web-swarm"]);
    expect(badge?.quotaAlert).toBe(true);
    expect(badge?.stallAlert).toBe(true);
    expect(formatSwarmMemberStatusLabel("stopped")).toBe("已暂停");
  });

  it("supports legacy ThreadSwarmSummary totalCount and v2 totalWorkers", () => {
    const legacy = deriveSwarmSummaryBadge(null, {
      title: "Legacy Swarm",
      active: true,
      workingCount: 2,
      waitingCount: 1,
      errorCount: 0,
      totalCount: 3,
      updatedAtMs: 123,
    });
    expect(legacy?.totalWorkers).toBe(3);
    expect(legacy?.active).toBe(true);

    const v2 = deriveSwarmSummaryBadge(null, {
      title: "V2 Swarm",
      active: false,
      workingCount: 0,
      waitingCount: 2,
      stoppedCount: 1,
      errorCount: 0,
      totalCount: 99,
      totalWorkers: 3,
      needsYou: true,
      updatedAtMs: 123,
    });
    expect(v2?.totalWorkers).toBe(3);
    expect(v2?.stoppedCount).toBe(1);
    expect(v2?.needsYou).toBe(true);
  });
});

describe("Swarm board post parsing, markdown preprocessing, channels & screenshots", () => {
  it("extracts tags, @mentions, @#channel, #seq refs, and strips Screenshot lines", () => {
    const post = {
      text: "@coordinator [done] [quota] Updated @#ui per #4 and #12\nScreenshot: /tmp/shot.png | After fix",
      mentions: ["coordinator"],
      channelMentions: [],
      seqRefs: [],
      tags: [],
    };
    expect(extractPostTags(post)).toEqual(["done", "quota"]);
    expect(extractPostMentions(post)).toEqual(["coordinator"]);
    expect(extractPostChannelMentions(post)).toEqual(["ui"]);
    expect(extractPostSeqRefs(post)).toEqual([4, 12]);
    expect(stripInlineScreenshotLines(post.text)).toBe(
      "@coordinator [done] [quota] Updated @#ui per #4 and #12",
    );
  });

  it("preprocesses @mention, @#channel, and #seq into interactive links without touching code blocks", () => {
    const raw = "Ping @web-swarm in @#ui about #10.\n```ts\nconst x = '@not-a-mention #99';\n```\nInline `@code #42`.";
    const out = preprocessSwarmPostMarkdown(raw);
    expect(out).toContain("[@web-swarm](apsis-swarm://mention/web-swarm)");
    expect(out).toContain("[@#ui](apsis-swarm://channel/ui)");
    expect(out).toContain("[#10](apsis-swarm://seq/10)");
    expect(out).toContain("const x = '@not-a-mention #99';");
    expect(out).toContain("`@code #42`");
  });

  it("derives channels, screenshots, control messages, and outcome-grouped plan tasks", () => {
    const snap = makeSnapshot({
      plan: {
        goalTitle: "Ship Swarm v2",
        goalLine: "Full parity",
        tasks: {
          "web-swarm": "Upgrade web board",
          "extra-helper": "Audit docs",
        },
        threads: [{ id: "t1", title: "Web Layer", goal: "Board + WS", tasks: ["web-swarm"] }],
        updatedAt: "2027-01-01T12:00:00.000Z",
      },
      posts: [
        {
          seq: 1,
          agent: "coordinator",
          text: "",
          time: "2027-01-01 12:00:00",
          mentions: [],
          channel: "ui",
          control: { op: "create", channel: "ui", topic: "Frontend polish" },
        },
        {
          seq: 2,
          agent: "web-swarm",
          text: "UI preview ready",
          time: "2027-01-01 12:01:00",
          mentions: [],
          channel: "ui",
          screenshots: [
            {
              id: "shot-1",
              seq: 2,
              agent: "web-swarm",
              channel: "ui",
              caption: "Desktop 1440",
              time: "2027-01-01 12:01:00",
              fileName: "shot.png",
              assetUrl: "/api/threads/t1/hub/swarm/screenshots/shot-1",
            },
          ],
        },
      ],
    });

    const channels = deriveChannelsFromSnapshot(snap);
    expect(channels.map((c) => c.name)).toEqual(["main", "ui"]);
    expect(channels[1].topic).toBe("Frontend polish");
    expect(channels[1].postCount).toBe(1);

    const shots = deriveScreenshotsFromSnapshot(snap);
    expect(shots).toHaveLength(1);
    expect(shots[0].id).toBe("shot-1");

    expect(formatSwarmControlMessage(snap.posts[0].control!, "coordinator")).toContain("#ui");
    expect(extractStandalonePlanTasks(snap)).toEqual([{ worker: "extra-helper", task: "Audit docs" }]);

    const grouped = groupPlanWorkstreamsByOutcome([
      { id: "1", title: "Done WS", owners: ["a"], state: "done", note: "" },
      { id: "2", title: "Blocked WS", owners: ["b"], state: "blocked", note: "" },
      { id: "3", title: "Active WS", owners: ["c"], state: "active", note: "" },
    ]);
    expect(grouped.map((g) => g.key)).toEqual(["attention", "active", "done"]);
  });
});

describe("Semantic Swarm tool-call metadata parser", () => {
  it("parses swarm, post_message, read_board, and swarm_wait (both v2 taskKind and legacy)", () => {
    const addTc: ToolCallRecord = {
      toolCallId: "tc-1",
      toolName: "swarm",
      argsSummary: "add web-swarm",
      argsJson: JSON.stringify({ action: "add", name: "web-swarm", workspace: "share", model: "gemini-3" }),
      status: "completed",
      resultText: "[Open the Swarm UI](sidecar://swarm/swarm_board/?auto_open=false)",
      durationMs: 120,
      taskKind: "swarm",
      taskAction: "add",
    };
    const addMeta = parseSwarmToolCallMeta(addTc);
    expect(addMeta?.title).toBe("召集成员 @web-swarm");
    expect(addMeta?.workspaceMode).toBe("share");
    expect(addMeta?.openBoardUri).toBe("sidecar://swarm/swarm_board/?auto_open=false");

    const postTc: ToolCallRecord = {
      toolCallId: "tc-2",
      toolName: "post_message",
      argsSummary: "",
      argsJson: JSON.stringify({ text: "@coordinator [done] Finished #6", channel: "ui" }),
      status: "completed",
      resultText: JSON.stringify({ status: "posted", seq: 11 }),
      durationMs: 45,
    };
    const postMeta = parseSwarmToolCallMeta(postTc);
    expect(postMeta?.title).toBe("发布公告至 #ui");
    expect(postMeta?.seq).toBe(11);
    expect(postMeta?.tags).toEqual(["done"]);

    const waitTc: ToolCallRecord = {
      toolCallId: "tc-3",
      toolName: "swarm_wait",
      argsSummary: "",
      argsJson: JSON.stringify({ since: 11, mentions_only: true }),
      status: "running",
      resultText: null,
      durationMs: null,
    };
    const waitMeta = parseSwarmToolCallMeta(waitTc);
    expect(waitMeta?.isParked).toBe(true);
    expect(waitMeta?.title).toBe("休眠等待蜂群消息");
    expect(waitMeta?.subtitle).toContain("since #11");
  });
});
