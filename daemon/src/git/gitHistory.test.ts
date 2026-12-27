import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { deleteBranch, getGitCommitDiff, getGitCommitLog } from "./GitService.ts";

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
