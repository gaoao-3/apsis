import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { describe, it } from "node:test";
import {
  extractBoardMentions,
  listRecentSwarms,
  readSwarmSnapshotForConversation,
  resolveSafeConvDir,
} from "./HubSwarmReader.ts";
import {
  createHubTerminalWsSession,
  parseHubTerminalInfo,
  sendHubTerminalInput,
} from "./HubTerminalBridge.ts";
import type { HubConnectClient } from "./HubConnectClient.ts";

describe("Milestone 6 — Swarm Reader & Terminal Bridge", () => {
  it("reads coordinator & worker swarm snapshots, view.json overview, board mentions, and transcript statuses", () => {
    const tmpBrain = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-test-"));
    try {
      const coordId = "coord-conv-1";
      const workerId = "worker-conv-2";
      const stuckId = "worker-conv-3";
      const swarmDir = path.join(tmpBrain, coordId, ".system_generated", "swarm");
      fs.mkdirSync(swarmDir, { recursive: true });
      fs.mkdirSync(path.join(tmpBrain, workerId, ".system_generated", "logs"), { recursive: true });
      fs.mkdirSync(path.join(tmpBrain, stuckId, ".system_generated", "logs"), { recursive: true });

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Refactor Auth & Tests",
          members: {
            coordinator: { conversation_id: coordId, model: "neon-xhigh", role: "coordinator", last_read_seq: 2 },
            backend: { conversation_id: workerId, model: "helium-high", role: "worker", wake_mode: "mentions", last_read_seq: 1 },
            qa: { conversation_id: stuckId, model: "carbon-high", role: "worker", last_read_seq: 2 },
            narrator: { conversation_id: "nar-4", model: "flash", role: "narrator", last_read_seq: 2 },
          },
        }),
      );

      fs.writeFileSync(
        path.join(swarmDir, "board.jsonl"),
        [
          JSON.stringify({ seq: 1, agent: "coordinator", text: "@backend please update JWT middleware", time: "2026-12-26T10:00:00Z" }),
          JSON.stringify({ seq: 2, agent: "backend", text: "@all tests passing, ready for @qa review", time: "2026-12-26T10:02:00Z" }),
        ].join("\n") + "\n",
      );

      fs.writeFileSync(
        path.join(swarmDir, "view.json"),
        JSON.stringify({
          version: 1,
          as_of_seq: 2,
          headline: "Auth refactor 80% complete",
          phase: { label: "Verification", index: 2, total: 3 },
          attention: [
            { id: "a1", kind: "review", severity: "high", title: "Ready for QA sign-off", why: "JWT tests green", refs: [{ seq: 2, member: "backend" }] },
          ],
          workstreams: [
            { id: "w1", title: "Backend JWT", owners: ["backend"], state: "done", note: "All 24 tests pass" },
            { id: "w2", title: "E2E QA", owners: ["qa"], state: "active", note: "Running regression" },
          ],
          milestones: [{ id: "m1", text: "Zero regressions on auth" }],
          risks: [{ id: "r1", text: "Token rotation edge case" }],
        }),
      );

      // Worker 2 is currently running a tool
      fs.writeFileSync(
        path.join(tmpBrain, workerId, ".system_generated", "logs", "transcript.jsonl"),
        JSON.stringify({ type: "TOOL_CALL", tool: "run_command", status: "RUNNING" }) + "\n",
      );
      // Worker 3 hit a quota error
      fs.writeFileSync(
        path.join(tmpBrain, stuckId, ".system_generated", "logs", "transcript.jsonl"),
        JSON.stringify({ type: "ERROR_MESSAGE", error: "RESOURCE_EXHAUSTED: 429 quota exceeded" }) + "\n",
      );

      // Lookup by coordinator ID
      const snap = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain] });
      assert.equal(snap.found, true);
      assert.equal(snap.title, "Refactor Auth & Tests");
      assert.equal(snap.headSeq, 2);
      assert.equal(snap.posts.length, 2);
      assert.deepEqual(snap.posts[1]!.mentions, ["all", "qa"]);
      assert.equal(snap.overview?.headline, "Auth refactor 80% complete");
      assert.equal(snap.overview?.phaseLabel, "Verification");
      assert.equal(snap.overview?.workstreams.length, 2);

      const backend = snap.members.find((m) => m.name === "backend")!;
      assert.equal(backend.status, "working");
      assert.equal(backend.unreadCount, 1);

      const qa = snap.members.find((m) => m.name === "qa")!;
      assert.equal(qa.status, "quota");
      assert.ok(snap.systemAttention.some((a) => a.kind === "quota" && a.targetMember === "qa"));

      // Lookup by worker conversation ID also resolves the same swarm!
      const workerSnap = readSwarmSnapshotForConversation(workerId, { brainRoots: [tmpBrain] });
      assert.equal(workerSnap.found, true);
      assert.equal(workerSnap.coordinatorConvId, coordId);

      // Recent swarms list finds it
      const recent = listRecentSwarms({ brainRoots: [tmpBrain] });
      assert.equal(recent.length, 1);
      assert.equal(recent[0]!.coordinatorConvId, coordId);

      // Path traversal protection
      assert.equal(resolveSafeConvDir(tmpBrain, "../etc/passwd"), null);
      assert.equal(resolveSafeConvDir(tmpBrain, "a/b"), null);
      assert.deepEqual(extractBoardMentions("hi @Fola and @all, cc test@example.com"), ["fola", "all"]);
    } finally {
      fs.rmSync(tmpBrain, { recursive: true, force: true });
    }
  });

  it("streams terminal output & forwards input/resize over HubTerminalWsSession", async () => {
    const sentToHub: Array<Record<string, unknown>> = [];
    const clientFrames: Array<Record<string, unknown>> = [];

    const mockClient = {
      async *streamTerminalOutput() {
        yield {
          output: Buffer.from("hello from pty\r\n").toString("base64"),
          isScrollback: true,
          title: "zsh",
          cwd: "/tmp",
        };
        yield {
          output: Buffer.from("$ ").toString("base64"),
          isScrollback: false,
        };
      },
      async sendTerminalInput(input: Record<string, unknown>) {
        sentToHub.push(input);
        return { ackedOffset: "3" };
      },
    } as unknown as HubConnectClient;

    const mockWs = {
      send(s: string) {
        clientFrames.push(JSON.parse(s) as Record<string, unknown>);
      },
      close() {},
    } as unknown as Parameters<typeof createHubTerminalWsSession>[0];

    const session = createHubTerminalWsSession(mockWs, mockClient, "term-1");
    session.handleClientMessage(JSON.stringify({ type: "input", data: "ls\n" }));
    session.handleClientMessage(JSON.stringify({ type: "resize", cols: 100, rows: 30 }));
    await new Promise((r) => setTimeout(r, 25));

    assert.ok(clientFrames.some((f) => f.type === "ready" && f.terminalId === "term-1"));
    assert.ok(clientFrames.some((f) => f.type === "output" && f.data === "hello from pty\r\n" && f.isScrollback === true));
    assert.equal(sentToHub.length, 2);
    assert.equal(Buffer.from(String(sentToHub[0]!.input), "base64").toString("utf8"), "ls\n");
    assert.deepEqual(sentToHub[1]!.resize, { cols: 100, rows: 30 });

    const directAck = await sendHubTerminalInput(mockClient, { terminalId: "term-1", data: "pwd\n" });
    assert.equal(directAck.ackedOffset, 3);

    const parsed = parseHubTerminalInfo({ terminalId: "t9", pid: 1234, title: "bash", cwd: "/work" });
    assert.equal(parsed?.terminalId, "t9");
    assert.equal(parsed?.running, true);

    session.close();
  });
});
