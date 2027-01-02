import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { describe, it } from "node:test";
import {
  SwarmAssetError,
  extractBoardMentions,
  extractChannelMentions,
  extractPostTags,
  extractSeqRefs,
  hydrateThreadSummariesWithSwarm,
  listRecentSwarms,
  parseSidecarSwarmUri,
  readSwarmMemberTranscriptFromDisk,
  readSwarmScreenshotAsset,
  readSwarmSnapshotForConversation,
  readThreadSwarmSummary,
  resolveSafeConvDir,
} from "./HubSwarmReader.ts";
import { SwarmWatchService } from "./SwarmWatchService.ts";
import { mapStepToToolCall } from "./HubTrajectoryReducer.ts";
import { HubSubagentRegistry } from "./HubSubagentRegistry.ts";
import { AgyHubSessionManager } from "./AgyHubSessionManager.ts";
import { KeyCodeDatabase } from "../db.ts";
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
      // All *Ms timestamps emitted to JSON MUST be integers (never fractional mtimeMs floats that break Kotlin Long)
      assert.equal(Number.isInteger(recent[0]!.updatedAtMs), true);
      for (const m of snap.members) {
        if (m.updatedAtMs !== null) {
          assert.equal(Number.isInteger(m.updatedAtMs), true);
        }
      }
      for (const p of snap.posts) {
        if (p.timeMs !== null) {
          assert.equal(Number.isInteger(p.timeMs), true);
        }
      }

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
      // Contract v2 unified counts exclude coordinator, monitor/narrator, and killed workers.
      const summary = readThreadSwarmSummary(coordId, { brainRoots: [tmpBrain], bypassCache: true });
      assert.ok(summary);
      assert.equal(summary.title, "Rust Stage 7A: agyLogSync & telemetryReader");
      assert.equal(summary.active, true);
      assert.equal(summary.workingCount, 1);
      assert.equal(summary.waitingCount, 2); // ts-wiring + verifier (coordinator, monitor & killed excluded)
      assert.equal(summary.errorCount, 0);
      assert.equal(summary.totalWorkers, 3);
      assert.equal(summary.totalCount, 3);
      assert.deepEqual(summary.activeWorkers, ["rust-core"]);
      assert.equal(summary.headSeq, 6);
      assert.equal(summary.closed, false);

      // Snapshot counts match ThreadSwarmSummary identically
      assert.equal(snap.workingCount, 1);
      assert.equal(snap.waitingCount, 2);
      assert.equal(snap.totalWorkers, 3);
      assert.equal(snap.killedCount, 1);
      assert.equal(snap.stoppedCount, 0);
      assert.equal(snap.errorCount, 0);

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

  it("enforces transcript-first member status, stopped/bg/undelivered-stop, needsYou, closed, stall, and v2 conv IDs", () => {
    const tmpBrain = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-v2-status-"));
    try {
      const coordId = "v2/local/hina/hint/coord-v2";
      const bgId = "worker-bg-1";
      const stoppedId = "worker-stopped-2";
      const wakeOverrideId = "worker-wake-3";
      const monitorId = "monitor-conv-4";

      const swarmDir = path.join(tmpBrain, ...coordId.split("/"), ".system_generated", "swarm");
      fs.mkdirSync(swarmDir, { recursive: true });
      for (const id of [coordId, bgId, stoppedId, wakeOverrideId, monitorId]) {
        fs.mkdirSync(path.join(tmpBrain, ...id.split("/"), ".system_generated", "logs"), { recursive: true });
      }

      // v2/ 5-segment safe directory resolution works
      assert.ok(resolveSafeConvDir(tmpBrain, coordId));
      assert.equal(resolveSafeConvDir(tmpBrain, "v2/a/b/../c/d"), null);

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Swarm v2 Semantics",
          members: {
            coordinator: { conversation_id: coordId, role: "coordinator", phase: "RUNNING", wake_mode: "mentions", last_read_seq: 1 },
            "bg-worker": { conversation_id: bgId, role: "worker", phase: "RUNNING", wake_mode: "mentions", last_read_seq: 1 },
            "stopped-worker": { conversation_id: stoppedId, role: "worker", phase: "STOPPED", wake_mode: "mentions", last_read_seq: 1 },
            // wake_mode says "working", but transcript ended cleanly -> transcript MUST beat wake_mode!
            "done-worker": { conversation_id: wakeOverrideId, role: "worker", phase: "RUNNING", wake_mode: "working", last_read_seq: 1 },
            monitor: { conversation_id: monitorId, role: "monitor", phase: "RUNNING", wake_mode: "mentions", last_read_seq: 1 },
          },
        }),
      );

      // Coordinator ended turn asking the user a question -> needsYou=true
      fs.writeFileSync(
        path.join(tmpBrain, ...coordId.split("/"), ".system_generated", "logs", "transcript.jsonl"),
        [
          JSON.stringify({ step_index: 0, type: "PLANNER_RESPONSE", status: "DONE", content: "Ready to deploy. Should I push to prod?", tool_calls: [] }),
          // Trailing UI-only SYSTEM_SDK step MUST be ignored!
          JSON.stringify({ step_index: 1, source: "SYSTEM_SDK", type: "SYSTEM_MESSAGE", status: "DONE" }),
        ].join("\n") + "\n",
      );

      // bg-worker ended turn with no reply question, but has an active non-daemon background run_command
      const bgTranscriptPath = path.join(tmpBrain, bgId, ".system_generated", "logs", "transcript.jsonl");
      fs.writeFileSync(
        bgTranscriptPath,
        [
          JSON.stringify({
            step_index: 0,
            source: "MODEL",
            type: "PLANNER_RESPONSE",
            status: "DONE",
            tool_calls: [{ name: "run_command", args: { CommandLine: '"cargo build"', IsDaemon: "false" } }],
          }),
          JSON.stringify({
            step_index: 1,
            source: "MODEL",
            type: "GENERIC",
            status: "RUNNING",
            content: "Running as background task with task id: bg-task-77",
          }),
          JSON.stringify({
            step_index: 2,
            source: "MODEL",
            type: "PLANNER_RESPONSE",
            status: "DONE",
            content: "Build kicked off in background.",
            tool_calls: [],
          }),
        ].join("\n") + "\n",
      );

      // done-worker has wake_mode="working" in members.json, but transcript ended cleanly -> must be "waiting"!
      fs.writeFileSync(
        path.join(tmpBrain, wakeOverrideId, ".system_generated", "logs", "transcript.jsonl"),
        JSON.stringify({
          step_index: 0,
          source: "MODEL",
          type: "PLANNER_RESPONSE",
          status: "DONE",
          content: "Finished.",
          tool_calls: [],
        }) + "\n",
      );

      // Simulate old mtime (>15min ago) for bg-worker: background=true must NOT flip to "stuck"!
      const oldNowMs = Date.now() + 20 * 60 * 1000;
      const snap1 = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain], nowMs: oldNowMs });
      assert.equal(snap1.found, true);
      assert.equal(snap1.needsYou, true);
      assert.equal(snap1.closed, false);
      assert.equal(snap1.workingCount, 1);
      assert.equal(snap1.waitingCount, 1);
      assert.equal(snap1.stoppedCount, 1);
      assert.equal(snap1.stuckCount, 0);
      assert.equal(snap1.totalWorkers, 3);

      const bgMember = snap1.members.find((m) => m.name === "bg-worker")!;
      assert.equal(bgMember.status, "working");
      assert.equal(bgMember.background, true);

      const doneMember = snap1.members.find((m) => m.name === "done-worker")!;
      assert.equal(doneMember.status, "waiting");

      const stoppedMember = snap1.members.find((m) => m.name === "stopped-worker")!;
      assert.equal(stoppedMember.status, "stopped");

      // Now write an undelivered stop notice for bg-worker -> background task stops -> becomes waiting!
      const undeliveredDir = path.join(tmpBrain, bgId, ".system_generated", "messages", "undelivered");
      fs.mkdirSync(undeliveredDir, { recursive: true });
      fs.writeFileSync(
        path.join(undeliveredDir, "stop.json"),
        JSON.stringify({ content: "[Notice] All your subagents and background tasks have been stopped." }),
      );

      // Also update coordinator reply (no question) + post monitor [stall] -> stall surfaces!
      fs.writeFileSync(
        path.join(tmpBrain, ...coordId.split("/"), ".system_generated", "logs", "transcript.jsonl"),
        JSON.stringify({ step_index: 2, type: "PLANNER_RESPONSE", status: "DONE", content: "Waiting on monitor.", tool_calls: [] }) + "\n",
      );
      fs.writeFileSync(
        path.join(swarmDir, "board.jsonl"),
        JSON.stringify({ seq: 2, agent: "monitor", text: "@coordinator [stall] swarm has been quiet", time: "2027-01-01 20:05:00" }) + "\n",
      );

      const snap2 = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain] });
      assert.equal(snap2.workingCount, 0);
      assert.equal(snap2.needsYou, false);
      assert.ok(snap2.stall);
      assert.equal(snap2.stall.seq, 2);

      const sum2 = readThreadSwarmSummary(coordId, { brainRoots: [tmpBrain], bypassCache: true })!;
      assert.equal(sum2.stallAlert, true);
      assert.equal(sum2.active, false);

      // Now coordinator posts [done] -> swarm closes and stall clears!
      fs.appendFileSync(
        path.join(swarmDir, "board.jsonl"),
        JSON.stringify({ seq: 3, agent: "coordinator", text: "@all [done] All work landed and verified.", time: "2027-01-01 20:10:00" }) + "\n",
      );
      const snap3 = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain] });
      assert.equal(snap3.closed, true);
      assert.equal(snap3.stall, null);
    } finally {
      fs.rmSync(tmpBrain, { recursive: true, force: true });
    }
  });

  it("parses channels/control ops, @#channel, #seq refs, tags, pagination, plan reassignment reset, and secure screenshots", () => {
    const tmpBrain = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-v2-ch-ss-"));
    const outsideDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-outside-"));
    try {
      const coordId = "coord-ch-1";
      const uiId = "worker-ui-1";
      const apiId = "worker-api-2";
      const swarmDir = path.join(tmpBrain, coordId, ".system_generated", "swarm");
      fs.mkdirSync(swarmDir, { recursive: true });
      fs.mkdirSync(path.join(tmpBrain, uiId, ".system_generated", "logs"), { recursive: true });
      fs.mkdirSync(path.join(tmpBrain, apiId, ".system_generated", "logs"), { recursive: true });

      // Create valid PNG inside brain & an outside PNG + symlink escape
      const pngBytes = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d]);
      const validShot1 = path.join(tmpBrain, uiId, "desktop-v1.png");
      const validShot2 = path.join(tmpBrain, uiId, "mobile-v2.webp");
      const unreferencedShot = path.join(tmpBrain, uiId, "secret-unreferenced.png");
      const outsideShot = path.join(outsideDir, "escaped.png");
      const symlinkShot = path.join(tmpBrain, uiId, "symlink-escape.png");
      const coordShot = path.join(tmpBrain, coordId, "coord-ignored.png");
      fs.writeFileSync(validShot1, pngBytes);
      fs.writeFileSync(validShot2, pngBytes);
      fs.writeFileSync(unreferencedShot, pngBytes);
      fs.writeFileSync(outsideShot, pngBytes);
      fs.writeFileSync(coordShot, pngBytes);
      fs.symlinkSync(outsideShot, symlinkShot);

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Channels & Screenshots",
          members: {
            coordinator: { conversation_id: coordId, role: "coordinator", wake_mode: "mentions", last_read_seq: 6 },
            "web-ui": { conversation_id: uiId, role: "worker", wake_mode: "mentions", last_read_seq: 1, channels: [] },
            "api-dev": { conversation_id: apiId, role: "worker", wake_mode: "mentions", last_read_seq: 1, channels: [] },
          },
        }),
      );

      fs.writeFileSync(
        path.join(swarmDir, "plan.json"),
        JSON.stringify({
          goal: { title: "Ship UI", line: "Verify channels & screenshots" },
          tasks: { "web-ui": "Build gallery", "api-dev": "Build endpoint" },
          threads: [{ id: "t-ui", title: "UI", goal: "Gallery", tasks: ["web-ui"] }],
        }),
      );

      fs.writeFileSync(
        path.join(swarmDir, "board.jsonl"),
        [
          JSON.stringify({ seq: 1, agent: "coordinator", text: "Created #ui", time: "2027-01-01 20:00:00", control: { op: "create", channel: "ui", topic: "Frontend polish" } }),
          JSON.stringify({ seq: 2, agent: "coordinator", text: "Subscribed web-ui", time: "2027-01-01 20:00:01", control: { op: "subscribe", channel: "ui", next: { "web-ui": ["ui"] } } }),
          JSON.stringify({ seq: 3, agent: "web-ui", channel: "ui", text: "@#ui [done] Built desktop view\nScreenshot: " + validShot1 + " | Desktop 1440x900\nScreenshot: " + symlinkShot + " | Escaped!", time: "2027-01-01 20:01:00" }),
          JSON.stringify({ seq: 4, agent: "coordinator", channel: "main", text: "@web-ui please also capture mobile per #3\nScreenshot: " + coordShot + " | Coordinator ignored", time: "2027-01-01 20:02:00" }),
          JSON.stringify({ seq: 5, agent: "web-ui", channel: "ui", text: "@api-dev [quota] hit limit after mobile shot\nScreenshot: " + validShot2 + " | Mobile 390x844", time: "2027-01-01 20:03:00" }),
          JSON.stringify({ seq: 6, agent: "coordinator", text: "Archived #old", time: "2027-01-01 20:04:00", control: { op: "archive", channel: "old" } }),
        ].join("\n") + "\n",
      );

      const snap = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain], threadId: "t-42" });
      assert.equal(snap.found, true);
      assert.equal(snap.headSeq, 6);

      // Channels registry
      const uiCh = snap.channels.find((c) => c.name === "ui")!;
      assert.equal(uiCh.topic, "Frontend polish");
      assert.equal(uiCh.postCount, 2); // seq 3 & 5 (control rows excluded)
      assert.equal(uiCh.headSeq, 5);
      assert.equal(uiCh.archived, false);
      const oldCh = snap.channels.find((c) => c.name === "old")!;
      assert.equal(oldCh.archived, true);

      // Channel-aware unread: api-dev is NOT subscribed to #ui, so seq 3 doesn't count for api-dev,
      // while seq 4 (main) and seq 5 (@api-dev cross-channel mention) DO count -> unreadCount = 2!
      const apiDev = snap.members.find((m) => m.name === "api-dev")!;
      assert.equal(apiDev.unreadCount, 2);
      const webUi = snap.members.find((m) => m.name === "web-ui")!;
      assert.deepEqual(webUi.channels, ["ui"]);

      // Plan reassignment reset: web-ui posted [done] at #3, then coordinator @web-ui at #4 -> workstream must NOT stay "done"!
      assert.equal(snap.overview?.workstreams[0]!.state, "queued");

      // Post parsing: channelMentions, seqRefs, tags
      const post3 = snap.posts.find((p) => p.seq === 3)!;
      assert.deepEqual(post3.channelMentions, ["ui"]);
      assert.deepEqual(post3.tags, ["done"]);
      assert.equal(post3.screenshots.length, 1); // symlink escape filtered out!
      const post4 = snap.posts.find((p) => p.seq === 4)!;
      assert.deepEqual(post4.seqRefs, [3]);
      assert.equal(post4.screenshots.length, 0); // coordinator screenshots excluded!
      const post5 = snap.posts.find((p) => p.seq === 5)!;
      assert.deepEqual(post5.tags, ["quota"]);

      // Screenshot timeline & strict asset serving
      assert.equal(snap.screenshots.length, 2);
      assert.equal(snap.screenshots[0]!.caption, "Desktop 1440x900");
      assert.ok(snap.screenshots[0]!.assetUrl.includes("/api/threads/t-42/hub/swarm/screenshots/"));
      assert.equal(snap.screenshots[1]!.mimeType, "image/webp");

      const asset = readSwarmScreenshotAsset(coordId, snap.screenshots[0]!.id, { brainRoots: [tmpBrain], threadId: "t-42" });
      assert.equal(asset.mimeType, "image/png");
      assert.deepEqual(asset.buffer, pngBytes);

      // Valid allowlisted screenshot via `?path=` fallback still succeeds
      const assetByPath = readSwarmScreenshotAsset(coordId, "by-path", {
        brainRoots: [tmpBrain],
        threadId: "t-42",
        fallbackPath: validShot1,
      });
      assert.equal(assetByPath.id, asset.id);
      assert.deepEqual(assetByPath.buffer, pngBytes);

      // Unreferenced brain image MUST be rejected (403 FORBIDDEN)!
      assert.throws(
        () => readSwarmScreenshotAsset(coordId, "by-path", { brainRoots: [tmpBrain], fallbackPath: unreferencedShot }),
        (err: unknown) => err instanceof SwarmAssetError && err.code === "FORBIDDEN",
      );
      // Symlink escape / traversal MUST be rejected!
      assert.throws(
        () => readSwarmScreenshotAsset(coordId, "by-path", { brainRoots: [tmpBrain], fallbackPath: symlinkShot }),
        (err: unknown) => err instanceof SwarmAssetError && err.code === "FORBIDDEN",
      );
      // No existence oracle on `?path=`: existing host file vs missing host file (and missing brain file)
      // MUST return the exact same error code (FORBIDDEN) and message.
      const captureFallbackErr = (p: string): SwarmAssetError => {
        try {
          readSwarmScreenshotAsset(coordId, "by-path", { brainRoots: [tmpBrain], fallbackPath: p });
        } catch (err) {
          assert.ok(err instanceof SwarmAssetError);
          return err;
        }
        assert.fail(`expected SwarmAssetError for ${p}`);
      };
      const existingHostErr = captureFallbackErr("/etc/passwd");
      const missingHostErr = captureFallbackErr("/etc/definitely-missing-file");
      const missingHostPngErr = captureFallbackErr("/etc/definitely-missing-file.png");
      const outsideExistingPngErr = captureFallbackErr(outsideShot);
      const missingBrainPngErr = captureFallbackErr(path.join(tmpBrain, uiId, "definitely-missing.png"));
      assert.equal(existingHostErr.code, "FORBIDDEN");
      assert.equal(missingHostErr.code, "FORBIDDEN");
      assert.equal(missingHostPngErr.code, "FORBIDDEN");
      assert.equal(outsideExistingPngErr.code, "FORBIDDEN");
      assert.equal(missingBrainPngErr.code, "FORBIDDEN");
      assert.equal(existingHostErr.message, missingHostErr.message);
      assert.equal(existingHostErr.message, missingBrainPngErr.message);
      assert.throws(
        () => readSwarmScreenshotAsset(coordId, "../evil", { brainRoots: [tmpBrain] }),
        (err: unknown) => err instanceof SwarmAssetError && err.code === "INVALID_ID",
      );

      // Pagination & channel filter
      const uiOnly = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain], channel: "ui", limit: 1 });
      assert.equal(uiOnly.hasMorePosts, true);
      assert.equal(uiOnly.posts.length, 1);
      assert.equal(uiOnly.posts[0]!.seq, 5);

      assert.deepEqual(extractChannelMentions("cc @#ui and @#main and @#backend-2"), ["ui", "backend-2"]);
      assert.deepEqual(extractSeqRefs("see #3 and #12 and #999", 20), [3, 12]);
    } finally {
      fs.rmSync(tmpBrain, { recursive: true, force: true });
      fs.rmSync(outsideDir, { recursive: true, force: true });
    }
  });

  it("reads verified worker transcript from disk, enforces HubSubagentRegistry ownership, parses sidecar://swarm URIs, and normalizes Hub Swarm tools", async () => {
    const tmpBrain = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-v2-drill-"));
    try {
      const coordId = "11111111-1111-4111-8111-111111111111";
      const workerId = "22222222-2222-4222-8222-222222222222";
      const foreignId = "99999999-9999-4999-8999-999999999999";
      const swarmDir = path.join(tmpBrain, coordId, ".system_generated", "swarm");
      fs.mkdirSync(swarmDir, { recursive: true });
      fs.mkdirSync(path.join(tmpBrain, workerId, ".system_generated", "logs"), { recursive: true });

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Drill-Down Test",
          members: {
            coordinator: { conversation_id: coordId, role: "coordinator" },
            "daemon-worker": { conversation_id: workerId, role: "worker", applied_model: "gemini-4-neon-xhigh" },
          },
        }),
      );

      fs.writeFileSync(
        path.join(tmpBrain, workerId, ".system_generated", "logs", "transcript.jsonl"),
        [
          JSON.stringify({ step_index: 0, type: "PLANNER_RESPONSE", status: "DONE", model: "gemini-4-neon-xhigh", tool_calls: [{ name: "post_message", args: { channel: '"ui"', text: '"@coordinator [done] ready"' } }] }),
          JSON.stringify({ step_index: 1, source: "MODEL", type: "GENERIC", status: "DONE", content: '{"status":"posted","seq":4}' }),
        ].join("\n") + "\n",
      );

      const txByName = readSwarmMemberTranscriptFromDisk(coordId, "daemon-worker", { brainRoots: [tmpBrain] });
      assert.equal(txByName.member.name, "daemon-worker");
      assert.equal(txByName.childId, workerId);
      assert.equal(txByName.steps.length, 1);
      assert.equal(txByName.steps[0]!.toolName, "post_message");
      assert.equal(txByName.steps[0]!.toolArgs, "#ui @coordinator [done] ready");

      const txByUuid = readSwarmMemberTranscriptFromDisk(coordId, workerId, { brainRoots: [tmpBrain] });
      assert.equal(txByUuid.member.name, "daemon-worker");

      assert.throws(() => readSwarmMemberTranscriptFromDisk(coordId, foreignId, { brainRoots: [tmpBrain] }), /不属于当前蜂群/);

      // HubSubagentRegistry ownership security check
      const mockClient = {
        getConversationMetadata: async (cid: string) => ({
          metadata: cid === foreignId ? { parentConversationId: "other-parent" } : { parentConversationId: "unrelated-parent" },
        }),
        getCascadeTrajectory: async () => ({
          trajectory: { steps: [{ type: "CORTEX_STEP_TYPE_PLANNER_RESPONSE", status: "CORTEX_STEP_STATUS_DONE", plannerResponse: { response: "ok" } }] },
        }),
      } as unknown as HubConnectClient;

      const reg = new HubSubagentRegistry(coordId, mockClient);
      await assert.rejects(() => reg.readTranscript(foreignId, false), /不属于当前会话的子代理或蜂群成员/);
      const allowedTx = await reg.readTranscript(workerId, false, { allowedConversationIds: new Set([workerId]) });
      assert.equal(allowedTx.childId, workerId);
      reg.dispose();

      // sidecar://swarm/... URI parsing + canonical tab alias parity with Web & Android
      const parsed1 = parseSidecarSwarmUri("sidecar://swarm/swarm_board/?auto_open=false");
      assert.equal(parsed1.valid, true);
      assert.equal(parsed1.action, "open_board");
      assert.equal(parsed1.coordinatorConvId, null);
      assert.equal(parsed1.tab, null);

      const parsed2 = parseSidecarSwarmUri(`sidecar://swarm/open_board?swarmId=${coordId}&tab=board&channel=ui&seq=12&member=daemon-worker`);
      assert.equal(parsed2.valid, true);
      assert.equal(parsed2.coordinatorConvId, coordId);
      assert.equal(parsed2.tab, "board");
      assert.equal(parsed2.channel, "ui");
      assert.equal(parsed2.seq, 12);
      assert.equal(parsed2.member, "daemon-worker");

      // Canonical tab alias normalization (matching Web & Android)
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=plan").tab, "overview");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=summary").tab, "overview");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=roster").tab, "members");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=workers").tab, "members");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=feed").tab, "board");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=posts").tab, "board");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=messages").tab, "board");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=timeline").tab, "timeline");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=screenshots").tab, "timeline");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=reel").tab, "timeline");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=gallery").tab, "timeline");
      assert.equal(parseSidecarSwarmUri("sidecar://swarm/swarm_board?tab=unknown").tab, null);
      const parsedPathAlias = parseSidecarSwarmUri("sidecar://swarm/members/daemon-worker#19");
      assert.equal(parsedPathAlias.valid, true);
      assert.equal(parsedPathAlias.tab, "members");
      assert.equal(parsedPathAlias.member, "daemon-worker");
      assert.equal(parsedPathAlias.seq, 19);
      assert.equal(parseSidecarSwarmUri("https://example.com").valid, false);

      // HubTrajectoryReducer normalization for swarm, post_message, read_board, swarm_wait
      const swarmTc = mapStepToToolCall(1, {
        type: "CORTEX_STEP_TYPE_GENERIC",
        status: "CORTEX_STEP_STATUS_DONE",
        metadata: {
          toolCall: {
            id: "tc-swarm",
            name: "swarm",
            argumentsJson: JSON.stringify({ action: "add", name: "web-swarm", workspace: "share", model: "neon-xhigh" }),
          },
        },
        generic: {
          result: {
            payload: {
              conversationId: workerId,
              openBoardUri: "sidecar://swarm/swarm_board/?auto_open=false",
            },
          },
        },
      })!;
      assert.equal(swarmTc.toolName, "swarm");
      assert.equal(swarmTc.taskKind, "swarm");
      assert.equal(swarmTc.taskAction, "add");
      assert.equal(swarmTc.taskId, workerId);
      assert.match(swarmTc.taskLabel ?? "", /新增 web-swarm \[share\/neon-xhigh\]/);
      assert.ok(swarmTc.resultText?.includes("sidecar://swarm/swarm_board/?auto_open=false"));

      const postTc = mapStepToToolCall(2, {
        type: "CORTEX_STEP_TYPE_GENERIC",
        status: "CORTEX_STEP_STATUS_DONE",
        metadata: {
          toolCall: { id: "tc-post", name: "post_message", argumentsJson: JSON.stringify({ channel: "ui", text: "@coordinator [done] built" }) },
        },
        generic: { result: { payload: { output: '{"seq":7}' } } },
      })!;
      assert.equal(postTc.taskKind, "swarm");
      assert.equal(postTc.taskAction, "post");
      assert.equal(postTc.taskLabel, "蜂群发帖 · #ui");
      assert.match(postTc.argsSummary, /^#ui @coordinator \[done\]/);

      const readTc = mapStepToToolCall(3, {
        type: "CORTEX_STEP_TYPE_GENERIC",
        status: "CORTEX_STEP_STATUS_DONE",
        metadata: { toolCall: { id: "tc-read", name: "read_board", argumentsJson: JSON.stringify({ since: 4, channel: "ui" }) } },
        generic: {},
      })!;
      assert.equal(readTc.taskKind, "swarm");
      assert.equal(readTc.taskAction, "read");
      assert.equal(readTc.argsSummary, "#ui since #4");

      const waitTc = mapStepToToolCall(4, {
        type: "CORTEX_STEP_TYPE_GENERIC",
        status: "CORTEX_STEP_STATUS_DONE",
        metadata: { toolCall: { id: "tc-wait", name: "swarm_wait", argumentsJson: JSON.stringify({ since: 7, mentions_only: true }) } },
        generic: {},
      })!;
      assert.equal(waitTc.taskKind, "swarm");
      assert.equal(waitTc.taskAction, "wait");
      assert.equal(waitTc.argsSummary, "since #7 (mentions)");
    } finally {
      fs.rmSync(tmpBrain, { recursive: true, force: true });
    }
  });

  it("SwarmWatchService pushes live swarm.updated, shell.snapshot, and thread.settled while coordinator sleeps", async () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-watch-"));
    const tmpBrain = path.join(tmpDir, "brain");
    const db = new KeyCodeDatabase(path.join(tmpDir, "test.sqlite"));
    try {
      const coordId = "coord-watch-1";
      const workerId = "worker-watch-2";
      const swarmDir = path.join(tmpBrain, coordId, ".system_generated", "swarm");
      fs.mkdirSync(swarmDir, { recursive: true });
      fs.mkdirSync(path.join(tmpBrain, workerId, ".system_generated", "logs"), { recursive: true });

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Live Watch Swarm",
          members: {
            coordinator: { conversation_id: coordId, role: "coordinator", wake_mode: "mentions", last_read_seq: 1 },
            worker: { conversation_id: workerId, role: "worker", wake_mode: "working", last_read_seq: 1 },
          },
        }),
      );
      fs.writeFileSync(
        path.join(tmpBrain, workerId, ".system_generated", "logs", "transcript.jsonl"),
        JSON.stringify({ step_index: 0, type: "PLANNER_RESPONSE", status: "DONE", tool_calls: [{ name: "run_command" }] }) + "\n",
      );
      fs.writeFileSync(
        path.join(swarmDir, "board.jsonl"),
        JSON.stringify({ seq: 1, agent: "coordinator", text: "@worker go", time: "2027-01-01 20:00:00" }) + "\n",
      );

      const thread = db.createThread({
        projectId: null,
        title: "Coordinator Thread",
        cwd: tmpDir,
        engine: "agy",
        channelId: "agy-hub",
      });
      db.updateThread(thread.id, { agySessionId: coordId, status: "idle" });

      const threadEvents: Array<{ threadId: string; type: string; payload: Record<string, unknown> }> = [];
      const globalEvents: Array<{ type: string; payload: Record<string, unknown> }> = [];
      const watcher = new SwarmWatchService({
        db,
        eventBus: {
          broadcastThread(tid, ev) {
            threadEvents.push({ threadId: tid, type: ev.type, payload: ev.payload as Record<string, unknown> });
          },
          broadcastAll(ev) {
            globalEvents.push({ type: ev.type, payload: ev.payload as Record<string, unknown> });
          },
        },
        brainRoots: [tmpBrain],
        debounceMs: 40,
        threadPollMs: 1000,
        backgroundPollMs: 5000,
        idleGraceMs: 0,
        shellDebounceMs: 50,
      });

      assert.equal(watcher.retainThread(thread.id), true);
      assert.equal(watcher.activeWatchCount(), 1);

      // Worker completes and posts [done]; coordinator closes swarm
      fs.writeFileSync(
        path.join(tmpBrain, workerId, ".system_generated", "logs", "transcript.jsonl"),
        JSON.stringify({ step_index: 1, type: "PLANNER_RESPONSE", status: "DONE", content: "Done.", tool_calls: [] }) + "\n",
      );
      fs.appendFileSync(
        path.join(swarmDir, "board.jsonl"),
        JSON.stringify({ seq: 2, agent: "coordinator", text: "@all [done] complete", time: "2027-01-01 20:05:00" }) + "\n",
      );

      // Trigger check immediately (fs.watch also triggers, checkThreadNow makes test 100% deterministic)
      watcher.checkThreadNow(thread.id);
      await new Promise((r) => setTimeout(r, 120));

      const swarmEv = threadEvents.find((e) => e.type === "swarm.updated");
      assert.ok(swarmEv, "expected swarm.updated event");
      assert.equal(swarmEv.threadId, thread.id);
      assert.equal(swarmEv.payload.headSeq, 2);
      assert.equal(Number.isInteger(swarmEv.payload.updatedAtMs), true);
      const evSummary = swarmEv.payload.summary as { closed?: boolean; updatedAtMs?: number | null };
      assert.equal(evSummary.closed, true);
      if (evSummary.updatedAtMs !== null && evSummary.updatedAtMs !== undefined) {
        assert.equal(Number.isInteger(evSummary.updatedAtMs), true);
      }

      assert.ok(globalEvents.some((e) => e.type === "shell.snapshot"), "expected shell.snapshot broadcast");
      assert.ok(
        globalEvents.some((e) => e.type === "thread.settled" && e.payload.kind === "completed"),
        "expected thread.settled completion alert",
      );

      watcher.releaseThread(thread.id);
      assert.equal(watcher.activeWatchCount(), 0);
      watcher.disposeAll();
    } finally {
      db.close();
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it("AgyHubSessionManager preserves leading /swarm command without prepending <apsis-context> on cold start", async () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-slash-"));
    const db = new KeyCodeDatabase(path.join(tmpDir, "test.sqlite"));
    const sentPayloads: Array<Record<string, unknown>> = [];
    try {
      const thread = db.createThread({
        projectId: null,
        title: "Swarm Slash Test",
        cwd: tmpDir,
        engine: "agy",
        channelId: "agy-hub",
      });

      const mockClient = {
        checkHealth: async () => true,
        startCascade: async () => ({}),
        unary: async () => ({}),
        getCascadeModelConfigData: async () => ({ clientModelConfigs: [] }),
        getSlashCommands: async () => ({ commands: [] }),
        getUserStatus: async () => ({}),
        getMendelFlags: async () => ({}),
        streamAgentStateUpdates: async function* () {},
        sendUserCascadeMessage: async (payload: Record<string, unknown>) => {
          sentPayloads.push(payload);
          return {};
        },
      } as unknown as HubConnectClient;

      const mgr = new AgyHubSessionManager(
        db,
        { broadcastAll: () => {}, broadcastThread: () => {} },
        undefined,
        { client: mockClient, enableSummarySync: false },
      );

      try {
        await mgr.sendMessage({ threadId: thread.id, text: "/swarm audit daemon", mode: "auto" });
        assert.equal(sentPayloads.length, 1);
        const items = sentPayloads[0]!.items as Array<{ text?: string }>;
        assert.ok(items.length > 0);
        assert.equal(items[0]!.text, "/swarm audit daemon");
        assert.equal(items[0]!.text?.includes("<apsis-context>"), false);
      } finally {
        mgr.shutdown();
      }
    } finally {
      db.close();
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it("ignores markdown code spans & prose citations for tags/mentions and expands full member transcripts beyond 200 steps", () => {
    // Prose/code span immunity
    assert.deepEqual(
      extractPostTags("@coordinator [stall] #34 (crash-auditor's [done] at 23:41) is unanswered"),
      ["stall"],
    );
    assert.deepEqual(
      extractPostTags("@coordinator [done] Supports `[done]`/`[stall]`/`[quota]`/`[blocked]` and `@#channel`.\n```kotlin\n@Immutable\nval x = \"[blocked]\"\n```"),
      ["done"],
    );
    assert.deepEqual(
      extractBoardMentions("@coordinator fixed `@Immutable` and `@mention` inside `code`"),
      ["coordinator"],
    );
    assert.deepEqual(
      extractChannelMentions("check `@#channel` vs real @#ui"),
      ["ui"],
    );

    const tmpBrain = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-swarm-bugfix-"));
    try {
      const coordId = "33333333-3333-4333-8333-333333333333";
      const workerId = "44444444-4444-4444-8444-444444444444";
      const swarmDir = path.join(tmpBrain, coordId, ".system_generated", "swarm");
      const logsDir = path.join(tmpBrain, workerId, ".system_generated", "logs");
      fs.mkdirSync(swarmDir, { recursive: true });
      fs.mkdirSync(logsDir, { recursive: true });

      fs.writeFileSync(
        path.join(swarmDir, "members.json"),
        JSON.stringify({
          title: "Parsing & Full Transcript Fix",
          members: {
            coordinator: { conversation_id: coordId, role: "coordinator" },
            "android-swarm": { conversation_id: workerId, role: "worker" },
          },
        }),
      );
      fs.writeFileSync(
        path.join(swarmDir, "board.jsonl"),
        [
          JSON.stringify({
            seq: 1,
            agent: "android-swarm",
            text: "@coordinator [done] Added @Immutable model and discussed @#channel and [stall]/[quota]/[blocked] in prose.",
            time: "2027-01-01T14:00:00Z",
          }),
        ].join("\n") + "\n",
      );

      // Snapshot filters mentions/channelMentions to known swarm entities
      const snap = readSwarmSnapshotForConversation(coordId, { brainRoots: [tmpBrain] });
      assert.equal(snap.posts.length, 1);
      assert.deepEqual(snap.posts[0]!.tags, ["done"]);
      assert.deepEqual(snap.posts[0]!.mentions, ["coordinator"]);
      assert.deepEqual(snap.posts[0]!.channelMentions, []);

      // Full transcript expands > 200 steps without inserting an omitted placeholder
      const transcriptLines: string[] = [];
      for (let i = 0; i < 260; i += 1) {
        transcriptLines.push(
          JSON.stringify({
            step_index: i,
            type: "PLANNER_RESPONSE",
            status: "DONE",
            model: "gemini-4-neon-xhigh",
            content: `Step output #${i}`,
          }),
        );
      }
      fs.writeFileSync(path.join(logsDir, "transcript.jsonl"), transcriptLines.join("\n") + "\n");

      const compactTx = readSwarmMemberTranscriptFromDisk(coordId, "android-swarm", {
        brainRoots: [tmpBrain],
        full: false,
      });
      assert.equal(compactTx.steps.length, 200);
      assert.match(compactTx.steps[1]?.text ?? "", /省略 \d+ 步/u);

      const fullTx = readSwarmMemberTranscriptFromDisk(coordId, "android-swarm", {
        brainRoots: [tmpBrain],
        full: true,
      });
      assert.equal(fullTx.steps.length, 260);
      assert.equal(fullTx.steps.some((s) => s.text.includes("省略")), false);
    } finally {
      fs.rmSync(tmpBrain, { recursive: true, force: true });
    }
  });
});
