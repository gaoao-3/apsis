import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import {
  HANDOFF_SCHEMA_VERSION,
  exportThreadHandoffBundle,
  extractRepoFingerprint,
  importThreadHandoffBundle,
  isSafeRelativeHandoffPath,
  matchHandoffProjects,
  sanitizeGitRemoteUrl,
} from "./linkedHandoff.ts";

function git(cwd: string, args: string[]): string {
  return execFileSync("git", args, {
    cwd,
    encoding: "utf8",
    env: {
      ...process.env,
      GIT_AUTHOR_NAME: "Apsis Tester",
      GIT_AUTHOR_EMAIL: "tester@apsis.dev",
      GIT_COMMITTER_NAME: "Apsis Tester",
      GIT_COMMITTER_EMAIL: "tester@apsis.dev",
    },
  }).trim();
}

test("normalize/fingerprint strips credentials and matches SSH vs HTTPS remotes identically", () => {
  assert.equal(
    sanitizeGitRemoteUrl("https://ghp_secret@github.com/Acme/KeyCode.git/"),
    "https://github.com/Acme/KeyCode.git",
  );
  const sshFp = extractRepoFingerprint("git@github.com:Acme/KeyCode.git");
  const httpsFp = extractRepoFingerprint("https://token@github.com/acme/keycode");
  assert.equal(sshFp, "github.com/acme/keycode");
  assert.equal(httpsFp, sshFp);

  assert.equal(isSafeRelativeHandoffPath("src/newFeature.ts"), true);
  assert.equal(isSafeRelativeHandoffPath("../escape.txt"), false);
  assert.equal(isSafeRelativeHandoffPath("/etc/passwd"), false);
  assert.equal(isSafeRelativeHandoffPath(".git/config"), false);
});

