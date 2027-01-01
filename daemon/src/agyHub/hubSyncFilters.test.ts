import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";

function makeStubBus(): DaemonEventBus {
  return {
    broadcastAll: () => undefined,
    broadcastThread: () => undefined,
  };
}
import type { HubConnectClient } from "./HubConnectClient.ts";
import { AgyHubSessionManager } from "./AgyHubSessionManager.ts";
import {
  decodeWorkspaceUri,
  isEphemeralHubSyncPath,
  isEphemeralWorkflowWorktreePath,
  isHiddenHubChildConversation,
  resolveGitMainRepoFromWorktree,
  resolveProjectMatchForHubCwd,
} from "./hubSyncFilters.ts";

function makeTempDb(t: test.TestContext): { db: KeyCodeDatabase; dir: string } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-hub-sync-test-"));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  return { db: new KeyCodeDatabase(path.join(dir, "test.sqlite")), dir };
}

function makeMockHubClient(metaByCascade: Record<string, Record<string, unknown>> = {}): HubConnectClient {
  const stub = {
    getConversationMetadata: async (cascadeId: string) => ({
      metadata: metaByCascade[cascadeId] ?? {},
    }),
    getCascadeTrajectory: async () => ({ trajectory: { steps: [] } }),
    streamAgentStateUpdates: async function* () {
      // No-op stream for unit tests.
    },
    checkHealth: async () => true,
  };
  return stub as unknown as HubConnectClient;
}

test("isEphemeralHubSyncPath detects /tmp, /var/tmp, and file:// URIs even if directory is deleted", () => {
  assert.equal(isEphemeralHubSyncPath("/tmp"), true);
  assert.equal(isEphemeralHubSyncPath("/tmp/hub_diff_demo"), true);
  assert.equal(isEphemeralHubSyncPath("file:///tmp/apsis-hub-itest-nonexistent"), true);
  assert.equal(isEphemeralHubSyncPath("/var/tmp/scratch"), true);
  assert.equal(isEphemeralHubSyncPath("/home/hina/projects/keycode"), false);
  assert.equal(isEphemeralHubSyncPath(null), false);
  assert.equal(decodeWorkspaceUri("file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/keycode"), "/home/hina/数据盘/keycode");
});

test("resolveProjectMatchForHubCwd matches git worktrees under $HOME to main repo instead of $HOME project", (t) => {
  const base = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wt-match-"));
  t.after(() => fs.rmSync(base, { recursive: true, force: true }));

  const fakeHome = path.join(base, "home");
  const mainRepo = path.join(fakeHome, "projects", "keycode");
  const wtDir = path.join(fakeHome, ".gemini", "antigravity-cli", "worktrees", "keycode", "wt-1");
  const dotScratch = path.join(fakeHome, ".cache", "misc");
  fs.mkdirSync(path.join(mainRepo, ".git", "worktrees", "wt-1"), { recursive: true });
  fs.mkdirSync(wtDir, { recursive: true });
  fs.mkdirSync(dotScratch, { recursive: true });
  fs.writeFileSync(
    path.join(wtDir, ".git"),
    `gitdir: ${path.join(mainRepo, ".git", "worktrees", "wt-1")}\n`,
  );

  assert.equal(resolveGitMainRepoFromWorktree(wtDir), fs.realpathSync(mainRepo));
  assert.equal(resolveGitMainRepoFromWorktree(mainRepo), null);

  const projects = [
    {
      id: "proj-home",
      name: "hina",
      rootPath: fakeHome,
      defaultProvider: null,
      defaultModelId: null,
      createdAt: "",
      updatedAt: "",
    },
    {
      id: "proj-keycode",
      name: "keycode",
      rootPath: mainRepo,
      defaultProvider: null,
      defaultModelId: null,
      createdAt: "",
      updatedAt: "",
    },
  ];

  // Worktree inside fakeHome/.gemini/... must resolve to keycode, NOT fakeHome!
  const wtMatch = resolveProjectMatchForHubCwd(projects, wtDir, { homeDir: fakeHome });
  assert.equal(wtMatch.projectId, "proj-keycode");
  assert.equal(wtMatch.worktreePath, fs.realpathSync(wtDir));

  // Exact home path resolves to proj-home.
  const homeMatch = resolveProjectMatchForHubCwd(projects, fakeHome, { homeDir: fakeHome });
  assert.equal(homeMatch.projectId, "proj-home");
  assert.equal(homeMatch.worktreePath, null);

  // Hidden dot-directory under home that isn't a linked worktree stays unassigned (not falsely proj-home).
  const dotMatch = resolveProjectMatchForHubCwd(projects, dotScratch, { homeDir: fakeHome });
  assert.equal(dotMatch.projectId, null);
  assert.equal(dotMatch.worktreePath, null);
});

