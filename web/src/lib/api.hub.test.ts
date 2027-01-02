import { afterEach, describe, expect, it, vi } from "vitest";
import { ApsisApiClient } from "./api";

describe("ApsisApiClient Hub advanced endpoints", () => {
  const origFetch = globalThis.fetch;

  afterEach(() => {
    globalThis.fetch = origFetch;
  });

  function stubJsonFetch(responseBody: unknown) {
    const calls: Array<{ url: string; method: string; body: unknown; auth: string | null }> = [];
    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const headers = new Headers(init?.headers);
      calls.push({
        url: String(input),
        method: init?.method || "GET",
        body: typeof init?.body === "string" ? JSON.parse(init.body) : init?.body ?? null,
        auth: headers.get("Authorization"),
      });
      return new Response(JSON.stringify(responseBody), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }) as unknown as typeof fetch;
    return calls;
  }

  it("calls side-questions CRUD endpoints with exact Daemon paths and payloads", async () => {
    const api = new ApsisApiClient({ baseUrl: "http://127.0.0.1:3888", token: "kc_test" });

    const listCalls = stubJsonFetch({ hubConnected: true, items: [] });
    await api.listHubSideQuestions("th/1");
    expect(listCalls[0]).toEqual({
      url: "http://127.0.0.1:3888/api/threads/th%2F1/hub/side-questions",
      method: "GET",
      body: null,
      auth: "Bearer kc_test",
    });

    const createCalls = stubJsonFetch({ sideId: "sq_1", status: "running", messages: [] });
    await api.createHubSideQuestion("th-1", { question: "这段架构为什么这样设计？", title: "架构追问" });
    expect(createCalls[0]).toEqual({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/side-questions",
      method: "POST",
      body: { question: "这段架构为什么这样设计？", title: "架构追问" },
      auth: "Bearer kc_test",
    });

    const replyCalls = stubJsonFetch({ sideId: "sq_1", status: "running", messages: [] });
    await api.sendHubSideQuestionMessage("th-1", "sq_1", "再展开说明");
    expect(replyCalls[0]).toEqual({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/side-questions/sq_1/messages",
      method: "POST",
      body: { text: "再展开说明" },
      auth: "Bearer kc_test",
    });

    const delCalls = stubJsonFetch({ ok: true });
    await api.deleteHubSideQuestion("th-1", "sq_1");
    expect(delCalls[0]).toEqual({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/side-questions/sq_1",
      method: "DELETE",
      body: null,
      auth: "Bearer kc_test",
    });
  });

  it("calls chapters, checkpoints, and step-revert endpoints with exact contracts", async () => {
    const api = new ApsisApiClient({ baseUrl: "http://127.0.0.1:3888", token: "kc_test" });

    const chapCalls = stubJsonFetch({ hubConnected: true, chapters: [] });
    await api.getHubChapters("th-1");
    expect(chapCalls[0].url).toBe("http://127.0.0.1:3888/api/threads/th-1/hub/chapters");

    const cpCalls = stubJsonFetch({ checkpoints: [] });
    await api.listCheckpoints("th-1", 30);
    expect(cpCalls[0].url).toBe("http://127.0.0.1:3888/api/threads/th-1/checkpoints?limit=30");

    const createCpCalls = stubJsonFetch({ checkpoint: { id: "cp_1" }, checkpoints: [] });
    await api.createCheckpoint("th-1", "重构前备份");
    expect(createCpCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/checkpoints",
      method: "POST",
      body: { label: "重构前备份" },
    });

    const diffCalls = stubJsonFetch({ checkpointId: "cp_1", filesChanged: 0 });
    await api.getCheckpointDiff("th-1", "cp_1");
    expect(diffCalls[0].url).toBe("http://127.0.0.1:3888/api/threads/th-1/checkpoints/cp_1/diff");

    const restoreCalls = stubJsonFetch({ ok: true, checkpoints: [] });
    await api.restoreCheckpoint("th-1", "cp_1");
    expect(restoreCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/checkpoints/cp_1/restore",
      method: "POST",
    });

    const previewCalls = stubJsonFetch({ messageId: "m1", stepIndex: 2, messagesToRemove: 4, affectedFiles: [] });
    await api.previewThreadRevert("th-1", { messageId: "m1", conversationOnly: false });
    expect(previewCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/revert-preview",
      method: "POST",
      body: { messageId: "m1", conversationOnly: false },
    });

    const revertCalls = stubJsonFetch({ ok: true, removedMessages: 4, prefillText: "old", conversationOnly: true, stepIndex: 2 });
    await api.revertThreadToStep("th-1", { messageId: "m1", conversationOnly: true });
    expect(revertCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/revert",
      method: "POST",
      body: { messageId: "m1", conversationOnly: true },
    });
  });

  it("calls Hub turn-diff, code-action-diff, discard-files, and battle endpoints with exact contracts", async () => {
    const api = new ApsisApiClient({ baseUrl: "http://127.0.0.1:3888", token: "kc_test" });

    const codeDiffCalls = stubJsonFetch({ stepIndex: 7, endLine: 20, additions: 3, deletions: 1, lines: [] });
    await api.getHubCodeActionDiff("th-1", 7.9);
    expect(codeDiffCalls[0].url).toBe(
      "http://127.0.0.1:3888/api/threads/th-1/hub/code-action-diff?stepIndex=7",
    );

    const agyModelsCalls = stubJsonFetch({
      models: [{ modelId: "gemini-4-neon", name: "Gemini 4 Neon", contextWindow: 1000000 }],
    });
    await api.listAntigravityModels(true);
    expect(agyModelsCalls[0].url).toBe("http://127.0.0.1:3888/api/antigravity/models?force=1");

    const turnDiffCalls = stubJsonFetch({
      stepIndex: 12,
      turnEndIndexExclusive: 15,
      totalAdditions: 5,
      totalDeletions: 2,
      files: [],
    });
    await api.getHubTurnDiff("th-1", 12, true);
    expect(turnDiffCalls[0].url).toBe(
      "http://127.0.0.1:3888/api/threads/th-1/hub/turn-diff?stepIndex=12&statsOnly=1",
    );

    const discardCalls = stubJsonFetch({ ok: true, discarded: 2 });
    await api.discardHubFileChanges("th-1", ["src/a.ts", "src/b.ts"]);
    expect(discardCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/discard-files",
      method: "POST",
      body: { paths: ["src/a.ts", "src/b.ts"] },
    });

    const startBattleCalls = stubJsonFetch({ active: true, battleId: "bt_1", arms: [] });
    await api.startHubBattle("th-1", {
      prompt: "重构路由并补齐测试",
      models: ["gemini-2.5-pro", "claude-sonnet-4"],
      cloneStrategy: "overlay",
    });
    expect(startBattleCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/battle/start",
      method: "POST",
      body: {
        prompt: "重构路由并补齐测试",
        models: ["gemini-2.5-pro", "claude-sonnet-4"],
        cloneStrategy: "overlay",
      },
    });

    const stateCalls = stubJsonFetch({ active: true, battleId: "bt_1", arms: [] });
    await api.getHubBattleState("th-1");
    expect(stateCalls[0].url).toBe("http://127.0.0.1:3888/api/threads/th-1/hub/battle");

    const armDiffCalls = stubJsonFetch({ armId: "arm/1", totalAdditions: 4, totalDeletions: 1, files: [] });
    await api.getHubBattleArmDiff("th-1", "arm/1");
    expect(armDiffCalls[0].url).toBe(
      "http://127.0.0.1:3888/api/threads/th-1/hub/battle/arm%2F1/diff",
    );

    const elimCalls = stubJsonFetch({ active: true, battleId: "bt_1", arms: [] });
    await api.eliminateHubBattleArm("th-1", "arm/1");
    expect(elimCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/battle/arm%2F1/eliminate",
      method: "POST",
    });

    const endCalls = stubJsonFetch({ ok: true, mainConversationId: "c1", winningModel: "m1", state: { active: false } });
    await api.endHubBattle("th-1", {
      winnerConversationId: "arm_2",
      endType: "winner",
      mergeStrategy: "safe_merge",
      forceStopRunning: true,
    });
    expect(endCalls[0]).toMatchObject({
      url: "http://127.0.0.1:3888/api/threads/th-1/hub/battle/end",
      method: "POST",
      body: {
        winnerConversationId: "arm_2",
        endType: "winner",
        mergeStrategy: "safe_merge",
        forceStopRunning: true,
      },
    });
  });
});