test("end-to-end Linked Environments handoff transfers unpushed commits, dirty patch, untracked files, messages, and todos without git push", async () => {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-linked-handoff-"));
  try {
    const bareOrigin = path.join(tmpRoot, "origin.git");
    const machineARepo = path.join(tmpRoot, "machine-a", "demo-app");
    const machineBRepo = path.join(tmpRoot, "machine-b", "demo-app");
    const machineBWorktrees = path.join(tmpRoot, "machine-b", "worktrees");
    fs.mkdirSync(bareOrigin, { recursive: true });
    fs.mkdirSync(path.dirname(machineARepo), { recursive: true });
    fs.mkdirSync(path.dirname(machineBRepo), { recursive: true });

    git(bareOrigin, ["init", "--bare", "-b", "main"]);
    git(tmpRoot, ["clone", bareOrigin, machineARepo]);
    fs.writeFileSync(path.join(machineARepo, "README.md"), "# Demo App\nInitial line\n");
    fs.writeFileSync(path.join(machineARepo, "app.ts"), "export const version = 1;\n");
    git(machineARepo, ["add", "."]);
    git(machineARepo, ["commit", "-m", "initial commit"]);
    git(machineARepo, ["push", "-u", "origin", "main"]);

    // Clone to Machine B BEFORE Machine A makes local unpushed work
    git(tmpRoot, ["clone", bareOrigin, machineBRepo]);

    // Machine A creates a local feature branch, unpushed commit, uncommitted edit, AND untracked file
    git(machineARepo, ["checkout", "-b", "feat/linked-sync"]);
    fs.writeFileSync(path.join(machineARepo, "app.ts"), "export const version = 2;\nexport const feature = 'unpushed';\n");
    git(machineARepo, ["add", "app.ts"]);
    git(machineARepo, ["commit", "-m", "local unpushed feature commit"]);
    const unpushedSha = git(machineARepo, ["rev-parse", "HEAD"]);

    // Uncommitted tracked edit + new untracked file (NOT staged, NOT committed!)
    fs.writeFileSync(path.join(machineARepo, "README.md"), "# Demo App\nInitial line\nWIP uncommitted change\n");
    fs.mkdirSync(path.join(machineARepo, "src"), { recursive: true });
    fs.writeFileSync(path.join(machineARepo, "src", "draft.ts"), "export const wip = true;\n");

    // Set up Machine A & Machine B SQLite DBs
    const dbA = new KeyCodeDatabase(path.join(tmpRoot, "a.db"));
    const dbB = new KeyCodeDatabase(path.join(tmpRoot, "b.db"));

    const projA = dbA.upsertProject({ name: "demo-app", rootPath: machineARepo });
    const projB = dbB.upsertProject({ name: "demo-app-remote", rootPath: machineBRepo });
    const otherProjB = dbB.upsertProject({ name: "unrelated", rootPath: tmpRoot });

    const threadA = dbA.createThread({
      projectId: projA.id,
      title: "实现跨机接力功能",
      cwd: machineARepo,
      branch: "feat/linked-sync",
      engine: "pi",
      channelId: "pi",
      provider: "anthropic",
      modelId: "claude-sonnet-4",
      thinkingLevel: "high",
    });

    dbA.appendMessage({
      id: "m1",
      threadId: threadA.id,
      role: "user",
      text: "帮我实现 Linked Environments",
      thinking: "",
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: "2027-01-01T10:00:00.000Z",
    });
    dbA.appendMessage({
      id: "m2",
      threadId: threadA.id,
      role: "assistant",
      text: "已完成核心提交和草稿文件，待补单测。",
      thinking: "plan",
      toolCalls: [],
      attachments: [],
      usage: { inputTokens: 100, cachedTokens: 0, outputTokens: 50, cacheWriteTokens: 0, costUsd: 0.01 },
      createdAt: "2027-01-01T10:01:00.000Z",
    });
    dbA.setTodos(threadA.id, [
      { id: 1, subject: "提交核心逻辑", description: "", activeForm: "", status: "completed" },
      { id: 2, subject: "在 GPU 机跑集成测试", description: "", activeForm: "", status: "in_progress" },
    ]);

    // 1. Export from Machine A (must remain strictly read-only)
    const statusBeforeA = git(machineARepo, ["status", "--porcelain"]);
    const bundle = await exportThreadHandoffBundle(dbA, {
      threadId: threadA.id,
      environmentId: "env-a",
      hostname: "workstation-a",
    });
    const statusAfterA = git(machineARepo, ["status", "--porcelain"]);
    assert.equal(statusAfterA, statusBeforeA);
    assert.equal(bundle.schemaVersion, HANDOFF_SCHEMA_VERSION);
    assert.equal(bundle.git.isRepo, true);
    assert.equal(bundle.git.headSha, unpushedSha);
    assert.equal(bundle.git.aheadCommitsCount, 1);
    assert.ok(bundle.git.bundleBase64, "unpushed commit should be bundled");
    assert.ok(bundle.git.uncommittedPatch?.includes("WIP uncommitted change"));
    assert.equal(bundle.git.untrackedFiles.length, 1);
    assert.equal(bundle.git.untrackedFiles[0]?.path, "src/draft.ts");

    // 2. Smart auto-match on Machine B
    const matches = await matchHandoffProjects(dbB, {
      remoteOriginUrl: bundle.git.remoteOriginUrl,
      repoFingerprint: bundle.git.repoFingerprint,
      projectName: bundle.source.projectName,
    });
    assert.equal(matches[0]?.projectId, projB.id);
    assert.equal(matches[0]?.matchKind, "remote_exact");
    assert.equal(matches[0]?.recommended, true);
    assert.equal(matches[1]?.projectId, otherProjB.id);

    // 3. Inject an unsafe traversal entry to verify defense-in-depth rejection on import
    const tamperedBundle = {
      ...bundle,
      git: {
        ...bundle.git,
        untrackedFiles: [
          ...bundle.git.untrackedFiles,
          { path: "../evil.txt", contentBase64: Buffer.from("nope").toString("base64"), mode: "100644" as const },
        ],
      },
    };

    const imported = await importThreadHandoffBundle(dbB, {
      bundle: tamperedBundle,
      targetHostname: "gpu-box-b",
      defaultCwd: tmpRoot,
      worktreesBaseDir: machineBWorktrees,
      targetProjectId: projB.id,
      workspaceMode: "new_worktree",
    });

    assert.equal(imported.worktreeCreated, true);
    assert.equal(imported.importedMessages, 2);
    assert.equal(imported.importedTodos, 2);
    assert.equal(imported.gitReport.commitsFetched, true);
    assert.equal(imported.gitReport.appliedHeadSha, unpushedSha);
    assert.equal(imported.gitReport.patchApplied, true);
    assert.equal(imported.gitReport.restoredUntrackedCount, 1);
    assert.ok(imported.gitReport.warnings.some((w) => w.includes("不安全路径")));
    assert.equal(fs.existsSync(path.join(tmpRoot, "machine-b", "evil.txt")), false);

    // Verify Machine B Worktree has exact unpushed commit + uncommitted edit + untracked file!
    const wtDir = imported.thread.worktreePath!;
    assert.ok(wtDir && fs.existsSync(wtDir));
    assert.equal(git(wtDir, ["rev-parse", "HEAD"]), unpushedSha);
    assert.match(fs.readFileSync(path.join(wtDir, "app.ts"), "utf8"), /feature = 'unpushed'/);
    assert.match(fs.readFileSync(path.join(wtDir, "README.md"), "utf8"), /WIP uncommitted change/);
    assert.equal(fs.readFileSync(path.join(wtDir, "src", "draft.ts"), "utf8"), "export const wip = true;\n");

    // Verify Machine B main checkout remained 100% untouched & clean!
    assert.equal(git(machineBRepo, ["status", "--porcelain"]), "");
    assert.match(fs.readFileSync(path.join(machineBRepo, "app.ts"), "utf8"), /version = 1/);

    // Verify DB state on Machine B (messages + system handoff divider + todos + contextSeed, no double usage)
    const msgsB = dbB.listMessages(imported.thread.id);
    assert.equal(msgsB.length, 3);
    assert.equal(msgsB[1]?.usage, null);
    assert.equal(msgsB[2]?.role, "system");
    assert.match(msgsB[2]?.text ?? "", /workstation-a → gpu-box-b/);
    assert.equal(dbB.getTodos(imported.thread.id).length, 2);

    // 4. Verify context_only handoff creates thread without worktree or touching files
    const ctxOnly = await importThreadHandoffBundle(dbB, {
      bundle,
      targetHostname: "gpu-box-b",
      defaultCwd: tmpRoot,
      worktreesBaseDir: machineBWorktrees,
      targetProjectId: projB.id,
      workspaceMode: "context_only",
    });
    assert.equal(ctxOnly.worktreeCreated, false);
    assert.equal(ctxOnly.importedMessages, 2);
    assert.equal(ctxOnly.importedTodos, 2);
    assert.equal(git(machineBRepo, ["status", "--porcelain"]), "");
  } finally {
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  }
});