test("compactThread and clearThreadContext retire old cascade IDs so summary stream never spawns clones", async (t) => {
  const { db } = makeTempDb(t);
  const bus = makeStubBus();
  const projectDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-real-proj-"));
  t.after(() => fs.rmSync(projectDir, { recursive: true, force: true }));
  const proj = db.upsertProject({ name: "keycode", rootPath: projectDir });

  const thread = db.createThread({
    projectId: proj.id,
    title: "查看项目最近更新",
    cwd: projectDir,
    engine: "agy",
    channelId: "agy-hub",
  });
  db.updateThread(thread.id, { agySessionId: "cascade-old-compacted" });

  const mgr = new AgyHubSessionManager(db, bus, undefined, {
    client: makeMockHubClient(),
    enableSummarySync: false,
  });
  t.after(() => mgr.shutdown());

  await mgr.compactThread(thread.id);
  assert.equal(db.isHubCascadeIgnored("cascade-old-compacted"), true);

  // Simulate Hub summary stream re-pushing the retired pre-compaction cascade.
  mgr.applySummariesFrameForTest({
    updates: {
      "cascade-old-compacted": {
        status: "CASCADE_RUN_STATUS_IDLE",
        annotations: { title: "查看项目最近更新" },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projectDir}` }],
      },
    },
  });
  await new Promise((r) => setTimeout(r, 40));

  const threadsAfterCompact = db.listThreadSummaries(true);
  assert.equal(threadsAfterCompact.length, 1, "retired compacted cascade must not spawn a duplicate thread");

  // Also verify clearThreadContext retires its cascade.
  db.updateThread(thread.id, { agySessionId: "cascade-old-cleared" });
  await mgr.clearThreadContext(thread.id);
  assert.equal(db.isHubCascadeIgnored("cascade-old-cleared"), true);
});

test("summary auto-sync skips ephemeral /tmp workspaces, ignores archived Hub summaries, and never resurrects locally archived threads", async (t) => {
  const { db } = makeTempDb(t);
  const bus = makeStubBus();
  const nonTmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-hub-sync-proj-"));
  t.after(() => fs.rmSync(nonTmpRoot, { recursive: true, force: true }));
  const proj = db.upsertProject({ name: "demo-proj", rootPath: nonTmpRoot });

  // Existing locally archived thread with no annotations.archived field from Hub.
  const archivedThread = db.createThread({
    projectId: proj.id,
    title: "已归档旧会话",
    cwd: nonTmpRoot,
    engine: "agy",
    channelId: "agy-hub",
  });
  db.updateThread(archivedThread.id, {
    agySessionId: "cascade-locally-archived",
    archivedAt: "2026-12-26T10:00:00.000Z",
  });

  const mgr = new AgyHubSessionManager(db, bus, undefined, {
    client: makeMockHubClient(),
    enableSummarySync: false,
  });
  t.after(() => mgr.shutdown());

  mgr.applySummariesFrameForTest({
    updates: {
      // 1. Locally archived thread receives summary without annotations.archived -> MUST stay archived!
      "cascade-locally-archived": {
        status: "CASCADE_RUN_STATUS_IDLE",
        annotations: { title: "已归档旧会话" },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${nonTmpRoot}` }],
      },
      // 2. Ephemeral /tmp test workspace -> MUST be skipped!
      "cascade-tmp-test": {
        status: "CASCADE_RUN_STATUS_IDLE",
        annotations: { title: "Hub 会话" },
        workspaces: [{ workspaceFolderAbsoluteUri: "file:///tmp/hub_diff_demo" }],
      },
      // 3. Unknown cascade already archived on Hub -> MUST be skipped!
      "cascade-already-archived": {
        status: "CASCADE_RUN_STATUS_IDLE",
        annotations: { title: "历史归档", archived: true },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${nonTmpRoot}` }],
      },
      // 4. Legitimate project workspace -> SHOULD auto-sync directly under demo-proj!
      "cascade-real-project": {
        status: "CASCADE_RUN_STATUS_IDLE",
        annotations: { title: "真实桌面会话" },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${nonTmpRoot}` }],
      },
    },
  });

  await new Promise((r) => setTimeout(r, 60));

  const archivedReloaded = db.getThreadSummary(archivedThread.id)!;
  assert.ok(archivedReloaded.archivedAt, "locally archived thread must not be unarchived when Hub omits annotations.archived");

  const all = db.listThreadSummaries(true);
  assert.equal(all.some((x) => x.agySessionId === "cascade-tmp-test"), false, "/tmp cascade must not pollute sidebar");
  assert.equal(all.some((x) => x.agySessionId === "cascade-already-archived"), false, "Hub-archived cascade must not be promoted");

  const realSynced = all.find((x) => x.agySessionId === "cascade-real-project");
  assert.ok(realSynced, "real workspace cascade should auto-sync");
  assert.equal(realSynced!.projectId, proj.id, "auto-synced cascade must attach to matching project");
  assert.equal(realSynced!.title, "真实桌面会话");
});

