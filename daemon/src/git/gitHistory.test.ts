import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  cherryPickCommit,
  commitChanges,
  deleteBranch,
  getGitCommitDiff,
  getGitCommitLog,
  getStashDiff,
  listStashes,
  revertCommit,
  stashApply,
  stashDrop,
  stashPush,
  undoLastCommit,
} from "./GitService.ts";

function git(cwd: string, args: string[]) {
  execFileSync("git", args, {
    cwd,
    env: {
      ...process.env,
      GIT_AUTHOR_NAME: "Hina Tester",
      GIT_AUTHOR_EMAIL: "hina@example.com",
      GIT_COMMITTER_NAME: "Hina Tester",
      GIT_COMMITTER_EMAIL: "hina@example.com",
    },
    stdio: "pipe",
  });
}

test("getGitCommitLog and getGitCommitDiff return commit stats, refs, and file diffs while rejecting invalid SHAs", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-git-history-"));
  try {
    git(dir, ["init", "-b", "main"]);
    fs.writeFileSync(path.join(dir, "hello.ts"), "export const a = 1;\nexport const b = 2;\n");
    git(dir, ["add", "hello.ts"]);
    git(dir, ["commit", "-m", "feat: initial hello module"]);

    fs.writeFileSync(path.join(dir, "hello.ts"), "export const a = 1;\nexport const b = 42;\nexport const c = 3;\n");
    fs.writeFileSync(path.join(dir, "notes.md"), "# Notes\nLine 2\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "fix: bump b and add notes", "-m", "Detailed commit body line"]);
    git(dir, ["tag", "v0.1.0"]);

    const log = await getGitCommitLog(dir, 10);
    assert.equal(log.isRepo, true);
    assert.equal(log.branch, "main");
    assert.equal(log.commits.length, 2);

    const latest = log.commits[0]!;
    assert.equal(latest.subject, "fix: bump b and add notes");
    assert.equal(latest.body, "Detailed commit body line");
    assert.equal(latest.authorName, "Hina Tester");
    assert.equal(latest.filesChanged, 2);
    assert.equal(latest.additions, 4);
    assert.equal(latest.deletions, 1);
    assert.ok(latest.refs.some((r) => r.includes("tag: v0.1.0")));

    const latestDiff = await getGitCommitDiff(dir, latest.shortHash);
    assert.equal(latestDiff.commit.hash, latest.hash);
    assert.equal(latestDiff.files.length, 2);
    const notesFile = latestDiff.files.find((f) => f.path === "notes.md");
    assert.ok(notesFile);
    assert.equal(notesFile.status, "added");
    assert.equal(notesFile.insertions, 2);

    // Root commit also produces valid patch via --root
    const rootCommit = log.commits[1]!;
    const rootDiff = await getGitCommitDiff(dir, rootCommit.hash);
    assert.equal(rootDiff.files.length, 1);
    assert.equal(rootDiff.files[0]!.path, "hello.ts");
    assert.equal(rootDiff.files[0]!.status, "added");

    // Rejects injection / invalid hashes
    await assert.rejects(() => getGitCommitDiff(dir, "--help"), /无效的提交哈希/);
    await assert.rejects(() => getGitCommitDiff(dir, "HEAD;rm"), /无效的提交哈希/);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("deleteBranch rejects current/remote/unsafe refs and enforces force flag on unmerged branches", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-git-branch-del-"));
  try {
    git(dir, ["init", "-b", "main"]);
    fs.writeFileSync(path.join(dir, "a.txt"), "base\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "init"]);

    git(dir, ["checkout", "-b", "feat/merged"]);
    git(dir, ["checkout", "main"]);
    git(dir, ["checkout", "-b", "feat/unmerged"]);
    fs.writeFileSync(path.join(dir, "b.txt"), "wip\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "wip"]);
    git(dir, ["checkout", "main"]);

    const curErr = await deleteBranch({ cwd: dir, branch: "main" });
    assert.equal(curErr.ok, false);
    const remoteErr = await deleteBranch({ cwd: dir, branch: "origin/main" });
    assert.equal(remoteErr.ok, false);
    const flagErr = await deleteBranch({ cwd: dir, branch: "--all" });
    assert.equal(flagErr.ok, false);

    const mergedOk = await deleteBranch({ cwd: dir, branch: "feat/merged" });
    assert.equal(mergedOk.ok, true);

    const unmergedBlocked = await deleteBranch({ cwd: dir, branch: "feat/unmerged" });
    assert.equal(unmergedBlocked.ok, false);
    assert.equal("unmerged" in unmergedBlocked && unmergedBlocked.unmerged, true);

    const forceOk = await deleteBranch({ cwd: dir, branch: "feat/unmerged", force: true });
    assert.equal(forceOk.ok, true);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("getStashDiff, stashApply, and stashDrop manage stash lifecycle safely while rejecting invalid refs", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-git-stash-p10-"));
  try {
    git(dir, ["init", "-b", "main"]);
    git(dir, ["config", "user.name", "Hina Tester"]);
    git(dir, ["config", "user.email", "hina@example.com"]);
    fs.writeFileSync(path.join(dir, "app.ts"), "export const v = 1;\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "init"]);

    fs.writeFileSync(path.join(dir, "app.ts"), "export const v = 2;\nexport const extra = true;\n");
    fs.writeFileSync(path.join(dir, "scratch.txt"), "hello stash\n");
    const pushed = await stashPush({ cwd: dir, message: "wip stash", includeUntracked: true });
    assert.equal(pushed.ok, true);

    const list1 = await listStashes(dir);
    assert.equal(list1.length, 1);
    assert.equal(list1[0]!.ref, "stash@{0}");

    const diff = await getStashDiff(dir, "stash@{0}");
    assert.equal(diff.ref, "stash@{0}");
    assert.ok(diff.files.some((f) => f.path === "app.ts" && f.insertions >= 2));

    await assert.rejects(() => getStashDiff(dir, "--all"), /Stash 引用格式无效/);

    // Apply preserves the stash entry
    const applied = await stashApply({ cwd: dir, stashRef: "stash@{0}" });
    assert.equal(applied.ok, true);
    assert.equal((await listStashes(dir)).length, 1);
    assert.ok(fs.readFileSync(path.join(dir, "app.ts"), "utf8").includes("extra = true"));

    // Invalid drop ref rejected; valid drop removes stash entry
    const badDrop = await stashDrop({ cwd: dir, stashRef: "HEAD" });
    assert.equal(badDrop.ok, false);
    const dropped = await stashDrop({ cwd: dir, stashRef: "stash@{0}" });
    assert.equal(dropped.ok, true);
    assert.equal((await listStashes(dir)).length, 0);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("commitChanges(amend), undoLastCommit, revertCommit, and cherryPickCommit guard pushed history and auto-abort conflicts", async () => {
  const base = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-git-p11-"));
  const remote = path.join(base, "remote.git");
  const dir = path.join(base, "repo");
  try {
    fs.mkdirSync(remote, { recursive: true });
    fs.mkdirSync(dir, { recursive: true });
    git(remote, ["init", "--bare", "-b", "main"]);
    git(dir, ["init", "-b", "main"]);
    git(dir, ["config", "user.name", "Hina Tester"]);
    git(dir, ["config", "user.email", "hina@example.com"]);
    git(dir, ["remote", "add", "origin", remote]);

    fs.writeFileSync(path.join(dir, "f.txt"), "line1\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "init"]);
    git(dir, ["push", "-u", "origin", "main"]);

    // Root commit cannot be undone; pushed commit blocked
    const rootUndo = await undoLastCommit(dir);
    assert.equal(rootUndo.ok, false);

    fs.writeFileSync(path.join(dir, "f.txt"), "line1\nline2\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "feat: add line2"]);
    git(dir, ["push"]);

    const pushedUndo = await undoLastCommit(dir);
    assert.equal(pushedUndo.ok, false);
    assert.equal("pushed" in pushedUndo && pushedUndo.pushed, true);

    // Local unpushed commit can be amended and then soft-undone cleanly
    fs.writeFileSync(path.join(dir, "extra.txt"), "hello\n");
    const c1 = await commitChanges({ cwd: dir, message: "feat: draft extra" });
    assert.equal(c1.ok, true);

    const amended = await commitChanges({ cwd: dir, message: "feat: polished extra", amend: true });
    assert.equal(amended.ok, true);
    assert.equal(amended.summary, "feat: polished extra");

    const logAfterAmend = await getGitCommitLog(dir, 5);
    assert.equal(logAfterAmend.commits[0]!.subject, "feat: polished extra");

    const undone = await undoLastCommit(dir);
    assert.equal(undone.ok, true);
    assert.equal(undone.undoneSubject, "feat: polished extra");
    // File remains intact in working tree/index after soft reset
    assert.equal(fs.existsSync(path.join(dir, "extra.txt")), true);

    // Commit it back, then revert cleanly
    const c2 = await commitChanges({ cwd: dir, message: "feat: keep extra" });
    assert.equal(c2.ok, true);
    const rev = await revertCommit({ cwd: dir, sha: c2.hash });
    assert.equal(rev.ok, true);
    assert.equal(fs.existsSync(path.join(dir, "extra.txt")), false);

    // Create side branch commit that conflicts with main, verify cherry-pick auto-aborts cleanly
    git(dir, ["checkout", "-b", "side"]);
    fs.writeFileSync(path.join(dir, "f.txt"), "side-change\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "feat: side edit"]);
    const sideSha = (await getGitCommitLog(dir, 1)).commits[0]!.hash;

    git(dir, ["checkout", "main"]);
    fs.writeFileSync(path.join(dir, "f.txt"), "main-conflict\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "feat: main edit"]);

    const conflictPick = await cherryPickCommit({ cwd: dir, sha: sideSha });
    assert.equal(conflictPick.ok, false);
    assert.equal("conflict" in conflictPick && conflictPick.conflict, true);
    // Working tree must remain completely clean after auto-abort
    const postConflictStatus = await getGitCommitLog(dir, 1);
    assert.equal(postConflictStatus.commits[0]!.subject, "feat: main edit");

    // Non-conflicting cherry-pick succeeds
    git(dir, ["checkout", "side"]);
    fs.writeFileSync(path.join(dir, "clean.txt"), "ok\n");
    git(dir, ["add", "."]);
    git(dir, ["commit", "-m", "feat: clean side file"]);
    const cleanSha = (await getGitCommitLog(dir, 1)).commits[0]!.hash;
    git(dir, ["checkout", "main"]);
    const okPick = await cherryPickCommit({ cwd: dir, sha: cleanSha });
    assert.equal(okPick.ok, true);
    assert.equal(fs.readFileSync(path.join(dir, "clean.txt"), "utf8"), "ok\n");
  } finally {
    fs.rmSync(base, { recursive: true, force: true });
  }
});
