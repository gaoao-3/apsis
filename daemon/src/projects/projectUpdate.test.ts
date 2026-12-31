import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { sha256 } from "../auth.ts";
import { ChannelRegistry } from "../channels/ChannelRegistry.ts";
import { PiModelProviderStore } from "../channels/PiModelProviders.ts";
import type { DaemonConfig } from "../config.ts";
import { KeyCodeDatabase } from "../db.ts";
import { createApiRouter } from "../routes.ts";
import { SseHub } from "../sse.ts";
import type { WsHub } from "../ws.ts";

test("db.updateProject renames project and updates default provider/model safely", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-proj-patch-"));
  const db = new KeyCodeDatabase(path.join(dir, "db.sqlite"));
  try {
    const created = db.upsertProject({
      name: "demo",
      rootPath: dir,
      defaultProvider: null,
      defaultModelId: null,
    });
    const renamed = db.updateProject(created.id, {
      name: "  Demo Portal  ",
      defaultProvider: "google",
      defaultModelId: "gemini-2.5-pro",
    });
    assert.ok(renamed);
    assert.equal(renamed!.name, "Demo Portal");
    assert.equal(renamed!.defaultProvider, "google");
    assert.equal(renamed!.defaultModelId, "gemini-2.5-pro");

    // Empty name rejected
    assert.equal(db.updateProject(created.id, { name: "   " }), null);
    // Missing id returns null
    assert.equal(db.updateProject("missing-id", { name: "Nope" }), null);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("project mutations broadcast projects.updated and worktree switch/remove unbinds stale Hub session", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wt-routes-"));
  const repoDir = path.join(root, "repo");
  fs.mkdirSync(repoDir, { recursive: true });
  execFileSync("git", ["init", "-b", "main"], { cwd: repoDir, stdio: "ignore" });
  execFileSync("git", ["config", "user.name", "Test"], { cwd: repoDir, stdio: "ignore" });
  execFileSync("git", ["config", "user.email", "test@example.com"], { cwd: repoDir, stdio: "ignore" });
  fs.writeFileSync(path.join(repoDir, "README.md"), "hello\n");
  execFileSync("git", ["add", "."], { cwd: repoDir, stdio: "ignore" });
  execFileSync("git", ["commit", "-m", "init"], { cwd: repoDir, stdio: "ignore" });

  const cfg: DaemonConfig = {
    port: 3888,
    host: "127.0.0.1",
    dataDir: root,
    dbPath: path.join(root, "routes.sqlite"),
    sessionsDir: path.join(root, "sessions"),
    uploadsDir: path.join(root, "uploads"),
    worktreesDir: path.join(root, "worktrees"),
    piBin: "pi",
    agyBin: "agy",
    agyAccountsDir: path.join(root, "agy-accounts"),
    agyDisabledAccountsDir: path.join(root, "disabled-agy"),
    agyDefaultAccount: "",
    agyAutoApprove: false,
    turnStallMs: 90_000,
  };
  const db = new KeyCodeDatabase(cfg.dbPath);
  const token = "tok_test_workspace_fix";
  db.registerDevice("dev-test-1", "test-phone", sha256(token));
  const broadcasts: Array<{ type: string; payload: unknown }> = [];
  const fakeWsHub = {
    broadcastAll(event: { type: string; payload: unknown }) {
      broadcasts.push(event);
    },
  } as unknown as WsHub;
  const disposed: string[] = [];
  const fakeEngines = {
    disposeSession(id: string) {
      disposed.push(id);
    },
  };
  const channels = new ChannelRegistry(cfg, db);
  const app = createApiRouter({
    config: cfg,
    db,
    pi: {} as never,
    engines: fakeEngines as never,
    channels,
    providers: new PiModelProviderStore(),
    wsHub: fakeWsHub,
    sseHub: new SseHub(),
    environmentId: "env-wt-test",
  });
  const authHeaders = {
    authorization: `Bearer ${token}`,
    "content-type": "application/json",
  };

  try {
    // 1. POST /api/projects broadcasts projects.updated
    const addRes = await app.request("/api/projects", {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({ name: "MyRepo", rootPath: repoDir }),
    });
    assert.equal(addRes.status, 200);
    const { project } = (await addRes.json()) as { project: { id: string; name: string } };
    assert.equal(project.name, "MyRepo");
    assert.ok(broadcasts.some((b) => b.type === "projects.updated"));

    // 2. Create thread bound to a Hub cascade & harness session with prior message
    const thread = db.createThread({
      projectId: project.id,
      title: "主目录会话",
      cwd: repoDir,
      engine: "agy",
      channelId: "agy-hub",
    });
    db.updateThread(thread.id, {
      agySessionId: "hub-cascade-old-1",
      harnessSessionId: "harness-old-1",
    });
    db.appendMessage({
      id: "m-1",
      threadId: thread.id,
      role: "user",
      text: "之前在主目录讨论的背景",
      thinking: "",
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: new Date().toISOString(),
    });

    // 3. Switch thread into a new isolated worktree: must unbind stale Hub/harness session & ignore old cascade
    broadcasts.length = 0;
    const wtRes = await app.request(`/api/threads/${thread.id}/git/worktree`, {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({ branchName: "kc/test-unbind", startFromOrigin: false }),
    });
    assert.equal(wtRes.status, 200);
    const wtJson = (await wtRes.json()) as {
      thread: { worktreePath: string | null; branch: string | null; agySessionId: string | null };
    };
    assert.ok(wtJson.thread.worktreePath && fs.existsSync(wtJson.thread.worktreePath));
    assert.equal(wtJson.thread.branch, "kc/test-unbind");
    assert.equal(wtJson.thread.agySessionId, null);
    assert.equal(db.isHubCascadeIgnored("hub-cascade-old-1"), true);
    assert.ok(disposed.includes(thread.id));
    assert.ok(broadcasts.some((b) => b.type === "shell.snapshot"));

    // 4. Bind a new Hub session in the worktree, then remove the worktree -> must fallback & unbind + broadcast
    db.updateThread(thread.id, { agySessionId: "hub-cascade-wt-2" });
    broadcasts.length = 0;
    const rmRes = await app.request(`/api/threads/${thread.id}/git/worktrees/remove`, {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({ worktreePath: wtJson.thread.worktreePath, force: true, deleteBranch: true }),
    });
    assert.equal(rmRes.status, 200);
    const afterRemove = db.getThreadSummary(thread.id)!;
    assert.equal(afterRemove.worktreePath, null);
    assert.equal(afterRemove.agySessionId, null);
    assert.equal(db.isHubCascadeIgnored("hub-cascade-wt-2"), true);
    assert.ok(broadcasts.some((b) => b.type === "shell.snapshot"));

    // 5. DELETE /api/projects/:id broadcasts projects.updated & shell.snapshot
    broadcasts.length = 0;
    const delRes = await app.request(`/api/projects/${project.id}`, {
      method: "DELETE",
      headers: authHeaders,
    });
    assert.equal(delRes.status, 200);
    assert.ok(broadcasts.some((b) => b.type === "projects.updated"));
    assert.ok(broadcasts.some((b) => b.type === "shell.snapshot"));
  } finally {
    db.sqlite.close();
    fs.rmSync(root, { recursive: true, force: true });
  }
});