test("explicit importHubSession unignores a previously ignored cascade and attaches to matching project", async (t) => {
  const { db } = makeTempDb(t);
  const bus = makeStubBus();
  const projDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-import-proj-"));
  t.after(() => fs.rmSync(projDir, { recursive: true, force: true }));
  const proj = db.upsertProject({ name: "my-repo", rootPath: projDir });

  db.ignoreHubCascade("cascade-manual-import", "deleted", "old-tid");
  assert.equal(db.isHubCascadeIgnored("cascade-manual-import"), true);

  const mgr = new AgyHubSessionManager(db, bus, undefined, {
    client: makeMockHubClient({
      "cascade-manual-import": {
        annotations: { title: "找回的会话" },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projDir}` }],
      },
    }),
    enableSummarySync: false,
  });
  t.after(() => mgr.shutdown());

  const imported = await mgr.importHubSession("cascade-manual-import");
  assert.equal(db.isHubCascadeIgnored("cascade-manual-import"), false);
  assert.equal(imported.thread.projectId, proj.id);
  assert.equal(imported.thread.title, "找回的会话");
});

test("isHiddenHubChildConversation and summary auto-sync skip run_workflow hidden agents and workflow worktrees", async (t) => {
  assert.equal(
    isEphemeralWorkflowWorktreePath(
      "file:///home/hina/.gemini/antigravity-cli/worktrees/dd65e6f3-6571-47d7-82c0-565a30649394/workflow-self-bd1a1f86",
    ),
    true,
  );
  assert.equal(
    isEphemeralWorkflowWorktreePath(
      "file:///home/hina/.gemini/antigravity-cli/worktrees/dd65e6f3-6571-47d7-82c0-565a30649394/swarm-daemon-worker",
    ),
    true,
  );
  assert.equal(
    isHiddenHubChildConversation("worker-swarm-1", {
      source: "CORTEX_TRAJECTORY_SOURCE_SWARM_WORKER",
    }),
    true,
  );
  assert.equal(
    isEphemeralWorkflowWorktreePath("file:///home/hina/.keycode/worktrees/keycode-4556fb2f"),
    false,
  );

  // Real top-level conversation: rootConversationId equals its own cascadeId -> NOT hidden.
  assert.equal(
    isHiddenHubChildConversation("dd65e6f3-6571-47d7-82c0-565a30649394", {
      trajectoryMetadata: {
        rootConversationId: "dd65e6f3-6571-47d7-82c0-565a30649394",
      },
    }),
    false,
  );

  // Real `run_workflow` child agent (inherit workspace): hideFromConversationList + rootConversationId != cascadeId -> hidden!
  assert.equal(
    isHiddenHubChildConversation("1b211852-1b02-4d5d-922d-c8c9928690d9", {
      trajectoryMetadata: {
        rootConversationId: "dd65e6f3-6571-47d7-82c0-565a30649394",
        sourceMetadata: {
          hideFromConversationList: true,
          tool: { conversationId: "dd65e6f3-6571-47d7-82c0-565a30649394", toolCall: { name: "run_workflow" } },
        },
      },
    }),
    true,
  );

  const { db } = makeTempDb(t);
  const bus = makeStubBus();
  const projDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wf-filter-proj-"));
  t.after(() => fs.rmSync(projDir, { recursive: true, force: true }));
  const proj = db.upsertProject({ name: "keycode", rootPath: projDir });

  const mgr = new AgyHubSessionManager(db, bus, undefined, {
    client: makeMockHubClient({
      "wf-meta-only-hidden": {
        rootConversationId: "parent-root-1",
        sourceMetadata: { hideFromConversationList: true },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projDir}` }],
      },
      "real-top-level": {
        rootConversationId: "real-top-level",
        annotations: { title: "真实主会话" },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projDir}` }],
      },
    }),
    enableSummarySync: false,
  });
  t.after(() => mgr.shutdown());

  mgr.applySummariesFrameForTest({
    updates: {
      // 1. Workflow child detected immediately via summary trajectoryMetadata
      "wf-summary-hidden": {
        status: "CASCADE_RUN_STATUS_IDLE",
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projDir}` }],
        trajectoryMetadata: {
          rootConversationId: "parent-root-1",
          sourceMetadata: { hideFromConversationList: true },
        },
      },
      // 2. Workflow child whose summary omitted trajectoryMetadata, caught via GetConversationMetadata
      "wf-meta-only-hidden": {
        status: "CASCADE_RUN_STATUS_IDLE",
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projDir}` }],
      },
      // 3. Workflow share worktree path even without metadata
      "wf-share-path-only": {
        status: "CASCADE_RUN_STATUS_IDLE",
        workspaces: [
          {
            workspaceFolderAbsoluteUri:
              "file:///home/hina/.gemini/antigravity-cli/worktrees/dd65e6f3/workflow-self-abc123",
          },
        ],
      },
      // 4. Legitimate top-level conversation -> MUST sync cleanly
      "real-top-level": {
        status: "CASCADE_RUN_STATUS_IDLE",
        annotations: { title: "真实主会话" },
        workspaces: [{ workspaceFolderAbsoluteUri: `file://${projDir}` }],
        trajectoryMetadata: { rootConversationId: "real-top-level" },
      },
    },
  });

  await new Promise((r) => setTimeout(r, 60));

  const all = db.listThreadSummaries(true);
  assert.equal(all.some((x) => x.agySessionId === "wf-summary-hidden"), false);
  assert.equal(all.some((x) => x.agySessionId === "wf-meta-only-hidden"), false);
  assert.equal(all.some((x) => x.agySessionId === "wf-share-path-only"), false);
  const kept = all.find((x) => x.agySessionId === "real-top-level");
  assert.ok(kept, "legitimate top-level conversation must still sync");
  assert.equal(kept!.projectId, proj.id);
  assert.equal(kept!.title, "真实主会话");
});
