import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { describe, it } from "node:test";
import {
  extractBoardMentions,
  hydrateThreadSummariesWithSwarm,
  listRecentSwarms,
  readSwarmSnapshotForConversation,
  readThreadSwarmSummary,
  resolveSafeConvDir,
} from "./HubSwarmReader.ts";
import type { ThreadSummary } from "../types.ts";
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

  it("parses new Antigravity plan.json + swarm.json + real members.json wake_mode & transcript.jsonl schema", () => {
    const tmpBrain = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-plan-test-"));
    try {
      const coordId = "e8560edf-2808-499e-8d35-4f32eaca49d2";
      const rustCoreId = "ea5e2bca-41a6-4d32-b01b-719216110def";
      const tsWiringId = "cc232b7f-1331-422b-b4f6-315e4810239e";
      const verifierId = "f7d60357-52a9-4bd8-8b9c-14921761581e";
      const monitorId = "9a9ad6be-9e5d-4854-b252-6373b68bd594";
      const killedId = "deadbeef-0000-4000-8000-000000000001";
      const swarmDir = path.join(tmpBrain, coordId, ".system_generated", "swarm");
      fs.mkdirSync(swarmDir, { recursive: true });
      for (const id of [coordId, rustCoreId, tsWiringId, verifierId, monitorId]) {
        fs.mkdirSync(path.join(tmpBrain, id, ".system_generated", "logs"), { recursive: true });
      }

      fs.writeFileSync(
        path.join(swarmDir, "swarm.json"),
        JSON.stringify({
          version: 1,
          backend: "local",
          swarm_id: coordId,
          created_at: "2027-01-01T10:59:41Z",
        }),
      );

      fs.writeFileSync(
        path.join(swarmDir, "plan.json"),
        JSON.stringify({
          goal: {
            title: "Rust Stage 7A + Swarm & Attachment Fixes",
            line: "Build Rust engine, upgrade Swarm UI compat, fix Web previews.",
          },
          tasks: {
            "rust-core": "Build Rust agy_log scanner and release .node",
            "ts-wiring": "Wire nativeBridge and Stage 7A tests",
            verifier: "Audit parity and run dual-mode tests",
            monitor: "Watch board for stalls",
          },
          threads: [
            {
              id: "t-engine",
              title: "Rust Stage 7A core and TS integration",
              goal: "Parallel Rust engine wired into Daemon with fallback.",
              tasks: ["rust-core", "ts-wiring"],
            },
            {
              id: "t-verify",
              title: "Dual-mode verification and benchmark",
              goal: "Confirm parity and speedup.",
              tasks: ["verifier", "monitor"],
            },
          ],
        }),
      );

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Rust Stage 7A: agyLogSync & telemetryReader",
          members: {
            coordinator: {
              conversation_id: coordId,
              role: "coordinator",
              desired_state: "RUNNING",
              desired_model: "gemini-4-neon-xhigh",
              applied_model: "gemini-4-neon-xhigh",
              workspace_mode: "inherit",
              phase: "RUNNING",
              wake_mode: "mentions",
              wait_since: 6,
              last_read_seq: 6,
              killed: false,
            },
            "rust-core": {
              conversation_id: rustCoreId,
              role: "worker",
              desired_state: "RUNNING",
              desired_model: "gemini-4-neon-xhigh",
              applied_model: "gemini-4-neon-xhigh",
              workspace_mode: "share",
              phase: "RUNNING",
              wake_mode: "working",
              wait_since: 5,
              last_read_seq: 5,
              killed: false,
            },
            "ts-wiring": {
              conversation_id: tsWiringId,
              role: "worker",
              desired_state: "RUNNING",
              applied_model: "gemini-4-neon-high",
              workspace_mode: "inherit",
              phase: "RUNNING",
              wake_mode: "mentions",
              wait_since: 6,
              last_read_seq: 6,
              killed: false,
            },
            verifier: {
              conversation_id: verifierId,
              role: "worker",
              desired_state: "RUNNING",
              model: "gemini-4-neon-xhigh",
              workspace_mode: "inherit",
              phase: "RUNNING",
              wake_mode: "mentions",
              wait_since: 6,
              last_read_seq: 5,
              killed: false,
            },
            monitor: {
              conversation_id: monitorId,
              role: "worker",
              desired_state: "RUNNING",
              applied_model: "gemini-4-neon-xhigh",
              phase: "RUNNING",
              wake_mode: "mentions",
              wait_since: 6,
              last_read_seq: 6,
              killed: false,
            },
            "retired-helper": {
              conversation_id: killedId,
              role: "worker",
              phase: "KILLED",
              killed: true,
              last_read_seq: 2,
            },
          },
        }),
      );

      fs.writeFileSync(
        path.join(swarmDir, "board.jsonl"),
        [
          JSON.stringify({ seq: 1, agent: "coordinator", text: "@rust-core build Rust crate", time: "2027-01-01 18:59:41", kind: "brief" }),
          JSON.stringify({ seq: 6, agent: "ts-wiring", text: "@verifier [done] TypeScript bridge verified", time: "2027-01-01 19:03:59" }),
        ].join("\n") + "\n",
      );

      // Real Antigravity transcript.jsonl for rust-core: PLANNER_RESPONSE with update_focus + GENERIC DONE tool result,
      // while members.json has wake_mode === "working" -> must still report "working" with focus text!
      fs.writeFileSync(
        path.join(tmpBrain, rustCoreId, ".system_generated", "logs", "transcript.jsonl"),
        [
          JSON.stringify({
            step_index: 12,
            source: "MODEL",
            type: "PLANNER_RESPONSE",
            status: "DONE",
            model: "gemini-4-neon-xhigh",
            tool_calls: [
              { name: "update_focus", args: { focus: '"Compiling Rust agy_log scanner"' } },
              { name: "run_command", args: { CommandLine: '"cargo test"' } },
            ],
          }),
          JSON.stringify({
            step_index: 13,
            source: "MODEL",
            type: "GENERIC",
            status: "DONE",
            content: "Command exited with code 0.",
          }),
        ].join("\n") + "\n",
      );

      // Real transcript for verifier: called swarm_wait and parked
      fs.writeFileSync(
        path.join(tmpBrain, verifierId, ".system_generated", "logs", "transcript.jsonl"),
        [
          JSON.stringify({
            step_index: 5,
            source: "MODEL",
            type: "PLANNER_RESPONSE",
            status: "DONE",
            tool_calls: [{ name: "swarm_wait", args: { mentions_only: "true", since: "5" } }],
          }),
          JSON.stringify({
            step_index: 6,
            source: "MODEL",
            type: "GENERIC",
            status: "DONE",
            content: "Waiting for a message that calls on you by name.",
          }),
        ].join("\n") + "\n",
      );

      // Real transcript for monitor: old cron step RUNNING + latest step DONE (must be waiting, role="monitor")
      fs.writeFileSync(
        path.join(tmpBrain, monitorId, ".system_generated", "logs", "transcript.jsonl"),
        [
          JSON.stringify({ step_index: 5, source: "MODEL", type: "GENERIC", status: "RUNNING", content: "Cron started" }),
          JSON.stringify({ step_index: 15, source: "MODEL", type: "PLANNER_RESPONSE", status: "DONE", tool_calls: [{ name: "swarm_wait" }] }),
          JSON.stringify({ step_index: 16, source: "MODEL", type: "GENERIC", status: "DONE", content: "Waiting..." }),
        ].join("\n") + "\n",
      );

      const snap = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain] });
      assert.equal(snap.found, true);
      assert.equal(snap.title, "Rust Stage 7A: agyLogSync & telemetryReader");
      assert.equal(snap.headSeq, 6);
      assert.equal(snap.swarmMeta?.backend, "local");
      assert.equal(snap.swarmMeta?.version, 1);

      // Synthesized overview from plan.json (no view.json present!)
      assert.ok(snap.overview);
      assert.equal(snap.overview.source, "plan");
      assert.equal(snap.overview.headline, "Rust Stage 7A + Swarm & Attachment Fixes");
      assert.equal(snap.overview.summary, "Build Rust engine, upgrade Swarm UI compat, fix Web previews.");
      assert.equal(snap.overview.workstreams.length, 2);
      assert.equal(snap.overview.workstreams[0]!.id, "t-engine");
      assert.equal(snap.overview.workstreams[0]!.state, "active"); // rust-core is working
      assert.deepEqual(snap.overview.workstreams[0]!.owners, ["rust-core", "ts-wiring"]);
      assert.equal(snap.overview.workstreams[1]!.id, "t-verify");
      assert.equal(snap.overview.workstreams[1]!.state, "queued"); // verifier is waiting

      assert.ok(snap.plan);
      assert.equal(snap.plan.goalTitle, "Rust Stage 7A + Swarm & Attachment Fixes");
      assert.equal(snap.plan.tasks["rust-core"], "Build Rust agy_log scanner and release .node");

      // Member checks
      const rustCore = snap.members.find((m) => m.name === "rust-core")!;
      assert.equal(rustCore.status, "working");
      assert.equal(rustCore.model, "gemini-4-neon-xhigh");
      assert.equal(rustCore.activity, "Compiling Rust agy_log scanner");
      assert.equal(rustCore.stepCount, 14); // step_index 13 + 1
      assert.equal(rustCore.unreadCount, 1);
      assert.equal(rustCore.workspaceMode, "share");
      assert.equal(rustCore.task, "Build Rust agy_log scanner and release .node");

      const verifier = snap.members.find((m) => m.name === "verifier")!;
      assert.equal(verifier.status, "waiting");
      assert.equal(verifier.unreadCount, 1);

      const monitor = snap.members.find((m) => m.name === "monitor")!;
      assert.equal(monitor.role, "monitor");
      assert.equal(monitor.status, "waiting");

      const retired = snap.members.find((m) => m.name === "retired-helper")!;
      assert.equal(retired.killed, true);
      assert.equal(retired.status, "killed");

      // Coordinator is waiting/IDLE while rust-core is working -> lightweight swarmSummary reports active=true!
      const summary = readThreadSwarmSummary(coordId, { brainRoots: [tmpBrain], bypassCache: true });
      assert.ok(summary);
      assert.equal(summary.title, "Rust Stage 7A: agyLogSync & telemetryReader");
      assert.equal(summary.active, true);
      assert.equal(summary.workingCount, 1);
      assert.equal(summary.waitingCount, 3); // coordinator + ts-wiring + verifier (monitor & killed excluded)
      assert.equal(summary.errorCount, 0);
      assert.equal(summary.totalCount, 4);

      // Hydrate ThreadSummary list cleanly (leaves non-agy and non-swarm threads untouched)
      const mockThreads: ThreadSummary[] = [
        {
          id: "t1",
          projectId: null,
          projectName: null,
          title: "Coordinator Thread",
          cwd: "/tmp",
          worktreePath: null,
          branch: null,
          status: "idle",
          isCompacting: false,
          engine: "agy",
          channelId: "agy-hub",
          agySessionId: coordId,
          agyAccount: null,
          agyMode: null,
          agyPermission: "follow",
          provider: null,
          modelId: null,
          thinkingLevel: "medium",
          lastError: null,
          latestAssistantPreview: null,
          pendingRequest: null,
          todoSummary: { total: 0, completed: 0, activeSubject: null },
          contextPercent: 0,
          cacheHitRate: 0,
          pinnedAt: null,
          archivedAt: null,
          updatedAt: "2027-01-01T11:00:00Z",
          createdAt: "2027-01-01T10:00:00Z",
        },
        {
          id: "t2",
          projectId: null,
          projectName: null,
          title: "Plain Pi Thread",
          cwd: "/tmp",
          worktreePath: null,
          branch: null,
          status: "idle",
          isCompacting: false,
          engine: "pi",
          channelId: "pi",
          agySessionId: null,
          agyAccount: null,
          agyMode: null,
          agyPermission: "follow",
          provider: null,
          modelId: null,
          thinkingLevel: "medium",
          lastError: null,
          latestAssistantPreview: null,
          pendingRequest: null,
          todoSummary: { total: 0, completed: 0, activeSubject: null },
          contextPercent: 0,
          cacheHitRate: 0,
          pinnedAt: null,
          archivedAt: null,
          updatedAt: "2027-01-01T11:00:00Z",
          createdAt: "2027-01-01T10:00:00Z",
        },
      ];
      const hydrated = hydrateThreadSummariesWithSwarm(mockThreads, { brainRoots: [tmpBrain], bypassCache: true });
      assert.equal(hydrated[0]!.swarmSummary?.active, true);
      assert.equal(hydrated[0]!.swarmSummary?.workingCount, 1);
      assert.equal(hydrated[1]!.swarmSummary, undefined);
    } finally {
      fs.rmSync(tmpBrain, { recursive: true, force: true });
    }
  });
});
